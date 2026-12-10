package com.tvbox.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.QuantitySetting
import com.tvbox.app.ui.components.HeroStat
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

/**
 * 设置页顶部「当前配置」卡：手机与 TV 两端共用，避免两份逐字重复的卡片布局各自漂移。
 * 只依赖 [state]，不含点击行为，两端调用方无需额外参数。
 */
@Composable
fun SettingsHeroCard(state: com.tvbox.app.ui.TvBoxUiState) {
    val detectedMode = DeviceMode.detectFromSystem(LocalContext.current)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        TvColors.Accent.copy(alpha = 0.28f),
                        TvColors.AccentStrong.copy(alpha = 0.12f),
                    )
                )
            )
            .border(1.dp, TvColors.Accent.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(TvColors.Accent))
                Spacer(Modifier.width(8.dp))
                Text(
                    "当前配置",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HeroStat("视频源", state.selectedApiLine?.name ?: "未配置", Modifier.weight(1f),
                    labelColor = TvColors.TextTertiary, labelStyle = MaterialTheme.typography.labelSmall, valueSingleLine = true)
                HeroStat("直播源", "${state.appSettings.liveSourceUrls.count { it.isNotEmpty() }} 条", Modifier.weight(1f),
                    labelColor = TvColors.TextTertiary, labelStyle = MaterialTheme.typography.labelSmall, valueSingleLine = true)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HeroStat("设备", state.appSettings.deviceMode.summaryLabel(detectedMode), Modifier.weight(1f),
                    labelColor = TvColors.TextTertiary, labelStyle = MaterialTheme.typography.labelSmall, valueSingleLine = true)
                HeroStat("EPG 节目单", epgPresenceText(state), Modifier.weight(1f),
                    labelColor = TvColors.TextTertiary, labelStyle = MaterialTheme.typography.labelSmall, valueSingleLine = true)
            }
        }
    }
}

/** 遥控器快捷键帮助文案（手机/TV 两设置页完全相同）。 */
val settingsShortcutHelpText: String = """
    方向键（上/下/左/右）：移动焦点、浏览列表；播放时左右=快进/快退，上下=换台/换线路。
    确认键（OK）：确认选择；电视直播/平台直播播放时打开频道（节目）列表。
    返回键：返回上一级 / 关闭当前浮层。
    菜单键：点播时切换倍速；电视直播时打开频道列表；平台直播时强制重连。
    数字键：首页 1=历史 2=搜索 4=电视 5=直播 6=设置 7=豆瓣热播 8=源管理 9=刷新 0=远程管理；电视直播中直接输入频道号选台。
    播放/暂停键：播放或暂停。
    上一集/下一集键（或数字 1/3）：点播时切换剧集。
    信息键（INFO）：查看线路信息 / 节目单。
""".trimIndent()
