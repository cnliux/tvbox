package com.tvbox.app.data.network

import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-03：验证 [RedirectTrackingInterceptor] 链路真正调用了 mustWarn / mustRecomputeUa，
 * 且跨站/降级时按目标 host 重算请求头 UA。用假网络拦截器返回 3xx，不发起真实请求。
 */
class RedirectTrackingTest {

    private fun fakeResponse(request: Request, code: Int, location: String? = null): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Found")
            .apply { if (location != null) header("Location", location) }
            .body("".toResponseBody())
            .build()

    /** 假网络：第一次请求返回 302 到 [redirectTo]，后续请求返回 200，并记录每次请求的 UA 与 URL。 */
    private fun clientWithRedirect(
        tracker: RedirectTracker,
        redirectTo: String,
        uaForHost: (String) -> String = { "RECOMPUTED" },
        seenUas: MutableList<String>,
        seenUrls: MutableList<String> = mutableListOf(),
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(
            RedirectTrackingInterceptor(
                onRedirect = tracker::recordHop,
                uaForHost = uaForHost,
            ),
        )
        .addInterceptor(object : Interceptor {
            private var first = true

            override fun intercept(chain: Interceptor.Chain): Response {
                val request = chain.request()
                seenUas.add(request.header("User-Agent").orEmpty())
                seenUrls.add(request.url.toString())
                return if (first) {
                    first = false
                    fakeResponse(request, 302, redirectTo)
                } else {
                    fakeResponse(request, 200)
                }
            }
        })
        .build()

    @Test
    fun `跨站跳转累计告警与重算并改写下一跳UA`() {
        val tracker = RedirectTracker()
        val seenUas = mutableListOf<String>()
        val client = clientWithRedirect(tracker, "https://cdn.other.net/b", seenUas = seenUas)

        val response = client.newCall(
            Request.Builder()
                .url("https://a.example.com/a")
                .header("User-Agent", "ORIGINAL")
                .build(),
        ).execute()

        assertEquals(200, response.code)
        response.close()
        assertEquals(listOf("ORIGINAL", "RECOMPUTED"), seenUas)
        val stats = tracker.snapshot()
        assertEquals(1, stats.totalHops)
        assertEquals(1, stats.crossSiteHops)
        assertEquals(1, stats.warningCount)
        assertEquals(1, stats.recomputeUaCount)
    }

    @Test
    fun `同源跳转既不告警也不重算UA`() {
        val tracker = RedirectTracker()
        val seenUas = mutableListOf<String>()
        val recomputeCalls = AtomicInteger(0)
        val client = clientWithRedirect(
            tracker,
            "https://a.example.com/b",
            uaForHost = { host -> recomputeCalls.incrementAndGet(); "RECOMPUTED-$host" },
            seenUas = seenUas,
        )

        val response = client.newCall(
            Request.Builder().url("https://a.example.com/a").header("User-Agent", "ORIGINAL").build(),
        ).execute()

        assertEquals(200, response.code)
        response.close()
        assertEquals(listOf("ORIGINAL", "ORIGINAL"), seenUas)
        assertEquals(0, recomputeCalls.get())
        val stats = tracker.snapshot()
        assertEquals(1, stats.totalHops)
        assertEquals(0, stats.warningCount)
        assertEquals(0, stats.recomputeUaCount)
    }

    @Test
    fun `https降级到http计入降级告警与UA重算`() {
        val tracker = RedirectTracker()
        val seenUas = mutableListOf<String>()
        val client = clientWithRedirect(tracker, "http://a.example.com/b", seenUas = seenUas)

        val response = client.newCall(
            Request.Builder().url("https://a.example.com/a").header("User-Agent", "ORIGINAL").build(),
        ).execute()

        assertEquals(200, response.code)
        response.close()
        val stats = tracker.snapshot()
        assertEquals(1, stats.downgradeHops)
        assertEquals(1, stats.warningCount)
        assertEquals(1, stats.recomputeUaCount)
        assertEquals("RECOMPUTED", seenUas.last())
    }

    @Test
    fun `RedirectTracker按策略累计多跳告警`() {
        val tracker = RedirectTracker()
        tracker.recordHop(RedirectPolicy.Hop("https://a.example.com/a", "https://www.example.com/b"))
        tracker.recordHop(RedirectPolicy.Hop("https://www.example.com/b", "https://mirror.other.net/c"))
        tracker.recordHop(RedirectPolicy.Hop("https://mirror.other.net/c", "http://mirror.other.net/d"))
        val stats = tracker.snapshot()

        assertEquals(3, stats.totalHops)
        assertEquals(2, stats.warningCount) // 跨站 + 降级共两次，跨子域不告警
        assertEquals(3, stats.recomputeUaCount)
        assertEquals(1, stats.downgradeHops)
        assertEquals(1, stats.crossSiteHops)
        assertFalse(stats.warningCount == 3)
        assertTrue(stats.recomputeUaCount == 3)
    }

    /**
     * v1.0.63/v1.0.69 平台直播崩溃回归：虎牙/斗鱼 CDN 的 302 Location 为协议相对地址
     * （`//tx.flv...`）。修复前直接传给 Request.Builder.url() 抛 IllegalArgumentException。
     */
    @Test
    fun `协议相对Location按当前请求解析为绝对地址后继续跟进`() {
        val tracker = RedirectTracker()
        val seenUas = mutableListOf<String>()
        val seenUrls = mutableListOf<String>()
        val client = clientWithRedirect(tracker, "//cdn.other.net/b", seenUas = seenUas, seenUrls = seenUrls)

        val response = client.newCall(
            Request.Builder().url("https://a.example.com/a").header("User-Agent", "ORIGINAL").build(),
        ).execute()

        assertEquals(200, response.code)
        response.close()
        assertEquals(listOf("https://a.example.com/a", "https://cdn.other.net/b"), seenUrls)
        val stats = tracker.snapshot()
        assertEquals(1, stats.totalHops)
        assertEquals(1, stats.crossSiteHops)
    }

    @Test
    fun `相对路径Location解析为同域绝对地址`() {
        val tracker = RedirectTracker()
        val seenUas = mutableListOf<String>()
        val seenUrls = mutableListOf<String>()
        val client = clientWithRedirect(tracker, "/b", seenUas = seenUas, seenUrls = seenUrls)

        val response = client.newCall(
            Request.Builder().url("https://a.example.com/a").header("User-Agent", "ORIGINAL").build(),
        ).execute()

        assertEquals(200, response.code)
        response.close()
        assertEquals(listOf("https://a.example.com/a", "https://a.example.com/b"), seenUrls)
        val stats = tracker.snapshot()
        assertEquals(1, stats.totalHops)
        assertEquals(0, stats.warningCount)
        assertEquals(0, stats.recomputeUaCount)
    }

    @Test
    fun `无法解析的Location原样返回3xx不崩溃`() {
        val tracker = RedirectTracker()
        val seenUas = mutableListOf<String>()
        val client = clientWithRedirect(tracker, "javascript:alert(1)", seenUas = seenUas)

        val response = client.newCall(
            Request.Builder().url("https://a.example.com/a").header("User-Agent", "ORIGINAL").build(),
        ).execute()

        assertEquals(302, response.code)
        response.close()
        assertEquals(0, tracker.snapshot().totalHops)
    }

    /**
     * PE-6：HttpClients.default 中 RedirectTrackingInterceptor 必须先于 CleartextGuard 注册——
     * 应用拦截器按注册顺序入链，跳转拦截器每一跳经 chain.proceed 重新走后续链，
     * 顺序颠倒会让降级后的明文请求绕过守卫计数/拦截。
     */
    @Test
    fun `默认客户端跳转拦截器先于明文守卫注册`() {
        val interceptors = HttpClients.default.interceptors
        val redirectIndex = interceptors.indexOfFirst { it is RedirectTrackingInterceptor }
        val guardIndex = interceptors.indexOfFirst { it is CleartextGuard }
        assertTrue("default 链必须同时包含跳转与守卫拦截器", redirectIndex >= 0 && guardIndex >= 0)
        assertTrue(
            "PE-6：RedirectTrackingInterceptor 必须排在 CleartextGuard 之前（实际 $redirectIndex vs $guardIndex）",
            redirectIndex < guardIndex,
        )
    }

    /** 按 default 的注册顺序组链：HTTPS→HTTP 降级跟进的后续请求也必须经过守卫计数。 */
    @Test
    fun `降级跳转的每一跳重新经过明文守卫计数`() {
        val guard = CleartextGuard()
        val tracker = RedirectTracker()
        var first = true
        val client = OkHttpClient.Builder()
            .addInterceptor(RedirectTrackingInterceptor(onRedirect = tracker::recordHop))
            .addInterceptor(guard)
            .addInterceptor(Interceptor { chain ->
                val request = chain.request()
                if (first) {
                    first = false
                    fakeResponse(request, 302, "http://192.168.1.5/live.m3u")
                } else {
                    fakeResponse(request, 200)
                }
            })
            .build()

        val response = client.newCall(
            Request.Builder().url("https://a.example.com/a").build(),
        ).execute()
        assertEquals(200, response.code)
        response.close()

        val stats = guard.snapshot()
        assertEquals(1, stats.tls)
        assertEquals("PE-6：降级后的明文跳必须被守卫计数", 1, stats.cleartext)
        assertEquals(1, tracker.snapshot().downgradeHops)
    }
}
