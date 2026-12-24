package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.MovieRepository
import com.tvbox.app.spider.PlaybackPlayUrl
import com.tvbox.app.spider.SpiderSourceCodec
import kotlinx.coroutines.flow.firstOrNull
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

        // 只取主源的首个 update：getDetail 会把详情再扇出到其余几十个源做跨源合并，
        // 那是「多源找片」的能力，不是被巡检站点自身的表现。用全量 getDetail 判超时
        // 会把「本站点详情正常、别的源慢」误记成该站点失败。
        val update = withTimeoutOrNull(budgetMs) {
            repository.getDetailProgressively(line.id, movie.id).firstOrNull()
        } ?: return Outcome(line.name, crawler, target.name, "详情", false, "详情超时（${movie.name}）")
        if (update.error != null) {
            return Outcome(line.name, crawler, target.name, "详情", false, "${update.error}（${movie.name}）")
        }
        val play = update.movie.playSources.firstOrNull { it.episodes.isNotEmpty() }
            ?: return Outcome(line.name, crawler, target.name, "详情", false, "详情无播放线路（${movie.name}）")
        val episode = play.episodes.first()
        mediaTarget(episode.url)?.let {
            return Outcome(line.name, crawler, target.name, "取流", true, "直链 ${it.take(140)}")
        }
        // jar 站点 playerContent(flag, id) 的 flag 是详情里的 vod_play_from、id 是 vod_play_url 里的
        // 原始 id：两者都可能被 `tvbox-play://` 包装携带（见 PlayerScreen.resolveVodTarget）。
        // 直接拿 lineId 当 flag 会传成站点 id，jar 里找不到线路 → 恒返回空，被误判成「站点不可播」。
        val wrapped = PlaybackPlayUrl.decode(episode.url)
        val flag = wrapped?.flag?.takeIf { it.isNotBlank() }
            ?: play.sourceName.takeIf { it.isNotBlank() }
            ?: play.name
        val playId = wrapped?.url ?: episode.url
        if (playId.startsWith("magnet:", ignoreCase = true)) {
            return Outcome(
                line.name,
                crawler,
                target.name,
                "取流",
                false,
                "磁力链，需 BT/网盘客户端解析（${playId.take(80)}）",
            )
        }
        val resolved = withTimeoutOrNull(budgetMs) {
            repository.resolvePlayback(line.id, flag, playId)
        }
        if (resolved.isNullOrBlank()) {
            return Outcome(
                line.name,
                crawler,
                target.name,
                "取流",
                false,
                "playerContent 未返回地址（flag=$flag, id=${playId.take(100)}）",
            )
        }
        val media = mediaTarget(resolved)
        return if (media != null) {
            Outcome(line.name, crawler, target.name, "取流", true, "解析出 ${media.take(140)}")
        } else {
            // 拿到的是网页/占位地址：真实播放要靠解析接口嗅探，审计里不判定为「能播」。
            Outcome(
                line.name,
                crawler,
                target.name,
                "取流",
                false,
                "playerContent 返回非媒体地址，需解析接口嗅探（${resolved.take(100)}）",
            )
        }
    }

    /**
     * 媒体地址判定：只看真实媒体扩展名。
     *
     * `isDirectPlayableUrl` 只看 scheme，会把 `https://x/vod/play/id/1/sid/1/nid/1.html`
     * 这类网页也当成直链，导致「网页地址」被记成可用站点。
     */
    private val MEDIA_URL_REGEX = Regex(
        "\\.(?:m3u8|mpd|mp4|mkv|flv|mov|webm|m4v|ts|mp3|m4a|aac|flac|wav|ogg|rmvb|avi)(?:$|[?#&])",
        RegexOption.IGNORE_CASE,
    )

    /** 取出可播地址：先解 `tvbox-play://` 包装（Bili 本地代理等），再按媒体扩展名判定。 */
    private fun mediaTarget(raw: String): String? {
        val url = PlaybackPlayUrl.decode(raw)?.url ?: raw
        return url.takeIf { MEDIA_URL_REGEX.containsMatchIn(it.trim()) }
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
