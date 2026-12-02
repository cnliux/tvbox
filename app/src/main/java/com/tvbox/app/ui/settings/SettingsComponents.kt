package com.tvbox.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.QuantitySetting
import com.tvbox.app.ui.theme.TvColors

/**
 * 扫码/远程配置三态徽标（B3）：设置页所有"是否已配置"类状态共用。
 * - NotConfigured：未配置（也没有内置兜底）
 * - BuiltIn：未由用户覆盖，当前生效的是 APK 内置配置
 * - UserOverridden：用户已扫码/填写，当前生效用户值
 */
enum class ScanConfigState(val label: String, val color: Color, val hint: String) {
    NotConfigured("未配置", Color(0xFF8A8A8A), "尚未配置"),
    BuiltIn("内置", Color(0xFF4DA3FF), "未填写时使用 APK 内置配置"),
    UserOverridden("用户配置", Color(0xFF37D67A), "已由用户配置，优先于内置值"),
    ;

    companion object {
        /** 依据"是否已填写用户值"映射三态；isBuiltInAvailable=false 的配置项没有内置兜底。 */
        fun of(userConfigured: Boolean, isBuiltInAvailable: Boolean = true): ScanConfigState = when {
            userConfigured -> UserOverridden
            isBuiltInAvailable -> BuiltIn
            else -> NotConfigured
        }
    }
}

/** 配置状态徽标：圆角小标签，用于"视频接口 / 直播源 / AI Key / 设备模式"等状态展示。 */
@Composable
fun ScanConfigBadge(
    scanState: ScanConfigState,
    modifier: Modifier = Modifier,
) {
    Text(
        text = scanState.label,
        modifier = modifier
            .background(scanState.color.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = scanState.color,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

/** 设备模式摘要：偏好值 + Auto 时的识别结果，例如"自动 · 识别为电视"。 */
fun DeviceMode.summaryLabel(detected: DeviceMode?): String = when (this) {
    DeviceMode.Auto -> "自动 · 识别为${detected?.displayName ?: "…"}"
    else -> displayName
}

/** 数量类设置项的可读摘要，例如“当前 6 条，默认 6 条”。 */
fun quantitySummary(value: Int, setting: QuantitySetting, unit: String = ""): String {
    val suffix = if (unit.isEmpty()) "" else unit
    return if (value == setting.default) {
        "当前默认（${setting.default}$suffix）"
    } else {
        "当前 $value$suffix，默认 ${setting.default}$suffix"
    }
}

/** S1-06：历史记录策略的可读摘要。 */
fun historyPolicySummary(policy: com.tvbox.app.domain.HistoryPolicy): String = when (policy) {
    com.tvbox.app.domain.HistoryPolicy.FULL -> "完整：保留线路、URL 与秒级进度（默认）"
    com.tvbox.app.domain.HistoryPolicy.TITLE_ONLY -> "仅片名：只留片名/海报，剥离线路与进度"
    com.tvbox.app.domain.HistoryPolicy.OFF -> "关闭：不再记录新的观看历史"
}

/** S1-06：搜索历史保留天数的可读摘要（0=永不清理）。 */
fun searchHistoryTtlSummary(days: Int): String = when (days) {
    0 -> "永不清理"
    1 -> "保留 1 天"
    7 -> "保留 7 天"
    30 -> "保留 30 天（默认）"
    90 -> "保留 90 天"
    365 -> "保留 365 天"
    else -> "保留 $days 天"
}

/**
 * 设置「当前配置」卡片里 EPG 节目单的存在性摘要：
 * 节目单数据已加载 → 「有（已加载）」；只配了地址还没拉到数据 → 「有（已配地址）」；否则「无（未设置）」。
 */
fun epgPresenceText(state: com.tvbox.app.ui.TvBoxUiState): String =
    if (state.live.epgByChannel.isNotEmpty()) {
        "有（已加载）"
    } else if (state.appSettings.epgUrl.isNotBlank()) {
        "有（已配地址）"
    } else {
        "无（未设置）"
    }
