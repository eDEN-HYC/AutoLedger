package com.autoledger.feature.capture.keepalive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.autoledger.feature.capture.pipeline.CapturePipelineCoordinator
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 可选的前台保活常驻服务：
 * 配合电池优化白名单，防止国产 ROM（MIUI/HyperOS/ColorOS/OriginOS/HarmonyOS）后台查杀
 * 导致通知监听、无障碍读屏或短信管线中断。
 */
@AndroidEntryPoint
class KeepAliveForegroundService : Service() {

    @Inject lateinit var coordinator: CapturePipelineCoordinator

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        coordinator.startIfNeeded()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "自动记账保活守护",
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = "保持本地自动记账采集管线活跃，可随时在应用内关闭"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("AutoLedger 本地自动记账守护中")
            .setContentText("所有数据均在本地加密处理，无云端上传")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    companion object {
        const val CHANNEL_ID = "autoledger_keepalive_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.autoledger.action.KEEP_ALIVE_START"
        const val ACTION_STOP = "com.autoledger.action.KEEP_ALIVE_STOP"
        private const val PREFS_NAME = "autoledger_keepalive_prefs"
        private const val KEY_ENABLED = "keep_alive_enabled"

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()

            val intent = Intent(context, KeepAliveForegroundService::class.java).apply {
                action = if (enabled) ACTION_START else ACTION_STOP
            }
            if (enabled) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (KeepAliveForegroundService.isEnabled(context)) {
            KeepAliveForegroundService.setEnabled(context, true)
        }
    }
}
