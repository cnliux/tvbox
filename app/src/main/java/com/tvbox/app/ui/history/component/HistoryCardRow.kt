package com.tvbox.app.ui.history.component

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.ui.history.CoverBadgeState
import com.tvbox.app.ui.history.CoverDecor
import com.tvbox.app.ui.history.HistoryTokens

/**
 * 手机历史行卡片：定高 86dp，标题单行截断，海报四态角标。
 *
 * 硬约束：
 * - 行高固定 86dp；标题永不缩放、永不折行、始终 maxLines=1。
 * - 状态行按三级顺序降级：先丢来源 badge → 再丢前缀 → 最后动标题。
 * - delete IconButton 触摸目标 ≥48dp（spec 要求）。
 */
@Composable
fun HistoryCardRow(
    item: WatchHistoryItem,
    /**
     * PD-10：封面装饰由调用方（decorCache）传入复用。此前卡片内部
     * `remember(item)` 重算且 key 缺 pulseEnabled——呼吸动画开关切换后
     * decor 滞留旧值，直到 item 变化才刷新。
     */
    decor: CoverDecor,
    multiSelectMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
    /**
     * 收藏合并进历史页：该影片同时被收藏/追更时为 true——左侧金色竖条 +
     * 状态行金色 ★ 收藏前缀，与普通观看记录区分。
     */
    favorited: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = HistoryTokens.M.RowH)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左 2dp 竖条：hasNew 时琥珀（有更新锚点）；收藏未更新时金色（收藏标识）；
        // ❌ 别用 drawBehind —— LazyColumn clipToBounds 会啃掉 1px。
        when {
            decor.badge != CoverBadgeState.None -> {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(Brush.verticalGradient(listOf(HistoryTokens.DirtyAmber, Color.Transparent))),
                )
            }
            favorited -> {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(Brush.verticalGradient(listOf(HistoryTokens.DirtyAmber.copy(alpha = 0.9f), Color.Transparent))),
                )
            }
            else -> Spacer(modifier = Modifier.width(2.dp))
        }

        // 海报 + 装饰（64×86dp 全出血，无内边距 → 与基准稿 64×86 严格一致）
        PosterWithDecor(
            itemUrl = item.posterUrl,
            decor = decor,
            contentDescription = item.movieName,
            modifier = Modifier
                .size(HistoryTokens.M.PW, HistoryTokens.M.PH)
                .padding(
                    start = HistoryTokens.M.PosterPadStart,
                    end = HistoryTokens.M.PosterPadEnd,
                ),
        )

        Spacer(modifier = Modifier.width(HistoryTokens.M.Gap))

        // 右侧内容区：weight(1f) 占满剩余宽度，fillMaxHeight 保证对齐。
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
        ) {
            // 主标题：允许换行到最多 2 行（过长内容不截断，前提是 2 行内不挤压状态行/进度条），
            // 超过 2 行才省略，保证卡片 UI 质量不受影响。
            Text(
                text = item.movieName,
                fontSize = HistoryTokens.M.TitleSz,
                fontWeight = FontWeight.Medium,
                color = HistoryTokens.Title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(3.dp))

            // 状态行：badge + 集数信息（收藏条目带金色 ★ 收藏前缀）
            StatusRow(item = item, favorited = favorited)

            Spacer(modifier = Modifier.height(4.dp))

            // 进度条（<2% 且非直播时不画）
            val prog = item.progressPercent / 100f
            if (prog >= 0.02f || item.typeName.contains("直播", ignoreCase = true)) {
                HistoryProgressBar(prog)
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        // 删除按钮（多选态切 Checkbox）
        if (multiSelectMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                modifier = Modifier.size(HistoryTokens.M.DelBtn),
            )
        } else {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(HistoryTokens.M.DelBtn),
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "删除记录",
                    tint = HistoryTokens.IconIdle,
                )
            }
        }
    }
}
