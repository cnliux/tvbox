package com.tvbox.app.ui

import android.util.TypedValue
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.tvbox.app.ui.theme.TvColors
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.tvbox.app.domain.PlaybackFailureKind
import com.tvbox.app.domain.VideoScaleMode
import kotlin.math.roundToInt

/**
 * 共享播放画面：四个播放页只传播放器与画面比例，不再各写一份 PlayerView 配置。
 *
 * resize 只改 `PlayerView.resizeMode`，不重建播放器；SurfaceView 由 Media3 内部管理，
 * 切换 Fit/Zoom/Fill 不会触发重新建源。
 */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayerSurface(
    player: ExoPlayer?,
    resizeMode: VideoScaleMode,
    showBuffering: Boolean = true,
    posterUrl: String? = null,
    /** 竖屏全屏时字幕距底部的额外留白（dp），避免被底部控制栏遮挡；控件收起时由页面调小。 */
    subtitleBottomPaddingDp: Int = 0,
    configure: (PlayerView) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var firstFrameRendered by remember(player) { mutableStateOf(false) }
    // 是否为纯音频流（音乐类）：视频尺寸 0x0 即无画面。为 true 时背景持续显示封面。
    var isAudioOnly by remember(player) { mutableStateOf(false) }
    // #149/#364：读取字幕样式状态；变更时 AndroidView 的 update 会重新应用到 SubtitleView。
    val subtitleStyle = SubtitleStyleController.style
    var appliedResizeMode by remember { mutableStateOf(resizeMode) }
    var appliedSubtitleStyle by remember { mutableStateOf(subtitleStyle) }
    var appliedSubtitleBottomPadding by remember { mutableStateOf(subtitleBottomPaddingDp) }
    var appliedShowBuffering by remember { mutableStateOf(showBuffering) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                // 切集/换源后重新显示封面与加载态，避免沿用上一集的首帧标记。
                firstFrameRendered = false
                isAudioOnly = false
            }

            // READY 兜底：纯音频流（音乐类）可能既不回调 onRenderedFirstFrame 也不回调
            // onVideoSizeChanged，仅靠视频尺寸 0x0 无法可靠判定。这里用轨道表判断——
            // 无视频轨即纯音频，视为"首帧已出"停转圈，并让背景持续显示封面。
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_READY) return
                if (!firstFrameRendered && !isAudioOnly) {
                    val hasVideoGroup = player?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_VIDEO } == true
                    if (!hasVideoGroup) {
                        isAudioOnly = true
                        firstFrameRendered = true
                    }
                }
            }

            // 纯音频流（音乐类）：没有视频轨，onRenderedFirstFrame 永远不会触发，首帧标记
            // 恒为 false，会让上方加载态一直盖住封面。视频尺寸为 0x0 即代表无画面，此时
            // 直接视为"首帧已出"——停掉转圈；同时标记 isAudioOnly，让背景持续显示封面。
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width == 0 && videoSize.height == 0) {
                    isAudioOnly = true
                    firstFrameRendered = true
                } else {
                    isAudioOnly = false
                }
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                this.player = player
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                isFocusable = false
                isFocusableInTouchMode = false
                useController = false
                setShowBuffering(
                    if (showBuffering) PlayerView.SHOW_BUFFERING_ALWAYS
                    else PlayerView.SHOW_BUFFERING_NEVER,
                )
                applyVideoScaleMode(resizeMode)
                // #149/#364：字幕样式只作用于 SubtitleView，不重建 ExoPlayer、不打断播放。
                applySubtitleStyle(subtitleStyle)
                applySubtitleBottomPadding(subtitleBottomPaddingDp)
                configure(this)
            }
        },
        update = { view ->
            view.player = player
            if (appliedResizeMode != resizeMode) {
                view.applyVideoScaleMode(resizeMode)
                appliedResizeMode = resizeMode
            }
            if (appliedSubtitleStyle != subtitleStyle) {
                view.applySubtitleStyle(subtitleStyle)
                appliedSubtitleStyle = subtitleStyle
            }
            if (appliedSubtitleBottomPadding != subtitleBottomPaddingDp) {
                view.applySubtitleBottomPadding(subtitleBottomPaddingDp)
                appliedSubtitleBottomPadding = subtitleBottomPaddingDp
            }
            if (appliedShowBuffering != showBuffering) {
                view.setShowBuffering(
                    if (showBuffering) PlayerView.SHOW_BUFFERING_ALWAYS
                    else PlayerView.SHOW_BUFFERING_NEVER,
                )
                appliedShowBuffering = showBuffering
            }
        },
            modifier = Modifier.fillMaxSize(),
        )
        // 纯音频（音乐）或画面未渲染时，把封面作为背景展示；音乐类无视频轨时永久显示。
        if (posterUrl != null && (isAudioOnly || !firstFrameRendered)) {
            AsyncImage(
                model = posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/**
 * 画面比例即时生效：只改媒体视图的缩放模式与比例框，不重建播放器、不打断播放。
 * 固定比例档位由 [VideoScaleMode.aspectRatio] 把画面框约束到目标比例（居中留黑边），
 * 配合 FIT 在框内保持视频原始比例；其余档位清空比例（跟随容器与 resizeMode）。
 * 每次应用都打印生效的模式与比例框，便于确认“画面比例设置”确实生效。
 */
@OptIn(UnstableApi::class)
private fun PlayerView.applyVideoScaleMode(mode: VideoScaleMode) {
    resizeMode = mode.toPlayerResizeMode()
    val ratio = mode.aspectRatio ?: 0f
    findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
        ?.setAspectRatio(ratio)
    PlayerLog.i(
        "TVBoxVideoScale",
        "applyVideoScaleMode mode=${mode.storageKey}, resizeMode=$resizeMode, frameAspectRatio=$ratio",
    )
}

/**
 * #149/#364：把字号/背景档位应用到 Media3 字幕视图。
 * 内嵌字幕与外挂文本轨都由 SubtitleView 绘制，因此这一处设置对两条路径都生效；
 * 用固定 sp 字号乘以倍率，避免依赖 Media3 内部默认 fraction 常量导致版本兼容问题。
 */
@OptIn(UnstableApi::class)
private fun PlayerView.applySubtitleStyle(style: SubtitleViewStyle) {
    val subtitleView = subtitleView ?: return
    val default = CaptionStyleCompat.DEFAULT
    val backgroundColor = when (style.background) {
        SubtitleBackground.Black -> android.graphics.Color.BLACK
        SubtitleBackground.None -> android.graphics.Color.TRANSPARENT
        SubtitleBackground.Default -> default.backgroundColor
    }
    subtitleView.setStyle(
        CaptionStyleCompat(
            default.foregroundColor,
            backgroundColor,
            default.windowColor,
            default.edgeType,
            default.edgeColor,
            default.typeface,
        ),
    )
    subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * style.fontSizeScale)
}

/** 只调整字幕视图底部内边距，让竖屏全屏字幕浮在底栏上方；控件隐藏时页面会传入更小值。 */
@OptIn(UnstableApi::class)
private fun PlayerView.applySubtitleBottomPadding(paddingDp: Int) {
    val subtitleView = subtitleView ?: return
    val density = subtitleView.resources.displayMetrics.density
    val bottomPx = (paddingDp.coerceAtLeast(0) * density).roundToInt()
    if (subtitleView.paddingBottom != bottomPx) {
        subtitleView.setPadding(
            subtitleView.paddingLeft,
            subtitleView.paddingTop,
            subtitleView.paddingRight,
            bottomPx,
        )
    }
}

/** 播放状态表达：加载中 / 三类失败（取流失败、建源后未出帧、出帧后卡死）。 */
internal sealed interface PlaybackStatus {
    data object Hidden : PlaybackStatus

    data class Loading(val text: String) : PlaybackStatus

    data class Failed(
        val kind: PlaybackFailureKind,
        val title: String,
        val message: String,
        val retryEnabled: Boolean = true,
        val nextLabel: String? = null,
    ) : PlaybackStatus

    /** 点播无下一集且播放自然结束：提示"已播完"，可返回详情。 */
    data class Finished(
        val title: String,
        val message: String,
    ) : PlaybackStatus
}

internal fun playbackFailureTitle(kind: PlaybackFailureKind): String = when (kind) {
    PlaybackFailureKind.SourceFailed -> "取流失败"
    PlaybackFailureKind.FirstFrameTimeout -> "已连接但迟迟没有画面"
    // 软卡顿只用于页内轻提示，不会进入失败浮层；给兜底文案即可。
    PlaybackFailureKind.StallSoft -> "正在重连"
    PlaybackFailureKind.Stalled -> "播放已中断"
    PlaybackFailureKind.ParseFailed -> "视频地址解析失败"
    PlaybackFailureKind.SourceInvalid -> "线路返回失效页面"
}

internal fun playbackFailureMessage(kind: PlaybackFailureKind): String = when (kind) {
    PlaybackFailureKind.SourceFailed -> "当前线路取流失败，可重试当前线路或切换到下一台。"
    PlaybackFailureKind.FirstFrameTimeout -> "已建立连接但始终未出画面，可重试当前线路或切换到下一台。"
    PlaybackFailureKind.StallSoft -> "连接短暂中断，正在自动恢复，请稍候。"
    PlaybackFailureKind.Stalled -> "画面已中断，可重试当前线路或切换到下一台。"
    PlaybackFailureKind.ParseFailed -> "当前线路返回的是播放网页，未能解析出视频直链，可重试或切换到下一线路。"
    PlaybackFailureKind.SourceInvalid -> "源返回的是失效/错误页面（链接已过期或站点侧拒绝），可换线路或换源再试。"
}

/**
 * 共享状态浮层：加载环与失败卡片走同一套语义；
 * [onNext] 为空时只显示重试（点播没有"下一台"，由页面传 null）。
 */
@Composable
internal fun PlaybackStatusOverlay(
    status: PlaybackStatus,
    onRetry: () -> Unit = {},
    onNext: (() -> Unit)? = null,
    /** 点播线路耗尽时的手动跨源救援入口；为空时不显示该按钮。 */
    onRescue: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    retryFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    finishedBackFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    /** 点播"已播完"时的返回详情出口；为空时按钮只关闭提示。 */
    onFinishedBack: (() -> Unit)? = null,
) {
    when (status) {
        PlaybackStatus.Hidden -> Unit
        is PlaybackStatus.Loading -> {
            Column(
                modifier = modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.64f))
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(4.dp),
                    color = TvColors.Accent,
                )
                Text(
                    text = status.text,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
        is PlaybackStatus.Failed -> {
            Column(
                modifier = modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.76f))
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = status.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = status.message,
                    color = Color.White.copy(alpha = 0.76f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ControlButton(
                        "重试",
                        onRetry,
                        modifier = if (retryFocusRequester != null) {
                            Modifier.focusRequester(retryFocusRequester)
                        } else {
                            Modifier
                        },
                        primary = true,
                        enabled = status.retryEnabled,
                    )
                    val nextLabel = status.nextLabel
                    if (nextLabel != null && onNext != null) {
                        ControlButton(nextLabel, onNext)
                    }
                    if (onRescue != null) {
                        ControlButton("其它源找同名", onRescue)
                    }
                }
            }
        }
        is PlaybackStatus.Finished -> {
            Column(
                modifier = modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.76f))
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = status.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = status.message,
                    color = Color.White.copy(alpha = 0.76f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                ControlButton(
                    "返回详情",
                    onFinishedBack ?: {},
                    modifier = if (finishedBackFocusRequester != null) {
                        Modifier.focusRequester(finishedBackFocusRequester)
                    } else {
                        Modifier
                    },
                    primary = true,
                )
            }
        }
    }
}
