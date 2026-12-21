package com.tvbox.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 页面型播放地址判定：spider 返回播放页却漏标 `parse=1` 时，走 WebView 嗅探兜底。
 * 判定只认页面后缀或 `/play` 路径段，不能把无扩展名直链/`/player/` 误判成页面。
 */
class PlaybackPageDetectTest {

    @Test
    fun `页面后缀识别为播放页`() {
        assertTrue(looksLikePlayPage("https://a.example/play/123.html"))
        assertTrue(looksLikePlayPage("https://a.example/vod/play.php?id=1"))
        assertTrue(looksLikePlayPage("https://a.example/x.aspx"))
    }

    @Test
    fun `play 路径段识别为播放页`() {
        assertTrue(looksLikePlayPage("https://a.example/play?id=1"))
        assertTrue(looksLikePlayPage("https://a.example/play-133103-1"))
    }

    @Test
    fun `直链不被误判为播放页`() {
        assertFalse(looksLikePlayPage("https://cdn.example/e1.m3u8"))
        assertFalse(looksLikePlayPage("https://cdn.example/e1.mp4"))
        assertFalse(looksLikePlayPage("https://cdn.example/player/e1.mp4"))
        assertFalse(looksLikePlayPage("https://cdn.example/live/index"))
    }
}
