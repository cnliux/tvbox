package com.tvbox.app.ui.settings

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.SubscriptionHealth
import com.tvbox.app.domain.SubscriptionSource
import com.tvbox.app.ui.TvBoxUiState
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.components.DangerConfirmDialog
import com.tvbox.app.ui.theme.TvColors

internal data class MobileSettingsGroup(
    val title: String,
    val categories: List<SettingsCategory>,
)

internal val mobileSettingsGroups: List<MobileSettingsGroup> = listOf(
    MobileSettingsGroup(
        title = "内容与源",
        categories = listOf(SettingsCategory.Sources, SettingsCategory.Live, SettingsCategory.Search),
    ),
    MobileSettingsGroup(
        title = "播放与体验",
        categories = listOf(SettingsCategory.Playback, SettingsCategory.Controls),
    ),
    MobileSettingsGroup(
        title = "系统与数据",
        categories = listOf(SettingsCategory.General, SettingsCategory.Data, SettingsCategory.About),
    ),
)

internal fun subscriptionHealthLabel(health: SubscriptionHealth): String = when (health) {
    SubscriptionHealth.Healthy -> "正常"
    SubscriptionHealth.Partial -> "部分异常"
    SubscriptionHealth.Down -> "异常"
    SubscriptionHealth.Unknown -> "未体检"
}

@Composable
internal fun subscriptionHealthColor(health: SubscriptionHealth): Color = when (health) {
    SubscriptionHealth.Healthy -> TvColors.Success
    SubscriptionHealth.Partial -> TvColors.Warning
    SubscriptionHealth.Down -> TvColors.Danger
    SubscriptionHealth.Unknown -> TvColors.TextTertiary
}

private fun subscriptionSyncLabel(ms: Long): String = if (ms <= 0L) {
    "未同步"
} else {
    DateUtils.getRelativeTimeSpanString(ms, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}

@Composable
internal fun MobileSettingsGroupLabel(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(TvColors.Accent),
        )
        Text(
            text = text,
            color = TvColors.TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun MobileSubscriptionHeroCard(
    state: TvBoxUiState,
    onSwitch: () -> Unit,
    onSync: () -> Unit,
    onAdd: () -> Unit,
) {
    val subs = state.appSettings.subscriptionSources
    val active = subs.firstOrNull { it.id == state.appSettings.activeSubscriptionId } ?: subs.firstOrNull()
    val health = active?.healthState ?: SubscriptionHealth.Unknown
    val healthColor = subscriptionHealthColor(health)
    val busy = state.source.importing
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        TvColors.Accent.copy(alpha = 0.24f),
                        TvColors.AccentStrong.copy(alpha = 0.10f),
                        TvColors.Surface,
                    ),
                ),
            )
            .border(1.dp, TvColors.Accent.copy(alpha = 0.24f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(TvColors.Accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    tint = TvColors.Accent,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "当前订阅",
                    color = TvColors.TextTertiary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    text = active?.name?.takeIf { it.isNotBlank() } ?: "未选择订阅",
                    color = TvColors.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (active != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(healthColor.copy(alpha = 0.14f))
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(healthColor),
                    )
                    Text(
                        text = subscriptionHealthLabel(health),
                        color = healthColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        if (active != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MobileHeroStat("视频源", "${active.videoCount}", Modifier.weight(1f))
                MobileHeroStat("直播源", "${active.liveCount}", Modifier.weight(1f))
                MobileHeroStat("上次同步", subscriptionSyncLabel(active.lastFetchedAtMs), Modifier.weight(1f))
            }
            if (state.appSettings.mergeMultiSourceEnabled) {
                Text(
                    text = "多订阅合并已开启：切换订阅会关闭合并并固定到所选订阅",
                    color = TvColors.Warning,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            Text(
                text = "粘贴订阅地址导入后自动设为当前订阅；支持 JSON / TVBox 与加密订阅",
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MobileHeroButton(
                text = if (active == null) "添加订阅" else "切换订阅",
                primary = true,
                onClick = if (active == null) onAdd else onSwitch,
                modifier = Modifier.weight(1f),
            )
            if (active != null) {
                MobileHeroButton(
                    text = if (busy) "同步中…" else "同步",
                    primary = false,
                    enabled = !busy,
                    onClick = onSync,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        state.source.managerMessage?.takeIf { it.isNotBlank() }?.let { message ->
            Text(
                text = message,
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MobileHeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.SurfaceRaised.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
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
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MobileHeroButton(
    text: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(
                when {
                    !enabled -> TvColors.SurfaceRaised.copy(alpha = 0.5f)
                    primary -> TvColors.Accent
                    else -> TvColors.SurfaceRaised
                }
            )
            .border(
                1.dp,
                when {
                    !enabled -> TvColors.Border.copy(alpha = 0.5f)
                    primary -> TvColors.Accent
                    else -> TvColors.Border
                },
                shape,
            )
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> TvColors.TextTertiary
                primary -> Color(0xFF101418)
                else -> TvColors.TextPrimary
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
internal fun MobileQuickActionGrid(
    biliLoggedIn: Boolean,
    updateChecking: Boolean,
    onOpenRemoteManage: () -> Unit,
    onOpenBilibiliLogin: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenStorageCleanup: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MobileQuickActionTile(
                icon = Icons.Default.Phone,
                label = "远程管理",
                tint = TvColors.Accent,
                onClick = onOpenRemoteManage,
                modifier = Modifier.weight(1f),
            )
            MobileQuickActionTile(
                icon = Icons.Default.PlayArrow,
                label = if (biliLoggedIn) "B站已登录" else "B站登录",
                tint = Color(0xFFFB7299),
                onClick = onOpenBilibiliLogin,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MobileQuickActionTile(
                icon = Icons.Default.Refresh,
                label = if (updateChecking) "检查中…" else "检查更新",
                tint = TvColors.Warning,
                onClick = onCheckUpdate,
                modifier = Modifier.weight(1f),
            )
            MobileQuickActionTile(
                icon = Icons.Default.Delete,
                label = "清理存储",
                tint = TvColors.Accent,
                onClick = onOpenStorageCleanup,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MobileQuickActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(shape)
            .background(TvColors.Surface)
            .border(1.dp, TvColors.Border.copy(alpha = 0.4f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = label,
            color = TvColors.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun MobileSearchHighlightBanner(
    title: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(TvColors.Accent.copy(alpha = 0.12f))
            .border(1.dp, TvColors.Accent.copy(alpha = 0.35f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = TvColors.Accent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = "已定位：$title",
            color = TvColors.TextPrimary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "关闭",
            color = TvColors.Accent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = onClear)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileSubscriptionSwitcherSheet(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var urlDraft by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<SubscriptionSource?>(null) }
    val subs = state.appSettings.subscriptionSources
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TvColors.Background,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "switcher-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "切换订阅",
                            color = TvColors.TextPrimary,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "选择当前使用的订阅；切换后会重新拉取并固定到该订阅",
                            color = TvColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = TvColors.TextSecondary,
                        )
                    }
                }
            }
            state.source.managerMessage?.takeIf { it.isNotBlank() }?.let { message ->
                item(key = "switcher-message") {
                    Text(
                        text = message,
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TvColors.Surface)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            item(key = "switcher-merge") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(TvColors.Surface)
                        .border(1.dp, TvColors.Border.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "多订阅合并",
                            color = TvColors.TextPrimary,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = if (state.appSettings.mergeMultiSourceEnabled) {
                                "已开启：首页/搜索聚合全部启用订阅的源"
                            } else {
                                "关闭：仅加载当前订阅的源"
                            },
                            color = TvColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(
                        checked = state.appSettings.mergeMultiSourceEnabled,
                        onCheckedChange = actions::toggleMergeMultiSource,
                    )
                }
            }
            if (subs.isEmpty()) {
                item(key = "switcher-empty") {
                    Text(
                        text = "还没有订阅。在下方粘贴订阅地址或配置内容即可导入并设为当前订阅。",
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(TvColors.Surface)
                            .padding(16.dp),
                    )
                }
            } else {
                items(items = subs, key = { it.id }) { sub ->
                    MobileSubscriptionOption(
                        sub = sub,
                        isActive = state.appSettings.activeSubscriptionId == sub.id,
                        busy = state.source.importing,
                        onSwitch = { actions.switchSubscriptionSource(sub.id) },
                        onSync = { actions.syncSubscriptionSource(sub.id) },
                        onRename = { renameTarget = sub },
                        onDelete = { actions.deleteSubscriptionSource(sub.id) },
                    )
                }
            }
            item(key = "switcher-add") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(TvColors.Surface)
                        .border(1.dp, TvColors.Border.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "添加 / 更换订阅地址",
                        color = TvColors.TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "支持 JSON / TVBox 格式与加密订阅；同一地址重复导入不会产生副本",
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("订阅地址或配置内容") },
                        placeholder = { Text("https://example.com/config.json") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                    )
                    Button(
                        onClick = {
                            val input = urlDraft.trim()
                            if (input.isNotEmpty()) {
                                actions.importSourceConfig(input)
                                urlDraft = ""
                            }
                        },
                        enabled = urlDraft.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("导入并设为当前订阅")
                    }
                }
            }
        }
    }
    renameTarget?.let { target ->
        SubscriptionRenameDialog(
            initialName = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = {
                renameTarget = null
                actions.renameSubscriptionSource(target.id, it)
            },
        )
    }
}

@Composable
private fun MobileSubscriptionOption(
    sub: SubscriptionSource,
    isActive: Boolean,
    busy: Boolean,
    onSwitch: () -> Unit,
    onSync: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val healthColor = subscriptionHealthColor(sub.healthState)
    var deleteConfirm by remember(sub.id) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isActive) TvColors.Accent.copy(alpha = 0.10f) else TvColors.Surface)
            .border(
                1.dp,
                if (isActive) TvColors.Accent.copy(alpha = 0.45f) else TvColors.Border.copy(alpha = 0.4f),
                shape,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(healthColor),
            )
            Text(
                text = sub.name,
                color = TvColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isActive) {
                Text(
                    text = "当前",
                    color = TvColors.Accent,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(TvColors.Accent.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Text(
            text = "视频 ${sub.videoCount} · 直播 ${sub.liveCount} · ${subscriptionHealthLabel(sub.healthState)} · ${subscriptionSyncLabel(sub.lastFetchedAtMs)}",
            color = TvColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub.url.isNotBlank()) {
            Text(
                text = sub.url,
                color = TvColors.TextTertiary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = onSwitch,
                enabled = !isActive && !busy,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (isActive) "当前订阅" else if (busy) "切换中…" else "切换到此订阅")
            }
            TextButton(
                onClick = onSync,
                enabled = sub.url.isNotBlank() && !busy,
            ) {
                Text(if (busy) "同步中…" else "同步")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onRename, enabled = !busy) {
                Text("改名")
            }
            TextButton(onClick = { deleteConfirm = true }, enabled = !busy) {
                Text("删除", color = TvColors.Danger)
            }
        }
    }
    if (deleteConfirm) {
        DangerConfirmDialog(
            title = "删除订阅",
            text = "删除订阅“${sub.name}”会同时撤下其关联的视频源，确认继续？",
            confirmLabel = "删除",
            onConfirm = {
                deleteConfirm = false
                onDelete()
            },
            onDismiss = { deleteConfirm = false },
        )
    }
}
