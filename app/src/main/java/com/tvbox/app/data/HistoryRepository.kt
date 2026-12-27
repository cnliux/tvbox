package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.HistoryPolicy
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.domain.isBlockedContent
import com.tvbox.app.domain.monotonicPosition
import com.tvbox.app.domain.recordWeekdayObservation
import com.tvbox.app.domain.trimByVolume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// 契约已迁移到 domain；保留同包别名，确保既有 import 与 public API 不变。
typealias HistoryRepository = com.tvbox.app.domain.HistoryRepository

class SharedHistoryRepository internal constructor(
    private val appContext: Context? = null,
    private val testPrefs: android.content.SharedPreferences? = null,
    private val settingsProvider: (() -> AppSettings)? = null,
) : HistoryRepository {
    // 实际使用的 SharedPreferences：测试时由 testPrefs 注入，生产时从 appContext 懒加载。
    private val prefs: android.content.SharedPreferences
        get() = testPrefs ?: run {
            val ctx = appContext ?: throw IllegalStateException(
                "SharedHistoryRepository needs either a Context or injected test SharedPreferences"
            )
            ctx.applicationContext.getSharedPreferences("watch_history", Context.MODE_PRIVATE)
        }
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * 公开构造器（生产用）：接收 Android Context，settingsProvider 默认为 null。
     */
    constructor(context: Context) : this(appContext = context.applicationContext)

    /**
     * 内部构造器：供单元测试直接注入 SharedPreferences 和 settings 探针，规避 Android Context 依赖。
     * [settingsProvider] 返回的 AppSettings 控制策略与 TTL 行为；传 null 时使用全量默认值。
     * 仅在 com.tvbox.app.data 包内可见。
     */
    internal constructor(
        testPrefs: android.content.SharedPreferences,
        settingsProvider: (() -> AppSettings)?,
    ) : this(appContext = null, testPrefs = testPrefs, settingsProvider = settingsProvider)

    /** 读取当前生效的 AppSettings；未注入时回退全量默认值。 */
    private fun currentAppSettings(): AppSettings =
        try { settingsProvider?.invoke() ?: AppSettings() } catch (_: Exception) { AppSettings() }

    override suspend fun getHistory(): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock { displayHistory(readRawHistory() ?: emptyList()) }
    }

    override suspend fun saveProgress(
        item: WatchHistoryItem,
        maxItems: Int,
    ): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            // 写回路径只使用原始存储态：展示层的脱敏/TTL/屏蔽过滤绝不能落到磁盘。
            val history = readRawHistory() ?: return@withLock emptyList()
            val settings = currentAppSettings()
            // S1-06 OFF 策略：跳过写入，返回展示态列表（不破坏已有记录）。
            if (settings.historyPolicy == HistoryPolicy.OFF) return@withLock displayHistory(history)
            // S1-06 访客模式：历史不写。
            if (settings.guestModeActive) return@withLock displayHistory(history)
            // #318 兼容旧开关，优先于新策略（用户手动开启的旧开关仍生效）。
            if (settings.historyPrivacyMode) return@withLock displayHistory(history)

            // 播放器尚未 READY 时保存会带 duration=0；若直接覆盖，历史进度条会归零且
            // 提前退出时永久丢失总时长。此时沿用同一集已有记录的时长。
            val previousSameEpisode = history.firstOrNull {
                it.apiLineId == item.apiLineId && it.movieId == item.movieId &&
                    (it.episodeIndex == item.episodeIndex || it.episodeUrl == item.episodeUrl)
            }
            val previousSameMovie = history.firstOrNull {
                it.apiLineId == item.apiLineId && it.movieId == item.movieId
            }
            val durationMs = if (item.durationMs > 0L) item.durationMs else previousSameEpisode?.durationMs ?: 0L
            // T5-31：进度单调闸——旧协程/旧记录回写更早进度时，沿用已有值，进度不倒退。
            val positionMs = monotonicPosition(previousSameEpisode, item)
            // #317：addedAt 只在首次加入该影片时写入，后续观看只刷新 updatedAt。
            // 旧数据没有该字段（解码为 0），这里补写当前时间，保证「添加时间」排序可用。
            val nowMs = System.currentTimeMillis()
            val addedAtEpochMs = previousSameMovie?.addedAtEpochMs?.takeIf { it > 0L } ?: nowMs
            // 播放进度保存不携带跨源检查结果：保留同一影片已有的检查信息，避免被回写覆盖。
            val latestEpisodeCount = maxOf(
                item.latestEpisodeCount.coerceAtLeast(0),
                previousSameMovie?.latestEpisodeCount?.coerceAtLeast(0) ?: 0,
            )
            val lastUpdateCheckEpochMs = maxOf(
                item.lastUpdateCheckEpochMs.coerceAtLeast(0L),
                previousSameMovie?.lastUpdateCheckEpochMs?.coerceAtLeast(0L) ?: 0L,
            )
            val updatedItem = item.copy(
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtEpochMs = nowMs,
                addedAtEpochMs = addedAtEpochMs,
                latestEpisodeCount = latestEpisodeCount,
                lastUpdateCheckEpochMs = lastUpdateCheckEpochMs,
            )
            val updated = buildList {
                add(updatedItem)
                history
                    .filterNot { it.apiLineId == item.apiLineId && it.movieId == item.movieId }
                    .forEach(::add)
            }.take(maxItems.coerceAtLeast(1))
                .let { trimByVolume(it) }
            check(prefs.edit().putString(KEY_ITEMS, json.encodeToString(updated)).commit()) {
                "Unable to save watch history"
            }
            displayHistory(updated)
        }
    }

    override suspend fun updateEpisodeCheck(
        apiLineId: String,
        movieId: Int,
        latestEpisodeCount: Int,
        checkedAtEpochMs: Long,
    ): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val history = readRawHistory() ?: return@withLock emptyList()
            val index = history.indexOfFirst { it.apiLineId == apiLineId && it.movieId == movieId }
            if (index < 0) return@withLock displayHistory(history)
            val current = history[index]
            val mergedLatest = maxOf(
                current.latestEpisodeCount.coerceAtLeast(0),
                latestEpisodeCount.coerceAtLeast(0),
            )
            val mergedCheckedAt = maxOf(
                current.lastUpdateCheckEpochMs.coerceAtLeast(0L),
                checkedAtEpochMs.coerceAtLeast(0L),
            )
            if (mergedLatest == current.latestEpisodeCount && mergedCheckedAt == current.lastUpdateCheckEpochMs) {
                return@withLock displayHistory(history)
            }
            val updated = history.toMutableList().also {
                it[index] = current.copy(
                    latestEpisodeCount = mergedLatest,
                    lastUpdateCheckEpochMs = mergedCheckedAt,
                    // 真实增长（此前已知集数 >0 且新集数更高）才落更新日观察；
                    // 首次建立基线不算「更新」，避免把检查日误当更新日。
                    updateWeekdayCounts = if (
                        current.latestEpisodeCount > 0 &&
                        mergedLatest > current.latestEpisodeCount
                    ) {
                        recordWeekdayObservation(current.updateWeekdayCounts, mergedCheckedAt)
                    } else {
                        current.updateWeekdayCounts
                    },
                )
            }
            check(prefs.edit().putString(KEY_ITEMS, json.encodeToString(updated)).commit()) {
                "Unable to update watch history episode check"
            }
            displayHistory(updated)
        }
    }

    override suspend fun clearHistory(): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(prefs.edit().remove(KEY_ITEMS).commit()) { "Unable to clear watch history" }
            emptyList()
        }
    }

    override suspend fun removeHistoryItem(
        apiLineId: String,
        movieId: Int,
    ): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val history = readRawHistory() ?: return@withLock emptyList()
            val updated = history.filterNot {
                it.apiLineId == apiLineId && it.movieId == movieId
            }
            check(prefs.edit().putString(KEY_ITEMS, json.encodeToString(updated)).commit()) {
                "Unable to remove watch history item"
            }
            displayHistory(updated)
        }
    }

    override suspend fun removeHistoryItems(items: List<Pair<String, Int>>): List<WatchHistoryItem> =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext getHistory()
            mutex.withLock {
                val history = readRawHistory() ?: return@withLock emptyList()
                val keys = items.toSet()
                val updated = history.filterNot { (it.apiLineId to it.movieId) in keys }
                check(prefs.edit().putString(KEY_ITEMS, json.encodeToString(updated)).commit()) {
                    "Unable to remove watch history items"
                }
                displayHistory(updated)
            }
        }

    override suspend fun reassignSource(
        oldApiLineId: String,
        oldMovieId: Int,
        newApiLineId: String,
        newMovieId: Int,
        newApiLineName: String,
    ): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val history = readRawHistory() ?: return@withLock emptyList()
            val index = history.indexOfFirst {
                it.apiLineId == oldApiLineId && it.movieId == oldMovieId
            }
            if (index < 0) return@withLock displayHistory(history)
            // 新源下已有同片记录（例如用户已从搜索重开过）：旧记录直接删除，避免重复条目。
            val targetExists = history.any {
                it.apiLineId == newApiLineId && it.movieId == newMovieId
            }
            val updated = if (targetExists) {
                history.filterIndexed { i, _ -> i != index }
            } else {
                history.toMutableList().also { list ->
                    list[index] = list[index].copy(
                        apiLineId = newApiLineId,
                        apiLineName = newApiLineName,
                        movieId = newMovieId,
                        // 旧源的线路下标/播放地址对新源无意义：清掉，续播时按集名重新定位。
                        sourceIndex = 0,
                        sourceName = "",
                        episodeUrl = "",
                    )
                }
            }
            check(prefs.edit().putString(KEY_ITEMS, json.encodeToString(updated)).commit()) {
                "Unable to reassign watch history source"
            }
            displayHistory(updated)
        }
    }

    /**
     * 读取原始持久化历史（不做展示层过滤/脱敏）。
     * 返回 null 表示「存量数据存在但解码失败」（数据损坏/字段变更），
     * 写路径必须拒绝用空表覆盖，避免整段历史被误清空。
     */
    private fun readRawHistory(): List<WatchHistoryItem>? {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<WatchHistoryItem>>(raw)
        }.getOrNull()
            ?.sortedByDescending { it.updatedAtEpochMs }
    }

    /**
     * 由原始历史生成展示态：屏蔽词过滤、TTL 过滤、按隐私策略脱敏。
     * 仅用于 [getHistory] 与写操作返回值；任何写回磁盘的输入都必须来自 [readRawHistory]。
     */
    private fun displayHistory(raw: List<WatchHistoryItem>): List<WatchHistoryItem> =
        raw.filterNot { isBlockedContent(it.movieName, it.typeName, it.remarks, it.episodeTitle) }
            .filter { appliesTtl(it) }
            .map { applyHistoryPolicy(it) }

    /**
     * 判断条目是否命中 TTL 阈值。
     * ttlDays <= 0 表示永不清理；> 0 时以 addedAtEpochMs 为基准计算过期。
     */
    private fun appliesTtl(item: WatchHistoryItem): Boolean {
        val ttlDays = currentAppSettings().watchHistoryTtlDays
        if (ttlDays <= 0) return true
        val ageMs = System.currentTimeMillis() - item.addedAtEpochMs
        val thresholdMs = ttlDays * 86_400_000L
        return ageMs <= thresholdMs
    }

    /**
     * 按当前策略改写条目：TITLE_ONLY 时剥离敏感字段，OFF/FULL 时原样返回。
     */
    private fun applyHistoryPolicy(item: WatchHistoryItem): WatchHistoryItem {
        return when (currentAppSettings().historyPolicy) {
            HistoryPolicy.FULL -> item
            HistoryPolicy.TITLE_ONLY -> item.copy(
                apiLineId = "",
                apiLineName = "",
                episodeUrl = "",
                sourceIndex = 0,
                sourceName = "",
                positionMs = 0L,
            )
            HistoryPolicy.OFF -> item // OFF 模式下不会进入此处（saveProgress 已拦截），防御性保留
        }
    }

    private companion object {
        const val KEY_ITEMS = "items"
    }
}
