package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuantitySettingsTest {
    private val settings = listOf(
        QuantitySettings.ContinueWatchingCount,
        QuantitySettings.EpgCardRows,
        QuantitySettings.LiveNumberMatchRows,
        QuantitySettings.LiveNumberSearchLimit,
        QuantitySettings.RelatedChannelCount,
        QuantitySettings.HotWordCount,
        QuantitySettings.SearchSuggestionCount,
        QuantitySettings.DoubanHotPageSize,
        QuantitySettings.DoubanHotFallbackLines,
        QuantitySettings.HistoryMaxItems,
        QuantitySettings.MaxParallelSourceRequests,
    )

    @Test
    fun `默认值按大屏体验调优后的既定档位`() {
        assertEquals(8, QuantitySettings.ContinueWatchingCount.default)
        assertEquals(5, QuantitySettings.EpgCardRows.default)
        assertEquals(8, QuantitySettings.LiveNumberMatchRows.default)
        assertEquals(100, QuantitySettings.LiveNumberSearchLimit.default)
        assertEquals(16, QuantitySettings.RelatedChannelCount.default)
        assertEquals(24, QuantitySettings.HotWordCount.default)
        assertEquals(6, QuantitySettings.SearchSuggestionCount.default)
        assertEquals(30, QuantitySettings.DoubanHotPageSize.default)
        assertEquals(8, QuantitySettings.DoubanHotFallbackLines.default)
        assertEquals(200, QuantitySettings.HistoryMaxItems.default)
        // 多源搜索并发默认 6（可在 1..12 区间按体验调整）。
        assertEquals(6, QuantitySettings.MaxParallelSourceRequests.default)
        assertTrue(QuantitySettings.MaxParallelSourceRequests.default in
            QuantitySettings.MaxParallelSourceRequests.min..QuantitySettings.MaxParallelSourceRequests.max)
    }

    @Test
    fun `AppSettings 默认值与数量设置一致`() {
        val defaults = AppSettings()
        assertEquals(QuantitySettings.ContinueWatchingCount.default, defaults.continueWatchingMaxItems)
        assertEquals(QuantitySettings.EpgCardRows.default, defaults.epgCardRows)
        assertEquals(QuantitySettings.LiveNumberMatchRows.default, defaults.liveNumberMatchRows)
        assertEquals(QuantitySettings.LiveNumberSearchLimit.default, defaults.liveNumberSearchLimit)
        assertEquals(QuantitySettings.RelatedChannelCount.default, defaults.relatedChannelCount)
        assertEquals(QuantitySettings.HotWordCount.default, defaults.hotWordCount)
        assertEquals(QuantitySettings.SearchSuggestionCount.default, defaults.searchSuggestionCount)
        assertEquals(QuantitySettings.DoubanHotPageSize.default, defaults.doubanHotPageSize)
        assertEquals(QuantitySettings.DoubanHotFallbackLines.default, defaults.doubanHotFallbackLines)
        assertEquals(QuantitySettings.HistoryMaxItems.default, defaults.historyMaxItems)
        assertEquals(QuantitySettings.MaxParallelSourceRequests.default, defaults.maxParallelSourceRequests)
    }

    @Test
    fun `网格列数默认自动且可自由调节`() {
        val defaults = AppSettings()
        assertEquals(0, QuantitySettings.VideoGridColumns.default)
        assertEquals(10, QuantitySettings.VideoGridColumns.max)
        assertEquals(0, QuantitySettings.PlatformLiveGridColumns.default)
        assertEquals(10, QuantitySettings.PlatformLiveGridColumns.max)
        assertEquals(QuantitySettings.VideoGridColumns.default, defaults.videoGridColumns)
        assertEquals(QuantitySettings.PlatformLiveGridColumns.default, defaults.platformLiveGridColumns)
        assertEquals(4, QuantitySettings.VideoGridColumns.clamp(4))
        assertEquals(10, QuantitySettings.VideoGridColumns.clamp(99))
        assertEquals(0, QuantitySettings.VideoGridColumns.clamp(-1))
    }

    @Test
    fun `可选档位在合法区间内且包含默认值`() {
        settings.forEach { setting ->
            assertTrue(setting.choices.contains(setting.default))
            assertTrue(setting.choices.all { it in setting.min..setting.max })
        }
    }

    @Test
    fun `越界值收敛到合法区间`() {
        settings.forEach { setting ->
            assertEquals(setting.max, setting.clamp(setting.max + 100))
            assertEquals(setting.min, setting.clamp(setting.min - 100))
            assertEquals(setting.default, setting.clamp(setting.default))
        }
    }
}
