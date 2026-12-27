  package com.tvbox.app.spider

import android.content.Context
import android.net.Uri
import com.tvbox.app.util.TLog
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

/**
 * 本地 spider 代理端点（对齐 FongMi 内置服务 `/proxy`）：
 *
 * tunnel 生态里的 jar 爬虫（网盘、音乐、部分解析播放页）常通过
 * `http://127.0.0.1:<port>/proxy?do=...` 或 `proxy://do=...` 暴露取流/转发能力，
 * 由宿主把请求转给 jar 内的 `com.github.catvod.spider.Proxy.proxy(Map)` 完成。
 *
 * - 仅监听回环地址 `127.0.0.1`，不暴露到局域网；
 * - 端口按 FongMi 约定从 9978 起顺序探测，并写入 catvod `Proxy.set(port)`，
 *   使 jar 内调用 `Proxy.getUrl(...)` 时拿到正确地址；
 * - 调用契约：`Object[]{status, contentType, InputStream|ByteArray|String, headers?}`。
 */
internal object SpiderProxyServer {

    private const val TAG = "SpiderProxy"
    private const val HOST = "127.0.0.1"
    private const val PORT_FROM = 9978
    private const val PORT_TO = 9998
    private const val MAX_CLIENTS = 16
    private const val CLIENT_READ_TIMEOUT_MS = 15_000
    private const val MAX_HEADER_LINES = 100
    private const val MAX_HEADER_LINE_CHARS = 8_192
    // 去广告已移除：端点仅保留为 302 回源兜底（旧版本链接 / spider 直接吐出的地址）。
    private const val M3U8_PATH = "/ads.m3u8"
    private const val LEGACY_M3U8_PATH = "/m3u8"
    private const val ASSETS_PATH = "/assets/"
    private const val FILE_PATH = "/file/"

    // 用 SupervisorJob + 显式异常处理器兜底：单个客户端处理协程的未捕获异常
    // 只记录不崩溃，避免拖垮整个进程。
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO +
            CoroutineExceptionHandler { _, e -> TLog.w(TAG) { "spider 代理客户端协程异常：${e.message}" } },
    )
    private val activeClients = AtomicInteger(0)

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var boundPort: Int = -1

    /**
     * `/ads.m3u8` 端点访问令牌（启动时随机生成）：该端点会 302 跳转任意源站地址，
     * 必须防止本机其他进程把它当开放代理滥用。`/proxy` 不加 token 是为兼容
     * 生态 jar 内硬编码 `127.0.0.1:9978/proxy` 的 spider（威胁面仅限回环）。
     */
    @Volatile
    private var m3u8Token: String = ""

    val currentPort: Int get() = boundPort

    /** 启动本地代理服务（幂等）；返回实际监听端口，全部端口被占用时返回 -1。 */
    @Synchronized
    fun ensureStarted(): Int {
        val existing = boundPort
        if (existing > 0 && serverSocket?.isClosed == false) return existing
        val loopback = runCatching { InetAddress.getByName(HOST) }.getOrNull() ?: return -1
        for (candidate in PORT_FROM..PORT_TO) {
            val socket = ServerSocket()
            val bound = runCatching {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(loopback, candidate))
            }.isSuccess
            if (!bound) {
                runCatching { socket.close() }
                continue
            }
            serverSocket = socket
            boundPort = candidate
            if (m3u8Token.isEmpty()) {
                m3u8Token = java.util.UUID.randomUUID().toString().replace("-", "")
            }
            runCatching { com.github.catvod.Proxy.set(candidate) }
            scope.launch { acceptLoop(socket) }
            TLog.i(TAG) { "本地 spider 代理已启动：$HOST:$candidate" }
            return candidate
        }
        TLog.w(TAG) { "本地 spider 代理启动失败：端口 $PORT_FROM-$PORT_TO 均被占用" }
        return -1
    }

    /** 本地代理基地址；服务启动失败返回空串。 */
    fun baseUrl(): String {
        val port = ensureStarted()
        return if (port > 0) "http://$HOST:$port/proxy" else ""
    }

    /**
     * 把 `proxy://do=...` 转成本地真实地址 `http://127.0.0.1:<port>/proxy?do=...`；
     * 其他地址原样返回，避免非代理链路产生额外开销。
     */
    fun resolveIfProxy(url: String): String {
        val trimmed = url.trim()
        if (trimmed.startsWith("proxy://", ignoreCase = true)) {
            return toLocalProxyUrl(trimmed, baseUrl())
        }
        return resolveLocalScheme(trimmed)
    }

    /**
     * 对齐 FongMi `UrlUtil.convert`：`assets://` / `file://` 交给本地回环 HTTP 服务，
     * 让 ExoPlayer 与 WebView 都能按普通 http 地址读取，而不是把自定义 scheme 直接丢给播放器。
     */
    private fun resolveLocalScheme(url: String): String {
        val lower = url.lowercase()
        val isAssets = lower.startsWith("assets://")
        val isFile = lower.startsWith("file://")
        if (!isAssets && !isFile) return url
        val port = ensureStarted()
        if (port <= 0) return url
        val token = m3u8Token
        if (token.isEmpty()) return url
        val rawPath = if (isAssets) url.substring(9) else url.substring(7)
        val path = rawPath.trimStart('/')
        val encoded = Uri.encode(path, "/")
        return if (isAssets) {
            "http://$HOST:$port$ASSETS_PATH$encoded?t=$token"
        } else {
            "http://$HOST:$port$FILE_PATH$encoded?t=$token"
        }
    }

    /** 供 JsEnv.getProxyUrl 等调用：返回不带问号的本地代理地址前缀。 */
    fun jsProxyUrl(): String = baseUrl()

    /**
     * 播放直链统一规范化：解 `proxy://`，并把 `assets://` / `file://` 转成本地回环 HTTP。
     * 已移除 m3u8 去广告包装：贴片剔除的启发式会误伤个别线路（重写后的播放列表
     * 播放器解析失败，表现为 E-301「容器/编码不支持」），直链交由播放器按源站原始内容播放。
     */
    fun normalizePlaybackUrl(url: String): String = stripPlayMarker(resolveIfProxy(url))

    private suspend fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            if (activeClients.incrementAndGet() > MAX_CLIENTS) {
                activeClients.decrementAndGet()
                runCatching { client.close() }
                continue
            }
            scope.launch {
                try {
                    handleClient(client)
                } finally {
                    activeClients.decrementAndGet()
                    runCatching { client.close() }
                }
            }
        }
    }

    private fun handleClient(client: Socket) {
        runCatching { client.soTimeout = CLIENT_READ_TIMEOUT_MS }
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val target = parts[1]
        val headers = LinkedHashMap<String, String>()
        var headerCount = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            headerCount++
            if (headerCount > MAX_HEADER_LINES || line.length > MAX_HEADER_LINE_CHARS) {
                writeSimple(client, 400, "Bad Request", "text/plain; charset=utf-8", "Bad Request".toByteArray())
                return
            }
            val separator = line.indexOf(':')
            if (separator <= 0) continue
            val name = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            if (name.isNotEmpty()) headers[name] = value
        }
        if (target.startsWith(M3U8_PATH) || target.startsWith(LEGACY_M3U8_PATH)) {
            handleM3u8(client, target)
            return
        }
        if (target.startsWith(ASSETS_PATH)) {
            handleLocalFile(client, target, headers, assets = true)
            return
        }
        if (target.startsWith(FILE_PATH)) {
            handleLocalFile(client, target, headers, assets = false)
            return
        }
        if (!target.startsWith("/proxy")) {
            writeSimple(client, 404, "Not Found", "text/plain; charset=utf-8", "Not Found".toByteArray())
            return
        }

        val params = LinkedHashMap<String, String>()
        val path = target.substringBefore('?')
        val query = if (target.contains('?')) target.substringAfter('?') else ""
        parseQuery(query, params)
        // FongMi 口径：query 参数之后合入请求头（请求头覆盖同名 query 参数）；
        // 同时写入小写键，兼容按小写取头的 spider 实现。
        headers.forEach { (name, value) ->
            params[name] = value
            params[name.lowercase()] = value
        }

        val result = SpiderRuntime.invokeProxy(params)
        if (result == null || result.size < 3) {
            TLog.w(TAG) { "spider 代理无有效响应 path=$path" }
            writeSimple(client, 500, "Internal Server Error", "text/plain; charset=utf-8", "Invalid proxy response".toByteArray())
            return
        }
        writeProxyResponse(client, result)
    }

    /**
     * `/ads.m3u8?u=<源地址>`（含旧路径 `/m3u8`）：去广告已移除，统一 302 回源。
     * 保留端点是为了兜底旧版本播放链接与个别 spider 直接吐出的该端点地址，不劣化原始链路。
     */
    private fun handleM3u8(client: Socket, target: String) {
        val params = LinkedHashMap<String, String>()
        parseQuery(if (target.contains('?')) target.substringAfter('?') else "", params)
        // 令牌校验：端点会跳转任意 http(s) 源，只有本进程拼出的地址才持有 token。
        if (m3u8Token.isEmpty() || params["t"] != m3u8Token) {
            writeSimple(client, 403, "Forbidden", "text/plain; charset=utf-8", "Forbidden".toByteArray())
            return
        }
        val source = params["u"].orEmpty()
        if (source.toHttpUrlOrNull() == null) {
            writeSimple(client, 400, "Bad Request", "text/plain; charset=utf-8", "Bad m3u8 url".toByteArray())
            return
        }
        writeRedirect(client, source)
    }

    /**
     * 本地回环文件端点：`/assets/<path>` 读 APK assets，`/file/<path>` 读设备文件。
     * 支持单段 Range，供 ExoPlayer 拖动；仅监听 127.0.0.1，与 `/proxy` 同一威胁面。
     */
    private fun handleLocalFile(
        client: Socket,
        target: String,
        headers: Map<String, String>,
        assets: Boolean,
    ) {
        val params = LinkedHashMap<String, String>()
        parseQuery(target.substringAfter('?', ""), params)
        if (m3u8Token.isEmpty() || params["t"] != m3u8Token) {
            writeSimple(client, 403, "Forbidden", "text/plain; charset=utf-8", "Forbidden".toByteArray())
            return
        }
        val prefix = if (assets) ASSETS_PATH else FILE_PATH
        val rawPath = target.substringAfter(prefix).substringBefore('?')
        val path = Uri.decode(rawPath).trimStart('/')
        if (path.isEmpty() || path.contains('\u0000')) {
            writeSimple(client, 404, "Not Found", "text/plain; charset=utf-8", "Not Found".toByteArray())
            return
        }
        val assetBytes = if (assets) {
            if (!isSafeAssetPath(path)) null else appContext?.assets?.open(path)?.use { it.readBytes() }
        } else {
            null
        }
        val file = if (!assets) resolveAllowedFile(path) else null
        val total = when {
            assets -> assetBytes?.size?.toLong() ?: -1L
            else -> file?.length() ?: -1L
        }
        if (total < 0L) {
            writeSimple(client, 404, "Not Found", "text/plain; charset=utf-8", "Not Found".toByteArray())
            return
        }
        val rangeHeader = headers.entries.firstOrNull { it.key.equals("Range", ignoreCase = true) }?.value
        val range = parseByteRange(rangeHeader, total)
        val start = range?.first ?: 0L
        val end = range?.second ?: (total - 1L)
        val length = end - start + 1L
        val status = if (range != null) "206 Partial Content" else "200 OK"
        val contentType = guessContentType(path)
        runCatching {
            val out = BufferedOutputStream(client.getOutputStream())
            val head = buildString {
                append("HTTP/1.1 $status\r\n")
                append("Content-Type: $contentType\r\n")
                append("Content-Length: $length\r\n")
                append("Accept-Ranges: bytes\r\n")
                if (range != null) append("Content-Range: bytes $start-$end/$total\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(StandardCharsets.UTF_8))
            if (assets) {
                out.write(assetBytes!!, start.toInt(), length.toInt())
            } else {
                RandomAccessFile(file!!, "r").use { raf ->
                    raf.seek(start)
                    val buffer = ByteArray(16 * 1024)
                    var remaining = length
                    while (remaining > 0) {
                        val read = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        remaining -= read
                    }
                }
            }
            out.flush()
        }.onFailure { TLog.w(TAG) { "本地文件端点写出失败：${it.message}" } }
    }

    private fun isSafeAssetPath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith('/') || path.contains('\\') || path.contains('\u0000')) return false
        return path.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    /** `/file/` 只允许外部存储/应用外部目录，拒绝应用私有目录与路径遍历。 */
    private fun resolveAllowedFile(rawPath: String): File? {
        val normalized = rawPath.trimStart('/')
        if (normalized.isEmpty() || normalized.contains('\u0000')) return null
        val candidate = runCatching { File("/" + normalized).canonicalFile }.getOrNull() ?: return null
        val ctx = appContext ?: return null
        val roots = listOfNotNull(
            runCatching { android.os.Environment.getExternalStorageDirectory() }.getOrNull(),
            ctx.getExternalFilesDir(null),
            ctx.getExternalCacheDir(),
        ).mapNotNull { root -> runCatching { root.canonicalFile }.getOrNull() }
        val allowed = roots.any { root ->
            candidate == root || candidate.path.startsWith(root.path + File.separator)
        }
        return candidate.takeIf { allowed && it.isFile }
    }

    private fun parseByteRange(header: String?, total: Long): Pair<Long, Long>? {
        if (header.isNullOrBlank() || total <= 0L) return null
        val spec = header.trim().removePrefix("bytes=").substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val left = spec.substring(0, dash).trim()
        val right = spec.substring(dash + 1).trim()
        return runCatching {
            if (left.isEmpty()) {
                val suffix = right.toLong()
                if (suffix <= 0L) return null
                val start = (total - suffix).coerceAtLeast(0L)
                start to (total - 1L)
            } else {
                val start = left.toLong().coerceIn(0L, total - 1L)
                val end = if (right.isEmpty()) total - 1L else right.toLong().coerceIn(start, total - 1L)
                start to end
            }
        }.getOrNull()
    }

    private fun guessContentType(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "m3u8" -> "application/vnd.apple.mpegurl"
        "mpd" -> "application/dash+xml"
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "ts" -> "video/mp2t"
        "flv" -> "video/x-flv"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "html", "htm" -> "text/html; charset=utf-8"
        "json" -> "application/json; charset=utf-8"
        "js" -> "application/javascript; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        else -> "application/octet-stream"
    }

    private fun writeRedirect(client: Socket, location: String) {
        runCatching {
            val out = BufferedOutputStream(client.getOutputStream())
            val head = (
                "HTTP/1.1 302 Found\r\n" +
                    "Location: $location\r\n" +
                    "Content-Length: 0\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(StandardCharsets.UTF_8)
            out.write(head)
            out.flush()
        }.onFailure { TLog.w(TAG) { "m3u8 回源重定向写出失败：${it.message}" } }
    }

    @Suppress("UNCHECKED_CAST")
    private fun writeProxyResponse(client: Socket, result: Array<Any?>) {
        val status = (result[0] as? Number)?.toInt()?.takeIf { it in 100..599 } ?: 500
        val contentType = result[1]?.toString()?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        val body = result[2]
        val extraHeaders = if (result.size > 3) result[3] as? Map<*, *> else null

        // 对端（播放器/客户端）可能在响应回写期间主动断开（Broken pipe/连接重置），
        // 属正常取消场景，捕获并记录即可，不能让它抛到协程导致整机崩溃。
        runCatching {
            val out = BufferedOutputStream(client.getOutputStream())
            val head = buildString {
                append("HTTP/1.1 $status ${reasonPhrase(status)}\r\n")
                append("Content-Type: $contentType\r\n")
                extraHeaders?.forEach { (rawName, rawValue) ->
                    val name = rawName?.toString().orEmpty()
                    val value = rawValue?.toString().orEmpty()
                    if (name.isEmpty() || value.isEmpty()) return@forEach
                    if (name.equals("Content-Length", true) ||
                        name.equals("Transfer-Encoding", true) ||
                        name.equals("Connection", true)
                    ) {
                        return@forEach
                    }
                    append("$name: $value\r\n")
                }
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(StandardCharsets.UTF_8))
            out.flush()
            when (body) {
                is InputStream -> body.use { stream -> copyStream(stream, out) }
                is ByteArray -> out.write(body)
                is String -> out.write(body.toByteArray(StandardCharsets.UTF_8))
                null -> Unit
                else -> out.write(body.toString().toByteArray(StandardCharsets.UTF_8))
            }
            out.flush()
        }.onFailure { e ->
            TLog.w(TAG) { "spider 代理响应回写失败（对端可能已断开）：${e.message}" }
        }
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) output.write(buffer, 0, read)
        }
    }

    private fun writeSimple(client: Socket, status: Int, reason: String, contentType: String, body: ByteArray) {
        runCatching {
            val out = BufferedOutputStream(client.getOutputStream())
            val head = (
                "HTTP/1.1 $status $reason\r\n" +
                    "Content-Type: $contentType\r\n" +
                    "Content-Length: ${body.size}\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(StandardCharsets.UTF_8)
            out.write(head)
            out.write(body)
            out.flush()
        }.onFailure { TLog.w(TAG) { "代理响应写出失败：${it.message}" } }
    }

    private fun parseQuery(query: String, target: MutableMap<String, String>) {
        if (query.isEmpty()) return
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val rawKey = pair.substringBefore('=')
            val rawValue = if (pair.contains('=')) pair.substringAfter('=') else ""
            val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
            val value = runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue)
            if (key.isNotEmpty()) target[key] = value
        }
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        206 -> "Partial Content"
        301 -> "Moved Permanently"
        302 -> "Found"
        304 -> "Not Modified"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        416 -> "Range Not Satisfiable"
        500 -> "Internal Server Error"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        else -> "Status"
    }
}

/**
 * `proxy://do=...` → `<localProxyBase>?do=...`；非 proxy 地址或本地代理不可用时原样返回。
 *
 * 抽成纯函数以便单测：聚合解析（jar `MixWeb`/`MixDemo`）会把播放页包装成 `proxy://`
 * 内部地址交给宿主，WebView 无法加载该 scheme，嗅探前必须完成这次转换，
 * 否则表现为「能出详情但解析不出真实播放地址」（对齐 FongMi 的 proxy 转发）。
 */
internal fun toLocalProxyUrl(url: String, localProxyBase: String): String {
    val trimmed = url.trim()
    if (!trimmed.startsWith("proxy://", ignoreCase = true)) return url
    if (localProxyBase.isBlank()) return url
    return localProxyBase.trimEnd('/') + "?" + trimmed.substring(8)
}
