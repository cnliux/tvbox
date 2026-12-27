package com.tvbox.app.data

import java.net.Socket
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 局域网远程管理服务的 JVM 级回归：真实起 ServerSocket，用裸 HTTP 报文验证
 * PF-2（POST 跨站 Origin/Referer 拦截）、PF-3（请求头部洪泛限制）与
 * PF-11（blocked-categories.json 控制字符转义）。
 */
class RemoteManageServerTest {

    /** 发送裸请求并读完整响应（服务端 Connection: close，读到 EOF 即结束）。 */
    private fun roundTrip(port: Int, request: String): String {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5_000
            socket.getOutputStream().apply {
                write(request.toByteArray(Charsets.UTF_8))
                flush()
            }
            return socket.getInputStream().readBytes().toString(Charsets.UTF_8)
        }
    }

    /** 每个用例独立起停服务，返回实际绑定端口与提交计数。 */
    private fun withServer(
        snapshot: RemoteManageSnapshot = RemoteManageSnapshot(),
        block: (port: Int, token: String, submissions: () -> Int) -> Unit,
    ) = runBlocking {
        val submissions = intArrayOf(0)
        val server = RemoteManageServer(
            snapshot = { snapshot },
            onSubmit = { submissions[0]++; null },
        )
        val session = server.start()
        try {
            block(session.port, session.token) { submissions[0] }
        } finally {
            server.stop()
        }
    }

    private fun get(port: Int, token: String, path: String, extraHeaders: String = ""): String =
        roundTrip(
            port,
            "GET $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nX-Remote-Token: $token\r\n$extraHeaders\r\n",
        )

    private fun post(
        port: Int,
        token: String,
        origin: String? = null,
        referer: String? = null,
    ): String {
        val headers = buildString {
            append("POST / HTTP/1.1\r\n")
            append("Host: 127.0.0.1:$port\r\n")
            append("X-Remote-Token: $token\r\n")
            if (origin != null) append("Origin: $origin\r\n")
            if (referer != null) append("Referer: $referer\r\n")
            append("Content-Length: 0\r\n")
            append("\r\n")
        }
        return roundTrip(port, headers)
    }

    
    // ── PF-2 CSRF ──

    @Test
    fun `POST 带不匹配的 Origin 返回 403 且不执行操作`() {
        withServer { port, token, submissions ->
            val response = post(port, token, origin = "http://evil.example.com")
            assertTrue(response.startsWith("HTTP/1.1 403"))
            assertEquals(0, submissions())
        }
    }

    @Test
    fun `POST 带不匹配的 Referer 返回 403`() {
        withServer { port, token, submissions ->
            val response = post(port, token, referer = "http://evil.example.com/form")
            assertTrue(response.startsWith("HTTP/1.1 403"))
            assertEquals(0, submissions())
        }
    }

    @Test
    fun `POST 的 Origin 与 Host 一致时放行`() {
        withServer { port, token, submissions ->
            val response = post(port, token, origin = "http://127.0.0.1:$port")
            assertTrue(response.startsWith("HTTP/1.1 303"))
            assertEquals(1, submissions())
        }
    }

    @Test
    fun `POST 不带 Origin 与 Referer 的局域网工具客户端仍放行`() {
        withServer { port, token, submissions ->
            val response = post(port, token)
            assertTrue(response.startsWith("HTTP/1.1 303"))
            assertEquals(1, submissions())
        }
    }

    @Test
    fun `GET 不受 CSRF 拦截影响`() {
        withServer { port, token, _ ->
            val response = roundTrip(
                port,
                "GET /?message=x&token=$token HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: http://evil.example.com\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 200"))
        }
    }

    // ── PF-3 头部洪泛 ──

    @Test
    fun `单条头部超过 8KB 返回 400`() {
        withServer { port, token, _ ->
            val response = roundTrip(
                port,
                "GET /?token=$token HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nX-Long: ${"a".repeat(8 * 1024 + 1)}\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 400"))
        }
    }

    @Test
    fun `头部总行数超过 100 返回 400`() {
        withServer { port, token, _ ->
            val flood = buildString {
                append("GET /?token=$token HTTP/1.1\r\n")
                append("Host: 127.0.0.1:$port\r\n")
                // Host + 100 条填充头 = 101 行，超过上限。
                repeat(100) { index -> append("X-Fill-$index: v\r\n") }
                append("\r\n")
            }
            assertTrue(roundTrip(port, flood).startsWith("HTTP/1.1 400"))
        }
    }

    @Test
    fun `恰好 100 行头部仍正常处理`() {
        withServer { port, token, _ ->
            val boundary = buildString {
                append("GET /?token=$token HTTP/1.1\r\n")
                append("Host: 127.0.0.1:$port\r\n")
                repeat(99) { index -> append("X-Fill-$index: v\r\n") }
                append("\r\n")
            }
            assertTrue(roundTrip(port, boundary).startsWith("HTTP/1.1 200"))
        }
    }

    // ── PF-11 JSON 转义 ──

    @Test
    fun `blocked-categories 正确转义换行与引号等控制字符`() {
        val weird = "伦理\n\"引号\"\\反斜杠\t制表"
        withServer(snapshot = RemoteManageSnapshot(blockedVideoCategories = listOf(weird, "电影"))) { port, token, _ ->
            val response = roundTrip(port, "GET /blocked-categories.json?token=$token HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            assertTrue(response.startsWith("HTTP/1.1 200"))
            val body = response.substringAfter("\r\n\r\n")
            // 手工拼接时代的缺陷：值内原始换行会直接把 JSON 截断；序列化后必须可完整解析。
            val parsed = Json.parseToJsonElement(body).jsonObject
            assertEquals(1L, (parsed["version"] as JsonPrimitive).content.toLong())
            assertTrue((parsed["updatedAtMs"] as JsonPrimitive).content.toLong() > 0L)
            assertEquals(
                listOf(weird, "电影"),
                (parsed["categories"] as JsonArray).map { (it as JsonPrimitive).contentOrNull },
            )
        }
    }

    @Test
    fun `空分类列表输出合法空数组`() {
        withServer { port, token, _ ->
            val response = roundTrip(port, "GET /blocked-categories.json?token=$token HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            val parsed = Json.parseToJsonElement(response.substringAfter("\r\n\r\n")).jsonObject
            assertTrue((parsed["categories"] as JsonArray).isEmpty())
            assertTrue(parsed.containsKey("updatedAtMs"))
        }
    }

    // ── 远程管理网页回归 ──

    @Test
    fun `远程管理页不把源码注释渲染成正文`() {
        withServer { port, token, _ ->
            val response = roundTrip(port, "GET /?token=$token HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            assertTrue(response.startsWith("HTTP/1.1 200"))
            assertFalse(response.contains("// 已屏蔽分类汇总"))
        }
    }

    @Test
    fun `远程管理页突出当前订阅并列出切换入口`() {
        val snapshot = RemoteManageSnapshot(
            subscriptions = listOf(
                RemoteManageSubscription("sub_a", "主力订阅", "https://example.com/a.json", 12, 3),
                RemoteManageSubscription("sub_b", "备用订阅", "https://example.com/b.json", 4, 1),
            ),
            activeSubscriptionId = "sub_a",
        )
        withServer(snapshot = snapshot) { port, token, _ ->
            val response = roundTrip(port, "GET /?token=$token HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            assertTrue(response.contains("当前订阅"))
            assertTrue(response.contains("主力订阅"))
            assertTrue(response.contains("subscription-switch"))
            assertTrue(response.contains("subcard"))
        }
    }

    @Test
    fun `手机遥控页数字键不重复且不锁缩放`() {
        withServer { port, token, _ ->
            val response = roundTrip(port, "GET /remote?token=$token HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            assertTrue(response.startsWith("HTTP/1.1 200"))
            assertFalse(response.contains("user-scalable=no"))
            assertFalse(response.contains("data-key=\"0\">10"))
            assertTrue(response.contains("<div></div><div class=\"btn\" data-key=\"0\">0</div><div></div>"))
        }
    }

    @Test
    fun `GET 无 token 返回 403`() {
        withServer { port, _, _ ->
            val response = roundTrip(port, "GET / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            assertTrue(response.startsWith("HTTP/1.1 403"))
        }
    }

    @Test
    fun `GET 遥控指令无 token 返回 403 且不执行`() {
        withServer { port, _, submissions ->
            val response = roundTrip(
                port,
                "GET /remote/action/remote-play HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 403"))
            assertEquals(0, submissions())
        }
    }

    @Test
    fun `GET 遥控指令带 token 但跨站 Origin 返回 403`() {
        withServer { port, token, submissions ->
            val response = roundTrip(
                port,
                "GET /remote/action/remote-play?token=$token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1:$port\r\nOrigin: http://evil.example.com\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 403"))
            assertEquals(0, submissions())
        }
    }

    @Test
    fun `Host 为公网域名返回 403`() {
        withServer { port, token, _ ->
            val response = roundTrip(
                port,
                "GET /?token=$token HTTP/1.1\r\nHost: evil.example.com:$port\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 403"))
        }
    }

    @Test
    fun `Cookie 携带 token 可访问只读端点`() {
        withServer { port, token, _ ->
            val response = roundTrip(
                port,
                "GET /blocked-categories.json HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n" +
                    "Cookie: tvbox_remote_token=$token\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 200"))
        }
    }
}
