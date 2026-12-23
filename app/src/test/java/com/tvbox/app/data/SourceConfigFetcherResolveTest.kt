package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航页/发布页型订阅地址：从页面里解析出真正的订阅地址，而不是写死域名或后缀。
 */
class SourceConfigFetcherResolveTest {

    @Test
    fun `优先从剪贴板按钮提取订阅地址并过滤静态资源`() {
        val html = """
            <html><body>
              <button data-clipboard-text="http://www.饭太硬.cc/tv">复制</button>
              <button data-clipboard-text="http://fty.xxooo.cf/tv">复制</button>
              <button data-clipboard-text="https://cdn.example.com/in.bmp">复制</button>
              <button data-clipboard-text="https://example.com/logo.png">复制</button>
              <a href="https://pan.quark.cn/s/abc">网盘</a>
            </body></html>
        """.trimIndent()
        val urls = extractSubscriptionUrlsFromHtml(html)
        assertEquals(
            listOf(
                "http://www.饭太硬.cc/tv",
                "http://fty.xxooo.cf/tv",
                "https://cdn.example.com/in.bmp",
            ),
            urls,
        )
    }

    @Test
    fun `没有剪贴板按钮时从链接里筛选像订阅的地址`() {
        val html = """
            <html><body>
              <a href="https://pan.quark.cn/s/abc">网盘</a>
              <a href="https://example.com/logo.png">图</a>
              <a href="http://tvbox.demo.top/">TVBox</a>
              <a href="http://cdn.demo.com/tvbox.json">配置</a>
              <a href="https://raw.example.com/raw/main/XC.json">原始</a>
              <a href="https://github.com/FongMi/TV">仓库</a>
            </body></html>
        """.trimIndent()
        val urls = extractSubscriptionUrlsFromHtml(html)
        assertEquals(
            listOf(
                "http://tvbox.demo.top/",
                "http://cdn.demo.com/tvbox.json",
                "https://raw.example.com/raw/main/XC.json",
            ),
            urls,
        )
    }

    @Test
    fun `HTML 实体解码与重复地址去重`() {
        val html = """
            <a data-clipboard-text="https://a.example/tv?a=1&amp;b=2">x</a>
            <a data-clipboard-text="https://a.example/tv?a=1&amp;b=2">x</a>
        """.trimIndent()
        assertEquals(listOf("https://a.example/tv?a=1&b=2"), extractSubscriptionUrlsFromHtml(html))
    }

    @Test
    fun `候选数量有上限`() {
        val html = (1..20).joinToString("\n") { """<a data-clipboard-text="https://m$it.example/tv">x</a>""" }
        assertEquals(8, extractSubscriptionUrlsFromHtml(html).size)
    }

    @Test
    fun `HTML 页面与订阅内容区分`() {
        assertTrue(looksLikeHtmlPage("<html><body>导航页</body></html>"))
        assertTrue(looksLikeHtmlPage("\uFEFF  <!DOCTYPE html><html></html>"))
        assertFalse(looksLikeHtmlPage("""{"sites":[]}"""))
        assertFalse(looksLikeHtmlPage("2423**dGVzdA=="))
        assertFalse(looksLikeHtmlPage("   "))
        assertFalse(looksLikeSubscriptionPayload("<html><body>导航页</body></html>"))
        assertFalse(looksLikeSubscriptionPayload("   "))
        assertTrue(looksLikeSubscriptionPayload("""{"sites":[]}"""))
        assertTrue(looksLikeSubscriptionPayload("2423**dGVzdA=="))
        // 伪图片订阅：二进制被按 UTF-8 解码后以替换符开头，仍应视为有效订阅。
        assertTrue(looksLikeSubscriptionPayload("\uFFFD\uFFFD\uFFFD**dGVzdA=="))
    }

    @Test
    fun `展示主机名把 punycode 还原成中文`() {
        assertEquals("www.饭太硬.cc", displayHostOf("http://www.xn--sss604efuw.cc/tv"))
        assertEquals("www.饭太硬.cc", displayHostOf("http://www.饭太硬.cc/tv"))
        assertEquals("www.example.com", displayHostOf("https://www.example.com/tv"))
    }

    @Test
    fun `订阅请求不伪造浏览器 UA`() {
        // 未显式配置：不发 UA，交给 OkHttp 自带 okhttp/x。饭太硬 /tv 只对 okhttp UA 返回真订阅，
        // 浏览器 UA 会被 302 到导航页（与 FongMi Decoder.load 的行为一致）。
        assertNull(subscriptionUserAgent(emptyMap(), ""))
        assertNull(subscriptionUserAgent(emptyMap(), "   "))
        // 行内 `|User-Agent=` 优先于全局配置。
        assertEquals(
            "okhttp/4.9",
            subscriptionUserAgent(mapOf("User-Agent" to "okhttp/4.9"), "VLC/3.0.20"),
        )
        // 只有全局配置时用全局值；其它行内头不影响 UA 判定。
        assertEquals(
            "VLC/3.0.20",
            subscriptionUserAgent(mapOf("Referer" to "http://a/"), "VLC/3.0.20"),
        )
    }
}
