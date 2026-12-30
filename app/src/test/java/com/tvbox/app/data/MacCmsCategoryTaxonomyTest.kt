package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.Category
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class MacCmsCategoryTaxonomyTest {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun infersParentsForFlatMacCmsCategories() {
        val categories = listOf(
            Category(id = 1, parentId = 0, name = "电影"),
            Category(id = 2, parentId = 0, name = "电视剧"),
            Category(id = 3, parentId = 0, name = "综艺"),
            Category(id = 4, parentId = 0, name = "动漫"),
            Category(id = 54, parentId = 0, name = "短剧"),
            Category(id = 55, parentId = 0, name = "伦理"),
            Category(id = 6, parentId = 0, name = "动作片"),
            Category(id = 20, parentId = 0, name = "纪录片"),
            Category(id = 13, parentId = 0, name = "国产剧"),
            Category(id = 72, parentId = 0, name = "Netflix自制剧"),
            Category(id = 47, parentId = 0, name = "演唱会"),
            Category(id = 44, parentId = 0, name = "港台动漫"),
            Category(id = 45, parentId = 0, name = "海外动漫"),
            Category(id = 73, parentId = 0, name = "ai短剧"),
            Category(id = 64, parentId = 0, name = "女频恋爱"),
            Category(id = 56, parentId = 0, name = "港台三级"),
            Category(id = 39, parentId = 0, name = "动画片"),
        )

        val inferred = inferMacCmsCategoryParents(categories).associate { it.id to it.parentId }

        assertEquals(0, inferred[1])
        assertEquals(0, inferred[2])
        assertEquals(0, inferred[3])
        assertEquals(0, inferred[4])
        assertEquals(0, inferred[54])
        assertEquals(0, inferred[55])
        assertEquals(1, inferred[6])
        assertEquals(1, inferred[20])
        assertEquals(1, inferred[39])
        assertEquals(2, inferred[13])
        assertEquals(2, inferred[72])
        assertEquals(3, inferred[47])
        assertEquals(4, inferred[44])
        assertEquals(4, inferred[45])
        assertEquals(54, inferred[73])
        assertEquals(54, inferred[64])
        assertEquals(55, inferred[56])
    }

    @Test
    fun supportsAlternativeParentAliasesAndKeepsExistingParents() {
        val aliases = listOf(
            Category(id = 1, parentId = 0, name = "电影片"),
            Category(id = 2, parentId = 0, name = "连续剧"),
            Category(id = 3, parentId = 0, name = "综艺片"),
            Category(id = 4, parentId = 0, name = "动漫片"),
            Category(id = 30, parentId = 0, name = "爽文短剧"),
            Category(id = 20, parentId = 0, name = "伦理片"),
            Category(id = 29, parentId = 0, name = "体育赛事"),
            Category(id = 7, parentId = 0, name = "喜剧片"),
            Category(id = 15, parentId = 0, name = "欧美剧"),
            Category(id = 40, parentId = 0, name = "日韩综艺"),
            Category(id = 36, parentId = 0, name = "中国动漫"),
            Category(id = 64, parentId = 0, name = "现代都市"),
            Category(id = 65, parentId = 0, name = "港台三级"),
            Category(id = 32, parentId = 0, name = "足球"),
            Category(id = 52, parentId = 0, name = "斯诺克"),
        )
        val inferred = inferMacCmsCategoryParents(aliases).associate { it.id to it.parentId }
        assertEquals(1, inferred[7])
        assertEquals(2, inferred[15])
        assertEquals(3, inferred[40])
        assertEquals(4, inferred[36])
        assertEquals(30, inferred[64])
        assertEquals(20, inferred[65])
        assertEquals(29, inferred[32])
        assertEquals(29, inferred[52])

        val alreadyParented = listOf(
            Category(id = 1, parentId = 0, name = "电影"),
            Category(id = 7, parentId = 1, name = "喜剧片"),
            Category(id = 45, parentId = 0, name = "海外动漫"),
        )
        assertEquals(alreadyParented, inferMacCmsCategoryParents(alreadyParented))
    }

    @Test
    fun derivesCategoriesFromListUsingTypeId1() {
        val response = json.decodeFromString<MacCmsResponse>(
            """
            {
              "code": 1,
              "class": [],
              "list": [
                {"vod_id": 1, "type_id": 1, "type_id_1": 0, "type_name": "电影"},
                {"vod_id": 2, "type_id": 7, "type_id_1": 1, "type_name": "喜剧片"},
                {"vod_id": 3, "type_id": 4, "type_id_1": 0, "type_name": "动漫"},
                {"vod_id": 4, "type_id": 44, "type_id_1": 4, "type_name": "港台动漫"}
              ]
            }
            """.trimIndent(),
        )

        val categories = response.categoriesOrDerived()

        assertEquals(listOf(1, 7, 4, 44), categories.map { it.id })
        assertEquals(listOf(0, 1, 0, 4), categories.map { it.parentId })
    }

    @Test
    fun derivesAndInfersWhenTypeId1Missing() {
        val response = json.decodeFromString<MacCmsResponse>(
            """
            {
              "code": 1,
              "class": [],
              "list": [
                {"vod_id": 1, "type_id": 1, "type_name": "电影"},
                {"vod_id": 2, "type_id": 7, "type_name": "喜剧片"},
                {"vod_id": 3, "type_id": 4, "type_name": "动漫"},
                {"vod_id": 4, "type_id": 44, "type_name": "港台动漫"}
              ]
            }
            """.trimIndent(),
        )

        val categories = response.categoriesOrDerived(ApiLine("test", "测试", listOf("https://example.test/api.php/provide/vod/")))

        assertEquals(listOf(0, 1, 0, 4), categories.map { it.parentId })
    }
}
