package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.MovieRepository
import com.tvbox.app.spider.SpiderSourceCodec
import com.tvbox.app.spider.isDirectPlayableUrl
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 分类巡检：走「分类（优先电影）→ 条目 → 详情 → 首集取流」这条真实观看链路。
 *
 * 与 `runPlayabilityAudit` 的区别：后者从首页取第一条（首页常是豆瓣热播/推荐位，不代表站点自身的
 * 采集能力），本巡检强制走分类列表，能反映「点进电影分类还能不能播」。
 *
 * 只依赖 [MovieRepository] 契约与 spider 伪 URL 解码，不含站点特例。
 */
internal object CategoryAuditRunner {

    /** 非点播采集类站点（网盘/听书/音乐/体育/直播/弹幕/壁纸/推送）不参与采集巡检。 */
    private val SKIP_NAME_KEYWORDS = listOf(
        "盘", "听书", "音乐", "体育", "弹幕", "壁纸", "推送", "直播", "电台", "网盘",
    )

    data class Outcome(
        val siteName: String,
        val crawler: String,
        val category: String,
        val stage: String,
        val ok: Boolean,
        val detail: String,
    )

    /** 爬虫类型标签：jar/csp_Xxx、js/xxx.js、py/xxx.py、http(MacCMS)。 */
    fun crawlerLabel(line: ApiLine): String {
        val raw = line.baseUrls.firstOrNull().orEmpty()
        val source = runCatching { SpiderSourceCodec.decode(raw) }.getOrNull()
            ?: return if (raw.startsWith("http")) "http(MacCMS)" else "未知"
        val api = source.api
        return when {
            api.startsWith("csp_", ignoreCase = true) -> "jar/$api"
            api.endsWith(".js", ignoreCase = true) -> "js/${api.substringAfterLast('/')}"
            api.endsWith(".py", ignoreCase = true) -> "py/${api.substringAfterLast('/')}"
            api.startsWith("http", ignoreCase = true) -> "http(MacCMS)"
            else -> "未知($api)"
        }
    }

    /** 网盘/音乐/直播等站点不参与「采集站」巡检。 */
    fun shouldSkip(line: ApiLine): Boolean {
        if (SKIP_NAME_KEYWORDS.any { line.name.contains(it, ignoreCase = true) }) return true
        val ext = line.baseUrls.firstOrNull()
            ?.let { runCatching { SpiderSourceCodec.decode(it) }.getOrNull() }
            ?.ext.orEmpty()
        return ext.contains("Cloud-drive", ignoreCase = true)
    }

    suspend fun audit(repository: MovieRepository, line: ApiLine, budgetMs: Long): Outcome {
        val crawler = crawlerLabel(line)
        val categories = withTimeoutOrNull(budgetMs) { repository.getCategories(line.id) }
            ?: return Outcome(line.name, crawler, "-", "分类", false, "分类接口超时")
        if (categories.isEmpty()) return Outcome(line.name, crawler, "-", "分类", false, "分类为空")
        // 优先「电影」，没有就用第一个分类：避免只在推荐位可用、分类页全空的站点被判为可用。
        val target = categories.firstOrNull { it.name.contains("电影") } ?: categories.first()

        val page = withTimeoutOrNull(budgetMs) {
            repository.getMovies(apiLineId = line.id, page = 1, typeId = target.id)
        } ?: return Outcome(line.name, crawler, target.name, "列表", false, "分类列表超时")
        val movie = page.movies.firstOrNull()
            ?: return Outcome(line.name, crawler, target.name, "列表", false, "分类下无条目")

        val detail = withTimeoutOrNull(budgetMs) { repository.getDetail(line.id, movie.id) }
            ?: return Outcome(line.name, crawler, target.name, "详情", false, "详情超时（${movie.name}）")
        val play = detail?.playSources?.firstOrNull { it.episodes.isNotEmpty() }
            ?: return Outcome(line.name, crawler, target.name, "详情", false, "详情无播放线路（${movie.name}）")
        val episode = play.episodes.first()
        if (isDirectPlayableUrl(episode.url)) {
            return Outcome(line.name, crawler, target.name, "取流", true, "直链 ${episode.url.take(140)}")
        }
        val flag = play.lineId.ifBlank { play.name }
        val resolved = withTimeoutOrNull(budgetMs) {
            repository.resolvePlayback(line.id, flag, episode.url)
        }
        return when {
            resolved.isNullOrBlank() -> Outcome(
                line.name,
                crawler,
                target.name,
                "取流",
                false,
                "playerContent 未返回地址（flag=$flag, id=${episode.url.take(100)}）",
            )
            else -> Outcome(line.name, crawler, target.name, "取流", true, "解析出 ${resolved.take(140)}")
        }
    }

    /** 生成 Markdown 报告：失败站点逐条列出爬虫类型与失败环节。 */
    fun toMarkdown(outcomes: List<Outcome>, totalSites: Int, generatedAt: String): String {
        val failed = outcomes.filterNot { it.ok }
        val okCount = outcomes.count { it.ok }
        return buildString {
            appendLine("# 分类巡检报告（电影分类 → 详情 → 取流）")
            appendLine()
            appendLine("- 生成时间：$generatedAt")
            appendLine("- 参与巡检：${outcomes.size} 站（全部视频源 $totalSites 个，已跳过网盘/音乐/直播等非采集站）")
            appendLine("- 结果：可用 $okCount，失败 ${failed.size}")
            appendLine()
            appendLine("## 失败站点")
            appendLine()
            if (failed.isEmpty()) {
                appendLine("无。")
            } else {
                appendLine("| 站点 | 爬虫 | 分类 | 失败环节 | 详情 |")
                appendLine("| --- | --- | --- | --- | --- |")
                failed.forEach { item ->
                    appendLine(
                        "| ${cell(item.siteName)} | ${cell(item.crawler)} | ${cell(item.category)} | " +
                            "${cell(item.stage)} | ${cell(item.detail)} |",
                    )
                }
            }
            appendLine()
            appendLine("## 可用站点")
            appendLine()
            if (okCount == 0) {
                appendLine("无。")
            } else {
                appendLine("| 站点 | 爬虫 | 分类 | 结果 |")
                appendLine("| --- | --- | --- | --- |")
                outcomes.filter { it.ok }.forEach { item ->
                    appendLine("| ${cell(item.siteName)} | ${cell(item.crawler)} | ${cell(item.category)} | ${cell(item.detail)} |")
                }
            }
        }
    }

    private fun cell(value: String): String = value
        .replace("|", "\\|")
        .replace("\n", " ")
        .ifBlank { "-" }
}
