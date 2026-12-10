package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.QuarantineSnapshotStore
import kotlinx.serialization.json.Json

/**
 * 坏线路隔离快照的 Android 落盘实现。
 *
 * 只保存「频道键#线路下标 → 连续失败次数」，不保存 URL、不写 TLog；
 * 超过 3 天未更新即整份作废，避免源站恢复后旧黑名单永久生效。
 */
class AndroidLiveLineQuarantineStore(context: Context) : QuarantineSnapshotStore {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): Map<String, Int> {
        val raw = prefs.getString(KEY_FAILURES, null) ?: return emptyMap()
        val savedAt = prefs.getLong(KEY_SAVED_AT, 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > MAX_AGE_MS) {
            prefs.edit().remove(KEY_FAILURES).remove(KEY_SAVED_AT).apply()
            return emptyMap()
        }
        return runCatching { json.decodeFromString<Map<String, Int>>(raw) }
            .getOrDefault(emptyMap())
    }

    override fun save(snapshot: Map<String, Int>) {
        runCatching {
            prefs.edit()
                .putString(KEY_FAILURES, json.encodeToString(snapshot))
                .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                .apply()
        }
    }

    private companion object {
        const val PREF_NAME = "tvbox.live.quarantine"
        const val KEY_FAILURES = "failures"
        const val KEY_SAVED_AT = "savedAt"
        const val MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000
    }
}
