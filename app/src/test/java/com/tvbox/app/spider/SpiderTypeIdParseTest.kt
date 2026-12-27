package com.tvbox.app.spider

import com.tvbox.app.data.FlexibleTypeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * homeContent 分类映射解析：Blixs.json 等配置在合法 JSON 后多带一个 `}`，
 * 旧实现直接 parseToJsonElement 失败后 rawTypeIds 为空，分类请求会把哈希数字当关键词。
 */
class SpiderTypeIdParseTest {

    @Test
    fun `尾部多余括号仍能解析 type_id 原文`() {
        val raw = """{"class":[{"type_name":"相声小品","type_id":"xsxp"},{"type_name":"电影","type_id":1}]}}"""
        val entries = parseTypeIdEntries(raw)
        assertEquals(
            listOf(FlexibleTypeId.toInt("xsxp") to "xsxp", 1 to "1"),
            entries,
        )
    }

    @Test
    fun `标准 JSON 与空响应`() {
        val raw = """{"class":[{"type_name":"少儿","type_id":"shaoer"}]}"""
        assertEquals(listOf(FlexibleTypeId.toInt("shaoer") to "shaoer"), parseTypeIdEntries(raw))
        assertTrue(parseTypeIdEntries(null).isEmpty())
        assertTrue(parseTypeIdEntries("").isEmpty())
        assertTrue(parseTypeIdEntries("not json").isEmpty())
    }
}
