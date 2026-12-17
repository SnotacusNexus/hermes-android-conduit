package app.hermesconduit.net

import app.hermesconduit.model.PulseBackfillEstimate
import app.hermesconduit.model.PulseCard
import app.hermesconduit.model.PulseFeed
import app.hermesconduit.model.PulseFollowup
import app.hermesconduit.model.PulseLearned
import app.hermesconduit.model.PulseLeftOut
import app.hermesconduit.model.PulseLesson
import app.hermesconduit.model.PulseMemoryItem
import app.hermesconduit.model.PulseProposal
import app.hermesconduit.model.PulseRefusal
import app.hermesconduit.model.PulseResult
import app.hermesconduit.model.PulseState
import app.hermesconduit.model.int
import app.hermesconduit.model.arr
import app.hermesconduit.model.bool
import app.hermesconduit.model.num
import app.hermesconduit.model.obj
import app.hermesconduit.model.parsePulseBackfillEstimate
import app.hermesconduit.model.parsePulseCard
import app.hermesconduit.model.parsePulseFeed
import app.hermesconduit.model.parsePulseFollowups
import app.hermesconduit.model.parsePulseLearned
import app.hermesconduit.model.parsePulseLeftOutList
import app.hermesconduit.model.parsePulseLesson
import app.hermesconduit.model.parsePulseMemory
import app.hermesconduit.model.parsePulseProposal
import app.hermesconduit.model.parsePulseState
import app.hermesconduit.model.str
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Answer to POST /pulse/rate: lessons the rating made, and when a Wrong time card comes back. */
data class PulseRated(val lessons: List<PulseLesson>, val restUntil: Double?)

/** Answer to POST /pulse/dismiss (or a dismiss undo): changed + when the card comes back. */
data class PulseDismissal(val changed: Boolean, val restUntil: Double?)

/**
 * REST client for the conduit_push plugin's Pulse routes (`docs/CONTRACT_PULSE.md`).
 *
 * Unlike [ConduitExtras], every call returns a [PulseResult] so refusals (400/409 with a typed
 * `detail.code`) are surfaced to the user with the iOS wording table ([PulseRefusal]). Calls are
 * capability-gated via [has]; a missing capability or an absent plugin returns [PulseResult.Failed]
 * with a short message instead of throwing. No `profile` query parameter is sent (Pulse is one per
 * host and the app only speaks to the default profile).
 */
class PulseClient(private val api: HermesApi, private val extras: ConduitExtras) {

    fun has(cap: String): Boolean = extras.has(cap)

    private fun path(p: String): String = "$BASE/pulse$p"

    /** Parse `{"detail":{"code":"…","note":"…"}}` out of a 400/409 [ApiException] (PulseRefusal). */
    private fun refusalOf(e: ApiException): PulseRefusal? {
        if (e.status != 409 && e.status != 400) return null
        val raw = e.message ?: return null
        val body = raw.substringAfter("HTTP ${e.status}: ", raw)
        val obj = runCatching { JSON.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val detail = obj["detail"]
        val d: JsonObject? = when (detail) {
            is JsonObject -> detail
            is JsonPrimitive -> runCatching { JSON.parseToJsonElement(detail.content) as? JsonObject }.getOrNull()
            else -> null
        }
        val code = d?.str("code")?.takeIf { it.isNotEmpty() } ?: return null
        val note = listOfNotNull(
            d.str("note")?.takeIf { it.isNotBlank() },
            d.str("field")?.takeIf { it.isNotBlank() }?.let { "field: $it" },
            d.str("problem")?.takeIf { it.isNotBlank() },
            d.str("error")?.takeIf { it.isNotBlank() },
        ).firstOrNull() ?: ""
        return PulseRefusal(code = code, note = note)
    }

    private suspend fun <T> run(block: suspend () -> T?): PulseResult<T> = try {
        val v = block()
        if (v == null) PulseResult.Failed("Unexpected answer from the host") else PulseResult.Ok(v)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        val r = refusalOf(e)
        if (r != null) PulseResult.Refused(r) else PulseResult.Failed("HTTP ${e.status}")
    } catch (e: Exception) {
        PulseResult.Failed(e.message ?: "No connection")
    }

    private fun unavailable(cap: String): PulseResult<Nothing> =
        PulseResult.Failed("Pulse isn't available on this host ($cap missing).")

    // ----------------------------------------------------------------- state (§2)

    suspend fun state(): PulseResult<PulseState> {
        if (!has("pulse")) return unavailable("pulse")
        return run { parsePulseState(api.get(path(""), timeoutMs = 20_000)) }
    }

    /** PUT /pulse with any subset of SETTINGS; the response is the new state. */
    suspend fun updateState(body: JsonObject): PulseResult<PulseState> {
        if (!has("pulse")) return unavailable("pulse")
        return run { parsePulseState(api.put(path(""), body, timeoutMs = 20_000)) }
    }

    suspend fun report(): PulseResult<Boolean> {
        if (!has("pulse")) return unavailable("pulse")
        return run { api.post(path("/report"), buildJsonObject { }, timeoutMs = 20_000)?.bool("ok") }
    }

    /** POST /pulse/backfill `{action:"estimate", days}` → the estimate object only. */
    suspend fun backfillEstimate(days: Int): PulseResult<PulseBackfillEstimate> {
        if (!has("pulse")) return unavailable("pulse")
        val body = buildJsonObject {
            put("action", "estimate")
            put("days", days)
        }
        return run {
            parsePulseBackfillEstimate(
                api.post(path("/backfill"), body, timeoutMs = 30_000)?.obj("estimate"),
            )
        }
    }

    /** POST /pulse/backfill `{action: start|stop|cancel, days?}` → the new full state. */
    suspend fun backfill(action: String, days: Int? = null): PulseResult<PulseState> {
        if (!has("pulse")) return unavailable("pulse")
        val body = buildJsonObject {
            put("action", action)
            if (days != null) put("days", days)
        }
        return run { parsePulseState(api.post(path("/backfill"), body, timeoutMs = 30_000)) }
    }

    // ----------------------------------------------------------------- followups (§2)

    suspend fun followups(): PulseResult<List<PulseFollowup>> {
        if (!has("pulse")) return unavailable("pulse")
        return run { parsePulseFollowups(api.get(path("/followups"), timeoutMs = 20_000)) }
    }

    // ----------------------------------------------------------------- memory / asks

    suspend fun memory(kind: String? = null): PulseResult<List<PulseMemoryItem>> {
        if (!has("pulse")) return unavailable("pulse")
        val q = if (kind.isNullOrBlank()) "" else "?kind=" + android.net.Uri.encode(kind)
        return run { parsePulseMemory(api.get(path("/memory") + q, timeoutMs = 20_000)) }
    }

    suspend fun forget(id: Int): PulseResult<Boolean> {
        if (!has("pulse")) return unavailable("pulse")
        return run {
            val res = api.post(path("/memory/forget"), buildJsonObject { put("id", id) }, timeoutMs = 15_000)
            res?.bool("ok") == true && res.bool("forgotten") == true
        }
    }

    suspend fun ask(what: String, at: Double? = null): PulseResult<Boolean> {
        if (!has("pulse_asks")) return unavailable("pulse_asks")
        val body = buildJsonObject {
            put("what", what.take(2000))
            if (at != null) put("at", at)
        }
        return run { api.post(path("/asks"), body, timeoutMs = 20_000)?.bool("ok") }
    }

    // ----------------------------------------------------------------- feed

    suspend fun feed(proposals: Boolean, looks: Boolean): PulseResult<PulseFeed> {
        if (!has("pulse_feed")) return unavailable("pulse_feed")
        val q = buildList {
            if (proposals) add("proposals=1")
            if (looks) add("looks=1")
        }.joinToString("&")
        val suffix = if (q.isEmpty()) "" else "?$q"
        return run { parsePulseFeed(api.get(path("/feed") + suffix, timeoutMs = 20_000)) }
    }

    /** Marks cards seen (`ids == null`: every card the feed shows; `proposals` includes suggestions). */
    suspend fun markSeen(ids: List<Int>?, proposals: Boolean = false): PulseResult<Int> {
        if (!has("pulse_feed")) return unavailable("pulse_feed")
        val body = buildJsonObject {
            put("ids", if (ids == null) JsonNull else buildJsonArray { for (id in ids.take(500)) add(JsonPrimitive(id)) })
            if (proposals) put("proposals", true)
        }
        return run { api.post(path("/feed/seen"), body, timeoutMs = 15_000)?.int("seen") }
    }

    suspend fun rate(card: Int, up: Boolean, reason: String? = null): PulseResult<PulseRated> {
        if (!has("pulse_feed")) return unavailable("pulse_feed")
        val body = buildJsonObject {
            put("card", card)
            put("rating", if (up) "up" else "down")
            if (!up && !reason.isNullOrBlank()) put("reason", reason)
        }
        return run {
            val res = api.post(path("/rate"), body, timeoutMs = 20_000) ?: return@run null
            val lessons = res.arr("learned")?.mapNotNull { (it as? JsonObject)?.let(::parsePulseLesson) } ?: emptyList()
            PulseRated(lessons = lessons, restUntil = res.num("rest_until"))
        }
    }

    suspend fun done(card: Int, done: Boolean): PulseResult<Boolean> {
        if (!has("pulse_done")) return unavailable("pulse_done")
        val body = buildJsonObject {
            put("card", card)
            put("done", done)
        }
        return run { api.post(path("/done"), body, timeoutMs = 15_000)?.bool("changed") }
    }

    suspend fun dismiss(card: Int, dismissed: Boolean, until: String? = null): PulseResult<PulseDismissal> {
        if (!has("pulse_dismiss")) return unavailable("pulse_dismiss")
        val body = buildJsonObject {
            put("card", card)
            put("dismissed", dismissed)
            if (dismissed && !until.isNullOrBlank()) put("until", until)
        }
        return run {
            val res = api.post(path("/dismiss"), body, timeoutMs = 15_000) ?: return@run null
            PulseDismissal(changed = res.bool("changed") ?: false, restUntil = res.num("rest_until"))
        }
    }

    suspend fun briefLine(card: Int, item: Int, mark: String?): PulseResult<Boolean> {
        if (!has("pulse_feed")) return unavailable("pulse_feed")
        val body = buildJsonObject {
            put("card", card)
            put("item", item)
            put("mark", if (mark == null) JsonNull else JsonPrimitive(mark))
        }
        return run { api.post(path("/brief_line"), body, timeoutMs = 15_000)?.bool("changed") }
    }

    suspend fun acted(card: Int, chatProfile: String? = null, chatId: String? = null, newChat: Boolean = false): PulseResult<Boolean> {
        if (!has("pulse_acted")) return unavailable("pulse_acted")
        val body = buildJsonObject {
            put("card", card)
            if (!chatProfile.isNullOrBlank() || !chatId.isNullOrBlank()) {
                putJsonObject("chat") {
                    put("profile", chatProfile ?: "")
                    put("id", chatId ?: "")
                }
            } else if (newChat && has("pulse_do_it_elsewhere")) {
                put("new_chat", true)
            }
        }
        return run { api.post(path("/acted"), body, timeoutMs = 15_000)?.bool("booked") }
    }

    suspend fun proposalAction(id: Int, action: String): PulseResult<PulseProposal> {
        if (!has("pulse_proposals")) return unavailable("pulse_proposals")
        val body = buildJsonObject { }
        return run { parsePulseProposal(api.post(path("/proposals/$id/$action"), body, timeoutMs = 20_000)?.obj("proposal")) }
    }

    // ----------------------------------------------------------------- learned / left out

    suspend fun learned(): PulseResult<PulseLearned> {
        if (!has("pulse_feed")) return unavailable("pulse_feed")
        return run { api.get(path("/learned"), timeoutMs = 20_000)?.let(::parsePulseLearned) }
    }

    suspend fun undoLesson(id: Int): PulseResult<PulseLearned> {
        if (!has("pulse_feed")) return unavailable("pulse_feed")
        return run {
            api.post(path("/learned/undo"), buildJsonObject { put("id", id) }, timeoutMs = 15_000)?.let(::parsePulseLearned)
        }
    }

    suspend fun resetLearned(scope: String, value: String): PulseResult<PulseLearned> {
        if (!has("pulse_explains")) return unavailable("pulse_explains")
        val body = buildJsonObject {
            put("scope", scope)
            put("value", value)
        }
        return run { api.post(path("/learned/reset"), body, timeoutMs = 20_000)?.let(::parsePulseLearned) }
    }

    suspend fun leftOut(): PulseResult<List<PulseLeftOut>> {
        if (!has("pulse_explains")) return unavailable("pulse_explains")
        return run { api.get(path("/left_out"), timeoutMs = 20_000)?.let(::parsePulseLeftOutList) }
    }

    suspend fun bringUp(id: Int): PulseResult<PulseCard> {
        if (!has("pulse_explains")) return unavailable("pulse_explains")
        return run {
            parsePulseCard(api.post(path("/left_out/bring_up"), buildJsonObject { put("id", id) }, timeoutMs = 20_000)?.obj("card"))
        }
    }

    suspend fun setLevel(kind: String, level: String): PulseResult<PulseLearned> {
        if (!has("pulse_feed")) return unavailable("pulse_feed")
        val body = buildJsonObject {
            put("kind", kind)
            put("level", level)
        }
        return run { parsePulseLearned(api.put(path("/levels"), body, timeoutMs = 15_000)) }
    }

    private companion object {
        const val BASE = "/api/plugins/conduit_push"
        val JSON = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}
