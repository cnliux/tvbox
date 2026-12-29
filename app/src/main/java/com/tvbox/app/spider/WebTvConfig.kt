package com.tvbox.app.spider

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * webtv/motao123 config.json 的完整数据模型。未知字段一律忽略（配置源会增删字段）。
 * 站点（sites）在导入时转成 spider 伪 URL 注入 customVideoApiLines；
 * 其余段原样持久化到 [WebTvConfigStore]，由各自消费方按需读取。
 */
@Serializable
data class WebTvConfig(
    val spider: String = "",
    val wallpaper: String = "",
    val logo: String = "",
    val msg: String = "",
    val notice: String = "",
    val danmaku: String = "",
    val sites: List<WebSite> = emptyList(),
    /** FongMi：物件阵列、外部 JSON 阵列网址或两者混用 */
    val parses: List<JsonElement> = emptyList(),
    val lives: List<JsonObject> = emptyList(),
    /** FongMi：物件阵列、外部 JSON 阵列网址或两者混用 */
    val proxy: List<JsonElement> = emptyList(),
    /** FongMi：物件阵列、外部 JSON 阵列网址或两者混用 */
    val rules: List<JsonElement> = emptyList(),
    /** FongMi：物件阵列、外部 JSON 阵列网址或两者混用 */
    val doh: List<JsonElement> = emptyList(),
    /** FongMi：按 host 注入 HTTP 请求标头（object: host / header） */
    val headers: List<JsonElement> = emptyList(),
    val ijk: List<JsonElement> = emptyList(),
    val ads: List<String> = emptyList(),
    /** DNS 覆盖：FongMi 为 string[]（"主机=IP"），同时兼容对象形态。 */
    val hosts: List<JsonElement> = emptyList(),
    /** 全域平台旗标，限定 parse/播放接口适用的播放源 flag。 */
    val flags: List<String> = emptyList(),
    /** 字幕／翻译服务设置（subs.subtitle / subs.translation 等）。 */
    val service: JsonObject? = null,
) {
    companion object {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }

        /**
         * 容错解析：顶层各段独立解析，某一段类型不标准（如 hosts 写成对象、flags 混入对象、
         * 个别 site 字段异常）只跳过该段/该条，不拖垮整份配置。订阅里的 flags/parses/hosts/doh
         * 等辅助段因此不会因为一个字段格式差异被整体丢弃。
         */
        fun parse(raw: String): WebTvConfig? {
            val text = trimJsonPayload(raw)
            if (text.isBlank()) return null
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            fun stringField(key: String): String = when (val element = root[key]) {
                is JsonPrimitive -> if (element is JsonNull) "" else element.content
                else -> ""
            }
            fun elementList(key: String): List<JsonElement> = when (val element = root[key]) {
                null, is JsonNull -> emptyList()
                is JsonArray -> element.toList()
                is JsonObject -> when (key) {
                    "hosts" -> element.entries.flatMap { (host, value) -> hostEntries(host, value) }
                    "headers" -> element.entries.map { (host, header) ->
                        JsonObject(mapOf("host" to JsonPrimitive(host), "header" to header))
                    }
                    "doh" -> if (element.containsKey("url")) {
                        listOf(element)
                    } else {
                        element.entries.mapNotNull { (name, value) ->
                            val url = (value as? JsonPrimitive)?.content?.trim().orEmpty()
                            if (url.isBlank()) null else JsonObject(
                                mapOf("name" to JsonPrimitive(name), "url" to JsonPrimitive(url)),
                            )
                        }
                    }
                    "parses", "rules", "proxy" -> if (
                        element.containsKey("url") || element.containsKey("name") ||
                        element.containsKey("hosts") || element.containsKey("regex")
                    ) {
                        listOf(element)
                    } else {
                        element.entries.mapNotNull { (name, value) ->
                            when (value) {
                                is JsonObject -> if (value.containsKey("name")) {
                                    value
                                } else {
                                    JsonObject(value + ("name" to JsonPrimitive(name)))
                                }
                                is JsonPrimitive -> JsonObject(
                                    mapOf("name" to JsonPrimitive(name), "url" to value),
                                )
                                else -> null
                            }
                        }
                    }
                    else -> listOf(element)
                }
                is JsonPrimitive -> listOf(element)
            }
            fun stringList(key: String): List<String> = when (val element = root[key]) {
                null, is JsonNull -> emptyList()
                is JsonArray -> element.mapNotNull { stringFromElement(it) }
                is JsonObject -> element.entries.mapNotNull { (name, value) ->
                    stringFromElement(value) ?: name.takeIf { it.isNotBlank() }
                }
                is JsonPrimitive -> listOf(element.content).map { it.trim() }.filter { it.isNotEmpty() }
            }
            val sites = runCatching {
                json.decodeFromJsonElement<List<WebSite>>(root["sites"] ?: JsonArray(emptyList()))
            }.getOrElse {
                (root["sites"] as? JsonArray).orEmpty().mapNotNull { element ->
                    runCatching { json.decodeFromJsonElement<WebSite>(element) }.getOrNull()
                }
            }
            val lives = runCatching {
                json.decodeFromJsonElement<List<JsonObject>>(root["lives"] ?: JsonArray(emptyList()))
            }.getOrElse {
                (root["lives"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            }
            val service = when (val element = root["service"]) {
                is JsonObject -> element
                is JsonArray -> element.firstOrNull() as? JsonObject
                else -> null
            }
            return WebTvConfig(
                spider = stringField("spider"),
                wallpaper = stringField("wallpaper"),
                logo = stringField("logo"),
                msg = stringField("msg"),
                notice = stringField("notice"),
                danmaku = stringField("danmaku"),
                sites = sites,
                parses = elementList("parses"),
                lives = lives,
                proxy = elementList("proxy"),
                rules = elementList("rules"),
                doh = elementList("doh"),
                headers = elementList("headers"),
                ijk = elementList("ijk"),
                ads = stringList("ads"),
                hosts = elementList("hosts"),
                flags = stringList("flags"),
                service = service,
            )
        }

        private fun trimJsonPayload(raw: String): String {
            val trimmed = raw.trim { it <= ' ' || it == '\uFEFF' }
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                val end = maxOf(trimmed.lastIndexOf('}'), trimmed.lastIndexOf(']'))
                if (end >= 0) return trimmed.substring(0, end + 1)
            }
            return trimmed
        }

        private fun stringFromElement(element: JsonElement): String? = when (element) {
            is JsonNull -> null
            is JsonPrimitive -> element.content.trim().takeIf { it.isNotEmpty() && it != "null" }
            is JsonObject -> listOf("host", "name", "flag", "value", "url")
                .firstNotNullOfOrNull { key -> (element[key] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() } }
            is JsonArray -> element.mapNotNull { stringFromElement(it) }.joinToString(",").takeIf { it.isNotEmpty() }
        }

        private fun hostEntries(host: String, value: JsonElement): List<JsonElement> {
            val ips = when (value) {
                is JsonPrimitive -> listOf(value.content)
                is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.content }
                else -> emptyList()
            }
            return ips.map { it.trim() }.filter { it.isNotEmpty() }
                .map { JsonPrimitive("$host=$it") }
        }
    }
}

@Serializable
data class WebSite(
    val key: String = "",
    val name: String = "",
    val type: Int = 0,
    val api: String = "",
    val jar: String = "",
    val ext: JsonElement? = null,
    @SerialName("searchable") val searchable: Int = 1,
    @SerialName("quickSearch") val quickSearch: Int = 1,
    @SerialName("filterable") val filterable: Int = 0,
    @SerialName("changeable") val changeable: Int = 1,
    @SerialName("playerType") val playerType: Int = 0,
    @SerialName("type_flag") val typeFlag: Int = 0,
    /** 站点级弹幕开关：0 表示该站禁用点播弹幕；非 0 / 缺省表示允许。 */
    val danmaku: Int = 1,
    /** 站点级点击脚本：嗅探播放页时注入 WebView 的 JS（对齐 FongMi Site.click）。 */
    val click: String = "",
    /** 站点级解析 URL 前缀（对齐 FongMi Site.playUrl，如 parse:/json:）。 */
    val playUrl: String = "",
    /** 站点级请求超时（秒）：FongMi 默认 15；0 表示沿用全局默认。 */
    val timeout: Int = 0,
    /** 从站点清单隐藏（FongMi Site.hide）。 */
    val hide: Int = 0,
    /** 索引站点（FongMi Site.indexs）。 */
    val indexs: Int = 0,
    /** 搜索关键字转换语系（FongMi Site.lang）。 */
    val lang: String = "",
    /** 站点级请求头（对象或字符串原样保留），转 SpiderSource 时序列化为 JSON 文本。 */
    val header: JsonElement? = null,
    /** 站点级 User-Agent（部分配置独立于 header 声明），缺省时并入 header 的 User-Agent。 */
    val ua: String = "",
    /** 站点级分类限定数组，原样保留。 */
    val categories: JsonElement? = null,
    val genre: String = "",
    val style: JsonElement? = null,
    val switchable: Int = 0,
)

/** ext 字段既可能是 JSON 对象，也可能是字符串/URL，按原样转成 spider.init 的 extend 文本。 */
fun WebSite.extAsString(): String = when (val e = ext) {
    null -> ""
    is kotlinx.serialization.json.JsonPrimitive -> e.content
    is JsonObject -> WebTvConfig.json.encodeToString(JsonObject.serializer(), e)
    else -> e.toString()
}

/** header 字段（对象/字符串）统一序列化为 JSON 文本，供 SpiderSource 伪 URL 携带。 */
fun WebSite.headerAsString(): String = jsonElementAsString(header)

/** categories 字段（字符串数组）序列化为 JSON 文本，供 SpiderSource 伪 URL 携带。 */
fun WebSite.categoriesAsString(): String = jsonElementAsString(categories)

internal fun jsonElementAsString(element: JsonElement?): String = when (element) {
    null -> ""
    is kotlinx.serialization.json.JsonPrimitive -> element.content
    is JsonObject -> WebTvConfig.json.encodeToString(JsonObject.serializer(), element)
    is kotlinx.serialization.json.JsonArray ->
        WebTvConfig.json.encodeToString(kotlinx.serialization.json.JsonArray.serializer(), element)
}

/** 站点使用哪个 jar：站点级 jar 优先，否则回落全局 spider。 */
fun WebSite.resolveJar(globalSpider: String): String = jar.takeIf { it.isNotBlank() } ?: globalSpider

/** 是否是可由 spider 运行时承载的 csp_ 站点（jar 由站点级或全局 spider 提供，另由 resolveJar 决定）。 */
fun WebSite.isCsp(): Boolean = type == 3 && api.startsWith("csp_")

/**
 * 合并多份 webtv 配置（合并订阅模式）：sites/parses/lives/rules/headers/hosts/ads/proxy/doh/flags
 * 合并去重（同 key 先出现优先），spider 合并，service/danmaku 等取首个非空。
 * 过滤 `msg` 非空的错误配置；全部无效返回 null。
 */
fun mergeWebTvConfigs(configs: List<WebTvConfig>): WebTvConfig? {
    val valid = configs.filter { it.msg.isBlank() }
    if (valid.isEmpty()) return null
    if (valid.size == 1) return valid[0]
    fun <T> mergeDistinct(lists: List<List<T>>): List<T> {
        val seen = linkedSetOf<T>()
        lists.forEach { seen.addAll(it) }
        return seen.toList()
    }
    val spider = valid.map { it.spider.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(";")
    val sites = valid.flatMap { it.sites }.distinctBy { it.key.ifBlank { it.api } }
    return WebTvConfig(
        spider = spider,
        wallpaper = valid.firstNotNullOfOrNull { it.wallpaper.takeIf { w -> w.isNotBlank() } }.orEmpty(),
        logo = valid.firstNotNullOfOrNull { it.logo.takeIf { l -> l.isNotBlank() } }.orEmpty(),
        notice = valid.firstNotNullOfOrNull { it.notice.takeIf { n -> n.isNotBlank() } }.orEmpty(),
        danmaku = valid.firstNotNullOfOrNull { it.danmaku.takeIf { d -> d.isNotBlank() } }.orEmpty(),
        sites = sites,
        parses = mergeDistinct(valid.map { it.parses }),
        lives = mergeDistinct(valid.map { it.lives }),
        proxy = mergeDistinct(valid.map { it.proxy }),
        rules = mergeDistinct(valid.map { it.rules }),
        doh = mergeDistinct(valid.map { it.doh }),
        headers = mergeDistinct(valid.map { it.headers }),
        ijk = mergeDistinct(valid.map { it.ijk }),
        ads = mergeDistinct(valid.map { it.ads }),
        hosts = mergeDistinct(valid.map { it.hosts }),
        flags = mergeDistinct(valid.map { it.flags }),
        service = valid.firstNotNullOfOrNull { it.service },
    )
}

/** 按站点 key 取该站点所属订阅的 vipFlags；无站点专属配置时回落全局合并 flags。 */
fun vipFlagsForSite(
    siteKey: String,
    siteFlags: Map<String, List<String>>,
    globalFlags: List<String>,
): List<String> {
    val key = siteKey.trim()
    if (key.isNotEmpty()) siteFlags[key]?.let { return it }
    return globalFlags
}
