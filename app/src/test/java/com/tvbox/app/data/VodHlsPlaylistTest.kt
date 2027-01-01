package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodHlsPlaylistTest {
    @Test
    fun `属性解析支持引号内逗号与大小写键`() {
        val attrs = parseHlsAttributes(
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"English, US\",DEFAULT=YES,URI=\"audio/a.m3u8\"",
        )
        assertEquals("AUDIO", attrs["TYPE"])
        assertEquals("aud", attrs["GROUP-ID"])
        assertEquals("English, US", attrs["NAME"])
        assertEquals("YES", attrs["DEFAULT"])
        assertEquals("audio/a.m3u8", attrs["URI"])
    }

    @Test
    fun `相对地址按播放列表基址解析`() {
        val base = "https://cdn.example.com/video/index.m3u8?token=1"
        assertEquals("https://cdn.example.com/video/seg/0.ts", resolveHlsUrl(base, "seg/0.ts"))
        assertEquals("https://cdn.example.com/root.ts", resolveHlsUrl(base, "/root.ts"))
        assertEquals("https://other.example.com/a.m3u8", resolveHlsUrl(base, "https://other.example.com/a.m3u8"))
        assertEquals("data:text/plain;base64,AAAA", resolveHlsUrl(base, "data:text/plain;base64,AAAA"))
        assertNull(resolveHlsUrl(base, "   "))
    }

    @Test
    fun `媒体列表解析字节范围密钥与初始化分片`() {
        val text = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x1
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="100@0"
            #EXT-X-BYTERANGE:100@0
            #EXTINF:6.0,
            seg.ts
            #EXT-X-BYTERANGE:50
            #EXTINF:6.0,
            seg.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val playlist = parseHlsMediaPlaylist(text, "https://cdn.example.com/a/index.m3u8")
        assertEquals(2, playlist.segments.size)
        assertTrue(playlist.hasEndList)
        assertTrue(playlist.isFinishedVod)
        assertEquals(setOf("AES-128"), playlist.encryptionMethods)
        assertTrue(playlist.unsupportedEncryptionMethods.isEmpty())
        val first = playlist.segments[0]
        assertEquals("https://cdn.example.com/a/seg.ts", first.uri)
        assertEquals(HlsByteRange(length = 100, offset = 0), first.byteRange)
        val second = playlist.segments[1]
        assertEquals(HlsByteRange(length = 50, offset = 100), second.byteRange)
        val map = playlist.lines.filterIsInstance<HlsMediaLine.InitMap>().single()
        assertEquals("https://cdn.example.com/a/init.mp4", map.uri)
        assertEquals(HlsByteRange(length = 100, offset = 0), map.byteRange)
        val key = playlist.lines.filterIsInstance<HlsMediaLine.Key>().single()
        assertEquals("AES-128", key.method)
        assertEquals("key.bin", key.uri)

        val local = buildLocalMediaPlaylist(
            playlist = playlist,
            keyLocalName = { "v_key_0.key" },
            mapLocalName = { "v_init_0.mp4" },
            segmentLocalName = { index, _ -> "v_seg_0000$index.ts" },
        )
        assertTrue(local.contains("URI=\"v_key_0.key\""))
        assertTrue(local.contains("URI=\"v_init_0.mp4\""))
        assertFalse(local.contains("BYTERANGE"))
        assertFalse(local.contains("https://"))
        assertTrue(local.contains("v_seg_00000.ts"))
        assertTrue(local.contains("v_seg_00001.ts"))
    }

    @Test
    fun `直播列表与不支持加密会被识别`() {
        val live = parseHlsMediaPlaylist(
            "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"k\"\n#EXTINF:2,\nseg.ts\n",
            "https://cdn.example.com/live.m3u8",
        )
        assertFalse(live.isFinishedVod)
        assertEquals(setOf("SAMPLE-AES"), live.unsupportedEncryptionMethods)
        val vod = parseHlsMediaPlaylist(
            "#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:2,\nseg.ts\n",
            "https://cdn.example.com/vod.m3u8",
        )
        assertTrue(vod.isFinishedVod)
        assertTrue(vod.encryptionMethods.isEmpty())
    }

    @Test
    fun `主列表解析选择最高码率与默认音轨`() {
        val text = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",DEFAULT=YES,URI="audio/en.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Chinese",URI="audio/zh.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,AUDIO="aud",RESOLUTION=640x360
            low.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,AUDIO="aud",RESOLUTION=1280x720
            high.m3u8
        """.trimIndent()
        assertTrue(isHlsMasterPlaylist(text))
        val master = parseHlsMasterPlaylist(text, "https://cdn.example.com/v/master.m3u8")
        assertEquals(2, master.variants.size)
        val variant = master.selectVariant()
        assertNotNull(variant)
        assertEquals("https://cdn.example.com/v/high.m3u8", variant!!.uri)
        assertEquals(2_400_000L, variant.bandwidth)
        assertEquals("aud", variant.audioGroupId)
        val audio = master.audioFor(variant)
        assertNotNull(audio)
        assertEquals("English", audio!!.name)
        assertEquals("https://cdn.example.com/v/audio/en.m3u8", audio.uri)
        assertTrue(master.headerLines.contains("#EXT-X-VERSION:3"))

        val localMaster = buildLocalMasterPlaylist(
            master = master,
            variant = variant,
            localVideoPlaylistName = "video.m3u8",
            audio = audio,
            localAudioPlaylistName = "audio.m3u8",
        )
        assertTrue(localMaster.startsWith("#EXTM3U"))
        assertTrue(localMaster.contains("URI=\"audio.m3u8\""))
        assertTrue(localMaster.contains("BANDWIDTH=2400000"))
        assertTrue(localMaster.contains("video.m3u8"))
        assertFalse(localMaster.contains("low.m3u8"))
        assertFalse(localMaster.contains("zh.m3u8"))
    }

    @Test
    fun `非法列表与主列表误当媒体列表会抛错`() {
        var failed = false
        try {
            parseHlsMediaPlaylist("<html>not m3u8</html>", "https://cdn.example.com/index.m3u8")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        failed = false
        try {
            parseHlsMediaPlaylist(
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow.m3u8\n",
                "https://cdn.example.com/master.m3u8",
            )
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        failed = false
        try {
            parseHlsMasterPlaylist("#EXTM3U\n#EXTINF:1,\nseg.ts\n", "https://cdn.example.com/master.m3u8")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `分片扩展名与范围解析`() {
        assertEquals("m4s", hlsFileExtension("https://cdn.example.com/a/seg.M4S?token=1"))
        assertEquals("ts", hlsFileExtension("https://cdn.example.com/a/seg", fallback = "ts"))
        assertEquals("mp4", hlsFileExtension("https://cdn.example.com/a/init", fallback = "mp4"))
        assertEquals(HlsRangeSpec(100, 20), parseHlsRangeSpec("100@20"))
        assertEquals(HlsRangeSpec(50, null), parseHlsRangeSpec("50"))
        assertNull(parseHlsRangeSpec("abc"))
        assertNull(parseHlsRangeSpec("0@1"))
    }
}
