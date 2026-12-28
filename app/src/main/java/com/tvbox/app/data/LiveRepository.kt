package com.tvbox.app.data

import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.data.network.NetworkException
import com.tvbox.app.data.network.NetworkRetryPolicy
import com.tvbox.app.data.network.executeCancellable
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.domain.LiveSourceSpec
import com.tvbox.app.domain.extractM3uEpgUrl
import com.tvbox.app.domain.mergeLiveChannels
import com.tvbox.app.domain.parseLiveChannels
import com.tvbox.app.domain.parseLiveSourceEndpoint
import com.tvbox.app.domain.withFallbackUserAgent
import com.tvbox.app.util.logSafeUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

private const val LIVE_SOURCE_TAG = "TVBoxLiveSource"

/** 单个直播订阅的最大读取量：误填成目录页或超大文件时避免整份文本进入内存。 */
internal const val LIVE_SOURCE_MAX_BYTES = 20L * 1024L * 1024L

// 契约已迁移到 domain；保留同包别名，确保既有 import 与 public API 不变。
typealias LiveRepository = com.tvbox.app.domain.LiveRepository

/** 直播源正文拉取器：默认走 OkHttp，单测可注入假实现验证合并/失败/超时逻辑。 */
fun interface LiveSourceFetcher {
    suspend fun fetch(spec: LiveSourceSpec): String
}

internal object HttpLiveSourceFetcher : LiveSourceFetcher {
    override suspend fun fetch(spec: LiveSourceSpec): String {
        val endpoint = parseLiveSourceEndpoint(spec.url)
        val request = Request.Builder()
            .url(endpoint.url)
            .apply {
                val headers = (spec.headers + endpoint.headers).withFallbackUserAgent(
                    com.tvbox.app.data.network.GlobalUserAgent.value,
                )
                headers.forEach { (key, value) -> header(key, value) }
            }
            .build()
        return try {
            HttpClients.default.executeCancellable(request, NetworkRetryPolicy.IdempotentGet)
                .use { response -> readLimitedLiveSourceText(response.body.byteStream()) }
        } catch (error: NetworkException.Http) {
            throw IOException("直播源加载失败（HTTP ${error.statusCode}）", error)
        }
    }
}

class DefaultLiveRepository(
    private val fetcher: LiveSourceFetcher = HttpLiveSourceFetcher,
) : LiveRepository {
    // 将直播订阅配置打包为不可变快照，以单个 volatile 引用读写，避免旧 selectionIndex 配合新 URL 列表等交叉不一致状态。
    private data class Config(
        val specs: List<LiveSourceSpec>,
        val defaultGroup: String,
        val defaultIndex: Int,
        val selectionIndex: Int,
    )

    @Volatile
    private var config = Config(emptyList(), "", -1, -1)

    override fun setSourceConfig(customUrls: List<String>, defaultGroup: String, defaultIndex: Int) {
        setSourceSpecs(customUrls.map { LiveSourceSpec(url = it) }, defaultGroup, defaultIndex)
    }

    override fun setSourceSpecs(sources: List<LiveSourceSpec>, defaultGroup: String, defaultIndex: Int) {
        val previous = config
        val previousUrls = previous.specs.map { it.url }
        val previousSelection = previous.selectionIndex
        // 归一化/去空/去重一次性完成：展示标签、默认源与选中源共用同一份索引，不再出现错位。
        val normalized = mutableListOf<LiveSourceSpec>()
        val indexByUrl = mutableMapOf<String, Int>()
        sources.forEach { raw ->
            val spec = normalizeSpec(raw) ?: return@forEach
            val existingIndex = indexByUrl[spec.url]
            if (existingIndex == null) {
                indexByUrl[spec.url] = normalized.size
                normalized += spec
            } else {
                val existing = normalized[existingIndex]
                normalized[existingIndex] = existing.copy(
                    name = existing.name.ifBlank { spec.name },
                    headers = existing.headers + spec.headers,
                    timeoutSec = if (existing.timeoutSec > 0) existing.timeoutSec else spec.timeoutSec,
                )
            }
        }
        val defaultUrl = sources.getOrNull(defaultIndex)?.let { normalizeSpec(it)?.url }
        val selectedUrl = previousSelection.takeIf { it >= 0 }?.let { previousUrls.getOrNull(it) }
        config = Config(
            specs = normalized,
            defaultGroup = defaultGroup,
            defaultIndex = defaultUrl?.let { url -> normalized.indexOfFirst { it.url == url } } ?: -1,
            selectionIndex = selectedUrl?.let { url -> normalized.indexOfFirst { it.url == url } } ?: -1,
        )
    }

    private fun normalizeSpec(spec: LiveSourceSpec): LiveSourceSpec? {
        val endpoint = parseLiveSourceEndpoint(spec.url)
        val url = normalizeSourceUrl(endpoint.url)
        if (url.isBlank()) return null
        val headers = buildMap {
            putAll(spec.headers)
            putAll(endpoint.headers)
        }
        return spec.copy(url = url, headers = headers)
    }

    override fun setSourceSelection(index: Int) {
        config = config.copy(selectionIndex = index)
    }

    override val sourceUrls: List<String> get() = config.specs.map { it.url }

    @Volatile
    private var lastBundledEpgUrl: String? = null

    override val bundledEpgUrl: String? get() = lastBundledEpgUrl

    override suspend fun getChannels(): List<LiveChannel> = withContext(Dispatchers.IO) {
        // 一次性快照全部配置，volatile 引用保证原子读取：不会混入旧 selectionIndex + 新 URL 等不一致组合。
        val snapshot = config
        val specs = snapshot.specs
        if (specs.isEmpty()) {
            // 全部源加载失败：清空上一份源残留的自带 EPG，避免误用与当前订阅无关的节目单地址。
            lastBundledEpgUrl = null
            throw IOException("请添加自定义直播源地址后重试")
        }
        val orderedSpecs = resolveSourceOrder(specs, snapshot.defaultIndex, snapshot.selectionIndex)
        val singleSelection = snapshot.selectionIndex in specs.indices
        var lastError: Throwable? = null
        var lastLoadError: String? = null
        val collected = mutableListOf<List<LiveChannel>>()
        var firstBundledEpgUrl: String? = null

        orderedSpecs.forEach { spec ->
            try {
                val rawText = fetchSourceText(spec)
                // 源自带的节目单地址（M3U 头部 url-tvg 等）；TXT 源没有该声明，保持 null。
                val sourceBundledEpgUrl = runCatching { extractM3uEpgUrl(rawText) }.getOrNull()
                val channels = parseLiveChannels(rawText)
                    .map { ch ->
                        if (ch.groupName == "电视直播" && snapshot.defaultGroup.isNotBlank()) {
                            ch.copy(groupName = snapshot.defaultGroup)
                        } else {
                            ch
                        }
                    }
                    .withIndex()
                    .map { (i, ch) -> ch.copy(number = i + 1) }
                if (channels.isNotEmpty()) {
                    android.util.Log.i(
                        LIVE_SOURCE_TAG,
                        "【源加载成功】${logSafeUrl(spec.url)} channels=${channels.size} lines=${channels.sumOf { it.lines.size }}",
                    )
                    if (singleSelection) {
                        lastBundledEpgUrl = sourceBundledEpgUrl
                        return@withContext channels
                    }
                    if (firstBundledEpgUrl == null && sourceBundledEpgUrl != null) {
                        firstBundledEpgUrl = sourceBundledEpgUrl
                    }
                    collected += channels
                } else {
                    lastError = IOException("直播源未返回可用频道")
                    lastLoadError = "直播源未返回可用频道"
                    android.util.Log.w(
                        LIVE_SOURCE_TAG,
                        "【源无频道】${logSafeUrl(spec.url)} 解析结果为空（HTML 目录页或格式不识别）",
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error
                lastLoadError = error.message ?: "网络异常"
                android.util.Log.w(
                    LIVE_SOURCE_TAG,
                    "【源加载失败】${logSafeUrl(spec.url)} ${error.message ?: error.javaClass.simpleName}",
                )
            }
        }
        if (collected.isNotEmpty()) {
            val merged = mergeLiveChannels(collected)
            if (merged.isNotEmpty()) {
                lastBundledEpgUrl = firstBundledEpgUrl
                return@withContext merged
            }
        }
        // 全部源加载失败：清空上一份源残留的自带 EPG，避免误用与当前订阅无关的节目单地址。
        lastBundledEpgUrl = null
        throw IOException(
            if (snapshot.defaultIndex in orderedSpecs.indices) {
                "默认直播源及备用源均不可用（${lastLoadError ?: "网络异常"}）"
            } else {
                "所有直播源均加载失败（${lastLoadError ?: "网络异常"}）"
            },
            lastError,
        )
    }

    private suspend fun fetchSourceText(spec: LiveSourceSpec): String {
        val timeoutMs = spec.timeoutSec.takeIf { it > 0 }?.let { it * 1000L }
        return if (timeoutMs != null) {
            withTimeoutOrNull(timeoutMs) { fetcher.fetch(spec) } ?: throw IOException("直播源加载超时")
        } else {
            fetcher.fetch(spec)
        }
    }
}

/**
 * 按「选中订阅 → 默认源优先 → 其余订阅」确定请求顺序；纯函数便于单测锁定下标语义。
 * 选中单个订阅时不再把默认源下标套到单元素列表上。
 */
internal fun <T> resolveSourceOrder(
    all: List<T>,
    defaultIndex: Int,
    selectionIndex: Int,
): List<T> {
    val candidates = if (selectionIndex in all.indices) {
        listOf(all[selectionIndex])
    } else {
        all
    }
    if (selectionIndex in all.indices || defaultIndex !in candidates.indices) return candidates
    return buildList {
        add(candidates[defaultIndex])
        addAll(candidates.filterIndexed { i, _ -> i != defaultIndex })
    }
}

/** 限量读取直播源正文；超过上限直接失败，避免异常订阅把内存打满。 */
internal fun readLimitedLiveSourceText(
    stream: InputStream,
    maxBytes: Long = LIVE_SOURCE_MAX_BYTES,
): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16_384)
    var size = 0L
    while (true) {
        val read = stream.read(buffer)
        if (read <= 0) break
        size += read
        if (size > maxBytes) throw IOException("直播源内容超过体积上限，已跳过解析")
        out.write(buffer, 0, read)
    }
    val data = out.toByteArray()
    // PB-8：与 EPG 同口径的编码兼容解码（XML 声明优先 → UTF-8 严格 → GB18030 回退），
    // 修复 GBK/GB2312 直播订阅固定按 UTF-8 解码导致的频道名乱码。
    // 顺带修正旧实现的 BOM 判定：Byte 有符号，`data[0].toInt() == 0xEF` 恒为 false，
    // 旧 BOM 分支从未生效；decodeTextCompat 内按无符号比较正确跳过 BOM。
    return decodeTextCompat(data)
}

/**
 * 归一化用户输入的直播源地址：手填时常见把文件地址误写成目录（如 `xxx.m3u/`），
 * 直接请求会返回 404 或 HTML 目录页。这里去掉结尾多余的 `/`，
 * 其余（含 query/fragment）保持不变。
 */
internal fun normalizeSourceUrl(raw: String): String = raw.trim().trimEnd('/')
