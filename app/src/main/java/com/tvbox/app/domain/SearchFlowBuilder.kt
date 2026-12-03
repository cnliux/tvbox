package com.tvbox.app.domain

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 一次搜索会话的增量状态，ViewModel 直接据此写回 UI state。
 *
 * 与 [MultiSourceSearchUpdate] 的区别：这里已经跨源去重合并成最终扁平列表，
 * 并保留「按源分组」的原始快照（手机端分组展示用）。
 */
data class SearchEmission(
    val results: List<Movie>,
    val resultsBySource: Map<String, List<Movie>>,
    val completedSources: Int,
    val totalSources: Int,
    /**
     * 本轮失败的来源数：搜索流抛异常，或主候选一个回包都没有（无可用源）。
     * 部分失败仍按已有结果展示，仅「无结果且有失败」时才进入错误态。
     */
    val failedSources: Int = 0,
    /**
     * 实际生效的搜索词（拼音首字母被扩展成中文时与用户输入不同）：
     * 例如输入 `bz` 实际搜的是「宝珠」。UI 据此在结果区顶部回显，
     * 避免用户看到一堆「宝珠…」结果却以为搜错了词。
     */
    val effectiveKeyword: String = "",
)

/**
 * 把搜索快照翻译成用户可读的错误文案；无失败返回 null。
 *
 * 仓库层会把单源失败折叠成空列表，无法区分「没有结果」和「全部失败」，
 * 失败信号只能来自搜索流本身（异常 / 零回包），在这里统一翻译。
 */
fun searchErrorForEmission(emission: SearchEmission): String? {
    if (emission.failedSources <= 0) return null
    return if (emission.results.isEmpty()) {
        "所有视频源搜索失败（${emission.failedSources} 个来源未返回），请检查网络后重试"
    } else {
        "${emission.failedSources} 个视频源搜索失败，已展示其余来源结果"
    }
}

/**
 * 把「单个查询词」构建成可取消的冷搜索流（S5-27）。
 *
 * 职责（与旧 ViewModel.submitSearch 内联逻辑等价，但提升为纯 Flow）：
 * 1. 拼音首字母（如 xclf）先扩展为候选中文片名，多候选并行搜索以缩短总延迟；
 * 2. 全部候选的结果都并入同一列表（v1.0.84 起不再「主候选命中就丢弃其他候选」）：
 *    `bz` 的完全档「宝珠」与前缀档「宝珠传奇」都要能出现，排序交给相关度排序器；
 * 3. 增量结果按 (apiLineId, movieId) 去重合并后逐个发射；
 * 4. 来源失败（搜索流异常或主候选零回包）计入 failedSources，
 *    供 UI 区分「没有结果」与「全部失败」（PD-3）。
 *
 * 关键点：返回的是**冷流且可取消**。上游 `flatMapLatest` 在 query 变化时会取消本流，
 * 从而保证「输 a → 立刻改 ab → 立刻改 abc」三个并发搜索中，旧搜索的迟到回包不会
 * 覆盖新搜索的结果（用户投诉「搜索很蠢 / 结果闪一下跳回无关内容」的根因）。
 *
 * [search] 是对仓库搜索的抽象：`suspend (apiLineId, page, keyword) -> Flow<MultiSourceSearchUpdate>`。
 * 测试时注入假实现即可复现乱序回包并断言最终态 = 最后一个 query 的结果。
 */
fun buildSearchFlow(
    query: String,
    selectedApiLineId: String,
    expandInitials: suspend (String, Int) -> List<String>,
    suggestionCount: Int,
    search: suspend (apiLineId: String, page: Int, keyword: String) -> Flow<MultiSourceSearchUpdate>,
): Flow<SearchEmission> = channelFlow {
    val keywords = expandInitials(query, suggestionCount)
        .ifEmpty { listOf(query) }
        .distinct()
    var mergedResults: List<Movie> = emptyList()
    var mergedBySource: Map<String, List<Movie>> = emptyMap()
    // 增量合并会话级复用去重集合：搜索过程中结果只增不减，不必每条回包重建几百个 key 字符串。
    // 与 mergedResults / mergedBySource 一样只在 mergeMutex 内读写。
    val mergedKeys = HashSet<String>()
    val mergedKeysBySource = HashMap<String, MutableSet<String>>()
    var totalSources = 0
    var lastCompletedSources = 0
    val failedSources = AtomicInteger(0)
    // 实际产出结果的第一个关键词：拼音首字母被扩展时（bz → 宝珠）回显给 UI，
    // 让用户知道「搜的是宝珠，不是 bz 这个字符串」。多候选并发，用原子引用保证可见性。
    val effectiveKeyword = java.util.concurrent.atomic.AtomicReference("")
    // 多候选 launch 会并发 collect；合并状态必须在同一把锁内 read-modify-write，
    // 否则在 Default/IO 调度器上会丢失回包。持锁只生成快照，send 在锁外挂起。
    val mergeMutex = Mutex()
    coroutineScope {
        keywords.forEachIndexed { index, keyword ->
            launch {
                var updates = 0
                try {
                    search(selectedApiLineId, 1, keyword).collect { update ->
                        updates++
                        // v1.0.84：不再「主候选一命中就丢弃其他候选」。
                        // 拼音首字母（bz）的完全档通常只有「宝珠」一部，前缀档的
                        // 「宝珠传奇 / 宝珠电视剧」才是用户想一起看到的同类片；
                        // 丢掉低优先候选会让结果区只剩孤零零一部片。
                        // 结果顺序由 ViewModel 的 SearchRelevanceRanker 收敛，
                        // 精确命中仍排最前，不依赖回包时序。
                        val emission = mergeMutex.withLock {
                            totalSources = maxOf(totalSources, update.totalSources)
                            lastCompletedSources = maxOf(lastCompletedSources, update.completedSources)
                            if (update.movies.isNotEmpty() && effectiveKeyword.get().isEmpty()) {
                                effectiveKeyword.set(keyword)
                            }
                            mergedResults = mergeMoviesBySourceAndId(mergedResults, update.movies, mergedKeys)
                            mergedBySource = mergeMoviesBySourceMap(
                                mergedBySource,
                                update.moviesBySource,
                                mergedKeysBySource,
                            )
                            SearchEmission(
                                results = mergedResults,
                                resultsBySource = mergedBySource,
                                completedSources = update.completedSources,
                                totalSources = maxOf(totalSources, update.completedSources),
                                failedSources = failedSources.get(),
                                effectiveKeyword = effectiveKeyword.get(),
                            )
                        }
                        // channelFlow 允许多个 launch 子协程并发 send；外层取消时自动关闭通道，
                        // 这正是 flatMapLatest 切换 query 时取消旧搜索的语义来源。
                        send(emission)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Throwable) {
                    // PD-3：仓库层把单源失败折叠成空列表，异常是这里唯一的失败信号。
                    failedSources.incrementAndGet()
                    return@launch
                }
                // 主候选一个回包都没有：视为「无可用源」，同样计入失败。
                if (index == 0 && updates == 0) failedSources.incrementAndGet()
            }
        }
    }
    // 全部候选结束后若存在失败，补发最终快照，让 UI 拿到 failedSources 判定错误态。
    val failed = failedSources.get()
    if (failed > 0) {
        send(
            SearchEmission(
                results = mergedResults,
                resultsBySource = mergedBySource,
                completedSources = lastCompletedSources,
                totalSources = totalSources,
                failedSources = failed,
                effectiveKeyword = effectiveKeyword.get(),
            )
        )
    }
}

/** 每源原始结果按 (apiLineId, movieId) 去重合并；源与源之间互不干扰，保留各源分组。 */
internal fun mergeMoviesBySourceMap(
    existing: Map<String, List<Movie>>,
    incoming: Map<String, List<Movie>>,
    seenBySource: MutableMap<String, MutableSet<String>> = HashMap(),
): Map<String, List<Movie>> {
    if (incoming.isEmpty()) return existing
    val merged = existing.toMutableMap()
    incoming.forEach { (sourceId, movies) ->
        val seen = seenBySource.getOrPut(sourceId) {
            merged[sourceId].orEmpty().mapTo(HashSet()) { movieIdentityKey(it) }
        }
        merged[sourceId] = mergeMoviesBySourceAndId(merged[sourceId].orEmpty(), movies, seen)
    }
    return merged
}
