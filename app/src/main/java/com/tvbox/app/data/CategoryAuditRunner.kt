package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.MovieRepository
import com.tvbox.app.spider.PlaybackPlayUrl
import com.tvbox.app.spider.SpiderSourceCodec
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 分类巡检：走「分类（优先电影）→ 条目 → 详情 → 首集取流」这条真实观看链路。
 *
 * 与 `runPlayabilityAudit` 的区别：后者从首页取第一条（首页常是豆瓣热播/推荐位，不代表站点自身的
 * 采集能力），本巡检强制走分类列表，能反映「点进电影分类还能不能播」。
 *
 * 只依赖 [MovieRepository] 契约与 spider 伪 URL 解码，不含站点特例。
 */
internal object CategoryAuditRunner {

    /** 非点播采集类站点（网盘/听书/音乐/体育/直播/弹幕/壁纸/推送/看球/教育等）不参与采集巡检。 */
    private val SKIP_NAME_KEYWORDS = listOf(
        "盘", "听书", "音乐", "体育", "弹幕", "壁纸", "推送", "直播", "电台", "网盘",
        "看球", "回放", "小说", "教育", "课堂", "急救", "儿童", "启蒙", "MV", "广告", "搜搜",
    )

    data class Outcome(
        val siteName: String,
        val crawler: String,
        val category: String,
        val stage: String,
        val ok: Boolean,
        val detail: String,
        /** FongMi `ParseJob.startWeb` 路径：需要 WebView/解析接口嗅探才能出媒体地址。 */
        val needsSniff: Boolean = false,
        /** 只给 magnet/BT：需要客户端模块（FongMi 走迅雷模块），不是站点失效。 */
        val needsClient: Boolean = false,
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
    fun shouldSkip(line: ApiLine): Boolean =
        SKIP_NAME_KEYWORDS.any { line.name.contains(it, ignoreCase = true) }

    /** 登录/配置/公告类伪分类：不是内容分类，选中必然详情失败（如 BiliGuard 的「登陆配置」）。 */
    private val PSEUDO_CATEGORY_KEYWORDS = listOf("登陆", "登录", "配置", "公告", "说明")

    /** 单站最多尝试的内容分类数：覆盖常见「电影空、短剧/动漫有片」站点，又不至于无限翻页。 */
    private const val MAX_AUDIT_CATEGORIES = 8

    internal fun isPseudoCategory(name: String): Boolean =
        PSEUDO_CATEGORY_KEYWORDS.any { name.contains(it, ignoreCase = true) }

    /**
     * 巡检分类排序：过滤伪分类 → 精确「电影」优先（避免「豆瓣电影Top250」等含「电影」的旧片榜
     * 抢先，首条常无可用播放源）→ 其它含「电影」分类 → 其余内容分类。
     */
    internal fun orderedAuditCategories(
        categories: List<com.tvbox.app.domain.Category>,
    ): List<com.tvbox.app.domain.Category> {
        val content = categories.filterNot { isPseudoCategory(it.name) }
        val exactMovie = content.filter { it.name.trim() == "电影" }
        val movieLike = content.filter { it.name.trim() != "电影" && it.name.contains("电影") }
        val rest = content.filterNot { it.name.contains("电影") }
        return (exactMovie + movieLike + rest).take(MAX_AUDIT_CATEGORIES)
    }

    /** 站点 key：诊断信息按站点隔离，避免并发巡检时串到别的站点。 */
    private fun siteKeyOf(line: ApiLine): String {
        val raw = line.baseUrls.firstOrNull().orEmpty()
        return runCatching { SpiderSourceCodec.decode(raw) }.getOrNull()?.siteKey.orEmpty()
    }

    suspend fun audit(repository: MovieRepository, line: ApiLine, budgetMs: Long): Outcome {
        val crawler = crawlerLabel(line)
        val siteKey = siteKeyOf(line)
        com.tvbox.app.spider.SpiderRuntime.resetLastSpiderDiagnostics(siteKey)
        val categories = withTimeoutOrNull(budgetMs) { repository.getCategories(line.id) }
            ?: return Outcome(line.name, crawler, "-", "分类", false, "分类接口超时")
        if (categories.isEmpty()) {
            // getVod 把异常吞成空响应：把 jar 的原始报错带出来，才能区分「jar 报错」与「站点没分类」。
            val err = com.tvbox.app.spider.SpiderRuntime.lastSpiderError(siteKey)
            return Outcome(
                line.name, crawler, "-", "分类", false,
                if (err.isBlank()) "分类为空（jar 未报错）" else "分类为空（$err）",
            )
        }
        // 优先精确「电影」，再依次试其它内容分类：短剧/动漫站常把内容放在自己的分类里，
        // 只试「电影」会把「该分类空、其它分类有片」误判成站点不可用。
        val ordered = orderedAuditCategories(categories)
        if (ordered.isEmpty()) {
            return Outcome(
                line.name, crawler, categories.first().name, "分类", false,
                "无可用内容分类（仅含登录/配置类伪分类：${categories.joinToString("、") { it.name }.take(80)}）",
            )
        }
        var page: com.tvbox.app.domain.PagedMovies? = null
        var target = ordered.first()
        for (candidate in ordered) {
            val p = withTimeoutOrNull(budgetMs) {
                repository.getMovies(apiLineId = line.id, page = 1, typeId = candidate.id)
            }
            if (p != null && p.movies.isNotEmpty()) {
                page = p
                target = candidate
                break
            }
            target = candidate
        }
        val firstMovie = page?.movies?.firstOrNull()
            ?: return Outcome(
                line.name, crawler, target.name, "列表", false,
                "分类下无条目（试过 ${ordered.size} 个分类：${ordered.joinToString("、") { it.name }}）",
            )

        // 只取主源的首个 update：getDetail 会把详情再扇出到其余几十个源做跨源合并，
        // 那是「多源找片」的能力，不是被巡检站点自身的表现。用全量 getDetail 判超时
        // 会把「本站点详情正常、别的源慢」误记成该站点失败。
        // 分类首条未必是「详情可用」的那条（短剧站首条常是推荐占位），失败就换下一条再试，
        // 最多 3 条——否则单条坏数据会让整站被判成「主线路获取失败」。
        var movie = firstMovie
        var playSource: com.tvbox.app.domain.PlaySource? = null
        var detailMovie: com.tvbox.app.domain.Movie? = null
        var detailFailure: String? = null
        for (candidate in page.movies.take(3)) {
            val update = withTimeoutOrNull(budgetMs) {
                repository.getDetailProgressively(line.id, candidate.id).firstOrNull()
            }
            if (update == null) {
                detailFailure = "详情超时（${candidate.name}）"
                continue
            }
            if (update.error != null) {
                detailFailure = "${update.error}（${candidate.name}）"
                continue
            }
            val source = update.movie.playSources.firstOrNull { it.episodes.isNotEmpty() }
            if (source == null) {
                detailFailure = "详情无播放线路（${candidate.name}）"
                continue
            }
            movie = candidate
            playSource = source
            detailMovie = update.movie
            break
        }
        val play = playSource ?: run {
            // 带上 jar 详情原始响应（SpiderApi 旁路记录），否则只能看到「主线路获取失败」这一句。
            val raw = com.tvbox.app.spider.SpiderRuntime.lastSpiderError(siteKey)
            val summary = com.tvbox.app.spider.SpiderRuntime.lastDetailSummary(siteKey)
            val detail = buildString {
                append(detailFailure ?: "详情为空（${movie.name}）")
                if (summary.isNotBlank()) append(" | 详情条目: ").append(summary)
                if (raw.isNotBlank()) append(" | ").append(raw)
            }
            return Outcome(line.name, crawler, target.name, "详情", false, detail)
        }
        // 详情可能有多条线路（VIP / 4K / 专线…）。FongMi 是用户点哪条试哪条，
        // 巡检按「换线」口径最多试 3 条：首条是会员专线时不至于把整站判死。
        val candidates = detailMovie?.playSources.orEmpty()
            .filter { it.episodes.isNotEmpty() }
            .ifEmpty { listOf(play) }
            .take(3)
        var lastFailure: Outcome? = null
        for (candidate in candidates) {
            val outcome = tryLine(repository, line, crawler, target.name, candidate, budgetMs)
            if (outcome.ok) return outcome
            lastFailure = outcome
        }
        return lastFailure ?: Outcome(line.name, crawler, target.name, "详情", false, "详情无播放线路")
    }

    /** 单条线路的取流尝试：成功 / 需嗅探 / 需客户端返回 ok=true，失败返回 ok=false 供调用方换线。 */
    private suspend fun tryLine(
        repository: MovieRepository,
        line: ApiLine,
        crawler: String,
        category: String,
        play: com.tvbox.app.domain.PlaySource,
        budgetMs: Long,
    ): Outcome {
        val episode = play.episodes.first()
        // 115/ed2k 离线摘要（`hash+hash+片名.mp4`）看着像媒体文件名，实际要网盘客户端转存；
        // FongMi 里同样交给 Thunder/网盘模块，不算直链。
        offlineSummary(episode.url)?.let {
            return Outcome(
                line.name, crawler, category, "取流", true,
                "网盘离线摘要（ed2k/115），需网盘客户端：${it.take(80)}", needsClient = true,
            )
        }
        mediaTargetOrProbed(episode.url)?.let {
            return Outcome(line.name, crawler, category, "取流", true, "直链 ${it.take(140)}")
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
                category,
                "取流",
                true,
                "磁力链：需 BT/网盘客户端（FongMi 走迅雷模块）${playId.take(70)}",
                needsClient = true,
            )
        }
        val resolved = withTimeoutOrNull(budgetMs) {
            repository.resolvePlayback(line.id, flag, playId)
        }
        if (resolved.isNullOrBlank()) {
            // FongMi 起播失败会把 Result.msg 展示给用户；这里同样取站点自述，
            // 避免把「需扫码登录」「链接失效」一律归成「未返回地址」。
            val probe = withTimeoutOrNull(PROBE_MS) { repository.probePlayback(line.id, flag, playId) }
            return Outcome(
                line.name,
                crawler,
                category,
                "取流",
                false,
                "playerContent 未返回地址${probeReason(probe)}（flag=$flag）",
            )
        }
        val inner = PlaybackPlayUrl.decode(resolved)
        offlineSummary(resolved)?.let {
            return Outcome(
                line.name, crawler, category, "取流", true,
                "网盘离线摘要（ed2k/115），需网盘客户端：${it.take(80)}", needsClient = true,
            )
        }
        val media = mediaTargetOrProbed(resolved)
        return when {
            // FongMi 口径：`parse=1`（或 jx=1）的网页地址不是失败，ParseJob 会启动 WebView 嗅探。
            inner?.needsSniff == true -> Outcome(
                line.name,
                crawler,
                category,
                "取流",
                true,
                "需嗅探解析（parse=1，FongMi 走 WebView）：${inner.url.take(110)}",
                needsSniff = true,
            )
            media != null -> Outcome(line.name, crawler, category, "取流", true, "解析出直链 ${media.take(140)}")
            // 既不是媒体、也没被标 parse：FongMi 会直接把这个地址交给播放器，实际必失败。
            else -> Outcome(
                line.name,
                crawler,
                category,
                "取流",
                false,
                "返回非媒体地址且未标记 parse（${resolved.take(110)}）",
            )
        }
    }

    /** 探针预算：只在已经确认取不到地址后跑一次，别让它把整站预算吃满。 */
    private const val PROBE_MS = 8_000L

    /** 把 playerContent 原始响应压成一句可读原因：优先取站点自述的 `msg`。 */
    private fun probeReason(raw: String?): String {
        if (raw.isNullOrBlank()) return "（探针无响应）"
        val msg = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(raw)
                .jsonObject["msg"]?.jsonPrimitive?.content
        }.getOrNull()
        return if (!msg.isNullOrBlank()) "（站点提示：$msg）" else "（原始响应：${raw.take(100)}）"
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
        val trimmed = com.tvbox.app.spider.stripPlayMarker(url.trim())
        // 本地代理（FongMi/catvod 的 `/proxy?do=...`）本身就是可播入口，扩展名在查询参数里。
        if (LOCAL_PROXY_REGEX.containsMatchIn(trimmed)) return trimmed
        return trimmed.takeIf { MEDIA_URL_REGEX.containsMatchIn(it) }
    }

    /**
     * 没有扩展名的 http(s) 地址：用 Content-Type 兜底判定。
     *
     * tiktok / ixigua 这类 CDN 直链不带 `.mp4/.m3u8`，只按扩展名会把它们记成「非媒体地址」；
     * 播放器（ExoPlayer/Media3）实际是按 Content-Type + 容器嗅探起播的，所以这里同样按响应头判。
     */
    private suspend fun mediaTargetOrProbed(raw: String): String? {
        mediaTarget(raw)?.let { return it }
        val trimmed = com.tvbox.app.spider.stripPlayMarker((PlaybackPlayUrl.decode(raw)?.url ?: raw).trim())
        if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) return null
        val contentType = withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val request = okhttp3.Request.Builder().url(trimmed).head().build()
                com.tvbox.app.data.network.HttpClients.probe.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.header("Content-Type").orEmpty().lowercase()
                }
            }.getOrNull()
        } ?: return null
        val playable = contentType.contains("mpegurl") || contentType.contains("dash+xml") ||
            contentType.startsWith("video/") || contentType.startsWith("audio/") ||
            contentType.contains("octet-stream")
        return trimmed.takeIf { playable }
    }

    private val LOCAL_PROXY_REGEX = Regex(
        "^https?://(?:127\\.0\\.0\\.1|localhost)(?::\\d+)?/(?:proxy|tvbox)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 115 离线/ed2k 摘要：`<hash>+<hash>[_<hash>]+<片名>.mp4`。
     * 实测站点写法是 `hash+hash_hash+片名.mp4`（第二段用 `_` 拼了两个 hash），
     * 只按 `hash+hash+` 匹配会漏判，把网盘摘要当成直链。
     */
    private val ED2K_LIKE_REGEX = Regex("^[0-9a-fA-F]{8,}\\+[0-9a-fA-F]{8,}[0-9a-fA-F_]*\\+")

    private fun offlineSummary(raw: String): String? {
        val url = PlaybackPlayUrl.decode(raw)?.url ?: raw
        val trimmed = url.trim()
        return trimmed.takeIf { ED2K_LIKE_REGEX.containsMatchIn(it) }
    }

    /**
     * 生成 Markdown 报告。
     *
     * 分档对齐 FongMi 起播语义：直链可播 / 需嗅探（`ParseJob.startWeb`）/ 需客户端模块（magnet）/
     * 真失败。把「需嗅探」并进失败会重演旧版误判——FongMi 下这类站点是能播的。
     */
    fun toMarkdown(outcomes: List<Outcome>, totalSites: Int, generatedAt: String): String {
        val direct = outcomes.filter { it.ok && !it.needsSniff && !it.needsClient }
        val sniff = outcomes.filter { it.ok && it.needsSniff && !it.needsClient }
        val client = outcomes.filter { it.needsClient }
        val failed = outcomes.filter { !it.ok }
        return buildString {
            appendLine("# 分类巡检报告（电影分类 → 详情 → 取流，FongMi 口径）")
            appendLine()
            appendLine("- 生成时间：$generatedAt")
            appendLine("- 参与巡检：${outcomes.size} 站（全部视频源 $totalSites 个，已跳过网盘/音乐/直播等非采集站）")
            appendLine(
                "- 结果：直链可播 ${direct.size}，需嗅探可播 ${sniff.size}，" +
                    "需客户端模块 ${client.size}，不可用 ${failed.size}",
            )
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
            appendLine("## 可播站点")
            appendLine()
            if (direct.isEmpty() && sniff.isEmpty() && client.isEmpty()) {
                appendLine("无。")
            } else {
                appendLine("| 站点 | 爬虫 | 分类 | 方式 | 结果 |")
                appendLine("| --- | --- | --- | --- | --- |")
                (direct + sniff + client).forEach { item ->
                    val mode = when {
                        item.needsClient -> "需客户端模块"
                        item.needsSniff -> "需嗅探"
                        else -> "直链"
                    }
                    appendLine(
                        "| ${cell(item.siteName)} | ${cell(item.crawler)} | ${cell(item.category)} | " +
                            "$mode | ${cell(item.detail)} |",
                    )
                }
            }
        }
    }

    private fun cell(value: String): String = value
        .replace("|", "\\|")
        .replace("\n", " ")
        .ifBlank { "-" }
}
