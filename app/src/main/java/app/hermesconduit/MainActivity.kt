package app.hermesconduit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.ui.ConduitApp
import app.hermesconduit.ui.ShortcutBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    private val vm: ConduitViewModel by viewModels()
    private lateinit var store: ConnectionStore
    private var promptingUnlock = false

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ConnectionStore(this)
        ConduitWatchdog.schedule(this)
        if (savedInstanceState == null) handleShareIntent(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { ConduitApp(vm, onRequestUnlock = { promptUnlock() }) }
    }

    override fun onStart() {
        super.onStart()
        vm.setInForeground(true)
        AppLock.onForeground(store.appLockEnabled)
    }

    override fun onStop() {
        super.onStop()
        vm.setInForeground(false)
        AppLock.onBackground()
    }

    /** Show the biometric / device-credential prompt while the app-lock screen is up. */
    private fun promptUnlock() {
        if (!AppLock.locked.value || promptingUnlock) return
        val executor = ContextCompat.getMainExecutor(this)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                promptingUnlock = false
                AppLock.onUnlocked()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                promptingUnlock = false
            }

            override fun onAuthenticationFailed() {
                // Stay locked; the system prompt remains up for another try.
            }
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Hermes Conduit")
            .setSubtitle("Confirm your identity to open your chats")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        promptingUnlock = true
        try {
            BiometricPrompt(this, executor, callback).authenticate(info)
        } catch (t: Throwable) {
            promptingUnlock = false
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /**
     * conduit:// deep links: conduit://new?text=… (new chat pre-filled), conduit://chat/<sessionId>,
     * conduit://pulse, conduit://talk (Local Live), conduit://bots, conduit://inbox.
     */
    private fun handleConduitLink(uri: Uri?) {
        if (uri == null || !uri.scheme.equals("conduit", ignoreCase = true)) return
        val host = uri.host?.lowercase().orEmpty()
        val segments = uri.pathSegments
        val route = host.ifBlank { segments.firstOrNull()?.lowercase().orEmpty() }
        val arg = if (host.isBlank()) segments.getOrNull(1) else segments.firstOrNull()
        when (route) {
            "new" -> vm.requestNewChatWithText(
                uri.getQueryParameter("text") ?: uri.getQueryParameter("message")
            )
            "chat" -> arg?.takeIf { it.isNotBlank() }?.let { vm.requestOpenSession(it) }
            "pulse" -> vm.requestOpenPulse()
            "talk", "local-live", "locallive" -> vm.requestOpenLocalLive()
            "bots" -> vm.requestOpenBots()
            "inbox" -> vm.requestOpenInbox()
            "connect", "setup" -> vm.applyConnectLink(uri)
        }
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
            ACTION_OPEN_LOCAL_LIVE -> {
                vm.requestOpenLocalLive()
                return
            }
            ACTION_OPEN_BOTS -> {
                vm.requestOpenBots()
                return
            }
            ACTION_OPEN_INBOX -> {
                vm.requestOpenInbox()
                return
            }
            Intent.ACTION_VIEW -> {
                handleConduitLink(intent.data)
                return
            }
        }
        if (intent.action == ReplyReceiver.ACTION_REPLY_TEXT) {
            val reply = intent.getStringExtra(ReplyReceiver.EXTRA_REPLY_TEXT)
            val sessionId = intent.getStringExtra(ReplyReceiver.EXTRA_SESSION_ID)
            if (!reply.isNullOrBlank()) vm.onQuickReply(reply, sessionId)
            return
        }
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val type = intent.type
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.filterNotNull().orEmpty()
            else -> emptyList()
        }
        val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (uris.isEmpty()) {
            if (!extraText.isNullOrBlank()) vm.onShareText(extraText)
            return
        }
        lifecycleScope.launch {
            val staged = mutableListOf<ShareAttachmentInput>()
            val failures = mutableListOf<String>()
            for (uri in uris) {
                val mime = MediaIntake.mimeOf(this@MainActivity, uri, type)
                val name = MediaIntake.displayName(this@MainActivity, uri, mime)
                val bytes = MediaIntake.readBytes(this@MainActivity, uri).getOrElse { e ->
                    val reason = when (e) {
                        is AttachmentTooLargeException -> e.message ?: "too large"
                        is SecurityException -> "permission denied"
                        else -> e.message ?: "could not read"
                    }
                    failures += "$name: $reason"
                    null
                } ?: continue
                if (bytes.isEmpty()) {
                    failures += "$name: empty file"
                } else {
                    staged += ShareAttachmentInput(name, mime, bytes)
                }
            }
            withContext(Dispatchers.Main) {
                if (staged.isNotEmpty()) {
                    vm.shareAttachments(staged)
                    if (!extraText.isNullOrBlank()) vm.onShareText(extraText)
                }
                if (failures.isNotEmpty()) {
                    Toast.makeText(
                        this@MainActivity,
                        "Couldn't attach " + failures.joinToString("; "),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    /**
     * Hardware-keyboard shortcuts (tablet / foldable / Chromebook). Only Ctrl-modified keys and
     * plain Esc are claimed, so normal typing (including unmodified keys in text fields) passes
     * through untouched. Content is documented in AGENT.md and Settings → Keyboard shortcuts.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val ctrl = event.isCtrlPressed && !event.isAltPressed
            if (ctrl) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_N -> { vm.newSession(); return true }
                    KeyEvent.KEYCODE_K -> { handleSearchChats(); return true }
                    KeyEvent.KEYCODE_F -> {
                        if (vm.state.value.current != null) {
                            ShortcutBus.chatSearchPending = true
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_R -> { vm.loadSessions(); return true }
                    KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_B -> {
                        if (handleCloseOrBack()) return true
                    }
                }
            } else if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && !event.isAltPressed) {
                if (handleCloseOrBack()) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Ctrl+K: focus the chats search field; on phones leave the open chat first. */
    private fun handleSearchChats() {
        val s = vm.state.value
        val wide = resources.configuration.screenWidthDp >= 600
        if (s.current != null && !wide) vm.closeSession()
        ShortcutBus.searchFocusPending = true
    }

    /** Ctrl+W / Ctrl+B / Esc: close the open chat or overflow screen, back to the chats list. */
    private fun handleCloseOrBack(): Boolean {
        val s = vm.state.value
        return when {
            s.extrasPanels.showMemory -> { vm.closeMemoryViewer(); true }
            s.extrasPanels.showEventRoutes -> { vm.closeEventRoutes(); true }
            s.extrasPanels.showVehicle -> { vm.closeVehicle(); true }
            s.showSettings -> { vm.closeSettings(); true }
            s.showCron -> { vm.closeCron(); true }
            s.showMcp -> { vm.closeMcp(); true }
            s.showProfiles -> { vm.closeProfiles(); true }
            s.showSkills -> { vm.closeSkills(); true }
            s.showTools -> { vm.closeTools(); true }
            s.showTerminal -> { vm.closeTerminal(); true }
            s.showPluginTerminals -> { vm.closePluginTerminals(); true }
            s.showFiles -> { vm.closeFiles(); true }
            s.showArtifacts -> { vm.closeArtifacts(); true }
            s.showPages -> { vm.closePages(); true }
            s.showWorkspace -> { vm.closeWorkspace(); true }
            s.localLive.show -> { vm.closeLocalLive(); true }
            s.showPulse -> { vm.closePulse(); true }
            s.showTasks -> { vm.closeTasks(); true }
            s.showInbox -> { vm.closeInbox(); true }
            s.rooms.openRoomId != null -> { vm.closeRoom(); true }
            s.rooms.showRooms -> { vm.closeRooms(); true }
            s.botOverviewName != null -> { vm.closeBotOverview(); true }
            s.showBots -> { vm.closeBots(); true }
            s.voice.history.show -> {
                if (s.voice.history.detailRow != null) vm.closeVoiceHistoryDetail() else vm.closeVoiceHistory()
                true
            }
            s.voice.show -> { vm.closeVoice(); true }
            s.showProjects -> { vm.closeProjects(); true }
            s.current != null -> { vm.closeSession(); true }
            else -> false
        }
    }

    companion object {
        const val ACTION_OPEN_LOCAL_LIVE = "app.hermesconduit.OPEN_LOCAL_LIVE"
        const val ACTION_OPEN_BOTS = "app.hermesconduit.OPEN_BOTS"
        const val ACTION_OPEN_INBOX = "app.hermesconduit.OPEN_INBOX"
    }
}
