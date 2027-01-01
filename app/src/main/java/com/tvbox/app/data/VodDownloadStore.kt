package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.VodDownloadTask
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class VodDownloadTaskList(val tasks: List<VodDownloadTask> = emptyList())

/** 点播离线缓存任务持久化：SharedPreferences + JSON，读写都不抛异常。 */
class VodDownloadStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): List<VodDownloadTask> = runCatching {
        val raw = prefs.getString(KEY_TASKS, null) ?: return emptyList()
        json.decodeFromString<VodDownloadTaskList>(raw).tasks
            .filter { TASK_ID_REGEX.matches(it.id) && it.rawUrl.isNotBlank() }
            .distinctBy { it.id }
    }.getOrDefault(emptyList())

    fun save(tasks: List<VodDownloadTask>) {
        runCatching {
            prefs.edit()
                .putString(KEY_TASKS, json.encodeToString(VodDownloadTaskList(tasks)))
                .apply()
        }
    }

    private companion object {
        const val PREF_NAME = "tvbox.vod.downloads"
        const val KEY_TASKS = "tasks"
        val TASK_ID_REGEX = Regex("[a-f0-9]{24}")
    }
}
