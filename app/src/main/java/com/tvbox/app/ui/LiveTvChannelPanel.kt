package com.tvbox.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
 * 电视直播页浮层：半透明频道菜单（左 340dp）+ 线路浮层。
 *
 * 交互模型（v1.0.69 重构为「真实焦点」）：
 * 分类行 / 频道行本身可聚焦（focusable + clickable），方向键由 Compose
 * 默认焦点遍历在行间移动，焦点变化回写下标驱动高亮；面板根用 focusGroup
 * 把遍历约束在面板内，方向键不再逃逸到背景播放器。相比此前「根节点持有
 * 唯一焦点 + 按键解释下标」的虚拟焦点模型，行级真实焦点彻底消除
 * 「视觉高亮与实际焦点脱节」导致的二级分类无法聚焦/点击的问题。
 *
 * v1.0.63：频道列表改为 DIYP 式平铺——不再按源 group-title 分类
 * （无分组胶囊 / 左右切分组 / 确认折叠）；左右键被消费但不切分组。
 */

/** 浮层里频道行焦点变化时的回调：用于 EPG 卡跟随预览，不改变播放目标。 */
internal typealias LiveChannelPreview = (LiveChannel?) -> Unit

@Composable
internal fun LiveChannelOverlayPanel(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    onClose: () -> Unit,
    onChannelPicked: (Int) -> Unit,
    onInteraction: () -> Unit,
    /**
     * PB-4：两级导航的当前层级（0=L1 分类层，1=L2 频道层）由页面持有，
     * 根节点路由要按它裁决 BACK 是「退回 L1」还是「整体关闭」——
     * 根 onPreviewKeyEvent 会先消费 BACK，面板内 BackHandler 收不到事件，
     * stage 留在面板内部时「L2 回分类」永远不生效。
     */
    stage: Int,
    onStageChange: (Int) -> Unit,
    onPreview: LiveChannelPreview = {},
    /**
     * 当前节目批量预计算结果（频道号 → 标题）。由页面按分钟刷新一次，
     * 避免每个频道行在重组时各自扫描 EPG map；没有传入时保留原逐行查询。
     */
    nowTitles: Map<Int, String?> = emptyMap(),
    /** EPG 缓存是否过期，页面计算一次后传入，避免每行重复判定。 */
    stale: Boolean = false,
) {
    val channels = state.liveChannels
    // v1.0.64：两级导航——先选一级分类（L1），再展开该分类下的频道（L2）。
    // L1 列表 = "全部" + 各分组名；L2 列表 = 选中分组的频道（"全部"时 = 全部频道）。
    val groups = remember(channels) { channels.map { it.groupName }.distinct() }

    // L1 焦点：0="全部"，1..groups.size=各分组。
    var focusedGroupIndex by remember(channels) { mutableIntStateOf(0) }
    // L2 焦点：在 groupChannels 内的下标。
    var focusedChannelIndex by remember { mutableIntStateOf(0) }

    // L2 频道（按 L1 选中分类过滤；"全部"时=全部频道），保留全局下标供回写。
    val groupChannels = remember(channels, focusedGroupIndex) {
        if (focusedGroupIndex == 0) {
            channels.withIndex().toList()
        } else {
            val g = groups.getOrNull(focusedGroupIndex - 1)
            channels.withIndex().filter { it.value.groupName == g }.toList()
        }
    }

    // L1 分类行（"全部" + 各分组，带频道数）：供左栏 L1 LazyColumn 用 itemsIndexed 渲染，
    // 避免引入 top-level item()（本依赖版本不可解析）。
    val groupRows = remember(channels, groups) {
        listOf("全部" to channels.size) +
            groups.map { g -> g.ifBlank { "未分组" } to channels.count { it.groupName == g } }
    }

    // 浮层在场时注册局部返回处理器（兜底路径：根路由消费 BACK 时不会走到这里，
    // 但若键事件穿透到 OnBackPressedDispatcher 仍需保持同样的两级弹栈语义）。
    BackHandler(enabled = stage == 1) {
        onStageChange(0)
        onPreview(null)
    }
    BackHandler(enabled = stage == 0) { onClose() }

    val groupListState = rememberLazyListState()
    val channelListState = rememberLazyListState()
    // 切级首焦：进入 L1/L2 时把真实焦点放到当前高亮行（先等列表完成首帧布局再聚焦，
    // 低端机目标行晚进组合时逐帧重试，避免首焦静默失败后整个浮层失去响应）。
    val groupInitialFocus = remember { FocusRequester() }
    val channelInitialFocus = remember { FocusRequester() }

    // L1 焦点分类滚进可视区：只在焦点行滚出可视区时才滚动，
    // 避免此前每按一次键都无条件 scrollToItem 造成的掉帧。
    LaunchedEffect(stage, focusedGroupIndex) {
        if (stage == 0 && groupRows.isNotEmpty()) {
            val target = focusedGroupIndex.coerceIn(0, groupRows.lastIndex)
            if (groupListState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                groupListState.scrollToItem(target)
            }
        }
    }
    // L2 焦点频道滚进可视区 + 节目单预览：同样只在滚出可视区时滚动。
    LaunchedEffect(stage, focusedChannelIndex, groupChannels) {
        if (stage == 1 && groupChannels.isNotEmpty()) {
            val target = focusedChannelIndex.coerceIn(0, groupChannels.lastIndex)
            if (channelListState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                channelListState.scrollToItem(target)
            }
            onPreview(groupChannels.getOrNull(focusedChannelIndex)?.value)
        } else {
            onPreview(null)
        }
    }
    // 切级首焦：等新一级列表完成首帧布局后，把焦点放到当前高亮行。
    LaunchedEffect(stage) {
        withFrameNanos { }
        var attempt = 0
        while (attempt <= 2) {
            val ok = if (stage == 0 && groupRows.isNotEmpty()) {
                groupListState.scrollToItem(focusedGroupIndex.coerceIn(0, groupRows.lastIndex))
                runCatching { groupInitialFocus.requestFocus() }.getOrDefault(false)
            } else if (stage == 1 && groupChannels.isNotEmpty()) {
                channelListState.scrollToItem(focusedChannelIndex.coerceIn(0, groupChannels.lastIndex))
                runCatching { channelInitialFocus.requestFocus() }.getOrDefault(false)
            } else {
                true
            }
            if (ok) break
            withFrameNanos { }
            attempt++
        }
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
                    // v1.0.66：点击遮罩与返回键同层级——L2 先回 L1，L1 才关闭浮层。
                    onInteraction()
                    if (stage == 1) {
                        onStageChange(0)
                        onPreview(null)
                    } else {
                        onClose()
                    }
                },
        )
        // DIYP 双栏结构：左侧频道列表 + 右侧当前频道节目单（节目指南）。
        // focusGroup 把方向键焦点遍历约束在面板内：分类行/频道行本身可聚焦，
        // 方向键在行间按视觉顺序移动，边界处焦点不逃逸到背景播放器。
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .background(LiveTvPanelBg)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .focusGroup(),
        ) {
            // ── 左栏：频道列表 ────────────────────────────────────────────
            Column(
                modifier = Modifier
                    .width(267.dp)
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
            // ── 标题行（两级：L1 分类 / L2 频道）────────────────────────
            val l2Title = if (focusedGroupIndex == 0) "全部" else groups.getOrNull(focusedGroupIndex - 1) ?: "全部"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (stage == 0) "分类" else "频道 · $l2Title",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (stage == 0) "返回键收起" else "返回键回分类",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Spacer(Modifier.height(8.dp))

            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
            // ── L1/L2 列表：行高 44dp（L2 用「立即滚动」，快速按键不卡顿）──
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (stage == 0) {
                    // L1：分类行（"全部" + 各分组），确认展开该分类下的频道。
                    LazyColumn(
                        state = groupListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(groupRows) { indexInGroups, row ->
                            LiveOverlayGroupRow(
                                title = row.first,
                                count = row.second,
                                isFocused = focusedGroupIndex == indexInGroups,
                                onClick = {
                                    // 触屏点击可能发生在焦点同步重组之前，捕获的 groupChannels
                                    // 可能仍是上一个分类的列表——这里按行下标直接计算目标分类频道，
                                    // 保证「确认展开」永远展开被点中的那一行。
                                    val g = if (indexInGroups == 0) null else groups.getOrNull(indexInGroups - 1)
                                    val target = channels.withIndex().filter {
                                        g == null || it.value.groupName == g
                                    }
                                    val playing = channels.getOrNull(state.liveChannelIndex)
                                    val startIdx = target.indexOfFirst { it.value === playing }
                                    focusedGroupIndex = indexInGroups
                                    onStageChange(1)
                                    focusedChannelIndex = if (startIdx >= 0) startIdx else 0
                                    onInteraction()
                                },
                                onFocused = {
                                    focusedGroupIndex = indexInGroups
                                    // 方向键浏览也计入「交互」：否则 6s 自动收起计时器只认
                                    // 点击，遥控浏览列表超过 6 秒浮层会被突然关闭、焦点被
                                    // 抽回播放器（PB-3，v1.0.69 行级真实焦点后必现）。
                                    onInteraction()
                                },
                                // 切级首焦锚点：LaunchedEffect(stage) 会请求该行聚焦。
                                modifier = if (indexInGroups == focusedGroupIndex) {
                                    Modifier.focusRequester(groupInitialFocus)
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }
                } else if (groupChannels.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("📺", style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.25f))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "该分类暂无频道",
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
                        // S3-19：key 用频道号（频道稳定 id）而非列表下标，EPG 静默替换时不跳动。
                        itemsIndexed(groupChannels, key = { _, entry -> entry.value.number }) { indexInList, entry ->
                            val channel = entry.value
                            LiveOverlayChannelRow(
                                channel = channel,
                                isFocused = indexInList == focusedChannelIndex,
                                isPlaying = entry.index == state.liveChannelIndex,
                                isFavorite = actions.isLiveFavorite(channel),
                                // S3-19：节目单过期时节目名带「~」角标（仍在渲染缓存旧数据）。
                                // 标题优先取页面按分钟批量预计算的结果，卡片/行组合阶段 O(1)。
                                nowTitle = if (nowTitles.containsKey(channel.number)) {
                                    nowTitles[channel.number]?.let { if (stale) "$it~" else it }
                                } else {
                                    actions.liveEpgNow(channel)?.title?.let { title ->
                                        if (stale) "$title~" else title
                                    }
                                },
                                // EPG 有无角标：能查到该频道节目列表（非空）即视为有节目单。
                                hasEpg = !state.liveEpgByChannel[channel.tvgId].isNullOrEmpty() ||
                                    !state.liveEpgByChannel[channel.name].isNullOrEmpty(),
                                onClick = { onChannelPicked(entry.index) },
                                onFocused = {
                                    focusedChannelIndex = indexInList
                                    // 同上：频道行焦点移动续期 6s 自动收起计时器（PB-3）。
                                    onInteraction()
                                },
                                // 切级首焦锚点：LaunchedEffect(stage) 会请求该行聚焦。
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
            // ── 底部快捷键提示（随 L1/L2 变化）──────────────────────────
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
                if (stage == 0) {
                    LiveKeyHint("▲▼", "选分类")
                    LiveKeyHint("确认", "展开")
                    LiveKeyHint("返回", "关闭")
                } else {
                    LiveKeyHint("▲▼", "选频道")
                    LiveKeyHint("确认", "播放")
                    LiveKeyHint("返回", "回分类")
                }
            }
            } // 左栏 Column 结束
            // ── 右栏：节目单。L1（选分类）显示提示；L2 只显示聚焦频道一行（v1.0.64 降卡顿）──
            if (stage == 0) {
                Column(
                    modifier = Modifier
                        .width(520.dp)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.04f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("🗂", style = MaterialTheme.typography.headlineMedium, color = Color.White.copy(alpha = 0.3f))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "先用 ▲▼ 选一级分类，\n按「确认」展开该分类的频道",
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                // v1.0.69：修复崩溃——L2 期间频道列表刷新为空（或该分类消失）时
                // lastIndex=-1，coerceIn(0, -1) 会抛 IllegalArgumentException；空列表时直接给空节目单。
                val focusedEntry = if (groupChannels.isNotEmpty()) {
                    groupChannels.getOrNull(focusedChannelIndex.coerceIn(0, groupChannels.lastIndex))
                } else {
                    null
                }
                LiveEpgGuideGrid(
                    channels = if (focusedEntry != null) listOf(focusedEntry) else emptyList(),
                    focusedIndex = 0,
                    liveEpgPrograms = actions::liveEpgPrograms,
                    stale = actions.liveEpgStale(),
                )
            }
        }
    }
}

/** 每小时横向网格宽度（dp）。节目条宽度按节目时长占整点的比例换算。 */
private const val EPG_GUIDE_HOUR_DP = 140

/** 节目条高度（dp）。 */
private const val EPG_GUIDE_ROW_DP = 44

/**
 * 时间轴固定窗口：当前小时前一小时起，共 8 小时。
 * 老实现按「首个节目 ~ 末个节目」展开，源里带几天节目时会一次生成上千个刻度/节目条，
 * 是频道菜单打开卡顿的主要来源。窗口固定后组合成本恒定，横向滚动仍可查看窗口内节目。
 */
private const val EPG_GUIDE_WINDOW_HOURS = 8

/** 单频道最多渲染的节目条数，防止异常源里密集短节目拖慢重组。 */
private const val EPG_GUIDE_MAX_PROGRAMS = 32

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
 * 时间轴窗口固定为「前一小时 ~ 后七小时」，与 EPG 源覆盖范围无关；节目条宽度按
 * 窗口内时长占比换算，左右可横向滚动，上下切换频道（由左栏驱动）。窗口固定后
 * 长时段 EPG 不会一次生成大量刻度与节目条，菜单打开速度稳定。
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
    // 固定窗口：前一小时 ~ 后七小时（共 8 小时）。无论 EPG 源覆盖多久，渲染成本恒定。
    val axisStart = floorHour(nowMs - 3_600_000L)
    val axisEnd = axisStart + EPG_GUIDE_WINDOW_HOURS * 3_600_000L
    val spanMs = axisEnd - axisStart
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
                        // 只渲染落在固定窗口内的节目条，并按上限截断。
                        val programs = liveEpgPrograms(entry.value)
                            .filter { it.stopMs > axisStart && it.startMs < axisEnd }
                            .take(EPG_GUIDE_MAX_PROGRAMS)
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
                                val segEnd = p.stopMs.coerceAtMost(axisEnd)
                                val gapMs = (segStart - cursor).coerceAtLeast(0L)
                                Spacer(Modifier.width((gapMs / 3_600_000.0f * EPG_GUIDE_HOUR_DP).dp))
                                val w = ((segEnd - segStart) / 3_600_000.0f * EPG_GUIDE_HOUR_DP)
                                    .coerceAtLeast(12f)
                                    .coerceAtMost(totalWidthDp.value)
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
                                cursor = segEnd.coerceAtLeast(cursor)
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

/**
 * 浮层频道行（44dp）：焦点行左侧 3dp 红竖条 + 红 0.12 底 + 放大 1.02；
 * 当前播放行红 0.05 底 + 频道名加粗。
 *
 * v1.0.69：行本身 focusable + clickable——遥控方向键真实落在行上、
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
            // 焦点态叠加 2dp 亮边：深色面板上仅靠 12%→20% 红底 + 竖条仍偏弱，
            // 焦点态用 2dp 亮边（FocusRing 描边），遥控滑动更易跟住。
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) TvColors.FocusRing else Color.Transparent,
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = rowLabel }
            // 切级首焦锚点（focusRequester）必须先于 .focusable() 附着：放在 focusable
            // 之后时该 requester 不指向任何焦点节点，LaunchedEffect(stage) 的
            // requestFocus() 会抛 "FocusRequester is not initialized" 并被 runCatching
            // 吞掉，浮层/L2 首焦从不生效（v1.0.69 回归修复）。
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

/** L1 分类行（两级面板第一级）：分类名 + 频道数；焦点态高亮并提示「▶ 展开」。
 *  v1.0.69：行本身 focusable + clickable——此前分类行既不可聚焦也不可点，
 *  触屏/鼠标无法直接点选分类；现在遥控确认与触屏点击都走 [onClick]。 */
@Composable
private fun LiveOverlayGroupRow(
    title: String,
    count: Int,
    isFocused: Boolean,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (isFocused) LiveTvFocusBg else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (isFocused) LiveTvAccent else Color.Transparent,
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            // 切级首焦锚点（focusRequester）必须先于 .focusable() 附着，理由同
            // LiveOverlayChannelRow：放在 focusable 之后时首焦 requestFocus 永远失败。
            .then(modifier)
            .focusable()
            .onFocusChanged { if (it.isFocused) onFocused() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "$count 个",
            color = Color.White.copy(alpha = 0.45f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (isFocused) "▶" else "·",
            color = if (isFocused) LiveTvAccent else Color.White.copy(alpha = 0.3f),
            style = MaterialTheme.typography.titleSmall,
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
                ControlButton("复制 URL", onCopyUrl)
                ControlButton("查看 URL", onViewUrl)
                ControlButton("重新测速", { actions.testLiveChannelLines() })
                ControlButton("关闭", onClose)
            }
        }
    }
}
