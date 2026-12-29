package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveSourceMergeTest {

    private fun sub(id: String, liveUrls: List<String>, enabled: Boolean = true) = SubscriptionSource(
        id = id,
        name = id,
        url = "https://example.com/$id.json",
        liveUrls = liveUrls,
        enabled = enabled,
    )

    @Test
    fun singleModeUsesActiveSubscriptionAndUnownedManualSources() {
        val settings = AppSettings(
            activeSubscriptionId = "A",
            subscriptionSources = listOf(
                sub("A", listOf("https://a.test/1.m3u", "https://a.test/2.txt")),
                sub("B", listOf("https://b.test/1.m3u")),
            ),
            liveSourceUrls = listOf("https://a.test/1.m3u", "https://manual.test/m.m3u"),
        )

        val urls = effectiveLiveSources(settings).map { it.url }
        assertEquals(
            listOf("https://a.test/1.m3u", "https://a.test/2.txt", "https://manual.test/m.m3u"),
            urls,
        )
    }

    @Test
    fun mergeModeKeepsLiveSourcesScopedToActiveSubscription() {
        val settings = AppSettings(
            activeSubscriptionId = "A",
            mergeMultiSourceEnabled = true,
            subscriptionSources = listOf(
                sub("A", listOf("https://a.test/1.m3u")),
                sub("B", listOf("https://b.test/1.m3u")),
                sub("C", listOf("https://c.test/1.m3u"), enabled = false),
            ),
            liveSourceUrls = listOf("https://manual.test/m.m3u"),
        )

        // 多订阅合并只合并点播源/webtv；IPTV 直播源始终跟随当前订阅，不跨订阅合并。
        val urls = effectiveLiveSources(settings).map { it.url }
        assertEquals(
            listOf("https://a.test/1.m3u", "https://manual.test/m.m3u"),
            urls,
        )
    }

    @Test
    fun subscriptionOwningVideoLineReturnsUniqueEnabledOwner() {
        val subs = listOf(
            SubscriptionSource(id = "A", name = "A", videoLineIds = listOf("line1", "line2")),
            SubscriptionSource(id = "B", name = "B", videoLineIds = listOf("line2", "line3")),
            SubscriptionSource(id = "C", name = "C", videoLineIds = listOf("line4"), enabled = false),
        )
        assertEquals("A", subscriptionOwningVideoLine(subs, "line1")?.id)
        assertEquals("B", subscriptionOwningVideoLine(subs, "line3")?.id)
        // 同时被多个启用订阅登记：归属冲突，不联动切换订阅。
        assertEquals(null, subscriptionOwningVideoLine(subs, "line2"))
        // 仅被禁用订阅登记：不算有效归属。
        assertEquals(null, subscriptionOwningVideoLine(subs, "line4"))
        assertEquals(null, subscriptionOwningVideoLine(subs, "missing"))
        assertEquals(null, subscriptionOwningVideoLine(subs, ""))
    }

    @Test
    fun disabledActiveSubscriptionLeavesOnlyManualSources() {
        val settings = AppSettings(
            activeSubscriptionId = "A",
            subscriptionSources = listOf(sub("A", listOf("https://a.test/1.m3u"), enabled = false)),
            liveSourceUrls = listOf("https://manual.test/m.m3u"),
        )

        assertEquals(listOf("https://manual.test/m.m3u"), effectiveLiveSources(settings).map { it.url })
    }

    @Test
    fun blankActiveSubscriptionFallsBackToAllEnabledSubscriptions() {
        val settings = AppSettings(
            activeSubscriptionId = "",
            subscriptionSources = listOf(
                sub("A", listOf("https://a.test/1.m3u")),
                sub("B", listOf("https://b.test/1.m3u")),
            ),
        )

        assertEquals(
            listOf("https://a.test/1.m3u", "https://b.test/1.m3u"),
            effectiveLiveSources(settings).map { it.url },
        )
    }

    @Test
    fun metadataIsAppliedAndInlineParamsOverrideMetaUserAgent() {
        val settings = AppSettings(
            activeSubscriptionId = "A",
            subscriptionSources = listOf(
                sub(
                    "A",
                    listOf(
                        "https://a.test/1.m3u",
                        "https://a.test/2.m3u|User-Agent=inline-ua",
                    ),
                ),
            ),
            liveSourceMeta = mapOf(
                "https://a.test/1.m3u" to LiveSourceMeta(
                    name = "综合",
                    userAgent = "meta-ua",
                    timeoutSec = 10,
                    playerType = 2,
                ),
                "https://a.test/2.m3u" to LiveSourceMeta(name = "Kimentanm", userAgent = "meta-ua"),
            ),
        )

        val specs = effectiveLiveSources(settings)
        assertEquals(2, specs.size)
        assertEquals("综合", specs[0].name)
        assertEquals("meta-ua", specs[0].headers["User-Agent"])
        assertEquals(10, specs[0].timeoutSec)
        assertEquals("Kimentanm", specs[1].name)
        assertEquals("inline-ua", specs[1].headers["User-Agent"])
    }

    @Test
    fun duplicateUrlsAreDeduplicatedPreservingOrder() {
        val settings = AppSettings(
            activeSubscriptionId = "A",
            subscriptionSources = listOf(
                sub("A", listOf("https://a.test/1.m3u", "https://a.test/1.m3u/")),
            ),
            liveSourceUrls = listOf("https://a.test/1.m3u"),
        )

        assertEquals(listOf("https://a.test/1.m3u"), effectiveLiveSources(settings).map { it.url })
    }

    @Test
    fun persistedSelectionResolvesByNormalizedUrlAndRespectsToggle() {
        val specs = listOf(
            LiveSourceSpec(url = "https://a.test/1.m3u", name = "A"),
            LiveSourceSpec(url = "https://b.test/2.m3u", name = "B"),
        )
        assertEquals(1, resolveLiveSourceSelectionIndex(specs, "https://b.test/2.m3u/", persist = true))
        assertEquals(-1, resolveLiveSourceSelectionIndex(specs, "https://b.test/2.m3u", persist = false))
        assertEquals(-1, resolveLiveSourceSelectionIndex(specs, "https://missing.test/x.m3u", persist = true))
        assertEquals(-1, resolveLiveSourceSelectionIndex(specs, "", persist = true))
    }

    @Test
    fun labelPrefersNameAndFallsBackToFileName() {
        assertEquals("综合", liveSourceLabel("https://a.test/1.m3u", "综合", 0))
        assertEquals("源2 · 2.m3u", liveSourceLabel("https://a.test/2.m3u", "", 1))
    }
}
