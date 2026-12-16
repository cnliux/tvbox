package com.tvbox.app.platformlive

/** 一级分类（对应 pure_live LiveCategory）。 */
internal data class PlCategory(
    val id: String,
    val name: String,
    val children: List<PlArea>,
)

/** 二级分类/分区（对应 pure_live LiveArea）。 */
internal data class PlArea(
    val id: String,
    val name: String,
    val typeId: String,
    val typeName: String,
)

/** 房间卡片（对应 pure_live LiveRoom 的展示字段子集）。 */
internal data class PlRoom(
    val roomId: String,
    val title: String,
    val anchor: String,
    val cover: String,
    val online: Int,
    val areaId: String,
    val areaName: String,
)

internal data class PlRoomsPage(
    val page: Int,
    val pageCount: Int,
    val rooms: List<PlRoom>,
)

/** 一条可播放线路的原始签名材料（未拼接 CDN 地址前）。 */
internal data class PlLine(
    val cdn: String,
    val protocol: String,
    /** CDN 基址（虎牙 sFlvUrl/sHlsUrl）；斗鱼取流时为空。 */
    val base: String = "",
    val streamName: String = "",
    val antiCode: String = "",
)

/** 清晰度候选（对应 pure_live LivePlayQuality）。 */
internal data class PlQuality(
    val label: String,
    val rate: Int,
    val lines: List<PlLine> = emptyList(),
)

internal data class PlRoomDetail(
    val live: Boolean,
    val title: String,
    val anchor: String,
    val cover: String,
    val online: Int,
    val areaName: String,
    val lines: List<PlLine> = emptyList(),
    val qualities: List<PlQuality> = emptyList(),
)

internal data class PlStream(
    val cdn: String,
    val protocol: String,
    val url: String,
)

internal data class PlResolved(
    val live: Boolean,
    val title: String,
    val anchor: String,
    val quality: String,
    val headers: Map<String, String>,
    val streams: List<PlStream>,
)

/**
 * 平台直播站点适配器（对应 pure_live `LiveSite`）。
 *
 * 迁移口径：分类/房间/清晰度/取流均按 pure_live 的 Dart 实现（不是旧 Go 桥接），
 * 签名差异见 [PlSigning] 注释。
 */
internal interface PlSite {
    val id: String
    val name: String
    val description: String

    /**
     * 是否允许在起播前对该站的签名流地址做字节探测（仅延迟展示用）。
     *
     * 斗鱼 CDN 的 wsAuth/token 地址近似「一次性」：探测先读过一次后，播放器再用同一
     * 地址会拿到 403 或仅够约 4 秒播放的残流（ExoPlayer 表现为 READY 后约 4 秒 ENDED）。
     * 此类站点必须关闭探测；延迟显示为 -1。
     */
    val probeBeforePlay: Boolean get() = true

    suspend fun categories(): List<PlCategory>

    suspend fun rooms(areaId: String, page: Int): PlRoomsPage

    suspend fun detail(roomId: String): PlRoomDetail

    /** 解析房间播放地址；forceRefresh 时丢弃站点级缓存重新取签名。 */
    suspend fun resolve(roomId: String, forceRefresh: Boolean = false): PlResolved
}

/** 已迁移站点注册表：站点列表/频道目录都从这里出，删掉 Go 后不再有第二份真源。 */
internal object PlSites {
    private val registry: Map<String, PlSite> = listOf(
        PlHuyaSite(),
        PlDouyuSite(),
    ).associateBy { it.id }

    val all: List<PlSite> get() = registry.values.toList()

    fun byId(site: String): PlSite? = registry[site.trim().lowercase()]

    fun require(site: String): PlSite =
        byId(site) ?: throw java.io.IOException("暂不支持该平台直播站点：$site")
}
