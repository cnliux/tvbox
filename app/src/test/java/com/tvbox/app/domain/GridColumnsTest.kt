package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class GridColumnsTest {

    @Test
    fun `auto keeps current adaptive columns and explicit value overrides`() {
        assertEquals(7, GridColumns.resolve(GridColumns.AUTO, 7))
        assertEquals(4, GridColumns.resolve(4, 7))
        assertEquals(1, GridColumns.resolve(1, 7))
        assertEquals(10, GridColumns.resolve(99, 7))
        assertEquals(1, GridColumns.resolve(GridColumns.AUTO, 0))
    }

    @Test
    fun `touch explicit columns never exceed adaptive capacity`() {
        assertEquals(3, GridColumns.resolveTouch(GridColumns.AUTO, 3))
        assertEquals(1, GridColumns.resolveTouch(1, 3))
        assertEquals(3, GridColumns.resolveTouch(4, 3))
        assertEquals(2, GridColumns.resolveTouch(10, 2))
        assertEquals(4, GridColumns.resolveTouch(10, 4))
        assertEquals(1, GridColumns.resolveTouch(GridColumns.AUTO, 0))
    }

    @Test
    fun `tv and mobile auto columns follow current layout formulas`() {
        assertEquals(7, GridColumns.autoVodColumns(touchMode = false, screenWidthDp = 1280, tvPosterMinWidthDp = 148))
        assertEquals(6, GridColumns.autoVodColumns(touchMode = false, screenWidthDp = 1280, tvPosterMinWidthDp = 178))
        assertEquals(5, GridColumns.autoVodColumns(touchMode = false, screenWidthDp = 1280, tvPosterMinWidthDp = 216))
        assertEquals(3, GridColumns.autoVodColumns(touchMode = true, screenWidthDp = 360, tvPosterMinWidthDp = 148))
        assertEquals(4, GridColumns.autoVodColumns(touchMode = true, screenWidthDp = 480, tvPosterMinWidthDp = 148))
        assertEquals(5, GridColumns.autoPlatformLiveColumns(touchMode = false, screenWidthDp = 1280, tvColumns = 5))
        assertEquals(2, GridColumns.autoPlatformLiveColumns(touchMode = true, screenWidthDp = 360, tvColumns = 5))
        assertEquals(2, GridColumns.autoPlatformLiveColumns(touchMode = true, screenWidthDp = 540, tvColumns = 5))
        assertEquals(4, GridColumns.autoPlatformLiveColumns(touchMode = true, screenWidthDp = 720, tvColumns = 5))
    }

    @Test
    fun `summary distinguishes auto and explicit columns`() {
        assertEquals("自动（当前 7 列）", GridColumns.summary(0, 7))
        assertEquals("4 列（默认自动）", GridColumns.summary(4, 7))
        assertEquals("10 列（默认自动）", GridColumns.summary(99, 7))
        assertEquals(10, GridColumns.clampConfigured(99))
        assertEquals(0, GridColumns.clampConfigured(-1))
    }
}
