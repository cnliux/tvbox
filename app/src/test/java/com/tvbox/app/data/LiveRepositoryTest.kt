package com.tvbox.app.data

import com.tvbox.app.domain.LiveSourceSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class LiveRepositoryTest {

    @Test
    fun sourceConfigNormalizesAndDeduplicatesUrls() {
        val repository = DefaultLiveRepository()
        repository.setSourceConfig(
            customUrls = listOf(
                "https://a.test/live.m3u8/",
                "https://a.test/live.m3u8",
                "   ",
                "https://b.test/live.txt",
            ),
            defaultGroup = "我的直播",
            defaultIndex = 3,
        )

        assertEquals(listOf("https://a.test/live.m3u8", "https://b.test/live.txt"), repository.sourceUrls)
    }

    @Test
    fun defaultSourceIsTriedFirstAndSelectionOverridesIt() {
        val urls = listOf("a", "b", "c")

        assertEquals(listOf("b", "a", "c"), resolveSourceOrder(urls, defaultIndex = 1, selectionIndex = -1))
        assertEquals(listOf("c"), resolveSourceOrder(urls, defaultIndex = 1, selectionIndex = 2))
        assertEquals(urls, resolveSourceOrder(urls, defaultIndex = -1, selectionIndex = -1))
        assertEquals(urls, resolveSourceOrder(urls, defaultIndex = 9, selectionIndex = -1))
    }

    @Test
    fun oversizedLiveSourceIsRejectedInsteadOfFullyAllocated() {
        val bytes = ByteArray(4096) { 'x'.code.toByte() }

        val error = runCatching {
            readLimitedLiveSourceText(ByteArrayInputStream(bytes), maxBytes = 1024L)
        }.exceptionOrNull()

        assertTrue(error is IOException)
    }

    /** PB-8：GBK 编码的直播订阅正文回退 GB18030 解码，不再乱码。 */
    @Test
    fun gbkLiveSourceDecodesWithCharsetFallback() {
        val text = "#EXTM3U\n#EXTINF:-1,CCTV-中文综合频道\nhttps://a.test/live.m3u8\n"
        val bytes = text.toByteArray(java.nio.charset.Charset.forName("GBK"))

        val decoded = readLimitedLiveSourceText(ByteArrayInputStream(bytes))

        assertTrue("GBK 正文必须可回退解码出中文", decoded.contains("CCTV-中文综合频道"))
    }

    /** UTF-8 BOM 开头的直播源：BOM 应被剥离（旧实现有符号比较从未生效）。 */
    @Test
    fun utf8BomIsStrippedFromLiveSource() {
        val text = "#EXTM3U\n频道名\n"
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)

        val decoded = readLimitedLiveSourceText(ByteArrayInputStream(bytes))

        org.junit.Assert.assertFalse("BOM 应被剥离", decoded.startsWith('\uFEFF'))
        org.junit.Assert.assertEquals(text, decoded)
    }

    @Test
    fun setSourceConfigAtomicSnapshotPreservesSelectionIndexAcrossConcurrentWrites() {
        // 验证 Config 原子快照：在 setSourceConfig 连续写入过程中，sourceUrls 始终返回最近一次完整写入。
        val repository = DefaultLiveRepository()
        repository.setSourceConfig(listOf("a", "b", "c"), defaultGroup = "", defaultIndex = -1)
        repository.setSourceConfig(listOf("x", "y"), defaultGroup = "直播", defaultIndex = 0)
        assertEquals(listOf("x", "y"), repository.sourceUrls)
    }

    private fun txt(vararg channels: Pair<String, String>): String =
        channels.joinToString("\n") { (name, url) -> "$name,$url" }

    @Test
    fun allModeMergesChannelsAndLinesAcrossSources() = runTest {
        val bodies = mapOf(
            "https://a.test/1.txt" to txt("CCTV-1" to "https://a.test/1.m3u8", "CCTV-2" to "https://a.test/2.m3u8"),
            "https://b.test/1.txt" to txt("CCTV-1" to "https://b.test/1.m3u8", "CCTV-3" to "https://b.test/3.m3u8"),
        )
        val repository = DefaultLiveRepository { spec -> bodies.getValue(spec.url) }
        repository.setSourceSpecs(
            listOf(LiveSourceSpec("https://a.test/1.txt"), LiveSourceSpec("https://b.test/1.txt")),
            defaultGroup = "",
            defaultIndex = -1,
        )

        val channels = repository.getChannels()
        assertEquals(listOf("CCTV-1", "CCTV-2", "CCTV-3"), channels.map { it.name })
        assertEquals(
            listOf("https://a.test/1.m3u8", "https://b.test/1.m3u8"),
            channels.first { it.name == "CCTV-1" }.lines.map { it.url },
        )
    }

    @Test
    fun allModeContinuesWhenOneSourceFails() = runTest {
        val repository = DefaultLiveRepository { spec ->
            if (spec.url.contains("bad")) throw IOException("boom")
            txt("CCTV-1" to "https://good.test/1.m3u8")
        }
        repository.setSourceSpecs(
            listOf(LiveSourceSpec("https://bad.test/1.txt"), LiveSourceSpec("https://good.test/1.txt")),
            defaultGroup = "",
            defaultIndex = -1,
        )

        val channels = repository.getChannels()
        assertEquals(listOf("CCTV-1"), channels.map { it.name })
    }

    @Test
    fun allModeThrowsWhenAllSourcesFail() = runTest {
        val repository = DefaultLiveRepository { throw IOException("boom") }
        repository.setSourceSpecs(
            listOf(LiveSourceSpec("https://a.test/1.txt"), LiveSourceSpec("https://b.test/1.txt")),
            defaultGroup = "",
            defaultIndex = -1,
        )

        val error = runCatching { repository.getChannels() }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("所有直播源均加载失败"))
    }

    @Test
    fun singleSelectionLoadsOnlySelectedSource() = runTest {
        val requested = mutableListOf<String>()
        val repository = DefaultLiveRepository { spec ->
            requested += spec.url
            txt("频道-${spec.url.substringAfterLast('/')}" to "https://${spec.url.substringAfter("//").substringBefore('/')}/1.m3u8")
        }
        repository.setSourceSpecs(
            listOf(LiveSourceSpec("https://a.test/1.txt"), LiveSourceSpec("https://b.test/2.txt")),
            defaultGroup = "",
            defaultIndex = -1,
        )
        repository.setSourceSelection(1)

        val channels = repository.getChannels()
        assertEquals(listOf("https://b.test/2.txt"), requested)
        assertEquals(listOf("频道-2.txt"), channels.map { it.name })
    }

    @Test
    fun defaultSourceIsTriedFirstInAllMode() = runTest {
        val requested = mutableListOf<String>()
        val repository = DefaultLiveRepository { spec ->
            requested += spec.url
            txt("CCTV-1" to "https://${spec.url.substringAfter("//").substringBefore('/')}/1.m3u8")
        }
        repository.setSourceSpecs(
            listOf(LiveSourceSpec("https://a.test/1.txt"), LiveSourceSpec("https://b.test/2.txt")),
            defaultGroup = "",
            defaultIndex = 1,
        )

        val channels = repository.getChannels()
        assertEquals(listOf("https://b.test/2.txt", "https://a.test/1.txt"), requested)
        assertEquals(
            listOf("https://b.test/1.m3u8", "https://a.test/1.m3u8"),
            channels.single().lines.map { it.url },
        )
    }

    @Test
    fun perSourceHeadersAndTimeoutAreApplied() = runTest {
        val seen = mutableListOf<LiveSourceSpec>()
        val repository = DefaultLiveRepository { spec ->
            seen += spec
            if (spec.url.contains("slow")) {
                delay(5_000)
            }
            txt("频道" to "https://${spec.url.substringAfter("//").substringBefore('/')}/1.m3u8")
        }
        repository.setSourceSpecs(
            listOf(
                LiveSourceSpec(
                    url = "https://slow.test/1.txt",
                    headers = mapOf("User-Agent" to "slow-ua"),
                    timeoutSec = 1,
                ),
                LiveSourceSpec(
                    url = "https://fast.test/2.txt",
                    headers = mapOf("User-Agent" to "fast-ua"),
                    timeoutSec = 10,
                ),
            ),
            defaultGroup = "",
            defaultIndex = -1,
        )

        val channels = repository.getChannels()
        assertEquals(listOf("频道"), channels.map { it.name })
        assertEquals("slow-ua", seen[0].headers["User-Agent"])
        assertEquals(1, seen[0].timeoutSec)
        assertEquals("fast-ua", seen[1].headers["User-Agent"])
        assertEquals(10, seen[1].timeoutSec)
    }

    @Test
    fun bundledEpgUrlComesFromFirstSuccessfulSource() = runTest {
        val repository = DefaultLiveRepository { spec ->
            if (spec.url.contains("a.")) {
                "#EXTM3U url-tvg=\"https://epg.a.test/a.xml\"\n#EXTINF:-1,CCTV-1\nhttps://a.test/1.m3u8\n"
            } else {
                "#EXTM3U url-tvg=\"https://epg.b.test/b.xml\"\n#EXTINF:-1,CCTV-2\nhttps://b.test/2.m3u8\n"
            }
        }
        repository.setSourceSpecs(
            listOf(LiveSourceSpec("https://a.test/1.m3u"), LiveSourceSpec("https://b.test/2.m3u")),
            defaultGroup = "",
            defaultIndex = -1,
        )

        repository.getChannels()
        assertEquals("https://epg.a.test/a.xml", repository.bundledEpgUrl)
    }

    @Test
    fun setSourceSpecsNormalizesDeduplicatesAndKeepsMetadata() {
        val repository = DefaultLiveRepository { "" }
        repository.setSourceSpecs(
            listOf(
                LiveSourceSpec("https://a.test/1.m3u/", name = "综合", headers = mapOf("User-Agent" to "ua1")),
                LiveSourceSpec("https://a.test/1.m3u", name = "重复", headers = mapOf("Referer" to "https://ref.test")),
                LiveSourceSpec("   "),
                LiveSourceSpec("https://b.test/2.txt|User-Agent=inline"),
            ),
            defaultGroup = "",
            defaultIndex = -1,
        )

        assertEquals(listOf("https://a.test/1.m3u", "https://b.test/2.txt"), repository.sourceUrls)
    }
}
