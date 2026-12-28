package com.tvbox.app.domain

/**
 * 播放器底栏按「播放场景」分治（任务：三类播放器按钮重建）。
 *
 * 背景：此前 `playerHiddenControls` 是一份全局隐藏集合，用户为了在点播页少看一个按钮，
 * 会把电视直播/平台直播页的同名按钮一起隐藏；反过来直播页需要的按钮又没有独立开关。
 * 现在把按钮清单收口到本文件：**每种场景一张可配置清单 + 一份默认隐藏清单 + 一份场景独立的
 * 覆盖集合**，页面只声明「本页具备哪些能力」，共享层用本策略决定「实际渲染哪些按钮」。
 *
 * 核心控件（播放/暂停、上一集/下一台/下一个、返回）不在此列，任何场景都保留。
 */
enum class PlayerSurface(val storageKey: String, val label: String) {
    Vod("vod", "点播"),
    LiveTv("live_tv", "电视直播"),
    PlatformLive("platform_live", "平台直播"),
    ;

    companion object {
        fun fromStorageKey(value: String): PlayerSurface? =
            entries.firstOrNull { it.storageKey == value }
    }
}

object PlayerControlLayout {
    /**
     * 每种场景的可配置按钮（顺序即渲染顺序）。
     * 只列「锦上添花」的功能入口；核心控件由共享层固定渲染。
     */
    val defaults: Map<PlayerSurface, List<PlayerControlButton>> = mapOf(
        // 点播：集数/源/清晰度/倍速是主路径；投屏在手机端保留；音轨/字幕/画面/跳过/信息/地址默认隐藏。
        PlayerSurface.Vod to listOf(
            PlayerControlButton.Cast,
            PlayerControlButton.Episodes,
            PlayerControlButton.Sources,
            PlayerControlButton.Quality,
            PlayerControlButton.Speed,
            PlayerControlButton.AudioTracks,
            PlayerControlButton.SubtitleTracks,
            PlayerControlButton.Resize,
            PlayerControlButton.Skip,
            PlayerControlButton.Info,
            PlayerControlButton.Url,
            PlayerControlButton.Settings,
        ),
        // 电视直播：直播不可 seek / 无倍速，重点是换台、换线、收藏、投屏；画面/信息/地址默认隐藏。
        PlayerSurface.LiveTv to listOf(
            PlayerControlButton.Cast,
            PlayerControlButton.Favorite,
            PlayerControlButton.Lines,
            PlayerControlButton.Resize,
            PlayerControlButton.Info,
            PlayerControlButton.Url,
            PlayerControlButton.Settings,
        ),
        // 平台直播：房间切换由核心「上一个/下一个」承担，调试/重连档位由页面 actions 注入。
        PlayerSurface.PlatformLive to listOf(
            PlayerControlButton.Cast,
            PlayerControlButton.Favorite,
            PlayerControlButton.Lines,
            PlayerControlButton.Resize,
            PlayerControlButton.Info,
            PlayerControlButton.Url,
            PlayerControlButton.Settings,
        ),
    )

    /**
     * 默认隐藏的次要按钮：仍保留在 [defaults] 中供设置页开启，但未显式开启时不渲染。
     * 只隐藏低频/诊断类入口，主路径（选集、线路、清晰度、倍速、收藏、投屏）保持可见。
     */
    val defaultHidden: Map<PlayerSurface, Set<PlayerControlButton>> = mapOf(
        PlayerSurface.Vod to setOf(
            PlayerControlButton.AudioTracks,
            PlayerControlButton.SubtitleTracks,
            PlayerControlButton.Resize,
            PlayerControlButton.Skip,
            PlayerControlButton.Info,
            PlayerControlButton.Url,
            PlayerControlButton.Settings,
        ),
        PlayerSurface.LiveTv to setOf(
            PlayerControlButton.Resize,
            PlayerControlButton.Info,
            PlayerControlButton.Url,
            PlayerControlButton.Settings,
        ),
        PlayerSurface.PlatformLive to setOf(
            PlayerControlButton.Resize,
            PlayerControlButton.Info,
            PlayerControlButton.Url,
            PlayerControlButton.Settings,
        ),
    )

    /**
     * 场景覆盖集合里「显式开启默认隐藏按钮」的标记前缀。
     * 旧版本只存隐藏集合；用前缀表达「默认隐藏但用户主动打开」，无需迁移存储结构，
     * 旧版本读到未知 key 会忽略，不会把按钮误隐藏。
     */
    private const val SHOWN_PREFIX = "+"

    private fun shownKey(button: PlayerControlButton): String = SHOWN_PREFIX + button.storageKey

    /** 该场景可供用户增删的按钮（=默认清单，顺序一致）。 */
    fun configurableButtons(surface: PlayerSurface): List<PlayerControlButton> =
        defaults[surface].orEmpty()

    /**
     * 实际可见按钮：场景默认清单 − 默认隐藏 − 旧版全局隐藏 − 场景独立隐藏，
     * 再叠加场景覆盖集合里显式开启的默认隐藏按钮。
     * 全局集合仅用于兼容旧用户设置；新设置一律写入场景独立集合。
     */
    fun visibleButtons(
        surface: PlayerSurface,
        hiddenGlobal: Set<String> = emptySet(),
        hiddenForSurface: Set<String> = emptySet(),
    ): List<PlayerControlButton> {
        val hidden = hiddenGlobal + hiddenForSurface.filterNot { it.startsWith(SHOWN_PREFIX) }
        val shown = hiddenForSurface
            .filter { it.startsWith(SHOWN_PREFIX) }
            .mapTo(hashSetOf()) { it.removePrefix(SHOWN_PREFIX) }
        val defaultHiddenKeys = defaultHidden[surface].orEmpty().mapTo(hashSetOf()) { it.storageKey }
        return configurableButtons(surface).filter { button ->
            val key = button.storageKey
            when {
                key in shown -> true
                key in hidden -> false
                else -> key !in defaultHiddenKeys
            }
        }
    }

    fun visibleKeys(
        surface: PlayerSurface,
        hiddenGlobal: Set<String> = emptySet(),
        hiddenForSurface: Set<String> = emptySet(),
    ): Set<String> = visibleButtons(surface, hiddenGlobal, hiddenForSurface)
        .mapTo(linkedSetOf()) { it.storageKey }

    /** 把某个按钮在指定场景设为显示/隐藏，返回新的按场景覆盖表。 */
    fun setVisible(
        current: Map<String, Set<String>>,
        surface: PlayerSurface,
        button: PlayerControlButton,
        visible: Boolean,
    ): Map<String, Set<String>> {
        val key = surface.storageKey
        val overrides = current[key].orEmpty().toMutableSet()
        overrides.remove(button.storageKey)
        overrides.remove(shownKey(button))
        val defaultVisible = button !in defaultHidden[surface].orEmpty()
        if (visible != defaultVisible) {
            if (visible) overrides.add(shownKey(button)) else overrides.add(button.storageKey)
        }
        val next = current.toMutableMap()
        if (overrides.isEmpty()) next.remove(key) else next[key] = overrides
        return next
    }

    fun isVisible(
        current: Map<String, Set<String>>,
        surface: PlayerSurface,
        button: PlayerControlButton,
        hiddenGlobal: Set<String> = emptySet(),
    ): Boolean {
        val overrides = current[surface.storageKey].orEmpty()
        if (shownKey(button) in overrides) return true
        if (button.storageKey in overrides) return false
        if (button.storageKey in hiddenGlobal) return false
        return button !in defaultHidden[surface].orEmpty()
    }
}
