package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLineQuarantineTest {

    @Test
    fun quarantinesAfterConsecutiveFailuresAndClearsOnSuccess() {
        val q = LiveLineQuarantine()
        repeat(LiveLineQuarantine.QUARANTINE_FAILURE_THRESHOLD - 1) { q.recordFailure("g#c", 1) }
        assertFalse("阈值以下不得隔离", q.isQuarantined("g#c", 1))
        q.recordFailure("g#c", 1)
        assertTrue("达到阈值必须隔离", q.isQuarantined("g#c", 1))
        // 隔离按「频道键 + 线路下标」独立计数，互不传导。
        assertFalse(q.isQuarantined("g#c", 0))
        assertFalse(q.isQuarantined("g#other", 1))
        // 一次起播成功即解除。
        q.recordSuccess("g#c", 1)
        assertFalse(q.isQuarantined("g#c", 1))
    }

    @Test
    fun successResetsConsecutiveStreak() {
        val q = LiveLineQuarantine()
        q.recordFailure("k", 0)
        q.recordFailure("k", 0)
        q.recordSuccess("k", 0)
        q.recordFailure("k", 0)
        assertFalse("成功之后的失败必须从头计", q.isQuarantined("k", 0))
    }

    @Test
    fun nextUsableIndexSkipsQuarantinedLines() {
        val q = LiveLineQuarantine()
        repeat(LiveLineQuarantine.QUARANTINE_FAILURE_THRESHOLD) { q.recordFailure("k", 1) }
        assertEquals(2, q.nextUsableIndex("k", 0, 3))
        // 未隔离的频道不受影响，仍按顺序取下一条。
        assertEquals(1, q.nextUsableIndex("other", 0, 3))
        repeat(LiveLineQuarantine.QUARANTINE_FAILURE_THRESHOLD) { q.recordFailure("k", 2) }
        // 环绕查找：从 0 出发仍可回到未隔离的 0 号线路。
        assertEquals(0, q.nextUsableIndex("k", 0, 3))
        repeat(LiveLineQuarantine.QUARANTINE_FAILURE_THRESHOLD) { q.recordFailure("k", 0) }
        assertEquals("全部隔离返回 -1 走线路用尽分支", -1, q.nextUsableIndex("k", 0, 3))
    }

    @Test
    fun usablePreferredIndexFallsBackButNeverLeavesNoSource() {
        val q = LiveLineQuarantine()
        repeat(LiveLineQuarantine.QUARANTINE_FAILURE_THRESHOLD) { q.recordFailure("k", 2) }
        // 首选被隔离：回退到首个未隔离线路。
        assertEquals(0, q.usablePreferredIndex("k", 2, 3))
        repeat(LiveLineQuarantine.QUARANTINE_FAILURE_THRESHOLD) { q.recordFailure("k", 0) }
        repeat(LiveLineQuarantine.QUARANTINE_FAILURE_THRESHOLD) { q.recordFailure("k", 1) }
        // 全部被隔离：保持原首选下标，保证仍可尝试、不彻底无源。
        assertEquals(2, q.usablePreferredIndex("k", 2, 3))
        // 越界下标钳制而非抛异常。
        assertEquals(2, q.usablePreferredIndex("fresh", 9, 3))
    }
}
