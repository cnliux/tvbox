package com.tvbox.app.ui

import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.TvFontScale
import com.tvbox.app.ui.components.mobileSortMenuLabel
import com.tvbox.app.ui.components.mobileSortMenuStateDescription
import com.tvbox.app.ui.components.mobileSortOptionStateLabel
import com.tvbox.app.ui.theme.mobileTypographyFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileDesignTokensTest {

    @Test
    fun mobileTypographyScalesWithFontScale() {
        val normal = mobileTypographyFor(TvFontScale.Normal)
        val large = mobileTypographyFor(TvFontScale.Large)
        val extraLarge = mobileTypographyFor(TvFontScale.ExtraLarge)

        assertEquals(24f, normal.pageTitle.fontSize.value, 0.001f)
        assertEquals(15f, normal.body.fontSize.value, 0.001f)
        assertEquals(18f, normal.playerPanelTitle.fontSize.value, 0.001f)
        assertEquals(24f * 1.18f, large.pageTitle.fontSize.value, 0.001f)
        assertEquals(15f * 1.18f, large.body.fontSize.value, 0.001f)
        assertEquals(18f * 1.36f, extraLarge.playerPanelTitle.fontSize.value, 0.001f)
    }

    @Test
    fun mobileSortSegmentedStateLabelsAreExplicit() {
        assertEquals("已选中", mobileSortOptionStateLabel(true))
        assertEquals("未选中", mobileSortOptionStateLabel(false))
    }

    @Test
    fun mobileSortMenuLabelsIncludeCurrentSort() {
        assertEquals("排序：最近观看", mobileSortMenuLabel("最近观看"))
        assertEquals("当前排序 最近观看", mobileSortMenuStateDescription("最近观看"))
    }

    @Test
    fun mobileMovieKeyInfoRowsShowsSixFields() {
        val movie = sampleMovie(director = "导演甲", area = "中国大陆", language = "国语")
        assertEquals(
            listOf(
                "导演" to "导演甲",
                "主演" to "演员乙",
                "地区" to "中国大陆",
                "语言" to "国语",
                "年份" to "2026",
                "类型" to "剧情",
            ),
            mobileMovieKeyInfoRows(movie),
        )
    }

    @Test
    fun mobileMovieKeyInfoRowsFallsBackToDashWhenEmpty() {
        val movie = sampleMovie(
            director = "",
            area = "",
            language = "",
            actor = "",
            year = "",
            typeName = "",
            remarks = "",
        )
        val rows = mobileMovieKeyInfoRows(movie)
        assertEquals(6, rows.size)
        assertTrue(rows.all { it.second == "—" })
    }

    @Test
    fun mobileDescriptionToggleLabelReflectsExpandedState() {
        assertEquals("展开", mobileDescriptionToggleLabel(false))
        assertEquals("收起", mobileDescriptionToggleLabel(true))
    }

    private fun sampleMovie(
        director: String,
        area: String,
        language: String,
        actor: String = "演员乙",
        year: String = "2026",
        typeName: String = "剧情",
        remarks: String = "更新至8集",
    ) = Movie(
        id = 1,
        apiLineId = "line",
        apiLineName = "源",
        name = "测试影片",
        typeId = 1,
        typeName = typeName,
        posterUrl = "",
        remarks = remarks,
        year = year,
        area = area,
        language = language,
        actor = actor,
        director = director,
        duration = "",
        description = "简介",
        playSources = emptyList(),
    )
}
