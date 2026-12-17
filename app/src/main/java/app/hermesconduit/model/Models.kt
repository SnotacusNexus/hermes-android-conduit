package app.hermesconduit.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** Lenient helpers over kotlinx JsonObject: the gateway contract keeps evolving and the client
 *  tolerates unknown/absent fields everywhere (see apps/shared/src/gateway-contract.generated.ts
 *  in hermes-agent for the authoritative shapes). */

fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

fun JsonObject.num(key: String): Double? =
    (this[key] as? JsonPrimitive)?.let { if (it.isString) it.content.toDoubleOrNull() else it.doubleOrNull }

fun JsonObject.int(key: String): Int? = num(key)?.toInt()

fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

/** One row of session.list (methods_session._session_row_summary). */
data class SessionRow(
    val id: String,
    val title: String = "",
    val preview: String = "",
    val startedAt: Double = 0.0,
    val messageCount: Int = 0,
    val source: String = "",
    val running: Boolean = false,
)

fun parseSessionRow(o: JsonObject): SessionRow? {
    val id = o.str("id") ?: return null
    return SessionRow(
        id = id,
        title = o.str("title") ?: "",
        preview = o.str("preview") ?: "",
        startedAt = o.num("started_at") ?: 0.0,
        messageCount = o.int("message_count") ?: 0,
        source = o.str("source") ?: "",
        running = o.bool("running") ?: false,
    )
}

/** A chat bubble the UI renders. */
data class ChatMessage(
    val key: String,
    val role: String,
    val text: String,
    val reasoning: String? = null,
    val streaming: Boolean = false,
    val error: Boolean = false,
    val toolName: String? = null,
)

private fun contentText(v: JsonObject, key: String): String? {
    val raw = v[key] ?: return null
    return when (raw) {
        is JsonPrimitive -> if (raw.isString) raw.content else raw.content
        else -> raw.toString()
    }
}

/**
 * Convert a TranscriptMessage / StoredTranscriptRow to a ChatMessage. An assistant row with no
 * text and no reasoning is a tool-call turn: there's nothing to show, so it's dropped.
 */
fun messageFromRow(row: JsonObject): ChatMessage? {
    val role = row.str("role") ?: "assistant"
    val text = row.str("text") ?: contentText(row, "content") ?: ""
    val reasoning = row.str("reasoning") ?: row.str("reasoning_content")
    if (role == "assistant" && text.isBlank() && reasoning.isNullOrBlank()) return null
    val rowId = row.num("row_id")?.toLong()?.toString()
    return ChatMessage(
        key = rowId ?: "row-${row.hashCode()}",
        role = role,
        text = text,
        reasoning = reasoning,
        toolName = row.str("name"),
    )
}

/** A parsed gateway `event` notification (StreamEventParser.swift equivalent). */
data class StreamEvent(
    val type: String,
    val sessionId: String = "",
    val text: String = "",
    val content: String? = null,
    val reasoning: String? = null,
    val messageId: String? = null,
    val busy: Boolean? = null,
    val status: String? = null,
    val title: String? = null,
    val message: String? = null,
    val authority: Boolean? = null,
    val generation: Int? = null,
    val payload: JsonObject? = null,
)

fun parseStreamEvent(params: JsonObject): StreamEvent {
    val type = params.str("type") ?: ""
    val payload = params.obj("payload")
    val sessionId = params.str("session_id") ?: payload?.str("session_id") ?: ""
    val text = payload?.str("text") ?: params.str("text") ?: ""
    val reasoning = payload?.str("reasoning")
        ?: payload?.str("reasoning_content")
        ?: payload?.str("text")
        ?: payload?.str("content")
        ?: params.str("reasoning")
        ?: params.str("text")
    val content = payload?.str("content") ?: payload?.str("text") ?: payload?.str("rendered")
    val messageId = payload?.str("message_id") ?: payload?.str("id")
        ?: payload?.obj("message")?.str("id") ?: params.str("message_id") ?: params.str("id")
    return StreamEvent(
        type = type,
        sessionId = sessionId,
        text = text,
        content = content,
        reasoning = reasoning,
        messageId = messageId,
        busy = payload?.bool("busy"),
        status = payload?.str("status"),
        title = payload?.str("title"),
        message = payload?.str("message"),
        authority = payload?.bool("session_authority"),
        generation = params.int("execution_generation") ?: payload?.int("execution_generation"),
        payload = payload,
    )
}
