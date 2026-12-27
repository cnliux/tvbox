package com.tvbox.app.data

import android.util.Log
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.util.UntrustedInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 弹幕长连接建连档：12s（弹幕长连接不在 [com.tvbox.app.data.network.Timeouts] 五档场景内，保留本地常量）。 */
private const val DANMAKU_CONNECT_TIMEOUT_MS = 12_000L

/** OkHttp「不设超时」哨兵值：readTimeout/callTimeout 传 0 表示不限（长连接 WebSocket 必须清零）。 */
private const val NO_TIMEOUT_MS = 0L

/** 单次连接生命周期内最多记录的弹幕解析错误日志条数，避免坏帧刷屏。 */
private const val MAX_PAYLOAD_ERROR_LOGS = 3

/** 虎牙主播 uid 解析用正则；固定 pattern 提到顶层预编译，避免每次解析重复构造。 */
private val HUYA_LUID_REGEX = Regex("lUid\":([0-9]+)")
private val HUYA_CHANNEL_ID_REGEX = Regex("lChannelId\":([0-9]+)")
private val HUYA_SUB_CHANNEL_ID_REGEX = Regex("lSubChannelId\":([0-9]+)")

/**
 * 弹幕日志脱敏：房间号、cookie、Authorization/token、签名 query、STT 房间字段。
 * 所有日志只写元数据；原始帧与弹幕正文一律不落日志。
 */
internal object DanmakuLogRedactor {
    private val rules = listOf(
        Regex("""(?i)(authorization\s*[:=]\s*)(bearer\s+)?[^\s,;"'}\]]+""") to
            "${'$'}1${'$'}2[REDACTED]",
        Regex("""(?i)(cookie\s*[:=]\s*)[^\s;]+""") to "${'$'}1[REDACTED]",
        Regex("""(?i)([?&](?:token|sign|signature|auth|key|secret|access[_-]?token|api[_-]?key|x-amz-signature)\s*=\s*)[^&\s]+""") to
            "${'$'}1[REDACTED]",
        Regex("""(wss?://[^\s?]+)\?[^\s]+""") to "${'$'}1?[REDACTED]",
        Regex("""(?i)((?:roomid|rid|room|gid|uid|anchorid)@=)[^/\s]+""") to "${'$'}1[REDACTED]",
        Regex("""(?i)((?:room(?:_?id)?|roomid|anchor(?:_?id)?|uid)\s*[:=]\s*)["']?[0-9A-Za-z_-]+""") to
            "${'$'}1[REDACTED]",
        Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""") to "[PHONE_REDACTED]",
    )

    fun redact(message: String): String = rules.fold(message) { acc, (pattern, replacement) ->
        pattern.replace(acc, replacement)
    }
}

/** 一条直播弹幕。[color] 为 ARGB 颜色，0 表示默认白色。 */
data class DanmakuMessage(
    val userName: String,
    val text: String,
    val color: Int = 0,
)

/** 平台直播弹幕客户端：接入平台官方弹幕长连接，连接断开后自动重连。 */
interface DanmakuClient {
    val messages: SharedFlow<DanmakuMessage>
    fun start()
    /** 停止连接但保留 scope 以支持重新连接（用户手动关闭弹幕时调用）。 */
    fun close()
    /** 彻底释放资源，取消 scope；页面离开/实例销毁时必须调用。 */
    fun dispose() = Unit
}

/** 按平台创建弹幕客户端；暂不支持的平台返回 null。 */
object DanmakuClients {
    private const val TAG = "TVBoxDanmaku"

    fun create(site: String, roomId: String): DanmakuClient? = runCatching {
        // 应用内的房间 id 形如 `douyu:9990337`，弹幕服务器只认纯房间号。
        val rid = roomId.substringAfterLast(':').ifBlank { roomId }
        when (site.lowercase()) {
            "douyu" -> DouyuDanmakuClient(rid)
            "huya" -> HuyaDanmakuClient(rid)
            else -> null
        }
    }.getOrElse { error ->
        Log.w(TAG, DanmakuLogRedactor.redact("创建弹幕客户端失败 site=$site room=$roomId: ${error.message.orEmpty()}"))
        null
    }
}

/**
 * 弹幕 WebSocket 基类：负责连接、心跳、断线重连与消息分发。
 *
 * 平台弹幕服务器都会在空闲时主动断开，因此这里统一做「失败/关闭 → 3s 后重连」，
 * 并把心跳交给平台各自实现（斗鱼 45s 文本心跳、虎牙 60s 固定二进制心跳）。
 */
internal abstract class BaseDanmakuClient(
    private val url: String,
    private val heartbeatIntervalMs: Long,
) : DanmakuClient {

    private val logTag: String = javaClass.simpleName
    private val _messages = MutableSharedFlow<DanmakuMessage>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val messages: SharedFlow<DanmakuMessage> = _messages

    // 复用全局客户端的 dispatcher/连接池：每个实例 new 一个会在频繁换房时堆积线程。
    // callTimeout 必须清零，否则默认 60s 会把长连接 WebSocket 掐断。
    private val client = HttpClients.default.newBuilder()
        .connectTimeout(DANMAKU_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(NO_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(NO_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private val reconnectAttempts = AtomicInteger(0)
    /** 本次连接建立时间：只有稳定存活超过阈值才算"真正恢复"。 */
    @Volatile
    private var connectedAtMs = 0L

    @Volatile
    private var stopped = false
    @Volatile
    private var disposed = false
    @Volatile
    private var connected = false
    private val emittedCount = AtomicInteger(0)
    private val payloadErrorCount = AtomicInteger(0)

    protected abstract fun onConnected(ws: WebSocket)
    protected abstract fun onPayload(bytes: ByteArray)
    protected open fun onPayload(text: String) = Unit

    protected fun log(message: String) = Log.i(logTag, DanmakuLogRedactor.redact(message))

    protected fun logWarn(message: String) = Log.w(logTag, DanmakuLogRedactor.redact(message))

    override fun start() {
        if (disposed) {
            logWarn("【弹幕】实例已销毁，start() 被忽略（请重新调用 DanmakuClients.create）")
            return
        }
        if (stopped) {
            stopped = false
            // 重新开始后允许再次重连（重置重连计数）。
            reconnectAttempts.set(0)
        } else if (connected || socket != null || reconnectJob?.isActive == true) {
            return
        }
        connect()
    }

    /**
     * 停止当前连接但不销毁顶层 scope：同一实例之后可再次 [start] 重连
     * （UI 层按房间 remember 复用实例，close→start 必须可用）。
     */
    override fun close() {
        stopped = true
        connected = false
        connectedAtMs = 0L
        heartbeatJob?.cancel()
        reconnectJob?.cancel()
        runCatching { socket?.close(1000, null) }
        socket = null
    }

    /** 彻底释放：销毁顶层 scope。仅当实例确认不再使用时调用，之后不可再 [start]。 */
    override fun dispose() {
        close()
        disposed = true
        scope.cancel()
    }

    protected fun emit(message: DanmakuMessage) {
        if (message.text.isBlank()) return
        // 少量抽样打日志，便于现场确认弹幕确实在流动（不刷屏）。
        val n = emittedCount.incrementAndGet()
        if (n % 20 == 1) {
            // 用户名与弹幕正文属于用户数据，不写进日志（原始帧同样不记录）。
            log("【弹幕#$n】收到弹幕（内容不落日志）")
        }
        _messages.tryEmit(message)
    }

    private fun connect() {
        if (stopped) return
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        log("【弹幕连接】$url")
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (stopped) {
                    webSocket.close(1000, null)
                    return
                }
                connected = true
                // 不在这里清零：风控房间会"连上立刻断"，清零会使重连上限永远失效。
                connectedAtMs = System.currentTimeMillis()
                log("【弹幕已连接】$url")
                runCatching { onConnected(webSocket) }
                startHeartbeat(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                runCatching { onPayload(bytes.toByteArray()) }.onFailure(::recordPayloadError)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { onPayload(text) }.onFailure(::recordPayloadError)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                if (stopped) return
                logWarn("【弹幕断开】${t.message.orEmpty()}")
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                if (stopped) return
                log("【弹幕关闭】code=$code reason=${reason.take(64)}")
                scheduleReconnect()
            }
        })
    }

    private fun recordPayloadError(error: Throwable) {
        val count = payloadErrorCount.incrementAndGet()
        if (count <= MAX_PAYLOAD_ERROR_LOGS) {
            logWarn("【弹幕解析失败#$count】${error.javaClass.simpleName}")
        }
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (!stopped && connected) {
                delay(heartbeatIntervalMs)
                if (!sendHeartbeat(ws)) break
            }
        }
    }

    /** 返回 false 表示连接已不可用，交由 onFailure/onClosed 触发重连。 */
    protected abstract fun sendHeartbeat(ws: WebSocket): Boolean

    private fun scheduleReconnect() {
        if (stopped || reconnectJob?.isActive == true) return
        val openedAt = connectedAtMs
        connectedAtMs = 0L
        // 只有稳定连接过才视为恢复；短连接累计次数，触发上限后停止打扰平台。
        if (openedAt > 0L && System.currentTimeMillis() - openedAt >= STABLE_CONNECTION_MS) {
            reconnectAttempts.set(0)
        }
        if (reconnectAttempts.get() >= MAX_CONSECUTIVE_RECONNECTS) {
            log("【弹幕重连】已达 ${MAX_CONSECUTIVE_RECONNECTS} 次上限，停止重试")
            return
        }
        val attempt = reconnectAttempts.incrementAndGet()
        socket = null
        // 指数退避：3s → 6s → 12s → 24s → 48s（封顶 60s）。
        val backoffMs = (RECONNECT_DELAY_MS shl (attempt - 1).coerceAtMost(4))
            .coerceAtMost(MAX_RECONNECT_BACKOFF_MS)
        reconnectJob = scope.launch {
            delay(backoffMs)
            if (stopped) return@launch
            log("【弹幕重连 #${reconnectAttempts.get()}】$url")
            connect()
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private const val RECONNECT_DELAY_MS = 3_000L
        /** 连续重连次数上限，超过即停止，避免房间不存在/风控时无限打平台服务器。 */
        private const val MAX_CONSECUTIVE_RECONNECTS = 8
        /** 连接稳定存活超过该时长才把重连计数清零（30 秒内断开视为异常短连接）。 */
        private const val STABLE_CONNECTION_MS = 30_000L
        /** 重连退避封顶（60s）。 */
        private const val MAX_RECONNECT_BACKOFF_MS = 60_000L
    }
}

/**
 * 斗鱼弹幕：`wss://danmuproxy.douyu.com:8506` + STT 文本协议。
 *
 * 帧格式（小端）：len(4) len(4) type=689(2) encrypt(1) reserved(1) body(n) 0x00(1)，
 * 登录后发 `loginreq` + `joingroup(gid=-9999)`，之后每 45s 发一次 `mrkl` 心跳。
 */
internal class DouyuDanmakuClient(private val roomId: String) :
    BaseDanmakuClient("wss://danmuproxy.douyu.com:8506", 45_000L) {

    private var framesSeen = 0
    private var chatSeen = 0

    override fun onConnected(ws: WebSocket) {
        log("【斗鱼进房】room=$roomId")
        send(ws, "type@=loginreq/roomid@=$roomId/")
        send(ws, "type@=joingroup/rid@=$roomId/gid@=-9999/")
    }

    override fun sendHeartbeat(ws: WebSocket): Boolean = send(ws, "type@=mrkl/")

    private fun send(ws: WebSocket, body: String): Boolean {
        val payload = body.toByteArray(Charsets.UTF_8)
        // 斗鱼帧：len(4) len(4) type(2) encrypt(1) reserved(1) body(n) 0x00(1)。
        // 协议里的长度字段 = 帧总长 - 4（即 9 + body）；写成帧总长会被服务端静默丢弃。
        val total = 4 + 4 + 2 + 1 + 1 + payload.size + 1
        val lengthField = total - 4
        val frame = ByteArrayOutputStream(total)
        writeLe(frame, lengthField.toLong(), 4)
        writeLe(frame, lengthField.toLong(), 4)
        writeLe(frame, PACKET_TYPE_CLIENT, 2)
        frame.write(0) // encrypted
        frame.write(0) // reserved
        frame.write(payload)
        frame.write(0)
        return runCatching { ws.send(ByteString.of(*frame.toByteArray())) }.getOrDefault(false)
    }

    override fun onPayload(bytes: ByteArray) {
        // 一个 WebSocket 帧里可能拼接多段消息，按长度字段逐段切分。
        var offset = 0
        while (offset + 12 <= bytes.size) {
            val length = readLe(bytes, offset, 4).toInt()
            if (length <= 9 || offset + length + 4 > bytes.size) break
            val bodyLength = length - 9
            val body = String(bytes, offset + 12, bodyLength, Charsets.UTF_8)
            parseBody(body)
            offset += length + 4
        }
    }

    private fun parseBody(body: String) {
        // 一帧里偶尔拼多条消息，服务端用 NUL 分隔；正常情况下就是一整条。
        val segments = body.split('\u0000').filter { it.isNotBlank() }
        segments.forEach { segment ->
            val fields = parseStt(segment)
            val type = fields["type"]
            // 前几帧只打印 type/code 元数据，便于确认登录/进房是否被接受；
            // 原始帧字段（含房间号与用户数据）不落日志。
            if (framesSeen < 6) {
                framesSeen += 1
                log("【斗鱼帧#$framesSeen】type=${type.orEmpty()} code=${fields["code"].orEmpty()}")
            }
            if (type != "chatmsg") return@forEach
            // 注意：不要用 dms（弹幕时间戳）判空来过滤——现网 chatmsg 并不带 dms，
            // 早前按 dms 过滤会把所有弹幕全部丢弃，表现为「弹幕永远不显示」。
            // S1-05：弹幕是外部输入，统一收口到契约：限长 80 字符 + 去控制字符，
            // 防止超长单行在弱盒上造成一帧 500ms 的掉帧。
            val text = UntrustedInput.sanitizeDanmaku(fields["txt"].orEmpty())
            if (text.isEmpty()) return@forEach
            if (chatSeen < 5) {
                chatSeen += 1
                log("【斗鱼弹幕#$chatSeen】收到聊天弹幕（内容不落日志）")
            }
            emit(
                DanmakuMessage(
                    userName = fields["nn"].orEmpty().ifBlank { "斗鱼用户" },
                    text = text,
                    color = douyuColor(fields["col"]?.toIntOrNull() ?: 0),
                ),
            )
        }
    }

    private fun parseStt(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        raw.split('/').forEach { field ->
            val index = field.indexOf("@=")
            if (index > 0) {
                val key = field.substring(0, index)
                // "@S" → "/"、"@A" → "@"
                map[key] = field.substring(index + 2).replace("@S", "/").replace("@A", "@")
            }
        }
        return map
    }

    private fun douyuColor(type: Int): Int = when (type) {
        1 -> 0xFFFF0000.toInt()
        2 -> 0xFF1E87F0.toInt()
        3 -> 0xFF7AC84B.toInt()
        4 -> 0xFFFF7F00.toInt()
        5 -> 0xFF9B39F4.toInt()
        6 -> 0xFFFF69B4.toInt()
        else -> 0
    }

    private fun writeLe(out: ByteArrayOutputStream, value: Long, size: Int) {
        for (i in 0 until size) out.write(((value shr (8 * i)) and 0xFF).toInt())
    }

    private fun readLe(bytes: ByteArray, offset: Int, size: Int): Long {
        var result = 0L
        for (i in 0 until size) {
            result = result or ((bytes[offset + i].toLong() and 0xFF) shl (8 * i))
        }
        return result
    }

    companion object {
        private const val PACKET_TYPE_CLIENT = 689L
    }
}

/**
 * 虎牙弹幕：`wss://wsapi.huya.com` + Tars 命令协议（现网协议，旧 cdnws 端点已不推弹幕）。
 *
 * 连接后发送 command 16（RegisterGroupReq）注册 `live:{uid}` 与 `chat:{uid}`
 * 两个分组，之后每 60s 发一次 command 20（HeartBeatReq）保活；服务端以
 * command 7 单条推送 / command 22 批量推送下发，其中 uri=1400 为聊天弹幕。
 *
 * uid 必须取主播的 `lUid`（不是 `lYyid`）：用 lYyid 注册只会收到直播间通知，
 * 收不到任何聊天消息——这是实测确认过的坑。
 */
internal class HuyaDanmakuClient(private val roomId: String) :
    BaseDanmakuClient("wss://wsapi.huya.com", 60_000L) {

    // 只是一次性 HTTP 请求，直接复用全局默认客户端口径（10s/20s）。
    private val http = HttpClients.default

    override fun onConnected(ws: WebSocket) {
        // 页面请求是阻塞的，放到 IO 线程，避免卡住 WebSocket 回调线程；连上先发一次心跳。
        scope.launch {
            ws.send(ByteString.of(*buildHeartbeatPacket()))
            val uid = resolveStreamerUid()
            if (uid == null) {
                logWarn("【虎牙弹幕】主播 uid 解析失败 room=$roomId，跳过注册")
                return@launch
            }
            runCatching { ws.send(ByteString.of(*buildRegisterPacket(uid))) }
            log("【虎牙弹幕注册】room=$roomId uid=$uid（已注册 live/chat 分组）")
        }
    }

    override fun sendHeartbeat(ws: WebSocket): Boolean =
        runCatching { ws.send(ByteString.of(*buildHeartbeatPacket())) }.getOrDefault(false)

    override fun onPayload(bytes: ByteArray) {
        val top = runCatching { TarsReader(bytes).readStruct() }.getOrNull() ?: return
        val payload = top[1] as? ByteArray ?: return
        when ((top[0] as? Long)?.toInt()) {
            // 单条推送：tag1 uri、tag2 消息体。
            COMMAND_PUSH -> {
                val push = runCatching { TarsReader(payload).readStruct() }.getOrNull() ?: return
                handlePush((push[1] as? Long)?.toInt() ?: 0, push[2] as? ByteArray)
            }
            // 批量推送：tag1 为条目列表，每条含 tag0 uri、tag1 消息体。
            COMMAND_BATCH -> {
                val batch = runCatching { TarsReader(payload).readStruct() }.getOrNull() ?: return
                val items = batch[1] as? List<*> ?: return
                items.forEach { item ->
                    val entry = item as? Map<*, *> ?: return@forEach
                    handlePush(
                        (entry[0] as? Long)?.toInt() ?: 0,
                        entry[1] as? ByteArray,
                    )
                }
            }
            else -> Unit
        }
    }

    private fun handlePush(uri: Int, body: ByteArray?) {
        when (uri) {
            URI_CHAT -> parseChat(body)
            URI_POPULARITY -> Unit // 人气值暂不展示，只保留弹幕
        }
    }

    private fun parseChat(data: ByteArray?) {
        if (data == null) return
        val msg = runCatching { TarsReader(data).readStruct() }.getOrNull() ?: return
        val content = (msg[3] as? String)?.trim().orEmpty()
        if (content.isEmpty()) return
        val sender = msg[0] as? Map<*, *>
        val nick = (sender?.get(2) as? String).orEmpty().ifBlank { "虎牙用户" }
        val format = msg[6] as? Map<*, *>
        val color = (format?.get(0) as? Long)?.toInt() ?: 0
        emit(DanmakuMessage(userName = nick, text = content, color = if (color > 0) 0xFF000000.toInt() or color else 0))
    }

    /** 主播 uid（`lUid`）：注册分组用的是它，取值失败时退回频道号。 */
    private fun resolveStreamerUid(): Long? {
        val html = runCatching {
            val request = Request.Builder()
                .url("https://m.huya.com/$roomId")
                // 虎牙只在移动版（iPhone Safari）UA 下返回带房间号的 HNF_GLOBAL_INIT，
                // 桌面/安卓 UA 拿到的是不含频道号的 JS 外壳。
                .header("User-Agent", HUYA_PAGE_USER_AGENT)
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else response.body.string()
            }
        }.getOrNull() ?: return null

        fun pick(pattern: Regex): Long =
            pattern.find(html)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

        return sequenceOf(
            pick(HUYA_LUID_REGEX),
            pick(HUYA_CHANNEL_ID_REGEX),
            pick(HUYA_SUB_CHANNEL_ID_REGEX),
        ).firstOrNull { it > 0 }
    }

    /** command 16：payload = { tag0: ["live:uid", "chat:uid"], tag1: "" }。 */
    private fun buildRegisterPacket(uid: Long): ByteArray {
        val payload = TarsWriter().apply {
            writeStringList(listOf("live:$uid", "chat:$uid"), 0)
            writeString("", 1)
        }.toByteArray()
        return TarsWriter().apply {
            writeInt(COMMAND_REGISTER.toLong(), 0)
            writeBytes(payload, 1)
        }.toByteArray()
    }

    /** command 20：payload 为空。 */
    private fun buildHeartbeatPacket(): ByteArray = TarsWriter().apply {
        writeInt(COMMAND_HEARTBEAT.toLong(), 0)
        writeBytes(ByteArray(0), 1)
    }.toByteArray()

    companion object {
        private const val COMMAND_REGISTER = 16
        private const val COMMAND_HEARTBEAT = 20
        private const val COMMAND_PUSH = 7
        private const val COMMAND_BATCH = 22
        private const val URI_CHAT = 1400
        private const val URI_POPULARITY = 8006

        private const val HUYA_PAGE_USER_AGENT =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1"
    }
}

/** 极简 Tars 写入器：只覆盖弹幕进房需要的 int/string/bytes。 */
internal class TarsWriter {
    private val out = ByteArrayOutputStream()

    fun writeInt(value: Long, tag: Int) {
        when {
            value == 0L -> head(TYPE_ZERO, tag)
            value in -128L..127L -> {
                head(TYPE_INT8, tag)
                out.write((value and 0xFF).toInt())
            }
            value in -32768L..32767L -> {
                head(TYPE_INT16, tag)
                writeBigEndian(value, 2)
            }
            value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() -> {
                head(TYPE_INT32, tag)
                writeBigEndian(value, 4)
            }
            else -> {
                head(TYPE_INT64, tag)
                writeBigEndian(value, 8)
            }
        }
    }

    fun writeString(value: String, tag: Int) {
        val data = value.toByteArray(Charsets.UTF_8)
        if (data.size <= 255) {
            head(TYPE_STRING1, tag)
            out.write(data.size)
        } else {
            head(TYPE_STRING4, tag)
            writeBigEndian(data.size.toLong(), 4)
        }
        out.write(data)
    }

    fun writeBytes(value: ByteArray, tag: Int) {
        head(TYPE_SIMPLE_LIST, tag)
        head(TYPE_INT8, 0) // 元素类型
        // 长度字段的 tag 固定为 0（对齐虎牙客户端的 Tars 实现），写成 1 服务端会静默丢弃。
        writeInt(value.size.toLong(), 0)
        out.write(value)
    }

    /** 字符串列表（tars LIST）：tag 后直接跟元素个数，各元素自带 tag 0 的头。 */
    fun writeStringList(values: List<String>, tag: Int) {
        head(TYPE_LIST, tag)
        writeInt(values.size.toLong(), 0)
        values.forEach { writeString(it, 0) }
    }

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun head(type: Int, tag: Int) {
        if (tag < 15) {
            out.write((tag shl 4) or type)
        } else {
            out.write((15 shl 4) or type)
            out.write(tag)
        }
    }

    private fun writeBigEndian(value: Long, size: Int) {
        for (i in size - 1 downTo 0) {
            out.write(((value shr (8 * i)) and 0xFF).toInt())
        }
    }

    private companion object {
        const val TYPE_INT8 = 0
        const val TYPE_INT16 = 1
        const val TYPE_INT32 = 2
        const val TYPE_INT64 = 3
        const val TYPE_STRING1 = 6
        const val TYPE_STRING4 = 7
        const val TYPE_LIST = 9
        const val TYPE_STRUCT_END = 11
        const val TYPE_ZERO = 12
        const val TYPE_SIMPLE_LIST = 13
    }
}

/**
 * 极简 Tars 读取器：解析成 tag → 值（Long / String / ByteArray / 嵌套 Map）。
 * 结构体读到 STRUCT_END（type=11）结束，够用即可，不追求完整 Tars 语义。
 */
internal class TarsReader(private val buffer: ByteArray) {
    private var position = 0

    fun readStruct(depth: Int = 0): Map<Int, Any?> {
        if (depth > MAX_STRUCT_DEPTH) throw IllegalArgumentException("Tars 嵌套过深")
        val result = LinkedHashMap<Int, Any?>()
        while (position < buffer.size) {
            val head = readHead()
            if (head.type == TYPE_STRUCT_END) break
            result[head.tag] = readValue(head.type, depth)
        }
        return result
    }

    private fun readHead(): Head {
        if (position >= buffer.size) throw IllegalArgumentException("Tars 数据截断")
        val first = buffer[position++].toInt() and 0xFF
        var tag = first shr 4
        val type = first and 0x0F
        if (tag == 15) {
            if (position >= buffer.size) throw IllegalArgumentException("Tars tag 截断")
            tag = buffer[position++].toInt() and 0xFF
        }
        return Head(tag, type)
    }

    private fun readValue(type: Int, depth: Int): Any? = when (type) {
        TYPE_INT8 -> readSigned(1)
        TYPE_INT16 -> readSigned(2)
        TYPE_INT32 -> readSigned(4)
        TYPE_INT64 -> readSigned(8)
        TYPE_FLOAT -> Float.fromBits(readSigned(4).toInt())
        TYPE_DOUBLE -> Double.fromBits(readSigned(8))
        TYPE_STRING1 -> readBytes(readUnsignedByte()).toString(Charsets.UTF_8)
        TYPE_STRING4 -> readBytes(readSigned(4).toInt()).toString(Charsets.UTF_8)
        TYPE_MAP -> {
            // 先读出 key/value 的类型声明，再按数量解析。
            val keyHead = readHead()
            val valueHead = readHead()
            val size = readCollectionSize(readValue(readHead().type, depth))
            val map = LinkedHashMap<Any?, Any?>()
            repeat(size) {
                val key = readValue(keyHead.type, depth + 1)
                map[key] = readValue(valueHead.type, depth + 1)
            }
            map
        }
        TYPE_LIST -> {
            // tars LIST：先元素个数（tag 0），随后每个元素自带一个头。
            val size = readCollectionSize(readValue(readHead().type, depth))
            val list = ArrayList<Any?>(minOf(size, 1024))
            repeat(size) {
                list.add(readValue(readHead().type, depth + 1))
            }
            list
        }
        TYPE_STRUCT -> readStruct(depth + 1)
        TYPE_STRUCT_END -> null
        TYPE_ZERO -> 0L
        TYPE_SIMPLE_LIST -> {
            readHead() // 元素类型声明（通常为 int8）
            val size = readCollectionSize(readValue(readHead().type, depth))
            readBytes(size)
        }
        else -> null
    }

    private fun readCollectionSize(raw: Any?): Int {
        val size = (raw as? Long)?.toInt() ?: 0
        if (size < 0 || size > MAX_COLLECTION_SIZE) throw IllegalArgumentException("Tars 集合过大")
        return size
    }

    private fun readUnsignedByte(): Int {
        if (position >= buffer.size) throw IllegalArgumentException("Tars 数据截断")
        return buffer[position++].toInt() and 0xFF
    }

    private fun readSigned(size: Int): Long {
        if (size !in 1..8 || position + size > buffer.size) throw IllegalArgumentException("Tars 整数截断")
        var value = 0L
        for (i in 0 until size) {
            value = (value shl 8) or (buffer[position++].toLong() and 0xFF)
        }
        // 大端补码 → 有符号数
        val shift = 64 - size * 8
        return (value shl shift) shr shift
    }

    private fun readBytes(size: Int): ByteArray {
        if (size < 0 || size > MAX_STRING_BYTES || position + size > buffer.size) {
            throw IllegalArgumentException("Tars 字节长度非法")
        }
        val end = position + size
        val data = buffer.copyOfRange(position, end)
        position = end
        return data
    }

    private data class Head(val tag: Int, val type: Int)

    private companion object {
        const val MAX_COLLECTION_SIZE = 100_000
        const val MAX_STRING_BYTES = 1_048_576
        const val MAX_STRUCT_DEPTH = 32
        const val TYPE_INT8 = 0
        const val TYPE_INT16 = 1
        const val TYPE_INT32 = 2
        const val TYPE_INT64 = 3
        const val TYPE_FLOAT = 4
        const val TYPE_DOUBLE = 5
        const val TYPE_STRING1 = 6
        const val TYPE_STRING4 = 7
        const val TYPE_MAP = 8
        const val TYPE_LIST = 9
        const val TYPE_STRUCT = 10
        const val TYPE_STRUCT_END = 11
        const val TYPE_ZERO = 12
        const val TYPE_SIMPLE_LIST = 13
    }
}
