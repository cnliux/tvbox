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
}
