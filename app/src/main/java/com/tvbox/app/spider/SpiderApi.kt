package com.tvbox.app.spider

import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderNull
import com.tvbox.app.data.MacCmsApi
import com.tvbox.app.data.MacCmsResponse
import com.tvbox.app.data.firstMirrorUrl
import com.tvbox.app.data.VodDto
import com.tvbox.app.util.TLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
     * 分类 id 的原始字符串（Int 映射 → 原始 type_id）。webtv 生态里 type_id 可能是
     * `"movie"` 这类字符串，发给 spider 时必须还原成原文，否则 categoryContent 拿不到数据。
     */
    private val rawTypeIds = java.util.concurrent.ConcurrentHashMap<Int, String>()

    internal companion object {
        /**
         * 跨实例的 type_id 原文索引（键 `siteKey#Int`）：SpiderApi 会随请求重建，
         * 只靠实例内缓存时 categoryContent 只能拿到哈希数字（如 103501），
         * spider 便把它当关键词搜索，返回与分类无关的内容。
         */
        val rawTypeIdIndex = java.util.concurrent.ConcurrentHashMap<String, String>()

        /**
         * 播放时按需解析缓存（键 `siteKey|flag|id` → tvbox-play 包装串）。
         * SpiderApi 每次请求重建，实例级缓存无效；这里跨实例复用，避免同一集重复 playerContent。
         */
        val playbackCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val playbackCacheAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
        private const val MAX_PLAYBACK_CACHE_ENTRIES = 2048

        /**
         * 同 key 在途解析表：预取与起播同时触发同一集时合并为一次 playerContent 调用，
         * 避免重复请求与重复等待。结果（含 null）由领队完成后交付给所有等待者。
         */
        private val playbackInFlight =
            java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Result<String?>>>()

        /**
         * 播放解析缓存 TTL：站点返回的直链（尤其 B 站等带签名的地址）会过期，
         * 不能无限复用；超过 TTL 后重新调用 playerContent 换取新地址。
         */
        internal const val PLAYBACK_CACHE_TTL_MS = 10 * 60 * 1000L

        internal fun isPlaybackCacheFresh(cachedAtMs: Long, nowMs: Long): Boolean =
            nowMs >= cachedAtMs && nowMs - cachedAtMs < PLAYBACK_CACHE_TTL_MS

        /** 账号态变化后清空按需解析缓存（旧 cookie 解析出的地址/失败结果不再复用）。 */
        fun clearPlaybackCache() {
            playbackCache.clear()
            playbackCacheAt.clear()
            com.tvbox.app.ui.PlaybackTargetCache.clear()
        }

        /** 配置/订阅切换后清空所有跨实例缓存：播放解析地址与分类 type_id 映射都可能已失效。 */
        fun clearCaches() {
            clearPlaybackCache()
            rawTypeIdIndex.clear()
        }
    }

    /** 缓存键里的站点标识：siteKey 为空时回退 api，避免不同站点共用 `|flag|id` 互相污染。 */
    private val cacheSiteKey: String
        get() = source.siteKey.ifBlank { source.api }

    /** py 不支持的提示只报一次，避免每次 getVod 都刷日志。 */
    @Volatile
    private var pyReported = false

    private fun spider(): Spider? {
        val api = source.api.trim()
        // type 4 生态：api 是 .js 脚本地址，交给 Rhino 运行时。
        if (SpiderSource.isJsApi(api)) {
            val js = JsSpiderRuntime.getSpider(source)
            return if (js is SpiderNull) null else js
        }
        // .py 站点当前无 Python 运行时：明确记录，不留静默空白。
        if (SpiderSource.isPyApi(api)) {
            if (!pyReported) {
                pyReported = true
                SpiderJarLog.failure("py 站点暂不支持运行（无 Python 运行时）key=${source.siteKey}")
            }
            return null
        }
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
        val payload = normalizeSpiderPayload(raw)
        val parsed = runCatching { json.decodeFromString<MacCmsResponse>(payload) }
            .recoverCatching { error ->
                // 部分站点配置（如 Blixs.json）在合法 JSON 后多带一个 `}`；FongMi 的解析器忽略尾部杂讯，
                // kotlinx.serialization 会报 Extra data。截取首个完整 JSON 值再解析，避免整站分类为空。
                val first = firstJsonValue(payload) ?: throw error
                json.decodeFromString<MacCmsResponse>(first)
            }
            .onFailure { TLog.w("SpiderApi") { "解析 spider 响应失败: ${it.message} raw=${payload.take(200)}" } }
            .getOrDefault(MacCmsResponse())
        // 空结果是最常见的「源能显示、没有数据」形态：把原始响应的开头带进日志，
        // 便于区分「站点本身没数据」「结构不是 MacCMS」「ext 配置没生效」。
        if (parsed.list.isEmpty() && parsed.categories.isEmpty()) {
            TLog.w("SpiderApi") { "spider 返回空数据: ${payload.take(300)}" }
        }
        return normalizePics(parsed)
    }

    /**
     * spider 源图片规范化（否则海报加载必败）：
     * - `proxy://...` → 本地代理端点真实地址（Coil 不认 proxy scheme）；
     * - 站内相对路径（`/upload/x.jpg`）→ 补站点 api 的 scheme://host。
     */
    private fun normalizePics(resp: MacCmsResponse): MacCmsResponse {
        if (resp.list.isEmpty()) return resp
        val siteRoot = siteRoot()
        var changed = false
        val updated = resp.list.map { vod ->
            val pic = vod.vodPic
            if (pic.isBlank()) return@map vod
            // JSON 数组/方括号/引号包裹形态（["https://...jpg"]）：取第一条再去引号，否则图片 URL 非法。
            val text = pic.trim()
            val bracket = text.removePrefix("[").substringBefore("]").trim()
            val candidate = (if (text.startsWith("[") && bracket.isNotEmpty()) bracket else text)
                .trim().trim('"', '\'').trim()
            if (candidate.isEmpty()) return@map vod
            // 生态约定：图片地址可带 `@Header=Value` 后缀（jar 直接拼在 pic 后面），必须截断，
            // 否则 Coil 拿到带 `@...` 的非法 URL，表现为「源有数据但海报全灰」。
            // 镜像域名并列（`http://h1,h2,h3/path`）：取第一个，否则 host 非法。
            val mirrored = firstMirrorUrl(candidate)
            val bare = mirrored.substringBefore('@').trim().ifEmpty { mirrored }
            val fixed = SpiderProxyServer.resolveIfProxy(bare)
            val final = when {
                // 协议相对地址补 https（Coil 不认 // 开头的地址）。
                fixed.startsWith("//") -> "https:$fixed"
                fixed.startsWith("http://", ignoreCase = true) ||
                    fixed.startsWith("https://", ignoreCase = true) -> fixed
                fixed.startsWith("/") && siteRoot.isNotEmpty() -> siteRoot + fixed
                !fixed.contains("://") && siteRoot.isNotEmpty() -> "$siteRoot/$fixed"
                else -> fixed
            }
            if (final == pic) vod else { changed = true; vod.copy(vodPic = final) }
        }
        return if (changed) resp.copy(list = updated) else resp
    }

    /** 站点 scheme://host 根（图片相对路径的拼接基准）：优先 api，其次 ext（部分爬虫 ext 即采集站地址）。 */
    private fun siteRoot(): String {
        for (candidate in listOf(source.api.trim(), source.ext.trim())) {
            if (candidate.isEmpty()) continue
            val root = runCatching {
                val uri = java.net.URI(candidate)
                if (uri.scheme != null && uri.host != null &&
                    (uri.scheme.equals("http", true) || uri.scheme.equals("https", true))
                ) {
                    "${uri.scheme}://${uri.host}"
                } else {
                    ""
                }
            }.getOrDefault("")
            if (root.isNotEmpty()) return root
        }
        return ""
    }

    /** 分类筛选 extend 转 catvod 要求的 LinkedHashMap（保序，站点按声明顺序拼接参数）。 */
    private fun extMap(extend: Map<String, String>): LinkedHashMap<String, String> = LinkedHashMap(extend)

    /** 从 homeContent 原始 JSON 里记住 class[].type_id 的原文，供 categoryContent 还原参数。 */
    private fun rememberTypeIds(raw: String?) {
        parseTypeIdEntries(raw).forEach { (id, rawId) ->
            rawTypeIds[id] = rawId
            rawTypeIdIndex["$cacheSiteKey#$id"] = rawId
        }
    }

    /**
     * 站点级分类限定（sites[].categories）：仅保留配置中声明的分类名。
     * 未配置或解析失败时保持原样，避免误伤。
     */
    private fun filterAllowedCategories(resp: MacCmsResponse): MacCmsResponse {
        val raw = source.categories.trim()
        if (raw.isBlank() || resp.categories.isEmpty()) return resp
        val allowed = runCatching {
            json.decodeFromString<List<String>>(raw)
        }.getOrNull()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.map { it.lowercase() }
            ?.toSet()
            .orEmpty()
        if (allowed.isEmpty()) return resp
        val filtered = resp.categories.filter { category ->
            val name = com.tvbox.app.domain.cleanHtml(category.typeName).trim().lowercase()
            name in allowed || category.typeId.toString() in allowed
        }
        // 若一个都匹配不上，宁可保留原始分类，避免配置名与站点名不一致时整站空白。
        if (filtered.isEmpty()) return resp
        return if (filtered.size == resp.categories.size) resp else resp.copy(categories = filtered)
    }

    override suspend fun getVod(
        action: String,
        page: Int?,
        typeId: Int?,
        keyword: String?,
        hours: Int?,
        ids: String?,
        extend: Map<String, String>,
    ): MacCmsResponse = withContext(Dispatchers.IO) {
        val spider = spider() ?: return@withContext MacCmsResponse()
        val pg = (page ?: 1).coerceAtLeast(1).toString()
        // 每次调用先清掉上一次的错误，巡检据此判断「空结果」到底是不是 jar 抛错。
        SpiderRuntime.setLastSpiderError(cacheSiteKey, null)
        runCatching {
            when {
                !ids.isNullOrBlank() -> {
                    // 详情：ids 可能是逗号分隔多 id。只返回原始线路，不再批量 playerContent。
                    // 与 FongMi 对齐：占位 id 在播放时按当前集逐条解析。
                    val idList = ids.split(',').filter { it.isNotBlank() }
                    val detailRaw = spider.detailContent(idList)
                    val parsedDetail = parse(detailRaw)
                    // 详情为空时把原始响应前 120 字带进旁路错误：巡检/日志才能判断是
                    // 「jar 返回空串」「返回非 JSON」还是「我们解析丢了」。
                    if (parsedDetail.list.isEmpty()) {
                        SpiderRuntime.setLastSpiderError(
                            cacheSiteKey,
                            "detail 空(" + (detailRaw?.trim()?.take(120) ?: "<null>") + ")" +
                                " ids=${idList.joinToString(",").take(40)}",
                        )
                    }
                    // 有条目但映射失败时，需要知道首个条目的关键字段到底缺了什么
                    // （片名空 / vod_id 空 / vod_play_url 空），巡检会把它带进失败原因。
                    parsedDetail.list.firstOrNull()?.let { vod ->
                        SpiderRuntime.setLastDetailSummary(
                            cacheSiteKey,
                            "n=${parsedDetail.list.size} id=${vod.vodId.take(24)} " +
                                "name=${vod.vodName.take(24)} url=${vod.vodPlayUrl.take(70)}",
                        )
                    }
                    parsedDetail.copy(list = fillMissingVodIds(parsedDetail.list, idList))
                }
                !keyword.isNullOrBlank() -> {
                    // 站点级 searchable=0：对齐 FongMi Site.isSearchable()，该源不提供搜索能力，
                    // 直接返回空而非发请求（避免把首页内容当搜索结果污染搜索页）。
                    if (!source.searchable) return@withContext MacCmsResponse()
                    val quick = source.quickSearch
                    val raw = if (pg == "1") {
                        spider.searchContent(keyword, quick)
                    } else {
                        spider.searchContent(keyword, quick, pg)
                    }
                    parse(raw)
                }
                typeId != null && typeId > 0 -> {
                    var typeKey = rawTypeIds[typeId] ?: rawTypeIdIndex["$cacheSiteKey#$typeId"]
                    if (typeKey == null) {
                        // 冷启动直接进分类时映射尚未建立：补拉一次首页重建，避免把哈希数字当关键词。
                        runCatching { rememberTypeIds(spider.homeContent(true)) }
                        typeKey = rawTypeIds[typeId] ?: rawTypeIdIndex["$cacheSiteKey#$typeId"]
                    }
                    val key = typeKey ?: typeId.toString()
                    val catRaw = spider.categoryContent(key, pg, true, extMap(extend))
                    parse(catRaw)
                }
                else -> {
                    // FongMi crash 保护：上次 homeContent 期间进程崩溃（标记未清）时跳过本次。
                    // 关键两点（v1.0.137 的回归就出在这里）：
                    // 1) 标记读一次就清掉——崩溃跳过只生效一次，否则该站首页会永久空白；
                    // 2) 异常路径也要清（finally），一次网络异常不能把站点拉黑。
                    val crashSuspected = SpiderRuntime.isHomeCrashSuspected(source.api)
                    SpiderRuntime.clearHomePending(source.api)
                    if (crashSuspected) {
                        TLog.w("SpiderApi") { "上次 homeContent 崩溃，本次跳过：${source.api}" }
                        return@withContext MacCmsResponse()
                    }
                    SpiderRuntime.markHomePending(source.api)
                    try {
                        // 首页：homeContent 提供分类 + 影片，homeVideoContent 追加首屏影片。
                        val homeRaw = spider.homeContent(true)
                        rememberTypeIds(homeRaw)
                        val home = filterAllowedCategories(parse(homeRaw))
                        val videos = parse(spider.homeVideoContent())
                        if (videos.list.isNotEmpty() && home.list.isEmpty()) {
                            home.copy(list = videos.list)
                        } else {
                            home
                        }
                    } finally {
                        SpiderRuntime.clearHomePending(source.api)
                    }
                }
            }
        }.onFailure { e ->
            TLog.w("SpiderApi") { "spider ${source.api} 调用失败: ${e.message}" }
            SpiderRuntime.setLastSpiderError(cacheSiteKey, "$action: ${e.message ?: e::class.java.simpleName}")
        }.getOrDefault(MacCmsResponse())
    }

    /**
     * 播放时按需解析单集（FongMi 口径）：每次点播只调当前 flag/id 的 playerContent。
     * 解析结果跨实例缓存；失败返回 null，由播放器回退到详情里的原始地址。
     */
    override suspend fun resolvePlayback(flag: String, id: String): String? = withContext(Dispatchers.IO) {
        val key = "$cacheSiteKey|$flag|$id"
        val nowMs = System.currentTimeMillis()
        playbackCache[key]?.let { cached ->
            val cachedAt = playbackCacheAt[key] ?: 0L
            if (isPlaybackCacheFresh(cachedAt, nowMs)) return@withContext cached
            playbackCache.remove(key)
            playbackCacheAt.remove(key)
        }
        // 同 key 并发请求合并：预取与起播同时触发同一集时只调一次 playerContent。
        val leader = CompletableDeferred<Result<String?>>()
        val existing = playbackInFlight.putIfAbsent(key, leader)
        if (existing != null) {
            val shared = existing.await()
            return@withContext shared.getOrElse { error ->
                // 领队被取消（如预取随页面销毁）时由当前调用方自行解析，避免把取消误当失败。
                if (error is CancellationException) resolvePlaybackUncached(key, flag, id) else null
            }
        }
        try {
            val result = resolvePlaybackUncached(key, flag, id)
            leader.complete(Result.success(result))
            result
        } catch (t: Throwable) {
            leader.complete(Result.failure(t))
            throw t
        } finally {
            playbackInFlight.remove(key, leader)
        }
    }

    private suspend fun resolvePlaybackUncached(key: String, flag: String, id: String): String? = withContext(Dispatchers.IO) {
        SpiderRuntime.setLastPlaybackMessage(null)
        val spider = spider() ?: return@withContext null
        var raw = runCatching { spider.playerContent(flag, id, SpiderRuntime.vipFlagsFor(source.siteKey)) }
            .onFailure { TLog.w("SpiderApi") { "playerContent $flag/$id 抛异常: ${it.message}" } }
            .getOrNull()?.trim().orEmpty()
        var content = parsePlayerContentJson(raw)
        if (content == null) {
            // 生态兼容：闭源 jar 的 Bili.playerContent 内置宿主授权校验，在非白名单宿主恒返回空；
            // 部分版本还会返回 `{"url":""}` 这类非空但不可播的 JSON。统一在解析失败/无地址时补全
            // （cookie 文件 + Server.x + DASH 格式，本地代理不可达则回退官方 playurl durl）。
            val compat = BilibiliPlayback.resolve(spider, flag, id)
            val compatContent = parsePlayerContentJson(compat)
            if (compatContent != null) {
                TLog.w("SpiderApi") { "playerContent $flag/$id 宿主兼容补全（Bili 协议）" }
                raw = compat.orEmpty()
                content = compatContent
            } else if (raw.isEmpty()) {
                TLog.w("SpiderApi") { "playerContent $flag/$id 返回空（无可用播放地址）" }
                SpiderRuntime.setLastPlaybackMessage(null)
                return@withContext null
            } else {
                TLog.w("SpiderApi") { "playerContent $flag/$id 解析失败: ${raw.take(300)}" }
                SpiderRuntime.setLastPlaybackMessage(null)
                return@withContext null
            }
        }
        // FongMi 把 Result.msg 直接展示给用户；这里记录下来，供播放失败浮层解释原因。
        val resolved = content
        SpiderRuntime.setLastPlaybackMessage(resolved.msg)
        val siteHeaders = parseSiteHeaderForPlayback(source.header)
        val merged = if (siteHeaders.isEmpty()) resolved else resolved.copy(headers = siteHeaders + resolved.headers)
        // FongMi Site.playUrl：站点级解析 URL 前缀，playerContent 未指定 playUrl 时作为默认指令。
        val withSitePlayUrl = if (merged.playUrl.isBlank() && source.playUrl.isNotBlank()) {
            merged.copy(playUrl = source.playUrl.trim())
        } else {
            merged
        }
        val entry = runCatching { cacheEntryFor(withSitePlayUrl, flag, source.click, source.timeoutSec) }
            .onFailure { TLog.w("SpiderApi") { "播放条目构建失败 $flag/$id: ${it.message}" } }
            .getOrNull() ?: run {
                SpiderRuntime.setLastPlaybackMessage(null)
                return@withContext null
            }
        if (playbackCache.size >= MAX_PLAYBACK_CACHE_ENTRIES) {
            playbackCache.clear()
            playbackCacheAt.clear()
        }
        playbackCache[key] = entry
        playbackCacheAt[key] = System.currentTimeMillis()
        entry
    }

    /**
     * 排障探针：原样返回 `playerContent(flag, id, vipFlags)` 的响应（截断 200 字）。
     *
     * 起播失败时 `resolvePlayback` 只回 null，看不到站点到底说了什么；FongMi 会把 `Result.msg`
     * 直接展示给用户（例如「未扫码登录」「链接失效」）。巡检/诊断据此给出可归因的原因。
     */
    override suspend fun probePlayback(flag: String, id: String): String? = withContext(Dispatchers.IO) {
        val spider = spider() ?: return@withContext null
        runCatching { spider.playerContent(flag, id, SpiderRuntime.vipFlagsFor(source.siteKey)) }
            .onFailure { TLog.w("SpiderApi") { "playerContent 探针 $flag/$id 抛异常: ${it.message}" } }
            .getOrNull()
            ?.trim()
            ?.take(200)
    }
}

/**
 * 详情响应缺 `vod_id` 时用请求 id 回填（部分 spider 的详情不回 id，分类给的 id 就是详情页 URL）。
 * 多 id 时按下标对应，超出部分复用最后一个；id 已存在则原样保留。
 */
internal fun fillMissingVodIds(list: List<VodDto>, ids: List<String>): List<VodDto> {
    if (list.isEmpty() || ids.isEmpty() || list.none { it.vodId.isBlank() }) return list
    return list.mapIndexed { index, vod ->
        if (vod.vodId.isNotBlank()) vod else vod.copy(vodId = ids.getOrElse(index) { ids.last() })
    }
}

/**
 * 把「不是 MacCMS 外壳」的响应包成 `{list:[...]}`。
 *
 * `*Amns` 壳 jar 的 `detailContent` 常直接返回 vod 数组或单个 vod 对象（FongMi 的 `Result` 两种都吃），
 * 只认 `{list:[...]}` 会把它们当成空详情，用户看到的是「主线路获取失败，请稍后重试或切换线路」。
 */
/**
 * 解析 homeContent 里的 `class[].type_id` 原文映射（Int 映射 → 原始 type_id）。
 * 与 [parse] 同口径：合法 JSON 后带尾部杂讯时先截取首个完整 JSON，避免整站分类映射为空。
 */
internal fun parseTypeIdEntries(raw: String?): List<Pair<Int, String>> {
    if (raw.isNullOrBlank()) return emptyList()
    val payload = normalizeSpiderPayload(raw)
    val root = runCatching { Json.parseToJsonElement(payload) }
        .recoverCatching { error ->
            val first = firstJsonValue(payload) ?: throw error
            Json.parseToJsonElement(first)
        }
        .getOrNull() as? kotlinx.serialization.json.JsonObject ?: return emptyList()
    val classes = root["class"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
    return classes.mapNotNull { element ->
        val obj = element as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
        val primitive = obj["type_id"] as? kotlinx.serialization.json.JsonPrimitive ?: return@mapNotNull null
        val rawId = primitive.content
        val id = com.tvbox.app.data.FlexibleTypeId.toInt(rawId)
        if (id > 0) id to rawId else null
    }
}

internal fun firstJsonValue(text: String): String? {
    val start = text.indexOfFirst { it == '{' || it == '[' }
    if (start < 0) return null
    val open = text[start]
    val close = if (open == '{') '}' else ']'
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until text.length) {
        val c = text[i]
        if (inString) {
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> inString = false
            }
        } else {
            when (c) {
                '"' -> inString = true
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
    }
    return null
}

internal fun normalizeSpiderPayload(raw: String): String {
    val text = raw.trim()
    if (text.isEmpty()) return text
    return when {
        text.startsWith("[") -> "{\"list\":$text}"
        text.startsWith("{") && !text.contains("\"list\"") && text.contains("\"vod_") -> "{\"list\":[$text]}"
        else -> text
    }
}
