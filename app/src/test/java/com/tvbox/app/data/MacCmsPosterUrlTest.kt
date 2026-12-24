package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MacCmsPosterUrlTest {
    @Test
    fun `对齐 FongMi 裁剪已知请求头后缀`() {
        assertEquals(
            "https://a.com/poster.webp",
            stripPosterHeaderSuffix("https://a.com/poster.webp@User-Agent=Dalvik/2.1"),
        )
        assertEquals(
            "https://a.com/poster.jpg",
            stripPosterHeaderSuffix("https://a.com/poster.jpg@Referer=https://b.com/"),
        )
    }

    @Test
    fun `保留 URL 中非请求头的@`() {
        assertEquals(
            "https://a.com/p.jpg?token=x@y",
            stripPosterHeaderSuffix("https://a.com/p.jpg?token=x@y"),
        )
        assertEquals(
            "https://a.com/p@2.jpg",
            stripPosterHeaderSuffix("https://a.com/p@2.jpg"),
        )
        assertEquals(
            "https://a.com/p.jpg@ff",
            stripPosterHeaderSuffix("https://a.com/p.jpg@ff"),
        )
    }
    @Test
    fun `镜像域名并列时取第一个`() {
        assertEquals(
            "http://img.cqkgy.com/upload/slide/a.jpg",
            firstMirrorUrl("http://img.cqkgy.com,img.wangfeixiong.com,img.shangesheng.com/upload/slide/a.jpg"),
        )
        assertEquals(
            "https://h1.example:8080/p.jpg",
            firstMirrorUrl("https://h1.example:8080,h2.example:8080/p.jpg"),
        )
        assertEquals("https://a.com/p.jpg", firstMirrorUrl("https://a.com/p.jpg"))
        assertEquals("http://a.com", firstMirrorUrl("http://a.com,b.com"))
    }
}
