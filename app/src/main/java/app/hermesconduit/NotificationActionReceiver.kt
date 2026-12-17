package app.hermesconduit

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.model.str
import app.hermesconduit.net.HermesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest

/**
 * Handles the shade actions on approval / clarify notifications.
 *
 * Live WebSocket path: the app process is normally alive behind the notification (foreground
 * service), so the ViewModel answers the pending server→client JSON-RPC request directly with the
 * same result shape as the in-app dialog (`{"choice": ...}` / `{"answers": {qid: ...}}`).
 *
 * Fallback when the socket/process is gone: approvals POST to the conduit_push plugin route
 * `POST /api/plugins/conduit_push/waiting/approval` with `{session_id, choice: "once"|"deny",
 * command_sha}` (session cookie / bearer from ConnectionStore). Clarify has no equivalent route
 * for a server request id, so it reports "not connected" and leaves the notification up.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_APPROVAL -> handleApproval(context, intent)
            ACTION_CLARIFY -> handleClarify(context, intent)
            ACTION_CLARIFY_REPLY -> handleClarifyReply(context, intent)
        }
    }

    private fun handleApproval(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: ""
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID) ?: ""
        val choice = intent.getStringExtra(EXTRA_CHOICE) ?: ""
        val command = intent.getStringExtra(EXTRA_COMMAND) ?: ""
        val vm = ConduitViewModel.instance
        if (vm != null && vm.answerApprovalFromNotification(requestId, sessionId, choice, command)) {
            finish(context, 1001)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val (ok, msg) = answerApprovalRest(context, sessionId, choice, command)
                if (ok) finish(context, 1001) else toast(context, msg)
            } catch (e: Exception) {
                toast(context, "Couldn't answer: " + (e.message ?: "not connected"))
            } finally {
                pending.finish()
            }
        }
    }

    private fun handleClarify(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: ""
        val qid = intent.getStringExtra(EXTRA_QID) ?: ""
        val answer = intent.getStringExtra(EXTRA_ANSWER) ?: ""
        val vm = ConduitViewModel.instance
        if (vm != null && vm.answerClarifyFromNotification(requestId, qid, answer)) {
            finish(context, 1002)
        } else {
            toast(context, "Not connected — open Conduit to answer")
        }
    }

    private fun handleClarifyReply(context: Context, intent: Intent) {
        val results = RemoteInput.getResultsFromIntent(intent) ?: return
        val text = results.getCharSequence(KEY_CLARIFY_REPLY)?.toString()?.trim() ?: return
        if (text.isEmpty()) return
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: ""
        val qid = intent.getStringExtra(EXTRA_QID) ?: ""
        val vm = ConduitViewModel.instance
        if (vm != null && vm.answerClarifyFromNotification(requestId, qid, text)) {
            finish(context, 1002)
        } else {
            toast(context, "Not connected — open Conduit to answer")
        }
    }

    private fun finish(context: Context, notifId: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(notifId) }
        toast(context, "Answered")
    }

    private suspend fun answerApprovalRest(
        context: Context,
        sessionId: String,
        choice: String,
        command: String,
    ): Pair<Boolean, String> {
        if (sessionId.isBlank()) return false to "Couldn't answer: missing chat"
        val store = ConnectionStore(context)
        if (store.baseUrl.isBlank()) return false to "Couldn't answer: not connected"
        val api = HermesApi(store.baseUrl, store.token, ConnectionStore.parseExtraHeaders(store.extraHeaders))
        if (store.username.isNotBlank() && store.password.isNotEmpty()) {
            api.loginPassword(store.username, store.password)
        }
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("choice", mapApprovalChoice(choice))
            val sha = sha256(command)
            if (sha.isNotEmpty()) put("command_sha", sha)
        }
        val res = api.post("/api/plugins/conduit_push/waiting/approval", body, timeoutMs = 25_000)
        val status = res?.str("status") ?: ""
        if (status == "answered") return true to "Answered"
        val msg = res?.str("message")?.takeIf { it.isNotBlank() }
        return false to (msg ?: "Couldn't answer (" + status.ifBlank { "no response" } + ")")
    }

    /** Plugin route accepts only "once" (approve) or "deny". */
    private fun mapApprovalChoice(choice: String): String {
        val c = choice.trim().lowercase()
        return when {
            c in setOf("deny", "denied", "reject", "rejected", "no", "block") -> "deny"
            c.contains("deny") || c.contains("reject") -> "deny"
            else -> "once"
        }
    }

    private fun sha256(s: String): String {
        if (s.isBlank()) return ""
        return runCatching {
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    private fun toast(context: Context, msg: String) {
        Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show() }
        }
    }

    companion object {
        const val ACTION_APPROVAL = "app.hermesconduit.NOTIF_APPROVAL"
        const val ACTION_CLARIFY = "app.hermesconduit.NOTIF_CLARIFY"
        const val ACTION_CLARIFY_REPLY = "app.hermesconduit.NOTIF_CLARIFY_REPLY"
        const val EXTRA_REQUEST_ID = "notif_request_id"
        const val EXTRA_SESSION_ID = "notif_session_id"
        const val EXTRA_CHOICE = "notif_choice"
        const val EXTRA_COMMAND = "notif_command"
        const val EXTRA_QID = "notif_qid"
        const val EXTRA_ANSWER = "notif_answer"
        const val KEY_CLARIFY_REPLY = "conduit_clarify_reply"
    }
}
