package com.tvbox.app.data.network

import com.tvbox.app.spider.WebTvConfig
import java.net.InetAddress
import java.net.URI
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FongMi VodConfig 高级网络段消费单测：doh/hosts/proxy/headers/ads/flags/外部数组展开。
 * 不发起真实网络请求，外部数组通过注入 fetchExternal 提供。
 */
class SubscriptionNetworkOverridesTest {

    @After
    fun tearDown() {
        SubscriptionNetworkOverrides.clear()
        SubscriptionNetworkOverrides.setDohPreference("subscription")
    }

    @Test
    fun installExpandsExternalArraysAndAppliesOverrides() {
        val raw = """
        {
          "spider": "./spider.jar",
          "doh": [{"name":"d","url":"https://doh.example/dns-query","ips":["1.1.1.1"]}],
          "hosts": ["static.example=93.184.216.34"],
          "proxy": [{"name":"p","hosts":["proxy.example"],"urls":[{"scheme":"http","host":"127.0.0.1","port":8080}]}],
          "headers": [{"host":"cdn.example","header":{"Referer":"https://site.example/"}}],
          "ads": ["||ads.example^"],
          "flags": ["qq", "tx"],
          "parses": ["https://ext.example/parses.json", {"name":"inline","type":1,"url":"https://jx.example/?url=","ext":{"flag":["tx"]}}],
          "rules": ["https://ext.example/rules.json"],
          "sites": [{"key":"s","name":"S","type":3,"api":"csp_Demo"}]
        }
        """.trimIndent()
        val config = requireNotNull(WebTvConfig.parse(raw))
        SubscriptionNetworkOverrides.install(config, fetchExternal = { url ->
            when (url) {
                "https://ext.example/parses.json" -> """[{"name":"external","type":1,"url":"https://ext-jx.example/?url=","ext":{"flag":["qq"]}}]"""
                "https://ext.example/rules.json" -> """[{"name":"r","hosts":["video.example"]}]"""
                else -> null
            }
        })

        assertEquals(listOf("qq", "tx"), SubscriptionNetworkOverrides.currentFlags())
        assertEquals(
            listOf("external", "inline"),
            SubscriptionNetworkOverrides.currentParses().map { (it["name"] as kotlinx.serialization.json.JsonPrimitive).content },
        )
        assertEquals(1, SubscriptionNetworkOverrides.currentRules().size)

        assertTrue(SubscriptionNetworkOverrides.isAdHost("sub.ads.example"))
        assertTrue(SubscriptionNetworkOverrides.isAdUrl("https://ads.example/banner.js"))
        assertFalse(SubscriptionNetworkOverrides.isAdHost("safe.example"))
        assertEquals("https://site.example/", SubscriptionNetworkOverrides.headersFor("CDN.example")["Referer"])

        val resolved = SubscriptionNetworkOverrides.DnsBridge.lookup("static.example")
        assertTrue(resolved.contains(InetAddress.getByName("93.184.216.34")))

        val selected = SubscriptionNetworkOverrides.ProxyBridge.select(URI("https://proxy.example/path"))
        val address = selected.first().address() as java.net.InetSocketAddress
        assertEquals(8080, address.port)
        assertEquals("127.0.0.1", address.hostString)
    }

    @Test
    fun clearRestoresDefaultIsolation() {
        val config = requireNotNull(WebTvConfig.parse("""{"ads":["ads.example"],"flags":["qq"],"headers":[{"host":"h.example","header":{"Referer":"R"}}]}"""))
        SubscriptionNetworkOverrides.install(config, fetchExternal = { null })
        assertTrue(SubscriptionNetworkOverrides.isAdHost("ads.example"))

        SubscriptionNetworkOverrides.clear()
        assertFalse(SubscriptionNetworkOverrides.isAdHost("ads.example"))
        assertTrue(SubscriptionNetworkOverrides.currentFlags().isEmpty())
        assertTrue(SubscriptionNetworkOverrides.headersFor("h.example").isEmpty())
        assertTrue(SubscriptionNetworkOverrides.currentParses().isEmpty())
        assertTrue(SubscriptionNetworkOverrides.currentRules().isEmpty())
        assertTrue(SubscriptionNetworkOverrides.currentHostLines().isEmpty())
        assertTrue(SubscriptionNetworkOverrides.currentCatvodProxies().isEmpty())
        assertEquals(listOf(java.net.Proxy.NO_PROXY), SubscriptionNetworkOverrides.ProxyBridge.select(URI("https://proxy.example/")))
    }

    /** 对齐 FongMi `BaseConfig.setHosts/setProxy`：jar 网络必须拿到与主网络同源的 hosts 与代理规则。 */
    @Test
    fun jarNetworkGetsHostsAndProxies() {
        val raw = """
        {
          "hosts": ["static.example=93.184.216.34"],
          "proxy": [{"name":"p","hosts":["proxy.example"],"urls":[{"scheme":"http","host":"127.0.0.1","port":8080}]}],
          "sites": []
        }
        """.trimIndent()
        SubscriptionNetworkOverrides.install(requireNotNull(WebTvConfig.parse(raw)), fetchExternal = { null })

        assertEquals(listOf("static.example=93.184.216.34"), SubscriptionNetworkOverrides.currentHostLines())
        val proxies = SubscriptionNetworkOverrides.currentCatvodProxies()
        assertEquals(1, proxies.size)
        assertEquals(listOf("proxy.example"), proxies.first().getHosts())
        // 对象写法（scheme/host/port）必须折算成 catvod bean 需要的字符串 URL。
        assertEquals(listOf("http://127.0.0.1:8080"), proxies.first().getUrls())
    }

    @Test
    fun hostMatchesRejectsSubstringAndRegexOvermatch() {
        assertTrue(SubscriptionNetworkOverrides.hostMatches("sub.ads.example", "||ads.example^"))
        assertTrue(SubscriptionNetworkOverrides.hostMatches("cdn.example", "*example"))
        assertFalse(SubscriptionNetworkOverrides.hostMatches("notads.example", "ads.example"))
        assertFalse(SubscriptionNetworkOverrides.hostMatches("ads.example.evil.com", "ads.example"))
        assertFalse(SubscriptionNetworkOverrides.hostMatches("a.b.c", ".*"))
    }

    @Test
    fun httpDohTemplateIsIgnored() {
        val raw = """{"doh":[{"name":"insecure","url":"http://doh.example/dns-query"}]}"""
        SubscriptionNetworkOverrides.install(requireNotNull(WebTvConfig.parse(raw)), fetchExternal = { null })
        assertTrue(SubscriptionNetworkOverrides.currentDohTemplates().none { it.startsWith("http://") })
    }

    /** DoH 设置档位：system 档必须同时压制主网络与 jar 网络的 DoH。 */
    @Test
    fun dohSystemModeSuppressesDoh() {
        SubscriptionNetworkOverrides.setDohPreference("system")
        assertTrue(SubscriptionNetworkOverrides.isDohSuppressed())
        SubscriptionNetworkOverrides.setDohPreference("prefer")
        assertFalse(SubscriptionNetworkOverrides.isDohSuppressed())
    }
}
