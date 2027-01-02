package com.tvbox.app.ui

import com.tvbox.app.domain.effectiveDecoderStrategy
import android.content.Context
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.GridCells
import com.tvbox.app.domain.GridColumns
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key as ComposeKey
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.withFrameNanos
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import com.tvbox.app.BuildConfig
import com.tvbox.app.crash.CrashHandler
import androidx.compose.runtime.mutableLongStateOf
import com.tvbox.app.domain.PlaybackWatchdog
import com.tvbox.app.domain.PlaybackFailureKind
import com.tvbox.app.domain.PlayerSurface
import com.tvbox.app.domain.PlaybackProgressSample
import com.tvbox.app.domain.LiveLineFallbackReason
import com.tvbox.app.domain.partitionUserAgent
import com.tvbox.app.domain.roomVideoScaleKey
import com.tvbox.app.domain.resolveVideoScaleMode
import com.tvbox.app.domain.PlatformLiveCategory
import com.tvbox.app.domain.PlatformLiveParentCategory
import com.tvbox.app.domain.PlatformLiveRoom
import com.tvbox.app.domain.PlatformLiveSite
import com.tvbox.app.domain.ResolvedPlatformLiveStream
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.components.ErrorState
import com.tvbox.app.ui.components.LoadingState
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.components.tvFocusScale
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.ui.theme.TvLayout
import com.tvbox.app.util.logSafeHeaderNames
import com.tvbox.app.util.logSafeText
import com.tvbox.app.util.logSafeUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun PlatformLiveScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    BackHandler { actions.goBack() }
    // T3-24：平台直播页面 jank 采样——仅在前台时启动。
    val platformContext = LocalContext.current
    val appPlatform = remember { (platformContext.applicationContext as? com.tvbox.app.TvBoxApplication) }
    val platformLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        val tracker = appPlatform?.frameTracker ?: return@DisposableEffect onDispose {}
        val lifecycleOwner = platformLifecycleOwner
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) tracker.start()
            else if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) tracker.stop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    when (state.platformLiveDestination) {
        PlatformLiveDestination.Sites -> PlatformLiveSitesScreen(state = state, actions = actions)
        PlatformLiveDestination.Favorites -> PlatformLiveRoomsScreen(state = state, actions = actions, favoritesMode = true)
        PlatformLiveDestination.ParentCategories -> PlatformLiveParentCategoriesScreen(state = state, actions = actions)
        PlatformLiveDestination.Categories -> PlatformLiveCategoriesScreen(state = state, actions = actions)
        PlatformLiveDestination.Rooms -> PlatformLiveRoomsScreen(state = state, actions = actions)
        PlatformLiveDestination.Player -> PlatformLivePlayerScreen(state = state, actions = actions)
    }
}

@Composable
private fun PlatformLiveSitesScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val touchMode = LocalTouchMode.current
    // 手机触摸模式不需要自动聚焦；电视模式用延迟重试避免首焦节点尚未挂载时静默失败。
    val firstCardFocus = rememberTvFocusRequest(
        key = touchMode,
        enabled = !touchMode,
        delayMs = 60L,
        retries = 3,
    )
    PlatformLiveBrowseSurface(
        title = "直播",
        subtitle = when {
            state.platformLiveLoading -> "正在加载直播平台，收藏仍可使用"
            state.platformLiveError != null -> "平台加载失败：${state.platformLiveError}"
            state.platformLiveFavoriteError != null -> "收藏读取失败：${state.platformLiveFavoriteError}"
            else -> "选择直播平台或本机收藏"
        },
        loading = false,
        error = null,
        isEmpty = false,
        emptyMessage = "没有可用平台直播服务",
        onRetry = actions::refreshPlatformLive,
        columnsOverride = 0,
    ) {
        item(key = "favorites") {
            PlatformLiveTextCard(
                title = "收藏",
                subtitle = "本机已收藏 ${state.platformLiveFavorites.size} 个房间",
                label = "我的收藏",
                onClick = actions::openPlatformLiveFavorites,
                modifier = firstCardFocus.anchor,
            )
        }
        itemsIndexed(
            state.platformLiveQuickCategories,
            key = { _, quick -> "quick_${quick.site.id}_${quick.category.id}" },
        ) { _, quick ->
            PlatformLiveTextCard(
                title = "${quick.site.name}·${quick.category.name}",
                subtitle = quick.category.parentName,
                label = "常用分类",
                onClick = { actions.openPlatformLiveQuickCategory(quick) },
            )
        }
        itemsIndexed(state.platformLiveSites, key = { _, site -> site.id }) { _, site ->
            PlatformLiveSiteCard(
                site = site,
                onClick = { actions.selectPlatformLiveSite(site) },
            )
        }
        if (state.platformLiveError != null) {
            item(key = "retry-platforms") {
                PlatformLiveTextCard(
                    title = "重试加载平台",
                    subtitle = "收藏不受平台列表加载失败影响",
                    label = "重试",
                    onClick = actions::refreshPlatformLive,
                )
            }
        }
    }
}

@Composable
private fun PlatformLiveParentCategoriesScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val touchMode = LocalTouchMode.current
    val gridState = rememberLazyGridState()
    val firstCardFocus = rememberTvFocusRequest()
    val targetIndex = state.platformLiveParentIndex.coerceIn(
        0,
        state.platformLiveParentCategories.lastIndex.coerceAtLeast(0),
    )
    LaunchedEffect(state.platformLiveParentCategories, targetIndex) {
        if (state.platformLiveParentCategories.isEmpty()) return@LaunchedEffect
        // 返回一级分类页时回到上次选中的分类，而不是永远落在第一项。
        // 触摸模式只恢复滚动位置，不主动聚焦，避免首张卡片常驻焦点框。
        gridState.scrollToItem(targetIndex)
        if (touchMode) return@LaunchedEffect
        firstCardFocus.requestWithRetry()
    }
    val site = state.platformLiveSelectedSite
    val childCounts = remember(state.platformLiveCategories) {
        state.platformLiveCategories.groupingBy { it.parentId }.eachCount()
    }
    PlatformLiveBrowseSurface(
        title = site?.name ?: "直播",
        subtitle = "选择直播大类",
        onBack = { actions.goBack() },
        loading = state.platformLiveLoading,
        error = state.platformLiveError,
        isEmpty = state.platformLiveParentCategories.isEmpty(),
        emptyMessage = "没有可用直播大分类",
        onRetry = actions::refreshPlatformLive,
        gridState = gridState,
        columnsOverride = 0,
    ) {
        itemsIndexed(
            state.platformLiveParentCategories,
            key = { _, category -> category.id },
        ) { index, category ->
            val childCount = childCounts[category.id] ?: 0
            PlatformLiveParentCategoryCard(
                category = category,
                childCount = childCount,
                onClick = { actions.selectPlatformLiveParentCategory(category) },
                modifier = if (index == targetIndex) firstCardFocus.anchor else Modifier,
            )
        }
    }
}

@Composable
private fun PlatformLiveCategoriesScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val touchMode = LocalTouchMode.current
    val gridState = rememberLazyGridState()
    val firstCardFocus = rememberTvFocusRequest()
    val site = state.platformLiveSelectedSite
    val parentCategory = state.platformLiveSelectedParentCategory
    val categories = remember(state.platformLiveCategories, parentCategory?.id) {
        state.platformLiveCategories.filter { it.parentId == parentCategory?.id }
    }
    val targetIndex = state.platformLiveCategoryIndex.coerceIn(0, categories.lastIndex.coerceAtLeast(0))
    LaunchedEffect(categories, targetIndex) {
        if (categories.isEmpty()) return@LaunchedEffect
        // 从房间页返回时回到上次选中的二级分类。
        // 触摸模式只恢复滚动位置，不主动聚焦。
        gridState.scrollToItem(targetIndex)
        if (touchMode) return@LaunchedEffect
        firstCardFocus.requestWithRetry()
    }
    PlatformLiveBrowseSurface(
        title = parentCategory?.name ?: site?.name ?: "直播分类",
        subtitle = "选择二级分类",
        onBack = { actions.goBack() },
        loading = state.platformLiveLoading,
        error = state.platformLiveError,
        isEmpty = categories.isEmpty(),
        emptyMessage = "没有可用二级分类",
        onRetry = actions::refreshPlatformLive,
        gridState = gridState,
        columnsOverride = 0,
    ) {
        itemsIndexed(categories, key = { _, category -> category.id }) { index, category ->
            PlatformLiveCategoryCard(
                category = category,
                onClick = { actions.selectPlatformLiveCategory(category) },
                modifier = if (index == targetIndex) firstCardFocus.anchor else Modifier,
            )
        }
    }
}

@Composable
private fun PlatformLiveRoomsScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    favoritesMode: Boolean = false,
) {
    // 平台直播搜索：先在已加载房间里按「主播/房间名」本地过滤，避免每次输入都打接口。
    var query by rememberSaveable { mutableStateOf("") }
    val filteredRooms = remember(state.platformLiveRooms, query) {
        filterPlatformLiveRooms(state.platformLiveRooms, query)
    }
    val touchMode = LocalTouchMode.current
    val searchField: @Composable () -> Unit = {
        PlatformLiveSearchField(query = query, onQueryChange = { query = it }, compact = true)
    }
    val gridState = rememberLazyGridState()
    val selectedRoomFocus = rememberTvFocusRequest()
    val emptyFavoriteFocus = rememberTvFocusRequest()
    val selectedRoomIndex = state.platformLiveRoomIndex.coerceIn(
        0,
        state.platformLiveRooms.lastIndex.coerceAtLeast(0),
    )
    LaunchedEffect(
        state.platformLiveDestination,
        state.platformLiveRoomIndex,
        // 仅首条数据变化（初次加载/切换分类/收藏增删）时归位；翻页追加数据时不回滚滚动位置。
        state.platformLiveRooms.firstOrNull()?.id,
        query,
    ) {
        if (state.platformLiveRooms.isEmpty()) return@LaunchedEffect
        val selectedRoom = state.platformLiveRooms.getOrNull(selectedRoomIndex)
        val filteredIndex = filteredRooms.indexOfFirst { it.id == selectedRoom?.id }
        // 电视端网格第 0 项是搜索框；手机端搜索框已移到顶部固定栏，房间从下标 0 开始。
        val gridIndexOffset = if (touchMode) 0 else 1
        gridState.scrollToItem(if (filteredIndex >= 0) filteredIndex + gridIndexOffset else 0)
        if (touchMode) return@LaunchedEffect
        selectedRoomFocus.requestWithRetry()
    }
    LaunchedEffect(favoritesMode, state.platformLiveRooms.isEmpty()) {
        if (touchMode) return@LaunchedEffect
        if (favoritesMode && state.platformLiveRooms.isEmpty()) {
            emptyFavoriteFocus.requestWithRetry()
        }
    }
    // 滑动/遥控下拉接近列表底部时自动加载下一页，替代手动“加载更多”按钮。
    // 提前半屏预取，保证遥控焦点下移时下一页已经就位。
    val nearListEnd by remember(gridState) {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf false
            val remaining = layoutInfo.totalItemsCount - 1 - lastVisible.index
            remaining <= (layoutInfo.visibleItemsInfo.size / 2).coerceAtLeast(1)
        }
    }
    // 记录最近一次自动加载发起时的页码，避免接口返回重复页或失败时反复触发。
    var autoLoadFromPage by remember(state.platformLiveSelectedCategory?.id) { mutableIntStateOf(0) }
    LaunchedEffect(
        nearListEnd,
        state.platformLiveRoomPage,
        state.platformLiveRoomPageCount,
        state.platformLiveLoading,
        state.platformLiveLoadingMore,
        state.platformLiveError,
        state.platformLiveLoadingMoreError,
        favoritesMode,
    ) {
        if (state.platformLiveLoadingMoreError != null) {
            // 分页失败时页码不推进，必须清空「已从此页发起过加载」的标记，
            // 否则自动翻页永久停摆，只剩底部手动重试一个出口。
            autoLoadFromPage = -1
            return@LaunchedEffect
        }
        if (favoritesMode || !nearListEnd) return@LaunchedEffect
        if (state.platformLiveLoading || state.platformLiveLoadingMore) return@LaunchedEffect
        if (state.platformLiveRoomPage >= state.platformLiveRoomPageCount) return@LaunchedEffect
        if (state.platformLiveRoomPage == autoLoadFromPage) return@LaunchedEffect
        // 等待上一页数据完成测量后再确认是否仍接近底部，避免用旧布局连续翻页。
        withFrameNanos { }
        if (!nearListEnd) return@LaunchedEffect
        // 确认仍需加载后才记录页码，避免误标导致之后滚到底部不再自动加载。
        autoLoadFromPage = state.platformLiveRoomPage
        actions.loadMorePlatformLiveRooms()
    }
    val category = state.platformLiveSelectedCategory
    val site = state.platformLiveSelectedSite
    // 每张卡片原本都要线性扫描收藏列表（N×M）；预建 Set 后为 O(1) 查询。
    val favoriteRoomIds = remember(state.platformLiveFavorites) {
        state.platformLiveFavorites.mapTo(HashSet()) { it.id }
    }
    if (favoritesMode && state.platformLiveRooms.isEmpty()) {
        PageSurface { padding ->
            // 收藏为空是一种正常空态，不再自绘「标题 + 卡片」，统一走 EmptyState；
            // 遥控端初始焦点仍落在空态动作上（actionModifier），与改造前一致。
            EmptyState(
                title = "还没有收藏的直播房间",
                subtitle = state.platformLiveFavoriteError
                    ?.let { "收藏读取失败：$it" }
                    ?: "在主播房间卡片上选择星星即可收藏",
                actionLabel = "返回直播平台",
                onAction = actions::goBack,
                actionModifier = emptyFavoriteFocus.anchor,
                modifier = Modifier.padding(padding),
            )
        }
        return
    }
    PlatformLiveBrowseSurface(
        title = if (favoritesMode) "收藏" else category?.name ?: "直播间",
        subtitle = if (favoritesMode) "本机收藏的直播房间" else category?.parentName?.ifBlank { site?.name ?: "直播" } ?: site?.name ?: "直播",
        loading = !favoritesMode && state.platformLiveLoading,
        error = if (favoritesMode) null else state.platformLiveError,
        isEmpty = state.platformLiveRooms.isEmpty(),
        emptyMessage = if (favoritesMode) "还没有收藏的直播房间" else "这个分类暂时没有正在直播的房间",
        onRetry = actions::refreshPlatformLive,
        onBack = { actions.goBack() },
        gridState = gridState,
        notice = state.platformLiveFavoriteError,
        loadingMore = !favoritesMode && state.platformLiveLoadingMore,
        loadingMoreError = if (favoritesMode) null else state.platformLiveLoadingMoreError,
        onRetryLoadMore = actions::loadMorePlatformLiveRooms,
        columnsOverride = GridColumns.clampConfigured(state.appSettings.platformLiveGridColumns),
        touchHeader = if (touchMode) searchField else null,
    ) {
        // 电视端搜索框占满一整行（遥控可聚焦输入）；手机端搜索框并入顶部返回行，不再独占网格行。
        if (!touchMode) {
            item(key = "platform-live-search", span = { GridItemSpan(maxLineSpan) }) {
                PlatformLiveSearchField(query = query, onQueryChange = { query = it })
            }
        }
        if (query.isNotBlank() && filteredRooms.isEmpty()) {
            item(key = "platform-live-search-empty", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "没有匹配「$query」的主播或房间",
                    color = TvColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        itemsIndexed(
            filteredRooms,
            key = { _, room -> room.id },
        ) { index, room ->
            PlatformLiveRoomCard(
                room = room,
                onClick = { actions.openPlatformLiveRoom(room) },
                isFavorite = room.id in favoriteRoomIds,
                onToggleFavorite = { actions.togglePlatformLiveFavorite(room) },
                favoritesMode = favoritesMode,
                modifier = if (room.id == state.platformLiveRooms.getOrNull(selectedRoomIndex)?.id) {
                    selectedRoomFocus.anchor
                } else {
                    Modifier
                },
            )
        }
    }
}

@Composable
private fun PlatformLiveBrowseSurface(
    title: String,
    subtitle: String,
    loading: Boolean,
    error: String?,
    isEmpty: Boolean,
    emptyMessage: String,
    onRetry: () -> Unit,
    /** 手机触摸模式下的返回入口：为 null 表示这一层是根页（如「平台选择」），不需要返回。 */
    onBack: (() -> Unit)? = null,
    gridState: LazyGridState? = null,
    notice: String? = null,
    loadingMore: Boolean = false,
    loadingMoreError: String? = null,
    onRetryLoadMore: (() -> Unit)? = null,
    columnsOverride: Int = 0,
    /** 手机端顶部固定栏的附加内容（如平台直播搜索框），与返回按钮同一行。 */
    touchHeader: (@Composable () -> Unit)? = null,
    content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit,
) {
    PageSurface(
        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
    ) { padding ->
        when {
            loading -> LoadingState(text = "正在加载$title", modifier = Modifier.padding(padding))
            error != null -> ErrorState(message = error, onRetry = onRetry, modifier = Modifier.padding(padding))
            isEmpty -> EmptyState(
                title = emptyMessage,
                subtitle = "可稍后刷新，或切换其他分类看看",
                actionLabel = "刷新",
                onAction = onRetry,
                modifier = Modifier.padding(padding),
            )
            else -> {
                val touchMode = LocalTouchMode.current
                val resolvedGridState = gridState ?: rememberLazyGridState()
                val headerVisible by remember(resolvedGridState) {
                    derivedStateOf {
                        resolvedGridState.firstVisibleItemIndex == 0 && resolvedGridState.firstVisibleItemScrollOffset < 24
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(
                            horizontal = if (touchMode) 3.dp else 29.dp,
                            vertical = if (touchMode) 10.dp else 24.dp,
                        ),
                ) {
                    // 手机端没有返回键、也没有遥控器：标题随首项滚出后整页只剩网格，
                    // 用户看不出还能退回上一级。这里固定一个「返回」，不参与 headerVisible 的显隐。
                    if (touchMode && (onBack != null || touchHeader != null)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (onBack != null) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable(role = Role.Button) { onBack() }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("‹ 返回", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (touchHeader != null) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = if (onBack != null) 8.dp else 0.dp),
                                ) {
                                    touchHeader()
                                }
                            }
                        }
                    }
                    AnimatedVisibility(visible = headerVisible) {
                        Column {
                            // 站点名/分类名可能很长（分类页直接用二级分类名当标题），限制两行避免页头无限增高。
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitle,
                                modifier = Modifier.padding(top = 5.dp, bottom = 18.dp),
                                color = TvColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (notice != null) {
                                Text(
                                    text = notice,
                                    color = TvColors.Danger,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        // 列数随可用宽度推导：每格不小于 176dp，竖屏自然回落到 2–3 列，
                        // 避免 4 列时平台名/房间名只剩 1–2 个字符。
                        val touchCapacity = (maxWidth / 176.dp).toInt().coerceIn(2, 4)
                        val effectiveColumns = if (touchMode) {
                            GridColumns.resolveTouch(columnsOverride, touchCapacity)
                        } else {
                            GridColumns.resolve(columnsOverride, TvLayout.PlatformLiveColumns)
                        }
                        LazyVerticalGrid(
                            state = resolvedGridState,
                            columns = GridCells.Fixed(effectiveColumns),
                            contentPadding = PaddingValues(if (touchMode) 2.dp else 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (touchMode) 8.dp else 14.dp),
                            verticalArrangement = Arrangement.spacedBy(if (touchMode) 8.dp else 14.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            content()
                            // 分页失败时在列表末尾插入整行「重试」卡片：不打断已加载列表，
                            // 触摸可直接点，遥控也能顺焦点下移到达。
                            if (loadingMoreError != null && onRetryLoadMore != null) {
                                item(key = "load-more-error", span = { GridItemSpan(maxLineSpan) }) {
                                    PlatformLiveTextCard(
                                        title = "加载更多失败",
                                        subtitle = loadingMoreError,
                                        label = "点击重试",
                                        onClick = onRetryLoadMore,
                                    )
                                }
                            }
                        }
                        // 自动加载更多时的轻量提示，不参与网格布局与焦点遍历。
                        if (loadingMore) {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = if (touchMode) 12.dp else 18.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Text(text = "正在加载更多", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformLiveSiteCard(
    site: PlatformLiveSite,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlatformLiveTextCard(
        title = site.name,
        subtitle = site.description.ifBlank { "直播分类与房间浏览" },
        label = "直播平台",
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun PlatformLiveParentCategoryCard(
    category: PlatformLiveParentCategory,
    childCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlatformLiveTextCard(
        title = category.name,
        subtitle = if (childCount > 0) "$childCount 个二级分类" else "选择二级分类",
        label = "",
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun PlatformLiveCategoryCard(
    category: PlatformLiveCategory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlatformLiveImageCard(
        title = category.name,
        subtitle = category.parentName.ifBlank { "直播分类" },
        imageUrl = category.cover,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun PlatformLiveRoomCard(
    room: PlatformLiveRoom,
    onClick: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    favoritesMode: Boolean,
    modifier: Modifier = Modifier,
) {
    PlatformLiveImageCard(
        title = room.title,
        subtitle = if (favoritesMode) {
            listOf(room.anchor, room.site.uppercase()).filter { it.isNotBlank() }.joinToString(" / ")
        } else {
            listOf(room.anchor, formatOnline(room.online)).filter { it.isNotBlank() }.joinToString(" / ")
        },
        imageUrl = room.cover,
        onClick = onClick,
        favorite = isFavorite,
        onFavoriteClick = onToggleFavorite,
        modifier = modifier,
    )
}

@Composable
private fun PlatformLiveTextCard(
    title: String,
    subtitle: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.medium
    val touchMode = LocalTouchMode.current
    val mobileType = LocalMobileTypography.current
    // 卡片内「分类 / 站名 / 描述」是三个文本节点，合并成一条播报。
    val cardLabel = buildString {
        if (label.isNotBlank()) append(label).append("，")
        append(title)
        if (subtitle.isNotBlank()) append("，").append(subtitle)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusScale(shape = shape)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .background(if (focused) TvColors.SurfaceRaised else MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = cardLabel }
            .focusable()
            .padding(if (touchMode) 14.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(if (touchMode) 4.dp else 8.dp),
    ) {
        if (label.isNotBlank()) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.primary,
                style = if (touchMode) mobileType.chip else MaterialTheme.typography.labelLarge,
            )
        }
        Text(
            text = title,
            style = if (touchMode) mobileType.cardTitle else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            // 触摸模式允许两行：窄屏 2–3 列时站名/分类名不至于只剩首字。
            maxLines = if (touchMode) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            color = TvColors.TextSecondary,
            style = if (touchMode) mobileType.secondary else MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlatformLiveImageCard(
    title: String,
    subtitle: String,
    imageUrl: String,
    onClick: () -> Unit,
    favorite: Boolean? = null,
    onFavoriteClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.medium
    val touchMode = LocalTouchMode.current
    val mobileType = LocalMobileTypography.current
    // 触摸模式：横向封面 + 封面右上角收藏星，文字占满卡宽。
    val hasFavorite = favorite != null && onFavoriteClick != null
    // 图片卡的封面 contentDescription 与标题/副标题是分开的节点；整卡合并播报。
    val cardLabel = if (subtitle.isBlank()) title else "$title，$subtitle"
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // 触摸模式按实测卡宽选档位：4 列房间卡（约 76–104dp）用 titleSmall，2 列卡用 titleMedium；
        // 副标题统一不低于 labelMedium，避免 labelSmall 在窄卡上小到看不清。
        val narrowCard = maxWidth < 132.dp
        Column(
            modifier = modifier
                .fillMaxWidth()
                .tvFocusScale(shape = shape)
                .clip(shape)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .background(if (focused) TvColors.SurfaceRaised else MaterialTheme.colorScheme.surface)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = cardLabel }
                .focusable(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (touchMode) 1.15f else 1.7778f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        imageLoader = com.tvbox.app.ui.components.rememberTvImageLoader(),
                    )
                } else {
                    Text(
                        text = "直播",
                        modifier = Modifier.align(Alignment.Center),
                        color = TvColors.TextSecondary,
                    )
                }
                if (touchMode && hasFavorite) {
                    PlatformLiveFavoriteStar(
                        favorite = favorite,
                        onFavoriteClick = onFavoriteClick,
                        title = title,
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                        size = 26.dp,
                    )
                }
            }
            Text(
                text = title,
                modifier = Modifier.padding(
                    start = if (touchMode) 8.dp else 12.dp,
                    top = if (touchMode) 6.dp else 10.dp,
                    end = if (touchMode || favorite == null) (if (touchMode) 8.dp else 12.dp) else 62.dp,
                ),
                style = when {
                    !touchMode -> MaterialTheme.typography.titleSmall
                    narrowCard -> mobileType.cardTitle
                    else -> mobileType.sectionTitle
                },
                fontWeight = if (touchMode) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (touchMode) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle.ifBlank { "正在直播" },
                modifier = Modifier.padding(
                    start = if (touchMode) 8.dp else 12.dp,
                    top = 2.dp,
                    end = if (touchMode || favorite == null) (if (touchMode) 8.dp else 12.dp) else 62.dp,
                    bottom = if (touchMode) 7.dp else 12.dp,
                ),
                color = TvColors.TextSecondary,
                // 12sp 的 labelSmall 在 4 列窄卡上不可读；触摸模式统一用 13sp 次级文字作为下限。
                style = if (touchMode) mobileType.secondary else MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!touchMode && hasFavorite) {
            PlatformLiveFavoriteStar(
                favorite = favorite,
                onFavoriteClick = onFavoriteClick,
                title = title,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                size = 44.dp,
            )
        }
    }
}

@Composable
private fun PlatformLiveFavoriteStar(
    favorite: Boolean,
    onFavoriteClick: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp,
) {
    var starFocused by remember { mutableStateOf(false) }
    val touchMode = LocalTouchMode.current
    val mobileType = LocalMobileTypography.current
    // 触控热区至少 48dp（手机端视觉仍是 26dp），满足最小可点击尺寸。
    val touchTarget = if (size < 48.dp) 48.dp else size
    Box(
        modifier = modifier
            .size(touchTarget)
            .onFocusChanged { starFocused = it.isFocused || it.hasFocus }
            .semantics {
                contentDescription = if (favorite) "取消收藏 $title" else "收藏 $title"
                stateDescription = if (favorite) "已收藏" else "未收藏"
            }
            .clickable(role = Role.Button, onClick = onFavoriteClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(MaterialTheme.shapes.small)
                .background(if (starFocused) MaterialTheme.colorScheme.primary else Color(0xCC101010))
                .border(
                    width = if (starFocused) 2.dp else 0.dp,
                    color = if (starFocused) TvColors.FocusRing else Color.Transparent,
                    shape = MaterialTheme.shapes.small,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (favorite) "★" else "☆",
                color = if (starFocused) MaterialTheme.colorScheme.onPrimary else Color.White,
                style = if (touchMode) mobileType.cardTitle else MaterialTheme.typography.headlineSmall,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlatformLivePlayerScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val room = state.platformLiveRooms.getOrNull(state.platformLiveRoomIndex)
    if (room == null) {
        PageSurface { padding ->
            ErrorState(
                message = "未选择直播间",
                onRetry = { actions.goBack() },
                modifier = Modifier.padding(padding),
            )
        }
        return
    }
    KeepScreenOnWhileVisible()
    val stream = state.platformLiveStream?.takeIf {
        it.channelId == room.id && it.activeCandidateOrNull?.url?.isNotBlank() == true
    }
    val isFavorite = remember(state.platformLiveFavorites, room.id) {
        state.platformLiveFavorites.any { it.id == room.id }
    }
    val proxyStarting = false
    val lifecycleOwner = LocalLifecycleOwner.current
    val playbackUrl = stream?.activeCandidateOrNull?.url
    val context = androidx.compose.ui.platform.LocalContext.current
    // 与首页/设置/点播播放器统一：按生效设备模式决定触摸或电视布局，
    // 手动「强制电视」在带触摸屏的平板/模拟器上也要真正使用电视布局。
    val isMobile = state.effectiveDeviceMode == com.tvbox.app.domain.DeviceMode.Mobile
    val activity = remember(context) { context.findActivity() }
    // 全屏按钮按「当前真实方向」切换，而不是翻转一个本地布尔量：进入页面时屏幕可能
    // 已被系统/传感器旋到横屏，本地量仍为 false，首次点击会误锁竖屏；物理旋转后同样失步。
    val configuration = LocalConfiguration.current
    val isPortraitNow = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    val initialRequestedOrientation = remember(activity) { activity?.requestedOrientation }
    if (isMobile) {
        // 手机模式直播播放页沉浸全屏，退出时恢复系统栏与屏幕方向。
        FullscreenWhilePlayingPageVisible(activity)
        // 默认进播放页直接横屏全屏（跳过竖屏小窗）；设置「进入播放器方向」选竖屏时改为竖屏进入。
        // 锁向放在独立 DisposableEffect 里：onDispose 恢复 initialRequestedOrientation，
        // 即使用户在播放中途用方向按钮切回竖屏，退出仍回到进入前的方向设置。
        val enterOrientation = state.appSettings.playerEnterOrientation
        val entryOrientation = when (enterOrientation) {
            com.tvbox.app.domain.PlayerEnterOrientation.Portrait ->
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        DisposableEffect(activity, entryOrientation) {
            if (activity != null && activity.requestedOrientation != entryOrientation) {
                activity.requestedOrientation = entryOrientation
            }
            onDispose { }
        }
    }
    // initialRequestedOrientation 是 remember(activity) 的固定快照，显式放进 key：
    // 即使活动实例/快照发生变化，旧 effect 也先按旧快照恢复，再由新 effect 接管。
    DisposableEffect(activity, initialRequestedOrientation) {
        onDispose {
            activity?.requestedOrientation =
                initialRequestedOrientation ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    val decoderStrategy = state.appSettings.effectiveDecoderStrategy()
    val audioOutputMode = state.appSettings.audioOutputMode
    val player = rememberManagedExoPlayerOrNull(
        playbackUrl,
        stream?.headers,
        decoderStrategy,
        audioOutputMode,
    ) { context ->
        val targetUrl = playbackUrl
        if (stream == null || targetUrl.isNullOrBlank()) {
            null
        } else {
            val resolved = stream
            // 连续代理在上游 EOF / 计划内切换期间会有短暂的「本地无数据」窗口；
            // 20s 读超时会把「代理正在静默续流」误判成读失败并触发重建播放器，
            // 正好抵消代理「一条永不结束的本地流」的设计。走代理时放宽到 60s，
            // 真正的上游半开连接由 Go 侧 15s 空闲读超时负责断开重连。
            val usesProxy = false
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(if (usesProxy) 60_000 else 20_000)
            // User-Agent 属于 ExoPlayer 受限请求头，必须走 setUserAgent，其余（Referer/Cookie）走通用请求头。
            val (platformUserAgent, otherHeaders) = resolved.headers.partitionUserAgent()
            platformUserAgent?.takeIf { it.isNotBlank() }?.let { dataSourceFactory.setUserAgent(it) }
            if (otherHeaders.isNotEmpty()) {
                dataSourceFactory.setDefaultRequestProperties(otherHeaders)
            }
            android.util.Log.d(
                PLATFORM_LIVE_LOG_TAG,
                "【构建播放器】room=${room.title}(${room.id}), site=${room.site}, url=${resolved.activeCandidateOrNull?.url?.substringBefore('?')}, localUrl=${targetUrl.substringBefore('?')}, quality=${resolved.quality}, protocol=${resolved.protocol}, headerNames=${logSafeHeaderNames(resolved.headers)}, activeCdn=${resolved.activeCandidateOrNull?.cdn.orEmpty()}, candidates=${resolved.candidates.size}"
            )
            buildManagedExoPlayer(context, decoderStrategy, audioOutputMode = audioOutputMode) { builder ->
                builder.setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            }
        }
    }
    // 系统媒体键/耳机线控在应用未获焦时也能控制平台直播播放。
    rememberPlayerMediaSession(player = player)
    // 解码策略变化会重建播放器：重连当前频道/线路时提示一次（地址变化属正常换流，不提示）。
    val lastPlayerStrategy = remember { mutableStateOf(decoderStrategy) }
    LaunchedEffect(player) {
        if (player == null) return@LaunchedEffect
        if (lastPlayerStrategy.value != decoderStrategy) {
            lastPlayerStrategy.value = decoderStrategy
            android.widget.Toast.makeText(context, "解码器已切换，正在重连当前频道", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    // 控件显隐/自动隐藏/返回层级统一走共享状态；平台直播保留自己的房间与候选语义。
    val chromeTouchMode = LocalTouchMode.current
    val chrome = remember { PlayerChromeState(initialVisible = true, touchMode = chromeTouchMode) }
    val playerFocusRequester = chrome.rootFocus

    // 竖滑调音量/亮度：与手机电视直播页共用 PlayerTouchGestureHandler，保持两个直播页
    // 手感一致。TV 端不挂触摸监听（isMobile=false 时 capabilities 全关），仅手机生效。
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    // 竖滑会直接改写 Window 亮度，退出播放器必须恢复进入前的设置。
    val initialScreenBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    var gesturePrompt by remember { mutableStateOf<String?>(null) }
    var gesturePromptNonce by remember { mutableIntStateOf(0) }
    PromptTimer(nonce = gesturePromptNonce, hideDelayMs = 1_200L) {
        gesturePrompt = null
    }
    val touchHandler = remember(activity, audioManager) {
        PlayerTouchGestureHandler(
            activity = activity,
            audioManager = audioManager,
            capabilities = PlayerTouchCapabilities(
                seekDrag = false,
                doubleTapSeek = false,
                longPressSpeed = false,
                verticalSwipeEnabled = isMobile && state.appSettings.playerGesturesEnabled,
                verticalSwipeLoose = true,
                leftBrightnessEnabled = state.appSettings.gestureLeftBrightnessEnabled,
                rightVolumeEnabled = state.appSettings.gestureRightVolumeEnabled,
                sensitivity = state.appSettings.gestureSensitivity,
                gestureLockEnabled = state.appSettings.gestureLockEnabled,
                pinchZoomEnabled = false,
            ),
            callbacks = PlayerTouchCallbacks(
                isLocked = { chrome.locked },
                currentPositionMs = { 0L },
                durationMs = { null },
                onToggleControls = {},
                onLockedTap = {},
                onPlaybackToggle = {},
                onSeekBy = { _, _ -> },
                onSeekDragPreview = { _, _ -> },
                onSeekDragCommit = {},
                onBrightnessChanged = { _, _ -> },
                onVolumeChanged = { _, _ -> },
                onLongPressStart = {},
                onLongPressEnd = {},
            ),
        )
    }
    SideEffect {
        // 手机端启用竖滑（左亮度右音量），横屏全屏同样可用；其余手势关闭。
        touchHandler.capabilities = PlayerTouchCapabilities(
            seekDrag = false,
            doubleTapSeek = false,
            longPressSpeed = false,
            verticalSwipeEnabled = isMobile && state.appSettings.playerGesturesEnabled,
            verticalSwipeLoose = true,
            leftBrightnessEnabled = state.appSettings.gestureLeftBrightnessEnabled,
            rightVolumeEnabled = state.appSettings.gestureRightVolumeEnabled,
            sensitivity = state.appSettings.gestureSensitivity,
            gestureLockEnabled = state.appSettings.gestureLockEnabled,
            pinchZoomEnabled = false,
        )
        touchHandler.callbacks = PlayerTouchCallbacks(
            isLocked = { chrome.locked },
            currentPositionMs = { 0L },
            durationMs = { null },
            onToggleControls = {
                if (chrome.panel != PlayerPanel.None) chrome.closePanel() else chrome.toggle()
            },
            onLockedTap = {},
            onPlaybackToggle = {},
            onSeekBy = { _, _ -> },
            onSeekDragPreview = { _, _ -> },
            onSeekDragCommit = {},
            onBrightnessChanged = { _, percent ->
                gesturePrompt = "亮度 $percent%"
                gesturePromptNonce++
            },
            onVolumeChanged = { volume, maxVolume ->
                gesturePrompt = "音量 $volume/$maxVolume"
                gesturePromptNonce++
            },
            onLongPressStart = {},
            onLongPressEnd = {},
        )
    }
    DisposableEffect(touchHandler, activity, initialScreenBrightness) {
        onDispose {
            touchHandler.release()
            // 不按 isMobile 分支跳过：设备模式可能在亮度和手势生效中途切换（插拔 HDMI /
            // 设置变更），用 effect 创建时的旧 isMobile 判断会直接跳过恢复，把亮度留在修改值。
            // 恢复成进入页面时的原值在 TV 模式也是幂等的，统一无条件恢复。
            activity?.window?.restoreScreenBrightness(initialScreenBrightness)
        }
    }
    // 播放信息只在面板打开时采样，关闭即停。
    val diagnostics = rememberPlayerDiagnostics(player, chrome.panel == PlayerPanel.Info)
    val session = rememberPlaybackSession()
    BindPlaybackSession(session, player)
    HardwareDecoderFallbackToast()
    // 候选/地址变化时重建快照，保持原 playerState 的重置语义。
    val playbackHost = rememberPlaybackHostOrNull(
        player,
        resetKey = stream?.url to stream?.safeActiveCandidateIndex,
    )
    var playbackError by remember(stream?.url, stream?.safeActiveCandidateIndex) { mutableStateOf<String?>(null) }
    // 网页遥控：平台直播无 seek/倍速/循环语义，仅登记元信息与播放宿主，供 /remote 状态与播放/暂停使用。
    rememberRemotePlaybackRegistration(
        host = playbackHost,
        control = object : RemotePlaybackRegistry.RemoteControl {
            override fun seekTo(positionMs: Long) = Unit
            override fun setSpeed(speed: Float) = Unit
            override fun setRepeat(enabled: Boolean) = Unit
        },
        title = room.title,
        subtitle = listOf(room.anchor, room.site.uppercase()).filter { it.isNotBlank() }.joinToString(" / "),
        posterUrl = room.cover.takeIf { it.isNotBlank() },
        speed = state.playerSpeed,
    )
    // 投屏（仅手机端）：必须投平台源地址；对话框里在点击设备时动态取当前流地址。
    val castController = rememberCastController(
        onNotice = { text -> android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show() },
        onCastStopped = { player?.let { session.play(it) } },
    )
    // 共享看门狗：首帧超时与出帧后卡死同一套判定；候选/地址变化时重建计时。
    // 走连续代理时放宽阈值：代理的短段退避（斗鱼上限 8s）+ 重新解析可能超过
    // 默认 4s stall，过早触发 recoverPlatformLiveChannel 会重建播放器，
    // 反而把代理内部的无缝续流变成一次可见重连。上游真卡死由 Go 侧 15s
    // 空闲读超时 + 播放器 60s 读超时兜底。
    val proxyWrapped = false
    // 任务2/3 音视频重同步：软卡顿（位置静止但缓冲充足）时先不重建整条线，而是连续达到阈值后
    // 做一次 seekTo(currentPosition) 走 CLOSEST_SYNC 重新对齐解码时钟。该重同步只动播放时钟，
    // 不清缓存、不重新解析，避免把代理内部的无缝续流升级成可见重连。候选/地址变化时随看门狗重建计数。
    var softStallResyncCount by remember(stream?.url, stream?.safeActiveCandidateIndex, proxyWrapped) {
        mutableStateOf(0)
    }
    var playbackWatchdog by remember(stream?.url, stream?.safeActiveCandidateIndex, proxyWrapped) {
        mutableStateOf(
            if (proxyWrapped) {
                // 两段式卡顿（pure_live 思路）：曾推进过的流静止 4s 只提示"正在重连"，
                // 12s 才判硬卡死触发恢复。硬阈值 12s < Go 空闲读 15s，让 Go 代理先兜底。
                PlaybackWatchdog(
                    firstFrameTimeoutMs = 20_000L,
                    stallTimeoutMs = 12_000L,
                    softStallTimeoutMs = 4_000L,
                )
            } else {
                PlaybackWatchdog()
            }
        )
    }
    // 手机"全屏"：按房间记忆裁剪铺满；未记忆时回退设置里的全局默认值。
    val scaleContentKey = roomVideoScaleKey(room.site, room.id)
    val videoScaleMode = state.appSettings.resolveVideoScaleMode(scaleContentKey)
    // 弹幕：按平台接入官方弹幕长连接（斗鱼 STT / 虎牙 Tars），换房或退出即断开。
    // 创建/start/stop 必须留在 DisposableEffect 内：remember 的求值是组合副作用，
    // 重组或组合被取消时不会调用 dispose，容易重复建连或泄漏长连接。
    // key 用房间身份（site + id）而不是 client 实例，保证每台房间只启动一次，换房必定断开旧的。
    var danmakuClient by remember { mutableStateOf<com.tvbox.app.data.DanmakuClient?>(null) }
    DisposableEffect(room.site, room.id) {
        val client = com.tvbox.app.data.DanmakuClients.create(room.site, room.id)
        danmakuClient = client
        if (client != null) {
            android.util.Log.i(PLATFORM_LIVE_LOG_TAG, "【弹幕开启】site=${room.site}, room=${room.id}")
            client.start()
        }
        onDispose {
            client?.dispose()
            android.util.Log.i(PLATFORM_LIVE_LOG_TAG, "【弹幕关闭】room=${room.id}")
        }
    }
    // 用 rememberSaveable：手机横屏/切后台引起的重组不应把用户关掉的弹幕又打开。
    // 平台直播弹幕默认关闭（ANR 保守模式同样关闭，见 AnrConservativePolicy）：
    // 用户可在播放页手动开启；已保存的用户开关状态不强制改写。
    var danmakuEnabled by rememberSaveable(room.id) {
        mutableStateOf(false)
    }
    // 弹幕开关联动连接生命周期（PC-3）：danmakuEnabled 只控制 overlay 渲染，连接本身
    // 必须跟随开关——关 = close()（停 WebSocket/心跳/重连，弱盒不再白养长连接），
    // 开 = start()（close 后同实例可重启，接口 KDoc 保证）。danmakuClient 换房重建时
    // 按当前开关对齐；start() 自身幂等（已连接时直接返回），重复调用安全。
    LaunchedEffect(danmakuClient, danmakuEnabled) {
        val client = danmakuClient ?: return@LaunchedEffect
        if (danmakuEnabled) client.start() else client.close()
    }

    // 播放器监听器只在 player 变化时重建，但日志里要记录当前的线路/URL/画面模式；
    // 用 rememberUpdatedState 避免按值捕获建播放器那一刻的旧值。
    val currentPlaybackUrl by rememberUpdatedState(playbackUrl)
    val currentStream by rememberUpdatedState(stream)
    val currentVideoScaleMode by rememberUpdatedState(videoScaleMode)
    DisposableEffect(player) {
        if (player == null) {
            onDispose { }
        } else {
            val listener = object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    CrashHandler.recordOperation(
                        "platformLive.onPlayerError",
                        "room=${room.id} code=${error.errorCode} site=${room.site}",
                    )
                    android.util.Log.e(
                        PLATFORM_LIVE_LOG_TAG,
                        "【平台直播错误】room=${room.id}, title=${room.title}, code=${error.errorCode}, name=${error.errorCodeName}, msg=${logSafeText(error.message)}, url=${logSafeUrl(currentPlaybackUrl)}, sourceUrl=${logSafeUrl(currentStream?.url)}, activeCdn=${currentStream?.activeCandidate?.cdn}, candidateIndex=${currentStream?.activeCandidateIndex}/${currentStream?.candidates?.size}"
                    )
                    if (!session.canPlay) return
                    // 不展示 ExoPlayer 原始异常文本，统一为可读提示。
                    playbackError = "播放失败，正在尝试恢复"
                    chrome.bump()
                    actions.recoverPlatformLiveChannel(LiveLineFallbackReason.Error)
                }

                override fun onRenderedFirstFrame() {
                    playbackWatchdog.onFirstFrameRendered(System.currentTimeMillis())
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    // 分辨率变化是虎牙/斗鱼重连换流的常见征兆（同源可能从 1920x1080 翻到 1280x720），
                    // 单独记一条日志便于定位“画面卡一下/闪一下”的根因。
                    android.util.Log.d(
                        PLATFORM_LIVE_LOG_TAG,
                        "【视频尺寸】w=${videoSize.width}, h=${videoSize.height}, pixelRatio=${videoSize.pixelWidthHeightRatio}, mode=${currentVideoScaleMode.storageKey}, url=${logSafeUrl(currentPlaybackUrl)}",
                    )
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    val name = when (playbackState) {
                        Player.STATE_IDLE -> "IDLE"
                        Player.STATE_BUFFERING -> "BUFFERING"
                        Player.STATE_READY -> "READY"
                        Player.STATE_ENDED -> "ENDED"
                        else -> "UNKNOWN"
                    }
                    android.util.Log.d(
                        PLATFORM_LIVE_LOG_TAG,
                        "【状态】$name, playWhenReady=${player.playWhenReady}, buffered=${player.bufferedPercentage}%, url=${logSafeUrl(currentPlaybackUrl)}"
                    )
                    if (playbackState == Player.STATE_READY) {
                        // 画面恢复即清除失败提示：重解析得到同一地址时 effect 不会重跑，避免提示常驻。
                        playbackError = null
                        // 画面恢复即认为当前 CDN 健康，清零自动恢复计数，避免周期性关流被累积成"换线路"。
                        actions.notifyPlatformLivePlaybackReady()
                    }
                }
            }
            player.addListener(listener)
            onDispose {
                player.removeListener(listener)
            }
        }
    }

    LaunchedEffect(player, playbackUrl) {
        val targetUrl = playbackUrl
        if (player == null || stream == null || targetUrl.isNullOrBlank()) return@LaunchedEffect
        android.util.Log.d(
            PLATFORM_LIVE_LOG_TAG,
            "【开始播放】room=${room.title}(${room.id}), site=${room.site}, url=${logSafeUrl(targetUrl)}, sourceUrl=${logSafeUrl(stream.activeCandidateOrNull?.url)}, quality=${stream.quality}, protocol=${stream.protocol}, activeCdn=${stream.activeCandidateOrNull?.cdn.orEmpty()}, candidateIndex=${stream.safeActiveCandidateIndex}/${stream.candidates.size}, 画面比例=${videoScaleMode.storageKey}"
        )
        playbackError = null
        chrome.bump()
        playbackWatchdog.onSourceRequested(System.currentTimeMillis())
        player.setMediaItem(MediaItem.fromUri(targetUrl))
        player.prepare()
        session.preparePlayback(player)
    }

    // 周期性播放健康采样（每 10s）：汇总分辨率、解码/丢弃帧、缓冲、码率、当前线路，
    // 直接用于监控虎牙/斗鱼“卡顿/重连换流/重复画面”等问题，无需进播放信息面板。
    // 退到后台时由 repeatOnLifecycle 自动暂停，避免无意义的定时唤醒与日志刷屏。
    // player 必须进 key：切解码策略/重建播放器后，旧实现会继续持有并轮询已 release 的
    // ExoPlayer，既泄漏对象也让健康采样永远作用在新播放器之外。
    LaunchedEffect(player, lifecycleOwner) {
        if (player == null) return@LaunchedEffect
        // 解码丢帧看门狗的窗口基线：记录上次采样的渲染/丢弃帧计数，差值即本窗口增量。
        var lastRendered: Long = -1L
        var lastDropped: Long = -1L
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(10_000L)
                // player 为 val 且上方已做非空判断，智能转换在此仍有效，无需 Elvis。
                val p = player
                val size = p.videoSize
                val counters = p.videoDecoderCounters
                // gomobile 生成的 getter 是弱化的 Number 类型，这里显式收敛成 Long，
                // 否则下方算术运算会被推断成 Number & Comparable<*> 导致编译失败。
                val rendered: Long = counters?.renderedOutputBufferCount?.toLong() ?: -1L
                val dropped: Long = counters?.droppedBufferCount?.toLong() ?: -1L
                val skippedOut: Long = counters?.skippedOutputBufferCount?.toLong() ?: -1L
                val maxDropped: Long = counters?.maxConsecutiveDroppedBufferCount?.toLong() ?: -1L
                val bufferedMs = (p.bufferedPosition - p.currentPosition).coerceAtLeast(0L)
                android.util.Log.d(
                    PLATFORM_LIVE_LOG_TAG,
                    "【播放健康】room=${room.id}, ${size.width}x${size.height}, rendered=$rendered, dropped=$dropped, skippedOut=$skippedOut, maxDropped=$maxDropped, bufferedMs=$bufferedMs, posMs=${p.currentPosition}, playWhenReady=${p.playWhenReady}, cdn=${stream?.activeCandidate?.cdn.orEmpty()}, 画面比例=${videoScaleMode.storageKey}"
                )
                // 窗口增量丢帧率 → 弱设备解码降档（见 TvBoxViewModel.notifyPlatformLiveDecodeHealth）。
                // 换流/重解析会把解码器计数清零，出现负增量时重置基线跳过本窗口。
                val renderedDelta = if (rendered >= 0) rendered - lastRendered.coerceAtLeast(0L) else -1L
                val droppedDelta = if (dropped >= 0) dropped - lastDropped.coerceAtLeast(0L) else -1L
                lastRendered = rendered
                lastDropped = dropped
                if (renderedDelta >= 0 && droppedDelta >= 0) {
                    actions.notifyPlatformLiveDecodeHealth(renderedDelta, droppedDelta)
                }
            }
        }
    }

    // 控制条与角标显示 4 秒后自动隐藏，点击画面可再次唤出（与电视直播页一致）。
    PlayerChromeAutoHide(
        chrome,
        playing = playbackHost?.status?.playWhenReady == true,
        autoHideMs = PLATFORM_LIVE_BADGE_HIDE_DELAY_MS,
    )

    LaunchedEffect(playbackHost?.status?.playbackState, player, playbackUrl, session.canPlay) {
        if (player == null || stream == null || !session.canPlay) return@LaunchedEffect
        if (playbackHost?.status?.playbackState == Player.STATE_ENDED) {
            // 虎牙等平台的 FLV 带签名有效期，到点被服务端正常关闭 → 属于 Ended，
            // 应重新解析拿新地址（沿用当前 CDN），不能当成 CDN 故障去轮换线路。
            PlayerLog.w(PLATFORM_LIVE_LOG_TAG, "【播放结束】room=${room.id}, 判定为流被关闭，走同线路重解析")
            actions.recoverPlatformLiveChannel(LiveLineFallbackReason.Ended)
        }
    }

    // 共享看门狗：覆盖「取流/建源 → 首帧」整段与出帧后卡死；平台直播仍使用自己的 FLV 续流代理。
    LaunchedEffect(player, playbackUrl, lifecycleOwner, playbackWatchdog) {
        if (player == null) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            playbackWatchdog.onPaused()
            while (true) {
                delay(1_000L)
                val now = System.currentTimeMillis()
                val failure = playbackWatchdog.checkFirstFrame(
                    nowMs = now,
                    playWhenReady = player.playWhenReady && session.canPlay,
                ) ?: playbackWatchdog.onProgressSample(
                    PlaybackProgressSample(
                        isPlaying = player.playWhenReady,
                        positionMs = player.currentPosition,
                        nowMs = now,
                        // 缓冲前瞻参与 slack 判定：位置虽未推进但缓冲充足时视为正常缓冲。
                        // renderedFrames 不传（ExoPlayer 无稳定公开帧计数 API），以位置推进为准。
                        bufferedAheadMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L),
                        engineBuffering = player.playbackState == androidx.media3.common.Player.STATE_BUFFERING,
                    )
                )
                if (failure != null) {
                    if (failure.kind == PlaybackFailureKind.StallSoft) {
                        // 软卡顿：曾推进过的流短暂静止。不重建播放器、不触发 recover——代理内部的
                        // 短段/预建交接通常会在数秒内自行续上。但若连续多个采样窗口仍未恢复（累计
                        // 到阈值），先做一次 seekTo(currentPosition) 强制重对齐解码时钟（Media3 seek
                        // 走 CLOSEST_SYNC），给流一次"原地续上"的机会；只有重同步后仍卡才升级为硬恢复。
                        softStallResyncCount++
                        if (softStallResyncCount >= PLATFORM_LIVE_SOFT_STALL_RESYNC_THRESHOLD) {
                            softStallResyncCount = 0
                            val p = player
                            runCatching {
                                val resumePos = p.currentPosition
                                android.util.Log.i(
                                    PLATFORM_LIVE_LOG_TAG,
                                    "【音视频重同步】room=${room.id}, activeCdn=${stream?.activeCandidate?.cdn}, seekTo=$resumePos (CLOSEST_SYNC 强制重对齐)",
                                )
                                p.seekTo(resumePos)
                            }.onFailure { t ->
                                android.util.Log.w(PLATFORM_LIVE_LOG_TAG, "【音视频重同步失败】${t.message}")
                            }
                        } else {
                            android.util.Log.i(
                                PLATFORM_LIVE_LOG_TAG,
                                "【软卡顿】room=${room.id}, activeCdn=${stream?.activeCandidate?.cdn}, elapsedMs=${failure.elapsedMs}, 软卡顿计数 $softStallResyncCount/$PLATFORM_LIVE_SOFT_STALL_RESYNC_THRESHOLD，仅提示不恢复",
                            )
                        }
                        playbackError = "直播连接中断，正在重连…"
                        chrome.bump()
                        continue
                    }
                    android.util.Log.w(
                        PLATFORM_LIVE_LOG_TAG,
                        "【看门狗触发】kind=${failure.kind}, room=${room.id}, activeCdn=${stream?.activeCandidate?.cdn}, candidateIndex=${stream?.activeCandidateIndex}, elapsedMs=${failure.elapsedMs}",
                    )
                    playbackError = when (failure.kind) {
                        PlaybackFailureKind.FirstFrameTimeout -> "直播连接较慢，正在重新获取播放地址"
                        PlaybackFailureKind.Stalled -> "直播连接中断，正在重新获取播放地址"
                        PlaybackFailureKind.SourceFailed -> "播放失败，正在尝试恢复"
                        PlaybackFailureKind.StallSoft -> "直播连接中断，正在重连…" // 上面已 continue，理论不可达
                        PlaybackFailureKind.ParseFailed -> "播放地址解析失败，正在尝试恢复"
                        PlaybackFailureKind.SourceInvalid -> "播放地址已失效，正在尝试恢复"
                    }
                    chrome.bump()
                    actions.recoverPlatformLiveChannel(LiveLineFallbackReason.Stall)
                }
                // 任务2/3 音视频重同步（实现说明）：AvResyncController 设计为按 |audio-video| 漂移触发，
                // 但 Media3 1.10.1 的 Player 只暴露单一 currentPlaybackPosition，未公开 per-stream
                // 音频/视频分离位置（player.audioPosition 不存在），FLV 平台直播也无 live window，
                // Kotlin 侧取不到可靠的音/视频分离漂移信号，故不臆造 audioPositionMs/videoPositionMs。
                // 实际落地的重同步路径见上方软卡顿分支：连续软卡顿达到阈值后 seekTo(currentPosition)
                // 走 CLOSEST_SYNC 强制重对齐解码时钟（不重建播放器、不清缓存），对应 Controller 文档
                // 里"触发一次强制重同步"的动作语义；真正的音/视频分离漂移自愈仍交由 Go 代理侧音频回拉，
                // 或升级 media3 后用 audioPosition/currentLiveOffset 实现。
            }
        }
    }

    // 触摸模式不抢焦点，避免手机端出现焦点框/抢占触摸控件；与本文件其它列表页一致。
    // TV 模式逐帧重试，避免播放器根节点首帧尚未挂载时焦点悬空、遥控按键无人接收。
    LaunchedEffect(Unit) {
        if (isMobile) return@LaunchedEffect
        for (attempt in 0..4) {
            if (runCatching { playerFocusRequester.requestFocus() }.getOrDefault(false)) break
            withFrameNanos { }
        }
    }

    // 自动/手动切换线路的结果必须有明确可见提示：仅靠 2 秒角标在电视端几乎看不到。
    LaunchedEffect(state.platformLiveNotice) {
        val notice = state.platformLiveNotice ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, notice, android.widget.Toast.LENGTH_SHORT).show()
        android.util.Log.i(PLATFORM_LIVE_LOG_TAG, "【线路提示】$notice")
        chrome.bump()
        actions.consumePlatformLiveNotice()
    }

    // #3 少用弹出层：URL 不再单独开一层全屏浮层，改为在线路面板内展开/收起。
    // 原先"线路面板 → 查看完整 URL"要连开两层，返回键也要按两次，既挡画面又费操作。
    var showUrlInPanel by remember { mutableStateOf(false) }
    var showLineControl by remember { mutableStateOf(false) }
    // 确认键打开的「节目列表」：列出当前分类下的房间（带封面图），与电视直播的频道列表同语义。
    var showRoomList by remember { mutableStateOf(false) }
    // 页面级浮层打开期间不自动隐藏控件，否则列表还没选完按钮就消失了。
    LaunchedEffect(showRoomList, showLineControl) {
        chrome.holdVisible = showRoomList || showLineControl
    }
    // 返回键逐层收起页面浮层：节目列表 → URL 浮层 → 候选线路浮层 → 调试面板 → 退出；
    // 不额外增加“先隐藏控件”一层。节目列表是最上层，必须排第一。
    val dismissRoomList: () -> Boolean = {
        if (showRoomList) {
            showRoomList = false
            true
        } else {
            false
        }
    }
    val dismissLineControl: () -> Boolean = {
        if (showLineControl) {
            showLineControl = false
            showUrlInPanel = false
            true
        } else {
            false
        }
    }
    val chromeExtraDismiss = listOf(dismissRoomList, dismissLineControl)
    val handleChromeBack: () -> Unit = {
        performPlayerChromeBack(
            state = chrome,
            onExit = { actions.goBack() },
            dismissControls = false,
            extraDismiss = chromeExtraDismiss,
        )
    }
    PlayerChromeBackHandler(
        state = chrome,
        onExit = { actions.goBack() },
        dismissControls = false,
        extraDismiss = chromeExtraDismiss,
    )
    // 播放器统一按钮行：线路、弹幕、调试监控全部走同一个模型、同一排、同样式。
    // 手机由 PlayerChrome 渲染成与「画面/信息/地址」同排的 MobileChip；
    // 电视由页面底部的同款 ControlButton 排渲染。确认键不再直接弹线路。
    val liveActions = buildList {
        if (stream?.hasCandidates == true) {
            add(
                PlayerChromeAction(
                    label = "线路",
                    onClick = { showLineControl = true; chrome.bump() },
                )
            )
        }
        if (state.platformLiveRooms.isNotEmpty()) {
            add(
                PlayerChromeAction(
                    label = "节目",
                    onClick = { showRoomList = true; chrome.bump() },
                )
            )
        }
        if (player != null) {
            add(
                PlayerChromeAction(
                    label = "重连",
                    onClick = {
                        actions.reconnectPlatformLiveChannel()
                        chrome.bump()
                    },
                )
            )
        }
        if (danmakuClient != null) {
            add(
                PlayerChromeAction(
                    label = if (danmakuEnabled) "弹幕·开" else "弹幕",
                    primary = danmakuEnabled,
                    onClick = { danmakuEnabled = !danmakuEnabled; chrome.bump() },
                )
            )
        }
        // 电视端解码策略快捷切换（自适应 → 硬解 → 软解）：换策略会重建播放器并重连当前频道。
        if (!isMobile) {
            add(
                PlayerChromeAction(
                    label = "解码:${decoderStrategy.displayName}",
                    onClick = {
                        val next = com.tvbox.app.domain.DecoderStrategy.entries[
                            (decoderStrategy.ordinal + 1) % com.tvbox.app.domain.DecoderStrategy.entries.size,
                        ]
                        actions.updateDecoderStrategy(next)
                        chrome.bump()
                    },
                )
            )
        }
    }
    // 电视平台直播不渲染底部可聚焦控制栏（遥控直接切线路/房间/面板，底栏焦点永远抢不到键），
    // 把底栏独有的「弹幕」「解码」入口收进设置面板；手机仍保留触摸底栏。
    val liveSettingsActions = if (isMobile) {
        emptyList()
    } else {
        buildList {
            if (danmakuClient != null) {
                add(
                    PlayerChromeAction(
                        label = "弹幕",
                        description = if (danmakuEnabled) "当前：开，确认关闭弹幕" else "当前：关，确认开启弹幕",
                        onClick = { danmakuEnabled = !danmakuEnabled; chrome.bump() },
                    )
                )
            }
            add(
                PlayerChromeAction(
                    label = "解码",
                    description = "当前：${decoderStrategy.displayName}，确认切换下一档并重连",
                    onClick = {
                        val next = com.tvbox.app.domain.DecoderStrategy.entries[
                            (decoderStrategy.ordinal + 1) % com.tvbox.app.domain.DecoderStrategy.entries.size,
                        ]
                        actions.updateDecoderStrategy(next)
                        chrome.bump()
                    },
                )
            )
        }
    }
    val lineListState = rememberLazyListState()
    val lineFocusRequester = remember { FocusRequester() }
    var focusedCandidateIndex by remember { mutableStateOf(-1) }
    // 回焦门控：只有「浮层刚关闭」这一次转变才把焦点拉回播放器根。
    // 该 effect 同时以候选线切换/列表大小变化为 key——浮层关闭后若后台自动换线
    // 再次触发，无条件的抢焦会把焦点从用户已移到的控件（如控制栏按钮）上夺走。
    var lineControlWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showLineControl, stream?.safeActiveCandidateIndex, stream?.candidates?.size) {
        if (!showLineControl) {
            if (lineControlWasOpen) {
                lineControlWasOpen = false
                // 关闭浮层后焦点回到播放器根节点，避免焦点遗留在已移除的候选行上。
                for (attempt in 0..4) {
                    if (runCatching { playerFocusRequester.requestFocus() }.getOrDefault(false)) break
                    withFrameNanos { }
                }
            }
            return@LaunchedEffect
        }
        lineControlWasOpen = true
        val target = stream?.safeActiveCandidateIndex ?: 0
        val bounded = target.coerceIn(0, (stream?.candidates?.lastIndex ?: 0).coerceAtLeast(0))
        lineListState.scrollToItem(bounded)
        // scrollToItem 后行节点可能尚未挂载，逐帧重试避免首焦静默失败。
        for (attempt in 0..4) {
            withFrameNanos { }
            if (runCatching { lineFocusRequester.requestFocus() }.getOrDefault(false)) break
        }
    }
    LaunchedEffect(showRoomList) {
        if (!showRoomList) {
            // 节目列表（确认键浮层）关闭后焦点同样回到播放器根节点，
            // 否则焦点遗留在已移除的列表项上，遥控器 OK/上下键全部失效。
            for (attempt in 0..4) {
                if (runCatching { playerFocusRequester.requestFocus() }.getOrDefault(false)) break
                withFrameNanos { }
            }
        }
    }

    // 遥控键位统一到 UnifiedRemoteKeyRouter（替代旧 PlayerRoomKeyMap）：键码→动作由绑定表决定。
    val roomKeyMap = remember {
        UnifiedRemoteKeyRouter(
            mode = UnifiedRemoteKeyRouter.PlayerMode.Room,
            callbacks = UnifiedRemoteKeyRouter.Callbacks(
                onAction = { false },
                chrome = chrome,
                // 功能面板（设置/信息/地址）与页面浮层同属「浮层态」：打开期间路由惰性，按键交给焦点链。
                isOverlayVisible = { showLineControl || showRoomList || chrome.panel != PlayerPanel.None },
                onBack = handleChromeBack,
                // 节目列表/线路浮层打开时左右键仍切线路；只有功能面板打开时才让给焦点。
                isCandidateKeyAllowed = { showRoomList || showLineControl || chrome.panel == PlayerPanel.None },
            ),
        )
    }
    SideEffect {
        roomKeyMap.bindings = state.appSettings.remoteKeyBindings
        roomKeyMap.callbacks = UnifiedRemoteKeyRouter.Callbacks(
        onAction = { action ->
            when (action) {
                is UnifiedRemoteKeyRouter.Action.PreviousRoom -> {
                    actions.playPreviousPlatformLiveRoom()
                    true
                }

                is UnifiedRemoteKeyRouter.Action.NextRoom -> {
                    actions.playNextPlatformLiveRoom()
                    true
                }

                is UnifiedRemoteKeyRouter.Action.PreviousCandidate -> {
                    actions.playPreviousPlatformLiveCandidate()
                    true
                }

                is UnifiedRemoteKeyRouter.Action.NextCandidate -> {
                    actions.playNextPlatformLiveCandidate()
                    true
                }

                // 确认键打开「节目列表」；线路用左右键直接切换。
                is UnifiedRemoteKeyRouter.Action.OpenRoomList -> {
                    if (session.interrupted && player != null) {
                        session.play(player)
                        actions.reconnectPlatformLiveChannel()
                    } else {
                        showRoomList = true
                    }
                    true
                }

                is UnifiedRemoteKeyRouter.Action.Reconnect -> {
                    actions.reconnectPlatformLiveChannel()
                    true
                }

                // 播放/暂停键 = 标准暂停/恢复语义（此前与 OK 同义开列表）。
                is UnifiedRemoteKeyRouter.Action.TogglePlayback -> {
                    if (session.interrupted && player != null) {
                        session.play(player)
                        actions.reconnectPlatformLiveChannel()
                    } else if (player != null) {
                        session.pause(player)
                    }
                    true
                }

                // 设置键：打开功能面板；线路入口收进面板内（settingsLine），与 OK 唤出的节目列表互斥。
                is UnifiedRemoteKeyRouter.Action.OpenSettings -> {
                    showRoomList = false
                    showLineControl = false
                    chrome.openPanel(PlayerPanel.Settings)
                    true
                }

                // 停止键 / ESC：直接退出平台直播页，不经过「先收控件」链路。
                is UnifiedRemoteKeyRouter.Action.Exit -> {
                    actions.goBack()
                    true
                }

                is UnifiedRemoteKeyRouter.Action.OpenInfo -> {
                    chrome.openPanel(PlayerPanel.Info)
                    true
                }

                else -> false
            }
        },
        chrome = chrome,
        onBack = handleChromeBack,
        isOverlayVisible = { showLineControl || showRoomList || chrome.panel != PlayerPanel.None },
        isCandidateKeyAllowed = { showRoomList || showLineControl || chrome.panel == PlayerPanel.None },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocusRequester)
            .playerKeyInput(roomKeyMap, chrome)
            .focusable(),
    ) {
        if (player != null) {
            PlayerSurface(
                player = player,
                resizeMode = videoScaleMode,
                posterUrl = room.cover.takeIf { it.isNotBlank() },
                // 手机端把触摸交给共享手势处理器（单击唤出 + 竖滑亮度/音量）；
                // TV 端不挂监听，避免与遥控器焦点/按键逻辑冲突。
                configure = { view ->
                    if (isMobile) view.setOnTouchListener(touchHandler)
                },
            )
        }
        val activeDanmakuClient = danmakuClient
        if (danmakuEnabled && activeDanmakuClient != null) {
            // 弹幕层压在画面上方、控件下方：留出顶部角标与按钮的高度，避免遮挡。
            DanmakuOverlay(
                messages = activeDanmakuClient.messages,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = if (isMobile) 76.dp else 96.dp, start = 20.dp, end = 20.dp),
            )
        }
        if (isMobile && gesturePrompt != null) {
            // 竖滑亮度/音量提示：单击唤出已由 PlayerSurface 的 touchHandler 统一处理，
            // 这里只渲染手势反馈，不再叠加 pointerInput 覆盖层重复消费点击。
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Text(
                    text = gesturePrompt.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
        }
        if (session.interrupted && player != null) {
            ControlButton("继续播放", {
                session.play(player)
                actions.reconnectPlatformLiveChannel()
            }, Modifier.align(Alignment.Center))
        }
        if ((chrome.visible || state.platformLiveResolving || state.platformLiveError != null || playbackError != null) && !isMobile) {
            PlatformLivePlayerBadge(
                room = room,
                stream = stream,
                error = state.platformLiveError ?: playbackError,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(28.dp),
            )
        }
        run {
            PlayerChrome(
                state = chrome,
                data = PlayerChromeData(
                    title = stream?.title ?: room.title,
                    subtitle = state.platformLiveError
                        ?: playbackError
                        ?: stream?.let { resolved ->
                            buildString {
                                append(resolved.quality)
                                if (resolved.hasCandidates) {
                                    val candidate = resolved.activeCandidateOrNull
                                    append(" · ${resolved.safeActiveCandidateIndex + 1}/${resolved.candidates.size}")
                                    candidate?.cdn?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                                }
                            }
                        },
                    playing = player?.let { it.playWhenReady && !session.interrupted } ?: false,
                    resizeMode = videoScaleMode,
                    buffering = playbackHost?.isBuffering == true,
                    playbackInfo = diagnostics?.info,
                    decoderStrategy = state.appSettings.decoderStrategy,
                    decoderFallbackKinds = HardwareDecoderFallbackNotice.kinds,
                    playbackUrls = buildList {
                        playbackUrl?.let { actual ->
                            add(
                                PlayerChromeUrl(
                                    label = "实际播放地址（平台线路）",
                                    url = actual,
                                ),
                            )
                        }
                        val original = stream?.url
                        if (original != null && original != playbackUrl) {
                            add(PlayerChromeUrl("原始地址（平台源）", original))
                        }
                    },
                ),
                capabilities = PlayerChromeCapabilities(
                    seek = false,
                    resize = true,
                    favorite = true,
                    favoriteLabel = "★",
                    favoriteSelected = isFavorite,
                    orientation = true,
                    room = true,
                    // 线路不再用内置按钮，与弹幕/监控一起由 actions 统一注入，保证同排同样式。
                    lines = false,
                    // 设置键 / 设置按钮 → 功能面板；面板内的「线路」项打开页面自己的线路浮层。
                    settings = true,
                    settingsLine = stream?.hasCandidates == true,
                    info = true,
                    url = true,
                    cast = true,
                    castLabel = castController.castLabel,
                    castActive = castController.castingDevice != null,
                    actions = liveActions,
                    settingsActions = liveSettingsActions,
                ),
                hiddenControls = state.appSettings.playerHiddenControls,
                hiddenControlsBySurface = state.appSettings.playerHiddenControlsBySurface,
                surface = PlayerSurface.PlatformLive,
                actions = PlayerChromeActions(
                    onToggle = {
                        val currentPlayer = player ?: return@PlayerChromeActions
                        if (session.interrupted) {
                            session.play(currentPlayer)
                            actions.reconnectPlatformLiveChannel()
                        } else if (currentPlayer.playWhenReady) {
                            session.pause(currentPlayer)
                        } else {
                            session.play(currentPlayer)
                        }
                        chrome.bump()
                    },
                    onPrevious = { actions.playPreviousPlatformLiveRoom(); chrome.bump() },
                    onNext = { actions.playNextPlatformLiveRoom(); chrome.bump() },
                    onSelectResize = { mode ->
                        android.util.Log.i(PLATFORM_LIVE_LOG_TAG, "【切换画面比例】room=${room.id}, from=${videoScaleMode.storageKey}, to=${mode.storageKey}")
                        actions.updateContentVideoScaleMode(scaleContentKey, mode); chrome.bump()
                    },
                    onOpenLinePanel = {
                        if (stream?.hasCandidates == true) {
                            showLineControl = true
                            chrome.bump()
                        }
                    },
                    onFavorite = {
                        actions.togglePlatformLiveFavorite(room)
                        chrome.bump()
                    },
                    onSettings = { chrome.openPanel(PlayerPanel.Settings) },
                    onOrientation = {
                        activity?.requestedOrientation = if (isPortraitNow) {
                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        } else {
                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }
                        chrome.bump()
                    },
                    onBack = { actions.goBack() },
                    onCast = castController::onCastClick,
                    onInteraction = { chrome.bump() },
                ),
                touch = isMobile,
                fade = true,
                showTvControlBar = false,
            )
            // 平台直播投屏必须用原始源地址，不能用本机续流代理地址。
            CastDeviceDialog(
                controller = castController,
                castUrl = { stream?.url },
                castTitle = { stream?.title ?: room.title },
                onCastingStarted = { player?.let { session.pause(it) } },
            )
        }
        if (state.platformLiveResolving || proxyStarting) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    text = "正在解析 ${room.title}",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (showLineControl && stream?.hasCandidates == true) {
            val lineStream = stream
            // 浮层打开期间自动循环测速：立即测一轮，之后每 15s 刷新一次，
            // 每条候选（含第三方代理）测完立即逐条更新延迟；浮层关闭协程自动取消。
            // key 必须包含候选 URL：换线/续签后数量可能不变，只看 size 会让测速继续打旧地址。
            LaunchedEffect(room.id, lineStream.candidates.joinToString("|") { it.url }) {
                while (true) {
                    actions.remeasurePlatformLiveLatencies()
                    kotlinx.coroutines.delay(LINE_LATENCY_REFRESH_INTERVAL_MS)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.7f))
                    .pointerInput(Unit) {
                        detectTapGestures { showLineControl = false; showUrlInPanel = false }
                    }
            ) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(420.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .pointerInput(Unit) { detectTapGestures { } },
                    color = TvColors.Surface,
                    contentColor = Color.White
                ) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "候选线路切换 - ${room.title}",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            // 测速进行中：不占额外按钮，仅给出轻提示（延迟值本身实时刷新）。
                            if (state.platformLive.latencyMeasuring) {
                                Text(
                                    text = "测速中…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        LazyColumn(
                            state = lineListState,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            lazyItemsIndexed(lineStream.candidates) { index, candidate ->
                                val selected = index == lineStream.safeActiveCandidateIndex
                                val focused = focusedCandidateIndex == index
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(
                                            when {
                                                focused -> Color.White.copy(alpha = 0.10f)
                                                selected -> TvColors.Success.copy(alpha = 0.2f)
                                                else -> Color.Transparent
                                            },
                                        )
                                        .border(
                                            width = if (focused) 1.dp else 0.dp,
                                            color = if (focused) TvColors.FocusRing else Color.Transparent,
                                            shape = MaterialTheme.shapes.small,
                                        )
                                        .then(
                                            if (selected) Modifier.focusRequester(lineFocusRequester) else Modifier,
                                        )
                                        .onFocusChanged { if (it.isFocused) focusedCandidateIndex = index }
                                        .clickable(role = Role.Button) {
                                            android.util.Log.i(PLATFORM_LIVE_LOG_TAG, "【手动切换候选】from=${lineStream.safeActiveCandidateIndex}, to=$index, cdn=${candidate.cdn}")
                                            actions.switchPlatformLiveCandidate(index)
                                            showLineControl = false
                                            showUrlInPanel = false
                                            chrome.bump()
                                        }
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = buildString {
                                                append(index + 1).append("，")
                                                append(candidate.cdn).append("，")
                                                append(candidate.protocol.uppercase())
                                                candidate.latencyLabel?.let { append("，延迟").append(it) }
                                                if (selected) append("，当前线路")
                                            }
                                        }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${index + 1}", modifier = Modifier.width(24.dp), color = if (selected) TvColors.Success else Color.White.copy(alpha = 0.6f))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${candidate.cdn} | ${candidate.protocol.uppercase()}",
                                            color = if (selected) Color.White else Color.White.copy(alpha = 0.8f),
                                            // CDN 名称较长时单行省略，避免每行高度不一致、挤占线路列表。
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        // 延迟作为副标题：让用户在切换前就能判断哪条线路快。
                                        // 未测速/失败时为 -1，此处不渲染，避免出现「--ms」噪声。
                                        candidate.latencyLabel?.let { label ->
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = when {
                                                    candidate.latencyMs in 0..300 -> TvColors.Success
                                                    candidate.latencyMs in 301..800 -> TvColors.Warning
                                                    else -> TvColors.Danger
                                                },
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    if (selected) Text("当前", color = TvColors.Success, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        // 地址在线路面板内展开，不再叠一层全屏浮层（#3 少用弹出层）。
                        if (showUrlInPanel) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "实际播放地址",
                                    color = Color.White.copy(alpha = 0.6f),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Text(
                                    text = playbackUrl ?: lineStream.url,
                                    color = TvColors.Success,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = {
                                    val url = lineStream.activeCandidateOrNull?.url.orEmpty()
                                    if (url.isNotBlank()) {
                                        val clip = android.content.ClipData.newPlainText("live_url", url)
                                        (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
                                        // #205：订阅/直播地址属敏感链接，复制成功后提示及时清理剪贴板。
                                        android.widget.Toast.makeText(
                                            context,
                                            "URL 已复制到剪贴板，含敏感链接，注意及时清理剪贴板",
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                            ) { Text("复制 URL") }
                            TextButton(
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = { showUrlInPanel = !showUrlInPanel },
                            ) {
                                Text(if (showUrlInPanel) "收起地址" else "查看地址")
                            }
                            TextButton(
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = { showLineControl = false; showUrlInPanel = false },
                            ) { Text("关闭") }
                        }
                    }
                }
            }
        }

        // 确认键打开：与电视直播频道列表同语义的「节目列表」，列出所在分类的房间并带封面图。
        if (showRoomList) {
            PlatformLiveRoomListPanel(
                rooms = state.platformLiveRooms,
                currentIndex = state.platformLiveRoomIndex,
                categoryName = state.platformLiveSelectedCategory?.name
                    ?: room.categoryName.ifBlank { "直播间" },
                onPick = { index ->
                    showRoomList = false
                    actions.switchPlatformLiveRoom(index)
                    chrome.bump()
                },
                onClose = { showRoomList = false },
                hasMore = state.platformLivePlayerReturnDestination != PlatformLiveDestination.Favorites &&
                    state.platformLiveRoomPage < state.platformLiveRoomPageCount,
                loadingMore = state.platformLiveLoadingMore,
                loadingMoreError = state.platformLiveLoadingMoreError,
                onLoadMore = actions::loadMorePlatformLiveRooms,
                touch = isMobile,
                modifier = if (isMobile) {
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.9f)
                        .fillMaxHeight(0.82f)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                } else {
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth(0.36f)
                        .fillMaxHeight(0.86f)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(start = 28.dp, top = 20.dp, bottom = 20.dp)
                },
            )
        }

    }
}

@Composable
private fun PlatformLivePlayerBadge(
    room: PlatformLiveRoom,
    stream: ResolvedPlatformLiveStream?,
    error: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(Color(0x99000000))
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(
            text = stream?.title ?: room.title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stream?.takeIf { it.hasCandidates }?.let {
                val candidate = it.activeCandidateOrNull
                "${it.quality} / ${it.protocol.uppercase()} / ${candidate?.cdn.orEmpty()} ${it.safeActiveCandidateIndex + 1}/${it.candidates.size}"
            } ?: room.anchor,
            color = Color.LightGray,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (error != null) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 平台直播「节目列表」：与电视直播频道列表同语义，但每行带房间封面图。
 * 遥控器 ▲▼ 选房间、确认键播放并返回播放页、返回键由外层 BackHandler 收起。
 */
@Composable
private fun PlatformLiveRoomListPanel(
    rooms: List<PlatformLiveRoom>,
    currentIndex: Int,
    categoryName: String,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    loadingMoreError: String? = null,
    onLoadMore: (() -> Unit)? = null,
    touch: Boolean = false,
) {
    val safeCurrent = currentIndex.coerceIn(0, rooms.lastIndex.coerceAtLeast(0))
    var focusedIndex by remember(rooms.firstOrNull()?.id, safeCurrent) {
        mutableIntStateOf(safeCurrent)
    }
    val listState = rememberLazyListState()
    val panelFocus = rememberTvFocusRequest()
    LaunchedEffect(Unit) {
        if (rooms.isNotEmpty()) listState.scrollToItem(safeCurrent)
        panelFocus.requestWithRetry()
    }
    LaunchedEffect(focusedIndex) {
        // 焦点行滚出可视区时把它带回来，遥控快速连按不会选到屏幕外。
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == focusedIndex }) {
            listState.scrollToItem(focusedIndex)
        }
    }
    // 列表接近底部时自动加载下一页；失败后等待用户点「重试」或遥控在下键触发，避免失败循环。
    val nearListEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            lastVisible >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(nearListEnd, hasMore, loadingMore, loadingMoreError, rooms.size) {
        if (nearListEnd && hasMore && !loadingMore && loadingMoreError == null) {
            onLoadMore?.invoke()
        }
    }
    // 半透明遮罩：点画面空白处收起，与电视直播频道列表一致。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            ) { onClose() },
    )
    Surface(
        modifier = modifier
            .then(panelFocus.anchor)
            .onPreviewKeyEvent { event ->
                // 抢在可聚焦的房间按钮之前消费按下事件；否则 Compose 会先执行默认
                // 焦点移动，松开时才更新 focusedIndex，视觉选中行与实际焦点便会错位。
                val roomKey = event.key == ComposeKey.DirectionUp ||
                    event.key == ComposeKey.DirectionDown ||
                    event.key == ComposeKey.DirectionCenter || event.key == ComposeKey.Enter
                if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent roomKey
                when (event.key) {
                    ComposeKey.DirectionUp -> {
                        focusedIndex = (focusedIndex - 1).coerceAtLeast(0)
                        true
                    }
                    ComposeKey.DirectionDown -> {
                        if (focusedIndex < rooms.lastIndex) {
                            focusedIndex += 1
                        } else if (loadingMoreError != null || (hasMore && !loadingMore)) {
                            onLoadMore?.invoke()
                        }
                        true
                    }
                    ComposeKey.DirectionCenter, ComposeKey.Enter -> {
                        if (rooms.isNotEmpty()) onPick(focusedIndex.coerceIn(0, rooms.lastIndex))
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
        color = Color(0xE6101010),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "节目列表 · $categoryName",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (touch) {
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("关闭", color = Color.White)
                    }
                }
            }
            val roomSummary = if (hasMore) {
                "已加载 ${rooms.size} 个房间 · 还有更多"
            } else {
                "共 ${rooms.size} 个房间"
            }
            Text(
                text = if (touch) {
                    "$roomSummary   点击选择   返回关闭"
                } else {
                    "$roomSummary   ▲▼ 选择   确认 播放   返回 关闭"
                },
                color = Color.White.copy(alpha = 0.55f),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                lazyItemsIndexed(rooms, key = { _, room -> room.id }) { index, room ->
                    PlatformLiveRoomListRow(
                        room = room,
                        focused = index == focusedIndex,
                        playing = index == currentIndex,
                        onClick = { onPick(index) },
                    )
                }
                if (hasMore || loadingMore || loadingMoreError != null) {
                    item(key = "room-list-load-more") {
                        when {
                            loadingMore -> Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    text = "正在加载更多房间…",
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }

                            loadingMoreError != null -> Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "加载更多失败：$loadingMoreError",
                                    color = TvColors.Danger,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = { onLoadMore?.invoke() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("重试", color = Color.White)
                                }
                            }

                            else -> TextButton(
                                onClick = { onLoadMore?.invoke() },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("加载更多", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 节目列表单行：横向封面 + 标题/主播/人气，选中态绿框、当前播放行浅绿底。 */
@Composable
private fun PlatformLiveRoomListRow(
    room: PlatformLiveRoom,
    focused: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.small
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(shape)
            .background(
                when {
                    focused -> TvColors.Success.copy(alpha = 0.22f)
                    playing -> TvColors.Success.copy(alpha = 0.10f)
                    else -> Color.White.copy(alpha = 0.04f)
                }
            )
            .border(
                width = if (focused) 1.dp else 0.dp,
                color = if (focused) TvColors.FocusRing else Color.Transparent,
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${room.title}，${room.anchor}" }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = room.cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            imageLoader = com.tvbox.app.ui.components.rememberTvImageLoader(),
            modifier = Modifier
                .width(96.dp)
                .height(54.dp)
                .clip(shape)
                .background(TvColors.SurfaceRaised),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = room.title,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOf(room.anchor, formatOnline(room.online))
                    .filter { it.isNotBlank() }
                    .joinToString(" / "),
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (playing) {
            Text(
                text = "播放中",
                color = TvColors.Success,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun formatOnline(value: Int): String {
    return when {
        value <= 0 -> "正在直播"
        value < 10_000 -> "$value 人气"
        else -> "${value / 10_000}.${(value % 10_000) / 1_000} 万人气"
    }
}

private const val PLATFORM_LIVE_BADGE_HIDE_DELAY_MS = 4_000L
private const val PLATFORM_LIVE_LOG_TAG = "TVBoxPlatformLive"
/** 线路浮层自动循环测速间隔：浮层打开期间周期性刷新各候选（含第三方）首字节延迟。 */
private const val LINE_LATENCY_REFRESH_INTERVAL_MS = 15_000L
/** 任务2/3 音视频重同步：连续软卡顿采样达到该次数后，先 seekTo 强制重对齐解码时钟，再考虑硬恢复。 */
private const val PLATFORM_LIVE_SOFT_STALL_RESYNC_THRESHOLD = 3

/**
 * 平台直播搜索过滤：按「房间标题 / 主播名」大小写不敏感匹配，空查询原样返回。
 * 抽成纯函数，便于单测覆盖（Compose 里的本地过滤）。
 */
internal fun filterPlatformLiveRooms(rooms: List<PlatformLiveRoom>, query: String): List<PlatformLiveRoom> {
    val q = query.trim()
    if (q.isEmpty()) return rooms
    return rooms.filter {
        it.title.contains(q, ignoreCase = true) || it.anchor.contains(q, ignoreCase = true)
    }
}

/** 平台直播搜索框：本地按主播/房间名过滤，输入即生效，右侧一键清除。 */
@Composable
private fun PlatformLiveSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    compact: Boolean = false,
) {
    if (compact) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(TvColors.SurfaceRaised)
                .padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = TvColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "搜索主播 / 房间",
                        color = TvColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = TvColors.TextPrimary),
                    cursorBrush = SolidColor(TvColors.Accent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    decorationBox = { innerTextField ->
                        // 只撑满宽度；fillMaxSize 会吃满父级可用高度，把手机端房间网格挤出屏幕。
                        Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxWidth()) {
                            innerTextField()
                        }
                    },
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onQueryChange("") }
                        .semantics { contentDescription = "清空搜索" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", color = TvColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Spacer(modifier = Modifier.width(12.dp))
            }
        }
        return
    }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        label = { Text("搜索主播 / 房间") },
        trailingIcon = {
            if (query.isNotEmpty()) {
                TextButton(onClick = { onQueryChange("") }) { Text("清除") }
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

