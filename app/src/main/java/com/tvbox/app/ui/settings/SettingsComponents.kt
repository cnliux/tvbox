package com.tvbox.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tvbox.app.BuildConfig
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.QuantitySetting
import com.tvbox.app.ui.TvBoxUiState
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.components.HeroStat
import com.tvbox.app.ui.components.tvFocusScale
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
 * 只依赖 [state]；TV 概览页可传 [onManageSubscription] 显示「管理订阅」入口。
 */
@Composable
fun SettingsHeroCard(
    state: com.tvbox.app.ui.TvBoxUiState,
    onManageSubscription: (() -> Unit)? = null,
) {
    val s = state.appSettings
    val detectedMode = DeviceMode.detectFromSystem(LocalContext.current)
    val subs = s.subscriptionSources
    val activeSub = subs.firstOrNull { it.id == s.activeSubscriptionId } ?: subs.firstOrNull()
    val biliLoggedIn = com.tvbox.app.domain.BilibiliAuth.isLoggedIn()
    val netdiskCount = s.netdiskAccounts.values.count { it.isNotBlank() }
    val liveCount = s.liveSourceUrls.count { it.isNotBlank() }
    val accountText = buildString {
        append(if (biliLoggedIn) "B站已登录" else "B站未登录")
        if (netdiskCount > 0) append(" · 网盘 $netdiskCount")
    }
    val subscriptionText = when {
        activeSub == null -> "未登记"
        else -> buildString {
            append(activeSub.name.ifBlank { "未命名订阅" })
            append(" · ")
            append(subscriptionHealthLabel(activeSub.healthState))
            if (s.mergeMultiSourceEnabled) append(" · 合并")
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        TvColors.Accent.copy(alpha = 0.26f),
                        TvColors.AccentStrong.copy(alpha = 0.10f),
                        TvColors.Surface,
                    )
                )
            )
            .border(1.dp, TvColors.Accent.copy(alpha = 0.22f), RoundedCornerShape(22.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(TvColors.Accent))
                Spacer(Modifier.width(8.dp))
                Text(
                    "运行概览",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (state.selectedApiLine != null) "就绪" else "待配置",
                    color = if (state.selectedApiLine != null) TvColors.Accent else TvColors.TextTertiary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroTile("当前视频源", state.selectedApiLine?.name ?: "未配置", Modifier.weight(1f))
                HeroTile("视频 / 直播源", "${state.apiLines.size} 个 · $liveCount 条", Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroTile("订阅", subscriptionText, Modifier.weight(1f))
                HeroTile("账号", accountText, Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroTile("设备", s.deviceMode.summaryLabel(detectedMode), Modifier.weight(1f))
                HeroTile("EPG 节目单", epgPresenceText(state), Modifier.weight(1f))
            }
            if (onManageSubscription != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(TvColors.Accent.copy(alpha = 0.16f))
                            .tvFocusScale(shape = shape)
                            .clickable(role = Role.Button, onClick = onManageSubscription)
                            .focusable()
                            .semantics { contentDescription = "管理订阅" }
                            .heightIn(min = 44.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "管理订阅",
                            color = TvColors.Accent,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

/** 概览卡内的单个状态格：半透明圆角底 + 标签 + 单行值。 */
@Composable
private fun HeroTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.SurfaceRaised.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(
            text = label,
            color = TvColors.TextTertiary,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            color = TvColors.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            // 窄屏/大字号下「100 个 · 2 条」「B站未登录 · 网盘 2」会被压成「100 个 · …」，
            // 允许折两行，宁可格子变高也不要丢信息。
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

/** 分类图标块：分类渐变小圆角方块 + 白色图标（手机列表/详情与电视导航/概览共用）。 */
@Composable
internal fun SettingsCategoryIcon(
    category: SettingsCategory,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconSize: Dp = 24.dp,
    corner: Dp = 14.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    colors = listOf(category.gradientStart, category.gradientEnd),
                    start = androidx.compose.ui.geometry.Offset.Zero,
                    end = androidx.compose.ui.geometry.Offset.Infinite,
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(
            imageVector = category.icon,
            contentDescription = null,
            // 分类渐变起点多为浅色，白图标对比度不足；统一用深色图标保证可读性。
            tint = Color(0xFF101418),
            modifier = Modifier.size(iconSize),
        )
    }
}

/** 分区详情顶部渐变横幅：分类图标 + 标题/副标题 + 自定义项胶囊（手机详情与电视详情共用）。 */
@Composable
internal fun SettingsCategoryBanner(
    category: SettingsCategory,
    deviation: Int,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(if (compact) 18.dp else 22.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        category.gradientStart.copy(alpha = 0.30f),
                        category.gradientEnd.copy(alpha = 0.55f),
                        TvColors.Surface,
                    )
                )
            )
            .border(1.dp, category.gradientStart.copy(alpha = 0.26f), shape)
            .padding(
                horizontal = if (compact) 14.dp else 18.dp,
                vertical = if (compact) 12.dp else 16.dp,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 14.dp),
        ) {
            SettingsCategoryIcon(
                category = category,
                size = if (compact) 42.dp else 48.dp,
                iconSize = if (compact) 22.dp else 26.dp,
                corner = if (compact) 13.dp else 15.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.title,
                    color = TvColors.TextPrimary,
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    text = category.subtitle,
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
            }
            if (deviation > 0) {
                Text(
                    text = "$deviation 项自定义",
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(category.gradientStart.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    color = category.gradientStart,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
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

// ─────────────────────── 方案 A：设置页双端共享原语 ───────────────────────

/** 方案 A 规则①：小节标题（灰字粗体小标题），每个分类拆 2-4 个小节，标题置于该组上方。危险小节用红色强调。 */
@Composable
fun SettingsSectionHeader(
    text: String,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = if (danger) TvColors.Danger else TvColors.TextTertiary,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        modifier = modifier,
    )
}

/** 方案 A：关于页版本卡——版本号居中大字做视觉锚点。手机/TV 两端复用，版本取自 BuildConfig 随构建自动同步。 */
@Composable
fun SettingsVersionCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(TvColors.Surface)
            .padding(vertical = 24.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "聚合视频",
            color = TvColors.TextPrimary,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "v${BuildConfig.VERSION_NAME}",
            color = TvColors.TextPrimary,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Build ${BuildConfig.VERSION_CODE} · GPLv3 · 仅供技术研究使用",
            color = TvColors.TextTertiary,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** 方案 A：虚线边框（源快管 IPTV 未配置强调）。只画 1dp 虚线圆角描边，不影响内容布局。 */
fun Modifier.sourceDashedBorder(color: Color, widthDp: Dp = 1.dp, radiusDp: Dp = 12.dp): Modifier =
    drawBehind {
        drawRoundRect(
            color = color,
            style = Stroke(
                width = widthDp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f),
            ),
            cornerRadius = CornerRadius(radiusDp.toPx(), radiusDp.toPx()),
        )
    }

/** 源快管行数据（手机/TV 两端共用）；key 仅用于按钮动作路由。 */
data class SourceQuickRow(
    val key: String,
    val title: String,
    val subtitle: String,
    val barColor: Color,
    val unconfigured: Boolean,
    val syncId: String = "",
    val buttons: List<SourceQuickButton>,
)

data class SourceQuickButton(val actionId: String, val label: String, val primary: Boolean = false)

/** 依据当前配置生成三行源快管数据：视频（青）/ 订阅（绿）/ IPTV 直播（橙）。 */
fun sourceQuickRows(state: TvBoxUiState): List<SourceQuickRow> {
    val s = state.appSettings
    val subs = s.subscriptionSources
    val activeName = subs.firstOrNull { it.id == s.activeSubscriptionId }?.name
        ?: subs.firstOrNull()?.name
    val iptvConfigured = s.liveSourceUrls.any { it.isNotBlank() }
    return listOf(
        SourceQuickRow(
            key = "video",
            title = "视频源",
            subtitle = state.selectedApiLine?.name ?: "未配置",
            barColor = Color(0xFF3CC9E0),
            unconfigured = state.selectedApiLine == null,
            buttons = listOf(SourceQuickButton("manage", "管理")),
        ),
        SourceQuickRow(
            key = "subscription",
            title = "订阅源",
            subtitle = if (subs.isEmpty()) {
                "未登记，同步可拉取线路"
            } else {
                "已登记 ${subs.size} 个" + if (activeName != null) " · $activeName" else ""
            },
            barColor = Color(0xFF34C98A),
            unconfigured = false,
            syncId = s.activeSubscriptionId.ifBlank { subs.firstOrNull()?.id ?: "" },
            buttons = if (subs.isEmpty()) {
                listOf(SourceQuickButton("manage", "导入", primary = true))
            } else {
                listOf(SourceQuickButton("sync", "同步", primary = true), SourceQuickButton("manage", "导入"))
            },
        ),
        SourceQuickRow(
            key = "iptv",
            title = "IPTV 直播源",
            subtitle = if (iptvConfigured) "已配置直播源" else "未配置，可直接导入 M3U / JSON",
            barColor = Color(0xFFFF9A3C),
            unconfigured = !iptvConfigured,
            buttons = if (iptvConfigured) {
                listOf(SourceQuickButton("manage", "管理"))
            } else {
                listOf(SourceQuickButton("manage", "导入", primary = true))
            },
        ),
    )
}

/** 源快管按钮动作：管理/导入路由到对应源管理界面，同步则同步指定订阅源。 */
fun handleSourceQuickAction(actions: TvBoxViewModel, row: SourceQuickRow, button: SourceQuickButton) {
    when (button.actionId) {
        "sync" -> actions.syncSubscriptionSource(row.syncId)
        "manage" -> when (row.key) {
            "iptv" -> actions.openLiveSourceManager()
            else -> actions.openVideoSourceManager()
        }
        else -> Unit
    }
}

/** 源快管行卡片（两端共用）：3dp 色条 + 标题/摘要 + 右侧按钮组；未配置时虚线强调。 */
@Composable
private fun SourceQuickCardRow(
    row: SourceQuickRow,
    button: @Composable (SourceQuickButton) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.SurfaceRaised.copy(alpha = 0.5f))
            .then(if (row.unconfigured) Modifier.sourceDashedBorder(row.barColor) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(row.barColor),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = row.subtitle,
                color = TvColors.TextTertiary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.buttons.forEach { b ->
                button(b)
            }
        }
    }
}

/** 源快管按钮：tv=true 时带 tvFocusScale 焦点反馈（遥控），false 为纯触摸。 */
@Composable
fun SourceQuickActionButton(
    button: SourceQuickButton,
    onClick: (SourceQuickButton) -> Unit,
    tv: Boolean = false,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = (if (tv) Modifier.tvFocusScale(shape = shape) else Modifier)
            .clip(shape)
            .background(if (button.primary) TvColors.Accent.copy(alpha = 0.9f) else TvColors.SurfaceRaised)
            .clickable(role = Role.Button, onClick = { onClick(button) })
            .semantics { contentDescription = button.label }
            .then(if (tv) Modifier.focusable() else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = button.label,
            color = if (button.primary) Color.White else TvColors.TextPrimary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (button.primary) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/** 手机端「源快管」：一张卡内 3 行竖排（视频/订阅/IPTV），置于落地页 Hero 卡与分类卡之间。 */
@Composable
fun SourceQuickManageCard(state: TvBoxUiState, actions: TvBoxViewModel, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(TvColors.Surface)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        sourceQuickRows(state).forEach { row ->
            SourceQuickCardRow(row = row) { btn ->
                SourceQuickActionButton(
                    button = btn,
                    tv = false,
                    onClick = { handleSourceQuickAction(actions, row, it) },
                )
            }
        }
    }
}

/** TV 端「源快管」：三张卡横排，按钮走遥控焦点。 */
@Composable
fun TvSourceQuickManageRow(state: TvBoxUiState, actions: TvBoxViewModel, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        sourceQuickRows(state).forEach { row ->
            Box(Modifier.weight(1f)) {
                SourceQuickCardRow(row = row) { btn ->
                    SourceQuickActionButton(
                        button = btn,
                        tv = true,
                        onClick = { handleSourceQuickAction(actions, row, it) },
                    )
                }
            }
        }
    }
}
