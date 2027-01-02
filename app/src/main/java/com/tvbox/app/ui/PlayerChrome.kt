package com.tvbox.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent as NativeKeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.DecoderStrategy
import com.tvbox.app.domain.LineLatencyTier
import com.tvbox.app.domain.PlayerControlButton
import com.tvbox.app.domain.PlayerControlLayout
import com.tvbox.app.domain.PlayerSurface
import com.tvbox.app.domain.VideoScaleMode
import com.tvbox.app.domain.displayEpisodeTitle
import com.tvbox.app.domain.lineLatencyTier
import com.tvbox.app.domain.lineLatencyTierLabel
import com.tvbox.app.domain.nextPlaybackSpeed
import com.tvbox.app.domain.nextVideoScaleMode
import com.tvbox.app.domain.shouldShowPlayerMoreFallback
import com.tvbox.app.domain.sortByLatency
import com.tvbox.app.ui.components.MobileSortSegmented
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.LocalTvFocus
import kotlinx.coroutines.delay

/**
 * 共享面板标识：TV 居中面板与手机内嵌面板共用同一套状态。
 *
 * 倍速与画面比例已改为「按一次切下一档」的直接切换，不再有面板：
 * 这两个是高频、短反馈的操作，弹层会额外增加一次选择与一次关闭。
 */
internal enum class PlayerPanel { None, Episodes, Sources, Quality, Skip, Audio, Subtitle, Info, Url, Settings }

internal const val PLAYER_CHROME_AUTO_HIDE_MS = 5_000L
internal const val PLAYER_CHROME_TOUCH_AUTO_HIDE_MS = 4_000L

/**
 * 竖版点播「快进 / 快退」按钮的固定步长：10 秒。
 *
 * 刻意不跟随设置里的 `fastSeekStepSeconds`：那个值是双击手势的步长，
 * 用户可能设成 30s（双击跳一整段），而控制栏按钮上必须显示确定的秒数，
 * 跟随即会导致按钮文案与行为一起漂移。需要更大步长时用手势或进度条。
 */
internal const val FAST_SEEK_STEP_MS = 10_000L

/**
 * 共享控件状态：四个播放页不再各自维护 visible / panel / 自动隐藏 / 焦点恢复。
 * 页面只把根节点的 FocusRequester 接到 [rootFocus]。
 */
internal class PlayerChromeState(
    initialVisible: Boolean = false,
    /** M-01：触摸模式（手机）下控件自动隐藏不再把焦点移到播放器根节点。 */
    val touchMode: Boolean = false,
) {
    var visible by mutableStateOf(initialVisible)
    var panel by mutableStateOf(PlayerPanel.None)
    var interaction by mutableIntStateOf(0)
    var scrubbing by mutableStateOf(false)
    var locked by mutableStateOf(false)
    /** 页面级浮层（频道列表、线路浮层等）打开时暂停自动隐藏。 */
    var holdVisible by mutableStateOf(false)
    val rootFocus = FocusRequester()
    /**
     * 触发面板打开的按钮的 FocusRequester；面板关闭后回焦到该按钮而非播放键。
     * 用 [mutableStateOf] 使组合层可感知「是否有触发控件」，从而在有关触发件时
     * 抑制播放键的自动抢焦；按键打开的面板（triggerFocus=null）保持原有播放键回焦行为。
     */
    var panelTriggerFocus by mutableStateOf<FocusRequester?>(null)

    fun bump() {
        visible = true
        interaction++
    }

    fun toggle() {
        visible = !visible
        interaction++
    }

    fun openPanel(target: PlayerPanel, triggerFocus: FocusRequester? = null) {
        panel = target
        panelTriggerFocus = triggerFocus
        bump()
    }

    fun togglePanel(target: PlayerPanel, triggerFocus: FocusRequester? = null) {
        if (panel == target) closePanel() else openPanel(target, triggerFocus)
    }

    fun closePanel() {
        panel = PlayerPanel.None
        interaction++
    }

    fun hide() {
        visible = false
        // 控制栏隐藏时 PlayerChromeTv（含顶层 remember 的 trigger requester）整体退出
        // 组合，panelTriggerFocus 引用的焦点节点随之销毁；残留引用会让下次显示时
        // hasTriggerFocus 恒为 true——playFocus（播放键自动抢焦）被抑制，restore 副作用
        // 拿到悬垂 requester 静默失败，控制栏可见却没有任何焦点（PA-2）。这里清空触发
        // 引用，控制栏重现时回到「播放键自动抢焦」的默认行为。
        panelTriggerFocus = null
        restoreFocus()
    }

    fun restoreFocus() {
        // 触摸模式下不抢焦：手机触摸用户没有遥控器，焦点框落在画面上反而是视觉噪音。
        // 面板关闭后的「回焦到触发按钮」由组合层（PlayerChromeTv 的 restore 副作用）负责，
        // 这里只处理自动隐藏等场景，统一回播放器根节点。
        if (touchMode) return
        runCatching { rootFocus.requestFocus() }
    }
}

/** 纯函数：控件是否应当自动隐藏，供单测锁定四页归并后的显隐规则。 */
internal fun playerChromeShouldAutoHide(
    visible: Boolean,
    panel: PlayerPanel,
    locked: Boolean,
    scrubbing: Boolean,
    playing: Boolean,
    holdVisible: Boolean,
): Boolean = visible && panel == PlayerPanel.None && !locked && !scrubbing && playing && !holdVisible

/** 纯函数：BACK 一次只退回一层。 */
internal enum class PlayerChromeBackAction { LockedHint, ClosePanel, DismissExtra, HideControls, Exit }

internal fun playerChromeBackAction(
    locked: Boolean,
    panel: PlayerPanel,
    extraLayerOpen: Boolean,
    visible: Boolean,
    dismissControls: Boolean,
): PlayerChromeBackAction = when {
    extraLayerOpen -> PlayerChromeBackAction.DismissExtra
    locked && visible -> PlayerChromeBackAction.LockedHint
    panel != PlayerPanel.None -> PlayerChromeBackAction.ClosePanel
    dismissControls && visible -> PlayerChromeBackAction.HideControls
    else -> PlayerChromeBackAction.Exit
}

/** 自动隐藏：播放中 5 秒（或页面指定）无操作后收起；暂停/面板/锁定/浮层期间不隐藏。 */
@Composable
internal fun PlayerChromeAutoHide(
    state: PlayerChromeState,
    playing: Boolean,
    autoHideMs: Long = PLAYER_CHROME_AUTO_HIDE_MS,
    holdVisible: Boolean = false,
) {
    LaunchedEffect(
        state.visible, state.panel, state.interaction, state.locked,
        state.scrubbing, playing, state.holdVisible, holdVisible,
    ) {
        if (!playerChromeShouldAutoHide(
                visible = state.visible,
                panel = state.panel,
                locked = state.locked,
                scrubbing = state.scrubbing,
                playing = playing,
                holdVisible = holdVisible || state.holdVisible,
            )
        ) {
            return@LaunchedEffect
        }
        delay(autoHideMs)
        state.hide()
    }
}

/**
 * 共享 BACK 层级：页面浮层 → 锁屏提示 → 面板 → 控件 → 退出。
 * [extraDismiss] 按“最上层在前”的顺序返回 true 表示已收起该层。
 */
internal fun performPlayerChromeBack(
    state: PlayerChromeState,
    onExit: () -> Unit,
    dismissControls: Boolean = true,
    onLockedHint: () -> Unit = {},
    extraDismiss: List<() -> Boolean> = emptyList(),
) {
    // extraDismiss 的 lambda 是真实关闭动作（有副作用），只能执行一次；
    // 从最上层开始逐个尝试，第一个返回 true 即认为 BACK 已消费，绝不能用 any{} “探测”。
    var handledExtra = false
    for (dismiss in extraDismiss) {
        if (dismiss()) {
            handledExtra = true
            break
        }
    }
    if (!handledExtra) {
        val action = playerChromeBackAction(
            locked = state.locked,
            panel = state.panel,
            extraLayerOpen = false,
            visible = state.visible,
            dismissControls = dismissControls,
        )
        when (action) {
            PlayerChromeBackAction.LockedHint -> onLockedHint()
            PlayerChromeBackAction.ClosePanel -> state.closePanel()
            PlayerChromeBackAction.DismissExtra -> Unit
            PlayerChromeBackAction.HideControls -> state.hide()
            PlayerChromeBackAction.Exit -> onExit()
        }
    }
}

@Composable
internal fun PlayerChromeBackHandler(
    state: PlayerChromeState,
    onExit: () -> Unit,
    dismissControls: Boolean = true,
    onLockedHint: () -> Unit = {},
    extraDismiss: List<() -> Boolean> = emptyList(),
) {
    BackHandler {
        performPlayerChromeBack(
            state = state,
            onExit = onExit,
            dismissControls = dismissControls,
            onLockedHint = onLockedHint,
            extraDismiss = extraDismiss,
        )
    }
}

/** 页面传入的数据语义：标题、集/线路列表、进度与播放状态。 */
internal data class PlayerChromeSource(
    val name: String,
    val lineId: String,
)

/** 播放器轨道选项（音轨/字幕）；[id] 由共享层解释，页面只提供展示名与选中态。 */
internal data class PlayerChromeTrack(
    val id: String,
    val label: String,
    val selected: Boolean = false,
)

/** 播放地址：页面区分「原始」与「实际」，共享层只负责展示与复制。 */
internal data class PlayerChromeUrl(
    val label: String,
    val url: String,
)

internal data class PlayerChromeData(
    val title: String,
    val subtitle: String? = null,
    val episodes: List<String> = emptyList(),
    val sources: List<PlayerChromeSource> = emptyList(),
    val episodeIndex: Int = 0,
    val sourceIndex: Int = 0,
    val sourceEnabled: List<Boolean> = emptyList(),
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** 当前位置之后已缓冲时长（>=0）；进度条绘制缓冲段，0 表示无缓冲数据。 */
    val bufferedMs: Long = 0L,
    val playing: Boolean = false,
    val speed: Float = 1f,
    val resizeMode: VideoScaleMode = VideoScaleMode.Fit,
    val sourceLatencies: Map<String, Long?> = emptyMap(),
    val buffering: Boolean = false,
    val audioTracks: List<PlayerChromeTrack> = emptyList(),
    val subtitleTracks: List<PlayerChromeTrack> = emptyList(),
    /** 当前集可选清晰度；空或单条时共享层不显示入口。 */
    val qualities: List<PlayerChromeTrack> = emptyList(),
    /** 播放信息面板快照；为 null 表示数据尚未就绪，面板统一显示「—」。 */
    val playbackInfo: PlayerPlaybackInfo? = null,
    /** 当前播放地址（可含原始/实际两类），空列表表示该页没有可查看地址。 */
    val playbackUrls: List<PlayerChromeUrl> = emptyList(),
    /** 当前解码策略：信息面板同时展示策略与实际解码器，便于确认是否发生回落。 */
    val decoderStrategy: DecoderStrategy = DecoderStrategy.Auto,
    /** 本次播放器构建中实际发生回落的轨道；视频/音频分别标注，避免只看视频而漏掉音频回落。 */
    val decoderFallbackKinds: Set<DecoderTrackKind> = emptySet(),
    /**
     * 直播节目单信息行：当前频道名 + 正在播 + 紧接下一档，供电视直播「信息」面板展示。
     * 点播页传 null（默认），面板不渲染这两行。
     */
    val epgNow: String? = null,
    val epgNext: String? = null,
    /** 节目单是否已过期（S3-19）：true 时在当前节目名后叠「~」角标提示。 */
    val epgStale: Boolean = false,
    /**
     * 该频道是否存在节目单数据（按频道 tvgId/名称能否在节目单 Map 命中判断，
     * 不依赖「此刻是否有节目」——深夜空档不会误报为无）。主判定字段。
     */
    val hasEpg: Boolean = false,
    /**
     * 当前实际生效的 EPG 源地址及来源标签（供「信息」面板展示地址存在性）。
     * 仅电视直播页传入；点播/平台直播传 null（默认），不渲染这两行。
     */
    val epgUrl: String? = null,
    val epgSourceLabel: String? = null,
    /** 当前播放请求下发的 User-Agent（信息面板展示，便于排查 403/UA 问题）。 */
    val playbackUserAgent: String? = null,
    /** 当前播放请求下发的 Referer（信息面板展示）。 */
    val playbackReferer: String? = null,
)

/** 能力清单：这一页支持哪些控件；共享层不再判断“是点播还是直播”。 */
/**
 * 页面自定义按钮（线路、弹幕、调试监控等）。
 * 由共享层渲染成与其它功能按钮完全相同的一排、完全相同的样式，
 * 避免各页自己在角落里堆悬浮按钮导致位置/外观割裂。
 * [primary] 用于表达「开启态」高亮（如弹幕·开）。
 */
internal data class PlayerChromeAction(
    val label: String,
    val primary: Boolean = false,
    /** 设置面板内展示的说明文案（仅 settingsActions 使用）。 */
    val description: String = "",
    val onClick: () -> Unit,
)

internal data class PlayerChromeCapabilities(
    val seek: Boolean = true,
    val episodes: Boolean = false,
    val sources: Boolean = false,
    val speed: Boolean = false,
    val resize: Boolean = false,
    val skip: Boolean = false,
    val cast: Boolean = false,
    val castLabel: String? = null,
    /** 当前处于投屏连接中：按钮以激活态高亮，与「停止投屏」文案配合。 */
    val castActive: Boolean = false,
    val lock: Boolean = false,
    val favorite: Boolean = false,
    val favoriteLabel: String? = null,
    val favoriteSelected: Boolean = false,
    val orientation: Boolean = false,
    val mute: Boolean = false,
    val settings: Boolean = false,
    /**
     * 设置面板内的「线路 / 切源」入口：页面自己的线路浮层（LiveScreen / PlatformLiveScreen）。
     * 打开后关闭设置面板并回调 [PlayerChromeActions.onOpenLinePanel]；与内置 Sources 面板互斥使用。
     */
    val settingsLine: Boolean = false,
    val channel: Boolean = false,
    val room: Boolean = false,
    val lines: Boolean = false,
    /** 手机电视直播的「频道管理」入口：打开频道列表浮层（分组/收藏筛选 + 换台）。 */
    val channelList: Boolean = false,
    val info: Boolean = false,
    val url: Boolean = false,
    /** 点播视频的音轨/字幕选择；面板为空时由共享层给出明确提示。 */
    val audioTracks: Boolean = false,
    val subtitleTracks: Boolean = false,
    val qualities: Boolean = false,
    /** 竖版精简标记：底部功能行仍渲染，仅用于提示竖屏布局状态。由 [forOrientation] 统一设置。 */
    val portraitMinimal: Boolean = false,
    /** 页面注入的自定义按钮，统一追加在内置功能按钮之后。 */
    val actions: List<PlayerChromeAction> = emptyList(),
    /** TV 设置面板内追加的页面自定义设置项（无底栏页面承载弹幕/解码等独有入口）。 */
    val settingsActions: List<PlayerChromeAction> = emptyList(),
    /**
     * 手机端调试按钮：切换实时调试浮层（续流统计 / 播放健康）。
     * 与 [actions] 分开是因为竖屏精简会清空 actions，而调试入口需要在竖屏保留；
     * 电视端不注入，仍使用页面自己的底部按钮行。
     */
    val debugActive: Boolean = false,
    val onToggleDebug: (() -> Unit)? = null,
    /**
     * 「一起看」重连调优档位按钮（斗鱼/虎牙）：循环切换 稳健/默认/耐心 并即时写回 Go。
     * 仅在对应房间播放时由 PlatformLiveScreen 注入；与调试入口一样在竖屏保留。
     */
    val tuningLabel: String? = null,
    val onCycleTuning: (() -> Unit)? = null,
)

/**
 * 任务6 播放器按钮可配置：按用户隐藏集合裁剪底栏按钮能力。
 *
 * [PlayerControlButton] 的 [PlayerControlButton.storageKey] 与 [PlayerChromeCapabilities]
 * 字段一一对应；用户隐藏某按钮时关闭对应能力，底栏即不再渲染该按钮。
 *
 * 注意粒度：`episodes` 同时控制「上一集/下一集/选集」三键，`sources`/`lines` 各控制
 * 「线路」键——隐藏这些会连带隐藏同能力控件，属于当前共享层能力的自然粒度。
 * 播放/暂停、上/下一集(台)、返回等核心控件不受影响，始终显示。
 */
internal fun PlayerChromeCapabilities.forHiddenControls(
    hidden: Set<String>,
): PlayerChromeCapabilities {
    if (hidden.isEmpty()) return this
    fun hiddenOf(button: PlayerControlButton) = button.storageKey in hidden
    return copy(
        cast = cast && !hiddenOf(PlayerControlButton.Cast),
        episodes = episodes && !hiddenOf(PlayerControlButton.Episodes),
        sources = sources && !hiddenOf(PlayerControlButton.Sources),
        lines = lines && !hiddenOf(PlayerControlButton.Lines),
        favorite = favorite && !hiddenOf(PlayerControlButton.Favorite),
        speed = speed && !hiddenOf(PlayerControlButton.Speed),
        audioTracks = audioTracks && !hiddenOf(PlayerControlButton.AudioTracks),
        subtitleTracks = subtitleTracks && !hiddenOf(PlayerControlButton.SubtitleTracks),
        qualities = qualities && !hiddenOf(PlayerControlButton.Quality),
        resize = resize && !hiddenOf(PlayerControlButton.Resize),
        skip = skip && !hiddenOf(PlayerControlButton.Skip),
        info = info && !hiddenOf(PlayerControlButton.Info),
        url = url && !hiddenOf(PlayerControlButton.Url),
        settings = settings && !hiddenOf(PlayerControlButton.Settings),
    )
}

/**
 * 任务「三类播放器按钮重建」：按播放场景裁剪按钮能力。
 *
 * 页面仍只声明「本页具备什么能力」，本函数用 [PlayerControlLayout] 的场景清单决定
 * 「实际渲染什么按钮」；旧版全局隐藏集合继续生效，场景独立隐藏集合优先级更高。
 * 核心控件（播放/暂停、切集/切台/切房、返回）不参与裁剪。
 */
internal fun PlayerChromeCapabilities.forSurface(
    surface: PlayerSurface,
    hiddenGlobal: Set<String> = emptySet(),
    hiddenForSurface: Set<String> = emptySet(),
): PlayerChromeCapabilities {
    val allowed = PlayerControlLayout.visibleKeys(surface, hiddenGlobal, hiddenForSurface)
    fun keep(button: PlayerControlButton, current: Boolean): Boolean =
        current && button.storageKey in allowed
    return copy(
        cast = keep(PlayerControlButton.Cast, cast),
        episodes = keep(PlayerControlButton.Episodes, episodes),
        sources = keep(PlayerControlButton.Sources, sources),
        lines = keep(PlayerControlButton.Lines, lines),
        favorite = keep(PlayerControlButton.Favorite, favorite),
        speed = keep(PlayerControlButton.Speed, speed),
        audioTracks = keep(PlayerControlButton.AudioTracks, audioTracks),
        subtitleTracks = keep(PlayerControlButton.SubtitleTracks, subtitleTracks),
        qualities = keep(PlayerControlButton.Quality, qualities),
        resize = keep(PlayerControlButton.Resize, resize),
        skip = keep(PlayerControlButton.Skip, skip),
        info = keep(PlayerControlButton.Info, info),
        url = keep(PlayerControlButton.Url, url),
        settings = keep(PlayerControlButton.Settings, settings),
    )
}

/**
 * 按屏幕方向裁剪控件能力：
 * - 竖版且本页提供全屏入口时精简底栏；点播保留基础传输控件
 *   （进度条 / 播放暂停 / 上下集 / ±10s / 投屏），直播与平台直播竖屏维持原有精简（页面另有换台入口）；
 *   返回由触摸布局顶栏固定提供；
 * - 横屏与电视端保持页面注入的完整能力，避免键位/手势/按钮集合被竖版规则带偏。
 *
 * 页面仍注入完整能力，裁剪只发生在共享层，避免各页为竖版另写散装 if。
 */
internal fun PlayerChromeCapabilities.forOrientation(
    portrait: Boolean,
    surface: PlayerSurface = PlayerSurface.Vod,
): PlayerChromeCapabilities =
    if (portrait && orientation) {
        // 竖屏不再裁剪功能入口：底部功能行本身可横向滚动，保留选集/线路/字幕/音轨/
        // 倍速/画面/跳过/信息/地址/设置等入口，避免用户只能先全屏才能操作。
        copy(portraitMinimal = true)
    } else {
        this
    }

/** 页面注入的语义动作：共享层只负责按键/触摸到这些回调的映射。 */
internal data class PlayerChromeActions(
    val onToggle: () -> Unit,
    val onSeek: (Long) -> Unit = {},
    val onSeekBy: (Long) -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onSelectEpisode: (Int) -> Unit = {},
    val onSelectSource: (Int) -> Unit = {},
    val onSelectQuality: (Int) -> Unit = {},
    val onSelectSpeed: (Float) -> Unit = { _ -> },
    val onSelectResize: (VideoScaleMode) -> Unit = {},
    val onOpenLinePanel: () -> Unit = {},
    val onOpenChannelPanel: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onCast: () -> Unit = {},
    val onFavorite: () -> Unit = {},
    val onOrientation: () -> Unit = {},
    val onMute: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onLockChange: (Boolean) -> Unit = {},
    val onInteraction: () -> Unit = {},
    /** 空字符串表示关闭字幕。 */
    val onSelectAudioTrack: (String) -> Unit = {},
    val onSelectSubtitleTrack: (String) -> Unit = {},
)

private val introSkipOptions = listOf(0, 10, 20, 30, 60)
private val outroSkipOptions = listOf(0, 15, 30, 60, 90)

/**
 * 共享控件层：TV 与手机共用同一套状态、面板与能力注入。
 * 页面只传数据/能力/动作；[topSlot] 与 [statusSlot] 承接各页独有信息（时钟、频道状态等）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerChrome(
    state: PlayerChromeState,
    data: PlayerChromeData,
    capabilities: PlayerChromeCapabilities,
    actions: PlayerChromeActions,
    touch: Boolean,
    episodeSortReverse: Boolean = false,
    onSortReverse: () -> Unit = {},
    introSkipSeconds: Int = 0,
    outroSkipSeconds: Int = 0,
    onIntroSkip: (Int) -> Unit = {},
    onOutroSkip: (Int) -> Unit = {},
    /** 任务6 播放器按钮可配置：旧版全局隐藏集合（兼容老用户）。 */
    hiddenControls: Set<String> = emptySet(),
    /** 三类播放器各自独立的隐藏集合：key = PlayerSurface.storageKey。 */
    hiddenControlsBySurface: Map<String, Set<String>> = emptyMap(),
    /** 当前播放场景，决定默认按钮清单。 */
    surface: PlayerSurface = PlayerSurface.Vod,
    statusContent: (@Composable RowScope.() -> Unit)? = null,
    fade: Boolean = false,
    /** TV 布局是否渲染可聚焦底部控制栏；平台直播 TV 改用纯遥控快捷键+设置面板。 */
    showTvControlBar: Boolean = true,
    /** 触摸布局底栏是否避让底部系统栏；电视直播竖屏播放器只占上半屏时应关闭，避免底栏被抬高。 */
    bottomSafeInset: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val effectiveCapabilities = remember(
        capabilities, portrait, hiddenControls, hiddenControlsBySurface, surface,
    ) {
        capabilities
            // 场景清单 → 全局隐藏（兼容旧设置）→ 场景独立隐藏 → 竖版裁剪。
            .forSurface(surface, hiddenControls, hiddenControlsBySurface[surface.storageKey].orEmpty())
            .forOrientation(portrait, surface)
    }
    AnimatedVisibility(
        visible = state.visible,
        enter = if (fade) fadeIn(tween(150)) else EnterTransition.None,
        exit = if (fade) fadeOut(tween(250)) else ExitTransition.None,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (touch) {
                PlayerChromeTouch(
                    state = state,
                    data = data,
                    capabilities = effectiveCapabilities,
                    panelCapabilities = capabilities,
                    actions = actions,
                    episodeSortReverse = episodeSortReverse,
                    onSortReverse = onSortReverse,
                    introSkipSeconds = introSkipSeconds,
                    outroSkipSeconds = outroSkipSeconds,
                    onIntroSkip = onIntroSkip,
                    onOutroSkip = onOutroSkip,
                    statusContent = statusContent,
                    bottomSafeInset = bottomSafeInset,
                    modifier = modifier,
                )
            } else {
                PlayerChromeTv(
                    state = state,
                    data = data,
                    capabilities = effectiveCapabilities,
                    panelCapabilities = capabilities,
                    actions = actions,
                    episodeSortReverse = episodeSortReverse,
                    onSortReverse = onSortReverse,
                    introSkipSeconds = introSkipSeconds,
                    outroSkipSeconds = outroSkipSeconds,
                    onIntroSkip = onIntroSkip,
                    onOutroSkip = onOutroSkip,
                    statusContent = statusContent,
                    showTvControlBar = showTvControlBar,
                    modifier = modifier,
                )
            }
            // 弹出层打开时在画面顶部居中显示当前时间：面板/控制栏展开会遮住播放进度条，
            // 用户失去时间参照，电视端习惯把时钟放在画面上方中央。
            if (!touch && state.panel != PlayerPanel.None) {
                PlayerClockOverlay(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 24.dp),
                )
            }
        }
    }
}

/** 播放器弹出层打开时显示的居中时钟（时间 + 日期）；秒级刷新用于跨分钟时立即跳变。 */
@Composable
private fun PlayerClockOverlay(modifier: Modifier = Modifier) {
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    // 必须读可观察的配置 locale：`Locale.getDefault()` 在 Compose 里不随语言切换触发重组
    // （lint NonObservableLocale 也会直接判 error），日期格式可能一直停在旧语言。
    val locales = androidx.compose.ui.platform.LocalConfiguration.current.locales
    val locale = if (locales.isEmpty) java.util.Locale.ROOT else locales[0]
    val time = remember(nowMs / 60_000L) {
        java.text.SimpleDateFormat("HH:mm", locale).format(java.util.Date(nowMs))
    }
    val date = remember(nowMs / 60_000L) {
        java.text.SimpleDateFormat("M月d日 EEEE", locale).format(java.util.Date(nowMs))
    }
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = time,
            style = MaterialTheme.typography.displaySmall,
            color = Color.White,
        )
        Text(
            text = date,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = 0.72f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerChromeTv(
    state: PlayerChromeState,
    data: PlayerChromeData,
    capabilities: PlayerChromeCapabilities,
    panelCapabilities: PlayerChromeCapabilities,
    actions: PlayerChromeActions,
    episodeSortReverse: Boolean,
    onSortReverse: () -> Unit,
    introSkipSeconds: Int,
    outroSkipSeconds: Int,
    onIntroSkip: (Int) -> Unit,
    onOutroSkip: (Int) -> Unit,
    statusContent: (@Composable RowScope.() -> Unit)?,
    showTvControlBar: Boolean,
    modifier: Modifier,
) {
    val buttonScroll = rememberScrollState()
    var progressFocused by remember { mutableStateOf(false) }
    // 面板触发按钮的回焦请求器必须活在本函数顶层：面板打开时整条控制栏退出组合，
    // 按钮内部的 remember 会被回收；放顶层后引用跨开关面板保持同一，关闭时才能请求回原按钮。
    val episodesBtnFocus = remember { FocusRequester() }
    val sourcesBtnFocus = remember { FocusRequester() }
    val qualityBtnFocus = remember { FocusRequester() }
    val audioBtnFocus = remember { FocusRequester() }
    val subtitleBtnFocus = remember { FocusRequester() }
    val skipBtnFocus = remember { FocusRequester() }
    val infoBtnFocus = remember { FocusRequester() }
    val urlBtnFocus = remember { FocusRequester() }
    // 有关触发件（按钮打开的面板）时抑制播放键自动抢焦，由下面的 restore 副作用回触发按钮；
    // 无触发件（按键打开 / 初进）保持原有行为——面板关闭后回播放键。
    val hasTriggerFocus = state.panelTriggerFocus != null
    val playFocus = rememberTvFocusRequest(
        key = state.panel,
        enabled = showTvControlBar && state.panel == PlayerPanel.None && !hasTriggerFocus,
        retries = 3,
    )
    var preview by remember { mutableStateOf<Float?>(null) }
    var lastSeekTime by remember { mutableStateOf(Long.MIN_VALUE) }
    // 关闭面板后回焦到「触发面板打开的那个按钮」（问题 8）：
    // 只在存在触发控件时接管；带重试——关闭瞬间控制栏刚重新组合，
    // 首帧 requestFocus 可能早于按钮节点挂载而失败。
    // 恢复成功后不清 panelTriggerFocus：清了会让 playFocus 重新启用并抢回播放键，
    // 触发按钮被保留为「最后触发控件」，直到下次 openPanel 覆盖。
    LaunchedEffect(state.panel, hasTriggerFocus, showTvControlBar) {
        if (!showTvControlBar || state.panel != PlayerPanel.None || !hasTriggerFocus) return@LaunchedEffect
        val trigger = state.panelTriggerFocus ?: return@LaunchedEffect
        for (attempt in 0..4) {
            withFrameNanos { }
            if (runCatching { trigger.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    // 无底栏的 TV 页面（平台直播）面板关闭后没有播放按钮可回焦，显式把焦点还给播放器根节点，
    // 否则焦点随面板销毁而悬空，后续遥控按键会落到错误位置或无人接收。
    LaunchedEffect(state.panel, showTvControlBar) {
        if (!showTvControlBar && state.panel == PlayerPanel.None) {
            for (attempt in 0..4) {
                if (runCatching { state.rootFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                withFrameNanos { }
            }
        }
    }
    Box(modifier.fillMaxSize()) {
        // 面板打开时整条控制栏不参与组合：从根上杜绝背景按钮抢焦点，
        // 关闭面板后 playFocus 会按 state.panel 变化重新请求焦点。
        if (showTvControlBar && state.panel == PlayerPanel.None) {
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
                .windowInsetsPadding(WindowInsets.safeDrawing).testTag("player_controls"),
            color = Color.Transparent, contentColor = Color.White,
        ) {
            // 问题 36：WindowInsets.safeDrawing 不含 TV overscan 区（盒子可放大 5% 显示），
            // 底部再加 12dp overscan 安全 padding，避免开 overscan 时控制栏被裁切。
            Column(Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    buildString {
                        append(data.title)
                        data.subtitle?.takeIf { it.isNotBlank() }?.let {
                            if (isNotEmpty()) append(" · ")
                            append(it)
                        }
                    },
                    style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.9f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (statusContent != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        content = statusContent,
                    )
                }
                if (data.buffering) {
                    Text(
                        text = "缓冲中…",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
                if (capabilities.seek) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatPlayerTime(preview?.toLong() ?: data.positionMs), modifier = Modifier.widthIn(min = 66.dp),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1, softWrap = false)
                        Slider(
                            value = preview ?: data.positionMs.toFloat().coerceIn(0f, data.durationMs.coerceAtLeast(1).toFloat()),
                            onValueChange = {
                                preview = it; state.scrubbing = true; actions.onInteraction()
                            },
                            onValueChangeFinished = {
                                preview?.let { actions.onSeek(it.toLong()) }; preview = null; state.scrubbing = false
                            },
                            valueRange = 0f..data.durationMs.coerceAtLeast(1).toFloat(), enabled = data.durationMs > 0,
                            thumb = {
                                Box(Modifier.size(if (progressFocused) 18.dp else 12.dp)
                                    .background(Color.White, CircleShape))
                            },
                            track = { slider ->
                                val fraction = ((slider.value - slider.valueRange.start) /
                                    (slider.valueRange.endInclusive - slider.valueRange.start).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                val durMs = data.durationMs.coerceAtLeast(1L).toFloat()
                                // 缓冲终点 = 当前播放位置 + 已缓冲时长；拖动时仍以真实位置为基准。
                                val bufferedEnd = ((data.positionMs + data.bufferedMs) / durMs).coerceIn(0f, 1f)
                                val progressColor = TvColors.Success
                                Canvas(Modifier.fillMaxWidth().height(if (progressFocused) 5.dp else 3.dp)) {
                                    val center = size.height / 2
                                    drawLine(Color.White.copy(alpha = 0.28f), Offset(0f, center), Offset(size.width, center), size.height, StrokeCap.Round)
                                    // 缓冲段：半透明白压在轨道上（合成 ≈0.5，与轨道明显可分），
                                    // 直观看到"还能往后播多少"；进度（实心绿）最后画压在上面。
                                    drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, center), Offset(size.width * bufferedEnd, center), size.height, StrokeCap.Round)
                                    drawLine(progressColor, Offset(0f, center), Offset(size.width * fraction, center), size.height, StrokeCap.Round)
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 8.dp)
                                .onFocusChanged { progressFocused = it.isFocused }
                                .testTag("player_progress").onPreviewKeyEvent { event ->
                                val delta = when (event.nativeKeyEvent.keyCode) {
                                    NativeKeyEvent.KEYCODE_DPAD_LEFT -> -10_000L
                                    NativeKeyEvent.KEYCODE_DPAD_RIGHT -> 10_000L
                                    else -> return@onPreviewKeyEvent false
                                }
                                actions.onInteraction()
                                if (event.type == KeyEventType.KeyDown) {
                                    if (event.nativeKeyEvent.repeatCount == 0 || lastSeekTime == Long.MIN_VALUE ||
                                        event.nativeKeyEvent.eventTime - lastSeekTime >= 150) {
                                        preview = ((preview?.toLong() ?: data.positionMs) + delta)
                                            .coerceIn(0, data.durationMs.coerceAtLeast(0)).toFloat()
                                        lastSeekTime = event.nativeKeyEvent.eventTime
                                    }
                                    state.scrubbing = true
                                } else if (event.type == KeyEventType.KeyUp) {
                                    preview?.let { actions.onSeek(it.toLong()) }; preview = null; state.scrubbing = false
                                    lastSeekTime = Long.MIN_VALUE
                                }
                                true
                            },
                        )
                        Text(if (data.durationMs > 0) formatPlayerTime(data.durationMs) else "--:--", modifier = Modifier.widthIn(min = 66.dp),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1, softWrap = false)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(buttonScroll),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    ControlButton(if (data.playing) "暂停" else "播放", {
                        actions.onToggle(); state.interaction++
                    }, Modifier.then(playFocus.anchor), primary = true)
                    if (capabilities.episodes) {
                        ControlButton("上一集", { actions.onPrevious(); state.interaction++ }, enabled = data.episodeIndex > 0)
                        ControlButton("下一集", { actions.onNext(); state.interaction++ }, enabled = data.episodeIndex < data.episodes.lastIndex)
                    }
                    if (capabilities.channel) {
                        ControlButton("上一台", { actions.onPrevious(); state.interaction++ })
                        ControlButton("下一台", { actions.onNext(); state.interaction++ })
                    }
                    if (capabilities.room) {
                        ControlButton("上一间", { actions.onPrevious(); state.interaction++ })
                        ControlButton("下一间", { actions.onNext(); state.interaction++ })
                    }
                    if (capabilities.cast) ControlButton(capabilities.castLabel ?: "投屏", { actions.onCast(); state.interaction++ },
                        primary = capabilities.castActive)
                    if (capabilities.episodes) ControlButton("选集", { state.togglePanel(PlayerPanel.Episodes, episodesBtnFocus) },
                        Modifier.focusRequester(episodesBtnFocus))
                    if (capabilities.sources) ControlButton("线路", { state.togglePanel(PlayerPanel.Sources, sourcesBtnFocus) },
                        Modifier.focusRequester(sourcesBtnFocus))
                    if (capabilities.qualities) ControlButton("清晰度", { state.togglePanel(PlayerPanel.Quality, qualityBtnFocus) },
                        Modifier.focusRequester(qualityBtnFocus))
                    if (capabilities.lines) ControlButton("线路", { actions.onOpenLinePanel(); state.interaction++ })
                    if (capabilities.favorite) ControlButton(capabilities.favoriteLabel ?: "收藏", { actions.onFavorite(); state.interaction++ })
                    if (capabilities.speed) ControlButton("${formatSpeedLabel(data.speed)}x", {
                        actions.onSelectSpeed(nextPlaybackSpeed(data.speed)); actions.onInteraction()
                    })
                    if (capabilities.audioTracks) ControlButton("音轨", { state.togglePanel(PlayerPanel.Audio, audioBtnFocus); actions.onInteraction() },
                        Modifier.focusRequester(audioBtnFocus))
                    if (capabilities.subtitleTracks) ControlButton("字幕", { state.togglePanel(PlayerPanel.Subtitle, subtitleBtnFocus); actions.onInteraction() },
                        Modifier.focusRequester(subtitleBtnFocus))
                    if (capabilities.resize) ControlButton("画面", {
                        actions.onSelectResize(nextVideoScaleMode(data.resizeMode)); actions.onInteraction()
                    })
                    if (capabilities.skip) ControlButton("跳过", { state.togglePanel(PlayerPanel.Skip, skipBtnFocus); actions.onInteraction() },
                        Modifier.focusRequester(skipBtnFocus))
                    if (capabilities.info) ControlButton("信息", { state.togglePanel(PlayerPanel.Info, infoBtnFocus) },
                        Modifier.focusRequester(infoBtnFocus))
                    if (capabilities.url) ControlButton("地址", { state.togglePanel(PlayerPanel.Url, urlBtnFocus) },
                        Modifier.focusRequester(urlBtnFocus))
                    if (capabilities.settings) ControlButton("设置", { actions.onSettings(); state.interaction++ })
                    if (shouldShowPlayerMoreFallback(capabilities.settings, panelCapabilities.settings)) {
                        // 与手机端一致：设置按钮被默认隐藏/用户隐藏时保留「更多」兜底入口，
                        // 让 6 键遥控也能打开设置面板（信息/线路/画面比例等）。
                        ControlButton("更多", { state.openPanel(PlayerPanel.Settings); state.interaction++ })
                    }
                    // 页面按钮（线路、弹幕、调试监控等）与内置按钮同排同样式。
                    capabilities.actions.forEach { action ->
                        ControlButton(
                            text = action.label,
                            onClick = { action.onClick(); actions.onInteraction() },
                            primary = action.primary,
                        )
                    }
                }
            }
        }
        }
        PlayerChromePanel(
            state = state,
            data = data,
            capabilities = panelCapabilities,
            actions = actions,
            episodeSortReverse = episodeSortReverse,
            onSortReverse = onSortReverse,
            introSkipSeconds = introSkipSeconds,
            outroSkipSeconds = outroSkipSeconds,
            onIntroSkip = onIntroSkip,
            onOutroSkip = onOutroSkip,
            modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.8f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerChromeTouch(
    state: PlayerChromeState,
    data: PlayerChromeData,
    capabilities: PlayerChromeCapabilities,
    panelCapabilities: PlayerChromeCapabilities,
    actions: PlayerChromeActions,
    episodeSortReverse: Boolean,
    onSortReverse: () -> Unit,
    introSkipSeconds: Int,
    outroSkipSeconds: Int,
    onIntroSkip: (Int) -> Unit,
    onOutroSkip: (Int) -> Unit,
    statusContent: (@Composable RowScope.() -> Unit)?,
    bottomSafeInset: Boolean,
    modifier: Modifier,
) {
    // v1.0.69 双端按钮样式统一后不再区分宽窄布局：功能行统一为 TV 同款
    // ControlButton 单行横向滚动，窄屏不再需要 wide 分支的换行网格。
    val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val mobileType = LocalMobileTypography.current
    // 卡顿优化：播放进度每 250ms 刷新一次，data 随之整体换新实例。
    // 这里缓存一份「静态视图」——只收录进度条以外的字段：顶栏、面板、功能行
    // 只依赖这些字段，引用不变即可整棵子树跳过重组；仅进度行跟随 tick 刷新。
    val staticData = remember(
        data.title, data.subtitle, data.episodes, data.sources, data.episodeIndex,
        data.sourceIndex, data.sourceEnabled, data.durationMs, data.playing, data.speed,
        data.resizeMode, data.sourceLatencies, data.buffering, data.audioTracks,
        data.subtitleTracks, data.qualities, data.playbackInfo, data.playbackUrls, data.decoderStrategy,
        data.decoderFallbackKinds, data.epgNow, data.epgNext, data.epgStale,
        data.hasEpg, data.epgUrl, data.epgSourceLabel,
        data.playbackUserAgent, data.playbackReferer,
    ) { data }
    Box(modifier = modifier.fillMaxSize()) {
        if (state.locked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp),
            ) {
                MobileChip(
                    text = "解锁",
                    modifier = Modifier.align(Alignment.CenterEnd).width(92.dp),
                    selected = true,
                    onClick = { state.locked = false; actions.onLockChange(false); state.interaction++ },
                )
                Text(
                    text = "播放已锁定，点击“解锁”恢复控制",
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    color = Color.White.copy(alpha = 0.9f),
                    style = mobileType.secondary,
                )
            }
            return@Box
        }

        TouchTopBar(
            data = staticData,
            capabilities = capabilities,
            actions = actions,
            state = state,
            portrait = portrait,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (bottomSafeInset) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    } else {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    },
                )
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))),
                ),
            color = Color.Transparent,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (statusContent != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        content = statusContent,
                    )
                }
                if (portrait && state.panel != PlayerPanel.None) {
                    PlayerChromeMobilePanel(
                        section = state.panel,
                        data = staticData,
                        capabilities = panelCapabilities,
                        actions = actions,
                        onClose = { state.closePanel() },
                        onOpenPanel = { state.openPanel(it) },
                        onOpenLinePanel = { state.closePanel(); actions.onOpenLinePanel() },
                        episodeSortReverse = episodeSortReverse,
                        onSortReverse = onSortReverse,
                        introSkipSeconds = introSkipSeconds,
                        outroSkipSeconds = outroSkipSeconds,
                        onIntroSkip = onIntroSkip,
                        onOutroSkip = onOutroSkip,
                    )
                }
                if (capabilities.seek) {
                    MobileProgressRow(
                        positionMs = data.positionMs,
                        durationMs = staticData.durationMs,
                        bufferedMs = data.bufferedMs,
                        onScrubbing = { scrubbing -> state.scrubbing = scrubbing; state.interaction++ },
                        onSeek = { actions.onSeek(it); state.interaction++ },
                    )
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact = maxWidth < 360.dp
                        Row(
                            modifier = if (compact) {
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            } else {
                                Modifier.fillMaxWidth()
                            },
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // v1.0.82：竖版点播补回 ±10s 快进退，位置固定在「上一集/下一集」之后。
                            // 进度条拖动只适合精确微调，握持手机时单手想后退十几秒很难对准；
                            // 快进退按钮顺序靠在传输键之后，符合「选集 → 微调」的操作习惯。
                            //
                            // 常规宽度按等分宽度排；320dp/大字号下改为横向滚动，避免 5 键被裁切。
                            val transferPadding = 6.dp
                            val playModifier = if (compact) Modifier.widthIn(min = 64.dp) else Modifier.weight(1.2f)
                            val episodeModifier = if (compact) Modifier.widthIn(min = 64.dp) else Modifier.weight(1.15f)
                            val seekModifier = if (compact) Modifier.widthIn(min = 64.dp) else Modifier.weight(1f)
                            ControlButton(if (staticData.playing) "暂停" else "播放", { actions.onToggle(); state.interaction++ },
                                primary = true, modifier = playModifier, horizontalPadding = transferPadding)
                            // 直播开启 seek 后仍保留换台按钮（此前只在无 seek 分支渲染）。
                            if (capabilities.channel || capabilities.room) {
                                ControlButton(if (capabilities.channel) "上一台" else "上一间", { actions.onPrevious(); state.interaction++ },
                                    modifier = episodeModifier, horizontalPadding = transferPadding)
                                ControlButton(if (capabilities.channel) "下一台" else "下一间", { actions.onNext(); state.interaction++ },
                                    modifier = episodeModifier, horizontalPadding = transferPadding)
                            }
                            if (capabilities.episodes) {
                                ControlButton("上一集", { actions.onPrevious(); state.interaction++ },
                                    enabled = staticData.episodeIndex > 0, modifier = episodeModifier,
                                    horizontalPadding = transferPadding)
                                ControlButton("下一集", { actions.onNext(); state.interaction++ },
                                    enabled = staticData.episodeIndex < staticData.episodes.lastIndex, modifier = episodeModifier,
                                    horizontalPadding = transferPadding)
                            }
                            // 快进退用固定 10 秒：按钮文案写了秒数，就必须是确定值，
                            // 不能跟随设置里给双击手势用的 fastSeekStepSeconds 漂移。
                            // onSeekBy 内部已做边界钳制、进度保存与「快进 10 秒」提示。
                            // enabled 依赖实时位置，只能用 data 而不是 staticData。
                            ControlButton("−10s", { actions.onSeekBy(-FAST_SEEK_STEP_MS) },
                                enabled = data.positionMs > 0, modifier = seekModifier,
                                horizontalPadding = transferPadding)
                            ControlButton("+10s", { actions.onSeekBy(FAST_SEEK_STEP_MS) },
                                enabled = staticData.durationMs <= 0 || data.positionMs < staticData.durationMs - 1_000L,
                                modifier = seekModifier, horizontalPadding = transferPadding)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (capabilities.channel || capabilities.room) {
                            ControlButton(if (capabilities.channel) "上一台" else "上一间", { actions.onPrevious(); state.interaction++ })
                            ControlButton(if (staticData.playing) "暂停" else "播放", { actions.onToggle(); state.interaction++ }, primary = true)
                            ControlButton(if (capabilities.channel) "下一台" else "下一间", { actions.onNext(); state.interaction++ })
                        } else {
                            ControlButton(if (staticData.playing) "暂停" else "播放", { actions.onToggle(); state.interaction++ }, primary = true)
                        }
                    }
                }
                // v1.0.69 双端按钮统一：功能按钮顺序对齐 TV 点播底栏——
                // 投屏 → 选集 → 线路 → 收藏 → 倍速 → 音轨 → 字幕 → 画面 → 跳过 → 信息 → 地址 → 设置，
                // 页面自定义按钮其后，手机端特有（音量/调试/重连档位）垫底。
                //
                // 卡顿优化：整个列表 remember 缓存。key 只含影响按钮文案/可用性的字段，
                // 250ms 进度 tick 不改变任何 key → 列表与全部 onClick 闭包引用不变，
                // 下游 ControlButton 逐参比较后整体跳过重组。
                val features = remember(
                    staticData, capabilities, panelCapabilities.settings, state.panel, introSkipSeconds, actions,
                ) { buildList {
                    if (capabilities.cast) add(ChromeFeature(capabilities.castLabel ?: "投屏", capabilities.castActive) {
                        actions.onCast(); state.interaction++
                    })
                    if (capabilities.episodes) add(ChromeFeature("选集", state.panel == PlayerPanel.Episodes) {
                        state.togglePanel(PlayerPanel.Episodes)
                    })
                    if (capabilities.sources) add(ChromeFeature("线路", state.panel == PlayerPanel.Sources) {
                        state.togglePanel(PlayerPanel.Sources)
                    })
                    if (capabilities.qualities) add(ChromeFeature("清晰度", state.panel == PlayerPanel.Quality) {
                        state.togglePanel(PlayerPanel.Quality)
                    })
                    if (capabilities.lines) add(ChromeFeature("线路") {
                        actions.onOpenLinePanel(); state.interaction++
                    })
                    if (capabilities.channelList) add(ChromeFeature("频道管理") {
                        actions.onOpenChannelPanel(); state.interaction++
                    })
                    if (capabilities.favorite) add(ChromeFeature(capabilities.favoriteLabel ?: "收藏", capabilities.favoriteSelected) {
                        actions.onFavorite(); state.interaction++
                    })
                    if (capabilities.speed) add(ChromeFeature("${formatSpeedLabel(staticData.speed)}x") {
                        // 直接切下一档：不再弹层，按钮本身就是档位显示与切换入口。
                        actions.onSelectSpeed(nextPlaybackSpeed(staticData.speed)); state.interaction++
                    })
                    if (capabilities.audioTracks) add(ChromeFeature("音轨", state.panel == PlayerPanel.Audio) {
                        state.togglePanel(PlayerPanel.Audio)
                    })
                    if (capabilities.subtitleTracks) add(ChromeFeature("字幕", state.panel == PlayerPanel.Subtitle) {
                        // 与 TV 统一：打开字幕面板，轨道选择与字号/背景样式在同一处完成。
                        state.togglePanel(PlayerPanel.Subtitle)
                    })
                    if (capabilities.resize) add(ChromeFeature("画面") {
                        // 点击直接循环比例，按钮不再显示「画面·原始比例」这类长文案；
                        // 当前档位由画面变化本身反馈，切换时另有页面 Toast 提示。
                        actions.onSelectResize(nextVideoScaleMode(staticData.resizeMode)); state.interaction++
                    })
                    if (capabilities.skip) add(ChromeFeature("跳过", state.panel == PlayerPanel.Skip) {
                        // 与 TV 统一：打开完整片头/片尾面板，避免手机只能循环片头。
                        state.togglePanel(PlayerPanel.Skip)
                    })
                    if (capabilities.info) add(ChromeFeature("信息", state.panel == PlayerPanel.Info) {
                        state.togglePanel(PlayerPanel.Info)
                    })
                    if (capabilities.url) add(ChromeFeature("地址", state.panel == PlayerPanel.Url) {
                        state.togglePanel(PlayerPanel.Url)
                    })
                    if (capabilities.settings) add(ChromeFeature("设置", state.panel == PlayerPanel.Settings) {
                        state.togglePanel(PlayerPanel.Settings)
                    })
                    if (shouldShowPlayerMoreFallback(capabilities.settings, panelCapabilities.settings)) {
                        // 手机没有遥控器设置键：当“设置”按钮被默认隐藏或用户隐藏时，
                        // 始终保留“更多”兜底入口，避免字幕/跳过/信息/地址等面板不可达。
                        add(ChromeFeature("更多", state.panel == PlayerPanel.Settings) {
                            state.togglePanel(PlayerPanel.Settings)
                        })
                    }
                    capabilities.actions.forEach { action ->
                        add(ChromeFeature(action.label, action.primary) {
                            action.onClick(); actions.onInteraction()
                        })
                    }
                    // 手机端特有入口：竖屏精简后仍保留（TV 点播底栏没有对应按钮）。
                    if (capabilities.mute) add(ChromeFeature("音量") {
                        actions.onMute(); state.interaction++
                    })
                    // 手机端调试入口：竖屏精简后这一项仍然保留（替代原来的缓冲档位按钮）。
                    capabilities.onToggleDebug?.let { cb ->
                        add(ChromeFeature(
                            label = if (capabilities.debugActive) "调试·开" else "调试",
                            selected = capabilities.debugActive,
                        ) {
                            cb(); actions.onInteraction()
                        })
                    }
                    // 「一起看」重连档位按钮（斗鱼/虎牙）：仅对应房间注入，竖屏保留，循环切换即时生效。
                    capabilities.onCycleTuning?.let { cb ->
                        add(ChromeFeature(
                            label = capabilities.tuningLabel ?: "重连档位",
                            selected = false,
                        ) {
                            cb(); actions.onInteraction()
                        })
                    }
                } }
                // v1.0.69 双端按钮样式统一：功能行同样复用 TV 点播 ControlButton
                // （透明底文字按钮，激活/面板打开态用白底胶囊 primary 表达），
                // 横向滚动兜底按钮溢出，与 TV compact 行为一致。
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    features.forEach { feature ->
                        ControlButton(text = feature.label, onClick = feature.onClick, primary = feature.selected)
                    }
                }
            }
        }
        // 横屏全屏：面板改为右侧抽屉，独立于底栏，避免被底栏挤压裁切。
        if (!portrait && state.panel != PlayerPanel.None) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { state.closePanel() },
            )
            PlayerChromeMobilePanel(
                section = state.panel,
                data = staticData,
                capabilities = panelCapabilities,
                actions = actions,
                onClose = { state.closePanel() },
                onOpenPanel = { state.openPanel(it) },
                onOpenLinePanel = { state.closePanel(); actions.onOpenLinePanel() },
                episodeSortReverse = episodeSortReverse,
                onSortReverse = onSortReverse,
                introSkipSeconds = introSkipSeconds,
                outroSkipSeconds = outroSkipSeconds,
                onIntroSkip = onIntroSkip,
                onOutroSkip = onOutroSkip,
                sideSheet = true,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.46f),
            )
        }
    }
}

private data class ChromeFeature(
    val label: String,
    val selected: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 触摸端顶栏：返回 / 标题 / 全屏 / 锁定。
 *
 * 单独成函数是为了配合 staticData：进度 tick 时参数全部等值，
 * 整个顶栏（含渐变背景）跳过重组，不再每 250ms 重建一次。
 *
 * 按钮全部改为胶囊底 + ≥48dp 触摸目标：此前「返回」是无底色 TextButton，
 * 内边距小、又贴在状态栏渐变上，经常点不中（用户反馈）。
 */
@Composable
private fun TouchTopBar(
    data: PlayerChromeData,
    capabilities: PlayerChromeCapabilities,
    actions: PlayerChromeActions,
    state: PlayerChromeState,
    portrait: Boolean,
    modifier: Modifier = Modifier,
) {
    val episodeTitle = data.subtitle.orEmpty()
    val mobileType = LocalMobileTypography.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.92f), Color.Transparent))),
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 返回：胶囊底 + 最小 64dp 宽，明确可点区域。
            MobileChip(
                text = "返回",
                modifier = Modifier.widthIn(min = 64.dp),
                onClick = {
                    if (state.panel != PlayerPanel.None) state.closePanel() else actions.onBack()
                    state.interaction++
                },
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = data.title,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = mobileType.cardTitle,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (episodeTitle.isNotBlank()) {
                        Text(
                            text = episodeTitle,
                            color = Color.White.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = mobileType.caption,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (data.buffering) {
                        Text("缓冲中", color = TvColors.Success, style = mobileType.caption)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            if (capabilities.orientation) {
                // 全屏入口改为醒目文字按钮（原 ⛶ 图标太小、看不出可点）：
                // 白底黑字胶囊，在深色渐变顶栏上对比最强。
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .clickable(role = Role.Button) { actions.onOrientation(); state.interaction++ }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (portrait) "全屏" else "退出全屏",
                        color = Color.Black,
                        style = mobileType.button,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(6.dp))
            }
            if (capabilities.lock) {
                MobileChip(
                    text = "锁定",
                    modifier = Modifier.widthIn(min = 56.dp),
                    onClick = { state.locked = true; actions.onLockChange(true); state.interaction++ },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerChromePanel(
    state: PlayerChromeState,
    data: PlayerChromeData,
    capabilities: PlayerChromeCapabilities,
    actions: PlayerChromeActions,
    episodeSortReverse: Boolean,
    onSortReverse: () -> Unit,
    introSkipSeconds: Int,
    outroSkipSeconds: Int,
    onIntroSkip: (Int) -> Unit,
    onOutroSkip: (Int) -> Unit,
    modifier: Modifier,
) {
    val panel = state.panel
    if (panel == PlayerPanel.None) return
    if (panel == PlayerPanel.Skip) {
        SkipSettingsPanel(
            introSeconds = introSkipSeconds,
            outroSeconds = outroSkipSeconds,
            onIntroSkip = { onIntroSkip(it); state.interaction++ },
            onOutroSkip = { onOutroSkip(it); state.interaction++ },
            onClose = { state.closePanel() },
            modifier = modifier,
        )
        return
    }
    if (panel == PlayerPanel.Info) {
        PlayerInfoPanel(
            info = data.playbackInfo,
            decoderStrategy = data.decoderStrategy,
            fallbackKinds = data.decoderFallbackKinds,
            epgNow = data.epgNow,
            epgNext = data.epgNext,
            epgStale = data.epgStale,
            hasEpg = data.hasEpg,
            playbackUserAgent = data.playbackUserAgent,
            playbackReferer = data.playbackReferer,
            onClose = { state.closePanel() },
            modifier = modifier,
        )
        return
    }
    if (panel == PlayerPanel.Url) {
        PlayerUrlPanel(
            urls = data.playbackUrls,
            onClose = { state.closePanel() },
            modifier = modifier,
        )
        return
    }
    if (panel == PlayerPanel.Settings) {
        PlayerSettingsPanel(
            capabilities = capabilities,
            data = data,
            actions = actions,
            onOpenPanel = { target -> state.openPanel(target) },
            onClose = { state.closePanel() },
            modifier = modifier,
            onOpenLineOverlay = { state.closePanel(); actions.onOpenLinePanel() },
        )
        return
    }
    // 排序结果只用于「展示顺序」，所有回传都用原始下标：
    // 线路名可能重复（同为「备用线路」），按对象相等去反查会切错线路。
    val orderedIndexes = remember(data.sources, data.sourceLatencies) {
        sortByLatency(data.sources.indices.toList(), data.sourceLatencies) { index ->
            data.sources[index].lineId
        }
    }
    // 选集面板的「倒序」此前只改了标题文案，列表本身仍按原始顺序渲染（详情页倒序、播放器不倒序）。
    // 这里与线路面板同口径：episodeOrder 只决定展示顺序，所有回传仍用原始下标。
    val episodeOrder = remember(data.episodes, episodeSortReverse) {
        if (episodeSortReverse) data.episodes.indices.reversed().toList() else data.episodes.indices.toList()
    }
    val subtitleOptions = remember(data.subtitleTracks) {
        listOf(
            PlayerChromeTrack(
                id = "",
                label = "关闭字幕",
                selected = data.subtitleTracks.none { it.selected },
            ),
        ) + data.subtitleTracks
    }
    // F-07：延迟档位配色从主题取一次，供纯函数拼装标签使用。
    val latencyColors = rememberLatencyColors()
    // 进度更新每 250ms 触发一次重组，但标签只依赖面板与列表引用；缓存避免重复 map。
    val labels: List<AnnotatedString> = remember(
        panel, data.episodes, episodeOrder, orderedIndexes, data.sources,
        data.sourceLatencies, data.audioTracks, subtitleOptions, data.qualities, latencyColors,
    ) {
        when (panel) {
            // 选集只显示剧集内容：源标题里的「1.」「第01集」前缀会与网格位置重复，
            // 显示成「1. 1.」这种编号叠编号。
            PlayerPanel.Episodes -> episodeOrder.map { index ->
                AnnotatedString(displayEpisodeTitle(data.episodes[index], index))
            }
            PlayerPanel.Sources -> orderedIndexes.map { sourceTabLabel(data.sources[it], data.sourceLatencies, latencyColors) }
            PlayerPanel.Quality -> data.qualities.map { AnnotatedString(it.label) }
            PlayerPanel.Audio -> data.audioTracks.map { AnnotatedString(it.label) }
            PlayerPanel.Subtitle -> subtitleOptions.map { AnnotatedString(it.label) }
        }
    }
    val selected = when (panel) {
        PlayerPanel.Episodes -> episodeOrder.indexOf(data.episodeIndex).coerceAtLeast(0)
        PlayerPanel.Sources -> orderedIndexes.indexOf(data.sourceIndex).coerceAtLeast(0)
        PlayerPanel.Quality -> data.qualities.indexOfFirst { it.selected }.coerceAtLeast(0)
        PlayerPanel.Audio -> data.audioTracks.indexOfFirst { it.selected }.coerceAtLeast(0)
        PlayerPanel.Subtitle -> subtitleOptions.indexOfFirst { it.selected }.coerceAtLeast(0)
    }
    // 轨道面板为空时给出明确提示，而不是留下一个空面板。
    val emptyTrackHint = when (panel) {
        PlayerPanel.Quality -> "当前视频没有可选清晰度".takeIf { data.qualities.isEmpty() }
        PlayerPanel.Audio -> "当前视频没有可用音轨".takeIf { data.audioTracks.isEmpty() }
        PlayerPanel.Subtitle -> "当前视频没有字幕轨道".takeIf { data.subtitleTracks.isEmpty() }
        else -> null
    }
    // 线路面板会按实测延迟重排，兜底切源后顺序/文案同样会变。若 effect 只看 panel + size，
    // 重排后下标没变就不会重跑，焦点会落到旧位置对应的按钮（甚至已不存在的按钮）。
    // 用「有序标签 + 当前选中位置 + 选中文案」拼确定性签名，任何重排/换标都触发重新定位。
    val focusSignature = remember(labels, panel, selected) {
        buildString {
            append(panel.name).append('\u0000').append(selected).append('\u0000')
            labels.forEachIndexed { index, label ->
                if (index > 0) append('\u0000')
                append(label.text)
            }
            append('\u0000').append(labels.getOrNull(selected)?.text.orEmpty())
        }
    }
    val pickerFocus = remember(focusSignature) { List(labels.size) { FocusRequester() } }
    val grid = rememberLazyGridState()
    // PA-4：线路面板按实测延迟重排会让 focusSignature 变化，但这不代表用户换了选中项。
    // 若每次重排都重新锚定到 selected，会把焦点从用户正在浏览的条目上抢走。
    // 记录锚定时的 panel/selected：仅首次组合或 selected 真正变化时重新锚定；
    // 重排导致面板失焦（焦点节点被销毁）时，把焦点交回原 focusedIndex。
    var anchoredPanel by remember { mutableStateOf<PlayerPanel?>(null) }
    var anchoredSelected by remember { mutableIntStateOf(-1) }
    var focusedIndex by remember { mutableIntStateOf(-1) }
    var panelHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(focusSignature, labels.size) {
        val firstAnchor = anchoredPanel != panel || anchoredSelected != selected
        anchoredPanel = panel
        anchoredSelected = selected
        val target = when {
            firstAnchor -> selected
            !panelHasFocus && focusedIndex in labels.indices -> focusedIndex
            else -> return@LaunchedEffect
        }
        if (firstAnchor) focusedIndex = target
        grid.scrollToItem(target.coerceIn(0, labels.lastIndex.coerceAtLeast(0)))
        // PA-5：重排后 pickerFocus 整体重建，requestFocus 可能早于新节点挂载而静默失败，
        // 与控制栏回焦（上方 restore 副作用）同款逐帧重试。
        for (attempt in 0..3) {
            if (runCatching { pickerFocus.getOrNull(target)?.requestFocus() == true }.getOrDefault(false)) break
            withFrameNanos { }
        }
    }
    Surface(modifier.fillMaxHeight(0.6f).onFocusChanged { panelHasFocus = it.hasFocus },
        color = Color(0xFA202020), contentColor = Color.White, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when (panel) {
                    PlayerPanel.Episodes -> "选择集数${if (episodeSortReverse) "（倒序）" else ""}"
                    PlayerPanel.Sources -> "选择线路 · 已按延迟排序"
                    PlayerPanel.Quality -> "选择清晰度 · 共 ${data.qualities.size} 档"
                    PlayerPanel.Audio -> "选择音轨 · 共 ${data.audioTracks.size} 条"
                    PlayerPanel.Subtitle -> "选择字幕 · 共 ${data.subtitleTracks.size} 条"
                }, Modifier.weight(1f))
                if (panel == PlayerPanel.Episodes) {
                    ControlButton("↕ 倒序", { onSortReverse(); state.interaction++ })
                }
                ControlButton("关闭", { state.closePanel() })
            }
            if (panel == PlayerPanel.Sources) {
                Text(
                    "绿 ≤300ms · 黄 ≤800ms · 红 >800ms；未测速线路排在已测线路之后",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                    // 小屏（compact TV）或大字号下单行会被裁切，允许换行并保留完整阈值参照。
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (emptyTrackHint != null) {
                Text(
                    emptyTrackHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                LazyVerticalGrid(GridCells.Adaptive(130.dp), state = grid,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(labels, key = { index, label -> "$index-$label" }) { index, label ->
                        // 线路面板已按延迟重排：必须按「原下标」回传，否则会切到另一条线路。
                        val realIndex = when (panel) {
                            PlayerPanel.Sources -> orderedIndexes[index]
                            PlayerPanel.Episodes -> episodeOrder.getOrElse(index) { index }
                            else -> index
                        }
                        val enabled = when (panel) {
                            PlayerPanel.Sources -> data.sourceEnabled.getOrNull(realIndex) ?: true
                            else -> true
                        }
                        ControlButton(if (index == selected) label.withSuffix(" ✓") else label, {
                            actions.onInteraction()
                            when (panel) {
                                PlayerPanel.Episodes -> actions.onSelectEpisode(realIndex)
                                PlayerPanel.Sources -> actions.onSelectSource(realIndex)
                                PlayerPanel.Quality -> actions.onSelectQuality(realIndex)
                                PlayerPanel.Audio -> data.audioTracks.getOrNull(realIndex)
                                    ?.let { actions.onSelectAudioTrack(it.id) }
                                PlayerPanel.Subtitle -> subtitleOptions.getOrNull(realIndex)
                                    ?.let { actions.onSelectSubtitleTrack(it.id) }
                            }
                            state.closePanel()
                        }, Modifier.focusRequester(pickerFocus[index])
                            .onFocusChanged { if (it.hasFocus) focusedIndex = index }, enabled)
                    }
                }
            }
            // #149/#364：字幕面板底部提供字号/背景调节，TV 焦点可按确认键即时切换。
            if (panel == PlayerPanel.Subtitle) {
                SubtitleStyleTvControls(onChanged = { state.interaction++ })
            }
        }
    }
}

/** 播放信息面板的一行：只读展示，不承载任何播放操作。 */
internal data class PlayerInfoRow(val label: String, val value: String)

/** 构造播放信息行：数据缺失一律显示「—」，不把哨兵值 0/-1 暴露给用户。 */
internal fun playerInfoRows(
    info: PlayerPlaybackInfo?,
    decoderStrategy: DecoderStrategy = DecoderStrategy.Auto,
    fallbackKinds: Set<DecoderTrackKind> = emptySet(),
    /** 直播节目单信息；点播页为 null，不渲染 EPG 行。 */
    epgNow: String? = null,
    epgNext: String? = null,
    epgStale: Boolean = false,
    /** 该频道是否存在节目单数据（主判定）；false 时不渲染 EPG 行（点播页默认）。 */
    hasEpg: Boolean = false,
    /** 当前实际生效的 EPG 源地址；电视直播页传入，其余页 null（默认）不渲染。 */
    epgUrl: String? = null,
    /** EPG 源来源标签（用户配置 / 源自带 / 内置默认 / 未设置）；与 [epgUrl] 同进同出。 */
    epgSourceLabel: String? = null,
    /** 当前播放请求下发的 User-Agent；点播页传入，其余页 null（默认）不渲染。 */
    playbackUserAgent: String? = null,
    /** 当前播放请求下发的 Referer；无 Referer 时 null 不渲染。 */
    playbackReferer: String? = null,
): List<PlayerInfoRow> {
    val decoder = info?.decoderName?.takeIf { it.isNotBlank() }
    val actualKind = decoder?.let(::decoderKindLabel)
    // 强制硬解/软解时按回落轨道分别标注：视频与音频都可能独立回落到另一侧。
    val videoFallback = decoderStrategy != DecoderStrategy.Auto &&
        DecoderTrackKind.Video in fallbackKinds
    val audioFallback = decoderStrategy != DecoderStrategy.Auto &&
        DecoderTrackKind.Audio in fallbackKinds
    return buildList {
        // 直播节目单：仅在「该频道有节目单数据」(hasEpg) 时渲染当前/下一档；
        // EPG 源地址行则只要 epgUrl 非空就展示——无节目单的频道也能看到地址存在性。
        // epgUrl/epgSourceLabel 由电视直播页传入；点播/平台直播传 null，两行均不出现。
        if (!epgUrl.isNullOrBlank() || !epgSourceLabel.isNullOrBlank()) {
            add(PlayerInfoRow("EPG 源", epgSourceLabel ?: "—"))
            add(PlayerInfoRow("EPG 地址", middleEllipsis(epgUrl ?: "—")))
        }
        if (hasEpg) {
            val nowLabel = epgNow?.let { if (epgStale) "$it~" else it } ?: "—"
            val nextLabel = epgNext ?: "—"
            add(PlayerInfoRow("节目单", if (epgStale) "有（已过期，重拉中）" else "有"))
            add(PlayerInfoRow("当前节目", nowLabel))
            add(PlayerInfoRow("下一档", nextLabel))
        }
        add(PlayerInfoRow("解码策略", decoderStrategy.displayName))
        if (!playbackUserAgent.isNullOrBlank()) add(PlayerInfoRow("请求 UA", playbackUserAgent))
        if (!playbackReferer.isNullOrBlank()) add(PlayerInfoRow("Referer", playbackReferer))
        add(PlayerInfoRow("分辨率", formatResolution(info?.videoWidth ?: 0, info?.videoHeight ?: 0)))
        add(PlayerInfoRow("解码器", decoder?.let { "$it · $actualKind" } ?: "—"))
        if (videoFallback) {
            val label = if (decoderStrategy == DecoderStrategy.HardwareOnly) {
                "强制硬解 · 实际软解（已回落）"
            } else {
                "强制软解 · 实际回退（无可用软解）"
            }
            add(PlayerInfoRow("视频回落", label))
        }
        if (audioFallback) {
            val label = if (decoderStrategy == DecoderStrategy.HardwareOnly) {
                "强制硬解 · 实际软解（已回落）"
            } else {
                "强制软解 · 实际回退（无可用软解）"
            }
            add(PlayerInfoRow("音频回落", label))
        }
        add(PlayerInfoRow("当前码率", formatBitrate(info?.currentBitrateBps ?: -1L)))
        add(PlayerInfoRow("平均码率", formatBitrate(info?.averageBitrateBps ?: -1L)))
        add(PlayerInfoRow("缓冲时长", formatDurationMs(info?.bufferedMs ?: -1L)))
        add(PlayerInfoRow("丢帧", formatFrameCount(info?.droppedFrames ?: -1L)))
        add(PlayerInfoRow("已解码帧", formatFrameCount(info?.decodedFrames ?: -1L)))
        add(PlayerInfoRow("首帧耗时", formatFirstFrame(info?.firstFrameMs ?: -1L)))
        add(PlayerInfoRow("错误码", info?.let { formatErrorCode(it.errorCode) } ?: "—"))
    }
}

/** TV 端播放信息面板：每行可聚焦，方向键逐项移动，列表随焦点自动滚动。 */
@Composable
private fun PlayerInfoPanel(
    info: PlayerPlaybackInfo?,
    decoderStrategy: DecoderStrategy,
    fallbackKinds: Set<DecoderTrackKind>,
    epgNow: String? = null,
    epgNext: String? = null,
    epgStale: Boolean = false,
    hasEpg: Boolean = false,
    epgUrl: String? = null,
    epgSourceLabel: String? = null,
    playbackUserAgent: String? = null,
    playbackReferer: String? = null,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = remember(
        info, decoderStrategy, fallbackKinds, epgNow, epgNext, epgStale, hasEpg, epgUrl,
        epgSourceLabel, playbackUserAgent, playbackReferer,
    ) {
        playerInfoRows(
            info, decoderStrategy, fallbackKinds, epgNow, epgNext, epgStale, hasEpg, epgUrl,
            epgSourceLabel, playbackUserAgent, playbackReferer,
        )
    }
    val listState = rememberLazyListState()
    val firstFocus = remember { FocusRequester() }
    Surface(
        modifier.fillMaxHeight(0.6f),
        color = Color(0xFA202020),
        contentColor = Color.White,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("播放信息", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ControlButton("关闭", onClose)
            }
            Text(
                "面板打开时每秒刷新，关闭后停止采样",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(vertical = 8.dp),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rows.forEachIndexed { index, row ->
                    item(key = index) {
                        if (index == 0) {
                            LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
                        }
                        PlayerInfoRowItem(
                            row = row,
                            modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerInfoRowItem(row: PlayerInfoRow, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    // 边框宽度与焦点色从主题令牌取值：切主题（默认↔影院）时与全站焦点框宽度/颜色一致，
    // 不再硬编码 2dp；idle 保持透明以不改变行布局。
    val focusTokens = LocalTvFocus.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .border(
                width = if (focused) focusTokens.ringWidth else 0.dp,
                color = if (focused) focusTokens.ringColor else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.label,
            modifier = Modifier.width(96.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.7f),
        )
        Text(
            text = row.value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 地址过长时保留头尾、中间省略；展开后展示完整内容。 */
internal fun middleEllipsis(text: String, maxChars: Int = 72): String {
    if (text.length <= maxChars || maxChars < 8) return text
    val head = maxChars / 2
    val tail = maxChars - head - 1
    return text.take(head) + "…" + text.takeLast(tail)
}

/**
 * TV 端播放器设置面板：设置键的统一入口，集中低频功能。
 *
 * 与底部按钮行不同，这里把「画面 / 音轨 / 字幕 / 跳过 / 信息 / 地址」等
 * 低频设置项收敛到一个面板，用户按遥控器设置键即可唤出并上下选择，
 * 避免先唤起控制条再横向滚动找按钮。选中项进入对应子面板。
 */
@Composable
private fun PlayerSettingsPanel(
    capabilities: PlayerChromeCapabilities,
    data: PlayerChromeData,
    actions: PlayerChromeActions,
    onOpenPanel: (PlayerPanel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** 设置面板「线路」项回调：页面自己的线路浮层（settingsLine 能力位）。 */
    onOpenLineOverlay: (() -> Unit)? = null,
) {
    val items = buildList {
        if ((capabilities.settingsLine || capabilities.lines) && onOpenLineOverlay != null) {
            // 直播页的线路浮层/循环换线是页面自有动作，不走内置 Sources 面板；线路入口不因设置键收编而丢失。
            add(PlayerSettingsItem("线路", "切换播放线路 / 候选", customAction = onOpenLineOverlay))
        } else if (capabilities.sources) {
            add(PlayerSettingsItem("线路", "切换播放线路 / 候选", PlayerPanel.Sources))
        }
        if (capabilities.episodes) {
            add(PlayerSettingsItem("选集", "切换当前剧集的集数", PlayerPanel.Episodes))
        }
        if (capabilities.qualities) {
            add(PlayerSettingsItem("清晰度", "切换当前视频清晰度", PlayerPanel.Quality))
        }
        if (capabilities.audioTracks) {
            add(PlayerSettingsItem("音轨", "选择音频轨道", PlayerPanel.Audio))
        }
        if (capabilities.subtitleTracks) {
            add(PlayerSettingsItem("字幕", "选择字幕轨道", PlayerPanel.Subtitle))
        }
        if (capabilities.resize) {
            add(
                PlayerSettingsItem(
                    "画面",
                    "当前：${data.resizeMode.displayName}，确认切换下一档",
                    customAction = { actions.onSelectResize(nextVideoScaleMode(data.resizeMode)) },
                    keepPanelOpen = true,
                )
            )
        }
        if (capabilities.speed) {
            add(
                PlayerSettingsItem(
                    "倍速",
                    "当前：${formatSpeedLabel(data.speed)}x，确认切换下一档",
                    customAction = { actions.onSelectSpeed(nextPlaybackSpeed(data.speed)) },
                    keepPanelOpen = true,
                )
            )
        }
        if (capabilities.skip) {
            add(PlayerSettingsItem("跳过", "配置跳过片头 / 片尾", PlayerPanel.Skip))
        }
        if (capabilities.info) {
            add(PlayerSettingsItem("播放信息", "解码器 / 码率 / 缓冲等", PlayerPanel.Info))
        }
        if (capabilities.url) {
            add(PlayerSettingsItem("播放地址", "查看当前播放 URL", PlayerPanel.Url))
        }
        if (capabilities.cast) {
            add(
                PlayerSettingsItem(
                    capabilities.castLabel ?: "投屏",
                    if (capabilities.castActive) "正在投屏，确认停止" else "投屏到局域网设备",
                    customAction = actions.onCast,
                    keepPanelOpen = true,
                )
            )
        }
        if (capabilities.favorite) {
            add(
                PlayerSettingsItem(
                    "收藏",
                    if (capabilities.favoriteSelected) "已收藏，确认取消" else "收藏当前内容",
                    customAction = actions.onFavorite,
                    keepPanelOpen = true,
                )
            )
        }
        capabilities.settingsActions.forEach { action ->
            add(
                PlayerSettingsItem(
                    label = action.label,
                    subtitle = action.description,
                    customAction = { action.onClick() },
                    keepPanelOpen = true,
                )
            )
        }
    }
    val firstFocus = rememberTvFocusRequest(key = Unit, delayMs = 60L, retries = 3)
    val listState = rememberLazyListState()
    Surface(
        modifier.fillMaxHeight(0.6f),
        color = Color(0xFA202020),
        contentColor = Color.White,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("播放器设置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ControlButton("关闭", onClose)
            }
            Text(
                "设置键唤出 · 上下选择 · 确认进入",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(vertical = 8.dp),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(items, key = { _, item -> item.label }) { index, item ->
                    SettingsRowItem(
                        item = item,
                        onSelect = {
                            // 页面自定义动作（线路浮层）先关设置面板再打开，保持单层浮层语义；
                            // 画面/倍速/投屏/收藏等直切项保留面板，便于连续调整。
                            if (item.customAction != null) {
                                if (!item.keepPanelOpen) onClose()
                                item.customAction()
                            } else {
                                item.target?.let(onOpenPanel)
                            }
                        },
                        modifier = if (index == 0) Modifier.then(firstFocus.anchor) else Modifier,
                    )
                }
            }
        }
    }
}

private data class PlayerSettingsItem(
    val label: String,
    val subtitle: String,
    /** 目标内置面板；与 [customAction] 二选一。 */
    val target: PlayerPanel? = null,
    /** 页面自定义动作（如打开直播页自己的线路浮层）；设置后忽略 [target]。 */
    val customAction: (() -> Unit)? = null,
    /** 自定义动作执行后保持设置面板打开（画面/倍速/投屏/收藏等直切项）。 */
    val keepPanelOpen: Boolean = false,
)

@Composable
private fun SettingsRowItem(
    item: PlayerSettingsItem,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    // 边框宽度与焦点色从主题令牌取值，与 PlayerInfoRowItem / 全站焦点框一致。
    val focusTokens = LocalTvFocus.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onSelect)
            .border(
                width = if (focused) focusTokens.ringWidth else 0.dp,
                color = if (focused) focusTokens.ringColor else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = item.label,
            modifier = Modifier.width(96.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.8f),
        )
        Text(
            text = item.subtitle,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.55f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "›",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.4f),
        )
    }
}

private fun copyPlaybackUrl(context: Context, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("playback_url", url))
}

/** TV 端播放地址面板：逐行可聚焦，聚焦即展开完整地址，复制按钮给出面板内反馈。 */
@Composable
private fun PlayerUrlPanel(
    urls: List<PlayerChromeUrl>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val firstFocus = rememberTvFocusRequest(key = Unit)
    var expandedIndex by remember { mutableIntStateOf(-1) }
    var feedback by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(3_000L)
            feedback = null
        }
    }
    Surface(
        modifier.fillMaxHeight(0.6f),
        color = Color(0xFA202020),
        contentColor = Color.White,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("播放地址", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ControlButton(
                    "关闭",
                    onClose,
                    Modifier.then(if (urls.isEmpty()) firstFocus.anchor else Modifier),
                )
            }
            Text(
                "地址包含请求参数，仅在本机查看；日志仍按既定规则脱敏",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.padding(vertical = 8.dp),
            )
            if (urls.isEmpty()) {
                Text(
                    text = "暂无可查看的播放地址",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.6f),
                    // 空面板对屏幕阅读用户要明确播报「空」，与全站 EmptyState 的 liveRegion 口径一致。
                    modifier = Modifier.weight(1f).padding(top = 16.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    urls.forEachIndexed { index, item ->
                        item(key = index) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        width = 2.dp,
                                        color = if (expandedIndex == index) TvColors.Success else Color.Transparent,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = item.label,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.7f),
                                    )
                                    ControlButton("复制", {
                                        copyPlaybackUrl(context, item.url)
                                        // #205：播放/订阅地址为敏感链接，提示及时清理剪贴板。
                                        feedback = "已复制：${item.label}，含敏感链接，注意及时清理剪贴板"
                                    })
                                }
                                Text(
                                    text = if (expandedIndex == index) item.url else middleEllipsis(item.url),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        // 聚焦即展开完整地址：方向键逐行移动即可查看，不依赖触摸。
                                        .onFocusChanged { if (it.isFocused) expandedIndex = index }
                                        .then(if (index == 0) firstFocus.anchor else Modifier)
                                        .focusable()
                                        .padding(top = 6.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color.White.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }
            }
            Text(
                text = feedback ?: " ",
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.Success,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun PlayerChromeMobilePanel(
    section: PlayerPanel,
    data: PlayerChromeData,
    capabilities: PlayerChromeCapabilities,
    actions: PlayerChromeActions,
    onClose: () -> Unit,
    onOpenPanel: (PlayerPanel) -> Unit,
    onOpenLinePanel: () -> Unit,
    episodeSortReverse: Boolean,
    onSortReverse: () -> Unit,
    introSkipSeconds: Int,
    outroSkipSeconds: Int,
    onIntroSkip: (Int) -> Unit,
    onOutroSkip: (Int) -> Unit,
    /** 横屏全屏侧边抽屉：固定标题、内容区独立滚动、铺满高度。 */
    sideSheet: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val mobileType = LocalMobileTypography.current
    val outerScrollState = rememberScrollState()
    val bodyScrollState = rememberScrollState()
    val panelInteraction = remember { MutableInteractionSource() }
    Surface(
        color = if (sideSheet) Color(0xF21A1A1A) else Color(0xE61A1A1A),
        shape = if (sideSheet) {
            RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)
        } else {
            RoundedCornerShape(16.dp)
        },
        modifier = modifier,
    ) {
        Column(
            modifier = if (sideSheet) {
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = panelInteraction, indication = null) { onClose() }
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
            } else {
                Modifier
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.72f).dp)
                    .verticalScroll(outerScrollState)
                    .padding(16.dp)
            },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (section) {
                        PlayerPanel.Episodes -> "选集（共 ${data.episodes.size} 集）"
                        PlayerPanel.Sources -> "线路（共 ${data.sources.size} 条 · 按延迟排序）"
                        PlayerPanel.Quality -> "清晰度（共 ${data.qualities.size} 档）"
                        PlayerPanel.Audio -> "音轨（共 ${data.audioTracks.size} 条）"
                        PlayerPanel.Subtitle -> "字幕（共 ${data.subtitleTracks.size} 条）"
                        PlayerPanel.Skip -> "跳过片头/片尾"
                        PlayerPanel.Info -> "播放信息"
                        PlayerPanel.Url -> "播放地址"
                        PlayerPanel.Settings -> "播放器设置"
                        PlayerPanel.None -> ""
                    },
                    modifier = Modifier.weight(1f),
                    style = mobileType.playerPanelTitle,
                    color = Color.White.copy(alpha = 0.9f),
                )
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("收起", color = Color.White.copy(alpha = 0.75f), style = mobileType.chip)
                }
            }
            Column(
                modifier = if (sideSheet) {
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(bodyScrollState)
                } else {
                    Modifier.fillMaxWidth()
                },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            when (section) {
                PlayerPanel.Episodes -> {
                    val epList = if (episodeSortReverse) data.episodes.asReversed() else data.episodes
                    // 当前集在「可能已倒序」的列表里的下标。
                    val currentListIndex = if (episodeSortReverse) {
                        data.episodes.lastIndex - data.episodeIndex
                    } else {
                        data.episodeIndex
                    }.coerceIn(0, data.episodes.lastIndex.coerceAtLeast(0))
                    val epRowState = rememberLazyListState()
                    // 打开选集面板时直接定位到当前集（左边留两格上下文）；
                    // 否则百集剧要从第 1 集横滑几十次才能找到正在看的那集。
                    LaunchedEffect(section, currentListIndex, epList.size) {
                        if (currentListIndex in epList.indices) {
                            epRowState.scrollToItem((currentListIndex - 2).coerceAtLeast(0))
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            MobileSortSegmented(
                                options = listOf("正序", "倒序"),
                                selectedIndex = if (episodeSortReverse) 1 else 0,
                                onSelect = { index ->
                                    if ((index == 1) != episodeSortReverse) onSortReverse()
                                },
                                modifier = Modifier.width(136.dp),
                                dark = true,
                            )
                        }
                        LazyRow(
                            state = epRowState,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(epList.size, key = { it }) { index ->
                                val realIndex = if (episodeSortReverse) data.episodes.lastIndex - index else index
                                MobileChip(
                                    // 只显示剧集内容：真实集数下标已由位置表达，
                                    // 再拼「1.」会和源标题自带的编号叠成「1. 1.」。
                                    text = displayEpisodeTitle(epList[index], realIndex),
                                    selected = realIndex == data.episodeIndex,
                                    onClick = { actions.onSelectEpisode(realIndex); onClose() },
                                )
                            }
                        }
                    }
                }
                PlayerPanel.Sources -> {
                    // 按实测延迟重排：排序结果只在这里用于展示，回传仍用「原下标」，
                    // 否则按排好的位置去切换会切到另一条线路。
                    val orderedIndexes = sortByLatency(data.sources.indices.toList(), data.sourceLatencies) { index ->
                        data.sources[index].lineId
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "绿 ≤300ms · 黄 ≤800ms · 红 >800ms；未测速线路排在已测线路之后",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.6f),
                            // 与上方 Sources 面板同口径：小屏/大字号下允许换行，保留完整阈值参照。
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sourceRowState = rememberLazyListState()
                        val selectedPosition = orderedIndexes.indexOf(data.sourceIndex).coerceAtLeast(0)
                        LaunchedEffect(section, selectedPosition, orderedIndexes.size) {
                            if (selectedPosition in orderedIndexes.indices) {
                                sourceRowState.scrollToItem((selectedPosition - 1).coerceAtLeast(0))
                            }
                        }
                        LazyRow(
                            state = sourceRowState,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(orderedIndexes.size, key = { orderedIndexes[it] }) { position ->
                                val index = orderedIndexes[position]
                                val source = data.sources[index]
                                val tier = lineLatencyTier(
                                    data.sourceLatencies[source.lineId],
                                    data.sourceLatencies.containsKey(source.lineId),
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    MobileChip(
                                        text = sourceTabLabel(source, data.sourceLatencies, rememberLatencyColors()),
                                        selected = index == data.sourceIndex,
                                        onClick = { actions.onSelectSource(index); onClose() },
                                    )
                                    // 阈值标志：颜色 + 读屏文案，色弱用户同样能判断快慢。
                                    LatencyTierDot(tier)
                                }
                            }
                        }
                    }
                }
                PlayerPanel.Quality -> {
                    if (data.qualities.isEmpty()) {
                        Text(
                            "当前视频没有可选清晰度。",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.6f),
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(data.qualities.size, key = { it }) { index ->
                                val track = data.qualities[index]
                                MobileChip(
                                    text = track.label,
                                    selected = track.selected,
                                    onClick = { actions.onSelectQuality(index); onClose() },
                                )
                            }
                        }
                    }
                }
                PlayerPanel.Skip -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("开始跳过：每次开播自动跳过片头", style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f))
                    MobileSkipOptionRow(introSkipOptions, introSkipSeconds, onIntroSkip)
                    Text("结束跳过：距离片尾还剩指定秒数时自动下一集", style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f))
                    MobileSkipOptionRow(outroSkipOptions, outroSkipSeconds, onOutroSkip)
                    Text("设置会立即保存，对之后播放的集数生效。", style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.5f))
                    Text("提示：片头 + 片尾超过单集时长时跳过不会生效（避免在区间内来回跳）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = TvColors.Warning)
                }
                PlayerPanel.Audio -> if (data.audioTracks.isEmpty()) {
                    Text("当前视频没有可用音轨，将使用默认音轨。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f))
                } else {
                    val audioRowState = rememberLazyListState()
                    val selectedAudioIndex = data.audioTracks.indexOfFirst { it.selected }.coerceAtLeast(0)
                    LaunchedEffect(section, selectedAudioIndex, data.audioTracks.size) {
                        if (selectedAudioIndex in data.audioTracks.indices) {
                            audioRowState.scrollToItem(selectedAudioIndex)
                        }
                    }
                    LazyRow(
                        state = audioRowState,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(data.audioTracks.size, key = { data.audioTracks[it].id }) { index ->
                            val track = data.audioTracks[index]
                            MobileChip(
                                text = track.label,
                                selected = track.selected,
                                onClick = { actions.onSelectAudioTrack(track.id); onClose() },
                            )
                        }
                    }
                }
                PlayerPanel.Subtitle -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (data.subtitleTracks.isEmpty()) {
                        Text("当前视频没有字幕轨道。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f))
                    } else {
                        val subtitleRowState = rememberLazyListState()
                        val selectedSubtitleIndex = data.subtitleTracks.indexOfFirst { it.selected }
                        val targetSubtitlePosition = if (selectedSubtitleIndex >= 0) selectedSubtitleIndex + 1 else 0
                        LaunchedEffect(section, targetSubtitlePosition, data.subtitleTracks.size) {
                            subtitleRowState.scrollToItem(targetSubtitlePosition.coerceAtLeast(0))
                        }
                        LazyRow(
                            state = subtitleRowState,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            item(key = "subtitle-off") {
                                MobileChip(
                                    text = "关闭字幕",
                                    selected = selectedSubtitleIndex < 0,
                                    onClick = { actions.onSelectSubtitleTrack(""); onClose() },
                                )
                            }
                            items(data.subtitleTracks.size, key = { data.subtitleTracks[it].id }) { index ->
                                val track = data.subtitleTracks[index]
                                MobileChip(
                                    text = track.label,
                                    selected = track.selected,
                                    onClick = { actions.onSelectSubtitleTrack(track.id); onClose() },
                                )
                            }
                        }
                    }
                    // #149/#364：字幕字号/背景调节，点选即在画面上生效。
                    SubtitleStyleMobileControls()
                }
                PlayerPanel.Info -> {
                    val infoRows = remember(
                        data.playbackInfo,
                        data.decoderStrategy,
                        data.decoderFallbackKinds,
                        data.epgNow,
                        data.epgNext,
                        data.epgStale,
                        data.hasEpg,
                        data.epgUrl,
                        data.epgSourceLabel,
                        data.playbackUserAgent,
                        data.playbackReferer,
                    ) {
                        playerInfoRows(
                            data.playbackInfo,
                            data.decoderStrategy,
                            data.decoderFallbackKinds,
                            data.epgNow,
                            data.epgNext,
                            data.epgStale,
                            data.hasEpg,
                            data.epgUrl,
                            data.epgSourceLabel,
                            data.playbackUserAgent,
                            data.playbackReferer,
                        )
                    }
                    // 信息行可能超出一屏：限制高度并允许滚动，不挤压上方的进度与功能行。
                    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.58f).dp
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxHeight)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        infoRows.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = row.label,
                                    modifier = Modifier.width(88.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f),
                                )
                                Text(
                                    text = row.value,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.92f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            text = "面板打开时每秒刷新，关闭后停止采样。",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.5f),
                        )
                    }
                }
                PlayerPanel.Url -> {
                    val context = LocalContext.current
                    // 同一时间只展开一条地址，避免长地址把面板撑满；用下标+URL 作 key，同名地址不会互相展开。
                    var expandedKey by remember { mutableStateOf<String?>(null) }
                    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.58f).dp
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxHeight)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (data.playbackUrls.isEmpty()) {
                            Text(
                                text = "暂无可查看的播放地址",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.6f),
                                // 空面板明确播报「空」，与全站 EmptyState 的 liveRegion 口径一致。
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        data.playbackUrls.forEachIndexed { index, item ->
                            val itemKey = "$index:${item.url}"
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .padding(10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = item.label,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.7f),
                                    )
                                    TextButton(
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        onClick = {
                                            copyPlaybackUrl(context, item.url)
                                            // #205：播放/订阅地址为敏感链接，提示及时清理剪贴板。
                                            Toast.makeText(context, "已复制：${item.label}，含敏感链接，注意及时清理剪贴板", Toast.LENGTH_SHORT).show()
                                        },
                                    ) {
                                        Text("复制", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Text(
                                    text = if (expandedKey == itemKey) {
                                        item.url
                                    } else {
                                        middleEllipsis(item.url, maxChars = 64)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        // 地址本身就是可点击区域，原 top 4dp 内边距只有约 24dp 高，
                                        // 补足到 48dp 热区并给读屏一个按钮角色与展开状态。
                                        .clickable(role = Role.Button) {
                                            expandedKey = if (expandedKey == itemKey) null else itemKey
                                        }
                                        .semantics {
                                            stateDescription = if (expandedKey == itemKey) "已展开" else "已收起"
                                        }
                                        .padding(vertical = 14.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color.White.copy(alpha = 0.88f),
                                )
                            }
                        }
                        Text(
                            text = "点击地址可展开/收起完整内容",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.5f),
                        )
                    }
                }
                PlayerPanel.Settings -> {
                    val items = buildList {
                        if (capabilities.settingsLine || capabilities.lines) {
                            add("线路" to onOpenLinePanel)
                        } else if (capabilities.sources) {
                            add("线路" to { onOpenPanel(PlayerPanel.Sources) })
                        }
                        if (capabilities.episodes) add("选集" to { onOpenPanel(PlayerPanel.Episodes) })
                        if (capabilities.qualities) add("清晰度" to { onOpenPanel(PlayerPanel.Quality) })
                        if (capabilities.audioTracks) add("音轨" to { onOpenPanel(PlayerPanel.Audio) })
                        if (capabilities.subtitleTracks) add("字幕" to { onOpenPanel(PlayerPanel.Subtitle) })
                        if (capabilities.resize) add("画面" to {
                            actions.onSelectResize(nextVideoScaleMode(data.resizeMode))
                            actions.onInteraction()
                        })
                        if (capabilities.speed) add("倍速" to {
                            actions.onSelectSpeed(nextPlaybackSpeed(data.speed))
                            actions.onInteraction()
                        })
                        if (capabilities.skip) add("跳过" to { onOpenPanel(PlayerPanel.Skip) })
                        if (capabilities.info) add("播放信息" to { onOpenPanel(PlayerPanel.Info) })
                        if (capabilities.url) add("播放地址" to { onOpenPanel(PlayerPanel.Url) })
                        if (capabilities.cast) add("投屏" to {
                            actions.onCast()
                            actions.onInteraction()
                        })
                        if (capabilities.favorite) add("收藏" to {
                            actions.onFavorite()
                            actions.onInteraction()
                        })
                        if (capabilities.mute) add("音量" to {
                            actions.onMute()
                            actions.onInteraction()
                        })
                        capabilities.onToggleDebug?.let { cb ->
                            add((if (capabilities.debugActive) "调试·开" else "调试") to {
                                cb()
                                actions.onInteraction()
                            })
                        }
                        capabilities.onCycleTuning?.let { cb ->
                            add((capabilities.tuningLabel ?: "重连档位") to {
                                cb()
                                actions.onInteraction()
                            })
                        }
                        capabilities.actions.forEach { action ->
                            add(action.label to {
                                action.onClick()
                                actions.onInteraction()
                            })
                        }
                    }.distinctBy { it.first }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (items.isEmpty()) {
                            Text(
                                "当前播放页没有可配置项。",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                            )
                        }
                        val columns = if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
                        items.chunked(columns).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                rowItems.forEach { (label, action) ->
                                    MobileChip(
                                        text = label,
                                        modifier = Modifier.weight(1f),
                                        onClick = action,
                                    )
                                }
                                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                PlayerPanel.None -> Unit
            }
            }
        }
    }
}

@Composable
internal fun ControlButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    horizontalPadding: Dp = 18.dp,
) {
    ControlButton(AnnotatedString(text), onClick, modifier, enabled, primary, horizontalPadding = horizontalPadding)
}

@Composable
internal fun ControlButton(
    text: AnnotatedString,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    minHeight: Dp = 48.dp,
    /**
     * 横向内边距。默认 18dp 适合 TV 大屏单行按钮；竖版手机把 5 个传输键等分一排时
     * 需要收紧到 6dp，否则文字两侧留白会把按钮撑出屏幕。
     */
    horizontalPadding: Dp = 18.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (primary) 24.dp else 10.dp)
    // 焦点环宽度/颜色从主题令牌取值：切主题（默认↔影院）时与全站按钮焦点框一致，
    // 不再硬编码 2dp + 固定 FocusRing。ControlButton 是播放器全站按钮的统一焦点环，
    // 收编进 LocalTvFocus 后随主题换宽换色（P2-3 收尾项）。
    val focusTokens = LocalTvFocus.current
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.heightIn(min = minHeight).onFocusChanged { focused = it.isFocused }
            .border(
                width = if (focused && enabled) focusTokens.ringWidth else 0.dp,
                color = if (focused && enabled) focusTokens.ringColor else Color.Transparent,
                shape = shape,
            ),
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = when { primary -> Color.White; focused -> Color.White.copy(alpha = 0.18f); else -> Color.Transparent },
            contentColor = if (primary) TvColors.Background else TvColors.TextPrimary.copy(alpha = 0.9f),
            disabledContainerColor = Color.Transparent, disabledContentColor = Color.White.copy(alpha = 0.5f),
        ),
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 8.dp),
    ) {
        Text(
            text = text,
            maxLines = 1,
            style = if (LocalTouchMode.current) LocalMobileTypography.current.playerControl else MaterialTheme.typography.labelLarge,
        )
    }
}

/** #149/#364：TV 字幕样式调节（字号 + 背景），挂在字幕轨道面板底部，按确认键即时生效。 */
@Composable
private fun SubtitleStyleTvControls(onChanged: () -> Unit) {
    val style = SubtitleStyleController.style
    Text(
        text = "字幕样式",
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.7f),
        modifier = Modifier.padding(top = 8.dp),
    )
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SubtitleViewStyle.FONT_SCALE_STEPS.forEach { step ->
            ControlButton(
                text = subtitleScaleLabel(step),
                onClick = { SubtitleStyleController.setFontSizeScale(step); onChanged() },
                primary = style.fontSizeScale == step,
            )
        }
    }
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SubtitleBackground.entries.forEach { background ->
            ControlButton(
                text = subtitleBackgroundLabel(background),
                onClick = { SubtitleStyleController.setBackground(background); onChanged() },
                primary = style.background == background,
            )
        }
    }
}

/** #149/#364：手机字幕样式调节（字号 + 背景），与字幕轨道选择同一面板。 */
@Composable
private fun SubtitleStyleMobileControls() {
    val style = SubtitleStyleController.style
    val mobileType = LocalMobileTypography.current
    Text(
        text = "字幕样式",
        style = mobileType.secondary,
        color = Color.White.copy(alpha = 0.6f),
    )
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SubtitleViewStyle.FONT_SCALE_STEPS.forEach { step ->
            MobileChip(
                text = subtitleScaleLabel(step),
                selected = style.fontSizeScale == step,
                onClick = { SubtitleStyleController.setFontSizeScale(step) },
            )
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SubtitleBackground.entries.forEach { background ->
            MobileChip(
                text = subtitleBackgroundLabel(background),
                selected = style.background == background,
                onClick = { SubtitleStyleController.setBackground(background) },
            )
        }
    }
}

@Composable
private fun SkipSettingsPanel(
    introSeconds: Int,
    outroSeconds: Int,
    onIntroSkip: (Int) -> Unit,
    onOutroSkip: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = rememberTvFocusRequest(key = Unit)
    Surface(modifier, color = Color(0xFA202020), contentColor = Color.White, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("跳过设置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ControlButton("关闭", onClose)
            }
            Text("开始跳过：每次开播自动跳过片头", style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f))
            SkipOptionRow(introSkipOptions, introSeconds, onIntroSkip, firstFocus.requester)
            Text("结束跳过：距离片尾还剩这么多秒时自动下一集", style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f))
            SkipOptionRow(outroSkipOptions, outroSeconds, onOutroSkip)
            Text("设置会立即保存，对之后播放的集数生效。", style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.55f))
            // 片头+片尾区间重叠时跳过不动作：提前说明，避免用户设置了 60s+90s 却毫无反馈。
            Text("提示：片头 + 片尾超过单集时长时跳过不会生效（避免在区间内来回跳）。",
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.Warning)
        }
    }
}

@Composable
private fun SkipOptionRow(
    options: List<Int>,
    current: Int,
    onSelect: (Int) -> Unit,
    firstFocus: FocusRequester? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { index, seconds ->
            val label = if (seconds == 0) "关闭" else "${seconds}秒"
            ControlButton(
                text = if (current == seconds) "$label ✓" else label,
                onClick = { onSelect(seconds) },
                modifier = if (index == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

@Composable
private fun MobileSkipOptionRow(
    options: List<Int>,
    current: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { seconds ->
            val label = if (seconds == 0) "关闭" else "${seconds}秒"
            MobileChip(
                text = if (current == seconds) "$label ✓" else label,
                selected = current == seconds,
                onClick = { onSelect(seconds) },
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileProgressRow(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    onScrubbing: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
) {
    var preview by remember { mutableStateOf<Float?>(null) }
    val maxValue = durationMs.coerceAtLeast(1L).toFloat()
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = formatPlayerTime(preview?.toLong() ?: positionMs),
            modifier = Modifier.widthIn(min = 52.dp),
            style = timeStyle,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 1,
        )
        Slider(
            value = (preview ?: positionMs.toFloat()).coerceIn(0f, maxValue),
            onValueChange = { preview = it; onScrubbing(true) },
            onValueChangeFinished = {
                preview?.let { onSeek(it.toLong()) }
                preview = null
                // 与 TV 进度条一致：拖动期间暂停控件自动隐藏，松手才恢复计时。
                onScrubbing(false)
            },
            valueRange = 0f..maxValue,
            enabled = durationMs > 0,
            thumb = {
                Box(modifier = Modifier.size(16.dp).background(Color.White, CircleShape))
            },
            track = { slider ->
                val fraction = ((slider.value - slider.valueRange.start) /
                    (slider.valueRange.endInclusive - slider.valueRange.start).coerceAtLeast(1f)).coerceIn(0f, 1f)
                val durMs = durationMs.coerceAtLeast(1L).toFloat()
                val bufferedEnd = ((positionMs + bufferedMs) / durMs).coerceIn(0f, 1f)
                val progressColor2 = TvColors.Success
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val center = size.height / 2
                    drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, center), Offset(size.width, center), size.height, StrokeCap.Round)
                    // 缓冲段与 TV 进度条同一配色（alpha 0.45 叠加轨道后 ≈0.5，肉眼可分）。
                    drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, center), Offset(size.width * bufferedEnd, center), size.height, StrokeCap.Round)
                    drawLine(progressColor2, Offset(0f, center), Offset(size.width * fraction, center), size.height, StrokeCap.Round)
                }
            },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        )
        Text(
            text = if (durationMs > 0) formatPlayerTime(durationMs) else "--:--",
            modifier = Modifier.widthIn(min = 52.dp),
            style = timeStyle,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 1,
        )
    }
}

@Composable
private fun MobileChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    MobileChip(
        text = AnnotatedString(text),
        modifier = modifier,
        selected = selected,
        enabled = enabled,
        onClick = onClick,
    )
}

/**
 * 富文本版本：线路名后的延迟标注需要按阈值着色。
 *
 * 选中态底色是亮绿，此时再叠一层绿/黄标注会看不清，因此选中时统一用深色前景，
 * 只保留文字信息（阈值本身由文案与圆点表达，不依赖颜色）。
 */
@Composable
private fun MobileChip(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    selected -> TvColors.Success
                    enabled -> Color.White.copy(alpha = 0.14f)
                    else -> Color.White.copy(alpha = 0.05f)
                },
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (selected) "已选中" else "未选中" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            // 选中（亮绿底）或禁用时丢掉分段颜色，只保留纯文本：
            // 否则绿底上的绿字几乎看不见，阈值信息就丢了。
            text = if (selected || !enabled) AnnotatedString(text.text) else text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = mobileType.playerControl,
            color = when {
                !enabled -> Color.White.copy(alpha = 0.32f)
                selected -> TvColors.Background
                else -> Color.White.copy(alpha = 0.92f)
            },
        )
    }
}

private fun sourceTabLabel(source: PlayerChromeSource, latencies: Map<String, Long?>, colors: LatencyColors): AnnotatedString {
    val tested = source.lineId.isNotBlank() && latencies.containsKey(source.lineId)
    val latency = latencies[source.lineId]
    val tier = lineLatencyTier(latency, tested)
    return buildAnnotatedString {
        append(source.name)
        if (tested) {
            append(" · ")
            withStyle(SpanStyle(color = latencyTierColor(tier, colors))) {
                // 只写毫秒数时用户还得自己记阈值；同时给出档位名，一眼判断快慢。
                append(latency?.let { "${it}ms · ${lineLatencyTierLabel(tier)}" } ?: lineLatencyTierLabel(tier))
            }
        }
    }
}

/**
 * 三色阈值标志的颜色：绿 ≤300ms、黄 ≤800ms、红 >800ms；未测速/超时用中性色。
 * F-07：颜色由调用方从主题语义色（Success/Warning/Danger）传入，不再写死十六进制；
 * 保持纯函数形态以便在 remember/map 等非 @Composable 上下文中使用。
 */
private fun latencyTierColor(tier: LineLatencyTier, colors: LatencyColors): Color = when (tier) {
    LineLatencyTier.Fast -> colors.fast
    LineLatencyTier.Medium -> colors.medium
    LineLatencyTier.Slow -> colors.slow
    LineLatencyTier.Timeout -> colors.neutral
    LineLatencyTier.Untested -> colors.neutral
}

/** F-07：延迟档位配色，由 @Composable 侧一次性从主题取好后传入纯函数。 */
private data class LatencyColors(val fast: Color, val medium: Color, val slow: Color, val neutral: Color)

@Composable
private fun rememberLatencyColors(): LatencyColors = LatencyColors(
    fast = TvColors.Success,
    medium = TvColors.Warning,
    slow = TvColors.Danger,
    neutral = TvColors.TextTertiary,
)

/**
 * 线路行前的圆形阈值标志。
 * 颜色只是辅助：读屏与色弱用户通过 [LineLatencyTier] 的语义标签判断，
 * 因此这里补一条 contentDescription，而不是画个色块了事。
 */
@Composable
private fun LatencyTierDot(tier: LineLatencyTier) {
    val color = latencyTierColor(tier, rememberLatencyColors())
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = lineLatencyTierLabel(tier) },
    )
}

private fun AnnotatedString.withSuffix(suffix: String): AnnotatedString = buildAnnotatedString {
    append(this@withSuffix)
    append(suffix)
}
