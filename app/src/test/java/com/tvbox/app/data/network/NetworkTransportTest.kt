package com.tvbox.app.data.network

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * PE-7：executeOnce 响应泄漏窗口的 JVM 回归（不触网，用假拦截器返回可追踪关闭的响应体）。
 */
class NetworkTransportTest {

    /** 记录 close() 次数的假响应体。 */
    private class TrackingBody(private val text: String) : ResponseBody() {
        val closedCount = AtomicInteger(0)

        override fun contentType() = "text/plain".toMediaType()
        override fun contentLength() = text.length.toLong()
        override fun source(): BufferedSource = Buffer().writeUtf8(text)
        override fun close() {
            closedCount.incrementAndGet()
            super.close()
        }
    }

    private fun trackedResponse(request: Request, body: TrackingBody): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body)
            .build()

    private val request = Request.Builder().url("https://a.example.com/api").build()

    /** 交付成功后关闭责任归调用方：传输层不得提前 close（防新登记逻辑引入回归）。 */
    @Test
    fun deliveredResponseIsNotClosedByTransport() = runBlocking {
        val body = TrackingBody("ok")
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> trackedResponse(chain.request(), body) })
            .build()

        val response = client.executeCancellable(request, NetworkRetryPolicy.None, arbiter = null)
        assertEquals("成功交付的响应不应被传输层关闭", 0, body.closedCount.get())
        response.close()
        assertEquals(1, body.closedCount.get())
    }

    /** 协程取消后姗姗来迟的 onResponse 必须关闭 Response，不得泄漏连接。 */
    @Test
    fun responseArrivingAfterCancellationIsClosed() {
        val body = TrackingBody("late")
        val entered = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                entered.countDown()
                // 等协程确实已取消再返回响应，命中「isActive 检查与 resume 之间取消」的竞态分支。
                Thread.sleep(200L)
                trackedResponse(chain.request(), body)
            })
            .build()

        val scope = CoroutineScope(Dispatchers.Default)
        val job = scope.launch {
            runCatching { client.executeCancellable(request, NetworkRetryPolicy.None, arbiter = null) }
        }
        runBlocking {
            assertEquals(true, entered.await(2, TimeUnit.SECONDS))
            job.cancelAndJoin()
            // 响应在取消后到达：onResponse 走 !isActive / resume 失败兜底路径关闭。
            val deadline = System.currentTimeMillis() + 3_000L
            while (body.closedCount.get() == 0 && System.currentTimeMillis() < deadline) {
                kotlinx.coroutines.delay(20L)
            }
        }
        scope.cancel()
        assertEquals("取消后到达的响应必须被关闭（PE-7）", 1, body.closedCount.get())
    }
}
