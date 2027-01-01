package com.tvbox.app.data

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import com.tvbox.app.crash.CrashHandler
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.domain.GlobalNetdiskAccounts
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.NetdiskAuth
import com.tvbox.app.domain.PlaySource
import com.tvbox.app.domain.VodDownloadStatus
import com.tvbox.app.domain.VodDownloadStorageInfo
import com.tvbox.app.domain.VodDownloadTask
import com.tvbox.app.domain.sortVodDownloadTasks
import com.tvbox.app.domain.vodDownloadId
import com.tvbox.app.domain.vodDownloadLocalFile
import com.tvbox.app.domain.vodDownloadMovieKey
import com.tvbox.app.spider.SpiderRuntime
import com.tvbox.app.ui.P2pLink
import com.tvbox.app.ui.PlaybackTarget
import com.tvbox.app.ui.normalizePlaybackHeaders
import com.tvbox.app.ui.playbackFallbackUserAgent
import com.tvbox.app.ui.resolveVodPlaybackVariants
import com.tvbox.app.util.TLog
import com.tvbox.app.util.logSafeText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * 点播离线缓存管理器：进程内单例，负责解析直链、下载直链文件 / HLS 分片、
 * 持久化任务与状态流。前台保活由 [VodDownloadService] 负责。
 */
class VodDownloadManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val store = VodDownloadStore(appContext)
    private val client: OkHttpClient = HttpClients.vodDownload
    private val storageRoot = File(appContext.filesDir, DOWNLOAD_DIR_NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashHandler.coroutineExceptionHandler)

    private val _tasks = MutableStateFlow<List<VodDownloadTask>>(emptyList())
    val tasks: StateFlow<List<VodDownloadTask>> = _tasks.asStateFlow()

    private val loaded = CompletableDeferred<Unit>()
    private val stateLock = Any()
    private val activeIds = HashSet<String>()
    private val jobs = HashMap<String, Job>()
    private val freshResolveIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var playbackResolver: (suspend (apiLineId: String, flag: String, id: String) -> String?)? = null

    init {
        scope.launch {
            loadPersistedTasks()
            loaded.complete(Unit)
        }
    }

    private fun loadPersistedTasks() {
        val persisted = store.load()
        val normalized = persisted.map { task ->
            when {
                task.isActive -> task.copy(
                    status = VodDownloadStatus.Failed,
                    error = "上次下载中断，可重试",
                    localRelativePath = "",
                )
                task.isCompleted -> {
                    val file = vodDownloadLocalFile(storageRoot, task)
                    if (file != null && file.isFile && file.length() > 0L) {
                        task
                    } else {
                        task.copy(
                            status = VodDownloadStatus.Failed,
                            error = "缓存文件已丢失，请重新下载",
                            localRelativePath = "",
                            receivedBytes = 0L,
                            totalBytes = 0L,
                            completedParts = 0,
                            totalParts = 0,
                        )
                    }
                }
                else -> task
            }
        }
        synchronized(stateLock) {
            _tasks.value = sortVodDownloadTasks(normalized)
        }
        if (normalized != persisted) {
            store.save(_tasks.value)
        }
    }

    suspend fun awaitLoaded() {
        loaded.await()
    }

    fun setPlaybackResolver(resolver: suspend (apiLineId: String, flag: String, id: String) -> String?) {
        playbackResolver = resolver
    }

    fun localFile(task: VodDownloadTask): File? =
        vodDownloadLocalFile(storageRoot, task)?.takeIf { it.isFile }

    fun storageInfo(): VodDownloadStorageInfo {
        val root = storageRoot
        if (!root.exists()) runCatching { root.mkdirs() }
        val free = runCatching { root.usableSpace }.getOrDefault(0L)
        val used = _tasks.value.sumOf { it.receivedBytes.coerceAtLeast(0L) }
        return VodDownloadStorageInfo(usedBytes = used, freeBytes = free)
    }

    /**
     * 把当前线路选中的剧集加入缓存队列：已完成/进行中的同集跳过，失败任务按最新地址重新入队。
     * 返回本次新增/重新入队的集数。
     */
    suspend fun enqueue(movie: Movie, source: PlaySource, episodeIndices: List<Int>): Int =
        withContext(Dispatchers.IO) {
            loaded.await()
            val validIndices = episodeIndices
                .filter { it in source.episodes.indices && source.episodes[it].url.isNotBlank() }
                .distinct()
            if (validIndices.isEmpty()) return@withContext 0
            val now = System.currentTimeMillis()
            val movieKey = vodDownloadMovieKey(movie.apiLineId, movie.id)
            var added = 0
            updateTasks(persist = true) { current ->
                val byId = current.associateBy { it.id }.toMutableMap()
                for (index in validIndices) {
                    val episode = source.episodes[index]
                    val id = vodDownloadId(movie.apiLineId, movie.id, source.lineId, source.name, index)
                    val existing = byId[id]
                    if (existing != null && (existing.isActive || existing.isCompleted)) continue
                    if (existing != null) runCatching { taskDir(id).deleteRecursively() }
                    byId[id] = VodDownloadTask(
                        id = id,
                        movieKey = movieKey,
                        movieId = movie.id,
                        apiLineId = movie.apiLineId,
                        apiLineName = movie.apiLineName,
                        movieName = movie.name,
                        posterUrl = movie.posterUrl,
                        typeName = movie.typeName,
                        remarks = movie.remarks,
                        sourceName = source.name,
                        sourceLineId = source.lineId,
                        episodeIndex = index,
                        episodeTitle = episode.title,
                        totalEpisodes = source.episodes.size,
                        rawUrl = episode.url,
                        status = VodDownloadStatus.Queued,
                        createdAtMs = existing?.createdAtMs?.takeIf { it > 0L } ?: now,
                    )
                    added++
                }
                byId.values.toList()
            }
            if (added > 0) {
                pumpQueue()
                startServiceSafely()
            }
            added
        }

    /** 重试失败任务：跳过解析缓存重新解析直链，HLS 已下载分片/直链临时文件会被复用或覆盖。 */
    suspend fun retry(id: String): Boolean = withContext(Dispatchers.IO) {
        loaded.await()
        var found = false
        updateTasks(persist = true) { current ->
            current.map { task ->
                if (task.id == id && task.status == VodDownloadStatus.Failed) {
                    found = true
                    freshResolveIds += id
                    task.copy(
                        status = VodDownloadStatus.Queued,
                        error = null,
                        localRelativePath = "",
                        receivedBytes = 0L,
                        totalBytes = 0L,
                        completedParts = 0,
                        totalParts = 0,
                        completedAtMs = 0L,
                    )
                } else {
                    task
                }
            }
        }
        if (found) {
            pumpQueue()
            startServiceSafely()
        }
        found
    }

    /** 取消活动任务或删除已完成/失败任务，同时清理其缓存目录。 */
    suspend fun cancel(id: String): Boolean = withContext(Dispatchers.IO) {
        loaded.await()
        val job = synchronized(stateLock) {
            val activeJob = jobs[id]
            activeIds.remove(id)
            jobs.remove(id)
            freshResolveIds.remove(id)
            activeJob
        }
        job?.cancel()
        val existed = _tasks.value.any { it.id == id }
        updateTasks(persist = true) { current -> current.filterNot { it.id == id } }
        scope.launch {
            job?.join()
            runCatching { taskDir(id).deleteRecursively() }
            pumpQueue()
        }
        existed
    }

    suspend fun delete(id: String): Boolean = cancel(id)

    private fun updateTasks(persist: Boolean, transform: (List<VodDownloadTask>) -> List<VodDownloadTask>) {
        synchronized(stateLock) {
            val next = sortVodDownloadTasks(transform(_tasks.value))
            _tasks.value = next
            if (persist) store.save(next)
        }
    }

    private fun updateTask(
        id: String,
        persist: Boolean,
        transform: (VodDownloadTask) -> VodDownloadTask,
    ): VodDownloadTask? {
        var result: VodDownloadTask? = null
        synchronized(stateLock) {
            var changed = false
            val next = _tasks.value.map { task ->
                if (task.id == id) {
                    val transformed = transform(task)
                    if (transformed != task) changed = true
                    transformed.also { result = it }
                } else {
                    task
                }
            }
            if (!changed) return result
            val sorted = sortVodDownloadTasks(next)
            _tasks.value = sorted
            result = sorted.firstOrNull { it.id == id }
            if (persist) store.save(sorted)
        }
        return result
    }

    private fun pumpQueue() {
        val startIds = ArrayList<String>()
        synchronized(stateLock) {
            var slots = MAX_CONCURRENT_DOWNLOADS - activeIds.size
            if (slots <= 0) return
            for (task in _tasks.value) {
                if (slots <= 0) break
                if (task.status == VodDownloadStatus.Queued && activeIds.add(task.id)) {
                    startIds += task.id
                    slots--
                }
            }
        }
        startIds.forEach { id ->
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    runTask(id)
                } finally {
                    synchronized(stateLock) {
                        activeIds.remove(id)
                        jobs.remove(id)
                    }
                    pumpQueue()
                }
            }
            synchronized(stateLock) { jobs[id] = job }
            job.start()
        }
    }

    private suspend fun runTask(id: String) {
        val initial = _tasks.value.firstOrNull { it.id == id } ?: return
        if (initial.status != VodDownloadStatus.Queued) return
        updateTask(id, persist = true) {
            it.copy(
                status = VodDownloadStatus.Resolving,
                error = null,
                receivedBytes = 0L,
                totalBytes = 0L,
                completedParts = 0,
                totalParts = 0,
                localRelativePath = "",
                completedAtMs = 0L,
            )
        }
        try {
            val dir = taskDir(id)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建缓存目录")
            val usable = dir.usableSpace
            if (usable > 0L && usable < MIN_FREE_SPACE_BYTES) throw IOException("存储空间不足，请清理后重试")
            val task = _tasks.value.firstOrNull { it.id == id } ?: throw CancellationException("任务已取消")
            val bypassCache = freshResolveIds.remove(id)
            val target = resolveTarget(task, bypassCache)
            val url = target.url.trim()
            if (url.isEmpty()) throw IOException("解析视频地址失败")
            if (P2pLink.of(task.rawUrl) != null || P2pLink.of(url) != null) {
                throw IOException("磁力/电驴等 P2P 链接暂不支持离线缓存")
            }
            if (isDashTarget(url, target.mime)) throw IOException("该视频为 DASH 格式，暂不支持离线缓存")
            if (isHlsTarget(url, target.mime)) {
                downloadHls(task, target, dir)
            } else {
                downloadProgressive(task, target, dir)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            TLog.w(TAG) { "缓存失败 id=${id.take(8)} err=${logSafeText(error.message)}" }
            updateTask(id, persist = true) { current ->
                if (current.status == VodDownloadStatus.Completed) {
                    current
                } else {
                    current.copy(
                        status = VodDownloadStatus.Failed,
                        error = friendlyDownloadError(error),
                        localRelativePath = "",
                        completedAtMs = 0L,
                    )
                }
            }
        }
    }

    private suspend fun resolveTarget(task: VodDownloadTask, bypassCache: Boolean): PlaybackTarget {
        val resolver = playbackResolver ?: throw IOException("解析器未初始化，请返回应用后重试")
        val variants = resolveVodPlaybackVariants(
            context = appContext,
            rawUrl = task.rawUrl,
            sourceLineId = task.sourceLineId,
            sourceName = task.sourceName,
            resolvePlayback = { apiLineId, flag, id -> resolver(apiLineId, flag, id) },
            allowSniff = true,
            bypassCache = bypassCache,
        )
        return variants?.selected?.target ?: run {
            val message = runCatching { SpiderRuntime.lastPlaybackMessage() }.getOrDefault("").trim()
            throw IOException(message.ifBlank { "解析视频地址失败，该来源可能不支持离线缓存" })
        }
    }

    private suspend fun downloadProgressive(task: VodDownloadTask, target: PlaybackTarget, dir: File) {
        val headers = requestHeadersFor(target.url, target.headers)
        val request = Request.Builder().url(target.url).applyHeaders(headers).build()
        val call = client.newCall(request)
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("下载失败：HTTP ${response.code}")
                val finalUrl = response.request.url.toString()
                val contentType = response.header("Content-Type").orEmpty()
                val hasKnownExt = mediaFileExtension(finalUrl, "").isNotEmpty()
                val looksHlsByBody = !hasKnownExt && target.mime.isBlank() &&
                    response.peekBody(512L).string()
                        .trimStart('\uFEFF').trimStart()
                        .startsWith("#EXTM3U", ignoreCase = true)
                val looksHls = contentType.contains("mpegurl", ignoreCase = true) ||
                    isHlsTarget(finalUrl, target.mime) || looksHlsByBody
                if (looksHls) {
                    response.close()
                    downloadHls(task, target.copy(url = finalUrl), dir)
                    return
                }
                if (contentType.contains("text/html", ignoreCase = true)) {
                    throw IOException("解析结果不是视频地址（返回了网页）")
                }
                val ext = mediaFileExtension(finalUrl, contentType.ifBlank { target.mime }).ifBlank { "mp4" }
                val finalFile = File(dir, "video.$ext")
                val partialFile = File(dir, "video.$ext.part")
                val total = response.body.contentLength().takeIf { it > 0L } ?: 0L
                if (total > 0L) {
                    val usable = dir.usableSpace
                    if (usable > 0L && usable < total + MIN_FREE_SPACE_BYTES) {
                        val needMb = (total + MIN_FREE_SPACE_BYTES) / (1024L * 1024L)
                        throw IOException("存储空间不足，至少需要 ${needMb}MB 可用空间")
                    }
                }
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = VodDownloadStatus.Downloading,
                        mediaKind = "progressive",
                        totalBytes = total,
                        receivedBytes = 0L,
                        completedParts = 0,
                        totalParts = 0,
                    )
                }
                if (partialFile.exists()) partialFile.delete()
                var received = 0L
                var lastEmit = 0L
                response.body.byteStream().use { input ->
                    FileOutputStream(partialFile, false).use { output ->
                        val buffer = ByteArray(READ_BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            received += count
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmit >= PROGRESS_UPDATE_INTERVAL_MS) {
                                lastEmit = now
                                updateTask(task.id, persist = false) { it.copy(receivedBytes = received, totalBytes = total) }
                            }
                        }
                    }
                }
                if (received <= 0L) {
                    partialFile.delete()
                    throw IOException("缓存文件为空，请重试")
                }
                if (total > 0L && received != total) {
                    partialFile.delete()
                    throw IOException("下载不完整，请重试")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partialFile.renameTo(finalFile)) {
                    partialFile.copyTo(finalFile, overwrite = true)
                    partialFile.delete()
                }
                val size = finalFile.length()
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = VodDownloadStatus.Completed,
                        localRelativePath = "${task.id}/video.$ext",
                        mediaKind = "progressive",
                        receivedBytes = size,
                        totalBytes = size,
                        completedAtMs = System.currentTimeMillis(),
                        error = null,
                    )
                }
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private suspend fun downloadHls(task: VodDownloadTask, target: PlaybackTarget, dir: File) {
        val headers = requestHeadersFor(target.url, target.headers)
        val first = fetchText(target.url, headers, MAX_PLAYLIST_BYTES, "m3u8 播放列表")
        var videoUrl = first.finalUrl
        var videoText = first.text
        var master: HlsMasterPlaylist? = null
        var selectedVariant: HlsMasterVariant? = null
        var audioRendition: HlsMasterRendition? = null
        var audioFetched: FetchedText? = null
        if (isHlsMasterPlaylist(videoText)) {
            val parsedMaster = parseHlsMasterPlaylist(videoText, first.finalUrl)
            master = parsedMaster
            val unsupportedSession = parsedMaster.sessionKeyMethods.filterNot {
                it.equals("AES-128", ignoreCase = true) || it == "NONE"
            }
            if (unsupportedSession.isNotEmpty()) {
                throw IOException("该视频使用不支持的加密方式（${unsupportedSession.joinToString("/")}），暂不支持离线缓存")
            }
            val variant = parsedMaster.selectVariant() ?: throw IOException("m3u8 主播放列表没有可用清晰度")
            selectedVariant = variant
            val videoFetched = fetchText(variant.uri, headers, MAX_PLAYLIST_BYTES, "m3u8 视频列表")
            videoUrl = videoFetched.finalUrl
            videoText = videoFetched.text
            audioRendition = parsedMaster.audioFor(variant)
            val audioUri = audioRendition?.uri
            if (!audioUri.isNullOrBlank()) {
                audioFetched = fetchText(audioUri, headers, MAX_PLAYLIST_BYTES, "m3u8 音频列表")
            }
        }
        val videoPlaylist = parseHlsMediaPlaylist(videoText, videoUrl)
        validateHlsMediaPlaylist(videoPlaylist, master?.hasSessionKey == true)
        val audioData = audioFetched?.let { fetched ->
            val parsed = parseHlsMediaPlaylist(fetched.text, fetched.finalUrl)
            validateHlsMediaPlaylist(parsed, master?.hasSessionKey == true)
            parsed to fetched.finalUrl
        }
        val totalParts = videoPlaylist.segments.size + (audioData?.first?.segments?.size ?: 0)
        if (totalParts <= 0) throw IOException("m3u8 播放列表没有可下载的分片")
        updateTask(task.id, persist = true) {
            it.copy(
                status = VodDownloadStatus.Downloading,
                mediaKind = "hls",
                totalParts = totalParts,
                completedParts = 0,
                receivedBytes = 0L,
                totalBytes = 0L,
            )
        }
        val progress = HlsProgress(task.id, totalParts)
        val hasAudio = audioData != null
        val videoPlaylistName = if (master != null && hasAudio) "video.m3u8" else "index.m3u8"
        val audioPlaylistName = if (hasAudio) "audio.m3u8" else null
        downloadHlsMediaPlaylist(videoPlaylist, headers, dir, "v", videoPlaylistName, progress)
        if (audioData != null && audioPlaylistName != null) {
            downloadHlsMediaPlaylist(audioData.first, headers, dir, "a", audioPlaylistName, progress)
        }
        if (master != null && selectedVariant != null && hasAudio && audioPlaylistName != null) {
            val localMaster = buildLocalMasterPlaylist(
                master = master,
                variant = selectedVariant,
                localVideoPlaylistName = videoPlaylistName,
                audio = audioRendition,
                localAudioPlaylistName = audioPlaylistName,
            )
            File(dir, "index.m3u8").writeText(localMaster, Charsets.UTF_8)
        }
        val size = runCatching { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
        updateTask(task.id, persist = true) {
            it.copy(
                status = VodDownloadStatus.Completed,
                localRelativePath = "${task.id}/index.m3u8",
                mediaKind = "hls",
                receivedBytes = size,
                totalBytes = size,
                completedParts = totalParts,
                totalParts = totalParts,
                completedAtMs = System.currentTimeMillis(),
                error = null,
            )
        }
    }

    private fun validateHlsMediaPlaylist(playlist: HlsMediaPlaylist, hasSessionKey: Boolean) {
        if (!playlist.isFinishedVod) {
            throw IOException("仅支持点播 m3u8，直播或未完结的流暂不支持缓存")
        }
        val unsupported = playlist.unsupportedEncryptionMethods
        if (unsupported.isNotEmpty()) {
            throw IOException("该视频使用不支持的加密方式（${unsupported.joinToString("/")}），暂不支持离线缓存")
        }
        val hasAesKey = playlist.lines.any { it is HlsMediaLine.Key && it.method == "AES-128" }
        if (hasAesKey) {
            val missingUri = playlist.lines.any {
                it is HlsMediaLine.Key && it.method == "AES-128" && it.uri.isNullOrBlank()
            }
            if (missingUri) throw IOException("m3u8 加密信息缺少密钥地址")
        }
        if (hasSessionKey && playlist.encryptionMethods.isEmpty()) {
            throw IOException("该视频使用加密流，暂不支持离线缓存")
        }
    }

    private suspend fun downloadHlsMediaPlaylist(
        playlist: HlsMediaPlaylist,
        headers: Map<String, String>,
        dir: File,
        prefix: String,
        playlistLocalName: String,
        progress: HlsProgress,
    ) {
        val keyFiles = LinkedHashMap<String, String>()
        val mapFiles = LinkedHashMap<String, String>()
        val segmentNames = ArrayList<String>()
        val hasMap = playlist.lines.any { it is HlsMediaLine.InitMap && !it.uri.isNullOrBlank() }
        val fallbackSegmentExt = if (hasMap) "m4s" else "ts"
        playlist.lines.forEach { entry ->
            when (entry) {
                is HlsMediaLine.Key -> {
                    val uri = entry.uri
                    if (entry.method != "NONE" && uri != null && uri.isNotBlank()) {
                        keyFiles.getOrPut(uri) { "${prefix}_key_${keyFiles.size}.key" }
                    }
                }
                is HlsMediaLine.InitMap -> {
                    val uri = entry.uri
                    if (uri != null && uri.isNotBlank()) {
                        val mapKey = hlsMapKey(entry)
                        mapFiles.getOrPut(mapKey) {
                            "${prefix}_init_${mapFiles.size}.${hlsFileExtension(uri, "mp4")}"
                        }
                    }
                }
                else -> Unit
            }
        }
        playlist.segments.forEachIndexed { index, segment ->
            val ext = hlsFileExtension(segment.uri, fallbackSegmentExt)
            segmentNames += "${prefix}_seg_${index.toString().padStart(5, '0')}.$ext"
        }
        keyFiles.forEach { (uri, name) ->
            val dest = File(dir, name)
            if (!(dest.isFile && dest.length() > 0L)) {
                downloadKey(uri, headers, dest, progress)
            }
        }
        mapFiles.forEach { (mapKey, name) ->
            val dest = File(dir, name)
            if (!(dest.isFile && dest.length() > 0L)) {
                val parts = mapKey.split('|')
                val uri = parts[0]
                val offset = parts.getOrNull(1)?.toLongOrNull() ?: -1L
                val length = parts.getOrNull(2)?.toLongOrNull() ?: -1L
                val range = if (offset >= 0L && length > 0L) HlsByteRange(length, offset) else null
                downloadResource(uri, range, headers, dest, progress)
            }
        }
        val semaphore = Semaphore(HLS_PARALLEL_SEGMENTS)
        playlist.segments.withIndex().chunked(HLS_SEGMENT_CHUNK).forEach { chunk ->
            coroutineScope {
                chunk.map { indexed ->
                    async {
                        semaphore.withPermit {
                            val index = indexed.index
                            val segment = indexed.value
                            val dest = File(dir, segmentNames[index])
                            if (dest.isFile && dest.length() > 0L) {
                                progress.completePart()
                            } else {
                                downloadResource(segment.uri, segment.byteRange, headers, dest, progress)
                                progress.completePart()
                            }
                        }
                    }
                }.awaitAll()
            }
        }
        val localPlaylist = buildLocalMediaPlaylist(
            playlist = playlist,
            keyLocalName = { key -> key.uri?.let { keyFiles[it] } },
            mapLocalName = { map -> mapFiles[hlsMapKey(map)] },
            segmentLocalName = { index, _ -> segmentNames[index] },
        )
        File(dir, playlistLocalName).writeText(localPlaylist, Charsets.UTF_8)
    }

    private fun hlsMapKey(map: HlsMediaLine.InitMap): String =
        "${map.uri.orEmpty()}|${map.byteRange?.offset ?: -1L}|${map.byteRange?.length ?: -1L}"

    private suspend fun downloadKey(
        uri: String,
        headers: Map<String, String>,
        dest: File,
        progress: HlsProgress,
    ) {
        val bytes = if (uri.startsWith("data:", ignoreCase = true)) {
            decodeKeyDataUri(uri)
        } else {
            fetchBytes(uri, headers, MAX_KEY_BYTES, "加密密钥")
        }
        if (bytes.isEmpty()) throw IOException("加密密钥为空")
        val part = File(dest.parentFile, dest.name + ".part")
        part.writeBytes(bytes)
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            part.copyTo(dest, overwrite = true)
            part.delete()
        }
        progress.addBytes(bytes.size)
    }

    private fun decodeKeyDataUri(uri: String): ByteArray {
        val comma = uri.indexOf(',')
        if (comma < 0) throw IOException("加密密钥 data URI 无效")
        val meta = uri.substring(0, comma)
        val payload = uri.substring(comma + 1)
        return runCatching {
            if (meta.contains(";base64", ignoreCase = true)) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
            }
        }.getOrElse { throw IOException("加密密钥 data URI 无效") }
    }

    private suspend fun downloadResource(
        url: String,
        byteRange: HlsByteRange?,
        headers: Map<String, String>,
        dest: File,
        progress: HlsProgress,
    ) {
        val part = File(dest.parentFile, dest.name + ".part")
        if (part.exists()) part.delete()
        val builder = Request.Builder().url(url).applyHeaders(headers)
        if (byteRange != null) {
            builder.header("Range", "bytes=${byteRange.offset}-${byteRange.endInclusive}")
        }
        val call = client.newCall(builder.build())
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("分片下载失败：HTTP ${response.code}")
                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    throw IOException("分片返回网页而非视频")
                }
                var written = 0L
                response.body.byteStream().use { input ->
                    FileOutputStream(part, false).use { output ->
                        val onBytes: (Int) -> Unit = { count ->
                            written += count
                            progress.addBytes(count)
                        }
                        if (byteRange != null && response.code == 200) {
                            skipExactly(input, byteRange.offset)
                            copyExactly(input, output, byteRange.length, onBytes)
                        } else if (byteRange != null) {
                            copyExactly(input, output, byteRange.length, onBytes)
                        } else {
                            copyAll(input, output, onBytes)
                        }
                    }
                }
                if (written <= 0L) throw IOException("分片内容为空")
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
            }
        } catch (error: Throwable) {
            runCatching { part.delete() }
            throw error
        } finally {
            cancellation?.dispose()
        }
    }

    private suspend fun fetchText(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long,
        label: String,
    ): FetchedText {
        val request = Request.Builder().url(url).applyHeaders(headers).build()
        val call = client.newCall(request)
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("${label}获取失败：HTTP ${response.code}")
                if (response.body.contentLength() > maxBytes) throw IOException("${label}过大")
                val bytes = readLimitedBytes(response.body.byteStream(), maxBytes, "${label}过大")
                val charset = charsetFromContentType(response.header("Content-Type")) ?: Charsets.UTF_8
                return FetchedText(response.request.url.toString(), String(bytes, charset))
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private suspend fun fetchBytes(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long,
        label: String,
    ): ByteArray {
        val request = Request.Builder().url(url).applyHeaders(headers).build()
        val call = client.newCall(request)
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("${label}获取失败：HTTP ${response.code}")
                if (response.body.contentLength() > maxBytes) throw IOException("${label}过大")
                return readLimitedBytes(response.body.byteStream(), maxBytes, "${label}过大")
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private suspend fun readLimitedBytes(input: InputStream, maxBytes: Long, tooLargeMessage: String): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) throw IOException(tooLargeMessage)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun charsetFromContentType(header: String?): java.nio.charset.Charset? {
        if (header.isNullOrBlank()) return null
        val match = Regex("charset\\s*=\\s*\"?([A-Za-z0-9._-]+)\"?", RegexOption.IGNORE_CASE)
            .find(header) ?: return null
        val name = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (name.isEmpty()) return null
        return runCatching { java.nio.charset.Charset.forName(name) }.getOrNull()
    }

    private suspend fun copyAll(input: InputStream, output: FileOutputStream, onBytes: (Int) -> Unit): Long {
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
            total += count
            onBytes(count)
        }
        return total
    }

    private suspend fun copyExactly(
        input: InputStream,
        output: FileOutputStream,
        length: Long,
        onBytes: (Int) -> Unit,
    ): Long {
        if (length <= 0L) return 0L
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var remaining = length
        var total = 0L
        while (remaining > 0L) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (count < 0) throw IOException("分片下载不完整")
            output.write(buffer, 0, count)
            remaining -= count
            total += count
            onBytes(count)
        }
        return total
    }

    private suspend fun skipExactly(input: InputStream, length: Long) {
        if (length <= 0L) return
        val buffer = ByteArray(8 * 1024)
        var remaining = length
        while (remaining > 0L) {
            currentCoroutineContext().ensureActive()
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
                continue
            }
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (count < 0) throw IOException("分片下载不完整")
            remaining -= count
        }
    }

    private fun requestHeadersFor(url: String, baseHeaders: Map<String, String>): Map<String, String> {
        val normalized = normalizePlaybackHeaders(baseHeaders)
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        val netdisk = if (host.isNotBlank()) {
            runCatching { NetdiskAuth.authHeadersFor(host, GlobalNetdiskAccounts.value) }
                .getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        val merged = LinkedHashMap<String, String>()
        netdisk.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) merged[key] = value
        }
        normalized.forEach { (key, value) -> merged[key] = value }
        if (merged.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            merged["User-Agent"] = playbackFallbackUserAgent(host)
        }
        return merged
    }

    private fun Request.Builder.applyHeaders(headers: Map<String, String>): Request.Builder {
        headers.forEach { (key, value) ->
            val name = key.trim()
            val text = value.trim()
            if (name.isEmpty() || text.isEmpty()) return@forEach
            if (name.lowercase() in RESTRICTED_REQUEST_HEADERS) return@forEach
            header(name, text)
        }
        return this
    }

    private fun mediaFileExtension(url: String, mime: String): String {
        val path = runCatching { java.net.URI(url).path }.getOrNull()
            ?: url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('.', "").lowercase()
        if (ext in PROGRESSIVE_MEDIA_EXTENSIONS) return ext
        val type = mime.lowercase()
        return when {
            type.contains("mpegurl") -> "m3u8"
            type.contains("matroska") -> "mkv"
            type.contains("webm") -> "webm"
            type.contains("mp2t") -> "ts"
            type.contains("flv") -> "flv"
            type.contains("quicktime") -> "mov"
            type.contains("mp4") -> "mp4"
            type.contains("mpeg") -> "mp4"
            type.contains("audio/mpeg") -> "mp3"
            type.contains("audio/mp4") || type.contains("audio/x-m4a") -> "m4a"
            type.contains("audio/aac") -> "aac"
            else -> ""
        }
    }

    private fun isHlsTarget(url: String, mime: String): Boolean {
        if (mime.contains("mpegurl", ignoreCase = true)) return true
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".m3u8") || path.endsWith(".m3u")
    }

    private fun isDashTarget(url: String, mime: String): Boolean {
        if (mime.contains("dash+xml", ignoreCase = true)) return true
        return url.substringBefore('?').substringBefore('#').lowercase().endsWith(".mpd")
    }

    private fun taskDir(id: String): File = File(storageRoot, id)

    private fun startServiceSafely() {
        runCatching { VodDownloadService.start(appContext) }
            .onFailure { TLog.w(TAG) { "无法启动缓存前台服务：${logSafeText(it.message)}" } }
    }

    private fun friendlyDownloadError(error: Throwable): String {
        val raw = error.message?.trim().orEmpty()
        if (raw.isBlank()) return "下载失败，请重试"
        val lower = raw.lowercase()
        return when {
            error is java.net.SocketTimeoutException || lower.contains("timeout") || lower.contains("timed out") ->
                "下载超时，请检查网络后重试"
            error is java.net.UnknownHostException -> "网络不可用或域名解析失败"
            else -> logSafeText(raw).take(160).ifBlank { "下载失败，请重试" }
        }
    }

    private data class FetchedText(val finalUrl: String, val text: String)

    private inner class HlsProgress(private val taskId: String, private val totalParts: Int) {
        private val lock = Any()
        private var completedParts = 0
        private var bytes = 0L
        private var lastEmitAt = 0L

        fun addBytes(count: Int) {
            if (count <= 0) return
            synchronized(lock) {
                bytes += count
                val now = SystemClock.elapsedRealtime()
                if (now - lastEmitAt >= PROGRESS_UPDATE_INTERVAL_MS) {
                    lastEmitAt = now
                    emitLocked()
                }
            }
        }

        fun completePart() {
            synchronized(lock) {
                completedParts++
                val now = SystemClock.elapsedRealtime()
                if (completedParts >= totalParts || now - lastEmitAt >= PROGRESS_UPDATE_INTERVAL_MS) {
                    lastEmitAt = now
                    emitLocked()
                }
            }
        }

        private fun emitLocked() {
            val parts = completedParts
            val received = bytes
            updateTask(taskId, persist = false) {
                it.copy(completedParts = parts, receivedBytes = received)
            }
        }
    }

    companion object {
        private const val TAG = "VodDownload"
        internal const val DOWNLOAD_DIR_NAME = "vod_downloads"
        private const val MAX_CONCURRENT_DOWNLOADS = 2
        private const val HLS_PARALLEL_SEGMENTS = 4
        private const val HLS_SEGMENT_CHUNK = 64
        private const val PROGRESS_UPDATE_INTERVAL_MS = 250L
        private const val MIN_FREE_SPACE_BYTES = 32L * 1024L * 1024L
        private const val MAX_PLAYLIST_BYTES = 8L * 1024L * 1024L
        private const val MAX_KEY_BYTES = 64L * 1024L
        private const val READ_BUFFER_BYTES = 64 * 1024

        private val PROGRESSIVE_MEDIA_EXTENSIONS = setOf(
            "mp4", "m4v", "mkv", "webm", "flv", "ts", "mov", "avi", "rmvb", "mp3", "m4a", "aac",
        )

        private val RESTRICTED_REQUEST_HEADERS = setOf(
            "host", "content-length", "connection", "transfer-encoding", "upgrade", "accept-encoding", "range",
        )

        @Volatile
        private var instance: VodDownloadManager? = null

        fun getInstance(context: Context): VodDownloadManager =
            instance ?: synchronized(this) {
                instance ?: VodDownloadManager(context.applicationContext).also { instance = it }
            }

        fun getInstance(
            context: Context,
            resolver: suspend (apiLineId: String, flag: String, id: String) -> String?,
        ): VodDownloadManager = getInstance(context).also { it.setPlaybackResolver(resolver) }
    }
}
