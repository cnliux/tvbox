package com.tvbox.app.domain

import kotlinx.serialization.Serializable

data class AppSettings(
    val homeApiLineId: String = "",
    val customVideoApiLines: List<CustomVideoApiLine> = emptyList(),
    /**
     * 用户自定义解析接口（parses[]）。对标 FongMi webtv config 的 `parses` 段：
     * 播放时与订阅自带解析接口合并使用，用于兜底无法直接播放的站点。
     * 空列表表示未配置。运行时经 [com.tvbox.app.spider.ParseRegistry] 合并。
     */
    val customParseLines: List<CustomParseLine> = emptyList(),
    val sourceOrder: List<String> = emptyList(),
    val blockedSourceIds: List<String> = emptyList(),
    val liveSourceUrls: List<String> = emptyList(),
    /**
     * IPTV 订阅条目元数据（key 为归一化纯 URL）：来自 TVBox `lives[]` 的
     * name/ua/timeout/playerType，用于播放器按名称切换与按源 UA/超时拉取。
     */
    val liveSourceMeta: Map<String, LiveSourceMeta> = emptyMap(),
    /** 已删除（屏蔽）的平台直播站点 ID，例如斗鱼、虎牙。 */
    val blockedPlatformSiteIds: List<String> = emptyList(),
    /** 已屏蔽的视频源分类（MacCms 分类名），例如“伦理片”。 */
    val blockedVideoCategories: List<String> = emptyList(),
    /** 开始播放时自动跳过的片头秒数；0 表示关闭。 */
    val introSkipSeconds: Int = 0,
    /** 临近片尾提前多少秒自动进入下一集；0 表示关闭。 */
    val outroSkipSeconds: Int = 0,
    val homeContinueWatchingEnabled: Boolean = false,
    val fontScale: TvFontScale = TvFontScale.Normal,
    /** 点播封面每行列数；0=自动（保持当前按字体档/屏宽自适应）。 */
    val videoGridColumns: Int = GridColumns.AUTO,
    /** 平台直播房间每行列数；0=自动（保持当前按字体档/屏宽自适应）。 */
    val platformLiveGridColumns: Int = GridColumns.AUTO,
    /** 主题强调色方案：影响全局 TvColors token 与 TV 焦点描边，默认跟随系统外观的「默认」。 */
    val themeAccent: ThemeAccent = ThemeAccent.Default,
    val checkUpdatesOnStartup: Boolean = true,
    /**
     * 启动后自动后台刷新全部订阅源（重新拉取点播源与订阅内声明的直播源）。
     * 默认开启；为避免频繁重启时全量拉取拖慢启动或触发源站封禁，刷新延后到首屏之后
     * 逐个并发执行、独立超时失败不中断。IPTV 频道列表仍按进入直播页时刷新。
     */
    val autoRefreshSourcesEnabled: Boolean = true,
    val playbackAgentAutoSwitchEnabled: Boolean = false,
    val videoScaleMode: VideoScaleMode = VideoScaleMode.Fit,
    /**
     * 进入播放器时的默认横竖屏。Default 保持既有习惯（点播/平台直播横屏、电视直播竖屏）；
     * Portrait/Landscape 让手机模式下的点播、电视直播、平台直播统一按所选方向进入，播放中仍可手动切换。
     */
    val playerEnterOrientation: PlayerEnterOrientation = PlayerEnterOrientation.Default,
    /** 点播弹幕来源：默认自动（订阅优先，未配置时回退公共弹幕库 danmu.zxz.ee）。 */
    val vodDanmakuSource: VodDanmakuSource = VodDanmakuSource.Auto,
    /** 播放倍速（持久化）：默认 1.0，区间见 [PlayerSpeedSetting]。 */
    val playerSpeed: Float = PlayerSpeedSetting.Default,
    /**
     * 按内容记忆的画面比例覆盖：key 由 [vodVideoScaleKey]/[liveVideoScaleKey]/[roomVideoScaleKey] 生成，
     * value 为 [VideoScaleMode.storageKey]。命中时优先于全局默认 [videoScaleMode]。
     */
    val contentVideoScaleModes: Map<String, String> = emptyMap(),
    /** 按内容记忆的字幕轨道：key 由影片维度生成，value 为轨道 id（空串表示关闭字幕）。 */
    val contentSubtitleTracks: Map<String, String> = emptyMap(),
    /** 设备模式偏好：Auto 为默认；Television/Mobile 为手动覆盖值，优先级高于自动识别。 */
    val deviceMode: DeviceMode = DeviceMode.Auto,
    /** 每个直播源地址默认添加到的频道组合名。空字符串表示不自动加入任何组合。 */
    val liveSourceDefaultGroup: String = "",
    /** 手机模式首次启动引导 Banner 是否已展示过。 */
    val mobileOnboarded: Boolean = false,
    /** 电视端 DLNA/UPnP 接收端开关：开启后电视盒子可被局域网内手机当作投屏接收端发现与推送播放。默认开启。 */
    val tvDlnaRendererEnabled: Boolean = true,
    /** 电视直播默认源在 liveSourceUrls 中的下标；-1 表示无默认，按顺序尝试。 */
    val liveSourceDefaultIndex: Int = -1,
    /** 是否持久保存当前选中的 IPTV 订阅地址；关闭时每次启动回到「合并全部」。 */
    val livePersistSelectedSource: Boolean = true,
    /** 当前选中的 IPTV 订阅地址（归一化 URL）；空串表示「合并全部」。 */
    val liveSelectedSourceUrl: String = "",
    /** 剧集排序顺序：false=正序（1,2,3…），true=倒序（…,3,2,1）。 */
    val episodeSortReverse: Boolean = false,
    /**
     * 电视直播节目单（XMLTV）地址；空表示未配置。
     * 用户在此显式配置时优先级最高；未配置时回落到直播订阅自带的 EPG
     * （M3U 头部 url-tvg / x-tvg-url / tvg-url / url-epg）。
     */
    val epgUrl: String = "",
    /** 电视直播 EPG 窄卡展示的节目条数。 */
    val epgCardRows: Int = QuantitySettings.EpgCardRows.default,
    /** 数字选台浮层展示的候选行数。 */
    val liveNumberMatchRows: Int = QuantitySettings.LiveNumberMatchRows.default,
    /** 数字选台前缀匹配的频道上限。 */
    val liveNumberSearchLimit: Int = QuantitySettings.LiveNumberSearchLimit.default,
    /** 数字选台静默自动提交超时（毫秒）：1500 / 2000 / 3000 / 0=手动确认。 */
    val liveNumberAutoCommitMs: Long = DirectTuneTimeout.DefaultMs,
    /** 手机直播页「相关频道」数量。 */
    val relatedChannelCount: Int = QuantitySettings.RelatedChannelCount.default,
    /** 搜索热词条数。 */
    val hotWordCount: Int = QuantitySettings.HotWordCount.default,
    /** 拼音首字母扩展出的候选片名数量。 */
    val searchSuggestionCount: Int = QuantitySettings.SearchSuggestionCount.default,
    /** 豆瓣热播每页条数。 */
    val doubanHotPageSize: Int = QuantitySettings.DoubanHotPageSize.default,
    /** 打开豆瓣热播时依次尝试的视频源数量。 */
    val doubanHotFallbackLines: Int = QuantitySettings.DoubanHotFallbackLines.default,
    /** 本地观看历史保留条数。 */
    val historyMaxItems: Int = QuantitySettings.HistoryMaxItems.default,
    /** 多源搜索/详情同时请求的源数量。 */
    val maxParallelSourceRequests: Int = QuantitySettings.MaxParallelSourceRequests.default,
    /** 解码器策略：默认硬解优先、失败自动回落；也可强制只选硬件解码器。 */
    val decoderStrategy: DecoderStrategy = DecoderStrategy.Auto,
    /** 播放器/直播代理详细日志开关；默认关闭，调试排查时开启。 */
    val playerLogEnabled: Boolean = false,
    /** 更新渠道：stable 指向 update.json（正式发布），beta 指向 update-beta.json（预发布）。 */
    val updateChannel: UpdateChannel = UpdateChannel.Stable,
    /** #277 直播切台频道名横幅显示时长（毫秒）；0 表示自动（电视 4000ms / 手机 2000ms）。 */
    val liveInfoBannerDurationMs: Long = LiveInfoBannerDuration.Auto,
    /** #94 多源搜索/详情的单源超时（毫秒）；默认 8s。 */
    val perSourceTimeoutMs: Long = PerSourceTimeout.DefaultMs,
    /** #318 历史隐私模式：开启后不再写入新的观看历史，已有记录保留。 */
    val historyPrivacyMode: Boolean = false,
    /**
     * 观看历史记录策略：决定历史条目的「可见度」与持久化行为。
     * - [FULL]：完整记录（线路、URL、秒级进度均保留），默认值。
     * - [TITLE_ONLY]：仅保留片名/海报/集数标记；剥离线路 ID、episodeUrl、positionMs 等敏感字段。
     * - [OFF]：完全停止写入新条目；已有记录原样保留。
     */
    val historyPolicy: HistoryPolicy = HistoryPolicy.FULL,
    /**
     * 搜索历史记录存活天数；0 = 永不清理，1/7/30 为可选档位。
     * 同时受 [searchPrivacyMode] 控制（开启时完全跳过写入）。
     */
    val searchHistoryTtlDays: Int = 30,
    /**
     * 观看历史记录存活天数；0 = 永不清理，与搜索历史 TTL 相互独立。
     */
    val watchHistoryTtlDays: Int = 30,
    /**
     * 访客模式：启用后所有历史（观看 + 搜索）均不写盘，UI 功能保持正常。
     * 重启 App 后自动失效（不持久化到跨会话存储）。
     */
    val guestModeActive: Boolean = false,
    /** #54/#266 硬解设备白名单：逗号分隔的 Build.MODEL 前缀，命中时强制硬解；空表示不启用。 */
    val decoderDeviceWhitelist: String = "",
    /**
     * 自定义 User-Agent：应用于视频接口（MacCms）请求、直播订阅拉取与直播播放兜底 UA。
     * 空字符串表示使用内置默认 UA（[UserAgentSetting.Default]）。
     * 直播订阅地址还可追加 `|User-Agent=xxx` 参数按源覆盖（见 [parseLiveSourceEndpoint]）。
     */
    val customUserAgent: String = "",
    /**
     * 视频源健康管理：开启后应用运行期间在后台按固定周期静默测速全部视频接口，
     * 结果持久化并按延迟自动排序（快源靠前、失效源靠后），不影响用户当前观看。
     */
    val sourceHealthCheckEnabled: Boolean = false,
    /** 源失败熔断：连续 5 次超时的源自动休眠 10 分钟（对照设置页方案「源失败熔断」）。 */
    val sourceCircuitBreakerEnabled: Boolean = true,
    /** 画面亮度覆盖：0=跟随系统，1..100=按百分比叠加亮度层。 */
    val playerBrightness: Int = PlayerBrightnessSetting.Default,
    /** 片尾自动进入下一集：开启后配合 [outroSkipSeconds] 在片尾倒计时自动续播。 */
    val autoNextEpisodeEnabled: Boolean = true,
    /** 手机端播放器手势：左右调亮度/音量、横滑进度。 */
    val playerGesturesEnabled: Boolean = true,
    /** 快进/快退步长（秒），供播放器 seek 按钮与长按加速使用。 */
    val fastSeekStepSeconds: Int = FastSeekSetting.DefaultStepSeconds,
    /** 历史页布局模式：卡片 / 紧凑 / 网格。 */
    val historyLayout: HistoryLayout = HistoryLayout.Card,
    /** 历史封面「更新角标」：有更新剧集的条目在封面右上角显示角标。 */
    val historyCoverBadgeEnabled: Boolean = true,
    // ---- 手机端设置中心 v2 / 三刀路线图新增（全部为可持久化偏好，消费端分批接入） ----
    /** 片尾自动切集的数字倒计时；0 表示沿用既有「进入片尾区间即切集」。 */
    val autoNextCountdownSeconds: Int = 5,
    /** 首包超时（毫秒）：4 / 8 / 15 秒，供播放器首帧看门狗使用。 */
    val firstPacketTimeoutMs: Long = 8_000L,
    /** 断线重连尝试次数：0=关闭，1/3=有限重试，-1=持续重试。 */
    val reconnectAttempts: Int = 3,
    /** 缓冲目标（毫秒）：省流 8s / 均衡 15s / 流畅 25s。 */
    val bufferTargetMs: Long = 15_000L,
    /** 退后台行为：pause / audio / pip。画中画需要设备与系统版本支持。 */
    val backgroundPlaybackMode: String = "pause",
    val gestureLeftBrightnessEnabled: Boolean = true,
    val gestureRightVolumeEnabled: Boolean = true,
    val gestureHorizontalSeekEnabled: Boolean = true,
    val gestureDoubleTapSideEnabled: Boolean = true,
    val gestureDoubleTapCenterEnabled: Boolean = true,
    val gestureLongPressSpeedEnabled: Boolean = true,
    val gesturePinchZoomEnabled: Boolean = true,
    val gestureTopSwipeBackEnabled: Boolean = false,
    /** 0=低 / 1=中 / 2=高。 */
    val gestureSensitivity: Int = 1,
    /** 横屏握持时底部 24dp 不响应进度手势。 */
    val gestureEdgeGuardEnabled: Boolean = true,
    /** 手势锁：锁后只保留单击唤出控制栏。 */
    val gestureLockEnabled: Boolean = false,
    /** 音频输出：auto / stereo / passthrough（设备不支持时 UI 禁用）。 */
    val audioOutputMode: String = "auto",
    /**
     * 任务6 播放器按钮可配置：用户隐藏的底栏功能按钮 storageKey 集合。
     * 默认空集 = 全部显示（与既有行为一致）。播放/暂停、上下一集、返回等核心控件始终显示，不在此列。
     */
    val playerHiddenControls: Set<String> = emptySet(),
    /**
     * 播放器按钮「按场景」独立隐藏集合（任务：三类播放器按钮重建）。
     * key = [PlayerSurface.storageKey]（vod / live_tv / platform_live），value = 该场景隐藏的按钮 storageKey。
     * 与旧版全局 [playerHiddenControls] 叠加生效：全局集合用于兼容老用户，新设置只写本字段。
     */
    val playerHiddenControlsBySurface: Map<String, Set<String>> = emptyMap(),
    /** UA 作用域：unified / scoped。 */
    val uaScopeMode: String = "unified",
    val uaForApi: String = "",
    val uaForSpider: String = "",
    val uaForLive: String = "",
    val uaForEpg: String = "",
    val uaForPlayback: String = "",
    val uaForWebView: String = "",
    /**
     * 音乐封面 API：播放音乐（纯音频无视频轨）时的背景封面来源，URL 模板。
     * 支持占位符 {name}（歌曲名）等，播放时替换后加载；为空则回退使用站点返回的封面。
     */
    val musicPosterApi: String = "",
    /** 导出设置时 UA 默认脱敏。 */
    val uaExportRedacted: Boolean = true,
    /** 手动拖动后的卡顿统计冷却窗口。 */
    val seekCoolingMs: Long = 2_500L,
    val epgCacheHours: Int = 12,
    // 默认空串 = 使用系统时区（见设置行文案"留空使用系统时区"，审查 SET-1）
    val epgTimezone: String = "",
    val epgOutOfRangePolicy: String = "clip",
    val platformDefaultQuality: String = "original",
    /** 平台直播 FLV 连续播放代理：auto / force / off。 */
    val flvProxyMode: String = "auto",
    /**
     * DoH 策略：subscription=跟随订阅 `doh[]`（默认，系统失败才问 DoH）/
     * system=只用系统 DNS（忽略订阅 DoH）/ prefer=订阅 DoH 优先。
     * 对齐 FongMi「设置里选 DoH」的产品形态，但保留订阅多模板候选。
     */
    val dohMode: String = "subscription",
    /** 局域网解析服务默认关闭；首次开启必须先确认安全提示。 */
    val lanResolverEnabled: Boolean = false,
    val lanResolverConfirmed: Boolean = false,
    val updateExportBeforeInstall: Boolean = true,
    val updateRollbackHours: Int = 24,
    val updateStrongReminderOnly: Boolean = true,
    /** 首页「继续观看」条数上限；运行时唯一真源是设置字段，QuantitySettings 只提供默认值与区间。 */
    val continueWatchingMaxItems: Int = QuantitySettings.ContinueWatchingCount.default,
    /** 崩溃日志只落本地，不上报远端。 */
    val crashLogLocalOnly: Boolean = true,
    /** 直播遥控方向键语义：上下换台（默认）或左右换台。见 [LiveRemoteDirectionMapping]。 */
    val liveRemoteDirectionMapping: LiveRemoteDirectionMapping = LiveRemoteDirectionMapping.Default,
    /** 统一遥控键位的用户自定义绑定（语义动作 → 附加物理键）。空表示全部用默认键。 */
    val remoteKeyBindings: RemoteKeyBindings = RemoteKeyBindings.Default,
    // ---- T6-42 人因合规：全部默认关闭/无限制，不改变既有用户体验 ----
    /**
     * 少儿锁 PIN 摘要（SHA-256 前 16 位十六进制），空串表示未设置/已关闭。
     * 绝不保存明文 PIN；校验统一走 [KidsLockPolicy.matches]。
     * PF-5：双端（手机端设置页 / TV 端遥控 4/5 门禁）唯一的 PIN 存储字段。
     */
    val kidsLockPinHash: String = "",
    /** 使用时长就寝锁：单次连续使用上限（分钟）；0 表示无限制。 */
    val screenTimeLimitMinutes: Int = 0,
    /** 车载模式：限制交互复杂度（简化 UI、减少多级菜单），默认关闭。 */
    val drivingMode: Boolean = false,
    /**
     * T6-42 少儿锁（家长锁）总开关：开启后遥控表数字 4（电视直播）/ 5（平台直播）
     * 入口需输入 4 位 PIN 才能进入。与手机端 [kidsLockPinHash]（设置页少儿锁）并存，
     * 本字段专门服务电视端遥控入口门禁。
     */
    val parentalLockEnabled: Boolean = false,
    /**
     * T6-42 少儿锁 PIN 摘要：SHA-256 前 16 位十六进制（Argon2id 对 4 位数字 PIN 过重，
     * 且 4 位 PIN 本身仅 1 万种组合，SHA-256 摘要足够）。
     * 只存摘要、绝不存明文；空串表示未设置。校验统一走 [ParentalLock.verifyPin]。
     *
     * PF-5：已废弃的旧 TV 端字段——与 [kidsLockPinHash] 同法摘要，统一后不再写入，
     * 仅保留字段以兼容旧版本序列化数据；读取一律走 [effectiveKidsLockPinHash]，
     * 落盘清理由 [migrateLegacyParentalLockPin] 完成。
     */
    val parentalLockPin: String = "",
    /**
     * 当前生效的订阅（[subscriptionSources] 的 id）；空串表示未指定。
     * 订阅切换时把首页源切到该订阅下的第一个可用源，并重新拉取订阅内容，
     * 避免「导入了订阅但内容页仍停在别的源」。
     */
    val activeSubscriptionId: String = "",
    /**
     * 多订阅合并开关：开启后首页/搜索/播放为所有「启用」订阅的视频源并集（仅点播源/webtv）；
     * IPTV 直播源始终聚合所有启用订阅的直播源，不随本开关或当前订阅切换。
     * 关闭（默认）则保持「仅当前订阅」的视频源隔离语义。仅当存在多个订阅时才有差异。
     */
    val mergeMultiSourceEnabled: Boolean = false,
    /**
     * 订阅源管理：导入成功的订阅记录（地址或粘贴内容），支持在视频源管理页
     * 重新同步与删除。删除时会按记录撤下该订阅导入的视频源与直播源。
     */
    val subscriptionSources: List<SubscriptionSource> = emptyList(),
    /**
     * 网盘登录账号（对标 FongMi 网盘登录）：key = 网盘标识（[NetdiskKind.storageKey]），
     * value = 序列化后的账号凭据 JSON（阿里云盘存 refresh_token、夸克存 cookie）。
     * 播放网盘直链时由 [NetdiskAuth] 依 host 匹配对应网盘注入鉴权头。
     */
    val netdiskAccounts: Map<String, String> = emptyMap(),
)

/**
 * 支持的网盘类型（对标 FongMi 网盘登录）。
 *
 * [jarPrefKey] 是 spider jar 从宿主默认 SharedPreferences 读取的键名（反编译 jar 字符串确认），
 * 登录成功后由 [NetdiskAuth.syncJarPrefs] 写入，网盘类 spider 才能拿到登录态；
 * null 表示该网盘 jar 侧无约定键，仅由宿主按 host 注入 Cookie/Authorization（见 [NetdiskAuth.authHeadersFor]）。
 */
enum class NetdiskKind(
    val storageKey: String,
    val displayName: String,
    val loginUrl: String,
    val jarPrefKey: String? = null,
) {
    Aliyun("aliyun", "阿里云盘", "https://www.aliyundrive.com/", null),
    Quark("quark", "夸克网盘", "https://pan.quark.cn/", "quarkCookie"),
    Uc("uc", "UC网盘", "https://drive.uc.cn/", "ucCookie"),
    Yun115("yun115", "115网盘", "https://115.com/", "yun115Cookie"),
    Yun123("yun123", "123云盘", "https://www.123pan.com/", "yun123Account"),
    Yun189("yun189", "天翼云盘", "https://cloud.189.cn/", null),
    Baidu("baidu", "百度网盘", "https://pan.baidu.com/", "baiduCookie"),
    Xunlei("xunlei", "迅雷云盘", "https://pan.xunlei.com/", "xunleiAccount"),
    ;

    companion object {
        fun fromStorageKey(value: String?): NetdiskKind? =
            entries.firstOrNull { it.storageKey == value }
    }
}

/**
 * 一个网盘账号的登录凭据（对标 FongMi 网盘登录）。
 * - 阿里云盘：登录成功后取页面 `localStorage.token` JSON 里的 `refresh_token`，
 *   播放直链时用它换取 access_token 作为 Authorization 头；[cookie] 一并保留。
 * - 夸克网盘：登录后取 `pan.quark.cn` 的 cookie，播放直链时直接作为 Cookie 头下发。
 */
@Serializable
data class NetdiskAccount(
    /** 登录账号昵称/展示名；未取到时用网盘名。 */
    val name: String = "",
    /** 阿里云盘 refresh_token；夸克不填。 */
    val refreshToken: String = "",
    /** 阿里云盘 access_token（由 [NetdiskAuth] 用 refresh_token 换取并缓存）。 */
    val accessToken: String = "",
    /** access_token 过期时间戳（epoch ms）；0 表示未知/已过期。 */
    val accessTokenExpiresAtMs: Long = 0L,
    /** 网盘域 cookie（夸克必须；阿里可选）。 */
    val cookie: String = "",
    /** 最近成功登录时间戳。 */
    val loggedInAtMs: Long = 0L,
)

/**
 * 订阅健康态（上次拉取结果分级）。Unknown=尚未拉取；Healthy=全部源成功；
 * Partial=部分源成功/部分失败；Down=全部失败或拉取超时。
 */
@Serializable
enum class SubscriptionHealth(val label: String) {
    Unknown("未知"),
    Healthy("正常"),
    Partial("部分异常"),
    Down("异常"),
}

/**
 * 一条已导入的订阅源记录。[videoLineIds] / [liveUrls] 记录最近一次导入实际新增的
 * 视频源 id 与直播源地址，删除订阅时按此撤下对应源（其它订阅导入的同 id 源不受影响：
 * 源 id 稳定可复现，重复导入按 id 去重）。
 */
@Serializable
data class SubscriptionSource(
    val id: String,
    val name: String,
    /** 订阅地址；粘贴内容导入的记录为空串（同步不可用，仅可删除）。 */
    val url: String = "",
    /** 最近一次导入新增的视频源 id（customVideoApiLines.id）。 */
    val videoLineIds: List<String> = emptyList(),
    /** 最近一次导入新增的直播源地址。 */
    val liveUrls: List<String> = emptyList(),
    val videoCount: Int = 0,
    val liveCount: Int = 0,
    val importedAtMs: Long = 0,
    /** 是否启用：禁用后该订阅的视频源不参与首页/搜索/播放，记录仍保留可随时启用。 */
    val enabled: Boolean = true,
    /** 最近一次成功拉取/同步时间（epoch ms）；0 表示从未拉取过。 */
    val lastFetchedAtMs: Long = 0L,
    /** 健康态（见 [SubscriptionHealth]）。 */
    val healthState: SubscriptionHealth = SubscriptionHealth.Unknown,
    /** 最近一次拉取失败信息（供管理页展示）；空串表示无。 */
    val lastError: String = "",
)

/**
 * 订阅源记录的纯函数操作（便于 JVM 单测）。导入成功后按 url/内容 id upsert；
 * 删除时同时返回应撤下的视频源 id 与直播源地址。
 */
object SubscriptionSourceStore {

    /**
     * 固定使用某个订阅：把 [AppSettings.activeSubscriptionId] 指向它，并关闭「多订阅合并」。
     *
     * 合并模式取的是所有启用订阅的并集、完全忽略 activeSubscriptionId，所以只改 active 而不关合并，
     * 用户看到的就是「怎么切都没变化」——这正是「无法固定某个订阅源」的根因。
     */
    fun pinTo(settings: AppSettings, id: String): AppSettings =
        settings.copy(activeSubscriptionId = id, mergeMultiSourceEnabled = false)

    /** URL 订阅条目 id：按地址稳定复现，重复导入同一地址即更新同一条记录。 */
    fun entryIdForUrl(url: String): String = "sub_" + Integer.toUnsignedString(url.trim().lowercase().hashCode(), 36)

    /** 粘贴内容条目 id：按解码后的配置内容 hash（同内容重复导入合并为一条记录）。 */
    fun entryIdForContent(content: String): String = "sub_c" + Integer.toUnsignedString(content.trim().hashCode(), 36)

    fun upsert(existing: List<SubscriptionSource>, entry: SubscriptionSource): List<SubscriptionSource> {
        val index = existing.indexOfFirst { it.id == entry.id }
        return if (index < 0) existing + entry else existing.toMutableList().also { it[index] = entry }
    }

    data class Removal(
        val remaining: List<SubscriptionSource>,
        /** 需要从 customVideoApiLines 移除的视频源 id。 */
        val videoLineIds: Set<String>,
        /** 需要从 liveSourceUrls 移除的直播源地址。 */
        val liveUrls: Set<String>,
    )

    /** 删除订阅记录并计算应撤下的源集合。 */
    fun remove(existing: List<SubscriptionSource>, id: String): Removal {
        val entry = existing.firstOrNull { it.id == id } ?: return Removal(
            remaining = existing,
            videoLineIds = emptySet(),
            liveUrls = emptySet(),
        )
        return Removal(
            remaining = existing.filterNot { it.id == id },
            videoLineIds = entry.videoLineIds.toSet(),
            liveUrls = entry.liveUrls.toSet(),
        )
    }

    /**
     * 当前生效订阅的视频源 id 白名单；null 表示不做订阅隔离。
     *
     * 对齐 FongMi/TV：默认只加载当前生效订阅的站点（`VodConfig.getSites()`），
     * 其余订阅只保留记录、不参与首页/搜索。没有活动订阅（或记录已不存在）时
     * 返回 null，保持旧版「全部源可用」的行为。
     */
    fun activeVideoIds(
        subscriptions: List<SubscriptionSource>,
        activeSubscriptionId: String,
    ): Set<String>? {
        if (activeSubscriptionId.isBlank()) return null
        val active = subscriptions.firstOrNull { it.id == activeSubscriptionId } ?: return null
        // 活动订阅被禁用：不加载任何源（区别于「无活动订阅」的 null=全部源可用）。
        if (!active.enabled) return emptySet()
        // 活动订阅没有登记任何视频源（如纯直播订阅）：视为「无可播视频源」，
        // 回退为 null=全部源可用，避免把用户已有的其它视频源一并清空。
        if (active.videoLineIds.isEmpty()) return null
        return active.videoLineIds.toSet()
    }

    /**
     * 多订阅合并模式：所有「启用」订阅的视频源 id 并集；null 表示无任何启用订阅
     * （调用方按旧行为回退「全部源可用」）。与 [activeVideoIds] 的「仅当前订阅」语义互斥。
     */
    fun enabledVideoIds(subscriptions: List<SubscriptionSource>): Set<String>? {
        val enabled = subscriptions.filter { it.enabled }.flatMapTo(mutableSetOf()) { it.videoLineIds }
        return enabled.takeIf { it.isNotEmpty() }
    }

    /** 记录一次订阅拉取结果：写入上次拉取时间、健康态与失败信息（失败为空串）。 */
    fun markFetched(
        existing: List<SubscriptionSource>,
        id: String,
        fetchedAtMs: Long,
        health: SubscriptionHealth,
        lastError: String = "",
    ): List<SubscriptionSource> {
        val index = existing.indexOfFirst { it.id == id }
        if (index < 0) return existing
        return existing.toMutableList().also { list ->
            list[index] = list[index].copy(
                lastFetchedAtMs = fetchedAtMs,
                healthState = health,
                lastError = lastError,
            )
        }
    }

    /** 未被任何订阅登记的视频源 id（订阅记录上线前导入的历史源、手工添加源）。 */
    fun unownedVideoIds(
        allLineIds: Collection<String>,
        subscriptions: List<SubscriptionSource>,
    ): Set<String> {
        val owned = subscriptions.flatMapTo(mutableSetOf()) { it.videoLineIds }
        return allLineIds.filterTo(mutableSetOf()) { it !in owned }
    }

    /** 删除订阅时真正应撤下的视频源：同一 id 仍被剩余订阅认领的必须保留。 */
    fun removableVideoIds(removal: Removal): Set<String> {
        val stillClaimed = removal.remaining.flatMapTo(mutableSetOf()) { it.videoLineIds }
        return removal.videoLineIds - stillClaimed
    }

    /** 删除订阅时真正应撤下的直播源：同一 URL 仍被剩余订阅认领的必须保留。 */
    fun removableLiveUrls(removal: Removal): Set<String> {
        val stillClaimed = removal.remaining.flatMapTo(mutableSetOf()) { it.liveUrls }
        return removal.liveUrls - stillClaimed
    }
}

/**
 * PF-5 统一读取：少儿锁 PIN 摘要的唯一来源。
 *
 * [AppSettings.kidsLockPinHash] 为空但旧 [AppSettings.parentalLockPin] 非空时回退到旧字段
 * （旧版本 TV 端只写过 parentalLockPin，两字段同为 SHA-256 前 16 位十六进制，摘要可直接互认），
 * 保证一次性迁移完成前门禁不因字段拆分而失效。
 */
internal fun AppSettings.effectiveKidsLockPinHash(): String =
    kidsLockPinHash.ifBlank { parentalLockPin }

/**
 * PF-5 一次性迁移（纯函数，便于单测）：把旧 TV 端 [AppSettings.parentalLockPin] 摘要并入
 * [AppSettings.kidsLockPinHash] 并清空旧字段。仅当新字段为空且旧字段非空时搬移
 * （新字段已有时以新字段为准，不覆盖）；幂等，重复调用无副作用。
 */
internal fun migrateLegacyParentalLockPin(settings: AppSettings): AppSettings =
    if (settings.kidsLockPinHash.isBlank() && settings.parentalLockPin.isNotBlank()) {
        settings.copy(
            kidsLockPinHash = settings.parentalLockPin,
            parentalLockPin = "",
        )
    } else {
        settings
    }

/**
 * 自定义 User-Agent 的默认值、清洗规则与常用预设。
 * UA 会随请求头发给远端，禁止换行等控制字符注入；保存与读取统一走 [sanitize]。
 */
object UserAgentSetting {
    /** 内置默认 UA：与订阅拉取既有口径一致（TVBox-Android 标识 + Android 客户端特征）。 */
    const val Default = "Mozilla/5.0 (Linux; Android 12) TVBox-Android/1.3"

    /** 常用预设（展示名 → UA），供设置页快捷选择；最后一项为内置默认。 */
    val presets: List<Pair<String, String>> = listOf(
        "内置默认" to Default,
        "okhttp" to "okhttp/4.12.0",
        "Chrome 移动版" to "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
        "VLC" to "VLC/3.0.20 LibVLC/3.0.20",
    )

    /** 清洗用户输入：去首尾空白并剔除换行符（HTTP 头不允许）；结果可以为空串（表示用默认）。 */
    fun sanitize(value: String): String =
        value.replace("\r", "").replace("\n", "").trim()

    /** 计算生效 UA：用户配置非空用清洗后的用户值，否则回退内置默认。 */
    fun resolve(configured: String): String = sanitize(configured).ifBlank { Default }
}

/**
 * 视频源健康管理的节奏常量：每天只跑一轮体检。
 *
 * 频繁探活容易被源站判定为爬虫并封锁 IP/账号，因此周期固定为 24 小时，
 * 且手动「立即体检」也复用同一种子（见 [shouldRunSourceHealthCheck]），
 * 不允许靠反复点击绕过。首查仍延后 [InitialDelayMs]，避开启动高峰。
 */
object SourceHealthSetting {
    /** 启动后首次后台体检的延迟：等首屏与延迟启动任务都跑完。 */
    const val InitialDelayMs = 90_000L
    /** 复查周期：每天一轮，避免多次执行导致源被封锁。 */
    const val IntervalMs = 24L * 60 * 60 * 1000L
    /** 单轮体检的并发上限，与用户手动一键测速一致。 */
    const val Parallelism = 3
}

/**
 * 一天一轮的体检闸门：距离上一轮不足 [minIntervalMs] 时拒绝再次执行。
 * [lastRunAtMs] <= 0 表示从未体检过，允许首轮；时钟回拨导致负差值时也按拒绝处理。
 * 与 `SourceHealthSetting.IntervalMs` 共用同一时长，手动/开关触发都必须过这一关。
 */
fun shouldRunSourceHealthCheck(
    lastRunAtMs: Long,
    nowMs: Long,
    minIntervalMs: Long = SourceHealthSetting.IntervalMs,
): Boolean = lastRunAtMs <= 0L || (nowMs - lastRunAtMs) >= minIntervalMs

/**
 * 计算生效的自定义 UA：订阅 URL 参数 > 用户配置 > 内置默认的「用户配置 → 内置默认」部分。
 * 供视频接口请求、订阅拉取与直播播放兜底共用同一口径。
 */
fun AppSettings.effectiveUserAgent(): String = UserAgentSetting.resolve(customUserAgent)

/** 线路头部缺 UA 时补上兜底 UA；已有 UA（含大小写变体）则原样保留，头部不复制多余键。 */
fun Map<String, String>.withFallbackUserAgent(ua: String): Map<String, String> {
    if (ua.isBlank()) return this
    if (keys.any { it.equals("User-Agent", ignoreCase = true) }) return this
    return this + ("User-Agent" to ua)
}

/**
 * 解码器策略。三档（对照设置页方案）：
 * - [Auto]：自适应（默认「硬解优先」）：硬解优先，解码失败时由 [setEnableDecoderFallback] 自动回落到软解，
 *   FFmpeg（nextlib-media3ext）以 EXTENSION_RENDERER_MODE_ON 兜底系统解码器不支持的编码；
 * - [HardwareOnly]：强制硬解：选择器只保留硬件解码器；设备确实没有硬解时仍回退可用解码器，避免直接黑屏；
 *   此档不引入 FFmpeg renderer。
 * - [SoftwareOnly]：强制软解：用 NextRenderersFactory + FFmpeg PREFER 模式，FFmpeg 解码器排在系统软解之前，
 *   覆盖 H.264/HEVC/VP9/AV1 等，无可用软解时回退，避免黑屏。
 */
enum class DecoderStrategy(val storageKey: String, val displayName: String, val description: String) {
    Auto("auto", "自适应", "硬解优先，解码失败自动回落到软解；FFmpeg 兜底系统不支持的编码。"),
    HardwareOnly("hardware_only", "硬解", "只选择硬件解码器；设备无可用硬解时回退，避免黑屏。"),
    SoftwareOnly("software_only", "软解（FFmpeg）", "FFmpeg 软解码优先，覆盖更多编码；硬件解码异常或黑屏时切换。"),
    ;

    companion object {
        fun fromStorageKey(value: String?): DecoderStrategy =
            entries.firstOrNull { it.storageKey == value } ?: Auto
    }
}

/** 播放倍速的默认值与合法区间；写入前统一收敛，避免旧数据或异常输入越界。 */
object PlayerSpeedSetting {
    const val Default = 1.0f
    const val Min = 0.5f
    const val Max = 3.0f
    /** 0.05 档滑块步长；2.0x 以上在旧版本为实验档，现已放开。 */
    const val Step = 0.05f

    fun clamp(value: Float): Float = value.coerceIn(Min, Max)
}

/** 画面亮度覆盖的默认值与合法区间；0=跟随系统。 */
object PlayerBrightnessSetting {
    const val Default = 0
    const val Min = 0
    const val Max = 100

    fun clamp(value: Int): Int = value.coerceIn(Min, Max)
}

/** 快进/快退步长（秒）的默认值与可选档位。 */
object FastSeekSetting {
    const val DefaultStepSeconds = 10
    val choices: List<Int> = listOf(5, 10, 15, 30)

    fun clamp(value: Int): Int = if (value in choices) value else DefaultStepSeconds
}

/**
 * 历史页布局模式。仅影响手机端历史页的封面展示密度；
 * 电视端历史页保持既有卡片布局。
 */
/**
 * 观看历史记录策略（S1-06）。
 * - [FULL]：完整记录线路、URL、秒级进度。
 * - [TITLE_ONLY]：仅保留片名/海报/集数，剥离敏感字段。
 * - [OFF]：不写入新记录；已有记录原样保留。
 */
enum class HistoryPolicy(val storageKey: String, val displayName: String) {
    FULL("full", "完整"),
    TITLE_ONLY("title_only", "仅片名"),
    OFF("off", "关闭"),
    ;

    companion object {
        fun fromStorageKey(value: String?): HistoryPolicy =
            entries.firstOrNull { it.storageKey == value } ?: FULL
    }
}

enum class HistoryLayout(val storageKey: String, val displayName: String) {
    Card("card", "卡片"),
    Compact("compact", "紧凑"),
    Grid("grid", "网格"),
    ;

    companion object {
        fun fromStorageKey(value: String?): HistoryLayout =
            entries.firstOrNull { it.storageKey == value } ?: Card
    }
}

/**
 * 主题强调色方案（任务7）。每档映射到一组 [com.tvbox.app.ui.theme.TvColorTokens]，
 * 影响全局强调色、焦点描边与表面色。要求：
 * - 自适应：所有 token 语义化命名，深色底配亮 accent，文字对比度 ≥4.5:1（与既有两套主题一致）；
 * - TV 聚焦：焦点描边取每档的 [com.tvbox.app.ui.theme.TvColorTokens.focusRing]，
 *   在遥控器导航下高对比可见。
 */
enum class ThemeAccent(val storageKey: String, val displayName: String) {
    /** 默认绿（Spotify 风），深色底高对比。 */
    Default("default", "默认绿"),
    /** 影院绿松石，更冷的暗色底。 */
    Cinema("cinema", "影院青"),
    /** 暖琥珀金，深棕底，适合夜间低亮度。 */
    Amber("amber", "琥珀金"),
    /** 冷蓝，深蓝底，科技感。 */
    Ocean("ocean", "深海蓝"),
    /** 柔紫，深紫底，区别度高。 */
    Violet("violet", "星夜紫"),
    /** 暖红，深酒红底，活力。 */
    Crimson("crimson", "绯红"),
    ;

    companion object {
        fun fromStorageKey(value: String?): ThemeAccent =
            entries.firstOrNull { it.storageKey == value } ?: Default
    }
}

/**
 * #277 直播切台频道名横幅时长。0 为「自动」：电视上停留更久（4s），手机 2s；
 * 非 0 值由用户指定，统一收敛到 [MinMs]..[MaxMs]。
 */
object LiveInfoBannerDuration {
    const val Auto = 0L
    const val TvDefaultMs = 4_000L
    const val MobileDefaultMs = 2_000L
    const val MinMs = 500L
    const val MaxMs = 10_000L
    val choices: List<Long> = listOf(Auto, 1_500L, 2_000L, 3_000L, 4_000L, 5_000L, 6_000L)

    fun clamp(value: Long): Long = value.coerceIn(Auto, MaxMs)

    /** 自动档按设备模式取默认时长；手动档仅在合法区间内生效。 */
    fun resolve(configured: Long, isTelevision: Boolean): Long =
        configured.takeIf { it >= MinMs }?.coerceIn(MinMs, MaxMs)
            ?: if (isTelevision) TvDefaultMs else MobileDefaultMs
}

/** #94 多源搜索/详情的单源超时，默认 8s（对照设置页方案，调小更快但易误杀）。 */
object PerSourceTimeout {
    const val DefaultMs = 8_000L
    const val MinMs = 1_000L
    const val MaxMs = 30_000L
    val choices: List<Long> = listOf(2_000L, 3_000L, 4_000L, 6_000L, DefaultMs, 10_000L, 15_000L)

    fun clamp(value: Long): Long = value.coerceIn(MinMs, MaxMs)
}

/** P1-08 数字选台静默自动提交超时：四档 + 0=手动确认。默认 2000ms 与既有行为逐字节一致。 */
object DirectTuneTimeout {
    const val DefaultMs = 2_000L
    /** 0 表示不自动提交，用户按确认键手动选台。 */
    const val Manual = 0L
    val choices: List<Long> = listOf(1_500L, DefaultMs, 3_000L, Manual)

    /** 展示名：手动确认档特判，其余按秒数展示。 */
    fun displayName(ms: Long): String =
        if (ms == Manual) "手动确认" else "${ms / 1000} 秒"

    /** 收敛到合法档位；未知值回退默认。 */
    fun clamp(value: Long): Long =
        if (value in choices) value else DefaultMs
}

/** 一个数量类设置项：默认值、合法区间与可选档位。 */
data class QuantitySetting(
    val default: Int,
    val min: Int,
    val max: Int,
    val choices: List<Int>,
) {
    /** 越界值收敛到合法区间。 */
    fun clamp(value: Int): Int = value.coerceIn(min, max)
}

/**
 * 数量类设置项的默认值与可选档位。
 *
 * 默认值按「1080p 电视 + 现代手机」的实测体验重新调优，而不是沿用改造前的写死值：
 * 首屏内容量、搜索并发、热词/建议条数都取一档更充分的档位，用户仍可在设置里逐项改小。
 */
object QuantitySettings {
    /** 继续观看：横滑一行放不下时多给两条，避免刚看过的剧被挤到第二屏。 */
    val ContinueWatchingCount = QuantitySetting(8, 1, 12, listOf(3, 4, 5, 6, 8, 10, 12))
    /** EPG 节目单：1080p 下 5 行仍可一屏看全，比 4 行多一档频道。 */
    val EpgCardRows = QuantitySetting(5, 2, 8, listOf(2, 3, 4, 5, 6, 8))
    /** 数字换台匹配：给足 8 行，覆盖「输入两个数字」时的常见命中范围。 */
    val LiveNumberMatchRows = QuantitySetting(8, 2, 12, listOf(3, 4, 5, 6, 8, 10, 12))
    /** 数字换台搜索上限：一次匹配到 100 个频道足够，再大只是白算。 */
    val LiveNumberSearchLimit = QuantitySetting(
        LIVE_NUMBER_SEARCH_LIMIT,
        10,
        200,
        listOf(20, 30, 50, LIVE_NUMBER_SEARCH_LIMIT, 200),
    )
    val RelatedChannelCount = QuantitySetting(16, 4, 24, listOf(6, 8, 10, 12, 16, 20, 24))
    /** 搜索热词：24 条把三列铺满且不触发额外请求（并发拉取，条数上限不变）。 */
    val HotWordCount = QuantitySetting(24, 6, 30, listOf(12, 15, 18, 21, 24, 30))
    /** 搜索联想：6 条正好铺满下拉区，再多会盖住键盘上方的结果。 */
    val SearchSuggestionCount = QuantitySetting(6, 1, 8, listOf(1, 2, 3, 4, 5, 6, 8))
    /** 豆瓣热播分页：30 条/页，兼顾首屏速度与加载更多的颗粒度；同时决定首页热播首屏容量。 */
    val DoubanHotPageSize = QuantitySetting(30, 5, 40, listOf(10, 15, 20, 25, 30, 40))
    /** 豆瓣不可用时的回退线路数：多试两条，提升首屏出片率。 */
    val DoubanHotFallbackLines = QuantitySetting(8, 1, 12, listOf(3, 4, 5, 6, 8, 10, 12))
    /** 观看历史：200 条足够回溯，存储与内存开销可忽略。 */
    val HistoryMaxItems = QuantitySetting(200, 20, 500, listOf(50, 100, 200, 300, 500))
    /** 多源搜索并发：默认 6（对照设置页方案；弱盒建议 4，增量去重后收益递减）。 */
    val MaxParallelSourceRequests = QuantitySetting(6, 1, 12, listOf(2, 3, 4, 6, 8, 10, 12))
    /** 点播封面列数：0=自动，保持当前自适应布局；1..10 可自由调整。 */
    val VideoGridColumns = QuantitySetting(GridColumns.AUTO, GridColumns.AUTO, GridColumns.MAX, emptyList())
    /** 平台直播房间列数：0=自动，保持当前自适应布局；1..10 可自由调整。 */
    val PlatformLiveGridColumns = QuantitySetting(GridColumns.AUTO, GridColumns.AUTO, GridColumns.MAX, emptyList())
}

enum class DeviceMode(val storageKey: String, val displayName: String, val description: String) {
    /** 自动识别：按系统特征（Leanback/屏幕尺寸/触摸）判定，可被手动覆盖。 */
    Auto("auto", "自动识别", "根据设备特征自动切换电视/手机布局，也可手动覆盖。"),
    Television("tv", "强制电视", "电视和盒子保持横屏，竖屏短剧在横屏窗口中显示。"),
    Mobile("mobile", "强制手机", "应用默认竖屏；点播按影片比例切换横竖屏，电视直播可手动横屏。"),
    ;

    companion object {
        fun fromStorageKey(value: String?): DeviceMode =
            entries.firstOrNull { it.storageKey == value } ?: Auto

        /**
         * 根据系统特征计算自动识别结果，仅在 Auto 模式下参与计算，
         * 结果永不写回用户保存的 deviceMode（手动值优先级最高）。
         */
        fun detectFromSystem(context: android.content.Context): DeviceMode = try {
            when (readDeviceForm(context)) {
                DeviceForm.Television, DeviceForm.Tablet -> Television
                DeviceForm.Mobile -> Mobile
            }
        } catch (_: Exception) {
            // 判定异常时保守回退电视布局（10-foot UI 在手机上仍可用，反之不可）。
            Television
        }

        /**
         * 纯函数判定（便于单元测试）。[screenWidthDp] 需传“方向不变量”（shortest width），
         * 不能传当前方向的 screenWidthDp，否则横屏手机会被误判成电视。
         * 判定优先级：Leanback/电视系统 > 无触摸或大屏（≥720dp）→ 电视；
         * 有触摸 + 小屏（<600dp）→ 手机；600–719dp 中间地带（平板/折叠屏）保守取电视。
         */
        internal fun detect(isLeanback: Boolean, screenWidthDp: Int, hasTouch: Boolean): DeviceMode =
            when (classifyDeviceForm(isLeanback, screenWidthDp, hasTouch)) {
                DeviceForm.Television, DeviceForm.Tablet -> Television
                DeviceForm.Mobile -> Mobile
            }
    }
}

/**
 * 设备形态原始分档：设备模式识别与平台直播 Go 桥接的 clientType 共用同一套系统特征判定，
 * 避免两处各自维护一份判定矩阵。[DeviceForm.Tablet] 是 600–719dp 有触摸的中间地带：
 * 设备模式按电视处理，Go 侧保留历史 web 档。
 */
internal enum class DeviceForm { Television, Mobile, Tablet }

/**
 * [screenWidthDp] 必须是方向无关的最短边宽度（smallestScreenWidthDp），
 * 横屏手机的 screenWidthDp 会变成屏长，直接传入会把手机误判成电视。
 */
internal fun classifyDeviceForm(
    isLeanback: Boolean,
    screenWidthDp: Int,
    hasTouch: Boolean,
): DeviceForm = when {
    isLeanback -> DeviceForm.Television
    !hasTouch || screenWidthDp >= 720 -> DeviceForm.Television
    screenWidthDp < 600 -> DeviceForm.Mobile
    else -> DeviceForm.Tablet
}

/** 读取系统特征并归并为设备形态；异常由调用方按各自兜底策略处理。 */
private fun readDeviceForm(context: android.content.Context): DeviceForm {
    val uiModeManager = context.getSystemService(android.content.Context.UI_MODE_SERVICE)
        as? android.app.UiModeManager
    val isLeanback = uiModeManager?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    val configuration = context.resources.configuration
    // smallestScreenWidthDp 不随横竖屏翻转；异常值回退到宽高中较小者。
    val stableWidthDp = configuration.smallestScreenWidthDp.takeIf { it > 0 }
        ?: minOf(configuration.screenWidthDp, configuration.screenHeightDp)
    return classifyDeviceForm(
        isLeanback = isLeanback,
        screenWidthDp = stableWidthDp,
        hasTouch = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN),
    )
}

/** 平台直播 Go 桥接的 clientType：与设备模式共用系统特征判定，保持原有 tv/mobile/web 三档。 */
fun detectClientType(context: android.content.Context): String = try {
    when (readDeviceForm(context)) {
        DeviceForm.Television -> "tv"
        DeviceForm.Mobile -> "mobile"
        DeviceForm.Tablet -> "web"
    }
} catch (_: Exception) {
    "web"
}

/** 计算生效的设备模式（纯函数）：手动值优先，Auto 时采用系统识别结果。 */
fun DeviceMode.resolveEffective(detected: DeviceMode): DeviceMode =
    when (this) {
        DeviceMode.Auto -> detected.takeIf { it != DeviceMode.Auto } ?: DeviceMode.Television
        else -> this
    }

/** 计算生效的设备模式：手动值优先，Auto 时读取系统识别结果。 */
fun AppSettings.effectiveMode(context: android.content.Context): DeviceMode =
    deviceMode.resolveEffective(DeviceMode.detectFromSystem(context))

/**
 * #54/#266 计算生效的解码策略：白名单按 Build.MODEL 前缀（逗号分隔、忽略大小写）匹配，
 * 命中时强制 [DecoderStrategy.HardwareOnly]；名单为空时保持用户选择的策略不变。
 */
fun AppSettings.effectiveDecoderStrategy(deviceModel: String = android.os.Build.MODEL): DecoderStrategy {
    val whitelist = decoderDeviceWhitelist
    if (whitelist.isBlank()) return decoderStrategy
    val matched = whitelist.split(',')
        .map { it.trim() }
        .any { prefix -> prefix.isNotEmpty() && deviceModel.startsWith(prefix, ignoreCase = true) }
    return if (matched) DecoderStrategy.HardwareOnly else decoderStrategy
}

enum class PlayerEnterOrientation(
    val storageKey: String,
    val displayName: String,
    val description: String,
) {
    Default("default", "默认", "保持现状：点播/平台直播横屏，电视直播竖屏"),
    Portrait("portrait", "竖屏", "进入播放器默认竖屏，播放中仍可切横屏"),
    Landscape("landscape", "横屏", "进入播放器默认横屏，播放中仍可切竖屏"),
    ;

    companion object {
        fun fromStorageKey(value: String?): PlayerEnterOrientation =
            entries.firstOrNull { it.storageKey == value } ?: Default
    }
}

/**
 * 点播弹幕来源。
 * - Auto：订阅配置了弹幕模板时优先使用订阅，否则回退公共弹幕库 danmu.zxz.ee；
 * - PublicLibrary：始终使用公共弹幕库 danmu.zxz.ee；
 * - Off：隐藏点播播放器的弹幕入口。
 */
enum class VodDanmakuSource(
    val storageKey: String,
    val displayName: String,
    val description: String,
) {
    Auto("auto", "自动", "订阅配置了弹幕接口时优先使用订阅，否则使用公共弹幕库 danmu.zxz.ee"),
    PublicLibrary("public", "公共弹幕库", "始终使用公共弹幕库 danmu.zxz.ee（按当前集链接匹配）"),
    Off("off", "关闭", "隐藏点播播放器的弹幕入口"),
    ;

    companion object {
        fun fromStorageKey(value: String?): VodDanmakuSource =
            entries.firstOrNull { it.storageKey == value } ?: Auto
    }
}

enum class VideoScaleMode(
    val storageKey: String,
    val displayName: String,
    val description: String,
    /** 固定显示宽高比；null 表示沿用视频原始比例。 */
    val aspectRatio: Float? = null,
) {
    Fit("fit", "原始比例", "保持视频原始比例并完整显示；比例与屏幕不同时可能留黑边。"),
    Ratio16_9("ratio_16_9", "16:9", "按 16:9 比例显示，画面缩放到该比例。", 16f / 9f),
    Ratio4_3("ratio_4_3", "4:3", "按 4:3 比例显示，画面缩放到该比例。", 4f / 3f),
    Ratio1_1("ratio_1_1", "1:1", "按 1:1 比例显示，画面缩放到该比例。", 1f),
    Ratio21_9("ratio_21_9", "21:9", "按 21:9 比例显示，画面缩放到该比例。", 21f / 9f),
    Ratio9_16("ratio_9_16", "9:16 竖版", "按 9:16 竖版比例显示，画面缩放到该比例。", 9f / 16f),
    Zoom("zoom", "裁剪铺满", "保持原始比例铺满屏幕；画面边缘可能被裁剪。"),
    Fill("fill", "拉伸铺满", "铺满屏幕并完整显示；人物和画面比例可能变形。"),
    ;

    companion object {
        fun fromStorageKey(value: String?): VideoScaleMode =
            entries.firstOrNull { it.storageKey == value } ?: Fit
    }
}

enum class TvFontScale(
    val storageKey: String,
    val displayName: String,
    val typographyScale: Float,
) {
    Normal("normal", "正常", 1f),
    Large("large", "大", 1.18f),
    ExtraLarge("extra_large", "超大", 1.36f),
    ;

    companion object {
        fun fromStorageKey(value: String?): TvFontScale =
            entries.firstOrNull { it.storageKey == value } ?: Normal
    }
}

@Serializable
data class CustomVideoApiLine(
    val id: String,
    val name: String,
    val baseUrl: String,
    /** 站点级请求头（config `sites[].header`），随加载/详情/播放请求下发。 */
    val header: Map<String, String> = emptyMap(),
) {
    fun toApiLine(): ApiLine {
        return ApiLine(
            id = id,
            name = name,
            baseUrls = listOf(baseUrl),
            headers = header,
        )
    }
}

fun List<CustomVideoApiLine>.toApiLines(): List<ApiLine> {
    return map { it.toApiLine() }
}

/**
 * 一条用户自定义解析接口（parses[]），对标 FongMi webtv config 的 `parses` 元素。
 *
 * 字段语义与 [com.tvbox.app.spider.WebParse] 一一对应：
 * - [type]：0=WebView 嗅探、1=JSON 接口、2=jar jsonExtend、3=jar 聚合、4=superParse；
 * - [url]：解析接口地址（type 3 为 jar 内 Mix 类名后缀）；
 * - [flags]：`ext.flag`，限定该接口适用的播放源 flag，空=通用；
 * - [headers]：`ext.header`，只保留 UA/Referer/Cookie 白名单；
 * - [click]：`click`，解析成功后的点击脚本；
 * - [ext]：`ext` 段原文（JSON 文本），type 3 聚合解析需原样下发。
 */
@Serializable
data class CustomParseLine(
    val name: String = "",
    val type: Int = 0,
    val url: String = "",
    val flags: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val click: String = "",
    val ext: String = "{}",
)

/**
 * OTA 更新渠道：决定客户端拉取哪个 update.json 版本。
 * - [Stable]：正式版路径 update.json，对应 release.yml 每次发版后写入的 manifest。
 * - [Beta]：测试版路径 update-beta.json，测试者自行放置，用于预发布尝鲜。
 * - [Close]：关闭自动更新检查。
 */
enum class UpdateChannel(
    val storageKey: String,
    val displayName: String,
    val manifestPath: String?,
) {
    Stable("stable", "正式版", "update.json"),
    Beta("beta", "尝鲜", "update-beta.json"),
    Close("close", "关闭", null),
    ;

    companion object {
        fun fromStorageKey(value: String?): UpdateChannel =
            entries.firstOrNull { it.storageKey == value } ?: Stable
    }
}
