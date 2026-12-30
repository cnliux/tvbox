package com.tvbox.app.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacCmsApiSearchFallbackTest {
    private val endpoint = "https://example.test/api.php/provide/vod/".toHttpUrlOrNull()!!

    @Test
    fun searchKeywordParametersFallbackInOrder() {
        assertEquals(listOf("wd", "search", "key"), SEARCH_KEYWORD_PARAMS)
    }

    @Test
    fun buildsKeywordQueryWithRequestedParameterName() {
        val wdUrl = endpoint.newBuilder()
            .appendMacCmsVodQuery(
                action = "videolist",
                page = 1,
                typeId = null,
                keyword = "庆余年",
                keywordParam = "wd",
                hours = null,
                ids = null,
                extend = emptyMap(),
            )
            .build()
        val searchUrl = endpoint.newBuilder()
            .appendMacCmsVodQuery(
                action = "videolist",
                page = 1,
                typeId = null,
                keyword = "庆余年",
                keywordParam = "search",
                hours = null,
                ids = null,
                extend = emptyMap(),
            )
            .build()
        val keyUrl = endpoint.newBuilder()
            .appendMacCmsVodQuery(
                action = "videolist",
                page = 1,
                typeId = null,
                keyword = "庆余年",
                keywordParam = "key",
                hours = null,
                ids = null,
                extend = emptyMap(),
            )
            .build()

        assertEquals("庆余年", wdUrl.queryParameter("wd"))
        assertEquals(null, wdUrl.queryParameter("search"))
        assertEquals("庆余年", searchUrl.queryParameter("search"))
        assertEquals(null, searchUrl.queryParameter("wd"))
        assertEquals("庆余年", keyUrl.queryParameter("key"))
        assertEquals("videolist", keyUrl.queryParameter("ac"))
        assertEquals("1", keyUrl.queryParameter("pg"))
    }

    @Test
    fun omitsKeywordAndBlankParameters() {
        val url = endpoint.newBuilder()
            .appendMacCmsVodQuery(
                action = "list",
                page = null,
                typeId = 7,
                keyword = " ",
                keywordParam = "search",
                hours = null,
                ids = null,
                extend = mapOf("class" to "7", "area" to "大陆"),
            )
            .build()

        assertEquals("list", url.queryParameter("ac"))
        assertEquals("7", url.queryParameter("t"))
        assertEquals(null, url.queryParameter("wd"))
        assertEquals(null, url.queryParameter("search"))
        assertEquals("7+大陆", url.queryParameter("f"))
    }

    @Test
    fun treatsOnlyCodeOneAsUsableSearchResponse() {
        assertTrue(isUsableSearchResponse(MacCmsResponse(code = 1)))
        assertFalse(isUsableSearchResponse(MacCmsResponse(code = 0)))
        assertFalse(isUsableSearchResponse(MacCmsResponse(code = 1002, msg = "Current API forbids keyword search.")))
    }
}
