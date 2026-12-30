package com.tvbox.app.domain

import com.tvbox.app.data.MacCmsResponse
import com.tvbox.app.data.parseAppUpdateManifest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackParserTest {
    private val testLine = ApiLine(
        id = "test",
        name = "测试线路",
        baseUrls = listOf("https://example.test/api.php/provide/vod/"),
    )

    private val legacyQuantumLine = testLine.copy(
        baseUrls = listOf("https://cj.lziapi.com/api.php/provide/vod/"),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun parsesMultipleSourcesAndEpisodes() {
        val sources = parsePlaySources(
            playFrom = "rym3u8\$\$\$ruyi",
            playUrl = "第01集\$https://a.test/1.m3u8#第02集\$https://a.test/2.m3u8\$\$\$云播\$https://b.test/play",
        )

        assertEquals(2, sources.size)
        assertEquals("rym3u8", sources[0].name)
        assertEquals("第02集", sources[0].episodes[1].title)
        assertEquals("https://a.test/2.m3u8", sources[0].episodes[1].url)
        assertEquals("ruyi", sources[1].name)
        assertEquals("https://b.test/play", sources[1].episodes.single().url)
    }

    @Test
    fun acceptsEpisodeUrlWithoutDollarDelimiter() {
        val sources = parsePlaySources(
            playFrom = "single",
            playUrl = "https://a.test/movie.m3u8",
        )

        assertEquals("播放", sources.single().episodes.single().title)
        assertEquals("https://a.test/movie.m3u8", sources.single().episodes.single().url)
    }

    @Test
    fun ignoresEmptyPlaybackData() {
        val sources = parsePlaySources(playFrom = "", playUrl = "")
        assertTrue(sources.isEmpty())
    }

    @Test
    fun cleansHtmlAndCommonEntities() {
        val cleaned = cleanHtml("<p>你好&nbsp;<b>TVBox</b>&amp;电影</p>")
        assertEquals("你好 TVBox &电影", cleaned)
    }

    @Test
    fun groupsUngroupedLinesUnderDefaultNameAndMergesGroupedChannels() {
        val channels = parseLiveChannels(
            """
            CCTV9,http://legacy.test/ungrouped
            央视卫视,#genre#
            CCTV1,http://video.test/1/index.m3u8
            CCTV1,https://video.test/2/index.m3u8${'$'}LR•IPV4•29『线路2』${'$'}LR•IPV4•29『线路2』
            CCTV1,https://video.test/2/index.m3u8${'$'}LR•IPV4•29『线路2』
            少儿动画,#genre#
            CCTV1,http://video.test/kid/index.m3u8${'$'}LR•IPV4•29『线路1』
            """.trimIndent(),
        )

        assertEquals(3, channels.size)
        assertEquals(1, channels[0].number)
        assertEquals("电视直播", channels[0].groupName)
        assertEquals("CCTV9", channels[0].name)
        assertEquals("http://legacy.test/ungrouped", channels[0].lines.single().url)
        assertEquals(2, channels[1].number)
        assertEquals("央视卫视", channels[1].groupName)
        assertEquals("CCTV1", channels[1].name)
        assertEquals(2, channels[1].lines.size)
        assertEquals("http://video.test/1/index.m3u8", channels[1].lines[0].url)
        assertEquals("https://video.test/2/index.m3u8", channels[1].lines[1].url)
        // 线路元数据 `LR•IPV4•29『线路2』` 归一化为可辨的短名，而不是原样保留。
        assertEquals("线路2", channels[1].lines[1].name)
        assertEquals("少儿动画", channels[2].groupName)
        assertEquals("http://video.test/kid/index.m3u8", channels[2].lines.single().url)
    }

    @Test
    fun parsesAvailableAppUpdate() {
        val update = parseAppUpdateManifest(
            raw = """
            {
              "versionCode": 20000,
              "versionName": "1.0.0",
              "apkUrl": "https://github.com/cnliux/tvbox/releases/download/v1.0.0/juhe-video-v1.0.0.apk",
              "apkSha256": "abc123",
              "apkSize": 4454653,
              "force": false,
              "changelog": ["新增 OTA 更新", "优化首页焦点"]
            }
            """.trimIndent(),
            currentVersionCode = 19999,
        )

        assertNotNull(update)
        val parsedUpdate = update!!
        assertEquals(20000, parsedUpdate.versionCode)
        assertEquals("1.0.0", parsedUpdate.versionName)
        assertEquals("https://github.com/cnliux/tvbox/releases/download/v1.0.0/juhe-video-v1.0.0.apk", parsedUpdate.apkUrl)
        assertEquals("abc123", parsedUpdate.apkSha256)
        assertEquals(4454653, parsedUpdate.apkSize)
        assertEquals(listOf("新增 OTA 更新", "优化首页焦点"), parsedUpdate.changelog)
    }

    @Test
    fun ignoresCurrentAppUpdateVersion() {
        val update = parseAppUpdateManifest(
            raw = """
            {
              "versionCode": 20000,
              "versionName": "1.0.0",
              "apkUrl": "https://github.com/cnliux/tvbox/releases/download/v1.0.0/juhe-video-v1.0.0.apk"
            }
            """.trimIndent(),
            currentVersionCode = 20000,
        )

        assertNull(update)
    }

    @Test
    fun parsesAppUpdateManifestWithUtf8Bom() {
        val update = parseAppUpdateManifest(
            raw = "\uFEFF" + """
            {
              "versionCode": 20001,
              "versionName": "1.0.1",
              "apkUrl": "https://github.com/cnliux/tvbox/releases/download/v1.0.1/juhe-video-v1.0.1.apk"
            }
            """.trimIndent(),
            currentVersionCode = 20000,
        )

        assertNotNull(update)
        assertEquals(20001, update!!.versionCode)
    }

    @Test
    fun decodesMacCmsResponse() {
        val response = json.decodeFromString<MacCmsResponse>(
            """
            {
              "code": 1,
              "msg": "数据列表",
              "page": "1",
              "pagecount": "2",
              "total": 1,
              "class": [{"type_id": 1, "type_name": "电影片"}],
              "list": [{
                "vod_id": 12345,
                "vod_name": "测试影片",
                "type_id": 1,
                "type_name": "电影片",
                "vod_pic": "https://img.test/1.jpg",
                "vod_year": "2026",
                "vod_content": "<p>简介</p>",
                "vod_play_from": "rym3u8",
                "vod_play_url": "HD${'$'}https://video.test/index.m3u8"
              }]
            }
            """.trimIndent(),
        )

        val page = response.toPagedMovies(testLine)
        val movie = page.movies.singleOrNull()
        assertNotNull(movie)
        assertEquals(1, page.categories.size)
        val decodedMovie = movie!!
        assertEquals("test", decodedMovie.apiLineId)
        assertEquals("测试线路", decodedMovie.apiLineName)
        assertEquals("测试影片", decodedMovie.name)
        assertEquals("简介", decodedMovie.description)
        assertEquals("https://video.test/index.m3u8", decodedMovie.playSources.single().episodes.single().url)
    }

    @Test
    fun filtersBlockedCategoriesAndMovies() {
        val response = json.decodeFromString<MacCmsResponse>(
            """
            {
              "code": 1,
              "class": [
                {"type_id": 1, "type_pid": 0, "type_name": "电影片"},
                {"type_id": 7, "type_pid": 1, "type_name": "喜剧片"},
                {"type_id": 2, "type_pid": 1, "type_name": "伦理片"},
                {"type_id": 8, "type_pid": 2, "type_name": "其他影片"},
                {"type_id": 3, "type_pid": 0, "type_name": "电影解说"},
                {"type_id": 41, "type_pid": 0, "type_name": "演员"},
                {"type_id": 42, "type_pid": 0, "type_name": "新闻资讯"},
                {"type_id": 43, "type_pid": 42, "type_name": "电影资讯"},
                {"type_id": 44, "type_pid": 42, "type_name": "娱乐新闻"}
              ],
              "list": [
                {
                  "vod_id": 1,
                  "vod_name": "正常电影",
                  "type_id": 1,
                  "type_name": "电影片",
                  "vod_play_from": "rym3u8",
                  "vod_play_url": "HD${'$'}https://video.test/ok.m3u8"
                },
                {
                  "vod_id": 2,
                  "vod_name": "伦理故事",
                  "type_id": 2,
                  "type_name": "伦理片",
                  "vod_play_from": "rym3u8",
                  "vod_play_url": "HD${'$'}https://video.test/blocked.m3u8"
                },
                {
                  "vod_id": 3,
                  "vod_name": "热门电影解说",
                  "type_id": 3,
                  "type_name": "电影解说",
                  "vod_play_from": "rym3u8",
                  "vod_play_url": "HD${'$'}https://video.test/commentary.m3u8"
                },
                {
                  "vod_id": 4,
                  "vod_name": "未标注类型的资源",
                  "type_id": 8,
                  "type_name": "",
                  "vod_play_from": "rym3u8",
                  "vod_play_url": "HD${'$'}https://video.test/child.m3u8"
                }
              ]
            }
            """.trimIndent(),
        )

        val page = response.toPagedMovies(legacyQuantumLine)

        assertEquals(listOf("电影片", "喜剧片"), page.categories.map { it.name })
        assertEquals(listOf(0, 1), page.categories.map { it.parentId })
        assertEquals(listOf("正常电影"), page.movies.map { it.name })
    }

    @Test
    fun genericSourceKeepsCategory44AndInfersParents() {
        val response = json.decodeFromString<MacCmsResponse>(
            """
            {
              "code": 1,
              "class": [
                {"type_id": 1, "type_pid": 0, "type_name": "电影"},
                {"type_id": 4, "type_pid": 0, "type_name": "动漫"},
                {"type_id": 44, "type_pid": 0, "type_name": "港台动漫"},
                {"type_id": 45, "type_pid": 0, "type_name": "海外动漫"}
              ],
              "list": []
            }
            """.trimIndent(),
        )

        val page = response.toPagedMovies(testLine)

        assertEquals(listOf("电影", "动漫", "港台动漫", "海外动漫"), page.categories.map { it.name })
        assertEquals(listOf(0, 0, 4, 4), page.categories.map { it.parentId })
    }

    @Test
    fun calculatesHistoryProgressPercent() {
        val item = WatchHistoryItem(
            movieId = 1,
            movieName = "测试",
            posterUrl = "",
            typeName = "电影",
            remarks = "",
            sourceIndex = 0,
            sourceName = "rym3u8",
            episodeIndex = 0,
            episodeTitle = "第01集",
            episodeUrl = "https://video.test/index.m3u8",
            positionMs = 30_000,
            durationMs = 120_000,
            updatedAtEpochMs = 1,
        )

        assertEquals(25, item.progressPercent)
    }

    @Test
    fun `播放地址截断请求头后缀`() {
        assertEquals(
            "https://setup.ffzy-ting.com/20261220/49081_f1282bc2/index.m3u8",
            stripHeaderSuffix("https://setup.ffzy-ting.com/20261220/49081_f1282bc2/index.m3u8@ff"),
        )
        assertEquals(
            "https://a.com/x.m3u8",
            stripHeaderSuffix("https://a.com/x.m3u8@User-Agent=Mozilla/5.0"),
        )
    }

    @Test
    fun `带账号密码的地址不被截断`() {
        assertEquals(
            "https://user:pass@host/x.m3u8",
            stripHeaderSuffix("https://user:pass@host/x.m3u8"),
        )
    }

    @Test
    fun `查询参数与片段里的@不被截断`() {
        assertEquals(
            "https://a.com/x.m3u8?token=a@b",
            stripHeaderSuffix("https://a.com/x.m3u8?token=a@b"),
        )
        assertEquals(
            "https://a.com/x.m3u8#frag@b",
            stripHeaderSuffix("https://a.com/x.m3u8#frag@b"),
        )
    }
}
