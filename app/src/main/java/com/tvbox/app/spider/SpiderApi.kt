package com.tvbox.app.spider

import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderNull
import com.tvbox.app.data.MacCmsApi
import com.tvbox.app.data.MacCmsResponse
import com.tvbox.app.util.TLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.util.LinkedHashMap

/**
 * 把 catvod spider 的 home/category/search/detail 结果（同为 MacCMS 风格 JSON）适配成
 * [MacCmsApi]，从而无缝接入现有 MovieRepository 的首页/分类/搜索/详情链路。
 *
 * action 映射（与 MovieRepository 的调用口径一致）：
 * - list（无 ids）：homeContent(true) + homeVideoContent 合并
 * - list/videolist + typeId：categoryContent(tid, pg, filter=true, extend)
 * - list/videolist + keyword：searchContent(keyword, quick, pg)
 * - videolist + ids：detailContent(listOf(ids))
 *
 * 所有 spider 调用都在 IO 线程执行（jar 里的网络/解析是阻塞的）。
 */
internal class SpiderApi(
    private val source: SpiderSource,
    private val loader: JarLoader,
    private val json: Json,
) : MacCmsApi {

    /**
     * playerContent 解析缓存（键 `flag|id` → 直链）。实例随伪 URL 在 MacCmsNetwork.api()
     * 的 computeIfAbsent 里持久存在，所以跨详情调用复用；容量上限由 Resolver 兜底。
     */
    private val playUrlCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun spider(): Spider? {
        val spider = loader.getSpider(
            source.siteKey.ifBlank { source.api },
            source.api,
            source.ext,
            source.jar,
        )
        return if (spider is SpiderNull) null else spider
    }

    private fun parse(raw: String?): MacCmsResponse {
        if (raw.isNullOrBlank()) return MacCmsResponse()
        return runCatching { json.decodeFromString<MacCmsResponse>(raw) }
            .onFailure { TLog.w("SpiderApi") { "解析 spider 响应失败: ${it.message}" } }
            .getOrDefault(MacCmsResponse())
    }

    private fun extMap(): LinkedHashMap<String, String> = LinkedHashMap()

    override suspend fun getVod(
        action: String,
        page: Int?,
        typeId: Int?,
        keyword: String?,
        hours: Int?,
        ids: String?,
    ): MacCmsResponse = withContext(Dispatchers.IO) {
        val spider = spider() ?: return@withContext MacCmsResponse()
        val pg = (page ?: 1).coerceAtLeast(1).toString()
        runCatching {
            when {
                !ids.isNullOrBlank() -> {
                    // 详情：ids 可能是逗号分隔多 id。
                    val idList = ids.split(',').filter { it.isNotBlank() }
                    val detail = parse(spider.detailContent(idList))
                    // 不确定站点（vod_play_url 是占位符 id）：在返回前批量换成 playerContent 直链。
                    // 确定站点（已是直链）零开销跳过；预算/并发由 Resolver 内部控制。
                    resolveDetailPlay(spider, detail)
                }
                !keyword.isNullOrBlank() -> {
                    val quick = source.quickSearch
                    val raw = if (pg == "1") {
                        spider.searchContent(keyword, quick)
                    } else {
                        spider.searchContent(keyword, quick, pg)
                    }
                    parse(raw)
                }
                typeId != null && typeId > 0 -> {
                    parse(spider.categoryContent(typeId.toString(), pg, true, extMap()))
                }
                else -> {
                    // 首页：homeContent 提供分类 + 影片，homeVideoContent 追加首屏影片。
                    val home = parse(spider.homeContent(true))
                    val videos = parse(spider.homeVideoContent())
                    if (videos.list.isNotEmpty() && home.list.isEmpty()) {
                        home.copy(list = videos.list)
                    } else {
                        home
                    }
                }
            }
        }.onFailure { e ->
            TLog.w("SpiderApi") { "spider ${source.api} 调用失败: ${e.message}" }
        }.getOrDefault(MacCmsResponse())
    }

    /**
     * 详情结果里的占位符集数批量解析成直链（不确定站点）；解析失败的集保留占位符，
     * 行为与不解析时一致，不会比现状更差。单部剧 vod_play_url 解析失败不影响其它条目。
     */
    private suspend fun resolveDetailPlay(spider: Spider, detail: MacCmsResponse): MacCmsResponse {
        if (detail.list.isEmpty()) return detail
        val updated = detail.list.map { vod ->
            if (vod.vodPlayUrl.isBlank() || vod.vodPlayFrom.isBlank()) {
                vod
            } else {
                val rebuilt = runCatching {
                    SpiderPlaybackResolver.resolveDetailPlayUrls(spider, vod.vodPlayFrom, vod.vodPlayUrl, playUrlCache)
                }.onFailure { TLog.w("SpiderApi") { "播放解析失败: ${it.message}" } }.getOrNull()
                if (rebuilt.isNullOrBlank() || rebuilt == vod.vodPlayUrl) vod else vod.copy(vodPlayUrl = rebuilt)
            }
        }
        return detail.copy(list = updated)
    }
}
