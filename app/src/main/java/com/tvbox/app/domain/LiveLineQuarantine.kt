package com.tvbox.app.domain

import java.util.concurrent.ConcurrentHashMap

/**
 * 坏线路隔离：连续失败达到阈值的线路直接跳过，起播成功即清零解除。
 *
 * 与持久化的 [LineQualityRecord] 分工互补：质量表只影响排序、绝不剔除线路；
 * 这里补足「确认死亡的线路不再反复撞」，避免每次换台/自动容错都白等超时。
 * 传入 [store] 后快照可跨重启沿用；未传时退化为纯内存（单测默认路径）。
 * 全部线路都被隔离时调用方必须回退原下标——绝不因隔离造成彻底无源。
 */
interface QuarantineSnapshotStore {
    fun load(): Map<String, Int>
    fun save(snapshot: Map<String, Int>)
}

class LiveLineQuarantine(
    private val failureThreshold: Int = QUARANTINE_FAILURE_THRESHOLD,
    private val store: QuarantineSnapshotStore? = null,
) {

    private val consecutiveFailures = ConcurrentHashMap<String, Int>().apply {
        store?.runCatching { load() }?.getOrNull()?.let(::putAll)
    }

    private fun persist() {
        store?.let { snapshotStore ->
            runCatching { snapshotStore.save(consecutiveFailures) }
        }
    }

    fun recordFailure(channelKey: String, lineIndex: Int) {
        if (channelKey.isBlank() || lineIndex < 0) return
        consecutiveFailures.merge(quarantineKey(channelKey, lineIndex), 1, Int::plus)
        persist()
    }

    fun recordSuccess(channelKey: String, lineIndex: Int) {
        consecutiveFailures.remove(quarantineKey(channelKey, lineIndex))
        persist()
    }

    fun isQuarantined(channelKey: String, lineIndex: Int): Boolean =
        (consecutiveFailures[quarantineKey(channelKey, lineIndex)] ?: 0) >= failureThreshold

    /** 自动容错用：从 [fromIndex] 向后找首个未隔离线路下标；全部隔离返回 -1（按线路用尽处理）。 */
    fun nextUsableIndex(channelKey: String, fromIndex: Int, lineCount: Int): Int {
        if (lineCount <= 0) return -1
        val start = fromIndex.coerceIn(-1, lineCount - 1)
        for (offset in 1..lineCount) {
            val index = (start + offset) % lineCount
            if (!isQuarantined(channelKey, index)) return index
        }
        return -1
    }

    /** 进台择优用：首选下标被隔离时改取源内首个未隔离线路；全部隔离时原样返回 [preferred]。 */
    fun usablePreferredIndex(channelKey: String, preferred: Int, lineCount: Int): Int {
        if (preferred !in 0 until lineCount) return preferred.coerceIn(0, (lineCount - 1).coerceAtLeast(0))
        if (!isQuarantined(channelKey, preferred)) return preferred
        return (0 until lineCount).firstOrNull { !isQuarantined(channelKey, it) } ?: preferred
    }

    fun clear() {
        consecutiveFailures.clear()
        persist()
    }

    private fun quarantineKey(channelKey: String, lineIndex: Int) = "$channelKey#$lineIndex"

    companion object {
        /**
         * 连续失败 3 次即隔离。与「缓冲/卡死先原地重连 2 次再换线」的既有节奏叠加后，
         * 约等于同一线路两次进台都没救回来才拉黑，避免偶发一次超时就把线路雪藏。
         */
        const val QUARANTINE_FAILURE_THRESHOLD = 3
    }
}
