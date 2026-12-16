package com.tvbox.app.platformlive

import android.util.Base64
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 平台直播签名/解析纯函数——**按 pure_live（liuchuancong/pure_live）Dart 源码迁移**，
 * 而非照搬旧 Go 桥接（两者算法不同，例如虎牙 uid 旋转与 fm 模板处理）。
 *
 * 对应源码：
 * - 虎牙：`lib/shared/platforms/huya/huya_site.dart` 的 buildAntiCode / rotateViewerUid32、
 *   `huya_utils.dart` 的 rotl64；
 * - 斗鱼：`lib/shared/platforms/douyu/douyu_site.dart` 的 parsePlayUrl / parsePlayQualities、
 *   `core/network/douyu_utils.dart` 的签名口径。
 *
 * 不依赖 Android 运行时，可在 JVM 单测完整覆盖。
 * - Android 7.x（p230）无 java.util.Base64（API 26+）：base64 走可注入实现，线上 android.util.Base64，
 *   JVM 单测注入 JDK/纯实现（同 SpiderSourceCodec 口径）。
 * - 时间/随机值显式注入，保证签名可复现、可单测。
 */
internal object PlSigning {

    /** base64 解码（标准表，含缺失 padding 的 normalize），线上 android.util.Base64。 */
    internal var base64Decode: (String) -> ByteArray = { encoded ->
        Base64.decode(normalizeBase64(encoded), Base64.DEFAULT)
    }

    /** 平台直播随机源，默认 java.util.Random；单测注入固定值保证可复现。 */
    internal var random: () -> Double = { java.util.Random().nextDouble() }

    fun md5Hex(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    /** base64.normalize：补齐缺失的 '=' padding（Dart base64.normalize 等价）。 */
    internal fun normalizeBase64(encoded: String): String {
        val trimmed = encoded.trim()
        val rem = trimmed.length % 4
        if (rem == 0) return trimmed
        return trimmed + "=".repeat(4 - rem)
    }

    /**
     * rotateViewerUid32（pure_live HuyaSite.rotateViewerUid32）：
     * 只旋转低 32 位（循环左移 8 位），保留高 32 位——真实匿名 uid 通常 > 2^32。
     */
    fun rotateViewerUid32(value: Long): Long {
        val low = value and 0xFFFFFFFFL
        val high = value - low
        val rotatedLow = ((low shl 8) or (low ushr 24)) and 0xFFFFFFFFL
        return high or rotatedLow
    }

    /** 解析 query 为 key→值（保留首个，对应 Dart Uri(query).queryParameters）。 */
    fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = decodeQuery(if (eq >= 0) pair.substring(0, eq) else pair)
            val value = decodeQuery(if (eq >= 0) pair.substring(eq + 1) else "")
            if (!result.containsKey(key)) result[key] = value
        }
        return result
    }

    private fun decodeQuery(value: String): String = runCatching {
        URLDecoder.decode(value, "UTF-8")
    }.getOrDefault(value)

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /**
     * 虎牙 buildAntiCode（pure_live HuyaSite.buildAntiCode 1:1 迁移）。
     *
     * @param nowMillis 当前毫秒时间戳（注入以便单测复现）
     * @return 签名后的 query 串；缺 fm/wsTime、模板不完整或租约过期时抛出异常（由调用方兜底）
     */
    fun buildHuyaAntiCode(
        stream: String,
        viewerUid: Long,
        antiCode: String,
        nowMillis: Long,
    ): String {
        val original = parseQuery(antiCode)
        val encodedFm = original["fm"]?.trim().orEmpty()
        if (encodedFm.isEmpty()) return antiCode

        val ctype = original["ctype"]?.trim()?.takeIf { it.isNotEmpty() } ?: "huya_webh5"
        val platformId = original["t"]?.trim()?.takeIf { it.isNotEmpty() } ?: "100"
        val isWap = platformId == "103"
        val currentMillis = nowMillis
        val currentSeconds = currentMillis / 1000L
        val uid = if (viewerUid > 0) viewerUid else FALLBACK_VIEWER_UID

        val wsTimeRaw = original["wsTime"]?.trim().orEmpty()
        val wsTimeSeconds = wsTimeRaw.toLongOrNull(16)
            ?: throw IllegalArgumentException("Huya AntiCode has no valid wsTime")
        if (currentSeconds > wsTimeSeconds + 300L) {
            throw IllegalStateException("Huya AntiCode lease expired")
        }
        val wsTime = wsTimeRaw.lowercase()
        val seqId = uid + currentMillis
        val secretHash = md5Hex("$seqId|$ctype|$platformId")

        val convertUid = rotateViewerUid32(uid)
        val calcUid = if (isWap) uid else convertUid

        // fm 是服务端模板：解码后含 $0..$3 四个占位符，整串替换（不按 '_' 拆分）。
        val secretTemplate = String(base64Decode(encodedFm), Charsets.UTF_8)
        if (!listOf("\$0", "\$1", "\$2", "\$3").all { placeholder -> secretTemplate.contains(placeholder) }) {
            throw IllegalArgumentException("Huya AntiCode fm template is incomplete")
        }
        val secretStr = secretTemplate
            .replaceFirst("\$0", calcUid.toString())
            .replaceFirst("\$1", stream)
            .replaceFirst("\$2", secretHash)
            .replaceFirst("\$3", wsTime)
        val wsSecret = md5Hex(secretStr)

        val ct = ((wsTimeSeconds.toDouble() + random()) * 1000).toLong()
        val uuid = ((((ct % 10_000_000_000L).toDouble() + random()) * 1e3) % 0xFFFFFFFFL).toLong().toString()

        val out = LinkedHashMap(original)
        out.remove("wsSecret"); out.remove("seqid"); out.remove("u")
        out.remove("uid"); out.remove("uuid"); out.remove("fm")
        out["wsSecret"] = wsSecret
        out["wsTime"] = wsTime
        out["seqid"] = seqId.toString()
        out["ctype"] = ctype
        out["ver"] = "1"
        out["fs"] = original["fs"] ?: "bgct"
        out["t"] = platformId
        if (isWap) {
            out["uid"] = uid.toString()
            out["uuid"] = uuid
        } else {
            out["u"] = convertUid.toString()
        }
        return buildQuery(out)
    }

    private fun buildQuery(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) -> "${encodeQuery(k)}=${encodeQuery(v)}" }

    /** 斗鱼 rtmp_live 的 pythonUnquote：只解 %XX，不做 '+' → 空格。 */
    fun pythonUnquote(value: String): String {
        if ('%' !in value) return value
        return runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
    }

    /** 斗鱼 parsePlayUrl 的核心：rtmp_url（去尾斜杠）+ unquote(rtmp_live)（去首斜杠）。 */
    fun buildDouyuStreamUrl(rtmpUrl: String, rtmpLive: String): String {
        val base = rtmpUrl.trim().trimEnd('/')
        val path = pythonUnquote(rtmpLive.trim()).trimStart('/')
        if (base.isEmpty() || path.isEmpty()) return ""
        // 若 rtmp_live 本身已是完整 http(s) 地址，直接返回（pure_live 对完整签名地址的兼容）。
        if (path.startsWith("http://", true) || path.startsWith("https://", true)) return path
        return "$base/$path"
    }

    private const val HEX = "0123456789abcdef"
    /** pure_live 匿名观看者 uid 兜底（HuyaSite._fallbackViewerUid）；由运行时可覆盖。 */
    @Volatile
    var fallbackViewerUid: Long = 1_400_000_000_000L + (java.util.Random().nextInt(1_000_000) * 100_000L) +
        java.util.Random().nextInt(100_000)
    private val FALLBACK_VIEWER_UID: Long get() = fallbackViewerUid
}
