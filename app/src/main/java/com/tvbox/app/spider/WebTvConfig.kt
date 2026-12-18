package com.tvbox.app.spider

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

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
    val danmaku: String = "",
    val sites: List<WebSite> = emptyList(),
    val parses: List<JsonObject> = emptyList(),
    val lives: List<JsonObject> = emptyList(),
    val proxy: List<String> = emptyList(),
    val rules: List<JsonObject> = emptyList(),
    val doh: List<JsonObject> = emptyList(),
    val ijk: List<JsonObject> = emptyList(),
    val ads: List<String> = emptyList(),
) {
    companion object {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }

        fun parse(raw: String): WebTvConfig? = runCatching {
            json.decodeFromString<WebTvConfig>(raw)
        }.getOrNull()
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
    @SerialName("quickSearch") val quickSearch: Int = 0,
    @SerialName("filterable") val filterable: Int = 0,
    @SerialName("changeable") val changeable: Int = 0,
    @SerialName("playerType") val playerType: Int = 0,
    @SerialName("type_flag") val typeFlag: Int = 0,
    /** 站点级弹幕开关：0 表示该站禁用点播弹幕；非 0 / 缺省表示允许。 */
    val danmaku: Int = 1,
    /** 站点级点击脚本：嗅探播放页时注入 WebView 的 JS（对齐 FongMi Site.click）。 */
    val click: String = "",
    /** 站点级请求超时（秒）：0 表示沿用全局默认；嗅探/解析时按此收紧。 */
    val timeout: Int = 0,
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
    else -> element.toString()
}

/** 站点使用哪个 jar：站点级 jar 优先，否则回落全局 spider。 */
fun WebSite.resolveJar(globalSpider: String): String = jar.takeIf { it.isNotBlank() } ?: globalSpider

/** 是否是可由 spider 运行时承载的 csp_ 站点（jar 由站点级或全局 spider 提供，另由 resolveJar 决定）。 */
fun WebSite.isCsp(): Boolean = type == 3 && api.startsWith("csp_")
