package com.wycstudios.runner.android.services.keepalive

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.R
import com.wycstudios.runner.android.RunnerApp

class ConnectionForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationChannels.ensureCreated(this)
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                (application as? RunnerApp)?.container?.keepAliveController?.onNotificationDisconnect()
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                    ?: "Runner GT keep-alive"
                val body = intent?.getStringExtra(EXTRA_BODY)?.takeIf { it.isNotBlank() }
                    ?: "Keeping your active computer warm across app switches."
                val notification = buildKeepAliveNotification(context = this, title = title, body = body)
                val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                } else {
                    0
                }
                val started = runCatching {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        fgsType,
                    )
                }.isSuccess
                if (!started) {
                    stopSelfCleanly()
                    return START_NOT_STICKY
                }
                (application as? RunnerApp)?.container?.keepAliveController?.onServiceRunningChanged(true)
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        (application as? RunnerApp)?.container?.keepAliveController?.onServiceRunningChanged(false)
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        (application as? RunnerApp)?.container?.keepAliveController?.onServiceRunningChanged(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val NOTIFICATION_ID: Int = 1001
        const val ACTION_START_OR_UPDATE: String = "${BuildConfig.APPLICATION_ID}.keepalive.START_OR_UPDATE"
        const val ACTION_DISCONNECT: String = "${BuildConfig.APPLICATION_ID}.keepalive.DISCONNECT"
        const val ACTION_STOP: String = "${BuildConfig.APPLICATION_ID}.keepalive.STOP"
        const val EXTRA_TITLE: String = "title"
        const val EXTRA_BODY: String = "body"
        private const val REQUEST_OPEN: Int = 10010

        internal fun buildKeepAliveNotification(context: Context, title: String, body: String): Notification {
            val openIntent = NotificationDeepLink.toIntent(
                context = context,
                target = NotificationDeepLink.Sessions,
                intentKey = "keepalive-open",
            )
            val openPending = PendingIntent.getActivity(
                context,
                REQUEST_OPEN,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val disconnectPending = NotificationActionReceiver.disconnectPendingIntent(context)

            return NotificationCompat.Builder(context, NotificationChannels.CHANNEL_KEEPALIVE)
                .setSmallIcon(R.drawable.ic_stat_runner)
                .setSubText("Keep-alive (Silent)")
                .setContentTitle(title)
                .setContentText(body)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(openPending)
                .addAction(0, "Disconnect", disconnectPending)
                .build()
        }

        fun startForeground(context: Context, title: String, body: String): Boolean {
            val intent = Intent(context, ConnectionForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.isSuccess
        }

        @SuppressLint("MissingPermission")
        fun updateNotificationInPlace(context: Context, title: String, body: String): Boolean {
            if (!SystemNotificationHelpers.hasNotificationPermission(context)) return false
            NotificationChannels.ensureCreated(context)
            val notification = buildKeepAliveNotification(context = context, title = title, body = body)
            return runCatching {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            }.isSuccess
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, ConnectionForegroundService::class.java))
            }
        }
    }
}
