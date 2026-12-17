package app.hermesconduit

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.hermesconduit.data.ConnectionStore
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager watchdog (15 min) that re-starts HermesConnectionService if credentials
 * are saved, "reconnect on boot" is enabled, and the service isn't running. Note: Android 12+
 * blocks foreground-service starts from the background outside exemptions, so the start is
 * best-effort (wrapped) — it succeeds where the OS permits and otherwise the service is
 * restarted the next time the app is foregrounded.
 */
class ConduitWatchdogWorker(appContext: Context, params: WorkerParameters) :
    Worker(appContext, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        val store = ConnectionStore(ctx)
        if (!store.reconnectOnBoot || !store.hasCredentials()) return Result.success()
        if (HermesConnectionService.isRunning) return Result.success()
        try {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, HermesConnectionService::class.java),
            )
        } catch (_: Exception) {
        }
        return Result.success()
    }
}

object ConduitWatchdog {
    const val WORK_NAME = "conduit_service_watchdog"

    /** Enqueue the unique periodic check; KEEP preserves any existing schedule across restarts. */
    fun schedule(context: Context) {
        try {
            val req = PeriodicWorkRequestBuilder<ConduitWatchdogWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        } catch (_: Exception) {
        }
    }
}
