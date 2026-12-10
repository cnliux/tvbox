package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.EPG_REMINDER_DEFAULT_LEAD_MINUTES
import com.tvbox.app.domain.EpgReminder
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 节目预约本地持久化：SharedPreferences + JSON 数组，读写都不抛异常。 */
@Serializable
private data class EpgReminderList(val reminders: List<EpgReminder> = emptyList())

class EpgReminderStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): List<EpgReminder> = runCatching {
        val raw = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        json.decodeFromString<EpgReminderList>(raw).reminders
    }.getOrDefault(emptyList())

    fun save(reminders: List<EpgReminder>) {
        runCatching {
            prefs.edit()
                .putString(KEY_REMINDERS, json.encodeToString(EpgReminderList(reminders)))
                .apply()
        }
    }

    /** 提醒提前量（分钟）：与预约列表同文件持久化，读写都不抛异常。 */
    fun loadLeadMinutes(): Int = runCatching {
        prefs.getInt(KEY_LEAD_MINUTES, EPG_REMINDER_DEFAULT_LEAD_MINUTES)
    }.getOrDefault(EPG_REMINDER_DEFAULT_LEAD_MINUTES)

    fun saveLeadMinutes(minutes: Int) {
        runCatching { prefs.edit().putInt(KEY_LEAD_MINUTES, minutes).apply() }
    }

    private companion object {
        const val PREF_NAME = "tvbox.epg.reminders"
        const val KEY_REMINDERS = "reminders"
        const val KEY_LEAD_MINUTES = "lead_minutes"
    }
}
