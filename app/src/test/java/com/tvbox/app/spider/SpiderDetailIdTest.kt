package com.tvbox.app.spider

import com.tvbox.app.data.VodDto
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 详情响应缺 `vod_id` 的通用兜底：分类给的 id 可能就是详情页 URL，
 * 详情接口不回 id 时必须用请求 id 回填，否则整条详情被丢弃（表现为「影片详情不存在」）。
 */
class SpiderDetailIdTest {

    @Test
    fun `缺 id 时按请求 id 回填`() {
        val list = listOf(VodDto(vodName = "A"), VodDto(vodName = "B", vodId = "keep"))
        val filled = fillMissingVodIds(list, listOf("https://site/movie/1.html"))
        assertEquals("https://site/movie/1.html", filled[0].vodId)
        assertEquals("keep", filled[1].vodId)
    }

    @Test
    fun `多 id 按下标对应`() {
        val list = listOf(VodDto(vodName = "A"), VodDto(vodName = "B"))
        val filled = fillMissingVodIds(list, listOf("id-1", "id-2"))
        assertEquals("id-1", filled[0].vodId)
        assertEquals("id-2", filled[1].vodId)
    }

    @Test
    fun `已有 id 或请求为空时原样返回`() {
        val list = listOf(VodDto(vodName = "A", vodId = "x"))
        assertEquals(list, fillMissingVodIds(list, listOf("id-1")))
        assertEquals(listOf(VodDto(vodName = "A")), fillMissingVodIds(listOf(VodDto(vodName = "A")), emptyList()))
    }
}
