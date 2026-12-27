package com.tvbox.app.ui

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import com.tvbox.app.data.SleepTimerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * 睡眠定时器（定时关闭）：设定分钟后，到时暂停当前所有在册播放器，
 * 再触发 [onFire]（MainActivity 注入：退回后台 + 已授权设备管理员时 lockNow 熄屏）。
 *
 * 到期时间持久化：MainActivity 启动时 [bindStore] + [restore]，重启后继续原倒计时；
 * 所有播放器都经 rememberManagedExoPlayer* 创建，在那里统一 attach/detach 即可覆盖
 * 点播/直播/平台直播四个播放页，无需逐页接线。
 * 普通应用无直接灭屏权限，熄屏依赖用户授权本应用的设备管理员（仅 force-lock）。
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

    /** 到时附加动作（暂停播放器之后执行）：由 MainActivity 注入退后台+熄屏。 */
    var onFire: (() -> Unit)? = null

    private var store: SleepTimerStore? = null

    // attach/detach 在主线程（Compose DisposableEffect），pauseAll/resumeAll 由远程管理
    // 在 IO 线程触发：集合用并发容器，避免主线程增删与 IO 线程遍历并发导致 CME。
    private val players = Collections.newSetFromMap(ConcurrentHashMap<Player, Boolean>())
    private var deadlineMs = 0L
    private var ticker: Job? = null

    /** 主线程作用域：ExoPlayer 要求在创建线程（主线程）调用 pause/play。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun attach(player: Player) {
        players.add(player)
    }

    fun detach(player: Player) {
        players.remove(player)
    }

    /** 远程遥控用：暂停/恢复所有在册播放器，不触碰定时器本身。切回主线程执行（ExoPlayer 线程约束）。 */
    fun pauseAll() {
        scope.launch {
            players.forEach { player -> runCatching { player.pause() } }
        }
    }

    fun resumeAll() {
        scope.launch {
            players.forEach { player -> runCatching { player.play() } }
        }
    }

    /** MainActivity 在 onCreate 注入持久化实现；必须在 [restore] 之前调用。 */
    fun bindStore(store: SleepTimerStore) {
        this.store = store
    }

    /** 恢复上次未到期的倒计时；已过期则清掉快照，不会在重启后补触发一次熄屏。 */
    fun restore() {
        val currentStore = store ?: return
        scope.launch {
            val loaded = kotlinx.coroutines.withContext(Dispatchers.IO) { currentStore.load() } ?: return@launch
            val (minutes, deadline) = loaded
            if (deadline <= System.currentTimeMillis()) {
                kotlinx.coroutines.withContext(Dispatchers.IO) { currentStore.clear() }
                return@launch
            }
            startWithDeadline(minutes, deadline)
        }
    }

    /** 选择档位：minutes <= 0 视为关闭；重复调用以最后一次为准（可续期/改档）。 */
    fun start(minutes: Int) {
        if (minutes <= 0) {
            ticker?.cancel()
            ticker = null
            activeMinutes = 0
            remainingMs = 0L
            store?.let { currentStore -> scope.launch(Dispatchers.IO) { currentStore.clear() } }
            return
        }
        startWithDeadline(minutes, System.currentTimeMillis() + minutes * 60_000L)
    }

    private fun startWithDeadline(minutes: Int, deadline: Long) {
        ticker?.cancel()
        activeMinutes = minutes
        deadlineMs = deadline
        remainingMs = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
        store?.let { currentStore -> scope.launch(Dispatchers.IO) { currentStore.save(minutes, deadline) } }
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

    /** 到时：暂停全部在册播放器、触发退后台/熄屏并复位（一次性，不自动续期）。 */
    private fun fire() {
        players.forEach { player -> runCatching { player.pause() } }
        activeMinutes = 0
        remainingMs = 0L
        ticker = null
        store?.let { currentStore -> scope.launch(Dispatchers.IO) { currentStore.clear() } }
        runCatching { onFire?.invoke() }
    }

    /** 是否已授权设备管理员（具备到时熄屏能力）。 */
    fun screenLockAuthorized(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        return dpm.isAdminActive(ComponentName(context, SleepAdminReceiver::class.java))
    }

    /** 拉起系统「激活设备管理员」页，仅申请 force-lock（熄屏）能力。 */
    fun requestScreenLock(activity: Activity) {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                ComponentName(activity, SleepAdminReceiver::class.java),
            )
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "定时关闭到时立即熄灭屏幕；可在系统设置-安全-设备管理员中随时关闭。",
            )
        }
        runCatching { activity.startActivity(intent) }
    }

    /** 取消设备管理员授权（退化为到时仅暂停+退后台）。 */
    fun cancelScreenLock(context: Context) {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
        runCatching { dpm.removeActiveAdmin(ComponentName(context, SleepAdminReceiver::class.java)) }
    }

    /** 已授权时立即熄屏（MainActivity 在 onFire 中调用）。 */
    fun lockScreenNow(context: Context) {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
        val admin = ComponentName(context, SleepAdminReceiver::class.java)
        if (dpm.isAdminActive(admin)) {
            runCatching { dpm.lockNow() }
        }
    }
}
