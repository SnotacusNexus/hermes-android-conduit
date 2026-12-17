package app.hermesconduit.net

import android.net.Uri
import app.hermesconduit.model.ChatDoneMark
import app.hermesconduit.model.ChatLiveWork
import app.hermesconduit.model.ContextBaseline
import app.hermesconduit.model.HistoryPage
import app.hermesconduit.model.LatestPreview
import app.hermesconduit.model.LiveStep
import app.hermesconduit.model.MutedChat
import app.hermesconduit.model.Prediction
import app.hermesconduit.model.ReplySpeed
import app.hermesconduit.model.SessionUsage
import app.hermesconduit.model.parseContextBaseline
import app.hermesconduit.model.parseDoneMark
import app.hermesconduit.model.parseDoneMarks
import app.hermesconduit.model.parseHistoryPage
import app.hermesconduit.model.parseLatestPreviews
import app.hermesconduit.model.parseLiveSteps
import app.hermesconduit.model.parseLiveWork
import app.hermesconduit.model.parseMutedChats
import app.hermesconduit.model.parsePredictions
import app.hermesconduit.model.parseReplySpeeds
import app.hermesconduit.model.parseSessionUsage
import app.hermesconduit.model.arr
import app.hermesconduit.model.str
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Result of POST /chats/done: ok=false on failure; mark=null when the chat is open/unmarked. */
data class DoneUpdate(val ok: Boolean, val mark: ChatDoneMark?)

/**
 * REST client for the conduit_push dashboard plugin's chat-extras routes
 * (`docs/CONTRACT_CHAT_EXTRAS.md`). Uses the already-authenticated [HermesApi] (same cookie jar
 * and headers as the rest of the dashboard). No profile query parameter is sent: the app only
 * speaks to the default profile.
 *
 * Every call is capability-gated via [has] and swallows plugin errors (404/405/501, old plugin,
 * network failure) so the features simply stay hidden instead of surfacing errors. A `404 Plugin
 * not found` flips [available] off for the rest of the connection.
 */
class ConduitExtras(private val api: HermesApi) {
    @Volatile var available: Boolean = false
        private set
    @Volatile var version: String = ""
        private set
    @Volatile var capabilities: Set<String> = emptySet()
        private set

    fun has(cap: String): Boolean = available && cap in capabilities

    private fun path(p: String): String = "$BASE/$p"

    private fun sid(value: String): String = "session_id=" + Uri.encode(value)

    /** GET capabilities once after connect; false when the plugin isn't installed for this profile. */
    suspend fun loadCapabilities(): Set<String> {
        val res = try {
            api.get(path("capabilities"), timeoutMs = 10_000)
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405 || e.status == 501) {
                available = false
                capabilities = emptySet()
            }
            return capabilities
        } catch (_: Exception) {
            return capabilities
        }
        if (res == null) return capabilities
        available = true
        version = res.str("version") ?: ""
        val caps = res.arr("capabilities")?.mapNotNull { el ->
            (el as? JsonPrimitive)?.takeIf { it.isString }?.content
        }?.toSet() ?: emptySet()
        capabilities = caps
        return caps
    }

    /** Run one plugin call; null on any failure (including a plugin switched off mid-session). */
    private suspend fun <T> call(block: suspend () -> T?): T? = try {
        block()
    } catch (e: ApiException) {
        if (e.status == 404 && (e.message ?: "").contains("Plugin not found")) {
            available = false
        }
        null
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------- done marks

    suspend fun doneMarks(): List<ChatDoneMark>? = call {
        if (!has("chat-done")) return@call null
        api.get(path("chats/done"), timeoutMs = 15_000)?.let(::parseDoneMarks)
    }

    /** Marks/unmarks the chat; ok=false when the call failed, mark is null when unmarked. */
    suspend fun setChatDone(ids: List<String>, done: Boolean): DoneUpdate {
        if (!has("chat-done") || ids.isEmpty()) return DoneUpdate(false, null)
        return try {
            val body = buildJsonObject {
                put("ids", buildJsonArray { for (id in ids.take(8)) add(JsonPrimitive(id)) })
                put("done", done)
            }
            val res = api.post(path("chats/done"), body, timeoutMs = 15_000)
            if (res == null) DoneUpdate(false, null) else DoneUpdate(true, parseDoneMark(res))
        } catch (e: ApiException) {
            if (e.status == 404 && (e.message ?: "").contains("Plugin not found")) available = false
            DoneUpdate(false, null)
        } catch (_: Exception) {
            DoneUpdate(false, null)
        }
    }

    // -------------------------------------------------------- unread / previews

    /** Newest shown row time per chat id (null value = chat has no such row, absent = unknown). */
    suspend fun lastVisible(ids: List<String>): Map<String, Double?>? = call {
        if (!has("last-visible") || ids.isEmpty()) return@call null
        val body = buildJsonObject {
            put("ids", buildJsonArray { for (id in ids.take(200)) add(JsonPrimitive(id)) })
        }
        val res = api.post(path("sessions/last-visible"), body, timeoutMs = 15_000) ?: return@call null
        val map = res["sessions"] as? JsonObject ?: return@call null
        val out = LinkedHashMap<String, Double?>()
        for ((id, v) in map) {
            val p = v as? JsonPrimitive
            out[id] = if (p == null || p is JsonNull || p.isString) null else p.content.toDoubleOrNull()
        }
        out
    }

    suspend fun latestPreviews(ids: List<String>): Map<String, LatestPreview>? = call {
        if (!has("latest-preview") || ids.isEmpty()) return@call null
        val body = buildJsonObject {
            put("ids", buildJsonArray { for (id in ids.take(200)) add(JsonPrimitive(id)) })
        }
        val res = api.post(path("sessions/latest-preview"), body, timeoutMs = 15_000)
        parseLatestPreviews(res ?: return@call null)
    }

    // ------------------------------------------------------------------- mute

    suspend fun mutedChats(): List<MutedChat>? = call {
        if (!has("chat-mute")) return@call null
        api.get(path("notifications/muted-chats"), timeoutMs = 15_000)?.let(::parseMutedChats)
    }

    /** `muteS`: seconds, null = until unmuted, 0 = unmute. Returns the updated mute list. */
    suspend fun setMuted(sessionIds: List<String>, muteS: Double?): List<MutedChat>? = call {
        if (!has("chat-mute") || sessionIds.isEmpty()) return@call null
        val body = buildJsonObject {
            put("session_ids", buildJsonArray { for (id in sessionIds.take(16)) add(JsonPrimitive(id)) })
            put("mute_s", if (muteS == null) JsonNull else JsonPrimitive(muteS))
        }
        val res = api.put(path("notifications/muted-chats"), body, timeoutMs = 15_000)
        parseMutedChats(res ?: return@call null)
    }

    // ------------------------------------------------------- live steps / work

    suspend fun liveSteps(): Map<String, LiveStep> = call {
        if (!has("live-steps")) return@call emptyMap()
        parseLiveSteps(api.get(path("live-steps"), timeoutMs = 8_000))
    } ?: emptyMap()

    suspend fun liveWork(sessionId: String): ChatLiveWork? = call {
        if (!has("chat-live-work") || sessionId.isBlank()) return@call null
        parseLiveWork(api.get(path("sessions/live-work") + "?" + sid(sessionId), timeoutMs = 12_000))
    }

    // ------------------------------------------------------------ usage extras

    suspend fun usage(sessionId: String): SessionUsage? = call {
        if (!has("session-usage") || sessionId.isBlank()) return@call null
        parseSessionUsage(api.get(path("sessions/usage") + "?" + sid(sessionId), timeoutMs = 20_000))
    }

    suspend fun contextBaseline(model: String?): ContextBaseline? = call {
        if (!has("context-baseline")) return@call null
        val q = if (model.isNullOrBlank()) "" else "?model=" + Uri.encode(model)
        // First measurement can take seconds; the plugin caches it ~10 min.
        parseContextBaseline(api.get(path("context/baseline") + q, timeoutMs = 65_000))
    }

    suspend fun replySpeeds(sessionId: String): List<ReplySpeed> = call {
        if (!has("reply-speeds") || sessionId.isBlank()) return@call emptyList()
        parseReplySpeeds(api.get(path("sessions/reply-speeds") + "?" + sid(sessionId), timeoutMs = 20_000))
    } ?: emptyList()

    // ---------------------------------------------------------- history paging

    suspend fun historyPage(sessionId: String, limit: Int, offset: Int, order: String = "latest"): HistoryPage? = call {
        if (!has("history-page") || sessionId.isBlank()) return@call null
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("limit", limit)
            put("offset", offset)
            put("order", order)
        }
        parseHistoryPage(api.post(path("sessions/history-page"), body, timeoutMs = 35_000))
    }

    // -------------------------------------------------------- predict / side Q

    suspend fun predictReplies(sessionId: String, count: Int = 3, waitS: Double = 20.0): List<Prediction> = call {
        if (!has("predict") || sessionId.isBlank()) return@call emptyList()
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("kind", "replies")
            put("count", count.coerceIn(1, 5))
            put("model", "fast")
            put("wait_s", waitS)
        }
        parsePredictions(api.post(path("predict"), body, timeoutMs = (waitS * 1000).toLong() + 5_000))
    } ?: emptyList()

    suspend fun sideQuestion(sessionId: String, question: String, waitS: Double = 100.0): String? = call {
        if (!has("side-question") || sessionId.isBlank() || question.isBlank()) return@call null
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("question", question.take(40_000))
            put("wait_s", waitS)
        }
        api.post(path("side-question"), body, timeoutMs = (waitS * 1000).toLong() + 8_000)?.str("text")
    }

    private companion object {
        const val BASE = "/api/plugins/conduit_push"
    }
}
