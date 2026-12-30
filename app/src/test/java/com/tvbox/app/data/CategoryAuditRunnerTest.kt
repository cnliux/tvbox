package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.Category
import com.tvbox.app.spider.JvmBase64
import com.tvbox.app.spider.SpiderSource
import com.tvbox.app.spider.SpiderSourceCodec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CategoryAuditRunnerTest {

    @Before
    fun setUp() {
        SpiderSourceCodec.base64Encode = JvmBase64::encode
        SpiderSourceCodec.base64Decode = JvmBase64::decode
    }

    @Test
    fun shouldSkipKeepsLibvioWithCloudDriveExtButSkipsNonCollectionSites() {
        val libvio = ApiLine(
            id = "立播",
            name = "🌟立播┃不卡",
            baseUrls = listOf(
                SpiderSourceCodec.encode(
                    SpiderSource(
                        api = "csp_LibvioGuard",
                        siteKey = "立播",
                        ext = "{\"Cloud-drive\":\"tvfan/Cloud-drive.txt\",\"siteUrl\":\"https://www.libvio.pw/\"}",
                        jar = "",
                    ),
                ),
            ),
        )
        assertFalse(CategoryAuditRunner.shouldSkip(libvio))

        val coreNames = listOf(
            "片单┃ <Fix瓜子>", "♻️爱刷┃短视", "🦊粤迷┃港剧", "🐱韩迷┃外剧", "🌞光影┃不卡",
            "📔厂长┃不卡", "🌟立播┃不卡", "👀瓜子┃不卡", "🍄比特┃不卡", "🥜花生┃不卡",
            "🍓糯米┃秒播", "💮文采┃秒播", "🧀奶酪┃秒播", "🍊橘猫┃多线", "📺热播┃多线",
            "☁️风云┃多线", "🥝荐片┃多线", "🏝皮蛋┃多线", "🚌巴士┃动漫",
        )
        coreNames.forEach { name ->
            assertFalse("核心采集站不应被跳过: $name", CategoryAuditRunner.shouldSkip(line(name)))
        }

        val nonCollection = listOf(
            "🗂我的云盘┃配置", "👽玩偶哥哥┃4K弹幕", "🎮一直播┃直播", "🎙️易听┃音乐",
            "🎶明星┃MV", "🎧有声┃小说", "🚑急救┃教学", "📚儿童┃启蒙", "📚少儿┃教育",
            "📚小学┃课堂", "🛴手机┃推送", "🌶️抠抠┃搜搜", "🌈优汐┃搜搜", "⚽九五┃看球",
            "🏀多多┃回放", "请勿信视频中任何广告",
        )
        nonCollection.forEach { name ->
            assertTrue("非采集站应跳过: $name", CategoryAuditRunner.shouldSkip(line(name)))
        }
    }

    @Test
    fun orderedAuditCategoriesDropsPseudoAndPrefersExactMovie() {
        val categories = listOf(
            Category(id = 1, parentId = 0, name = "登陆配置"),
            Category(id = 2, parentId = 0, name = "豆瓣电影Top250"),
            Category(id = 3, parentId = 0, name = "电影"),
            Category(id = 4, parentId = 0, name = "短剧"),
            Category(id = 5, parentId = 0, name = "国产剧"),
        )
        val ordered = CategoryAuditRunner.orderedAuditCategories(categories)
        assertEquals(listOf("电影", "豆瓣电影Top250", "短剧", "国产剧"), ordered.map { it.name })
        assertTrue(ordered.none { CategoryAuditRunner.isPseudoCategory(it.name) })
    }

    @Test
    fun auditUsesExactMovieCategoryBeforeTop250() = runBlocking {
        val line = line("厂长")
        val requestedTypeIds = mutableListOf<Int?>()
        val api = fakeApi { action, _, typeId, _, _, ids ->
            if (action == "list") {
                MacCmsResponse(
                    categories = listOf(
                        CategoryDto(typeId = 2, typeName = "豆瓣电影Top250"),
                        CategoryDto(typeId = 3, typeName = "电影"),
                    ),
                )
            } else if (!ids.isNullOrBlank()) {
                MacCmsResponse(list = listOf(vod("100", "紫色大丽花")))
            } else {
                requestedTypeIds += typeId
                if (typeId == 3) MacCmsResponse(list = listOf(vod("100", "紫色大丽花")))
                else MacCmsResponse()
            }
        }
        val repo = repository(line, api)
        val outcome = CategoryAuditRunner.audit(repo, line, budgetMs = 5_000)
        assertTrue(outcome.ok)
        assertEquals("电影", outcome.category)
        assertEquals(listOf<Int?>(3), requestedTypeIds)
    }

    @Test
    fun auditTriesLaterContentCategoryWhenMovieAndCuratedListsAreEmpty() = runBlocking {
        val line = line("风云")
        val requestedTypeIds = mutableListOf<Int?>()
        val api = fakeApi { action, _, typeId, _, _, ids ->
            if (action == "list") {
                MacCmsResponse(
                    categories = listOf(
                        CategoryDto(typeId = 1, typeName = "登陆配置"),
                        CategoryDto(typeId = 2, typeName = "电影"),
                        CategoryDto(typeId = 3, typeName = "豆瓣电影Top250"),
                        CategoryDto(typeId = 4, typeName = "短剧"),
                    ),
                )
            } else if (!ids.isNullOrBlank()) {
                MacCmsResponse(list = listOf(vod("200", "短剧测试")))
            } else {
                requestedTypeIds += typeId
                if (typeId == 4) MacCmsResponse(list = listOf(vod("200", "短剧测试")))
                else MacCmsResponse()
            }
        }
        val repo = repository(line, api)
        val outcome = CategoryAuditRunner.audit(repo, line, budgetMs = 5_000)
        assertTrue(outcome.ok)
        assertEquals("短剧", outcome.category)
        assertEquals(listOf<Int?>(2, 3, 4), requestedTypeIds)
    }

    private fun line(name: String): ApiLine =
        ApiLine(id = name, name = name, baseUrls = listOf("https://example.test/api.php/provide/vod/"))

    private fun repository(line: ApiLine, api: MacCmsApi): DefaultMovieRepository =
        DefaultMovieRepository(
            apiFactory = { api },
            nowMs = { 1_000L },
        ).apply { updateCustomApiLines(listOf(line)) }

    private fun fakeApi(
        handler: suspend (
            action: String,
            page: Int?,
            typeId: Int?,
            keyword: String?,
            hours: Int?,
            ids: String?,
        ) -> MacCmsResponse,
    ): MacCmsApi = object : MacCmsApi {
        override suspend fun getVod(
            action: String,
            page: Int?,
            typeId: Int?,
            keyword: String?,
            hours: Int?,
            ids: String?,
            extend: Map<String, String>,
        ): MacCmsResponse = handler(action, page, typeId, keyword, hours, ids)
    }

    private fun vod(id: String, name: String): VodDto = VodDto(
        vodId = id,
        vodName = name,
        vodYear = "2026",
        typeName = "剧情",
        vodPlayFrom = "m3u8",
        vodPlayUrl = "第1集\$https://example.test/$id.m3u8",
    )
}
