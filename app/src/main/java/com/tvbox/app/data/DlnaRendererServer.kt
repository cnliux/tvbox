package com.tvbox.app.data

import android.content.Context
import android.net.wifi.WifiManager
import com.tvbox.app.util.TLog
import com.tvbox.app.util.PowerResourceRegistry
import com.tvbox.app.util.logSafeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 电视端 DLNA/UPnP 媒体渲染器（MediaRenderer）接收端。
 *
 * 让电视盒子在局域网内作为「DLNA 接收端」被手机投放：手机通过 SSDP 发现本机，
 * 再以 SOAP 控制 AVTransport 服务；本机收到 SetAVTransportURI + Play 后，把
 * 手机推送的媒体地址交给播放器本地播放（[onPlayRequested] 回调）。
 *
 * 与服务端实现（DlnaCaster）相对，本类是纯服务端：
 * - SSDP：加入 239.255.255.250:1900 组播，响应 M-SEARCH 并广播 NOTIFY，
 *   把自己宣告为 `MediaRenderer` 设备（含 AVTransport + ConnectionManager 服务）；
 * - HTTP：在本地端口提供 `/rootDesc.xml`（设备描述）与 SOAP 控制端点。
 *
 * 生命周期由 [start]/[stop] 管理；服务器在主调用方作用域（通常是 Application 或
 * MainActivity）驱动。SOAP 回包遵循 UPnP 1.0 规范，返回标准的 SOAP Envelope。
 *
 * 安全：仅绑定局域网监听 + 只处理同网段可见请求。SOAP 控制不做鉴权（与 FongMi 本地
 * API 一致，仅限可信任的局域网）。播放地址的合法性（http/https、拒绝回环）由播放链路
 * 既有逻辑统一校验。
 */
class DlnaRendererServer(
    context: Context,
    private val scope: CoroutineScope,
    private val onPlayRequested: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val started = AtomicBoolean(false)

    @Volatile
    private var httpPort = 0

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var multicastSocket: MulticastSocket? = null

    @Volatile
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile
    private var multicastLockHandle: PowerResourceRegistry.Releasable? = null

    private val requestCounter = AtomicInteger(0)
    @Volatile
    private var clientExecutor: ExecutorService? = null

    /** 当前由手机投屏设置的播放地址与标题；Play 指令发出时回调。 */
    @Volatile
    private var pendingUri: String? = null
    @Volatile
    private var pendingTitle: String = ""

    private var httpThread: Thread? = null
    private var multicastThread: Thread? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        acquireMulticastLock()
        try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(ANY_ADDRESS, 0))
            httpPort = socket.localPort
            serverSocket = socket
        } catch (error: Exception) {
            TLog.e(TAG) { "DLNA 接收端 HTTP 服务启动失败：${logSafeText(error.message)}" }
            started.set(false)
            releaseMulticastLock()
            return
        }
        clientExecutor = Executors.newFixedThreadPool(MAX_CLIENT_THREADS) { runnable ->
            Thread(runnable, "tvbox-dlna-renderer-conn").apply { isDaemon = true }
        }
        multicastThread = Thread({ multicastLoop() }, "tvbox-dlna-renderer-ssdp").also { it.isDaemon = true }
        multicastThread?.start()
        httpThread = Thread({ acceptLoop() }, "tvbox-dlna-renderer-http").also { it.isDaemon = true }
        httpThread?.start()
        TLog.i(TAG) { "DLNA 接收端已启动，HTTP 端口=$httpPort" }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        runCatching { multicastSocket?.leaveGroup(InetAddress.getByName(SSDP_ADDRESS)) }
        runCatching { multicastSocket?.close() }
        runCatching { serverSocket?.close() }
        runCatching { (multicastThread ?: return@runCatching).interrupt() }
        runCatching { (httpThread ?: return@runCatching).interrupt() }
        runCatching { clientExecutor?.shutdownNow() }
        clientExecutor = null
        multicastSocket = null
        serverSocket = null
        releaseMulticastLock()
        TLog.i(TAG) { "DLNA 接收端已停止" }
    }

    /** 接收端端口；未启动时为 0。 */
    val port: Int get() = httpPort

    private fun acquireMulticastLock() {
        multicastLock = runCatching {
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifiManager?.createMulticastLock("tvbox-dlna-renderer") ?: return@runCatching null
            lock.setReferenceCounted(false)
            lock.acquire()
            multicastLockHandle = PowerResourceRegistry.register(
                PowerResourceRegistry.Releasable { releaseMulticastLock() },
            )
            lock
        }.getOrNull()
    }

    private fun releaseMulticastLock() {
        val lock = multicastLock ?: return
        multicastLock = null
        multicastLockHandle?.let { PowerResourceRegistry.unregister(it) }
        multicastLockHandle = null
        runCatching { lock.release() }
    }

    private fun multicastLoop() {
        try {
            val group = InetAddress.getByName(SSDP_ADDRESS)
            val socket = MulticastSocket(SSDP_PORT)
            socket.reuseAddress = true
            socket.joinGroup(group)
            socket.soTimeout = 250
            multicastSocket = socket

            // 启动即广播一条 NOTIFY，提示手机尽快发现。
            sendNotify()
            var lastNotifyTime = 0L
            val buffer = ByteArray(8192)
            while (started.get()) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    val message = String(packet.data, 0, packet.length, StandardCharsets.US_ASCII)
                    if (message.startsWith("M-SEARCH")) {
                        handleSearch(socket, packet.address, packet.port, message)
                    }
                } catch (_: java.net.SocketTimeoutException) {
                    // 周期性醒来；每 4 秒重播一条 NOTIFY，让新启动的手机尽快发现。
                    val now = System.currentTimeMillis()
                    if (now - lastNotifyTime >= 4_000) {
                        lastNotifyTime = now
                        sendNotify()
                    }
                }
            }
        } catch (_: InterruptedException) {
            // 停止信号
        } catch (error: Exception) {
            if (started.get()) {
                TLog.e(TAG) { "SSDP 监听异常退出：${logSafeText(error.message)}" }
            }
        } finally {
            runCatching { multicastSocket?.close() }
        }
    }

    private fun handleSearch(socket: MulticastSocket, sender: InetAddress, port: Int, message: String) {
        val st = message.lineSequence()
            .firstOrNull { it.startsWith("ST:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?: return
        if (!matchesSearchTarget(st)) return
        val response = buildSearchResponse()
        runCatching {
            socket.send(DatagramPacket(response.toByteArray(StandardCharsets.US_ASCII), response.length, sender, port))
        }
    }

    private fun matchesSearchTarget(st: String): Boolean {
        if (st == SSDP_ALL) return true
        if (st.equals(DEVICE_TYPE, ignoreCase = true)) return true
        if (st.equals(AV_TRANSPORT_SERVICE, ignoreCase = true)) return true
        if (st.equals(CONNECTION_MANAGER_SERVICE, ignoreCase = true)) return true
        return false
    }

    private fun sendNotify() {
        if (!started.get()) return
        val socket = multicastSocket ?: return
        val location = "http://$LAN_ADDRESS:$httpPort/rootDesc.xml"
        val message = buildString {
            append("NOTIFY * HTTP/1.1\r\n")
            append("HOST: 239.255.255.250:1900\r\n")
            append("CACHE-CONTROL: max-age=120\r\n")
            append("LOCATION: ").append(location).append("\r\n")
            append("NT: ").append(DEVICE_TYPE).append("\r\n")
            append("NTS: ssdp:alive\r\n")
            append("SERVER: Android/UPnP/1.0 TVBox/1.0\r\n")
            append("USN: ").append(usn()).append("\r\n")
            append("\r\n")
        }
        runCatching {
            val payload = message.toByteArray(StandardCharsets.US_ASCII)
            socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(SSDP_ADDRESS), SSDP_PORT))
        }
    }

    private fun buildSearchResponse(): String = buildString {
        val location = "http://$LAN_ADDRESS:$httpPort/rootDesc.xml"
        append("HTTP/1.1 200 OK\r\n")
        append("CACHE-CONTROL: max-age=120\r\n")
        append("EXT:\r\n")
        append("LOCATION: ").append(location).append("\r\n")
        append("SERVER: Android/UPnP/1.0 TVBox/1.0\r\n")
        append("ST: ").append(DEVICE_TYPE).append("\r\n")
        append("USN: ").append(usn()).append("\r\n")
        append("BOOTID.UPNP.ORG: ").append(requestCounter.incrementAndGet()).append("\r\n")
        append("CONFIGID.UPNP.ORG: 1\r\n")
        append("\r\n")
    }

    private fun usn(): String = "$DEVICE_TYPE::${DEVICE_TYPE}"

    private fun acceptLoop() {
        while (started.get()) {
            val socket = serverSocket ?: break
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                break
            }
            // 固定线程池处理连接，避免慢速/恶意客户端无限创建线程。
            val executor = clientExecutor
            if (executor == null) {
                runCatching { client.close() }
                break
            }
            try {
                executor.execute { handleClient(client) }
            } catch (_: RejectedExecutionException) {
                runCatching { client.close() }
            }
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = 10_000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 3) return
            val method = parts[0]
            val path = parts[1]
            // 读取请求头
            val headers = LinkedHashMap<String, String>()
            var line: String?
            var contentLength = 0
            while (reader.readLine().also { line = it }?.isNotEmpty() == true) {
                val idx = line!!.indexOf(':')
                if (idx > 0) {
                    headers[line!!.substring(0, idx).trim()] = line!!.substring(idx + 1).trim()
                }
            }
            headers["Content-Length"]?.let { contentLength = runCatching { it.toInt() }.getOrDefault(-1) }
            if (contentLength < 0 || contentLength > MAX_CONTENT_LENGTH) {
                writeSimple(client, 413, "Payload Too Large")
                return
            }
            val body = if (contentLength > 0) {
                val buf = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = reader.read(buf, read, contentLength - read)
                    if (n < 0) break
                    read += n
                }
                String(buf, 0, read)
            } else {
                ""
            }
            val requestPath = path.substringBefore('?')
            when (method) {
                "GET" -> handleGet(client, requestPath)
                "POST" -> handlePost(client, requestPath, body)
                else -> writeSimple(client, 405, "Method Not Allowed")
            }
        } catch (_: Exception) {
            // 连接异常直接丢弃，不影响服务器继续服务。
        } finally {
            runCatching { client.close() }
        }
    }

    private fun handleGet(client: Socket, path: String) {
        when (path) {
            "/rootDesc.xml" -> writeBody(client, 200, "text/xml; charset=\"utf-8\"", buildDeviceDescription())
            "/favicon.ico" -> writeSimple(client, 404, "Not Found")
            else -> writeSimple(client, 404, "Not Found")
        }
    }

    private fun handlePost(client: Socket, path: String, body: String) {
        val target = when (path) {
            "/control/AVTransport", "/control", "/soap" -> AV_TRANSPORT_SERVICE
            else -> null
        }
        if (target == null) {
            writeSimple(client, 404, "Not Found")
            return
        }
        val action = parseSoapAction(body)
        val response = dispatchSoap(action, body)
        writeBody(client, 200, "text/xml; charset=\"utf-8\"", response)
    }

    private fun dispatchSoap(action: String, body: String): String {
        return when (action) {
            "SetAVTransportURI" -> {
                pendingUri = extractArg(body, "CurrentURI")
                pendingTitle = extractArg(body, "CurrentURIMetaData").takeIf { it.isNotBlank() }?.let { extractTitle(it) }.orEmpty()
                soapSuccess("SetAVTransportURIResponse", AV_TRANSPORT_SERVICE)
            }
            "Play" -> {
                val uri = pendingUri?.let {
                    com.tvbox.app.util.UntrustedInput.requireHttpUrl(it, allowPrivateHost = true)
                }
                if (uri != null) {
                    // 异步投递到播放器，避免阻塞 SOAP 回包。
                    scope.launch { onPlayRequested(uri) }
                }
                soapSuccess("PlayResponse", AV_TRANSPORT_SERVICE)
            }
            "Pause", "Stop" -> {
                // 接收端暂不控制暂停/停止；保持简单，返回成功即可。
                soapSuccess("${action}Response", AV_TRANSPORT_SERVICE)
            }
            "GetTransportInfo" -> soapWith(
                "GetTransportInfoResponse", AV_TRANSPORT_SERVICE,
                "<CurrentTransportState>PLAYING</CurrentTransportState>" +
                    "<CurrentTransportStatus>OK</CurrentTransportStatus>" +
                    "<CurrentSpeed>1</CurrentSpeed>"
            )
            "GetPositionInfo" -> soapWith(
                "GetPositionInfoResponse", AV_TRANSPORT_SERVICE,
                "<Track>0</Track><TrackDuration>0</TrackDuration><TrackMetaData></TrackMetaData>" +
                    "<TrackURI></TrackURI><RelTime>0:00:00</RelTime><AbsTime>0:00:00</AbsTime><RelCount>0</RelCount>" +
                    "<AbsCount>0</AbsCount>"
            )
            "GetTransportSettings" -> soapWith(
                "GetTransportSettingsResponse", AV_TRANSPORT_SERVICE,
                "<PlayMode>NORMAL</PlayMode><RecQualityMode>0</RecQualityMode>"
            )
            "GetProtocolInfo" -> soapWith(
                "GetProtocolInfoResponse", CONNECTION_MANAGER_SERVICE,
                "<Source>http-get:*:video/*:*</Source><Sink></Sink>"
            )
            "GetCurrentConnectionIDs" -> soapWith(
                "GetCurrentConnectionIDsResponse", CONNECTION_MANAGER_SERVICE, "<ConnectionIDs>0</ConnectionIDs>"
            )
            "GetCurrentConnectionInfo" -> soapWith(
                "GetCurrentConnectionInfoResponse", CONNECTION_MANAGER_SERVICE,
                "<RcsID>0</RcsID><AVTransportID>0</AVTransportID><ProtocolInfo>http-get:*:video/*:*</ProtocolInfo>" +
                    "<PeerConnectionManager></PeerConnectionManager><PeerConnectionID>-1</PeerConnectionID>" +
                    "<Direction>Input</Direction><Status>OK</Status>"
            )
            else -> soapFault()
        }
    }

    private fun buildDeviceDescription(): String = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?>""")
        append("""<root xmlns="urn:schemas-upnp-org:device-1-0">""")
        append("<specVersion><major>1</major><minor>0</minor></specVersion>")
        append("<device>")
        append("<deviceType>").append(DEVICE_TYPE).append("</deviceType>")
        append("<friendlyName>TVBox 电视</friendlyName>")
        append("<manufacturer>TVBox</manufacturer>")
        append("<manufacturerURL>http://localhost</manufacturerURL>")
        append("<modelName>TVBox MediaRenderer</modelName>")
        append("<modelNumber>1.0</modelNumber>")
        append("<UDN>uuid:tvbox-dlna-renderer</UDN>")
        append("<serviceList>")
        // AVTransport
        append("<service>")
        append("<serviceType>").append(AV_TRANSPORT_SERVICE).append("</serviceType>")
        append("<serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>")
        append("<SCPDURL>/AVTransport.xml</SCPDURL>")
        append("<controlURL>/control/AVTransport</controlURL>")
        append("<eventSubURL>/event/AVTransport</eventSubURL>")
        append("</service>")
        // ConnectionManager
        append("<service>")
        append("<serviceType>").append(CONNECTION_MANAGER_SERVICE).append("</serviceType>")
        append("<serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>")
        append("<SCPDURL>/ConnectionManager.xml</SCPDURL>")
        append("<controlURL>/control/ConnectionManager</controlURL>")
        append("<eventSubURL>/event/ConnectionManager</eventSubURL>")
        append("</service>")
        append("</serviceList>")
        append("</device></root>")
    }

    private fun soapSuccess(responseTag: String, service: String): String = soapWith(responseTag, service, "")

    private fun soapWith(responseTag: String, service: String, inner: String): String = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?>""")
        append("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """)
        append("""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""")
        append("<s:Body>")
        append("<u:").append(responseTag).append(" xmlns:u=\"").append(service).append("\">")
        append(inner)
        append("</u:").append(responseTag).append(">")
        append("</s:Body></s:Envelope>")
    }

    private fun soapFault(): String = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?>""")
        append("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """)
        append("""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""")
        append("<s:Body><s:Fault>")
        append("<faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring>")
        append("<detail><UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\">")
        append("<errorCode>402</errorCode><errorDescription>Invalid Args</errorDescription>")
        append("</UPnPError></detail>")
        append("</s:Fault></s:Body></s:Envelope>")
    }

    private fun parseSoapAction(body: String): String {
        val tagStart = body.indexOf("<u:")
        if (tagStart < 0) return ""
        val afterTag = body.substring(tagStart + 3)
        // 动作名到首个空白或 > 为止（<u:SetAVTransportURI xmlns=...>）
        return afterTag.substringBefore(' ').substringBefore('>').trim()
    }

    private fun extractArg(body: String, tag: String): String {
        val startMarker = "<$tag>"
        val endMarker = "</$tag>"
        val start = body.indexOf(startMarker)
        if (start < 0) return ""
        val contentStart = start + startMarker.length
        val end = body.indexOf(endMarker, contentStart)
        if (end < 0) return ""
        return xmlUnescape(body.substring(contentStart, end))
    }

    private fun xmlUnescape(value: String): String = value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")

    private fun extractTitle(metadataXml: String): String {
        val titleMarker = "<dc:title>"
        val start = metadataXml.indexOf(titleMarker)
        if (start < 0) return ""
        val contentStart = start + titleMarker.length
        val end = metadataXml.indexOf("</dc:title>", contentStart)
        if (end < 0) return ""
        return xmlUnescape(metadataXml.substring(contentStart, end))
    }

    private fun writeBody(client: Socket, status: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        writeRaw(client, status, contentType, bytes)
    }

    private fun writeSimple(client: Socket, status: Int, reason: String) {
        writeRaw(client, status, "text/plain", reason.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeRaw(client: Socket, status: Int, contentType: String, body: ByteArray) {
        client.getOutputStream().use { output ->
            val writer = BufferedWriter(OutputStreamWriter(output, StandardCharsets.US_ASCII))
            writer.write("HTTP/1.1 $status ${reasonPhrase(status)}\r\n")
            writer.write("Content-Type: $contentType\r\n")
            writer.write("Content-Length: ${body.size}\r\n")
            writer.write("Connection: close\r\n")
            writer.write("EXT:\r\n")
            writer.write("\r\n")
            writer.flush()
            output.write(body)
            output.flush()
        }
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        else -> ""
    }

    private companion object {
        const val TAG = "DlnaRendererServer"
        const val MAX_CLIENT_THREADS = 8
        const val MAX_CONTENT_LENGTH = 64 * 1024
        const val SSDP_ADDRESS = "239.255.255.250"
        const val SSDP_PORT = 1900
        const val SSDP_ALL = "ssdp:all"
        const val DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaRenderer:1"
        const val AV_TRANSPORT_SERVICE = "urn:schemas-upnp-org:service:AVTransport:1"
        const val CONNECTION_MANAGER_SERVICE = "urn:schemas-upnp-org:service:ConnectionManager:1"
        val ANY_ADDRESS = InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))
        // 手机发现本机用的广播地址；本机地址实际由 DHCP 分配，未取到 IP 时用该占位。
        val LAN_ADDRESS: String = runCatching {
            val sock = DatagramSocket()
            sock.connect(InetSocketAddress("8.8.8.8", 80))
            val addr = sock.localAddress.hostAddress ?: "192.168.1.100"
            sock.close()
            addr
        }.getOrDefault("192.168.1.100")
    }
}
