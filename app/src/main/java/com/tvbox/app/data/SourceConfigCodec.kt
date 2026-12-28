package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.CustomVideoApiLine
import com.tvbox.app.domain.normalizeMacCmsApiUrl
import com.tvbox.app.spider.categoriesAsString
import com.tvbox.app.spider.extAsString
import com.tvbox.app.spider.headerAsString
import com.tvbox.app.spider.resolveJar
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Parses and produces video source configuration compatible with TVBox and sources.json formats.
 *
 * Accepted import payloads:
 * - TVBox config: `{"sites": [{"key": "...", "name": "...", "type": 1, "api": "..."}], "lives": [{"name":"...","type":"txt","url":"..."}]}`
 * - StoreHouse style: `{"storeHouse": [{"sourceName": "...", "sourceUrl": "..."}]}`
 * - sources.json: `[{"id": 1, "name": "...", "api_url": "...", "status": 1, "priority": 1}]` or `{"data": [...]}`
 *
 * Export produces the same TVBox config (sites + lives) and the sources.json array.
 */
object SourceConfigCodec {

    data class ImportedSources(
        val lines: List<CustomVideoApiLine>,
        val liveUrls: List<String>,
        val skipped: Int,
        /** 解析出的 IPTV 条目（保留 name/ua/timeout/playerType），liveUrls 为其 URL 派生列表。 */
        val liveSources: List<com.tvbox.app.domain.LiveSourceEntry> = emptyList(),
        /** TVBox 订阅 `lives[].epg` 声明的节目单地址（http 才收），供导入时自动启用。 */
        val liveEpgUrls: List<String> = emptyList(),
        /** webtv config.json 原文；非空表示这是一份含 spider 站点的完整配置。 */
        val webTvConfigRaw: String = "",
        /**
         * 仓库源（多线路仓库）子配置条目。支持两种生态格式：
         * `storeHouse: [{"sourceName","sourceUrl"}]` 与 `urls: [{"url","name"}]`。
         * 仓库条目本身是另一份订阅配置的地址，不能当 MacCMS API 直连（会变死源），
         * 由导入方逐个拉取展开合并；导入方拿到空此字段即为普通配置。
         */
        val warehouseEntries: List<WarehouseEntry> = emptyList(),
        /** webtv 辅助段原文集合（仓库展开时每个子配置一份），供导入方逐份保存/注册信任。 */
        val webTvConfigRaws: List<String> = emptyList(),
        /** .py 脚本站点数量：已保留建模但当前运行时无 Python 解释器，不支持执行。 */
        val pyCount: Int = 0,
    )

    /** 仓库源子配置条目：仅 url 必填，name 供导入摘要展示。 */
    data class WarehouseEntry(val url: String, val name: String = "")

    data class Result(
        val imported: ImportedSources?,
        val error: String?,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parseImport(raw: String, baseUrl: String = ""): Result {
        val text = raw.trim()
        if (text.isBlank()) return Result(imported = null, error = "配置内容为空，请粘贴或输入 URL 后再导入")
        val root = try {
            json.parseToJsonElement(text)
        } catch (error: Exception) {
            return Result(imported = null, error = "JSON 解析失败：${error.message ?: "格式不合法"}")
        }

        return try {
            when (root) {
                is JsonArray -> parseSourcesArray(root)
                is JsonObject -> {
                    // FongMi VodConfig：`msg` 存在即错误讯息，停止载入整份配置。
                    val stopMessage = root.stringOrNull("msg")?.trim().orEmpty()
                    if (stopMessage.isNotEmpty()) return Result(imported = null, error = stopMessage)
                    // webtv config.json（含 spider 站点）优先；否则按普通 TVBox / sources 处理。
                    if (isWebTvConfig(root)) parseWebTvConfig(text, root, baseUrl)
                    else parseObject(root, baseUrl, text)
                }
                else -> Result(imported = null, error = "配置格式不合法，请提供 TVBox JSON 或 sources.json")
            }
        } catch (error: Throwable) {
            // 兜 Throwable 而不只是 Exception：解析链路抛出 Error（如低版本缺少
            // java.util.Base64 的 NoClassDefFoundError）时同样要给出失败文案，
            // 不能让调用方的 importing 状态卡死（p230 真机踩过的坑）。
            Result(imported = null, error = "配置解析失败：${error.message ?: "格式不合法"}")
        }
    }

    /** webtv 配置特征：存在 spider 字段，且 sites 里出现 type 3 或 csp_/脚本形态的站点。 */
    private fun isWebTvConfig(root: JsonObject): Boolean {
        val hasSpider = root["spider"] is kotlinx.serialization.json.JsonPrimitive
        val sites = root["sites"] as? JsonArray ?: return false
        val hasSpiderSite = sites.any { element ->
            (element as? JsonObject)?.let {
                val api = (it.stringOrNull("api") ?: "").trim()
                it.intOrNull("type") == 3L ||
                    api.startsWith("csp_", ignoreCase = true) ||
                    com.tvbox.app.spider.SpiderSource.isJsApi(api) ||
                    // 省略 csp_ 前缀的裸 jar 类名（全局 spider 可用时才算 spider 站点）。
                    (hasSpider && BARE_CLASS_NAME.matches(api))
            } == true
        }
        return hasSpider && hasSpiderSite
    }

    /**
     * 解析 webtv config.json：
     * - 每个 csp_ 站点编码为 spider 伪 URL，注入 customVideoApiLines；
     * - lives[].url 作为直播源、epg 作为节目单；
     * - 原文回传，由导入流程写入 WebTvConfigStore 供辅助段消费。
     */
    private fun parseWebTvConfig(raw: String, root: JsonObject, baseUrl: String = ""): Result {
        val config = com.tvbox.app.spider.WebTvConfig.parse(raw)
            ?: return Result(imported = null, error = "webtv 配置解析失败")
        val globalSpider = config.spider.trim()
        val lines = mutableListOf<CustomVideoApiLine>()
        var skipped = 0
        var pyCount = 0
        config.sites.forEach { site ->
            // jar 先解析：api 归一（裸类名补 csp_ 前缀）需要知道是否有 jar 可用。
            val jar = site.resolveJar(globalSpider)
            val api = normalizeSpiderApi(site.api, jar)
            val name = site.name.ifBlank { site.key }
            // 站点分发按 api 形态决定（对齐 FongMi）：csp_ → jar spider；.js → JS spider；
            // .py → 保留建模但无运行时；http → MacCMS 直连。不再按 type 粗暴丢弃 type 0/4。
            when {
                api.startsWith("csp_", ignoreCase = true) ||
                    com.tvbox.app.spider.SpiderSource.isJsApi(api) ||
                    com.tvbox.app.spider.SpiderSource.isPyApi(api) -> {
                    if (api.startsWith("csp_", ignoreCase = true) && jar.isBlank()) {
                        // csp_ 站点没有可用 jar（站点级与全局 spider 都为空）：无法实例化入口类。
                        skipped++
                        return@forEach
                    }
                    if (com.tvbox.app.spider.SpiderSource.isPyApi(api)) pyCount++
                    val spiderSource = com.tvbox.app.spider.SpiderSource(
                        api = api,
                        siteKey = site.key.ifBlank { api },
                        ext = site.extAsString(),
                        jar = jar,
                        name = name,
                        searchable = site.searchable != 0,
                        quickSearch = site.quickSearch != 0,
                        type = site.type,
                        filterable = site.filterable != 0,
                        header = headerJson(siteHeaderMap(site)),
                        categories = site.categoriesAsString(),
                        changeable = site.changeable != 0,
                        click = site.click,
                        timeoutSec = site.timeout,
                        playUrl = site.playUrl,
                        danmaku = site.danmaku,
                        hide = site.hide,
                        indexs = site.indexs,
                        lang = site.lang,
                    )
                    lines += CustomVideoApiLine(
                        id = "spider_${stableId("$api|${site.key}")}",
                        name = name,
                        baseUrl = com.tvbox.app.spider.SpiderSourceCodec.encode(spiderSource),
                    )
                }
                else -> {
                    // 普通接口（type 1 等按 http 形态识别）归一化后纳入。
                    val normalized = if (api.startsWith("http", ignoreCase = true)) normalize(api) else null
                    if (normalized != null) {
                        lines += CustomVideoApiLine(
                            id = "custom_${stableId(normalized)}",
                            name = name.ifBlank { normalized.substringAfter("//").substringBefore('/') },
                            baseUrl = normalized,
                            header = siteHeaderMap(site),
                        )
                    } else skipped++
                }
            }
        }
        val parsedLives = parseLiveEntries(config.lives, baseUrl)
        return Result(
            imported = ImportedSources(
                lines = normalizeLines(lines),
                liveUrls = parsedLives.sources.map { it.url },
                liveSources = parsedLives.sources,
                skipped = skipped,
                liveEpgUrls = parsedLives.epgUrls,
                webTvConfigRaw = raw,
                pyCount = pyCount,
            ),
            error = null,
        )
    }

    fun exportTvbox(lines: List<ApiLine>, liveUrls: List<String>): String {
        // 统一用 kotlinx.serialization 生成字符串字面量：手写 replace("\\\\","..")
        // 只处理了反斜杠和引号，源名/URL 含换行、制表或控制字符时会导出非法 JSON，
        // 再导入即解析失败。encodeToString 返回带引号的合法 JSON 字符串，直接拼接。
        val payload = buildString {
            append("{\n")
            append("  \"sites\": [\n")
            append(
                lines.joinToString(",\n") { line ->
                    val safeKey = json.encodeToString(line.id.replace('"', '_'))
                    val safeName = json.encodeToString(line.name)
                    val safeUrl = json.encodeToString(line.baseUrls.firstOrNull() ?: "")
                    "    {\"key\": $safeKey, \"name\": $safeName, \"type\": 1, \"api\": $safeUrl, \"searchable\": 1, \"quickSearch\": 1, \"filterable\": 0}"
                },
            )
            append("\n  ]")
            if (liveUrls.isNotEmpty()) {
                append(",\n  \"lives\": [\n")
                append(
                    liveUrls.joinToString(",\n") { url ->
                        val safeName = json.encodeToString("直播")
                        val safeUrl = json.encodeToString(url)
                        "    {\"name\": $safeName, \"type\": \"txt\", \"url\": $safeUrl}"
                    },
                )
                append("\n  ]")
            }
            append("\n}\n")
        }
        return payload
    }

    fun exportSourcesJson(lines: List<ApiLine>): String {
        val payload = buildString {
            append("[\n")
            append(
                lines.mapIndexed { index, line ->
                    val safeName = json.encodeToString(line.name)
                    val safeUrl = json.encodeToString(line.baseUrls.firstOrNull() ?: "")
                    "  {\"id\": ${index + 1}, \"name\": $safeName, \"api_url\": $safeUrl, \"status\": 1, \"priority\": ${index + 1}}"
                }.joinToString(",\n"),
            )
            append("\n]\n")
        }
        return payload
    }

    private fun parseObject(root: JsonObject, baseUrl: String = "", raw: String = ""): Result {
        val tvboxSites = root["sites"] as? JsonArray
        if (tvboxSites != null) {
            val lines = mutableListOf<CustomVideoApiLine>()
            var skipped = 0
            var pyCount = 0
            // 普通订阅也可能带全局 spider 声明（jar 多段串）：type 0 的 csp_ 站点依赖它实例化。
            val globalSpider = root.stringOrNull("spider").orEmpty()
            tvboxSites.forEach { element ->
                val item = element as? JsonObject ?: return@forEach
                val type = item.intOrNull("type")
                val target = (item.stringOrNull("api") ?: item.stringOrNull("url"))?.trim()
                if (target.isNullOrBlank()) { skipped++; return@forEach }
                val name = (item.stringOrNull("name") ?: item.stringOrNull("key") ?: "").trim()
                    .ifBlank { target.substringAfter("//").substringBefore('/') }
                val jar = item.stringOrNull("jar").orEmpty().ifBlank { globalSpider }
                // api 形态归一：裸类名（如 `Bili`/`XYQHiker`）在有 jar 时补 `csp_` 前缀。
                val api = normalizeSpiderApi(target, jar)
                // 站点分发按 api 形态决定（对齐 FongMi），不再按 type 粗暴丢弃：
                // csp_ → jar spider（type 0/3）；.js → JS spider（type 3/4）；
                // .py → 保留建模（无 Python 运行时，导入后明确提示）；http → MacCMS 直连（type 1）。
                when {
                    api.startsWith("csp_", ignoreCase = true) ||
                        com.tvbox.app.spider.SpiderSource.isJsApi(api) ||
                        com.tvbox.app.spider.SpiderSource.isPyApi(api) -> {
                        if (api.startsWith("csp_", ignoreCase = true) && jar.isBlank()) {
                            // csp_ 站点没有站点级 jar、配置也没有全局 spider：无法实例化入口类。
                            skipped++
                            return@forEach
                        }
                        if (com.tvbox.app.spider.SpiderSource.isPyApi(api)) pyCount++
                        lines += spiderPseudoLine(
                            api = api,
                            siteKey = (item.stringOrNull("key") ?: api).trim(),
                            name = name,
                            ext = item.jsonFieldAsString("ext"),
                            jar = jar,
                            type = type?.toInt()
                                ?: if (api.startsWith("csp_", ignoreCase = true)) 3 else 4,
                            searchable = item.intOrNull("searchable")?.let { it != 0L } ?: true,
                            quickSearch = item.intOrNull("quickSearch")?.let { it != 0L } ?: true,
                            filterable = item.intOrNull("filterable")?.let { it != 0L } ?: true,
                            header = headerJson(mergeSiteUa(parseHeader(item["header"]), item.stringOrNull("ua").orEmpty())),
                            categories = item.jsonFieldAsString("categories"),
                            changeable = item.intOrNull("changeable")?.let { it != 0L } ?: true,
                            click = item.stringOrNull("click").orEmpty(),
                            timeoutSec = item.intOrNull("timeout")?.toInt() ?: 0,
                            playUrl = item.stringOrNull("playUrl").orEmpty(),
                            danmaku = item.intOrNull("danmaku")?.toInt() ?: 1,
                            hide = item.intOrNull("hide")?.toInt() ?: 0,
                            indexs = item.intOrNull("indexs")?.toInt() ?: 0,
                            lang = item.stringOrNull("lang").orEmpty(),
                        )
                    }
                    else -> {
                        // 仅 type 1（或未标注 type）的 http 直连按 MacCMS 归一化纳入；
                        // 其余 type（0/2 等）带 http api 的是生态里的爬虫壳/不可承载站点，维持跳过。
                        if (type != null && type != 1L) {
                            skipped++
                            return@forEach
                        }
                        val normalized = normalize(target) ?: run { skipped++; return@forEach }
                        lines += CustomVideoApiLine(
                            id = "custom_${stableId(normalized)}",
                            name = name,
                            baseUrl = normalized,
                            header = mergeSiteUa(parseHeader(item["header"]), item.stringOrNull("ua").orEmpty()),
                        )
                    }
                }
            }
            // 排除 URL 重复的源（与 TVBox/网页版导入一致，带 query 的地址按去掉 query 后比对）。
            val distinctLines = normalizeLines(lines)
            val lives = (root["lives"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            val parsedLives = parseLiveEntries(lives, baseUrl)
            // 普通订阅也可能带 spider/parses/doh/rules/proxy/ads 等 webtv 辅助段：
            // 保留原文供 WebTvConfigStore 消费，否则这些段会被静默丢弃（部分源依赖 DoH/代理/解析）。
            val hasWebTvAux = WEBTV_AUX_KEYS.any { key -> root[key] != null }
            return Result(
                imported = ImportedSources(
                    lines = distinctLines,
                    liveUrls = parsedLives.sources.map { it.url },
                    liveSources = parsedLives.sources,
                    skipped = skipped,
                    liveEpgUrls = parsedLives.epgUrls,
                    webTvConfigRaw = if (hasWebTvAux) raw else "",
                    pyCount = pyCount,
                ),
                error = null,
            )
        }

        // 仓库源（多线路仓库）：子条目是另一份订阅配置的地址，不能当 MacCMS API 直连，
        // 否则点播请求打到配置 JSON 上全成死源。两种生态格式：
        // - {"storeHouse":[{"sourceName","sourceUrl"}]}
        // - {"urls":[{"url","name"}]}（如 cnliux.github.io/tvbox.json）
        // 配置里带 sites 时按普通订阅处理（sites 优先），纯仓库才返回 warehouseEntries。
        val warehouseRaw = mutableListOf<Pair<String, String>>() // (url, name)
        (root["storeHouse"] as? JsonArray)?.forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            val url = item.stringOrNull("sourceUrl") ?: return@forEach
            warehouseRaw += url to item.stringOrNull("sourceName")?.trim().orEmpty()
        }
        (root["urls"] as? JsonArray)?.forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            val url = item.stringOrNull("url") ?: return@forEach
            warehouseRaw += url to item.stringOrNull("name")?.trim().orEmpty()
        }
        if (warehouseRaw.isNotEmpty() && root["sites"] !is JsonArray) {
            val entries = mutableListOf<WarehouseEntry>()
            var skipped = 0
            warehouseRaw.forEach { (url, name) ->
                // 仓库子 URL 是配置文件地址（常带 .json/查询串），不能走 normalizeMacCmsApiUrl
                // （它会剥 query、追加尾斜杠把 .json 改坏）；只做 http(s) 轻校验。
                val trimmed = url.trim()
                val okUrl = trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
                if (!okUrl) skipped++ else entries += WarehouseEntry(url = trimmed, name = name)
            }
            val distinct = entries.distinctBy { it.url.lowercase() }
            skipped += entries.size - distinct.size
            return Result(
                imported = ImportedSources(
                    lines = emptyList(),
                    liveUrls = emptyList(),
                    skipped = skipped,
                    warehouseEntries = distinct,
                ),
                error = null,
            )
        }

        val data = root["data"] as? JsonArray
        if (data != null) {
            return parseSourcesArray(data)
        }

        return Result(imported = null, error = "配置缺少 sites / storeHouse / data 字段，请检查是否为 TVBox 或 sources.json")
    }

    private fun parseSourcesArray(array: JsonArray): Result {
        val lines = mutableListOf<CustomVideoApiLine>()
        var skipped = 0
        array.forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            val rawUrl = item.stringOrNull("api_url") ?: item.stringOrNull("api") ?: item.stringOrNull("url")
                ?: item.stringOrNull("sourceUrl")
            if (rawUrl.isNullOrBlank()) return@forEach
            val normalized = normalize(rawUrl) ?: run { skipped++; return@forEach }
            lines += CustomVideoApiLine(
                id = "custom_${stableId(normalized)}",
                name = (item.stringOrNull("name") ?: "").trim()
                    .ifBlank { normalized.substringAfter("//").substringBefore('/') },
                baseUrl = normalized,
                header = mergeSiteUa(parseHeader(item["header"]), item.stringOrNull("ua").orEmpty()),
            )
        }
        return Result(
            imported = ImportedSources(lines = normalizeLines(lines), liveUrls = emptyList(), skipped = skipped),
            error = null,
        )
    }


    /** 裸类名 api：生态里部分配置直接写 jar 入口类名（省略 `csp_` 前缀）。 */
    private val BARE_CLASS_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*$")

    /** webtv 辅助段字段：普通订阅出现任一字段时保留原文供 WebTvConfigStore 消费。 */
    private val WEBTV_AUX_KEYS = listOf(
        "spider", "parses", "doh", "rules", "proxy", "ads", "hosts", "headers", "flags", "ijk", "service",
    )

    /**
     * 归一化站点 api 形态：把「裸 jar 类名」补成 `csp_<类名>`。
     *
     * 宿主与 FongMi 一样按 api 形态分发站点（csp_ → jar spider、.js → JS、http → MacCMS）。
     * 订阅里存在 `{"api": "Bili"}`、`{"api": "XYQHiker", "ext": "https://…/rule.json"}` 这类写法，
     * 不补前缀会被当成无效地址整站丢弃。只有确实有 jar 可用时才补，避免把普通域名误判成类名。
     */
    private fun normalizeSpiderApi(rawApi: String, jar: String): String {
        val api = rawApi.trim()
        if (api.isEmpty()) return api
        if (api.startsWith("csp_", ignoreCase = true)) return api
        if (jar.isBlank()) return api
        return if (BARE_CLASS_NAME.matches(api)) "csp_$api" else api
    }

    /**
     * 归一化配置里的**视频接口**地址：去掉 query/fragment，并补成带尾斜杠的 MacCms 目录形式。
     *
     * 注意仅用于视频接口（`sites[].api`）——直播订阅是文件地址（.m3u/.txt/.json），
     * 绝不能走这里，否则会得到 `xxx.m3u/` 这种必然 404 的地址（见 [normalizeLiveUrl]）。
     */
    private fun normalize(rawUrl: String): String? = normalizeMacCmsApiUrl(rawUrl)

    private data class ParsedLiveEntries(
        val sources: List<com.tvbox.app.domain.LiveSourceEntry>,
        val epgUrls: List<String>,
    )

    /**
     * 解析 TVBox `lives[]`：保留 name/ua/timeout/playerType，按 `#` 拆分多地址，
     * 相对地址按订阅基址解析，过滤非 http/空地址，同 URL 去重并补全空元数据。
     */
    private fun parseLiveEntries(lives: List<JsonObject>, baseUrl: String): ParsedLiveEntries {
        val sources = mutableListOf<com.tvbox.app.domain.LiveSourceEntry>()
        val byUrl = linkedMapOf<String, Int>()
        val epgUrls = mutableListOf<String>()
        lives.forEach { item ->
            item.stringOrNull("epg")?.trim()
                ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?.let { if (it !in epgUrls) epgUrls += it }
            val rawUrl = item.stringOrNull("url") ?: return@forEach
            val name = item.stringOrNull("name")?.trim().orEmpty()
            val ua = item.stringOrNull("ua")?.trim().orEmpty()
            val timeout = item.intOrNull("timeout")?.toInt()?.coerceAtLeast(0) ?: 0
            val playerType = item.intOrNull("playerType")?.toInt() ?: 0
            rawUrl.split('#').forEach { fragment ->
                val resolved = resolveLiveUrl(fragment, baseUrl) ?: return@forEach
                val normalized = normalizeLiveUrl(resolved) ?: return@forEach
                val existingIndex = byUrl[normalized]
                if (existingIndex == null) {
                    byUrl[normalized] = sources.size
                    sources += com.tvbox.app.domain.LiveSourceEntry(
                        url = normalized,
                        name = name,
                        userAgent = ua,
                        timeoutSec = timeout,
                        playerType = playerType,
                    )
                } else {
                    val existing = sources[existingIndex]
                    val merged = existing.copy(
                        name = existing.name.ifBlank { name },
                        userAgent = existing.userAgent.ifBlank { ua },
                        timeoutSec = if (existing.timeoutSec > 0) existing.timeoutSec else timeout,
                        playerType = if (existing.playerType != 0) existing.playerType else playerType,
                    )
                    if (merged != existing) sources[existingIndex] = merged
                }
            }
        }
        return ParsedLiveEntries(sources = sources, epgUrls = epgUrls)
    }

    /** 相对直播地址（`./lib/iptv.m3u`、`../`、`/path`）按订阅基址解析；无基址返回 null。 */
    private fun resolveLiveUrl(raw: String, baseUrl: String): String? {
        val trimmed = raw.trim().trim('"')
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return trimmed
        val base = baseUrl.trim()
        if (base.isBlank()) return null
        return runCatching { java.net.URL(java.net.URL(base), trimmed).toString() }.getOrNull()
    }

    /**
     * 归一化直播订阅地址：只做 trim、去 query/fragment 与**去掉尾部斜杠**。
     *
     * 直播订阅指向的是具体文件（.m3u/.m3u8/.txt/.json）或 CDN 上的源文件，
     * 追加尾斜杠会被服务端当成目录而返回 404/HTML 目录页。
     */
    private fun normalizeLiveUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trim('"')
        if (trimmed.isEmpty()) return null
        val http = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        if (!http) return null
        val cleaned = trimmed.substringBefore('#').trimEnd('/')
        if (cleaned.length <= "http://".length) return null
        return cleaned
    }

    private fun normalizeLines(lines: List<CustomVideoApiLine>): List<CustomVideoApiLine> {
        val seen = mutableSetOf<String>()
        return lines.filter { line -> seen.add(line.baseUrl) }
    }

    private fun stableId(baseUrl: String): String {
        var hash = -3750763034362895579L
        for (byte in baseUrl.lowercase().toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xFF)
            hash *= 1099511628211L
        }
        return java.lang.Long.toUnsignedString(hash, 36)
    }

    /**
     * 把 spider 站点编码进伪 URL 生成 CustomVideoApiLine。FongMi Site 原始字段
     * （type/ext/jar/searchable/quickSearch/filterable/header/categories/click/timeout/
     * playUrl/danmaku/hide/indexs/lang）全部随伪 URL 携带，不在导入阶段丢弃。
     */
    private fun spiderPseudoLine(
        api: String,
        siteKey: String,
        name: String,
        ext: String,
        jar: String,
        type: Int,
        searchable: Boolean,
        quickSearch: Boolean,
        filterable: Boolean,
        header: String,
        categories: String,
        click: String = "",
        timeoutSec: Int = 0,
        playUrl: String = "",
        danmaku: Int = 1,
        hide: Int = 0,
        indexs: Int = 0,
        lang: String = "",
        changeable: Boolean = true,
    ): CustomVideoApiLine {
        val source = com.tvbox.app.spider.SpiderSource(
            api = api,
            siteKey = siteKey.ifBlank { api },
            ext = ext,
            jar = jar,
            name = name,
            searchable = searchable,
            quickSearch = quickSearch,
            type = type,
            filterable = filterable,
            header = header,
            categories = categories,
            click = click,
            timeoutSec = timeoutSec,
            playUrl = playUrl,
            danmaku = danmaku,
            hide = hide,
            indexs = indexs,
            lang = lang,
            changeable = changeable,
        )
        return CustomVideoApiLine(
            id = "spider_${stableId("$api|$siteKey")}",
            name = name,
            baseUrl = com.tvbox.app.spider.SpiderSourceCodec.encode(source),
        )
    }

    /** JsonObject 字段原样取值：primitive → 文本，object/array → JSON 序列化文本。 */
    private fun JsonObject.jsonFieldAsString(key: String): String = when (val element = this[key]) {
        null -> ""
        is kotlinx.serialization.json.JsonPrimitive -> element.content
        is JsonObject -> element.toString()
        is JsonArray -> element.toString()
        else -> ""
    }

    /** 解析站点级 header：支持 JSON 对象与「内嵌 JSON 的字符串」两种生态写法。 */
    private fun parseHeader(element: JsonElement?): Map<String, String> = when (element) {
        is JsonObject -> element.toStringMap()
        is JsonPrimitive -> parseHeaderText(element.content)
        else -> emptyMap()
    }

    private fun parseHeaderText(text: String): Map<String, String> {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return emptyMap()
        return runCatching {
            (json.parseToJsonElement(trimmed) as? JsonObject)?.toStringMap().orEmpty()
        }.getOrDefault(emptyMap())
    }

    /** 解析站点级 header：支持 JSON 对象与「内嵌 JSON 的字符串」两种生态写法；`ua` 归一成 `User-Agent`。 */
    private fun JsonObject.toStringMap(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        entries.forEach { (key, value) ->
            val text = (value as? JsonPrimitive)?.content?.trim().orEmpty()
            val k = key.trim()
            if (k.isEmpty() || text.isEmpty()) return@forEach
            val normalized = if (k.equals("ua", ignoreCase = true)) "User-Agent" else k
            if (result.keys.none { it.equals(normalized, ignoreCase = true) }) result[normalized] = text
        }
        return result
    }

    /** 站点级 header + 独立 `ua` 字段合并（header 已声明 UA 时以 header 为准）。 */
    private fun mergeSiteUa(base: Map<String, String>, ua: String): Map<String, String> {
        val trimmed = ua.trim()
        if (trimmed.isEmpty()) return base
        if (base.keys.any { it.equals("User-Agent", ignoreCase = true) }) return base
        return base + ("User-Agent" to trimmed)
    }

    /** webtv 站点有效请求头：header 对象/字符串 + ext 内嵌头部/ua + 独立 ua 字段（header 优先）。 */
    private fun siteHeaderMap(site: com.tvbox.app.spider.WebSite): Map<String, String> {
        var result = parseHeaderText(site.headerAsString())
        val ext = site.ext
        if (ext is JsonObject) {
            val extHeader = parseHeader(ext["header"])
            if (extHeader.isNotEmpty()) result = extHeader + result
            result = mergeSiteUa(result, ext.stringOrNull("ua").orEmpty())
        }
        return mergeSiteUa(result, site.ua)
    }

    /** Map → header JSON 文本（SpiderSource.header 的存储格式）。 */
    private fun headerJson(map: Map<String, String>): String {
        if (map.isEmpty()) return ""
        return kotlinx.serialization.json.JsonObject(
            map.mapValues { kotlinx.serialization.json.JsonPrimitive(it.value) },
        ).toString()
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val primitive = this[key] as? kotlinx.serialization.json.JsonPrimitive ?: return null
        return primitive.content.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.intOrNull(key: String): Long? {
        val primitive = this[key] as? kotlinx.serialization.json.JsonPrimitive ?: return null
        return primitive.content.toLongOrNull()
    }
}
