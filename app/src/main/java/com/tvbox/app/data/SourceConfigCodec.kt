package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.CustomVideoApiLine
import com.tvbox.app.domain.normalizeMacCmsApiUrl
import com.tvbox.app.spider.extAsString
import com.tvbox.app.spider.resolveJar
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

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

    fun parseImport(raw: String): Result {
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
                    // webtv/motao123 config.json：sites 全为 type:3 的 csp_ spider 站点，
                    // 且带 spider/parses/doh 等段。优先走专用解析，普通 TVBox 订阅不受影响。
                    if (isWebTvConfig(root)) parseWebTvConfig(text, root)
                    else parseObject(root)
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

    /** webtv 配置特征：存在 spider 字段，且 sites[].type 出现 3。 */
    private fun isWebTvConfig(root: JsonObject): Boolean {
        val hasSpider = root["spider"] is kotlinx.serialization.json.JsonPrimitive
        val sites = root["sites"] as? JsonArray ?: return false
        val hasSpiderSite = sites.any { element ->
            (element as? JsonObject)?.let { it.intOrNull("type") == 3L } == true
        }
        return hasSpider && hasSpiderSite
    }

    /**
     * 解析 webtv config.json：
     * - 每个 csp_ 站点编码为 spider 伪 URL，注入 customVideoApiLines；
     * - lives[].url 作为直播源、epg 作为节目单；
     * - 原文回传，由导入流程写入 WebTvConfigStore 供辅助段消费。
     */
    private fun parseWebTvConfig(raw: String, root: JsonObject): Result {
        val config = com.tvbox.app.spider.WebTvConfig.parse(raw)
            ?: return Result(imported = null, error = "webtv 配置解析失败")
        val globalSpider = config.spider.trim()
        val lines = mutableListOf<CustomVideoApiLine>()
        var skipped = 0
        config.sites.forEach { site ->
            val api = site.api.trim()
            if (site.type != 3 || !api.startsWith("csp_")) {
                // type:1 的普通接口仍按原样归一化后纳入。
                val normalized = if (api.startsWith("http", ignoreCase = true)) normalize(api) else null
                if (normalized != null) {
                    lines += CustomVideoApiLine(
                        id = "custom_${stableId(normalized)}",
                        name = site.name.ifBlank { site.key }.ifBlank { normalized.substringAfter("//").substringBefore('/') },
                        baseUrl = normalized,
                    )
                } else skipped++
                return@forEach
            }
            val jar = site.resolveJar(globalSpider)
            if (jar.isBlank()) { skipped++; return@forEach }
            val spiderSource = com.tvbox.app.spider.SpiderSource(
                api = api,
                siteKey = site.key.ifBlank { api },
                ext = site.extAsString(),
                jar = jar,
                name = site.name.ifBlank { site.key },
                searchable = site.searchable != 0,
                quickSearch = site.quickSearch != 0,
            )
            val pseudoUrl = com.tvbox.app.spider.SpiderSourceCodec.encode(spiderSource)
            lines += CustomVideoApiLine(
                id = "spider_${stableId("$api|${site.key}")}",
                name = site.name.ifBlank { site.key },
                baseUrl = pseudoUrl,
            )
        }
        val liveUrls = mutableListOf<String>()
        val liveEpgUrls = mutableListOf<String>()
        config.lives.forEach { item ->
            item["epg"]?.let { epg ->
                val text = (epg as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()
                if (text != null && (text.startsWith("http://", true) || text.startsWith("https://", true))) {
                    if (text !in liveEpgUrls) liveEpgUrls += text
                }
            }
            val url = (item["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            url?.split('#')
                ?.mapNotNull { fragment -> normalizeLiveUrl(fragment) }
                ?.forEach { normalized -> if (normalized !in liveUrls) liveUrls += normalized }
        }
        return Result(
            imported = ImportedSources(
                lines = normalizeLines(lines),
                liveUrls = liveUrls.distinct(),
                skipped = skipped,
                liveEpgUrls = liveEpgUrls,
                webTvConfigRaw = raw,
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

    private fun parseObject(root: JsonObject): Result {
        val tvboxSites = root["sites"] as? JsonArray
        if (tvboxSites != null) {
            val lines = mutableListOf<CustomVideoApiLine>()
            val liveUrls = mutableListOf<String>()
            val liveEpgUrls = mutableListOf<String>()
            var skipped = 0
            tvboxSites.forEach { element ->
                val item = element as? JsonObject ?: return@forEach
                val type = item.intOrNull("type")
                // TVBox type 0/other are crawler or shell sources which this app cannot fetch.
                val target = item.stringOrNull("api") ?: item.stringOrNull("url")
                if (type != null && type != 1L) {
                    skipped++
                    return@forEach
                }
                if (target.isNullOrBlank()) return@forEach
                val normalized = normalize(target) ?: run { skipped++; return@forEach }
                val name = (item.stringOrNull("name") ?: item.stringOrNull("key") ?: "").trim()
                    .ifBlank { normalized.substringAfter("//").substringBefore('/') }
                lines += CustomVideoApiLine(
                    id = "custom_${stableId(normalized)}",
                    name = name,
                    baseUrl = normalized,
                )
            }
            // 排除 URL 重复的源（与 TVBox/网页版导入一致，带 query 的地址按去掉 query 后比对）。
            val distinctLines = normalizeLines(lines)
            root["lives"]?.let { livesElement ->
                if (livesElement is JsonArray) {
                    livesElement.forEach { element ->
                        val item = element as? JsonObject ?: return@forEach
                        // TVBox 标准 lives 条目自带 `epg` 字段（XMLTV 地址）：此前被静默丢弃，
                        // 导入含该字段的订阅后节目单永远空白。收集后由导入流程在用户未配置时启用。
                        item.stringOrNull("epg")?.trim()
                            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                            ?.let { if (it !in liveEpgUrls) liveEpgUrls += it }
                        val url = item.stringOrNull("url") ?: return@forEach
                        // 直播订阅是文件地址：不能补尾斜杠，否则 xxx.m3u/ 必然 404。
                        url.split('#')
                            .mapNotNull { fragment -> normalizeLiveUrl(fragment) }
                            .forEach { normalized -> if (normalized !in liveUrls) liveUrls += normalized }
                    }
                }
            }
            return Result(
                imported = ImportedSources(
                    lines = distinctLines,
                    liveUrls = liveUrls.distinct(),
                    skipped = skipped,
                    liveEpgUrls = liveEpgUrls,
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
            )
        }
        return Result(
            imported = ImportedSources(lines = normalizeLines(lines), liveUrls = emptyList(), skipped = skipped),
            error = null,
        )
    }


    /**
     * 归一化配置里的**视频接口**地址：去掉 query/fragment，并补成带尾斜杠的 MacCms 目录形式。
     *
     * 注意仅用于视频接口（`sites[].api`）——直播订阅是文件地址（.m3u/.txt/.json），
     * 绝不能走这里，否则会得到 `xxx.m3u/` 这种必然 404 的地址（见 [normalizeLiveUrl]）。
     */
    private fun normalize(rawUrl: String): String? = normalizeMacCmsApiUrl(rawUrl)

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
        return Integer.toUnsignedString(baseUrl.lowercase().hashCode(), 36)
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
