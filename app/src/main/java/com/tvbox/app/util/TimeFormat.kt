package com.tvbox.app.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 共享时间格式化：SimpleDateFormat 非线程安全，而逐行渲染（EPG 节目单、历史分组等）
 * 高频调用下每次 new 会造成明显分配压力。统一用 ThreadLocal 复用每线程实例。
 */
private fun threadLocalFormat(pattern: String) = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat(pattern, Locale.getDefault())
}

private val clockFormat = threadLocalFormat("HH:mm")
private val monthDayClockFormat = threadLocalFormat("MM-dd HH:mm")
private val monthDayFormat = threadLocalFormat("M月d日")
private val yearMonthDayFormat = threadLocalFormat("yyyy年M月d日")

/** 时刻：HH:mm（如 21:45）。 */
internal fun formatClock(epochMs: Long): String = clockFormat.get()!!.format(Date(epochMs))

/** 月日时刻：MM-dd HH:mm（如 12-14 21:45）。 */
internal fun formatMonthDayClock(epochMs: Long): String = monthDayClockFormat.get()!!.format(Date(epochMs))

/** 当年月日：M月d日（如 12月14日）。 */
internal fun formatMonthDay(epochMs: Long): String = monthDayFormat.get()!!.format(Date(epochMs))

/** 跨年月日：yyyy年M月d日（如 2025年12月14日）。 */
internal fun formatYearMonthDay(epochMs: Long): String = yearMonthDayFormat.get()!!.format(Date(epochMs))
