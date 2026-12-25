package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun pinToPinsSubscriptionAndTurnsOffMerge() {
        // 合并模式会忽略 activeSubscriptionId，所以「固定」必须同时关掉合并，否则切了也不生效。
        val settings = AppSettings(
            activeSubscriptionId = "s1",
            mergeMultiSourceEnabled = true,
            subscriptionSources = listOf(
                SubscriptionSource(id = "s1", name = "A"),
                SubscriptionSource(id = "s2", name = "B"),
            ),
        )
        val pinned = SubscriptionSourceStore.pinTo(settings, "s2")
        assertEquals("s2", pinned.activeSubscriptionId)
        assertFalse(pinned.mergeMultiSourceEnabled)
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
    fun activeVideoIdsReturnsOnlyActiveSubscriptionSources() {
        val subscriptions = listOf(
            SubscriptionSource(id = "s1", name = "A", videoLineIds = listOf("custom_1")),
            SubscriptionSource(id = "s2", name = "B", videoLineIds = listOf("spider_2")),
        )
        assertEquals(setOf("custom_1"), SubscriptionSourceStore.activeVideoIds(subscriptions, "s1"))
        assertEquals(setOf("spider_2"), SubscriptionSourceStore.activeVideoIds(subscriptions, "s2"))
    }

    @Test
    fun activeVideoIdsFallsBackToNullWhenNoActiveSubscription() {
        val subscriptions = listOf(SubscriptionSource(id = "s1", name = "A", videoLineIds = listOf("custom_1")))
        assertEquals(null, SubscriptionSourceStore.activeVideoIds(subscriptions, ""))
        assertEquals(null, SubscriptionSourceStore.activeVideoIds(subscriptions, "missing"))
        assertEquals(null, SubscriptionSourceStore.activeVideoIds(emptyList(), "s1"))
    }

    @Test
    fun activeVideoIdsFallsBackToNullWhenActiveSubscriptionHasNoVideoLines() {
        // 纯直播订阅（如 XC.json 的 lives 列表）无视频源：不应清空用户已有的视频源。
        val subscriptions = listOf(
            SubscriptionSource(id = "live", name = "直播源", videoLineIds = emptyList(), liveUrls = listOf("http://live")),
            SubscriptionSource(id = "vod", name = "点播", videoLineIds = listOf("custom_1")),
        )
        assertEquals(null, SubscriptionSourceStore.activeVideoIds(subscriptions, "live"))
        assertEquals(setOf("custom_1"), SubscriptionSourceStore.activeVideoIds(subscriptions, "vod"))
    }

    @Test
    fun unownedVideoIdsOnlyReturnsUnclaimedSources() {
        val subscriptions = listOf(
            SubscriptionSource(id = "s1", name = "A", videoLineIds = listOf("custom_1", "spider_2")),
            SubscriptionSource(id = "s2", name = "B", videoLineIds = listOf("spider_2", "spider_3")),
        )
        val unowned = SubscriptionSourceStore.unownedVideoIds(
            allLineIds = listOf("custom_1", "spider_2", "spider_3", "custom_legacy"),
            subscriptions = subscriptions,
        )
        assertEquals(setOf("custom_legacy"), unowned)
    }

    @Test
    fun removableVideoIdsKeepsSourcesStillClaimedByOtherSubscriptions() {
        val entry = SubscriptionSource(
            id = "s1",
            name = "A",
            videoLineIds = listOf("custom_1", "spider_2"),
        )
        val other = SubscriptionSource(id = "s2", name = "B", videoLineIds = listOf("spider_2"))
        val removal = SubscriptionSourceStore.remove(listOf(entry, other), "s1")
        assertEquals(setOf("custom_1"), SubscriptionSourceStore.removableVideoIds(removal))
    }

    @Test
    fun removableLiveUrlsKeepsUrlsStillClaimedByOtherSubscriptions() {
        val entry = SubscriptionSource(
            id = "s1",
            name = "A",
            liveUrls = listOf("https://live1.m3u", "https://live2.txt"),
        )
        val other = SubscriptionSource(id = "s2", name = "B", liveUrls = listOf("https://live2.txt"))
        val removal = SubscriptionSourceStore.remove(listOf(entry, other), "s1")
        assertEquals(setOf("https://live1.m3u"), SubscriptionSourceStore.removableLiveUrls(removal))
    }

    @Test
    fun entryIdForContentDiffersForDifferentPayloads() {
        val a = SubscriptionSourceStore.entryIdForContent("""{"sites":[]}""")
        val b = SubscriptionSourceStore.entryIdForContent("""{"sites":[{"name":"x"}]}""")
        assertTrue(a != b)
        assertEquals(a, SubscriptionSourceStore.entryIdForContent("""{"sites":[]}"""))
    }
}
