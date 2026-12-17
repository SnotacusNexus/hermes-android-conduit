package app.hermesconduit

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat

/** Receives a notification quick-reply (RemoteInput) and hands the text to the app. */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val results = RemoteInput.getResultsFromIntent(intent) ?: return
        val text = results.getCharSequence(KEY_REPLY)?.toString()?.trim() ?: return
        if (text.isEmpty()) return
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID)
        android.util.Log.i("ConduitReply", "onReceive len=" + text.length + " vm=" + (ConduitViewModel.instance != null) + " sid=" + (sessionId?.take(8) ?: "-"))
        // The app process is usually still alive behind the notification: send directly (a
        // background activity start would be blocked by BAL anyway).
        val vm = ConduitViewModel.instance
        if (vm != null) {
            val ok = vm.onQuickReply(text, sessionId)
            if (sessionId.isNullOrBlank() || ok) {
                runCatching { NotificationManagerCompat.from(context).cancel(1003) }
                return
            }
            Handler(Looper.getMainLooper()).post {
                runCatching { Toast.makeText(context.applicationContext, "Not connected — open Conduit to reply", Toast.LENGTH_SHORT).show() }
            }
            return
        }
        val launch = Intent(context, MainActivity::class.java).apply {
            action = ACTION_REPLY_TEXT
            putExtra(EXTRA_REPLY_TEXT, text)
            if (!sessionId.isNullOrBlank()) putExtra(EXTRA_SESSION_ID, sessionId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        context.startActivity(launch)
    }

    companion object {
        const val KEY_REPLY = "conduit_reply"
        const val ACTION_REPLY = "app.hermesconduit.REPLY"
        const val ACTION_REPLY_TEXT = "app.hermesconduit.REPLY_TEXT"
        const val EXTRA_REPLY_TEXT = "reply_text"
        /** Present on the recent-chat reply actions: send the prompt to that session. */
        const val EXTRA_SESSION_ID = "session_id"
    }
}
