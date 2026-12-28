package com.tvbox.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 起播/重缓冲阈值回归锁定：默认 15s 档起播 1s，且始终满足 Media3 的时长约束。 */
class BufferLoadControlParamsTest {

    @Test
    fun `默认 15 秒档起播阈值降到 1 秒`() {
        val params = bufferLoadControlParams(15_000L)
        assertEquals(7_500, params.minBufferMs)
        assertEquals(15_000, params.maxBufferMs)
        assertEquals(1_000, params.playbackStartMs)
        assertEquals(3_000, params.rebufferMs)
    }

    @Test
    fun `省流与流畅档同样保持 1 秒起播`() {
        val saving = bufferLoadControlParams(8_000L)
        assertEquals(4_000, saving.minBufferMs)
        assertEquals(1_000, saving.playbackStartMs)
        assertEquals(2_400, saving.rebufferMs)

        val smooth = bufferLoadControlParams(25_000L)
        assertEquals(12_500, smooth.minBufferMs)
        assertEquals(1_000, smooth.playbackStartMs)
        assertEquals(3_000, smooth.rebufferMs)
    }

    @Test
    fun `所有档位满足最小缓冲与上限约束`() {
        for (target in listOf(0L, 1_000L, 3_000L, 8_000L, 15_000L, 25_000L, 60_000L, 120_000L)) {
            val params = bufferLoadControlParams(target)
            assertTrue("minBuffer 应 >= 1000: $params", params.minBufferMs >= 1_000)
            assertTrue("maxBuffer 应 >= minBuffer: $params", params.maxBufferMs >= params.minBufferMs)
            assertTrue("起播阈值应 <= 最小缓冲: $params", params.playbackStartMs <= params.minBufferMs)
            assertTrue("重缓冲阈值应 <= 最小缓冲: $params", params.rebufferMs <= params.minBufferMs)
            assertTrue("起播阈值应 >= 500: $params", params.playbackStartMs >= 500)
            assertTrue("重缓冲阈值应 >= 1000: $params", params.rebufferMs >= 1_000)
        }
    }
}
