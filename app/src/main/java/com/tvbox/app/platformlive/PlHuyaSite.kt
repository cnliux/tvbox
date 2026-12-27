package com.tvbox.app.platformlive

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import com.tvbox.app.util.TLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * 虎牙站点适配器——按 pure_live `lib/shared/platforms/huya/huya_site.dart` 迁移：
 * - 分类：固定 4 个一级分类 + `bussLive` 二级分区；
 * - 房间：`cache.php?m=LiveList`；
 * - 详情/清晰度/取流：页面内嵌 JSON 的解析与 URL 拼接都在 [PlHuyaParser]（纯函数，可单测）。
 *
 * 与旧 Go 实现的差异（用户明确以 pure_live 为准）：uid 低 32 位旋转、fm 模板整串替换、
 * ctype 默认 huya_webh5、t 默认 100、fm 不进输出 URL。
 */
internal class PlHuyaSite : PlSite {

    override val id: String = "huya"
    override val name: String = "虎牙直播"
    override val description: String = "虎牙网页端分类/房间与 anti-code 签名"

    /** WUP 长租约缓存：streamName → (token, 获取时刻)。 */
    private val nativeTokenCache = ConcurrentHashMap<String, Pair<PlHuyaWup.Token, Long>>()

    /** per-key 互斥：nativeTokenCache 的「检查缓存→请求→写缓存」复合段按 streamName 串行，防击穿。 */
    private val nativeTokenLocks = ConcurrentHashMap<String, Mutex>()

    /** [resolveViewerUid] 结果的进程级缓存；0 表示尚未解析。 */
    @Volatile
    private var cachedViewerUid: Long = 0L

    /** 房间详情短缓存：resolve 连点/切清晰度时复用，forceRefresh 时强制刷新。 */
    private val detailCache = ConcurrentHashMap<String, CachedDetail>()

    /** per-key 互斥：detailCache 的复合段按 roomId 串行，防并发同房间重复拉详情。 */
    private val detailLocks = ConcurrentHashMap<String, Mutex>()

    private data class CachedDetail(val detail: PlRoomDetail, val fetchedAtMs: Long)

    override suspend fun categories(): List<PlCategory> =
        TOP_CATEGORIES.map { (typeId, typeName) ->
            PlCategory(id = typeId, name = typeName, children = subCategories(typeId, typeName))
        }

    private suspend fun subCategories(typeId: String, typeName: String): List<PlArea> {
        val json = runCatching {
            PlHttp.getJson("$BUSS_LIVE_URL?bussType=$typeId", mapOf("user-agent" to WEB_UA))
        }.getOrNull() ?: return emptyList()
        val data = json.arrayOrNull("data") ?: return emptyList()
        return data.mapNotNull { element ->
            val item = element.objOrNull() ?: return@mapNotNull null
            val gid = PlHuyaParser.normalizeGid(item["gid"])
            if (gid.isEmpty()) return@mapNotNull null
            val areaName = item.text("gameFullName")
            if (areaName.isEmpty()) return@mapNotNull null
            PlArea(id = gid, name = areaName, typeId = typeId, typeName = typeName)
        }
    }

    override suspend fun rooms(areaId: String, page: Int): PlRoomsPage {
        val normalizedPage = page.coerceAtLeast(1)
        val json = PlHttp.getJson(
            "$LIVE_LIST_URL?m=LiveList&do=getLiveListByPage&tagAll=0&gameId=$areaId&page=$normalizedPage",
            mapOf("user-agent" to WEB_UA),
        )
        val list = json.objectOrNull("data")?.arrayOrNull("datas")
            ?: return PlRoomsPage(normalizedPage, normalizedPage, emptyList())
        val rooms = list.mapNotNull { element ->
            val item = element.objOrNull() ?: return@mapNotNull null
            val roomId = item.text("profileRoom")
            if (roomId.isEmpty()) return@mapNotNull null
            var cover = item.text("screenshot")
            if (cover.isNotEmpty() && !cover.contains("?")) cover += "?x-oss-process=style/w338_h190&"
            val title = item.text("introduction").ifEmpty { item.text("roomName") }
            PlRoom(
                roomId = roomId,
                title = title.ifEmpty { "直播 $roomId" },
                anchor = item.text("nick"),
                cover = cover,
                online = item.int("totalCount"),
                areaId = areaId,
                areaName = item.text("gameFullName"),
            )
        }
        // 虎牙列表接口不返回总页数：本页有数据就认为还有下一页，交给 UI 继续翻。
        val pageCount = if (rooms.isEmpty()) normalizedPage else normalizedPage + 1
        return PlRoomsPage(page = normalizedPage, pageCount = pageCount, rooms = rooms)
    }

    override suspend fun detail(roomId: String): PlRoomDetail = loadDetail(roomId)

    override suspend fun resolve(roomId: String, forceRefresh: Boolean): PlResolved {
        val nowMillis = System.currentTimeMillis()
        // per-key 锁内完成「检查缓存→拉取→写缓存」，避免并发同房间重复请求详情（缓存击穿）。
        // 锁内只调 loadDetail，不会再进入本 key 的锁，无嵌套风险。
        val detail = detailLocks.computeIfAbsent(roomId) { Mutex() }.withLock {
            val cached = detailCache[roomId]
            if (forceRefresh || cached == null || nowMillis - cached.fetchedAtMs > DETAIL_CACHE_TTL_MS) {
                val fresh = CachedDetail(loadDetail(roomId), nowMillis)
                detailCache[roomId] = fresh
                fresh.detail
            } else {
                cached.detail
            }
        }
        if (!detail.live) throw IOException("该房间当前未开播")
        val quality = detail.qualities.firstOrNull() ?: PlQuality(label = "原画", rate = 0)
        val viewerUid = resolveViewerUid()
        val urls = LinkedHashSet<String>()
        val streams = ArrayList<PlStream>()
        // FLV 走 WUP 长租约（expire≈300s），实测比 HLS 稳；HLS 的页面 anti-code 约 2 分钟
        // 就会被 CDN 判失效（Error/Stall）。因此 FLV 优先，HLS 只作兜底。
        val orderedLines = detail.lines.sortedBy { if (it.protocol == "flv") 0 else 1 }
        for (line in orderedLines) {
            // FLV 优先用 WUP 长租约（CDN 对网页 anti-code 的会话约 125 秒就会关闭）；
            // HLS 没有 WUP 契约，继续用页面 sHlsAntiCode。
            val nativeAntiCode = nativeTokenFor(line)
            val effectiveLine = if (nativeAntiCode != null) line.copy(antiCode = nativeAntiCode) else line
            val url = PlHuyaParser.buildPlayUrl(effectiveLine, quality.rate, nowMillis, viewerUid) ?: continue
            if (!urls.add(url)) continue
            streams += PlStream(cdn = line.cdn.ifBlank { "默认" }, protocol = line.protocol, url = url)
        }
        if (streams.isEmpty()) throw IOException("虎牙未返回可用播放地址")
        return PlResolved(
            live = true,
            title = detail.title,
            anchor = detail.anchor,
            quality = quality.label,
            headers = emptyMap(),
            streams = streams,
        )
    }

    /**
     * WUP 长租约 anti-code：按 streamName 缓存 5 分钟，失败返回 null 让调用方回退页面 anti-code。
     */
    private suspend fun nativeTokenFor(line: PlLine): String? {
        if (line.protocol != "flv" || line.streamName.isBlank()) return null
        // per-key 锁内完成「检查缓存→请求→写缓存」，避免并发同流名重复打 WUP（缓存击穿）。
        // 锁内只调 PlHuyaWup.fetchToken，不会再进入本 key 的锁，无嵌套风险。
        return nativeTokenLocks.computeIfAbsent(line.streamName) { Mutex() }.withLock {
            val now = System.currentTimeMillis()
            val cached = nativeTokenCache[line.streamName]
            if (cached != null && now - cached.second < NATIVE_TOKEN_TTL_MS) return@withLock cached.first.antiCode
            val token = runCatching { PlHuyaWup.fetchToken(line.streamName, SDK_UA) }.getOrNull()
            if (token == null) {
                TLog.d(LOG_TAG) { "【虎牙WUP】未取到长租约，回退网页 anti-code: ${line.streamName}" }
                return@withLock null
            }
            TLog.d(LOG_TAG) { "【虎牙WUP】长租约 ok: stream=${line.streamName}, expire=${token.expireSeconds}s, cdn=${line.cdn}" }
            nativeTokenCache[line.streamName] = token to now
            token.antiCode
        }
    }

    /**
     * 真实匿名 uid：`anonymousLogin` 返回的 uid 参与 wsSecret 计算，固定假 uid 会被
     * CDN 拒绝（403/秒断）。请求失败时退回 14 位随机兜底，并缓存本次进程结果。
     */
    private suspend fun resolveViewerUid(): Long {
        cachedViewerUid.takeIf { it > 0 }?.let { return it }
        val fetched = try {
            val body = PlHttp.postJson(
                ANONYMOUS_LOGIN_URL,
                """{"appId":5002,"byPass":3,"context":"","version":"2.4","data":{}}""",
                mapOf(
                    "user-agent" to WEB_UA,
                    "Accept" to "*/*",
                    "Origin" to BASE_URL,
                    "Referer" to "$BASE_URL/",
                ),
            )
            val json = Json.parseToJsonElement(body) as? JsonObject
            json?.objectOrNull("data")?.text("uid")?.toLongOrNull()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        val real = fetched?.takeIf { it > 0 }
        if (real != null) cachedViewerUid = real
        return real ?: PlSigning.fallbackViewerUid
    }

    private suspend fun loadDetail(roomId: String): PlRoomDetail {
        val html = PlHttp.getText(
            "$BASE_URL/$roomId",
            mapOf("Origin" to BASE_URL, "Referer" to BASE_URL, "User-Agent" to SDK_UA),
        )
        return PlHuyaParser.parseDetail(html)
    }

    private companion object {
        const val BASE_URL = "https://www.huya.com"
        const val BUSS_LIVE_URL = "https://live.cdn.huya.com/liveconfig/game/bussLive"
        const val LIVE_LIST_URL = "https://www.huya.com/cache.php"
        const val DETAIL_CACHE_TTL_MS = 30_000L
        const val ANONYMOUS_LOGIN_URL = "https://udblgn.huya.com/web/anonymousLogin"
        const val NATIVE_TOKEN_TTL_MS = 5 * 60 * 1000L
        const val LOG_TAG = "TVBoxPlatformLive"
        const val WEB_UA =
            "Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/90.0.4430.91 Mobile Safari/537.36 Edg/117.0.0.0"
        const val SDK_UA = "HYSDK(Windows,30000002)_APP(pc_exe&7100004&official)_SDK(trans&2.40.0.6448)"
        val TOP_CATEGORIES = listOf("1" to "网游", "2" to "单机", "8" to "娱乐", "3" to "手游")
    }
}
