package com.tvbox.app.data

import com.tvbox.app.util.TLog
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.data.network.executeCancellable
import com.tvbox.app.util.UntrustedInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import okhttp3.FormBody
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * 一条点播弹幕：携带出现时间点（毫秒）与文本，供时间轴同步。
 * [color] 为 ARGB，0 表示默认白色。
 */
data class VodDanmakuMessage(
    val timeMs: Long,
    val text: String,
    val color: Int = 0,
)

/**
 * 点播弹幕加载结果。失败也返回空列表，UI 据此静默关闭弹幕（不弹错误打断播放）。
 */
sealed class VodDanmakuResult {
    data class Success(val messages: List<VodDanmakuMessage>) : VodDanmakuResult()
    object Empty : VodDanmakuResult()
}

/**
 * 点播弹幕解析：对齐 FongMi 的四种文件格式。
 *
 * 1. Bilibili XML：`<i><d p="time,mode,size,color,...">text</d></i>`
 * 2. 逐行 TXT：每行一条 `time,text`（兼容 `[time]text` 与空白分隔）
 * 3. 平台 JSON：`[{"time":x,"text":"..."}]` 或 `{"data":[{"start":x,"content":"..."}]}`
 * 4. 公共弹幕库 danmu.zxz.ee JSON：`{"code":200,"danmuku":[[time, mode, "#RRGGBB", text, timestamp], ...]}`
 * 5. 爱奇艺 protobuf：`.qiyi` 实为 gzip/zlib 压缩的文本，解压后按行解析
 */
object VodDanmakuParser {

    private const val TAG = "TVBoxVodDanmaku"

    /** JSON 解析复用单例（弹幕接口整体量不大，但避免每次请求重建格式器）。 */
    private val json = Json { ignoreUnknownKeys = true }
    private val dTagRegex = Regex("<d")
    private val pValueRegex = Regex("""\bp\s*=\s*["']([^"']*)["']""")
    private const val GREETING_MARKER = "请遵守弹幕礼仪"
    private const val MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024

    /** 主入口：按内容嗅探格式并解析为弹幕列表。返回空列表表示无可解析弹幕。 */
    fun parse(raw: ByteArray): List<VodDanmakuMessage> {
        if (raw.isEmpty()) return emptyList()
        val head = raw.firstOrNull()?.toInt()?.and(0xFF) ?: 0
        // 弹幕接口的常见内容指纹：以 < / <? 开头多为 XML；[ / { 开头多为 JSON；
        // 0x78 开头是 gzip（爱奇艺 .qiyi）；压缩流长度通常远大于前 8 字节。
        return when {
            head == 0x78 && raw.size >= 4 && (raw[1].toInt().and(0xFF) == 0x9C || raw[1].toInt().and(0xFF) == 0x01 || raw[1].toInt().and(0xFF) == 0xDA) -> {
                runCatching { parseCompressed(raw) }.getOrElse { e ->
                    TLog.w(TAG) { "压缩弹幕解析失败: ${e.message}" }
                    emptyList()
                }
            }
            head == '<'.code || (head == 0xEF && raw.size > 3 && raw[1].toInt().and(0xFF) == 0xBB) ->
                parseBilibiliXml(raw.toString(Charsets.UTF_8))
            head == '['.code || head == '{'.code -> parseJson(raw.toString(Charsets.UTF_8))
            else -> parseTextLines(raw.toString(Charsets.UTF_8))
        }
    }

    /** gzip / zlib / raw deflate 逐级尝试解压，解压成功后按文本行解析。 */
    private fun parseCompressed(raw: ByteArray): List<VodDanmakuMessage> {
        val text = decompressText(raw) ?: return emptyList()
        // 压缩解出内容可能仍是 XML（少数平台会包一层）或纯文本行。
        val trimmed = text.trimStart()
        return if (trimmed.startsWith('<')) {
            parseBilibiliXml(text)
        } else {
            parseTextLines(text)
        }
    }

    private fun decompressText(raw: ByteArray): String? {
        val attempts = listOf<() -> InputStream>(
            { GZIPInputStream(ByteArrayInputStream(raw)) },
            { InflaterInputStream(ByteArrayInputStream(raw)) },
            { InflaterInputStream(ByteArrayInputStream(raw), Inflater(true)) },
        )
        for (factory in attempts) {
            val text = runCatching {
                factory().use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_DECOMPRESSED_BYTES) throw IOException("解压内容超过上限")
                        out.write(buffer, 0, read)
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                }
            }.getOrNull()
            if (text != null && text.isNotBlank()) return text
        }
        return null
    }

    /** Bilibili XML：p 属性第一个字段是秒数、第四个是颜色，文本在 <d> 元素内。 */
    private fun parseBilibiliXml(xml: String): List<VodDanmakuMessage> {
        val result = ArrayList<VodDanmakuMessage>()
        var index = 0
        while (true) {
            val open = dTagRegex.find(xml, index) ?: break
            // 找该 <d> 的结束 '>'（p 属性在此标签内）。
            val gt = xml.indexOf('>', open.range.last)
            if (gt < 0) break
            val close = xml.indexOf("</d>", gt + 1)
            if (close < 0) break
            val attr = xml.substring(open.range.last + 1, gt)
            val text = xml.substring(gt + 1, close)
            val fields = parsePFields(attr)
            val seconds = fields.getOrNull(0)?.toDoubleOrNull()
            if (seconds != null && text.isNotBlank()) {
                val sanitized = UntrustedInput.sanitizeDanmaku(text)
                if (sanitized.isNotEmpty() && !isGreeting(sanitized)) {
                    val color = fields.getOrNull(3)?.trim()?.toLongOrNull()
                        ?.takeIf { it > 0L }
                        ?.let { (0xFF000000L or (it and 0xFFFFFFL)).toInt() }
                        ?: 0
                    result.add(
                        VodDanmakuMessage(
                            timeMs = (seconds * 1000L).toLong(),
                            text = sanitized,
                            color = color,
                        ),
                    )
                }
            }
            index = close + 4
        }
        return result
    }

    /** 从 `p="time,mode,size,color,..."` 里取全部字段，取不到返回空列表。 */
    private fun parsePFields(attr: String): List<String> =
        pValueRegex.find(attr)?.groupValues?.getOrNull(1)?.split(',') ?: emptyList()

    /**
     * 平台 JSON：兼容数组与包裹对象，字段名兼容 time/start、text/content。
     * 同时支持公共弹幕库 danmu.zxz.ee 的 `danmuku` 数组-of-数组格式：
     * `[time(秒), mode, "#RRGGBB", text, timestamp]`。
     */
    private fun parseJson(jsonText: String): List<VodDanmakuMessage> {
        val root = runCatching { json.parseToJsonElement(jsonText) }.getOrNull()
            ?: return emptyList()
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> root["danmuku"]?.let { it as? JsonArray }
                ?: root["data"]?.let { if (it is JsonArray) it else runCatching { it.jsonArray }.getOrNull() }
            else -> null
        } ?: return emptyList()
        val result = ArrayList<VodDanmakuMessage>(array.size)
        for (element in array) {
            when (element) {
                is JsonArray -> parseDanmukuArray(element)?.let(result::add)
                is JsonObject -> {
                    val time = element.timeValue() ?: continue
                    val text = element.textValue() ?: continue
                    val sanitized = UntrustedInput.sanitizeDanmaku(text)
                    if (sanitized.isNotEmpty() && !isGreeting(sanitized)) {
                        result.add(
                            VodDanmakuMessage(
                                timeMs = time,
                                text = sanitized,
                                color = element.colorValue(),
                            ),
                        )
                    }
                }
                else -> Unit
            }
        }
        // 按时间排序，保证时间轴推进时按序弹出。
        return result.sortedBy { it.timeMs }
    }

    /** 公共弹幕库单条：`[time, mode, "#RRGGBB", text, timestamp]`。 */
    private fun parseDanmukuArray(element: JsonArray): VodDanmakuMessage? {
        if (element.size < 4) return null
        val seconds = (element[0] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return null
        if (seconds < 0) return null
        val color = parseHexColor((element[2] as? JsonPrimitive)?.content)
        val text = (element[3] as? JsonPrimitive)?.content ?: return null
        val sanitized = UntrustedInput.sanitizeDanmaku(text)
        if (sanitized.isEmpty() || isGreeting(sanitized)) return null
        return VodDanmakuMessage(timeMs = (seconds * 1000L).toLong(), text = sanitized, color = color)
    }

    private fun isGreeting(text: String): Boolean = text.contains(GREETING_MARKER)

    /** `#RRGGBB` / `#AARRGGBB` / `RRGGBB` → ARGB；无法识别返回 0（默认白色）。 */
    private fun parseHexColor(raw: String?): Int {
        val hex = raw?.trim()?.removePrefix("#") ?: return 0
        if (hex.isEmpty()) return 0
        val value = hex.toLongOrNull(16) ?: return 0
        return when (hex.length) {
            6 -> (0xFF000000L or value).toInt()
            8 -> value.toInt()
            else -> 0
        }
    }

    private fun JsonObject.colorValue(): Int {
        val raw = this["color"] as? JsonPrimitive ?: return 0
        val content = raw.content.trim()
        if (content.startsWith("#")) return parseHexColor(content)
        val numeric = content.toLongOrNull() ?: return 0
        return if (numeric in 0L..0xFFFFFFL) (0xFF000000L or numeric).toInt() else numeric.toInt()
    }

    /** 逐行 TXT：兼容 `time,text` / `[time]text` / 空白分隔。 */
    private fun parseTextLines(text: String): List<VodDanmakuMessage> {
        val result = ArrayList<VodDanmakuMessage>()
        text.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val content = trimmed.removePrefix("[").substringAfter("]", trimmed)
            val (timePart, textPart) = splitTimeAndText(content)
            val seconds = timePart.trim().toDoubleOrNull() ?: return@forEach
            val body = textPart.trim()
            if (body.isNotEmpty()) {
                val sanitized = UntrustedInput.sanitizeDanmaku(body)
                if (sanitized.isNotEmpty()) {
                    result.add(VodDanmakuMessage(timeMs = (seconds * 1000L).toLong(), text = sanitized))
                }
            }
        }
        return result
    }

    /** 把一行按首个分隔符拆成时间与文本：`,` / `,` / 空白均可。 */
    private fun splitTimeAndText(line: String): Pair<String, String> {
        val comma = line.indexOf(',')
        if (comma > 0) return line.substring(0, comma) to line.substring(comma + 1)
        val space = line.indexOf(' ')
        if (space > 0) return line.substring(0, space) to line.substring(space + 1)
        return line to ""
    }

    private fun JsonObject.timeValue(): Long? {
        val raw = this["time"] ?: this["start"] ?: this["startTime"] ?: return null
        val prim = raw as? JsonPrimitive ?: return null
        val double = prim.content.toDoubleOrNull() ?: return null
        // 秒或毫秒都可能出现：>1000 视为毫秒，否则按秒换算。
        return if (double >= 1000.0) double.toLong() else (double * 1000).toLong()
    }

    private fun JsonObject.textValue(): String? {
        val raw = this["text"] ?: this["content"] ?: this["msg"] ?: return null
        return (raw as? JsonPrimitive)?.content
    }
}

/**
 * 点播弹幕客户端：负责把 danmaku 模板 URL 替换成真实地址并拉取解析。
 *
 * 占位规则（对齐 FongMi 并扩展公共弹幕库）：
 * - 模板含 `{name}` / `{episode}` / `{url}` / `{urlMd5}` / `{nameMd5}` 占位符 → GET 请求，逐个替换；
 * - 不含占位符 → 用 POST 表单提交 `name` / `episode` 两个字段。
 * [episode] 由调用方传入（当前集数名称/编号，取不到时用空串）。
 * [videoUrl] 为当前集播放链接，供 `{url}`（URL 编码）与 `{urlMd5}`（MD5 十六进制）使用；
 * 公共弹幕库 danmu.zxz.ee 用 `{urlMd5}` 作为 id（平台链接的 MD5 也可命中）。
 */
object VodDanmakuClient {

    /** 公共弹幕库 danmu.zxz.ee 的 JSON 模板：id 取当前集视频链接 MD5。 */
    const val PUBLIC_LIBRARY_TEMPLATE = "https://danmu.zxz.ee/?type=json&id={urlMd5}"

    /** 模板是否依赖当前集视频链接；依赖但链接为空时调用方不应展示弹幕入口。 */
    fun requiresVideoUrl(template: String): Boolean =
        template.contains("{url}") || template.contains("{urlMd5}")

    /**
     * 选择用于弹幕匹配的视频链接：
     * - B站 spider 占位 `aid+BV...` → 还原为 B 站视频页链接；
     * - 原始集数地址本身是受支持的平台视频页 → 直接用原地址（比解析后的流地址更易命中）；
     * - 否则优先用解析后的实际播放地址，解析结果缺失时退回原始地址。
     */
    fun publicVideoUrl(rawUrl: String, resolvedUrl: String? = null): String {
        val raw = rawUrl.trim()
        BILI_PLACEHOLDER_REGEX.matchEntire(raw)?.let { match ->
            return "https://www.bilibili.com/video/${match.groupValues[1]}"
        }
        if (isPlatformVideoUrl(raw)) return raw
        val resolved = resolvedUrl?.trim().orEmpty()
        return if (resolved.startsWith("http://", ignoreCase = true) ||
            resolved.startsWith("https://", ignoreCase = true)
        ) {
            resolved
        } else {
            raw
        }
    }

    /** 是否为公共弹幕库支持解析的平台视频页（B站/腾讯/爱奇艺/芒果/优酷）。 */
    fun isPlatformVideoUrl(url: String): Boolean {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        return PLATFORM_VIDEO_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    private val BILI_PLACEHOLDER_REGEX = Regex("""^\d+\+(BV[0-9A-Za-z]+)$""")
    private val PLATFORM_VIDEO_HOSTS = listOf(
        "bilibili.com",
        "b23.tv",
        "v.qq.com",
        "iqiyi.com",
        "mgtv.com",
        "youku.com",
    )

    /**
     * 拉取并解析当前影片/剧集的弹幕。返回 [VodDanmakuResult]；失败返回 [VodDanmakuResult.Empty]，
     * 不抛异常，UI 据此静默关闭弹幕。
     */
    fun load(
        template: String,
        name: String,
        episode: String,
        videoUrl: String = "",
    ): Flow<VodDanmakuResult> = flow {
        val url = buildUrl(template, name, episode, videoUrl)
        if (url.isBlank()) {
            emit(VodDanmakuResult.Empty)
            return@flow
        }
        val raw = runCatching { fetch(url, template, name, episode) }.getOrNull()
        if (raw == null || raw.isEmpty()) {
            emit(VodDanmakuResult.Empty)
            return@flow
        }
        val messages = VodDanmakuParser.parse(raw)
        if (messages.isEmpty()) {
            emit(VodDanmakuResult.Empty)
        } else {
            emit(VodDanmakuResult.Success(messages))
        }
    }.flowOn(Dispatchers.IO)

    /** 组装请求地址：含占位符走 GET，否则返回空走 POST 表单。 */
    internal fun buildUrl(
        template: String,
        name: String,
        episode: String,
        videoUrl: String = "",
    ): String {
        val t = template.trim()
        if (t.isBlank()) return ""
        val hasPlaceholder = t.contains("{name}") || t.contains("{episode}") ||
            t.contains("{url}") || t.contains("{urlMd5}") || t.contains("{nameMd5}")
        if (!hasPlaceholder) return ""
        val normalizedVideoUrl = videoUrl.trim()
        if (requiresVideoUrl(t) && normalizedVideoUrl.isEmpty()) return ""
        return t
            .replace("{name}", urlEncode(name))
            .replace("{episode}", urlEncode(episode))
            .replace("{url}", urlEncode(normalizedVideoUrl))
            .replace("{urlMd5}", md5Hex(normalizedVideoUrl))
            .replace("{nameMd5}", md5Hex(name))
    }

    internal fun md5Hex(value: String): String {
        if (value.isEmpty()) return ""
        val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            digest.forEach { byte ->
                val v = byte.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"

    /** 拉取原始字节：含占位符走 GET，否则按规范走后端 POST 表单。 */
    private suspend fun fetch(url: String, template: String, name: String, episode: String): ByteArray {
        val request: Request = if (url.isNotBlank()) {
            Request.Builder().url(url).build()
        } else {
            val body = FormBody.Builder()
                .add("name", name)
                .add("episode", episode)
                .build()
            Request.Builder().url(template.trim()).post(body).build()
        }
        return HttpClients.default.executeCancellable(request).use { response ->
            val input = response.body.byteStream()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_DANMAKU_RESPONSE_BYTES) throw IOException("弹幕响应超过大小上限")
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private const val MAX_DANMAKU_RESPONSE_BYTES = 8 * 1024 * 1024
}
