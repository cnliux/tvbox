package com.tvbox.app.domain

import java.util.concurrent.ConcurrentHashMap

/**
 * 会话级坏线路隔离（仅内存、不落盘）。
 *
 * 与持久化的 [LineQualityRecord] 分工互补：质量表只影响排序、绝不剔除线路；
 * 这里补足「本次应用生命周期内连续失败达到阈值的线路直接跳过」，
 * 避免每次换台/自动容错都反复撞同一条已确认死亡的线路。
 *
 * 计数按「频道键 + 线路下标」独立累计，任何一次起播成功即清零解除。
 * 全部线路都被隔离时调用方必须回退原下标——绝不因隔离造成彻底无源。
 */
class LiveLineQuarantine(private val failureThreshold: Int = QUARANTINE_FAILURE_THRESHOLD) {

    private val consecutiveFailures = ConcurrentHashMap<String, Int>()

    fun recordFailure(channelKey: String, lineIndex: Int) {
        if (channelKey.isBlank() || lineIndex < 0) return
        consecutiveFailures.merge(quarantineKey(channelKey, lineIndex), 1, Int::plus)
    }

    fun recordSuccess(channelKey: String, lineIndex: Int) {
        consecutiveFailures.remove(quarantineKey(channelKey, lineIndex))
    }

    fun isQuarantined(channelKey: String, lineIndex: Int): Boolean =
        (consecutiveFailures[quarantineKey(channelKey, lineIndex)] ?: 0) >= failureThreshold

    /** 自动容错用：从 [fromIndex] 向后找首个未隔离线路下标；全部隔离返回 -1（按线路用尽处理）。 */
    fun nextUsableIndex(channelKey: String, fromIndex: Int, lineCount: Int): Int {
        for (index in fromIndex + 1 until lineCount) {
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

    fun clear() = consecutiveFailures.clear()

    private fun quarantineKey(channelKey: String, lineIndex: Int) = "$channelKey#$lineIndex"

    companion object {
        /**
         * 连续失败 3 次即隔离。与「缓冲/卡死先原地重连 2 次再换线」的既有节奏叠加后，
         * 约等于同一线路两次进台都没救回来才拉黑，避免偶发一次超时就把线路雪藏。
         */
        const val QUARANTINE_FAILURE_THRESHOLD = 3
    }
}
