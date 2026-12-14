package com.tvbox.app.ui

import com.tvbox.app.domain.PlatformLiveCategory
import com.tvbox.app.domain.PlatformLiveCategoryTree
import com.tvbox.app.domain.PlatformLiveParentCategory
import com.tvbox.app.domain.PlatformLiveSite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 斗鱼/虎牙「一起看」直达入口解析回归：空树不得生成直达（防弱网空响应被缓存后永久丢失）。 */
class PlatformLiveQuickCategoryTest {

    private val site = PlatformLiveSite(id = "douyu", name = "斗鱼", description = "")

    private fun tree(vararg names: String): PlatformLiveCategoryTree {
        val categories = names.mapIndexed { index, name ->
            PlatformLiveCategory(
                id = (100 + index).toString(),
                name = name,
                parentId = "2",
                parentName = "娱乐天地",
                cover = "",
            )
        }
        return PlatformLiveCategoryTree(
            parentCategories = listOf(PlatformLiveParentCategory(id = "2", name = "娱乐天地", cover = "")),
            categories = categories,
        )
    }

    @Test
    fun `正常分类树命中一起看`() {
        val quick = resolvePlatformLiveQuickCategory(site, "一起看", tree("唱歌", "一起看", "主机一起看"))
        assertNotNull(quick)
        assertEquals("一起看", quick?.category?.name)
        assertEquals("douyu", quick?.site?.id)
    }

    @Test
    fun `空树返回null不被误判为可用入口`() {
        assertNull(resolvePlatformLiveQuickCategory(site, "一起看", tree()))
    }

    @Test
    fun `null树返回null`() {
        assertNull(resolvePlatformLiveQuickCategory(site, "一起看", null))
    }

    @Test
    fun `主机一起看不会顶替一起看的精确匹配`() {
        val quick = resolvePlatformLiveQuickCategory(site, "一起看", tree("主机一起看"))
        assertNull(quick)
    }

    @Test
    fun `分类树缺少一起看时返回null`() {
        assertNull(resolvePlatformLiveQuickCategory(site, "一起看", tree("唱歌", "跳舞")))
    }
}
