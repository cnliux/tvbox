package com.tvbox.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.tvbox.app.data.network.NetworkException
import com.tvbox.app.data.network.executeCancellable
import com.tvbox.app.spider.RuleVideoDecision
import com.tvbox.app.spider.SpiderProxyServer
import com.tvbox.app.spider.WebRuleRegistry
import com.tvbox.app.spider.WebRuleSet
import com.tvbox.app.util.TLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * P2P 播放链接（磁力 / 电骡 / 迅雷）识别与归一化。
 *
 * 生态里部分站点（BT 资源站、磁力索引站）的 vod_play_url 直接是 `magnet:?xt=urn:btih:…`、
 * `thunder://<base64>`、`ed2k://|file|…`。ExoPlayer 没有 BT 引擎，直接喂必然报
 * 「unrecognized scheme / 容器不支持」，用户会误判成「源失效」去换源。
 * 这里统一识别并归一化成 magnet/ed2k 链接，由播放页给出「复制链接 / 外部播放器打开」出口。
 */
internal object P2pLink {
    private val MAGNET = Regex("^magnet:\\?", RegexOption.IGNORE_CASE)
    private val ED2K = Regex("^ed2k://", RegexOption.IGNORE_CASE)
    private val THUNDER = Regex("^thunder://", RegexOption.IGNORE_CASE)

    /** 归一化成可交给外部 BT 客户端的链接；非 P2P 链接返回 null。 */
    fun of(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        // 先整串判定：ed2k 自身用 `|` 分隔字段（`ed2k://|file|a.mp4|…`），
        // 先按 `|` 切分会把合法电骡链接切碎。
        matchWhole(text)?.let { return it }
        if (!text.contains('|')) return null
        for (candidate in text.split('|')) {
            matchWhole(candidate.trim())?.let { return it }
        }
        return null
    }

    private fun matchWhole(value: String): String? = when {
        MAGNET.containsMatchIn(value) -> value
        ED2K.containsMatchIn(value) -> value
        THUNDER.containsMatchIn(value) -> decodeThunder(value)
        else -> null
    }

    /**
     * `thunder://` 是 `base64("AA" + 真实地址 + "ZZ")` 的迅雷私有包装，
     * 解出 BT/电骡/HTTP 地址后交给外部客户端；解不出返回 null。
     */
    private fun decodeThunder(link: String): String? = runCatching {
        val payload = link.substringAfter("thunder://").trim()
            .replace('-', '+')
            .replace('_', '/')
        if (payload.isEmpty()) return@runCatching null
        val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
        val decoded = String(
            android.util.Base64.decode(padded, android.util.Base64.DEFAULT),
            Charsets.UTF_8,
        ).removePrefix("AA").removeSuffix("ZZ").trim()
        decoded.takeIf {
            MAGNET.containsMatchIn(it) || ED2K.containsMatchIn(it) || it.startsWith("http", ignoreCase = true)
        }
    }.getOrNull()
}

/** 嗅探结果：视频直链 + WebView 实际请求时携带的头（Referer 等防盗链信息随请求下发）。 */
internal data class SniffResult(val url: String, val headers: Map<String, String>)

/** 解析后的播放目标：直链 + 需随播放请求下发的 header（MediaItem.requestMetadata）。
 *  [mime] 为探测到的容器类型（m3u8/flv/ts 等），非空时经 MediaItem.mimeType 让 ExoPlayer
 *  选对 MediaSource/抽取器，规避无扩展名地址触发 E-301「容器/编码不支持」。 */
internal data class PlaybackTarget(
    val url: String,
    val headers: Map<String, String>,
    val mime: String = "",
)

internal data class PlaybackVariant(
    val label: String,
    val target: PlaybackTarget,
)

internal data class PlaybackVariants(
    val variants: List<PlaybackVariant>,
    val selectedIndex: Int,
) {
    val selected: PlaybackVariant
        get() = variants[selectedIndex.coerceIn(0, variants.lastIndex)]
}

/** 当前播放请求的兜底 UA：播放作用域 UA 优先，其次全局 UA，空则内置默认（保留域强制内置）。 */
internal fun playbackFallbackUserAgent(host: String): String =
    com.tvbox.app.data.network.GlobalUserAgent.playbackForHost(host)
        .takeIf { it.isNotBlank() }
        ?: com.tvbox.app.domain.UserAgentSetting.Default

/**
 * 归一化播放请求头：
 * - 去掉空键/空值，裁剪首尾空白；
 * - `ua` 别名统一成 `User-Agent`（生态 header 常见写法，Media3 只认 User-Agent）；
 * - 同名键大小写不敏感去重（先出现者优先）。
 */
internal fun normalizePlaybackHeaders(raw: Map<String, String>): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    raw.forEach { (key, value) ->
        val k = key.trim()
        val v = value.trim()
        if (k.isEmpty() || v.isEmpty()) return@forEach
        val normalized = if (k.equals("ua", ignoreCase = true)) "User-Agent" else k
        if (result.keys.any { it.equals(normalized, ignoreCase = true) }) return@forEach
        result[normalized] = v
    }
    return result
}

/**
 * 播放目标补齐 User-Agent：已有 UA（含 `ua` 别名）则归一化后保留，缺失时按目标域补兜底 UA。
 * 与 [headerAwareMediaSourceFactory] 的双保险：即使调用方绕过工厂直接用 header，也拿得到 UA。
 */
internal fun PlaybackTarget.withFallbackPlaybackUserAgent(): PlaybackTarget {
    val normalized = normalizePlaybackHeaders(headers)
    if (normalized.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
        return copy(headers = normalized)
    }
    val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
    return copy(headers = normalized + ("User-Agent" to playbackFallbackUserAgent(host)))
}

/**
 * 把集地址解析为可播放目标（PlayerScreen 用）：
 * - 普通直链 / tvbox-play 直链包装：直接返回（带 header）；
 * - 嗅探包装（parse=1）：WebView 嗅探；[allowSniff]=false 时不嗅探返回 null。
 * - 嗅探失败返回 null（调用方保留占位地址走既有错误出口）。
 */
/**
 * 一集多源：站点可能把多个地址用 `|` 拼成一串（FongMi 的 Url bean 同口径）。
 * 整串交给播放器会请求带 `|` 的非法地址，CDN 常回 403/500；这里取第一个 http(s) 地址。
 */
internal fun firstUrlOf(raw: String): String {
    if (!raw.contains('|')) return raw
    val parts = raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size <= 1) return raw.trim()
    return parts.firstOrNull { it.startsWith("http://", true) || it.startsWith("https://", true) } ?: parts.first()
}

/**
 * 页面型播放地址：部分 spider 返回的是播放页却漏标 `parse=1`，直接当直链播会被页面服务器 403/500。
 * 只认明确的页面后缀或 `/play` 路径，避免把无扩展名的 HLS 直链误判成页面。
 */
internal fun looksLikePlayPage(url: String): Boolean {
    val path = runCatching { java.net.URI(url).path.orEmpty() }.getOrNull().orEmpty().lowercase()
    if (path.isEmpty()) return false
    if (path.endsWith(".html") || path.endsWith(".htm") || path.endsWith(".php") ||
        path.endsWith(".aspx") || path.endsWith(".jsp")
    ) {
        return true
    }
    // 按路径段匹配，避免 `/player/xx.mp4` 这类被 `/play` 子串误伤。
    return path.trim('/').split('/').any { it == "play" || it.startsWith("play-") || it.startsWith("play_") }
}

/** 页面静态提取的最大读取字节数：播放页通常几十 KB，2MB 足够且不会把大文件读进内存。 */
private const val MAX_PAGE_BYTES = 2L * 1024 * 1024

/** `.strm` 文件最大读取字节数：只取首行地址，64KB 足够。 */
private const val MAX_STRM_BYTES = 64 * 1024

/**
 * 解析 `.strm` 文件：对齐 FongMi `Strm` Extractor，取首行（非空、非 `#` 注释）作为播放地址。
 *
 * 支持 `content://`（文件选择器）、`file://`、本地绝对路径与 http(s) 远程 strm。
 * 返回 null 表示不是 strm 或解析失败，调用方继续按普通地址处理。
 */
private fun readBoundedText(input: java.io.InputStream, maxBytes: Int): String {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        val allowed = minOf(read, maxBytes - total)
        if (allowed > 0) out.write(buffer, 0, allowed)
        total += read
        if (total >= maxBytes) break
    }
    return String(out.toByteArray(), Charsets.UTF_8)
}

private suspend fun resolveStrmTarget(context: Context, rawUrl: String): String? = withContext(Dispatchers.IO) {
    val decodedPlay = com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)
    val decoded = decodedPlay?.url ?: rawUrl
    val path = decoded.substringBefore('?').substringBefore('#')
    if (!path.endsWith(".strm", ignoreCase = true)) return@withContext null
    runCatching {
        val text = when {
            decoded.startsWith("content://", ignoreCase = true) -> context.contentResolver
                .openInputStream(android.net.Uri.parse(decoded))
                ?.use { input -> readBoundedText(input, MAX_STRM_BYTES) }
                .orEmpty()

            decoded.startsWith("file://", ignoreCase = true) -> {
                val file = android.net.Uri.parse(decoded).path?.let { java.io.File(it) } ?: return@runCatching null
                if (!file.isFile) return@runCatching null
                file.inputStream().use { input -> readBoundedText(input, MAX_STRM_BYTES) }
            }

            decoded.startsWith("http", ignoreCase = true) -> {
                val builder = okhttp3.Request.Builder().url(decoded).get()
                decodedPlay?.headers?.forEach { (key, value) -> builder.header(key, value) }
                com.tvbox.app.data.network.HttpClients.content.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) return@runCatching null
                    response.peekBody(MAX_STRM_BYTES.toLong()).string()
                }
            }

            else -> {
                val file = java.io.File(decoded)
                if (!file.isFile) return@runCatching null
                file.inputStream().use { input -> readBoundedText(input, MAX_STRM_BYTES) }
            }
        }
        text.lineSequence().map(String::trim)
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
    }.onFailure { TLog.w("PlaybackSniffer") { "strm 解析失败(${it.javaClass.simpleName})" } }.getOrNull()
}

/** 页面内媒体直链特征（含 JSON 转义前的形态；读取后会先还原 `\/` 再匹配）。 */
private val PAGE_MEDIA_URL_REGEX = Regex(
    "https?://[^\\s\"'<>\\\\]{6,}?\\.(?:m3u8|mp4|mpd|flv)(?:\\?[^\\s\"'<>\\\\]*)?",
    RegexOption.IGNORE_CASE,
)

/**
 * 从播放页 HTML 里挑出当前集的媒体直链（纯函数，便于单测）。
 *
 * 优先取 json-ld 的 `contentUrl` 或 player 配置里的 `"url":"..."`（当前集），
 * 再退回页面里第一个候选，避免误取广告或下一集（`url_next`）。
 */
internal fun pickPageMediaUrl(html: String): String? {
    if (html.isEmpty()) return null
    val text = html.replace("\\/", "/")
    val matches = PAGE_MEDIA_URL_REGEX.findAll(text).toList()
    if (matches.isEmpty()) return null
    val preferred = matches.firstOrNull { match ->
        val head = text.substring(maxOf(0, match.range.first - 120), match.range.first)
        head.contains("contentUrl", ignoreCase = true) || head.contains("\"url\":", ignoreCase = true)
    }
    return (preferred ?: matches.first()).value
}

/**
 * MacCMS 系播放页（如 `csp_XBPQ` 返回的 `.../vod/play/id/...html`）的静态直链提取。
 *
 * 这类页面把当前集的 m3u8 直接写在 HTML/JS 里（json-ld 的 `contentUrl`、player 配置的 `"url":"..."`），
 * 不需要执行脚本。老盒子/无点击脚本时 WebView 嗅探经常超时，先用静态提取兜底；提取不到再走嗅探。
 */
private suspend fun extractPageMediaUrl(pageUrl: String, headers: Map<String, String>): String? =
    withContext(Dispatchers.IO) {
        if (!pageUrl.startsWith("http", ignoreCase = true)) return@withContext null
        runCatching {
            val builder = okhttp3.Request.Builder().url(pageUrl).get()
            pageRequestHeaders(pageUrl, headers).forEach { (key, value) -> builder.header(key, value) }
            com.tvbox.app.data.network.HttpClients.content.executeCancellable(builder.build()).use { response ->
                val body = response.peekBody(MAX_PAGE_BYTES).string()
                pickPageMediaUrl(body)
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            if (error is NetworkException.Http) {
                // 把真实状态带出去：播放页 403/404 与「页面里没有直链」是两回事，提示不能都写成解析失败。
                com.tvbox.app.spider.SpiderRuntime.setLastFailureHint("播放页 HTTP ${error.statusCode}")
            }
            TLog.e("PlaybackSniffer") { "播放页静态提取失败(${error.javaClass.simpleName})" }
        }.getOrNull()
    }

/**
 * 并行提取多个候选播放页的静态直链：首个命中即返回并取消其余请求，
 * 避免一个慢/挂的代理页把起播拖到超时。
 */
private suspend fun firstPageMediaUrl(
    targets: List<Pair<String, Map<String, String>>>,
): Pair<String, Map<String, String>>? {
    if (targets.isEmpty()) return null
    if (targets.size == 1) {
        val (url, headers) = targets[0]
        return extractPageMediaUrl(url, headers)?.let { it to headers }
    }
    return coroutineScope {
        val result = CompletableDeferred<Pair<String, Map<String, String>>?>()
        val jobs = targets.map { (candidateUrl, candidateHeaders) ->
            launch {
                val media = extractPageMediaUrl(candidateUrl, candidateHeaders)
                if (media != null) result.complete(media to candidateHeaders)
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

/**
 * 播放页请求头：按浏览器口径补齐 UA / Referer。
 *
 * 部分站点（如农民源 `vip.wwgz.cn:5200`）对无 UA 或非浏览器 UA 的请求直接返回 **200 空 body**，
 * 只按 `isSuccessful` 判断会拿到 0 字节页面，静态提取被误判成「页面无直链」。
 * 站点给了 UA/Referer 就原样保留，缺失时才补兜底值（Referer 取页面自身 origin）。
 */
internal fun pageRequestHeaders(pageUrl: String, headers: Map<String, String>): Map<String, String> {
    val normalized = normalizePlaybackHeaders(headers)
    val uri = runCatching { java.net.URI(pageUrl) }.getOrNull()
    val host = uri?.host.orEmpty()
    val result = LinkedHashMap<String, String>(normalized)
    if (normalized.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
        result["User-Agent"] = playbackFallbackUserAgent(host)
    }
    if (normalized.keys.none { it.equals("Referer", ignoreCase = true) } && host.isNotEmpty()) {
        val port = if (uri?.port != null && uri.port > 0) ":${uri.port}" else ""
        result["Referer"] = "${uri?.scheme ?: "https"}://$host$port/"
    }
    return result
}

internal suspend fun resolvePlaybackTarget(
    context: Context,
    rawUrl: String,
    allowSniff: Boolean,
): PlaybackTarget? {
    if (rawUrl.isBlank()) return null
    // 离线缓存文件（应用私有目录）：绕过本地回环 HTTP 代理，直接交给 ExoPlayer 的 FileDataSource，
    // 否则 HLS 相对分片地址不带代理 token 会被 /file/ 端点拒绝。
    if (isOfflineDownloadFileUrl(rawUrl)) {
        val normalized = rawUrl.trim()
        val mime = offlineLocalMediaMime(normalized)
        return PlaybackTarget(url = normalized, headers = emptyMap(), mime = mime)
            .withFallbackPlaybackUserAgent()
    }
    // 每次解析前清掉上一轮的失败线索，避免把上一条线路的 HTTP 状态贴到这次失败上。
    com.tvbox.app.spider.SpiderRuntime.setLastFailureHint(null)
    com.tvbox.app.spider.SpiderRuntime.setLastPlaybackMessage(null)
    // 磁力/电骡/迅雷链接不是 HTTP 资源，探测与嗅探都无意义（由播放页转外部客户端）。
    if (P2pLink.of(rawUrl) != null) return null
    // YouTube / TVBus 需要专门的解析与播放引擎（FongMi 分别用 newpipe 与 tvbus core），
    // 当前版本未集成。这里给出明确原因，而不是让播放器报「容器/编码不支持」。
    val scheme = rawUrl.substringBefore(':').lowercase()
    val host = runCatching { java.net.URI(rawUrl).host.orEmpty().lowercase() }.getOrDefault("")
    if (scheme == "youtube" || scheme == "tvbus" || host.endsWith("youtube.com") || host == "youtu.be") {
        com.tvbox.app.spider.SpiderRuntime.setLastPlaybackMessage(
            if (scheme == "tvbus") "TVBus 源需要 P2P 播放模块，当前版本暂不支持"
            else "YouTube 链接需要 YouTube 解析模块，当前版本暂不支持",
        )
        return null
    }
    // FongMi Strm Extractor：`.strm` 文件本身不是媒体，内容首行才是真正的地址。
    // 本地文件站、网盘挂载、部分 CMS 都用这种写法，不解析会直接报「容器不支持」。
    resolveStrmTarget(context, rawUrl)?.let { strmTarget ->
        val normalized = SpiderProxyServer.normalizePlaybackUrl(firstUrlOf(strmTarget))
        if (allowSniff && looksLikePlayPage(normalized)) return resolvePageTarget(context, normalized, emptyMap())
        return PlaybackTarget(url = normalized, headers = emptyMap(), mime = probeVodContainerMime(normalized))
            .withFallbackPlaybackUserAgent()
    }
    val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)
    if (decoded == null) {
        val normalized = SpiderProxyServer.normalizePlaybackUrl(firstUrlOf(rawUrl))
        // 未包装的地址也可能是播放页：MacCMS 系（csp_XBPQ 等）详情直接把 `.../play/...html` 当集地址，
        // 直接交给播放器会拿到 HTML，必然报 E-301「容器/编码不支持」，这里按页面还原直链。
        if (allowSniff && looksLikePlayPage(normalized)) {
            return resolvePageTarget(context, normalized, emptyMap())
        }
        return PlaybackTarget(url = normalized, headers = emptyMap(), mime = probeVodContainerMime(normalized))
            .withFallbackPlaybackUserAgent()
    }
    if (!decoded.needsSniff && !(allowSniff && looksLikePlayPage(decoded.url))) {
        val normalized = SpiderProxyServer.normalizePlaybackUrl(firstUrlOf(decoded.url))
        val headers = normalizePlaybackHeaders(decoded.headers)
        // playerContent 声明的 format（如哔哩哔哩 DASH 的 application/dash+xml）优先于容器探测。
        val mime = decoded.mime.ifBlank { probeVodContainerMime(normalized, headers) }
        return PlaybackTarget(
            url = normalized,
            headers = headers,
            mime = mime,
        ).withFallbackPlaybackUserAgent()
    }
    if (!allowSniff) return null
    return resolvePageTarget(
        context = context,
        pageUrl = decoded.url,
        baseHeaders = decoded.headers,
        flag = decoded.flag,
        parseDirective = decoded.parseDirective,
        clickScript = decoded.clickScript,
        timeoutSec = decoded.timeoutSec,
        mime = decoded.mime,
    )
}

/**
 * 解析当前集的可选清晰度：多候选包装并行解析为可播放目标（保持候选顺序），失败候选跳过；
 * 单地址/旧包装/嗅探包装保持原 [resolvePlaybackTarget] 行为并返回单候选。
 */
internal suspend fun resolvePlaybackVariants(
    context: Context,
    rawUrl: String,
    allowSniff: Boolean,
    bypassCache: Boolean = false,
): PlaybackVariants? {
    if (rawUrl.isBlank()) return null
    val cacheKey = PlaybackTargetCache.key(rawUrl)
    if (!bypassCache) PlaybackTargetCache.get(cacheKey)?.let { return it }
    val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)
    if (decoded != null && decoded.qualities.size > 1 && !decoded.needsSniff) {
        val mainIndex = decoded.qualities.indexOfFirst { it.url == decoded.url }
            .takeIf { it >= 0 } ?: decoded.qualities.lastIndex
        val resolved = coroutineScope {
            decoded.qualities.mapIndexed { index, quality ->
                async {
                    val single = com.tvbox.app.spider.PlaybackPlayUrl.encode(
                        url = quality.url,
                        headers = decoded.headers,
                        needsSniff = false,
                        flag = decoded.flag,
                        parseDirective = decoded.parseDirective,
                        clickScript = decoded.clickScript,
                        timeoutSec = decoded.timeoutSec,
                        lineId = decoded.lineId,
                        mime = decoded.mime,
                    )
                    val target = resolvePlaybackTarget(context, single, allowSniff)
                    if (target == null) {
                        null
                    } else {
                        index to PlaybackVariant(quality.label.ifBlank { "清晰度 ${index + 1}" }, target)
                    }
                }
            }.awaitAll()
        }
        val variants = mutableListOf<PlaybackVariant>()
        var selectedIndex = -1
        resolved.forEach { entry ->
            if (entry == null) return@forEach
            if (entry.first == mainIndex) selectedIndex = variants.size
            variants.add(entry.second)
        }
        if (variants.isEmpty()) return null
        return PlaybackVariants(
            variants = variants,
            selectedIndex = if (selectedIndex >= 0) selectedIndex else variants.lastIndex,
        ).also { PlaybackTargetCache.put(cacheKey, it) }
    }
    val target = resolvePlaybackTarget(context, rawUrl, allowSniff) ?: return null
    return PlaybackVariants(listOf(PlaybackVariant("默认", target)), 0)
        .also { PlaybackTargetCache.put(cacheKey, it) }
}

/** 应用私有目录下的离线缓存文件 URI（file://.../vod_downloads/...）。 */
internal fun isOfflineDownloadFileUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("file:", ignoreCase = true)) return false
    val path = trimmed.substringBefore('?').substringBefore('#')
    return path.contains("/vod_downloads/")
}

private fun offlineLocalMediaMime(url: String): String {
    val ext = url.substringBefore('?').substringBefore('#')
        .substringAfterLast('.', "").lowercase()
    return when (ext) {
        "m3u8", "m3u" -> "application/x-mpegURL"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "ts" -> "video/mp2t"
        "flv" -> "video/x-flv"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        else -> ""
    }
}

/**
 * 点播集地址 → 可播放目标（播放页与离线缓存共用）：
 * - jar 占位集先调 playerContent，再走统一解析；
 * - 裸占位 id 同样先走 playerContent；
 * - 普通直链 / 嗅探包装 / 播放页交给 [resolvePlaybackVariants]。
 *
 * [bypassCache] 用于重试：跳过 10 分钟解析缓存，避免复用过期的签名直链。
 */
internal suspend fun resolveVodPlaybackVariants(
    context: Context,
    rawUrl: String,
    sourceLineId: String,
    sourceName: String,
    resolvePlayback: suspend (apiLineId: String, flag: String, id: String) -> String?,
    allowSniff: Boolean = true,
    bypassCache: Boolean = false,
): PlaybackVariants? {
    if (rawUrl.isBlank()) return null
    val cacheKey = PlaybackTargetCache.key(rawUrl)
    if (!bypassCache) PlaybackTargetCache.get(cacheKey)?.let { return it }
    val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)
    if (decoded?.needsPlayerContent == true) {
        val lineId = decoded.lineId.ifBlank { sourceLineId }
        val resolved = resolvePlayback(lineId, decoded.flag, decoded.url)
        if (resolved.isNullOrBlank() || resolved == rawUrl) return null
        val variants = resolvePlaybackVariants(context, resolved, allowSniff, bypassCache) ?: return null
        PlaybackTargetCache.put(cacheKey, variants)
        return variants
    }
    if (decoded == null && !com.tvbox.app.spider.isDirectPlayableUrl(rawUrl)) {
        val resolved = resolvePlayback(sourceLineId, sourceName, rawUrl)
        if (resolved.isNullOrBlank() || resolved == rawUrl) return null
        val variants = resolvePlaybackVariants(context, resolved, allowSniff, bypassCache) ?: return null
        PlaybackTargetCache.put(cacheKey, variants)
        return variants
    }
    return resolvePlaybackVariants(context, rawUrl, allowSniff, bypassCache)
}

/**
 * 播放页 → 可播放目标，逐级兜底：全局 parses 解析接口 → 页面静态直链提取 → WebView 嗅探。
 */
private suspend fun resolvePageTarget(
    context: Context,
    pageUrl: String,
    baseHeaders: Map<String, String>,
    flag: String = "",
    parseDirective: String = "",
    clickScript: String = "",
    timeoutSec: Int = 0,
    mime: String = "",
): PlaybackTarget? {
    // 全局 parses/jx 解析接口优先：JSON 接口直出直链；失败再走 WebView 嗅探兜底。
    // 无解析接口时零开销（resolveViaParses 立即返回原页面）。
    val resolved = com.tvbox.app.spider.resolveViaParses(
        webUrl = pageUrl,
        flag = flag,
        headers = baseHeaders,
        parseDirective = parseDirective,
    )
    if (resolved.direct != null) {
        val normalized = SpiderProxyServer.normalizePlaybackUrl(resolved.direct.url)
        val headers = normalizePlaybackHeaders(resolved.direct.headers)
        return PlaybackTarget(
            url = normalized,
            headers = headers,
            mime = probeVodContainerMime(normalized, headers),
        ).withFallbackPlaybackUserAgent()
    }
    // 站点级 click 脚本优先（对齐 FongMi：站点 click 覆盖 parse 自带 click）。
    val effectiveClick = clickScript.ifBlank { resolved.click }
    // 页面型播放页先做静态直链提取：MacCMS 系（csp_XBPQ 等）把 m3u8 直接写在 HTML/JS 里，
    // 命中即可起播，不必开 WebView（老盒子嗅探更容易超时，表现为「已连接但无画面」）。
    // 顺序：先原始播放页，再解析服务给的代理页。订阅里的 type 0 解析接口在这类页面上
    // 只会把播放页再包一层（`proxy://do=...`），本地代理取不到直链时白跑一趟并最终超时。
    val proxyPageUrl = SpiderProxyServer.resolveIfProxy(resolved.sniffUrl)
    val extractionTargets = buildList {
        add(pageUrl to baseHeaders)
        if (proxyPageUrl != pageUrl) {
            add(proxyPageUrl to if (resolved.sniffHeaders.isEmpty()) baseHeaders else resolved.sniffHeaders)
        }
    }
    val pageHit = firstPageMediaUrl(extractionTargets)
    if (pageHit != null) {
        val (pageMedia, pageMediaHeaders) = pageHit
        val pageHeaders = normalizePlaybackHeaders(baseHeaders + pageMediaHeaders)
        val pageMediaUrl = SpiderProxyServer.normalizePlaybackUrl(pageMedia)
        return PlaybackTarget(
            url = pageMediaUrl,
            headers = pageHeaders,
            mime = mime.ifBlank { probeVodContainerMime(pageMediaUrl, pageHeaders) },
        ).withFallbackPlaybackUserAgent()
    }
    // 现场排障：播放页里没有可直取的媒体地址（MacCMS 空线路/需脚本），只记 host + path 便于回溯。
    runCatching {
        val page = java.net.URI(pageUrl)
        val proxy = java.net.URI(proxyPageUrl)
        TLog.e("PlaybackSniffer") {
            "播放页无直链 ${page.host ?: "-"}:${page.port}${page.path ?: ""} proxy=${proxy.host ?: "-"}${proxy.path ?: ""}"
        }
    }
    // 站点级 timeout（秒）收紧 WebView 嗅探预算；0 沿用默认 20s。
    val sniffTimeoutMs = if (timeoutSec > 0) {
        timeoutSec.toLong() * 1000L
    } else {
        com.tvbox.app.ui.PlaybackSniffer.DEFAULT_SNIFF_TIMEOUT_MS
    }
    // 聚合解析（type 3，jar 内 MixWeb/MixDemo）返回的是 `proxy://do=MixWeb&flag=..&url=..`
    // 这种内部地址，WebView 无法加载 `proxy://` scheme，必须先转成本地代理真实地址再嗅探，
    // 否则嗅探恒定超时、表现为「能出详情但解析不出真实播放地址」（对齐 FongMi 的 proxy 转发）。
    val sniffPage = SpiderProxyServer.resolveIfProxy(resolved.sniffUrl)
    // 嗅探候选：原播放页（仅 http 页面型地址）优先，解析服务给的代理页兜底。
    // 订阅里的 type 0 解析接口常把播放页再包一层本地代理（`proxy://`），代理页 500/空时白等 20s；
    // 原页面本身就是可加载的 http 播放页时直接嗅探它，成功率更高。
    val sniffTargets = buildList {
        if (pageUrl.startsWith("http", ignoreCase = true) && looksLikePlayPage(pageUrl)) {
            add(pageUrl to pageRequestHeaders(pageUrl, baseHeaders))
        }
        if (sniffPage != pageUrl) add(sniffPage to resolved.sniffHeaders)
        if (isEmpty()) add(sniffPage to resolved.sniffHeaders)
    }
    for ((targetUrl, targetHeaders) in sniffTargets) {
        val sniffed = PlaybackSniffer.sniff(
            context, targetUrl, targetHeaders,
            timeoutMs = sniffTimeoutMs, clickScript = effectiveClick,
        ) ?: continue
        // WebView 实际请求头只挑 Referer/Cookie/UA：浏览器杂项头（Accept/Sec-* 等）不宜原样透传给数据源；
        // 嗅探实测头优先，嗅探声明头（playerContent header）兜底。
        val sniffHeaders = sniffed.headers.filterKeys { key ->
            key.equals("Referer", ignoreCase = true) ||
                key.equals("Cookie", ignoreCase = true) ||
                key.equals("User-Agent", ignoreCase = true)
        }
        val sniffedUrl = SpiderProxyServer.normalizePlaybackUrl(sniffed.url)
        val mergedHeaders = normalizePlaybackHeaders(baseHeaders + targetHeaders + sniffHeaders)
        return PlaybackTarget(
            url = sniffedUrl,
            headers = mergedHeaders,
            mime = mime.ifBlank { probeVodContainerMime(sniffedUrl, mergedHeaders) },
        ).withFallbackPlaybackUserAgent()
    }
    return null
}

/**
 * 无扩展名直链的容器类型探测（VOD 版，复用直播探测逻辑）。
 *
 * media3 的 `DefaultMediaSourceFactory` 只按 URI 后缀猜容器，猜不出来就退化成
 * progressive 抽取器嗅探——文本 m3u8 / FLV / MPEG-TS 不满足任何抽取器签名，于是抛
 * `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED`（E-301「容器/编码不支持」），而线路本身是好的。
 * 这里对无明确扩展名的 http(s) 直链做一次轻量探测（Range 只读头部字节），
 * 还原真实 mime 交给 [com.tvbox.app.ui.PlayerScreen.buildVodMediaItem] 设置到 MediaItem.mimeType，
 * 让 ExoPlayer 选对 HLS/FLV/TS 的 MediaSource。带明确扩展名或非 http 地址不探测、返回空串。
 */
private suspend fun probeVodContainerMime(
    url: String,
    headers: Map<String, String> = emptyMap(),
): String {
    if (!url.startsWith("http", ignoreCase = true)) return ""
    // 带明确扩展名交由 media3 自行判断（probeLiveLineMimeType 内部对已知扩展名也直接返回未知）。
    if (com.tvbox.app.domain.hasKnownMediaExtension(url)) return ""
    // 探测只是起播前的优化：慢/挂的地址最多等 2s，超时回退 ExoPlayer 自行判断，不拖住首帧。
    return withTimeoutOrNull(VOD_MIME_PROBE_TIMEOUT_MS) {
        com.tvbox.app.domain.probeLiveLineMimeType(url, headers)
    }.orEmpty()
}

/** 起播前容器类型探测上限：超时回退播放器自判，避免慢探测阻塞首帧。 */
private const val VOD_MIME_PROBE_TIMEOUT_MS = 2_000L

/**
 * parse=1 网页嗅探（参考 webtv/FongMi CustomWebView + Sniffer）：
 * WebView 加载播放页/解析代理页，shouldInterceptRequest 拦截视频直链（m3u8/mp4 等），
 * 捕获到即完成；默认无点击脚本（与 FongMi Rule.empty 默认口径一致，纯拦截）。
 *
 * 仅在播放当前集且地址是 tvbox-sniff 包装时按需触发（低内存盒子上不并发开多个 WebView）。
 */
@SuppressLint("SetJavaScriptEnabled", "NewApi")
internal object PlaybackSniffer {

    private const val TAG = "PlaybackSniffer"

    /** 默认嗅探超时：FongMi Constant.TIMEOUT_PARSE_WEB 同量级。 */
    private const val DEFAULT_TIMEOUT_MS = 20_000L
    internal const val DEFAULT_SNIFF_TIMEOUT_MS = DEFAULT_TIMEOUT_MS

    /** 视频直链特征（对齐 FongMi Sniffer.SNIFFER，含字节系 video/tos 无扩展名 CDN 链接）。 */
    internal val VIDEO_URL_REGEX = Regex(
        "https?://[^\\s\"'<>]{12,}\\.(?:m3u8|mp4|mkv|flv|mp3|m4a|aac|mpd)(?:\\?[^\\s\"'<>]*)?" +
            "|https?://[^\\s\"'<>]*video/tos[^\\s\"'<>]*" +
            "|rtmp://[^\\s\"'<>]+",
        RegexOption.IGNORE_CASE,
    )

    /** 静态资源排除：.html/.js 等永远不是视频（对齐 FongMi `.html` 排除口径）。 */
    private val STATIC_RESOURCE_REGEX = Regex(
        "\\.(?:html?|css|js|mjs|png|jpe?g|gif|webp|svg|ico|woff2?|ttf|php)(?:[?#]|$)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 是否视作视频直链。传入 config.json 的 `rules` 时按 FongMi `Sniffer.isVideoFormat` 口径：
     * 规则 `exclude` 优先排除、`regex` 命中直接放行，未命中再走默认直链特征。
     */
    internal fun isVideoUrl(url: String, rules: WebRuleSet? = null): Boolean {
        val decision = rules?.videoDecision(url) ?: RuleVideoDecision.NONE
        if (decision == RuleVideoDecision.EXCLUDE) return false
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (decision == RuleVideoDecision.MATCH) return true
        if (STATIC_RESOURCE_REGEX.containsMatchIn(trimmed)) return false
        // 对齐 FongMi：解析代理页自身（?url=http... / v=http...）与 .html 页面不当作视频直链。
        val path = trimmed.substringBefore('?').substringBefore('#')
        if (trimmed.contains("url=http", ignoreCase = true) ||
            trimmed.contains("v=http", ignoreCase = true) ||
            path.contains(".html", ignoreCase = true)
        ) {
            return false
        }
        return VIDEO_URL_REGEX.containsMatchIn(trimmed)
    }

    /**
     * 嗅探指定网页里的视频直链。主线程创建/销毁 WebView；超时或无结果返回 null。
     */
    suspend fun sniff(
        context: Context,
        pageUrl: String,
        headers: Map<String, String>,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        clickScript: String = "",
        rules: WebRuleSet = WebRuleRegistry.snapshot(),
    ): SniffResult? = withContext(Dispatchers.Main) {
        val appContext = context.applicationContext
        val result = CompletableDeferred<SniffResult?>()
        val webView = try {
            WebView(appContext)
        } catch (t: Throwable) {
            TLog.w(TAG) { "WebView 不可用：${t.message}" }
            return@withContext null
        }
        try {
            configure(webView, headers)
            webView.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    val url = request.url.toString()
                    if (isVideoUrl(url, rules)) {
                        TLog.d(TAG) { "捕获视频直链: $url" }
                        result.complete(SniffResult(url = url, headers = request.requestHeaders ?: emptyMap()))
                    }
                    return null
                }

                override fun onPageFinished(view: WebView, url: String) {
                    // 对齐 FongMi WebViewRules.apply：站点级 click 最先，其次 config rules 的 script 脚本，
                    // 最后是 rules.click 选择器（按选择器生成点击 JS，不能直接把选择器当脚本执行）。
                    val scripts = buildList {
                        if (clickScript.isNotBlank()) add(clickScript)
                        addAll(rules.scriptsFor(url))
                        addAll(rules.clickSelectorsFor(url).map(::selectorClickScript))
                    }
                    evaluateScripts(view, scripts, 0)
                }

                override fun onReceivedSslError(
                    view: WebView,
                    handler: android.webkit.SslErrorHandler,
                    error: android.net.http.SslError,
                ) {
                    // 与参考项目一致：不放行无效证书（避免嗅探被劫持页面干扰）。
                    handler.cancel()
                }

                override fun onRenderProcessGone(
                    view: WebView,
                    detail: android.webkit.RenderProcessGoneDetail,
                ): Boolean {
                    TLog.w(TAG) { "嗅探 WebView 渲染进程崩溃 didCrash=${detail.didCrash()}" }
                    result.complete(null)
                    return true
                }
            }
            // UA 走 WebSettings（受限头不能放通用头），其余（Referer/Cookie）随 loadUrl 下发。
            webView.loadUrl(pageUrl, headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) })
            withTimeoutOrNull(timeoutMs) { result.await() }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            TLog.w(TAG) { "嗅探异常：${t.message}" }
            null
        } finally {
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    /** 把 rules.click 的 CSS 选择器转成点击 JS（FongMi 用真实触摸事件，这里以 DOM click + scrollIntoView 兜底）。 */
    private fun selectorClickScript(selector: String): String {
        val quoted = selector
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
        return "(function(){var e=document.querySelector(\"$quoted\");" +
            "if(!e)return false;e.scrollIntoView({block:'center',inline:'center'});" +
            "if(typeof e.click==='function'){e.click();return true;}" +
            "var ev=new MouseEvent('click',{bubbles:true,cancelable:true});e.dispatchEvent(ev);return true;})()"
    }

    /** 顺序执行注入脚本（前一条回调后再执行下一条），避免多条点击脚本互相覆盖。 */
    private fun evaluateScripts(view: WebView, scripts: List<String>, index: Int) {
        if (index >= scripts.size) return
        val script = scripts[index]
        if (script.isBlank()) {
            evaluateScripts(view, scripts, index + 1)
            return
        }
        runCatching {
            view.evaluateJavascript(script) { evaluateScripts(view, scripts, index + 1) }
        }.onFailure { TLog.w(TAG) { "点击脚本执行失败：${it.message}" } }
    }

    private fun configure(webView: WebView, headers: Map<String, String>) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            val userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            if (!userAgent.isNullOrBlank()) userAgentString = userAgent
        }
    }
}

/**
 * 失败现场探针：只取响应前 1KB，判断站点是不是回了「错误 / 失效」页面。
 *
 * 典型场景：解析代理给的 m3u8 地址已过期，服务端回 200 + 「链接失效，请重新获取」网页，
 * ExoPlayer 只能报「容器不支持（E-301）」，用户看到的原因完全不对。
 * 这里仅用于失败提示分类，不参与播放决策；超时、异常、非文本响应一律返回 false。
 */
internal suspend fun looksLikeErrorPage(url: String, headers: Map<String, String>): Boolean =
    withContext(Dispatchers.IO) {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return@withContext false
        runCatching {
            val builder = okhttp3.Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-1023")
            headers.forEach { (key, value) -> builder.header(key, value) }
            com.tvbox.app.data.network.HttpClients.probe.newCall(builder.build()).execute().use { response ->
                val contentType = response.header("Content-Type").orEmpty()
                val body = if (isTextResponse(contentType)) response.body?.string().orEmpty() else ""
                isErrorPageResponse(response.code, contentType, body)
            }
        }.getOrDefault(false)
    }

private fun isTextResponse(contentType: String): Boolean {
    val lower = contentType.lowercase()
    return lower.contains("html") || lower.contains("text/plain") || lower.contains("json")
}

/**
 * 纯判定：HTTP 状态码 + Content-Type + 响应体是否像站点失效/错误页。
 * 不少 CDN 的 403/404 不带 Content-Type（或标成 octet-stream），状态码本身已足够判定。
 */
internal fun isErrorPageResponse(code: Int, contentType: String, body: String): Boolean {
    val statusError = code == 403 || code == 404 || code == 410 || code == 451
    if (!isTextResponse(contentType)) return statusError
    val trimmed = body.trimStart()
    if (trimmed.startsWith("<")) return true
    val lower = trimmed.lowercase()
    return ERROR_PAGE_HINTS.any { lower.contains(it) } || statusError
}

/** 站点失效页常见文案（中英文）；只用于失败提示分类，不参与播放决策。 */
private val ERROR_PAGE_HINTS = listOf(
    "链接失效",
    "链接已失效",
    "请重新获取",
    "115云盘",
    "无法访问",
    "资源已失效",
    "视频不存在",
    "页面不存在",
    "访问受限",
    "403 forbidden",
    "404 not found",
    "invalid request",
    "the requested url could not be retrieved",
)
