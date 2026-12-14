package com.tvbox.app.spider

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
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
        val config = WebTvConfig.parse(rawJson) ?: return false
        val editor = prefs.edit()
            .putString(KEY_RAW, rawJson)
            .putString(KEY_SPIDER, config.spider)
            .putString(KEY_DANMAKU, config.danmaku)
            .putString(KEY_WALLPAPER, config.wallpaper)
            .putString(KEY_LOGO, config.logo)
            .putString(KEY_PARSES, encodeObjects(config.parses))
            .putString(KEY_RULES, encodeObjects(config.rules))
            .putString(KEY_DOH, encodeObjects(config.doh))
            .putString(KEY_PROXY, encodeStrings(config.proxy))
            .putString(KEY_IJK, encodeObjects(config.ijk))
            .putString(KEY_ADS, encodeStrings(config.ads))
        return editor.commit()
    }

    fun raw(): String = prefs.getString(KEY_RAW, "").orEmpty()

    fun spiderUrl(): String = prefs.getString(KEY_SPIDER, "").orEmpty()

    fun danmakuTemplate(): String = prefs.getString(KEY_DANMAKU, "").orEmpty()

    fun wallpaperUrl(): String = prefs.getString(KEY_WALLPAPER, "").orEmpty()

    fun logoUrl(): String = prefs.getString(KEY_LOGO, "").orEmpty()

    fun hasConfig(): Boolean = raw().isNotBlank()

    /** 重新解析已保存的完整配置（辅助段消费方按需读取）。 */
    fun config(): WebTvConfig? = raw().takeIf { it.isNotBlank() }?.let(WebTvConfig::parse)

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun encodeObjects(items: List<JsonObject>): String =
        WebTvConfig.json.encodeToString(JsonArray(items))

    private fun encodeStrings(items: List<String>): String =
        WebTvConfig.json.encodeToString(JsonArray(items.map { JsonPrimitive(it) }))

    private companion object {
        const val KEY_RAW = "raw"
        const val KEY_SPIDER = "spider"
        const val KEY_DANMAKU = "danmaku"
        const val KEY_WALLPAPER = "wallpaper"
        const val KEY_LOGO = "logo"
        const val KEY_PARSES = "parses"
        const val KEY_RULES = "rules"
        const val KEY_DOH = "doh"
        const val KEY_PROXY = "proxy"
        const val KEY_IJK = "ijk"
        const val KEY_ADS = "ads"
    }
}
