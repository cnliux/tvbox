package com.tvbox.app.spider

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全局 parses/jx 解析接口组的纯逻辑单测（不触碰网络 / WebView / Android Context）。 */
class WebParseTest {

    private fun parseObj(raw: String): JsonObject = WebTvConfig.json.parseToJsonElement(raw).jsonObject

    @Test
    fun `解析接口组 - type2 保留并可构造 extUrl`() {
        val parsed = parseWebParses(
            listOf(
                parseObj("""{"name":"扩展","type":2,"url":"All","ext":{"flag":["qq"]}}"""),
                parseObj("""{"name":"空","type":2,"url":""}"""),
            ),
        )
        // type 2 与 type 3 一样是 jar 类名后缀（Json{url}），缺 url 的丢弃。
        assertEquals(1, parsed.size)
        assertEquals(2, parsed[0].type)
        // ext 非空且 url 无 query 时 extUrl 原样返回（对齐 FongMi Parse.extUrl）。
        assertEquals("All", parseExtUrl(parsed[0]))
        val withQuery = WebParse(type = 1, url = "https://jx.example/?url=", ext = """{"flag":["qq"]}""")
        val extUrl = parseExtUrl(withQuery)
        assertTrue(extUrl.startsWith("https://jx.example/?cat_ext="))
        assertTrue(extUrl.endsWith("&url="))
        // 空 ext 不追加参数。
        assertEquals("https://jx.example/?url=", parseExtUrl(withQuery.copy(ext = "{}")))
    }

    @Test
    fun `解析接口组 - type 为数字或字符串都接受`() {
        val items = listOf(
            parseObj("""{"name":"云","type":0,"url":"https:\/\/jx.example\/?url="}"""),
            parseObj("""{"name":"聚合","type":"3","url":"Web"}"""),
            parseObj("""{"name":"坏类型","type":"abc","url":"https://x/"}"""),
        )
        val parsed = parseWebParses(items)
        assertEquals(3, parsed.size)
        assertEquals(0, parsed[0].type)
        // URL 里的 \/ 还原为 /。
        assertEquals("https://jx.example/?url=", parsed[0].url)
        assertEquals(3, parsed[1].type)
        assertEquals(0, parsed[2].type)
    }

    @Test
    fun `解析接口组 - ext flag 与 header 白名单`() {
        val parsed = parseWebParses(
            listOf(
                parseObj(
                    """{"name":"云","type":1,"url":"https://jx.example/?url=","ext":{"flag":["qq","腾讯"],"header":{"User-Agent":"UA1","ua":"UA2","Referer":"R1","Host":"bad","X-Junk":"bad"}}}""",
                ),
            ),
        ).first()
        assertEquals(listOf("qq", "腾讯"), parsed.flags)
        assertEquals("UA1", parsed.headers["User-Agent"])
        assertEquals("R1", parsed.headers["Referer"])
        assertNull(parsed.headers["Host"])
        assertNull(parsed.headers["X-Junk"])
    }

    @Test
    fun `flag 选路 - 命中项优先，未命中回退全部`() {
        val all = parseWebParses(
            listOf(
                parseObj("""{"name":"通用云","type":1,"url":"https://a/"}"""),
                parseObj("""{"name":"腾讯云","type":1,"url":"https://b/","ext":{"flag":["qq","腾讯"]}}"""),
            ),
        )
        assertEquals("腾讯云", filterParsesByFlag(all, 1, "腾讯").single().name)
        assertEquals(2, filterParsesByFlag(all, 1, "other").size)
    }

    @Test
    fun `解析指令 - json 与 parse 前缀优先`() {
        val all = parseWebParses(
            listOf(parseObj("""{"name":"云","type":1,"url":"https://a/"}""")),
        )
        val json = selectParse(all, "", "json:https://custom/?url=")!!
        assertEquals(1, json.type)
        assertEquals("https://custom/?url=", json.url)
        val named = selectParse(all, "", "parse:云")!!
        assertEquals("云", named.name)
    }

    @Test
    fun `解析指令 - 默认按 flag 选 type1`() {
        val all = parseWebParses(
            listOf(
                parseObj("""{"name":"web","type":0,"url":"https://w/?url="}"""),
                parseObj("""{"name":"json","type":1,"url":"https://j/?url="}"""),
            ),
        )
        assertEquals("json", selectParse(all, "", "")?.name)
    }

    @Test
    fun `代理地址拼接 - parse url 与播放页`() {
        val parse = WebParse(type = 1, url = "https://jx.example/?url=")
        assertEquals("https://jx.example/?url=https://page.example/play?id=1", parseProxyUrl(parse, "https://page.example/play?id=1"))
    }

    @Test
    fun `JSON 解析响应 - 顶层 url 与 data url 两种形态`() {
        val top = parseJsonApiResponse("""{"url":"https://cdn.example.com/e1.m3u8","header":{"Referer":"R"}}""")!!
        assertEquals("https://cdn.example.com/e1.m3u8", top.url)
        assertEquals("R", top.headers["Referer"])
        val nested = parseJsonApiResponse("""{"data":{"url":"https://cdn.example.com/e2.m3u8"}}""")!!
        assertEquals("https://cdn.example.com/e2.m3u8", nested.url)
    }

    @Test
    fun `JSON 解析响应 - 畸形与缺 url 返回 null`() {
        listOf("not json", "{}", "null", """{"url":""}""").forEach {
            assertNull(parseJsonApiResponse(it))
        }
    }

    @Test
    fun `注册表 - install 与 clear`() {
        ParseRegistry.install(parseWebParses(listOf(parseObj("""{"name":"x","type":1,"url":"https://x/"}"""))))
        assertEquals(1, ParseRegistry.current().size)
        ParseRegistry.clear()
        assertTrue(ParseRegistry.current().isEmpty())
    }

    @Test
    fun `播放包装 - flag 与 parse 指令往返`() {
        SpiderSourceCodec.base64Encode = JvmBase64::encode
        SpiderSourceCodec.base64Decode = JvmBase64::decode
        val wrapped = PlaybackPlayUrl.encode(
            url = "https://page.example/play?id=1",
            headers = mapOf("Referer" to "R"),
            needsSniff = true,
            flag = "腾讯",
            parseDirective = "parse:云",
            clickScript = "click()",
            timeoutSec = 9,
        )
        val decoded = PlaybackPlayUrl.decode(wrapped)!!
        assertTrue(decoded.needsSniff)
        assertEquals("腾讯", decoded.flag)
        assertEquals("parse:云", decoded.parseDirective)
        assertEquals("click()", decoded.clickScript)
        assertEquals(9, decoded.timeoutSec)
        assertEquals(mapOf("Referer" to "R"), decoded.headers)
        // 旧包装（无新字段）解出空默认值，向后兼容。
        val legacy = PlaybackPlayUrl.encode("https://page.example/p", emptyMap(), needsSniff = true)
        val legacyDecoded = PlaybackPlayUrl.decode(legacy)!!
        assertEquals("", legacyDecoded.flag)
        assertEquals("", legacyDecoded.parseDirective)
    }

    @Test
    fun `无效 type0 type1 - 缺 url 被丢弃`() {
        val parsed = parseWebParses(
            listOf(
                parseObj("""{"name":"空URL","type":1,"url":""}"""),
                parseObj("""{"name":"有URL","type":1,"url":"https://ok/"}"""),
            ),
        )
        assertEquals(1, parsed.size)
        assertEquals("有URL", parsed.first().name)
    }

    @Test
    fun `聚合解析 - ext 原文与 mixMap 全量接口下发给 jar`() {
        val all = parseWebParses(
            listOf(
                parseObj("""{"name":"Web聚合","type":3,"url":"Web"}"""),
                parseObj("""{"name":"云","type":0,"url":"https://jx.example/?url=","ext":{"flag":["qq"],"header":{"User-Agent":"UA"}}}"""),
            ),
        )
        assertEquals("{}", all[0].ext)
        assertEquals("""{"flag":["qq"],"header":{"User-Agent":"UA"}}""", all[1].ext)
        val mix = buildMixMap(all)
        assertEquals(setOf("Web聚合", "云"), mix.keys)
        assertEquals("3", mix["Web聚合"]?.get("type"))
        assertEquals("Web", mix["Web聚合"]?.get("url"))
        assertEquals("{}", mix["Web聚合"]?.get("ext"))
        assertEquals("0", mix["云"]?.get("type"))
        assertEquals("https://jx.example/?url=", mix["云"]?.get("url"))
        assertEquals(all[1].ext, mix["云"]?.get("ext"))
    }

    @Test
    fun `聚合解析 - Mix 返回 JSON 解析直链与需要嗅探两种形态`() {
        val direct = parseMixParseResult(
            """{"url":"https://cdn.example.com/a.m3u8","header":{"Referer":"R","Host":"bad"}}""",
        )!!
        assertEquals("https://cdn.example.com/a.m3u8", direct.url)
        assertEquals("R", direct.headers["Referer"])
        assertNull(direct.headers["Host"])
        assertEquals(false, direct.needsParse)

        val web = parseMixParseResult("""{"url":"https://play.example.com/v/1","parse":1}""")!!
        assertEquals(true, web.needsParse)

        val array = parseMixParseResult("""{"url":["标清","https://cdn.example.com/last.m3u8"]}""")!!
        assertEquals("https://cdn.example.com/last.m3u8", array.url)
        assertEquals(false, array.needsParse)

        listOf("not json", "{}", """{"url":""}""").forEach { assertNull(parseMixParseResult(it)) }
    }

    @Test
    fun `聚合解析 - MixWeb 返回的 proxy 地址保留且顶层 ua 透传`() {
        // MixWeb.parse 的真实返回形态（jar com.github.catvod.parser.MixWeb）：
        // 内部代理地址 + parse=1 + 顶层 ua，宿主需转成本地代理后交给 WebView 嗅探。
        val mix = parseMixParseResult(
            """{"url":"proxy://do=MixWeb&flag=abc&url=aHR0cA==","parse":1,"ua":"Mozilla/5.0 Chrome/94"}""",
        )!!
        assertEquals("proxy://do=MixWeb&flag=abc&url=aHR0cA==", mix.url)
        assertEquals(true, mix.needsParse)
        assertEquals("Mozilla/5.0 Chrome/94", mix.headers["User-Agent"])

        // 已显式声明 User-Agent 时不覆盖。
        val explicit = parseMixParseResult(
            """{"url":"proxy://do=MixWeb","parse":1,"ua":"UA-FROM-MIX","header":{"User-Agent":"UA-EXPLICIT"}}""",
        )!!
        assertEquals("UA-EXPLICIT", explicit.headers["User-Agent"])
    }

    @Test
    fun `聚合解析 - proxy 内部地址转本地代理，其它地址原样`() {
        val base = "http://127.0.0.1:9978/proxy"
        assertEquals(
            "http://127.0.0.1:9978/proxy?do=MixWeb&flag=abc&url=aHR0cA==",
            toLocalProxyUrl("proxy://do=MixWeb&flag=abc&url=aHR0cA==", base),
        )
        // 非 proxy 地址不改写
        assertEquals("https://cdn.example.com/a.m3u8", toLocalProxyUrl("https://cdn.example.com/a.m3u8", base))
        // 本地代理不可用时保持原样，不产出半截地址
        assertEquals("proxy://do=MixWeb", toLocalProxyUrl("proxy://do=MixWeb", ""))
    }
}
