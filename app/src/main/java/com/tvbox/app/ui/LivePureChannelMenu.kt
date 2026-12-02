package com.tvbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.data.isLiveFavorite as containsLiveFavorite

/**
 * 纯净模式的频道菜单：完整复刻 my-tv 的 Leanback 卡片式节目菜单观感。
 *
 * 与经典两级列表的区别：
 * 1. 卡片网格（台标 + 频道名 + 当前节目名）取代纵向文字列表，一屏可见更多频道；
 * 2. 分组横排胶囊，左右键直接切组（my-tv 的 ListRow 心智模型）；
 * 3. 当前节目在菜单呈现时一次性批量预计算并缓存（分钟级），卡片组合阶段 O(1) 取值，
 *    不再每个频道行反复调用 EPG 查找；网格只组合可见卡片，无 DIYP 时间轴大量 Box/Spacer，
 *    这是老菜单「按一下卡半秒」的主要来源。
 */
@Composable
internal fun LivePureChannelMenu(
    channels: List<LiveChannel>,
    nowMs: Long,
    currentChannelIndex: Int,
    favoriteKeys: Set<String>,
    stale: Boolean,
    nowTitles: Map<Int, String>,
    onPicked: (Int) -> Unit,
    onInteraction: () -> Unit,
    onPreview: (LiveChannel?) -> Unit,
) {
    val groups = remember(channels) { channels.map { it.groupName }.distinct() }
    var selectedGroup by remember(channels) { mutableIntStateOf(0) }
    var focusedIndex by remember { mutableIntStateOf(0) }
    val gridFocus = remember { FocusRequester() }

    val visibleChannels = remember(channels, groups, selectedGroup) {
        if (selectedGroup == 0) {
            channels.withIndex().toList()
        } else {
            val name = groups.getOrNull(selectedGroup - 1)
            channels.withIndex().filter { it.value.groupName == name }.toList()
        }
    }

    fun switchGroup(delta: Int) {
        val next = (selectedGroup + delta).coerceIn(0, groups.lastIndex + 1)
        if (next == selectedGroup) return
        selectedGroup = next
        focusedIndex = 0
        onInteraction()
        onPreview(null)
    }

    // 进入菜单 / 切换分组后把焦点落到第一张卡片，避免焦点掉回播放器导致遥控失灵。
    LaunchedEffect(selectedGroup) {
        withFrameNanos { }
        repeat(3) {
            if (runCatching { gridFocus.requestFocus() }.getOrDefault(false)) return@repeat
            withFrameNanos { }
        }
        if (visibleChannels.isEmpty()) onPreview(null) else onPreview(visibleChannels.first().value)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LiveTvPanelBg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 28.dp, vertical = 18.dp)
            .onPreviewKeyEvent { event ->
                val keyCode = event.nativeKeyEvent.keyCode
                if (
                    event.type == KeyEventType.KeyUp &&
                    (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT ||
                        keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
                ) {
                    switchGroup(if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                    true
                } else {
                    false
                }
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "频道",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = if (selectedGroup == 0) "全部" else groups.getOrNull(selectedGroup - 1).orEmpty(),
                    color = Color.White.copy(alpha = 0.62f),
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${visibleChannels.size} 个频道",
                    color = Color.White.copy(alpha = 0.42f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Spacer(Modifier.height(10.dp))
            // 分组胶囊横排：my-tv 的分组行心智模型，左右键在根节点切换分组。
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                itemsIndexed(listOf("全部") + groups) { index, group ->
                    val selected = index == selectedGroup
                    Text(
                        text = group.ifBlank { "未分组" },
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.55f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) LiveTvAccent else Color.White.copy(alpha = 0.08f))
                            .clickable {
                                selectedGroup = index
                                focusedIndex = 0
                                onInteraction()
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (visibleChannels.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("该分组暂无频道", color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 232.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(visibleChannels, key = { _, entry -> entry.value.number }) { index, entry ->
                            val channel = entry.value
                            val focused = index == focusedIndex
                            val playing = entry.index == currentChannelIndex
                            val favorite = containsLiveFavorite(favoriteKeys, channel.groupName, channel.name)
                            LivePureChannelCard(
                                channel = channel,
                                focused = focused,
                                playing = playing,
                                favorite = favorite,
                                nowTitle = nowTitles[channel.number].orEmpty().let {
                                    if (stale && it.isNotBlank()) "$it~" else it
                                },
                                nowMs = nowMs,
                                focusRequester = if (index == 0) gridFocus else null,
                                onClick = { onPicked(entry.index) },
                                onFocused = {
                                    if (focusedIndex != index) {
                                        focusedIndex = index
                                        onInteraction()
                                        onPreview(channel)
                                    }
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "▲▼◀▶ 选择频道    OK 播放    返回 关闭",
                color = Color.White.copy(alpha = 0.42f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

/** my-tv 风格频道卡片：台标 + 频道名 + 当前节目名；焦点态用强调色描边。 */
@Composable
private fun LivePureChannelCard(
    channel: LiveChannel,
    focused: Boolean,
    playing: Boolean,
    favorite: Boolean,
    nowTitle: String,
    nowMs: Long,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    onFocused: () -> Unit,
) {
    val nowText = remember(nowTitle, nowMs / 60_000L) {
        if (nowTitle.isBlank()) "" else "${formatClock(nowMs)}  $nowTitle"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) LiveTvFocusBg else Color.White.copy(alpha = 0.05f))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) LiveTvAccent else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(10.dp),
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusable()
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveChannelLogo(
                logo = channel.logo,
                name = channel.name,
                width = 62.dp,
                height = 40.dp,
                initialFontSize = 15.sp,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${channel.number}. ${channel.name}",
                    color = if (focused) Color.White else Color.White.copy(alpha = 0.88f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        playing -> "正在播放 · ${if (favorite) "已收藏" else channel.groupName}"
                        favorite -> "已收藏 · ${channel.groupName}"
                        else -> channel.groupName
                    },
                    color = if (playing) LiveTvAccent else Color.White.copy(alpha = 0.45f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = nowText.ifBlank { "暂无节目信息" },
            color = Color.White.copy(alpha = if (nowTitle.isBlank()) 0.35f else 0.66f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
