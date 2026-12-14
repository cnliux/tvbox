package com.tvbox.app.ui

import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.Category
import com.tvbox.app.domain.DEFAULT_EPG_URL
import com.tvbox.app.domain.EpgProgram
import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvBoxStateReducersTest {

    /** 并发回归：先返回的新源结果已写入后，迟到的旧源响应不得覆盖它。 */
    @Test
    fun staleCategoryResponseDoesNotOverwriteNewSource() {
        // 新源请求先完成。
        val afterNew = TvBoxUiState(selectedApiLineId = "line-new")
            .applyCategoryResult("line-new", listOf(Category(1, 0, "新源分类")))
        // 旧源请求晚到：此时当前选择已是 line-new。
        val afterStale = afterNew.applyCategoryResult("line-old", listOf(Category(9, 0, "旧源分类")))
        assertEquals(listOf("新源分类"), afterStale.categories.map { it.name })
    }

    @Test
    fun currentCategoryResponseIsAppliedWithBlockedFilter() {
        val state = TvBoxUiState(
            selectedApiLineId = "line-1",
            appSettings = AppSettings(blockedVideoCategories = listOf("电影")),
        )
        val result = state.applyCategoryResult(
            requestedApiLineId = "line-1",
            categories = listOf(Category(13, 0, "电影"), Category(14, 0, "连续剧")),
        )
        assertEquals(listOf("连续剧"), result.categories.map { it.name })
    }

    /** 并发回归：EPG 地址在请求期间被改掉，旧地址的节目单不得写回。 */
    @Test
    fun staleEpgResponseIsIgnoredAfterUrlChanged() {
        val state = TvBoxUiState(appSettings = AppSettings(epgUrl = "https://new.example/epg.xml"))
        val programs = mapOf("cctv1" to listOf(EpgProgram("节目", 0L, 60_000L)))
        val result = state.applyEpgResult("https://old.example/epg.xml", programs, 1_000L)
        assertEquals(emptyMap<String, List<EpgProgram>>(), result.live.epgByChannel)
        assertFalse(result.live.epgLoaded)
    }

    @Test
    fun currentEpgResponseIsApplied() {
        val state = TvBoxUiState(appSettings = AppSettings(epgUrl = "https://epg.example/list.xml"))
        val programs = mapOf("cctv1" to listOf(EpgProgram("节目", 0L, 60_000L)))
        val result = state.applyEpgResult("https://epg.example/list.xml", programs, 1_000L)
        assertEquals(programs, result.live.epgByChannel)
        assertTrue(result.live.epgLoaded)
        // S3-19：成功拉取记录抓取时刻，供 EpgCachePolicy 判定新鲜度。
        assertEquals(1_000L, result.live.epgFetchedAtMs)
    }

    /** 用户配置失效后回退内置默认：节目单写入且记录实际地址供信息面板展示。 */
    @Test
    fun fallbackEpgUrlIsRecorded() {
        val deadUrl = "http://dead.example/epg.xml.gz"
        val state = TvBoxUiState(appSettings = AppSettings(epgUrl = deadUrl))
        val programs = mapOf("cctv1" to listOf(EpgProgram("节目", 0L, 60_000L)))
        val result = state.applyEpgResult(
            requestedUrl = deadUrl,
            programs = programs,
            fetchedAtMs = 1_000L,
            usedUrl = DEFAULT_EPG_URL,
        )
        assertEquals(programs, result.live.epgByChannel)
        assertEquals(DEFAULT_EPG_URL, result.live.epgUsedUrl)
    }

    /** S3-19：拉取失败（空节目单）时保留过期缓存继续展示，且时间戳不前进（角标继续 `~`）。 */
    @Test
    fun failedEpgFetchKeepsStaleCache() {
        val oldCache = mapOf("cctv1" to listOf(EpgProgram("旧节目", 0L, 60_000L)))
        val state = TvBoxUiState(
            appSettings = AppSettings(epgUrl = "https://epg.example/list.xml"),
            live = LiveUiState(epgByChannel = oldCache, epgLoaded = true, epgFetchedAtMs = 1_000L),
        )
        val result = state.applyEpgResult("https://epg.example/list.xml", emptyMap(), 9_999L)
        assertEquals(oldCache, result.live.epgByChannel)
        assertEquals(1_000L, result.live.epgFetchedAtMs)
    }

    /** 失败原因透传：全部候选失败时把原因摘要写入状态，供 UI 展示失败位置。 */
    @Test
    fun failedEpgFetchRecordsFailureHint() {
        val state = TvBoxUiState(appSettings = AppSettings(epgUrl = "https://epg.example/list.xml"))
        val result = state.applyEpgResult(
            "https://epg.example/list.xml",
            emptyMap(),
            9_999L,
            failureHint = "已尝试 2 个地址均失败，最后错误 epg.example：timeout",
        )
        assertNull(result.live.epgUsedUrl)
        assertEquals(
            "已尝试 2 个地址均失败，最后错误 epg.example：timeout",
            result.live.epgLastError,
        )
    }

    /** 旧缓存仍在时重拉失败：数据与角标语义保留，但失败原因仍要记录。 */
    @Test
    fun failedEpgRefetchKeepsCacheAndRecordsHint() {
        val oldCache = mapOf("cctv1" to listOf(EpgProgram("旧节目", 0L, 60_000L)))
        val state = TvBoxUiState(
            appSettings = AppSettings(epgUrl = "https://epg.example/list.xml"),
            live = LiveUiState(epgByChannel = oldCache, epgLoaded = true, epgFetchedAtMs = 1_000L),
        )
        val result = state.applyEpgResult(
            "https://epg.example/list.xml",
            emptyMap(),
            9_999L,
            failureHint = "epg.example：connect refused",
        )
        assertEquals(oldCache, result.live.epgByChannel)
        assertEquals(1_000L, result.live.epgFetchedAtMs)
        assertEquals("epg.example：connect refused", result.live.epgLastError)
    }

    /** 成功拉取清除上一次的失败原因：UI 不得残留过期错误提示。 */
    @Test
    fun successfulEpgFetchClearsLastError() {
        val programs = mapOf("cctv1" to listOf(EpgProgram("节目", 0L, 60_000L)))
        val state = TvBoxUiState(
            appSettings = AppSettings(epgUrl = "https://epg.example/list.xml"),
            live = LiveUiState(epgLastError = "上一次失败原因"),
        )
        val result = state.applyEpgResult("https://epg.example/list.xml", programs, 9_999L)
        assertEquals(programs, result.live.epgByChannel)
        assertNull(result.live.epgLastError)
    }

    /** 失败提示与成功数据互斥：programs 非空时即使传了 failureHint 也不得写入错误。 */
    @Test
    fun failureHintIgnoredWhenProgramsPresent() {
        val programs = mapOf("cctv1" to listOf(EpgProgram("节目", 0L, 60_000L)))
        val state = TvBoxUiState(appSettings = AppSettings(epgUrl = "https://epg.example/list.xml"))
        val result = state.applyEpgResult(
            "https://epg.example/list.xml",
            programs,
            9_999L,
            failureHint = "不应生效的原因",
        )
        assertNull(result.live.epgLastError)
        assertEquals(programs, result.live.epgByChannel)
    }

    /** 回归：取消必须被识别为“非失败”，不能生成错误提示。 */
    @Test
    fun cancellationIsNotTreatedAsFailure() {
        assertNull(CancellationException("请求已被新请求取代").uiFailureMessageOrNull())
    }

    @Test
    fun nonCancellationFailureStillProducesMessage() {
        assertEquals("网络超时，请稍后重试", IOException("timeout").uiFailureMessageOrNull())
    }

    /** 实机反馈：代理不可达时 OkHttp 抛出 "Failed to connect to /127.0.0.1:9"，不能原样显示给用户。 */
    @Test
    fun connectFailureIsLocalized() {
        assertEquals(
            "网络连接失败，请检查网络",
            IOException("Failed to connect to /127.0.0.1:9").uiFailureMessageOrNull(),
        )
        assertEquals(
            "网络连接失败，请检查网络",
            IOException("Connection refused").uiFailureMessageOrNull(),
        )
    }
}
