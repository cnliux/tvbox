package com.tvbox.app.spider

import com.github.catvod.crawler.Spider
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.domain.BilibiliAuth
import com.tvbox.app.util.TLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Request

/**
 * 哔哩哔哩 spider 播放兼容（宿主层通用适配，不绑定订阅）。
 *
 * 生态里的 `csp_Bili`（catvod 闭源增强 jar 的 `com.github.catvod.spider.Bili`）在
 * `playerContent` 开头有一句宿主授权校验：`if (BaseApi.isOk("bili")) return "";`。
 * 该 native 校验只对少数白名单宿主放行，在其它合法宿主里恒为 true，导致所有
 * `csp_Bili` 站点（演唱会/相声小品/戏曲/少儿/小学/初中/高中/哔哩哔哩…）点播直接返回空串。
 *
 * 但它实际依赖的能力在任意宿主都可用：
 * - cookie 约定：`/sdcard/TV/.bilibili_user`（见 [BilibiliAuth]）；
 * - `Server.x(aid, cid, qn)`：jar 的 native 方法，返回本机代理的 DASH MPD 地址
 *   `http://127.0.0.1:<port>/dash.mpd?...`（端口由 jar 自己的 Init 启动）；
 * - 返回协议：`{url, danmaku, format: "application/dash+xml", header}`。
 *
 * 因此 jar 的 `playerContent` 返回空时，宿主按同一协议补全（aid 或 BV 解析 cid → Server.x → JSON），
 * 任何订阅里的 `csp_Bili` 站点都能正常播放，且登录后自动带会员 cookie。
 */
internal object BilibiliPlayback {
    private const val TAG = "BilibiliPlayback"
    private const val BILI_SPIDER_CLASS = "com.github.catvod.spider.Bili"
    private const val SERVER_CLASS = "com.github.catvod.utils.server.Server"
    private const val DANMAKU_PREFIX =
        "http://127.0.0.1:9975/api/danmu/?do=danmuku&vodName=https://api.bilibili.com/x/v1/dm/list.so?oid="
    private const val LOCAL_PROBE_CONNECT_TIMEOUT_SEC = 1L
    private const val LOCAL_PROBE_READ_TIMEOUT_SEC = 2L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 只对 Bili 类 spider 生效（按类名判断，不依赖订阅的 api/key 命名）。 */
    fun supports(spider: Spider): Boolean = spider.javaClass.name == BILI_SPIDER_CLASS

    /**
     * 复刻 Bili.playerContent 的返回协议；参数不合法或依赖不可用时返回 null。
     * @param id 详情页 vod_play_url 的占位 id，形态 `aid+cid` 或 `aid+BV号`。
     */
    fun resolve(spider: Spider, flag: String, id: String): String? {
        if (!supports(spider)) return null
        val parts = id.split("+")
        if (parts.size < 2) return null
        val aid = parts[0].trim()
        var second = parts[1].trim()
        if (aid.isEmpty() || second.isEmpty()) return null
        val headers = BilibiliAuth.playbackHeaders()
        val cid = if (second.startsWith("BV", ignoreCase = true)) {
            resolveCid(aid, second, headers) ?: return null
        } else {
            second
        }
        val qn = if (flag.contains("普画")) "80" else "127"
        // 1) 首选 jar native 的 DASH 本地代理（画质最高、带音轨）。
        val local = serverX(spider, aid, cid, qn)
        if (local != null && localServerReachable(local)) {
            return buildResult(local, cid, headers, "application/dash+xml")
        }
        if (local != null) {
            TLog.w(TAG) { "本地 DASH 代理不可达（jar Init 未起服务），回退官方 playurl" }
        }
        // 2) 回退官方 playurl：durl 是带音轨的完整 mp4，ExoPlayer 可直接播放。
        //    兼容模式下 jar 的本地服务未起（Server.x 返回空或连接被拒）时，这里是唯一可用链路。
        val direct = fetchPlayUrlDurl(aid, cid, qn, headers)
        if (direct.isNullOrBlank()) {
            TLog.w(TAG) { "官方 playurl 也未取到 durl（aid=$aid cid=$cid qn=$qn）" }
            return null
        }
        return buildResult(direct, cid, headers, "video/mp4")
    }

    /** 本地代理是否可访问：只对 127.0.0.1/localhost 做一次轻量 GET，避免把连接被拒的地址交给播放器。 */
    private fun localServerReachable(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        if (host != "127.0.0.1" && host != "localhost") return true
        return runCatching {
            val client = HttpClients.content.newBuilder()
                .connectTimeout(LOCAL_PROBE_CONNECT_TIMEOUT_SEC, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(LOCAL_PROBE_READ_TIMEOUT_SEC, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { it.isSuccessful }
        }.onFailure { TLog.w(TAG) { "本地代理探测失败: ${it.message}" } }.getOrDefault(false)
    }

    /**
     * 官方 playurl 取 durl 直链（同 jar 的取流口径，但不需要本地服务）：
     * 先按 fnval=1 取渐进式（登录态下可拿到较高清晰度），再用 html5 平台兜底（匿名可用）。
     */
    private fun fetchPlayUrlDurl(
        aid: String,
        cid: String,
        qn: String,
        headers: Map<String, String>,
    ): String? {
        val candidates = listOf(
            "https://api.bilibili.com/x/player/playurl?avid=$aid&cid=$cid&qn=$qn&fnval=1&fnver=0&fourk=0",
            "https://api.bilibili.com/x/player/playurl?avid=$aid&cid=$cid&qn=$qn&fnval=0&fnver=0&fourk=0&platform=html5&high_quality=1",
        )
        for (api in candidates) {
            val url = requestDurl(api, headers)
            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    /** 请求 playurl 并返回 durl 首个地址（多 CDN 时取 backup_url 兜底）。 */
    private fun requestDurl(api: String, headers: Map<String, String>): String? {
        return runCatching {
            val builder = Request.Builder().url(api).get()
            headers.forEach { (key, value) -> builder.header(key, value) }
            HttpClients.content.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val code = (root["code"] as? JsonPrimitive)?.contentOrNull
                if (code != null && code != "0") {
                    TLog.w(TAG) { "playurl 返回 code=$code ${(root["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()}" }
                    return@use null
                }
                val data = root["data"] as? JsonObject ?: return@use null
                val durl = data["durl"] as? kotlinx.serialization.json.JsonArray ?: return@use null
                val first = durl.firstOrNull() as? JsonObject ?: return@use null
                val main = (first["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (main.isNotEmpty()) return@use main
                val backup = first["backup_url"] as? kotlinx.serialization.json.JsonArray
                (backup?.firstOrNull() as? JsonPrimitive)?.contentOrNull?.trim()
            }
        }.onFailure { TLog.w(TAG) { "playurl 请求失败: ${it.message}" } }.getOrNull()
    }

    /** BV 号 / 缺少 cid 时通过 view 接口换取 cid（与 jar 内部一致，另补 bvid 兜底）。 */
    private fun resolveCid(aid: String, bvid: String, headers: Map<String, String>): String? {
        fetchViewCid("https://api.bilibili.com/x/web-interface/view?aid=$aid", headers)?.let { return it }
        if (bvid.isNotBlank()) {
            fetchViewCid("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", headers)?.let { return it }
        }
        return null
    }

    private fun fetchViewCid(url: String, headers: Map<String, String>): String? {
        return runCatching {
            val builder = Request.Builder().url(url).get()
            headers.forEach { (key, value) -> builder.header(key, value) }
            HttpClients.content.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                val data = json.parseToJsonElement(body).jsonObject["data"] as? JsonObject ?: return@use null
                (data["cid"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
        }.onFailure { TLog.w(TAG) { "解析 cid 失败: ${it.message}" } }.getOrNull()
    }

    /** 调用 jar 的 native `Server.x`（从加载该 spider 的 ClassLoader 取类），返回本地 MPD 地址。 */
    private fun serverX(spider: Spider, aid: String, cid: String, qn: String): String? {
        return runCatching {
            val loader = spider.javaClass.classLoader ?: return@runCatching null
            val server = loader.loadClass(SERVER_CLASS)
            val method = server.getMethod("x", String::class.java, String::class.java, String::class.java)
            (method.invoke(null, aid, cid, qn) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.onFailure { TLog.w(TAG) { "Server.x 调用失败: ${it.message}" } }.getOrNull()
    }

    private fun buildResult(url: String, cid: String, headers: Map<String, String>, format: String): String {
        val headerJson = buildJsonObject {
            headers.forEach { (key, value) -> put(key, JsonPrimitive(value)) }
        }.toString()
        return buildJsonObject {
            put("url", JsonPrimitive(url))
            put("danmaku", JsonPrimitive(DANMAKU_PREFIX + cid))
            put("format", JsonPrimitive(format))
            put("header", JsonPrimitive(headerJson))
        }.toString()
    }
}
