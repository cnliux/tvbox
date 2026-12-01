package com.tvbox.app.data

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import com.tvbox.app.data.network.RedirectTrackingInterceptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PF-4：OTA 链路 https→http 降级重定向必须被拒绝。
 *
 * 生产链路是 HttpClients.default 派生：RedirectTrackingInterceptor 逐跳跟进 3xx
 * （含协议相对 Location 的 resolve），[OtaCleartextRedirectGuard] 追加其后看到每一跳
 * 的最终请求。这里用假网络拦截器复现同样的链路，不发起真实请求。
 */
class OtaRedirectGuardTest {

    private fun fakeResponse(request: Request, code: Int, location: String? = null): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Found")
            .apply { if (location != null) header("Location", location) }
            .body("".toResponseBody())
            .build()

    /** 复现生产链路：[跳转跟进 → 降级守卫 → 假网络]，记录每一跳真正到达网络层的 URL。 */
    private fun clientWithRedirect(redirectTo: String?, seenUrls: MutableList<String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(RedirectTrackingInterceptor())
            .addInterceptor(OtaCleartextRedirectGuard)
            .addInterceptor(object : Interceptor {
                private var first = true

                override fun intercept(chain: Interceptor.Chain): Response {
                    val request = chain.request()
                    seenUrls.add(request.url.toString())
                    return if (first && redirectTo != null) {
                        first = false
                        fakeResponse(request, 302, redirectTo)
                    } else {
                        first = false
                        fakeResponse(request, 200)
                    }
                }
            })
            .followRedirects(false)
            .build()

    @Test
    fun `https 被 302 到 http 明文时拒绝跟进`() {
        val seenUrls = mutableListOf<String>()
        val client = clientWithRedirect("http://mirror.evil.net/app.apk", seenUrls)

        val error = assertThrows(IOException::class.java) {
            client.newCall(Request.Builder().url("https://ota.example.com/app.apk").build()).execute()
        }
        assertTrue(error.message.orEmpty().contains("明文 HTTP"))
        // 降级请求绝不能到达网络层：只发出过首跳 https。
        assertEquals(listOf("https://ota.example.com/app.apk"), seenUrls)
    }

    @Test
    fun `https 同协议跳转正常放行`() {
        val seenUrls = mutableListOf<String>()
        val client = clientWithRedirect("https://mirror.example.net/app.apk", seenUrls)

        client.newCall(Request.Builder().url("https://ota.example.com/app.apk").build()).execute().use { response ->
            assertEquals(200, response.code)
        }
        assertEquals(
            listOf("https://ota.example.com/app.apk", "https://mirror.example.net/app.apk"),
            seenUrls,
        )
    }

    @Test
    fun `协议相对 Location 解析为 https 后不误判为降级`() {
        val seenUrls = mutableListOf<String>()
        val client = clientWithRedirect("//mirror.example.net/app.apk", seenUrls)

        client.newCall(Request.Builder().url("https://ota.example.com/app.apk").build()).execute().use { response ->
            assertEquals(200, response.code)
        }
        assertEquals(
            listOf("https://ota.example.com/app.apk", "https://mirror.example.net/app.apk"),
            seenUrls,
        )
    }

    @Test
    fun `本机回环 http 调试地址仍放行`() {
        val seenUrls = mutableListOf<String>()
        val client = clientWithRedirect(null, seenUrls)

        client.newCall(Request.Builder().url("http://127.0.0.1:8080/app.apk").build()).execute().use { response ->
            assertEquals(200, response.code)
        }
        assertEquals(listOf("http://127.0.0.1:8080/app.apk"), seenUrls)
    }

    @Test
    fun `非回环 http 首请求同样被守卫拒绝`() {
        // 纵深防御：首跳本应由 requireSecureOtaUrl 拦下，守卫再兜一层。
        val seenUrls = mutableListOf<String>()
        val client = clientWithRedirect(null, seenUrls)

        assertThrows(IOException::class.java) {
            client.newCall(Request.Builder().url("http://ota.example.com/app.apk").build()).execute()
        }
        assertEquals(emptyList<String>(), seenUrls)
    }
}
