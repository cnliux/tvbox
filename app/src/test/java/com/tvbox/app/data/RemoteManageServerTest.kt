package com.tvbox.app.data

import java.net.Socket
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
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
        block: (port: Int, submissions: () -> Int) -> Unit,
    ) = runBlocking {
        val submissions = intArrayOf(0)
        val server = RemoteManageServer(
            snapshot = { snapshot },
            onSubmit = { submissions[0]++; null },
        )
        val session = server.start()
        try {
            block(session.port) { submissions[0] }
        } finally {
            server.stop()
        }
    }

    private fun post(port: Int, origin: String? = null, referer: String? = null): String {
        val headers = buildString {
            append("POST / HTTP/1.1\r\n")
            append("Host: 127.0.0.1:$port\r\n")
            if (origin != null) append("Origin: $origin\r\n")
            if (referer != null) append("Referer: $referer\r\n")
            append("Content-Length: 0\r\n")
            append("\r\n")
        }
        return roundTrip(port, headers)
    }

    /** 平台站点分区：第三方代理小节渲染开关、内置默认模板、当前模板回填与标准模板按钮。 */
    @Test
    fun `平台站点分区包含第三方代理管理小节`() {
        withServer(
            snapshot = RemoteManageSnapshot(proxyEnabled = false, proxyTemplates = "https://x.test/{room}"),
        ) { port, _ ->
            val response = roundTrip(port, "GET / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            assertTrue(response.contains("第三方代理解析"))
            assertTrue(response.contains("开启第三方代理"))
            assertTrue(response.contains("mursor.ottiptv.cc"))
            assertTrue(response.contains("https://x.test/{room}"))
            assertTrue(response.contains("填入标准模板"))
        }
    }

    // ── PF-2 CSRF ──

    @Test
    fun `POST 带不匹配的 Origin 返回 403 且不执行操作`() {
        withServer { port, submissions ->
            val response = post(port, origin = "http://evil.example.com")
            assertTrue(response.startsWith("HTTP/1.1 403"))
            assertEquals(0, submissions())
        }
    }

    @Test
    fun `POST 带不匹配的 Referer 返回 403`() {
        withServer { port, submissions ->
            val response = post(port, referer = "http://evil.example.com/form")
            assertTrue(response.startsWith("HTTP/1.1 403"))
            assertEquals(0, submissions())
        }
    }

    @Test
    fun `POST 的 Origin 与 Host 一致时放行`() {
        withServer { port, submissions ->
            val response = post(port, origin = "http://127.0.0.1:$port")
            assertTrue(response.startsWith("HTTP/1.1 303"))
            assertEquals(1, submissions())
        }
    }

    @Test
    fun `POST 不带 Origin 与 Referer 的局域网工具客户端仍放行`() {
        withServer { port, submissions ->
            val response = post(port)
            assertTrue(response.startsWith("HTTP/1.1 303"))
            assertEquals(1, submissions())
        }
    }

    @Test
    fun `GET 不受 CSRF 拦截影响`() {
        withServer { port, _ ->
            val response = roundTrip(
                port,
                "GET /?message=x HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: http://evil.example.com\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 200"))
        }
    }

    // ── PF-3 头部洪泛 ──

    @Test
    fun `单条头部超过 8KB 返回 400`() {
        withServer { port, _ ->
            val response = roundTrip(
                port,
                "GET / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nX-Long: ${"a".repeat(8 * 1024 + 1)}\r\n\r\n",
            )
            assertTrue(response.startsWith("HTTP/1.1 400"))
        }
    }

    @Test
    fun `头部总行数超过 100 返回 400`() {
        withServer { port, _ ->
            val flood = buildString {
                append("GET / HTTP/1.1\r\n")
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
        withServer { port, _ ->
            val boundary = buildString {
                append("GET / HTTP/1.1\r\n")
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
        withServer(snapshot = RemoteManageSnapshot(blockedVideoCategories = listOf(weird, "电影"))) { port, _ ->
            val response = roundTrip(port, "GET /blocked-categories.json HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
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
        withServer { port, _ ->
            val response = roundTrip(port, "GET /blocked-categories.json HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
            val parsed = Json.parseToJsonElement(response.substringAfter("\r\n\r\n")).jsonObject
            assertTrue((parsed["categories"] as JsonArray).isEmpty())
            assertTrue(parsed.containsKey("updatedAtMs"))
        }
    }
}
