package com.tvbox.app.spider

import android.content.Context
import com.github.catvod.Init
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.util.TLog
import kotlinx.serialization.json.Json
import java.io.File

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

    @Volatile
    private var loader: JarLoader? = null

    @Volatile
    private var trustDecider: JarLoader.TrustDecider? = null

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
        try {
            Init.set(app)
        } catch (t: Throwable) {
            TLog.w(TAG) { "catvod Init 失败: ${t.message}" }
        }
        if (loader == null) {
            synchronized(this) {
                if (loader == null) {
                    loader = JarLoader(app, HttpClients.content, { url, type, hash, file ->
                        // 1) 配置声明的 url+hash 完全匹配才信任；2) UI 注入的回调可追加信任。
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
        return SpiderApi(source, current, json)
    }

    /**
     * 从 webtv config.json 注册 jar 信任锚点。调用方须先完成 hash 校验（JarLoader 内已做）。
     * 全局 spider 与各站点的 jar 均注册；只有声明过的 URL+hash 组合才被加载。
     */
    fun trustConfig(config: WebTvConfig) {
        val jars = buildList {
            if (config.spider.isNotBlank()) add(config.spider)
            config.sites.forEach { site ->
                if (site.jar.isNotBlank()) add(site.jar)
            }
        }
        // forEach 的 lambda 里不能用 continue，改显式 for 循环。
        for (raw in jars) {
            val (type, sep) = if (raw.contains(";sha256;")) "sha256" to ";sha256;"
            else if (raw.contains(";md5;")) "md5" to ";md5;"
            else continue
            val at = raw.indexOf(sep)
            if (at <= 0) continue
            val url = raw.substring(0, at).trim()
            val hash = raw.substring(at + sep.length).trim().lowercase()
            if (url.isNotBlank() && hash.isNotBlank()) trustedJars[url] = "$type:$hash"
        }
        // 把 config 的 doh/proxy 段注入 catvod 自己的 OkHttp/spider 网络栈。
        applyNetworkConfig(config)
        // 记录声明的 hash 后，旧 loader 缓存需失效（jar 内容可能已变）。
        loader?.clear()
    }

    /** DoH 与代理只对 spider 自己的网络栈生效，不影响本项目主网络层。 */
    private fun applyNetworkConfig(config: WebTvConfig) {
        try {
            val dohItems = config.doh.mapNotNull { obj ->
                val url = (obj["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                val ips = (obj["ips"] as? kotlinx.serialization.json.JsonArray)
                    ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    .orEmpty()
                if (url.isBlank()) null
                else com.github.catvod.bean.Doh().name(name).url(url).ips(ips)
            }
            if (dohItems.isNotEmpty()) {
                com.github.catvod.net.OkHttp.dns().setDoh(dohItems.first())
            }
            // config.json 的 proxy 段是纯主机名列表（如 raw.githubusercontent.com），
            // 语义是"这些域名走本地代理"，与 catvod Proxy bean（hosts+urls 对象）不同；
            // 原文已存入 WebTvConfigStore，此处不强行注入以免生成空代理规则。
        } catch (t: Throwable) {
            TLog.w(TAG) { "spider 网络配置注入失败：${t.message}" }
        }
    }

    /** 清除所有已加载的 spider/ClassLoader（切换配置源、恢复出厂时调用）。 */
    fun clear() {
        loader?.clear()
        trustedJars.clear()
    }

    /** 供信任对话框展示 jar 体积。 */
    fun describeJar(file: File): String = "${file.name} (${file.length()} bytes)"
}
