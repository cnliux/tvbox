package com.tvbox.app.data.network

/**
 * 设置页「网络诊断」只读快照（P2-8）。
 *
 * 订阅的 `doh` / `hosts` / `proxy` / `headers` / `ads` / `flags` 全部在后台生效，用户遇到「某站打不开」
 * 时无法区分是订阅网络段没生效、还是站点本身挂了。这里只展示**当前生效值**，不做任何联网测试
 * （测速/测 DNS 的超时与误报会变成新的排障噪音）。
 */
internal object NetworkDiagnostics {

    data class Row(val title: String, val value: String)

    fun rows(dohMode: String): List<Row> {
        val overrides = SubscriptionNetworkOverrides
        val templates = overrides.currentDohTemplates().size
        val hosts = overrides.currentHostLines().size
        val proxies = overrides.currentCatvodProxies().size
        val headers = overrides.currentHeaderRuleCount()
        val ads = overrides.currentAdHostCount()
        val rules = overrides.currentRules().size
        val parses = overrides.currentParses().size
        val flags = overrides.currentFlags()
        return listOf(
            Row(
                "订阅网络段",
                if (overrides.isInstalled()) "已加载 · DoH/hosts/代理/请求头/广告/旗标均按订阅生效" else "未配置 · 全部走系统默认网络",
            ),
            Row(
                "DNS over HTTPS",
                when {
                    dohMode.equals("system", ignoreCase = true) -> "系统 DNS · 订阅模板 $templates 条（已忽略）"
                    templates == 0 -> "未配置 · 走系统 DNS"
                    dohMode.equals("prefer", ignoreCase = true) -> "优先 DoH · 订阅模板 $templates 条"
                    else -> "跟随订阅 · 系统失败才问 DoH · 模板 $templates 条"
                },
            ),
            Row("Hosts 覆盖", if (hosts == 0) "未配置" else "$hosts 条 · 主网络与爬虫网络同时生效"),
            Row("代理规则", if (proxies == 0) "未配置" else "$proxies 条 · 按 host 生效"),
            Row("请求头规则", if (headers == 0) "未配置" else "$headers 条 · 按 host 注入 OkHttp 请求"),
            Row("广告拦截", if (ads == 0) "未配置" else "$ads 条主机规则"),
            Row("嗅探规则 / 解析接口", "$rules 条 / $parses 个"),
            Row("平台旗标 flags", if (flags.isEmpty()) "未配置" else flags.joinToString("、")),
        )
    }
}
