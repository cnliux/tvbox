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
    fun allEnabledSubscriptionsAndUnownedManualSourcesAreAggregated() {
        val settings = AppSettings(
            activeSubscriptionId = "A",
            subscriptionSources = listOf(
                sub("A", listOf("https://a.test/1.m3u", "https://a.test/2.txt")),
                sub("B", listOf("https://b.test/1.m3u")),
            ),
            liveSourceUrls = listOf("https://a.test/1.m3u", "https://manual.test/m.m3u"),
        )

        // IPTV 源聚合所有启用订阅的直播源，不限于当前订阅；已被订阅认领的手动源不重复追加。
        val urls = effectiveLiveSources(settings).map { it.url }
        assertEquals(
            listOf(
                "https://a.test/1.m3u",
                "https://a.test/2.txt",
                "https://b.test/1.m3u",
                "https://manual.test/m.m3u",
            ),
            urls,
        )
    }

    @Test
    fun mergeModeAlsoAggregatesAllEnabledSubscriptions() {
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

        // 多订阅合并开关只影响点播源；IPTV 直播源无论开关与否都聚合全部启用订阅，禁用订阅不参与。
        val urls = effectiveLiveSources(settings).map { it.url }
        assertEquals(
            listOf("https://a.test/1.m3u", "https://b.test/1.m3u", "https://manual.test/m.m3u"),
            urls,
        )
    }

    @Test
    fun disabledSubscriptionIsExcludedEvenWhenActive() {
        val settings = AppSettings(
            activeSubscriptionId = "A",
            subscriptionSources = listOf(
                sub("A", listOf("https://a.test/1.m3u"), enabled = false),
                sub("B", listOf("https://b.test/1.m3u")),
            ),
            liveSourceUrls = listOf("https://manual.test/m.m3u"),
        )

        assertEquals(
            listOf("https://b.test/1.m3u", "https://manual.test/m.m3u"),
            effectiveLiveSources(settings).map { it.url },
        )
    }

    @Test
    fun blankActiveSubscriptionStillAggregatesAllEnabledSubscriptions() {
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
                sub("B", listOf("https://a.test/1.m3u", "https://b.test/2.m3u")),
            ),
            liveSourceUrls = listOf("https://a.test/1.m3u", "https://b.test/2.m3u/"),
        )

        assertEquals(
            listOf("https://a.test/1.m3u", "https://b.test/2.m3u"),
            effectiveLiveSources(settings).map { it.url },
        )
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

    @Test
    fun storedUrlNormalizationKeepsInlineHeadersAndDropsTrailingSlash() {
        assertEquals(
            "https://a.test/1.m3u|User-Agent=okhttp",
            normalizeLiveSourceStoredUrl(" https://a.test/1.m3u/|User-Agent=okhttp "),
        )
        assertEquals(
            "https://a.test/1.m3u",
            normalizeLiveSourceStoredUrl("https://a.test/1.m3u///"),
        )
        assertEquals("", normalizeLiveSourceStoredUrl("   "))
        assertEquals(
            "https://a.test/1.m3u",
            liveSourceUrlKey("https://a.test/1.m3u/|User-Agent=okhttp"),
        )
    }

    @Test
    fun mergeImportedLiveSourcesDedupesAndAdoptsFirstSourceAsDefault() {
        val result = mergeImportedLiveSources(
            AppSettings(),
            listOf(
                LiveSourceEntry(
                    url = "https://a.test/1.m3u/",
                    name = "综合",
                    userAgent = "ua1",
                    timeoutSec = 10,
                ),
                LiveSourceEntry(url = "https://a.test/1.m3u"),
                LiveSourceEntry(
                    url = "https://b.test/2.m3u|UA=inline",
                    name = "备用",
                    playerType = 2,
                ),
            ),
        )

        assertEquals(
            listOf("https://a.test/1.m3u", "https://b.test/2.m3u|User-Agent=inline"),
            result.addedUrls,
        )
        assertEquals(result.addedUrls, result.settings.liveSourceUrls)
        assertEquals(0, result.settings.liveSourceDefaultIndex)
        assertEquals(true, result.adoptedDefault)
        assertEquals(
            LiveSourceMeta(name = "综合", userAgent = "ua1", timeoutSec = 10),
            result.settings.liveSourceMeta["https://a.test/1.m3u"],
        )
        assertEquals(
            LiveSourceMeta(name = "备用", playerType = 2),
            result.settings.liveSourceMeta["https://b.test/2.m3u"],
        )
    }

    @Test
    fun mergeImportedLiveSourcesPreservesExplicitDefaultAndExistingMeta() {
        val settings = AppSettings(
            liveSourceUrls = listOf("https://manual.test/m.m3u/", "https://existing.test/e.m3u"),
            liveSourceDefaultIndex = 1,
            liveSourceMeta = mapOf(
                "https://existing.test/e.m3u/" to LiveSourceMeta(name = "旧名称", userAgent = "old-ua"),
            ),
        )

        val result = mergeImportedLiveSources(
            settings,
            listOf(
                LiveSourceEntry(url = "https://existing.test/e.m3u", name = "新名称", timeoutSec = 15),
                LiveSourceEntry(url = "https://new.test/n.m3u", name = "新增"),
            ),
        )

        assertEquals(
            listOf(
                "https://manual.test/m.m3u",
                "https://existing.test/e.m3u",
                "https://new.test/n.m3u",
            ),
            result.settings.liveSourceUrls,
        )
        assertEquals(listOf("https://new.test/n.m3u"), result.addedUrls)
        assertEquals(1, result.settings.liveSourceDefaultIndex)
        assertEquals(false, result.adoptedDefault)
        assertEquals(
            LiveSourceMeta(name = "新名称", userAgent = "old-ua", timeoutSec = 15),
            result.settings.liveSourceMeta["https://existing.test/e.m3u"],
        )
    }

    @Test
    fun mergeImportedLiveSourcesDoesNotOverrideChoiceWhenSourcesAlreadyExist() {
        val settings = AppSettings(
            subscriptionSources = listOf(sub("A", listOf("https://a.test/1.m3u"))),
            liveSourceUrls = emptyList(),
            liveSourceDefaultIndex = -1,
        )

        val result = mergeImportedLiveSources(
            settings,
            listOf(LiveSourceEntry(url = "https://a.test/1.m3u"), LiveSourceEntry(url = "https://b.test/2.m3u")),
        )

        assertEquals(listOf("https://a.test/1.m3u", "https://b.test/2.m3u"), result.addedUrls)
        assertEquals(-1, result.settings.liveSourceDefaultIndex)
        assertEquals(false, result.adoptedDefault)
    }

    @Test
    fun liveSourceOriginDistinguishesSubscriptionAndManualSources() {
        val settings = AppSettings(
            subscriptionSources = listOf(sub("A", listOf("https://a.test/1.m3u"))),
            liveSourceUrls = listOf("https://a.test/1.m3u/", "https://manual.test/m.m3u"),
        )

        assertEquals(LiveSourceOrigin.Subscription, liveSourceOriginOf(settings, "https://a.test/1.m3u"))
        assertEquals(LiveSourceOrigin.Manual, liveSourceOriginOf(settings, "https://manual.test/m.m3u"))
        assertEquals("订阅导入", liveSourceOriginOf(settings, "https://a.test/1.m3u").label)
        assertEquals("自定义", liveSourceOriginOf(settings, "https://manual.test/m.m3u").label)
    }

    @Test
    fun addCustomLiveSourceNormalizesDedupesStoresNameAndCanSetDefault() {
        val initial = AppSettings(
            liveSourceUrls = listOf("https://a.test/1.m3u/"),
            liveSourceDefaultIndex = 0,
        )

        val added = addCustomLiveSource(
            settings = initial,
            rawUrl = "https://b.test/2.m3u/|User-Agent=myua",
            name = " 自定义源 ",
            setAsDefault = true,
        )
        assertEquals(
            listOf("https://a.test/1.m3u", "https://b.test/2.m3u|User-Agent=myua"),
            added.liveSourceUrls,
        )
        assertEquals(1, added.liveSourceDefaultIndex)
        assertEquals("自定义源", added.liveSourceMeta["https://b.test/2.m3u"]?.name)

        val duplicate = addCustomLiveSource(
            settings = added,
            rawUrl = "https://a.test/1.m3u",
            name = "改名",
            setAsDefault = false,
        )
        assertEquals(added.liveSourceUrls, duplicate.liveSourceUrls)
        assertEquals(1, duplicate.liveSourceDefaultIndex)
        assertEquals("改名", duplicate.liveSourceMeta["https://a.test/1.m3u"]?.name)
        assertEquals(added, addCustomLiveSource(added, "   ", name = "无效"))
    }
}
