package app.hermesconduit.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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

/** A chat bubble the UI renders. Tool rows carry the conduit_show board parsed from their output
 *  (or their arguments when the answer is absent, per docs/CONTRACT_CARDS.md §1.2). */
data class ChatMessage(
    val key: String,
    val role: String,
    val text: String,
    val reasoning: String? = null,
    val streaming: Boolean = false,
    val error: Boolean = false,
    val toolName: String? = null,
    val toolId: String? = null,
    val toolInput: String? = null,
    val toolOutput: String? = null,
    val board: RichBoard? = null,
)

private fun contentText(v: JsonObject, key: String): String? {
    val raw = v[key] ?: return null
    return when (raw) {
        is JsonPrimitive -> if (raw.isString) raw.content else raw.content
        else -> raw.toString()
    }
}

private val LENIENT = Json { ignoreUnknownKeys = true; isLenient = true }

fun firstNonBlank(vararg values: String?): String? =
    values.firstOrNull { !it.isNullOrBlank() }?.trim()

/** A JSON element as the string a tool row keeps (strings stay raw, objects/arrays are JSON). */
fun jsonText(el: JsonElement?): String? = when {
    el == null || el is JsonNull -> null
    el is JsonPrimitive -> el.content
    else -> el.toString()
}

private fun toolNameOf(row: JsonObject): String? = firstNonBlank(
    row.str("tool_name"),
    row.str("name"),
    row.obj("function")?.str("name"),
    row.obj("tool")?.str("name"),
    row.obj("input")?.str("name"),
)

private fun toolOutputOf(o: JsonObject): String? {
    val direct = o.str("output") ?: o.str("result")
    if (!direct.isNullOrBlank()) return direct
    val raw = o["output"] ?: o["result"] ?: o["content"]
    if (raw == null || raw is JsonNull) return null
    return jsonText(raw)?.takeIf { it.isNotBlank() }
}

/**
 * Project stored transcript rows (`session.resume` messages / history-page rows) into chat bubbles.
 *
 * - An assistant row with a `tool_calls` array projects each call into a `role: "tool"` row.
 * - A matching `role: "tool"` result row (`tool_call_id`, `name`, `content`) fills that row's output.
 * - A `conduit_show` row keeps its arguments as input; when the answer is absent the board is drawn
 *   from those arguments (iOS RichCard.keptNoAnswer / HermesClient.swift:7079-7155).
 */
fun messagesFromRows(rows: List<JsonObject>, history: Boolean = false): List<ChatMessage> {
    val out = mutableListOf<ChatMessage>()
    val callsById = HashMap<String, Int>()

    fun msgKey(row: JsonObject, prefix: String): String {
        val rowId = (row.num("row_id") ?: row.num("id"))?.toLong()?.toString()
        return when {
            rowId != null -> if (history) rowId else "row-$rowId"
            else -> (if (history) "h-" else "row-") + row.hashCode()
        }
    }

    for (row in rows) {
        if (row.containsKey("conduit_known")) continue
        val role = row.str("role") ?: "assistant"

        if (role == "tool") {
            val callId = firstNonBlank(row.str("tool_call_id"), row.str("call_id"), row.str("tool_use_id"))
            val name = toolNameOf(row)
            val content = row.str("text") ?: row.str("content") ?: contentText(row, "content") ?: ""
            val args = row.str("args") ?: row.str("arguments")
                ?: jsonText(row["args"] ?: row["arguments"]?.takeIf { it !is JsonNull })
            val existing = if (!callId.isNullOrBlank()) callsById[callId]
            else out.indexOfLast { it.role == "tool" && it.toolName == name && it.toolOutput.isNullOrBlank() }
                .takeIf { it >= 0 }
            if (existing != null && existing in out.indices && out[existing].role == "tool") {
                val m = out[existing]
                val output = if (content.isBlank()) m.toolOutput else content
                val effName = m.toolName ?: name
                out[existing] = m.copy(
                    toolOutput = output,
                    board = boardForTool(effName, m.toolInput, output),
                )
                continue
            }
            if (name.isNullOrBlank()) continue
            val answerless = content.trim().isEmpty()
            val input = when {
                !answerless -> args
                !args.isNullOrBlank() -> args
                else -> row.str("context")
            }
            val output = if (answerless) null else content
            val key = if (!callId.isNullOrBlank()) "tool-$callId" else "tool-${row.hashCode()}"
            val idx = out.size
            out.add(
                ChatMessage(
                    key = key,
                    role = "tool",
                    text = "",
                    toolName = name,
                    toolId = callId,
                    toolInput = input,
                    toolOutput = output,
                    board = boardForTool(name, input, output),
                )
            )
            if (!callId.isNullOrBlank()) callsById[callId] = idx
            continue
        }

        // Normal text/reasoning bubble at the head of the row.
        val text = row.str("text") ?: contentText(row, "content") ?: ""
        val reasoning = row.str("reasoning") ?: row.str("reasoning_content")
        val calls = if (role == "assistant") (row.arr("tool_calls") ?: row.arr("tools")) else null
        if (!(role == "assistant" && text.isBlank() && reasoning.isNullOrBlank())) {
            out.add(
                ChatMessage(
                    key = msgKey(row, if (history) "h-" else "row-"),
                    role = role,
                    text = text,
                    reasoning = reasoning,
                    toolName = row.str("name"),
                )
            )
        }

        if (!calls.isNullOrEmpty()) {
            calls.forEachIndexed { i, el ->
                val cobj = el as? JsonObject ?: return@forEachIndexed
                val fn = cobj.obj("function") ?: cobj
                val inputObj = cobj.obj("input")
                val name = firstNonBlank(
                    cobj.str("name"),
                    cobj.str("tool_name"),
                    fn.str("name"),
                    inputObj?.str("name"),
                )
                val id = firstNonBlank(cobj.str("id"), cobj.str("tool_call_id"), cobj.str("call_id"))
                val rawArgs = fn["arguments"] ?: cobj["input"] ?: cobj["arguments"] ?: cobj["args"]
                    ?: cobj["command"] ?: cobj["code"]
                val arguments = jsonText(rawArgs)
                val output = toolOutputOf(cobj)
                val key = if (!id.isNullOrBlank()) "tool-$id" else "tool-${row.hashCode()}-$i"
                val idx = out.size
                out.add(
                    ChatMessage(
                        key = key,
                        role = "tool",
                        text = "",
                        toolName = name,
                        toolId = id,
                        toolInput = arguments,
                        toolOutput = output,
                        board = boardForTool(name, arguments, output),
                    )
                )
                if (!id.isNullOrBlank()) callsById[id] = idx
            }
        }
    }
    return out
}

/**
 * Convert a TranscriptMessage / StoredTranscriptRow to a ChatMessage. An assistant row with no
 * text and no reasoning is a tool-call turn: there's nothing to show, so it's dropped.
 */
fun messageFromRow(row: JsonObject): ChatMessage? = messagesFromRows(listOf(row)).firstOrNull()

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
