package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.82 回归：`bz` 必须能召回「宝珠」。
 *
 * 旧实现只用 360 建议，360 对 `bz` 返回「b站 / 壁纸」，扩展出的关键词里没有「宝珠」，
 * 搜索自然空手而归。这里锁定三件事：
 * 1. 影视垂直源（爱奇艺/腾讯）的解析结果里能拿到「宝珠」；
 * 2. 首字母候选必须经过 `startsWith` 校验，`b站`「壁纸」这类词被剔除；
 * 3. 候选排序把「首字母完全等于查询词」的片名排最前。
 */
class SearchKeywordExpanderInitialsTest {

    @Test
    fun `爱奇艺联想解析出宝珠`() {
        val raw = """
            {"code":"A00000","data":[
              {"name":"宝珠","normalize_query":"宝珠","match_part":"0,2"},
              {"name":"宝珠电视剧","normalize_query":"宝珠电视剧","match_part":"0,3"},
              {"name":"奔跑吧大湾区篇","normalize_query":"奔跑吧大湾区篇","match_part":"0,1"}
            ]}
        """.trimIndent()

        val titles = parseIqiyiSuggestions(raw)

        assertTrue("应解析出宝珠，实际 $titles", titles.contains("宝珠"))
        // 「奔跑吧大湾区篇」是 b 开头的无关召回，不应出现在候选里（它首字母是 bpgdqw，以 b 开头会被保留，
        // 但「宝珠」必须先于它）。
        assertEquals("宝珠", titles.first())
    }

    @Test
    fun `腾讯联想从 actionArgs 提取片名`() {
        val raw = """
            {"data":{"search_data":{"vecGroupData":[{"group_data":[
              {"action":{"actionArgs":{"search_keyword":{"strVal":"宝珠"}}}},
              {"action":{"actionArgs":{"search_keyword":{"strVal":"宝珠电视剧"}}}},
              {"cell_info":{"title":"兵自风中来"}}
            ]}]}}}
        """.trimIndent()

        val titles = parseTencentSuggestions(raw)

        assertTrue(titles.contains("宝珠"))
        assertTrue(titles.contains("兵自风中来"))
    }

    @Test
    fun `完全档排最前且带出同系列片`() {
        // v1.0.84 回归：用户搜 bz 期望看到「宝珠」，也期望看到「宝珠传奇」这类同系列。
        // 只取完全档会让结果区只剩孤零零一部片（用户反馈「只显示宝珠」）。
        val selected = selectInitialCandidates(
            candidates = listOf("宝珠传奇", "宝珠", "宝珠之驯夫记"),
            query = "bz",
            limit = 3,
        )

        assertEquals(listOf("宝珠", "宝珠传奇", "宝珠之驯夫记"), selected)
    }

    @Test
    fun `同首字母的无关片不挤掉同系列`() {
        // 「不忠」首字母也是 bz，但它与「宝珠」毫无关系。
        // 若按「完全档优先」，它会挤掉同系列的「宝珠代露娃」，
        // 用户看到的仍然是「搜 bz 只有宝珠」。
        val selected = selectInitialCandidates(
            candidates = listOf("宝珠", "不忠", "宝珠代露娃", "兵自风中來"),
            query = "bz",
            limit = 3,
        )

        assertEquals(listOf("宝珠", "宝珠代露娃", "不忠"), selected)
    }

    @Test
    fun `没有完全档时退到前缀档并排短名在前`() {
        val selected = selectInitialCandidates(
            candidates = listOf("宝珠之驯夫记", "宝珠传奇"),
            query = "bz",
            limit = 3,
        )

        assertEquals(listOf("宝珠传奇", "宝珠之驯夫记"), selected)
    }

    @Test
    fun `分档顺序决定候选优先级`() {
        val candidates = listOf("宝珠", "宝珠电视剧", "b站", "壁纸", "宝珠传奇")

        val selected = selectInitialCandidates(candidates, "bz", limit = 6)

        // 主片名「宝珠」→ 同系列（宝珠电视剧 / 宝珠传奇，字面以宝珠开头）
        // → 其余完全档（b站 / 壁纸，首字母同为 bz 但无关）。
        assertEquals(listOf("宝珠", "宝珠传奇", "宝珠电视剧", "b站", "壁纸"), selected)
    }

    @Test
    fun `候选数量受 limit 约束`() {
        // 每个候选都要对全部视频源各发一轮，limit 是防止扇出失控的硬上限。
        val selected = selectInitialCandidates(
            candidates = listOf("宝珠", "宝珠传奇", "宝珠电视剧", "宝珠之驯夫记"),
            query = "bz",
            limit = 3,
        )
        assertEquals(3, selected.size)
        assertEquals("宝珠", selected.first())
    }

    @Test
    fun `真实片名排在站点名之前`() {
        // 生产顺序由来源决定：影视源（爱奇艺/腾讯）在前、360 垫底，
        // 所以「宝珠」总是先于 360 给出的「b站」，候选被 limit 截断时留下的是片名。
        val selected = selectInitialCandidates(listOf("宝珠", "b站"), "bz", limit = 1)
        assertEquals(listOf("宝珠"), selected)
    }

    @Test
    fun `严格档为空时放宽为包含命中`() {
        // 片名带英文前缀时首字母序列是 "thebz"，不以 bz 开头但包含 bz：
        // 严格档为空的情况下放宽为包含命中，避免「明明能拼出来却一个都不给」。
        val selected = selectInitialCandidates(
            candidates = listOf("The宝珠"),
            query = "bz",
            limit = 3,
        )

        assertEquals(listOf("The宝珠"), selected)
    }

    @Test
    fun `非字母查询不触发首字母扩展`() {
        assertFalse(isPinyinInitialQuery("宝珠"))
        assertFalse(isPinyinInitialQuery("b"))
        assertTrue(isPinyinInitialQuery("bz"))
        assertTrue(isPinyinInitialQuery("xclf"))
    }

    @Test
    fun `多源候选按源优先级去重合并`() {
        val merged = mergeCandidates(
            listOf(
                listOf("宝珠", "宝珠电视剧"),
                listOf("宝珠", "宝珠传奇"),
                listOf("壁纸"),
            ),
        )

        assertEquals(listOf("宝珠", "宝珠电视剧", "宝珠传奇", "壁纸"), merged)
    }
}