package com.tvbox.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * 网页遥控桥：播放页把当前活跃的 [PlaybackHost] 与其写控制函数登记到这里，
 * 让 ViewModel 层的 /remote 状态查询与 seek/倍速/循环指令能穿透 UI 层操作真正的 ExoPlayer。
 *
 * 设计：
 * - 状态只读（标题/副标题/海报/倍速/位置/时长）从 [host]（每 250ms 刷新）读取，网页不用自轮询播放器。
 * - 写操作通过 [RemoteControl] 转发到持有真实 player 的那一个页面；每个播放页在组合时登记，
 *   组合销毁时注销自己。多页同时存活时只保留最新登记的“活跃”宿主。
 * - 位置/时长等高频字段不入 Compose State，全部为普通字段，避免网页遥控启动轮询让 UI 层无谓重组。
 */
internal object RemotePlaybackRegistry {

    /** 活跃播放宿主：用于读位置/时长/播放意图（可空 = 当前无播放页）。 */
    @Volatile
    var host: PlaybackHost? = null
        private set

    /** 活跃播放页的写控制；与 [host] 同步登记/注销。 */
    @Volatile
    var control: RemoteControl? = null
        private set

    /** 当前播放条目主标题（片名 / 直播频道名）。 */
    @Volatile
    var title: String = ""
        private set

    /** 副标题（来源名·第几集 / 直播线路名）。 */
    @Volatile
    var subtitle: String = ""
        private set

    /** 封面地址；直播无封面时为 null。 */
    @Volatile
    var posterUrl: String? = null
        private set

    /** 当前倍速（点播页有效）。 */
    @Volatile
    var speed: Float = 1f
        private set

    /** 是否当前处于某个播放页；网页据此决定遥控面板是否可用。 */
    val isActive: Boolean get() = host != null

    /** 播放页对真实播放器的写操作；由各播放页按自身语义实现。 */
    interface RemoteControl {
        fun seekTo(positionMs: Long)
        fun setSpeed(speed: Float)
        fun setRepeat(enabled: Boolean)
    }

    /** 登记为“活跃”播放宿主；调用方应同时提供其写控制与元信息。 */
    fun register(
        host: PlaybackHost,
        control: RemoteControl,
        title: String,
        subtitle: String,
        posterUrl: String?,
        speed: Float,
    ) {
        this.host = host
        this.control = control
        this.title = title
        this.subtitle = subtitle
        this.posterUrl = posterUrl
        this.speed = speed
    }

    /**
     * 注销；只有登记的是同一宿主才清空，避免后登记的页面被早退页面误清。
     * 播放页在组合 onDispose 时调用。
     */
    fun unregister(host: PlaybackHost) {
        if (this.host === host) {
            this.host = null
            this.control = null
            title = ""
            subtitle = ""
            posterUrl = null
            speed = 1f
        }
    }
}

/**
 * 播放页在组合时登记自己为“活跃”遥控宿主，销毁时自动注销。
 * [host] 可空（平台直播解析出可播地址前没有播放器实例）：为空时不登记，仅清掉旧登记。
 * 只在组合活跃时登记，避免已离开播放页的旧 player 继续响应手机遥控。
 */
@Composable
internal fun rememberRemotePlaybackRegistration(
    host: PlaybackHost?,
    control: RemotePlaybackRegistry.RemoteControl,
    title: String,
    subtitle: String,
    posterUrl: String?,
    speed: Float,
) {
    DisposableEffect(host, title, subtitle, posterUrl, speed) {
        if (host != null) {
            RemotePlaybackRegistry.register(host, control, title, subtitle, posterUrl, speed)
        } else {
            RemotePlaybackRegistry.host?.let { RemotePlaybackRegistry.unregister(it) }
        }
        onDispose { host?.let { RemotePlaybackRegistry.unregister(it) } }
    }
}
