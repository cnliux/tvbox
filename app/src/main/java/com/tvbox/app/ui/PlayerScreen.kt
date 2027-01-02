package com.tvbox.app.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.view.WindowManager
import androidx.annotation.OptIn
// #262/#50：切集淡入淡出用 alpha 动画驱动黑色遮罩，不重建 ExoPlayer。
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.tvbox.app.crash.CrashHandler
import com.tvbox.app.util.TLog
import com.tvbox.app.data.DlnaCaster
import com.tvbox.app.data.DlnaDevice
import com.tvbox.app.data.DanmakuMessage
import com.tvbox.app.data.VodDanmakuClient
import com.tvbox.app.domain.PlaybackAgentDecision
import com.tvbox.app.domain.GlobalPlayState
import com.tvbox.app.domain.appendPlaybackErrorHint
import com.tvbox.app.domain.effectiveDecoderStrategy
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.PlaybackAttemptTracker
import com.tvbox.app.domain.correspondingEpisodeIndex
import com.tvbox.app.domain.PlaybackBufferDecision
import com.tvbox.app.domain.PlaybackBufferMonitor
import com.tvbox.app.domain.PlaybackIssueType
import com.tvbox.app.domain.PlaybackIssueNotice
import com.tvbox.app.domain.PlaybackResumeAnchor
import com.tvbox.app.domain.PlaybackFailureKind
import com.tvbox.app.domain.PlaybackWatchdog
import com.tvbox.app.domain.PlayerEnterOrientation
import com.tvbox.app.domain.VodDanmakuSource
import com.tvbox.app.domain.PlayerSpeedSetting
import com.tvbox.app.domain.VideoScaleMode
import com.tvbox.app.domain.resolvePortraitVideoScaleMode
import com.tvbox.app.domain.resolveVideoScaleMode
import com.tvbox.app.domain.vodVideoScaleKey
import com.tvbox.app.domain.SlowBufferReason
import com.tvbox.app.domain.SkipCreditsAction
import com.tvbox.app.domain.SkipCreditsConfig
import com.tvbox.app.domain.advanceSkipCredits
import com.tvbox.app.domain.resetSkipCreditsRuntime
import com.tvbox.app.domain.resolveSkipCredits
import com.tvbox.app.domain.nextPlaybackSpeed
import com.tvbox.app.domain.PLAYER_SPEED_STEPS
import com.tvbox.app.domain.AbLoopPolicy
import com.tvbox.app.domain.AbLoopState
import com.tvbox.app.util.logSafeText
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.theme.TvColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    KeepScreenOnWhileVisible()
    val movie = state.detailMovie
    val source = movie?.playSources?.getOrNull(state.playerSourceIndex)
    val episode = source?.episodes?.getOrNull(state.playerEpisodeIndex)


    if (movie == null || source == null || episode == null) {
        // 这里没有可重试的请求：地址本身不存在，重试只会拿同一条数据再走一遍。
        // 与详情页「详情为空」保持一致，用空态给出明确的返回出口，避免出现写着「重试」实际却返回的按钮。
        EmptyState(
            title = "播放地址不存在",
            subtitle = "请返回详情页重新选择线路或集数",
            actionLabel = "返回详情",
            onAction = actions::goBack,
        )
        return
    }

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    FullscreenWhilePlayingPageVisible(activity)
    // 播放器布局与首页/设置统一按生效设备模式裁决：手动「强制电视」必须真正使用电视布局，
    // 不能因为设备带触摸屏（平板/模拟器/触屏盒子）被 hasTouch 抢回手机布局。
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    val isTelevision = !isMobile
    val isPortrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    // 播放器相关偏好：统一在本页取值，避免每个回调各读一份 state 造成口径漂移。
    val playbackSettings = state.appSettings
    val gesturesEnabled = playbackSettings.playerGesturesEnabled
    val reconnectAttempts = playbackSettings.reconnectAttempts
    val firstPacketTimeoutMs = playbackSettings.firstPacketTimeoutMs.coerceAtLeast(1_000L)
    val seekCoolingMs = playbackSettings.seekCoolingMs.coerceAtLeast(0L)
    val backgroundPlaybackMode = playbackSettings.backgroundPlaybackMode
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    // 长按临时倍速必须跨重组保存：提示文案与 250ms 进度快照都会触发重组，
    // 普通局部变量每次重组都被重新初始化成 1f，导致松手后原倍速丢失。
    // 声明放在 Player.Listener 之前，监听器才能读到 active 标记、避免把瞬时 3x 写入偏好。
    var longPressOriginalSpeed by remember { mutableFloatStateOf(1f) }
    var longPressSpeedActive by remember { mutableStateOf(false) }
    val initialScreenBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    val initialRequestedOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    // v1.0.64：进入播放器始终跟随系统亮度，不再自动套用设置里保存的「画面亮度覆盖」百分比
    // （旧行为值>0 时进入即把窗口亮度降到该百分比，表现为"一进播放器就变暗"）。
    // 竖滑调亮度仍即时生效（PlayerInput 手势）；退出时由下方 DisposableEffect 恢复到进入时快照。
    LaunchedEffect(activity, initialScreenBrightness) {
        if (activity == null) return@LaunchedEffect
        activity.window?.restoreScreenBrightness(initialScreenBrightness)
    }
    // #54/#266 设备型号命中硬解白名单时强制硬解，否则沿用用户选择的解码策略。
    // 缓冲目标与音频输出在构建期生效，设置变化时重建播放器（页面会按重建种子续播）。
    val player = rememberManagedExoPlayer(
        decoderStrategy = playbackSettings.effectiveDecoderStrategy(),
        bufferTargetMs = playbackSettings.bufferTargetMs,
        audioOutputMode = playbackSettings.audioOutputMode,
    )
    val playbackHost = rememberPlaybackHost(player)
    // 网页遥控：把当前活跃播放宿主与其写控制登记进桥，让 /remote 状态查询与 seek/倍速/循环穿透到真实播放器。
    rememberRemotePlaybackRegistration(
        host = playbackHost,
        control = object : RemotePlaybackRegistry.RemoteControl {
            override fun seekTo(positionMs: Long) {
                if (player.playbackState == Player.STATE_READY) player.seekTo(positionMs)
            }
            override fun setSpeed(speed: Float) {
                val clamped = PlayerSpeedSetting.clamp(speed)
                player.setPlaybackSpeed(clamped)
                actions.updatePlaybackSpeed(clamped)
            }
            override fun setRepeat(enabled: Boolean) {
                player.repeatMode = if (enabled) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            }
        },
        title = movie.name,
        subtitle = "${source.name} · ${source.episodes[state.playerEpisodeIndex].title}",
        posterUrl = movie.posterUrl.takeIf { it.isNotBlank() },
        speed = state.playerSpeed,
    )
    // 系统媒体键（含电视遥控器多媒体键/耳机线控）在应用未获焦时也能控制播放/暂停与快进快退。
    rememberPlayerMediaSession(player = player)
    // 音轨/字幕随播放器实例读取；重建后由新的 player 重新挂监听。
    val playerTracks = rememberPlayerTracks(player)
    val session = rememberPlaybackSession()
    // 首次进入播放页强制起播：openPlayer 已把播放意图置为 true，但播放器初始化时的
    // onPlayWhenReadyChanged(false) 可能先把 state.playerPlayWhenReady 覆盖成 false。
    var initialPlayHandled by remember { mutableStateOf(false) }
    // 画面比例按"影片 + 集"记忆；未记忆时回退设置里的全局默认值。
    val videoScaleContentKey = vodVideoScaleKey(
        apiLineId = movie.apiLineId,
        movieId = movie.id.toString(),
        episodeIndex = player.currentMediaItemIndex.coerceAtLeast(0),
    )
    val videoScaleMode = if (isPortrait) {
        state.appSettings.resolvePortraitVideoScaleMode(videoScaleContentKey)
    } else {
        state.appSettings.resolveVideoScaleMode(videoScaleContentKey)
    }
    // 字幕轨道按"影片 + 集"记忆：首次轨道就绪时应用一次，用户手动切换后不再覆盖。
    var subtitleMemoryApplied by remember(movie.apiLineId, movie.id, videoScaleContentKey, player) { mutableStateOf(false) }
    LaunchedEffect(player, videoScaleContentKey, playerTracks.subtitleTracks) {
        if (!subtitleMemoryApplied && playerTracks.subtitleTracks.isNotEmpty()) {
            val remembered = state.appSettings.contentSubtitleTracks[videoScaleContentKey]
            if (remembered != null) player.selectSubtitleTrack(remembered)
            subtitleMemoryApplied = true
        }
    }
    var loadedState by remember { mutableStateOf(state) }
    val resumeAnchor = remember { PlaybackResumeAnchor() }
    // 解码策略变化会重建播放器：本页记住重建前的集与进度，重建后原处续播。
    // savePlaybackProgress 只写历史、不回写 state.playerStartPositionMs，不能从 state 恢复。
    val rebuildSeed = remember { PlaybackRebuildSeed() }
    DisposableEffect(player) {
        onDispose { rebuildSeed.remember(player) }
    }
    fun isCurrentPlayback(): Boolean = player.currentMediaItem?.mediaId?.let {
        it == actions.state.value.currentPlaybackKey()
    } == true
    fun currentDurationMs(): Long = player.duration.takeIf { it > 0L } ?: 0L
    fun saveCurrentProgress(positionMs: Long, durationMs: Long) {
        val position = if (player.playbackState == Player.STATE_READY) positionMs
            else resumeAnchor.positionForFailure(positionMs)
        val currentIndex = player.currentMediaItemIndex.takeIf { it >= 0 } ?: loadedState.playerEpisodeIndex
        actions.savePlaybackProgress(position, durationMs,
            loadedState.copy(playerEpisodeIndex = currentIndex))
    }
    // 退出播放页的统一出口：先保存当前进度，再返回详情页。
    // 屏幕上的「返回」按钮与硬件返回键（控件已隐藏时）共用同一逻辑，避免分散保存/返回路径。
    fun exitPlayer() {
        saveCurrentProgress(player.currentPosition, player.duration.takeIf { it > 0 } ?: 0)
        actions.goBack()
    }
    BindPlaybackSession(
        session = session,
        player = player,
        // 手机端「仅音频/画中画」后台模式放行 ON_PAUSE/ON_STOP（PA-3）：否则 BindPlaybackSession
        // 的无条件暂停抢在下方模式 observer 之前执行，audio 模式必被暂停、pip 可能从未真正进入。
        // TV 端没有 Home 退后台的语义，恒为 false。
        onInterrupted = {
            saveCurrentProgress(player.currentPosition, player.duration.takeIf { it > 0 } ?: 0)
        },
        backgroundPlaybackAllowed = !isTelevision &&
            (backgroundPlaybackMode == "audio" || backgroundPlaybackMode == "pip"),
    )
    // 强制硬解无可用硬解并回落时，四个播放页共用同一段一次性提示。
    HardwareDecoderFallbackToast()
    // 控件状态收敛到共享层：visible / panel / 自动隐藏 / 焦点恢复 / 锁屏由 PlayerChromeState 统一管理。
    val chrome = remember(movie.id, movie.apiLineId) { PlayerChromeState(touchMode = isMobile) }
    val playerFocusRequester = chrome.rootFocus
    var rootHasFocus by remember { mutableStateOf(false) }
    // 播放信息只在面板打开时采样，关闭即停；采集器本身不改变播放行为。
    val diagnostics = rememberPlayerDiagnostics(player, chrome.panel == PlayerPanel.Info)
    val handleChromeBack: () -> Unit = {
        performPlayerChromeBack(
            state = chrome,
            // 控件已隐藏时单次返回直接退出；退出前统一保存进度，避免少一次确认后漏存。
            onExit = { exitPlayer() },
            onLockedHint = {
                android.widget.Toast.makeText(
                    context,
                    "播放已锁定，点“解锁”恢复",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }
    PlayerChromeBackHandler(
        state = chrome,
        onExit = { exitPlayer() },
        onLockedHint = {
            android.widget.Toast.makeText(
                context,
                "播放已锁定，点“解锁”恢复",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        },
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiPlaying = playbackHost.wantsToPlay
    // AB 循环：播放会话级状态（不持久化）；换片/换源时复位，避免跨集误用旧时间点。
    // 声明必须早于下方轮询协程：currentAbLoop 直接读取该变量，后置声明会构成前向引用。
    var abLoopState by remember { mutableStateOf(AbLoopState()) }
    LaunchedEffect(movie.apiLineId, movie.id, state.playerSourceIndex, state.playerEpisodeIndex, player.currentMediaItemIndex) {
        abLoopState = AbLoopState()
    }
    // 轮询协程只启动一次，用 rememberUpdatedState 读取最新 AB 状态，避免每次设点都重建协程。
    val currentAbLoop by rememberUpdatedState(abLoopState)
    LaunchedEffect(player, lifecycleOwner) {
        // 进度/时长/播放意图由 rememberPlaybackHost 轮询；这里维护续播锚点与 AB 循环回跳。
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastLoopBackAtMs = 0L
            while (isActive) {
                if (isCurrentPlayback() && player.playbackState == Player.STATE_READY) {
                    resumeAnchor.update(player.currentPosition)
                }
                // AB 循环：越过 B 点即回到 A 点。只用纯函数判定 + seekTo，
                // 1 秒冷却避免 seek 期间 position 尚未回落造成连续触发（低端盒子尤其重要）。
                val loopBack = AbLoopPolicy.loopBackTo(currentAbLoop, player.currentPosition)
                val nowMs = System.currentTimeMillis()
                if (loopBack != null && isCurrentPlayback() && player.playWhenReady &&
                    player.playbackState == Player.STATE_READY && nowMs - lastLoopBackAtMs >= 1_000L
                ) {
                    lastLoopBackAtMs = nowMs
                    player.seekTo(loopBack)
                }
                delay(250)
            }
        }
    }
    // 手机触摸模式控件 4s 自动隐藏，电视模式 5s；触摸端更短，避免遮挡画面过久。
    // PLAYER_CHROME_TOUCH_AUTO_HIDE_MS 是专门为触摸设备预置的超时，与 TvBoxApp 中的直播页逻辑保持一致。
    val chromeAutoHideMs = if (isMobile) PLAYER_CHROME_TOUCH_AUTO_HIDE_MS else PLAYER_CHROME_AUTO_HIDE_MS
    PlayerChromeAutoHide(chrome, uiPlaying, autoHideMs = chromeAutoHideMs)
    LaunchedEffect(session.interrupted) {
        if (session.interrupted) chrome.bump()
    }
    LaunchedEffect(chrome.visible) {
        // 手机触摸模式不要把焦点抢回播放器根节点，避免触摸后常驻焦点框。
        if (isMobile || chrome.touchMode) return@LaunchedEffect
        if (!chrome.visible) {
            // 控件隐藏时目标节点可能尚未进入组合，requestFocus 需逐帧重试，避免焦点悬空后遥控按键无人接收。
            for (attempt in 0..4) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { playerFocusRequester.requestFocus() }.getOrDefault(false)) break
            }
        }
    }
    var playbackIssue by remember { mutableStateOf<PlaybackIssueNotice?>(null) }
    // 提示横幅到时自动消失的计时种子：每次设置 playbackIssue 递增，清零时归零。
    var playbackIssueNonce by remember { mutableIntStateOf(0) }
    // 跨源救援每部影片最多触发一次：线路再次耗尽时不再重复发起全网找片，避免搜索风暴。
    var crossSourceRescueTried by remember(movie.apiLineId, movie.id) { mutableStateOf(false) }
    var seekGesturePrompt by remember { mutableStateOf<String?>(null) }
    var seekGesturePromptNonce by remember { mutableIntStateOf(0) }
    var playbackNoticeNonce by remember { mutableIntStateOf(0) }
    var playbackNotice by remember { mutableStateOf<String?>(null) }
    val bufferMonitor = remember { PlaybackBufferMonitor() }
    val attemptTracker = remember { PlaybackAttemptTracker() }
    // 共享看门狗：从建源起算首帧，出帧后才开始判卡死；首包超时取用户设置。
    val playbackWatchdog = remember(firstPacketTimeoutMs) {
        PlaybackWatchdog(firstFrameTimeoutMs = firstPacketTimeoutMs)
    }
    var firstFrameRendered by remember(movie.apiLineId, movie.id) { mutableStateOf(false) }
    // 自动重连已尝试次数：首帧成功即清零；reconnectAttempts 控制上限（-1 表示不设上限）。
    var autoReconnectTried by remember(movie.apiLineId, movie.id) { mutableIntStateOf(0) }
    // 最近一次 seek 时刻：冷却窗口内不判定卡死，避免拖动后的短暂缓冲被误报。
    var lastSeekAtMs by remember(movie.apiLineId, movie.id) { mutableLongStateOf(0L) }
    // 片尾自动切集倒计时：0 表示没有待执行的切集。
    var autoNextCountdownUntilMs by remember(movie.apiLineId, movie.id) { mutableLongStateOf(0L) }
    var autoNextCountdownRemaining by remember(movie.apiLineId, movie.id) { mutableIntStateOf(0) }
    var lastPinchSwitchAtMs by remember { mutableLongStateOf(0L) }
    // #262/#50：切集过渡遮罩。只叠一层短暂淡入淡出，不重建播放器、不打断续播队列。
    var episodeFadeActive by remember { mutableStateOf(false) }
    val episodeFadeAlpha by animateFloatAsState(
        targetValue = if (episodeFadeActive) 1f else 0f,
        animationSpec = tween(EPISODE_FADE_DURATION_MS),
        label = "episode-switch-fade",
    )
    LaunchedEffect(episodeFadeActive) {
        if (!episodeFadeActive) return@LaunchedEffect
        // 淡入结束后保持一小段时间再淡出，遮住旧画面最后一帧与新集首帧之间的空档。
        delay(EPISODE_FADE_HOLD_MS)
        episodeFadeActive = false
    }
    var firstFrameFailure by remember(movie.apiLineId, movie.id) {
        mutableStateOf<PlaybackFailureKind?>(null)
    }
    // 同类失败可能连续发生（换线后仍首帧超时），用序号让自动重连每次都能重新触发。
    var firstFrameFailureNonce by remember(movie.apiLineId, movie.id) { mutableIntStateOf(0) }
    // 点播无下一集且播放自然结束：显示"已播完"，可返回详情。
    var playbackFinished by remember(movie.apiLineId, movie.id) {
        mutableStateOf(false)
    }
    val overlayRetryFocus = remember { FocusRequester() }
    // 播完卡（Finished）的「返回详情」焦点锚：TV 端卡片出现且控制栏隐藏后，焦点否则
    // 落在根节点，遥控 OK 只会唤出控制栏盖在卡片上，最显眼的操作反而不可直达（PA-1）。
    val finishedBackFocus = remember { FocusRequester() }
    var bufferingPlaybackKey by remember { mutableStateOf<String?>(null) }
    var bufferingCheckNonce by remember { mutableIntStateOf(0) }
    // 当前集是磁力/电骡/迅雷链接（ExoPlayer 无法播放）：非空时弹「复制/外部播放器」出口。
    var p2pLink by remember(movie.apiLineId, movie.id) { mutableStateOf<String?>(null) }

    // ---- parse=1 嗅探（tvbox-play 包装集，参考 webtv ParseJob 的按需解析口径）----
    // 解析结果按线路缓存（index → 目标），切影片/线路重建；嗅探互斥，低内存盒子不开并发 WebView。
    val vodSniffedTargets = remember(movie.apiLineId, movie.id, state.playerSourceIndex) {
        mutableStateMapOf<Int, PlaybackTarget>()
    }
    val vodEpisodeVariants = remember(movie.apiLineId, movie.id, state.playerSourceIndex) {
        mutableStateMapOf<Int, PlaybackVariants>()
    }
    val vodSniffFailedIndexes = remember(movie.apiLineId, movie.id, state.playerSourceIndex) {
        mutableStateOf(emptySet<Int>())
    }
    val vodSniffMutex = remember { Mutex() }
    // 嗅探占位集播放报错时 +1：触发嗅探兜底（错误被识别为「待嗅探」而非线路故障）。
    var vodSniffRequestNonce by remember { mutableIntStateOf(0) }
    // 播放网页解析失败后点「重试」时 +1：重跑起播解析，而不是对网页地址直接 prepare。
    var vodResolveRetryNonce by remember(movie.apiLineId, movie.id, state.playerSourceIndex) {
        mutableIntStateOf(0)
    }
    // 解析失败重试时的续播位置：避免重跑起播解析后回到页面最初起点。
    var retryStartPositionMs by remember(movie.apiLineId, movie.id, state.playerSourceIndex) {
        mutableStateOf<Long?>(null)
    }
    // 嗅探进行中的 playbackKey 集合：非空时首帧看门狗挂起，避免把嗅探耗时误判为源故障触发换线。
    var vodSniffingKeys by remember { mutableStateOf(emptySet<String>()) }
    // 监听器只随 player 重建，但嗅探缓存会随线路切换重建：用最新引用避免读到旧线路的缓存。
    val currentVodSniffedTargets by rememberUpdatedState(vodSniffedTargets)
    val currentVodSniffFailedIndexes by rememberUpdatedState(vodSniffFailedIndexes)

    /**
     * 把集地址解析为可播放目标：
     * - 普通直链 / tvbox-play 直链包装：同步返回（带 header）；
     * - 嗅探包装（parse=1）：缓存优先，未缓存时互斥嗅探（失败记入失败表，不再重试）。
     */
    suspend fun resolveVodVariants(index: Int, rawUrl: String): PlaybackVariants? {
        if (rawUrl.isBlank()) return null
        val cacheKey = PlaybackTargetCache.key(rawUrl)
        PlaybackTargetCache.get(cacheKey)?.let { cached ->
            vodEpisodeVariants[index] = cached
            vodSniffedTargets[index] = cached.selected.target
            return cached
        }
        val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)
        val key = state.copy(playerEpisodeIndex = index).currentPlaybackKey().orEmpty()
        // 任何需要网络/WebView 的解析都挂起首帧看门狗：playerContent、嗅探、播放页静态提取
        // 都可能耗时数秒，不能把它们误判成线路首帧超时。
        val needsAsyncResolve = decoded?.needsSniff == true ||
            decoded?.needsPlayerContent == true ||
            (decoded != null && looksLikePlayPage(decoded.url)) ||
            (decoded == null && (looksLikePlayPage(rawUrl) || !com.tvbox.app.spider.isDirectPlayableUrl(rawUrl))) ||
            (decoded == null && com.tvbox.app.spider.isDirectPlayableUrl(rawUrl) &&
                rawUrl.startsWith("http", ignoreCase = true) && !com.tvbox.app.domain.hasKnownMediaExtension(rawUrl))
        if (needsAsyncResolve) vodSniffingKeys = vodSniffingKeys + key
        try {
            // 同一集已解析过（含 jar 占位集/多清晰度）直接复用，避免重复 playerContent/嗅探。
            vodEpisodeVariants[index]?.let { return it }
            // FongMi 口径：jar 站点占位 id 在起播/切到该集时才调 playerContent。
            // 解析结果仍走统一 resolvePlaybackVariants（可继续处理 header / parse / 代理 / 多清晰度）。
            if (decoded?.needsPlayerContent == true) {
                val lineId = decoded.lineId.ifBlank {
                    state.detailMovie?.playSources?.getOrNull(state.playerSourceIndex)?.lineId.orEmpty()
                }
                val resolved = actions.resolvePlayback(lineId, decoded.flag, decoded.url)
                if (resolved.isNullOrBlank() || resolved == rawUrl) return null
                val variants = resolvePlaybackVariants(context, resolved, allowSniff = true) ?: return null
                PlaybackTargetCache.put(cacheKey, variants)
                vodEpisodeVariants[index] = variants
                vodSniffedTargets[index] = variants.selected.target
                return variants
            }
            // 未包装的 jar 占位 id（历史缓存/旧版本写入的裸 id）：直接当 URL 交给播放器只会报
            // 2001/3003。这里按当前线路的 flag 调一次 playerContent，拿不到就判失败，绝不硬播。
            if (decoded == null && !com.tvbox.app.spider.isDirectPlayableUrl(rawUrl)) {
                val source = state.detailMovie?.playSources?.getOrNull(state.playerSourceIndex)
                val resolved = actions.resolvePlayback(source?.lineId.orEmpty(), source?.name.orEmpty(), rawUrl)
                if (resolved.isNullOrBlank() || resolved == rawUrl) return null
                val variants = resolvePlaybackVariants(context, resolved, allowSniff = true) ?: return null
                PlaybackTargetCache.put(cacheKey, variants)
                vodEpisodeVariants[index] = variants
                vodSniffedTargets[index] = variants.selected.target
                return variants
            }
            val needsSniff = decoded?.needsSniff == true
            // 直链/带 header 直链与嗅探目标共用目标缓存：起播不重复探测容器类型。
            vodEpisodeVariants[index]?.let { return it }
            vodSniffedTargets[index]?.let { cached ->
                val single = PlaybackVariants(listOf(PlaybackVariant("默认", cached)), 0)
                vodEpisodeVariants[index] = single
                return single
            }
            if (needsSniff && index in vodSniffFailedIndexes.value) return null
            return vodSniffMutex.withLock {
                vodEpisodeVariants[index]?.let { return@withLock it }
                vodSniffedTargets[index]?.let { cached ->
                    val single = PlaybackVariants(listOf(PlaybackVariant("默认", cached)), 0)
                    vodEpisodeVariants[index] = single
                    return@withLock single
                }
                if (needsSniff && index in vodSniffFailedIndexes.value) return@withLock null
                // 统一走 resolvePlaybackVariants：直链也补齐 UA 兜底与无扩展名容器类型探测；
                // allowSniff 恒为 true：直链在内部提前返回，只有嗅探包装或页面型地址才开 WebView。
                val variants = resolvePlaybackVariants(context, rawUrl, allowSniff = true)
                if (variants != null) {
                    PlaybackTargetCache.put(cacheKey, variants)
                    vodEpisodeVariants[index] = variants
                    vodSniffedTargets[index] = variants.selected.target
                } else if (needsSniff) {
                    vodSniffFailedIndexes.value = vodSniffFailedIndexes.value + index
                }
                variants
            }
        } finally {
            if (needsAsyncResolve) vodSniffingKeys = vodSniffingKeys - key
        }
    }

    suspend fun resolveVodTarget(index: Int, rawUrl: String): PlaybackTarget? =
        resolveVodVariants(index, rawUrl)?.selected?.target

    /** 构建集 MediaItem：有解析目标用直链+requestMetadata headers，否则保留原始包装地址（嗅探占位）。 */
    fun buildVodMediaItem(index: Int, rawUrl: String, target: PlaybackTarget?): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(state.copy(playerEpisodeIndex = index).currentPlaybackKey().orEmpty())
        // 队列里的其余集可能尚未解析：直链包装（带 header）在此同步解包成真实直链 + header，
        // 否则切到该集时 ExoPlayer 直接拿到 tvbox-play:// 伪协议（无法识别 scheme）；
        // 嗅探占位集与 jar 占位集仍保留占位，由各自的按需 effect 解析替换。
        val effective = target ?: com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)
            ?.takeUnless { it.needsSniff || it.needsPlayerContent }
            ?.let { wrapped ->
                PlaybackTarget(
                    url = com.tvbox.app.spider.SpiderProxyServer.normalizePlaybackUrl(wrapped.url),
                    headers = wrapped.headers,
                    mime = wrapped.mime,
                ).withFallbackPlaybackUserAgent()
            }
        if (effective != null) {
            builder.setUri(effective.url)
            // 无扩展名直链探测出的真实容器类型：设置 MediaItem.mimeType，让 ExoPlayer
            // 选对 HLS/FLV/TS 的 MediaSource/抽取器，规避「容器不支持」导致的 E-301 黑屏。
            if (effective.mime.isNotBlank()) builder.setMimeType(effective.mime)
            if (effective.headers.isNotEmpty()) {
                // FongMi 口径：header 放 requestMetadata.extras Bundle（RequestMetadata.Builder
                // 没有 setHttpRequestHeaders），由 headerAwareMediaSourceFactory 在 createMediaSource
                // 时取出并落到 DataSource 工厂默认头（HLS 分段也能带上）。
                val extras = android.os.Bundle()
                effective.headers.forEach { (key, value) -> extras.putString(key, value) }
                builder.setRequestMetadata(
                    MediaItem.RequestMetadata.Builder().setExtras(extras).build(),
                )
            }
        } else {
            // 解析失败兜底：绝不把 tvbox-play:// 伪协议喂给 ExoPlayer（unknown protocol 崩溃/黑屏），
            // 解包出内部地址（jar 占位 id 或嗅探页），由播放器以普通地址报错交 UI 展示「解析失败」。
            val fallback = com.tvbox.app.spider.PlaybackPlayUrl.decode(rawUrl)?.url?.ifBlank { rawUrl } ?: rawUrl
            builder.setUri(fallback)
        }
        return builder.build()
    }

    var failedSourceIndexes by remember(movie.apiLineId, movie.id) {
        mutableStateOf(emptySet<Int>())
    }
    /** 新一集开始播放后等待 READY，再统一跳过片头。 */
    var introSkipPending by remember(movie.apiLineId, movie.id) { mutableStateOf(false) }
    /** SkipCredits 每集只触发一次的运行状态（outroTriggered 替代原 outroSkipHandledKey）。 */
    var skipCreditsState by remember(movie.apiLineId, movie.id) {
        mutableStateOf(resetSkipCreditsRuntime())
    }
    val latestState by rememberUpdatedState(state)

    // 片尾跳过：剩 N 秒时自动进入下一集（每集只触发一次）。
    // 判定统一走 domain 层 resolveSkipCredits + SkipCreditsRuntime（含时长边界守卫），
    // 替代原手工 remaining>outroSkipMs 判定，避免短时长+大 outro 配置在播放早期误触发下一集。
    LaunchedEffect(player, lifecycleOwner) {
        // 片尾检测同样只在可见时轮询：后台时播放已被会话暂停，
        // 继续 4 次/秒唤醒主线程既无意义又会干扰系统省电策略。
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(250L)
                if (!isCurrentPlayback()) continue
                val settingsNow = actions.state.value.appSettings
                // 片头跳过与片尾切集共用配置，是否自动切集单独由 autoNextEpisodeEnabled 控制。
                val config = SkipCreditsConfig(
                    enabled = true,
                    introSeconds = settingsNow.introSkipSeconds,
                    outroSeconds = settingsNow.outroSkipSeconds,
                )
                if (!settingsNow.autoNextEpisodeEnabled && autoNextCountdownUntilMs != 0L) {
                    autoNextCountdownUntilMs = 0L
                    autoNextCountdownRemaining = 0
                }
                val duration = player.duration
                if (duration <= 0 || player.playbackState != Player.STATE_READY) continue
                // 不在片尾区间：若之前已触发过，重置状态以便下次进入片尾时可再次触发。
                val inOutro = resolveSkipCredits(player.currentPosition, duration, config)
                    ?.action == SkipCreditsAction.PlayNextEpisode
                if (!inOutro) {
                    if (skipCreditsState.outroTriggered) skipCreditsState = resetSkipCreditsRuntime()
                    if (autoNextCountdownUntilMs != 0L) {
                        autoNextCountdownUntilMs = 0L
                        autoNextCountdownRemaining = 0
                    }
                    continue
                }
                val playbackKey = actions.state.value
                    .copy(playerEpisodeIndex = player.currentMediaItemIndex)
                    .currentPlaybackKey()
                val (decision, newState) = advanceSkipCredits(
                    skipCreditsState, player.currentPosition, duration, config,
                )
                skipCreditsState = newState
                if (decision?.action != SkipCreditsAction.PlayNextEpisode) continue
                if (!settingsNow.autoNextEpisodeEnabled || !player.isPlaying) continue
                val nextIndex = player.currentMediaItemIndex + 1
                if (playbackKey != null && nextIndex < player.mediaItemCount) {
                    val countdownSeconds = settingsNow.autoNextCountdownSeconds.coerceAtLeast(0)
                    if (countdownSeconds > 0 && autoNextCountdownUntilMs == 0L) {
                        // 数字倒计时：到点后由独立协程执行切集，期间仍在片尾区间内。
                        autoNextCountdownUntilMs = System.currentTimeMillis() + countdownSeconds * 1_000L
                        continue
                    }
                    if (autoNextCountdownUntilMs == 0L) {
                        val nextRaw = loadedState.detailMovie?.playSources?.getOrNull(loadedState.playerSourceIndex)?.episodes?.getOrNull(nextIndex)?.url.orEmpty()
                        val nextP2p = P2pLink.of(nextRaw)
                        if (nextP2p != null) {
                            p2pLink = nextP2p
                            actions.syncPlayerEpisode(nextIndex)
                            player.stop()
                            player.clearMediaItems()
                        } else {
                            saveCurrentProgress(player.currentPosition, duration)
                            player.seekTo(nextIndex, 0L)
                            session.play(player)
                        }
                    }
                }
            }
        }
    }
    // 片尾倒计时：可见时每秒刷新剩余秒数，到点后复用播放器队列切集，不重建实例。
    LaunchedEffect(autoNextCountdownUntilMs) {
        val deadline = autoNextCountdownUntilMs
        if (deadline <= 0L) return@LaunchedEffect
        while (autoNextCountdownUntilMs == deadline && System.currentTimeMillis() < deadline) {
            val remaining = ((deadline - System.currentTimeMillis()) / 1_000L).coerceAtLeast(0L).toInt()
            if (autoNextCountdownRemaining != remaining) autoNextCountdownRemaining = remaining
            delay(200L)
        }
        if (autoNextCountdownUntilMs != deadline) return@LaunchedEffect
        autoNextCountdownUntilMs = 0L
        autoNextCountdownRemaining = 0
        if (!actions.state.value.appSettings.autoNextEpisodeEnabled || !isCurrentPlayback() || !player.playWhenReady) {
            skipCreditsState = resetSkipCreditsRuntime()
            return@LaunchedEffect
        }
        val nextIndex = player.currentMediaItemIndex + 1
        if (nextIndex >= player.mediaItemCount) return@LaunchedEffect
        val nextRaw = loadedState.detailMovie?.playSources?.getOrNull(loadedState.playerSourceIndex)?.episodes?.getOrNull(nextIndex)?.url.orEmpty()
        val nextP2p = P2pLink.of(nextRaw)
        if (nextP2p != null) {
            p2pLink = nextP2p
            actions.syncPlayerEpisode(nextIndex)
            player.stop()
            player.clearMediaItems()
            return@LaunchedEffect
        }
        saveCurrentProgress(player.currentPosition, player.duration.takeIf { it > 0 } ?: 0L)
        episodeFadeActive = true
        player.seekTo(nextIndex, 0L)
        session.play(player)
    }

    val canCast = !isTelevision
    val dlnaCaster = remember(context) { DlnaCaster(context) }
    val castScope = rememberCoroutineScope()
    // 失败现场探针：仅用于把「容器不支持」纠正成「线路返回失效页面」，不参与播放决策。
    val sourceProbeScope = rememberCoroutineScope()
    // 投屏停止需要在页面销毁时发出，使用页面持有的作用域，避免随 rememberCoroutineScope 一起被取消。
    val castStopScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    var castDialogVisible by remember { mutableStateOf(false) }
    var castDevices by remember { mutableStateOf<List<DlnaDevice>>(emptyList()) }
    var castDiscovering by remember { mutableStateOf(false) }
    var castError by remember { mutableStateOf<String?>(null) }
    var castSearchNonce by remember { mutableIntStateOf(0) }
    var castingDevice by remember { mutableStateOf<DlnaDevice?>(null) }
    val stopCasting = {
        castingDevice?.let { device -> dlnaCaster.stopAsync(device, castStopScope) }
        if (castingDevice != null) {
            castingDevice = null
            seekGesturePrompt = "已停止投屏"
            seekGesturePromptNonce++
        }
    }
    val startCasting: (DlnaDevice) -> Unit = { device ->
        castScope.launch {
            castError = null
            // 投屏地址必须直链：解包 tvbox-play 包装（嗅探占位集现场解析，失败保留原地址由 DLNA 侧报错）。
            val castTarget = runCatching { resolveVodTarget(state.playerEpisodeIndex, episode.url) }.getOrNull()
            val castUrl = castTarget?.url?.takeIf { it.isNotBlank() }
            if (castUrl == null) {
                castError = if (com.tvbox.app.spider.PlaybackPlayUrl.isWrapped(episode.url)) {
                    "当前线路尚未解析出可投屏直链，请稍后重试或切换线路"
                } else {
                    "当前播放地址无法投屏"
                }
                return@launch
            }
            dlnaCaster.play(device, castUrl, "${movie.name} · ${episode.title}")
                .onSuccess {
                    castingDevice = device
                    session.pause(player)
                    castDialogVisible = false
                    seekGesturePrompt = "已投屏到 ${device.name}"
                    seekGesturePromptNonce++
                }
                .onFailure { error ->
                    castError = error.message ?: "投屏失败"
                }
        }
    }
    LaunchedEffect(castDialogVisible, castSearchNonce) {
        if (!canCast || !castDialogVisible) return@LaunchedEffect
        castDiscovering = true
        castError = null
        runCatching { dlnaCaster.discover() }
            .onSuccess { devices -> castDevices = devices }
            .onFailure { error -> castError = error.message ?: "搜索投屏设备失败" }
        castDiscovering = false
    }
    DisposableEffect(Unit) {
        onDispose {
            val device = castingDevice
            if (device != null) {
                // 先发出停止投屏请求，请求完成后再释放页面持有的作用域，避免泄漏 Job。
                castStopScope.launch { dlnaCaster.stop(device) }
                    .invokeOnCompletion { castStopScope.cancel() }
            } else {
                castStopScope.cancel()
            }
        }
    }

    fun handlePlaybackIssue(
        issueType: PlaybackIssueType,
        switchPrefix: String,
        finalPrefix: String,
        message: String,
        persistent: Boolean = true,
        markFailureCard: Boolean = false,
    ) {
        val currentState = actions.state.value
        if (!session.canPlay || !isCurrentPlayback()) return
        val resumePosition = resumeAnchor.positionForFailure(player.currentPosition)
        saveCurrentProgress(resumePosition, player.duration.takeIf { it > 0 } ?: 0)
        val failedSources = failedSourceIndexes + currentState.playerSourceIndex
        failedSourceIndexes = failedSources
        val issueToRecord = if (attemptTracker.shouldRecordIssue(currentState.currentPlaybackKey(), issueType)) {
            issueType
        } else {
            null
        }
        val decision = actions.switchToNextPlayableSource(
            blockedSourceIndexes = failedSources,
            positionMs = resumePosition,
            playWhenReady = player.playWhenReady,
            issueType = issueToRecord,
            autoTriggered = true,
        )
        if (decision.switched) {
            bufferingPlaybackKey = null
            playbackIssue = null
            playbackIssueNonce = 0
            playbackNotice = decision.toPlaybackNotice(switchPrefix)
            playbackNoticeNonce++
        } else {
            playbackNotice = null
            val autoSwitchEnabled = currentState.appSettings.playbackAgentAutoSwitchEnabled
            val errorMessage = if (!autoSwitchEnabled) {
                "$message（播放管家自动换线已关闭）"
            } else if (finalPrefix.isBlank() ||
                currentState.detailMovie?.playSources.orEmpty().size <= 1
            ) {
                message
            } else {
                "$finalPrefix：$message"
            }
            if (autoSwitchEnabled && !crossSourceRescueTried) {
                // 当前源内线路全部耗尽：播放管家最后兜底，跨源按片名找同名影片续播。
                crossSourceRescueTried = true
                playbackNotice = "播放管家：本源线路已用尽，正在其它源查找同名影片…"
                playbackNoticeNonce++
                actions.rescuePlaybackAcrossSources(
                    positionMs = resumePosition,
                    playWhenReady = player.playWhenReady,
                ) { rescued ->
                    if (rescued) {
                        playbackNotice = "播放管家：已切换到其它源的同名线路继续播放"
                        playbackNoticeNonce++
                    } else if (persistent) {
                        playbackNotice = null
                        playbackIssue = PlaybackIssueNotice(issueType, errorMessage)
                        playbackIssueNonce++
                        if (markFailureCard) firstFrameFailure = PlaybackFailureKind.SourceFailed
                    } else {
                        // 轻提示路径：失败卡已常驻提供重试/换线操作，底部文字到时自动消失。
                        playbackNotice = errorMessage
                        playbackNoticeNonce++
                    }
                }
            } else if (persistent) {
                playbackIssue = PlaybackIssueNotice(issueType, errorMessage)
                playbackIssueNonce++
                if (markFailureCard) firstFrameFailure = PlaybackFailureKind.SourceFailed
            } else {
                playbackNotice = errorMessage
                playbackNoticeNonce++
            }
        }
    }

    val handleBufferDecision = { decision: PlaybackBufferDecision? ->
        if (decision != null) {
            val messages = decision.toPlaybackIssueMessages()
            handlePlaybackIssue(
                PlaybackIssueType.SlowBuffer,
                messages.switchPrefix,
                messages.finalPrefix,
                messages.message,
                persistent = true,
            )
        }
    }

    DisposableEffect(player, movie.apiLineId, movie.id) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (player.playerError != error) return
                // 嗅探占位集（tvbox-play 包装的 parse=1 目标）直接喂给播放器必然报错：
                // 这不是线路故障，不计入换线统计，改为触发按需嗅探兜底。
                val pendingUri = runCatching {
                    player.currentMediaItem?.localConfiguration?.uri?.toString()
                }.getOrNull()
                val pendingIndex = player.currentMediaItemIndex
                // 占位集在 buildVodMediaItem 里把 URI 换成了内层地址/占位 id，不能从 pendingUri
                // 反推包装类型；回查当前集原始 episode.url 才能拿到 tvbox-play 包装信息。
                val pendingRaw = loadedState.detailMovie?.playSources
                    ?.getOrNull(loadedState.playerSourceIndex)
                    ?.episodes?.getOrNull(pendingIndex)?.url.orEmpty()
                val pendingDecoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(pendingRaw.ifBlank { pendingUri.orEmpty() })
                val pendingSniff = pendingDecoded?.takeIf { it.needsSniff }
                if (pendingSniff != null) {
                    if (pendingIndex in currentVodSniffFailedIndexes.value) {
                        firstFrameFailure = PlaybackFailureKind.ParseFailed
                        return
                    }
                    val cachedTarget = currentVodSniffedTargets[pendingIndex]
                    if (cachedTarget != null) {
                        val raw = loadedState.detailMovie?.playSources?.getOrNull(loadedState.playerSourceIndex)?.episodes?.getOrNull(pendingIndex)?.url.orEmpty()
                        player.replaceMediaItem(pendingIndex, buildVodMediaItem(pendingIndex, raw, cachedTarget))
                        player.prepare()
                        session.preparePlayback(player)
                        return
                    }
                    CrashHandler.recordOperation("player.onPlayerError", "sniff-pending uriLen=${pendingUri?.length}")
                    vodSniffRequestNonce++
                    return
                }
                // jar 占位集（needsPlayerContent）在自动续播/切集时也可能先于嗅探 effect 被 prepare：
                // 同样按「待解析」处理，触发按需 playerContent，而不是误判为线路故障换线。
                if (pendingDecoded?.needsPlayerContent == true) {
                    if (pendingIndex in currentVodSniffFailedIndexes.value) {
                        firstFrameFailure = PlaybackFailureKind.ParseFailed
                        return
                    }
                    val cachedTarget = currentVodSniffedTargets[pendingIndex]
                    if (cachedTarget == null) {
                        CrashHandler.recordOperation("player.onPlayerError", "placeholder-pending uriLen=${pendingUri?.length}")
                        vodSniffRequestNonce++
                        return
                    }
                    val raw = loadedState.detailMovie?.playSources?.getOrNull(loadedState.playerSourceIndex)?.episodes?.getOrNull(pendingIndex)?.url.orEmpty()
                    player.replaceMediaItem(pendingIndex, buildVodMediaItem(pendingIndex, raw, cachedTarget))
                    player.prepare()
                    session.preparePlayback(player)
                    return
                }
                // 未包装的播放网页被喂给 ExoPlayer 必报 E-301「容器/编码不支持」：
                // 尚未解析则触发按需解析，已确认解析失败则走「解析失败」出口，不误报成线路格式错误。
                if (pendingDecoded == null && looksLikePlayPage(pendingUri.orEmpty())) {
                    if (pendingIndex in currentVodSniffFailedIndexes.value) {
                        firstFrameFailure = PlaybackFailureKind.ParseFailed
                        return
                    }
                    val cachedTarget = currentVodSniffedTargets[pendingIndex]
                    if (cachedTarget == null) {
                        CrashHandler.recordOperation("player.onPlayerError", "page-pending uriLen=${pendingUri?.length}")
                        vodSniffRequestNonce++
                        return
                    }
                    val raw = loadedState.detailMovie?.playSources?.getOrNull(loadedState.playerSourceIndex)?.episodes?.getOrNull(pendingIndex)?.url.orEmpty()
                    player.replaceMediaItem(pendingIndex, buildVodMediaItem(pendingIndex, raw, cachedTarget))
                    player.prepare()
                    session.preparePlayback(player)
                    return
                }
                // 站点侧「失效/错误页面」：解析代理返回的地址过期时服务端回 200 + 网页，
                // ExoPlayer 只能报 3003「容器不支持」；CDN 拒绝时回 403/404 网页，报 2004。
                // 回查一次响应体，把提示纠正成「线路返回失效页面」，避免用户按解码问题排查。
                val errorPageCandidate = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                if (pendingDecoded == null && errorPageCandidate) {
                    val probeTarget = pendingUri.orEmpty()
                    if (probeTarget.startsWith("http://", true) || probeTarget.startsWith("https://", true)) {
                        val probeHeaders = runCatching {
                            player.currentMediaItem?.requestMetadata?.extras?.let { extras ->
                                extras.keySet().mapNotNull { key ->
                                    extras.getString(key)?.let { value -> key to value }
                                }.toMap()
                            }
                        }.getOrNull().orEmpty()
                        val probeKey = actions.state.value.currentPlaybackKey()
                        sourceProbeScope.launch {
                            if (looksLikeErrorPage(probeTarget, probeHeaders) &&
                                isCurrentPlayback() &&
                                actions.state.value.currentPlaybackKey() == probeKey
                            ) {
                                firstFrameFailure = PlaybackFailureKind.SourceInvalid
                            }
                        }
                    }
                }
                CrashHandler.recordOperation("player.onPlayerError", "code=${error.errorCode} msg=${error.message}")
                // 现场排障：只记 host + path（不带 query/凭证），用于区分「给的是网页」还是「直链但服务端返回异常」。
                // 必须用 e：release 的 proguard-rules 对 Log.w 配了 -assumenosideeffects，w 级日志会被 R8 整体剥离。
                val failedUri = runCatching { player.currentMediaItem?.localConfiguration?.uri }.getOrNull()
                TLog.e("PlayerFailure") {
                    "code=${error.errorCode} uri=${failedUri?.host ?: "-"}:${failedUri?.port ?: -1}${failedUri?.encodedPath ?: ""}"
                }
                bufferMonitor.onPlaybackFailed()
                // 不展示 ExoPlayer 原始异常文本，按错误码映射为可读提示；
                // 能分级时追加可操作的自愈建议（重试 / 换线路 / 换来源）。
                // T3-22：结构化失败码进 OSD 文案与全局展示文本，用户可贴 E-xxx 定位。
                // 带上真实 HTTP 状态：401/429/5xx 之前被统一折叠成 E-202，用户按「资源下架」排查跑偏。
                val httpStatus = httpStatusFromThrowable(error.cause)
                val failure = failureCodeFromExo(error.errorCode, error.cause)
                val baseMessage = playbackErrorMessage(error.errorCode)
                val displayText = (failure?.let { "${it.code} · ${it.title}" } ?: baseMessage) +
                    if (httpStatus != null) " · HTTP $httpStatus" else ""
                GlobalPlayState.lastFailureDisplayText = displayText
                // T3-23：失败出口取走 64 帧面包屑并只落本地诊断日志（不上传）。
                // drain 会清空缓冲，保证同一次故障不会重复落盘；下一次换源/失败重新累积。
                val frames = GlobalPlayState.breadcrumb.drainForFailure()
                if (frames.isNotEmpty()) {
                    val trail = frames.joinToString(" | ") { "${it.tag}:${it.detail}" }
                    CrashHandler.recordOperation(
                        "playback.failure",
                        "code=${failure?.code ?: "E-?"} breadcrumbs=$trail",
                    )
                    TLog.w("TVBoxBreadcrumb") { "失败面包屑 ${failure?.code ?: "E-?"} · $trail" }
                }
                val message = appendPlaybackErrorHint(
                    displayText,
                    error.message,
                )
                handlePlaybackIssue(
                    PlaybackIssueType.Error,
                    "播放管家：当前线路播放失败",
                    "播放失败，播放管家已尝试所有可用线路",
                    message,
                    persistent = true,
                    markFailureCard = true,
                )
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!isCurrentPlayback() || player.playWhenReady != playWhenReady) return
                actions.updatePlayerPlayIntent(playWhenReady)
                if (!playWhenReady) {
                    bufferMonitor.onPaused()
                    playbackWatchdog.onPaused()
                    bufferingPlaybackKey = null
                }
            }

            override fun onRenderedFirstFrame() {
                playbackWatchdog.onFirstFrameRendered(System.currentTimeMillis())
                firstFrameRendered = true
                firstFrameFailure = null
                // 真正出过画面说明线路可用，自动重连次数重新计数。
                autoReconnectTried = 0
            }

            // 纯音频流（音乐类）：没有视频轨，onRenderedFirstFrame 永不触发，转圈遮罩会一直
            // 盖住画面。视频尺寸为 0x0 即代表无画面，此时视为"首帧已出"——停掉转圈。
            // 与 PlayerSurface 的同类处理保持一致。
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width == 0 && videoSize.height == 0) {
                    if (!firstFrameRendered) {
                        firstFrameRendered = true
                        firstFrameFailure = null
                        playbackWatchdog.onFirstFrameRendered(System.currentTimeMillis())
                    }
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    if (loadedState.playerSourceIndex != actions.state.value.playerSourceIndex ||
                        loadedState.copy(playerEpisodeIndex = player.currentMediaItemIndex).currentPlaybackKey() !=
                        player.currentMediaItem?.mediaId) return
                    resumeAnchor.update(newPosition.positionMs)
                    val nowMs = System.currentTimeMillis()
                    bufferMonitor.onSeekStarted(nowMs)
                    lastSeekAtMs = nowMs
                    bufferingPlaybackKey = null
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val currentState = actions.state.value
                if (loadedState.playerSourceIndex != currentState.playerSourceIndex ||
                    loadedState.detailMovie?.apiLineId != currentState.detailMovie?.apiLineId ||
                    loadedState.detailMovie?.id != currentState.detailMovie?.id) return
                val episodeIndex = player.currentMediaItemIndex
                if (loadedState.copy(playerEpisodeIndex = episodeIndex).currentPlaybackKey() != mediaItem?.mediaId) return
                val episodes = loadedState.detailMovie
                    ?.playSources
                    ?.getOrNull(loadedState.playerSourceIndex)
                    ?.episodes
                    .orEmpty()
                if (episodeIndex in episodes.indices && episodeIndex != currentState.playerEpisodeIndex) {
                    val nowMs = System.currentTimeMillis()
                    playbackFinished = false
                    resumeAnchor.update(player.currentPosition)
                    failedSourceIndexes = emptySet()
                    skipCreditsState = resetSkipCreditsRuntime()
                    autoNextCountdownUntilMs = 0L
                    autoNextCountdownRemaining = 0
                    playbackIssue = null
                    playbackIssueNonce = 0
                    playbackNotice = null
                    playbackNoticeNonce = 0
                    bufferingPlaybackKey = null
                    // 切集后重新计首帧：否则上一集的 firstFrameRendered 会让新集加载态/看门狗失效。
                    firstFrameRendered = false
                    firstFrameFailure = null
                    autoReconnectTried = 0
                    lastSeekAtMs = nowMs
                    playbackWatchdog.onSourceRequested(nowMs)
                    val settingsNow = currentState.appSettings
                    introSkipPending = player.currentPosition <= 0L && settingsNow.introSkipSeconds > 0
                    bufferMonitor.onMediaChanged()
                    actions.syncPlayerEpisode(episodeIndex)
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
                // 长按 3x 是瞬时倍速，不能写进用户偏好；松手恢复时也不该重复落盘。
                if (longPressSpeedActive) return
                actions.updatePlaybackSpeed(playbackParameters.speed)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!isCurrentPlayback() || player.playbackState != playbackState) return
                val currentState = actions.state.value
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        val decision = bufferMonitor.onBuffering(
                            playWhenReady = player.playWhenReady,
                            nowMs = System.currentTimeMillis(),
                        )
                        val playbackKey = currentState.currentPlaybackKey()
                        if (player.playWhenReady && playbackKey != null && bufferingPlaybackKey != playbackKey) {
                            bufferingPlaybackKey = playbackKey
                            bufferingCheckNonce++
                        }
                        handleBufferDecision(decision)
                    }
                    Player.STATE_READY -> {
                        bufferingPlaybackKey = null
                        playbackFinished = false
                        // 纯音频流（音乐类）：无视频轨则 onVideoSizeChanged/onRenderedFirstFrame 都可能不触发，
                        // 转圈遮罩会一直盖住封面。用轨道表判定：READY 且无视频轨即视为首帧已出、停掉转圈。
                        // 注意别覆盖失败态（firstFrameFailure != null 时保留失败卡，等用户重试）。
                        if (!firstFrameRendered && firstFrameFailure == null) {
                            val hasVideoGroup = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
                            if (!hasVideoGroup) {
                                firstFrameRendered = true
                                playbackWatchdog.onFirstFrameRendered(System.currentTimeMillis())
                            }
                        }
                        if (introSkipPending) {
                            introSkipPending = false
                            val settings = actions.state.value.appSettings
                            val config = SkipCreditsConfig(
                                enabled = true,
                                introSeconds = settings.introSkipSeconds,
                                outroSeconds = settings.outroSkipSeconds,
                            )
                            val duration = player.duration
                            val decision = resolveSkipCredits(player.currentPosition, duration, config)
                            if (decision?.action == SkipCreditsAction.SeekToIntro && duration > 0) {
                                player.seekTo(
                                    decision.targetPositionMs.coerceAtMost((duration - 1_000L).coerceAtLeast(0L)),
                                )
                            }
                        }
                        resumeAnchor.update(player.currentPosition)
                        playbackIssue = playbackIssue?.afterReady()
                        if (playbackIssue == null) playbackIssueNonce = 0
                        playbackNotice = null
                        playbackNoticeNonce = 0
                        failedSourceIndexes = emptySet()
                        val result = bufferMonitor.onReady(
                            playWhenReady = player.playWhenReady,
                            nowMs = System.currentTimeMillis(),
                        )
                        if (
                            result.shouldRecordPlaybackSuccess &&
                            attemptTracker.shouldRecordSuccess(currentState.currentPlaybackKey())
                        ) {
                            actions.recordPlaybackSuccess()
                        }
                    }
                    Player.STATE_ENDED -> {
                        bufferingPlaybackKey = null
                        val endedDuration = player.duration.takeIf { it > 0L } ?: 0L
                        saveCurrentProgress(
                            positionMs = (endedDuration - 1_000L).coerceAtLeast(0L),
                            durationMs = endedDuration,
                        )
                        // 连续播放：有下一集时自动续播；关闭片尾自动切集时停在片尾。
                        if (player.playWhenReady) {
                            if (actions.state.value.appSettings.autoNextEpisodeEnabled && player.hasNextMediaItem()) {
                                val nextIndex = player.currentMediaItemIndex + 1
                                val nextRaw = loadedState.detailMovie?.playSources?.getOrNull(loadedState.playerSourceIndex)?.episodes?.getOrNull(nextIndex)?.url.orEmpty()
                                val nextP2p = P2pLink.of(nextRaw)
                                if (nextP2p != null) {
                                    // 下一集是磁力/电骡：不能交给 ExoPlayer，直接弹外部播放器出口。
                                    playbackFinished = false
                                    p2pLink = nextP2p
                                    actions.syncPlayerEpisode(nextIndex)
                                    player.stop()
                                    player.clearMediaItems()
                                } else {
                                    playbackFinished = false
                                    // #262/#50：切集时触发短暂黑场淡入淡出，复用播放器队列不重建实例。
                                    episodeFadeActive = true
                                    player.seekToNextMediaItem()
                                }
                            } else {
                                playbackFinished = true
                            }
                        }
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            // 防御：Compose 逆序 dispose 保证本 onDispose 先于 rememberManagedExoPlayer 的 release，
            // 但为避免未来注册顺序变化导致在已 release 的播放器上读取崩溃，读取包 try-catch。
            try {
                saveCurrentProgress(
                    positionMs = player.currentPosition,
                    durationMs = player.duration.takeIf { it > 0L } ?: 0L,
                )
            } catch (e: Exception) {
                PlayerLog.w("TVBoxPlayer", "saveProgressOnDispose failed: ${logSafeText(e.message)}")
            }
            try {
                player.removeListener(listener)
            } catch (e: Exception) {
                PlayerLog.w("TVBoxPlayer", "removeListenerOnDispose failed: ${logSafeText(e.message)}")
            }
        }
    }

    // 手机点播进入播放页默认直接横屏（跟随传感器，180° 可翻转）；「⛶」按钮在
    // 横/竖之间切换，退出恢复进入前的方向设置。
    // 设置「进入播放器方向」选竖屏时首帧直接以竖屏进入，选横屏/默认仍保持既有横屏行为。
    // 内嵌模式下不强制任何方向（详情页保持竖屏），方向仅在全屏 Player 屏处理。
    // manualPortrait 声明在块外：内嵌模式「⛶」回调仍需引用（仅全屏屏内修改）。
    var manualPortrait by remember {
        mutableStateOf(!isTelevision && playbackSettings.playerEnterOrientation == PlayerEnterOrientation.Portrait)
    }
    run {
        LaunchedEffect(activity, isTelevision, manualPortrait) {
            val requested = when {
                isTelevision -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                manualPortrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            if (activity != null && activity.requestedOrientation != requested) {
                if (isCurrentPlayback()) {
                    saveCurrentProgress(player.currentPosition, player.duration.takeIf { it > 0 } ?: 0)
                }
                activity.requestedOrientation = requested
            }
        }
        DisposableEffect(activity, initialRequestedOrientation, isTelevision) {
            onDispose {
                // 与直播/平台直播播放页一致：退出后恢复进入前的方向设置，
                // 而不是把原本 UNSPECIFIED 或用户锁定的方向强制改成 PORTRAIT/LANDSCAPE。
                activity?.requestedOrientation = initialRequestedOrientation
            }
        }
    }

    LaunchedEffect(player, state.playerSourceIndex, source.episodes, vodResolveRetryNonce) {
        if (castingDevice != null) stopCasting()
        loadedState = state
        // 重建播放器（切换解码策略）后按本地种子续播；首次进入仍沿用页面传入的起点。
        val rebuilt = rebuildSeed.consume()
        val startIndex = rebuilt?.first ?: state.playerEpisodeIndex
        val startPositionMs = retryStartPositionMs ?: rebuilt?.second ?: state.playerStartPositionMs
        retryStartPositionMs = null
        resumeAnchor.update(startPositionMs)
        CrashHandler.recordOperation(
            "player.startPlayback",
            "movie=${movie.id} line=${movie.apiLineId} ep=$startIndex pos=$startPositionMs",
        )
        playbackIssue = null
        playbackIssueNonce = 0
        bufferingPlaybackKey = null
        bufferMonitor.onMediaChanged()
        // 建源即开始首帧计时；READY 只代表解码器就绪，真正出画面由 onRenderedFirstFrame 收尾。
        playbackWatchdog.onSourceRequested(System.currentTimeMillis())
        firstFrameRendered = false
        firstFrameFailure = null
        playbackFinished = false
        autoReconnectTried = 0
        lastSeekAtMs = System.currentTimeMillis()
        autoNextCountdownUntilMs = 0L
        autoNextCountdownRemaining = 0
        attemptTracker.onPlaybackChanged(state.currentPlaybackKey())
        // 从头播放时应用“开始跳过”；恢复进度时保持原位置。
        introSkipPending = startPositionMs <= 0L
        skipCreditsState = resetSkipCreditsRuntime()
        // 起播前解析当前集：嗅探占位集（parse=1）先出直链再建队列；其余集保持原始地址，
        // 播放到达时由嗅探兜底 effect 按需解析。普通直链零开销直通。
        val startRawUrl = source.episodes.getOrNull(startIndex)?.url.orEmpty()
        // 磁力/电骡/迅雷链接：ExoPlayer 无 BT 引擎，不建源（否则必报 unrecognized scheme，
        // 用户会误判为源失效），改为弹「复制链接 / 外部播放器打开」。
        val startP2p = P2pLink.of(startRawUrl)
        p2pLink = startP2p
        if (startP2p != null) {
            player.stop()
            player.clearMediaItems()
            return@LaunchedEffect
        }
        val startTarget = resolveVodTarget(startIndex, startRawUrl)
        val startDecoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(startRawUrl)
        // 未包装的播放网页（MacCMS `.../play/...html` 等）解析失败：绝不能把 HTML 喂给 ExoPlayer，
        // 那只会报 E-301「容器/编码不支持」，把「解析失败」误导成「线路格式不支持」。
        val startPageUnresolved = startTarget == null && startRawUrl.isNotBlank() &&
            startDecoded == null && looksLikePlayPage(startRawUrl)
        // 未包装的 jar 占位 id（历史缓存）解析失败：同样不能当 URL 播，走「解析失败」出口。
        val startPlaceholderUnresolved = startTarget == null && startRawUrl.isNotBlank() &&
            startDecoded == null && !com.tvbox.app.spider.isDirectPlayableUrl(startRawUrl)
        if (startTarget == null && startRawUrl.isNotBlank()) {
            val needsNotice = startPageUnresolved || startPlaceholderUnresolved ||
                (startDecoded != null && (startDecoded.needsSniff || startDecoded.needsPlayerContent))
            if (needsNotice) {
                playbackNotice = "解析视频地址失败，可稍后重试或切换线路"
                playbackNoticeNonce++
            }
        }
        // 整季 MediaItem 列表在后台线程预构建，避免长剧集在主线程逐集解码包装地址造成起播卡顿。
        val sniffedSnapshot = vodSniffedTargets.toMap()
        val mediaItems = withContext(Dispatchers.Default) {
            source.episodes.mapIndexed { index, item ->
                buildVodMediaItem(
                    index = index,
                    rawUrl = item.url,
                    target = if (index == startIndex) startTarget else sniffedSnapshot[index],
                )
            }
        }
        player.setMediaItems(
            mediaItems,
            startIndex,
            startPositionMs,
        )
        // jar 占位集解析失败：同样不能把占位 id 交给 ExoPlayer（否则报 2001/3003 误导性错误）。
        if (startPageUnresolved || startPlaceholderUnresolved ||
            (startTarget == null && startDecoded?.needsPlayerContent == true)
        ) {
            firstFrameFailure = PlaybackFailureKind.ParseFailed
            return@LaunchedEffect
        }
        player.prepare()
        player.setPlaybackSpeed(PlayerSpeedSetting.clamp(state.playerSpeed))
        val forceAutoPlay = !initialPlayHandled
        initialPlayHandled = true
        if (!forceAutoPlay && !state.playerPlayWhenReady) session.pause(player) else session.play(player)
        saveCurrentProgress(
            positionMs = startPositionMs,
            durationMs = 0L,
        )
    }

    // 首帧后后台预取下一集解析结果（仅占位/嗅探/无扩展名直链），切下一集更快。
    // 结果写入 PlaybackTargetCache，切集时 resolveVodVariants 直接命中；不触碰当前集的嗅探/看门狗状态。
    LaunchedEffect(player, firstFrameRendered, state.playerSourceIndex, state.playerEpisodeIndex, source.episodes) {
        if (!firstFrameRendered) return@LaunchedEffect
        val nextIndex = state.playerEpisodeIndex + 1
        val nextRaw = source.episodes.getOrNull(nextIndex)?.url ?: return@LaunchedEffect
        if (nextRaw.isBlank() || nextIndex in vodSniffFailedIndexes.value) return@LaunchedEffect
        val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(nextRaw)
        val needsResolve = decoded?.needsSniff == true || decoded?.needsPlayerContent == true ||
            (decoded == null && (looksLikePlayPage(nextRaw) || !com.tvbox.app.spider.isDirectPlayableUrl(nextRaw))) ||
            (decoded == null && com.tvbox.app.spider.isDirectPlayableUrl(nextRaw) &&
                nextRaw.startsWith("http", ignoreCase = true) && !com.tvbox.app.domain.hasKnownMediaExtension(nextRaw))
        if (!needsResolve) return@LaunchedEffect
        // 让当前集先稳定播放，再在后台预取下一集，避免起播瞬间抢网络/主线程。
        delay(1_500L)
        if (!isCurrentPlayback()) return@LaunchedEffect
        val cacheKey = PlaybackTargetCache.key(nextRaw)
        if (PlaybackTargetCache.get(cacheKey) != null) return@LaunchedEffect
        try {
            if (decoded?.needsPlayerContent == true) {
                val lineId = decoded.lineId.ifBlank { source.lineId }
                val resolved = actions.resolvePlayback(lineId, decoded.flag, decoded.url)
                if (!resolved.isNullOrBlank() && resolved != nextRaw) {
                    resolvePlaybackVariants(context, resolved, allowSniff = true)?.let { variants ->
                        PlaybackTargetCache.put(cacheKey, variants)
                    }
                }
            } else {
                resolvePlaybackVariants(context, nextRaw, allowSniff = true)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 预取失败不影响当前播放，切到下一集时会按正常链路重试。
        }
    }

    // 嗅探兜底：跳集/自动续播/错误兜底到达嗅探占位集时按需解析并替换当前 MediaItem。
    // 主起播路径已在 setMediaItems 前解析过 startIndex，这里通过缓存/互斥去重，不会重复嗅探。
    LaunchedEffect(player, source, state.playerEpisodeIndex, vodSniffRequestNonce) {
        val index = state.playerEpisodeIndex
        val raw = source.episodes.getOrNull(index)?.url ?: return@LaunchedEffect
        // 自动续播/手动切集落到磁力/电骡集：同样给出外部客户端出口，不做无意义的嗅探。
        val p2p = P2pLink.of(raw)
        p2pLink = p2p
        if (p2p != null) return@LaunchedEffect
        val decodedRaw = com.tvbox.app.spider.PlaybackPlayUrl.decode(raw)
        // 未包装的播放网页（`.../play/...html`）：切集/重试到达时按需解析并替换当前 MediaItem，
        // 不能把页面地址直接留给 ExoPlayer（会报 E-301 容器错误）。
        if (decodedRaw == null && looksLikePlayPage(raw)) {
            if (!isCurrentPlayback() || index in vodSniffFailedIndexes.value) return@LaunchedEffect
            val pageTarget = resolveVodTarget(index, raw)
            if (pageTarget == null) {
                vodSniffFailedIndexes.value = vodSniffFailedIndexes.value + index
                if (!firstFrameRendered) firstFrameFailure = PlaybackFailureKind.ParseFailed
                return@LaunchedEffect
            }
            val currentPageUri = runCatching {
                player.currentMediaItem?.localConfiguration?.uri?.toString()
            }.getOrNull()
            if (currentPageUri == pageTarget.url) return@LaunchedEffect
            player.setMediaItem(buildVodMediaItem(index, raw, pageTarget), 0L)
            player.prepare()
            session.preparePlayback(player)
            return@LaunchedEffect
        }
        // 未包装的占位 id（历史缓存）：切集时按需解析；拿不到就判失败，绝不把 id 交给播放器。
        if (decodedRaw == null && !com.tvbox.app.spider.isDirectPlayableUrl(raw)) {
            if (!isCurrentPlayback()) return@LaunchedEffect
            val placeholderTarget = resolveVodTarget(index, raw)
            if (placeholderTarget == null) {
                vodSniffFailedIndexes.value = vodSniffFailedIndexes.value + index
                if (!firstFrameRendered) firstFrameFailure = PlaybackFailureKind.ParseFailed
                return@LaunchedEffect
            }
            player.setMediaItem(buildVodMediaItem(index, raw, placeholderTarget), 0L)
            player.prepare()
            session.preparePlayback(player)
            return@LaunchedEffect
        }
        val decoded = decodedRaw ?: return@LaunchedEffect
        if (!isCurrentPlayback()) return@LaunchedEffect
        // 切到尚未解析的 jar 占位集：按需 playerContent 后替换当前 MediaItem。
        if (decoded.needsPlayerContent) {
            val target = resolveVodTarget(index, raw)
            if (target == null) {
                vodSniffFailedIndexes.value = vodSniffFailedIndexes.value + index
                if (!firstFrameRendered) firstFrameFailure = PlaybackFailureKind.ParseFailed
                return@LaunchedEffect
            }
            val currentUri = runCatching {
                player.currentMediaItem?.localConfiguration?.uri?.toString()
            }.getOrNull()
            if (currentUri == target.url) return@LaunchedEffect
            player.setMediaItem(buildVodMediaItem(index, raw, target), 0L)
            player.prepare()
            session.preparePlayback(player)
            return@LaunchedEffect
        }
        if (!decoded.needsSniff) {
            if (decoded.qualities.size > 1) {
                val variants = vodEpisodeVariants[index] ?: resolveVodVariants(index, raw)
                val selected = variants?.selected?.target ?: return@LaunchedEffect
                val currentUri = runCatching {
                    player.currentMediaItem?.localConfiguration?.uri?.toString()
                }.getOrNull()
                if (currentUri == selected.url) return@LaunchedEffect
                player.replaceMediaItem(player.currentMediaItemIndex, buildVodMediaItem(index, raw, selected))
                player.prepare()
                session.preparePlayback(player)
                return@LaunchedEffect
            }
            // 直链包装集：建队列时已同步解包（URL+header 正确）；仅当无扩展名地址缺少容器类型时
            // 补一次 mime 探测并替换当前 MediaItem，避免 E-301「容器/编码不支持」。
            val current = player.currentMediaItem ?: return@LaunchedEffect
            if (current.localConfiguration?.mimeType != null) return@LaunchedEffect
            if (com.tvbox.app.domain.hasKnownMediaExtension(decoded.url)) return@LaunchedEffect
            val target = resolveVodTarget(index, raw) ?: return@LaunchedEffect
            if (target.mime.isBlank()) return@LaunchedEffect
            player.replaceMediaItem(player.currentMediaItemIndex, buildVodMediaItem(index, raw, target))
            player.prepare()
            session.preparePlayback(player)
            return@LaunchedEffect
        }
        val target = resolveVodTarget(index, raw) ?: return@LaunchedEffect
        // 已在播解析结果（初始起播直接带了目标）则不重复换源。
        val currentUri = runCatching {
            player.currentMediaItem?.localConfiguration?.uri?.toString()
        }.getOrNull()
        if (currentUri == target.url) return@LaunchedEffect
        player.setMediaItem(buildVodMediaItem(index, raw, target), 0L)
        player.prepare()
        session.preparePlayback(player)
    }

    // 首帧看门狗 + 出帧后的卡死采样：可见时才计时，暂停/退后台不计入；超时后进入明确的"重试/下一线路"出口。
    LaunchedEffect(player, lifecycleOwner, movie.apiLineId, movie.id) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(1_000L)
                if (!isCurrentPlayback() || firstFrameFailure != null) continue
                // 嗅探（parse=1 占位集解析）进行中挂起首帧判定：嗅探耗时不是源故障，
                // 解析完成/失败后恢复采样，失败走既有错误出口。
                if (vodSniffingKeys.isNotEmpty()) continue
                val now = System.currentTimeMillis()
                val playIntent = player.playWhenReady && !session.interrupted
                val failure = playbackWatchdog.checkFirstFrame(nowMs = now, playWhenReady = playIntent)
                    // READY 但进度长时间不推进才是真正卡死；缓冲态交给 PlaybackBufferMonitor 处理。
                    // seekCoolingMs 冷却窗口内不采样，避免手动拖动后的短暂缓冲被误判成卡死。
                    ?: if (now - lastSeekAtMs < seekCoolingMs) null
                    else playbackWatchdog.onProgressSample(
                        isPlaying = playIntent && player.playbackState == Player.STATE_READY,
                        positionMs = player.currentPosition,
                        nowMs = now,
                    )
                if (failure != null) {
                    firstFrameFailure = failure.kind
                    firstFrameFailureNonce++
                }
            }
        }
    }
    LaunchedEffect(firstFrameFailure, chrome.visible, chrome.panel) {
        // 面板打开时失败卡不抢焦；控制栏自动隐藏后重新把焦点交给「重试」，
        // 避免遥控器 OK 只唤出控制栏而无法直达重试按钮。
        if (isTelevision && firstFrameFailure != null && chrome.panel == PlayerPanel.None) {
            runCatching { overlayRetryFocus.requestFocus() }
        }
    }
    LaunchedEffect(playbackFinished, chrome.visible) {
        // 播完卡出现或控制栏自动隐藏时，TV 端把焦点交给「返回详情」——它是 Finished
        // 卡片里最显眼且唯一的操作；面板打开时不抢焦（与失败卡同规则，关面板后由
        // 面板回焦逻辑接管）。手机端 touchMode 不需要遥控焦点。
        if (isTelevision && playbackFinished && !chrome.visible && chrome.panel == PlayerPanel.None) {
            runCatching { finishedBackFocus.requestFocus() }
        }
    }
    // 首包超时自动换线：reconnectAttempts=0 关闭；正数按次数上限；-1 持续（受可用线路数约束）。
    LaunchedEffect(firstFrameFailure, firstFrameFailureNonce) {
        val failure = firstFrameFailure ?: return@LaunchedEffect
        if (failure != PlaybackFailureKind.FirstFrameTimeout) return@LaunchedEffect
        // 现场排障：首帧超时同样只记 host + path（不带 query/凭证），用于定位失败线路的实际地址形态。
        val failedUri = runCatching { player.currentMediaItem?.localConfiguration?.uri }.getOrNull()
        TLog.e("PlayerFailure") {
            "firstFrameTimeout uri=${failedUri?.host ?: "-"}:${failedUri?.port ?: -1}${failedUri?.encodedPath ?: ""}"
        }
        val attempts = actions.state.value.appSettings.reconnectAttempts
        if (attempts == 0) return@LaunchedEffect
        if (attempts > 0 && autoReconnectTried >= attempts) return@LaunchedEffect
        autoReconnectTried += 1
        handlePlaybackIssue(
            PlaybackIssueType.Error,
            "播放管家：首帧超时",
            "",
            "首帧超时未出画面，可点重试或换线路再试",
            persistent = false,
        )
    }

    PromptTimer(nonce = playbackNoticeNonce, hideDelayMs = 4_000L) { playbackNotice = null; playbackNoticeNonce = 0 }
    // 播放管家提示横幅 6 秒后自动消失：可操作的「重试/换线路/找同名」出口由失败卡承载，
    // 缓冲/错误类横幅本身不应在画面常驻遮挡（此前仅 READY/换源才清除，卡缓冲时永不消失）。
    PromptTimer(nonce = playbackIssueNonce, hideDelayMs = 6_000L) { playbackIssue = null; playbackIssueNonce = 0 }
    LaunchedEffect(bufferingCheckNonce, bufferingPlaybackKey) {
        val watchedPlaybackKey = bufferingPlaybackKey ?: return@LaunchedEffect
        delay(PlaybackBufferMonitor.DEFAULT_CONTINUOUS_BUFFER_THRESHOLD_MS)
        if (
            bufferingPlaybackKey == watchedPlaybackKey &&
            actions.state.value.currentPlaybackKey() == watchedPlaybackKey && isCurrentPlayback() &&
            player.playbackState == Player.STATE_BUFFERING
        ) {
            val decision = bufferMonitor.onBuffering(
                playWhenReady = player.playWhenReady,
                nowMs = System.currentTimeMillis(),
            )
            handleBufferDecision(decision)
        }
    }

    LaunchedEffect(player, lifecycleOwner) {
        // 仅在可见且确实在推进播放时周期保存：暂停/后台时位置不变，反复写历史
        // 会每 5 秒触发一次全量状态更新并产生无意义的磁盘写入。
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(5_000L)
                if (!isCurrentPlayback() || !player.playWhenReady) continue
                saveCurrentProgress(
                    positionMs = player.currentPosition,
                    durationMs = player.duration.takeIf { it > 0L } ?: 0L,
                )
            }
        }
    }

    LaunchedEffect(state.playerSpeed) {
        // 设置值统一收敛到 0.5..3.0，避免异常持久化值让播放器加速到不可用档。
        player.setPlaybackSpeed(PlayerSpeedSetting.clamp(state.playerSpeed))
    }

    LaunchedEffect(Unit) {
        if (isMobile || chrome.touchMode) return@LaunchedEffect
        // 低端电视盒首帧根节点可能尚未挂载：逐帧重试，否则点播播放中整个遥控器无响应。
        for (attempt in 0..4) {
            if (runCatching { playerFocusRequester.requestFocus() }.getOrDefault(false)) break
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    LaunchedEffect(
        isTelevision, rootHasFocus, chrome.visible, chrome.panel,
        firstFrameFailure, playbackFinished, castDialogVisible, p2pLink,
    ) {
        // 播放中焦点被窗口/系统意外清空时自动恢复，避免遥控器按键没有接收节点。
        if (!isTelevision || rootHasFocus || chrome.visible || chrome.panel != PlayerPanel.None) {
            return@LaunchedEffect
        }
        if (firstFrameFailure != null || playbackFinished || castDialogVisible || p2pLink != null) {
            return@LaunchedEffect
        }
        for (attempt in 0..9) {
            androidx.compose.runtime.withFrameNanos { }
            if (rootHasFocus) return@LaunchedEffect
            if (runCatching { playerFocusRequester.requestFocus() }.getOrDefault(false)) {
                return@LaunchedEffect
            }
        }
    }

    PromptTimer(nonce = seekGesturePromptNonce, hideDelayMs = 1_000L) { seekGesturePrompt = null }

    val showLongPressSpeedPrompt = {
        seekGesturePrompt = "${LONG_PRESS_PLAYBACK_SPEED.toString().trimEnd('0').trimEnd('.')}x 倍速播放"
        seekGesturePromptNonce++
    }
    val togglePlaybackByGesture = {
        if (chrome.locked) {
            chrome.bump()
            seekGesturePrompt = "已锁定，先解锁"
        } else if (player.playWhenReady) {
            bufferMonitor.onPaused()
            session.pause(player)
            seekGesturePrompt = "暂停"
        } else {
            session.play(player)
            seekGesturePrompt = "播放"
        }
        seekGesturePromptNonce++
    }
    val seekByGesture = { deltaMs: Long, label: String ->
        if (chrome.locked) {
            chrome.bump()
            seekGesturePrompt = "已锁定，先解锁"
            seekGesturePromptNonce++
        } else {
            val nowMs = System.currentTimeMillis()
            bufferMonitor.onSeekStarted(nowMs)
            lastSeekAtMs = nowMs
            val targetPosition = player.seekByOffset(deltaMs)
            seekGesturePrompt = "$label  ${formatPlayerTime(targetPosition)}"
            seekGesturePromptNonce++
            saveCurrentProgress(
                positionMs = targetPosition,
                durationMs = player.duration.takeIf { it > 0L } ?: 0L,
            )
        }
    }
    val seekByRemote = { deltaMs: Long ->
        val nowMs = System.currentTimeMillis()
        bufferMonitor.onSeekStarted(nowMs)
        lastSeekAtMs = nowMs
        val targetPosition = player.seekByOffset(deltaMs)
        val stepSeconds = (kotlin.math.abs(deltaMs) / 1_000L).coerceAtLeast(1L)
        val action = if (deltaMs < 0L) "快退 $stepSeconds 秒" else "快进 $stepSeconds 秒"
        val durationMs = player.duration.takeIf { it > 0L }
        seekGesturePrompt = if (durationMs == null) {
            "$action  ${formatPlayerTime(targetPosition)}"
        } else {
            "$action  ${formatPlayerTime(targetPosition)} / ${formatPlayerTime(durationMs)}"
        }
        seekGesturePromptNonce++
    }
    val finishRemoteSeek = {
        saveCurrentProgress(
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.takeIf { it > 0L } ?: 0L,
        )
    }
    val changeEpisodeByRemote = { offset: Int ->
        val currentIndex = player.currentMediaItemIndex
        val targetIndex = currentIndex + offset
        if (targetIndex in source.episodes.indices) {
            val targetRaw = source.episodes[targetIndex].url
            val p2p = P2pLink.of(targetRaw)
            if (p2p != null) {
                p2pLink = p2p
                actions.syncPlayerEpisode(targetIndex)
                player.stop()
                player.clearMediaItems()
            } else {
                p2pLink = null
                val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(targetRaw)
                val needsResolve = decoded?.needsSniff == true || decoded?.needsPlayerContent == true ||
                    (decoded == null && looksLikePlayPage(targetRaw))
                if (needsResolve && vodSniffedTargets[targetIndex] == null && targetIndex !in vodSniffFailedIndexes.value) {
                    castScope.launch {
                        resolveVodTarget(targetIndex, targetRaw)?.let { target ->
                            if (player.mediaItemCount > 0 && player.currentMediaItemIndex == targetIndex) {
                                player.replaceMediaItem(targetIndex, buildVodMediaItem(targetIndex, targetRaw, target))
                            }
                        }
                    }
                }
                if (player.mediaItemCount == 0) {
                    player.setMediaItems(
                        source.episodes.mapIndexed { i, item ->
                            buildVodMediaItem(i, item.url, vodSniffedTargets[i])
                        },
                        targetIndex,
                        0L,
                    )
                    player.prepare()
                } else {
                    player.seekTo(targetIndex, 0L)
                }
                session.play(player)
            }
            val action = if (offset < 0) "上一集" else "下一集"
            seekGesturePrompt = "$action  ${source.episodes[targetIndex].title}"
        } else {
            seekGesturePrompt = if (offset < 0) "已经是第一集" else "已经是最后一集"
        }
        seekGesturePromptNonce++
    }
    val cyclePlaybackSpeedByRemote = {
        val currentSpeed = PlayerSpeedSetting.clamp(latestState.playerSpeed)
        val nextSpeed = nextPlaybackSpeed(currentSpeed, PLAYER_SPEED_STEPS)
        player.setPlaybackSpeed(nextSpeed)
        actions.updatePlaybackSpeed(nextSpeed)
        seekGesturePrompt = "当前倍速 ${formatSpeedLabel(nextSpeed)}x"
        seekGesturePromptNonce++
    }

    // 遥控键位统一到 UnifiedRemoteKeyRouter（替代旧 PlayerSeekKeyMap）：键码→动作由绑定表决定。
    val seekKeyMap = remember {
        UnifiedRemoteKeyRouter(
            mode = UnifiedRemoteKeyRouter.PlayerMode.Seek,
            callbacks = UnifiedRemoteKeyRouter.Callbacks(
                onAction = { false },
                chrome = chrome,
            ),
        )
    }
    seekKeyMap.callbacks = UnifiedRemoteKeyRouter.Callbacks(
        onAction = { action ->
            when (action) {
                is UnifiedRemoteKeyRouter.Action.SeekBy -> {
                    seekByRemote(action.deltaMs)
                    true
                }

                is UnifiedRemoteKeyRouter.Action.FinishSeek -> {
                    finishRemoteSeek()
                    true
                }

                is UnifiedRemoteKeyRouter.Action.TogglePlayback -> {
                    togglePlaybackByGesture()
                    true
                }

                is UnifiedRemoteKeyRouter.Action.Play -> {
                    session.play(player)
                    seekGesturePrompt = "播放"
                    seekGesturePromptNonce++
                    true
                }

                is UnifiedRemoteKeyRouter.Action.Pause -> {
                    bufferMonitor.onPaused()
                    session.pause(player)
                    seekGesturePrompt = "暂停"
                    seekGesturePromptNonce++
                    true
                }

                is UnifiedRemoteKeyRouter.Action.ChangeEpisode -> {
                    changeEpisodeByRemote(action.delta)
                    true
                }

                is UnifiedRemoteKeyRouter.Action.CycleSpeed -> {
                    cyclePlaybackSpeedByRemote()
                    true
                }

                is UnifiedRemoteKeyRouter.Action.OpenSettings -> {
                    chrome.openPanel(PlayerPanel.Settings)
                    true
                }

                is UnifiedRemoteKeyRouter.Action.OpenInfo -> {
                    chrome.openPanel(PlayerPanel.Info)
                    true
                }

                // MENU = 选项菜单（Android 标准语义）：打开功能面板，倍速等选项在面板内。
                is UnifiedRemoteKeyRouter.Action.OpenMenu -> {
                    chrome.openPanel(PlayerPanel.Settings)
                    true
                }

                // ESC = 与直播两页一致，直接退出播放页。
                is UnifiedRemoteKeyRouter.Action.Exit -> {
                    exitPlayer()
                    true
                }

                // 停止键：暂停并保持控制栏（dispatchSeek 已下发，此前未接）。
                is UnifiedRemoteKeyRouter.Action.Stop -> {
                    bufferMonitor.onPaused()
                    session.pause(player)
                    chrome.bump()
                    true
                }

                else -> false
            }
        },
        chrome = chrome,
        onBack = handleChromeBack,
    )

    // 8 个分项开关 + 灵敏度 + 边缘保护 + 手势锁：总开关关闭时全部手势失效。
    fun touchCapabilities(): PlayerTouchCapabilities = PlayerTouchCapabilities(
        seekDrag = gesturesEnabled && playbackSettings.gestureHorizontalSeekEnabled,
        doubleTapSeek = gesturesEnabled &&
            (playbackSettings.gestureDoubleTapSideEnabled || playbackSettings.gestureDoubleTapCenterEnabled),
        longPressSpeed = gesturesEnabled && playbackSettings.gestureLongPressSpeedEnabled,
        brightness = gesturesEnabled && playbackSettings.gestureLeftBrightnessEnabled,
        volume = gesturesEnabled && playbackSettings.gestureRightVolumeEnabled,
        verticalSwipeEnabled = gesturesEnabled &&
            (playbackSettings.gestureLeftBrightnessEnabled || playbackSettings.gestureRightVolumeEnabled),
        verticalSwipeLoose = false,
        leftBrightnessEnabled = playbackSettings.gestureLeftBrightnessEnabled,
        rightVolumeEnabled = playbackSettings.gestureRightVolumeEnabled,
        horizontalSeekEnabled = playbackSettings.gestureHorizontalSeekEnabled,
        doubleTapSideEnabled = playbackSettings.gestureDoubleTapSideEnabled,
        doubleTapCenterEnabled = playbackSettings.gestureDoubleTapCenterEnabled,
        longPressSpeedEnabled = playbackSettings.gestureLongPressSpeedEnabled,
        pinchZoomEnabled = gesturesEnabled && playbackSettings.gesturePinchZoomEnabled,
        topSwipeBackEnabled = gesturesEnabled && playbackSettings.gestureTopSwipeBackEnabled,
        sensitivity = playbackSettings.gestureSensitivity,
        edgeGuardEnabled = playbackSettings.gestureEdgeGuardEnabled,
        gestureLockEnabled = playbackSettings.gestureLockEnabled,
    )

    val touchController = remember {
        PlayerTouchGestureHandler(
            activity = activity,
            audioManager = audioManager,
            capabilities = touchCapabilities(),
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
    touchController.callbacks = PlayerTouchCallbacks(
        isLocked = { chrome.locked },
        currentPositionMs = { player.currentPosition.coerceAtLeast(0L) },
        durationMs = { player.duration.takeIf { it > 0L } },
        onToggleControls = {
            if (chrome.panel != PlayerPanel.None) chrome.closePanel() else chrome.toggle()
        },
        onLockedTap = {
            chrome.bump()
            seekGesturePrompt = "已锁定，点“解锁”恢复"
            seekGesturePromptNonce++
        },
        onPlaybackToggle = { togglePlaybackByGesture() },
        onSeekBy = { deltaMs, label -> seekByGesture(deltaMs, label) },
        onSeekDragPreview = { positionMs, durationMs ->
            seekGesturePrompt = "进度 ${formatPlayerTime(positionMs)} / ${formatPlayerTime(durationMs)}"
            seekGesturePromptNonce++
        },
        onSeekDragCommit = { positionMs ->
            val nowMs = System.currentTimeMillis()
            bufferMonitor.onSeekStarted(nowMs)
            lastSeekAtMs = nowMs
            player.seekTo(positionMs)
            seekGesturePromptNonce++
            saveCurrentProgress(
                positionMs = positionMs,
                durationMs = player.duration.takeIf { it > 0L } ?: 0L,
            )
        },
        onBrightnessChanged = { brightness, percent ->
            seekGesturePrompt = "亮度 $percent%"
            seekGesturePromptNonce++
        },
        onVolumeChanged = { volume, maxVolume ->
            seekGesturePrompt = "音量 $volume/$maxVolume"
            seekGesturePromptNonce++
        },
        onLongPressStart = {
            if (!longPressSpeedActive) longPressOriginalSpeed = player.playbackParameters.speed
            longPressSpeedActive = true
            player.setPlaybackSpeed(LONG_PRESS_PLAYBACK_SPEED)
            showLongPressSpeedPrompt()
        },
        onLongPressEnd = {
            longPressSpeedActive = false
            player.setPlaybackSpeed(PlayerSpeedSetting.clamp(longPressOriginalSpeed))
            seekGesturePrompt = null
        },
        onPinchZoom = { factor ->
            // 以画面比例档位承接捏合缩放：放大切“裁剪铺满”，缩小回“原始比例”；之间设冷却避免抖动。
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastPinchSwitchAtMs >= 600L) {
                when {
                    factor > 1.12f && videoScaleMode != VideoScaleMode.Zoom -> {
                        actions.updateContentVideoScaleMode(videoScaleContentKey, VideoScaleMode.Zoom)
                        lastPinchSwitchAtMs = nowMs
                    }
                    factor < 0.89f && videoScaleMode != VideoScaleMode.Fit -> {
                        actions.updateContentVideoScaleMode(videoScaleContentKey, VideoScaleMode.Fit)
                        lastPinchSwitchAtMs = nowMs
                    }
                }
            }
        },
        // PA-6：顶部下滑返回与 BACK 键走同一套层级：先关面板 / 收控件，
        // 无可收起时才退出播放器；锁定时手势层已拦截，这里不响应。
        onTopSwipeBack = {
            when (playerChromeBackAction(
                locked = chrome.locked,
                panel = chrome.panel,
                extraLayerOpen = false,
                visible = chrome.visible,
                dismissControls = true,
            )) {
                PlayerChromeBackAction.ClosePanel -> chrome.closePanel()
                PlayerChromeBackAction.HideControls -> chrome.hide()
                PlayerChromeBackAction.Exit -> exitPlayer()
                else -> Unit
            }
        },
    )
    touchController.capabilities = touchCapabilities()
    touchController.doubleTapSeekMs = playbackSettings.fastSeekStepSeconds.toLong() * 1_000L
    seekKeyMap.seekStepSeconds = playbackSettings.fastSeekStepSeconds
    seekKeyMap.bindings = state.appSettings.remoteKeyBindings
    DisposableEffect(player, activity, initialScreenBrightness) {
        onDispose {
            touchController.release()
            activity?.window?.restoreScreenBrightness(initialScreenBrightness)
        }
    }

    // 手机端退后台行为：pause 暂停；audio 继续出声；pip 尝试画中画，失败回退 audio。
    // 三种模式都不在此处 release：播放器只在离开播放页（组合销毁）时释放。
    run {
        DisposableEffect(lifecycleOwner, player, activity, isTelevision, backgroundPlaybackMode) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (!isTelevision && event == Lifecycle.Event.ON_STOP && player.isPlaying) {
                    when (backgroundPlaybackMode) {
                        "audio" -> Unit
                        "pip" -> enterPictureInPictureSafely(activity)
                        else -> session.pause(player)
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    Box(
        modifier = run {
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(playerFocusRequester)
                .onFocusChanged { rootHasFocus = it.hasFocus }
                .playerKeyInput(seekKeyMap, chrome)
                .focusable()
        },
    ) {
        val effectivePosterUrl = if (state.appSettings.musicPosterApi.isNotBlank()) {
            // 设置了音乐封面 API：用 URL 模板替换占位符后取封面，作为纯音频/加载时的背景。
            state.appSettings.musicPosterApi
                .replace("{name}", movie.name)
                .replace(" ", "%20")
        } else {
            movie.posterUrl
        }
        PlayerSurface(
            player = player,
            resizeMode = videoScaleMode,
            showBuffering = false,
            posterUrl = effectivePosterUrl,
            // 竖屏全屏：字幕浮在底栏上方；控件收起时下移，避免常驻遮挡画面。
            subtitleBottomPaddingDp = if (isMobile && isPortrait) {
                if (chrome.visible) 168 else 92
            } else {
                0
            },
            configure = { view ->
                // 电视模式不挂触摸监听；手机端即使关闭手势也要保留单击唤出/收起控制栏。
                // 手势开关只关闭拖动/双击/长按等动作，单击唤出控件始终可用。
                if (!isTelevision) {
                    view.setOnTouchListener(touchController)
                } else {
                    view.setOnTouchListener(null)
                }
            },
        )
        // #262/#50：切集过渡遮罩叠在画面之上、控制条之下；只改 alpha，不动播放器实例。
        if (episodeFadeAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = episodeFadeAlpha * 0.92f)),
            )
        }
        // 片尾倒计时：明确告知用户将在几秒后切到下一集。
        if (autoNextCountdownRemaining > 0 && firstFrameFailure == null && !playbackFinished) {
            GesturePrompt(
                text = "即将播放下一集 · ${autoNextCountdownRemaining}s",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp),
            )
        }
        val failureKind = firstFrameFailure
        val overlayStatus = when {
            playbackFinished -> PlaybackStatus.Finished(
                title = "已播完",
                message = "${movie.name} 已播放完毕，可返回详情页。",
            )
            failureKind != null -> {
                // FongMi 起播失败会把 Result.msg 展示给用户（「未扫码登录」「链接失效」）。
                // 这里把最近一次 playerContent 的站点提示拼进原因，避免只有统一的「解析失败」。
                val siteMessage = com.tvbox.app.spider.SpiderRuntime.lastPlaybackMessage()
                val failureHint = com.tvbox.app.spider.SpiderRuntime.lastFailureHint()
                val detailLines = buildList {
                    if (failureHint.isNotBlank()) add(failureHint)
                    if (siteMessage.isNotBlank()) add("提示：$siteMessage")
                }
                PlaybackStatus.Failed(
                    kind = failureKind,
                    title = playbackFailureTitle(failureKind),
                    message = (listOf(playbackFailureMessage(failureKind)) + detailLines).joinToString("\n"),
                    nextLabel = if (movie.playSources.size > 1) "下一线路" else null,
                )
            }
            player.playWhenReady && !firstFrameRendered && !session.interrupted &&
                chrome.panel == PlayerPanel.None -> PlaybackStatus.Loading("正在加载 ${movie.name}…")
            else -> PlaybackStatus.Hidden
        }
        PlaybackStatusOverlay(
            status = overlayStatus,
            onRetry = {
                val parseFailed = firstFrameFailure == PlaybackFailureKind.ParseFailed
                firstFrameFailure = null
                firstFrameRendered = false
                autoReconnectTried = 0
                if (parseFailed) {
                    // 解析失败重试：清掉当前集缓存/失败标记并重跑解析（静态提取/嗅探），
                    // 不能直接 prepare——队列里仍是播放网页地址，喂给 ExoPlayer 必报容器错误。
                    val index = state.playerEpisodeIndex
                    retryStartPositionMs = player.currentPosition.coerceAtLeast(0L)
                    vodSniffedTargets.remove(index)
                    vodEpisodeVariants.remove(index)
                    vodSniffFailedIndexes.value = vodSniffFailedIndexes.value - index
                    vodResolveRetryNonce++
                } else {
                    playbackWatchdog.onSourceRequested(System.currentTimeMillis())
                    player.prepare()
                    session.play(player)
                }
            },
            onNext = if (movie.playSources.size > 1) {
                {
                    val nextIndex = (state.playerSourceIndex + 1) % movie.playSources.size
                    saveCurrentProgress(player.currentPosition, currentDurationMs())
                    val switched = actions.switchPlayerSource(
                        nextIndex,
                        resumeAnchor.positionForFailure(player.currentPosition),
                        playWhenReady = true,
                    )
                    if (switched) {
                        firstFrameFailure = null
                    } else {
                        firstFrameFailure = PlaybackFailureKind.SourceFailed
                        playbackNotice = "切换线路失败，请重试或选择其它来源"
                        playbackNoticeNonce++
                    }
                }
            } else {
                null
            },
            // 失败卡上的手动跨源救援：不受「每片自动一次」限制，用户随时可再发起；
            // ViewModel 内的进行中守卫防止并发重复探测。
            onRescue = if (failureKind != null && state.appSettings.playbackAgentAutoSwitchEnabled) {
                {
                    playbackNotice = "播放管家：正在其它源查找同名影片…"
                    playbackNoticeNonce++
                    actions.rescuePlaybackAcrossSources(
                        positionMs = resumeAnchor.positionForFailure(player.currentPosition),
                        playWhenReady = true,
                    ) { rescued ->
                        playbackNotice = if (rescued) {
                            "播放管家：已切换到其它源的同名线路继续播放"
                        } else {
                            "未在其它源找到可播的同名影片"
                        }
                        playbackNoticeNonce++
                    }
                }
            } else {
                null
            },
            modifier = Modifier.align(Alignment.Center),
            retryFocusRequester = if (isTelevision) overlayRetryFocus else null,
            finishedBackFocusRequester = if (isTelevision) finishedBackFocus else null,
            onFinishedBack = { exitPlayer() },
        )
        val currentEpisodeIndex = if (player.mediaItemCount == 0) {
            state.playerEpisodeIndex.coerceIn(0, source.episodes.lastIndex)
        } else {
            player.currentMediaItemIndex.coerceIn(0, source.episodes.lastIndex)
        }
        val currentEpisodeTitle = source.episodes[currentEpisodeIndex].title
        val changeEpisode = { index: Int ->
            if (index in source.episodes.indices) {
                saveCurrentProgress(player.currentPosition, currentDurationMs())
                // 目标集若是嗅探占位（parse=1 且未解析）就直接 seekTo，ExoPlayer 拿到伪协议
                // 会报错导致「下一集/下一首」点了无响应。这里在切换前先按需解析该集，
                // 命中缓存时同步替换占位再 seek；未命中则先在队列上放占位、交给按需嗅探 effect
                // 后台解析替换（与主起播路径一致），避免阻塞点击。
                val targetRaw = source.episodes[index].url
                val p2p = P2pLink.of(targetRaw)
                if (p2p != null) {
                    p2pLink = p2p
                    actions.syncPlayerEpisode(index)
                    player.stop()
                    player.clearMediaItems()
                } else {
                    p2pLink = null
                    val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(targetRaw)
                    val needsSniff = decoded?.needsSniff == true
                    val needsPlayerContent = decoded?.needsPlayerContent == true
                    // 未包装的播放网页集：与嗅探占位一样先按需解析再替换，避免 ExoPlayer 直接读 HTML。
                    val needsPageResolve = decoded == null && looksLikePlayPage(targetRaw)
                    if ((needsSniff || needsPlayerContent || needsPageResolve) &&
                        vodSniffedTargets[index] == null && index !in vodSniffFailedIndexes.value
                    ) {
                        castScope.launch {
                            resolveVodTarget(index, targetRaw)?.let { target ->
                                if (player.mediaItemCount > 0 && player.currentMediaItemIndex == index) {
                                    player.replaceMediaItem(index, buildVodMediaItem(index, targetRaw, target))
                                }
                            }
                        }
                    }
                    val skipMs = state.appSettings.introSkipSeconds.toLong() * 1_000L
                    if (player.mediaItemCount == 0) {
                        // 上一集是 P2P 链接时队列已被清空：切回普通集必须重建队列，否则 seekTo 无效果。
                        player.setMediaItems(
                            source.episodes.mapIndexed { i, item ->
                                buildVodMediaItem(
                                    index = i,
                                    rawUrl = item.url,
                                    target = if (i == index) vodSniffedTargets[index] else vodSniffedTargets[i],
                                )
                            },
                            index,
                            skipMs,
                        )
                        player.prepare()
                    } else {
                        player.seekTo(index, skipMs)
                    }
                    introSkipPending = skipMs > 0L
                    session.play(player)
                }
            }
        }
        val switchQuality = { qualityIndex: Int ->
            val index = player.currentMediaItemIndex.coerceAtLeast(0)
            val variants = vodEpisodeVariants[index]
            val variant = variants?.variants?.getOrNull(qualityIndex)
            if (variants != null && variant != null && qualityIndex != variants.selectedIndex) {
                val positionMs = player.currentPosition.coerceAtLeast(0L)
                val wasPlaying = player.playWhenReady
                vodEpisodeVariants[index] = variants.copy(selectedIndex = qualityIndex)
                vodSniffedTargets[index] = variant.target
                firstFrameRendered = false
                firstFrameFailure = null
                playbackWatchdog.onSourceRequested(System.currentTimeMillis())
                bufferMonitor.onMediaChanged()
                resumeAnchor.update(positionMs)
                lastSeekAtMs = System.currentTimeMillis()
                player.setMediaItems(
                    source.episodes.mapIndexed { i, item ->
                        buildVodMediaItem(
                            index = i,
                            rawUrl = item.url,
                            target = if (i == index) variant.target else vodSniffedTargets[i],
                        )
                    },
                    index,
                    positionMs,
                )
                player.prepare()
                if (wasPlaying) {
                    session.play(player)
                } else {
                    session.preparePlayback(player)
                    session.pause(player)
                }
                seekGesturePrompt = "已切换清晰度：${variant.label}"
                seekGesturePromptNonce++
                chrome.interaction++
            }
        }
        // 播放进度每 250ms 变化一次，但下列派生数据只随影片/剧集变化。
        // 缓存引用，避免每次重组都重建列表导致面板整棵树无意义比较。
        val chromeEpisodeTitles = remember(source) { source.episodes.map { it.title } }
        val chromeSources = remember(movie) {
            movie.playSources.map { PlayerChromeSource(name = it.name, lineId = it.lineId) }
        }
        val chromeSourceEnabled = remember(movie, currentEpisodeTitle, currentEpisodeIndex) {
            movie.playSources.map { candidate ->
                correspondingEpisodeIndex(candidate, currentEpisodeTitle, currentEpisodeIndex) != null
            }
        }
        val currentVariants = vodEpisodeVariants[currentEpisodeIndex]
        val qualityTracks = remember(currentVariants) {
            currentVariants?.variants?.mapIndexed { i, variant ->
                PlayerChromeTrack(
                    id = i.toString(),
                    label = variant.label,
                    selected = i == currentVariants.selectedIndex,
                )
            }.orEmpty()
        }
        val chromePlaybackUrls = remember(
            source,
            currentEpisodeIndex,
            vodSniffedTargets[currentEpisodeIndex]?.url,
            vodEpisodeVariants[currentEpisodeIndex]?.selectedIndex,
        ) {
            val qualityLabel = vodEpisodeVariants[currentEpisodeIndex]
                ?.selected
                ?.label
                ?.takeIf { it.isNotBlank() && it != "默认" }
            listOf(
                PlayerChromeUrl(
                    label = if (qualityLabel != null) "实际播放地址（点播线路 · $qualityLabel）" else "实际播放地址（点播线路）",
                    url = vodSniffedTargets[currentEpisodeIndex]?.url
                        // tvbox-play 包装地址解码为真实目标（嗅探占位显示嗅探页地址）。
                        ?: com.tvbox.app.spider.PlaybackPlayUrl.unwrap(
                            source.episodes[currentEpisodeIndex].url,
                        ),
                ),
            )
        }
        // 播放信息面板展示当前实际请求头（UA/Referer）：与播放数据源口径一致，便于排查 403。
        val chromeRequestHeaders = remember(
            source,
            currentEpisodeIndex,
            vodSniffedTargets[currentEpisodeIndex]?.url,
            vodEpisodeVariants[currentEpisodeIndex]?.selectedIndex,
        ) {
            normalizePlaybackHeaders(
                vodSniffedTargets[currentEpisodeIndex]?.headers
                    ?: com.tvbox.app.spider.PlaybackPlayUrl.decode(
                        source.episodes[currentEpisodeIndex].url,
                    )?.headers
                    ?: emptyMap(),
            )
        }
        val chromeRequestUserAgent = run {
            val headerUa = chromeRequestHeaders.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            headerUa ?: playbackFallbackUserAgent(
                runCatching {
                    java.net.URI(chromePlaybackUrls.firstOrNull()?.url.orEmpty()).host
                }.getOrNull().orEmpty(),
            )
        }
        val chromeRequestReferer = chromeRequestHeaders.entries
            .firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
        // 卡顿优化：本页每 250ms 进度 tick 重组一次，capabilities/actions 若就地重建，
        // 共享层按引用做的 remember 缓存会全部失效，控件树（顶栏/面板/功能行）每 tick 白白重组。
        // 这里显式记忆：lambda 只捕获 remember 的稳定实例与 by-remember 委托变量，
        // key 覆盖所有影响文案/语义的取值，取值变化时才重建。
        // 点播弹幕：自动=订阅模板优先、未配置时回退公共弹幕库 danmu.zxz.ee；
        // 公共弹幕库=始终 danmu.zxz.ee；关闭=不展示弹幕入口。
        val danmakuSource = state.appSettings.vodDanmakuSource
        val subscriptionDanmakuTemplate = state.webTvDanmakuTemplate
        val danmakuTemplate = when (danmakuSource) {
            VodDanmakuSource.Off -> ""
            VodDanmakuSource.PublicLibrary -> VodDanmakuClient.PUBLIC_LIBRARY_TEMPLATE
            VodDanmakuSource.Auto -> subscriptionDanmakuTemplate.ifBlank { VodDanmakuClient.PUBLIC_LIBRARY_TEMPLATE }
        }
        // FongMi sites[].danmaku=0：该站停用弹幕自动搜索，不开放弹幕入口。
        val siteDanmakuAllowed = state.appSettings.customVideoApiLines
            .firstOrNull { it.id == movie.apiLineId }
            ?.baseUrl
            ?.let { com.tvbox.app.spider.SpiderSourceCodec.decode(it) }
            ?.danmaku != 0
        // {url}/{urlMd5} 取当前集播放链接：平台视频页/占位 id 还原，否则优先解析后的实际播放地址。
        val danmakuVideoUrl = VodDanmakuClient.publicVideoUrl(
            com.tvbox.app.spider.PlaybackPlayUrl.unwrap(source.episodes[currentEpisodeIndex].url),
            vodSniffedTargets[currentEpisodeIndex]?.url,
        )
        val danmakuAvailable = danmakuTemplate.isNotBlank() && siteDanmakuAllowed &&
            (!VodDanmakuClient.requiresVideoUrl(danmakuTemplate) || danmakuVideoUrl.isNotBlank())
        // {episode} 占位符：取当前集序号（第 1 集为 1），与 TVBox 生态常见编号习惯一致。
        val danmakuEpisode = currentEpisodeIndex + 1
        var danmakuEnabled by remember(movie.apiLineId, movie.id, currentEpisodeIndex) { mutableStateOf(false) }
        val danmakuBus = remember { MutableSharedFlow<DanmakuMessage>(extraBufferCapacity = 64) }
        // 当前集已加载的弹幕（按时间升序），切集/换源时清空重建。
        var danmakuMessages by remember(movie.apiLineId, movie.id, currentEpisodeIndex) {
            mutableStateOf<List<com.tvbox.app.data.VodDanmakuMessage>>(emptyList())
        }
        // 加载当前集弹幕：仅在用户开启时拉取一次，失败则静默关闭不打断播放。
        LaunchedEffect(danmakuEnabled, danmakuTemplate, movie.name, danmakuEpisode, danmakuVideoUrl) {
            if (!danmakuEnabled || danmakuTemplate.isBlank()) return@LaunchedEffect
            com.tvbox.app.data.VodDanmakuClient.load(
                danmakuTemplate,
                movie.name,
                danmakuEpisode.toString(),
                danmakuVideoUrl,
            )
                .collect { result ->
                    danmakuMessages = when (result) {
                        is com.tvbox.app.data.VodDanmakuResult.Success -> result.messages
                        com.tvbox.app.data.VodDanmakuResult.Empty -> {
                            danmakuEnabled = false
                            emptyList()
                        }
                    }
                }
        }
        // 时间轴同步：随播放位置推进，仅把到达出现时刻的弹幕投递给 overlay。
        LaunchedEffect(danmakuEnabled, danmakuMessages, movie.apiLineId, movie.id, currentEpisodeIndex) {
            if (!danmakuEnabled) return@LaunchedEffect
            val sorted = danmakuMessages.sortedBy { it.timeMs }
            var nextIndex = 0
            var lastPosMs = player.currentPosition.coerceAtLeast(0L)
            while (true) {
                delay(250L)
                val posMs = player.currentPosition.coerceAtLeast(0L)
                if (posMs < lastPosMs) {
                    // 拖动进度/切集：回退到从当前位置重新计算。
                    nextIndex = sorted.indexOfFirst { it.timeMs >= posMs }.takeIf { it >= 0 } ?: sorted.size
                } else {
                    while (nextIndex < sorted.size && sorted[nextIndex].timeMs <= posMs) {
                        val m = sorted[nextIndex]
                        danmakuBus.tryEmit(
                            DanmakuMessage(
                                userName = "",
                                text = m.text,
                                color = m.color,
                            ),
                        )
                        nextIndex++
                    }
                }
                lastPosMs = posMs
            }
        }
        val chromeCapabilities = remember(canCast, castingDevice, isTelevision, abLoopState, danmakuAvailable, danmakuEnabled, qualityTracks) {
            PlayerChromeCapabilities(
                seek = true,
                episodes = true,
                sources = true,
                qualities = qualityTracks.size > 1,
                speed = true,
                resize = true,
                skip = true,
                audioTracks = true,
                subtitleTracks = true,
                info = true,
                url = true,
                settings = true,
                cast = canCast,
                castLabel = if (canCast) {
                    if (castingDevice != null) "停止投屏" else "投屏"
                } else {
                    null
                },
                castActive = castingDevice != null,
                // 手机/平板点播提供全屏切换（与直播竖版同规则：竖屏精简只留全屏+返回）。
                orientation = !isTelevision,
                lock = !isTelevision,
                // AB 循环：单按钮状态机（关闭 → 设 A → 设 B 开启 → 关闭），
                // 竖屏精简模式会由共享层自动清空 actions，与既有裁剪规则一致。
                actions = listOfNotNull(
                    PlayerChromeAction(
                        label = AbLoopPolicy.label(abLoopState),
                        primary = abLoopState.isActive,
                        onClick = {
                            val (next, message) = AbLoopPolicy.advance(abLoopState, player.currentPosition)
                            abLoopState = next
                            seekGesturePrompt = message
                            seekGesturePromptNonce++
                        },
                    ),
                    if (abLoopState.pointA != null) {
                        PlayerChromeAction(label = "清除AB") {
                            abLoopState = AbLoopState()
                            seekGesturePrompt = "已清除 AB 循环"
                            seekGesturePromptNonce++
                        }
                    } else {
                        null
                    },
                    if (danmakuAvailable) {
                        PlayerChromeAction(
                            label = if (danmakuEnabled) "关弹幕" else "弹幕",
                            primary = danmakuEnabled,
                            onClick = { danmakuEnabled = !danmakuEnabled },
                        )
                    } else {
                        null
                    },
                ),
            )
        }
        // 点播弹幕叠加层：叠在画面之上、控制条之下；时间轴同步由上方 LaunchedEffect 驱动。
        if (danmakuEnabled && danmakuMessages.isNotEmpty()) {
            DanmakuOverlay(
                messages = danmakuBus,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val chromeActions = remember(
            state, player, actions, currentEpisodeIndex, videoScaleContentKey, qualityTracks,
            castingDevice,
        ) {
            PlayerChromeActions(
                onToggle = { togglePlaybackByGesture() },
                onSeek = { position ->
                    val nowMs = System.currentTimeMillis()
                    bufferMonitor.onSeekStarted(nowMs)
                    lastSeekAtMs = nowMs
                    player.seekTo(position)
                    saveCurrentProgress(position, currentDurationMs())
                },
                onSeekBy = { delta ->
                    seekByGesture(delta, if (delta < 0) "快退 ${-delta / 1000} 秒" else "快进 ${delta / 1000} 秒")
                },
                onPrevious = { changeEpisode(currentEpisodeIndex - 1) },
                onNext = { changeEpisode(currentEpisodeIndex + 1) },
                onSelectEpisode = changeEpisode,
                onSelectQuality = switchQuality,
                onSelectSource = { index ->
                    saveCurrentProgress(player.currentPosition, currentDurationMs())
                    actions.switchPlayerSource(index, resumeAnchor.positionForFailure(player.currentPosition), player.playWhenReady)
                },
                onSelectSpeed = { speed ->
                    val clamped = PlayerSpeedSetting.clamp(speed)
                    player.setPlaybackSpeed(clamped)
                    actions.updatePlaybackSpeed(clamped)
                },
                onSelectResize = { mode -> actions.updateContentVideoScaleMode(videoScaleContentKey, mode) },
                onSelectAudioTrack = { player.selectAudioTrack(it) },
                onSelectSubtitleTrack = { trackId ->
                    player.selectSubtitleTrack(trackId)
                    actions.updateContentSubtitleTrack(videoScaleContentKey, trackId)
                },
                onBack = { exitPlayer() },
                onOrientation = { manualPortrait = !manualPortrait },
                onCast = {
                    if (castingDevice != null) stopCasting() else castDialogVisible = true
                },
                onSettings = { chrome.openPanel(PlayerPanel.Settings) },
                onLockChange = { locked ->
                    // 不再跟随 gestureLockEnabled：锁屏按钮是常显入口，锁定/解锁必须始终生效。
                    chrome.interaction++
                    if (locked) {
                        touchController.cancelPendingGestures()
                    }
                    seekGesturePrompt = if (locked) "播放已锁定" else "已解锁"
                    seekGesturePromptNonce++
                },
                onInteraction = { chrome.interaction++ },
            )
        }
        PlaybackProgressHost(playbackHost) { progress, playing ->
        PlayerChrome(
            state = chrome,
            data = PlayerChromeData(
                title = movie.name,
                subtitle = listOf(
                    chromeSources.getOrNull(state.playerSourceIndex)?.name.orEmpty(),
                    chromeEpisodeTitles.getOrNull(currentEpisodeIndex).orEmpty(),
                ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null },
                episodes = chromeEpisodeTitles,
                sources = chromeSources,
                episodeIndex = currentEpisodeIndex,
                sourceIndex = state.playerSourceIndex,
                sourceEnabled = chromeSourceEnabled,
                positionMs = progress.positionMs,
                durationMs = progress.durationMs,
                bufferedMs = progress.bufferedMs,
                playing = playing,
                speed = state.playerSpeed,
                resizeMode = videoScaleMode,
                sourceLatencies = state.sourceLatencies,
                buffering = player.playbackState == Player.STATE_BUFFERING,
                audioTracks = playerTracks.audioTracks,
                subtitleTracks = playerTracks.subtitleTracks,
                qualities = qualityTracks,
                playbackInfo = diagnostics?.info,
                decoderStrategy = state.appSettings.decoderStrategy,
                decoderFallbackKinds = HardwareDecoderFallbackNotice.kinds,
                playbackUrls = chromePlaybackUrls,
                playbackUserAgent = chromeRequestUserAgent,
                playbackReferer = chromeRequestReferer,
            ),
            capabilities = chromeCapabilities,
            hiddenControls = state.appSettings.playerHiddenControls,
            hiddenControlsBySurface = state.appSettings.playerHiddenControlsBySurface,
            surface = com.tvbox.app.domain.PlayerSurface.Vod,
            actions = chromeActions,
            touch = isMobile,
            episodeSortReverse = state.appSettings.episodeSortReverse,
            onSortReverse = { actions.toggleEpisodeSortReverse() },
            introSkipSeconds = state.appSettings.introSkipSeconds,
            outroSkipSeconds = state.appSettings.outroSkipSeconds,
            onIntroSkip = { actions.updateIntroSkipSeconds(it) },
            onOutroSkip = { actions.updateOutroSkipSeconds(it) },
        )
        }
        val playbackStatus = playbackIssue?.message ?: playbackNotice
        if (playbackStatus != null) {
            GesturePrompt(
                text = playbackStatus,
                textColor = if (playbackIssue != null) TvColors.Warning else TvColors.Accent,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = 112.dp),
            )
        }
        if (seekGesturePrompt != null) {
            GesturePrompt(
                text = seekGesturePrompt.orEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 164.dp),
            )
        }
        p2pLink?.let { link ->
            AlertDialog(
                onDismissRequest = { p2pLink = null },
                title = { Text("磁力/电骡链接") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("本集是 P2P 链接，应用内置播放器不支持 BT 下载。")
                        Text(link, style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText("P2P", link),
                        )
                        playbackNotice = "已复制链接"
                        playbackNoticeNonce++
                        p2pLink = null
                    }) { Text("复制链接") }
                },
                dismissButton = {
                    Button(onClick = {
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(link),
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        val opened = runCatching { context.startActivity(intent) }.isSuccess
                        if (!opened) {
                            playbackNotice = "未找到可打开该链接的应用，请复制后到 BT 客户端使用"
                            playbackNoticeNonce++
                        }
                        p2pLink = null
                    }) { Text("外部播放器") }
                },
            )
        }
        if (canCast && castDialogVisible) {
            AlertDialog(
                onDismissRequest = { castDialogVisible = false },
                title = { Text("投屏到电视") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("仅手机端可用；请确保手机与电视连接同一 Wi-Fi，且电视已开启 DLNA/UPnP 投屏。")
                        if (castDiscovering) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("正在搜索 DLNA/UPnP 设备…")
                        }
                        castError?.let { message ->
                            Text(message, color = TvColors.Danger)
                        }
                        if (castDevices.isNotEmpty()) {
                            castDevices.forEach { device ->
                                ControlButton(
                                    text = device.name,
                                    onClick = { startCasting(device) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else if (!castDiscovering) {
                            Text("未发现设备，请确认电视已开启 DLNA/UPnP 投屏后再重新搜索。")
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { castSearchNonce++ }) { Text("重新搜索") }
                },
                dismissButton = {
                    Button(onClick = { castDialogVisible = false }) { Text("关闭") }
                },
            )
        }
    }
}

@Composable
private fun GesturePrompt(
    text: String,
    textColor: Color = TvColors.Accent,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xB8000000))
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = textColor,
        )
    }
}

/**
 * 尽力进入画中画：API 26+、系统声明支持 PiP 时才尝试。
 * 失败（例如 Manifest 未声明 supportsPictureInPicture）不抛异常，退后台继续音频播放。
 */
private fun enterPictureInPictureSafely(activity: android.app.Activity?): Boolean {
    if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
    return runCatching {
        activity.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
        true
    }.getOrDefault(false)
}

/**
 * 重建播放器（切换解码策略）时的续播种子。
 * 旧播放器离开组合时记录一次，新播放器建源后立即消费，避免影响后续换源/换集。
 */
private class PlaybackRebuildSeed {
    private var episodeIndex: Int = -1
    private var positionMs: Long = 0L

    fun remember(player: ExoPlayer) {
        // 只要已定位到某一集（含位置 0：刚开播就切换解码策略）就记录续播种子，
        // 否则新播放器会从头开始而丢失"第几集"的上下文。
        if (player.currentMediaItemIndex >= 0) {
            episodeIndex = player.currentMediaItemIndex
            positionMs = player.currentPosition.coerceAtLeast(0L)
        }
    }

    fun consume(): Pair<Int, Long>? {
        if (episodeIndex < 0) return null
        val seed = episodeIndex to positionMs
        episodeIndex = -1
        positionMs = 0L
        return seed
    }
}

private data class PlaybackIssueMessages(
    val switchPrefix: String,
    val finalPrefix: String,
    val message: String,
)

private fun TvBoxUiState.currentPlaybackKey(): String? {
    val movie = detailMovie ?: return null
    val source = movie.playSources.getOrNull(playerSourceIndex) ?: return null
    val episode = source.episodes.getOrNull(playerEpisodeIndex) ?: return null
    return listOf(movie.apiLineId, movie.id, playerSourceIndex, playerEpisodeIndex, episode.url).joinToString("|")
}

private fun PlaybackBufferDecision.toPlaybackIssueMessages(): PlaybackIssueMessages {
    return when (reason) {
        SlowBufferReason.StartupTooLong,
        SlowBufferReason.ContinuousBufferTooLong,
        -> PlaybackIssueMessages(
            switchPrefix = "播放管家：当前线路缓冲超过 5 秒",
            finalPrefix = "当前线路缓冲超过 5 秒，播放管家已尝试所有可用线路",
            message = "当前线路缓冲超过 5 秒",
        )
        SlowBufferReason.FrequentBuffering -> PlaybackIssueMessages(
            switchPrefix = "播放管家：当前线路频繁卡顿",
            finalPrefix = "当前线路频繁卡顿，播放管家已尝试所有可用线路",
            message = "当前线路频繁卡顿",
        )
        SlowBufferReason.CumulativeBufferTooLong -> PlaybackIssueMessages(
            switchPrefix = "播放管家：当前线路累计缓冲过久",
            finalPrefix = "当前线路累计缓冲过久，播放管家已尝试所有可用线路",
            message = "当前线路累计缓冲过久",
        )
    }
}

private fun ExoPlayer.seekByOffset(deltaMs: Long): Long {
    val durationMs = duration.takeIf { it > 0L }
    val targetPosition = (currentPosition + deltaMs)
        .coerceAtLeast(0L)
        .let { position -> durationMs?.let { position.coerceAtMost(it) } ?: position }
    seekTo(targetPosition)
    return targetPosition
}

private const val LONG_PRESS_PLAYBACK_SPEED = 3f
// #262/#50：切集遮罩淡入/淡出时长与完全遮盖的保持时长（毫秒）。
private const val EPISODE_FADE_DURATION_MS = 180
private const val EPISODE_FADE_HOLD_MS = 220L

private fun PlaybackAgentDecision.toPlaybackNotice(prefix: String): String {
    val sourceName = nextSourceName
    return if (sourceName.isNullOrBlank()) {
        "$prefix，正在自动切换下一条线路"
    } else {
        "$prefix，已切换到 $sourceName"
    }
}
