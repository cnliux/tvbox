package com.tvbox.app.platformlive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.put

/**
 * 虎牙解析纯函数单测——按 pure_live `huya_site.dart` 的字段与分支构造固定页面片段，
 * 覆盖：直播/回放判定、线路与清晰度收敛、gid 四种历史形态、URL 拼接与参数替换。
 */
class PlHuyaParserTest {

    private fun html(
        state: String = "ON",
        isReplay: Boolean = false,
        streamInfo: String = DEFAULT_STREAM_INFO,
        multiStream: String = DEFAULT_MULTI_STREAM,
    ): String = """
        <html><script>
        var TT_ROOM_DATA = {"state":"$state","isReplay":$isReplay};
        </script><script>
        stream: {"data":[{"gameLiveInfo":{"introduction":"测试标题","nick":"主播A","screenshot":"https://x/cover.jpg","gameFullName":"网游","totalCount":123},"gameStreamInfoList":[$streamInfo]}],"vMultiStreamInfo":[$multiStream]}
        }
        </script></html>
    """.trimIndent()

    @Test
    fun `直播房间解析出线路与清晰度`() {
        val detail = PlHuyaParser.parseDetail(html())
        assertTrue(detail.live)
        assertEquals("测试标题", detail.title)
        assertEquals("主播A", detail.anchor)
        assertEquals(123, detail.online)
        // 一条 flv + 一条 hls（sCdnType 相同）。
        assertEquals(2, detail.lines.size)
        assertEquals("flv", detail.lines[0].protocol)
        assertEquals("hls", detail.lines[1].protocol)
        // HDR 被剔除、同 rate 去重，保留服务端顺序。
        assertEquals(listOf("蓝光4M", "超清"), detail.qualities.map { it.label })
        assertEquals(listOf(4000, 2000), detail.qualities.map { it.rate })
    }

    @Test
    fun `回放房间不算直播且不解析线路`() {
        val detail = PlHuyaParser.parseDetail(html(state = "OFF", isReplay = true))
        assertFalse(detail.live)
        assertTrue(detail.lines.isEmpty())
        assertTrue(detail.qualities.isEmpty())
    }

    @Test
    fun `缺少 TT_ROOM_DATA 抛解析失败`() {
        try {
            PlHuyaParser.parseDetail("<html>nothing</html>")
            assertTrue("应抛异常", false)
        } catch (error: java.io.IOException) {
            assertTrue(error.message!!.contains("解析失败"))
        }
    }

    @Test
    fun `gid 兼容 Map double int String 四种形态`() {
        assertEquals("8", PlHuyaParser.normalizeGid(kotlinx.serialization.json.JsonPrimitive(8)))
        assertEquals("8", PlHuyaParser.normalizeGid(kotlinx.serialization.json.JsonPrimitive(8.0)))
        assertEquals("8", PlHuyaParser.normalizeGid(kotlinx.serialization.json.JsonPrimitive("8")))
        val mapForm = kotlinx.serialization.json.buildJsonObject {
            put("value", kotlinx.serialization.json.JsonPrimitive("8,9"))
        }
        assertEquals("8", PlHuyaParser.normalizeGid(mapForm))
        assertEquals("", PlHuyaParser.normalizeGid(null))
    }

    @Test
    fun `静态 antiCode 补 codec 并按清晰度替换 ratio`() {
        val line = PlLine(
            cdn = "AL",
            protocol = "flv",
            base = "http://al.flv.huya.com/src",
            streamName = "room-1",
            antiCode = "wsSecret=abc&ratio=old&wsTime=65a00000",
        )
        val url = PlHuyaParser.buildPlayUrl(line, rate = 4000, nowMillis = 1_000L)!!
        assertTrue(url.startsWith("https://al.flv.huya.com/src/room-1.flv?"))
        assertTrue(url.contains("codec=264"))
        assertTrue(url.contains("ratio=4000"))
        assertFalse(url.contains("ratio=old"))
        // 原画（rate=0）删除 ratio，而不是留 0。
        val sourceUrl = PlHuyaParser.buildPlayUrl(line, rate = 0, nowMillis = 1_000L)!!
        assertFalse(sourceUrl.contains("ratio="))
    }

    @Test
    fun `HLS 线路用 m3u8 后缀且非虎牙域名不改协议`() {
        val line = PlLine(
            cdn = "TX",
            protocol = "hls",
            base = "http://cdn.example.com/live",
            streamName = "room-2",
            antiCode = "wsSecret=abc",
        )
        val url = PlHuyaParser.buildPlayUrl(line, rate = 0, nowMillis = 1_000L)!!
        assertEquals("http://cdn.example.com/live/room-2.m3u8?wsSecret=abc&codec=264", url)
    }

    @Test
    fun `缺 antiCode 返回 null`() {
        val line = PlLine(cdn = "AL", protocol = "flv", base = "https://a", streamName = "r", antiCode = "  ")
        assertNull(PlHuyaParser.buildPlayUrl(line, rate = 0, nowMillis = 1_000L))
    }

    @Test
    fun `replaceQueryParameter 替换去重且支持删除`() {
        assertEquals("a=1&ratio=4000&b=2", PlHuyaParser.replaceQueryParameter("a=1&ratio=1&ratio=2&b=2", "ratio", "4000"))
        assertEquals("a=1&b=2", PlHuyaParser.replaceQueryParameter("a=1&ratio=1&b=2", "ratio", null))
        assertEquals("a=1&ratio=4000", PlHuyaParser.replaceQueryParameter("a=1", "ratio", "4000"))
    }

    private companion object {
        const val DEFAULT_STREAM_INFO =
            """{"sCdnType":"AL","sStreamName":"room-1","sFlvUrl":"http://al.flv.huya.com/src","sFlvAntiCode":"wsSecret=abc&wsTime=65a00000","sHlsUrl":"https://al.hls.huya.com/src","sHlsAntiCode":"wsSecret=def&wsTime=65a00000"}"""
        const val DEFAULT_MULTI_STREAM =
            """{"sDisplayName":"蓝光4M","iBitRate":4000},{"sDisplayName":"HDR","iBitRate":8000},{"sDisplayName":"蓝光4M","iBitRate":4000},{"sDisplayName":"超清","iBitRate":2000}"""
    }
}
