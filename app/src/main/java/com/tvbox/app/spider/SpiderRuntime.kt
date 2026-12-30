package com.tvbox.app.spider

import android.content.Context
import com.github.catvod.Init
import com.github.catvod.Runtime
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.util.TLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.io.File
import java.util.HashMap
import java.util.LinkedHashMap

/**
 * spider 运行时单例：持有 JarLoader，负责契约层 context 初始化与信任回调注入。
 *
 * 初始化时机：TvBoxApplication.onCreate（尽早，因 jar 契约的 Prefers/Path 依赖 Init.context）。
 * 信任回调由 UI 层在需要时注入（默认拒绝远程 jar，符合"仅信任确认来源"的安全模型）。
 */
object SpiderRuntime {
    private const val TAG = "SpiderRuntime"
    // HttpClients.content 的响应体上限为 20MiB，jar 下载走同一 client，保持一致。
    private const val MAX_JAR_BYTES = 20L * 1024 * 1024
    // 声明 jar 按需加载失败后的冷却时间，避免代理请求反复触发阻塞下载。
    private const val DECLARED_JARS_RETRY_MS = 30_000L

    @Volatile
    private var loader: JarLoader? = null

    @Volatile
    private var trustDecider: JarLoader.TrustDecider? = null

    @Volatile
    private var appContext: Context? = null

    /** 按需加载声明 jar 的最近时间戳：失败后冷却重试，避免每个代理请求反复下载超时。 */
    private val declaredJarsAttemptAtMs = java.util.concurrent.atomic.AtomicLong(0L)

    /**
     * 订阅 `flags` 段（vipFlags）：对齐 FongMi `spider.playerContent(flag, id, VodConfig.get().getFlags())`。
     * XC 订阅没有 flags 段，这里是空列表；带 flags 的订阅需要透传，否则依赖它的 jar 解析会失败。
     */
    @Volatile
    private var vipFlags: List<String> = emptyList()

    /** 当前生效的全部 webtv 配置（合并订阅模式下为所有启用订阅的并集）。 */
    @Volatile
    private var activeConfigs: List<WebTvConfig> = emptyList()

    /** 站点 key -> 该站点所属订阅的 flags；用于 playerContent 按站点透传。 */
    @Volatile
    private var siteVipFlags: Map<String, List<String>> = emptyMap()

    /** 已导入配置声明的 jar 信任锚点：url -> "type:hash"。仅这些 jar 允许加载。 */
    private val trustedJars = java.util.concurrent.ConcurrentHashMap<String, String>()

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    /** 在 Application.onCreate 调用；重复调用幂等。 */
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        SpiderProxyServer.init(app)
        try {
            Init.set(app)
        } catch (t: Throwable) {
            TLog.w(TAG) { "catvod Init 失败: ${t.message}" }
        }
        try {
            Runtime.set(app)
        } catch (t: Throwable) {
            TLog.w(TAG) { "catvod Runtime 注入失败: ${t.message}" }
        }
        // JS spider 运行时（type 4 / api=.js）：只需 context（KV 存储与脚本下载各自注入）。
        JsSpiderRuntime.init(app)
        if (loader == null) {
            synchronized(this) {
                if (loader == null) {
                    loader = JarLoader(app, HttpClients.content, { url, type, hash, file ->
                        // 1) 配置声明的 url+hash 完全匹配才信任；生态订阅常出现 jar 更新但 hash 未改，
                        //    因此实际文件哈希只作一致性告警，不作为加载门槛（与 FongMi 行为一致）；
                        // 2) UI 注入的回调可追加信任。
                        val declared = trustedJars[url]
                        val anchored = declared != null && declared.equals("$type:$hash", ignoreCase = true)
                        anchored || trustDecider?.confirm(url, type, hash, file) == true
                    }, MAX_JAR_BYTES)
                }
            }
        }
    }

    /** UI 层注入远程 jar 信任确认；传 null 恢复"默认拒绝"。 */
    fun setTrustDecider(decider: JarLoader.TrustDecider?) {
        trustDecider = decider
    }

    fun isInitialized(): Boolean = loader != null

    /** 供 MacCmsNetwork 构造 SpiderApi；未初始化返回 null（安全降级）。 */
    internal fun apiFor(url: String): SpiderApi? {
        val source = SpiderSourceCodec.decode(url) ?: return null
        val current = loader ?: return null
        // type 3 聚合源（api=csp_ 聚合爬虫、jar 为空）：聚合类（XYQHiker/Mix{key}）来自两类位置——
        // ①全局声明 jar（config.spider，含 XYQHiker/Mix{key}，如 Yoursmile.jar）；②ext 指向的
        // spaces 订阅列表里子源声明的 jar。两路都加载，否则 getSpider 找不到聚合类、播放时
        // ExoPlayer 报"容器/编码不支持"。都失败则保持现状降级。
        if (source.type == 3 && source.jar.isBlank() && source.api.startsWith("csp_")) {
            ensureDeclaredJarsLoaded()
            ensureSourceJars(source)
        }
        // spider 可能返回 http://127.0.0.1:<port>/proxy?... 本地代理地址：进入站点前启动服务并注册端口。
        SpiderProxyServer.ensureStarted()
        return SpiderApi(source, current, json)
    }

    /**
     * 从 webtv config.json 注册 jar 信任锚点。调用方须先完成 hash 校验（JarLoader 内已做）。
     * 全局 spider 与各站点的 jar 均注册；只有声明过的 URL+hash 组合才被加载。
     */
    fun trustConfig(config: WebTvConfig) {
        trustedJars.clear()
        JsSpiderRuntime.clear()
        registerConfigAnchors(config)
        activeConfigs = listOf(config)
        siteVipFlags = buildSiteVipFlags(activeConfigs)
        vipFlags = config.flags
        // 把 config 的 doh/proxy 段注入 catvod 自己的 OkHttp/spider 网络栈。
        applyNetworkConfig(config)
        // 记录声明的 hash 后，旧 loader 缓存需失效（jar 内容可能已变）。
        loader?.clear()
        SpiderApi.clearCaches()
    }

    /**
     * 应用一组生效的 webtv 配置（合并订阅模式为所有启用订阅的并集）：
     * 清空旧状态后逐个登记 jar 信任锚点/JS 声明，重放已导入源的 jar 锚点，
     * 合并 vipFlags/站点 flags 与网络配置，并失效旧 loader 缓存。
     */
    fun applyWebTvConfigs(configs: List<WebTvConfig>, importedBaseUrls: Collection<String> = emptyList()) {
        val valid = configs.filter { it.msg.isBlank() }
        clear()
        if (valid.isEmpty()) {
            applyNetworkConfig(null)
            return
        }
        valid.forEach { registerConfigAnchors(it) }
        trustImportedSources(importedBaseUrls)
        activeConfigs = valid
        siteVipFlags = buildSiteVipFlags(valid)
        vipFlags = valid.flatMap { it.flags }.distinct()
        applyNetworkConfig(mergeWebTvConfigs(valid))
        invalidateLoaders()
    }

    private fun buildSiteVipFlags(configs: List<WebTvConfig>): Map<String, List<String>> {
        val map = linkedMapOf<String, MutableList<String>>()
        configs.forEach { config ->
            if (config.flags.isEmpty()) return@forEach
            config.sites.forEach { site ->
                val key = site.key.trim()
                if (key.isEmpty()) return@forEach
                val list = map.getOrPut(key) { mutableListOf() }
                config.flags.forEach { flag -> if (flag !in list) list += flag }
            }
        }
        return map.mapValues { it.value.toList() }
    }

    /** 只登记 config 中声明的 jar 信任锚点，不触发 loader 清空/网络配置重排（多订阅隔离时用）。 */
    fun registerConfigAnchors(config: WebTvConfig) {
        if (config.spider.isNotBlank()) registerJar(config.spider)
        config.sites.forEach { site ->
            if (site.jar.isNotBlank()) registerJar(site.jar)
            // JS 站点预登记：/proxy?do=js&siteKey= 在站点被进入前也能惰性建实例。
            if (site.type == 4 || SpiderSource.isJsApi(site.api)) {
                JsSpiderRuntime.registerDeclared(
                    SpiderSource(
                        api = site.api,
                        siteKey = site.key,
                        ext = site.extAsString(),
                        jar = site.jar,
                    ),
                )
            }
        }
    }

    /**
     * 恢复已保存 webtv 配置的运行时副作用：jar 信任锚点 + DoH。
     * 应用重启后调用，避免 DoH 只在导入时注入一次、重启即丢失；
     * 传入 null 或配置无 doh 段时清空 DoH，避免上一份订阅的 DoH 残留。
     */
    fun restoreWebTvConfig(config: WebTvConfig?) {
        if (config != null) {
            registerConfigAnchors(config)
            activeConfigs = listOf(config)
            siteVipFlags = buildSiteVipFlags(activeConfigs)
            vipFlags = config.flags
        } else {
            trustedJars.clear()
            JsSpiderRuntime.clear()
            activeConfigs = emptyList()
            siteVipFlags = emptyMap()
            vipFlags = emptyList()
        }
        applyNetworkConfig(config)
    }

    /** 当前订阅声明的 vipFlags（playerContent 第三参）。 */
    fun currentVipFlags(): List<String> = vipFlags

    /** 按站点 key 取该站点所属订阅的 vipFlags；无专属配置时回落全局合并 flags。 */
    fun vipFlagsFor(siteKey: String): List<String> =
        vipFlagsForSite(siteKey, siteVipFlags, vipFlags)

    /**
     * 最近一次 `playerContent` 的站点自述提示（FongMi `Result.msg`）。
     *
     * FongMi 在起播失败时直接展示 `msg`（如「请到配置中心登录夸夸云盘」）；我们此前只提示
     * 「视频地址解析失败」，用户看不出是站点要求登录还是链接失效。这里按最近一次调用记录，
     * 播放失败浮层拼接展示。
     */
    @Volatile
    private var lastPlaybackMessage: String = ""

    fun setLastPlaybackMessage(value: String?) {
        lastPlaybackMessage = value.orEmpty().trim().take(160)
    }

    fun lastPlaybackMessage(): String = lastPlaybackMessage

    /** 最近一次播放链路（播放页/直链探测）拿到的失败线索，如 `播放页 HTTP 403`。 */
    @Volatile
    private var lastFailureHint: String = ""

    fun setLastFailureHint(value: String?) {
        lastFailureHint = value.orEmpty().trim().take(120)
    }

    fun lastFailureHint(): String = lastFailureHint

    /**
     * 最近一次爬虫调用（getVod 的 list/category/detail/search）抛出的原始错误。
     *
     * [SpiderApi.getVod] 把异常吞成空响应，巡检只能看到「分类为空」，分不清是 jar 内部报错、
     * 还是站点接口变了、还是我们超时。这里把原始 message 旁路带出来，供巡检与日志归因。
     */
    @Volatile
    private var lastSpiderError: String = ""

    /** 按站点隔离的诊断：巡检并发时避免把 A 站的报错/详情摘要串到 B 站报告里。 */
    private val lastSpiderErrorsBySite = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun setLastSpiderError(value: String?) = setLastSpiderError(null, value)

    fun setLastSpiderError(siteKey: String?, value: String?) {
        val text = value.orEmpty().trim().take(160)
        lastSpiderError = text
        if (!siteKey.isNullOrBlank()) {
            if (text.isEmpty()) lastSpiderErrorsBySite.remove(siteKey) else lastSpiderErrorsBySite[siteKey] = text
        }
    }

    fun lastSpiderError(): String = lastSpiderError

    fun lastSpiderError(siteKey: String?): String =
        if (siteKey.isNullOrBlank()) lastSpiderError else lastSpiderErrorsBySite[siteKey].orEmpty()

    /** 最近一次详情响应的结构摘要（条目数/首个条目 id、片名、播放地址），排障用。 */
    @Volatile
    private var lastDetailSummary: String = ""

    private val lastDetailSummariesBySite = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun setLastDetailSummary(value: String?) = setLastDetailSummary(null, value)

    fun setLastDetailSummary(siteKey: String?, value: String?) {
        val text = value.orEmpty().trim().take(220)
        lastDetailSummary = text
        if (!siteKey.isNullOrBlank()) {
            if (text.isEmpty()) lastDetailSummariesBySite.remove(siteKey) else lastDetailSummariesBySite[siteKey] = text
        }
    }

    fun lastDetailSummary(): String = lastDetailSummary

    fun lastDetailSummary(siteKey: String?): String =
        if (siteKey.isNullOrBlank()) lastDetailSummary else lastDetailSummariesBySite[siteKey].orEmpty()

    /** 巡检开始前清空该站点的诊断记录（保留全局值，不影响正在进行的播放诊断）。 */
    fun resetLastSpiderDiagnostics(siteKey: String?) {
        if (siteKey.isNullOrBlank()) return
        lastSpiderErrorsBySite.remove(siteKey)
        lastDetailSummariesBySite.remove(siteKey)
    }

    /** v1.0.137 遗留的全局崩溃标记 key（升级后需一次性清除）。 */
    private const val LEGACY_HOME_PENDING = "home_pending"

    /**
     * 上次 `homeContent` 调用中进程崩溃的标记，对齐 FongMi `Prefers.getBoolean("crash")`：
     * 调用前置位、返回后清除；若进程在调用中被杀，下次读到 true 就跳过一次首页，避免崩溃死循环。
     *
     * 必须**按站点 key** 存（v1.0.137 用全局 key，一个站点异常会让所有站点的首页被跳过，
     * 表现为「很多采集站打不开」）。这里按 `source.api` 隔离。
     */
    private fun crashPrefs() = appContext?.getSharedPreferences("spider_crash", Context.MODE_PRIVATE)

    private fun pendingKey(api: String): String = "home_pending:" + api

    fun isHomeCrashSuspected(api: String): Boolean {
        // 清掉 v1.0.137 遗留的全局标记：它会让所有站点被跳过，必须一次性移除。
        crashPrefs()?.let { prefs ->
            if (prefs.contains(LEGACY_HOME_PENDING)) prefs.edit()?.remove(LEGACY_HOME_PENDING)?.apply()
        }
        return crashPrefs()?.getBoolean(pendingKey(api), false) == true
    }

    fun markHomePending(api: String) {
        crashPrefs()?.edit()?.putBoolean(pendingKey(api), true)?.apply()
    }

    fun clearHomePending(api: String) {
        crashPrefs()?.edit()?.putBoolean(pendingKey(api), false)?.apply()
    }

    /**
     * 从已导入的视频源（spider 伪 URL）重放 jar 信任锚点。
     *
     * [trustedJars] 是进程内缓存：应用重启后它是空的，若不重放，所有爬虫源都会在
     * JarLoader 的「remote jar not trusted」检查处被拒，表现正是「源能显示、点进去没有数据」。
     * 信任内容来自用户已导入的源本身（伪 URL 里的 jar 声明），不引入新的信任来源。
     */
    fun trustImportedSources(baseUrls: Collection<String>) {
        if (baseUrls.isEmpty()) return
        baseUrls.forEach { url ->
            val source = SpiderSourceCodec.decode(url) ?: return@forEach
            registerJar(source.jar)
        }
    }

    /** 把一段 jar 声明（支持多段 url1;md5;h1;url2;sha256;h2）拆段登记信任锚点。 */
    private fun registerJar(jar: String) {
        if (jar.isBlank()) return
        for (segment in JarSegments.parse(jar)) {
            val url = segment.url
            if (url.isBlank()) continue
            // 生态里大量站点用「伪装成图片的 jar」且不写 hash（如网易云统计图）：这类段没有
            // 完整性锚点，只能登记为 none，由 JarLoader 在加载时按「配置声明过该 URL」放行。
            val hash = segment.hash.lowercase()
            if (hash.isBlank()) {
                // 无 hash 声明不能把已有 hash 锚点降级成 none。
                val existing = trustedJars[url]
                if (existing == null || existing == "none:") trustedJars[url] = "none:"
            } else {
                trustedJars[url] = "${segment.hashType}:$hash"
            }
        }
    }

    /** DoH 与代理只对 spider 自己的网络栈生效，不影响本项目主网络层。 */
    private fun applyNetworkConfig(config: WebTvConfig?) {
        try {
            val dohItems = config?.doh.orEmpty().mapNotNull { element ->
                val obj = element as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                val url = (obj["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                val ips = (obj["ips"] as? kotlinx.serialization.json.JsonArray)
                    ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    .orEmpty()
                if (url.isBlank()) null
                else com.github.catvod.bean.Doh().name(name).url(url).ips(ips)
            }
            // DoH / hosts / proxy 三者都作用于 catvod 自己的 OkHttp（jar 站点流量）。
            // 对齐 FongMi BaseConfig：setHosts → dns().addAll、setProxy → selector().addAll，
            // 并在每次应用前先清空，避免切换订阅后旧规则残留（等价上游 OkHttp.clear 的局部清理）。
            val dns = com.github.catvod.net.OkHttp.dns()
            dns.clear()
            val dohSuppressed = com.tvbox.app.data.network.SubscriptionNetworkOverrides.isDohSuppressed()
            if (dohItems.isNotEmpty() && !dohSuppressed) {
                // 订阅 doh 段可能有多条（XC 有 11 条）：取前 3 条作为候选，失败自动换下一条，
                // 全部不可用时回落系统 DNS（OkDns 内实现），避免只认第一条导致弱网下直接失效。
                dns.setDohs(dohItems.take(3))
            } else {
                // 配置隔离：当前订阅没有 doh 段时清空旧 DoH，回落到系统 DNS。
                dns.clearDoh()
            }
            val hostLines = com.tvbox.app.data.network.SubscriptionNetworkOverrides.currentHostLines()
            if (hostLines.isNotEmpty()) dns.addAll(hostLines)

            val selector = com.github.catvod.net.OkHttp.selector()
            selector.clear()
            val proxies = com.tvbox.app.data.network.SubscriptionNetworkOverrides.currentCatvodProxies()
            if (proxies.isNotEmpty()) selector.addAll(proxies)
        } catch (t: Throwable) {
            TLog.w(TAG) { "spider 网络配置注入失败：${t.message}" }
        }
    }

    /**
     * type 3 聚合解析（jar 内 com.github.catvod.parser.Mix{key}）：
     * 优先在已加载 jar 中按类定位；找不到时按已保存 webtv 配置按需加载声明的 jar（含全局 spider）。
     */
    fun jsonExtMix(
        flag: String,
        key: String,
        name: String,
        jxs: LinkedHashMap<String, HashMap<String, String>>,
        url: String,
    ): String? {
        val current = loader ?: return null
        val className = "com.github.catvod.parser.Mix$key"
        if (!current.hasLoadedClass(className)) ensureDeclaredJarsLoaded()
        return runCatching { current.jsonExtMix(flag, key, name, jxs, url)?.toString() }
            .onFailure { TLog.w(TAG) { "聚合解析 $key 失败：${it.message}" } }
            .getOrNull()
    }

    /**
     * type 2 JSON 扩展解析（jar 内 `com.github.catvod.parser.Json{key}`）：
     * 把全部 type 1 接口的 extUrl 清单（名称 → 带 cat_ext 的地址）交给 jar 实现，
     * 由 jar 决定最终追踪哪一个 JSON 接口。对齐 FongMi ParseJob 的 type 2 分支。
     */
    fun jsonExt(
        key: String,
        jxs: LinkedHashMap<String, String>,
        url: String,
    ): String? {
        val current = loader ?: return null
        val className = "com.github.catvod.parser.Json$key"
        if (!current.hasLoadedClass(className)) ensureDeclaredJarsLoaded()
        return runCatching { current.jsonExt(key, jxs, url)?.toString() }
            .onFailure { TLog.w(TAG) { "JSON 扩展解析 $key 失败：${it.message}" } }
            .getOrNull()
    }

    /** 本地代理端点调用 jar 的 Proxy.proxy(params)；jar 尚未加载时按声明配置按需加载后重试一次。 */
    fun invokeProxy(params: Map<String, String>): Array<Any?>? {
        val current = loader ?: return null
        // 对齐 FongMi BaseLoader.proxy：带 siteKey 时走该站点 Spider.proxy(params)；
        // do=js 时委派给 JS 运行时（drpy2 的 proxyParse 契约）。
        val siteKey = params["siteKey"].orEmpty()
        if (siteKey.isNotBlank()) {
            runCatching { current.proxyBySiteKey(siteKey, params) }.getOrNull()?.let { return it }
            JsSpiderRuntime.proxy(params)?.let { return it }
        }
        if (params["do"].equals("js", ignoreCase = true)) {
            JsSpiderRuntime.proxy(params)?.let { return it }
        }
        val first = runCatching { current.proxy(params) }
            .onFailure { TLog.w(TAG) { "spider 代理调用失败：${it.message}" } }
            .getOrNull()
        if (first != null) return first
        ensureDeclaredJarsLoaded()
        if (siteKey.isNotBlank()) {
            runCatching { current.proxyBySiteKey(siteKey, params) }.getOrNull()?.let { return it }
            JsSpiderRuntime.proxy(params)?.let { return it }
        }
        if (params["do"].equals("js", ignoreCase = true)) {
            JsSpiderRuntime.proxy(params)?.let { return it }
        }
        return runCatching { current.proxy(params) }
            .onFailure { TLog.w(TAG) { "spider 代理重试失败：${it.message}" } }
            .getOrNull()
    }

    /**
     * type 3 聚合源的 jar 来自其 ext 指向的 spaces 订阅列表：源本身 api=csp_ 聚合爬虫
     * （如 csp_XYQHiker）而 jar 为空，真正的子源 jar（含聚合类依赖的 Mix{key}）藏在
     * ext 拉下来的 spaces JSON 里。此处抓取 ext、解析每个子源的 jar 声明并注册/加载，
     * 否则 getSpider 找不到聚合类、播放时 ExoPlayer 报"容器/编码不支持"。
     *
     * 抓取/解析都在 IO 线程；任何失败只记日志、不阻断播放（降级=现状）。
     */
    private fun ensureSourceJars(source: SpiderSource) {
        val current = loader ?: return
        val ext = source.ext.trim()
        if (!ext.startsWith("http://") && !ext.startsWith("https://")) return
        try {
            val request = okhttp3.Request.Builder().url(ext).get().build()
            val raw = HttpClients.content.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else response.body.string()
            } ?: return
            val jars = collectDeclaredJars(raw)
            if (jars.isEmpty()) return
            jars.forEach { jar ->
                registerJar(jar)
                runCatching { current.parseJar(null, jar) }
                    .onFailure { TLog.w(TAG) { "加载聚合源子源 jar 失败：${it.message}" } }
            }
            TLog.i(TAG) { "聚合源已加载 ${jars.size} 个子源 jar（key=${source.siteKey}）" }
        } catch (t: Throwable) {
            TLog.w(TAG) { "聚合源子源 jar 解析失败：${t.message}" }
        }
    }

    /** 从 spaces/sites 订阅 JSON 文本里提取所有子源的 jar 声明（段与 registerJar 一致）。 */
    private fun collectDeclaredJars(raw: String): List<String> {
        return runCatching {
            val element = json.parseToJsonElement(raw)
            val sites = when (element) {
                is kotlinx.serialization.json.JsonArray -> element
                is kotlinx.serialization.json.JsonObject -> {
                    (element["spaces"] as? kotlinx.serialization.json.JsonArray)
                        ?: element["sites"] as? kotlinx.serialization.json.JsonArray
                        ?: kotlinx.serialization.json.JsonArray(emptyList())
                }
                else -> kotlinx.serialization.json.JsonArray(emptyList())
            }
            sites.mapNotNull { obj ->
                (obj as? kotlinx.serialization.json.JsonObject)
                    ?.get("jar")
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            }.distinct()
        }.getOrElse { t ->
            TLog.w(TAG) { "解析聚合源订阅 JSON 失败：${t.message}" }
            emptyList()
        }
    }

    /**
     * 确保导入配置声明的 jar（全局 spider + 各站点 jar）已加载且信任锚点已登记。
     * 用于播放历史里残留的 proxy:// 地址或聚合解析：此时站点可能尚未触发过 apiFor。
     */
    private fun ensureDeclaredJarsLoaded() {
        val current = loader ?: return
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        val previous = declaredJarsAttemptAtMs.get()
        if (previous > 0L && now - previous < DECLARED_JARS_RETRY_MS) return
        if (!declaredJarsAttemptAtMs.compareAndSet(previous, now)) return
        val configs = activeConfigs.ifEmpty {
            listOfNotNull(runCatching { WebTvConfigStore(ctx).config() }.getOrNull())
        }
        if (configs.isEmpty()) return
        val jars = buildList {
            configs.forEach { config ->
                if (config.spider.isNotBlank()) add(config.spider)
                config.sites.forEach { site -> if (site.jar.isNotBlank()) add(site.jar) }
            }
        }.distinct()
        jars.forEach { jar ->
            registerJar(jar)
            runCatching { current.parseJar(null, jar) }
                .onFailure { TLog.w(TAG) { "按需加载声明 jar 失败：${it.message}" } }
        }
    }

    /** 账号态（如哔哩哔哩扫码登录）变化后只重置 spider 实例，保留已加载 ClassLoader 与 jar 缓存。 */
    fun resetSpiders() {
        loader?.clearSpiders()
        SpiderApi.clearPlaybackCache()
    }

    /** 只清空已加载的 jar ClassLoader/spider 实例缓存（切订阅/重新导入 webtv 配置时用），保留信任锚点。 */
    fun invalidateLoaders() {
        loader?.clear()
        SpiderApi.clearCaches()
        declaredJarsAttemptAtMs.set(0L)
    }

    /** 清除所有已加载的 spider/ClassLoader（切换配置源、恢复出厂时调用）。 */
    fun clear() {
        loader?.clear()
        JsSpiderRuntime.clear()
        trustedJars.clear()
        activeConfigs = emptyList()
        siteVipFlags = emptyMap()
        vipFlags = emptyList()
        SpiderApi.clearCaches()
        declaredJarsAttemptAtMs.set(0L)
    }

    /** 供信任对话框展示 jar 体积。 */
    fun describeJar(file: File): String = "${file.name} (${file.length()} bytes)"
}
