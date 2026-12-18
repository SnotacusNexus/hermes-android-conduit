package app.hermesconduit.call

/** Lifecycle of a "Call Hermes" Telecom call. */
enum class CallState { DISCONNECTED, CONNECTING, ACTIVE }

/**
 * Pure state machine behind the self-managed "Call Hermes" call (docs/CONTRACT_ANDROID_AUTO.md
 * §3.5 / Phase 3): DISCONNECTED → CONNECTING → ACTIVE → DISCONNECTED, with user mute, Telecom
 * hold (onSetInactive) and the Local Live voice mapping kept testable without Android.
 *
 * Wiring:
 * - [start] places the call and starts Local Live (via [onVoiceStart]).
 * - [setMuted] / [toggleMute] map the Telecom/AA in-call mute button to Local Live's mic mute.
 * - [setHeld] mutes the mic while Telecom holds the call (e.g. an incoming SIM call) and restores
 *   the user's mute choice afterwards; effective mute = user mute OR held.
 * - [end] hangs up and ends Local Live (via [onVoiceStop]); idempotent.
 */
class CallSession(
    private val onVoiceStart: () -> Unit = {},
    private val onVoiceStop: () -> Unit = {},
    private val onMuteChanged: (Boolean) -> Unit = {},
) {
    var state: CallState = CallState.DISCONNECTED
        private set

    /** User mute state (Telecom / Android Auto in-call mute). */
    var muted: Boolean = false
        private set

    /** True while Telecom asked the app to hold the call (`onSetInactive`). */
    var held: Boolean = false
        private set

    /** Mute value sent to Local Live: user mute or held. */
    val effectiveMuted: Boolean get() = muted || held

    val active: Boolean get() = state != CallState.DISCONNECTED

    private var lastSentMute: Boolean? = null

    /** Place the call and start the Local Live voice conversation. */
    fun start(): Boolean {
        if (state != CallState.DISCONNECTED) return false
        state = CallState.CONNECTING
        muted = false
        held = false
        lastSentMute = false
        onVoiceStart()
        return true
    }

    /** Telecom reports the call is active (outgoing call connected, or an incoming call answered). */
    fun activate(): Boolean {
        if (state != CallState.CONNECTING) return false
        state = CallState.ACTIVE
        return true
    }

    /** Absolute mute from Telecom/AA. No-op when not in a call or unchanged. */
    fun setMuted(value: Boolean) {
        if (state == CallState.DISCONNECTED) return
        if (muted == value) return
        muted = value
        emitMute()
    }

    fun toggleMute() = setMuted(!muted)

    /** Hold from Telecom (`onSetInactive` / `onSetActive`): pauses the mic without losing user mute. */
    fun setHeld(value: Boolean) {
        if (state != CallState.ACTIVE) return
        if (held == value) return
        held = value
        emitMute()
    }

    /** End the call from either side and stop Local Live. */
    fun end(): Boolean {
        if (state == CallState.DISCONNECTED) return false
        state = CallState.DISCONNECTED
        muted = false
        held = false
        lastSentMute = null
        onVoiceStop()
        return true
    }

    private fun emitMute() {
        val effective = effectiveMuted
        if (lastSentMute == effective) return
        lastSentMute = effective
        onMuteChanged(effective)
    }
}
