package com.tvbox.app.spider

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 播放链路的伪 URL 编解码（参考 webtv/FongMi 把 header 挂到 MediaItem 的口径）。
 *
 * spider playerContent 返回的自定义请求头（UA/Referer/Cookie）必须跟随播放地址走完
 * 整条链路（详情 → 集列表 → 播放器 → 投屏），而既有链路全部按 String 处理 URL，
 * 所以把 header 内嵌进伪 URL 自描述传递：
 *
 * - 直链 + header：`tvbox-play://<base64url(json)>/<直链>`
 * - 需嗅探：`tvbox-play://<base64url(json)>`（json 里 sniff=true，url 是待嗅探网页）
 * - 普通 URL 原样透传，不产生包装（绝大多数集数零开销）。
 *
 * Base64 复用 [SpiderSourceCodec] 的可注入实现（线上 android.util.Base64，
 * JVM 单测注入 JvmBase64），避开 Android 7.x 无 java.util.Base64 的坑。
 */
@Serializable
private data class PlaybackPayload(
    val u: String,
    val h: Map<String, String> = emptyMap(),
    val sniff: Boolean = false,
)

/** 解码结果：直链或嗅探页地址 + 需要随请求下发的 header。 */
data class WrappedPlayback(
    val url: String,
    val headers: Map<String, String>,
    /** true 表示 url 是网页地址，需要 WebView 嗅探真实直链（playerContent parse=1）。 */
    val needsSniff: Boolean,
)

object PlaybackPlayUrl {
    const val SCHEME = "tvbox-play://"

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun isWrapped(url: String): Boolean = url.startsWith(SCHEME)

    /**
     * 包装播放地址。无 header 且非嗅探时原样返回（普通直链不产生任何包装）。
     * url 里含 `#` 会破坏 vod_play_url 的集分隔约定，含 '#' 的地址不包装（保持旧行为）。
     */
    fun encode(url: String, headers: Map<String, String>, needsSniff: Boolean): String {
        if (!needsSniff && headers.isEmpty()) return url
        if (url.contains('#')) return url
        val payload = PlaybackPayload(u = url, h = headers, sniff = needsSniff)
        val encoded = SpiderSourceCodec.base64Encode(json.encodeToString(payload).toByteArray(Charsets.UTF_8))
        return SCHEME + encoded + "/" + url
    }

    fun decode(url: String): WrappedPlayback? {
        if (!url.startsWith(SCHEME)) return null
        return runCatching {
            val rest = url.removePrefix(SCHEME)
            // base64url 输出不含 '/'，第一个 '/' 之前是 payload，之后是原始地址。
            val sep = rest.indexOf('/')
            val encoded = if (sep > 0) rest.substring(0, sep) else rest
            val payload = json.decodeFromString<PlaybackPayload>(
                String(SpiderSourceCodec.base64Decode(encoded), Charsets.UTF_8),
            )
            WrappedPlayback(
                url = payload.u,
                headers = payload.h,
                needsSniff = payload.sniff,
            )
        }.getOrNull()
    }

    /** 解包直链：非包装或解码失败时返回原值。 */
    fun unwrap(url: String): String = decode(url)?.url ?: url
}
