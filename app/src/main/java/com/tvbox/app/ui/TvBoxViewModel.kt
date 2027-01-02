package com.tvbox.app.ui

import com.tvbox.app.util.TLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tvbox.app.data.AppSettingsRepository
import com.tvbox.app.data.PlatformLiveMemoryStore
import com.tvbox.app.BuildConfig
import com.tvbox.app.data.AppUpdateRepository
import com.tvbox.app.data.DefaultMovieRepository
import com.tvbox.app.data.SourceConfigCodec
import com.tvbox.app.data.SourceConfigFetcher
import com.tvbox.app.data.displayHostOf
import com.tvbox.app.data.SubscriptionDecoder
import com.tvbox.app.data.DefaultLiveRepository
import com.tvbox.app.data.DefaultDoubanHotRepository
import com.tvbox.app.data.DoubanHotRepository
import com.tvbox.app.data.HistoryRepository
import com.tvbox.app.data.LiveRepository
import com.tvbox.app.data.MovieRepository
import com.tvbox.app.data.VodDownloadManager
import com.tvbox.app.data.PlaybackHealthRepository
import com.tvbox.app.data.SearchHotWordRepository
import com.tvbox.app.data.DefaultSearchHotWordRepository
import com.tvbox.app.data.SearchKeywordExpander
import com.tvbox.app.data.DefaultSearchKeywordExpander
import com.tvbox.app.data.EmbeddedPlatformLiveRepository
import com.tvbox.app.data.PlatformLiveCategoryTree
import com.tvbox.app.data.PlatformLiveRepository
import com.tvbox.app.data.PlatformLiveFavoritesRepository
import com.tvbox.app.data.LiveLinePreference
import com.tvbox.app.data.LiveDomainScoreStore
import com.tvbox.app.data.key
import com.tvbox.app.data.RemoteManageRequest
import com.tvbox.app.data.RemoteManageServer
import com.tvbox.app.data.DlnaRendererServer
import com.tvbox.app.data.RemoteManageSite
import com.tvbox.app.data.RemoteManageSnapshot
import com.tvbox.app.data.RemoteManageVideoSource
import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.HistoryPolicy
import com.tvbox.app.domain.CdnStatusRow
import com.tvbox.app.domain.LiveInfoBannerDuration
import com.tvbox.app.domain.DirectTuneTimeout
import com.tvbox.app.domain.PerSourceTimeout
import com.tvbox.app.domain.SourceHealthSetting
import com.tvbox.app.domain.UserAgentSetting
import com.tvbox.app.domain.measureSourceLatencies
import com.tvbox.app.domain.withFallbackUserAgent
import com.tvbox.app.domain.StartupPhase
import com.tvbox.app.domain.StartupTimeline
import com.tvbox.app.domain.lastWatchedLabel
import com.tvbox.app.domain.phaseDurations
import com.tvbox.app.domain.HomeFeedPageState
import com.tvbox.app.domain.canLoadMoreHomeFeed
import com.tvbox.app.domain.resolveResumePosition
import com.tvbox.app.domain.resumePositionForEpisode
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.domain.effectiveMode
import com.tvbox.app.domain.withContentSubtitleTrack
import com.tvbox.app.domain.withContentVideoScaleMode
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.AppUpdate
import com.tvbox.app.domain.Category
import com.tvbox.app.domain.CategoryFilterGroup
import com.tvbox.app.domain.CustomVideoApiLine
import com.tvbox.app.domain.dryRunLiveSource
import com.tvbox.app.domain.DoubanHotItem
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.domain.liveLineDomain
import com.tvbox.app.domain.rankLiveLineIndicesByDomain
import com.tvbox.app.domain.rankLinesByQuality
import com.tvbox.app.domain.lineQualityKey
import com.tvbox.app.domain.LiveSourceDryRun
import com.tvbox.app.domain.measureLiveLineLatencyMs
import com.tvbox.app.domain.probeLiveLineLatencyWithConfidence
import com.tvbox.app.domain.LiveLineFallbackReason
import com.tvbox.app.domain.RecoveryBackoff
import com.tvbox.app.domain.AutoSwitchGate
import com.tvbox.app.domain.AutoSwitchThrottleState
import com.tvbox.app.domain.StartupTask
import com.tvbox.app.domain.startupDeferralMs
import com.tvbox.app.domain.gateAutoSwitch
import com.tvbox.app.domain.resetAutoSwitchThrottle
import com.tvbox.app.domain.buildSearchFlow
import com.tvbox.app.domain.SearchEmission
import com.tvbox.app.domain.searchErrorForEmission
import com.tvbox.app.domain.SearchRelevanceRanker
import com.tvbox.app.domain.otaFailureReason
import com.tvbox.app.domain.PlatformLiveNextRoomDecision
import com.tvbox.app.domain.nextPlatformLiveRoomDecision
import com.tvbox.app.domain.nextRotatedPlatformLiveCandidate
import com.tvbox.app.domain.epgFetchCandidates
import com.tvbox.app.domain.resolveEffectiveEpgUrl
import com.tvbox.app.data.EpgRepository
import com.tvbox.app.data.RemoteEpgRepository
import com.tvbox.app.data.LiveFavoritesRepository
import com.tvbox.app.data.liveFavoriteKey
import com.tvbox.app.data.legacyLiveFavoriteKey
import com.tvbox.app.data.isLiveFavorite as containsLiveFavorite
import com.tvbox.app.domain.EpgCachePolicy
import com.tvbox.app.domain.EpgData
import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.domain.EPG_REMINDER_DEFAULT_LEAD_MINUTES
import com.tvbox.app.domain.EpgReminder
import com.tvbox.app.domain.EpgReminderPolicy
import com.tvbox.app.domain.EpgRenderState
import com.tvbox.app.domain.epgLookupIndex
import com.tvbox.app.domain.findEpgPrograms
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.VodDownloadStatus
import com.tvbox.app.domain.VodDownloadStorageInfo
import com.tvbox.app.domain.VodDownloadTask
import com.tvbox.app.domain.buildOfflinePlaybackSelection
import com.tvbox.app.domain.isOfflineDownloadLineId
import com.tvbox.app.domain.vodDownloadTaskForEpisode
import com.tvbox.app.domain.PlayEpisode
import com.tvbox.app.domain.PlaySource
import com.tvbox.app.domain.PlaybackAgent
import com.tvbox.app.domain.PlaybackAgentDecision
import com.tvbox.app.domain.PlaybackHealthSnapshot
import com.tvbox.app.domain.PlaybackIssueType
import com.tvbox.app.domain.PlayerSpeedSetting
import com.tvbox.app.domain.PlayerBrightnessSetting
import com.tvbox.app.domain.FastSeekSetting
import com.tvbox.app.domain.HistoryLayout
import com.tvbox.app.domain.PlatformLiveCategory
import com.tvbox.app.domain.PlatformLiveParentCategory
import com.tvbox.app.domain.PlatformLiveRoom
import com.tvbox.app.domain.correspondingEpisodeIndex
import com.tvbox.app.domain.PlatformLiveSite
import com.tvbox.app.domain.ResolvedPlatformLiveStream
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.domain.continueWatching
import com.tvbox.app.domain.ThemeAccent
import com.tvbox.app.domain.TvFontScale
import com.tvbox.app.domain.findBestTitleMatchIndex
import com.tvbox.app.domain.findResumePoint
import com.tvbox.app.domain.playbackHealthKey
import com.tvbox.app.domain.toApiLines
import com.tvbox.app.domain.GlobalPlayState
import com.tvbox.app.domain.ResolvedSite
import com.tvbox.app.domain.ImportSourceRef
import com.tvbox.app.domain.SubscriptionImportPlanner
import com.tvbox.app.domain.SubscriptionHealth
import com.tvbox.app.domain.SubscriptionSourceStore
import com.tvbox.app.domain.FollowEntry
import com.tvbox.app.domain.FollowPolicy
import com.tvbox.app.domain.FollowState
import com.tvbox.app.util.logSafeText
import com.tvbox.app.util.logSafeUrl
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** 导入订阅时单个直播源 dry-run 的最长等待，避免一条死链拖住整次导入。 */
private const val LIVE_SOURCE_DRY_RUN_TIMEOUT_MS = 5_000L

/** 仓库源展开：并发拉取上限与单条子配置超时（子配置可能有几十条，全并发会打满带宽/目标站）。 */
private const val WAREHOUSE_FETCH_CONCURRENCY = 4
private const val WAREHOUSE_FETCH_TIMEOUT_MS = 20_000L

/** 远程同步单次最多合并的收藏/历史条数，避免局域网表单把电视端存储写爆。 */
private const val MAX_REMOTE_SYNC_ITEMS = 200

/** 节目预约轮询间隔：30 秒足够覆盖「提前 5 分钟」档位，又不会频繁唤醒低端盒子。 */
private const val EPG_REMINDER_TICK_MS = 30_000L

enum class TvScreen {
    Home,
    Favorites,
    History,
    Downloads,
    Search,
    Detail,
    Player,
    Live,
    PlatformLive,
    Settings,
    SourceManager,
    LiveSourceManager,
    VideoSourceManager,
}

enum class HomeFeedMode {
    DoubanHot,
    Catalog,
}

/**
 * 通知权限被拒后的一次性提示。[permanent] 表示用户选择了「不再询问」（或策略禁止），
 * 此时再次申请不会弹窗，只能引导去系统设置开启；临时拒绝仍可重试授权。
 */
data class NotificationPermissionDenial(val permanent: Boolean) {
    /** 可直接展示的文案，含设置路径，便于用户自行处理。 */
    val message: String
        get() = if (permanent) {
            "通知权限已被拒绝且不再询问，更新下载进度无法显示。请到系统设置 → 应用 → TVBox → 通知中允许通知后重试。"
        } else {
            "未获得通知权限，更新下载进度无法显示。可重试授权，或在系统设置中开启通知。"
        }
}

enum class PlatformLiveDestination {
    Sites,
    Favorites,
    ParentCategories,
    Categories,
    Rooms,
    Player,
}

/** 电视直播面板的两级层级：先分类、再频道。 */
enum class LiveGroupStage {
    Groups,
    Channels,
}

/** 直播首页的常用分类直达入口：平台 + 该平台的二级分类。 */
data class PlatformLiveQuickCategory(
    val site: PlatformLiveSite,
    val category: PlatformLiveCategory,
)

/**
 * 常用分类直达解析：树为 null 或空 categories（弱网下接口可能返回可解析但无内容的
 * 「成功空树」）一律视为未命中返回 null，避免空树被缓存后直达入口永久丢失；
 * 分类按名称精确匹配，「主机一起看」等包含关系名称不影响结果。
 */
internal fun resolvePlatformLiveQuickCategory(
    site: PlatformLiveSite,
    categoryName: String,
    tree: PlatformLiveCategoryTree?,
): PlatformLiveQuickCategory? {
    if (tree == null || tree.categories.isEmpty()) return null
    val category = tree.categories.firstOrNull { it.name == categoryName } ?: return null
    return PlatformLiveQuickCategory(site = site, category = category)
}

data class TvBoxUiState(
    val screen: TvScreen = TvScreen.Home,
    val apiLines: List<ApiLine> = emptyList(),
    // 包含已屏蔽/已删除的源，仅用于源管理页展示与恢复。
    val allSourceLines: List<ApiLine> = emptyList(),
    val selectedApiLineId: String = "",
    /**
     * 生效设备模式（计算值）：appSettings.deviceMode 为 Auto 时取系统识别结果，
     * 手动值则原样生效；永不为 Auto。UI 布局判定一律使用本字段而非保存的偏好。
     */
    val effectiveDeviceMode: DeviceMode = DeviceMode.Television,
    val categories: List<Category> = emptyList(),
    val homeFeedMode: HomeFeedMode = HomeFeedMode.DoubanHot,
    val selectedParentCategoryId: Int? = null,
    val selectedCategoryId: Int? = null,
    /** 分类筛选选中值（组 key → 提交值）；切分类/切源时清空。 */
    val categoryFilterSelections: Map<String, String> = emptyMap(),
    val movies: List<Movie> = emptyList(),
    val doubanHotMovies: List<DoubanHotItem> = emptyList(),
    val doubanHotFallbackActive: Boolean = false,
    val homeNotice: String? = null,
    val resolvingDoubanHotId: String? = null,
    val page: Int = 1,
    val pageCount: Int = 1,
    val total: Int = 0,
    val homeLoading: Boolean = false,
    val loadingMore: Boolean = false,
    val homeError: String? = null,
    val historyItems: List<WatchHistoryItem> = emptyList(),
    /** 点播离线缓存任务（活动任务在前，已完成为最近完成在前）。 */
    val downloads: List<VodDownloadTask> = emptyList(),
    val downloadStorage: VodDownloadStorageInfo = VodDownloadStorageInfo(),
    /** 离线缓存页是否由详情页进入：决定是否展示当前影片的选集缓存面板。 */
    val downloadsFromDetail: Boolean = false,
    /** 离线缓存操作的一次性提示（由根层 Toast 展示后消费）。 */
    val downloadMessage: String? = null,
    /** 离线播放返回时需要恢复的详情影片快照与选集位置。 */
    val downloadReturnMovie: Movie? = null,
    val downloadReturnSourceIndex: Int = 0,
    val downloadReturnEpisodeIndex: Int = 0,
    /** 影视收藏/追更条目（含片名与海报快照），按最近更新排序后由收藏列表消费。 */
    val followEntries: List<FollowEntry> = emptyList(),
    /** 节目预约列表（按开播时间升序），设置页与直播 EPG 面板消费。 */
    val epgReminders: List<EpgReminder> = emptyList(),
    /** 到点提醒的一次性信号：非空时顶层弹窗提示并支持一键跳频道，展示后由 UI 消费清除。 */
    val pendingEpgReminder: EpgReminder? = null,
    /** 预约写入/删除后的一次性结果提示（成功或失败原因），展示后由 UI 消费清除。 */
    val epgReminderMessage: String? = null,
    /** 新增预约的默认提前量（分钟），设置页可改。 */
    val epgReminderLeadMinutes: Int = EPG_REMINDER_DEFAULT_LEAD_MINUTES,
    /** 历史记录是否已完成首次读取：首页「继续观看」据此避免半加载造成的布局跳动。 */
    val historyLoaded: Boolean = false,
    val historyUpdateChecking: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<Movie> = emptyList(),
    /** 每源原始搜索结果（未跨源去重），供手机端按源分组；key 为 apiLineId。 */
    val searchResultsBySource: Map<String, List<Movie>> = emptyMap(),
    /** 手机端搜索源筛选：空表示全部源，否则为选中的 apiLineId。底层仍搜全部源，只影响展示。 */
    val searchSourceFilter: String = "",
    val searchLoading: Boolean = false,
    val searchError: String? = null,
    val searchCompletedSources: Int = 0,
    val searchTotalSources: Int = 0,
    val searchHotWords: List<String> = emptyList(),
    val searchHotWordsLoading: Boolean = false,
    /** 搜索记录（已提交的关键词，最新在前，去重，上限 SEARCH_HISTORY_MAX_ITEMS）。 */
    val searchHistory: List<String> = emptyList(),
    /**
     * 输入联想（「相关搜索」区）：随输入防抖拉取，只在仍对应当前 [searchQuery] 时写回。
     * 显式提交或清空时复位，避免占着结果区上方的空间。
     */
    val searchSuggestions: List<String> = emptyList(),
    /**
     * 「相关内容」：搜索页的发现型推荐（豆瓣热播），与近期搜索、热门搜索分工，
     * 空词态与无结果态用它填充页面，而不是只留一句「没有找到相关影片」。
     */
    val searchRelatedContent: List<com.tvbox.app.domain.DoubanHotItem> = emptyList(),
    /**
     * 当前结果实际使用的搜索词：拼音首字母被扩展成中文时与 [searchQuery] 不同
     * （输入 `bz`、实际搜「宝珠」）。结果区顶部据此回显，避免用户以为搜错了。
     */
    val searchEffectiveKeyword: String = "",
    val detailMovie: Movie? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val detailCompletedSources: Int = 0,
    val detailTotalSources: Int = 0,
    val detailReturnScreen: TvScreen = TvScreen.Home,
    val navigationReturnScreen: TvScreen = TvScreen.Home,
    /** 进入子页前的返回目标栈：返回时弹栈恢复 navigationReturnScreen，避免返回死循环。 */
    val navigationReturnStack: List<TvScreen> = emptyList(),
    val selectedSourceIndex: Int = 0,
    val selectedEpisodeIndex: Int = 0,
    val playerSourceIndex: Int = 0,
    val playerEpisodeIndex: Int = 0,
    val playerStartPositionMs: Long = 0L,
    val playerSpeed: Float = 1f,
    val playerPlayWhenReady: Boolean = true,
    val live: LiveUiState = LiveUiState(),
    val platformLive: PlatformLiveUiState = PlatformLiveUiState(),
    val update: UpdateUiState = UpdateUiState(),
    val appSettings: AppSettings = AppSettings(),
    /** 当前 webtv 配置里的点播弹幕模板（`danmaku` 字段），空表示未配置/该订阅无弹幕。 */
    val webTvDanmakuTemplate: String = "",
    val playbackHealth: PlaybackHealthSnapshot = PlaybackHealthSnapshot(),
    /** 播放管家的可解释证据时间轴（最新在前，上限 50 条）。 */
    val playbackEvidence: List<com.tvbox.app.domain.PlaybackEvidence> = emptyList(),
    val remoteManageDialogVisible: Boolean = false,
    val remoteManageServerUrl: String? = null,
    val remoteManageServerError: String? = null,
    val remoteManageMessage: String? = null,
    val source: SourceManagerUiState = SourceManagerUiState(),
    /** 设置持久化失败时的一次性提示，由 UI 消费后清空。 */
    val settingsSaveError: String? = null,
    /** 通知权限被拒的一次性提示；由 UI 展示「重试授权 / 去设置」后清空。 */
    val notificationPermissionDenial: NotificationPermissionDenial? = null,
    /** T3-24：菜单键连按计数器，到达阈值后触发健康面板。 */
    val menuPressCount: Int = 0,
    /** T3-24：是否弹出健康面板（一次性信号，展示后由 UI 消费清除）。 */
    val showHealthPanel: Boolean = false,
    /** T3-24：健康页汇总数据快照，由应用层提供。 */
    val healthSnapshot: com.tvbox.app.domain.HealthSnapshot = com.tvbox.app.domain.HealthSnapshot(),
) {
    // B3 兼容委托：保留原字段名，避免大面积改动 Compose/View 读取点；新逻辑优先写子 state.copy(...)。
    val availableUpdate: AppUpdate? get() = update.availableUpdate
    val updateDialogVisible: Boolean get() = update.dialogVisible
    val updateChecking: Boolean get() = update.checking
    val updateDownloading: Boolean get() = update.downloading
    val updateDownloadProgress: Int? get() = update.downloadProgress
    val updateDownloadedApkPath: String? get() = update.downloadedApkPath
    val updateAutoInstallPath: String? get() = update.autoInstallPath
    val updateAwaitingInstallPermission: Boolean get() = update.awaitingInstallPermission
    val updateExporting: Boolean get() = update.exporting
    val updateExportMessage: String? get() = update.exportMessage
    val updateError: String? get() = update.error
    val updateCardDismissed: Boolean get() = update.cardDismissed

    val sourceLatencies: Map<String, Long?> get() = source.latencies
    val sourceTesting: Boolean get() = source.testing
    val sourceTestCompleted: Int get() = source.testCompleted
    val sourceTestTotal: Int get() = source.testTotal
    val sourceManagerMessage: String? get() = source.managerMessage
    val sourceImporting: Boolean get() = source.importing
    val sourceImportMessage: String? get() = source.importMessage
    val sourceImportPreview: String? get() = source.importPreview
    /** T2-11/T2-13：按显示名解析后的源集合，供冲突面板使用。 */
    val resolvedSites: List<com.tvbox.app.domain.ResolvedSite> get() = resolveSourceCandidates(allSourceLines)

    val liveChannels: List<LiveChannel> get() = live.channels
    val liveChannelIndex: Int get() = live.channelIndex
    val liveLineIndex: Int get() = live.lineIndex
    val liveLoading: Boolean get() = live.loading
    val liveError: String? get() = live.error
    val liveNotice: String? get() = live.notice
    val liveReconnectNonce: Int get() = live.reconnectNonce
    val liveFavoriteKeys: Set<String> get() = live.favoriteKeys
    val liveEpgByChannel: Map<String, List<EpgProgram>> get() = live.epgByChannel
    val liveEpgLoaded: Boolean get() = live.epgLoaded
    val liveEpgLastError: String? get() = live.epgLastError
    val liveLineLatencies: Map<String, Long?> get() = live.lineLatencies
    val liveLineTesting: Boolean get() = live.lineTesting

    val platformLiveDestination: PlatformLiveDestination get() = platformLive.destination
    val platformLiveSites: List<PlatformLiveSite> get() = platformLive.sites
    val platformLiveAllSites: List<PlatformLiveSite> get() = platformLive.allSites
    val platformLiveQuickCategories: List<PlatformLiveQuickCategory> get() = platformLive.quickCategories
    val platformLiveFavorites: List<PlatformLiveRoom> get() = platformLive.favorites
    val platformLiveFavoriteError: String? get() = platformLive.favoriteError
    val platformLiveSelectedSite: PlatformLiveSite? get() = platformLive.selectedSite
    val platformLiveParentCategories: List<PlatformLiveParentCategory> get() = platformLive.parentCategories
    val platformLiveSelectedParentCategory: PlatformLiveParentCategory? get() = platformLive.selectedParentCategory
    val platformLiveParentIndex: Int get() = platformLive.parentIndex
    val platformLiveCategories: List<PlatformLiveCategory> get() = platformLive.categories
    val platformLiveSelectedCategory: PlatformLiveCategory? get() = platformLive.selectedCategory
    val platformLiveCategoryIndex: Int get() = platformLive.categoryIndex
    val platformLiveRooms: List<PlatformLiveRoom> get() = platformLive.rooms
    val platformLiveRoomIndex: Int get() = platformLive.roomIndex
    val platformLiveRoomPageCount: Int get() = platformLive.roomPageCount
    val platformLiveRoomPage: Int get() = platformLive.roomPage
    val platformLivePlayerReturnDestination: PlatformLiveDestination get() = platformLive.playerReturnDestination
    val platformLiveLoadingMore: Boolean get() = platformLive.loadingMore
    val platformLiveLoadingMoreError: String? get() = platformLive.loadingMoreError
    val platformLiveLoading: Boolean get() = platformLive.loading
    val platformLiveResolving: Boolean get() = platformLive.resolving
    val platformLiveError: String? get() = platformLive.error
    val platformLiveNotice: String? get() = platformLive.notice
    val platformLiveStream: ResolvedPlatformLiveStream? get() = platformLive.stream

    val canLoadMore: Boolean
        // 复用 domain 分页判定：服务端未返回总页数（pageCount<=0）时仍允许试探下一页，
        // 避免列表被锁死；加载中的门控仍留在 UI 侧，语义与原来一致。
        get() = canLoadMoreHomeFeed(
            HomeFeedPageState(page = page, pageCount = pageCount, itemCount = homeItemCount)
        ) && !homeLoading && !loadingMore

    val isShowingDoubanHot: Boolean
        get() = homeFeedMode == HomeFeedMode.DoubanHot && !doubanHotFallbackActive

    /** 首页「继续观看」：开关、条数上限与排序/去重/进度过滤统一由 domain 处理。 */
    val continueWatchingItems: List<WatchHistoryItem>
        get() = if (appSettings.homeContinueWatchingEnabled) {
            historyItems.continueWatching(QuantitySettings.ContinueWatchingCount.clamp(appSettings.continueWatchingMaxItems))
        } else {
            emptyList()
        }

    /** 历史尚未读完时首页整体延迟渲染，避免「继续观看」行出现/消失造成布局跳动。 */
    val continueWatchingLoading: Boolean
        get() = appSettings.homeContinueWatchingEnabled && !historyLoaded

    val homeItemCount: Int
        get() = if (isShowingDoubanHot) {
            doubanHotMovies.size.coerceAtMost(appSettings.doubanHotPageSize)
        } else {
            movies.size
        }

    val selectedApiLine: ApiLine?
        get() = apiLines.firstOrNull { it.id == selectedApiLineId }
}

@OptIn(kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TvBoxViewModel(
    /** Application Context：仅用于设备模式自动识别等系统特征读取，不持有 Activity。 */
    private val appContext: android.content.Context,
    private val repository: MovieRepository = DefaultMovieRepository(),
    private val doubanHotRepository: DoubanHotRepository = DefaultDoubanHotRepository(),
    private val searchHotWordRepository: SearchHotWordRepository = DefaultSearchHotWordRepository(),
    private val searchKeywordExpander: SearchKeywordExpander = DefaultSearchKeywordExpander(),
    private val liveRepository: LiveRepository = DefaultLiveRepository(),
    private val platformLiveRepository: PlatformLiveRepository = EmbeddedPlatformLiveRepository(),
    private val appUpdateRepository: AppUpdateRepository = DefaultAppUpdateRepositoryPlaceholder(),
    private val appSettingsRepository: AppSettingsRepository = DefaultAppSettingsRepositoryPlaceholder(),
    private val playbackHealthRepository: PlaybackHealthRepository = DefaultPlaybackHealthRepositoryPlaceholder(),
    private val historyRepository: HistoryRepository,
    private val platformLiveFavoritesRepository: PlatformLiveFavoritesRepository,
    /** 搜索记录存储：懒创建，JVM 单测不依赖 Android Context。 */
    private val searchHistoryStore: com.tvbox.app.data.SearchHistoryStore? = null,
    private val liveLinePrefs: LiveLinePreference? = null,
    private val epgRepository: EpgRepository = RemoteEpgRepository(com.tvbox.app.data.EpgDiskCache(dirProvider = { appContext.cacheDir })),
    /** 电视直播频道收藏仓库；null 时收藏退化为仅内存 Set（如未注入的单测环境）。 */
    private val liveFavoritesRepository: LiveFavoritesRepository? = null,
    /** 直播线路按域名的成功/失败评分；用于同类源较多时优先选"最近确实能播"的域名。 */
    private val liveDomainScores: LiveDomainScoreStore? = null,
    /** 直播线路级起播质量；域名无记录时作为第二级择优依据（null 时退化为源内顺序）。 */
    private val liveLineQualityRecords: com.tvbox.app.data.LiveLineQualityStore? = null,
    /** 平台直播「上次观看」本机记忆；null 时按 Application Context 懒创建，便于 JVM 单测。 */
    private val platformLiveMemoryStore: PlatformLiveMemoryStore? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(TvBoxUiState())
    val state: StateFlow<TvBoxUiState> = _state.asStateFlow()

    /** 追更/收藏存储懒创建：JVM 单测无 Android Context 时不触发。 */
    private val followEntryStore by lazy { com.tvbox.app.data.FollowEntryStore(appContext) }

    /** 点播离线缓存管理器懒创建：复用当前 ViewModel 的源配置与 playerContent 解析能力。 */
    private val downloadManager: VodDownloadManager by lazy {
        VodDownloadManager.getInstance(appContext) { apiLineId, flag, id ->
            repository.resolvePlayback(apiLineId, flag, id)
        }
    }

    /** 节目预约存储懒创建，同上避免 JVM 单测触碰 Android Context。 */
    private val epgReminderStore by lazy { com.tvbox.app.data.EpgReminderStore(appContext) }

    /** webtv config.json 原文与辅助段存储（spider 站点之外的解析/DoH/代理/规则等）。 */
    private val webTvConfigStore by lazy { com.tvbox.app.spider.WebTvConfigStore(appContext) }

    /**
     * 按当前生效订阅应用 webtv 配置：合并模式取所有启用订阅的并集，单订阅模式只取当前订阅；
     * 无有效配置时清空全局副作用避免串配置。
     */
    private fun applyActiveWebTvConfigs(settings: AppSettings = _state.value.appSettings) {
        val subscriptions = settings.subscriptionSources
        val activeIds = if (settings.mergeMultiSourceEnabled) {
            subscriptions.filter { it.enabled }.map { it.id }
        } else {
            val active = subscriptions.firstOrNull { it.id == settings.activeSubscriptionId }
            when {
                active != null -> if (active.enabled) listOf(active.id) else emptyList()
                else -> subscriptions.filter { it.enabled }.map { it.id }
            }
        }
        val perSubRaws = activeIds.mapNotNull { id ->
            runCatching { webTvConfigStore.rawFor(id) }.getOrDefault("").takeIf { it.isNotBlank() }
        }
        val legacyRaw = runCatching { webTvConfigStore.raw() }.getOrDefault("").takeIf { it.isNotBlank() }
        val rawList = when {
            perSubRaws.isNotEmpty() -> perSubRaws
            // 兼容旧版本只保存了全局 raw、尚未按订阅隔离的数据：回退并迁移到当前订阅，
            // 否则升级后 flags/parses/hosts/doh 等辅助段会被误判为“未配置”而整体清空。
            legacyRaw != null -> {
                val targetId = settings.activeSubscriptionId.takeIf { it.isNotBlank() }
                    ?: activeIds.firstOrNull()
                if (targetId != null) {
                    runCatching { webTvConfigStore.saveFor(targetId, legacyRaw) }
                }
                listOf(legacyRaw)
            }
            else -> emptyList()
        }
        val configs = rawList.mapNotNull { raw ->
            runCatching { com.tvbox.app.spider.WebTvConfig.parse(raw) }.getOrNull()?.takeIf { it.msg.isBlank() }
        }
        applyWebTvConfigs(configs, rawList, settings)
    }

    /**
     * 应用一组 webtv 配置：raw/辅助段写入存储，同时刷新全局解析组、嗅探规则、
     * jar 信任锚点/声明与 DoH；空列表表示清空全局副作用。
     */
    private fun applyWebTvConfigs(
        configs: List<com.tvbox.app.spider.WebTvConfig>,
        rawList: List<String>,
        settings: AppSettings,
    ) {
        // 用户 DoH 档位先同步：install 内部据此决定 FALLBACK / PREFER / OFF（system 档同时关闭 jar 侧 DoH）。
        com.tvbox.app.data.network.SubscriptionNetworkOverrides.setDohPreference(settings.dohMode)
        val merged = com.tvbox.app.spider.mergeWebTvConfigs(configs)
        if (merged == null) {
            webTvConfigStore.clearActive()
            com.tvbox.app.data.network.SubscriptionNetworkOverrides.clear()
            _state.update { it.copy(webTvDanmakuTemplate = "") }
            com.tvbox.app.spider.ParseRegistry.install(emptyList())
            com.tvbox.app.spider.WebRuleRegistry.install(emptyList())
            com.tvbox.app.spider.SpiderRuntime.clear()
            return
        }
        val rawForSave = if (configs.size == 1 && rawList.size == 1) {
            rawList[0]
        } else {
            com.tvbox.app.spider.WebTvConfig.json.encodeToString(merged)
        }
        webTvConfigStore.save(rawForSave)
        com.tvbox.app.data.network.SubscriptionNetworkOverrides.install(merged)
        _state.update { it.copy(webTvDanmakuTemplate = merged.danmaku) }
        com.tvbox.app.spider.SpiderRuntime.applyWebTvConfigs(
            configs = configs,
            importedBaseUrls = settings.customVideoApiLines.map { it.baseUrl },
        )
        com.tvbox.app.spider.ParseRegistry.install(
            com.tvbox.app.spider.parseWebParses(
                com.tvbox.app.data.network.SubscriptionNetworkOverrides.currentParses(),
            ),
        )
        com.tvbox.app.spider.WebRuleRegistry.install(
            com.tvbox.app.spider.parseWebRules(
                com.tvbox.app.data.network.SubscriptionNetworkOverrides.currentRules(),
            ),
        )
    }

    /** 订阅/合并模式变化后，若当前在直播页则按持久化选择重新加载频道。 */
    private fun refreshLiveAfterSourceChange() {
        if (_state.value.screen != TvScreen.Live) return
        applyLiveSourceConfig(_state.value.appSettings)
        refreshLive()
    }

    /** 搜索记录存储懒创建：JVM 单测无 Android Context 时不触发。 */
    private val searchHistory by lazy {
        searchHistoryStore ?: com.tvbox.app.data.SearchHistoryStore(appContext, ttlDays = _state.value.appSettings.searchHistoryTtlDays)
    }

    /** 进入房间时记住房间标识；站点/分类由调用方补齐，避免依赖易变的 UI 模型字段。 */
    fun rememberPlatformLiveMemory(roomId: String, site: String = "", categoryId: String = "") {
        runCatching { platformLiveMemory.save(site, categoryId, roomId) }
    }

    /** OTA 线路状态行（第 281–290 轮）：只含线路名与计数，不含完整 URL。 */
    fun cdnStatusRows(nowMs: Long = System.currentTimeMillis()): List<CdnStatusRow> =
        appUpdateRepository.cdnStatusRows(nowMs)

    private var startupTimeline = StartupTimeline()

    /** 启动阶段打点（第 281–290 轮）：只记录时间线，不改变任何启动任务顺序。 */
    fun recordStartupPhase(phase: StartupPhase, atMs: Long = System.currentTimeMillis()) {
        startupTimeline = startupTimeline.record(phase, atMs)
    }

    val startupTotalDurationMs: Long?
        get() = com.tvbox.app.domain.startupTotalMs(startupTimeline)

    val startupPhaseDurationsMs: Map<StartupPhase, Long>
        get() = startupTimeline.phaseDurations()

    private val platformLiveMemory by lazy {
        platformLiveMemoryStore ?: PlatformLiveMemoryStore(appContext)
    }

    private var homeJob: Job? = null
    private var categoriesJob: Job? = null
    private var doubanHotResolveJob: Job? = null
    /** 搜索触发信号：updateSearchQuery（输入中，防抖）与 submitSearch（显式提交，立即）共用。
     * 缓冲溢出丢弃最旧请求，保证最新查询词不被丢失（搜索只需最新词，无需排队）。 */
    private val searchRequests = MutableSharedFlow<SearchRequest>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private var searchPipelineJob: Job? = null
    private var searchHotWordsJob: Job? = null
    /** 「相关搜索」联想的在途任务：换词时取消旧请求，避免迟到联想覆盖新词。 */
    private var searchSuggestJob: Job? = null
    /** 搜索记录的串行写任务：连续增删时按提交顺序落盘，避免并发读改写。 */
    private var searchHistoryWriteJob: Job? = null
    /** 「相关内容」推荐的在途任务：进入搜索页时拉一次，失败静默隐藏。 */
    private var searchRelatedJob: Job? = null
    private var detailJob: Job? = null
    private var playbackPrefetchJob: Job? = null
    /** 最近一次详情请求（movieId 到 apiLineId），用于 detailMovie 尚未加载成功时的重试。 */
    private var lastDetailRequest: Pair<Int, String>? = null
    private var historyResumeJob: Job? = null
    private var liveJob: Job? = null
    private var platformLiveJob: Job? = null
    private var platformLiveResolveJob: Job? = null
    /** 播放器「下一间」位于已加载末尾且还有下一页：加载成功后自动切到新页第一间。 */
    private var platformLivePendingNextRoom = false
    private var platformLiveQuickJob: Job? = null
    private var allPlatformLiveSites: List<PlatformLiveSite> = emptyList()
    private val quickCategoryTreeCache = mutableMapOf<String, PlatformLiveCategoryTree>()

    /** 直播首页常用分类直达：平台 ID → 二级分类名称。 */
    private val quickCategoryTargets = listOf(
        "huya" to "一起看",
        "douyu" to "一起看",
    )
    private var platformLiveRecoveryInProgress = false
    // 线路浮层「测速」防重入：避免连点导致多轮并发测速互相覆盖。
    private var platformLiveLatencyMeasuring = false
    // 平台直播恢复节流：连续失败窗口内限制次数，避免虎牙 FLV 周期性关流造成无限轮换/重解析。
    private var platformLiveRecoveryWindowStartMs = 0L
    private var platformLiveRecoveryWindowAttempts = 0
    // 同一条候选线路的原地重连次数（缓冲卡死/被服务端正常关流时先用完再换线路）。
    private var platformLiveSameLineRetries = 0
    // 任务2/3 自适应退避：按失败原因差异化基线 + 指数递增 + 抖动，跨房间共用一个策略实例。
    private val platformLiveBackoff = RecoveryBackoff()
    // 当前这轮自动恢复中已失败的候选下标。键取「房间 + 候选列表」而非对象身份，
    // 这样 withActiveCandidate() 产生的副本不会把已试过的线路清空。
    private var platformLiveRotationKey: String? = null
    private val platformLiveTriedCandidates = mutableSetOf<Int>()
    // 用户手动切换候选线路失败后要回退到的原线路下标（#60 线路切换失败回原线路并提示）。
    // 仅在「手动切换后新线路因 Error 失败」这一场景生效；画面就绪或进入自动轮换后清除。
    private var platformLiveManualFallbackIndex: Int? = null
    // 详情页选集滚动位置记忆（影片 id + 线路 -> 首个可见项下标）。
    // 返回详情页时恢复用户上次滚动到的位置，而不是被"滚到选中集"逻辑拉回去。
    private val detailEpisodeScrollIndex = HashMap<String, Int>()

    // 电视直播：缓冲/卡死类失败在当前线路上的原地重连次数。
    private var liveStallRetries = 0
    /** 自动换线的退避状态；用户主动切线路 / 切频道时清零。 */
    private var autoSwitchThrottle = AutoSwitchThrottleState()
    // 电视直播：记录最近一次"所有线路均失败"的频道号，避免重复提示。
    private var lastExhaustedChannelNumber: Int? = null
    // 电视直播：最近一次已记入成功评分的域名（同一域名连续就绪不重复累加）。
    private var lastScoredDomain: String? = null
    // 线路级起播质量：本次选线/重连的发起时刻，用于估算起播耗时；null 表示尚未开始计时。
    private var liveLineStartAtMs: Long? = null
    // 电视直播：坏线路隔离，连续失败达阈值的线路跳过；起播成功即解除，快照跨重启沿用（3 天过期）。
    private val liveLineQuarantine = com.tvbox.app.domain.LiveLineQuarantine(
        store = com.tvbox.app.data.AndroidLiveLineQuarantineStore(appContext),
    )
    // 电视直播：换台预连接 / EPG 磁盘预渲染的任务句柄，重入时取消旧任务实现去抖。
    private var livePrewarmJob: Job? = null
    private var epgPreseedJob: Job? = null
    // 切换订阅后要恢复的分类名（新订阅没有该分类时回"全部"）。
    private var pendingLiveGroupRestore: String? = null
    /** 预约提醒「一键跳频道」的待落地目标：频道列表尚未加载时先记身份，加载成功后再定位。 */
    @Volatile
    private var pendingEpgReminderChannelKey: String? = null
    private val platformLiveFavoritesMutex = Mutex()
    private val historyWriteMutex = Mutex()
    private val liveFavoritesMutex = Mutex()
    private var epgJob: Job? = null
    private var liveLineTestJob: Job? = null
    /** 当前测速归属的频道/订阅身份；切台换源后旧协程的迟到结果一律作废。 */
    @Volatile
    private var liveLineTestIdentity: String? = null
    /** 测速代次：即使切回同名频道，上一轮协程的迟到回调也不能清掉新一轮的状态。 */
    @Volatile
    private var liveLineTestGeneration = 0L
    private var updateJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var updateInstallStateJob: Job? = null
    /** 用户取消更新时的底层清理任务：新下载开始前须等待其完成，避免取消与重启竞态。 */
    private var updateCancelJob: Job? = null
    /** 保存安装包的唯一在途任务：避免重复点击并行导出，取消时也能真正中止。 */
    private var updateApkExportJob: Job? = null
    private var settingsWriteJob: Job? = null

    /** 取消旧 Job 并启动新协程（ViewModel 侧常用的“最新请求覆盖”模式）。 */
    private fun relaunch(current: Job?, block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit): Job {
        current?.cancel()
        return viewModelScope.launch(block = block)
    }
    private var sourceTestJob: Job? = null
    private var detailSourceTestJob: Job? = null
    /** 视频源健康管理循环：应用运行期间按周期静默体检，开关关闭时循环空转。 */
    private var sourceHealthJob: Job? = null
    /** 最近一轮体检时间戳（跨会话持久化）：一天只跑一轮，防止反复请求把源封锁。 */
    private var lastSourceHealthCheckAtMs: Long = 0L
    /** T2-16：各视频源的探活冷却状态（避免把活源自己探死）。 */
    private val probeCooldownStates = mutableMapOf<String, com.tvbox.app.domain.ProbeCooldown.State>()
    private var detailAutoTestedKey: String? = null
    /** 各线路最近一次测速成功的时间戳（毫秒）：跨会话 TTL 内直接复用延迟，不再重复测速。 */
    private val speedTestedAtMs = mutableMapOf<String, Long>()
    private var remoteManageServer: RemoteManageServer? = null
    /** 电视端 DLNA/UPnP 接收端服务；仅电视形态且用户开启接收开关时启动。 */
    private var dlnaRendererServer: DlnaRendererServer? = null
    /** 远程网页里最近一次“获取分类”的视频源与其分类列表。 */
    private var remoteCategorySourceId: String = ""
    private var remoteCategoryNames: List<String> = emptyList()
    private val playbackAgent = PlaybackAgent()
    private var historyUpdateCheckJob: Job? = null
    private var lastHistoryUpdateCheckAtEpochMs: Long = 0L

    init {
        recordStartupPhase(StartupPhase.ApplicationInit)
        restorePendingUpdateDownload()
        val defaultApiLineId = repository.apiLines.firstOrNull()?.id.orEmpty()
        _state.update {
            it.copy(
                apiLines = repository.apiLines,
                allSourceLines = repository.allApiLines,
                selectedApiLineId = defaultApiLineId,
            )
        }
        loadPlatformLiveFavorites()
        loadLiveFavorites()
        observeVodDownloads()
        viewModelScope.launch(Dispatchers.IO) {
            val entries = followEntryStore.load()
            _state.update { it.copy(followEntries = entries.sortedByDescending { e -> e.updatedAtMs }) }
        }
        loadEpgReminders()
        startEpgReminderTicker()
        // S5-27：搜索改 flatMapLatest + debounce。快速切换查询词时，旧搜索流被 flatMapLatest
        // 取消，迟到回包不会覆盖新查询的结果（用户投诉「搜索很蠢 / 结果闪一下跳回无关内容」）。
        // 输入中的请求走 280ms 防抖（TV 遥控逐字符输入，280ms 不吃手感）；
        // 显式提交（回车/热词点击）跳过防抖立即执行。
        searchPipelineJob = viewModelScope.launch {
            searchRequests
                .debounce { request -> if (request.immediate) 0L else SEARCH_DEBOUNCE_MS }
                // 去重只应吞「输入过程中的重复自动搜索」；显式提交（immediate：回车/搜索
                // 按钮/热词点击/搜索页重试）必须原样放行。否则重复点同一热词或再按一次
                // 搜索按钮会被去重吞掉——submitSearch 已经清空结果并置 searchLoading=true，
                // flatMapLatest 不重启，页面将永远卡在加载态（按钮同时被 loading 灰掉）。
                .distinctUntilChanged { old, new -> old.query == new.query && !new.immediate }
                .flatMapLatest { request ->
                    val query = request.query
                    if (query.isBlank()) {
                        flowOf(null)
                    } else {
                        _state.update { it.copy(searchLoading = true, searchError = null) }
                        buildSearchFlow(
                            query = query,
                            selectedApiLineId = _state.value.selectedApiLineId,
                            expandInitials = searchKeywordExpander::expandInitials,
                            suggestionCount = _state.value.appSettings.searchSuggestionCount,
                            // 聚合搜索：同时覆盖所有「启用订阅」的源 + 无归属的独立自定义源，
                            // 而不只是当前生效订阅白名单（repository.apiLines），结果跨源去重合并。
                            search = { apiLineId, page, keyword ->
                                repository.searchProgressively(
                                    apiLineId,
                                    page,
                                    keyword,
                                    aggregateSearchSourceLines(_state.value.appSettings),
                                )
                            },
                        )
                            .onCompletion { cause ->
                                // 正常跑完（所有源已返回/无源）才复位 loading；
                                // 取消（新查询接管）由新查询自己置位，避免旧流复位误闪 loading。
                                // PD-3：这里不清 searchError——错误由 collect 分支按最终快照写入，
                                // 流结束时清空会吞掉最后一次发射携带的错误态。
                                if (cause == null) {
                                    _state.update { it.copy(searchLoading = false) }
                                }
                            }
                            .map<SearchEmission, SearchEmission?> { emission ->
                                // 借鉴 webhtv 站点健康排序的展示思想（轻量版）：写回 UI 前按相关度稳定排序，
                                // 让标题最相关、刚看过的结果排在前面。扁平结果用于 TV，
                                // 每源分组各自排序用于手机端的按源展示。源健康度留作后续学习闭环的钩子。
                                // v1.0.67：只取最近 20 条作为「最近观看」加权，避免全部历史都算“最近”。
                                // v1.0.68：先做相关度过滤（剔除标题零命中的模糊召回，借鉴 webhtv
                                // 精准命中优先；全不命中时原样返回保召回），再排序。
                                // v1.0.91：filterAndRank 把「过滤 + 排序」合成一次遍历，标题档位每条
                                // 只算一遍，避免低端盒子上每回源都做两轮字符串归一化。
                                val recentKeys = SearchRelevanceRanker.watchKeys(
                                    _state.value.historyItems.take(20),
                                )
                                emission.copy(
                                    results = SearchRelevanceRanker.filterAndRank(
                                        query,
                                        emission.results,
                                        recentKeys,
                                    ),
                                    resultsBySource = emission.resultsBySource.mapValues { (_, list) ->
                                        SearchRelevanceRanker.filterAndRank(query, list, recentKeys)
                                    },
                                )
                            }
                            // 低端盒子优化：去重、相关度排序都在 Default 线程池完成，
                            // 主线程只保留最终 _state 写回与 Compose 绘制，避免逐源回包时
                            // 连续做 O(N log N) 字符串比较导致输入/焦点动画掉帧。
                            // flowOn 只影响上游（冷搜索流 + map），collect 仍运行在 viewModelScope 主线程。
                            .flowOn(Dispatchers.Default)
                    }
                }
                .collect { emission ->
                    if (emission == null) {
                        resetSearchResultsState()
                    } else {
                        _state.update {
                            it.copy(
                                searchResults = emission.results,
                                searchResultsBySource = emission.resultsBySource,
                                searchCompletedSources = emission.completedSources,
                                searchTotalSources = emission.totalSources,
                                // PD-3：按快照失败数写错误态——全部失败进错误页，
                                // 部分失败给横幅提示且仍展示其余来源结果。
                                searchError = searchErrorForEmission(emission),
                                searchEffectiveKeyword = emission.effectiveKeyword,
                            )
                        }
                    }
                }
        }
        // 切台/换源后当前频道身份改变：统一终止在途测速，避免旧协程继续占用网络或写回旧结果。
        // 只切线路（lineIndex）不改变身份，用户主动发起的测速不会被误取消。
        viewModelScope.launch {
            var lastIdentity = currentLiveLineTestIdentity(_state.value)
            _state.collect { current ->
                val identity = currentLiveLineTestIdentity(current)
                if (identity != lastIdentity) {
                    lastIdentity = identity
                    if (liveLineTestJob != null) cancelLiveChannelLineTest()
                }
            }
        }
        viewModelScope.launch {
            val settings = runCatching { appSettingsRepository.getSettings() }
                .getOrDefault(AppSettings())
            applySourceSettings(settings)
            // 进程重启后 SpiderRuntime 的 jar 信任锚点是空的：按当前生效订阅（合并模式为全部启用订阅）
            // 重放 webtv 辅助配置与已导入源的 jar 锚点，否则爬虫源会在 JarLoader 的信任检查处被拒。
            runCatching { applyActiveWebTvConfigs(settings) }
            // S5-29：ANR 保守模式下把搜索/详情源并发上限压到策略档位（6→3）；
            // 用户设置值更低时以用户值为准，取 min 即可，不写回设置（降级不落盘）。
            repository.setMaxParallelSourceRequests(
                minOf(
                    settings.maxParallelSourceRequests,
                    com.tvbox.app.domain.AnrConservativePolicy.searchParallelism(
                        com.tvbox.app.crash.AnrWatchdog.isConservativeMode,
                    ),
                ),
            )
            // #94 启动时把已保存的单源超时推给仓库，搜索/详情立即按该预算执行。
            repository.setPerSourceTimeoutMs(settings.perSourceTimeoutMs)
            repository.setSourceCircuitBreakerEnabled(settings.sourceCircuitBreakerEnabled)
            // 自定义 UA：视频接口请求、订阅拉取与直播播放兜底共用同一口径。
            com.tvbox.app.data.network.GlobalUserAgent.value = UserAgentSetting.resolve(settings.customUserAgent)
            // 订阅拉取要区分「用户显式配置」与「内置默认」：未配置时不发 UA，交给 OkHttp 自带 okhttp/x。
            com.tvbox.app.data.network.GlobalUserAgent.configured = UserAgentSetting.sanitize(settings.customUserAgent)
            // 播放作用域 UA：点播播放器请求/封面兜底按「播放请求 UA」设置生效（unified 时回退全局）。
            com.tvbox.app.data.network.GlobalUserAgent.playbackValue =
                com.tvbox.app.domain.UaScope.resolve("playback", settings)
            // 网盘账号：设置加载即推给全局持有点，播放网盘直链注入鉴权头。
            com.tvbox.app.domain.GlobalNetdiskAccounts.value = settings.netdiskAccounts
            // 夸父盘等网盘 spider 从默认 SharedPreferences 读 quarkCookie，登录态同步过去。
            com.tvbox.app.domain.NetdiskAuth.syncJarPrefs(settings.netdiskAccounts)
            applyLiveSourceConfig(settings)
            val availableApiLines = orderApiLines(repository.apiLines, settings.sourceOrder)
            val allApiLines = allApiLinesFor(settings)
            val selectedApiLineId = settings.homeApiLineId
                .takeIf { apiLineId -> availableApiLines.any { it.id == apiLineId } }
                ?: defaultApiLineId
            val normalizedSettings = settings.copy(homeApiLineId = selectedApiLineId)
            val playbackHealth = runCatching { playbackHealthRepository.getSnapshot() }
                .getOrDefault(PlaybackHealthSnapshot())
            // 跨会话复用测速结果：只保留 TTL 内成功过的线路，过期线路清掉等下轮重测。
            val persistedLatencies = runCatching { appSettingsRepository.getSpeedLatencies() }
                .getOrDefault(emptyMap())
            val persistedLatencyTimes = runCatching { appSettingsRepository.getSpeedLatencyTimes() }
                .getOrDefault(emptyMap())
            lastSourceHealthCheckAtMs = runCatching { appSettingsRepository.getLastSourceHealthCheckAtMs() }
                .getOrDefault(0L)
            val restoreNowMs = System.currentTimeMillis()
            speedTestedAtMs.clear()
            speedTestedAtMs.putAll(persistedLatencyTimes.filterValues { restoreNowMs - it < SPEED_LATENCY_TTL_MS })
            val speedLatencies = persistedLatencies.filterKeys { it in speedTestedAtMs }
            _state.update {
                it.copy(
                    apiLines = availableApiLines,
                    allSourceLines = allApiLines,
                    selectedApiLineId = selectedApiLineId,
                    appSettings = normalizedSettings,
                    playerSpeed = normalizedSettings.playerSpeed,
                    effectiveDeviceMode = normalizedSettings.effectiveMode(appContext),
                    playbackHealth = playbackHealth,
                    source = SourceManagerUiState(latencies = speedLatencies),
                )
            }
            PlayerLog.enabled = normalizedSettings.playerLogEnabled
            syncDlnaRenderer()
            loadHistory()
            refreshHome()
            // 首屏必需项完成后，把 OTA 检查与直播 EPG 延后到首帧后 / idle，
            // 避免与首页取数竞争协程与网络；分级策略由 domain 纯函数定义并可单测。
            launchDeferredStartupTasks(normalizedSettings.checkUpdatesOnStartup)
            // 视频源健康管理：默认开启，启动后静默周期测速并自动排序。
            startSourceHealthMonitor()
            // 打开 App 自动后台刷新全部订阅源（点播源 + 订阅内声明的直播源 URL）。
            startAutoRefreshSources(normalizedSettings.autoRefreshSourcesEnabled)
        }
    }

    /**
     * 启动后自动后台刷新订阅源：非合并模式只刷新当前订阅；合并模式刷新所有启用订阅。
     * 串行执行（[importSourceConfigInternal] 的 importing 标志是单次互斥的），延后到首屏之后
     * 避开取数高峰；某个订阅失败只跳过自身，不中断其余订阅，也不阻塞启动流程。
     */
    private fun startAutoRefreshSources(enabled: Boolean) {
        viewModelScope.launch {
            if (!enabled) return@launch
            delay(startupDeferralMs(StartupTask.LiveEpg))
            val settings = _state.value.appSettings
            val entries = if (settings.mergeMultiSourceEnabled) {
                settings.subscriptionSources.filter { it.enabled && it.url.isNotBlank() }
            } else {
                val active = settings.subscriptionSources.firstOrNull {
                    it.id == settings.activeSubscriptionId && it.url.isNotBlank()
                }
                listOfNotNull(active ?: settings.subscriptionSources.firstOrNull { it.enabled && it.url.isNotBlank() })
            }
            val activeId = settings.activeSubscriptionId
            for (entry in entries) {
                try {
                    importSourceConfigInternal(
                        entry.url,
                        activate = activeId.isBlank() || entry.id == activeId,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // 单条订阅失败不中断后续订阅。
                }
            }
        }
    }

    /** 非首屏必需的启动任务：各自独立协程，失败或超时都不会拖住首页。 */
    private fun launchDeferredStartupTasks(checkUpdatesOnStartup: Boolean) {
        viewModelScope.launch {
            delay(startupDeferralMs(StartupTask.LiveEpg))
            loadLiveEpg()
        }
        if (checkUpdatesOnStartup) {
            viewModelScope.launch {
                delay(startupDeferralMs(StartupTask.OtaCheck))
                checkForAppUpdate()
            }
        }
    }

    fun refreshHome(forceRefresh: Boolean = false) {
        cancelDoubanHotResolve()
        loadCategoriesOnly()
        _state.update { state ->
            if (state.homeFeedMode == HomeFeedMode.DoubanHot) {
                state.copy(doubanHotFallbackActive = false, homeNotice = null)
            } else {
                state
            }
        }
        loadHomePage(reset = true, forceRefresh = forceRefresh)
    }

    fun selectDoubanHot() {
        val current = _state.value
        if (current.isShowingDoubanHot && current.doubanHotMovies.isNotEmpty()) return
        cancelDoubanHotResolve()
        _state.update {
            it.copy(
                homeFeedMode = HomeFeedMode.DoubanHot,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                movies = emptyList(),
                doubanHotMovies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
            )
        }
        loadHomePage(reset = true)
    }

    fun selectParentCategory(parentCategoryId: Int) {
        val current = _state.value
        if (current.selectedParentCategoryId == parentCategoryId && current.selectedCategoryId == null) return
        cancelDoubanHotResolve()
        _state.update {
            it.copy(
                homeFeedMode = HomeFeedMode.Catalog,
                selectedParentCategoryId = parentCategoryId,
                selectedCategoryId = null,
                movies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
            )
        }
        loadHomePage(reset = true)
    }

    fun selectChildCategory(categoryId: Int) {
        val current = _state.value
        if (current.selectedCategoryId == categoryId) return
        cancelDoubanHotResolve()
        val parentCategoryId = current.categories
            .firstOrNull { it.id == categoryId }
            ?.parentId
            ?.takeIf { it > 0 }
            ?: current.selectedParentCategoryId
        _state.update {
            it.copy(
                homeFeedMode = HomeFeedMode.Catalog,
                selectedParentCategoryId = parentCategoryId,
                selectedCategoryId = categoryId,
                categoryFilterSelections = emptyMap(),
                movies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
            )
        }
        loadHomePage(reset = true)
    }

    /**
     * 选择一个筛选值（同组再点已选值 = 取消该组）。选中后立即重拉当前分类第 1 页，
     * extend 随 getMovies 透传给 spider/普通源。
     */
    fun selectCategoryFilter(groupKey: String, value: String?) {
        val current = _state.value
        if (current.selectedCategoryId == null) return
        val selections = current.categoryFilterSelections.toMutableMap()
        if (value.isNullOrBlank()) selections.remove(groupKey) else selections[groupKey] = value
        if (selections == current.categoryFilterSelections) return
        _state.update { it.copy(categoryFilterSelections = selections, movies = emptyList(), page = 1, pageCount = 1, total = 0) }
        launchCatalogHomePage(reset = true)
    }

    fun updateHomeApiLine(apiLineId: String) {
        if (_state.value.apiLines.none { it.id == apiLineId }) return
        if (_state.value.selectedApiLineId == apiLineId) return
        // 切源后旧的热播解析结果归属旧源，不能继续跳详情。
        cancelDoubanHotResolve()
        val settings = _state.value.appSettings.copy(homeApiLineId = apiLineId)
        saveSettings(settings)
        _state.update {
            it.copy(
                appSettings = settings,
                selectedApiLineId = apiLineId,
                // 切源必须离开豆瓣热播：热播是跨源的豆瓣榜单，留在该模式会让用户
                // 选了新源却仍看到同一份豆瓣片单（源名与内容不一致）。
                homeFeedMode = HomeFeedMode.Catalog,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                categoryFilterSelections = emptyMap(),
                categories = emptyList(),
                movies = emptyList(),
                doubanHotMovies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
                homeError = null,
            )
        }
        refreshHome()
    }

    /** 首页分页防抖：防止快速滑动触发多次请求。 */
    private var lastLoadNextPageMs = 0L

    /** 触底加载失败后暂停自动重试：记录失败页与失败时间，避免失败时每 800ms 无限重发。 */
    private var loadMoreRetryPage = -1
    private var loadMoreRetryAtMs = 0L

    fun loadNextPage() {
        val current = _state.value
        // 与 UI 的触底 effect 双重保护：加载中/已到末页时不再发起重复请求。
        if (!current.canLoadMore || current.loadingMore) return
        val nextPage = current.page + 1
        val now = System.currentTimeMillis()
        if (loadMoreRetryPage == nextPage && now - loadMoreRetryAtMs < HOME_LOAD_MORE_RETRY_COOLDOWN_MS) return
        if (now - lastLoadNextPageMs < 800L) return
        lastLoadNextPageMs = now
        loadHomePage(reset = false, forceRefresh = current.homeNotice != null)
    }

    private fun cancelDetailLoads() {
        historyResumeJob?.cancel()
        detailJob?.cancel()
        detailSourceTestJob?.cancel()
    }

    /**
     * 进入子页：把当前页的返回目标压栈，并把当前页记为新的返回目标。
     * 用栈而不是单字段，避免「设置 → 视频接口管理 → 返回设置 → 返回」时
     * 返回目标被覆盖成设置页自身而卡住。
     */
    private fun TvBoxUiState.navigateTo(
        target: TvScreen,
        fallbackReturn: TvScreen = TvScreen.Home,
    ): TvBoxUiState {
        if (screen == target) return copy(navigationReturnScreen = fallbackReturn)
        val (newReturn, newStack) = pushNavigationReturn(screen, navigationReturnScreen, navigationReturnStack)
        return copy(
            screen = target,
            navigationReturnScreen = newReturn,
            navigationReturnStack = newStack,
        )
    }

    /** 返回上一页：弹栈恢复返回目标；目标异常（等于当前页）时回退到 [fallbackReturn]。 */
    private fun TvBoxUiState.backToNavigationReturn(
        fallbackReturn: TvScreen = TvScreen.Home,
    ): TvBoxUiState {
        val target = navigationReturnScreen.takeIf { it != screen } ?: fallbackReturn
        val (restoredReturn, newStack) = popNavigationReturn(navigationReturnStack, fallbackReturn)
        return copy(
            screen = target,
            navigationReturnScreen = restoredReturn,
            navigationReturnStack = newStack,
        )
    }

    fun openHome() {
        // 热播解析是「点卡片后异步搜片再跳详情」，用户已主动回首页时不能再被带回详情页。
        cancelDoubanHotResolve()
        cancelDetailLoads()
        _state.update {
            it.copy(
                screen = TvScreen.Home,
                detailReturnScreen = TvScreen.Home,
                navigationReturnScreen = TvScreen.Home,
                navigationReturnStack = emptyList(),
                downloadsFromDetail = false,
                downloadReturnMovie = null,
                downloadReturnSourceIndex = 0,
                downloadReturnEpisodeIndex = 0,
                platformLive = it.platformLive.copy(
                destination = PlatformLiveDestination.Sites,
                stream = null),
            )
        }
    }

    fun openSearch() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.Search).copy(searchError = null)
        }
        loadSearchHotWords()
        loadSearchHistory()
        loadSearchRelatedContent()
    }

    /**
     * 「相关内容」推荐：复用首页的豆瓣热播仓库（带缓存，30 分钟内不重复请求）。
     * 失败或为空时整个区块隐藏，搜索主流程不受影响。
     */
    private fun loadSearchRelatedContent(forceRefresh: Boolean = false) {
        if (!forceRefresh && _state.value.searchRelatedContent.isNotEmpty()) return
        searchRelatedJob = relaunch(searchRelatedJob) {
            val items = try {
                doubanHotRepository.getRecentHot(
                    page = 1,
                    forceRefresh = forceRefresh,
                    pageSize = SEARCH_RELATED_CONTENT_LIMIT,
                ).items
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                emptyList()
            }
            _state.update {
                it.copy(searchRelatedContent = items.take(SEARCH_RELATED_CONTENT_LIMIT))
            }
        }
    }

    /** 进入搜索页时读取持久化的搜索记录。 */
    private fun loadSearchHistory() {
        viewModelScope.launch {
            val items = runCatching { searchHistory.load() }.getOrDefault(emptyList())
            _state.update { it.copy(searchHistory = items) }
        }
    }

    /** 提交搜索后记录关键词（去重、最新在前）。 */
    private fun recordSearchHistory(keyword: String) {
        val target = keyword.trim()
        if (target.isEmpty()) return
        _state.update { current ->
            if (current.appSettings.guestModeActive) {
                current
            } else {
                val updated = (listOf(target) + current.searchHistory.filterNot { it == target })
                    .take(com.tvbox.app.data.SearchHistoryStore.MAX_SEARCH_HISTORY_ITEMS)
                current.copy(searchHistory = updated)
            }
        }
        enqueueSearchHistoryWrite { searchHistory.add(target) }
    }

    /**
     * 删除单条搜索记录。
     *
     * v1.0.87：先改内存状态再落盘，并串行化写操作。
     * 旧实现在回调里 `searchHistory.remove()` + `loadSearchHistory()` 两次读盘，
     * 连续点 ✕ 会并发起 N 个协程、各自读一遍 SharedPreferences JSON，
     * 低端盒子上表现为「点删除卡住」（v1.0.86 用户反馈近期搜索卡死）。
     * 现在列表立即消失、写盘在单一串行任务里合并执行，读盘只在进入页面时发生一次。
     */
    fun removeSearchHistory(keyword: String) {
        val target = keyword.trim()
        if (target.isEmpty()) return
        _state.update { current ->
            current.copy(searchHistory = current.searchHistory.filterNot { it == target })
        }
        enqueueSearchHistoryWrite { searchHistory.remove(target) }
    }

    /** 清空全部搜索记录。 */
    fun clearSearchHistory() {
        _state.update { it.copy(searchHistory = emptyList()) }
        enqueueSearchHistoryWrite { searchHistory.clear() }
    }

    /**
     * 搜索记录的串行写队列：所有增删改共用一条串行链，
     * 避免连续点击时多个协程同时读改写 SharedPreferences 造成相互覆盖，
     * 也避免 UI 线程被一串并发的 JSON 解析拖住。
     */
    private fun enqueueSearchHistoryWrite(block: suspend () -> Unit) {
        val previous = searchHistoryWriteJob
        searchHistoryWriteJob = viewModelScope.launch {
            previous?.join()
            runCatching { block() }
        }
    }

    fun refreshSearchHotWords() {
        loadSearchHotWords(forceRefresh = true)
    }

    private fun loadSearchHotWords(forceRefresh: Boolean = false) {
        // 「换一批」必须取消旧请求并重新发起，而不是因为旧任务在途就被静默丢弃。
        searchHotWordsJob = relaunch(searchHotWordsJob) {
            _state.update { it.copy(searchHotWordsLoading = true) }
            val words = try {
                searchHotWordRepository.getHotWords(
                    forceRefresh = forceRefresh,
                    limit = _state.value.appSettings.hotWordCount,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                emptyList()
            }
            _state.update {
                it.copy(
                    searchHotWords = words.ifEmpty { it.searchHotWords },
                    searchHotWordsLoading = false,
                )
            }
        }
    }

    fun openLive() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.Live).copy(live = it.live.copy(error = null))
        }
        // 任务5 订阅每次从远程拉取最新内容：不再以「已有频道」为条件跳过刷新。
        // 仓库 getChannels() 每次都是全新 HTTP 拉取；这里无论是否有缓存都触发一次刷新，
        // 保证订阅地址每次进入都拿到最新内容。已加载的频道在刷新期间保持展示（不闪空），
        // 拉取成功后由 loadLiveChannels 内部按原频道/分类恢复位置。
        loadLiveChannels()
    }

    fun openPlatformLive() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.PlatformLive).copy(
                platformLive = it.platformLive.copy(
                    destination = PlatformLiveDestination.Sites,
                    error = null,
                    stream = null,
                ),
            )
        }
        if (_state.value.platformLive.sites.isEmpty()) {
            loadPlatformLiveSites()
        }
    }

    fun openSettings() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.Settings).copy(update = it.update.copy(error = null))
        }
        refreshPlaybackHealth()
    }

    /**
     * T3-21：当前内存档位。健康页的 tier 计数仍由 TvBoxApplication 独立维护，
     * 这里只读同一份值用于收紧海报/预取/EPG 消费，不改动健康页现有逻辑。
     */
    private fun currentMemoryTier(): com.tvbox.app.domain.MemoryGovernor.Tier =
        (appContext as? com.tvbox.app.TvBoxApplication)?.memoryTier
            ?: com.tvbox.app.domain.MemoryGovernor.Tier.RICH

    /** T3-21：首页触底自动预取的页数预算；CRITICAL 档为 0，关闭自动预取（手动加载仍可用）。 */
    fun autoPrefetchPages(): Int = com.tvbox.app.domain.MemoryGovernor.effectivePrefetchPages(
        requested = 2,
        tier = currentMemoryTier(),
    )

    /** T3-24：记录一次菜单键按下，达到阈值时触发健康面板展示。 */
    fun recordMenuPress() {
        val current = _state.value
        val nextCount = current.menuPressCount + 1
        GlobalPlayState.menuPressCount = nextCount
        // T3-23：菜单连按也是异常出口之一，记录进 64 帧面包屑便于事后定位。
        GlobalPlayState.breadcrumb.record(
            System.currentTimeMillis(),
            "menuPress",
            "count=$nextCount",
        )
        if (nextCount >= com.tvbox.app.domain.HealthPageMetrics.MENU_PRESSES_TO_OPEN) {
            // 重置计数器并生成快照
            GlobalPlayState.menuPressCount = 0
            val app = (appContext as? com.tvbox.app.TvBoxApplication)
            val snapshot = com.tvbox.app.domain.HealthSnapshot(
                longFrames = app?.frameTracker?.collectAndReset()?.coerceAtLeast(0) ?: 0,
                throttled = app?.throttleCount ?: 0,
                tier = app?.memoryTier ?: com.tvbox.app.domain.MemoryGovernor.Tier.RICH,
            )
            _state.update { it.copy(menuPressCount = 0, showHealthPanel = true, healthSnapshot = snapshot) }
        } else {
            _state.update { it.copy(menuPressCount = nextCount) }
        }
    }

    /** T3-24：消费健康面板展示信号（UI 显示后调用以清除）。 */
    fun dismissHealthPanel() {
        _state.update { it.copy(showHealthPanel = false) }
    }

    fun openSourceManager() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.SourceManager)
        }
    }

    fun openLiveSourceManager() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.LiveSourceManager, fallbackReturn = TvScreen.Settings)
                .copy(live = it.live.copy(channels = emptyList(), error = null))
        }
        viewModelScope.launch {
            runCatching { platformLiveRepository.getSites() }
                .onSuccess { sites ->
                    allPlatformLiveSites = sites
                    _state.update { it.copy(platformLive = it.platformLive.copy(allSites = sites)) }
                }
        }
    }

    fun openVideoSourceManager() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.VideoSourceManager, fallbackReturn = TvScreen.Settings)
        }
    }

    fun refreshLive() {
        loadLiveChannels()
    }

    fun refreshPlatformLive() {
        when (_state.value.platformLive.destination) {
            PlatformLiveDestination.Sites -> loadPlatformLiveSites()
            PlatformLiveDestination.Favorites -> loadPlatformLiveFavorites()
            PlatformLiveDestination.ParentCategories -> _state.value.platformLive.selectedSite?.let(::loadPlatformLiveCategories)
            PlatformLiveDestination.Categories -> _state.value.platformLive.selectedSite?.let(::loadPlatformLiveCategories)
            PlatformLiveDestination.Rooms -> _state.value.platformLive.selectedCategory?.let {
                loadPlatformLiveRooms(it, reset = true)
            }
            PlatformLiveDestination.Player -> resolvePlatformLiveRoom(forceRefresh = true)
        }
    }

    fun checkForAppUpdate(showError: Boolean = false) {
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _state.update { it.copy(update = it.update.copy(checking = true, error = null)) }
            runCatching {
                appUpdateRepository.checkForUpdate(
                    currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
                    updateChannel = _state.value.appSettings.updateChannel,
                )
            }
                .onSuccess { update ->
                    _state.update {
                        if (update == null) {
                            it.copy(update = it.update.copy(checking = false))
                        } else if (it.update.downloading || it.update.downloadedApkPath != null) {
                            it.copy(update = it.update.copy(checking = false))
                        } else {
                            it.copy(
                                update = it.update.copy(
                                    availableUpdate = update,
                                    dialogVisible = true,
                                    checking = false,
                                    downloading = false,
                                    downloadProgress = null,
                                    downloadedApkPath = null,
                                    error = null,
                                    cardDismissed = false,
                                ),
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            update = it.update.copy(
                                checking = false,
                                dialogVisible = showError && it.update.availableUpdate != null,
                                error = if (showError) error.userMessage() else null,
                            ),
                        )
                    }
                }
        }
    }

    fun dismissUpdateDialog() {
        if (_state.value.update.availableUpdate?.force == true) return
        _state.update { it.copy(update = it.update.copy(dialogVisible = false, error = null)) }
    }

    /**
     * 用户主动取消更新下载：终止底层下载 Job、清理系统/服务侧任务并隐藏悬浮卡片。
     * 与 [startUpdateDownload] 的静默换 Job 不同，这里是显式用户取消，卡片不保留。
     */
    fun cancelUpdateDownload() {
        val job = updateDownloadJob
        updateDownloadJob = null
        job?.cancel()
        _state.update {
            it.copy(update = it.update.copy(
                downloading = false, downloadProgress = null,
                autoInstallPath = null, awaitingInstallPermission = false,
                error = null, cardDismissed = true,
            ))
        }
        // 底层清理（删持久任务/系统下载/前台服务）纳入可等待的取消任务，
        // 使 startUpdateDownload 能 join 它，避免「取消后立即重下」与之竞态。
        updateCancelJob = viewModelScope.launch { runCatching { appUpdateRepository.cancelDownload() } }
    }

    /** 关闭下载悬浮卡片（失败/提示态），不终止底层任务；返回键在卡片可见时也走这里。 */
    fun dismissUpdateCard() {
        _state.update { it.copy(update = it.update.copy(cardDismissed = true)) }
    }

    fun startUpdateDownload() {
        val update = _state.value.update.availableUpdate ?: return
        if (_state.value.update.downloading) return
        updateDownloadJob?.cancel()
        _state.update {
            it.copy(update = it.update.copy(
                dialogVisible = false, downloading = true,
                downloadProgress = 0, downloadedApkPath = null,
                autoInstallPath = null, awaitingInstallPermission = false, error = null,
                exporting = false, exportMessage = null, cardDismissed = false,
            ))
        }
        updateDownloadJob = viewModelScope.launch {
            try {
                // 若刚取消过下载，先等底层清理（删持久任务/系统任务）完成，
                // 避免新下载与尚未落地的取消清理竞态（如旧任务残留覆盖新任务）。
                updateCancelJob?.join()
                updateInstallStateJob?.join()
                val apkFile = appUpdateRepository.downloadUpdate(update) { progress ->
                    _state.update { s -> s.copy(update = s.update.copy(downloadProgress = progress.takeIf { value -> value >= 0 })) }
                }
                val autoInstall = appUpdateRepository.shouldAutoInstall(apkFile.absolutePath)
                val awaitingPermission = appUpdateRepository.isAwaitingInstallPermission(apkFile.absolutePath)
                _state.update {
                    it.copy(update = it.update.copy(
                        downloading = false, downloadProgress = 100,
                        downloadedApkPath = apkFile.absolutePath,
                        awaitingInstallPermission = awaitingPermission,
                        autoInstallPath = apkFile.absolutePath.takeIf { autoInstall }, error = null,
                    ))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(update = it.update.copy(
                        downloading = false, downloadProgress = null,
                        downloadedApkPath = null, autoInstallPath = null,
                        awaitingInstallPermission = false, error = error.userMessage(),
                    ))
                }
            }
        }
    }

    private fun restorePendingUpdateDownload() {
        viewModelScope.launch {
            // 用户已取消/关闭下载卡片时，不因 ViewModel 重建而复活下载；
            // 否则「取消后立刻杀进程再启动」会让已取消的任务重新开始。
            if (_state.value.update.cardDismissed) return@launch
            val pending = runCatching { appUpdateRepository.pendingDownload() }.getOrNull() ?: return@launch
            if (_state.value.update.downloading) return@launch
            _state.update { it.copy(update = it.update.copy(availableUpdate = pending, dialogVisible = false)) }
            startUpdateDownload()
        }
    }

    fun markUpdateInstallPrompted(apkPath: String) {
        _state.update { it.copy(update = it.update.copy(autoInstallPath = null, dialogVisible = false, awaitingInstallPermission = false, error = null)) }
        persistUpdateInstallState { appUpdateRepository.markInstallPrompted(apkPath) }
    }

    fun beginUpdateInstallAttempt(apkPath: String): Boolean {
        if (_state.value.update.downloadedApkPath != apkPath || _state.value.update.exporting) return false
        // Consume only the UI event, not the persistent successful-launch marker.
        _state.update { it.copy(update = it.update.copy(autoInstallPath = null, dialogVisible = false, awaitingInstallPermission = false, error = null)) }
        return true
    }

    fun awaitUpdateInstallPermission(apkPath: String, message: String? = null) {
        if (_state.value.update.downloadedApkPath != apkPath) return
        _state.update { it.copy(update = it.update.copy(autoInstallPath = null, awaitingInstallPermission = true, error = message)) }
        persistUpdateInstallState { appUpdateRepository.setAwaitingInstallPermission(apkPath, true) }
    }

    fun resumeUpdateInstallAfterPermission(apkPath: String) {
        _state.update {
            if (it.update.downloadedApkPath == apkPath && it.update.awaitingInstallPermission)
                it.copy(update = it.update.copy(autoInstallPath = apkPath, error = null)) else it
        }
    }

    fun reportUpdateInstallFailure(apkPath: String, message: String, fileMissing: Boolean = false) {
        // #321：安装失败统一走错误文案映射，签名冲突 / 空间不足给出具体可行动提示。
        val friendlyMessage = otaFailureReason(message) ?: message
        _state.update {
            it.copy(update = it.update.copy(
                autoInstallPath = null, awaitingInstallPermission = false,
                downloadedApkPath = if (fileMissing) null else it.update.downloadedApkPath, error = friendlyMessage,
            ))
        }
        persistUpdateInstallState {
            if (fileMissing) appUpdateRepository.forgetDownload(apkPath)
            else appUpdateRepository.setAwaitingInstallPermission(apkPath, false)
        }
    }

    fun beginUpdateApkExport(apkPath: String): Boolean {
        if (_state.value.update.downloadedApkPath != apkPath || _state.value.update.exporting) return false
        _state.update { it.copy(update = it.update.copy(autoInstallPath = null, awaitingInstallPermission = false, exporting = true, exportMessage = null, error = null)) }
        persistUpdateInstallState { appUpdateRepository.chooseManualInstall(apkPath) }
        return true
    }

    fun cancelUpdateApkExport(message: String = "已取消保存，安装包仍保留") {
        val update = _state.value.update
        updateApkExportJob?.cancel()
        updateApkExportJob = null
        _state.update { it.copy(update = it.update.copy(exporting = false, exportMessage = message)) }
        val apkPath = update.downloadedApkPath
        // 仅撤销本次导出写入的“仅手动安装”标记：用户只是放弃保存，不改变后续自动安装行为。
        // 已成功保存时 exporting 为 false，迟到的取消回调不会误清标记。
        if (update.exporting && apkPath != null) {
            persistUpdateInstallState { appUpdateRepository.clearManualInstall(apkPath) }
        }
    }

    fun saveUpdateApk(apkPath: String, destination: android.net.Uri?) {
        // 重复点击或上一次导出尚在途时直接忽略，避免多个协程并行写文件、后结束的失败提示覆盖成功提示。
        if (_state.value.update.exporting) return
        _state.update { it.copy(update = it.update.copy(exporting = true, exportMessage = null)) }
        updateApkExportJob?.cancel()
        updateApkExportJob = viewModelScope.launch {
            try {
                updateInstallStateJob?.join()
                val location = appUpdateRepository.exportUpdateApk(apkPath, destination)
                // 取消/换包后的迟到结果不得覆盖当前 UI 状态。
                if (!_state.value.update.exporting || _state.value.update.downloadedApkPath != apkPath) return@launch
                _state.update { it.copy(update = it.update.copy(exporting = false, exportMessage = "已保存：$location。请通过文件管理器打开安装")) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!_state.value.update.exporting) return@launch
                TLog.w("TVBoxUpdate", error) { "Unable to export update APK" }
                _state.update { it.copy(update = it.update.copy(exporting = false, exportMessage = "保存失败：${error.userMessage()}")) }
            }
        }
    }

    private fun persistUpdateInstallState(write: suspend () -> Unit) {
        val previous = updateInstallStateJob
        updateInstallStateJob = viewModelScope.launch {
            previous?.join()
            try { write() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { TLog.w("TVBoxUpdate", error) { "Unable to persist install state" } }
        }
    }

    fun openHistory() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.History)
        }
        loadHistory(triggerUpdateCheck = true)
    }

    fun openFavorites() {
        cancelDetailLoads()
        _state.update {
            it.navigateTo(TvScreen.Favorites)
        }
    }

    private fun observeVodDownloads() {
        viewModelScope.launch {
            runCatching { downloadManager.awaitLoaded() }
            downloadManager.tasks.collect { tasks ->
                val storage = runCatching { downloadManager.storageInfo() }.getOrDefault(VodDownloadStorageInfo())
                _state.update { it.copy(downloads = tasks, downloadStorage = storage) }
            }
        }
    }

    /** 打开离线缓存页；[fromDetail] 为 true 时保留当前详情影片用于按集缓存。 */
    fun openDownloads(fromDetail: Boolean = false) {
        if (!fromDetail) cancelDetailLoads()
        _state.update { current ->
            current.navigateTo(TvScreen.Downloads).copy(
                downloadsFromDetail = fromDetail && current.detailMovie != null,
                downloadMessage = null,
            )
        }
        refreshDownloadStorage()
    }

    fun refreshDownloadStorage() {
        viewModelScope.launch {
            runCatching { downloadManager.awaitLoaded() }
            val storage = runCatching { downloadManager.storageInfo() }.getOrDefault(VodDownloadStorageInfo())
            _state.update { it.copy(downloadStorage = storage) }
        }
    }

    /** 把当前详情线路的指定集加入离线缓存队列。 */
    fun cacheEpisodes(episodeIndices: List<Int>) {
        val current = _state.value
        val movie = current.detailMovie
        val source = movie?.playSources?.getOrNull(current.selectedSourceIndex)
        if (movie == null || source == null) {
            _state.update { it.copy(downloadMessage = "当前线路暂无可缓存剧集") }
            return
        }
        val indices = episodeIndices.distinct().filter { it in source.episodes.indices }
        if (indices.isEmpty()) {
            _state.update { it.copy(downloadMessage = "当前线路暂无可缓存剧集") }
            return
        }
        viewModelScope.launch {
            val added = runCatching { downloadManager.enqueue(movie, source, indices) }
                .onFailure { TLog.w("VodDownload") { "加入离线缓存队列失败：${it.message}" } }
                .getOrDefault(0)
            val message = when {
                added > 0 -> "已加入离线缓存队列：$added 集"
                else -> "所选剧集已在缓存中"
            }
            _state.update { it.copy(downloadMessage = message) }
            refreshDownloadStorage()
        }
    }

    fun cacheCurrentEpisode() {
        cacheEpisodes(listOf(_state.value.selectedEpisodeIndex))
    }

    /** 缓存当前线路全部未缓存/失败剧集。 */
    fun cacheMissingEpisodes() {
        val state = _state.value
        val movie = state.detailMovie ?: return
        val source = movie.playSources.getOrNull(state.selectedSourceIndex) ?: return
        val indices = source.episodes.indices.filter { index ->
            val task = vodDownloadTaskForEpisode(
                tasks = state.downloads,
                apiLineId = movie.apiLineId,
                movieId = movie.id,
                sourceLineId = source.lineId,
                sourceName = source.name,
                episodeIndex = index,
            )
            task == null || task.status == VodDownloadStatus.Failed
        }
        if (indices.isEmpty()) {
            _state.update { it.copy(downloadMessage = "当前线路全部剧集已缓存") }
        } else {
            cacheEpisodes(indices)
        }
    }

    fun cancelDownload(id: String) {
        viewModelScope.launch {
            runCatching { downloadManager.cancel(id) }
            _state.update { it.copy(downloadMessage = "已取消缓存") }
            refreshDownloadStorage()
        }
    }

    fun deleteDownload(id: String) {
        viewModelScope.launch {
            runCatching { downloadManager.delete(id) }
            _state.update { it.copy(downloadMessage = "已删除离线缓存") }
            refreshDownloadStorage()
        }
    }

    fun retryDownload(id: String) {
        viewModelScope.launch {
            val ok = runCatching { downloadManager.retry(id) }.getOrDefault(false)
            _state.update { it.copy(downloadMessage = if (ok) "已重新开始缓存" else "任务状态已变化") }
            refreshDownloadStorage()
        }
    }

    /** 播放已完成的离线缓存；同影片同线路的已缓存集拼成连续播放列表。 */
    fun playDownloadedTask(id: String) {
        val current = _state.value
        val task = current.downloads.firstOrNull { it.id == id } ?: return
        if (!task.isCompleted) {
            _state.update { it.copy(downloadMessage = "该集尚未缓存完成") }
            return
        }
        val selection = buildOfflinePlaybackSelection(
            tasks = current.downloads,
            startTask = task,
            localUriFor = { candidate ->
                downloadManager.localFile(candidate)?.let { file ->
                    android.net.Uri.fromFile(file).toString()
                }
            },
        )
        if (selection == null) {
            _state.update { it.copy(downloadMessage = "缓存文件不存在，请重新下载") }
            return
        }
        _state.update { state ->
            state.copy(
                screen = TvScreen.Player,
                detailReturnScreen = state.screen,
                downloadReturnMovie = state.detailMovie,
                downloadReturnSourceIndex = state.selectedSourceIndex,
                downloadReturnEpisodeIndex = state.selectedEpisodeIndex,
                detailMovie = selection.movie,
                selectedSourceIndex = 0,
                selectedEpisodeIndex = selection.episodeIndex,
                playerSourceIndex = 0,
                playerEpisodeIndex = selection.episodeIndex,
                playerStartPositionMs = 0L,
                playerPlayWhenReady = true,
            )
        }
    }

    fun consumeDownloadMessage() {
        _state.update { it.copy(downloadMessage = null) }
    }

    /** 下拉刷新历史（#222）：仅重新加载，不切换页面。 */
    fun refreshHistory() {
        loadHistory(triggerUpdateCheck = true)
    }

    fun clearHistory() {
        viewModelScope.launch {
            // 与 savePlaybackProgress 共用写锁：退出播放器时的 onDispose 保存仍在提交中，
            // 不加锁直接清空会让这次保存随后落盘，历史“清空后又回来”。
            historyWriteMutex.withLock {
                runCatching { historyRepository.clearHistory() }
                    .onSuccess { history ->
                        _state.update { it.copy(historyItems = history) }
                    }
                    .onFailure { error ->
                        TLog.w("TVBoxHistory") { "清空历史失败：${error.message}" }
                    }
            }
        }
    }

    fun removeHistoryItem(item: WatchHistoryItem) {
        viewModelScope.launch {
            // 与 clearHistory 同理：与进度保存共用写锁，避免删除后又被排队中的保存写回。
            historyWriteMutex.withLock {
                runCatching {
                    historyRepository.removeHistoryItem(item.apiLineId, item.movieId)
                }.onSuccess { history ->
                    _state.update { it.copy(historyItems = history) }
                }.onFailure { error ->
                    TLog.w("TVBoxHistory") { "删除历史失败：${error.message}" }
                }
            }
        }
    }

    /**
     * #309：多选批量删除。复用单条 [removeHistoryItem] 的仓库逻辑，在同一把
     * [historyWriteMutex] 内逐条提交——既保持与进度保存的互斥语义，又不必改动仓库契约。
     * 任一条失败只跳过该条，已成功的结果作为最新列表回写；全部失败时保留原列表。
     */
    fun removeHistoryItems(items: List<WatchHistoryItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            historyWriteMutex.withLock {
                runCatching {
                    historyRepository.removeHistoryItems(items.map { it.apiLineId to it.movieId })
                }.onSuccess { history ->
                    _state.update { it.copy(historyItems = history) }
                }.onFailure { error ->
                    TLog.w("TVBoxHistory") { "批量删除历史失败：${error.message}" }
                }
            }
        }
    }

    /**
     * #311：一键清理引用已删除源的历史记录——apiLineId 不在当前可用 apiLines 中的条目。
     * 复用 [removeHistoryItems] 的批量删除逻辑。线路尚未加载（空表）时直接返回，
     * 避免把全部历史误判为失效。
     */
    fun removeStaleHistoryItems() {
        val current = _state.value
        val validLines = current.allSourceLines.ifEmpty { current.apiLines }
        if (validLines.isEmpty()) return
        val validIds = validLines.map { it.id }.toSet()
        val stale = current.historyItems.filter { it.apiLineId !in validIds }
        removeHistoryItems(stale)
    }

    fun updateStartupUpdateCheck(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(checkUpdatesOnStartup = enabled)
        commitSettings(settings)
    }

    fun updatePlayerLogEnabled(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(playerLogEnabled = enabled)
        commitSettings(settings)
        PlayerLog.enabled = enabled
    }

    fun updateUpdateChannel(channel: com.tvbox.app.domain.UpdateChannel) {
        if (_state.value.appSettings.updateChannel == channel) return
        val settings = _state.value.appSettings.copy(updateChannel = channel)
        commitSettings(settings)
    }

    fun updatePlaybackAgentAutoSwitch(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(playbackAgentAutoSwitchEnabled = enabled)
        commitSettings(settings)
    }

    fun updateHomeContinueWatching(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(homeContinueWatchingEnabled = enabled)
        commitSettings(settings)
    }

    fun updateVideoScaleMode(mode: com.tvbox.app.domain.VideoScaleMode) {
        val settings = _state.value.appSettings.copy(videoScaleMode = mode)
        commitSettings(settings)
    }

    /** 进入播放器默认横竖屏；Default 保持点播/平台直播横屏、电视直播竖屏的既有行为。 */
    fun updatePlayerEnterOrientation(orientation: com.tvbox.app.domain.PlayerEnterOrientation) {
        if (_state.value.appSettings.playerEnterOrientation == orientation) return
        commitSettings(_state.value.appSettings.copy(playerEnterOrientation = orientation))
    }

    /** 点播弹幕来源：自动（订阅优先/公共库兜底）、公共弹幕库、关闭。 */
    fun updateVodDanmakuSource(source: com.tvbox.app.domain.VodDanmakuSource) {
        if (_state.value.appSettings.vodDanmakuSource == source) return
        commitSettings(_state.value.appSettings.copy(vodDanmakuSource = source))
    }

    /** 解码策略：写入 AppSettings 后由共享播放宿主按新策略重建播放器。 */
    fun updateDecoderStrategy(strategy: com.tvbox.app.domain.DecoderStrategy) {
        val settings = _state.value.appSettings.copy(decoderStrategy = strategy)
        commitSettings(settings)
    }

    /**
     * 按内容记忆画面比例：写入覆盖表，不影响全局默认值；已单独记忆的其他内容保持原样。
     * 内容 key 由 domain 的 vod/live/room 构造函数生成，避免把完整地址塞进偏好。
     */
    fun updateContentVideoScaleMode(
        contentKey: String,
        mode: com.tvbox.app.domain.VideoScaleMode,
    ) {
        val settings = _state.value.appSettings.withContentVideoScaleMode(contentKey, mode)
        commitSettings(settings)
    }

    /**
     * 按内容记忆字幕轨道：写入覆盖表，不影响其他内容；[trackId] 空串表示关闭字幕。
     */
    fun updateContentSubtitleTrack(contentKey: String, trackId: String) {
        val settings = _state.value.appSettings.withContentSubtitleTrack(contentKey, trackId)
        commitSettings(settings)
    }

    /** S1-01：远程管理服务始终监听内网，不再需要 LAN 开关。 */
    fun openRemoteManageDialog() {
        closeRemoteManageDialog(stopOnly = true)
        val server = RemoteManageServer(
            snapshot = ::buildRemoteManageSnapshot,
            onSubmit = ::handleRemoteManageRequest,
        )
        remoteManageServer = server
        _state.update {
            it.copy(
                remoteManageDialogVisible = true,
                remoteManageServerUrl = null,
                remoteManageServerError = null,
                remoteManageMessage = null,
            )
        }
        viewModelScope.launch {
            runCatching { server.start() }
                .onSuccess { session ->
                    _state.update {
                        it.copy(
                            remoteManageServerUrl = session.url,
                            remoteManageServerError = null,
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            remoteManageServerUrl = null,
                            remoteManageServerError = "启动远程管理服务失败：${error.userMessage()}",
                        )
                    }
                }
        }
    }

    fun closeRemoteManageDialog() {
        closeRemoteManageDialog(stopOnly = false)
    }

    /**
     * 搜索页「远程搜索」开关：后台服务已在跑（管理页被搜索提交收起）→ 停服；
     * 否则走 [openRemoteManageDialog] 展示二维码/地址，手机提交搜索后电视直接出结果。
     */
    fun toggleRemoteSearch() {
        if (remoteManageServer != null && !_state.value.remoteManageDialogVisible) {
            closeRemoteManageDialog()
        } else {
            openRemoteManageDialog()
        }
    }

    /** 离开搜索页时停掉仅后台运行的远程搜索服务，避免 9527 端口无谓监听。 */
    fun stopRemoteSearchIfBackground() {
        if (remoteManageServer != null && !_state.value.remoteManageDialogVisible) {
            closeRemoteManageDialog()
        }
    }

    private fun closeRemoteManageDialog(stopOnly: Boolean) {
        remoteManageServer?.stop()
        remoteManageServer = null
        if (!stopOnly) {
            _state.update {
                it.copy(
                    remoteManageDialogVisible = false,
                    remoteManageServerUrl = null,
                    remoteManageServerError = null,
                )
            }
        }
    }

    private fun remoteScreenLabel(screen: TvScreen): String = when (screen) {
        TvScreen.Home -> "首页"
        TvScreen.Favorites -> "收藏"
        TvScreen.History -> "历史"
        TvScreen.Downloads -> "离线缓存"
        TvScreen.Search -> "搜索"
        TvScreen.Detail -> "影片详情"
        TvScreen.Player -> "点播播放"
        TvScreen.Live -> "电视直播"
        TvScreen.PlatformLive -> "平台直播"
        TvScreen.Settings -> "设置"
        TvScreen.SourceManager, TvScreen.LiveSourceManager, TvScreen.VideoSourceManager -> "源管理"
    }

    private fun buildRemoteManageSnapshot(): RemoteManageSnapshot {
        val current = _state.value
        val settings = current.appSettings
        val sites = allPlatformLiveSites.ifEmpty { current.platformLive.allSites }.map { site ->
            RemoteManageSite(
                id = site.id,
                name = site.name,
                blocked = site.id in settings.blockedPlatformSiteIds,
            )
        }
        val videoSources = current.allSourceLines.map { line ->
            RemoteManageVideoSource(
                id = line.id,
                name = line.name,
                url = line.baseUrls.firstOrNull().orEmpty(),
                blocked = line.id in settings.blockedSourceIds,
                isHome = line.id == current.selectedApiLineId,
                latencyMs = current.source.latencies[line.id],
            )
        }
        return RemoteManageSnapshot(
            videoSources = videoSources,
            subscriptions = settings.subscriptionSources.map { entry ->
                com.tvbox.app.data.RemoteManageSubscription(
                    id = entry.id,
                    name = entry.name,
                    url = entry.url,
                    videoCount = entry.videoCount,
                    liveCount = entry.liveCount,
                )
            },
            activeSubscriptionId = settings.activeSubscriptionId,
            customLiveUrls = settings.liveSourceUrls,
            liveDefaultIndex = settings.liveSourceDefaultIndex,
            sites = sites,
            blockedVideoCategories = settings.blockedVideoCategories,
            knownVideoCategories = if (remoteCategorySourceId.isNotBlank()) {
                remoteCategoryNames
            } else {
                current.categories.map { it.name }.distinct()
            },
            categorySourceId = remoteCategorySourceId,
            categorySourceName = current.allSourceLines
                .firstOrNull { it.id == remoteCategorySourceId }?.name.orEmpty(),
            remoteScreenLabel = remoteScreenLabel(current.screen),
            favoritesJson = kotlinx.serialization.json.Json.encodeToString(current.followEntries),
            historyJson = kotlinx.serialization.json.Json.encodeToString(current.historyItems),
        )
    }

    private fun adjustRemoteVolume(up: Boolean): String {
        val manager = appContext.getSystemService(android.content.Context.AUDIO_SERVICE)
            as? android.media.AudioManager
            ?: return "电视设备不支持音量调节。"
        runCatching {
            manager.adjustStreamVolume(
                android.media.AudioManager.STREAM_MUSIC,
                if (up) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
                android.media.AudioManager.FLAG_SHOW_UI,
            )
        }
        return if (up) "电视音量已调高。" else "电视音量已调低。"
    }

    private fun formatRemotePosition(positionMs: Long): String {
        val totalSec = (positionMs / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /**
     * 网页遥控键路由。key 取值：up/down/left/right/ok/back/home/menu + 数字 0-9。
     * phase 取值：down（按下）、repeat（长按续发）、up（松开）。
     * 方向键在 Player 上做快进快退（down 与 repeat 都响应，长按连续走），其余按键只在 down 触发一次，
     * 避免 repeat/up 重复执行切台/切集等一次性动作。数字键只在电视直播页通过频道号切台。
     */
    private fun handleRemoteKey(key: String, phase: String): String {
        if (phase == "up") return ""
        val current = _state.value
        val registry = com.tvbox.app.ui.RemotePlaybackRegistry
        when (key) {
            "back" -> return goBack().let { "已返回上一页。" }
            "home" -> {
                openHome()
                return "电视已回到首页。"
            }
            "menu" -> { goBack(); return "" }
            "ok" -> {
                if (current.screen in PLAYBACK_SCREENS) {
                    if (phase == "down") {
                        if (current.screen != TvScreen.PlatformLive && registry.host?.wantsToPlay == true) {
                            com.tvbox.app.ui.SleepTimer.pauseAll()
                            return "已暂停。"
                        } else {
                            com.tvbox.app.ui.SleepTimer.resumeAll()
                            return "已继续播放。"
                        }
                    } else return ""
                } else return ""
            }
            "left", "right" -> {
                if (current.screen == TvScreen.Live) {
                    if (phase != "down") return ""
                    if (key == "right") { playNextLiveChannel(); return "已切到下一台。" } else { playPreviousLiveChannel(); return "已切到上一台。" }
                } else if (current.screen == TvScreen.Player) {
                    val control = registry.control
                    if (control == null) return "当前没有正在播放的媒体。"
                    val host = registry.host
                    val delta = if (key == "right") 10_000L else -10_000L
                    control.seekTo(((host?.progress?.positionMs ?: 0L) + delta).coerceAtLeast(0L))
                    return if (key == "right") "已快进 10 秒。" else "已快退 10 秒。"
                } else return ""
            }
            "up", "down" -> {
                if (current.screen == TvScreen.Player && phase == "down") {
                    if (key == "down") { playNextEpisode(); return "已切到下一集。" } else { playPreviousEpisode(); return "已切到上一集。" }
                } else return ""
            }
            else -> {
                if (key.length == 1 && key[0] in '0'..'9') {
                    if (current.screen != TvScreen.Live) return ""
                    if (phase != "down") return ""
                    val num = key.toIntOrNull() ?: return ""
                    // 0 视为 10；单数字直接切台，多数字由网页端拼号后走 remote-goto-channel。
                    selectLiveChannelNumber(if (num == 0) 10 else num)
                    return "已切换到频道 ${if (num == 0) 10 else num}。"
                } else return ""
            }
        }
    }

    /** 作为遥控目标的可播放页面。 */
    private val PLAYBACK_SCREENS = setOf(TvScreen.Player, TvScreen.Live, TvScreen.PlatformLive)

    private suspend fun handleRemoteManageRequest(request: RemoteManageRequest): String? {
        return when (request.action) {
            "source-import" -> {
                val source = request.content.trim().ifBlank { request.url.trim() }
                if (source.isBlank()) {
                    "请填写订阅地址或粘贴 JSON / TVBox 配置内容。"
                } else {
                    importSourceConfigInternal(source)
                }
            }
            "source-home" -> {
                val id = request.id.trim()
                if (_state.value.apiLines.none { it.id == id }) {
                    "该视频源已删除或已屏蔽，请先恢复。"
                } else {
                    updateHomeApiLine(id)
                    "已把“${_state.value.allSourceLines.firstOrNull { it.id == id }?.name ?: id}”设为首页源。"
                }
            }
            "source-block" -> {
                blockSource(request.id.trim())
                "已屏蔽该视频源。"
            }
            "source-unblock" -> {
                unblockSource(request.id.trim())
                "已取消屏蔽该视频源。"
            }
            "source-delete" -> {
                deleteApiLine(request.id.trim())
                "已删除该视频源。"
            }
            "source-test" -> {
                testAllSourcesAndSort()
                "已开始测速，完成后刷新本页可按延迟排序查看。"
            }
            "subscription-sync" -> {
                syncSubscriptionSource(request.id.trim())
                // syncSubscriptionSource 内部异步执行并更新 managerMessage；此处先给即时反馈。
                val entry = _state.value.appSettings.subscriptionSources.firstOrNull { it.id == request.id.trim() }
                if (entry == null) "订阅记录不存在，请刷新后重试。"
                else "正在同步订阅：${entry.name}，完成后刷新本页查看结果。"
            }
            "subscription-switch" -> {
                switchSubscriptionSource(request.id.trim())
                // switchSubscriptionSource 内部异步拉取并更新 managerMessage；此处先给即时反馈。
                val entry = _state.value.appSettings.subscriptionSources.firstOrNull { it.id == request.id.trim() }
                if (entry == null) "订阅记录不存在，请刷新后重试。"
                else "正在切换到订阅：${entry.name}，完成后刷新本页查看结果。"
            }
            "subscription-delete" -> {
                deleteSubscriptionSource(request.id.trim())
                "已提交删除订阅请求，完成后刷新本页查看结果。"
            }
            "source-categories" -> {
                val id = request.id.trim()
                val line = _state.value.allSourceLines.firstOrNull { it.id == id }
                if (line == null) {
                    "视频源不存在，可能已被删除。"
                } else {
                    val categories = runCatching { repository.getCategories(id) }.getOrNull()
                    if (categories.isNullOrEmpty()) {
                        "未获取到“${line.name}”的分类，请检查该源地址是否可用。"
                    } else {
                        remoteCategorySourceId = id
                        remoteCategoryNames = categories.map { it.name }.distinct()
                        "已获取“${line.name}”的分类 ${remoteCategoryNames.size} 个，点击分类即可屏蔽或恢复。"
                    }
                }
            }
            "source-categories-hide" -> {
                remoteCategorySourceId = ""
                remoteCategoryNames = emptyList()
                "已收起分类列表。"
            }
            "category-toggle" -> {
                val name = request.name.trim()
                if (name.isBlank()) {
                    "分类名称不能为空。"
                } else if (name in _state.value.appSettings.blockedVideoCategories) {
                    removeBlockedVideoCategory(name)
                    "已恢复视频分类：$name"
                } else {
                    addBlockedVideoCategory(name)
                    "已屏蔽视频分类：$name"
                }
            }
            "video-add" -> {
                val error = applyCustomVideoApiFromPhone(
                    lineName = request.name,
                    apiUrl = request.url,
                )
                error ?: "已添加视频接口：${request.name.trim()}"
            }
            "video-delete" -> {
                val id = request.id.ifBlank {
                    _state.value.appSettings.customVideoApiLines
                        .firstOrNull { it.baseUrl.equals(request.url.trim(), ignoreCase = true) }
                        ?.id.orEmpty()
                }
                if (id.isBlank()) {
                    "未找到要删除的视频接口。"
                } else {
                    deleteApiLine(id)
                    "已删除视频接口：${request.name.ifBlank { id }}"
                }
            }
            "live-add" -> {
                val url = request.url.trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    "直播源地址需要以 http:// 或 https:// 开头。"
                } else if (url in _state.value.appSettings.liveSourceUrls) {
                    "该直播源已存在。"
                } else {
                    updateLiveSourceUrls(_state.value.appSettings.liveSourceUrls + url, _state.value.appSettings.liveSourceDefaultGroup)
                    "已添加直播源：$url"
                }
            }
            "live-delete" -> {
                val url = request.url.trim()
                val settings = _state.value.appSettings
                // 默认源按 URL 追踪：只有默认源本身还在时才重算下标，避免删除前面的源后静默改指其它源。
                val defaultUrl = settings.liveSourceUrls.getOrNull(settings.liveSourceDefaultIndex)
                val remaining = settings.liveSourceUrls - url
                val nextDefaultIndex = defaultUrl
                    ?.let { target -> remaining.indexOf(target).takeIf { idx -> idx >= 0 } }
                    ?: -1
                updateLiveSourceUrls(remaining, settings.liveSourceDefaultGroup, nextDefaultIndex)
                "已删除直播源：$url"
            }
            "live-default-set" -> {
                val index = request.value.trim().toIntOrNull()
                if (index == null || index !in _state.value.appSettings.liveSourceUrls.indices) {
                    "默认源下标无效，请刷新网页后重试。"
                } else {
                    setLiveSourceDefaultIndex(index)
                    "已把源${index + 1}设为默认直播源。"
                }
            }
            "live-default-clear" -> {
                clearLiveSourceDefaultIndex()
                "已取消默认直播源。"
            }
            "site-toggle" -> {
                togglePlatformLiveSiteBlocked(request.id)
                val blocked = request.id in _state.value.appSettings.blockedPlatformSiteIds
                if (blocked) "已删除该平台站点。" else "已恢复该平台站点。"
            }
            "category-block" -> {
                val name = request.name.trim()
                if (name.isBlank()) {
                    "分类名称不能为空。"
                } else {
                    addBlockedVideoCategory(name)
                    "已屏蔽视频分类：$name"
                }
            }
            "category-unblock" -> {
                val name = request.name.trim()
                removeBlockedVideoCategory(name)
                "已恢复视频分类：$name"
            }
            "search-submit" -> {
                val keyword = request.value.trim()
                if (keyword.isBlank()) {
                    "搜索关键词不能为空。"
                } else {
                    updateSearchQuery(keyword)
                    submitSearch()
                    // 收起远程管理页但保留 HTTP 服务：电视直接露出搜索页结果，
                    // 手机页面仍可继续提交下一次搜索，退出搜索页时统一停服务。
                    _state.update { it.copy(remoteManageDialogVisible = false) }
                    "已提交搜索：$keyword，结果已显示在电视上。"
                }
            }
            "remote-play" -> {
                val current = _state.value
                when (current.screen) {
                    TvScreen.Detail -> {
                        if (current.detailMovie == null) {
                            "详情尚未加载完成，请稍后再试。"
                        } else {
                            openPlayer(current.selectedSourceIndex, current.selectedEpisodeIndex)
                            "已开始播放《${current.detailMovie?.name.orEmpty()}》。"
                        }
                    }
                    TvScreen.Player, TvScreen.Live, TvScreen.PlatformLive -> {
                        com.tvbox.app.ui.SleepTimer.resumeAll()
                        "已继续播放。"
                    }
                    else -> "当前页面没有可播放内容，请先打开影片或播放页。"
                }
            }
            "remote-pause" -> {
                com.tvbox.app.ui.SleepTimer.pauseAll()
                "已暂停电视播放。"
            }
            "remote-seek" -> {
                val target = request.value.trim().toLongOrNull()
                val control = com.tvbox.app.ui.RemotePlaybackRegistry.control
                if (target == null) "跳转参数无效。"
                else if (control == null) "当前没有正在播放的媒体。"
                else {
                    control.seekTo(target)
                    "已跳转到 ${formatRemotePosition(target)}。"
                }
            }
            "remote-seek-by" -> {
                val delta = request.value.trim().toLongOrNull()
                val registry = com.tvbox.app.ui.RemotePlaybackRegistry
                val host = registry.host
                val control = registry.control
                if (delta == null) "偏移参数无效。"
                else if (host == null || control == null) "当前没有正在播放的媒体。"
                else {
                    control.seekTo((host.progress.positionMs + delta).coerceAtLeast(0L))
                    if (delta > 0L) "已快进 ${delta / 1000} 秒。" else "已快退 ${-delta / 1000} 秒。"
                }
            }
            "remote-speed" -> {
                val speed = request.value.trim().toFloatOrNull()
                val control = com.tvbox.app.ui.RemotePlaybackRegistry.control
                if (speed == null) "倍速参数无效。"
                else if (control == null) "当前没有正在播放的媒体。"
                else {
                    control.setSpeed(speed)
                    "播放速度已设为 ${speed}x。"
                }
            }
            "remote-repeat" -> {
                val enable = request.value == "1" || request.value.equals("on", ignoreCase = true)
                val control = com.tvbox.app.ui.RemotePlaybackRegistry.control
                if (control == null) "当前没有正在播放的媒体。"
                else {
                    control.setRepeat(enable)
                    if (enable) "已开启单集循环。" else "已关闭循环。"
                }
            }
            "remote-key" -> handleRemoteKey(request.id, request.value)
            "remote-goto-channel" -> {
                val number = request.value.trim().toIntOrNull()
                if (_state.value.screen != TvScreen.Live) {
                    "换台指令仅作用于电视直播页面。"
                } else if (number == null) {
                    "频道号无效。"
                } else if (selectLiveChannelNumber(number)) {
                    "已切换到频道 $number。"
                } else {
                    "没有频道 $number。"
                }
            }
            "remote-next", "remote-prev" -> {
                val current = _state.value
                if (current.screen != TvScreen.Detail && current.screen != TvScreen.Player) {
                    "请先打开影片详情或播放页再切集。"
                } else {
                    if (request.action == "remote-next") playNextEpisode() else playPreviousEpisode()
                    if (request.action == "remote-next") "已切到下一集。" else "已切到上一集。"
                }
            }
            "remote-channel-next", "remote-channel-prev" -> {
                if (_state.value.screen != TvScreen.Live) {
                    "换台指令仅作用于电视直播页面。"
                } else if (request.action == "remote-channel-next") {
                    playNextLiveChannel()
                    "已切到下一台。"
                } else {
                    playPreviousLiveChannel()
                    "已切到上一台。"
                }
            }
            "remote-volume-up", "remote-volume-down" ->
                adjustRemoteVolume(request.action == "remote-volume-up")
            "remote-back" -> {
                goBack()
                "已返回上一页。"
            }
            "remote-home" -> {
                openHome()
                "电视已回到首页。"
            }
            "favorites-import" -> {
                val content = request.content.trim()
                if (content.isBlank()) {
                    "请粘贴收藏 JSON。"
                } else {
                    val decoded = withContext(Dispatchers.IO) {
                        runCatching {
                            kotlinx.serialization.json.Json.decodeFromString<List<FollowEntry>>(content)
                        }.getOrNull()
                    }
                    if (decoded == null) {
                        "收藏 JSON 解析失败，请确认来自本应用的 /favorites.json。"
                    } else {
                        val valid = decoded.filter { it.mediaKey.isNotBlank() }.take(MAX_REMOTE_SYNC_ITEMS)
                        val merged = LinkedHashMap<String, FollowEntry>()
                        _state.value.followEntries.forEach { merged[it.mediaKey] = it }
                        valid.forEach { entry ->
                            val old = merged[entry.mediaKey]
                            merged[entry.mediaKey] = if (old == null) {
                                entry.copy(updatedAtMs = entry.updatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis())
                            } else {
                                FollowPolicy.merge(old, entry)
                            }
                        }
                        persistFollow(merged.values.toList())
                        "已合并 ${valid.size} 条收藏，当前共 ${merged.size} 条。"
                    }
                }
            }
            "history-import" -> {
                val content = request.content.trim()
                if (content.isBlank()) {
                    "请粘贴历史 JSON。"
                } else {
                    val decoded = withContext(Dispatchers.IO) {
                        runCatching {
                            kotlinx.serialization.json.Json.decodeFromString<List<WatchHistoryItem>>(content)
                        }.getOrNull()
                    }
                    if (decoded == null) {
                        "历史 JSON 解析失败，请确认来自本应用的 /history.json。"
                    } else {
                        val valid = decoded.take(MAX_REMOTE_SYNC_ITEMS)
                        withContext(Dispatchers.IO) {
                            valid.forEach { item ->
                                runCatching {
                                    historyRepository.saveProgress(
                                        item = item,
                                        maxItems = _state.value.appSettings.historyMaxItems,
                                    )
                                }
                            }
                            val latest = historyRepository.getHistory()
                            _state.update { it.copy(historyItems = latest, historyLoaded = true) }
                        }
                        "已合并 ${valid.size} 条历史记录。"
                    }
                }
            }
            else -> "未知操作：${request.action}"
        }
    }

    private fun applyCustomVideoApiFromPhone(lineName: String, apiUrl: String): String? {
        val normalizedName = lineName.trim()
        val normalizedUrl = normalizeMacCmsApiUrl(apiUrl)
            ?: return "请输入 http:// 或 https:// 开头的 MacCms 接口地址。"
        if (normalizedName.isBlank()) {
            return "接口名称需要填写。"
        }

        val customLine = CustomVideoApiLine(
            id = customVideoApiLineId(normalizedUrl),
            name = normalizedName,
            baseUrl = normalizedUrl,
        )
        val currentSettings = _state.value.appSettings
        val customLines = (currentSettings.customVideoApiLines
            .filterNot { it.id == customLine.id || it.baseUrl.equals(customLine.baseUrl, ignoreCase = true) } +
            customLine)
        // 手动添加的接口归入当前订阅：仓库只加载当前订阅的源，
        // 不登记到订阅里会被隔离规则挡在首页之外。
        val activeId = currentSettings.activeSubscriptionId
        val subscriptions = if (activeId.isBlank()) {
            currentSettings.subscriptionSources
        } else {
            currentSettings.subscriptionSources.map { entry ->
                if (entry.id == activeId) {
                    val ids = (entry.videoLineIds + customLine.id).distinct()
                    entry.copy(videoLineIds = ids, videoCount = ids.size)
                } else {
                    entry
                }
            }
        }
        val settings = currentSettings.copy(
            homeApiLineId = customLine.id,
            customVideoApiLines = customLines,
            subscriptionSources = subscriptions,
        )
        saveSettings(settings)
        applySourceSettings(settings)
        val ordered = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        _state.update {
            it.copy(
                apiLines = ordered,
                allSourceLines = allLines,
                selectedApiLineId = customLine.id,
                appSettings = settings,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                categories = emptyList(),
                movies = emptyList(),
                page = 1,
                pageCount = 1,
                total = 0,
                homeError = null,
                remoteManageMessage = "已添加视频接口：${customLine.name}",
            )
        }
        refreshHome()
        return null
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query, searchError = null) }
        // 输入过程中的自动搜索：走 280ms 防抖，快速输入只保留最后一个字符序列的搜索。
        searchRequests.tryEmit(SearchRequest(query = query.trim(), immediate = false))
        scheduleSearchSuggestions(query)
    }

    /**
     * 输入联想（「相关搜索」区）：防抖后拉取，回包时校验词已变则丢弃。
     * 空词/纯空白直接清空，不再请求。
     */
    private fun scheduleSearchSuggestions(query: String) {
        searchSuggestJob?.cancel()
        val normalized = query.trim()
        if (normalized.isEmpty()) {
            _state.update { it.copy(searchSuggestions = emptyList()) }
            return
        }
        searchSuggestJob = viewModelScope.launch {
            delay(SEARCH_SUGGEST_DEBOUNCE_MS)
            val words = runCatching {
                searchKeywordExpander.suggest(
                    normalized,
                    limit = _state.value.appSettings.searchSuggestionCount,
                )
            }.getOrDefault(emptyList())
            // 迟到回包保护：词已改、或已显式提交进入结果态时不再写回联想。
            val latest = _state.value
            if (latest.searchQuery.trim() != normalized || latest.searchLoading) return@launch
            _state.update {
                if (it.searchQuery.trim() == normalized) it.copy(searchSuggestions = words) else it
            }
        }
    }

    /** 空查询/清空搜索时把结果区复位（不写 searchQuery，由调用方负责）。 */
    private fun resetSearchResultsState() {
        _state.update {
            it.copy(
                searchResults = emptyList(),
                searchResultsBySource = emptyMap(),
                searchSourceFilter = "",
                searchError = null,
                searchLoading = false,
                searchCompletedSources = 0,
                searchTotalSources = 0,
                searchEffectiveKeyword = "",
            )
        }
    }

    fun clearSearch() {
        // 清空结果的同时取消仍在流式返回的多源搜索，避免旧结果在返回首页后又写回状态。
        // flatMapLatest 会在收到空查询时取消在途内层流并复位结果区。
        searchSuggestJob?.cancel()
        _state.update { it.copy(searchQuery = "", searchSourceFilter = "", searchSuggestions = emptyList()) }
        searchRequests.tryEmit(SearchRequest(query = "", immediate = true))
        resetSearchResultsState()
    }

    fun openDoubanHotDetail(item: DoubanHotItem) {
        val current = _state.value
        if (current.resolvingDoubanHotId == item.doubanId) return

        val apiLineId = current.selectedApiLineId
        cancelDoubanHotResolve()
        doubanHotResolveJob = viewModelScope.launch {
            try {
            _state.update {
                it.copy(
                    homeNotice = null,
                    resolvingDoubanHotId = item.doubanId,
                )
            }
            // 与 TV 端保持一致：点击热播直接进入详情页。当前源不支持搜索或未命中时，
            // 依次回退到其他视频源查找，保证任意源下热播卡片都能打开。
            val candidateLineIds = buildList {
                add(apiLineId)
                addAll(current.apiLines.filter { line -> line.id != apiLineId }.map { line -> line.id })
            }
            if (candidateLineIds.isEmpty()) {
                _state.update { it.copy(resolvingDoubanHotId = null, homeNotice = "请先添加视频源") }
                return@launch
            }
            var movie: Movie? = null
            var matchedLineId: String? = null
            var lastError: Throwable? = null
            // 不截断候选源：doubanHotFallbackLines 仅作为 UI 提示档位，实际搜片应遍历全部源，
            // 避免前 N 个源都失效时热播卡片直接「暂无该视频资源」。
            for (lineId in candidateLineIds) {
                runCatching { findPlayableDoubanMovie(item.title, lineId) }
                    .onSuccess { found ->
                        if (found != null) {
                            movie = found
                            matchedLineId = lineId
                        }
                    }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        lastError = error
                    }
                if (movie != null) break
            }
            // 异步搜片可能持续数秒：用户已按返回/切页/切源时，不能强行把页面拉回详情页。
            ensureActive()
            val latest = _state.value
            if (latest.screen !in setOf(TvScreen.Home, TvScreen.Search) ||
                latest.selectedApiLineId != apiLineId ||
                latest.resolvingDoubanHotId != item.doubanId
            ) {
                _state.update {
                    if (it.resolvingDoubanHotId == item.doubanId) it.copy(resolvingDoubanHotId = null) else it
                }
                return@launch
            }
            _state.update { it.copy(resolvingDoubanHotId = null) }
            if (movie == null) {
                _state.update {
                    it.copy(homeNotice = lastError?.userMessage() ?: "暂无该视频资源")
                }
            } else {
                openDetail(movie.id, matchedLineId ?: apiLineId)
            }
            } finally {
                _state.update {
                    if (it.resolvingDoubanHotId == item.doubanId) it.copy(resolvingDoubanHotId = null) else it
                }
            }
        }
    }

    private fun cancelDoubanHotResolve() {
        doubanHotResolveJob?.cancel()
        doubanHotResolveJob = null
        _state.update {
            if (it.resolvingDoubanHotId != null) it.copy(resolvingDoubanHotId = null) else it
        }
    }

    fun submitSearch() {
        val query = _state.value.searchQuery.trim()
        if (query.isBlank()) {
            // 空查询走明确的空态提示，不写 searchError：错误态会被空态分支掩盖，
            // 且「重试」对空查询没有意义。
            _state.update { it.copy(searchResults = emptyList(), searchLoading = false, searchError = null) }
            return
        }
        // 显式提交（回车/搜索按钮/热词点击）：跳过防抖立即执行，并把结果区复位为加载态。
        // 实际搜索由 init 里的 flatMapLatest 管道承接，这里只发信号，保证乱序回包仍被取消保护。
        recordSearchHistory(query)
        // 提交后联想区收起（结果已接管页面），并取消在途联想回包。
        searchSuggestJob?.cancel()
        _state.update {
            it.copy(
                searchLoading = true,
                searchError = null,
                searchSuggestions = emptyList(),
                searchResults = emptyList(),
                searchResultsBySource = emptyMap(),
                searchCompletedSources = 0,
                searchTotalSources = 0,
                searchSourceFilter = "",
            )
        }
        searchRequests.tryEmit(SearchRequest(query = query, immediate = true))
    }

    /** 手机端切换搜索源筛选（空=全部源）。仅影响展示，不重新发起搜索。 */
    fun setSearchSourceFilter(sourceId: String) {
        _state.update { it.copy(searchSourceFilter = sourceId) }
    }

    /**
     * 手机搜索「投屏到电视」：取一部搜索结果的 DLNA 可播放地址。
     *
     * 优先用搜索结果自带的播放地址（多数源搜索已返回 playSource，无需再拉详情）；
     * 没有时拉一次详情补上 playSources，再取首选源首集地址。都取不到返回 null，
     * 由调用方提示「该结果暂无可投屏地址」。不改动 detailMovie 等导航状态，纯粹取址。
     */
    suspend fun ensureCastUrlForMovie(movie: Movie): String? {
        fun firstEpisodeUrl(m: Movie): String? =
            m.playSources.firstOrNull { it.episodes.isNotEmpty() }
                ?.episodes?.firstOrNull()?.url
                ?.takeIf { it.isNotBlank() }
        firstEpisodeUrl(movie)?.let { return it }
        // v1.0.66：不等所有备用源，首个拿到可播地址即返回；外层总超时兜底。
        // 外部取消必须原样抛出，不能被 runCatching 吞掉（否则页面销毁后仍可能写回状态）。
        return try {
            withTimeoutOrNull(CAST_DETAIL_LOOKUP_TIMEOUT_MS) {
                repository.getDetailProgressively(movie.apiLineId, movie.id)
                    .firstOrNull { update -> firstEpisodeUrl(update.movie) != null }
                    ?.let { firstEpisodeUrl(it.movie) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            null
        }
    }

    private fun followKey(movie: Movie): String = "${movie.apiLineId}:${movie.id}"

    /** 收藏/追更状态查询：UI 按钮据此切换文案与选中态。 */
    fun followStateOf(movie: Movie): FollowState =
        _state.value.followEntries.firstOrNull { it.mediaKey == followKey(movie) }?.state
            ?: FollowState.None

    fun toggleFavorite(movie: Movie) {
        val next = if (followStateOf(movie) == FollowState.Favorite) FollowState.None else FollowState.Favorite
        updateFollow(movie, next)
    }

    fun toggleFollowing(movie: Movie) {
        val next = if (followStateOf(movie) == FollowState.Following) FollowState.None else FollowState.Following
        updateFollow(movie, next)
    }

    fun removeFollow(mediaKey: String) {
        persistFollow(_state.value.followEntries.filterNot { it.mediaKey == mediaKey })
    }

    /** 收藏列表内的状态切换：只改状态与时间戳，保留片名/海报快照与已记录集数。 */
    fun setFollowState(mediaKey: String, state: FollowState) {
        val existing = _state.value.followEntries.firstOrNull { it.mediaKey == mediaKey } ?: return
        val now = System.currentTimeMillis()
        val next = existing.copy(
            state = state,
            lastCheckedAtMs = if (state == FollowState.Following && existing.lastCheckedAtMs <= 0L) now else existing.lastCheckedAtMs,
            updatedAtMs = now,
        )
        persistFollow(_state.value.followEntries.map { if (it.mediaKey == mediaKey) next else it })
    }

    private fun updateFollow(movie: Movie, state: FollowState) {
        val key = followKey(movie)
        val now = System.currentTimeMillis()
        val existing = _state.value.followEntries.firstOrNull { it.mediaKey == key }
        val episodeCount = movie.playSources.maxOfOrNull { it.episodes.size } ?: 0
        val entry = if (state == FollowState.None) {
            null
        } else {
            FollowEntry(
                mediaKey = key,
                state = state,
                title = movie.name,
                posterUrl = movie.posterUrl,
                latestKnownEpisode = maxOf(existing?.latestKnownEpisode ?: 0, episodeCount),
                lastCheckedAtMs = if (state == FollowState.Following) now else existing?.lastCheckedAtMs ?: 0L,
                updatedAtMs = now,
            )
        }
        persistFollow(_state.value.followEntries.filterNot { it.mediaKey == key } + listOfNotNull(entry))
    }

    private fun persistFollow(entries: List<FollowEntry>) {
        val sorted = entries.sortedByDescending { it.updatedAtMs }
        _state.update { it.copy(followEntries = sorted) }
        viewModelScope.launch(Dispatchers.IO) { followEntryStore.save(sorted) }
    }

    // ---- 节目预约（EPG 到点提醒）----

    /** 启动加载：清理过期项后写回，并立即补触发宽限窗口内漏掉的提醒（不等首个 30s tick）。 */
    private fun loadEpgReminders() {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val pruned = EpgReminderPolicy.prune(epgReminderStore.load(), now)
            val lead = EpgReminderPolicy.normalizeLead(epgReminderStore.loadLeadMinutes())
            epgReminderStore.save(pruned)
            _state.update { it.copy(epgReminders = pruned, epgReminderLeadMinutes = lead) }
            // 重启补触发：进程被杀期间错过、但仍在宽限窗口内的提醒此刻逐条处理；
            // 每轮都把 fired 落盘，循环必然收敛（最多条数 = 预约总数）。
            while (checkEpgReminders()) { /* 继续处理剩余到期项 */ }
        }
    }

    /**
     * 应用内轮询触发提醒：进程存活期间按 30 秒检查一次。
     * 进程被杀后不保证准时（不引入 AlarmManager/前台服务，避免新增权限与后台唤醒开销）；
     * 下次启动时 [loadEpgReminders] 会清理过期项并对宽限窗口内的漏提醒逐条补触发。
     */
    private fun startEpgReminderTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(EPG_REMINDER_TICK_MS)
                checkEpgReminders()
            }
        }
    }

    /** 单轮检查：处理本轮全部到期项（最早开播优先），先落盘 fired 再弹通知，避免重复提醒。返回是否处理了至少一条。 */
    private fun checkEpgReminders(): Boolean {
        val now = System.currentTimeMillis()
        val current = _state.value.epgReminders
        if (current.isEmpty()) return false
        val pruned = EpgReminderPolicy.prune(current, now)
        val dueList = EpgReminderPolicy.dueList(pruned, now)
        if (dueList.isEmpty()) {
            if (pruned.size != current.size) persistEpgReminders(pruned)
            return false
        }
        var updated = pruned
        dueList.forEach { due ->
            updated = EpgReminderPolicy.markFired(updated, due.id)
            com.tvbox.app.data.EpgReminderNotifier.notifyIfAllowed(appContext, due)
        }
        persistEpgReminders(updated)
        // 应用内弹窗一次展示一条：多条同发时保留最早开播的一条，其余由通知栏逐条展示（ID 按条目区分）。
        _state.update { it.copy(pendingEpgReminder = dueList.first()) }
        return true
    }

    /** 该节目是否已预约；UI 据此在「预约/取消预约」之间切换。 */
    fun epgReminderFor(channel: LiveChannel, program: EpgProgram): EpgReminder? {
        val key = EpgReminderPolicy.channelKeyOf(channel)
        val id = EpgReminderPolicy.idOf(key, program.startMs, program.title)
        return _state.value.epgReminders.firstOrNull { it.id == id }
    }

    /** 预约一条未开播节目；已开播或提前量已过则给出明确提示。 */
    fun addEpgReminder(
        channel: LiveChannel,
        program: EpgProgram,
        leadMinutes: Int = _state.value.epgReminderLeadMinutes,
    ) {
        val now = System.currentTimeMillis()
        if (!program.isUpcoming(now)) {
            _state.update { it.copy(epgReminderMessage = "该节目已开播，无法预约") }
            return
        }
        val key = EpgReminderPolicy.channelKeyOf(channel)
        val reminder = EpgReminder(
            id = EpgReminderPolicy.idOf(key, program.startMs, program.title),
            channelKey = key,
            channelName = channel.name,
            groupName = channel.groupName,
            tvgId = channel.tvgId,
            programTitle = program.title,
            startMs = program.startMs,
            stopMs = program.stopMs,
            leadMinutes = EpgReminderPolicy.normalizeLead(leadMinutes),
        )
        if (reminder.triggerAtMs <= now) {
            _state.update { it.copy(epgReminderMessage = "开播时间太近，请选更近的提前量或直接观看") }
            return
        }
        persistEpgReminders(EpgReminderPolicy.upsert(_state.value.epgReminders, reminder))
        _state.update { it.copy(epgReminderMessage = "已预约：${reminder.label}") }
    }

    fun removeEpgReminder(id: String) {
        persistEpgReminders(_state.value.epgReminders.filterNot { it.id == id })
        _state.update { it.copy(epgReminderMessage = "已取消预约") }
    }

    /** EPG 面板行点击：已预约则取消，否则按当前提前量新增。 */
    fun toggleEpgReminder(
        channel: LiveChannel,
        program: EpgProgram,
        leadMinutes: Int = _state.value.epgReminderLeadMinutes,
    ) {
        val existing = epgReminderFor(channel, program)
        if (existing != null) removeEpgReminder(existing.id)
        else addEpgReminder(channel, program, leadMinutes)
    }

    private fun persistEpgReminders(reminders: List<EpgReminder>) {
        val sorted = reminders.sortedBy { it.startMs }
        _state.update { it.copy(epgReminders = sorted) }
        viewModelScope.launch(Dispatchers.IO) { epgReminderStore.save(sorted) }
    }

    /**
     * 设置页快捷入口：预约「当前直播频道的下一档节目」。
     * 电视端直播浮层是面板级单焦点 + 索引路由（不逐行 focusable），
     * 因此节目行的精确预约放在手机 EPG 面板，TV 端用这个免聚焦的快捷键覆盖主要场景。
     */
    fun addNextEpgReminder(leadMinutes: Int = _state.value.epgReminderLeadMinutes) {
        val state = _state.value
        val channel = state.live.channels.getOrNull(state.live.channelIndex)
        if (channel == null) {
            _state.update { it.copy(epgReminderMessage = "请先进入一次电视直播加载频道列表") }
            return
        }
        val next = liveEpgNext(channel)
        if (next == null) {
            _state.update { it.copy(epgReminderMessage = "当前频道暂无后续节目单") }
            return
        }
        addEpgReminder(channel, next, leadMinutes)
    }

    /** 清空全部预约（设置页危险操作，走二次确认由 UI 负责）。 */
    fun clearEpgReminders() {
        persistEpgReminders(emptyList())
        _state.update { it.copy(epgReminderMessage = "已清空全部节目预约") }
    }

    /** 消费顶层提醒弹窗（关闭或跳频道后调用）。 */
    fun consumePendingEpgReminder() {
        _state.update { it.copy(pendingEpgReminder = null) }
    }

    /** 消费一次性结果提示。 */
    fun consumeEpgReminderMessage() {
        _state.update { it.copy(epgReminderMessage = null) }
    }

    /** 设置页修改新增预约的默认提前量（同时持久化，重启后沿用）。 */
    fun updateEpgReminderLeadMinutes(minutes: Int) {
        val normalized = EpgReminderPolicy.normalizeLead(minutes)
        _state.update { it.copy(epgReminderLeadMinutes = normalized) }
        viewModelScope.launch(Dispatchers.IO) { epgReminderStore.saveLeadMinutes(normalized) }
    }

    /**
     * 一键跳频道：切到直播页并选中预约频道。
     * 频道列表可能尚未加载，故把目标身份记入 pending 键，由 loadLiveChannels 成功后落地；
     * 已加载时直接定位，避免额外刷新。
     */
    fun openEpgReminderChannel(reminder: EpgReminder) {
        consumePendingEpgReminder()
        cancelDetailLoads()
        val channels = _state.value.live.channels
        val index = channels.indexOfFirst { EpgReminderPolicy.channelKeyOf(it) == reminder.channelKey }
        if (index >= 0) {
            selectLiveChannel(index)
            _state.update {
                it.navigateTo(TvScreen.Live)
            }
        } else {
            pendingEpgReminderChannelKey = reminder.channelKey
            openLive()
        }
    }


    /**
     * 详情渐进加载完成后回写追更集数；只有 Following 且集数真的上涨才提升级提示。
     * 不弹系统通知（P2 才做后台检查与通知），这里只更新首页可见提示与已检查时间。
     */
    private fun recordFollowEpisodes(movie: Movie) {
        val key = followKey(movie)
        val previous = _state.value.followEntries.firstOrNull { it.mediaKey == key } ?: return
        val count = movie.playSources.maxOfOrNull { it.episodes.size } ?: 0
        if (count <= previous.latestKnownEpisode) return
        val now = System.currentTimeMillis()
        val next = previous.copy(
            latestKnownEpisode = count,
            lastCheckedAtMs = now,
            updatedAtMs = now,
            // 已有基线且集数真的上涨才落「每周几更新」观察；首次建档不算更新。
            updateWeekdayCounts = if (previous.latestKnownEpisode > 0) {
                com.tvbox.app.domain.recordWeekdayObservation(previous.updateWeekdayCounts, now)
            } else {
                previous.updateWeekdayCounts
            },
        )
        if (FollowPolicy.shouldNotify(previous, next)) {
            val schedule = com.tvbox.app.domain.formatUpdateSchedule(next.updateWeekdayCounts)
            _state.update {
                it.copy(homeNotice = "追更《${movie.name}》更新到第 $count 集" + (schedule?.let { s -> "（$s）" } ?: ""))
            }
        }
        persistFollow(_state.value.followEntries.map { if (it.mediaKey == key) next else it })
    }

    fun openDetail(movieId: Int, apiLineId: String = _state.value.selectedApiLineId) {
        historyResumeJob?.cancel()
        detailJob?.cancel()
        detailSourceTestJob?.cancel()
        // 记录本次请求的影片与来源：详情加载失败时 detailMovie 仍为 null，
        // 「重试」需要靠它复现同一请求，否则只会拿默认源去查另一个源才有的影片。
        val requestKey = movieId to apiLineId
        lastDetailRequest = requestKey
        val current = _state.value
        val returnScreen = when (current.screen) {
            TvScreen.Search -> TvScreen.Search
            TvScreen.History -> TvScreen.History
            TvScreen.Favorites -> TvScreen.Favorites
            TvScreen.Settings -> TvScreen.Settings
            TvScreen.Detail -> current.detailReturnScreen
            else -> TvScreen.Home
        }
        _state.update {
            it.copy(
                screen = TvScreen.Detail,
                detailReturnScreen = returnScreen,
                detailMovie = null,
                detailLoading = true,
                detailError = null,
                detailCompletedSources = 0,
                detailTotalSources = 0,
                source = it.source.copy(
                    detailTesting = false,
                    detailTestCompleted = 0,
                    detailTestTotal = 0,
                    detailMessage = null,
                ),
                selectedSourceIndex = 0,
                selectedEpisodeIndex = 0,
                playerSourceIndex = 0,
                playerEpisodeIndex = 0,
                playerStartPositionMs = 0L,
            )
        }
        detailJob = viewModelScope.launch {
            var receivedPrimary = false
            var receivedError = false
            try {
                repository.getDetailProgressively(apiLineId = apiLineId, id = movieId).collect { update ->
                    // 渐进补线的迟到结果只属于本次请求；换片/返回后不得覆盖新详情。
                    if (lastDetailRequest != requestKey) return@collect
                    if (_state.value.screen == TvScreen.Player) {
                        // 播放中不中断补线：把后到的同名源线路追加进线路池，
                        // 播放管家的换线候选随详情进度持续变大；只追加线路，
                        // 不改当前选中源/集数/进度，避免打断正在播的画面。
                        if (update.error != null) return@collect
                        _state.update { current ->
                            val active = current.detailMovie ?: return@update current
                            if (active.id != update.movie.id || active.apiLineId != update.movie.apiLineId) {
                                return@update current
                            }
                            val merged = (active.playSources + update.movie.playSources)
                                .distinctBy { source -> source.episodes.map { it.url } }
                            if (merged.size == active.playSources.size &&
                                current.detailCompletedSources == update.completedSources
                            ) {
                                return@update current
                            }
                            current.copy(
                                detailMovie = active.copy(playSources = merged),
                                detailCompletedSources = update.completedSources,
                                detailTotalSources = update.totalSources,
                            )
                        }
                        return@collect
                    }
                    if (_state.value.screen != TvScreen.Detail) return@collect
                    // 主源获取失败（repository 发出降级 error 信号）：直接展示错误，不进入正常渲染。
                    if (update.error != null) {
                        receivedError = true
                        _state.update {
                            it.copy(
                                detailLoading = false,
                                detailError = update.error,
                                detailMovie = null,
                            )
                        }
                        return@collect
                    }
                    receivedPrimary = true
                    val isFirstDetail = _state.value.detailMovie == null
                    val historyForResume = if (isFirstDetail) {
                        val current = _state.value.historyItems
                        if (current.isNotEmpty() || _state.value.historyLoaded) {
                            current
                        } else {
                            runCatching { historyRepository.getHistory() }.getOrDefault(emptyList())
                        }
                    } else {
                        emptyList()
                    }
                    _state.update { state ->
                        val selection = if (state.detailMovie == null) {
                            resolveBestPlaybackSelection(
                                state = state,
                                movie = update.movie,
                                requestedSourceIndex = update.movie.preferredSourceIndex(),
                                episodeIndex = 0,
                            )
                        } else {
                            null
                        }
                        val sourceIndex = selection?.sourceIndex ?: state.selectedSourceIndex.coerceIn(
                            0,
                            update.movie.playSources.lastIndex.coerceAtLeast(0),
                        )
                        val selectedEpisodeIndex = selection?.episodeIndex ?: 0
                        // 本机有这部影片的观看记录时，详情页默认停在上次看到的那条线路与那一集：
                        // 否则「播放」按钮会从第 1 集开头起播，用户得自己再找回进度。
                        val resumeHistory = if (state.historyItems.isNotEmpty()) state.historyItems else historyForResume
                        val resume = if (state.detailMovie == null) {
                            findResumePoint(update.movie, resumeHistory)
                        } else {
                            null
                        }
                        val mergedHistory = if (
                            state.detailMovie == null &&
                            state.historyItems.isEmpty() &&
                            historyForResume.isNotEmpty()
                        ) {
                            historyForResume.take(
                                com.tvbox.app.domain.MemoryGovernor.effectivePosterLimit(
                                    state.appSettings.historyMaxItems,
                                    currentMemoryTier(),
                                ),
                            )
                        } else {
                            state.historyItems
                        }
                        state.copy(
                            detailMovie = update.movie,
                            detailLoading = false,
                            detailError = null,
                            detailCompletedSources = update.completedSources,
                            detailTotalSources = update.totalSources,
                            selectedSourceIndex = resume?.sourceIndex ?: sourceIndex,
                            selectedEpisodeIndex = resume?.episodeIndex ?: selectedEpisodeIndex,
                            playerSourceIndex = resume?.sourceIndex ?: sourceIndex,
                            playerEpisodeIndex = resume?.episodeIndex ?: selectedEpisodeIndex,
                            playerStartPositionMs = resume?.positionMs ?: 0L,
                            historyItems = mergedHistory,
                            historyLoaded = if (mergedHistory.isNotEmpty()) true else state.historyLoaded,
                        )
                    }
                    // 追更条目在详情拿到真实集数后回写：集数上涨才提示，避免每次进详情都刷通知。
                    recordFollowEpisodes(update.movie)
                    if (update.completedSources >= update.totalSources) {
                        val movieKey = "${update.movie.apiLineId}:${update.movie.id}"
                        if (detailAutoTestedKey != movieKey) {
                            detailAutoTestedKey = movieKey
                            testDetailSourceSpeeds()
                        }
                    }
                }
                if (!receivedPrimary && !receivedError) {
                    TLog.w(DETAIL_LOG_TAG) { "【详情为空】movieId=$movieId 未收到主源数据" }
                    _state.update {
                        it.copy(detailLoading = false, detailError = "影片详情不存在")
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                TLog.w(DETAIL_LOG_TAG) { "【详情加载失败】movieId=$movieId type=${error::class.simpleName} msg=${error.userMessage()}" }
                _state.update {
                    it.copy(detailLoading = false, detailError = error.userMessage())
                }
            }
        }
    }

    /** FongMi Site.changeable=0：禁止从该站切换其他播放源。 */
    private fun isSourceChangeForbidden(state: TvBoxUiState, apiLineId: String): Boolean {
        if (apiLineId.isBlank()) return false
        return state.appSettings.customVideoApiLines.firstOrNull { it.id == apiLineId }
            ?.baseUrl
            ?.let { com.tvbox.app.spider.SpiderSourceCodec.decode(it) }
            ?.changeable == false
    }

    fun openPlayer(sourceIndex: Int, episodeIndex: Int, startPositionMs: Long = 0L) {
        _state.update { state ->
            val movie = state.detailMovie
            val maxSourceIndex = (movie?.playSources?.lastIndex ?: 0).coerceAtLeast(0)
            val requestedSourceIndex = sourceIndex.coerceIn(0, maxSourceIndex)
            val requestedSource = movie?.playSources?.getOrNull(requestedSourceIndex)
            val requestedEpisodeIndex = episodeIndex.coerceIn(
                0,
                (requestedSource?.episodes?.lastIndex ?: 0).coerceAtLeast(0),
            )
            val selection = movie?.let {
                resolveBestPlaybackSelection(
                    state = state,
                    movie = it,
                    requestedSourceIndex = requestedSourceIndex,
                    episodeIndex = requestedEpisodeIndex,
                )
            }
            val selectedSourceIndex = selection?.sourceIndex ?: requestedSourceIndex
            val selectedSource = movie?.playSources?.getOrNull(selectedSourceIndex)
            val selectedEpisodeIndex = (selection?.episodeIndex ?: requestedEpisodeIndex).coerceIn(
                0,
                (selectedSource?.episodes?.lastIndex ?: 0).coerceAtLeast(0),
            )
            val resolvedStartPositionMs = if (
                selectedSourceIndex != requestedSourceIndex || selectedEpisodeIndex != requestedEpisodeIndex
            ) {
                movie?.let { m ->
                    resumePositionForEpisode(
                        movie = m,
                        historyItems = state.historyItems,
                        sourceIndex = selectedSourceIndex,
                        episodeIndex = selectedEpisodeIndex,
                    )
                } ?: 0L
            } else {
                startPositionMs.coerceAtLeast(0L)
            }
            state.copy(
                screen = TvScreen.Player,
                selectedSourceIndex = selectedSourceIndex,
                selectedEpisodeIndex = selectedEpisodeIndex,
                playerSourceIndex = selectedSourceIndex,
                playerEpisodeIndex = selectedEpisodeIndex,
                playerStartPositionMs = resolvedStartPositionMs,
                playerPlayWhenReady = true,
            )
        }
        val updated = _state.value
        prefetchPlaybackForEpisode(updated.playerSourceIndex, updated.playerEpisodeIndex)
    }

    /**
     * 起播预取：当前集是 jar 占位 id 时，在后台提前调一次 playerContent，
     * 与 PlayerScreen 组合/播放器创建并行；SpiderApi 单飞保证与起播请求只发一次。
     */
    fun prefetchPlaybackForEpisode(sourceIndex: Int, episodeIndex: Int) {
        val state = _state.value
        val source = state.detailMovie?.playSources?.getOrNull(sourceIndex) ?: return
        val raw = source.episodes.getOrNull(episodeIndex)?.url ?: return
        val decoded = com.tvbox.app.spider.PlaybackPlayUrl.decode(raw) ?: return
        if (!decoded.needsPlayerContent) return
        val lineId = decoded.lineId.ifBlank { source.lineId }
        playbackPrefetchJob?.cancel()
        playbackPrefetchJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.resolvePlayback(lineId, decoded.flag, decoded.url) }
        }
    }

    /**
     * 电视端 DLNA/UPnP 接收端入口：手机推送一个媒体地址后，直接本地播放该地址。
     *
     * 与 [openPlayer] 依赖 `detailMovie` 的已解析播放源不同，这里把外部地址包装成
     * 一个单源单集的合成 [Movie]，再复用播放页常规链路（PlayerScreen.buildVodMediaItem /
     * resolvePlaybackTarget）解析并播放。这样无需改动 PlayerScreen 的媒体构建逻辑，
     * 投屏地址也能获得统一的直链探测与请求头能力。
     *
     * [title] 来自投屏端携带的媒体标题，缺省时用「外部投屏」。
     */
    fun playExternalUrl(url: String, title: String?) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val synthetic = Movie(
            id = Int.MAX_VALUE,
            apiLineId = "external",
            apiLineName = "外部投屏",
            name = title?.takeIf { it.isNotBlank() } ?: "外部投屏",
            typeId = 0,
            typeName = "",
            posterUrl = "",
            remarks = "",
            year = "",
            area = "",
            language = "",
            actor = "",
            director = "",
            duration = "",
            description = "",
            playSources = listOf(
                PlaySource(
                    name = "外部投屏",
                    episodes = listOf(PlayEpisode(title = "外部投屏", url = trimmed)),
                ),
            ),
        )
        _state.update { state ->
            state.copy(
                screen = TvScreen.Player,
                detailMovie = synthetic,
                detailReturnScreen = state.screen.takeIf { it != TvScreen.Player } ?: state.detailReturnScreen,
                selectedSourceIndex = 0,
                selectedEpisodeIndex = 0,
                playerSourceIndex = 0,
                playerEpisodeIndex = 0,
                playerStartPositionMs = 0L,
                playerPlayWhenReady = true,
            )
        }
    }

    /** 播放时按需解析 jar 站点占位 id（对齐 FongMi：只解析当前集，不再详情阶段批量解析）。 */
    suspend fun resolvePlayback(apiLineId: String, flag: String, id: String): String? = withContext(Dispatchers.IO) {
        runCatching { repository.resolvePlayback(apiLineId, flag, id) }
            .onFailure { TLog.w("TvBoxViewModel") { "resolvePlayback 失败: ${it.message}" } }
            .getOrNull()
    }

    fun clearPlaybackStats() {
        viewModelScope.launch {
            runCatching { playbackHealthRepository.clear() }
                .onSuccess { snapshot ->
                    _state.update { it.copy(playbackHealth = snapshot) }
                }
        }
    }

    fun resumeHistory(item: WatchHistoryItem, returnScreen: TvScreen = TvScreen.Home) {
        historyResumeJob?.cancel()
        detailJob?.cancel()
        detailSourceTestJob?.cancel()
        // 续播同样记录请求身份：详情失败后「重试」靠 lastDetailRequest 复现同一请求。
        // 不记录的话，重试会打开本会话上一次 openDetail 的影片；若续播是本会话首个
        // 详情动作，lastDetailRequest 为 null，重试按钮完全无响应。
        lastDetailRequest = item.movieId to item.apiLineId
        _state.update {
            it.copy(
                screen = TvScreen.Detail,
                detailReturnScreen = returnScreen,
                detailMovie = null,
                detailLoading = true,
                detailError = null,
                source = it.source.copy(
                    detailTesting = false,
                    detailTestCompleted = 0,
                    detailTestTotal = 0,
                    detailMessage = null,
                ),
                selectedSourceIndex = item.sourceIndex,
                selectedEpisodeIndex = item.episodeIndex,
            )
        }
        historyResumeJob = viewModelScope.launch {
            var opened = false
            try {
                // 原源可能已挂/无内容：先按原记录取，失败即跨源同名找片，
                // 找片成功就把历史记录改挂新源——下次续播直达新源，不再反复撞坏源。
                val primary = runCatching { repository.getResumeDetail(item.apiLineId, item.movieId) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                    ?.takeIf { movie -> movie.playSources.any { source -> source.episodes.isNotEmpty() } }
                val movie = primary
                    ?: repository.resolveMovieOnAlternativeLine(item.apiLineId, item.movieName)
                if (movie == null) {
                    if (_state.value.screen == TvScreen.Detail) {
                        _state.update { it.copy(detailLoading = false, detailError = "原源不可用且未找到同名影片，请稍后重试或从搜索打开") }
                    }
                    return@launch
                }
                if (primary == null) {
                    lastDetailRequest = movie.id to movie.apiLineId
                    runCatching {
                        historyRepository.reassignSource(
                            oldApiLineId = item.apiLineId,
                            oldMovieId = item.movieId,
                            newApiLineId = movie.apiLineId,
                            newMovieId = movie.id,
                            newApiLineName = movie.apiLineName,
                        )
                    }.onSuccess { history -> _state.update { it.copy(historyItems = history) } }
                }
                if (_state.value.screen != TvScreen.Detail) return@launch
                val (sourceIndex, episodeIndex) = resolveHistoryPosition(movie, item)
                _state.update {
                    it.copy(
                        detailMovie = movie, detailLoading = false, detailError = null,
                        selectedSourceIndex = sourceIndex, selectedEpisodeIndex = episodeIndex,
                        playerSourceIndex = sourceIndex, playerEpisodeIndex = episodeIndex,
                        // 备用线路补齐时新片长可能更短：按历史时长 98% 钳制，
                        // 避免 seek 紧贴片尾直接触发「自动跳下一集」。
                        playerStartPositionMs = resolveResumePosition(
                            savedPositionMs = item.positionMs,
                            playerPositionMs = 0L,
                            durationMs = item.durationMs,
                            isPrepared = false,
                            sourceChanged = true,
                        ).positionMs,
                        playerPlayWhenReady = true, screen = TvScreen.Player,
                    )
                }
                opened = true
                // Append alternatives without replacing the playing source or resetting its playlist.
                repository.getDetailProgressively(movie.apiLineId, movie.id).collect { update ->
                    _state.update { current ->
                        val active = current.detailMovie
                        if (active == null || active.id != movie.id || active.apiLineId != movie.apiLineId ||
                            current.screen !in listOf(TvScreen.Player, TvScreen.Detail)) current
                        else {
                            val sources = (active.playSources + update.movie.playSources)
                                .distinctBy { source -> source.episodes.map { it.url } }
                            current.copy(detailMovie = active.copy(playSources = sources),
                                detailCompletedSources = update.completedSources, detailTotalSources = update.totalSources)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (!opened && _state.value.screen == TvScreen.Detail) _state.update {
                    it.copy(detailLoading = false, detailError = "续播加载失败，请稍后重试或从搜索重新打开影片")
                }
            }
        }
    }

    fun playNextEpisode() {
        val current = _state.value
        val episodes = current.detailMovie
            ?.playSources
            ?.getOrNull(current.playerSourceIndex)
            ?.episodes
            .orEmpty()
        if (current.playerEpisodeIndex < episodes.lastIndex) {
            _state.update {
                val nextEpisodeIndex = it.playerEpisodeIndex + 1
                it.copy(
                    selectedSourceIndex = it.playerSourceIndex,
                    selectedEpisodeIndex = nextEpisodeIndex,
                    playerEpisodeIndex = nextEpisodeIndex,
                    playerStartPositionMs = 0L,
                )
            }
        }
    }

    fun playPreviousEpisode() {
        if (_state.value.playerEpisodeIndex > 0) {
            _state.update {
                val previousEpisodeIndex = it.playerEpisodeIndex - 1
                it.copy(
                    selectedSourceIndex = it.playerSourceIndex,
                    selectedEpisodeIndex = previousEpisodeIndex,
                    playerEpisodeIndex = previousEpisodeIndex,
                    playerStartPositionMs = 0L,
                )
            }
        }
    }

    fun switchToNextPlayableSource(
        blockedSourceIndexes: Set<Int>,
        positionMs: Long,
        playWhenReady: Boolean,
        issueType: PlaybackIssueType? = null,
        autoTriggered: Boolean = true,
    ): PlaybackAgentDecision {
        val current = _state.value
        if (issueType != null) {
            recordPlaybackIssue(current, issueType)
        }
        if (autoTriggered && !current.appSettings.playbackAgentAutoSwitchEnabled) {
            return PlaybackAgentDecision(nextSourceIndex = null)
        }
        val movie = current.detailMovie ?: return PlaybackAgentDecision(nextSourceIndex = null)
        val decision = playbackAgent.selectNextSource(
            movie = movie,
            currentSourceIndex = current.playerSourceIndex,
            episodeIndex = current.playerEpisodeIndex,
            blockedSourceIndexes = blockedSourceIndexes,
            healthSnapshot = current.playbackHealth,
        )
        val nextSourceIndex = decision.nextSourceIndex ?: return decision

        if (!switchPlayerSource(nextSourceIndex, positionMs, playWhenReady)) {
            return PlaybackAgentDecision(nextSourceIndex = null)
        }
        return decision
    }

    /** 播放管家跨源救援的进行中标记：同一次只允许一路找片请求。 */
    private var playbackRescueInFlight = false

    /**
     * 播放管家线路耗尽后的最后兜底：在当前线路池之外的其它已启用源里按片名找同名影片，
     * 找到即把它的线路追加进线路池并直接切到对应集续播（不替换影片身份）。
     *
     * [onResult] 在主线程回调：true=已切到新源线路；false=未找到可用替代源。
     */
    fun rescuePlaybackAcrossSources(
        positionMs: Long,
        playWhenReady: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        if (playbackRescueInFlight) return
        val current = _state.value
        val movie = current.detailMovie ?: run { onResult(false); return }
        playbackRescueInFlight = true
        val triedLineIds = movie.playSources
            .mapNotNull { it.lineId.takeIf(String::isNotBlank) }
            .toSet()
        viewModelScope.launch {
            var rescued = false
            try {
                val alt = runCatching {
                    repository.resolveMovieOnAlternativeLine(movie.apiLineId, movie.name, triedLineIds)
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrNull()
                val newSources = alt?.playSources.orEmpty().filter { source ->
                    source.episodes.any { it.url.isNotBlank() } &&
                        movie.playSources.none { existing ->
                            existing.episodes.map { it.url } == source.episodes.map { it.url }
                        }
                }
                if (alt == null || newSources.isEmpty()) return@launch
                val active = _state.value.detailMovie ?: return@launch
                if (active.id != movie.id || active.apiLineId != movie.apiLineId) return@launch
                val episodeTitle = active.playSources
                    .getOrNull(_state.value.playerSourceIndex)
                    ?.episodes?.getOrNull(_state.value.playerEpisodeIndex)
                    ?.title.orEmpty()
                val targetIndex = active.playSources.size
                val targetEpisodeIndex = correspondingEpisodeIndex(
                    source = newSources.first(),
                    title = episodeTitle,
                    fallbackIndex = _state.value.playerEpisodeIndex,
                ) ?: 0
                _state.update { st ->
                    val playing = st.detailMovie ?: return@update st
                    st.copy(
                        detailMovie = playing.copy(playSources = playing.playSources + newSources),
                        selectedSourceIndex = targetIndex,
                        selectedEpisodeIndex = targetEpisodeIndex,
                        playerSourceIndex = targetIndex,
                        playerEpisodeIndex = targetEpisodeIndex,
                        playerStartPositionMs = positionMs,
                        playerPlayWhenReady = playWhenReady,
                    )
                }
                rescued = true
                val evidence = com.tvbox.app.domain.PlaybackEvidence(
                    atMs = System.currentTimeMillis(),
                    source = newSources.first().name.ifBlank { alt.apiLineName },
                    event = com.tvbox.app.domain.PlaybackEvidenceEvent.AutoSwitch,
                    detail = "当前源线路耗尽，跨源在「${alt.apiLineName}」找到同名影片",
                    actionResult = "已切换到新源线路继续播放",
                )
                runCatching { playbackHealthRepository.recordEvidence(evidence) }
                    .onSuccess { list -> _state.update { it.copy(playbackEvidence = list) } }
            } finally {
                playbackRescueInFlight = false
                onResult(rescued)
            }
        }
    }

    fun recordPlaybackSuccess() {
        val current = _state.value
        val key = current.playbackHealthKeyOrNull() ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            runCatching { playbackHealthRepository.recordSuccess(key, now) }
                .onSuccess { snapshot ->
                    _state.update { it.copy(playbackHealth = snapshot) }
                }
            val evidence = com.tvbox.app.domain.PlaybackEvidence(
                atMs = now,
                source = key,
                event = com.tvbox.app.domain.PlaybackEvidenceEvent.PlaybackStarted,
                detail = "本次播放成功",
            )
            runCatching { playbackHealthRepository.recordEvidence(evidence) }
                .onSuccess { list ->
                    _state.update { it.copy(playbackEvidence = list) }
                }
        }
    }

    private var lastManualLiveSwitchMs = 0L

    /** 左右切台节流：丢弃 250ms 内的重复切台，避免快速连按连续重连多频道。 */
    private fun allowManualLiveSwitch(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastManualLiveSwitchMs < 250L) return false
        lastManualLiveSwitchMs = now
        return true
    }

    /** 统一重置直播运行态：换台/换线/换源/重载频道后旧线路的容错与节流状态不再生效。 */
    private fun resetLiveChannelRuntimeState() {
        liveStallRetries = 0
        autoSwitchThrottle = resetAutoSwitchThrottle()
        lastExhaustedChannelNumber = null
        liveLineStartAtMs = System.currentTimeMillis()
    }

    fun playNextLiveChannel() {
        if (!allowManualLiveSwitch()) return
        resetLiveChannelRuntimeState()
        _state.update { state ->
            val channels = state.live.channels
            if (channels.isEmpty()) return@update state
            val nextIndex = (state.live.channelIndex + 1) % channels.size
            val channel = channels[nextIndex]
            val targetLineIndex = state.rememberedLineIndexOf(channel)
            TLog.i(VM_LIVE_LOG_TAG) { "【切换频道】next channel=${channel.groupName}/${channel.name}, lineIndex=$targetLineIndex, lines=${channel.lines.size}" }
            state.copy(
                live = state.live.copy(
                    channelIndex = nextIndex,
                    lineIndex = targetLineIndex,
                ),
            )
        }
    }

    fun playPreviousLiveChannel() {
        if (!allowManualLiveSwitch()) return
        resetLiveChannelRuntimeState()
        _state.update { state ->
            val channels = state.live.channels
            if (channels.isEmpty()) return@update state
            val previousIndex = if (state.live.channelIndex <= 0) channels.lastIndex else state.live.channelIndex - 1
            val channel = channels[previousIndex]
            val targetLineIndex = state.rememberedLineIndexOf(channel)
            TLog.i(VM_LIVE_LOG_TAG) { "【切换频道】previous channel=${channel.groupName}/${channel.name}, lineIndex=$targetLineIndex, lines=${channel.lines.size}" }
            state.copy(
                live = state.live.copy(
                    channelIndex = previousIndex,
                    lineIndex = targetLineIndex,
                ),
            )
        }
    }

    /** 关闭首页提示条（如热播/详情失败提示），避免状态变化后仍长期残留。 */
    fun dismissHomeNotice() {
        _state.update { it.copy(homeNotice = null) }
    }

    /** 更新电视直播 EPG 窄卡节目条数。 */
    fun updateEpgCardRows(rows: Int) {
        val settings = _state.value.appSettings.copy(
            epgCardRows = QuantitySettings.EpgCardRows.clamp(rows),
        )
        commitSettings(settings)
    }

    /** 更新数字选台浮层候选行数。 */
    fun updateLiveNumberMatchRows(rows: Int) {
        val settings = _state.value.appSettings.copy(
            liveNumberMatchRows = QuantitySettings.LiveNumberMatchRows.clamp(rows),
        )
        commitSettings(settings)
    }

    /** 更新数字选台前缀匹配上限。 */
    fun updateLiveNumberSearchLimit(limit: Int) {
        val settings = _state.value.appSettings.copy(
            liveNumberSearchLimit = QuantitySettings.LiveNumberSearchLimit.clamp(limit),
        )
        commitSettings(settings)
    }

    /** P1-08：更新数字选台静默自动提交超时（毫秒）；0=手动确认。 */
    fun updateLiveNumberAutoCommitMs(ms: Long) {
        val settings = _state.value.appSettings.copy(
            liveNumberAutoCommitMs = DirectTuneTimeout.clamp(ms),
        )
        commitSettings(settings)
    }

    /** 更新手机直播页「相关频道」数量。 */
    fun updateRelatedChannelCount(count: Int) {
        val settings = _state.value.appSettings.copy(
            relatedChannelCount = QuantitySettings.RelatedChannelCount.clamp(count),
        )
        commitSettings(settings)
    }

    /** 更新搜索热词条数；下次刷新热词生效。 */
    fun updateHotWordCount(count: Int) {
        val settings = _state.value.appSettings.copy(
            hotWordCount = QuantitySettings.HotWordCount.clamp(count),
        )
        commitSettings(settings)
    }

    /** 更新拼音首字母扩展候选数。 */
    fun updateSearchSuggestionCount(count: Int) {
        val settings = _state.value.appSettings.copy(
            searchSuggestionCount = QuantitySettings.SearchSuggestionCount.clamp(count),
        )
        commitSettings(settings)
    }

    /** 更新豆瓣热播每页条数；下次翻页生效。 */
    fun updateDoubanHotPageSize(size: Int) {
        val settings = _state.value.appSettings.copy(
            doubanHotPageSize = QuantitySettings.DoubanHotPageSize.clamp(size),
        )
        commitSettings(settings)
    }

    /** 更新热播点击时尝试的视频源数量。 */
    fun updateDoubanHotFallbackLines(count: Int) {
        val settings = _state.value.appSettings.copy(
            doubanHotFallbackLines = QuantitySettings.DoubanHotFallbackLines.clamp(count),
        )
        commitSettings(settings)
    }

    /** 更新首页「继续观看」条数上限。 */
    fun updateContinueWatchingMaxItems(count: Int) {
        val settings = _state.value.appSettings.copy(
            continueWatchingMaxItems = QuantitySettings.ContinueWatchingCount.clamp(count),
        )
        commitSettings(settings)
    }

    /** 更新本地观看历史保留条数，并立即收敛已加载列表。 */
    fun updateHistoryMaxItems(count: Int) {
        val settings = _state.value.appSettings.copy(
            historyMaxItems = QuantitySettings.HistoryMaxItems.clamp(count),
        )
        saveSettings(settings)
        _state.update {
            it.copy(
                appSettings = settings,
                historyItems = it.historyItems.take(
                    com.tvbox.app.domain.MemoryGovernor.effectivePosterLimit(
                        settings.historyMaxItems,
                        currentMemoryTier(),
                    ),
                ),
            )
        }
    }

    /** 更新多源搜索/详情并发数。 */
    fun updateMaxParallelSourceRequests(count: Int) {
        val value = QuantitySettings.MaxParallelSourceRequests.clamp(count)
        repository.setMaxParallelSourceRequests(value)
        val settings = _state.value.appSettings.copy(maxParallelSourceRequests = value)
        commitSettings(settings)
    }

    /** #277 更新直播切台横幅时长；0 为按设备模式自动决定。 */
    fun updateLiveInfoBannerDurationMs(ms: Long) {
        val value = LiveInfoBannerDuration.clamp(ms)
        val settings = _state.value.appSettings.copy(liveInfoBannerDurationMs = value)
        commitSettings(settings)
    }

    /** #94 更新单源超时并立即推给仓库，下一次搜索/详情按新预算执行。 */
    fun updatePerSourceTimeoutMs(ms: Long) {
        val value = PerSourceTimeout.clamp(ms)
        repository.setPerSourceTimeoutMs(value)
        val settings = _state.value.appSettings.copy(perSourceTimeoutMs = value)
        commitSettings(settings)
    }

    /** #318 更新历史隐私模式；开启后仅阻止新记录写入，不清空已有历史。 */
    fun updateHistoryPrivacyMode(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(historyPrivacyMode = enabled)
        commitSettings(settings)
    }

    /** S1-06 更新观看历史记录策略：完整 / 仅片名 / 关闭。 */
    fun updateHistoryPolicy(policy: HistoryPolicy) {
        val settings = _state.value.appSettings.copy(historyPolicy = policy)
        commitSettings(settings)
    }

    /** S1-06 更新搜索历史存活天数（0=永不清理，1/7/30 为可选档位）。 */
    fun updateSearchHistoryTtlDays(days: Int) {
        val clamped = days.coerceIn(0, 365)
        val settings = _state.value.appSettings.copy(searchHistoryTtlDays = clamped)
        commitSettings(settings)
        // v1.0.66：Store 的 ttlDays 原先只在初始化时传入，改设置后运行时不生效。
        searchHistory.setTtlDays(clamped)
        loadSearchHistory()
    }

    /** 更新观看历史存活天数（0=永不清理），与搜索历史 TTL 独立。 */
    fun updateWatchHistoryTtlDays(days: Int) {
        val clamped = days.coerceIn(0, 365)
        val settings = _state.value.appSettings.copy(watchHistoryTtlDays = clamped)
        commitSettings(settings)
        loadHistory()
    }

    /** S1-06 切换访客模式：关闭所有历史写入（观看 + 搜索），不持久化至跨会话存储。 */
    fun toggleGuestMode() {
        val settings = _state.value.appSettings.copy(guestModeActive = !_state.value.appSettings.guestModeActive)
        commitSettings(settings)
        searchHistory.isVisitorMode = settings.guestModeActive
    }

    /** #54/#266 更新硬解设备白名单（逗号分隔的 Build.MODEL 前缀）。 */
    fun updateDecoderDeviceWhitelist(value: String) {
        val settings = _state.value.appSettings.copy(decoderDeviceWhitelist = value)
        commitSettings(settings)
    }

    /** 更新自定义 User-Agent：立即推给全局 UA 持有点，下一次请求即生效。 */
    fun updateCustomUserAgent(value: String) {
        val sanitized = UserAgentSetting.sanitize(value)
        com.tvbox.app.data.network.GlobalUserAgent.value = UserAgentSetting.resolve(sanitized)
        com.tvbox.app.data.network.GlobalUserAgent.configured = sanitized
        val settings = _state.value.appSettings.copy(customUserAgent = sanitized)
        commitSettings(settings)
    }

    /** 哔哩哔哩扫码登录/退出后重置 spider 实例与播放解析缓存，使新 cookie 立即生效。 */
    fun onBilibiliAuthChanged() {
        com.tvbox.app.spider.SpiderRuntime.resetSpiders()
    }

    /**
     * 写入/更新网盘登录账号（对标 FongMi 网盘登录）。[account] 为 null 表示登出该网盘。
     * 播放网盘直链时 [com.tvbox.app.domain.NetdiskAuth] 读取本字段注入鉴权头。
     */
    fun updateNetdiskAccount(kind: com.tvbox.app.domain.NetdiskKind, account: com.tvbox.app.domain.NetdiskAccount?) {
        val current = _state.value.appSettings.netdiskAccounts
        val next = if (account == null) {
            current - kind.storageKey
        } else {
            current + (kind.storageKey to kotlinx.serialization.json.Json.encodeToString(account))
        }
        com.tvbox.app.domain.GlobalNetdiskAccounts.value = next
        com.tvbox.app.domain.NetdiskAuth.syncJarPrefs(next)
        val settings = _state.value.appSettings.copy(netdiskAccounts = next)
        commitSettings(settings)
    }

    /** 更新音乐封面 API：播放音乐（纯音频）时的背景封面 URL 模板，支持 {name} 等占位符。 */
    fun updateMusicPosterApi(value: String) {
        val settings = _state.value.appSettings.copy(musicPosterApi = value.trim())
        commitSettings(settings)
    }

    /** 更新视频源健康管理开关；打开后立即触发一次后台体检，不必等下一个周期。 */
    fun updateSourceHealthCheckEnabled(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(sourceHealthCheckEnabled = enabled)
        commitSettings(settings)
        if (enabled) {
            viewModelScope.launch { runBackgroundSourceHealthCheck() }
        }
    }

    /** 更新「打开 App 自动刷新订阅源」开关；打开后立即后台执行一次全订阅刷新。 */
    fun updateAutoRefreshSourcesEnabled(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(autoRefreshSourcesEnabled = enabled)
        commitSettings(settings)
        if (enabled) {
            startAutoRefreshSources(enabled = true)
        }
    }

    /**
     * T2-18：源体检卡「立即体检」：不管周期性开关是否关闭，马上跑一轮静默后台体检
     * （仍遵守探活冷却与「用户正在手动测速则跳过」的既有约束）。
     */
    fun runSourceHealthCheckNow() {
        viewModelScope.launch { runBackgroundSourceHealthCheck(force = true) }
    }

    /**
     * 逐站可用性巡检：对每个已启用源走一遍「首页 → 详情 → 取流」链路，
     * 逐环节记录失败点（首页超时/首页空/详情失败/无播放地址/取流失败）。
     *
     * 只依赖仓库契约（[MovieRepository]），不含任何站点特例，因此对新导入的订阅自动生效。
     * 结果写入 [SourceManagerUiState.auditSummary]，供设置页的源管理卡片展示。
     */
    fun runPlayabilityAudit() {
        if (_state.value.source.auditRunning) return
        viewModelScope.launch {
            val lines = _state.value.apiLines
            if (lines.isEmpty()) {
                _state.update {
                    it.copy(source = it.source.copy(auditSummary = "没有可巡检的视频源"))
                }
                return@launch
            }
            _state.update {
                it.copy(source = it.source.copy(auditRunning = true, auditSummary = "巡检中 0/${lines.size}"))
            }
            val perSourceBudgetMs = (_state.value.appSettings.perSourceTimeoutMs.coerceAtLeast(3_000L)) * 4
            val outcomes = java.util.Collections.synchronizedList(mutableListOf<String>())
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            try {
                kotlinx.coroutines.coroutineScope {
                    val semaphore = kotlinx.coroutines.sync.Semaphore(3)
                    lines.map { line ->
                        async(kotlinx.coroutines.Dispatchers.IO) {
                            semaphore.withPermit {
                                val verdict = runCatching { auditOneLine(line, perSourceBudgetMs) }
                                    .getOrElse { "异常（${it.message ?: it::class.java.simpleName}）" }
                                outcomes += line.name + "：" + verdict
                                val finished = done.incrementAndGet()
                                _state.update {
                                    it.copy(source = it.source.copy(auditSummary = "巡检中 $finished/${lines.size}"))
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                val failures = outcomes.filterNot { it.substringAfter("：").startsWith("可用") }
                val summary = if (failures.isEmpty()) {
                    "巡检完成：${lines.size} 个源全部可用"
                } else {
                    "巡检完成：${lines.size - failures.size}/${lines.size} 可用；失败 ${failures.size} 个\n" +
                        failures.joinToString("\n")
                }
                _state.update {
                    it.copy(source = it.source.copy(auditRunning = false, auditSummary = summary))
                }
            }
        }
    }

    /** 单源巡检：首页 → 详情 → 首集取流；返回「可用」或失败环节说明。 */
    private suspend fun auditOneLine(
        line: com.tvbox.app.domain.ApiLine,
        budgetMs: Long,
    ): String {
        val isSpider = line.baseUrls.firstOrNull()?.startsWith("tvbox-spider://") == true
        val page = kotlinx.coroutines.withTimeoutOrNull(budgetMs) {
            repository.getMovies(apiLineId = line.id, page = 1)
        } ?: return "首页超时"
        val movie = page.movies.firstOrNull() ?: return "首页无内容"
        val detail = kotlinx.coroutines.withTimeoutOrNull(budgetMs) {
            repository.getDetail(apiLineId = line.id, id = movie.id)
        } ?: return "详情失败（${movie.name}）"
        val play = detail.playSources.firstOrNull { it.episodes.isNotEmpty() } ?: return "详情无播放地址"
        val episode = play.episodes.first()
        if (com.tvbox.app.spider.isDirectPlayableUrl(episode.url)) return "可用"
        // 占位 id：走与播放时同一条链路调 playerContent，验证「解析器」这一环能否产出直链。
        val flag = play.lineId.ifBlank { play.name }
        val resolved = kotlinx.coroutines.withTimeoutOrNull(budgetMs) {
            repository.resolvePlayback(line.id, flag, episode.url)
        } ?: return "取流超时"
        if (!resolved.isNullOrBlank()) return "可用"
        return if (isSpider) "取流失败（解析器未返回地址）" else "可用（页面型地址，播放时走解析）"
    }

    /**
     * 分类巡检：强制走「电影分类 → 条目 → 详情 → 首集取流」，并跳过网盘/音乐/直播等非采集站。
     *
     * 与 [runPlayabilityAudit] 的首页巡检互补：首页首条常来自豆瓣热播/推荐位，不能代表站点
     * 自身分类页的采集能力。报告同时写入 App 外部目录（`Android/data/<pkg>/files/category-audit.md`），
     * 便于 adb pull 后归档。
     */
    fun runCategoryAudit() {
        if (_state.value.source.auditRunning) return
        viewModelScope.launch {
            val all = _state.value.apiLines
            val lines = all.filterNot { com.tvbox.app.data.CategoryAuditRunner.shouldSkip(it) }
            if (lines.isEmpty()) {
                _state.update { it.copy(source = it.source.copy(auditSummary = "没有可巡检的采集类视频源")) }
                return@launch
            }
            _state.update {
                it.copy(source = it.source.copy(auditRunning = true, auditSummary = "分类巡检中 0/${lines.size}"))
            }
            // 单环节预算：FongMi 起播没有硬超时，*Amns 系站点首次解包普遍要 20s+，
            // 15s 会把「慢」记成「死」。放到 30s 上限，失败站点各环节最多等满一次。
            // 巡检下限抬到 30s、上限 45s：用户设置的最大档只有 30s，不再让它把巡检预算压低。
            val budget = maxOf(_state.value.appSettings.perSourceTimeoutMs, 30_000L)
                .coerceAtMost(45_000L)
            runCatching {
                val dir = appContext.getExternalFilesDir(null) ?: appContext.filesDir
                java.io.File(dir, "category-audit.started").writeText("${lines.size} sites\n")
            }
            val outcomes = java.util.Collections.synchronizedList(
                mutableListOf<com.tvbox.app.data.CategoryAuditRunner.Outcome>(),
            )
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            try {
                kotlinx.coroutines.coroutineScope {
                    // jar 站点首包要 dex 解包 + HTML 解析，3 路并发互相抢 CPU 会把彼此拖成超时；
                    // 2 路更接近真实「用户只点一个站」的负载。
                    val semaphore = kotlinx.coroutines.sync.Semaphore(2)
                    lines.map { line ->
                        async(kotlinx.coroutines.Dispatchers.IO) {
                            semaphore.withPermit {
                                val outcome = runCatching {
                                    com.tvbox.app.data.CategoryAuditRunner.audit(repository, line, budget)
                                }.getOrElse {
                                    com.tvbox.app.data.CategoryAuditRunner.Outcome(
                                        siteName = line.name,
                                        crawler = com.tvbox.app.data.CategoryAuditRunner.crawlerLabel(line),
                                        category = "-",
                                        stage = "异常",
                                        ok = false,
                                        detail = it.message ?: it::class.java.simpleName,
                                    )
                                }
                                outcomes += outcome
                                val finished = done.incrementAndGet()
                                _state.update {
                                    it.copy(source = it.source.copy(auditSummary = "分类巡检中 $finished/${lines.size}"))
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                val generatedAt = java.text.SimpleDateFormat(
                    "yyyy-MM-dd HH:mm",
                    java.util.Locale.getDefault(),
                ).format(java.util.Date())
                val report = com.tvbox.app.data.CategoryAuditRunner.toMarkdown(outcomes, all.size, generatedAt)
                val path = runCatching {
                    val dir = appContext.getExternalFilesDir(null) ?: appContext.filesDir
                    java.io.File(dir, "category-audit.md").apply { writeText(report) }.absolutePath
                }.getOrNull()
                val failed = outcomes.count { !it.ok }
                val direct = outcomes.count { it.ok && !it.needsSniff && !it.needsClient }
                val sniff = outcomes.count { it.ok && it.needsSniff && !it.needsClient }
                val client = outcomes.count { it.needsClient }
                _state.update {
                    it.copy(
                        source = it.source.copy(
                            auditRunning = false,
                            auditSummary = buildString {
                                append(
                                    "分类巡检完成：直链 $direct / 需嗅探 $sniff / 需客户端 $client；" +
                                        "不可用 $failed（共 ${outcomes.size}）",
                                )
                                if (path != null) append("\n报告：$path")
                            },
                        ),
                    )
                }
            }
        }
    }

    /** 源失败熔断开关：连续超时的源自动休眠，避免反复打到坏源拖慢首屏。 */
    fun updateSourceCircuitBreakerEnabled(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(sourceCircuitBreakerEnabled = enabled)
        commitSettings(settings)
        repository.setSourceCircuitBreakerEnabled(enabled)
    }

    /** 画面亮度覆盖（0=跟随系统，1..100=百分比）。 */
    fun updatePlayerBrightness(value: Int) {
        val clamped = PlayerBrightnessSetting.clamp(value)
        if (_state.value.appSettings.playerBrightness == clamped) return
        commitSettings(_state.value.appSettings.copy(playerBrightness = clamped))
    }

    /** 片尾自动进入下一集开关。 */
    fun updateAutoNextEpisodeEnabled(enabled: Boolean) {
        if (_state.value.appSettings.autoNextEpisodeEnabled == enabled) return
        commitSettings(_state.value.appSettings.copy(autoNextEpisodeEnabled = enabled))
    }

    /** 手机端播放器手势开关。 */
    fun updatePlayerGesturesEnabled(enabled: Boolean) {
        if (_state.value.appSettings.playerGesturesEnabled == enabled) return
        commitSettings(_state.value.appSettings.copy(playerGesturesEnabled = enabled))
    }

    /** 快进/快退步长（秒）。 */
    fun updateFastSeekStepSeconds(value: Int) {
        val clamped = FastSeekSetting.clamp(value)
        if (_state.value.appSettings.fastSeekStepSeconds == clamped) return
        commitSettings(_state.value.appSettings.copy(fastSeekStepSeconds = clamped))
    }

    /** 历史页布局模式。 */
    fun updateHistoryLayout(layout: HistoryLayout) {
        if (_state.value.appSettings.historyLayout == layout) return
        commitSettings(_state.value.appSettings.copy(historyLayout = layout))
    }

    /** 历史封面更新角标开关。 */
    fun updateHistoryCoverBadgeEnabled(enabled: Boolean) {
        if (_state.value.appSettings.historyCoverBadgeEnabled == enabled) return
        commitSettings(_state.value.appSettings.copy(historyCoverBadgeEnabled = enabled))
    }

    /** 崩溃日志只本地开关。 */
    fun updateCrashLogLocalOnly(enabled: Boolean) {
        if (_state.value.appSettings.crashLogLocalOnly == enabled) return
        commitSettings(_state.value.appSettings.copy(crashLogLocalOnly = enabled))
    }

    /**
     * 手机端设置中心 v2 的通用偏好更新入口：立即持久化，不引入草稿态。
     * 具体字段的收敛（区间/枚举）由设置 UI 在 lambda 内完成，ViewModel 只负责比较与落盘。
     */
    fun updateAppSettings(transform: (AppSettings) -> AppSettings) {
        val current = _state.value.appSettings
        val next = transform(current)
        if (next != current) commitSettings(next)
    }

    /**
     * 保存一条用户自定义解析接口（[com.tvbox.app.domain.CustomParseLine]）。
     * 按 name 匹配：命中则替换，未命中则追加；用于播放时对订阅自带解析的兜底。
     */
    fun upsertCustomParseLine(line: com.tvbox.app.domain.CustomParseLine) {
        updateAppSettings { settings ->
            val existing = settings.customParseLines
            val index = existing.indexOfFirst { it.name == line.name }
            val next = if (index < 0) existing + line else existing.toMutableList().also { it[index] = line }
            settings.copy(customParseLines = next)
        }
    }

    /** 删除一条用户自定义解析接口（按 name 精确匹配）。 */
    fun deleteCustomParseLine(name: String) {
        updateAppSettings { settings ->
            settings.copy(customParseLines = settings.customParseLines.filterNot { it.name == name })
        }
    }

    /** 清空全部用户自定义解析接口。 */
    fun clearCustomParseLines() {
        updateAppSettings { settings ->
            if (settings.customParseLines.isEmpty()) settings else settings.copy(customParseLines = emptyList())
        }
    }

    fun updateScopedUserAgent(scope: String, value: String) {
        val sanitized = UserAgentSetting.sanitize(value)
        updateAppSettings { settings ->
            when (scope) {
                "api" -> settings.copy(uaForApi = sanitized)
                "spider" -> settings.copy(uaForSpider = sanitized)
                "live" -> settings.copy(uaForLive = sanitized)
                "epg" -> settings.copy(uaForEpg = sanitized)
                "playback" -> settings.copy(uaForPlayback = sanitized)
                "webview" -> settings.copy(uaForWebView = sanitized)
                else -> settings
            }
        }
    }

    fun updateDeviceMode(mode: DeviceMode) {
        if (_state.value.appSettings.deviceMode == mode) return
        val settings = _state.value.appSettings.copy(deviceMode = mode)
        val effective = settings.effectiveMode(appContext)
        _state.update { it.copy(appSettings = settings, effectiveDeviceMode = effective) }
        saveSettings(settings)
        syncDlnaRenderer()
    }

    /** 清除手动覆盖，恢复为自动识别模式。 */
    fun restoreAutoDeviceMode() {
        updateDeviceMode(DeviceMode.Auto)
    }

    /**
     * 按当前系统状态重算生效设备模式（Auto 模式下系统特征可能因插拔 HDMI /
     * 外接键鼠 / 返回前台而变化）。只更新展示用 effectiveDeviceMode，
     * 不写回用户保存的 deviceMode，避免自动识别覆盖手动值。
     */
    fun refreshEffectiveDeviceMode() {
        val current = _state.value
        val effective = current.appSettings.effectiveMode(appContext)
        if (current.effectiveDeviceMode != effective) {
            _state.update { it.copy(effectiveDeviceMode = effective) }
        }
    }

    fun updateFontScale(fontScale: TvFontScale) {
        if (_state.value.appSettings.fontScale == fontScale) return
        val settings = _state.value.appSettings.copy(fontScale = fontScale)
        commitSettings(settings)
    }

    /** 更新主题强调色方案（任务7）：切换全局 TvColors token 与 TV 焦点描边。 */
    fun updateThemeAccent(themeAccent: ThemeAccent) {
        if (_state.value.appSettings.themeAccent == themeAccent) return
        val settings = _state.value.appSettings.copy(themeAccent = themeAccent)
        commitSettings(settings)
    }

    /**
     * 手机端设置页「重置本组」：把指定分组内可直接编辑的 AppSettings 字段恢复为默认值。
     * categoryName 对应 SettingsMobileScreen 的 MobileSettingCategory.name；
     * 仅重置该分组展示的标量选项，不触碰源列表/历史等独立管理的数据。
     */
    fun resetCategorySettings(categoryName: String) {
        val current = _state.value.appSettings
        val d = AppSettings()
        val settings = when (categoryName) {
            // 通用与外观：设备 / 主题 / 更新 / 崩溃（手机端 GeneralDetail 展示的标量字段）。
            "General" -> current.copy(
                deviceMode = d.deviceMode,
                themeAccent = d.themeAccent,
                // PF-6：字号在 GeneralDetail 展示并计入偏离统计，
                // 不随本组重置就永远清不掉这条偏离项。
                fontScale = d.fontScale,
                videoGridColumns = d.videoGridColumns,
                updateChannel = d.updateChannel,
                checkUpdatesOnStartup = d.checkUpdatesOnStartup,
                crashLogLocalOnly = d.crashLogLocalOnly,
                tvDlnaRendererEnabled = d.tvDlnaRendererEnabled,
            )
            // 播放：倍速 / 亮度 / 解码 / 网络稳定性 / 换线（手机端 PlaybackDetail 展示的标量字段）。
            "Playback" -> current.copy(
                playerSpeed = d.playerSpeed,
                playerBrightness = d.playerBrightness,
                autoNextEpisodeEnabled = d.autoNextEpisodeEnabled,
                decoderStrategy = d.decoderStrategy,
                fastSeekStepSeconds = d.fastSeekStepSeconds,
                playbackAgentAutoSwitchEnabled = d.playbackAgentAutoSwitchEnabled,
                videoScaleMode = d.videoScaleMode,
                autoNextCountdownSeconds = d.autoNextCountdownSeconds,
                firstPacketTimeoutMs = d.firstPacketTimeoutMs,
                reconnectAttempts = d.reconnectAttempts,
                bufferTargetMs = d.bufferTargetMs,
                backgroundPlaybackMode = d.backgroundPlaybackMode,
                audioOutputMode = d.audioOutputMode,
                introSkipSeconds = d.introSkipSeconds,
                outroSkipSeconds = d.outroSkipSeconds,
                episodeSortReverse = d.episodeSortReverse,
                decoderDeviceWhitelist = d.decoderDeviceWhitelist,
                playerLogEnabled = d.playerLogEnabled,
            )
            // 手势与控制：手机播放手势分项 / 灵敏度 / 误触 / 锁 / 播放器按钮显隐 / 键位绑定。
            "Controls" -> current.copy(
                playerGesturesEnabled = d.playerGesturesEnabled,
                gestureLeftBrightnessEnabled = d.gestureLeftBrightnessEnabled,
                gestureRightVolumeEnabled = d.gestureRightVolumeEnabled,
                gestureHorizontalSeekEnabled = d.gestureHorizontalSeekEnabled,
                gestureDoubleTapSideEnabled = d.gestureDoubleTapSideEnabled,
                gestureDoubleTapCenterEnabled = d.gestureDoubleTapCenterEnabled,
                gestureLongPressSpeedEnabled = d.gestureLongPressSpeedEnabled,
                gesturePinchZoomEnabled = d.gesturePinchZoomEnabled,
                gestureTopSwipeBackEnabled = d.gestureTopSwipeBackEnabled,
                gestureSensitivity = d.gestureSensitivity,
                gestureEdgeGuardEnabled = d.gestureEdgeGuardEnabled,
                gestureLockEnabled = d.gestureLockEnabled,
                playerHiddenControls = d.playerHiddenControls,
                playerHiddenControlsBySurface = d.playerHiddenControlsBySurface,
                remoteKeyBindings = d.remoteKeyBindings,
            )
            // 搜索展示：热词 / 联想 / 豆瓣 / 历史保留（手机端 SearchDetail 展示的标量字段）。
            "Search" -> current.copy(
                hotWordCount = d.hotWordCount,
                searchSuggestionCount = d.searchSuggestionCount,
                doubanHotPageSize = d.doubanHotPageSize,
                doubanHotFallbackLines = d.doubanHotFallbackLines,
                searchHistoryTtlDays = d.searchHistoryTtlDays,
            )
            // 数据源与网络：UA / 超时 / 并发 / 熔断（手机端 SourcesDetail 展示的标量字段）。
            "Sources" -> current.copy(
                sourceCircuitBreakerEnabled = d.sourceCircuitBreakerEnabled,
                sourceHealthCheckEnabled = d.sourceHealthCheckEnabled,
                autoRefreshSourcesEnabled = d.autoRefreshSourcesEnabled,
                customUserAgent = d.customUserAgent,
                musicPosterApi = d.musicPosterApi,
                perSourceTimeoutMs = d.perSourceTimeoutMs,
                maxParallelSourceRequests = d.maxParallelSourceRequests,
                uaScopeMode = d.uaScopeMode,
                uaForApi = d.uaForApi,
                uaForSpider = d.uaForSpider,
                uaForLive = d.uaForLive,
                uaForEpg = d.uaForEpg,
                uaForPlayback = d.uaForPlayback,
                uaForWebView = d.uaForWebView,
                uaExportRedacted = d.uaExportRedacted,
            )
            // 直播：EPG / DoH / 选台 / 少儿锁。
            "Live" -> current.copy(
                platformLiveGridColumns = d.platformLiveGridColumns,
                epgCardRows = d.epgCardRows,
                epgCacheHours = d.epgCacheHours,
                epgTimezone = d.epgTimezone,
                epgUrl = d.epgUrl,
                epgOutOfRangePolicy = d.epgOutOfRangePolicy,
                dohMode = d.dohMode,
                liveInfoBannerDurationMs = d.liveInfoBannerDurationMs,
                kidsLockPinHash = d.kidsLockPinHash,
                parentalLockEnabled = d.parentalLockEnabled,
            )
            // 历史与数据：更新策略 / 历史 / 访客。
            "Data" -> current.copy(
                updateExportBeforeInstall = d.updateExportBeforeInstall,
                updateRollbackHours = d.updateRollbackHours,
                updateStrongReminderOnly = d.updateStrongReminderOnly,
                historyPolicy = d.historyPolicy,
                watchHistoryTtlDays = d.watchHistoryTtlDays,
                historyPrivacyMode = d.historyPrivacyMode,
                historyMaxItems = d.historyMaxItems,
                continueWatchingMaxItems = d.continueWatchingMaxItems,
                homeContinueWatchingEnabled = d.homeContinueWatchingEnabled,
                historyLayout = d.historyLayout,
                historyCoverBadgeEnabled = d.historyCoverBadgeEnabled,
                guestModeActive = d.guestModeActive,
            )
            else -> return
        }
        if (settings != current) {
            commitSettings(settings)
            // 重置后同步运行时状态：搜索历史 TTL / 访客模式写入开关立即生效。
            if (categoryName == "Search" && settings.searchHistoryTtlDays != current.searchHistoryTtlDays) {
                searchHistory.setTtlDays(settings.searchHistoryTtlDays)
                loadSearchHistory()
            }
            if (categoryName == "Data" && settings.guestModeActive != current.guestModeActive) {
                searchHistory.isVisitorMode = settings.guestModeActive
            }
            if (categoryName == "Sources") {
                if (settings.perSourceTimeoutMs != current.perSourceTimeoutMs) {
                    repository.setPerSourceTimeoutMs(settings.perSourceTimeoutMs)
                }
                if (settings.customUserAgent != current.customUserAgent) {
                    com.tvbox.app.data.network.GlobalUserAgent.value =
                        com.tvbox.app.domain.UserAgentSetting.resolve(settings.customUserAgent)
                    com.tvbox.app.data.network.GlobalUserAgent.configured =
                        com.tvbox.app.domain.UserAgentSetting.sanitize(settings.customUserAgent)
                }
            }
        }
    }

    /** 手机模式首次启动引导 Banner 已展示，记录该状态避免重复弹出。 */
    fun updateMobileOnboarded() {
        if (_state.value.appSettings.mobileOnboarded) return
        val settings = _state.value.appSettings.copy(mobileOnboarded = true)
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
    }


    /** 手动切换线路后清零卡顿计数，避免旧线路的失败次数影响新线路。 */
    fun playNextLiveLine(): Boolean {
        val state = _state.value
        val channel = state.live.channels.getOrNull(state.live.channelIndex) ?: return false
        val lines = channel.lines
        if (lines.size <= 1) return false
        resetLiveChannelRuntimeState()
        val newIndex = (state.live.lineIndex + 1) % lines.size
        TLog.i(VM_LIVE_LOG_TAG) { "【手动切换线路】next channel=${channel.name}, from=${state.live.lineIndex}, to=$newIndex, url=${logSafeUrl(lines[newIndex].url)}" }
        _state.update {
            it.copy(live = it.live.copy(lineIndex = newIndex))
        }
        rememberLiveLine(channel, newIndex)
        return true
    }

    /** 手动切换线路后清零卡顿计数，避免旧线路的失败次数影响新线路。 */
    fun playPreviousLiveLine(): Boolean {
        val state = _state.value
        val channel = state.live.channels.getOrNull(state.live.channelIndex) ?: return false
        val lines = channel.lines
        if (lines.size <= 1) return false
        resetLiveChannelRuntimeState()
        val previousIndex = if (state.live.lineIndex <= 0) lines.lastIndex else state.live.lineIndex - 1
        TLog.i(VM_LIVE_LOG_TAG) { "【手动切换线路】previous channel=${channel.name}, from=${state.live.lineIndex}, to=$previousIndex, url=${logSafeUrl(lines[previousIndex].url)}" }
        _state.update {
            it.copy(live = it.live.copy(lineIndex = previousIndex))
        }
        rememberLiveLine(channel, previousIndex)
        return true
    }

    /**
     * 线路测速归属：订阅 + 频道下标 + 分组/频道名。只切线路（lineIndex）不产生新身份，
     * 频道/订阅一变，旧协程的结果就不能再写进当前频道的延迟表。
     */
    private fun currentLiveLineTestIdentity(state: TvBoxUiState): String? {
        val channel = state.live.channels.getOrNull(state.live.channelIndex) ?: return null
        return "${state.live.selectedSourceIndex}:${state.live.channelIndex}:${channel.groupName}#${channel.name}"
    }

    /**
     * 对当前频道的所有线路发起首包测速（手动触发），结果写入 [LiveUiState.lineLatencies]。
     *
     * 在线路浮层展开时调用：让用户按实际延迟挑线路，而不是逐条点播试错。
     * 置 [LiveUiState.lineTesting] 让 UI 显示「测速中…」，并在进行中忽略重复点击。
     */
    fun testLiveChannelLines() {
        if (_state.value.live.lineTesting) return
        _state.update { it.copy(live = it.live.copy(lineTesting = true)) }
        startLiveLineTestRound()
    }

    /**
     * 测速核心：并发测量当前频道所有线路首包延迟，逐条发布不可变快照。
     * 手动（[testLiveChannelLines]）与浮层自动重测共用；本函数不改 [LiveUiState.lineTesting]，
     * 由调用方决定是否显示「测速中…」（自动重测静默刷新，不抢占手动按钮状态）。
     */
    fun startLiveLineTestRound() {
        val state = _state.value
        val channel = state.live.channels.getOrNull(state.live.channelIndex) ?: return
        val lines = channel.lines
        if (lines.isEmpty()) return
        val identity = currentLiveLineTestIdentity(state) ?: return
        // 动态重测：保留上一轮延迟数值，本轮逐条覆盖（不清空），UI 不会闪回「测速中」。
        liveLineTestJob?.cancel()
        val generation = ++liveLineTestGeneration
        liveLineTestIdentity = identity
        liveLineTestJob = viewModelScope.launch {
            TLog.i(VM_LIVE_LOG_TAG) { "【线路测速】开始 channel=${channel.name}, lines=${lines.size}" }
            // async 并发，但写入统一加锁并发布不可变快照：避免多个协程同时写 mutableMap
            // 让 UI 读到半成品，同时保留「单条完成即写入」的浮层体验与原顺序。
            // 重测轮次：先把上一轮结果继承进来，本轮逐条覆盖，未完成的条目在 UI 上仍保留旧值。
            val results = LinkedHashMap<String, Long?>(state.live.lineLatencies)
            val resultsMutex = Mutex()
            fun publish(snapshot: Map<String, Long?>) {
                // 切台/换源后的迟到结果一律丢弃，不覆盖新频道数据。
                if (liveLineTestGeneration != generation || liveLineTestIdentity != identity) return
                _state.update { current ->
                    if (liveLineTestGeneration != generation || liveLineTestIdentity != identity ||
                        currentLiveLineTestIdentity(current) != identity
                    ) current
                    else current.copy(live = current.live.copy(lineLatencies = snapshot))
                }
            }
            try {
                coroutineScope {
                    lines.map { line ->
                        async {
                            val (latency, confidence) = try {
                                // 测速请求与播放共用同一 UA 口径：线路头部 > 用户自定义 UA。
                                probeLiveLineLatencyWithConfidence(
                                    line.url,
                                    line.headers.withFallbackUserAgent(
                                        com.tvbox.app.domain.UserAgentSetting.resolve(
                                            _state.value.appSettings.customUserAgent,
                                        ),
                                    ),
                                )
                            } catch (cancelled: CancellationException) {
                                // 切台/离页取消必须立即透传，否则迟到的 null 会污染新频道结果。
                                throw cancelled
                            } catch (_: Throwable) {
                                null to com.tvbox.app.domain.DurationConfidence.NONE
                            }
                            val snapshot = resultsMutex.withLock {
                                results[line.url] = latency
                                results.toMap()
                            }
                            publish(snapshot)
                            // T1-04：将时长可信度写入健康记录（幂等，不影响 UI）。
                            // 必须在测速 job 的作用域内并带 generation 校验，否则切台后的迟到结果
                            // 会脱离 liveLineTestJob 取消，污染新频道的线路质量徽章。
                            if (latency != null && liveLineTestGeneration == generation &&
                                liveLineTestIdentity == identity
                            ) {
                                val key = "live_${channel.key()}|${line.url}"
                                runCatching {
                                    playbackHealthRepository.recordSuccessWithConfidence(
                                        key = key,
                                        latencyMs = latency,
                                        durationConfidence = confidence,
                                        nowMs = System.currentTimeMillis(),
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                val snapshot = resultsMutex.withLock { results.toMap() }
                TLog.i(VM_LIVE_LOG_TAG) { "【线路测速】完成 channel=${channel.name}, " +
                        snapshot.entries.joinToString { (url, ms) -> "${logSafeUrl(url)}=${ms?.let { "${it}ms" } ?: "超时"}" } }
                if (liveLineTestGeneration == generation && liveLineTestIdentity == identity) {
                    _state.update { current ->
                        if (currentLiveLineTestIdentity(current) != identity) current
                        else current.copy(live = current.live.copy(lineLatencies = snapshot, lineTesting = false))
                    }
                }
            } finally {
                // 只清理本轮代次，避免新测速刚启动就被旧协程的 finally 误清。
                if (liveLineTestGeneration == generation && liveLineTestIdentity == identity) {
                    liveLineTestJob = null
                    liveLineTestIdentity = null
                }
            }
        }
    }

    /** 线路浮层关闭/切台即停：取消未完成的测速，并清掉属于旧频道的结果。 */
    fun cancelLiveChannelLineTest() {
        liveLineTestGeneration++
        liveLineTestJob?.cancel()
        liveLineTestJob = null
        liveLineTestIdentity = null
        val live = _state.value.live
        if (live.lineTesting || live.lineLatencies.isNotEmpty()) {
            _state.update { it.copy(live = it.live.copy(lineTesting = false, lineLatencies = emptyMap())) }
        }
    }

    fun selectLiveLine(lineIndex: Int) {
        val state = _state.value
        val channel = state.live.channels.getOrNull(state.live.channelIndex) ?: return
        if (lineIndex !in channel.lines.indices) return
        if (lineIndex == state.live.lineIndex) return
        resetLiveChannelRuntimeState()
        TLog.i(VM_LIVE_LOG_TAG) { "【手动切换线路】select channel=${channel.name}, from=${state.live.lineIndex}, to=$lineIndex, url=${logSafeUrl(channel.lines[lineIndex].url)}" }
        _state.update { it.copy(live = it.live.copy(lineIndex = lineIndex)) }
        rememberLiveLine(channel, lineIndex)
    }

    /**
     * 电视直播播放异常后的自动线路容错：
     * - [LiveLineFallbackReason.Error] 是确定性失败（播放器报错/容器不支持），直接切下一条，
     *   并把"下一条"记为该频道的首选线路——下次进台不再先撞一次死线路；
     * - 缓冲/卡死/结束类失败先原地重连当前线路（同一 URL 重新 prepare），
     *   连续 [LIVE_STALL_RETRY_BEFORE_SWITCH] 次无效才真正切线路。
     *   慢 CDN 首帧本就要几秒，一见缓冲就切线会把所有线路轮流点一遍，
     *   表现为"没坏也自动切线路"。
     */
    fun advanceLiveLineAfterFailure(reason: LiveLineFallbackReason): Boolean {
        val state = _state.value
        val channel = state.live.channels.getOrNull(state.live.channelIndex) ?: return false
        val lines = channel.lines
        if (reason != LiveLineFallbackReason.Error) {
            liveStallRetries += 1
            if (liveStallRetries < LIVE_STALL_RETRY_BEFORE_SWITCH) {
                TLog.w(VM_LIVE_LOG_TAG) { "【自动容错】reason=$reason 第 $liveStallRetries/$LIVE_STALL_RETRY_BEFORE_SWITCH 次原地重连当前线路 ${state.live.lineIndex + 1}" }
                liveLineStartAtMs = System.currentTimeMillis()
                _state.update { it.copy(live = it.live.copy(reconnectNonce = it.live.reconnectNonce + 1)) }
                return true
            }
        }
        liveStallRetries = 0
        // 抖动抑制：播放器连续报错时，退避窗口内不再连切线路，只原地重连；
        // 仍返回 true 让播放页继续尝试，避免误触发「所有线路不可用」的阻断态。
        val autoSwitchGate = gateAutoSwitch(autoSwitchThrottle, System.currentTimeMillis())
        if (autoSwitchGate is AutoSwitchGate.Defer) {
            TLog.i(VM_LIVE_LOG_TAG) { "【自动容错】退避窗口内暂不切线路，${autoSwitchGate.retryAfterMs}ms 后可再切，先原地重连" }
            liveLineStartAtMs = System.currentTimeMillis()
            _state.update { it.copy(live = it.live.copy(reconnectNonce = it.live.reconnectNonce + 1)) }
            return true
        }
        autoSwitchThrottle = (autoSwitchGate as AutoSwitchGate.Allow).nextState
        // 域名评分：本次失败先记到当前线路的域名上，下次进台排序时会被压低。
        recordLiveLineFailure(state)
        // 会话隔离：换线时跳过已连续失败到阈值的线路，避免每轮容错都撞同一条死线；
        // 全部线路被隔离时返回 -1，落入下方「线路用尽」既有分支。
        val nextIndex = liveLineQuarantine.nextUsableIndex(
            "${channel.groupName}#${channel.name}", state.live.lineIndex, lines.size,
        )
        TLog.w(VM_LIVE_LOG_TAG) { "【自动容错】reason=$reason channel=${channel.name}, currentLine=${state.live.lineIndex}, nextLine=$nextIndex, totalLines=${lines.size}" }
        if (nextIndex !in lines.indices) {
            // 所有线路均已尝试过，停止循环并提示用户。
            val channelNumber = channel.number
            if (lastExhaustedChannelNumber != channelNumber) {
                lastExhaustedChannelNumber = channelNumber
                _state.update {
                    it.copy(live = it.live.copy(notice = "频道 ${channelNumber} 所有线路均不可用，请换台或检查直播源"))
                }
            }
            TLog.w(VM_LIVE_LOG_TAG) { "【自动容错】频道 ${channel.name} 所有线路已用尽，停止切换" }
            return false
        }
        liveLineStartAtMs = System.currentTimeMillis()
        _state.update { it.copy(live = it.live.copy(lineIndex = nextIndex)) }
        if (reason == LiveLineFallbackReason.Error) {
            rememberLiveLine(channel, nextIndex)
        }
        TLog.i(VM_LIVE_LOG_TAG) { "【自动切换成功】切换到线路 ${nextIndex + 1}/${lines.size}, url=${logSafeUrl(lines[nextIndex].url)}" }
        return true
    }

    /** 播放中断后的原地重连（不换线路）：bump nonce 让播放页对当前 URL 重新 prepare。 */
    fun reconnectLiveLine() {
        liveLineStartAtMs = System.currentTimeMillis()
        _state.update { it.copy(live = it.live.copy(reconnectNonce = it.live.reconnectNonce + 1)) }
    }

    /** 设置保存失败提示消费后清空，避免重复弹出。 */
    fun consumeSettingsSaveError() {
        if (_state.value.settingsSaveError == null) return
        _state.update { it.copy(settingsSaveError = null) }
    }

    /** 通知权限被拒：记录一次性提示，UI 据此给出「重试授权」或「去设置」入口。 */
    fun reportNotificationPermissionDenied(permanent: Boolean) {
        _state.update { it.copy(notificationPermissionDenial = NotificationPermissionDenial(permanent)) }
    }

    /** 通知权限提示已展示/关闭后清空，避免重复弹出。 */
    fun consumeNotificationPermissionDenial() {
        if (_state.value.notificationPermissionDenial == null) return
        _state.update { it.copy(notificationPermissionDenial = null) }
    }

    /** 消费一次性轻提示（自动切线路/订阅切换结果）。 */
    fun consumeLiveNotice() {
        if (_state.value.live.notice == null) return
        _state.update { it.copy(live = it.live.copy(notice = null)) }
    }

    fun reportLiveNotice(message: String) {
        _state.update { it.copy(live = it.live.copy(notice = message)) }
    }

    /**
     * 当某频道所有线路均失败时，记录该频道并清除已耗尽标记（换台后重新尝试）。
     */
    fun onLiveChannelChanged() {
        lastExhaustedChannelNumber = null
    }

    /**
     * 电视直播画面就绪（STATE_READY）后调用：清零卡顿重试计数，并把一次成功记到域名评分表。
     *
     * 此前该计数只在真正切换线路时清零，会跨频道累计：
     * 连续几个频道各卡顿一次后，新频道第一次卡顿就直接换线，表现为"没坏也自动切线路"。
     */
    fun notifyLivePlaybackReady() {
        if (liveStallRetries != 0) {
            TLog.d(VM_LIVE_LOG_TAG) { "【直播就绪】画面就绪，清零卡顿重试计数（原 $liveStallRetries）" }
            liveStallRetries = 0
        }
        // 域名评分：同一 CDN 域名下所有频道的成败累计，供下次选线时优先排序。
        val state = _state.value
        val url = state.live.channels.getOrNull(state.live.channelIndex)
            ?.lines?.getOrNull(state.live.lineIndex)?.url
        val domain = url?.let { liveLineDomain(it) }
        if (domain != null && domain != lastScoredDomain) {
            lastScoredDomain = domain
            liveDomainScores?.record(domain, success = true)
        }
        // 线路级质量：以「发起选线 → 画面就绪」的耗时作为起播速度，供下次进台择优。
        val channel = state.live.channels.getOrNull(state.live.channelIndex)
        val lineIndex = state.live.lineIndex
        val startedAt = liveLineStartAtMs
        liveLineStartAtMs = null
        if (channel != null && startedAt != null && url != null) {
            val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
            liveLineQualityRecords?.record(lineQualityKey("${channel.groupName}#${channel.name}", lineIndex), elapsed, true)
        }
        // 起播成功即证明该线路当前是活的：清零会话隔离计数，并记住该频道上次播放的线路地址。
        if (channel != null) {
            liveLineQuarantine.recordSuccess("${channel.groupName}#${channel.name}", lineIndex)
            rememberLiveLine(channel, lineIndex)
        }
        prewarmAdjacentLiveChannels()
    }

    /**
     * 换台预连接：当前频道画面就绪后，对相邻频道（下/上一台）的首选线路各做一次
     * HEAD/Range 测速探测，预热 DNS、OkHttp 连接池与 CDN 边缘节点，缩短真实换台首帧。
     * 只发探测请求不取流；CRITICAL 内存档跳过，低端盒子不为预热让解码器分心；
     * 连续换台时取消旧任务，同一时刻最多一轮探测。
     */
    private fun prewarmAdjacentLiveChannels() {
        if (currentMemoryTier() == com.tvbox.app.domain.MemoryGovernor.Tier.CRITICAL) return
        val snapshot = _state.value
        if (snapshot.screen != TvScreen.Live) return
        val targets = listOfNotNull(
            snapshot.live.channels.getOrNull(snapshot.live.channelIndex + 1),
            snapshot.live.channels.getOrNull(snapshot.live.channelIndex - 1),
        )
        if (targets.isEmpty()) return
        livePrewarmJob?.cancel()
        livePrewarmJob = viewModelScope.launch(Dispatchers.IO) {
            targets.forEach { channel ->
                ensureActive()
                val line = channel.lines.getOrNull(_state.value.rememberedLineIndexOf(channel))
                    ?: return@forEach
                runCatching { measureLiveLineLatencyMs(line.url, line.headers) }
            }
        }
    }

    fun selectPlatformLiveSite(site: PlatformLiveSite) {
        _state.update {
            it.copy(
                screen = TvScreen.PlatformLive,
                platformLive = it.platformLive.copy(
                destination = PlatformLiveDestination.ParentCategories,
                selectedSite = site,
                parentCategories = emptyList(),
                selectedParentCategory = null,
                parentIndex = 0,
                selectedCategory = null,
                categoryIndex = 0,
                categories = emptyList(),
                rooms = emptyList(),
                roomIndex = 0,
                error = null,
                stream = null),
            )
        }
        loadPlatformLiveCategories(site)
    }

    fun openPlatformLiveFavorites() {
        platformLivePendingNextRoom = false
        platformLiveJob?.cancel()
        _state.update {
            it.copy(
                screen = TvScreen.PlatformLive,
                platformLive = it.platformLive.copy(
                destination = PlatformLiveDestination.Favorites,
                rooms = it.platformLive.favorites,
                roomIndex = 0,
                loading = false,
                error = null,
                stream = null),
            )
        }
    }

    fun togglePlatformLiveFavorite(room: PlatformLiveRoom) {
        viewModelScope.launch {
            platformLiveFavoritesMutex.withLock {
                runCatching { platformLiveFavoritesRepository.toggleFavorite(room) }
                    .onSuccess { favorites ->
                        _state.update { current ->
                            if (current.platformLive.destination == PlatformLiveDestination.Favorites) {
                                current.copy(platformLive = current.platformLive.copy(
                                    favorites = favorites,
                                    rooms = favorites,
                                    roomIndex = current.platformLive.roomIndex.coerceAtMost(favorites.lastIndex.coerceAtLeast(0)),
                                    favoriteError = null),
                                )
                            } else {
                                current.copy(platformLive = current.platformLive.copy(favorites = favorites, favoriteError = null))
                            }
                        }
                    }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        _state.update { it.copy(platformLive = it.platformLive.copy(favoriteError = error.userMessage())) }
                    }
            }
        }
    }

    fun selectPlatformLiveParentCategory(parentCategory: PlatformLiveParentCategory) {
        val state = _state.value
        val parentIndex = state.platformLive.parentCategories
            .indexOfFirst { it.id == parentCategory.id }
            .coerceAtLeast(0)
        val hasCategories = state.platformLive.categories.any { it.parentId == parentCategory.id }
        _state.update {
            it.copy(
                screen = TvScreen.PlatformLive,
                platformLive = it.platformLive.copy(
                destination = PlatformLiveDestination.Categories,
                selectedParentCategory = parentCategory,
                parentIndex = parentIndex,
                selectedCategory = null,
                categoryIndex = 0,
                rooms = emptyList(),
                roomIndex = 0,
                error = if (hasCategories) null else "这个大分类暂时没有可用的二级分类",
                stream = null),
            )
        }
    }

    fun selectPlatformLiveCategory(category: PlatformLiveCategory) {
        platformLivePendingNextRoom = false
        val categoryIndex = _state.value.platformLive.categories
            .indexOfFirst { it.id == category.id }
            .coerceAtLeast(0)
        _state.update {
            it.copy(
                screen = TvScreen.PlatformLive,
                platformLive = it.platformLive.copy(
                destination = PlatformLiveDestination.Rooms,
                selectedCategory = category,
                categoryIndex = categoryIndex,
                rooms = emptyList(),
                roomIndex = 0,
                roomPage = 1,
                roomPageCount = 1,
                error = null,
                stream = null),
            )
        }
        loadPlatformLiveRooms(category, reset = true)
    }

    fun loadMorePlatformLiveRooms() {
        val state = _state.value
        val category = state.platformLive.selectedCategory ?: return
        if (state.platformLive.loading || state.platformLive.loadingMore ||
            state.platformLive.roomPage >= state.platformLive.roomPageCount
        ) {
            return
        }
        loadPlatformLiveRooms(category, reset = false)
    }

    fun openPlatformLiveRoom(room: PlatformLiveRoom) {
        val index = _state.value.platformLive.rooms.indexOfFirst { it.id == room.id }
        if (index < 0) return
        platformLivePendingNextRoom = false
        rememberPlatformLiveMemory(roomId = room.id)
        _state.update {
            it.copy(
                screen = TvScreen.PlatformLive,
                platformLive = it.platformLive.copy(
                destination = PlatformLiveDestination.Player,
                playerReturnDestination = it.platformLive.destination,
                roomIndex = index,
                error = null,
                notice = null,
                stream = null),
            )
        }
        resolvePlatformLiveRoom()
    }

    fun playNextPlatformLiveRoom() {
        val state = _state.value
        val platformLive = state.platformLive
        val rooms = platformLive.rooms
        if (rooms.isEmpty()) return
        // 收藏列表没有分类分页语义，始终在已收藏房间内循环；分类房间到已加载末尾时按分页状态
        // 决定请求下一页（加载成功后自动切到新页第一间）还是回到开头。
        val paged = platformLive.playerReturnDestination != PlatformLiveDestination.Favorites &&
            platformLive.selectedCategory != null
        val decision = nextPlatformLiveRoomDecision(
            currentIndex = platformLive.roomIndex,
            loadedCount = rooms.size,
            roomPage = if (paged) platformLive.roomPage else 1,
            roomPageCount = if (paged) platformLive.roomPageCount else 1,
        )
        when (decision) {
            is PlatformLiveNextRoomDecision.SwitchTo -> {
                platformLivePendingNextRoom = false
                _state.update {
                    it.copy(platformLive = it.platformLive.copy(
                        roomIndex = decision.index,
                        error = null,
                        stream = null),
                    )
                }
                resolvePlatformLiveRoom()
            }

            PlatformLiveNextRoomDecision.LoadMore -> {
                platformLivePendingNextRoom = true
                if (!platformLive.loading && !platformLive.loadingMore) loadMorePlatformLiveRooms()
            }
        }
    }

    fun playPreviousPlatformLiveRoom() {
        val state = _state.value
        val rooms = state.platformLive.rooms
        if (rooms.isEmpty()) return
        platformLivePendingNextRoom = false
        val previousIndex = if (state.platformLive.roomIndex <= 0) rooms.lastIndex else {
            state.platformLive.roomIndex - 1
        }
        _state.update {
            it.copy(platformLive = it.platformLive.copy(
                roomIndex = previousIndex,
                error = null,
                stream = null),
            )
        }
        resolvePlatformLiveRoom()
    }

    /**
     * 播放页「节目列表」选房间：只换 roomIndex 并重新解析。
     * 不能复用 [openPlatformLiveRoom]——它会把 playerReturnDestination 改写成当前的 Player，
     * 导致之后按返回键退不出播放页。
     */
    fun switchPlatformLiveRoom(index: Int) {
        val current = _state.value
        val rooms = current.platformLive.rooms
        if (index !in rooms.indices || index == current.platformLive.roomIndex) return
        platformLivePendingNextRoom = false
        platformLiveResolveJob?.cancel()
        platformLiveRecoveryInProgress = false
        platformLiveSameLineRetries = 0
        platformLiveRecoveryWindowAttempts = 0
        rememberPlatformLiveMemory(roomId = rooms[index].id)
        _state.update {
            it.copy(platformLive = it.platformLive.copy(
                roomIndex = index,
                stream = null,
                error = null,
                notice = null,
                resolving = false,
            ))
        }
        resolvePlatformLiveRoom()
    }

    fun selectLiveChannel(index: Int) {
        resetLiveChannelRuntimeState()
        _state.update { state ->
            val channels = state.live.channels
            if (channels.isEmpty()) return@update state
            val safeIndex = index.coerceIn(0, channels.lastIndex)
            val channel = channels[safeIndex]
            state.copy(
                live = state.live.copy(
                    channelIndex = safeIndex,
                    lineIndex = state.rememberedLineIndexOf(channel),
                ),
            )
        }
    }

    /** 当前频道列表的分组名（按出现顺序去重），供两级面板展示。 */
    fun liveGroupNames(): List<String> = _state.value.live.channels
        .map { it.groupName }
        .distinct()

    /**
     * 切换直播分类（两级交互的第一级）。
     *
     * index=0 表示"全部"；1..groups 对应各分类，进入后把播放目标定位到该分类首个频道，
     * 并恢复该频道上次成功播放的线路。
     */
    fun selectLiveGroup(index: Int) {
        resetLiveChannelRuntimeState()
        _state.update { state ->
            val channels = state.live.channels
            val groups = channels.map { it.groupName }.distinct()
            if (groups.isEmpty()) return@update state
            val safeIndex = index.coerceIn(0, groups.size)
            val targetChannel = if (safeIndex == 0) {
                state.live.channelIndex.coerceIn(0, channels.lastIndex)
            } else {
                val groupName = groups[safeIndex - 1]
                channels.indexOfFirst { it.groupName == groupName }.coerceAtLeast(0)
            }
            val channel = channels.getOrNull(targetChannel)
            state.copy(
                live = state.live.copy(
                    groupIndex = safeIndex,
                    channelIndex = targetChannel,
                    lineIndex = channel?.let { state.rememberedLineIndexOf(it) } ?: 0,
                ),
            )
        }
    }

    /** 左右方向键切换分类（含"全部"）。 */
    fun cycleLiveGroup(delta: Int) {
        val groups = liveGroupNames()
        if (groups.isEmpty()) return
        val current = _state.value.live.groupIndex
        val total = groups.size + 1
        val next = (((current + delta) % total) + total) % total
        selectLiveGroup(next)
    }

    /**
     * 两级交互：进入某个分类（第一级确认键）。
     * 只改变面板层级，不动播放目标——分类页浏览期间当前频道继续播放。
     */
    fun enterLiveGroup(index: Int) {
        val groups = liveGroupNames()
        val safeIndex = index.coerceIn(0, groups.size)
        TLog.d(VM_LIVE_LOG_TAG) { "【两级交互】进入分类 index=$safeIndex, name=${groups.getOrNull(safeIndex - 1) ?: "全部"}" }
        if (_state.value.live.groupPanelStage == LiveGroupStage.Channels &&
            _state.value.live.groupIndex == safeIndex
        ) {
            return
        }
        _state.update {
            it.copy(
                live = it.live.copy(
                    groupIndex = safeIndex,
                    groupPanelStage = LiveGroupStage.Channels,
                ),
            )
        }
    }

    /** 两级交互：从频道列表返回分类列表。 */
    fun backToLiveGroups() {
        _state.update { it.copy(live = it.live.copy(groupPanelStage = LiveGroupStage.Groups)) }
    }

    /** 两级交互：每次打开直播面板都从分类层级开始，避免直接落在频道长列表上。 */
    fun showLivePanelGroups() {
        if (_state.value.live.groupPanelStage != LiveGroupStage.Groups) {
            _state.update { it.copy(live = it.live.copy(groupPanelStage = LiveGroupStage.Groups)) }
        }
    }

    /** 收藏/取消收藏当前播放的直播频道（通过频道号）。 */
    fun toggleLiveFavorite(channelNumber: Int) {
        val current = _state.value
        val favorites = current.live.favoriteChannelNumbers.toMutableSet()
        if (favorites.contains(channelNumber)) {
            favorites.remove(channelNumber)
        } else {
            favorites.add(channelNumber)
        }
        _state.update {
            it.copy(live = it.live.copy(favoriteChannelNumbers = favorites))
        }
    }

    /**
     * 收藏/取消收藏直播频道（按 `分组#频道名` 键，跨源刷新不丢失）。
     *
     * 有持久化仓库时异步落盘并以仓库返回值刷新 [LiveUiState.favoriteKeys]；
     * 仓库缺失时退回旧的仅内存 Set 语义（按键增删）。
     */
    fun toggleLiveFavorite(channel: LiveChannel) {
        val key = liveFavoriteKey(channel.groupName, channel.name)
        val legacyKey = legacyLiveFavoriteKey(channel.groupName, channel.name)
        val repository = liveFavoritesRepository
        if (repository == null) {
            _state.update { state ->
                val favorites = state.live.favoriteKeys.toMutableSet()
                val removedNew = favorites.remove(key)
                val removedLegacy = favorites.remove(legacyKey)
                if (!removedNew && !removedLegacy) favorites += key
                state.copy(live = state.live.copy(favoriteKeys = favorites))
            }
            return
        }
        viewModelScope.launch {
            liveFavoritesMutex.withLock {
                runCatching { repository.toggleFavorite(channel.groupName, channel.name) }
                    .onSuccess { keys -> _state.update { it.copy(live = it.live.copy(favoriteKeys = keys)) } }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        TLog.w(VM_LIVE_LOG_TAG, error) { "【收藏】保存失败" }
                        _state.update { it.copy(live = it.live.copy(notice = "收藏保存失败，请重试")) }
                    }
            }
        }
    }

    /** 某频道是否已收藏（兼容新旧收藏键）。 */
    fun isLiveFavorite(channel: LiveChannel): Boolean =
        containsLiveFavorite(_state.value.live.favoriteKeys, channel.groupName, channel.name)

    /** 某频道的完整节目单（已按开始时间升序）；未配置/未命中返回空列表。 */
    fun liveEpgPrograms(channel: LiveChannel): List<EpgProgram> =
        findEpgPrograms(
            map = _state.value.live.epgByChannel,
            groupName = channel.groupName,
            channelName = channel.name,
            // 台标 URL 不可能是 XMLTV 频道 id，改传源里声明的 tvg-id。
            logoId = channel.tvgId,
        )

    /** 某频道当前正在播出的节目；无节目单或不在播出时段返回 null。 */
    fun liveEpgNow(channel: LiveChannel): EpgProgram? {
        val now = System.currentTimeMillis()
        return liveEpgPrograms(channel).firstOrNull { it.startMs <= now && now < it.stopMs }
    }

    /** 某频道紧接当前节目之后的下一条节目；无节目单或已全部播完返回 null。 */
    fun liveEpgNext(channel: LiveChannel): EpgProgram? {
        val now = System.currentTimeMillis()
        return liveEpgPrograms(channel).firstOrNull { it.startMs > now }
    }

    /**
     * S3-19：节目单是否已过期（仍在渲染缓存旧数据）。
     * UI 在节目名上叠加「~」角标提示；过期时 [loadLiveEpg] 会静默后台重拉，成功后替换。
     */
    fun liveEpgStale(): Boolean {
        val live = _state.value.live
        if (live.epgByChannel.isEmpty()) return false
        return EpgCachePolicy.renderState(
            EpgData(live.epgByChannel, live.epgFetchedAtMs),
            System.currentTimeMillis(),
        ) == EpgRenderState.STALE
    }

    /** 保存/清除节目单接口地址：立即持久化，并清缓存后重新拉取。 */
    fun updateEpgUrl(url: String) {
        val trimmed = url.trim()
        if (_state.value.appSettings.epgUrl == trimmed) return
        val settings = _state.value.appSettings.copy(epgUrl = trimmed)
        _state.update {
            it.copy(
                appSettings = settings,
                // S3-19：EPG 地址变了，旧缓存的时间戳一并失效。
                live = it.live.copy(epgByChannel = emptyMap(), epgLoaded = false, epgFetchedAtMs = 0L, epgUsedUrl = null, epgLastError = null),
            )
        }
        saveSettings(settings)
        loadLiveEpg(force = true)
    }

    /** 订阅地址标签：第 0 项"合并全部"，之后为各 IPTV 订阅地址（优先显示 lives[].name）。 */
    fun liveSourceLabels(): List<String> = buildList {
        add("合并全部")
        val meta = _state.value.appSettings.liveSourceMeta
        liveRepository.sourceUrls.forEachIndexed { index, url ->
            val key = com.tvbox.app.domain.liveSourceUrlKey(url)
            add(com.tvbox.app.domain.liveSourceLabel(url, meta[key]?.name.orEmpty(), index))
        }
    }

    /** 当前生效的 IPTV 订阅地址列表（与 [liveSourceLabels] 第 1 项起一一对应）。 */
    fun liveSourceUrls(): List<String> = liveRepository.sourceUrls

    /**
     * 测试当前生效的全部 IPTV 订阅地址：逐个拉取并解析频道数，同时给出合并后的频道/线路数。
     * 结果写入 [LiveUiState.sourceTestResults]/[LiveUiState.sourceTestSummary]，供直播源管理页与切换面板展示。
     */
    fun testLiveSources() {
        if (_state.value.live.sourceTesting) return
        val specs = com.tvbox.app.domain.effectiveLiveSources(_state.value.appSettings)
        if (specs.isEmpty()) {
            _state.update {
                it.copy(live = it.live.copy(sourceTestSummary = "没有可测试的直播源"))
            }
            return
        }
        _state.update {
            it.copy(
                live = it.live.copy(
                    sourceTesting = true,
                    sourceTestResults = emptyMap(),
                    sourceTestSummary = "正在测试 ${specs.size} 个直播源…",
                ),
            )
        }
        viewModelScope.launch {
            val results = java.util.Collections.synchronizedMap(linkedMapOf<String, String>())
            val rawTexts = java.util.Collections.synchronizedList(mutableListOf<String>())
            coroutineScope {
                specs.map { spec ->
                    async(Dispatchers.IO) {
                        val key = com.tvbox.app.domain.liveSourceUrlKey(spec.url)
                        val timeoutMs = spec.timeoutSec.takeIf { it > 0 }?.times(1000L) ?: 15_000L
                        val outcome = try {
                            val raw = withTimeoutOrNull(timeoutMs) {
                                com.tvbox.app.data.HttpLiveSourceFetcher.fetch(spec)
                            }
                            if (raw == null) {
                                "超时（${timeoutMs / 1000}s）"
                            } else {
                                val dry = dryRunLiveSource(raw)
                                if (dry.ok) {
                                    rawTexts += raw
                                    "${dry.format} · ${dry.channelCount} 频道 / ${dry.lineCount} 线路 / ${dry.groupCount} 分组"
                                } else {
                                    dry.headline()
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        }
                        results[key] = outcome
                        _state.update { it.copy(live = it.live.copy(sourceTestResults = results.toMap())) }
                    }
                }.awaitAll()
            }
            val merged = runCatching {
                com.tvbox.app.domain.mergeLiveChannels(
                    rawTexts.toList().map { com.tvbox.app.domain.parseLiveChannels(it) },
                )
            }.getOrDefault(emptyList())
            val okCount = results.values.count { it.contains("频道 /") }
            val summary = buildString {
                append("测试完成：可用 $okCount/${specs.size}")
                if (merged.isNotEmpty()) {
                    append("，合并后 ${merged.size} 频道 / ${merged.sumOf { it.lines.size }} 线路")
                }
            }
            _state.update {
                it.copy(live = it.live.copy(sourceTesting = false, sourceTestSummary = summary))
            }
        }
    }

    /**
     * 切换订阅地址并重新加载频道列表。
     *
     * 统一策略：保持当前选中的**分类名**（新订阅里不存在该分类时回"全部"），
     * 分类内定位到该分类首个频道；分类也变了时播放目标随之改变。
     */
    fun selectLiveSource(index: Int) {
        val labels = liveSourceLabels()
        if (index !in labels.indices) return
        if (index == _state.value.live.selectedSourceIndex) return
        persistLiveSourceSelection(index)
        val previousGroup = _state.value.let { state ->
            val groups = state.live.channels.map { it.groupName }.distinct()
            groups.getOrNull(state.live.groupIndex - 1)
        }
        pendingLiveGroupRestore = previousGroup
        // 切订阅后旧源的容错/换台记忆不应继续生效，否则新源同号频道会被误判为已耗尽。
        resetLiveChannelRuntimeState()
        _state.update {
            it.copy(
                live = it.live.copy(
                    selectedSourceIndex = index,
                    notice = "正在切换订阅：${labels[index]}",
                ),
            )
        }
        liveRepository.setSourceSelection(index - 1)
        refreshLive()
    }

    /** 设置页快速切换 IPTV 订阅地址：只更新选择与持久化，不跳转直播页。 */
    fun selectLiveSourceFromSettings(index: Int) {
        val labels = liveSourceLabels()
        if (index !in labels.indices) return
        resetLiveChannelRuntimeState()
        val current = _state.value
        val selectedUrl = if (index <= 0) "" else liveRepository.sourceUrls.getOrNull(index - 1).orEmpty()
        val settings = current.appSettings
        val updatedSettings = if (settings.livePersistSelectedSource) {
            settings.copy(liveSelectedSourceUrl = selectedUrl)
        } else {
            settings
        }
        if (updatedSettings != settings) saveSettings(updatedSettings)
        _state.update {
            it.copy(
                appSettings = updatedSettings,
                live = it.live.copy(selectedSourceIndex = index),
            )
        }
        liveRepository.setSourceSelection(index - 1)
    }

    /** 开关「持久保存 IPTV 订阅选择」：关闭时清掉已保存选择，下次启动回到「合并全部」。 */
    fun updateLivePersistSelectedSource(enabled: Boolean) {
        val current = _state.value
        val settings = current.appSettings
        if (settings.livePersistSelectedSource == enabled) return
        val selectedIndex = current.live.selectedSourceIndex
        val selectedUrl = if (selectedIndex <= 0) "" else liveRepository.sourceUrls.getOrNull(selectedIndex - 1).orEmpty()
        val updated = settings.copy(
            livePersistSelectedSource = enabled,
            liveSelectedSourceUrl = if (enabled) selectedUrl else "",
        )
        _state.update { it.copy(appSettings = updated) }
        saveSettings(updated)
    }

    private fun persistLiveSourceSelection(index: Int) {
        val settings = _state.value.appSettings
        if (!settings.livePersistSelectedSource) return
        val selectedUrl = if (index <= 0) "" else liveRepository.sourceUrls.getOrNull(index - 1).orEmpty()
        if (settings.liveSelectedSourceUrl == selectedUrl) return
        val updated = settings.copy(liveSelectedSourceUrl = selectedUrl)
        _state.update { it.copy(appSettings = updated) }
        saveSettings(updated)
    }

    /** 左右方向键切换订阅地址（循环）。 */
    fun cycleLiveSource(delta: Int) {
        val labels = liveSourceLabels()
        if (labels.size <= 1) return
        val current = _state.value.live.selectedSourceIndex.coerceAtLeast(0)
        val next = ((current + delta) % labels.size + labels.size) % labels.size
        selectLiveSource(next)
    }

    fun selectLiveChannelNumber(number: Int): Boolean {
        val index = number - 1
        val channels = _state.value.live.channels
        if (index !in channels.indices) return false
        selectLiveChannel(index)
        return true
    }

    fun retryPlatformLiveChannel() {
        refreshPlatformLive()
    }

    fun reconnectPlatformLiveChannel() {
        // 强制重新解析意味着开启新一轮候选轮换，旧失败记录不再适用。
        platformLiveTriedCandidates.clear()
        platformLiveRotationKey = null
        platformLiveManualFallbackIndex = null
        TLog.w(VM_LIVE_LOG_TAG) { "【平台重新解析】forceRefresh=true" }
        resolvePlatformLiveRoom(forceRefresh = true)
    }

    fun switchPlatformLiveCandidate(index: Int) {
        val stream = _state.value.platformLive.stream ?: return
        val candidate = stream.candidates.getOrNull(index) ?: return
        if (platformLiveRecoveryInProgress) {
            // 用户明确的手动选择优先于自动恢复，不再静默丢弃。
            TLog.w(VM_LIVE_LOG_TAG) { "【平台手动切换候选】自动恢复进行中，仍以用户选择为准切换 to=$index" }
        }
        TLog.i(VM_LIVE_LOG_TAG) { "【平台手动切换候选】from=${stream.safeActiveCandidateIndex}, to=$index, cdn=${candidate.cdn}" }
        // 用户手动指定线路后，重置自动恢复计数与已失败候选，按用户选择开启新一轮轮换。
        platformLiveRecoveryInProgress = false
        platformLiveTriedCandidates.clear()
        platformLiveRotationKey = null
        platformLiveSameLineRetries = 0
        platformLiveRecoveryWindowAttempts = 0
        platformLiveRecoveryWindowStartMs = 0L
        // #60：记录切换前的原线路，新线路失败时回退到该线路并提示。
        val previousCandidate = stream.safeActiveCandidateIndex
        platformLiveManualFallbackIndex = if (previousCandidate != index) previousCandidate else null
        _state.update {
            it.copy(platformLive = it.platformLive.copy(
                error = null,
                notice = "已切换到线路 ${index + 1}/${stream.candidates.size}（${candidate.cdn}）",
                stream = stream.withActiveCandidate(index)),
            )
        }
    }

    /** 遥控器：切换到上一条候选线路（循环）。 */
    fun playPreviousPlatformLiveCandidate() {
        stepPlatformLiveCandidate(-1)
    }

    /**
     * 线路浮层「测速」按钮：并发测全部候选线路（含第三方代理候选）的首字节延迟，
     * 每条测完立即回写 UI，逐条实时显示，而不是等全部测完才出结果。
     *
     * 只更新延迟、不切换线路、不触发重连；第三方候选原先 latencyMs=-1 不显示，
     * 测速后与官方候选一样显示实时延迟。
     */
    fun remeasurePlatformLiveLatencies() {
        val state = _state.value
        val stream = state.platformLive.stream ?: return
        val room = state.platformLive.rooms.getOrNull(state.platformLive.roomIndex) ?: return
        val candidates = stream.candidates
        if (candidates.isEmpty()) return
        if (platformLiveLatencyMeasuring) return  // 防重入
        platformLiveLatencyMeasuring = true
        _state.update { it.copy(platformLive = it.platformLive.copy(latencyMeasuring = true)) }
        viewModelScope.launch {
            try {
            val baseHeaders = stream.headers
            coroutineScope {
                candidates.forEachIndexed { index, candidate ->
                    launch(Dispatchers.IO) {
                        val (latency, confidence) = probeLiveLineLatencyWithConfidence(candidate.url, baseHeaders)
                        val latencyInt = latency?.toInt()?.coerceAtLeast(1) ?: -1
                        // 只在房间/线路未变时回写，避免用户切台后旧结果覆盖新流。
                        _state.update { s ->
                            val cur = s.platformLive
                            val curStream = cur.stream ?: return@update s
                            if (cur.roomIndex != state.platformLive.roomIndex ||
                                cur.selectedSite?.id != state.platformLive.selectedSite?.id ||
                                cur.rooms.getOrNull(cur.roomIndex)?.id != room.id
                            ) return@update s
                            val updated = curStream.candidates.mapIndexed { i, c ->
                                if (i == index) c.copy(latencyMs = latencyInt) else c
                            }
                            s.copy(platformLive = cur.copy(
                                stream = curStream.copy(candidates = updated),
                            ))
                        }
                        // T1-04：写入时长可信度到健康记录。
                        if (latency != null) {
                            viewModelScope.launch {
                                runCatching {
                                    playbackHealthRepository.recordSuccessWithConfidence(
                                        key = "platform_${candidate.url}",
                                        latencyMs = latency,
                                        durationConfidence = confidence,
                                        nowMs = System.currentTimeMillis(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            } finally {
                platformLiveLatencyMeasuring = false
                _state.update { it.copy(platformLive = it.platformLive.copy(latencyMeasuring = false)) }
            }
        }
    }

    /** 遥控器：切换到下一条候选线路（循环）。 */
    fun playNextPlatformLiveCandidate() {
        stepPlatformLiveCandidate(1)
    }

    private fun stepPlatformLiveCandidate(delta: Int) {
        val stream = _state.value.platformLive.stream ?: return
        if (stream.candidates.size <= 1) {
            _state.update { it.copy(platformLive = it.platformLive.copy(notice = "当前直播间只有一条线路")) }
            return
        }
        val next = (stream.activeCandidateIndex + delta + stream.candidates.size) % stream.candidates.size
        switchPlatformLiveCandidate(next)
    }

    /** 消费平台直播轻提示。 */
    fun consumePlatformLiveNotice() {
        if (_state.value.platformLive.notice != null) {
            _state.update { it.copy(platformLive = it.platformLive.copy(notice = null)) }
        }
    }

    // ── 虎牙解码丢帧看门狗（自动降码率） ──────────────────────────────
    //
    // 真机实测：弱设备（如 p230）解不动蓝光 8M 1080p60，丢帧率 40%+，表现为持续
    // 卡顿 + 画面落后声音的音画不同步。播放器每 10s 上报一次窗口内渲染/丢弃帧增量；
    // 连续 3 个样本丢帧率 ≥30% 即认为解码能力不足，按 8000→2000→550 阶梯降低
    // 码率上限并强制重解析（Go 侧 pickHuyaRate 按「≤上限的最高码率」选流）。
    private var huyaHighDropStreak = 0
    private var huyaLastDowngradeAtMs = 0L

    /**
     * 播放器健康采样回调：[renderedDelta]/[droppedDelta] 为两次采样间的
     * 渲染帧/丢弃帧增量（不一定是虎牙调用，按站点过滤）。
     */
    fun notifyPlatformLiveDecodeHealth(renderedDelta: Long, droppedDelta: Long) {
        val siteId = _state.value.platformLive.selectedSite?.id ?: return
        if (siteId != "huya") return
        val total = renderedDelta + droppedDelta
        if (total <= 0) return
        val dropRatio = droppedDelta.toDouble() / total
        if (dropRatio < HUYA_DOWNGRADE_DROP_RATIO) {
            // 单次达标不算，恢复即清零；避免瞬时卡顿误降档。
            if (huyaHighDropStreak != 0) {
                huyaHighDropStreak = 0
            }
            return
        }
        huyaHighDropStreak++
        val now = System.currentTimeMillis()
        if (huyaHighDropStreak < HUYA_DOWNGRADE_STREAK ||
            now - huyaLastDowngradeAtMs < HUYA_DOWNGRADE_COOLDOWN_MS
        ) {
            TLog.w(VM_LIVE_LOG_TAG) { "【解码降档】丢帧率=${"%.0f".format(dropRatio * 100)}%，streak=$huyaHighDropStreak（等待连续${HUYA_DOWNGRADE_STREAK}个样本）" }
            return
        }
        huyaHighDropStreak = 0
        val currentCap = com.tvbox.app.data.LiveTuningDebugPrefs.loadHuyaMaxBitRate(appContext)
        val ladder = com.tvbox.app.data.LiveTuningDebugPrefs.HUYA_BITRATE_LADDER
        // 当前有效档位：0（不设上限）视同最高档；找阶梯中「严格低于当前」的下一档。
        val currentIndex = ladder.indexOfFirst { it >= (if (currentCap == 0L) Long.MAX_VALUE else currentCap) }
            .let { if (it < 0) 0 else it }
        val nextCap = ladder.getOrNull(currentIndex + 1) ?: run {
            TLog.w(VM_LIVE_LOG_TAG) { "【解码降档】已到最低档，不再降（当前上限=$currentCap）" }
            return
        }
        huyaLastDowngradeAtMs = now
        TLog.w(VM_LIVE_LOG_TAG) { "【解码降档】丢帧率=${"%.0f".format(dropRatio * 100)}% 持续${HUYA_DOWNGRADE_STREAK}个样本，码率上限 $currentCap→$nextCap，触发重解析" }
        com.tvbox.app.data.LiveTuningDebugPrefs.saveHuyaMaxBitRate(appContext, nextCap)
        _state.update {
            it.copy(platformLive = it.platformLive.copy(
                notice = "解码跟不上，已自动切换到${com.tvbox.app.data.LiveTuningDebugPrefs.huyaBitRateLabel(nextCap)}画质",
            ))
        }
        reconnectPlatformLiveChannel()
    }

    private companion object {
        /** 投屏取详情的最大等待：主源命中即返回，超时才放弃。 */
        const val CAST_DETAIL_LOOKUP_TIMEOUT_MS = 8_000L
        /** 单样本丢帧率阈值。 */
        const val HUYA_DOWNGRADE_DROP_RATIO = 0.30
        /** 连续达标样本数（每样本 10s）。 */
        const val HUYA_DOWNGRADE_STREAK = 3
        /** 两次降档最小间隔。 */
        const val HUYA_DOWNGRADE_COOLDOWN_MS = 90_000L
        /** 测速延迟结果的跨会话复用有效期：30 分钟。 */
        const val SPEED_LATENCY_TTL_MS = 30 * 60_000L
    }

    /**
     * 平台直播画面恢复（READY）后调用：清零同线路重连计数。
     *
     * 虎牙 FLV 每 ~125 秒被服务端正常关闭一次，属于常态而非线路故障。若不清零，
     * 连续两次关流就会把健康房间切到别的 CDN，制造"隔几分钟自动换线路"的现象。
     */
    /** 上次 READY 的时刻：区分「真稳定」与「READY 后秒断」（斗鱼部分 CDN 就是后者）。 */
    private var platformLiveReadyAtMs: Long = 0L

    fun notifyPlatformLivePlaybackReady() {
        val now = System.currentTimeMillis()
        // 只有距上次 READY 超过稳定窗口，才认为上一条线路真的稳定：
        // 否则「READY 后 5 秒又 ENDED」会把重试计数清零，永远卡在同一条坏 CDN 上。
        val stable = platformLiveReadyAtMs > 0L && now - platformLiveReadyAtMs >= PLATFORM_LIVE_STABLE_RESET_MS
        platformLiveReadyAtMs = now
        if (platformLiveSameLineRetries != 0 && stable) {
            TLog.d(VM_LIVE_LOG_TAG) { "【平台恢复】画面稳定 ${PLATFORM_LIVE_STABLE_RESET_MS / 1000}s，清零同线路重连计数（原 $platformLiveSameLineRetries）" }
            platformLiveSameLineRetries = 0
        }
        // #60：稳定播放才清除手动切换回退记录。
        if (platformLiveManualFallbackIndex != null && stable) {
            TLog.d(VM_LIVE_LOG_TAG) { "【平台恢复】画面稳定，清除手动切换回退记录" }
            platformLiveManualFallbackIndex = null
        }
    }

    /**
     * 平台直播断流恢复。
     *
     * 按失败性质分流（与电视直播同一套判据）：
     * - [LiveLineFallbackReason.Ended]：虎牙等平台的 FLV 带签名有效期（约 125 秒）会被服务端**正常关闭**，
     *   这不是 CDN 故障。此前把它当作换线路触发条件，导致候选线路被逐条轮询、用尽后再 forceRefresh，
     *   形成"每隔两分钟自动切线路"的循环。现改为**保持当前候选**重新解析拿新的签名地址。
     * - [LiveLineFallbackReason.Stall]：看门狗判定的卡死/首帧超时，直接换下一条候选
     *   （贴近 pure_live「失败即换线」，不再原地重试空耗两轮看门狗窗口）；仅单候选时
     *   退回同线退避重解析。
     * - [LiveLineFallbackReason.Error]：CDN/地址确实不可用，直接换下一条候选。
     *
     * 同时加限次与退避：一个时间窗内恢复次数超过上限后停止自动恢复并提示用户，
     * 避免无限轮换导致持续后台请求与流量浪费。
     */
    fun recoverPlatformLiveChannel(reason: LiveLineFallbackReason = LiveLineFallbackReason.Error) {
        val state = _state.value
        val stream = state.platformLive.stream ?: run {
            TLog.w(VM_LIVE_LOG_TAG) { "【平台恢复】无当前流，改为重新解析" }
            reconnectPlatformLiveChannel()
            return
        }
        if (platformLiveRecoveryInProgress || state.platformLive.resolving) {
            TLog.w(VM_LIVE_LOG_TAG) { "【平台恢复跳过】恢复进行中或正在解析中" }
            return
        }
        val now = System.currentTimeMillis()
        if (now - platformLiveRecoveryWindowStartMs > PLATFORM_LIVE_RECOVERY_WINDOW_MS) {
            platformLiveRecoveryWindowStartMs = now
            platformLiveRecoveryWindowAttempts = 0
        }
        if (platformLiveRecoveryWindowAttempts >= PLATFORM_LIVE_RECOVERY_MAX_ATTEMPTS) {
            TLog.e(VM_LIVE_LOG_TAG) { "【平台恢复熔断】${PLATFORM_LIVE_RECOVERY_WINDOW_MS / 1000}s 内已尝试 $platformLiveRecoveryWindowAttempts 次仍未恢复，停止自动恢复, room=${roomTag()}" }
            _state.update {
                it.copy(platformLive = it.platformLive.copy(error = "该房间线路连续失败，已停止自动重连。可手动切换线路或稍后重试。"))
            }
            return
        }
        platformLiveRecoveryWindowAttempts++
        platformLiveRecoveryInProgress = true
        TLog.w(VM_LIVE_LOG_TAG) { "【平台恢复】reason=$reason, attempt=$platformLiveRecoveryWindowAttempts/$PLATFORM_LIVE_RECOVERY_MAX_ATTEMPTS, active=${stream.safeActiveCandidateIndex}, total=${stream.candidates.size}, cdn=${stream.activeCandidateOrNull?.cdn.orEmpty()}, protocol=${stream.activeCandidateOrNull?.protocol.orEmpty()}" }
        when (reason) {
            LiveLineFallbackReason.Ended -> {
                // 服务端正常关流（虎牙等 FLV 签名到期）：优先沿用当前候选重新解析（换地址不换 CDN）。
                recoverPlatformLiveSameLineOrRotate(reason, stream)
            }
            LiveLineFallbackReason.Stall -> {
                // 看门狗判定卡死/首帧超时：不原地重试消耗两轮看门狗窗口，
                // 直接换下一条候选（贴近 pure_live「失败即换线」）；仅单候选时退回同线重试。
                if (stream.candidates.size > 1) {
                    platformLiveSameLineRetries = 0
                    rotatePlatformLiveCandidate(stream)
                } else {
                    recoverPlatformLiveSameLineOrRotate(reason, stream)
                }
            }
            LiveLineFallbackReason.Error -> {
                val fallback = platformLiveManualFallbackIndex
                val active = stream.safeActiveCandidateIndex
                if (fallback != null && fallback != active) {
                    // #60：手动切换的新线路失败，回退到原线路并提示。
                    platformLiveManualFallbackIndex = null
                    platformLiveSameLineRetries = 0
                    TLog.w(VM_LIVE_LOG_TAG) { "【平台恢复】候选 $active 切换失败，回退原线路 $fallback（共 ${stream.candidates.size}）" }
                    _state.update {
                        it.copy(platformLive = it.platformLive.copy(
                            error = null,
                            notice = "线路切换失败，已回退到原线路 ${fallback + 1}/${stream.candidates.size}",
                            stream = stream.withActiveCandidate(fallback)))
                    }
                    return
                }
                platformLiveManualFallbackIndex = null
                platformLiveSameLineRetries = 0
                rotatePlatformLiveCandidate(stream)
            }
        }
    }

    /** 优先沿用当前候选退避重解析；同线重试次数用尽后切下一条候选。 */
    private fun recoverPlatformLiveSameLineOrRotate(
        reason: LiveLineFallbackReason,
        stream: ResolvedPlatformLiveStream,
    ) {
        if (platformLiveSameLineRetries < PLATFORM_LIVE_SAME_LINE_RETRY_MAX) {
            platformLiveSameLineRetries++
            TLog.i(VM_LIVE_LOG_TAG) { "【平台恢复】保持候选 ${stream.activeCandidateIndex} 重新解析地址（第 $platformLiveSameLineRetries 次）" }
            // 任务2/3：退避交给 RecoveryBackoff 策略（按 reason 差异化基线 + 指数 + 抖动）。
            val delayMs = platformLiveBackoff.nextDelayMs(reason, platformLiveSameLineRetries)
            schedulePlatformLiveReResolve(delayMs = delayMs)
            return
        }
        TLog.w(VM_LIVE_LOG_TAG) { "【平台恢复】当前候选重连已用尽，改为切换下一条候选" }
        platformLiveSameLineRetries = 0
        rotatePlatformLiveCandidate(stream)
    }

    /** 候选轮换身份：房间 + 候选 URL 列表；仅切换 activeIndex 不改变身份。 */
    private fun platformLiveStreamKey(stream: ResolvedPlatformLiveStream): String = buildString {
        append(stream.channelId).append('\u0000')
        stream.candidates.forEach { append(it.url).append('\u0000') }
    }

    /** 切换到下一条未失败的候选 CDN；全部试过才强制重新解析。 */
    private fun rotatePlatformLiveCandidate(stream: ResolvedPlatformLiveStream) {
        // 重新解析/换房（候选列表变化）才重置；自动切换 activeIndex 产生的副本保留已失败集合。
        val key = platformLiveStreamKey(stream)
        if (platformLiveRotationKey != key) {
            platformLiveRotationKey = key
            platformLiveTriedCandidates.clear()
        }
        platformLiveTriedCandidates += stream.safeActiveCandidateIndex
        val nextIdx = nextRotatedPlatformLiveCandidate(stream, platformLiveTriedCandidates)
        val nextCandidate = nextIdx?.let { stream.candidates.getOrNull(it) }
        if (nextIdx == null || nextCandidate == null) {
            TLog.w(VM_LIVE_LOG_TAG) { "【平台恢复】候选线路已轮完一圈或无可用候选，强制重新解析" }
            platformLiveTriedCandidates.clear()
            platformLiveRotationKey = null
            platformLiveRecoveryInProgress = false
            reconnectPlatformLiveChannel()
            return
        }
        _state.update {
            it.copy(platformLive = it.platformLive.copy(
                error = null,
                notice = "已切换到线路 ${nextIdx + 1}/${stream.candidates.size}（${nextCandidate.cdn}）",
                stream = stream.withActiveCandidate(nextIdx)),
            )
        }
        TLog.i(VM_LIVE_LOG_TAG) { "【平台恢复】切换到候选线路 $nextIdx, cdn=${nextCandidate.cdn}" }
        platformLiveRecoveryInProgress = false
    }

    /** 退避后重新解析当前房间，保持当前候选下标。 */
    private fun schedulePlatformLiveReResolve(delayMs: Long) {
        val keepCandidate = _state.value.platformLive.stream?.safeActiveCandidateIndex ?: 0
        platformLiveResolveJob = relaunch(platformLiveResolveJob) {
            kotlinx.coroutines.delay(delayMs)
            platformLiveRecoveryInProgress = false
            TLog.w(VM_LIVE_LOG_TAG) { "【平台恢复】退避 ${delayMs}ms 后重新解析（候选 $keepCandidate）" }
            resolvePlatformLiveRoom(forceRefresh = true, candidateIndex = keepCandidate, isRecovery = true)
        }
    }

    private fun roomTag(): String {
        val state = _state.value
        return state.platformLive.rooms.getOrNull(state.platformLive.roomIndex)?.let { "${it.site}/${it.id}" } ?: "none"
    }

    fun switchPlayerSource(index: Int, positionMs: Long, playWhenReady: Boolean): Boolean {
        val current = _state.value
        val movie = current.detailMovie ?: return false
        if (index != current.playerSourceIndex &&
            isSourceChangeForbidden(current, movie.apiLineId)
        ) return false
        val target = com.tvbox.app.domain.resolvePlaybackSourceSwitch(
            movie, current.playerSourceIndex, current.playerEpisodeIndex, index, positionMs, playWhenReady,
        ) ?: return false
        _state.update {
            it.copy(
                playerSourceIndex = target.sourceIndex,
                selectedSourceIndex = target.sourceIndex,
                playerEpisodeIndex = target.episodeIndex,
                selectedEpisodeIndex = target.episodeIndex,
                playerStartPositionMs = target.positionMs,
                playerPlayWhenReady = target.playWhenReady,
            )
        }
        // T3-23：记录换源操作面包屑
        GlobalPlayState.breadcrumb.record(
            System.currentTimeMillis(),
            "source_switch",
            "from=${current.playerSourceIndex} to=$index"
        )
        return true
    }

    fun updatePlaybackSpeed(speed: Float) {
        val clamped = PlayerSpeedSetting.clamp(speed)
        val current = _state.value
        if (current.playerSpeed == clamped && current.appSettings.playerSpeed == clamped) return
        // 倍速属于持久化偏好：统一走 AppSettings，再由既有的单写者队列落盘。
        val settings = current.appSettings.copy(playerSpeed = clamped)
        _state.update { it.copy(playerSpeed = clamped, appSettings = settings) }
        saveSettings(settings)
    }

    fun updatePlayerPlayIntent(playWhenReady: Boolean) {
        _state.update { it.copy(playerPlayWhenReady = playWhenReady) }
    }

    fun savePlaybackProgress(positionMs: Long, durationMs: Long, snapshot: TvBoxUiState = _state.value) {
        val current = snapshot
        val movie = current.detailMovie ?: return
        if (movie.apiLineId == "external" || isOfflineDownloadLineId(movie.apiLineId)) return
        val source = movie.playSources.getOrNull(current.playerSourceIndex) ?: return
        val episode = source.episodes.getOrNull(current.playerEpisodeIndex) ?: return
        if (episode.url.isBlank()) return

        val item = WatchHistoryItem(
            movieId = movie.id,
            apiLineId = movie.apiLineId,
            apiLineName = movie.apiLineName,
            movieName = movie.name,
            posterUrl = movie.posterUrl,
            typeName = movie.typeName,
            remarks = movie.remarks,
            sourceIndex = current.playerSourceIndex,
            sourceName = source.name,
            episodeIndex = current.playerEpisodeIndex,
            episodeTitle = episode.title,
            episodeUrl = episode.url,
            // 回写前把进度钳制到本集片长，避免退出时记下超过片长的无效位置。
            positionMs = resolveResumePosition(
                savedPositionMs = positionMs,
                playerPositionMs = 0L,
                durationMs = durationMs,
                isPrepared = false,
                sourceChanged = false,
            ).positionMs,
            durationMs = durationMs.coerceAtLeast(0L),
            updatedAtEpochMs = System.currentTimeMillis(),
            // 记录当时的线路总集数：历史列表据此提示「还有 N 集」，
            // 用户不用再进详情页确认是不是更新了。
            episodeCount = source.episodes.size,
        )
        val maxItems = com.tvbox.app.domain.MemoryGovernor.effectivePosterLimit(
            _state.value.appSettings.historyMaxItems,
            currentMemoryTier(),
        )
        viewModelScope.launch {
            historyWriteMutex.withLock {
                runCatching { historyRepository.saveProgress(item, maxItems = maxItems) }
                    .onSuccess { history ->
                        _state.update { it.copy(historyItems = history) }
                    }
            }
        }
    }

    fun retryCurrent() {
        when (_state.value.screen) {
            TvScreen.Home -> refreshHome(forceRefresh = true)
            TvScreen.History -> loadHistory()
            TvScreen.Favorites -> Unit
            TvScreen.Downloads -> refreshDownloadStorage()
            TvScreen.Search -> submitSearch()
            // 详情加载失败时 detailMovie 为空，退回最近一次请求的影片与来源重试。
            TvScreen.Detail -> _state.value.detailMovie
                ?.let { openDetail(it.id, it.apiLineId) }
                ?: lastDetailRequest?.let { (movieId, lineId) -> openDetail(movieId, lineId) }
            TvScreen.Player -> Unit
            TvScreen.Live -> refreshLive()
            TvScreen.PlatformLive -> retryPlatformLiveChannel()
            TvScreen.Settings -> checkForAppUpdate(showError = true)
            TvScreen.SourceManager, TvScreen.LiveSourceManager, TvScreen.VideoSourceManager -> Unit
        }
    }

    fun goBack(): Boolean {
        // 热播解析会在数秒后强制跳详情页，用户主动返回时必须撤销，避免「返回了又被拉回去」。
        cancelDoubanHotResolve()
        val current = _state.value
        return when (current.screen) {
            TvScreen.Player -> {
                if (isOfflineDownloadLineId(current.detailMovie?.apiLineId.orEmpty())) {
                    _state.update {
                        it.copy(
                            screen = it.detailReturnScreen,
                            detailMovie = it.downloadReturnMovie,
                            downloadReturnMovie = null,
                            selectedSourceIndex = it.downloadReturnSourceIndex,
                            selectedEpisodeIndex = it.downloadReturnEpisodeIndex,
                            detailLoading = false,
                            detailError = null,
                        )
                    }
                    return true
                }
                val external = current.detailMovie?.apiLineId == "external"
                _state.update {
                    if (external) {
                        it.copy(
                            screen = it.detailReturnScreen,
                            detailMovie = null,
                            detailLoading = false,
                            detailError = null,
                        )
                    } else {
                        it.copy(
                            screen = TvScreen.Detail,
                            selectedSourceIndex = it.playerSourceIndex,
                            selectedEpisodeIndex = it.playerEpisodeIndex,
                        )
                    }
                }
                true
            }
            TvScreen.Detail -> {
                historyResumeJob?.cancel()
                detailJob?.cancel()
                _state.update { it.copy(screen = it.detailReturnScreen) }
                true
            }
            TvScreen.Search -> {
                clearSearch()
                _state.update { it.backToNavigationReturn() }
                true
            }
            TvScreen.History, TvScreen.Favorites, TvScreen.Settings -> {
                _state.update { it.backToNavigationReturn() }
                true
            }
            TvScreen.Downloads -> {
                _state.update {
                    it.backToNavigationReturn(fallbackReturn = TvScreen.Settings).copy(
                        downloadsFromDetail = false,
                        downloadReturnMovie = null,
                        downloadReturnSourceIndex = 0,
                        downloadReturnEpisodeIndex = 0,
                    )
                }
                true
            }
            TvScreen.Live -> {
                _state.update { it.backToNavigationReturn() }
                true
            }
            TvScreen.PlatformLive -> {
                when (current.platformLive.destination) {
                    PlatformLiveDestination.Player -> {
                        platformLiveResolveJob?.cancel()
                        platformLiveRecoveryInProgress = false
                        platformLiveSameLineRetries = 0
                        platformLiveRecoveryWindowAttempts = 0
                        platformLiveRecoveryWindowStartMs = 0L
                        _state.update {
                            it.copy(platformLive = it.platformLive.copy(
                                destination = it.platformLive.playerReturnDestination,
                                resolving = false,
                                error = null,
                                stream = null,
                                notice = null),
                            )
                        }
                    }
                    PlatformLiveDestination.Rooms -> _state.update {
                        it.copy(platformLive = it.platformLive.copy(
                            destination = PlatformLiveDestination.Categories,
                            selectedCategory = null,
                            error = null),
                        )
                    }
                    PlatformLiveDestination.Favorites -> _state.update {
                        it.copy(platformLive = it.platformLive.copy(
                            destination = PlatformLiveDestination.Sites,
                            rooms = emptyList(),
                            error = null),
                        )
                    }
                    PlatformLiveDestination.Categories -> _state.update {
                        it.copy(platformLive = it.platformLive.copy(
                            destination = PlatformLiveDestination.ParentCategories,
                            selectedCategory = null,
                            error = null),
                        )
                    }
                    PlatformLiveDestination.ParentCategories -> _state.update {
                        it.copy(platformLive = it.platformLive.copy(
                            destination = PlatformLiveDestination.Sites,
                            selectedParentCategory = null,
                            error = null),
                        )
                    }
                    PlatformLiveDestination.Sites -> _state.update { it.backToNavigationReturn() }
                }
                true
            }
            TvScreen.SourceManager -> {
                _state.update { it.backToNavigationReturn(fallbackReturn = TvScreen.Home) }
                true
            }
            TvScreen.LiveSourceManager -> {
                _state.update { it.backToNavigationReturn(fallbackReturn = TvScreen.Settings) }
                true
            }
            TvScreen.VideoSourceManager -> {
                _state.update { it.backToNavigationReturn(fallbackReturn = TvScreen.Settings) }
                true
            }
            TvScreen.Home -> false
        }
    }

    private fun orderApiLines(allLines: List<ApiLine>, preferredOrder: List<String>): List<ApiLine> =
        com.tvbox.app.domain.orderApiLines(allLines, preferredOrder)

    private fun orderLinesByLatency(lines: List<ApiLine>, latencies: Map<String, Long?>): List<ApiLine> =
        com.tvbox.app.domain.orderLinesByLatency(lines, latencies)

    private fun switchHomeApiLine(apiLineId: String) {
        // 删除/屏蔽当前源后的兜底切换：旧源的分类、选中分类与分页必须一起清掉，
        // 否则新源会沿用旧分类 id 请求影片，出现空列表或错分页。
        _state.update {
            it.copy(
                selectedApiLineId = apiLineId,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                categoryFilterSelections = emptyMap(),
                categories = emptyList(),
                movies = emptyList(),
                doubanHotMovies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
                homeError = null,
            )
        }
        refreshHome()
    }


    // ========== Source Management Methods ==========

    fun testSourceSpeed(apiLineId: String) {
        if (_state.value.source.testing) return
        viewModelScope.launch {
            val latency = runCatching { repository.testSpeed(apiLineId) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            recordSpeedResult(apiLineId, latency)
            _state.update { state ->
                state.copy(source = state.source.copy(latencies = state.source.latencies + (apiLineId to latency)))
            }
            persistSourceLatencies()
        }
    }

    fun testAllSources() {
        runSourceSpeedTest(autoSort = false)
    }

    /** 一键测速并按延迟重排：测速完成后立即把最快线路放到前面并持久化。 */
    fun testAllSourcesAndSort() {
        runSourceSpeedTest(autoSort = true)
    }

    private fun runSourceSpeedTest(autoSort: Boolean) {
        val current = _state.value
        if (current.source.testing) return
        val srcLines = current.apiLines
        if (srcLines.isEmpty()) return
        sourceTestJob?.cancel()
        sourceTestJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    source = it.source.copy(
                        testing = true,
                        testCompleted = 0,
                        testTotal = srcLines.size,
                        managerMessage = null,
                        importMessage = null,
                    ),
                )
            }
            // 单条完成即在锁内发布「延迟 + 进度」的原子合并，回调骨架见 measureSourceLatencies。
            measureSourceLatencies(srcLines.map { it.id }, test = { repository.testSpeed(it) }) { lineId, latency, completed, _ ->
                recordSpeedResult(lineId, latency)
                _state.update {
                    it.copy(
                        source = it.source.copy(
                            latencies = it.source.latencies + (lineId to latency),
                            testCompleted = completed,
                        ),
                    )
                }
            }
            val latencies = _state.value.source.latencies
            val okCount = srcLines.count { latencies[it.id] != null }
            if (autoSort) {
                val sorted = orderLinesByLatency(srcLines, latencies)
                val settings = _state.value.appSettings.copy(sourceOrder = sorted.map { it.id })
                saveSettings(settings)
                _state.update {
                    it.copy(
                        apiLines = sorted,
                        allSourceLines = allApiLinesFor(settings),
                        appSettings = settings,
                        source = it.source.copy(
                            testing = false,
                            managerMessage = "测速完成：成功 $okCount 个，失败 ${srcLines.size - okCount} 个；已按延迟排列（最快在前）。",
                        ),
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        source = it.source.copy(
                            testing = false,
                            managerMessage = "测速完成：成功 $okCount 个，失败 ${srcLines.size - okCount} 个。可点击“按测速排序”重新排列。",
                        ),
                    )
                }
            }
            persistSourceLatencies()
        }
    }

    /**
     * 视频源健康管理循环：启动后先等 [SourceHealthSetting.InitialDelayMs] 做首查，
     * 之后按 [SourceHealthSetting.IntervalMs] 周期复查。开关关闭时循环只空转，
     * 用户重新打开后最迟一个周期内恢复体检。
     */
    private fun startSourceHealthMonitor() {
        sourceHealthJob?.cancel()
        sourceHealthJob = viewModelScope.launch {
            while (isActive) {
                delay(SourceHealthSetting.InitialDelayMs)
                runBackgroundSourceHealthCheck()
                delay(SourceHealthSetting.IntervalMs)
            }
        }
    }

    /**
     * 单轮后台体检：静默并发测速全部视频接口（不复用用户测速的进度条状态），
     * 结果合并进延迟表并持久化；随后按延迟自动排序（快源靠前、失效靠后）。
     * 用户正在手动测速时跳过本轮，避免两路测速互相覆盖进度与结论。
     * [force] 为 true 时（T2-18 体检卡「立即体检」）跳过「开关必须开启」的门控，
     * 但「一天一轮」的闸门对所有入口一视同仁——反复点按会打封源站。
     */
    private suspend fun runBackgroundSourceHealthCheck(force: Boolean = false) {
        val current = _state.value
        if (!current.appSettings.sourceHealthCheckEnabled && !force) return
        if (current.source.testing) return
        val lines = current.apiLines
        if (lines.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        // 一天一轮：周期性、开关重开、手动「立即体检」共用同一闸门与持久化时间戳，
        // 重启应用也不会重置窗口；被拦下时给手动入口一句明确反馈，避免用户以为按钮失效。
        if (!com.tvbox.app.domain.shouldRunSourceHealthCheck(lastSourceHealthCheckAtMs, nowMs)) {
            if (force) {
                val leftMin = ((com.tvbox.app.domain.SourceHealthSetting.IntervalMs - (nowMs - lastSourceHealthCheckAtMs)) / 60_000L).coerceAtLeast(1L)
                _state.update {
                    it.copy(
                        source = it.source.copy(
                            managerMessage = "今天已体检过，为避免接口被封锁，请 $leftMin 分钟后再试。",
                        ),
                    )
                }
            }
            return
        }
        _state.update {
            it.copy(source = it.source.copy(healthCheckRunning = true))
        }
        // T2-16：只探测「不在冷却窗口内」的源，避免把活源自己探死。
        val probeable = lines.map { it.id }.filter { id ->
            com.tvbox.app.domain.ProbeCooldown.shouldProbe(probeCooldownStates[id], nowMs)
        }
        // T2-16：探针走专用 UA，与播放 UA 区分；租约保证并发探针不会提前把 UA 还原。
        val probeUa = com.tvbox.app.domain.UaScope.resolve(
            "probe",
            current.appSettings,
        )
        val results = try {
            if (probeable.isEmpty()) {
                emptyMap()
            } else {
                measureSourceLatencies(
                    probeable,
                    parallelism = SourceHealthSetting.Parallelism,
                    test = { id ->
                        com.tvbox.app.domain.ProbeUaLease.acquire(probeUa)
                        try {
                            repository.testSpeed(id)
                        } finally {
                            com.tvbox.app.domain.ProbeUaLease.release()
                        }
                    },
                    onResult = { id, latency, _, _ ->
                        // T2-16：探测成功回 ALIVE、失败降 SLOW，绝不直接落 DEAD。
                        probeCooldownStates[id] = if (latency == null) {
                            com.tvbox.app.domain.ProbeCooldown.onProbeFailure(probeCooldownStates[id], nowMs)
                        } else {
                            com.tvbox.app.domain.ProbeCooldown.onProbeSuccess(probeCooldownStates[id], nowMs)
                        }
                    },
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            _state.update { state ->
                if (state.source.healthCheckRunning) {
                    state.copy(source = state.source.copy(healthCheckRunning = false))
                } else {
                    state
                }
            }
        }
        results.forEach { (lineId, latency) -> recordSpeedResult(lineId, latency) }
        _state.update {
            it.copy(source = it.source.copy(latencies = it.source.latencies + results))
        }
        persistSourceLatencies()
        // 自动排序：健康线路按延迟升序在前，失效线路保持原相对顺序靠后。
        val sorted = orderLinesByLatency(lines, results)
        val sortedIds = sorted.map { it.id }
        val okCount = results.count { it.value != null }
        val summary = "上次后台体检 ${com.tvbox.app.util.formatClock(System.currentTimeMillis())}：" +
            "正常 $okCount / 共 ${lines.size}" +
            if (sortedIds != lines.map { it.id }) "，已自动排序" else "，顺序无变化"
        if (sortedIds != lines.map { it.id }) {
            val settings = _state.value.appSettings.copy(sourceOrder = sortedIds)
            saveSettings(settings)
            _state.update {
                it.copy(
                    apiLines = sorted,
                    allSourceLines = allApiLinesFor(settings),
                    appSettings = settings,
                )
            }
        }
        _state.update {
            it.copy(source = it.source.copy(lastHealthCheckSummary = summary))
        }
        // 一轮结束（含全失败）即落盘时间戳：无论成功与否都算「今天已体检」，
        // 失败也计入是为了防止用户反复重试把失效源一直打、进而被源站封锁。
        lastSourceHealthCheckAtMs = nowMs
        runCatching { appSettingsRepository.saveLastSourceHealthCheckAtMs(nowMs) }
            .onFailure { error ->
                if (error is CancellationException) throw error
                TLog.w("TVBoxSourceHealth", error) { "体检时间戳写入失败" }
            }
        TLog.i("TVBoxSourceHealth") { summary }
    }

    /** 对当前详情页的所有播放线路测速，结果会持久化并用于按延迟排列线路。 */
    fun testDetailSourceSpeeds() {
        val current = _state.value
        if (current.source.detailTesting) return
        val movie = current.detailMovie ?: return
        val lineIds = movie.playSources
            .map { it.lineId }
            .filter { it.isNotBlank() }
            .distinct()
        if (lineIds.isEmpty()) return
        // 跨会话/跨进入复用：TTL 内已成功测速的线路直接沿用旧延迟，只重测过期或未测的线路。
        val nowMs = System.currentTimeMillis()
        val staleIds = lineIds.filter { id ->
            val testedAt = speedTestedAtMs[id]
            testedAt == null || nowMs - testedAt >= SPEED_LATENCY_TTL_MS ||
                current.source.latencies[id] == null
        }
        if (staleIds.isEmpty()) {
            _state.update {
                it.copy(
                    source = it.source.copy(
                        detailTesting = false,
                        detailTestCompleted = 0,
                        detailTestTotal = 0,
                        detailMessage = "线路延迟仍在有效期内，已直接按延迟排序。",
                    ),
                )
            }
            return
        }
        detailSourceTestJob?.cancel()
        detailSourceTestJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    source = it.source.copy(
                        detailTesting = true,
                        detailTestCompleted = 0,
                        detailTestTotal = staleIds.size,
                        detailMessage = null,
                    ),
                )
            }
            measureSourceLatencies(staleIds, test = { repository.testSpeed(it) }) { lineId, latency, completed, _ ->
                recordSpeedResult(lineId, latency)
                _state.update {
                    it.copy(
                        source = it.source.copy(
                            latencies = it.source.latencies + (lineId to latency),
                            detailTestCompleted = completed,
                        ),
                    )
                }
            }
            persistSourceLatencies()
            val latencies = _state.value.source.latencies
            val okCount = lineIds.count { latencies[it] != null }
            _state.update {
                it.copy(
                    source = it.source.copy(
                        detailTesting = false,
                        detailMessage = "线路测速完成：成功 $okCount/${lineIds.size}（复用 ${lineIds.size - staleIds.size} 条），已按延迟排序。",
                    ),
                )
            }
        }
    }

    fun sortSourcesBySpeed() {
        val current = _state.value
        if (current.source.testing || current.source.importing) return
        val sorted = orderLinesByLatency(current.apiLines, current.source.latencies)
        if (sorted == current.apiLines) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "尚未测速或顺序未变化，请先执行“全部测速”。")) }
            return
        }
        val settings = current.appSettings.copy(sourceOrder = sorted.map { it.id })
        saveSettings(settings)
        _state.update {
            it.copy(
                apiLines = sorted,
                allSourceLines = allApiLinesFor(settings),
                appSettings = settings,
                source = it.source.copy(managerMessage = "已按测速排序（最快在前）"),
            )
        }
    }

    /**
     * 把设置应用到点播仓库。对齐 FongMi/TV：默认仓库只装载「当前订阅」的视频源，
     * 其余订阅的源仍保存在 customVideoApiLines 里，但不在首页/搜索里混排。
     * 用户开启「多订阅合并」后改为装载所有启用订阅的源并集。
     * 没有活动订阅（且未开合并）时保持旧行为（全部源可用）。
     */
    private fun applySourceSettings(settings: AppSettings) {
        val activeIds = if (settings.mergeMultiSourceEnabled) {
            com.tvbox.app.domain.SubscriptionSourceStore.enabledVideoIds(settings.subscriptionSources)
                ?: settings.customVideoApiLines.mapTo(HashSet()) { it.id }
        } else {
            com.tvbox.app.domain.SubscriptionSourceStore.activeVideoIds(
                subscriptions = settings.subscriptionSources,
                activeSubscriptionId = settings.activeSubscriptionId,
            )
        }
        val activeLines = if (activeIds == null) {
            settings.customVideoApiLines
        } else {
            settings.customVideoApiLines.filter { it.id in activeIds }
        }
        repository.updateCustomApiLines(activeLines.toApiLines())
        repository.setDisabledLineIds(settings.blockedSourceIds.toSet())
        // 站点级 header 只对当前生效源注册，避免不同订阅同名地址互相污染。
        com.tvbox.app.data.MacCmsNetwork.setLineHeaders(
            activeLines.associate { it.baseUrl to it.header },
        )
        // 用户自定义解析接口兜底：与订阅自带 parses 叠加，播放无法直接解析时使用。
        com.tvbox.app.spider.ParseRegistry.installUser(
            settings.customParseLines.map { line ->
                com.tvbox.app.spider.WebParse(
                    name = line.name,
                    type = line.type,
                    url = line.url,
                    flags = line.flags,
                    headers = line.headers,
                    click = line.click,
                    ext = line.ext,
                )
            },
        )
    }

    private fun availableApiLinesFor(settings: AppSettings): List<ApiLine> {
        val ordered = orderApiLines(repository.apiLines, settings.sourceOrder)
        // FongMi Site.hide=1：从站点清单隐藏，但保留在聚合搜索/历史等直查链路中。
        val visible = ordered.filterNot { line ->
            line.baseUrls.firstOrNull()
                ?.let { com.tvbox.app.spider.SpiderSourceCodec.decode(it) }
                ?.hide == 1
        }
        return visible.ifEmpty { ordered }
    }

    /** 管理页需要看到全部已导入源（含非当前订阅），不能只取仓库里的活动源。 */
    private fun allApiLinesFor(settings: AppSettings): List<ApiLine> =
        orderApiLines(settings.customVideoApiLines.toApiLines(), settings.sourceOrder)

    /**
     * 聚合搜索覆盖的源集合：所有「启用订阅」的源 + 不属于任何订阅的独立自定义源。
     * 被禁用的订阅其源被排除；启用订阅即使不是当前生效订阅也会参与搜索，
     * 结果由 [SearchFlowBuilder] 按归一化片名跨源去重合并。
     */
    private fun aggregateSearchSourceLines(settings: AppSettings): List<ApiLine> {
        val all = settings.customVideoApiLines
        if (settings.subscriptionSources.isEmpty()) {
            return all.toApiLines()
        }
        val enabledIds = settings.subscriptionSources
            .filter { it.enabled }
            .flatMapTo(HashSet()) { it.videoLineIds }
        return all.filter { line ->
            line.id in enabledIds ||
                settings.subscriptionSources.none { it.videoLineIds.contains(line.id) }
        }.toApiLines()
    }

    private fun resolveHomeSelection(
        settings: AppSettings,
        available: List<ApiLine>,
    ): Pair<AppSettings, Boolean> {
        val selectionMissing = available.none { it.id == settings.homeApiLineId }
        val finalSettings = if (selectionMissing) {
            settings.copy(homeApiLineId = available.firstOrNull()?.id.orEmpty())
        } else {
            settings
        }
        return finalSettings to selectionMissing
    }

    fun deleteApiLine(apiLineId: String) {
        val current = _state.value
        val line = current.allSourceLines.firstOrNull { it.id == apiLineId }
            ?: current.apiLines.firstOrNull { it.id == apiLineId }
            ?: return
        val settings = current.appSettings.copy(
            customVideoApiLines = current.appSettings.customVideoApiLines.filterNot { it.id == line.id },
            blockedSourceIds = current.appSettings.blockedSourceIds - line.id,
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(
                    latencies = it.source.latencies - line.id,
                    managerMessage = "已删除源“${line.name}”",
                ),
            )
        }
        persistSourceLatencies()
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    fun deleteAllSources() {
        val current = _state.value
        if (current.source.testing || current.source.importing) return
        val allCustomIds = current.appSettings.customVideoApiLines.map { it.id }.toSet()
        if (allCustomIds.isEmpty()) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "暂无自定义视频源可删除")) }
            return
        }
        val settings = current.appSettings.copy(
            customVideoApiLines = emptyList(),
            blockedSourceIds = current.appSettings.blockedSourceIds.filterNot { it in allCustomIds },
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(
                    latencies = it.source.latencies.filterKeys { k -> k !in allCustomIds },
                    managerMessage = "已一键删除全部自定义视频源（${allCustomIds.size} 个）",
                ),
            )
        }
        persistSourceLatencies()
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    /**
     * 删除未被任何订阅登记的源（订阅记录功能上线前导入的历史源、或手工添加的源）。
     * 这些源在首页源下拉里全部落在「内置与自定义」组；按订阅记录的 videoLineIds
     * 反推归属，一次性撤下，避免用户逐个删除几百条。
     */
    fun deleteUnownedSources() {
        val current = _state.value
        if (current.source.testing || current.source.importing) return
        val unownedIds = com.tvbox.app.domain.SubscriptionSourceStore.unownedVideoIds(
            allLineIds = current.appSettings.customVideoApiLines.map { it.id },
            subscriptions = current.appSettings.subscriptionSources,
        )
        if (unownedIds.isEmpty()) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "没有未归属订阅的视频源")) }
            return
        }
        val settings = current.appSettings.copy(
            customVideoApiLines = current.appSettings.customVideoApiLines.filterNot { it.id in unownedIds },
            blockedSourceIds = current.appSettings.blockedSourceIds.filterNot { it in unownedIds },
            sourceOrder = current.appSettings.sourceOrder.filterNot { it in unownedIds },
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(
                    latencies = it.source.latencies.filterKeys { key -> key !in unownedIds },
                    managerMessage = "已删除未归属订阅的视频源（${unownedIds.size} 个）",
                ),
            )
        }
        persistSourceLatencies()
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    fun deduplicateSourcesByDomain() {
        val current = _state.value
        if (current.source.testing || current.source.importing) return
        val custom = current.appSettings.customVideoApiLines
        if (custom.isEmpty()) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "暂无自定义视频源")) }
            return
        }
        val seen = mutableSetOf<String>()
        val kept = mutableListOf<CustomVideoApiLine>()
        val removed = mutableListOf<CustomVideoApiLine>()
        for (line in custom) {
            val host = try {
                java.net.URI(line.baseUrl).host?.lowercase()?.removePrefix("www.") ?: line.baseUrl.lowercase()
            } catch (e: Exception) {
                line.baseUrl.lowercase()
            }
            if (host in seen) {
                removed.add(line)
            } else {
                seen.add(host)
                kept.add(line)
            }
        }
        if (removed.isEmpty()) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "未发现重复域名的视频源")) }
            return
        }
        val removedIds = removed.map { it.id }.toSet()
        val settings = current.appSettings.copy(
            customVideoApiLines = kept,
            blockedSourceIds = current.appSettings.blockedSourceIds.filterNot { it in removedIds },
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(
                    latencies = it.source.latencies.filterKeys { k -> k !in removedIds },
                    managerMessage = "已按域名去重：保留 ${kept.size} 个，删除 ${removed.size} 个重复项",
                ),
            )
        }
        persistSourceLatencies()
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    fun blockSource(apiLineId: String) {
        val current = _state.value
        val line = current.allSourceLines.firstOrNull { it.id == apiLineId } ?: return
        if (apiLineId in current.appSettings.blockedSourceIds) return
        val settings = current.appSettings.copy(
            blockedSourceIds = (current.appSettings.blockedSourceIds + apiLineId).distinct(),
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(managerMessage = "已屏蔽“${line.name}”，可随时取消屏蔽。"),
            )
        }
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    fun unblockSource(apiLineId: String) {
        val current = _state.value
        if (apiLineId !in current.appSettings.blockedSourceIds) return
        val line = current.allSourceLines.firstOrNull { it.id == apiLineId }
        val settings = current.appSettings.copy(
            blockedSourceIds = current.appSettings.blockedSourceIds - apiLineId,
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(managerMessage = "已取消屏蔽${line?.let { "“${it.name}”" }.orEmpty()}"),
            )
        }
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    fun deleteInvalidSources() {
        val current = _state.value
        if (current.source.testing || current.source.importing) return
        val tested = current.source.latencies
        val invalid = current.apiLines.filter { id -> tested.containsKey(id.id) && tested[id.id] == null }
        if (invalid.isEmpty()) {
            _state.update {
                it.copy(
                    source = it.source.copy(
                        managerMessage = if (tested.isEmpty()) {
                            "尚未测速，请先点击“全部测速”，再删除无效源。"
                        } else {
                            "没有检测到无效源。"
                        },
                    ),
                )
            }
            return
        }
        val invalidIds = invalid.map { it.id }.toSet()
        val settings = current.appSettings.copy(
            customVideoApiLines = current.appSettings.customVideoApiLines.filterNot { it.id in invalidIds },
            blockedSourceIds = current.appSettings.blockedSourceIds - invalidIds,
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(
                    latencies = it.source.latencies - invalidIds,
                    managerMessage = "已删除 ${invalid.size} 个无效源（测速失败或超时）。",
                ),
            )
        }
        persistSourceLatencies()
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    /**
     * 一键屏蔽无效源：与 [deleteInvalidSources] 同口径（已测速且失败/超时）但只标记屏蔽，
     * 不删除源，可在源列表里逐个「取消屏蔽」恢复。屏蔽会同步禁用 repository 线路，
     * 若当前选中源被屏蔽则自动切到剩余可用源；全部无效时保留一个，避免出现无源可用的空窗。
     */
    fun blockInvalidSources() {
        val current = _state.value
        if (current.source.testing || current.source.importing) return
        val tested = current.source.latencies
        val plan = com.tvbox.app.domain.planBlockInvalidSources(
            availableIds = current.apiLines.map { it.id },
            latencies = tested,
            selectedId = current.selectedApiLineId.takeIf { it.isNotBlank() },
            alreadyBlocked = current.appSettings.blockedSourceIds.toSet(),
        )
        if (plan.blockedIds.isEmpty()) {
            _state.update {
                it.copy(
                    source = it.source.copy(
                        managerMessage = if (tested.isEmpty()) {
                            "尚未测速，请先点击“一键测速并排列”，再屏蔽无效源。"
                        } else {
                            "没有可屏蔽的无效源（已测速且失败或超时的源）。"
                        },
                    ),
                )
            }
            return
        }
        val settings = current.appSettings.copy(
            blockedSourceIds = (current.appSettings.blockedSourceIds + plan.blockedIds).distinct(),
        )
        applySourceSettings(settings)
        val available = availableApiLinesFor(settings)
        val allLines = allApiLinesFor(settings)
        val (finalSettings, selectionMissing) = resolveHomeSelection(settings, available)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                apiLines = available,
                allSourceLines = allLines,
                selectedApiLineId = finalSettings.homeApiLineId,
                appSettings = finalSettings,
                source = it.source.copy(
                    managerMessage = buildString {
                        append("已屏蔽 ${plan.blockedIds.size} 个无效源（测速失败或超时），可在源列表取消屏蔽。")
                        if (plan.keptId != null) {
                            val kept = allLines.firstOrNull { it.id == plan.keptId }?.name ?: plan.keptId
                            append("全部源无效，已保留“$kept”避免无源可用。")
                        }
                    },
                ),
            )
        }
        if (selectionMissing) {
            switchHomeApiLine(finalSettings.homeApiLineId)
        }
    }

    /** 导入前 dry-run：只下载/解码/解析并给出差异摘要，不写任何设置。 */
    fun previewSourceConfig(input: String) {
        viewModelScope.launch {
            val text = input.trim()
            if (text.isBlank()) {
                _state.update { it.copy(source = it.source.copy(importPreview = "请粘贴配置内容或输入订阅地址")) }
                return@launch
            }
            val preview = withContext(Dispatchers.IO) {
                runCatching {
                    val configFetcher = SourceConfigFetcher()
                    val isUrl = text.startsWith("http://", ignoreCase = true) ||
                        text.startsWith("https://", ignoreCase = true)
                    val fetched = if (isUrl) configFetcher.fetchResolved(text) else null
                    val payload = fetched?.body ?: text
                    val effectiveUrl = fetched?.url ?: text
                    val mirrorNote = if (isUrl && effectiveUrl.trim() != text) {
                        "已从导航页解析出订阅地址 ${displayHostOf(effectiveUrl)}。"
                    } else {
                        ""
                    }
                    val decoded = SubscriptionDecoder.decode(url = if (isUrl) effectiveUrl else "", payload)
                    val result = SourceConfigCodec.parseImport(decoded, baseUrl = if (isUrl) effectiveUrl else "")
                    val imported = result.imported
                    val summary = if (imported == null) {
                        // m3u/TXT 直播订阅兜底预览：JSON 解析失败时内容若能解析出频道，给出直播订阅摘要。
                        val dryRun = dryRunLiveSource(decoded)
                        if (dryRun.ok) {
                            buildString {
                                append(
                                    "识别为 ${dryRun.format} 直播订阅：共 ${dryRun.channelCount} 个频道 / " +
                                        "${dryRun.lineCount} 条线路 / ${dryRun.groupCount} 个分组。",
                                )
                                append(
                                    if (isUrl) "导入后将追加到直播源列表。"
                                    else "粘贴的直播源文本无法直接导入，请改用其网络地址（直播源管理支持粘贴地址）。",
                                )
                            }
                        } else {
                            result.error ?: "配置解析失败"
                        }
                    } else {
                        val current = _state.value.appSettings
                        if (imported.warehouseEntries.isNotEmpty()) {
                            // 纯仓库配置：子条目是订阅地址而非 API 直连，预览只提示条数，
                            // 实际导入时才会逐条展开（预览阶段不发 N 个请求）。
                            buildString {
                                append("仓库源：共 ${imported.warehouseEntries.size} 条子配置，导入时将自动展开合并。")
                                if (imported.skipped > 0) append("跳过 ${imported.skipped} 个无效条目。")
                            }
                        } else {
                            val diff = SubscriptionImportPlanner.diff(
                                current = current.customVideoApiLines.map {
                                    ImportSourceRef(it.id, it.name, it.baseUrl)
                                },
                                incoming = imported.lines.map {
                                    ImportSourceRef(it.id, it.name, it.baseUrl)
                                },
                            )
                            val existingUrls = current.customVideoApiLines
                                .map { it.baseUrl.lowercase() }.toSet()
                            val newVideo = imported.lines.count { it.baseUrl.lowercase() !in existingUrls }
                            val existingLiveKeys = current.liveSourceUrls
                                .mapTo(mutableSetOf()) { com.tvbox.app.domain.liveSourceUrlKey(it) }
                            val newLive = imported.liveUrls
                                .map { com.tvbox.app.domain.liveSourceUrlKey(it) }
                                .distinct()
                                .count { it !in existingLiveKeys }
                            buildString {
                                append("订阅差异：新增 ${diff.added} 个，更新 ${diff.updated} 个，改名 ${diff.renamed} 个。")
                                append("本次实际追加视频源 $newVideo 个、直播源 $newLive 个。")
                                if (diff.removed > 0) append("现有 ${diff.removed} 个源不在订阅中，导入不会删除。")
                                if (imported.skipped > 0) append("跳过 ${imported.skipped} 个无效条目。")
                                if (imported.pyCount > 0) append("py 脚本站点 ${imported.pyCount} 个（暂不支持运行，仅保留）。")
                            }
                        }
                    }
                    if (mirrorNote.isEmpty()) summary else "$mirrorNote$summary"
                }.getOrElse { "预览失败：${it.message ?: "无法读取订阅"}" }
            }
            _state.update {
                it.copy(source = it.source.copy(importPreview = preview, importMessage = null))
            }
        }
    }

    fun dismissSourceImportPreview() {
        _state.update { it.copy(source = it.source.copy(importPreview = null)) }
    }

    fun importSourceConfig(input: String) {
        viewModelScope.launch { importSourceConfigInternal(input) }
    }

    /** 导入 JSON / TVBox 订阅（地址或内容），返回可直接展示的提示文本。 */
    private suspend fun importSourceConfigInternal(input: String, activate: Boolean = true): String {
        val text = input.trim()
        if (text.isBlank()) {
            val message = "请粘贴配置内容或输入订阅地址"
            _state.update { it.copy(source = it.source.copy(importing = false, importMessage = message)) }
            return message
        }
        if (_state.value.source.importing) return "正在导入上一份配置，请稍候再试。"
        _state.update { it.copy(source = it.source.copy(importing = true, importMessage = null)) }
        return try {
            // 订阅下载、解码、解析与直播源 dry-run 都是阻塞/CPU 工作，统一放到 IO，
            // 只在 _state.update 时回到 UI 侧（StateFlow 本身线程安全），避免大订阅导入卡住主线程。
            withContext(Dispatchers.IO) {
                val configFetcher = SourceConfigFetcher()
                val isUrl = text.startsWith("http://", ignoreCase = true) ||
                    text.startsWith("https://", ignoreCase = true)
                val fetched = if (isUrl) configFetcher.fetchResolved(text) else null
                val payload = fetched?.body ?: text
                // 地址若是导航页，fetchResolved 会从页面解析出真正的订阅地址，后续解码/登记都用实际生效地址。
                val effectiveUrl = fetched?.url ?: text
                val mirrorNote = if (isUrl && effectiveUrl.trim() != text) {
                    "已从导航页解析出订阅地址 ${displayHostOf(effectiveUrl)}"
                } else {
                    ""
                }
                val decoded = try {
                    SubscriptionDecoder.decode(url = if (isUrl) effectiveUrl else "", payload)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    // 兜 Throwable 而不只是 IllegalArgumentException：解密链路若抛出
                    // Error（如 NoClassDefFoundError），必须走统一失败文案并复位 importing，
                    // 否则异常冒泡后 importing=true 永久卡死（p230 真机踩过的坑）。
                    val message = "订阅解码失败：${error.message ?: "格式不合法"}"
                    _state.update { it.copy(source = it.source.copy(importing = false, importMessage = message)) }
                    return@withContext message
                }
                val result = SourceConfigCodec.parseImport(decoded, baseUrl = if (isUrl) effectiveUrl else "")
                val importedBase = result.imported
                if (result.error != null || importedBase == null) {
                    // JSON 解析失败后兜底：内容若是可解析的 m3u/TXT 直播订阅，按直播订阅导入。
                    val liveMessage = importLiveSubscriptionIfPresent(input = effectiveUrl, isUrl = isUrl, decoded = decoded)
                    if (liveMessage != null) {
                        _state.update {
                            it.copy(
                                source = it.source.copy(importing = false, importMessage = liveMessage, managerMessage = liveMessage),
                            )
                        }
                        return@withContext liveMessage
                    }
                    val message = result.error ?: "配置解析失败"
                    _state.update { it.copy(source = it.source.copy(importing = false, importMessage = message)) }
                    return@withContext message
                }
                // 仓库源（storeHouse / urls）：子条目是另一份订阅配置，逐个拉取解析合并；
                // 旧实现把子 URL 当 MacCMS API 直连，真仓库源会全部变死源。
                val imported: SourceConfigCodec.ImportedSources
                var warehouseSummary = ""
                var warehouseChildren: List<WarehouseChild> = emptyList()
                if (importedBase.warehouseEntries.isEmpty()) {
                    imported = importedBase
                } else {
                    // 对齐 FongMi/TV `VodConfig.parseDepot`：多仓只给每条子配置建记录，
                    // 当前只加载第一条；其余在用户切换订阅时再拉取。
                    // 旧实现一次拉 30+ 条子配置并全部合并，既会卡几分钟，也让所有源混在一起。
                    val entries = importedBase.warehouseEntries
                    val first = entries.first()
                    val firstData = fetchWarehouseChild(first, configFetcher)
                    imported = firstData ?: SourceConfigCodec.ImportedSources(
                        lines = emptyList(),
                        liveUrls = emptyList(),
                        skipped = 1,
                    )
                    warehouseChildren = entries.map { entry ->
                        WarehouseChild(entry, if (entry.url == first.url) firstData else null)
                    }
                    warehouseSummary = buildString {
                        append("仓库源：已登记 ${entries.size} 条子配置，当前加载第 1 条")
                        if (firstData == null) append("（第一条拉取失败，可在订阅源中重试）")
                        append("；其余子配置可在订阅源中切换")
                    }
                }
                val current = _state.value
                val existingUrls = current.appSettings.customVideoApiLines
                    .map { it.baseUrl.lowercase() }
                    .toSet()
                val newLines = imported.lines.filter { it.baseUrl.lowercase() !in existingUrls }
                val mergedCustom = (current.appSettings.customVideoApiLines + newLines)
                    .distinctBy { it.id }
                val importedLiveSources = buildList {
                    addAll(imported.liveSources)
                    imported.liveUrls.forEach { url ->
                        if (none { com.tvbox.app.domain.liveSourceUrlKey(it.url) == com.tvbox.app.domain.liveSourceUrlKey(url) }) {
                            add(com.tvbox.app.domain.LiveSourceEntry(url = url))
                        }
                    }
                    warehouseChildren.forEach { child -> addAll(child.data?.liveSources.orEmpty()) }
                }
                val liveMerge = com.tvbox.app.domain.mergeImportedLiveSources(current.appSettings, importedLiveSources)
                val newLiveUrls = liveMerge.addedUrls
                // 导入前 dry-run：本地再解析一次直播源，把"能导入多少频道、哪些字段缺失"直接说出来。
                // 并发校验并给每个源单独超时，避免大量直播源串行请求拖慢导入、或一条死链拖住全部。
                val liveDryRuns: List<Pair<String, LiveSourceDryRun>> = coroutineScope {
                    newLiveUrls.map { url ->
                        async {
                            val body = try {
                                withTimeout(LIVE_SOURCE_DRY_RUN_TIMEOUT_MS) { configFetcher.fetch(url) }
                            } catch (timeout: TimeoutCancellationException) {
                                // 单个源超时只跳过自己的摘要，不能取消整组 dry-run。
                                null
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                null
                            } ?: return@async null
                            url to dryRunLiveSource(body)
                        }
                    }.awaitAll().filterNotNull()
                }
                // 订阅 lives[].epg 声明的节目单：用户没配过 EPG 时自动启用第一个。
                val adoptImportedEpg = current.appSettings.epgUrl.isBlank() && imported.liveEpgUrls.isNotEmpty()
                // 订阅源管理：导入成功即登记订阅记录（url 或粘贴内容），支持重新同步与删除。
                // 重复导入合并到同一条记录；视频源 id 取「历史记录 ∪ 本次新增」，保证后续
                // 删除订阅能撤下此前同步导入的全部源。
                val subscriptionEntryId = if (isUrl) {
                    val originalId = com.tvbox.app.domain.SubscriptionSourceStore.entryIdForUrl(text)
                    val effectiveId = com.tvbox.app.domain.SubscriptionSourceStore.entryIdForUrl(effectiveUrl)
                    // 原地址已登记过（或本次自动切到的镜像地址已登记过）时沿用旧记录，
                    // 避免同一份订阅因域名切换多出一条重复记录。
                    current.appSettings.subscriptionSources.firstOrNull {
                        it.id == originalId || it.id == effectiveId || it.url.trim() == effectiveUrl.trim()
                    }?.id ?: originalId
                } else {
                    com.tvbox.app.domain.SubscriptionSourceStore.entryIdForContent(decoded)
                }
                // 订阅登记：普通订阅登记为一条；多仓展开的每个子配置各登记一条，
                // 否则几十条子配置的源会全部落到同一个订阅组（用户反馈的「全被合集到一起」）。
                // videoLineIds 取「历史 ∪ 本次配置解析出的全部源」，而不是只取新增源：
                // 重复导入/配置升级时，已存在的源也必须归属该订阅，否则会留在默认组。
                fun buildSubscriptionEntry(
                    id: String,
                    name: String,
                    url: String,
                    lines: List<CustomVideoApiLine>,
                    liveUrls: List<String>,
                ): com.tvbox.app.domain.SubscriptionSource {
                    val previous = current.appSettings.subscriptionSources.firstOrNull { it.id == id }
                    val videoIds = (previous?.videoLineIds.orEmpty() + lines.map { it.id }).distinct()
                    val live = (previous?.liveUrls.orEmpty() + liveUrls).distinct()
                    return com.tvbox.app.domain.SubscriptionSource(
                        id = id,
                        name = name,
                        url = url,
                        videoLineIds = videoIds,
                        liveUrls = live,
                        videoCount = videoIds.size,
                        liveCount = live.size,
                        importedAtMs = System.currentTimeMillis(),
                        // 重复导入不重置启用/禁用状态。
                        enabled = previous?.enabled ?: true,
                    )
                }
                val subscriptionEntries = if (warehouseChildren.isEmpty()) {
                    listOf(
                        buildSubscriptionEntry(
                            id = subscriptionEntryId,
                            name = if (isUrl) {
                                displayHostOf(effectiveUrl).ifBlank { "订阅" }
                            } else {
                                "粘贴配置"
                            },
                            url = if (isUrl) effectiveUrl.trim() else "",
                            lines = imported.lines,
                            liveUrls = imported.liveUrls,
                        ),
                    )
                } else {
                    warehouseChildren.map { child ->
                        buildSubscriptionEntry(
                            id = com.tvbox.app.domain.SubscriptionSourceStore.entryIdForUrl(child.entry.url),
                            name = child.entry.name.ifBlank {
                                runCatching { java.net.URI(child.entry.url).host }.getOrNull()
                                    ?.takeIf { it.isNotBlank() }
                                    ?: child.entry.url.substringAfter("//").substringBefore('/')
                            },
                            url = child.entry.url,
                            lines = child.data?.lines.orEmpty(),
                            liveUrls = child.data?.liveUrls.orEmpty(),
                        )
                    }
                }
                val mergedSubscriptions = subscriptionEntries.fold(current.appSettings.subscriptionSources) { acc, entry ->
                    com.tvbox.app.domain.SubscriptionSourceStore.upsert(acc, entry)
                }
                // 导入即把该订阅设为当前订阅：内容页按订阅分组筛选时默认落在刚导入的这批源上。
                // 多仓展开时取第一条子配置（其余子配置各自成组，可在下拉里单独切换）。
                // 后台刷新/同步非当前订阅时保持原 active，避免把用户正在看的订阅切走。
                val importedSubId = subscriptionEntries.firstOrNull()?.id ?: subscriptionEntryId
                val currentActiveId = current.appSettings.activeSubscriptionId
                val activeSubId = if (!activate && currentActiveId.isNotBlank() &&
                    current.appSettings.subscriptionSources.any { it.id == currentActiveId }
                ) {
                    currentActiveId
                } else {
                    importedSubId
                }
                val settings = current.appSettings.copy(
                    customVideoApiLines = mergedCustom,
                    liveSourceUrls = liveMerge.settings.liveSourceUrls,
                    liveSourceMeta = liveMerge.settings.liveSourceMeta,
                    liveSourceDefaultIndex = liveMerge.settings.liveSourceDefaultIndex,
                    epgUrl = if (adoptImportedEpg) imported.liveEpgUrls.first() else current.appSettings.epgUrl,
                    activeSubscriptionId = activeSubId,
                    subscriptionSources = mergedSubscriptions,
                )
                applySourceSettings(settings)
                applyLiveSourceConfig(settings)
                // webtv config 按订阅隔离：每份原文按订阅 id 备份，jar 信任锚点全部登记；
                // 合并模式下所有启用订阅的辅助段合并生效，单订阅模式只应用当前订阅。
                val webTvPairs: List<Pair<String, String>> = if (warehouseChildren.isNotEmpty()) {
                    warehouseChildren.mapNotNull { child ->
                        val childRaw = child.data?.webTvConfigRaw?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        val childId = com.tvbox.app.domain.SubscriptionSourceStore.entryIdForUrl(child.entry.url)
                        childId to childRaw
                    }
                } else {
                    val singleRaw = imported.webTvConfigRaw.takeIf { it.isNotBlank() }
                        ?: imported.webTvConfigRaws.firstOrNull()?.takeIf { it.isNotBlank() }
                    if (singleRaw == null) emptyList() else listOf(subscriptionEntryId to singleRaw)
                }
                if (webTvPairs.isNotEmpty()) {
                    runCatching {
                        webTvPairs.forEach { (id, raw) ->
                            webTvConfigStore.saveFor(id, raw)
                            com.tvbox.app.spider.WebTvConfig.parse(raw)?.let {
                                com.tvbox.app.spider.SpiderRuntime.registerConfigAnchors(it)
                            }
                        }
                    }.onFailure { com.tvbox.app.util.TLog.w("WebTvConfig") { "辅助段保存失败：${it.message}" } }
                }
                runCatching { applyActiveWebTvConfigs(settings) }
                    .onFailure { com.tvbox.app.util.TLog.w("WebTvConfig") { "当前订阅辅助段应用失败：${it.message}" } }
                val ordered = availableApiLinesFor(settings)
                val allLines = allApiLinesFor(settings)
                // 切订阅后旧首页源可能不在新订阅里：立即回落到新订阅的第一个源，
                // 否则首页仍停在旧源（FongMi 切换配置后站点列表整体替换的同一语义）。
                val (finalSettings, selectionMissing) = resolveHomeSelection(settings, ordered)
                saveSettings(finalSettings)
                val message = buildString {
                    val addedParts = mutableListOf<String>()
                    if (newLines.isNotEmpty()) addedParts += "新增 ${newLines.size} 个视频源"
                    if (newLiveUrls.isNotEmpty()) addedParts += "新增 ${newLiveUrls.size} 个直播源"
                    if (addedParts.isEmpty()) {
                        append("导入完成：没有可新增的源")
                    } else {
                        append(addedParts.joinToString("，"))
                    }
                    if (liveMerge.adoptedDefault) append("，已将首个直播源设为默认")
                    if (adoptImportedEpg) append("，已启用订阅节目单地址")
                    val newSubscriptionCount = subscriptionEntries.count { entry ->
                        current.appSettings.subscriptionSources.none { it.id == entry.id }
                    }
                    if (newSubscriptionCount > 0) {
                        append("，已登记 $newSubscriptionCount 条订阅记录（可在源管理中同步或删除）")
                    }
                    if (mirrorNote.isNotEmpty()) append("，$mirrorNote")
                    if (imported.skipped > 0) append("，跳过 ${imported.skipped} 个无效条目")
                    if (imported.pyCount > 0) append("，py 脚本站点 ${imported.pyCount} 个（暂不支持运行，仅保留）")
                    if (warehouseSummary.isNotEmpty()) append("，$warehouseSummary")
                    // 直播源校验摘要：每个源一行，失败的源给出具体原因。
                    liveDryRuns.forEach { (url, dryRun) ->
                        append("\n· ")
                        append(dryRun.headline())
                        val warnings = dryRun.warnings()
                        if (warnings.isNotEmpty()) {
                            append("；")
                            append(warnings.joinToString("，"))
                        }
                        if (!dryRun.ok) append("（${url.takeLast(32)}）")
                    }
                }
                _state.update {
                    it.copy(
                        apiLines = ordered,
                        allSourceLines = allLines,
                        selectedApiLineId = finalSettings.homeApiLineId,
                        appSettings = finalSettings,
                        source = it.source.copy(importing = false, managerMessage = message),
                    )
                }
                if (selectionMissing) {
                    switchHomeApiLine(finalSettings.homeApiLineId)
                }
                // 订阅 lives[].epg 启用后立即拉取节目单（状态已含新 epgUrl，否则要等下次进入直播页）。
                if (adoptImportedEpg) {
                    _state.update {
                        it.copy(
                            live = it.live.copy(epgByChannel = emptyMap(), epgLoaded = false, epgFetchedAtMs = 0L, epgUsedUrl = null, epgLastError = null),
                        )
                    }
                    loadLiveEpg(force = true)
                }
                message
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            // 兜 Throwable：解密/解析链路抛出 Error 时也要复位 importing 并给出失败文案，
            // 防止异常冒泡导致 UI 卡在「正在导入」且后续导入被拒。
            val message = "导入失败：${logSafeText(error.message ?: error.javaClass.simpleName)}"
            _state.update { it.copy(source = it.source.copy(importing = false, importMessage = message)) }
            message
        }
    }

    fun dismissSourceImportMessage() {
        _state.update { it.copy(source = it.source.copy(importMessage = null)) }
    }

    /**
     * 重新同步订阅源：按记录里的地址重走导入链路（解码/解析/合并），导入内部会
     * 更新该订阅的源清单与计数。粘贴导入的记录没有地址，提示不可同步。
     */
    fun syncSubscriptionSource(id: String) {
        val entry = _state.value.appSettings.subscriptionSources.firstOrNull { it.id == id }
        if (entry == null) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "订阅记录不存在，请刷新后重试。")) }
            return
        }
        if (entry.url.isBlank()) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "该订阅来自粘贴导入，没有地址可供同步。")) }
            return
        }
        if (_state.value.source.importing) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "正在同步/导入上一份配置，请稍候再试。")) }
            return
        }
        _state.update { it.copy(source = it.source.copy(managerMessage = "正在同步订阅“${entry.name}”…")) }
        viewModelScope.launch {
            val current = _state.value.appSettings.subscriptionSources.firstOrNull { it.id == id }
            val message = if (current == null) {
                "订阅记录不存在，请刷新后重试。"
            } else {
                importSourceConfigInternal(current.url, activate = false)
            }
            // 写回健康态：导入失败消息以「导入失败：」开头，否则视为同步成功。
            if (current != null && current.url.isNotBlank()) {
                val ok = !isImportFailureMessage(message)
                val health = if (ok) SubscriptionHealth.Healthy else SubscriptionHealth.Down
                val updated = SubscriptionSourceStore.markFetched(
                    existing = _state.value.appSettings.subscriptionSources,
                    id = id,
                    fetchedAtMs = System.currentTimeMillis(),
                    health = health,
                    lastError = if (ok) "" else message,
                )
                _state.update { it.copy(appSettings = it.appSettings.copy(subscriptionSources = updated)) }
                saveSettings(_state.value.appSettings)
            }
            _state.update { it.copy(source = it.source.copy(managerMessage = message)) }
        }
    }

    /**
     * 切换订阅：把该订阅设为当前订阅，并立即重新拉取订阅内容（重新下载/解码/解析并合并）。
     *
     * 不自动改首页源：订阅里既有 spider 站点（部分 jar 会主动结束进程），也有 drpy 之类的
     * JS 接口，自动切过去反而会出现「没有数据」甚至闪退。用户可在首页源下拉按该订阅筛选后自行选源。
     * 切换动作本身先落盘，拉取失败也不会把用户留在旧订阅上。
     */
    fun switchSubscriptionSource(id: String) {
        val entry = _state.value.appSettings.subscriptionSources.firstOrNull { it.id == id }
        if (entry == null) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "订阅记录不存在，请刷新后重试。")) }
            return
        }
        if (_state.value.source.importing) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "正在同步/导入上一份配置，请稍候再试。")) }
            return
        }
        _state.update { it.copy(source = it.source.copy(managerMessage = "正在切换到订阅“${entry.name}”…")) }
        viewModelScope.launch {
            val current = _state.value.appSettings.subscriptionSources.firstOrNull { it.id == id }
            if (current == null) {
                _state.update { it.copy(source = it.source.copy(managerMessage = "订阅记录不存在，请刷新后重试。")) }
                return@launch
            }
            val before = _state.value.appSettings
            // 固定订阅 = activeSubscriptionId + 关闭多订阅合并：合并模式下 active 会被忽略，
            // 只改 active 会出现「怎么切都没变化」。
            val mergeWasOn = before.mergeMultiSourceEnabled
            if (before.activeSubscriptionId != id || mergeWasOn) {
                val marked = SubscriptionSourceStore.pinTo(before, id)
                saveSettings(marked)
                _state.update {
                    it.copy(appSettings = marked)
                }
                // 切订阅先应用 webtv 辅助配置与 IPTV 源（IPTV 聚合全部启用订阅）；有地址的订阅随后重新拉取时再刷新。
                runCatching { applyActiveWebTvConfigs(marked) }
                applyLiveSourceConfig(marked)
                refreshLiveAfterSourceChange()
            }
            val message = if (current.url.isNotBlank()) {
                importSourceConfigInternal(current.url)
            } else {
                "已切换到订阅“${current.name}”（粘贴导入，没有可重新拉取的地址）"
            }
            val mergeNote = if (mergeWasOn) "（已关闭多订阅合并，首页/搜索固定只加载该订阅）" else ""
            _state.update {
                it.copy(source = it.source.copy(managerMessage = "$message$mergeNote；可在首页源下拉按该订阅选源"))
            }
        }
    }

    /**
     * 重命名订阅源（自定义昵称）。仅更新 [SubscriptionSource.name]，不影响该订阅的
     * 视频/直播源列表；所有消费 name 的展示点（首页源分组、切换菜单、订阅行、web 管理）
     * 均从 appSettings.subscriptionSources 读取，改后自动同步生效。
     */
    fun renameSubscriptionSource(id: String, newName: String) {
        val name = newName.trim()
        if (name.isEmpty()) {
            _state.update { it.copy(source = it.source.copy(managerMessage = "名称不能为空。")) }
            return
        }
        val current = _state.value.appSettings
        val entry = current.subscriptionSources.firstOrNull { it.id == id } ?: run {
            _state.update { it.copy(source = it.source.copy(managerMessage = "订阅记录不存在，请刷新后重试。")) }
            return
        }
        if (entry.name == name) return
        val updated = com.tvbox.app.domain.SubscriptionSourceStore.upsert(
            current.subscriptionSources,
            entry.copy(name = name),
        )
        val settings = current.copy(subscriptionSources = updated)
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings, source = it.source.copy(managerMessage = "订阅已重命名为“$name”。")) }
    }

    /**
     * 启用/禁用订阅源：禁用的订阅其视频源不参与首页/搜索/播放（[applySourceSettings] 与
     * [com.tvbox.app.domain.ApiLineGroups] 里按 enabled 过滤），记录本身仍保留可随时重新启用。
     */
    fun toggleSubscriptionEnabled(id: String, enabled: Boolean) {
        val current = _state.value.appSettings
        val entry = current.subscriptionSources.firstOrNull { it.id == id } ?: run {
            _state.update { it.copy(source = it.source.copy(managerMessage = "订阅记录不存在，请刷新后重试。")) }
            return
        }
        if (entry.enabled == enabled) return
        val updated = com.tvbox.app.domain.SubscriptionSourceStore.upsert(
            current.subscriptionSources,
            entry.copy(enabled = enabled),
        )
        val settings = current.copy(subscriptionSources = updated)
        saveSettings(settings)
        _state.update {
            it.copy(
                appSettings = settings,
                source = it.source.copy(
                    managerMessage = if (enabled) "订阅“${entry.name}”已启用。" else "订阅“${entry.name}”已禁用，其视频源将不再参与搜索/播放。",
                ),
            )
        }
        applySourceSettings(settings)
        applyLiveSourceConfig(settings)
        runCatching { applyActiveWebTvConfigs(settings) }
        refreshLiveAfterSourceChange()
    }

    /**
     * 多订阅合并开关：开启后首页/搜索/播放的视频源为所有启用订阅的并集（[applySourceSettings]）；
     * IPTV 直播源始终聚合所有启用订阅的直播源，不随本开关或当前订阅切换。关闭恢复「仅当前订阅」的视频源语义。
     * 无订阅或单订阅时无实际差异。
     */
    fun toggleMergeMultiSource(enabled: Boolean) {
        val current = _state.value.appSettings
        if (current.mergeMultiSourceEnabled == enabled) return
        val settings = current.copy(mergeMultiSourceEnabled = enabled)
        saveSettings(settings)
        _state.update {
            it.copy(
                appSettings = settings,
                source = it.source.copy(
                    managerMessage = if (enabled) "已开启多订阅合并：首页/搜索将聚合全部启用订阅的视频源（IPTV 直播源始终聚合全部启用订阅的直播源）。" else "已关闭多订阅合并：仅加载当前订阅的视频源。",
                ),
            )
        }
        applySourceSettings(settings)
        applyLiveSourceConfig(settings)
        runCatching { applyActiveWebTvConfigs(settings) }
        refreshLiveAfterSourceChange()
    }
    fun deleteSubscriptionSource(id: String) {
        viewModelScope.launch {
            val current = _state.value.appSettings
            val removal = com.tvbox.app.domain.SubscriptionSourceStore.remove(current.subscriptionSources, id)
            if (removal.remaining.size == current.subscriptionSources.size) {
                _state.update { it.copy(source = it.source.copy(managerMessage = "订阅记录不存在，请刷新后重试。")) }
                return@launch
            }
            // 同一条源可能被多个订阅登记（配置重叠）：只撤下已无任何剩余订阅认领的源，
            // 否则删除订阅 B 会把订阅 A 仍在用的同 id 源一起删掉。
            val removeVideoIds = com.tvbox.app.domain.SubscriptionSourceStore.removableVideoIds(removal)
            val removeLiveUrls = com.tvbox.app.domain.SubscriptionSourceStore.removableLiveUrls(removal)
            val removedLineCount = current.customVideoApiLines.count { it.id in removeVideoIds }
            val removedLiveCount = current.liveSourceUrls.count { it in removeLiveUrls }
            val settings = current.copy(
                customVideoApiLines = current.customVideoApiLines.filterNot { it.id in removeVideoIds },
                blockedSourceIds = current.blockedSourceIds.filterNot { it in removeVideoIds },
                sourceOrder = current.sourceOrder.filterNot { it in removeVideoIds },
                // 删除订阅必须把记录本身一并写回，否则记录仍留在列表里、计数也不清空，
                // 用户会看到「已删除订阅记录」但卡片还在（重复删除还会再次撤下同批源）。
                subscriptionSources = removal.remaining,
                // 删除当前订阅后切到剩余订阅的第一条：保持「一次只加载一份配置」，
                // 避免 activeSubscriptionId 为空导致仓库回退到全部源混排。
                activeSubscriptionId = if (current.activeSubscriptionId == id) {
                    removal.remaining.firstOrNull()?.id.orEmpty()
                } else {
                    current.activeSubscriptionId
                },
            )
            // 撤直播源：与远程 live-delete 相同的默认源下标重算逻辑。
            val liveSettings = run {
                val removedLive = removeLiveUrls
                val base = if (removedLive.isEmpty()) settings else {
                    val defaultUrl = settings.liveSourceUrls.getOrNull(settings.liveSourceDefaultIndex)
                    val remaining = settings.liveSourceUrls - removedLive
                    val nextDefaultIndex = defaultUrl
                        ?.takeIf { it !in removedLive }
                        ?.let { target -> remaining.indexOf(target).takeIf { idx -> idx >= 0 } }
                        ?: -1
                    settings.copy(liveSourceUrls = remaining, liveSourceDefaultIndex = nextDefaultIndex)
                }
                val remainingLiveKeys = (base.subscriptionSources.flatMap { it.liveUrls } + base.liveSourceUrls)
                    .mapTo(mutableSetOf()) { com.tvbox.app.domain.liveSourceUrlKey(it) }
                val cleanedMeta = base.liveSourceMeta.filterKeys { it in remainingLiveKeys }
                if (cleanedMeta.size == base.liveSourceMeta.size) base else base.copy(liveSourceMeta = cleanedMeta)
            }
            applySourceSettings(liveSettings)
            applyLiveSourceConfig(liveSettings)
            // 删除订阅时清理其 webtv 配置备份，并按剩余生效订阅重新应用辅助配置（无则清空）。
            runCatching {
                webTvConfigStore.removeFor(id)
                applyActiveWebTvConfigs(liveSettings)
            }
            refreshLiveAfterSourceChange()
            val available = availableApiLinesFor(liveSettings)
            val allLines = allApiLinesFor(liveSettings)
            val (finalSettings, selectionMissing) = resolveHomeSelection(liveSettings, available)
            saveSettings(finalSettings)
            _state.update {
                it.copy(
                    apiLines = available,
                    allSourceLines = allLines,
                    selectedApiLineId = finalSettings.homeApiLineId,
                    appSettings = finalSettings,
                    source = it.source.copy(
                        latencies = it.source.latencies.filterKeys { key -> key !in removeVideoIds },
                        managerMessage = "已删除订阅记录，撤下 $removedLineCount 个视频源、" +
                            "$removedLiveCount 个直播源",
                    ),
                )
            }
            persistSourceLatencies()
            if (selectionMissing) {
                switchHomeApiLine(finalSettings.homeApiLineId)
            }
        }
    }

    /**
     * 多仓的单条子配置。`data` 为 null 表示该子配置尚未加载（其余子配置在用户切换时再拉取），
     * 但仍要保留订阅记录，供「订阅源」列表切换/同步。
     */
    private data class WarehouseChild(
        val entry: SourceConfigCodec.WarehouseEntry,
        val data: SourceConfigCodec.ImportedSources?,
    )

    /**
     * 只拉取多仓中的一条子配置（对齐 FongMi/TV `VodConfig.parseDepot` 的按需加载）。
     * 失败返回 null，由调用方提示用户在该子配置的订阅记录上重试。
     */
    private suspend fun fetchWarehouseChild(
        entry: SourceConfigCodec.WarehouseEntry,
        fetcher: SourceConfigFetcher,
    ): SourceConfigCodec.ImportedSources? = withContext(Dispatchers.IO) {
        try {
            val payload = withTimeout(WAREHOUSE_FETCH_TIMEOUT_MS) { fetcher.fetch(entry.url) }
            val decodedBody = SubscriptionDecoder.decode(url = entry.url, payload)
            SourceConfigCodec.parseImport(decodedBody, baseUrl = entry.url).imported
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 兜 Throwable：NoClassDefFoundError 这类 Error 也只算该子配置失败，
            // 不能把整次导入卡在 importing=true。
            null
        }
    }

    /**
     * m3u/TXT 直播订阅兜底导入：订阅导入链路（本地设置页 / 远程网页端）此前只认 JSON
     * （TVBox / storeHouse / sources.json），填 m3u 订阅地址会直接报「JSON 解析失败」。
     * 这里在 JSON 解析失败后用直播源解析器兜底校验：内容确实能解析出频道且输入是
     * URL 时，把该地址追加进直播源列表并返回导入摘要；返回 null 表示不是直播订阅，
     * 调用方保留原 JSON 错误信息。粘贴的直播源文本无法持久化为订阅地址，仅提示改用地址。
     */
    private fun importLiveSubscriptionIfPresent(input: String, isUrl: Boolean, decoded: String): String? {
        // 复用导入 dry-run：只做本地结构校验不发网络请求；能解析出频道才认定是直播订阅，
        // 避免 HTML 错误页或损坏 JSON 被误判后掩盖原错误信息。
        val dryRun = dryRunLiveSource(decoded)
        if (!dryRun.ok) return null
        if (!isUrl) {
            return "识别为 ${dryRun.format} 直播源文本（${dryRun.channelCount} 个频道），" +
                "请改用其网络地址导入（直播源管理支持粘贴地址）"
        }
        val url = input.trim()
        val current = _state.value
        val merge = com.tvbox.app.domain.mergeImportedLiveSources(
            current.appSettings,
            listOf(com.tvbox.app.domain.LiveSourceEntry(url = url)),
        )
        val alreadyPresent = merge.addedUrls.isEmpty()
        val settings = merge.settings
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
        applyLiveSourceConfig(settings)
        if (_state.value.screen == TvScreen.Live) refreshLive()
        return buildString {
            append(
                if (alreadyPresent) "该直播订阅地址已存在" else "已识别为 ${dryRun.format} 直播订阅并追加到直播源列表",
            )
            append("：共 ${dryRun.channelCount} 个频道 / ${dryRun.lineCount} 条线路 / ${dryRun.groupCount} 个分组")
            if (merge.adoptedDefault) append("，已设为默认直播源")
            val warnings = dryRun.warnings()
            if (warnings.isNotEmpty()) append("；${warnings.joinToString("，")}")
            append("。")
        }
    }

    fun updateLiveSourceUrls(urls: List<String>, defaultGroup: String = "", defaultIndex: Int = -1) {
        val normalized = urls.map { it.trim() }.filter { it.isNotEmpty() }
        val current = _state.value
        // 使用调用方传入的 defaultIndex；未传入时按 URL 保留当前默认项（列表增删/重排后下标可能变化）。
        val effectiveDefaultIndex = if (defaultIndex >= 0) {
            // 调用方传入的下标也要按最终列表校验，避免持久化越界下标。
            defaultIndex.takeIf { idx -> idx in normalized.indices } ?: -1
        } else {
            val defaultKey = current.appSettings.liveSourceUrls
                .getOrNull(current.appSettings.liveSourceDefaultIndex)
                ?.let { com.tvbox.app.domain.liveSourceUrlKey(it) }
            if (defaultKey.isNullOrBlank()) {
                -1
            } else {
                normalized.indexOfFirst { com.tvbox.app.domain.liveSourceUrlKey(it) == defaultKey }
            }
        }
        val settings = current.appSettings.copy(
            liveSourceUrls = normalized,
            liveSourceDefaultGroup = defaultGroup,
            liveSourceDefaultIndex = effectiveDefaultIndex,
        )
        applyLiveSourceConfig(settings)
        commitSettings(settings)
        if (_state.value.screen == TvScreen.Live) refreshLive()
    }

    /** 把当前生效的电视直播源（全部启用订阅 + 无主手动源）应用到仓库。 */
    private fun applyLiveSourceConfig(settings: AppSettings) {
        val specs = com.tvbox.app.domain.effectiveLiveSources(settings)
        val defaultKey = settings.liveSourceUrls.getOrNull(settings.liveSourceDefaultIndex)
            ?.let { com.tvbox.app.domain.liveSourceUrlKey(it) }
        val defaultIndex = defaultKey?.let { key ->
            specs.indexOfFirst { com.tvbox.app.domain.liveSourceUrlKey(it.url) == key }
        } ?: -1
        liveRepository.setSourceSpecs(specs, settings.liveSourceDefaultGroup, defaultIndex)
        val selectedIndex = com.tvbox.app.domain.resolveLiveSourceSelectionIndex(
            specs = specs,
            persistedUrl = settings.liveSelectedSourceUrl,
            persist = settings.livePersistSelectedSource,
        )
        liveRepository.setSourceSelection(selectedIndex)
        _state.update {
            it.copy(live = it.live.copy(selectedSourceIndex = if (selectedIndex >= 0) selectedIndex + 1 else 0))
        }
    }

    /** 设置电视直播默认源：为指定下标的源标记为默认（同一时间只有一个默认源）。 */
    fun setLiveSourceDefaultIndex(index: Int) {
        val current = _state.value
        if (index !in current.appSettings.liveSourceUrls.indices) return
        val settings = current.appSettings.copy(liveSourceDefaultIndex = index)
        _state.update { it.copy(appSettings = settings) }
        // 统一走 settingsWriteJob 串行提交（saveSettings 内部为 commit），避免与专项写入乱序回退。
        saveSettings(settings)
        applyLiveSourceConfig(settings)
        // 默认源立即生效：当前频道列表可能来自旧源，不重载会让用户以为"设置没成功"。
        if (_state.value.screen == TvScreen.Live) refreshLive()
    }

    /**
     * 按 URL 设置默认直播源（供「默认直播源」列表直接选择生效直播源）：
     * 空串表示清除默认（合并全部）；URL 已存在于 liveSourceUrls 则复用其下标，
     * 不存在则追加到列表末尾，保证默认项始终能映射到持久化下标。
     */
    fun setLiveSourceDefaultUrl(url: String) {
        val current = _state.value
        val key = com.tvbox.app.domain.liveSourceUrlKey(url)
        if (key.isBlank()) {
            if (current.appSettings.liveSourceDefaultIndex == -1) return
            val settings = current.appSettings.copy(liveSourceDefaultIndex = -1)
            _state.update { it.copy(appSettings = settings) }
            saveSettings(settings)
            applyLiveSourceConfig(settings)
            if (_state.value.screen == TvScreen.Live) refreshLive()
            return
        }
        val urls = current.appSettings.liveSourceUrls
        val existingIndex = urls.indexOfFirst { com.tvbox.app.domain.liveSourceUrlKey(it) == key }
        val normalizedUrl = com.tvbox.app.domain.normalizeLiveSourceStoredUrl(url)
        val updatedUrls = if (existingIndex >= 0) urls else urls + normalizedUrl
        val targetIndex = if (existingIndex >= 0) existingIndex else updatedUrls.lastIndex
        if (updatedUrls == urls && current.appSettings.liveSourceDefaultIndex == targetIndex) return
        val settings = current.appSettings.copy(
            liveSourceUrls = updatedUrls,
            liveSourceDefaultIndex = targetIndex,
        )
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
        applyLiveSourceConfig(settings)
        if (_state.value.screen == TvScreen.Live) refreshLive()
    }

    /**
     * 从用户当前编辑区设默认直播源（不要求该 URL 已持久化）：
     * 把 [defaultIndex] 应用到「当前 URL 文本」对应的归一化列表，并连同现有其他字段一起保存。
     * 若 defaultIndex 越界或为空则忽略；仅当 effective 下标相比当前已保存值发生变化时才触发刷新。
     */
    fun setLiveSourceDefaultIndexFromDraft(urlsText: String, defaultIndex: Int) {
        val urls = urlsText.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) return
        val normalizedUrls = urls.distinct()
        val effectiveIdx = if (defaultIndex in normalizedUrls.indices) defaultIndex else -1
        val current = _state.value
        val currentSavedUrls = current.appSettings.liveSourceUrls
        val currentDefault = current.appSettings.liveSourceDefaultIndex
        // 若当前编辑区内容与已保存的 URL 完全一致且 defaultIndex 无变化，跳过重复写入。
        if (normalizedUrls == currentSavedUrls && effectiveIdx == currentDefault) return
        val settings = current.appSettings.copy(
            liveSourceUrls = normalizedUrls,
            liveSourceDefaultGroup = current.appSettings.liveSourceDefaultGroup,
            liveSourceDefaultIndex = effectiveIdx,
        )
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
        applyLiveSourceConfig(settings)
        if (_state.value.screen == TvScreen.Live) refreshLive()
    }

    /** 手动添加/更新自定义直播源（可选名称与同时设为默认）。 */
    fun addLiveSource(url: String, name: String = "", setAsDefault: Boolean = false) {
        val current = _state.value
        val updated = com.tvbox.app.domain.addCustomLiveSource(
            settings = current.appSettings,
            rawUrl = url,
            name = name,
            setAsDefault = setAsDefault,
        )
        if (updated == current.appSettings) return
        _state.update { it.copy(appSettings = updated) }
        saveSettings(updated)
        applyLiveSourceConfig(updated)
        if (_state.value.screen == TvScreen.Live) refreshLive()
    }

    /** 清除电视直播默认源。 */
    fun clearLiveSourceDefaultIndex() {
        val current = _state.value
        if (current.appSettings.liveSourceDefaultIndex == -1) return
        val settings = current.appSettings.copy(liveSourceDefaultIndex = -1)
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
        applyLiveSourceConfig(settings)
        if (_state.value.screen == TvScreen.Live) refreshLive()
    }

    /** 切换剧集排序顺序（正序 ↔ 倒序），持久化到 SharedPreferences。 */
    /** 详情页切换播放线路：重置到该线路第 1 集，滚动位置按线路各自记忆。 */
    fun selectDetailSource(index: Int) {
        val current = _state.value
        val movie = current.detailMovie ?: return
        if (index !in movie.playSources.indices || index == current.selectedSourceIndex) return
        _state.update { it.copy(selectedSourceIndex = index, selectedEpisodeIndex = 0) }
    }

    /** 读取详情页选集滚动位置；没有记录返回 -1（调用方回落到"滚到选中集"）。 */
    fun detailScrollIndexFor(movieId: Int, sourceIndex: Int): Int =
        detailEpisodeScrollIndex["$movieId:$sourceIndex"] ?: -1

    /** 记录详情页选集滚动位置；离开详情页/切换线路时都会调用。 */
    fun rememberDetailScrollIndex(movieId: Int, sourceIndex: Int, index: Int) {
        val key = "$movieId:$sourceIndex"
        if (index <= 0) detailEpisodeScrollIndex.remove(key) else detailEpisodeScrollIndex[key] = index
    }

    fun toggleEpisodeSortReverse() {
        val current = _state.value
        val settings = current.appSettings.copy(episodeSortReverse = !current.appSettings.episodeSortReverse)
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
    }

    /** 屏蔽/恢复视频源分类：屏蔽后该分类不再出现在电视的分类与影片列表。 */
    fun addBlockedVideoCategory(categoryName: String) {
        val name = categoryName.trim()
        if (name.isBlank()) return
        val current = _state.value
        if (name in current.appSettings.blockedVideoCategories) return
        val settings = current.appSettings.copy(
            blockedVideoCategories = (current.appSettings.blockedVideoCategories + name).distinct(),
        )
        saveSettings(settings)
        val blockingCurrent = current.selectedCategoryId
            ?.let { id -> current.categories.firstOrNull { it.id == id }?.name }
            ?.let { it == name } == true
        _state.update {
            it.copy(
                appSettings = settings,
                categories = filterBlockedCategories(it.categories, settings.blockedVideoCategories),
                movies = it.movies.filter { movie -> movie.typeName !in settings.blockedVideoCategories },
                selectedCategoryId = if (blockingCurrent) null else it.selectedCategoryId,
            )
        }
        if (blockingCurrent) refreshHome()
    }

    fun removeBlockedVideoCategory(categoryName: String) {
        val name = categoryName.trim()
        val current = _state.value
        if (name !in current.appSettings.blockedVideoCategories) return
        val settings = current.appSettings.copy(
            blockedVideoCategories = current.appSettings.blockedVideoCategories - name,
        )
        commitSettings(settings)
        refreshHome()
    }

    fun clearBlockedVideoCategories() {
        val current = _state.value
        if (current.appSettings.blockedVideoCategories.isEmpty()) return
        val settings = current.appSettings.copy(blockedVideoCategories = emptyList())
        commitSettings(settings)
        refreshHome()
    }

    fun updateIntroSkipSeconds(seconds: Int) {
        val settings = _state.value.appSettings.copy(introSkipSeconds = seconds.coerceIn(0, 600))
        commitSettings(settings)
    }

    fun updateOutroSkipSeconds(seconds: Int) {
        val settings = _state.value.appSettings.copy(outroSkipSeconds = seconds.coerceIn(0, 600))
        commitSettings(settings)
    }

    /** 删除（屏蔽）或恢复平台直播站点，例如斗鱼、虎牙。 */
    fun togglePlatformLiveSiteBlocked(siteId: String) {
        val current = _state.value
        val blocked = current.appSettings.blockedPlatformSiteIds
        val settings = current.appSettings.copy(
            blockedPlatformSiteIds = if (siteId in blocked) blocked - siteId else (blocked + siteId).distinct(),
        )
        val visibleSites = allPlatformLiveSites.filter { it.id !in settings.blockedPlatformSiteIds }
        saveSettings(settings)
        _state.update { state ->
            val staysOnBlockedSite = state.platformLive.destination == PlatformLiveDestination.Rooms &&
                state.platformLive.selectedSite?.id == siteId
            state.copy(
                appSettings = settings,
                platformLive = state.platformLive.copy(
                sites = visibleSites,
                allSites = allPlatformLiveSites,
                quickCategories = state.platformLive.quickCategories
                    .filter { it.site.id !in settings.blockedPlatformSiteIds },
                selectedSite = if (staysOnBlockedSite) null else state.platformLive.selectedSite,
                destination = if (staysOnBlockedSite) {
                    PlatformLiveDestination.Sites
                } else {
                    state.platformLive.destination
                }),
            )
        }
    }

    fun sourceConfigTvboxJson(): String {
        return SourceConfigCodec.exportTvbox(
            lines = _state.value.apiLines,
            liveUrls = _state.value.appSettings.liveSourceUrls,
        )
    }

    fun sourceConfigSourcesJson(): String {
        return SourceConfigCodec.exportSourcesJson(
            lines = _state.value.apiLines,
        )
    }

    private fun persistSourceLatencies() {
        viewModelScope.launch {
            val latencies = _state.value.source.latencies
            appSettingsRepository.saveSpeedLatencies(latencies)
            // 时间戳只随仍存在的线路落盘，避免删除线路后残留。
            appSettingsRepository.saveSpeedLatencyTimes(speedTestedAtMs.filterKeys { it in latencies })
        }
    }

    /** 记录一条测速结果：成功写入时间戳（TTL 内可复用），失败清除时间戳促使下轮重测。 */
    private fun recordSpeedResult(lineId: String, latency: Long?) {
        if (latency != null) {
            speedTestedAtMs[lineId] = System.currentTimeMillis()
        } else {
            speedTestedAtMs.remove(lineId)
        }
    }


    private fun loadHomePage(reset: Boolean, forceRefresh: Boolean = false) {
        if (_state.value.isShowingDoubanHot) {
            loadDoubanHotPage(reset = reset, forceRefresh = forceRefresh)
        } else {
            launchCatalogHomePage(reset = reset)
        }
    }

    fun syncPlayerEpisode(episodeIndex: Int) {
        _state.update { state ->
            val episodes = state.detailMovie
                ?.playSources
                ?.getOrNull(state.playerSourceIndex)
                ?.episodes
                .orEmpty()
            if (episodeIndex !in episodes.indices) {
                state
            } else {
                state.copy(
                    selectedSourceIndex = state.playerSourceIndex,
                    selectedEpisodeIndex = episodeIndex,
                    playerEpisodeIndex = episodeIndex,
                    playerStartPositionMs = 0L,
                )
            }
        }
    }

    private fun loadDoubanHotPage(reset: Boolean, forceRefresh: Boolean) {
        homeJob?.cancel()
        val current = _state.value
        val nextPage = if (reset) 1 else current.page + 1
        if (reset) loadMoreRetryPage = -1
        homeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    homeLoading = reset,
                    loadingMore = !reset,
                    homeError = null,
                    homeNotice = if (reset) null else it.homeNotice,
                    movies = if (reset) emptyList() else it.movies,
                    doubanHotMovies = if (reset) emptyList() else it.doubanHotMovies,
                    doubanHotFallbackActive = false,
                )
            }
            runCatching {
                doubanHotRepository.getRecentHot(
                    page = nextPage,
                    forceRefresh = forceRefresh,
                    pageSize = current.appSettings.doubanHotPageSize,
                )
            }.onSuccess { result ->
                _state.update {
                    it.copy(
                        doubanHotMovies = if (reset) {
                            result.items
                        } else {
                            (it.doubanHotMovies + result.items)
                                .distinctBy { item -> item.doubanId.ifBlank { item.title } }
                        },
                        page = result.page,
                        pageCount = result.pageCount,
                        total = result.total,
                        homeLoading = false,
                        loadingMore = false,
                        homeError = null,
                        homeNotice = null,
                    )
                }
                loadMoreRetryPage = -1
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                if (reset) {
                    val fallbackNotice = "豆瓣热播暂时不可用，已显示当前线路最近更新"
                    _state.update { it.copy(doubanHotFallbackActive = true, homeNotice = fallbackNotice) }
                    launchCatalogHomePage(
                        reset = true,
                        fallbackNotice = fallbackNotice,
                        cancelCurrent = false,
                    )
                } else {
                    loadMoreRetryPage = nextPage
                    loadMoreRetryAtMs = System.currentTimeMillis()
                    _state.update {
                        it.copy(
                            homeLoading = false,
                            loadingMore = false,
                            homeNotice = "热播加载失败，稍后将自动重试",
                        )
                    }
                }
            }
        }
    }

    private fun launchCatalogHomePage(
        reset: Boolean,
        fallbackNotice: String? = null,
        cancelCurrent: Boolean = true,
    ) {
        if (cancelCurrent) homeJob?.cancel()
        val current = _state.value
        val nextPage = if (reset) 1 else current.page + 1
        if (reset) loadMoreRetryPage = -1
        homeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    homeLoading = reset,
                    loadingMore = !reset,
                    homeError = null,
                    homeNotice = fallbackNotice ?: if (reset) null else it.homeNotice,
                    movies = if (reset) emptyList() else it.movies,
                    doubanHotFallbackActive = fallbackNotice != null || it.doubanHotFallbackActive,
                )
            }
            runCatching {
                val latest = _state.value
                val selectedTypeId = latest.selectedCategoryId
                val parentTypeIds = latest.childCategoryIdsForSelectedParent()
                when {
                    selectedTypeId != null -> repository.getMovies(
                        apiLineId = latest.selectedApiLineId,
                        page = nextPage,
                        typeId = selectedTypeId,
                        extend = latest.categoryFilterSelections,
                    )
                    parentTypeIds.isNotEmpty() -> repository.getMoviesByTypeIds(
                        apiLineId = latest.selectedApiLineId,
                        page = nextPage,
                        typeIds = parentTypeIds,
                    )
                    latest.selectedParentCategoryId != null -> repository.getMovies(
                        apiLineId = latest.selectedApiLineId,
                        page = nextPage,
                        typeId = latest.selectedParentCategoryId,
                    )
                    latest.isDefaultAllCategorySelection() && !latest.selectedApiLineIsSpider() -> repository.getMovies(
                        apiLineId = latest.selectedApiLineId,
                        page = nextPage,
                        typeId = DEFAULT_ALL_CATEGORY_TYPE_ID,
                    )
                    else -> repository.getMovies(
                        apiLineId = latest.selectedApiLineId,
                        page = nextPage,
                    )
                }
            }.onSuccess { result ->
                // 站点首页只给分类、不给影片（如 csp_Bili 的 homeContent）：默认「全部」
                // 拉不到内容时自动落到第一个分类，否则切到这类源只会看到空列表。
                val autoCategoryId = if (
                    reset && result.movies.isEmpty() && result.categories.isNotEmpty() &&
                    _state.value.isDefaultAllCategorySelection()
                ) {
                    pickAutoCategoryId(result.categories)
                } else {
                    null
                }
                if (autoCategoryId != null && autoCategoryId != _state.value.selectedCategoryId) {
                    selectChildCategory(autoCategoryId)
                    return@onSuccess
                }
                _state.update {
                    val blocked = it.appSettings.blockedVideoCategories
                    it.copy(
                        categories = filterBlockedCategories(
                            if (result.categories.isNotEmpty()) result.categories else it.categories,
                            blocked,
                        ),
                        movies = (
                            if (reset) {
                                result.movies
                            } else {
                                (it.movies + result.movies).distinctBy { movie -> "${movie.apiLineId}-${movie.id}" }
                            }
                            ).filter { movie -> movie.typeName !in blocked },
                        page = result.page,
                        pageCount = if (!reset && result.movies.isEmpty() && result.pageCount <= 0) {
                            // PD-4：服务端不返回总页数（pageCount<=0）且翻到空页时，把试探
                            // 收敛为「已到末页」——否则 canLoadMore 恒真，footer 的
                            // LaunchedEffect 每 ~800ms 重复请求同一页，直到离开首页。
                            maxOf(result.page, it.page)
                        } else {
                            result.pageCount
                        },
                        total = result.total,
                        homeLoading = false,
                        loadingMore = false,
                        homeError = null,
                        // 成功加载后清掉上一轮（含加载更多失败）的提示，避免常驻。
                        homeNotice = null,
                    )
                }
                loadMoreRetryPage = -1
            }.onFailure { error ->
                // 取消异常（切换分类时旧 job 被 cancel）不做任何 UI 处理，避免显示错误。
                val message = error.uiFailureMessageOrNull() ?: return@onFailure
                if (!reset) {
                    loadMoreRetryPage = nextPage
                    loadMoreRetryAtMs = System.currentTimeMillis()
                }
                _state.update {
                    it.copy(
                        homeLoading = false,
                        loadingMore = false,
                        // 加载更多失败不能整页替换列表：保留已加载内容与滚动位置，只给轻提示。
                        homeError = if (!reset) null else message,
                        homeNotice = if (!reset) "加载更多失败，稍后重试" else it.homeNotice,
                    )
                }
                if (_state.value.categories.isEmpty()) {
                    loadCategoriesOnly()
                }
            }
        }
    }

    private fun loadCategoriesOnly() {
        val apiLineId = _state.value.selectedApiLineId
        // 快速切源/连续改屏蔽分类时，旧请求可能后到；取消旧 job 并校验源，避免过期分类覆盖新源。
        categoriesJob = relaunch(categoriesJob) {
            runCatching { repository.getCategories(apiLineId = apiLineId) }
                .onSuccess { categories ->
                    _state.update { state -> state.applyCategoryResult(apiLineId, categories) }
                }
        }
    }

    private suspend fun findPlayableDoubanMovie(title: String, apiLineId: String): Movie? {
        val keyword = title.trim()
        if (keyword.isBlank()) return null
        // 多页尝试（page 1~3）：第1页命中不了但后续页有结果的源（分页排序/置顶推荐挤占首页），
        // 仍能找到片。findBestTitleMatchIndex 已含「归一化精确 + 归一化包含」两级匹配，
        // 覆盖标点/空格差异与别名索引。
        for (page in 1..3) {
            val movies = runCatching {
                repository.getMovies(
                    apiLineId = apiLineId,
                    page = page,
                    keyword = keyword,
                ).movies
            }.onFailure { error ->
                if (error is CancellationException) throw error
            }.getOrNull().orEmpty()
            if (movies.isEmpty()) continue
            val matchedIndex = findBestTitleMatchIndex(keyword, movies.map { it.name })
                ?: continue // 本页无命中：继续翻页；全部翻完仍无命中则返回 null。
            return movies.getOrNull(matchedIndex)
        }
        return null
    }

    private fun loadHistory(triggerUpdateCheck: Boolean = false) {
        viewModelScope.launch {
            // 同样串行化：若此前有进度保存在排队，先等它写完再读，
            // 避免历史页短暂显示缺一条/旧位置的列表。
            historyWriteMutex.withLock {
                runCatching { historyRepository.getHistory() }
                    .onSuccess { history ->
                        val maxItems = com.tvbox.app.domain.MemoryGovernor.effectivePosterLimit(
                            _state.value.appSettings.historyMaxItems,
                            currentMemoryTier(),
                        )
                        _state.update { it.copy(historyItems = history.take(maxItems)) }
                    }
                    .onFailure { error ->
                        TLog.w("TVBoxHistory") { "【历史读取失败】${error::class.simpleName}" }
                    }
            }
            // 无论成功与否都标记完成，首页据此一次性渲染「继续观看」，避免列表下移。
            _state.update { it.copy(historyLoaded = true) }
            if (triggerUpdateCheck) {
                checkHistoryUpdates()
            }
        }
    }

    private fun checkHistoryUpdates(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastHistoryUpdateCheckAtEpochMs < HISTORY_UPDATE_GLOBAL_COOLDOWN_MS) return
        val snapshot = _state.value.historyItems
        if (snapshot.isEmpty()) return
        val todayBucket = com.tvbox.app.domain.weekBucketOf(now)
        val targets = snapshot
            // 推断的更新日恰是今天的条目排最前：名额有限时优先确认「今晚该更新的」，
            // 其余仍按最近观看时间降序。
            .sortedWith(
                compareByDescending<com.tvbox.app.domain.WatchHistoryItem> {
                    com.tvbox.app.domain.deriveUpdateWeekday(it.updateWeekdayCounts) == todayBucket
                }.thenByDescending { it.updatedAtEpochMs },
            )
            .filter { item ->
                item.movieId > 0 && item.apiLineId.isNotBlank() &&
                    (force || item.lastUpdateCheckEpochMs <= 0L ||
                        now - item.lastUpdateCheckEpochMs > HISTORY_UPDATE_ITEM_COOLDOWN_MS)
            }
            .take(HISTORY_UPDATE_MAX_ITEMS)
        if (targets.isEmpty()) return
        lastHistoryUpdateCheckAtEpochMs = now
        historyUpdateCheckJob?.cancel()
        historyUpdateCheckJob = viewModelScope.launch {
            _state.update { it.copy(historyUpdateChecking = true) }
            val semaphore = Semaphore(HISTORY_UPDATE_PARALLELISM)
            try {
                // 整批总预算：单条超时之外，还要给整批兜底，避免源全挂时检查串行拖到 20s+ 的 spinner。
                withTimeoutOrNull(HISTORY_UPDATE_BATCH_TIMEOUT_MS) {
                    coroutineScope {
                    targets.map { item ->
                        async {
                            semaphore.withPermit {
                                ensureActive()
                                // 跨源探测用「最快响应的源」：并发扇出到全部已启用源，任一源返回有效集数即采纳，
                                // 不被原记录源（慢/挂）阻塞。这样即使原源不可用，只要还有可用源就能判断是否更新。
                                val latest = withTimeoutOrNull(HISTORY_UPDATE_TIMEOUT_MS) {
                                    repository.probeLatestEpisodeCount(item.apiLineId, item.movieId, item.movieName)
                                } ?: 0
                                if (latest <= 0) return@withPermit
                                val checkedAt = System.currentTimeMillis()
                                historyWriteMutex.withLock {
                                    runCatching {
                                        historyRepository.updateEpisodeCheck(
                                            apiLineId = item.apiLineId,
                                            movieId = item.movieId,
                                            latestEpisodeCount = latest,
                                            checkedAtEpochMs = checkedAt,
                                        )
                                    }.onSuccess { updated ->
                                        // 用 repository 权威结果 patch「本条」，而非整体替换 historyItems：
                                        // 多条历史并发检查时，各自只更新自己的条目，避免旧表覆盖刚写入的其他条。
                                        _state.update { state ->
                                            val maxItems = com.tvbox.app.domain.MemoryGovernor.effectivePosterLimit(
                                                state.appSettings.historyMaxItems,
                                                currentMemoryTier(),
                                            )
                                            val patched = state.historyItems.map { h ->
                                                if (h.apiLineId == item.apiLineId && h.movieId == item.movieId) {
                                                    val newest = updated.firstOrNull {
                                                        it.apiLineId == item.apiLineId && it.movieId == item.movieId
                                                    }
                                                    if (newest == null) h else newest.copy(
                                                        latestEpisodeCount = maxOf(h.latestEpisodeCount, newest.latestEpisodeCount),
                                                        lastUpdateCheckEpochMs = maxOf(h.lastUpdateCheckEpochMs, newest.lastUpdateCheckEpochMs),
                                                    )
                                                } else h
                                            }
                                            state.copy(
                                                historyItems = patched.take(maxItems),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                    }
                } // withTimeoutOrNull(HISTORY_UPDATE_BATCH_TIMEOUT_MS)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                // 单次跨源检查失败不影响本地历史展示与后续重试；但至少留日志便于排查“历史没更新”的原因。
                TLog.w("TVBoxHistory", t) { "checkHistoryUpdates 整批中止：${t.message}" }
            } finally {
                _state.update { it.copy(historyUpdateChecking = false) }
            }
        }
    }

    private fun refreshPlaybackHealth() {
        viewModelScope.launch {
            runCatching { playbackHealthRepository.getSnapshot() }
                .onSuccess { snapshot ->
                    _state.update { it.copy(playbackHealth = snapshot) }
                }
            runCatching { playbackHealthRepository.getEvidence(50) }
                .onSuccess { evidence ->
                    _state.update { it.copy(playbackEvidence = evidence) }
                }
        }
    }

    /**
     * 电视端 DLNA/UPnP 接收端开关同步：仅在电视形态且用户开启开关时启动接收服务，
     * 否则停止。随设备模式 / 设置变化而启停，避免手机模式或用户关闭时白白占用监听端口。
     */
    private fun syncDlnaRenderer() {
        val state = _state.value
        val enabled = state.effectiveDeviceMode == DeviceMode.Television && state.appSettings.tvDlnaRendererEnabled
        if (enabled && dlnaRendererServer == null) {
            dlnaRendererServer = DlnaRendererServer(
                context = appContext,
                scope = viewModelScope,
                onPlayRequested = { url -> playExternalUrl(url, title = null) },
            ).also { it.start() }
        } else if (!enabled) {
            dlnaRendererServer?.stop()
            dlnaRendererServer = null
        }
    }

    /** 设置变更后既落盘又同步内存态；收敛原先 33 处相同的两行样板。 */
    private fun commitSettings(settings: AppSettings) {
        val previous = _state.value.appSettings
        // 设置变更即时刷新播放作用域 UA（「播放请求 UA」/UA 模式/s 全局 UA 变动下一次播放即生效）。
        com.tvbox.app.data.network.GlobalUserAgent.playbackValue =
            com.tvbox.app.domain.UaScope.resolve("playback", settings)
        saveSettings(settings, rollbackTo = previous)
        _state.update { it.copy(appSettings = settings) }
        syncDlnaRenderer()
        if (settings.dohMode != previous.dohMode) {
            // DoH 档位变化需要重装网络覆盖（install 内按新档位构造 DNS policy）。
            applyActiveWebTvConfigs(settings)
        }
    }

    /** 恢复出厂/清空偏好后重新读取设置，避免界面继续显示旧内存态。 */
    fun reloadSettingsAfterFactoryReset() {
        viewModelScope.launch {
            val settings = runCatching { appSettingsRepository.getSettings() }.getOrNull() ?: AppSettings()
            _state.update { it.copy(appSettings = settings) }
            syncDlnaRenderer()
        }
    }

    private fun saveSettings(settings: AppSettings, rollbackTo: AppSettings? = null) {
        val previous = settingsWriteJob
        settingsWriteJob = viewModelScope.launch {
            previous?.join()
            runCatching { appSettingsRepository.saveSettings(settings) }
                .onFailure {
                    // PF-12：落盘失败时把内存态回滚到本次提交前的值，避免 UI 继续显示
                    // 一个从未保存成功的设置。仅当内存态仍是本次提交值时才回滚；
                    // 用户已继续改过则交给后续提交自己的回滚处理。
                    _state.update { state ->
                        state.copy(
                            settingsSaveError = "设置保存失败",
                            appSettings = if (rollbackTo != null && state.appSettings == settings) {
                                rollbackTo
                            } else {
                                state.appSettings
                            },
                        )
                    }
                }
        }
    }

    private fun recordPlaybackIssue(state: TvBoxUiState, issueType: PlaybackIssueType) {
        val key = state.playbackHealthKeyOrNull() ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            runCatching {
                playbackHealthRepository.recordIssue(
                    key = key,
                    issueType = issueType,
                    nowMs = now,
                )
            }.onSuccess { snapshot ->
                _state.update { it.copy(playbackHealth = snapshot) }
            }
            val evidence = com.tvbox.app.domain.PlaybackEvidence(
                atMs = now,
                source = key,
                event = when (issueType) {
                    com.tvbox.app.domain.PlaybackIssueType.SlowBuffer ->
                        com.tvbox.app.domain.PlaybackEvidenceEvent.BufferStall
                    else -> com.tvbox.app.domain.PlaybackEvidenceEvent.PlaybackError
                },
                detail = issueType.name,
            )
            runCatching { playbackHealthRepository.recordEvidence(evidence) }
                .onSuccess { list ->
                    _state.update { it.copy(playbackEvidence = list) }
                }
        }
    }

    /**
     * 该频道进台时优先使用的线路下标，按三级记忆依次判定：
     * 1. 该频道上次成功播放的线路（最贴近"这台就是这条线好用"）；
     * 2. 否则按域名评分挑选：同一 CDN 域名下其它频道的成败会传导过来
     *    （[rankLiveLineIndicesByDomain]），源里通道多时能直接跳过近期塌掉的域名；
     * 3. 都没有记录时回第 1 条，保持源内原顺序。
     */
    /** 记住频道上次播放的线路地址与下标；地址优先，源更新后线路顺序变化也能回到原线路。 */
    private fun rememberLiveLine(channel: com.tvbox.app.domain.LiveChannel, lineIndex: Int) {
        val url = channel.lines.getOrNull(lineIndex)?.url.orEmpty()
        liveLinePrefs?.saveLine(channel.key(), lineIndex, url)
    }

    private fun TvBoxUiState.rememberedLineIndexOf(channel: com.tvbox.app.domain.LiveChannel): Int {
        val preferred = rememberedLineCandidateOf(channel)
        // 会话隔离：首选线路若已连续失败到阈值，进台改取首个未隔离线路；
        // 全部被隔离时保持原择优结果，绝不因隔离造成彻底无源。
        return liveLineQuarantine.usablePreferredIndex(
            "${channel.groupName}#${channel.name}", preferred, channel.lines.size,
        )
    }

    private fun TvBoxUiState.rememberedLineCandidateOf(channel: com.tvbox.app.domain.LiveChannel): Int {
        val savedUrl = liveLinePrefs?.getSavedLineUrl(channel.key()).orEmpty()
        val savedIndex = liveLinePrefs?.getSavedLineIndex(channel.key()) ?: -1
        val remembered = com.tvbox.app.data.resolveRememberedLineIndex(channel.lines, savedUrl, savedIndex)
        if (remembered >= 0) return remembered
        val now = System.currentTimeMillis()
        val scores = liveDomainScores?.snapshot().orEmpty()
        if (scores.isNotEmpty()) {
            val ranked = rankLiveLineIndicesByDomain(channel.lines, scores, now)
            // 只在"确有可用依据"时改顺序：最优线路评分为 0（全无记录）时保持源内顺序。
            val best = ranked.firstOrNull() ?: return 0
            val bestDomain = liveLineDomain(channel.lines[best].url) ?: return 0
            val bestScore = scores[bestDomain]?.score(now) ?: 0.0
            if (bestScore > 0.0) return best
        }
        // 域名无记录时的第三级依据：该频道各线路自身的起播质量历史。
        // 同样只在有正分记录时才改顺序，避免把"从未成功"的线路误判为最优。
        val lineRecords = liveLineQualityRecords?.snapshot().orEmpty()
        if (lineRecords.isEmpty()) return 0
        val channelKey = "${channel.groupName}#${channel.name}"
        val byQuality = rankLinesByQuality(channel.lines, lineRecords, channelKey, now)
        val bestByQuality = byQuality.firstOrNull() ?: return 0
        val record = lineRecords[lineQualityKey(channelKey, bestByQuality)]
        return if (record != null && record.score(now) > 0.0) bestByQuality else 0
    }

    /** 记录当前线路的一次播放失败到域名评分表（错误/卡死/结束都会走到这里）。 */
    private fun recordLiveLineFailure(state: TvBoxUiState) {
        val channel = state.live.channels.getOrNull(state.live.channelIndex) ?: return
        val lineIndex = state.live.lineIndex
        val url = channel.lines.getOrNull(lineIndex)?.url ?: return
        val domain = liveLineDomain(url) ?: return
        liveDomainScores?.record(domain, success = false)
        liveLineQualityRecords?.record(lineQualityKey("${channel.groupName}#${channel.name}", lineIndex), null, false)
        liveLineQuarantine.recordFailure("${channel.groupName}#${channel.name}", lineIndex)
        liveLineStartAtMs = null
    }

    private fun loadLiveChannels() {
        liveJob?.cancel()
        resetLiveChannelRuntimeState()
        liveJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    live = it.live.copy(loading = true, error = null),
                )
            }
            runCatching { liveRepository.getChannels() }
                .onSuccess { channels ->
                    _state.update {
                        // 重新加载后按频道恢复上次成功播放的线路；线路数变少时回退到第 1 条。
                        val rememberedLine = channels.getOrNull(
                            it.live.channelIndex.coerceIn(0, (channels.lastIndex).coerceAtLeast(0)),
                        )?.let { channel ->
                            val savedUrl = liveLinePrefs?.getSavedLineUrl(channel.key()).orEmpty()
                            val savedIndex = liveLinePrefs?.getSavedLineIndex(channel.key()) ?: -1
                            com.tvbox.app.data.resolveRememberedLineIndex(channel.lines, savedUrl, savedIndex)
                        } ?: -1
                        val lineCount = channels.getOrNull(it.live.channelIndex)?.lines?.size ?: 0
                        // 订阅切换：尽量保持原分类名；新订阅没有该分类时回"全部"。
                        val groups = channels.map { channel -> channel.groupName }.distinct()
                        val restoreGroup = pendingLiveGroupRestore
                        pendingLiveGroupRestore = null
                        val groupIndex = if (restoreGroup != null) {
                            val idx = groups.indexOf(restoreGroup)
                            if (idx >= 0) idx + 1 else 0
                        } else {
                            it.live.groupIndex.coerceAtMost(groups.size)
                        }
                        val targetChannel = if (groupIndex == 0) {
                            it.live.channelIndex.coerceIn(0, (channels.lastIndex).coerceAtLeast(0))
                        } else {
                            channels.indexOfFirst { channel -> channel.groupName == groups[groupIndex - 1] }
                                .coerceAtLeast(0)
                        }
                        // 节目预约「一键跳频道」：频道列表就绪后按身份键定位目标频道。
                        // 只在存在待落地目标时覆盖，未命中则保持原有恢复逻辑，不影响常规进入直播。
                        val reminderKey = pendingEpgReminderChannelKey
                        pendingEpgReminderChannelKey = null
                        val reminderChannelIndex = if (reminderKey == null) {
                            -1
                        } else {
                            channels.indexOfFirst { channel ->
                                EpgReminderPolicy.channelKeyOf(channel) == reminderKey
                            }
                        }.coerceAtLeast(-1)
                        val finalChannelIndex =
                            if (reminderChannelIndex >= 0) reminderChannelIndex else targetChannel
                        val targetLine = channels.getOrNull(finalChannelIndex)
                            ?.let { channel -> it.rememberedLineIndexOf(channel) } ?: 0
                        it.copy(
                            live = it.live.copy(
                                channels = channels,
                                channelIndex = finalChannelIndex,
                                lineIndex = if (rememberedLine in 0 until lineCount && targetChannel == it.live.channelIndex && reminderChannelIndex < 0) rememberedLine else targetLine,
                                groupIndex = groupIndex,
                                loading = false,
                                notice = restoreGroup?.let { _ -> "已切换订阅" } ?: it.live.notice,
                                error = if (channels.isEmpty()) "没有可用直播频道" else null,
                            ),
                        )
                    }
                    // 源自带 EPG（M3U 头部 url-tvg 等）：用户未显式配置时自动采用，
                    // 已手工配置则以用户配置优先，不覆盖。
                    adoptBundledLiveEpg()
                    // 频道列表就绪后补拉节目单（幂等：已加载过则直接返回）。
                    loadLiveEpg()
                }
                .onFailure { error ->
                    // 加载失败时丢弃待恢复分组与预约跳频道目标，避免下一次成功加载误用旧状态。
                    pendingLiveGroupRestore = null
                    pendingEpgReminderChannelKey = null
                    _state.update {
                        it.copy(
                            live = it.live.copy(loading = false, error = error.userMessage()),
                        )
                    }
                }
        }
    }

    private fun loadPlatformLiveSites() {
        platformLiveJob?.cancel()
        platformLiveResolveJob?.cancel()
        platformLiveJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    platformLive = it.platformLive.copy(
                    loading = true,
                    loadingMore = false,
                    resolving = false,
                    error = null,
                    stream = null),
                )
            }
            runCatching { platformLiveRepository.getSites() }
                .onSuccess { sites ->
                    allPlatformLiveSites = sites
                    val blockedSiteIds = _state.value.appSettings.blockedPlatformSiteIds
                    val visibleSites = sites.filter { it.id !in blockedSiteIds }
                    _state.update {
                        if (it.platformLive.destination != PlatformLiveDestination.Sites) it else it.copy(platformLive = it.platformLive.copy(
                            sites = visibleSites,
                            allSites = sites,
                            loading = false,
                            error = if (visibleSites.isEmpty()) {
                                "所有平台直播站点均已删除，可在源管理页恢复"
                            } else {
                                null
                            }),
                        )
                    }
                    loadPlatformLiveQuickCategories(visibleSites)
                }
                .onFailure { error ->
                    val message = error.uiFailureMessageOrNull() ?: return@onFailure
                    _state.update {
                        if (it.platformLive.destination != PlatformLiveDestination.Sites) it else it.copy(platformLive = it.platformLive.copy(
                            loading = false,
                            error = message),
                        )
                    }
                }
        }
    }

    /** 后台加载常用分类所在平台的分类树，按名称匹配生成直达入口；失败静默。 */
    private fun loadPlatformLiveQuickCategories(sites: List<PlatformLiveSite>) {
        platformLiveQuickJob?.cancel()
        platformLiveQuickJob = viewModelScope.launch {
            val quick = quickCategoryTargets.mapNotNull { (siteId, categoryName) ->
                val site = sites.firstOrNull { it.id == siteId } ?: return@mapNotNull null
                // 空分类树一律视为未命中：弱网下接口可能返回可解析但无内容的响应，
                // 若把空树写入缓存，直达入口会从此永久丢失（直至重启）。
                // 已缓存的空树同样跳过并重新拉取，实现自愈；只有非空树才允许入缓存。
                val tree = quickCategoryTreeCache[siteId]
                    ?.takeIf { it.categories.isNotEmpty() }
                    ?: runCatching { platformLiveRepository.getCategoryTree(siteId) }.getOrNull()
                        ?.takeIf { it.categories.isNotEmpty() }
                        ?.also { quickCategoryTreeCache[siteId] = it }
                    ?: return@mapNotNull null
                val quick = resolvePlatformLiveQuickCategory(site, categoryName, tree)
                    ?: return@mapNotNull null
                quick
            }
            if (quick.isNotEmpty()) {
                _state.update { it.copy(platformLive = it.platformLive.copy(quickCategories = quick)) }
            }
        }
    }

    fun openPlatformLiveQuickCategory(quick: PlatformLiveQuickCategory) {
        val tree = quickCategoryTreeCache[quick.site.id]
        _state.update {
            it.copy(
                screen = TvScreen.PlatformLive,
                platformLive = it.platformLive.copy(
                destination = PlatformLiveDestination.Rooms,
                selectedSite = quick.site,
                parentCategories = tree?.parentCategories ?: emptyList(),
                selectedParentCategory = tree?.parentCategories
                    ?.firstOrNull { parent -> parent.id == quick.category.parentId },
                categories = tree?.categories ?: emptyList(),
                selectedCategory = quick.category,
                rooms = emptyList(),
                roomIndex = 0,
                roomPage = 1,
                roomPageCount = 1,
                error = null,
                stream = null),
            )
        }
        loadPlatformLiveRooms(quick.category, reset = true)
    }

    private fun loadPlatformLiveFavorites() {
        viewModelScope.launch {
            platformLiveFavoritesMutex.withLock {
                runCatching { platformLiveFavoritesRepository.getFavorites() }
                    .onSuccess { favorites ->
                        _state.update { current ->
                            if (current.platformLive.destination == PlatformLiveDestination.Favorites) {
                                current.copy(platformLive = current.platformLive.copy(favorites = favorites, rooms = favorites, favoriteError = null))
                            } else {
                                current.copy(platformLive = current.platformLive.copy(favorites = favorites, favoriteError = null))
                            }
                        }
                    }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        _state.update { it.copy(platformLive = it.platformLive.copy(favoriteError = error.userMessage())) }
                    }
            }
        }
    }

    /** 读取持久化的电视直播收藏键；仓库缺失或读取失败时保持现值（内存收藏不受影响）。 */
    private fun loadLiveFavorites() {
        val repository = liveFavoritesRepository ?: return
        viewModelScope.launch {
            liveFavoritesMutex.withLock {
                runCatching { repository.getFavoriteKeys() }
                    .onSuccess { keys -> _state.update { it.copy(live = it.live.copy(favoriteKeys = keys)) } }
            }
        }
    }

    /**
     * 采用直播源自带的 EPG 地址（M3U 头部 `url-tvg` / `x-tvg-url` / `tvg-url`）。
     *
     * 优先级：用户手工配置的 [AppSettings.epgUrl] > 内置默认节目单 > 源自带地址。
     * 即用户没配过 EPG 时直接用内置默认；源自带地址仅作为内置默认也失效时的备用。
     */
    private fun adoptBundledLiveEpg() {
        val bundled = liveRepository.bundledEpgUrl?.trim().orEmpty()
        val current = _state.value
        // 换源后旧源的自带地址必须失效：新源没有 url-tvg 时回退到"未配置"。
        if (bundled == current.live.epgBundledUrl) return
        _state.update {
            it.copy(
                live = it.live.copy(
                    epgBundledUrl = bundled,
                    epgByChannel = emptyMap(),
                    epgLoaded = false,
                    // S3-19：换源即旧 EPG 时间戳失效。
                    epgFetchedAtMs = 0L,
                    epgUsedUrl = null,
                    epgLastError = null,
                ),
            )
        }
        // 只作为"用户未配置时的回退值"，绝不写入 appSettings，避免被其它保存动作落盘，
        // 导致换源后仍残留上一份源的 EPG 地址。
        loadLiveEpg(force = true)
    }

    /** 当前实际使用的 EPG 地址：用户配置 > 内置默认 > 源自带（M3U 头部 url-tvg）。 */
    private fun effectiveEpgUrl(state: TvBoxUiState): String =
        resolveEffectiveEpgUrl(state.appSettings.epgUrl, state.live.epgBundledUrl)

    /**
     * 拉取 XMLTV 节目单全量 Map 存入状态；EPG 是增强项：
     * 未配置地址直接返回，失败静默并标记已加载，避免反复重试慢源。
     * [force] 为 true 时忽略 [LiveUiState.epgLoaded] 重新拉取（保存新地址时用）。
     */
    /** T3-21：只保留预算时间窗内开始的节目，避免低内存档仍把全天 XMLTV 装进状态。 */
    private fun trimEpgToBudget(
        programs: Map<String, List<EpgProgram>>,
        hours: Int,
        nowMs: Long,
    ): Map<String, List<EpgProgram>> {
        val windowEnd = nowMs + hours * 3_600_000L
        return programs.mapValues { (_, list) -> list.filter { it.startMs < windowEnd } }
    }

    private fun loadLiveEpg(force: Boolean = false) {
        val stateSnapshot = _state.value
        val url = effectiveEpgUrl(stateSnapshot)
        if (url.isBlank()) return
        // 与 url 同一份状态快照：候选链和发起地址不能跨状态改写，否则过期响应判定会失效。
        val candidates = epgFetchCandidates(stateSnapshot.appSettings.epgUrl, stateSnapshot.live.epgBundledUrl)
        // S3-19 stale-while-revalidate：仅 STALE（缓存超出 FRESH 窗口，默认 6 小时）时保持旧节目单继续展示
        // （UI 叠加「~」角标）并落入下方后台静默重拉；FRESH 直接复用，
        // LOADING（上次拉取失败）维持既有「不再反复重试慢源」语义。
        // force=true（改地址/换源自带 EPG）无条件重拉。
        if (!force && _state.value.live.epgLoaded) {
            val renderState = EpgCachePolicy.renderState(
                EpgData(_state.value.live.epgByChannel, _state.value.live.epgFetchedAtMs),
                System.currentTimeMillis(),
            )
            if (renderState != EpgRenderState.STALE) return
        }
        // T3-21：CRITICAL 档预算为 0 小时，直接跳过全量节目单拉取（EPG 本就是增强项）。
        val epgHours = com.tvbox.app.domain.MemoryGovernor.effectiveEpgHours(
            _state.value.appSettings.epgCacheHours,
            currentMemoryTier(),
        )
        if (epgHours <= 0) return
        // 冷启动磁盘预渲染：内存里还没有节目单时，先用磁盘缓存填充状态。
        // 磁盘时间戳原样写入 → 渲染态判为 STALE，节目名带「~」角标，下方网络重拉
        // 成功后静默替换；旧盒子开机不再空等几 MB～几十 MB 的 XMLTV 下载+解析。
        if (!_state.value.live.epgLoaded && _state.value.live.epgByChannel.isEmpty()) {
            val preseedCandidates = candidates.toList()
            val preseedTz = _state.value.appSettings.epgTimezone
            val preseedHours = epgHours
            epgPreseedJob?.cancel()
            epgPreseedJob = viewModelScope.launch(Dispatchers.IO) {
                for (candidate in preseedCandidates) {
                    ensureActive()
                    val snapshot = runCatching { epgRepository.peekDisk(candidate, preseedTz) }.getOrNull()
                        ?.takeIf { it.programs.isNotEmpty() } ?: continue
                    val bounded = trimEpgToBudget(snapshot.programs, preseedHours, System.currentTimeMillis())
                    if (bounded.isEmpty()) continue
                    epgLookupIndex(bounded)
                    _state.update { st ->
                        if (st.live.epgByChannel.isNotEmpty()) st else st.copy(
                            live = st.live.copy(
                                epgByChannel = bounded,
                                epgLoaded = true,
                                epgFetchedAtMs = snapshot.fetchedAtMs,
                                epgUsedUrl = snapshot.usedUrl,
                                epgLastError = null,
                            ),
                        )
                    }
                    break
                }
            }
        }
        epgJob = relaunch(epgJob) {
            // 取消必须透传：否则被取消的旧请求会以空节目单写回 epgLoaded=true。
            val now = System.currentTimeMillis()
            // EPG UA 作用域与 EPG 时区来自设置页（此前是死配置）。
            val epgSettings = stateSnapshot.appSettings
            val ua = com.tvbox.app.domain.UaScope.resolve("epg", epgSettings)
            // 源自带 x-tvg-url 可能已失效（如 302 到被污染的域名），逐个候选尝试，
            // 首个解析出节目的地址即为实际使用地址；全部失败才保持「暂无节目单」，
            // 并把最后一路的具体错误写进状态供 UI 展示（此前全程静默，用户无从判断失败位置）。
            var programs = emptyMap<String, List<EpgProgram>>()
            var usedUrl = url
            var lastFailureDetail: String? = null
            for (candidate in candidates) {
                programs = try {
                    epgRepository.fetch(candidate, ua, epgSettings.epgTimezone)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    lastFailureDetail = "${epgCandidateLabel(candidate)}：${error.message ?: error::class.java.simpleName}"
                    emptyMap()
                }
                if (programs.isNotEmpty()) {
                    usedUrl = candidate
                    break
                }
            }
            val failureHint = if (programs.isEmpty()) {
                val detail = lastFailureDetail ?: "所有候选地址均未解析出节目单"
                if (candidates.size > 1) {
                    "已尝试 ${candidates.size} 个地址均失败，最后错误 $detail"
                } else {
                    detail
                }
            } else {
                null
            }
            val bounded = trimEpgToBudget(programs, epgHours, now)
            // ANR 修复：在后台协程里预建 EPG 查找索引（findEpgPrograms 旧实现对全表键做
            // 正则规范化且发生在 Compose 组帧主线程，低端设备直接输入超时 ANR）。
            // 此处先建好缓存，后续主线程查找全是 HashMap 命中。
            epgLookupIndex(bounded)
            _state.update { state -> state.applyEpgResult(url, bounded, now, usedUrl = usedUrl, failureHint = failureHint) }
        }
    }

    /** EPG 失败提示用候选地址标签：只取主机名，超长兜底截断，避免整条 URL 撑爆提示行。 */
    private fun epgCandidateLabel(candidate: String): String {
        val host = runCatching { java.net.URI(candidate).host }.getOrNull()
        val label = host ?: candidate
        return if (label.length > 60) label.take(60) + "…" else label
    }

    private fun loadPlatformLiveCategories(site: PlatformLiveSite) {
        platformLiveJob?.cancel()
        platformLiveJob = viewModelScope.launch {
            _state.update {
                if (it.platformLive.selectedSite?.id != site.id) it else {
                    it.copy(platformLive = it.platformLive.copy(loading = true, error = null))
                }
            }
            runCatching { platformLiveRepository.getCategoryTree(site.id) }
                .onSuccess { tree ->
                    _state.update {
                        if (it.platformLive.selectedSite?.id != site.id) it else {
                            it.copy(platformLive = it.platformLive.copy(
                                destination = PlatformLiveDestination.ParentCategories,
                                parentCategories = tree.parentCategories,
                                selectedParentCategory = null,
                                categories = tree.categories,
                                loading = false,
                                error = if (tree.parentCategories.isEmpty()) "没有可用直播大分类" else null),
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _state.update {
                        if (it.platformLive.selectedSite?.id != site.id) it else {
                            it.copy(platformLive = it.platformLive.copy(loading = false, error = error.userMessage()))
                        }
                    }
                }
        }
    }

    private fun loadPlatformLiveRooms(category: PlatformLiveCategory, reset: Boolean) {
        val state = _state.value
        val site = state.platformLive.selectedSite ?: return
        val page = if (reset) 1 else state.platformLive.roomPage + 1
        platformLiveJob?.cancel()
        platformLiveJob = viewModelScope.launch {
            _state.update {
                if (it.platformLive.selectedCategory?.id != category.id) it else {
                    if (reset) {
                        it.copy(platformLive = it.platformLive.copy(
                            loading = true, loadingMore = false, loadingMoreError = null, error = null))
                    } else {
                        it.copy(platformLive = it.platformLive.copy(
                            loadingMore = true, loadingMoreError = null, error = null))
                    }
                }
            }
            runCatching { platformLiveRepository.getRooms(site.id, category.id, page) }
                .onSuccess { result ->
                    if (reset) platformLivePendingNextRoom = false
                    val pendingNextRequest = !reset && platformLivePendingNextRoom
                    var advanceAfterLoad = false
                    _state.update {
                        if (it.platformLive.selectedCategory?.id != category.id) it else {
                            val oldRooms = it.platformLive.rooms
                            val rooms = if (reset) {
                                result.rooms
                            } else {
                                (oldRooms + result.rooms).distinctBy { room -> room.id }
                            }
                            val canAdvance = pendingNextRequest &&
                                it.platformLive.destination == PlatformLiveDestination.Player &&
                                result.rooms.isNotEmpty() && rooms.size > oldRooms.size
                            if (canAdvance) advanceAfterLoad = true
                            it.copy(platformLive = it.platformLive.copy(
                                rooms = rooms,
                                roomIndex = if (canAdvance) oldRooms.size else it.platformLive.roomIndex,
                                // 空页不推进页码：否则自动加载会连续把剩余页全部请求一遍。
                                // 用「本次请求的页码」而不是服务端返回值，避免异常 page 造成跳页/重复请求。
                                roomPage = if (result.rooms.isEmpty() && !reset) it.platformLive.roomPage else page,
                                roomPageCount = result.pageCount,
                                loading = false,
                                loadingMore = false,
                                loadingMoreError = null,
                                notice = if (pendingNextRequest && result.rooms.isEmpty()) {
                                    "没有更多房间了"
                                } else {
                                    it.platformLive.notice
                                },
                                error = if (rooms.isEmpty()) "这个分类暂时没有正在直播的房间" else null),
                            )
                        }
                    }
                    if (pendingNextRequest && !advanceAfterLoad) platformLivePendingNextRoom = false
                    if (advanceAfterLoad) {
                        platformLivePendingNextRoom = false
                        resolvePlatformLiveRoom()
                    }
                }
                .onFailure { error ->
                    // 切分类/返回时旧请求被取消，不能被当成失败写进错误态。
                    if (error is CancellationException) throw error
                    val pendingNextFailed = !reset && platformLivePendingNextRoom
                    if (reset || pendingNextFailed) platformLivePendingNextRoom = false
                    _state.update {
                        if (it.platformLive.selectedCategory?.id != category.id) it else {
                            it.copy(platformLive = if (reset) {
                                // 首屏加载失败：整页错误态 + 重试。
                                it.platformLive.copy(
                                    loading = false,
                                    loadingMore = false,
                                    loadingMoreError = null,
                                    error = error.userMessage(),
                                )
                            } else {
                                // 分页失败：已加载的房间保持展示，只在列表底部提示并提供重试，
                                // 页码不推进，重试仍从同一页继续。
                                it.platformLive.copy(
                                    loadingMore = false,
                                    loadingMoreError = error.userMessage(),
                                    notice = if (pendingNextFailed) "加载更多房间失败，请重试" else it.platformLive.notice,
                                )
                            })
                        }
                    }
                }
        }
    }

    private fun resolvePlatformLiveRoom(
        forceRefresh: Boolean = false,
        candidateIndex: Int = 0,
        isRecovery: Boolean = false,
    ) {
        val state = _state.value
        val room = state.platformLive.rooms.getOrNull(state.platformLive.roomIndex) ?: return
        val siteId = state.platformLive.selectedSite?.id
        if (!isRecovery) {
            // 用户主动换房间/手动重连：清空恢复熔断窗口与重连计数。
            platformLiveRecoveryInProgress = false
            platformLiveSameLineRetries = 0
            platformLiveRecoveryWindowAttempts = 0
            platformLiveRecoveryWindowStartMs = 0L
            // 换房/手动重连后丢帧样本与新房间无关，重置降档看门狗计数。
            huyaHighDropStreak = 0
        }
        platformLiveResolveJob?.cancel()
        platformLiveResolveJob = viewModelScope.launch {
            _state.update {
                if (it.platformLive.destination != PlatformLiveDestination.Player ||
                    it.platformLive.selectedSite?.id != siteId ||
                    it.platformLive.rooms.getOrNull(it.platformLive.roomIndex)?.id != room.id
                ) {
                    it
                } else {
                    it.copy(platformLive = it.platformLive.copy(resolving = true, error = null, stream = null))
                }
            }
            runCatching { platformLiveRepository.resolve(room, forceRefresh) }
                .onSuccess { resolved ->
                    // 纯 Kotlin 官方解析直连；不再插入第三方代理候选。
                    val stream = resolved
                    _state.update {
                        if (it.platformLive.destination != PlatformLiveDestination.Player ||
                            it.platformLive.selectedSite?.id != siteId ||
                            it.platformLive.rooms.getOrNull(it.platformLive.roomIndex)?.id != room.id
                        ) {
                            it
                        } else {
                            it.copy(platformLive = it.platformLive.copy(
                                resolving = false,
                                error = null,
                                stream = stream.withActiveCandidate(candidateIndex)),
                            )
                        }
                    }
                    platformLiveRecoveryInProgress = false
                }
                .onFailure { error ->
                    val message = error.uiFailureMessageOrNull() ?: return@onFailure
                    _state.update {
                        if (it.platformLive.destination != PlatformLiveDestination.Player ||
                            it.platformLive.selectedSite?.id != siteId ||
                            it.platformLive.rooms.getOrNull(it.platformLive.roomIndex)?.id != room.id
                        ) {
                            it
                        } else {
                            it.copy(platformLive = it.platformLive.copy(
                                resolving = false,
                                stream = null,
                                error = message),
                            )
                        }
                    }
                    platformLiveRecoveryInProgress = false
                }
        }
    }

    private fun resolveHistoryPosition(movie: Movie, item: WatchHistoryItem): Pair<Int, Int> =
        com.tvbox.app.domain.resolveHistoryPosition(movie, item)

    private fun resolveBestPlaybackSelection(
        state: TvBoxUiState,
        movie: Movie,
        requestedSourceIndex: Int,
        episodeIndex: Int,
    ): com.tvbox.app.domain.PlaybackAgentSourceSelection {
        val safeRequestedSourceIndex = requestedSourceIndex.coerceIn(
            0,
            movie.playSources.lastIndex.coerceAtLeast(0),
        )
        val fallback = com.tvbox.app.domain.PlaybackAgentSourceSelection(
            sourceIndex = safeRequestedSourceIndex,
            sourceName = movie.playSources.getOrNull(safeRequestedSourceIndex)?.name,
            requestedSourceIndex = safeRequestedSourceIndex,
            episodeIndex = episodeIndex,
        )
        if (!state.appSettings.playbackAgentAutoSwitchEnabled) return fallback
        return playbackAgent.selectBestSource(
            movie = movie,
            requestedSourceIndex = safeRequestedSourceIndex,
            episodeIndex = episodeIndex,
            healthSnapshot = state.playbackHealth,
        ) ?: fallback
    }

    override fun onCleared() {
        // 平台直播桥接线程池是 GC root，不随 ViewModel 释放；Activity 重建后
        // 会累积 "platform-live-bridge" 线程。这里统一收口。
        (platformLiveRepository as? AutoCloseable)?.let { runCatching { it.close() } }
        remoteManageServer?.stop()
        remoteManageServer = null
        super.onCleared()
    }
}

private fun TvBoxUiState.childCategoryIdsForSelectedParent(): List<Int> {
    val parentId = selectedParentCategoryId ?: return emptyList()
    return categories
        .filter { it.parentId == parentId }
        .map { it.id }
}

private fun TvBoxUiState.isDefaultAllCategorySelection(): Boolean {
    return selectedParentCategoryId == null && selectedCategoryId == null
}

/** 当前源是否为 jar/JS 爬虫站点：伪 URL 形态的源不能接收 MacCMS 的「全部」type_id。 */
private fun TvBoxUiState.selectedApiLineIsSpider(): Boolean =
    selectedApiLine?.baseUrls?.any { it.startsWith("tvbox-spider://", ignoreCase = true) } == true

/** 首页自动落分类时跳过的账号态/聚合分类（未登录时内容随机，不适合做默认页）。 */
private val AUTO_CATEGORY_SKIP_NAMES = setOf("推荐", "观看历史", "观看记录", "历史", "最近观看")

/**
 * 首页默认「全部」拿不到影片时，选一个分类去拉内容：
 * 优先顶级分类里第一个非账号态分类（如 B 站的「热门」），都没有时退回第一个。
 */
internal fun pickAutoCategoryId(categories: List<com.tvbox.app.domain.Category>): Int? {
    val leaves = categories.filter { it.parentId <= 0 }.ifEmpty { categories }
    return (leaves.firstOrNull { it.name.trim() !in AUTO_CATEGORY_SKIP_NAMES } ?: leaves.firstOrNull())?.id
}

private fun TvBoxUiState.playbackHealthKeyOrNull(): String? {
    val movie = detailMovie ?: return null
    val source = movie.playSources.getOrNull(playerSourceIndex) ?: return null
    if (source.episodes.getOrNull(playerEpisodeIndex)?.url.isNullOrBlank()) return null
    return playbackHealthKey(
        movieId = movie.id,
        episodeIndex = playerEpisodeIndex,
        source = source,
    )
}

private fun normalizeMacCmsApiUrl(rawUrl: String): String? =
    com.tvbox.app.domain.normalizeMacCmsApiUrl(rawUrl)

private fun customVideoApiLineId(baseUrl: String): String =
    com.tvbox.app.domain.customVideoApiLineId(baseUrl)

private const val DEFAULT_ALL_CATEGORY_TYPE_ID = 13
// 首页触底加载失败后，同一页自动重试的冷却时间，避免持续失败时每 800ms 重发请求。
private const val HOME_LOAD_MORE_RETRY_COOLDOWN_MS = 30_000L
// 电视直播：缓冲/卡死类失败在同一线路上原地重连达到该次数后，才切下一条线路。
private const val LIVE_STALL_RETRY_BEFORE_SWITCH = 2
// 平台直播恢复熔断：该时间窗内最多自动恢复次数（虎牙 FLV 约 125s 关流一次，正常播放不该触顶）。
private const val PLATFORM_LIVE_RECOVERY_WINDOW_MS = 120_000L
private const val PLATFORM_LIVE_RECOVERY_MAX_ATTEMPTS = 6
// 平台直播：同一条候选线路原地重连（重新解析地址）的最大次数（仅 Ended / 单候选 Stall 会用到），
// 超过后换 CDN；从 2 降为 1，缩短失败线路的等待时间。
private const val PLATFORM_LIVE_SAME_LINE_RETRY_MAX = 1

/** READY 后持续稳定多久才把「同线路重连计数」清零（防止 READY 秒断的死循环）。 */
private const val PLATFORM_LIVE_STABLE_RESET_MS = 15_000L
private const val VM_LIVE_LOG_TAG = "TVBoxLiveVM"

/** 详情加载诊断日志：只输出影片 id 与异常类型，不输出任何源地址。 */
private const val DETAIL_LOG_TAG = "TVBoxDetail"
private const val HISTORY_UPDATE_MAX_ITEMS = 12
private const val HISTORY_UPDATE_PARALLELISM = 2
private const val HISTORY_UPDATE_ITEM_COOLDOWN_MS = 30 * 60 * 1000L
private const val HISTORY_UPDATE_GLOBAL_COOLDOWN_MS = 10 * 60 * 1000L
private const val HISTORY_UPDATE_TIMEOUT_MS = 12_000L
/** 整批历史更新检查的总兜底预算：即使多条历史、源全挂也不让 spinner 拖过该时长。 */
private const val HISTORY_UPDATE_BATCH_TIMEOUT_MS = 15_000L

/**
 * 搜索防抖窗口（S5-27）：TV 遥控输入是逐字符的，280ms 刚好不吃手感。
 * 用户快速输入时只保留最后一个字符序列的搜索，避免逐字符发出三个并发请求。
 */
private const val SEARCH_DEBOUNCE_MS = 280L

/**
 * 「相关搜索」联想的防抖窗口：比搜索防抖更长，输入过程中不抢网络与主线程预算。
 */
private const val SEARCH_SUGGEST_DEBOUNCE_MS = 450L

/**
 * 搜索页「相关内容」推荐条数：一行横向卡片刚好铺满 TV 宽屏，手机端两行内可见。
 */
private const val SEARCH_RELATED_CONTENT_LIMIT = 12

/**
 * 一次搜索触发请求：query 为已 trim 的关键词，immediate 为 true 表示用户显式提交
 * （回车/搜索按钮/热词点击），应跳过防抖立即执行；false 表示输入过程中的自动搜索。
 */
private data class SearchRequest(
    val query: String,
    val immediate: Boolean,
)

private class DefaultAppUpdateRepositoryPlaceholder : AppUpdateRepository {
    override suspend fun checkForUpdate(
        currentVersionCode: Long,
        updateChannel: com.tvbox.app.domain.UpdateChannel,
    ): AppUpdate? = null
    override suspend fun downloadUpdate(update: AppUpdate, onProgress: (Int) -> Unit): java.io.File {
        error("AppUpdateRepository is not configured")
    }
}

private class DefaultAppSettingsRepositoryPlaceholder : AppSettingsRepository {
    override suspend fun getSettings(): AppSettings = AppSettings()
    override suspend fun saveSettings(settings: AppSettings): AppSettings = settings
}

private class DefaultPlaybackHealthRepositoryPlaceholder : PlaybackHealthRepository {
    override suspend fun getSnapshot(): PlaybackHealthSnapshot = PlaybackHealthSnapshot()
    override suspend fun recordIssue(
        key: String,
        issueType: PlaybackIssueType,
        nowMs: Long,
    ): PlaybackHealthSnapshot = PlaybackHealthSnapshot()

    override suspend fun recordSuccess(key: String, nowMs: Long): PlaybackHealthSnapshot = PlaybackHealthSnapshot()

    /** T1-04：占位实现，不做持久化。 */
    override suspend fun recordSuccessWithConfidence(
        key: String,
        latencyMs: Long,
        durationConfidence: com.tvbox.app.domain.DurationConfidence,
        nowMs: Long,
    ): PlaybackHealthSnapshot = PlaybackHealthSnapshot()

    override suspend fun clear(): PlaybackHealthSnapshot = PlaybackHealthSnapshot()
}

/**
 * 订阅同步/导入返回文案是否代表失败。
 *
 * `importSourceConfigInternal` 的失败文案不止「导入失败：」一种：解码失败、JSON/配置解析失败、
 * 直播文本误当订阅地址等都会返回各自前缀；只看「导入失败：」会把失败同步误标成健康。
 */
internal fun isImportFailureMessage(message: String): Boolean {
    val text = message.trim()
    return text.startsWith("导入失败：") ||
        text.startsWith("订阅解码失败：") ||
        text.startsWith("配置解析失败") ||
        text.startsWith("JSON 解析失败") ||
        text.startsWith("配置格式不合法") ||
        text.startsWith("配置内容为空") ||
        text.startsWith("配置缺少") ||
        text.startsWith("webtv 配置解析失败") ||
        text.startsWith("请粘贴配置内容") ||
        text.startsWith("正在导入上一份配置") ||
        text.startsWith("识别为 ")
}
