package com.tvbox.app.data

import com.tvbox.app.util.logSafeText

import android.content.Context
import com.tvbox.app.domain.PlatformLiveChannel
import com.tvbox.app.domain.PlatformLiveCategory
import com.tvbox.app.domain.PlatformLiveParentCategory
import com.tvbox.app.domain.PlatformLiveRoom
import com.tvbox.app.domain.PlatformLiveSite
import com.tvbox.app.domain.PlatformLiveStreamCandidate
import com.tvbox.app.domain.ResolvedPlatformLiveStream
import com.tvbox.app.data.live.LiveLineLatency
import com.tvbox.app.data.live.LiveLineNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

// 契约与分页/分类树模型已迁移到 domain；保留同包别名，确保既有 import 与 public API 不变。
typealias PlatformLiveRepository = com.tvbox.app.domain.PlatformLiveRepository
typealias PlatformLiveRoomsPage = com.tvbox.app.domain.PlatformLiveRoomsPage
typealias PlatformLiveCategoryTree = com.tvbox.app.domain.PlatformLiveCategoryTree

/**
 * APK 内置的平台直播解析器。
 *
 * 解析逻辑由 Go 实现（platform_live_go），通过 gomobile bind 产出的
 * `libs/platformlive.aar` 提供，安装即可用，无需部署任何服务端。
 * 同一份 Go 源码另提供 `cmd/platform-live-server` HTTP 形态，供局域网排查与工具复用。
 */
class EmbeddedPlatformLiveRepository(
    context: Context? = null,
) : PlatformLiveRepository, AutoCloseable {
    private val appContext = context?.applicationContext

    companion object {
        /** 桥接调用超时秒数：覆盖最慢路径（哔哩 WBI 多次重试 + 分类/房间列表）。 */
        private const val BRIDGE_TIMEOUT_SECONDS = 30L
    }

    /** 单一常驻 daemon 工作线程：所有桥接调用在此串行执行，卡住的 JNI 线程最多泄漏 1 个。 */
    private val bridgeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "platform-live-bridge").apply { isDaemon = true }
    }

    /** 最近一次桥接调用；用于超时后判断工作线程是否仍被卡住的调用占用。 */
    private var lastBridgeFuture: java.util.concurrent.Future<*>? = null

    /** 最近一次调用是否超时（工作线程可能仍被该调用阻塞）。 */
    @Volatile
    private var lastBridgeTimedOut = false

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    /**
     * ViewModel 销毁时释放桥接线程：singleThreadExecutor 的核心线程不会自行超时，
     * 不 shutdown 会随每次 Activity 重建累积一个 daemon 线程（GC root）。
     * 卡住的 JNI 无法被中断，cancel(true) 只是尽力而为，shutdownNow 回收线程资源。
     */
    override fun close() {
        runCatching { lastBridgeFuture?.cancel(true) }
        lastBridgeFuture = null
        lastBridgeTimedOut = false
        runCatching { bridgeExecutor.shutdownNow() }
    }

    override suspend fun getChannels(): List<PlatformLiveChannel> = withContext(Dispatchers.IO) {
        val body = callBridge { platformlive.Platformlive.channelsJson() }
        val response = runCatching { json.decodeFromString<PlatformLiveCatalogResponse>(body) }
            .getOrElse { throw IOException("平台直播频道目录格式错误", it) }
        response.channels
            .mapNotNull { it.toDomainOrNull() }
            .distinctBy { it.id }
            .mapIndexed { index, channel -> channel.copy(number = index + 1) }
    }

    override suspend fun getSites(): List<PlatformLiveSite> = withContext(Dispatchers.IO) {
        val body = callBridge { platformlive.Platformlive.sitesJson() }
        val response = runCatching { json.decodeFromString<PlatformLiveSitesResponse>(body) }
            .getOrElse { throw IOException("平台直播平台列表格式错误", it) }
        response.sites.mapNotNull { it.toDomainOrNull() }
    }

    override suspend fun getCategoryTree(site: String): PlatformLiveCategoryTree = withContext(Dispatchers.IO) {
        val body = callBridge { platformlive.Platformlive.categoriesJson(site) }
        val response = runCatching { json.decodeFromString<PlatformLiveCategoriesResponse>(body) }
            .getOrElse { throw IOException("平台直播分类列表格式错误", it) }
        val categories = response.categories.mapNotNull { it.toDomainOrNull() }
        val parentCategories = response.parentCategories
            .mapNotNull { it.toDomainOrNull() }
            .ifEmpty {
                categories
                    .filter { it.parentId.isNotBlank() && it.parentName.isNotBlank() }
                    .distinctBy { it.parentId }
                    .map { category ->
                        PlatformLiveParentCategory(
                            id = category.parentId,
                            name = category.parentName,
                            cover = "",
                        )
                    }
            }
        PlatformLiveCategoryTree(
            parentCategories = parentCategories.distinctBy { it.id },
            categories = categories.distinctBy { it.id },
        )
    }

    override suspend fun getRooms(
        site: String,
        categoryId: String,
        page: Int,
    ): PlatformLiveRoomsPage = withContext(Dispatchers.IO) {
        val normalizedPage = page.coerceAtLeast(1)
        val body = callBridge { platformlive.Platformlive.roomsJson(site, categoryId, normalizedPage.toString()) }
        val response = runCatching { json.decodeFromString<PlatformLiveRoomsResponse>(body) }
            .getOrElse { throw IOException("平台直播房间列表格式错误", it) }
        PlatformLiveRoomsPage(
            page = response.page.coerceAtLeast(1),
            pageCount = response.pageCount.coerceAtLeast(1),
            rooms = response.rooms.mapNotNull { it.toDomainOrNull(site) },
        )
    }

    override suspend fun resolve(
        room: PlatformLiveRoom,
        forceRefresh: Boolean,
    ): ResolvedPlatformLiveStream = withContext(Dispatchers.IO) {
        val body = callBridge {
            platformlive.Platformlive.resolveJson(room.site, room.roomId, if (forceRefresh) "1" else "0")
        }
        val response = runCatching { json.decodeFromString<PlatformLiveResolveResponse>(body) }
            .getOrElse { throw IOException("平台直播解析结果格式错误", it) }
        if (!response.live) throw IOException("该房间当前未开播")
        // 每条候选独立推断协议：桥接层顶层 protocol 只代表首条线路，
        // 若混合 FLV/HLS 会被统一覆盖，导致续流代理误判（漏代理或把 m3u8 交给 FLV 代理）。
        val rawCandidates = response.streams
            .mapNotNull { dto ->
                dto.toDomainOrNull(response.protocol)?.copy(
                    protocol = LiveLineNormalizer.inferProtocol(dto.url, response.protocol),
                )
            }
            .ifEmpty {
                listOfNotNull(
                    PlatformLiveStreamCandidateDto(
                        cdn = "默认",
                        protocol = response.protocol,
                        url = response.url,
                    ).toDomainOrNull(response.protocol)?.copy(
                        protocol = LiveLineNormalizer.inferProtocol(response.url, response.protocol),
                    ),
                )
            }
        val baseHeaders = response.headers
            .mapNotNull { (key, value) ->
                val normalizedKey = key.trim()
                val normalizedValue = value.trim()
                normalizedKey.takeIf { it.isNotBlank() }?.let { it to normalizedValue }
            }
            .toMap()
        // 线路修复（纯客户端，见 LiveLineNormalizer）：
        //  - 补/纠正 codec 参数，避免虎牙下发 HEVC 导致「有声音没画面」；
        //  - 去掉重复查询参数，否则 CDN 会直接返回 HTML（表现为无法连接）；
        //  - 按规范化地址去重，避免「移动端」候选与 PC 候选实际是同一路流。
        val repaired = LiveLineNormalizer.normalizeCandidates(
            site = room.site,
            candidates = rawCandidates.map { Triple(it.cdn, it.protocol, it.url) },
        )
        if (repaired.isEmpty()) {
            throw IOException("解析服务未返回有效播放地址")
        }
        // 并发测各线路首字节延迟（TTFB），供线路列表显示「AL · 220ms」副标题。
        // 只读约 2KB 就断开，对 CDN 与流量几乎无成本；失败记 -1，UI 不显示副标题。
        val latencies = LiveLineLatency.measure(
            repaired.map { (_, _, url) ->
                url to LiveLineNormalizer.headersFor(room.site, url, baseHeaders)
            },
        )
        val candidates = repaired.mapIndexed { index, (cdn, protocol, url) ->
            PlatformLiveStreamCandidate(
                cdn = cdn,
                protocol = protocol,
                url = url,
                latencyMs = latencies.getOrElse(index) { -1 },
            )
        }
        ResolvedPlatformLiveStream(
            channelId = room.id,
            title = response.title.trim().ifBlank { room.title },
            anchor = response.anchor.trim(),
            quality = response.quality.trim().ifBlank { "自动" },
            // 每条候选的签名参数可能不同（ctype/t 参与 wsSecret），
            // 因此请求头按「当前首条线路」给出，切线路时由播放页重新取。
            headers = LiveLineNormalizer.headersFor(
                site = room.site,
                url = candidates.first().url,
                baseHeaders = baseHeaders,
            ),
            candidates = candidates,
        )
    }

    /**
     * 调用 Go 桥接（gomobile bind 的 platformlive 包）。
     *
     * 错误包装保持与旧版 Python 桥接一致的语义：解析异常取最后一行描述，
     * 便于 UI 直接展示"斗鱼取流失败..." 等具体原因。
     *
     * 超时兜底：桥接调用是阻塞 JNI，协程取消无法中断；历史上出现过
     * 哔哩房间解析在 JNI 内无限卡住、整页永久 loading 的问题。这里把
     * 调用提交到单一常驻 daemon 工作线程并限时等待：
     *  - 超时立即向 UI 返回错误；
     *  - 卡住的 JNI 调用只会占用这一个工作线程（不再每次新建线程累积泄漏）；
     *  - 上一次调用超时且尚未真正结束时，新调用快速失败并给出明确提示，
     *    避免在队列后排着无意义地等满 30 秒。
     */
    @Synchronized
    private fun callBridge(block: () -> String): String {
        ensureBridgeStarted()
        val previous = lastBridgeFuture
        if (lastBridgeTimedOut && previous != null && !previous.isDone) {
            throw IOException("上一次解析仍在后台执行（解析线程被卡住），请稍后重试或重启应用")
        }
        lastBridgeTimedOut = false
        val future = bridgeExecutor.submit(java.util.concurrent.Callable(block))
        lastBridgeFuture = future
        return try {
            future.get(BRIDGE_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        } catch (error: CancellationException) {
            future.cancel(true)
            throw error
        } catch (error: java.util.concurrent.TimeoutException) {
            lastBridgeTimedOut = true
            throw IOException("平台直播解析超时（${BRIDGE_TIMEOUT_SECONDS}s），请稍后重试", error)
        } catch (error: java.util.concurrent.ExecutionException) {
            throw IOException(bridgeErrorMessage(error.cause ?: error), error.cause ?: error)
        } catch (error: Throwable) {
            throw IOException(bridgeErrorMessage(error), error)
        }
    }

    private fun ensureBridgeStarted() {
        PlatformLiveGoBridge.start(appContext)
    }

    private fun bridgeErrorMessage(error: Throwable): String {
        val raw = error.message?.trim()
        if (raw.isNullOrBlank()) return "直播解析失败"
        return logSafeText(raw)
    }
}

@Serializable
private data class PlatformLiveCatalogResponse(
    val channels: List<PlatformLiveChannelDto> = emptyList(),
)

@Serializable
private data class PlatformLiveSitesResponse(
    val sites: List<PlatformLiveSiteDto> = emptyList(),
)

@Serializable
private data class PlatformLiveSiteDto(
    val id: String = "",
    val name: String = "",
    val description: String = "",
) {
    fun toDomainOrNull(): PlatformLiveSite? {
        val normalizedId = id.trim().lowercase()
        val normalizedName = name.trim()
        if (normalizedId.isBlank() || normalizedName.isBlank()) return null
        return PlatformLiveSite(
            id = normalizedId,
            name = normalizedName,
            description = description.trim(),
        )
    }
}

@Serializable
private data class PlatformLiveCategoriesResponse(
    val parentCategories: List<PlatformLiveParentCategoryDto> = emptyList(),
    val categories: List<PlatformLiveCategoryDto> = emptyList(),
)

@Serializable
private data class PlatformLiveParentCategoryDto(
    val id: String = "",
    val name: String = "",
    val cover: String = "",
) {
    fun toDomainOrNull(): PlatformLiveParentCategory? {
        val normalizedId = id.trim()
        val normalizedName = name.trim()
        if (normalizedId.isBlank() || normalizedName.isBlank()) return null
        return PlatformLiveParentCategory(
            id = normalizedId,
            name = normalizedName,
            cover = cover.trim(),
        )
    }
}

@Serializable
private data class PlatformLiveCategoryDto(
    val id: String = "",
    val name: String = "",
    val parentId: String = "",
    val parentName: String = "",
    val cover: String = "",
) {
    fun toDomainOrNull(): PlatformLiveCategory? {
        val normalizedId = id.trim()
        val normalizedName = name.trim()
        if (normalizedId.isBlank() || normalizedName.isBlank()) return null
        return PlatformLiveCategory(
            id = normalizedId,
            name = normalizedName,
            parentId = parentId.trim(),
            parentName = parentName.trim(),
            cover = cover.trim(),
        )
    }
}

@Serializable
private data class PlatformLiveRoomsResponse(
    val page: Int = 1,
    val pageCount: Int = 1,
    val rooms: List<PlatformLiveRoomDto> = emptyList(),
)

@Serializable
private data class PlatformLiveRoomDto(
    val roomId: String = "",
    val title: String = "",
    val anchor: String = "",
    val cover: String = "",
    val online: Int = 0,
    val categoryId: String = "",
    val categoryName: String = "",
) {
    fun toDomainOrNull(site: String): PlatformLiveRoom? {
        val normalizedRoomId = roomId.trim()
        if (normalizedRoomId.isBlank()) return null
        return PlatformLiveRoom(
            id = "${site.lowercase()}:$normalizedRoomId",
            site = site.lowercase(),
            roomId = normalizedRoomId,
            title = title.trim().ifBlank { "直播 $normalizedRoomId" },
            anchor = anchor.trim(),
            cover = cover.trim(),
            online = online.coerceAtLeast(0),
            categoryId = categoryId.trim(),
            categoryName = categoryName.trim(),
        )
    }
}

@Serializable
private data class PlatformLiveChannelDto(
    val id: String = "",
    val name: String = "",
    val site: String = "",
    val roomId: String = "",
    val group: String = "默认",
) {
    fun toDomainOrNull(): PlatformLiveChannel? {
        val normalizedId = id.trim()
        val normalizedName = name.trim()
        val normalizedSite = site.trim().lowercase()
        val normalizedRoomId = roomId.trim()
        if (normalizedId.isBlank() || normalizedName.isBlank() || normalizedSite.isBlank() ||
            normalizedRoomId.isBlank()
        ) {
            return null
        }
        return PlatformLiveChannel(
            number = 0,
            id = normalizedId,
            name = normalizedName,
            site = normalizedSite,
            roomId = normalizedRoomId,
            group = group.trim().ifBlank { "默认" },
        )
    }
}

@Serializable
private data class PlatformLiveResolveResponse(
    val live: Boolean = false,
    val title: String = "",
    val anchor: String = "",
    val quality: String = "",
    val protocol: String = "",
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val streams: List<PlatformLiveStreamCandidateDto> = emptyList(),
)

@Serializable
private data class PlatformLiveStreamCandidateDto(
    val cdn: String = "",
    val protocol: String = "",
    val url: String = "",
) {
    fun toDomainOrNull(fallbackProtocol: String): PlatformLiveStreamCandidate? {
        val normalizedUrl = url.trim()
        if (!normalizedUrl.startsWith("https://") && !normalizedUrl.startsWith("http://")) {
            return null
        }
        return PlatformLiveStreamCandidate(
            cdn = cdn.trim().ifBlank { "默认" },
            protocol = protocol.trim().ifBlank { fallbackProtocol.trim().ifBlank { "flv" } },
            url = normalizedUrl,
        )
    }
}
