package com.tvbox.app.data

import com.tvbox.app.domain.LiveChannelLine
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveLinePreferenceTest {
    private val lines = listOf(
        LiveChannelLine(name = "线路1", url = "https://a.example/live.m3u8"),
        LiveChannelLine(name = "线路2", url = "https://b.example/live.m3u8"),
        LiveChannelLine(name = "线路3", url = "https://c.example/live.m3u8"),
    )

    @Test
    fun `优先按上次播放的线路地址恢复`() {
        assertEquals(2, resolveRememberedLineIndex(lines, "https://c.example/live.m3u8", 0))
    }

    @Test
    fun `地址不存在时回退旧下标`() {
        assertEquals(1, resolveRememberedLineIndex(lines, "https://old.example/live.m3u8", 1))
    }

    @Test
    fun `地址与下标都失效返回负一`() {
        assertEquals(-1, resolveRememberedLineIndex(lines, "https://old.example/live.m3u8", 9))
    }
}
