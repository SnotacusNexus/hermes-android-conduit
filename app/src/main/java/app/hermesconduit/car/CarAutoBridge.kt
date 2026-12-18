package app.hermesconduit.car

import android.app.Application
import android.content.Context
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.lifecycleScope
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.LocalLiveUi
import app.hermesconduit.ReplyReceiver
import app.hermesconduit.data.ConnectionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * State bridge between the Android Auto template screens (same process as the phone app) and the
 * live [ConduitViewModel]. Mirrors iOS CarPlay's coordinator-binding-to-AppState seam: the screens
 * read `vm.state` and call existing VM actions — no new business logic lives here.
 *
 * `ConduitViewModel.instance` is set by the VM's own init, so [acquire] returns the live VM when
 * the app is already running and otherwise constructs one (which restores saved credentials and
 * connects, the same pattern the notification receivers rely on). Everything is best-effort and
 * wrapped by the caller where the car host may be absent.
 */
object CarAutoBridge {
    private val lock = Any()

    @Volatile
    private var ownedVm: ConduitViewModel? = null

    /** Background scope for bridge-owned observers (process-lifetime singleton, never leaks the VM). */
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Returns the process's live VM or creates one (registering as `ConduitViewModel.instance`). */
    fun acquire(app: Application): ConduitViewModel {
        val vm = synchronized(lock) {
            ConduitViewModel.instance?.let { return@synchronized it }
            val created = ConduitViewModel(app)
            ConduitViewModel.instance ?: created.also { ownedVm = it }
        }
        mirrorLocalLive(vm)
        return vm
    }

    /** Application context from a [CarContext] (screen/service) → the bridge VM. */
    fun vm(carContext: CarContext): ConduitViewModel {
        val ctx = carContext.applicationContext ?: carContext
        val app = ctx as? Application ?: (ctx.applicationContext as? Application)
            ?: throw IllegalStateException("Hermes Conduit application context unavailable")
        return acquire(app)
    }

    // ---- Tier 0 vehicle telemetry (Android Auto CarInfo; docs/CONTRACT_VEHICLE_OBD.md §4.1) ----

    private val _vehicleTelemetry = MutableStateFlow(VehicleTelemetry())

    /** Latest CarInfo snapshot; survives while the phone screen is open (this bridge is a singleton). */
    val vehicleTelemetry: StateFlow<VehicleTelemetry> = _vehicleTelemetry.asStateFlow()

    @Volatile
    private var telemetryHelper: CarVehicleTelemetry? = null

    /** Registers CarInfo listeners once for the car session (idempotent). */
    fun startVehicleTelemetry(carContext: CarContext) {
        synchronized(lock) {
            if (telemetryHelper != null) return
            val helper = CarVehicleTelemetry(carContext)
            telemetryHelper = helper
            runCatching { helper.start() }
                .onFailure { e ->
                    telemetryHelper = null
                    _vehicleTelemetry.update {
                        it.copy(active = false, error = "Car telemetry: " + (e.message ?: e.javaClass.simpleName))
                    }
                }
        }
    }

    /** Removes the CarInfo listeners (CarAppService.onDestroy). */
    fun stopVehicleTelemetry() {
        synchronized(lock) {
            val helper = telemetryHelper
            telemetryHelper = null
            runCatching { helper?.stop() }
            _vehicleTelemetry.update { it.copy(active = false) }
        }
    }

    /** Re-fetch the car model profile (listeners are push-based; no network calls). */
    fun refreshVehicleTelemetry() {
        val helper = telemetryHelper ?: return
        runCatching { helper.refresh() }
    }

    internal fun updateVehicle(transform: (VehicleTelemetry) -> VehicleTelemetry) {
        _vehicleTelemetry.update(transform)
    }

    /** Calls [Screen.invalidate] when the CarInfo snapshot visibly changes; dies with the screen. */
    fun observeVehicle(screen: Screen) {
        runCatching {
            screen.lifecycleScope.launch(Dispatchers.Main.immediate) {
                vehicleTelemetry
                    .map { runCatching { it.signature() }.getOrDefault("") }
                    .distinctUntilChanged()
                    .collect {
                        runCatching { screen.invalidate() }
                    }
            }
        }
    }

    fun store(carContext: CarContext): ConnectionStore =
        ConnectionStore(carContext.applicationContext ?: carContext)

    fun store(ctx: Context): ConnectionStore = ConnectionStore(ctx.applicationContext ?: ctx)

    // ---- Local Live snapshot for the car voice screen (docs/CONTRACT_ANDROID_AUTO.md §3.5) ----

    private val _localLive = MutableStateFlow(LocalLiveUi())

    /** Latest Local Live state mirrored out of the VM, observed by [CarVoiceScreen]. */
    val localLive: StateFlow<LocalLiveUi> = _localLive.asStateFlow()

    @Volatile
    private var localLiveMirroredVm: ConduitViewModel? = null

    /** Mirrors `vm.state.localLive` into [localLive] once per VM (idempotent). */
    fun mirrorLocalLive(vm: ConduitViewModel) {
        synchronized(lock) {
            if (localLiveMirroredVm === vm) return
            localLiveMirroredVm = vm
            _localLive.value = vm.state.value.localLive
            bridgeScope.launch {
                vm.state
                    .map { it.localLive }
                    .distinctUntilChanged()
                    .collect { _localLive.value = it }
            }
        }
    }

    /** Calls [Screen.invalidate] when the Local Live state changes; dies with the screen. */
    fun observeLocalLive(screen: Screen) {
        runCatching {
            screen.lifecycleScope.launch(Dispatchers.Main.immediate) {
                localLive
                    .map { localLiveSignature(it) }
                    .distinctUntilChanged()
                    .collect {
                        runCatching { screen.invalidate() }
                    }
            }
        }
    }

    fun localLiveSignature(ll: LocalLiveUi): String = buildString {
        append(ll.statusLoaded).append('|').append(ll.available).append('|')
        append(ll.starting).append('|').append(ll.connected).append('|').append(ll.ready).append('|')
        append(ll.muted).append('|').append(ll.speaking).append('|').append(ll.error).append('|')
        append(ll.reason).append('|').append(ll.agentMode)
    }

    /**
     * "Listen on Android Auto" (Settings → Android Auto): once AA connects and the VM is connected,
     * start a Local Live call using the same VM path as the phone, without opening the phone screen.
     */
    fun listenOnAutoConnect(vm: ConduitViewModel) {
        runCatching {
            mirrorLocalLive(vm)
            bridgeScope.launch {
                // Wait for the connection AND the conduit_push capability probe (local-live).
                val st = withTimeoutOrNull(25000L) {
                    vm.state.first { it.connected && "local-live" in it.capabilities }
                } ?: return@launch
                if (st.localLive.connected || st.localLive.starting) return@launch
                vm.startLocalLiveForCar()
            }
        }
    }

    // ---- existing VM actions the car screens call ----

    fun requestOpenSession(vm: ConduitViewModel, sessionId: String) {
        runCatching { vm.requestOpenSession(sessionId) }
    }

    fun newSession(vm: ConduitViewModel) {
        runCatching { vm.newSession() }
    }

    /** Reply from the car conversation / notification path → `prompt.submit` on that session. */
    fun sendQuickReplyToSession(vm: ConduitViewModel, sessionId: String, text: String): Boolean =
        runCatching { vm.sendQuickReplyToSession(sessionId, text) }.getOrDefault(false)

    /** Talk shortcut: submit to the open chat or a fresh one. */
    fun sendCarPrompt(vm: ConduitViewModel, text: String): Boolean =
        runCatching { vm.sendCarPrompt(text) }.getOrDefault(false)

    // ---- Local Live controls (phone mic + phone audio; see docs/CONTRACT_ANDROID_AUTO.md §3.5) ----

    fun openLocalLive(vm: ConduitViewModel) {
        runCatching { vm.openLocalLive() }
    }

    fun refreshLocalLiveStatus(vm: ConduitViewModel) {
        runCatching { vm.refreshLocalLiveStatus() }
    }

    /** Car voice screen Listen / Talk "New voice chat": a car-initiated Local Live call (audio focus). */
    fun startLocalLive(vm: ConduitViewModel) {
        runCatching { vm.startLocalLiveForCar() }
    }

    /** Car-initiated start ("Listen on Android Auto"): keeps the phone call screen closed. */
    fun startLocalLiveForCar(vm: ConduitViewModel) {
        runCatching { vm.startLocalLiveForCar() }
    }

    fun toggleLocalLiveMute(vm: ConduitViewModel) {
        runCatching { vm.toggleLocalLiveMute() }
    }

    fun interruptLocalLive(vm: ConduitViewModel) {
        runCatching { vm.interruptLocalLive() }
    }

    fun stopLocalLive(vm: ConduitViewModel) {
        runCatching { vm.stopLocalLive() }
    }

    fun setLocalLiveAgentMode(vm: ConduitViewModel, on: Boolean) {
        runCatching { vm.setLocalLiveAgentMode(on) }
    }

    fun loadProfiles(vm: ConduitViewModel) {
        runCatching { vm.loadProfiles() }
    }

    /** Mark a car conversation read: clear its reply notification (if any). */
    fun markConversationRead(ctx: Context, sessionId: String?) {
        runCatching {
            NotificationManagerCompat.from(ctx).cancel(ReplyReceiver.notificationId(sessionId))
        }
    }

    // ---- template invalidation ----

    /**
     * Collects a cheap [signature] of the VM state and calls [Screen.invalidate] only when it
     * changes (streaming deltas don't change the signature, so the host isn't spammed). Tied to
     * the screen lifecycle — the collection dies with the screen and never leaks the VM.
     */
    fun observe(screen: Screen, vm: ConduitViewModel, signature: (ConduitUiState) -> String) {
        runCatching {
            screen.lifecycleScope.launch(Dispatchers.Main.immediate) {
                vm.state
                    .map { runCatching { signature(it) }.getOrDefault("") }
                    .distinctUntilChanged()
                    .collect {
                        runCatching { screen.invalidate() }
                    }
            }
        }
    }

    /** Snapshot signature for list screens (Talk / Chats / Jobs / Voice). No reply text crosses. */
    fun listSignature(s: ConduitUiState): String = buildString {
        append(s.connected).append('|').append(s.connecting).append('|')
        append(s.current?.id ?: "-").append('|').append(s.current?.title ?: "").append('|')
        append(s.sessions.joinToString(",") { "${it.id}:${it.title}:${it.running}:${it.messageCount}" }).append('|')
        append(s.pinned.sorted().joinToString(",")).append('|')
        append(s.cronJobs.joinToString(",") { "${it.id}:${it.name}:${it.schedule}:${it.lastStatus}:${it.enabled}" }).append('|')
        append(s.profiles.joinToString(",") { "${it.name}:${it.isDefault}" }).append('|')
        append(s.loadingProfiles).append('|')
        val ll = s.localLive
        append("${ll.available}:${ll.starting}:${ll.connected}:${ll.ready}:${ll.muted}:${ll.speaking}:${ll.agentMode}:${ll.error}")
    }

    /**
     * Signature for a conversation screen: changes when the open chat, busy flag, message count,
     * last message identity/streaming state or a completed reply text changes — not on each delta.
     */
    fun conversationSignature(s: ConduitUiState, sessionId: String?): String = buildString {
        val sid = sessionId?.takeIf { it.isNotBlank() } ?: s.current?.id ?: "-"
        val ms = s.messages.filter { it.role == "user" || it.role == "assistant" }
        val last = ms.lastOrNull()
        val tail = if (last != null && !last.streaming) last.text.hashCode() else 0
        append(sid).append('|').append(s.connected).append('|')
        append(s.current?.id == sid).append('|').append(s.busy).append('|')
        append(s.approval != null).append('|').append(s.clarify != null).append('|')
        append(ms.size).append('|').append(last?.key ?: "-").append('|').append(last?.streaming).append('|').append(tail)
    }
}
