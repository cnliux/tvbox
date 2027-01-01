package com.tvbox.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.domain.VodDownloadStatus
import com.tvbox.app.domain.VodDownloadTask
import com.tvbox.app.domain.formatVodDownloadBytes
import com.tvbox.app.domain.groupVodDownloadTasks
import com.tvbox.app.domain.vodDownloadTaskForEpisode
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.MobileDimens
import com.tvbox.app.ui.theme.TvColors

/** 点播离线缓存页：当前影片按集缓存面板 + 全部缓存任务管理与离线播放。 */
@Composable
fun DownloadScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val touch = LocalTouchMode.current
    val mobileType = LocalMobileTypography.current
    val horizontalPadding = if (touch) MobileDimens.PageHorizontalPadding else 24.dp
    val verticalPadding = if (touch) 8.dp else 20.dp
    val storage = state.downloadStorage
    val storageSummary = buildString {
        append("已用 ").append(formatVodDownloadBytes(storage.usedBytes))
        if (storage.freeBytes > 0L) {
            append(" · 可用 ").append(formatVodDownloadBytes(storage.freeBytes))
        }
    }
    val movie = state.detailMovie.takeIf { state.downloadsFromDetail }
    val selectedSource = movie?.playSources?.getOrNull(state.selectedSourceIndex)
    val sourceTasks = if (movie != null && selectedSource != null) {
        selectedSource.episodes.indices.map { index ->
            vodDownloadTaskForEpisode(
                tasks = state.downloads,
                apiLineId = movie.apiLineId,
                movieId = movie.id,
                sourceLineId = selectedSource.lineId,
                sourceName = selectedSource.name,
                episodeIndex = index,
            )
        }
    } else {
        emptyList()
    }
    val completedCount = sourceTasks.count { it?.isCompleted == true }
    val pendingCount = sourceTasks.count { it == null || it.status == VodDownloadStatus.Failed }
    val groups = groupVodDownloadTasks(state.downloads)

    PageSurface(
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = verticalPadding),
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(padding),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 12.dp),
        ) {
            item(key = "downloads-header") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (touch) MobileDimens.MinTouchTarget else 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = actions::goBack,
                            modifier = Modifier.size(if (touch) MobileDimens.MinTouchTarget else 44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = TvColors.TextPrimary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "离线缓存",
                                style = if (touch) mobileType.cardTitle else MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = TvColors.TextPrimary,
                            )
                            Text(
                                text = storageSummary,
                                style = if (touch) mobileType.caption else MaterialTheme.typography.bodySmall,
                                color = TvColors.TextSecondary,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "缓存文件保存在应用私有空间，卸载应用时会一并清除。",
                        style = if (touch) mobileType.caption else MaterialTheme.typography.bodySmall,
                        color = TvColors.TextTertiary,
                    )
                }
            }

            if (movie != null && selectedSource != null) {
                item(key = "detail-cache-actions") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = TvColors.Surface,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "缓存剧集 · ${movie.name}",
                                style = if (touch) mobileType.bodyStrong else MaterialTheme.typography.titleMedium,
                                color = TvColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "当前线路：${selectedSource.name.ifBlank { "默认线路" }} · 已缓存 $completedCount / ${selectedSource.episodes.size} 集",
                                style = if (touch) mobileType.secondary else MaterialTheme.typography.bodySmall,
                                color = TvColors.TextSecondary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = actions::cacheCurrentEpisode,
                                    enabled = selectedSource.episodes.isNotEmpty() && sourceTasks.getOrNull(state.selectedEpisodeIndex)?.isCompleted != true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = if (touch) MobileDimens.MinTouchTarget else 40.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "缓存当前集",
                                        style = if (touch) mobileType.button else MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Button(
                                    onClick = actions::cacheMissingEpisodes,
                                    enabled = pendingCount > 0,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = if (touch) MobileDimens.MinTouchTarget else 40.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = if (pendingCount > 0) "缓存全部未缓存（$pendingCount）" else "全部已缓存",
                                        style = if (touch) mobileType.button else MaterialTheme.typography.labelLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                items(
                    count = selectedSource.episodes.size,
                    key = { index -> "detail-episode-$index" },
                ) { index ->
                    val episode = selectedSource.episodes[index]
                    val task = sourceTasks.getOrNull(index)
                    DownloadEpisodeRow(
                        title = episode.title.ifBlank { "第 ${index + 1} 集" },
                        task = task,
                        touch = touch,
                        onCache = { actions.cacheEpisodes(listOf(index)) },
                        onPlay = { task?.let { actions.playDownloadedTask(it.id) } },
                        onCancel = { task?.let { actions.cancelDownload(it.id) } },
                        onRetry = { task?.let { actions.retryDownload(it.id) } },
                        onDelete = { task?.let { actions.deleteDownload(it.id) } },
                    )
                }
                item(key = "downloads-list-header") {
                    Text(
                        text = "全部缓存（${state.downloads.size}）",
                        style = if (touch) mobileType.sectionTitle else MaterialTheme.typography.titleMedium,
                        color = TvColors.TextPrimary,
                        modifier = Modifier.padding(top = if (touch) 8.dp else 12.dp),
                    )
                }
            } else {
                item(key = "downloads-list-header") {
                    Text(
                        text = "缓存列表（${state.downloads.size}）",
                        style = if (touch) mobileType.sectionTitle else MaterialTheme.typography.titleMedium,
                        color = TvColors.TextPrimary,
                    )
                }
            }

            if (groups.isEmpty()) {
                item(key = "downloads-empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "还没有离线缓存",
                            style = if (touch) mobileType.bodyStrong else MaterialTheme.typography.titleMedium,
                            color = TvColors.TextPrimary,
                        )
                        Text(
                            text = "在影片详情页点击「离线缓存」，选择要缓存的剧集即可离线观看。",
                            style = if (touch) mobileType.secondary else MaterialTheme.typography.bodyMedium,
                            color = TvColors.TextSecondary,
                        )
                    }
                }
            } else {
                groups.forEach { group ->
                    item(key = "group-header-${group.key}") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = group.movieName,
                                style = if (touch) mobileType.bodyStrong else MaterialTheme.typography.titleMedium,
                                color = TvColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${group.sourceName} · 已缓存 ${group.completedCount} 集" +
                                    if (group.activeCount > 0) " · 进行中 ${group.activeCount} 集" else "",
                                style = if (touch) mobileType.caption else MaterialTheme.typography.bodySmall,
                                color = TvColors.TextSecondary,
                            )
                        }
                    }
                    items(
                        items = group.tasks,
                        key = { task -> "task-${task.id}" },
                    ) { task ->
                        DownloadTaskCard(
                            task = task,
                            touch = touch,
                            onPlay = { actions.playDownloadedTask(task.id) },
                            onCancel = { actions.cancelDownload(task.id) },
                            onRetry = { actions.retryDownload(task.id) },
                            onDelete = { actions.deleteDownload(task.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadEpisodeRow(
    title: String,
    task: VodDownloadTask?,
    touch: Boolean,
    onCache: () -> Unit,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = TvColors.Surface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = if (touch) mobileType.body else MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                DownloadStatusLabel(task = task, touch = touch)
            }
            val activeTask = task?.takeIf { it.isActive }
            if (activeTask != null) {
                val progress = activeTask.progressPercent
                if (progress > 0) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = TvColors.Accent,
                        trackColor = TvColors.SurfaceRaised,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = TvColors.Accent,
                        trackColor = TvColors.SurfaceRaised,
                    )
                }
            }
            val taskError = task?.takeIf { it.status == VodDownloadStatus.Failed }?.error
            if (!taskError.isNullOrBlank()) {
                Text(
                    text = taskError,
                    style = if (touch) mobileType.caption else MaterialTheme.typography.bodySmall,
                    color = TvColors.Danger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    task == null -> {
                        OutlinedButton(
                            onClick = onCache,
                            modifier = Modifier.heightIn(min = if (touch) 40.dp else 36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) { Text("缓存", style = if (touch) mobileType.button else MaterialTheme.typography.labelMedium) }
                    }
                    task?.isCompleted == true -> {
                        Button(
                            onClick = onPlay,
                            modifier = Modifier.heightIn(min = if (touch) 40.dp else 36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) { Text("播放", style = if (touch) mobileType.button else MaterialTheme.typography.labelMedium) }
                        TextButton(
                            onClick = onDelete,
                            modifier = Modifier.heightIn(min = if (touch) 40.dp else 36.dp),
                        ) { Text("删除", color = TvColors.Danger) }
                    }
                    task?.isActive == true -> {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.heightIn(min = if (touch) 40.dp else 36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) { Text("取消", style = if (touch) mobileType.button else MaterialTheme.typography.labelMedium) }
                    }
                    else -> {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.heightIn(min = if (touch) 40.dp else 36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) { Text("重试", style = if (touch) mobileType.button else MaterialTheme.typography.labelMedium) }
                        TextButton(
                            onClick = onDelete,
                            modifier = Modifier.heightIn(min = if (touch) 40.dp else 36.dp),
                        ) { Text("删除", color = TvColors.Danger) }
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (task != null && task.isCompleted) {
                    Text(
                        text = formatVodDownloadBytes(task.receivedBytes),
                        style = if (touch) mobileType.caption else MaterialTheme.typography.bodySmall,
                        color = TvColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadTaskCard(
    task: VodDownloadTask,
    touch: Boolean,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val mobileType = LocalMobileTypography.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = TvColors.Surface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.episodeLabel,
                        style = if (touch) mobileType.bodyStrong else MaterialTheme.typography.bodyMedium,
                        color = TvColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = buildString {
                        append(task.statusLabel)
                        if (task.status == VodDownloadStatus.Downloading) {
                            append(" · ").append(task.progressPercent).append("%")
                            if (task.totalParts > 0) {
                                append(" · ").append(task.completedParts).append('/').append(task.totalParts).append(" 段")
                            }
                        }
                        if (task.receivedBytes > 0L) {
                            append(" · ").append(formatVodDownloadBytes(task.receivedBytes))
                        }
                    }
                    Text(
                        text = meta,
                        style = if (touch) mobileType.caption else MaterialTheme.typography.bodySmall,
                        color = if (task.status == VodDownloadStatus.Failed) TvColors.Danger else TvColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when {
                    task.isCompleted -> Button(
                        onClick = onPlay,
                        modifier = Modifier.heightIn(min = if (touch) MobileDimens.MinTouchTarget else 40.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) { Text("播放", style = if (touch) mobileType.button else MaterialTheme.typography.labelLarge) }
                    task.isActive -> OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.heightIn(min = if (touch) MobileDimens.MinTouchTarget else 40.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) { Text("取消", style = if (touch) mobileType.button else MaterialTheme.typography.labelLarge) }
                    else -> Button(
                        onClick = onRetry,
                        modifier = Modifier.heightIn(min = if (touch) MobileDimens.MinTouchTarget else 40.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) { Text("重试", style = if (touch) mobileType.button else MaterialTheme.typography.labelLarge) }
                }
            }
            if (task.isActive) {
                val progress = task.progressPercent
                if (progress > 0) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = TvColors.Accent,
                        trackColor = TvColors.SurfaceRaised,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = TvColors.Accent,
                        trackColor = TvColors.SurfaceRaised,
                    )
                }
            }
            if (task.status == VodDownloadStatus.Failed && !task.error.isNullOrBlank()) {
                Text(
                    text = task.error.orEmpty(),
                    style = if (touch) mobileType.caption else MaterialTheme.typography.bodySmall,
                    color = TvColors.Danger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.weight(1f))
                if (!task.isActive) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.heightIn(min = if (touch) 40.dp else 36.dp),
                    ) { Text("删除", color = TvColors.Danger) }
                }
            }
        }
    }
}

@Composable
private fun DownloadStatusLabel(task: VodDownloadTask?, touch: Boolean) {
    val mobileType = LocalMobileTypography.current
    val text = when {
        task == null -> "未缓存"
        task.status == VodDownloadStatus.Downloading -> "${task.statusLabel} ${task.progressPercent}%"
        else -> task.statusLabel
    }
    val color = when {
        task == null -> TvColors.TextTertiary
        task.status == VodDownloadStatus.Completed -> TvColors.Success
        task.status == VodDownloadStatus.Failed -> TvColors.Danger
        else -> TvColors.Accent
    }
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = if (touch) mobileType.caption else MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
    }
}
