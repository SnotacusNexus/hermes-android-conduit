package app.hermesconduit.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.lifecycle.lifecycleScope
import app.hermesconduit.call.CallState
import app.hermesconduit.call.HermesCalls
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.model.SessionRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Builds a title/status-only row (never reply text — driver-safety rule from the design doc). */
internal fun carRow(title: String, subtitle: String = "", onClick: (() -> Unit)? = null): Row {
    val b = Row.Builder().setTitle(title.take(60))
    if (subtitle.isNotBlank()) b.addText(subtitle.take(120))
    if (onClick != null) b.setOnClickListener { onClick() }
    return b.build()
}

private fun sourceLabel(source: String): String = when (source.trim().lowercase()) {
    "voice" -> "Voice"
    "cron" -> "Cron"
    "telegram", "discord", "slack" -> source.trim().replaceFirstChar { it.uppercase() }
    else -> "Chat"
}

/**
 * Root Android Auto screen: a four-row list mirroring CarPlay's tabs (Talk / Chats / Jobs / Voice).
 * With "Choose a chat first" on, Chats leads (CarPlay root order).
 */
class CarHomeScreen(carContext: CarContext) : Screen(carContext) {
    private val vm = CarAutoBridge.vm(carContext)
    private val store = ConnectionStore(carContext.applicationContext ?: carContext)

    init {
        CarAutoBridge.observe(this, vm) { CarAutoBridge.listSignature(it) }
    }

    override fun onGetTemplate(): Template {
        val st = vm.state.value
        val talk = carRow("Talk", "New voice chat, continue, shortcuts") { screenManager.push(CarTalkScreen(carContext)) }
        val chats = carRow(
            "Chats",
            if (st.sessions.isEmpty()) "Pinned and recent chats" else "${st.sessions.size} chats · pinned + recent",
        ) { screenManager.push(CarChatsScreen(carContext)) }
        val jobs = carRow(
            "Jobs",
            "Running chats and scheduled jobs",
        ) { screenManager.push(CarJobsScreen(carContext)) }
        val voice = carRow(
            "Voice",
            "Mode: " + voiceModeLabel(store.aaVoiceMode) + " · agent mode",
        ) { screenManager.push(CarVoicePickScreen(carContext)) }
        val vehicle = carRow(
            "Vehicle",
            "Car telemetry (read-only) — model, speed, fuel, range, odometer",
        ) { screenManager.push(CarVehicleScreen(carContext)) }
        val items = if (store.aaChooseChatFirst) listOf(chats, talk, jobs, voice, vehicle)
        else listOf(talk, chats, jobs, voice, vehicle)
        val list = ItemList.Builder().apply { items.forEach { addItem(it) } }.build()
        return ListTemplate.Builder()
            .setTitle("Hermes")
            .setHeaderAction(Action.APP_ICON)
            .setSingleList(list)
            .build()
    }
}

private fun voiceModeLabel(mode: String): String =
    if (mode == "classic") "Classic" else "Local Live"

/**
 * Talk: "New voice chat" (Local Live over the phone mic), "Continue" = the chat that's open
 * on the phone, then up to 8 shortcut rows from Settings → Android Auto.
 */
class CarTalkScreen(carContext: CarContext) : Screen(carContext) {
    private val vm = CarAutoBridge.vm(carContext)
    private val store = ConnectionStore(carContext.applicationContext ?: carContext)

    init {
        CarAutoBridge.observe(this, vm) { CarAutoBridge.listSignature(it) }
        if (vm.state.value.connected) CarAutoBridge.refreshLocalLiveStatus(vm)
        runCatching {
            lifecycleScope.launch(Dispatchers.Main.immediate) {
                HermesCalls.state.collect { runCatching { invalidate() } }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val st = vm.state.value
        val ll = st.localLive
        val list = ItemList.Builder()

        if (ll.starting || ll.connected || ll.error != null) {
            val status = when {
                ll.starting -> "Starting…"
                ll.error != null -> "Error"
                ll.speaking -> "Speaking"
                ll.muted -> "Muted"
                ll.ready -> "Listening"
                ll.connected -> "Connected"
                else -> "Idle"
            }
            list.addItem(
                carRow(
                    "Local Live · $status",
                    ll.error ?: "Phone mic + phone audio (state on your phone)",
                ) {
                    screenManager.push(CarVoiceScreen(carContext))
                },
            )
        }

        val callState = HermesCalls.state.value
        val callMuted = HermesCalls.muted.value
        list.addItem(
            carRow(
                "Call Hermes",
                when (callState) {
                    CallState.ACTIVE -> "Call active" + (if (callMuted) " · muted" else "") + " — in-call UI on Android Auto"
                    CallState.CONNECTING -> "Placing call…"
                    CallState.DISCONNECTED ->
                        if (!st.connected) "Connecting…"
                        else if (ll.available) "Telecom call with car mic — answer starts Local Live voice"
                        else "Local Live status: " + (ll.reason.ifBlank { "checking…" })
                },
            ) {
                when {
                    callState != CallState.DISCONNECTED -> {
                        HermesCalls.hangUp(carContext)
                        CarToast.makeText(carContext, "Hanging up", CarToast.LENGTH_SHORT).show()
                    }
                    !st.connected -> CarToast.makeText(carContext, "Not connected", CarToast.LENGTH_SHORT).show()
                    else -> {
                        val ok = HermesCalls.placeCall(carContext)
                        CarToast.makeText(
                            carContext,
                            if (ok) "Calling Hermes" else "Call already active",
                            CarToast.LENGTH_SHORT,
                        ).show()
                    }
                }
                runCatching { invalidate() }
            },
        )

        list.addItem(
            carRow(
                "New voice chat",
                if (!st.connected) "Connecting…"
                else if (ll.available) "Start a Local Live voice chat"
                else "Local Live status: " + (ll.reason.ifBlank { "checking…" }),
            ) {
                if (!st.connected) {
                    CarToast.makeText(carContext, "Not connected", CarToast.LENGTH_SHORT).show()
                } else if (ll.available) {
                    screenManager.push(CarVoiceScreen(carContext))
                    CarAutoBridge.startLocalLive(vm)
                } else {
                    screenManager.push(CarVoiceScreen(carContext))
                    CarAutoBridge.refreshLocalLiveStatus(vm)
                    CarToast.makeText(carContext, "Local Live is not available — see your phone", CarToast.LENGTH_LONG).show()
                }
            },
        )

        st.current?.let { cur ->
            list.addItem(
                carRow("Continue", cur.title.trim().ifBlank { "Current chat" }) {
                    // CarPlay's Continue row: talk in the chat that's open on the phone.
                    if (ll.available) {
                        screenManager.push(CarVoiceScreen(carContext))
                        CarAutoBridge.startLocalLive(vm)
                    } else {
                        screenManager.push(ConversationScreen(carContext, cur.id))
                    }
                },
            )
        }

        val shortcuts = store.aaShortcuts
        if (shortcuts.isEmpty()) {
            list.addItem(
                carRow("Shortcuts", "Add them on your phone in Settings → Android Auto"),
            )
        } else {
            shortcuts.forEach { sc ->
                list.addItem(
                    carRow(sc.title, "Shortcut") {
                        val ok = CarAutoBridge.sendCarPrompt(vm, sc.prompt)
                        CarToast.makeText(
                            carContext,
                            if (ok) "Sent to Hermes" else "Not connected — open Conduit",
                            CarToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }

        return ListTemplate.Builder()
            .setTitle("Talk")
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }
}

/** Chats: New chat + pinned then recent unarchived chats (≤ 11 + New = 12 rows, CarPlay cap). */
class CarChatsScreen(carContext: CarContext) : Screen(carContext) {
    private val vm = CarAutoBridge.vm(carContext)

    init {
        CarAutoBridge.observe(this, vm) { CarAutoBridge.listSignature(it) }
    }

    override fun onGetTemplate(): Template {
        val st = vm.state.value
        val list = ItemList.Builder()
        list.addItem(
            carRow("New chat", if (st.connected) "Start a new Hermes chat" else "Connecting…") {
                if (!st.connected) {
                    CarToast.makeText(carContext, "Not connected", CarToast.LENGTH_SHORT).show()
                } else {
                    CarAutoBridge.newSession(vm)
                    screenManager.push(ConversationScreen(carContext, null))
                }
            },
        )
        val pinned = st.pinned
        val ordered = st.sessions.filter { it.id in pinned } + st.sessions.filter { it.id !in pinned }
        ordered.take(11).forEach { row ->
            list.addItem(chatRow(row, pinned = row.id in pinned, running = row.running) {
                CarAutoBridge.requestOpenSession(vm, row.id)
                screenManager.push(ConversationScreen(carContext, row.id))
            })
        }
        return ListTemplate.Builder()
            .setTitle("Chats")
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }
}

private fun chatRow(row: SessionRow, pinned: Boolean, running: Boolean, onClick: () -> Unit): Row {
    val detail = buildString {
        append(sourceLabel(row.source))
        if (row.messageCount > 0) append(" · ").append(row.messageCount).append(" messages")
        if (pinned) append(" · Pinned")
        if (running) append(" · Running")
    }
    return carRow(row.title.trim().ifBlank { "Untitled chat" }, detail, onClick)
}

/**
 * Jobs: Android has no VoiceBackgroundJob, so this is the honest stand-in — chats with a turn
 * running now plus the host's scheduled (cron) jobs with their last status. Empty: "No voice jobs".
 */
class CarJobsScreen(carContext: CarContext) : Screen(carContext) {
    private val vm = CarAutoBridge.vm(carContext)

    init {
        CarAutoBridge.observe(this, vm) { CarAutoBridge.listSignature(it) }
    }

    override fun onGetTemplate(): Template {
        val st = vm.state.value
        val list = ItemList.Builder()
        val running = st.sessions.filter { it.running }
        running.forEach { row ->
            list.addItem(chatRow(row, pinned = false, running = true) {
                CarAutoBridge.requestOpenSession(vm, row.id)
                screenManager.push(ConversationScreen(carContext, row.id))
            })
        }
        st.cronJobs.forEach { job ->
            val status = job.lastStatus?.trim()?.ifBlank { null } ?: if (job.enabled) "Scheduled" else "Paused"
            val detail = listOfNotNull(
                "Cron",
                job.schedule.trim().ifBlank { null },
                status.take(24),
            ).joinToString(" · ")
            list.addItem(carRow(job.name.trim().ifBlank { "Scheduled job" }, detail))
        }
        if (running.isEmpty() && st.cronJobs.isEmpty()) {
            list.setNoItemsMessage("No voice jobs")
        }
        return ListTemplate.Builder()
            .setTitle("Jobs")
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }
}

/**
 * Voice: Android has Classic (host-side push-to-talk — the host mic records) and Local Live
 * (phone mic). Selecting a mode saves it like Settings; the Local Live agent-mode toggle and a
 * read-only profile row (single connection — profile switching stays on the phone).
 */
class CarVoicePickScreen(carContext: CarContext) : Screen(carContext) {
    private val vm = CarAutoBridge.vm(carContext)
    private val store = ConnectionStore(carContext.applicationContext ?: carContext)

    init {
        CarAutoBridge.observe(this, vm) { CarAutoBridge.listSignature(it) }
        CarAutoBridge.refreshLocalLiveStatus(vm)
        CarAutoBridge.loadProfiles(vm)
    }

    override fun onGetTemplate(): Template {
        val st = vm.state.value
        val mode = store.aaVoiceMode
        val ll = st.localLive
        val list = ItemList.Builder()

        list.addItem(
            carRow(
                "Voice controls (Local Live)",
                if (!st.connected) "Connecting…"
                else if (ll.available) "Talk, mute, stop, end — phone mic + phone audio"
                else "Local Live status: " + (ll.reason.ifBlank { "checking…" }),
            ) {
                screenManager.push(CarVoiceScreen(carContext))
                if (st.connected && ll.available) CarAutoBridge.startLocalLive(vm)
                else CarAutoBridge.refreshLocalLiveStatus(vm)
            },
        )

        list.addItem(
            carRow(
                (if (mode == "local_live") "✓ Local Live" else "Local Live"),
                "Phone mic + phone audio — the mode that hears you in the car",
            ) {
                store.aaVoiceMode = "local_live"
                invalidate()
                CarToast.makeText(carContext, "Voice mode: Local Live", CarToast.LENGTH_SHORT).show()
            },
        )
        list.addItem(
            carRow(
                (if (mode == "classic") "✓ Classic" else "Classic"),
                "Not usable in the car — Classic records on the Hermes host mic, not the phone",
            ) {
                store.aaVoiceMode = "classic"
                invalidate()
                CarToast.makeText(carContext, "Voice mode: Classic (phone screen only)", CarToast.LENGTH_SHORT).show()
            },
        )

        val canToggleAgent = !ll.connected && !ll.starting
        val agentToggle = Toggle.Builder(Toggle.OnCheckedChangeListener { checked ->
            CarAutoBridge.setLocalLiveAgentMode(vm, checked)
            runCatching { invalidate() }
        }).setChecked(ll.agentMode).setEnabled(canToggleAgent).build()
        list.addItem(
            Row.Builder()
                .setTitle("Local Live agent mode")
                .addText(
                    if (canToggleAgent) "Let Local Live answer with the Hermes agent tools (front model required)"
                    else "Available when no Local Live call is running",
                )
                .setToggle(agentToggle)
                .build(),
        )

        val profiles = st.profiles
        val def = profiles.firstOrNull { it.isDefault } ?: profiles.firstOrNull()
        val profileText = when {
            def != null -> def.displayName.ifBlank { def.name } +
                (if (profiles.size > 1) " · ${profiles.size} profiles on the host — switch on your phone" else "")
            st.loadingProfiles -> "Loading…"
            else -> "Default · single connection — profile switching is on your phone"
        }
        list.addItem(
            carRow("Profile", profileText) {
                CarAutoBridge.loadProfiles(vm)
                CarToast.makeText(carContext, "Profile switching is on your phone", CarToast.LENGTH_SHORT).show()
            },
        )

        return ListTemplate.Builder()
            .setTitle("Voice")
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }
}
