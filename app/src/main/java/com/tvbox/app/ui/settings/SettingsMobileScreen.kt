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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowRight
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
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
import com.tvbox.app.domain.GridColumns
import com.tvbox.app.domain.FastSeekSetting
import com.tvbox.app.domain.HistoryPolicy
import com.tvbox.app.domain.KidsLockPolicy
import com.tvbox.app.domain.effectiveKidsLockPinHash
import com.tvbox.app.domain.PLAYER_SPEED_STEPS
import com.tvbox.app.domain.PerSourceTimeout
import com.tvbox.app.domain.PlayerControlLayout
import com.tvbox.app.domain.PlayerEnterOrientation
import com.tvbox.app.domain.VodDanmakuSource
import com.tvbox.app.domain.PlayerSurface
import com.tvbox.app.domain.QuantitySetting
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.domain.StartupPhase
import com.tvbox.app.domain.ThemeAccent
import com.tvbox.app.domain.TvFontScale
import com.tvbox.app.domain.LiveInfoBannerDuration
import com.tvbox.app.domain.HistoryLayout
import com.tvbox.app.domain.UpdateChannel
import com.tvbox.app.domain.VideoScaleMode
import com.tvbox.app.domain.RemoteKeyAction
import com.tvbox.app.domain.RemoteKeyBindings
import com.tvbox.app.domain.keepOnly
import com.tvbox.app.domain.learnKey
import com.tvbox.app.ui.LocalTouchMode
import com.tvbox.app.ui.settings.remote.RemoteProfileDialog
import com.tvbox.app.ui.settings.remote.remoteBindingRows
import com.tvbox.app.ui.EpgReminderSettingsSection
import com.tvbox.app.ui.SleepTimer
import com.tvbox.app.ui.TvBoxUiState
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.components.ChoiceChips
import com.tvbox.app.ui.components.DangerConfirmDialog
import com.tvbox.app.ui.components.GridColumnsStepper
import com.tvbox.app.ui.components.QuantityChoiceChips
import com.tvbox.app.ui.components.currentWindowWidthDp
import com.tvbox.app.ui.components.SettingsGroupDivider
import com.tvbox.app.ui.components.TextValueEditor
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.MobileDimens
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.ui.theme.TvLayout

/**
 * 手机端设置页 —— 订阅优先的分区主页 + 分类详情：
 * 主页顶部是当前订阅主卡（切换/同步/健康/源数），下方是图标快捷入口与按
 * 「内容与源 / 播放与体验 / 系统与数据」分组的分类卡片；点击分类进入详情页，
 * 详情页复用统一分组卡片与行组件，搜索命中后显示定位提示。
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
    var showSubscriptionSwitcher by remember { mutableStateOf(false) }
    var highlightSettingTitle by remember { mutableStateOf<String?>(null) }

    // 网盘登录全屏详情：非空时覆盖整个设置页（WebView 登录）。
    var netdiskLoginFor by remember { mutableStateOf<NetdiskKind?>(null) }
    // 哔哩哔哩账号页（扫码登录）：全屏覆盖。
    var showBilibiliLogin by remember { mutableStateOf(false) }
    // 网盘登录页：由设置主页底部的「网盘登录」入口卡进入。
    var showNetdiskAccounts by remember { mutableStateOf(false) }
    // 订阅仓库独立页：从「数据源与网络 → 订阅仓库」或切换订阅弹层的「管理」进入。
    var showSubscriptionRepo by remember { mutableStateOf(false) }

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

    if (showSubscriptionRepo) {
        SubscriptionRepositoryPageMobile(
            state = state,
            actions = actions,
            onBack = { showSubscriptionRepo = false },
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
            text = "将该分组内全部设置恢复为默认值，确认继续？",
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
        // 网盘登录页优先于分类详情：从主页底部入口进入时 selectedCategory 仍为空。
        val currentCategory = selectedCategory
        if (showNetdiskAccounts) {
            BackHandler { showNetdiskAccounts = false }
            NetdiskAccountsPage(
                state = state,
                onBack = { showNetdiskAccounts = false },
                onOpenNetdisk = { netdiskLoginFor = it },
            )
        } else if (currentCategory == null) {
            MobileSettingsHome(
                state = state,
                actions = actions,
                onOpenCategory = { selectedCategory = it },
                onOpenSearchResult = { entry ->
                    highlightSettingTitle = entry.title
                    selectedCategory = entry.category
                },
                onOpenSubscriptionSwitcher = { showSubscriptionSwitcher = true },
                onOpenRemoteManage = actions::openRemoteManageDialog,
                onOpenBilibiliLogin = { showBilibiliLogin = true },
                onOpenNetdiskAccounts = { showNetdiskAccounts = true },
                onOpenDownloads = { actions.openDownloads() },
            )
        } else {
            BackHandler {
                selectedCategory = null
                highlightSettingTitle = null
            }
            MobileSettingsDetailPage(
                category = currentCategory,
                state = state,
                actions = actions,
                highlightTitle = highlightSettingTitle,
                onClearHighlight = { highlightSettingTitle = null },
                onBack = {
                    selectedCategory = null
                    highlightSettingTitle = null
                },
                onResetCategory = { confirmResetCategory = it },
                onOpenSubscriptionSwitcher = { showSubscriptionSwitcher = true },
                onOpenSubscriptionRepo = { showSubscriptionRepo = true },
                onOpenBilibiliLogin = { showBilibiliLogin = true },
                onOpenNetdiskAccounts = { showNetdiskAccounts = true },
                onClearPlaybackStats = { confirmClearPlaybackStats = true },
                onClearHistory = { confirmClearHistory = true },
            )
        }
    }
    if (showSubscriptionSwitcher) {
        MobileSubscriptionSwitcherSheet(
            state = state,
            actions = actions,
            onDismiss = { showSubscriptionSwitcher = false },
            onOpenRepository = {
                showSubscriptionSwitcher = false
                showSubscriptionRepo = true
            },
        )
    }
}

private val LocalSettingsHighlightTitle = compositionLocalOf<String?> { null }

/** 搜索命中后把目标设置行滚入视口并加一层淡强调底色；未命中时保持原样。 */
@Composable
private fun Modifier.settingsHighlightAnchor(title: String): Modifier {
    val highlightTitle = LocalSettingsHighlightTitle.current
    if (highlightTitle != title) return this
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(highlightTitle) {
        withFrameNanos { }
        runCatching { requester.bringIntoView() }
    }
    return this
        .bringIntoViewRequester(requester)
        .background(TvColors.Accent.copy(alpha = 0.08f))
}

// ─────────────────────────── 分区块式主页：分区卡片流 ───────────────────────────

/** 设置主页（重新设计）：顶部标题 + 搜索 + 当前订阅主卡 + 快捷入口 + 分组分类。 */
@Composable
private fun MobileSettingsHome(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onOpenCategory: (SettingsCategory) -> Unit,
    onOpenSearchResult: (SettingSearchEntry) -> Unit,
    onOpenSubscriptionSwitcher: () -> Unit,
    onOpenRemoteManage: () -> Unit,
    onOpenBilibiliLogin: () -> Unit,
    onOpenNetdiskAccounts: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var showStorageCleanup by remember { mutableStateOf(false) }
    val deviation = settingsDeviationCount(state.appSettings, touchMode = LocalTouchMode.current)
    val results = remember(query) { searchSettingsIndex(query) }
    val biliLoggedIn = com.tvbox.app.domain.BilibiliAuth.isLoggedIn()
    val activeSubscription = state.appSettings.subscriptionSources.firstOrNull {
        it.id == state.appSettings.activeSubscriptionId
    } ?: state.appSettings.subscriptionSources.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 6.dp,
                bottom = 28.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部标题与自定义项统计：作为列表首项随内容滚动（此前固定在列表外，
            // 一屏只能看到 1 张分类卡，用户要求取消这种固定方式）。
            item(key = "settings-header") {
                MobileSettingsHeader(deviation = deviation)
            }
            item(key = "settings-search") {
                SettingsSearchField(query = query, onQueryChange = { query = it })
            }
            if (query.isBlank()) {
                item(key = "settings-subscription-hero") {
                    MobileSubscriptionHeroCard(
                        state = state,
                        onSwitch = onOpenSubscriptionSwitcher,
                        onSync = {
                            activeSubscription?.let { actions.syncSubscriptionSource(it.id) }
                        },
                        onAdd = onOpenSubscriptionSwitcher,
                    )
                }
                item(key = "settings-quick-switch") {
                    MobileQuickSwitchCard(state = state, actions = actions)
                }
                item(key = "settings-quick") {
                    MobileQuickActionGrid(
                        biliLoggedIn = biliLoggedIn,
                        updateChecking = state.updateChecking,
                        onOpenRemoteManage = onOpenRemoteManage,
                        onOpenBilibiliLogin = onOpenBilibiliLogin,
                        onCheckUpdate = {
                            if (!state.updateChecking) actions.checkForAppUpdate(showError = true)
                        },
                        onOpenStorageCleanup = { showStorageCleanup = true },
                        onOpenDownloads = onOpenDownloads,
                    )
                }
                mobileSettingsGroups.forEach { group ->
                    item(key = "settings-group-${group.title}") {
                        MobileSettingsGroupLabel(group.title)
                    }
                    items(
                        items = group.categories,
                        key = { it.name },
                    ) { category ->
                        MobileCategoryCard(
                            category = category,
                            deviation = settingsCategoryDeviationCount(
                                category,
                                state.appSettings,
                                touchMode = LocalTouchMode.current,
                            ),
                            onClick = { onOpenCategory(category) },
                        )
                    }
                    if (group.title == "内容与源") {
                        item(key = "settings-netdisk-entry") {
                            MobileNetdiskEntryCard(
                                netdiskCount = state.appSettings.netdiskAccounts.values.count { it.isNotBlank() },
                                onClick = onOpenNetdiskAccounts,
                            )
                        }
                    }
                }
            } else {
                if (results.isEmpty()) {
                    item(key = "settings-search-empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(TvColors.Surface)
                                .padding(vertical = 28.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "没有找到相关设置",
                                color = TvColors.TextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "换个关键词试试，例如 倍速、跳过、UA、清理",
                                color = TvColors.TextTertiary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                } else {
                    items(
                        items = results,
                        key = { "${it.category.name}:${it.title}" },
                    ) { entry ->
                        SettingSearchResultRow(
                            entry = entry,
                            onClick = {
                                query = ""
                                onOpenSearchResult(entry)
                            },
                        )
                    }
                }
            }
        }
    }
    if (showStorageCleanup) {
        StorageCleanupDialog(onDismiss = { showStorageCleanup = false })
    }
}

/** 主页头部：标题 + 自定义项统计。作为列表首项随内容滚动，不再固定在屏幕顶部。 */
@Composable
private fun MobileSettingsHeader(deviation: Int) {
    val mobileType = LocalMobileTypography.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "设置",
                color = TvColors.TextPrimary,
                style = mobileType.pageTitle,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (deviation > 0) TvColors.Accent.copy(alpha = 0.16f) else TvColors.SurfaceRaised)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (deviation > 0) "$deviation 项已自定义" else "全部默认",
                    color = if (deviation > 0) TvColors.Accent else TvColors.TextSecondary,
                    style = mobileType.caption,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        // 副标题独占整行：此前与右侧统计胶囊挤在同一行，大字号下被压成 3 行。
        Text(
            text = "运行状态、播放偏好与内容源集中管理",
            color = TvColors.TextTertiary,
            style = mobileType.secondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 设置主页底部的「网盘登录」入口卡：与分类卡同构，放在分类列表最后一项。 */
@Composable
private fun MobileNetdiskEntryCard(netdiskCount: Int, onClick: () -> Unit) {
    val mobileType = LocalMobileTypography.current
    val shape = RoundedCornerShape(MobileDimens.CardRadius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(TvColors.Surface)
            .border(1.dp, TvColors.Border.copy(alpha = 0.4f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "网盘登录，已登录 $netdiskCount 个"
            }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF2EE6A6).copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "盘",
                color = Color(0xFF2EE6A6),
                style = mobileType.sectionTitle,
                fontWeight = FontWeight.Bold,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "网盘登录",
                color = TvColors.TextPrimary,
                style = mobileType.cardTitle,
                maxLines = 1,
            )
            Text(
                text = if (netdiskCount > 0) {
                    "$netdiskCount 个网盘已登录 · 夸克 / 阿里 / 百度 / 115 等"
                } else {
                    "未登录 · 夸克 / 阿里 / 百度 / 115 等，登录后支持直链播放"
                },
                color = TvColors.TextSecondary,
                style = mobileType.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = TvColors.TextTertiary,
        )
    }
}

/** 网盘登录页（设置主页底部入口进入）：集中展示各网盘登录状态，点击进入扫码/账号登录。 */
@Composable
private fun NetdiskAccountsPage(
    state: TvBoxUiState,
    onBack: () -> Unit,
    onOpenNetdisk: (NetdiskKind) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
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
                text = "设置",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "netdisk-login-section") {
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
            }
        }
    }
}


/**
 * 订阅仓库独立页：集中管理订阅地址、多订阅合并开关与各订阅的切换/同步/改名/删除，
 * 不再把这些内容挤在「数据源与网络」详情页里。
 */
@Composable
private fun SubscriptionRepositoryPageMobile(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onBack: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    BackHandler { onBack() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = TvColors.TextPrimary,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "订阅仓库",
                    color = TvColors.TextPrimary,
                    style = mobileType.sectionTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "多订阅合并、切换、同步、改名与删除",
                    color = TvColors.TextSecondary,
                    style = mobileType.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.source.importing) {
                item(key = "subrepo-status") {
                    Text(
                        text = state.source.managerMessage?.takeIf { it.isNotBlank() } ?: "正在切换/同步订阅…",
                        color = TvColors.Warning,
                        style = mobileType.secondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TvColors.Warning.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            item(key = "subrepo-address") {
                ASection("订阅地址") {
                    val active = state.appSettings.subscriptionSources.firstOrNull {
                        it.id == state.appSettings.activeSubscriptionId
                    }
                    ARow(
                        title = active?.name?.takeIf { it.isNotBlank() } ?: "未选择订阅",
                        subtitle = active?.url?.takeIf { it.isNotBlank() }
                            ?: "粘贴订阅地址导入后自动设为当前订阅",
                    )
                    SettingsGroupDivider()
                    AStackedRow(
                        title = "添加 / 更换订阅地址",
                        subtitle = "支持 JSON / TVBox 格式与加密订阅；同一地址重复导入不会产生副本",
                        trailing = {
                            TextValueEditor(
                                value = "",
                                onSave = { actions.importSourceConfig(it) },
                            )
                        },
                    )
                }
            }
            item(key = "subrepo-list") {
                ASection("订阅仓库") {
                    val subs = state.appSettings.subscriptionSources
                    if (subs.isEmpty()) {
                        ARow(title = "暂无订阅", subtitle = "通过“视频接口”导入订阅后，可在此逐个管理")
                    } else {
                        ASwitchRow(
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
                            SubscriptionRepoRowMobile(sub = sub, state = state, actions = actions)
                        }
                    }
                    state.source.managerMessage?.takeIf { it.isNotBlank() }?.let { message ->
                        SettingsGroupDivider()
                        ARow(title = "最近操作", subtitle = message)
                    }
                }
            }
        }
    }
}

/** 设置搜索框：圆角、深色底，输入即过滤下方分类与设置项。 */
@Composable
private fun SettingsSearchField(query: String, onQueryChange: (String) -> Unit) {
    val mobileType = LocalMobileTypography.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = {
            Text(
                text = "搜索设置项",
                color = TvColors.TextTertiary,
                style = mobileType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        textStyle = mobileType.body.copy(color = TvColors.TextPrimary),
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = TvColors.TextTertiary,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "清除搜索词",
                        tint = TvColors.TextTertiary,
                    )
                }
            }
        },
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = TvColors.Surface,
            unfocusedContainerColor = TvColors.Surface,
            focusedBorderColor = TvColors.Accent,
            unfocusedBorderColor = TvColors.Border,
            cursorColor = TvColors.Accent,
            focusedTextColor = TvColors.TextPrimary,
            unfocusedTextColor = TvColors.TextPrimary,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 设置搜索结果行：分类图标 + 设置名 + 所属分类，点击进入对应分类。 */
@Composable
private fun SettingSearchResultRow(
    entry: SettingSearchEntry,
    onClick: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    val shape = RoundedCornerShape(MobileDimens.CardRadius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(TvColors.Surface)
            .border(1.dp, TvColors.Border.copy(alpha = 0.4f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${entry.title}，位于${entry.category.title}" }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsCategoryIcon(category = entry.category, size = 36.dp, iconSize = 19.dp, corner = 11.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                color = TvColors.TextPrimary,
                style = mobileType.bodyStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.category.title,
                color = TvColors.TextTertiary,
                style = mobileType.caption,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = TvColors.TextTertiary,
        )
    }
}

/** 分区详情页：顶部返回按钮 + 分类标题，下方复用 MobileSettingsDetailBody 铺该分区全部分组。 */
@Composable
private fun MobileSettingsDetailPage(
    category: MobileSettingCategory,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    highlightTitle: String?,
    onClearHighlight: () -> Unit,
    onBack: () -> Unit,
    onResetCategory: (MobileSettingCategory) -> Unit,
    onOpenSubscriptionSwitcher: () -> Unit,
    onOpenSubscriptionRepo: () -> Unit,
    onOpenBilibiliLogin: () -> Unit,
    onOpenNetdiskAccounts: () -> Unit,
    onClearPlaybackStats: () -> Unit,
    onClearHistory: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    val deviation = settingsCategoryDeviationCount(
        category,
        state.appSettings,
        touchMode = LocalTouchMode.current,
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        // 顶栏：返回 + 分类标题 + 重置本分类入口。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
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
                text = category.title,
                color = TvColors.TextPrimary,
                style = mobileType.sectionTitle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (deviation > 0) {
                Text(
                    text = "重置本分类",
                    color = TvColors.TextSecondary,
                    style = mobileType.chip,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(TvColors.SurfaceRaised)
                        .clickable(role = Role.Button) { onResetCategory(category) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
        MobileSettingsDetailBody(
            category = category,
            state = state,
            actions = actions,
            deviation = deviation,
            highlightTitle = highlightTitle,
            onClearHighlight = onClearHighlight,
            onResetCategory = onResetCategory,
            onOpenSubscriptionSwitcher = onOpenSubscriptionSwitcher,
            onOpenSubscriptionRepo = onOpenSubscriptionRepo,
            onOpenBilibiliLogin = onOpenBilibiliLogin,
            onOpenNetdiskAccounts = onOpenNetdiskAccounts,
            onClearPlaybackStats = onClearPlaybackStats,
            onClearHistory = onClearHistory,
        )
    }
}

@Composable
private fun MobileCategoryCard(
    category: SettingsCategory,
    deviation: Int,
    onClick: () -> Unit,
) {
    // 列表型分类卡：分类渐变图标块 + 标题/摘要 + 自定义项胶囊 + 右侧箭头，信息更清爽。
    val mobileType = LocalMobileTypography.current
    val shape = RoundedCornerShape(MobileDimens.CardRadius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(shape)
            .background(TvColors.Surface)
            .border(1.dp, TvColors.Border.copy(alpha = 0.4f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "${category.title}，${category.subtitle}" +
                    if (deviation > 0) "，$deviation 项已自定义" else ""
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsCategoryIcon(category = category, size = 44.dp, iconSize = 23.dp, corner = 13.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.title,
                color = TvColors.TextPrimary,
                style = mobileType.cardTitle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = category.subtitle,
                color = TvColors.TextSecondary,
                style = mobileType.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (deviation > 0) {
            Text(
                text = "$deviation 项",
                color = category.gradientStart,
                style = mobileType.caption,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(category.gradientStart.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = TvColors.TextTertiary,
        )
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
    deviation: Int,
    highlightTitle: String?,
    onClearHighlight: () -> Unit,
    onClearPlaybackStats: () -> Unit,
    onClearHistory: () -> Unit,
    onResetCategory: (MobileSettingCategory) -> Unit,
    onOpenSubscriptionSwitcher: () -> Unit,
    onOpenSubscriptionRepo: () -> Unit,
    onOpenBilibiliLogin: () -> Unit,
    onOpenNetdiskAccounts: () -> Unit,
) {
    CompositionLocalProvider(LocalSettingsHighlightTitle provides highlightTitle) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 8.dp,
            bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 分类渐变横幅随内容滚动，不再固定在顶部占用首屏高度。
        item(key = "settings-category-banner") {
            SettingsCategoryBanner(
                category = category,
                deviation = deviation,
                compact = true,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        if (highlightTitle != null) {
            item(key = "settings-highlight-banner") {
                MobileSearchHighlightBanner(
                    title = highlightTitle,
                    onClear = onClearHighlight,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
        item {
            when (category) {
                SettingsCategory.Overview -> Unit
                MobileSettingCategory.General -> GeneralDetail(state, actions)
                MobileSettingCategory.Playback -> PlaybackDetail(state, actions)
                MobileSettingCategory.Controls -> ControlsDetail(state, actions)
                MobileSettingCategory.Search -> SearchDetail(state, actions)
                MobileSettingCategory.Sources -> SourcesDetail(
                    state = state,
                    actions = actions,
                    onOpenSubscriptionSwitcher = onOpenSubscriptionSwitcher,
                    onOpenSubscriptionRepo = onOpenSubscriptionRepo,
                    onOpenBilibiliLogin = onOpenBilibiliLogin,
                    onOpenNetdiskAccounts = onOpenNetdiskAccounts,
                )
                MobileSettingCategory.Live -> LiveDetail(state, actions)
                MobileSettingCategory.Data -> DataDetail(state, actions, onClearHistory, onClearPlaybackStats)
                MobileSettingCategory.About -> AboutDetail(state, actions)
            }
        }
    }
    }
}

@Composable
private fun GeneralDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    val detectedMode = DeviceMode.detectFromSystem(LocalContext.current)
    val autoVideoColumns = GridColumns.autoVodColumns(
        touchMode = LocalTouchMode.current,
        screenWidthDp = currentWindowWidthDp(),
        tvPosterMinWidthDp = TvLayout.PosterGridMinWidth.value.toInt(),
    )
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
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "字体缩放",
            subtitle = "全局字号与行高按比例缩放",
            options = TvFontScale.entries,
            selected = state.appSettings.fontScale,
            label = { it.displayName },
            onSelect = actions::updateFontScale,
        )
        SettingsGroupDivider()
        AGridColumnsRow(
            title = "点播封面每行数量",
            subtitle = "默认自动（当前 ${autoVideoColumns} 列）；电视可调 1~${GridColumns.MAX} 列，手机按屏宽上限显示",
            value = state.appSettings.videoGridColumns,
            autoValue = autoVideoColumns,
            setting = QuantitySettings.VideoGridColumns,
            onChange = { v -> actions.updateAppSettings { it.copy(videoGridColumns = GridColumns.clampConfigured(v)) } },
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
        SettingsGroupDivider()
        ASwitchRow(
            title = "启动时检查更新",
            subtitle = if (state.appSettings.checkUpdatesOnStartup) "启动后在后台检查一次新版本" else "启动时不检查更新",
            checked = state.appSettings.checkUpdatesOnStartup,
            onCheckedChange = actions::updateStartupUpdateCheck,
        )
    }
    SettingsGroupGap()
    ASection("投屏与连接") {
        ASwitchRow(
            title = "DLNA 接收端",
            subtitle = if (state.appSettings.tvDlnaRendererEnabled) "允许同一局域网内的手机投屏到本机" else "已关闭，不接受局域网 DLNA 投屏",
            checked = state.appSettings.tvDlnaRendererEnabled,
            onCheckedChange = { v -> actions.updateAppSettings { it.copy(tvDlnaRendererEnabled = v) } },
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
    }
}

@Composable
private fun SearchDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    ASection("搜索展示") {
        AQuantityChipsRow(
            title = "搜索热词条数",
            subtitle = quantitySummary(state.appSettings.hotWordCount, QuantitySettings.HotWordCount, unit = " 个"),
            value = "${state.appSettings.hotWordCount} 个",
            setting = QuantitySettings.HotWordCount,
            selected = state.appSettings.hotWordCount,
            onSelect = actions::updateHotWordCount,
        )
        SettingsGroupDivider()
        AQuantityChipsRow(
            title = "拼音联想条数",
            subtitle = quantitySummary(state.appSettings.searchSuggestionCount, QuantitySettings.SearchSuggestionCount, unit = " 条"),
            value = "${state.appSettings.searchSuggestionCount} 条",
            setting = QuantitySettings.SearchSuggestionCount,
            selected = state.appSettings.searchSuggestionCount,
            onSelect = actions::updateSearchSuggestionCount,
        )
        SettingsGroupDivider()
        AQuantityChipsRow(
            title = "豆瓣热播每页条数",
            subtitle = quantitySummary(state.appSettings.doubanHotPageSize, QuantitySettings.DoubanHotPageSize, unit = " 条"),
            value = "${state.appSettings.doubanHotPageSize} 条",
            setting = QuantitySettings.DoubanHotPageSize,
            selected = state.appSettings.doubanHotPageSize,
            onSelect = actions::updateDoubanHotPageSize,
        )
        SettingsGroupDivider()
        AQuantityChipsRow(
            title = "豆瓣回退源数",
            subtitle = quantitySummary(state.appSettings.doubanHotFallbackLines, QuantitySettings.DoubanHotFallbackLines, unit = " 条"),
            value = "${state.appSettings.doubanHotFallbackLines} 条",
            setting = QuantitySettings.DoubanHotFallbackLines,
            selected = state.appSettings.doubanHotFallbackLines,
            onSelect = actions::updateDoubanHotFallbackLines,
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
        AButtonRow(
            title = "刷新搜索热词",
            subtitle = "立即重新拉取热词榜单",
            label = "刷新",
            onClick = actions::refreshSearchHotWords,
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "打开搜索页",
            subtitle = "前往搜索页验证热词、联想与结果展示",
            label = "进入",
            onClick = actions::openSearch,
        )
    }
}

@Composable
private fun PlaybackDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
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
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "跳过片头",
            subtitle = if (state.appSettings.introSkipSeconds <= 0) "不跳过；开启后自动跳过每集片头" else "自动跳过每集开头 ${state.appSettings.introSkipSeconds} 秒",
            options = listOf(0, 30, 60, 90, 120, 180),
            selected = state.appSettings.introSkipSeconds,
            label = { if (it <= 0) "关闭" else "${it}s" },
            onSelect = actions::updateIntroSkipSeconds,
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "跳过片尾",
            subtitle = if (state.appSettings.outroSkipSeconds <= 0) "不跳过；开启后自动跳过每集片尾" else "自动跳过每集结尾 ${state.appSettings.outroSkipSeconds} 秒",
            options = listOf(0, 30, 60, 90, 120, 180),
            selected = state.appSettings.outroSkipSeconds,
            label = { if (it <= 0) "关闭" else "${it}s" },
            onSelect = actions::updateOutroSkipSeconds,
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "剧集倒序",
            subtitle = if (state.appSettings.episodeSortReverse) "剧集列表从最后一集排到第一集" else "按正序排列剧集",
            checked = state.appSettings.episodeSortReverse,
            onCheckedChange = { actions.toggleEpisodeSortReverse() },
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
        ATextRow(
            title = "硬解设备白名单",
            subtitle = "逗号分隔的 Build.MODEL 前缀；仅「优先硬解」策略下生效，留空表示不限制",
            value = state.appSettings.decoderDeviceWhitelist,
            onSave = actions::updateDecoderDeviceWhitelist,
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
        SettingsGroupDivider()
        ASwitchRow(
            title = "播放器详细日志",
            subtitle = if (state.appSettings.playerLogEnabled) "记录解码/缓冲/换源等详细播放日志，便于排查问题" else "已关闭，仅保留常规日志",
            checked = state.appSettings.playerLogEnabled,
            onCheckedChange = actions::updatePlayerLogEnabled,
        )
    }
    SettingsGroupGap()
    ASection("画面与音频") {
        AChoiceChipsRow(
            title = "进入播放器方向",
            subtitle = state.appSettings.playerEnterOrientation.description,
            options = PlayerEnterOrientation.entries,
            selected = state.appSettings.playerEnterOrientation,
            label = { it.displayName },
            onSelect = actions::updatePlayerEnterOrientation,
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "点播弹幕源",
            subtitle = state.appSettings.vodDanmakuSource.description,
            options = VodDanmakuSource.entries,
            selected = state.appSettings.vodDanmakuSource,
            label = { it.displayName },
            onSelect = actions::updateVodDanmakuSource,
        )
        SettingsGroupDivider()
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
    onOpenSubscriptionSwitcher: () -> Unit = {},
    onOpenSubscriptionRepo: () -> Unit = {},
    onOpenBilibiliLogin: () -> Unit = {},
    onOpenNetdiskAccounts: () -> Unit = {},
) {
    // 订阅地址前置（对齐 FongMi「配置」入口的用法）：换地址、看当前订阅是最高频操作；
    // 多订阅列表与合并开关已独立到「订阅仓库」页，避免本页过长。
    ASection("订阅地址") {
        val active = state.appSettings.subscriptionSources.firstOrNull {
            it.id == state.appSettings.activeSubscriptionId
        }
        ARow(
            title = active?.name?.takeIf { it.isNotBlank() } ?: "未选择订阅",
            subtitle = active?.url?.takeIf { it.isNotBlank() }
                ?: "粘贴订阅地址导入后自动设为当前订阅",
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "切换当前订阅",
            subtitle = if (state.appSettings.subscriptionSources.size > 1) {
                "共 ${state.appSettings.subscriptionSources.size} 个订阅，点此快速切换"
            } else {
                "查看订阅列表、同步或添加新订阅"
            },
            label = "切换",
            onClick = onOpenSubscriptionSwitcher,
        )
        SettingsGroupDivider()
        AStackedRow(
            title = "添加 / 更换订阅地址",
            subtitle = "支持 JSON / TVBox 格式与加密订阅；同一地址重复导入不会产生副本",
            trailing = {
                TextValueEditor(
                    value = "",
                    onSave = { actions.importSourceConfig(it) },
                )
            },
        )
    }
    SettingsGroupGap()
    ASection("订阅仓库") {
        val subs = state.appSettings.subscriptionSources
        AButtonRow(
            title = "管理订阅仓库",
            subtitle = if (subs.isEmpty()) {
                "暂无订阅，导入订阅地址后可在此管理"
            } else {
                "共 ${subs.size} 个订阅 · 多订阅合并、切换、同步、改名与删除"
            },
            label = "管理",
            onClick = onOpenSubscriptionRepo,
        )
        state.source.managerMessage?.takeIf { it.isNotBlank() }?.let { message ->
            SettingsGroupDivider()
            ARow(title = "最近操作", subtitle = message)
        }
    }
    SettingsGroupGap()
    // 网盘登录已独立成设置主页底部的入口（NetdiskAccountsPage），这里只保留 B 站账号登录。
    ASection("账号登录") {
        val biliLoggedIn = com.tvbox.app.domain.BilibiliAuth.isLoggedIn()
        AButtonRow(
            title = "哔哩哔哩登录",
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
                "视频接口默认 ${com.tvbox.app.domain.UserAgentSetting.Default}；订阅拉取留空时用 OkHttp 标识（兼容饭太硬等按 UA 分流的发布页）；地址可追加 |User-Agent=参数 按源覆盖"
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
        AButtonRow(
            title = "逐站可用性巡检",
            subtitle = state.source.auditSummary
                ?: "逐个源走「首页 → 详情 → 取流」，定位到底哪一环不可播",
            label = if (state.source.auditRunning) "巡检中…" else "开始巡检",
            onClick = actions::runPlayabilityAudit,
        )
        SettingsGroupDivider()
        AButtonRow(
            title = "分类巡检（电影分类）",
            subtitle = "强制走「电影分类 → 详情 → 取流」，跳过网盘/音乐/直播；报告写到 App 文件目录",
            label = if (state.source.auditRunning) "巡检中…" else "开始",
            onClick = actions::runCategoryAudit,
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
    // 网盘登录主入口在设置主页底部；这里保留一条末尾快捷入口，
    // 让「设置搜索 → 网盘」仍能落到具体操作，而不是打开一个没有网盘项的页面。
    SettingsGroupGap()
    ASection("网盘") {
        AButtonRow(
            title = "网盘登录",
            subtitle = "夸克 / 阿里 / 百度 / 115 等；设置主页底部也有入口",
            label = "打开",
            onClick = onOpenNetdiskAccounts,
        )
    }
    SettingsGroupGap()
    ASection("网络诊断") {
        val overrides = com.tvbox.app.data.network.SubscriptionNetworkOverrides
        val hostLines = overrides.currentHostLines().size
        val proxies = overrides.currentCatvodProxies().size
        val dohTemplates = overrides.currentDohTemplates().size
        val headerRules = overrides.currentHeaderRuleCount()
        val rules = overrides.currentRules().size
        val parses = overrides.currentParses().size
        ARow(
            "DNS over HTTPS",
            when (state.appSettings.dohMode) {
                "system" -> "系统 DNS · 订阅模板 $dohTemplates 条（已忽略）"
                "prefer" -> "优先 DoH · 订阅模板 $dohTemplates 条"
                else -> "跟随订阅 · 订阅模板 $dohTemplates 条"
            },
        )
        SettingsGroupDivider()
        ARow("Hosts 覆盖", if (hostLines == 0) "未配置" else "$hostLines 条 · 主网络与爬虫网络同时生效")
        SettingsGroupDivider()
        ARow("代理规则", if (proxies == 0) "未配置" else "$proxies 条 · 按 host 生效")
        SettingsGroupDivider()
        ARow("请求头规则", if (headerRules == 0) "未配置" else "$headerRules 条")
        SettingsGroupDivider()
        ARow("嗅探规则 / 解析接口", "$rules 条 / $parses 个")
    }
}

@Composable
private fun LiveDetail(state: TvBoxUiState, actions: TvBoxViewModel) {
    val autoLiveColumns = GridColumns.autoPlatformLiveColumns(
        touchMode = LocalTouchMode.current,
        screenWidthDp = currentWindowWidthDp(),
        tvColumns = TvLayout.PlatformLiveColumns,
    )
    ASection("平台直播") {
        AGridColumnsRow(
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
    SettingsGroupGap()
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
        AChoiceChipsRow(
            title = "EPG 节目条数",
            subtitle = "电视直播频道浮层节目单展示的后续条数",
            options = QuantitySettings.EpgCardRows.choices,
            selected = state.appSettings.epgCardRows,
            label = { "$it 条" },
            onSelect = { v -> actions.updateAppSettings { it.copy(epgCardRows = QuantitySettings.EpgCardRows.clamp(v)) } },
        )
    }
    SettingsGroupGap()
    ASection("直播播放") {
        AChoiceChipsRow(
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
        AChoiceChipsRow(
            title = "DNS over HTTPS",
            subtitle = "跟随订阅按 doh 段启用（系统失败才问 DoH）；系统档不向第三方解析器发请求",
            options = listOf("subscription", "system", "prefer"),
            selected = state.appSettings.dohMode,
            label = { when (it) { "system" -> "系统"; "prefer" -> "优先 DoH"; else -> "跟随订阅" } },
            onSelect = { v -> actions.updateAppSettings { it.copy(dohMode = v) } },
        )
        SettingsGroupDivider()
        KidsLockPinRow(state, actions)
    }
}
@Composable
private fun DataDetail(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClearHistory: () -> Unit,
    onClearPlaybackStats: () -> Unit,
) {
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
            title = "观看历史保留",
            subtitle = "到期自动清理观看记录",
            options = listOf(0, 1, 7, 30, 90, 365),
            selected = state.appSettings.watchHistoryTtlDays,
            label = { searchHistoryTtlSummary(it) },
            onSelect = actions::updateWatchHistoryTtlDays,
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
        SettingsGroupDivider()
        ASwitchRow(
            title = "首页继续观看",
            subtitle = if (state.appSettings.homeContinueWatchingEnabled) "首页显示继续观看入口" else "首页不显示继续观看",
            checked = state.appSettings.homeContinueWatchingEnabled,
            onCheckedChange = actions::updateHomeContinueWatching,
        )
        SettingsGroupDivider()
        AChoiceChipsRow(
            title = "历史布局",
            subtitle = "仅影响手机端历史页的封面展示密度",
            options = HistoryLayout.entries,
            selected = state.appSettings.historyLayout,
            label = { it.displayName },
            onSelect = actions::updateHistoryLayout,
        )
        SettingsGroupDivider()
        ASwitchRow(
            title = "封面更新角标",
            subtitle = if (state.appSettings.historyCoverBadgeEnabled) "有更新集数时在历史封面显示角标" else "历史封面不显示更新角标",
            checked = state.appSettings.historyCoverBadgeEnabled,
            onCheckedChange = actions::updateHistoryCoverBadgeEnabled,
        )
        SettingsGroupDivider()
        ASwitchRow(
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
    // 节目预约提醒：提前量、当前频道下一档快捷预约、已预约列表管理（与 TV 端共用组件）。
    ASection("节目提醒") {
        EpgReminderSettingsSection(state = state, actions = actions)
    }
    SettingsGroupGap()
    // P0-S4：危险操作显式可达——重置全部偏好（长按 + 输入 RESET 双因子确认）。
    ASection("危险操作", danger = true) {
        ARow(
            title = "清空线路统计",
            subtitle = "清除自动换线健康度统计，不影响观看历史",
        ) {
            TextButton(onClick = onClearPlaybackStats) { Text("清空", color = TvColors.Danger) }
        }
        SettingsGroupDivider()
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
                    .semantics { contentDescription = "重置全部偏好" }
                    .clickable(role = Role.Button) { showFactoryResetDialog = true }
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
                                withContext(Dispatchers.IO) {
                                    FactoryReset.reset(
                                        tier = ResetTier.PreferencesOnly,
                                        deps = AndroidFactoryResetDeps(context),
                                    )
                                }
                            } catch (e: Exception) {
                                null
                            }
                            factoryResetMessage = result?.message ?: "重置失败，请查看日志"
                            actions.reloadSettingsAfterFactoryReset()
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
    val exportScope = rememberCoroutineScope()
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
                exportScope.launch {
                    val result = exportCrashLogs(context)
                    if (result != null) {
                        android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_SHORT).show()
                    }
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
        Row(
            modifier = Modifier
                .settingsHighlightAnchor(header)
                .padding(horizontal = 4.dp),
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
        SettingsGroup(danger = danger) { content() }
    }
}

/** 基础无图标行：左标题/副标题，右轨 trailing；行高约 56dp。 */
@Composable
private fun ARow(
    title: String,
    subtitle: String = "",
    trailing: @Composable () -> Unit = {},
) {
    val mobileType = LocalMobileTypography.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .settingsHighlightAnchor(title)
            .heightIn(min = 52.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                style = mobileType.bodyStrong,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = TvColors.TextSecondary,
                    style = mobileType.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** 值行：display-only 右轨强调值（胶囊背景）。 */
@Composable
private fun AValueRow(title: String, subtitle: String = "", value: String) {
    val mobileType = LocalMobileTypography.current
    ARow(title = title, subtitle = subtitle) {
        Text(
            text = value,
            color = TvColors.Accent,
            style = mobileType.chip,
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
private fun ASwitchRow(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ARow(title = title, subtitle = subtitle) {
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

/** 按钮行：右轨胶囊按钮；danger=true 红字。 */
@Composable
private fun AButtonRow(
    title: String,
    subtitle: String = "",
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    val tint = if (danger) TvColors.Danger else TvColors.Accent
    ARow(title = title, subtitle = subtitle) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = if (enabled) 0.16f else 0.06f))
                .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
                .semantics { contentDescription = label }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (enabled) tint else tint.copy(alpha = 0.4f),
                style = mobileType.chip,
                fontWeight = FontWeight.SemiBold,
            )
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
    val mobileType = LocalMobileTypography.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsHighlightAnchor(title)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                style = mobileType.bodyStrong,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = TvColors.TextSecondary,
                    style = mobileType.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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
    val enabled = state.appSettings.parentalLockEnabled &&
        KidsLockPolicy.isValidStoredHash(state.appSettings.effectiveKidsLockPinHash())
    AStackedRow(
        title = "少儿锁",
        subtitle = if (enabled) "已开启 · 遥控 4/5（电视直播/平台直播）入口需 PIN，仅保存 PIN 摘要" else "关闭 · 设置 4 位数字 PIN 后开启，开启后遥控 4/5 入口需 PIN",
        trailing = {
            // M-05：键盘弹起时把本行顶上来，避免「保存 PIN」被输入法遮挡。
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.imePadding(),
            ) {
                TextField(
                    value = draft,
                    onValueChange = { draft = it; error = null },
                    placeholder = { Text("4 位数字 PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    // M-05：PIN 应弹数字密码键盘而不是全键盘；Done 收起键盘避免遮挡保存按钮。
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.semantics {
                        // M-11：输入框只播报用途，不念出已输入内容。
                        contentDescription = TvA11y.input("少儿锁 PIN，4 位数字")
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
                            error = "请输入 4 位数字 PIN"
                        } else {
                            val hash = KidsLockPolicy.hashPin(draft)
                            // PF-5：写唯一字段并清空旧 TV 端字段，防止回退复活旧 PIN。
                            actions.updateAppSettings { s -> s.copy(kidsLockPinHash = hash, parentalLockPin = "", parentalLockEnabled = true) }
                            draft = ""
                            error = null
                            pinSaved = true
                        }
                    },
                    ) { Text("保存 PIN", color = TvColors.Accent) }
                    TextButton(
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick = {
                        // 与 TV 端开关语义一致：关闭只停用，保留摘要以便再次开启时无需重设 PIN。
                        actions.updateAppSettings { s -> s.copy(parentalLockPin = "", parentalLockEnabled = false) }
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
            .settingsHighlightAnchor(title)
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

/** 网格列数自由调节行：默认自动，手动可逐列调整。 */
@Composable
private fun AGridColumnsRow(
    title: String,
    subtitle: String,
    value: Int,
    autoValue: Int,
    setting: QuantitySetting,
    onChange: (Int) -> Unit,
) {
    AChipsRow(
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
            .settingsHighlightAnchor(row.title)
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

/** 订阅仓库行（详情页）：健康色点 + 标题/摘要 + 主切换按钮 + 更多菜单，窄屏不再挤四个按钮。 */
@Composable
private fun SubscriptionRepoRowMobile(sub: SubscriptionSource, state: TvBoxUiState, actions: TvBoxViewModel) {
    val isActive = state.appSettings.activeSubscriptionId == sub.id
    val busy = state.source.importing
    var renameOpen by remember(sub.id) { mutableStateOf(false) }
    var menuOpen by remember(sub.id) { mutableStateOf(false) }
    var deleteConfirm by remember(sub.id) { mutableStateOf(false) }
    val healthText = subscriptionHealthLabel(sub.healthState)
    val healthColor = subscriptionHealthColor(sub.healthState)
    val fetchText = if (sub.lastFetchedAtMs > 0L) {
        "上次同步 ${java.text.DateFormat.getDateTimeInstance().format(sub.lastFetchedAtMs)}"
    } else {
        "尚未同步"
    }
    val enabledText = if (sub.enabled) "已启用" else "已禁用"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(healthColor),
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = sub.name,
                        color = TvColors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isActive) {
                        Text(
                            text = "当前",
                            color = TvColors.Accent,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(TvColors.Accent.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Text(
                    text = "$enabledText · $healthText · $fetchText",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                TextButton(onClick = { menuOpen = true }) {
                    Text("更多", color = TvColors.TextSecondary)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("改名") },
                        enabled = !busy,
                        onClick = {
                            menuOpen = false
                            renameOpen = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (busy) "同步中…" else "同步") },
                        enabled = sub.url.isNotBlank() && !busy,
                        onClick = {
                            menuOpen = false
                            actions.syncSubscriptionSource(sub.id)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = TvColors.Danger) },
                        enabled = !busy,
                        onClick = {
                            menuOpen = false
                            deleteConfirm = true
                        },
                    )
                }
            }
        }
        if (sub.url.isNotBlank()) {
            Text(
                text = sub.url,
                color = TvColors.TextTertiary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(
            enabled = !isActive && !busy,
            onClick = { actions.switchSubscriptionSource(sub.id) },
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (isActive) TvColors.SurfaceRaised else TvColors.Accent.copy(alpha = 0.14f),
                ),
        ) {
            Text(
                text = if (isActive) "当前订阅" else if (busy) "切换中…" else "切换到此订阅",
                color = if (isActive) TvColors.TextTertiary else TvColors.Accent,
                fontWeight = FontWeight.SemiBold,
            )
        }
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
private fun SettingsGroup(
    danger: Boolean = false,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (danger) TvColors.Danger.copy(alpha = 0.5f) else TvColors.Border.copy(alpha = 0.5f),
                shape = RoundedCornerShape(20.dp),
            ),
        color = TvColors.Surface,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column { content() }
    }
}

/** 同一分类下拆出的多张卡片之间的间隔（详情页内联使用）。 */
@Composable
private fun SettingsGroupGap() {
    Spacer(Modifier.height(14.dp))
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

// 手机端与电视端共用 SettingsCategory（见 SettingsCatalog.kt），此处仅保留本文件内的旧短名引用。
private typealias MobileSettingCategory = SettingsCategory
