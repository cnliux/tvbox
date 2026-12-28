package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveMergeTest {

    private fun line(name: String, url: String) = LiveChannelLine(name = name, url = url)

    private fun channel(
        number: Int,
        group: String,
        name: String,
        lines: List<LiveChannelLine>,
        tvgId: String = "",
        logo: String = "",
    ) = LiveChannel(
        number = number,
        groupName = group,
        name = name,
        lines = lines,
        logo = logo,
        tvgId = tvgId,
    )

    @Test
    fun sameChannelMergesLinesAndDeduplicatesUrls() {
        val sourceA = listOf(
            channel(1, "央视", "CCTV-1", listOf(line("线路1", "https://a.test/1.m3u8"), line("线路2", "https://a.test/2.m3u8"))),
        )
        val sourceB = listOf(
            channel(1, "央视", "CCTV-1", listOf(line("线路1", "https://a.test/2.m3u8"), line("线路3", "https://b.test/1.m3u8"))),
        )

        val merged = mergeLiveChannels(listOf(sourceA, sourceB))
        assertEquals(1, merged.size)
        assertEquals("CCTV-1", merged[0].name)
        assertEquals(
            listOf("https://a.test/1.m3u8", "https://a.test/2.m3u8", "https://b.test/1.m3u8"),
            merged[0].lines.map { it.url },
        )
        assertEquals(1, merged[0].number)
    }

    @Test
    fun tvgIdTakesPriorityOverNameAndGroup() {
        val sourceA = listOf(
            channel(1, "央视", "CCTV-1", listOf(line("线路1", "https://a.test/1.m3u8")), tvgId = "cctv1"),
        )
        val sourceB = listOf(
            channel(1, "其他分组", "CCTV1 综合", listOf(line("线路1", "https://b.test/1.m3u8")), tvgId = "CCTV1"),
            channel(2, "央视", "CCTV-1", listOf(line("线路1", "https://c.test/1.m3u8")), tvgId = "cctv1-hd"),
        )

        val merged = mergeLiveChannels(listOf(sourceA, sourceB))
        assertEquals(2, merged.size)
        assertEquals("CCTV-1", merged[0].name)
        assertEquals(listOf("https://a.test/1.m3u8", "https://b.test/1.m3u8"), merged[0].lines.map { it.url })
        assertEquals("cctv1-hd", merged[1].tvgId)
        assertEquals(listOf(1, 2), merged.map { it.number })
    }

    @Test
    fun invalidChannelsAndLinesAreFiltered() {
        val source = listOf(
            channel(1, "分组", "  ", listOf(line("线路1", "https://a.test/1.m3u8"))),
            channel(2, "分组", "无有效线路", listOf(line("线路1", "ftp://bad/x"), line("线路2", " "))),
            channel(3, "分组", "有效", listOf(line("线路1", "https://a.test/3.m3u8"), line("线路2", "javascript:alert(1)"))),
        )

        val merged = mergeLiveChannels(listOf(source))
        assertEquals(1, merged.size)
        assertEquals("有效", merged[0].name)
        assertEquals(listOf("https://a.test/3.m3u8"), merged[0].lines.map { it.url })
        assertEquals(1, merged[0].number)
    }

    @Test
    fun emptySourcesProduceEmptyList() {
        assertEquals(emptyList<LiveChannel>(), mergeLiveChannels(emptyList()))
        assertEquals(emptyList<LiveChannel>(), mergeLiveChannels(listOf(emptyList(), emptyList())))
    }

    @Test
    fun logoAndTvgIdUseFirstNonBlank() {
        val sourceA = listOf(channel(1, "分组", "频道", listOf(line("线路1", "https://a.test/1.m3u8")), tvgId = "", logo = ""))
        val sourceB = listOf(channel(1, "分组", "频道", listOf(line("线路1", "https://b.test/1.m3u8")), tvgId = "", logo = "https://logo.test/1.png"))

        val merged = mergeLiveChannels(listOf(sourceA, sourceB)).single()
        assertEquals("", merged.tvgId)
        assertEquals("https://logo.test/1.png", merged.logo)
    }

    @Test
    fun tvgIdIsPreservedFromFirstOccurrence() {
        val sourceA = listOf(channel(1, "分组", "频道A", listOf(line("线路1", "https://a.test/1.m3u8")), tvgId = "id1"))
        val sourceB = listOf(channel(1, "分组", "频道B", listOf(line("线路1", "https://b.test/1.m3u8")), tvgId = "ID1"))

        val merged = mergeLiveChannels(listOf(sourceA, sourceB)).single()
        assertEquals("id1", merged.tvgId)
        assertEquals("频道A", merged.name)
    }
}
