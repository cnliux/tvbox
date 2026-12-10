package com.tvbox.app.ui.settings

import android.app.Activity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tvbox.app.ui.SleepTimer

/**
 * 「定时熄屏授权」行的两端共用状态与按钮（手机端 SettingsRow / TV 端 TvSettingsRow 各自传入）。
 *
 * 授权状态在组合期读取设备管理员激活情况；从系统「激活设备管理员」页返回时，
 * Activity 走到 ON_RESUME 会 bump tick 触发重组重读，避免显示过期的「未授权」。
 */
@Composable
internal fun rememberSleepLockUi(): Pair<String, @Composable () -> Unit> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val authorized = remember(tick, context) { SleepTimer.screenLockAuthorized(context) }
    val subtitle = if (authorized) {
        "已授权：到时暂停、退回后台并熄灭屏幕，可随时取消"
    } else {
        "未授权：到时仅暂停并退回后台；授权后可熄屏（仅锁屏能力）"
    }
    val trailing: @Composable () -> Unit = {
        TextButton(
            onClick = {
                if (authorized) {
                    SleepTimer.cancelScreenLock(context)
                } else {
                    (context as? Activity)?.let(SleepTimer::requestScreenLock)
                }
            }
        ) {
            Text(if (authorized) "取消授权" else "去授权")
        }
    }
    return subtitle to trailing
}
