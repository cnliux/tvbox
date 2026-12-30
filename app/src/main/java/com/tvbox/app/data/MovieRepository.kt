package com.tvbox.app.data

import android.util.Log
import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.Category
import com.tvbox.app.domain.FanOutTask
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.PagedMovies
import com.tvbox.app.domain.PerSourceTimeout
import com.tvbox.app.domain.PlaySource
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.domain.fanOutIncrementally
import com.tvbox.app.util.TLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// 契约已迁移到 domain；保留同包别名，确保既有 import 与 public API 不变。
typealias MultiSourceSearchUpdate = com.tvbox.app.domain.MultiSourceSearchUpdate
typealias MovieDetailUpdate = com.tvbox.app.domain.MovieDetailUpdate
typealias MovieRepository = com.tvbox.app.domain.MovieRepository

class DefaultMovieRepository(
    private val apiFactory: (String) -> MacCmsApi = MacCmsNetwork::api,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : MovieRepository {
    @Volatile
    private var maxParallelSourceRequests = MAX_PARALLEL_SOURCE_REQUESTS

    override fun setMaxParallelSourceRequests(value: Int) {
        maxParallelSourceRequests = QuantitySettings.MaxParallelSourceRequests.clamp(value)
    }

    // #94 单源超时：与并发数一样由 ViewModel 在设置变更后推入，搜索/详情共用。
    @Volatile
    private var sourceTimeoutMs = SEARCH_TIMEOUT_MS

    override fun setPerSourceTimeoutMs(value: Long) {
        sourceTimeoutMs = PerSourceTimeout.clamp(value)
    }

    // 源失败熔断：连续 5 次超时的源休眠 10 分钟；关闭后不剔除任何源（仅排序）。
    @Volatile
    private var sourceCircuitBreakerEnabled = true

    override fun setSourceCircuitBreakerEnabled(enabled: Boolean) {
        sourceCircuitBreakerEnabled = enabled
    }

    @Volatile
    private var customApiLines: List<ApiLine> = emptyList()

    @Volatile
    private var disabledLineIds: Set<String> = emptySet()
    private val categoriesCache = TimedLruCache<List<Category>>(maxEntries = 24)
    private val moviesCache = TimedLruCache<PagedMovies>(maxEntries = 80)
    private val detailsCache = TimedLruCache<Movie?>(maxEntries = 60)

    /** testSpeed 同线路在途请求表，见 override testSpeed 的合并逻辑。 */
    private val speedInFlight = HashMap<String, CompletableDeferred<Long?>>()
    private val sourceHealth = SourceHealthTracker(nowMs)
    /** 每条镜像地址的实测战绩（key=lineId|baseUrl），用于重排 withFallback/测速的尝试顺序。 */
    private val mirrorStats = ConcurrentHashMap<String, MirrorStats>()

    private val TAG = "MovieRepository"

    override val allApiLines: List<ApiLine>
        get() = customApiLines

    override val apiLines: List<ApiLine>
        get() {
            val lines = customApiLines
            val disabled = disabledLineIds
            return lines.filter { it.id !in disabled }
        }

    override fun updateCustomApiLines(customApiLines: List<ApiLine>) {
        this.customApiLines = customApiLines
            .filter { it.id.isNotBlank() && it.name.isNotBlank() && it.baseUrls.isNotEmpty() }
            .distinctBy { it.id }
        // 缓存 key 只含 line.id/page/type/keyword，不含 baseUrls：同名 id 改地址或
        // 禁用/启用线路后必须清空，否则最长 30 分钟仍在返回旧源数据。
        clearCaches()
    }

    override fun setDisabledLineIds(disabledIds: Set<String>) {
        this.disabledLineIds = disabledIds.filter { it.isNotBlank() }.toSet()
        clearCaches()
    }

    private fun clearCaches() {
        categoriesCache.clear()
        moviesCache.clear()
        detailsCache.clear()
        // 源增删/改地址后镜像战绩作废，重新按实测积累。
        mirrorStats.clear()
    }

    override suspend fun testSpeed(apiLineId: String): Long? {
        // 在途合并：后台健康检查、详情页线路测速与手动全量测速可能对同一线路并发触发，
        // 不合并会各打一轮完整探测（多镜像 × 超时），慢源时成倍放大网络与线程占用。
        val owner = CompletableDeferred<Long?>()
        val existing = synchronized(speedInFlight) { speedInFlight.putIfAbsent(apiLineId, owner) }
        if (existing != null) return existing.await()
        try {
            val result = testSpeedInternal(apiLineId)
            owner.complete(result)
            return result
        } catch (error: CancellationException) {
            // 发起方被取消：等待方按「测速失败(null)」处理，不被连带取消；发起方自身继续传播取消。
            owner.complete(null)
            throw error
        } finally {
            synchronized(speedInFlight) { speedInFlight.remove(apiLineId, owner) }
        }
    }

    private suspend fun testSpeedInternal(apiLineId: String): Long? {
        val line = apiLines.firstOrNull { it.id == apiLineId } ?: return null
        for (baseUrl in rankedMirrors(line)) {
            val latencyMs = runCatching { testSpeedUrl(baseUrl) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (latencyMs != null) {
                recordMirrorResult(apiLineId, baseUrl, ok = true)
                return latencyMs
            }
            recordMirrorResult(apiLineId, baseUrl, ok = false)
        }
        return null
    }

    private suspend fun testSpeedUrl(baseUrl: String): Long {
        val startedAt = System.currentTimeMillis()
        // 探活请求与首页「获取分类」保持一致：ac=list，不附加 ids/typeId 过滤。
        // 旧实现固定 ids="1"，凡是没有 vod_id=1 影片、或对该过滤返回 total=0 的源，
        // 都会被误判「失效」——而它们的接口与分类其实完全可用（实测接口 787ms / 分类 3989ms）。
        val response = withContext(Dispatchers.IO) {
            val api = apiFactory(baseUrl)
            withTimeoutOrNull(SPEED_TEST_TIMEOUT_MS) {
                api.getVod(action = "list")
            }
        } ?: throw IOException("测速超时")
        // 「快但坏」源识别：只有既无分类、又无影片、total 也不为正的空壳才判失败。
        // 分类非空即视为可用——任何能在首页正常展示的 MacCMS 源都必须能返回分类，
        // 这比「必须存在 id=1 影片」可靠得多，也消除了大量假失效。
        val hasContent = response.categories.isNotEmpty() ||
            response.list.isNotEmpty() ||
            positiveTotal(response.total)
        if (!hasContent) throw IOException("测速响应无有效内容")
        return System.currentTimeMillis() - startedAt
    }

    /** MacCms 的 total 是 JsonElement（数字/字符串都可能出现），宽松解析为 >0 判定。 */
    private fun positiveTotal(total: kotlinx.serialization.json.JsonElement?): Boolean =
        (total as? JsonPrimitive)?.content?.trim()?.toDoubleOrNull()?.let { it > 0.0 } == true

    override suspend fun getCategories(apiLineId: String): List<Category> = withContext(Dispatchers.IO) {
        val line = requireLine(apiLineId)
        val key = "categories:${line.id}"
        categoriesCache.get(key, nowMs())?.let { return@withContext it }
        val primary = try {
            Result.success(withFallback(line) { api -> api.getCategories() })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
        val primaryResponse = primary.getOrNull()
        val primaryCategories = primaryResponse?.categoriesOrDerived(line).orEmpty()
        val shouldFallback = primary.isFailure ||
            (primaryCategories.isEmpty() && (primaryResponse?.code ?: 0) != 0)
        val categories = if (primaryCategories.isNotEmpty()) {
            primaryCategories
        } else if (shouldFallback) {
            // 分类接口失败时退回列表接口：部分 MacCMS 源 ac=list 很慢或只返回 list，
            // 但 ac=videolist 的条目自带 type_id/type_name，可反推出可用分类。
            val fallback = try {
                Result.success(
                    withFallback(line) { api ->
                        api.getVod(action = "videolist", page = 1).categoriesOrDerived(line)
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Result.failure(error)
            }
            val fallbackCategories = fallback.getOrNull().orEmpty()
            if (fallbackCategories.isEmpty() && primary.isFailure && fallback.isFailure) {
                throw fallback.exceptionOrNull() ?: primary.exceptionOrNull()!!
            }
            fallbackCategories
        } else {
            emptyList()
        }
        // 分类接口成功返回空也按既有语义缓存；但主接口失败后兜底仍为空时不缓存，
        // 避免慢源/瞬时失败恢复后要等 TTL 过期才能看到分类。
        if (primary.isSuccess || categories.isNotEmpty()) {
            categoriesCache.put(key, categories, nowMs() + MOVIES_CACHE_TTL_MS)
        }
        categories
    }

    override suspend fun getMovies(apiLineId: String, page: Int, typeId: Int?, keyword: String?, extend: Map<String, String>): PagedMovies = withContext(Dispatchers.IO) {
        val line = requireLine(apiLineId)
        loadMovies(line = line, page = page, typeId = typeId, keyword = keyword, extend = extend)
    }

    override suspend fun getMoviesByTypeIds(apiLineId: String, page: Int, typeIds: List<Int>): PagedMovies = withContext(Dispatchers.IO) {
        val line = requireLine(apiLineId)
        val distinctTypeIds = typeIds
            .filter { it > 0 }
            .distinct()

        if (distinctTypeIds.isEmpty()) {
            return@withContext getMovies(apiLineId = apiLineId, page = page)
        }

        if (distinctTypeIds.size == 1) {
            return@withContext getMovies(apiLineId = apiLineId, page = page, typeId = distinctTypeIds.single())
        }

        val requestedPage = page.coerceAtLeast(1)
        val results = coroutineScope {
            distinctTypeIds.map { typeId ->
                async {
                    try {
                        Result.success(
                            loadMovies(line = line, page = requestedPage, typeId = typeId),
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        Result.failure(error)
                    }
                }
            }.awaitAll()
        }

        val pages = results.mapNotNull { it.getOrNull() }
        if (pages.isEmpty()) {
            throw results.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: IllegalStateException("分类数据加载失败")
        }

        val movies = pages
            .flatMap { it.movies }
            .distinctBy { "${it.apiLineId}-${it.id}" }

        PagedMovies(
            page = requestedPage,
            pageCount = pages.maxOfOrNull { it.pageCount }?.coerceAtLeast(1) ?: 1,
            total = pages.sumOf { it.total },
            apiLine = line,
            categories = pages
                .flatMap { it.categories }
                .distinctBy { it.id },
            movies = movies,
        )
    }

    override suspend fun getDetail(apiLineId: String, id: Int): Movie? {
        return getDetailProgressively(apiLineId = apiLineId, id = id).lastOrNull()?.movie
    }

    /**
     * 播放时按需解析：只对该集调一次 playerContent，不再在详情阶段批量解析整部剧。
     * lineId 可能是跨源详情合并后的源 id：优先精确匹配，再回退当前源。
     */
    override suspend fun resolvePlayback(apiLineId: String, flag: String, id: String): String? {
        if (id.isBlank()) return null
        val line = allApiLines.firstOrNull { it.id == apiLineId }
            ?: apiLines.firstOrNull { it.id == apiLineId }
            ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                withFallback(line, budgetMs = PLAYBACK_RESOLVE_TIMEOUT_MS) { api ->
                    api.resolvePlayback(flag, id)
                }
            }.onFailure { error ->
                TLog.d(TAG) { "resolvePlayback failed: lineId=${line.id} flag=$flag ${error.message}" }
            }.getOrNull()
        }
    }

    /** 排障探针：与 resolvePlayback 同一条线路解析，但返回爬虫原始响应，用于归因。 */
    override suspend fun probePlayback(apiLineId: String, flag: String, id: String): String? {
        if (id.isBlank()) return null
        val line = allApiLines.firstOrNull { it.id == apiLineId }
            ?: apiLines.firstOrNull { it.id == apiLineId }
            ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                withFallback(line, budgetMs = PLAYBACK_RESOLVE_TIMEOUT_MS) { api ->
                    api.probePlayback(flag, id)
                }
            }.onFailure { error ->
                TLog.d(TAG) { "probePlayback failed: lineId=${line.id} flag=$flag ${error.message}" }
            }.getOrNull()
        }
    }

    override suspend fun getResumeDetail(apiLineId: String, id: Int): Movie? = withContext(Dispatchers.IO) {
        // 历史里的 movieId 属于原源的数字命名空间；源被删除/禁用后回退到第一个可用源
        // 会用同一个 id 打开另一部影片。这里宁可返回 null 让调用方提示“源已变更”，也不跨源猜片。
        val target = apiLines.firstOrNull { it.id == apiLineId } ?: return@withContext null
        loadPrimaryDetail(target.id, id)
    }

    override suspend fun probeLatestEpisodeCount(apiLineId: String, movieId: Int, movieName: String): Int = coroutineScope {
        // 覆盖全部已启用源（含主源），按健康分排序；不剔除冷却中的线路——
        // 更新检查应当用「最快能回答的源」，而不是被某个慢/挂的主源卡住。
        val lines = searchLines(apiLineId)
        if (lines.isEmpty() || movieName.isBlank()) return@coroutineScope 0

        // 每条源做同名匹配会发 1~2 个请求；给探测内部也限流，避免一次性把所有源打满
        // （checkHistoryUpdates 的 HISTORY_UPDATE_PARALLELISM 只管“几条历史并行”，不管每条内部的源并发）。
        val sourceGate = Semaphore(MAX_PROBE_PARALLEL_SOURCES)
        val deferreds = lines.map { line ->
            async {
                sourceGate.withPermit {
                    val movie = withContext(Dispatchers.IO) {
                        withTimeoutOrNull(DETAIL_SOURCE_TIMEOUT_MS) {
                            // 主源尽量按 id 直接取（最准）；任一条源都可用传入的片名做同名匹配，
                            // 不依赖「主源必须先响」——这正是「不被主源阻塞」的关键。
                            // 单源抛错（withFallback 在全 baseUrl 失败时会 throw）只让该源计 0，
                            // 不让异常冒泡中止整批更新检查；但 CancellationException 必须原样上抛，
                            // 不能误吞（否则会影响外层 withTimeoutOrNull 的取消状态）。
                            try {
                                if (line.id == apiLineId) {
                                    // PE-5：探测的单源预算同样下沉到每个镜像尝试，慢主镜像不再独占。
                                    loadPrimaryDetail(line.id, movieId, budgetMs = DETAIL_SOURCE_TIMEOUT_MS)
                                        ?: findSameMovie(line, movieName)
                                } else {
                                    findSameMovie(line, movieName)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            }
                        }
                    }
                    movie?.playSources?.maxOfOrNull { it.episodes.size } ?: 0
                }
            }
        }

        // 「最快响应优先」：任一源返回了有效集数（>0）即采纳，不必等所有源跑完。
        // 全部源都跑完仍无正数时，由 finisher 用 0 收尾，避免 select 永久挂起。
        val firstHit = CompletableDeferred<Int>()
        deferreds.forEach { d ->
            launch {
                val value = d.await()
                if (value > 0) firstHit.complete(value)
            }
        }
        launch {
            deferreds.awaitAll() // 每个 async 内部都有单源超时，必然能在有限时间内结束
            if (!firstHit.isCompleted) firstHit.complete(0)
        }
        val result = firstHit.await()
        // FIX: coroutineScope 默认会等「所有子协程都完成」才返回，即使块已算出返回值。
        // 若不主动取消，最快源命中后仍会等慢/挂主源跑完（最坏 DETAIL_SOURCE_TIMEOUT_MS），
        // 违背「不被慢源阻塞」的语义。命中正数后立即取消其余源。
        if (result > 0) deferreds.forEach { it.cancel() }
        result
    }

    override fun searchProgressively(
        apiLineId: String,
        page: Int,
        keyword: String,
        sourceLines: List<ApiLine>?,
    ): Flow<MultiSourceSearchUpdate> = channelFlow {
        val requestedPage = page.coerceAtLeast(1)
        // 搜索覆盖全部已启用的线路：不剔除冷却中的线路（冷却是播放自动换线用的，
        // 不该让一次搜索把链路“拉黑”进后续所有搜索），主源在前、其余按健康分排序。
        // 无源时 requireLine 会抛错，这里吞掉并走空线路分支，避免把异常冒泡到搜索管线导致崩溃。
        val lines = try {
            if (sourceLines != null) sourceLines else searchLines(apiLineId)
        } catch (error: Throwable) {
            Log.w(TAG, "search skipped, no usable video source: ${error.message}")
            emptyList()
        }
        if (lines.isEmpty()) {
            return@channelFlow
        }

        // 并发骨架统一交给 domain 的 fan-out 工具：限流 / 单源超时 / 失败隔离 /
        // 先到先发 / 取消传播。这里只保留「取数 + 健康度记账 + 按源累积合并」的业务语义。
        val completedMovies = mutableMapOf<String, List<Movie>>()
        val tasks: List<FanOutTask<List<Movie>>> = lines.map { line ->
            FanOutTask {
                val startedAtMs = nowMs()
                try {
                    withContext(Dispatchers.IO) {
                        // PE-5：搜索的单源预算（fan-out 外层 withTimeoutOrNull）下沉到
                        // withFallback 的每个 baseUrl 尝试，首镜像挂起不再独占整个预算。
                        loadMovies(
                            line = line,
                            page = requestedPage,
                            keyword = keyword,
                            budgetMs = sourceTimeoutMs,
                        ).movies
                    }.also { sourceHealth.recordSuccess(line.id, nowMs() - startedAtMs) }
                } catch (error: CancellationException) {
                    // 页面退出 / 发起新搜索导致的取消必须原样上抛，不能被当成源失败。
                    throw error
                } catch (error: Throwable) {
                    // 搜索失败不计入冷却：避免把慢/临时抖动的源从后续搜索里踢掉，
                    // 这正是「多个源只搜到 1~2 个」的根因之一（尾源被权重超时踢出后又进冷却）。
                    Log.w(TAG, "search source failed: lineId=${line.id}, type=${error::class.simpleName}")
                    // PE-8：不再吞成 emptyList——那会让 FanOut 把失败源记成「成功且 0 结果」，
                    // value=null 的失败语义被抹掉（日志 ok=true、isSuccess 误报）。上抛交给
                    // FanOut 计失败；非 Exception 的 Throwable 包装后上抛，维持失败隔离，
                    // 不让 Error 冒泡击穿整条 fan-out 流。
                    throw error as? Exception ?: IOException("搜索源失败：${error::class.simpleName}", error)
                }
            }
        }
        // 搜索对所有源一视同仁：统一超时预算 + 高并发（maxParallel 默认 6），
        // 不再按权重递减超时，避免尾源只剩几百毫秒而整体超时。
        // #94 预算改为可配置（setPerSourceTimeoutMs 推入，默认仍是 SEARCH_TIMEOUT_MS）。
        fanOutIncrementally(
            tasks = tasks,
            maxParallel = maxParallelSourceRequests,
            perSourceTimeoutMs = sourceTimeoutMs,
            timeoutForSource = { sourceTimeoutMs },
        ).collect { update ->
            val line = lines[update.sourceIndex]
            val movies = update.value
            Log.d(
                TAG,
                "search source done: lineId=${line.id}, name=${line.name}, ok=${movies != null}, count=${movies?.size ?: 0}, progress=${update.completedSources}/${update.totalSources}",
            )
            // collect 在单一协程上串行执行，累积状态无需 Mutex 保护。
            completedMovies[line.id] = movies.orEmpty()
            send(
                MultiSourceSearchUpdate(
                    movies = mergeSearchMovies(
                        lines = lines,
                        moviesByLine = completedMovies,
                        keyword = keyword,
                        healthScore = sourceHealth::score,
                    ),
                    completedSources = update.completedSources,
                    totalSources = update.totalSources,
                    // 手机端按源分组用的原始快照（未跨源去重）：同一部片在每个命中的源下都可见。
                    // toMap() 做不可变拷贝，避免后续累积写入改动已发出的流元素。
                    moviesBySource = completedMovies.toMap(),
                ),
            )
        }
        Log.i(TAG, "search completed: keyword=$keyword, sources=${lines.size}, results=${completedMovies.values.sumOf { it.size }}")
    }

    /**
     * 搜索用的来源列表：全部已启用线路，主源在前、其余按健康分降序。
     * 与播放自动换线用的 [prioritizedLines] 不同，**不剔除冷却中的线路**——
     * 冷却只服务于播放时段的自动换线，搜索应当覆盖所有可用源，否则尾源被临时超时踢出后又进冷却，
     * 下一次搜索就再也搜不到它，表现为“多个源只能搜到 1~2 个内容”。
     */
    private fun searchLines(primaryLineId: String): List<ApiLine> {
        val primary = requireLine(primaryLineId)
        return buildList {
            add(primary)
            addAll(
                apiLines
                    .filterNot { it.id == primary.id }
                    .sortedByDescending { sourceHealth.score(it.id) },
            )
        }
    }

    /**
     * 原源失效时的跨源同名找片：其余已启用源并发探测（限流 + 总预算），
     * 熔断冷却中的源直接跳过（不再反复撞死源），最先命中「有可播线路」的源即返回，
     * 并把命中站点的全部可播线路展开进结果，供播放管家换线池直接使用。
     */
    override suspend fun resolveMovieOnAlternativeLine(
        apiLineId: String,
        movieName: String,
        excludeApiLineIds: Set<String>,
    ): Movie? {
        if (movieName.isBlank()) return null
        val candidates = apiLines
            .filterNot { it.id == apiLineId || it.id in excludeApiLineIds }
            .filterNot { sourceHealth.isCoolingDown(it.id, sourceCircuitBreakerEnabled) }
            .sortedByDescending { sourceHealth.score(it.id) }
        if (candidates.isEmpty()) return null
        return coroutineScope {
            val probeSemaphore = Semaphore(ALTERNATIVE_RESOLVE_MAX_PARALLEL)
            val hit = CompletableDeferred<Movie>()
            val jobs = candidates.map { line ->
                launch(Dispatchers.IO) {
                    probeSemaphore.withPermit {
                        if (hit.isCompleted) return@withPermit
                        val movie = runCatching {
                            withTimeoutOrNull(DETAIL_SOURCE_TIMEOUT_MS * 2) {
                                findSameMovie(line, movieName)
                            }
                        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                            ?.takeIf { it.playSources.any { source -> source.episodes.isNotEmpty() } }
                            ?: return@withPermit
                        val expanded = movie.copy(playSources = movie.toLinePlaySources())
                        if (expanded.playSources.isNotEmpty()) hit.complete(expanded)
                    }
                }
            }
            val winner = withTimeoutOrNull(ALTERNATIVE_RESOLVE_TOTAL_BUDGET_MS) { hit.await() }
            jobs.forEach { it.cancel() }
            winner
        }
    }

    override fun getDetailProgressively(apiLineId: String, id: Int): Flow<MovieDetailUpdate> = channelFlow {
        // 主源失败有两种形态：返回 null（请求成功但查无此片/被内容过滤）与抛异常
        // （无源、全部 baseUrl 不可达等网络型失败——withFallback 会抛 lastError，
        // requireLine 无源时抛 IOException）。异常若不在此捕获，channelFlow 直接以
        // 异常终止，下方降级 error 信号永远发不出（PE-2）：UI 走不到统一「获取失败」
        // 文案，只能靠 ViewModel 的 runCatching 兜底，与 searchProgressively 的
        // 无源兜底（吞异常返回空流）语义不一致。取消必须重抛。
        val primary = try {
            withContext(Dispatchers.IO) {
                loadPrimaryDetail(apiLineId = apiLineId, id = id)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            null
        }
        if (primary == null) {
            // 主源失败：不再静默结束（否则 UI 永久 loading），发一个降级 error 信号，
            // 让调用方展示"获取失败"错误提示。备用源同名匹配依赖主源片名，无法在此继续。
            val primaryLine = try { requireLine(apiLineId) } catch (e: Throwable) { null }
            // channelFlow 默认 rendezvous 容量 0：trySend 在收集方没停在 receive() 时直接丢包，
            // 改挂起 send（收集方取消时正常传播，不丢信号也不无限堆积——更新条数有界 ≤ 线路数）。
            send(
                MovieDetailUpdate(
                    movie = Movie(
                        id = id,
                        apiLineId = apiLineId,
                        apiLineName = primaryLine?.name.orEmpty(),
                        name = "",
                        typeId = 0,
                        typeName = "",
                        posterUrl = "",
                        remarks = "",
                        year = "",
                        area = "",
                        language = "",
                        actor = "",
                        director = "",
                        duration = "",
                        description = "",
                        playSources = emptyList(),
                    ),
                    completedSources = 0,
                    // 主源已失败，searchLines 内部 requireLine 可能再次抛 IOException，
                    // runCatching 兜底避免降级分支自身崩溃（见审查 D1）。
                    totalSources = runCatching { searchLines(apiLineId).size }.getOrDefault(0),
                    error = "主线路获取失败，请稍后重试或切换线路",
                ),
            )
            return@channelFlow
        }
        val lines = prioritizedLines(apiLineId)
        val primarySources = primary.toLinePlaySources()
        val sourceMutex = Mutex()
        val matchedSources = mutableMapOf<String, List<PlaySource>>()
        var completedSources = 1

        send(
            MovieDetailUpdate(
                movie = primary.copy(playSources = primarySources.ifEmpty { primary.playSources }),
                completedSources = completedSources,
                totalSources = lines.size,
            ),
        )

        val semaphore = Semaphore(maxParallelSourceRequests)
        coroutineScope {
            lines
                .filterNot { it.id == primary.apiLineId }
                .map { line ->
                    async {
                        val startedAtMs = nowMs()
                        var completedNormally = true
                        val matched = try {
                            semaphore.withPermit {
                                val response = withTimeoutOrNull(DETAIL_SOURCE_TIMEOUT_MS) {
                                    // channelFlow 的 async 继承收集方（主线程）上下文，
                                    // 网络读取若不切 IO 会阻塞主线程并堆积按键事件。
                                    Result.success(
                                        withContext(Dispatchers.IO) {
                                            findSameMovie(line, primary.name)?.toLinePlaySources()
                                        },
                                    )
                                }
                                if (response == null) {
                                    completedNormally = false
                                    sourceHealth.recordFailure(line.id)
                                }
                                response?.getOrThrow()
                            }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        completedNormally = false
                        sourceHealth.recordFailure(line.id)
                        Log.d(TAG, "detail source failed: lineId=${line.id}, type=${error::class.simpleName}")
                        null
                    }
                        if (completedNormally) {
                            sourceHealth.recordSuccess(line.id, nowMs() - startedAtMs)
                        }

                        sourceMutex.withLock {
                            completedSources += 1
                            matched?.takeIf { it.isNotEmpty() }?.let { matchedSources[line.id] = it }
                            val sources = buildList {
                                addAll(primarySources)
                                lines
                                    .filterNot { it.id == primary.apiLineId }
                                    .forEach { line -> matchedSources[line.id]?.let(::addAll) }
                            }
                            // 挂起 send：rendezvous 通道上 trySend 会在收集方忙于消费上一条时丢包，
                            // 并发补齐（多源同毫秒完成）时最后一条全量快照可能永久缺失。
                            // Mutex 允许跨挂起点持有，收集方取消时 send 正常抛 CancellationException。
                            send(
                                MovieDetailUpdate(
                                    movie = primary.copy(playSources = sources.ifEmpty { primary.playSources }),
                                    completedSources = completedSources,
                                    totalSources = lines.size,
                                ),
                            )
                        }
                    }
                }
                .awaitAll()
        }
    }

    private fun requireLine(apiLineId: String): ApiLine {
        return apiLines.firstOrNull { it.id == apiLineId }
            ?: apiLines.firstOrNull()
            ?: throw IOException("没有可用的视频源，请先在源管理中启用至少一个源")
    }

    private suspend fun <T> withFallback(
        line: ApiLine,
        /**
         * PE-5：调用方的单次超时预算。>0 时下沉到每个 baseUrl 的尝试上
         * （按镜像数均分、带下限），首镜像挂起不再吃光整个遍历的预算；
         * 0 表示不加内层超时，维持既有行为（列表/分类等无调用方预算的路径）。
         */
        budgetMs: Long = 0L,
        block: suspend (MacCmsApi) -> T,
    ): T {
        var lastError: Throwable? = null
        // 按镜像实测战绩排序：最近成功者优先、连挂多次者垫底，多镜像源不再每次
        // 先撞已知死镜像白等一轮超时（未测过的保持原序，行为向后兼容）。
        val mirrors = rankedMirrors(line)
        val perAttemptMs = if (budgetMs > 0L && mirrors.size > 1) {
            (budgetMs / mirrors.size).coerceAtLeast(MIN_MIRROR_ATTEMPT_MS)
        } else {
            budgetMs
        }
        for (baseUrl in mirrors) {
            // PE-5：用 withTimeoutOrNull + 结果包装实现「每镜像独立超时」，而不是
            // withTimeout 抛 TimeoutCancellationException——TCE 属于 CancellationException，
            // 调用方普遍「取消原样上抛」，内外超时同值竞态时无法可靠区分「镜像超时」与
            // 「协程取消」（误吞破坏取消语义，误抛让详情流整体失败）。withTimeoutOrNull
            // 只吞自身超时并返回 null，外层取消会原样抛出，天然保留取消语义；
            // block 合法返回 null（详情查无此片）与超时用包装类型区分。
            val attempt: MirrorAttempt<T>? = if (perAttemptMs > 0L) {
                withTimeoutOrNull(perAttemptMs) {
                    try {
                        MirrorOk(block(apiFactory(baseUrl)))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        MirrorFailed(error)
                    }
                }
            } else {
                try {
                    MirrorOk(block(apiFactory(baseUrl)))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    MirrorFailed(error)
                }
            }
            when (attempt) {
                is MirrorOk -> {
                    recordMirrorResult(line.id, baseUrl, ok = true)
                    return attempt.value
                }
                // 保持既有「失败换下一个镜像、记录 lastError」语义。
                is MirrorFailed -> {
                    recordMirrorResult(line.id, baseUrl, ok = false)
                    lastError = attempt.error
                }
                // null：本层镜像自身超时（外层取消走上方 rethrow，不会到这里被误吞）。
                null -> {
                    recordMirrorResult(line.id, baseUrl, ok = false)
                    lastError = IOException("镜像请求超时（${perAttemptMs}ms）：$baseUrl")
                }
            }
        }
        throw lastError ?: IllegalStateException("线路不可用：${line.name}")
    }

    private suspend fun findSameMovie(line: ApiLine, movieName: String): Movie? {
        val normalizedName = normalizeTitle(movieName)
        // PE-5：详情/探测路径的调用方预算是 DETAIL_SOURCE_TIMEOUT_MS，按镜像均分下沉。
        val candidates = withFallback(line, budgetMs = DETAIL_SOURCE_TIMEOUT_MS) { api ->
            api.getVod(action = "videolist", page = 1, keyword = movieName)
                .list
                .mapNotNull { it.toDomainOrNull(line) }
        }
        val matched = candidates.firstOrNull { normalizeTitle(it.name) == normalizedName }
            ?: candidates.firstOrNull { candidate -> isCloseTitleMatch(normalizeTitle(candidate.name), normalizedName) }
            ?: return null

        return withFallback(line, budgetMs = DETAIL_SOURCE_TIMEOUT_MS) { api ->
            // 字符串 vod_id 的代理 ID 需还原成原始 ID（URL/长字符串），否则详情必空。
            val rawId = RawVodIdStore.resolve(line.id, matched.id) ?: matched.id.toString()
            api.getVod(
                action = "videolist",
                ids = rawId,
            ).primaryPlayableMovieOrNull(line, fallbackId = rawId)
        }
    }

    /**
     * 片名模糊匹配：要求「双向包含」且较短名占比 >= 0.85、较短名至少 4 个字符，
     * 避免把「XX2023」之类仅年份/后缀不同的片误配成同片（探测集数会被污染）。
     * 纯子串 contains 太宽松，这里用覆盖率 + 最短长度双重收紧。
     */
    private fun isCloseTitleMatch(candidate: String, target: String): Boolean {
        val a = candidate.trim()
        val b = target.trim()
        if (a.isBlank() || b.isBlank()) return false
        val (shorter, longer) = if (a.length <= b.length) a to b else b to a
        if (shorter.length < 4) return false
        if (!longer.contains(shorter)) return false
        return shorter.length.toDouble() / longer.length.toDouble() >= 0.85
    }

    private fun Movie.toLinePlaySources(): List<com.tvbox.app.domain.PlaySource> {
        // 把站点详情里的全部可播线路展开进换线池：首选线路沿用源级标识并保持
        // 「源名」标签（与既有健康键、测速、去重逻辑兼容），其余线路带
        // 「源名·线路名」前缀便于面板区分；同站点线路共享 lineId，测速/延迟天然复用。
        val preferred = preferredSourceIndex()
        return playSources.mapIndexed { index, source ->
            if (source.episodes.isEmpty()) return@mapIndexed null
            if (index == preferred) {
                source.copy(
                    name = apiLineName,
                    lineId = apiLineId,
                    lineName = apiLineName,
                    sourceName = source.name,
                )
            } else {
                val lineLabel = source.name
                    .ifBlank { "线路${index + 1}" }
                    .let { if (it == apiLineName) "线路${index + 1}" else it }
                source.copy(
                    name = "$apiLineName·$lineLabel",
                    lineId = apiLineId,
                    lineName = apiLineName,
                    sourceName = source.name,
                )
            }
        }.filterNotNull()
    }

    private fun normalizeTitle(title: String): String {
        return title
            .lowercase()
            .filter { it.isLetterOrDigit() }
    }

    /**
     * 拼音首字母查询的本地保留判定：片名首字母序列必须以查询词开头（`bz` → 宝珠 / 宝珠传奇）。
     *
     * 只在查询词本身是纯字母时进入这里；联想扩展后的中文关键词（`bz` → 宝珠）走普通搜索路径，
     * 由上层相关度排序决定展示顺序，不再二次过滤。
     */
    private fun matchesInitialQuery(name: String, keyword: String): Boolean =
        PinyinInitialsMatcher.matches(name, keyword)

    /** [normalizedName] / [normalizedQuery] 必须已走 [normalizeTitle]，供合并热路径复用避免重复归一化。 */
    private fun scoreNormalizedName(normalizedName: String, normalizedQuery: String): Int {
        if (normalizedQuery.isEmpty()) return 0
        return when {
            normalizedName == normalizedQuery -> 100
            normalizedName.startsWith(normalizedQuery) -> 70
            normalizedName.contains(normalizedQuery) -> 40
            else -> 0
        }
    }

    private suspend fun loadMovies(
        line: ApiLine,
        page: Int,
        typeId: Int? = null,
        keyword: String? = null,
        budgetMs: Long = 0L,
        extend: Map<String, String> = emptyMap(),
    ): PagedMovies {
        val normalizedKeyword = keyword?.trim().orEmpty()
        // 筛选选中值参与缓存 key：不同筛选组合互不串页。
        val extendKey = if (extend.isEmpty()) "" else extend.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
        val key = "movies:${line.id}:${page.coerceAtLeast(1)}:${typeId ?: "all"}:$normalizedKeyword:$extendKey"
        moviesCache.get(key, nowMs())?.let { return it }
        val result = withFallback(line, budgetMs = budgetMs) { api ->
            api.getVod(
                action = "videolist",
                page = page.coerceAtLeast(1),
                typeId = typeId,
                keyword = normalizedKeyword.takeIf { it.isNotBlank() },
                extend = extend,
            ).toPagedMovies(line)
        }
        moviesCache.put(key, result, nowMs() + MOVIES_CACHE_TTL_MS)
        return result
    }

    private suspend fun loadPrimaryDetail(apiLineId: String, id: Int, budgetMs: Long = 0L): Movie? {
        val line = requireLine(apiLineId)
        val key = "detail:${line.id}:$id"
        // 用 getEntry 区分「未命中」与「缓存的 null」：此前 get 返回 null 一律当未命中，
        // 「查无此片」的负缓存形同虚设，重复点同一失效影片每次都全镜像重试。
        detailsCache.getEntry(key, nowMs())?.let { return it.value }
        // 详情响应缺 vod_id 时用这个兜底（见 primaryPlayableMovieOrNull 的注释）。
        val rawId = RawVodIdStore.resolve(line.id, id) ?: id.toString()
        val detail = withFallback(line, budgetMs = budgetMs) { api ->
            api.getVod(
                action = "videolist",
                ids = rawId,
            ).primaryPlayableMovieOrNull(line, fallbackId = rawId)
        }
        detailsCache.put(key, detail, nowMs() + DETAIL_CACHE_TTL_MS)
        return detail
    }

    private fun prioritizedLines(primaryLineId: String): List<ApiLine> {
        val primary = requireLine(primaryLineId)
        return buildList {
            add(primary)
            addAll(
                apiLines
                    .filterNot { it.id == primary.id || sourceHealth.isCoolingDown(it.id, sourceCircuitBreakerEnabled) }
                    .sortedByDescending { sourceHealth.score(it.id) },
            )
        }
    }

    /**
     * 合并多源搜索结果，并按「准确率优先」排序：
     * 1. 相关度分（关键词对片名：精确 > 前缀 > 包含）降序 —— 这是「准确率优先显示」的核心；
     * 2. 源健康分（成功次数/失败冷却/平均延迟）降序 —— 高可信源的同类结果排前；
     * 3. 源优先级（主源在前）升序 —— 作为并列时的稳定兜底。
     *
     * 去重时保留相关度分最高的一条，而不是「哪个源先返回就留谁」。
     */
    private fun mergeSearchMovies(
        lines: List<ApiLine>,
        moviesByLine: Map<String, List<Movie>>,
        keyword: String,
        healthScore: (String) -> Long,
    ): List<Movie> {
        val priorityById = lines.mapIndexed { index, line -> line.id to index }.toMap()
        val query = normalizeTitle(keyword)
        // 拼音首字母查询（如 "bz"）在 MacCMS 服务端只能模糊匹配 wd=bz，会返回一堆
        // 标题里恰好含 b/z 字母的无关片。这里在合并前做本地过滤：只保留片名首字母
        // 序列真能拼出该查询的结果（"宝珠" → bz、"宝珠传奇" → bzcq）。
        //
        // 关键：这一步只作用于**纯小写字母**的原始查询。联想扩展产生的中文候选
        // （"bz" → 宝珠）走普通搜索路径，由相关度排序（精确/前缀/包含）决定顺序，
        // 不再二次过滤 —— 否则「宝珠电视剧」「宝珠之驯夫记」会因首字母是 bzd/bzzx
        // 被误删，表现为「联想给了宝珠，结果区却还是空」。
        val isInitialQuery = isPinyinInitialQuery(keyword)
        val filteredByLine: Map<String, List<Movie>> = if (!isInitialQuery) {
            moviesByLine
        } else {
            moviesByLine.mapValues { (_, list) ->
                list.filter { movie -> matchesInitialQuery(movie.name, keyword) }
            }
        }
        val bestByKey = HashMap<String, Movie>()
        val bestScore = HashMap<String, Int>()
        filteredByLine.values.forEach { list ->
            list.forEach { movie ->
                // v1.0.84：跨源去重只按归一化片名，不再拼年份。
                // 同一部片在各源的年份字段一致性很差（「宝珠」有的源留空、有的写 2026），
                // 拼上 year 会让同一部片出现 3~4 次，用户看到的就是「搜 bz 只有一堆宝珠」。
                // 片名归一化结果同时用于去重 key 与相关度分：每部片只做一次 lowercase/filter，
                // 关键词也已在上文归一化，避免每个回包都重复扫一遍全部片名。
                val key = normalizeTitle(movie.name)
                val relevance = scoreNormalizedName(key, query)
                val existing = bestByKey[key]
                // 同相关度时按源优先级决胜：主来源固定排在备选来源之前。
                // 不能依赖 moviesByLine 的迭代顺序（HashMap 无序），否则同名影片
                // 可能保留备选源那一条，导致「主来源优先」随并发完成时序抖动。
                val preferred = when {
                    existing == null -> true
                    relevance > (bestScore[key] ?: -1) -> true
                    relevance == (bestScore[key] ?: -1) ->
                        (priorityById[movie.apiLineId] ?: Int.MAX_VALUE) <
                            (priorityById[existing.apiLineId] ?: Int.MAX_VALUE)
                    else -> false
                }
                if (preferred) {
                    bestScore[key] = relevance
                    bestByKey[key] = movie
                }
            }
        }
        // 去重时已把每部片的相关度记录在 bestScore：排序直接查表，
        // 不再在 O(N log N) 次比较里反复 normalize 片名/关键词。
        return bestByKey.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Movie>> { bestScore[it.key] ?: 0 }
                    .thenByDescending { healthScore(it.value.apiLineId) }
                    .thenBy { priorityById[it.value.apiLineId] ?: Int.MAX_VALUE },
            )
            .map { it.value }
    }

    /**
     * 按实测战绩重排镜像（稳定排序）：最近成功过的优先（0）、没测过的保持原序居中（1）、
     * 连挂 ≥[MIRROR_FAIL_STREAK_TO_TAIL] 次的垫底（2）。只影响尝试顺序，不丢任何镜像。
     */
    private fun rankedMirrors(line: ApiLine): List<String> {
        if (line.baseUrls.size < 2) return line.baseUrls
        return line.baseUrls.sortedBy { baseUrl ->
            val stats = mirrorStats[mirrorKey(line.id, baseUrl)]
            when {
                stats == null -> 1
                stats.failStreak >= MIRROR_FAIL_STREAK_TO_TAIL -> 2
                stats.okStreak > 0 -> 0
                else -> 1
            }
        }
    }

    private fun mirrorKey(lineId: String, baseUrl: String) = "$lineId|$baseUrl"

    private fun recordMirrorResult(lineId: String, baseUrl: String, ok: Boolean) {
        val stats = mirrorStats.getOrPut(mirrorKey(lineId, baseUrl)) { MirrorStats() }
        synchronized(stats) {
            if (ok) {
                stats.failStreak = 0
                if (stats.okStreak < Int.MAX_VALUE) stats.okStreak++
            } else {
                stats.okStreak = 0
                if (stats.failStreak < Int.MAX_VALUE) stats.failStreak++
            }
        }
    }

    private companion object {
        const val MAX_PARALLEL_SOURCE_REQUESTS = 6
        /** 历史跨源更新检查里，每条历史对「各源」探测的最大并发源数（内部限流，避免打满全部源）。 */
        const val MAX_PROBE_PARALLEL_SOURCES = 3
        const val SEARCH_TIMEOUT_MS = 6_000L
        const val DETAIL_SOURCE_TIMEOUT_MS = 4_000L
        /** 起播时单次 playerContent 的预算（FongMi 按需解析口径）。 */
        const val PLAYBACK_RESOLVE_TIMEOUT_MS = 12_000L
        /** 跨源同名找片的并发探测上限（内部限流，避免一次打满全部源）。 */
        const val ALTERNATIVE_RESOLVE_MAX_PARALLEL = 4
        /** 跨源同名找片的整体预算：超时未命中即放弃，避免救援长时间挂起。 */
        const val ALTERNATIVE_RESOLVE_TOTAL_BUDGET_MS = 20_000L
        /** PE-5：镜像均分预算后的单次尝试下限，避免镜像过多时每跳只剩几百毫秒。 */
        const val MIN_MIRROR_ATTEMPT_MS = 1_000L
        const val SPEED_TEST_TIMEOUT_MS = 10_000L
        /** 镜像连续失败达到该次数后，在回退顺序里垫底。 */
        const val MIRROR_FAIL_STREAK_TO_TAIL = 2
        const val MOVIES_CACHE_TTL_MS = 5 * 60_000L
        const val DETAIL_CACHE_TTL_MS = 30 * 60_000L
    }
}

/**
 * PE-5：withFallback 单次镜像尝试的结果包装。withTimeoutOrNull 返回 null 表示超时，
 * 而 block 本身可能合法返回 null（如详情查无此片），用包装类型区分两者。
 */
private sealed class MirrorAttempt<out T>

private class MirrorOk<T>(val value: T) : MirrorAttempt<T>()

private class MirrorFailed(val error: Throwable) : MirrorAttempt<Nothing>()

/** 单条镜像的连胜/连挂计数，见 DefaultMovieRepository.rankedMirrors。 */
private class MirrorStats {
    var okStreak: Int = 0
    var failStreak: Int = 0
}

private class TimedLruCache<T>(
    private val maxEntries: Int,
) {
    private val entries = object : LinkedHashMap<String, TimedCacheEntry<T>>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TimedCacheEntry<T>>): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(key: String, nowMs: Long): T? {
        val entry = entries[key] ?: return null
        if (entry.expiresAtMs > nowMs) return entry.value
        entries.remove(key)
        return null
    }

    /**
     * 返回完整条目而非裸值：detailsCache 的值类型是 Movie?，get() 的 null
     * 无法区分「未命中」与「缓存了 null（查无此片）」，需要本方法才能让负缓存生效。
     */
    @Synchronized
    fun getEntry(key: String, nowMs: Long): TimedCacheEntry<T>? {
        val entry = entries[key] ?: return null
        if (entry.expiresAtMs > nowMs) return entry
        entries.remove(key)
        return null
    }

    @Synchronized
    fun put(key: String, value: T, expiresAtMs: Long) {
        entries[key] = TimedCacheEntry(value = value, expiresAtMs = expiresAtMs)
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}

private data class TimedCacheEntry<T>(
    val value: T,
    val expiresAtMs: Long,
)

private class SourceHealthTracker(
    private val nowMs: () -> Long,
) {
    private val stats = mutableMapOf<String, SourceHealthStats>()

    @Synchronized
    fun recordSuccess(lineId: String, latencyMs: Long) {
        val entry = stats.getOrPut(lineId, ::SourceHealthStats)
        entry.successes += 1
        entry.consecutiveFailures = 0
        entry.cooldownUntilMs = 0
        // 试通即重新做人：退避档位清零，下次再熔断从最短冷却重新开始。
        entry.breakerTrips = 0
        entry.averageLatencyMs = if (entry.averageLatencyMs == 0L) {
            latencyMs
        } else {
            (entry.averageLatencyMs * 3 + latencyMs) / 4
        }
    }

    @Synchronized
    fun recordFailure(lineId: String) {
        val entry = stats.getOrPut(lineId, ::SourceHealthStats)
        entry.failures += 1
        entry.consecutiveFailures += 1
        // 连续失败达到阈值才进入休眠；此后每轮「冷却到期→又失败」按 10/20/40/60 分钟
        // 指数递增，长期死源不再每 10 分钟反复消耗体检与首屏请求。
        entry.cooldownUntilMs = if (entry.consecutiveFailures >= BREAKER_MAX_CONSECUTIVE_FAILURES) {
            entry.breakerTrips += 1
            nowMs() + breakerCooldownMs(entry.breakerTrips)
        } else {
            0L
        }
    }

    @Synchronized
    fun isCoolingDown(lineId: String, breakerEnabled: Boolean = true): Boolean {
        if (!breakerEnabled) return false
        return stats[lineId]?.cooldownUntilMs?.let { it > nowMs() } == true
    }

    @Synchronized
    fun score(lineId: String): Long {
        val entry = stats[lineId] ?: return 0L
        return entry.successes * 1_000L - entry.failures * 500L - entry.averageLatencyMs / 10
    }

    private companion object {
        /** 连续失败达到该阈值后休眠。 */
        const val BREAKER_MAX_CONSECUTIVE_FAILURES = 5
        /** 首次熔断冷却：10 分钟（对照设置页方案）。 */
        const val BREAKER_COOLDOWN_BASE_MS = 10 * 60_000L
        /** 指数退避封顶：1 小时。 */
        const val BREAKER_COOLDOWN_MAX_MS = 60 * 60_000L

        /** 第 trips 次熔断的冷却：10 → 20 → 40 → 60（封顶）分钟。 */
        fun breakerCooldownMs(trips: Int): Long {
            val shift = (trips - 1).coerceIn(0, 3)
            return minOf(BREAKER_COOLDOWN_BASE_MS shl shift, BREAKER_COOLDOWN_MAX_MS)
        }
    }
}

private data class SourceHealthStats(
    var successes: Long = 0,
    var failures: Long = 0,
    var consecutiveFailures: Int = 0,
    var averageLatencyMs: Long = 0,
    var cooldownUntilMs: Long = 0,
    /** 已熔断次数：驱动冷却时长指数退避，试成功后清零。 */
    var breakerTrips: Int = 0,
)
