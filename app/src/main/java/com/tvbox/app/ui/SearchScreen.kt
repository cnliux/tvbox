package com.tvbox.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.tvbox.app.ui.components.MediaCard
import com.tvbox.app.ui.components.DoubanHotPosterCard
import com.tvbox.app.ui.components.PosterImage
import com.tvbox.app.ui.components.PosterKind
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.SearchSourceGroup
import com.tvbox.app.domain.activeSearchProgressText
import com.tvbox.app.domain.buildSearchSourceGroups
import com.tvbox.app.domain.completedSearchProgressText
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.components.ErrorState
import com.tvbox.app.ui.components.LoadingState
import com.tvbox.app.ui.components.MoviePosterCard
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.components.tvFocusScale
import com.tvbox.app.ui.components.TvFocusableSurface
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.TvColors

private val FallbackSearchHotWords = listOf(
    "庆余年",
    "狂飙",
    "繁花",
    "与凤行",
    "追风者",
    "南来北往",
    "漫长的季节",
    "三体",
)

/**
 * 窄屏一体化搜索网格里，结果卡片之前的固定全宽 item 数（搜索框 + 结果状态区）。
 * 结果卡片存在时查询词一定非空，此时热词/近期搜索/相关搜索都不在网格里，
 * 因此这个偏移量与历史记录无关（v1.0.82 起候选区按输入状态互斥显示）。
 */
private const val SEARCH_RESULT_LEADING_ITEMS = 2

@Composable
fun SearchScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    if (state.effectiveDeviceMode == DeviceMode.Mobile) {
        MobileSearchScreen(state = state, actions = actions)
        return
    }
    val grid = rememberLazyGridState()
    val returnFocus = rememberReturnFocus()
    // 源分组折叠状态：默认全部展开；用源 id 作 key，搜索结果刷新不影响展开状态。
    var collapsedSources by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 冷启动首焦统一走带延迟+重试的请求，避免搜索框在 LazyGrid item 内晚组合导致焦点落空。
    // 返回场景（lastKey != null）原本抑制初始聚焦、期待「恢复焦点到原结果卡」；但离开本页时
    // onDispose 已把 query/results 一起清空（见下方 DisposableEffect），恢复目标不存在，
    // 方向键会悬空。此时页面等价于新进入（query 空、结果空），也回焦搜索框。
    val searchFieldFocus = rememberTvFocusRequest(
        key = Unit,
        enabled = returnFocus.lastKey == null ||
            (state.searchQuery.isBlank() && state.searchResults.isEmpty()),
        delayMs = 60L,
        retries = 3,
    )
    val resultsFocus = rememberTvFocusRequest()
    // 候选词（热门/搜索记录）区焦点：搜索结果为空时，遥控器从搜索框下键落到这里，
    // 避免 moveToResults 空转导致焦点“卡死”、遥控器无法继续操作。
    val candidatesFocus = rememberTvFocusRequest()
    // v1.0.68 修复「下键进不了结果卡」：resultsFocus.anchor 只在 returnFocus.lastKey == null
    // 时挂在第一张卡上（从详情返回后就不再挂载），request() 会静默失败，焦点卡死在输入框。
    // 依次回退：结果锚点 → 第一张卡的 ReturnFocus 请求器 → 焦点系统 moveFocus(Down)。
    val focusManager = LocalFocusManager.current
    val focusCandidates: () -> Boolean = {
        runCatching { candidatesFocus.requester.requestFocus() }.isSuccess
    }
    val moveToResults: () -> Unit = {
        when {
            // 候选区为空（如联想尚未返回、或输入态没有联想词）时锚点不存在，
            // 直接 request 会静默失败、焦点卡在输入框；退回焦点系统下移，
            // 让它落到键盘或其他可聚焦控件上。
            state.searchResults.isEmpty() ->
                if (!focusCandidates()) {
                    focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                }
            resultsFocus.request() -> Unit
            state.searchResults.firstOrNull()
                ?.let { returnFocus.request("${it.apiLineId}:${it.id}") } == true -> Unit
            else -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
        }
    }
    // 离开搜索页（点进详情/播放、切底部 Tab、按返回）时把关键词与结果一起清掉。
    // 顶部公共栏的 MobileSearchEntry 直接读 state.searchQuery，不清就会在其它页面
    // 一直挂着上一次的搜索词，下次进搜索页也还留着旧结果。
    DisposableEffect(Unit) {
        onDispose {
            // 进入详情/播放页时保留搜索词与结果，返回搜索页可恢复；真正离开搜索流程才清空。
            val screen = actions.state.value.screen
            if (screen != TvScreen.Detail && screen != TvScreen.Player) {
                actions.clearSearch()
            }
            actions.stopRemoteSearchIfBackground()
        }
    }
    var savedQuery by rememberSaveable { mutableStateOf(state.searchQuery) }
    var keyboardFocused by remember { mutableStateOf(false) }
    var fieldValue by remember { mutableStateOf(queryFieldValue(state.searchQuery)) }
    val hotWords = state.searchHotWords.ifEmpty { FallbackSearchHotWords }
    // 
    LaunchedEffect(state.searchQuery) {
        if (fieldValue.text != state.searchQuery) {
            fieldValue = queryFieldValue(state.searchQuery)
        }
        if (savedQuery != state.searchQuery) {
            returnFocus.reset()
            grid.scrollToItem(0)
            savedQuery = state.searchQuery
        }
    }
    // 源筛选切换会改变可见网格条目和下标：重置返回焦点并回到顶部，避免恢复到错误的卡片。
    LaunchedEffect(state.searchSourceFilter) {
        if (state.searchSourceFilter.isNotEmpty() || state.searchResults.isNotEmpty()) {
            returnFocus.reset()
            grid.scrollToItem(0)
        }
    }
    // #8 空列表焦点兜底：搜索无结果（非错误/加载中）时把焦点拉回搜索框，避免焦点悬空
    // 无法用方向键继续操作；错误态由 ErrorState 的重试按钮承接焦点，不抢焦点。
    LaunchedEffect(state.searchQuery, state.searchResults.isEmpty(), state.searchError, state.searchLoading, keyboardFocused) {
        if (state.searchQuery.isNotBlank() &&
            state.searchResults.isEmpty() &&
            state.searchError == null &&
            !state.searchLoading &&
            !keyboardFocused
        ) {
            searchFieldFocus.request()
        }
    }
    // 焦点恢复在 PageSurface 内按布局做下标换算：宽屏结果网格从 0 开始，
    // 窄屏一体化网格前有搜索框/状态区两个全宽 item。

    fun setQuery(text: String) {
        fieldValue = queryFieldValue(text)
        actions.updateSearchQuery(text)
    }

    fun insertKey(key: String) {
        val text = fieldValue.text
        val start = fieldValue.selection.start.coerceIn(0, text.length)
        val end = fieldValue.selection.end.coerceIn(start, text.length)
        val next = text.replaceRange(start, end, key)
        val caret = start + key.length
        fieldValue = TextFieldValue(next, TextRange(caret))
        actions.updateSearchQuery(next)
    }

    fun deleteKey() {
        val text = fieldValue.text
        val start = fieldValue.selection.start.coerceIn(0, text.length)
        val end = fieldValue.selection.end.coerceIn(start, text.length)
        val next = when {
            start != end -> text.removeRange(start, end)
            start > 0 -> text.removeRange(start - 1, start)
            else -> text
        }
        val caret = if (start != end) start else (start - 1).coerceAtLeast(0)
        fieldValue = TextFieldValue(next, TextRange(caret))
        actions.updateSearchQuery(next)
    }

    fun clearQuery() {
        fieldValue = queryFieldValue("")
        actions.updateSearchQuery("")
    }

    fun searchHotWord(word: String) {
        setQuery(word)
        actions.submitSearch()
    }

    PageSurface { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val wideLayout = maxWidth >= 860.dp
            // 窄屏一体化网格的焦点索引表；宽屏分组网格的索引在 SearchResultsPanel 内按
            // 「分组头 + 卡片」的真实网格下标计算，避免返回详情后滚到错误位置。
            val narrowSourceGroups = remember(state.searchResultsBySource, state.apiLines) {
                buildSearchSourceGroups(state.searchResultsBySource, state.apiLines)
            }
            val narrowLeadingItems = SEARCH_RESULT_LEADING_ITEMS +
                if (state.searchResults.isNotEmpty() && narrowSourceGroups.isNotEmpty()) 1 else 0
            val focusItems = remember(state.searchResults, state.searchSourceFilter, wideLayout, narrowLeadingItems) {
                if (wideLayout) {
                    emptyList()
                } else {
                    state.searchResults
                        .filter { state.searchSourceFilter.isEmpty() || it.apiLineId == state.searchSourceFilter }
                        .mapIndexed { index, item ->
                            "${item.apiLineId}:${item.id}" to (index + narrowLeadingItems)
                        }
                }
            }
            RestoreGridFocus(returnFocus, grid, focusItems)
            if (wideLayout) {
                Row(modifier = Modifier.fillMaxSize()) {
                    SearchControlPanel(
                        state = state,
                        fieldValue = fieldValue,
                        fieldFocus = searchFieldFocus.requester,
                        onValueChange = {
                            fieldValue = it
                            actions.updateSearchQuery(it.text)
                        },
                        onSearch = actions::submitSearch,
                        onClear = ::clearQuery,
                        onBack = actions::goBack,
                        onKey = ::insertKey,
                        onDelete = ::deleteKey,
                        onMoveToResults = moveToResults,
                        onToggleRemoteSearch = actions::toggleRemoteSearch,
                        tvMode = state.effectiveDeviceMode != com.tvbox.app.domain.DeviceMode.Mobile,
                        onKeyboardFocusChanged = { keyboardFocused = it },
                        modifier = Modifier
                            .width(356.dp)
                            .fillMaxHeight(),
                    )
                    Spacer(modifier = Modifier.width(20.dp))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .padding(vertical = 4.dp)
                            .background(TvColors.Border),
                    )
                    Spacer(modifier = Modifier.width(18.dp))
                    Column(
                        modifier = Modifier
                            .width(200.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 候选区按「输入状态」分配：空词给热门+记录（发现），有词给相关搜索（联想），
                        // 同一栏位只呈现当下有用的候选，避免历史和热词在输入时挤占视线。
                        if (state.searchQuery.isBlank()) {
                            HotSearchPanel(
                                hotWords = hotWords,
                                onSelect = ::searchHotWord,
                                onRefresh = actions::refreshSearchHotWords,
                                loading = state.searchHotWordsLoading,
                                focusRequester = candidatesFocus.requester,
                                modifier = Modifier.weight(1f),
                            )
                            // 近期搜索：放在热词下方同一栏，都是「输入前的候选词」。
                            if (state.searchHistory.isNotEmpty()) {
                                SearchHistoryPanel(
                                    history = state.searchHistory,
                                    onSelect = ::searchHotWord,
                                    onRemove = actions::removeSearchHistory,
                                    onClear = actions::clearSearchHistory,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            RelatedSearchPanel(
                                suggestions = state.searchSuggestions,
                                onSelect = ::searchHotWord,
                                focusRequester = candidatesFocus.requester,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(22.dp))
                    SearchResultsPanel(
                        state = state,
                        actions = actions,
                        grid = grid,
                        returnFocus = returnFocus,
                        resultsFocus = resultsFocus,
                        collapsedSources = collapsedSources,
                        onToggleCollapse = { sourceId ->
                            collapsedSources =
                                if (sourceId in collapsedSources) collapsedSources - sourceId
                                else collapsedSources + sourceId
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                // 一体滚动：搜索框、热门搜索与结果列表在同一个 LazyVerticalGrid 中，
                // 随用户滑动一起滚出屏幕；固定搜索框不再挤压结果区域。
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 132.dp),
                    state = grid,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    NarrowSearchGridContent(
                        state = state,
                        actions = actions,
                        fieldValue = fieldValue,
                        fieldFocus = searchFieldFocus.requester,
                        onMoveToResults = moveToResults,
                        onValueChange = { value ->
                            fieldValue = value
                            actions.updateSearchQuery(value.text)
                        },
                        onSearch = actions::submitSearch,
                        onClear = ::clearQuery,
                        onBack = actions::goBack,
                        hotWords = hotWords,
                        onSelectHotWord = ::searchHotWord,
                        grid = grid,
                        returnFocus = returnFocus,
                        resultsFocus = resultsFocus,
                        candidatesFocus = candidatesFocus.requester,
                        sourceGroups = narrowSourceGroups,
                    )
                }
            }
        }
    }
}

/**
 * 窄屏一体化搜索网格的内容：搜索框、热词、搜索记录、状态区与结果卡片。
 * 独立成函数，避免宽窄两个分支重复同一份网格 item 定义。
 * 作为 LazyGridScope 的扩展：item/itemsIndexed 只在 LazyVerticalGrid 作用域内可用。
 */
private fun androidx.compose.foundation.lazy.grid.LazyGridScope.NarrowSearchGridContent(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    fieldValue: TextFieldValue,
    fieldFocus: FocusRequester,
    onMoveToResults: () -> Unit,
    onValueChange: (TextFieldValue) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    hotWords: List<String>,
    onSelectHotWord: (String) -> Unit,
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
    returnFocus: ReturnFocus,
    resultsFocus: TvFocusRequest,
    candidatesFocus: FocusRequester,
    sourceGroups: List<SearchSourceGroup> = emptyList(),
) {
    item(key = "search-header", span = { GridItemSpan(maxLineSpan) }) {
        SearchCompactBar(
            state = state,
            fieldValue = fieldValue,
            fieldFocus = fieldFocus,
            onMoveToResults = onMoveToResults,
            onValueChange = onValueChange,
            onSearch = onSearch,
            onClear = onClear,
            onBack = onBack,
            onToggleRemoteSearch = actions::toggleRemoteSearch,
        )
    }
    if (state.searchQuery.isBlank() && state.searchResults.isEmpty() && !state.searchLoading) {
        item(key = "search-hot", span = { GridItemSpan(maxLineSpan) }) {
            HotSearchStrip(
                hotWords = hotWords,
                onSelect = onSelectHotWord,
                onRefresh = actions::refreshSearchHotWords,
                loading = state.searchHotWordsLoading,
                focusRequester = candidatesFocus,
            )
        }
        // 近期搜索：空词态下与热门搜索同屏，两条「发现型」候选区各占一条横向 chips。
        if (state.searchHistory.isNotEmpty()) {
            item(key = "search-history", span = { GridItemSpan(maxLineSpan) }) {
                SearchHistoryStrip(
                    history = state.searchHistory,
                    onSelect = onSelectHotWord,
                    onRemove = actions::removeSearchHistory,
                    onClear = actions::clearSearchHistory,
                )
            }
        }
    }
    // 相关搜索：输入过程中（尚未提交出结果）展示联想词，点选即用该词提交。
    if (state.searchQuery.isNotBlank() && state.searchSuggestions.isNotEmpty() && state.searchResults.isEmpty()) {
        item(key = "search-related", span = { GridItemSpan(maxLineSpan) }) {
            RelatedSearchStrip(
                suggestions = state.searchSuggestions,
                onSelect = onSelectHotWord,
            )
        }
    }
    item(key = "search-status", span = { GridItemSpan(maxLineSpan) }) {
        SearchResultsHeader(state = state)
    }
    if (state.searchResults.isNotEmpty() && sourceGroups.isNotEmpty()) {
        item(key = "search-source-filter", span = { GridItemSpan(maxLineSpan) }) {
            SourceFilterBar(
                groups = sourceGroups,
                selectedId = state.searchSourceFilter,
                totalCount = state.searchResultsBySource.values.sumOf { it.size },
                onSelect = actions::setSearchSourceFilter,
            )
        }
    }
    val visibleResults = if (state.searchSourceFilter.isEmpty()) {
        state.searchResults
    } else {
        state.searchResults.filter { it.apiLineId == state.searchSourceFilter }
    }
    when {
        state.searchLoading && state.searchResults.isEmpty() -> {
            item(key = "search-loading", span = { GridItemSpan(maxLineSpan) }) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LoadingState(text = "正在搜索多个影视来源")
                }
            }
        }

        state.searchError != null && state.searchResults.isEmpty() -> {
            item(key = "search-error", span = { GridItemSpan(maxLineSpan) }) {
                ErrorState(
                    message = state.searchError,
                    onRetry = onSearch,
                )
            }
        }

        state.searchResults.isEmpty() -> {
            item(key = "search-empty", span = { GridItemSpan(maxLineSpan) }) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (state.searchRelatedContent.isNotEmpty()) {
                        RelatedContentStrip(
                            items = state.searchRelatedContent,
                            resolvingId = state.resolvingDoubanHotId,
                            onClick = actions::openDoubanHotDetail,
                        )
                    }
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        SearchEmptyState(query = state.searchQuery)
                    }
                }
            }
        }

        visibleResults.isEmpty() -> {
            item(key = "search-source-empty", span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    title = "该来源没有匹配结果",
                    subtitle = "可以切换到其他来源或查看全部结果",
                    actionLabel = "查看全部来源",
                    onAction = { actions.setSearchSourceFilter("") },
                )
            }
        }

        else -> {
            itemsIndexed(
                items = visibleResults,
                key = { _, movie -> "result-${movie.apiLineId}-${movie.id}" },
            ) { index, movie ->
                SearchResultCard(
                    movie = movie,
                    onClick = {
                        returnFocus.mark("${movie.apiLineId}:${movie.id}", index)
                        actions.openDetail(movie.id, movie.apiLineId)
                    },
                    modifier = returnFocus
                        .modifier("${movie.apiLineId}:${movie.id}", index)
                        .then(
                            if (index == 0 && returnFocus.lastKey == null) {
                                resultsFocus.anchor
                            } else {
                                Modifier
                            },
                        ),
                    showSourceBadge = state.searchSourceFilter.isEmpty(),
                )
            }
        }
    }
}

@Composable
private fun SearchControlPanel(
    state: TvBoxUiState,
    fieldValue: TextFieldValue,
    fieldFocus: FocusRequester,
    onValueChange: (TextFieldValue) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onKey: (String) -> Unit,
    onDelete: () -> Unit,
    onMoveToResults: () -> Unit,
    onToggleRemoteSearch: () -> Unit,
    tvMode: Boolean,
    onKeyboardFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val softwareKeyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "搜索",
            style = MaterialTheme.typography.headlineMedium,
        )
        OutlinedTextField(
            value = fieldValue,
            // TV 模式只读：只读输入框聚焦/点击都不唤起系统 IME，彻底杜绝软键盘弹出；
            // 遥控器一律走下方 SearchKeyboard。手机端保持可编辑、用系统软键盘。
            onValueChange = onValueChange,
            readOnly = tvMode,
            // #22/#7 TV 模式屏蔽软键盘：遥控器走下方 SearchKeyboard 输入，聚焦输入框不弹 IME，
            // 避免软键盘抢焦点与遥控器冲突；手机端保留系统软键盘。
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocus)
                .onFocusChanged { focusState ->
                    if (tvMode && focusState.isFocused) {
                        runCatching { softwareKeyboardController?.hide() }
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            // 单行搜索框里的"下键"没有光标移动意义：直接进入结果卡片列表，
                            // 避免遥控器焦点被 TextField 吞掉后在输入框里"卡死"。
                            Key.DirectionDown -> {
                                onMoveToResults()
                                true
                            }
                            // 左右键在只读框里没有移动光标的对象，吃掉避免焦点逃到左侧"选择源"等相邻控件。
                            Key.DirectionLeft, Key.DirectionRight -> tvMode
                            else -> false
                        }
                    } else {
                        false
                    }
                },
            singleLine = true,
            label = { Text("影片名称") },
            shape = RoundedCornerShape(16.dp),
            colors = searchFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchActionButton(
                text = if (state.searchLoading) "搜索中" else "搜索",
                onClick = onSearch,
                enabled = !state.searchLoading,
                modifier = Modifier.weight(1.1f),
            )
            SearchActionButton(
                text = if (state.remoteManageServerUrl != null && !state.remoteManageDialogVisible) {
                    "关闭远程"
                } else {
                    "远程搜索"
                },
                onClick = onToggleRemoteSearch,
                modifier = Modifier.weight(1f),
            )
            SearchActionButton(
                text = "清空",
                onClick = onClear,
                modifier = Modifier.weight(1f),
            )
            SearchActionButton(
                text = "返回",
                onClick = onBack,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        // 候选词（近期搜索 / 热门搜索 / 相关搜索）统一由中栏承载，左栏只留输入与遥控键盘：
        // 同一份候选在两栏各画一遍既浪费 164dp 宽度，也让遥控器上下键在两处重复命中。
        Text(
            text = "遥控器键盘",
            style = MaterialTheme.typography.labelMedium,
            color = TvColors.TextSecondary,
        )
        SearchKeyboard(
            onKey = onKey,
            onDelete = onDelete,
            onClear = onClear,
            onKeyboardFocusChanged = onKeyboardFocusChanged,
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = "支持中文、拼音首字母（如 bz→宝珠、xclf）和遥控器输入；候选词在中间栏选择。",
            style = MaterialTheme.typography.bodySmall,
            color = TvColors.TextTertiary,
        )
    }
}

@Composable
private fun SearchCompactBar(
    state: TvBoxUiState,
    fieldValue: TextFieldValue,
    fieldFocus: FocusRequester,
    onMoveToResults: () -> Unit,
    onValueChange: (TextFieldValue) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onToggleRemoteSearch: () -> Unit,
) {
    val tvMode = state.effectiveDeviceMode != DeviceMode.Mobile
    val softwareKeyboardController =
        androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "搜索",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = fieldValue,
                onValueChange = onValueChange,
                readOnly = tvMode,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(fieldFocus)
                    .onFocusChanged { focusState ->
                        if (tvMode && focusState.isFocused) {
                            runCatching { softwareKeyboardController?.hide() }
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionDown -> {
                                    onMoveToResults()
                                    true
                                }
                                Key.DirectionLeft, Key.DirectionRight -> tvMode
                                else -> false
                            }
                        } else {
                            false
                        }
                    },
                singleLine = true,
                label = { Text("影片名称") },
                shape = RoundedCornerShape(16.dp),
                colors = searchFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
            SearchActionButton(
                text = if (state.searchLoading) "搜索中" else "搜索",
                onClick = onSearch,
                enabled = !state.searchLoading,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchActionButton(text = "清空", onClick = onClear, modifier = Modifier.weight(1f))
            SearchActionButton(
                text = if (state.remoteManageServerUrl != null && !state.remoteManageDialogVisible) {
                    "关闭远程"
                } else {
                    "远程搜索"
                },
                onClick = onToggleRemoteSearch,
                modifier = Modifier.weight(1f),
            )
            SearchActionButton(text = "返回", onClick = onBack, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun searchFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = TvColors.Surface,
    unfocusedContainerColor = TvColors.Surface,
    focusedTextColor = TvColors.TextPrimary,
    unfocusedTextColor = TvColors.TextPrimary,
    focusedBorderColor = TvColors.Accent,
    unfocusedBorderColor = TvColors.Border,
    cursorColor = TvColors.Accent,
)

@Composable
private fun HotSearchPanel(
    hotWords: List<String>,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
    loading: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "热门搜索",
                style = MaterialTheme.typography.titleMedium,
                color = TvColors.Warning,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (loading) "刷新中…" else "换一批",
                style = MaterialTheme.typography.labelMedium,
                color = if (loading) TvColors.TextTertiary else TvColors.Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(TvColors.SurfaceRaised)
                    .heightIn(min = 48.dp)
                    .focusable()
                    .tvFocusScale(shape = RoundedCornerShape(50))
                    .clickable(role = Role.Button, enabled = !loading, onClick = onRefresh)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        if (hotWords.isEmpty()) {
            Text(
                text = if (loading) "正在获取热门搜索…" else "暂无热门搜索",
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.TextTertiary,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                items(hotWords, key = { it }) { word ->
                    HotSearchWord(
                        word = word,
                        onClick = { onSelect(word) },
                        // 首个热词承接「无结果时按下键」的焦点兜底，遥控器不会在搜索框里卡死。
                        modifier = if (focusRequester != null && hotWords.firstOrNull() == word) {
                            Modifier
                                .fillMaxWidth()
                                .then(Modifier.focusRequester(focusRequester))
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HotSearchStrip(
    hotWords: List<String>,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
    loading: Boolean,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "热门搜索",
                style = MaterialTheme.typography.titleSmall,
                color = TvColors.Warning,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (loading) "刷新中…" else "换一批",
                style = MaterialTheme.typography.labelMedium,
                color = if (loading) TvColors.TextTertiary else TvColors.Accent,
                modifier = Modifier
                    .tvFocusScale(shape = RoundedCornerShape(50))
                    .clip(RoundedCornerShape(50))
                    .background(TvColors.SurfaceRaised)
                    .heightIn(min = 48.dp)
                    .focusable()
                    .clickable(role = Role.Button, enabled = !loading, onClick = onRefresh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(hotWords, key = { it }) { word ->
                HotSearchWord(
                    word = word,
                    onClick = { onSelect(word) },
                    modifier = if (focusRequester != null && hotWords.firstOrNull() == word) {
                        Modifier.then(Modifier.focusRequester(focusRequester))
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

/** TV 宽屏右侧候选栏的「相关搜索」面板：输入过程中展示联想词，点选即搜。 */
@Composable
private fun RelatedSearchPanel(
    suggestions: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "相关搜索",
            style = MaterialTheme.typography.titleMedium,
            color = TvColors.Accent,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        if (suggestions.isEmpty()) {
            Text(
                text = "输入关键词后显示相关片名",
                style = MaterialTheme.typography.bodySmall,
                color = TvColors.TextTertiary,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                items(suggestions, key = { "related-$it" }) { word ->
                    HotSearchWord(
                        word = word,
                        onClick = { onSelect(word) },
                        labelPrefix = "相关搜索",
                        modifier = if (focusRequester != null && suggestions.firstOrNull() == word) {
                            Modifier
                                .fillMaxWidth()
                                .then(Modifier.focusRequester(focusRequester))
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    )
                }
            }
        }
    }
}

/** TV 宽屏左侧栏的搜索记录面板：竖向列表，单条右侧删除 + 顶部一键清空。 */
@Composable
private fun SearchHistoryPanel(
    history: List<String>,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "近期搜索",
                style = MaterialTheme.typography.titleMedium,
                color = TvColors.Accent,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "清空",
                style = MaterialTheme.typography.labelMedium,
                color = TvColors.TextTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .heightIn(min = 48.dp)
                    .focusable()
                    .tvFocusScale(shape = RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onClear)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(history, key = { it }) { word ->
                SearchHistoryRow(
                    word = word,
                    onSelect = { onSelect(word) },
                    onRemove = { onRemove(word) },
                )
            }
        }
    }
}

/** TV 宽屏搜索记录单行：整行点击重搜，右侧 ✕ 删除单条。 */
@Composable
private fun SearchHistoryRow(
    word: String,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusScale(
                shape = shape,
                focusedBorder = TvColors.FocusRing,
            )
            .clip(shape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus },
        shape = shape,
        color = if (focused) TvColors.SurfaceRaised else TvColors.Surface,
        contentColor = if (focused) TvColors.TextPrimary else TvColors.TextSecondary,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onSelect)
                    .semantics { contentDescription = "搜索记录：$word" }
                    .focusable()
                    .padding(vertical = 4.dp),
            ) {
                Text(
                    text = word,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "✕",
                style = MaterialTheme.typography.labelMedium,
                color = TvColors.TextTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .heightIn(min = 48.dp)
                    .focusable()
                    .tvFocusScale(shape = RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onRemove)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

/** 窄屏 / 手机端搜索记录条：横向 chips，每条带 ✕ 删除，末尾「清空」。 */
@Composable
private fun SearchHistoryStrip(
    history: List<String>,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "近期搜索",
                style = MaterialTheme.typography.titleSmall,
                color = TvColors.Accent,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "清空",
                style = MaterialTheme.typography.labelMedium,
                color = TvColors.TextTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .heightIn(min = 48.dp)
                    .focusable()
                    .tvFocusScale(shape = RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onClear)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(history, key = { it }) { word ->
                SearchHistoryChip(
                    word = word,
                    onSelect = { onSelect(word) },
                    onRemove = { onRemove(word) },
                )
            }
        }
    }
}

@Composable
private fun RelatedSearchStrip(
    suggestions: List<String>,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "相关搜索",
            style = MaterialTheme.typography.titleSmall,
            color = TvColors.Accent,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(suggestions, key = { "related-$it" }) { word ->
                HotSearchWord(
                    word = word,
                    onClick = { onSelect(word) },
                )
            }
        }
    }
}

/** 搜索记录 chip：点击重搜，右侧 ✕ 删除单条。 */
@Composable
private fun SearchHistoryChip(
    word: String,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .tvFocusScale(
                shape = shape,
                focusedBorder = TvColors.FocusRing,
            )
            .clip(shape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus },
        shape = shape,
        color = if (focused) TvColors.SurfaceRaised else TvColors.Surface,
        contentColor = if (focused) TvColors.TextPrimary else TvColors.TextSecondary,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onSelect)
                    .semantics { contentDescription = "搜索记录：$word" }
                    .focusable()
                    .padding(vertical = 4.dp),
            ) {
                Text(
                    text = word,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "✕",
                style = MaterialTheme.typography.labelMedium,
                color = TvColors.TextTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .heightIn(min = 48.dp)
                    .focusable()
                    .tvFocusScale(shape = RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onRemove)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun HotSearchWord(
    word: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    labelPrefix: String = "热门搜索",
) {
    val shape = RoundedCornerShape(8.dp)
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .tvFocusScale(
                shape = shape,
                focusedBorder = TvColors.FocusRing,
            )
            .clip(shape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$labelPrefix：$word" }
            .focusable(),
        shape = shape,
        // 热门候选用琥珀色调背景，与「搜索记录」的 Accent 绿色调区分开。
        color = if (focused) TvColors.SurfaceRaised else TvColors.AccentSoft.copy(alpha = 0.22f),
        contentColor = if (focused) TvColors.TextPrimary else TvColors.TextSecondary,
    ) {
        Text(
            text = word,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SearchKeyboard(
    onKey: (String) -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    onKeyboardFocusChanged: (Boolean) -> Unit = {},
) {
    val keys = remember { (('A'..'Z') + ('0'..'9')).map { it.toString() } }
    val keyRows = remember(keys) { keys.chunked(6) }
    Column(
        modifier = Modifier.onFocusChanged { onKeyboardFocusChanged(it.hasFocus) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SearchKeyboardKey(
                text = "清空",
                onClick = onClear,
                modifier = Modifier.weight(1f),
            )
            SearchKeyboardKey(
                text = "删除",
                onClick = onDelete,
                modifier = Modifier.weight(1f),
            )
        }
        keyRows.forEach { rowKeys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowKeys.forEach { key ->
                    SearchKeyboardKey(
                        text = key,
                        onClick = { onKey(key) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchKeyboardKey(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvFocusableSurface(
        shape = RoundedCornerShape(8.dp),
        onClick = onClick,
        focusedContainerColor = TvColors.Accent,
        idleContainerColor = TvColors.SurfaceRaised,
        modifier = modifier,
        focusedContentColor = TvColors.Background,
        idleContentColor = TvColors.TextPrimary,
        // 遥控键盘按键文字约 44dp 高，触摸模式不足最小热区，统一抬到 48dp。
        containerMinHeight = 48.dp,
        descriptionText = "键盘按键 $text",
    ) { focused ->
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/** 搜索结果状态区：标题 + 计数 + 流式加载进度/进度条 + 错误文案；由 TV 面板与手机一体化网格共用。 */
@Composable
private fun SearchResultsHeader(state: TvBoxUiState) {
    val progress = completedSearchProgressText(
        completedSources = state.searchCompletedSources,
        totalSources = state.searchTotalSources,
        resultCount = state.searchResults.size,
    ).takeIf { it.isNotEmpty() }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "搜索结果",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (state.searchResults.isNotEmpty()) {
                Text(
                    text = "${state.searchResults.size} 个",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSecondary,
                )
            }
        }
        // 拼音首字母被扩展时回显实际搜索词：「bz → 宝珠」。否则用户会以为结果搜错了词。
        val effective = state.searchEffectiveKeyword
        if (effective.isNotBlank() && effective != state.searchQuery.trim()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "按「$effective」搜索",
                color = TvColors.Accent,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        progress?.let {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = it,
                color = TvColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (state.searchLoading && state.searchResults.isNotEmpty()) {
            // 有结果时用确定进度条替代无限循环动画：低端盒子上 indeterminate 动画会
            // 一直占用合成线程，且此时上方文字已给出「X/Y 个来源」进度，动画信息冗余。
            val totalSources = state.searchTotalSources.coerceAtLeast(1)
            val fraction = state.searchCompletedSources.coerceIn(0, totalSources).toFloat() / totalSources
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = TvColors.Accent, trackColor = TvColors.SurfaceRaised)
        }
        if (state.searchError != null && state.searchResults.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = state.searchError,
                color = TvColors.Danger,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SearchResultsPanel(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
    returnFocus: ReturnFocus,
    resultsFocus: TvFocusRequest,
    collapsedSources: Set<String>,
    onToggleCollapse: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 按源分组：与手机端同一套 buildSearchSourceGroups，按用户自定义源顺序排列。
    val sourceGroups = remember(state.searchResultsBySource, state.apiLines) {
        buildSearchSourceGroups(state.searchResultsBySource, state.apiLines)
    }
    // 应用源筛选：空=全部源，否则只看选中的源（底层仍搜全部源，这里只影响展示）。
    val visibleGroups = remember(sourceGroups, state.searchSourceFilter) {
        if (state.searchSourceFilter.isEmpty()) sourceGroups
        else sourceGroups.filter { it.sourceId == state.searchSourceFilter }
    }
    // 宽屏分组网格的焦点索引：分组头占一个网格 item，折叠的分组不产生卡片 item。
    val focusItems = remember(visibleGroups, collapsedSources) {
        buildList {
            var gridIndex = 0
            visibleGroups.forEach { group ->
                gridIndex++ // 分组头
                if (group.sourceId !in collapsedSources) {
                    group.movies.forEach { movie ->
                        add("${movie.apiLineId}:${movie.id}" to gridIndex)
                        gridIndex++
                    }
                }
            }
        }
    }
    RestoreGridFocus(returnFocus, grid, focusItems)
    Column(modifier = modifier) {
        SearchResultsHeader(state = state)
        if (sourceGroups.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            SourceFilterBar(
                groups = sourceGroups,
                selectedId = state.searchSourceFilter,
                totalCount = state.searchResultsBySource.values.sumOf { it.size },
                onSelect = actions::setSearchSourceFilter,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val loadingProgress = completedSearchProgressText(
                completedSources = state.searchCompletedSources,
                totalSources = state.searchTotalSources,
                resultCount = state.searchResults.size,
            ).takeIf { it.isNotEmpty() }
            when {
                state.searchLoading && state.searchResults.isEmpty() -> LoadingState(
                    text = loadingProgress ?: "正在搜索多个影视来源",
                )

                state.searchResults.isEmpty() && state.searchQuery.isBlank() -> Column(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // 空词态：先给「相关内容」推荐片，能直接点开；再给一句操作提示。
                    if (state.searchRelatedContent.isNotEmpty()) {
                        RelatedContentStrip(
                            items = state.searchRelatedContent,
                            resolvingId = state.resolvingDoubanHotId,
                            onClick = actions::openDoubanHotDetail,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        SearchEmptyState(query = state.searchQuery)
                    }
                }

                state.searchError != null && state.searchResults.isEmpty() -> ErrorState(
                    message = state.searchError,
                    onRetry = actions::submitSearch,
                )

                // 无结果态也要给出口：上排「相关内容」推荐，下面才是空态提示。
                state.searchResults.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (state.searchRelatedContent.isNotEmpty()) {
                        RelatedContentStrip(
                            items = state.searchRelatedContent,
                            resolvingId = state.resolvingDoubanHotId,
                            onClick = actions::openDoubanHotDetail,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        SearchEmptyState(query = state.searchQuery)
                    }
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 132.dp),
                    state = grid,
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // 源分组折叠布局（对齐手机端）：分组头占满整行，卡片保持普通网格单元。
                    // 不用 LazyColumn 包 LazyVerticalGrid 的同向嵌套（滚动/焦点会互相打架）。
                    var gridIndex = 0
                    var firstMovie = true
                    visibleGroups.forEach { group ->
                        val isCollapsed = group.sourceId in collapsedSources
                        item(
                            key = "group-header-${group.sourceId}",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            SearchGroupHeader(
                                group = group,
                                collapsed = isCollapsed,
                                onToggle = { onToggleCollapse(group.sourceId) },
                            )
                        }
                        gridIndex++ // 分组头
                        if (!isCollapsed) {
                            group.movies.forEach { movie ->
                                val index = gridIndex++
                                val isFirstMovie = firstMovie
                                firstMovie = false
                                item(
                                    key = "group-${group.sourceId}-${movie.apiLineId}-${movie.id}-$index",
                                ) {
                                    SearchResultCard(
                                        movie = movie,
                                        onClick = {
                                            returnFocus.mark("${movie.apiLineId}:${movie.id}", index)
                                            actions.openDetail(movie.id, movie.apiLineId)
                                        },
                                        modifier = returnFocus
                                            .modifier("${movie.apiLineId}:${movie.id}", index)
                                            .then(
                                                if (isFirstMovie && returnFocus.lastKey == null) {
                                                    resultsFocus.anchor
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                        showSourceBadge = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 「相关内容」推荐横条：搜索页空词态/无结果态用豆瓣热播填充，避免只剩一句空话。
 * 与「近期搜索」（自己的历史）、「热门搜索」（榜单词）分工：这里给的是可直接点开的片。
 */
@Composable
private fun RelatedContentStrip(
    items: List<com.tvbox.app.domain.DoubanHotItem>,
    resolvingId: String?,
    onClick: (com.tvbox.app.domain.DoubanHotItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "相关内容",
            style = MaterialTheme.typography.titleMedium,
            color = TvColors.TextPrimary,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(items, key = { "related-content-${it.doubanId}" }) { item ->
                DoubanHotPosterCard(
                    item = item,
                    resolving = resolvingId == item.doubanId,
                    onClick = { onClick(item) },
                    modifier = Modifier.width(118.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    movie: Movie,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showSourceBadge: Boolean = true,
) {
    Box(modifier = modifier) {
        MoviePosterCard(
            movie = movie,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
        )
        if (showSourceBadge) Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
            shape = RoundedCornerShape(6.dp),
            color = TvColors.SurfaceOverlay,
            contentColor = TvColors.AccentStrong,
        ) {
            Text(
                text = movie.apiLineName,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchEmptyState(query: String) {
    val touchMode = LocalTouchMode.current
    val mobileType = LocalMobileTypography.current
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = if (query.isBlank()) "输入关键词开始搜索" else "没有找到相关影片",
            style = if (touchMode) mobileType.sectionTitle else MaterialTheme.typography.titleMedium,
            color = TvColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (query.isBlank()) "也可以点击热门搜索快速查找" else "换个关键词再试试，拼音首字母请写全（如 xclf）",
            style = if (touchMode) mobileType.secondary else MaterialTheme.typography.bodyMedium,
            color = TvColors.TextSecondary,
        )
    }
}

// 搜索页重新进入时，String 版输入框会以 TextRange.Zero 重建内部光标，
// 遥控器只有退格键，光标之后的旧关键词将无法删除；统一用光标在末尾的 TextFieldValue，
// 每次进入组合都从 searchQuery 重建，光标位置不落盘恢复。
private fun queryFieldValue(query: String): TextFieldValue =
    TextFieldValue(query, TextRange(query.length))

@Composable
private fun SearchActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .tvFocusScale(
                shape = shape,
                focusedBorder = TvColors.FocusRing,
            )
            .onFocusChanged { focused = enabled && (it.isFocused || it.hasFocus) },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) TvColors.Accent else TvColors.Accent.copy(alpha = 0.14f),
            contentColor = if (focused) TvColors.Background else TvColors.Accent,
        ),
        shape = shape,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            focusedElevation = 10.dp,
        ),
    ) {
        Text(
            text = text,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

// ── 手机模式搜索页 ──────────────────────────────────────────────────────────────

@Composable
internal fun MobileSearchScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    if (!isMobile) return
    val mobileType = LocalMobileTypography.current
    // 用 TextFieldValue 保留光标在末尾的语义（PR#5 修复的核心逻辑）。
    // TextFieldValue 无法写入 Bundle，不能用 rememberSaveable，不然切换页面保存状态时会抛 IllegalArgumentException。
    // 注意：这里**不能**用 remember(state.searchQuery) 作 key —— 输入时每个字符都会回写
    // searchQuery，key 一变 state 就被重建，selection 被强制挪到末尾、composition 被清空，
    // 中文拼音会在组合区就被打断。改为空 key + LaunchedEffect 单向同步（与电视版一致）。
    // 手机端搜索是底部常驻 Tab：切到别的 Tab / 点结果进详情再返回时，用户期望搜索词、
    // 结果与滚动位置都还在（SaveableStateHolder 已为此保存了 gridState）。因此不在
    // onDispose 时清空——电视版 Search 是独立页面，离开即离开，二者语义不同。
    // 需要清空时由搜索框的 ✕ 显式调用 clearSearch()。
    var fieldValue by remember { mutableStateOf(queryFieldValue(state.searchQuery)) }
    var savedQuery by rememberSaveable { mutableStateOf(state.searchQuery) }
    val hotWords = state.searchHotWords.ifEmpty { FallbackSearchHotWords }
    val gridState = rememberLazyGridState()
    // 分组折叠状态：默认全部展开；用源 id 作 key，搜索结果刷新不影响展开状态。
    var collapsedSources by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 按用户自定义源顺序分组；仅保留有结果的源。手机端据此渲染分组网格。
    val sourceGroups = remember(state.searchResultsBySource, state.apiLines) {
        buildSearchSourceGroups(state.searchResultsBySource, state.apiLines)
    }
    // 应用源筛选：空=全部源，否则只看选中的源（底层仍搜全部源，这里只影响展示）。
    val visibleGroups = remember(sourceGroups, state.searchSourceFilter) {
        if (state.searchSourceFilter.isEmpty()) sourceGroups
        else sourceGroups.filter { it.sourceId == state.searchSourceFilter }
    }

    LaunchedEffect(state.searchQuery) {
        if (fieldValue.text != state.searchQuery) {
            fieldValue = queryFieldValue(state.searchQuery)
        }
        // 仅换关键词时回到结果顶部；从详情返回保留原滚动位置。
        if (savedQuery != state.searchQuery) {
            gridState.scrollToItem(0)
            savedQuery = state.searchQuery
        }
    }

    // 切换源筛选后分组内容变化大，滚回顶部避免停留在旧滚动位置的错位处。
    LaunchedEffect(state.searchSourceFilter) {
        gridState.scrollToItem(0)
    }

    val focusManager = LocalFocusManager.current

    fun submit() {
        val q = fieldValue.text.trim()
        if (q.isEmpty()) return
        actions.updateSearchQuery(q)
        actions.submitSearch()
        // 提交后收起键盘：否则 IME 会把结果区压掉大半屏，还得手动按返回键收起来。
        focusManager.clearFocus()
    }

    // ── 手机「远程搜索投屏」：搜索结果右下角「投屏」入口，复用直播页那套 DLNA 发现/投屏。
    // 打开对话框（发现设备）同时并行取该结果的可投屏地址（搜索自带则直接取，否则拉详情补）；
    // 取到后点设备即投，取不到在对话框里给出明确提示。手机不持有本机播放器，onCastStopped 空实现。
    val castContext = LocalContext.current
    val castScope = rememberCoroutineScope()
    var castMovie by remember { mutableStateOf<Movie?>(null) }
    var castTargetUrl by remember { mutableStateOf<String?>(null) }
    var castJob by remember { mutableStateOf<Job?>(null) }
    val castController = rememberCastController(
        onNotice = { text -> Toast.makeText(castContext, text, Toast.LENGTH_SHORT).show() },
        onCastStopped = { },
    )
    fun startCastForMovie(movie: Movie) {
        // v1.0.66：新请求先取消旧取址；回包再校验电影身份与对话框仍在，避免 A 的慢回包覆盖 B。
        castJob?.cancel()
        castMovie = movie
        castTargetUrl = null
        castController.error = null
        castController.dialogVisible = true
        castJob = castScope.launch {
            val url = actions.ensureCastUrlForMovie(movie)
            if (castMovie !== movie || !castController.dialogVisible) return@launch
            if (url == null) {
                castController.error = "该结果暂无可投屏地址"
                return@launch
            }
            castTargetUrl = url
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 使用 LazyVerticalGrid 替代行分块，支持自适应列数、更好的视觉密度和更流畅的滚动
        val gridSpacing = 8.dp
        val gridPadding = 8.dp
        // 与首页信息流同一档密度：360~411dp 竖屏 3 列，宽屏自然增加列数。
        val minCardWidth = 108.dp
        val capacity = ((maxWidth - gridPadding * 2 + gridSpacing) / (minCardWidth + gridSpacing))
            .toInt()
            .coerceAtLeast(1)
        val columns = capacity
        Column(modifier = Modifier.fillMaxSize()) {
            // 搜索框固定在顶部：改关键词不必先滚回列表顶部，符合手机端输入习惯。
            // 搜索页不渲染公共顶栏，状态栏 inset 由这里自行吸收，
            // 否则 edge-to-edge 下搜索框顶边会被状态栏压住、视觉上超出页面边界。
            Surface(
                modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars),
                color = TvColors.Background,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = fieldValue,
                            // 只更新本地输入框：把每个字符都回写 searchQuery 会触发
                            // LaunchedEffect 里的「回到结果顶部」，用户一边打字一边被拽回顶部。
                            // searchQuery 代表「已提交的搜索词」，只在 submit / 热词 / 清空时改写。
                            onValueChange = { fieldValue = it },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    "搜索影片",
                                    color = TvColors.TextTertiary,
                                    style = mobileType.body,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = TvColors.TextTertiary,
                                )
                            },
                            trailingIcon = {
                                if (fieldValue.text.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            fieldValue = queryFieldValue("")
                                            actions.clearSearch()
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "清空搜索词",
                                            tint = TvColors.TextSecondary,
                                        )
                                    }
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submit() }),
                            textStyle = mobileType.body.copy(color = TvColors.TextPrimary),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = TvColors.Surface,
                                focusedContainerColor = TvColors.Surface,
                                unfocusedTextColor = TvColors.TextPrimary,
                                focusedTextColor = TvColors.TextPrimary,
                                unfocusedBorderColor = TvColors.Border,
                                focusedBorderColor = TvColors.Accent,
                                cursorColor = TvColors.Accent,
                            ),
                        )
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (state.searchLoading) TvColors.SurfaceRaised else TvColors.Accent)
                                .clickable(enabled = !state.searchLoading, role = Role.Button) { submit() }
                                .padding(horizontal = 16.dp)
                                .semantics { contentDescription = "搜索" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (state.searchLoading) "搜索中" else "搜索",
                                color = if (state.searchLoading) TvColors.TextSecondary else TvColors.Background,
                                style = mobileType.button,
                            )
                        }
                    }
                    // 状态胶囊：拼音首字母回显实际词 + 远程搜索开关（复用最新远程投屏/搜索状态）。
                    val effective = state.searchEffectiveKeyword
                    val remoteActive = state.remoteManageServerUrl != null && !state.remoteManageDialogVisible
                    val showEffective = effective.isNotBlank() && effective != state.searchQuery.trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showEffective) {
                            SearchInfoPill(
                                text = "按「$effective」搜索",
                                tint = TvColors.Accent,
                            )
                        }
                        SearchInfoPill(
                            text = if (remoteActive) "关闭远程搜索" else "远程搜索",
                            tint = if (remoteActive) TvColors.Warning else TvColors.TextSecondary,
                            onClick = actions::toggleRemoteSearch,
                        )
                    }
                }
            }
            // 源筛选条：默认「全部」，点选某源只看该源分组（不改变底层搜索）。
            // 仅当有搜索结果时显示，避免空态/热词页出现一排无意义的源按钮。
            if (sourceGroups.isNotEmpty()) {
                SourceFilterBar(
                    groups = sourceGroups,
                    selectedId = state.searchSourceFilter,
                    totalCount = state.searchResultsBySource.values.sumOf { it.size },
                    onSelect = actions::setSearchSourceFilter,
                )
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                contentPadding = PaddingValues(start = gridPadding, top = 8.dp, end = gridPadding, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                when {
                    state.searchLoading && state.searchResults.isEmpty() -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LoadingState(text = "正在搜索多个来源…", modifier = Modifier.fillMaxWidth().height(200.dp))
                        }
                    }

                    state.searchError != null && state.searchResults.isEmpty() -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            // 手机上错误文案常折到 3~4 行，之前固定 height(200.dp) 会把文字顶出
                            // 布局只留下一个「重试」按钮 —— 用户看不到失败原因，只觉得"点了没反应"。
                            ErrorState(
                                message = state.searchError,
                                onRetry = actions::submitSearch,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 200.dp, max = 420.dp),
                            )
                        }
                    }

                    state.searchResults.isEmpty() && state.searchQuery.isBlank() -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            // 空词态 = 发现型候选：近期搜索 / 热门搜索（可换一批）/ 相关内容，
                            // 分别用圆角卡片分区，标题色区分来源。
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (state.searchHistory.isNotEmpty()) {
                                    SearchDiscoveryCard(
                                        title = "近期搜索",
                                        titleColor = TvColors.Accent,
                                        actionLabel = "清空",
                                        onAction = actions::clearSearchHistory,
                                    ) {
                                        HotSearchChips(
                                            hotWords = state.searchHistory,
                                            onWordClick = { word ->
                                                fieldValue = queryFieldValue(word)
                                                actions.updateSearchQuery(word)
                                                actions.submitSearch()
                                            },
                                            onRemove = actions::removeSearchHistory,
                                            labelPrefix = "近期搜索",
                                        )
                                    }
                                }
                                SearchDiscoveryCard(
                                    title = "热门搜索",
                                    titleColor = TvColors.Warning,
                                    actionLabel = if (state.searchHotWordsLoading) "刷新中…" else "换一批",
                                    onAction = if (state.searchHotWordsLoading) null else actions::refreshSearchHotWords,
                                ) {
                                    if (state.searchHotWordsLoading && state.searchHotWords.isEmpty()) {
                                        Text(
                                            "正在获取热门搜索…",
                                            color = TvColors.TextSecondary,
                                            style = mobileType.body,
                                        )
                                    } else {
                                        HotSearchChips(
                                            hotWords = hotWords,
                                            onWordClick = { word ->
                                                fieldValue = queryFieldValue(word)
                                                actions.updateSearchQuery(word)
                                                actions.submitSearch()
                                            },
                                        )
                                    }
                                }
                                if (state.searchRelatedContent.isNotEmpty()) {
                                    SearchDiscoveryCard(
                                        title = "相关内容",
                                        titleColor = TvColors.TextPrimary,
                                    ) {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            contentPadding = PaddingValues(end = 8.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            items(
                                                state.searchRelatedContent,
                                                key = { "related-content-${it.doubanId}" },
                                            ) { item ->
                                                DoubanHotPosterCard(
                                                    item = item,
                                                    resolving = state.resolvingDoubanHotId == item.doubanId,
                                                    onClick = { actions.openDoubanHotDetail(item) },
                                                    modifier = Modifier.width(104.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 输入中（尚未提交/尚无结果）：展示联想词，点一下就按该词搜索。
                    state.searchResults.isEmpty() &&
                        state.searchQuery.isNotBlank() &&
                        state.searchSuggestions.isNotEmpty() -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            SearchDiscoveryCard(
                                title = "相关搜索",
                                titleColor = TvColors.Accent,
                            ) {
                                HotSearchChips(
                                    hotWords = state.searchSuggestions,
                                    onWordClick = { word ->
                                        fieldValue = queryFieldValue(word)
                                        actions.updateSearchQuery(word)
                                        actions.submitSearch()
                                    },
                                    labelPrefix = "相关搜索",
                                )
                            }
                        }
                    }

                    state.searchResults.isEmpty() -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            SearchEmptyState(query = state.searchQuery)
                        }
                    }

                    else -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            MobileSearchStatusCard(state = state)
                        }
                        // 按源分组渲染：每组一个可折叠的分组头（跨整行），组内用原网格卡片。
                        visibleGroups.forEach { group ->
                            val collapsed = group.sourceId in collapsedSources
                            item(key = "header_${group.sourceId}", span = { GridItemSpan(maxLineSpan) }) {
                                SearchGroupHeader(
                                    group = group,
                                    collapsed = collapsed,
                                    onToggle = {
                                        collapsedSources = if (collapsed) {
                                            collapsedSources - group.sourceId
                                        } else {
                                            collapsedSources + group.sourceId
                                        }
                                    },
                                )
                            }
                            if (!collapsed) {
                                itemsIndexed(group.movies, key = { index, movie -> "${group.sourceId}-${movie.id}-$index" }) { _, movie ->
                                    SearchResultCardMobile(
                                        movie = movie,
                                        showSourceBadge = state.searchSourceFilter.isEmpty(),
                                        onClick = { actions.openDetail(movie.id, movie.apiLineId) },
                                        onCast = { startCastForMovie(movie) },
                                    )
                                }
                            }
                        }
                        // 搜索结果随多源完成持续增量合并，没有分页；加载完成后补底部留白。
                        if (!state.searchLoading) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // 投屏设备发现对话框：内部已按 dialogVisible 自 gate，未打开时不渲染。
    CastDeviceDialog(
        controller = castController,
        castUrl = { castTargetUrl },
        castTitle = { castMovie?.name.orEmpty() },
        onCastingStarted = { },
    )
}

/** 手机搜索页顶部状态胶囊：拼音回显 / 远程搜索入口。 */
@Composable
private fun SearchInfoPill(
    text: String,
    tint: Color,
    onClick: (() -> Unit)? = null,
) {
    val mobileType = LocalMobileTypography.current
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = 0.14f))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = tint,
            style = mobileType.chip,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 手机搜索页发现型分区卡：标题 + 可选右侧动作（清空/换一批）+ 内容。 */
@Composable
private fun SearchDiscoveryCard(
    title: String,
    titleColor: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(TvColors.Surface)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(titleColor),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = title,
                style = mobileType.sectionTitle,
                color = titleColor,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(TvColors.SurfaceRaised)
                        .clickable(role = Role.Button, onClick = onAction)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = actionLabel,
                        style = mobileType.chip,
                        color = TvColors.TextSecondary,
                    )
                }
            }
        }
        content()
    }
}

/** 手机搜索结果状态卡：进度文案 + 确定进度条 + 部分失败提示。 */
@Composable
private fun MobileSearchStatusCard(state: TvBoxUiState) {
    val mobileType = LocalMobileTypography.current
    val progressText = activeSearchProgressText(
        completedSources = state.searchCompletedSources,
        totalSources = state.searchTotalSources,
        resultCount = state.searchResults.size,
    ).takeIf { it.isNotEmpty() }
    val progress = completedSearchProgressText(
        completedSources = state.searchCompletedSources,
        totalSources = state.searchTotalSources,
        resultCount = state.searchResults.size,
    ).takeIf { it.isNotEmpty() }
    if (progressText == null && state.searchError == null && !state.searchLoading) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(TvColors.Surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val topText = progressText ?: progress
        topText?.let {
            Text(it, color = TvColors.TextSecondary, style = mobileType.secondary)
        }
        state.searchError?.let {
            Text(it, color = TvColors.Danger, style = mobileType.secondary)
        }
        if (state.searchLoading && state.searchResults.isNotEmpty()) {
            val totalSources = state.searchTotalSources.coerceAtLeast(1)
            val fraction = state.searchCompletedSources.coerceIn(0, totalSources).toFloat() / totalSources
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = TvColors.Accent,
                trackColor = TvColors.SurfaceRaised,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HotSearchChips(
    hotWords: List<String>,
    onWordClick: (String) -> Unit,
    onRemove: ((String) -> Unit)? = null,
    labelPrefix: String = "热门搜索",
) {
    val mobileType = LocalMobileTypography.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        hotWords.forEach { word ->
            // v1.0.87：chip 拆成两个并列按钮，不再「外层整卡 clickable + 内部 ✕ clickable」。
            // 嵌套 clickable 在 Compose 里会让 ✕ 的点击同时命中外层（重搜）与内层（删除），
            // 连续点删除时会一边改列表一边发起搜索，表现为卡住/无响应。
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(TvColors.SurfaceRaised)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { onWordClick(word) }
                        .semantics { contentDescription = "$labelPrefix：$word" }
                        .padding(start = 14.dp, end = if (onRemove == null) 14.dp else 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = word,
                        style = mobileType.body,
                        color = TvColors.TextPrimary,
                        maxLines = 1,
                    )
                }
                if (onRemove != null) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { onRemove(word) }
                            .semantics { contentDescription = "删除搜索记录：$word" }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "✕",
                            style = mobileType.chip,
                            color = TvColors.TextTertiary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCardMobile(
    movie: Movie,
    onClick: () -> Unit,
    showSourceBadge: Boolean = true,
    onCast: (() -> Unit)? = null,
) {
    // 复用 MediaCard 底座，统一圆角、间距、字号与触摸反馈
    val mobileType = LocalMobileTypography.current
    var posterFailed by remember(movie.posterUrl) { mutableStateOf(false) }
    // v1.0.67：投屏胶囊点击后短时间内抑制整卡 onClick，避免同时进详情。
    var castClickAtMs by remember { mutableStateOf(0L) }
    MediaCard(
        title = movie.name,
        onClick = {
            if (System.currentTimeMillis() - castClickAtMs > 500L) onClick()
        },
        // v1.0.67：有投屏入口时必须让子按钮保持独立语义，否则 TalkBack 只能读到整卡。
        mergeDescendants = onCast == null,
        badge = movie.remarks.takeIf { it.isNotBlank() },
        cover = {
            if (movie.posterUrl.isNotBlank() && !posterFailed) {
                // S5-28：搜索结果同样走全仓海报档位，避免焦点/尺寸抖动导致缓存 key 漂移、
                // 同一张图按 View 原始尺寸反复解码（低端机滚动时最 noticeable 的卡顿源）。
                PosterImage(
                    url = movie.posterUrl,
                    kind = if (LocalTouchMode.current) PosterKind.CARD_SMALL else PosterKind.CARD,
                    contentDescription = movie.name,
                    contentScale = ContentScale.Crop,
                    onError = { posterFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "无海报",
                    modifier = Modifier.align(Alignment.Center),
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        coverOverlay = {
            // 来源角标：在「全部源」视图下显示以区分来源；选中单源分组时隐藏避免冗余。
            if (showSourceBadge && movie.apiLineName.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                    shape = RoundedCornerShape(4.dp),
                    color = TvColors.Accent.copy(alpha = 0.8f),
                ) {
                    Text(
                        movie.apiLineName,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        style = mobileType.caption,
                        color = TvColors.Background,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 手机端「投屏到电视」入口：右下角小胶囊。点击被本 Surface 的 clickable 消费，
            // 不会误触发卡片整体的 onClick（进详情）。
            if (onCast != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp)
                        // v1.0.67：MediaCard 根节点 mergeDescendants=true，必须作为独立语义节点，
                        // 否则 TalkBack 只能读到整卡按钮，读不到「投屏到电视」。
                        .clickable(role = Role.Button) {
                            castClickAtMs = System.currentTimeMillis()
                            onCast()
                        }
                        .clearAndSetSemantics {
                            contentDescription = "投屏到电视"
                            role = Role.Button
                            onClick {
                                castClickAtMs = System.currentTimeMillis()
                                onCast()
                                true
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xE61E88E5),
                    ) {
                        Text(
                            "投屏",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = mobileType.caption,
                            color = Color.White,
                        )
                    }
                }
            }
        },
    )
}

/**
 * 搜索源筛选条：横向滚动的胶囊按钮。「全部」显示总数，各源显示自己的结果数。
 * 选中态用品牌绿填充，未选中用深灰底；点击只切换展示，不重新发起搜索。
 */
@Composable
private fun SourceFilterBar(
    groups: List<SearchSourceGroup>,
    selectedId: String,
    totalCount: Int,
    onSelect: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TvColors.Background),
    ) {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item(key = "__all__") {
                SourceFilterChip(
                    label = "全部",
                    count = totalCount,
                    selected = selectedId.isEmpty(),
                    onClick = { onSelect("") },
                )
            }
            items(groups, key = { "filter_${it.sourceId}" }) { group ->
                SourceFilterChip(
                    label = group.sourceName,
                    count = group.movies.size,
                    selected = selectedId == group.sourceId,
                    onClick = { onSelect(group.sourceId) },
                )
            }
        }
    }
}

@Composable
private fun SourceFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val container = when {
        selected -> TvColors.Accent
        focused -> TvColors.SurfaceRaised
        else -> TvColors.Surface
    }
    val content = if (selected) TvColors.Background else TvColors.TextSecondary
    Surface(
        shape = shape,
        color = container,
        modifier = Modifier
            .tvFocusScale(
                shape = shape,
                focusedBorder = TvColors.FocusRing,
            )
            .clip(shape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "搜索源：$label，$count 个结果${if (selected) "，已选中" else ""}" },
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, style = mobileType.chip, color = content, maxLines = 1)
            Text(
                "$count",
                style = mobileType.meta,
                color = content.copy(alpha = 0.75f),
            )
        }
    }
}

/**
 * 按源分组的分组头：左侧品牌绿竖条 + 源名 + 结果数 + 折叠箭头。
 * 整行占满网格宽度，点击可折叠/展开该源下的影片。
 * TV 端可聚焦：焦点边框 + 缩放反馈，遥控器可直接选中折叠/展开。
 */
@Composable
private fun SearchGroupHeader(
    group: SearchSourceGroup,
    collapsed: Boolean,
    onToggle: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (focused) TvColors.SurfaceRaised else TvColors.Surface,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusScale(
                shape = RoundedCornerShape(12.dp),
                focusedBorder = TvColors.FocusRing,
            )
            .clip(RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = "${group.sourceName}，${group.movies.size} 个结果，${if (collapsed) "已折叠" else "已展开"}" },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (collapsed) TvColors.TextTertiary else TvColors.Accent),
            )
            Text(
                text = group.sourceName,
                style = mobileType.cardTitle,
                color = TvColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${group.movies.size} 部",
                style = mobileType.secondary,
                color = TvColors.TextSecondary,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(TvColors.SurfaceRaised)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = if (collapsed) "展开" else "收起",
                    style = mobileType.caption,
                    color = TvColors.TextSecondary,
                )
            }
        }
    }
}
