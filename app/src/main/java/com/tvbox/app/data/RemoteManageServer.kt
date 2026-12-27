package com.tvbox.app.data

import com.tvbox.app.util.TLog
import com.tvbox.app.domain.RemoteManagePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class RemoteManageSession(
    val url: String,
    val host: String,
    val port: Int,
    val token: String = "",
)

/** 视频源管理列表里的一行（包含已屏蔽的源）。 */
data class RemoteManageVideoSource(
    val id: String,
    val name: String,
    val url: String,
    val blocked: Boolean,
    val isHome: Boolean,
    val latencyMs: Long?,
)

data class RemoteManageSite(
    val id: String,
    val name: String,
    val blocked: Boolean,
)

/** 远程管理网页一次渲染所需的全部数据快照。 */
data class RemoteManageSnapshot(
    val videoSources: List<RemoteManageVideoSource> = emptyList(),
    /** 订阅源记录：远程页可切换、重新同步与删除。 */
    val subscriptions: List<RemoteManageSubscription> = emptyList(),
    /** 当前生效的订阅 id；空串表示未指定。 */
    val activeSubscriptionId: String = "",
    val customLiveUrls: List<String> = emptyList(),
    /** 电视直播默认源下标（-1 表示未设置），与设置页同一份配置。 */
    val liveDefaultIndex: Int = -1,
    val sites: List<RemoteManageSite> = emptyList(),
    val blockedVideoCategories: List<String> = emptyList(),
    val knownVideoCategories: List<String> = emptyList(),
    /** 网页最近一次“获取分类”的视频源；为空表示尚未获取。 */
    val categorySourceId: String = "",
    val categorySourceName: String = "",
    /** 当前电视所在页面，供手机端遥控面板确认指令会落到哪里。 */
    val remoteScreenLabel: String = "",
    /** 收藏/历史同步端点的 JSON 原文（由 ViewModel 序列化后注入）。 */
    val favoritesJson: String = "[]",
    val historyJson: String = "[]",
)

/** 手机网页提交的一次管理操作。 */
data class RemoteManageRequest(
    val action: String,
    val id: String = "",
    val name: String = "",
    val url: String = "",
    val value: String = "",
    val content: String = "",
)

/** 远程页展示的订阅源记录（不含导入明细，仅计数）。 */
data class RemoteManageSubscription(
    val id: String,
    val name: String,
    val url: String,
    val videoCount: Int,
    val liveCount: Int,
)

/**
 * 局域网远程管理服务。
 *
 * 服务始终监听内网（0.0.0.0）并展示检测到的内网 IP 地址。因为是纯局域网应用，
 * 不再做 token 鉴权，手机端用电视上展示的网址即可直接管理视频源、直播源等。
 * 写操作（POST）带 [RemoteManagePolicy.isPostOriginAllowed] 的 CSRF 防护：
 * 浏览器跨站表单提交的 Origin/Referer 与 Host 不符会被拒绝，局域网工具类客户端不受影响。
 */
class RemoteManageServer(
    private val snapshot: () -> RemoteManageSnapshot,
    private val onSubmit: suspend (RemoteManageRequest) -> String?,
) {
    /** blocked-categories.json 的编解码器：pretty 输出保持与旧手工拼接一致的可读格式。 */
    private val jsonCodec = Json { prettyPrint = true }

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var authToken: String = ""
    private val activeClients = AtomicInteger(0)

    /** 在途客户端 socket，stop() 时主动关闭，让阻塞在 readLine() 的协程立即退出。 */
    private val activeSockets = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())

    /** 网页遥控最后按压（down/repeat）的时间戳，用于 5 秒未续发自动松开（长按键兜底）。 */
    private val lastKeyPressAtMs = ConcurrentHashMap<String, Long>()

    /**
     * 服务私有的协程作用域：acceptLoop 与每个客户端都作为它的子协程。
     * 不能复用外部传入的 viewModelScope —— 关闭远程管理对话框时 stop() 只该停掉本服务，
     * 且外部 scope 仍存活会让在途 client 协程继续跑 15s 并调用 onSubmit 修改设置。
     */
    @Volatile
    private var serverScope: CoroutineScope = newServerScope()

    /**
     * 服务世代号：stop() 递增一次，start() 全程持有自己的世代并在关键节点校验。
     * 若 start() 执行期间外部又调用了 stop()（打开对话框后立即关闭），世代失配，
     * start() 会关闭刚创建的 socket/scope 并抛错退出，避免留下无引用可停的存活 HTTP 服务。
     */
    private val generation = AtomicInteger(0)

    private fun newServerScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun start(): RemoteManageSession = withContext(Dispatchers.IO) {
        stop()
        val myGeneration = generation.get()
        val socket = createServerSocket()
        if (generation.get() != myGeneration) {
            runCatching { socket.close() }
            throw IllegalStateException("远程管理服务已停止")
        }
        serverSocket = socket
        // stop() 取消了旧 scope，这里重建一个可复用的（CoroutineScope 取消后不能再次 launch）。
        val scope = newServerScope()
        serverScope = scope
        val host = RemoteManagePolicy.displayHost(localIpv4Address())
        val token = java.util.UUID.randomUUID().toString().replace("-", "")
        authToken = token
        scope.launch {
            acceptLoop(socket, myGeneration)
        }
        if (generation.get() != myGeneration) {
            runCatching { socket.close() }
            runCatching { scope.cancel() }
            throw IllegalStateException("远程管理服务已停止")
        }
        RemoteManageSession(
            url = "http://$host:${socket.localPort}/?token=$token",
            host = host,
            port = socket.localPort,
            token = token,
        )
    }

    fun stop() {
        // 先关监听 socket 让 accept() 立即抛异常退出循环，再关闭在途客户端并取消整个私有作用域。
        generation.incrementAndGet()
        authToken = ""
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeSockets.toList().forEach { socket -> runCatching { socket.close() } }
        activeSockets.clear()
        runCatching { serverScope.cancel() }
    }

    /** 别名，方便生命周期组件以 shutdown() 语义调用。 */
    fun shutdown() = stop()

    private suspend fun acceptLoop(socket: ServerSocket, myGeneration: Int) {
        val loopScope = serverScope
        while (loopScope.isActive && !socket.isClosed && generation.get() == myGeneration) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            if (activeClients.incrementAndGet() > MAX_CONCURRENT_CLIENTS) {
                activeClients.decrementAndGet()
                runCatching { client.close() }
                continue
            }
            // 作为 serverScope 的子协程：stop() 时会被一并取消，关闭对话框后不再改配置。
            loopScope.launch {
                try {
                    runCatching { handleClient(client) }
                } finally {
                    activeClients.decrementAndGet()
                    runCatching { client.close() }
                }
            }
        }
    }

    private suspend fun handleClient(client: Socket) {
        client.use { socket ->
            activeSockets.add(socket)
            try {
                runCatching { socket.soTimeout = CLIENT_READ_TIMEOUT_MS }
                val input = socket.getInputStream()
                val requestLine = try {
                    readLineBytes(input, MAX_REQUEST_LINE_BYTES)?.let { String(it, StandardCharsets.UTF_8) }.orEmpty()
                } catch (_: RequestLineTooLong) {
                    writeHtmlResponse(socket, "请求行超限，已拒绝。", status = "400 Bad Request")
                    return
                }
                if (requestLine.isBlank()) return
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0).orEmpty()
                val target = parts.getOrNull(1).orEmpty()
                val headers = mutableMapOf<String, String>()
                var headerLines = 0
                while (true) {
                    val lineBytes = try {
                        readLineBytes(input, RemoteManagePolicy.MAX_HEADER_LINE_CHARS)
                    } catch (_: RequestLineTooLong) {
                        writeHtmlResponse(socket, "请求头部超限，已拒绝。", status = "400 Bad Request")
                        return
                    } ?: break
                    if (lineBytes.isEmpty()) break
                    // PF-3：单行超长或头部行数超限直接 400 并断开，防超大头部洪泛耗尽内存。
                    headerLines++
                    if (headerLines > RemoteManagePolicy.MAX_HEADER_LINES) {
                        writeHtmlResponse(socket, "请求头部超限，已拒绝。", status = "400 Bad Request")
                        return
                    }
                    val line = String(lineBytes, StandardCharsets.UTF_8)
                    val separator = line.indexOf(':')
                    if (separator > 0) {
                        headers[line.substring(0, separator).trim().lowercase()] =
                            line.substring(separator + 1).trim()
                    }
                }

                val requestToken = queryValue(target, "token")
                    ?: headers["x-remote-token"]
                    ?: cookieValue(headers["cookie"], "tvbox_remote_token")
                if (authToken.isEmpty() || requestToken != authToken) {
                    writeSimple(client, 403, "Forbidden", "text/plain; charset=utf-8", "Forbidden".toByteArray())
                    return
                }
                if (!RemoteManagePolicy.isHostAllowed(headers["host"])) {
                    writeSimple(client, 403, "Forbidden", "text/plain; charset=utf-8", "Forbidden".toByteArray())
                    return
                }

                when (method) {
                    "GET" -> when {
                        // 只读状态端点，开放访问。
                        target.startsWith("/blocked-categories.json") ->
                            writeJsonResponse(socket, blockedCategoriesJson())
                        target.startsWith("/favorites.json") ->
                            writeJsonResponse(socket, safeSnapshot().favoritesJson)
                        target.startsWith("/history.json") ->
                            writeJsonResponse(socket, safeSnapshot().historyJson)
                        // 网页遥控：媒体状态（真实播放进度/时长/倍速），只读开放访问。
                        target.startsWith("/remote/status") ->
                            writeJsonResponse(socket, remoteStatusJson())
                        // 网页遥控：独立遥控器页面（D-pad + 数字键 + 播放控制）。
                        target.substringBefore('?') == "/remote" || target.substringBefore('?') == "/remote/" ->
                            writeHtmlResponse(socket, remotePage())
                        // 网页遥控：控制指令（play/pause/seek/speed/next/prev/repeat/key）。
                        // 走 GET + JSON 响应，避免 POST 表单 303 重载整个页面；局域网工具类客户端开放。
                        target.startsWith("/remote/") -> {
                            if (!RemoteManagePolicy.isPostOriginAllowed(
                                    origin = headers["origin"],
                                    referer = headers["referer"],
                                    host = headers["host"],
                                )
                            ) {
                                writeSimple(client, 403, "Forbidden", "text/plain; charset=utf-8", "Forbidden".toByteArray())
                                return
                            }
                            handleRemoteControl(socket, target)
                        }
                        else ->
                            writeHtmlResponse(socket, page(queryValue(target, "message")))
                    }
                    "POST" -> {
                        // PF-2 CSRF：浏览器跨站表单 POST 必带 Origin/Referer，host 与请求 Host
                        // 不一致一律 403；不带浏览器头的局域网工具类客户端仍按原样放行。
                        if (!RemoteManagePolicy.isPostOriginAllowed(
                                origin = headers["origin"],
                                referer = headers["referer"],
                                host = headers["host"],
                            )
                        ) {
                            writeHtmlResponse(socket, "跨站请求已拒绝。", status = "403 Forbidden")
                            return
                        }
                        val declaredLength = headers["content-length"]?.toLongOrNull() ?: 0L
                        if (declaredLength < 0) {
                            writeHtmlResponse(socket, "请求体长度不合法，已拒绝。", status = "400 Bad Request")
                            return
                        }
                        if (declaredLength > MAX_REQUEST_BODY_BYTES) {
                            writeHtmlResponse(socket, "请求体过大，已拒绝。", status = "413 Payload Too Large")
                            return
                        }
                        val body = String(readBodyBytes(input, declaredLength.toInt()), StandardCharsets.UTF_8)
                        val form = parseForm(body)
                        val request = RemoteManageRequest(
                            action = form["action"].orEmpty(),
                            id = form["id"].orEmpty(),
                            name = form["name"].orEmpty(),
                            url = form["url"].orEmpty(),
                            value = form["value"].orEmpty(),
                            content = form["content"].orEmpty(),
                        )
                        // onSubmit 抛错时只回稳定文案，不把异常原文（可能含 URL/凭据）写进页面。
                        val message = runCatching { onSubmit(request) }
                            .getOrElse { "操作失败（${it.javaClass.simpleName}）" }
                            ?: "操作成功"
                        // 视频源相关操作后带 #video 锚点回页，避免跳回顶部看不到展开的分类。
                        val anchor = if (
                            request.action.startsWith("source-") ||
                            request.action.startsWith("category-") ||
                            request.action.startsWith("video-") ||
                            request.action.startsWith("subscription-")
                        ) {
                            "#video"
                        } else {
                            ""
                        }
                        val location = "/?" +
                            "message=" + URLEncoder.encode(message, StandardCharsets.UTF_8.name()) + anchor
                        writeRedirect(socket, location)
                    }
                    else -> writeHtmlResponse(socket, "不支持的请求。", status = "405 Method Not Allowed")
                }
            } finally {
                activeSockets.remove(socket)
            }
        }
    }

    /** snapshot() 由外部注入，可能因设置读取失败而抛错；失败时退化为空白页面而不是断开连接。 */
    private fun safeSnapshot(): RemoteManageSnapshot =
        runCatching { snapshot() }.getOrDefault(RemoteManageSnapshot())

    private class RequestLineTooLong : Exception()

    /** 按字节读取一行（CRLF/LF），超过 maxBytes 抛 [RequestLineTooLong]；EOF 返回 null。 */
    private fun readLineBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toByteArray()
            if (b == '\n'.code) return out.toByteArray()
            if (b == '\r'.code) continue
            if (out.size() >= maxBytes) throw RequestLineTooLong()
            out.write(b)
        }
    }

    /** 按 Content-Length 字节数读取请求体，再按 UTF-8 解码，避免非 ASCII 字符读不满阻塞。 */
    private fun readBodyBytes(input: InputStream, contentLength: Int): ByteArray {
        if (contentLength <= 0) return ByteArray(0)
        val safeLength = contentLength.coerceAtMost(MAX_REQUEST_BODY_BYTES.toInt())
        val body = ByteArray(safeLength)
        var readTotal = 0
        while (readTotal < safeLength) {
            val read = input.read(body, readTotal, safeLength - readTotal)
            if (read <= 0) break
            readTotal += read
        }
        return if (readTotal == safeLength) body else body.copyOf(readTotal)
    }

    private fun writeSimple(socket: Socket, code: Int, reason: String, contentType: String, body: ByteArray) {
        writeHttpResponse(socket, "$code $reason", contentType, body)
    }

    private fun writeHtmlResponse(socket: Socket, body: String, status: String = "200 OK") {
        writeHttpResponse(socket, status, "text/html; charset=utf-8", body.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeJsonResponse(socket: Socket, json: String) {
        writeHttpResponse(socket, "200 OK", "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
    }

    /**
     * 统一响应写出：头部与 body 走同一个输出流，且不能提前关闭它。
     *
     * 旧实现用 `BufferedWriter(...).use {}` 写头部，use 结束会级联关闭底层
     * `socket.getOutputStream()`，随后再对该流写 body 会抛 "Stream closed" 或丢失响应体；
     * 这里改为一次性写出并只 flush，不关闭（socket 由 handleClient 的 `client.use` 统一关闭）。
     */
    private fun writeHttpResponse(socket: Socket, status: String, contentType: String, body: ByteArray) {
        val out = java.io.BufferedOutputStream(socket.getOutputStream())
        val cookie = if (authToken.isNotEmpty()) "Set-Cookie: tvbox_remote_token=$authToken; Path=/; HttpOnly; SameSite=Strict\r\n" else ""
        val header = (
            "HTTP/1.1 $status\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${body.size}\r\n" +
                cookie +
                "Connection: close\r\n" +
                "\r\n"
            ).toByteArray(StandardCharsets.UTF_8)
        out.write(header)
        out.write(body)
        out.flush()
    }

    /** PF-11：用 kotlinx.serialization 生成，换行等控制字符由序列化器正确转义，不再手工拼 JSON。 */
    private fun blockedCategoriesJson(): String {
        val categories = safeSnapshot().blockedVideoCategories
        val payload = buildJsonObject {
            put("version", 1)
            put("updatedAtMs", System.currentTimeMillis())
            putJsonArray("categories") { categories.forEach { add(JsonPrimitive(it)) } }
        }
        return jsonCodec.encodeToString<JsonObject>(payload) + "\n"
    }

    /**
     * 网页遥控控制端口的统一出口。路径形如：
     * - /remote/action/{action}?value=…&id=…&name=… ：通用控制指令（play/pause/seek/speed/next/prev/repeat…）
     * - /remote/key/{key}/{phase} ：遥控键（方向/OK/BACK/数字），phase 为 down/repeat/up。
     * 复用注入的 onSubmit（映射到 handleRemoteManageRequest），但以 JSON 返回，避免整页重载。
     */
    private suspend fun handleRemoteControl(socket: Socket, target: String) {
        val path = target.substringAfter("/remote/").substringBefore('?')
        val seg = path.split("/")
        val request = if (seg.firstOrNull() == "key") {
            RemoteManageRequest(
                action = "remote-key",
                id = seg.getOrNull(1).orEmpty(),
                value = seg.getOrNull(2).orEmpty(),
            )
        } else if (seg.firstOrNull() == "action") {
            RemoteManageRequest(
                action = "remote-" + seg.getOrNull(1).orEmpty(),
                value = queryValue(target, "value").orEmpty(),
                id = queryValue(target, "id").orEmpty(),
                name = queryValue(target, "name").orEmpty(),
            )
        } else {
            null
        }
        if (request == null) {
            writeJsonResponse(socket, jsonText { put("ok", false); put("message", "未知遥控指令。") })
            return
        }
        // 长按自动松开：按「客户端 + 按键」维护最后按压时间，避免多客户端并发长按互相干扰。
        val pressKey = "${socket.inetAddress?.hostAddress.orEmpty()}:${request.id}"
        if (request.action == "remote-key" && request.value == "down") {
            lastKeyPressAtMs[pressKey] = System.currentTimeMillis()
        }
        if (request.action == "remote-key" && request.value == "repeat") {
            val last = lastKeyPressAtMs[pressKey]
            if (last != null && System.currentTimeMillis() - last > REMOTE_KEY_AUTO_RELEASE_MS) {
                runCatching { onSubmit(request.copy(value = "up")) }
            }
            lastKeyPressAtMs[pressKey] = System.currentTimeMillis()
        }
        if (request.action == "remote-key" && request.value == "up") {
            lastKeyPressAtMs.remove(pressKey)
        }
        val result = runCatching { onSubmit(request) }
        val ok = result.isSuccess
        val message = result.getOrElse { "操作失败（${it.javaClass.simpleName}）" }
        writeJsonResponse(socket, jsonText {
            put("ok", ok)
            put("message", message)
        })
    }

    /** 当前媒体的实时状态：真实位置/时长/倍速来自 UI 层登记的播放宿主，元信息来自快照。 */
    private fun remoteStatusJson(): String {
        val registry = com.tvbox.app.ui.RemotePlaybackRegistry
        val host = registry.host
        val snapshot = safeSnapshot()
        val payload = buildJsonObject {
            put("active", host != null)
            put("title", registry.title)
            put("subtitle", registry.subtitle)
            put("poster", registry.posterUrl ?: "")
            put("speed", registry.speed)
            put("screen", snapshot.remoteScreenLabel)
            if (host != null) {
                put("playing", host.wantsToPlay)
                put("positionMs", host.progress.positionMs)
                put("durationMs", host.progress.durationMs)
                put("bufferedMs", host.progress.bufferedMs)
                // 直播/未就绪无法 seek：有明确时长且已就绪才认为可拖进度。
                put("canSeek", host.progress.durationMs > 0L)
            } else {
                put("playing", false)
                put("positionMs", 0L)
                put("durationMs", 0L)
                put("bufferedMs", 0L)
                put("canSeek", false)
            }
        }
        return jsonCodec.encodeToString<JsonObject>(payload) + "\n"
    }

    private inline fun jsonText(
        block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): String = buildJsonObject(block).toString() + "\n"

    private fun writeRedirect(socket: Socket, location: String) {
        // 同样不提前关闭底层输出流，交给 client.use 统一释放。
        val out = java.io.BufferedOutputStream(socket.getOutputStream())
        val cookie = if (authToken.isNotEmpty()) "Set-Cookie: tvbox_remote_token=$authToken; Path=/; HttpOnly; SameSite=Strict\r\n" else ""
        out.write(
            (
                "HTTP/1.1 303 See Other\r\n" +
                    "Location: $location\r\n" +
                    "Content-Length: 0\r\n" +
                    cookie +
                    "Connection: close\r\n" +
                    "\r\n"
                ).toByteArray(StandardCharsets.UTF_8),
        )
        out.flush()
    }

    private fun page(message: String?): String {
        val data = safeSnapshot()
        val html = """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover" />
              <meta name="theme-color" content="#0b0f18" />
              <title>聚合视频 · 远程管理</title>
              <style>
                :root {
                  --bg:#0b0f18; --panel:#141c2c; --panel2:#101725; --line:#26324a;
                  --ink:#eef3fb; --dim:#8fa0bd; --faint:#5f6f8c;
                  --accent:#2ee6bd; --accent2:#12b495; --accent-ink:#04241d;
                  --danger:#ff9a94; --danger-bg:#3a1f24; --ok-bg:#12352c;
                }
                * { box-sizing:border-box; -webkit-tap-highlight-color:transparent; }
                html { color-scheme:dark; }
                body { margin:0; font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;
                  background:var(--bg); color:var(--ink); line-height:1.5; }
                .glow { position:fixed; top:0; left:0; right:0; height:340px; pointer-events:none;
                  background:radial-gradient(60% 100% at 18% 0%, rgba(46,230,189,.14), transparent 70%),
                             radial-gradient(50% 90% at 85% 0%, rgba(77,168,255,.10), transparent 70%); }
                main { position:relative; max-width:860px; margin:0 auto; padding:22px 16px 40px; }
                header.top { display:flex; align-items:center; justify-content:space-between; gap:12px; }
                .brand { display:flex; align-items:center; gap:12px; }
                .logo { width:44px; height:44px; border-radius:13px; display:flex; align-items:center;
                  justify-content:center; background:linear-gradient(135deg, var(--accent), #18b7ff);
                  color:var(--accent-ink); font-size:16px; font-weight:900; }
                h1 { font-size:20px; margin:0; letter-spacing:.5px; }
                .brand-sub { margin:1px 0 0; font-size:12px; color:var(--dim); }
                .refresh { text-decoration:none; color:var(--dim); border:1px solid var(--line);
                  background:var(--panel2); padding:9px 15px; border-radius:999px; font-size:13px; font-weight:600; }
                .refresh:active { color:var(--accent); border-color:var(--accent); }
                .hint { color:var(--dim); font-size:13px; margin:14px 2px 0; }
                .message { background:var(--ok-bg); border:1px solid #2f6b58; color:#9ff2d8;
                  border-radius:13px; padding:11px 14px; margin-top:12px; font-size:14px; }
                .message::before { content:"✓ "; font-weight:800; }
                /* 远程搜索条：手机输入关键词，电视搜索页立即出结果 */
                .searchbar { display:flex; gap:8px; margin-top:14px; }
                .searchbar input { flex:1; min-width:0; }
                .searchbar button { white-space:nowrap; }
                /* ── 标签栏：位于分区上方，点击切换分区，默认停留在视频源 ── */
                nav.tabs { display:flex; gap:4px; padding:5px; margin-top:14px;
                  background:var(--panel2); border:1px solid var(--line); border-radius:14px; }
                nav.tabs a { flex:1; text-align:center; text-decoration:none; color:var(--dim);
                  font-weight:700; font-size:14px; padding:11px 0; border-radius:12px;
                  transition:color .15s, background .15s; }
                nav.tabs a:hover { color:var(--ink); }
                nav.tabs a.active { color:var(--accent-ink); background:linear-gradient(135deg, var(--accent), var(--accent2)); }
                section.panel { display:none; background:var(--panel); border:1px solid var(--line);
                  border-radius:18px; padding:18px 16px; margin-top:14px; box-shadow:0 10px 30px rgba(3,8,18,.35); }
                section.panel.active { display:block; animation:fade .18s ease; }
                @keyframes fade { from { opacity:0; transform:translateY(4px); } to { opacity:1; } }
                /* 视频源行下方就地展开的分类选择块 */
                .cats { margin:2px 4px 14px; padding:12px 14px; background:var(--panel2);
                  border:1px solid var(--line); border-radius:13px; }
                .cats-title { color:var(--accent); font-size:13px; font-weight:700; margin:0 0 2px; }
                .panel > h2 { font-size:16px; margin:0; display:flex; align-items:center; gap:8px; flex-wrap:wrap; }
                .panel > h2 .count { font-size:11px; color:var(--accent); background:rgba(46,230,189,.12);
                  border:1px solid rgba(46,230,189,.35); border-radius:999px; padding:2px 9px; font-weight:600; }
                .panel > p.lead { color:var(--dim); font-size:13px; margin:6px 0 12px; }
                .row { display:flex; align-items:center; gap:8px; padding:11px 4px; border-top:1px solid var(--line); flex-wrap:wrap; }
                .row:first-of-type { border-top:0; }
                .grow { flex:1; min-width:0; }
                .name { font-weight:700; word-break:break-all; }
                .url { color:var(--dim); font-size:12px; word-break:break-all; margin-top:2px; }
                .tag { color:#6ad6a8; font-size:11px; background:#17392f; border:1px solid #2b5c4b;
                  border-radius:999px; padding:1px 8px; margin:4px 4px 0 0; display:inline-block; }
                .tag.off { color:var(--danger); background:var(--danger-bg); border-color:#5c2f34; }
                .row form { display:inline-flex; margin-left:6px; }
                input, textarea { border:1px solid #3a4a68; border-radius:11px; padding:11px 12px; font-size:14px;
                  background:#0e1524; color:var(--ink); font-family:inherit; }
                input:focus, textarea:focus { outline:none; border-color:var(--accent);
                  box-shadow:0 0 0 3px rgba(46,230,189,.15); }
                input.text, textarea.text { width:100%; }
                textarea { margin-top:8px; resize:vertical; }
                button { border:0; border-radius:999px; padding:9px 15px; font-size:13px; font-weight:700;
                  color:var(--accent-ink); background:linear-gradient(135deg, var(--accent), var(--accent2)); cursor:pointer; }
                button:active { transform:scale(.97); }
                button.ghost { background:#22304a; color:var(--ink); border:1px solid var(--line); }
                button.danger { background:var(--danger-bg); color:var(--danger); border:1px solid #5c2f34; }
                .form-row { display:flex; gap:8px; margin-top:10px; flex-wrap:wrap; align-items:center; }
                .form-row input { flex:1; min-width:140px; }
                .empty { color:var(--faint); font-size:13px; text-align:center; padding:16px 0;
                  border:1px dashed var(--line); border-radius:12px; }
                .chips { display:flex; flex-wrap:wrap; gap:8px; margin-top:10px; }
                .chips form { display:inline-flex; }
                .chip { background:#22304a; color:var(--ink); border-radius:999px; padding:9px 15px;
                  font-weight:600; font-size:13px; border:1px solid var(--line); }
                .chip.blocked { background:var(--danger-bg); color:var(--danger); text-decoration:line-through;
                  border-color:#5c2f34; }
                a { color:#6ad6a8; }
                footer { color:var(--faint); font-size:12px; margin-top:26px; text-align:center; }
                .divider { height:1px; background:var(--line); margin:16px 0; }
                .sub { color:var(--dim); font-size:13px; font-weight:700; margin:14px 2px 2px; }
                .subcard { margin:12px 0 4px; padding:14px 16px; border-radius:16px;
                  background:linear-gradient(135deg, rgba(46,230,189,.16), rgba(46,230,189,.04));
                  border:1px solid rgba(46,230,189,.35); }
                .subcard-label { color:var(--accent); font-size:12px; font-weight:700; letter-spacing:1px; }
                .subcard-name { color:var(--ink); font-size:18px; font-weight:800; margin-top:3px; word-break:break-all; }
                .subcard-meta { color:var(--dim); font-size:12px; margin-top:4px; }
                pre.tpl { margin:6px 0 10px; padding:10px 12px; background:#0e1524; border:1px solid var(--line);
                  border-radius:11px; color:var(--dim); font-size:12px; font-family:ui-monospace,Consolas,monospace;
                  overflow-x:auto; white-space:pre; }
                code { background:#0e1524; border:1px solid var(--line); border-radius:6px; padding:0 5px;
                  font-size:12px; font-family:ui-monospace,Consolas,monospace; color:var(--accent); }
              </style>
            </head>
            <body>
              <div class="glow"></div>
              <main>
                <header class="top">
                  <div class="brand">
                    <span class="logo">▶</span>
                    <div>
                      <h1>聚合视频</h1>
                      <p class="brand-sub">局域网远程管理</p>
                    </div>
                  </div>
                  <a class="refresh" href="/">刷新</a>
                </header>
                <p class="hint">与电视处于同一局域网即可使用，所有修改立即同步到电视并保存。视频源与 IPTV 分区管理，互不影响。</p>
                ${message?.takeIf { it.isNotBlank() }?.let { "<div class=\"message\">${it.htmlEscape()}</div>" }.orEmpty()}
                <form class="searchbar" method="post" action="/">
                  <input type="hidden" name="action" value="search-submit" />
                  <input name="value" placeholder="输入片名，电视立即搜索" autocomplete="off" />
                  <button type="submit">远程搜索</button>
                </form>

                <nav class="tabs">
                  <a href="#video" data-tab="video" class="active">视频源</a>
                  <a href="#iptv" data-tab="iptv">IPTV 直播</a>
                  <a href="#platform" data-tab="platform">平台站点</a>
                  <a href="#remote" data-tab="remote">遥控/同步</a>
                </nav>

                <!-- ═══════════ IPTV（直播源 / EPG 节目单）— 独立标签分区 ═══════════ -->
                <section class="panel" id="iptv">
                  <h2>IPTV 直播源 <span class="count">${data.customLiveUrls.size} 个 · M3U / TXT</span></h2>
                  <p class="lead">电视直播频道来源，与点播视频源相互独立、互不影响。留空则使用内置频道。</p>
                  ${if (data.customLiveUrls.isEmpty()) {
                      "<p class=\"empty\">暂无自定义直播源。</p>"
                  } else {
                      data.customLiveUrls.joinToString("") { url ->
                          itemRow(
                              title = "直播源",
                              subtitle = url,
                              tag = "",
                              actions = "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"live-delete\" />" +
                                  "<input type=\"hidden\" name=\"url\" value=\"${url.htmlEscape()}\" />" +
                                  "<button class=\"danger\">删除</button></form>",
                          )
                      }
                  }}
                  ${addForm("live-add", "", "直播源地址（M3U/TXT），每行一个", "添加直播源")}
                  <div class="divider"></div>
                  ${liveDefaultBlock(data)}
                </section>

                <!-- ═══════════ 平台站点（虎牙/斗鱼等） ═══════════ -->
                <section class="panel" id="platform">
                  <h2>平台直播站点 <span class="count">${data.sites.size} 个</span></h2>
                  ${if (data.sites.isEmpty()) {
                      "<p class=\"empty\">站点列表暂不可用。</p>"
                  } else {
                      data.sites.joinToString("") { site ->
                          itemRow(
                              title = site.name,
                              subtitle = if (site.blocked) "已删除（可在本页恢复）" else "可用",
                              tag = if (site.blocked) "已删除" else "启用",
                              actions = toggleForm(
                                  action = "site-toggle",
                                  id = site.id,
                                  value = "",
                                  label = if (site.blocked) "恢复" else "删除",
                                  valueName = "value",
                              ),
                          )
                      }
                  }}
                </section>

                <!-- ═══════════ 视频源（点播 / MacCms 接口）— 订阅输入在上、接口列表在底部 ═══════════ -->
                <section class="panel active" id="video">
                  <h2>视频源 <span class="count">${data.videoSources.size} 个 · 点播接口</span></h2>
                  <p class="lead">上方填写订阅地址或接口信息，下方管理已添加的视频源接口；
                    点击某一源的“分类”即可在该源下方展开分类，点击分类进行屏蔽/恢复。</p>
                  ${subscriptionBlock(data)}
                  <p class="url">通过订阅地址导入（支持 JSON 与 TVBox 格式）</p>
                  <form method="post">
                    <input type="hidden" name="action" value="source-import" />
                    <input class="text" name="url" placeholder="https://example.com/config.json" autocomplete="off" />
                    <textarea class="text" name="content" rows="3" placeholder="也可以直接粘贴配置内容"></textarea>
                    <div class="form-row"><button>导入订阅</button></div>
                  </form>
                  ${addForm("video-add", "接口名称", "MacCms 地址，例如 https://example.com/api.php/provide/vod", "添加接口")}
                  <div class="form-row">
                    ${toggleForm("source-test", "", "全部测速并排序")}
                  </div>
                  ${blockedCategoryBlock(data)}
                  <p class="sub">视频源接口（${data.videoSources.size} 个）</p>
                  ${if (data.videoSources.isEmpty()) {
                      "<p class=\"empty\">暂无视频源，请在上方填写订阅地址导入或添加接口。</p>"
                  } else {
                      data.videoSources.joinToString("") { source ->
                          itemRow(
                              title = source.name,
                              subtitle = source.url,
                              tag = videoSourceTag(source),
                              actions = videoSourceActions(source, expanded = source.id == data.categorySourceId),
                          ) +
                              // 展开态：分类选择直接嵌在该源行下方。
                              if (source.id == data.categorySourceId) categoryExpand(data) else ""
                      }
                  }}
                </section>

                ${remoteControlBlock(data)}

                <footer>聚合视频 · 仅局域网可达 · 电视端退出本页后服务停止</footer>
              </main>
              <script>
                // 标签页切换：点击后只显示对应分区，默认视频源（订阅输入在上、接口列表在下）。
                (function () {
                  var links = document.querySelectorAll('nav.tabs a[data-tab]');
                  var panels = document.querySelectorAll('section.panel');
                  function show(tab) {
                    links.forEach(function (a) { a.classList.toggle('active', a.dataset.tab === tab); });
                    panels.forEach(function (p) { p.classList.toggle('active', p.id === tab); });
                  }
                  links.forEach(function (a) {
                    a.addEventListener('click', function (e) {
                      e.preventDefault();
                      show(a.dataset.tab);
                      if (history.replaceState) history.replaceState(null, '', '#' + a.dataset.tab);
                    });
                  });
                  // 带 hash 进入（含操作后重定向）时定位到对应分区。
                  var initial = (location.hash || '').replace('#', '');
                  if (initial && document.getElementById(initial)) show(initial);
                  // 操作成功提示 4 秒后淡出，不长期挤占首屏。
                  var msg = document.querySelector('.message');
                  if (msg) {
                    setTimeout(function () {
                      msg.style.transition = 'opacity .8s';
                      msg.style.opacity = '0';
                    }, 4000);
                  }
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
        return html
    }

    private fun videoSourceTag(source: RemoteManageVideoSource): String {
        val parts = mutableListOf<String>()
        if (source.isHome) parts += "首页"
        if (source.blocked) parts += "已屏蔽"
        if (source.latencyMs != null) parts += "${source.latencyMs}ms"
        return parts.joinToString(" · ")
    }

    private fun videoSourceActions(source: RemoteManageVideoSource, expanded: Boolean): String = buildString {
        if (!source.blocked && !source.isHome) {
            append(hiddenForm("source-home", source.id, "设为首页"))
        }
        if (expanded) {
            append(hiddenForm("source-categories-hide", source.id, "收起分类"))
        } else {
            append(hiddenForm("source-categories", source.id, "分类"))
        }
        append(
            hiddenForm(
                if (source.blocked) "source-unblock" else "source-block",
                source.id,
                if (source.blocked) "取消屏蔽" else "屏蔽",
            ),
        )
        append(hiddenForm("source-delete", source.id, "删除"))
    }

    /** 直播默认源设置：与 App 内设置页共用同一份配置（同一时间只有一个默认源）。 */
    private fun liveDefaultBlock(data: RemoteManageSnapshot): String {
        if (data.customLiveUrls.isEmpty()) return ""
        val rows = data.customLiveUrls.mapIndexed { index, url ->
            val isDefault = index == data.liveDefaultIndex
            val action = if (isDefault) {
                "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"live-default-clear\" />" +
                    "<button class=\"ghost\">取消默认</button></form>"
            } else {
                "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"live-default-set\" />" +
                    "<input type=\"hidden\" name=\"value\" value=\"$index\" />" +
                    "<button class=\"ghost\">设为默认</button></form>"
            }
            itemRow(
                title = "源${index + 1}",
                subtitle = url,
                tag = if (isDefault) "默认" else "",
                actions = action,
            )
        }.joinToString("")
        return """
            <div class="sub">默认直播源（优先使用；不可用时自动切换备用源）</div>
            $rows
        """
    }

    private fun itemRow(title: String, subtitle: String, tag: String, actions: String): String {
        val tagHtml = if (tag.isBlank()) {
            ""
        } else {
            val off = tag.contains("已删除") || tag.contains("已关闭") || tag.contains("已屏蔽")
            "<span class=\"tag${if (off) " off" else ""}\">${tag.htmlEscape()}</span>"
        }
        val subtitleHtml = if (subtitle.isBlank()) "" else "<div class=\"url\">${subtitle.htmlEscape()}</div>"
        return """
            <div class="row">
              <div class="grow">
                <div class="name">${title.htmlEscape()}</div>
                $subtitleHtml
                $tagHtml
              </div>
              $actions
            </div>
        """.trimIndent()
    }

    /** 展开在某个视频源行下方的分类选择块：点击分类 chip 即屏蔽/恢复该分类。 */
    private fun categoryExpand(data: RemoteManageSnapshot): String {
        val chips = if (data.knownVideoCategories.isEmpty()) {
            "<p class=\"empty\">该源没有返回分类。</p>"
        } else {
            "<div class=\"chips\">" + data.knownVideoCategories.joinToString("") { category ->
                val blocked = category in data.blockedVideoCategories
                "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"category-toggle\" />" +
                    "<input type=\"hidden\" name=\"name\" value=\"${category.htmlEscape()}\" />" +
                    "<button class=\"chip${if (blocked) " blocked" else ""}\">${category.htmlEscape()}</button></form>"
            } + "</div>"
        }
        return """
            <div class="cats">
              <p class="cats-title">“${data.categorySourceName.htmlEscape()}”的分类（点击屏蔽/恢复）</p>
              $chips
            </div>
        """.trimIndent()
    }

    /** 手机遥控与收藏/历史同步分区：指令走同一套 POST + CSRF 防护。 */
    private fun remoteControlBlock(data: RemoteManageSnapshot): String {
        val controls = listOf(
            "remote-play" to "播放",
            "remote-pause" to "暂停",
            "remote-next" to "下一集",
            "remote-prev" to "上一集",
            "remote-channel-next" to "下一台",
            "remote-channel-prev" to "上一台",
            "remote-volume-up" to "音量+",
            "remote-volume-down" to "音量−",
            "remote-back" to "返回",
            "remote-home" to "回首页",
        ).joinToString("") { (action, label) -> hiddenForm(action, "", label) }
        return """
            <section class="panel" id="remote">
              <h2>手机遥控与同步 <span class="count">当前页面：${data.remoteScreenLabel.htmlEscape()}</span></h2>
              <p class="lead">点按即控制电视；换台指令作用于电视直播，切集指令作用于点播详情页。退出本页后服务停止。</p>
              <div class="chips">$controls</div>
              <div class="divider"></div>
              <p class="sub">收藏与历史同步</p>
              <p class="lead">先下载电视端 JSON，在另一台设备粘贴到下方导入即可合并；导入按更新时间去重，不会清空本机数据。</p>
              <div class="form-row">
                <a href="/favorites.json" target="_blank">下载收藏 JSON</a>
                <a href="/history.json" target="_blank">下载历史 JSON</a>
              </div>
              <form method="post">
                <input type="hidden" name="action" value="favorites-import" />
                <textarea class="text" name="content" rows="5" placeholder="粘贴收藏 JSON 后导入"></textarea>
                <div class="form-row"><button>导入收藏</button></div>
              </form>
              <form method="post">
                <input type="hidden" name="action" value="history-import" />
                <textarea class="text" name="content" rows="5" placeholder="粘贴历史 JSON 后导入"></textarea>
                <div class="form-row"><button>导入历史</button></div>
              </form>
            </section>
        """.trimIndent()
    }

    /**
     * 独立遥控器页面（/remote）：实时媒体状态 + 播放控制 + D-pad + 数字键。
     * 手机浏览器打开即成为电视盒子的遥控器。JS 每 1 秒轮询 /remote/status，
     * 长按键用 down/repeat/up 三阶段发送，服务端 5 秒未续发自动补发 up。
     */
    private fun remotePage(): String = """
        <!doctype html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
          <title>电视遥控器</title>
          <style>
            *{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent}
            body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;
                 background:#0f1115;color:#e8eaed;min-height:100vh;display:flex;flex-direction:column;align-items:center;
                 padding:14px 12px 30px;max-width:430px;margin:0 auto;user-select:none}
            h1{font-size:17px;font-weight:600;margin:2px 0 4px;letter-spacing:.5px}
            .sub{font-size:12px;color:#8b93a1;margin-bottom:12px;text-align:center}
            .card{width:100%;background:#1a1e26;border:1px solid #2a2f3a;border-radius:14px;padding:14px;margin-bottom:12px}
            .nowplaying{display:flex;gap:12px;align-items:center}
            .cover{width:58px;height:80px;border-radius:8px;object-fit:cover;background:#262b36;flex-shrink:0;
                   display:flex;align-items:center;justify-content:center;color:#5c6470;font-size:22px}
            .meta{min-width:0;flex:1}
            .meta .title{font-size:14px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
            .meta .subtitle{font-size:12px;color:#8b93a1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:3px}
            .statusrow{display:flex;align-items:center;justify-content:space-between;margin-top:10px;gap:10px}
            .statusrow .badge{font-size:12px;padding:3px 8px;border-radius:20px;background:#232a36;color:#aab3c2}
            .badge.live{background:#2a3a2e;color:#7fd49a}
            .badge.idle{background:#332b26;color:#d9a37a}
            .times{display:flex;justify-content:space-between;font-size:11px;color:#7c8494;margin-top:6px}
            .slider{-webkit-appearance:none;appearance:none;width:100%;height:28px;background:transparent;margin:2px 0 0;touch-action:none}
            .slider::-webkit-slider-runnable-track{height:4px;border-radius:2px;background:#2c3240}
            .slider::-webkit-slider-thumb{-webkit-appearance:none;width:18px;height:18px;border-radius:50%;background:#4a9eff;
                 margin-top:-7px;box-shadow:0 0 8px rgba(74,158,255,.5)}
            .slider::-moz-range-track{height:4px;border-radius:2px;background:#2c3240}
            .slider::-moz-range-thumb{width:18px;height:18px;border-radius:50%;background:#4a9eff;border:none}
            .btnrow{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-top:10px}
            .btn{padding:12px 6px;border-radius:10px;border:1px solid #2c3240;background:#20252e;color:#e8eaed;
                 font-size:14px;text-align:center;cursor:pointer;transition:background .1s}
            .btn:active{background:#2f3644;transform:scale(.97)}
            .btn.primary{background:#2b6cb0;border-color:#3a82d4}
            .btn.accent{background:#2a3a2e;border-color:#3d5c45;color:#7fd49a}
            .btn.warn{background:#3a2f2c;border-color:#5c453d;color:#e0a98f}
            .dpad{display:grid;grid-template-columns:repeat(3,72px);grid-template-rows:repeat(3,56px);gap:6px;
                 justify-content:center;margin:4px auto 14px}
            .dpad .btn{border-radius:12px;font-size:20px}
            .numrow{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-top:4px}
            .footer{font-size:11px;color:#5c6470;margin-top:6px;text-align:center;line-height:1.6}
            .toast{position:fixed;bottom:24px;left:50%;transform:translateX(-50%) translateY(20px);background:#2f3644;
                 color:#e8eaed;font-size:13px;padding:9px 16px;border-radius:24px;opacity:0;transition:all .25s;pointer-events:none}
            .toast.show{opacity:1;transform:translateX(-50%) translateY(0)}
          </style>
        </head>
        <body>
          <h1>电视遥控器</h1>
          <p class="sub" id="screenLabel">正在读取电视状态…</p>

          <div class="card" id="nowCard" style="display:none">
            <div class="nowplaying">
              <div class="cover" id="cover">▦</div>
              <div class="meta">
                <div class="title" id="mediaTitle">—</div>
                <div class="subtitle" id="mediaSubtitle"></div>
              </div>
            </div>
            <div class="statusrow">
              <span class="badge" id="speedBadge">1.0x</span>
              <span class="badge" id="stateBadge">空闲</span>
            </div>
            <input type="range" class="slider" id="seek" min="0" max="0" value="0">
            <div class="times"><span id="curTime">00:00</span><span id="durTime">00:00</span></div>
          </div>

          <div class="card">
            <div class="btnrow">
              <div class="btn" data-cmd="remote-speed" data-value="0.75">0.75x</div>
              <div class="btn primary" id="playPause" data-cmd="remote-play">播放</div>
              <div class="btn" data-cmd="remote-speed" data-value="1.25">1.25x</div>
              <div class="btn" data-cmd="remote-seek-by" data-value="-30000">-30s</div>
              <div class="btn accent" id="repeatBtn" data-cmd="remote-repeat" data-value="1">循环</div>
              <div class="btn" data-cmd="remote-seek-by" data-value="30000">+30s</div>
              <div class="btn" data-cmd="remote-prev">上一集</div>
              <div class="btn" data-cmd="remote-speed" data-value="2">2.0x</div>
              <div class="btn" data-cmd="remote-next">下一集</div>
            </div>
          </div>

          <div class="card">
            <div class="dpad">
              <div></div><div class="btn" data-key="up">▲</div><div></div>
              <div class="btn" data-key="left">◀</div><div class="btn" data-key="ok">OK</div><div class="btn" data-key="right">▶</div>
              <div></div><div class="btn" data-key="down">▼</div><div></div>
            </div>
            <div class="btnrow">
              <div class="btn warn" data-key="back">返回</div>
              <div class="btn" data-key="home">首页</div>
              <div class="btn warn" data-key="menu">菜单</div>
            </div>
            <div class="numrow">
              <div class="btn" data-key="1">1</div><div class="btn" data-key="2">2</div><div class="btn" data-key="3">3</div>
              <div class="btn" data-key="4">4</div><div class="btn" data-key="5">5</div><div class="btn" data-key="6">6</div>
              <div class="btn" data-key="7">7</div><div class="btn" data-key="8">8</div><div class="btn" data-key="9">9</div>
              <div></div><div class="btn" data-key="0">0</div><div></div>
            </div>
          </div>

          <div class="footer">长按方向键在播放页连续快进快退，5 秒不续发自动松开<br>直播中数字 0 等同频道 10；遥控器基于本机 9527 服务，退出页面即断连</div>
          <div class="toast" id="toast"></div>

          <script>
            var toastTimer = null;
            function toast(msg) {
              var el = document.getElementById('toast');
              el.textContent = msg || '';
              el.classList.add('show');
              clearTimeout(toastTimer);
              toastTimer = setTimeout(function(){ el.classList.remove('show'); }, 1800);
            }
            function fmt(ms) {
              var s = Math.max(0, Math.floor(ms / 1000));
              var h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = s % 60;
              function p(n){ return n < 10 ? '0' + n : '' + n; }
              return (h > 0 ? h + ':' : '') + p(m) + ':' + p(sec);
            }
            function send(path) {
              fetch(path).then(function(r){ return r.json(); }).then(function(d){
                if (d && d.message) toast(d.message);
              }).catch(function(){});
            }
            function cmd(c, v) {
              var p = '/remote/action/' + c;
              if (v != null) p += '?value=' + encodeURIComponent(v);
              send(p);
            }
            var seeking = false;
            var seekEl = document.getElementById('seek');
            var longKeys = {};
            var repeatTimers = {};
            function keyDown(k) {
              longKeys[k] = true;
              send('/remote/key/' + k + '/down');
            }
            function keyRepeat(k) {
              if (!longKeys[k]) return;
              send('/remote/key/' + k + '/repeat');
            }
            function keyUp(k) {
              longKeys[k] = false;
              clearTimeout(repeatTimers[k]);
              send('/remote/key/' + k + '/up');
            }
            function bindKey(el) {
              var k = el.getAttribute('data-key');
              el.addEventListener('pointerdown', function(){ keyDown(k); });
              el.addEventListener('pointerleave', function(){ keyUp(k); });
              el.addEventListener('pointerup', function(){ keyUp(k); });
              el.addEventListener('pointercancel', function(){ keyUp(k); });
              // 500ms 未松开开始长按 repeat（快进快退连续触发）
              var downTime = 0;
              el.addEventListener('pointerdown', function(){ downTime = Date.now(); });
              var rep = setInterval(function(){
                if (longKeys[k] && Date.now() - downTime > 500) keyRepeat(k);
              }, 250);
              repeatTimers[k] = rep;
            }
            document.querySelectorAll('.btn[data-key]').forEach(bindKey);
            document.querySelectorAll('.btn[data-cmd]').forEach(function(el){
              el.addEventListener('click', function(){
                cmd(el.getAttribute('data-cmd'), el.getAttribute('data-value'));
              });
            });
            seekEl.addEventListener('input', function(){ seeking = true; });
            seekEl.addEventListener('change', function(){
              var target = parseInt(seekEl.value, 10);
              cmd('seek', target);
              seeking = false;
            });
            var pollFailed = false;
            function poll() {
              fetch('/remote/status').then(function(r){ return r.json(); }).then(function(d){
                if (pollFailed) { pollFailed = false; toast('已重新连接电视'); }
                var card = document.getElementById('nowCard');
                if (!d.active) {
                  card.style.display = 'none';
                  document.getElementById('screenLabel').textContent = '电视空闲（当前页面：' + d.screen + '）';
                  document.getElementById('stateBadge').textContent = '空闲';
                  return;
                }
                card.style.display = 'block';
                document.getElementById('screenLabel').textContent = '当前页面：' + d.screen;
                document.getElementById('mediaTitle').textContent = d.title || '—';
                document.getElementById('mediaSubtitle').textContent = d.subtitle || '';
                var cover = document.getElementById('cover');
                if (d.poster) {
                  var poster = String(d.poster).replace(/'/g, '%27').replace(/\)/g, '%29');
                  cover.textContent = '';
                  cover.style.backgroundImage = "url('" + poster + "')";
                  cover.style.backgroundSize='cover';
                  cover.style.backgroundPosition='center';
                }
                else { cover.textContent = '▦'; cover.style.backgroundImage = ''; }
                document.getElementById('speedBadge').textContent = d.speed.toFixed(2).replace(/(\.0)0$/, '$1') + 'x';
                var pb = document.getElementById('playPause');
                pb.textContent = d.playing ? '暂停' : '播放';
                pb.setAttribute('data-cmd', d.playing ? 'remote-pause' : 'remote-play');
                var sb = document.getElementById('stateBadge');
                sb.textContent = d.playing ? '播放中' : (d.durationMs > 0 ? '已暂停' : '缓冲中');
                sb.className = 'badge ' + (d.playing ? 'live' : '');
                var dur = d.durationMs || 0;
                seekEl.max = dur;
                if (!seeking) seekEl.value = Math.min(d.positionMs, dur);
                document.getElementById('curTime').textContent = fmt(d.positionMs);
                document.getElementById('durTime').textContent = dur > 0 ? fmt(dur) : 'LIVE';
              }).catch(function(){
                if (!pollFailed) { pollFailed = true; toast('连接中断，正在重试…'); }
              });
            }
            poll();
            setInterval(poll, 1000);
          </script>
        </body>
        </html>
    """.trimIndent()

    /** 订阅源管理块：列出已登记订阅，支持切换（设为当前订阅并重新拉取）、重新同步与删除。 */
    private fun subscriptionBlock(data: RemoteManageSnapshot): String {
        val active = data.subscriptions.firstOrNull { it.id == data.activeSubscriptionId }
        val summary = "<div class=\"subcard\">" +
            "<div class=\"subcard-label\">当前订阅</div>" +
            "<div class=\"subcard-name\">${active?.name?.htmlEscape() ?: "未选择订阅"}</div>" +
            "<div class=\"subcard-meta\">共 ${data.subscriptions.size} 个订阅" +
            (active?.let { " · 视频 ${it.videoCount} · 直播 ${it.liveCount}" } ?: "") +
            "</div></div>"
        if (data.subscriptions.isEmpty()) {
            return summary + "<p class=\"empty\">暂无订阅，请在下方粘贴订阅地址导入。</p>"
        }
        val rows = data.subscriptions.joinToString("") { entry ->
            val isActive = entry.id == data.activeSubscriptionId
            itemRow(
                title = if (isActive) "${entry.name} · 使用中" else entry.name,
                subtitle = entry.url.ifBlank { "粘贴配置导入（无地址）" },
                tag = "视频 ${entry.videoCount} · 直播 ${entry.liveCount}",
                actions = buildString {
                    append(hiddenForm("subscription-switch", entry.id, if (isActive) "重新切换" else "切换"))
                    if (entry.url.isNotBlank()) append(hiddenForm("subscription-sync", entry.id, "同步"))
                    append(hiddenForm("subscription-delete", entry.id, "删除"))
                },
            )
        }
        return summary +
            "<p class=\"sub\">订阅源（${data.subscriptions.size} 条，切换=设为当前订阅并重新拉取；删除会撤下该订阅导入的源）</p>" +
            rows
    }

    private fun blockedCategoryBlock(data: RemoteManageSnapshot): String {
        val blockedList = if (data.blockedVideoCategories.isEmpty()) {
            "<p class=\"empty\">尚未屏蔽任何分类。</p>"
        } else {
            "<div class=\"form-row\">" + data.blockedVideoCategories.joinToString("") { category ->
                "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"category-unblock\" />" +
                    "<input type=\"hidden\" name=\"name\" value=\"${category.htmlEscape()}\" />" +
                    "<button class=\"chip blocked\">${category.htmlEscape()} · 恢复</button></form>"
            } + "</div>"
        }
        return "<div class=\"divider\"></div>" +
            "<p class=\"sub\">已屏蔽 ${data.blockedVideoCategories.size} 个分类" +
            "（点击恢复；常驻 blocked_categories.json）</p>" +
            blockedList +
            "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"category-block\" />" +
            "<div class=\"form-row\"><input name=\"name\" placeholder=\"手动输入分类名，例如 伦理片\" required />" +
            "<button class=\"ghost\">添加屏蔽</button></div></form>" +
            "<p class=\"url\" style=\"margin-top:12px\"><a href=\"/blocked-categories.json\" target=\"_blank\">" +
            "查看屏蔽分类 JSON</a></p>"
    }

    private fun hiddenForm(action: String, id: String, label: String): String {
        return "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"$action\" />" +
            "<input type=\"hidden\" name=\"id\" value=\"${id.htmlEscape()}\" />" +
            "<button class=\"ghost\">$label</button></form>"
    }


    private fun toggleForm(
        action: String,
        value: String,
        label: String,
        id: String = "",
        valueName: String = "value",
    ): String {
        val idInput = if (id.isBlank()) "" else "<input type=\"hidden\" name=\"id\" value=\"${id.htmlEscape()}\" />"
        return "<form method=\"post\"><input type=\"hidden\" name=\"action\" value=\"$action\" />$idInput" +
            "<input type=\"hidden\" name=\"$valueName\" value=\"${value.htmlEscape()}\" />" +
            "<button class=\"ghost\">$label</button></form>"
    }

    private fun addForm(action: String, namePlaceholder: String, urlPlaceholder: String, label: String): String {
        val nameInput = if (namePlaceholder.isBlank()) {
            ""
        } else {
            "<input name=\"name\" placeholder=\"${namePlaceholder.htmlEscape()}\" autocomplete=\"off\" />"
        }
        return """
            <form method="post">
              <input type="hidden" name="action" value="$action" />
              <div class="form-row">
                $nameInput
                <input name="url" placeholder="${urlPlaceholder.htmlEscape()}" autocomplete="off" required />
                <button>$label</button>
              </div>
            </form>
        """.trimIndent()
    }

    private fun cookieValue(header: String?, name: String): String? {
        if (header.isNullOrBlank()) return null
        return header.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
    }

    private fun queryValue(target: String, key: String): String? {
        val queryStart = target.indexOf('?')
        if (queryStart < 0) return null
        val query = target.substring(queryStart + 1)
        val raw = query.split('&').firstOrNull { it.substringBefore('=') == key }
            ?.substringAfter('=', "") ?: return null
        // 畸形百分号编码不能让整个 GET 处理链抛异常。
        return runCatching { raw.urlDecode() }.getOrNull()
    }

    private fun parseForm(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        return runCatching {
            body.split('&')
                .mapNotNull { pair ->
                    val separator = pair.indexOf('=')
                    if (separator < 0) return@mapNotNull null
                    pair.substring(0, separator).urlDecode() to pair.substring(separator + 1).urlDecode()
                }
                .toMap()
        }.getOrElse { error ->
            TLog.w("TVBoxRemoteManage") { "表单解析失败：${error.message}" }
            emptyMap()
        }
    }

    private fun createServerSocket(): ServerSocket {
        // 始终监听内网。先设置 reuseAddress 再 bind：stop() 后可立即复用同端口。
        val host = RemoteManagePolicy.bindHost()
        fun bind(port: Int): ServerSocket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(host, port))
        }
        return runCatching { bind(RemoteManagePolicy.PREFERRED_PORT) }.getOrElse { bind(0) }
    }

    private fun localIpv4Address(): String {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }
            .getOrNull().orEmpty()
        return interfaces
            .asSequence()
            .flatMap { nic ->
                runCatching { nic.inetAddresses?.toList() }.getOrNull().orEmpty().asSequence()
            }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
            ?: "127.0.0.1"
    }

    private fun String.urlDecode(): String {
        return URLDecoder.decode(this, StandardCharsets.UTF_8.name())
    }

    private fun String.htmlEscape(): String {
        return replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    private companion object {
        const val MAX_REQUEST_BODY_BYTES = 1_000_000L
        const val MAX_REQUEST_LINE_BYTES = 8_192
        const val MAX_CONCURRENT_CLIENTS = 8
        const val CLIENT_READ_TIMEOUT_MS = 15_000
        /** 网页遥控长按键：repeat 超过该毫秒未续发即自动补发 up，避免手机断开后电视键一直按着。 */
        const val REMOTE_KEY_AUTO_RELEASE_MS = 5_000L
    }
}
