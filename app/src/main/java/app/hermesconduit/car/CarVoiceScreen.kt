package app.hermesconduit.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import app.hermesconduit.LocalLiveUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Driver-safe voice states mirroring iOS `CarPlayVoiceState` (CarPlayVoiceStateMapping.swift):
 * Ready / Listening / Thinking / Speaking / Error. No transcript, reasoning or reply text ever
 * crosses this screen — the first row is the state, the other rows are the state's actions.
 */
enum class CarVoiceState { READY, LISTENING, THINKING, SPEAKING, ERROR }

/**
 * Maps [LocalLiveUi] to the five states like the iOS mapping
 * (docs/CONTRACT_ANDROID_AUTO.md §3.5): no call → Ready; starting / not ready → Thinking
 * ("Setting up the speech server…"); muted → Ready (muted); speaking → Speaking; else Listening;
 * error → Error.
 */
fun carVoiceStateOf(ll: LocalLiveUi): CarVoiceState = when {
    ll.error != null -> CarVoiceState.ERROR
    !ll.starting && !ll.connected -> CarVoiceState.READY
    ll.starting || !ll.ready -> CarVoiceState.THINKING
    ll.muted -> CarVoiceState.READY
    ll.speaking -> CarVoiceState.SPEAKING
    else -> CarVoiceState.LISTENING
}

/** Buttons per state, matching `CarPlayVoiceButton.buttons(for:controls:)` (no Classic resume). */
enum class CarVoiceButton { LISTEN, BROWSE, MUTE, UNMUTE, STOP, END }

fun carVoiceButtons(state: CarVoiceState, muted: Boolean, active: Boolean): List<CarVoiceButton> = when (state) {
    CarVoiceState.READY, CarVoiceState.ERROR ->
        if (active) listOf(if (muted) CarVoiceButton.UNMUTE else CarVoiceButton.MUTE, CarVoiceButton.END)
        else listOf(CarVoiceButton.LISTEN, CarVoiceButton.BROWSE)
    CarVoiceState.THINKING, CarVoiceState.LISTENING ->
        listOf(if (muted) CarVoiceButton.UNMUTE else CarVoiceButton.MUTE, CarVoiceButton.END)
    CarVoiceState.SPEAKING ->
        if (muted) listOf(CarVoiceButton.UNMUTE, CarVoiceButton.END)
        else listOf(CarVoiceButton.STOP, CarVoiceButton.END)
}

fun carVoiceButtonTitle(button: CarVoiceButton): String = when (button) {
    CarVoiceButton.LISTEN -> "Listen"
    CarVoiceButton.BROWSE -> "Browse"
    CarVoiceButton.MUTE -> "Mute"
    CarVoiceButton.UNMUTE -> "Unmute"
    CarVoiceButton.STOP -> "Stop"
    CarVoiceButton.END -> "End"
}

/**
 * Android Auto voice screen over Local Live: phone mic captures, phone audio answers, and this
 * template is the in-car control/state surface. Mirrors the CarPlay voice template — five states
 * and the per-state action policy — but never mentions Classic (its host mic can't hear the car).
 */
class CarVoiceScreen(carContext: CarContext) : Screen(carContext) {
    private val vm = CarAutoBridge.vm(carContext)
    private val store = CarAutoBridge.store(carContext)
    private val earcons = CarEarconPlayer()
    private var lastState: CarVoiceState? = carVoiceStateOf(CarAutoBridge.localLive.value)

    init {
        CarAutoBridge.mirrorLocalLive(vm)
        lastState = carVoiceStateOf(CarAutoBridge.localLive.value)
        if (vm.state.value.connected) CarAutoBridge.refreshLocalLiveStatus(vm)
        CarAutoBridge.observeLocalLive(this)
        // Earcons on Listening → Thinking and → Error when Status sounds is on.
        runCatching {
            lifecycleScope.launch(Dispatchers.Main.immediate) {
                CarAutoBridge.localLive.collect { ll ->
                    val next = carVoiceStateOf(ll)
                    val prev = lastState
                    if (prev != next) {
                        val earcon = carEarconFor(prev, next)
                        if (earcon != null && store.aaStatusSounds) earcons.play(earcon)
                        lastState = next
                    }
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val ll = vm.state.value.localLive
        val state = carVoiceStateOf(ll)
        val active = ll.starting || ll.connected
        val muted = ll.muted && active
        val list = ItemList.Builder()

        // First row: the state itself (never a transcript).
        val title: String
        val subtitle: String
        when (state) {
            CarVoiceState.READY -> if (muted) {
                title = "Ready (muted)"
                subtitle = "Microphone muted — tap Unmute to talk"
            } else {
                title = "Ready"
                subtitle = "Tap Listen to start a Local Live voice chat"
            }
            CarVoiceState.LISTENING -> {
                title = "Listening…"
                subtitle = "Speak now — phone mic, audio on the car speakers"
            }
            CarVoiceState.THINKING -> {
                title = "Thinking…"
                subtitle = "Setting up the speech server…"
            }
            CarVoiceState.SPEAKING -> {
                title = "Speaking…"
                subtitle = "Hermes is answering — tap Stop to interrupt"
            }
            CarVoiceState.ERROR -> {
                title = "Error"
                subtitle = ll.error?.takeIf { it.isNotBlank() } ?: "Something went wrong. See your phone."
            }
        }
        list.addItem(
            Row.Builder()
                .setTitle(title.take(60))
                .addText(subtitle.take(180))
                .build(),
        )

        carVoiceButtons(state, muted = muted, active = active).forEach { button ->
            list.addItem(
                carRow(carVoiceButtonTitle(button), carVoiceButtonDetail(button, ll.available, ll.reason)) {
                    when (button) {
                        CarVoiceButton.LISTEN -> {
                            if (ll.available) {
                                CarAutoBridge.startLocalLive(vm)
                            } else {
                                CarAutoBridge.refreshLocalLiveStatus(vm)
                                CarToast.makeText(
                                    carContext,
                                    ll.reason.ifBlank { "Local Live is not available — see your phone" },
                                    CarToast.LENGTH_LONG,
                                ).show()
                            }
                        }
                        CarVoiceButton.BROWSE -> runCatching { screenManager.pop() }
                        CarVoiceButton.MUTE, CarVoiceButton.UNMUTE ->
                            CarAutoBridge.toggleLocalLiveMute(vm)
                        CarVoiceButton.STOP -> CarAutoBridge.interruptLocalLive(vm)
                        CarVoiceButton.END -> {
                            CarAutoBridge.stopLocalLive(vm)
                            runCatching { screenManager.pop() }
                        }
                    }
                    runCatching { invalidate() }
                },
            )
        }

        if (!ll.available && ll.statusLoaded && ll.reason.isNotBlank() && state != CarVoiceState.ERROR) {
            list.addItem(carRow("Local Live", ll.reason.take(120)))
        }

        return ListTemplate.Builder()
            .setTitle("Voice")
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }
}

private fun carVoiceButtonDetail(
    button: CarVoiceButton,
    available: Boolean,
    reason: String,
): String = when (button) {
    CarVoiceButton.LISTEN ->
        if (available) "Start a Local Live voice chat (phone mic + phone audio)"
        else "Local Live status: " + reason.ifBlank { "checking…" }
    CarVoiceButton.BROWSE -> "Back to Hermes"
    CarVoiceButton.MUTE, CarVoiceButton.UNMUTE -> "Phone microphone"
    CarVoiceButton.STOP -> "Stop the spoken reply and listen"
    CarVoiceButton.END -> "End the call"
}
