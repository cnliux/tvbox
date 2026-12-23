package com.tvbox.app.data

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

/**
 * 订阅请求 UA 口径：对齐 FongMi `Decoder.load`——不伪造浏览器 UA。
 *
 * 用本机 HttpServer 真实收一次请求，确认 `subscriptionRequest(url, null, …)` 发出去的是
 * OkHttp 自带的 `okhttp/<version>`：饭太硬 `/tv` 只对 `okhttp` 前缀的 UA 返回真订阅，
 * 浏览器 UA 会被 302 到导航页（这正是之前导入拿到别的配置的原因）。
 */
class SubscriptionRequestUaTest {

    @Test
    fun `未配置 UA 时由 OkHttp 自带 okhttp 标识`() {
        withServer { port, seenUa ->
            val url = "http://127.0.0.1:$port/tv"
            OkHttpClient().newCall(subscriptionRequest(url, null, emptyMap())).execute().use { response ->
                assertEquals(200, response.code)
            }
            val ua = seenUa.get().orEmpty()
            assertTrue("实际发送 UA=$ua", ua.startsWith("okhttp/"))
        }
    }

    @Test
    fun `显式 UA 与行内头原样发送`() {
        withServer { port, seenUa ->
            val url = "http://127.0.0.1:$port/tv"
            val headers = mapOf("Referer" to "http://ref.example/")
            OkHttpClient().newCall(subscriptionRequest(url, "VLC/3.0.20", headers)).execute().use { response ->
                assertEquals(200, response.code)
            }
            assertEquals("VLC/3.0.20", seenUa.get())
        }
    }

    private fun withServer(block: (port: Int, seenUa: AtomicReference<String?>) -> Unit) {
        val seenUa = AtomicReference<String?>(null)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/tv") { exchange ->
            seenUa.set(exchange.requestHeaders.getFirst("User-Agent"))
            val body = "ok".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            block(server.address.port, seenUa)
        } finally {
            server.stop(0)
        }
    }
}
