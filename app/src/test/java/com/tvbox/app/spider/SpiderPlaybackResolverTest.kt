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
}
