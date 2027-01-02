package com.tvbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.util.formatClock
import androidx.compose.ui.input.key.Key as ComposeKey

/**
 * 电视直播页浮层：DIYP 频道菜单（左：垂直分组列 + 频道列表；右：聚焦频道节目单）。
 *
 * 交互模型（v1.0.77 参考平台直播列表重做）：
 * - **单焦点节点按键路由**：整块面板只有一个可聚焦节点，方向键在 onPreviewKeyEvent
 *   里按索引移动高亮（与平台直播 PlatformLiveRoomListPanel 同一方式）。不再逐行
 *   focusable + 焦点遍历：低盒子遥控连按更快、高亮永不和实际焦点错位、焦点不逃逸。
 *   ◀▶ 在分组列/频道列间切换，▲▼ 在栏内移动，确认键选分组/播放频道。
 * - 频道行不显示 EPG 有无角标（该信息靠右栏节目单呈现）；行内「正在播」查询走
 *   预建索引（EpgLookupIndex）O(1) 命中，打开浮层不卡顿；stale 判定每帧只算一次。
 * - v1.0.79：移除 v1.0.76 之前遗留的 onPreview「预览频道」回写链路——右栏节目单
 *   直接读面板内 focusedChannelIndex，不再逐键把预览值写回页面级状态触发整屏重组。
 * - [stage]/[onStageChange] 保留以兼容页面级 BACK 分级裁决，但面板为单层，
 *   永远不进入 L2（stage 恒为 0），返回键直接关闭浮层。
 */

@Composable
internal fun LiveChannelOverlayPanel(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClose: () -> Unit,
    onChannelPicked: (Int) -> Unit,
    onInteraction: () -> Unit,
) {
    val channels = state.liveChannels
    val groups = remember(channels) { channels.map { it.groupName }.distinct() }

    // 分组列高亮：0="全部"，1..groups.size=各分组。
    var focusedGroupIndex by remember(channels) { mutableIntStateOf(0) }
    // 频道列高亮：在 groupChannels 内的下标。
    var focusedChannelIndex by remember { mutableIntStateOf(0) }
    // 焦点所在栏：0=分组列，1=频道列（打开时落在频道列，便于直接确认播放）。
    var focusColumn by remember { mutableIntStateOf(1) }

    // 当前分组下的频道（保留全局下标供回写）；"全部"时=全部频道。
    val groupChannels = remember(channels, focusedGroupIndex) {
        if (focusedGroupIndex == 0) {
            channels.withIndex().toList()
        } else {
            val g = groups.getOrNull(focusedGroupIndex - 1)
            channels.withIndex().filter { it.value.groupName == g }.toList()
        }
    }

    val channelListState = rememberLazyListState()
    val groupListState = rememberLazyListState()
    // 面板首焦锚点：打开浮层时焦点落在面板节点上（参考线路浮层的延迟重试）。
    val panelFocus = rememberTvFocusRequest(key = Unit, delayMs = 60L, retries = 2)

    // 切分组后把频道高亮复位到「当前播放的频道」（不在该分组则回列表顶部）。
    LaunchedEffect(focusedGroupIndex, channels) {
        val playing = channels.getOrNull(state.liveChannelIndex)
        val idx = groupChannels.indexOfFirst { it.value === playing }
        focusedChannelIndex = if (idx >= 0) idx else 0
    }
    // 高亮频道滚进可视区（只在滚出可视区时滚动，避免每次按键无条件 scrollToItem 掉帧）。
    // 右栏节目单直接读 focusedChannelIndex（见下方 epgChannel），无需再回写页面级预览状态。
    LaunchedEffect(focusedChannelIndex, groupChannels) {
        if (groupChannels.isNotEmpty()) {
            val target = focusedChannelIndex.coerceIn(0, groupChannels.lastIndex)
            if (channelListState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                channelListState.scrollToItem(target)
            }
        }
    }
    // 分组行数据："全部" + 各分组（带频道数）；记忆化避免每次重组重复统计。
    val tabs = remember(channels, groups) { groupTabs(channels, groups) }

    // 高亮分组行滚进可视区（分组很多时同样只按需滚动）。
    LaunchedEffect(focusedGroupIndex, tabs) {
        if (tabs.isNotEmpty() && focusColumn == 0) {
            val target = focusedGroupIndex.coerceIn(0, tabs.lastIndex)
            if (groupListState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                groupListState.scrollToItem(target)
            }
        }
    }

    // 30 秒节拍：推进节目单「正在播出」判定。
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    // stale 判定每帧只算一次（此前每个频道行各查一次，纯重复开销）。
    val epgStale = actions.liveEpgStale()

    Box(modifier = Modifier.fillMaxSize()) {
        // 遮罩 rgba(0,0,0,0.35)：画面轻微变暗但仍清晰，点击即关闭浮层。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(
                    indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                ) {
                    onInteraction()
                    onClose()
                },
        )
        // DIYP 双栏：左侧分组列 + 频道列表；右侧聚焦频道节目单。
        // 单焦点节点：方向/确认键在此统一裁决，不进入 Compose 焦点遍历。
        fun moveHighlight(delta: Int) {
            if (focusColumn == 0) {
                focusedGroupIndex = (focusedGroupIndex + delta).coerceIn(0, tabs.lastIndex.coerceAtLeast(0))
            } else {
                focusedChannelIndex = (focusedChannelIndex + delta)
                    .coerceIn(0, groupChannels.lastIndex.coerceAtLeast(0))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .background(LiveTvPanelBg)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(panelFocus.anchor)
                .onPreviewKeyEvent { event ->
                    val handledKey = event.key == ComposeKey.DirectionUp ||
                        event.key == ComposeKey.DirectionDown ||
                        event.key == ComposeKey.DirectionLeft ||
                        event.key == ComposeKey.DirectionRight ||
                        event.key == ComposeKey.DirectionCenter || event.key == ComposeKey.Enter
                    if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent handledKey
                    when (event.key) {
                        ComposeKey.DirectionUp -> {
                            moveHighlight(-1)
                            onInteraction()
                            true
                        }
                        ComposeKey.DirectionDown -> {
                            moveHighlight(1)
                            onInteraction()
                            true
                        }
                        ComposeKey.DirectionLeft -> {
                            if (focusColumn == 1) focusColumn = 0
                            onInteraction()
                            true
                        }
                        ComposeKey.DirectionRight -> {
                            if (focusColumn == 0) focusColumn = 1
                            onInteraction()
                            true
                        }
                        ComposeKey.DirectionCenter, ComposeKey.Enter -> {
                            if (focusColumn == 0) {
                                // 分组列确认：切到该分组并把操作焦点交给频道列。
                                focusColumn = 1
                            } else {
                                groupChannels.getOrNull(focusedChannelIndex)?.let { entry ->
                                    onChannelPicked(entry.index)
                                }
                            }
                            onInteraction()
                            true
                        }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            // ── 左区：垂直分组列 + 频道列表（DIYP 经典两栏）──────────────
            Column(
                modifier = Modifier
                    .width(508.dp)
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "频道列表",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "返回键收起",
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
                Spacer(Modifier.height(8.dp))

                Row(Modifier.weight(1f).fillMaxWidth()) {
                    // ── 分组列：垂直一列，索引高亮（无逐行焦点节点）──────────
                    Column(Modifier.width(132.dp).fillMaxHeight()) {
                        LazyColumn(
                            state = groupListState,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(vertical = 2.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(tabs) { indexInTabs, tab ->
                                LiveGroupTab(
                                    title = tab.first,
                                    count = tab.second,
                                    isFocused = focusColumn == 0 && focusedGroupIndex == indexInTabs,
                                    isActive = focusedGroupIndex == indexInTabs,
                                    onClick = {
                                        focusedGroupIndex = indexInTabs
                                        focusColumn = 0
                                        onInteraction()
                                    },
                                )
                            }
                        }
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.07f)))
                    Spacer(Modifier.width(8.dp))

                    // ── 频道列表：行高 44dp，LazyColumn 只组合可见行 ──────────
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        if (groupChannels.isEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text("📺", style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.25f))
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "该分组暂无频道",
                                    color = Color.White.copy(alpha = 0.6f),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = channelListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                // key 用频道号（频道稳定 id）：EPG 静默替换时列表不跳动。
                                itemsIndexed(groupChannels, key = { _, entry -> entry.value.number }) { _, entry ->
                                    val channel = entry.value
                                    LiveOverlayChannelRow(
                                        channel = channel,
                                        isFocused = focusColumn == 1 && groupChannels.getOrNull(focusedChannelIndex)?.index == entry.index,
                                        isPlaying = entry.index == state.liveChannelIndex,
                                        isFavorite = actions.isLiveFavorite(channel),
                                        // EPG 索引化后此查询为 O(1)：节目单过期时节目名带「~」角标。
                                        nowTitle = actions.liveEpgNow(channel)?.title?.let { title ->
                                            if (epgStale) "$title~" else title
                                        },
                                        onClick = { onChannelPicked(entry.index) },
                                    )
                                }
                            }
                        }
                    }
                }
                // ── 底部快捷键提示 ───────────────────────────────────────
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LiveKeyHint("◀▶", "切栏")
                    LiveKeyHint("▲▼", "选择")
                    LiveKeyHint("确认", "播放")
                    LiveKeyHint("返回", "关闭")
                }
            }
            // ── 右栏：聚焦频道节目单（标准 IPTV 文字列表，无时间轴、无卡片）──
            val focusedEntry = if (groupChannels.isNotEmpty()) {
                groupChannels.getOrNull(focusedChannelIndex.coerceIn(0, groupChannels.lastIndex))
            } else {
                null
            }
            val epgChannel = focusedEntry?.value ?: channels.getOrNull(state.liveChannelIndex)
            val minuteBucket = (nowMs / 60_000L).toInt()
            val epgPrograms = remember(epgChannel, state.liveEpgByChannel, minuteBucket) {
                if (epgChannel == null) emptyList() else actions.liveEpgPrograms(epgChannel)
            }
            LiveEpgSidePanel(
                channel = epgChannel,
                programs = epgPrograms,
                nowMs = nowMs,
                maxRows = state.appSettings.epgCardRows,
                stale = epgStale,
                epgLoaded = state.liveEpgLoaded,
                // 仅当整份节目单为空时才把失败原因带到右栏：节目单成功但该频道没命中仍显示「暂无节目单」。
                epgError = state.liveEpgLastError.takeIf { state.liveEpgByChannel.isEmpty() },
            )
        }
    }
}

/** 分组条数据："全部" + 各分组（带频道数）。 */
private fun groupTabs(
    channels: List<LiveChannel>,
    groups: List<String>,
): List<Pair<String, Int>> = listOf("全部" to channels.size) +
    groups.map { g -> g.ifBlank { "未分组" } to channels.count { it.groupName == g } }

/** 分组列中的一个分组行：操作焦点红底，当前生效分组淡红底；整行可点（索引路由，无焦点节点）。 */
@Composable
private fun LiveGroupTab(
    title: String,
    count: Int,
    isFocused: Boolean,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    isFocused -> LiveTvFocusBg
                    isActive -> LiveTvPlayingBg
                    else -> Color.White.copy(alpha = 0.05f)
                },
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) LiveTvAccent else Color.White.copy(alpha = 0.18f),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Text(
            text = title,
            color = Color.White.copy(alpha = if (isFocused || isActive) 1f else 0.72f),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isFocused || isActive) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            color = Color.White.copy(alpha = 0.45f),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

/**
 * 右栏节目单（标准 IPTV）：频道名标题 +「正在播出」+ 后续节目文字列表。
 * 无时间轴、无卡片；节目条超过 8 条只显示接下来的 8 条，避免长 EPG 一次铺满。
 */
@Composable
private fun LiveEpgSidePanel(
    channel: LiveChannel?,
    programs: List<EpgProgram>,
    nowMs: Long,
    stale: Boolean,
    maxRows: Int = QuantitySettings.EpgCardRows.default,
    /** 节目单是否已完成一次拉取；配合 [epgError] 区分「无节目单」与「加载失败」。 */
    epgLoaded: Boolean = false,
    /** 最近一次拉取失败的原因摘要；非空且无数据时替代「暂无节目单」展示失败原因。 */
    epgError: String? = null,
) {
    Column(
        modifier = Modifier
            .width(320.dp)
            .fillMaxHeight()
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = channel?.name ?: "节目单",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "节目单${if (stale) "（~ 过期）" else ""}",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
        Spacer(Modifier.height(8.dp))

        val current = programs.firstOrNull { nowMs >= it.startMs && nowMs < it.stopMs }
        val upcoming = programs.filter { it.startMs > nowMs }.take(maxRows.coerceAtLeast(1))
        if (channel == null || programs.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("🕒", style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.25f))
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        channel == null -> "请选择频道查看节目单"
                        epgError != null && epgLoaded -> "节目单加载失败：$epgError"
                        else -> "该频道暂无节目单"
                    },
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        } else {
            // 正在播出（当前节目高亮块，非卡片：纯色底 + 左侧红竖条）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(LiveTvEpgCurrentBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(40.dp)
                            .background(LiveTvAccent),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (current != null) "正在播出 ${formatClock(current.startMs)} - ${formatClock(current.stopMs)}" else "正在播出",
                            color = LiveTvAccent,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = current?.title ?: "暂无播出信息",
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (current != null) {
                            Text(
                                text = "剩余 ${((current.stopMs - nowMs).coerceAtLeast(0L) / 60_000L)} 分钟",
                                color = Color.White.copy(alpha = 0.55f),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "接下来",
                color = Color.White.copy(alpha = 0.5f),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            if (upcoming.isEmpty()) {
                Text(
                    text = "今天没有后续节目了",
                    color = Color.White.copy(alpha = 0.45f),
                    style = MaterialTheme.typography.labelSmall,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    upcoming.forEach { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = formatClock(p.startMs),
                                color = Color.White.copy(alpha = 0.6f),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = p.title,
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 浮层频道行（44dp）：操作焦点行左侧 3dp 红竖条 + 红 0.12 底 + 亮边；
 * 当前播放行红 0.05 底 + 频道名加粗。
 *
 * v1.0.77：行不再持有焦点节点（高亮由面板单焦点节点按索引驱动，与平台直播
 * 列表一致），也不显示 EPG 有无角标；行保留 clickable 供触屏/鼠标直接点选。
 */
@Composable
private fun LiveOverlayChannelRow(
    channel: LiveChannel,
    isFocused: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    nowTitle: String?,
    onClick: () -> Unit,
) {
    // 行内台标、名称、节目、星标、编号合并成一条语义播报。
    val rowLabel = buildString {
        append(channel.name)
        append("，编号 ").append(channel.number)
        if (isPlaying) append("，正在播放")
        if (!nowTitle.isNullOrBlank()) append("，正在播 ").append(nowTitle)
        if (isFavorite) append("，已收藏")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    isFocused -> LiveTvFocusBg
                    isPlaying -> LiveTvPlayingBg
                    else -> Color.Transparent
                },
            )
            // 焦点态叠加 2dp 亮边：深色面板上仅靠红底 + 竖条仍偏弱，
            // 焦点态用 2dp 亮边（FocusRing 描边），遥控滑动更易跟住。
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) TvColors.FocusRing else Color.Transparent,
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = rowLabel }
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 焦点红竖条 / 非焦点透明占位，保证文字不横向跳动。
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(if (isFocused) LiveTvAccent else Color.Transparent),
        )
        Spacer(Modifier.width(7.dp))
        // 台标长方形：52×36dp（行高 44dp，上下各留 4dp）
        LiveChannelLogo(logo = channel.logo, name = channel.name, width = 52.dp, height = 36.dp, initialFontSize = 12.sp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = channel.name,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = nowTitle ?: channel.groupName,
                color = Color.White.copy(alpha = 0.38f),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        if (isFavorite) {
            Text("★", color = TvColors.Warning, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = channel.number.toString(),
            color = Color.White.copy(alpha = 0.35f),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

/** 快捷键提示：键帽 + 说明。 */
@Composable
private fun LiveKeyHint(key: String, action: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = key,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.16f))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = action,
            color = Color.White.copy(alpha = 0.45f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

/**
 * 测速状态文案：测速中 / 已测 / 失败；没有结果时显示「—」。
 * #145/#361：在文案前补非颜色图形标识（✓/✕/!/…），色盲用户不依赖红绿/黄配色
 * 也能区分线路质量；该文案同时用于屏幕文本与语义 contentDescription。
 */
internal fun liveLineLatencyLabel(
    hasResult: Boolean,
    latencyMs: Long?,
    testing: Boolean,
): String = when {
    testing && !hasResult -> "… 测速中"
    !hasResult -> "—"
    latencyMs == null -> "✕ 失败"
    latencyMs < 200L -> "✓ ${latencyMs}ms · 已测"
    latencyMs < 800L -> "${latencyMs}ms · 已测"
    else -> "! ${latencyMs}ms · 已测"
}

/** 测速状态配色：失败标红，200ms 内绿色，800ms 以内常规，更慢标黄。 */
internal fun liveLineLatencyColor(
    hasResult: Boolean,
    latencyMs: Long?,
    testing: Boolean,
    colors: LiveLatencyColors,
): Color = when {
    testing && !hasResult -> colors.neutral
    !hasResult -> colors.neutral
    latencyMs == null -> colors.slow
    latencyMs < 200L -> colors.fast
    latencyMs < 800L -> colors.medium
    else -> colors.mediumStrong
}

/**
 * F-07：直播线路延迟配色。与播放器延迟标志同源，改为主题语义色后
 * 切主题不再「面板还是老绿老黄」。
 */
internal data class LiveLatencyColors(
    val fast: Color,
    val medium: Color,
    val mediumStrong: Color,
    val slow: Color,
    val neutral: Color,
)

@Composable
internal fun rememberLiveLatencyColors(): LiveLatencyColors = LiveLatencyColors(
    fast = TvColors.Success,
    medium = TvColors.TextSecondary,
    mediumStrong = TvColors.Warning,
    slow = TvColors.Danger,
    neutral = TvColors.TextTertiary,
)

/**
 * 线路浮层：保留原有"手动切线路 / 复制 URL / 查看真实 URL"能力，
 * 并承载 DIYP 形态下沉的功能入口（收藏 / 解码策略切换），与频道浮层互斥。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiveLineOverlay(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    channel: LiveChannel,
    lineFirstFrameMs: Map<String, Long>,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    decoderLabel: String,
    onCycleDecoder: () -> Unit,
    onClose: () -> Unit,
    onCopyUrl: () -> Unit,
    onViewUrl: () -> Unit,
    onOpenSourcePicker: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
) {
    val focusRequester = rememberTvFocusRequest(key = Unit, delayMs = 60L, retries = 2)
    // 测速只在用户点击「重新测速」时执行，不在浮层打开期间后台轮询。
    // 浮层关闭即停：取消尚未完成的测速，不在后台继续跑。
    DisposableEffect(Unit) {
        onDispose { actions.cancelLiveChannelLineTest() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            .livePanelFocusTrap(active = true, firstFocusRequester = focusRequester.requester),
        contentAlignment = Alignment.Center,
    ) {
        // 返回键统一由 LiveScreen 根 BackHandler 按层级收起浮层，避免双入口互相抢占。
        // 线路列表为空时 lastIndex = -1，coerceIn(0, -1) 会抛异常；钳到 0 后由空列表兜底。
        // PB-10：浮层打开期间后台自动换台（容错切台）会带入新频道，remember 必须按频道重建，
        // 否则 pickedIndex 仍是旧频道下标，新频道线路更少时确认键静默无效。
        var pickedIndex by remember(channel) { mutableIntStateOf(state.liveLineIndex.coerceIn(0, channel.lines.lastIndex.coerceAtLeast(0))) }
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(LiveTvPanelBg)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(16.dp),
        ) {
            Text(
                text = "切换线路 · ${channel.name}",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            // 低端盒子对 LazyColumn 内焦点遍历支持不稳定；改为可滚动 Column，焦点可从线路行移到按钮。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                channel.lines.forEachIndexed { index, line ->
                    val isPicked = index == pickedIndex
                    val isPlaying = index == state.liveLineIndex
                    val hasResult = state.liveLineLatencies.containsKey(line.url)
                    val latency = state.liveLineLatencies[line.url]
                    // 线路行内名称、测速、首帧、播放状态各自成节点；合并为一条播报。
                    val lineLabel = buildString {
                        append(line.name)
                        append("，").append(liveLineLatencyLabel(hasResult, latency, state.liveLineTesting))
                        append("，首帧 ").append(formatFirstFrame(lineFirstFrameMs[line.url] ?: -1L))
                        if (isPlaying) append("，播放中")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .then(if (isPicked) focusRequester.anchor else Modifier)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when {
                                    isPicked -> LiveTvFocusBg
                                    isPlaying -> LiveTvPlayingBg
                                    else -> Color.White.copy(alpha = 0.04f)
                                },
                            )
                            .border(
                                width = if (isPicked) 2.dp else 0.dp,
                                color = if (isPicked) LiveTvAccent else Color.Transparent,
                                shape = RoundedCornerShape(6.dp),
                            )
                            .onFocusChanged { if (it.isFocused) pickedIndex = index }
                            .clickable {
                                actions.selectLiveLine(index)
                                onClose()
                            }
                            .semantics(mergeDescendants = true) { contentDescription = lineLabel }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = line.name,
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row {
                                Text(
                                    text = liveLineLatencyLabel(hasResult, latency, state.liveLineTesting),
                                    color = liveLineLatencyColor(hasResult, latency, state.liveLineTesting, rememberLiveLatencyColors()),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    text = " · 首帧 ${formatFirstFrame(lineFirstFrameMs[line.url] ?: -1L)}",
                                    color = Color.White.copy(alpha = 0.55f),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                        if (isPlaying) {
                            Box(Modifier.size(4.dp).background(LiveTvAccent, CircleShape))
                            Spacer(Modifier.width(4.dp))
                            Text("播放中", color = LiveTvAccent, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // 快进/快退单独一行，避免与收藏/解码/URL/测速/订阅/关闭挤在 420dp 内溢出。
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControlButton("快退 10s", onSeekBack)
                ControlButton("快进 10s", onSeekForward)
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ControlButton(
                    if (isFavorite) "♥ 已收藏" else "♥ 收藏",
                    onToggleFavorite,
                    primary = isFavorite,
                )
                ControlButton("解码:$decoderLabel", onCycleDecoder)
                ControlButton("复制 URL", onCopyUrl)
                ControlButton("查看 URL", onViewUrl)
                ControlButton("重新测速", { actions.testLiveChannelLines() })
                if (actions.liveSourceLabels().size > 2) {
                    ControlButton("订阅", onOpenSourcePicker)
                }
                ControlButton("关闭", onClose)
            }
        }
    }
}

/**
 * 直播源切换浮层：与「切换线路」分离的独立入口。
 * 第 0 项「合并全部」把全部启用订阅的直播源频道合并去重；其余项切换单个直播源。
 */
@Composable
internal fun LiveSourceOverlay(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClose: () -> Unit,
) {
    val focusRequester = rememberTvFocusRequest(key = Unit, delayMs = 60L, retries = 2)
    val labels = actions.liveSourceLabels()
    val urls = actions.liveSourceUrls()
    var focusedIndex by remember(labels) { mutableIntStateOf(-1) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            .livePanelFocusTrap(active = true, firstFocusRequester = focusRequester.requester),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(LiveTvPanelBg)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(16.dp),
        ) {
            Text(
                text = "切换直播源",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "「合并全部」会合并全部启用订阅的直播源频道并去重",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
            )
            Spacer(Modifier.height(10.dp))
            // 低端盒子对 LazyColumn 内焦点遍历支持不稳定；改为可滚动 Column，焦点可从源行移到按钮。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                labels.forEachIndexed { index, label ->
                    val isPicked = if (index == 0) state.live.selectedSourceIndex <= 0 else index == state.live.selectedSourceIndex
                    val isFocused = focusedIndex == index
                    val url = if (index == 0) "" else urls.getOrNull(index - 1).orEmpty()
                    val result = if (url.isBlank()) {
                        state.live.sourceTestSummary
                    } else {
                        state.live.sourceTestResults[com.tvbox.app.domain.liveSourceUrlKey(url)]
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .then(if (isPicked) focusRequester.anchor else Modifier)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when {
                                    isPicked -> LiveTvFocusBg
                                    isFocused -> LiveTvPlayingBg
                                    else -> Color.White.copy(alpha = 0.04f)
                                },
                            )
                            .border(
                                width = if (isPicked || isFocused) 2.dp else 0.dp,
                                color = if (isPicked || isFocused) LiveTvAccent else Color.Transparent,
                                shape = RoundedCornerShape(6.dp),
                            )
                            .onFocusChanged { if (it.isFocused) focusedIndex = index }
                            .clickable {
                                actions.selectLiveSource(index)
                                onClose()
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = label,
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!result.isNullOrBlank()) {
                                Text(
                                    text = result,
                                    color = Color.White.copy(alpha = 0.6f),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControlButton(
                    if (state.live.sourceTesting) "测试中…" else "测试直播源",
                    { actions.testLiveSources() },
                )
                ControlButton("关闭", onClose)
            }
        }
    }
}
