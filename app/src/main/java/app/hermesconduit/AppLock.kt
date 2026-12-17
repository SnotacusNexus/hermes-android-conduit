package app.hermesconduit

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Process-wide app-lock state. Kept out of ConduitUiState (which is at its 255-slot JVM
 * constructor limit); the UI collects [locked] directly and MainActivity drives transitions.
 */
object AppLock {
    /** Returning to the app sooner than this (e.g. a quick app switch) keeps it unlocked. */
    const val RELOCK_AFTER_MS = 5000L

    val locked = MutableStateFlow(false)

    private var lastStoppedAt = 0L
    private var foregroundedOnce = false

    fun onBackground() {
        lastStoppedAt = SystemClock.elapsedRealtime()
    }

    /** Called from Activity.onStart. Locks on cold start or after > [RELOCK_AFTER_MS] away. */
    fun onForeground(lockEnabled: Boolean) {
        if (!lockEnabled) {
            locked.value = false
            foregroundedOnce = true
            return
        }
        val now = SystemClock.elapsedRealtime()
        val away = if (lastStoppedAt > 0L) now - lastStoppedAt else Long.MAX_VALUE
        if (!foregroundedOnce || away > RELOCK_AFTER_MS) locked.value = true
        foregroundedOnce = true
    }

    fun onUnlocked() {
        locked.value = false
    }
}
