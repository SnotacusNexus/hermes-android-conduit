package app.hermesconduit.call

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.telecom.DisconnectCause
import android.util.Log
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallsManager
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.car.CarAutoBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Telecom "Call Hermes" (docs/CONTRACT_ANDROID_AUTO.md §3.5, Phase 3) over Jetpack Telecom
 * (`androidx.core:core-telecom:1.0.1`): a self-managed outgoing call wired to Local Live.
 *
 * - Place → [CallSession.start] → `startLocalLiveForCar` (requests audio focus, keeps the
 *   phone Local Live screen closed) → call added to Telecom via `CallsManager.addCall` and set
 *   active. Android Auto shows its Telecom in-call UI while a call is active.
 * - Telecom/AA mute (`CallControlScope.isMuted`) → [CallSession.setMuted] → Local Live mic mute.
 * - `onSetInactive` / `onSetActive` → hold/unhold (mic paused, user mute restored).
 * - Hang up (car/AA in-call UI `onDisconnect`, notification action, or Settings button) →
 *   [CallSession.end] → `stopLocalLive`.
 *
 * A `Notification.CallStyle` notification is posted within 5 s of `addCall` (required for
 * foreground execution priority); the API is only used on API 34+ via core-telecom's platform
 * transactional path, with the library's legacy ConnectionService fallback on 26–33.
 */
object HermesCalls {
    private const val TAG = "ConduitCall"
    const val CHANNEL_ID = "hermes_call"
    const val NOTIFICATION_ID = 1004
    const val ACTION_HANGUP = "app.hermesconduit.CALL_HANGUP"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(CallState.DISCONNECTED)
    val state: StateFlow<CallState> = _state.asStateFlow()

    private val _muted = MutableStateFlow(false)
    val muted: StateFlow<Boolean> = _muted.asStateFlow()

    @Volatile private var lastError: String? = null

    private var session: CallSession? = null
    private var callJob: Job? = null
    private var muteJob: Job? = null
    private var activeJob: Job? = null
    @Volatile private var controlScope: CallControlScope? = null
    @Volatile private var hangUpRequested = false
    private var registered = false
    private var savedAudioMode: Int? = null

    fun lastError(): String? = lastError

    /** Place a "Call Hermes" call (no-op if one is already active). Returns true if placed. */
    @Synchronized
    fun placeCall(ctx: Context): Boolean {
        val app = ctx.applicationContext ?: ctx
        if (session?.active == true) return false
        val application = app as? android.app.Application ?: return false
        val vm: ConduitViewModel = CarAutoBridge.acquire(application)
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        val call = CallSession(
            onVoiceStart = {
                _muted.value = false
                runCatching { vm.startLocalLiveForTelecom() }
            },
            onVoiceStop = {
                _muted.value = false
                runCatching { CarAutoBridge.stopLocalLive(vm) }
            },
            onMuteChanged = { m ->
                _muted.value = m
                runCatching { vm.setLocalLiveMuted(m) }
            },
        )
        session = call
        lastError = null
        hangUpRequested = false
        call.start()
        _state.value = CallState.CONNECTING

        // In-call audio: a self-managed Telecom call expects communication mode while it owns
        // audio (Bluetooth SCO/HFP on a real car). Restored in cleanup; the phone Local Live path
        // is untouched because only Telecom calls take this branch.
        runCatching {
            if (audio != null && savedAudioMode == null) {
                savedAudioMode = audio.mode
                audio.mode = AudioManager.MODE_IN_COMMUNICATION
            }
        }
        // CallStyle notification inside a phoneCall foreground service (Android 14 requires the
        // CallStyle notification to belong to an FGS; Telecom then grants foreground priority).
        runCatching {
            app.startForegroundService(Intent(app, HermesCallService::class.java))
        }.onFailure { Log.w(TAG, "call service start failed: ${it.message}") }

        val manager = CallsManager(app)
        callJob = scope.launch {
            try {
                if (!registered) {
                    manager.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE)
                    registered = true
                }
                val attrs = CallAttributesCompat(
                    "Hermes",
                    Uri.fromParts("sip", "hermes", null),
                    CallAttributesCompat.DIRECTION_OUTGOING,
                    CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
                    0,
                )
                Log.i(TAG, "addCall: placing self-managed call")
                manager.addCall(
                    callAttributes = attrs,
                    onAnswer = { callType ->
                        Log.i(TAG, "onAnswer type=$callType")
                        if (call.activate()) _state.value = call.state
                    },
                    onDisconnect = { cause ->
                        Log.i(TAG, "onDisconnect cause=${cause.code}")
                        call.end()
                        _state.value = CallState.DISCONNECTED
                    },
                    onSetActive = {
                        Log.i(TAG, "onSetActive")
                        if (call.activate()) _state.value = call.state
                    },
                    onSetInactive = {
                        Log.i(TAG, "onSetInactive")
                        call.setHeld(true)
                    },
                    block = {
                        controlScope = this
                        val scopeRef = this
                        activeJob = scope.launch {
                            val res = runCatching { scopeRef.setActive() }.getOrNull()
                            Log.i(TAG, "setActive result=$res")
                            if (res is CallControlResult.Success) {
                                if (call.activate()) _state.value = call.state
                                if (hangUpRequested) {
                                    runCatching {
                                        scopeRef.disconnect(DisconnectCause(DisconnectCause.LOCAL))
                                    }
                                }
                            } else {
                                lastError = "Could not activate the call"
                                runCatching {
                                    scopeRef.disconnect(DisconnectCause(DisconnectCause.ERROR))
                                }
                            }
                        }
                        muteJob = scope.launch {
                            try {
                                scopeRef.isMuted.collect { m ->
                                    Log.i(TAG, "telecom mute=$m")
                                    call.setMuted(m)
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "mute flow ended: ${e.message}")
                            }
                        }
                    },
                )
                Log.i(TAG, "addCall: session finished")
            } catch (e: Exception) {
                Log.e(TAG, "addCall failed", e)
                lastError = e.message ?: "Call failed"
                call.end()
            } finally {
                cleanup(app, call)
            }
        }
        return true
    }

    /** Hang up the active call (Telecom UI, notification action, Settings button, car template). */
    fun hangUp(@Suppress("UNUSED_PARAMETER") ctx: Context? = null) {
        hangUpRequested = true
        val s = controlScope
        if (s != null) {
            scope.launch {
                val res = runCatching {
                    s.disconnect(DisconnectCause(DisconnectCause.LOCAL))
                }.getOrNull()
                Log.i(TAG, "disconnect result=$res")
            }
        } else {
            // Still adding the call: end the voice side; the block disconnects once ready.
            session?.let {
                it.end()
                _state.value = CallState.DISCONNECTED
            }
        }
    }

    @Synchronized
    private fun cleanup(app: Context, call: CallSession) {
        runCatching { call.end() }
        if (session === call) {
            session = null
            _state.value = CallState.DISCONNECTED
            _muted.value = false
        }
        activeJob?.cancel()
        muteJob?.cancel()
        activeJob = null
        muteJob = null
        controlScope = null
        callJob = null
        hangUpRequested = false
        runCatching { app.stopService(Intent(app, HermesCallService::class.java)) }
        runCatching {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        }
        val mode = savedAudioMode
        savedAudioMode = null
        if (mode != null) {
            runCatching {
                val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null) am.mode = mode
            }
        }
        Log.i(TAG, "call cleaned up")
    }
}
