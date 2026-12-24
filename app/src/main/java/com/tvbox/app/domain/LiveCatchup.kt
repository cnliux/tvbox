package com.tvbox.app.domain

import androidx.compose.runtime.Immutable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 电视直播回看能力（对齐 IPTV 生态的 `catchup` / `catchup-source` 约定）。
 *
 * 大多数运营商源在 M3U 里给出回看地址模板，模板里的占位符替换成节目起止时间即可回看；
 * 少数源只给 `catchup="append"`，需要在直播地址后追加 `playseek` 参数。
 */
@Immutable
data class LiveCatchup(
    /** 回看方式：`append` / `default` / `shift` 等；空表示只靠模板判断。 */
    val mode: String = "",
    /** 回看地址模板；空表示源未提供，无法回看。 */
    val source: String = "",
    /** 可回看天数；0 表示源未声明，UI 只按 EPG 是否已播完判断。 */
    val days: Int = 0,
) {
    val enabled: Boolean get() = source.isNotBlank()

    /** 该节目是否在可回看窗口内（days 为 0 时不做天数限制）。 */
    fun canReplay(startMs: Long, nowMs: Long): Boolean {
        if (!enabled) return false
        if (startMs > nowMs) return false
        if (days <= 0) return true
        return nowMs - startMs <= days * 24L * 60L * 60L * 1000L
    }

    fun url(startMs: Long, endMs: Long, zone: TimeZone = TimeZone.getDefault()): String =
        buildCatchupUrl(source, startMs, endMs, zone)
}

/**
 * 把回看模板里的占位符替换成实际起止时间。
 *
 * 支持的占位符（生态里最常见的几种）：
 * - `{utc}` / `{start}` / `{utcstart}` → 起始秒级时间戳
 * - `{utcend}` / `{end}` → 结束秒级时间戳
 * - `{starttime}` / `{endtime}` → `yyyyMMddHHmmss`
 * - `{date}` / `{dateend}` → `yyyyMMdd`
 *
 * 模板里没有任何占位符时按 `playseek` 追加式处理：在地址后拼
 * `playseek=起始-结束`（`yyyyMMddHHmmss`），这是 `catchup="append"` 的通行写法。
 */
fun buildCatchupUrl(
    template: String,
    startMs: Long,
    endMs: Long,
    zone: TimeZone = TimeZone.getDefault(),
): String {
    val raw = template.trim()
    if (raw.isEmpty()) return ""
    val startSec = startMs / 1000
    val endSec = endMs / 1000
    val startTime = formatCatchupTime(startMs, "yyyyMMddHHmmss", zone)
    val endTime = formatCatchupTime(endMs, "yyyyMMddHHmmss", zone)
    val startDate = formatCatchupTime(startMs, "yyyyMMdd", zone)
    val endDate = formatCatchupTime(endMs, "yyyyMMdd", zone)

    var replaced = raw
        .replace("{utcstart}", startSec.toString())
        .replace("{utcend}", endSec.toString())
        .replace("{utc}", startSec.toString())
        .replace("{start}", startSec.toString())
        .replace("{end}", endSec.toString())
        .replace("{starttime}", startTime)
        .replace("{endtime}", endTime)
        .replace("{dateend}", endDate)
        .replace("{date}", startDate)

    if (replaced == raw) {
        val seek = "$startTime-$endTime"
        replaced = when {
            raw.contains("playseek=", ignoreCase = true) -> raw
            raw.contains('?') -> "$raw&playseek=$seek"
            else -> "$raw?playseek=$seek"
        }
    }
    return replaced
}

private fun formatCatchupTime(ms: Long, pattern: String, zone: TimeZone): String =
    SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }.format(Date(ms))
