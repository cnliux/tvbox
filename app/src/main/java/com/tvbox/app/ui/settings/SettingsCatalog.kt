package com.tvbox.app.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.DecoderStrategy
import com.tvbox.app.domain.FastSeekSetting
import com.tvbox.app.domain.HistoryPolicy
import com.tvbox.app.domain.QuantitySetting
import com.tvbox.app.domain.ThemeAccent
import com.tvbox.app.domain.UpdateChannel

/**
 * 设置中心统一分类定义（手机端主页列表 / 分区详情、电视端左侧导航 / 概览页共用）。
 *
 * 两端不再各自维护一份分类枚举与字符串，改一处两端同步生效；
 * [Overview] 是电视端「概览」页与手机端主页顶部的共同入口，不计入自定义项统计。
 */
internal enum class SettingsCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    Overview("概览", "运行状态与快捷入口", Icons.Filled.Home),
    General("通用与外观", "设备·主题·更新策略", Icons.Filled.Settings),
    Playback("播放与画面", "倍速·解码·跳过片头·音频", Icons.Filled.PlayArrow),
    Controls("手势与控制", "手势·播放器按钮·键位", Icons.Filled.Build),
    Search("搜索与 AI", "联想·热词·AI 找片", Icons.Filled.Search),
    Sources("数据源与网络", "账号登录·订阅·UA·解析", Icons.AutoMirrored.Filled.List),
    Live("直播", "EPG·选台·清晰度·代理", Icons.Filled.Star),
    Data("历史与数据", "观看记录·存储·备份·家庭", Icons.Filled.Delete),
    About("关于", "版本·协议·开源许可", Icons.Filled.Info),
}

/** 分类渐变起止色（来自 [SettingCategoryPalette]，以枚举序号对应）。 */
internal val SettingsCategory.gradientStart: Color
    get() = SettingCategoryPalette.gradientStart(ordinal)

internal val SettingsCategory.gradientEnd: Color
    get() = SettingCategoryPalette.gradientEnd(ordinal)

/** 设置页包含的所有可进入分类（不含「概览」，供列表/导航渲染）。 */
internal val settingsNavigableCategories: List<SettingsCategory>
    get() = SettingsCategory.entries.filter { it != SettingsCategory.Overview }

/** 所有分类偏离默认值的总项数（概览不计）。 */
internal fun settingsDeviationCount(settings: AppSettings): Int =
    SettingsCategory.entries.sumOf { settingsCategoryDeviationCount(it, settings) }

/** 单个分类内偏离默认值的设置项数量，用于主页/导航上的提示胶囊。 */
internal fun settingsCategoryDeviationCount(category: SettingsCategory, settings: AppSettings): Int {
    val d = AppSettings()
    return when (category) {
        SettingsCategory.Overview -> 0
        SettingsCategory.General -> listOf(
            settings.deviceMode != d.deviceMode,
            settings.themeAccent != d.themeAccent,
            settings.fontScale != d.fontScale,
            settings.updateChannel != d.updateChannel,
            settings.checkUpdatesOnStartup != d.checkUpdatesOnStartup,
            settings.crashLogLocalOnly != d.crashLogLocalOnly,
            settings.tvDlnaRendererEnabled != d.tvDlnaRendererEnabled,
        ).count { it }

        SettingsCategory.Playback -> listOf(
            settings.playerSpeed != d.playerSpeed,
            settings.playerBrightness != d.playerBrightness,
            settings.autoNextEpisodeEnabled != d.autoNextEpisodeEnabled,
            settings.autoNextCountdownSeconds != d.autoNextCountdownSeconds,
            settings.introSkipSeconds != d.introSkipSeconds,
            settings.outroSkipSeconds != d.outroSkipSeconds,
            settings.episodeSortReverse != d.episodeSortReverse,
            settings.decoderStrategy != d.decoderStrategy,
            settings.decoderDeviceWhitelist != d.decoderDeviceWhitelist,
            settings.fastSeekStepSeconds != d.fastSeekStepSeconds,
            settings.playbackAgentAutoSwitchEnabled != d.playbackAgentAutoSwitchEnabled,
            settings.videoScaleMode != d.videoScaleMode,
            settings.firstPacketTimeoutMs != d.firstPacketTimeoutMs,
            settings.reconnectAttempts != d.reconnectAttempts,
            settings.bufferTargetMs != d.bufferTargetMs,
            settings.backgroundPlaybackMode != d.backgroundPlaybackMode,
            settings.audioOutputMode != d.audioOutputMode,
            settings.playerLogEnabled != d.playerLogEnabled,
        ).count { it }

        SettingsCategory.Controls -> listOf(
            settings.playerGesturesEnabled != d.playerGesturesEnabled,
            settings.gestureLeftBrightnessEnabled != d.gestureLeftBrightnessEnabled,
            settings.gestureRightVolumeEnabled != d.gestureRightVolumeEnabled,
            settings.gestureHorizontalSeekEnabled != d.gestureHorizontalSeekEnabled,
            settings.gestureDoubleTapSideEnabled != d.gestureDoubleTapSideEnabled,
            settings.gestureDoubleTapCenterEnabled != d.gestureDoubleTapCenterEnabled,
            settings.gestureLongPressSpeedEnabled != d.gestureLongPressSpeedEnabled,
            settings.gesturePinchZoomEnabled != d.gesturePinchZoomEnabled,
            settings.gestureTopSwipeBackEnabled != d.gestureTopSwipeBackEnabled,
            settings.gestureSensitivity != d.gestureSensitivity,
            settings.gestureEdgeGuardEnabled != d.gestureEdgeGuardEnabled,
            settings.gestureLockEnabled != d.gestureLockEnabled,
            settings.playerHiddenControls != d.playerHiddenControls,
            settings.playerHiddenControlsBySurface != d.playerHiddenControlsBySurface,
            settings.remoteKeyBindings != d.remoteKeyBindings,
            settings.liveRemoteDirectionMapping != d.liveRemoteDirectionMapping,
        ).count { it }

        SettingsCategory.Search -> listOf(
            settings.aiSearchEnabled != d.aiSearchEnabled,
            settings.voiceSearchEnabled != d.voiceSearchEnabled,
            settings.aiTextRedactionEnabled != d.aiTextRedactionEnabled,
            settings.aiOnlyTitleYearEnabled != d.aiOnlyTitleYearEnabled,
            settings.aiMissBehavior != d.aiMissBehavior,
            settings.aiResultCacheMinutes != d.aiResultCacheMinutes,
            settings.hotWordCount != d.hotWordCount,
            settings.searchSuggestionCount != d.searchSuggestionCount,
            settings.doubanHotPageSize != d.doubanHotPageSize,
            settings.doubanHotFallbackLines != d.doubanHotFallbackLines,
            settings.searchHistoryTtlDays != d.searchHistoryTtlDays,
        ).count { it }

        SettingsCategory.Sources -> listOf(
            settings.sourceCircuitBreakerEnabled != d.sourceCircuitBreakerEnabled,
            settings.sourceHealthCheckEnabled != d.sourceHealthCheckEnabled,
            settings.autoRefreshSourcesEnabled != d.autoRefreshSourcesEnabled,
            settings.customUserAgent != d.customUserAgent,
            settings.musicPosterApi != d.musicPosterApi,
            settings.perSourceTimeoutMs != d.perSourceTimeoutMs,
            settings.maxParallelSourceRequests != d.maxParallelSourceRequests,
            settings.uaScopeMode != d.uaScopeMode,
            settings.uaForApi != d.uaForApi,
            settings.uaForSpider != d.uaForSpider,
            settings.uaForLive != d.uaForLive,
            settings.uaForEpg != d.uaForEpg,
            settings.uaForPlayback != d.uaForPlayback,
            settings.uaForWebView != d.uaForWebView,
            settings.uaExportRedacted != d.uaExportRedacted,
            settings.dohMode != d.dohMode,
        ).count { it }

        SettingsCategory.Live -> listOf(
            settings.epgCardRows != d.epgCardRows,
            settings.epgCacheHours != d.epgCacheHours,
            settings.epgTimezone != d.epgTimezone,
            settings.epgUrl != d.epgUrl,
            settings.epgOutOfRangePolicy != d.epgOutOfRangePolicy,
            settings.platformDefaultQuality != d.platformDefaultQuality,
            settings.flvProxyMode != d.flvProxyMode,
            settings.liveInfoBannerDurationMs != d.liveInfoBannerDurationMs,
            settings.liveNumberMatchRows != d.liveNumberMatchRows,
            settings.liveNumberSearchLimit != d.liveNumberSearchLimit,
            settings.liveNumberAutoCommitMs != d.liveNumberAutoCommitMs,
            settings.relatedChannelCount != d.relatedChannelCount,
            settings.lanResolverEnabled != d.lanResolverEnabled,
            settings.lanResolverConfirmed != d.lanResolverConfirmed,
        ).count { it }

        SettingsCategory.Data -> listOf(
            settings.updateExportBeforeInstall != d.updateExportBeforeInstall,
            settings.updateRollbackHours != d.updateRollbackHours,
            settings.updateStrongReminderOnly != d.updateStrongReminderOnly,
            settings.historyPolicy != d.historyPolicy,
            settings.watchHistoryTtlDays != d.watchHistoryTtlDays,
            settings.historyPrivacyMode != d.historyPrivacyMode,
            settings.historyMaxItems != d.historyMaxItems,
            settings.continueWatchingMaxItems != d.continueWatchingMaxItems,
            settings.homeContinueWatchingEnabled != d.homeContinueWatchingEnabled,
            settings.historyLayout != d.historyLayout,
            settings.historyCoverBadgeEnabled != d.historyCoverBadgeEnabled,
            settings.guestModeActive != d.guestModeActive,
            settings.kidsLockPinHash != d.kidsLockPinHash,
            settings.parentalLockEnabled != d.parentalLockEnabled,
            settings.screenTimeLimitMinutes != d.screenTimeLimitMinutes,
            settings.drivingMode != d.drivingMode,
        ).count { it }

        SettingsCategory.About -> 0
    }
}

/** 设置搜索条目：主页搜索框按标题/关键词过滤，点击跳到对应分类。 */
internal data class SettingSearchEntry(
    val category: SettingsCategory,
    val title: String,
    val keywords: String = "",
)

/** 设置搜索索引：覆盖所有可调设置项，关键词支持中英文与常见别名。 */
internal val settingsSearchIndex: List<SettingSearchEntry> = buildList {
    fun add(category: SettingsCategory, title: String, keywords: String = "") {
        add(SettingSearchEntry(category, title, keywords))
    }
    // 快捷入口：映射到实际承载这些操作的分类，避免手机端打开「概览」空白页。
    add(SettingsCategory.Sources, "哔哩哔哩登录", "bilibili 扫码 cookie 账号 会员")
    add(SettingsCategory.Sources, "网盘登录", "阿里云盘 夸克 aliyun quark 扫码")
    add(SettingsCategory.Data, "清理存储", "缓存 临时文件 旧版 jar 日志")
    add(SettingsCategory.About, "检查更新", "升级 版本 更新 ota")
    add(SettingsCategory.About, "导出崩溃日志", "诊断 日志 crash log")

    // 通用与外观
    add(SettingsCategory.General, "设备模式", "电视 手机 自动识别 device")
    add(SettingsCategory.General, "主题颜色", "主题 强调色 配色 theme")
    add(SettingsCategory.General, "字体缩放", "字号 大小 font")
    add(SettingsCategory.General, "更新渠道", "正式版 尝鲜版 测试版 stable beta")
    add(SettingsCategory.General, "启动时检查更新", "自动检查更新 startup")
    add(SettingsCategory.General, "DLNA 接收端", "投屏 接收 dlna upnp")
    add(SettingsCategory.General, "崩溃日志只存本地", "隐私 上报 crash")

    // 播放与画面
    add(SettingsCategory.Playback, "默认倍速", "播放速度 倍速 speed")
    add(SettingsCategory.Playback, "快进步长", "快进 快退 步长 seek")
    add(SettingsCategory.Playback, "自动下一集", "连播 自动播放 下一集")
    add(SettingsCategory.Playback, "续播倒计时", "倒计时 自动切集")
    add(SettingsCategory.Playback, "跳过片头", "片头 跳过 intro")
    add(SettingsCategory.Playback, "跳过片尾", "片尾 跳过 outro")
    add(SettingsCategory.Playback, "剧集倒序", "排序 倒序 剧集 episode")
    add(SettingsCategory.Playback, "解码策略", "硬解 软解 解码器 decoder")
    add(SettingsCategory.Playback, "硬解设备白名单", "机型 白名单 decoder whitelist")
    add(SettingsCategory.Playback, "缓冲目标", "缓冲 秒数 buffer")
    add(SettingsCategory.Playback, "首包超时", "首帧 超时 timeout")
    add(SettingsCategory.Playback, "断线重连", "重试 重连 reconnect")
    add(SettingsCategory.Playback, "播放管家自动换线", "换线 自动切换 卡顿")
    add(SettingsCategory.Playback, "播放器详细日志", "日志 调试 player log")
    add(SettingsCategory.Playback, "画面比例", "比例 填充 裁剪 缩放 scale")
    add(SettingsCategory.Playback, "画面亮度", "亮度 屏幕 brightness")
    add(SettingsCategory.Playback, "音频输出", "立体声 直通 音频 audio")
    add(SettingsCategory.Playback, "后台行为", "后台 续播 画中画 退到后台 pip")
    add(SettingsCategory.Playback, "定时关闭", "定时 睡眠 退出 sleep")
    add(SettingsCategory.Playback, "定时熄屏授权", "熄屏 设备管理员 sleep")

    // 手势与控制
    add(SettingsCategory.Controls, "播放手势", "手势 滑动 亮度 音量 进度")
    add(SettingsCategory.Controls, "手势灵敏度", "灵敏度 手势")
    add(SettingsCategory.Controls, "误触保护", "误触 边缘 手势")
    add(SettingsCategory.Controls, "手势锁", "锁定 手势")
    add(SettingsCategory.Controls, "播放器按钮", "底栏 按钮 显示 隐藏 controls")
    add(SettingsCategory.Controls, "恢复默认按钮", "重置 按钮")
    add(SettingsCategory.Controls, "远程管理", "遥控 网页 浏览器 remote")
    add(SettingsCategory.Controls, "遥控器快捷键", "快捷键 遥控器 按键")
    add(SettingsCategory.Controls, "自定义键位绑定", "键位 映射 遥控 key")
    add(SettingsCategory.Controls, "遥控器预设与迁移", "预设 导入 导出 remote")
    add(SettingsCategory.Controls, "直播遥控方向键", "直播 换台 方向键 遥控")

    // 搜索与 AI
    add(SettingsCategory.Search, "AI 找片", "ai 智能 搜索 描述")
    add(SettingsCategory.Search, "语音找片", "语音 识别 voice")
    add(SettingsCategory.Search, "未命中行为", "AI 未命中 回退")
    add(SettingsCategory.Search, "文本脱敏上传", "隐私 脱敏 ai")
    add(SettingsCategory.Search, "只传片名/年份", "隐私 片名 年份 ai")
    add(SettingsCategory.Search, "结果缓存", "AI 缓存 时长")
    add(SettingsCategory.Search, "搜索热词条数", "热词 热门 数量 hot word")
    add(SettingsCategory.Search, "拼音联想条数", "联想 拼音 首字母 建议 suggestion")
    add(SettingsCategory.Search, "豆瓣热播每页条数", "豆瓣 热播 分页 douban")
    add(SettingsCategory.Search, "豆瓣回退源数", "豆瓣 回退 备用源")
    add(SettingsCategory.Search, "搜索历史保留", "搜索记录 保留 天数 清理")

    // 数据源与网络
    add(SettingsCategory.Sources, "账号登录", "哔哩哔哩 b站 网盘 登录 cookie")
    add(SettingsCategory.Sources, "订阅仓库", "订阅 多订阅 合并 切换 同步")
    add(SettingsCategory.Sources, "解析接口", "parse 解析 json 兜底")
    add(SettingsCategory.Sources, "源管理", "视频源 直播源 iptv m3u 平台直播")
    add(SettingsCategory.Sources, "自定义 User-Agent", "ua user agent 请求头")
    add(SettingsCategory.Sources, "音乐封面 API", "音乐 封面 背景音乐")
    add(SettingsCategory.Sources, "源探测超时", "超时 探测 timeout")
    add(SettingsCategory.Sources, "多源并发数", "并发 线程 数量 parallel")
    add(SettingsCategory.Sources, "源失败熔断", "熔断 失败 休眠 circuit")
    add(SettingsCategory.Sources, "视频源健康管理", "体检 健康 测速")
    add(SettingsCategory.Sources, "自动刷新订阅源", "启动 刷新 订阅 auto refresh")
    add(SettingsCategory.Sources, "UA 作用域", "ua 统一 分工 scope")
    add(SettingsCategory.Sources, "导出 UA 脱敏", "ua 脱敏 导出")
    add(SettingsCategory.Live, "局域网解析服务", "局域网 解析 服务 lan 代理")
    add(SettingsCategory.Sources, "网络诊断", "诊断 doh hosts proxy 代理 网络 生效")

    // 直播
    add(SettingsCategory.Live, "EPG 节目单", "节目单 节目指南 epg")
    add(SettingsCategory.Live, "EPG 缓存时长", "节目单 缓存 epg")
    add(SettingsCategory.Live, "EPG 时区", "时区 节目单 epg")
    add(SettingsCategory.Live, "EPG 地址", "节目单 地址 url epg")
    add(SettingsCategory.Live, "节目单越界处理", "节目单 越界 epg")
    add(SettingsCategory.Live, "EPG 节目条数", "节目单 行数 epg")
    add(SettingsCategory.Live, "平台直播默认清晰度", "清晰度 画质 原画 直播 quality")
    add(SettingsCategory.Live, "FLV 连续播放代理", "代理 flv 直播 proxy")
    add(SettingsCategory.Live, "直播切台横幅时长", "横幅 切台 频道名 banner")
    add(SettingsCategory.Live, "数字选台候选行数", "数字选台 频道 行数")
    add(SettingsCategory.Live, "数字选台匹配上限", "数字选台 频道 上限")
    add(SettingsCategory.Live, "数字选台超时", "数字选台 自动提交 超时")
    add(SettingsCategory.Live, "相关频道数量", "相关频道 数量")
    add(SettingsCategory.Live, "少儿锁", "家长锁 儿童锁 pin")

    // 历史与数据
    add(SettingsCategory.Data, "观看历史", "清空 历史记录 history")
    add(SettingsCategory.Data, "存储清理", "缓存 临时文件 清理 storage")
    add(SettingsCategory.Data, "历史记录策略", "历史 完整 仅片名 关闭")
    add(SettingsCategory.Data, "历史隐私模式", "隐私 历史 不记录")
    add(SettingsCategory.Data, "历史保留条数", "历史 数量 上限")
    add(SettingsCategory.Data, "继续观看条数", "继续观看 首页 数量")
    add(SettingsCategory.Data, "首页继续观看", "首页 继续观看 入口")
    add(SettingsCategory.Data, "历史布局", "历史 卡片 紧凑 网格 布局")
    add(SettingsCategory.Data, "封面更新角标", "历史 更新 角标 封面")
    add(SettingsCategory.Data, "访客模式", "游客模式 隐身 不记录 重启失效")
    add(SettingsCategory.Data, "使用时长就寝锁", "就寝 使用时长 限制 家庭")
    add(SettingsCategory.Data, "车载模式", "车载 驾驶 简化 家庭")
    add(SettingsCategory.Data, "节目提醒", "预约 提醒 开播 epg")
    add(SettingsCategory.Data, "更新前自动导出设置", "备份 设置 导出 更新")
    add(SettingsCategory.Data, "回滚包保留", "回滚 旧版本 保留")
    add(SettingsCategory.Data, "强提醒仅安全/播放阻断级", "更新提醒 强提醒")
    add(SettingsCategory.Data, "清空线路统计", "线路 统计 健康度 清空")
    add(SettingsCategory.Data, "重置全部偏好", "恢复出厂 重置 reset")

    // 关于
    add(SettingsCategory.About, "应用名称", "版本 信息")
    add(SettingsCategory.About, "开源协议", "gplv3 许可 license")
    add(SettingsCategory.About, "开源许可", "第三方 依赖 许可证 oss")
    add(SettingsCategory.About, "隐私政策", "隐私 privacy")
    add(SettingsCategory.About, "下载线路状态", "下载 cdn 线路 状态")
    add(SettingsCategory.About, "启动耗时", "启动 耗时 性能 启动时间")
}

/** 按关键词过滤设置索引：多个关键词按空格分词后取交集，忽略大小写。 */
internal fun searchSettingsIndex(query: String): List<SettingSearchEntry> {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return emptyList()
    return settingsSearchIndex.filter { entry ->
        val hay = "${entry.title} ${entry.keywords} ${entry.category.title}".lowercase()
        tokens.all { it in hay }
    }
}
