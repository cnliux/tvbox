package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一键屏蔽无效源的纯计划单测：口径与 deleteInvalidSources 一致（已测速且失败/超时），
 * 但保留源本身；重点锁定「未测速不算无效」「已屏蔽不重复」「全无效留一个兜底」。
 */
class BlockInvalidSourcesTest {

    @Test
    fun onlyTestedFailuresAreBlocked() {
        // a 测速成功、b 测速失败、c 未测速（不在 map 里）、d 测速失败。
        val latencies = mapOf("a" to 120L, "b" to null, "d" to null)
        val plan = planBlockInvalidSources(
            availableIds = listOf("a", "b", "c", "d"),
            latencies = latencies,
        )
        assertEquals(setOf("b", "d"), plan.blockedIds)
        assertNull(plan.keptId)
    }

    @Test
    fun untestedSourcesAreNeverBlocked() {
        // 一个都没测速：map 为空 → 不动任何源。
        val plan = planBlockInvalidSources(
            availableIds = listOf("a", "b"),
            latencies = emptyMap(),
        )
        assertTrue(plan.blockedIds.isEmpty())
        assertNull(plan.keptId)
    }

    @Test
    fun alreadyBlockedSourcesAreNotRepeated() {
        val plan = planBlockInvalidSources(
            availableIds = listOf("a", "b", "c"),
            latencies = mapOf("a" to null, "b" to null, "c" to null),
            alreadyBlocked = setOf("a"),
        )
        // a 已经屏蔽过，只新增 b、c；a 仍在 availableIds 里充当「可保留源」，
        // 因此这里按「部分无效」处理，直接屏蔽 b、c 而不触发兜底。
        // 实际调用方传入的 availableIds 已排除屏蔽源，这里覆盖纯函数的边界语义。
        assertEquals(setOf("b", "c"), plan.blockedIds)
        assertNull(plan.keptId)
    }

    @Test
    fun allInvalidKeepsSelectedSource() {
        val plan = planBlockInvalidSources(
            availableIds = listOf("a", "b", "c"),
            latencies = mapOf("a" to null, "b" to null, "c" to null),
            selectedId = "b",
        )
        assertEquals(setOf("a", "c"), plan.blockedIds)
        assertEquals("b", plan.keptId)
    }

    @Test
    fun allInvalidKeepsFirstWhenSelectedNotCandidate() {
        val plan = planBlockInvalidSources(
            availableIds = listOf("a", "b", "c"),
            latencies = mapOf("a" to null, "b" to null, "c" to null),
            selectedId = "not-in-list",
        )
        assertEquals(setOf("b", "c"), plan.blockedIds)
        assertEquals("a", plan.keptId)
    }

    @Test
    fun noInvalidSourcesReturnsEmptyPlan() {
        val plan = planBlockInvalidSources(
            availableIds = listOf("a", "b"),
            latencies = mapOf("a" to 100L, "b" to 300L),
        )
        assertTrue(plan.blockedIds.isEmpty())
        assertNull(plan.keptId)
    }
}
