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
import java.io.BufferedReader
import java.io.InputStreamReader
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
    /** 平台直播第三方代理：开关状态与用户模板原文（空=使用内置默认模板）。 */
    val proxyEnabled: Boolean = true,
    val proxyTemplates: String = "",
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
    private val activeClients = AtomicInteger(0)

    /** 在途客户端 socket，stop() 时主动关闭，让阻塞在 readLine() 的协程立即退出。 */
    private val activeSockets = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())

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
        scope.launch {
            acceptLoop(socket, myGeneration)
        }
        if (generation.get() != myGeneration) {
            runCatching { socket.close() }
            runCatching { scope.cancel() }
            throw IllegalStateException("远程管理服务已停止")
        }
        RemoteManageSession(
            url = "http://$host:${socket.localPort}/",
            host = host,
            port = socket.localPort,
        )
    }

    fun stop() {
        // 先关监听 socket 让 accept() 立即抛异常退出循环，再关闭在途客户端并取消整个私有作用域。
        generation.incrementAndGet()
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
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine().orEmpty()
                if (requestLine.isBlank()) return
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0).orEmpty()
                val target = parts.getOrNull(1).orEmpty()
                val headers = mutableMapOf<String, String>()
                var headerLines = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    // PF-3：单行超长或头部行数超限直接 400 并断开，防超大头部洪泛耗尽内存。
                    headerLines++
                    if (line.length > RemoteManagePolicy.MAX_HEADER_LINE_CHARS ||
                        headerLines > RemoteManagePolicy.MAX_HEADER_LINES
                    ) {
                        writeHtmlResponse(socket, "请求头部超限，已拒绝。", status = "400 Bad Request")
                        return
                    }
                    val separator = line.indexOf(':')
                    if (separator > 0) {
                        headers[line.substring(0, separator).trim().lowercase()] =
                            line.substring(separator + 1).trim()
                    }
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
                        val body = readBody(reader, declaredLength.toInt())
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

    private fun readBody(reader: BufferedReader, contentLength: Int): String {
        if (contentLength <= 0) return ""
        val safeLength = contentLength.coerceAtMost(MAX_REQUEST_BODY_BYTES.toInt())
        val bodyChars = CharArray(safeLength)
        var readTotal = 0
        while (readTotal < safeLength) {
            val read = reader.read(bodyChars, readTotal, safeLength - readTotal)
            if (read <= 0) break
            readTotal += read
        }
        return String(bodyChars, 0, readTotal)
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
        val header = (
            "HTTP/1.1 $status\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${body.size}\r\n" +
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

    private fun writeRedirect(socket: Socket, location: String) {
        // 同样不提前关闭底层输出流，交给 client.use 统一释放。
        val out = java.io.BufferedOutputStream(socket.getOutputStream())
        out.write(
            (
                "HTTP/1.1 303 See Other\r\n" +
                    "Location: $location\r\n" +
                    "Content-Length: 0\r\n" +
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
                  <div class="divider"></div>
                  <p class="sub">第三方代理解析</p>
                  <p class="lead">平台直播优先用第三方地址加载，多条模板互为备用；模板留空则使用内置默认。
                    占位符：<code>{room}</code> 房间号、<code>{site}</code> 站点全名、<code>{siteAlias}</code> 短码；
                    用 <code># 站点名</code> 行分组（如 <code># douyu</code>），分组前的行对所有平台兜底。</p>
                  <div class="form-row">
                    ${toggleForm(
                        action = "proxy-toggle",
                        id = "",
                        value = if (data.proxyEnabled) "off" else "on",
                        label = if (data.proxyEnabled) "关闭第三方代理" else "开启第三方代理",
                        valueName = "value",
                    )}
                  </div>
                  <p class="url">内置默认模板：</p>
                  <pre class="tpl">${com.tvbox.app.domain.ThirdPartyLiveProxy.defaultTemplates.joinToString("\n")}</pre>
                  <form method="post">
                    <input type="hidden" name="action" value="proxy-templates-save" />
                    <textarea class="text" id="proxytpl" name="content" rows="7" placeholder="自定义模板留空即使用内置默认">${data.proxyTemplates.htmlEscape()}</textarea>
                    <div class="form-row">
                      <button>保存模板</button>
                      <button class="ghost" type="button" onclick="fillStdTpl()">填入标准模板</button>
                      <button class="danger" name="content" value="">恢复内置默认</button>
                    </div>
                  </form>
                </section>

                <!-- ═══════════ 视频源（点播 / MacCms 接口）— 订阅输入在上、接口列表在底部 ═══════════ -->
                <section class="panel active" id="video">
                  <h2>视频源 <span class="count">${data.videoSources.size} 个 · 点播接口</span></h2>
                  <p class="lead">上方填写订阅地址或接口信息，下方管理已添加的视频源接口；
                    点击某一源的“分类”即可在该源下方展开分类，点击分类进行屏蔽/恢复。</p>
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
                  ${subscriptionBlock(data)}
                  // 已屏蔽分类汇总放在接口列表（源1）上方，一眼可见当前屏蔽了哪些分类。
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
                // 平台直播第三方代理「标准模板」：默认组兜底 + 主流平台专属分组示例。
                function fillStdTpl() {
                  var box = document.getElementById('proxytpl');
                  if (!box) return;
                  box.value = [
                    'https://mursor.ottiptv.cc/{site}/{room}',
                    '# douyu',
                    'https://mursor.ottiptv.cc/douyu/{room}',
                    '# huya',
                    'https://mursor.ottiptv.cc/huya/{room}',
                  ].join('\\n');
                  box.focus();
                }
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

    /** 视频源分区底部的已屏蔽分类汇总：跨源可见，支持手动添加与恢复。 */
    /** 订阅源管理块：列出已登记订阅，支持切换（设为当前订阅并重新拉取）、重新同步与删除。 */
    private fun subscriptionBlock(data: RemoteManageSnapshot): String {
        if (data.subscriptions.isEmpty()) return ""
        val rows = data.subscriptions.joinToString("") { entry ->
            val active = entry.id == data.activeSubscriptionId
            itemRow(
                title = if (active) "${entry.name} · 使用中" else entry.name,
                subtitle = entry.url.ifBlank { "粘贴配置导入（无地址）" },
                tag = "视频 ${entry.videoCount} · 直播 ${entry.liveCount}",
                actions = buildString {
                    append(hiddenForm("subscription-switch", entry.id, if (active) "重新切换" else "切换"))
                    if (entry.url.isNotBlank()) append(hiddenForm("subscription-sync", entry.id, "同步"))
                    append(hiddenForm("subscription-delete", entry.id, "删除"))
                },
            )
        }
        return "<div class=\"divider\"></div>" +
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
        const val MAX_CONCURRENT_CLIENTS = 8
        const val CLIENT_READ_TIMEOUT_MS = 15_000
    }
}
