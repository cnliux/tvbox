package com.tvbox.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.FollowState
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.NewEpisodeHint
import com.tvbox.app.domain.PlayEpisode
import com.tvbox.app.domain.PlaySource
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.domain.displayEpisodeTitle
import com.tvbox.app.domain.vodDownloadBadge
import com.tvbox.app.domain.vodDownloadTaskForEpisode
import com.tvbox.app.domain.resumePositionForEpisode
import com.tvbox.app.ui.components.CollapsibleDescription
import com.tvbox.app.ui.components.EmptyState
import com.tvbox.app.ui.components.ErrorState
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.ui.components.InfoLine
import com.tvbox.app.ui.components.LoadingState
import com.tvbox.app.ui.components.MobileSortSegmented
import com.tvbox.app.ui.components.NewEpisodeBadge
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.components.PosterImage
import com.tvbox.app.ui.components.SmallMeta
import com.tvbox.app.ui.components.TvFocusableSurface
import com.tvbox.app.ui.components.tvFocusScale
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.MobileDimens
import com.tvbox.app.ui.theme.TvLayout

/** 选集网格顶部「选集/排序」行占用的 item 数，用于把选集下标换算成网格 item 下标。 */
private const val EPISODE_HEADER_ITEM_COUNT = 1

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val isMobile = state.effectiveDeviceMode == DeviceMode.Mobile
    // 详情页提前预取当前选中集的 jar 占位解析结果，点播放时直接命中缓存。
    LaunchedEffect(
        state.detailMovie?.apiLineId,
        state.detailMovie?.id,
        state.selectedSourceIndex,
        state.selectedEpisodeIndex,
    ) {
        if (state.detailMovie != null) {
            actions.prefetchPlaybackForEpisode(state.selectedSourceIndex, state.selectedEpisodeIndex)
        }
    }
    PageSurface(
        contentPadding = PaddingValues(
            horizontal = if (isMobile) MobileDimens.PageHorizontalPadding else 24.dp,
            vertical = if (isMobile) 8.dp else 20.dp,
        ),
    ) { padding ->
        when {
            state.detailLoading -> LoadingState(text = "正在加载详情", modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(padding))
            state.detailError != null -> ErrorState(
                message = state.detailError,
                onRetry = actions::retryCurrent,
                // 明确失败态并给出「返回」出口：请求失败不能只留「重试」，也不能静默退回首页。
                title = "详情加载失败",
                secondaryActionLabel = "返回",
                onSecondaryAction = { actions.goBack() },
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(padding),
            )
            // 这里不是「可重试」的错误：详情为空时重试只会拿同一请求再查一次，
            // 正确动作是退回来源页重新选择影片，因此用空态而不是带「重试」按钮的错误态。
            state.detailMovie == null -> EmptyState(
                title = "影片详情为空",
                subtitle = "请返回列表重新选择影片",
                actionLabel = "返回",
                onAction = actions::goBack,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(padding),
            )
            else -> {
                val movie = state.detailMovie
                val selectedSourceForDownload = movie.playSources.getOrNull(state.selectedSourceIndex)
                val downloadBadgeFor: (Int) -> String? = selectedSourceForDownload?.let { source ->
                    { index ->
                        vodDownloadBadge(
                            vodDownloadTaskForEpisode(
                                tasks = state.downloads,
                                apiLineId = movie.apiLineId,
                                movieId = movie.id,
                                sourceLineId = source.lineId,
                                sourceName = source.name,
                                episodeIndex = index,
                            ),
                        )
                    }
                } ?: { null }
                val cachedEpisodeCount = if (selectedSourceForDownload == null) {
                    0
                } else {
                    selectedSourceForDownload.episodes.indices.count { index ->
                        vodDownloadTaskForEpisode(
                            tasks = state.downloads,
                            apiLineId = movie.apiLineId,
                            movieId = movie.id,
                            sourceLineId = selectedSourceForDownload.lineId,
                            sourceName = selectedSourceForDownload.name,
                            episodeIndex = index,
                        )?.isCompleted == true
                    }
                }
                BoxWithConstraints(
                    // 手机版为 edge-to-edge 全屏页，吸收状态栏/手势条安全区，避免顶部海报与标题被遮挡。
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(padding),
                ) {
                    val compact = isMobile || maxHeight < 560.dp
                    val posterWidth = if (compact) 104.dp else 210.dp
                    val horizontalGap = if (compact) 16.dp else 28.dp
                    val descriptionLines = if (compact) 2 else 5
                    val sectionGap = if (compact) 12.dp else 24.dp
                    // 手机端把头部信息作为列表首项参与整页滚动：旧布局把主演/导演/地区/语言/简介
                    // 塞进「海报高度范围内、最多 190dp 高」的右侧小列，超出部分被直接裁掉，
                    // 只剩一块不明显的内部滚动区；竖屏大字号与横屏（可用高度更小）都会看不全。
                    if (isMobile) {
                        MobileDetailContent(
                            movie = movie,
                            state = state,
                            actions = actions,
                            posterWidth = posterWidth,
                            horizontalGap = horizontalGap,
                            sectionGap = sectionGap,
                            cachedEpisodeCount = cachedEpisodeCount,
                            downloadBadgeFor = downloadBadgeFor,
                        )
                    } else {
                        val selectedSource = movie.playSources.getOrNull(state.selectedSourceIndex)
                        val canPlay = selectedSource?.episodes?.isNotEmpty() == true
                        val detailHint = detailNewEpisodeHint(
                            movie = movie,
                            currentEpisodeTotal = movie.playSources.getOrNull(state.selectedSourceIndex)?.episodes?.size ?: 0,
                            historyItems = state.historyItems,
                        )
                        // 一体滚动（与手机端同一规范）：海报/剧名/简介头部作为 EpisodeGrid 的
                        // header 插槽随选集列表一起滚动，不再固定在顶部遮挡选集。
                        // EpisodeGrid 内置的滚动位置记忆与焦点恢复按 leadingItemCount 自动适配 header。
                        EpisodeGrid(
                            source = selectedSource,
                            selectedEpisodeIndex = state.selectedEpisodeIndex,
                            episodeSortReverse = state.appSettings.episodeSortReverse,
                            onToggleSort = { actions.toggleEpisodeSortReverse() },
                            header = {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    PosterImage(
                                        movie = movie,
                                        modifier = Modifier
                                            .width(posterWidth)
                                            .aspectRatio(2f / 3f),
                                    )
                                    Spacer(modifier = Modifier.width(horizontalGap))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = movie.name,
                                                    style = MaterialTheme.typography.headlineLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    SmallMeta(movie.typeName)
                                                    SmallMeta(movie.year)
                                                    SmallMeta(movie.remarks)
                                                }
                                                if (movie.playSources.size > 1) {
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                    DetailSourceSelector(movie, state, actions)
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                val resumeMs = resumePositionForEpisode(
                                                    movie = movie,
                                                    historyItems = state.historyItems,
                                                    sourceIndex = state.selectedSourceIndex,
                                                    episodeIndex = state.selectedEpisodeIndex,
                                                )
                                                Button(
                                                    onClick = {
                                                        actions.openPlayer(
                                                            state.selectedSourceIndex,
                                                            state.selectedEpisodeIndex,
                                                            resumeMs,
                                                        )
                                                    },
                                                    enabled = canPlay,
                                                    modifier = Modifier.tvFocusScale(shape = RoundedCornerShape(50)),
                                                ) {
                                                    // 有进度时直接告诉用户会从哪里接着播，避免"点了却从头上开始"的困惑。
                                                    Text(if (resumeMs > 0L) "继续播放 ${formatPlayerTime(resumeMs)}" else "立即播放")
                                                }
                                                if (!canPlay) {
                                                    Text(
                                                        text = "当前线路暂无可用剧集，请切换其他线路",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = TvColors.TextSecondary,
                                                        textAlign = TextAlign.End,
                                                        modifier = Modifier
                                                            .padding(top = 6.dp)
                                                            .widthIn(max = 240.dp),
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Button(
                                                        onClick = { actions.toggleFavorite(movie) },
                                                        modifier = Modifier.tvFocusScale(shape = RoundedCornerShape(50)),
                                                    ) {
                                                        Text(if (actions.followStateOf(movie) == FollowState.Favorite) "取消收藏" else "收藏")
                                                    }
                                                    Button(
                                                        onClick = { actions.toggleFollowing(movie) },
                                                        modifier = Modifier.tvFocusScale(shape = RoundedCornerShape(50)),
                                                    ) {
                                                        Text(if (actions.followStateOf(movie) == FollowState.Following) "取消追更" else "追更")
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                OutlinedButton(
                                                    onClick = { actions.openDownloads(fromDetail = true) },
                                                    modifier = Modifier.tvFocusScale(shape = RoundedCornerShape(50)),
                                                ) {
                                                    Text(
                                                        text = if (cachedEpisodeCount > 0) "离线缓存（$cachedEpisodeCount）" else "离线缓存",
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                OutlinedButton(
                                                    onClick = actions::goBack,
                                                    modifier = Modifier.tvFocusScale(shape = RoundedCornerShape(50)),
                                                ) {
                                                    Text("返回")
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(if (compact) 10.dp else 18.dp))
                                        if (movie.actor.isNotBlank()) InfoLine(label = "主演", value = movie.actor)
                                        if (movie.director.isNotBlank()) InfoLine(label = "导演", value = movie.director)
                                        if (movie.area.isNotBlank()) InfoLine(label = "地区", value = movie.area)
                                        if (movie.language.isNotBlank()) InfoLine(label = "语言", value = movie.language)
                                        Spacer(modifier = Modifier.height(if (compact) 8.dp else 12.dp))
                                        CollapsibleDescription(
                                            text = movie.description.ifBlank { "暂无简介" },
                                            collapsedLines = descriptionLines,
                                        )
                                    }
                                }
                            },
                            onEpisode = { episodeIndex -> actions.openPlayer(state.selectedSourceIndex, episodeIndex) },
                            downloadBadgeFor = downloadBadgeFor,
                            modifier = Modifier.fillMaxSize(),
                            restoreScrollIndex = actions.detailScrollIndexFor(
                                movie.id,
                                state.selectedSourceIndex,
                            ),
                            onScrollIndexChanged = { index ->
                                actions.rememberDetailScrollIndex(
                                    movie.id,
                                    state.selectedSourceIndex,
                                    index,
                                )
                            },
                            newEpisodeHint = detailHint,
                            updateScheduleLabel = detailUpdateScheduleLabel(movie, state.historyItems),
                            onNavigateToNewEpisode = actions.newEpisodeNavigateAction(movie, state.historyItems, state.selectedSourceIndex),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 手机端详情页：头部（海报 + 标题 + 操作按钮 + 影片信息 + 简介）与选集放进同一个
 * LazyVerticalGrid，整页只有一个滚动容器。头部不再受海报高度和固定上限约束，
 * 竖屏、横屏与大字号下都能滚动看到完整信息，也不会剩下一小块不明显的内部滚动区。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobileDetailContent(
    movie: Movie,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
    posterWidth: Dp,
    horizontalGap: Dp,
    sectionGap: Dp,
    cachedEpisodeCount: Int,
    downloadBadgeFor: (Int) -> String?,
) {
    val type = LocalMobileTypography.current
    val selectedSource = movie.playSources.getOrNull(state.selectedSourceIndex)
    val canPlay = selectedSource?.episodes?.isNotEmpty() == true
    val detailHint = detailNewEpisodeHint(
        movie = movie,
        currentEpisodeTotal = selectedSource?.episodes?.size ?: 0,
        historyItems = state.historyItems,
    )
    val resumeMs = resumePositionForEpisode(
        movie = movie,
        historyItems = state.historyItems,
        sourceIndex = state.selectedSourceIndex,
        episodeIndex = state.selectedEpisodeIndex,
    )
    EpisodeGrid(
        source = selectedSource,
        selectedEpisodeIndex = state.selectedEpisodeIndex,
        episodeSortReverse = state.appSettings.episodeSortReverse,
        onToggleSort = { actions.toggleEpisodeSortReverse() },
        header = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MobileDimens.MinTouchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = actions::goBack,
                        modifier = Modifier.size(MobileDimens.MinTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = TvColors.TextPrimary,
                        )
                    }
                    Text(
                        text = "影片详情",
                        style = type.cardTitle,
                        color = TvColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    PosterImage(
                        movie = movie,
                        modifier = Modifier
                            .width(posterWidth)
                            .aspectRatio(2f / 3f),
                    )
                    Spacer(modifier = Modifier.width(horizontalGap))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = movie.name,
                            style = type.heroTitle,
                            color = TvColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SmallMeta(movie.typeName)
                            SmallMeta(movie.year)
                            SmallMeta(movie.remarks)
                        }
                    }
                }
                if (movie.playSources.size > 1) {
                    Spacer(modifier = Modifier.height(10.dp))
                    DetailSourceSelector(movie, state, actions)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        // 详情页不内嵌播放：点击直接进全屏 Player 屏。
                        actions.openPlayer(
                            state.selectedSourceIndex,
                            state.selectedEpisodeIndex,
                            resumeMs,
                        )
                    },
                    enabled = canPlay,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MobileDimens.MinTouchTarget),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = if (resumeMs > 0L) "继续播放 ${formatPlayerTime(resumeMs)}" else "立即播放",
                        style = type.button,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!canPlay) {
                    Text(
                        text = "当前线路暂无可用剧集，请切换其他线路",
                        style = type.secondary,
                        color = TvColors.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                // 返回已上移到顶部返回栏；收藏/追更改为次级描边按钮，避免与播放主按钮抢视觉。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { actions.toggleFavorite(movie) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = MobileDimens.MinTouchTarget),
                        border = BorderStroke(1.dp, TvColors.Border),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (actions.followStateOf(movie) == FollowState.Favorite) "取消收藏" else "收藏",
                            style = type.button,
                            color = TvColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { actions.toggleFollowing(movie) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = MobileDimens.MinTouchTarget),
                        border = BorderStroke(1.dp, TvColors.Border),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (actions.followStateOf(movie) == FollowState.Following) "取消追更" else "追更",
                            style = type.button,
                            color = TvColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { actions.openDownloads(fromDetail = true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MobileDimens.MinTouchTarget),
                    border = BorderStroke(1.dp, TvColors.Border),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = if (cachedEpisodeCount > 0) "离线缓存（已缓存 $cachedEpisodeCount 集）" else "离线缓存",
                        style = type.button,
                        color = TvColors.TextPrimary,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(sectionGap))
            }
        },
        footer = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "影片信息",
                    style = type.sectionTitle,
                    color = TvColors.TextPrimary,
                )
                MobileInfoGrid(movie)
                MobileCollapsibleDescriptionCard(
                    title = "剧情简介",
                    text = movie.description.ifBlank { "暂无简介" },
                    collapsedLines = 3,
                )
            }
        },
        onEpisode = { episodeIndex ->
            // 详情页不内嵌播放：点选集直接进全屏 Player 屏。
            actions.openPlayer(state.selectedSourceIndex, episodeIndex)
        },
        downloadBadgeFor = downloadBadgeFor,
        modifier = Modifier.fillMaxSize(),
        restoreScrollIndex = actions.detailScrollIndexFor(movie.id, state.selectedSourceIndex),
        onScrollIndexChanged = { index ->
            actions.rememberDetailScrollIndex(movie.id, state.selectedSourceIndex, index)
        },
        newEpisodeHint = detailHint,
        updateScheduleLabel = detailUpdateScheduleLabel(movie, state.historyItems),
        onNavigateToNewEpisode = actions.newEpisodeNavigateAction(movie, state.historyItems, state.selectedSourceIndex),
    )
}

@Composable
private fun MobileInfoGrid(movie: Movie) {
    val rows = mobileMovieKeyInfoRows(movie)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEach { (label, value) ->
                    MobileInfoCell(label = label, value = value, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MobileInfoCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val type = LocalMobileTypography.current
    Column(modifier = modifier) {
        Text(
            text = label,
            style = type.caption,
            color = TvColors.TextTertiary,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = type.body,
            color = TvColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun mobileMovieKeyInfoRows(movie: Movie): List<Pair<String, String>> = listOf(
    "导演" to movie.director.ifBlank { "—" },
    "主演" to movie.actor.ifBlank { "—" },
    "地区" to movie.area.ifBlank { "—" },
    "语言" to movie.language.ifBlank { "—" },
    "年份" to movie.year.ifBlank { "—" },
    "类型" to movie.typeName.ifBlank { "—" },
)

internal fun mobileDescriptionToggleLabel(expanded: Boolean): String = if (expanded) "收起" else "展开"

@Composable
private fun MobileCollapsibleDescriptionCard(
    title: String,
    text: String,
    collapsedLines: Int,
) {
    val type = LocalMobileTypography.current
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var hasOverflow by remember(text) { mutableStateOf(false) }
    val shape = RoundedCornerShape(MobileDimens.CardRadius)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = TvColors.Surface,
        border = BorderStroke(1.dp, TvColors.Border.copy(alpha = 0.4f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = type.sectionTitle,
                    color = TvColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (expanded || hasOverflow) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.heightIn(min = MobileDimens.MinTouchTarget),
                    ) {
                        Text(
                            text = if (expanded) "收起" else "展开",
                            style = type.button,
                            color = TvColors.Accent,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = text,
                style = type.body,
                color = TvColors.TextSecondary,
                maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result -> hasOverflow = result.hasVisualOverflow },
            )
        }
    }
}

@Composable
private fun MobileInfoLine(label: String, value: String) {
    val type = LocalMobileTypography.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.width(48.dp),
            style = type.secondary,
            color = TvColors.TextTertiary,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = type.body,
            color = TvColors.TextPrimary,
        )
    }
}

/** 详情页「每周几更新」推断文案：来自历史条目累积的更新日观察；无结论返回 null。 */
private fun detailUpdateScheduleLabel(
    movie: Movie,
    historyItems: List<WatchHistoryItem>,
): String? = historyItems.firstOrNull { it.movieId == movie.id && it.apiLineId == movie.apiLineId }
    ?.updateScheduleLabel

/**
 * 详情页「新剧集」提示：对比本机历史（已看集数）与数据源实时总集数。
 * 匹配 key 与续播逻辑 [findResumePoint] 一致（同影片 + 同 apiLine），
 * 避免用户切到其它线路时误报。详情页拿到的是实时源集数（或跨源检查已知
 * 总集数），视为已确认的最新更新；返回 null 表示没有新增或数据不足。
 */
private fun detailNewEpisodeHint(
    movie: Movie,
    currentEpisodeTotal: Int,
    historyItems: List<WatchHistoryItem>,
): NewEpisodeHint? {
    val item = historyItems.firstOrNull { it.movieId == movie.id && it.apiLineId == movie.apiLineId }
        ?: return null
    val total = maxOf(currentEpisodeTotal, item.knownEpisodeCount)
    if (total <= 0) return null
    val newCount = total - (item.episodeIndex + 1)
    if (newCount <= 0) return null
    val confirmed = item.hasConfirmedNewerTotal
    return NewEpisodeHint(
        label = if (confirmed) "更新至 $total 集" else "+$newCount 集",
        confirmed = confirmed,
    )
}

/** 点击新剧集 badge 后的跳转动作：跳到下一条未看的新集；无有效历史记录时返回 null。 */
private fun TvBoxViewModel.newEpisodeNavigateAction(
    movie: Movie,
    historyItems: List<WatchHistoryItem>,
    sourceIndex: Int,
): (() -> Unit)? {
    val item = historyItems.firstOrNull { it.movieId == movie.id && it.apiLineId == movie.apiLineId }
        ?: return null
    if (!item.hasConfirmedNewerTotal) return null
    // 从当前已看到最后一集之后的第一集开始播，避免重复播放已看完的内容。
    val targetEpisode = (item.episodeIndex + 1).coerceIn(
        0,
        movie.playSources.getOrNull(sourceIndex)?.episodes?.lastIndex ?: 0,
    )
    return { openPlayer(sourceIndex, targetEpisode) }
}

@Composable
private fun DetailSourceSelector(
    movie: Movie,
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val touchMode = LocalTouchMode.current
    val mobileType = LocalMobileTypography.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "线路",
            style = if (touchMode) mobileType.secondary else MaterialTheme.typography.labelSmall,
            color = TvColors.TextSecondary,
        )
        val sourceRowState = rememberLazyListState()
        LaunchedEffect(state.selectedSourceIndex, movie.playSources.size) {
            if (state.selectedSourceIndex in movie.playSources.indices) {
                sourceRowState.scrollToItem((state.selectedSourceIndex - 1).coerceAtLeast(0))
            }
        }
        LazyRow(
            state = sourceRowState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(movie.playSources.size, key = { it }) { index ->
                val source = movie.playSources[index]
                val selected = index == state.selectedSourceIndex
                val shape = RoundedCornerShape(50)
                var focused by remember { mutableStateOf(false) }
                val container = when {
                    selected -> TvColors.AccentSoft
                    focused -> TvColors.SurfaceRaised
                    else -> TvColors.Surface
                }
                val content = if (selected) TvColors.AccentStrong else TvColors.TextPrimary
                Surface(
                    modifier = Modifier
                        .tvFocusScale(shape = shape)
                        .clip(shape)
                        .onFocusChanged { focused = it.isFocused || it.hasFocus }
                        .clickable(role = Role.Button) { actions.selectDetailSource(index) }
                        .semantics {
                            contentDescription = "线路 ${index + 1} ${source.name}"
                            stateDescription = if (selected) "已选中" else "未选中"
                        }
                        .focusable(),
                    shape = shape,
                    color = container,
                    contentColor = content,
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = source.name.ifBlank { "线路 ${index + 1}" },
                            style = if (touchMode) mobileType.chip else MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeGrid(
    source: PlaySource?,
    selectedEpisodeIndex: Int,
    episodeSortReverse: Boolean = false,
    onToggleSort: () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    onEpisode: (Int) -> Unit,
    downloadBadgeFor: ((Int) -> String?)? = null,
    modifier: Modifier = Modifier,
    /** 上次离开详情页时的滚动位置；-1 表示无记忆，回落到"滚到选中集"。 */
    restoreScrollIndex: Int = -1,
    onScrollIndexChanged: (Int) -> Unit = {},
    /** 新剧集醒目提示，显示在「选集」标题旁；null 表示无需提示。 */
    newEpisodeHint: NewEpisodeHint? = null,
    /** 「每周三更新 / 今天更新」推断文案，显示在新集提示旁；null 表示无结论。 */
    updateScheduleLabel: String? = null,
    /** 点击 badge 时跳转至新增剧集位置（第一个未看的新集）；null 时仅作展示。 */
    onNavigateToNewEpisode: (() -> Unit)? = null,
) {
    val episodes = source?.episodes.orEmpty()
    if (episodes.isEmpty()) {
        if (header == null) {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("当前播放源暂无剧集", color = TvColors.TextSecondary)
            }
            return
        }
        // 手机端没有剧集时头部信息仍要完整展示，空状态作为列表项跟随整页滚动。
        // 列宽与下方「有剧集」分支保持一致：触摸模式用 92dp，否则 TV 档位；
        // 否则无剧集的空态页会沿用 TV 的 132dp，头部信息在手机上排得过于稀疏。
        val emptyTouchMode = LocalTouchMode.current
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (emptyTouchMode) 92.dp else TvLayout.EpisodeGridMinWidth),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = modifier.fillMaxSize(),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                header()
            }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("当前播放源暂无剧集", color = TvColors.TextSecondary)
                }
            }
            footer?.let { footerContent ->
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    footerContent()
                }
            }
        }
        return
    }
    val leadingItemCount = EPISODE_HEADER_ITEM_COUNT + if (header != null) 1 else 0
    // 线路身份参与 item key：换源时即使集数下标相同也要重建，避免复用上一线路的按钮状态；
    // 不取剧集内容（url/title）是因为同一线路里完全可能存在重复 url/标题。
    val episodeSourceKey = source?.lineId?.takeIf { it.isNotBlank() } ?: source?.name.orEmpty()
    val displayedEpisodes = if (episodeSortReverse) episodes.asReversed() else episodes
    val safeSelectedEpisodeIndex = if (episodeSortReverse) {
        (episodes.size - 1 - selectedEpisodeIndex).coerceIn(0, displayedEpisodes.lastIndex)
    } else {
        selectedEpisodeIndex.coerceIn(0, episodes.lastIndex)
    }
    val gridState = rememberLazyGridState()
    // 选集列表变化（切换线路）或正倒序切换后，按当前显示顺序重建焦点请求器。
    val focusRequesters = remember(displayedEpisodes) {
        List(displayedEpisodes.size) { FocusRequester() }
    }
    // 触摸模式（手机）由用户自己点选集，不主动抢焦点；否则进详情页会莫名出现焦点框，
    // 从播放页返回时还会把用户已滚动的位置拉回选中集。
    val touchMode = LocalTouchMode.current
    val mobileType = LocalMobileTypography.current

    // 仅依赖选中下标时，正倒序切换/换线路后下标可能不变，effect 不会重跑，
    // 导致新列表未滚动到选中集、焦点也留在已重建的旧请求器上。
    LaunchedEffect(safeSelectedEpisodeIndex, displayedEpisodes, episodeSortReverse, touchMode, leadingItemCount) {
        withFrameNanos { }
        // LazyVerticalGrid 里「选集/排序」标题行占一个 item；手机端头部信息再多占一个 item，
        // 选集下标要加上这些前置项才是网格 item 下标。
        // 优先恢复上次离开详情页时的滚动位置：否则用户浏览到第 40 集再进播放页返回，
        // 会被"滚到选中集"强制拉回第 1 集附近（#6 详情页位置记忆）。
        val remembered = restoreScrollIndex
        val targetItemIndex = when {
            remembered >= leadingItemCount -> remembered
            else -> safeSelectedEpisodeIndex + leadingItemCount
        }.coerceAtLeast(0)
        if (gridState.layoutInfo.visibleItemsInfo.none { it.index == targetItemIndex }) {
            gridState.scrollToItem(targetItemIndex)
        }
        if (!touchMode) {
            withFrameNanos { }
            runCatching {
                focusRequesters.getOrNull(safeSelectedEpisodeIndex)?.requestFocus()
            }
        }
    }

    // 持续把"首个可见项"回报给上层：返回详情页时据此恢复，而不是每次都被拉回选中集。
    LaunchedEffect(gridState, episodes) {
        snapshotFlow { gridState.firstVisibleItemIndex }
            .collect { index -> onScrollIndexChanged(index) }
    }

    LazyVerticalGrid(
        // 触摸模式下选集按钮多为「第N集/HD」短文本，132dp 的 TV 档在竖屏只排 3 列太稀疏；
        // 手机收紧到 92dp 可排 4~5 列，百集剧翻页深度明显下降。
        columns = GridCells.Adaptive(minSize = if (touchMode) 92.dp else TvLayout.EpisodeGridMinWidth),
        state = gridState,
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(if (touchMode) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (touchMode) 8.dp else 12.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        header?.let { headerContent ->
            item(key = "detail-header", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                headerContent()
            }
        }
        item(key = "episode-header", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "选集（${episodes.size}）",
                        style = if (touchMode) mobileType.sectionTitle else MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    EpisodeSortToggle(
                        reverse = episodeSortReverse,
                        onToggle = onToggleSort,
                    )
                }
                if (newEpisodeHint != null || updateScheduleLabel != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // 新剧集醒目提示与 TV/手机历史卡片同文案、同颜色，一眼看出「更到第几集」。
                        newEpisodeHint?.let {
                            NewEpisodeBadge(
                                hint = it,
                                large = !LocalTouchMode.current,
                                onNavigate = onNavigateToNewEpisode,
                            )
                        }
                        updateScheduleLabel?.let {
                            Text(
                                text = it,
                                style = if (touchMode) mobileType.secondary else MaterialTheme.typography.labelMedium,
                                color = TvColors.Accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        itemsIndexed(
            items = displayedEpisodes,
            // key 必须由「线路 + 真实集数下标」组成：url/title 可能重复（被裁剪的 m3u8 列表、
            // 同一地址多标题、甚至完全重复的行），直接当 key 会让 Compose 抛「duplicate key」崩溃。
            // 用 realIndex 而不是展示下标，正倒序切换时同一个剧集的 key 保持不变，
            // 不会整批重建、也不会把滚动位置归零；换线路时 sourceKey 变化才重建。
            key = { index, _ ->
                val realIndex = if (episodeSortReverse) episodes.lastIndex - index else index
                "episode-$episodeSourceKey-$realIndex"
            },
        ) { index, episode ->
            val realIndex = if (episodeSortReverse) episodes.lastIndex - index else index
            EpisodeButton(
                episode = episode,
                realIndex = realIndex,
                totalEpisodes = episodes.size,
                selected = realIndex == selectedEpisodeIndex,
                focusRequester = focusRequesters[index],
                onClick = { onEpisode(realIndex) },
                downloadBadge = downloadBadgeFor?.invoke(realIndex),
            )
        }
        footer?.let { footerContent ->
            item(key = "detail-footer", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                footerContent()
            }
        }
    }
}

@Composable
private fun EpisodeSortToggle(
    reverse: Boolean,
    onToggle: () -> Unit,
) {
    if (LocalTouchMode.current) {
        MobileSortSegmented(
            options = listOf("正序", "倒序"),
            selectedIndex = if (reverse) 1 else 0,
            onSelect = { index ->
                if ((index == 1) != reverse) onToggle()
            },
            modifier = Modifier.width(140.dp),
        )
    } else {
        TvFocusableSurface(
            shape = RoundedCornerShape(50),
            onClick = onToggle,
            focusedContainerColor = TvColors.SurfaceRaised,
            idleContainerColor = TvColors.Surface,
            focusedContentColor = TvColors.TextPrimary,
            idleContentColor = TvColors.TextSecondary,
            contentMinHeight = 48.dp,
            contentPadding = PaddingValues(horizontal = 14.dp),
            descriptionText = "切换排序，当前${if (reverse) "倒序" else "正序"}",
        ) {
            Text(
                text = if (reverse) "正序" else "倒序",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EpisodeButton(
    episode: PlayEpisode,
    realIndex: Int,
    totalEpisodes: Int,
    selected: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    downloadBadge: String? = null,
) {
    val shape = RoundedCornerShape(6.dp)
    var focused by remember { mutableStateOf(false) }
    val containerColor = if (selected || focused) {
        TvColors.AccentSoft
    } else {
        TvColors.Surface
    }
    val contentColor = if (selected || focused) {
        TvColors.AccentStrong
    } else {
        TvColors.TextPrimary
    }
    val displayTitle = displayEpisodeTitle(episode.title, realIndex)
    // P2-15 无障碍：选集项给 TalkBack 一句完整播报，避免只念「按钮」。
    val episodeLabel = buildString {
        append("第 ").append(realIndex + 1).append(" 集")
        if (totalEpisodes > 0) append("，共 ").append(totalEpisodes).append(" 集")
        if (displayTitle.isNotBlank()) append("，").append(displayTitle)
    }
    Surface(
        modifier = Modifier
            .tvFocusScale(shape = shape)
            .focusRequester(focusRequester)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .background(containerColor)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = episodeLabel
                stateDescription = if (selected) "已选中" else "未选中"
            }
            .focusable(),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        // 文字撑高约 46dp，触摸模式下不足 48dp 最小热区，统一抬到 48dp 并垂直居中。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                // 去掉「1.」「第01集」这类纯编号前缀：各源标题风格不一，
                // 直接显示会让选集网格变成一排没有意义的数字。
                text = displayTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!downloadBadge.isNullOrBlank()) {
                Text(
                    text = downloadBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = when (downloadBadge) {
                        "已缓存" -> TvColors.Success
                        "失败" -> TvColors.Danger
                        else -> TvColors.Accent
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 可折叠的文字介绍：默认只显示 [collapsedLines] 行，点「展开」后完整显示。
 *
 * 长简介会把下方的选集挤出首屏，所以默认折叠；展开按钮用 TextButton 而不是让整段文字
 * 可点击——电视端只有可聚焦控件才能用遥控选中，纯文字点击在遥控上完全做不到。
 */

