package com.tvbox.app.domain

/**
 * 点播封面 / 平台直播房间网格的列数策略。
 *
 * 0 = 自动：沿用按字体档、设备模式和屏宽自适应的默认布局，保证升级后视觉不变；
 * 1..10 = 用户显式指定的每行数量。
 */
object GridColumns {
    const val AUTO = 0
    const val MIN = 1
    const val MAX = 10

    fun clampConfigured(value: Int): Int = value.coerceIn(AUTO, MAX)

    fun resolve(configured: Int, auto: Int): Int =
        if (configured > AUTO) configured.coerceIn(MIN, MAX) else auto.coerceAtLeast(MIN)

    /**
     * 手机端列数：允许比自动更少（如 1 列），但不超过当前屏宽能容纳的自适应列数，
     * 避免共享设置里过高的手动值把卡片挤到最小卡宽以下；电视端仍用 [resolve] 自由覆盖。
     */
    fun resolveTouch(configured: Int, auto: Int): Int {
        val autoColumns = auto.coerceAtLeast(MIN)
        return if (configured > AUTO) {
            configured.coerceIn(MIN, MAX).coerceAtMost(autoColumns)
        } else {
            autoColumns
        }
    }

    /**
     * 点播封面自动列数：TV 与 GridCells.Adaptive(minSize = PosterGridMinWidth) 同公式
     * （首页左右各 28dp、卡间距 16dp），手机沿用 MobileHomeFeed 的 108dp 最小卡宽公式
     * （左右各 8dp、间距 8dp）。
     */
    fun autoVodColumns(touchMode: Boolean, screenWidthDp: Int, tvPosterMinWidthDp: Int): Int =
        if (touchMode) {
            ((screenWidthDp - 8) / 116).coerceAtLeast(1)
        } else {
            ((screenWidthDp - 56 + 16) / (tvPosterMinWidthDp.coerceAtLeast(1) + 16)).coerceAtLeast(1)
        }

    /**
     * 平台直播房间自动列数：TV 跟随字体档 token，手机沿用 176dp 最小卡宽（2~4 列）；
     * 手机端网格可用宽度为屏宽扣除页面与内容左右内边距共 16dp。
     */
    fun autoPlatformLiveColumns(touchMode: Boolean, screenWidthDp: Int, tvColumns: Int): Int =
        if (touchMode) ((screenWidthDp - 16) / 176).coerceIn(2, 4) else tvColumns.coerceAtLeast(1)

    fun summary(configured: Int, auto: Int): String =
        if (configured <= AUTO) {
            "自动（当前 ${auto.coerceAtLeast(1)} 列）"
        } else {
            "${configured.coerceIn(MIN, MAX)} 列（默认自动）"
        }
}
