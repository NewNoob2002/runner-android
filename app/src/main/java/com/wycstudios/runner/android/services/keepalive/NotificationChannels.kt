package com.wycstudios.runner.android.services.keepalive

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

object NotificationChannels {
    const val CHANNEL_KEEPALIVE: String = "runner_keepalive"
    const val CHANNEL_NEEDS_YOU: String = "runner_needs_you"
    const val CHANNEL_MISSION_DONE: String = "runner_mission_done"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val keepAlive = NotificationChannel(
            CHANNEL_KEEPALIVE,
            "Background keep-alive",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Silent ongoing notification keeping your active Runner computer warm across app switches."
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val needsYou = NotificationChannel(
            CHANNEL_NEEDS_YOU,
            "Approvals & mission asks",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts when an agent waits for approval or a mission crew posts an ask or mentions you."
            setShowBadge(true)
            enableVibration(true)
        }

        val missionDone = NotificationChannel(
            CHANNEL_MISSION_DONE,
            "Mission finished",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts when a running mission finishes or all crew agents reach idle."
            setShowBadge(true)
            enableVibration(true)
        }

        manager.createNotificationChannels(listOf(keepAlive, needsYou, missionDone))
    }
}

object SystemNotificationHelpers {
    val requiresRuntimeNotificationPermission: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun hasNotificationPermission(context: Context): Boolean {
        if (!requiresRuntimeNotificationPermission) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun shouldShowNotificationRationale(context: Context): Boolean {
        if (!requiresRuntimeNotificationPermission) return false
        val activity = context.findActivity() ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val primary = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(primary) }.isSuccess
        if (!opened) {
            openAppDetailsSettings(context)
        }
    }

    fun openAppNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (!opened) {
            openAppDetailsSettings(context)
        }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
