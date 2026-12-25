package com.tvbox.app.data.network

import com.tvbox.app.spider.WebTvConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置页「网络诊断」只读快照单测（P2-8）：只读当前生效值，不发网络请求。
 */
class NetworkDiagnosticsTest {

    @After
    fun tearDown() {
        SubscriptionNetworkOverrides.clear()
        SubscriptionNetworkOverrides.setDohPreference("subscription")
    }

    private fun installDemo() {
        val raw = """
        {
          "spider": "./spider.jar",
          "doh": [{"name":"d","url":"https://doh.example/dns-query","ips":["1.1.1.1"]}],
          "hosts": ["static.example=93.184.216.34"],
          "proxy": [{"name":"p","hosts":["proxy.example"],"urls":[{"scheme":"http","host":"127.0.0.1","port":8080}]}],
          "headers": [{"host":"cdn.example","header":{"Referer":"https://site.example/"}}],
          "ads": ["||ads.example^"],
          "flags": ["qq", "tx"],
          "sites": [{"key":"s","name":"S","type":3,"api":"csp_Demo"}]
        }
        """.trimIndent()
        SubscriptionNetworkOverrides.install(requireNotNull(WebTvConfig.parse(raw)))
    }

    @Test
    fun rowsReportInstalledSubscriptionValues() {
        installDemo()
        val rows = NetworkDiagnostics.rows("subscription").associate { it.title to it.value }
        assertEquals(8, rows.size)
        assertTrue(rows.getValue("订阅网络段").startsWith("已加载"))
        assertTrue(rows.getValue("Hosts 覆盖").startsWith("1 条"))
        assertTrue(rows.getValue("代理规则").startsWith("1 条"))
        assertTrue(rows.getValue("请求头规则").startsWith("1 条"))
        assertTrue(rows.getValue("广告拦截").startsWith("1 条"))
        assertEquals("qq、tx", rows.getValue("平台旗标 flags"))
        assertTrue(rows.getValue("DNS over HTTPS").contains("模板 1 条"))
    }

    @Test
    fun systemDohModeMarksSubscriptionTemplatesIgnored() {
        installDemo()
        SubscriptionNetworkOverrides.setDohPreference("system")
        val doh = NetworkDiagnostics.rows("system").associate { it.title to it.value }.getValue("DNS over HTTPS")
        assertTrue(doh.contains("已忽略"))
    }

    @Test
    fun rowsReportUnconfiguredAfterClear() {
        SubscriptionNetworkOverrides.clear()
        val rows = NetworkDiagnostics.rows("subscription").associate { it.title to it.value }
        assertEquals("未配置 · 全部走系统默认网络", rows.getValue("订阅网络段"))
        assertEquals("未配置", rows.getValue("Hosts 覆盖"))
        assertEquals("未配置", rows.getValue("平台旗标 flags"))
        assertTrue(rows.getValue("DNS over HTTPS").contains("未配置"))
    }
}
