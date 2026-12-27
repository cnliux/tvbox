package com.tvbox.app.platformlive

import com.tvbox.app.util.TLog
import java.io.IOException
import java.net.URI
import java.security.SecureRandom
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/**
 * 斗鱼站点适配器——按 pure_live `lib/shared/platforms/douyu/douyu_site.dart` +
 * `core/network/douyu_utils.dart` 迁移：
 * - 分类：`m.douyu.com/api/cate/list`（cate1Info/cate2Info）；
 * - 房间：`gapi/rkc/directory/mixList/2_{分区}/{page}`；
 * - 详情：`betard/{roomId}`；
 * - 清晰度/取流：`getH5PlayV1` + `getEncryption` 的 MD5 迭代签名（rate 是不透明请求码，
 *   不是码率，禁止按数值排序）；`rtmp_url + rtmp_live` 拼接与 `expire=300&fcdn=ws` 补丁。
 */
internal class PlDouyuSite : PlSite {

    override val id: String = "douyu"
    override val name: String = "斗鱼直播"
    override val description: String = "斗鱼网页端分类/房间与 H5 取流签名"

    /** 斗鱼签名地址近似一次性，探测会消耗地址导致播放拿到残流/403，见 [PlSite.probeBeforePlay]。 */
    override val probeBeforePlay: Boolean = false

    /** 会话级设备号：签名与 Cookie 必须使用同一个 did，否则斗鱼边缘直接 403。 */
    private val deviceId: String = generateDeviceId()

    @Volatile
    private var encKey: EncKey? = null

    @Volatile
    private var encFetchedAtSeconds: Long = 0L

    /**
     * encKey/encFetchedAtSeconds 的「读缓存→判过期→请求→写缓存」是复合操作，必须整段互斥，
     * 否则并发会重复请求 getEncryption 且可能读到不完整状态。注意 [PlHttp] 的挂起调用会经
     * withContext 切换线程，synchronized 监视器会在非持有线程上释放并抛
     * IllegalMonitorStateException，故用协程 [Mutex] 等价实现互斥。
     */
    private val encKeyMutex = Mutex()

    private data class EncKey(
        val key: String,
        val randStr: String,
        val encTime: Int,
        val encData: String,
        val isSpecial: Boolean,
    )

    override suspend fun categories(): List<PlCategory> {
        val json = PlHttp.getJson(CATE_URL)
        val data = json.objectOrNull("data") ?: return emptyList()
        val firstLevel = data.arrayOrNull("cate1Info") ?: return emptyList()
        val secondLevel = data.arrayOrNull("cate2Info").orEmpty()
        return firstLevel.mapNotNull { element ->
            val item = element.objOrNull() ?: return@mapNotNull null
            val id = item.text("cate1Id")
            val name = item.text("cate1Name")
            if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
            val children = secondLevel.mapNotNull { subElement ->
                val sub = subElement.objOrNull() ?: return@mapNotNull null
                if (sub.text("cate1Id") != id) return@mapNotNull null
                val areaId = sub.text("cate2Id")
                val areaName = sub.text("cate2Name")
                if (areaId.isEmpty() || areaName.isEmpty()) return@mapNotNull null
                PlArea(id = areaId, name = areaName, typeId = id, typeName = name)
            }
            PlCategory(id = id, name = name, children = children)
        }.sortedBy { it.id.toIntOrNull() ?: Int.MAX_VALUE }
    }

    override suspend fun rooms(areaId: String, page: Int): PlRoomsPage {
        val normalizedPage = page.coerceAtLeast(1)
        val json = PlHttp.getJson("$ROOM_LIST_URL/2_$areaId/$normalizedPage")
        val list = json.objectOrNull("data")?.arrayOrNull("rl")
            ?: return PlRoomsPage(normalizedPage, normalizedPage, emptyList())
        val rooms = list.mapNotNull { element ->
            val item = element.objOrNull() ?: return@mapNotNull null
            // 只有 type=1 是真实直播间，其余是广告/推荐位。
            if (item.int("type") != 1) return@mapNotNull null
            val roomId = item.text("rid")
            if (roomId.isEmpty()) return@mapNotNull null
            PlRoom(
                roomId = roomId,
                title = item.text("rn").ifEmpty { "直播 $roomId" },
                anchor = item.text("nn"),
                cover = item.text("rs16"),
                online = item.int("ol"),
                areaId = areaId,
                areaName = item.text("c2name"),
            )
        }
        val pageCount = if (rooms.isEmpty()) normalizedPage else normalizedPage + 1
        return PlRoomsPage(page = normalizedPage, pageCount = pageCount, rooms = rooms)
    }

    override suspend fun detail(roomId: String): PlRoomDetail {
        val json = PlHttp.getJson(
            "$BETARD_URL/$roomId",
            mapOf("referer" to "https://www.douyu.com/$roomId", "user-agent" to PC_UA),
        )
        val room = json.objectOrNull("room") ?: throw IOException("斗鱼房间信息解析失败")
        val live = room.int("show_status") == 1 &&
            room.int("videoLoop") != 1 &&
            !room.text("room_name").startsWith("【回放】")
        return PlRoomDetail(
            live = live,
            title = room.text("room_name"),
            anchor = room.text("owner_name"),
            cover = room.text("room_pic"),
            online = room.objectOrNull("room_biz_all").int("hot"),
            areaName = room.text("second_lvl_name"),
        )
    }

    override suspend fun resolve(roomId: String, forceRefresh: Boolean): PlResolved {
        val detail = detail(roomId)
        if (!detail.live) throw IOException("该房间当前未开播")
        if (forceRefresh) encKeyMutex.withLock { encKey = null }
        val playData = requestPlayData(roomId, rate = -1, cdn = "")
        // pure_live getPlayQualites：非 scdn 边缘（hw-h5 / hs-h5 等）优先、scdn* 排后，
        // 避免起播首条就撞上 scdn 边缘（实机出现能探测通过但播放立即 Stalled）。
        val cdns = orderCdnsForPlayback(parseCdnCodes(playData))
        val qualities = parseQualities(playData)
        val quality = qualities.firstOrNull() ?: throw IOException("斗鱼未返回清晰度")

        val urls = LinkedHashSet<String>()
        val streams = ArrayList<PlStream>()
        var lastError: Throwable? = null
        for (cdn in cdns) {
            val data = try {
                requestPlayData(roomId, quality.rate, cdn)
            } catch (error: kotlinx.coroutines.CancellationException) {
                // 协程取消必须原样抛出，否则页面退出后仍在后台续拉 CDN。
                throw error
            } catch (error: Throwable) {
                lastError = error
                continue
            }
            var url = parsePlayUrl(data)
            TLog.d(LOG_TAG) {
                "【斗鱼取流】cdn=$cdn, rtmp_url=${data.text("rtmp_url").take(80)}, " +
                    "rtmp_live=${data.text("rtmp_live").take(80)}, parsed=${url?.take(120)}"
            }
            url = url ?: continue
            // 海外/匿名会话会拿到 5 分钟失效的 ws CDN 线；附加 expire=0 让 CDN 按默认时长签发。
            if (url.contains("expire=300") && url.contains("fcdn=ws")) url = "$url&expire=0"
            if (!urls.add(url)) continue
            streams += PlStream(cdn = cdn.ifBlank { "默认" }, protocol = inferProtocol(url), url = url)
        }
        if (streams.isEmpty()) {
            lastError?.let { throw IOException("斗鱼取流失败：${it.message ?: "无可用地址"}", it) }
            throw IOException("斗鱼未返回可用播放地址")
        }
        return PlResolved(
            live = true,
            title = detail.title,
            anchor = detail.anchor,
            quality = quality.label,
            // 斗鱼 CDN 校验 Referer/UA/Cookie（与 pure_live playbackHeaders 一致）；
            // 不带这些头会直接返回 403，播放器表现为「READY 后 4 秒 ENDED」。
            headers = mapOf(
                "Origin" to "https://www.douyu.com",
                "Referer" to "https://www.douyu.com/$roomId",
                "User-Agent" to PC_UA,
                "Cookie" to "dy_did=$deviceId; acf_did=$deviceId",
            ),
            streams = streams,
        )
    }

    private suspend fun requestPlayData(roomId: String, rate: Int, cdn: String): JsonObject {
        if (roomId.isBlank()) throw IOException("斗鱼房间号为空")
        val key = ensureEncKey(force = false)
        val timestampSeconds = System.currentTimeMillis() / 1000L
        val form = buildSignedForm(key, roomId, timestampSeconds, rate, cdn)
        val body = PlHttp.postForm("$PLAY_URL/$roomId", form, requestHeaders(roomId))
        val json = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) as? JsonObject }
            .getOrNull() ?: throw IOException("斗鱼取流接口返回异常")
        val errorCode = json.text("error").ifEmpty { json.text("code") }
        if (errorCode.isNotEmpty() && errorCode != "0") {
            val message = json.text("msg")
            throw IOException("斗鱼取流失败：${message.ifBlank { errorCode }}")
        }
        return json.objectOrNull("data") ?: throw IOException("斗鱼取流接口缺少 data")
    }

    private suspend fun ensureEncKey(force: Boolean): EncKey = encKeyMutex.withLock {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val cached = encKey
        if (!force && cached != null && nowSeconds - encFetchedAtSeconds < ENC_KEY_TTL_SECONDS) return@withLock cached
        val json = PlHttp.getJson("$ENC_URL?did=$deviceId", requestHeaders(""))
        val data = json.objectOrNull("data") ?: throw IOException("斗鱼加密参数获取失败")
        val key = data.text("key")
        val randStr = data.text("rand_str")
        val encTime = data.int("enc_time", -1)
        val encData = data.text("enc_data")
        if (key.isEmpty() || randStr.isEmpty() || encTime <= 0 || encData.isEmpty()) {
            throw IOException("斗鱼加密参数不完整")
        }
        val parsed = EncKey(
            key = key,
            randStr = randStr,
            encTime = encTime,
            encData = encData,
            isSpecial = data.int("is_special") == 1,
        )
        encKey = parsed
        encFetchedAtSeconds = nowSeconds
        parsed
    }

    /** pure_live `buildSignedData`：rand_str 迭代 MD5 enc_time 次，再混入 key 与 salt。 */
    private fun buildSignedForm(
        encKey: EncKey,
        roomId: String,
        timestampSeconds: Long,
        rate: Int,
        cdn: String,
    ): Map<String, String> {
        var secret = encKey.randStr
        repeat(encKey.encTime) { secret = PlSigning.md5Hex(secret + encKey.key) }
        val salt = if (encKey.isSpecial) "" else "$roomId$timestampSeconds"
        val auth = PlSigning.md5Hex(secret + encKey.key + salt)
        return linkedMapOf(
            "enc_data" to encKey.encData,
            "tt" to timestampSeconds.toString(),
            "did" to deviceId,
            "auth" to auth,
            "cdn" to cdn,
            "rate" to rate.toString(),
            "hevc" to "0",
            "fa" to "0",
            "ive" to "0",
            "ver" to "Douyu_new",
            "iar" to "0",
        )
    }

    /** pure_live `parseCdnCodes`：当前 CDN 优先，其余按接口顺序去重。 */
    private fun parseCdnCodes(data: JsonObject): List<String> {
        val result = ArrayList<String>()
        data.arrayOrNull("cdnsWithName")?.forEach { element ->
            val code = element.objOrNull().text("cdn").trim()
            if (code.isNotEmpty() && code !in result) result += code
        }
        val current = data.text("rtmp_cdn").trim()
        if (current.isNotEmpty() && current !in result) result.add(0, current)
        if (result.isEmpty()) result += ""
        return result
    }

    /** pure_live `parsePlayQualities`：保留 multirates 顺序，rate 去重；空则回退默认。 */
    private fun parseQualities(data: JsonObject): List<PlQuality> {
        val qualities = ArrayList<PlQuality>()
        val rates = data.arrayOrNull("multirates").orEmpty()
        rates.forEach { element ->
            val item = element.objOrNull() ?: return@forEach
            val rate = item["rate"].intOrNull() ?: return@forEach
            if (qualities.any { it.rate == rate }) return@forEach
            qualities += PlQuality(label = item.text("name").ifBlank { "默认" }, rate = rate)
        }
        if (qualities.isEmpty()) {
            qualities += PlQuality(label = "默认", rate = data["rate"].intOrNull() ?: -1)
        }
        return qualities
    }

    /** pure_live `parsePlayUrl`：完整地址优先，其次 CDN 基址 + 签名路径，最后直链字段。 */
    private fun parsePlayUrl(data: JsonObject): String? {
        val liveRaw = htmlUnescape(data.text("rtmp_live"))
        val live = PlSigning.pythonUnquote(liveRaw)
        if (isPlayableUrl(live)) return live
        for (baseKey in listOf("rtmp_url", "flv_url")) {
            val base = htmlUnescape(data.text(baseKey))
            if (base.isEmpty() || liveRaw.isEmpty()) continue
            val combined = PlSigning.buildDouyuStreamUrl(base, liveRaw)
            if (isPlayableUrl(combined)) return combined
        }
        for (key in listOf("player_1", "stream_url", "url")) {
            val value = htmlUnescape(data.text(key))
            if (isPlayableUrl(value)) return value
        }
        val flvUrl = htmlUnescape(data.text("flv_url"))
        if (isDirectMediaUrl(flvUrl)) return flvUrl
        return null
    }

    private fun isPlayableUrl(value: String): Boolean {
        val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        return scheme in setOf("http", "https", "rtmp") && !uri.host.isNullOrEmpty()
    }

    private fun isDirectMediaUrl(value: String): Boolean {
        if (!isPlayableUrl(value)) return false
        val path = runCatching { URI(value.trim()).path.orEmpty().lowercase() }.getOrDefault("")
        return path.endsWith(".flv") || path.endsWith(".m3u8") || path.endsWith(".mp4")
    }

    private fun inferProtocol(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            url.startsWith("rtmp", true) -> "rtmp"
            path.endsWith(".m3u8") || url.contains(".m3u8?", true) -> "hls"
            else -> "flv"
        }
    }

    private fun htmlUnescape(value: String): String =
        value.replace("&amp;", "&").replace("&#38;", "&").trim()

    private fun requestHeaders(roomId: String): Map<String, String> {
        val referer = if (roomId.isEmpty()) "https://www.douyu.com/" else "https://www.douyu.com/$roomId"
        return mapOf(
            "accept" to "application/json, text/plain, */*",
            "accept-language" to "zh-CN,zh;q=0.9,en;q=0.7",
            "origin" to "https://www.douyu.com",
            "referer" to referer,
            "user-agent" to PC_UA,
            "cookie" to "dy_did=$deviceId; acf_did=$deviceId",
        )
    }

    private fun generateDeviceId(): String {
        val random = SecureRandom()
        val hex = "0123456789abcdef"
        return buildString(32) { repeat(32) { append(hex[random.nextInt(16)]) } }
    }

    companion object {
        /**
         * pure_live `getPlayQualites` 的 CDN 排序：非 `scdn` 边缘（`hw-h5` / `hs-h5` 等）优先，
         * `scdn*` 统一排到最后；其余保持原相对顺序（`sortedBy` 稳定排序），与 pure_live 行为一致。
         */
        internal fun orderCdnsForPlayback(cdns: List<String>): List<String> =
            cdns.sortedBy { cdn -> if (cdn.startsWith("scdn")) 1 else 0 }

        private const val CATE_URL = "https://m.douyu.com/api/cate/list"
        private const val ROOM_LIST_URL = "https://www.douyu.com/gapi/rkc/directory/mixList"
        private const val BETARD_URL = "https://www.douyu.com/betard"
        private const val PLAY_URL = "https://www.douyu.com/lapi/live/getH5PlayV1"
        private const val ENC_URL = "https://www.douyu.com/wgapi/livenc/liveweb/websec/getEncryption"
        private const val PC_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
        private const val ENC_KEY_TTL_SECONDS = 300L
        private const val LOG_TAG = "TVBoxPlatformLive"
    }
}
