package com.tvbox.app.domain

import kotlinx.serialization.Serializable

/** 节目预约默认提前提醒分钟数：开播前 5 分钟提示。 */
const val EPG_REMINDER_DEFAULT_LEAD_MINUTES = 5

/** 预约可选提前量档位，供设置页与导入校验共用。 */
val EPG_REMINDER_LEAD_OPTIONS: List<Int> = listOf(0, 5, 10, 15, 30)

/** 已开播节目仍允许触发提醒的宽限 window（避免进程短暂挂起后彻底漏提醒）。 */
const val EPG_REMINDER_FIRE_GRACE_MS = 10 * 60_000L

/** 过期预约保留时长：开播结束后 2 天自动清理，避免存储无限增长。 */
const val EPG_REMINDER_KEEP_AFTER_STOP_MS = 2 * 24 * 60 * 60_000L

/**
 * 一条节目预约（EPG 节目单里的「未开播」节目）。
 *
 * [channelKey] 是频道身份快照：优先 tvgId，缺失时回落到「分组|频道名」，
 * 与 EPG 查找键解耦——预约只负责按名字/编号把用户带回该频道，不参与节目单匹配。
 * [fired] 保证同一条预约在跨重启、跨轮询周期下只提醒一次。
 */
@Serializable
data class EpgReminder(
    val id: String,
    val channelKey: String,
    val channelName: String,
    val groupName: String = "",
    val tvgId: String = "",
    val programTitle: String,
    val startMs: Long,
    val stopMs: Long = 0L,
    val leadMinutes: Int = EPG_REMINDER_DEFAULT_LEAD_MINUTES,
    val fired: Boolean = false,
) {
    /** 实际提醒时刻：开播前 [leadMinutes] 分钟。 */
    val triggerAtMs: Long get() = startMs - leadMinutes * 60_000L

    /** 提醒标题：频道 + 节目名。 */
    val label: String get() = "$channelName · $programTitle"
}

/** 预约纯逻辑：不依赖 Android，便于 JVM 单测锁定触发/去重/清理语义。 */
object EpgReminderPolicy {

    /** 频道身份键：tvgId 优先，缺失时用「分组|频道名」并折叠空白。 */
    fun channelKeyOf(channel: LiveChannel): String {
        val tvgId = channel.tvgId.trim()
        if (tvgId.isNotEmpty()) return tvgId
        return "${channel.groupName.trim()}|${channel.name.trim()}"
    }

    /** 预约唯一键：同一频道同一时段同一节目只保留一条。 */
    fun idOf(channelKey: String, startMs: Long, programTitle: String): String =
        "$channelKey#$startMs#${programTitle.trim()}"

    /** 归一化提前量：非法值回落默认档。 */
    fun normalizeLead(minutes: Int): Int =
        if (minutes in EPG_REMINDER_LEAD_OPTIONS) minutes else EPG_REMINDER_DEFAULT_LEAD_MINUTES

    /**
     * 是否应在当前时刻触发提醒：未触发过、已到提醒点、且未过宽限窗口。
     * stopMs 为 0（源未提供结束时间）时用 startMs + 宽限兜底。
     */
    fun shouldFire(reminder: EpgReminder, nowMs: Long): Boolean {
        if (reminder.fired) return false
        val end = if (reminder.stopMs > reminder.startMs) {
            reminder.stopMs + EPG_REMINDER_FIRE_GRACE_MS
        } else {
            reminder.startMs + EPG_REMINDER_FIRE_GRACE_MS
        }
        return nowMs >= reminder.triggerAtMs && nowMs < end
    }

    /** 是否已彻底过期（开播结束超过保留时长），用于加载时清理。 */
    fun isExpired(reminder: EpgReminder, nowMs: Long): Boolean {
        val stop = maxOf(reminder.stopMs, reminder.startMs)
        return nowMs > stop + EPG_REMINDER_KEEP_AFTER_STOP_MS
    }

    /**
     * 追加/覆盖一条预约：同 id 覆盖（含已触发态，避免重复提醒），
     * 按开播时间升序、最多保留 [limit] 条，防止恶意/误操作撑爆存储。
     */
    fun upsert(
        current: List<EpgReminder>,
        incoming: EpgReminder,
        limit: Int = 200,
    ): List<EpgReminder> {
        val merged = LinkedHashMap<String, EpgReminder>(current.size + 1)
        current.forEach { merged[it.id] = it }
        merged[incoming.id] = incoming
        return merged.values.sortedBy { it.startMs }.take(limit.coerceAtLeast(1))
    }

    /** 标记已触发（用于持久化写回，避免重启后重复通知）。 */
    fun markFired(current: List<EpgReminder>, id: String): List<EpgReminder> =
        current.map { if (it.id == id) it.copy(fired = true) else it }

    /** 加载时清理：丢弃过期项，其余保持已触发标记。 */
    fun prune(current: List<EpgReminder>, nowMs: Long): List<EpgReminder> =
        current.filterNot { isExpired(it, nowMs) }

    /** 取当前最该提醒的一条（多个同时到期时优先最早开播）。 */
    fun nextDue(current: List<EpgReminder>, nowMs: Long): EpgReminder? =
        current.filter { shouldFire(it, nowMs) }.minByOrNull { it.startMs }

    /** 取当前全部到期项（最早开播优先）：启动补触发一轮处理完，不必按 N×30s 逐条等。 */
    fun dueList(current: List<EpgReminder>, nowMs: Long): List<EpgReminder> =
        current.filter { shouldFire(it, nowMs) }.sortedBy { it.startMs }
}
