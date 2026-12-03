package com.tvbox.app.domain

import com.tvbox.app.data.PinyinInitialsMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SearchRelevanceRanker] 相关度排序单测：标题档位、最近观看叠加、拼音召回、
 * 稳定排序与钩子（源健康度）。纯逻辑，不碰网络/系统。
 */
class SearchRelevanceRankerTest {

    private fun movie(name: String, id: Int, apiLineId: String = "a") = Movie(
        id = id,
        apiLineId = apiLineId,
        apiLineName = apiLineId,
        name = name,
        typeId = 1,
        typeName = "电视剧",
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
    )

    private val idsOf: (List<Movie>) -> List<String> = { it.map { m -> m.name } }

    @Test
    fun titleTiersOrderExactPrefixSubstringNone() {
        val results = listOf(
            movie("大宋之庆余年", 3),  // 子串
            movie("庆余年", 1),        // 精确
            movie("三体", 4),          // 无命中
            movie("庆余年2", 2),       // 前缀
        )
        val ranked = SearchRelevanceRanker.rank("庆余年", results)
        assertEquals(listOf("庆余年", "庆余年2", "大宋之庆余年", "三体"), idsOf(ranked))
    }

    @Test
    fun recencyOnlyNudgesWithinSameTier() {
        // 前缀命中(60) 排最前；两个子串命中同档(30)，其中"少年庆余年"是最近观看 → +10=40，
        // 在子串档内提到非最近观看的"大宋之庆余年"(30)之前，但不会压过前缀命中。
        val results = listOf(
            movie("庆余年2", 2),        // 前缀 60
            movie("大宋之庆余年", 3),    // 子串 30
            movie("少年庆余年", 4),      // 子串 30 + 最近观看 10 = 40
        )
        val recent = setOf("a:4")
        val ranked = SearchRelevanceRanker.rank("庆余年", results, recentWatchKeys = recent)
        assertEquals(listOf("庆余年2", "少年庆余年", "大宋之庆余年"), idsOf(ranked))
    }

    @Test
    fun pinyinInitialsQueryRecallsMatchingTitles() {
        // "bz" 是纯字母 2 位：宝珠传奇(bzcq) 命中拼音档；三体(st) 不命中。
        assertTrue(PinyinInitialsMatcher.matches("宝珠传奇", "bz"))
        val results = listOf(movie("三体", 2), movie("宝珠传奇", 1))
        val ranked = SearchRelevanceRanker.rank("bz", results)
        assertEquals(listOf("宝珠传奇", "三体"), idsOf(ranked))
    }

    @Test
    fun blankQueryOrSingleItemReturnsAsIs() {
        val two = listOf(movie("三体", 1), movie("庆余年", 2))
        assertTrue(SearchRelevanceRanker.rank("   ", two) === two)
        val single = listOf(movie("三体", 1))
        assertTrue(SearchRelevanceRanker.rank("三体", single) === single)
    }

    @Test
    fun sourceHealthBonusBreaksTiesBySource() {
        // 两个子串命中同档(30)；健康度更高的源(fast +20)把该源结果提到同档更前。
        val a = movie("大宋之庆余年", 3, apiLineId = "fast")
        val b = movie("少年庆余年", 4, apiLineId = "slow")
        val ranked = SearchRelevanceRanker.rank(
            query = "庆余年",
            results = listOf(b, a),
            sourceHealthBonus = mapOf("fast" to 20, "slow" to 0),
        )
        assertEquals(listOf("大宋之庆余年", "少年庆余年"), idsOf(ranked))
    }

    @Test
    fun watchKeysBuildsLineMoviePair() {
        val item = WatchHistoryItem(
            movieId = 42,
            apiLineId = "ruyi",
            movieName = "x",
            posterUrl = "",
            typeName = "",
            remarks = "",
            sourceIndex = 0,
            sourceName = "",
            episodeIndex = 0,
            episodeTitle = "",
            episodeUrl = "",
            positionMs = 0L,
            durationMs = 0L,
            updatedAtEpochMs = 0L,
        )
        assertEquals(setOf("ruyi:42"), SearchRelevanceRanker.watchKeys(listOf(item)))
    }

    @Test
    fun filterRelevantDropsZeroHitResults() {
        // 标题与查询词零命中的模糊召回被剔除；命中的保持原相对顺序。
        val results = listOf(
            movie("三体", 1),
            movie("庆余年", 2),
            movie("狂飙", 3),
            movie("庆余年2", 4),
        )
        val filtered = SearchRelevanceRanker.filterRelevant("庆余年", results)
        assertEquals(listOf("庆余年", "庆余年2"), idsOf(filtered))
    }

    @Test
    fun filterRelevantKeepsAllWhenNothingMatches() {
        // 全部不命中时原样返回：宁可保留模糊召回，也不把结果区清空。
        val results = listOf(movie("三体", 1), movie("狂飙", 2))
        assertTrue(SearchRelevanceRanker.filterRelevant("庆余年", results) === results)
    }

    @Test
    fun filterRelevantPassesThroughBlankQueryOrSingleItem() {
        val two = listOf(movie("三体", 1), movie("狂飙", 2))
        assertTrue(SearchRelevanceRanker.filterRelevant("  ", two) === two)
        val single = listOf(movie("三体", 1))
        assertTrue(SearchRelevanceRanker.filterRelevant("三体", single) === single)
    }

    @Test
    fun filterAndRankMatchesFilterThenRank() {
        // 合并入口必须与旧的「先过滤、再排序」完全等价：档位、最近观看、
        // 源健康加权、全不命中保召回、空白查询/单项直通都要保持。
        val results = listOf(
            movie("三体", 1, apiLineId = "slow"),
            movie("庆余年", 2, apiLineId = "fast"),
            movie("大宋之庆余年", 3, apiLineId = "slow"),
            movie("少年庆余年", 4, apiLineId = "fast"),
            movie("宝珠传奇", 5, apiLineId = "fast"),
        )
        val recent = setOf("slow:3", "fast:4")
        val bonus = mapOf("fast" to 20, "slow" to 0)
        for (query in listOf("庆余年", "bz", "不存在的片名", "  ")) {
            val expected = SearchRelevanceRanker.rank(
                query,
                SearchRelevanceRanker.filterRelevant(query, results),
                recent,
                bonus,
            )
            val actual = SearchRelevanceRanker.filterAndRank(query, results, recent, bonus)
            assertEquals("query=$query", idsOf(expected), idsOf(actual))
        }
        val single = listOf(results.first())
        assertTrue(SearchRelevanceRanker.filterAndRank("三体", single) === single)
    }

    @Test
    fun whitespaceInTitleOrQueryStillMatches() {
        // 源标题/查询词带空格：归一化后仍按精确/前缀/子串命中。
        assertEquals(SearchRelevanceRanker.EXACT_TIER, SearchRelevanceRanker.titleTier("庆余年", "庆 余年"))
        assertEquals(SearchRelevanceRanker.PREFIX_TIER, SearchRelevanceRanker.titleTier("庆 余年", "庆余年2"))
        assertEquals(SearchRelevanceRanker.SUBSTRING_TIER, SearchRelevanceRanker.titleTier("庆余年", "大宋之庆余年"))
        assertEquals(0, SearchRelevanceRanker.titleTier("庆余年", "三体"))
    }

    /**
     * v1.0.82 回归：用户搜 `bz` 期望看到「宝珠」。
     *
     * 这条链路有两段：联想把 `bz` 扩展成「宝珠」，再用中文去搜。
     * 中文查询时 titleTier 走 contains 分支，「宝珠」「宝珠传奇」都能命中并被排到前面；
     * 而 `bz` 这类纯字母查询在过滤/排序后不会误删这些结果。
     */
    @Test
    fun pinyinInitialsKeepsBaoZhuFamilyInResults() {
        val results = listOf(
            movie("三体", 1),
            movie("宝珠传奇", 2),
            movie("宝珠", 3),
            movie("狂飙", 4),
        )

        // 中文候选（联想扩展后的实际搜索词）：「宝珠」精确命中排最前。
        val rankedByChinese = SearchRelevanceRanker.rank("宝珠", results)
        assertEquals("宝珠", rankedByChinese.first().name)
        assertEquals(listOf("宝珠", "宝珠传奇", "三体", "狂飙"), idsOf(rankedByChinese))

        // 纯字母查询：拼音档仍把两部「宝珠…」提到不命中的片前面。
        val rankedByInitials = SearchRelevanceRanker.rank("bz", results)
        assertEquals(listOf("宝珠", "宝珠传奇"), idsOf(rankedByInitials.take(2)))
    }
}
