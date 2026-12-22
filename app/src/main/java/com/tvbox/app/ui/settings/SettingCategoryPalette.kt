package com.tvbox.app.ui.settings

import androidx.compose.ui.graphics.Color

/**
 * 设置中心分类卡调色板（9 组渐变）的**唯一真源**。
 *
 * 手机端与电视端共用同一份分类枚举（见 [SettingsCategory]）与同一套配色，
 * 下标与枚举声明顺序一一对应；新增分类只改这里与枚举两处。
 */
internal object SettingCategoryPalette {

    /** 分类卡渐变对：start 为高亮端、end 为暗端。 */
    val gradients: List<Pair<Color, Color>> = listOf(
        Color(0xFF5EC8FF) to Color(0xFF10374D), // 概览
        Color(0xFF5EB0FF) to Color(0xFF16324F), // 通用与外观
        Color(0xFF2EE6A6) to Color(0xFF0E4A33), // 播放与画面
        Color(0xFFB39BFF) to Color(0xFF2A2050), // 手势与控制
        Color(0xFFFF8FC0) to Color(0xFF4A1E38), // 搜索与 AI
        Color(0xFFFFB340) to Color(0xFF4A350F), // 数据源与网络
        Color(0xFFFF8A5C) to Color(0xFF4A2410), // 直播
        Color(0xFFFF8A8A) to Color(0xFF4A1A22), // 历史与数据
        Color(0xFF6FF0B0) to Color(0xFF11472A), // 关于
    )

    fun gradientStart(index: Int): Color = gradients[index % gradients.size].first

    fun gradientEnd(index: Int): Color = gradients[index % gradients.size].second
}
