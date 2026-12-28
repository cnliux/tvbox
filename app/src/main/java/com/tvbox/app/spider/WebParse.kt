package com.tvbox.app.spider

import com.tvbox.app.data.network.executeCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
 * - type 2：jar 级 jsonExtend（Json{url}）；
 * - type 3：jar 级 jsonMix（Mix{url}，聚合解析，把全部解析接口的 mixMap 交给 jar 实现）；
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
    /** ext 段原文（JSON 文本）：type 3 聚合解析需要把每个解析接口的 ext 原样下发给 jar。 */
    val ext: String = "{}",
)

/** type 3 聚合解析结果：直链或需要 WebView 继续嗅探的地址 + 头。 */
internal data class MixParseResult(
    val url: String,
    val headers: Map<String, String>,
    val needsParse: Boolean,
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

/** type 1 JSON 解析接口并行竞速的总预算：首个有效直链胜出，超时退回 WebView 嗅探。 */
private const val PARSE_JSON_RACE_BUDGET_MS = 5_000L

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
    val extText = when (val ext = obj["ext"]) {
        null -> "{}"
        is JsonObject -> ext.toString()
        is JsonPrimitive -> ext.content
        else -> ext.toString()
    }
    // type 0/1/2/3 都需要 url（type 3 的 url 是 jar 内 Mix{url} 类名后缀，type 2 是 Json{url} 后缀）；
    // type 4（superParse）没有 url，靠「全部 type 1 + 首个 type 0」竞速，见 resolveViaParses。
    if (type in setOf(0, 1, 2, 3) && url.isBlank()) return@mapNotNull null
    WebParse(name = name, type = type, url = url, flags = flags, headers = headers, click = click, ext = extText)
}

/** FongMi `Parse.mixMap()`：type 3 聚合解析下发全部解析接口的 {type, ext, url}。 */
internal fun buildMixMap(parses: List<WebParse>): LinkedHashMap<String, HashMap<String, String>> {
    val map = LinkedHashMap<String, HashMap<String, String>>()
    parses.forEach { parse ->
        if (parse.name.isBlank()) return@forEach
        map[parse.name] = hashMapOf(
            "type" to parse.type.toString(),
            "ext" to parse.ext,
            "url" to parse.url,
        )
    }
    return map
}

/**
 * 解析 jar Mix 实现返回的 JSON（FongMi `Result.fromObject` 口径）：
 * url 支持字符串与数组；parse/jx=1 表示返回的是需继续 WebView 嗅探的播放页；
 * header 只保留 UA/Referer/Cookie 白名单。
 */
internal fun parseMixParseResult(body: String?): MixParseResult? {
    if (body.isNullOrBlank()) return null
    val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
    val url = when (val element = root["url"]) {
        is JsonPrimitive -> element.content.trim()
        is JsonArray -> element
            .mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
            .lastOrNull { it.isNotBlank() }
            .orEmpty()
        else -> ""
    }
    if (url.isBlank()) return null
    val needsParse = flagEnabled(root["parse"]) || flagEnabled(root["jx"])
    // MixWeb/MixDemo 会在顶层额外返回 `ua`（如 Windows Chrome UA），需透传给后续 WebView 嗅探，
    // 否则聚合解析页（各家 jx iframe）可能因 Android UA 被拒而拿不到直链。
    val headers = parseHeaderField(root["header"]).toMutableMap()
    (root["ua"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }?.let { ua ->
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) headers["User-Agent"] = ua
    }
    return MixParseResult(
        url = url,
        headers = headers,
        needsParse = needsParse,
    )
}

private fun flagEnabled(element: JsonElement?): Boolean {
    val primitive = element as? JsonPrimitive ?: return false
    val text = primitive.content.trim()
    return text == "1" || text.equals("true", ignoreCase = true)
}

/**
 * FongMi `VodConfig.getParses(type, flag)`：先按 type 过滤，若存在 flag 命中项则只留命中项，
 * 否则回退到该 type 的全部（避免 flag 拼写差异导致无解析接口可用）。
 */
internal fun filterParsesByFlag(parses: List<WebParse>, type: Int, flag: String): List<WebParse> {
    val ofType = parses.filter { it.type == type }
    val candidates = buildList {
        if (flag.isNotBlank()) add(flag)
        addAll(com.tvbox.app.data.network.SubscriptionNetworkOverrides.currentFlags())
    }
    if (candidates.isEmpty()) return ofType
    val matched = ofType.filter { parse ->
        parse.flags.any { expected ->
            candidates.any { candidate -> expected.equals(candidate, ignoreCase = true) || candidate.contains(expected, ignoreCase = true) }
        }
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

/**
 * FongMi `Parse.extUrl()`：ext 非空且 url 带 query 时追加 `cat_ext=<base64url(ext)>`，
 * type 2 扩展解析会把这些地址组成的清单交给 jar 自行挑选。
 */
internal fun parseExtUrl(parse: WebParse): String {
    val url = parse.url
    val extText = parse.ext
    if (extText.isBlank() || extText == "{}") return url
    val index = url.indexOf('?')
    if (index < 0) return url
    val encoded = android.util.Base64.encodeToString(
        extText.toByteArray(Charsets.UTF_8),
        android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE,
    )
    return url.substring(0, index + 1) + "cat_ext=" + encoded + "&" + url.substring(index + 1)
}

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

    @Volatile
    private var userParses: List<WebParse> = emptyList()

    fun install(items: List<WebParse>) {
        parses = items
    }

    fun installFrom(rawJson: String) {
        val items = rawJson.takeIf { it.isNotBlank() }
            ?.let { WebTvConfig.parse(it)?.parses?.mapNotNull { element -> element as? JsonObject } }
            .orEmpty()
        install(parseWebParses(items))
    }

    /**
     * 安装用户自定义解析接口（来自 AppSettings.customParseLines）。
     * 与 webtv 订阅自带 parses 叠加：订阅解析组优先，用户接口作为兜底追加在后。
     */
    fun installUser(items: List<WebParse>) {
        userParses = items
    }

    /** 解析接口全部清单 = 订阅自带 parses + 用户自定义 parses（用户项兜底在后）。 */
    fun current(): List<WebParse> = parses + userParses

    fun clear() {
        parses = emptyList()
        userParses = emptyList()
    }
}

/**
 * 解析接口全部清单的组成：订阅自带 parses + 用户自定义 parses（用户项兜底在后）。
 *
 * 在 g:\git\tvbox 的 [com.tvbox.app.ui.TvBoxViewModel.applySourceSettings] 中，
 * 用户自定义 [com.tvbox.app.domain.CustomParseLine] 会被转换成运行时 [WebParse] 后安装。
 */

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

    // type 3 聚合解析（jar 内 Mix{url}）：对齐 FongMi——配置里解析组首位通常是聚合解析，
    // 非 json:/parse: 指令时先尝试，返回空/失败再回落到 type 1 JSON 与 type 0 WebView 嗅探。
    val mixTargets = when {
        directive.startsWith("json:", ignoreCase = true) -> emptyList()
        directive.startsWith("parse:", ignoreCase = true) ->
            selectParse(all, flag, directive)?.takeIf { it.type == 3 }?.let(::listOf).orEmpty()
        else -> filterParsesByFlag(all, 3, flag)
    }
    if (mixTargets.isNotEmpty()) {
        val mixResolution = withTimeoutOrNull(PARSE_BUDGET_MS) {
            resolveViaMixParses(mixTargets, flag, webUrl, headers, all)
        }
        if (mixResolution != null) return@withContext mixResolution
    }

    // type 2（jar 级 Json{key} 扩展解析）：把 type 1 接口的 extUrl 清单交给 jar 实现。
    val jsonExtTargets = when {
        directive.startsWith("json:", ignoreCase = true) -> emptyList()
        directive.startsWith("parse:", ignoreCase = true) ->
            selectParse(all, flag, directive)?.takeIf { it.type == 2 }?.let(::listOf).orEmpty()
        else -> filterParsesByFlag(all, 2, flag)
    }
    if (jsonExtTargets.isNotEmpty()) {
        val jxs = LinkedHashMap<String, String>()
        all.filter { it.type == 1 && it.name.isNotBlank() }
            .forEach { jxs[it.name] = parseExtUrl(it) }
        val extResolution = withTimeoutOrNull(PARSE_BUDGET_MS) {
            for (parse in jsonExtTargets) {
                val key = parse.url.trim()
                if (key.isEmpty()) continue
                val raw = SpiderRuntime.jsonExt(key, jxs, webUrl) ?: continue
                val parsed = parseMixParseResult(raw)
                if (parsed == null) {
                    com.tvbox.app.util.TLog.w("ParseRegistry") { "JSON 扩展解析无有效结果 ${parse.name}" }
                    continue
                }
                val resolvedHeaders = parsed.headers.ifEmpty { parse.headers.ifEmpty { headers } }
                if (parsed.needsParse) {
                    return@withTimeoutOrNull ParseResolution(
                        direct = null,
                        sniffUrl = parsed.url,
                        sniffHeaders = resolvedHeaders,
                        click = parse.click,
                    )
                }
                return@withTimeoutOrNull ParseResolution(
                    direct = ParseHit(parsed.url, resolvedHeaders),
                    sniffUrl = webUrl,
                    sniffHeaders = headers,
                    click = parse.click,
                )
            }
            null
        }
        if (extResolution != null) return@withContext extResolution
    }

    val selected = selectParse(all, flag, parseDirective)
    if (selected != null) {
        val candidates = if (parseDirective.startsWith("parse:", ignoreCase = true) ||
            parseDirective.startsWith("json:", ignoreCase = true)
        ) {
            listOf(selected)
        } else {
            // 对齐 superParse：所有 JSON 接口并行竞速，首个有效直链胜出。
            buildList {
                add(selected)
                filterParsesByFlag(all, 1, flag).forEach { if (it !== selected) add(it) }
            }
        }
        val client = com.tvbox.app.data.network.HttpClients.content
        // 多接口并行竞速套总预算：超时退回 WebView 嗅探，不阻塞播放流程。
        val hit = withTimeoutOrNull(PARSE_JSON_RACE_BUDGET_MS) {
            raceJsonParses(client, candidates.filter { it.type == 1 }, webUrl, headers)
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

/**
 * 并行请求全部 type 1 JSON 解析接口：首个返回有效直链的接口胜出，其余请求立即取消。
 * 单个接口失败/超时不影响其它接口；全部失败返回 null 交给后续兜底。
 */
private suspend fun raceJsonParses(
    client: okhttp3.OkHttpClient,
    candidates: List<WebParse>,
    webUrl: String,
    headers: Map<String, String>,
): Pair<WebParse, ParseHit>? {
    if (candidates.isEmpty()) return null
    if (candidates.size == 1) {
        val parse = candidates[0]
        return fetchJsonParse(client, parse, webUrl, headers)?.let { parse to it }
    }
    return coroutineScope {
        val result = CompletableDeferred<Pair<WebParse, ParseHit>?>()
        val jobs = candidates.map { parse ->
            launch {
                val parsed = fetchJsonParse(client, parse, webUrl, headers)
                if (parsed != null) result.complete(parse to parsed)
            }
        }
        launch {
            jobs.joinAll()
            result.complete(null)
        }
        val hit = result.await()
        jobs.forEach { it.cancel() }
        hit
    }
}

/** 请求单个 type 1 JSON 解析接口并解析直链；非直链/失败返回 null。 */
private suspend fun fetchJsonParse(
    client: okhttp3.OkHttpClient,
    parse: WebParse,
    webUrl: String,
    headers: Map<String, String>,
): ParseHit? = runCatching {
    val request = okhttp3.Request.Builder()
        .url(parseProxyUrl(parse, webUrl))
        .get()
        .apply {
            (headers + parse.headers).forEach { (key, value) -> header(key, value) }
        }
        .build()
    client.executeCancellable(request).use { response ->
        parseJsonApiResponse(response.body.string())
    }
}.onFailure { error ->
    if (error is CancellationException) throw error
    com.tvbox.app.util.TLog.w("ParseRegistry") { "JSON 解析接口失败 ${parse.name}: ${error.message}" }
}.getOrNull()?.takeIf { it.url.isNotBlank() && isDirectPlayableUrl(it.url) }

/** 依次调用 type 3 聚合解析（jar Mix 实现）；首个产出有效 url 的结果生效。 */
private fun resolveViaMixParses(
    targets: List<WebParse>,
    flag: String,
    webUrl: String,
    headers: Map<String, String>,
    all: List<WebParse>,
): ParseResolution? {
    val jxs = buildMixMap(all)
    for (parse in targets) {
        val key = parse.url.trim()
        if (key.isBlank()) continue
        val raw = SpiderRuntime.jsonExtMix(flag, key, parse.name, jxs, webUrl) ?: continue
        val parsed = parseMixParseResult(raw)
        if (parsed == null) {
            com.tvbox.app.util.TLog.w("ParseRegistry") { "聚合解析接口无有效结果 ${parse.name}" }
            continue
        }
        val baseHeaders = parse.headers.ifEmpty { headers }
        val resolvedHeaders = parsed.headers.ifEmpty { baseHeaders }
        if (parsed.needsParse) {
            return ParseResolution(
                direct = null,
                sniffUrl = parsed.url,
                sniffHeaders = resolvedHeaders,
                click = parse.click,
            )
        }
        return ParseResolution(
            direct = ParseHit(parsed.url, resolvedHeaders),
            sniffUrl = webUrl,
            sniffHeaders = headers,
            click = parse.click,
        )
    }
    return null
}
