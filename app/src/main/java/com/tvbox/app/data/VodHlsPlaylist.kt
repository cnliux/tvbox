package com.tvbox.app.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** HLS 字节范围（闭区间语义用 length + offset 表示）。 */
internal data class HlsByteRange(val length: Long, val offset: Long) {
    val endInclusive: Long get() = offset + length - 1L
}

internal data class HlsRangeSpec(val length: Long, val offset: Long?)

internal sealed class HlsMediaLine {
    data class Raw(val text: String) : HlsMediaLine()
    data class Key(val raw: String, val method: String, val uri: String?) : HlsMediaLine()
    data class InitMap(val raw: String, val uri: String?, val byteRange: HlsByteRange?) : HlsMediaLine()
    data class Segment(val uri: String, val byteRange: HlsByteRange?) : HlsMediaLine()
}

internal data class HlsMediaPlaylist(
    val lines: List<HlsMediaLine>,
    val segments: List<HlsMediaLine.Segment>,
    val hasEndList: Boolean,
    val isVod: Boolean,
    val encryptionMethods: Set<String>,
) {
    val isFinishedVod: Boolean get() = hasEndList || isVod
    val unsupportedEncryptionMethods: Set<String>
        get() = encryptionMethods.filterNot { it.equals("AES-128", ignoreCase = true) || it == "NONE" }.toSet()
}

internal data class HlsMasterVariant(
    val uri: String,
    val bandwidth: Long,
    val audioGroupId: String?,
    val rawStreamInf: String,
)

internal data class HlsMasterRendition(
    val type: String,
    val groupId: String,
    val name: String,
    val uri: String?,
    val isDefault: Boolean,
    val rawLine: String,
)

internal data class HlsMasterPlaylist(
    val variants: List<HlsMasterVariant>,
    val media: List<HlsMasterRendition>,
    val headerLines: List<String>,
    val hasSessionKey: Boolean,
    val sessionKeyMethods: Set<String>,
) {
    fun selectVariant(): HlsMasterVariant? = variants.maxByOrNull { it.bandwidth }

    fun audioFor(variant: HlsMasterVariant): HlsMasterRendition? {
        val group = variant.audioGroupId?.takeIf { it.isNotBlank() } ?: return null
        val candidates = media.filter {
            it.type == "AUDIO" && it.groupId == group && !it.uri.isNullOrBlank()
        }
        return candidates.firstOrNull { it.isDefault } ?: candidates.firstOrNull()
    }
}

internal fun normalizeHlsText(text: String): List<String> =
    text.removePrefix("\uFEFF")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .split('\n')

internal fun isHlsMasterPlaylist(text: String): Boolean =
    normalizeHlsText(text).any { it.trim().startsWith("#EXT-X-STREAM-INF:", ignoreCase = true) }

internal fun splitHlsAttributeParts(text: String): List<String> {
    val parts = ArrayList<String>()
    val current = StringBuilder()
    var inQuotes = false
    for (char in text) {
        when {
            char == '"' -> {
                inQuotes = !inQuotes
                current.append(char)
            }
            char == ',' && !inQuotes -> {
                if (current.isNotBlank()) parts += current.toString().trim()
                current.clear()
            }
            else -> current.append(char)
        }
    }
    if (current.isNotBlank()) parts += current.toString().trim()
    return parts
}

/** 解析 HLS 属性列表（如 `TYPE=AUDIO,GROUP-ID="aud",URI="a.m3u8"`）。键统一大写。 */
internal fun parseHlsAttributes(line: String): Map<String, String> {
    val colon = line.indexOf(':')
    if (colon < 0) return emptyMap()
    val result = LinkedHashMap<String, String>()
    splitHlsAttributeParts(line.substring(colon + 1)).forEach { part ->
        val eq = part.indexOf('=')
        if (eq <= 0) return@forEach
        val key = part.substring(0, eq).trim().uppercase()
        var value = part.substring(eq + 1).trim()
        if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
            value = value.substring(1, value.length - 1)
        }
        if (key.isNotEmpty()) result[key] = value
    }
    return result
}

internal fun resolveHlsUrl(baseUrl: String, reference: String): String? {
    val ref = reference.trim()
    if (ref.isEmpty()) return null
    if (ref.startsWith("data:", ignoreCase = true)) return ref
    if (ref.startsWith("http://", ignoreCase = true) || ref.startsWith("https://", ignoreCase = true)) {
        return ref
    }
    baseUrl.toHttpUrlOrNull()?.resolve(ref)?.let { return it.toString() }
    return runCatching { java.net.URI(baseUrl).resolve(ref).toString() }.getOrNull()
}

internal fun parseHlsRangeSpec(raw: String): HlsRangeSpec? {
    val text = raw.trim().trim('"')
    if (text.isEmpty()) return null
    val at = text.indexOf('@')
    val lengthText = if (at >= 0) text.substring(0, at).trim() else text
    val offsetText = if (at >= 0) text.substring(at + 1).trim() else null
    val length = lengthText.toLongOrNull()?.takeIf { it > 0L } ?: return null
    val offset = offsetText?.toLongOrNull()?.takeIf { it >= 0L }
    if (offsetText != null && offset == null) return null
    return HlsRangeSpec(length = length, offset = offset)
}

internal fun parseHlsMediaPlaylist(text: String, baseUrl: String): HlsMediaPlaylist {
    val rawLines = normalizeHlsText(text)
    val firstContent = rawLines.firstOrNull { it.trim().isNotEmpty() }?.trim().orEmpty()
    if (!firstContent.startsWith("#EXTM3U", ignoreCase = true)) {
        throw IllegalArgumentException("不是有效的 m3u8 播放列表")
    }
    if (isHlsMasterPlaylist(text)) {
        throw IllegalArgumentException("该地址是 m3u8 主播放列表，不能直接作为媒体列表解析")
    }
    val lines = ArrayList<HlsMediaLine>()
    val segments = ArrayList<HlsMediaLine.Segment>()
    val encryptionMethods = LinkedHashSet<String>()
    val lastRangeEnd = HashMap<String, Long>()
    var pendingRange: HlsRangeSpec? = null
    var hasEndList = false
    var isVod = false

    rawLines.forEach { rawLine ->
        val line = rawLine.trim()
        if (line.isEmpty()) return@forEach
        when {
            line.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) -> {
                val spec = parseHlsRangeSpec(line.substringAfter(':'))
                    ?: throw IllegalArgumentException("m3u8 字节范围格式无效")
                pendingRange = spec
            }
            line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                val attrs = parseHlsAttributes(line)
                val method = attrs["METHOD"].orEmpty().trim().uppercase()
                val uri = attrs["URI"]?.trim()?.takeIf { it.isNotEmpty() }
                if (method.isNotEmpty()) encryptionMethods += method
                lines += HlsMediaLine.Key(raw = line, method = method, uri = uri)
            }
            line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                val attrs = parseHlsAttributes(line)
                val uri = attrs["URI"]?.trim()?.takeIf { it.isNotEmpty() }?.let { ref ->
                    resolveHlsUrl(baseUrl, ref)
                        ?: throw IllegalArgumentException("m3u8 初始化分片地址无效")
                }
                val range = attrs["BYTERANGE"]?.let { parseHlsRangeSpec(it) }?.let { spec ->
                    val start = spec.offset ?: 0L
                    HlsByteRange(length = spec.length, offset = start)
                }
                lines += HlsMediaLine.InitMap(raw = line, uri = uri, byteRange = range)
            }
            line.startsWith("#EXT-X-ENDLIST", ignoreCase = true) -> {
                hasEndList = true
                lines += HlsMediaLine.Raw(line)
            }
            line.startsWith("#EXT-X-PLAYLIST-TYPE:", ignoreCase = true) -> {
                if (line.substringAfter(':').trim().equals("VOD", ignoreCase = true)) {
                    isVod = true
                }
                lines += HlsMediaLine.Raw(line)
            }
            line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true) -> {
                throw IllegalArgumentException("该地址是 m3u8 主播放列表，不能直接作为媒体列表解析")
            }
            line.startsWith("#") -> lines += HlsMediaLine.Raw(line)
            else -> {
                val resolved = resolveHlsUrl(baseUrl, line)
                    ?: throw IllegalArgumentException("m3u8 分片地址无效")
                val range = pendingRange?.let { spec ->
                    val start = spec.offset ?: lastRangeEnd[resolved] ?: 0L
                    HlsByteRange(length = spec.length, offset = start)
                }
                pendingRange = null
                if (range != null) {
                    lastRangeEnd[resolved] = range.offset + range.length
                }
                val segment = HlsMediaLine.Segment(uri = resolved, byteRange = range)
                lines += segment
                segments += segment
            }
        }
    }
    return HlsMediaPlaylist(
        lines = lines,
        segments = segments,
        hasEndList = hasEndList,
        isVod = isVod,
        encryptionMethods = encryptionMethods,
    )
}

internal fun parseHlsMasterPlaylist(text: String, baseUrl: String): HlsMasterPlaylist {
    val rawLines = normalizeHlsText(text)
    val firstContent = rawLines.firstOrNull { it.trim().isNotEmpty() }?.trim().orEmpty()
    if (!firstContent.startsWith("#EXTM3U", ignoreCase = true)) {
        throw IllegalArgumentException("不是有效的 m3u8 播放列表")
    }
    val variants = ArrayList<HlsMasterVariant>()
    val media = ArrayList<HlsMasterRendition>()
    val headerLines = ArrayList<String>()
    val sessionKeyMethods = LinkedHashSet<String>()
    var hasSessionKey = false
    var pendingStreamInf: String? = null
    var pendingStreamInfAttrs: Map<String, String> = emptyMap()

    rawLines.forEach { rawLine ->
        val line = rawLine.trim()
        if (line.isEmpty()) return@forEach
        when {
            line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true) -> {
                pendingStreamInf = line
                pendingStreamInfAttrs = parseHlsAttributes(line)
            }
            line.startsWith("#EXT-X-MEDIA:", ignoreCase = true) -> {
                val attrs = parseHlsAttributes(line)
                val type = attrs["TYPE"].orEmpty().trim().uppercase()
                val groupId = attrs["GROUP-ID"].orEmpty().trim()
                val uri = attrs["URI"]?.trim()?.takeIf { it.isNotEmpty() }?.let { ref ->
                    resolveHlsUrl(baseUrl, ref)
                }
                media += HlsMasterRendition(
                    type = type,
                    groupId = groupId,
                    name = attrs["NAME"].orEmpty(),
                    uri = uri,
                    isDefault = attrs["DEFAULT"].equals("YES", ignoreCase = true),
                    rawLine = line,
                )
            }
            line.startsWith("#EXT-X-SESSION-KEY:", ignoreCase = true) -> {
                hasSessionKey = true
                val method = parseHlsAttributes(line)["METHOD"].orEmpty().trim().uppercase()
                if (method.isNotEmpty()) sessionKeyMethods += method
            }
            line.startsWith("#EXT-X-VERSION:", ignoreCase = true) ||
                line.equals("#EXT-X-INDEPENDENT-SEGMENTS", ignoreCase = true) -> {
                headerLines += line
            }
            line.startsWith("#") -> Unit
            else -> {
                val streamInf = pendingStreamInf ?: return@forEach
                val resolved = resolveHlsUrl(baseUrl, line)
                    ?: throw IllegalArgumentException("m3u8 清晰度地址无效")
                variants += HlsMasterVariant(
                    uri = resolved,
                    bandwidth = pendingStreamInfAttrs["BANDWIDTH"]?.toLongOrNull() ?: 0L,
                    audioGroupId = pendingStreamInfAttrs["AUDIO"]?.trim()?.takeIf { it.isNotEmpty() },
                    rawStreamInf = streamInf,
                )
                pendingStreamInf = null
                pendingStreamInfAttrs = emptyMap()
            }
        }
    }
    if (variants.isEmpty()) {
        throw IllegalArgumentException("m3u8 主播放列表没有可用清晰度")
    }
    return HlsMasterPlaylist(
        variants = variants,
        media = media,
        headerLines = headerLines,
        hasSessionKey = hasSessionKey,
        sessionKeyMethods = sessionKeyMethods,
    )
}

internal fun replaceHlsUriAttribute(line: String, newUri: String): String {
    val quoted = Regex("(?i)URI\\s*=\\s*\"[^\"]*\"")
    if (quoted.containsMatchIn(line)) {
        return quoted.replaceFirst(line, "URI=\"$newUri\"")
    }
    val bare = Regex("(?i)URI\\s*=\\s*[^,]+")
    return bare.replaceFirst(line, "URI=\"$newUri\"")
}

internal fun removeHlsAttribute(line: String, attributeName: String): String {
    val colon = line.indexOf(':')
    if (colon < 0) return line
    val prefix = line.substring(0, colon + 1)
    val parts = splitHlsAttributeParts(line.substring(colon + 1))
    val filtered = parts.filterNot { part ->
        part.substringBefore('=').trim().equals(attributeName, ignoreCase = true)
    }
    return prefix + filtered.joinToString(",")
}

/** 把媒体播放列表改写成全部指向本地文件的相对 URI 列表；保留原有标签与顺序。 */
internal fun buildLocalMediaPlaylist(
    playlist: HlsMediaPlaylist,
    keyLocalName: (HlsMediaLine.Key) -> String?,
    mapLocalName: (HlsMediaLine.InitMap) -> String?,
    segmentLocalName: (Int, HlsMediaLine.Segment) -> String,
): String {
    val output = ArrayList<String>()
    var segmentIndex = 0
    playlist.lines.forEach { entry ->
        when (entry) {
            is HlsMediaLine.Raw -> output += entry.text
            is HlsMediaLine.Key -> {
                if (entry.method == "NONE" || entry.uri == null) {
                    output += entry.raw
                } else {
                    val local = keyLocalName(entry)
                        ?: throw IllegalArgumentException("m3u8 加密密钥缺少本地文件名")
                    output += replaceHlsUriAttribute(entry.raw, local)
                }
            }
            is HlsMediaLine.InitMap -> {
                if (entry.uri == null) {
                    output += entry.raw
                } else {
                    val local = mapLocalName(entry)
                        ?: throw IllegalArgumentException("m3u8 初始化分片缺少本地文件名")
                    val rewritten = replaceHlsUriAttribute(entry.raw, local)
                    output += removeHlsAttribute(rewritten, "BYTERANGE")
                }
            }
            is HlsMediaLine.Segment -> {
                output += segmentLocalName(segmentIndex, entry)
                segmentIndex++
            }
        }
    }
    return output.joinToString("\n") + "\n"
}

/** 主播放列表只保留选中的视频清晰度与音频轨，并改写成本地相对 URI。 */
internal fun buildLocalMasterPlaylist(
    master: HlsMasterPlaylist,
    variant: HlsMasterVariant,
    localVideoPlaylistName: String,
    audio: HlsMasterRendition?,
    localAudioPlaylistName: String?,
): String {
    val output = ArrayList<String>()
    output += "#EXTM3U"
    output += master.headerLines
    if (audio != null && localAudioPlaylistName != null) {
        output += replaceHlsUriAttribute(audio.rawLine, localAudioPlaylistName)
    }
    output += variant.rawStreamInf
    output += localVideoPlaylistName
    return output.joinToString("\n") + "\n"
}

/** 从 URL 路径猜 HLS 分片文件扩展名（仅允许安全扩展名，默认 ts）。 */
internal fun hlsFileExtension(url: String, fallback: String = "ts"): String {
    val path = runCatching { java.net.URI(url).path }.getOrNull()
        ?: url.substringBefore('?').substringBefore('#')
    val ext = path.substringAfterLast('.', "").lowercase()
    return if (ext in HLS_ALLOWED_EXTENSIONS) ext else fallback
}

private val HLS_ALLOWED_EXTENSIONS = setOf(
    "ts", "m4s", "mp4", "m4v", "aac", "mp3", "webm", "m4a", "mov",
)
