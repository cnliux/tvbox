package com.tvbox.app.spider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m3u8 贴片剔除启发式测试：广告块（DISCONTINUITY 边界 + 短碎分片）被剔除，
 * 主体保留、URI 转绝对；无边界/无广告列表一律不处理（返回 null 回源）。
 */
class M3u8AdFilterTest {

    private val base = "https://cdn.example.com/play/index.m3u8"

    @Test
    fun `无 DISCONTINUITY 的列表不处理`() {
        val text = "#EXTM3U\n#EXTINF:10,\nseg1.ts\n#EXTINF:10,\nseg2.ts\n#EXT-X-ENDLIST\n"
        assertNull(M3u8AdFilter.stripAds(text, base))
    }

    @Test
    fun `主播放列表不处理`() {
        val text = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\n720.m3u8\n"
        assertNull(M3u8AdFilter.stripAds(text, base))
    }

    @Test
    fun `剔除贴片块并保留主体`() {
        val text = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-TARGETDURATION:20")
            // 贴片块：2 个 3s 分片。
            appendLine("#EXTINF:3.0,")
            appendLine("ad1.ts")
            appendLine("#EXTINF:3.0,")
            appendLine("ad2.ts")
            appendLine("#EXT-X-DISCONTINUITY")
            // 主体块：2 个 20s 分片。
            appendLine("#EXTINF:20.0,")
            appendLine("main1.ts")
            appendLine("#EXTINF:20.0,")
            appendLine("main2.ts")
            appendLine("#EXT-X-ENDLIST")
        }
        val result = M3u8AdFilter.stripAds(text, base)
        org.junit.Assert.assertNotNull(result)
        assertFalse(result!!.contains("ad1.ts"))
        assertFalse(result.contains("ad2.ts"))
        // 保留分片必须转绝对地址（相对路径经代理会解析错位）。
        assertTrue(result.contains("https://cdn.example.com/play/main1.ts"))
        assertTrue(result.contains("https://cdn.example.com/play/main2.ts"))
    }

    @Test
    fun `剔除贴片时保留标签的相对 URI 也转绝对`() {
        // 重写后的列表由本地代理回包：EXT-X-KEY / EXT-X-MAP 的相对 URI 若不转绝对，
        // 播放器会按代理地址解析导致 404（密钥取不到 → 全片无法解密）。
        val text = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-TARGETDURATION:20")
            appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"key.php?i=1\"")
            appendLine("#EXT-X-MAP:URI=\"init.mp4\"")
            appendLine("#EXTINF:3.0,")
            appendLine("ad1.ts")
            appendLine("#EXTINF:3.0,")
            appendLine("ad2.ts")
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXTINF:20.0,")
            appendLine("main1.ts")
            appendLine("#EXT-X-ENDLIST")
        }
        val result = M3u8AdFilter.stripAds(text, base)
        org.junit.Assert.assertNotNull(result)
        assertTrue(result!!.contains("#EXT-X-KEY:METHOD=AES-128,URI=\"https://cdn.example.com/play/key.php?i=1\""))
        assertTrue(result.contains("#EXT-X-MAP:URI=\"https://cdn.example.com/play/init.mp4\""))
    }

    @Test
    fun `已是绝对或 data 的标签 URI 不改写`() {
        val text = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"https://k.example.com/key\"")
            appendLine("#EXTINF:3.0,")
            appendLine("ad1.ts")
            appendLine("#EXTINF:3.0,")
            appendLine("ad2.ts")
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXTINF:20.0,")
            appendLine("main1.ts")
            appendLine("#EXT-X-ENDLIST")
        }
        val result = M3u8AdFilter.stripAds(text, base)
        org.junit.Assert.assertNotNull(result)
        assertTrue(result!!.contains("URI=\"https://k.example.com/key\""))
    }

    @Test
    fun `DISCONTINUITY 存在但块不短碎时不剔除`() {
        // 两块都是正常时长（平均 >6s），没有可判定的贴片。
        val text = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXTINF:30.0,")
            appendLine("a.ts")
            appendLine("#EXTINF:30.0,")
            appendLine("b.ts")
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXTINF:30.0,")
            appendLine("c.ts")
            appendLine("#EXTINF:30.0,")
            appendLine("d.ts")
            appendLine("#EXT-X-ENDLIST")
        }
        assertNull(M3u8AdFilter.stripAds(text, base))
    }

    @Test
    fun `连续 DISCONTINUITY 合并为单个`() {
        val text = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXTINF:2.0,")
            appendLine("ad1.ts")
            appendLine("#EXTINF:2.0,")
            appendLine("ad2.ts")
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXTINF:25.0,")
            appendLine("main.ts")
            appendLine("#EXT-X-ENDLIST")
        }
        val result = M3u8AdFilter.stripAds(text, base) ?: return
        assertFalse(result.contains("ad1.ts"))
        // 广告块被删后其边界 DISCONTINUITY 也失去意义，不应留下连续两个。
        assertFalse(Regex("(?m)^#EXT-X-DISCONTINUITY\\s*\\n#EXT-X-DISCONTINUITY").containsMatchIn(result))
    }
}
