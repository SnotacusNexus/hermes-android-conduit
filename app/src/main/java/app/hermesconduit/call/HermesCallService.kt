package app.hermesconduit.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import app.hermesconduit.MainActivity

/**
 * Foreground service (`phoneCall` type) that posts the `Notification.CallStyle` notification for
 * a self-managed "Call Hermes" call. Android 14 requires a CallStyle notification to belong to a
 * foreground service (or carry a fullScreenIntent); Telecom then gives the app foreground
 * execution priority for the duration of the call. Stopped with the call in [HermesCalls].
 */
class HermesCallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = runCatching { buildNotification(this) }.getOrNull()
        if (notification != null) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        HermesCalls.NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL,
                    )
                } else {
                    startForeground(HermesCalls.NOTIFICATION_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        }
        super.onDestroy()
    }

    companion object {
        fun buildNotification(ctx: Context): Notification {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(HermesCalls.CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        HermesCalls.CHANNEL_ID,
                        "Hermes calls",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply { description = "Ongoing Call Hermes Telecom call" },
                )
            }
            val hangupIntent = PendingIntent.getBroadcast(
                ctx,
                HermesCalls.NOTIFICATION_ID,
                Intent(ctx, CallActionReceiver::class.java).setAction(HermesCalls.ACTION_HANGUP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val openIntent = PendingIntent.getActivity(
                ctx,
                HermesCalls.NOTIFICATION_ID + 1,
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = Notification.Builder(ctx, HermesCalls.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_call)
                .setContentTitle("Call Hermes")
                .setContentText("Local Live voice call")
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_CALL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val person = Person.Builder().setName("Hermes").setImportant(true).build()
                builder.setStyle(Notification.CallStyle.forOngoingCall(person, hangupIntent))
            } else {
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(ctx, android.R.drawable.ic_menu_close_clear_cancel),
                        "Hang up",
                        hangupIntent,
                    ).build(),
                )
            }
            return builder.build()
        }
    }
}
