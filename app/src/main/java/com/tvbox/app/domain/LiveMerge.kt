package com.tvbox.app.domain

/** 可播放直播地址判定：http/https/rtmp/rtsp。 */
internal fun isPlayableLiveUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) ||
        url.startsWith("https://", ignoreCase = true) ||
        url.startsWith("rtmp://", ignoreCase = true) ||
        url.startsWith("rtsp://", ignoreCase = true)

/**
 * 合并多个直播源的频道列表（「全部」模式）：
 * - 按源顺序合并；频道身份优先 tvgId（非空），否则 groupName|name；
 * - 同一频道合并线路并按 URL 去重（保留首次出现的名称/顺序）；
 * - 过滤空名、无有效线路、非法 scheme 的条目；number 按合并后顺序重排。
 */
fun mergeLiveChannels(sources: List<List<LiveChannel>>): List<LiveChannel> {
    class MergedChannel(
        val groupName: String,
        val name: String,
        val lines: MutableList<LiveChannelLine> = mutableListOf(),
        var logo: String = "",
        var tvgId: String = "",
    )

    val merged = linkedMapOf<String, MergedChannel>()
    sources.forEach { channels ->
        channels.forEach { channel ->
            val name = channel.name.trim()
            if (name.isBlank()) return@forEach
            val validLines = channel.lines.mapNotNull { line ->
                val url = line.url.trim()
                if (url.isBlank() || !isPlayableLiveUrl(url)) return@mapNotNull null
                line.copy(url = url, name = line.name.trim())
            }
            if (validLines.isEmpty()) return@forEach
            val tvgId = channel.tvgId.trim()
            val key = if (tvgId.isNotEmpty()) {
                "tvg:${tvgId.lowercase()}"
            } else {
                "name:${channel.groupName.trim().lowercase()}|${name.lowercase()}"
            }
            val target = merged.getOrPut(key) {
                MergedChannel(
                    groupName = channel.groupName.trim(),
                    name = name,
                    logo = channel.logo,
                    tvgId = tvgId,
                )
            }
            if (target.logo.isBlank()) target.logo = channel.logo
            if (target.tvgId.isBlank()) target.tvgId = tvgId
            validLines.forEach { line ->
                if (target.lines.none { it.url == line.url }) {
                    target.lines += line.copy(
                        name = line.name.ifBlank { "线路${target.lines.size + 1}" },
                    )
                }
            }
        }
    }
    return merged.values.mapIndexed { index, channel ->
        LiveChannel(
            number = index + 1,
            groupName = channel.groupName,
            name = channel.name,
            lines = channel.lines.toList(),
            logo = channel.logo,
            tvgId = channel.tvgId,
        )
    }
}
