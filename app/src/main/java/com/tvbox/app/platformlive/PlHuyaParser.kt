package com.tvbox.app.platformlive

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

/**
 * 虎牙解析纯函数（无网络、无 Android 依赖，JVM 单测直接覆盖）。
 *
 * 逐条对齐 pure_live `huya_site.dart` 的 `_loadRoomDetail` / `parsePlayQualities` /
 * `getPlayUrl` / `replaceQueryParameter` / `secureHuyaCdnBase`。
 */
internal object PlHuyaParser {

    private val ROOM_DATA_REGEX = Regex("""var\s+TT_ROOM_DATA\s*=\s*(\{[\s\S]*?\})""")
    private val STREAM_REGEX = Regex("""stream:\s*(\{[\s\S]*?\n\s*\})""")
    private val FM_REGEX = Regex("""(^|&)fm=""")
    private val CODEC_REGEX = Regex("""(^|&)codec=""")

    /** 房间页 HTML → 详情；`TT_ROOM_DATA` 缺失视为页面结构变化，直接失败。 */
    fun parseDetail(html: String): PlRoomDetail {
        val roomJson = ROOM_DATA_REGEX.find(html)?.groupValues?.getOrNull(1)?.let(::parseObjectOrNull)
            ?: throw java.io.IOException("虎牙房间信息解析失败")
        // 正则捕获组会连结尾的换行收尾大括号一起带上；pure_live 用 split('\n')[0]
        // 只取第一行，这里同样截断后再解析。
        val streamJson = STREAM_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.substringBefore('\n')
            ?.trim()
            ?.let(::parseObjectOrNull)
        val streamData = streamJson?.arrayOrNull("data")?.firstOrNull()?.objOrNull()
        val info = streamData?.objectOrNull("gameLiveInfo")
        val state = roomJson.text("state")
        val isReplay = roomJson.text("isReplay") == "true"
        val isLiving = state == "ON" && !isReplay

        val lines = ArrayList<PlLine>()
        val qualities = ArrayList<PlQuality>()
        if (isLiving) {
            streamData?.arrayOrNull("gameStreamInfoList")?.forEach { element ->
                val item = element.objOrNull() ?: return@forEach
                val streamName = item.text("sStreamName")
                if (streamName.isEmpty()) return@forEach
                val cdn = item.text("sCdnType")
                val flvUrl = item.text("sFlvUrl")
                if (flvUrl.isNotEmpty()) {
                    lines += PlLine(
                        cdn = cdn,
                        protocol = "flv",
                        base = flvUrl,
                        streamName = streamName,
                        antiCode = item.text("sFlvAntiCode"),
                    )
                }
                val hlsUrl = item.text("sHlsUrl")
                if (hlsUrl.isNotEmpty()) {
                    lines += PlLine(
                        cdn = cdn,
                        protocol = "hls",
                        base = hlsUrl,
                        streamName = streamName,
                        antiCode = item.text("sHlsAntiCode"),
                    )
                }
            }
            val seenRates = HashSet<Int>()
            streamJson?.arrayOrNull("vMultiStreamInfo")?.forEach { element ->
                val item = element.objOrNull() ?: return@forEach
                val label = item.text("sDisplayName")
                if (label.isEmpty() || label.contains("HDR") || label == "4K") return@forEach
                val rate = item.int("iBitRate", -1)
                if (rate < 0 || !seenRates.add(rate)) return@forEach
                qualities += PlQuality(label = label, rate = rate)
            }
            if (qualities.isEmpty()) qualities += PlQuality(label = "原画", rate = 0)
        }

        return PlRoomDetail(
            live = isLiving,
            title = info.text("introduction"),
            anchor = info.text("nick"),
            cover = info.text("screenshot"),
            online = info.int("totalCount"),
            areaName = info.text("gameFullName"),
            lines = lines,
            qualities = qualities,
        )
    }

    /**
     * 拼一条线路：CDN 基址 + `{streamName}.{flv|m3u8}?{antiCode}`。
     *
     * fm 模板存在时按 pure_live 现签；签名失败（租约过期/模板不完整）回退原 antiCode，
     * 与 Dart 的 legacy static token 分支一致。缺 antiCode 的线路返回 null。
     */
    fun buildPlayUrl(line: PlLine, rate: Int, nowMillis: Long, viewerUid: Long = 0L): String? {
        var antiCode = line.antiCode.trim()
        if (antiCode.isEmpty()) return null
        if (FM_REGEX.containsMatchIn(antiCode)) {
            antiCode = runCatching {
                PlSigning.buildHuyaAntiCode(line.streamName, viewerUid, antiCode, nowMillis)
            }.getOrDefault(antiCode)
        }
        if (antiCode.isEmpty()) return null
        if (!CODEC_REGEX.containsMatchIn(antiCode)) antiCode = "$antiCode&codec=264"
        antiCode = replaceQueryParameter(antiCode, "ratio", if (rate > 0) rate.toString() else null)
        val extension = if (line.protocol == "hls") "m3u8" else "flv"
        val base = secureCdnBase(line.base)
        if (base.isEmpty()) return null
        return "$base/${line.streamName}.$extension?$antiCode"
    }

    /** bussLive 的 gid 有 Map/double/int/String 四种历史形态，逐形态收敛。 */
    fun normalizeGid(element: JsonElement?): String {
        val raw = when (element) {
            null -> return ""
            is JsonObject -> when (val value = element["value"]) {
                is JsonPrimitive -> value.content
                null -> ""
                else -> value.toString()
            }
            is JsonPrimitive -> element.content
            else -> element.toString()
        }.trim().substringBefore(',')
        if (raw.isEmpty()) return ""
        // double 形态（如 1.0）收敛为整数；超大数字保持原文，避免精度丢失。
        return if (raw.contains('.')) raw.toDoubleOrNull()?.toLong()?.toString() ?: raw else raw
    }

    /** pure_live `replaceQueryParameter`：替换或删除同名参数，保留其余顺序。 */
    fun replaceQueryParameter(query: String, key: String, value: String?): String {
        val output = ArrayList<String>()
        var replaced = false
        for (segment in query.split('&')) {
            if (segment.isEmpty()) continue
            val separator = segment.indexOf('=')
            val segmentKey = if (separator < 0) segment else segment.substring(0, separator)
            if (segmentKey != key) {
                output += segment
                continue
            }
            if (!replaced && value != null) output += "$key=$value"
            replaced = true
        }
        if (!replaced && value != null) output += "$key=$value"
        return output.joinToString("&")
    }

    /** pure_live `secureHuyaCdnBase`：仅把 huya.com 系的 http 基址升级为 https。 */
    fun secureCdnBase(base: String): String {
        val trimmed = base.trim()
        if (!trimmed.startsWith("http://")) return trimmed
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val host = uri.host.orEmpty()
        if (host != "huya.com" && !host.endsWith(".huya.com")) return trimmed
        return "https://" + trimmed.removePrefix("http://")
    }

    private fun parseObjectOrNull(raw: String): JsonObject? = runCatching {
        Json.parseToJsonElement(raw) as? JsonObject
    }.getOrNull()
}
