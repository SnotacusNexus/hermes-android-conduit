package app.hermesconduit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.hermesconduit.data.ConnectionStore

/**
 * Restarts the background connection foreground service after a reboot (or app update) when a
 * dashboard URL + credential are saved and the user has "reconnect on boot" enabled. Also
 * re-arms the periodic WorkManager watchdog.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val store = ConnectionStore(context)
        ConduitWatchdog.schedule(context)
        if (!store.reconnectOnBoot || !store.hasCredentials()) return
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, HermesConnectionService::class.java),
            )
        } catch (_: Exception) {
            // Some OEMs / Android 15+ restrict FGS starts from BOOT_COMPLETED; the watchdog and
            // the next foreground launch will retry.
        }
    }
}
