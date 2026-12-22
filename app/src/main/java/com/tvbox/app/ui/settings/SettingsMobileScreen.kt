package com.tvbox.app.ui.settings

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import com.tvbox.app.ui.components.TvA11y
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.BuildConfig
import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.DangerousAction
import com.tvbox.app.domain.DecoderStrategy
import com.tvbox.app.domain.NetdiskAuth
import com.tvbox.app.domain.SubscriptionSource
import com.tvbox.app.domain.SubscriptionHealth
import com.tvbox.app.domain.SubscriptionSourceStore
import com.tvbox.app.domain.NetdiskKind
import com.tvbox.app.domain.dangerousActionConfirmation
import com.tvbox.app.domain.CustomParseLine
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import com.tvbox.app.data.reset.AndroidFactoryResetDeps
import com.tvbox.app.domain.FactoryReset
import com.tvbox.app.domain.ResetTier
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.FastSeekSetting
import com.tvbox.app.domain.HistoryPolicy
import com.tvbox.app.domain.KidsLockPolicy
import com.tvbox.app.domain.effectiveKidsLockPinHash
import com.tvbox.app.domain.PLAYER_SPEED_STEPS
import com.tvbox.app.domain.PerSourceTimeout
import com.tvbox.app.domain.PlayerControlLayout
import com.tvbox.app.domain.PlayerSurface
import com.tvbox.app.domain.QuantitySetting
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.domain.StartupPhase
import com.tvbox.app.domain.ThemeAccent
import com.tvbox.app.domain.UpdateChannel
import com.tvbox.app.domain.VideoScaleMode
import com.tvbox.app.domain.RemoteKeyAction
import com.tvbox.app.domain.RemoteKeyBindings
import com.tvbox.app.domain.keepOnly
import com.tvbox.app.domain.learnKey
import com.tvbox.app.ui.settings.remote.RemoteProfileDialog
import com.tvbox.app.ui.settings.remote.remoteBindingRows
import com.tvbox.app.ui.EpgReminderSettingsSection
import com.tvbox.app.ui.SleepTimer
import com.tvbox.app.ui.TvBoxUiState
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.components.ChoiceChips
import com.tvbox.app.ui.components.DangerConfirmDialog
import com.tvbox.app.ui.components.QuantityChoiceChips
import com.tvbox.app.ui.components.SettingsGroupDivider
import com.tvbox.app.ui.components.TextValueEditor
import com.tvbox.app.ui.theme.TvColors

/**
 * 手机端设置页 —— 扁平分组列表结构（对照 mobile-settings-preview.html 参考稿）：
 * 顶部栏含「N 项已偏离默认」；分类筛选 chips；所有分组直接铺开，
 * 每组带图标标题、偏离计数与「重置本组」。不再进入二级详情页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsMobileScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmClearPlaybackStats by remember { mutableStateOf(false) }
    var confirmResetCategory by remember { mutableStateOf<MobileSettingCategory?>(null) }
    var selectedCategory by remember { mutableStateOf<MobileSettingCategory?>(null) }

    // 网盘登录全屏详情：非空时覆盖整个设置页（WebView 登录）。
    var netdiskLoginFor by remember { mutableStateOf<NetdiskKind?>(null) }
    // 哔哩哔哩账号页（扫码登录）：全屏覆盖。
    var showBilibiliLogin by remember { mutableStateOf(false) }

    if (showBilibiliLogin) {
        BilibiliLoginScreen(
            onBack = { showBilibiliLogin = false },
            onAuthChanged = { actions.onBilibiliAuthChanged() },
        )
        return
    }

    netdiskLoginFor?.let { kind ->
        val account = NetdiskAuth.accountOf(state.appSettings.netdiskAccounts, kind)
        NetdiskLoginScreen(
            kind = kind,
            currentAccount = account,
            onSaved = { netdiskLoginFor = null },
            onBack = { netdiskLoginFor = null },
            onSave = { actions.updateNetdiskAccount(kind, it) },
        )
        return
    }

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
    confirmResetCategory?.let { category ->
        DangerConfirmDialog(
            title = "重置「${category.title}」",
            text = if (category == MobileSettingCategory.Data) {
                "将该分组内全部设置恢复为默认值（包括少儿锁 PIN），确认继续？"
            } else {
                "将该分组内全部设置恢复为默认值，确认继续？"
            },
            onConfirm = {
                actions.resetCategorySettings(category.name)
                confirmResetCategory = null
            },
            onDismiss = { confirmResetCategory = null },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
    ) {
        // 分区块式主页：selectedCategory 为空显示分区卡片主页，否则显示该分区详情（带返回）。
        val currentCategory = selectedCategory
        if (currentCategory == null) {
            MobileSettingsHome(
                state = state,
                actions = actions,
                onOpenCategory = { selectedCategory = it },
            )
        } else {
            MobileSettingsDetailPage(
                category = currentCategory,
                state = state,
                actions = actions,
                onBack = { selectedCategory = null },
                onResetCategory = { confirmResetCategory = it },
                onOpenNetdisk = { netdiskLoginFor = it },
                onOpenBilibiliLogin = { showBilibiliLogin = true },
                onClearPlaybackStats = { confirmClearPlaybackStats = true },
                onClearHistory = { confirmClearHistory = true },
            )
        }
    }
}

// ─────────────────────────── 分区块式主页：分区卡片流 ───────────────────────────

/** 设置主页：顶部大标题 + 偏离计数，下方为 8 张圆润渐变分类卡的 LazyVerticalGrid。 */
@Composable
private fun MobileSettingsHome(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onOpenCategory: (MobileSettingCategory) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "设置",
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            val deviation = settingsDeviationCount(state.appSettings)
            Text(
                text = if (deviation > 0) "$deviation 项已偏离默认" else "已全部默认",
                color = if (deviation > 0) TvColors.Accent else TvColors.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
        }

        val density = LocalDensity.current
        val windowInfo = LocalWindowInfo.current
        val widthDp = with(density) { windowInfo.containerSize.width.toDp().value }
        val span = if (widthDp >= 480) 3 else 2
        LazyVerticalGrid(
            columns = GridCells.Fixed(span),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(
                items = MobileSettingCategory.entries,
                key = { it.name },
            ) { category ->
                val deviation = categoryDeviationCount(category, state.appSettings)
                MobileCategoryCard(
                    category = category,
                    deviation = deviation,
                    onClick = { onOpenCategory(category) },
                )
            }
        }
    }
}

/** 分区详情页：顶部返回按钮 + 分类标题，下方复用 MobileSettingsDetailBody 铺该分区全部分组。 */
@Composable
private fun MobileSettingsDetailPage(
    category: MobileSettingCategory,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onBack: () -> Unit,
    onResetCategory: (MobileSettingCategory) -> Unit,
    onOpenNetdisk: (NetdiskKind) -> Unit,
    onOpenBilibiliLogin: () -> Unit,
    onClearPlaybackStats: () -> Unit,
    onClearHistory: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        // 顶栏：返回 + 分类标题（副标题），圆润渐变点缀。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = TvColors.TextPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Column {
                Text(
                    text = category.title,
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = category.subtitle,
                    color = TvColors.TextTertiary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.weight(1f))
        }

        MobileSettingsDetailBody(
            category = category,
            state = state,
            actions = actions,
            onResetCategory = onResetCategory,
            onOpenNetdisk = onOpenNetdisk,
            onOpenBilibiliLogin = onOpenBilibiliLogin,
            onClearPlaybackStats = onClearPlaybackStats,
            onClearHistory = onClearHistory,
        )
    }
}

@Composable
private fun MobileCategoryCard(
    category: MobileSettingCategory,
    deviation: Int,
    onClick: () -> Unit,
) {
    // 圆润渐变卡片：左上往右下的分类渐变，图标盒用高亮端半透明白，文字用纯白与半透明白，
    // 卡片悬浮圆润、带轻微上提感（顶部高亮、底部暗端），观感更轻盈。
    val shape = RoundedCornerShape(22.dp)
    val onCard = Color.White
    Box(
        modifier = Modifier
            .fillMaxSize()
            .heightIn(min = 132.dp)
            .clip(shape)
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(category.gradientStart, category.gradientEnd),
                    start = Offset.Zero,
                    end = Offset.Infinite,
                ),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "${category.title}，${category.subtitle}"
            }
            .padding(18.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(onCard.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = category.icon,
                        contentDescription = null,
                        tint = onCard,
                        modifier = Modifier.size(24.dp),
                    )
                }
                if (deviation > 0) {
                    Text(
                        text = "$deviation 项偏离",
                        color = onCard.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = category.title,
                    color = onCard,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = category.subtitle,
                    color = onCard.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ─────────────────────────── 详情页 ───────────────────────────

/**
 * 单个分类的内容区：直接铺该分类的全部分组。
 * 被分区详情页（[MobileSettingsDetailPage]）复用。
 */
@Composable
private fun MobileSettingsDetailBody(
    category: MobileSettingCategory,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClearPlaybackStats: () -> Unit,
    onClearHistory: () -> Unit,
    onResetCategory: (MobileSettingCategory) -> Unit,
    onOpenNetdisk: (NetdiskKind) -> Unit,
    onOpenBilibiliLogin: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp,
            bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            when (category) {
                MobileSettingCategory.General -> GeneralDetail(state, actions)
                MobileSettingCategory.Playback -> PlaybackDetail(state, actions) {
                    onClearPlaybackStats()
                }
                MobileSettingCategory.Controls -> ControlsDetail(state, actions)
                MobileSettingCategory.Search -> SearchDetail(state, actions)
                MobileSettingCategory.Sources -> SourcesDetail(state, actions, onOpenNetdisk, onOpenBilibiliLogin)
                MobileSettingCategory.Live -> LiveDetail(state, actions)
                MobileSettingCategory.Data -> DataDetail(state, actions) {
                    onClearHistory()
                }
                MobileSettingCategory.About -> AboutDetail(state, actions)
            }
        }
    }
}

// ─────────────────────────── 偏离计数 ───────────────────────────

private fun settingsDeviationCount(settings: AppSettings): Int =
    MobileSettingCategory.entries.sumOf { categoryDeviationCount(it, settings) }

private fun categoryDeviationCount(category: MobileSettingCategory, settings: AppSettings): Int {
    val d = AppSettings()
    return when (category) {
        MobileSettingCategory.General -> listOf(
            settings.deviceMode != d.deviceMode,
            settings.themeAccent != d.themeAccent,
            // TV 端独有的字号设置也纳入统计，避免 TV 调过字号后手机端仍显示「已全部默认」。
            settings.fontScale != d.fontScale,
            settings.updateChannel != d.updateChannel,
            settings.crashLogLocalOnly != d.crashLogLocalOnly,
        ).count { it }
        MobileSettingCategory.Playback -> listOf(
            settings.playerSpeed != d.playerSpeed,
            settings.playerBrightness != d.playerBrightness,
            settings.autoNextEpisodeEnabled != d.autoNextEpisodeEnabled,
            settings.playerGesturesEnabled != d.playerGesturesEnabled,
            settings.autoNextCountdownSeconds != d.autoNextCountdownSeconds,
            settings.decoderStrategy != d.decoderStrategy,
            settings.fastSeekStepSeconds != d.fastSeekStepSeconds,
            settings.playbackAgentAutoSwitchEnabled != d.playbackAgentAutoSwitchEnabled,
            settings.videoScaleMode != d.videoScaleMode,
            settings.firstPacketTimeoutMs != d.firstPacketTimeoutMs,
            settings.reconnectAttempts != d.reconnectAttempts,
            settings.bufferTargetMs != d.bufferTargetMs,
            settings.backgroundPlaybackMode != d.backgroundPlaybackMode,
            settings.audioOutputMode != d.audioOutputMode,
        ).count { it }
        MobileSettingCategory.Controls -> listOf(
            settings.playerGesturesEnabled != d.playerGesturesEnabled,
            settings.gestureLeftBrightnessEnabled != d.gestureLeftBrightnessEnabled,
            settings.gestureRightVolumeEnabled != d.gestureRightVolumeEnabled,
            settings.gestureHorizontalSeekEnabled != d.gestureHorizontalSeekEnabled,
            settings.gestureDoubleTapSideEnabled != d.gestureDoubleTapSideEnabled,
            settings.gestureDoubleTapCenterEnabled != d.gestureDoubleTapCenterEnabled,
            settings.gestureLongPressSpeedEnabled != d.gestureLongPressSpeedEnabled,
            settings.gesturePinchZoomEnabled != d.gesturePinchZoomEnabled,
            settings.gestureTopSwipeBackEnabled != d.gestureTopSwipeBackEnabled,
            settings.gestureSensitivity != d.gestureSensitivity,
            settings.gestureEdgeGuardEnabled != d.gestureEdgeGuardEnabled,
            settings.gestureLockEnabled != d.gestureLockEnabled,
            settings.playerHiddenControls != d.playerHiddenControls,
            settings.playerHiddenControlsBySurface != d.playerHiddenControlsBySurface,
            settings.remoteKeyBindings != d.remoteKeyBindings,
        ).count { it }
        MobileSettingCategory.Search -> listOf(
            settings.aiSearchEnabled != d.aiSearchEnabled,
            settings.voiceSearchEnabled != d.voiceSearchEnabled,
            settings.aiTextRedactionEnabled != d.aiTextRedactionEnabled,
            settings.aiOnlyTitleYearEnabled != d.aiOnlyTitleYearEnabled,
            settings.aiMissBehavior != d.aiMissBehavior,
            settings.aiResultCacheMinutes != d.aiResultCacheMinutes,
        ).count { it }
        MobileSettingCategory.Sources -> listOf(
            settings.sourceCircuitBreakerEnabled != d.sourceCircuitBreakerEnabled,
            settings.customUserAgent != d.customUserAgent,
            settings.perSourceTimeoutMs != d.perSourceTimeoutMs,
            settings.maxParallelSourceRequests != d.maxParallelSourceRequests,
            settings.uaScopeMode != d.uaScopeMode,
            settings.uaForApi != d.uaForApi,
            settings.uaForSpider != d.uaForSpider,
            settings.uaForLive != d.uaForLive,
            settings.uaForEpg != d.uaForEpg,
            settings.uaForPlayback != d.uaForPlayback,
            settings.uaForWebView != d.uaForWebView,
            settings.uaExportRedacted != d.uaExportRedacted,
        ).count { it }
        MobileSettingCategory.Live -> listOf(
            settings.epgCacheHours != d.epgCacheHours,
            settings.epgTimezone != d.epgTimezone,
            settings.epgUrl != d.epgUrl,
            settings.epgOutOfRangePolicy != d.epgOutOfRangePolicy,
            settings.platformDefaultQuality != d.platformDefaultQuality,
            settings.flvProxyMode != d.flvProxyMode,
            settings.lanResolverEnabled != d.lanResolverEnabled,
            settings.lanResolverConfirmed != d.lanResolverConfirmed,
        ).count { it }
        MobileSettingCategory.Data -> listOf(
            settings.updateExportBeforeInstall != d.updateExportBeforeInstall,
            settings.updateRollbackHours != d.updateRollbackHours,
            settings.updateStrongReminderOnly != d.updateStrongReminderOnly,
            settings.historyPolicy != d.historyPolicy,
            settings.searchHistoryTtlDays != d.searchHistoryTtlDays,
            settings.historyPrivacyMode != d.historyPrivacyMode,
            settings.historyMaxItems != d.historyMaxItems,
            settings.kidsLockPinHash != d.kidsLockPinHash,
            settings.screenTimeLimitMinutes != d.screenTimeLimitMinutes,
            settings.drivingMode != d.drivingMode,
        ).count { it }
        MobileSettingCategory.About -> 0
    }
}








@Composable
private fun GeneralDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    val detectedMode = DeviceMode.detectFromSystem(LocalContext.current)
    val exportContext = LocalContext.current
    ASection("设备") {
        AChoiceChipsRow(
            title = "设备模式",
            subtitle = state.appSettings.deviceMode.summaryLabel(detectedMode),
            options = DeviceMode.entries,
            selected = state.appSettings.deviceMode,
            label = { it.displayName },
            onSelect = actions::updateDeviceMode,
        )
    }
    SettingsGroupGap()
    ASection("外观") {
        AChoiceChipsRow(
            title = "主题颜色",
            subtitle = "强调色与深色背景同系渐变",
            options = ThemeAccent.entries,
            selected = state.appSettings.themeAccent,
            label = { it.displayName },
            onSelect = actions::updateThemeAccent,
        )
    }
    SettingsGroupGap()
    ASection("更新") {
        AChoiceChipsRow(
            title = "更新渠道",
            subtitle = "后台下载 → 系统安装器校验安装",
            options = UpdateChannel.entries,
            selected = state.appSettings.updateChannel,
            label = { it.displayName },
            onSelect = actions::updateUpdateChannel,
        )
    }
    SettingsGroupGap()
    ASection("诊断") {
        ASwitchRow(
            title = "崩溃日志只存本地",
            subtitle = if (state.appSettings.crashLogLocalOnly) "崩溃日志仅保存在本地" else "崩溃日志允许上报",
            checked = state.appSettings.crashLogLocalOnly,
            onCheckedChange = actions::updateCrashLogLocalOnly,
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "导出崩溃日志",
            subtitle = "脱敏合并本地崩溃日志与面包屑，经系统分享导出",
            label = "导出",
            onClick = {
                val result = exportCrashLogs(exportContext)
                result?.let {
                    android.widget.Toast.makeText(exportContext, it, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

@Composable
private fun SearchDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    ASection("AI 找片") {
        if (state.aiSearchAvailable) {
            ASwitchRow(
                title = "AI 找片",
                subtitle = "只返回候选，点击卡片才查当前源",
                checked = state.appSettings.aiSearchEnabled,
                onCheckedChange = { actions.updateAppSettings { s -> s.copy(aiSearchEnabled = it) } },
            )
            if (state.appSettings.aiSearchEnabled) {
                SettingsGroupDivider()
                AButtonRow(
                    title = "打开 AI 找片",
                    subtitle = "输入描述 → 候选片名 → 点击后才查当前源",
                    label = "进入",
                    onClick = actions::openAiSearch,
                )
            }
        } else {
            AValueRow("AI 找片", "当前构建未注入 API Key，入口已隐藏（S1-04）", "未启用")
        }
        SettingsGroupDivider()
        ASwitchRow(
            title = "语音找片",
            subtitle = "调用系统语音识别，由系统应用持有麦克风权限",
            checked = state.appSettings.voiceSearchEnabled,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(voiceSearchEnabled = it) } },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "未命中行为",
            subtitle = "留在推荐页，不跳空白播放器",
            options = listOf("stay", "search"),
            selected = state.appSettings.aiMissBehavior,
            label = { if (it == "search") "切普通搜索" else "留在推荐页" },
            onSelect = { v -> actions.updateAppSettings { it.copy(aiMissBehavior = v) } },
        )
    }
    SettingsGroupGap()
    ASection("隐私与缓存") {
        ASwitchRow(
            title = "文本脱敏上传",
            subtitle = "默认开；移除历史/身份信息",
            checked = state.appSettings.aiTextRedactionEnabled,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(aiTextRedactionEnabled = it) } },
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "只传片名/年份",
            subtitle = "不传观看历史",
            checked = state.appSettings.aiOnlyTitleYearEnabled,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(aiOnlyTitleYearEnabled = it) } },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "结果缓存",
            subtitle = "同一查询的本地缓存时长",
            options = listOf(0, 15, 30, 60),
            selected = state.appSettings.aiResultCacheMinutes,
            label = { if (it == 0) "不缓存" else "$it 分钟" },
            onSelect = { v -> actions.updateAppSettings { it.copy(aiResultCacheMinutes = v) } },
        )
    }
}

@Composable
private fun PlaybackDetail(state: TvBoxUiState, actions: TvBoxViewModel, onClearPlaybackStats: () -> Unit) {
    ASection("速度") {
        AChoiceChipsRow(
            title = "默认倍速",
            subtitle = "播放默认速度，播放器内可临时切换",
            options = PLAYER_SPEED_STEPS,
            selected = state.appSettings.playerSpeed,
            label = { String.format(java.util.Locale.US, "%.2f×", it) },
            onSelect = actions::updatePlaybackSpeed,
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "快进步长",
            subtitle = "快进/快退步长 ${state.appSettings.fastSeekStepSeconds}s",
            options = FastSeekSetting.choices,
            selected = state.appSettings.fastSeekStepSeconds,
            label = { "${it}s" },
            onSelect = actions::updateFastSeekStepSeconds,
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "自动下一集",
            subtitle = if (state.appSettings.autoNextEpisodeEnabled) "片尾倒计时自动进入下一集" else "已关闭",
            checked = state.appSettings.autoNextEpisodeEnabled,
            onCheckedChange = actions::updateAutoNextEpisodeEnabled,
        )
    }
    SettingsGroupGap()
    ASection("解码与缓冲") {
        AChoiceChipsRow(
            title = "解码策略",
            subtitle = state.appSettings.decoderStrategy.description,
            options = DecoderStrategy.entries,
            selected = state.appSettings.decoderStrategy,
            label = { it.displayName },
            onSelect = actions::updateDecoderStrategy,
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "缓冲目标",
            subtitle = "越大越稳，首帧越慢；按网络环境选择",
            options = listOf(8_000, 15_000, 25_000),
            selected = state.appSettings.bufferTargetMs.toInt(),
            label = { "${it / 1000}s" },
            onSelect = { v -> actions.updateAppSettings { it.copy(bufferTargetMs = v.toLong()) } },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "首包超时",
            subtitle = "超过该时间未收到首帧即触发换线/重试",
            options = listOf(4_000, 8_000, 15_000),
            selected = state.appSettings.firstPacketTimeoutMs.toInt(),
            label = { "${it / 1000}s" },
            onSelect = { v -> actions.updateAppSettings { it.copy(firstPacketTimeoutMs = v.toLong()) } },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "断线重连",
            subtitle = "0=关闭；-1=持续重试",
            options = listOf(0, 1, 3, -1),
            selected = state.appSettings.reconnectAttempts,
            label = { if (it < 0) "持续" else "$it 次" },
            onSelect = { v -> actions.updateAppSettings { it.copy(reconnectAttempts = v) } },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "续播倒计时",
            subtitle = "片尾切集前的可见倒计时",
            options = listOf(3, 5, 8),
            selected = state.appSettings.autoNextCountdownSeconds,
            label = { "${it}s" },
            onSelect = { v -> actions.updateAppSettings { it.copy(autoNextCountdownSeconds = v) } },
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "播放管家自动换线",
            subtitle = "播放失败/首帧超时/频繁卡顿时自动切到下一条线路",
            checked = state.appSettings.playbackAgentAutoSwitchEnabled,
            onCheckedChange = { actions.updatePlaybackAgentAutoSwitch(it) },
        )
    }
    SettingsGroupGap()
    ASection("画面与音频") {
        AChoiceChipsRow(
            title = "画面比例",
            subtitle = "全局默认；播放时可按片源单独记忆",
            options = VideoScaleMode.entries,
            selected = state.appSettings.videoScaleMode,
            label = { it.displayName },
            onSelect = actions::updateVideoScaleMode,
        )
        SettingsGroupDivider()
        BrightnessRow(
            value = state.appSettings.playerBrightness,
            onValueChange = actions::updatePlayerBrightness,
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "音频输出",
            subtitle = "直通需设备支持，不支持时自动回退立体声",
            options = listOf("auto", "stereo", "passthrough"),
            selected = state.appSettings.audioOutputMode,
            label = { when (it) { "stereo" -> "立体声"; "passthrough" -> "直通"; else -> "自动" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(audioOutputMode = v) } },
        )
    }
    SettingsGroupGap()
    ASection("系统联动") {
        AChoiceChipsRow(
            title = "后台行为",
            subtitle = "退到后台时暂停 / 音频续播 / 画中画（需设备支持）",
            options = listOf("pause", "audio", "pip"),
            selected = state.appSettings.backgroundPlaybackMode,
            label = { when (it) { "audio" -> "音频续播"; "pip" -> "画中画"; else -> "暂停" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(backgroundPlaybackMode = v) } },
        )
        SettingsGroupDivider()
        // 睡眠定时器：到时暂停播放并退回后台，已授权设备管理员时熄屏（会话级，不持久化）。
        AChoiceChipsRow(
            title = "定时关闭",
            subtitle = "到点自动暂停并退出到后台，已授权时熄屏；重启应用后恢复关闭",
            options = SleepTimer.Options,
            selected = SleepTimer.activeMinutes,
            label = { if (it == 0) "关闭" else "${it}分" },
            onSelect = SleepTimer::start,
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "手机播放手势",
            subtitle = if (state.appSettings.playerGesturesEnabled) "左亮度 / 右音量 / 横滑进度" else "已关闭",
            checked = state.appSettings.playerGesturesEnabled,
            onCheckedChange = actions::updatePlayerGesturesEnabled,
        )
        SettingsGroupDivider()
        // 定时熄屏授权：设备管理员仅申请 force-lock，到时才能 lockNow 熄屏（两端共用 SleepLockRow.kt）。
        val (sleepLockSubtitle, sleepLockTrailing) = rememberSleepLockUi()
        ARow(
            title = "定时熄屏授权",
            subtitle = sleepLockSubtitle,
            trailing = sleepLockTrailing,
        )
    }
}

@Composable
private fun ControlsDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    var showShortcutHelp by remember { mutableStateOf(false) }
    var showBindingEditor by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    // 小节 1：手机播放手势（总开关 + 2×N 分项网格 + 灵敏度 + 防误触 + 手势锁）。
    ASection("播放手势") {
        ASwitchRow(
            title = "手机播放手势",
            subtitle = "总开关；关闭时分项全部失效",
            checked = state.appSettings.playerGesturesEnabled,
            onCheckedChange = actions::updatePlayerGesturesEnabled,
        )
        AGestureGrid(
            listOf(
                AGestureToggle("左竖滑·亮度", state.appSettings.gestureLeftBrightnessEnabled) { actions.updateAppSettings { s -> s.copy(gestureLeftBrightnessEnabled = it) } },
                AGestureToggle("右竖滑·音量", state.appSettings.gestureRightVolumeEnabled) { actions.updateAppSettings { s -> s.copy(gestureRightVolumeEnabled = it) } },
                AGestureToggle("横滑·进度", state.appSettings.gestureHorizontalSeekEnabled) { actions.updateAppSettings { s -> s.copy(gestureHorizontalSeekEnabled = it) } },
                AGestureToggle("双击侧边·±10s", state.appSettings.gestureDoubleTapSideEnabled) { actions.updateAppSettings { s -> s.copy(gestureDoubleTapSideEnabled = it) } },
                AGestureToggle("双击中心·暂停", state.appSettings.gestureDoubleTapCenterEnabled) { actions.updateAppSettings { s -> s.copy(gestureDoubleTapCenterEnabled = it) } },
                AGestureToggle("长按·临时加速", state.appSettings.gestureLongPressSpeedEnabled) { actions.updateAppSettings { s -> s.copy(gestureLongPressSpeedEnabled = it) } },
                AGestureToggle("双指·画面填充", state.appSettings.gesturePinchZoomEnabled) { actions.updateAppSettings { s -> s.copy(gesturePinchZoomEnabled = it) } },
                AGestureToggle("顶部下滑·返回", state.appSettings.gestureTopSwipeBackEnabled) { actions.updateAppSettings { s -> s.copy(gestureTopSwipeBackEnabled = it) } },
            ),
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "手势灵敏度",
            subtitle = "低 / 中 / 高",
            options = listOf(0, 1, 2),
            selected = state.appSettings.gestureSensitivity,
            label = { listOf("低", "中", "高")[it] },
            onSelect = { v -> actions.updateAppSettings { it.copy(gestureSensitivity = v) } },
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "误触保护",
            subtitle = "底部 24dp 不响应进度手势",
            checked = state.appSettings.gestureEdgeGuardEnabled,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(gestureEdgeGuardEnabled = it) } },
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "手势锁",
            subtitle = "只保留单击唤出控制栏",
            checked = state.appSettings.gestureLockEnabled,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(gestureLockEnabled = it) } },
        )
    }
    SettingsGroupGap()
    // 小节 2：播放器底栏按钮显隐 —— 按点播 / 电视直播 / 平台直播三个场景独立配置。
    // 核心控件（播放/暂停、上下集/切台/切房、返回）始终显示，不在此列。
    ASection("播放器按钮") {
        PlayerSurface.entries.forEach { surface ->
            Text(
                text = "— ${surface.label} —",
                color = TvColors.Accent,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            PlayerControlLayout.configurableButtons(surface).forEach { button ->
                ASwitchRow(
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
        }
        SettingsGroupDivider()
        AButtonRow(
            title = "恢复默认按钮",
            subtitle = "清空三个场景的按钮增删配置",
            label = "恢复",
            onClick = { actions.updateAppSettings { s -> s.copy(playerHiddenControlsBySurface = emptyMap()) } },
        )
    }
    SettingsGroupGap()
    // 小节 3：远程与遥控管理（远程入口 + 快捷键说明 + 自定义键位绑定 + 预设迁移）。
    ASection("远程与遥控管理") {
        AButtonRow(
            title = "远程管理",
            subtitle = "通过浏览器或手机遥控本机，需与电视在同一网络",
            label = "打开",
            onClick = actions::openRemoteManageDialog,
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "遥控器快捷键",
            subtitle = "方向键 / 确认 / 返回 / 菜单 / 数字键 说明",
            label = "查看",
            onClick = { showShortcutHelp = true },
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "自定义键位绑定",
            subtitle = "把物理键码映射到统一动作，跨页面一致",
            label = "编辑",
            onClick = { showBindingEditor = true },
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "遥控器预设与迁移",
            subtitle = "标准 / 老盒子 / 无障碍 · 导出导入 remote_profile.json",
            label = "管理",
            onClick = { showProfileDialog = true },
        )
    }
    if (showBindingEditor) {
        RemoteKeyBindingEditorDialog(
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
            onDismiss = { showBindingEditor = false },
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
}

@Composable
private fun SourcesDetail(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onOpenNetdisk: (NetdiskKind) -> Unit,
    onOpenBilibiliLogin: () -> Unit = {},
) {
    ASection("网盘登录") {
        NetdiskKind.entries.forEachIndexed { index, kind ->
            if (index > 0) SettingsGroupDivider()
            val account = NetdiskAuth.accountOf(state.appSettings.netdiskAccounts, kind)
            AButtonRow(
                title = kind.displayName,
                subtitle = if (account != null) {
                    account.name.ifBlank { "已登录" }
                } else {
                    "未登录 · 扫码后支持直链播放"
                },
                label = if (account != null) "已登录" else "登录",
                onClick = { onOpenNetdisk(kind) },
            )
        }
    }
    SettingsGroupGap()
    ASection("账号登录") {
        val biliLoggedIn = com.tvbox.app.domain.BilibiliAuth.isLoggedIn()
        AButtonRow(
            title = "哔哩哔哩",
            subtitle = if (biliLoggedIn) {
                "已登录 · 演唱会/相声小品/戏曲/教育等站点可用会员解析"
            } else {
                "未登录 · 扫码登录后支持演唱会/教育等站点播放"
            },
            label = if (biliLoggedIn) "已登录" else "扫码登录",
            onClick = onOpenBilibiliLogin,
        )
    }
    SettingsGroupGap()
    ASection("订阅仓库") {
        val subs = state.appSettings.subscriptionSources
        if (subs.isEmpty()) {
            ARow(title = "暂无订阅", subtitle = "通过“视频接口”导入订阅后，可在此逐个管理")
        } else {
            // 多订阅合并开关：开启后首页/搜索/播放聚合全部启用订阅的源。
            ASwitchRow(
                title = "多订阅合并",
                subtitle = if (state.appSettings.mergeMultiSourceEnabled) {
                    "已开启：首页/搜索将聚合全部启用订阅的源"
                } else {
                    "关闭：仅加载当前订阅的源（默认）"
                },
                checked = state.appSettings.mergeMultiSourceEnabled,
                onCheckedChange = actions::toggleMergeMultiSource,
            )
            SettingsGroupDivider()
            subs.forEachIndexed { index, sub ->
                if (index > 0) SettingsGroupDivider()
                SubscriptionRepoRowMobile(sub = sub, state = state, actions = actions)
            }
        }
    }
    SettingsGroupGap()
    ParseLinesSectionMobile(state = state, actions = actions)
    SettingsGroupGap()
    ASection("源管理") {
        // 三行源快管 = 落地页「源快管」的同构放大版；未配置的行用对应色文字强调。
        sourceQuickRows(state).forEachIndexed { index, row ->
            if (index > 0) SettingsGroupDivider()
            ASourceQuickRow(row = row, actions = actions)
        }
        SettingsGroupDivider()
        AButtonRow(
            title = "平台直播",
            subtitle = if (state.appSettings.blockedPlatformSiteIds.count { it.isNotEmpty() } > 0) {
                "已屏蔽 ${state.appSettings.blockedPlatformSiteIds.count { it.isNotEmpty() }} 个站点"
            } else "虎牙 / 斗鱼 / 哔哩",
            label = "管理",
            onClick = actions::openPlatformLive,
        )
    }
    SettingsGroupGap()
    ASection("网络高级") {
        AStackedRow(
            title = "自定义 User-Agent",
            subtitle = state.appSettings.customUserAgent.ifBlank {
                "默认 ${com.tvbox.app.domain.UserAgentSetting.Default}；订阅地址可追加 |User-Agent=参数 按源覆盖"
            },
            trailing = {
                TextValueEditor(
                    value = state.appSettings.customUserAgent,
                    onSave = actions::updateCustomUserAgent,
                )
            },
        )
        SettingsGroupDivider()
        AStackedRow(
            title = "音乐封面 API",
            subtitle = state.appSettings.musicPosterApi.ifBlank {
                "播放音乐时的背景封面 URL 模板；支持 {name} 歌曲名占位；留空用站点封面"
            },
            trailing = {
                TextValueEditor(
                    value = state.appSettings.musicPosterApi,
                    onSave = actions::updateMusicPosterApi,
                )
            },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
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
        AQuantityChipsRow(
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
        ASwitchRow(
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
        ASwitchRow(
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
        ASwitchRow(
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
        AChoiceChipsRow(
            title = "UA 作用域",
            subtitle = "统一自定义 / 按用途分工；所有输入都会拦截换行与控制字符",
            options = listOf("unified", "scoped"),
            selected = state.appSettings.uaScopeMode,
            label = { if (it == "scoped") "按用途分工" else "统一自定义" },
            onSelect = { v -> actions.updateAppSettings { it.copy(uaScopeMode = v) } },
        )
        if (state.appSettings.uaScopeMode == "scoped") {
            SettingsGroupDivider()
            ATextRow("点播 API UA", "跟随全局时留空", state.appSettings.uaForApi) { actions.updateScopedUserAgent("api", it) }
            SettingsGroupDivider()
            ATextRow("Spider / JAR UA", "跟随全局时留空", state.appSettings.uaForSpider) { actions.updateScopedUserAgent("spider", it) }
            // Spider/JAR 与 JS 脚本站点（type 0/3/4）已支持执行；此 UA 作用于 spider 自身的网络请求。
            ARow("Spider / JAR 说明", "Spider jar 与 JS 脚本站点已支持执行；此 UA 用于 spider 脚本发起的网络请求")
            SettingsGroupDivider()
            ATextRow("直播 M3U UA", "跟随全局时留空", state.appSettings.uaForLive) { actions.updateScopedUserAgent("live", it) }
            SettingsGroupDivider()
            ATextRow("EPG UA", "跟随全局时留空", state.appSettings.uaForEpg) { actions.updateScopedUserAgent("epg", it) }
            SettingsGroupDivider()
            ATextRow("播放请求 UA", "跟随全局时留空", state.appSettings.uaForPlayback) { actions.updateScopedUserAgent("playback", it) }
            SettingsGroupDivider()
            ATextRow("WebView UA", "跟随全局时留空", state.appSettings.uaForWebView) { actions.updateScopedUserAgent("webview", it) }
            SettingsGroupDivider()
        }
        ASwitchRow(
            title = "导出 UA 脱敏",
            checked = state.appSettings.uaExportRedacted,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(uaExportRedacted = it) } },
        )
    }
}

@Composable
private fun LiveDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    ASection("EPG 节目单") {
        AChoiceChipsRow(
            title = "EPG 缓存时长",
            subtitle = "节目单本地缓存，过期后回退到下一路 EPG",
            options = listOf(1, 6, 12, 24, 72),
            selected = state.appSettings.epgCacheHours,
            label = { "${it}h" },
            onSelect = { v -> actions.updateAppSettings { it.copy(epgCacheHours = v) } },
        )
        SettingsGroupDivider()
        ATextRow("EPG 时区", "留空使用系统时区", state.appSettings.epgTimezone) {
            actions.updateAppSettings { s -> s.copy(epgTimezone = it) }
        }
        SettingsGroupDivider()
        // EPG 地址：用户显式配置优先，未配置时用内置默认节目单，内置不可用时再尝试订阅自带（M3U url-tvg）。
        // 副标题追加最近一次加载结果：成功展示实际生效地址，失败展示失败原因。
        val epgStatusText = when {
            !state.live.epgUsedUrl.isNullOrEmpty() -> "节目单已加载，实际地址 ${state.live.epgUsedUrl}"
            state.live.epgLoaded && state.live.epgLastError != null -> "节目单加载失败：${state.live.epgLastError}"
            else -> null
        }
        ATextRow(
            "EPG 地址",
            "优先使用此地址；留空则使用内置节目单，内置不可用时再尝试订阅自带（兼容 DIYP/百川/TVBox）" +
                (epgStatusText?.let { "；$it" } ?: ""),
            state.appSettings.epgUrl,
        ) { actions.updateEpgUrl(it) }
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "节目单越界处理",
            subtitle = "当前时间不在任何节目区间时",
            options = listOf("clip", "next", "blank"),
            selected = state.appSettings.epgOutOfRangePolicy,
            label = { when (it) { "next" -> "显示下一档"; "blank" -> "留空"; else -> "裁剪到最近档" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(epgOutOfRangePolicy = v) } },
        )
    }
    SettingsGroupGap()
    ASection("直播播放") {
        AChoiceChipsRow(
            title = "平台直播默认清晰度",
            subtitle = "各平台不支持时自动回退到可用档",
            options = listOf("original", "high", "low", "auto"),
            selected = state.appSettings.platformDefaultQuality,
            label = { when (it) { "high" -> "高清"; "low" -> "标清"; "auto" -> "弱网自动"; else -> "原画" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(platformDefaultQuality = v) } },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "FLV 连续播放代理",
            subtitle = "Go 代理为唯一路径；启动失败会回退直连",
            options = listOf("auto", "force", "off"),
            selected = state.appSettings.flvProxyMode,
            label = { when (it) { "force" -> "强制"; "off" -> "关闭"; else -> "自动" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(flvProxyMode = v) } },
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "局域网解析服务",
            subtitle = "默认关闭；首次开启需确认安全提示",
            checked = state.appSettings.lanResolverEnabled,
            onCheckedChange = {
                actions.updateAppSettings { s -> s.copy(lanResolverEnabled = it, lanResolverConfirmed = it || s.lanResolverConfirmed) }
            },
        )
    }
}
@Composable
private fun DataDetail(state: TvBoxUiState, actions: TvBoxViewModel, onClearHistory: () -> Unit) {
    val context = LocalContext.current
    // P0-S4 / P0-02：恢复出厂设置真实执行。FactoryReset 提供三档骨架与 DELETE 令牌；
    // AndroidFactoryResetDeps 做白名单路径删除（只清本 App 私有数据，绝不越界）。
    val factoryResetScope = rememberCoroutineScope()
    var factoryResetMessage by remember { mutableStateOf<String?>(null) }
    var showFactoryResetDialog by remember { mutableStateOf(false) }
    var factoryResetConfirmText by remember { mutableStateOf("") }
    var showStorageCleanup by remember { mutableStateOf(false) }
    ASection("数据管理") {
        AButtonRow(
            title = "观看历史",
            subtitle = "管理本地播放记录",
            label = "清空",
            danger = true,
            enabled = state.historyItems.isNotEmpty(),
            onClick = onClearHistory,
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "存储清理",
            subtitle = "扫描临时分片、旧版 JAR 与过期日志，预览后可分类清理",
            label = "清理",
            onClick = { showStorageCleanup = true },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "历史记录策略",
            subtitle = historyPolicySummary(state.appSettings.historyPolicy),
            options = HistoryPolicy.entries,
            selected = state.appSettings.historyPolicy,
            label = { it.displayName },
            onSelect = actions::updateHistoryPolicy,
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "搜索历史保留",
            subtitle = "到期自动清理搜索词记录",
            options = listOf(0, 1, 7, 30, 90, 365),
            selected = state.appSettings.searchHistoryTtlDays,
            label = { searchHistoryTtlSummary(it) },
            onSelect = actions::updateSearchHistoryTtlDays,
        )
        SettingsGroupDivider()
        // #318 历史隐私模式：只阻止新记录写入，不清空已有历史。
        ASwitchRow(
            title = "历史隐私模式",
            subtitle = if (state.appSettings.historyPrivacyMode) "已开启，不再记录新的观看历史" else "关闭，正常记录观看历史",
            checked = state.appSettings.historyPrivacyMode,
            onCheckedChange = actions::updateHistoryPrivacyMode,
        )
        SettingsGroupDivider()
        AQuantityChipsRow(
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
        AQuantityChipsRow(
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
    }
    SettingsGroupGap()
    ASection("更新策略") {
        ARow("安装校验", "仅记录安装包 SHA-256，安装由系统安装器校验")
        SettingsGroupDivider()
        ASwitchRow(
            title = "更新前自动导出设置",
            subtitle = "保留最近 2 份",
            checked = state.appSettings.updateExportBeforeInstall,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(updateExportBeforeInstall = it) } },
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "回滚包保留",
            subtitle = "过期后自动清理上一版 APK",
            options = listOf(0, 12, 24, 72),
            selected = state.appSettings.updateRollbackHours,
            label = { if (it == 0) "不保留" else "${it}h" },
            onSelect = { v -> actions.updateAppSettings { it.copy(updateRollbackHours = v) } },
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "强提醒仅安全/播放阻断级",
            subtitle = "减少非必要更新打扰",
            checked = state.appSettings.updateStrongReminderOnly,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(updateStrongReminderOnly = it) } },
        )
    }
    SettingsGroupGap()
    // T6-42 人因合规：少儿锁 / 就寝锁 / 车载模式，默认关闭，运行时拦截由消费侧接入。
    ASection("家庭") {
        KidsLockPinRow(state, actions)
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "使用时长就寝锁",
            subtitle = if (state.appSettings.screenTimeLimitMinutes == 0) {
                "关闭，不限制使用时长"
            } else {
                "连续使用 ${state.appSettings.screenTimeLimitMinutes} 分钟后锁定"
            },
            options = listOf(0, 30, 60, 90, 120),
            selected = state.appSettings.screenTimeLimitMinutes,
            label = { if (it == 0) "关闭" else "$it 分钟" },
            onSelect = { v -> actions.updateAppSettings { s -> s.copy(screenTimeLimitMinutes = v) } },
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "车载模式",
            subtitle = "简化交互，减少行驶中的操作复杂度",
            checked = state.appSettings.drivingMode,
            onCheckedChange = { actions.updateAppSettings { s -> s.copy(drivingMode = it) } },
        )
    }
    SettingsGroupGap()
    // 节目预约提醒：提前量、当前频道下一档快捷预约、已预约列表管理（与 TV 端共用组件）。
    ASection("节目提醒") {
        EpgReminderSettingsSection(state = state, actions = actions)
    }
    SettingsGroupGap()
    // P0-S4：危险操作显式可达——重置全部偏好（长按 + 输入 RESET 双因子确认）。
    ASection("危险操作", danger = true) {
        ARow(
            title = "重置全部偏好",
            subtitle = "长按触发 · 需输入「RESET」确认 · 源与历史保留",
        ) {
            Text(
                text = "长按",
                color = TvColors.Danger,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, TvColors.Danger, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .semantics { contentDescription = "长按重置全部偏好" }
                    .pointerInput(Unit) {
                        detectTapGestures(onLongPress = { showFactoryResetDialog = true })
                    },
            )
        }
    }
    // P0-S4：双因子确认弹窗（长按 + 输入「RESET」）；当前版本仅占位提示。
    if (showFactoryResetDialog) {
        AlertDialog(
            onDismissRequest = { showFactoryResetDialog = false; factoryResetConfirmText = "" },
            title = { Text("重置全部偏好") },
            text = {
                Column {
                    Text(
                        "将清除偏好设置并恢复默认值；视频源、网络缓存与观看历史保留。此操作不可撤销。",
                        color = TvColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = factoryResetConfirmText,
                        onValueChange = { factoryResetConfirmText = it },
                        placeholder = { Text("输入 RESET 确认") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = factoryResetConfirmText == "RESET",
                    onClick = {
                        showFactoryResetDialog = false
                        factoryResetConfirmText = ""
                        // P0-02：真实执行「仅偏好设置」重置。白名单路径删除 + 审计 JSON。
                        factoryResetScope.launch {
                            val result = try {
                                FactoryReset.reset(
                                    tier = ResetTier.PreferencesOnly,
                                    deps = AndroidFactoryResetDeps(context),
                                )
                            } catch (e: Exception) {
                                null
                            }
                            factoryResetMessage = result?.message ?: "重置失败，请查看日志"
                        }
                    },
                ) { Text("确认重置", color = if (factoryResetConfirmText == "RESET") TvColors.Danger else TvColors.TextSecondary) }
            },
            dismissButton = {
                TextButton(onClick = { showFactoryResetDialog = false; factoryResetConfirmText = "" }) {
                    Text("取消", color = TvColors.TextSecondary)
                }
            },
        )
    }
    // P0-02：重置结果提示（Toast 一次性）。
    LaunchedEffect(factoryResetMessage) {
        factoryResetMessage?.let { msg ->
            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
            factoryResetMessage = null
        }
    }
    if (showStorageCleanup) {
        StorageCleanupDialog(onDismiss = { showStorageCleanup = false })
    }
}

@Composable
private fun AboutDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    val context = LocalContext.current
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var showOssNotices by remember { mutableStateOf(false) }
    // 方案 A：版本号居中大字做视觉锚点。
    SettingsVersionCard()
    SettingsGroupGap()
    ASection("信息") {
        AValueRow("应用名称", value = "聚合视频")
        SettingsGroupDivider()
        AValueRow("开源协议", value = "GPLv3")
        SettingsGroupDivider()
        AButtonRow(
            title = "开源许可",
            subtitle = "查看全部第三方依赖的许可证与版权声明",
            label = "查看",
            onClick = { showOssNotices = true },
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "隐私政策",
            subtitle = "本地数据处理与网络访问说明",
            label = "查看",
            onClick = { showPrivacyPolicy = true },
        )
    }
    SettingsGroupGap()
    ASection("诊断与更新") {
        AButtonRow(
            title = "导出崩溃日志",
            subtitle = "合并本地崩溃日志并通过系统分享",
            label = "导出",
            onClick = {
                val result = exportCrashLogs(context)
                if (result != null) {
                    android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
        SettingsGroupDivider()
        // #217：当前版本补充版本号（versionCode），便于反馈问题时精确定位构建。
        ARow("检查更新", "当前版本 v${BuildConfig.VERSION_NAME}") {
            if (!state.updateChecking) {
                TextButton(onClick = { actions.checkForAppUpdate(showError = true) }) {
                    Text("检查", color = TvColors.Accent)
                }
            } else {
                Text("检查中…", color = TvColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
        state.updateError?.let { updateError ->
            Text(
                text = updateError,
                color = TvColors.Danger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            )
        }
    }
    SettingsGroupGap()
    OtaCdnStatusSection(actions = actions)
    SettingsGroupGap()
    StartupTimelineSection(actions = actions)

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

// 第 314–315 轮 · OTA 下载线路状态与启动耗时接入「关于」分组
@Composable
private fun OtaCdnStatusSection(actions: TvBoxViewModel) {
    // cdnStatusRows 内部读 SharedPreferences：必须离开组合线程，且不能用 remember 永久缓存健康度。
    var rows by remember { mutableStateOf(emptyList<com.tvbox.app.domain.CdnStatusRow>()) }
    LaunchedEffect(actions) {
        rows = withContext(Dispatchers.IO) { actions.cdnStatusRows() }
    }
    ASection("下载线路状态") {
        if (rows.isEmpty()) {
            ARow("暂无数据", "检查更新后生成")
        } else {
            rows.forEachIndexed { index, row ->
                if (index > 0) SettingsGroupDivider()
                ARow(title = row.label, subtitle = row.status) {
                    if (row.selected) {
                        Text("当前", color = TvColors.Accent, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun StartupTimelineSection(actions: TvBoxViewModel) {
    val total = actions.startupTotalDurationMs
    val phases = actions.startupPhaseDurationsMs
    ASection("启动耗时") {
        AValueRow("启动总耗时", value = total?.let { "到可交互 ${it}ms" } ?: "尚未采集")
        if (phases.isNotEmpty()) {
            SettingsGroupDivider()
            val order = listOf(
                StartupPhase.ProcessStart,
                StartupPhase.ApplicationInit,
                StartupPhase.FirstFrame,
                StartupPhase.Interactive,
                StartupPhase.Idle,
            )
            order.forEachIndexed { index, phase ->
                phases[phase]?.let { ms ->
                    AValueRow(startupPhaseLabel(phase), value = "${ms}ms")
                    if (index < order.size - 1) SettingsGroupDivider()
                }
            }
        }
    }
}

private fun startupPhaseLabel(phase: StartupPhase): String = when (phase) {
    StartupPhase.ProcessStart -> "进程启动"
    StartupPhase.ApplicationInit -> "Application 初始化"
    StartupPhase.FirstFrame -> "首帧"
    StartupPhase.Interactive -> "可交互"
    StartupPhase.Idle -> "空闲"
}


// ─────────────────────────── 方案 A：手机端无图标行原语 ───────────────────────────

/** 小节 = 灰字小节标题 + 圆角卡片；danger=true 时标题变红并使用红框卡。 */
@Composable
private fun ASection(
    header: String,
    danger: Boolean = false,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionHeader(header, danger = danger, modifier = Modifier.padding(horizontal = 4.dp))
        if (danger) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TvColors.Danger.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
                color = TvColors.Surface,
                shape = RoundedCornerShape(16.dp),
            ) {
                Column { content() }
            }
        } else {
            SettingsGroup { content() }
        }
    }
}

/** 基础无图标行：左标题/副标题，右轨 trailing；行高约 46dp。 */
@Composable
private fun ARow(
    title: String,
    subtitle: String = "",
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        trailing()
    }
}

/** 值行：display-only 右轨强调值。 */
@Composable
private fun AValueRow(title: String, subtitle: String = "", value: String) {
    ARow(title = title, subtitle = subtitle) {
        Text(
            text = value,
            color = TvColors.Accent,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** 开关行。 */
@Composable
private fun ASwitchRow(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ARow(title = title, subtitle = subtitle) {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 按钮行：右轨文字按钮；danger=true 红字。 */
@Composable
private fun AButtonRow(
    title: String,
    subtitle: String = "",
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    ARow(title = title, subtitle = subtitle) {
        TextButton(onClick = onClick, enabled = enabled) {
            Text(label, color = if (danger) TvColors.Danger else TvColors.Accent)
        }
    }
}

/** 宽控件独占下行行（编辑器 / PIN / 模板）。 */
@Composable
private fun AStackedRow(
    title: String,
    subtitle: String = "",
    trailing: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ARow(title = title, subtitle = subtitle)
        trailing()
    }
}

/** 文本编辑行：标题行 + 独占下行的 TextValueEditor。 */
@Composable
private fun ATextRow(title: String, subtitle: String, value: String, onSave: (String) -> Unit) {
    AStackedRow(title = title, subtitle = subtitle) {
        TextValueEditor(value = value, onSave = onSave)
    }
}

/**
 * T6-42 少儿锁 PIN 设置行：输入框只保留草稿，保存时立刻哈希，
 * 写进 AppSettings 的永远只有摘要，界面也不回显 PIN。
 */
@Composable
private fun KidsLockPinRow(state: TvBoxUiState, actions: TvBoxViewModel) {
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // PF-5：统一读 kidsLockPinHash（旧 parentalLockPin 迁移前经回退等效可读）。
    val enabled = KidsLockPolicy.isEnabled(state.appSettings.effectiveKidsLockPinHash())
    AStackedRow(
        title = "少儿锁",
        subtitle = if (enabled) "已开启 · 仅保存 PIN 摘要，不保存明文" else "关闭 · 设置 4~6 位数字 PIN 后开启",
        trailing = {
            // M-05：键盘弹起时把本行顶上来，避免「保存 PIN」被输入法遮挡。
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.imePadding(),
            ) {
                TextField(
                    value = draft,
                    onValueChange = { draft = it; error = null },
                    placeholder = { Text("4~6 位数字 PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    // M-05：PIN 应弹数字密码键盘而不是全键盘；Done 收起键盘避免遮挡保存按钮。
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.semantics {
                        // M-11：输入框只播报用途，不念出已输入内容。
                        contentDescription = TvA11y.input("少儿锁 PIN，4~6 位数字")
                    },
                )
                error?.let {
                    Text(it, color = TvColors.Danger, style = MaterialTheme.typography.labelSmall)
                }
                // 保存反馈：此前保存 PIN 无任何可见结果，成功后短暂显示提示。
                var pinSaved by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick = {
                        if (!KidsLockPolicy.isValidPin(draft)) {
                            error = "请输入 4~6 位数字 PIN"
                        } else {
                            val hash = KidsLockPolicy.hashPin(draft)
                            // PF-5：写唯一字段并清空旧 TV 端字段，防止回退复活旧 PIN。
                            actions.updateAppSettings { s -> s.copy(kidsLockPinHash = hash, parentalLockPin = "") }
                            draft = ""
                            error = null
                            pinSaved = true
                        }
                    },
                    ) { Text("保存 PIN", color = TvColors.Accent) }
                    TextButton(
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick = {
                        // PF-5：关闭锁必须连旧字段一起清空，否则回退读取会让旧 TV 端 PIN「复活」。
                        actions.updateAppSettings { s -> s.copy(kidsLockPinHash = "", parentalLockPin = "") }
                        draft = ""
                        error = null
                        pinSaved = false
                    },
                    ) { Text("关闭锁", color = TvColors.TextSecondary) }
                }
                if (pinSaved) {
                    Text("PIN 已保存", color = TvColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                LaunchedEffect(pinSaved) {
                    if (pinSaved) {
                        kotlinx.coroutines.delay(2_000L)
                        pinSaved = false
                    }
                }
            }
        },
    )
}

/** 方案 A 规则③：chips 独占下行（不进右轨），上方标题行带当前值。 */
@Composable
private fun AChipsRow(
    title: String,
    subtitle: String = "",
    value: String,
    chips: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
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
        Box(modifier = Modifier.padding(horizontal = 14.dp)) {
            chips()
        }
    }
}

/** 枚举/字符串/整数档位 chips 行：右轨值自动取 label(selected)。 */
@Composable
private fun <T> AChoiceChipsRow(
    title: String,
    subtitle: String = "",
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    AChipsRow(title = title, subtitle = subtitle, value = label(selected)) {
        ChoiceChips(options = options, selected = selected, label = label, onSelect = onSelect)
    }
}

/** 数量档位 chips 行。 */
@Composable
private fun AQuantityChipsRow(
    title: String,
    subtitle: String,
    value: String,
    setting: QuantitySetting,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    AChipsRow(title = title, subtitle = subtitle, value = value) {
        QuantityChoiceChips(setting = setting, selected = selected, onSelect = onSelect)
    }
}

/** 手势分项 2×N 开关网格（小开关省纵向空间）。 */
private data class AGestureToggle(
    val title: String,
    val checked: Boolean,
    val onChange: (Boolean) -> Unit,
)

@Composable
private fun AGestureGrid(items: List<AGestureToggle>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.chunked(2).forEach { rowItems ->
            Row(modifier = Modifier.fillMaxWidth()) {
                rowItems.forEachIndexed { index, item ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.title,
                            color = TvColors.TextPrimary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = item.checked,
                            onCheckedChange = item.onChange,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    if (index == 0 && rowItems.size == 2) {
                        Spacer(Modifier.width(12.dp))
                    }
                }
            }
        }
    }
}

/** 源管理行（详情页）：3dp 色条 + 标题/摘要 + 右侧管理/导入/同步按钮；未配置时摘要用源色强调。 */
@Composable
private fun ASourceQuickRow(row: SourceQuickRow, actions: TvBoxViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(1.5.dp))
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
                tv = false,
                onClick = { handleSourceQuickAction(actions, row, it) },
            )
        }
    }
}

/** 订阅仓库行（详情页）：健康色点 + 标题/摘要 + 同步/删除；启用状态在摘要体现。 */
@Composable
private fun SubscriptionRepoRowMobile(sub: SubscriptionSource, state: TvBoxUiState, actions: TvBoxViewModel) {
    val isActive = state.appSettings.activeSubscriptionId == sub.id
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
            .heightIn(min = 50.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(8.dp)
                .clip(CircleShape)
                .background(healthColor),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isActive) "★ ${sub.name}" else sub.name,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$enabledText · $healthText · $fetchText",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(
            enabled = sub.url.isNotBlank(),
            onClick = { actions.syncSubscriptionSource(sub.id) },
        ) {
            Text("同步", color = TvColors.Accent)
        }
        TextButton(
            onClick = { actions.deleteSubscriptionSource(sub.id) },
        ) {
            Text("删除", color = TvColors.Danger)
        }
    }
}

// ─────────────────────────── 解析接口（用户自定义 JSON 解析） ───────────────────────────

private val mobileParseJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

private fun parseTypeLabel(type: Int): String = when (type) {
    0 -> "WebView 嗅探"
    1 -> "JSON 接口"
    3 -> "聚合"
    else -> "解析"
}

@Composable
private fun ParseLinesSectionMobile(state: TvBoxUiState, actions: TvBoxViewModel) {
    var showEdit by remember { mutableStateOf(false) }
    ASection("解析接口") {
        val lines = state.appSettings.customParseLines
        if (lines.isEmpty()) {
            ARow(title = "暂无解析接口", subtitle = "通过下方按钮添加 JSON 解析接口，用于兜底无法直接播放的站点")
        } else {
            lines.forEachIndexed { index, line ->
                if (index > 0) SettingsGroupDivider()
                val title = line.name.ifBlank { line.url.ifBlank { "未命名解析" } }
                val desc = buildString {
                    append(parseTypeLabel(line.type))
                    if (line.url.isNotBlank()) append(" · ${line.url}")
                    if (line.flags.isNotEmpty()) append(" · flags=${line.flags.joinToString(",")}")
                }
                ARow(title = title, subtitle = desc) {
                    TextButton(onClick = { actions.deleteCustomParseLine(line.name) }) {
                        Text("删除", color = TvColors.Danger)
                    }
                }
            }
        }
        SettingsGroupDivider()
        AButtonRow(
            title = "添加 / 编辑解析接口",
            subtitle = "粘贴一条或多条 JSON 解析接口（FongMi parses[] 格式）",
            label = "添加",
            onClick = { showEdit = true },
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "恢复默认",
            subtitle = "清空全部自定义解析接口",
            label = "清空",
            danger = true,
            enabled = lines.isNotEmpty(),
            onClick = { actions.clearCustomParseLines() },
        )
    }
    if (showEdit) {
        AddParseLineDialogMobile(actions = actions, onDismiss = { showEdit = false })
    }
}

@Composable
private fun AddParseLineDialogMobile(actions: TvBoxViewModel, onDismiss: () -> Unit) {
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
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    placeholder = { Text("粘贴 JSON") },
                    minLines = 5,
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
                            mobileParseJson.decodeFromString<CustomParseLine>(text)
                        }.getOrElse {
                            try {
                                mobileParseJson.decodeFromString<List<CustomParseLine>>(text)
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

// ─────────────────────────── 通用组件 ───────────────────────────

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = TvColors.Surface,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column { content() }
    }
}

/** 同一分类下拆出的多张卡片之间的间隔（详情页内联使用）。 */
@Composable
private fun SettingsGroupGap() {
    Spacer(Modifier.height(12.dp))
}

/** 画面亮度滑杆行：0=跟随系统，1..100=覆盖百分比。 */
@Composable
private fun BrightnessRow(value: Int, onValueChange: (Int) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "画面亮度",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = if (value == 0) "跟随系统，不覆盖播放器亮度" else "播放时覆盖亮度 $value%",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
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

// ─────────────────────────── 自定义键位绑定编辑器 ───────────────────────────

/**
 * 自定义键位绑定对话框：
 * - 顶部「监听按键」捕获硬件 KeyEvent.keyCode。
 * - 列表逐动作显示当前绑定的全部键码（默认 + 用户自定义），点击行把当前监听到的键码追加到该动作。
 * - 「恢复默认」一键回到 RemoteKeyBindings.Default（清除全部用户自定义）。
 */
@Composable
private fun RemoteKeyBindingEditorDialog(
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
    val keyListener = if (listening) {
        Modifier.onKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) {
                val native = event.nativeKeyEvent
                pendingKey = native.keyCode
                // P1-09：keyCode 相同的两个物理键靠 scanCode 区分（OK / PLAY_PAUSE 同码魔盒）。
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
                    .then(keyListener),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "先点「监听按键」并按下实体遥控键，再点对应动作行把该键追加到动作；点 ✕ 清除该动作的用户自定义键。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "按键码：${pendingKey?.let { "0x%03X".format(it) } ?: "未选择"}" +
                            " · scanCode：${if (pendingScan > 0) "0x%03X".format(pendingScan) else "不支持"}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { listening = true }) {
                        Text(if (listening) "监听中…按任意键" else "监听按键", color = TvColors.Accent)
                    }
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
                    remoteBindingRows(current).forEach { row ->
                        val keys = current.keysFor(row.action)
                        val conflict = row.conflicts.firstOrNull()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val code = pendingKey ?: return@clickable
                                    onAssign(row.action, code)
                                    if (pendingScan > 0) {
                                        onLearn(row.action, pendingDevice, code, pendingScan)
                                    }
                                }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = row.displayName, style = MaterialTheme.typography.bodyMedium)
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
                                TextButton(onClick = { onKeep(row.action, conflict.keyCode) }) {
                                    Text("仅保留", color = TvColors.Danger)
                                }
                            }
                            if (row.hasCustomBinding) {
                                TextButton(onClick = { onClear(row.action) }) {
                                    Text("✕", color = TvColors.TextSecondary)
                                }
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

// ─────────────────────────── 分类定义 ───────────────────────────

private enum class MobileSettingCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val gradientStart: Color,
    val gradientEnd: Color,
) {
    // F-07：渐变取自 SettingCategoryPalette 唯一真源，下标与下列顺序一致。
    General("通用与外观", "设备·主题·更新", Icons.Default.Settings, SettingCategoryPalette.gradientStart(0), SettingCategoryPalette.gradientEnd(0)),
    Playback("播放", "倍速·解码·音频", Icons.Default.PlayArrow, SettingCategoryPalette.gradientStart(1), SettingCategoryPalette.gradientEnd(1)),
    Controls("手势与控制", "手势·按钮·键位", Icons.Default.Build, SettingCategoryPalette.gradientStart(2), SettingCategoryPalette.gradientEnd(2)),
    Search("找片与AI", "AI·语音·脱敏", Icons.Default.Search, SettingCategoryPalette.gradientStart(3), SettingCategoryPalette.gradientEnd(3)),
    Sources("数据源与网络", "视频源·直播源·UA", Icons.AutoMirrored.Filled.List, SettingCategoryPalette.gradientStart(4), SettingCategoryPalette.gradientEnd(4)),
    Live("直播", "平台直播·代理·EPG", Icons.Default.PlayArrow, SettingCategoryPalette.gradientStart(5), SettingCategoryPalette.gradientEnd(5)),
    Data("历史与数据", "历史·备份·清理", Icons.Default.Delete, SettingCategoryPalette.gradientStart(6), SettingCategoryPalette.gradientEnd(6)),
    About("关于", "版本·协议·更新", Icons.Default.Info, SettingCategoryPalette.gradientStart(7), SettingCategoryPalette.gradientEnd(7)),
}
