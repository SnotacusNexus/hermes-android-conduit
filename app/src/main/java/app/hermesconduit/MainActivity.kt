package app.hermesconduit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import app.hermesconduit.ui.ConduitApp

class MainActivity : ComponentActivity() {
    private val vm: ConduitViewModel by viewModels()

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { ConduitApp(vm) }
    }

    override fun onStart() {
        super.onStart()
        vm.setInForeground(true)
    }

    override fun onStop() {
        super.onStop()
        vm.setInForeground(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /** Share-sheet text → composer of a fresh chat; app shortcuts → new chat. */
    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            "app.hermesconduit.NEW_CHAT", "app.hermesconduit.ASK" -> {
                vm.requestNewChat()
                return
            }
            "app.hermesconduit.OPEN_PULSE" -> {
                vm.requestOpenPulse()
                return
            }
        }
        if (intent.action == ReplyReceiver.ACTION_REPLY_TEXT) {
            val reply = intent.getStringExtra(ReplyReceiver.EXTRA_REPLY_TEXT)
            val sessionId = intent.getStringExtra(ReplyReceiver.EXTRA_SESSION_ID)
            if (!reply.isNullOrBlank()) vm.onQuickReply(reply, sessionId)
            return
        }
        if (intent.action != Intent.ACTION_SEND) return
        val type = intent.type ?: return
        if (!type.startsWith("text/")) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!text.isNullOrBlank()) vm.onShareText(text)
    }
}
