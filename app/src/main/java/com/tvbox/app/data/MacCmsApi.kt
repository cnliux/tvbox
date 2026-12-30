package com.tvbox.app.data

import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.data.network.NetworkRetryPolicy
import com.tvbox.app.data.network.executeCancellable
import com.tvbox.app.data.network.parseNetworkPayload
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface MacCmsApi {
    /**
     * @param extend 分类筛选选中值（组 key → 提交值，对齐 TVBox 生态 categoryContent 的 extend）；
     * 普通 MacCMS 源按生态约定拼成 `f` 查询参数（各值以 `+` 连接）。
     */
    suspend fun getVod(
        action: String,
        page: Int? = null,
        typeId: Int? = null,
        keyword: String? = null,
        hours: Int? = null,
        ids: String? = null,
        extend: Map<String, String> = emptyMap(),
    ): MacCmsResponse

    /**
     * 分类接口（`ac=list`）。部分 MacCMS 站点分类接口明显慢于列表接口，
     * 默认实现复用 [getVod]；HTTP 实现会使用更宽的超时预算，避免慢源分类整块为空。
     */
    suspend fun getCategories(): MacCmsResponse = getVod(action = "list")

    /**
     * FongMi 口径：jar 站点在**播放时**按 flag/id 调一次 playerContent。
     * 普通 MacCMS HTTP 源不需要，默认 null；返回值是 tvbox-play 包装串（或直链）。
     */
    suspend fun resolvePlayback(flag: String, id: String): String? = null

    /**
     * 排障探针：原样返回爬虫对 playerContent 的响应（普通 MacCMS 源不需要，默认 null）。
     * 对齐 FongMi `Result.msg` 的用途——起播拿不到地址时给出站点自己的提示。
     */
    suspend fun probePlayback(flag: String, id: String): String? = null
}

object MacCmsNetwork {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val apis = ConcurrentHashMap<String, MacCmsApi>()

    /** 站点级 header（config `sites[].header`），key 为归一化后的接口地址。 */
    private val headersByUrl = ConcurrentHashMap<String, Map<String, String>>()

    fun setLineHeaders(headers: Map<String, Map<String, String>>) {
        headersByUrl.clear()
        headersByUrl.putAll(headers.filterValues { it.isNotEmpty() })
    }

    fun api(baseUrl: String): MacCmsApi {
        // spider 站点伪 URL：交给 catvod jar 运行时，不走普通 HTTP MacCMS 路径。
        if (com.tvbox.app.spider.SpiderSourceCodec.isSpiderUrl(baseUrl)) {
            val spiderApi = com.tvbox.app.spider.SpiderRuntime.apiFor(baseUrl)
            if (spiderApi != null) return spiderApi
        }
        return apis.computeIfAbsent(baseUrl) {
            val endpoint = baseUrl.trim()
                .let { if (it.endsWith('/')) it else "$it/" }
                .toHttpUrlOrNull()
                ?: throw IllegalArgumentException("无效的视频接口地址：$baseUrl")
            object : MacCmsApi {
                override suspend fun getVod(
                    action: String,
                    page: Int?,
                    typeId: Int?,
                    keyword: String?,
                    hours: Int?,
                    ids: String?,
                    extend: Map<String, String>,
                ): MacCmsResponse = requestVod(
                    baseUrl = baseUrl,
                    endpoint = endpoint,
                    action = action,
                    page = page,
                    typeId = typeId,
                    keyword = keyword,
                    hours = hours,
                    ids = ids,
                    extend = extend,
                    slow = false,
                )

                override suspend fun getCategories(): MacCmsResponse = requestVod(
                    baseUrl = baseUrl,
                    endpoint = endpoint,
                    action = "list",
                    page = null,
                    typeId = null,
                    keyword = null,
                    hours = null,
                    ids = null,
                    extend = emptyMap(),
                    slow = true,
                )
            }
        }
    }

    /** 分类接口慢源专用：读 15s / 整次 20s，避免 7.5s 默认预算把慢源分类直接判失败。 */
    private val slowContent by lazy {
        HttpClients.content.newBuilder()
            .connectTimeout(SLOW_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(SLOW_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(SLOW_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    private suspend fun requestVod(
        baseUrl: String,
        endpoint: HttpUrl,
        action: String,
        page: Int?,
        typeId: Int?,
        keyword: String?,
        hours: Int?,
        ids: String?,
        extend: Map<String, String>,
        slow: Boolean,
    ): MacCmsResponse {
        // PE-4：内容接口走带响应体上限的 client（20MiB），恶意/被劫持源返回
        // 超大响应体不再全量读入内存（default 无 cap，OTA 下载依赖它）。
        val client = if (slow) slowContent else HttpClients.content
        suspend fun execute(keywordParam: String?): MacCmsResponse {
            val url = endpoint.newBuilder()
                .appendMacCmsVodQuery(
                    action = action,
                    page = page,
                    typeId = typeId,
                    keyword = keyword,
                    keywordParam = keywordParam,
                    hours = hours,
                    ids = ids,
                    extend = extend,
                )
                .build()
            val request = Request.Builder().url(url).get().apply {
                // 站点级 header（Referer/Cookie/UA 等）优先，部分源缺它会 403/空数据。
                val siteHeaders = headersByUrl[baseUrl].orEmpty()
                siteHeaders.forEach { (key, value) -> header(key, value) }
                // 自定义 UA：站点未声明 UA 时用全局 UA 兜底。
                if (siteHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    com.tvbox.app.data.network.GlobalUserAgent.value.takeIf { it.isNotBlank() }
                        ?.let { header("User-Agent", it) }
                }
            }.build()
            return client
                .executeCancellable(request, NetworkRetryPolicy.IdempotentGet)
                .use { response ->
                    parseNetworkPayload { json.decodeFromString<MacCmsResponse>(response.body.string()) }
                }
        }
        if (keyword.isNullOrBlank()) return execute(keywordParam = null)
        // 部分 MacCMS 源关闭了 wd 关键字搜索（返回 403/纯文本/code=1002），
        // 但同接口接受 search= 或 key=；按顺序回退，成功即返回。
        var lastAttempt: Result<MacCmsResponse>? = null
        for (keywordParam in SEARCH_KEYWORD_PARAMS) {
            val attempt = try {
                Result.success(execute(keywordParam))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Result.failure(error)
            }
            val response = attempt.getOrNull()
            if (response != null && isUsableSearchResponse(response)) return response
            lastAttempt = attempt
        }
        return lastAttempt!!.getOrThrow()
    }
}

private const val SLOW_CONNECT_TIMEOUT_SEC = 5L
private const val SLOW_READ_TIMEOUT_SEC = 15L
private const val SLOW_CALL_TIMEOUT_SEC = 20L

internal val SEARCH_KEYWORD_PARAMS = listOf("wd", "search", "key")

internal fun isUsableSearchResponse(response: MacCmsResponse): Boolean = response.code == 1

internal fun HttpUrl.Builder.appendMacCmsVodQuery(
    action: String,
    page: Int?,
    typeId: Int?,
    keyword: String?,
    keywordParam: String?,
    hours: Int?,
    ids: String?,
    extend: Map<String, String>,
): HttpUrl.Builder = apply {
    addQueryParameter("ac", action)
    page?.let { addQueryParameter("pg", it.toString()) }
    typeId?.let { addQueryParameter("t", it.toString()) }
    keyword?.takeIf { it.isNotBlank() }?.let { addQueryParameter(keywordParam ?: "wd", it) }
    hours?.let { addQueryParameter("h", it.toString()) }
    ids?.takeIf { it.isNotBlank() }?.let { addQueryParameter("ids", it) }
    // 生态约定：普通 MacCMS 源筛选值以 `+` 连接进 `f` 参数（如 喜剧+大陆+2024）。
    if (extend.isNotEmpty()) {
        addQueryParameter("f", extend.values.joinToString("+"))
    }
}

// 项目不再内置任何点播接口：视频源完全由用户在源管理中导入（customVideoApiLines）。
