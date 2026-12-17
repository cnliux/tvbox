package com.tvbox.app.spider

import java.net.URI

/**
 * m3u8 广告分片剔除（借鉴 FongMi `fixAdM3u8Ai` 的保守启发式）：
 *
 * 生态站点的贴片广告普遍以 `#EXT-X-DISCONTINUITY` 边界插入一段「超短分片簇」
 * （几秒一片、总时长 ≤ 90s 的块）。本过滤器只处理带 DISCONTINUITY 边界的播放列表：
 * - 无 DISCONTINUITY ⇒ 不处理（误删风险大于收益）；
 * - 广告块判定：非主体块、分片数 ≥2、平均时长 ≤6s、总时长 ≤90s
 *   （主体块 = 累计时长最大的块，其余短碎块视为贴片）；
 * - 命中后按行号精确剔除广告分片及其 EXTINF 行，合并连续 DISCONTINUITY，
 *   保留分片 URI 转绝对地址（经本地代理重打包后相对路径不再指向源站）。
 *
 * 纯文本处理、无网络；拉取与回包在 [SpiderProxyServer] 的 `/m3u8` 端点完成。
 */
internal object M3u8AdFilter {

    private const val MAX_AVG_SEGMENT_SEC = 6.0
    private const val MAX_BLOCK_TOTAL_SEC = 90.0
    private const val MIN_AD_SEGMENTS = 2

    private class Segment(val durationSec: Double, val uriLine: Int)

    /** 检出并剔除广告块时返回重写后的播放列表；未命中返回 null（调用方直接回源）。 */
    fun stripAds(text: String, baseUrl: String): String? {
        if (!text.startsWith("#EXTM3U")) return null
        // 主播放列表（只有 STREAM-INF 没有 EXTINF 分片）与无边界列表都不处理。
        if (!text.contains("#EXTINF") || !text.contains("#EXT-X-DISCONTINUITY")) return null

        val lines = text.lines()
        val blocks = ArrayList<ArrayList<Segment>>()
        var current = ArrayList<Segment>()
        var pendingDuration: Double? = null
        blocks.add(current)

        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXT-X-DISCONTINUITY") -> {
                    if (current.isNotEmpty()) {
                        current = ArrayList()
                        blocks.add(current)
                    }
                }
                trimmed.startsWith("#EXTINF") -> {
                    pendingDuration = trimmed
                        .substringAfter(':', "")
                        .substringBefore(',')
                        .trim()
                        .toDoubleOrNull()
                }
                !trimmed.startsWith("#") && trimmed.isNotEmpty() -> {
                    current.add(Segment(durationSec = pendingDuration ?: 0.0, uriLine = index))
                    pendingDuration = null
                }
            }
        }

        val nonEmpty = blocks.filter { it.isNotEmpty() }
        if (nonEmpty.size < 2) return null
        // 累计时长最大的块视为正片主体；其余「短、碎」的块按贴片剔除。
        val mainBlock = nonEmpty.maxByOrNull { block -> block.sumOf { it.durationSec } } ?: return null
        val adUriLines = HashSet<Int>()
        for (block in nonEmpty) {
            if (block === mainBlock) continue
            val total = block.sumOf { it.durationSec }
            val avg = total / block.size
            if (block.size >= MIN_AD_SEGMENTS && total <= MAX_BLOCK_TOTAL_SEC && avg <= MAX_AVG_SEGMENT_SEC) {
                block.forEach { adUriLines.add(it.uriLine) }
            }
        }
        if (adUriLines.isEmpty()) return null

        // 重写：广告分片连同其 EXTINF 行剔除；连续 DISCONTINUITY 合并；分片 URI 转绝对。
        val out = StringBuilder()
        var pendingExtinf: String? = null
        var lastWasDiscontinuity = false
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXTINF") -> {
                    pendingExtinf = line
                }
                trimmed.startsWith("#EXT-X-DISCONTINUITY") -> {
                    pendingExtinf = null
                    if (!lastWasDiscontinuity) out.appendLine(trimmed)
                    lastWasDiscontinuity = true
                }
                !trimmed.startsWith("#") && trimmed.isNotEmpty() -> {
                    lastWasDiscontinuity = false
                    if (!adUriLines.contains(index)) {
                        pendingExtinf?.let { out.appendLine(it) }
                        out.appendLine(absoluteUri(trimmed, baseUrl))
                    }
                    pendingExtinf = null
                }
                else -> {
                    pendingExtinf = null
                    out.appendLine(absolutizeTagUri(line, baseUrl))
                }
            }
        }
        return out.toString()
    }

    /** 分片相对地址按播放列表 URL 解析为绝对地址。 */
    private fun absoluteUri(uri: String, baseUrl: String): String =
        runCatching { URI(baseUrl).resolve(uri).toString() }.getOrDefault(uri)

    /**
     * `#EXT-X-KEY` / `#EXT-X-MAP` / `#EXT-X-MEDIA` 标签里的 `URI="..."` 转绝对地址：
     * 重写后的列表由本地代理回包，播放器按代理地址解析相对引用会 404（密钥/初始化段取不到）。
     */
    private fun absolutizeTagUri(line: String, baseUrl: String): String {
        val trimmed = line.trim()
        if (!trimmed.startsWith("#EXT-X-KEY") &&
            !trimmed.startsWith("#EXT-X-MAP") &&
            !trimmed.startsWith("#EXT-X-MEDIA")
        ) {
            return line
        }
        val attrStart = trimmed.indexOf("URI=\"")
        if (attrStart < 0) return line
        val valueStart = attrStart + 5
        val valueEnd = trimmed.indexOf('"', valueStart)
        if (valueEnd < 0) return line
        val value = trimmed.substring(valueStart, valueEnd)
        if (value.startsWith("http://", true) || value.startsWith("https://", true) ||
            value.startsWith("data:", true)
        ) {
            return trimmed
        }
        return trimmed.substring(0, valueStart) + absoluteUri(value, baseUrl) + trimmed.substring(valueEnd)
    }
}
