package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiLineGroupsTest {

    private fun line(id: String, name: String = "源$id") = ApiLine(id = id, name = name, baseUrls = listOf("https://$id.example"))

    private fun sub(id: String, name: String, lineIds: List<String>) = SubscriptionSource(
        id = id,
        name = name,
        url = "https://sub.example/$id.json",
        videoLineIds = lineIds,
    )

    @Test
    fun noSubscriptionsYieldsSingleBuiltinGroup() {
        val groups = groupApiLinesBySubscription(
            apiLines = listOf(line("a"), line("b")),
            subscriptionSources = emptyList(),
        )
        assertEquals(1, groups.size)
        assertEquals(BUILTIN_GROUP_LABEL, groups[0].label)
        assertEquals(false, groups[0].isSubscription)
        assertNull(groups[0].subscriptionId)
        assertEquals(listOf("a", "b"), groups[0].lines.map { it.id })
    }

    @Test
    fun subscriptionLinesAreGroupedByEntryOrder() {
        val groups = groupApiLinesBySubscription(
            apiLines = listOf(line("b1"), line("a1"), line("a2"), line("x")),
            subscriptionSources = listOf(
                sub("s1", "XC.json", listOf("a1", "a2")),
                sub("s2", "仓库源", listOf("b1")),
            ),
        )
        assertEquals(3, groups.size)
        // 默认组在最前：未被订阅覆盖的内置/自定义源。
        assertEquals(BUILTIN_GROUP_LABEL, groups[0].label)
        assertEquals(listOf("x"), groups[0].lines.map { it.id })
        assertEquals("XC.json", groups[1].label)
        assertEquals("s1", groups[1].subscriptionId)
        assertEquals(listOf("a1", "a2"), groups[1].lines.map { it.id })
        assertEquals("仓库源", groups[2].label)
        assertEquals(listOf("b1"), groups[2].lines.map { it.id })
    }

    @Test
    fun sameLineIdInTwoSubscriptionsIsOnlyAssignedOnce() {
        val groups = groupApiLinesBySubscription(
            apiLines = listOf(line("dup"), line("own")),
            subscriptionSources = listOf(
                sub("s1", "先导入", listOf("dup")),
                sub("s2", "后导入", listOf("dup", "own")),
            ),
        )
        // s2 只拿到 own；dup 归 s1。默认组为空时不生成空组（与 staleSubscriptionLineIdsAreSkipped 同一口径）。
        assertEquals(2, groups.size)
        assertEquals(listOf("dup"), groups[0].lines.map { it.id })
        assertEquals(listOf("own"), groups[1].lines.map { it.id })
    }

    @Test
    fun staleSubscriptionLineIdsAreSkipped() {
        val groups = groupApiLinesBySubscription(
            apiLines = listOf(line("alive")),
            subscriptionSources = listOf(sub("s1", "已删源订阅", listOf("dead1", "dead2"))),
        )
        // 订阅的线路全部失效：不出空组，alive 落入默认组。
        assertEquals(1, groups.size)
        assertEquals(BUILTIN_GROUP_LABEL, groups[0].label)
        assertEquals(listOf("alive"), groups[0].lines.map { it.id })
    }

    @Test
    fun filterBuiltinKeepsOnlyDefaultGroup() {
        val groups = groupApiLinesBySubscription(
            apiLines = listOf(line("a"), line("b")),
            subscriptionSources = listOf(sub("s1", "XC", listOf("b"))),
        )
        val builtin = filterApiLineGroups(groups, ApiLineFilter.Builtin)
        assertEquals(1, builtin.size)
        assertEquals(BUILTIN_GROUP_LABEL, builtin[0].label)
        assertEquals(listOf("a"), builtin[0].lines.map { it.id })
    }

    @Test
    fun filterSubscriptionKeepsOnlyThatGroup() {
        val groups = groupApiLinesBySubscription(
            apiLines = listOf(line("a"), line("b"), line("c")),
            subscriptionSources = listOf(
                sub("s1", "XC", listOf("b")),
                sub("s2", "其它", listOf("c")),
            ),
        )
        val onlyS1 = filterApiLineGroups(groups, ApiLineFilter.Subscription("s1"))
        assertEquals(1, onlyS1.size)
        assertEquals("s1", onlyS1[0].subscriptionId)
        assertEquals(listOf("b"), onlyS1[0].lines.map { it.id })
    }

    @Test
    fun filterAllReturnsGroupsAsIs() {
        val groups = groupApiLinesBySubscription(
            apiLines = listOf(line("a")),
            subscriptionSources = listOf(sub("s1", "XC", listOf("a"))),
        )
        assertTrue(filterApiLineGroups(groups, ApiLineFilter.All).size >= 1)
    }
}
