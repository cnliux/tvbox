package com.tvbox.app.data

import com.tvbox.app.domain.AppSettings

interface AppSettingsRepository {
    suspend fun getSettings(): AppSettings
    suspend fun saveSettings(settings: AppSettings): AppSettings

    /** 测速延迟持久化：value 为 null 表示测速失败，缺失的 key 表示未测速。 */
    suspend fun getSpeedLatencies(): Map<String, Long?> = emptyMap()
    suspend fun saveSpeedLatencies(latencies: Map<String, Long?>) {}

    /** 各线路最近一次测速成功的时间戳（毫秒），用于跨会话按 TTL 复用延迟结果。 */
    suspend fun getSpeedLatencyTimes(): Map<String, Long> = emptyMap()
    suspend fun saveSpeedLatencyTimes(testedAtMs: Map<String, Long>) {}

    /** 最近一轮源健康体检的时间戳（毫秒），跨会话防重复：一天只跑一轮，避免源被封锁。 */
    suspend fun getLastSourceHealthCheckAtMs(): Long = 0L
    suspend fun saveLastSourceHealthCheckAtMs(atMs: Long) {}
}
