package com.tvbox.app.domain

/**
 * 局域网远程管理面的策略（纯领域，便于单测）。
 *
 * 远程管理面向电视所在的内网，默认**监听所有网卡并展示检测到的内网地址**，
 * 手机通过电视端二维码/网址即可在局域网内访问，不再需要会话 token。
 */
object RemoteManagePolicy {
    const val PREFERRED_PORT = 9978
    const val LAN_HOST = "0.0.0.0"

    fun bindHost(): String = LAN_HOST

    /** 展示给用户的地址：始终使用检测到的内网地址；检测不到时才退化为回环。 */
    fun displayHost(detectedLanAddress: String): String =
        if (detectedLanAddress.isNotBlank()) detectedLanAddress else "127.0.0.1"
}
