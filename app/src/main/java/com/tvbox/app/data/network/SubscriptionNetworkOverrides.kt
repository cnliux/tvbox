package com.tvbox.app.data.network

import com.tvbox.app.spider.WebTvConfig
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * FongMi/VodConfig 顶层高级网络段的统一消费入口（对齐 资料/fongmi-TV/config.md）：
 * - `doh[]`（Doh: name/url/ips）→ [ParallelDns] DoH 模板，默认 FALLBACK 档（系统失败才问 DoH）
 * - `hosts[]`（string[] "主机=IP" 或对象）→ DNS 静态覆盖
 * - `proxy[]`（Proxy: name/hosts/urls）→ 按 host 选 HTTP/SOCKS 代理
 * - `headers[]`（Header: host/header）→ 按 host 注入 HTTP 头
 * - `ads[]` → 拦截广告主机名
 * - `rules[]` / `flags[]` → 由 WebRuleRegistry / ParseRegistry 消费，这里仅提供展开后的对象
 *
 * 无订阅配置时所有覆盖为空，DNS/代理/拦截器保持与接线前一致。
 */
object SubscriptionNetworkOverrides {

    /** OkHttp Dns 桥：替换 delegate 即完成 policy 生效与 DNS 缓存刷新。 */
    object DnsBridge : Dns {
        @Volatile
        private var delegate: Dns = ParallelDns(NetworkPolicies.default)

        override fun lookup(hostname: String): List<java.net.InetAddress> = delegate.lookup(hostname)

        internal fun install(policy: NetworkPolicy) {
            delegate = ParallelDns(policy)
        }

        internal fun clear() {
            delegate = ParallelDns(NetworkPolicies.default)
        }
    }

    /** 按订阅 proxy[] 动态选路；未命中时回落系统默认 ProxySelector。 */
    object ProxyBridge : ProxySelector() {
        @Volatile
        private var rules: List<ProxyRule> = emptyList()

        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host?.lowercase().orEmpty()
            if (host.isNotEmpty()) {
                val match = rules.firstOrNull { it.matches(host) }?.proxy
                if (match != null) return listOf(match)
            }
            return runCatching { ProxySelector.getDefault()?.select(uri) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: listOf(Proxy.NO_PROXY)
        }

        override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: IOException?) = Unit

        internal fun install(rules: List<ProxyRule>) {
            this.rules = rules
        }
    }

    /** 广告拦截 + 按 host 注入订阅 headers[]。 */
    object RequestInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val host = request.url.host.lowercase()
            if (isAdHost(host)) {
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(204)
                    .message("Blocked by subscription ads")
                    .body("".toResponseBody(null))
                    .build()
            }
            val extra = headersFor(host)
            val finalRequest = if (extra.isEmpty()) {
                request
            } else {
                request.newBuilder().apply {
                    extra.forEach { (key, value) -> header(key, value) }
                }.build()
            }
            return chain.proceed(finalRequest)
        }
    }

    internal data class ProxyRule(val hosts: List<String>, val proxy: Proxy) {
        fun matches(host: String): Boolean = hosts.any { pattern -> hostMatches(host, pattern) }
    }

    @Volatile
    private var adHosts: Set<String> = emptySet()

    @Volatile
    private var hostHeaders: Map<String, Map<String, String>> = emptyMap()

    @Volatile
    private var flags: List<String> = emptyList()

    /** 是否已按当前订阅安装过网络覆盖：设置页「网络诊断」据此区分「未配置」与「配置后清空」。 */
    @Volatile
    private var installed: Boolean = false

    /** 用户 DoH 偏好（对齐 FongMi 设置页的 DoH 选择）：subscription / system / prefer。 */
    @Volatile
    private var dohPreference: String = "subscription"

    /** 订阅 doh 段是否被用户强制关闭（system 档）：jar 网络与主网络同时生效。 */
    fun isDohSuppressed(): Boolean = dohPreference.equals("system", ignoreCase = true)

    /** 设置页修改后调用；下一次 [install] 生效（同时决定 jar 网络是否注入 DoH）。 */
    fun setDohPreference(mode: String) {
        dohPreference = mode.trim().lowercase()
    }

    /** 有效 DoH 档位：system→OFF；无模板→OFF；prefer→PREFER；其余按订阅 FALLBACK。 */
    private fun resolveDohMode(templates: List<String>): DohMode = when {
        dohPreference.equals("system", ignoreCase = true) -> DohMode.OFF
        templates.isEmpty() -> DohMode.OFF
        dohPreference.equals("prefer", ignoreCase = true) -> DohMode.PREFER
        else -> DohMode.FALLBACK
    }

    @Volatile
    private var expandedRules: List<JsonObject> = emptyList()

    @Volatile
    private var expandedParses: List<JsonObject> = emptyList()

    /** 最近一次 [install] 解析出的 DoH 模板（含内置兜底），供设置页「网络诊断」展示。 */
    @Volatile
    private var dohTemplatesCache: List<String> = emptyList()

    /**
     * 供 catvod 网络栈（jar 站点）注入的 hosts 覆盖，形如 `host=ip`。
     * 对齐 FongMi `BaseConfig.setHosts` → `OkHttp.dns().addAll(hosts)`：
     * 订阅 hosts 必须同时作用于 jar 抓取，否则只有 App 主网络生效。
     */
    @Volatile
    private var hostLines: List<String> = emptyList()

    /** 供 catvod `OkProxySelector` 注入的代理规则（与主网络 [ProxyBridge] 同源）。 */
    @Volatile
    private var catvodProxies: List<com.github.catvod.bean.Proxy> = emptyList()

    /** 供 ParseRegistry 消费的全域平台旗标（FongMi flags[]）。 */
    fun currentFlags(): List<String> = flags

    /** 当前订阅是否安装过网络覆盖（诊断用）。 */
    fun isInstalled(): Boolean = installed

    /** 订阅 `ads[]` 归一化后的广告主机规则数（诊断用）。 */
    fun currentAdHostCount(): Int = adHosts.size

    /** 展开外部 URL 后的 rules[]（供 WebRuleRegistry）。 */
    fun currentRules(): List<JsonObject> = expandedRules

    /** 展开外部 URL 后的 parses[]（供 ParseRegistry）。 */
    fun currentParses(): List<JsonObject> = expandedParses

    /** jar 网络 DNS 覆盖（FongMi `hosts[]` 口径：`原主机=目标主机或IP`）。 */
    fun currentHostLines(): List<String> = hostLines

    /** jar 网络代理规则（FongMi `proxy[]` 口径：name/hosts/urls 对象）。 */
    fun currentCatvodProxies(): List<com.github.catvod.bean.Proxy> = catvodProxies

    /** 当前生效的 DoH 模板（诊断用；用户 `dohMode=system` 时不代表真的会用）。 */
    fun currentDohTemplates(): List<String> = dohTemplatesCache

    /** 当前 DoH 档位偏好：subscription / system / prefer。 */
    fun currentDohPreference(): String = dohPreference

    /** 按 host 注入的请求头规则数（诊断用）。 */
    fun currentHeaderRuleCount(): Int = hostHeaders.size

    fun isAdHost(host: String): Boolean {
        val lower = host.lowercase().trimEnd('.')
        if (lower.isEmpty() || adHosts.isEmpty()) return false
        return adHosts.any { pattern -> hostMatches(lower, pattern) }
    }

    /** 同步判断完整 URL 是否被 ads[] 拦截（供 WebView 嗅探等非 OkHttp 链路使用）。 */
    fun isAdUrl(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull() ?: return false
        return isAdHost(host)
    }

    fun headersFor(host: String): Map<String, String> {
        val lower = host.lowercase().trimEnd('.')
        if (lower.isEmpty() || hostHeaders.isEmpty()) return emptyMap()
        return hostHeaders.entries.firstOrNull { (pattern, _) -> hostMatches(lower, pattern) }?.value.orEmpty()
    }

    /**
     * 安装当前订阅的网络覆盖。外部 JSON 数组地址通过 [fetchExternal] 获取；
     * 默认独立短超时客户端，避免递归经过本覆盖链。
     */
    fun install(
        config: WebTvConfig,
        fetchExternal: (String) -> String? = DEFAULT_FETCH_EXTERNAL,
    ) {
        val rules = expand(config.rules, fetchExternal)
        val parses = expand(config.parses, fetchExternal)
        val dohObjects = expand(config.doh, fetchExternal)
        val proxyObjects = expand(config.proxy, fetchExternal)
        val headerObjects = expand(config.headers, fetchExternal)
        val hostsMap = parseHosts(config.hosts)

        val dohTemplates = mutableListOf<String>()
        dohObjects.forEach { obj ->
            stringField(obj, "url")?.let { url ->
                if (url.startsWith("https://", true)) dohTemplates += url
            }
        }
        val policy = if (dohTemplates.isEmpty() && hostsMap.isEmpty()) {
            NetworkPolicies.default
        } else {
            NetworkPolicy(
                dohMode = resolveDohMode(dohTemplates),
                dohTemplates = dohTemplates.distinct().ifEmpty { ParallelDnsDefaults.DOH_TEMPLATES },
                dohHosts = hostsMap,
            )
        }
        DnsBridge.install(policy)
        ProxyBridge.install(parseProxyRules(proxyObjects))
        dohTemplatesCache = dohTemplates.distinct()
        // jar 网络（占流量绝大多数）此前完全吃不到订阅 hosts/proxy：
        // 这里与主网络同源生成，由 SpiderRuntime.applyNetworkConfig 注入 catvod OkHttp。
        hostLines = hostsMap.flatMap { (host, ips) -> ips.map { ip -> "$host=$ip" } }
        catvodProxies = buildCatvodProxies(proxyObjects)
        hostHeaders = parseHeaderRules(headerObjects)
        adHosts = config.ads.mapNotNull { normalizePattern(it) }.toSet()
        flags = config.flags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        expandedRules = rules
        expandedParses = parses
        installed = true
    }

    fun clear() {
        DnsBridge.clear()
        ProxyBridge.install(emptyList())
        hostLines = emptyList()
        catvodProxies = emptyList()
        dohTemplatesCache = emptyList()
        hostHeaders = emptyMap()
        adHosts = emptySet()
        flags = emptyList()
        expandedRules = emptyList()
        expandedParses = emptyList()
        installed = false
    }

    /** FongMi host 匹配口径：支持 `||domain^` 与通配 `*domain`；不做子串/正则匹配，避免过宽命中与 ReDoS。 */
    internal fun hostMatches(host: String, rawPattern: String): Boolean {
        val pattern = normalizePattern(rawPattern) ?: return false
        if (host == pattern || host.endsWith(".$pattern")) return true
        if (pattern.startsWith("*")) {
            val suffix = pattern.removePrefix("*")
            if (suffix.isNotEmpty() && (host == suffix || host.endsWith(".$suffix"))) return true
        }
        return false
    }

    private fun normalizePattern(raw: String): String? {
        var p = raw.trim().lowercase()
        if (p.isEmpty()) return null
        if (p.startsWith("||")) p = p.removePrefix("||")
        p = p.trimEnd('^')
        return p.takeIf { it.isNotEmpty() }
    }

    /** FongMi hosts[]：`"host=ip"` / `"host ip"` / `{host, ip|ips}`，返回小写主机→IP 列表。 */
    private fun parseHosts(items: List<JsonElement>): Map<String, List<String>> {
        val out = mutableMapOf<String, List<String>>()
        items.forEach { element ->
            when (element) {
                is JsonPrimitive -> {
                    val text = element.content.trim().ifBlank { return@forEach }
                    val parts = text.split('=', ' ', '\t').map { it.trim() }.filter { it.isNotEmpty() }
                    if (parts.size >= 2) {
                        val host = normalizePattern(parts[0]) ?: return@forEach
                        val ips = parts.drop(1).filter { isValidIp(it) }
                        if (ips.isNotEmpty()) out[host] = (out[host].orEmpty() + ips).distinct()
                    }
                }
                is JsonObject -> {
                    val hostList = stringList(element, "host").ifEmpty { stringList(element, "hosts") }
                        .ifEmpty { listOfNotNull(stringField(element, "name")) }
                    val ips = stringList(element, "ips").ifEmpty { stringList(element, "ip") }
                        .ifEmpty { listOfNotNull(stringField(element, "value")) }
                        .filter { isValidIp(it) }
                    if (ips.isNotEmpty()) {
                        hostList.forEach { raw ->
                            normalizePattern(raw)?.let { host -> out[host] = (out[host].orEmpty() + ips).distinct() }
                        }
                    }
                }
                else -> Unit
            }
        }
        return out
    }

    /**
     * FongMi `Proxy.arrayFrom` 口径：对象条目（name/hosts/urls）转成 catvod bean。
     * 字符串条目在上游是「外部 JSON 数组地址」，已由 [expand] 拉取并合并为对象，此处不再处理。
     * 用 [com.github.catvod.bean.Proxy.of] 直接构造：Gson 反射该 bean 会碰 JDK 内部类
     * （`java.net.Proxy#type` 在 Java 17 模块封装下不可访问），单测会直接失败。
     */
    private fun buildCatvodProxies(items: List<JsonObject>): List<com.github.catvod.bean.Proxy> =
        items.mapNotNull { obj ->
            val hosts = stringList(obj, "hosts").ifEmpty { stringList(obj, "host") }
                .mapNotNull { normalizePattern(it) }
            if (hosts.isEmpty()) return@mapNotNull null
            // catvod bean 的 urls 是 string[]；本类同时接受 {scheme,host,port} 对象写法（见 parseProxyRules）。
            val urls = when (val rawUrls = obj["urls"]) {
                is JsonArray -> rawUrls
                is JsonPrimitive -> JsonArray(listOf(rawUrls))
                else -> JsonArray(emptyList())
            }.mapNotNull { element ->
                when (element) {
                    is JsonPrimitive -> element.content.trim().takeIf { it.isNotEmpty() }
                    is JsonObject -> {
                        val scheme = stringField(element, "scheme").orEmpty().ifBlank { "http" }
                        val host = stringField(element, "host").orEmpty()
                        val port = stringField(element, "port").orEmpty()
                        if (host.isBlank() || port.isBlank()) null else "$scheme://$host:$port"
                    }
                    else -> null
                }
            }
            if (urls.isEmpty()) return@mapNotNull null
            com.github.catvod.bean.Proxy.of(stringField(obj, "name").orEmpty(), hosts, urls)
        }

    private fun parseProxyRules(items: List<JsonObject>): List<ProxyRule> = items.mapNotNull { obj ->
        val hosts = stringList(obj, "hosts").ifEmpty { stringList(obj, "host") }
            .mapNotNull { normalizePattern(it) }
        if (hosts.isEmpty()) return@mapNotNull null
        val urls = when (val rawUrls = obj["urls"]) {
            is JsonArray -> rawUrls
            is JsonPrimitive -> JsonArray(listOf(rawUrls))
            else -> return@mapNotNull null
        }
        val proxy = urls.mapNotNull { element ->
            val address = when (element) {
                is JsonPrimitive -> parseProxyAddress(element.content)
                is JsonObject -> {
                    val scheme = stringField(element, "scheme").orEmpty()
                    val host = stringField(element, "host").orEmpty()
                    val port = stringField(element, "port")?.toIntOrNull() ?: 0
                    if (host.isNotBlank() && port in 1..65535) {
                        val type = if (scheme.equals("socks", true) || scheme.equals("socks5", true)) {
                            Proxy.Type.SOCKS
                        } else {
                            Proxy.Type.HTTP
                        }
                        Proxy(type, InetSocketAddress(host, port))
                    } else {
                        null
                    }
                }
                else -> null
            }
            address
        }.firstOrNull() ?: return@mapNotNull null
        ProxyRule(hosts = hosts, proxy = proxy)
    }

    private fun parseProxyAddress(raw: String): Proxy? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
        val type = if (uri.scheme.equals("socks", true) || uri.scheme.equals("socks5", true)) {
            Proxy.Type.SOCKS
        } else {
            Proxy.Type.HTTP
        }
        return Proxy(type, InetSocketAddress(host, port))
    }

    private fun parseHeaderRules(items: List<JsonObject>): Map<String, Map<String, String>> {
        val out = mutableMapOf<String, Map<String, String>>()
        items.forEach { obj ->
            val hosts = stringList(obj, "host").ifEmpty { stringList(obj, "hosts") }
            val headerObj = obj["header"] as? JsonObject ?: return@forEach
            val headers = headerObj.entries.mapNotNull { (key, value) ->
                (value as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }?.let { key to it }
            }.toMap()
            if (headers.isEmpty()) return@forEach
            hosts.forEach { raw -> normalizePattern(raw)?.let { out[it] = headers } }
        }
        return out
    }

    /** 展开 `JsonObject` 与「外部 JSON 数组 URL」混排的 FongMi 配置段。 */
    private fun expand(
        entries: List<JsonElement>,
        fetchExternal: (String) -> String?,
    ): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        entries.forEach { element ->
            when (element) {
                is JsonObject -> out += element
                is JsonPrimitive -> {
                    val url = element.content.trim()
                    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return@forEach
                    val body = runCatching { fetchExternal(url) }.getOrNull() ?: return@forEach
                    val parsed = runCatching { Json.parseToJsonElement(body) }.getOrNull()
                    if (parsed is JsonArray) {
                        parsed.forEach { child -> if (child is JsonObject) out += child }
                    } else if (parsed is JsonObject) {
                        out += parsed
                    }
                }
                else -> Unit
            }
        }
        return out
    }

    private fun stringField(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun stringList(obj: JsonObject, key: String): List<String> {
        val element = obj[key] ?: return emptyList()
        return when (element) {
            is JsonPrimitive -> listOf(element.content).map { it.trim() }.filter { it.isNotEmpty() }
            is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { v -> v.isNotEmpty() } }
            else -> emptyList()
        }
    }

    /** FongMi hosts 目标既可以是 IP，也可以是目标主机名（`原主机=目标主机或IP`）。 */
    private fun isValidIp(value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty()) return false
        if (v.contains(':')) {
            if (!v.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' || it == '%' }) return false
            return runCatching { java.net.InetAddress.getByName(v) }.isSuccess
        }
        val parts = v.split('.')
        if (parts.size == 4 && parts.all { part ->
                part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) && part.toInt() in 0..255
            }
        ) {
            return true
        }
        return v.length <= 253 && parts.all { label ->
            label.isNotEmpty() && label.length <= 63 &&
                label.all { it.isLetterOrDigit() || it == '-' } &&
                !label.startsWith('-') && !label.endsWith('-')
        }
    }

    /** 外部数组拉取：复用主链路客户端（明文守卫/跳转追踪/连接池），并限制响应体大小。 */
    private val externalFetchClient: OkHttpClient by lazy {
        HttpClients.default.newBuilder()
            .connectTimeout(EXTERNAL_FETCH_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(EXTERNAL_FETCH_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(EXTERNAL_FETCH_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    private const val EXTERNAL_FETCH_CONNECT_TIMEOUT_SEC = 3L
    private const val EXTERNAL_FETCH_READ_TIMEOUT_SEC = 5L
    private const val EXTERNAL_FETCH_CALL_TIMEOUT_SEC = 8L

    private val DEFAULT_FETCH_EXTERNAL: (String) -> String? = { url ->
        val request = okhttp3.Request.Builder().url(url).get().build()
        externalFetchClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body
            val stream = body.byteStream()
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_EXTERNAL_FETCH_BYTES) throw IOException("外部配置超过大小上限")
                out.write(buffer, 0, read)
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }
    }

    private const val MAX_EXTERNAL_FETCH_BYTES = 4 * 1024 * 1024
}
