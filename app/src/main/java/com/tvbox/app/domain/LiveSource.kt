package com.tvbox.app.domain

import kotlinx.serialization.Serializable

/**
 * 单个 IPTV 订阅条目的元数据（来自 TVBox `lives[]` 的 name/ua/timeout/playerType）。
 * 按归一化后的纯 URL 存在 [AppSettings.liveSourceMeta] 中，手动添加的源没有元数据时回退文件名展示。
 */
@Serializable
data class LiveSourceMeta(
    val name: String = "",
    val userAgent: String = "",
    val timeoutSec: Int = 0,
    val playerType: Int = 0,
)

/** 导入阶段解析出的 IPTV 条目（保留元数据，供写入设置与订阅记录）。 */
data class LiveSourceEntry(
    val url: String,
    val name: String = "",
    val userAgent: String = "",
    val timeoutSec: Int = 0,
    val playerType: Int = 0,
)

/** 下发给直播仓库的单个源规格：URL、展示名、请求头与拉取超时。 */
data class LiveSourceSpec(
    val url: String,
    val name: String = "",
    val headers: Map<String, String> = emptyMap(),
    val timeoutSec: Int = 0,
)

/** 归一化直播源 URL：去掉行内参数后 trim 并去掉尾部斜杠（直播源是文件地址，不能补斜杠）。 */
fun normalizeLiveSourceUrl(raw: String): String =
    parseLiveSourceEndpoint(raw).url.trim().trimEnd('/')

/** 直播源去重/元数据查找键：归一化后的纯 URL。 */
fun liveSourceUrlKey(raw: String): String = normalizeLiveSourceUrl(raw)

/**
 * 当前生效的 IPTV 源列表：始终跟随当前订阅，不随「多订阅合并」开关跨订阅合并。
 * - 当前订阅启用：当前订阅的 liveUrls + 未被任何订阅认领的手动 liveSourceUrls；
 * - 当前订阅被禁用：只保留手动源；
 * - 无活动订阅（或活动订阅已不存在）：回退到全部启用订阅的 liveUrls + 手动源（兼容旧数据）。
 * 按 URL 去重并保持顺序；行内参数优先于 meta，meta UA 优先于全局 UA。
 */
fun effectiveLiveSources(settings: AppSettings): List<LiveSourceSpec> {
    val subscriptions = settings.subscriptionSources
    val active = subscriptions.firstOrNull { it.id == settings.activeSubscriptionId }
    val selectedSubscriptions = when {
        active != null -> if (active.enabled) listOf(active) else emptyList()
        else -> subscriptions.filter { it.enabled }
    }
    val ownedKeys = subscriptions.flatMap { it.liveUrls }.mapTo(mutableSetOf()) { liveSourceUrlKey(it) }
    val manualUrls = settings.liveSourceUrls.filter { liveSourceUrlKey(it) !in ownedKeys }
    val candidates = selectedSubscriptions.flatMap { it.liveUrls } + manualUrls
    val seen = mutableSetOf<String>()
    return candidates.mapNotNull { raw ->
        val endpoint = parseLiveSourceEndpoint(raw)
        val url = normalizeLiveSourceUrl(endpoint.url)
        if (url.isBlank() || !seen.add(url)) return@mapNotNull null
        val meta = settings.liveSourceMeta[url]
        val headers = buildMap {
            val ua = meta?.userAgent?.trim().orEmpty()
            if (ua.isNotEmpty()) put("User-Agent", ua)
            putAll(endpoint.headers)
        }
        LiveSourceSpec(
            url = url,
            name = meta?.name?.trim().orEmpty(),
            headers = headers,
            timeoutSec = meta?.timeoutSec?.coerceAtLeast(0) ?: 0,
        )
    }
}

/**
 * 视频源所属的订阅：仅当该视频源被唯一一个「启用」订阅登记时返回该订阅，
 * 无归属或同时被多个启用订阅登记（冲突）时返回 null。
 */
fun subscriptionOwningVideoLine(
    subscriptions: List<SubscriptionSource>,
    apiLineId: String,
): SubscriptionSource? {
    if (apiLineId.isBlank()) return null
    val owners = subscriptions.filter { it.enabled && apiLineId in it.videoLineIds }
    return owners.singleOrNull()
}

/** 直播源展示标签：优先 `lives[].name`，否则回退「源N · 文件名」。 */
fun liveSourceLabel(url: String, name: String, index: Int): String {
    val trimmed = name.trim()
    if (trimmed.isNotEmpty()) return trimmed
    val tail = url.substringAfterLast('/').take(18).ifBlank { url.take(18) }
    return "源${index + 1} · $tail"
}

/**
 * 解析持久化的 IPTV 订阅选择：关闭持久化或 URL 为空/已不存在时返回 -1（合并全部），
 * 否则返回该 URL 在当前生效源列表中的下标。
 */
fun resolveLiveSourceSelectionIndex(
    specs: List<LiveSourceSpec>,
    persistedUrl: String,
    persist: Boolean,
): Int {
    if (!persist) return -1
    val key = liveSourceUrlKey(persistedUrl)
    if (key.isBlank()) return -1
    return specs.indexOfFirst { liveSourceUrlKey(it.url) == key }
}
