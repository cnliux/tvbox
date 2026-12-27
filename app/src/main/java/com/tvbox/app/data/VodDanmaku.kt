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
 * 4. 爱奇艺 protobuf：`.qiyi` 实为 gzip/zlib 压缩的文本，解压后按行解析
 */
object VodDanmakuParser {

    private const val TAG = "TVBoxVodDanmaku"

    /** JSON 解析复用单例（弹幕接口整体量不大，但避免每次请求重建格式器）。 */
    private val json = Json { ignoreUnknownKeys = true }
    private val dTagRegex = Regex("<d")
    private val pSecondsRegex = Regex("""["']\s*([0-9.-]+)""")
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

    /** Bilibili XML：p 属性第一个字段是秒数，文本在 <d> 元素内。 */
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
            parsePSeconds(attr)?.let { seconds ->
                if (text.isNotBlank()) {
                    val sanitized = UntrustedInput.sanitizeDanmaku(text)
                    if (sanitized.isNotEmpty()) {
                        result.add(VodDanmakuMessage(timeMs = (seconds * 1000L).toLong(), text = sanitized))
                    }
                }
            }
            index = close + 4
        }
        return result
    }

    /** 从 `p="time,mode,size,color,..."` 里取第一个字段（秒），取不到返回 null。 */
    private fun parsePSeconds(attr: String): Double? {
        val match = pSecondsRegex.find(attr) ?: return null
        return match.groupValues[1].toDoubleOrNull()
    }

    /** 平台 JSON：兼容数组与包裹对象，字段名兼容 time/start、text/content。 */
    private fun parseJson(jsonText: String): List<VodDanmakuMessage> {
        val root = runCatching { json.parseToJsonElement(jsonText) }.getOrNull()
            ?: return emptyList()
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> root["data"]?.let {
                if (it is JsonArray) it else runCatching { it.jsonArray }.getOrNull()
            }
            else -> null
        } ?: return emptyList()
        val result = ArrayList<VodDanmakuMessage>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val time = obj.timeValue() ?: continue
            val text = obj.textValue() ?: continue
            val sanitized = UntrustedInput.sanitizeDanmaku(text)
            if (sanitized.isNotEmpty()) {
                result.add(VodDanmakuMessage(timeMs = time, text = sanitized))
            }
        }
        // 按时间排序，保证时间轴推进时按序弹出。
        return result.sortedBy { it.timeMs }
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
 * 占位规则（对齐 FongMi）：
 * - 模板含 `{name}` / `{episode}` 占位符 → GET 请求，逐个替换；
 * - 不含占位符 → 用 POST 表单提交 `name` / `episode` 两个字段。
 * [episode] 由调用方传入（当前集数名称/编号，取不到时用空串）。
 */
object VodDanmakuClient {

    /**
     * 拉取并解析当前影片/剧集的弹幕。返回 [VodDanmakuResult]；失败返回 [VodDanmakuResult.Empty]，
     * 不抛异常，UI 据此静默关闭弹幕。
     */
    fun load(template: String, name: String, episode: String): Flow<VodDanmakuResult> = flow {
        val url = buildUrl(template, name, episode)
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
    internal fun buildUrl(template: String, name: String, episode: String): String {
        val t = template.trim()
        if (t.isBlank()) return ""
        val hasPlaceholder = t.contains("{name}") || t.contains("{episode}")
        if (!hasPlaceholder) return ""
        return t
            .replace("{name}", urlEncode(name))
            .replace("{episode}", urlEncode(episode))
    }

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
