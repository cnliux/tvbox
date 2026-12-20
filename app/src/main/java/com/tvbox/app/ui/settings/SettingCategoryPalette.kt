package com.tvbox.app.ui.settings

import androidx.compose.ui.graphics.Color

/**
 * F-07：设置页分类卡调色板（8 组渐变）的**唯一真源**。
 *
 * 背景：手机版 `SettingsMobileScreen` 与电视版 `SettingsTvSplitScreen` 各自
 * 抄了一份完全相同的 16 个硬编码色（8 个 gradientStart + 8 个 gradientEnd），
 * 改一处视觉就必须同步改两处，漏改即两端观感不一致。
 * 这里集中到一处，两端只按下标取色。
 *
 * 说明：分类卡的渐变是「内容分区识别」用的品牌色，不追求跟随 6 套主题变化，
 * 因此保留固定色值（与主题 accent 是两个维度）；但**必须只有一处定义**。
 */
internal object SettingCategoryPalette {

    /** 分类卡渐变对：start 为高亮端、end 为暗端。下标与分类枚举声明顺序一一对应。 */
    val gradients: List<Pair<Color, Color>> = listOf(
        Color(0xFF5EB0FF) to Color(0xFF16324F), // 通用与外观
        Color(0xFF2EE6A6) to Color(0xFF0E4A33), // 播放
        Color(0xFFB39BFF) to Color(0xFF2A2050), // 手势与控制
        Color(0xFFFF8FC0) to Color(0xFF4A1E38), // 找片与 AI
        Color(0xFFFFB340) to Color(0xFF4A350F), // 数据源与网络
        Color(0xFFFF8A5C) to Color(0xFF4A2410), // 直播
        Color(0xFFFF8A8A) to Color(0xFF4A1A22), // 历史与数据
        Color(0xFF6FF0B0) to Color(0xFF11472A), // 关于
    )

    fun gradientStart(index: Int): Color = gradients[index % gradients.size].first

    fun gradientEnd(index: Int): Color = gradients[index % gradients.size].second
}