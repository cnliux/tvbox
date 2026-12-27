package com.tvbox.app.domain

/**
 * 局域网远程管理面的策略（纯领域，便于单测）。
 *
 * 远程管理面向电视所在的内网，默认**监听所有网卡并展示检测到的内网地址**，
 * 手机通过电视端二维码/网址即可在局域网内访问，不再需要会话 token。
 */
object RemoteManagePolicy {
    const val PREFERRED_PORT = 9527
    const val LAN_HOST = "0.0.0.0"

    /** PF-3：单条请求头部行的字符数上限（UTF-8 解码后计数），超限视为恶意洪泛。 */
    const val MAX_HEADER_LINE_CHARS = 8 * 1024

    /** PF-3：请求头部总行数上限（不含请求行与空行终止符）。 */
    const val MAX_HEADER_LINES = 100

    fun bindHost(): String = LAN_HOST

    /** 展示给用户的地址：始终使用检测到的内网地址；检测不到时才退化为回环。 */
    fun displayHost(detectedLanAddress: String): String =
        if (detectedLanAddress.isNotBlank()) detectedLanAddress else "127.0.0.1"

    /**
     * PF-2 CSRF 防护（纯函数，便于单测）。
     *
     * 远程管理是局域网无 token 的有意设计，这里只补浏览器的跨站表单 POST 防线：
     * 浏览器发起跨站 POST 时必然携带 Origin（或 Referer），若其 host(:port) 与请求
     * Host 头不一致即判为跨站伪造，拒绝；不带这两个头的命令行/工具类客户端不受影响
     * （局域网直接访问本就是预期用法）。Origin 优先于 Referer；`Origin: null`
     * （沙箱 iframe / file:// 页面）一律拒绝。
     */
    fun isPostOriginAllowed(origin: String?, referer: String?, host: String?): Boolean {
        val source = origin?.takeIf { it.isNotBlank() }
            ?: referer?.takeIf { it.isNotBlank() }
            ?: return true
        val authority = urlAuthority(source) ?: return false
        val expected = host?.trim().orEmpty()
        return expected.isNotEmpty() && authority.equals(expected, ignoreCase = true)
    }

    /**
     * Host 头白名单：只接受本机/回环/私网 IPv4 与 localhost，拒绝公网域名，
     * 防止 DNS rebinding 让恶意站点以匹配的 Host 绕过 Origin 校验。
     */
    fun isHostAllowed(hostHeader: String?): Boolean {
        val raw = hostHeader?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val host = if (raw.startsWith("[")) {
            raw.substringAfter("[").substringBefore("]")
        } else {
            raw.substringBefore(":")
        }.lowercase()
        if (host == "localhost" || host == "127.0.0.1" || host == "::1") return true
        val match = IPV4.matchEntire(host) ?: return false
        val octets = match.groupValues.drop(1).mapNotNull { it.toIntOrNull() }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return false
        return octets[0] == 10 ||
            octets[0] == 127 ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 169 && octets[1] == 254)
    }

    private val IPV4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    /** 取 URL 的 authority（host[:port]）；无 scheme、解析不出或为 `null` 时返回 null。 */
    private fun urlAuthority(raw: String): String? {
        val trimmed = raw.trim()
        val rest = trimmed.substringAfter("://", trimmed)
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        return authority.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }
}
