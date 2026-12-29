package com.tvbox.app.spider

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 保存最近一次导入的 webtv config.json 原文与各辅助段，避免污染 AppSettings 及其迁移。
 * 用 SharedPreferences 存原始 JSON：配置体量小（几十 KB），读取频次低（导入/设置页）。
 */
class WebTvConfigStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("tvbox_webtv_config", Context.MODE_PRIVATE)

    fun save(rawJson: String): Boolean {
        val config = WebTvConfig.parse(rawJson)
        val editor = prefs.edit().putString(KEY_RAW, rawJson)
        if (config != null) {
            editor
                .putString(KEY_SPIDER, config.spider)
                .putString(KEY_NOTICE, config.notice)
                .putString(KEY_DANMAKU, config.danmaku)
                .putString(KEY_WALLPAPER, config.wallpaper)
                .putString(KEY_LOGO, config.logo)
                .putString(KEY_PARSES, encodeObjects(config.parses))
                .putString(KEY_RULES, encodeObjects(config.rules))
                .putString(KEY_DOH, encodeObjects(config.doh))
                .putString(KEY_PROXY, encodeObjects(config.proxy))
                .putString(KEY_HEADERS, encodeObjects(config.headers))
                .putString(KEY_IJK, encodeObjects(config.ijk))
                .putString(KEY_ADS, encodeStrings(config.ads))
                .putString(KEY_HOSTS, encodeObjects(config.hosts))
                .putString(KEY_FLAGS, encodeStrings(config.flags))
                .putString(KEY_SERVICE, encodeObjects(listOfNotNull(config.service)))
        }
        return editor.commit()
    }

    fun raw(): String = prefs.getString(KEY_RAW, "").orEmpty()

    /**
     * 按订阅 id 保存该订阅自带的 webtv config 原文（多订阅/多仓时互不覆盖）。
     * 与 [save] 分离：save 负责当前生效的 raw 与辅助段快照，saveFor 只维护隔离备份。
     */
    fun saveFor(sourceId: String, rawJson: String): Boolean {
        if (sourceId.isBlank()) return save(rawJson)
        if (rawJson.isBlank()) return false
        return prefs.edit().putString(KEY_SOURCE_PREFIX + sourceId, rawJson).commit()
    }

    /** 取某条订阅保存的 webtv config 原文；没有则返回空串。 */
    fun rawFor(sourceId: String): String =
        if (sourceId.isBlank()) "" else prefs.getString(KEY_SOURCE_PREFIX + sourceId, "").orEmpty()

    /** 删除某条订阅的 webtv config 备份（删除订阅时调用）。 */
    fun removeFor(sourceId: String) {
        if (sourceId.isBlank()) return
        prefs.edit().remove(KEY_SOURCE_PREFIX + sourceId).apply()
    }

    /** 清空当前生效配置（保留各订阅的隔离备份），切到无 webtv 配置的订阅时调用。 */
    fun clearActive() {
        prefs.edit()
            .remove(KEY_RAW)
            .remove(KEY_SPIDER)
            .remove(KEY_NOTICE)
            .remove(KEY_DANMAKU)
            .remove(KEY_WALLPAPER)
            .remove(KEY_LOGO)
            .remove(KEY_PARSES)
            .remove(KEY_RULES)
            .remove(KEY_DOH)
            .remove(KEY_PROXY)
            .remove(KEY_HEADERS)
            .remove(KEY_IJK)
            .remove(KEY_ADS)
            .remove(KEY_HOSTS)
            .remove(KEY_FLAGS)
            .remove(KEY_SERVICE)
            .apply()
    }

    fun spiderUrl(): String = prefs.getString(KEY_SPIDER, "").orEmpty()

    fun notice(): String = prefs.getString(KEY_NOTICE, "").orEmpty()

    fun danmakuTemplate(): String = prefs.getString(KEY_DANMAKU, "").orEmpty()

    fun wallpaperUrl(): String = prefs.getString(KEY_WALLPAPER, "").orEmpty()

    fun logoUrl(): String = prefs.getString(KEY_LOGO, "").orEmpty()

    fun hasConfig(): Boolean = raw().isNotBlank()

    /** 重新解析已保存的完整配置（辅助段消费方按需读取）。 */
    fun config(): WebTvConfig? = raw().takeIf { it.isNotBlank() }?.let(WebTvConfig::parse)

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun encodeObjects(items: List<JsonElement>): String =
        WebTvConfig.json.encodeToString(JsonArray(items))

    private fun encodeStrings(items: List<String>): String =
        WebTvConfig.json.encodeToString(JsonArray(items.map { JsonPrimitive(it) }))

    private companion object {
        const val KEY_RAW = "raw"
        const val KEY_SPIDER = "spider"
        const val KEY_NOTICE = "notice"
        const val KEY_DANMAKU = "danmaku"
        const val KEY_WALLPAPER = "wallpaper"
        const val KEY_LOGO = "logo"
        const val KEY_PARSES = "parses"
        const val KEY_RULES = "rules"
        const val KEY_DOH = "doh"
        const val KEY_PROXY = "proxy"
        const val KEY_HEADERS = "headers"
        const val KEY_IJK = "ijk"
        const val KEY_ADS = "ads"
        const val KEY_HOSTS = "hosts"
        const val KEY_FLAGS = "flags"
        const val KEY_SERVICE = "service"
        const val KEY_SOURCE_PREFIX = "src:"
    }
}
