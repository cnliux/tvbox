package com.tvbox.app.platformlive

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [PlDouyuSite.orderCdnsForPlayback] 回归测试：对齐 pure_live getPlayQualites 的
 * 「非 scdn 边缘优先、scdn* 排后」，且不破坏其余相对顺序。
 */
class PlDouyuSiteCdnOrderTest {

    @Test
    fun `puts scdn edges after non-scdn edges`() {
        val cdns = listOf("scdnculinsy", "hw-h5", "scdncuanhhf", "hs-h5")
        assertEquals(
            listOf("hw-h5", "hs-h5", "scdnculinsy", "scdncuanhhf"),
            PlDouyuSite.orderCdnsForPlayback(cdns),
        )
    }

    @Test
    fun `keeps original order when all edges are non-scdn`() {
        val cdns = listOf("hw-h5", "hs-h5")
        assertEquals(cdns, PlDouyuSite.orderCdnsForPlayback(cdns))
    }

    @Test
    fun `keeps original order when all edges are scdn`() {
        val cdns = listOf("scdnculinsy", "scdncuanhhf")
        assertEquals(cdns, PlDouyuSite.orderCdnsForPlayback(cdns))
    }

    @Test
    fun `handles empty input`() {
        assertEquals(emptyList<String>(), PlDouyuSite.orderCdnsForPlayback(emptyList()))
    }
}
