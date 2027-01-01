package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VodDownloadTest {
    private fun task(
        id: String,
        movieId: Int = 1,
        sourceName: String = "线路A",
        episodeIndex: Int = 0,
        status: VodDownloadStatus = VodDownloadStatus.Completed,
        localPath: String = "",
        received: Long = 0L,
        total: Long = 0L,
        completedParts: Int = 0,
        totalParts: Int = 0,
        createdAt: Long = 1000L,
        completedAt: Long = 0L,
    ): VodDownloadTask = VodDownloadTask(
        id = id,
        movieKey = vodDownloadMovieKey("line", movieId),
        movieId = movieId,
        apiLineId = "line",
        movieName = "测试影片",
        sourceName = sourceName,
        sourceLineId = "",
        episodeIndex = episodeIndex,
        episodeTitle = "第 ${episodeIndex + 1} 集",
        rawUrl = "https://example.com/$episodeIndex.m3u8",
        localRelativePath = localPath,
        status = status,
        receivedBytes = received,
        totalBytes = total,
        completedParts = completedParts,
        totalParts = totalParts,
        createdAtMs = createdAt,
        completedAtMs = completedAt,
    )

    @Test
    fun `任务 id 稳定且同影片不同集不同`() {
        val first = vodDownloadId("line", 10, "src", "线路", 0)
        assertEquals(24, first.length)
        assertTrue(first.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(first, vodDownloadId("line", 10, "src", "线路", 0))
        assertNotEquals(first, vodDownloadId("line", 10, "src", "线路", 1))
        assertNotEquals(first, vodDownloadId("line", 11, "src", "线路", 0))
        assertEquals(
            vodDownloadId("line", 10, "", "线路B", 0),
            vodDownloadId("line", 10, "", "线路B", 0),
        )
        assertNotEquals(
            vodDownloadId("line", 10, "", "线路B", 0),
            vodDownloadId("line", 10, "", "线路C", 0),
        )
    }

    @Test
    fun `进度百分比兼容直链字节与 HLS 分片`() {
        assertEquals(100, task("a", status = VodDownloadStatus.Completed).progressPercent)
        assertEquals(25, task("a", status = VodDownloadStatus.Downloading, received = 250, total = 1000).progressPercent)
        assertEquals(0, task("a", status = VodDownloadStatus.Downloading, received = 0, total = 0).progressPercent)
        assertEquals(30, task("a", status = VodDownloadStatus.Downloading, completedParts = 3, totalParts = 10).progressPercent)
        assertEquals(100, task("a", status = VodDownloadStatus.Downloading, completedParts = 10, totalParts = 10).progressPercent)
        assertEquals(0, task("a", status = VodDownloadStatus.Queued).progressPercent)
    }

    @Test
    fun `状态标签与缓存角标`() {
        assertEquals("等待中", task("a", status = VodDownloadStatus.Queued).statusLabel)
        assertEquals("解析中", task("a", status = VodDownloadStatus.Resolving).statusLabel)
        assertEquals("下载中", task("a", status = VodDownloadStatus.Downloading).statusLabel)
        assertEquals("已缓存", task("a", status = VodDownloadStatus.Completed).statusLabel)
        assertEquals("下载失败", task("a", status = VodDownloadStatus.Failed).statusLabel)
        assertNull(vodDownloadBadge(null))
        assertEquals("已缓存", vodDownloadBadge(task("a", status = VodDownloadStatus.Completed)))
        assertEquals("失败", vodDownloadBadge(task("a", status = VodDownloadStatus.Failed)))
        assertEquals("等待中", vodDownloadBadge(task("a", status = VodDownloadStatus.Queued)))
        assertEquals("解析中", vodDownloadBadge(task("a", status = VodDownloadStatus.Resolving)))
        assertEquals(
            "40%",
            vodDownloadBadge(task("a", status = VodDownloadStatus.Downloading, received = 40, total = 100)),
        )
    }

    @Test
    fun `排序活动优先失败次之已完成按完成时间倒序`() {
        val completedOld = task("old", status = VodDownloadStatus.Completed, createdAt = 1, completedAt = 10)
        val completedNew = task("new", status = VodDownloadStatus.Completed, createdAt = 1, completedAt = 20)
        val failed = task("failed", status = VodDownloadStatus.Failed, createdAt = 5)
        val queued = task("queued", status = VodDownloadStatus.Queued, createdAt = 2)
        val downloading = task("down", status = VodDownloadStatus.Downloading, createdAt = 3)
        val sorted = sortVodDownloadTasks(listOf(completedOld, completedNew, failed, queued, downloading))
        assertEquals(listOf("queued", "down", "failed", "new", "old"), sorted.map { it.id })
    }

    @Test
    fun `分组按影片线路聚合且活动组优先`() {
        val a1 = task("a1", episodeIndex = 1, status = VodDownloadStatus.Completed, createdAt = 1, completedAt = 10)
        val a0 = task("a0", episodeIndex = 0, status = VodDownloadStatus.Completed, createdAt = 1, completedAt = 10)
        val b = task("b", movieId = 2, episodeIndex = 0, status = VodDownloadStatus.Downloading, createdAt = 2)
        val groups = groupVodDownloadTasks(listOf(a1, b, a0))
        assertEquals(2, groups.size)
        assertEquals(2, groups[0].movieIdForTest())
        assertEquals(listOf("a0", "a1"), groups[1].tasks.map { it.id })
        assertEquals(2, groups[1].completedCount)
    }

    private fun VodDownloadGroup.movieIdForTest(): Int = tasks.first().movieId

    @Test
    fun `离线播放列表只包含已完成且本地存在的同线路剧集`() {
        val ep0 = task("e0", episodeIndex = 0, localPath = "e0/video.mp4", received = 10)
        val ep1 = task("e1", episodeIndex = 1, localPath = "e1/video.mp4", received = 20)
        val ep2 = task("e2", episodeIndex = 2, localPath = "e2/missing.mp4", received = 30)
        val ep3 = task("e3", episodeIndex = 3, status = VodDownloadStatus.Failed)
        val otherSource = task("o0", episodeIndex = 0, sourceName = "线路B", localPath = "o0/video.mp4")
        val otherMovie = task("m0", movieId = 2, episodeIndex = 0, localPath = "m0/video.mp4")
        val uris = mapOf(
            "e0" to "file:///cache/e0/video.mp4",
            "e1" to "file:///cache/e1/video.mp4",
            "o0" to "file:///cache/o0/video.mp4",
            "m0" to "file:///cache/m0/video.mp4",
        )
        val selection = buildOfflinePlaybackSelection(
            tasks = listOf(ep0, ep1, ep2, ep3, otherSource, otherMovie),
            startTask = ep1,
            localUriFor = { uris[it.id] },
        )
        assertNotNull(selection)
        val movie = selection!!.movie
        assertTrue(movie.apiLineId.startsWith(OFFLINE_DOWNLOAD_LINE_PREFIX))
        assertEquals("测试影片", movie.name)
        assertEquals("离线缓存", movie.apiLineName)
        assertEquals(1, selection.episodeIndex)
        val source = movie.playSources.single()
        assertEquals(listOf("e0", "e1"), source.episodes.map { it.url }.map { url -> uris.entries.first { it.value == url }.key })
        assertEquals("第 1 集", source.episodes[0].title)
        assertEquals("第 2 集", source.episodes[1].title)
        assertNull(buildOfflinePlaybackSelection(listOf(ep2), ep2, localUriFor = { null }))
        assertNull(buildOfflinePlaybackSelection(listOf(ep3), ep3, localUriFor = { "file:///x" }))
    }

    @Test
    fun `缓存文件路径拒绝越界`() {
        val root = File(System.getProperty("java.io.tmpdir"), "vod-download-test-${System.nanoTime()}").apply { mkdirs() }
        val good = task("good", localPath = "abc123/video.mp4")
        assertNotNull(vodDownloadLocalFile(root, good))
        assertNull(vodDownloadLocalFile(root, task("bad", localPath = "../escape.mp4")))
        assertNull(vodDownloadLocalFile(root, task("empty", localPath = "")))
        root.deleteRecursively()
    }

    @Test
    fun `字节文案格式化`() {
        assertEquals("0 B", formatVodDownloadBytes(0))
        assertEquals("1.0 KB", formatVodDownloadBytes(1024))
        assertEquals("1.0 MB", formatVodDownloadBytes(1024L * 1024L))
        assertEquals("1.5 GB", formatVodDownloadBytes(1536L * 1024L * 1024L))
        assertFalse(formatVodDownloadBytes(-5).contains("-"))
    }
}
