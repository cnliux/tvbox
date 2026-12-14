package com.tvbox.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tvbox.app.MainActivity
import com.tvbox.app.domain.EpgReminder

/**
 * 节目预约到点通知。
 *
 * 不新增 Manifest 组件、不消费外部 Intent extra：通知点击只以普通 LAUNCH 意图唤起
 * [MainActivity]（与既有 OTA 下载通知一致），真正的一键跳频道由应用内提醒弹窗完成，
 * 避免为 exported 的 MainActivity 开新的隐式注入面。
 *
 * 电视盒子通知权限常被关闭，[notifyIfAllowed] 会在无权限/渠道创建失败时静默跳过，
 * 应用内弹窗仍会展示，不让提醒依赖系统通知栏。
 */
object EpgReminderNotifier {
    private const val CHANNEL_ID = "tvbox_epg_reminder"
    private const val CHANNEL_NAME = "节目预约提醒"
    private const val NOTIFICATION_ID_BASE = 20400

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "预约的节目即将开播时提醒"
                enableVibration(true)
            },
        )
    }

    private fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** 发一条到点通知；返回是否成功发出。重复 id 会覆盖同一条通知，不会堆叠。 */
    @Suppress("MissingPermission") // hasPermission() 已在调用前运行时校验 POST_NOTIFICATIONS。
    fun notifyIfAllowed(context: Context, reminder: EpgReminder): Boolean = runCatching {
        if (!hasPermission(context)) return false
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val leadText = if (reminder.leadMinutes > 0) "还有 ${reminder.leadMinutes} 分钟开播" else "马上开播"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("节目即将开始 · ${reminder.channelName}")
            .setContentText("${reminder.programTitle} · $leadText")
            .setStyle(NotificationCompat.BigTextStyle().bigText("${reminder.programTitle} · $leadText"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        NotificationManagerCompat.from(context).notify(
            // 取哈希正整数段（2.68 亿空间）：多条同时到期时各占一条通知栏条目，
            // 低 12 位掩码会让不同预约碰撞覆盖（清单 P3-1）。
            NOTIFICATION_ID_BASE + (reminder.id.hashCode() and 0x0FFFFFFF),
            notification,
        )
        true
    }.getOrDefault(false)
}
