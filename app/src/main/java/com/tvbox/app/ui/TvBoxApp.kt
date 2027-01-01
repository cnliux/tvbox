package com.tvbox.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent as AndroidKeyEvent
import android.widget.Toast

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import com.tvbox.app.domain.GridColumns
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import com.tvbox.app.ui.settings.createQrBitmap
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import com.tvbox.app.crash.AnrWatchdog
import com.tvbox.app.data.TextFileExporter
import com.tvbox.app.domain.AnrConservativePolicy
import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.ApiLineFilter
import com.tvbox.app.domain.Category
import com.tvbox.app.domain.DangerousAction
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.HealthPageMetrics
import com.tvbox.app.domain.ParentalLock
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.domain.dangerousActionConfirmation
import com.tvbox.app.domain.effectiveKidsLockPinHash
import com.tvbox.app.domain.filterApiLineGroups
import com.tvbox.app.domain.groupApiLinesBySubscription
import com.tvbox.app.ui.components.AppHeader
import com.tvbox.app.ui.components.CategoryPill
import com.tvbox.app.ui.components.DoubanHotPosterCard
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.components.ErrorState
import com.tvbox.app.ui.components.TvA11y
import com.tvbox.app.ui.components.GuidedEmptyState
import com.tvbox.app.ui.components.HistoryItemCard
import com.tvbox.app.ui.components.LoadingState
import com.tvbox.app.ui.components.MoviePosterCard
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.components.SkeletonGrid
import com.tvbox.app.ui.components.tvFocusScale
import com.tvbox.app.ui.history.MobileHistoryScreen
import com.tvbox.app.ui.settings.RemoteManagePage
import com.tvbox.app.ui.settings.SettingsMobileScreen
import com.tvbox.app.ui.settings.SettingsTvSplitScreen
import com.tvbox.app.ui.settings.source.SOURCE_HEALTH_CARD_HOLD_MS
import com.tvbox.app.ui.settings.source.SourceHealthCardOverlay
import com.tvbox.app.ui.settings.source.buildSourceHealthCardModel
import com.tvbox.app.ui.settings.source.buildSourceHealthReport
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.ui.theme.TvLayout

@Composable
fun TvBoxApp(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onStartUpdateDownload: () -> Unit = actions::startUpdateDownload,
    onInstallUpdate: (String) -> Unit = {},
    onOpenUpdateSettings: () -> Unit = {},
    onSaveUpdateApk: (String) -> Unit = {},
    onShowHealthPanel: () -> Unit = {},
) {
    val screenStateHolder = rememberSaveableStateHolder()
    val context = LocalContext.current
    LaunchedEffect(state.settingsSaveError) {
        val message = state.settingsSaveError ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        actions.consumeSettingsSaveError()
    }
    // 节目预约写入/取消/清空的一次性结果提示；展示后立即消费，避免重复弹。
    LaunchedEffect(state.epgReminderMessage) {
        val message = state.epgReminderMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        actions.consumeEpgReminderMessage()
    }
    LaunchedEffect(state.downloadMessage) {
        val message = state.downloadMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        actions.consumeDownloadMessage()
    }
    // 导航层级由设备模式决定：手机走底部导航，电视走页面内顶部快捷入口。
    // LocalTouchMode 必须在根部提供，否则更新弹窗等顶层覆盖层在手机上仍读到 TV 默认值。
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    CompositionLocalProvider(LocalTouchMode provides isMobile) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (isMobile) {
            MobileNavWrapper(
                state = state,
                actions = actions,
            ) { navScreen ->
                MobileNavScreenContent(
                    holder = screenStateHolder,
                    state = state,
                    actions = actions,
                    navScreen = navScreen,
                )
            }
        } else {
            TvBoxScreen(
                holder = screenStateHolder,
                state = state,
                actions = actions,
            )
        }
        AppUpdateDialog(
            state = state,
            actions = actions,
            onStartUpdateDownload = onStartUpdateDownload,
            onInstallUpdate = onInstallUpdate,
            onSaveUpdateApk = onSaveUpdateApk,
        )
        // 远程管理全屏页必须渲染在 TvBoxApp 根层：TV 首页的数字 0 快捷键会直接
        // openRemoteManageDialog()（HomeScreen 的 shortcutMap），若只在设置页渲染，
        // 首页按 0 后无任何可见反馈、HTTP 服务却在后台静默启动，直到用户进入设置
        // 页才看到界面（PD-6）。放在根层后任何页面按 0 都立即出现全屏页。
        if (state.remoteManageDialogVisible) {
            RemoteManagePage(state = state, actions = actions, isMobile = isMobile)
        }
        UpdateDownloadCard(
            state = state,
            onRetry = onStartUpdateDownload,
            onInstall = onInstallUpdate,
            onOpenSettings = onOpenUpdateSettings,
            onSaveApk = onSaveUpdateApk,
            onCancelDownload = actions::cancelUpdateDownload,
            onDismiss = actions::dismissUpdateCard,
            modifier = Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
        )
        NotificationPermissionDeniedDialog(
            denial = state.notificationPermissionDenial,
            onDismiss = actions::consumeNotificationPermissionDenial,
            onRetry = onStartUpdateDownload,
        )
        // T3-24：连按菜单键 5 次触发的本机健康面板
        HealthPanel(
            visible = state.showHealthPanel,
            snapshot = state.healthSnapshot,
            onDismiss = {
                actions.dismissHealthPanel()
                onShowHealthPanel()
            },
        )
        // S5-29：ANR 保守降级模式生效时的顶部琥珀条。标志由看门狗线程置位（@Volatile），
        // 这里每次重组直接读取，置位后的下一帧即显示；纯展示、不可交互。
        if (AnrConservativePolicy.showAmberBanner(AnrWatchdog.isConservativeMode)) {
            AnrConservativeBanner(
                modifier = Modifier.align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp),
            )
        }
        // 节目预约到点提醒：根层弹窗，播放页也能看到；一键跳频道由 ViewModel 切直播并定位。
        EpgReminderPromptDialog(reminder = state.pendingEpgReminder, actions = actions)
    }
    }
}

/** S5-29：ANR 保守降级模式下顶部的琥珀色提示条，说明哪些能力被自动降档。 */
@Composable
private fun AnrConservativeBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFB26A00))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "性能保护模式：检测到系统卡顿，已自动关闭弹幕并降低搜索并发 / 健康检查超时",
            color = Color(0xFFFFE082),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** 通知权限被拒后的可操作提示：临时拒绝可重试，「不再询问」只能去系统设置开启。 */
@Composable
private fun NotificationPermissionDeniedDialog(
    denial: NotificationPermissionDenial?,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    if (denial == null) return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("通知权限未授予") },
        text = { Text(denial.message) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                if (denial.permanent) openAppNotificationSettings(context) else onRetry()
            }) {
                Text(if (denial.permanent) "去设置" else "重试授权")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        },
    )
}

/** T3-24：连按菜单键 5 次触发的本机健康面板，展示启动/卡顿/内存指标。 */
@Composable
private fun HealthPanel(
    visible: Boolean,
    snapshot: com.tvbox.app.domain.HealthSnapshot,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("本机健康诊断") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(HealthPageMetrics.format(snapshot), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "提示：连续 5 次按菜单键打开此面板；数据仅本地展示，不上报。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

/** 打开系统通知设置；部分盒子 ROM 无通知设置页时回退到应用详情/系统设置。 */
private fun openAppNotificationSettings(context: Context) {
    val packageUri = Uri.parse("package:${context.packageName}")
    val candidates = listOf(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (intent in candidates) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: Exception) {
            // 当前设备没有该设置页，继续尝试下一个候选。
        }
    }
    Toast.makeText(context, "无法打开系统设置，请到应用管理中允许 TVBox 通知", Toast.LENGTH_LONG).show()
}

/** 卡片“下载停滞提示”的等待时长：进度停在 0/未知超过该时间即提示用户可取消重试。 */
private const val DOWNLOAD_STALLED_HINT_DELAY_MS = 10_000L

@Composable
private fun UpdateDownloadCard(
    state: TvBoxUiState,
    onRetry: () -> Unit,
    onInstall: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onSaveApk: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val update = state.availableUpdate ?: return
    val downloading = state.updateDownloading
    val downloadedApkPath = state.updateDownloadedApkPath
    val errorCardVisible = !downloading && downloadedApkPath == null && state.updateError != null
    if (state.updateDialogVisible || state.updateCardDismissed ||
        (!downloading && downloadedApkPath == null && state.updateError == null)
    ) return
    // 弱网兜底：进度长期停在 0/未知时提示可取消；此时返回键 = 取消下载。
    // 正常推进时不拦截返回键，让系统返回继续用于页面导航。
    var downloadStalled by remember { mutableStateOf(false) }
    LaunchedEffect(downloading, state.updateDownloadProgress) {
        downloadStalled = false
        if (downloading && (state.updateDownloadProgress == null || state.updateDownloadProgress == 0)) {
            delay(DOWNLOAD_STALLED_HINT_DELAY_MS)
            downloadStalled = true
        }
    }
    if (downloading && downloadStalled) {
        BackHandler { onCancelDownload() }
    } else if (errorCardVisible) {
        // 失败卡片：返回键只关闭卡片，不打断用户在底层页面的返回导航。
        BackHandler { onDismiss() }
    }
    Surface(
        modifier = modifier.width(240.dp), shape = RoundedCornerShape(14.dp),
        color = Color(0xEE151C19), contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("更新 ${update.versionName}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                if (downloading) Text(state.updateDownloadProgress?.let { "$it%" } ?: "下载中",
                    style = MaterialTheme.typography.labelMedium, color = TvColors.Success)
                // 下载中 X = 取消下载；失败态 X = 关闭卡片。完成后保留安装入口，不提供关闭。
                if (downloading || errorCardVisible) {
                    IconButton(onClick = if (downloading) onCancelDownload else onDismiss) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = if (downloading) "取消下载" else "关闭",
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            if (downloading) {
                val progress = state.updateDownloadProgress
                if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(),
                    color = TvColors.Success, trackColor = Color.White.copy(alpha = 0.15f))
                Text("可继续使用，完成后打开安装界面", style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.65f))
                if (downloadStalled) {
                    Text("网络较慢，长时间无进展，可取消后重试", style = MaterialTheme.typography.labelSmall,
                        color = TvColors.Warning)
                }
                TextButton(onClick = onCancelDownload) { Text("取消下载", color = Color.White) }
            } else {
                val downloadedApkPath = state.updateDownloadedApkPath
                if (downloadedApkPath != null) {
                    val updateError = state.updateError
                    Text(if (state.updateAwaitingInstallPermission) "下载完成，等待安装授权" else "下载完成",
                        style = MaterialTheme.typography.bodySmall)
                    updateError?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                    }
                    state.updateExportMessage?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                    }
                    TextButton(onClick = { onInstall(downloadedApkPath) }, enabled = !state.updateExporting) {
                        Text(when {
                            state.updateAwaitingInstallPermission -> "授权并安装"
                            updateError != null -> "重试安装"
                            else -> "安装更新"
                        }, color = Color.White)
                    }
                    TextButton(onClick = { onSaveApk(downloadedApkPath) }, enabled = !state.updateExporting) {
                        Text(if (state.updateExporting) "正在保存…" else "保存安装包", color = Color.White)
                    }
                    if (state.updateAwaitingInstallPermission) {
                        TextButton(onClick = onOpenSettings) { Text("系统设置", color = Color.White) }
                    }
                } else {
                    Text(state.updateError.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    TextButton(onClick = onRetry) { Text("重新下载", color = Color.White) }
                }
            }
        }
    }
}

/** 屏幕内 rememberSaveable 状态按「屏幕 + 设备模式」隔离，切换电视/手机布局时不复用另一套布局的滚动/输入状态。 */
private fun screenSaveableKey(state: TvBoxUiState): String {
    // 仅详情页把影片标识纳入 key：详情页内点相关推荐跳到另一部影片时 screen 仍是 Detail，
    // 必须按影片隔离，否则 SaveableStateProvider 会复用上一部影片的滚动与焦点状态。
    // 非详情页不拼 detailMovie（导航离开详情页后 detailMovie 可能残留非 null，
    // 拼入 key 会让返回主页/历史/搜索时 key 变化，丢失列表滚动与焦点状态）。
    val detailKey = if (state.screen == TvScreen.Detail) {
        state.detailMovie?.let { "-${it.apiLineId}:${it.id}" }.orEmpty()
    } else {
        ""
    }
    return "${state.screen.name}-${state.effectiveDeviceMode.name}$detailKey"
}

@Composable
private fun TvBoxScreen(
    holder: SaveableStateHolder,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    holder.SaveableStateProvider(screenSaveableKey(state)) {
    when (state.screen) {
        TvScreen.Home -> HomeScreen(state = state, actions = actions)
        TvScreen.Favorites -> FavoriteScreen(state = state, actions = actions)
        TvScreen.History -> HistoryScreen(state = state, actions = actions)
        TvScreen.Downloads -> DownloadScreen(state = state, actions = actions)
        TvScreen.Search -> SearchScreen(state = state, actions = actions)
        TvScreen.Detail -> DetailScreen(state = state, actions = actions)
        TvScreen.Player -> PlayerScreen(state = state, actions = actions)
        TvScreen.Live -> LiveScreen(state = state, actions = actions)
        TvScreen.PlatformLive -> PlatformLiveScreen(state = state, actions = actions)
        TvScreen.Settings -> SettingsScreen(state = state, actions = actions)
        TvScreen.SourceManager -> SourceManagementScreen(state = state, actions = actions)
        TvScreen.LiveSourceManager -> LiveSourceManagementScreen(state = state, actions = actions)
        TvScreen.VideoSourceManager -> VideoSourceManagementScreen(state = state, actions = actions)
    }
}
}

@Composable
private fun AppUpdateDialog(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onStartUpdateDownload: () -> Unit,
    onInstallUpdate: (String) -> Unit,
    onSaveUpdateApk: (String) -> Unit,
) {
    val update = state.availableUpdate ?: return
    if (!state.updateDialogVisible) return
    val downloadedApkPath = state.updateDownloadedApkPath
    // #240：默认焦点落在"稍后再说"，防止 TV 遥控器按确认键误触发升级；强制更新无该按钮，不改焦点。
    val laterFocus = rememberTvFocusRequest(key = Unit, enabled = !update.force)
    AlertDialog(
        onDismissRequest = actions::dismissUpdateDialog,
        title = {
            Text("发现新版本 ${update.versionName}")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "当前版本可更新到 ${update.versionName}，请选择是否现在更新。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                // S7-40：优先显示 CHANGELOG「你会感觉到」的 3 行人话；老清单回退技术 changelog。
                val visibleNotes = update.releaseHighlights.ifEmpty { update.changelog }
                if (visibleNotes.isNotEmpty()) {
                    Text(
                        text = visibleNotes.joinToString(separator = "\n") { "- $it" },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (state.updateDownloading) {
                    val progress = state.updateDownloadProgress
                    if (progress == null) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("下载进度 $progress%")
                    }
                }
                if (downloadedApkPath != null) {
                    Text(
                        text = "安装包已下载完成，可直接安装或保存后手动安装。",
                        color = TvColors.Accent,
                    )
                    TextButton(onClick = { onSaveUpdateApk(downloadedApkPath) }, enabled = !state.updateExporting) {
                        Text(if (state.updateExporting) "正在保存…" else "保存安装包")
                    }
                    state.updateExportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                state.updateError?.let { updateError ->
                    Text(
                        text = updateError,
                        color = TvColors.Danger,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !state.updateDownloading && !state.updateExporting,
                onClick = {
                    if (downloadedApkPath != null) {
                        onInstallUpdate(downloadedApkPath)
                    } else {
                        onStartUpdateDownload()
                    }
                },
            ) {
                Text(
                    when {
                        state.updateDownloading -> "下载中"
                        downloadedApkPath != null && state.updateAwaitingInstallPermission -> "授权并安装"
                        downloadedApkPath != null && state.updateError != null -> "重试安装"
                        downloadedApkPath != null -> "安装更新"
                        state.updateError != null -> "重新下载"
                        else -> "立即更新"
                    },
                )
            }
        },
        dismissButton = if (!update.force) {
            {
                TextButton(
                    enabled = !state.updateDownloading,
                    onClick = actions::dismissUpdateDialog,
                    // #240：挂载 FocusRequester，配合上方 LaunchedEffect 让初始焦点落在"稍后再说"。
                    modifier = Modifier.then(laterFocus.anchor),
                ) {
                    Text("稍后再说")
                }
            }
        } else {
            null
        },
    )
}

/** 首页错误态次要动作：没有任何订阅时引导导入订阅，有订阅但当前无可用源时引导去源管理。 */
private fun homeErrorSecondaryAction(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
): Pair<String, () -> Unit>? = when {
    state.allSourceLines.isEmpty() -> "导入订阅" to { actions.openVideoSourceManager() }
    state.apiLines.isEmpty() -> "去源管理" to { actions.openSourceManager() }
    else -> null
}

@Composable
private fun HomeScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    if (isMobile) {
        MobileHomeFeed(state = state, actions = actions)
        return
    }
    // T3-24：首页 jank 采样——仅在前台时启动。
    val homeContext = LocalContext.current
    val appHome = remember { (homeContext.applicationContext as? com.tvbox.app.TvBoxApplication) }
    val homeLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        val tracker = appHome?.frameTracker ?: return@DisposableEffect onDispose {}
        val lifecycleOwner = homeLifecycleOwner
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) tracker.start()
            else if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) tracker.stop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    PageSurface { padding ->
        val apiLineName = state.selectedApiLine?.name ?: "资源"
        // 站点源常用 total=Int.MAX_VALUE 表示「总数未知」，仓库层已归零：此时不显示「共 0 部」。
        val totalSuffix = if (state.total > 0) " / 共 ${state.total} 部" else ""
        val homeSubtitle = when {
            state.isShowingDoubanHot -> "豆瓣热播$totalSuffix"
            state.doubanHotFallbackActive -> "$apiLineName 最近更新$totalSuffix"
            else -> "$apiLineName 数据$totalSuffix"
        }
        val allCategoryFocusRequester = remember { FocusRequester() }
        val navigationFocusRequester = remember { FocusRequester() }
        val navigationScope = rememberCoroutineScope()
        var forceNavigationVisible by remember { mutableStateOf(false) }
        var movingToNavigation by remember { mutableStateOf(false) }
        var navigationUpHeld by remember { mutableStateOf(false) }
        // T6-42 少儿锁门禁：parentalLockEnabled 时按遥控 4/5 先过 PIN 校验才放行对应入口。
        // 门禁目标只在本页组合内存活：成功/取消后清空，导航离页后组合销毁，再次按 4/5 需重新校验。
        var pinGate by remember { mutableStateOf<ParentalLockGate?>(null) }
        val openLiveGuarded: () -> Unit = {
            if (state.appSettings.parentalLockEnabled) pinGate = ParentalLockGate.Live else actions.openLive()
        }
        val openPlatformLiveGuarded: () -> Unit = {
            if (state.appSettings.parentalLockEnabled) pinGate = ParentalLockGate.PlatformLive else actions.openPlatformLive()
        }
        val movieGridState = rememberLazyGridState()
        val homeFocus = rememberReturnFocus()
        val homeTopContentVisible by remember {
            derivedStateOf {
                movieGridState.firstVisibleItemIndex == 0 &&
                    movieGridState.firstVisibleItemScrollOffset == 0
            }
        }
        val showHomeTopContent = forceNavigationVisible || homeTopContentVisible || state.homeLoading || state.homeError != null
        LaunchedEffect(Unit) {
            if (homeFocus.lastKey == null) runCatching { allCategoryFocusRequester.requestFocus() }
        }
        // #1 页面恢复时强制复位焦点：从后台/系统设置返回（ON_RESUME）时盒子可能丢失焦点，
        // 显式把焦点拉回逻辑首项，避免回前台后方向键无响应。
        // F1 修复：此前无条件拉回分类行，会覆盖网格卡片的焦点记忆（RestoreGridFocus 按 key 恢复），
        // 导致每次回首页焦点都跳顶、需重新下滚。现改为——此前聚焦过网格卡片时优先恢复该卡片，
        // 恢复失败（卡片已不在列表/不可聚焦）才回落分类行；从未进网格时保持原行为。
        val homeLifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(homeLifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    // lastKey 是自定义 getter，先取局部变量以便非空智能转换。
                    val savedCardKey = homeFocus.lastKey
                    val restoredToCard = savedCardKey != null && homeFocus.request(savedCardKey)
                    if (!restoredToCard) {
                        runCatching { allCategoryFocusRequester.requestFocus() }
                    }
                }
            }
            homeLifecycleOwner.lifecycle.addObserver(observer)
            onDispose { homeLifecycleOwner.lifecycle.removeObserver(observer) }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    // 方向键上：导航栏回弹处理
                    if (event.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP && navigationUpHeld) {
                        if (event.type == KeyEventType.KeyUp) navigationUpHeld = false
                        return@onPreviewKeyEvent true
                    }
                    // 仅响应 KeyUp 事件，避免长按重复触发
                    if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                    // 数字快捷键映射（主键盘 + 小键盘统一处理）
                    // 1=历史 2=搜索 3=继续观看(历史页) 4=直播 5=平台直播 6=设置
                    // 7=豆瓣热播 8=源管理 9=刷新 0=远程管理
                    val shortcutMap = mapOf(
                        AndroidKeyEvent.KEYCODE_1       to { actions.openHistory() },
                        AndroidKeyEvent.KEYCODE_NUMPAD_1 to { actions.openHistory() },
                        AndroidKeyEvent.KEYCODE_2       to { actions.openSearch() },
                        AndroidKeyEvent.KEYCODE_NUMPAD_2 to { actions.openSearch() },
                        AndroidKeyEvent.KEYCODE_3       to { actions.openHistory() },
                        AndroidKeyEvent.KEYCODE_NUMPAD_3 to { actions.openHistory() },
                        // T6-42：数字 4/5 是少儿锁门禁入口（开关未开时行为与改动前完全一致）。
                        AndroidKeyEvent.KEYCODE_4       to openLiveGuarded,
                        AndroidKeyEvent.KEYCODE_NUMPAD_4 to openLiveGuarded,
                        AndroidKeyEvent.KEYCODE_5       to openPlatformLiveGuarded,
                        AndroidKeyEvent.KEYCODE_NUMPAD_5 to openPlatformLiveGuarded,
                        AndroidKeyEvent.KEYCODE_6       to { actions.openSettings() },
                        AndroidKeyEvent.KEYCODE_NUMPAD_6 to { actions.openSettings() },
                        AndroidKeyEvent.KEYCODE_7       to { actions.selectDoubanHot() },
                        AndroidKeyEvent.KEYCODE_NUMPAD_7 to { actions.selectDoubanHot() },
                        AndroidKeyEvent.KEYCODE_8       to { actions.openSourceManager() },
                        AndroidKeyEvent.KEYCODE_NUMPAD_8 to { actions.openSourceManager() },
                        AndroidKeyEvent.KEYCODE_9       to { actions.refreshHome(forceRefresh = true) },
                        AndroidKeyEvent.KEYCODE_NUMPAD_9 to { actions.refreshHome(forceRefresh = true) },
                        AndroidKeyEvent.KEYCODE_0       to { actions.openRemoteManageDialog() },
                        AndroidKeyEvent.KEYCODE_NUMPAD_0 to { actions.openRemoteManageDialog() },
                    )
                    shortcutMap[event.nativeKeyEvent.keyCode]?.let { it(); true } ?: false
                }
                .padding(padding),
        ) {
            AnimatedVisibility(visible = showHomeTopContent) {
                Column {
                    AppHeader(
                        title = "TVBox",
                        subtitle = homeSubtitle,
                        onHistory = actions::openHistory,
                        onFavorites = actions::openFavorites,
                        onSearch = actions::openSearch,
                        onLive = openLiveGuarded,
                        onPlatformLive = openPlatformLiveGuarded,
                        onSettings = actions::openSettings,
                        onScanManage = actions::openRemoteManageDialog,
                        firstActionModifier = Modifier.focusRequester(navigationFocusRequester),
                        titleContent = {
                            HomeSourceDropdownTitle(
                                state = state,
                                actions = actions,
                            )
                        },
                    )
                    HomeCategoryRows(
                        state = state,
                        onHot = actions::selectDoubanHot,
                        onParent = actions::selectParentCategory,
                        onChild = actions::selectChildCategory,
                        onFilterSelect = actions::selectCategoryFilter,
                        hotCategoryModifier = Modifier.focusRequester(allCategoryFocusRequester),
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
            when {
                state.homeLoading -> LoadingState(
                    text = "正在加载影片",
                    modifier = Modifier.weight(1f),
                )
                state.homeError != null -> {
                    val secondary = homeErrorSecondaryAction(state, actions)
                    ErrorState(
                        message = state.homeError,
                        onRetry = { actions.refreshHome(forceRefresh = true) },
                        modifier = Modifier.weight(1f),
                        secondaryActionLabel = secondary?.first,
                        onSecondaryAction = secondary?.second,
                    )
                }
                else -> MovieGrid(
                    state = state,
                    gridState = movieGridState,
                    onMovieClick = actions::openDetail,
                    onDoubanHotClick = actions::openDoubanHotDetail,
                    onLoadMore = actions::loadNextPage,
                    onRefresh = { actions.refreshHome(forceRefresh = true) },
                    focus = homeFocus,
                    onContinue = { actions.resumeHistory(it, TvScreen.Home) },
                    onMoveToNavigation = {
                        navigationUpHeld = true
                        forceNavigationVisible = true
                        if (!movingToNavigation) {
                            movingToNavigation = true
                            navigationScope.launch {
                                try {
                                    movieGridState.scrollToItem(0, 0)
                                    // The navigation can be outside composition until AnimatedVisibility expands it.
                                    for (attempt in 0..20) {
                                        withFrameNanos { }
                                        if (runCatching { navigationFocusRequester.requestFocus() }.getOrDefault(false)) break
                                    }
                                } finally {
                                    movingToNavigation = false
                                }
                            }
                        }
                    },
                    onContentFocused = { if (!movingToNavigation) forceNavigationVisible = false },
                    onDismissNotice = actions::dismissHomeNotice,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // T6-42 少儿锁门禁弹窗（Dialog 层，不参与 PageSurface 布局）：
        // 已设 PIN → Verify 模式校验；未设 PIN → Setup 模式引导设置（设置完成后
        // 本次不自动进入受锁目标，防止孩子把「设置 PIN」当成解锁通道）。
        // 门禁是遥控 4/5 唤出、没有触发按钮；取消/保存成功后留首页时，
        // 焦点残留在已销毁的弹窗焦点树上，显式拉回此前聚焦的卡片（否则分类行）。
        var pinGateCloseNonce by remember { mutableIntStateOf(0) }
        LaunchedEffect(pinGateCloseNonce) {
            if (pinGateCloseNonce == 0) return@LaunchedEffect
            val savedKey = homeFocus.lastKey
            for (attempt in 0..12) {
                withFrameNanos { }
                if (savedKey != null && homeFocus.request(savedKey)) return@LaunchedEffect
                if (runCatching { allCategoryFocusRequester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
        pinGate?.let { gate ->
            PinPadDialog(
                // PF-5：门禁统一读 kidsLockPinHash（旧 parentalLockPin 经迁移/回退等效可读）。
                mode = if (ParentalLock.isConfigured(state.appSettings.effectiveKidsLockPinHash())) {
                    PinPadMode.Verify
                } else {
                    PinPadMode.Setup
                },
                storedHash = state.appSettings.effectiveKidsLockPinHash(),
                onVerified = {
                    pinGate = null
                    when (gate) {
                        ParentalLockGate.Live -> actions.openLive()
                        ParentalLockGate.PlatformLive -> actions.openPlatformLive()
                    }
                },
                onPinHashSaved = { hash ->
                    // PF-5：PIN 一律写唯一字段 kidsLockPinHash，并清空旧字段防止回退复活。
                    actions.updateAppSettings { s -> s.copy(kidsLockPinHash = hash, parentalLockPin = "", parentalLockEnabled = true) }
                    pinGate = null
                    pinGateCloseNonce++
                },
                onDismiss = {
                    pinGate = null
                    pinGateCloseNonce++
                },
            )
        }
    }
}

/** T6-42 少儿锁需 PIN 校验的遥控入口（数字 4/5 的两个目标屏）。 */
private enum class ParentalLockGate { Live, PlatformLive }

/** 历史网格的首项是随滚动头部 item；数据下标 → 网格下标换算用。 */
private const val HISTORY_HEADER_ITEM_COUNT = 1

@Composable
private fun HistoryScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    PageSurface { padding ->
        var confirmClearHistory by remember { mutableStateOf(false) }
        var confirmDeleteSelected by remember { mutableStateOf(false) }
        // TV 端遥控器没有长按手势，用顶部「多选」按钮进入批量删除模式，
        // 每张卡片点击切换选中，确认键复用 onClick 语义即天然支持遥控器。
        var multiSelectMode by remember { mutableStateOf(false) }
        var selectedHistoryKeys by remember { mutableStateOf(emptySet<String>()) }
        val historyGrid = rememberLazyGridState()
        val historyFocus = rememberReturnFocus()
        // 网格首项是随滚动的头部 item，数据下标要 +1 才是网格 item 下标
        // （RestoreGridFocus 用该下标 scrollToItem，必须用网格下标而不是数据下标）。
        RestoreGridFocus(historyFocus, historyGrid, state.historyItems.mapIndexed { index, item -> "${item.apiLineId}:${item.movieId}" to index + HISTORY_HEADER_ITEM_COUNT })
        if (confirmClearHistory) {
            AlertDialog(
                onDismissRequest = { confirmClearHistory = false },
                title = { Text("清空历史") },
                // 危险操作文案统一由 domain 提供，明确「无法恢复」的具体后果。
                text = { Text(dangerousActionConfirmation(DangerousAction.ClearHistory)) },
                confirmButton = {
                    Button(
                        onClick = {
                            confirmClearHistory = false
                            actions.clearHistory()
                        },
                    ) {
                        Text("清空")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearHistory = false }) {
                        Text("取消")
                    }
                },
            )
        }
        if (confirmDeleteSelected) {
            AlertDialog(
                onDismissRequest = { confirmDeleteSelected = false },
                title = { Text("删除所选历史") },
                text = { Text("将删除选中的 ${selectedHistoryKeys.size} 条观看记录，删除后无法恢复。确认继续？") },
                confirmButton = {
                    Button(
                        onClick = {
                            confirmDeleteSelected = false
                            val selected = state.historyItems.filter {
                                "${it.apiLineId}:${it.movieId}" in selectedHistoryKeys
                            }
                            actions.removeHistoryItems(selected)
                            selectedHistoryKeys = emptySet()
                            multiSelectMode = false
                        },
                    ) {
                        Text("删除")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteSelected = false }) {
                        Text("取消")
                    }
                },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 修复顶部遮挡：历史页此前用 safeDrawing，在部分机型/主题下状态栏 inset 未生效，
                // 导致「历史」标题被状态栏压住。改用 systemBars 显式吸收（顶部状态栏 + 底部导航栏），
                // 底部列表最后一项不会被三键导航栏/手势条压住。
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(padding),
        ) {
            val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
            // 头部（标题 + 多选/清空/返回按钮）与列表合入同一滚动容器：
            // 固定在顶部会持续挤压下方网格可视区域（与本轮设置页同一规范）。
            val historyHeader: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "历史",
                            style = if (isMobile) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge,
                        )
                        if (state.historyUpdateChecking) {
                            Text(
                                text = "正在检查各源更新…",
                                color = MaterialTheme.colorScheme.primary,
                                style = if (isMobile) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                            )
                        } else {
                            Text(
                                text = "观看记录：继续上次的线路、集数和播放进度",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = if (isMobile) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (multiSelectMode) {
                            val allSelected = state.historyItems.isNotEmpty() &&
                                state.historyItems.all { "${it.apiLineId}:${it.movieId}" in selectedHistoryKeys }
                            Button(
                                onClick = {
                                    selectedHistoryKeys = if (allSelected) {
                                        emptySet()
                                    } else {
                                        state.historyItems.map { "${it.apiLineId}:${it.movieId}" }.toSet()
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = if (isMobile) Modifier.heightIn(min = 48.dp) else Modifier,
                            ) {
                                Text(if (allSelected) "取消全选" else "全选")
                            }
                            Button(
                                enabled = selectedHistoryKeys.isNotEmpty(),
                                onClick = { confirmDeleteSelected = true },
                                shape = RoundedCornerShape(8.dp),
                                modifier = if (isMobile) Modifier.heightIn(min = 48.dp) else Modifier,
                            ) {
                                Text("删除所选(${selectedHistoryKeys.size})")
                            }
                            Button(
                                onClick = {
                                    multiSelectMode = false
                                    selectedHistoryKeys = emptySet()
                                },
                                shape = RoundedCornerShape(8.dp),
                            ) { Text("取消") }
                        } else {
                            Button(
                                onClick = { actions.openDownloads() },
                                shape = RoundedCornerShape(8.dp),
                                modifier = if (isMobile) Modifier.heightIn(min = 48.dp) else Modifier,
                            ) {
                                Text("离线缓存")
                            }
                            Button(
                                enabled = state.historyItems.isNotEmpty(),
                                onClick = { multiSelectMode = true },
                                shape = RoundedCornerShape(8.dp),
                                modifier = if (isMobile) Modifier.heightIn(min = 48.dp) else Modifier,
                            ) {
                                Text("多选")
                            }
                            Button(
                                enabled = state.historyItems.isNotEmpty(),
                                onClick = { confirmClearHistory = true },
                                shape = RoundedCornerShape(8.dp),
                                modifier = if (isMobile) Modifier.heightIn(min = 48.dp) else Modifier,
                            ) {
                                Text("清空")
                            }
                        }
                        // 手机模式下「历史」是底部 Tab 的一级页面，没有「返回上一页」的语义：
                        // 顶部已由公共顶栏提供源切换/搜索/设置，底部有 Tab 导航，这个返回只会
                        // 把用户莫名送回首页。电视端保持原样（遥控器没有系统返回键）。
                        if (!isMobile) {
                            Button(
                                onClick = actions::goBack,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text("返回")
                            }
                        }
                    }
                }
            }
            if (state.historyItems.isEmpty()) {
                // 空态统一走共享 EmptyState：与详情/平台直播的空态保持同一层级（标题 + 说明 + 动作）。
                historyHeader()
                EmptyState(
                    title = "暂无观看历史",
                    subtitle = "在首页选择任意影片开始观看，进度会自动记录在这里",
                    actionLabel = "去看影片",
                    onAction = actions::goBack,
                )
            } else {
                // 手机模式按宽度自适应 3~4 列（与首页信息流同一档密度）；
                // 原先固定 2 列时一屏只能看到 4 张历史卡，续看命中率低。
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val hSpacing = if (isMobile) 8.dp else 18.dp
                    val hSidePadding = if (isMobile) 8.dp else 12.dp
                    val mobileColumns = if (isMobile) {
                        ((maxWidth - hSidePadding * 2 + hSpacing) / (108.dp + hSpacing))
                            .toInt()
                            .coerceIn(2, 4)
                    } else 0
                    val columns = if (isMobile) {
                        GridCells.Fixed(mobileColumns)
                    } else {
                        GridCells.Adaptive(minSize = TvLayout.HistoryGridMinWidth)
                    }
                    LazyVerticalGrid(
                        columns = columns,
                        state = historyGrid,
                        contentPadding = PaddingValues(start = hSidePadding, end = hSidePadding, top = 8.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(hSpacing),
                        verticalArrangement = Arrangement.spacedBy(if (isMobile) 10.dp else 22.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        // 头部作为网格首项随列表滚动；所有条目网格下标因此整体 +1。
                        item(key = "history-header", span = { GridItemSpan(maxLineSpan) }) {
                            historyHeader()
                        }
                        itemsIndexed(
                            state.historyItems,
                            key = { _, item -> "${item.apiLineId}:${item.movieId}" },
                        ) { index, item ->
                            val focusKey = "${item.apiLineId}:${item.movieId}"
                            HistoryItemCard(
                                item = item,
                                onClick = {
                                    historyFocus.mark(focusKey, index)
                                    if (multiSelectMode) {
                                        selectedHistoryKeys = if (focusKey in selectedHistoryKeys) {
                                            selectedHistoryKeys - focusKey
                                        } else {
                                            selectedHistoryKeys + focusKey
                                        }
                                    } else {
                                        actions.resumeHistory(item, TvScreen.History)
                                    }
                                },
                                selected = focusKey in selectedHistoryKeys,
                                modifier = historyFocus.modifier(focusKey, index),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    if (state.effectiveDeviceMode == DeviceMode.Mobile) {
        SettingsMobileScreen(state = state, actions = actions)
        return
    }
    SettingsTvSplitScreen(state = state, actions = actions)
    // 远程管理弹窗已提升到 TvBoxApp 根层统一渲染（PD-6），此处不再重复。
}

@Composable
private fun SettingsActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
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
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .focusable(enabled = enabled),
        shape = shape,
        color = when {
            !enabled -> TvColors.SurfaceRaised.copy(alpha = 0.35f)
            focused -> TvColors.Accent
            selected -> TvColors.AccentSoft
            else -> TvColors.Surface
        },
        contentColor = when {
            !enabled -> TvColors.TextTertiary
            focused -> Color.Black
            selected -> TvColors.AccentStrong
            else -> TvColors.TextPrimary
        },
        tonalElevation = if (focused) 8.dp else 0.dp,
        shadowElevation = if (focused) 10.dp else 0.dp,
    ) {
        // 触控热区至少 48dp，避免手机端按钮偏小导致误触。
        // 修复（手机端按钮文字被截）：原先强制单行 + 省略号，大字号或窄卡片下
        // 「打开远程管理（网页）」等长文案只剩前半截。改为自然换行 + 垂直留白。
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun HomeSourceDropdownTitle(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    var expanded by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // 来源筛选：默认全部合并；可只看内置/自定义或某个订阅带来的源。
    var filter by remember { mutableStateOf<ApiLineFilter>(ApiLineFilter.All) }
    val currentLine = state.selectedApiLine
    val groups = remember(state.apiLines, state.appSettings.subscriptionSources) {
        groupApiLinesBySubscription(state.apiLines, state.appSettings.subscriptionSources)
    }
    // 当前订阅已覆盖全部生效源时，默认组不存在：连「内置与自定义」筛选行一起隐藏，
    // 避免用户点进去只看到空列表（用户反馈的「删除内置和自定义」）。
    val hasBuiltinGroup = groups.any { !it.isSubscription }
    val effectiveFilter = if (filter == ApiLineFilter.Builtin && !hasBuiltinGroup) ApiLineFilter.All else filter
    val visibleGroups = remember(groups, effectiveFilter) { filterApiLineGroups(groups, effectiveFilter) }
    val shape = RoundedCornerShape(12.dp)
    Box {
        Surface(
            modifier = Modifier
                .clip(shape)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .clickable(enabled = state.apiLines.isNotEmpty(), role = Role.Button) { expanded = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = if (state.apiLines.isNotEmpty()) {
                        "视频源：${currentLine?.name ?: "未选择"}"
                    } else {
                        "暂无可用视频源"
                    }
                }
                .focusable(enabled = state.apiLines.isNotEmpty()),
            shape = shape,
            color = if (focused) TvColors.Accent.copy(alpha = 0.16f) else Color.Transparent,
            contentColor = if (focused) TvColors.Accent else TvColors.TextSecondary,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = currentLine?.name ?: "选择视频源",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "▾",
                    style = MaterialTheme.typography.titleMedium,
                    color = TvColors.TextSecondary,
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (state.apiLines.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("暂无可切换的视频源") },
                    onClick = { expanded = false },
                )
            } else {
                // 来源筛选行：全部（默认）/ 内置与自定义 / 全部已登记订阅。
                // 必须从 subscriptionSources 取列表，而不是只从当前生效源的分组取：
                // 隔离后非当前订阅的源不在 apiLines 里，否则切不回其他订阅。
                val subscriptionEntries = state.appSettings.subscriptionSources
                if (subscriptionEntries.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(if (effectiveFilter == ApiLineFilter.All) "✓ 全部源（默认）" else "全部源（默认）") },
                        onClick = { filter = ApiLineFilter.All },
                    )
                    if (hasBuiltinGroup) {
                        DropdownMenuItem(
                            text = { Text(if (effectiveFilter == ApiLineFilter.Builtin) "✓ 内置与自定义" else "内置与自定义") },
                            onClick = { filter = ApiLineFilter.Builtin },
                        )
                    }
                    subscriptionEntries.forEach { entry ->
                        val subscriptionFilter = ApiLineFilter.Subscription(entry.id)
                        val active = entry.id == state.appSettings.activeSubscriptionId
                        DropdownMenuItem(
                            text = {
                                Text(
                                    when {
                                        active && effectiveFilter == subscriptionFilter -> "✓ ${entry.name} · 使用中"
                                        active -> "${entry.name} · 使用中"
                                        effectiveFilter == subscriptionFilter -> "✓ ${entry.name}"
                                        else -> entry.name
                                    },
                                )
                            },
                            onClick = {
                                filter = subscriptionFilter
                                expanded = false
                                // 点击订阅源 → 设为当前订阅并重新拉取/解析该订阅内容，
                                // 首页源由导入流程回落到该订阅的第一个源。
                                actions.switchSubscriptionSource(entry.id)
                            },
                        )
                    }
                    HorizontalDivider()
                }
                if (visibleGroups.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text("该来源暂无视频源") },
                        onClick = { expanded = false },
                    )
                }
                visibleGroups.forEach { group ->
                    // 组标题行：不可点，仅标识来源；当前筛选下只有一个组时省略标题。
                    if (visibleGroups.size > 1 || effectiveFilter == ApiLineFilter.All) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "── ${group.label}（${group.lines.size}）──",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TvColors.TextSecondary,
                                )
                            },
                            onClick = {},
                            enabled = false,
                        )
                    }
                    group.lines.forEach { line ->
                        val selected = line.id == currentLine?.id
                        DropdownMenuItem(
                            text = { Text(if (selected) "已选 · ${line.name}" else line.name) },
                            onClick = {
                                expanded = false
                                actions.updateHomeApiLine(line.id)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeApiLineSetting(
    apiLines: List<ApiLine>,
    selectedApiLine: ApiLine?,
    customLineCount: Int,
    subscriptionSources: List<com.tvbox.app.domain.SubscriptionSource>,
    onSelect: (String) -> Unit,
    onSwitchSubscription: (String) -> Unit,
    onOpenConfig: (() -> Unit)?,
) {
    var expanded by remember { mutableStateOf(false) }
    // 来源筛选：默认全部合并；可只看内置/自定义或某个订阅带来的源。
    var filter by remember { mutableStateOf<ApiLineFilter>(ApiLineFilter.All) }
    val groups = remember(apiLines, subscriptionSources) {
        groupApiLinesBySubscription(apiLines, subscriptionSources)
    }
    // 当前订阅已覆盖全部生效源时，不再显示空的「内置与自定义」筛选。
    val hasBuiltinGroup = groups.any { !it.isSubscription }
    val effectiveFilter = if (filter == ApiLineFilter.Builtin && !hasBuiltinGroup) ApiLineFilter.All else filter
    val visibleGroups = remember(groups, effectiveFilter) { filterApiLineGroups(groups, effectiveFilter) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "首页渲染数据",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = selectedApiLine?.let { "当前使用：${it.name}" } ?: "请选择首页资源站",
                color = TvColors.TextSecondary,
            )
            Text(
                text = if (customLineCount > 0) {
                    "已添加 $customLineCount 条自定义 MacCms 接口"
                } else {
                    "暂无自定义接口"
                },
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                SettingsActionButton(
                    text = "${selectedApiLine?.name ?: "选择资源"} ▾",
                    enabled = apiLines.isNotEmpty(),
                    onClick = { expanded = true },
                )
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    // 来源筛选行：全部（默认）/ 内置与自定义 / 全部已登记订阅。
                    if (subscriptionSources.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(if (effectiveFilter == ApiLineFilter.All) "✓ 全部源（默认）" else "全部源（默认）") },
                            onClick = { filter = ApiLineFilter.All },
                        )
                        if (hasBuiltinGroup) {
                            DropdownMenuItem(
                                text = { Text(if (effectiveFilter == ApiLineFilter.Builtin) "✓ 内置与自定义" else "内置与自定义") },
                                onClick = { filter = ApiLineFilter.Builtin },
                            )
                        }
                        subscriptionSources.forEach { entry ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when {
                                            effectiveFilter == ApiLineFilter.Subscription(entry.id) -> "✓ ${entry.name}"
                                            else -> entry.name
                                        },
                                    )
                                },
                                onClick = {
                                    filter = ApiLineFilter.Subscription(entry.id)
                                    expanded = false
                                    onSwitchSubscription(entry.id)
                                },
                            )
                        }
                        HorizontalDivider()
                    }
                    if (visibleGroups.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("该来源暂无视频源") },
                            onClick = { expanded = false },
                        )
                    }
                    visibleGroups.forEach { group ->
                        if (visibleGroups.size > 1 || effectiveFilter == ApiLineFilter.All) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "── ${group.label}（${group.lines.size}）──",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TvColors.TextSecondary,
                                    )
                                },
                                onClick = {},
                                enabled = false,
                            )
                        }
                        group.lines.forEach { line ->
                            val selected = line.id == selectedApiLine?.id
                            DropdownMenuItem(
                                text = {
                                    Text(if (selected) "已选 · ${line.name}" else line.name)
                                },
                                onClick = {
                                    expanded = false
                                    onSelect(line.id)
                                },
                            )
                        }
                    }
                }
            }
            // 手机版不再提供网页配置入口，添加接口统一走页内"导入配置"。
            if (onOpenConfig != null) {
                SettingsActionButton(
                    text = "添加接口",
                    onClick = onOpenConfig,
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(
    title: String,
    subtitle: String,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = subtitle,
            color = TvColors.TextSecondary,
        )
    }
}

@Composable
private fun HomeCategoryRows(
    state: TvBoxUiState,
    onHot: () -> Unit,
    onParent: (Int) -> Unit,
    onChild: (Int) -> Unit,
    onFilterSelect: (String, String?) -> Unit,
    hotCategoryModifier: Modifier = Modifier,
) {
    val parentCategories = state.categories.filter { it.parentId == 0 }
    val selectedParent = state.selectedParentCategoryId
        ?.let { parentId -> state.categories.firstOrNull { it.id == parentId } }
    val childCategories = selectedParent
        ?.let { parent -> state.categories.filter { it.parentId == parent.id } }
        .orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                CategoryPill(
                    label = "热播",
                    selected = state.homeFeedMode == HomeFeedMode.DoubanHot,
                    onClick = onHot,
                    modifier = hotCategoryModifier,
                )
            }
            items(parentCategories, key = { it.id }) { category ->
                CategoryPill(
                    label = category.name,
                    selected = state.selectedParentCategoryId == category.id,
                    onClick = { onParent(category.id) },
                )
            }
        }
        if (selectedParent != null && childCategories.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    CategoryPill(
                        label = selectedParent.allChildrenLabel(),
                        selected = state.selectedCategoryId == null,
                        onClick = { onParent(selectedParent.id) },
                    )
                }
                items(childCategories, key = { it.id }) { category ->
                    CategoryPill(
                        label = category.name,
                        selected = state.selectedCategoryId == category.id,
                        onClick = { onChild(category.id) },
                    )
                }
            }
        }
        // 分类筛选行（MacCMS class[].filters）：选中子分类且该分类声明了筛选才渲染。
        val filterGroups = state.selectedCategoryId
            ?.let { id -> state.categories.firstOrNull { it.id == id }?.filters }
            .orEmpty()
        if (filterGroups.isNotEmpty()) {
            filterGroups.forEach { group ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = TvColors.TextSecondary,
                        maxLines = 1,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            CategoryPill(
                                label = "全部",
                                selected = state.categoryFilterSelections[group.key] == null,
                                onClick = { onFilterSelect(group.key, null) },
                            )
                        }
                        items(group.values, key = { "${group.key}:${it.value}" }) { option ->
                            CategoryPill(
                                label = option.label,
                                selected = state.categoryFilterSelections[group.key] == option.value,
                                onClick = {
                                    val selected = state.categoryFilterSelections[group.key] == option.value
                                    onFilterSelect(group.key, if (selected) null else option.value)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MovieGrid(
    state: TvBoxUiState,
    gridState: LazyGridState,
    onMovieClick: (Int) -> Unit,
    onDoubanHotClick: (com.tvbox.app.domain.DoubanHotItem) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    focus: ReturnFocus,
    onContinue: (com.tvbox.app.domain.WatchHistoryItem) -> Unit,
    onMoveToNavigation: () -> Unit,
    onContentFocused: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.continueWatchingLoading) {
        // 先等历史读完再渲染信息流：否则「继续观看」晚到时会把下方内容整体下移。
        LoadingState(text = "正在准备首页内容…", modifier = modifier)
        return
    }
    var loadMoreFocused by remember { mutableStateOf(false) }
    // #14 切换分类/线路/信息流上下文后，把焦点显式落到新内容首项，避免焦点残留在旧位置或丢失。
    var pendingFirstFocus by remember { mutableStateOf(false) }
    val contextKey = "${state.selectedApiLineId}:${state.homeFeedMode}:${state.selectedParentCategoryId}:${state.selectedCategoryId}"
    var savedContext by rememberSaveable { mutableStateOf(contextKey) }
    LaunchedEffect(contextKey) {
        if (savedContext != contextKey) {
            focus.reset()
            gridState.scrollToItem(0)
            savedContext = contextKey
            pendingFirstFocus = true
        }
        loadMoreFocused = false
    }
    val recent = state.continueWatchingItems
    val itemOffset = (if (recent.isNotEmpty()) 1 else 0) + (if (state.homeNotice != null) 1 else 0)
    // 首屏按设置条数展示；一旦用户触发「加载更多」（page > 1）就解除该上限。
    // 之前这里直接 take(设置值) 并把 hotCapReached 作为加载更多的开关，滑到底
    // 既不出「加载更多」也不触发自动加载，正是「下滑无法加载更多」的残留根因。
    // 现在：跟随用户配置的 doubanHotPageSize 决定首屏容量，不再有写死档位。
    val hotItems = if (state.isShowingDoubanHot) {
        if (state.page > 1) state.doubanHotMovies
        else state.doubanHotMovies.take(state.appSettings.doubanHotPageSize)
    } else {
        emptyList()
    }
    val focusItems = recent.map { "continue:${it.apiLineId}:${it.movieId}" to 0 } +
        if (state.isShowingDoubanHot) hotItems.mapIndexed { index, item -> "douban:${item.doubanId}" to index + itemOffset }
        else state.movies.mapIndexed { index, movie -> "${movie.apiLineId}:${movie.id}" to index + itemOffset }
    RestoreGridFocus(focus, gridState, focusItems)
    // #14 上下文切换后焦点落到新内容首项（continue 行或首张卡片）；首项未组合时保持待定，
    // 待 focusItems 变化后重试，避免分类切换后焦点残留在旧位置或直接丢失。
    LaunchedEffect(pendingFirstFocus, focusItems.firstOrNull()?.first) {
        if (pendingFirstFocus && focusItems.isNotEmpty()) {
            withFrameNanos { }
            if (focus.request(focusItems.first().first)) pendingFirstFocus = false
        }
    }
    val hasContent = if (state.isShowingDoubanHot) hotItems.isNotEmpty() else state.movies.isNotEmpty()
    if (!hasContent && recent.isEmpty() && state.homeNotice == null) {
        EmptyState(
            title = "当前分类没有可显示的内容",
            subtitle = "换一个分类或刷新试试",
            actionLabel = "刷新",
            onAction = onRefresh,
            modifier = modifier,
        )
        return
    }
    val configuredVideoColumns = GridColumns.clampConfigured(state.appSettings.videoGridColumns)
    val videoColumns = if (configuredVideoColumns > GridColumns.AUTO) {
        GridCells.Fixed(configuredVideoColumns)
    } else {
        GridCells.Adaptive(minSize = TvLayout.PosterGridMinWidth)
    }
    Column(modifier = modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = videoColumns,
            state = gridState,
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.weight(1f),
        ) {
            if (recent.isNotEmpty()) {
                item(key = "continue-watching", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(bottom = 16.dp)) {
                        Text("继续观看", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.keyCode != AndroidKeyEvent.KEYCODE_DPAD_UP) false
                                else {
                                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) onMoveToNavigation()
                                    true
                                }
                            }.focusGroup(),
                        ) {
                            items(recent, key = { "${it.apiLineId}:${it.movieId}" }) { history ->
                                HistoryItemCard(
                                    item = history,
                                    onClick = {
                                        focus.mark("continue:${history.apiLineId}:${history.movieId}", 0)
                                        onContinue(history)
                                    },
                                    modifier = Modifier.width(220.dp).then(
                                        focus.modifier("continue:${history.apiLineId}:${history.movieId}", 0)
                                    ).onFocusChanged { if (it.hasFocus) onContentFocused() },
                                )
                            }
                        }
                    }
                }
            }
            state.homeNotice?.let { notice ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        color = TvColors.SurfaceRaised,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = notice,
                                modifier = Modifier.weight(1f).padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
                                color = TvColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(
                                onClick = onDismissNotice,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("关闭")
                            }
                        }
                    }
                }
            }
            if (state.isShowingDoubanHot) {
                itemsIndexed(
                    hotItems,
                    key = { _, item -> item.doubanId.ifBlank { item.title } },
                ) { index, item ->
                    val focusKey = "douban:${item.doubanId}"
                    DoubanHotPosterCard(
                        item = item,
                        resolving = state.resolvingDoubanHotId == item.doubanId,
                        onClick = {
                            focus.mark(focusKey, index + itemOffset)
                            onDoubanHotClick(item)
                        },
                        modifier = focus.modifier(focusKey, index + itemOffset)
                            .onFocusChanged { if (it.hasFocus) onContentFocused() },
                    )
                }
            } else {
                itemsIndexed(
                    state.movies,
                    // 分类页可能返回重复影片（同站同 id），key 必须带下标，否则 Compose 直接崩。
                    key = { index, movie -> "${movie.apiLineId}-${movie.id}-$index" },
                ) { index, movie ->
                    val focusKey = "${movie.apiLineId}:${movie.id}"
                    MoviePosterCard(
                        movie = movie,
                        onClick = {
                            focus.mark(focusKey, index + itemOffset)
                            onMovieClick(movie.id)
                        },
                        modifier = focus.modifier(focusKey, index + itemOffset)
                            .onFocusChanged { if (it.hasFocus) onContentFocused() },
                    )
                }
            }
            if (state.canLoadMore || state.loadingMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        // 触底自动加载为主，按钮只是兜底（遥控器用户停在末项时也能看到反馈）。
                        LaunchedEffect(state.canLoadMore, state.loadingMore) {
                            if (state.canLoadMore && !state.loadingMore) {
                                onLoadMore()
                            }
                        }
                        if (state.loadingMore) {
                            Text("加载中...", color = TvColors.TextSecondary)
                        } else {
                            Button(
                                onClick = { onLoadMore() },
                                modifier = Modifier.onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        if (!loadMoreFocused && !state.loadingMore) onLoadMore()
                                        loadMoreFocused = true
                                    } else {
                                        loadMoreFocused = false
                                    }
                                },
                            ) { Text("加载更多") }
                        }
                    }
                }
            } else if (state.homeItemCount > 0) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = "已经到底了",
                        modifier = Modifier.padding(vertical = 16.dp),
                        color = TvColors.TextSecondary,
                    )
                }
            }
        }
    }
}

/** 手机模式首页竖向信息流：顶栏/引导条/分类/继续观看/提示全部随内容滚动，海报网格同屏可见更多行 */
@Composable
private fun MobileHomeFeed(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val mobileType = LocalMobileTypography.current
    if (state.continueWatchingLoading) {
        // 历史尚未读完时整体延迟渲染，避免「继续观看」行出现/消失造成列表上下跳。
        LoadingState(text = "正在准备首页内容…")
        return
    }
    val movieGridState = rememberLazyGridState()
    val contextKey = "${state.selectedApiLineId}:${state.homeFeedMode}:${state.selectedParentCategoryId}:${state.selectedCategoryId}"
    var savedContext by rememberSaveable { mutableStateOf(contextKey) }
    LaunchedEffect(contextKey) {
        if (savedContext != contextKey) {
            movieGridState.scrollToItem(0)
            savedContext = contextKey
        }
    }
    // 触底加载更多：layoutInfo 每次滚动都变，不能直接当 effect key（会反复重启协程并写回 state）。
    // derivedStateOf 只在布尔结果变化时通知下游，避免「滚动 → 重组 → effect 重跑 → 写 state」循环。
    val canLoadMore by remember(movieGridState) {
        derivedStateOf {
            val info = movieGridState.layoutInfo
            info.visibleItemsInfo.lastOrNull()?.index?.let { it >= info.totalItemsCount - 1 } == true
        }
    }
    // 同上：首屏按设置条数展示，加载更多后解除上限，保证自动加载能持续推进。
    val hotItems = if (state.isShowingDoubanHot) {
        if (state.page > 1) state.doubanHotMovies
        else state.doubanHotMovies.take(state.appSettings.doubanHotPageSize)
    } else {
        emptyList()
    }
    // T3-21：自动预取页数受内存档位约束；CRITICAL 档为 0 时不自动加载，手动「加载更多」仍可用。
    val prefetchPages = actions.autoPrefetchPages()
    LaunchedEffect(canLoadMore, state.canLoadMore, state.loadingMore, state.page, prefetchPages) {
        if (prefetchPages > 0 && state.page <= prefetchPages &&
            canLoadMore && state.canLoadMore && !state.loadingMore
        ) {
            actions.loadNextPage()
        }
    }
    // 单一 LazyVerticalGrid：顶栏 / 引导条 / 分类 / 继续观看 / 提示 全部作为 full-span header item
    // 放进网格并随内容滚动。此前它们常驻在网格上方，把首屏海报网格压到只剩 2 行；
    // 现在滑下去就滚走、腾出海报区，回到顶部时 header 又滚回来，视觉不变但不永久挤压网格。
    val gridSpacing = 8.dp
    val gridPadding = 8.dp
    var pullRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(state.homeLoading) {
        if (!state.homeLoading) pullRefreshing = false
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 手机端每格最小宽度：360~411dp 主流窄屏可放 3 列，480dp 以上自然升到 4 列。
        val capacity = ((maxWidth - gridPadding * 2 + gridSpacing) / (108.dp + gridSpacing))
            .toInt().coerceAtLeast(1)
        val effectiveCapacity = GridColumns.resolveTouch(state.appSettings.videoGridColumns, capacity)
        PullToRefreshBox(
            isRefreshing = pullRefreshing,
            onRefresh = {
                pullRefreshing = true
                actions.refreshHome(forceRefresh = true)
            },
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(effectiveCapacity),
                state = movieGridState,
                contentPadding = PaddingValues(start = gridPadding, top = 0.dp, end = gridPadding, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // 顶栏：视频源切换 / 搜索 / 设置，作为可滚动 header 的第一块，滑下去就滚走。
                item(span = { GridItemSpan(maxLineSpan) }) {
                    MobileTopBar(state = state, actions = actions, includeStatusBarInset = false)
                }
                // 引导横幅（未永久关闭时才显示）
                item(span = { GridItemSpan(maxLineSpan) }) {
                    MobileOnboardingBanner(state = state, actions = actions)
                }
                // 分类标签行（热播 + 一级分类）
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CategoryRow(state = state, actions = actions)
                }
                // 继续观看横滑卡片
                val recent = state.continueWatchingItems
                if (recent.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "继续观看",
                                style = mobileType.sectionTitle,
                                color = TvColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            ) {
                                items(recent, key = { "${it.apiLineId}:${it.movieId}" }) { history ->
                                    HistoryItemCard(
                                        item = history,
                                        onClick = { actions.resumeHistory(history, TvScreen.Home) },
                                        modifier = Modifier.width(140.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                // 提示条
                state.homeNotice?.let { notice ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            color = TvColors.SurfaceRaised,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = notice,
                                    modifier = Modifier.weight(1f).padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
                                    color = TvColors.TextSecondary,
                                    style = mobileType.body,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = actions::dismissHomeNotice,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text("关闭") }
                            }
                        }
                    }
                }
                // 影片标题（信息流归属）
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val apiLineName = state.selectedApiLine?.name ?: "资源"
                    val totalSuffix = if (state.total > 0) " · 共 ${state.total} 部" else ""
                    val feedTitle = when {
                        state.isShowingDoubanHot -> "豆瓣热播$totalSuffix"
                        state.doubanHotFallbackActive -> "$apiLineName 最近更新$totalSuffix"
                        else -> "$apiLineName$totalSuffix"
                    }
                    Text(
                        text = feedTitle,
                        style = mobileType.secondary,
                        color = TvColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 0.dp, vertical = 2.dp),
                    )
                }
                when {
                    state.homeLoading -> item(span = { GridItemSpan(maxLineSpan) }) {
                        // 与真实网格同一套 108dp 最小列宽推导，避免加载完成时列数跳变。
                        SkeletonGrid(columns = effectiveCapacity, modifier = Modifier.fillMaxWidth())
                    }
                    state.homeError != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                        val secondary = homeErrorSecondaryAction(state, actions)
                        ErrorState(
                            message = state.homeError.orEmpty(),
                            onRetry = { actions.refreshHome(forceRefresh = true) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            secondaryActionLabel = secondary?.first,
                            onSecondaryAction = secondary?.second,
                        )
                    }
                    else -> {
                        // 过滤/屏蔽导致「一条都不剩」时，给一个空态 + 刷新，而不是只剩标题下的空白。
                        val feedEmpty = if (state.isShowingDoubanHot) hotItems.isEmpty() else state.movies.isEmpty()
                        if (feedEmpty && !state.homeLoading && !state.loadingMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = "当前分类没有可显示的内容",
                                        style = mobileType.sectionTitle,
                                        color = TvColors.TextPrimary,
                                    )
                                    Text(
                                        text = "可能是分类被屏蔽，或该源此刻没有返回数据",
                                        style = mobileType.secondary,
                                        color = TvColors.TextSecondary,
                                    )
                                    Button(onClick = { actions.refreshHome(forceRefresh = true) }) {
                                        Text("刷新")
                                    }
                                }
                            }
                        }
                        if (state.isShowingDoubanHot) {
                            items(hotItems, key = { it.doubanId.ifBlank { it.title } }) { item ->
                                DoubanHotPosterCard(
                                    item = item,
                                    resolving = state.resolvingDoubanHotId == item.doubanId,
                                    onClick = { actions.openDoubanHotDetail(item) },
                                )
                            }
                        } else {
                            itemsIndexed(
                                state.movies,
                                // 分类页可能返回重复影片（同站同 id），key 必须带下标，否则 Compose 直接崩。
                                key = { index, movie -> "${movie.apiLineId}-${movie.id}-$index" },
                            ) { _, movie ->
                                MoviePosterCard(
                                    movie = movie,
                                    onClick = { actions.openDetail(movie.id) },
                                )
                            }
                        }
                        // 触底自动加载为主；按钮只作遥控器停在末项时的兜底。
                        if (state.canLoadMore || state.loadingMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    LaunchedEffect(state.canLoadMore, state.loadingMore) {
                                        if (state.canLoadMore && !state.loadingMore) actions.loadNextPage()
                                    }
                                    if (state.loadingMore) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                    } else {
                                        Button(onClick = actions::loadNextPage) { Text("加载更多") }
                                    }
                                }
                            }
                        } else if (state.homeItemCount > 0) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "已经到底了",
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                    color = TvColors.TextSecondary,
                                    style = mobileType.secondary,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 手机首页顶部分类行：热播 + 一级分类 + 子分类，作为可滚动 header 的一块。 */
@Composable
private fun CategoryRow(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val parentCategories = state.categories.filter { it.parentId == 0 }
    val selectedParent = state.selectedParentCategoryId?.let { id -> state.categories.firstOrNull { it.id == id } }
    val childCategories = selectedParent?.let { parent ->
        state.categories.filter { it.parentId == parent.id }
    }.orEmpty()
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            item {
                CategoryPill(
                    label = "热播",
                    selected = state.homeFeedMode == HomeFeedMode.DoubanHot,
                    onClick = actions::selectDoubanHot,
                )
            }
            items(parentCategories, key = { it.id }) { cat ->
                CategoryPill(
                    label = cat.name,
                    selected = state.selectedParentCategoryId == cat.id,
                    onClick = { actions.selectParentCategory(cat.id) },
                )
            }
        }
        if (selectedParent != null && childCategories.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                item {
                    CategoryPill(
                        label = selectedParent.allChildrenLabel(),
                        selected = state.selectedCategoryId == null,
                        onClick = { actions.selectParentCategory(selectedParent.id) },
                    )
                }
                items(childCategories, key = { it.id }) { cat ->
                    CategoryPill(
                        label = cat.name,
                        selected = state.selectedCategoryId == cat.id,
                        onClick = { actions.selectChildCategory(cat.id) },
                    )
                }
            }
        }
        val filterGroups = state.selectedCategoryId
            ?.let { id -> state.categories.firstOrNull { it.id == id }?.filters }
            .orEmpty()
        filterGroups.forEach { group ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = TvColors.TextSecondary,
                    maxLines = 1,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        CategoryPill(
                            label = "全部",
                            selected = state.categoryFilterSelections[group.key] == null,
                            onClick = { actions.selectCategoryFilter(group.key, null) },
                        )
                    }
                    items(group.values, key = { "${group.key}:${it.value}" }) { option ->
                        CategoryPill(
                            label = option.label,
                            selected = state.categoryFilterSelections[group.key] == option.value,
                            onClick = {
                                val selected = state.categoryFilterSelections[group.key] == option.value
                                actions.selectCategoryFilter(group.key, if (selected) null else option.value)
                            },
                        )
                    }
                }
            }
        }
    }
}
private fun Category.allChildrenLabel(): String {
    val baseName = name.removeSuffix("片")
    return "全部$baseName"
}

// ===== Source Management Screens =====

/**
 * 源管理工具栏：测速/排序/导出等批量操作、消息提示与本地搜索框。
 * 作为滚动容器的一个 item 随页面整体滚动；「添加接口」在手机端由右下角 FAB 承担。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceManagerToolbar(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    sourceQuery: String,
    onQueryChange: (String) -> Unit,
    onOpenImport: () -> Unit,
    exportMessage: String?,
    onExportTvbox: () -> Unit,
    onExportJson: () -> Unit,
    showImportButton: Boolean,
    unownedSourceCount: Int,
    onDeleteUnowned: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 工具按钮流式排布：电视宽屏保持一行，手机版窄屏/大字号自动换行不溢出。
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsActionButton(
                text = if (state.sourceTesting) "测速 ${state.sourceTestCompleted}/${state.sourceTestTotal}" else "一键测速并排列",
                enabled = !state.sourceTesting && state.apiLines.isNotEmpty(),
                onClick = actions::testAllSourcesAndSort,
            )
            SettingsActionButton(
                text = "按测速排序",
                enabled = !state.sourceTesting && !state.sourceImporting && state.apiLines.isNotEmpty(),
                onClick = actions::sortSourcesBySpeed,
            )
            SettingsActionButton(
                text = "一键屏蔽无效源",
                enabled = !state.sourceTesting && !state.sourceImporting && state.apiLines.isNotEmpty(),
                onClick = actions::blockInvalidSources,
            )
            SettingsActionButton(
                text = "删除无效源",
                enabled = !state.sourceTesting && !state.sourceImporting && state.apiLines.isNotEmpty(),
                onClick = actions::deleteInvalidSources,
            )
            // 手机端添加入口移至右下角 FAB；电视端保留按钮（遥控器点 FAB 语义不佳）。
            if (showImportButton) {
                SettingsActionButton(
                    text = "导入配置",
                    enabled = !state.sourceImporting,
                    onClick = onOpenImport,
                )
            }
            SettingsActionButton(
                text = "导出 TVBox",
                enabled = !state.sourceImporting && state.apiLines.isNotEmpty(),
                onClick = onExportTvbox,
            )
            SettingsActionButton(
                text = "导出 JSON",
                enabled = !state.sourceImporting && state.apiLines.isNotEmpty(),
                onClick = onExportJson,
            )
            // 历史版本导入的源没有订阅记录归属，会全部落在「内置与自定义」组；
            // 提供一键清理入口，避免用户逐个删除几百条。
            if (unownedSourceCount > 0) {
                SettingsActionButton(
                    text = "删除未归属源（$unownedSourceCount）",
                    enabled = !state.sourceTesting && !state.sourceImporting,
                    onClick = onDeleteUnowned,
                )
            }
        }
        state.sourceManagerMessage?.let { msg ->
            Text(text = msg, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        exportMessage?.let { msg ->
            Text(text = msg, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (state.sourceTesting) {
            LinearProgressIndicator(
                progress = { if (state.sourceTestTotal <= 0) 0f else state.sourceTestCompleted.toFloat() / state.sourceTestTotal },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // #288：源搜索过滤框。仅当存在源时显示，避免空态页多余控件。
        if (state.allSourceLines.isNotEmpty()) {
            OutlinedTextField(
                value = sourceQuery,
                onValueChange = onQueryChange,
                label = { Text("搜索源名称或地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 源测速状态标签：正常（有延迟）/ 失效（超时）/ 未测速，以及对应语义色。 */
@Composable
private fun sourceStatusLabel(lineId: String, latencies: Map<String, Long?>): Pair<String, Color> {
    return when (val latency = latencies[lineId]) {
        null -> {
            if (lineId in latencies) "失效" to MaterialTheme.colorScheme.error
            else "未测速" to MaterialTheme.colorScheme.onSurfaceVariant
        }
        else -> "正常" to MaterialTheme.colorScheme.primary
    }
}

/**
 * 源列表卡片（规范布局）：左侧「标题 + 副标题（测速 | 接口地址）」，
 * 右侧「状态标签（正常/失效）+ 箭头」；整卡可点，打开操作弹窗（测速/屏蔽/删除）。
 * T2-18：长按（combinedClickable 的 onLongClick，触摸/遥控按键通用）或焦点停留满
 * [SOURCE_HEALTH_CARD_HOLD_MS]（遥控器 onFocusChanged）进入源健康「体检卡」。
 */
@Composable
private fun SourceManageCard(
    line: ApiLine,
    isSelected: Boolean,
    isBlocked: Boolean,
    latencies: Map<String, Long?>,
    fingerprint: String,
    onCopyFingerprint: () -> Unit,
    onClick: () -> Unit,
    onOpenHealthCard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    var focused by remember { mutableStateOf(false) }
    val latencyLabel = sourceLatencyLabel(line.id, latencies)
    val (statusText, statusColor) = sourceStatusLabel(line.id, latencies)
    // T2-18：遥控器「焦点停留 1s 进入体检卡」——[onFocusChanged] 置位 focused 后，
    // 在此行停留满 [SOURCE_HEALTH_CARD_HOLD_MS] 才打开；卡片打开后焦点移到浮层，停留自然结束。
    LaunchedEffect(focused) {
        if (focused) {
            delay(SOURCE_HEALTH_CARD_HOLD_MS)
            if (focused) onOpenHealthCard()
        }
    }
    Surface(
        modifier = modifier
            .tvFocusScale(shape = shape)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                // T2-18：触摸/遥控器「按住」进入体检卡。combinedClickable 原生区分轻点与长按：
                // 轻点走操作弹窗，按住超过系统长按时长即进入体检卡（与 TV 焦点停留 1s 等价），
                // 且长按触发后抬手不会误触发轻点，避免弹窗叠加（项目内同用法见 HistoryCardRow）。
                onLongClick = onOpenHealthCard,
                onLongClickLabel = "打开源体检卡",
            )
            .focusable(),
        shape = shape,
        color = if (focused) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = buildString {
                            if (isSelected) append("已选 ")
                            append(line.name)
                            if (isBlocked) append("（已屏蔽）")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    // T2-11：8字符指纹标识，点击复制到剪贴板（siteId 的短形式）。
                    val badgeShape = RoundedCornerShape(4.dp)
                    Surface(
                        // M-04：徽章原约 16dp 高，手机上几乎点不中「复制指纹」。
                        // 这里把命中区抬到 48dp 最小触摸目标（视觉仍紧凑，仅扩热区），
                        // 并补无障碍标签，避免与父卡点击语义混淆。
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(onClickLabel = "复制指纹", onClick = onCopyFingerprint)
                            .semantics { contentDescription = TvA11y.action("源指纹 $fingerprint", "复制") }
                            .tvFocusScale(shape = badgeShape)
                            .focusable(),
                        shape = badgeShape,
                        color = TvColors.Accent.copy(alpha = 0.12f),
                        contentColor = TvColors.Accent,
                    ) {
                        Text(
                            text = "▪$fingerprint",
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                Text(
                    text = buildString {
                        append(latencyLabel)
                        append(" | ")
                        append(line.baseUrls.firstOrNull() ?: "")
                    },
                    // 原为 labelSmall 单行，手机端字太小且源地址只剩开头几个字符。
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = statusColor.copy(alpha = 0.14f),
                contentColor = statusColor,
            ) {
                Text(
                    text = statusText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Icon(
                imageVector = Icons.Default.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 源操作弹窗：测速、屏蔽/取消屏蔽、删除。 */
@Composable
private fun SourceActionDialog(
    line: ApiLine,
    isBlocked: Boolean,
    isTesting: Boolean,
    latencyLabel: String,
    onTest: () -> Unit,
    onToggleBlock: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = line.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = line.baseUrls.firstOrNull() ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "测速结果：$latencyLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsActionButton(text = if (isTesting) "..." else "测速", enabled = !isTesting, onClick = onTest)
                SettingsActionButton(text = if (isBlocked) "取消屏蔽" else "屏蔽", onClick = onToggleBlock)
                SettingsActionButton(text = "删除", onClick = onDelete)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
    )
}

@Composable
private fun LiveSourceSetting(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    // 以持久化值为 key：设置是异步从 SharedPreferences 读入的，首帧 state 还是空值，
    // 不绑 key 会让编辑框永久停留在"空"，用户看不到已保存的源，也无法确认默认标记。
    var urlsText by remember(state.appSettings.liveSourceUrls) {
        mutableStateOf(state.appSettings.liveSourceUrls.joinToString("\n"))
    }
    var defaultGroup by remember(state.appSettings.liveSourceDefaultGroup) {
        mutableStateOf(state.appSettings.liveSourceDefaultGroup)
    }
    var savedMessage by remember { mutableStateOf<String?>(null) }
    // 保存/清空后必须主动收起软键盘并清除焦点：edge-to-edge 下键盘 + 输入法候选栏会
    // 一直盖住页面下半部分，用户看不到也点不到「返回」，表现为「遮挡层无法退出」。
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val effectiveSources = remember(state.appSettings) {
        com.tvbox.app.domain.effectiveLiveSources(state.appSettings)
    }
    // 默认源按 URL 对齐生效直播源；指向已禁用/已删除订阅的旧默认视为「合并全部」。
    val defaultUrlKey = remember(
        state.appSettings.liveSourceUrls,
        state.appSettings.liveSourceDefaultIndex,
        effectiveSources,
    ) {
        val key = state.appSettings.liveSourceUrls
            .getOrNull(state.appSettings.liveSourceDefaultIndex)
            ?.let { com.tvbox.app.domain.liveSourceUrlKey(it) }
        key?.takeIf { k ->
            effectiveSources.any { com.tvbox.app.domain.liveSourceUrlKey(it.url) == k }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "自定义直播源地址（每行一个，支持 M3U/TXT）",
            style = MaterialTheme.typography.titleSmall,
            color = TvColors.TextSecondary,
        )
        OutlinedTextField(
            value = urlsText,
            onValueChange = { urlsText = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 160.dp),
            placeholder = { Text("https://example.com/live.m3u\nhttps://example.com/live.txt") },
            maxLines = 8,
        )

        if (effectiveSources.isNotEmpty()) {
            val selectedSourceIndex = state.live.selectedSourceIndex
            Text(
                text = "快速切换直播源（聚合全部启用订阅）",
                style = MaterialTheme.typography.titleSmall,
                color = TvColors.TextSecondary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selectedSourceIndex <= 0) TvColors.AccentSoft.copy(alpha = 0.18f)
                        else TvColors.SurfaceRaised.copy(alpha = 0.5f),
                    )
                    .clickable(role = Role.Button) { actions.selectLiveSourceFromSettings(0) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "合并全部",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selectedSourceIndex <= 0) FontWeight.Bold else FontWeight.Normal,
                    )
                    Text(
                        text = "合并全部启用订阅的直播源频道并去重",
                        style = MaterialTheme.typography.bodySmall,
                        color = TvColors.TextSecondary,
                    )
                }
                if (selectedSourceIndex <= 0) {
                    Text("当前", style = MaterialTheme.typography.labelSmall, color = TvColors.Accent)
                }
            }
            effectiveSources.forEachIndexed { index, spec ->
                val labelIndex = index + 1
                val selected = selectedSourceIndex == labelIndex
                val key = com.tvbox.app.domain.liveSourceUrlKey(spec.url)
                val result = state.live.sourceTestResults[key]
                val origin = com.tvbox.app.domain.liveSourceOriginOf(state.appSettings, spec.url)
                val isDefault = defaultUrlKey != null && key == defaultUrlKey
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) TvColors.AccentSoft.copy(alpha = 0.18f)
                            else TvColors.SurfaceRaised.copy(alpha = 0.5f),
                        )
                        .clickable(role = Role.Button) { actions.selectLiveSourceFromSettings(labelIndex) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = spec.name.ifBlank { spec.url },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                        )
                        if (spec.name.isNotBlank()) {
                            Text(
                                text = spec.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = TvColors.TextSecondary,
                                maxLines = 1,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = origin.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = TvColors.TextSecondary,
                            )
                            if (isDefault) {
                                Text(
                                    text = "默认",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TvColors.Accent,
                                )
                            }
                            if (selected) {
                                Text(
                                    text = "当前",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TvColors.Accent,
                                )
                            }
                        }
                        if (!result.isNullOrBlank()) {
                            Text(
                                text = result,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (result.contains("频道 /")) TvColors.Accent else TvColors.Danger,
                            )
                        }
                    }
                    Text(
                        text = if (isDefault) "✓ 默认" else "设为默认",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDefault) TvColors.TextSecondary else TvColors.Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button, enabled = !isDefault) {
                                actions.setLiveSourceDefaultUrl(spec.url)
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "持久保存直播源选择",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "关闭后每次启动回到「合并全部」",
                        style = MaterialTheme.typography.bodySmall,
                        color = TvColors.TextSecondary,
                    )
                }
                Switch(
                    checked = state.appSettings.livePersistSelectedSource,
                    onCheckedChange = actions::updateLivePersistSelectedSource,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsActionButton(
                    text = if (state.live.sourceTesting) "测试中…" else "测试直播源",
                    enabled = !state.live.sourceTesting,
                    onClick = actions::testLiveSources,
                )
            }
            state.live.sourceTestSummary?.let { summary ->
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.Accent,
                )
            }
        }

        // 默认直播源设置区：列出全部启用订阅的直播源 + 「合并全部」。
        if (effectiveSources.isNotEmpty()) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "默认直播源（优先使用；不可用时自动切换备用源）",
                    style = MaterialTheme.typography.titleSmall,
                    color = TvColors.TextSecondary,
                )
                val mergeSelected = defaultUrlKey.isNullOrBlank()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (mergeSelected) TvColors.AccentSoft.copy(alpha = 0.15f)
                            else TvColors.SurfaceRaised.copy(alpha = 0.5f),
                        )
                        .clickable(role = Role.Button) { actions.setLiveSourceDefaultUrl("") }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "合并全部",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (mergeSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                        Text(
                            text = "合并全部启用订阅的直播源频道并去重",
                            style = MaterialTheme.typography.bodySmall,
                            color = TvColors.TextSecondary,
                        )
                    }
                    Text(
                        text = if (mergeSelected) "✓ 默认" else "设为默认",
                        style = MaterialTheme.typography.labelSmall,
                        color = TvColors.Accent,
                    )
                }
                effectiveSources.forEach { spec ->
                    val isDefault = defaultUrlKey != null &&
                        com.tvbox.app.domain.liveSourceUrlKey(spec.url) == defaultUrlKey
                    val origin = com.tvbox.app.domain.liveSourceOriginOf(state.appSettings, spec.url)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            color = if (isDefault) TvColors.AccentSoft.copy(alpha = 0.15f)
                                    else TvColors.SurfaceRaised.copy(alpha = 0.5f),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = if (isDefault) "✓ ${spec.name.ifBlank { spec.url }}" else spec.name.ifBlank { spec.url },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = origin.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TvColors.TextSecondary,
                                    )
                                    if (isDefault) {
                                        Text(
                                            text = "默认",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TvColors.Accent,
                                        )
                                    }
                                }
                            }
                        }
                        if (isDefault) {
                            SettingsActionButton(
                                text = "✓ 默认",
                                onClick = {},
                                enabled = false,
                                selected = true,
                            )
                        } else {
                            SettingsActionButton(
                                text = "设为默认",
                                onClick = { actions.setLiveSourceDefaultUrl(spec.url) },
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = "默认频道分组名（可选，不填则保持源内分组）",
            style = MaterialTheme.typography.titleSmall,
            color = TvColors.TextSecondary,
        )
        OutlinedTextField(
            value = defaultGroup,
            onValueChange = { defaultGroup = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("例如：体育、新闻、综合") },
            singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsActionButton(
                text = "保存直播源",
                onClick = {
                    val urls = urlsText.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                    // 默认项按 URL 保留（未传下标时 updateLiveSourceUrls 按 URL 重算），
                    // 用户增删/重排行后不会静默指到别的源。
                    actions.updateLiveSourceUrls(urls, defaultGroup)
                    savedMessage = "已保存 ${urls.size} 个直播源"
                    // 保存后立即收起键盘：否则输入法会一直遮住页面与「返回」按钮。
                    keyboardController?.hide()
                    focusManager.clearFocus()
                },
            )
            SettingsActionButton(
                text = "清空直播源",
                enabled = state.appSettings.liveSourceUrls.isNotEmpty() || urlsText.isNotBlank(),
                onClick = {
                    actions.updateLiveSourceUrls(emptyList(), "", -1)
                    actions.clearLiveSourceDefaultIndex()
                    urlsText = ""
                    defaultGroup = ""
                    savedMessage = "已清空直播源"
                    keyboardController?.hide()
                    focusManager.clearFocus()
                },
            )
        }
        savedMessage?.let { msg ->
            Text(text = msg, color = TvColors.Accent, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PlatformLiveSiteSetting(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val blockedIds = state.appSettings.blockedPlatformSiteIds
    val sites = state.platformLiveAllSites.ifEmpty { state.platformLiveSites }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (sites.isEmpty()) {
            Text(
                text = "站点列表加载中或当前不可用",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        sites.forEach { site ->
            val blocked = site.id in blockedIds
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = site.name + if (blocked) "（已删除）" else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = if (blocked) "已删除，可在本页恢复" else site.description,
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                SettingsActionButton(
                    text = if (blocked) "恢复" else "删除",
                    onClick = { actions.togglePlatformLiveSiteBlocked(site.id) },
                )
            }
        }
    }
}

private fun sourceLatencyLabel(lineId: String, latencies: Map<String, Long?>): String {
    return when (val latency = latencies[lineId]) {
        null -> if (lineId in latencies) "超时" else "未测速"
        else -> "${latency}ms"
    }
}

/**
 * 管理页头部：电视模式保持"大标题 + 右侧按钮行"；手机版改为竖向堆叠，
 * 按钮用 FlowRow 自动换行，避免窄屏 + 大字号下标题与按钮互相挤出屏幕。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManageScreenHeader(
    title: String,
    subtitle: String,
    isMobile: Boolean,
    buttons: @Composable () -> Unit,
) {
    if (isMobile) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TvColors.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.TextSecondary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { buttons() }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.headlineLarge)
                Text(text = subtitle, color = TvColors.TextSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons() }
        }
    }
}

@Composable
private fun SourceManagementScreen(state: TvBoxUiState, actions: TvBoxViewModel) {
    // 全屏管理页必须自己接管系统返回键：外层 MainActivity 的 BackHandler 会被内层
    // 输入法/焦点状态吞掉，导致保存后按返回无反应，看起来像「遮挡层无法退出」。
    BackHandler { actions.goBack() }
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    PageSurface { padding ->
        // 一体滚动：标题栏、说明文字与内容卡片放在同一个 LazyVerticalGrid 里，
        // 随用户滑动一起滚出屏幕；不再把头部固定在顶部挤压列表可视区域。
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = TvLayout.SettingsGridMinWidth),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(padding),
        ) {
            item(key = "source-hub-header", span = { GridItemSpan(maxLineSpan) }) {
                ManageScreenHeader(
                    title = "源管理",
                    subtitle = if (isMobile) "视频接口、直播源与首页渲染数据统一管理（支持地址导入与页内管理）" else "视频接口、直播源与首页渲染数据统一管理（支持网页管理与地址导入）",
                    isMobile = isMobile,
                ) {
                    SettingsActionButton(text = "视频接口管理", onClick = actions::openVideoSourceManager)
                    SettingsActionButton(text = "直播源管理", onClick = actions::openLiveSourceManager)
                    SettingsActionButton(text = "返回", onClick = actions::goBack)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                SettingsSectionTitle(
                    title = "首页渲染数据（视频接口）",
                    subtitle = "从这里进入独立的视频接口管理页，支持地址导入与页内管理。",
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "当前首页接口：${state.selectedApiLine?.name ?: "未选择"}", style = MaterialTheme.typography.titleMedium)
                        Text(text = "视频接口总数：${state.apiLines.size}（自定义：${state.appSettings.customVideoApiLines.size}）", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SettingsActionButton(text = "进入视频接口管理", onClick = actions::openVideoSourceManager)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                SettingsSectionTitle(
                    title = "直播源",
                    subtitle = "从这里进入独立的直播源管理页，支持地址导入与页内编辑。",
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "自定义直播源：${state.appSettings.liveSourceUrls.size} 条", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (state.appSettings.liveSourceUrls.isEmpty()) "未配置自定义直播源（直播将使用导入的源）" else "已配置自定义直播源",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsActionButton(text = "进入直播源管理", onClick = actions::openLiveSourceManager)
                }
            }
            item(key = "source-hub-back", span = { GridItemSpan(maxLineSpan) }) {
                // 常驻兜底返回：即使软键盘盖住顶部标题栏，滚动到底部仍有一个可点的退出入口。
                SettingsActionButton(text = "返回", onClick = actions::goBack)
            }
        }
    }
}

@Composable
private fun VideoSourceManagementScreen(state: TvBoxUiState, actions: TvBoxViewModel) {
    BackHandler { actions.goBack() }
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importDialogVisible by remember { mutableStateOf(false) }
    var importDraft by remember { mutableStateOf("") }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    // #288：源列表本地搜索过滤（按名称或地址）。不进 ViewModel 状态，避免污染持久化配置。
    var sourceQuery by remember { mutableStateOf("") }
    // 当前打开操作弹窗（测速/屏蔽/删除）的源 id；null 表示弹窗关闭。
    var actionLineId by remember { mutableStateOf<String?>(null) }
    // T2-18：体检卡当前展示的源行；null 表示未打开。
    var healthCardLineId by remember { mutableStateOf<String?>(null) }
    // 删除「未归属订阅」源的确认弹窗：历史导入的源会落在内置与自定义组，需二次确认。
    var confirmDeleteUnowned by remember { mutableStateOf(false) }
    val ownedSourceIds = remember(state.appSettings.subscriptionSources) {
        state.appSettings.subscriptionSources.flatMap { it.videoLineIds }.toSet()
    }
    val unownedSourceCount = remember(state.allSourceLines, ownedSourceIds) {
        state.allSourceLines.count { it.id !in ownedSourceIds }
    }
    val normalizedSourceQuery = sourceQuery.trim()
    val visibleSourceLines = remember(state.allSourceLines, normalizedSourceQuery) {
        if (normalizedSourceQuery.isBlank()) {
            state.allSourceLines
        } else {
            val needle = normalizedSourceQuery
            state.allSourceLines.filter { line ->
                line.name.contains(needle, ignoreCase = true) ||
                    line.baseUrls.any { it.contains(needle, ignoreCase = true) } ||
                    line.id.contains(needle, ignoreCase = true)
            }
        }
    }

    fun exportToDownloads(fileName: String, content: () -> String) {
        scope.launch {
            try {
                // 全量源序列化与写文件都移出主线程，源数量多时不会卡住点击反馈。
                val location = withContext(Dispatchers.IO) {
                    TextFileExporter(context).save(fileName, content())
                }
                exportMessage = "已导出到 $location"
            } catch (error: Exception) {
                exportMessage = "导出失败：${error.message ?: error.toString()}"
            }
        }
    }

    fun openImport() {
        importDraft = ""
        actions.dismissSourceImportMessage()
        importDialogVisible = true
    }

    PageSurface { padding ->
        Box(
            // 手机版为 edge-to-edge 全屏页：显式吸收系统栏（状态栏 + 导航栏），保证
            // 页面顶部与 FAB 都落在可交互区域。与历史页修复保持一致。
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(padding),
        ) {
            // 一体滚动：标题栏、说明文字、工具栏与源卡片在同一个 LazyVerticalGrid 中，
            // 随用户滑动一起滚出屏幕；列表不再被固定头部挤压。
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = TvLayout.SettingsGridMinWidth),
                contentPadding = PaddingValues(bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "video-mgr-header", span = { GridItemSpan(maxLineSpan) }) {
                    ManageScreenHeader(
                        title = "视频接口管理",
                        subtitle = if (isMobile) "首页渲染数据管理（支持地址导入、测速与源增删）" else "首页渲染数据管理（支持网页管理与地址导入以解析视频源数据）",
                        isMobile = isMobile,
                    ) {
                        // 手机版源管理全部在页内完成，不再暴露远程网页入口。
                        if (!isMobile) {
                            SettingsActionButton(text = "打开远程管理（网页）", onClick = actions::openRemoteManageDialog)
                        }
                        SettingsActionButton(text = "返回", onClick = actions::goBack)
                    }
                }
                if (state.source.importing) {
                    item(key = "video-mgr-status", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = state.source.managerMessage?.takeIf { it.isNotBlank() }
                                ?: "正在切换/同步订阅…",
                            color = TvColors.Warning,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(TvColors.Warning.copy(alpha = 0.12f))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
                item(key = "video-home-api", span = { GridItemSpan(maxLineSpan) }) {
                    HomeApiLineSetting(
                        apiLines = state.apiLines,
                        selectedApiLine = state.selectedApiLine,
                        customLineCount = state.appSettings.customVideoApiLines.size,
                        subscriptionSources = state.appSettings.subscriptionSources,
                        onSelect = actions::updateHomeApiLine,
                        onSwitchSubscription = actions::switchSubscriptionSource,
                        onOpenConfig = if (isMobile) null else actions::openRemoteManageDialog,
                    )
                }
                item(key = "video-manage-title", span = { GridItemSpan(maxLineSpan) }) {
                    SettingsSectionTitle(
                        title = "源管理",
                        // 健康管理开启时把最近一轮后台体检结果带给用户，静默不等于不可见。
                        subtitle = buildString {
                            append("测速排序、删除/恢复、导入/导出，支持地址导入以解析视频源数据。")
                            state.source.lastHealthCheckSummary?.let {
                                append("　")
                                append(it)
                            }
                        },
                    )
                }
                item(key = "video-manage-toolbar", span = { GridItemSpan(maxLineSpan) }) {
                    SourceManagerToolbar(
                        state = state,
                        actions = actions,
                        sourceQuery = sourceQuery,
                        onQueryChange = { sourceQuery = it },
                        onOpenImport = ::openImport,
                        exportMessage = exportMessage,
                        onExportTvbox = { exportToDownloads("tvbox_sources.json") { actions.sourceConfigTvboxJson() } },
                        onExportJson = { exportToDownloads("sources.json") { actions.sourceConfigSourcesJson() } },
                        showImportButton = !isMobile,
                        unownedSourceCount = unownedSourceCount,
                        onDeleteUnowned = { confirmDeleteUnowned = true },
                    )
                }
                // 订阅源管理：已导入订阅的登记列表，支持重新同步与按记录删除。
                item(key = "video-subscription-title", span = { GridItemSpan(maxLineSpan) }) {
                    SettingsSectionTitle(
                        title = "订阅源",
                        subtitle = "已导入的订阅记录（含明文 JSON / Base64 壳 / 2423 AES-CBC）；同步会重新拉取该订阅，首页/搜索按当前订阅或多订阅合并加载，IPTV 聚合全部启用订阅的直播源",
                    )
                }
                val subscriptions = state.appSettings.subscriptionSources
                if (subscriptions.isEmpty()) {
                    item(key = "video-subscription-empty", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = "暂无订阅记录：导入订阅地址或配置后自动登记。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(
                        count = subscriptions.size,
                        key = { index -> "video-subscription-${subscriptions[index].id}" },
                        span = { GridItemSpan(maxLineSpan) },
                    ) { index ->
                        val entry = subscriptions[index]
                        SourceSubscriptionRow(
                            entry = entry,
                            active = entry.id == state.appSettings.activeSubscriptionId,
                            busy = state.sourceImporting,
                            onSwitch = { actions.switchSubscriptionSource(entry.id) },
                            onSync = { actions.syncSubscriptionSource(entry.id) },
                            onRename = { actions.renameSubscriptionSource(entry.id, it) },
                            onDelete = { actions.deleteSubscriptionSource(entry.id) },
                            onToggleEnabled = { actions.toggleSubscriptionEnabled(entry.id, !entry.enabled) },
                        )
                    }
                }
                when {
                    state.allSourceLines.isEmpty() -> {
                        item(key = "video-manage-empty", span = { GridItemSpan(maxLineSpan) }) {
                            // 统一三态组件：空态带引导文案，TV 遥控器可直接聚焦后续导入按钮。
                            GuidedEmptyState(
                                title = "暂无可管理的视频源",
                                hint = "导入订阅地址或 JSON 文件后，即可管理源顺序与屏蔽状态",
                            )
                        }
                    }
                    visibleSourceLines.isEmpty() -> {
                        item(key = "video-manage-no-match", span = { GridItemSpan(maxLineSpan) }) {
                            GuidedEmptyState(
                                title = "没有匹配的源",
                                hint = "试试其他关键词，或清空搜索框查看全部源",
                            )
                        }
                    }
                    else -> {
                        // T2-11：从解析后的候选集里构建 line.id → fingerprint 的查找表，避免在 items 内重复计算。
                        val fingerprintMap = state.resolvedSites
                            .flatMap { listOf(it.winner) + it.shadowed }
                            .associate { candidate -> candidate.siteKey to candidate.fingerprint }
                        // 每个源一张卡片：列表长时只有可见项参与组合，比整列 forEach 更省。
                        items(
                            items = visibleSourceLines,
                            key = { "source-${it.id}" },
                        ) { line ->
                            val fp = fingerprintMap[line.id] ?: ""
                            SourceManageCard(
                                line = line,
                                isSelected = line.id == state.selectedApiLine?.id,
                                isBlocked = line.id in state.appSettings.blockedSourceIds,
                                latencies = state.sourceLatencies,
                                fingerprint = fp,
                                onCopyFingerprint = {
                                    val clip = android.content.ClipData.newPlainText("site_fingerprint", fp)
                                    (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
                                },
                                onClick = { actionLineId = line.id },
                                onOpenHealthCard = { healthCardLineId = line.id },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                item(key = "video-blocked-title", span = { GridItemSpan(maxLineSpan) }) {
                    SettingsSectionTitle(
                        title = "屏蔽视频分类",
                        subtitle = "屏蔽后该分类不再出现在电视首页的分类与影片列表；可随时恢复。",
                    )
                }
                item(key = "video-blocked-setting", span = { GridItemSpan(maxLineSpan) }) {
                    BlockedVideoCategorySetting(state = state, actions = actions)
                }
                item(key = "video-mgr-back", span = { GridItemSpan(maxLineSpan) }) {
                    // 常驻兜底返回：即使软键盘盖住顶部标题栏，滚动到底部仍可退出。
                    SettingsActionButton(text = "返回", onClick = actions::goBack)
                }
            }
            // 规范 3：添加接口的入口移出页面顶部，固定在右下角、滚动时永远可见。
            // 电视端遥控器对 FAB 语义不佳，保留工具栏「导入配置」按钮。
            if (isMobile) {
                ExtendedFloatingActionButton(
                    onClick = ::openImport,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(20.dp),
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "添加接口")
                }
            }
        }
    }

    if (confirmDeleteUnowned) {
        AlertDialog(
            onDismissRequest = { confirmDeleteUnowned = false },
            title = { Text("删除未归属订阅的源？") },
            text = {
                Text(
                    "将删除 $unownedSourceCount 个没有订阅记录归属的视频源（历史版本导入或手工添加）。" +
                        "删除后首页源下拉里只剩订阅分组；此操作不可撤销。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteUnowned = false
                        actions.deleteUnownedSources()
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteUnowned = false }) { Text("取消") }
            },
        )
    }

    if (actionLineId != null) {
        val actionLine = state.allSourceLines.firstOrNull { it.id == actionLineId }
        if (actionLine != null) {
            SourceActionDialog(
                line = actionLine,
                isBlocked = actionLine.id in state.appSettings.blockedSourceIds,
                isTesting = state.sourceTesting,
                latencyLabel = sourceLatencyLabel(actionLine.id, state.sourceLatencies),
                onTest = { actions.testSourceSpeed(actionLine.id) },
                onToggleBlock = {
                    if (actionLine.id in state.appSettings.blockedSourceIds) {
                        actions.unblockSource(actionLine.id)
                    } else {
                        actions.blockSource(actionLine.id)
                    }
                },
                onDelete = {
                    actions.deleteApiLine(actionLine.id)
                    actionLineId = null
                },
                onDismiss = { actionLineId = null },
            )
        } else {
            // 源已被删除但弹窗还开着：直接关闭，避免引用悬空。
            actionLineId = null
        }
    }

    // T2-18：源健康「体检卡」——源行长按（触摸）/ 焦点停留满 1s（遥控器）打开。
    // 「立即体检」触发一轮静默后台体检；「导出报告」生成脱敏的 DiagnosticEnvelope JSON。
    healthCardLineId?.let { id ->
        val healthLine = state.allSourceLines.firstOrNull { it.id == id }
        if (healthLine != null) {
            val fingerprintMap = remember(state.allSourceLines) {
                state.resolvedSites
                    .flatMap { site -> listOf(site.winner) + site.shadowed }
                    .associate { candidate -> candidate.siteKey to candidate.fingerprint }
            }
            val healthModel = remember(healthLine, fingerprintMap, state.playbackHealth, state.sourceLatencies, state.appSettings) {
                buildSourceHealthCardModel(
                    line = healthLine,
                    fingerprint = fingerprintMap[healthLine.id].orEmpty(),
                    health = state.playbackHealth,
                    latencies = state.sourceLatencies,
                    settings = state.appSettings,
                )
            }
            val reportText = remember(healthModel) {
                buildSourceHealthReport(
                    model = healthModel,
                    appVersion = com.tvbox.app.BuildConfig.VERSION_NAME,
                    versionCode = com.tvbox.app.BuildConfig.VERSION_CODE,
                    deviceModel = android.os.Build.MODEL,
                    androidVersion = "Android ${android.os.Build.VERSION.RELEASE}",
                    sdkInt = android.os.Build.VERSION.SDK_INT,
                )
            }
            SourceHealthCardOverlay(
                model = healthModel,
                healthCheckRunning = state.source.healthCheckRunning,
                onRunHealthCheck = { actions.runSourceHealthCheckNow() },
                onExportReport = {
                    val safeName = healthLine.name.replace(Regex("[^0-9A-Za-z\\u4e00-\\u9fff_-]"), "_")
                    exportToDownloads("source_health_$safeName.json") { reportText }
                },
                onDismiss = { healthCardLineId = null },
            )
        } else {
            // 源已被删除但卡片还开着：直接关闭，避免引用悬空。
            healthCardLineId = null
        }
    }

    if (importDialogVisible) {
        val importMessage = state.sourceImportMessage
        AlertDialog(
            onDismissRequest = {
                importDialogVisible = false
                actions.dismissSourceImportMessage()
                actions.dismissSourceImportPreview()
            },
            title = { Text("导入源配置") },
            text = {
                Column {
                    Text(
                        text = "粘贴 TVBox JSON（含 sites、csp_/JS 脚本站点或加密壳 ** / 2423 AES）、storeHouse 或 sources.json 数组，也可直接输入订阅地址。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = importDraft,
                        onValueChange = { importDraft = it },
                        modifier = Modifier.fillMaxWidth().height(190.dp),
                        placeholder = { Text("https://example.com/tvbox.json 或 {\"sites\":[...]}") },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { importDraft = "" }) { Text("清空草稿") }
                        TextButton(
                            onClick = { actions.previewSourceConfig(importDraft) },
                            enabled = importDraft.isNotBlank() && !state.sourceImporting,
                        ) { Text("预览差异") }
                    }
                    state.sourceImportPreview?.let { preview ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = preview,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (state.sourceImporting) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "正在导入（下载/解密/解析中，大订阅可能需要十几秒）…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (importMessage != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = importMessage,
                            color = if (
                                importMessage.contains("失败") ||
                                importMessage.contains("错误") ||
                                importMessage.contains("不合法") ||
                                importMessage.contains("缺少")
                            ) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                SettingsActionButton(
                    text = "导入",
                    enabled = importDraft.isNotBlank() && !state.sourceImporting,
                    onClick = {
                        // 不再点击即关窗：导入中在窗内显示进度，完成后显示成败消息，
                        // 由用户确认后关闭（此前的「点了没反应、不知道成没成功」反馈缺口）。
                        actions.importSourceConfig(importDraft)
                        actions.dismissSourceImportPreview()
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = {
                    importDialogVisible = false
                    actions.dismissSourceImportMessage()
                    actions.dismissSourceImportPreview()
                }) { Text("取消") }
            },
        )
    }
}

@Composable
/**
 * 订阅源管理行：展示订阅名称/地址/最近导入的源数量，提供切换、同步与删除操作。
 * 切换 = 设为当前订阅 + 把首页源切到该订阅下的第一个源 + 重新拉取订阅内容；
 * 粘贴导入的记录没有地址，同步按钮隐藏（切换仍可用，只是不重新拉取）。
 */
private fun SourceSubscriptionRow(
    entry: com.tvbox.app.domain.SubscriptionSource,
    active: Boolean,
    busy: Boolean,
    onSwitch: () -> Unit,
    onSync: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: () -> Unit,
) {
    var renameOpen by androidx.compose.runtime.remember { mutableStateOf(false) }
    var renameDraft by androidx.compose.runtime.remember(entry.id) { mutableStateOf(entry.name) }
    var shareOpen by androidx.compose.runtime.remember(entry.id) { mutableStateOf(false) }
    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (active) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "使用中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            val address = entry.url.ifBlank { "粘贴配置导入（无地址）" }
            Text(
                text = address,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                text = "视频源 ${entry.videoCount} 个 · 直播源 ${entry.liveCount} 个" +
                    if (entry.importedAtMs > 0) " · " + java.text.DateFormat.getDateTimeInstance(
                        java.text.DateFormat.SHORT,
                        java.text.DateFormat.SHORT,
                    ).format(java.util.Date(entry.importedAtMs)) else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsActionButton(
                    text = if (active) "重新切换" else "切换",
                    enabled = !busy,
                    onClick = onSwitch,
                )
                if (entry.url.isNotBlank()) {
                    SettingsActionButton(text = "同步", enabled = !busy, onClick = onSync)
                    SettingsActionButton(
                        text = "分享二维码",
                        enabled = !busy,
                        onClick = { shareOpen = true },
                    )
                }
                SettingsActionButton(
                    text = "重命名",
                    enabled = !busy,
                    onClick = {
                        renameDraft = entry.name
                        renameOpen = true
                    },
                )
                SettingsActionButton(
                    text = if (entry.enabled) "禁用" else "启用",
                    enabled = !busy,
                    onClick = onToggleEnabled,
                )
                SettingsActionButton(text = "删除", enabled = !busy, onClick = onDelete)
                if (busy) {
                    Text(
                        text = "导入进行中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (renameOpen) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("重命名订阅源") },
            text = {
                Column {
                    Text(
                        text = "给这个订阅源设置一个便于识别和切换的名字。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it },
                        singleLine = true,
                        placeholder = { Text(entry.name) },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = renameDraft.trim()
                        renameOpen = false
                        if (name.isNotEmpty() && name != entry.name) onRename(name)
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) { Text("取消") }
            },
        )
    }
    if (shareOpen) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { shareOpen = false },
            title = { Text("分享订阅源二维码") },
            text = {
                Column(
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val qr = createQrBitmap(entry.url, 360)
                    if (qr != null) {
                        Image(
                            bitmap = qr.asImageBitmap(),
                            contentDescription = entry.name,
                            modifier = Modifier.size(280.dp),
                        )
                    } else {
                        Text(
                            text = "二维码生成失败（地址过长或无效）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = entry.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { shareOpen = false }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun LiveSourceManagementScreen(state: TvBoxUiState, actions: TvBoxViewModel) {
    // IPTV 直播源管理页：保存后若键盘/遮罩未退，系统返回键仍必须能回到设置页。
    BackHandler { actions.goBack() }
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    // 「添加直播源」弹窗：单条地址快捷添加，避免用户为加一条源而滚动到编辑区找保存按钮。
    var addSourceDialogVisible by remember { mutableStateOf(false) }
    var newSourceUrl by remember { mutableStateOf("") }
    var newSourceName by remember { mutableStateOf("") }
    var newSourceSetDefault by remember { mutableStateOf(false) }

    PageSurface { padding ->
        Box(
            // 手机版为 edge-to-edge 全屏页：显式吸收系统栏（状态栏 + 导航栏）。
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(padding),
        ) {
            // 一体滚动：标题栏、说明文字与各设置卡片放在同一个 LazyVerticalGrid 里一起滚动。
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = TvLayout.SettingsGridMinWidth),
                contentPadding = PaddingValues(bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "live-mgr-header", span = { GridItemSpan(maxLineSpan) }) {
                    ManageScreenHeader(
                        title = "直播源管理",
                        subtitle = if (isMobile) "直播源与平台直播站点管理（支持地址导入与页内编辑）" else "直播源与自定义直播源管理（支持网页管理与地址导入以解析直播源数据）",
                        isMobile = isMobile,
                    ) {
                        SettingsActionButton(text = "返回", onClick = actions::goBack)
                    }
                }
                item(key = "live-source-title", span = { GridItemSpan(maxLineSpan) }) {
                    SettingsSectionTitle(
                        title = "直播源",
                        subtitle = "请添加电视直播源地址（M3U/TXT），支持地址导入以解析直播源数据；可设置默认频道分组名，为空则保持源内分组。",
                    )
                }
                item(key = "live-source-setting", span = { GridItemSpan(maxLineSpan) }) {
                    LiveSourceSetting(state = state, actions = actions)
                }
                item(key = "live-platform-title", span = { GridItemSpan(maxLineSpan) }) {
                    SettingsSectionTitle(
                        title = "平台直播站点",
                        subtitle = "斗鱼、虎牙等平台直播站点；删除后可在本页恢复。",
                    )
                }
                item(key = "live-platform-setting", span = { GridItemSpan(maxLineSpan) }) {
                    PlatformLiveSiteSetting(state = state, actions = actions)
                }
                item(key = "live-mgr-back", span = { GridItemSpan(maxLineSpan) }) {
                    // 常驻兜底返回：即使软键盘/遮罩盖住顶部标题栏，滚动到底部仍可退出。
                    SettingsActionButton(text = "返回", onClick = actions::goBack)
                }
            }
            // 规范 3：添加直播源的入口固定在右下角、滚动时永远可见；电视端仍用页内编辑区。
            if (isMobile) {
                ExtendedFloatingActionButton(
                    onClick = {
                        newSourceUrl = ""
                        newSourceName = ""
                        newSourceSetDefault = state.appSettings.liveSourceDefaultIndex < 0
                        addSourceDialogVisible = true
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(20.dp),
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "添加直播源")
                }
            }
        }
    }

    if (addSourceDialogVisible) {
        AlertDialog(
            onDismissRequest = { addSourceDialogVisible = false },
            title = { Text("添加直播源") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "输入 M3U/TXT 直播源地址，将追加到现有直播源列表末尾；名称可选。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = newSourceUrl,
                        onValueChange = { newSourceUrl = it },
                        singleLine = true,
                        placeholder = { Text("https://example.com/live.m3u") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newSourceName,
                        onValueChange = { newSourceName = it },
                        singleLine = true,
                        placeholder = { Text("显示名称（可选）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "同时设为默认",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "设为默认后优先使用此直播源",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = newSourceSetDefault,
                            onCheckedChange = { newSourceSetDefault = it },
                        )
                    }
                }
            },
            confirmButton = {
                SettingsActionButton(
                    text = "添加",
                    enabled = newSourceUrl.trim().isNotBlank(),
                    onClick = {
                        val url = newSourceUrl.trim()
                        if (url.isNotEmpty()) {
                            actions.addLiveSource(
                                url = url,
                                name = newSourceName.trim(),
                                setAsDefault = newSourceSetDefault,
                            )
                        }
                        addSourceDialogVisible = false
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { addSourceDialogVisible = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun BlockedVideoCategorySetting(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    var categoryDraft by remember { mutableStateOf("") }
    val blockedCategories = state.appSettings.blockedVideoCategories
    val availableCategories = remember(state.categories, blockedCategories) {
        state.categories.map { it.name }.distinct()
            .filter { it.isNotBlank() && it !in blockedCategories }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (blockedCategories.isEmpty()) {
            Text(
                text = "尚未屏蔽任何视频分类，下方可直接添加分类名。",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            blockedCategories.forEach { category ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    SettingsActionButton(
                        text = "恢复显示",
                        onClick = { actions.removeBlockedVideoCategory(category) },
                    )
                }
            }
            SettingsActionButton(
                text = "全部恢复",
                onClick = actions::clearBlockedVideoCategories,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = categoryDraft,
                onValueChange = { categoryDraft = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("输入要屏蔽的视频分类名，如 伦理片、福利") },
            )
            SettingsActionButton(
                text = "添加屏蔽",
                enabled = categoryDraft.isNotBlank(),
                onClick = {
                    actions.addBlockedVideoCategory(categoryDraft)
                    categoryDraft = ""
                },
            )
        }
        if (availableCategories.isNotEmpty()) {
            Text(
                text = "快捷屏蔽当前视频源分类：",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // 稳定 key：分类名唯一，避免父 State 变化时整行重做组合。
                items(availableCategories, key = { it }) { category ->
                    SettingsActionButton(
                        text = category,
                        onClick = { actions.addBlockedVideoCategory(category) },
                    )
                }
            }
        }
    }
}

/**
 * 手机模式下按底部导航标签分发内容。Detail / Player / Settings 等子页面
 * 仍由 TvBoxScreen 直接渲染，不经过底部导航包装，以保持系统返回栈完整。
 */
@Composable
private fun MobileNavScreenContent(
    holder: SaveableStateHolder,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    navScreen: MobileNavScreen,
) {
    when (state.screen) {
        // 详情页、播放页、设置页与源管理页不是底部导航标签页，必须交给 TvBoxScreen 按 screen 渲染，
        // 否则会被映射成 Home 标签页的内容（点海报后看起来像没反应）。
        // 另外 TvBoxScreen 内部已经用同一个 key 注册 SaveableStateProvider，这里不能再包一层，否则 key 重复会崩溃。
        TvScreen.Detail, TvScreen.Player, TvScreen.Settings, TvScreen.Downloads,
        TvScreen.SourceManager, TvScreen.LiveSourceManager, TvScreen.VideoSourceManager,
        TvScreen.PlatformLive, TvScreen.Favorites -> TvBoxScreen(
            holder = holder,
            state = state,
            actions = actions,
        )
        else -> holder.SaveableStateProvider(screenSaveableKey(state)) {
            when (navScreen) {
                MobileNavScreen.Home -> HomeScreen(state = state, actions = actions)
                // 手机端历史用专属列表页（时间分组 + 单条删除 + 无顶部提示），电视端仍走 HistoryScreen。
                MobileNavScreen.History -> MobileHistoryScreen(state = state, actions = actions)
                MobileNavScreen.Search -> SearchScreen(state = state, actions = actions)
                // 手机模式「电视直播」：两层页面（列表页 + 播放页），电视端仍走 LiveScreen。
                MobileNavScreen.Live -> MobileLiveScreen(
                    state = state,
                    actions = actions,
                    onOpenPlatformLive = actions::openPlatformLive,
                )
                // 平台直播已在上面 TvBoxScreen 分支整页渲染；currentTab 由 state.screen 1:1
                // 派生，进入这里时 state.screen 不可能是 PlatformLive，故此分支不可达。
                // 保留空实现仅为满足 when 穷尽，避免重复渲染一份 PlatformLiveScreen。
                MobileNavScreen.PlatformLive -> Unit
            }
        }
    }
}

@Composable
private fun MobileOnboardingBanner(state: TvBoxUiState, actions: TvBoxViewModel) {
    if (state.effectiveDeviceMode != DeviceMode.Mobile || state.appSettings.mobileOnboarded) return
    val mobileType = LocalMobileTypography.current
    var dismissed by remember { mutableStateOf(false) }
    if (dismissed) return
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        color = TvColors.SurfaceRaised,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 表情符号对读屏器没有语义含义，补一条稳定的「手机模式」描述。
            Text(
                "📱",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { contentDescription = "手机模式" },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("手机模式已启用", style = mobileType.bodyStrong, color = TvColors.TextPrimary)
                Text("可在设置中调整主题、字体大小或切换回电视模式",
                    style = mobileType.secondary,
                    color = TvColors.TextSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // 原按钮由 12sp 文字 + 4dp 内边距撑高（约 25dp），触摸热区不足；
                // 统一抬到 48dp，并改用 typography token 跟随全局字号设置。
                TextButton(
                    onClick = { actions.openSettings(); actions.updateMobileOnboarded() },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) { Text("设置", style = mobileType.chip) }
                TextButton(
                    onClick = {
                        dismissed = true
                        // 「关闭」也算完成引导，否则每次冷启动都会再弹一次。
                        actions.updateMobileOnboarded()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) { Text("关闭", style = mobileType.chip) }
            }
        }
    }
}


