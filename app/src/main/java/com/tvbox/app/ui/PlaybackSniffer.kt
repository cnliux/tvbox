package com.tvbox.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.tvbox.app.util.TLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 嗅探结果：视频直链 + WebView 实际请求时携带的头（Referer 等防盗链信息随请求下发）。 */
internal data class SniffResult(val url: String, val headers: Map<String, String>)

/** 解析后的播放目标：直链 + 需随播放请求下发的 header（MediaItem.requestMetadata）。 */
internal data class PlaybackTarget(val url: String, val headers: Map<String, String>)

/**
 * 把集地址解析为可播放目标（PlayerScreen 用）：
 * - 普通直链 / tvbox-play 直链包装：直接返回（带 header）；
 * - 嗅探包装（parse=1）：WebView 嗅探；[allowSniff]=false 时不嗅探返回 null。
 * - 嗅探失败返回 null（调用方保留占位地址走既有错误出口）。
 */
internal suspend fun resolvePlaybackTarget(
    context: Context,
    rawUrl: String,
    allowSniff: Boolean,
): PlaybackTarget? {
    if (rawUrl.isBlank()) return null
    val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)
    if (decoded == null) return PlaybackTarget(url = rawUrl, headers = emptyMap())
    if (!decoded.needsSniff) return PlaybackTarget(url = decoded.url, headers = decoded.headers)
    if (!allowSniff) return null
    // 全局 parses/jx 解析接口优先：JSON 接口直出直链；失败再走 WebView 嗅探兜底。
    // 无解析接口时零开销（resolveViaParses 立即返回原页面）。
    val resolved = com.tvbox.app.spider.resolveViaParses(
        webUrl = decoded.url,
        flag = decoded.flag,
        headers = decoded.headers,
        parseDirective = decoded.parseDirective,
    )
    if (resolved.direct != null) {
        return PlaybackTarget(url = resolved.direct.url, headers = resolved.direct.headers)
    }
    // 站点级 click 脚本优先（对齐 FongMi：站点 click 覆盖 parse 自带 click）。
    val clickScript = decoded.clickScript.ifBlank { resolved.click }
    // 站点级 timeout（秒）收紧 WebView 嗅探预算；0 沿用默认 20s。
    val sniffTimeoutMs = if (decoded.timeoutSec > 0) {
        decoded.timeoutSec.toLong() * 1000L
    } else {
        com.tvbox.app.ui.PlaybackSniffer.DEFAULT_SNIFF_TIMEOUT_MS
    }
    val sniffed = PlaybackSniffer.sniff(
        context, resolved.sniffUrl, resolved.sniffHeaders,
        timeoutMs = sniffTimeoutMs, clickScript = clickScript,
    ) ?: return null
    // WebView 实际请求头只挑 Referer/Cookie/UA：浏览器杂项头（Accept/Sec-* 等）不宜原样透传给数据源；
    // 嗅探实测头优先，嗅探声明头（playerContent header）兜底。
    val sniffHeaders = sniffed.headers.filterKeys { key ->
        key.equals("Referer", ignoreCase = true) ||
            key.equals("Cookie", ignoreCase = true) ||
            key.equals("User-Agent", ignoreCase = true)
    }
    return PlaybackTarget(
        url = sniffed.url,
        headers = decoded.headers + sniffHeaders,
    )
}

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

    internal fun isVideoUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || STATIC_RESOURCE_REGEX.containsMatchIn(trimmed)) return false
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
                    if (isVideoUrl(url)) {
                        TLog.d(TAG) { "捕获视频直链: $url" }
                        result.complete(SniffResult(url = url, headers = request.requestHeaders ?: emptyMap()))
                    }
                    return null
                }

                override fun onPageFinished(view: WebView, url: String) {
                    // 站点级 click 脚本（对齐 FongMi CustomWebView.getScript：置于嗅探脚本之前）。
                    if (clickScript.isNotBlank()) {
                        runCatching { view.evaluateJavascript(clickScript, null) }
                            .onFailure { TLog.w(TAG) { "点击脚本执行失败：${it.message}" } }
                    }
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
            TLog.w(TAG) { "嗅探异常：${t.message}" }
            null
        } finally {
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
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
