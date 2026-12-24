package com.tvbox.app.spider

import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 把 [SpiderSource] 编解码进 ApiLine.baseUrls 的伪 URL。
 * 这样做的好处：源管理 UI、持久化、屏蔽、镜像选择等既有链路均按 String 处理 baseUrls，
 * 无需为每个环节新增 spider 字段。
 *
 * Base64 用 android.util.Base64（minSdk 24 可用；java.util.Base64 是 API 26+，
 * 在 Android 7.x 盒子上会 NoClassDefFoundError——真机 p230 实测踩过）。
 * JVM 单测走 [encodeWith]/[decodeWith] 注入 [JvmBase64] 纯 Kotlin 实现，行为与线上等价。
 */
@Serializable
private data class SpiderPayload(
    val k: String,
    val e: String,
    val j: String,
    val n: String = "",
    val s: Int = 1,
    val q: Int = 1,
    // 新增字段全部带默认值：旧伪 URL（无这些键）仍可解码，旧包也忽略新键，双向兼容。
    val t: Int = 3,
    val f: Int = 1,
    val h: String = "",
    val c: String = "",
    // 站点级点击脚本/超时（sites[].click / sites[].timeout），带默认值，旧伪 URL 双向兼容。
    val ck: String = "",
    val to: Int = 0,
    // FongMi Site 其余字段（playUrl/danmaku/hide/indexs/lang），带默认值兼容旧伪 URL。
    val pu: String = "",
    val dm: Int = 1,
    val hi: Int = 0,
    val ix: Int = 0,
    val lg: String = "",
    val ch: Int = 1,
)

object SpiderSourceCodec {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    /** Base64 实现：线上默认 android.util.Base64；JVM 单测注入 [JvmBase64]（stub 会返回 null）。 */
    internal var base64Encode: (ByteArray) -> String = ::androidBase64Encode
    internal var base64Decode: (String) -> ByteArray = ::androidBase64Decode

    fun encode(source: SpiderSource): String = encodeWith(source, base64Encode)

    fun decode(url: String): SpiderSource? = decodeWith(url, base64Decode)

    /** 可注入 base64 编码器的编码入口，供 JVM 单测使用（线上 [encode] 行为与此等价）。 */
    internal fun encodeWith(source: SpiderSource, base64Encode: (ByteArray) -> String): String {
        val payload = SpiderPayload(
            k = source.siteKey,
            e = source.ext,
            j = source.jar,
            n = source.name,
            s = if (source.searchable) 1 else 0,
            q = if (source.quickSearch) 1 else 0,
            t = source.type,
            f = if (source.filterable) 1 else 0,
            h = source.header,
            c = source.categories,
            ck = source.click,
            to = source.timeoutSec,
            pu = source.playUrl,
            dm = source.danmaku,
            hi = source.hide,
            ix = source.indexs,
            lg = source.lang,
            ch = if (source.changeable) 1 else 0,
        )
        val raw = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        return SpiderSource.SCHEME + source.api + "|" + base64Encode(raw)
    }

    /** 可注入 base64 解码器的解码入口，供 JVM 单测使用（线上 [decode] 行为与此等价）。 */
    internal fun decodeWith(url: String, base64Decode: (String) -> ByteArray): SpiderSource? {
        if (!url.startsWith(SpiderSource.SCHEME)) return null
        return runCatching {
            val rest = url.removePrefix(SpiderSource.SCHEME)
            val sep = rest.indexOf('|')
            if (sep <= 0) return null
            val api = rest.substring(0, sep)
            val encoded = rest.substring(sep + 1)
            val payload = json.decodeFromString<SpiderPayload>(String(base64Decode(encoded), Charsets.UTF_8))
            SpiderSource(
                api = api,
                siteKey = payload.k,
                ext = payload.e,
                jar = payload.j,
                name = payload.n,
                searchable = payload.s != 0,
                quickSearch = payload.q != 0,
                type = payload.t,
                filterable = payload.f != 0,
                header = payload.h,
                categories = payload.c,
                click = payload.ck,
                timeoutSec = payload.to,
                playUrl = payload.pu,
                danmaku = payload.dm,
                hide = payload.hi,
                indexs = payload.ix,
                lang = payload.lg,
                changeable = payload.ch != 0,
            )
        }.getOrNull()
    }

    fun isSpiderUrl(url: String): Boolean = url.startsWith(SpiderSource.SCHEME)

    /** URL-safe、无补齐，输出与旧 java.util.Base64.getUrlEncoder().withoutPadding() 一致。 */
    private fun androidBase64Encode(raw: ByteArray): String =
        Base64.encodeToString(raw, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun androidBase64Decode(encoded: String): ByteArray =
        Base64.decode(encoded, Base64.URL_SAFE)
}

/** 纯 Kotlin 的 URL-safe Base64（无补齐编码），仅 JVM 单测使用——不依赖 Android/Java8 API。 */
internal object JvmBase64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(data: ByteArray): String {
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i + 2 < data.size) {
            val n = ((data[i].toInt() and 0xFF) shl 16) or ((data[i + 1].toInt() and 0xFF) shl 8) or (data[i + 2].toInt() and 0xFF)
            out.append(ALPHABET[(n shr 18) and 63]).append(ALPHABET[(n shr 12) and 63])
                .append(ALPHABET[(n shr 6) and 63]).append(ALPHABET[n and 63])
            i += 3
        }
        val rem = data.size - i
        if (rem == 1) {
            val n = (data[i].toInt() and 0xFF) shl 16
            out.append(ALPHABET[(n shr 18) and 63]).append(ALPHABET[(n shr 12) and 63])
        } else if (rem == 2) {
            val n = ((data[i].toInt() and 0xFF) shl 16) or ((data[i + 1].toInt() and 0xFF) shl 8)
            out.append(ALPHABET[(n shr 18) and 63]).append(ALPHABET[(n shr 12) and 63])
                .append(ALPHABET[(n shr 6) and 63])
        }
        return out.toString()
    }

    fun decode(text: String): ByteArray {
        val clean = text.trim().trimEnd('=')
        val bits = IntArray(clean.length) { idx ->
            val v = ALPHABET.indexOf(clean[idx])
            if (v < 0) throw IllegalArgumentException("非法 base64url 字符: ${clean[idx]}")
            v
        }
        val out = ByteArray(clean.length * 6 / 8)
        var acc = 0
        var accBits = 0
        var oi = 0
        for (v in bits) {
            acc = (acc shl 6) or v
            accBits += 6
            if (accBits >= 8) {
                accBits -= 8
                out[oi++] = ((acc shr accBits) and 0xFF).toByte()
            }
        }
        return out
    }
}
