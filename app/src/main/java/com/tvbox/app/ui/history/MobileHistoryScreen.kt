package com.tvbox.app.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvbox.app.domain.FollowEntry
import com.tvbox.app.domain.FollowState
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.ui.TvBoxUiState
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.TvScreen
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.components.MobileSortMenuButton
import com.tvbox.app.ui.components.PosterImage
import com.tvbox.app.ui.components.PosterKind
import com.tvbox.app.ui.history.component.HistoryCardRow
import com.tvbox.app.ui.history.component.SectionHeader
import com.tvbox.app.ui.components.TvA11y
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.MobileDimens
import com.tvbox.app.ui.theme.TvColors
import kotlinx.coroutines.launch

/**
 * 手机模式「历史」Tab：针对竖屏触屏重新设计，不再复用电视端的网格 + 焦点体系。
 *
 * - 列表式单列布局：一行一条记录，信息密度与触控目标更适合手机；
 * - 按「今天 / 昨天 / 日期」分组，快速定位最近观看；
 * - 每条右侧提供删除按钮，支持单条清理，不必为了删一条而清空全部；
 * - 顶部不显示任何说明性提示，标题与「清空」按钮共用一行，节省竖屏空间；
 * - 空态动作用 [TvBoxViewModel.openHome] 跳转首页（历史是底部 Tab，没有"返回上一页"语义）。
 */
@Composable
internal fun MobileHistoryScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val scope = rememberCoroutineScope()
    val mobileType = LocalMobileTypography.current
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<WatchHistoryItem?>(null) }
    // #309：长按条目进入多选模式，选中项用稳定标识（apiLineId:movieId:episodeIndex）记录。
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    // #311：apiLineId 不在全部已导入源（allSourceLines）中的历史条目即「失效源记录」；
    // 不能用当前订阅/未屏蔽的 apiLines，否则切订阅或临时屏蔽源会误删仍存在源的历史。
    val staleItems = remember(state.historyItems, state.allSourceLines, state.apiLines) {
        val validLines = state.allSourceLines.ifEmpty { state.apiLines }
        if (validLines.isEmpty()) {
            emptyList()
        } else {
            val validIds = validLines.map { it.id }.toSet()
            state.historyItems.filter { it.apiLineId !in validIds }
        }
    }
    var confirmCleanStale by remember { mutableStateOf(false) }
    // #317：最近观看 / 添加时间排序切换（纯本地排序，不改动历史数据）。
    var sortMode by rememberSaveable { mutableStateOf(HistorySortMode.RECENT) }
    // #308：历史搜索——按片名 / 来源 / 分类本地过滤，不改动历史数据本身。
    var historyQuery by rememberSaveable { mutableStateOf("") }
    val normalizedHistoryQuery = historyQuery.trim()
    // 「仅看更新」Chip：只保留有新集提示（newEpisodeHint != null）的记录。
    var onlyUpdates by rememberSaveable { mutableStateOf(false) }
    // 收藏合并进历史页：顶部「全部 / ★收藏 / 观看历史」三档筛选。
    var contentFilter by rememberSaveable { mutableStateOf(HistoryContentFilter.ALL) }
    var showMoreMenu by remember { mutableStateOf(false) }
    // 收藏条目键集合（apiLineId:movieId）：观看记录命中即在状态行加金色 ★ 收藏标识。
    val favoritedMediaKeys = remember(state.followEntries) {
        state.followEntries.map { it.mediaKey }.toSet()
    }
    // 收藏条目按搜索词过滤（片名快照，大小写不敏感）：★收藏档与「全部」置顶收藏节共用，
    // 修复收藏较多时搜索框无法定位收藏条目的缺口（清单 P2-2）。
    val filteredFollowEntries = remember(state.followEntries, normalizedHistoryQuery) {
        if (normalizedHistoryQuery.isBlank()) {
            state.followEntries
        } else {
            val needle = normalizedHistoryQuery
            state.followEntries.filter { it.title.contains(needle, ignoreCase = true) }
        }
    }
    // 「全部」视图置顶收藏节：只放没有观看记录的收藏（有记录的已在历史列表带标识），避免同片两条。
    val favoritedOnlyEntries = remember(filteredFollowEntries, state.historyItems) {
        val watchedKeys = state.historyItems.map { "${it.apiLineId}:${it.movieId}" }.toSet()
        filteredFollowEntries.filter { it.mediaKey !in watchedKeys }
    }
    val filteredHistoryItems = remember(state.historyItems, normalizedHistoryQuery, onlyUpdates) {
        val queried = if (normalizedHistoryQuery.isBlank()) {
            state.historyItems
        } else {
            val needle = normalizedHistoryQuery
            state.historyItems.filter { item ->
                val finished = item.durationMs > 0L && item.positionMs.toDouble() / item.durationMs >= 0.95
                val hasUpdate = item.newEpisodeHint != null
                val isLive = item.typeName.contains("直播", ignoreCase = true) ||
                    item.sourceName.contains("直播", ignoreCase = true)
                when {
                    needle == "已看完" -> finished
                    needle == "有更新" -> hasUpdate
                    needle == "直播" -> isLive
                    else -> item.movieName.contains(needle, ignoreCase = true) ||
                        item.sourceName.contains(needle, ignoreCase = true) ||
                        item.typeName.contains(needle, ignoreCase = true)
                }
            }
        }
        if (onlyUpdates) queried.filter { it.newEpisodeHint != null } else queried
    }
    // #317：旧数据 addedAtEpochMs=0，回退到 updatedAtEpochMs 参与排序。
    val sortedHistoryItems = remember(filteredHistoryItems, sortMode) {
        when (sortMode) {
            HistorySortMode.RECENT -> filteredHistoryItems.sortedByDescending { it.updatedAtEpochMs }
            HistorySortMode.ADDED -> filteredHistoryItems.sortedByDescending {
                it.addedAtEpochMs.takeIf { ts -> ts > 0L } ?: it.updatedAtEpochMs
            }
        }
    }
    val selectedItems = remember(state.historyItems, selectedKeys) {
        state.historyItems.filter { historyItemKey(it) in selectedKeys }
    }
    // 分组数据上移到列表外计算：Header 作为 LazyColumn 的第一个 item，与分组共用同一次重组结果。
    val dayStartMs = startOfDayMs(System.currentTimeMillis())
    val sections = remember(sortedHistoryItems, dayStartMs, sortMode) {
        if (sortMode == HistorySortMode.ADDED) {
            listOf(HistorySection("按添加时间", sortedHistoryItems))
        } else {
            buildHistorySections(sortedHistoryItems, dayStartMs)
        }
    }
    // 「全部」视图下收藏节（1 个分组头 + N 条）排在历史分组之前，跳未读下标要把它算进 item 偏移。
    val favoritesPreludeCount = if (contentFilter == HistoryContentFilter.ALL && favoritedOnlyEntries.isNotEmpty()) {
        1 + favoritedOnlyEntries.size
    } else {
        0
    }

    // ---- 新增：封面装饰与脉冲 gate ----
    val newCount = filteredHistoryItems.count { it.newEpisodeHint != null }
    // 当前筛选/搜索范围内已没有更新时自动退出「有更新」筛选，避免列表空白且 chip 无法取消。
    LaunchedEffect(newCount) {
        if (newCount == 0 && onlyUpdates) onlyUpdates = false
    }
    val pulseEnabled = remember(newCount) { newCount in 1..3 }
    val decorCache = remember(filteredHistoryItems, pulseEnabled) {
        filteredHistoryItems.associateWith { it.toCoverDecor(pulseEnabled) }
    }
    // PD-8：基准列表必须是渲染顺序（sortedHistoryItems）——分组 sections 即由它展开，
    // 用未排序的 filteredHistoryItems 求下标会跳错条目。
    val firstNewIndex = remember(sortedHistoryItems) { sortedHistoryItems.firstNewIndex() }
    // PD-8：把「列表内下标」换算成 LazyColumn 真实 item 下标——沉浸式 Header 占 1 个 item，
    // 每个分组头再占 1 个 item；直接用列表下标会少滚若干条，为 0 时甚至滚回顶部。
    // 「全部」视图的收藏节排在历史之前，需计入 favoritesPreludeCount。
    val firstNewListItemIndex = remember(sections, firstNewIndex, favoritesPreludeCount) {
        if (firstNewIndex < 0) -1 else run {
            var consumed = 0
            var offset = 1 + favoritesPreludeCount // 顶部沉浸式 Header + 收藏节（若有）
            var target = -1
            for (section in sections) {
                if (firstNewIndex < consumed + section.items.size) {
                    target = offset + 1 + (firstNewIndex - consumed) // +1：分组头 item
                    break
                }
                consumed += section.items.size
                offset += section.items.size + 1
            }
            target
        }
    }

    fun toggleSelection(item: WatchHistoryItem) {
        val key = historyItemKey(item)
        selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
    }

    fun exitMultiSelect() {
        multiSelectMode = false
        selectedKeys = emptySet()
    }

    BackHandler(enabled = multiSelectMode) { exitMultiSelect() }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空历史") },
            text = { Text("将清除 ${state.historyItems.size} 条记录，源与 UA 不受影响。") },
            confirmButton = {
                Button(onClick = {
                    confirmClear = false
                    actions.clearHistory()
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除记录") },
            text = { Text("删除「${item.movieName}」的观看记录？") },
            confirmButton = {
                Button(onClick = {
                    pendingDelete = null
                    actions.removeHistoryItem(item)
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
    // #309：批量删除确认。保持上面的单条删除 Dialog 不变。
    if (confirmBatchDelete) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text("批量删除") },
            text = { Text("删除选中的 ${selectedItems.size} 条观看记录？") },
            confirmButton = {
                Button(onClick = {
                    confirmBatchDelete = false
                    actions.removeHistoryItems(selectedItems)
                    exitMultiSelect()
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) { Text("取消") }
            },
        )
    }
    // #311：失效源清理确认。
    if (confirmCleanStale) {
        AlertDialog(
            onDismissRequest = { confirmCleanStale = false },
            title = { Text("清理失效源记录") },
            text = { Text("删除 ${staleItems.size} 条引用已删除源的观看记录？") },
            confirmButton = {
                Button(onClick = {
                    confirmCleanStale = false
                    actions.removeStaleHistoryItems()
                }) { Text("清理") }
            },
            dismissButton = {
                TextButton(onClick = { confirmCleanStale = false }) { Text("取消") }
            },
        )
    }

    val listState = rememberLazyListState()
    var showJumpBtn by remember { mutableStateOf(firstNewIndex >= 0) }
    LaunchedEffect(firstNewIndex, contentFilter) {
        // ★收藏筛选下不显示历史条目的跳未读钮。
        showJumpBtn = contentFilter != HistoryContentFilter.FAVORITES && firstNewIndex >= 0
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            // 修复顶部遮挡：仅使用 statusBars 吸收顶部状态栏 inset（不使用 systemBars，
            // 因为手机版底部已有 MobileNavigationBar 自行处理导航栏空间，再加 systemBars
            // 底部 padding 会压缩内容导致搜索框以上的区域被挤出视口）。
            .windowInsetsPadding(WindowInsets.statusBars),
        color = TvColors.Background,
    ) {
        if (state.historyItems.isEmpty() && state.followEntries.isEmpty()) {
            PullToRefreshBox(
                isRefreshing = state.historyUpdateChecking,
                onRefresh = { actions.refreshHistory() },
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                ) {
                    Text(
                        text = "历史",
                        style = mobileType.pageTitle,
                        color = TvColors.TextPrimary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Text(
                        text = "观看记录与收藏",
                        style = mobileType.secondary,
                        color = TvColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(modifier = Modifier.padding(top = 8.dp)) {
                        HistoryChip(label = "离线缓存", onClick = { actions.openDownloads() })
                    }
                    EmptyState(
                        title = "还没有观看记录和收藏",
                        subtitle = "观看影片会记录进度，详情页点「收藏 / 追更」也会集中在这里",
                        actionLabel = "去豆瓣热播",
                        // PD-7：此前 onAction=null 使 EmptyState 判定无动作、按钮永不渲染；
                        // 补上真实动作——切首页 Feed 到豆瓣热播并回到首页 Tab。
                        onAction = {
                            actions.selectDoubanHot()
                            actions.openHome()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = state.historyUpdateChecking,
                onRefresh = { actions.refreshHistory() },
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        // 沉浸式 Header：搜索框 + 筛选 Chip 作为第一个 item，随列表一起向上滚动。
                        // 顶部收紧：搜索框 34dp、行间距 6dp、底部留白 4dp，压缩顶部空档。
                        item(key = "history_immersive_header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                // 第一行：搜索框
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = TvColors.Surface,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, TvColors.Border),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Search,
                                            contentDescription = null,
                                            tint = TvColors.TextTertiary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(modifier = Modifier.weight(1f)) {
                                            if (historyQuery.isEmpty()) {
                                                Text(
                                                    text = "搜索剧名 / 类型 / 源名",
                                                    style = mobileType.body,
                                                    color = TvColors.TextTertiary,
                                                    maxLines = 1,
                                                )
                                            }
                                            androidx.compose.foundation.text.BasicTextField(
                                                value = historyQuery,
                                                onValueChange = { historyQuery = it },
                                                singleLine = true,
                                                textStyle = mobileType.body.copy(
                                                    color = TvColors.TextPrimary,
                                                ),
                                                cursorBrush = androidx.compose.ui.graphics.SolidColor(TvColors.Warning),
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                        when {
                                            historyQuery.isNotEmpty() -> Text(
                                                text = "✕",
                                                style = mobileType.body,
                                                color = TvColors.TextTertiary,
                                                modifier = Modifier
                                                    .semantics {
                                                        role = androidx.compose.ui.semantics.Role.Button
                                                        // M-11：清除按钮需要无障碍名称，读屏才不念成"按钮"。
                                                        contentDescription = TvA11y.clear("搜索内容")
                                                    }
                                                    .clickable { historyQuery = "" }
                                                    // M-03：原约26dp触摸目标过小，扩到 48dp。
                                                    .heightIn(min = 48.dp)
                                                    .widthIn(min = 48.dp)
                                                    .wrapContentHeight(Alignment.CenterVertically)
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                            )
                                            state.historyUpdateChecking -> CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = TvColors.Warning,
                                            )
                                        }
                                    }
                                }

                                // 第二行：筛选 / 排序 / 有更新 / 更多操作全部收进同一行，横向滚动兜底。
                                if (multiSelectMode) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        HistoryChip(
                                            label = "全选",
                                            onClick = { selectedKeys = filteredHistoryItems.map(::historyItemKey).toSet() },
                                        )
                                        HistoryChip(
                                            label = "删除(${selectedKeys.size})",
                                            danger = true,
                                            enabled = selectedItems.isNotEmpty(),
                                            onClick = { confirmBatchDelete = true },
                                        )
                                        HistoryChip(label = "取消", onClick = { exitMultiSelect() })
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        HistoryChip(label = "离线缓存", onClick = { actions.openDownloads() })
                                        HistoryContentFilter.entries.forEach { f ->
                                            HistoryChip(
                                                label = f.label,
                                                selected = contentFilter == f,
                                                onClick = { contentFilter = f },
                                            )
                                        }
                                        if (contentFilter != HistoryContentFilter.FAVORITES) {
                                            MobileSortMenuButton(
                                                currentLabel = sortMode.label,
                                                options = HistorySortMode.entries.map { it.label },
                                                selectedIndex = sortMode.ordinal,
                                                onSelect = { index -> sortMode = HistorySortMode.entries[index] },
                                            )
                                            HistoryChip(
                                                label = "↺ 有更新 $newCount",
                                                selected = onlyUpdates,
                                                accent = true,
                                                enabled = newCount > 0 || onlyUpdates,
                                                onClick = { onlyUpdates = !onlyUpdates },
                                            )
                                        }
                                        Box {
                                            IconButton(
                                                onClick = { showMoreMenu = true },
                                                modifier = Modifier.size(48.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.MoreVert,
                                                    contentDescription = "更多操作",
                                                    tint = TvColors.TextSecondary,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showMoreMenu,
                                                onDismissRequest = { showMoreMenu = false },
                                                containerColor = TvColors.SurfaceOverlay,
                                            ) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "清理失效源",
                                                            color = if (staleItems.isNotEmpty()) TvColors.TextPrimary else TvColors.TextTertiary,
                                                        )
                                                    },
                                                    enabled = staleItems.isNotEmpty(),
                                                    onClick = {
                                                        showMoreMenu = false
                                                        confirmCleanStale = true
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("清空历史", color = TvColors.Danger) },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        confirmClear = true
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        when {
                            // ★收藏筛选：只渲染收藏条目（金色标识 + 移除），不含观看记录；搜索词同步收窄。
                            contentFilter == HistoryContentFilter.FAVORITES -> {
                                if (state.followEntries.isEmpty()) {
                                    item(key = "fav_empty") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 64.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "还没有收藏",
                                                style = mobileType.sectionTitle,
                                                color = TvColors.TextPrimary,
                                            )
                                        }
                                    }
                                } else if (filteredFollowEntries.isEmpty()) {
                                    item(key = "fav_no_match") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 64.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "没有匹配「$normalizedHistoryQuery」",
                                                style = mobileType.sectionTitle,
                                                color = TvColors.TextPrimary,
                                            )
                                        }
                                    }
                                } else {
                                    item(key = "header_fav_all") {
                                        SectionHeader(
                                            label = "★ 我的收藏",
                                            count = filteredFollowEntries.size,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    items(items = filteredFollowEntries, key = { "fav_${it.mediaKey}" }) { entry ->
                                        FavoriteRowCompact(
                                            entry = entry,
                                            onClick = { openFavoriteEntry(actions, entry) },
                                            onRemove = { actions.removeFollow(entry.mediaKey) },
                                        )
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 110.dp),
                                            thickness = HistoryTokens.M.SegH,
                                            color = HistoryTokens.Divider,
                                        )
                                    }
                                }
                            }
                            else -> {
                                // 全部视图：没有观看记录的收藏单独成节置顶（有记录的已在历史列表带 ★ 标识）。
                                if (contentFilter == HistoryContentFilter.ALL && favoritedOnlyEntries.isNotEmpty()) {
                                    item(key = "header_fav_only") {
                                        SectionHeader(
                                            label = "★ 我的收藏",
                                            count = favoritedOnlyEntries.size,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    items(items = favoritedOnlyEntries, key = { "fav_${it.mediaKey}" }) { entry ->
                                        FavoriteRowCompact(
                                            entry = entry,
                                            onClick = { openFavoriteEntry(actions, entry) },
                                            onRemove = { actions.removeFollow(entry.mediaKey) },
                                        )
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 110.dp),
                                            thickness = HistoryTokens.M.SegH,
                                            color = HistoryTokens.Divider,
                                        )
                                    }
                                }
                                if (filteredHistoryItems.isEmpty()) {
                                    // 观看历史为空：有筛选词时给匹配建议；无词时（收藏已置顶展示）给引导文案。
                                    if (contentFilter == HistoryContentFilter.WATCHED || favoritedOnlyEntries.isEmpty()) {
                                        item(key = "history_no_match") {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 64.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text(
                                                        text = if (normalizedHistoryQuery.isBlank()) {
                                                            "还没有观看记录"
                                                        } else {
                                                            "没有匹配「$normalizedHistoryQuery」"
                                                        },
                                                        style = mobileType.sectionTitle,
                                                        color = TvColors.TextPrimary,
                                                    )
                                                    if (normalizedHistoryQuery.isNotBlank()) {
                                                        Spacer(modifier = Modifier.height(8.dp))
                                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            listOf("已看完", "有更新", "直播").forEach { suggest ->
                                                                Text(
                                                                    text = suggest,
                                                                    style = mobileType.secondary,
                                                                    color = TvColors.TextSecondary,
                                                                    modifier = Modifier
                                                                        // M-03：建议词原为纯 Text+clickable（约16-20dp）几乎点不中，
                                                                        // 扩到 48dp 最小触摸目标。
                                                                        .heightIn(min = 48.dp)
                                                                        .wrapContentHeight(Alignment.CenterVertically)
                                                                        .semantics {
                                                                            role = androidx.compose.ui.semantics.Role.Button
                                                                            // M-11：建议词原本只念文字不带动作语义。
                                                                            contentDescription = TvA11y.action(suggest, "按此筛选")
                                                                        }
                                                                        .clickable { historyQuery = suggest },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    sections.forEachIndexed { sectionIndex, section ->
                                        // M-06：用稳定的分组标签作 key（下标会随排序/筛选变化导致标题闪错位）。
                                        item(key = "header_${section.label}") {
                                            SectionHeader(
                                                label = section.label,
                                                count = section.items.size,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                        items(items = section.items, key = { historyItemKey(it) }) { entry ->
                                            val decor = decorCache[entry]
                                                ?: entry.toCoverDecor(pulseEnabled)

                                            HistoryCardRow(
                                                item = entry,
                                                // PD-10：把预计算的 decor 传进去复用，卡片内部不再重算
                                                // （此前 decorCache 从未被使用，且内部 remember 缺 pulseEnabled 键）。
                                                decor = decor,
                                                multiSelectMode = multiSelectMode,
                                                selected = historyItemKey(entry) in selectedKeys,
                                                // 收藏合并：该影片同时被收藏/追更 → 金色 ★ 收藏标识。
                                                favorited = "${entry.apiLineId}:${entry.movieId}" in favoritedMediaKeys,
                                                onClick = {
                                                    if (multiSelectMode) toggleSelection(entry)
                                                    else actions.resumeHistory(entry, TvScreen.History)
                                                },
                                                onLongClick = {
                                                    if (!multiSelectMode) {
                                                        multiSelectMode = true
                                                        selectedKeys = setOf(historyItemKey(entry))
                                                    } else {
                                                        toggleSelection(entry)
                                                    }
                                                },
                                                onDelete = { pendingDelete = entry },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp)),
                                            )
                                            // 扁平列表：细分隔线对齐文字列左缘（竖条2dp+海报96dp+gap12dp=110dp）
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 110.dp),
                                                thickness = HistoryTokens.M.SegH,
                                                color = HistoryTokens.Divider,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 跳未读悬浮钮
                    if (showJumpBtn && firstNewListItemIndex >= 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 16.dp, bottom = 16.dp)
                                .size(48.dp)
                                .background(
                                    Brush.linearGradient(listOf(TvColors.Accent, TvColors.AccentStrong)),
                                    shape = CircleShape,
                                )
                                .semantics {
                                    role = androidx.compose.ui.semantics.Role.Button
                                    contentDescription = "跳到 ${newCount} 部有更新的记录"
                                }
                                .clickable {
                                    scope.launch { listState.animateScrollToItem(firstNewListItemIndex) }
                                    showJumpBtn = false
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "↓ $newCount",
                                style = mobileType.caption,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// 工具函数（从 MobileHistoryScreen.kt 迁移过来，保持独立文件）
// ─────────────────────────────────────────────────────────────

internal data class HistorySection(
    val label: String,
    val items: List<WatchHistoryItem>,
)

internal enum class HistorySortMode(val label: String) {
    RECENT("最近观看"),
    ADDED("按添加时间"),
}

/**
 * 收藏合并进历史页后的内容筛选：
 * - ALL：收藏节（无观看记录的收藏）置顶 + 全部观看历史；
 * - FAVORITES：只看收藏/追更条目；
 * - WATCHED：只看观看历史（旧行为）。
 */
internal enum class HistoryContentFilter(val label: String) {
    ALL("全部"),
    FAVORITES("★收藏"),
    WATCHED("观看历史"),
}

internal fun historyItemKey(item: WatchHistoryItem): String =
    "${item.apiLineId}:${item.movieId}:${item.episodeIndex}"

/**
 * 收藏条目点击：解析 mediaKey（apiLineId:movieId）回详情页重新取源播放。
 */
private fun openFavoriteEntry(actions: TvBoxViewModel, entry: FollowEntry) {
    val movieId = entry.mediaKey.substringAfterLast(':').toIntOrNull() ?: return
    actions.openDetail(movieId, entry.mediaKey.substringBeforeLast(':'))
}

/**
 * 收藏条目行（合并进历史页）：与 [HistoryCardRow] 同构（2dp 金色竖条 + 96×136 海报），
 * 状态行显示「追更中 / ★收藏 · 已记录 N 集」用金色区分观看记录；右侧移除收藏/追更。
 */
@Composable
private fun FavoriteRowCompact(
    entry: FollowEntry,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = HistoryTokens.M.RowH)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左 2dp 金色竖条：收藏条目的视觉锚点（历史条目的「有更新」琥珀条优先级更高）。
        Box(
            modifier = Modifier
                .width(2.dp)
                .heightIn(min = HistoryTokens.M.RowH)
                .background(Brush.verticalGradient(listOf(HistoryTokens.DirtyAmber, Color.Transparent))),
        )
        var posterFailed by remember(entry.posterUrl) { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .size(HistoryTokens.M.PW, HistoryTokens.M.PH)
                .clip(RoundedCornerShape(HistoryTokens.M.Radius))
                .background(Brush.linearGradient(listOf(Color(0xFF2B5876), Color(0xFF4E4376)))),
            contentAlignment = Alignment.Center,
        ) {
            if (entry.posterUrl.isNotBlank() && !posterFailed) {
                PosterImage(
                    url = entry.posterUrl,
                    kind = PosterKind.CARD_SMALL,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    onError = { posterFailed = true },
                )
            } else {
                Text(
                    text = "无封面",
                    color = Color.White.copy(alpha = 0.72f),
                    style = mobileType.caption,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(modifier = Modifier.width(HistoryTokens.M.Gap))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = entry.title.ifBlank { "未命名影片" },
                style = mobileType.cardTitle,
                color = HistoryTokens.Title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (entry.state == FollowState.Following) {
                    "追更中 · 已记录 ${entry.latestKnownEpisode} 集"
                } else {
                    "★收藏 · 已记录 ${entry.latestKnownEpisode} 集"
                },
                style = mobileType.secondary,
                color = HistoryTokens.DirtyAmber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onRemove,
            // 触摸目标 ≥48dp，与历史行的删除按钮一致。
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "移除收藏",
                tint = HistoryTokens.IconIdle,
            )
        }
    }
}

/**
 * 历史筛选/操作 Chip：横向滑动一排里的小胶囊。
 * - [selected]：当前生效（仅排序 / 有更新筛选用）
 * - [accent]：琥珀"有更新"强调
 * - [danger]：删除类危险操作
 * - [enabled]：灰态（失效源为空 / 无选中项时）
 */
@Composable
private fun HistoryChip(
    label: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    danger: Boolean = false,
    accent: Boolean = false,
    enabled: Boolean = true,
) {
    // 按钮配色统一走主题令牌（TvColors）：选中/强调 = accent 绿；危险 = danger；
    // 普通态 = surface + 次级文字。不再使用游离于主题外的琥珀/玫红硬编码色。
    val (bg, fg) = when {
        !enabled -> TvColors.Surface to TvColors.TextTertiary
        danger   -> TvColors.Danger.copy(alpha = 0.18f) to TvColors.Danger
        accent || selected -> TvColors.Accent.copy(alpha = 0.18f) to TvColors.Accent
        else     -> TvColors.Surface to TvColors.TextSecondary
    }
    val type = LocalMobileTypography.current
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .semantics {
                if (selected) stateDescription = "已选中"
            },
        shape = RoundedCornerShape(MobileDimens.ChipRadius),
        color = bg,
        onClick = onClick,
        enabled = enabled,
    ) {
        Text(
            text = label,
            style = type.chip,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}
