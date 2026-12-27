package com.tvbox.app.spider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * playerContent 播放解析的纯逻辑测试（isDirectPlayableUrl / parsePlayerContentJson / rebuildPlayUrl）。
 * Spider 调用与协程编排部分依赖 jar 运行时，不在 JVM 单测覆盖。
 */
class SpiderPlaybackResolverTest {

    // ── isDirectPlayableUrl ────────────────────────────────────────────────

    @Test
    fun `直链判定 - 常规协议放行`() {
        assertTrue(isDirectPlayableUrl("https://cdn.example.com/e1.m3u8"))
        assertTrue(isDirectPlayableUrl("HTTP://cdn.example.com/e1.mp4"))
        assertTrue(isDirectPlayableUrl("rtsp://media.example.com/stream"))
        assertTrue(isDirectPlayableUrl("assets://local/demo.m3u8"))
        assertTrue(isDirectPlayableUrl("file:///storage/emulated/0/demo.mp4"))
    }

    @Test
    fun `直链判定 - 占位符与非地址拒绝`() {
        assertFalse(isDirectPlayableUrl("8ab12c"))
        assertFalse(isDirectPlayableUrl("第01集"))
        assertFalse(isDirectPlayableUrl("www.example.com/e1.m3u8"))
        assertFalse(isDirectPlayableUrl(""))
        assertFalse(isDirectPlayableUrl("push://xxx"))
        // magnet 无 // 且 ExoPlayer 不能直播，保持"占位符"语义（交给 playerContent 处理）。
        assertFalse(isDirectPlayableUrl("magnet:?xt=urn:btih:xxxx"))
    }

    // ── parsePlayerContentJson ─────────────────────────────────────────────

    @Test
    fun `裸 URL 字符串直接返回`() {
        val result = parsePlayerContentJson("https://cdn.example.com/e1.m3u8")
        assertEquals("https://cdn.example.com/e1.m3u8", result?.url)
        assertFalse(result?.needsParse ?: true)
    }

    @Test
    fun `标准 JSON parse0 返回直链`() {
        val raw = """{"code":1,"url":"https://cdn.example.com/e1.m3u8","parse":0,"header":{"User-Agent":"X"}}"""
        val result = parsePlayerContentJson(raw)
        assertEquals("https://cdn.example.com/e1.m3u8", result?.url)
        assertFalse(result?.needsParse ?: true)
    }

    @Test
    fun `parse1 标记嗅探需求`() {
        val raw = """{"url":"https://page.example.com/play?id=1","parse":1}"""
        val result = parsePlayerContentJson(raw)
        assertTrue(result?.needsParse == true)
    }

    @Test
    fun `url 数组形态取最后一个直链元素`() {
        val raw = """{"url":["原画","https://cdn.example.com/e1.m3u8"]}"""
        val result = parsePlayerContentJson(raw)
        assertEquals("https://cdn.example.com/e1.m3u8", result?.url)
    }

    @Test
    fun `url 数组多清晰度保留候选且主地址取最后一个直链`() {
        val raw = """{"url":["原画","https://cdn.example.com/1080.m3u8","高清","https://cdn.example.com/720.m3u8"]}"""
        val result = parsePlayerContentJson(raw)!!
        assertEquals("https://cdn.example.com/720.m3u8", result.url)
        assertEquals(
            listOf(
                PlaybackQuality("原画", "https://cdn.example.com/1080.m3u8"),
                PlaybackQuality("高清", "https://cdn.example.com/720.m3u8"),
            ),
            result.qualities,
        )
    }

    @Test
    fun `url 嵌套数组与对象数组解析清晰度`() {
        val nested = parsePlayerContentJson(
            """{"url":[["原画","https://cdn.example.com/1080.m3u8"],["高清","https://cdn.example.com/720.m3u8"]]}""",
        )!!
        assertEquals("https://cdn.example.com/720.m3u8", nested.url)
        assertEquals(listOf("原画", "高清"), nested.qualities.map { it.label })

        val objects = parsePlayerContentJson(
            """{"url":[{"name":"原画","url":"https://cdn.example.com/1080.m3u8"},{"label":"高清","url":"https://cdn.example.com/720.m3u8"}]}""",
        )!!
        assertEquals("https://cdn.example.com/720.m3u8", objects.url)
        assertEquals(listOf("原画", "高清"), objects.qualities.map { it.label })
    }

    @Test
    fun `url 纯地址数组标签回退序号`() {
        val result = parsePlayerContentJson(
            """{"url":["https://cdn.example.com/1080.m3u8","https://cdn.example.com/720.m3u8"]}""",
        )!!
        assertEquals(listOf("清晰度 1", "清晰度 2"), result.qualities.map { it.label })
    }

    @Test
    fun `缓存条目 - 多清晰度包装保留候选`() = kotlinx.coroutines.runBlocking {
        val content = parsePlayerContentJson(
            """{"url":["原画","https://cdn.example.com/1080.m3u8","高清","https://cdn.example.com/720.m3u8"]}""",
        )!!
        val entry = cacheEntryFor(content)!!
        val decoded = PlaybackPlayUrl.decode(entry)!!
        assertEquals("https://cdn.example.com/720.m3u8", decoded.url)
        assertEquals(2, decoded.qualities.size)
    }

    @Test
    fun `首个 JSON 值截取忽略尾部多余字符`() {
        val raw = """{"class":[{"type_name":"推荐","type_id":"recm"}]}
}"""
        assertEquals("""{"class":[{"type_name":"推荐","type_id":"recm"}]}""", firstJsonValue(raw))
    }

    @Test
    fun `一集多源按竖线拆分取第一个直链`() {
        // 花生等站点把同一集的多个源用 `|` 拼接；整串交给播放器会请求非法地址（403/500）。
        val raw = """{"url":"https://cdn.example.com/e1.mp4|https://cdn.example.com/e2.mp4","parse":0}"""
        assertEquals("https://cdn.example.com/e1.mp4", parsePlayerContentJson(raw)?.url)
    }

    @Test
    fun `url 为非直链或空时返回 null`() {
        assertNull(parsePlayerContentJson("""{"url":"not-an-url","parse":0}"""))
        assertNull(parsePlayerContentJson("""{"url":"","parse":0}"""))
        assertNull(parsePlayerContentJson("""{}"""))
        assertNull(parsePlayerContentJson("null"))
        assertNull(parsePlayerContentJson(""))
        assertNull(parsePlayerContentJson(null))
        assertNull(parsePlayerContentJson("{broken json"))
    }

    // ── rebuildPlayUrl ─────────────────────────────────────────────────────

    @Test
    fun `重建 - 占位符换成缓存直链且标题保留`() {
        val cache = mapOf("flag1|ep01" to "https://cdn.example.com/e1.m3u8")
        val rebuilt = SpiderPlaybackResolver.rebuildPlayUrl(
            vodPlayFrom = "flag1",
            vodPlayUrl = "第01课\$ep01",
            cache = cache,
        ) ?: error("应发生改写")
        assertEquals("第01课\$https://cdn.example.com/e1.m3u8", rebuilt)
    }

    @Test
    fun `重建 - 多组多集且直链组保持原样`() {
        val cache = mapOf(
            "flag1|ep01" to "https://cdn.example.com/e1.m3u8",
            "flag1|ep02" to "https://cdn.example.com/e2.m3u8",
        )
        val playUrl = "第01课\$ep01#第02课\$ep02#第03课\$ep03\$\$\$https://direct.example.com/live.m3u8"
        val rebuilt = SpiderPlaybackResolver.rebuildPlayUrl(
            vodPlayFrom = "flag1\$\$\$direct",
            vodPlayUrl = playUrl,
            cache = cache,
        ) ?: error("应发生改写")
        assertEquals(
            "第01课\$https://cdn.example.com/e1.m3u8#第02课\$https://cdn.example.com/e2.m3u8#第03课\$ep03" +
                "\$\$\$https://direct.example.com/live.m3u8",
            rebuilt,
        )
    }

    @Test
    fun `重建 - 缓存未命中保留占位符且不改写`() {
        val result = SpiderPlaybackResolver.rebuildPlayUrl(
            vodPlayFrom = "flag1",
            vodPlayUrl = "第01课\$ep01#第02课\$ep02",
            cache = emptyMap(),
        )
        assertNull(result)
    }

    @Test
    fun `重建 - 无标题裸占位符整段替换`() {
        val cache = mapOf("flag1|ep01" to "https://cdn.example.com/e1.m3u8")
        val rebuilt = SpiderPlaybackResolver.rebuildPlayUrl(
            vodPlayFrom = "flag1",
            vodPlayUrl = "ep01",
            cache = cache,
        ) ?: error("应发生改写")
        assertEquals("https://cdn.example.com/e1.m3u8", rebuilt)
    }

    @Test
    fun `重建 - flag 与组按下标对齐`() {
        // 两组各自 flag：第二组占位符的缓存键用第二组 flag，不能串组。
        val cache = mapOf(
            "flag1|ep01" to "https://one.example.com/e1.m3u8",
            "flag2|ep01" to "https://two.example.com/e1.m3u8",
        )
        val rebuilt = SpiderPlaybackResolver.rebuildPlayUrl(
            vodPlayFrom = "flag1\$\$\$flag2",
            vodPlayUrl = "ep01\$\$\$ep01",
            cache = cache,
        ) ?: error("应发生改写")
        assertEquals("https://one.example.com/e1.m3u8\$\$\$https://two.example.com/e1.m3u8", rebuilt)
    }

    // ── header / playUrl / 缓存条目（tvbox-play 包装）──────────────────────

    @org.junit.Before
    fun injectJvmBase64() {
        SpiderSourceCodec.base64Encode = JvmBase64::encode
        SpiderSourceCodec.base64Decode = JvmBase64::decode
    }

    @Test
    fun `header 解析 - 透传安全头并剔除 Host 等协议头`() {
        val raw = """{"url":"https://c.example/e.m3u8","parse":0,"header":{"User-Agent":"ua1","Referer":"r1","Cookie":"c1","Icy-MetaData":"1","Origin":"https://o.example","Host":"h.example","Content-Length":"10","Range":"bytes=0-1","X-Junk":"j"}}"""
        val result = parsePlayerContentJson(raw)!!
        assertEquals(
            mapOf(
                "User-Agent" to "ua1",
                "Referer" to "r1",
                "Cookie" to "c1",
                "Icy-MetaData" to "1",
                "Origin" to "https://o.example",
                "X-Junk" to "j",
            ),
            result.headers,
        )
    }

    @Test
    fun `header 解析 - 字符串内嵌 JSON 且 ua 键规范化`() {
        val raw = """{"url":"https://c.example/e.m3u8","header":"{\"ua\":\"UA-X\"}"}"""
        val result = parsePlayerContentJson(raw)!!
        assertEquals("UA-X", result.headers["User-Agent"])
    }

    @Test
    fun `header 解析 - 缺失时为空表`() {
        val result = parsePlayerContentJson("""{"url":"https://c.example/e.m3u8"}""")!!
        assertTrue(result.headers.isEmpty())
    }

    @Test
    fun `parse1 网页 url 允许返回 - 交给嗅探`() {
        val raw = """{"url":"https://jx.example/play?id=1","parse":1}"""
        val result = parsePlayerContentJson(raw)!!
        assertTrue(result.needsParse)
        assertEquals("https://jx.example/play?id=1", result.url)
    }

    @Test
    fun `parse0 且无 playUrl 的非直链拒绝`() {
        assertNull(parsePlayerContentJson("""{"url":"8ab12c","parse":0}"""))
    }

    @Test
    fun `playUrl 前缀字段透传`() {
        val raw = """{"url":"https://jx.example/play?id=1","parse":1,"playUrl":"https://parse.example/jx/"}"""
        val result = parsePlayerContentJson(raw)!!
        assertEquals("https://parse.example/jx/", result.playUrl)
        assertTrue(result.needsParse)
    }

    @Test
    fun `缓存条目 - 直链无 header 原样返回`() = kotlinx.coroutines.runBlocking {
        val entry = cacheEntryFor(SpiderPlayerContent(url = "https://c.example/e.m3u8", needsParse = false))
        assertEquals("https://c.example/e.m3u8", entry)
    }

    @Test
    fun `缓存条目 - 直链带 header 包装为 tvbox-play`() = kotlinx.coroutines.runBlocking {
        val entry = cacheEntryFor(
            SpiderPlayerContent(
                url = "https://c.example/e.m3u8",
                needsParse = false,
                headers = mapOf("Referer" to "https://page.example/"),
            ),
        )!!
        assertTrue(entry.startsWith(PlaybackPlayUrl.SCHEME))
        val decoded = PlaybackPlayUrl.decode(entry)!!
        assertEquals("https://c.example/e.m3u8", decoded.url)
        assertEquals(mapOf("Referer" to "https://page.example/"), decoded.headers)
    }

    @Test
    fun `缓存条目 - parse1 包装为嗅探目标`() = kotlinx.coroutines.runBlocking {
        val entry = cacheEntryFor(
            SpiderPlayerContent(url = "https://jx.example/play?id=1", needsParse = true),
        )!!
        val decoded = PlaybackPlayUrl.decode(entry)!!
        assertTrue(decoded.needsSniff)
        assertEquals("https://jx.example/play?id=1", decoded.url)
    }

    @Test
    fun `缓存条目 - 非前缀 playUrl 拼接嗅探地址`() = kotlinx.coroutines.runBlocking {
        val entry = cacheEntryFor(
            SpiderPlayerContent(
                url = "https://jx.example/play?id=1",
                needsParse = true,
                playUrl = "https://parse.example/jx/",
            ),
        )!!
        val decoded = PlaybackPlayUrl.decode(entry)!!
        assertTrue(decoded.needsSniff)
        assertEquals("https://parse.example/jx/https://jx.example/play?id=1", decoded.url)
    }

    // ── 哔哩哔哩 DASH / parse=1 媒体直链（生态兼容）─────────────────────────

    @Test
    fun `format 字段解析 - dash 与 header 字符串`() {
        val raw = """{"url":"http://127.0.0.1:8877/dash.mpd?do=bili&aid=1&cid=2&qn=80","format":"application/dash+xml","header":"{\"cookie\":\"SESSDATA=x\",\"User-Agent\":\"ua\",\"Referer\":\"https://www.bilibili.com\"}"}"""
        val result = parsePlayerContentJson(raw)!!
        assertEquals("http://127.0.0.1:8877/dash.mpd?do=bili&aid=1&cid=2&qn=80", result.url)
        assertEquals("application/dash+xml", result.format)
        assertFalse(result.needsParse)
        assertEquals("SESSDATA=x", result.headers["cookie"])
        assertEquals("ua", result.headers["User-Agent"])
    }

    @Test
    fun `normalizePlaybackFormat 归一化常见容器 MIME`() {
        assertEquals("application/dash+xml", normalizePlaybackFormat("application/dash+xml"))
        assertEquals("application/x-mpegURL", normalizePlaybackFormat("application/vnd.apple.mpegurl"))
        assertEquals("video/mp4", normalizePlaybackFormat("video/mp4"))
        assertEquals("", normalizePlaybackFormat("application/octet-stream"))
        assertEquals("", normalizePlaybackFormat(""))
    }

    @Test
    fun `looksLikeDirectMediaUrl 识别常见媒体扩展名`() {
        assertTrue(looksLikeDirectMediaUrl("https://cdn.example.com/a.mp3?x=1"))
        assertTrue(looksLikeDirectMediaUrl("https://cdn.example.com/live.m3u8"))
        assertTrue(looksLikeDirectMediaUrl("https://cdn.example.com/a.mp4"))
        assertFalse(looksLikeDirectMediaUrl("https://jx.example/play?id=1"))
        assertTrue(looksLikeDirectMediaUrl("http://127.0.0.1:8877/dash.mpd?do=bili"))
    }

    @Test
    fun `缓存条目 - dash 格式直链带 mime 包装且无扩展名不嗅探`() = kotlinx.coroutines.runBlocking {
        // 哔哩哔哩 Bili.playerContent 返回：format=application/dash+xml + header，url 为本地 MPD。
        val entry = cacheEntryFor(
            SpiderPlayerContent(
                url = "http://127.0.0.1:8877/dash?do=bili&aid=1&cid=2&qn=80",
                needsParse = false,
                headers = mapOf("cookie" to "SESSDATA=x", "User-Agent" to "ua", "Referer" to "https://www.bilibili.com"),
                format = "application/dash+xml",
            ),
        )!!
        val decoded = PlaybackPlayUrl.decode(entry)!!
        assertFalse(decoded.needsSniff)
        assertEquals("http://127.0.0.1:8877/dash?do=bili&aid=1&cid=2&qn=80", decoded.url)
        assertEquals("application/dash+xml", decoded.mime)
        assertEquals("SESSDATA=x", decoded.headers["cookie"])
    }

    @Test
    fun `缓存条目 - parse1 但 url 是媒体直链时不再送嗅探`() = kotlinx.coroutines.runBlocking {
        // 酷狗等生态返回 {"url":"https://.../x.mp3","parse":1}：URL 本身可播，嗅探必然失败。
        // 无 header/format 时 encode 不产生包装：直接返回原直链，播放器不会进入嗅探。
        val entry = cacheEntryFor(
            SpiderPlayerContent(url = "https://cdn.example.com/x.mp3", needsParse = true),
        )!!
        assertEquals("https://cdn.example.com/x.mp3", entry)
        assertEquals(false, PlaybackPlayUrl.isWrapped(entry))
    }

    @Test
    fun `去掉解析接口拼在媒体地址末尾的 qiaojino 标记`() {
        val raw = """{"url":"https://super.ffzy-online6.com/20261225/48922_b2eb0ba3/index.m3u8qiaojino","parse":0}"""
        assertEquals(
            "https://super.ffzy-online6.com/20261225/48922_b2eb0ba3/index.m3u8",
            parsePlayerContentJson(raw)?.url,
        )
        // 非媒体地址不误伤。
        assertEquals(
            "https://cdn.example.com/play/qiaojino",
            parsePlayerContentJson("https://cdn.example.com/play/qiaojino")?.url,
        )
    }
}
