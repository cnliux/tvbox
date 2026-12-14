package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 仓库源（多线路仓库）导入解析测试：
 * - `storeHouse: [{"sourceName","sourceUrl"}]` 生态格式；
 * - `urls: [{"url","name"}]` 格式（如 cnliux.github.io/tvbox.json）；
 * 仓库条目必须解析成 warehouseEntries（嵌套订阅地址），不能当 MacCMS API 直连。
 */
class SourceConfigCodecWarehouseTest {

    private val codec = SourceConfigCodec

    @Test
    fun `urls 格式解析为仓库条目`() {
        val raw = """
            {"urls":[{"url":"https://a.example/x.json","name":"甲线路"},
                     {"name":"乙线路","url":"https://b.example/y.json"},
                     {"url":"ftp://bad.example/z.json"}]}
        """.trimIndent()
        val result = codec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(2, imported.warehouseEntries.size)
        assertEquals("https://a.example/x.json", imported.warehouseEntries[0].url)
        assertEquals("甲线路", imported.warehouseEntries[0].name)
        assertEquals("乙线路", imported.warehouseEntries[1].name)
        assertEquals(1, imported.skipped)
        // 仓库条目不能生成 API 直连源。
        assertTrue(imported.lines.isEmpty())
    }

    @Test
    fun `storeHouse 格式解析为仓库条目`() {
        val raw = """
            {"storeHouse":[{"sourceName":"仓库A","sourceUrl":"https://a.example/a.json"},
                           {"sourceUrl":"https://b.example/b.json"}]}
        """.trimIndent()
        val result = codec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(2, imported.warehouseEntries.size)
        assertEquals("仓库A", imported.warehouseEntries[0].name)
        assertTrue(imported.lines.isEmpty())
    }

    @Test
    fun `带 sites 的配置走普通导入不产生仓库条目`() {
        val raw = """
            {"sites":[{"key":"k1","name":"站1","type":1,"api":"https://api.example/vod?ac=videolist"}],
             "urls":[{"url":"https://a.example/x.json","name":"甲"}]}
        """.trimIndent()
        val result = codec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(1, imported.lines.size)
        assertTrue(imported.warehouseEntries.isEmpty())
    }

    @Test
    fun `仓库条目去重`() {
        val raw = """
            {"urls":[{"url":"https://a.example/x.json","name":"甲"},
                     {"url":"https://a.example/x.json","name":"甲复制"}]}
        """.trimIndent()
        val result = codec.parseImport(raw)
        val imported = assertNotNull(result.imported)
        assertEquals(1, imported.warehouseEntries.size)
    }

    private fun assertNotNull(value: SourceConfigCodec.ImportedSources?): SourceConfigCodec.ImportedSources =
        requireNotNull(value)
}
