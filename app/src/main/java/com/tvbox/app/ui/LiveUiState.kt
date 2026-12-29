package com.tvbox.app.ui

import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.domain.LiveChannel
import androidx.compose.runtime.Immutable

/**
 * 电视直播 UI 状态（从 [TvBoxUiState] 拆出，字段语义与原 `live*` 前缀字段保持一致）。
 *
 * - [channels]/[channelIndex]/[lineIndex]/[groupIndex]：频道列表与当前播放目标（频道、线路、分组）。
 * - [selectedSourceIndex]：当前直播源下标（0 表示合并全部启用订阅的直播源，1..N 为各直播源）。
 * - [epgByChannel]/[epgLoaded]/[epgBundledUrl]/[epgUsedUrl]：节目单数据、加载标记、源自带地址与实际拉取地址。
 * - [favoriteChannelNumbers]/[favoriteKeys]：旧频道号收藏与持久化的 `分组#频道名` 收藏键。
 * - [lineLatencies]/[lineTesting]：当前频道各线路首包延迟与测速状态。
 */
@Immutable
data class LiveUiState(
    val channels: List<LiveChannel> = emptyList(),
    val channelIndex: Int = 0,
    val lineIndex: Int = 0,
    /** 直播分类在当前频道列表中的下标；0 表示“全部”，其余按下标过滤分组。 */
    val groupIndex: Int = 0,
    /** 当前选中的订阅地址下标（0 表示使用全部订阅地址合并加载，1..N 为各订阅地址）。 */
    val selectedSourceIndex: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    /** 直播页轻提示（自动切线路结果、订阅切换结果等）；由 UI 消费后清空。 */
    val notice: String? = null,
    /** 原地重连当前线路的触发计数（不改变 URL，仅让播放页重新 prepare）。 */
    val reconnectNonce: Int = 0,
    /** 直播面板两级层级：分类列表 / 频道列表。 */
    val groupPanelStage: LiveGroupStage = LiveGroupStage.Groups,
    val favoriteChannelNumbers: Set<Int> = emptySet(),
    /** 电视直播收藏键集合（`分组#频道名`），持久化于 LiveFavoritesRepository；旧频道号集合保留兼容。 */
    val favoriteKeys: Set<String> = emptySet(),
    /** XMLTV 节目单：key 为频道 id / display-name，value 按开始时间升序。 */
    val epgByChannel: Map<String, List<EpgProgram>> = emptyMap(),
    /** 节目单是否已完成一次拉取（无论成败），避免反复重试慢源。 */
    val epgLoaded: Boolean = false,
    /**
     * S3-19：节目单上次「成功」拉取的毫秒时间戳；0 表示尚无成功记录。
     * 与 [epgByChannel] 一起构成 [com.tvbox.app.domain.EpgData]，
     * 由 [com.tvbox.app.domain.EpgCachePolicy.renderState] 判定 FRESH/STALE/LOADING。
     */
    val epgFetchedAtMs: Long = 0,
    /** 当前生效的「源自带 EPG 地址」，用于换源时判断是否需要重新采用。 */
    val epgBundledUrl: String = "",
    /**
     * 实际拉取成功的 EPG 地址：用户配置/源自带地址失效并回退到内置默认时，
     * 与解析链首个地址不同。空串表示尚无成功拉取（展示时回落到解析链地址）。
     */
    /** 实际拉取成功的节目单地址；null = 从未成功拉取（失败/重置态），区别于空串。 */
    val epgUsedUrl: String? = null,
    /**
     * 最近一次节目单拉取失败的原因摘要（含最后尝试的地址）；
     * null 表示上次拉取成功或尚未发起。仅作 UI 提示，不影响 FRESH/STALE/LOADING 判定。
     */
    val epgLastError: String? = null,
    /** 当前频道各线路的首包延迟（url → 毫秒）；null 值表示测速超时/不可达。 */
    val lineLatencies: Map<String, Long?> = emptyMap(),
    /** 线路测速是否进行中，供线路浮层展示"测速中"。 */
    val lineTesting: Boolean = false,
    /** IPTV 订阅地址测试进行中（直播源管理/切换面板共用）。 */
    val sourceTesting: Boolean = false,
    /** IPTV 订阅地址测试结果：key 为归一化 URL，value 为频道数/失败原因。 */
    val sourceTestResults: Map<String, String> = emptyMap(),
    /** IPTV 订阅地址测试汇总（含合并后频道/线路数）。 */
    val sourceTestSummary: String? = null,
)
