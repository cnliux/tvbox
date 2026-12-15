package com.tvbox.app.spider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * webtv/FongMi config.json 顶层 `parses[]`（解析接口组）的强类型模型。
 *
 * FongMi `Parse` 语义（见 ParseJob / VodConfig.getParses）：
 * - type 0：WebView 打开 `url + 播放页`，靠拦截拿直链；
 * - type 1：JSON 接口，GET `url + 播放页` 返回 `{"url":..,"header":..}` 或 `{"data":{"url":..}}`；
 * - type 2/3：jar 级 jsonExtend/jsonMix（本项目 spider jar 契约未提供入口，归为"不消费"）；
 * - type 4：superParse（聚合所有 JSON + WebView 竞速，等价于 type 1 全部 + type 0 首个）。
 *
 * `ext.flag` 决定该解析接口适用于哪些播放源（ vod_play_from 里的 flag ）；空表示通用。
 * `ext.header` 只在白名单内（UA/Referer/Cookie）下发给解析接口，避免 Host 等头破坏请求。
 */
internal data class WebParse(
    val name: String = "",
    val type: Int = 0,
    val url: String = "",
    val flags: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val click: String = "",
)

/** JSON 解析接口返回的直链 + 可随播放下发的头。 */
internal data class ParseHit(val url: String, val headers: Map<String, String>)

/** 全局解析结果：直链命中优先；否则给出改写后的嗅探地址 + 点击脚本。 */
internal data class ParseResolution(
    val direct: ParseHit?,
    val sniffUrl: String,
    val sniffHeaders: Map<String, String>,
    val click: String,
)

private val PARSE_HEADER_ALLOWED = setOf("user-agent", "ua", "referer", "cookie")

/** 多解析接口串行尝试的总预算（对齐 FongMi Constant.TIMEOUT_PARSE_DEF 量级）。 */
private const val PARSE_BUDGET_MS = 8_000L

/**
 * 把 config.json 的 parses 段转成强类型列表。type 兼容数字与数字字符串
 * （对齐 FongMi ParseTypeAdapter：非数字/缺失 → 0），url 里的 `\/` 还原为 `/`。
 */
internal fun parseWebParses(items: List<JsonObject>): List<WebParse> = items.mapNotNull { obj ->
    val type = when (val element = obj["type"]) {
        is JsonPrimitive -> element.intOrNull ?: element.content.trim().toIntOrNull() ?: 0
        else -> 0
    }
    val url = (obj["url"] as? JsonPrimitive)?.content?.trim().orEmpty().replace("\\/", "/")
    val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
    val click = (obj["click"] as? JsonPrimitive)?.content?.trim().orEmpty()
    val ext = obj["ext"] as? JsonObject
    val flags = (ext?.get("flag") as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotBlank) }
        .orEmpty()
    val headers = LinkedHashMap<String, String>()
    (ext?.get("header") as? JsonObject)?.forEach { (key, value) ->
        val text = (value as? JsonPrimitive)?.content?.trim().takeUnless { it.isNullOrBlank() } ?: return@forEach
        val lower = key.trim().lowercase()
        if (lower !in PARSE_HEADER_ALLOWED) return@forEach
        // `ua` 是 User-Agent 的别名：两者同时出现时保留显式 User-Agent，
        // 不让 JSON 键顺序决定谁覆盖谁。
        if (lower == "ua" && headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) return@forEach
        headers[if (lower == "ua") "User-Agent" else key.trim()] = text
    }
    // type 0 必须有 url，type 1 必须有 url，其余类型当前运行时不消费。
    if (type in setOf(0, 1) && url.isBlank()) return@mapNotNull null
    WebParse(name = name, type = type, url = url, flags = flags, headers = headers, click = click)
}

/**
 * FongMi `VodConfig.getParses(type, flag)`：先按 type 过滤，若存在 flag 命中项则只留命中项，
 * 否则回退到该 type 的全部（避免 flag 拼写差异导致无解析接口可用）。
 */
internal fun filterParsesByFlag(parses: List<WebParse>, type: Int, flag: String): List<WebParse> {
    val ofType = parses.filter { it.type == type }
    if (flag.isBlank()) return ofType
    val matched = ofType.filter { parse ->
        parse.flags.any { it.equals(flag, ignoreCase = true) || flag.contains(it, ignoreCase = true) }
    }
    return matched.ifEmpty { ofType }
}

/** FongMi `ParseJob.setParse`：playUrl 的 `json:`/`parse:` 前缀优先级最高，其次按 flag 选第一个。 */
internal fun selectParse(parses: List<WebParse>, flag: String, playUrl: String): WebParse? {
    val directive = playUrl.trim()
    if (directive.startsWith("json:", ignoreCase = true)) {
        return WebParse(type = 1, url = directive.substring(5).trim())
    }
    if (directive.startsWith("parse:", ignoreCase = true)) {
        val name = directive.substring(6).trim()
        return parses.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
    if (parses.isEmpty()) return null
    // 聚合/超解析（type 3/4）没有对应运行时入口，按 flag 退到可用的 type 1 → type 0。
    return filterParsesByFlag(parses, 1, flag).firstOrNull()
        ?: filterParsesByFlag(parses, 0, flag).firstOrNull()
}

/** 解析接口 GET 地址：`parse.url + 播放页`（对齐 FongMi ParseJob.jsonParse / startWeb）。 */
internal fun parseProxyUrl(parse: WebParse, webUrl: String): String =
    parse.url.trimEnd() + webUrl.trim()

/** JSON 解析响应 → 直链 + 头（对齐 FongMi ParseJob.jsonParse / getHeader）。 */
internal fun parseJsonApiResponse(body: String): ParseHit? {
    val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
    val data = root["data"] as? JsonObject
    val url = (root["url"] as? JsonPrimitive)?.content?.trim()
        ?: (data?.get("url") as? JsonPrimitive)?.content?.trim().orEmpty()
    if (url.isBlank()) return null
    return ParseHit(url = url, headers = parseHeaderField(root["header"]))
}

/**
 * 进程级解析接口组注册表。只保留内存态：来源为最近一次导入的 webtv config.json，
 * 由 Application.onCreate 与导入流程安装，避免污染 AppSettings 迁移链。
 */
internal object ParseRegistry {
    @Volatile
    private var parses: List<WebParse> = emptyList()

    fun install(items: List<WebParse>) {
        parses = items
    }

    fun installFrom(rawJson: String) {
        val items = rawJson.takeIf { it.isNotBlank() }
            ?.let { WebTvConfig.parse(it)?.parses }
            .orEmpty()
        install(parseWebParses(items))
    }

    fun current(): List<WebParse> = parses

    fun clear() {
        parses = emptyList()
    }
}

/**
 * 播放页的解析策略（在 WebView 嗅探前调用）：
 * 1. 按 flag 选中的 JSON 接口全部尝试（type 1 / superParse 的 JSON 部分）；
 * 2. 任一返回 >40 字符的直链即命中；
 * 3. 否则退到 WebView：有 type 0 接口时嗅探 `parse.url + 播放页`，否则嗅探原页面。
 *
 * 网络调用留在 IO 线程；无全局解析接口时零开销返回，行为与补齐前完全一致。
 */
internal suspend fun resolveViaParses(
    webUrl: String,
    flag: String,
    headers: Map<String, String>,
    parseDirective: String = "",
): ParseResolution = withContext(Dispatchers.IO) {
    val all = ParseRegistry.current()
    // playUrl 是普通 URL 前缀时，它本身就是 FongMi 口径下的 type-0 解析页
    // （Parse.get(0, result.playUrl)），sniffTarget 已拼好，不再叠加全局 parses。
    val directive = parseDirective.trim()
    val isProxyPrefix = directive.isNotBlank() &&
        !directive.startsWith("json:", ignoreCase = true) &&
        !directive.startsWith("parse:", ignoreCase = true)
    if (isProxyPrefix || (all.isEmpty() && directive.isBlank())) {
        return@withContext ParseResolution(null, webUrl, headers, "")
    }

    val selected = selectParse(all, flag, parseDirective)
    if (selected != null) {
        val candidates = if (parseDirective.startsWith("parse:", ignoreCase = true) ||
            parseDirective.startsWith("json:", ignoreCase = true)
        ) {
            listOf(selected)
        } else {
            // 对齐 superParse：所有 JSON 接口竞速（这里顺序尝试，首个成功即止，预算整体受调用方控制）。
            buildList {
                add(selected)
                filterParsesByFlag(all, 1, flag).forEach { if (it !== selected) add(it) }
            }
        }
        val client = com.tvbox.app.data.network.HttpClients.content
        // 多接口串行尝试套总预算：超时退回 WebView 嗅探，不阻塞播放流程。
        val hit = withTimeoutOrNull(PARSE_BUDGET_MS) {
            for (parse in candidates) {
                if (parse.type != 1) continue
                val parsed = runCatching {
                    val request = okhttp3.Request.Builder()
                        .url(parseProxyUrl(parse, webUrl))
                        .get()
                        .apply {
                            (headers + parse.headers).forEach { (key, value) -> header(key, value) }
                        }
                        .build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        response.body?.string()?.let(::parseJsonApiResponse)
                    }
                }.onFailure { com.tvbox.app.util.TLog.w("ParseRegistry") { "JSON 解析接口失败 ${parse.name}: ${it.message}" } }
                    .getOrNull()
                if (parsed != null && parsed.url.length > 40 && isDirectPlayableUrl(parsed.url)) {
                    return@withTimeoutOrNull parse to parsed
                }
            }
            null
        }
        if (hit != null) {
            val (parse, parsed) = hit
            return@withContext ParseResolution(
                direct = ParseHit(parsed.url, headers + parsed.headers),
                sniffUrl = webUrl,
                sniffHeaders = headers,
                click = parse.click,
            )
        }
    }

    // WebView 兜底：有 type 0 接口就用它的代理页，否则用原始播放页。
    val webParse = if (selected?.type == 0) selected else filterParsesByFlag(all, 0, flag).firstOrNull()
    if (webParse != null) {
        ParseResolution(
            direct = null,
            sniffUrl = parseProxyUrl(webParse, webUrl),
            sniffHeaders = headers + webParse.headers,
            click = webParse.click,
        )
    } else {
        ParseResolution(null, webUrl, headers, "")
    }
}
