package com.wycstudios.runner.android.services.keepalive

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.RunnerApp

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val container = (context.applicationContext as? RunnerApp)?.container ?: return
        when (intent?.action) {
            ACTION_MUTE_HOST -> {
                val hostFp = intent.getStringExtra(EXTRA_HOST_FP)?.takeIf { it.isNotBlank() } ?: return
                val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                container.notificationDispatcher.muteHost(hostFp)
                if (notifId >= 0) {
                    runCatching { NotificationManagerCompat.from(context).cancel(notifId) }
                }
            }
            ACTION_DISCONNECT -> {
                container.keepAliveController.onNotificationDisconnect()
            }
        }
    }

    companion object {
        const val ACTION_MUTE_HOST: String = "${BuildConfig.APPLICATION_ID}.notifications.MUTE_HOST"
        const val ACTION_DISCONNECT: String = "${BuildConfig.APPLICATION_ID}.notifications.DISCONNECT_KEEPALIVE"
        const val EXTRA_HOST_FP: String = "host_fp"
        const val EXTRA_NOTIFICATION_ID: String = "notification_id"
        private const val REQUEST_DISCONNECT: Int = 10011

        fun disconnectPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_DISCONNECT
            }
            return PendingIntent.getBroadcast(
                context,
                REQUEST_DISCONNECT,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun muteHostPendingIntent(
            context: Context,
            hostFingerprint: String,
            notificationId: Int,
        ): PendingIntent {
            val intent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_MUTE_HOST
                putExtra(EXTRA_HOST_FP, hostFingerprint)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            return PendingIntent.getBroadcast(
                context,
                notificationId xor 0x5A5A,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
