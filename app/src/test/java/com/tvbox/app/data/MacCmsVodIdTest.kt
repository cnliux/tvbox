package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.spider.JvmBase64
import com.tvbox.app.spider.PlaybackPlayUrl
import com.tvbox.app.spider.SpiderSourceCodec
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `vod_id` 兼容性：数字、数字字符串、URL 字符串都不能让整包解析失败；
 * 字符串 ID 的详情请求必须能还原原始值（对齐 FongMi `Vod.id` 的 String 语义）。
 */
class MacCmsVodIdTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val line = ApiLine(id = "custom_test", name = "测试源", baseUrls = listOf("https://example.com/api.php/provide/vod/"))

    @Before
    fun injectJvmBase64() {
        // PlaybackPlayUrl 的嗅探包装依赖 base64；JVM 单测用纯 Kotlin 实现替换 Android 实现。
        SpiderSourceCodec.base64Encode = JvmBase64::encode
        SpiderSourceCodec.base64Decode = JvmBase64::decode
    }

    @Test
    fun parseFlagWrapsWebPlayUrlAsSniffTarget() {
        val raw = """
            {
              "parse": 1,
              "list": [{
                "vod_id": 1,
                "vod_name": "需要解析",
                "vod_play_from": "web",
                "vod_play_url": "第01集${'$'}https://example.com/play/1.html"
              }]
            }
        """.trimIndent()
        val movie = json.decodeFromString<MacCmsResponse>(raw).toPagedMovies(line).movies.single()
        val url = movie.playSources.single().episodes.single().url

        assertTrue(url.startsWith(PlaybackPlayUrl.SCHEME))
        val wrapped = PlaybackPlayUrl.decode(url)
        assertEquals("https://example.com/play/1.html", wrapped?.url)
        assertEquals(true, wrapped?.needsSniff)
    }

    @Test
    fun rawVodIdStoreSeparatesLineAndRawIdWithDelimiters() {
        RawVodIdStore.clear()
        val first = RawVodIdStore.surrogate("a|b", "c")
        val second = RawVodIdStore.surrogate("a", "b|c")
        assertEquals("c", RawVodIdStore.resolve("a|b", first))
        assertEquals("b|c", RawVodIdStore.resolve("a", second))
        RawVodIdStore.clear()
    }

    @Test
    fun spiderPlaceholderIsMarkedForOnDemandPlayerContent() {
        val spiderUrl = com.tvbox.app.spider.SpiderSourceCodec.encodeWith(
            com.tvbox.app.spider.SpiderSource(
                api = "csp_Test",
                siteKey = "test",
                ext = "",
                jar = "https://example.com/test.jar",
            ),
            JvmBase64::encode,
        )
        val spiderLine = line.copy(id = "spider_test", baseUrls = listOf(spiderUrl))
        val raw = """
            {
              "list": [{
                "vod_id": 1,
                "vod_name": "占位 id",
                "vod_play_from": "免费分享",
                "vod_play_url": "第01集${'$'}dm9kX2RfaWQ9MTY0MDg2"
              }]
            }
        """.trimIndent()
        val movie = json.decodeFromString<MacCmsResponse>(raw).toPagedMovies(spiderLine).movies.single()
        val wrapped = PlaybackPlayUrl.decode(movie.playSources.single().episodes.single().url)!!

        assertEquals("dm9kX2RfaWQ9MTY0MDg2", wrapped.url)
        assertEquals("免费分享", wrapped.flag)
        assertEquals("spider_test", wrapped.lineId)
        assertTrue(wrapped.needsPlayerContent)
    }

    @Test
    fun siteHeaderIsAttachedToPlaybackUrl() {
        val headerLine = line.copy(headers = mapOf("Referer" to "https://example.com/"))
        val raw = """
            {
              "list": [{
                "vod_id": 1,
                "vod_name": "防盗链",
                "vod_play_from": "m3u8",
                "vod_play_url": "第01集${'$'}https://cdn.example.com/1.m3u8"
              }]
            }
        """.trimIndent()
        val movie = json.decodeFromString<MacCmsResponse>(raw).toPagedMovies(headerLine).movies.single()
        val wrapped = PlaybackPlayUrl.decode(movie.playSources.single().episodes.single().url)

        assertEquals("https://cdn.example.com/1.m3u8", wrapped?.url)
        assertEquals(mapOf("Referer" to "https://example.com/"), wrapped?.headers)
    }

    @Test
    fun directMediaUrlIsNotWrappedEvenWhenParseFlagSet() {
        val raw = """
            {
              "parse": 1,
              "list": [{
                "vod_id": 1,
                "vod_name": "直链",
                "vod_play_from": "m3u8",
                "vod_play_url": "第01集${'$'}https://example.com/1.m3u8"
              }]
            }
        """.trimIndent()
        val movie = json.decodeFromString<MacCmsResponse>(raw).toPagedMovies(line).movies.single()
        assertEquals("https://example.com/1.m3u8", movie.playSources.single().episodes.single().url)
    }

    @Test
    fun parsesNumericAndStringVodIdsWithoutFailingWholeResponse() {
        val raw = """
            {
              "class": [{"type_id": "1", "type_pid": "0", "type_name": "电影"}],
              "list": [
                {"vod_id": 123, "type_id": "1", "vod_name": "数字ID"},
                {"vod_id": "456", "type_id": "1", "vod_name": "数字字符串ID"},
                {"vod_id": "https://pan.quark.cn/s/abc", "type_id": "1", "vod_name": "URL ID"}
              ]
            }
        """.trimIndent()
        val response = json.decodeFromString<MacCmsResponse>(raw)
        val movies = response.list.mapNotNull { it.toDomainOrNull(line) }

        assertEquals(3, movies.size)
        assertEquals(123, movies[0].id)
        assertEquals(456, movies[1].id)
        assertTrue(movies[2].id > 0)
        assertEquals("URL ID", movies[2].name)
        assertEquals(
            "https://pan.quark.cn/s/abc",
            RawVodIdStore.resolve(line.id, movies[2].id),
        )
    }

    @Test
    fun nullTypePidBecomesRootCategory() {
        val raw = """{"class":[{"type_id":1,"type_pid":null,"type_name":"电影"}]}"""
        val response = json.decodeFromString<MacCmsResponse>(raw)
        val category = response.categoriesOrDerived().single()
        assertEquals(1, category.id)
        assertEquals(0, category.parentId)
        assertEquals("电影", category.name)
    }

    @Test
    fun categoriesDerivedFromVodListWhenClassMissing() {
        val raw = """{"list":[{"vod_id":1,"type_id":2,"type_name":"电视剧","vod_name":"片"}]}"""
        val response = json.decodeFromString<MacCmsResponse>(raw)
        val category = response.categoriesOrDerived().single()
        assertEquals(2, category.id)
        assertEquals("电视剧", category.name)
    }

    @Test
    fun stringVodIdProxyIsStableWithinSession() {
        val raw = """{"list":[{"vod_id":"https://pan.quark.cn/s/abc","vod_name":"同一条"}]}"""
        val first = json.decodeFromString<MacCmsResponse>(raw).list.single().toDomainOrNull(line)
        val second = json.decodeFromString<MacCmsResponse>(raw).list.single().toDomainOrNull(line)
        assertEquals(first?.id, second?.id)
    }

    @Test
    fun numericVodIdHasNoRawMapping() {
        val raw = """{"list":[{"vod_id":789,"vod_name":"数字"}]}"""
        val movie = json.decodeFromString<MacCmsResponse>(raw).list.single().toDomainOrNull(line)
        assertEquals(789, movie?.id)
        assertEquals(null, RawVodIdStore.resolve(line.id, 789))
    }
}
