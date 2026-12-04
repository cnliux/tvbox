package com.tvbox.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 睡眠定时器（定时关闭）：设定分钟后，到时暂停当前所有在册播放器。
 *
 * 会话级功能（不持久化）：所有播放器都经 rememberManagedExoPlayer* 创建，
 * 在那里统一 attach/detach 即可覆盖点播/直播/平台直播四个播放页，无需逐页接线。
 * 到时动作为暂停而非退出：画面停在当前帧，遥控器按播放即可继续，误触代价最小。
 */
internal object SleepTimer {
    /** 可选档位（分钟），0 表示关闭。 */
    val Options = listOf(0, 15, 30, 60, 90)

    /** 当前生效档位（分钟）；0 = 未开启。 */
    var activeMinutes by mutableIntStateOf(0)
        private set

    /** 剩余毫秒（仅设置页展示倒计时用，1s 粒度刷新）。 */
    var remainingMs by mutableLongStateOf(0L)
        private set

    val isActive: Boolean get() = activeMinutes > 0

    private val players = mutableSetOf<Player>()
    private var deadlineMs = 0L
    private var ticker: Job? = null

    /** 主线程作用域：ExoPlayer 要求在创建线程（主线程）调用 pause。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun attach(player: Player) {
        players.add(player)
    }

    fun detach(player: Player) {
        players.remove(player)
    }

    /** 选择档位：minutes <= 0 视为关闭；重复调用以最后一次为准（可续期/改档）。 */
    fun start(minutes: Int) {
        ticker?.cancel()
        ticker = null
        activeMinutes = if (minutes > 0) minutes else 0
        if (minutes <= 0) {
            remainingMs = 0L
            return
        }
        deadlineMs = System.currentTimeMillis() + minutes * 60_000L
        remainingMs = minutes * 60_000L
        ticker = scope.launch {
            while (true) {
                val left = deadlineMs - System.currentTimeMillis()
                if (left <= 0L) break
                remainingMs = left
                delay(1_000L)
            }
            fire()
        }
    }

    /** 到时：暂停全部在册播放器并复位（一次性，不自动续期）。 */
    private fun fire() {
        players.forEach { player -> runCatching { player.pause() } }
        activeMinutes = 0
        remainingMs = 0L
        ticker = null
    }
}
