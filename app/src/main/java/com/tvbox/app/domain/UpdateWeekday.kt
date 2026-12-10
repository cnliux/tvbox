package com.tvbox.app.domain

import java.util.Calendar
import java.util.Locale

/**
 * 更新日推断：在每次「确认集数上涨」的观察时刻按星期几落桶，
 * 累计足够样本后推断出「每周几更新」。全部纯函数（minSdk 24 无 java.time，用 Calendar）。
 *
 * 桶下标约定：0=周一 … 6=周日（与 [weekBucketOf] 一致）。
 */

/** 观察桶数量：周一到周日共 7 个。 */
const val UPDATE_WEEKDAY_BUCKETS = 7

/** epoch ms → 周桶下标（0=周一…6=周日），按设备默认时区。 */
fun weekBucketOf(epochMs: Long): Int {
    val calendar = Calendar.getInstance().apply { timeInMillis = epochMs }
    // Calendar.DAY_OF_WEEK: 周日=1 … 周六=7 → 周一基 0..6
    return (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
}

/** 在既有计数上追加一次「今天更新了」观察；counts 为空时视为全 0 起步。 */
fun recordWeekdayObservation(counts: List<Int>, epochMs: Long): List<Int> {
    val bucket = weekBucketOf(epochMs)
    val result = IntArray(UPDATE_WEEKDAY_BUCKETS)
    counts.take(UPDATE_WEEKDAY_BUCKETS).forEachIndexed { index, value ->
        result[index] = value.coerceAtLeast(0)
    }
    result[bucket] += 1
    return result.toList()
}

/** 合并两份观察计数（多端同步场景）：逐桶取较大值。 */
fun mergeWeekdayCounts(local: List<Int>, remote: List<Int>): List<Int> {
    if (local.isEmpty()) return remote.take(UPDATE_WEEKDAY_BUCKETS)
    if (remote.isEmpty()) return local.take(UPDATE_WEEKDAY_BUCKETS)
    return (0 until UPDATE_WEEKDAY_BUCKETS).map { index ->
        maxOf(local.getOrElse(index) { 0 }, remote.getOrElse(index) { 0 })
    }
}

/**
 * 从观察桶推断更新日：样本总数 ≥ [minObservations] 且众数占比 ≥ [minShare]
 * 才给出结论；不满足返回 null（更新不规律或观察太少，宁缺毋滥）。
 */
fun deriveUpdateWeekday(
    counts: List<Int>,
    minObservations: Int = 2,
    minShare: Float = 0.6f,
): Int? {
    if (counts.isEmpty()) return null
    val total = counts.sum()
    if (total < minObservations) return null
    val best = counts.withIndex().maxByOrNull { it.value } ?: return null
    if (best.value.toFloat() / total.toFloat() < minShare) return null
    return best.index
}

private val WEEKDAY_NAMES = arrayOf("一", "二", "三", "四", "五", "六", "日")

/** 周桶 → 「每周三」文案；下标越界返回空串。 */
fun weekdayLabel(bucket: Int): String =
    WEEKDAY_NAMES.getOrNull(bucket)?.let { "每周$it" }.orEmpty()

/**
 * 更新日展示文案：推断成功时返回「每周三更新」；若推断日恰是今天，
 * 返回「今天更新」提醒用户此刻就该有新集。无结论返回 null。
 */
fun formatUpdateSchedule(counts: List<Int>, nowMs: Long = System.currentTimeMillis()): String? {
    val weekday = deriveUpdateWeekday(counts) ?: return null
    return if (weekday == weekBucketOf(nowMs)) "今天更新" else "${weekdayLabel(weekday)}更新"
}
