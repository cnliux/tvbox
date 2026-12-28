package com.tvbox.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.FollowEntry
import com.tvbox.app.domain.FollowState
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.components.PosterImage
import com.tvbox.app.ui.components.PosterKind
import com.tvbox.app.ui.theme.TvColors

/** 影视收藏/追更列表：点击回到详情页重新取源播放，列表本身只用收藏时的快照展示。 */
@Composable
fun FavoriteScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    BackHandler { actions.goBack() }
    PageSurface { padding ->
        if (state.followEntries.isEmpty()) {
            EmptyState(
                title = "还没有收藏",
                subtitle = "在影片详情页点「收藏」或「追更」，片单会出现在这里",
                actionLabel = "返回首页",
                onAction = actions::goBack,
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        "我的收藏 · 共 ${state.followEntries.size} 部",
                        style = MaterialTheme.typography.titleLarge,
                        color = TvColors.TextPrimary,
                    )
                }
                items(state.followEntries, key = { it.mediaKey }) { entry ->
                    FavoriteEntryRow(
                        entry = entry,
                        onOpen = {
                            val id = entry.mediaKey.substringAfterLast(':').toIntOrNull()
                            if (id != null) {
                                actions.openDetail(id, entry.mediaKey.substringBeforeLast(':'))
                            }
                        },
                        onToggle = {
                            val next = if (entry.state == FollowState.Following) {
                                FollowState.Favorite
                            } else {
                                FollowState.Following
                            }
                            actions.setFollowState(entry.mediaKey, next)
                        },
                        onRemove = { actions.removeFollow(entry.mediaKey) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteEntryRow(
    entry: FollowEntry,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.Surface)
            .clickable { onOpen() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PosterImage(
            url = entry.posterUrl,
            kind = if (LocalTouchMode.current) PosterKind.CARD_SMALL else PosterKind.CARD,
            contentDescription = null,
            modifier = Modifier.width(80.dp).height(120.dp).clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                entry.title.ifBlank { "未命名影片" },
                style = MaterialTheme.typography.titleMedium,
                color = TvColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (entry.state == FollowState.Following) {
                    "追更中 · 已记录 ${entry.latestKnownEpisode} 集"
                } else {
                    "已收藏 · 已记录 ${entry.latestKnownEpisode} 集"
                },
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.TextSecondary,
            )
            Row {
                TextButton(onClick = onOpen) { Text("详情") }
                TextButton(onClick = onToggle) {
                    Text(if (entry.state == FollowState.Following) "改收藏" else "追更")
                }
                TextButton(onClick = onRemove) { Text("移除", color = TvColors.Danger) }
            }
        }
    }
}
