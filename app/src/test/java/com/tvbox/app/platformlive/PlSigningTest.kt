package com.tvbox.app.platformlive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

/**
 * 平台直播签名纯函数单测——按 pure_live Dart 源码口径。
 * 对应 huya_site.dart buildAntiCode / rotateViewerUid32、douyu_site.dart parsePlayUrl。
 */
class PlSigningTest {

    @Before
    fun injectDeps() {
        PlSigning.base64Decode = { Base64.getDecoder().decode(PlSigning.normalizeBase64(it)) }
        PlSigning.random = { 0.5 }
    }

    private fun b64(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    @Test
    fun `md5Hex 与已知向量一致`() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", PlSigning.md5Hex("abc"))
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", PlSigning.md5Hex(""))
    }

    @Test
    fun `normalizeBase64 补齐 padding`() {
        assertEquals("YWJj", PlSigning.normalizeBase64("YWJj"))
        assertEquals("YWI=", PlSigning.normalizeBase64("YWI"))
        assertEquals("YQ==", PlSigning.normalizeBase64("YQ"))
    }

    @Test
    fun `rotateViewerUid32 只旋转低32位保留高32位`() {
        // pure_live：低 32 位循环左移 8 位，高 32 位不变。
        assertEquals(0x102030406070805L, PlSigning.rotateViewerUid32(0x0102030405060708L))
        // 小 uid：低 32 位循环左移 8 位。
        assertEquals(31488L, PlSigning.rotateViewerUid32(123L))
    }

    @Test
    fun `parseQuery 取首个值并 URL 解码`() {
        val parsed = PlSigning.parseQuery("a=1&b=hello%20world&a=2&empty=")
        assertEquals("1", parsed["a"])
        assertEquals("hello world", parsed["b"])
        assertEquals("", parsed["empty"])
    }

    @Test
    fun `pythonUnquote 只解百分号不把加号转空格`() {
        assertEquals("a b", PlSigning.pythonUnquote("a%20b"))
        assertEquals("a+b", PlSigning.pythonUnquote("a+b"))
        assertEquals("a/b", PlSigning.pythonUnquote("a%2Fb"))
    }

    @Test
    fun `斗鱼流 URL 拼接去尾首斜杠并 unquote`() {
        // %2B 解成 '+'（Python unquote 语义）；字面 '+' 不会被当成空格。
        assertEquals(
            "https://cdn.example.com/live/abc+def.flv",
            PlSigning.buildDouyuStreamUrl("https://cdn.example.com/live/", "%2Fabc%2Bdef.flv"),
        )
        // 完整签名地址直接返回。
        assertEquals(
            "https://other.example.com/live/x.flv?sign=1",
            PlSigning.buildDouyuStreamUrl("https://cdn/", "https%3A%2F%2Fother.example.com%2Flive%2Fx.flv%3Fsign%3D1"),
        )
        assertEquals("", PlSigning.buildDouyuStreamUrl("", "x.flv"))
    }

    @Test
    fun `虎牙签名 - pure_live 模板占位符全替换且 fm 从输出移除`() {
        // fm 模板：解码后含 $0..$3 四个占位符。
        val template = "secret_\$0_\$1_\$2_\$3"
        val antiCode = "fm=${b64(template)}&wsTime=65A00000&fs=testfs&extra=keep"
        val result = PlSigning.buildHuyaAntiCode(
            stream = "stream123",
            viewerUid = 100L,
            antiCode = antiCode,
            nowMillis = 1_700_000_000_000L,
        )
        val parts = result.split('&').associate { pair ->
            val idx = pair.indexOf('=')
            pair.substring(0, idx) to pair.substring(idx + 1)
        }
        // pure_live 默认值：ctype=huya_webh5, t=100, fs 沿用原值。
        assertEquals("huya_webh5", parts["ctype"])
        assertEquals("100", parts["t"])
        assertEquals("testfs", parts["fs"])
        assertEquals("65a00000", parts["wsTime"]) // pure_live 强转小写
        assertEquals("1700000000100", parts["seqid"]) // uid + nowMillis
        assertEquals("25600", parts["u"]) // rotateViewerUid32(100) = 100<<8 = 25600
        // fm 是签名材料，不出现在最终 CDN URL。
        assertTrue("fm" !in parts)
        // 与按 pure_live 算法交叉计算的期望值一致。
        assertEquals("a0c3111ab60aaf0f36fc39167ca7e837", parts["wsSecret"])
        assertEquals(32, parts["wsSecret"]!!.length)
        // 原有无关字段保留。
        assertEquals("keep", parts["extra"])
    }

    @Test
    fun `虎牙签名 - wap 端 t等于103 输出 uid 与 uuid 且无 u`() {
        val template = "s_\$0_\$1_\$2_\$3"
        val antiCode = "fm=${b64(template)}&wsTime=65A00000&t=103"
        val result = PlSigning.buildHuyaAntiCode("s", 7L, antiCode, 1000L)
        val keys = result.split('&').map { it.substringBefore('=') }
        assertTrue("uid" in keys)
        assertTrue("uuid" in keys)
        assertTrue("u" !in keys)
        assertTrue("fm" !in keys)
        assertTrue(result.contains("t=103"))
    }

    @Test
    fun `虎牙签名 - 模板缺占位符或租约过期抛异常`() {
        val badTemplate = "no_placeholders_here"
        try {
            PlSigning.buildHuyaAntiCode("s", 1L, "fm=${b64(badTemplate)}&wsTime=65A00000", 1000L)
            assertTrue("应抛模板不完整异常", false)
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("incomplete"))
        }
        val goodTemplate = "s_\$0_\$1_\$2_\$3"
        try {
            // wsTime=0x1（1 秒），nowMillis=10_000_000（远超 5 分钟）→ 租约过期。
            PlSigning.buildHuyaAntiCode("s", 1L, "fm=${b64(goodTemplate)}&wsTime=1", 10_000_000L)
            assertTrue("应抛租约过期异常", false)
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("expired"))
        }
    }

    @Test
    fun `虎牙签名 - 缺 fm 原样返回`() {
        val raw = "wsTime=65A00000&t=100"
        assertEquals(raw, PlSigning.buildHuyaAntiCode("s", 1L, raw, 1000L))
    }
}
