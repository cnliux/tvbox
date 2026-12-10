package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AB 循环纯逻辑单测：单按钮状态机、最短片段约束与回跳判定。 */
class AbLoopPolicyTest {

    @Test
    fun `状态机 关闭 → 设A → 设B开启 → 关闭`() {
        val s0 = AbLoopState()
        assertEquals("AB 循环", AbLoopPolicy.label(s0))

        val (s1, _) = AbLoopPolicy.advance(s0, 30_000L)
        assertEquals(30_000L, s1.pointA ?: -1L)
        assertNull(s1.pointB)
        assertFalse(s1.isActive)
        assertEquals("AB 设B点", AbLoopPolicy.label(s1))

        val (s2, _) = AbLoopPolicy.advance(s1, 90_000L)
        assertEquals(30_000L, s2.pointA ?: -1L)
        assertEquals(90_000L, s2.pointB ?: -1L)
        assertTrue(s2.isActive)
        assertEquals("AB 循环·开", AbLoopPolicy.label(s2))

        val (s3, _) = AbLoopPolicy.advance(s2, 120_000L)
        assertEquals(AbLoopState(), s3)
        assertFalse(s3.isActive)
    }

    @Test
    fun `B 点与 A 点间隔不足 1 秒时不开启，状态保持不变`() {
        val s1 = AbLoopState(pointA = 30_000L)
        val (s2, message) = AbLoopPolicy.advance(s1, 30_500L)
        assertEquals(s1, s2)
        assertFalse(s2.isActive)
        assertTrue(message.contains("1 秒"))
    }

    @Test
    fun `只有激活状态且越过 B 点才回跳到 A 点`() {
        val active = AbLoopState(pointA = 30_000L, pointB = 90_000L, enabled = true)
        assertNull(AbLoopPolicy.loopBackTo(active, 89_999L))
        assertEquals(30_000L, AbLoopPolicy.loopBackTo(active, 90_000L) ?: -1L)
        assertEquals(30_000L, AbLoopPolicy.loopBackTo(active, 120_000L) ?: -1L)

        val disabled = active.copy(enabled = false)
        assertNull(AbLoopPolicy.loopBackTo(disabled, 120_000L))
        val partial = active.copy(pointB = null)
        assertNull(AbLoopPolicy.loopBackTo(partial, 120_000L))
        val tooShort = active.copy(pointB = 30_500L)
        assertNull(AbLoopPolicy.loopBackTo(tooShort, 60_000L))
    }

    @Test
    fun `时间格式化支持 mmss 与 hmmss`() {
        assertEquals("00:00", formatAbLoopClock(0L))
        assertEquals("01:05", formatAbLoopClock(65_000L))
        assertEquals("1:01:05", formatAbLoopClock(3_665_000L))
        assertEquals("00:00", formatAbLoopClock(-500L))
    }
}
