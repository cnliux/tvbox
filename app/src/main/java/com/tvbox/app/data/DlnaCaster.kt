package com.tvbox.app.data

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.data.network.NetworkException
import com.tvbox.app.data.network.executeCancellable
import com.tvbox.app.util.UntrustedInput
import com.tvbox.app.util.logSafeText
import com.tvbox.app.util.logSafeUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.io.IOException
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/** 局域网中发现的 DLNA/UPnP 媒体投放设备。 */
data class DlnaDevice(
    val name: String,
    val controlUrl: String,
    val location: String,
)

/**
 * 轻量 DLNA/UPnP 投屏实现：SSDP 发现 AVTransport 设备，再通过 SOAP 控制播放。
 *
 * 仅手机端使用；电视端不需要投屏入口。
 */
class DlnaCaster(context: Context) {
    private val appContext = context.applicationContext
    // 局域网 SOAP/描述请求：沿用统一客户端，但使用更短的 SOCKET 超时避免投屏卡住。
    // DLNA 投屏不是 [com.tvbox.app.data.network.Timeouts] 五档场景之一，预算保留本地常量（T1-09 门禁只认具名常量）。
    private val client = HttpClients.default.newBuilder()
        .connectTimeout(DLNA_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(DLNA_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(DLNA_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(DLNA_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    suspend fun discover(timeoutMs: Long = 3_500L): List<DlnaDevice> = withContext(Dispatchers.IO) {
        val locations = LinkedHashSet<String>()
        val multicastLock = acquireMulticastLock()
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 1_200
                val group = InetAddress.getByName(SSDP_ADDRESS)
                repeat(2) {
                    SSDP_SEARCH_TARGETS.forEach { target ->
                        val payload = searchPayload(target).toByteArray(Charsets.US_ASCII)
                        socket.send(DatagramPacket(payload, payload.size, group, SSDP_PORT))
                    }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                        parseLocation(String(packet.data, 0, packet.length))?.let(locations::add)
                    } catch (_: SocketTimeoutException) {
                        // 继续等待下一轮响应，直到整体超时。
                    }
                }
            }
        } finally {
            // S5-31：正常路径立即释放并从总闸注销；异常路径仍有 onTrimMemory 兜底。
            multicastLock?.let { guarded ->
                runCatching { guarded.lock.release() }
                com.tvbox.app.util.PowerResourceRegistry.unregister(guarded.handle)
            }
        }
        locations
            .mapNotNull { location ->
                runCatching { loadDevice(location) }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        Log.w(TAG, "loadDevice failed: ${logSafeUrl(location)} ${logSafeText(error.message)}")
                    }
                    .getOrNull()
            }
            .distinctBy { it.controlUrl }
    }

    suspend fun play(device: DlnaDevice, videoUrl: String, title: String): Result<Unit> = withContext(Dispatchers.IO) {
        // S1-05：URL 来自 SSDP Describe 响应，可被同网段伪造；只接受安全的 http(s) 公网地址，
        // 拦住 file:// / content:// 以及打本机 FLV 代理的回环地址。
        val safeUrl = UntrustedInput.requireHttpUrl(videoUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("不安全的投屏地址，已拒绝"))
        val metadata = buildMetadata(safeUrl, title)
        val setUri = sendSoap(
            device = device,
            action = "SetAVTransportURI",
            arguments = buildString {
                append("<InstanceID>0</InstanceID>")
                append("<CurrentURI>").append(escapeXml(safeUrl)).append("</CurrentURI>")
                append("<CurrentURIMetaData>").append(escapeXml(metadata)).append("</CurrentURIMetaData>")
            },
        )
        if (setUri.isFailure) {
            return@withContext setUri
        }
        sendSoap(device, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
    }

    suspend fun pause(device: DlnaDevice): Result<Unit> = withContext(Dispatchers.IO) {
        sendSoap(device, "Pause", "<InstanceID>0</InstanceID>")
    }

    suspend fun stop(device: DlnaDevice): Result<Unit> = withContext(Dispatchers.IO) {
        sendSoap(device, "Stop", "<InstanceID>0</InstanceID>")
    }

    /** 页面销毁时使用：由调用方提供作用域，不等待结果，避免阻塞主线程。 */
    fun stopAsync(device: DlnaDevice, scope: CoroutineScope) {
        scope.launch { stop(device) }
    }

    /** S5-31：锁 + 总闸句柄，正常 finally 注销，漏路径由 onTrimMemory 兜底。 */
    private class GuardedLock(
        val lock: WifiManager.MulticastLock,
        val handle: com.tvbox.app.util.PowerResourceRegistry.Releasable,
    )

    private fun acquireMulticastLock(): GuardedLock? = runCatching {
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return@runCatching null
        val lock = wifiManager.createMulticastLock("tvbox-dlna")
        lock.setReferenceCounted(false)
        lock.acquire()
        val handle = com.tvbox.app.util.PowerResourceRegistry.Releasable { runCatching { lock.release() } }
        com.tvbox.app.util.PowerResourceRegistry.register(handle)
        GuardedLock(lock, handle)
    }.getOrNull()

    private fun parseLocation(response: String): String? {
        return response.lineSequence()
            .firstOrNull { line -> line.substringBefore(':', "").trim().equals("LOCATION", ignoreCase = true) }
            ?.substringAfter(':', "")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private suspend fun loadDevice(location: String): DlnaDevice? {
        val safeLocation = UntrustedInput.requireHttpUrl(location, allowPrivateHost = true) ?: return null
        val xml = try {
            client.executeCancellable(Request.Builder().url(safeLocation).build()).use { response ->
                val input = response.body.byteStream()
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_DESCRIPTION_BYTES) return null
                    out.write(buffer, 0, read)
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } catch (_: NetworkException.Http) {
            // 非 AVTransport 设备或不可达地址：与原来一样静默跳过。
            return null
        }
        val root = parseXml(xml) ?: return null
        val name = root.getElementsByTagName("friendlyName")
            .item(0)
            ?.textContent
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "DLNA 设备"
        val services = root.getElementsByTagName("service")
        for (index in 0 until services.length) {
            val service = services.item(index) as? Element ?: continue
            val serviceType = childText(service, "serviceType")
            if (!serviceType.endsWith(AV_TRANSPORT_SERVICE_SUFFIX)) continue
            val controlUrl = childText(service, "controlURL")
            if (controlUrl.isBlank()) continue
            val absolute = runCatching { URL(URL(safeLocation), controlUrl).toString() }.getOrNull() ?: continue
            val safeControl = UntrustedInput.requireHttpUrl(absolute, allowPrivateHost = true) ?: continue
            return DlnaDevice(name = name, controlUrl = safeControl, location = safeLocation)
        }
        return null
    }

    private suspend fun sendSoap(device: DlnaDevice, action: String, arguments: String): Result<Unit> {
        val safeControlUrl = UntrustedInput.requireHttpUrl(device.controlUrl, allowPrivateHost = true)
            ?: return Result.failure(IllegalArgumentException("不安全的投屏控制地址，已拒绝"))
        val envelope = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?>""")
            append("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """)
            append("""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""")
            append("<s:Body>")
            append("<u:").append(action).append(" xmlns:u=\"").append(AV_TRANSPORT_SERVICE).append("\">")
            append(arguments)
            append("</u:").append(action).append(">")
            append("</s:Body></s:Envelope>")
        }
        val request = Request.Builder()
            .url(safeControlUrl)
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPAction", "\"$AV_TRANSPORT_SERVICE#$action\"")
            .post(envelope.toRequestBody(XML_MEDIA_TYPE))
            .build()
        return try {
            client.executeCancellable(request).use { }
            Result.success(Unit)
        } catch (error: NetworkException.Http) {
            Result.failure(IOException("投屏控制失败（${error.statusCode}）", error))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private fun buildMetadata(videoUrl: String, title: String): String = buildString {
        append("""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" """)
        append("""xmlns:dc="http://purl.org/dc/elements/1.1/" """)
        append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""")
        append("""<item id="0" parentID="-1" restricted="1">""")
        append("<dc:title>").append(escapeXml(title)).append("</dc:title>")
        append("<upnp:class>object.item.videoItem</upnp:class>")
        append("<res protocolInfo=\"http-get:*:video/*:*\">").append(escapeXml(videoUrl)).append("</res>")
        append("</item></DIDL-Lite>")
    }

    private fun parseXml(raw: String): Element? = runCatching {
        // 设备描述来自 SSDP 响应，先拒绝 DOCTYPE/ENTITY，再显式关闭外部实体与 XInclude。
        if (raw.contains("<!DOCTYPE", ignoreCase = true) || raw.contains("<!ENTITY", ignoreCase = true)) return null
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { isXIncludeAware = false }
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        factory.newDocumentBuilder()
            .parse(InputSource(StringReader(raw)))
            .documentElement
    }.getOrNull()

    private fun childText(parent: Element, tag: String): String {
        val children = parent.childNodes
        for (index in 0 until children.length) {
            val node = children.item(index)
            if (node is Element && node.nodeName.equals(tag, ignoreCase = true)) {
                return node.textContent?.trim().orEmpty()
            }
        }
        return ""
    }

    private fun escapeXml(value: String): String = buildString {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    private companion object {
        const val MAX_DESCRIPTION_BYTES = 256 * 1024
        const val TAG = "DlnaCaster"
        const val SSDP_ADDRESS = "239.255.255.250"
        const val SSDP_PORT = 1900
        // 局域网投屏的短超时口径（沿用 T1-09 前既有 3/5/10s，只除魔法数字、不改行为）。
        const val DLNA_CONNECT_TIMEOUT_MS = 3_000L
        const val DLNA_READ_TIMEOUT_MS = 5_000L
        const val DLNA_CALL_TIMEOUT_MS = 10_000L
        const val AV_TRANSPORT_SERVICE = "urn:schemas-upnp-org:service:AVTransport:1"
        const val AV_TRANSPORT_SERVICE_SUFFIX = "AVTransport:1"
        val XML_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()

        fun searchPayload(searchTarget: String): String = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: 239.255.255.250:1900\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 3\r\n")
            append("ST: ").append(searchTarget).append("\r\n")
            append("USER-AGENT: Android/UPnP/1.0 TVBox/1.0\r\n")
            append("\r\n")
        }

        /** 部分电视只响应 ssdp:all 或 AVTransport 搜索，因此同时发送多种 ST。 */
        val SSDP_SEARCH_TARGETS = listOf(
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:service:AVTransport:1",
            "ssdp:all",
        )
    }
}
