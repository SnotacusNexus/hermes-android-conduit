package app.hermesconduit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.hermesconduit.model.PulseResult
import app.hermesconduit.net.ConduitExtras
import app.hermesconduit.net.PulseClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles widget button taps: Pulse Done / Not now, Inbox "All read", and per-widget refresh.
 * Opens its own short REST session with the stored ConnectionStore credentials (same routes as
 * the app: `POST /pulse/done`, `POST /pulse/dismiss`, `POST /feeds/reports/read-all`), then
 * re-fetches the widget cache and repaints.
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(15_000) { handle(app, intent) }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PULSE_DONE, ACTION_PULSE_DISMISS -> {
                val card = intent.getIntExtra(EXTRA_CARD, 0)
                val done = intent.action == ACTION_PULSE_DONE
                val api = WidgetUpdater.apiFor(context)
                if (api == null) {
                    toast(context, "Not connected — open Conduit")
                } else if (card != 0) {
                    val extras = ConduitExtras(api)
                    extras.loadCapabilities()
                    val client = PulseClient(api, extras)
                    val r = if (done) client.done(card, true)
                    else client.dismiss(card, true, until = if (client.has("pulse_rest")) "later_today" else null)
                    if (r is PulseResult.Ok) toast(context, if (done) "Done" else "Not now")
                    else toast(context, r.errorText ?: "Couldn't update Pulse")
                }
                WidgetUpdater.refreshPulse(context)
                PulseWidgetProvider.refresh(context)
            }

            ACTION_INBOX_READ_ALL -> {
                val api = WidgetUpdater.apiFor(context)
                if (api == null) {
                    toast(context, "Not connected — open Conduit")
                } else {
                    val extras = ConduitExtras(api)
                    extras.loadCapabilities()
                    if (!extras.has("feeds")) {
                        toast(context, "Feeds aren't available on this host")
                    } else {
                        val op = extras.markFeedsReadAll()
                        if (op.error != null) toast(context, op.error) else toast(context, "Marked all read")
                    }
                }
                WidgetUpdater.refreshInbox(context)
                InboxWidgetProvider.refresh(context)
            }

            ACTION_REFRESH -> {
                when (intent.getStringExtra(EXTRA_WIDGET)) {
                    WIDGET_PULSE -> {
                        WidgetUpdater.refreshPulse(context)
                        PulseWidgetProvider.refresh(context)
                    }
                    WIDGET_INBOX -> {
                        WidgetUpdater.refreshInbox(context)
                        InboxWidgetProvider.refresh(context)
                    }
                    WIDGET_BOTS -> {
                        WidgetUpdater.refreshBots(context)
                        BotsWidgetProvider.refresh(context)
                    }
                    WIDGET_PLAN -> {
                        WidgetUpdater.refreshPlan(context)
                        PlanLimitsWidgetProvider.refresh(context)
                    }
                }
            }
        }
    }

    private fun toast(context: Context, msg: String) {
        Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show() }
        }
    }

    companion object {
        const val ACTION_PULSE_DONE = "app.hermesconduit.WIDGET_PULSE_DONE"
        const val ACTION_PULSE_DISMISS = "app.hermesconduit.WIDGET_PULSE_DISMISS"
        const val ACTION_INBOX_READ_ALL = "app.hermesconduit.WIDGET_INBOX_READ_ALL"
        const val ACTION_REFRESH = "app.hermesconduit.WIDGET_REFRESH"
        const val EXTRA_WIDGET = "widget_kind"
        const val EXTRA_CARD = "widget_card"
        const val WIDGET_PULSE = "pulse"
        const val WIDGET_INBOX = "inbox"
        const val WIDGET_BOTS = "bots"
        const val WIDGET_PLAN = "plan"
    }
}
