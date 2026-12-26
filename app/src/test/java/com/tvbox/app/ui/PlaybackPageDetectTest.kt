package com.tvbox.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun `磁力与电骡链接被识别为 P2P`() {
        val magnet = "magnet:?xt=urn:btih:ABCDEF0123456789"
        assertEquals(magnet, P2pLink.of(magnet))
        assertEquals("ed2k://|file|a.mp4|123|HASH|/", P2pLink.of("ed2k://|file|a.mp4|123|HASH|/"))
        // 一集多源里混排时，命中的 P2P 链接优先返回。
        assertEquals(magnet, P2pLink.of("https://cdn.example/a.m3u8|$magnet"))
    }

    @Test
    fun `普通直链不被误判为 P2P`() {
        assertNull(P2pLink.of("https://cdn.example/e1.m3u8"))
        assertNull(P2pLink.of(""))
        assertNull(P2pLink.of("thunder://not-base64!!"))
    }

    @Test
    fun `播放页静态提取优先当前集`() {
        // 真实 MacCMS 播放页形态：json-ld 的 contentUrl + player 配置里 JSON 转义的 url/url_next。
        val html = """
            <script type="application/ld+json">{"partOfSeries":[{"url":"https://a.example/vod/play/id/1/sid/4/nid/1.html",
            "contentUrl":"https://cdn.example/play/1aKopNMa/index.m3u8"}]}</script>
            <script>var player_aaaa={"url":"https:\/\/cdn.example\/play\/1aKopNMa\/index.m3u8",
            "url_next":"https:\/\/cdn.example\/play\/QeZKLBwa\/index.m3u8"}</script>
        """.trimIndent()
        assertEquals("https://cdn.example/play/1aKopNMa/index.m3u8", pickPageMediaUrl(html))
    }

    @Test
    fun `播放页静态提取无直链返回 null`() {
        assertNull(pickPageMediaUrl(""))
        assertNull(pickPageMediaUrl("<html><body>需要登录</body></html>"))
    }

    @Test
    fun `播放页请求头缺失时补齐 UA 与 Referer`() {
        val headers = pageRequestHeaders("https://vip.wwgz.cn:5200/vod-play-id-1-src-1-num-1.html", emptyMap())
        assertTrue(headers.keys.any { it.equals("User-Agent", ignoreCase = true) })
        assertTrue(headers.values.any { it.isNotBlank() })
        assertEquals("https://vip.wwgz.cn:5200/", headers["Referer"])
    }

    @Test
    fun `播放页请求头已有 UA 与 Referer 时保持原值`() {
        val headers = pageRequestHeaders(
            "https://a.example/play/1.html",
            mapOf("ua" to "MyUA", "Referer" to "https://ref.example/"),
        )
        assertEquals("MyUA", headers["User-Agent"])
        assertEquals("https://ref.example/", headers["Referer"])
    }

    @Test
    fun `失效页判定 - 200 文本错误页与状态码错误`() {
        assertTrue(isErrorPageResponse(200, "text/plain;charset=UTF-8", "<pre>靓仔链接失效了 请重新获取</pre>"))
        assertTrue(isErrorPageResponse(200, "text/html", "<html><body>404 Not Found</body></html>"))
        assertTrue(isErrorPageResponse(200, "text/plain", "链接已失效，请重新获取"))
        assertFalse(isErrorPageResponse(200, "text/plain", "#EXTM3U\n#EXT-X-VERSION:3"))
        assertFalse(isErrorPageResponse(200, "application/octet-stream", "<html>not text</html>"))
    }

    @Test
    fun `失效页判定 - 无 Content-Type 的 403 404 也识别`() {
        assertTrue(isErrorPageResponse(404, "", "file not found"))
        assertTrue(isErrorPageResponse(403, "application/octet-stream", ""))
        assertTrue(isErrorPageResponse(410, "", ""))
        assertFalse(isErrorPageResponse(200, "", "file not found"))
    }
}
