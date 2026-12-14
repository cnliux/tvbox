package com.tvbox.app.spider

import com.github.catvod.crawler.Spider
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

private val DIRECT_URL_REGEX = Regex("^(https?|rtmps?|rtsps?|udp|concat|magnet)://", RegexOption.IGNORE_CASE)

/** playerContent 返回 JSON 里我们关心的字段。 */
internal data class SpiderPlayerContent(
    val url: String,
    val needsParse: Boolean,
)

/**
 * 解析 playerContent 的返回。
 *
 * 生态里的返回形态不止一种：
 * - 直接返回裸 URL 字符串（不走 JSON）；
 * - `{"url":"https://...","parse":0}`（parse=1 表示需要网页嗅探，宿主没有嗅探器，视为失败）；
 * - `"url"` 是数组（如 `["名称","https://..."]` 或多清晰度嵌套），取最后一个像直链的元素。
 *
 * 无法得到直链时返回 null，调用方保留原占位符（不比不解析差）。
 */
internal fun parsePlayerContentJson(raw: String?): SpiderPlayerContent? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    // 形态 1：裸 URL。
    if (isDirectPlayableUrl(trimmed)) return SpiderPlayerContent(url = trimmed, needsParse = false)
    val root = runCatching { Json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
    val url = when (val urlEl = root["url"]) {
        is JsonPrimitive -> urlEl.content.trim()
        is JsonArray -> urlEl
            .mapNotNull { el -> (el as? JsonPrimitive)?.content?.trim() }
            .lastOrNull { isDirectPlayableUrl(it) }
            .orEmpty()
        else -> ""
    }
    if (url.isBlank() || !isDirectPlayableUrl(url)) return null
    val needsParse = when (val parseEl = root["parse"]) {
        null -> false
        is JsonPrimitive -> parseEl.booleanOrNull ?: (parseEl.intOrNull != 0)
        else -> false
    }
    return SpiderPlayerContent(url = url, needsParse = needsParse)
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
                                val raw = runCatching { spider.playerContent(ph.flag, ph.id, emptyList()) }
                                    .onFailure {
                                        TLog.w("SpiderApi") { "playerContent ${ph.flag}/${ph.id} 失败: ${it.message}" }
                                    }
                                    .getOrNull()
                                val content = parsePlayerContentJson(raw)
                                    ?: return@withPermit
                                // parse=1 需要网页嗅探，宿主暂无嗅探器：不缓存，保留占位符。
                                if (content.needsParse || !isDirectPlayableUrl(content.url)) return@withPermit
                                cache["${ph.flag}|${ph.id}"] = content.url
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
