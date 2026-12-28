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
data class PlaybackQuality(
    @kotlinx.serialization.SerialName("n") val label: String = "",
    @kotlinx.serialization.SerialName("u") val url: String = "",
)

@Serializable
private data class PlaybackPayload(
    val u: String,
    val h: Map<String, String> = emptyMap(),
    val sniff: Boolean = false,
    /** 播放源 flag（vod_play_from），用于从全局 parses 里按 ext.flag 选解析接口。 */
    val f: String = "",
    /** playerContent 的 playUrl 指令（`json:` / `parse:`），交给播放前解析代理消费。 */
    val p: String = "",
    /** 站点级点击脚本（sites[].click），嗅探播放页时注入 WebView。 */
    val ck: String = "",
    /** 站点级超时秒数（sites[].timeout），嗅探时收紧预算。 */
    val to: Int = 0,
    /** jar 站点详情里的占位 id：播放时按需调 spider.playerContent(flag,id)，详情阶段不解析。 */
    val pr: Boolean = false,
    /** 该集所属源 lineId（跨源详情合并后仍需回到原 jar 站点解析）。 */
    val li: String = "",
    /** playerContent 的 format（如 `application/dash+xml`）：显式容器类型，避免无扩展名直链被误探测。 */
    val m: String = "",
    /** 多清晰度候选；旧包装无此字段时默认空列表。 */
    val q: List<PlaybackQuality> = emptyList(),
)

/** 解码结果：直链或嗅探页地址 + 需要随请求下发的 header。 */
data class WrappedPlayback(
    val url: String,
    val headers: Map<String, String>,
    /** true 表示 url 是网页地址，需要 WebView 嗅探真实直链（playerContent parse=1）。 */
    val needsSniff: Boolean,
    /** 播放源 flag，用于全局 parses 按 flag 选路。 */
    val flag: String = "",
    /** playerContent 的 playUrl 指令（`json:` / `parse:`）。 */
    val parseDirective: String = "",
    /** 站点级点击脚本（sites[].click），嗅探播放页时注入 WebView。 */
    val clickScript: String = "",
    /** 站点级超时秒数（sites[].timeout），嗅探时收紧预算。 */
    val timeoutSec: Int = 0,
    /** true 表示 url 是 jar 的 playerContent 入参（占位 id），播放时才解析。 */
    val needsPlayerContent: Boolean = false,
    /** 该集所属源 lineId，按需解析时用于回找 jar 站点。 */
    val lineId: String = "",
    /** playerContent 声明的容器 MIME（`format` 字段，如 `application/dash+xml`）。 */
    val mime: String = "",
    /** 当前集可选清晰度；空列表表示单地址/旧包装。 */
    val qualities: List<PlaybackQuality> = emptyList(),
)

object PlaybackPlayUrl {
    const val SCHEME = "tvbox-play://"

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun isWrapped(url: String): Boolean = url.startsWith(SCHEME)

    /**
     * 包装播放地址。无 header 且非嗅探时原样返回（普通直链不产生任何包装）。
     * url 里含 `#` 会破坏 vod_play_url 的集分隔约定，含 '#' 的地址不包装（保持旧行为）。
     */
    fun encode(
        url: String,
        headers: Map<String, String>,
        needsSniff: Boolean,
        flag: String = "",
        parseDirective: String = "",
        clickScript: String = "",
        timeoutSec: Int = 0,
        needsPlayerContent: Boolean = false,
        lineId: String = "",
        mime: String = "",
        qualities: List<PlaybackQuality> = emptyList(),
    ): String {
        val normalizedQualities = qualities
            .filter { it.url.isNotBlank() }
            .distinctBy { it.url }
        // flag/parseDirective/clickScript/timeoutSec 只在嗅探包装里有意义；直链无 header/mime 且单清晰度时不产生任何包装。
        if (!needsSniff && !needsPlayerContent && headers.isEmpty() && mime.isBlank() && normalizedQualities.size <= 1) return url
        if (url.contains('#')) return url
        val payload = PlaybackPayload(
            u = url, h = headers, sniff = needsSniff, f = flag, p = parseDirective,
            ck = clickScript, to = timeoutSec, pr = needsPlayerContent, li = lineId, m = mime,
            q = normalizedQualities,
        )
        val encoded = SpiderSourceCodec.base64Encode(json.encodeToString(payload).toByteArray(Charsets.UTF_8))
        return SCHEME + encoded + "/" + url
    }

    private const val DECODE_CACHE_MAX_ENTRIES = 256

    /** 包装 URL → 解码结果 LRU：整季建队列/反复切集时避免重复 base64 + JSON 解码。 */
    private val decodeCache = object : LinkedHashMap<String, WrappedPlayback>(
        DECODE_CACHE_MAX_ENTRIES,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, WrappedPlayback>?,
        ): Boolean = size > DECODE_CACHE_MAX_ENTRIES
    }

    fun decode(url: String): WrappedPlayback? {
        if (!url.startsWith(SCHEME)) return null
        synchronized(decodeCache) { decodeCache[url] }?.let { return it }
        val decoded = runCatching {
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
                flag = payload.f,
                parseDirective = payload.p,
                clickScript = payload.ck,
                timeoutSec = payload.to,
                needsPlayerContent = payload.pr,
                lineId = payload.li,
                mime = payload.m,
                qualities = payload.q.filter { it.url.isNotBlank() },
            )
        }.getOrNull() ?: return null
        synchronized(decodeCache) { decodeCache[url] = decoded }
        return decoded
    }

    /** 解包直链：非包装或解码失败时返回原值。 */
    fun unwrap(url: String): String = decode(url)?.url ?: url
}
