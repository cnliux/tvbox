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
 *   比较前对两侧做空白归一化（去掉全部空白字符），带空格的源标题也能命中；
 * - 相关度过滤：[filterRelevant] 剔除标题与查询词零命中的模糊召回（借鉴 webhtv/
 *   FongMi「精准命中优先」），全部不命中时原样返回保召回；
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

    /** 标题匹配档位分值：精确 > 前缀 > 子串 > 拼音完全一致 > 拼音前缀 > 不相关(0)。公开供测试断言。 */
    const val EXACT_TIER = 100
    const val PREFIX_TIER = 60
    const val SUBSTRING_TIER = 30
    /** 片名首字母序列与查询词**完全相等**（`bz` → 宝珠），比只有前缀更可信。 */
    const val PINYIN_EXACT_TIER = 24
    const val PINYIN_TIER = 15

    private const val EXACT = EXACT_TIER
    private const val PREFIX = PREFIX_TIER
    private const val SUBSTRING = SUBSTRING_TIER
    private const val PINYIN_EXACT = PINYIN_EXACT_TIER
    private const val PINYIN = PINYIN_TIER

    /**
     * 最近观看叠加分。刻意取得比档内最小分差（SUBSTRING 30 → PINYIN 15 = 15）还小，
     * 保证它只能在**同一标题档位内**把"刚看过的"提到前面，绝不会压过更相关的一档
     * （例如最近的子串匹配 30+10=40 仍低于前缀匹配 60），避免"看过的无关片压过真命中的片"。
     */
    private const val RECENCY_BONUS = 10

    /** 计数排序的分数跨度上限；档位分 + 最近观看 + 源权重通常远小于此值。 */
    private const val MAX_SCORE_BUCKETS = 512

    /**
     * 计算单条结果相对 [query] 的相关度分（标题匹配度 + 最近观看叠加）。
     * [sourceHealthBonus] 不在这里加，交给 [rank] 统一处理，便于单独测试标题分。
     */
    fun score(query: String, movie: Movie, recentWatchKeys: Set<String>): Int {
        if (query.trim().isEmpty() || movie.name.trim().isEmpty()) return 0
        val recency = if (watchKey(movie) in recentWatchKeys) RECENCY_BONUS else 0
        return titleTier(query, movie.name) + recency
    }

    /**
     * 标题匹配档位：精确(100) > 前缀(60) > 子串(30) > 拼音完全一致(24) > 拼音前缀(15) > 不相关(0)。
     * 比较前对查询与标题做空白归一化（去掉全部空白字符）：很多源的标题/简介带空格
     * 或间隔号（如「庆 余年」），不做归一化会把本该命中的结果判成不相关。
     *
     * 拼音为何分两档：`bz` 同时命中「宝珠」(bz) 与「宝珠传奇」(bzcq)，但用户搜缩写时
     * 想找的是**整名就是这两个音**的那部片；同档会让「宝珠传奇」仅因源返回顺序压过「宝珠」。
     */
    internal fun titleTier(query: String, title: String): Int =
        titleTierWithNormalizedQuery(query.trim().removeWhitespace(), title)

    /** [normalizedQuery] 必须与 [titleTier] 的查询结果同口径（trim + 去空白）。 */
    private fun titleTierWithNormalizedQuery(normalizedQuery: String, title: String): Int {
        val name = title.trim().removeWhitespace()
        if (normalizedQuery.isEmpty() || name.isEmpty()) return 0
        return when {
            name.equals(normalizedQuery, ignoreCase = true) -> EXACT
            name.startsWith(normalizedQuery, ignoreCase = true) -> PREFIX
            name.contains(normalizedQuery, ignoreCase = true) -> SUBSTRING
            // 拼音完全一致：片名首字母序列长度与查询词一致且以它开头。
            PinyinInitialsMatcher.matchesExact(name, normalizedQuery) -> PINYIN_EXACT
            PinyinInitialsMatcher.matches(name, normalizedQuery) -> PINYIN
            else -> 0
        }
    }

    private fun String.removeWhitespace(): String = buildString(length) {
        for (c in this@removeWhitespace) if (!c.isWhitespace()) append(c)
    }

    /**
     * 相关度过滤（借鉴 webhtv/FongMi「精准命中优先」的搜索展示）：
     * 只保留标题与查询词有命中（档位 > 0）的结果，剔除标题完全不沾边的
     * 模糊召回（多源聚合时各源自带的松散匹配）。全部不命中时原样返回，
     * 保证搜索召回不丢失——宁可通过，也不把整个结果区清空。
     *
     * 与 [rank] 配套使用：先过滤再排序，UI 上“搜索结果 N 个”即为相关命中数。
     */
    fun filterRelevant(query: String, results: List<Movie>): List<Movie> {
        if (results.size <= 1 || query.isBlank()) return results
        val relevant = results.filter { titleTier(query, it.name) > 0 }
        return if (relevant.isEmpty()) results else relevant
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

    /**
     * 搜索写回 UI 的合并入口：等价于 `rank(query, filterRelevant(query, results), recentWatchKeys,
     * sourceHealthBonus)`，但每条结果只做一次标题归一化。
     *
     * 低端电视盒子上每回源都会触发一次全量重排，老链路会为每个条目算两遍 titleTier
     * （过滤一遍、排序一遍），每遍都重新构造查询词与片名的归一化字符串；这里把档位一次
     * 算出并复用，再用稳定计数排序（分数跨度小）替代 Triple + O(N log N) 比较。
     * 全部不命中时沿用 [filterRelevant] 的保召回策略：原样保留所有结果。
     */
    fun filterAndRank(
        query: String,
        results: List<Movie>,
        recentWatchKeys: Set<String> = emptySet(),
        sourceHealthBonus: Map<String, Int> = emptyMap(),
    ): List<Movie> {
        if (results.size <= 1 || query.isBlank()) return results
        val normalizedQuery = query.trim().removeWhitespace()
        if (normalizedQuery.isEmpty()) return results

        val size = results.size
        val scores = IntArray(size)
        val relevant = BooleanArray(size)
        var anyRelevant = false
        var minScore = Int.MAX_VALUE
        var maxScore = Int.MIN_VALUE
        for (i in results.indices) {
            val movie = results[i]
            val tier = titleTierWithNormalizedQuery(normalizedQuery, movie.name)
            relevant[i] = tier > 0
            if (tier > 0) anyRelevant = true
            // 与 [score] 同口径：空片名直接 0 分，避免拼音/最近观看给它意外加权。
            val score = if (movie.name.trim().isEmpty()) {
                0
            } else {
                tier +
                    (if (watchKey(movie) in recentWatchKeys) RECENCY_BONUS else 0) +
                    (sourceHealthBonus[movie.apiLineId] ?: 0)
            }
            scores[i] = score
            if (score < minScore) minScore = score
            if (score > maxScore) maxScore = score
        }

        var keptCount = 0
        val kept = IntArray(size)
        for (i in results.indices) {
            if (!anyRelevant || relevant[i]) kept[keptCount++] = i
        }
        if (keptCount == size && !needsReorder(kept, scores)) return results

        // 分数档位有限（0~100 + 最近观看 10 + 健康度权重），用小跨度计数排序：
        // counts 保存「该分数段的起始下标」，从高分桶往低分桶累加得到；
        // 再按原顺序落位，同分时天然保持原始相对顺序（稳定排序，分数降序）。
        val span = maxScore - minScore + 1
        if (span in 1..MAX_SCORE_BUCKETS) {
            val counts = IntArray(span)
            for (i in 0 until keptCount) counts[scores[kept[i]] - minScore]++
            var nextOffset = 0
            for (bucket in span - 1 downTo 0) {
                val count = counts[bucket]
                counts[bucket] = nextOffset
                nextOffset += count
            }
            val ordered = arrayOfNulls<Movie>(keptCount)
            for (i in 0 until keptCount) {
                val index = kept[i]
                val bucket = scores[index] - minScore
                ordered[counts[bucket]++] = results[index]
            }
            val output = ArrayList<Movie>(keptCount)
            for (movie in ordered) output.add(movie!!)
            return output
        }
        // 自定义健康度权重跨度异常大时回退到比较排序，仍保持分数降序 + 原下标升序。
        return kept.take(keptCount)
            .sortedWith { a, b ->
                val byScore = scores[b].compareTo(scores[a])
                if (byScore != 0) byScore else a.compareTo(b)
            }
            .map { results[it] }
    }

    /** 已按分数降序时直接复用原列表，省掉一次数组分配。 */
    private fun needsReorder(kept: IntArray, scores: IntArray): Boolean {
        for (i in 1 until kept.size) {
            if (scores[kept[i]] > scores[kept[i - 1]]) return true
        }
        return false
    }

    /** 与 [WatchHistoryItem] 的键口径一致：`apiLineId` + `movieId`。 */
    fun watchKey(movie: Movie): String = "${movie.apiLineId}:${movie.id}"

    /** 供 ViewModel 用 [com.tvbox.app.domain.WatchHistoryItem] 构造最近观看键集合。 */
    fun watchKeys(items: List<WatchHistoryItem>): Set<String> =
        items.map { "${it.apiLineId}:${it.movieId}" }.toSet()
}
