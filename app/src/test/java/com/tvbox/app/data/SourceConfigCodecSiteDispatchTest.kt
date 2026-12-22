package com.tvbox.app.data

import com.tvbox.app.spider.JvmBase64
import com.tvbox.app.spider.SpiderSource
import com.tvbox.app.spider.SpiderSourceCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 订阅站点分发回归：不再按 type 粗暴丢弃，按 api 形态建模
 * （csp_ → jar spider、.js → JS spider、.py → 保留但标记、http+type1 → MacCMS）。
 */
class SourceConfigCodecSiteDispatchTest {

    @Before
    fun injectJvmBase64() {
        // android.util.Base64 在 JVM 是 stub（返回 null），注入纯 Kotlin 实现等价替换。
        SpiderSourceCodec.base64Encode = JvmBase64::encode
        SpiderSourceCodec.base64Decode = JvmBase64::decode
    }

    private fun spiderSources(result: SourceConfigCodec.Result): List<SpiderSource> =
        result.imported!!.lines
            .filter { it.baseUrl.startsWith(SpiderSource.SCHEME) }
            .mapNotNull { SpiderSourceCodec.decodeWith(it.baseUrl, JvmBase64::decode) }

    @Test
    fun `type0 csp_ 站点用全局 spider 建 jar spider`() {
        val raw = """
            {"spider":"https://example.com/spider.jar;md5;abc",
             "sites":[{"key":"a","name":"甲","type":0,"api":"csp_Example","searchable":1}]}
        """.trimIndent()
        val result = SourceConfigCodec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(0, imported.skipped)
        val sources = spiderSources(result)
        assertEquals(1, sources.size)
        assertEquals("csp_Example", sources[0].api)
        assertEquals("a", sources[0].siteKey)
        assertEquals(0, sources[0].type)
        assertTrue(sources[0].jar.contains("spider.jar"))
    }

    @Test
    fun `裸类名 api 有 jar 时补 csp_ 前缀（不写死站点）`() {
        val raw = """
            {"spider":"https://example.com/spider.jar;md5;abc",
             "sites":[{"key":"b","name":"裸类名","type":3,"api":"XYQHiker",
                       "ext":"https://example.com/rule.json"}]}
        """.trimIndent()
        val result = SourceConfigCodec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(0, imported.skipped)
        val sources = spiderSources(result)
        assertEquals(1, sources.size)
        assertEquals("csp_XYQHiker", sources[0].api)
        assertTrue(sources[0].ext.contains("rule.json"))
    }

    @Test
    fun `裸类名 api 无 jar 时不补前缀`() {
        val raw = """
            {"sites":[{"key":"c","name":"无jar","type":3,"api":"XYQHiker"}]}
        """.trimIndent()
        val result = SourceConfigCodec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        // 没有 jar 无法实例化入口类：整站跳过，而不是生成一个必然失败的 csp_ 站点。
        assertEquals(1, imported.skipped)
        assertEquals(0, imported.lines.size)
    }

    @Test
    fun `type4 js 站点按脚本建模`() {
        val raw = """
            {"sites":[{"key":"j","name":"JS站","type":4,"api":"https://example.com/site.js",
                       "quickSearch":1,"filterable":0,"header":{"User-Agent":"UA-1"}}]}
        """.trimIndent()
        val result = SourceConfigCodec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(0, imported.skipped)
        val sources = spiderSources(result)
        assertEquals(1, sources.size)
        assertEquals("https://example.com/site.js", sources[0].api)
        assertEquals(4, sources[0].type)
        assertTrue(sources[0].quickSearch)
        assertFalse(sources[0].filterable)
        assertTrue(sources[0].header.contains("UA-1"))
    }

    @Test
    fun `py 站点保留建模并单独计数`() {
        val raw = """
            {"sites":[{"key":"p","name":"PY站","type":4,"api":"https://example.com/site.py"}]}
        """.trimIndent()
        val result = SourceConfigCodec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(1, imported.pyCount)
        assertEquals(0, imported.skipped)
        assertEquals(1, spiderSources(result).size)
    }

    @Test
    fun `csp_ 无任何 jar 时仍跳过`() {
        val raw = """
            {"sites":[{"key":"b","name":"无jar","type":0,"api":"csp_Xyz"}]}
        """.trimIndent()
        val result = SourceConfigCodec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(1, imported.skipped)
        assertTrue(spiderSources(result).isEmpty())
    }

    @Test
    fun `type1 与无 type 的 http 站点走 MacCMS，其余 type 跳过`() {
        val raw = """
            {"sites":[{"key":"m","name":"直连","type":1,"api":"https://example.com/api.php/provide/vod"},
                      {"key":"n","name":"无type","api":"https://example.com/api2.php/provide/vod"},
                      {"key":"s","name":"壳","type":0,"api":"https://example.com/shell.php/provide/vod"}]}
        """.trimIndent()
        val result = SourceConfigCodec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(2, imported.lines.count { !it.baseUrl.startsWith(SpiderSource.SCHEME) })
        assertEquals(1, imported.skipped)
    }

    private fun assertNotNull(value: SourceConfigCodec.ImportedSources?): SourceConfigCodec.ImportedSources =
        requireNotNull(value)
}
