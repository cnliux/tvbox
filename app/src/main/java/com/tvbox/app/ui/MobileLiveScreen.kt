package com.tvbox.app.ui

import com.tvbox.app.domain.effectiveDecoderStrategy
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.MobileDimens
import com.tvbox.app.ui.theme.TvColors
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.content.res.Configuration
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import com.tvbox.app.data.isLiveFavorite as containsLiveFavorite
import com.tvbox.app.ui.components.ErrorState
import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.domain.LiveChannelLine
import com.tvbox.app.domain.resolveEpgSourceLabel
import com.tvbox.app.domain.PlaybackWatchdog
import com.tvbox.app.domain.LiveInfoBannerDuration
import com.tvbox.app.domain.ParentalLock
import com.tvbox.app.domain.PlaybackFailureKind
import com.tvbox.app.domain.effectiveKidsLockPinHash
import com.tvbox.app.domain.PlayerEnterOrientation
import com.tvbox.app.domain.PlayerSpeedSetting
import com.tvbox.app.domain.PlayerSurface
import com.tvbox.app.domain.LiveLineFallbackReason
import com.tvbox.app.domain.partitionUserAgent
import com.tvbox.app.domain.sanitizedForHttp
import com.tvbox.app.domain.findEpgPrograms
import com.tvbox.app.domain.resolvePortraitVideoScaleMode
import com.tvbox.app.domain.resolveVideoScaleMode
import com.tvbox.app.domain.liveVideoScaleKey
import com.tvbox.app.domain.VideoScaleMode
import com.tvbox.app.domain.probeLiveLineMimeType
import com.tvbox.app.util.formatClock
import com.tvbox.app.util.logSafeUrl
import kotlinx.coroutines.delay

/**
 * 手机模式「电视直播」两层页面：
 * - [MobileLiveScreen] 列表层：竖屏（搜索 + 电视/平台直播 Tab + 分组横滑 + 频道卡片列表），
 *   显示系统状态栏与底部导航（沉浸开关见 [mobileLivePlayerImmersed]，由 MobileNavWrapper 读取）。
 * - 播放层 [MobileLivePlayerScreen]：竖屏 16:9 播放器 + 信息/线路 + EPG 节目单 + 相关频道，
 *   进入即全屏沉浸，支持旋转/按钮切换横屏全屏（横屏仅播放区铺满）。
 *
 * 电视端仍走 LiveScreen.kt；本文件只在手机模式被调用，内部不再判断 DeviceMode。
 */

// ---- 设计规范配色（严格执行设计稿） ----
// M-09：手机直播页颜色收敛到主题语义 token，切主题时整页跟随变化
// （此前写死 8 个颜色，切主题后本页纹丝不动，与全局观感割裂）。
// 保留原变量名，改为 @Composable getter，31 处调用点无需改动。
private val LiveAccent: Color @Composable get() = TvColors.Danger
private val LiveBackground: Color @Composable get() = TvColors.Background
private val LiveCard: Color @Composable get() = TvColors.Surface
private val LiveDivider: Color @Composable get() = TvColors.Border
private val LiveField: Color @Composable get() = TvColors.SurfaceRaised
private val LiveLogoPlaceholderBg: Color @Composable get() = TvColors.SurfaceOverlay
private val LiveFavoriteGold: Color @Composable get() = TvColors.Warning
private val LiveEpgCurrentBg = Color(0x0AE50914)

private const val MOBILE_LIVE_LOG_TAG = "TVBoxMobileLive"
private const val MOBILE_LIVE_CONNECT_TIMEOUT_MS = 8_000
private const val MOBILE_LIVE_READ_TIMEOUT_MS = 12_000
private const val MOBILE_LIVE_CONTROLS_HIDE_MS = 4_000L
private const val MOBILE_LIVE_EPG_TICK_MS = 30_000L

/** 手势提示（亮度/音量）停留时长。 */
private const val MOBILE_LIVE_GESTURE_PROMPT_MS = 1_200L

/**
 * 播放页沉浸标记：[MobileLiveScreen] 内部切到播放层时置 true，[MobileNavWrapper] 以此决定
 * 是否隐藏顶部栏与底部导航；列表页保持 false（状态栏 + 底部 Tab 可见）。
 */
internal val mobileLivePlayerImmersed = mutableStateOf(false)

@Composable
fun MobileLiveScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onOpenPlatformLive: () -> Unit,
) {
    val context = LocalContext.current
    // 非负即进入播放层（哨兵 -1 = 列表层）；具体播放频道始终跟随 state.liveChannelIndex。
    var selectedChannelNumber by rememberSaveable { mutableStateOf(-1) }
    val playerOpen = selectedChannelNumber >= 0 && state.liveChannels.isNotEmpty()

    // 播放层进出同步给底部导航的沉浸开关。
    LaunchedEffect(playerOpen) {
        mobileLivePlayerImmersed.value = playerOpen
    }
    DisposableEffect(Unit) {
        onDispose { mobileLivePlayerImmersed.value = false }
    }

    // ViewModel 侧容错提示统一转 Toast 并消费（替代电视端 LivePrompt）。
    LaunchedEffect(state.liveNotice) {
        val notice = state.liveNotice ?: return@LaunchedEffect
        Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
        actions.consumeLiveNotice()
    }

    // 列表层的返回出口：只在非播放态生效。播放层内部有 PlayerChromeBackHandler
    // （面板 → 控件 → 退出）分层处理 BACK，播放态下必须禁用本层，否则外层 BackHandler
    // 会抢先消费 BACK，导致打开「信息/地址」面板按返回时整层退出、丢失播放现场。
    // 仅在残留数字选台 selection 时消费（重置残留状态）；列表页（selection=-1）
    // 必须放行 BACK 给外层导航，否则返回键在列表页被空消费、无法回上一 Tab/退出。
    BackHandler(enabled = !playerOpen && selectedChannelNumber >= 0) {
        selectedChannelNumber = -1
    }

    val currentChannel = state.liveChannels.getOrNull(state.liveChannelIndex)
    // 列表页筛选状态（搜索/分组/只看收藏）与滚动位置都挂在本层，进出播放层不丢失；
    // 并且必须用 rememberSaveable / rememberLazyListState，才能在切换底部 Tab 后恢复。
    val listFilters = rememberSaveable(saver = MobileLiveFiltersSaver) { MobileLiveListFilters() }
    val listScrollState = rememberLazyListState()
    if (playerOpen && currentChannel != null) {
        MobileLivePlayerScreen(
            state = state,
            actions = actions,
            channel = currentChannel,
            onBack = { selectedChannelNumber = -1 },
            onChannelPicked = { index, number ->
                actions.selectLiveChannel(index)
                selectedChannelNumber = number
            },
        )
    } else {
        MobileLiveListScreen(
            state = state,
            actions = actions,
            filters = listFilters,
            listScrollState = listScrollState,
            onOpenPlatformLive = onOpenPlatformLive,
            onChannelClick = { index ->
                actions.selectLiveChannel(index)
                selectedChannelNumber = state.liveChannels.getOrNull(index)?.number ?: -1
            },
        )
    }
}

// ---------------------------------------------------------------------------
// A. 列表页
// ---------------------------------------------------------------------------

/**
 * #280：直播频道搜索历史。SharedPreferences 持久化 + Compose 内存镜像，
 * 手机端关键词搜索与电视端频道号搜索共用；再次搜索时可一键回填关键词。
 */
internal object LiveChannelSearchHistory {
    private const val PREF_NAME = "live_channel_search_history"
    private const val KEY_KEYWORDS = "keywords"
    const val MAX_ITEMS = 8

    private var preferences: android.content.SharedPreferences? = null
    private val _keywords = mutableStateOf<List<String>>(emptyList())
    val keywords: List<String> get() = _keywords.value

    /** 在任一直播页组合时调用一次，加载上次会话的历史。 */
    fun attach(context: Context) {
        if (preferences != null) return
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        preferences = prefs
        _keywords.value = prefs.getString(KEY_KEYWORDS, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_ITEMS)
    }

    /** 记录一次搜索；大小写不敏感去重，最近的排在前面。 */
    fun record(rawKeyword: String) {
        val keyword = rawKeyword.trim()
        if (keyword.isEmpty()) return
        val updated = (listOf(keyword) + _keywords.value.filterNot { it.equals(keyword, ignoreCase = true) })
            .distinct()
            .take(MAX_ITEMS)
        _keywords.value = updated
        preferences?.edit()?.putString(KEY_KEYWORDS, updated.joinToString("\n"))?.apply()
    }

    fun clear() {
        _keywords.value = emptyList()
        preferences?.edit()?.remove(KEY_KEYWORDS)?.apply()
    }
}

/** 列表页筛选状态容器：由 [MobileLiveScreen] 持有，避免进入播放层后丢失。 */
private class MobileLiveListFilters {
    val query = mutableStateOf("")
    val selectedGroup = mutableStateOf<String?>(null) // null = 全部
    val favoritesOnly = mutableStateOf(false)
    // #281：分组折叠状态（只做 UI 过滤，不改频道数据源）。
    val collapsedGroups = mutableStateOf<Set<String>>(emptySet())
}

/**
 * 让筛选状态活过「切底部 Tab」：SaveableStateHolder 只保存 rememberSaveable 的数据，
 * 普通 remember 在页面移出组合（Home ↔ 电视）时就被丢弃，回来时关键词/分组/只看收藏全归零。
 */
private val MobileLiveFiltersSaver = listSaver<MobileLiveListFilters, String>(
    save = {
        // #281：折叠分组以逗号连接持久化，切底部 Tab 后仍保持折叠态。
        listOf(
            it.query.value,
            it.selectedGroup.value ?: "",
            it.favoritesOnly.value.toString(),
            it.collapsedGroups.value.joinToString("\u001F"),
        )
    },
    restore = {
        MobileLiveListFilters().apply {
            query.value = it.getOrNull(0).orEmpty()
            selectedGroup.value = it.getOrNull(1)?.ifBlank { null }
            favoritesOnly.value = it.getOrNull(2).toBoolean()
            collapsedGroups.value = it.getOrNull(3).orEmpty()
                .split('\u001F')
                .filter { name -> name.isNotBlank() }
                .toSet()
        }
    },
)

@Composable
private fun MobileLiveListScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    filters: MobileLiveListFilters,
    listScrollState: LazyListState,
    onOpenPlatformLive: () -> Unit,
    onChannelClick: (Int) -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    // 筛选状态由上层持有：进入播放层时本组合被移除，若留在本层会随重组一起丢失。
    var query by filters.query
    var selectedGroup by filters.selectedGroup // null = 全部
    var favoritesOnly by filters.favoritesOnly
    var collapsedGroups by filters.collapsedGroups
    var showPlatformLivePin by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // #280：搜索停顿后记录关键词；再次搜索可直接点选历史词回填。
    LiveChannelSearchHistory.attach(context)
    LaunchedEffect(query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) return@LaunchedEffect
        delay(600)
        LiveChannelSearchHistory.record(keyword)
    }
    val channels = state.liveChannels
    val currentPlayingIndex = state.liveChannelIndex
    val groups = remember(channels) {
        listOf("全部") + channels.map { it.groupName }.filter { it != "全部" }.distinct()
    }
    // #281：分组折叠只在 UI 层过滤展示，频道数据源保持不变。
    val groupCollapsed = selectedGroup != null && selectedGroup in collapsedGroups
    val filtered = remember(channels, query, selectedGroup, favoritesOnly, state.liveFavoriteKeys, groupCollapsed) {
        if (groupCollapsed) {
            emptyList()
        } else {
            val keyword = query.trim()
            channels.withIndex().filter { (_, channel) ->
                (selectedGroup == null || channel.groupName == selectedGroup) &&
                    (keyword.isEmpty() || channel.name.contains(keyword, ignoreCase = true)) &&
                    (!favoritesOnly || containsLiveFavorite(state.liveFavoriteKeys, channel.groupName, channel.name))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LiveBackground),
    ) {
        // 1. 顶部搜索栏 56dp（与手机端全局顶栏一致；edge-to-edge 下自行吸收状态栏高度）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(56.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(LiveField)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = "搜索频道",
                                color = Color.White.copy(alpha = 0.6f),
                                style = mobileType.body,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = mobileType.body.copy(color = Color.White),
                            cursorBrush = SolidColor(LiveAccent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { query = "" }
                                .semantics { contentDescription = "清空搜索" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "✕",
                                color = Color.White.copy(alpha = 0.5f),
                                style = mobileType.chip,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            // 收藏筛选开关（点按只显示收藏频道）。
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { favoritesOnly = !favoritesOnly }
                    .semantics {
                        contentDescription = if (favoritesOnly) "取消只看收藏频道" else "只看收藏频道"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "★",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (favoritesOnly) LiveFavoriteGold else Color.White.copy(alpha = 0.6f),
                )
            }
            // 设置入口。
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { actions.openSettings() }
                    .semantics(mergeDescendants = true) { contentDescription = "设置" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // #280：搜索历史快捷回填（仅在关键词为空时展示，避免干扰当前输入）。
        val searchHistory = LiveChannelSearchHistory.keywords
        if (query.isEmpty() && searchHistory.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(searchHistory, key = { it }) { keyword ->
                    Box(
                        modifier = Modifier
                            // M-03：搜索历史 chip 原 36dp，与同页其他 48dp 控件标准不一，统一 48dp。
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiveField)
                            .clickable(role = Role.Button) { query = keyword }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "历史 $keyword",
                            style = mobileType.caption,
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 2. 「电视直播｜平台直播」Tab 行 48dp。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            MobileLiveTabItem(label = "电视直播", selected = true, onClick = {})
            MobileLiveTabItem(
                label = "平台直播",
                selected = false,
                onClick = {
                    if (state.appSettings.parentalLockEnabled) showPlatformLivePin = true else onOpenPlatformLive()
                },
            )
        }

        // 3. 分组横滑（48dp 触摸热区，视觉胶囊仍保持原尺寸）。
        if (channels.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(groups, key = { it }) { group ->
                    val isSelected = (group == "全部" && selectedGroup == null) || group == selectedGroup
                    val isCollapsed = group != "全部" && group in collapsedGroups
                    MobileLiveFilterChip(
                        // #281：▶ 折叠 / ▼ 展开，再次点击已选分组即可切换。
                        text = if (group == "全部") group else "${if (isCollapsed) "▶" else "▼"} $group",
                        selected = isSelected,
                        onClick = {
                            if (group == "全部") {
                                selectedGroup = null
                            } else if (isSelected) {
                                collapsedGroups = if (isCollapsed) collapsedGroups - group else collapsedGroups + group
                            } else {
                                selectedGroup = group
                            }
                        },
                    )
                }
            }
        }

        // 5. 状态区：加载中 / 错误 / 空 / 列表。
        when {
            state.liveLoading && channels.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = LiveAccent, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("正在加载...", color = Color.White.copy(alpha = 0.6f), style = mobileType.secondary)
                }
            }
            state.liveError != null || channels.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                // 加载失败与「没有频道」分开给动作：前者重试有意义，后者应先回设置里添加/恢复直播源。
                val hasError = state.liveError != null
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    Text(
                        text = if (hasError) "直播源加载失败" else "没有可用直播频道",
                        color = Color.White.copy(alpha = 0.9f),
                        style = mobileType.sectionTitle,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (hasError) "请检查网络，或切换其他直播源后重试" else "可在设置中添加或恢复直播源",
                        color = Color.White.copy(alpha = 0.6f),
                        style = mobileType.secondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(LiveAccent)
                            .clickable(role = Role.Button) {
                                if (hasError) actions.refreshLive() else actions.openSettings()
                            }
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (hasError) "重试" else "去设置", color = Color.White, style = mobileType.chip)
                    }
                    if (!hasError) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .clickable(role = Role.Button) { actions.refreshLive() }
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("刷新频道", color = Color.White.copy(alpha = 0.7f), style = mobileType.chip)
                        }
                    }
                }
            }
            filtered.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("📺", style = MaterialTheme.typography.headlineMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    // #281：折叠态给出明确提示，避免误认为分组没有频道。
                    Text(
                        when {
                            groupCollapsed -> "该分组已折叠"
                            query.isNotBlank() -> "没有匹配的频道"
                            favoritesOnly -> "还没有收藏频道"
                            else -> "该分组暂无频道"
                        },
                        color = Color.White.copy(alpha = 0.6f),
                        style = mobileType.body,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        when {
                            groupCollapsed -> "再次点击分组可展开"
                            query.isNotBlank() -> "换个关键词试试"
                            favoritesOnly -> "点击频道星标收藏"
                            else -> "切换其他分组看看"
                        },
                        color = Color.White.copy(alpha = 0.6f),
                        style = mobileType.secondary,
                    )
                }
            }
            else -> LazyColumn(
                state = listScrollState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // S3-19：key 用频道号（频道稳定 id）而非列表下标，EPG 静默替换时不跳焦点。
                itemsIndexed(filtered, key = { _, pair -> pair.value.number }) { _, pair ->
                    val channel = pair.value
                    MobileLiveChannelRow(
                        channel = channel,
                        isPlaying = pair.index == currentPlayingIndex,
                        isFavorite = actions.isLiveFavorite(channel),
                        // S3-19：节目单过期（缓存超 7 天，后台静默重拉中）时节目名带「~」角标。
                        nowTitle = actions.liveEpgNow(channel)?.title?.let { title ->
                            if (actions.liveEpgStale()) "$title~" else title
                        },
                        nextTitle = actions.liveEpgNext(channel)?.title,
                        onClick = { onChannelClick(pair.index) },
                        onToggleFavorite = {
                            val wasFavorite = actions.isLiveFavorite(channel)
                            actions.toggleLiveFavorite(channel)
                            Toast.makeText(
                                context,
                                if (wasFavorite) "已取消收藏" else "已收藏",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
        }
    }
    if (showPlatformLivePin) {
        PinPadDialog(
            mode = if (ParentalLock.isConfigured(state.appSettings.effectiveKidsLockPinHash())) {
                PinPadMode.Verify
            } else {
                PinPadMode.Setup
            },
            storedHash = state.appSettings.effectiveKidsLockPinHash(),
            onVerified = {
                showPlatformLivePin = false
                onOpenPlatformLive()
            },
            onPinHashSaved = { hash ->
                actions.updateAppSettings { s ->
                    s.copy(kidsLockPinHash = hash, parentalLockPin = "", parentalLockEnabled = true)
                }
                showPlatformLivePin = false
            },
            onDismiss = { showPlatformLivePin = false },
        )
    }
}

@Composable
private fun MobileLiveTabItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = !selected, role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (selected) "已选中" else "未选中" },
    ) {
        Text(
            text = label,
            style = mobileType.cardTitle,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.6f),
        )
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .width(20.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) LiveAccent else Color.Transparent),
        )
    }
}

@Composable
private fun MobileLiveFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    // 外层 48dp 触摸热区，内层保持原视觉胶囊高度，避免点到 chip 边缘时落到相邻频道行。
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(MobileDimens.ChipRadius))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (selected) "已选中" else "未选中" }
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = mobileType.chip,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.6f),
            modifier = Modifier
                .clip(RoundedCornerShape(MobileDimens.ChipRadius))
                .background(if (selected) LiveAccent else LiveField)
                .padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun MobileLiveChannelRow(
    channel: LiveChannel,
    isPlaying: Boolean,
    isFavorite: Boolean,
    nowTitle: String?,
    nextTitle: String?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val rowLabel = buildString {
        if (channel.number > 0) append("频道 ").append(channel.number).append("，")
        append(channel.name)
        if (!nowTitle.isNullOrBlank()) append("，正在播 ").append(nowTitle)
        if (!nextTitle.isNullOrBlank()) append("，接下来 ").append(nextTitle)
        if (isPlaying) append("，播放中")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 用最小高度而不是固定高度：频道名/节目名三行文本在放大字号后会超过 64dp，
            // 固定高度会把"接下来…"整行裁掉。
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) LiveField else LiveCard)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
            ) { onClick() }
            .semantics(mergeDescendants = true) { contentDescription = rowLabel }
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(modifier = Modifier.width(4.dp))
        if (channel.number > 0) {
            Text(
                text = channel.number.toString(),
                style = mobileType.caption,
                color = Color.White.copy(alpha = 0.55f),
                textAlign = TextAlign.End,
                modifier = Modifier.width(28.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Box(Modifier.clearAndSetSemantics {}) {
            MobileLiveChannelLogo(logo = channel.logo, name = channel.name, width = 62.dp, height = 44.dp, initialFontSize = 11.sp)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                style = mobileType.bodyStrong,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = nowTitle ?: channel.groupName,
                style = mobileType.secondary,
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!nextTitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "接下来 $nextTitle",
                    style = mobileType.secondary,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.padding(end = 6.dp),
        ) {
            // 收藏星标使用 48dp 触摸热区（视觉 16sp），避免点按边缘时落进整行的频道点击区。
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onToggleFavorite() }
                    .semantics {
                        contentDescription =
                            if (isFavorite) "取消收藏 ${channel.name}" else "收藏 ${channel.name}"
                        stateDescription = if (isFavorite) "已收藏" else "未收藏"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "★",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isFavorite) LiveFavoriteGold else Color.White.copy(alpha = 0.45f),
                )
            }
            if (isPlaying) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "直播中",
                    style = mobileType.caption,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(LiveAccent)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** 竖屏频道列表行：Logo + 频道名/分组 + 当前节目/进度 + 下一档节目 + 收藏星标。 */
@Composable
private fun MobileLivePortraitChannelRow(
    channel: LiveChannel,
    isPlaying: Boolean,
    isFavorite: Boolean,
    nowProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    nowMs: Long,
    epgStale: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    val accent = LiveAccent
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val progress = if (nowProgram != null && nowProgram.stopMs > nowProgram.startMs) {
        ((nowMs - nowProgram.startMs).toFloat() / (nowProgram.stopMs - nowProgram.startMs).toFloat())
            .coerceIn(0f, 1f)
    } else {
        0f
    }
    val rowLabel = buildString {
        if (channel.number > 0) append("频道 ").append(channel.number).append("，")
        append(channel.name)
        if (nowProgram != null) append("，正在播 ").append(nowProgram.title)
        if (nextProgram != null) append("，下一档 ").append(nextProgram.title)
        if (isPlaying) append("，播放中")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                when {
                    isPlaying -> LiveAccent.copy(alpha = 0.12f)
                    pressed -> LiveField
                    else -> LiveCard
                },
            )
            .drawBehind {
                if (isPlaying) {
                    drawRect(color = accent, size = Size(3.dp.toPx(), size.height))
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = rowLabel }
            .padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 1.dp).clearAndSetSemantics {}) {
            MobileLiveChannelLogo(
                logo = channel.logo,
                name = channel.name,
                width = 46.dp,
                height = 32.dp,
                initialFontSize = 9.sp,
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = channel.name,
                    style = mobileType.bodyStrong,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val meta = buildString {
                    if (channel.number > 0) append("频道 ").append(channel.number)
                    if (channel.groupName.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(channel.groupName)
                    }
                }
                if (meta.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = meta,
                        style = mobileType.caption,
                        color = Color.White.copy(alpha = 0.45f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isPlaying) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "● 播放中",
                        style = mobileType.caption,
                        fontWeight = FontWeight.Bold,
                        color = LiveAccent,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            if (nowProgram != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${formatClock(nowProgram.startMs)}–${formatClock(nowProgram.stopMs)}",
                        style = mobileType.caption,
                        fontFamily = FontFamily.Monospace,
                        color = if (isPlaying) LiveAccent else Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (epgStale) "${nowProgram.title}~" else nowProgram.title,
                        style = mobileType.secondary,
                        fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isPlaying) Color.White else Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.12f)),
                ) {
                    if (progress > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(if (isPlaying) LiveAccent else Color(0xFF3A6A8A)),
                        )
                    }
                }
            } else {
                Text(
                    text = "暂无节目单",
                    style = mobileType.caption,
                    color = Color.White.copy(alpha = 0.5f),
                    maxLines = 1,
                )
            }
            if (nextProgram != null) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "下一档 ${formatClock(nextProgram.startMs)} ${nextProgram.title}",
                    style = mobileType.caption,
                    color = Color.White.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) { onToggleFavorite() }
                .semantics {
                    contentDescription =
                        if (isFavorite) "取消收藏 ${channel.name}" else "收藏 ${channel.name}"
                    stateDescription = if (isFavorite) "已收藏" else "未收藏"
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "★",
                style = MaterialTheme.typography.titleMedium,
                color = if (isFavorite) LiveFavoriteGold else Color.White.copy(alpha = 0.35f),
            )
        }
    }
}

/**
 * C. 频道 Logo：底层先画首字占位，logo 非空时叠 Coil AsyncImage；
 * 加载中/失败时 AsyncImage 不绘制内容，占位自然透出（无需 SubcomposeAsyncImage）。
 * 台标为长方形（宽 > 高）。
 */
@Composable
private fun MobileLiveChannelLogo(
    logo: String?,
    name: String,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    initialFontSize: TextUnit = 11.sp,
    stretch: Boolean = false,
) {
    val contentScale = if (stretch) ContentScale.FillBounds else ContentScale.Crop
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(6.dp))
            .background(LiveLogoPlaceholderBg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.take(1).uppercase(),
            fontSize = initialFontSize,
            color = Color.White.copy(alpha = 0.6f),
        )
        if (!logo.isNullOrBlank()) {
            AsyncImage(
                model = logo,
                contentDescription = name,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// B. 播放页
// ---------------------------------------------------------------------------

@OptIn(UnstableApi::class)
@Composable
private fun MobileLivePlayerScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    channel: LiveChannel,
    onBack: () -> Unit,
    onChannelPicked: (index: Int, number: Int) -> Unit,
) {
    KeepScreenOnWhileVisible()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    // 播放页全屏沉浸（隐藏状态栏/导航栏），退出恢复。
    FullscreenWhilePlayingPageVisible(activity)
    // 播放页保持默认方向传感器；退出恢复进入前的方向锁定。
    val initialRequestedOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    // 亮度初值必须在父级快照：播放器画面在横竖屏切换时会离开/重新进入组合，
    // 若在子级 remember，会把「已被竖滑改过的当前亮度」误当成初值，退出后恢复不回原值。
    val initialScreenBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    // 进入方向：默认保持现状（跟随当前/传感器，手机模式通常竖屏）；设置里可选竖屏或横屏。
    val enterOrientation = state.appSettings.playerEnterOrientation
    val entryRequestedOrientation = remember(activity, enterOrientation) {
        when (enterOrientation) {
            PlayerEnterOrientation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            PlayerEnterOrientation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            PlayerEnterOrientation.Default -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(activity, initialRequestedOrientation, entryRequestedOrientation) {
        activity?.requestedOrientation = entryRequestedOrientation
        onDispose { activity?.requestedOrientation = initialRequestedOrientation }
    }

    val session = rememberPlaybackSession()
    val playbackHost = rememberPlaybackHost(
        decoderStrategy = state.appSettings.effectiveDecoderStrategy(),
        audioOutputMode = state.appSettings.audioOutputMode,
    )
    val player = playbackHost.player
    // 直播进度/时长/缓冲：500ms 采样供进度条与 ±10s 按钮使用；直播时长可能未知（C.TIME_UNSET）。
    var livePositionMs by remember { mutableLongStateOf(0L) }
    var liveDurationMs by remember { mutableLongStateOf(0L) }
    var liveBufferedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (true) {
            livePositionMs = player.currentPosition.coerceAtLeast(0L)
            val duration = player.duration
            liveDurationMs = if (duration == C.TIME_UNSET || duration <= 0L) 0L else duration
            liveBufferedMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
            delay(500L)
        }
    }
    val mediaSourceFactory = remember(context) { DefaultMediaSourceFactory(context) }
    // 系统媒体键/耳机线控在应用未获焦时也能控制直播播放。
    rememberPlayerMediaSession(player = player)
    BindPlaybackSession(session, player)
    rememberRemotePlaybackRegistration(
        host = playbackHost,
        control = object : RemotePlaybackRegistry.RemoteControl {
            override fun seekTo(positionMs: Long) {
                if (player.isCurrentMediaItemSeekable) player.seekTo(positionMs)
            }
            override fun setSpeed(speed: Float) = actions.updatePlaybackSpeed(PlayerSpeedSetting.clamp(speed))
            override fun setRepeat(enabled: Boolean) = Unit
        },
        title = channel.name,
        subtitle = "${channel.groupName} · 线路${state.liveLineIndex + 1}/${channel.lines.size}",
        posterUrl = channel.logo.takeIf { it.isNotBlank() },
        speed = state.playerSpeed,
    )
    HardwareDecoderFallbackToast()
    // 解码策略变化会重建播放器：重连当前频道/线路时提示一次。
    var playerBuilt by remember { mutableStateOf(false) }
    // 手机端调试浮层：替代原来的「缓冲档位」按钮，点击后在画面左上角显示播放健康快照。
    // 1s 心跳只为触发重组读取 ExoPlayer 的实时计数，关闭时协程立即结束、不空转。
    var showDebugOverlay by rememberSaveable { mutableStateOf(false) }
    var debugTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(showDebugOverlay) {
        if (!showDebugOverlay) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            debugTick++
        }
    }
    LaunchedEffect(player) {
        if (playerBuilt) {
            Toast.makeText(context, "解码器已切换，正在重连当前线路", Toast.LENGTH_SHORT).show()
        }
        playerBuilt = true
    }

    val channels = state.liveChannels
    // 线路为空时 coerceIn(0, -1) 会抛异常；给出可重试的错误态，而不是闪退/黑屏。
    val lineIndex = state.liveLineIndex.coerceIn(0, channel.lines.lastIndex.coerceAtLeast(0))
    val currentLine = channel.lines.getOrNull(lineIndex)
    if (currentLine == null) {
        ErrorState(
            message = "当前频道没有可播放的线路，请刷新或更换直播源",
            onRetry = actions::refreshLive,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val latestChannel = rememberUpdatedState(channel)
    val latestLineUrl = rememberUpdatedState(currentLine.url)
    val latestChannelLabel = rememberUpdatedState("${channel.groupName}/${channel.name}")
    val liveUserAgent = currentLine.headers.entries
        .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        ?: com.tvbox.app.domain.UserAgentSetting.resolve(state.appSettings.customUserAgent)
    val liveReferer = currentLine.headers.entries
        .firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value

    // 画面比例按频道记忆；未记忆时回退设置里的全局默认值。
    val scaleContentKey = liveVideoScaleKey(channel.groupName, channel.name)
    val videoScaleMode = if (isPortrait) {
        state.appSettings.resolvePortraitVideoScaleMode(scaleContentKey)
    } else {
        state.appSettings.resolveVideoScaleMode(scaleContentKey)
    }
    // 控件显隐统一走共享状态；竖屏常驻、横屏 4 秒后自动收起。手机页恒为触摸模式。
    val chrome = remember { PlayerChromeState(initialVisible = true, touchMode = true) }
    fun seekLiveBy(deltaMs: Long) {
        if (!player.isCurrentMediaItemSeekable) {
            Toast.makeText(context, "当前直播不支持快进/快退", Toast.LENGTH_SHORT).show()
            return
        }
        val duration = player.duration
        val max = if (duration == C.TIME_UNSET || duration <= 0L) Long.MAX_VALUE else duration
        val target = (player.currentPosition + deltaMs).coerceIn(0L, max)
        player.seekTo(target)
        chrome.bump()
        Toast.makeText(
            context,
            if (deltaMs >= 0) "快进 ${deltaMs / 1000} 秒" else "快退 ${-deltaMs / 1000} 秒",
            Toast.LENGTH_SHORT,
        ).show()
    }
    fun seekLiveTo(positionMs: Long) {
        if (!player.isCurrentMediaItemSeekable) {
            Toast.makeText(context, "当前直播不支持快进/快退", Toast.LENGTH_SHORT).show()
            return
        }
        player.seekTo(positionMs.coerceAtLeast(0L))
        chrome.bump()
    }
    // 分层返回：信息/地址面板 → 控件 → 退出播放页。原先只有列表层一个
    // BackHandler(enabled=playerOpen) 直接置 -1，横屏下打开「信息/地址」面板按返回
    // 会整个退出播放层，丢失播放现场；这里与 PlayerScreen / PlatformLive 统一。
    PlayerChromeBackHandler(state = chrome, onExit = onBack, dismissControls = false)
    var showLinePanel by remember { mutableStateOf(false) }
    var showSourcePanel by remember { mutableStateOf(false) }
    var showEpgPanel by remember { mutableStateOf(false) }
    var showChannelPanel by remember { mutableStateOf(false) }
    BackHandler(enabled = showLinePanel || showSourcePanel || showEpgPanel || showChannelPanel) {
        showLinePanel = false
        showSourcePanel = false
        showEpgPanel = false
        showChannelPanel = false
    }
    // 离开播放页（换台/切 Tab/退出）即停线路测速，避免后台继续占用网络并把旧频道的
    // 测速结果写回当前频道（电视端 LiveTvChannelPanel 已做同样处理）。
    DisposableEffect(Unit) {
        onDispose { actions.cancelLiveChannelLineTest() }
    }
    // 线路测速只在用户点击「重新测速」时执行，不在播放页后台轮询。
    // 播放信息只在面板打开时采样，关闭即停。
    val diagnostics = rememberPlayerDiagnostics(player, chrome.panel == PlayerPanel.Info)
    var channelBadgeVisible by remember { mutableStateOf(true) }
    LaunchedEffect(isPortrait) {
        if (isPortrait) {
            // 竖屏频道列表常驻，不再需要「频道管理」浮层；从横屏转回来时收起遗留浮层。
            showChannelPanel = false
            chrome.bump()
        }
    }
    // 按钮文案要看"播放意图"而不是 isPlaying：缓冲/起播阶段 isPlaying 仍为 false，
    // 按 isPlaying 会显示"继续"，此时点一下实际会走暂停分支，语义相反。播放意图由共享宿主快照提供。
    // 所有线路都试过仍不可用：收起原生缓冲环，给出常驻的重试/换台出口。
    var streamBlocked by remember { mutableStateOf(false) }
    var blockedFailureKind by remember { mutableStateOf<PlaybackFailureKind?>(null) }
    val playbackWatchdog = remember { PlaybackWatchdog() }
    // 按线路暂存最近一次「建源 → 首帧」耗时，与线路测速一起帮助判断卡在哪一段。
    var lineFirstFrameMs by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }

    val isFavorite = actions.isLiveFavorite(channel)

    // 投屏（仅手机端）：直播源是直链，电视可直接播放；用 rememberUpdatedState 语义的 lambda
    // 在点击设备时取当前线路地址，换线路后投的是新地址而非进页时的旧地址。
    val castController = rememberCastController(
        onNotice = { text -> Toast.makeText(context, text, Toast.LENGTH_SHORT).show() },
        onCastStopped = { session.play(player) },
    )

    fun toggleFavoriteWithToast() {
        val wasFavorite = actions.isLiveFavorite(channel)
        actions.toggleLiveFavorite(channel)
        Toast.makeText(context, if (wasFavorite) "已取消收藏" else "已收藏", Toast.LENGTH_SHORT).show()
    }

    fun switchLineAfterIssue(reason: LiveLineFallbackReason) {
        if (!session.canPlay) return
        val latest = latestChannel.value
        if (latest.lines.size <= 1 && reason == LiveLineFallbackReason.Error) {
            // 单线频道硬错误：必须先走带退避门控的容错。直接 playNextLiveChannel() 会重置
            // 节流并清空耗尽标记——当直播源里全是单线频道（或只有一个频道）时，会形成
            // 「报错→换台→再报错→再换台」的无限循环（单频道时甚至换回自己），既刷日志
            // 又持续占用解码器，用户永远看不到阻断重试卡片。
            // advanceLiveLineAfterFailure 对单线路会走「线路用尽」分支返回 false，由下方
            // 统一的兜底进入 streamBlocked 阻断态；多线频道仍按原有节流逻辑切换。
            android.util.Log.w(
                MOBILE_LIVE_LOG_TAG,
                "【自动切换】单线频道硬错误，走统一容错门控 channel=${latestChannelLabel.value}",
            )
            if (!actions.advanceLiveLineAfterFailure(reason)) {
                blockedFailureKind = PlaybackFailureKind.SourceFailed
                streamBlocked = true
            }
            return
        }
        android.util.Log.w(
            MOBILE_LIVE_LOG_TAG,
            "【线路容错】reason=$reason channel=${latestChannelLabel.value} url=${logSafeUrl(latestLineUrl.value)}",
        )
        if (!actions.advanceLiveLineAfterFailure(reason)) {
            // 兜底耗尽：不再无限转圈，交给用户选择重试或换台。
            blockedFailureKind = when {
                !playbackWatchdog.hasFirstFrame -> PlaybackFailureKind.FirstFrameTimeout
                reason == LiveLineFallbackReason.Error -> PlaybackFailureKind.SourceFailed
                else -> PlaybackFailureKind.Stalled
            }
            streamBlocked = true
        } else {
            Toast.makeText(context, "主线路异常，已切换备用线路", Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e(
                    MOBILE_LIVE_LOG_TAG,
                    "【播放器错误】code=${error.errorCodeName} channel=${latestChannelLabel.value} url=${logSafeUrl(latestLineUrl.value)}",
                    error,
                )
                switchLineAfterIssue(LiveLineFallbackReason.Error)
            }

            override fun onRenderedFirstFrame() {
                playbackWatchdog.onFirstFrameRendered(System.currentTimeMillis())
                playbackWatchdog.firstFrameElapsedMs?.let { elapsed ->
                    lineFirstFrameMs = lineFirstFrameMs + (latestLineUrl.value to elapsed)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        streamBlocked = false
                        actions.notifyLivePlaybackReady()
                    }
                    Player.STATE_ENDED -> switchLineAfterIssue(LiveLineFallbackReason.Ended)
                    else -> Unit
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
        }
    }

    LaunchedEffect(
        player,
        state.live.channelIndex,
        state.liveLineIndex,
        currentLine.url,
        currentLine.headers.hashCode(),
        state.liveReconnectNonce,
    ) {
        // 不同频道/线路可能共用同一 URL（同地址不同 Referer），只按 URL 比较会漏掉重新取流。
        android.util.Log.d(
            MOBILE_LIVE_LOG_TAG,
            "【切换线路】channel=${channel.name} line=$lineIndex protocol=${currentLine.protocolHint} nonce=${state.liveReconnectNonce}",
        )
        channelBadgeVisible = true
        streamBlocked = false
        blockedFailureKind = null
        playbackWatchdog.onSourceRequested(System.currentTimeMillis())
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(MOBILE_LIVE_CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(MOBILE_LIVE_READ_TIMEOUT_MS)
        val safeHeaders = currentLine.headers.sanitizedForHttp()
        // User-Agent 属受限请求头，必须单独设置，其余走默认请求头。
        // 优先级：线路自带 UA > 用户自定义 UA > 内置默认 UA。
        val (lineUserAgent, _) = safeHeaders.partitionUserAgent()
        httpFactory.setUserAgent(
            lineUserAgent
                ?: com.tvbox.app.domain.UserAgentSetting.resolve(state.appSettings.customUserAgent),
        )
        val otherHeaders = safeHeaders.filter { !it.key.equals("User-Agent", ignoreCase = true) }
        if (otherHeaders.isNotEmpty()) {
            httpFactory.setDefaultRequestProperties(otherHeaders)
        }
        mediaSourceFactory.setDataSourceFactory(httpFactory)
        // 无扩展名地址先探测真实 MIME，避免被当 progressive 流而必然黑屏。
        val mime = probeLiveLineMimeType(currentLine.url, safeHeaders)
        val mediaItem = MediaItem.Builder()
            .setUri(currentLine.url)
            .apply { if (mime.isNotBlank()) setMimeType(mime) }
            .build()
        player.setMediaSource(mediaSourceFactory.createMediaSource(mediaItem))
        player.prepare()
        session.preparePlayback(player)
        delay(LiveInfoBannerDuration.resolve(state.appSettings.liveInfoBannerDurationMs, isTelevision = false))
        channelBadgeVisible = false
    }

    // 共享看门狗：首帧超时与出帧后卡死走同一套判定，可见时才计时。
    val watchdogLifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(player, currentLine.url, watchdogLifecycleOwner) {
        watchdogLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            playbackWatchdog.onPaused()
            while (true) {
                delay(1_000L)
                val now = System.currentTimeMillis()
                val failure = playbackWatchdog.checkFirstFrame(
                    nowMs = now,
                    playWhenReady = player.playWhenReady && !session.interrupted,
                ) ?: playbackWatchdog.onProgressSample(
                    // 缓冲时 isPlaying=false；按播放意图判定才能捕获"出帧后卡死"。
                    isPlaying = player.playWhenReady,
                    positionMs = player.currentPosition,
                    nowMs = now,
                )
                if (failure != null) {
                    android.util.Log.w(
                        MOBILE_LIVE_LOG_TAG,
                        "【看门狗触发】kind=${failure.kind} channel=${latestChannelLabel.value} elapsedMs=${failure.elapsedMs}",
                    )
                    switchLineAfterIssue(LiveLineFallbackReason.Stall)
                }
            }
        }
    }

    // 横屏时控件 4s 自动隐藏（竖屏常驻）；单击画面唤出。
    PlayerChromeAutoHide(
        chrome,
        playing = playbackHost.wantsToPlay && !session.interrupted,
        autoHideMs = MOBILE_LIVE_CONTROLS_HIDE_MS,
        holdVisible = isPortrait,
    )

    val epgNowProgram = actions.liveEpgNow(channel)
    val epgNextProgram = actions.liveEpgNext(channel)
    val epgStale = actions.liveEpgStale()
    val hasEpg = state.live.epgByChannel.isNotEmpty()
    val epgUrl = state.live.epgUsedUrl ?: state.appSettings.epgUrl.takeIf { it.isNotBlank() }
    val epgSourceLabel = epgUrl?.let {
        resolveEpgSourceLabel(
            userConfiguredUrl = state.appSettings.epgUrl,
            bundledUrl = state.live.epgBundledUrl,
            effectiveUrl = it,
            usedUrl = state.live.epgUsedUrl.orEmpty(),
        )
    }

    // 播放器画面 + 遮罩控件：竖屏置于上半屏、横屏铺满，两处复用。
    val playerSurface: @Composable () -> Unit = {
        MobileLivePlayerSurface(
            exoPlayer = player,
            session = session,
            channel = channel,
            currentLine = currentLine,
            resizeMode = videoScaleMode,
            blockedFailureKind = blockedFailureKind,
            channelBadgeVisible = channelBadgeVisible,
            isPortrait = isPortrait,
            streamBlocked = streamBlocked,
            initialScreenBrightness = initialScreenBrightness,
            gestureSettings = state.appSettings,
            onRetryStream = {
                streamBlocked = false
                actions.reconnectLiveLine()
                chrome.bump()
            },
            onNextChannel = {
                streamBlocked = false
                actions.playNextLiveChannel()
            },
            onToggleControls = {
                if (chrome.panel != PlayerPanel.None) {
                    chrome.closePanel()
                } else if (!isPortrait) {
                    chrome.toggle()
                }
            },
            controls = {
                PlayerChrome(
                    state = chrome,
                    data = PlayerChromeData(
                        title = channel.name,
                        subtitle = buildString {
                            append("线路 ${lineIndex + 1}/${channel.lines.size}")
                            if (currentLine.protocolHint.isNotBlank()) {
                                append(" · ${currentLine.protocolHint.uppercase()}")
                            }
                        },
                        positionMs = livePositionMs,
                        durationMs = liveDurationMs,
                        bufferedMs = liveBufferedMs,
                        playing = playbackHost.wantsToPlay && !session.interrupted,
                        resizeMode = videoScaleMode,
                        buffering = playbackHost.isBuffering,
                        playbackInfo = diagnostics?.info,
                        decoderStrategy = state.appSettings.decoderStrategy,
                        decoderFallbackKinds = HardwareDecoderFallbackNotice.kinds,
                        epgNow = epgNowProgram?.title,
                        epgNext = epgNextProgram?.title,
                        epgStale = epgStale,
                        hasEpg = hasEpg,
                        epgUrl = epgUrl,
                        epgSourceLabel = epgSourceLabel,
                        playbackUrls = listOf(
                            PlayerChromeUrl(
                                label = "实际播放地址（播放列表线路）",
                                url = currentLine.url,
                            ),
                        ),
                        playbackUserAgent = liveUserAgent,
                        playbackReferer = liveReferer,
                    ),
                    capabilities = PlayerChromeCapabilities(
                        seek = true,
                        resize = true,
                        favorite = true,
                        favoriteLabel = "★",
                        favoriteSelected = isFavorite,
                        orientation = true,
                        mute = true,
                        settings = true,
                        channel = true,
                        info = true,
                        url = true,
                        cast = true,
                        castLabel = castController.castLabel,
                        castActive = castController.castingDevice != null,
                        // 换线路：竖屏控制栏保留「线路」按钮（直播核心操作）。
                        // 仅在频道有多条线路时显示；点击由 onOpenLinePanel 处理。
                        lines = channel.lines.size > 1,
                        // 横屏保留频道管理浮层；竖屏下半屏常驻频道列表，不再重复入口。
                        channelList = !isPortrait,
                        // 手机端调试按钮：竖屏精简后仍保留，替代原缓冲档位循环按钮。
                        debugActive = showDebugOverlay,
                        onToggleDebug = { showDebugOverlay = !showDebugOverlay; chrome.bump() },
                        // 横屏全屏时没有下方 EPG 区，补一个「节目单」入口打开浮层。
                        actions = buildList {
                            if (actions.liveSourceLabels().size > 2) {
                                add(
                                    PlayerChromeAction("订阅") {
                                        showLinePanel = false
                                        showEpgPanel = false
                                        showChannelPanel = false
                                        showSourcePanel = true
                                        chrome.bump()
                                    },
                                )
                            }
                            if (!isPortrait) {
                                add(
                                    PlayerChromeAction("节目单") {
                                        showLinePanel = false
                                        showSourcePanel = false
                                        showChannelPanel = false
                                        showEpgPanel = true
                                        chrome.bump()
                                    },
                                )
                            }
                        },
                    ),
                    hiddenControls = state.appSettings.playerHiddenControls,
                    hiddenControlsBySurface = state.appSettings.playerHiddenControlsBySurface,
                    surface = PlayerSurface.LiveTv,
                    actions = PlayerChromeActions(
                        onToggle = {
                            // 走 session 记录播放意图：只用 player.pause() 会让策略仍认为用户想播，
                            // 切线路/重连后 preparePlayback 会把用户已暂停的直播重新拉起。
                            if (session.interrupted) {
                                player.seekToDefaultPosition()
                                session.play(player)
                            } else if (player.playWhenReady) {
                                session.pause(player)
                            } else {
                                session.play(player)
                            }
                            chrome.bump()
                        },
                        onSeek = { target -> seekLiveTo(target) },
                        onSeekBy = { delta -> seekLiveBy(delta) },
                        onPrevious = { actions.playPreviousLiveChannel(); chrome.bump() },
                        onNext = { actions.playNextLiveChannel(); chrome.bump() },
                        onOpenLinePanel = {
                            showSourcePanel = false
                            showEpgPanel = false
                            showChannelPanel = false
                            showLinePanel = true
                            chrome.bump()
                        },
                        onOpenChannelPanel = {
                            showLinePanel = false
                            showSourcePanel = false
                            showEpgPanel = false
                            showChannelPanel = true
                            chrome.bump()
                        },
                        onSelectResize = { mode ->
                            actions.updateContentVideoScaleMode(scaleContentKey, mode)
                            chrome.bump()
                        },
                        onFavorite = ::toggleFavoriteWithToast,
                        onOrientation = {
                            activity?.requestedOrientation = if (isPortrait) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            }
                            chrome.bump()
                        },
                        onMute = {
                            // 音量图标 = 静音/恢复；竖屏也可在右半屏上下滑调节。
                            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                            if (am != null) {
                                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                val muted = am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                                am.setStreamVolume(AudioManager.STREAM_MUSIC, if (muted) max / 2 else 0, 0)
                            }
                            chrome.bump()
                        },
                        onSettings = { chrome.openPanel(PlayerPanel.Settings) },
                        onCast = castController::onCastClick,
                        onBack = onBack,
                        onInteraction = { chrome.bump() },
                    ),
                    touch = true,
                    fade = true,
                    bottomSafeInset = !isPortrait,
                )
            },
        )
        // 投屏设备对话框挂在播放页根部：横屏/竖屏两条分支都能显示。
        // 点击设备时取当前线路地址；投屏成功后暂停本机播放，避免双重声音。
        CastDeviceDialog(
            controller = castController,
            castUrl = { currentLine.url },
            castTitle = { "${channel.groupName}/${channel.name}" },
            onCastingStarted = { session.pause(player) },
        )
    }

    // 调试浮层文本：只读现有播放状态，由上面的 1s 心跳触发重组刷新。
    // 普通电视直播没有续流代理，因此这里展示线路/缓冲/解码与看门狗相关指标。
    val debugText = if (showDebugOverlay) buildString {
        appendLine("频道: ${channel.groupName}/${channel.name}")
        appendLine("线路: ${lineIndex + 1}/${channel.lines.size} ${currentLine.protocolHint}")
        appendLine("地址: ${logSafeUrl(currentLine.url)}")
        appendLine("播放: ready=${playbackHost.status.playWhenReady} buffering=${playbackHost.status.isBuffering} 阻塞=$streamBlocked")
        appendLine("缓冲: ${(player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)}ms 位置=${player.currentPosition}ms")
        appendLine("画面: ${player.videoSize.width}x${player.videoSize.height}")
        val counters = player.videoDecoderCounters
        appendLine("解码: render=${counters?.renderedOutputBufferCount ?: -1} drop=${counters?.droppedBufferCount ?: -1}")
        appendLine("策略: ${state.appSettings.decoderStrategy} 回落=${HardwareDecoderFallbackNotice.kinds}")
        appendLine("首帧耗时: ${lineFirstFrameMs[currentLine.url] ?: -1}ms 失败=$blockedFailureKind")
        append("采样: $debugTick")
    } else ""

    val epgPrograms = remember(channel, state.liveEpgByChannel) { actions.liveEpgPrograms(channel) }
    // 每 30s 刷新一次“当前时刻”，驱动当前节目高亮随时间移动。
    var epgNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val epgLifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(epgLifecycleOwner) {
        // 退到后台后不再每 30 秒唤醒刷新节目单；恢复时立即刷新一次，
        // 否则“当前节目”会用后台前的旧时刻，可能指到已播完的节目。
        epgLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            epgNowMs = System.currentTimeMillis()
            while (true) {
                delay(MOBILE_LIVE_EPG_TICK_MS)
                epgNowMs = System.currentTimeMillis()
            }
        }
    }
    val epgRows = state.appSettings.epgCardRows.coerceAtLeast(1)
    val visibleEpgPrograms = remember(epgPrograms, epgNowMs / 60_000L, epgRows) {
        val currentIdx = epgPrograms.indexOfFirst { epgNowMs in it.startMs until it.stopMs }
        if (currentIdx >= 0) {
            epgPrograms.drop(currentIdx).take(epgRows + 1)
        } else {
            epgPrograms.filter { it.stopMs > epgNowMs }.take(epgRows)
        }
    }

    if (!isPortrait) {
        // 横屏全屏：仅播放区铺满（控件 4s 自动隐藏，单击唤出）。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            playerSurface()
            if (showDebugOverlay) {
                MobileLiveDebugOverlay(debugText, Modifier.align(Alignment.TopStart))
            }
            if (showLinePanel) {
                MobileLiveLinePanel(
                    channel = channel,
                    lineIndex = lineIndex,
                    state = state,
                    actions = actions,
                    lineFirstFrameMs = lineFirstFrameMs,
                    onClose = { showLinePanel = false },
                )
            }
            if (showSourcePanel) {
                MobileLiveSourcePanel(
                    state = state,
                    actions = actions,
                    onClose = { showSourcePanel = false },
                )
            }
            if (showEpgPanel) {
                MobileLiveEpgPanel(
                    channel = channel,
                    programs = visibleEpgPrograms,
                    nowMs = epgNowMs,
                    stale = epgStale,
                    state = state,
                    actions = actions,
                    onClose = { showEpgPanel = false },
                )
            }
            if (showChannelPanel) {
                MobileLiveChannelPanel(
                    state = state,
                    actions = actions,
                    currentIndex = state.liveChannelIndex,
                    onClose = { showChannelPanel = false },
                    onChannelPicked = onChannelPicked,
                )
            }
        }
        return
    }

    // 竖屏新版布局：上半屏播放器（50% 高度，画面铺满）+ 下半屏「频道与节目单」列表。
    val groups = remember(channels) {
        channels.map { it.groupName }.filter { it.isNotBlank() }.distinct()
    }
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val filteredChannels = remember(channels, selectedGroup, favoritesOnly, state.liveFavoriteKeys) {
        channels.withIndex().filter { (_, item) ->
            (selectedGroup == null || item.groupName == selectedGroup) &&
                (!favoritesOnly || containsLiveFavorite(state.liveFavoriteKeys, item.groupName, item.name))
        }
    }
    // 列表内每台频道的当前/下一档节目：每 30 秒随 epgNowMs 重算一次，避免每次进度刷新都重复查找。
    val channelEpg = remember(channels, state.liveEpgByChannel, epgNowMs) {
        val epgMap = state.liveEpgByChannel
        channels.map { item ->
            val programs = findEpgPrograms(
                map = epgMap,
                groupName = item.groupName,
                channelName = item.name,
                logoId = item.tvgId,
            )
            val now = programs.firstOrNull { epgNowMs in it.startMs until it.stopMs }
            val next = programs.firstOrNull { it.startMs > epgNowMs }
            now to next
        }
    }
    val channelListState = rememberLazyListState()
    var lastChannelIndex by remember { mutableStateOf(state.liveChannelIndex) }
    // 上一台/下一台/点行换台后，若当前频道被筛选条件隐藏则回到「全部」，确保当前行可见。
    LaunchedEffect(state.liveChannelIndex) {
        if (lastChannelIndex != state.liveChannelIndex) {
            lastChannelIndex = state.liveChannelIndex
            if (filteredChannels.none { it.index == state.liveChannelIndex }) {
                selectedGroup = null
                favoritesOnly = false
            }
        }
    }
    // 当前频道或筛选变化时自动滚到当前行；筛选后无当前行则回到列表顶部。
    LaunchedEffect(state.liveChannelIndex, filteredChannels) {
        val currentPos = filteredChannels.indexOfFirst { it.index == state.liveChannelIndex }
        if (currentPos >= 0) {
            channelListState.scrollToItem(currentPos)
        } else if (selectedGroup != null || favoritesOnly) {
            channelListState.scrollToItem(0)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(LiveBackground),
        ) {
            // 1. 上半屏播放区：固定占 50% 高度，画面铺满。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.5f)
                    .background(Color.Black),
            ) {
                playerSurface()
                if (showDebugOverlay) {
                    MobileLiveDebugOverlay(debugText, Modifier.align(Alignment.TopStart))
                }
            }

            // 2. 下半屏：线路胶囊 + 重新测速。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.5f)
                    .background(LiveBackground),
            ) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // M-06：同 URL 多条不同名线路会 key 冲突；拼 name+url+下标保证唯一。
                    itemsIndexed(
                        channel.lines,
                        key = { idx, line -> "${line.name}#${line.url}#$idx" },
                    ) { index, line ->
                        val isSelected = index == lineIndex
                        val hasResult = state.liveLineLatencies.containsKey(line.url)
                        val latency = state.liveLineLatencies[line.url]
                        // 线路胶囊：48dp 触摸热区包裹，名称下方展示测速状态与该线路最近一次首帧耗时。
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(role = Role.Button) {
                                    if (index != lineIndex) {
                                        actions.selectLiveLine(index)
                                        Toast.makeText(context, "已切换至${line.name}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .semantics { stateDescription = if (isSelected) "播放中" else "未选中" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isSelected) LiveAccent else LiveField)
                                    .padding(horizontal = 14.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (isSelected) "${line.name}（播放中）" else line.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.6f),
                                )
                                Text(
                                    text = buildString {
                                        append(liveLineLatencyLabel(hasResult, latency, state.liveLineTesting))
                                        lineFirstFrameMs[line.url]?.let { append(" · 首帧 ${formatFirstFrame(it)}") }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    color = liveLineLatencyColor(hasResult, latency, state.liveLineTesting, rememberLiveLatencyColors()),
                                )
                            }
                        }
                    }
                    item {
                        // 测速只在用户点击时执行：不轮询，也不随面板开关自动触发。
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(LiveField)
                                .clickable(role = Role.Button, enabled = !state.liveLineTesting) {
                                    actions.testLiveChannelLines()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (state.liveLineTesting) "测速中…" else "重新测速",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = if (state.liveLineTesting) 0.4f else 1f),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                // 3. 频道与节目单标题 + 当前时间。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "频道与节目单",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "共 ${filteredChannels.size}/${channels.size} 个频道 · ${formatClock(epgNowMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                    )
                }

                // 4. 分组筛选：全部 / ★ 收藏 / 各直播分组。
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item(key = "group-all") {
                        MobileLiveFilterChip(
                            text = "全部",
                            selected = selectedGroup == null && !favoritesOnly,
                            onClick = {
                                selectedGroup = null
                                favoritesOnly = false
                            },
                        )
                    }
                    item(key = "favorites") {
                        MobileLiveFilterChip(
                            text = "★ 收藏",
                            selected = favoritesOnly,
                            onClick = {
                                favoritesOnly = !favoritesOnly
                                selectedGroup = null
                            },
                        )
                    }
                    items(groups, key = { "group-$it" }) { group ->
                        MobileLiveFilterChip(
                            text = group,
                            selected = selectedGroup == group,
                            onClick = {
                                selectedGroup = if (selectedGroup == group) null else group
                                favoritesOnly = false
                            },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(LiveDivider),
                )

                // 5. 频道列表：每行直接展示当前/下一档节目与进度，点行换台、星标收藏。
                if (filteredChannels.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (favoritesOnly) "还没有收藏频道\n点击频道行右侧 ★ 收藏" else "该分组暂无频道",
                            color = Color.White.copy(alpha = 0.55f),
                            style = LocalMobileTypography.current.secondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyColumn(
                        state = channelListState,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    ) {
                        itemsIndexed(
                            filteredChannels,
                            key = { _, entry -> "${entry.value.groupName}#${entry.value.number}#${entry.index}" },
                        ) { _, entry ->
                            val item = entry.value
                            val epgPair = channelEpg.getOrNull(entry.index)
                            val nowProgram = epgPair?.first
                            val nextProgram = epgPair?.second
                            MobileLivePortraitChannelRow(
                                channel = item,
                                isPlaying = entry.index == state.liveChannelIndex,
                                isFavorite = actions.isLiveFavorite(item),
                                nowProgram = nowProgram,
                                nextProgram = nextProgram,
                                nowMs = epgNowMs,
                                epgStale = epgStale,
                                onClick = { onChannelPicked(entry.index, item.number) },
                                onToggleFavorite = {
                                    val wasFavorite = actions.isLiveFavorite(item)
                                    actions.toggleLiveFavorite(item)
                                    Toast.makeText(
                                        context,
                                        if (wasFavorite) "已取消收藏" else "已收藏",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                        }
                    }
                }
            }
        }
        if (showLinePanel) {
            MobileLiveLinePanel(
                channel = channel,
                lineIndex = lineIndex,
                state = state,
                actions = actions,
                lineFirstFrameMs = lineFirstFrameMs,
                onClose = { showLinePanel = false },
            )
        }
        if (showSourcePanel) {
            MobileLiveSourcePanel(
                state = state,
                actions = actions,
                onClose = { showSourcePanel = false },
            )
        }
        if (showEpgPanel) {
            MobileLiveEpgPanel(
                channel = channel,
                programs = visibleEpgPrograms,
                nowMs = epgNowMs,
                stale = epgStale,
                state = state,
                actions = actions,
                onClose = { showEpgPanel = false },
            )
        }
        if (showChannelPanel) {
            MobileLiveChannelPanel(
                state = state,
                actions = actions,
                currentIndex = state.liveChannelIndex,
                onClose = { showChannelPanel = false },
                onChannelPicked = onChannelPicked,
            )
        }
    }
}

/** 手机直播频道管理浮层：分组/收藏筛选 + 频道列表，点击换台，星标管理收藏。 */
@Composable
private fun MobileLiveChannelPanel(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    currentIndex: Int,
    onClose: () -> Unit,
    onChannelPicked: (Int, Int) -> Unit,
) {
    val context = LocalContext.current
    val channels = state.liveChannels
    val groups = remember(channels) {
        channels.map { it.groupName }.filter { it.isNotBlank() }.distinct()
    }
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(channels, selectedGroup, favoritesOnly, state.liveFavoriteKeys) {
        channels.withIndex().filter { (_, channel) ->
            (selectedGroup == null || channel.groupName == selectedGroup) &&
                (!favoritesOnly || containsLiveFavorite(state.liveFavoriteKeys, channel.groupName, channel.name))
        }
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (currentIndex - 1).coerceAtLeast(0),
    )
    val epgStale = actions.liveEpgStale()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(12.dp))
                .background(LiveCard)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "频道管理",
                        style = LocalMobileTypography.current.playerPanelTitle,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "共 ${filtered.size}/${channels.size} 个频道 · 点击换台，星标管理收藏",
                        style = LocalMobileTypography.current.meta,
                        color = Color.White.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { onClose() }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("关闭", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "group-all") {
                    MobileLiveFilterChip(
                        text = "全部",
                        selected = selectedGroup == null && !favoritesOnly,
                        onClick = {
                            selectedGroup = null
                            favoritesOnly = false
                        },
                    )
                }
                item(key = "favorites") {
                    MobileLiveFilterChip(
                        text = "★ 收藏",
                        selected = favoritesOnly,
                        onClick = { favoritesOnly = !favoritesOnly },
                    )
                }
                items(groups, key = { "group-$it" }) { group ->
                    MobileLiveFilterChip(
                        text = group,
                        selected = selectedGroup == group,
                        onClick = { selectedGroup = if (selectedGroup == group) null else group },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (favoritesOnly) "还没有收藏频道" else "该分组暂无频道",
                        color = Color.White.copy(alpha = 0.6f),
                        style = LocalMobileTypography.current.body,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    itemsIndexed(
                        filtered,
                        key = { _, entry -> "${entry.value.groupName}#${entry.value.number}#${entry.index}" },
                    ) { _, entry ->
                        val item = entry.value
                        MobileLiveChannelRow(
                            channel = item,
                            isPlaying = entry.index == currentIndex,
                            isFavorite = actions.isLiveFavorite(item),
                            nowTitle = actions.liveEpgNow(item)?.title?.let { title ->
                                if (epgStale) "$title~" else title
                            },
                            nextTitle = actions.liveEpgNext(item)?.title,
                            onClick = {
                                onChannelPicked(entry.index, item.number)
                                onClose()
                            },
                            onToggleFavorite = {
                                val wasFavorite = actions.isLiveFavorite(item)
                                actions.toggleLiveFavorite(item)
                                Toast.makeText(
                                    context,
                                    if (wasFavorite) "已取消收藏" else "已收藏",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 手机直播线路浮层：横屏全屏时也能查看延迟/首帧并切换线路。 */
@Composable
private fun MobileLiveLinePanel(
    channel: LiveChannel,
    lineIndex: Int,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    lineFirstFrameMs: Map<String, Long>,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .clip(RoundedCornerShape(12.dp))
                .background(LiveCard)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "切换线路 · ${channel.name}",
                    style = LocalMobileTypography.current.playerPanelTitle,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { onClose() }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("关闭", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    channel.lines,
                    key = { idx, line -> "${line.name}#${line.url}#$idx" },
                ) { index, line ->
                    val isSelected = index == lineIndex
                    val hasResult = state.liveLineLatencies.containsKey(line.url)
                    val latency = state.liveLineLatencies[line.url]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) LiveAccent.copy(alpha = 0.2f) else LiveField)
                            .clickable(role = Role.Button) {
                                if (!isSelected) actions.selectLiveLine(index)
                                onClose()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (isSelected) "${line.name}（播放中）" else line.name,
                                style = LocalMobileTypography.current.bodyStrong,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append(liveLineLatencyLabel(hasResult, latency, state.liveLineTesting))
                                    lineFirstFrameMs[line.url]?.let { append(" · 首帧 ${formatFirstFrame(it)}") }
                                },
                                style = LocalMobileTypography.current.meta,
                                color = liveLineLatencyColor(
                                    hasResult,
                                    latency,
                                    state.liveLineTesting,
                                    rememberLiveLatencyColors(),
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LiveField)
                    .clickable(role = Role.Button, enabled = !state.liveLineTesting) {
                        actions.testLiveChannelLines()
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.liveLineTesting) "测速中…" else "重新测速",
                    style = LocalMobileTypography.current.bodyStrong,
                    color = Color.White.copy(alpha = if (state.liveLineTesting) 0.4f else 1f),
                )
            }
        }
    }
}

/** 手机直播源切换浮层：与线路切换分离，支持合并全部与逐源测试。 */
@Composable
private fun MobileLiveSourcePanel(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClose: () -> Unit,
) {
    val labels = actions.liveSourceLabels()
    val urls = actions.liveSourceUrls()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .clip(RoundedCornerShape(12.dp))
                .background(LiveCard)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "切换直播源",
                    style = LocalMobileTypography.current.playerPanelTitle,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { onClose() }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("关闭", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(
                text = "「合并全部」会合并全部启用订阅的直播源频道并去重",
                style = LocalMobileTypography.current.meta,
                color = Color.White.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(labels, key = { index, _ -> "mobile_live_source_$index" }) { index, label ->
                    val selected = if (index == 0) state.live.selectedSourceIndex <= 0 else index == state.live.selectedSourceIndex
                    val url = if (index == 0) "" else urls.getOrNull(index - 1).orEmpty()
                    val result = if (url.isBlank()) {
                        state.live.sourceTestSummary
                    } else {
                        state.live.sourceTestResults[com.tvbox.app.domain.liveSourceUrlKey(url)]
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) LiveAccent.copy(alpha = 0.2f) else LiveField)
                            .clickable(role = Role.Button) {
                                actions.selectLiveSource(index)
                                onClose()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = LocalMobileTypography.current.bodyStrong,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!result.isNullOrBlank()) {
                                Text(
                                    text = result,
                                    style = LocalMobileTypography.current.meta,
                                    color = Color.White.copy(alpha = 0.6f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LiveField)
                    .clickable(role = Role.Button, enabled = !state.live.sourceTesting) {
                        actions.testLiveSources()
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.live.sourceTesting) "测试中…" else "测试直播源",
                    style = LocalMobileTypography.current.bodyStrong,
                    color = Color.White.copy(alpha = if (state.live.sourceTesting) 0.4f else 1f),
                )
            }
        }
    }
}

/** 手机直播节目单浮层：横屏全屏时保留 EPG 入口，只展示当前及后续节目。 */
@Composable
private fun MobileLiveEpgPanel(
    channel: LiveChannel,
    programs: List<EpgProgram>,
    nowMs: Long,
    stale: Boolean,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .clip(RoundedCornerShape(12.dp))
                .background(LiveCard)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "节目单 · ${channel.name}",
                    style = LocalMobileTypography.current.playerPanelTitle,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { onClose() }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("关闭", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(
                text = if (stale) "今天 · 节目单已过期" else "今天",
                style = LocalMobileTypography.current.meta,
                color = if (stale) TvColors.Warning else Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            if (programs.isEmpty()) {
                Text(
                    text = "暂无后续节目",
                    color = Color.White.copy(alpha = 0.6f),
                    style = LocalMobileTypography.current.meta,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(
                        programs,
                        key = { index, program -> "${program.startMs}|${program.stopMs}|${program.title}|$index" },
                    ) { _, program ->
                        val isCurrent = nowMs in program.startMs until program.stopMs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isCurrent) LiveEpgCurrentBg else Color.Transparent)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = formatClock(program.startMs),
                                style = LocalMobileTypography.current.meta,
                                fontFamily = FontFamily.Monospace,
                                color = if (isCurrent) LiveAccent else Color.White.copy(alpha = 0.7f),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = program.title,
                                style = LocalMobileTypography.current.body,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isCurrent) {
                                Text(
                                    text = "直播中",
                                    style = LocalMobileTypography.current.meta,
                                    color = LiveAccent,
                                )
                            }
                            EpgReminderRowAction(
                                channel = channel,
                                program = program,
                                state = state,
                                actions = actions,
                                nowMs = nowMs,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 播放画面 + 遮罩控件（竖屏上半屏与横屏铺满共用）。
 * 竖屏控件常驻；横屏由外层控制 4s 自动隐藏、单击唤出。
 */
@OptIn(UnstableApi::class)
@Composable
private fun MobileLivePlayerSurface(
    exoPlayer: ExoPlayer,
    session: PlaybackSession,
    channel: LiveChannel,
    currentLine: LiveChannelLine,
    resizeMode: VideoScaleMode,
    blockedFailureKind: PlaybackFailureKind?,
    channelBadgeVisible: Boolean,
    isPortrait: Boolean,
    streamBlocked: Boolean,
    /** 进入播放页前的窗口亮度快照，由父级持有，横竖屏切换不会重新采样被手势改过的值。 */
    initialScreenBrightness: Float,
    gestureSettings: com.tvbox.app.domain.AppSettings,
    onRetryStream: () -> Unit,
    onNextChannel: () -> Unit,
    onToggleControls: () -> Unit,
    controls: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    // 亮度初值由父级快照并传入：本函数会在横竖屏切换时重新进入组合，
    // 在这里 remember 会把当前（可能已被手势改写的）亮度当成初值，导致退出后亮度不恢复。
    // 手势提示（亮度/音量），1.2 秒后自动消失。
    var gesturePrompt by remember { mutableStateOf<String?>(null) }
    var gesturePromptNonce by remember { mutableIntStateOf(0) }
    PromptTimer(nonce = gesturePromptNonce, hideDelayMs = MOBILE_LIVE_GESTURE_PROMPT_MS) {
        gesturePrompt = null
    }

    // 触摸手势收敛到共享 PlayerTouchGestureHandler：本页只启用单击唤出与竖滑亮度/音量。
    val touchHandler = remember(activity, audioManager) {
        PlayerTouchGestureHandler(
            activity = activity,
            audioManager = audioManager,
            capabilities = PlayerTouchCapabilities(
                seekDrag = false,
                doubleTapSeek = false,
                longPressSpeed = false,
                verticalSwipeEnabled = isPortrait && gestureSettings.playerGesturesEnabled,
                verticalSwipeLoose = true,
                leftBrightnessEnabled = gestureSettings.gestureLeftBrightnessEnabled,
                rightVolumeEnabled = gestureSettings.gestureRightVolumeEnabled,
                sensitivity = gestureSettings.gestureSensitivity,
                gestureLockEnabled = gestureSettings.gestureLockEnabled,
                pinchZoomEnabled = false,
            ),
            callbacks = PlayerTouchCallbacks(
                isLocked = { false },
                currentPositionMs = { 0L },
                durationMs = { null },
                onToggleControls = {},
                onLockedTap = {},
                onPlaybackToggle = {},
                onSeekBy = { _, _ -> },
                onSeekDragPreview = { _, _ -> },
                onSeekDragCommit = {},
                onBrightnessChanged = { _, _ -> },
                onVolumeChanged = { _, _ -> },
                onLongPressStart = {},
                onLongPressEnd = {},
            ),
        )
    }
    touchHandler.capabilities = PlayerTouchCapabilities(
        seekDrag = false,
        doubleTapSeek = false,
        longPressSpeed = false,
        verticalSwipeEnabled = isPortrait && gestureSettings.playerGesturesEnabled,
        verticalSwipeLoose = true,
        leftBrightnessEnabled = gestureSettings.gestureLeftBrightnessEnabled,
        rightVolumeEnabled = gestureSettings.gestureRightVolumeEnabled,
        sensitivity = gestureSettings.gestureSensitivity,
        gestureLockEnabled = gestureSettings.gestureLockEnabled,
        pinchZoomEnabled = false,
    )
    touchHandler.callbacks = PlayerTouchCallbacks(
        isLocked = { false },
        currentPositionMs = { 0L },
        durationMs = { null },
        onToggleControls = onToggleControls,
        onLockedTap = {},
        onPlaybackToggle = {},
        onSeekBy = { _, _ -> },
        onSeekDragPreview = { _, _ -> },
        onSeekDragCommit = {},
        onBrightnessChanged = { _, percent ->
            gesturePrompt = "亮度 $percent%"
            gesturePromptNonce++
        },
        onVolumeChanged = { volume, maxVolume ->
            gesturePrompt = "音量 $volume/$maxVolume"
            gesturePromptNonce++
        },
        onLongPressStart = {},
        onLongPressEnd = {},
    )
    DisposableEffect(touchHandler, activity, initialScreenBrightness) {
        onDispose {
            touchHandler.release()
            activity?.window?.restoreScreenBrightness(initialScreenBrightness)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        PlayerSurface(
            player = exoPlayer,
            resizeMode = resizeMode,
            showBuffering = !streamBlocked,
            posterUrl = channel.logo.takeIf { it.isNotBlank() },
            configure = { view -> view.setOnTouchListener(touchHandler) },
        )

        // 线路全部不可用：常驻卡片承接反馈，提供「重试」与「下一台」两个出口。
        if (streamBlocked) {
            val kind = blockedFailureKind ?: PlaybackFailureKind.Stalled
            PlaybackStatusOverlay(
                status = PlaybackStatus.Failed(
                    kind = kind,
                    title = playbackFailureTitle(kind),
                    message = playbackFailureMessage(kind) + " 当前频道所有线路均已尝试。",
                    nextLabel = "下一台",
                ),
                onRetry = onRetryStream,
                onNext = onNextChannel,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        // 居中频道名徽标：● 红点 + 22sp 频道名，播放 2s 后隐藏。
        if (channelBadgeVisible && !session.interrupted && !streamBlocked) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.Center)
                    // 红点符号会被读屏念成「黑色圆点」；徽标只播报频道名。
                    .clearAndSetSemantics { contentDescription = channel.name },
            ) {
                Text("●", color = LiveAccent, style = MaterialTheme.typography.labelSmall)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 打断恢复：中央按钮 seekToDefaultPosition + play。
        // 原文字撑高约 26dp，触摸热区不足；统一抬到 48dp 并补按钮角色。
        if (session.interrupted) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.18f))
                    .clickable(role = Role.Button) {
                        exoPlayer.seekToDefaultPosition()
                        session.play(exoPlayer)
                    }
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "继续播放",
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        gesturePrompt?.let { prompt ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text = prompt,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        controls()
    }
}

/** 手机端调试浮层：竖屏播放区高度有限，正文限高且可滚动，不遮挡整块画面。 */
@Composable
private fun MobileLiveDebugOverlay(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(12.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xCC000000))
            .heightIn(max = 180.dp)
            .padding(10.dp),
    ) {
        Text(
            text = text,
            color = TvColors.Success,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.verticalScroll(rememberScrollState()),
        )
    }
}
