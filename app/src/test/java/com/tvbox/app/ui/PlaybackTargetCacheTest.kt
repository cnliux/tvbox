package com.tvbox.app.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 跨会话解析结果缓存：TTL、LRU 淘汰与清理契约。 */
class PlaybackTargetCacheTest {

    private fun variants(url: String) = PlaybackVariants(
        variants = listOf(PlaybackVariant("默认", PlaybackTarget(url = url, headers = emptyMap(), mime = ""))),
        selectedIndex = 0,
    )

    @After
    fun tearDown() {
        PlaybackTargetCache.clear()
    }

    @Test
    fun `命中与 TTL 过期`() {
        val key = PlaybackTargetCache.key("https://cdn.example/e1.m3u8")
        PlaybackTargetCache.put(key, variants("https://cdn.example/e1.m3u8"), nowMs = 1_000L)
        assertEquals(
            "https://cdn.example/e1.m3u8",
            PlaybackTargetCache.get(key, nowMs = 1_000L)?.selected?.target?.url,
        )
        // 恰好到达 TTL 视为过期；时钟回拨也不命中。
        assertNull(PlaybackTargetCache.get(key, nowMs = 1_000L + PlaybackTargetCache.TTL_MS))
        assertNull(PlaybackTargetCache.get(key, nowMs = 999L))
    }

    @Test
    fun `超过上限淘汰最久未使用条目`() {
        for (i in 0 until PlaybackTargetCache.MAX_ENTRIES) {
            PlaybackTargetCache.put("k$i", variants("https://cdn.example/$i.m3u8"), nowMs = 1_000L)
        }
        // 访问 k0 使其成为最近使用，再插入一条应淘汰 k1。
        PlaybackTargetCache.get("k0", nowMs = 1_000L)
        PlaybackTargetCache.put("new", variants("https://cdn.example/new.m3u8"), nowMs = 1_000L)
        assertTrue(PlaybackTargetCache.size() <= PlaybackTargetCache.MAX_ENTRIES)
        assertEquals(
            "https://cdn.example/0.m3u8",
            PlaybackTargetCache.get("k0", nowMs = 1_000L)?.selected?.target?.url,
        )
        assertNull(PlaybackTargetCache.get("k1", nowMs = 1_000L))
    }

    @Test
    fun `clear 清空全部条目`() {
        PlaybackTargetCache.put("k", variants("https://cdn.example/e.m3u8"), nowMs = 1_000L)
        PlaybackTargetCache.clear()
        assertNull(PlaybackTargetCache.get("k", nowMs = 1_000L))
    }
}
