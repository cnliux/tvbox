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

/** 归一化用于持久化的直播源地址：保留行内请求头参数，去掉尾部斜杠。 */
fun normalizeLiveSourceStoredUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val endpoint = parseLiveSourceEndpoint(trimmed)
    val base = endpoint.url.trim().trimEnd('/')
    if (base.isBlank()) return ""
    if (endpoint.headers.isEmpty()) return base
    return base + endpoint.headers.entries.joinToString("") { "|${it.key}=${it.value}" }
}

enum class LiveSourceOrigin(val label: String) {
    Subscription("订阅导入"),
    Manual("自定义"),
}

/** 判断直播源来源：被任意订阅 liveUrls 认领即为订阅导入，否则为自定义/手动添加。 */
fun liveSourceOriginOf(settings: AppSettings, rawUrl: String): LiveSourceOrigin {
    val key = liveSourceUrlKey(rawUrl)
    if (key.isBlank()) return LiveSourceOrigin.Manual
    val owned = settings.subscriptionSources.any { subscription ->
        subscription.liveUrls.any { liveSourceUrlKey(it) == key }
    }
    return if (owned) LiveSourceOrigin.Subscription else LiveSourceOrigin.Manual
}

/** 订阅导入直播源后的合并结果；[addedUrls] 为本次新增（已归一化去重）的地址。 */
data class LiveSourceImportResult(
    val settings: AppSettings,
    val addedUrls: List<String>,
    val adoptedDefault: Boolean,
)

/**
 * 把订阅解析出的 IPTV 条目并入统一列表/元数据：
 * - URL 归一化并按 [liveSourceUrlKey] 去重，保留已有顺序与默认源；
 * - 元数据按 URL 键合并（名称/UA/超时/播放器类型，非空优先）；
 * - 首次导入 IPTV 且未显式设置默认源时，自动把首个新增源设为默认。
 */
fun mergeImportedLiveSources(
    settings: AppSettings,
    entries: List<LiveSourceEntry>,
): LiveSourceImportResult {
    val hasExistingIptv = settings.liveSourceUrls.isNotEmpty() ||
        settings.subscriptionSources.any { it.liveUrls.isNotEmpty() }
    val previousDefaultUrl = settings.liveSourceUrls.getOrNull(settings.liveSourceDefaultIndex)
    val previousDefaultKey = previousDefaultUrl?.let(::liveSourceUrlKey)?.takeIf { it.isNotBlank() }

    val mergedUrls = LinkedHashMap<String, String>()
    settings.liveSourceUrls.forEach { raw ->
        val normalized = normalizeLiveSourceStoredUrl(raw)
        val key = liveSourceUrlKey(normalized)
        if (key.isNotBlank()) mergedUrls.putIfAbsent(key, normalized)
    }
    val addedUrls = mutableListOf<String>()
    entries.forEach { entry ->
        val normalized = normalizeLiveSourceStoredUrl(entry.url)
        val key = liveSourceUrlKey(normalized)
        if (key.isNotBlank() && mergedUrls.putIfAbsent(key, normalized) == null) {
            addedUrls += normalized
        }
    }

    val normalizedMeta = LinkedHashMap<String, LiveSourceMeta>()
    settings.liveSourceMeta.forEach { (rawKey, meta) ->
        val key = liveSourceUrlKey(rawKey)
        if (key.isNotBlank()) normalizedMeta[key] = meta
    }
    entries.forEach { entry ->
        val key = liveSourceUrlKey(entry.url)
        if (key.isBlank()) return@forEach
        val existing = normalizedMeta[key]
        val merged = LiveSourceMeta(
            name = entry.name.ifBlank { existing?.name.orEmpty() },
            userAgent = entry.userAgent.ifBlank { existing?.userAgent.orEmpty() },
            timeoutSec = if (entry.timeoutSec > 0) entry.timeoutSec else existing?.timeoutSec ?: 0,
            playerType = if (entry.playerType != 0) entry.playerType else existing?.playerType ?: 0,
        )
        if (merged.name.isNotBlank() || merged.userAgent.isNotBlank() ||
            merged.timeoutSec > 0 || merged.playerType != 0
        ) {
            normalizedMeta[key] = merged
        }
    }

    val urls = mergedUrls.values.toList()
    val adoptedDefault = !hasExistingIptv && previousDefaultKey == null && addedUrls.isNotEmpty()
    val defaultIndex = when {
        adoptedDefault -> urls.indexOfFirst { liveSourceUrlKey(it) == liveSourceUrlKey(addedUrls.first()) }
        previousDefaultKey != null -> urls.indexOfFirst { liveSourceUrlKey(it) == previousDefaultKey }
        else -> -1
    }
    return LiveSourceImportResult(
        settings = settings.copy(
            liveSourceUrls = urls,
            liveSourceMeta = normalizedMeta,
            liveSourceDefaultIndex = defaultIndex,
        ),
        addedUrls = addedUrls,
        adoptedDefault = adoptedDefault && defaultIndex >= 0,
    )
}

/** 手动添加/更新自定义直播源：归一化去重，可同时写入名称与设为默认。 */
fun addCustomLiveSource(
    settings: AppSettings,
    rawUrl: String,
    name: String = "",
    setAsDefault: Boolean = false,
): AppSettings {
    val normalized = normalizeLiveSourceStoredUrl(rawUrl)
    val key = liveSourceUrlKey(normalized)
    if (key.isBlank()) return settings
    val existingUrls = settings.liveSourceUrls
    val previousDefaultKey = existingUrls.getOrNull(settings.liveSourceDefaultIndex)
        ?.let(::liveSourceUrlKey)?.takeIf { it.isNotBlank() }
    val mergedUrls = LinkedHashMap<String, String>()
    existingUrls.forEach { raw ->
        val existingNormalized = normalizeLiveSourceStoredUrl(raw)
        val existingKey = liveSourceUrlKey(existingNormalized)
        if (existingKey.isNotBlank()) mergedUrls.putIfAbsent(existingKey, existingNormalized)
    }
    val urls = if (key in mergedUrls) {
        mergedUrls.values.toList()
    } else {
        mergedUrls[key] = normalized
        mergedUrls.values.toList()
    }
    val targetIndex = when {
        setAsDefault -> urls.indexOfFirst { liveSourceUrlKey(it) == key }
        previousDefaultKey != null -> urls.indexOfFirst { liveSourceUrlKey(it) == previousDefaultKey }
        else -> -1
    }
    val meta = LinkedHashMap<String, LiveSourceMeta>()
    settings.liveSourceMeta.forEach { (rawKey, metaValue) ->
        val metaKey = liveSourceUrlKey(rawKey)
        if (metaKey.isNotBlank()) meta.putIfAbsent(metaKey, metaValue)
    }
    val existingMeta = meta[key]
    val mergedMeta = (existingMeta ?: LiveSourceMeta()).copy(
        name = name.trim().ifBlank { existingMeta?.name.orEmpty() },
    )
    if (mergedMeta.name.isNotBlank() || mergedMeta.userAgent.isNotBlank() ||
        mergedMeta.timeoutSec > 0 || mergedMeta.playerType != 0
    ) {
        meta[key] = mergedMeta
    }
    return settings.copy(
        liveSourceUrls = urls,
        liveSourceMeta = meta,
        liveSourceDefaultIndex = targetIndex,
    )
}

/**
 * 当前生效的 IPTV 源列表：聚合所有「启用」订阅的 liveUrls + 未被任何订阅认领的手动 liveSourceUrls。
 * IPTV 源不按当前订阅隔离：切换订阅不会改变 IPTV 源列表，「合并全部」会合并所有启用订阅的直播源；
 * 禁用订阅的直播源不参与（与视频源禁用语义一致）。
 * 按 URL 去重并保持顺序；行内参数优先于 meta，meta UA 优先于全局 UA。
 */
fun effectiveLiveSources(settings: AppSettings): List<LiveSourceSpec> {
    val subscriptions = settings.subscriptionSources
    val selectedSubscriptions = subscriptions.filter { it.enabled }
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
