package com.tvbox.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvbox.app.domain.LiveChannel
import kotlin.math.abs

/**
 * 电视直播「纯净播放模式」的界面层（参考 my-tv 默认观看态）。
 *
 * 设计约束：
 * - 播放器画面上只有左上角极淡的台标 + 频道名；没有顶栏、底栏、进度条和常驻按钮。
 * - 换台反馈（频道号 + 台标 + 频道名）短暂浮现后自动淡出。
 * - 频道列表 / 节目单 / 线路设置只在按键或触摸时以临时浮层出现，关闭后零残留。
 * - 动画只做一次 160ms 的淡入 + 轻微位移，不做复杂效果。
 *
 * 本文件只负责「画」和「手势识别」，不持有播放器、频道数据或 ViewModel 状态；
 * 全部动作由 [LiveScreen] 把副作用接回既有 ViewModel。
 */

/** 换台反馈停留时长：2.6 秒，符合 my-tv 的 3 秒量级但更克制。 */
internal const val PURE_SWITCH_FEEDBACK_MS = 2_600L

/** 底部提示语在进入直播后自动淡出的时长。 */
internal const val PURE_HINT_HIDE_MS = 6_000L

/** 触屏上下滑动换台触发阈值（像素）。 */
private const val PURE_CHANNEL_SWIPE_THRESHOLD_PX = 90f

/** 左上角常驻频道标识：极淡台标 + 频道名，不与直播画面争夺注意力。 */
@Composable
internal fun LivePureChannelTag(
    channel: LiveChannel,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.42f),
                        Color.Black.copy(alpha = 0.12f),
                        Color.Transparent,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(start = 18.dp, top = 12.dp, end = 28.dp, bottom = 20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.graphicsLayer { alpha = 0.78f },
        ) {
            LiveChannelLogo(
                logo = channel.logo,
                name = channel.name,
                width = 46.dp,
                height = 30.dp,
                initialFontSize = 13.sp,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = channel.name,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 换台反馈：右上角大号频道号 + 台标 + 频道名。
 * [visible] 由页面在换台时点亮并在 2.6 秒后清除，淡入淡出避免突兀闪现。
 */
@Composable
internal fun LivePureSwitchFeedback(
    channel: LiveChannel,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(220),
        label = "pure-switch-feedback",
    )
    Column(
        modifier = modifier
            .graphicsLayer { this.alpha = alpha }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(end = 28.dp, top = 44.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = channel.number.toString(),
            color = Color.White,
            style = MaterialTheme.typography.displayLarge,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = channel.name,
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(10.dp))
            LiveChannelLogo(
                logo = channel.logo,
                name = channel.name,
                width = 52.dp,
                height = 34.dp,
                initialFontSize = 14.sp,
            )
        }
    }
}

/** 底部极淡操作提示，6 秒后彻底消失，不常驻。 */
@Composable
internal fun LivePureHint(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(500),
        label = "pure-hint",
    )
    Text(
        text = "按 OK 键呼出菜单",
        color = Color.White.copy(alpha = 0.38f),
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier
            .graphicsLayer { this.alpha = alpha }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(bottom = 14.dp),
    )
}

/**
 * 临时浮层遮罩：轻暗背景 + 点击关闭。
 * PlayerView 是独立 SurfaceView，Compose 无法真模糊；这里用 0.36 黑色遮罩达成同等聚焦效果。
 */
@Composable
internal fun LivePureScrim(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(140)),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.36f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }
}

/** 频道列表从右侧滑入，节目单/线路设置从底部滑入；关闭时反向退出。 */
internal fun pureChannelListEnter() =
    slideInHorizontally(initialOffsetX = { it / 8 }, animationSpec = tween(180)) + fadeIn(tween(160))

internal fun pureChannelListExit() =
    slideOutHorizontally(targetOffsetX = { it / 8 }, animationSpec = tween(140)) + fadeOut(tween(120))

internal fun pureBottomSheetEnter() =
    slideInVertically(initialOffsetY = { it / 8 }, animationSpec = tween(180)) + fadeIn(tween(160))

internal fun pureBottomSheetExit() =
    slideOutVertically(targetOffsetY = { it / 8 }, animationSpec = tween(140)) + fadeOut(tween(120))

/**
 * 纯模式的触摸手势：上下滑动换台、单击呼出/关闭叠加层、双击或长按打开设置。
 *
 * 换台在一次滑动中只触发一次，防止长距离拖动连续跳台。
 */
internal fun Modifier.livePureTouchGestures(
    enabled: Boolean,
    onPreviousChannel: () -> Unit,
    onNextChannel: () -> Unit,
    onToggleOverlay: () -> Unit,
    onOpenSettings: () -> Unit,
): Modifier {
    if (!enabled) return this
    return this
        .pointerInput(Unit) {
            detectTapGestures(
                onTap = { onToggleOverlay() },
                onDoubleTap = { onOpenSettings() },
                onLongPress = { onOpenSettings() },
            )
        }
        .pointerInput(Unit) {
            var totalDrag = 0f
            var stepped = false
            detectVerticalDragGestures(
                onDragStart = {
                    totalDrag = 0f
                    stepped = false
                },
                onVerticalDrag = { _, dragAmount ->
                    totalDrag += dragAmount
                    if (stepped || abs(totalDrag) < PURE_CHANNEL_SWIPE_THRESHOLD_PX) return@detectVerticalDragGestures
                    stepped = true
                    // 上滑（dy < 0）→ 下一台；下滑 → 上一台，与 my-tv 的 fling 语义一致。
                    if (totalDrag > 0f) onPreviousChannel() else onNextChannel()
                },
            )
        }
}
