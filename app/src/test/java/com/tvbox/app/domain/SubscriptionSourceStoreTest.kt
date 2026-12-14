package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 订阅源记录纯函数（[SubscriptionSourceStore]）的 JVM 单测：
 * upsert 合并、删除撤源（视频源 id / 直播 url）、URL 与粘贴内容两类 id 的稳定性。
 */
class SubscriptionSourceStoreTest {

    @Test
    fun entryIdForUrlIsStableAndCaseInsensitive() {
        val a = SubscriptionSourceStore.entryIdForUrl("https://Example.com/config.json")
        val b = SubscriptionSourceStore.entryIdForUrl("https://example.com/config.json")
        val c = SubscriptionSourceStore.entryIdForUrl("https://other.com/config.json")
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test
    fun upsertReplacesExistingEntry() {
        val first = SubscriptionSource(id = "s1", name = "A", videoCount = 3)
        val second = SubscriptionSource(id = "s1", name = "A", videoCount = 5)
        val list = SubscriptionSourceStore.upsert(listOf(first), second)
        assertEquals(1, list.size)
        assertEquals(5, list.single().videoCount)
    }

    @Test
    fun upsertAppendsNewEntry() {
        val list = SubscriptionSourceStore.upsert(
            listOf(SubscriptionSource(id = "s1", name = "A")),
            SubscriptionSource(id = "s2", name = "B"),
        )
        assertEquals(listOf("s1", "s2"), list.map { it.id })
    }

    @Test
    fun removeReturnsCollectedSources() {
        val entry = SubscriptionSource(
            id = "s1",
            name = "A",
            url = "https://a.example/config.json",
            videoLineIds = listOf("custom_1", "spider_2"),
            liveUrls = listOf("https://live1.m3u", "https://live2.txt"),
        )
        val removal = SubscriptionSourceStore.remove(listOf(entry), "s1")
        assertEquals(emptyList<SubscriptionSource>(), removal.remaining)
        assertEquals(setOf("custom_1", "spider_2"), removal.videoLineIds)
        assertEquals(setOf("https://live1.m3u", "https://live2.txt"), removal.liveUrls)
    }

    @Test
    fun removeUnknownIdKeepsListUntouched() {
        val entry = SubscriptionSource(id = "s1", name = "A")
        val removal = SubscriptionSourceStore.remove(listOf(entry), "nope")
        assertEquals(listOf(entry), removal.remaining)
        assertTrue(removal.videoLineIds.isEmpty())
        assertTrue(removal.liveUrls.isEmpty())
    }

    @Test
    fun entryIdForContentDiffersForDifferentPayloads() {
        val a = SubscriptionSourceStore.entryIdForContent("""{"sites":[]}""")
        val b = SubscriptionSourceStore.entryIdForContent("""{"sites":[{"name":"x"}]}""")
        assertTrue(a != b)
        assertEquals(a, SubscriptionSourceStore.entryIdForContent("""{"sites":[]}"""))
    }
}
