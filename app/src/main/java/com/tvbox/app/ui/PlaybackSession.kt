package com.tvbox.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.tvbox.app.domain.PlaybackInterruptionPolicy

internal class PlaybackSession {
    private val policy = PlaybackInterruptionPolicy()
    private var revision by mutableIntStateOf(0)
    val canPlay: Boolean get() { revision; return policy.playbackAllowed }
    val interrupted: Boolean get() { revision; return policy.interrupted }
    fun foreground() { policy.enterForeground(); revision++ }
    fun background() { policy.leaveForeground(); revision++ }
    fun interrupt() { policy.interrupt(); revision++ }
    fun pause(player: Player) { policy.pause(); revision++; player.pause() }
    fun play(player: Player) {
        if (policy.requestPlay()) { revision++; player.play() }
    }
    fun preparePlayback(player: Player) { player.playWhenReady = canPlay }
}

@Composable
internal fun rememberPlaybackSession(): PlaybackSession = remember { PlaybackSession() }

@Composable
internal fun BindPlaybackSession(
    session: PlaybackSession,
    player: ExoPlayer?,
    onInterrupted: () -> Unit = {},
    /** 手机端「仅音频/画中画」后台模式：ON_PAUSE/ON_STOP 是预期路径，不打断不暂停（PA-3）。
     *  系统音频焦点丢失仍由下方 Player.Listener 的 interrupt() 兜底；TV 端恒为 false。 */
    backgroundPlaybackAllowed: Boolean = false,
) {
    val owner = LocalLifecycleOwner.current
    val latestInterrupted by rememberUpdatedState(onInterrupted)
    val latestPlayer by rememberUpdatedState(player)
    val latestBackgroundAllowed by rememberUpdatedState(backgroundPlaybackAllowed)
    DisposableEffect(session, owner) {
        if (!latestBackgroundAllowed &&
            !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) session.background()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> session.foreground()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    // backgroundPlaybackAllowed（audio/pip 模式）下退后台是预期行为：
                    // 不置 background（保持 canPlay）、不 pause、不触发进度打断回调；
                    // 否则这里会在 PlayerScreen 的模式 observer（ON_STOP 才分模式）
                    // 之前把播放器无条件暂停，后台播放设置实际失效。
                    if (!latestBackgroundAllowed) {
                        session.background()
                        latestPlayer?.pause()
                        latestInterrupted()
                    }
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(player, session) {
        player?.setAudioAttributes(AudioAttributes.DEFAULT, true)
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) interrupt()
            }
            override fun onPlaybackSuppressionReasonChanged(reason: Int) {
                if (reason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS) interrupt()
            }
            private fun interrupt() {
                if (!session.interrupted) {
                    session.interrupt()
                    player?.pause()
                    latestInterrupted()
                }
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    LaunchedEffect(player, session.canPlay) {
        player?.let { session.preparePlayback(it) }
    }
}
