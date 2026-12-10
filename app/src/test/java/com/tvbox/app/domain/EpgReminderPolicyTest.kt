package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 节目预约纯逻辑单测：身份键、触发边界、去重与过期清理。 */
class EpgReminderPolicyTest {

    private val base = 1_700_000_000_000L
    private val channel = LiveChannel(
        number = 1,
        groupName = "央视",
        name = "CCTV1 综合",
        lines = listOf(LiveChannelLine("默认", "http://example.com/1.m3u8")),
        tvgId = "cctv1.cn",
    )

    private fun reminder(
        startMs: Long = base,
        stopMs: Long = startMs + 60 * 60_000L,
        leadMinutes: Int = 5,
        fired: Boolean = false,
        channelKey: String = "cctv1.cn",
        title: String = "新闻联播",
    ) = EpgReminder(
        id = EpgReminderPolicy.idOf(channelKey, startMs, title),
        channelKey = channelKey,
        channelName = "CCTV1 综合",
        programTitle = title,
        startMs = startMs,
        stopMs = stopMs,
        leadMinutes = leadMinutes,
        fired = fired,
    )

    @Test
    fun `tvgId 优先作为频道身份键，缺失时回落分组加名称`() {
        assertEquals("cctv1.cn", EpgReminderPolicy.channelKeyOf(channel))
        val noId = channel.copy(tvgId = "")
        assertEquals("央视|CCTV1 综合", EpgReminderPolicy.channelKeyOf(noId))
    }

    @Test
    fun `提前量归一化只接收合法档位`() {
        assertEquals(5, EpgReminderPolicy.normalizeLead(-1))
        assertEquals(5, EpgReminderPolicy.normalizeLead(7))
        assertEquals(0, EpgReminderPolicy.normalizeLead(0))
        assertEquals(30, EpgReminderPolicy.normalizeLead(30))
    }

    @Test
    fun `到点前应触发，已触发或超过宽限窗口不触发`() {
        val r = reminder()
        assertTrue(EpgReminderPolicy.shouldFire(r, r.triggerAtMs))
        assertFalse(EpgReminderPolicy.shouldFire(r, r.triggerAtMs - 1))
        assertFalse(EpgReminderPolicy.shouldFire(r, r.triggerAtMs - 2))
        assertFalse(EpgReminderPolicy.shouldFire(r, r.stopMs + EPG_REMINDER_FIRE_GRACE_MS))
        assertFalse(EpgReminderPolicy.shouldFire(r.copy(fired = true), r.triggerAtMs))
    }

    @Test
    fun `stopMs 缺失时用开播时间加宽限兜底`() {
        val r = reminder(stopMs = 0L)
        assertTrue(EpgReminderPolicy.shouldFire(r, r.startMs + 60_000L))
        assertFalse(EpgReminderPolicy.shouldFire(r, r.startMs + EPG_REMINDER_FIRE_GRACE_MS + 1))
    }

    @Test
    fun `同一节目重复预约只覆盖不新增，列表按开播时间升序且有上限`() {
        val first = reminder()
        val newer = first.copy(leadMinutes = 10)
        val merged = EpgReminderPolicy.upsert(listOf(first), newer)
        assertEquals(1, merged.size)
        assertEquals(10, merged.single().leadMinutes)

        val many = (1..250).map { reminder(startMs = base + it * 60_000L, title = "节目$it") }
        val capped = EpgReminderPolicy.upsert(many, reminder(startMs = base - 60_000L))
        assertEquals(200, capped.size)
        assertEquals(base - 60_000L, capped.first().startMs)
        assertTrue(capped.zipWithNext().all { it.first.startMs <= it.second.startMs })
    }

    @Test
    fun `markFired 只标记目标 id`() {
        val a = reminder(title = "A")
        val b = reminder(startMs = base + 60_000L, title = "B")
        val marked = EpgReminderPolicy.markFired(listOf(a, b), a.id)
        assertTrue(marked.first().fired)
        assertFalse(marked.last().fired)
    }

    @Test
    fun `过期项被清理，未过期项保留`() {
        val old = reminder(startMs = base - 10 * 24 * 60 * 60_000L)
        val fresh = reminder(startMs = base)
        val pruned = EpgReminderPolicy.prune(listOf(old, fresh), base)
        assertEquals(listOf(fresh.id), pruned.map { it.id })
    }

    @Test
    fun `nextDue 只取一条未触发且优先最早开播`() {
        val late = reminder(startMs = base + 3_600_000L, title = "晚")
        val early = reminder(startMs = base, title = "早")
        val due = EpgReminderPolicy.nextDue(listOf(late, early), base - 5 * 60_000L)
        assertEquals(early.id, due?.id)
        assertNull(EpgReminderPolicy.nextDue(listOf(early.copy(fired = true)), base))
    }
}
