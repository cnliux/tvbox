package com.tvbox.app.spider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** jar 声明串多段解析（[JarSegments]）的纯逻辑单测，对齐 FongMi BaseLoader 多段语义。 */
class JarSegmentsTest {

    @Test
    fun `裸 URL 单段无 hash`() {
        val segments = JarSegments.parse("https://x.example/spider.jar")
        assertEquals(1, segments.size)
        assertEquals("https://x.example/spider.jar", segments[0].url)
        assertEquals("", segments[0].hashType)
        assertEquals("", segments[0].hash)
    }

    @Test
    fun `单段带 md5`() {
        val segments = JarSegments.parse("https://x.example/spider.jar;md5;abc123")
        assertEquals(1, segments.size)
        assertEquals("md5", segments[0].hashType)
        assertEquals("abc123", segments[0].hash)
    }

    @Test
    fun `单段带 sha256`() {
        val segments = JarSegments.parse("https://x/a.jar;sha256;DEADbeef")
        assertEquals("sha256", segments[0].hashType)
        assertEquals("DEADbeef", segments[0].hash)
    }

    @Test
    fun `多段混合解析`() {
        val raw = "https://a.example/1.jar;md5;h1;https://b.example/2.jar;sha256;h2;https://c.example/3.jar"
        val segments = JarSegments.parse(raw)
        assertEquals(3, segments.size)
        assertEquals("https://a.example/1.jar", segments[0].url)
        assertEquals(("md5" to "h1"), segments[0].hashType to segments[0].hash)
        assertEquals("https://b.example/2.jar", segments[1].url)
        assertEquals(("sha256" to "h2"), segments[1].hashType to segments[1].hash)
        assertEquals("https://c.example/3.jar", segments[2].url)
        assertEquals("", segments[2].hashType)
    }

    @Test
    fun `空白与空段剔除`() {
        val segments = JarSegments.parse(" https://a.example/1.jar ; ;md5;h1 ; ")
        assertEquals(1, segments.size)
        assertEquals("https://a.example/1.jar", segments[0].url)
        assertEquals("md5", segments[0].hashType)
    }

    @Test
    fun `空串返回空表`() {
        assertTrue(JarSegments.parse("").isEmpty())
        assertTrue(JarSegments.parse("   ").isEmpty())
    }

    @Test
    fun `hash 类型大小写不敏感`() {
        val segments = JarSegments.parse("https://a/1.jar;MD5;h1")
        assertEquals("md5", segments[0].hashType)
    }
}
