package com.tvbox.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.ui.theme.TvColors
import androidx.compose.ui.input.key.Key as ComposeKey

/**
 * 电视直播页浮层：DIYP 频道菜单（左：垂直分组列 + 频道列表；右：聚焦频道节目单）。
 *
 * 交互模型（v1.0.76 按 ZxxXinI/tvbox 频道菜单重做为 DIYP 形态）：
 * - 单层平面结构：左栏垂直分组列表（焦点移动即切分组，行尾显示频道数），
 *   中栏频道列表（台标 + 频道名 + 正在播节目 + 频道号），右栏聚焦频道节目单；
 *   ◀▶ 在三栏间穿越，▲▼ 在栏内移动焦点。
 * - 分组行与频道行均为真实焦点节点（focusable + clickable），方向键由 Compose
 *   默认焦点遍历移动，「视觉高亮 == 实际焦点」。
 * - EPG 查询走预建索引（EpgLookupIndex）：每行当前节目为 O(1) 命中，
 *   节目单很大时打开浮层也不再卡顿（v1.0.70 真机 ANR 根因已修）。
 * - [stage]/[onStageChange] 保留以兼容页面级 BACK 分级裁决，但面板为单层，
 *   永远不进入 L2（stage 恒为 0），返回键直接关闭浮层。
 */

/** 浮层里频道行焦点变化时的回调：用于页面级 EPG 预览，不改变播放目标。 */
internal typealias LiveChannelPreview = (LiveChannel?) -> Unit

@Composable
internal fun LiveChannelOverlayPanel(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClose: () -> Unit,
    onChannelPicked: (Int) -> Unit,
    onInteraction: () -> Unit,
    /** 兼容保留：单层面板恒为 0，页面级 BACK 按「直接关闭」裁决。 */
    stage: Int,
    onStageChange: (Int) -> Unit,
    onPreview: LiveChannelPreview = {},
) {
    val channels = state.liveChannels
    val groups = remember(channels) { channels.map { it.groupName }.distinct() }

    // 分组条焦点：0="全部"，1..groups.size=各分组。左右键在分组条上移动即切分组。
    var focusedGroupIndex by remember(channels) { mutableIntStateOf(0) }
    // 频道行焦点：在 groupChannels 内的下标。
    var focusedChannelIndex by remember { mutableIntStateOf(0) }

    // 当前分组下的频道（保留全局下标供回写）；"全部"时=全部频道。
    val groupChannels = remember(channels, focusedGroupIndex) {
        if (focusedGroupIndex == 0) {
            channels.withIndex().toList()
        } else {
            val g = groups.getOrNull(focusedGroupIndex - 1)
            channels.withIndex().filter { it.value.groupName == g }.toList()
        }
    }

    BackHandler { onClose() }

    val channelListState = rememberLazyListState()
    // 面板首焦锚点：打开浮层时焦点落在当前播放频道行。
    val channelInitialFocus = remember { FocusRequester() }

    // 切分组后把频道焦点复位到「当前播放的频道」（不在该分组则回列表顶部）。
    LaunchedEffect(focusedGroupIndex, channels) {
        val playing = channels.getOrNull(state.liveChannelIndex)
        val idx = groupChannels.indexOfFirst { it.value === playing }
        focusedChannelIndex = if (idx >= 0) idx else 0
    }
    // 焦点频道滚进可视区（只在滚出可视区时滚动，避免每次按键无条件 scrollToItem 掉帧），
    // 同时把焦点频道回写为页面级 EPG 预览。
    LaunchedEffect(focusedChannelIndex, groupChannels) {
        if (groupChannels.isNotEmpty()) {
            val target = focusedChannelIndex.coerceIn(0, groupChannels.lastIndex)
            if (channelListState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                channelListState.scrollToItem(target)
            }
            onPreview(groupChannels.getOrNull(target)?.value)
        } else {
            onPreview(null)
        }
    }
    // 面板首焦：等首帧布局完成后再聚焦（低端机目标行晚进组合时逐帧重试）。
    LaunchedEffect(channels, groupChannels) {
        withFrameNanos { }
        var attempt = 0
        while (attempt <= 2) {
            if (groupChannels.isEmpty()) break
            channelListState.scrollToItem(focusedChannelIndex.coerceIn(0, groupChannels.lastIndex))
            val ok = runCatching { channelInitialFocus.requestFocus() }.getOrDefault(false)
            if (ok) break
            withFrameNanos { }
            attempt++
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
        // 标准 IPTV 双栏：左侧分组条 + 频道列表；右侧聚焦频道节目单。
        // focusGroup 把方向键焦点遍历约束在面板内，边界处焦点不逃逸到背景播放器。
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .background(LiveTvPanelBg)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .focusGroup(),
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
                    // ── 分组列：垂直一列（参考 ZxxXinI/tvbox 频道菜单），焦点移动即切分组 ──
                    // tabs 记忆化：频道数/分组数的统计不应在每次重组时重复计算。
                    val tabs = remember(channels, groups) { groupTabs(channels, groups) }
                    Column(Modifier.width(132.dp).fillMaxHeight()) {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(vertical = 2.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(tabs) { indexInTabs, tab ->
                                LiveGroupTab(
                                    title = tab.first,
                                    count = tab.second,
                                    isSelected = focusedGroupIndex == indexInTabs,
                                    onClick = { focusedGroupIndex = indexInTabs },
                                    onFocused = {
                                        if (focusedGroupIndex != indexInTabs) {
                                            focusedGroupIndex = indexInTabs
                                        }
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
                                itemsIndexed(groupChannels, key = { _, entry -> entry.value.number }) { indexInList, entry ->
                                    val channel = entry.value
                                    LiveOverlayChannelRow(
                                        channel = channel,
                                        isFocused = indexInList == focusedChannelIndex,
                                        isPlaying = entry.index == state.liveChannelIndex,
                                        isFavorite = actions.isLiveFavorite(channel),
                                        // EPG 索引化后此查询为 O(1)：节目单过期时节目名带「~」角标。
                                        nowTitle = actions.liveEpgNow(channel)?.title?.let { title ->
                                            if (actions.liveEpgStale()) "$title~" else title
                                        },
                                        // EPG 有无角标：能查到该频道节目列表（非空）即视为有节目单。
                                        hasEpg = !state.liveEpgByChannel[channel.tvgId].isNullOrEmpty() ||
                                            !state.liveEpgByChannel[channel.name].isNullOrEmpty(),
                                        onClick = { onChannelPicked(entry.index) },
                                        onFocused = {
                                            focusedChannelIndex = indexInList
                                            // 频道行焦点移动续期自动收起计时器（PB-3）。
                                            onInteraction()
                                        },
                                        // 面板首焦锚点：LaunchedEffect 会请求该行聚焦。
                                        modifier = if (indexInList == focusedChannelIndex) {
                                            Modifier.focusRequester(channelInitialFocus)
                                        } else {
                                            Modifier
                                        },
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
                stale = actions.liveEpgStale(),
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

/** 分组列中的一个分组行：选中红底白字，未选中半透明描边；整行可点、可聚焦。 */
@Composable
private fun LiveGroupTab(
    title: String,
    count: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
    onFocused: () -> Unit,
) {
    val selected = isSelected
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) LiveTvFocusBg else Color.White.copy(alpha = 0.05f))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) LiveTvAccent else Color.White.copy(alpha = 0.18f),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .focusable()
            .onFocusChanged { if (it.isFocused) onFocused() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Text(
            text = title,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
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
        val upcoming = programs.filter { it.startMs > nowMs }.take(8)
        if (channel == null || programs.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("🕒", style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.25f))
                Spacer(Modifier.height(8.dp))
                Text(
                    if (channel == null) "请选择频道查看节目单" else "该频道暂无节目单",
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
                            text = if (current != null) "正在播出 ${formatGuideTime(current.startMs)} - ${formatGuideTime(current.stopMs)}" else "正在播出",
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
                                text = formatGuideTime(p.startMs),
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

private fun formatGuideTime(ms: Long): String {
    val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    return fmt.format(java.util.Date(ms))
}

/**
 * 浮层频道行（44dp）：焦点行左侧 3dp 红竖条 + 红 0.12 底 + 放大 1.02；
 * 当前播放行红 0.05 底 + 频道名加粗。
 *
 * 行本身 focusable + clickable——遥控方向键真实落在行上、
 * 确认键直接触发 onClick，触屏/鼠标点击同样可用；焦点变化经
 * [onFocused] 回写下标，保证「视觉高亮 == 实际焦点」。
 */
@Composable
private fun LiveOverlayChannelRow(
    channel: LiveChannel,
    isFocused: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    nowTitle: String?,
    hasEpg: Boolean,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1f,
        animationSpec = tween(120),
        label = "live-row-scale",
    )
    // 频道行内台标占位、名称、节目、星标、编号是多个语义节点；
    // 合并成「频道名 + 编号 + 是否有节目单 + 当前节目 + 是否正在播放」一条播报。
    val rowLabel = buildString {
        append(channel.name)
        append("，编号 ").append(channel.number)
        if (isPlaying) append("，正在播放")
        append(if (hasEpg) "，有节目单" else "，无节目单")
        if (!nowTitle.isNullOrBlank()) append("，正在播 ").append(nowTitle)
        if (isFavorite) append("，已收藏")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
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
            // 首焦锚点（focusRequester）必须先于 .focusable() 附着：放在 focusable
            // 之后时该 requester 不指向任何焦点节点，requestFocus() 会抛
            // "FocusRequester is not initialized" 并被 runCatching 吞掉，首焦静默失败。
            .then(modifier)
            .focusable()
            .onFocusChanged { if (it.isFocused) onFocused() }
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
        // EPG 有无角标：「EPG」=节目单可用；「—」=节目单缺失。遥控浏览时可一眼看出哪些频道有节目单。
        Text(
            text = if (hasEpg) "EPG" else "—",
            color = if (hasEpg) TvColors.Accent else Color.White.copy(alpha = 0.3f),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .border(1.dp, if (hasEpg) TvColors.Accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.2f), RoundedCornerShape(3.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
        Spacer(Modifier.width(4.dp))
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
) {
    val focusRequester = rememberTvFocusRequest(key = Unit, delayMs = 60L, retries = 2)
    // 动态延迟：浮层打开期间每 10s 重测一轮，延迟数字持续反映当前网络，而不是展开时的一次性快照。
    // testLiveChannelLines 内部按 generation 校验，重入即丢弃上一轮迟到结果，不会串频道。
    LaunchedEffect(channel) {
        while (true) {
            actions.testLiveChannelLines()
            kotlinx.coroutines.delay(10_000L)
        }
    }
    // 浮层关闭即停：取消尚未完成的测速，不在后台继续跑。
    DisposableEffect(Unit) {
        onDispose { actions.cancelLiveChannelLineTest() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            ) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        // 浮层在场时注册局部返回处理器：它晚于页面级处理器加入 OnBackPressedDispatcher，
        // 返回键会优先进到这里收起浮层，不依赖浮层当前焦点落在哪个子节点。
        BackHandler { onClose() }
        // 线路列表为空时 lastIndex = -1，coerceIn(0, -1) 会抛异常；钳到 0 后由空列表兜底。
        // PB-10：浮层打开期间后台自动换台（容错切台）会带入新频道，remember 必须按频道重建，
        // 否则 pickedIndex 仍是旧频道下标，新频道线路更少时确认键静默无效。
        var pickedIndex by remember(channel) { mutableIntStateOf(state.liveLineIndex.coerceIn(0, channel.lines.lastIndex.coerceAtLeast(0))) }
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(LiveTvPanelBg)
                .then(focusRequester.anchor)
                .onPreviewKeyEvent { event ->
                    // 浮层持有焦点时整次返回在浮层内闭环：KeyDown 即收起并消费，
                    // 避免部分遥控器 KeyUp 丢失、或 KeyUp 落到页面级处理器造成一次空按。
                    if (event.key == ComposeKey.Back) {
                        onClose()
                        return@onPreviewKeyEvent true
                    }
                    // 问题 17：上下方向键 KeyDown/KeyUp 两段都消费——KeyDown 放行会触发 LazyColumn 内
                    // 默认焦点移动，与 pickedIndex 虚拟高亮脱节；高亮移动仍执行在 KeyUp（与频道列表浮层一致）。
                    when (event.key) {
                        ComposeKey.DirectionUp, ComposeKey.DirectionDown -> {
                            if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent true
                            if (event.key == ComposeKey.DirectionUp) {
                                pickedIndex = (pickedIndex - 1).coerceAtLeast(0)
                            } else {
                                pickedIndex = (pickedIndex + 1).coerceAtMost(channel.lines.lastIndex)
                            }
                            true
                        }
                        ComposeKey.DirectionCenter, ComposeKey.Enter ->
                            if (event.type == KeyEventType.KeyUp) {
                                actions.selectLiveLine(pickedIndex)
                                onClose()
                                true
                            } else {
                                false
                            }
                        else -> false
                    }
                }
                .focusable()
                .clickable(
                    indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                ) { }
                .padding(16.dp),
        ) {
            Text(
                text = "切换线路 · ${channel.name}",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier.height(220.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(channel.lines, key = { _, line -> line.url }) { index, line ->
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControlButton(
                    if (isFavorite) "♥ 已收藏" else "♥ 收藏",
                    onToggleFavorite,
                    primary = isFavorite,
                )
                ControlButton("解码:$decoderLabel", onCycleDecoder)
                ControlButton("复制 URL", onCopyUrl)
                ControlButton("查看 URL", onViewUrl)
                ControlButton("重新测速", { actions.testLiveChannelLines() })
                ControlButton("关闭", onClose)
            }
        }
    }
}
