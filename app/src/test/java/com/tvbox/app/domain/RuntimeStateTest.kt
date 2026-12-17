package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设置摘要 / 频道列表运行层纯函数的回归。 */
class RuntimeStateTest {

    // ------------------------------------------------------------ 设置页

    @Test
    fun settingsSummaryCountsEntriesAndEmptyGroups() {
        val entries = listOf(
            SettingEntry("speed", SettingGroup.Playback, "默认倍速", "1.0x"),
            SettingEntry("scale", SettingGroup.Playback, "画面比例"),
            SettingEntry("font_scale", SettingGroup.Appearance, "字号", "正常"),
        )
        val summary = buildSettingsPageSummary(entries)
        assertEquals(3, summary.totalEntries)
        assertEquals(5, summary.groups.size)
        assertEquals(3, summary.emptyGroups.size)
        assertEquals("默认倍速：1.0x", settingRowLabel(entries[0]))
        assertEquals("画面比例：未设置", settingRowLabel(entries[1]))
    }

    @Test
    fun groupSummaryReportsMissingValues() {
        val state = buildSettingGroups(
            listOf(
                SettingEntry("a", SettingGroup.Playback, "A", "1"),
                SettingEntry("b", SettingGroup.Playback, "B"),
            ),
        ).first()
        assertEquals("2 项 · 1 项未设置", settingGroupSummary(state))
    }

    @Test
    fun dangerousActionRequiresConfirmation() {
        assertNotNull(pendingDangerousConfirmation(DangerousAction.ClearSources, false))
        assertNull(pendingDangerousConfirmation(DangerousAction.ClearHistory, true))
        assertTrue(requiresSecondConfirmation(DangerousAction.ClearSources))
        assertTrue(dangerousActionConfirmation(DangerousAction.ClearHistory).contains("无法恢复"))
    }

    // ------------------------------------------------------------ 频道列表

    private fun channels() = listOf(
        LiveChannel(1, "央视", "CCTV-1", listOf(LiveChannelLine("主", "https://a.test/1.m3u8"))),
        LiveChannel(2, "卫视", "湖南卫视", listOf(LiveChannelLine("主", "https://a.test/2.m3u8"))),
    )

    @Test
    fun toggleGroupIsSymmetric() {
        val collapsed = toggleChannelGroup(emptySet(), "央视")
        assertEquals(setOf("央视"), collapsed)
        assertEquals(emptySet<String>(), toggleChannelGroup(collapsed, "央视"))
    }

    @Test
    fun visibleCountExcludesCollapsedSections() {
        val snapshot = buildChannelListSnapshot(channels(), recentKeys = listOf("央视/CCTV-1"))
        assertEquals(3, visibleChannelItemCount(snapshot))
        val collapsed = buildChannelListSnapshot(
            channels(), collapsedGroups = setOf("央视", "卫视"),
        )
        assertEquals(0, visibleChannelItemCount(collapsed))
    }

    @Test
    fun nextGroupSkipsCollapsedSectionsAndReturnsNullWhenAllCollapsed() {
        val snapshot = buildChannelListSnapshot(channels(), collapsedGroups = setOf("央视"))
        assertEquals(1, nextChannelGroupIndex(snapshot, fromIndex = 0, direction = 1))
        val allCollapsed = buildChannelListSnapshot(
            channels(), collapsedGroups = setOf("央视", "卫视"),
        )
        assertNull(nextChannelGroupIndex(allCollapsed, fromIndex = 0, direction = 1))
    }

    @Test
    fun channelListHintCoversQueryAndEmptySource() {
        assertTrue(channelListHint(buildChannelListSnapshot(channels(), query = "不存在的台"), "不存在的台").contains("没有匹配"))
        assertTrue(channelListHint(buildChannelListSnapshot(emptyList()), "").contains("导入直播源"))
        assertTrue(
            channelListHint(
                buildChannelListSnapshot(channels(), collapsedGroups = setOf("央视", "卫视")),
                "",
            ).contains("已折叠"),
        )
    }
}
