package com.autoledger.feature.capture.health

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.autoledger.feature.capture.notification.AutoLedgerNotificationListener

data class PermissionHealthSnapshot(
    val notificationListenerGranted: Boolean,
    val accessibilityServiceGranted: Boolean,
    val receiveSmsGranted: Boolean,
    val readSmsGranted: Boolean,
    val postNotificationsGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val overlayGranted: Boolean,
    val requiresRestrictedSettingsGuide: Boolean,
)

/**
 * 权限体检与 Android 13+ 侧载「受限设置（Restricted Settings）」一键引导助手。
 */
object PermissionHealthHelper {

    fun inspect(context: Context): PermissionHealthSnapshot {
        val notifGranted = isNotificationListenerEnabled(context)
        val a11yGranted = false
        val receiveSms = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED
        val readSms = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED
        val postNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        val overlay = Settings.canDrawOverlays(context)

        // Android 13+ (API 33+) 侧载 APK 在未开启「允许受限设置」前，系统会置灰通知使用权开关
        val needsRestrictedGuide = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !notifGranted

        return PermissionHealthSnapshot(
            notificationListenerGranted = notifGranted,
            accessibilityServiceGranted = a11yGranted,
            receiveSmsGranted = receiveSms,
            readSmsGranted = readSms,
            postNotificationsGranted = postNotif,
            ignoringBatteryOptimizations = batteryIgnored,
            overlayGranted = overlay,
            requiresRestrictedSettingsGuide = needsRestrictedGuide,
        )
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ) ?: return false
        val target = ComponentName(context, AutoLedgerNotificationListener::class.java).flattenToString()
        val shortTarget = ComponentName(context, AutoLedgerNotificationListener::class.java).flattenToShortString()
        return flat.split(':').any { it.equals(target, ignoreCase = true) || it.equals(shortTarget, ignoreCase = true) }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean = false

    /** 跳转到应用详情页：引导用户在右上角菜单点击「允许受限设置（Allow restricted settings）」 */
    fun buildAppInfoForRestrictedSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildNotificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildAccessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildIgnoreBatteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildOverlayPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
