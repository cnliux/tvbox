package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MovieRepositoryTest {
    @Test
    fun resumeOnlyRequestsOriginalSourceWithoutWaitingForSlowAlternatives() = runBlocking {
        val primary = line("primary")
        val backup = line("backup")
        var backupRequests = 0
        val repo = repository(listOf(primary, backup), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                response(vod(1, "续播测试", sourceName = "m3u8", episodeUrl = "https://primary.test/play.m3u8"))
            },
            backup.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                backupRequests++
                delay(60_000)
                response()
            },
        ))
        val movie = withTimeout(1_500) { repo.getResumeDetail("primary", 1) }
        assertEquals("续播测试", movie?.name)
        assertEquals(0, backupRequests)
    }

    @Test
    fun slowAlternativeTimeoutDoesNotCancelSuccessfulPrimaryDetail() = runBlocking {
        val primary = line("primary")
        val backup = line("backup")
        val repo = repository(listOf(primary, backup), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                response(vod(1, "慢源测试", sourceName = "m3u8", episodeUrl = "https://primary.test/play.m3u8"))
            },
            backup.baseUrls.single() to fakeApi { _, _, _, _, _, _ -> delay(60_000); response() },
        ))
        val updates = withTimeout(7_000) { repo.getDetailProgressively("primary", 1).toList() }
        assertEquals(2, updates.last().completedSources)
        assertEquals("慢源测试", updates.last().movie.name)
        assertEquals(1, updates.last().movie.playSources.size)
    }

    @Test
    fun callerCancellationStillCancelsSourceWork() = runBlocking {
        val primary = line("primary")
        val repo = repository(listOf(primary), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ -> delay(60_000); response() },
        ))
        var cancelled = false
        try { withTimeout(50) { repo.getResumeDetail("primary", 1) } }
        catch (_: CancellationException) { cancelled = true }
        assertTrue(cancelled)
    }

    @Test
    fun progressiveSearchDeduplicatesMoviesAndKeepsPrimarySourceFirst() = runBlocking {
        val primary = line("primary")
        val backup = line("backup")
        val slow = line("slow")
        val repository = repository(
            lines = listOf(primary, backup, slow),
            apiByBaseUrl = mapOf(
                primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                    response(
                        vod(id = 1, name = "同名影片", year = "2026"),
                        vod(id = 2, name = "主来源独有", year = "2026"),
                    )
                },
                backup.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                    response(
                        vod(id = 3, name = "同名影片", year = "2026"),
                        vod(id = 4, name = "备用来源独有", year = "2025"),
                    )
                },
                slow.baseUrls.single() to fakeApi { _, _, _, _, _, _ -> response() },
            ),
        )

        val updates = repository.searchProgressively("primary", page = 1, keyword = "影片", sourceLines = null).toList()
        val finalUpdate = updates.last()

        assertEquals(3, finalUpdate.completedSources)
        assertEquals(3, finalUpdate.totalSources)
        assertEquals(3, finalUpdate.movies.size)
        assertEquals("primary", finalUpdate.movies.first().apiLineId)
        assertEquals(
            setOf("同名影片", "主来源独有", "备用来源独有"),
            finalUpdate.movies.map { it.name }.toSet(),
        )
    }

    @Test
    fun repeatedMovieRequestUsesMemoryCache() = runBlocking {
        val primary = line("primary")
        var requestCount = 0
        val repository = repository(
            lines = listOf(primary),
            apiByBaseUrl = mapOf(
                primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                    requestCount += 1
                    response(vod(id = 1, name = "缓存影片"))
                },
            ),
        )

        repository.getMovies("primary", page = 1, keyword = "缓存影片")
        repository.getMovies("primary", page = 1, keyword = "缓存影片")

        assertEquals(1, requestCount)
    }

    @Test
    fun repeatedCategoryRequestUsesMemoryCache() = runBlocking {
        val primary = line("primary")
        var requestCount = 0
        val repository = repository(
            lines = listOf(primary),
            apiByBaseUrl = mapOf(
                primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                    requestCount += 1
                    response()
                },
            ),
        )

        repository.getCategories("primary")
        repository.getCategories("primary")

        assertEquals(1, requestCount)
    }

    @Test
    fun progressiveSearchLimitsConcurrentSourceRequestsToCap() = runBlocking {
        val activeRequests = AtomicInteger(0)
        val maximumConcurrentRequests = AtomicInteger(0)
        val lines = (1..9).map { line("source-$it") }
        val apiByBaseUrl = lines.associate { line ->
            line.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                val active = activeRequests.incrementAndGet()
                maximumConcurrentRequests.updateAndGet { current -> maxOf(current, active) }
                try {
                    delay(40)
                    response()
                } finally {
                    activeRequests.decrementAndGet()
                }
            }
        }
        val repository = repository(lines, apiByBaseUrl)

        repository.searchProgressively("source-1", page = 1, keyword = "并发", sourceLines = null).toList()

        // 默认并发上限为 12（QuantitySettings.MaxParallelSourceRequests 已拉满），
        // 这里 9 个源应全部扇出并发，所以上限是「源数量」而不再是 6。
        // 下限 > 1 证明确实在多个源之间并发，而非退化为串行。
        assertTrue(maximumConcurrentRequests.get() in 2..9)
    }

    @Test
    fun progressiveDetailEmitsPrimaryBeforeAlternativeSourcesFinish() = runBlocking {
        val primary = line("primary")
        val backup = line("backup")
        val extra = line("extra")
        val repository = repository(
            lines = listOf(primary, backup, extra),
            apiByBaseUrl = mapOf(
                primary.baseUrls.single() to fakeApi { _, _, _, _, _, ids ->
                    if (ids == "1") {
                        response(vod(id = 1, name = "测试电影", sourceName = "m3u8", episodeUrl = "https://primary.test/1.m3u8"))
                    } else {
                        response()
                    }
                },
                backup.baseUrls.single() to fakeApi { _, _, _, keyword, _, ids ->
                    when {
                        ids == "2" -> response(vod(id = 2, name = "测试电影", sourceName = "m3u8", episodeUrl = "https://backup.test/1.m3u8"))
                        keyword == "测试电影" -> response(vod(id = 2, name = "测试电影"))
                        else -> response()
                    }
                },
                extra.baseUrls.single() to fakeApi { _, _, _, keyword, _, ids ->
                    when {
                        ids == "3" -> response(vod(id = 3, name = "测试电影", sourceName = "m3u8", episodeUrl = "https://extra.test/1.m3u8"))
                        keyword == "测试电影" -> response(vod(id = 3, name = "测试电影"))
                        else -> response()
                    }
                },
            ),
        )

        val updates = repository.getDetailProgressively("primary", id = 1).toList()

        assertEquals(1, updates.first().movie.playSources.size)
        assertEquals(1, updates.first().completedSources)
        assertEquals(3, updates.last().completedSources)
        assertEquals(listOf("primary", "backup", "extra"), updates.last().movie.playSources.map { it.lineId })
    }

    @Test
    fun progressiveSearchKeepsOtherSourcesWhenOneThrows() = runBlocking {
        val primary = line("primary")
        val broken = line("broken")
        val repository = repository(listOf(primary, broken), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                response(vod(1, "可用源影片"))
            },
            broken.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                throw java.io.IOException("simulated source failure")
            },
        ))

        val updates = repository.searchProgressively("primary", page = 1, keyword = "影片", sourceLines = null).toList()
        val finalUpdate = updates.last()

        assertEquals(2, finalUpdate.completedSources)
        assertEquals(2, finalUpdate.totalSources)
        assertEquals(listOf("可用源影片"), finalUpdate.movies.map { it.name })
    }

    @Test
    fun progressiveSearchCancellationReachesFanOutTasks() = runBlocking {
        val released = AtomicInteger(0)
        val primary = line("primary")
        val repository = repository(listOf(primary), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                try {
                    delay(60_000)
                    response()
                } finally {
                    released.incrementAndGet()
                }
            },
        ))

        var cancelled = false
        try {
            withTimeout(80) { repository.searchProgressively("primary", page = 1, keyword = "取消", sourceLines = null).toList() }
        } catch (_: CancellationException) {
            cancelled = true
        }
        delay(30)

        assertTrue(cancelled)
        assertEquals(1, released.get())
    }

    @Test
    fun probeLatestEpisodeCountUsesFastestSourceNotBlockedBySlowPrimary() = runBlocking {
        val primary = line("primary")
        val backup = line("backup")
        val repo = repository(listOf(primary, backup), mapOf(
            // 原记录源（primary）很慢/挂了：直接按 id 取详情迟迟不返回。
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ -> delay(60_000); response() },
            // 备用源按片名匹配能秒回 10 集。
            backup.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                response(multiEpisodeVod(id = 1, name = "更新检查", episodes = 10))
            },
        ))
        // 若依赖主源，会等满超时甚至失败；这里应通过最快响应的备用源拿到 10。
        val latest = withTimeout(2_500) { repo.probeLatestEpisodeCount("primary", 1, "更新检查") }
        assertEquals(10, latest)
    }

    @Test
    fun probeLatestEpisodeCountReturnsZeroWhenAllSourcesUnknown() = runBlocking {
        val primary = line("primary")
        val repo = repository(listOf(primary), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                response(multiEpisodeVod(id = 1, name = "无关片名", episodes = 0))
            },
        ))
        val latest = withTimeout(2_500) { repo.probeLatestEpisodeCount("primary", 1, "无关片名") }
        assertEquals(0, latest)
    }

    @Test
    fun probeLatestEpisodeCountCancellationReachesInflightSourceTasks() = runBlocking {
        // 锁定取消传播：调用方取消（新检查/ViewModel 销毁）时，探测在途的源任务必须被中断释放，
        // 不能让已取消的检查继续在后台跑满 DETAIL_SOURCE_TIMEOUT_MS。
        val released = AtomicInteger(0)
        val primary = line("primary")
        val repo = repository(listOf(primary), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                try {
                    delay(60_000)
                    response()
                } finally {
                    released.incrementAndGet()
                }
            },
        ))

        var cancelled = false
        try {
            withTimeout(80) { repo.probeLatestEpisodeCount("primary", 1, "取消") }
        } catch (_: CancellationException) {
            cancelled = true
        }
        // 源任务在 IO 线程被中断，稍等 finally 记账。
        delay(30)

        assertTrue(cancelled)
        assertEquals(1, released.get())
    }

    /**
     * PE-5：多镜像线路首镜像挂起时，超时预算已下沉到每个 baseUrl——
     * 首镜像只吃掉均分的一份（sourceTimeoutMs/2），其余镜像仍能在调用方预算内被尝试。
     */
    @Test
    fun firstMirrorHangingStillFallsThroughToSecondMirror() = runBlocking {
        val dual = ApiLine(
            id = "dual",
            name = "dual",
            baseUrls = listOf(
                "https://m1.test/api.php/provide/vod/",
                "https://m2.test/api.php/provide/vod/",
            ),
        )
        val repo = repository(listOf(dual), mapOf(
            "https://m1.test/api.php/provide/vod/" to fakeApi { _, _, _, _, _, _ ->
                delay(60_000)
                response()
            },
            "https://m2.test/api.php/provide/vod/" to fakeApi { _, _, _, _, _, _ ->
                response(vod(1, "镜像二影片"))
            },
        ))

        val startedAt = System.currentTimeMillis()
        val updates = withTimeout(10_000) {
            repo.searchProgressively("dual", page = 1, keyword = "影片", sourceLines = null).toList()
        }
        val elapsedMs = System.currentTimeMillis() - startedAt

        assertEquals(listOf("镜像二影片"), updates.last().movies.map { it.name })
        assertEquals(1, updates.last().completedSources)
        // 修复前首镜像挂起吃满 6s 单源预算，第二镜像永远轮不到；
        // 现在应在「均分预算(3s) + 第二镜像快速返回」量级内完成，且明显小于整源预算。
        assertTrue("首镜像挂起应被独立超时切断（elapsed=${elapsedMs}ms）", elapsedMs < 5_500)
    }

    /** PE-8：失败源按 FanOut 契约计失败（value=null），非 Exception 的 Error 也不得击穿整条流。 */
    @Test
    fun progressiveSearchSurvivesNonExceptionSourceFailure() = runBlocking {
        val primary = line("primary")
        val broken = line("broken")
        val repo = repository(listOf(primary, broken), mapOf(
            primary.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                response(vod(1, "可用源影片"))
            },
            broken.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                throw OutOfMemoryError("simulated non-exception failure")
            },
        ))

        val updates = repo.searchProgressively("primary", page = 1, keyword = "影片", sourceLines = null).toList()
        val finalUpdate = updates.last()

        // 进度语义不变：失败源仍计入「已完成」，进度能走到终点。
        assertEquals(2, finalUpdate.completedSources)
        assertEquals(2, finalUpdate.totalSources)
        assertEquals(listOf("可用源影片"), finalUpdate.movies.map { it.name })
    }

    /** PE-13：单条 vod_id 超 int32 不再炸整包 decodeFromString；该条在映射时单独跳过。 */
    @Test
    fun oversizedVodIdDoesNotBreakWholePayload() {
        val raw = """{"code":1,"list":[
            {"vod_id":9007199254740993,"vod_name":"超界片"},
            {"vod_id":7,"vod_name":"正常片"}
        ]}"""

        val decoded = kotlinx.serialization.json.Json.decodeFromString(
            MacCmsResponse.serializer(), raw,
        )
        assertEquals("整包必须解析成功，坏条目只影响自身", 2, decoded.list.size)

        val apiLine = line("x")
        val movies = decoded.list.mapNotNull { it.toDomainOrNull(apiLine) }
        // 超界 ID 不再丢条目：改用代理 ID 承接，详情前由 RawVodIdStore 还原成原始 ID。
        // 短剧/聚合站大量用雪花 ID，丢掉条目会表现为「分类下无条目」。
        assertEquals(listOf("超界片", "正常片"), movies.map { it.name })
        assertEquals(7, movies.last().id)
        assertEquals("9007199254740993", RawVodIdStore.resolve(apiLine.id, movies.first().id))
    }

    /** 空壳源：ac=list 秒回但无分类/影片/total，测速必须判失败，不能挤占健康排序。 */
    @Test
    fun speedTestRejectsEmptyShellResponse() = runBlocking {
        val repo = repository(listOf(line("shell")), mapOf(
            line("shell").baseUrls.single() to fakeApi { _, _, _, _, _, _ -> MacCmsResponse(code = 1, msg = "ok") },
        ))
        org.junit.Assert.assertNull("空壳源测速应计失败", repo.testSpeed("shell"))
    }

    /** 有内容的回包（list 非空）正常返回延迟。 */
    @Test
    fun speedTestAcceptsResponseWithContent() = runBlocking {
        val repo = repository(listOf(line("good")), mapOf(
            line("good").baseUrls.single() to fakeApi { _, _, _, _, _, _ -> response(vod(7, "有效片")) },
        ))
        assertTrue(repo.testSpeed("good") != null)
    }

    /**
     * 回归：只返回分类、没有影片（更没有 id=1）的健康源，测速必须判可用。
     * 这正是「一键测速误判大量失效」的根因——旧实现固定 ids="1" 并要求 list/total 有效。
     */
    @Test
    fun speedTestAcceptsCategoriesOnlySourceWithoutVideoIdOne() = runBlocking {
        var requestedIds: String? = "unset"
        val categories = listOf(com.tvbox.app.data.CategoryDto(typeId = 1, typeName = "动作片"))
        val repo = repository(listOf(line("cats")), mapOf(
            line("cats").baseUrls.single() to fakeApi { _, _, _, _, _, ids ->
                requestedIds = ids
                MacCmsResponse(code = 1, categories = categories)
            },
        ))
        assertTrue("只有分类也算有效源", repo.testSpeed("cats") != null)
        org.junit.Assert.assertNull("探活不应再固定附带 ids=1 过滤", requestedIds)
    }

    /** 回归：total 为正但 list/categories 为空（部分源的分页回包）同样算可用。 */
    @Test
    fun speedTestAcceptsPositiveTotalWithoutList() = runBlocking {
        val repo = repository(listOf(line("total")), mapOf(
            line("total").baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                MacCmsResponse(code = 1, total = kotlinx.serialization.json.JsonPrimitive(1234))
            },
        ))
        assertTrue("total>0 的回包应判可用", repo.testSpeed("total") != null)
    }

    /** 镜像战绩：反复挂死的镜像连挂 2 次后垫底，下一轮测速先打可用镜像。 */
    @Test
    fun deadMirrorIsRankedLastAfterRepeatedFailures() = runBlocking {
        val multi = ApiLine("multi", "multi", listOf("https://a.test/api", "https://b.test/api"))
        val order = mutableListOf<String>()
        val repo = repository(listOf(multi), mapOf(
            "https://a.test/api" to fakeApi { _, _, _, _, _, _ ->
                order += "a"
                throw java.io.IOException("a 挂死")
            },
            "https://b.test/api" to fakeApi { _, _, _, _, _, _ ->
                order += "b"
                response(vod(1, "可用"))
            },
        ))
        repo.testSpeed("multi")
        assertEquals("首轮按原序先撞 a 再落 b", listOf("a", "b"), order)
        order.clear()
        repo.testSpeed("multi")
        assertEquals("b 已知可用即优先，不再白撞死镜像 a", listOf("b"), order)
    }

    /** 原源挂死：跨源在健康源按片名找到同片，返回带可播线路的完整详情。 */
    @Test
    fun alternativeLineResolveFindsSameMovieOnOtherSource() = runBlocking {
        val repo = repository(listOf(line("dead"), line("good")), mapOf(
            "https://dead.test/api.php/provide/vod/" to fakeApi { _, _, _, _, _, _ ->
                throw java.io.IOException("死源")
            },
            "https://good.test/api.php/provide/vod/" to fakeApi { _, _, _, keyword, _, ids ->
                when {
                    keyword != null -> response(vod(42, "测试影片"))
                    ids != null -> response(vod(42, "测试影片", sourceName = "m3u8", episodeUrl = "https://good.test/play.m3u8"))
                    else -> response()
                }
            },
        ))
        val movie = repo.resolveMovieOnAlternativeLine("dead", "测试影片", emptySet())
        assertEquals("good", movie?.apiLineId)
        assertEquals(42, movie?.id)
        assertTrue(movie!!.playSources.any { it.episodes.isNotEmpty() })
    }

    @Test
    fun categoriesDerivedFromListWhenClassMissing() = runBlocking {
        val line = line("ty")
        val repo = repository(listOf(line), mapOf(
            line.baseUrls.single() to fakeApi { _, _, _, _, _, _ ->
                MacCmsResponse(
                    list = listOf(
                        VodDto(vodId = "1", vodName = "片1", typeId = 1, typeName = "电影"),
                        VodDto(vodId = "2", vodName = "片2", typeId = 2, typeName = "电视剧"),
                        VodDto(vodId = "3", vodName = "片3", typeId = 1, typeName = "电影"),
                    ),
                )
            },
        ))
        val categories = repo.getCategories("ty")
        assertEquals(listOf("电影", "电视剧"), categories.map { it.name })
        assertEquals(listOf(1, 2), categories.map { it.id })
    }

    @Test
    fun categoriesFallbackToVideolistWhenCategoryEndpointFails() = runBlocking {
        val line = line("ty")
        val api = object : MacCmsApi {
            override suspend fun getVod(
                action: String,
                page: Int?,
                typeId: Int?,
                keyword: String?,
                hours: Int?,
                ids: String?,
                extend: Map<String, String>,
            ): MacCmsResponse = if (action == "videolist") {
                MacCmsResponse(
                    list = listOf(VodDto(vodId = "1", vodName = "片1", typeId = 7, typeName = "短剧")),
                )
            } else {
                MacCmsResponse()
            }

            override suspend fun getCategories(): MacCmsResponse = throw java.io.IOException("ac=list 超时")
        }
        val repo = repository(listOf(line), mapOf(line.baseUrls.single() to api))
        val categories = repo.getCategories("ty")
        assertEquals(listOf("短剧"), categories.map { it.name })
    }

    @Test
    fun emptyCategoryResponseWithSuccessCodeFallsBackToVideolist() = runBlocking {
        val line = line("ty")
        val repo = repository(listOf(line), mapOf(
            line.baseUrls.single() to fakeApi { action, _, _, _, _, _ ->
                if (action == "list") {
                    MacCmsResponse(code = 1)
                } else {
                    MacCmsResponse(
                        code = 1,
                        list = listOf(VodDto(vodId = "1", vodName = "片", typeId = 5, typeName = "动漫")),
                    )
                }
            },
        ))
        assertEquals(listOf("动漫"), repo.getCategories("ty").map { it.name })
    }

    @Test
    fun emptyCategoriesAfterPrimaryFailureAreNotCached() = runBlocking {
        val line = line("ty")
        var calls = 0
        val repo = repository(listOf(line), mapOf(
            line.baseUrls.single() to fakeApi { action, _, _, _, _, _ ->
                if (action == "list") {
                    calls++
                    if (calls == 1) throw java.io.IOException("ac=list 超时")
                    MacCmsResponse(categories = listOf(CategoryDto(typeId = 1, typeName = "电影")))
                } else {
                    MacCmsResponse()
                }
            },
        ))
        assertTrue(repo.getCategories("ty").isEmpty())
        assertEquals(listOf("电影"), repo.getCategories("ty").map { it.name })
    }

    private fun repository(
        lines: List<ApiLine>,
        apiByBaseUrl: Map<String, MacCmsApi>,
    ): DefaultMovieRepository {
        return DefaultMovieRepository(
            apiFactory = { baseUrl -> checkNotNull(apiByBaseUrl[baseUrl]) },
            nowMs = { 1_000L },
        ).apply { updateCustomApiLines(lines) }
    }

    private fun line(id: String): ApiLine {
        return ApiLine(
            id = id,
            name = id,
            baseUrls = listOf("https://$id.test/api.php/provide/vod/"),
        )
    }

    private fun fakeApi(
        handler: suspend (
            action: String,
            page: Int?,
            typeId: Int?,
            keyword: String?,
            hours: Int?,
            ids: String?,
        ) -> MacCmsResponse,
    ): MacCmsApi {
        return object : MacCmsApi {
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
    }

    private fun response(vararg items: VodDto): MacCmsResponse = MacCmsResponse(list = items.toList())

    private fun vod(
        id: Int,
        name: String,
        year: String = "2026",
        sourceName: String = "",
        episodeUrl: String = "",
    ): VodDto {
        return VodDto(
            vodId = id.toString(),
            vodName = name,
            vodYear = year,
            typeName = "剧情",
            vodPlayFrom = sourceName,
            vodPlayUrl = episodeUrl.takeIf { it.isNotBlank() }?.let { "第01集\$$it" }.orEmpty(),
        )
    }

    /** 构造含 [episodes] 集的标准剧集串；episodes<=0 时无播放地址（即未知集数）。 */
    private fun multiEpisodeVod(id: Int, name: String, episodes: Int): VodDto {
        val playUrl = (1..episodes).joinToString("#") { ep ->
            "第%02d集\$https://example.test/$id/$ep.m3u8".format(ep)
        }
        return VodDto(
            vodId = id.toString(),
            vodName = name,
            vodYear = "2026",
            typeName = "剧情",
            vodPlayFrom = "m3u8",
            vodPlayUrl = playUrl,
        )
    }
}
