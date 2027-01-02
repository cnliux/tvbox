package com.tvbox.app.ui.settings

import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.HistoryLayout
import com.tvbox.app.domain.LiveRemoteDirectionMapping
import com.tvbox.app.domain.PlayerEnterOrientation
import com.tvbox.app.domain.VodDanmakuSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {

    @Test
    fun navigableCategoriesExcludeOverviewAndStayOrdered() {
        val navigable = settingsNavigableCategories
        assertEquals(8, navigable.size)
        assertTrue(navigable.none { it == SettingsCategory.Overview })
        assertEquals(SettingsCategory.entries.filter { it != SettingsCategory.Overview }, navigable)
        assertEquals("概览", SettingsCategory.Overview.title)
    }

    @Test
    fun mobileGroupsCoverEveryNavigableCategoryExactlyOnce() {
        val grouped = mobileSettingsGroups.flatMap { it.categories }
        assertEquals(settingsNavigableCategories.toSet(), grouped.toSet())
        assertEquals(grouped.size, grouped.distinct().size)
    }

    @Test
    fun everyCategoryResolvesItsGradientPalette() {
        SettingsCategory.entries.forEach { category ->
            assertEquals(
                SettingCategoryPalette.gradientStart(category.ordinal),
                category.gradientStart,
            )
            assertEquals(
                SettingCategoryPalette.gradientEnd(category.ordinal),
                category.gradientEnd,
            )
        }
    }

    @Test
    fun defaultSettingsHaveZeroDeviation() {
        val defaults = AppSettings()
        assertEquals(0, settingsDeviationCount(defaults))
        SettingsCategory.entries.forEach { category ->
            assertEquals(0, settingsCategoryDeviationCount(category, defaults))
        }
    }

    @Test
    fun deviationCountsCoverNewlyExposedSettings() {
        val playback = AppSettings(introSkipSeconds = 60, outroSkipSeconds = 90)
        assertEquals(2, settingsCategoryDeviationCount(SettingsCategory.Playback, playback))
        assertEquals(2, settingsDeviationCount(playback))

        val data = AppSettings(historyLayout = HistoryLayout.Grid, guestModeActive = true)
        assertEquals(2, settingsCategoryDeviationCount(SettingsCategory.Data, data))

        val search = AppSettings(hotWordCount = 30, searchSuggestionCount = 8)
        assertEquals(2, settingsCategoryDeviationCount(SettingsCategory.Search, search))

        val orientation = AppSettings(playerEnterOrientation = PlayerEnterOrientation.Portrait)
        assertEquals(1, settingsCategoryDeviationCount(SettingsCategory.Playback, orientation))
        assertEquals(1, settingsDeviationCount(orientation))

        val danmaku = AppSettings(vodDanmakuSource = VodDanmakuSource.PublicLibrary)
        assertEquals(1, settingsCategoryDeviationCount(SettingsCategory.Playback, danmaku))
        assertEquals(1, settingsDeviationCount(danmaku))

        val grid = AppSettings(videoGridColumns = 4, platformLiveGridColumns = 6)
        assertEquals(1, settingsCategoryDeviationCount(SettingsCategory.General, grid))
        assertEquals(1, settingsCategoryDeviationCount(SettingsCategory.Live, grid))
        assertEquals(2, settingsDeviationCount(grid))
    }

    @Test
    fun touchModeDeviationIgnoresTvOnlyLiveAndRemoteSettings() {
        val settings = AppSettings(
            liveNumberMatchRows = 9,
            liveNumberSearchLimit = 50,
            liveNumberAutoCommitMs = 3_000L,
            liveRemoteDirectionMapping = LiveRemoteDirectionMapping.LEFT_RIGHT_CHANNEL,
        )
        assertEquals(0, settingsCategoryDeviationCount(SettingsCategory.Live, settings, touchMode = true))
        assertEquals(3, settingsCategoryDeviationCount(SettingsCategory.Live, settings, touchMode = false))
        assertEquals(0, settingsCategoryDeviationCount(SettingsCategory.Controls, settings, touchMode = true))
        assertEquals(1, settingsCategoryDeviationCount(SettingsCategory.Controls, settings, touchMode = false))
        assertEquals(0, settingsDeviationCount(settings, touchMode = true))
        assertEquals(4, settingsDeviationCount(settings, touchMode = false))
    }

    @Test
    fun searchIndexMatchesAliasKeywordsAndMultiToken() {
        assertTrue(searchSettingsIndex("  ").isEmpty())
        val speed = searchSettingsIndex("倍速")
        assertTrue(speed.any { it.category == SettingsCategory.Playback && it.title == "默认倍速" })
        val ua = searchSettingsIndex("UA")
        assertTrue(ua.any { it.category == SettingsCategory.Sources })
        val combined = searchSettingsIndex("跳过 片头")
        assertTrue(combined.any { it.title == "跳过片头" && it.category == SettingsCategory.Playback })
        assertTrue(searchSettingsIndex("封面 列数").any { it.category == SettingsCategory.General })
        assertTrue(searchSettingsIndex("平台直播 房间").any { it.category == SettingsCategory.Live })
        assertTrue(searchSettingsIndex("进入播放器 方向").any { it.category == SettingsCategory.Playback })
        assertTrue(searchSettingsIndex("弹幕库").any { it.title == "点播弹幕源" && it.category == SettingsCategory.Playback })
        assertTrue(searchSettingsIndex("不存在的关键词xyz").isEmpty())
    }

    @Test
    fun searchIndexCoversEveryNavigableCategory() {
        val covered = settingsSearchIndex.map { it.category }.toSet()
        settingsNavigableCategories.forEach { category ->
            assertTrue("搜索索引缺少分类 ${category.name}", category in covered)
        }
    }

    @Test
    fun searchIndexNeverTargetsOverview() {
        // 手机端「概览」没有独立详情正文；搜索命中概览会打开空白页。
        assertTrue(settingsSearchIndex.none { it.category == SettingsCategory.Overview })
        assertEquals(SettingsCategory.Sources, searchSettingsIndex("哔哩哔哩登录").first().category)
        assertEquals(SettingsCategory.Sources, searchSettingsIndex("网盘登录").first().category)
        assertEquals(SettingsCategory.Data, searchSettingsIndex("清理存储").first().category)
        assertEquals(SettingsCategory.About, searchSettingsIndex("检查更新").first().category)
        assertEquals(SettingsCategory.About, searchSettingsIndex("导出崩溃日志").first().category)
    }
}
