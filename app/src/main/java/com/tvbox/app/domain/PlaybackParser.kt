package com.tvbox.app.domain

private val htmlTagRegex = Regex("<[^>]+>")
private val markdownUrlRegex = Regex("""\((https?://[^)]+)\)""")
private val bracketUrlRegex = Regex("""\[(https?://[^]]+)]""")
private val whitespaceRegex = Regex("\\s+")

fun parsePlaySources(playFrom: String?, playUrl: String?): List<PlaySource> {
    val sourceNames = playFrom.orEmpty()
        .split("$$$")
        .mapIndexed { index, name -> name.trim().ifBlank { "source-${index + 1}" } }

    val urlGroups = playUrl.orEmpty().split("$$$")
    val count = maxOf(sourceNames.size, urlGroups.size)

    return (0 until count).mapNotNull { index ->
        val name = sourceNames.getOrNull(index) ?: "source-${index + 1}"
        val episodes = parseEpisodes(urlGroups.getOrNull(index).orEmpty())
        if (episodes.isEmpty()) null else PlaySource(name = name, episodes = episodes)
    }
}

private fun parseEpisodes(rawGroup: String): List<PlayEpisode> {
    return rawGroup.split("#")
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .mapNotNull { segment ->
            val delimiterIndex = segment.indexOf('$')
            val (title, rawUrl) = if (delimiterIndex >= 0) {
                segment.substring(0, delimiterIndex).trim() to segment.substring(delimiterIndex + 1).trim()
            } else {
                "播放" to segment
            }
            val url = normalizePlayableUrl(rawUrl)
            if (url.isBlank()) null else PlayEpisode(title = title.ifBlank { "播放" }, url = url)
        }
        .toList()
}

private fun normalizePlayableUrl(rawUrl: String): String {
    val markdownUrl = markdownUrlRegex.find(rawUrl)?.groupValues?.getOrNull(1)
    val bracketUrl = bracketUrlRegex.find(rawUrl)?.groupValues?.getOrNull(1)
    val cleaned = (markdownUrl ?: bracketUrl ?: rawUrl)
        .trim()
        .trim('[', ']')
    return stripHeaderSuffix(cleaned)
}

/**
 * 生态约定：`vod_play_url` 里的地址可能带 `@Header=Value` 后缀（jar 直接拼在地址后面），
 * 例如 `.../index.m3u8@ff`。整串丢给播放器必然 404（实测 404，去掉后缀 206）。
 *
 * 只截断位于路径里的 `@...` 尾巴；`https://user:pass@host/x`（凭证）与
 * `https://a.com/x?token=a@b`（查询参数）中的 `@` 属于合法 URL，不能动。
 */
internal fun stripHeaderSuffix(url: String): String {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd < 0) return url
    val authorityEnd = schemeEnd + 3
    val at = url.indexOf('@', startIndex = authorityEnd)
    if (at < 0) return url
    // `@` 前没有路径时是 `user:pass@host` 形式，不能截断。
    val beforeAt = url.substring(authorityEnd, at)
    if (!beforeAt.contains('/')) return url
    // query / fragment 里的 `@` 是参数值，不是请求头后缀。
    val query = url.indexOf('?', startIndex = authorityEnd)
    val fragment = url.indexOf('#', startIndex = authorityEnd)
    if (query >= 0 && at > query) return url
    if (fragment >= 0 && at > fragment) return url
    return url.substring(0, at).trim()
}

fun cleanHtml(input: String?): String {
    if (input.isNullOrBlank()) return ""
    // 快路径：绝大多数片名/类型名不含标签、实体和空白字符，直接原样返回。
    // 一页几百条影片 × 每条约 10 个字段都要过这里，跳过 8 连 replace/正则会明显降低解析耗时。
    if (input.indexOf('<') < 0 && input.indexOf('&') < 0 && input.none { it.isWhitespace() }) return input
    return input
        .replace(htmlTagRegex, " ")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(whitespaceRegex, " ")
        .trim()
}

