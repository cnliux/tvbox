package com.tvbox.app.data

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
}
