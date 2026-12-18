package app.hermesconduit

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.hermesconduit.net.DeviceChannel
import app.hermesconduit.phone.PhoneSync

/**
 * Keeps the process (and with it the gateway WebSocket) alive while the app is in the
 * background, so replies and approvals still arrive as notifications.
 */
class HermesConnectionService : Service() {
    override fun onCreate() {
        super.onCreate()
        isRunning = true
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Connection", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Keeps the Hermes connection alive in the background"
                        setShowBadge(false)
                    }
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Hermes Conduit")
            .setContentText("Connected — receiving replies in the background")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setShowWhen(false)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        DeviceChannel.onServiceStart(this)
        PhoneSync.onServiceStart(this)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        DeviceChannel.onServiceStop()
        PhoneSync.onServiceStop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL = "hermes_connection"
        const val NOTIF_ID = 2001

        /** True while the foreground service instance exists (checked by the WorkManager watchdog). */
        @Volatile var isRunning: Boolean = false
            private set
    }
}
