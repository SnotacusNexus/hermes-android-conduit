package app.hermesconduit.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Hang-up / place actions for the "Call Hermes" Telecom call (notification action + internal tests). */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            HermesCalls.ACTION_HANGUP -> HermesCalls.hangUp(context)
            ACTION_PLACE -> HermesCalls.placeCall(context)
        }
    }

    companion object {
        const val ACTION_PLACE = "app.hermesconduit.CALL_PLACE"
    }
}
