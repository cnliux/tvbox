package com.tvbox.app.ui.history.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.domain.displayEpisodeTitle
import com.tvbox.app.ui.history.HistoryTokens
import com.tvbox.app.ui.theme.LocalMobileTypography

/**
 * 状态行：显示"上次看到 第N集"。
 *
 * 更新/追平状态由海报底部 CoverTag 统一标识，本行只负责观看进度，避免与海报标签重复。
 * 单行显示，超长省略；占满文字列宽度（父级 HistoryCardRow 的 weight(1f) Column）。
 *
 * [favorited]：该影片同时被收藏/追更时，前缀金色 ★ 收藏标识——收藏合并进历史页后，
 * 用户能一眼区分「看过且收藏」与「只看过」的条目。
 */
@Composable
fun StatusRow(item: WatchHistoryItem, favorited: Boolean = false) {
    val epDisplay = remember(item.episodeTitle, item.episodeIndex) {
        val t = item.episodeTitle.takeIf { it.isNotBlank() }
            ?.let { displayEpisodeTitle(it, item.episodeIndex) }
            ?: "第${item.episodeIndex + 1}集"
        t
    }

    // 简化：海报底部 CoverTag 已负责"有更新/今日开播/已追平"状态标识，
    // 右侧只显示观看进度；有来源名/进度时补在末尾，超长省略。
    val base = if (favorited) "★收藏 · 上次看到 $epDisplay" else "上次看到 $epDisplay"
    val suffix = listOfNotNull(
        item.sourceName.takeIf { it.isNotBlank() },
        item.progressPercent.takeIf { it > 0 }?.let { "$it%" },
    ).joinToString(" · ")
    Text(
        text = if (suffix.isBlank()) base else "$base · $suffix",
        style = LocalMobileTypography.current.secondary,
        color = if (favorited) HistoryTokens.DirtyAmber else HistoryTokens.Meta,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}
