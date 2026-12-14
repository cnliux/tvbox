package com.tvbox.app.spider

/**
 * 一个 csp_ spider 站点的完整描述。编码进 ApiLine.baseUrls 的伪 URL 由 [SpiderSourceCodec]
 * 负责编解码，使现有源管理/持久化/镜像选择链路无需改动即可承载爬虫站点。
 *
 * 伪 URL 形如：
 *   tvbox-spider://csp_<api>|<base64url(json)>
 * 其中 json 携带 siteKey、ext、jar、name 等；base64 后用 URL_SAFE 且不补 '='。
 */
data class SpiderSource(
    val api: String,
    val siteKey: String,
    val ext: String,
    val jar: String,
    val name: String = "",
    val searchable: Boolean = true,
    val quickSearch: Boolean = false,
) {
    companion object {
        const val SCHEME = "tvbox-spider://"
    }
}
