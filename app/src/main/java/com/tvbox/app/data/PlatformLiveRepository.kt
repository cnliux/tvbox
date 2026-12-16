package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.data.live.LiveLineLatency
import com.tvbox.app.data.live.LiveLineNormalizer
import com.tvbox.app.domain.PlatformLiveCategory
import com.tvbox.app.domain.PlatformLiveChannel
import com.tvbox.app.domain.PlatformLiveParentCategory
import com.tvbox.app.domain.PlatformLiveRepository as PlatformLiveRepositoryContract
import com.tvbox.app.domain.PlatformLiveRoom
import com.tvbox.app.domain.PlatformLiveSite
import com.tvbox.app.domain.PlatformLiveStreamCandidate
import com.tvbox.app.domain.ResolvedPlatformLiveStream
import com.tvbox.app.platformlive.PlSites
import com.tvbox.app.util.TLog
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
 * APK 内置的平台直播解析器——**纯 Kotlin**（`com.tvbox.app.platformlive`）。
 *
 * 历史实现是 Go（platform_live_go）+ gomobile bind 的 `platformlive.aar`，
 * 已按用户要求整体删除；站点逻辑改为按 pure_live（Flutter/Dart）适配器迁移：
 * 分类/房间/详情/清晰度/取流全部在 Kotlin 内完成，不再有 JNI、Go 构建链或
 * 桥接线程。
 *
 * 覆盖站点见 [PlSites]；未迁移站点在 `getSites` 中不会出现，避免 UI 给出
 * 一个点了必然失败的入口。
 */
class EmbeddedPlatformLiveRepository(
    context: Context? = null,
) : PlatformLiveRepositoryContract, AutoCloseable {
    private val appContext = context?.applicationContext

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    /** 纯 Kotlin 实现无后台线程/连接需要释放；保留接口以兼容既有调用方。 */
    override fun close() = Unit

    override suspend fun getChannels(): List<PlatformLiveChannel> = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext emptyList()
        val body = runCatching {
            context.assets.open(CATALOG_ASSET_NAME)
                .use { stream -> stream.readBytes().toString(Charsets.UTF_8) }
                .removePrefix("\uFEFF")
        }.getOrElse { throw IOException("平台直播频道目录读取失败", it) }
        val channels = runCatching { json.decodeFromString<List<PlatformLiveChannelDto>>(body) }
            .getOrElse { throw IOException("平台直播频道目录格式错误", it) }
        channels
            .mapNotNull { it.toDomainOrNull() }
            // 频道目录里可能仍有未迁移站点（Go 时代留下的条目）：过滤掉，
            // 避免点进去必然报「暂不支持该平台直播站点」。
            .filter { channel -> PlSites.byId(channel.site) != null }
            .distinctBy { it.id }
            .mapIndexed { index, channel -> channel.copy(number = index + 1) }
    }

    override suspend fun getSites(): List<PlatformLiveSite> =
        PlSites.all.map { site ->
            PlatformLiveSite(id = site.id, name = site.name, description = site.description)
        }

    override suspend fun getCategoryTree(site: String): PlatformLiveCategoryTree =
        withContext(Dispatchers.IO) {
            val adapter = PlSites.require(site)
            val categories = adapter.categories()
            val parentCategories = categories.map { category ->
                PlatformLiveParentCategory(id = category.id, name = category.name, cover = "")
            }
            val children = categories.flatMap { parent ->
                parent.children.map { area ->
                    PlatformLiveCategory(
                        id = area.id,
                        name = area.name,
                        parentId = parent.id,
                        parentName = parent.name,
                        cover = "",
                    )
                }
            }
            PlatformLiveCategoryTree(
                parentCategories = parentCategories.distinctBy { it.id },
                categories = children.distinctBy { it.id },
            )
        }

    override suspend fun getRooms(
        site: String,
        categoryId: String,
        page: Int,
    ): PlatformLiveRoomsPage = withContext(Dispatchers.IO) {
        val adapter = PlSites.require(site)
        val normalizedSite = site.trim().lowercase()
        val result = adapter.rooms(categoryId, page.coerceAtLeast(1))
        PlatformLiveRoomsPage(
            page = result.page,
            pageCount = result.pageCount,
            rooms = result.rooms.map { room ->
                PlatformLiveRoom(
                    id = "$normalizedSite:${room.roomId}",
                    site = normalizedSite,
                    roomId = room.roomId,
                    title = room.title.ifBlank { "直播 ${room.roomId}" },
                    anchor = room.anchor,
                    cover = room.cover,
                    online = room.online.coerceAtLeast(0),
                    categoryId = categoryId,
                    categoryName = room.areaName,
                )
            },
        )
    }

    override suspend fun resolve(
        room: PlatformLiveRoom,
        forceRefresh: Boolean,
    ): ResolvedPlatformLiveStream = withContext(Dispatchers.IO) {
        val adapter = PlSites.require(room.site)
        val resolved = adapter.resolve(room.roomId, forceRefresh)
        if (!resolved.live) throw IOException("该房间当前未开播")
        val baseHeaders = resolved.headers
        // 线路修复（纯客户端，见 LiveLineNormalizer）：
        //  - 补/纠正 codec 参数，避免虎牙下发 HEVC 导致「有声音没画面」；
        //  - 去掉重复查询参数，否则 CDN 会直接返回 HTML（表现为无法连接）；
        //  - 按规范化地址去重，避免「移动端」候选与 PC 候选实际是同一路流。
        val repaired = LiveLineNormalizer.normalizeCandidates(
            site = room.site,
            candidates = resolved.streams.map { Triple(it.cdn, it.protocol, it.url) },
        )
        if (repaired.isEmpty()) {
            throw IOException("解析服务未返回有效播放地址")
        }
        // 并发测各线路延迟（持续读满 32KB 的耗时），供线路列表显示「AL · 220ms」副标题。
        // 读满即断开，对 CDN 与流量成本极低；失败记 -1，UI 不显示副标题。
        // 斗鱼签名地址近似一次性：探测读过一次后，播放器再用同一地址只会拿到 403 或
        // 约 4 秒残流（READY 后 ENDED）——因此斗鱼跳过探测（latencyMs 全为 -1）。
        val latencies = if (adapter.probeBeforePlay) {
            LiveLineLatency.measure(
                repaired.map { (_, _, url) ->
                    url to LiveLineNormalizer.headersFor(room.site, url, baseHeaders)
                },
            )
        } else {
            List(repaired.size) { -1 }
        }
        // 探测延迟只用于展示/参考，**不作为硬过滤**（与 pure_live 一致保留全部候选）：
        // 候选顺序由平台适配器的优先级决定（斗鱼非 scdn 边缘优先），失败后由恢复逻辑快速轮换。
        val candidates = repaired.mapIndexed { index, (cdn, protocol, url) ->
            PlatformLiveStreamCandidate(
                cdn = cdn,
                protocol = protocol,
                url = url,
                latencyMs = latencies.getOrElse(index) { -1 },
            )
        }
        // 脱敏取证：只打印 cdn 名与探测延迟(ms, -1=不可用)，不打印 url/token。
        TLog.d(LOG_TAG) {
            "【候选探测】site=${room.site}, room=${room.roomId}, " +
                "候选=${candidates.size}, " +
                "延迟=" + candidates.mapIndexed { i, c -> "${c.cdn}:${latencies.getOrElse(i) { -1 }}" }.joinToString(",")
        }
        ResolvedPlatformLiveStream(
            channelId = room.id,
            title = resolved.title.trim().ifBlank { room.title },
            anchor = resolved.anchor.trim(),
            quality = resolved.quality.trim().ifBlank { "自动" },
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

    private companion object {
        const val CATALOG_ASSET_NAME = "platform_live_catalog.json"
        const val LOG_TAG = "TVBoxPlatformLive"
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
