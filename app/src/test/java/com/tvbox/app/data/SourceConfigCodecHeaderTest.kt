package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 站点级 header 解析：对象与「内嵌 JSON 字符串」两种生态写法都要落到 CustomVideoApiLine。 */
class SourceConfigCodecHeaderTest {

    @Test
    fun parsesHeaderObject() {
        val raw = """
            {
              "sites": [{
                "key": "a",
                "name": "A",
                "type": 1,
                "api": "https://example.com/api.php/provide/vod",
                "header": {"Referer": "https://example.com/", "User-Agent": "TestUA"}
              }]
            }
        """.trimIndent()
        val line = SourceConfigCodec.parseImport(raw).imported!!.lines.single()
        assertEquals(
            mapOf("Referer" to "https://example.com/", "User-Agent" to "TestUA"),
            line.header,
        )
    }

    @Test
    fun parsesHeaderJsonString() {
        val raw = """
            {
              "sites": [{
                "key": "b",
                "name": "B",
                "type": 1,
                "api": "https://example.org/api.php/provide/vod",
                "header": "{\"Referer\":\"https://example.org/\",\"Cookie\":\"a=1\"}"
              }]
            }
        """.trimIndent()
        val line = SourceConfigCodec.parseImport(raw).imported!!.lines.single()
        assertEquals(
            mapOf("Referer" to "https://example.org/", "Cookie" to "a=1"),
            line.header,
        )
    }
}
