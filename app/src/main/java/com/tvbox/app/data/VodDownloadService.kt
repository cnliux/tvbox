package com.tvbox.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.tvbox.app.MainActivity
import com.tvbox.app.domain.VodDownloadStatus
import com.tvbox.app.domain.VodDownloadTask
import com.tvbox.app.domain.formatVodDownloadBytes
import com.tvbox.app.util.TLog
import com.tvbox.app.util.logSafeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** 点播离线缓存前台保活服务：只负责展示进度通知并在无活动任务时自动退出。 */
class VodDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private val manager: VodDownloadManager by lazy { VodDownloadManager.getInstance(applicationContext) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val active = manager.tasks.value.filter { it.isActive }
        if (!startForegroundSafely(active)) return START_NOT_STICKY
        observeJob?.cancel()
        observeJob = scope.launch {
            manager.awaitLoaded()
            manager.tasks.collectLatest { tasks ->
                val activeTasks = tasks.filter { it.isActive }
                if (activeTasks.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collectLatest
                }
                updateNotification(activeTasks)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafely(active: List<VodDownloadTask>): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "离线缓存下载", NotificationManager.IMPORTANCE_LOW),
            )
        }
        startForeground(NOTIFICATION_ID, buildNotification(active))
        true
    } catch (error: Exception) {
        TLog.w(TAG) { "无法启动缓存前台服务：${logSafeText(error.message)}" }
        stopSelf()
        false
    }

    private fun updateNotification(active: List<VodDownloadTask>) {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(active))
        }.onFailure { TLog.w(TAG) { "更新缓存通知失败：${logSafeText(it.message)}" } }
    }

    private fun buildNotification(active: List<VodDownloadTask>): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val downloading = active.filter { it.status == VodDownloadStatus.Downloading }
        val resolving = active.filter { it.status == VodDownloadStatus.Resolving }
        val progressTask = downloading.maxByOrNull { it.progressPercent }
        val title = when {
            progressTask != null -> "正在缓存：${progressTask.movieName}"
            resolving.isNotEmpty() -> "正在解析缓存地址"
            else -> "离线缓存等待中"
        }
        val content = when {
            progressTask != null -> {
                val size = if (progressTask.receivedBytes > 0L) {
                    " · ${formatVodDownloadBytes(progressTask.receivedBytes)}"
                } else {
                    ""
                }
                "${progressTask.episodeLabel} · ${progressTask.progressPercent}%$size"
            }
            resolving.isNotEmpty() -> "${resolving.first().movieName} · ${resolving.first().episodeLabel} 解析中"
            else -> "共 ${active.size} 个任务等待下载"
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressTask?.progressPercent ?: 0, progressTask == null)
            .build()
    }

    override fun onDestroy() {
        observeJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VodDownloadService"
        private const val CHANNEL_ID = "tvbox_vod_download"
        private const val NOTIFICATION_ID = 10312

        internal fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, VodDownloadService::class.java))
        }
    }
}
