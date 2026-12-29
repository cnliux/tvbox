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
    fun mergeModeCombinesAllEnabledSubscriptionsAndManualSources() {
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

        val urls = effectiveLiveSources(settings).map { it.url }
        assertEquals(
            listOf("https://a.test/1.m3u", "https://b.test/1.m3u", "https://manual.test/m.m3u"),
            urls,
        )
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
