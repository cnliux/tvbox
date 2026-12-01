package com.tvbox.app.data

import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.data.network.NetworkException
import com.tvbox.app.data.network.NetworkRetryPolicy
import com.tvbox.app.data.network.executeCancellable
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.domain.extractM3uEpgUrl
import com.tvbox.app.domain.parseLiveChannels
import com.tvbox.app.domain.parseLiveSourceEndpoint
import com.tvbox.app.domain.withFallbackUserAgent
import com.tvbox.app.util.logSafeUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

private const val LIVE_SOURCE_TAG = "TVBoxLiveSource"

/** 单个直播订阅的最大读取量：误填成目录页或超大文件时避免整份文本进入内存。 */
internal const val LIVE_SOURCE_MAX_BYTES = 20L * 1024L * 1024L

// 契约已迁移到 domain；保留同包别名，确保既有 import 与 public API 不变。
typealias LiveRepository = com.tvbox.app.domain.LiveRepository

class DefaultLiveRepository : LiveRepository {
    // 将直播订阅配置打包为不可变快照，以单个 volatile 引用读写，避免旧 selectionIndex 配合新 URL 列表等交叉不一致状态。
    private data class Config(
        val urls: List<String>,
        val defaultGroup: String,
        val defaultIndex: Int,
        val selectionIndex: Int,
    )
    @Volatile
    private var config = Config(emptyList(), "", -1, -1)

    override fun setSourceConfig(customUrls: List<String>, defaultGroup: String, defaultIndex: Int) {
        val previous = config
        val previousUrls = previous.urls
        val previousSelection = previous.selectionIndex
        // 归一化/去空/去重一次性完成：展示标签、默认源与选中源共用同一份索引，不再出现错位。
        val normalized = customUrls.map(::normalizeSourceUrl).filter { it.isNotBlank() }.distinct()
        val defaultUrl = customUrls.getOrNull(defaultIndex)?.let(::normalizeSourceUrl)
        val selectedUrl = previousSelection.takeIf { it >= 0 }?.let { previousUrls.getOrNull(it) }
        config = Config(
            urls = normalized,
            defaultGroup = defaultGroup,
            defaultIndex = defaultUrl?.let { normalized.indexOf(it) } ?: -1,
            selectionIndex = selectedUrl?.let { normalized.indexOf(it) } ?: -1,
        )
    }

    override fun setSourceSelection(index: Int) {
        config = config.copy(selectionIndex = index)
    }

    override val sourceUrls: List<String> get() = config.urls

    @Volatile
    private var lastBundledEpgUrl: String? = null

    override val bundledEpgUrl: String? get() = lastBundledEpgUrl

    override suspend fun getChannels(): List<LiveChannel> = withContext(Dispatchers.IO) {
        // 一次性快照全部配置，volatile 引用保证原子读取：不会混入旧 selectionIndex + 新 URL 等不一致组合。
        val snapshot = config
        val allUrls = snapshot.urls
        if (allUrls.isEmpty()) {
            // 全部源加载失败：清空上一份源残留的自带 EPG，避免误用与当前订阅无关的节目单地址。
        lastBundledEpgUrl = null
        throw IOException("请添加自定义直播源地址后重试")
        }
        val orderedUrls = resolveSourceOrder(allUrls, snapshot.defaultIndex, snapshot.selectionIndex)
        var lastError: Throwable? = null
        var lastLoadError: String? = null

        orderedUrls.forEach { sourceUrl ->
            try {
                // 订阅地址支持行内参数（`url|User-Agent=xxx`），行内 UA 优先，其次全局自定义 UA；
                // 部分源服务器校验 UA/Referer，缺省请求头会导致订阅无效。
                val endpoint = parseLiveSourceEndpoint(sourceUrl)
                val request = Request.Builder()
                    .url(endpoint.url)
                    .apply {
                        val headers = endpoint.headers.withFallbackUserAgent(
                            com.tvbox.app.data.network.GlobalUserAgent.value,
                        )
                        headers.forEach { (key, value) -> header(key, value) }
                    }
                    .build()
                val rawText = try {
                    HttpClients.default.executeCancellable(request, NetworkRetryPolicy.IdempotentGet)
                        .use { response -> readLimitedLiveSourceText(response.body.byteStream()) }
                } catch (error: NetworkException.Http) {
                    lastError = IOException("直播源加载失败：${error.statusCode}")
                    lastLoadError = "直播源加载失败（HTTP ${error.statusCode}）"
                    android.util.Log.w(LIVE_SOURCE_TAG, "【源加载失败】${logSafeUrl(endpoint.url)} HTTP ${error.statusCode}")
                    return@forEach
                }
                // 源自带的节目单地址（M3U 头部 url-tvg 等）；TXT 源没有该声明，保持 null。
                // 注意：多源回退时只有「最终成功返回 channels 的那个源」的自带 EPG 才能成为最终值，
                // 后续失败的源不得覆盖已成功源的值（见下方成功分支）。
                val sourceBundledEpgUrl = runCatching { extractM3uEpgUrl(rawText) }.getOrNull()
                val channels = parseLiveChannels(rawText)
                    .map { ch ->
                        if (ch.groupName == "电视直播" && snapshot.defaultGroup.isNotBlank()) ch.copy(groupName = snapshot.defaultGroup) else ch
                    }
                    .withIndex()
                    .map { (i, ch) -> ch.copy(number = i + 1) }
                if (channels.isNotEmpty()) {
                    android.util.Log.i(
                        LIVE_SOURCE_TAG,
                        "【源加载成功】${logSafeUrl(endpoint.url)} channels=${channels.size} lines=${channels.sumOf { it.lines.size }}",
                    )
                    // 只有「最终成功返回 channels 的这个源」的自带 EPG 才是最终值；多源回退时
                    // 前序成功源若被丢弃，其 EPG 也会在此处被最终源覆盖。
                    lastBundledEpgUrl = sourceBundledEpgUrl
                    return@withContext channels
                }
                lastError = IOException("直播源未返回可用频道")
                lastLoadError = "直播源未返回可用频道"
                android.util.Log.w(LIVE_SOURCE_TAG, "【源无频道】${logSafeUrl(sourceUrl)} 解析结果为空（HTML 目录页或格式不识别）")
                // 全部源加载失败：清空上一份源残留的自带 EPG，避免误用与当前订阅无关的节目单地址。
        lastBundledEpgUrl = null
        throw IOException("直播源未返回可用频道")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error
            }
        }
        // 全部源加载失败：清空上一份源残留的自带 EPG，避免误用与当前订阅无关的节目单地址。
        lastBundledEpgUrl = null
        throw IOException(
            if (snapshot.defaultIndex in orderedUrls.indices) {
                "默认直播源及备用源均不可用（${lastLoadError ?: "网络异常"}）"
            } else {
                "所有直播源均加载失败（${lastLoadError ?: "网络异常"}）"
            },
            lastError,
        )
    }
}

/**
 * 按「选中订阅 → 默认源优先 → 其余订阅」确定请求顺序；纯函数便于单测锁定下标语义。
 * 选中单个订阅时不再把默认源下标套到单元素列表上。
 */
internal fun resolveSourceOrder(
    allUrls: List<String>,
    defaultIndex: Int,
    selectionIndex: Int,
): List<String> {
    val candidates = if (selectionIndex in allUrls.indices) {
        listOf(allUrls[selectionIndex])
    } else {
        allUrls
    }
    if (selectionIndex in allUrls.indices || defaultIndex !in candidates.indices) return candidates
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
