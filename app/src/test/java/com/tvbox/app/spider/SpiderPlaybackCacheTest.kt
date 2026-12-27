package com.tvbox.app.spider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 播放解析缓存 TTL 与配置切换清理的契约测试。 */
class SpiderPlaybackCacheTest {

    @Test
    fun `playback cache entry expires after ttl`() {
        val cachedAt = 1_000_000L
        assertTrue(SpiderApi.isPlaybackCacheFresh(cachedAt, cachedAt))
        assertTrue(
            SpiderApi.isPlaybackCacheFresh(
                cachedAt,
                cachedAt + SpiderApi.PLAYBACK_CACHE_TTL_MS - 1,
            ),
        )
        assertFalse(
            SpiderApi.isPlaybackCacheFresh(
                cachedAt,
                cachedAt + SpiderApi.PLAYBACK_CACHE_TTL_MS,
            ),
        )
        // 时钟回拨也不能把旧条目当成新鲜缓存。
        assertFalse(SpiderApi.isPlaybackCacheFresh(cachedAt, cachedAt - 1))
    }

    @Test
    fun `clearCaches clears playback and type id caches`() {
        SpiderApi.playbackCache["site|flag|id"] = "tvbox-play://cached"
        SpiderApi.rawTypeIdIndex["site#1"] = "movie"
        SpiderApi.clearCaches()
        assertTrue(SpiderApi.playbackCache.isEmpty())
        assertTrue(SpiderApi.rawTypeIdIndex.isEmpty())
    }
}
