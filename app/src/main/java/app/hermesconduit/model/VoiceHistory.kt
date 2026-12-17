package app.hermesconduit.model

import kotlinx.serialization.json.JsonObject

/**
 * Models for the conduit_push plugin's voice history routes (`dashboard/api/voice_calls.py`,
 * docs/CONTRACT_VOICE.md §4): GET/POST /voice/tags, GET/POST /voice/summary, POST /voice/archive,
 * GET /voice/chat-calls. The tagged rows themselves are ordinary Hermes sessions, so their
 * title/date/preview come from Hermes' `GET /api/sessions` and a call's transcript from
 * `POST /sessions/history-page` (or `GET /api/sessions/{id}/messages`). Parsing is defensive:
 * unknown keys ignored, malformed rows dropped.
 */

/** A voice label the plugin keeps in Hermes' state_meta, keyed by session id (`GET /voice/tags`). */
data class VoiceSessionTag(
    /** "call" (saved live call), "classic" (chat a Classic voice call started) or "job". */
    val kind: String,
    val engine: String? = null,
    val archived: Boolean = false,
    val parentId: String? = null,
    val parentTitle: String? = null,
)

/** A call the host keeps with a chat (`GET /voice/tags` `chat_calls[]`). */
data class VoiceChatCallRef(
    val callId: String,
    val chatId: String,
    val engine: String? = null,
    val startedAt: Double? = null,
    val endedAt: Double? = null,
    /** Filled in from the session list when the chat's title is known. */
    val chatTitle: String = "",
)

/** `GET /voice/tags` response. */
data class VoiceTagsAnswer(
    val tags: Map<String, VoiceSessionTag>,
    val chatCalls: List<VoiceChatCallRef>,
)

fun parseVoiceTags(o: JsonObject?): VoiceTagsAnswer? {
    o ?: return null
    val raw = o.obj("tags") ?: return null
    val tags = LinkedHashMap<String, VoiceSessionTag>()
    for ((sid, el) in raw) {
        if (sid.isBlank()) continue
        val t = el as? JsonObject ?: continue
        val kind = t.str("kind")?.takeIf { it.isNotBlank() } ?: continue
        tags[sid] = VoiceSessionTag(
            kind = kind,
            engine = t.str("engine")?.takeIf { it.isNotBlank() },
            archived = t.bool("archived") == true,
            parentId = t.str("parent_id")?.takeIf { it.isNotBlank() },
            parentTitle = t.str("parent_title")?.takeIf { it.isNotBlank() },
        )
    }
    val calls = o.arr("chat_calls")?.mapNotNull { el ->
        val c = el as? JsonObject ?: return@mapNotNull null
        val callId = c.str("call_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val chatId = c.str("chat_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        VoiceChatCallRef(
            callId = callId,
            chatId = chatId,
            engine = c.str("engine")?.takeIf { it.isNotBlank() },
            startedAt = c.num("started_at"),
            endedAt = c.num("ended_at"),
        )
    } ?: emptyList()
    return VoiceTagsAnswer(tags, calls)
}

/** `GET /voice/summary?session_id=` response; [available] is false when nothing is stored yet. */
data class VoiceSummary(val available: Boolean, val text: String, val covers: Int)

fun parseVoiceSummary(o: JsonObject?): VoiceSummary? {
    o ?: return null
    val text = o.str("text") ?: ""
    val available = o.bool("available") == true && text.isNotBlank()
    return VoiceSummary(available = available, text = text, covers = o.int("covers") ?: 0)
}

/** One row of Hermes' `GET /api/sessions?archived=include` (the fields the history list needs). */
data class VoiceSessionMeta(
    val id: String,
    val title: String = "",
    val startedAt: Double? = null,
    val lastActive: Double? = null,
    val messageCount: Int = 0,
    val preview: String = "",
    val archived: Boolean = false,
    val source: String = "",
)

fun parseVoiceSessionMetas(o: JsonObject?): List<VoiceSessionMeta> =
    o?.arr("sessions")?.mapNotNull { el ->
        val s = el as? JsonObject ?: return@mapNotNull null
        val id = s.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        VoiceSessionMeta(
            id = id,
            title = s.str("title") ?: "",
            startedAt = s.num("started_at"),
            lastActive = s.num("last_active") ?: s.num("started_at"),
            messageCount = s.int("message_count") ?: 0,
            preview = s.str("preview") ?: "",
            archived = s.bool("archived") == true,
            source = s.str("source") ?: "",
        )
    } ?: emptyList()

/** A voice history row: a host voice tag joined with its session row (title, date, preview). */
data class VoiceHistoryRow(
    val sessionId: String,
    val kind: String,
    val engine: String? = null,
    val archived: Boolean = false,
    val parentId: String? = null,
    val parentTitle: String? = null,
    val title: String = "",
    val startedAt: Double? = null,
    val lastActive: Double? = null,
    val messageCount: Int = 0,
    val preview: String = "",
)

/** Join the host's voice tags with the session rows it listed; rows without a tag (or a listed row) are left out. */
fun mergeVoiceHistory(tags: Map<String, VoiceSessionTag>, metas: List<VoiceSessionMeta>): List<VoiceHistoryRow> =
    metas.mapNotNull { m ->
        val tag = tags[m.id] ?: return@mapNotNull null
        VoiceHistoryRow(
            sessionId = m.id,
            kind = tag.kind,
            engine = tag.engine,
            archived = tag.archived,
            parentId = tag.parentId,
            parentTitle = tag.parentTitle,
            title = m.title,
            startedAt = m.startedAt,
            lastActive = m.lastActive ?: m.startedAt,
            messageCount = m.messageCount,
            preview = m.preview,
        )
    }

/** One saved line of a call's transcript. */
data class VoiceTranscriptLine(val role: String, val text: String, val at: Double? = null)

/** Parse transcript rows (`POST /sessions/history-page` `messages[]` or Hermes' `/messages`). */
fun parseVoiceTranscriptRows(rows: List<JsonObject>): List<VoiceTranscriptLine> {
    val out = mutableListOf<VoiceTranscriptLine>()
    for (row in rows) {
        if (row.containsKey("conduit_known")) continue
        val role = row.str("role") ?: "assistant"
        if (role != "user" && role != "assistant") continue
        val text = (row.str("text") ?: row.str("content") ?: "").trim()
        if (text.isEmpty()) continue
        out.add(VoiceTranscriptLine(role = role, text = text, at = row.num("timestamp")))
    }
    return out
}

fun parseVoiceTranscript(o: JsonObject?): List<VoiceTranscriptLine>? {
    val rows = o?.arr("messages")?.mapNotNull { it as? JsonObject } ?: return null
    return parseVoiceTranscriptRows(rows)
}
