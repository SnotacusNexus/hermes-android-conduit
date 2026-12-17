package app.hermesconduit.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Models for the conduit_push plugin's chat-extras routes
 * (docs/CONTRACT_CHAT_EXTRAS.md). Every field is parsed defensively: nullable where the server
 * sends null, unknown keys ignored, malformed rows dropped.
 */

private fun JsonObject.strList(key: String): List<String>? =
    arr(key)?.mapNotNull { el -> (el as? JsonPrimitive)?.takeIf { it.isString }?.content }

/** `GET /chats/done` mark: chat ids (root first) marked done at `at` by user/agent. */
data class ChatDoneMark(
    val ids: List<String>,
    val at: Double?,
    val by: String,
)

fun parseDoneMarks(o: JsonObject): List<ChatDoneMark> =
    o.arr("done")?.mapNotNull { el ->
        val m = el as? JsonObject ?: return@mapNotNull null
        val ids = m.strList("ids")?.filter { it.isNotBlank() } ?: return@mapNotNull null
        if (ids.isEmpty()) return@mapNotNull null
        ChatDoneMark(ids = ids, at = m.num("at"), by = m.str("by") ?: "user")
    } ?: emptyList()

fun parseDoneMark(o: JsonObject?): ChatDoneMark? {
    val m = o?.obj("mark") ?: return null
    val ids = m.strList("ids") ?: return null
    return ChatDoneMark(ids = ids, at = m.num("at"), by = m.str("by") ?: "user")
}

/** `POST /sessions/latest-preview` entry for one chat. */
data class LatestPreview(
    val role: String,
    val text: String,
    val at: Double?,
)

/** entries that are null/omitted are left out of the map. */
fun parseLatestPreviews(o: JsonObject): Map<String, LatestPreview> {
    val map = o.obj("sessions") ?: return emptyMap()
    val out = LinkedHashMap<String, LatestPreview>()
    for ((id, v) in map) {
        val p = v as? JsonObject ?: continue
        val text = p.str("text") ?: ""
        if (text.isEmpty()) continue
        out[id] = LatestPreview(role = p.str("role") ?: "assistant", text = text, at = p.num("at"))
    }
    return out
}

/** `GET/PUT /notifications/muted-chats` entry. `until`/`remainingS` are null for "until unmuted". */
data class MutedChat(
    val sessionIds: List<String>,
    val until: Double?,
    val remainingS: Int?,
)

fun parseMutedChats(o: JsonObject): List<MutedChat> =
    o.arr("chats")?.mapNotNull { el ->
        val c = el as? JsonObject ?: return@mapNotNull null
        val ids = c.strList("session_ids")?.filter { it.isNotBlank() } ?: return@mapNotNull null
        if (ids.isEmpty()) return@mapNotNull null
        MutedChat(sessionIds = ids, until = c.num("until"), remainingS = c.int("remaining_s"))
    } ?: emptyList()

/** `GET /live-steps` step object. */
data class LiveStep(
    val phase: String,
    val tool: String?,
    val since: Double?,
    val agents: Int?,
)

fun parseLiveStep(o: JsonObject): LiveStep? {
    val phase = o.str("phase") ?: return null
    return LiveStep(
        phase = phase,
        tool = o.str("tool"),
        since = o.num("since"),
        agents = o.int("agents"),
    )
}

fun parseLiveSteps(o: JsonObject?): Map<String, LiveStep> {
    val steps = o?.obj("steps") ?: return emptyMap()
    val out = LinkedHashMap<String, LiveStep>()
    for ((sid, v) in steps) {
        val s = (v as? JsonObject)?.let(::parseLiveStep) ?: continue
        out[sid] = s
    }
    return out
}

/** A delegate agent running inside the open chat's turn. */
data class LiveAgent(
    val id: String,
    val goal: String,
    val phase: String,
    val tool: String?,
    val since: Double?,
    val started: Double?,
)

/** A prompt waiting in the host's session queue. */
data class LiveQueued(
    val admissionId: String,
    val text: String,
    val status: String,
    val sequence: Int,
    val automation: Boolean,
)

/** `GET /sessions/live-work` response. */
data class ChatLiveWork(
    val sessionId: String,
    val supported: Boolean,
    val running: Boolean,
    val step: LiveStep?,
    val agents: List<LiveAgent>,
    val queued: List<LiveQueued>,
    val queuedCount: Int,
    val started: List<String>,
)

fun parseLiveWork(o: JsonObject?): ChatLiveWork? {
    o ?: return null
    val agents = o.arr("agents")?.mapNotNull { el ->
        val a = el as? JsonObject ?: return@mapNotNull null
        val id = a.str("id") ?: return@mapNotNull null
        LiveAgent(
            id = id,
            goal = a.str("goal") ?: "",
            phase = a.str("phase") ?: "",
            tool = a.str("tool"),
            since = a.num("since"),
            started = a.num("started"),
        )
    } ?: emptyList()
    val queued = o.arr("queued")?.mapNotNull { el ->
        val q = el as? JsonObject ?: return@mapNotNull null
        val id = q.str("admission_id") ?: return@mapNotNull null
        LiveQueued(
            admissionId = id,
            text = q.str("text") ?: "",
            status = q.str("status") ?: "queued",
            sequence = q.int("sequence") ?: 0,
            automation = q.bool("automation") ?: false,
        )
    } ?: emptyList()
    return ChatLiveWork(
        sessionId = o.str("session_id") ?: "",
        supported = o.bool("supported") ?: false,
        running = o.bool("running") ?: false,
        step = o.obj("step")?.let(::parseLiveStep),
        agents = agents,
        queued = queued,
        queuedCount = o.int("queued_count") ?: queued.size,
        started = o.strList("started") ?: emptyList(),
    )
}

/** `GET /sessions/usage` (flat object, no ok wrapper). `costUsd` is null when nothing was priced. */
data class SessionUsage(
    val sessionId: String,
    val newestSessionId: String,
    val model: String,
    val startedAt: Double?,
    val compressions: Int,
    val subagentRuns: Int,
    val inputTokens: Int,
    val outputTokens: Int,
    val cacheReadTokens: Int,
    val cacheWriteTokens: Int,
    val reasoningTokens: Int,
    val apiCallCount: Int,
    val toolCallCount: Int,
    val costUsd: Double?,
    val costStatus: String,
)

fun parseSessionUsage(o: JsonObject?): SessionUsage? {
    o ?: return null
    return SessionUsage(
        sessionId = o.str("session_id") ?: "",
        newestSessionId = o.str("newest_session_id") ?: o.str("session_id") ?: "",
        model = o.str("model") ?: "",
        startedAt = o.num("started_at"),
        compressions = o.int("compressions") ?: 0,
        subagentRuns = o.int("subagent_runs") ?: 0,
        inputTokens = o.int("input_tokens") ?: 0,
        outputTokens = o.int("output_tokens") ?: 0,
        cacheReadTokens = o.int("cache_read_tokens") ?: 0,
        cacheWriteTokens = o.int("cache_write_tokens") ?: 0,
        reasoningTokens = o.int("reasoning_tokens") ?: 0,
        apiCallCount = o.int("api_call_count") ?: 0,
        toolCallCount = o.int("tool_call_count") ?: 0,
        costUsd = o.num("cost_usd"),
        costStatus = o.str("cost_status") ?: "unknown",
    )
}

/** `GET /context/baseline` category. */
data class ContextCategory(val id: String, val label: String, val tokens: Int)

/** `GET /context/baseline` response. */
data class ContextBaseline(
    val categories: List<ContextCategory>,
    val estimatedTotal: Int,
    val contextUsed: Int,
    val contextMax: Int,
    val contextPercent: Int,
    val model: String,
)

fun parseContextBaseline(o: JsonObject?): ContextBaseline? {
    o ?: return null
    val max = o.int("context_max") ?: 0
    if (max <= 0) return null
    val cats = o.arr("categories")?.mapNotNull { el ->
        val c = el as? JsonObject ?: return@mapNotNull null
        val id = c.str("id") ?: return@mapNotNull null
        ContextCategory(id = id, label = c.str("label") ?: id, tokens = c.int("tokens") ?: 0)
    } ?: emptyList()
    return ContextBaseline(
        categories = cats,
        estimatedTotal = o.int("estimated_total") ?: cats.sumOf { it.tokens },
        contextUsed = o.int("context_used") ?: 0,
        contextMax = max,
        contextPercent = o.int("context_percent") ?: 0,
        model = o.str("model") ?: "",
    )
}

/** `GET /sessions/reply-speeds` entry per assistant reply. `rowId` null while still streaming. */
data class ReplySpeed(
    val rowId: Long?,
    val tokensPerS: Double,
    val outputTokens: Int,
    val seconds: Double,
    val endedAt: Double,
)

fun parseReplySpeeds(o: JsonObject?): List<ReplySpeed> =
    o?.arr("replies")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        val tps = r.num("tokens_per_s") ?: return@mapNotNull null
        ReplySpeed(
            rowId = r.num("row_id")?.toLong(),
            tokensPerS = tps,
            outputTokens = r.int("output_tokens") ?: 0,
            seconds = r.num("seconds") ?: 0.0,
            endedAt = r.num("ended_at") ?: 0.0,
        )
    } ?: emptyList()

/** A predictive guess: `replies` or draft `next` entry. */
data class Prediction(val text: String, val p: Double)

fun parsePredictions(o: JsonObject?, key: String = "replies"): List<Prediction> {
    o ?: return emptyList()
    if (o.bool("parsed") == false) return emptyList()
    return o.arr(key)?.mapNotNull { el ->
        val p = el as? JsonObject ?: return@mapNotNull null
        val text = p.str("text")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        Prediction(text = text, p = p.num("p") ?: 0.0)
    } ?: emptyList()
}

/** One page of `POST /sessions/history-page`: raw row objects + paging counters. */
data class HistoryPage(
    val rows: List<JsonObject>,
    val rowDigests: List<String>,
    val returned: Int,
    val limit: Int,
    val offset: Int,
    val order: String,
)

fun parseHistoryPage(o: JsonObject?): HistoryPage? {
    o ?: return null
    val rows = o.arr("messages")?.mapNotNull { el -> el as? JsonObject } ?: return null
    val digests = (o.arr("row_digests") as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()
    val pag = o.obj("pagination")
    return HistoryPage(
        rows = rows,
        rowDigests = digests,
        returned = pag?.int("returned") ?: rows.size,
        limit = pag?.int("limit") ?: rows.size,
        offset = pag?.int("offset") ?: 0,
        order = pag?.str("order") ?: "latest",
    )
}

/**
 * Convert a REST history row (Hermes' /messages shape: `id` + `content`) to a ChatMessage. Rows
 * carrying only a `conduit_known` fingerprint are placeholders and yield null.
 */
fun historyMessageFromRow(row: JsonObject): ChatMessage? {
    if (row.containsKey("conduit_known")) return null
    val role = row.str("role") ?: "assistant"
    val text = row.str("text") ?: row.str("content") ?: ""
    val reasoning = row.str("reasoning") ?: row.str("reasoning_content")
    if (role == "assistant" && text.isBlank() && reasoning.isNullOrBlank()) return null
    val rowId = (row.num("row_id") ?: row.num("id"))?.toLong()?.toString()
    return ChatMessage(
        key = rowId ?: "h-${row.hashCode()}",
        role = role,
        text = text,
        reasoning = reasoning,
        toolName = row.str("name"),
    )
}

/** True for a JSON null value (helpers above already fold JsonNull to null, kept for maps). */
fun isJsonNull(v: Any?): Boolean = v == null || v is JsonNull
