package com.tvbox.app.ui

import com.tvbox.app.domain.PlatformLiveRoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 平台直播本地搜索过滤：按房间标题/主播名匹配，空查询原样返回。 */
class PlatformLiveSearchTest {

    private fun room(id: String, title: String, anchor: String) = PlatformLiveRoom(
        id = id,
        site = "huya",
        roomId = id,
        title = title,
        anchor = anchor,
        cover = "",
        online = 0,
        categoryId = "1",
        categoryName = "娱乐",
    )

    private val rooms = listOf(
        room("1", "英雄联盟 排位", "小明"),
        room("2", "户外 徒步", "阿强"),
        room("3", "英雄联盟 比赛", "老王"),
    )

    @Test
    fun `空查询返回全部`() {
        assertEquals(3, filterPlatformLiveRooms(rooms, "").size)
        assertEquals(3, filterPlatformLiveRooms(rooms, "   ").size)
    }

    @Test
    fun `按标题过滤`() {
        val hit = filterPlatformLiveRooms(rooms, "英雄联盟")
        assertEquals(listOf("1", "3"), hit.map { it.id })
    }

    @Test
    fun `按主播过滤且大小写不敏感`() {
        val hit = filterPlatformLiveRooms(rooms, "阿强")
        assertEquals(listOf("2"), hit.map { it.id })
        assertTrue(filterPlatformLiveRooms(rooms, "小明").any { it.id == "1" })
    }

    @Test
    fun `无匹配返回空`() {
        assertTrue(filterPlatformLiveRooms(rooms, "不存在").isEmpty())
    }
}
