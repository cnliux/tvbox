package com.tvbox.app.platformlive

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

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

    /** 房间详情短缓存：resolve 连点/切清晰度时复用，forceRefresh 时清空。 */
    private val detailCache = ConcurrentHashMap<String, CachedDetail>()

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
        val cached = detailCache[roomId]
        if (forceRefresh || cached == null || nowMillis - cached.fetchedAtMs > DETAIL_CACHE_TTL_MS) {
            detailCache[roomId] = CachedDetail(loadDetail(roomId), nowMillis)
        }
        val detail = detailCache[roomId]?.detail ?: loadDetail(roomId)
        if (!detail.live) throw IOException("该房间当前未开播")
        val quality = detail.qualities.firstOrNull() ?: PlQuality(label = "原画", rate = 0)
        val urls = LinkedHashSet<String>()
        val streams = ArrayList<PlStream>()
        for (line in detail.lines) {
            val url = PlHuyaParser.buildPlayUrl(line, quality.rate, nowMillis) ?: continue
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
        const val WEB_UA =
            "Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/90.0.4430.91 Mobile Safari/537.36 Edg/117.0.0.0"
        const val SDK_UA = "HYSDK(Windows,30000002)_APP(pc_exe&7100004&official)_SDK(trans&2.40.0.6448)"
        val TOP_CATEGORIES = listOf("1" to "网游", "2" to "单机", "8" to "娱乐", "3" to "手游")
    }
}
