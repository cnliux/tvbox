package com.tvbox.app.spider

import com.tvbox.app.util.TLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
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
    // m3u8 播放列表上限 2MB：贴片剔除只需文本，超大列表直接回源。
    private const val MAX_M3U8_BYTES = 2 * 1024 * 1024
    // 去广告端点路径必须带点号扩展名（见 normalizePlaybackUrl 注释）；/m3u8 为旧路径兼容。
    private const val M3U8_PATH = "/ads.m3u8"
    private const val LEGACY_M3U8_PATH = "/m3u8"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeClients = AtomicInteger(0)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var boundPort: Int = -1

    /**
     * `/ads.m3u8` 端点访问令牌（启动时随机生成）：该端点会代请求任意源站播放列表，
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
        if (!trimmed.startsWith("proxy://", ignoreCase = true)) return url
        val port = ensureStarted()
        if (port <= 0) return url
        return "http://$HOST:$port/proxy?" + trimmed.substring(8)
    }

    /** 供 JsEnv.getProxyUrl 等调用：返回不带问号的本地代理地址前缀。 */
    fun jsProxyUrl(): String = baseUrl()

    /**
     * 播放直链统一规范化：先解 `proxy://`，再把 m3u8 直链套上本地 `/ads.m3u8` 去广告端点。
     * 端点内检测不到贴片会 302 回源，正常源零影响；服务起不来时原样返回。
     */
    fun normalizePlaybackUrl(url: String): String {
        val resolved = resolveIfProxy(url)
        // 已是本代理的 m3u8 端点地址（如 spider 直接吐出）：不再套一层，避免自引用重定向环。
        if (resolved.startsWith("http://$HOST:", true) && resolved.contains(M3U8_PATH + "?")) return resolved
        if (!resolved.contains("m3u8", ignoreCase = true)) return resolved
        if (!resolved.startsWith("http://", true) && !resolved.startsWith("https://", true)) return resolved
        val port = ensureStarted()
        if (port <= 0) return resolved
        val encoded = java.net.URLEncoder.encode(resolved, "UTF-8")
        // 端点路径必须带「.m3u8」点号扩展名：Media3 Util.inferContentType 按 lastPathSegment
        // 的最后一个 '.' 之后的扩展名判定 HLS；裸 `/m3u8`（无点）会被判为普通 progressive 流，
        // 播放器把 m3u8 文本当容器嗅探失败，直接报 E-301（所有 m3u8 内容无法播放）。
        return "http://$HOST:$port$M3U8_PATH?t=$m3u8Token&u=$encoded"
    }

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
        if (target.startsWith(M3U8_PATH) || target.startsWith(LEGACY_M3U8_PATH)) {
            handleM3u8(client, target)
            return
        }
        if (!target.startsWith("/proxy")) {
            writeSimple(client, 404, "Not Found", "text/plain; charset=utf-8", "Not Found".toByteArray())
            return
        }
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
     * `/ads.m3u8?u=<源地址>`：拉取源播放列表 → [M3u8AdFilter] 剔贴片 → 回写重打包结果。
     * 未检出广告 / 拉取失败一律 302 回源，保证「去广告」永不劣化原始播放链路。
     */
    private fun handleM3u8(client: Socket, target: String) {
        val params = LinkedHashMap<String, String>()
        parseQuery(if (target.contains('?')) target.substringAfter('?') else "", params)
        // 令牌校验：/m3u8 会代请求任意 http(s) 源，只有本进程拼出的地址才持有 token。
        if (m3u8Token.isEmpty() || params["t"] != m3u8Token) {
            writeSimple(client, 403, "Forbidden", "text/plain; charset=utf-8", "Forbidden".toByteArray())
            return
        }
        val source = params["u"].orEmpty()
        val httpUrl = source.toHttpUrlOrNull()
        if (httpUrl == null) {
            writeSimple(client, 400, "Bad Request", "text/plain; charset=utf-8", "Bad m3u8 url".toByteArray())
            return
        }
        val text = runCatching {
            val request = okhttp3.Request.Builder()
                .url(httpUrl)
                .header(
                    "User-Agent",
                    com.tvbox.app.data.network.GlobalUserAgent.valueForHost(httpUrl.host)
                        .ifBlank { com.tvbox.app.domain.UserAgentSetting.Default },
                )
                .header("Referer", "${httpUrl.scheme}://${httpUrl.host}/")
                .build()
            com.tvbox.app.data.network.HttpClients.default.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else response.body?.let { body ->
                    val bytes = readLimited(body.byteStream(), MAX_M3U8_BYTES)
                    String(bytes, StandardCharsets.UTF_8)
                }
            }
        }.onFailure { TLog.w(TAG) { "m3u8 拉取失败：${it.message}" } }.getOrNull()
        val filtered = text?.let { M3u8AdFilter.stripAds(it, source) }
        if (filtered == null) {
            writeRedirect(client, source)
            return
        }
        TLog.i(TAG) { "m3u8 贴片已剔除 host=${httpUrl.host}" }
        writeSimple(client, 200, "OK", "application/vnd.apple.mpegurl", filtered.toByteArray(StandardCharsets.UTF_8))
    }

    private fun readLimited(stream: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (total < limit) {
            val read = stream.read(buffer, 0, minOf(buffer.size, limit - total))
            if (read < 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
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
