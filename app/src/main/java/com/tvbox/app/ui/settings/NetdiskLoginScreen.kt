package com.tvbox.app.ui.settings

import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tvbox.app.domain.NetdiskAccount
import com.tvbox.app.domain.NetdiskKind
import com.tvbox.app.ui.theme.TvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 网盘登录页 —— Compose 内嵌 WebView 全屏页。
 *
 * 打开对应网盘的登录地址（[NetdiskKind.loginUrl]），在页面加载完成后注入 JS 轮询读取凭据：
 * - 阿里云盘：`localStorage.getItem('token')` JSON 里的 `refresh_token`（可选 cookie 兜底）；
 * - 夸克网盘：`pan.quark.cn` 域的 cookie。
 *
 * 捕获成功后调用 [onSave] 交由 ViewModel 持久化，并触发 [onSaved]（供调用方返回/提示）。
 * 顶部栏展示当前登录态；已登录时提供「退出登录」。
 */
@Composable
fun NetdiskLoginScreen(
    kind: NetdiskKind,
    currentAccount: NetdiskAccount?,
    onSaved: () -> Unit,
    onBack: () -> Unit,
    onSave: (NetdiskAccount?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 当前承载登录的 WebView 引用，供物理返回键优先交给 WebView.canGoBack。
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    // 是否已捕获并持久化过；避免重复提交。
    var captured by remember { mutableStateOf(false) }
    // 是否正在处理（WebView 捕获轮询已开始/正在进行）。
    var pending by remember { mutableStateOf(false) }

    BackHandler {
        val webView = webViewRef
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
        } else {
            onBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // 顶部栏：返回 + 网盘名 + 「已登录✓」/「完成」
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = TvColors.TextPrimary,
                )
            }
            Text(
                text = kind.displayName,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            if (captured) {
                Text(
                    text = "已登录 ✓",
                    color = TvColors.Accent,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                TextButton(onClick = onBack) {
                    Text("完成", color = TvColors.Accent, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // 当前登录态：账号名 + 登录时间 + 退出登录（不阻止重新扫码）。
        currentAccount?.let { account ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.name.ifBlank { kind.displayName },
                        color = TvColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (account.loggedInAtMs > 0L) {
                        val formatted = remember(account.loggedInAtMs) {
                            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                                .format(Date(account.loggedInAtMs))
                        }
                        Text(
                            text = "登录于 $formatted",
                            color = TvColors.TextTertiary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                TextButton(onClick = { onSave(null) }) {
                    Text("退出登录", color = TvColors.Danger, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.setSupportZoom(false)
                        // 阿里云盘移动端登录页对移动 UA 响应更好；夸克沿用默认。
                        if (kind == NetdiskKind.Aliyun) {
                            settings.userAgentString = MOBILE_UA
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(
                                view: WebView,
                                url: String,
                                favicon: Bitmap?,
                            ) {
                                // 每次导航重新允许捕获，但 pending 已持久化的凭据不再重复覆盖。
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                if (captured || pending) return
                                pending = true
                                scope.launch(Dispatchers.Main) {
                                    pollForCredential(view, kind, captured = { c, r ->
                                        captured = true
                                        pending = false
                                        val account = NetdiskAccount(
                                            name = r.takeIf { it.isNotBlank() } ?: kind.displayName,
                                            refreshToken = r,
                                            cookie = c,
                                            loggedInAtMs = System.currentTimeMillis(),
                                        )
                                        onSave(account)
                                        onSaved()
                                    })
                                }
                            }

                            override fun onReceivedError(
                                view: WebView,
                                errorCode: Int,
                                description: String,
                                failingUrl: String,
                            ) {
                                // 网络异常不阻断；页面加载失败由用户重试。
                            }
                        }
                        webChromeClient = WebChromeClient()
                        loadUrl(kind.loginUrl)
                    }
                },
                update = { view ->
                    webViewRef = view
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * 注入 JS 轮询读取网盘登录凭据，稳定后只取一次。
 *
 * - 阿里云盘：`localStorage.getItem('token')` 解析 JSON 的 `refresh_token`；cookie 兜底。
 * - 夸克网盘：`pan.quark.cn` 域 cookie 非空即登录成功。
 */
private suspend fun pollForCredential(
    webView: WebView,
    kind: NetdiskKind,
    captured: (cookie: String, refreshToken: String) -> Unit,
) {
    val cookieUrl = kind.loginUrl
    val cookieManager = CookieManager.getInstance()
    // 轮询 5 次、间隔 1s；一旦拿到凭据即回调并停止（避免覆盖后一次轮询结果）。
    repeat(5) {
        val cookie = cookieManager.getCookie(cookieUrl).orEmpty()

        val refreshToken = when (kind) {
            NetdiskKind.Aliyun -> readAliyunRefreshToken(webView)
            NetdiskKind.Quark -> ""
        }

        val hasRefresh = refreshToken.isNotBlank()
        val hasCookie = cookie.isNotBlank()

        if (hasRefresh || hasCookie) {
            captured(
                cookie,
                refreshToken,
            )
            return
        }
        if (it < 4) delay(1000)
    }
}

/** 阿里云盘：读 `localStorage.getItem('token')` JSON 里的 refresh_token。 */
private suspend fun readAliyunRefreshToken(webView: WebView): String {
    val value = evaluateOnMain(webView, "localStorage.getItem('token')") ?: return ""
    return try {
        val el = Json.parseToJsonElement(value)
        el.jsonObject["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
    } catch (e: Exception) {
        ""
    }
}

/** 在 UI 线程执行 evaluateJavascript 并同步等待其异步回调（超时放弃本次，由轮询下一轮重试）。 */
private suspend fun evaluateOnMain(webView: WebView, script: String): String? =
    kotlinx.coroutines.withContext(Dispatchers.Main) {
        val deferred = kotlinx.coroutines.CompletableDeferred<String?>()
        webView.evaluateJavascript(script) { value -> deferred.complete(value) }
        try {
            kotlinx.coroutines.withTimeout(500L) { deferred.await() }
        } catch (e: Exception) {
            null
        }
    }

private const val MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 12; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Mobile Safari/537.36"
