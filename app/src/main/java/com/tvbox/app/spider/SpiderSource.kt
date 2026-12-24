package com.tvbox.app.spider

/**
 * 一个 spider 站点的完整描述。编码进 ApiLine.baseUrls 的伪 URL 由 [SpiderSourceCodec]
 * 负责编解码，使现有源管理/持久化/镜像选择链路无需改动即可承载爬虫站点。
 *
 * 伪 URL 形如：
 *   tvbox-spider://csp_<api>|<base64url(json)>
 * 其中 json 携带 siteKey、ext、jar、name 等；base64 后用 URL_SAFE 且不补 '='。
 *
 * 站点类型（对齐 TVBox 生态）：
 * - type 0/3：api 以 `csp_` 开头，入口类由 spider jar 提供（type 3 通常站点自带 jar）；
 * - type 4：api 是 .js 脚本地址，由 JS 运行时（Rhino）承载；
 * - .py 结尾的 api 目前保留建模但不支持运行（无 Python 运行时），导入后明确提示。
 */
data class SpiderSource(
    val api: String,
    val siteKey: String,
    val ext: String,
    val jar: String,
    val name: String = "",
    val searchable: Boolean = true,
    val quickSearch: Boolean = false,
    /** TVBox site 原始 type（0/3 jar spider、4 js spider），默认 3 与历史伪 URL 兼容。 */
    val type: Int = 3,
    /** filterable 原始字段：站点是否提供筛选。 */
    val filterable: Boolean = true,
    /** 站点级请求头（sites[].header），JSON 字符串；JS 运行时作为 req 默认头。 */
    val header: String = "",
    /** 站点级分类限定（sites[].categories），JSON 数组字符串。 */
    val categories: String = "",
    /** 禁止从该站切换其他播放源（sites[].changeable=0，FongMi 默认 1）。 */
    val changeable: Boolean = true,
    /** 站点级点击脚本（sites[].click）：嗅探播放页时注入 WebView。 */
    val click: String = "",
    /** 站点级请求超时秒数（sites[].timeout），0 表示用全局默认（FongMi 默认 15）。 */
    val timeoutSec: Int = 0,
    /** 站点级解析 URL 前缀（sites[].playUrl），如 parse:/json:。 */
    val playUrl: String = "",
    /** 站点级弹幕自动搜索开关（sites[].danmaku），0 表示禁用。 */
    val danmaku: Int = 1,
    /** 从站点清单隐藏（sites[].hide）。 */
    val hide: Int = 0,
    /** 索引站点（sites[].indexs）。 */
    val indexs: Int = 0,
    /** 搜索关键字转换语系（sites[].lang）。 */
    val lang: String = "",
) {
    companion object {
        const val SCHEME = "tvbox-spider://"

        /** api 是否为 JS 脚本站点（type 4 生态：api 是 .js 文件地址）。 */
        fun isJsApi(api: String): Boolean = api.trim().endsWith(".js", ignoreCase = true)

        /** api 是否为 Python 脚本站点（当前运行时无 Python 解释器，仅建模）。 */
        fun isPyApi(api: String): Boolean = api.trim().endsWith(".py", ignoreCase = true)
    }
}
