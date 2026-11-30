package com.tvbox.app.domain

import com.tvbox.app.data.PinyinInitialsMatcher

/**
 * 搜索结果相关度排序（借鉴 webhtv「站点健康排序」的展示思想，做轻量版）。
 *
 * 背景：tvbox 的多源聚合搜索此前按「先到先发」把各源结果顺序拼接、跨源去重，
 * 但**不做相关度排序**——用户搜一个词时，标题恰好含该词的片、刚看过的片、
 * 更相关的片不会稳定地排在前面。这里在 ViewModel 写回 UI 前加一道纯排序：
 *
 * - 标题匹配度：精确(==) > 前缀(startsWith) > 子串(contains) > 拼音首字母 > 其它；
 * - 最近观看：在 [recentWatchKeys] 中的条目叠加 [RECENCY_BONUS]（"刚看过的排前面"）；
 * - 源健康度：可选 [sourceHealthBonus] 按 apiLineId 加权（快/成功的源略高，留作后续接
 *   站点健康学习闭环的钩子；轻量版默认不传，不影响标题+最近观看排序）。
 *
 * 设计原则：**稳定排序**（同分保持原始相对顺序，不破坏源分组顺序），**纯函数、可单测**
 * （不碰网络、不改数据、不读系统），因此可直接在测试里断言排序结果。
 *
 * 中文查询时拼音分支天然不命中（[PinyinInitialsMatcher.matches] 只对 2~12 位纯 a-z
 * 输入生效），交给 contains/startsWith 处理；拼音首字母查询（如 "bz"）则靠拼音分支召回。
 */
object SearchRelevanceRanker {

    private const val EXACT = 100
    private const val PREFIX = 60
    private const val SUBSTRING = 30
    private const val PINYIN = 15

    /**
     * 最近观看叠加分。刻意取得比档内最小分差（SUBSTRING 30 → PINYIN 15 = 15）还小，
     * 保证它只能在**同一标题档位内**把"刚看过的"提到前面，绝不会压过更相关的一档
     * （例如最近的子串匹配 30+10=40 仍低于前缀匹配 60），避免"看过的无关片压过真命中的片"。
     */
    private const val RECENCY_BONUS = 10

    /**
     * 计算单条结果相对 [query] 的相关度分（标题匹配度 + 最近观看叠加）。
     * [sourceHealthBonus] 不在这里加，交给 [rank] 统一处理，便于单独测试标题分。
     */
    fun score(query: String, movie: Movie, recentWatchKeys: Set<String>): Int {
        val q = query.trim()
        val name = movie.name.trim()
        if (q.isEmpty() || name.isEmpty()) return 0
        val titleTier = when {
            name.equals(q, ignoreCase = true) -> EXACT
            name.startsWith(q, ignoreCase = true) -> PREFIX
            name.contains(q, ignoreCase = true) -> SUBSTRING
            PinyinInitialsMatcher.matches(name, q) -> PINYIN
            else -> 0
        }
        val recency = if (watchKey(movie) in recentWatchKeys) RECENCY_BONUS else 0
        return titleTier + recency
    }

    /**
     * 把聚合结果按相关度稳定排序（分数降序，同分按原始下标升序）。
     *
     * 单条或空查询直接原样返回（无排序价值，也避免无谓的 map/sort 分配）。
     */
    fun rank(
        query: String,
        results: List<Movie>,
        recentWatchKeys: Set<String> = emptySet(),
        sourceHealthBonus: Map<String, Int> = emptyMap(),
    ): List<Movie> {
        if (results.size <= 1 || query.isBlank()) return results
        return results
            .mapIndexed { index, movie ->
                val s = score(query, movie, recentWatchKeys) +
                    (sourceHealthBonus[movie.apiLineId] ?: 0)
                Triple(index, movie, s)
            }
            .sortedWith(
                compareByDescending<Triple<Int, Movie, Int>> { it.third }
                    .thenBy { it.first }
            )
            .map { it.second }
    }

    /** 与 [WatchHistoryItem] 的键口径一致：`apiLineId` + `movieId`。 */
    fun watchKey(movie: Movie): String = "${movie.apiLineId}:${movie.id}"

    /** 供 ViewModel 用 [com.tvbox.app.domain.WatchHistoryItem] 构造最近观看键集合。 */
    fun watchKeys(items: List<WatchHistoryItem>): Set<String> =
        items.map { "${it.apiLineId}:${it.movieId}" }.toSet()
}
