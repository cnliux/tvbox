package com.tvbox.app.data

import java.net.URLEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VodDanmakuParserTest {

    @Test
    fun `解析公共弹幕库 danmuku 数组并保留颜色`() {
        val raw = """
            {
              "code": 200,
              "id": "59056300aa9416f4470038223a374993",
              "count": 4,
              "danmuku": [
                [2.5, 0, "#FF3333", "红色弹幕", "1"],
                [1, 5, "#4994c4", "请遵守弹幕礼仪，祝您观影愉快~", "1"],
                [0, 0, "#ffffff", "白色弹幕", "1"],
                [1.25, 0, "#3399FF", "蓝色弹幕", "1"]
              ]
            }
        """.trimIndent()
        val messages = VodDanmakuParser.parse(raw.toByteArray())
        assertEquals(3, messages.size)
        assertEquals(0L, messages[0].timeMs)
        assertEquals("白色弹幕", messages[0].text)
        assertEquals(0xFFFFFFFF.toInt(), messages[0].color)
        assertEquals(1250L, messages[1].timeMs)
        assertEquals("蓝色弹幕", messages[1].text)
        assertEquals(0xFF3399FF.toInt(), messages[1].color)
        assertEquals(2500L, messages[2].timeMs)
        assertEquals("红色弹幕", messages[2].text)
        assertEquals(0xFFFF3333.toInt(), messages[2].color)
    }

    @Test
    fun `公共弹幕库无有效弹幕或404时返回空`() {
        val greetingOnly = """
            {"code":200,"id":"00000000000000000000000000000000","count":1,
             "danmuku":[[1,5,"#4994c4","请遵守弹幕礼仪，祝您观影愉快~","1"]]}
        """.trimIndent()
        assertTrue(VodDanmakuParser.parse(greetingOnly.toByteArray()).isEmpty())

        val notFound = """{"code":404,"msg":"弹幕获取失败，不是标准的MD5或提交了尚未支持的平台链接"}"""
        assertTrue(VodDanmakuParser.parse(notFound.toByteArray()).isEmpty())
    }

    @Test
    fun `解析 Bilibili XML 颜色并过滤礼仪弹幕`() {
        val xml = """<?xml version="1.0" encoding="utf-8"?><i><code>3</code>""" +
            """<d p="1.5,0,25,16711680,1,,,1">红色XML</d>""" +
            """<d p="1,5,25,16777215,1,,,2">请遵守弹幕礼仪，祝您观影愉快~</d>""" +
            """<d p="2,0,25,255,1,,,3">蓝色XML</d></i>"""
        val messages = VodDanmakuParser.parse(xml.toByteArray())
        assertEquals(2, messages.size)
        assertEquals(1500L, messages[0].timeMs)
        assertEquals("红色XML", messages[0].text)
        assertEquals(0xFFFF0000.toInt(), messages[0].color)
        assertEquals(2000L, messages[1].timeMs)
        assertEquals("蓝色XML", messages[1].text)
        assertEquals(0xFF0000FF.toInt(), messages[1].color)
    }

    @Test
    fun `原有对象 JSON 仍兼容并解析颜色字段`() {
        val raw = """{"data":[{"start":2.0,"content":"旧格式","color":"#112233"},{"start":1.0,"msg":"无颜色"}]}"""
        val messages = VodDanmakuParser.parse(raw.toByteArray())
        assertEquals(2, messages.size)
        assertEquals(1000L, messages[0].timeMs)
        assertEquals("无颜色", messages[0].text)
        assertEquals(0, messages[0].color)
        assertEquals(2000L, messages[1].timeMs)
        assertEquals(0xFF112233.toInt(), messages[1].color)
    }

    @Test
    fun `客户端占位符替换 urlMd5 与 url 并保留 POST 规则`() {
        val url = "https://www.bilibili.com/video/BV1GJ411x7h7"
        val expectedMd5 = "a9acdb9f9150817b733e0c0732ea3994"

        val publicUrl = VodDanmakuClient.buildUrl(
            VodDanmakuClient.PUBLIC_LIBRARY_TEMPLATE,
            "美顺与长生",
            "1",
            url,
        )
        assertEquals("https://danmu.zxz.ee/?type=json&id=$expectedMd5", publicUrl)

        val emptyUrl = VodDanmakuClient.buildUrl(
            VodDanmakuClient.PUBLIC_LIBRARY_TEMPLATE,
            "美顺与长生",
            "1",
            "",
        )
        assertEquals("", emptyUrl)

        val encodedUrl = URLEncoder.encode(url, "UTF-8").replace("+", "%20")
        val custom = VodDanmakuClient.buildUrl(
            "https://example.test/d?u={url}&m={urlMd5}&n={name}&e={episode}",
            "美顺 与长生",
            "1",
            url,
        )
        assertEquals(
            "https://example.test/d?u=$encodedUrl&m=$expectedMd5&n=%E7%BE%8E%E9%A1%BA%20%E4%B8%8E%E9%95%BF%E7%94%9F&e=1",
            custom,
        )

        assertEquals("", VodDanmakuClient.buildUrl("https://example.test/danmu", "n", "1", url))
        assertTrue(VodDanmakuClient.requiresVideoUrl(VodDanmakuClient.PUBLIC_LIBRARY_TEMPLATE))
    }

    @Test
    fun `公共弹幕库链接优先平台页并还原B站占位`() {
        val biliPage = "https://www.bilibili.com/video/BV1GJ411x7h7"
        assertEquals(
            biliPage,
            VodDanmakuClient.publicVideoUrl("80433022+BV1GJ411x7h7", "https://upos.example/dash.mpd"),
        )
        assertEquals(
            biliPage,
            VodDanmakuClient.publicVideoUrl(biliPage, "https://upos.example/dash.mpd"),
        )
        assertEquals(
            "https://cdn.example.com/playlist.m3u8",
            VodDanmakuClient.publicVideoUrl("1341726|149122", "https://cdn.example.com/playlist.m3u8"),
        )
        assertEquals(
            "https://cdn.example.com/sniffed.m3u8",
            VodDanmakuClient.publicVideoUrl("https://page.example/play", "https://cdn.example.com/sniffed.m3u8"),
        )
        assertTrue(VodDanmakuClient.isPlatformVideoUrl("https://v.qq.com/x/cover/abc.html"))
        assertTrue(!VodDanmakuClient.isPlatformVideoUrl("https://cdn.example.com/a.m3u8"))
    }
}
