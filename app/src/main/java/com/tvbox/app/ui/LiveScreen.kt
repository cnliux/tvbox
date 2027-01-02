package com.tvbox.app.ui

import android.content.pm.ActivityInfo
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultHttpDataSource
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.DecoderStrategy
import com.tvbox.app.domain.LiveInfoBannerDuration
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.domain.effectiveDecoderStrategy
import com.tvbox.app.domain.partitionUserAgent
import com.tvbox.app.domain.sanitizedForHttp
import com.tvbox.app.domain.LiveChannelNumberMatch
import com.tvbox.app.domain.LiveLineFallbackReason
import com.tvbox.app.domain.PlaybackWatchdog
import com.tvbox.app.domain.PlaybackFailureKind
import com.tvbox.app.domain.PlayerSurface
import com.tvbox.app.domain.resolveVideoScaleMode
import com.tvbox.app.domain.liveVideoScaleKey
import com.tvbox.app.domain.PlaybackBufferDecision
import com.tvbox.app.domain.PlaybackBufferMonitor
import com.tvbox.app.domain.findLiveChannelsByNumberPrefix
import com.tvbox.app.domain.probeLiveLineMimeType
import com.tvbox.app.domain.resolveLiveChannelNumberTarget
import com.tvbox.app.domain.PlayerSpeedSetting
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.components.ErrorState
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.util.logSafeText
import com.tvbox.app.util.logSafeUrl
import kotlinx.coroutines.delay

/** 首帧看门狗轮询节拍：每秒检查一次是否超时未出帧。 */
private const val LIVE_FIRST_FRAME_WATCHDOG_INTERVAL_MS = 1_000L

/**
 * 电视直播页（电视专用）：DIYP 形态——沉浸式全屏播放，无常驻顶栏/底栏。
 *
 * 交互模型（参照 ZxxXinI/tvbox 与 DIYP 经典遥控语义）：
 * - 默认全屏播放；换台/换线时左上角浮出频道信息条（台标 + 频道号 + 名称 +
 *   线路 + EPG 正在播/下一档），按设置档位延时后淡出；
 * - 确认键呼出左侧频道菜单（分组列 + 频道列 + 右栏节目单），返回键收起；
 * - 左右切台、上下切线路（设置里可互换方向语义）；数字键直选频道；
 * - 菜单/设置键打开线路浮层（切线路 / 测速 / 收藏 / 解码切换 / 复制 URL）。
 *
 * 手机端直播交互在独立的 MobileLiveScreen；本文件只保留遥控器交互。
 */
@Composable
fun LiveScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val session = rememberPlaybackSession()
    BindPlaybackSession(session, null)
    // T3-24：直播页面 jank 采样——仅在前台时启动，避免后台无谓开销。
    val liveContext = LocalContext.current
    val appLive = remember { (liveContext.applicationContext as? com.tvbox.app.TvBoxApplication) }
    val liveLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        val tracker = appLive?.frameTracker ?: return@DisposableEffect onDispose {}
        val lifecycleOwner = liveLifecycleOwner
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) tracker.start()
            else if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) tracker.stop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            tracker.start()
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 兼容委托 getter 不支持智能转换，先取局部快照再判空。
    val liveError = state.liveError
    PageSurface { padding ->
        when {
            // 加载态用红色进度环（与直播页强调色一致），文案按"正在加载 <频道/直播源>"。
            state.liveLoading && state.liveChannels.isEmpty() -> LiveLoadingState(
                text = "正在加载直播源...",
                modifier = Modifier.padding(padding),
            )
            liveError != null -> ErrorState(
                message = liveError,
                onRetry = actions::refreshLive,
                modifier = Modifier.padding(padding),
            )
            // 没有频道不是网络错误：用空态给出「去设置/刷新」的出口，避免错误图标与「重试」误导。
            state.liveChannels.isEmpty() -> EmptyState(
                title = "没有可用直播频道",
                subtitle = "可在设置中添加或恢复直播源，然后刷新频道列表",
                actionLabel = "去设置",
                onAction = actions::openSettings,
                secondaryActionLabel = "刷新频道",
                onSecondaryAction = actions::refreshLive,
                modifier = Modifier.padding(padding),
            )
            else -> LivePlayerScreen(state = state, actions = actions, session = session)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun LivePlayerScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    session: PlaybackSession,
) {
    KeepScreenOnWhileVisible()
    val channels = state.liveChannels
    // 线路列表可能为空（异常源/状态恢复）：coerceIn(0, -1) 会直接抛异常导致播放页崩溃，
    // 这里给出可操作的错误态而不是黑屏或闪退。
    val currentChannel = channels.getOrNull(state.liveChannelIndex) ?: channels.lastOrNull()
    val currentLine = currentChannel?.lines?.getOrNull(state.liveLineIndex)
        ?: currentChannel?.lines?.firstOrNull()
    if (currentChannel == null || currentLine == null) {
        ErrorState(
            message = "当前频道没有可播放的线路，请刷新或更换直播源",
            onRetry = actions::refreshLive,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val latestLineUrl = rememberUpdatedState(currentLine.url)
    var showUrlOverlay by remember { mutableStateOf(false) }
    var showLineControl by remember { mutableStateOf(false) }
    var showSourceControl by remember { mutableStateOf(false) }
    // 画面比例按频道记忆；未记忆时回退设置里的全局默认值。
    val liveScaleContentKey = liveVideoScaleKey(currentChannel.groupName, currentChannel.name)
    val videoScaleMode = state.appSettings.resolveVideoScaleMode(liveScaleContentKey)
    // 线路兜底全部用尽后的兜底提示：避免黑屏时加载环无限旋转、用户没有可操作的出口。
    var streamBlocked by remember { mutableStateOf(false) }
    // 区分"取流失败 / 已建源未出帧 / 出帧后卡死"，UI 与日志分别对应。
    var blockedFailureKind by remember { mutableStateOf<PlaybackFailureKind?>(null) }

    val context = LocalContext.current
    // #280：电视端频道号搜索与手机端关键词搜索共用同一份历史。
    LiveChannelSearchHistory.attach(context)
    val activity = remember(context) { context.findActivity() }
    val isTelevision = state.effectiveDeviceMode == DeviceMode.Television
    val initialRequestedOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }
    // #54/#266 设备型号命中硬解白名单时强制硬解，否则沿用用户选择的解码策略。
    // 任务1 电视直播无声修复：把用户设置的音频输出档位传给播放器。默认 auto 时
    // AC3/EAC3/DTS 会走 HDMI 直通，遇到不支持这些编码的电视/功放就表现为「有画面没声音」；
    // 用户切到 stereo 档可禁用直通、强制解码为 PCM 恢复声音。
    val playbackHost = rememberPlaybackHost(
        decoderStrategy = state.appSettings.effectiveDecoderStrategy(),
        audioOutputMode = state.appSettings.audioOutputMode,
    )
    val player = playbackHost.player
    // 系统媒体键/耳机线控在应用未获焦时也能控制直播播放。
    rememberPlayerMediaSession(player = player)
    // 网页遥控：直播按播放器可 seek 窗口跳转（不可 seek 时忽略）；倍速持久化到设置，频道切换走遥控 action。
    rememberRemotePlaybackRegistration(
        host = playbackHost,
        control = object : RemotePlaybackRegistry.RemoteControl {
            override fun seekTo(positionMs: Long) {
                if (player.isCurrentMediaItemSeekable) player.seekTo(positionMs)
            }
            override fun setSpeed(speed: Float) = actions.updatePlaybackSpeed(PlayerSpeedSetting.clamp(speed))
            override fun setRepeat(enabled: Boolean) = Unit
        },
        title = currentChannel.name,
        subtitle = "${currentChannel.groupName} · 线路${state.liveLineIndex + 1}/${currentChannel.lines.size}",
        posterUrl = currentChannel.logo.takeIf { it.isNotBlank() },
        speed = state.playerSpeed,
    )
    val playerFocusRequester = remember { FocusRequester() }
    val blockedRetryFocus = remember { FocusRequester() }
    val urlCloseFocus = rememberTvFocusRequest(
        key = showUrlOverlay,
        enabled = showUrlOverlay,
        delayMs = 60L,
        retries = 3,
    )
    var focusRestoreNonce by remember { mutableIntStateOf(0) }

    // 浮层关闭后的焦点恢复：失败卡在场时优先回到「重试」，避免把焦点落回根节点导致确认键失效。
    fun restorePlayerFocus() {
        if (!isTelevision) return
        focusRestoreNonce++
        if (streamBlocked && runCatching { blockedRetryFocus.requestFocus() }.getOrDefault(false)) return
        runCatching { playerFocusRequester.requestFocus() }
    }
    BindPlaybackSession(session, player)
    HardwareDecoderFallbackToast()
    val bufferMonitor = remember {
        PlaybackBufferMonitor(
            continuousBufferThresholdMs = LIVE_CONTINUOUS_BUFFER_THRESHOLD_MS,
            frequentBufferWindowMs = LIVE_FREQUENT_BUFFER_WINDOW_MS,
            frequentBufferCount = LIVE_FREQUENT_BUFFER_COUNT,
            cumulativeBufferThresholdMs = LIVE_CUMULATIVE_BUFFER_THRESHOLD_MS,
        )
    }
    val playbackWatchdog = remember { PlaybackWatchdog() }
    var channelListVisible by remember { mutableStateOf(false) }
    var channelListInteraction by remember { mutableIntStateOf(0) }
    // PB-4：频道浮层当前层级（0=L1 分类，1=L2 频道）。必须提升到页面级，
    // 根节点路由才能按层级裁决 BACK「先回 L1 再关闭」；面板重建时复位到 L1。
    var channelPanelStage by remember { mutableIntStateOf(0) }

    var channelNumberInput by remember { mutableStateOf("") }
    var channelNumberNonce by remember { mutableIntStateOf(0) }
    var promptMessage by remember { mutableStateOf("") }
    var promptNonce by remember { mutableIntStateOf(0) }
    var promptVisible by remember { mutableStateOf(false) }
    var bufferingLineUrl by remember { mutableStateOf<String?>(null) }
    var bufferingCheckNonce by remember { mutableIntStateOf(0) }
    var automaticSwitchLineUrl by remember { mutableStateOf<String?>(null) }
    // 按线路暂存最近一次「建源 → 首帧」耗时，供线路浮层判断"慢在测速还是慢在出帧"。
    var lineFirstFrameMs by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    // #69 + #277：TV 端换台/换线时左上角浮出 DIYP 频道信息条；
    // 停留时长默认按设备模式（电视 4s / 手机 2s），设置里可覆盖为固定值。
    var switchBanner by remember { mutableStateOf<LiveChannel?>(null) }
    val bannerDurationMs = LiveInfoBannerDuration.resolve(
        configured = state.appSettings.liveInfoBannerDurationMs,
        isTelevision = isTelevision,
    )
    LaunchedEffect(state.liveChannelIndex, state.liveLineIndex, bannerDurationMs) {
        switchBanner = currentChannel
        delay(bannerDurationMs)
        switchBanner = null
    }
    // 信息条「正在播出」的剩余分钟按 20 秒节拍推进，避免长时间停留显示过期分钟数。
    var bannerTick by remember { mutableIntStateOf(0) }
    val bannerNowMs = remember(bannerTick) { System.currentTimeMillis() }
    LaunchedEffect(switchBanner) {
        if (switchBanner == null) return@LaunchedEffect
        while (true) {
            delay(CLOCK_REFRESH_INTERVAL_MS)
            bannerTick++
        }
    }
    // 播放器回调注册在 DisposableEffect(player) 里，只会捕获首次组合时的频道快照；
    // 换台后日志里的频道名/线路号会停留在旧值，排查时极易误判。改用更新态读取。
    val latestChannelLabel = rememberUpdatedState("${currentChannel.groupName}/${currentChannel.name}")
    val latestChannel = rememberUpdatedState(currentChannel)
    val latestLineIndex = rememberUpdatedState(state.liveLineIndex)
    val latestLineCount = rememberUpdatedState(currentChannel.lines.size)

    fun showPrompt(message: String) {
        promptMessage = message
        promptVisible = true
        promptNonce++
    }
    fun seekLiveBy(deltaMs: Long) {
        if (!player.isCurrentMediaItemSeekable) {
            showPrompt("当前直播不支持快进/快退")
            return
        }
        val duration = player.duration
        val max = if (duration == C.TIME_UNSET || duration <= 0L) Long.MAX_VALUE else duration
        val target = (player.currentPosition + deltaMs).coerceIn(0L, max)
        player.seekTo(target)
        showPrompt(if (deltaMs >= 0) "快进 ${deltaMs / 1000} 秒" else "快退 ${-deltaMs / 1000} 秒")
    }

    // 解码策略变化会重建播放器（换策略即重连当前线路），轻提示告知用户。
    var playerBuilt by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        if (playerBuilt) showPrompt("解码器已切换，正在重连当前线路")
        playerBuilt = true
    }

    fun showChannelList() {
        showLineControl = false
        showSourceControl = false
        channelPanelStage = 0
        channelListVisible = true
        channelListInteraction++
    }
    fun keepChannelListVisibleWhileBrowsing() {
        if (channelListVisible) channelListInteraction++
    }

    // 数字输入期间的即时匹配：输入 "0" 就列出所有 0 开头的频道，确认键直接进台。
    val numberMatches: List<LiveChannelNumberMatch> = remember(
        channels,
        channelNumberInput,
        state.appSettings.liveNumberSearchLimit,
    ) {
        findLiveChannelsByNumberPrefix(
            channels,
            channelNumberInput,
            limit = state.appSettings.liveNumberSearchLimit,
        )
    }
    val visibleNumberMatches = numberMatches.take(state.appSettings.liveNumberMatchRows)
    var numberMatchFocus by remember { mutableIntStateOf(0) }
    LaunchedEffect(channelNumberInput, visibleNumberMatches.size) {
        val exact = visibleNumberMatches.indexOfFirst { it.number.toString() == channelNumberInput }
        numberMatchFocus = exact.coerceAtLeast(0)
    }

    fun commitNumberInput(useFocusedMatch: Boolean) {
        val input = channelNumberInput
        if (input.isEmpty()) return
        // #280：频道号搜索提交后记入历史，再次搜索时可直接参考最近输入。
        LiveChannelSearchHistory.record(input)
        channelNumberInput = ""
        // 递增 nonce 立即取消旧的 2 秒定时器，避免提交后再次触发"无频道内容"。
        channelNumberNonce++
        numberMatchFocus = 0
        val target: Int? = if (useFocusedMatch) {
            visibleNumberMatches.getOrNull(numberMatchFocus)?.index
        } else {
            resolveLiveChannelNumberTarget(channels, input).takeIf { it >= 0 }
        }
        if (target == null) {
            showPrompt("无频道内容")
            return
        }
        actions.selectLiveChannel(target)
        channels.getOrNull(target)?.let { showPrompt(it.name) }
    }

    fun switchLiveLineAfterIssue(reason: LiveLineFallbackReason) {
        val lineUrl = latestLineUrl.value
        android.util.Log.w(
            LIVE_LOG_TAG,
            "【触发线路容错】reason=$reason channel=${latestChannelLabel.value}, currentLineIndex=${latestLineIndex.value}, totalLines=${latestLineCount.value}, currentUrl=${logSafeUrl(lineUrl)}, canPlay=${session.canPlay}"
        )
        if (!session.canPlay) {
            android.util.Log.w(LIVE_LOG_TAG, "【容错跳过】session.canPlay=false")
            return
        }
        if (latestLineCount.value <= 1 && reason == LiveLineFallbackReason.Error) {
            // 单线频道硬错误：走带耗尽判定的统一容错，而不是直接换台。直接
            // playNextLiveChannel() 会重置节流并清空耗尽标记——当直播源里全是单线频道
            // （或只有一个频道）时，会形成「报错→换台→再报错→再换台」的无限循环
            // （单频道时甚至换回自己），既刷日志又持续占用解码器，用户永远到不了
            // 线路用尽的阻断卡（与 MobileLiveScreen.switchLineAfterIssue 同一修复）。
            // advanceLiveLineAfterFailure 对单线路走「所有线路均不可用」分支返回 false，
            // 由下方统一兜底进入 streamBlocked 阻断态；退避窗口内则返回 true 原地重连。
            android.util.Log.w(
                LIVE_LOG_TAG,
                "【自动切换】单线频道硬错误，走统一容错门控 channel=${latestChannelLabel.value}",
            )
            if (!actions.advanceLiveLineAfterFailure(reason)) {
                blockedFailureKind = if (playbackWatchdog.hasFirstFrame) {
                    PlaybackFailureKind.Stalled
                } else {
                    PlaybackFailureKind.FirstFrameTimeout
                }
                streamBlocked = true
            }
            return
        }
        val result = actions.advanceLiveLineAfterFailure(reason)
        android.util.Log.i(LIVE_LOG_TAG, "【自动容错】advanceLiveLineAfterFailure($reason) result=$result")
        if (result) {
            // 主线路异常已自动切到备用线路：轻提示，避免用户误判卡死。
            showPrompt("主线路异常，已切换备用线路")
        } else {
            // 所有线路都试过仍无可用流：停止无限缓冲提示，交给用户选择重试或换台。
            blockedFailureKind = if (playbackWatchdog.hasFirstFrame) {
                PlaybackFailureKind.Stalled
            } else {
                PlaybackFailureKind.FirstFrameTimeout
            }
            streamBlocked = true
        }
    }

    fun handleBufferDecision(decision: PlaybackBufferDecision?) {
        if (decision != null) {
            switchLiveLineAfterIssue(LiveLineFallbackReason.Stall)
        }
    }

    // 返回键层级：数字输入 → 频道浮层 → URL 浮层 → 线路/直播源浮层 → 退出直播。
    // 遥控按键路径由 LiveRemoteKeyRouter 统一处理；这里负责系统返回键/手势返回，
    // 与路由共用同一套层级，浮层内部不再各自注册 BackHandler，避免双入口互相抢占。
    BackHandler {
        when {
            channelNumberInput.isNotEmpty() -> {
                channelNumberInput = ""
                channelNumberNonce++
            }
            channelListVisible -> {
                if (channelPanelStage == 1) {
                    channelPanelStage = 0
                } else {
                    channelListVisible = false
                    channelPanelStage = 0
                    restorePlayerFocus()
                }
            }
            showUrlOverlay -> {
                showUrlOverlay = false
                restorePlayerFocus()
            }
            showLineControl -> {
                showLineControl = false
                restorePlayerFocus()
            }
            showSourceControl -> {
                showSourceControl = false
                restorePlayerFocus()
            }
            else -> actions.goBack()
        }
    }

    DisposableEffect(activity, initialRequestedOrientation, isTelevision) {
        activity?.requestedOrientation = if (isTelevision) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose {
            activity?.requestedOrientation = initialRequestedOrientation
        }
    }

    DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e(
                    LIVE_LOG_TAG,
                    "【播放器错误】code=${error.errorCode}, name=${error.errorCodeName}, msg=${logSafeText(error.message)}, cause=${logSafeText(error.cause?.message)}, channel=${latestChannelLabel.value}, lineIndex=${latestLineIndex.value}, url=${logSafeUrl(latestLineUrl.value)}"
                )
                switchLiveLineAfterIssue(LiveLineFallbackReason.Error)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                android.util.Log.d(LIVE_LOG_TAG, "【播放就绪状态】playWhenReady=$playWhenReady, reason=$reason")
                if (!playWhenReady) {
                    bufferMonitor.onPaused()
                    playbackWatchdog.onPaused()
                    bufferingLineUrl = null
                }
            }

            override fun onRenderedFirstFrame() {
                // 与 STATE_READY 区分：READY 只代表解码器可接收数据，出帧才是真正有画面。
                playbackWatchdog.onFirstFrameRendered(System.currentTimeMillis())
                playbackWatchdog.firstFrameElapsedMs?.let { elapsed ->
                    val merged = lineFirstFrameMs + (latestLineUrl.value to elapsed)
                    lineFirstFrameMs = if (merged.size <= 64) merged else {
                        merged.entries.toList().takeLast(64).associate { it.key to it.value }
                    }
                }
                android.util.Log.i(
                    LIVE_LOG_TAG,
                    "【首帧渲染】channel=${latestChannelLabel.value}, lineIndex=${latestLineIndex.value}"
                )
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                android.util.Log.i(
                    LIVE_LOG_TAG,
                    "【视频尺寸】${videoSize.width}x${videoSize.height}, pixelRatio=${videoSize.pixelWidthHeightRatio}"
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) streamBlocked = false
                val stateName = when (playbackState) {
                    Player.STATE_IDLE -> "IDLE"
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> "READY"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "UNKNOWN"
                }
                android.util.Log.d(
                    LIVE_LOG_TAG,
                    "【播放状态】$stateName, playWhenReady=${player.playWhenReady}, position=${player.currentPosition}, buffered=${player.bufferedPercentage}%, url=${logSafeUrl(latestLineUrl.value)}"
                )
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        android.util.Log.w(LIVE_LOG_TAG, "【开始缓冲】channel=${latestChannelLabel.value}, lineIndex=${latestLineIndex.value}, url=${logSafeUrl(latestLineUrl.value)}")
                        handleBufferDecision(
                            bufferMonitor.onBuffering(
                                playWhenReady = player.playWhenReady,
                                nowMs = System.currentTimeMillis(),
                            ),
                        )
                        if (player.playWhenReady && bufferingLineUrl != latestLineUrl.value) {
                            bufferingLineUrl = latestLineUrl.value
                            bufferingCheckNonce++
                        }
                    }
                    Player.STATE_READY -> {
                        android.util.Log.i(LIVE_LOG_TAG, "【播放就绪】channel=${latestChannelLabel.value}, lineIndex=${latestLineIndex.value}, buffered=${player.bufferedPercentage}%, url=${logSafeUrl(latestLineUrl.value)}")
                        bufferingLineUrl = null
                        // 画面真正就绪后清零卡顿重试计数，避免跨频道累计导致提前换线。
                        actions.notifyLivePlaybackReady()
                        handleBufferDecision(
                            bufferMonitor.onReady(
                                playWhenReady = player.playWhenReady,
                                nowMs = System.currentTimeMillis(),
                            ).decision,
                        )
                    }
                    Player.STATE_ENDED -> {
                        PlayerLog.w(LIVE_LOG_TAG, "【播放结束】channel=${latestChannelLabel.value}, lineIndex=${latestLineIndex.value}, url=${logSafeUrl(latestLineUrl.value)}")
                        bufferingLineUrl = null
                        // 直播 ENDED 多为流被服务端正常关闭（token 到期），先原地重连同一条线路。
                        switchLiveLineAfterIssue(LiveLineFallbackReason.Ended)
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
        }
    }

    // DefaultMediaSourceFactory 内部会建 RenderersFactory：换台频繁时每次重建
    // 只是加重低端盒子 GC，跨换台复用实例、仅按线路替换数据源工厂即可。
    val liveMediaSourceFactory = remember(context) { DefaultMediaSourceFactory(context) }

    LaunchedEffect(
        player,
        state.live.channelIndex,
        state.liveLineIndex,
        currentLine.url,
        currentLine.headers.hashCode(),
        state.liveReconnectNonce,
    ) {
        // 频道/线路身份也必须参与 key：不同频道或不同线路可能共用同一个 URL
        // （同一地址配不同 Referer），只按 URL 比较会漏掉重新 setMediaSource，表现为换台后黑屏。
        // headers.hashCode() 覆盖「同 URL 不同 Referer/UA」场景：同一线路手动改 headers 也会触发重载。
        android.util.Log.d(
            LIVE_LOG_TAG,
            "【切换线路】channel=${currentChannel.name}, group=${currentChannel.groupName}, lineIndex=${state.liveLineIndex}, protocol=${currentLine.protocolHint}, headers=${currentLine.headers.keys}, nonce=${state.liveReconnectNonce}"
        )
        streamBlocked = false
        blockedFailureKind = null
        bufferMonitor.onMediaChanged()
        playbackWatchdog.onSourceRequested(System.currentTimeMillis())
        bufferingLineUrl = null
        automaticSwitchLineUrl = null
        // 逐线路下发 UA / Referer / Cookie：M3U 的 #EXTVLCOPT 头部只对所在那条线路生效，
        // 播放器若用全局默认 UA，虎牙/咪咕一类校验 Referer 的线路会直接 403 或黑屏。
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(LIVE_CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(LIVE_READ_TIMEOUT_MS)
        val safeHeaders = currentLine.headers.sanitizedForHttp()
        // User-Agent 属于 ExoPlayer 的受限请求头，走通用请求头会被静默丢弃，必须单独设置。
        // 优先级：线路自带 UA（#EXTVLCOPT 等）> 用户自定义 UA > 内置默认 UA。
        val (lineUserAgent, _) = safeHeaders.partitionUserAgent()
        httpFactory.setUserAgent(
            lineUserAgent ?: com.tvbox.app.domain.UserAgentSetting.resolve(state.appSettings.customUserAgent),
        )
        val otherHeaders = safeHeaders.filter { !it.key.equals("User-Agent", ignoreCase = true) }
        if (otherHeaders.isNotEmpty()) {
            httpFactory.setDefaultRequestProperties(otherHeaders)
        }
        // 复用组合级实例，仅按线路替换数据源工厂（UA/Referer/头部逐线路下发）。
        val mediaSourceFactory = liveMediaSourceFactory.setDataSourceFactory(httpFactory)
        // 无扩展名地址（https://cdn/play?id=cctv1）此前会被当成 progressive 流并嗅探失败，
        // 报 ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED 而"必然黑屏"；探测出真实类型后
        // 通过 MediaItem.mimeType 让 ExoPlayer 选择 HlsMediaSource / 对应抽取器。
        val mime = probeLiveLineMimeType(currentLine.url, safeHeaders)
        val mediaItem = MediaItem.Builder()
            .setUri(currentLine.url)
            .apply { if (mime.isNotBlank()) setMimeType(mime) }
            .build()
        android.util.Log.d(LIVE_LOG_TAG, "【取流】mime=${mime.ifBlank { "未探测" }}, protocolHint=${currentLine.protocolHint}")
        player.setMediaSource(mediaSourceFactory.createMediaSource(mediaItem))
        player.prepare()
        session.preparePlayback(player)
    }

    LaunchedEffect(bufferingCheckNonce, bufferingLineUrl) {
        val watchedLineUrl = bufferingLineUrl ?: return@LaunchedEffect
        delay(LIVE_CONTINUOUS_BUFFER_THRESHOLD_MS)
        if (
            bufferingLineUrl == watchedLineUrl &&
            latestLineUrl.value == watchedLineUrl &&
            player.playbackState == Player.STATE_BUFFERING
        ) {
            handleBufferDecision(
                bufferMonitor.onBuffering(
                    playWhenReady = player.playWhenReady,
                    nowMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    val liveLifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(player, currentLine.url, liveLifecycleOwner) {
        // 退到后台后组合仍存活：不停止采样会持续 1 次/秒唤醒主线程并刷新 verbose 日志。
        liveLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // 停止采样期间没有新的进度点，恢复采样前先清空看门狗，
            // 避免把后台暂停的这段时间误判成卡死。
            playbackWatchdog.onPaused()
            while (true) {
                delay(LIVE_PROGRESS_SAMPLE_INTERVAL_MS)
                val playing = player.isPlaying
                val pos = player.currentPosition
                val statePlayback = player.playbackState
                if (android.util.Log.isLoggable(LIVE_LOG_TAG, android.util.Log.VERBOSE)) {
                    android.util.Log.v(
                        LIVE_LOG_TAG,
                        "【进度采样】channel=${latestChannelLabel.value}, lineIndex=${latestLineIndex.value}, playing=$playing, state=$statePlayback, pos=$pos, buffered=${player.bufferedPercentage}%"
                    )
                }
                if (
                    playbackWatchdog.onProgressSample(
                        // 用播放意图而不是 isPlaying：缓冲时 isPlaying=false，按它会把缓冲卡死当成暂停漏掉。
                        isPlaying = player.playWhenReady,
                        positionMs = pos,
                        nowMs = System.currentTimeMillis(),
                    ) != null
                ) {
                    android.util.Log.e(LIVE_LOG_TAG, "【看门狗触发】长时间无进度，判定卡死，先原地重连")
                    switchLiveLineAfterIssue(LiveLineFallbackReason.Stall)
                }
            }
        }
    }

    // 首帧看门狗：覆盖「取流/建源 → FIRST_FRAME」整段；READY 不等于出帧。
    LaunchedEffect(player, currentLine.url, liveLifecycleOwner) {
        liveLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(LIVE_FIRST_FRAME_WATCHDOG_INTERVAL_MS)
                val failure = playbackWatchdog.checkFirstFrame(
                    nowMs = System.currentTimeMillis(),
                    playWhenReady = player.playWhenReady && !session.interrupted,
                )
                if (failure != null) {
                    android.util.Log.w(
                        LIVE_LOG_TAG,
                        "【首帧超时】channel=${latestChannelLabel.value}, kind=${failure.kind}, elapsedMs=${failure.elapsedMs}",
                    )
                    switchLiveLineAfterIssue(LiveLineFallbackReason.Stall)
                }
            }
        }
    }

    // H3：首焦需判 isTelevision——手机/触摸端不该被抢占焦点、出现常驻焦点框。
    LaunchedEffect(Unit) {
        if (!isTelevision) return@LaunchedEffect
        for (attempt in 0..4) {
            if (runCatching { playerFocusRequester.requestFocus() }.getOrDefault(false)) break
            withFrameNanos { }
        }
    }

    // 线路兜底用尽后把遥控焦点移到「重试」，恢复后交还播放器。
    // 浮层关闭或失败卡稍后出现时也要重新触发，不能只在 streamBlocked 变化时跑一次。
    LaunchedEffect(
        streamBlocked,
        focusRestoreNonce,
        channelListVisible,
        showLineControl,
        showSourceControl,
        showUrlOverlay,
    ) {
        if (!isTelevision) return@LaunchedEffect
        // 浮层打开时容错卡不得抢焦，否则用户正在操作的浮层会突然失去响应。
        if (channelListVisible || showLineControl || showSourceControl || showUrlOverlay) return@LaunchedEffect
        val target = if (streamBlocked) blockedRetryFocus else playerFocusRequester
        for (attempt in 0..4) {
            if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            withFrameNanos { }
        }
        if (streamBlocked) runCatching { playerFocusRequester.requestFocus() }
    }

    // ViewModel 侧的容错/订阅切换结果通过 liveNotice 下发，这里统一转成轻提示并消费。
    LaunchedEffect(state.liveNotice) {
        val notice = state.liveNotice ?: return@LaunchedEffect
        showPrompt(notice)
        actions.consumeLiveNotice()
    }

    // 浮层打开时 6 秒无操作自动收起（遥控浏览会通过 onInteraction 续期）。
    LaunchedEffect(channelListVisible, channelListInteraction) {
        if (!channelListVisible) return@LaunchedEffect
        delay(CHANNEL_LIST_HIDE_DELAY_MS)
        channelListVisible = false
        restorePlayerFocus()
    }

    LaunchedEffect(channelNumberNonce) {
        if (channelNumberNonce == 0) return@LaunchedEffect
        // P1-08：数字选台超时四档可配；0=手动确认（不自动提交，等确认键）。
        val autoCommitMs = state.appSettings.liveNumberAutoCommitMs
        if (autoCommitMs <= 0L) return@LaunchedEffect
        delay(autoCommitMs)
        // 已被确认键提前提交时输入为空，此时不应再提示一次"无频道内容"。
        if (channelNumberInput.isEmpty()) return@LaunchedEffect
        promptVisible = false
        commitNumberInput(useFocusedMatch = false)
    }

    PromptTimer(nonce = promptNonce, hideDelayMs = PROMPT_HIDE_DELAY_MS) { promptVisible = false }

    // 遥控键位统一由 LiveRemoteKeyRouter 裁决；页面只把副作用映射回现有 action。
    // UIState 从现有浮层状态派生，避免「路由状态」与「实际浮层」两套状态不同步。
    // 数字输入优先：它是全屏上的模态，哪怕触摸顺手打开了浮层，也必须继续吞掉方向键。
    fun currentRemoteState() = LiveRemoteState(
        uiState = when {
            channelNumberInput.isNotEmpty() -> UIState.FULLSCREEN
            channelListVisible -> UIState.CHANNEL_LIST
            // PB-9：查看播放地址浮层是全屏模态，等同面板态——方向/确认键放行给浮层，
            // 不再穿透到背景换台或打开看不见的面板；BACK 走 ClosePanel 收起浮层。
            showUrlOverlay -> UIState.CONTROLLER
            showLineControl -> UIState.CONTROLLER
            showSourceControl -> UIState.CONTROLLER
            else -> UIState.FULLSCREEN
        },
        numberInput = channelNumberInput,
        numberInputNonce = channelNumberNonce,
        // PB-4：频道浮层处于 L2 时，路由 BACK 先退回 L1 而不是整体关闭。
        channelPanelAtL2 = channelListVisible && channelPanelStage == 1,
    )
    val remoteDirectionMapping = state.appSettings.liveRemoteDirectionMapping
    val remoteKeyBindings = state.appSettings.remoteKeyBindings
    val remoteRouter = remember(remoteDirectionMapping, remoteKeyBindings) {
        LiveRemoteKeyRouter(
            // 电视直播源没有虎牙/斗鱼站点语义，续流提示在这里不会触发。
            isContinuitySource = { false },
            // 全屏 BACK 在根预览层直接退出：焦点节点会先消费一次 BACK 清焦点，交给 BackHandler 会要按两次。
            exitLiveOnBackInFullscreen = true,
            // 方向键语义由用户在设置里选（默认上下换台 / 左右切线路，可切回左右换台）。
            directionMapping = remoteDirectionMapping,
            // 失败卡在场时确认键交给「重试 / 下一台」按钮。
            hasBlockingFailureCard = { streamBlocked },
            bindings = remoteKeyBindings,
        )
    }

    fun handleRemoteEffect(effect: LiveRemoteEffect) {
        when (effect) {
            LiveRemoteEffect.PreviousChannel -> actions.playPreviousLiveChannel()
            LiveRemoteEffect.NextChannel -> actions.playNextLiveChannel()
            LiveRemoteEffect.PreviousSource -> actions.playPreviousLiveLine()
            LiveRemoteEffect.NextSource -> actions.playNextLiveLine()
            LiveRemoteEffect.OpenController -> {
                channelListVisible = false
                showSourceControl = false
                showLineControl = true
            }
            LiveRemoteEffect.OpenSettings -> {
                // 设置键 = 打开「线路」独立面板（LiveLineOverlay），与频道列表/IPTV 订阅面板互斥。
                channelListVisible = false
                showSourceControl = false
                showLineControl = true
            }
            LiveRemoteEffect.OpenChannelList -> {
                showLineControl = false
                showChannelList()
            }
            LiveRemoteEffect.ClosePanel -> {
                showLineControl = false
                showSourceControl = false
                // PB-9：URL 浮层与线路/频道浮层共用 ClosePanel 收起语义。
                showUrlOverlay = false
                channelListVisible = false
                channelPanelStage = 0
                restorePlayerFocus()
            }
            // PB-4：频道浮层 L2 → BACK 退回 L1 分类层，浮层保持打开；
            // 面板内 LaunchedEffect(stage) 会把首焦移回分类行并清空 EPG 预览。
            LiveRemoteEffect.BackToGroupList -> {
                channelPanelStage = 0
            }
            is LiveRemoteEffect.NumberChanged -> {
                channelNumberInput = effect.value
                channelNumberNonce++
            }
            LiveRemoteEffect.CommitNumber -> {
                commitNumberInput(useFocusedMatch = visibleNumberMatches.isNotEmpty())
            }
            is LiveRemoteEffect.NumberMove -> {
                if (visibleNumberMatches.isNotEmpty()) {
                    numberMatchFocus = (numberMatchFocus + effect.delta)
                        .coerceIn(0, visibleNumberMatches.lastIndex)
                }
            }
            LiveRemoteEffect.TogglePlayback -> {
                if (session.interrupted) {
                    player.seekToDefaultPosition()
                    session.play(player)
                } else if (player.playWhenReady) {
                    bufferMonitor.onPaused()
                    session.pause(player)
                } else {
                    session.play(player)
                }
            }
            // 信息键：DIYP 形态没有信息面板，直接轻提示当前节目（EPG 已有索引，O(1)）。
            LiveRemoteEffect.OpenInfo -> {
                // 路由回调会被 Compose 记忆化，必须读取更新态，否则换台后提示仍停留在首次组合的频道。
                val channel = latestChannel.value
                val now = actions.liveEpgNow(channel)
                val next = actions.liveEpgNext(channel)
                showPrompt(
                    buildString {
                        append(channel.name)
                        if (now != null) append(" · 正在播：${now.title}")
                        if (next != null) append(" · 接下来：${next.title}")
                        if (now == null && next == null) append(" · 暂无节目单")
                    },
                )
            }
            is LiveRemoteEffect.SourceSwitched -> {
                if (effect.continuityHint) showPrompt("已切换至备用线路（自动续流中）")
            }
            is LiveRemoteEffect.SeekBy -> seekLiveBy(effect.deltaMs)
            LiveRemoteEffect.ExitLive -> actions.goBack()
        }
    }

    // DIYP 信息条淡入淡出（换台/换线时由 switchBanner 驱动）。
    val bannerAlpha by animateFloatAsState(
        targetValue = if (switchBanner != null) 1f else 0f,
        animationSpec = tween(250),
        label = "live-diyp-badge-alpha",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocusRequester)
            .pointerInput(channels.size) {
                detectTapGestures(
                    onTap = { showChannelList() },
                    onDoubleTap = { tapOffset ->
                        if (tapOffset.x < size.width / 2f) {
                            actions.playPreviousLiveChannel()
                            showPrompt("上一个频道")
                        } else {
                            actions.playNextLiveChannel()
                            showPrompt("下一个频道")
                        }
                    },
                )
            }
            .liveRemoteKeyInput(
                router = remoteRouter,
                state = ::currentRemoteState,
                // 状态由 showLineControl / channelListVisible / channelNumberInput 派生，
                // 路由结果通过下面的 effect 落到这些现有状态上。
                onStateChange = {},
                onEffect = ::handleRemoteEffect,
            )
            .focusable(),
    ) {
        PlayerSurface(
            player = player,
            resizeMode = videoScaleMode,
            showBuffering = false,
            posterUrl = currentChannel.logo.takeIf { it.isNotBlank() },
        )
        val blockedKind = blockedFailureKind
        val overlayStatus = when {
            streamBlocked && !session.interrupted -> PlaybackStatus.Failed(
                kind = blockedKind ?: PlaybackFailureKind.Stalled,
                title = playbackFailureTitle(blockedKind ?: PlaybackFailureKind.Stalled),
                message = playbackFailureMessage(blockedKind ?: PlaybackFailureKind.Stalled) +
                    " 当前频道所有线路均已尝试。",
                nextLabel = "下一台",
            )
            // 缓冲/加载中：进度环 + 「正在加载 <频道名>...」，缓冲结束自动消失。
            playbackHost.isBuffering && !session.interrupted -> PlaybackStatus.Loading(
                "正在加载 ${currentChannel.name}...",
            )
            else -> PlaybackStatus.Hidden
        }
        PlaybackStatusOverlay(
            status = overlayStatus,
            onRetry = {
                streamBlocked = false
                blockedFailureKind = null
                actions.reconnectLiveLine()
            },
            onNext = {
                streamBlocked = false
                blockedFailureKind = null
                actions.playNextLiveChannel()
            },
            modifier = Modifier.align(Alignment.Center),
            retryFocusRequester = if (isTelevision) blockedRetryFocus else null,
        )
        if (session.interrupted) {
            ControlButton("继续播放", {
                player.seekToDefaultPosition()
                session.play(player)
            }, Modifier.align(Alignment.Center), primary = true)
        }
        // ── DIYP 换台信息条（左上角）：换台/换线时浮出，按设置档位延时淡出 ──
        // 换台/换线都由 LaunchedEffect(liveChannelIndex, liveLineIndex) 重新点亮。
        if (switchBanner != null && !channelListVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 20.dp, top = 16.dp)
                    .graphicsLayer { alpha = bannerAlpha },
            ) {
                LiveDiypChannelBadge(
                    channel = currentChannel,
                    lineIndex = state.liveLineIndex,
                    lineCount = currentChannel.lines.size,
                    epgNow = actions.liveEpgNow(currentChannel),
                    epgNext = actions.liveEpgNext(currentChannel),
                    nowMs = bannerNowMs,
                    stale = actions.liveEpgStale(),
                )
            }
        }
        // ── 频道菜单（DIYP：左分组列 + 频道列 + 右栏节目单）──────────────
        if (channelListVisible) {
            LiveChannelOverlayPanel(
                state = state,
                actions = actions,
                onClose = {
                    channelListVisible = false
                    restorePlayerFocus()
                },
                onChannelPicked = { index ->
                    actions.selectLiveChannel(index)
                    channelListVisible = false
                    // 频道列表可能异步刷新变小，index 越界时只跳过提示，不影响已选频道。
                    channels.getOrNull(index)?.name?.let(::showPrompt)
                    restorePlayerFocus()
                },
                onInteraction = ::keepChannelListVisibleWhileBrowsing,
            )
        }
        // ── 数字直选：左上角浮层（DIYP 风格），输入中常驻，超时自动跳转 ─────
        // 输入期间实时列出前缀匹配的频道（输入 "0" → 所有 0 开头频道），
        // 确认键跳到当前高亮项，继续输入可缩小范围。
        if (channelNumberInput.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 20.dp, top = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xC0000000))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Text(
                    text = channelNumberInput,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = if (numberMatches.isEmpty()) "无匹配频道" else "频道号 · 确认键直接进台",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelSmall,
                )
                if (visibleNumberMatches.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    visibleNumberMatches.forEachIndexed { rowIndex, match ->
                        val highlighted = rowIndex == numberMatchFocus.coerceIn(0, visibleNumberMatches.lastIndex)
                        Row(
                            modifier = Modifier
                                .width(240.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (highlighted) Color.White.copy(alpha = 0.18f) else Color.Transparent,
                                )
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = match.number.toString(),
                                color = if (highlighted) Color.White else Color.White.copy(alpha = 0.55f),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(36.dp),
                            )
                            Text(
                                text = match.channel.name,
                                color = if (highlighted) Color.White else Color.White.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        if (showUrlOverlay) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.9f))
                    .pointerInput(Unit) { detectTapGestures { showUrlOverlay = false; restorePlayerFocus() } }
                    .livePanelFocusTrap(active = showUrlOverlay, firstFocusRequester = urlCloseFocus.requester)
                    .padding(40.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("当前播放真实 URL", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = currentLine.url,
                        color = LiveTvAccent,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.1f))
                            .padding(16.dp)
                    )
                    Text(
                        text = "频道：${currentChannel.name} | 分组：${currentChannel.groupName} | 线路：${state.liveLineIndex + 1}/${currentChannel.lines.size}",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("点击屏幕或按返回关闭", color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall)
                    ControlButton(
                        text = "关闭",
                        onClick = { showUrlOverlay = false; restorePlayerFocus() },
                        modifier = urlCloseFocus.anchor,
                    )
                }
            }
        }

        if (showLineControl) {
            LiveLineOverlay(
                state = state,
                actions = actions,
                channel = currentChannel,
                lineFirstFrameMs = lineFirstFrameMs,
                isFavorite = actions.isLiveFavorite(currentChannel),
                onToggleFavorite = {
                    actions.toggleLiveFavorite(currentChannel)
                    showPrompt(if (actions.isLiveFavorite(currentChannel)) "已收藏" else "已取消收藏")
                },
                decoderLabel = state.appSettings.decoderStrategy.displayName,
                onCycleDecoder = {
                    val next = DecoderStrategy.entries[
                        (state.appSettings.decoderStrategy.ordinal + 1) % DecoderStrategy.entries.size,
                    ]
                    actions.updateDecoderStrategy(next)
                    showPrompt("解码策略：${next.displayName}（正在重连当前线路）")
                },
                onClose = {
                    showLineControl = false
                    restorePlayerFocus()
                },
                onCopyUrl = {
                    val clip = android.content.ClipData.newPlainText("live_url", currentLine.url)
                    (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
                    // #205：订阅/直播地址属敏感链接，提示用户及时清理剪贴板。
                    showPrompt("URL 已复制到剪贴板，含敏感链接，注意及时清理剪贴板")
                },
                onViewUrl = {
                    showUrlOverlay = true
                    showLineControl = false
                },
                onOpenSourcePicker = {
                    showLineControl = false
                    showSourceControl = true
                },
                onSeekBack = { seekLiveBy(-FAST_SEEK_STEP_MS) },
                onSeekForward = { seekLiveBy(FAST_SEEK_STEP_MS) },
            )
        }
        if (showSourceControl) {
            LiveSourceOverlay(
                state = state,
                actions = actions,
                onClose = {
                    showSourceControl = false
                    restorePlayerFocus()
                },
            )
        }
        // 提示绘制在 URL/线路/直播源浮层之后，避免被浮层遮挡。
        if (promptVisible && promptMessage.isNotBlank()) {
            LivePrompt(
                message = promptMessage,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(bottom = 48.dp),
            )
        }
    }
}
