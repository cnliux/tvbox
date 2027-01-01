package com.tvbox.app.domain

import kotlinx.serialization.Serializable
import java.security.MessageDigest

/** 点播离线缓存任务状态；Queued/Resolving/Downloading 属于活动态。 */
@Serializable
enum class VodDownloadStatus {
    Queued,
    Resolving,
    Downloading,
    Completed,
    Failed,
}

/**
 * 单集点播离线缓存任务（持久化到应用私有目录，不含解析后的请求头等敏感信息）。
 *
 * [localRelativePath] 相对下载根目录，例如 `<id>/index.m3u8` 或 `<id>/video.mp4`；
 * 未完成时为空。HLS 用 [mediaKind] = "hls"，直链文件为 "progressive"。
 */
@Serializable
data class VodDownloadTask(
    val id: String,
    val movieKey: String,
    val movieId: Int,
    val apiLineId: String,
    val apiLineName: String = "",
    val movieName: String,
    val posterUrl: String = "",
    val typeName: String = "",
    val remarks: String = "",
    val sourceName: String = "",
    val sourceLineId: String = "",
    val episodeIndex: Int,
    val episodeTitle: String = "",
    val totalEpisodes: Int = 0,
    val rawUrl: String = "",
    val localRelativePath: String = "",
    val mediaKind: String = "",
    val status: VodDownloadStatus = VodDownloadStatus.Queued,
    val receivedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val completedParts: Int = 0,
    val totalParts: Int = 0,
    val error: String? = null,
    val createdAtMs: Long = 0L,
    val completedAtMs: Long = 0L,
) {
    val sourceKey: String get() = vodDownloadSourceKey(sourceLineId, sourceName)

    val isActive: Boolean
        get() = status == VodDownloadStatus.Queued ||
            status == VodDownloadStatus.Resolving ||
            status == VodDownloadStatus.Downloading

    val isCompleted: Boolean get() = status == VodDownloadStatus.Completed

    val episodeLabel: String
        get() = episodeTitle.trim().ifBlank { "第 ${episodeIndex + 1} 集" }

    /** 0..100；直链按字节估算，HLS 按分片完成数估算。 */
    val progressPercent: Int
        get() = when {
            status == VodDownloadStatus.Completed -> 100
            totalBytes > 0L -> {
                val value = receivedBytes.coerceAtLeast(0L) * 100L / totalBytes
                value.coerceIn(0L, 100L).toInt()
            }
            totalParts > 0 -> {
                val value = completedParts.coerceAtLeast(0) * 100 / totalParts
                value.coerceIn(0, 100)
            }
            else -> 0
        }

    val statusLabel: String
        get() = when (status) {
            VodDownloadStatus.Queued -> "等待中"
            VodDownloadStatus.Resolving -> "解析中"
            VodDownloadStatus.Downloading -> "下载中"
            VodDownloadStatus.Completed -> "已缓存"
            VodDownloadStatus.Failed -> "下载失败"
        }
}

/** 离线缓存页的存储汇总（应用私有目录，不参与智能清理）。 */
data class VodDownloadStorageInfo(
    val usedBytes: Long = 0L,
    val freeBytes: Long = 0L,
)

/** 离线缓存分组：同一影片同一线路的剧集聚合展示。 */
data class VodDownloadGroup(
    val key: String,
    val movieKey: String,
    val sourceKey: String,
    val movieName: String,
    val posterUrl: String,
    val sourceName: String,
    val tasks: List<VodDownloadTask>,
) {
    val activeCount: Int get() = tasks.count { it.isActive }
    val completedCount: Int get() = tasks.count { it.isCompleted }
}

/** 从离线缓存构建出的可播放合成影片与起始集下标。 */
data class OfflinePlaybackSelection(
    val movie: Movie,
    val episodeIndex: Int,
)

/** 离线合成影片的 apiLineId 前缀：播放历史/恢复逻辑据此识别并跳过常规源链路。 */
const val OFFLINE_DOWNLOAD_LINE_PREFIX = "download:"

fun isOfflineDownloadLineId(apiLineId: String): Boolean =
    apiLineId.startsWith(OFFLINE_DOWNLOAD_LINE_PREFIX)

fun vodDownloadMovieKey(apiLineId: String, movieId: Int): String = "${apiLineId.trim()}:$movieId"

fun vodDownloadSourceKey(sourceLineId: String, sourceName: String): String =
    sourceLineId.trim().ifBlank { sourceName.trim() }

/**
 * 稳定任务 id：影片 + 线路 + 集下标 → 24 位十六进制摘要。
 * 同一集重复加入缓存命中同一任务，不会重复占用空间。
 */
fun vodDownloadId(
    apiLineId: String,
    movieId: Int,
    sourceLineId: String,
    sourceName: String,
    episodeIndex: Int,
): String {
    val material = buildString {
        append(apiLineId.trim())
        append('|').append(movieId)
        append('|').append(vodDownloadSourceKey(sourceLineId, sourceName))
        append('|').append(episodeIndex)
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
    return buildString(digest.size * 2) {
        digest.forEach { byte ->
            val value = byte.toInt() and 0xFF
            append(HEX_CHARS[value ushr 4])
            append(HEX_CHARS[value and 0x0F])
        }
    }.take(24)
}

private const val HEX_CHARS = "0123456789abcdef"

fun vodDownloadTaskForEpisode(
    tasks: List<VodDownloadTask>,
    apiLineId: String,
    movieId: Int,
    sourceLineId: String,
    sourceName: String,
    episodeIndex: Int,
): VodDownloadTask? {
    val id = vodDownloadId(apiLineId, movieId, sourceLineId, sourceName, episodeIndex)
    return tasks.firstOrNull { it.id == id }
}

/** 选集按钮上的缓存角标：已缓存 / 进度 / 失败；未缓存返回 null。 */
fun vodDownloadBadge(task: VodDownloadTask?): String? {
    if (task == null) return null
    return when (task.status) {
        VodDownloadStatus.Completed -> "已缓存"
        VodDownloadStatus.Failed -> "失败"
        VodDownloadStatus.Queued -> "等待中"
        VodDownloadStatus.Resolving -> "解析中"
        VodDownloadStatus.Downloading -> "${task.progressPercent}%"
    }
}

/** 活动任务优先、失败次之、已完成按完成时间倒序；同组内保持入队顺序。 */
fun sortVodDownloadTasks(tasks: List<VodDownloadTask>): List<VodDownloadTask> =
    tasks.sortedWith { left, right ->
        val rankCompare = downloadStatusRank(left.status).compareTo(downloadStatusRank(right.status))
        if (rankCompare != 0) return@sortedWith rankCompare
        when (left.status) {
            VodDownloadStatus.Completed -> right.completedAtMs.compareTo(left.completedAtMs)
            VodDownloadStatus.Failed -> right.createdAtMs.compareTo(left.createdAtMs)
            else -> left.createdAtMs.compareTo(right.createdAtMs)
        }
    }

private fun downloadStatusRank(status: VodDownloadStatus): Int = when (status) {
    VodDownloadStatus.Queued, VodDownloadStatus.Resolving, VodDownloadStatus.Downloading -> 0
    VodDownloadStatus.Failed -> 1
    VodDownloadStatus.Completed -> 2
}

/** 按影片 + 线路分组，组内按集数升序；活动任务所在的组排在最前。 */
fun groupVodDownloadTasks(tasks: List<VodDownloadTask>): List<VodDownloadGroup> {
    if (tasks.isEmpty()) return emptyList()
    val grouped = tasks.groupBy { "${it.movieKey}|${it.sourceKey}" }
    return grouped.map { (key, items) ->
        val sorted = items.sortedBy { it.episodeIndex }
        val first = sorted.first()
        VodDownloadGroup(
            key = key,
            movieKey = first.movieKey,
            sourceKey = first.sourceKey,
            movieName = first.movieName.ifBlank { "未命名影片" },
            posterUrl = first.posterUrl,
            sourceName = first.sourceName.ifBlank { "默认线路" },
            tasks = sorted,
        )
    }.sortedWith { left, right ->
        val leftActive = left.activeCount > 0
        val rightActive = right.activeCount > 0
        if (leftActive != rightActive) return@sortedWith if (leftActive) -1 else 1
        val leftTime = left.tasks.maxOfOrNull { maxOf(it.completedAtMs, it.createdAtMs) } ?: 0L
        val rightTime = right.tasks.maxOfOrNull { maxOf(it.completedAtMs, it.createdAtMs) } ?: 0L
        rightTime.compareTo(leftTime)
    }
}

/**
 * 用同一影片同一线路下已完成的缓存集拼出离线播放列表：只包含本地文件存在的集，
 * 支持在离线状态下连续播放下一集；起始集下标对应 [startTask]。
 */
fun buildOfflinePlaybackSelection(
    tasks: List<VodDownloadTask>,
    startTask: VodDownloadTask,
    localUriFor: (VodDownloadTask) -> String?,
): OfflinePlaybackSelection? {
    if (!startTask.isCompleted) return null
    val startUri = localUriFor(startTask) ?: return null
    val episodes = tasks
        .asSequence()
        .filter {
            it.isCompleted &&
                it.movieKey == startTask.movieKey &&
                it.sourceKey == startTask.sourceKey
        }
        .sortedBy { it.episodeIndex }
        .distinctBy { it.episodeIndex }
        .mapNotNull { task ->
            val uri = if (task.id == startTask.id) startUri else localUriFor(task) ?: return@mapNotNull null
            task to uri
        }
        .toList()
    if (episodes.isEmpty()) return null
    val startIndex = episodes.indexOfFirst { it.first.id == startTask.id }
    if (startIndex < 0) return null
    val movie = Movie(
        id = startTask.movieId,
        apiLineId = "$OFFLINE_DOWNLOAD_LINE_PREFIX${startTask.movieKey}:${startTask.sourceKey}",
        apiLineName = "离线缓存",
        name = startTask.movieName.ifBlank { "离线缓存" },
        typeId = 0,
        typeName = startTask.typeName,
        posterUrl = startTask.posterUrl,
        remarks = startTask.remarks.ifBlank { "离线缓存" },
        year = "",
        area = "",
        language = "",
        actor = "",
        director = "",
        duration = "",
        description = "",
        playSources = listOf(
            PlaySource(
                name = "离线缓存 · ${startTask.sourceName.ifBlank { "默认线路" }}",
                episodes = episodes.map { (task, uri) ->
                    PlayEpisode(title = task.episodeLabel, url = uri)
                },
            ),
        ),
    )
    return OfflinePlaybackSelection(movie = movie, episodeIndex = startIndex)
}

/** 应用私有目录下的离线缓存文件绝对路径（用于播放/删除校验）。 */
fun vodDownloadLocalFile(rootDir: java.io.File, task: VodDownloadTask): java.io.File? {
    val relative = task.localRelativePath.trim()
    if (relative.isEmpty()) return null
    val root = runCatching { rootDir.canonicalFile }.getOrNull() ?: return null
    val candidate = runCatching { java.io.File(root, relative).canonicalFile }.getOrNull() ?: return null
    if (candidate == root || !candidate.path.startsWith(root.path + java.io.File.separator)) return null
    return candidate
}

/** 离线缓存大小文案（B/KB/MB/GB）。 */
fun formatVodDownloadBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L)
    return when {
        value >= 1024L * 1024L * 1024L -> "%.1f GB".format(value / (1024.0 * 1024.0 * 1024.0))
        value >= 1024L * 1024L -> "%.1f MB".format(value / (1024.0 * 1024.0))
        value >= 1024L -> "%.1f KB".format(value / 1024.0)
        else -> "$value B"
    }
}
