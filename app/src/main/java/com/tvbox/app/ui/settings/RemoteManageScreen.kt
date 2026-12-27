package com.tvbox.app.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.tvbox.app.ui.TvBoxUiState
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.components.tvFocusScale
import com.tvbox.app.ui.theme.TvColors
import kotlinx.coroutines.delay

/**
 * 远程管理全屏页（替代旧 AlertDialog）：TV 与手机共用状态语义、各自布局。
 *
 * 以「无边框全屏 Dialog」实现而非导航页：数字 0 快捷键在任何页面都能立即拉起
 * （PD-6 的根层渲染约束），返回键经 onDismissRequest 关闭并顺带停止 HTTP 服务。
 */
@Composable
fun RemoteManagePage(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    isMobile: Boolean,
) {
    Dialog(
        onDismissRequest = actions::closeRemoteManageDialog,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to TvColors.Surface,
                        0.5f to TvColors.Background,
                        1f to TvColors.Background,
                    ),
                ),
        ) {
            if (isMobile) {
                MobileRemoteManageContent(state = state, actions = actions)
            } else {
                TvRemoteManageContent(state = state, actions = actions)
            }
        }
    }
}

private enum class ServiceStatus { Starting, Running, Failed }

private fun serviceStatus(url: String?, error: String?): ServiceStatus = when {
    error != null -> ServiceStatus.Failed
    url != null -> ServiceStatus.Running
    else -> ServiceStatus.Starting
}

@Composable
private fun TvRemoteManageContent(state: TvBoxUiState, actions: TvBoxViewModel) {
    val url = state.remoteManageServerUrl
    val error = state.remoteManageServerError
    val status = serviceStatus(url, error)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 52.dp, vertical = 26.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(TvColors.AccentSoft)
                    .border(1.dp, TvColors.Accent.copy(alpha = 0.55f), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Phone,
                    contentDescription = null,
                    tint = TvColors.Accent,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "远程管理",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = TvColors.TextPrimary,
                )
                Text(
                    text = "同一局域网内的手机或电脑扫码/输入地址管理本机",
                    fontSize = 15.sp,
                    color = TvColors.TextSecondary,
                )
            }
            StatusPill(status)
            Spacer(Modifier.width(14.dp))
            RemoteActionButton(text = "退出", onClick = actions::closeRemoteManageDialog)
        }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(34.dp)) {
            // 左：二维码主卡
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                QrCard(
                    url = url,
                    error = error,
                    qrSizeDp = 300,
                    onRetry = actions::openRemoteManageDialog,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "手机相机或浏览器扫码打开",
                    fontSize = 14.sp,
                    color = TvColors.TextTertiary,
                )
            }
            // 右：地址 + 能力清单 + 提示
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AddressCard(url = url, isMobile = false)
                if (error != null) {
                    BannerCard(
                        text = error,
                        background = TvColors.Danger.copy(alpha = 0.12f),
                        borderColor = TvColors.Danger.copy(alpha = 0.45f),
                        textColor = TvColors.Danger,
                        action = {
                            RemoteActionButton(
                                text = "重启服务",
                                icon = Icons.Default.Refresh,
                                onClick = actions::openRemoteManageDialog,
                            )
                        },
                    )
                }
                state.remoteManageMessage?.let { message ->
                    BannerCard(
                        text = message,
                        background = TvColors.AccentSoft,
                        borderColor = TvColors.Accent.copy(alpha = 0.5f),
                        textColor = TvColors.Accent,
                    )
                }
                FeaturesCard(twoColumns = true)
                Text(
                    text = "服务仅在本机局域网内可用；退出本页后服务自动停止，网页里的修改会立即同步并保存。",
                    fontSize = 13.sp,
                    color = TvColors.TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun MobileRemoteManageContent(state: TvBoxUiState, actions: TvBoxViewModel) {
    val url = state.remoteManageServerUrl
    val error = state.remoteManageServerError
    val status = serviceStatus(url, error)
    val uriHandler = LocalUriHandler.current
    var showQr by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = actions::closeRemoteManageDialog),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = TvColors.TextPrimary,
                )
            }
            Text(
                text = "远程管理",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = TvColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            StatusPill(status)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(
                    bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = TvColors.SurfaceRaised,
                border = androidx.compose.foundation.BorderStroke(1.dp, TvColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(TvColors.AccentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Phone,
                                contentDescription = null,
                                tint = TvColors.Accent,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "远程管理服务",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = TvColors.TextPrimary,
                            )
                            Text(
                                text = when (status) {
                                    ServiceStatus.Running -> "服务运行中，局域网设备可访问"
                                    ServiceStatus.Starting -> "正在启动服务…"
                                    ServiceStatus.Failed -> "服务启动失败，请重试"
                                },
                                fontSize = 13.sp,
                                color = TvColors.TextSecondary,
                            )
                        }
                    }
                    Text(
                        text = "用电脑或另一台手机的浏览器打开下面的地址，即可管理本机视频源、订阅、直播源与遥控播放。",
                        fontSize = 13.sp,
                        color = TvColors.TextSecondary,
                    )
                }
            }
            if (url != null) {
                RemoteActionButton(
                    text = "在浏览器打开管理页",
                    icon = Icons.Default.Phone,
                    onClick = { runCatching { uriHandler.openUri(url) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AddressCard(url = url, isMobile = true)
            if (error != null) {
                BannerCard(
                    text = error,
                    background = TvColors.Danger.copy(alpha = 0.12f),
                    borderColor = TvColors.Danger.copy(alpha = 0.45f),
                    textColor = TvColors.Danger,
                    action = {
                        RemoteActionButton(
                            text = "重启服务",
                            icon = Icons.Default.Refresh,
                            onClick = actions::openRemoteManageDialog,
                        )
                    },
                )
            }
            state.remoteManageMessage?.let { message ->
                BannerCard(
                    text = message,
                    background = TvColors.AccentSoft,
                    borderColor = TvColors.Accent.copy(alpha = 0.5f),
                    textColor = TvColors.Accent,
                )
            }
            RemoteActionButton(
                text = if (showQr) "收起二维码" else "显示二维码（给另一台设备扫）",
                icon = Icons.Default.Phone,
                onClick = { showQr = !showQr },
                modifier = Modifier.fillMaxWidth(),
            )
            if (showQr) {
                QrCard(
                    url = url,
                    error = error,
                    qrSizeDp = 220,
                    onRetry = actions::openRemoteManageDialog,
                )
            }
            FeaturesCard(twoColumns = false)
            Text(
                text = "服务仅在本机局域网内可用；退出本页后服务自动停止，修改会立即同步保存。",
                fontSize = 12.sp,
                color = TvColors.TextTertiary,
                textAlign = TextAlign.Center,
            )
            RemoteActionButton(
                text = "停止服务并退出",
                onClick = actions::closeRemoteManageDialog,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StatusPill(status: ServiceStatus) {
    val (color, text) = when (status) {
        ServiceStatus.Running -> TvColors.Success to "服务运行中"
        ServiceStatus.Starting -> TvColors.Warning to "正在启动…"
        ServiceStatus.Failed -> TvColors.Danger to "启动失败"
    }
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.12f),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(7.dp))
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
        }
    }
}

@Composable
private fun QrCard(
    url: String?,
    error: String?,
    qrSizeDp: Int,
    onRetry: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = TvColors.SurfaceRaised,
        border = androidx.compose.foundation.BorderStroke(1.dp, TvColors.Border),
    ) {
        Box(
            modifier = Modifier.size((qrSizeDp + 56).dp),
            contentAlignment = Alignment.Center,
        ) {
            val qrBitmap = remember(url) { url?.let { createQrBitmap(it, 384) } }
            when {
                error != null -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = TvColors.Danger,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "服务未能启动",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TvColors.TextPrimary,
                    )
                    RemoteActionButton(text = "重试", icon = Icons.Default.Refresh, onClick = onRetry)
                }
                url == null -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CircularProgressIndicator(
                        color = TvColors.Accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = "正在启动远程管理服务…",
                        fontSize = 14.sp,
                        color = TvColors.TextSecondary,
                    )
                }
                qrBitmap != null -> Box(
                    modifier = Modifier
                        .size(qrSizeDp.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .padding(10.dp),
                ) {
                    androidx.compose.foundation.Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "远程管理二维码",
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                else -> Text(
                    text = "二维码生成失败\n请用右侧地址访问",
                    fontSize = 14.sp,
                    color = TvColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

@Composable
private fun AddressCard(
    url: String?,
    isMobile: Boolean,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(url) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = TvColors.SurfaceRaised,
        border = androidx.compose.foundation.BorderStroke(1.dp, TvColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "访问地址",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                color = TvColors.TextTertiary,
            )
            Text(
                text = url ?: "正在生成地址…",
                fontSize = if (isMobile) 18.sp else 23.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (url != null) TvColors.Accent else TvColors.TextTertiary,
                maxLines = if (isMobile) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            RemoteActionButton(
                text = if (copied) "已复制" else "复制地址",
                onClick = {
                    val value = url ?: return@RemoteActionButton
                    clipboard.setText(AnnotatedString(value))
                    copied = true
                },
                enabled = url != null,
                modifier = if (isMobile) Modifier.fillMaxWidth() else Modifier,
            )
        }
    }
}

@Composable
private fun BannerCard(
    text: String,
    background: Color,
    borderColor: Color,
    textColor: Color,
    action: (@Composable () -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = background,
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                fontSize = 14.sp,
                color = textColor,
                modifier = Modifier.weight(1f),
            )
            if (action != null) {
                Spacer(Modifier.width(12.dp))
                action()
            }
        }
    }
}

@Composable
private fun FeaturesCard(twoColumns: Boolean) {
    val features = listOf(
        "视频源增删、测速与屏蔽",
        "IPTV 直播源与默认源设置",
        "订阅地址 / JSON 一键导入",
        "平台站点删除与恢复",
        "视频分类屏蔽（即时生效）",
        "修改立即同步到电视并保存",
    )
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = TvColors.Surface.copy(alpha = 0.72f),
        border = androidx.compose.foundation.BorderStroke(1.dp, TvColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(
                text = "可以管理什么",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp,
                color = TvColors.TextSecondary,
            )
            features.chunked(if (twoColumns) 2 else 1).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    rowItems.forEach { feature ->
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = TvColors.Accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = feature,
                                fontSize = 14.sp,
                                color = TvColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** 本页统一的胶囊按钮：TV 遥控器可聚焦（放大 + 描边），手机保持 48dp 触控热区。 */
@Composable
private fun RemoteActionButton(
    text: String,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .then(
                if (enabled) {
                    Modifier.tvFocusScale(
                        shape = shape,
                        idleBorder = TvColors.Border.copy(alpha = 0.6f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .onFocusChanged { focused = enabled && (it.isFocused || it.hasFocus) }
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        shape = shape,
        color = when {
            !enabled -> TvColors.SurfaceRaised.copy(alpha = 0.35f)
            focused -> TvColors.Accent
            else -> TvColors.SurfaceRaised
        },
        contentColor = when {
            !enabled -> TvColors.TextTertiary
            focused -> Color.Black
            else -> TvColors.TextPrimary
        },
        tonalElevation = if (focused) 6.dp else 0.dp,
        shadowElevation = if (focused) 8.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (icon != null) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text(
                text = text,
                fontSize = 15.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 生成二维码；超长/非法 URL 时 QRCodeWriter.encode 会抛 WriterException，
 * 组合内抛异常会直接崩溃，这里降级为 null，由调用方展示空态。
 */
fun createQrBitmap(content: String, size: Int): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        for (x in 0 until size) {
            pixels[y * size + x] = if (matrix[x, y]) {
                android.graphics.Color.BLACK
            } else {
                android.graphics.Color.WHITE
            }
        }
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}.getOrNull()
