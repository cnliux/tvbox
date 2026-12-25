package com.tvbox.app.spider

import com.tvbox.app.data.MacCmsResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * spider 响应外壳归一化：`*Amns` 壳 jar 的 detailContent 会直接返回数组或单个 vod 对象，
 * 只认 `{list:[...]}` 会把这些站点判成「主线路获取失败」。
 */
class SpiderPayloadNormalizeTest {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    @Test
    fun `数组响应包成 list`() {
        val raw = """[{"vod_id":"1","vod_name":"甲","vod_play_url":"第1集${'$'}https://c.example/1.m3u8"}]"""
        val wrapped = normalizeSpiderPayload(raw)
        val parsed = json.decodeFromString(MacCmsResponse.serializer(), wrapped)
        assertEquals(1, parsed.list.size)
        assertEquals("甲", parsed.list.single().vodName)
    }

    @Test
    fun `单个 vod 对象包成 list`() {
        val raw = """{"vod_id":"7","vod_name":"乙","vod_play_url":"第1集${'$'}https://c.example/2.m3u8"}"""
        val wrapped = normalizeSpiderPayload(raw)
        val parsed = json.decodeFromString(MacCmsResponse.serializer(), wrapped)
        assertEquals("乙", parsed.list.single().vodName)
    }

    @Test
    fun `标准 MacCMS 响应原样保留`() {
        val raw = """{"code":1,"list":[{"vod_id":"1","vod_name":"甲"}],"class":[{"type_id":1,"type_name":"电影"}]}"""
        assertEquals(raw, normalizeSpiderPayload(raw))
        val parsed = json.decodeFromString(MacCmsResponse.serializer(), normalizeSpiderPayload(raw))
        assertEquals(1, parsed.categories.size)
    }

    @Test
    fun `非 JSON 与空串原样返回`() {
        assertEquals("not json", normalizeSpiderPayload("not json"))
        assertEquals("", normalizeSpiderPayload("  "))
        assertTrue(normalizeSpiderPayload("{broken").startsWith("{"))
    }
}
