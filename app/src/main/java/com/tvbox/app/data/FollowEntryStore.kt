package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.FollowEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 追更/收藏条目的本地持久化：SharedPreferences + JSON 数组，读写都不抛异常。 */
@Serializable
private data class FollowEntryList(val entries: List<FollowEntry> = emptyList())

class FollowEntryStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): List<FollowEntry> = runCatching {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        json.decodeFromString<FollowEntryList>(raw).entries
    }.getOrDefault(emptyList())

    fun save(entries: List<FollowEntry>) {
        runCatching {
            prefs.edit()
                .putString(KEY_ENTRIES, json.encodeToString(FollowEntryList(entries)))
                .apply()
        }
    }

    private companion object {
        const val PREF_NAME = "tvbox.follow.entries"
        const val KEY_ENTRIES = "entries"
    }
}
