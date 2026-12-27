package com.tvbox.app.ui.settings

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.tvbox.app.domain.BilibiliAuth
import com.tvbox.app.ui.theme.TvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 哔哩哔哩账号页（宿主侧通用）：扫码登录为主，支持手动粘贴 Cookie 兜底。
 *
 * 登录成功后把 cookie 写入 jar 约定路径 `/sdcard/TV/.bilibili_user`，并通过 [onAuthChanged]
 * 重置 spider 实例与播放解析缓存；对任何订阅里的 `csp_Bili*` 站点都生效。
 */
@Composable
fun BilibiliLoginScreen(
    onBack: () -> Unit,
    onAuthChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var cookie by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        cookie = withContext(Dispatchers.IO) { BilibiliAuth.cookie() }
    }
    var navInfo by remember { mutableStateOf<BilibiliAuth.NavInfo?>(null) }
    var checkingNav by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf<BilibiliAuth.QrCode?>(null) }
    var qrBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var statusText by remember { mutableStateOf("正在获取登录二维码…") }
    var expired by remember { mutableStateOf(false) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var showManual by remember { mutableStateOf(false) }
    var manualInput by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    BackHandler { onBack() }

    suspend fun acceptCookie(value: String, source: String) {
        val text = value.trim()
        if (text.isEmpty()) {
            notice = "Cookie 为空，未保存"
            return
        }
        val written = withContext(Dispatchers.IO) { BilibiliAuth.save(text) }
        cookie = text
        expired = false
        statusText = "登录成功"
        notice = if (source.isNotBlank()) source else if (!written) {
            "已保存到本机账号缓存（外部存储不可写，已通过 ext 注入生效）"
        } else {
            ""
        }
        onAuthChanged()
    }

    // 登录态查询：有 cookie 时拉一次 nav 显示昵称/校验有效性。
    LaunchedEffect(cookie) {
        if (cookie.isBlank()) {
            navInfo = null
            return@LaunchedEffect
        }
        checkingNav = true
        navInfo = BilibiliAuth.fetchNav(cookie)
        checkingNav = false
    }

    // 未登录时生成二维码；刷新按钮通过 refreshNonce 触发。
    LaunchedEffect(refreshNonce, cookie) {
        if (cookie.isNotBlank()) return@LaunchedEffect
        expired = false
        qrBitmap = null
        statusText = "正在获取登录二维码…"
        BilibiliAuth.generateQr()
            .onSuccess { code ->
                qr = code
                statusText = "请使用哔哩哔哩 App 扫码登录"
                qrBitmap = withContext(Dispatchers.Default) { renderQrBitmap(code.url, 480) }
                if (qrBitmap == null) statusText = "二维码渲染失败，请点击刷新重试"
            }
            .onFailure { error ->
                qr = null
                statusText = "二维码获取失败：${error.message ?: "网络异常"}"
            }
    }

    // 轮询扫码状态：成功/过期即停，手机确认后自动保存。
    LaunchedEffect(qr?.qrcodeKey, cookie) {
        val key = qr?.qrcodeKey ?: return@LaunchedEffect
        if (cookie.isNotBlank()) return@LaunchedEffect
        while (true) {
            delay(2_000L)
            when (val result = BilibiliAuth.pollQr(key)) {
                is BilibiliAuth.QrPollResult.Success -> {
                    acceptCookie(result.cookie, "哔哩哔哩登录成功")
                    break
                }
                BilibiliAuth.QrPollResult.Scanned -> statusText = "已扫码，请在手机上点击确认"
                BilibiliAuth.QrPollResult.Waiting -> Unit
                BilibiliAuth.QrPollResult.Expired -> {
                    statusText = "二维码已过期，请点击「刷新二维码」"
                    expired = true
                    break
                }
                is BilibiliAuth.QrPollResult.Failed -> statusText = result.reason
            }
        }
    }

    if (showManual) {
        AlertDialog(
            onDismissRequest = { showManual = false },
            title = { Text("手动输入 Cookie") },
            text = {
                Column {
                    Text(
                        "粘贴浏览器登录 bilibili.com 后复制的 Cookie（需含 SESSDATA）。",
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("SESSDATA=...; bili_jct=...; DedeUserID=...") },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showManual = false
                    val value = manualInput
                    manualInput = ""
                    scope.launch { acceptCookie(value, "已保存手动输入的 Cookie") }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showManual = false }) { Text("取消") }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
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
                text = "哔哩哔哩登录",
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            if (cookie.isNotBlank()) {
                Text(
                    text = "已登录 ✓",
                    color = TvColors.Accent,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (cookie.isNotBlank()) {
                Text(
                    text = when {
                        checkingNav -> "正在校验登录状态…"
                        navInfo?.isLogin == true && navInfo?.uname?.isNotBlank() == true -> "已登录账号：${navInfo?.uname}"
                        navInfo != null -> "登录态已失效或无法校验，建议退出后重新扫码"
                        else -> "已保存登录 Cookie"
                    },
                    color = if (navInfo != null && navInfo?.isLogin != true) TvColors.Danger else TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "登录后，哔哩哔哩系列站点（演唱会/相声小品/戏曲/少儿/教育等）将以会员身份解析播放地址。",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TvColors.Surface, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                ) {
                    Text(
                        text = "Cookie 文件：/sdcard/TV/.bilibili_user",
                        color = TvColors.TextTertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(20.dp))
                Row {
                    TextButton(onClick = {
                        BilibiliAuth.clear()
                        cookie = ""
                        navInfo = null
                        qr = null
                        statusText = "请使用哔哩哔哩 App 扫码登录"
                        expired = false
                        refreshNonce++
                        onAuthChanged()
                    }) {
                        Text("退出登录", color = TvColors.Danger)
                    }
                    Spacer(Modifier.size(12.dp))
                    TextButton(onClick = { showManual = true }) {
                        Text("手动输入 Cookie", color = TvColors.Accent)
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(280.dp)
                        .background(Color.White, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap!!,
                            contentDescription = "哔哩哔哩登录二维码",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = if (expired) "已过期" else "加载中…",
                            color = Color.Black,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = statusText,
                    color = if (expired) TvColors.Warning else TvColors.TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "打开哔哩哔哩手机客户端 → 我的 → 扫一扫；确认后本页会自动登录。",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Row {
                    TextButton(onClick = { refreshNonce++ }) {
                        Text("刷新二维码", color = TvColors.Accent)
                    }
                    Spacer(Modifier.size(12.dp))
                    TextButton(onClick = { showManual = true }) {
                        Text("手动输入 Cookie", color = TvColors.Accent)
                    }
                }
            }

            if (notice.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = notice,
                    color = TvColors.Accent,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** zxing 生成二维码位图（白底黑码，四周留 1 模块静区）。 */
private fun renderQrBitmap(content: String, sizePx: Int): ImageBitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val width = matrix.width
    val height = matrix.height
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val offset = y * width
        for (x in 0 until width) {
            pixels[offset + x] = if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()
