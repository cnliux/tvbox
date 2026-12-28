package com.tvbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.EPG_REMINDER_LEAD_OPTIONS
import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.domain.EpgReminder
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.util.formatMonthDayClock

/** 节目单/提醒统一时间格式：`MM-dd HH:mm`，避免依赖 java.time（minSdk 24）。 */
private fun formatEpgReminderTime(epochMs: Long): String = formatMonthDayClock(epochMs)

/**
 * 顶层到点提醒弹窗：渲染在 TvBoxApp 根层，任何页面（含播放页）都能看到。
 * 「跳到该频道」直接切直播并定位频道；关闭只清除一次性信号，不改预约状态。
 */
@Composable
fun EpgReminderPromptDialog(reminder: EpgReminder?, actions: TvBoxViewModel) {
    if (reminder == null) return
    AlertDialog(
        onDismissRequest = actions::consumePendingEpgReminder,
        title = { Text("节目即将开始") },
        text = {
            Column {
                Text(
                    text = reminder.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = TvColors.TextPrimary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "开播 ${formatEpgReminderTime(reminder.startMs)} · 提前 ${reminder.leadMinutes} 分钟提醒",
                    style = MaterialTheme.typography.bodySmall,
                    color = TvColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "提醒在应用运行时生效；退出应用后不会后台唤醒。",
                    style = MaterialTheme.typography.labelSmall,
                    color = TvColors.TextSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { actions.openEpgReminderChannel(reminder) }) {
                Text("跳到该频道")
            }
        },
        dismissButton = {
            TextButton(onClick = actions::consumePendingEpgReminder) { Text("知道了") }
        },
    )
}

/**
 * 设置页「节目预约」卡片：手机/TV 两端共用，不依赖各自 private 的 SettingsRow。
 * 提供提前量档位、「预约当前频道下一档」快捷入口、已预约列表与清空。
 */
@Composable
fun EpgReminderSettingsSection(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    modifier: Modifier = Modifier,
) {
    var showClearConfirm by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "节目预约提醒",
            style = MaterialTheme.typography.titleMedium,
            color = TvColors.TextPrimary,
        )
        Text(
            text = "到点弹出提醒并可一键跳到该频道。应用需保持运行，退出后不后台唤醒。",
            style = MaterialTheme.typography.bodySmall,
            color = TvColors.TextSecondary,
        )

        Text(
            text = "提前提醒时间",
            style = MaterialTheme.typography.labelLarge,
            color = TvColors.TextPrimary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EPG_REMINDER_LEAD_OPTIONS.forEach { minutes ->
                val selected = state.epgReminderLeadMinutes == minutes
                val label = if (minutes == 0) "准点" else "$minutes 分"
                if (selected) {
                    Button(onClick = { actions.updateEpgReminderLeadMinutes(minutes) }) { Text(label) }
                } else {
                    TextButton(onClick = { actions.updateEpgReminderLeadMinutes(minutes) }) { Text(label) }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { actions.addNextEpgReminder() }) { Text("预约当前频道下一档") }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "共 ${state.epgReminders.size} 条预约",
                style = MaterialTheme.typography.labelSmall,
                color = TvColors.TextSecondary,
            )
        }

        if (state.epgReminders.isEmpty()) {
            Text(
                text = "暂无预约。手机端直播节目单里点「预约」可精确选择节目；电视端用上方快捷按钮预约下一档。",
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.TextSecondary,
            )
        } else {
            state.epgReminders.forEach { reminder ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = reminder.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TvColors.TextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = "${formatEpgReminderTime(reminder.startMs)} 开播 · 提前 ${reminder.leadMinutes} 分${if (reminder.fired) " · 已提醒" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TvColors.TextSecondary,
                        )
                    }
                    TextButton(onClick = { actions.removeEpgReminder(reminder.id) }) {
                        Text("取消")
                    }
                }
            }
            TextButton(onClick = { showClearConfirm = true }) { Text("清空全部预约") }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空全部预约") },
            text = { Text("将删除全部 ${state.epgReminders.size} 条节目预约，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    actions.clearEpgReminders()
                    showClearConfirm = false
                }) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            },
        )
    }
}

/**
 * 手机端节目单行的预约按钮：只在未开播节目上渲染，已预约显示「已预约」并可取消。
 * 电视直播浮层保持面板级单焦点模型，不使用此按钮（改走设置页快捷入口）。
 */
@Composable
fun EpgReminderRowAction(
    channel: LiveChannel,
    program: EpgProgram,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    nowMs: Long,
) {
    if (!program.isUpcoming(nowMs)) return
    val existing = remember(state.epgReminders, channel, program) {
        actions.epgReminderFor(channel, program)
    }
    // 轻量文本外观 + 48dp 透明热区：视觉仍紧凑，触摸/读屏都按按钮处理。
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                actions.toggleEpgReminder(channel, program)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (existing != null) "已预约" else "预约",
            style = MaterialTheme.typography.labelSmall,
            color = if (existing != null) TvColors.Accent else Color.White.copy(alpha = 0.75f),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
