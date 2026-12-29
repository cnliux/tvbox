package com.tvbox.app.spider

import com.tvbox.app.data.SourceConfigCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** webtv config.json 导入的纯逻辑单测：不触碰 Android Context / jar 下载。 */
class WebTvConfigTest {

    @org.junit.Before
    fun injectJvmBase64() {
        // android.util.Base64 在 JVM 是 stub（返回 null），注入纯 Kotlin 实现等价替换。
        SpiderSourceCodec.base64Encode = JvmBase64::encode
        SpiderSourceCodec.base64Decode = JvmBase64::decode
    }

    private val sample = """
    {
      "spider": "https://example.com/spider.jar;md5;2fe20a9210f68dec7863a0b31a2b85d4",
      "wallpaper": "https://example.com/wall.jpg",
      "logo": "https://example.com/logo.gif",
      "danmaku": "http://127.0.0.1:2525/danmu?name={name}",
      "sites": [
        {"key": "juzhi", "name": "橘汁", "type": 3, "api": "csp_AppDrama", "searchable": 1, "quickSearch": 1, "click": "document.querySelector('button').click()", "timeout": 8, "ext": {"appName": "橘汁"}},
        {"key": "plain", "name": "普通源", "type": 1, "api": "https://example.com/api/"},
        {"key": "bad", "name": "无jar", "type": 3, "api": "csp_Xxx"}
      ],
      "parses": [{"name": "Web聚合", "type": 3, "url": "Web"}],
      "lives": [{"name": "测试直播", "type": 0, "url": "https://example.com/live.txt", "epg": "https://example.com/epg.xml"}],
      "proxy": ["raw.githubusercontent.com"],
      "rules": [{"name": "cl", "hosts": ["magnet"], "regex": ["最新"]}],
      "doh": [{"name": "阿里", "url": "https://dns.alidns.com/dns-query", "ips": ["223.5.5.5"]}],
      "ijk": [{"group": "软解码", "options": []}],
      "ads": ["mozai.4gtv.tv"]
    }
    """.trimIndent()

    @Test
    fun `webtv 配置解析出全部段`() {
        val config = WebTvConfig.parse(sample)
        assertNotNull(config)
        assertEquals(3, config!!.sites.size)
        assertEquals(1, config.parses.size)
        assertEquals(1, config.lives.size)
        assertEquals(1, config.proxy.size)
        assertEquals(1, config.rules.size)
        assertEquals(1, config.doh.size)
        assertEquals(1, config.ijk.size)
        assertEquals(1, config.ads.size)
        assertTrue(config.spider.contains(";md5;"))
    }

    @Test
    fun `SourceConfigCodec 识别 webtv 配置并生成 spider 伪 URL`() {
        val result = SourceConfigCodec.parseImport(sample)
        val imported = result.imported
        assertNotNull("解析失败: ${result.error}", imported)
        // 2 个 csp_ 站点（bad 无站点级 jar，但全局 spider 存在 → 带全局 jar 纳入）+ 1 个普通 type:1 站点
        assertEquals(3, imported!!.lines.size)
        assertTrue(imported.webTvConfigRaw.isNotBlank())
        assertEquals(1, imported.liveUrls.size)
        assertEquals(1, imported.liveEpgUrls.size)

        val spiderLine = imported.lines.first { it.baseUrl.startsWith(SpiderSource.SCHEME) }
        val source = SpiderSourceCodec.decodeWith(spiderLine.baseUrl, JvmBase64::decode)
        assertNotNull(spiderLine.baseUrl, source)
        assertEquals("csp_AppDrama", source!!.api)
        assertEquals("juzhi", source.siteKey)
        assertTrue(source.ext.contains("橘汁"))
        assertTrue(source.jar.contains(";md5;"))
        // click/timeout 站点字段随伪 URL 携带（后续由嗅探/搜索链路消费）。
        assertEquals("document.querySelector('button').click()", source.click)
        assertEquals(8, source.timeoutSec)
    }

    @Test
    fun `SpiderSource 编解码往返保持字段`() {
        val source = SpiderSource(
            api = "csp_HgggAmns",
            siteKey = "DjHggg",
            ext = "https://example.com/配置.json",
            jar = "https://example.com/s.jar;sha256;abcdef",
            name = "短剧",
            searchable = true,
            quickSearch = true,
            click = "document.querySelector('video').play()",
            timeoutSec = 12,
        )
        val url = SpiderSourceCodec.encodeWith(source, JvmBase64::encode)
        assertTrue(SpiderSourceCodec.isSpiderUrl(url))
        val decoded = SpiderSourceCodec.decodeWith(url, JvmBase64::decode)
        assertNotNull(decoded)
        assertEquals(source, decoded)
    }

    @Test
    fun `普通 TVBox 订阅不被误判为 webtv 配置`() {
        val plain = """{"sites":[{"key":"a","name":"A","type":1,"api":"https://example.com/api/"}]}"""
        val result = SourceConfigCodec.parseImport(plain)
        assertNotNull(result.imported)
        assertTrue(result.imported!!.webTvConfigRaw.isEmpty())
        assertEquals(1, result.imported!!.lines.size)
        assertFalse(SpiderSourceCodec.isSpiderUrl(result.imported!!.lines.first().baseUrl))
    }

    @Test
    fun `辅助段兼容对象写法与异常站点`() {
        val raw = """
        {
          "flags": ["qq", {"name": "tx"}],
          "hosts": {"static.example": "93.184.216.34", "multi.example": ["1.1.1.1", "8.8.8.8"]},
          "doh": {"name": "d", "url": "https://doh.example/dns-query"},
          "headers": {"cdn.example": {"Referer": "https://site.example/"}},
          "parses": {"name": "p", "type": 1, "url": "https://jx.example/?url="},
          "sites": "not-array",
          "ads": ["ads.example"]
        }
        """.trimIndent()
        val config = WebTvConfig.parse(raw)
        assertNotNull(config)
        assertEquals(listOf("qq", "tx"), config!!.flags)
        assertEquals(3, config.hosts.size)
        assertEquals(1, config.doh.size)
        assertEquals(1, config.headers.size)
        assertEquals(1, config.parses.size)
        assertEquals(1, config.ads.size)
        // 个别站点字段类型异常只跳过该站点，不影响辅助段。
        assertTrue(config.sites.isEmpty())
    }

    @Test
    fun `尾部控制字符不影响 webtv 配置解析`() {
        val raw = """{"flags":["qq"],"sites":[]}""" + ""
        val config = WebTvConfig.parse(raw)
        assertNotNull(config)
        assertEquals(listOf("qq"), config!!.flags)
    }

    @Test
    fun `ext 为字符串时按原文透传`() {
        val config = WebTvConfig.parse(sample)!!
        val site = config.sites.first { it.key == "juzhi" }
        assertTrue(site.extAsString().contains("橘汁"))
        assertTrue(site.resolveJar(config.spider).contains("spider.jar"))
        assertTrue(site.isCsp())
    }
}
