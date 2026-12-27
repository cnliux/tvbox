package com.tvbox.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withPermit
import java.io.File
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.data.network.NetworkException
import com.tvbox.app.data.network.NetworkRetryPolicy
import com.tvbox.app.data.network.executeCancellable
import com.tvbox.app.domain.parseLiveSourceEndpoint
import java.io.IOException
import java.net.IDN
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Saves plain-text config exports to the public Downloads folder. */
internal class TextFileExporter(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun save(fileName: String, content: String): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TVBox")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("系统下载目录不可用，请检查存储空间")
            try {
                resolver.openOutputStream(uri, "w")?.use { output ->
                    output.write(content.toByteArray(Charsets.UTF_8))
                    output.flush()
                } ?: throw IOException("无法写入下载目录")
                val finished = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                if (resolver.update(uri, finished, null, null) <= 0) {
                    throw IOException("导出未能完成，请重试")
                }
                "下载/TVBox/$fileName"
            } catch (error: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw error
            }
        } else {
            val directory = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "TVBox",
            )
            if (!directory.isDirectory && !directory.mkdirs()) {
                throw IOException("无法创建下载目录，请检查存储权限")
            }
            var outputFile = File(directory, fileName)
            var suffix = 1
            while (!outputFile.createNewFile()) {
                val baseName = fileName.substringBeforeLast(".json").ifBlank { fileName }
                outputFile = File(directory, "$baseName (${suffix++}).json")
            }
            try {
                outputFile.writeText(content, Charsets.UTF_8)
                outputFile.absolutePath
            } catch (error: Exception) {
                outputFile.delete()
                throw error
            }
        }
    }
}

/** 订阅文本拉取的超时口径：沿用既有 60s 读 / 120s 整次调用预算（不是 [com.tvbox.app.data.network.Timeouts] 五档场景之一）。 */
private const val SOURCE_CONFIG_READ_TIMEOUT_MS = 60_000L
private const val SOURCE_CONFIG_CALL_TIMEOUT_MS = 120_000L

/** 导航页里的候选订阅地址并发解析的超时预算：不能让用户干等。 */
private const val PAGE_RESOLVE_TIMEOUT_MS = 8_000L

/** 单次解析最多尝试的候选订阅地址数。 */
private const val MAX_PAGE_CANDIDATES = 8

/** 剪贴板按钮上的订阅地址（站点「复制订阅地址」按钮，如 data-clipboard-text）。 */
private val HTML_CLIPBOARD_URL_REGEX =
    Regex("""(?:data-clipboard-text|data-clipboard|data-url)\s*=\s*["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)

/** 页面里的普通链接。 */
private val HTML_HREF_URL_REGEX = Regex("""href\s*=\s*["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)

/** 页面正文/脚本里裸写的 http(s) 地址。 */
private val HTML_PLAIN_URL_REGEX = Regex("""https?://[^\s"'<>\\]+""")

/** 明显不是订阅内容的静态资源后缀。 */
private val STATIC_ASSET_SUFFIXES = listOf(
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".svg", ".css", ".js", ".mp4", ".m3u8", ".apk",
)

/** 订阅拉取结果：实际生效的地址（导航页解析后可能改写）与响应正文。 */
internal data class FetchedSourceConfig(val url: String, val body: String)

/** 响应是否像 HTML 页面（导航页/发布页/错误页），而不是订阅内容。 */
internal fun looksLikeHtmlPage(body: String): Boolean {
    val trimmed = body.trimStart { it == '\uFEFF' || it.isWhitespace() }
    return trimmed.startsWith("<")
}

/** 响应是否像订阅内容：HTML 页面（导航页/停车页/错误页）不能当作解析成功。 */
internal fun looksLikeSubscriptionPayload(body: String): Boolean {
    val trimmed = body.trimStart { it == '\uFEFF' || it.isWhitespace() }
    return trimmed.isNotEmpty() && !trimmed.startsWith("<")
}

/**
 * 从导航页/发布页 HTML 中提取可能的订阅地址。
 *
 * 不写死任何域名或后缀：优先取页面「复制地址」按钮（data-clipboard-text）里的地址；
 * 没有这类按钮时再退到页面链接里，仅保留看起来像订阅地址的链接（路径含 `/tv`、`tvbox`、
 * `.json`/`.txt`/`.bmp` 或 `/raw/` 等），过滤图片/脚本等静态资源后去重。
 */
internal fun extractSubscriptionUrlsFromHtml(html: String, limit: Int = MAX_PAGE_CANDIDATES): List<String> {
    val clipboard = HTML_CLIPBOARD_URL_REGEX.findAll(html).map { it.groupValues[1] }.toList()
    val primary = clipboard.filterNot { isStaticAssetUrl(it) }
    val candidates = if (primary.isNotEmpty()) {
        primary
    } else {
        (HTML_HREF_URL_REGEX.findAll(html).map { it.groupValues[1] } +
            HTML_PLAIN_URL_REGEX.findAll(html).map { it.groupValues[0] })
            .filter { looksLikeSubscriptionUrl(it) }
            .toList()
    }
    return candidates.asSequence()
        .map { cleanHtmlUrl(it) }
        .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
        .filterNot { isStaticAssetUrl(it) }
        .distinct()
        .take(limit)
        .toList()
}

private fun cleanHtmlUrl(raw: String): String = raw
    .replace("&amp;", "&")
    .replace("&#38;", "&")
    .replace("&#x26;", "&", ignoreCase = true)
    .trim()
    .trimEnd('.', ',', ';', '。', '，', '；', ')', ']', '}', '>', '"', '\'')

private fun isStaticAssetUrl(url: String): Boolean {
    val path = runCatching { url.trim().toHttpUrlOrNull()?.encodedPath }.getOrNull()?.lowercase() ?: return false
    return STATIC_ASSET_SUFFIXES.any { path.endsWith(it) }
}

private fun looksLikeSubscriptionUrl(url: String): Boolean {
    val parsed = runCatching { url.trim().toHttpUrlOrNull() }.getOrNull() ?: return false
    val path = parsed.encodedPath.lowercase()
    val host = parsed.host.lowercase()
    return path == "/tv" ||
        path == "/tv/" ||
        path.contains("tvbox") ||
        path.contains("/raw/") ||
        host.contains("tvbox") ||
        path.endsWith(".json") ||
        path.endsWith(".txt") ||
        path.endsWith(".bmp")
}

/** 展示用主机名：punycode 还原成中文，便于提示用户解析到的地址。 */
internal fun displayHostOf(url: String): String {
    val host = runCatching { url.trim().toHttpUrlOrNull()?.host }.getOrNull().orEmpty()
    if (host.isEmpty()) return url
    return runCatching { IDN.toUnicode(host) }.getOrDefault(host)
}

/**
 * 订阅请求的 UA 口径（对齐 FongMi `Decoder.load`：不伪造浏览器 UA）。
 *
 * 优先级：行内 `url|User-Agent=xxx` > 用户显式配置的全局 UA > `null`（不发送 UA）。
 * 返回 `null` 时由 OkHttp 自带 `okhttp/<version>`——饭太硬这类发布页按 UA 分流：
 * 浏览器 UA 只会被 302 到导航页，okhttp UA 才直接返回真订阅（伪图片 BMP）。
 */
internal fun subscriptionUserAgent(
    inlineHeaders: Map<String, String>,
    configuredUserAgent: String,
): String? = inlineHeaders.entries
    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
    ?.value
    ?.takeIf { it.isNotBlank() }
    ?: configuredUserAgent.trim().takeIf { it.isNotEmpty() }

/**
 * 构造订阅请求：`userAgent` 为 `null` 时不写 UA 头，由 OkHttp 自带 `okhttp/<version>`
 * （与 FongMi `Decoder.load` 同口径；饭太硬 `/tv` 只对 `okhttp` 前缀的 UA 返回真订阅）。
 */
internal fun subscriptionRequest(
    url: String,
    userAgent: String?,
    otherHeaders: Map<String, String>,
): okhttp3.Request = okhttp3.Request.Builder()
    .url(url)
    .apply {
        if (userAgent != null) header("User-Agent", userAgent)
        otherHeaders.forEach { (key, value) -> header(key, value) }
    }
    .build()

/** Fetches a remote configuration text over plain HTTP(S), used by the paste/URL import dialog. */
internal class SourceConfigFetcher {
    private val client = HttpClients.default.newBuilder()
        // 订阅文本可能较大且允许慢速，沿用既有读超时并给整次调用更长上限。
        .readTimeout(SOURCE_CONFIG_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(SOURCE_CONFIG_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    /** 拉取订阅文本；若地址是导航页则自动解析出真正的订阅地址。 */
    suspend fun fetch(url: String): String = fetchResolved(url).body

    /**
     * 拉取订阅并返回实际生效地址。
     *
     * 地址返回的是导航页/发布页（HTML）时，从页面里解析候选订阅地址并并发尝试，
     * 取第一个真正像订阅内容的响应（不写死任何域名或后缀）；都失败才报错。
     */
    suspend fun fetchResolved(url: String): FetchedSourceConfig = withContext(Dispatchers.IO) {
        val normalized = url.trim()
        if (!normalized.startsWith("http://", ignoreCase = true) &&
            !normalized.startsWith("https://", ignoreCase = true)
        ) {
            throw IOException("订阅地址必须以 http:// 或 https:// 开头")
        }
        // 订阅地址支持行内头部参数（`url|User-Agent=xxx`）：行内值优先，其次用户显式配置的全局 UA；
        // 都没有就不发 UA，由 OkHttp 自带 `okhttp/x`（与 FongMi `Decoder.load` 同口径，见 [subscriptionUserAgent]）。
        val endpoint = parseLiveSourceEndpoint(normalized)
        val userAgent = subscriptionUserAgent(
            endpoint.headers,
            com.tvbox.app.data.network.GlobalUserAgent.configured,
        )
        val otherHeaders = endpoint.headers.filterNot { it.key.equals("User-Agent", ignoreCase = true) }
        val body = try {
            fetchBody(endpoint.url, userAgent, otherHeaders, NetworkRetryPolicy.IdempotentGet)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val reason = when (error) {
                is NetworkException.Http -> "HTTP ${error.statusCode}"
                else -> "网络不可用"
            }
            throw IOException("获取订阅失败：$reason（${displayHostOf(endpoint.url)}）", error)
        }
        if (!looksLikeHtmlPage(body)) return@withContext FetchedSourceConfig(endpoint.url, body)
        val resolved = resolveSubscriptionPage(endpoint.url, body, userAgent, otherHeaders)
        resolved ?: throw IOException(
            "该地址返回的是网页（导航页），未在页面中找到可用订阅地址（${displayHostOf(endpoint.url)}）",
        )
    }

    /** 导航页里的候选订阅地址并发竞速：任一候选返回非 HTML 内容即采用，其余请求立即取消。 */
    private suspend fun resolveSubscriptionPage(
        pageUrl: String,
        html: String,
        userAgent: String?,
        otherHeaders: Map<String, String>,
    ): FetchedSourceConfig? {
        val candidates = extractSubscriptionUrlsFromHtml(html).filter { it != pageUrl }
        if (candidates.isEmpty()) return null
        return coroutineScope {
            val results = Channel<FetchedSourceConfig>(Channel.UNLIMITED)
            val gate = kotlinx.coroutines.sync.Semaphore(MAX_PAGE_FETCH_CONCURRENCY)
            val jobs = candidates.map { candidate ->
                launch {
                    val body = try {
                        gate.withPermit {
                            withTimeoutOrNull(PAGE_RESOLVE_TIMEOUT_MS) {
                                fetchBody(candidate, userAgent, otherHeaders, NetworkRetryPolicy.None, PAGE_CANDIDATE_MAX_BYTES)
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        null
                    } ?: return@launch
                    if (looksLikeSubscriptionPayload(body)) {
                        results.trySend(FetchedSourceConfig(candidate, body))
                    }
                }
            }
            val first = withTimeoutOrNull(PAGE_RESOLVE_TIMEOUT_MS) { results.receive() }
            jobs.forEach { it.cancel() }
            first
        }
    }

    private suspend fun fetchBody(
        url: String,
        userAgent: String?,
        otherHeaders: Map<String, String>,
        retryPolicy: NetworkRetryPolicy,
        maxBytes: Long = MAX_PAYLOAD_BYTES,
    ): String {
        // 与 TVBox Decoder 同口径：跟随重定向、UA 标识、BOM 去除、20MB 上限。
        // userAgent 为 null 时不写 UA 头，OkHttp 会自带 `okhttp/<version>`（FongMi 行为）。
        val request = subscriptionRequest(url, userAgent, otherHeaders)
        try {
            return client.executeCancellable(request, retryPolicy).use { response ->
                val body = response.body
                val stream = body.byteStream()
                var buffer = ByteArray(16_384)
                var size = 0
                var bufferOut = java.io.ByteArrayOutputStream()
                // 预分配按 20MB 上限截断：服务端 Content-Length 可能虚报成几百 MB/GB，
                // 直接按它预分配会先 OOM，等不到下面的大小校验。
                if (body.contentLength() > 0) {
                    bufferOut = java.io.ByteArrayOutputStream(
                        body.contentLength().coerceAtMost(maxBytes).toInt(),
                    )
                }
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    size += read
                    if (size > maxBytes) {
                        throw IOException("订阅内容超过大小上限，请检查订阅地址")
                    }
                    bufferOut.write(buffer, 0, read)
                }
                var data = bufferOut.toByteArray()
                // BOM 按无符号比较（Kotlin Byte 有符号，data[0].toInt() == 0xEF 恒为 false，
                // 与 PB-8 在 decodeTextCompat 修复的同款问题）：否则 UTF-8 BOM 永远剥不掉。
                if (data.size >= 3 &&
                    (data[0].toInt() and 0xFF) == 0xEF &&
                    (data[1].toInt() and 0xFF) == 0xBB &&
                    (data[2].toInt() and 0xFF) == 0xBF
                ) {
                    val stripped = ByteArray(data.size - 3)
                    System.arraycopy(data, 3, stripped, 0, stripped.size)
                    data = stripped
                }
                String(data, Charsets.UTF_8)
            }
        } catch (error: NetworkException.Http) {
            throw IOException("获取订阅失败：HTTP ${error.statusCode}", error)
        }
    }

    private companion object {
        const val MAX_PAYLOAD_BYTES = 20L * 1024 * 1024
        const val PAGE_CANDIDATE_MAX_BYTES = 4L * 1024 * 1024
        const val MAX_PAGE_FETCH_CONCURRENCY = 3
    }
}
