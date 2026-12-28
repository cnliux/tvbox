package com.tvbox.app.spider

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTvConfigMergeTest {

    private fun site(key: String, jar: String = "") = WebSite(key = key, name = key, type = 3, api = "csp_$key", jar = jar)

    @Test
    fun mergesSectionsAndDeduplicatesByFirstOccurrence() {
        val a = WebTvConfig(
            spider = "https://a.test/a.jar",
            danmaku = "https://danmaku.a.test",
            sites = listOf(site("s1", "https://a.test/a.jar"), site("s2", "https://a.test/a.jar")),
            parses = listOf(JsonPrimitive("parse-a")),
            rules = listOf(JsonPrimitive("rule-a")),
            doh = listOf(JsonPrimitive("doh-a")),
            proxy = listOf(JsonPrimitive("proxy-a")),
            ads = listOf("ad-a"),
            hosts = listOf(JsonPrimitive("host-a")),
            headers = listOf(JsonPrimitive("header-a")),
            flags = listOf("flag-a"),
            service = buildJsonObject { put("subtitle", "a") },
        )
        val b = WebTvConfig(
            spider = "https://b.test/b.jar",
            danmaku = "https://danmaku.b.test",
            sites = listOf(site("s2", "https://b.test/b.jar"), site("s3", "https://b.test/b.jar")),
            parses = listOf(JsonPrimitive("parse-a"), JsonPrimitive("parse-b")),
            rules = listOf(JsonPrimitive("rule-b")),
            doh = listOf(JsonPrimitive("doh-b")),
            proxy = listOf(JsonPrimitive("proxy-b")),
            ads = listOf("ad-a", "ad-b"),
            hosts = listOf(JsonPrimitive("host-b")),
            headers = listOf(JsonPrimitive("header-b")),
            flags = listOf("flag-a", "flag-b"),
            service = buildJsonObject { put("subtitle", "b") },
        )

        val merged = mergeWebTvConfigs(listOf(a, b))
        assertNotNull(merged)
        merged!!
        assertEquals("https://a.test/a.jar;https://b.test/b.jar", merged.spider)
        assertEquals("https://danmaku.a.test", merged.danmaku)
        assertEquals(listOf("s1", "s2", "s3"), merged.sites.map { it.key })
        assertEquals("https://a.test/a.jar", merged.sites.first { it.key == "s2" }.jar)
        assertEquals(listOf(JsonPrimitive("parse-a"), JsonPrimitive("parse-b")), merged.parses)
        assertEquals(listOf(JsonPrimitive("rule-a"), JsonPrimitive("rule-b")), merged.rules)
        assertEquals(listOf(JsonPrimitive("doh-a"), JsonPrimitive("doh-b")), merged.doh)
        assertEquals(listOf(JsonPrimitive("proxy-a"), JsonPrimitive("proxy-b")), merged.proxy)
        assertEquals(listOf("ad-a", "ad-b"), merged.ads)
        assertEquals(listOf(JsonPrimitive("host-a"), JsonPrimitive("host-b")), merged.hosts)
        assertEquals(listOf(JsonPrimitive("header-a"), JsonPrimitive("header-b")), merged.headers)
        assertEquals(listOf("flag-a", "flag-b"), merged.flags)
        assertEquals("a", merged.service?.get("subtitle")?.let { (it as JsonPrimitive).content })
    }

    @Test
    fun filtersErrorConfigsAndReturnsNullWhenAllInvalid() {
        val error = WebTvConfig(msg = "停止载入")
        assertNull(mergeWebTvConfigs(listOf(error)))
        assertNull(mergeWebTvConfigs(emptyList()))

        val valid = WebTvConfig(sites = listOf(site("s1")))
        val merged = mergeWebTvConfigs(listOf(error, valid))
        assertEquals(listOf("s1"), merged!!.sites.map { it.key })
    }

    @Test
    fun singleConfigIsReturnedAsIs() {
        val config = WebTvConfig(sites = listOf(site("s1")), flags = listOf("f"))
        assertEquals(config, mergeWebTvConfigs(listOf(config)))
    }

    @Test
    fun vipFlagsPreferSiteSpecificThenGlobal() {
        val siteFlags = mapOf("s1" to listOf("site-flag"))
        assertEquals(listOf("site-flag"), vipFlagsForSite("s1", siteFlags, listOf("global")))
        assertEquals(listOf("global"), vipFlagsForSite("s2", siteFlags, listOf("global")))
        assertEquals(listOf("global"), vipFlagsForSite("", siteFlags, listOf("global")))
        assertTrue(vipFlagsForSite("s2", emptyMap(), emptyList()).isEmpty())
    }
}
