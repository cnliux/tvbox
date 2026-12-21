package com.tvbox.app.ui

import com.tvbox.app.domain.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 首页默认「全部」拉不到影片时的自动选类（csp_Bili 这类站点首页只返回分类）。
 */
class AutoCategoryPickTest {

    private fun cat(id: Int, name: String, parentId: Int = 0) = Category(id = id, parentId = parentId, name = name)

    @Test
    fun `跳过推荐与观看历史，落到热门`() {
        val categories = listOf(
            cat(101, "推荐"),
            cat(102, "热门"),
            cat(103, "观看历史"),
            cat(104, "电影"),
        )
        assertEquals(102, pickAutoCategoryId(categories))
    }

    @Test
    fun `只有账号态分类时退回第一个`() {
        val categories = listOf(cat(201, "推荐"), cat(202, "观看历史"))
        assertEquals(201, pickAutoCategoryId(categories))
    }

    @Test
    fun `全部是子分类时仍按非账号态挑选`() {
        val categories = listOf(
            cat(301, "推荐", parentId = 9),
            cat(302, "电视剧", parentId = 9),
        )
        assertEquals(302, pickAutoCategoryId(categories))
    }

    @Test
    fun `没有分类时返回空`() {
        assertNull(pickAutoCategoryId(emptyList()))
    }
}
