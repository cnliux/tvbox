package com.tvbox.app.data

import android.content.Context

/** 定时关闭的到期时间持久化：仅保存分钟档位与 deadline，重启后可继续倒计时。 */
class SleepTimerStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs by lazy { appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }

    fun load(): Pair<Int, Long>? {
        val deadline = prefs.getLong(KEY_DEADLINE, 0L)
        val minutes = prefs.getInt(KEY_MINUTES, 0)
        if (deadline <= 0L || minutes <= 0) return null
        return minutes to deadline
    }

    fun save(minutes: Int, deadlineMs: Long) {
        prefs.edit()
            .putInt(KEY_MINUTES, minutes)
            .putLong(KEY_DEADLINE, deadlineMs)
            .apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_MINUTES).remove(KEY_DEADLINE).apply()
    }

    private companion object {
        const val PREF_NAME = "tvbox.sleep.timer"
        const val KEY_MINUTES = "minutes"
        const val KEY_DEADLINE = "deadlineMs"
    }
}
