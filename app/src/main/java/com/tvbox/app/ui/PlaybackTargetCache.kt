package com.tvbox.app.ui

import java.util.Collections

/**
 * 跨播放会话的解析结果缓存：同一集（原始集地址）在 TTL 内直接复用已解析的
 * [PlaybackVariants]，避免退出重进、来回切集时重复 playerContent、播放页静态提取或 WebView 嗅探。
 *
 * - 进程级 LRU（最多 [MAX_ENTRIES] 条），TTL 与 [com.tvbox.app.spider.SpiderApi.PLAYBACK_CACHE_TTL_MS]
 *   对齐（10 分钟），避免带签名的直链过期后仍被复用；
 * - 只缓存成功结果；订阅切换 / 账号态变化 / 恢复出厂时由 SpiderApi 统一清空。
 */
internal object PlaybackTargetCache {

    internal const val TTL_MS = 10 * 60 * 1000L
    internal const val MAX_ENTRIES = 64

    private data class Entry(
        val variants: PlaybackVariants,
        val insertedAtMs: Long,
    )

    private val entries = Collections.synchronizedMap(
        object : LinkedHashMap<String, Entry>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
                size > MAX_ENTRIES
        },
    )

    /** 缓存键：原始集地址（包装 URL 内已含 lineId，无需重复拼接）。 */
    fun key(rawUrl: String): String = rawUrl.trim()

    fun get(key: String, nowMs: Long = System.currentTimeMillis()): PlaybackVariants? {
        if (key.isBlank()) return null
        synchronized(entries) {
            val entry = entries[key] ?: return null
            if (nowMs < entry.insertedAtMs || nowMs - entry.insertedAtMs >= TTL_MS) {
                entries.remove(key)
                return null
            }
            return entry.variants
        }
    }

    fun put(key: String, variants: PlaybackVariants, nowMs: Long = System.currentTimeMillis()) {
        if (key.isBlank()) return
        synchronized(entries) {
            entries[key] = Entry(variants, nowMs)
        }
    }

    fun clear() {
        entries.clear()
    }

    internal fun size(): Int = entries.size
}
