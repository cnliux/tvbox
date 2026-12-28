package com.tvbox.app.spider

import com.github.catvod.crawler.Spider
import com.tvbox.app.domain.stripHeaderSuffix
import com.tvbox.app.util.TLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 判断一段播放串里的地址是否是播放器可直接吃的直链。
 *
 * spider 详情（detailContent）的 vod_play_url 有两种形态：
 * - 确定站点：`第01集$https://xx.m3u8` —— 直链，无需任何解析；
 * - 不确定站点：`第01集$8ab12c`（裸 id 占位符）—— 必须调 spider.playerContent(flag, id)
 *   换成真实直链，否则播放器拿到的是无效地址。
 */
internal fun isDirectPlayableUrl(url: String): Boolean =
    DIRECT_URL_REGEX.containsMatchIn(url.trim())

// 直链 scheme 白名单：基础协议 + 网盘类自定义 scheme（pan/aliyun/quark/baidu/xunlei/123）。
// 网盘 jar 的 playerContent 常直接返回这类直链；不在白名单会被当占位符去调 playerContent，
// 进而 ExoPlayer 报"容器/编码不支持"。放行后交给播放器按其内置协议处理（或不支持则明确报错）。
// magnet 特例：magnet 是 `magnet:?xt=`（无 `//`）且 ExoPlayer 无法直接播放，保持"占位符"语义
// 交给 playerContent/BT 解析处理，不放行。
private val DIRECT_URL_REGEX = Regex("^(https?|ftps?|rtmps?|rtsps?|udp|concat|magnet|proxy|assets?|file|pan|aliyun|quark|baidu|xunlei|123)://", RegexOption.IGNORE_CASE)

/** playerContent 返回 JSON 里我们关心的字段。 */
internal data class SpiderPlayerContent(
    val url: String,
    val needsParse: Boolean,
    /** 自定义请求头（playerContent 的 `header` 字段），播放与嗅探时需随请求下发。 */
    val headers: Map<String, String> = emptyMap(),
    /** parse 代理前缀（playerContent 的 `playUrl` 字段）：`json:` 开头走 JSON 解析接口，否则作为嗅探页前缀。 */
    val playUrl: String = "",
    /** playerContent 的 `format` 字段（原始值，如 `application/dash+xml`）。 */
    val format: String = "",
    /** 站点自述提示（FongMi `Result.msg`）：如「未扫码登录无法观看」。 */
    val msg: String = "",
    /** 同一集的可选清晰度候选；空列表表示单地址。 */
    val qualities: List<PlaybackQuality> = emptyList(),
)

/** 常见直链媒体扩展名：用于识别「parse=1 但 url 本身就是媒体直链」的生态返回（如酷狗 MP3）。 */
private val MEDIA_FILE_REGEX = Regex(
    "\\.(?:m3u8|mp4|mp3|m4a|aac|flac|wav|ogg|mkv|flv|mov|webm|m4v|ts|mpd|rmvb|avi|iso)(?:$|[?#&])",
    RegexOption.IGNORE_CASE,
)

/** url 是否带明确的媒体扩展名（忽略查询串/片段）。 */
internal fun looksLikeDirectMediaUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) return false
    return MEDIA_FILE_REGEX.containsMatchIn(trimmed.substringBefore('#'))
}

/**
 * 归一化 playerContent 的 `format` 为 media3 可识别的容器 MIME：
 * - DASH MPD → `application/dash+xml`（对应哔哩哔哩 csp_Bili 的 `f.c()`）；
 * - HLS → `application/x-mpegURL`；其余 `video/` 开头的类型原样保留；
 * - `application/octet-stream` 等泛型值不携带（交给扩展名/探测判断）。
 */
internal fun normalizePlaybackFormat(raw: String): String {
    val text = raw.trim().lowercase()
    if (text.isEmpty()) return ""
    return when {
        text.contains("dash+xml") -> "application/dash+xml"
        text.contains("mpegurl") || text == "application/vnd.apple.mpegurl" -> "application/x-mpegURL"
        text.startsWith("video/") -> text
        else -> ""
    }
}

/**
 * 透传 playerContent 的 header 时剔除会破坏 HTTP 请求的头：
 * Host/Content-Length 由协议栈按目标地址生成，Connection/Transfer-Encoding 等属于逐跳头，
 * Range/Accept-Encoding 交给播放器自己协商（固定值会破坏拖动与解压）。
 * 其余头（Icy-MetaData、Origin、自定义鉴权头等）与 FongMi 一样原样透传。
 */
private val HEADER_DENIED_KEYS = setOf(
    "host",
    "content-length",
    "connection",
    "transfer-encoding",
    "upgrade",
    "proxy-connection",
    "keep-alive",
    "te",
    "trailer",
    "expect",
    "range",
    "if-range",
    "accept-encoding",
)

/**
 * 解析 playerContent 的 `header` 字段。生态里有两种形态：JSON 对象，或内嵌 JSON 的字符串。
 * 除 [HEADER_DENIED_KEYS] 外全部透传（对齐 FongMi ParseJob.getHeader），`ua` 统一规范成 `User-Agent`。
 */
internal fun parseHeaderField(element: kotlinx.serialization.json.JsonElement?): Map<String, String> {
    if (element == null) return emptyMap()
    val obj = when (element) {
        is kotlinx.serialization.json.JsonObject -> element
        is JsonPrimitive -> runCatching { Json.parseToJsonElement(element.content).jsonObject }.getOrNull()
        else -> null
    } ?: return emptyMap()
    val result = LinkedHashMap<String, String>()
    obj.forEach { (key, value) ->
        val text = (value as? JsonPrimitive)?.content ?: return@forEach
        if (text.isBlank()) return@forEach
        val lower = key.trim().lowercase()
        if (lower in HEADER_DENIED_KEYS) return@forEach
        val normalized = if (lower == "ua") "User-Agent" else key.trim()
        result[normalized] = text
    }
    return result
}

/** 站点级 header JSON → 播放请求头（仅 UA/Referer/Cookie 白名单，`ua` 归一成 `User-Agent`）。 */
internal fun parseSiteHeaderForPlayback(headerJson: String): Map<String, String> {
    val trimmed = headerJson.trim()
    if (trimmed.isEmpty()) return emptyMap()
    return parseHeaderField(runCatching { Json.parseToJsonElement(trimmed) }.getOrNull())
}

/**
 * 解析 playerContent 的返回。
 *
 * 生态里的返回形态不止一种：
 * - 直接返回裸 URL 字符串（不走 JSON）；
 * - `{"url":"https://...","parse":0}`（parse=1 表示需要解析/嗅探，宿主用 WebView 嗅探兜底）；
 * - `"url"` 是数组（如 `["名称","https://..."]` 或多清晰度嵌套），取最后一个像直链的元素；
 * - `playUrl`：`json:` 开头是 JSON 解析接口（GET playUrl+url，返回 `{"url":...}`），
 *   否则是嗅探页前缀（嗅探地址 = playUrl + url，对齐 FongMi ParseJob startWeb）。
 *
 * 无法得到任何可播目标时返回 null，调用方保留原占位符（不比不解析差）。
 */
/**
 * 一集多源：生态里 playerContent 可能返回 `url1|url2` 这种用 `|` 拼接的多个地址
 * （FongMi 的 Url bean 同口径）。整串直接交给播放器会请求带 `|` 的非法地址，
 * CDN 通常回 403/500，因此这里取第一个可直链的地址。
 */
private fun firstPlayableUrl(raw: String): String {
    val parts = raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size <= 1) return stripPlayMarker(stripHeaderSuffix(raw.trim()))
    // 部分 jar 的 playerContent 把 `@ffm3u8@片名@1` 这类后缀拼在直链后面，整串请求必然 404。
    return stripPlayMarker(stripHeaderSuffix(parts.firstOrNull { isDirectPlayableUrl(it) } ?: parts.first()))
}

/**
 * 部分解析接口（如热播 csp_TTian 的 ffzy 线路）会把 `qiaojino` 标记直接拼在 m3u8 地址末尾，
 * 服务端按带标记的路径返回 404；去掉标记后才是真实媒体地址。
 * 只对「标记前已是明确媒体扩展名」的地址生效，避免误伤正常 URL。
 */
private const val PLAY_MARKER_SUFFIX = "qiaojino"

internal fun stripPlayMarker(url: String): String {
    if (!url.endsWith(PLAY_MARKER_SUFFIX, ignoreCase = true)) return url
    val base = url.dropLast(PLAY_MARKER_SUFFIX.length)
    return if (MEDIA_FILE_REGEX.containsMatchIn(base)) base else url
}

private fun isPlayableCandidate(url: String, playUrl: String): Boolean =
    isDirectPlayableUrl(url) || playUrl.isNotBlank()

private fun firstStringField(obj: JsonObject, keys: List<String>): String {
    for (key in keys) {
        val value = (obj[key] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (value.isNotEmpty()) return value
    }
    return ""
}

/**
 * 从 playerContent 的 `url` 字段提取多清晰度候选，兼容生态常见形态：
 * 扁平 `[标签, 地址, ...]`、嵌套 `[[标签, 地址], ...]`、对象 `[{name, url}, ...]`、纯地址数组。
 * 每个地址都经 [firstPlayableUrl] 清理；按 URL 去重并保持出现顺序。
 */
internal fun parseQualityCandidates(urlEl: JsonElement?, playUrl: String): List<PlaybackQuality> {
    if (urlEl == null) return emptyList()
    val raw = mutableListOf<Pair<String, String>>()
    fun add(label: String, rawUrl: String) {
        val url = firstPlayableUrl(rawUrl.trim())
        if (url.isNotBlank() && isPlayableCandidate(url, playUrl)) raw.add(label.trim() to url)
    }
    when (urlEl) {
        is JsonPrimitive -> add("", urlEl.content)
        is JsonArray -> {
            val allPrimitive = urlEl.isNotEmpty() && urlEl.all { it is JsonPrimitive }
            if (allPrimitive) {
                val strings = urlEl.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }.filter { it.isNotEmpty() }
                var i = 0
                while (i < strings.size) {
                    val current = strings[i]
                    if (isPlayableCandidate(firstPlayableUrl(current), playUrl)) {
                        add("", current)
                        i++
                    } else if (i + 1 < strings.size && isPlayableCandidate(firstPlayableUrl(strings[i + 1]), playUrl)) {
                        add(current, strings[i + 1])
                        i += 2
                    } else {
                        i++
                    }
                }
            } else {
                for (element in urlEl) {
                    when (element) {
                        is JsonArray -> {
                            val strings = element.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }.filter { it.isNotEmpty() }
                            val url = strings.firstOrNull { isPlayableCandidate(firstPlayableUrl(it), playUrl) }
                            val label = strings.firstOrNull { it != url }.orEmpty()
                            if (url != null) add(label, url)
                        }
                        is JsonObject -> {
                            val label = firstStringField(element, listOf("name", "label", "title", "quality", "text", "desc"))
                            val url = firstStringField(element, listOf("url", "playUrl", "src", "link"))
                            if (url.isNotEmpty()) add(label, url)
                        }
                        is JsonPrimitive -> add("", element.content)
                        else -> Unit
                    }
                }
            }
        }
        else -> Unit
    }
    return raw
        .distinctBy { it.second }
        .mapIndexed { index, (label, url) ->
            PlaybackQuality(label = label.ifBlank { "清晰度 ${index + 1}" }, url = url)
        }
}

internal fun parsePlayerContentJson(raw: String?): SpiderPlayerContent? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    // FongMi 的两个 Extractor scheme：
    // - `video://<url>`：去掉前缀直接播（Video.java: `url.substring(8)`）；
    // - `webview://<url>`：把原页面交给 WebView 嗅探（WebView.java 原样返回，随后 parse=1 走嗅探）。
    // 不认这两种 scheme 时，播放器会拿到 `video://https://...` 这种非法地址直接失败。
    if (trimmed.startsWith("video://", ignoreCase = true) || trimmed.startsWith("webview://", ignoreCase = true)) {
        val webView = trimmed.startsWith("webview://", ignoreCase = true)
        val inner = trimmed.substring(if (webView) 10 else 8).trim()
        if (inner.isEmpty()) return null
        return SpiderPlayerContent(url = inner, needsParse = webView)
    }
    // 形态 1：裸 URL。
    if (isDirectPlayableUrl(trimmed)) return SpiderPlayerContent(url = firstPlayableUrl(trimmed), needsParse = false)
    val root = runCatching { Json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
    val headers = parseHeaderField(root["header"])
    val playUrl = (root["playUrl"] as? JsonPrimitive)?.content?.trim().orEmpty()
    val format = (root["format"] as? JsonPrimitive)?.content?.trim().orEmpty()
    val msg = (root["msg"] as? JsonPrimitive)?.content?.trim().orEmpty()
    val urlEl = root["url"]
    val qualities = parseQualityCandidates(urlEl, playUrl)
    val rawUrl = when (urlEl) {
        is JsonPrimitive -> firstPlayableUrl(urlEl.content.trim())
        is JsonArray -> qualities
            .lastOrNull { isDirectPlayableUrl(it.url) || playUrl.isNotBlank() }
            ?.url
            .orEmpty()
        else -> ""
    }
    val webView = rawUrl.startsWith("webview://", ignoreCase = true)
    val url = when {
        webView -> rawUrl.substring(10)
        rawUrl.startsWith("video://", ignoreCase = true) -> rawUrl.substring(8)
        else -> rawUrl
    }
    // parse=1 但有 playUrl 代理时 url 允许是网页地址（交给嗅探/json 解析）。
    // FongMi `Result.needParse()` 是 `parse == 1 || jx == 1`：只认 parse 会让返回 jx=1 的站点
    // 被当成直链，播放器直接拿到网页地址报容器错误。
    val needsParse = parseFlag(root["parse"]) || parseFlag(root["jx"]) || webView
    if (url.isBlank()) return null
    if (!needsParse && playUrl.isBlank() && !isDirectPlayableUrl(url)) return null
    return SpiderPlayerContent(
        url = url,
        needsParse = needsParse,
        headers = headers,
        playUrl = playUrl,
        format = format,
        msg = msg,
        qualities = qualities,
    )
}

/** `parse`/`jx` 既可能是布尔也可能是 0/1 数字（各 jar 写法不一）。 */
private fun parseFlag(element: kotlinx.serialization.json.JsonElement?): Boolean {
    val primitive = element as? JsonPrimitive ?: return false
    if (primitive.isString) return primitive.content.trim() == "1"
    return primitive.booleanOrNull ?: (primitive.intOrNull != 0)
}

/**
 * playerContent 结果 → 详情缓存条目（包装 URL）：
 * - parse=0 且无 playUrl：直链（有 header 则 tvbox-play 包装）；
 * - playUrl 以 `json:` 开头：请求 JSON 解析接口换直链（失败返回 null，保留占位符）；
 * - 其余 parse=1 / 带 playUrl：包装为嗅探目标（WebView 嗅探在播放时按需触发）。
 */
internal suspend fun cacheEntryFor(
    content: SpiderPlayerContent,
    flag: String = "",
    clickScript: String = "",
    timeoutSec: Int = 0,
): String? {
    val format = normalizePlaybackFormat(content.format)
    if (content.playUrl.startsWith("json:", ignoreCase = true)) {
        val apiUrl = content.playUrl.substring(5).trim() + content.url
        val resolved = runCatching { fetchJsonParseUrl(apiUrl, content.headers, timeoutSec) }
            .onFailure { TLog.w("SpiderApi") { "json 解析接口失败: ${it.message}" } }
            .getOrNull()
        // 解析接口可能额外返回 header（如防盗链 Referer），与 playerContent 的 header 合并。
        val merged = resolved?.headers ?: content.headers
        return resolved?.url
            ?.takeIf { it.isNotBlank() && isDirectPlayableUrl(it) }
            ?.let { PlaybackPlayUrl.encode(it, merged, needsSniff = false, mime = format) }
    }
    // parse=1 并不总是「网页需要嗅探」：酷狗 MP3 / 部分站点会返回 `{"url":"https://.../x.mp3","parse":1}`，
    // 或像哔哩哔哩带 `format: application/dash+xml`。URL 本身是媒体直链（有扩展名或显式 format）时
    // 直接交给播放器，否则 WebView 嗅探必然拿不到直链（原实现会把 mp3 也送进嗅探，失败后占位符泄漏）。
    val mediaDirect = looksLikeDirectMediaUrl(content.url) || format.isNotBlank()
    val needsWebSniff = content.playUrl.isNotBlank() || (content.needsParse && !mediaDirect)
    if (!needsWebSniff) {
        return PlaybackPlayUrl.encode(
            url = content.url,
            headers = content.headers,
            needsSniff = false,
            mime = format,
            qualities = content.qualities,
        )
    }
    // 全局 parses 接口在播放前解析（json: 已在上面同步解析掉）；这里保留 playUrl 前缀作为嗅探页，
    // 并把 flag / parse 指令随包装带到播放器，由 resolveViaParses 按 ext.flag 选路。
    val sniffTarget = if (content.playUrl.isNotBlank()) content.playUrl + content.url else content.url
    return PlaybackPlayUrl.encode(
        url = sniffTarget,
        headers = content.headers,
        needsSniff = true,
        flag = flag,
        parseDirective = content.playUrl,
        clickScript = clickScript,
        timeoutSec = timeoutSec,
        mime = format,
    )
}

/** JSON 解析代理（FongMi ParseJob.jsonParse 口径）：GET apiUrl，返回 JSON 里的 `url`（或 `data.url`）+ 可选 header。 */
private data class JsonParseResult(val url: String, val headers: Map<String, String>)

private fun fetchJsonParseUrl(apiUrl: String, headers: Map<String, String>, timeoutSec: Int = 0): JsonParseResult {
    val base = com.tvbox.app.data.network.HttpClients.content
    val client = if (timeoutSec > 0) {
        base.newBuilder()
            .callTimeout(timeoutSec.toLong(), java.util.concurrent.TimeUnit.SECONDS)
            .connectTimeout(timeoutSec.coerceAtMost(15).toLong(), java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(timeoutSec.toLong(), java.util.concurrent.TimeUnit.SECONDS)
            .build()
    } else {
        base
    }
    val builder = okhttp3.Request.Builder().url(apiUrl).get()
    headers.forEach { (key, value) -> builder.header(key, value) }
    return client.newCall(builder.build()).execute().use { response ->
        if (!response.isSuccessful) throw java.io.IOException("HTTP ${response.code}")
        val body = response.body?.string().orEmpty()
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw java.io.IOException("???? JSON")
        val data = root["data"] as? kotlinx.serialization.json.JsonObject
        val url = (root["url"] as? JsonPrimitive)?.content?.trim()
            ?: (data?.get("url") as? JsonPrimitive)?.content?.trim().orEmpty()
        if (url.isBlank()) throw java.io.IOException("???? url ??")
        JsonParseResult(url = url, headers = parseHeaderField(root["header"]))
    }
}

internal object SpiderPlaybackResolver {

    /** 单次详情解析的总时间预算：超时保留未解析占位符，已完成条目照常生效（结果有缓存，重开详情补齐）。 */
    private const val RESOLVE_BUDGET_MS = 10_000L

    /** 对同一 Spider 实例的并发 playerContent 上限：jar 实现多为无状态，适度并发即可，避免个别 jar 内部状态互踩。 */
    private const val MAX_CONCURRENCY = 3

    /** 缓存上限：键为 `flag|id`，值是直链。超过即整表清空（详情重开会重新解析，无害）。 */
    private const val MAX_CACHE_ENTRIES = 2048

    /**
     * 把详情 vod_play_url 里的占位符批量解析成直链。
     *
     * @param cache SpiderApi 实例级缓存（键 `flag|id` → 直链），跨详情调用复用。
     * @return 重建后的 vod_play_url；无需解析或没有任何改写时返回 null（调用方保持原值）。
     */
    internal suspend fun resolveDetailPlayUrls(
        spider: com.github.catvod.crawler.Spider,
        vodPlayFrom: String,
        vodPlayUrl: String,
        cache: ConcurrentHashMap<String, String>,
        clickScript: String = "",
        timeoutSec: Int = 0,
        /** 站点级 header（sites[].header）：作为 playerContent 头的底，显式头覆盖。 */
        siteHeaders: Map<String, String> = emptyMap(),
        /** 站点 key：用于按站点所属订阅取 vipFlags。 */
        siteKey: String = "",
    ): String? = withContext(Dispatchers.IO) {
        val flags = vodPlayFrom.split("$$$")
        val groups = vodPlayUrl.split("$$$")
        if (groups.isEmpty()) return@withContext null

        data class Placeholder(val flag: String, val id: String)

        val placeholders = mutableListOf<Placeholder>()
        groups.forEachIndexed { groupIndex, group ->
            val flag = flags.getOrNull(groupIndex).takeUnless { it.isNullOrBlank() } ?: "spider"
            group.split('#').forEach { segment ->
                val delimiter = segment.indexOf('$')
                val id = if (delimiter >= 0) segment.substring(delimiter + 1) else segment
                if (id.isNotBlank() && !isDirectPlayableUrl(id)) placeholders += Placeholder(flag, id.trim())
            }
        }
        if (placeholders.isEmpty()) return@withContext null

        // 只解析缓存没有的条目；预算内尽力而为，超时即停，不阻塞详情打开太久。
        val semaphore = Semaphore(MAX_CONCURRENCY)
        withTimeoutOrNull(RESOLVE_BUDGET_MS) {
            coroutineScope {
                placeholders.distinctBy { "${it.flag}|${it.id}" }
                    .filter { !cache.containsKey("${it.flag}|${it.id}") }
                    .map { ph ->
                        async {
                            semaphore.withPermit {
                                if (cache.size >= MAX_CACHE_ENTRIES) cache.clear()
                                val raw = runCatching { spider.playerContent(ph.flag, ph.id, SpiderRuntime.vipFlagsFor(siteKey)) }
                                    .onFailure {
                                        val err = it::class.java.name + (it.message?.let { m -> ": $m" } ?: "")
                                        TLog.w("SpiderApi") { "playerContent ${ph.flag}/${ph.id} 抛异常[${err}]" }
                                    }
                                    .getOrNull()
                                // 诊断：直接记录 playerContent 原始返回，便于定位空 url / 非直链 / 被风控响应。
                                val trimmedRaw = raw?.trim().orEmpty()
                                if (trimmedRaw.isNotEmpty()) {
                                    TLog.w("SpiderApi") { "playerContent ${ph.flag}/${ph.id} 返回: ${trimmedRaw.take(300)}" }
                                }
                                val content = parsePlayerContentJson(trimmedRaw)
                                if (content == null) {
                                    val reason = when {
                                        trimmedRaw.isEmpty() -> "返回空"
                                        isDirectPlayableUrl(trimmedRaw) -> "直链判定异常"
                                        else -> "JSON 无有效 url/playUrl 或非直链"
                                    }
                                    TLog.w("SpiderApi") { "playerContent ${ph.flag}/${ph.id} 解析失败: $reason (raw=${trimmedRaw.take(300)})" }
                                    return@withPermit
                                }
                                // 站点头做底、playerContent 显式头覆盖；缺 header 的爬虫源不再裸奔。
                                val mergedContent = if (siteHeaders.isEmpty()) {
                                    content
                                } else {
                                    content.copy(headers = siteHeaders + content.headers)
                                }
                                val entry = runCatching { cacheEntryFor(mergedContent, ph.flag, clickScript, timeoutSec) }
                                    .onFailure { TLog.w("SpiderApi") { "播放条目构建失败 ${ph.flag}/${ph.id}: ${it.message}" } }
                                    .getOrNull()
                                if (!entry.isNullOrBlank()) {
                                    cache["${ph.flag}|${ph.id}"] = entry
                                }
                            }
                        }
                    }
                    .awaitAll()
            }
        }

        rebuildPlayUrl(vodPlayFrom, vodPlayUrl, cache)
    }

    /**
     * 用缓存重建播放串（纯函数，便于 JVM 单测）。
     * 与 PlaybackParser 的切段口径一致：组间 `$$$`、集间 `#`、集内首个 `$` 分隔标题与地址。
     */
    internal fun rebuildPlayUrl(
        vodPlayFrom: String,
        vodPlayUrl: String,
        cache: Map<String, String>,
    ): String? {
        val flags = vodPlayFrom.split("$$$")
        val groups = vodPlayUrl.split("$$$")
        var changed = false
        val rebuilt = groups.mapIndexed { groupIndex, group ->
            val flag = flags.getOrNull(groupIndex).takeUnless { it.isNullOrBlank() } ?: "spider"
            group.split('#').joinToString("#") { segment ->
                val delimiter = segment.indexOf('$')
                val id = if (delimiter >= 0) segment.substring(delimiter + 1).trim() else segment.trim()
                val resolved = if (id.isBlank() || isDirectPlayableUrl(id)) null else cache["$flag|$id"]
                if (resolved == null) {
                    segment
                } else {
                    changed = true
                    if (delimiter >= 0) segment.substring(0, delimiter + 1) + resolved else resolved
                }
            }
        }
        return if (changed) rebuilt.joinToString("$$$") else null
    }
}
