package com.tvbox.app.domain

import kotlinx.serialization.Serializable

/** AB 循环最短片段：短于此值会在低端盒子上变成高频 seek，反而卡顿。 */
const val AB_LOOP_MIN_SPAN_MS = 1_000L

/**
 * 点播 AB 循环状态（播放会话级，不持久化；切集/换源由 UI 重置）。
 * 只有 [pointA] < [pointB] 且 [enabled] 为真时才真正生效。
 */
@Serializable
data class AbLoopState(
    val pointA: Long? = null,
    val pointB: Long? = null,
    val enabled: Boolean = false,
) {
    val isActive: Boolean
        get() = enabled && pointA != null && pointB != null && pointB - pointA >= AB_LOOP_MIN_SPAN_MS
}

/** AB 循环纯逻辑：状态机推进与回跳判定，均不依赖 Android，便于 JVM 单测。 */
object AbLoopPolicy {

    /**
     * 单按钮状态机：
     * 关闭 → 设 A 点 → 设 B 点并自动开启 → 关闭并清除。
     * 返回新状态与可直接展示的提示文案（含 mm:ss 时间点）。
     */
    fun advance(
        state: AbLoopState,
        positionMs: Long,
        nowLabel: String = formatAbLoopClock(positionMs),
    ): Pair<AbLoopState, String> = when {
        state.isActive -> AbLoopState() to "已关闭 AB 循环"
        state.pointA == null -> AbLoopState(pointA = positionMs.coerceAtLeast(0L)) to
            "A 点 $nowLabel · 再点设 B 点"
        else -> {
            val a = state.pointA
            if (positionMs - a < AB_LOOP_MIN_SPAN_MS) {
                state to "B 点至少要在 A 点之后 1 秒"
            } else {
                AbLoopState(
                    pointA = a,
                    pointB = positionMs,
                    enabled = true,
                ) to "AB 循环已开启 ${formatAbLoopClock(a)} → $nowLabel"
            }
        }
    }

    /**
     * 当前进度是否需要回跳到 A 点。返回 null 表示不动。
     * 只在真正激活时判定，避免 A/B 尚未设全或已关闭时误 seek。
     */
    fun loopBackTo(state: AbLoopState, positionMs: Long): Long? {
        if (!state.isActive) return null
        val a = state.pointA ?: return null
        val b = state.pointB ?: return null
        return if (positionMs >= b) a else null
    }

    /** 状态摘要（按钮文案）：未设 / 已设 A / 循环开启。 */
    fun label(state: AbLoopState): String = when {
        state.isActive -> "AB 循环·开"
        state.pointA != null -> "AB 设B点"
        else -> "AB 循环"
    }
}

/** 纯 Kotlin 时间的 mm:ss（或 h:mm:ss）格式化，避免领域层依赖 Android。 */
fun formatAbLoopClock(positionMs: Long): String {
    val totalSeconds = (positionMs.coerceAtLeast(0L) / 1000L)
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:$ss"
    } else {
        "${minutes.toString().padStart(2, '0')}:$ss"
    }
}
