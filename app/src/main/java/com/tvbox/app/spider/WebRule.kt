package com.tvbox.app.spider

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLDecoder
import java.util.regex.Pattern

/**
 * config.json 顶层 `rules[]` 的嗅探规则模型（对齐 FongMi `bean.Rule` / `Sniffer.getRule`）。
 *
 * - `hosts`：命中的域名列表（支持 contains 与正则整串匹配，同时匹配 `?url=` 参数里的域名）；
 * - `regex`：额外视作视频地址的 URL 匹配项（contains 或正则 find）；
 * - `exclude`：命中后直接排除的视频地址匹配项；
 * - `script` / `click`：命中域名页面加载完成后注入的点击/取链脚本。
 */
internal data class WebRule(
    val name: String = "",
    val hosts: List<String> = emptyList(),
    val regex: List<String> = emptyList(),
    val script: List<String> = emptyList(),
    val click: List<String> = emptyList(),
    val exclude: List<String> = emptyList(),
)

internal enum class RuleVideoDecision { MATCH, EXCLUDE, NONE }

/** 把 config.json 的 rules 段转成强类型列表；全空规则丢弃，缺失/非法字段按空处理。 */
internal fun parseWebRules(items: List<JsonObject>): List<WebRule> = items.mapNotNull { obj ->
    val rule = WebRule(
        name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty(),
        hosts = obj.stringList("hosts"),
        regex = obj.stringList("regex"),
        script = obj.stringList("script"),
        click = obj.stringList("click"),
        exclude = obj.stringList("exclude"),
    )
    if (rule.hosts.isEmpty() && rule.regex.isEmpty() && rule.script.isEmpty() &&
        rule.click.isEmpty() && rule.exclude.isEmpty()
    ) {
        null
    } else {
        rule
    }
}

private fun JsonObject.stringList(key: String): List<String> {
    val array = this[key] as? JsonArray ?: return emptyList()
    return array.mapNotNull { element ->
        (element as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * 预先编译规则正则的运行时集合。
 * 嗅探拦截回调按每个请求调用，编译结果需复用，避免逐请求编译 Pattern 拖慢 WebView。
 */
internal class WebRuleSet(rules: List<WebRule>) {

    private data class Compiled(
        val rule: WebRule,
        val regexPatterns: List<Pattern>,
        val excludePatterns: List<Pattern>,
        val hostPatterns: List<Pattern>,
    )

    private val compiled: List<Compiled> = rules.map { rule -> compiled(rule) }

    fun isEmpty(): Boolean = compiled.isEmpty()

    /** 按 URL 命中规则：先取 URL 主机名，再取 `url` 查询参数里的主机名，与 FongMi 口径一致。 */
    fun find(url: String): WebRule? = findCompiled(url)?.rule

    /** 规则命中的页面注入脚本（FongMi `Rule.script`，直接执行的 JS 片段）。 */
    fun scriptsFor(url: String): List<String> {
        val rule = find(url) ?: return emptyList()
        return rule.script
    }

    /** 规则命中的点击目标（FongMi `Rule.click`：CSS 选择器列表，需要由 WebView 点击而不是当 JS 执行）。 */
    fun clickSelectorsFor(url: String): List<String> {
        val rule = find(url) ?: return emptyList()
        return rule.click
    }

    /** 规则对视频 URL 的判定：排除优先，其次显式匹配；无规则或未命中返回 [RuleVideoDecision.NONE]。 */
    fun videoDecision(url: String): RuleVideoDecision {
        val rule = findCompiled(url) ?: return RuleVideoDecision.NONE
        if (rule.rule.exclude.any { url.contains(it) }) return RuleVideoDecision.EXCLUDE
        if (rule.excludePatterns.any { it.matcher(url).find() }) return RuleVideoDecision.EXCLUDE
        if (rule.rule.regex.any { url.contains(it) }) return RuleVideoDecision.MATCH
        if (rule.regexPatterns.any { it.matcher(url).find() }) return RuleVideoDecision.MATCH
        return RuleVideoDecision.NONE
    }

    private fun findCompiled(url: String): Compiled? {
        if (compiled.isEmpty()) return null
        val hosts = buildList {
            sniffHost(url)?.let(::add)
            queryParam(url, "url")?.let(::sniffHost)?.let(::add)
        }
        if (hosts.isEmpty()) return null
        val joined = hosts.joinToString(",")
        return compiled.firstOrNull { item ->
            item.rule.hosts.any { host ->
                joined.contains(host) || item.hostPatterns.any { pattern ->
                    pattern.pattern() == host && pattern.matcher(joined).matches()
                }
            }
        }
    }

    private fun compiled(rule: WebRule): Compiled = Compiled(
        rule = rule,
        regexPatterns = compilePatterns(rule.regex),
        excludePatterns = compilePatterns(rule.exclude),
        hostPatterns = compilePatterns(rule.hosts),
    )

    private fun compilePatterns(expressions: List<String>): List<Pattern> = expressions.mapNotNull { expression ->
        runCatching { Pattern.compile(expression) }.getOrNull()
    }
}

/** 取 URL 主机名（不依赖 android.net.Uri，便于 JVM 单测）。 */
internal fun sniffHost(url: String): String? {
    val trimmed = url.trim()
    val schemeIndex = trimmed.indexOf("://")
    if (schemeIndex <= 0) return null
    val authority = trimmed.substring(schemeIndex + 3)
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    val hostPort = authority.substringAfterLast('@')
    if (hostPort.isEmpty()) return null
    val host = if (hostPort.startsWith("[")) {
        hostPort.substringAfter('[').substringBefore(']')
    } else {
        hostPort.substringBefore(':')
    }
    return host.takeIf { it.isNotBlank() && !it.contains(' ') }
}

private fun queryParam(url: String, name: String): String? {
    val query = url.substringAfter('?', "").substringBefore('#')
    if (query.isEmpty()) return null
    for (pair in query.split('&')) {
        val rawKey = pair.substringBefore('=')
        val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
        if (key != name) continue
        val rawValue = pair.substringAfter('=', "")
        return runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue)
    }
    return null
}

/**
 * 进程级规则注册表：与 [ParseRegistry] 同生命周期语义，来源为最近一次导入的 webtv config.json，
 * 由 Application.onCreate 与导入流程安装。
 */
internal object WebRuleRegistry {

    @Volatile
    private var set: WebRuleSet = WebRuleSet(emptyList())

    fun install(rules: List<WebRule>) {
        set = WebRuleSet(rules)
    }

    fun installFrom(rawJson: String) {
        val rules = rawJson.takeIf { it.isNotBlank() }
            ?.let { WebTvConfig.parse(it)?.rules?.mapNotNull { element -> element as? JsonObject } }
            .orEmpty()
        install(parseWebRules(rules))
    }

    fun snapshot(): WebRuleSet = set

    fun clear() {
        set = WebRuleSet(emptyList())
    }
}
