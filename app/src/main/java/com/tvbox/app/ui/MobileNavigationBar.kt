package com.tvbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.ParentalLock
import com.tvbox.app.domain.effectiveKidsLockPinHash
import com.tvbox.app.ui.components.TvA11y
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.TvColors

/**
 * 手机模式底部导航包装器：首页 / 历史 / 搜索 / 电视 / 直播。
 * 其中“电视”为电视直播（用户自定义 M3U/TXT 源，TvScreen.Live），“直播”为斗鱼/虎牙等平台直播（TvScreen.PlatformLive），
 * 与 TV 端导航命名保持一致。Player / Settings 等页面绕过底部导航直接渲染完整高度。
 */
@Composable
fun MobileNavWrapper(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    content: @Composable (navScreen: MobileNavScreen) -> Unit,
) {
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    val tabs = listOf(
        MobileNavScreen.Home to "首页",
        MobileNavScreen.History to "历史",
        MobileNavScreen.Search to "搜索",
        MobileNavScreen.Live to "电视",
        MobileNavScreen.PlatformLive to "直播",
    )
    val currentTab = when (state.screen) {
        TvScreen.Home, TvScreen.Detail, TvScreen.Favorites -> MobileNavScreen.Home
        TvScreen.History -> MobileNavScreen.History
        TvScreen.Search -> MobileNavScreen.Search
        TvScreen.Live -> MobileNavScreen.Live
        TvScreen.PlatformLive -> MobileNavScreen.PlatformLive
        TvScreen.Player, TvScreen.Settings, TvScreen.Downloads,
        TvScreen.SourceManager, TvScreen.LiveSourceManager, TvScreen.VideoSourceManager,
        -> MobileNavScreen.Home
    }
    var pinGate by remember { mutableStateOf<MobilePinGate?>(null) }
    // 直播沉浸：仅播放页全屏（隐藏顶部栏与底部导航）；手机模式电视直播列表页保持
    // 状态栏 + Tab 导航可见（播放层状态由 MobileLiveScreen 写入 mobileLivePlayerImmersed，
    // 其播放层内部再调 FullscreenWhilePlayingPageVisible 隐藏系统栏）。
    // 平台直播播放页仍走旧的整页沉浸分支。
    val liveImmersive = when (state.screen) {
        TvScreen.Live -> !isMobile || mobileLivePlayerImmersed.value
        TvScreen.PlatformLive -> state.platformLiveDestination == PlatformLiveDestination.Player
        else -> false
    }
    // 播放页、详情页、设置页与源管理页使用整页布局，不显示顶部搜索栏和底部导航。
    val showChrome = !liveImmersive && when (state.screen) {
        TvScreen.Player, TvScreen.Detail, TvScreen.Settings, TvScreen.Downloads,
        TvScreen.SourceManager, TvScreen.LiveSourceManager, TvScreen.VideoSourceManager,
        -> false
        else -> true
    }
    // 手机模式电视直播页自带 52dp 搜索栏（见 MobileLiveScreen），不再叠加公共顶栏；
    // 搜索页自带 64dp 真实搜索框（MobileSearchScreen），公共顶栏那个只是「点不动」的
    // 假入口，叠上去会白吃 56dp 还把键盘顶掉，所以同样排除。
    // 首页也不在此处常驻顶栏：首页把顶栏并入自己的可滚动 header（见 MobileHomeFeed），
    // 否则「状态栏 + 56dp 顶栏 + 引导条 + 两行分类 + 继续观看」全部固定在网格上方，
    // 首屏海报网格同屏只剩 2 行。首页仍单独渲染一个一模一样的顶栏，视觉不变，
    // 但它随内容一起滚出/滚回，不永久挤压网格。
    // currentTab 由 state.screen 1:1 派生（见上方 when），用它在 wrapper 作用域判断当前是否首页，
    // 避免引用 content lambda 的 navScreen 参数（此处不可见）。
    val showTopBar = showChrome &&
        state.screen != TvScreen.Live &&
        state.screen != TvScreen.Search &&
        currentTab != MobileNavScreen.Home
    // LocalTouchMode 由 TvBoxApp 根部按设备模式统一提供，这里不再硬编码 true，
    // 否则手机+外接遥控的焦点语义会与顶层覆盖层不一致。
    val mobileType = LocalMobileTypography.current
    Column(modifier = Modifier.fillMaxSize()) {
            if (showTopBar) {
                MobileTopBar(state = state, actions = actions)
            }
            // 内容区避让输入法：edge-to-edge 下键盘不会自动缩小窗口。
            Box(modifier = Modifier.weight(1f).imePadding()) {
                content(currentTab)
            }
            // 底部导航：放在内容下方，避免遮挡首屏内容。
            if (isMobile && showChrome) {
                NavigationBar(
                    // Material3 的 NavigationBar 自带 windowInsets（含系统导航栏），
                    // 这里只显式声明一次；外面再加 windowInsetsPadding 会重复避让，
                    // 多出一条没有 containerColor 的黑色空条（三键导航机型最明显）。
                    modifier = Modifier.fillMaxWidth()
                        // 最小 56dp：大字号下标签行高增加，固定高度会裁切。
                        .heightIn(min = 56.dp),
                    windowInsets = WindowInsets.navigationBars,
                    tonalElevation = 0.dp,
                    containerColor = TvColors.Surface,
                ) {
                    tabs.forEach { (screen, label) ->
                        val isSelected = screen == currentTab
                        // 「电视」（电视直播）Tab 用强调红，其余用主题强调色。
                        val selectedColor = mobileNavAccent(screen == MobileNavScreen.Live)
                        NavigationBarItem(
                            icon = { NavIcon(screen, isSelected) },
                            label = {
                                Text(
                                    label,
                                    style = mobileType.navLabel,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) selectedColor else TvColors.TextTertiary,
                                    // F-06：大字号（1.36 倍）下强制单行会被裁切，
                                    // 允许两行并省略，配合 56dp 下限容器。
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            selected = isSelected,
                            onClick = {
                                if (!isSelected) {
                                    val gate = when (screen) {
                                        MobileNavScreen.Live -> MobilePinGate.Live
                                        MobileNavScreen.PlatformLive -> MobilePinGate.PlatformLive
                                        else -> null
                                    }
                                    if (gate != null && state.appSettings.parentalLockEnabled) {
                                        pinGate = gate
                                    } else {
                                        actions.navigateToMobileScreen(screen)
                                    }
                                }
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = selectedColor,
                                unselectedIconColor = TvColors.TextTertiary,
                                indicatorColor = Color.Transparent,
                            ),
                            // M-11：底部 Tab 图标无色语义，把「Tab 名 + 是否选中」挂到可点击项上，
                            // 读屏不再只念枚举名或「按钮」。
                            modifier = Modifier.semantics {
                                contentDescription = TvA11y.choice(label, isSelected)
                            },
                        )
                    }
                }
            }
    }
    pinGate?.let { gate ->
        PinPadDialog(
            mode = if (ParentalLock.isConfigured(state.appSettings.effectiveKidsLockPinHash())) {
                PinPadMode.Verify
            } else {
                PinPadMode.Setup
            },
            storedHash = state.appSettings.effectiveKidsLockPinHash(),
            onVerified = {
                pinGate = null
                when (gate) {
                    MobilePinGate.Live -> actions.openLive()
                    MobilePinGate.PlatformLive -> actions.openPlatformLive()
                }
            },
            onPinHashSaved = { hash ->
                actions.updateAppSettings { s ->
                    s.copy(kidsLockPinHash = hash, parentalLockPin = "", parentalLockEnabled = true)
                }
                pinGate = null
            },
            onDismiss = { pinGate = null },
        )
    }
}

private enum class MobilePinGate { Live, PlatformLive }

@Composable
private fun NavIcon(screen: MobileNavScreen, selected: Boolean) {
    val tint = when {
        selected -> mobileNavAccent(screen == MobileNavScreen.Live)
        else -> TvColors.TextTertiary
    }
    val icon = when (screen) {
        MobileNavScreen.Home -> Icons.Filled.Home
        MobileNavScreen.History -> Icons.Filled.DateRange
        MobileNavScreen.Search -> Icons.Filled.Search
        MobileNavScreen.Live -> Icons.Filled.PlayArrow
        MobileNavScreen.PlatformLive -> Icons.Filled.Star
    }
    Icon(
        imageVector = icon,
        // 底部导航项的可见标签已由 NavigationBarItem 的 label 提供；
        // 图标再挂 contentDescription 会让读屏把枚举名（Home/History…）念出来。
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(24.dp),
    )
}

public enum class MobileNavScreen { Home, History, Search, Live, PlatformLive }

/**
 * M-09：底部导航强调色收敛到主题语义 token（不再各存一份 #1ED760/#E50914）。
 * 「电视」Tab 用 Danger 区分「直播」语义，其余用 Accent，切主题时跟随变化。
 */
@Composable
private fun mobileNavAccent(isLive: Boolean): Color =
    if (isLive) TvColors.Danger else TvColors.Accent

private fun TvBoxViewModel.navigateToMobileScreen(screen: MobileNavScreen) {
    when (screen) {
        MobileNavScreen.Home -> openHome()
        MobileNavScreen.History -> openHistory()
        MobileNavScreen.Search -> openSearch()
        MobileNavScreen.Live -> openLive()
        MobileNavScreen.PlatformLive -> openPlatformLive()
    }
}

/**
 * 手机模式顶部栏：左侧视频源下拉切换，右侧搜索入口，最右为设置入口。
 * 首页会把它当作可滚动 header 的第一块复用（[MobileHomeFeed]），
 * 其他标签页仍由 [MobileNavWrapper] 常驻渲染。
 */
@Composable
internal fun MobileTopBar(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    includeStatusBarInset: Boolean = true,
) {
    Surface(
        // 手机模式为 edge-to-edge 布局，顶部栏自己吸收状态栏高度，避免被状态栏遮挡；
        // 首页把顶栏作为滚动 header 时由网格统一避让状态栏，避免滚动后内容穿透。
        modifier = Modifier
            .fillMaxWidth()
            .then(if (includeStatusBarInset) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier),
        color = TvColors.Surface,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 来源下拉占满剩余宽度，搜索框与设置按钮保持固定尺寸；大字号下只做内部省略。
            MobileSourceDropdown(
                state = state,
                actions = actions,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            MobileSearchEntry(
                query = state.searchQuery,
                onOpenSearch = actions::openSearch,
                modifier = Modifier.width(110.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            // 收藏入口已合并进「历史」Tab（历史页顶部 ★收藏 筛选），顶栏不再放 ★ 图标。
            Box(
                // 触摸目标不小于 48dp，避免误触。
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(role = Role.Button) { actions.openSettings() }
                    .semantics(mergeDescendants = true) { contentDescription = "设置" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = null,
                    tint = TvColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun MobileSourceDropdown(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val mobileType = LocalMobileTypography.current
    val lines = state.apiLines
    val currentLine = state.selectedApiLine
    val hasLines = lines.isNotEmpty()
    val shape = RoundedCornerShape(18.dp)
    Box(modifier = modifier) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(shape)
                .clickable(role = Role.Button) {
                    if (hasLines) expanded = true else actions.openVideoSourceManager()
                }
                .semantics(mergeDescendants = true) {
                    contentDescription = if (hasLines) "视频源：${currentLine?.name ?: "未选择"}" else "导入视频源"
                },
            shape = shape,
            color = TvColors.SurfaceRaised,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    tint = TvColors.Success,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = currentLine?.name ?: if (hasLines) "选择源" else "导入源",
                    color = TvColors.TextPrimary,
                    style = mobileType.bodyStrong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = "切换视频源",
                    tint = TvColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 200.dp, max = 320.dp),
            containerColor = TvColors.SurfaceOverlay,
        ) {
            if (lines.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("暂无可切换的视频源", color = TvColors.TextSecondary) },
                    onClick = { expanded = false },
                )
            } else {
                lines.forEach { line ->
                    val selected = line.id == currentLine?.id
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (selected) "✓ ${line.name}" else line.name,
                                color = if (selected) TvColors.Success else TvColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        onClick = {
                            expanded = false
                            actions.updateHomeApiLine(line.id)
                        },
                        // 选中项只靠 ✓ 前缀区分，读屏无法感知；补一条选中状态播报。
                        modifier = Modifier.semantics { stateDescription = if (selected) "已选中" else "未选中" },
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileSearchEntry(
    query: String,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mobileType = LocalMobileTypography.current
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .clickable(role = Role.Button) { onOpenSearch() }
            .semantics(mergeDescendants = true) {
                contentDescription = if (query.isNotBlank()) "搜索：$query" else "搜索"
            },
        shape = shape,
        color = TvColors.SurfaceRaised,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = TvColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (query.isNotBlank()) query else "搜索",
                color = if (query.isNotBlank()) TvColors.TextPrimary else TvColors.TextTertiary,
                style = mobileType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
