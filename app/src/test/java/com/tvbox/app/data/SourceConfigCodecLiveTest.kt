package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceConfigCodecLiveTest {

    @Test
    fun livesEntriesKeepMetadataAndResolveRelativeUrls() {
        val raw = """
            {
              "sites": [{"key":"a","name":"源A","type":1,"api":"https://api.example/vod"}],
              "lives": [
                {"name":"综合","type":0,"url":"http://193.123.86.190:14888/TV/iptv.php","ua":"bingcha/1.1 (mianfeifenxiang)","playerType":2},
                {"name":"Kimentanm","type":0,"url":"./lib/iptv.m3u","playerType":2},
                {"name":"虎牙一起看","type":0,"url":"./lib/huyayqk.m3u","playerType":2,"timeout":10,"ua":"okHttp/Mod-1.5.0.0"}
              ]
            }
        """.trimIndent()

        val imported = SourceConfigCodec.parseImport(raw, baseUrl = "https://example.com/sub/config.json").imported
        assertNotNull(imported)
        val lives = imported!!.liveSources
        assertEquals(3, lives.size)
        assertEquals("http://193.123.86.190:14888/TV/iptv.php", lives[0].url)
        assertEquals("综合", lives[0].name)
        assertEquals("bingcha/1.1 (mianfeifenxiang)", lives[0].userAgent)
        assertEquals(2, lives[0].playerType)
        assertEquals("https://example.com/sub/lib/iptv.m3u", lives[1].url)
        assertEquals("Kimentanm", lives[1].name)
        assertEquals("https://example.com/sub/lib/huyayqk.m3u", lives[2].url)
        assertEquals(10, lives[2].timeoutSec)
        assertEquals("okHttp/Mod-1.5.0.0", lives[2].userAgent)
        assertEquals(lives.map { it.url }, imported.liveUrls)
    }

    @Test
    fun livesUrlSupportsHashSeparatedFragmentsAndFiltersInvalidEntries() {
        val raw = """
            {
              "sites": [{"key":"a","name":"源A","type":1,"api":"https://api.example/vod"}],
              "lives": [
                {"name":"多地址","url":"https://a.example/1.m3u#https://b.example/2.txt#./rel.m3u#ftp://bad/x#"},
                {"name":"无基址相对","url":"./lib/iptv.m3u"},
                {"name":"空地址","url":"   "}
              ]
            }
        """.trimIndent()

        val imported = SourceConfigCodec.parseImport(raw).imported!!
        assertEquals(listOf("https://a.example/1.m3u", "https://b.example/2.txt"), imported.liveUrls)
        assertEquals("多地址", imported.liveSources.first().name)
    }

    @Test
    fun duplicateLiveUrlKeepsFirstMetadataAndFillsBlanks() {
        val raw = """
            {
              "sites": [{"key":"a","name":"源A","type":1,"api":"https://api.example/vod"}],
              "lives": [
                {"name":"","url":"https://a.example/1.m3u","ua":"","timeout":0},
                {"name":"补名","url":"https://a.example/1.m3u/","ua":"UA-2","timeout":8,"playerType":2}
              ]
            }
        """.trimIndent()

        val imported = SourceConfigCodec.parseImport(raw).imported!!
        assertEquals(1, imported.liveSources.size)
        val live = imported.liveSources.single()
        assertEquals("https://a.example/1.m3u", live.url)
        assertEquals("补名", live.name)
        assertEquals("UA-2", live.userAgent)
        assertEquals(8, live.timeoutSec)
        assertEquals(2, live.playerType)
    }

    @Test
    fun webTvConfigPathAlsoParsesLivesMetadata() {
        val raw = """
            {
              "spider": "https://example.com/custom_spider.jar",
              "sites": [{"key":"s1","name":"爬虫","type":3,"api":"csp_Test","jar":"https://example.com/custom_spider.jar"}],
              "lives": [{"name":"直播1|聚合直播","url":"./tv.m3u","ua":"okHttp/Mod-1.5.0.0","playerType":1}]
            }
        """.trimIndent()

        val imported = SourceConfigCodec.parseImport(raw, baseUrl = "https://example.com/sub/1").imported!!
        val live = imported.liveSources.single()
        assertEquals("https://example.com/sub/tv.m3u", live.url)
        assertEquals("直播1|聚合直播", live.name)
        assertEquals("okHttp/Mod-1.5.0.0", live.userAgent)
        assertEquals(1, live.playerType)
        assertTrue(imported.webTvConfigRaw.isNotBlank())
    }

    @Test
    fun plainSubscriptionWithWebTvAuxSectionsKeepsRawConfig() {
        val raw = """
            {
              "spider": "https://example.com/custom_spider.jar",
              "sites": [{"key":"a","name":"源A","type":1,"api":"https://api.example/vod"}],
              "parses": [{"name":"解析","type":0,"url":"https://jx.example/?url="}],
              "doh": [{"name":"Google","url":"https://dns.google/dns-query"}],
              "lives": [{"name":"直播","url":"https://example.com/tv.m3u"}]
            }
        """.trimIndent()

        val imported = SourceConfigCodec.parseImport(raw).imported!!
        assertTrue("带辅助段的普通订阅应保留原文", imported.webTvConfigRaw.isNotBlank())
        assertEquals(1, imported.liveSources.size)
    }
}
