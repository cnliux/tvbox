package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 远程管理始终监听内网的纯领域回归。 */
class RemoteManagePolicyTest {

    @Test
    fun alwaysBindsLanAndDisplaysDetectedAddress() {
        assertEquals("0.0.0.0", RemoteManagePolicy.bindHost())
        assertEquals("192.168.1.23", RemoteManagePolicy.displayHost("192.168.1.23"))
        assertEquals("127.0.0.1", RemoteManagePolicy.displayHost(""))
    }

    // ── PF-2 CSRF：Origin/Referer 与 Host 的一致性判定 ──

    @Test
    fun `不带浏览器来源头的请求放行`() {
        // 命令行 / 局域网工具类客户端没有 Origin 与 Referer，保持原有放行语义。
        assertTrue(RemoteManagePolicy.isPostOriginAllowed(origin = null, referer = null, host = "192.168.1.23:9978"))
        assertTrue(RemoteManagePolicy.isPostOriginAllowed(origin = "", referer = "", host = "192.168.1.23:9978"))
    }

    @Test
    fun `Origin 与 Host 一致放行 不一致拒绝`() {
        assertTrue(
            RemoteManagePolicy.isPostOriginAllowed(
                origin = "http://192.168.1.23:9978", referer = null, host = "192.168.1.23:9978",
            ),
        )
        assertFalse(
            RemoteManagePolicy.isPostOriginAllowed(
                origin = "http://evil.example.com", referer = null, host = "192.168.1.23:9978",
            ),
        )
        // 端口不同同样视为跨站。
        assertFalse(
            RemoteManagePolicy.isPostOriginAllowed(
                origin = "http://192.168.1.23:8080", referer = null, host = "192.168.1.23:9978",
            ),
        )
        // host 比对大小写不敏感。
        assertTrue(
            RemoteManagePolicy.isPostOriginAllowed(
                origin = "http://LocalHost:9978", referer = null, host = "localhost:9978",
            ),
        )
    }

    @Test
    fun `无 Origin 时回退 Referer 判定`() {
        assertTrue(
            RemoteManagePolicy.isPostOriginAllowed(
                origin = null, referer = "http://192.168.1.23:9978/?message=x", host = "192.168.1.23:9978",
            ),
        )
        assertFalse(
            RemoteManagePolicy.isPostOriginAllowed(
                origin = null, referer = "http://evil.example.com/form", host = "192.168.1.23:9978",
            ),
        )
        // Origin 优先：Origin 不匹配时即使 Referer 匹配也拒绝。
        assertFalse(
            RemoteManagePolicy.isPostOriginAllowed(
                origin = "http://evil.example.com", referer = "http://192.168.1.23:9978/", host = "192.168.1.23:9978",
            ),
        )
    }

    @Test
    fun `沙箱空源与缺失Host一律拒绝`() {
        assertFalse(RemoteManagePolicy.isPostOriginAllowed(origin = "null", referer = null, host = "192.168.1.23:9978"))
        assertFalse(RemoteManagePolicy.isPostOriginAllowed(origin = "http://192.168.1.23:9978", referer = null, host = null))
        assertFalse(RemoteManagePolicy.isPostOriginAllowed(origin = "http://192.168.1.23:9978", referer = null, host = ""))
    }

    @Test
    fun `头部洪泛上限常量`() {
        assertEquals(8 * 1024, RemoteManagePolicy.MAX_HEADER_LINE_CHARS)
        assertEquals(100, RemoteManagePolicy.MAX_HEADER_LINES)
    }
}
