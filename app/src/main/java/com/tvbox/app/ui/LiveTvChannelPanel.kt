package com.tvbox.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
 * 电视直播页浮层：半透明频道菜单（左 340dp）+ 线路浮层。
 *
 * 交互模型（沿用项目 onPreviewKeyEvent 按键通道，不引入新框架）：
 * 浮层根节点持有唯一焦点，方向键由根节点统一解释后落到「分组下标 / 频道行下标」，
 * 行高亮直接由下标驱动。相比多焦点区域互相抢焦点，这种单向解释在
 * 「左右切分组 + 上下选频道」的二维移动下不会出现焦点丢失。
 *
 * 分组 Tab 严格对应源里的 `#genre#` / `group-title` 平铺一级；
 * 额外只在最前面加一个「全部」浏览入口，不对应源里的二级分类。
 */

/** 浮层里频道行焦点变化时的回调：用于 EPG 卡跟随预览，不改变播放目标。 */
internal typealias LiveChannelPreview = (LiveChannel?) -> Unit

/** #281：浮层焦点落在「分组标题」还是「频道列表」，决定确认键是折叠切换还是选台。 */
private enum class LivePanelFocusZone { Groups, Channels }

@Composable
internal fun LiveChannelOverlayPanel(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClose: () -> Unit,
    onChannelPicked: (Int) -> Unit,
    onInteraction: () -> Unit,
    onPreview: LiveChannelPreview = {},
) {
    val channels = state.liveChannels
    val groups = remember(channels) { listOf(LIVE_ALL_GROUP) + channels.map { it.groupName }.distinct() }

    // 浮层在场时注册局部返回处理器：晚于页面级处理器加入 OnBackPressedDispatcher，
    // 一次 BACK 只收起浮层，不再透传到 LiveScreen 的退出逻辑。
    BackHandler { onClose() }

    // 打开浮层时落在当前播放频道所在分组，避免用户先翻一遍分组。
    var groupIndex by remember {
        mutableIntStateOf(
            channels.getOrNull(state.liveChannelIndex)
                ?.let { groups.indexOf(it.groupName) }
                ?.coerceAtLeast(0)
                ?: 0,
        )
    }
    // #281：分组折叠只影响浮层可见频道，不改动数据源（频道列表本身保持不变）。
    var collapsedGroups by remember { mutableStateOf(emptySet<String>()) }
    var focusZone by remember { mutableStateOf(LivePanelFocusZone.Channels) }
    val selectedGroupName = groups.getOrNull(groupIndex).orEmpty()
    val selectedGroupCollapsed = groupIndex > 0 && selectedGroupName in collapsedGroups
    val visibleChannels = remember(channels, groupIndex, groups, collapsedGroups) {
        if (groupIndex <= 0) channels.withIndex().toList()
        else {
            val groupName = groups.getOrNull(groupIndex)
            if (groupName in collapsedGroups) emptyList()
            else channels.withIndex().filter { it.value.groupName == groupName }
        }
    }
    // 行焦点：进入浮层时优先落在"正在播放"那一行，否则首行。
    var focusedIndex by remember(groupIndex, visibleChannels) {
        val playingNumber = channels.getOrNull(state.liveChannelIndex)?.number
        mutableIntStateOf(
            visibleChannels.indexOfFirst { it.value.number == playingNumber }.takeIf { it >= 0 } ?: 0,
        )
    }

    val groupListState = rememberLazyListState()
    val channelListState = rememberLazyListState()
    // F-04：面板首焦复用统一焦点请求（60ms 延迟 + 每帧重试，低端机目标节点晚进组合时不丢焦）。
    val panelFocus = rememberTvFocusRequest(key = Unit, delayMs = 60L, retries = 2)

    // 焦点行滚进可视区；分组 Tab 同步滚到选中项。
    LaunchedEffect(focusedIndex, visibleChannels) {
        if (visibleChannels.isNotEmpty()) {
            channelListState.animateScrollToItem(focusedIndex.coerceIn(0, visibleChannels.lastIndex))
        }
        onPreview(visibleChannels.getOrNull(focusedIndex)?.value)
    }
    LaunchedEffect(groupIndex) {
        groupListState.animateScrollToItem(groupIndex.coerceIn(0, (groups.lastIndex).coerceAtLeast(0)))
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 遮罩 rgba(0,0,0,0.35)：画面轻微变暗但仍清晰。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(
                    indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                ) {
                    // 点击遮罩 = 收起浮层（与返回键一致）。
                    onInteraction()
                    onClose()
                },
        )
        // DIYP 双栏结构：左侧频道列表 + 右侧当前频道节目单（节目指南）。
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .background(LiveTvPanelBg)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(panelFocus.anchor)
                .onPreviewKeyEvent { event ->
                    // 浮层打开期间方向键全部由本节点解释，避免外层再触发换台。
                    // 问题 17：方向键 KeyDown/KeyUp 两段都消费——此前 KeyDown 放行，Compose 默认焦点
                    // 移动会在「子节点不可聚焦 + 虚拟焦点」模型上尝试挪焦点，低端机或首按方向键时
                    // 可能失焦/高亮漂移；虚拟焦点移动仍执行在 KeyUp，与外层遥控键路由时序保持一致。
                    when (event.key) {
                        ComposeKey.DirectionLeft, ComposeKey.DirectionRight,
                        ComposeKey.DirectionUp, ComposeKey.DirectionDown -> {
                            if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent true
                            when (event.key) {
                                ComposeKey.DirectionLeft -> {
                                    if (groupIndex > 0) groupIndex--
                                    onInteraction()
                                }
                                ComposeKey.DirectionRight -> {
                                    if (groupIndex < groups.lastIndex) groupIndex++
                                    onInteraction()
                                }
                                ComposeKey.DirectionUp -> {
                                    // #281：频道列表已到顶再按上，焦点移到分组标题；分组标题按确认折叠/展开。
                                    if (focusZone == LivePanelFocusZone.Channels && focusedIndex == 0) {
                                        focusZone = LivePanelFocusZone.Groups
                                    } else if (visibleChannels.isNotEmpty()) {
                                        focusedIndex = (focusedIndex - 1).coerceAtLeast(0)
                                    }
                                    onInteraction()
                                }
                                ComposeKey.DirectionDown -> {
                                    if (focusZone == LivePanelFocusZone.Groups) {
                                        focusZone = LivePanelFocusZone.Channels
                                    } else if (visibleChannels.isNotEmpty()) {
                                        focusedIndex = (focusedIndex + 1).coerceAtMost(visibleChannels.lastIndex)
                                    }
                                    onInteraction()
                                }
                                else -> return@onPreviewKeyEvent false
                            }
                            true
                        }
                        ComposeKey.DirectionCenter, ComposeKey.Enter ->
                            if (event.type == KeyEventType.KeyUp) {
                                if (focusZone == LivePanelFocusZone.Groups) {
                                    // #281：TV 焦点在分组标题按确认键折叠/展开（「全部」不参与折叠）。
                                    if (groupIndex > 0) {
                                        val groupName = groups[groupIndex]
                                        collapsedGroups = if (groupName in collapsedGroups) {
                                            collapsedGroups - groupName
                                        } else {
                                            collapsedGroups + groupName
                                        }
                                        focusZone = LivePanelFocusZone.Channels
                                    }
                                } else {
                                    val picked = visibleChannels.getOrNull(focusedIndex)
                                    if (picked != null) onChannelPicked(picked.index) else onInteraction()
                                }
                                true
                            } else {
                                false
                            }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            // ── 左栏：频道列表 ────────────────────────────────────────────
            Column(
                modifier = Modifier
                    .width(267.dp)
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
            // ── 标题行 ────────────────────────────────────────────────────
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
            // ── 分组胶囊：高 36dp，横滑 ───────────────────────────────────
            LazyRow(
                state = groupListState,
                modifier = Modifier.fillMaxWidth().height(36.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 1.dp),
            ) {
                itemsIndexed(groups, key = { _, group -> group }) { index, group ->
                    LiveGroupPill(
                        // #281：折叠分组用 ▶ 标识，展开用 ▼，光标落在分组标题时按确认切换。
                        label = if (index > 0) "${if (group in collapsedGroups) "▶" else "▼"} $group" else group,
                        selected = index == groupIndex,
                        focused = focusZone == LivePanelFocusZone.Groups && index == groupIndex,
                        onClick = {
                            if (groupIndex != index) {
                                groupIndex = index
                                focusZone = LivePanelFocusZone.Channels
                                onInteraction()
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
            // ── 频道列表：行高 44dp ──────────────────────────────────────
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (visibleChannels.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("📺", style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.25f))
                        Spacer(Modifier.height(8.dp))
                        // #281：折叠态给出明确的展开提示，避免误认为分组真的没有频道。
                        Text(
                            if (selectedGroupCollapsed) "分组已折叠" else "该分组暂无频道",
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
                        // S3-19：key 用频道号（频道稳定 id）而非列表下标，EPG 静默替换时
                        // 行重组不引起焦点/滚动跳动。
                        itemsIndexed(visibleChannels, key = { _, entry -> entry.value.number }) { indexInVisible, entry ->
                            val channel = entry.value
                            LiveOverlayChannelRow(
                                channel = channel,
                                isFocused = indexInVisible == focusedIndex,
                                isPlaying = entry.index == state.liveChannelIndex,
                                isFavorite = actions.isLiveFavorite(channel),
                                // S3-19：节目单过期时节目名带「~」角标（仍在渲染缓存旧数据）。
                                nowTitle = actions.liveEpgNow(channel)?.title?.let { title ->
                                    if (actions.liveEpgStale()) "$title~" else title
                                },
                                // EPG 有无角标：只要节目单 Map 里能查到该频道的节目列表（非空），
                                // 就视为该频道有节目单；不依赖当前时刻是否有节目（否则深夜空档会误报）。
                                hasEpg = !state.liveEpgByChannel[channel.tvgId].isNullOrEmpty() ||
                                    !state.liveEpgByChannel[channel.name].isNullOrEmpty(),
                                onClick = { onChannelPicked(entry.index) },
                            )
                        }
                    }
                }
            }
            // ── 底部快捷键提示：36dp 半透明黑 ────────────────────────────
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
                LiveKeyHint("◀▶", "切分组")
                // #281：上键到顶聚焦分组标题，确认键折叠/展开分组。
                LiveKeyHint("▲▼", "选频道/分组")
                LiveKeyHint("确认", "播放/折叠")
                LiveKeyHint("返回", "关闭")
            }
            } // 左栏频道列表 Column 结束
            // ── 右栏：DIYP 横向时间轴节目网格（顶部时间刻度 + 聚焦频道上下共 3 个频道的横向节目条） ──
            val gridChannels = visibleChannels.slice(
                (focusedIndex - 1).coerceAtLeast(0)..(focusedIndex + 1).coerceAtMost(visibleChannels.lastIndex),
            )
            LiveEpgGuideGrid(
                channels = gridChannels,
                focusedIndex = gridChannels.indexOfFirst { it.index == visibleChannels.getOrNull(focusedIndex)?.index }
                    .coerceAtLeast(0),
                liveEpgPrograms = actions::liveEpgPrograms,
                stale = actions.liveEpgStale(),
            )
        }
    }
}

/** 每小时横向网格宽度（dp）。节目条宽度按节目时长占整点的比例换算。 */
private const val EPG_GUIDE_HOUR_DP = 140

/** 节目条高度（dp）。 */
private const val EPG_GUIDE_ROW_DP = 44

private fun floorHour(ms: Long): Long {
    val hourMs = 3_600_000L
    return (ms / hourMs) * hourMs
}

private fun ceilHour(ms: Long): Long {
    val hourMs = 3_600_000L
    return if (ms % hourMs == 0L) ms else (ms / hourMs + 1) * hourMs
}

/**
 * DIYP 横向时间轴节目网格：顶部整点时间刻度 + 聚焦频道上下各一个频道的横向节目条。
 *
 * 时间轴窗口取聚焦频道节目的首个整点 ~ 末个整点；每个频道一行，节目条宽度按
 * 节目时长占整点比例换算，左右可横向滚动推进时间轴，上下切换频道（由左栏驱动）。
 * 当前正在播的节目用红色底 + 高亮，当前时刻叠加一条垂直红线。
 */
@Composable
private fun LiveEpgGuideGrid(
    channels: List<IndexedValue<LiveChannel>>,
    focusedIndex: Int,
    liveEpgPrograms: (LiveChannel) -> List<EpgProgram>,
    stale: Boolean,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // 30 秒节拍推进「当前节目」高亮与当前时刻线。
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val focusChannel = channels.getOrNull(focusedIndex)?.value
    val focusPrograms = focusChannel?.let(liveEpgPrograms).orEmpty()
    // 时间轴窗口：聚焦频道节目的首个整点 ~ 末个整点；无节目时退回当前小时窗口。
    val axisStart = focusPrograms.firstOrNull()?.let { floorHour(it.startMs) } ?: floorHour(nowMs)
    val axisEnd = focusPrograms.lastOrNull()?.let { ceilHour(it.stopMs) } ?: (axisStart + 3_600_000L)
    val spanMs = (axisEnd - axisStart).coerceAtLeast(3_600_000L)
    val totalWidthDp = (spanMs / 3_600_000.0 * EPG_GUIDE_HOUR_DP).toFloat().dp

    fun offsetDp(ms: Long): Float = (ms - axisStart) / 3_600_000.0f * EPG_GUIDE_HOUR_DP
    fun widthDp(p: EpgProgram): Float = ((p.stopMs - p.startMs) / 3_600_000.0f) * EPG_GUIDE_HOUR_DP

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .width(520.dp)
            .fillMaxHeight()
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = focusChannel?.name ?: "节目单",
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
        if (focusPrograms.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("🕒", style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.25f))
                Spacer(Modifier.height(8.dp))
                Text(
                    if (focusChannel == null) "请选择频道查看节目单" else "该频道暂无节目单",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .horizontalScroll(scrollState),
            ) {
                Column(Modifier.width(totalWidthDp)) {
                    // ── 顶部整点时间刻度行 ─────────────────────────────
                    Row(
                        modifier = Modifier.fillMaxWidth().height(28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        var hour = axisStart
                        while (hour < axisEnd) {
                            Spacer(Modifier.width((offsetDp(hour)).dp))
                            Text(
                                text = formatGuideTime(hour),
                                color = Color.White.copy(alpha = 0.6f),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                            )
                            hour += 3_600_000L
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    // ── 频道行（聚焦 + 上下各一个，共 3 行） ────────────
                    channels.forEach { entry ->
                        val isFocused = entry.index == channels.getOrNull(focusedIndex)?.index
                        val programs = liveEpgPrograms(entry.value)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(EPG_GUIDE_ROW_DP.dp)
                                .background(if (isFocused) LiveTvEpgCurrentBg else Color.Transparent)
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 频道名窄列（与节目条时间轴左对齐）。
                            Text(
                                text = entry.value.name,
                                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.6f),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(76.dp).padding(end = 6.dp),
                            )
                            var cursor = axisStart
                            programs.forEach { p ->
                                if (p.stopMs <= axisStart) {
                                    cursor = p.stopMs
                                    return@forEach
                                }
                                val segStart = p.startMs.coerceAtLeast(axisStart)
                                val gapMs = (segStart - cursor).coerceAtLeast(0L)
                                Spacer(Modifier.width((gapMs / 3_600_000.0f * EPG_GUIDE_HOUR_DP).dp))
                                val w = widthDp(p).coerceAtLeast(12f)
                                val isCurrent = nowMs in p.startMs until p.stopMs
                                Box(
                                    modifier = Modifier
                                        .width(w.dp)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (isCurrent) LiveTvAccent else LiveTvEpgCurrentBg)
                                        .border(
                                            width = if (isCurrent) 2.dp else 0.dp,
                                            color = if (isCurrent) LiveTvAccent else Color.Transparent,
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        text = p.title,
                                        color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.8f),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                cursor = p.stopMs.coerceAtLeast(cursor)
                            }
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

/** 分组胶囊：选中红底白字；焦点态（即当前选中项）红色描边 + 放大 1.04。 */
@Composable
private fun LiveGroupPill(
    label: String,
    selected: Boolean,
    /** #281：焦点确实落在分组标题上时给出更亮的描边，提示可按确认折叠/展开。 */
    focused: Boolean = false,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected || focused) 1.04f else 1f,
        animationSpec = tween(120),
        label = "live-group-pill-scale",
    )
    Text(
        text = label,
        color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) LiveTvAccent else Color.White.copy(alpha = 0.08f))
            .border(
                // #281：分组标题获得焦点时用 2dp 亮边与选中态区分。
                width = if (selected || focused) 2.dp else 0.dp,
                color = if (focused) TvColors.FocusRing else if (selected) LiveTvAccent else Color.Transparent,
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (focused) "分组标题已聚焦" else if (selected) "已选中" else "未选中" }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

/**
 * 浮层频道行（44dp）：焦点行左侧 3dp 红竖条 + 红 0.12 底 + 放大 1.02；
 * 当前播放行红 0.05 底 + 频道名加粗。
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
            // 焦点态叠加 2dp 亮边：深色面板上仅靠 12%→20% 红底 + 竖条仍偏弱，
            // 与分组标题 pill（LiveGroupPill）同口径用 FocusRing 描边，遥控滑动更易跟住。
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
 * 由底部「⇄ 线路」按钮打开，与频道浮层互斥。
 */
@Composable
internal fun LiveLineOverlay(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    channel: LiveChannel,
    lineFirstFrameMs: Map<String, Long>,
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
        var pickedIndex by remember { mutableIntStateOf(state.liveLineIndex.coerceIn(0, channel.lines.lastIndex.coerceAtLeast(0))) }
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
                ControlButton("复制 URL", onCopyUrl)
                ControlButton("查看 URL", onViewUrl)
                ControlButton("重新测速", { actions.testLiveChannelLines() })
                ControlButton("关闭", onClose)
            }
        }
    }
}
