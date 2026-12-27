package com.tvbox.app.spider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tvbox-play 播放包装编解码的纯逻辑单测。
 * 线上走 android.util.Base64（JVM stub），测试注入 [JvmBase64]，行为等价。
 */
class PlaybackPlayUrlTest {

    @org.junit.Before
    fun injectJvmBase64() {
        SpiderSourceCodec.base64Encode = JvmBase64::encode
        SpiderSourceCodec.base64Decode = JvmBase64::decode
    }

    @Test
    fun `普通直链不包装`() {
        val url = "https://cdn.example.com/e1.m3u8"
        assertEquals(url, PlaybackPlayUrl.encode(url, emptyMap(), needsSniff = false))
        assertFalse(PlaybackPlayUrl.isWrapped(url))
        assertNull(PlaybackPlayUrl.decode(url))
        assertEquals(url, PlaybackPlayUrl.unwrap(url))
    }

    @Test
    fun `带 header 直链编解码往返`() {
        val url = "https://cdn.example.com/e1.m3u8?sign=abc"
        val headers = mapOf("User-Agent" to "okhttp/4.12", "Referer" to "https://page.example/", "Cookie" to "k=v")
        val wrapped = PlaybackPlayUrl.encode(url, headers, needsSniff = false)
        assertTrue(PlaybackPlayUrl.isWrapped(wrapped))
        val decoded = PlaybackPlayUrl.decode(wrapped)!!
        assertEquals(url, decoded.url)
        assertEquals(headers, decoded.headers)
        assertFalse(decoded.needsSniff)
    }

    @Test
    fun `嗅探目标编解码往返`() {
        val page = "https://jx.example/player/?url=abc"
        val wrapped = PlaybackPlayUrl.encode(page, mapOf("Referer" to "https://page.example/"), needsSniff = true)
        val decoded = PlaybackPlayUrl.decode(wrapped)!!
        assertEquals(page, decoded.url)
        assertTrue(decoded.needsSniff)
        assertEquals("https://page.example/", decoded.headers["Referer"])
    }

    @Test
    fun `jar 占位 id 编解码往返`() {
        val id = "dm9kX2RfaWQ9MTY0MDg2JnZ1cmxfaWQ="
        val wrapped = PlaybackPlayUrl.encode(
            id,
            emptyMap(),
            needsSniff = false,
            flag = "免费分享",
            needsPlayerContent = true,
            lineId = "site-1",
        )
        val decoded = PlaybackPlayUrl.decode(wrapped)!!
        assertEquals(id, decoded.url)
        assertEquals("免费分享", decoded.flag)
        assertEquals("site-1", decoded.lineId)
        assertTrue(decoded.needsPlayerContent)
        assertFalse(decoded.needsSniff)
    }

    @Test
    fun `含井号的地址不包装`() {
        // '#' 是 vod_play_url 的集分隔约定，包装必须避让。
        val url = "https://cdn.example.com/e1.m3u8#tag"
        assertEquals(url, PlaybackPlayUrl.encode(url, mapOf("Referer" to "x"), needsSniff = false))
    }

    @Test
    fun `解码损坏包装返回 null 且 unwrap 回退原值`() {
        val broken = PlaybackPlayUrl.SCHEME + "!!!not-base64!!!/" + "https://cdn.example.com/e1.m3u8"
        assertNull(PlaybackPlayUrl.decode(broken))
        assertEquals(broken, PlaybackPlayUrl.unwrap(broken))
    }

    @Test
    fun `解码非包装地址 unwrap 原样返回`() {
        val url = "https://cdn.example.com/e2.m3u8"
        assertEquals(url, PlaybackPlayUrl.unwrap(url))
    }

    @Test
    fun `多清晰度编解码往返且主地址保持`() {
        val qualities = listOf(
            PlaybackQuality("原画", "https://cdn.example.com/1080.m3u8"),
            PlaybackQuality("高清", "https://cdn.example.com/720.m3u8"),
        )
        val wrapped = PlaybackPlayUrl.encode(
            url = "https://cdn.example.com/720.m3u8",
            headers = emptyMap(),
            needsSniff = false,
            qualities = qualities,
        )
        assertTrue(PlaybackPlayUrl.isWrapped(wrapped))
        val decoded = PlaybackPlayUrl.decode(wrapped)!!
        assertEquals("https://cdn.example.com/720.m3u8", decoded.url)
        assertEquals(qualities, decoded.qualities)
    }

    @Test
    fun `单清晰度不额外包装`() {
        val url = "https://cdn.example.com/720.m3u8"
        val wrapped = PlaybackPlayUrl.encode(
            url = url,
            headers = emptyMap(),
            needsSniff = false,
            qualities = listOf(PlaybackQuality("高清", url)),
        )
        assertEquals(url, wrapped)
    }

    @Test
    fun `旧包装解码后清晰度为空`() {
        val url = "https://cdn.example.com/e1.m3u8"
        val wrapped = PlaybackPlayUrl.encode(url, mapOf("Referer" to "x"), needsSniff = false)
        val decoded = PlaybackPlayUrl.decode(wrapped)!!
        assertEquals(url, decoded.url)
        assertTrue(decoded.qualities.isEmpty())
    }
}
