package com.tvbox.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tvbox.app.BuildConfig
import com.tvbox.app.data.reset.AndroidFactoryResetDeps
import com.tvbox.app.domain.DangerousAction
import com.tvbox.app.domain.DecoderStrategy
import com.tvbox.app.domain.FactoryReset
import com.tvbox.app.domain.ResetTier
import com.tvbox.app.domain.SubscriptionHealth
import com.tvbox.app.domain.SubscriptionSource
import com.tvbox.app.domain.FastSeekSetting
import com.tvbox.app.domain.dangerousActionConfirmation
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.GridColumns
import com.tvbox.app.domain.HistoryPolicy
import com.tvbox.app.domain.DirectTuneTimeout
import com.tvbox.app.domain.ThemeAccent
import com.tvbox.app.domain.audioOutputModeLabel
import com.tvbox.app.domain.PLAYER_SPEED_STEPS
import com.tvbox.app.domain.PlayerControlLayout
import com.tvbox.app.domain.PlayerEnterOrientation
import com.tvbox.app.domain.VodDanmakuSource
import com.tvbox.app.domain.PlayerSurface
import com.tvbox.app.domain.ParentalLock
import com.tvbox.app.domain.effectiveKidsLockPinHash
import com.tvbox.app.domain.migrateLegacyParentalLockPin
import com.tvbox.app.domain.QuantitySetting
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.domain.PerSourceTimeout
import com.tvbox.app.domain.TvFontScale
import com.tvbox.app.domain.RemoteKeyAction
import com.tvbox.app.domain.RemoteKeyBindings
import com.tvbox.app.domain.keepOnly
import com.tvbox.app.domain.learnKey
import com.tvbox.app.ui.settings.remote.RemoteProfileDialog
import com.tvbox.app.ui.settings.remote.remoteBindingRows
import com.tvbox.app.domain.UpdateChannel
import com.tvbox.app.domain.VideoScaleMode
import com.tvbox.app.domain.LiveInfoBannerDuration
import com.tvbox.app.domain.LiveRemoteDirectionMapping
import com.tvbox.app.domain.CustomParseLine
import com.tvbox.app.ui.EpgReminderSettingsSection
import com.tvbox.app.ui.PinPadDialog
import com.tvbox.app.ui.PinPadMode
import com.tvbox.app.ui.SleepTimer
import com.tvbox.app.ui.TvBoxUiState
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.LocalTouchMode
import com.tvbox.app.ui.components.DangerConfirmDialog
import com.tvbox.app.ui.components.GridColumnsStepper
import com.tvbox.app.ui.components.currentWindowWidthDp
import com.tvbox.app.ui.components.SettingsGroupDivider
import com.tvbox.app.ui.components.TextValueEditor
import com.tvbox.app.ui.components.TvChoiceChips
import com.tvbox.app.ui.components.QuantityChoiceChips
import com.tvbox.app.ui.components.tvFocusScale
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.ui.theme.TvLayout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/**
 * TV 端设置页。
 *
 * 与手机端 [SettingsMobileScreen] 采用**同一套信息架构**：入口页 = 状态 Hero 卡 + 分类卡片网格，
 * 点击进入分类详情（分组行 + 图标 + 右侧控件）。差异只在交互层：
 * 遥控器靠 [tvFocusScale] 焦点放大与描边，手机端靠触摸点击态。
 *
 * 分类与手机端完全一致（通用 / 播放 / 数据源 / 数据管理 / 关于）；
 * 远程管理在 TV 端仍可从「视频接口管理」页打开，不单独占一个分类。
 */
@Composable
fun SettingsTvSplitScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    modifier: Modifier = Modifier,
) {
    var selectedCategory by remember { mutableStateOf<SettingsCategory>(SettingsCategory.Overview) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmClearPlaybackStats by remember { mutableStateOf(false) }
    var showBilibiliLogin by remember { mutableStateOf(false) }
    // 订阅仓库独立页：从「数据源与网络 → 订阅仓库」或概览「管理订阅」进入。
    var showSubscriptionRepo by remember { mutableStateOf(false) }

    if (showBilibiliLogin) {
        BilibiliLoginScreen(
            onBack = { showBilibiliLogin = false },
            onAuthChanged = { actions.onBilibiliAuthChanged() },
        )
        return
    }

    if (showSubscriptionRepo) {
        SubscriptionRepositoryPageTv(
            state = state,
            actions = actions,
            onBack = { showSubscriptionRepo = false },
        )
        return
    }

    // fongmi 式单级布局：左侧纵向分类栏 + 右侧内容列。无二级详情页，
    // 遥控器返回键直接交回根 BackHandler 返回首页。
    if (confirmClearHistory) {
        DangerConfirmDialog(
            title = "清空历史记录",
            text = dangerousActionConfirmation(DangerousAction.ClearHistory),
            onConfirm = { confirmClearHistory = false; actions.clearHistory() },
            onDismiss = { confirmClearHistory = false },
        )
    }
    if (confirmClearPlaybackStats) {
        DangerConfirmDialog(
            title = "清空线路统计",
            text = dangerousActionConfirmation(DangerousAction.ClearPlaybackStats),
            onConfirm = { confirmClearPlaybackStats = false; actions.clearPlaybackStats() },
            onDismiss = { confirmClearPlaybackStats = false },
        )
    }

    Box(modifier = modifier.fillMaxSize().background(TvColors.Background)) {
        Row(modifier = Modifier.fillMaxSize()) {
            TvSettingsRail(
                selectedCategory = selectedCategory,
                onSelect = { selectedCategory = it },
            )
            TvSettingsDetailBody(
                category = selectedCategory,
                state = state,
                actions = actions,
                onClearHistory = { confirmClearHistory = true },
                onClearPlaybackStats = { confirmClearPlaybackStats = true },
                onOpenBilibiliLogin = { showBilibiliLogin = true },
                onOpenSubscriptionRepo = { showSubscriptionRepo = true },
            )
        }
    }
}

// ─────────────────────────── 入口页 ───────────────────────────

@Composable
private fun TvSettingsRail(
    selectedCategory: SettingsCategory,
    onSelect: (SettingsCategory) -> Unit,
) {
    // 左侧分类栏：固定宽侧栏（9 个分类含概览），图标 + 标题横排，遥控上下聚焦切换。
    Column(
        modifier = Modifier
            .width(168.dp)
            .fillMaxHeight()
            .background(TvColors.SurfaceRaised)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 28.dp, horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "设置",
            color = TvColors.TextPrimary,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 8.dp, bottom = 10.dp),
        )
        SettingsCategory.entries.forEach { category ->
            TvCategoryRailItem(
                category = category,
                selected = category == selectedCategory,
                onClick = { onSelect(category) },
            )
        }
    }
}

@Composable
private fun TvCategoryRailItem(
    category: SettingsCategory,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) category.gradientStart.copy(alpha = 0.20f)
                else Color.Transparent
            )
            .tvFocusScale(
                shape = shape,
                idleBorder = if (selected) category.gradientStart.copy(alpha = 0.55f)
                else TvColors.SurfaceRaised,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = category.title
                if (selected) stateDescription = "已选中"
            }
            .focusable()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SettingsCategoryIcon(
            category = category,
            size = 32.dp,
            iconSize = 17.dp,
            corner = 9.dp,
        )
        Text(
            text = category.title,
            color = if (selected) TvColors.TextPrimary else TvColors.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

// ─────────────────────────── 详情页 ───────────────────────────

@Composable
private fun TvSettingsDetailBody(
    category: SettingsCategory,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClearHistory: () -> Unit,
    onClearPlaybackStats: () -> Unit,
    onOpenBilibiliLogin: () -> Unit,
    onOpenSubscriptionRepo: () -> Unit,
) {
    val deviation = settingsCategoryDeviationCount(category, state.appSettings)
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 26.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "banner-${category.name}") {
                SettingsCategoryBanner(category = category, deviation = deviation)
            }
            item(key = "content-${category.name}") {
                when (category) {
                    SettingsCategory.Overview -> TvOverviewDetail(
                        state = state,
                        actions = actions,
                        onOpenBilibiliLogin = onOpenBilibiliLogin,
                        onOpenSubscriptionRepo = onOpenSubscriptionRepo,
                    )
                    SettingsCategory.General -> TvGeneralDetail(state, actions)
                    SettingsCategory.Playback -> TvPlaybackDetail(state, actions)
                    SettingsCategory.Controls -> TvControlsDetail(state, actions)
                    SettingsCategory.Search -> TvSearchDetail(state, actions)
                    SettingsCategory.Sources -> TvSourcesDetail(
                        state = state,
                        actions = actions,
                        onOpenBilibiliLogin = onOpenBilibiliLogin,
                        onOpenSubscriptionRepo = onOpenSubscriptionRepo,
                    )
                    SettingsCategory.Live -> TvLiveDetail(state, actions)
                    SettingsCategory.Data -> TvDataDetail(state, actions, onClearHistory, onClearPlaybackStats)
                    SettingsCategory.About -> TvAboutDetail(state, actions)
                }
            }
        }
    }
}

/** 电视端概览页：运行概览卡 + 高频快捷入口（遥控焦点按钮）。 */
private enum class TvQuickSwitchMenu { Subscription, LiveSource }

@Composable
private fun TvOverviewDetail(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onOpenBilibiliLogin: () -> Unit,
    onOpenSubscriptionRepo: () -> Unit,
) {
    val context = LocalContext.current
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()
    var showStorageCleanup by remember { mutableStateOf(false) }
    val biliLoggedIn = com.tvbox.app.domain.BilibiliAuth.isLoggedIn()
    val deviation = settingsDeviationCount(state.appSettings)
    SettingsHeroCard(state = state, onManageSubscription = onOpenSubscriptionRepo)
    Spacer(Modifier.height(6.dp))
    val quickSubs = state.appSettings.subscriptionSources
    val quickActiveSub = quickSubs.firstOrNull { it.id == state.appSettings.activeSubscriptionId }
        ?: quickSubs.firstOrNull()
    val quickLiveSources = remember(state.appSettings) {
        com.tvbox.app.domain.effectiveLiveSources(state.appSettings)
    }
    val quickLiveMeta = state.appSettings.liveSourceMeta
    val quickLiveIndex = state.live.selectedSourceIndex
    val quickSelectedLiveLabel = if (quickLiveIndex <= 0) {
        "合并全部"
    } else {
        quickLiveSources.getOrNull(quickLiveIndex - 1)?.let { spec ->
            com.tvbox.app.domain.liveSourceLabel(
                spec.url,
                quickLiveMeta[com.tvbox.app.domain.liveSourceUrlKey(spec.url)]?.name.orEmpty(),
                quickLiveIndex - 1,
            )
        } ?: "合并全部"
    }
    var quickMenu by remember { mutableStateOf<TvQuickSwitchMenu?>(null) }
    val quickSubFocus = rememberDialogReturnFocus(quickMenu == TvQuickSwitchMenu.Subscription)
    val quickLiveFocus = rememberDialogReturnFocus(quickMenu == TvQuickSwitchMenu.LiveSource)
    TvASection("快捷切换") {
        TvARow(
            title = "订阅源",
            subtitle = "当前：${quickActiveSub?.name?.ifBlank { "未命名订阅" } ?: "暂无订阅"}",
        ) {
            TvFocusButton(
                text = "切换 ▾",
                enabled = quickSubs.isNotEmpty() && !state.source.importing,
                onClick = { quickMenu = TvQuickSwitchMenu.Subscription },
                modifier = Modifier.focusRequester(quickSubFocus),
            )
        }
        SettingsGroupDivider()
        TvARow(
            title = "IPTV 直播源",
            subtitle = "当前：$quickSelectedLiveLabel（聚合全部启用订阅）",
        ) {
            TvFocusButton(
                text = "切换 ▾",
                onClick = { quickMenu = TvQuickSwitchMenu.LiveSource },
                modifier = Modifier.focusRequester(quickLiveFocus),
            )
        }
        SettingsGroupDivider()
        TvAButtonRow(
            title = "直播源管理",
            subtitle = "导入、编辑、测试全部启用订阅的 IPTV 直播源",
            text = "管理",
            onClick = actions::openLiveSourceManager,
        )
    }
    if (quickMenu != null) {
        val menu = quickMenu
        AlertDialog(
            onDismissRequest = { quickMenu = null },
            confirmButton = {
                TextButton(onClick = { quickMenu = null }) { Text("关闭") }
            },
            title = {
                Text(if (menu == TvQuickSwitchMenu.Subscription) "切换订阅源" else "切换 IPTV 直播源")
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (menu == TvQuickSwitchMenu.Subscription) {
                        if (quickSubs.isEmpty()) {
                            Text("暂无订阅，可在订阅仓库中导入", color = TvColors.TextSecondary)
                        } else {
                            quickSubs.forEach { sub ->
                                val selected = sub.id == state.appSettings.activeSubscriptionId
                                val label = sub.name.ifBlank { "未命名订阅" }
                                TvFocusButton(
                                    text = if (selected) "✓ $label" else label,
                                    selected = selected,
                                    onClick = {
                                        quickMenu = null
                                        if (!selected) actions.switchSubscriptionSource(sub.id)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    } else {
                        TvFocusButton(
                            text = if (quickLiveIndex <= 0) "✓ 合并全部" else "合并全部",
                            selected = quickLiveIndex <= 0,
                            onClick = {
                                quickMenu = null
                                if (quickLiveIndex != 0) actions.selectLiveSourceFromSettings(0)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (quickLiveSources.isEmpty()) {
                            Text("暂无直播源，可在直播源管理中手动添加", color = TvColors.TextSecondary)
                        } else {
                            quickLiveSources.forEachIndexed { index, spec ->
                                val labelIndex = index + 1
                                val selected = quickLiveIndex == labelIndex
                                val label = com.tvbox.app.domain.liveSourceLabel(
                                    spec.url,
                                    quickLiveMeta[com.tvbox.app.domain.liveSourceUrlKey(spec.url)]?.name.orEmpty(),
                                    index,
                                )
                                TvFocusButton(
                                    text = if (selected) "✓ $label" else label,
                                    selected = selected,
                                    onClick = {
                                        quickMenu = null
                                        if (!selected) actions.selectLiveSourceFromSettings(labelIndex)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            },
        )
    }
    Spacer(Modifier.height(6.dp))
    TvASection("快捷入口") {
        TvARow(
            title = "常用操作",
            subtitle = if (deviation > 0) "$deviation 项设置已自定义" else "全部为默认设置",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusButton(
                    text = if (biliLoggedIn) "B站已登录" else "B站登录",
                    selected = biliLoggedIn,
                    onClick = onOpenBilibiliLogin,
                )
                TvFocusButton(text = "离线缓存", onClick = { actions.openDownloads() })
                TvFocusButton(text = "清理存储", onClick = { showStorageCleanup = true })
                if (!state.updateChecking) {
                    TvFocusButton(
                        text = "检查更新",
                        onClick = { actions.checkForAppUpdate(showError = true) },
                    )
                } else {
                    Text(
                        text = "检查中…",
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        }
        SettingsGroupDivider()
        TvARow(
            title = "诊断与远程",
            subtitle = state.updateError ?: "当前版本 v${BuildConfig.VERSION_NAME}",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusButton(
                    text = "导出日志",
                    onClick = {
                        exportScope.launch {
                            exportCrashLogs(context)?.let {
                                android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                )
                TvFocusButton(
                    text = "远程管理",
                    onClick = actions::openRemoteManageDialog,
                )
            }
        }
    }
    if (showStorageCleanup) {
        StorageCleanupDialog(onDismiss = { showStorageCleanup = false })
    }
}

@Composable
private fun TvGeneralDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    val detectedMode = DeviceMode.detectFromSystem(LocalContext.current)
    val autoVideoColumns = GridColumns.autoVodColumns(
        touchMode = LocalTouchMode.current,
        screenWidthDp = currentWindowWidthDp(),
        tvPosterMinWidthDp = TvLayout.PosterGridMinWidth.value.toInt(),
    )
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()
    val exportContext = LocalContext.current
    TvASection("设备与外观") {
        TvAChoiceChipsRow(
            title = "设备模式",
            subtitle = state.appSettings.deviceMode.summaryLabel(detectedMode),
            options = DeviceMode.entries,
            selected = state.appSettings.deviceMode,
            label = { it.displayName },
            onSelect = actions::updateDeviceMode,
        )
        SettingsGroupDivider()
        // 电视端 DLNA/UPnP 接收端：开启后本机可被局域网手机当作投屏接收端发现并推送播放。
        TvASwitchRow(
            title = "DLNA 接收端",
            subtitle = if (state.appSettings.tvDlnaRendererEnabled) {
                "局域网手机可向本机投屏播放"
            } else {
                "关闭后手机无法发现本机投屏"
            },
            checked = state.appSettings.tvDlnaRendererEnabled,
            onCheckedChange = { enabled ->
                actions.updateAppSettings { s -> s.copy(tvDlnaRendererEnabled = enabled) }
            },
        )
        SettingsGroupDivider()
        // 主题强调色（任务7）：多主题可选，自适应 + TV 聚焦描边随主题变化。
        TvAChoiceChipsRow(
            title = "主题颜色",
            subtitle = "强调色与深色背景同系渐变",
            options = ThemeAccent.entries,
            selected = state.appSettings.themeAccent,
            label = { it.displayName },
            onSelect = actions::updateThemeAccent,
        )
        SettingsGroupDivider()
        // 字体缩放：由 MainActivity 的 TVBoxTheme 全局生效，手机/TV 共用同一档位。
        TvAChoiceChipsRow(
            title = "字体缩放",
            subtitle = "全局字号与行高按比例缩放",
            options = TvFontScale.entries,
            selected = state.appSettings.fontScale,
            label = { it.displayName },
            onSelect = actions::updateFontScale,
        )
        SettingsGroupDivider()
        TvAGridColumnsRow(
            title = "点播封面每行数量",
            subtitle = "默认自动（当前 ${autoVideoColumns} 列）；电视可调 1~${GridColumns.MAX} 列，手机按屏宽上限显示",
            value = state.appSettings.videoGridColumns,
            autoValue = autoVideoColumns,
            setting = QuantitySettings.VideoGridColumns,
            onChange = { v -> actions.updateAppSettings { it.copy(videoGridColumns = GridColumns.clampConfigured(v)) } },
        )
    }
    TvSettingsGroupGap()
    TvASection("更新") {
        TvAChoiceChipsRow(
            title = "更新渠道",
            subtitle = "后台下载 → 系统安装器校验安装",
            options = UpdateChannel.entries,
            selected = state.appSettings.updateChannel,
            label = { it.displayName },
            onSelect = actions::updateUpdateChannel,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "启动时检查更新",
            subtitle = if (state.appSettings.checkUpdatesOnStartup) "启动后在后台检查一次新版本" else "启动时不检查更新",
            checked = state.appSettings.checkUpdatesOnStartup,
            onCheckedChange = actions::updateStartupUpdateCheck,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "崩溃日志只存本地",
            subtitle = if (state.appSettings.crashLogLocalOnly) "崩溃日志仅保存在本地" else "崩溃日志允许上报",
            checked = state.appSettings.crashLogLocalOnly,
            onCheckedChange = actions::updateCrashLogLocalOnly,
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "导出崩溃日志",
            subtitle = "脱敏合并本地崩溃日志与面包屑，经系统分享导出",
            text = "导出",
            onClick = {
                exportScope.launch {
                    val result = exportCrashLogs(exportContext)
                    result?.let {
                        android.widget.Toast.makeText(exportContext, it, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            },
        )
    }
}

@Composable
private fun TvPlaybackDetail(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    TvASection("速度与解码") {
        // 默认倍速（持久化偏好，与播放器内倍速联动）
        TvAChoiceChipsRow(
            title = "默认倍速",
            subtitle = "播放默认速度，播放器内可临时切换",
            options = PLAYER_SPEED_STEPS,
            selected = state.appSettings.playerSpeed,
            label = { String.format(java.util.Locale.US, "%.2f×", it) },
            onSelect = actions::updatePlaybackSpeed,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "快进步长",
            subtitle = "快进/快退步长 ${state.appSettings.fastSeekStepSeconds}s",
            options = FastSeekSetting.choices,
            selected = state.appSettings.fastSeekStepSeconds,
            label = { "${it}s" },
            onSelect = actions::updateFastSeekStepSeconds,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "解码策略",
            subtitle = state.appSettings.decoderStrategy.description,
            options = DecoderStrategy.entries,
            selected = state.appSettings.decoderStrategy,
            label = { it.displayName },
            onSelect = actions::updateDecoderStrategy,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "缓冲目标",
            subtitle = "越大越稳，首帧越慢；按网络环境选择",
            options = listOf(8_000, 15_000, 25_000),
            selected = state.appSettings.bufferTargetMs.toInt(),
            label = { "${it / 1000}s" },
            onSelect = { v -> actions.updateAppSettings { it.copy(bufferTargetMs = v.toLong()) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "续播倒计时",
            subtitle = "片尾切集前的可见倒计时",
            options = listOf(3, 5, 8),
            selected = state.appSettings.autoNextCountdownSeconds,
            label = { "${it}s" },
            onSelect = { v -> actions.updateAppSettings { it.copy(autoNextCountdownSeconds = v) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "首包超时",
            subtitle = "超过该时间未收到首帧即触发换线/重试",
            options = listOf(4_000, 8_000, 15_000),
            selected = state.appSettings.firstPacketTimeoutMs.toInt(),
            label = { "${it / 1000}s" },
            onSelect = { v -> actions.updateAppSettings { it.copy(firstPacketTimeoutMs = v.toLong()) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "断线重连",
            subtitle = "0=关闭；-1=持续重试",
            options = listOf(0, 1, 3, -1),
            selected = state.appSettings.reconnectAttempts,
            label = { if (it < 0) "持续" else "$it 次" },
            onSelect = { v -> actions.updateAppSettings { it.copy(reconnectAttempts = v) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "跳过片头",
            subtitle = if (state.appSettings.introSkipSeconds <= 0) "不跳过" else "自动跳过每集开头 ${state.appSettings.introSkipSeconds} 秒",
            options = listOf(0, 30, 60, 90, 120, 180),
            selected = state.appSettings.introSkipSeconds,
            label = { if (it <= 0) "关闭" else "${it}s" },
            onSelect = actions::updateIntroSkipSeconds,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "跳过片尾",
            subtitle = if (state.appSettings.outroSkipSeconds <= 0) "不跳过" else "自动跳过每集结尾 ${state.appSettings.outroSkipSeconds} 秒",
            options = listOf(0, 30, 60, 90, 120, 180),
            selected = state.appSettings.outroSkipSeconds,
            label = { if (it <= 0) "关闭" else "${it}s" },
            onSelect = actions::updateOutroSkipSeconds,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "剧集倒序",
            subtitle = if (state.appSettings.episodeSortReverse) "剧集列表从最后一集排到第一集" else "按正序排列剧集",
            checked = state.appSettings.episodeSortReverse,
            onCheckedChange = { actions.toggleEpisodeSortReverse() },
        )
        SettingsGroupDivider()
        TvATextEditorRow(
            title = "硬解设备白名单",
            subtitle = "逗号分隔的 Build.MODEL 前缀；仅「优先硬解」策略下生效，留空表示不限制",
            value = state.appSettings.decoderDeviceWhitelist,
            onSave = actions::updateDecoderDeviceWhitelist,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "自动下一集",
            subtitle = if (state.appSettings.autoNextEpisodeEnabled) "片尾倒计时自动进入下一集" else "已关闭",
            checked = state.appSettings.autoNextEpisodeEnabled,
            onCheckedChange = actions::updateAutoNextEpisodeEnabled,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "播放器详细日志",
            subtitle = if (state.appSettings.playerLogEnabled) "记录解码/缓冲/换源等详细播放日志" else "已关闭，仅保留常规日志",
            checked = state.appSettings.playerLogEnabled,
            onCheckedChange = actions::updatePlayerLogEnabled,
        )
        SettingsGroupDivider()
        // 播放管家自动换线：播放失败/首帧超时/频繁卡顿时按证据自动切到下一条候选线路。
        TvASwitchRow(
            title = "播放管家自动换线",
            subtitle = "播放失败/首帧超时/频繁卡顿时自动切到下一条线路",
            checked = state.appSettings.playbackAgentAutoSwitchEnabled,
            onCheckedChange = actions::updatePlaybackAgentAutoSwitch,
        )
    }
    TvSettingsGroupGap()
    TvASection("画面 · 音频 · 系统") {
        TvAChoiceChipsRow(
            title = "进入播放器方向",
            subtitle = "手机模式生效：" + state.appSettings.playerEnterOrientation.description,
            options = PlayerEnterOrientation.entries,
            selected = state.appSettings.playerEnterOrientation,
            label = { it.displayName },
            onSelect = actions::updatePlayerEnterOrientation,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "点播弹幕源",
            subtitle = state.appSettings.vodDanmakuSource.description,
            options = VodDanmakuSource.entries,
            selected = state.appSettings.vodDanmakuSource,
            label = { it.displayName },
            onSelect = actions::updateVodDanmakuSource,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "画面比例",
            subtitle = "全局默认；播放时可按片源单独记忆",
            options = VideoScaleMode.entries,
            selected = state.appSettings.videoScaleMode,
            label = { it.displayName },
            onSelect = actions::updateVideoScaleMode,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "音频输出",
            subtitle = "直通需设备支持，不支持时自动回退立体声",
            options = listOf("auto", "stereo", "passthrough"),
            selected = state.appSettings.audioOutputMode,
            label = { when (it) { "stereo" -> "立体声"; "passthrough" -> "直通"; else -> "自动" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(audioOutputMode = v) } },
        )
        SettingsGroupDivider()
        // 画面亮度：0=跟随系统，1..100=按百分比叠加亮度层（与手机端同语义）。
        TvBrightnessRow(
            value = state.appSettings.playerBrightness,
            onValueChange = actions::updatePlayerBrightness,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "后台行为",
            subtitle = "退到后台时暂停 / 音频续播 / 画中画（需设备支持）",
            options = listOf("pause", "audio", "pip"),
            selected = state.appSettings.backgroundPlaybackMode,
            label = { when (it) { "audio" -> "音频续播"; "pip" -> "画中画"; else -> "暂停" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(backgroundPlaybackMode = v) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "定时关闭",
            subtitle = "到点自动暂停并退出到后台，已授权时熄屏；重启应用后恢复关闭",
            options = SleepTimer.Options,
            selected = SleepTimer.activeMinutes,
            label = { if (it == 0) "关闭" else "${it}分" },
            onSelect = SleepTimer::start,
        )
        SettingsGroupDivider()
        // 定时熄屏授权：设备管理员仅申请 force-lock，到时才能 lockNow 熄屏（两端共用 SleepLockRow.kt）。
        val (sleepLockSubtitle, sleepLockTrailing) = rememberSleepLockUi()
        TvARow(
            title = "定时熄屏授权",
            subtitle = sleepLockSubtitle,
            trailing = sleepLockTrailing,
        )
    }
}

/** 电视端「搜索」：搜索展示数量与热词管理，与手机端共享偏好。 */
@Composable
private fun TvSearchDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    TvASection("搜索展示") {
        TvAQuantityChipsRow(
            title = "搜索热词条数",
            subtitle = quantitySummary(state.appSettings.hotWordCount, QuantitySettings.HotWordCount, unit = " 个"),
            value = "${state.appSettings.hotWordCount} 个",
            setting = QuantitySettings.HotWordCount,
            selected = state.appSettings.hotWordCount,
            onSelect = actions::updateHotWordCount,
        )
        SettingsGroupDivider()
        TvAQuantityChipsRow(
            title = "拼音联想条数",
            subtitle = quantitySummary(state.appSettings.searchSuggestionCount, QuantitySettings.SearchSuggestionCount, unit = " 条"),
            value = "${state.appSettings.searchSuggestionCount} 条",
            setting = QuantitySettings.SearchSuggestionCount,
            selected = state.appSettings.searchSuggestionCount,
            onSelect = actions::updateSearchSuggestionCount,
        )
        SettingsGroupDivider()
        TvAQuantityChipsRow(
            title = "豆瓣热播每页条数",
            subtitle = quantitySummary(state.appSettings.doubanHotPageSize, QuantitySettings.DoubanHotPageSize, unit = " 条"),
            value = "${state.appSettings.doubanHotPageSize} 条",
            setting = QuantitySettings.DoubanHotPageSize,
            selected = state.appSettings.doubanHotPageSize,
            onSelect = actions::updateDoubanHotPageSize,
        )
        SettingsGroupDivider()
        TvAQuantityChipsRow(
            title = "豆瓣回退源数",
            subtitle = quantitySummary(state.appSettings.doubanHotFallbackLines, QuantitySettings.DoubanHotFallbackLines, unit = " 条"),
            value = "${state.appSettings.doubanHotFallbackLines} 条",
            setting = QuantitySettings.DoubanHotFallbackLines,
            selected = state.appSettings.doubanHotFallbackLines,
            onSelect = actions::updateDoubanHotFallbackLines,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "搜索历史保留",
            subtitle = "到期自动清理搜索词记录",
            options = listOf(0, 1, 7, 30, 90, 365),
            selected = state.appSettings.searchHistoryTtlDays,
            label = { searchHistoryTtlSummary(it) },
            onSelect = actions::updateSearchHistoryTtlDays,
        )
        SettingsGroupDivider()
        TvARow(
            title = "搜索页与热词",
            subtitle = "刷新热词或前往搜索页验证展示效果",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusButton(text = "刷新热词", onClick = actions::refreshSearchHotWords)
                TvFocusButton(text = "打开搜索", onClick = actions::openSearch)
            }
        }
    }
}

/** TV 弹窗统一回焦：弹窗关闭后把焦点还给触发按钮，逐帧重试规避弹窗节点尚未移除的窗口。 */
@Composable
private fun rememberDialogReturnFocus(show: Boolean): FocusRequester {
    val requester = remember { FocusRequester() }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(show) {
        if (show) {
            wasOpen = true
            return@LaunchedEffect
        }
        if (!wasOpen) return@LaunchedEffect
        wasOpen = false
        for (attempt in 0..4) {
            withFrameNanos { }
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    return requester
}

@Composable
private fun TvControlsDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    var showShortcutHelp by remember { mutableStateOf(false) }
    var showKeyBindingEditor by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    val shortcutHelpFocus = rememberDialogReturnFocus(showShortcutHelp)
    val keyBindingFocus = rememberDialogReturnFocus(showKeyBindingEditor)
    val profileFocus = rememberDialogReturnFocus(showProfileDialog)
    // 小节 1：遥控器（TV 端无触屏，手势类设置隐藏，只留遥控器配置）。
    TvASection("遥控器") {
        TvAButtonRow(
            title = "遥控器预设与迁移",
            subtitle = "标准 / 老盒子 / 无障碍 · 导出导入 remote_profile.json",
            text = "管理",
            modifier = Modifier.focusRequester(profileFocus),
            onClick = { showProfileDialog = true },
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "自定义键位绑定",
            subtitle = "把物理键码映射到统一动作，跨页面一致",
            text = "编辑",
            modifier = Modifier.focusRequester(keyBindingFocus),
            onClick = { showKeyBindingEditor = true },
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "遥控器快捷键",
            subtitle = "方向键导航 / 确认 / 返回 / 菜单倍速 / 数字键选台 · 跳页",
            text = "查看",
            modifier = Modifier.focusRequester(shortcutHelpFocus),
            onClick = { showShortcutHelp = true },
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "远程管理",
            subtitle = "通过浏览器或手机遥控本机，需与电视在同一网络",
            text = "打开",
            onClick = actions::openRemoteManageDialog,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "直播遥控方向键",
            subtitle = "直播页方向键换台 / 切线的语义（默认上下换台、左右切线路）",
            options = LiveRemoteDirectionMapping.entries,
            selected = state.appSettings.liveRemoteDirectionMapping,
            label = { if (it == LiveRemoteDirectionMapping.UP_DOWN_CHANNEL) "上下换台" else "左右换台" },
            onSelect = { v -> actions.updateAppSettings { s -> s.copy(liveRemoteDirectionMapping = v) } },
        )
    }
    TvSettingsGroupGap()
    // 小节 2：播放器按钮按场景独立增删；核心控件（播放/切集/切台/切房/返回）始终显示。
    TvASection("播放器按钮") {
        PlayerSurface.entries.forEach { surface ->
            TvARow(
                title = "— ${surface.label} —",
                subtitle = "该场景的默认按钮集合",
            )
            PlayerControlLayout.configurableButtons(surface).forEach { button ->
                TvASwitchRow(
                    title = button.displayName,
                    subtitle = "${surface.label}：显示「${button.displayName}」按钮",
                    checked = PlayerControlLayout.isVisible(
                        state.appSettings.playerHiddenControlsBySurface, surface, button,
                    ),
                    onCheckedChange = { visible ->
                        actions.updateAppSettings { s ->
                            s.copy(
                                playerHiddenControlsBySurface = PlayerControlLayout.setVisible(
                                    s.playerHiddenControlsBySurface, surface, button, visible,
                                ),
                            )
                        }
                    },
                )
            }
            SettingsGroupDivider()
        }
        TvAButtonRow(
            title = "恢复默认按钮",
            subtitle = "清空所有场景的自定义隐藏项",
            text = "恢复",
            onClick = { actions.updateAppSettings { s -> s.copy(playerHiddenControlsBySurface = emptyMap()) } },
        )
    }
    if (showProfileDialog) {
        RemoteProfileDialog(
            bindings = state.appSettings.remoteKeyBindings,
            onApply = { next -> actions.updateAppSettings { s -> s.copy(remoteKeyBindings = next) } },
            onDismiss = { showProfileDialog = false },
        )
    }
    if (showShortcutHelp) {
        val shortcutHelpText = settingsShortcutHelpText
        AlertDialog(
            onDismissRequest = { showShortcutHelp = false },
            confirmButton = {
                TextButton(onClick = { showShortcutHelp = false }) { Text("知道了") }
            },
            title = { Text("遥控器快捷键") },
            text = { Text(shortcutHelpText) },
        )
    }
    // TV 端自定义键位绑定编辑器：与手机端同语义，遥控器可全程操作（捕获按键 + 逐动作绑定）。
    if (showKeyBindingEditor) {
        TvRemoteKeyBindingEditorDialog(
            current = state.appSettings.remoteKeyBindings,
            onAssign = { action, keyCode ->
                actions.updateAppSettings { s ->
                    s.copy(remoteKeyBindings = s.remoteKeyBindings.withBinding(action, keyCode))
                }
            },
            onClear = { action ->
                actions.updateAppSettings { s ->
                    s.copy(remoteKeyBindings = s.remoteKeyBindings.withoutBinding(action))
                }
            },
            onReset = {
                actions.updateAppSettings { s -> s.copy(remoteKeyBindings = RemoteKeyBindings.Default) }
            },
            onLearn = { action, deviceId, keyCode, scanCode ->
                actions.updateAppSettings { s ->
                    s.copy(remoteKeyBindings = s.remoteKeyBindings.learnKey(action, deviceId, keyCode, scanCode))
                }
            },
            onKeep = { action, keyCode ->
                actions.updateAppSettings { s ->
                    s.copy(remoteKeyBindings = s.remoteKeyBindings.keepOnly(action, keyCode))
                }
            },
            onDismiss = { showKeyBindingEditor = false },
        )
    }
}

@Composable
private fun TvLiveDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    // T6-42 少儿锁 PIN 设置弹窗（开启后未设置 PIN 时自动弹出；「更换」入口随时可用）。
    var showKidsLockSetup by remember { mutableStateOf(false) }
    // PF-5：双端 PIN 统一到 kidsLockPinHash；进入本页时把旧 parentalLockPin 一次性迁移过去
    // （纯函数幂等，迁移完成后条件不再成立）。
    LaunchedEffect(state.appSettings.parentalLockPin, state.appSettings.kidsLockPinHash) {
        if (state.appSettings.parentalLockPin.isNotBlank() && state.appSettings.kidsLockPinHash.isBlank()) {
            actions.updateAppSettings { migrateLegacyParentalLockPin(it) }
        }
    }
    val kidsLockConfigured = ParentalLock.isConfigured(state.appSettings.effectiveKidsLockPinHash())
    val autoLiveColumns = GridColumns.autoPlatformLiveColumns(
        touchMode = LocalTouchMode.current,
        screenWidthDp = currentWindowWidthDp(),
        tvColumns = TvLayout.PlatformLiveColumns,
    )
    // 弹窗触发控件的回焦锚点（V7）：PIN 盘关闭后把焦点还给「设置/更换」按钮，
    // 否则焦点残留在已销毁的弹窗焦点树上，遥控 OK/方向键全部失灵。
    val kidsLockBtnFocus = remember { FocusRequester() }
    var kidsLockDialogWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showKidsLockSetup) {
        if (showKidsLockSetup) {
            kidsLockDialogWasOpen = true
            return@LaunchedEffect
        }
        if (!kidsLockDialogWasOpen) return@LaunchedEffect // 初始组合不是「刚关闭」，不抢焦点
        kidsLockDialogWasOpen = false
        // 弹窗节点可能尚未移除：逐帧重试直到触发控件可聚焦。
        for (attempt in 0..4) {
            withFrameNanos { }
            if (runCatching { kidsLockBtnFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    TvASection("平台直播") {
        TvAGridColumnsRow(
            title = "房间每行数量",
            subtitle = "默认自动（当前 ${autoLiveColumns} 列）；电视可调 1~${GridColumns.MAX} 列，手机按屏宽上限显示",
            value = state.appSettings.platformLiveGridColumns,
            autoValue = autoLiveColumns,
            setting = QuantitySettings.PlatformLiveGridColumns,
            onChange = { v ->
                actions.updateAppSettings { it.copy(platformLiveGridColumns = GridColumns.clampConfigured(v)) }
            },
        )
    }
    TvSettingsGroupGap()
    TvASection("EPG 节目单") {
        TvAQuantityChipsRow(
            title = "EPG 节目条数",
            subtitle = quantitySummary(
                state.appSettings.epgCardRows,
                QuantitySettings.EpgCardRows,
                unit = " 条",
            ),
            value = "${state.appSettings.epgCardRows} 条",
            setting = QuantitySettings.EpgCardRows,
            selected = state.appSettings.epgCardRows,
            onSelect = actions::updateEpgCardRows,
        )
        SettingsGroupDivider()
        // EPG 地址：用户显式配置优先，未配置时用内置默认节目单，内置不可用时再尝试订阅自带（M3U url-tvg）。
        // 副标题追加最近一次加载结果：成功展示实际生效地址，失败展示失败原因，不再让用户无从判断。
        val epgStatusText = when {
            !state.live.epgUsedUrl.isNullOrEmpty() -> "节目单已加载，实际地址 ${state.live.epgUsedUrl}"
            state.live.epgLoaded && state.live.epgLastError != null -> "节目单加载失败：${state.live.epgLastError}"
            else -> null
        }
        TvATextEditorRow(
            title = "EPG 地址",
            subtitle = state.appSettings.epgUrl.ifBlank {
                "未配置 · 使用内置节目单，内置不可用时再尝试订阅自带（兼容 DIYP/百川/TVBox）；可在此填写自定义地址"
            } + epgStatusText?.let { "；$it" }.orEmpty(),
            value = state.appSettings.epgUrl,
            onSave = actions::updateEpgUrl,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "EPG 缓存时长",
            subtitle = "节目单本地缓存，过期后回退到下一路 EPG",
            options = listOf(1, 6, 12, 24, 72),
            selected = state.appSettings.epgCacheHours,
            label = { "${it}h" },
            onSelect = { v -> actions.updateAppSettings { it.copy(epgCacheHours = v) } },
        )
        SettingsGroupDivider()
        TvATextEditorRow(
            title = "EPG 时区",
            subtitle = state.appSettings.epgTimezone.ifBlank {
                "留空使用系统时区；填写如 Asia/Shanghai"
            },
            value = state.appSettings.epgTimezone,
            fieldWidth = 200.dp,
            onSave = { v -> actions.updateAppSettings { it.copy(epgTimezone = v.trim()) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "节目单越界处理",
            subtitle = when (state.appSettings.epgOutOfRangePolicy) {
                "next" -> "当前时间不在任何节目区间时，显示下一档"
                "blank" -> "当前时间不在任何节目区间时，留空"
                else -> "当前时间不在任何节目区间时，裁剪到最近档"
            },
            options = listOf("clip", "next", "blank"),
            selected = state.appSettings.epgOutOfRangePolicy,
            label = { when (it) { "next" -> "显示下一档"; "blank" -> "留空"; else -> "裁剪到最近档" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(epgOutOfRangePolicy = v) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "DNS over HTTPS",
            subtitle = "跟随订阅按 doh 段启用（系统失败才问 DoH）；系统档不向第三方解析器发请求",
            options = listOf("subscription", "system", "prefer"),
            selected = state.appSettings.dohMode,
            label = { when (it) { "system" -> "系统"; "prefer" -> "优先 DoH"; else -> "跟随订阅" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(dohMode = v) } },
        )
    }
    TvSettingsGroupGap()
    TvASection("选台与频道") {
        TvAQuantityChipsRow(
            title = "数字选台候选行数",
            subtitle = quantitySummary(
                state.appSettings.liveNumberMatchRows,
                QuantitySettings.LiveNumberMatchRows,
                unit = " 行",
            ),
            value = "${state.appSettings.liveNumberMatchRows} 行",
            setting = QuantitySettings.LiveNumberMatchRows,
            selected = state.appSettings.liveNumberMatchRows,
            onSelect = actions::updateLiveNumberMatchRows,
        )
        SettingsGroupDivider()
        TvAQuantityChipsRow(
            title = "数字选台匹配上限",
            subtitle = quantitySummary(
                state.appSettings.liveNumberSearchLimit,
                QuantitySettings.LiveNumberSearchLimit,
                unit = " 个",
            ),
            value = "${state.appSettings.liveNumberSearchLimit} 个",
            setting = QuantitySettings.LiveNumberSearchLimit,
            selected = state.appSettings.liveNumberSearchLimit,
            onSelect = actions::updateLiveNumberSearchLimit,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "数字选台超时",
            subtitle = "输入停顿超过该时间自动提交频道号",
            options = DirectTuneTimeout.choices,
            selected = state.appSettings.liveNumberAutoCommitMs,
            label = { DirectTuneTimeout.displayName(it) },
            onSelect = actions::updateLiveNumberAutoCommitMs,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "直播切台横幅时长",
            subtitle = if (state.appSettings.liveInfoBannerDurationMs <= 0L) {
                "自动：电视 4 秒 / 手机 2 秒"
            } else {
                "切台后频道名横幅停留 ${state.appSettings.liveInfoBannerDurationMs / 1000.0} 秒"
            },
            options = LiveInfoBannerDuration.choices,
            selected = state.appSettings.liveInfoBannerDurationMs,
            label = {
                if (it <= 0L) "自动"
                else if (it % 1000L == 0L) "${it / 1000}s"
                else String.format(java.util.Locale.US, "%.1fs", it / 1000.0)
            },
            onSelect = actions::updateLiveInfoBannerDurationMs,
        )
        SettingsGroupDivider()
        // T6-42 人因合规：少儿锁开关行。开启后遥控数字 4/5（电视直播/平台直播）入口需 PIN。
        // PIN 只存 SHA-256 摘要（统一字段 kidsLockPinHash），绝不存明文；开启但尚未设置 PIN 时引导立即设置。
        TvARow(
            title = "少儿锁",
            subtitle = when {
                state.appSettings.parentalLockEnabled && kidsLockConfigured ->
                    "已开启 · 遥控 4/5（电视直播/平台直播）入口需 PIN，仅保存 PIN 摘要"
                state.appSettings.parentalLockEnabled ->
                    "已开启 · PIN 尚未设置，请点「设置」"
                else ->
                    "关闭 · 设置 4 位数字 PIN 后开启，开启后遥控 4/5 入口需 PIN"
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.appSettings.parentalLockEnabled) {
                    TvFocusButton(
                        text = if (kidsLockConfigured) "更换" else "设置",
                        onClick = { showKidsLockSetup = true },
                        modifier = Modifier.focusRequester(kidsLockBtnFocus),
                    )
                }
                Switch(
                    checked = state.appSettings.parentalLockEnabled,
                    onCheckedChange = {
                        actions.updateAppSettings { s -> s.copy(parentalLockEnabled = it) }
                        // 打开且尚无 PIN：立即引导设置，避免「开了锁却没 PIN 可输」。
                        if (it && !kidsLockConfigured) showKidsLockSetup = true
                    },
                )
            }
        }
    }
    TvSettingsGroupGap()
    // T6-42 少儿锁 PIN 设置/更换：两次输入一致才把摘要落盘；关闭弹窗不影响开关状态。
    if (showKidsLockSetup) {
        PinPadDialog(
            mode = PinPadMode.Setup,
            storedHash = state.appSettings.effectiveKidsLockPinHash(),
            onPinHashSaved = { hash ->
                // PF-5：写唯一字段 kidsLockPinHash，并清空旧字段防止回退复活。
                actions.updateAppSettings { s -> s.copy(kidsLockPinHash = hash, parentalLockPin = "", parentalLockEnabled = true) }
                showKidsLockSetup = false
            },
            onDismiss = { showKidsLockSetup = false },
        )
    }
}

/**
 * TV 订阅仓库独立页：集中管理订阅地址、多订阅合并开关与各订阅的切换/同步/改名/删除，
 * 不再把这些内容挤在「数据源与网络」详情页里。
 */
@Composable
private fun SubscriptionRepositoryPageTv(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val subs = state.appSettings.subscriptionSources
    val active = subs.firstOrNull { it.id == state.appSettings.activeSubscriptionId }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 40.dp, end = 40.dp, top = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TvFocusButton(text = "返回", onClick = onBack)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "订阅仓库",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "多订阅合并、切换、同步、改名与删除",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 16.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.source.importing) {
                item(key = "tv-subrepo-status") {
                    Text(
                        text = state.source.managerMessage?.takeIf { it.isNotBlank() } ?: "正在切换/同步订阅…",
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
            item(key = "tv-subrepo-address") {
                TvASection("订阅地址") {
                    TvARow(
                        title = active?.name?.takeIf { it.isNotBlank() } ?: "未选择订阅",
                        subtitle = active?.url?.takeIf { it.isNotBlank() }
                            ?: "粘贴订阅地址导入后自动设为当前订阅",
                    )
                    SettingsGroupDivider()
                    TvATextEditorRow(
                        title = "添加 / 更换订阅地址",
                        subtitle = "支持 JSON / TVBox 格式与加密订阅；同一地址重复导入不会产生副本",
                        value = "",
                        onSave = { actions.importSourceConfig(it) },
                    )
                }
            }
            item(key = "tv-subrepo-list") {
                TvASection("订阅仓库") {
                    if (subs.isEmpty()) {
                        TvARow(title = "暂无订阅", subtitle = "通过“视频接口”导入订阅后，可在此逐个管理")
                    } else {
                        TvASwitchRow(
                            title = "多订阅合并",
                            subtitle = if (state.appSettings.mergeMultiSourceEnabled) {
                                "已开启：首页/搜索将聚合全部启用订阅的视频源（IPTV 聚合全部启用订阅的直播源）"
                            } else {
                                "关闭：仅加载当前订阅的视频源（默认）"
                            },
                            checked = state.appSettings.mergeMultiSourceEnabled,
                            onCheckedChange = actions::toggleMergeMultiSource,
                        )
                        SettingsGroupDivider()
                        subs.forEachIndexed { index, sub ->
                            if (index > 0) SettingsGroupDivider()
                            TvSubscriptionRepoRow(sub = sub, state = state, actions = actions)
                        }
                    }
                    state.source.managerMessage?.takeIf { it.isNotBlank() }?.let { message ->
                        SettingsGroupDivider()
                        TvARow(title = "最近操作", subtitle = message)
                    }
                }
            }
            item(key = "tv-subrepo-back") {
                TvFocusButton(text = "返回", onClick = onBack)
            }
        }
    }
}

@Composable
private fun TvSourcesDetail(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onOpenBilibiliLogin: () -> Unit = {},
    onOpenSubscriptionRepo: () -> Unit = {},
) {
    TvASection("订阅仓库") {
        val subs = state.appSettings.subscriptionSources
        TvAButtonRow(
            title = "管理订阅仓库",
            subtitle = if (subs.isEmpty()) {
                "暂无订阅，导入订阅地址后可在此管理"
            } else {
                "共 ${subs.size} 个订阅 · 多订阅合并、切换、同步、改名与删除"
            },
            text = "管理",
            onClick = onOpenSubscriptionRepo,
        )
        state.source.managerMessage?.takeIf { it.isNotBlank() }?.let { message ->
            SettingsGroupDivider()
            TvARow(title = "最近操作", subtitle = message)
        }
    }
    TvSettingsGroupGap()
    TvASection("账号登录") {
        val biliLoggedIn = com.tvbox.app.domain.BilibiliAuth.isLoggedIn()
        TvAButtonRow(
            title = "哔哩哔哩登录",
            subtitle = if (biliLoggedIn) {
                "已登录 · 演唱会/相声小品/戏曲/教育等站点可用会员解析"
            } else {
                "未登录 · 扫码登录后支持演唱会/教育等站点播放"
            },
            text = if (biliLoggedIn) "已登录" else "扫码登录",
            onClick = onOpenBilibiliLogin,
        )
    }
    TvSettingsGroupGap()
    ParseLinesSectionTv(state = state, actions = actions)
    TvSettingsGroupGap()
    TvASection("源管理") {
        // 三行源快管 = 落地页「源快管」三横排的同构放大版；IPTV 未配置时虚线橙边强调。
        sourceQuickRows(state).forEachIndexed { index, row ->
            if (index > 0) SettingsGroupDivider()
            TvASourceQuickRow(row = row, actions = actions)
        }
        SettingsGroupDivider()
        TvAButtonRow(
            title = "平台直播",
            subtitle = if (state.appSettings.blockedPlatformSiteIds.count { it.isNotEmpty() } > 0) {
                "已屏蔽 ${state.appSettings.blockedPlatformSiteIds.count { it.isNotEmpty() }} 个站点"
            } else "虎牙 / 斗鱼 / 哔哩",
            text = "管理",
            onClick = actions::openPlatformLive,
        )
    }
    TvSettingsGroupGap()
    TvASection("网络高级") {
        // 自定义 User-Agent：视频接口、订阅拉取与直播播放共用；订阅地址也可追加 |User-Agent= 参数按源覆盖。
        TvATextEditorRow(
            title = "自定义 User-Agent",
            subtitle = state.appSettings.customUserAgent.ifBlank {
                "视频接口默认 ${com.tvbox.app.domain.UserAgentSetting.Default}；订阅拉取留空时用 OkHttp 标识（兼容饭太硬等按 UA 分流的发布页）；地址可追加 |User-Agent=参数 按源覆盖"
            },
            value = state.appSettings.customUserAgent,
            onSave = actions::updateCustomUserAgent,
        )
        SettingsGroupDivider()
        TvATextEditorRow(
            title = "音乐封面 API",
            subtitle = state.appSettings.musicPosterApi.ifBlank {
                "播放音乐时背景封面 URL 模板；支持 {name} 歌曲名占位；留空用站点封面"
            },
            value = state.appSettings.musicPosterApi,
            onSave = actions::updateMusicPosterApi,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "源探测超时",
            subtitle = if (state.appSettings.perSourceTimeoutMs == PerSourceTimeout.DefaultMs) {
                "默认 ${PerSourceTimeout.DefaultMs / 1000}s"
            } else {
                "当前 ${state.appSettings.perSourceTimeoutMs / 1000}s，默认 ${PerSourceTimeout.DefaultMs / 1000}s"
            },
            options = PerSourceTimeout.choices,
            selected = state.appSettings.perSourceTimeoutMs,
            label = { if (it == PerSourceTimeout.DefaultMs) "默认" else "${it / 1000}s" },
            onSelect = actions::updatePerSourceTimeoutMs,
        )
        SettingsGroupDivider()
        TvAQuantityChipsRow(
            title = "多源并发数",
            subtitle = quantitySummary(
                state.appSettings.maxParallelSourceRequests,
                QuantitySettings.MaxParallelSourceRequests,
                unit = " 个",
            ),
            value = "${state.appSettings.maxParallelSourceRequests}",
            setting = QuantitySettings.MaxParallelSourceRequests,
            selected = state.appSettings.maxParallelSourceRequests,
            onSelect = actions::updateMaxParallelSourceRequests,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "源失败熔断",
            subtitle = if (state.appSettings.sourceCircuitBreakerEnabled) {
                "连续 5 次超时自动休眠 10 分钟"
            } else {
                "已关闭：失败源不再自动休眠"
            },
            checked = state.appSettings.sourceCircuitBreakerEnabled,
            onCheckedChange = actions::updateSourceCircuitBreakerEnabled,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "视频源健康管理",
            subtitle = if (state.appSettings.sourceHealthCheckEnabled) {
                "开启：每天后台体检一次，自动标记失效源"
            } else {
                "关闭：不自动体检视频源（默认）"
            },
            checked = state.appSettings.sourceHealthCheckEnabled,
            onCheckedChange = actions::updateSourceHealthCheckEnabled,
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "逐站可用性巡检",
            subtitle = state.source.auditSummary
                ?: "逐个源走「首页 → 详情 → 取流」，定位到底哪一环不可播",
            text = if (state.source.auditRunning) "巡检中" else "开始",
            enabled = !state.source.auditRunning,
            onClick = actions::runPlayabilityAudit,
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "分类巡检（电影分类）",
            subtitle = "强制走「电影分类 → 详情 → 取流」，跳过网盘/音乐/直播；报告写到 App 文件目录",
            text = if (state.source.auditRunning) "巡检中" else "开始",
            enabled = !state.source.auditRunning,
            onClick = actions::runCategoryAudit,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "打开 App 自动刷新订阅源",
            subtitle = if (state.appSettings.autoRefreshSourcesEnabled) {
                "开启：每次启动后台重新拉取全部订阅源，获取最新点播源与直播源"
            } else {
                "关闭：仅手动同步/切换订阅时更新（默认行为）"
            },
            checked = state.appSettings.autoRefreshSourcesEnabled,
            onCheckedChange = actions::updateAutoRefreshSourcesEnabled,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "UA 作用域",
            subtitle = "统一自定义 / 按用途分工；所有输入都会拦截换行与控制字符",
            options = listOf("unified", "scoped"),
            selected = state.appSettings.uaScopeMode,
            label = { if (it == "scoped") "按用途分工" else "统一自定义" },
            onSelect = { v -> actions.updateAppSettings { it.copy(uaScopeMode = v) } },
        )
        if (state.appSettings.uaScopeMode == "scoped") {
            SettingsGroupDivider()
            TvATextEditorRow("点播 API UA", "跟随全局时留空", state.appSettings.uaForApi) { actions.updateScopedUserAgent("api", it) }
            SettingsGroupDivider()
            TvATextEditorRow("Spider / JAR UA", "跟随全局时留空", state.appSettings.uaForSpider) { actions.updateScopedUserAgent("spider", it) }
            SettingsGroupDivider()
            TvATextEditorRow("直播 M3U UA", "跟随全局时留空", state.appSettings.uaForLive) { actions.updateScopedUserAgent("live", it) }
            SettingsGroupDivider()
            TvATextEditorRow("EPG UA", "跟随全局时留空", state.appSettings.uaForEpg) { actions.updateScopedUserAgent("epg", it) }
            SettingsGroupDivider()
            TvATextEditorRow("播放请求 UA", "跟随全局时留空", state.appSettings.uaForPlayback) { actions.updateScopedUserAgent("playback", it) }
            SettingsGroupDivider()
            TvATextEditorRow("WebView UA", "跟随全局时留空", state.appSettings.uaForWebView) { actions.updateScopedUserAgent("webview", it) }
        }
        SettingsGroupDivider()
        TvASwitchRow(
            title = "导出 UA 脱敏",
            subtitle = "导出配置时隐藏 UA 中的敏感值",
            checked = state.appSettings.uaExportRedacted,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(uaExportRedacted = it) } },
        )
    }
    TvSettingsGroupGap()
    TvASection("网络诊断") {
        // P2-8：只读展示当前生效的订阅网络段，与手机端共用同一份快照。
        com.tvbox.app.data.network.NetworkDiagnostics.rows(state.appSettings.dohMode)
            .forEachIndexed { index, row ->
                if (index > 0) SettingsGroupDivider()
                TvARow(row.title, row.value)
            }
    }
}

@Composable
private fun TvDataDetail(state: TvBoxUiState, actions: TvBoxViewModel, onClearHistory: () -> Unit, onClearPlaybackStats: () -> Unit) {
    var showStorageCleanup by remember { mutableStateOf(false) }
    var showResetAll by remember { mutableStateOf(false) }
    val resetScope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    TvASection("数据管理") {
        TvAButtonRow(
            title = "观看历史",
            subtitle = "管理本地播放记录（共 ${state.historyItems.size} 条）",
            text = "清空",
            enabled = state.historyItems.isNotEmpty(),
            onClick = onClearHistory,
        )
        SettingsGroupDivider()
        // S1-06：观看历史记录策略三档（完整 / 仅片名 / 关闭）。
        TvAChoiceChipsRow(
            title = "历史记录策略",
            subtitle = historyPolicySummary(state.appSettings.historyPolicy),
            options = HistoryPolicy.entries,
            selected = state.appSettings.historyPolicy,
            label = { it.displayName },
            onSelect = actions::updateHistoryPolicy,
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "观看历史保留",
            subtitle = "到期自动清理观看记录",
            options = listOf(0, 1, 7, 30, 90, 365),
            selected = state.appSettings.watchHistoryTtlDays,
            label = { searchHistoryTtlSummary(it) },
            onSelect = actions::updateWatchHistoryTtlDays,
        )
        SettingsGroupDivider()
        // #318 历史隐私模式：只阻止新记录写入，不清空已有历史。
        TvASwitchRow(
            title = "历史隐私模式",
            subtitle = if (state.appSettings.historyPrivacyMode) "已开启，不再记录新的观看历史" else "关闭，正常记录观看历史",
            checked = state.appSettings.historyPrivacyMode,
            onCheckedChange = actions::updateHistoryPrivacyMode,
        )
        SettingsGroupDivider()
        TvAQuantityChipsRow(
            title = "继续观看条数",
            subtitle = quantitySummary(
                state.appSettings.continueWatchingMaxItems,
                QuantitySettings.ContinueWatchingCount,
                unit = " 条",
            ),
            value = "${state.appSettings.continueWatchingMaxItems} 条",
            setting = QuantitySettings.ContinueWatchingCount,
            selected = state.appSettings.continueWatchingMaxItems,
            onSelect = actions::updateContinueWatchingMaxItems,
        )
        SettingsGroupDivider()
        TvAQuantityChipsRow(
            title = "历史保留条数",
            subtitle = quantitySummary(
                state.appSettings.historyMaxItems,
                QuantitySettings.HistoryMaxItems,
                unit = " 条",
            ),
            value = "${state.appSettings.historyMaxItems} 条",
            setting = QuantitySettings.HistoryMaxItems,
            selected = state.appSettings.historyMaxItems,
            onSelect = actions::updateHistoryMaxItems,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "首页继续观看",
            subtitle = if (state.appSettings.homeContinueWatchingEnabled) "首页显示继续观看入口" else "首页不显示继续观看",
            checked = state.appSettings.homeContinueWatchingEnabled,
            onCheckedChange = actions::updateHomeContinueWatching,
        )
        SettingsGroupDivider()
        TvAValueRow(
            title = "历史布局",
            subtitle = "仅影响手机端历史页的封面展示密度",
            value = state.appSettings.historyLayout.displayName,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "封面更新角标",
            subtitle = if (state.appSettings.historyCoverBadgeEnabled) "有更新集数时在历史封面显示角标" else "历史封面不显示更新角标",
            checked = state.appSettings.historyCoverBadgeEnabled,
            onCheckedChange = actions::updateHistoryCoverBadgeEnabled,
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "访客模式",
            subtitle = if (state.appSettings.guestModeActive) {
                "已开启：不记录观看历史与搜索记录，重启应用自动关闭"
            } else {
                "关闭：正常记录观看历史与搜索记录"
            },
            checked = state.appSettings.guestModeActive,
            onCheckedChange = { actions.toggleGuestMode() },
        )
    }
    TvSettingsGroupGap()
    TvASection("更新策略") {
        TvASwitchRow(
            title = "更新前自动导出设置",
            subtitle = "保留最近 2 份",
            checked = state.appSettings.updateExportBeforeInstall,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(updateExportBeforeInstall = it) } },
        )
        SettingsGroupDivider()
        TvAChoiceChipsRow(
            title = "回滚包保留",
            subtitle = "过期后自动清理上一版 APK",
            options = listOf(0, 12, 24, 72),
            selected = state.appSettings.updateRollbackHours,
            label = { if (it == 0) "不保留" else "${it}h" },
            onSelect = { v -> actions.updateAppSettings { it.copy(updateRollbackHours = v) } },
        )
        SettingsGroupDivider()
        TvASwitchRow(
            title = "强提醒仅安全/播放阻断级",
            subtitle = "减少非必要更新打扰",
            checked = state.appSettings.updateStrongReminderOnly,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(updateStrongReminderOnly = it) } },
        )
    }
    TvSettingsGroupGap()
    TvASection("备份与清理") {
        TvAButtonRow(
            title = "离线缓存",
            subtitle = "管理已缓存的点播剧集，支持离线播放、重试与删除",
            text = "管理",
            onClick = { actions.openDownloads() },
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "存储清理",
            subtitle = "扫描临时分片、旧版 JAR 与过期日志，预览后可分类清理",
            text = "清理",
            onClick = { showStorageCleanup = true },
        )
    }
    TvSettingsGroupGap()
    // 节目预约提醒：与手机端共用组件；TV 直播浮层保持面板级单焦点模型，不新增逐行焦点节点。
    TvASection("节目提醒") {
        EpgReminderSettingsSection(state = state, actions = actions)
    }
    TvSettingsGroupGap()
    TvASection("危险操作", danger = true) {
        TvAButtonRow(
            title = "清空线路统计",
            subtitle = "清除自动换线健康度统计，不影响观看历史",
            text = "清空",
            onClick = onClearPlaybackStats,
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "重置全部偏好",
            subtitle = "清除偏好设置并恢复默认值；视频源、网络缓存与观看历史保留",
            text = "重置",
            onClick = { showResetAll = true },
        )
    }
    if (showStorageCleanup) {
        StorageCleanupDialog(onDismiss = { showStorageCleanup = false })
    }
    if (showResetAll) {
        DangerConfirmDialog(
            title = "重置全部偏好",
            text = "将清除偏好设置并恢复默认值；视频源、网络缓存与观看历史保留。此操作不可撤销。",
            confirmLabel = "确认重置",
            onConfirm = {
                showResetAll = false
                resetScope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            FactoryReset.reset(
                                tier = ResetTier.PreferencesOnly,
                                deps = AndroidFactoryResetDeps(context),
                            )
                        }
                    }
                    actions.reloadSettingsAfterFactoryReset()
                }
            },
            onDismiss = { showResetAll = false },
        )
    }
}

@Composable
private fun TvAboutDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var showOssNotices by remember { mutableStateOf(false) }
    val ossNoticesFocus = rememberDialogReturnFocus(showOssNotices)
    val privacyPolicyFocus = rememberDialogReturnFocus(showPrivacyPolicy)
    // 方案 A：版本号居中大字做视觉锚点。
    SettingsVersionCard()
    TvSettingsGroupGap()
    TvASection("信息") {
        TvAValueRow("应用名称", value = "聚合视频")
        SettingsGroupDivider()
        TvAValueRow("开源协议", value = "GPLv3")
        SettingsGroupDivider()
        TvAButtonRow(
            title = "开源许可",
            subtitle = "查看全部第三方依赖的许可证与版权声明",
            text = "查看",
            modifier = Modifier.focusRequester(ossNoticesFocus),
            onClick = { showOssNotices = true },
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "隐私政策",
            subtitle = "本地数据处理与网络访问说明",
            text = "查看",
            modifier = Modifier.focusRequester(privacyPolicyFocus),
            onClick = { showPrivacyPolicy = true },
        )
    }
    TvSettingsGroupGap()
    TvASection("诊断与更新") {
        TvARow(
            title = "导出崩溃日志 · 检查更新",
            subtitle = state.updateError ?: "当前版本 v${BuildConfig.VERSION_NAME}",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusButton(text = "导出", onClick = {
                    exportScope.launch {
                        val result = exportCrashLogs(context)
                        result?.let {
                            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                })
                if (!state.updateChecking) {
                    TvFocusButton(text = "检查", onClick = { actions.checkForAppUpdate(showError = true) })
                } else {
                    Text("检查中…", color = TvColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (showOssNotices) {
        OssNoticesDialog(onDismiss = { showOssNotices = false })
    }
    if (showPrivacyPolicy) {
        AlertDialog(
            onDismissRequest = { showPrivacyPolicy = false },
            confirmButton = {
                TextButton(onClick = { showPrivacyPolicy = false }) { Text("知道了") }
            },
            title = { Text("隐私政策") },
            text = { Text(PRIVACY_POLICY_TEXT) },
        )
    }
}

// ─────────────────────────── TV 自定义键位绑定编辑器 ───────────────────────────

/**
 * TV 端自定义键位绑定编辑器：与手机端「自定义键位绑定」同语义，但全部用遥控器操作。
 * - 先聚焦「监听按键」按确认开始捕获，再按实体遥控键得到键码；
 * - 上下移动焦点到目标动作行，按确认把已捕获的键码设为该动作；
 * - 用户自定义过的动作显示 ✕，聚焦后按确认清除该动作的自定义键。
 * 自定义键会「替换」该动作的默认键；清除自定义则恢复默认。
 */
@Composable
private fun TvRemoteKeyBindingEditorDialog(
    current: RemoteKeyBindings,
    onAssign: (RemoteKeyAction, Int) -> Unit,
    onClear: (RemoteKeyAction) -> Unit,
    onReset: () -> Unit,
    onLearn: (RemoteKeyAction, String, Int, Int) -> Unit,
    onKeep: (RemoteKeyAction, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingKey by remember { mutableStateOf<Int?>(null) }
    var pendingScan by remember { mutableStateOf(0) }
    var pendingDevice by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
        dismissButton = {
            TextButton(onClick = { onReset(); onDismiss() }) { Text("恢复默认", color = TvColors.Danger) }
        },
        title = { Text("自定义键位绑定") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (listening) {
                            // 捕获态：吃掉硬件键码，其余键不拦截（交给焦点系统）。
                            Modifier.onKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    val native = event.nativeKeyEvent
                                    pendingKey = native.keyCode
                                    pendingScan = native.scanCode
                                    pendingDevice = native.deviceId.toString()
                                    listening = false
                                    true
                                } else {
                                    false
                                }
                            }
                        } else {
                            Modifier
                        }
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "先聚焦「监听按键」按确认，再按实体遥控键捕获键码；上下移动到动作行按确认绑定；✕ 清除该动作的自定义键。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.TextSecondary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "按键码：${pendingKey?.let { "0x%03X".format(it) } ?: "未选择"}" +
                            " · scanCode：${if (pendingScan > 0) "0x%03X".format(pendingScan) else "不支持"}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TvFocusButton(
                        text = if (listening) "监听中…按任意键" else "监听按键",
                        selected = listening,
                        onClick = { listening = true },
                    )
                }
                Text(
                    text = "绑定时同时记录 scanCode，用于区分同 keyCode 的物理键；冲突项在下方以红字标出。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.TextSecondary,
                )
                HorizontalDivider()
                Column(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val rows = remoteBindingRows(current)
                    rows.forEach { row ->
                        val keys = current.keysFor(row.action)
                        val action = row.action
                        val conflict = row.conflicts.firstOrNull()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = row.boundKeysSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (keys.isEmpty()) TvColors.TextSecondary else TvColors.Accent,
                                )
                                if (conflict != null) {
                                    Text(
                                        text = "⚠ ${conflict.summary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TvColors.Danger,
                                    )
                                }
                            }
                            if (conflict != null) {
                                TvFocusButton(
                                    text = "仅保留此键",
                                    onClick = { onKeep(action, conflict.keyCode) },
                                )
                            }
                            if (row.hasCustomBinding) {
                                TvFocusButton(
                                    text = "✕ 清除",
                                    onClick = { onClear(action) },
                                )
                            } else {
                                TvFocusButton(
                                    text = "绑定当前键",
                                    enabled = pendingKey != null,
                                    onClick = {
                                        val code = pendingKey ?: return@TvFocusButton
                                        onAssign(action, code)
                                        if (pendingScan > 0) onLearn(action, pendingDevice, code, pendingScan)
                                    },
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "自定义键会「替换」该动作的默认键；清除自定义则恢复默认。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.TextSecondary,
                )
            }
        },
    )
}

// ─────────────────────────── 通用组件 ───────────────────────────

@Composable
private fun TvSettingsGroup(
    danger: Boolean = false,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (danger) TvColors.Danger.copy(alpha = 0.5f) else TvColors.Border.copy(alpha = 0.4f),
                shape = RoundedCornerShape(18.dp),
            ),
        color = TvColors.Surface,
        shape = RoundedCornerShape(18.dp),
    ) {
        Column { content() }
    }
}

/** 同一分类下拆出的多张卡片之间的间隔（详情页内联使用，与手机端 SettingsGroupGap 对应）。 */
@Composable
private fun TvSettingsGroupGap() {
    Spacer(Modifier.height(14.dp))
}

// ─────────────────────────── 方案 A：TV 端无图标行原语 ───────────────────────────
// 行本身不可聚焦（不注册 focusable），遥控焦点全部落在行内控件（chips / TvFocusButton / Switch）上。

/** 小节 = 灰字小节标题 + 圆角卡片；danger=true 时标题变红并使用红框卡。 */
@Composable
private fun TvASection(
    header: String,
    danger: Boolean = false,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(13.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (danger) TvColors.Danger else TvColors.Accent),
            )
            SettingsSectionHeader(header, danger = danger)
        }
        TvSettingsGroup(danger = danger) { content() }
    }
}

/** 基础无图标行：左标题/副标题，右轨 trailing；行高约 56dp。 */
@Composable
private fun TvARow(
    title: String,
    subtitle: String = "",
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** 值行：display-only 右轨强调值（含低频项合并双值/三值行）。 */
@Composable
private fun TvAValueRow(title: String, subtitle: String = "", value: String) {
    TvARow(title = title, subtitle = subtitle) {
        Text(
            text = value,
            color = TvColors.Accent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(TvColors.Accent.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** 开关行。 */
@Composable
private fun TvASwitchRow(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    TvARow(title = title, subtitle = subtitle) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = TvColors.Background,
                checkedTrackColor = TvColors.Accent,
                uncheckedThumbColor = TvColors.TextSecondary,
                uncheckedTrackColor = TvColors.SurfaceRaised,
                uncheckedBorderColor = TvColors.Border,
            ),
        )
    }
}

/** 按钮行：右轨 TvFocusButton（可带 focusRequester 供弹窗关闭回焦）。 */
@Composable
private fun TvAButtonRow(
    title: String,
    subtitle: String = "",
    text: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    TvARow(title = title, subtitle = subtitle) {
        TvFocusButton(
            text = text,
            enabled = enabled,
            onClick = onClick,
            modifier = modifier,
        )
    }
}

/** 订阅仓库行（TV）：健康色点 + 标题/摘要 + 同步/删除焦点按钮。 */
@Composable
private fun TvSubscriptionRepoRow(sub: SubscriptionSource, state: TvBoxUiState, actions: TvBoxViewModel) {
    val isActive = state.appSettings.activeSubscriptionId == sub.id
    val busy = state.source.importing
    var renameOpen by remember(sub.id) { mutableStateOf(false) }
    var deleteConfirm by remember(sub.id) { mutableStateOf(false) }
    val healthText = when (sub.healthState) {
        SubscriptionHealth.Healthy -> "正常"
        SubscriptionHealth.Partial -> "部分异常"
        SubscriptionHealth.Down -> "异常"
        SubscriptionHealth.Unknown -> "未体检"
    }
    val healthColor = when (sub.healthState) {
        SubscriptionHealth.Healthy -> TvColors.Success
        SubscriptionHealth.Partial -> TvColors.Warning
        SubscriptionHealth.Down -> TvColors.Danger
        SubscriptionHealth.Unknown -> TvColors.TextTertiary
    }
    val fetchText = if (sub.lastFetchedAtMs > 0L) {
        "上次同步 ${java.text.DateFormat.getDateTimeInstance().format(sub.lastFetchedAtMs)}"
    } else {
        "尚未同步"
    }
    val enabledText = if (sub.enabled) "已启用" else "已禁用"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(10.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(50))
                .background(healthColor),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isActive) "★ ${sub.name}" else sub.name,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$enabledText · $healthText · $fetchText",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // 订阅地址：此前电视端这一行完全不显示地址，用户无法确认这条订阅指向哪里。
            Text(
                text = sub.url.ifBlank { "粘贴配置导入（无地址）" },
                color = TvColors.TextTertiary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TvFocusButton(
            text = if (isActive) "当前" else if (busy) "切换中…" else "固定",
            enabled = !isActive && !busy,
            onClick = { actions.switchSubscriptionSource(sub.id) },
        )
        Spacer(Modifier.width(8.dp))
        TvFocusButton(
            text = "改名",
            enabled = !busy,
            onClick = { renameOpen = true },
        )
        Spacer(Modifier.width(8.dp))
        TvFocusButton(
            text = if (busy) "同步中…" else "同步",
            enabled = sub.url.isNotBlank() && !busy,
            onClick = { actions.syncSubscriptionSource(sub.id) },
        )
        Spacer(Modifier.width(8.dp))
        TvFocusButton(
            text = "删除",
            enabled = !busy,
            onClick = { deleteConfirm = true },
        )
    }
    if (renameOpen) {
        SubscriptionRenameDialog(
            initialName = sub.name,
            onDismiss = { renameOpen = false },
            onConfirm = {
                renameOpen = false
                actions.renameSubscriptionSource(sub.id, it)
            },
        )
    }
    if (deleteConfirm) {
        DangerConfirmDialog(
            title = "删除订阅",
            text = "删除订阅“${sub.name}”会同时撤下其关联的视频源，确认继续？",
            confirmLabel = "删除",
            onConfirm = {
                deleteConfirm = false
                actions.deleteSubscriptionSource(sub.id)
            },
            onDismiss = { deleteConfirm = false },
        )
    }
}

// ─────────────────────────── 解析接口（用户自定义 JSON 解析，TV） ───────────────────────────

private val tvParseJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

private fun parseTypeLabel(type: Int): String = when (type) {
    0 -> "WebView 嗅探"
    1 -> "JSON 接口"
    3 -> "聚合"
    else -> "解析"
}

@Composable
private fun ParseLinesSectionTv(state: TvBoxUiState, actions: TvBoxViewModel) {
    var showEdit by remember { mutableStateOf(false) }
    TvASection("解析接口") {
        val lines = state.appSettings.customParseLines
        if (lines.isEmpty()) {
            TvARow(title = "暂无解析接口", subtitle = "通过下方按钮添加 JSON 解析接口，用于兜底无法直接播放的站点")
        } else {
            lines.forEachIndexed { index, line ->
                if (index > 0) SettingsGroupDivider()
                val title = line.name.ifBlank { line.url.ifBlank { "未命名解析" } }
                val desc = buildString {
                    append(parseTypeLabel(line.type))
                    if (line.url.isNotBlank()) append(" · ${line.url}")
                    if (line.flags.isNotEmpty()) append(" · flags=${line.flags.joinToString(",")}")
                }
                TvARow(title = title, subtitle = desc) {
                    TvFocusButton(text = "删除", onClick = { actions.deleteCustomParseLine(line.name) })
                }
            }
        }
        SettingsGroupDivider()
        TvAButtonRow(
            title = "添加 / 编辑解析接口",
            subtitle = "粘贴一条或多条 JSON 解析接口（FongMi parses[] 格式）",
            text = "添加",
            onClick = { showEdit = true },
        )
        SettingsGroupDivider()
        TvAButtonRow(
            title = "恢复默认",
            subtitle = "清空全部自定义解析接口",
            text = "清空",
            enabled = lines.isNotEmpty(),
            onClick = { actions.clearCustomParseLines() },
        )
    }
    if (showEdit) {
        AddParseLineDialogTv(actions = actions, onDismiss = { showEdit = false })
    }
}

@Composable
private fun AddParseLineDialogTv(actions: TvBoxViewModel, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加 / 编辑解析接口") },
        text = {
            Column {
                Text(
                    "粘贴 JSON（单个对象或数组）：{\"name\":\"...\",\"type\":0,\"url\":\"...\",\"flags\":[],\"ext\":\"{}\"}",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    placeholder = { Text("粘贴 JSON") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error!!, color = TvColors.Danger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    text.isBlank() -> error = "内容为空，请粘贴 JSON"
                    else -> try {
                        val decoded = runCatching {
                            tvParseJson.decodeFromString<CustomParseLine>(text)
                        }.getOrElse {
                            try {
                                tvParseJson.decodeFromString<List<CustomParseLine>>(text)
                            } catch (e: Exception) {
                                throw IllegalArgumentException("无法解析为解析接口", e)
                            }
                        }
                        when (decoded) {
                            is List<*> -> decoded.forEach { actions.upsertCustomParseLine(it as CustomParseLine) }
                            is CustomParseLine -> actions.upsertCustomParseLine(decoded)
                        }
                        onDismiss()
                    } catch (e: Exception) {
                        error = "解析失败：${e.message ?: "无效的 JSON"}"
                    }
                }
            }) { Text("保存", color = TvColors.Accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = TvColors.TextSecondary) }
        },
    )
}

/** 方案 A 规则③：chips 独占下行（不进右轨），上方标题行带当前值。 */
@Composable
private fun TvAChipsRow(
    title: String,
    subtitle: String = "",
    value: String,
    chips: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = value,
                color = TvColors.Accent,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(modifier = Modifier.padding(horizontal = 18.dp)) {
            chips()
        }
    }
}

/** 枚举/字符串/整数档位 chips 行：右轨值自动取 label(selected)。 */
@Composable
private fun <T> TvAChoiceChipsRow(
    title: String,
    subtitle: String = "",
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    TvAChipsRow(title = title, subtitle = subtitle, value = label(selected)) {
        TvChoiceChips(options = options, selected = selected, label = label, onSelect = onSelect)
    }
}

/** 数量档位 chips 行。 */
@Composable
private fun TvAQuantityChipsRow(
    title: String,
    subtitle: String,
    value: String,
    setting: QuantitySetting,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    TvAChipsRow(title = title, subtitle = subtitle, value = value) {
        TvQuantityChips(setting = setting, selected = selected, onSelect = onSelect)
    }
}

/** 网格列数自由调节行：默认自动，手动可逐列调整。 */
@Composable
private fun TvAGridColumnsRow(
    title: String,
    subtitle: String,
    value: Int,
    autoValue: Int,
    setting: QuantitySetting,
    onChange: (Int) -> Unit,
) {
    TvAChipsRow(
        title = title,
        subtitle = subtitle,
        value = if (value <= 0) "自动" else "$value 列",
    ) {
        GridColumnsStepper(
            value = value,
            setting = setting,
            autoValue = autoValue,
            onChange = onChange,
        )
    }
}

/** 文本编辑行：右轨 TextValueEditor（输入框 + 保存按钮均可遥控聚焦）。 */
@Composable
private fun TvATextEditorRow(
    title: String,
    subtitle: String,
    value: String,
    fieldWidth: androidx.compose.ui.unit.Dp = 220.dp,
    onSave: (String) -> Unit,
) {
    TvARow(title = title, subtitle = subtitle) {
        TextValueEditor(
            value = value,
            onSave = onSave,
            fieldModifier = Modifier.width(fieldWidth).focusable(),
            saveButton = { onSaveDraft -> TvFocusButton(text = "保存", onClick = onSaveDraft) },
        )
    }
}

/** 源管理行（详情页）：4dp 色条 + 标题/摘要 + 右侧管理/导入/同步按钮；未配置时虚线橙边 + 源色摘要。 */
@Composable
private fun TvASourceQuickRow(row: SourceQuickRow, actions: TvBoxViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (row.unconfigured) Modifier.sourceDashedBorder(row.barColor) else Modifier)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(34.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(row.barColor),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = row.subtitle,
                color = if (row.unconfigured) row.barColor else TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        row.buttons.forEach { btn ->
            SourceQuickActionButton(
                button = btn,
                tv = true,
                onClick = { handleSourceQuickAction(actions, row, it) },
            )
        }
    }
}

/**
 * 数量类设置的遥控器版 chips：把 [TvChoiceChips]（components 共享）接到
 * [QuantityChoiceChips] 的插槽上，数量档位与「默认」标签逻辑统一由组件维护。
 */
@Composable
private fun TvQuantityChips(setting: QuantitySetting, selected: Int, onSelect: (Int) -> Unit) =
    QuantityChoiceChips(setting, selected, onSelect) { options, selectedValue, label, select ->
        TvChoiceChips(options, selectedValue, label, select)
    }

/** 画面亮度滑杆行：与手机端同语义，0=跟随系统，1..100=亮度覆盖。 */
@Composable
private fun TvBrightnessRow(value: Int, onValueChange: (Int) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "画面亮度",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (value == 0) "跟随系统，不覆盖播放器亮度" else "播放时覆盖亮度 $value%",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = if (value == 0) "系统" else "$value%",
                color = TvColors.Accent,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = 0f..100f,
            steps = 99,
            colors = androidx.compose.material3.SliderDefaults.colors(
                activeTrackColor = TvColors.Accent,
                thumbColor = TvColors.Accent,
                inactiveTrackColor = TvColors.SurfaceRaised,
            ),
        )
    }
}

@Composable
private fun TvFocusButton(
    text: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                when {
                    !enabled -> TvColors.SurfaceRaised.copy(alpha = 0.5f)
                    selected -> TvColors.Accent.copy(alpha = 0.26f)
                    else -> TvColors.Accent.copy(alpha = 0.14f)
                }
            )
            .tvFocusScale(shape = shape)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .semantics {
                stateDescription = when {
                    !enabled -> "不可用"
                    selected -> "已选中"
                    else -> "未选中"
                }
            }
            .focusable(enabled = enabled)
            // 与手机端一致：最小 48dp 触摸/遥控目标。
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> TvColors.TextTertiary
                else -> TvColors.Accent
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
        )
    }
}

// 分类定义统一使用 SettingsCatalog.kt 的 SettingsCategory（手机端 / 电视端共用）。
