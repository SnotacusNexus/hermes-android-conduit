package app.hermesconduit.phone

import android.content.Context
import android.os.Build
import app.hermesconduit.HermesConnectionService
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.net.ApiException
import app.hermesconduit.net.DeviceChannel
import app.hermesconduit.net.HermesApi
import app.hermesconduit.net.apiErrorDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What Settings → Phone sync shows. */
data class PhoneSyncStatus(
    val running: Boolean = false,
    val state: String = "Off",
    val detail: String = "",
    val deviceId: String = "",
    val kid: String = "",
    val lastSyncAt: Long = 0L,
    val batches: Int = 0,
    val calendars: Int = 0,
    val events: Int = 0,
    val contacts: Int = 0,
    val alarms: Int = 0,
    val lastError: String = "",
)

/**
 * The Android side of the sealed /phone/… sync (conduit_push phone_store.py,
 * contract phone-v1-contract.md): registers an X25519 key, uploads sealed
 * batches of status, calendars/events, contacts and alarms, and polls the
 * sealed exchange for calendar and alarm changes Hermes queued, reporting
 * each outcome back.
 *
 * Runs in the foreground connection service while Settings → Phone sync is
 * on: first pass on start, then every 10 minutes and on app foreground /
 * explicit "Sync now" (wake signal).
 */
object PhoneSync {
    private const val BASE = "/api/plugins/conduit_push/phone"
    private const val SYNC_EVERY_MS = 10 * 60_000L
    private const val ERROR_DELAY_MS = 30_000L
    private const val PAUSE_DELAY_MS = 5 * 60_000L
    private const val FULL_SYNC_EVERY_MS = 24 * 60 * 60_000L
    private const val STATUS_REFRESH_MS = 15 * 60_000L

    private val _status = MutableStateFlow(PhoneSyncStatus())
    val status = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var job: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var lastContext: Context? = null

    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

    // ------------------------------------------------------------------ lifecycle

    fun sync(ctx: Context, recheck: Boolean = false) {
        val app = ctx.applicationContext
        lastContext = app
        synchronized(lock) {
            val store = ConnectionStore(app)
            val enabled = store.phoneSyncEnabled
            val signedIn = store.hasCredentials()
            val serviceUp = HermesConnectionService.isRunning
            val want = enabled && signedIn && serviceUp
            val id = DeviceChannel.deviceId(app)
            if (!want) {
                job?.cancel()
                job = null
                val state = when {
                    !enabled -> "Off"
                    !signedIn -> "Off — sign in to Hermes first"
                    else -> "Off — connect to Hermes to start"
                }
                _status.value = PhoneSyncStatus(
                    running = false, state = state, deviceId = id, kid = currentKid(store),
                )
                return
            }
            val existing = job
            if (existing != null && existing.isActive && !recheck) return
            existing?.cancel()
            job = scope.launch { runLoop(app) }
        }
    }

    fun onServiceStart(ctx: Context) = sync(ctx)

    fun onServiceStop() {
        synchronized(lock) {
            job?.cancel()
            job = null
            val app = lastContext
            _status.value = PhoneSyncStatus(
                running = false, state = "Off — connect to Hermes to start",
                deviceId = _status.value.deviceId, kid = app?.let { currentKid(ConnectionStore(it)) } ?: "",
            )
        }
    }

    /** Wake the loop now (app foreground / Sync now), when it is running. */
    fun requestSync() {
        wake.trySend(Unit)
    }

    private suspend fun runLoop(app: Context) {
        val store = ConnectionStore(app)
        val deviceId = DeviceChannel.deviceId(app)
        var api: HermesApi? = null
        var loggedIn = false
        var pausedLong = false
        try {
            while (currentCoroutineContext().isActive) {
                pausedLong = false
                try {
                    val client = api ?: HermesApi(
                        store.baseUrl, store.token, ConnectionStore.parseExtraHeaders(store.extraHeaders),
                    ).also {
                        api = it
                        loggedIn = false
                    }
                    if (!loggedIn && store.username.isNotBlank() && store.password.isNotEmpty()) {
                        client.loginPassword(store.username, store.password, timeoutMs = 15_000)
                        loggedIn = true
                    }
                    val summary = pass(app, store, client, deviceId)
                    _status.value = PhoneSyncStatus(
                        running = true,
                        state = "Synced",
                        detail = summary,
                        deviceId = deviceId,
                        kid = currentKid(store),
                        lastSyncAt = System.currentTimeMillis(),
                        batches = loadState(store).batches,
                        calendars = loadState(store).lastCalendars,
                        events = loadState(store).lastEvents,
                        contacts = loadState(store).lastContacts,
                        alarms = loadState(store).lastAlarms,
                        lastError = "",
                    )
                    withTimeoutOrNull(SYNC_EVERY_MS) { wake.receive() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val status = (e as? ApiException)?.status ?: 0
                    val detail = if (e is ApiException) apiErrorDetail(e) else (e.message ?: e.javaClass.simpleName)
                    if (status == 401 || status == 403) {
                        loggedIn = false
                        api = null
                    }
                    if (status == 409) {
                        // Host lost or replaced this device's key (or refused a seal): register again.
                        if (detail.contains("key", ignoreCase = true)) {
                            clearKeyring(store)
                            val state = loadState(store)
                            state.clearSent()
                            saveState(store, state)
                        }
                    }
                    val pluginMissing = status == 404 || status == 405
                    if (pluginMissing) pausedLong = true
                    val cur = loadState(store)
                    _status.value = PhoneSyncStatus(
                        running = true,
                        state = if (pluginMissing) "Paused — update the Conduit plugin on this host" else "Error — retrying",
                        detail = detail.take(200),
                        deviceId = deviceId,
                        kid = currentKid(store),
                        lastSyncAt = cur.lastSyncAt,
                        batches = cur.batches,
                        calendars = cur.lastCalendars,
                        events = cur.lastEvents,
                        contacts = cur.lastContacts,
                        alarms = cur.lastAlarms,
                        lastError = detail.take(300),
                    )
                    if (pausedLong) {
                        withTimeoutOrNull(PAUSE_DELAY_MS) { wake.receive() }
                    } else {
                        withTimeoutOrNull(ERROR_DELAY_MS) { wake.receive() }
                    }
                }
            }
        } finally {
            // Nothing to clean up; status is updated by sync()/onServiceStop().
        }
    }

    // ------------------------------------------------------------------ one pass

    private suspend fun pass(app: Context, store: ConnectionStore, client: HermesApi, deviceId: String): String {
        val state = loadState(store)
        val (key, hostPending) = ensureKey(client, deviceId, store, state)
        saveState(store, state)
        val sources = PhoneSyncSources(app)
        val nowMs = System.currentTimeMillis()
        val zone = runCatching { ZoneId.systemDefault() }.getOrElse { java.time.ZoneOffset.UTC }
        val full = state.lastFullSync == 0L || nowMs - state.lastFullSync > FULL_SYNC_EVERY_MS

        val readsCalendar = sources.canReadCalendar()
        val writesCalendar = sources.canWriteCalendar()
        val readsContacts = sources.canReadContacts()
        val sharing = buildJsonObject {
            put("calendar", if (readsCalendar) "full" else "off")
            put("calendar_read_only", if (readsCalendar) !writesCalendar else false)
            put("reminders", false)
            put("reminders_read_only", false)
            put("details", false)
            put("attendee_emails", false)
            put("status", true)
            put("focus", false)
            put("auto_add", false)
            put("alarms", true)
            put("contacts", readsContacts)
            put("shortcuts", false)
            put("shortcuts_auto", false)
            put("contacts_edit", false)
            put("photos", false)
            put("turn_status", false)
            put("voice_readers", buildJsonArray { })
            put("other_profiles", false)
            put("past_days", 7)
            put("future_days", 60)
        }

        val batch = LinkedHashMap<String, JsonElement>()
        var newEventHashes = state.eventHashes
        var newCalendarsHash = ""
        var newContactsHash = ""
        var newAlarmsHash = ""
        var newStatusHash = ""
        var statusSent = false
        var localCalendars = state.lastCalendars
        var localEvents = state.lastEvents
        var localContacts = state.lastContacts
        var localAlarms = state.lastAlarms

        // Calendars
        if (readsCalendar) {
            val calendars = sources.calendars()
            localCalendars = calendars.size
            val hash = hashJson(JsonArray(calendars))
            if (full || hash != state.calendarsHash) {
                batch["calendars"] = JsonArray(calendars)
            }
            newCalendarsHash = hash
        }

        // Events (past 7 days to next 61 days, like iOS)
        if (readsCalendar) {
            val today = java.time.LocalDate.now(zone)
            val fromMs = today.minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
            val toMs = today.plusDays(61).atStartOfDay(zone).toInstant().toEpochMilli()
            val events = sources.events(fromMs, toMs)
            localEvents = events.size
            val hashes = LinkedHashMap<String, String>()
            val upserts = ArrayList<JsonObject>()
            for (ev in events) {
                val id = ev["id"]?.jsonPrimitive?.contentOrNull ?: continue
                val hash = hashJson(ev)
                hashes[id] = hash
                if (full || state.eventHashes[id] != hash) upserts.add(ev)
            }
            val deletes = ArrayList<String>()
            if (!full && events.size < 4000) {
                for (id in state.eventHashes.keys) {
                    if (!hashes.containsKey(id)) deletes.add(id)
                }
            }
            if (full || upserts.isNotEmpty() || deletes.isNotEmpty()) {
                batch["events"] = buildJsonObject {
                    put("full", full)
                    put("from", isoFmt.format(Instant.ofEpochMilli(fromMs).atZone(zone)))
                    put("to", isoFmt.format(Instant.ofEpochMilli(toMs).atZone(zone)))
                    put("upsert", JsonArray(upserts))
                    put("delete", buildJsonArray { deletes.forEach { add(JsonPrimitive(it)) } })
                }
            }
            newEventHashes = hashes
        } else {
            newEventHashes = emptyMap()
        }

        // Status
        val statusObj = sources.status()
        val comparableMap = LinkedHashMap<String, JsonElement>()
        for ((k, v) in statusObj) {
            if (k == "at") continue
            if (k == "battery") {
                val b = v.jsonPrimitive.contentOrNull?.toDoubleOrNull() ?: continue
                comparableMap[k] = JsonPrimitive(if (b > 0.2) Math.floor(b * 20.0) / 20.0 else b)
            } else {
                comparableMap[k] = v
            }
        }
        val statusHash = hashJson(JsonObject(comparableMap))
        val stale = state.statusSentAt == 0L || nowMs - state.statusSentAt > STATUS_REFRESH_MS
        if (full || statusHash != state.statusHash || stale) {
            batch["status"] = statusObj
            newStatusHash = statusHash
            statusSent = true
        } else {
            newStatusHash = state.statusHash
        }

        // Alarms (next system alarm + alarms Hermes set)
        run {
            val alarms = sources.alarms()
            localAlarms = alarms.size
            val hash = hashJson(JsonArray(alarms))
            if (full || hash != state.alarmsHash) {
                batch["alarms"] = JsonArray(alarms)
            }
            newAlarmsHash = hash
        }

        // Contacts
        if (readsContacts) {
            val contacts = sources.contacts()
            localContacts = contacts.size
            val hash = hashJson(JsonArray(contacts))
            if (full || hash != state.contactsHash) {
                batch["contacts"] = JsonArray(contacts)
            }
            newContactsHash = hash
        } else {
            newContactsHash = ""
        }

        var pending = hostPending ?: 0
        var summary = if (batch.isEmpty()) "No changes to send" else ""

        if (batch.isNotEmpty()) {
            val batchId = randomHex(32)
            batch["batch_id"] = JsonPrimitive(batchId)
            batch["sent_at"] = JsonPrimitive(isoFmt.format(Instant.ofEpochMilli(nowMs).atZone(zone)))
            batch["time_zone"] = JsonPrimitive(sources.timeZoneId())
            batch["sharing"] = sharing
            val envelope = PhoneSyncCrypto.ingestEnvelope(JsonObject(batch), key, deviceId, batchId)
            val res = client.post("$BASE/ingest", envelope, timeoutMs = 90_000)
                ?: throw IllegalStateException("No answer from /phone/ingest")
            pending = res["pending"]?.jsonPrimitive?.intOrNull ?: 0
            state.eventHashes = newEventHashes
            state.calendarsHash = newCalendarsHash
            state.contactsHash = newContactsHash
            state.alarmsHash = newAlarmsHash
            state.statusHash = newStatusHash
            if (statusSent) state.statusSentAt = nowMs
            if (full) state.lastFullSync = nowMs
            state.batches += 1
            state.lastIngest = nowMs
            state.lastCalendars = localCalendars
            state.lastEvents = localEvents
            state.lastContacts = localContacts
            state.lastAlarms = localAlarms
            val sentCounts = buildString {
                append("sent events=").append(res["events"]?.jsonPrimitive?.intOrNull ?: 0)
                append(" contacts=").append(res["contacts"]?.jsonPrimitive?.intOrNull ?: 0)
                append(" deleted=").append(res["deleted"]?.jsonPrimitive?.intOrNull ?: 0)
            }
            summary = sentCounts
            saveState(store, state)
        }

        // Exchange: report outcomes, pick up pending changes, apply, and report again.
        if (pending > 0 || state.unreported.isNotEmpty()) {
            val changed = exchangeLoop(client, key, deviceId, sources, store, state)
            if (changed.isNotBlank()) {
                summary = if (summary.isBlank()) changed else "$summary · $changed"
            }
        }

        state.lastSyncAt = System.currentTimeMillis()
        saveState(store, state)
        return summary.ifBlank { "Up to date" }
    }

    // ------------------------------------------------------------------ key

    private suspend fun ensureKey(client: HermesApi, deviceId: String, store: ConnectionStore,
                                  state: SyncState): Pair<PhoneSyncCrypto.SessionKey, Int?> {
        val statusRes = client.get("$BASE/status?device_id=$deviceId", timeoutMs = 20_000)
        val generation = statusRes?.str("generation")
        val device = statusRes?.obj("device")
        val hostKid = device?.str("kid")
        if (generation != null && state.generation != null && generation != state.generation) {
            state.clearSent()
        }
        state.generation = generation ?: state.generation
        val saved = loadKeyring(store)
        if (saved != null && saved.key.kid == hostKid) {
            return saved.key to device?.int("pending")
        }
        val priv = PhoneSyncCrypto.newPrivateKey()
        val pub = PhoneSyncCrypto.publicKey(priv)
        val body = buildJsonObject {
            put("device_id", deviceId)
            put("device_name", (Build.MODEL ?: "Android Phone").take(60))
            put("public_key", PhoneSyncCrypto.b64u(pub))
        }
        val answer = client.post("$BASE/key", body, timeoutMs = 20_000)
            ?: throw IllegalStateException("No answer from /phone/key")
        val hostPublic = answer.str("host_public_key")
            ?: throw IllegalStateException("The host didn't return a key")
        val kid = answer.str("kid") ?: throw IllegalStateException("The host didn't return a key id")
        val key = PhoneSyncCrypto.agree(priv, deviceId, hostPublic, kid)
        saveKeyring(store, Keyring(priv, key))
        state.clearSent()
        state.unreported = emptyList()
        state.answered = emptyMap()
        state.generation = answer.str("generation") ?: generation
        saveState(store, state)
        return key to null
    }

    private data class Keyring(val privateKey: ByteArray, val key: PhoneSyncCrypto.SessionKey)

    private fun loadKeyring(store: ConnectionStore): Keyring? {
        val raw = store.phoneSyncKeyring
        if (raw.isBlank()) return null
        return runCatching {
            val obj = Json.parseToJsonElement(raw) as JsonObject
            val priv = PhoneSyncCrypto.unb64u(obj.str("priv") ?: return null)
            val kid = obj.str("kid") ?: return null
            val ingest = PhoneSyncCrypto.unb64u(obj.str("ingest") ?: return null)
            val request = PhoneSyncCrypto.unb64u(obj.str("request") ?: return null)
            val answer = PhoneSyncCrypto.unb64u(obj.str("answer") ?: return null)
            Keyring(priv, PhoneSyncCrypto.SessionKey(kid, ingest, request, answer))
        }.getOrNull()
    }

    private fun saveKeyring(store: ConnectionStore, keyring: Keyring) {
        val obj = buildJsonObject {
            put("priv", PhoneSyncCrypto.b64u(keyring.privateKey))
            put("kid", keyring.key.kid)
            put("ingest", PhoneSyncCrypto.b64u(keyring.key.ingest))
            put("request", PhoneSyncCrypto.b64u(keyring.key.request))
            put("answer", PhoneSyncCrypto.b64u(keyring.key.answer))
        }
        store.phoneSyncKeyring = obj.toString()
    }

    private fun clearKeyring(store: ConnectionStore) {
        store.phoneSyncKeyring = ""
    }

    private fun currentKid(store: ConnectionStore): String = runCatching { loadKeyring(store)?.key?.kid ?: "" }.getOrDefault("")

    // ------------------------------------------------------------------ exchange

    private data class ResultRow(val id: String, val outcome: String, val itemId: String? = null, val note: String? = null) {
        fun toJson(): JsonObject = buildJsonObject {
            put("id", id)
            put("outcome", outcome)
            itemId?.let { put("item_id", it) }
            note?.let { put("note", it.take(200)) }
        }

        companion object {
            fun fromJson(o: JsonObject): ResultRow? {
                val id = o.str("id") ?: return null
                val outcome = o.str("outcome") ?: return null
                return ResultRow(id, outcome, o.str("item_id"), o.str("note"))
            }
        }
    }

    private suspend fun exchangeLoop(client: HermesApi, key: PhoneSyncCrypto.SessionKey, deviceId: String,
                                     sources: PhoneSyncSources, store: ConnectionStore, state: SyncState): String {
        var appliedSummary = ""
        var rounds = 0
        while (rounds < 6) {
            rounds++
            val callId = randomHex(32)
            val results = state.unreported.take(40)
            val payload = buildJsonObject {
                put("call_id", callId)
                put("results", buildJsonArray { results.forEach { add(it.toJson()) } })
            }
            val envelope = PhoneSyncCrypto.exchangeEnvelope(payload, "changes", key, deviceId, callId)
            val answer = client.post("$BASE/exchange", envelope, timeoutMs = 30_000)
                ?: throw IllegalStateException("No answer from /phone/exchange")
            val opened = PhoneSyncCrypto.openAnswer(answer, "changes", key, deviceId, callId)
            if (opened.str("call_id") != callId) throw IllegalStateException("The host's answer was for another call")
            val reportedIds = results.map { it.id }.toSet()
            state.unreported = state.unreported.filter { it.id !in reportedIds }
            val changes = (opened["changes"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
            for (change in changes) {
                val id = change.str("id") ?: continue
                val known = state.answered[id]
                if (known != null) {
                    // Answered already, but the report was lost: send it again.
                    if (state.unreported.none { it.id == id }) state.unreported = state.unreported + known
                    continue
                }
                val outcome = try {
                    sources.applyChange(change)
                } catch (e: Exception) {
                    ChangeOutcome("failed", note = (e.message ?: e.javaClass.simpleName).take(200))
                }
                val row = ResultRow(id, outcome.outcome, outcome.itemId, outcome.note?.take(200))
                state.answered = state.answered + (id to row)
                if (state.answered.size > 100) {
                    state.answered = state.answered.entries.toList().takeLast(100).associate { it.key to it.value }
                }
                state.unreported = state.unreported + row
                val kind = change.str("kind") ?: "change"
                appliedSummary = (if (appliedSummary.isBlank()) "" else "$appliedSummary, ") +
                    "$kind ${outcome.outcome}"
            }
            saveState(store, state)
            if (changes.isEmpty()) break
        }
        return appliedSummary
    }

    // ------------------------------------------------------------------ persisted state

    private class SyncState(
        var generation: String? = null,
        var lastFullSync: Long = 0L,
        var lastIngest: Long = 0L,
        var lastSyncAt: Long = 0L,
        var statusSentAt: Long = 0L,
        var batches: Int = 0,
        var lastCalendars: Int = 0,
        var lastEvents: Int = 0,
        var lastContacts: Int = 0,
        var lastAlarms: Int = 0,
        var eventHashes: Map<String, String> = emptyMap(),
        var calendarsHash: String = "",
        var contactsHash: String = "",
        var alarmsHash: String = "",
        var statusHash: String = "",
        var unreported: List<ResultRow> = emptyList(),
        var answered: Map<String, ResultRow> = emptyMap(),
    ) {
        fun clearSent() {
            eventHashes = emptyMap()
            calendarsHash = ""
            contactsHash = ""
            alarmsHash = ""
            statusHash = ""
            statusSentAt = 0L
            lastFullSync = 0L
        }
    }

    private fun loadState(store: ConnectionStore): SyncState {
        val raw = store.phoneSyncState
        if (raw.isBlank()) return SyncState()
        return runCatching {
            val o = Json.parseToJsonElement(raw) as JsonObject
            val s = SyncState()
            s.generation = o.str("generation")
            s.lastFullSync = o.long("last_full_sync")
            s.lastIngest = o.long("last_ingest")
            s.lastSyncAt = o.long("last_sync_at")
            s.statusSentAt = o.long("status_sent_at")
            s.batches = o.int("batches") ?: 0
            s.lastCalendars = o.int("last_calendars") ?: 0
            s.lastEvents = o.int("last_events") ?: 0
            s.lastContacts = o.int("last_contacts") ?: 0
            s.lastAlarms = o.int("last_alarms") ?: 0
            s.calendarsHash = o.str("calendars_hash") ?: ""
            s.contactsHash = o.str("contacts_hash") ?: ""
            s.alarmsHash = o.str("alarms_hash") ?: ""
            s.statusHash = o.str("status_hash") ?: ""
            (o["event_hashes"] as? JsonObject)?.let { h ->
                s.eventHashes = h.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap()
            }
            (o["unreported"] as? JsonArray)?.forEach { el ->
                (el as? JsonObject)?.let(ResultRow::fromJson)?.let { s.unreported = s.unreported + it }
            }
            (o["answered"] as? JsonArray)?.forEach { el ->
                (el as? JsonObject)?.let(ResultRow::fromJson)?.let { s.answered = s.answered + (it.id to it) }
            }
            s
        }.getOrElse { SyncState() }
    }

    private fun saveState(store: ConnectionStore, s: SyncState) {
        val o = buildJsonObject {
            s.generation?.let { put("generation", it) }
            put("last_full_sync", s.lastFullSync)
            put("last_ingest", s.lastIngest)
            put("last_sync_at", s.lastSyncAt)
            put("status_sent_at", s.statusSentAt)
            put("batches", s.batches)
            put("last_calendars", s.lastCalendars)
            put("last_events", s.lastEvents)
            put("last_contacts", s.lastContacts)
            put("last_alarms", s.lastAlarms)
            put("calendars_hash", s.calendarsHash)
            put("contacts_hash", s.contactsHash)
            put("alarms_hash", s.alarmsHash)
            put("status_hash", s.statusHash)
            put("event_hashes", buildJsonObject { s.eventHashes.forEach { (k, v) -> put(k, v) } })
            put("unreported", buildJsonArray { s.unreported.forEach { add(it.toJson()) } })
            put("answered", buildJsonArray { s.answered.values.forEach { add(it.toJson()) } })
        }
        store.phoneSyncState = o.toString()
    }

    // ------------------------------------------------------------------ small helpers

    private fun randomHex(bytes: Int): String = PhoneSyncCrypto.hex(PhoneSyncCrypto.randomBytes(bytes))

    private fun hashJson(el: JsonElement): String =
        PhoneSyncCrypto.hex(PhoneSyncCrypto.sha256(el.toString().toByteArray(Charsets.UTF_8)))

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
}
