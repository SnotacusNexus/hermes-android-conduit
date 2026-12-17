package app.hermesconduit.net

import android.util.Base64
import app.hermesconduit.model.bool
import app.hermesconduit.model.obj
import app.hermesconduit.model.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * `GET /local-live/status` (docs/CONTRACT_VOICE.md §3.5). Only the fields the call screen needs;
 * the response's `api_key` is a per-profile secret and is deliberately never read or logged.
 */
data class LocalLiveStatus(
    val available: Boolean,
    val reason: String?,
    val speechServerUrl: String?,
    val driveTurns: Boolean,
    val inCall: Boolean,
    val answersAlone: Boolean,
    val modelName: String?,
    val ownModel: Boolean = false,
    val frontModelConfigured: Boolean = false,
    val frontModelAvailable: Boolean = false,
    val frontModelName: String? = null,
)

object LocalLiveApi {
    const val STATUS_PATH = "/api/plugins/conduit_push/local-live/status"
    const val SOCKET_PATH = "/api/plugins/conduit_push/local-live/socket"
    /** OpenAI Realtime PCM rate, both ways (input is recorded at 24 kHz or upsampled from 16 kHz). */
    const val SAMPLE_RATE = 24000

    /** Readiness marker probe timeout (contract §3.5: "up to 90 s"). */
    const val READINESS_TIMEOUT_MS = 90_000L

    /** Host relay idle timer is 60 s; iOS pings every 20 s. */
    const val KEEPALIVE_MS = 20_000L

    /** Max Unicode code points per `conduit.turn.delta` frame (plugin takes up to 8000). */
    const val MAX_DELTA_CHARS = 4000

    /** Greeting sent back as the readiness check's reply (plugin reads it aloud when it can). */
    const val DEFAULT_GREETING = "Hi, I'm listening."

    /** Instructions sent with `conduit.agent` when agent mode is on (plain spoken sentences). */
    const val AGENT_INSTRUCTIONS =
        "You are Hermes on a live voice call, speaking aloud through the user's speech server. " +
            "Keep replies short and in plain spoken sentences, with no markdown, lists, code or links."

    suspend fun status(api: HermesApi): LocalLiveStatus? = try {
        api.get(STATUS_PATH, timeoutMs = 30_000)?.let(::parseStatus)
    } catch (_: Exception) {
        null
    }

    fun parseStatus(res: JsonObject): LocalLiveStatus {
        val server = res.obj("speech_server")
        val front = res.obj("front_model")
        return LocalLiveStatus(
            available = res.bool("available") == true,
            reason = res.str("reason")?.takeIf { it.isNotBlank() }
                ?: server?.str("reason")?.takeIf { it.isNotBlank() },
            speechServerUrl = server?.str("url"),
            driveTurns = server?.bool("drive_turns") == true,
            inCall = res.bool("in_call") == true,
            answersAlone = res.bool("answers_alone") == true,
            modelName = res.str("model_name"),
            ownModel = server?.bool("own_model") == true,
            frontModelConfigured = front?.bool("configured") == true,
            frontModelAvailable = front?.bool("available") == true,
            frontModelName = front?.str("model")?.takeIf { it.isNotBlank() },
        )
    }

    /** `session.update` exactly as iOS LocalLiveProtocol.sessionUpdate sends it. */
    fun sessionUpdate(): String = buildJsonObject {
        put("type", "session.update")
        putJsonObject("session") {
            put("type", "realtime")
            putJsonArray("output_modalities") { add(kotlinx.serialization.json.JsonPrimitive("audio")) }
            putJsonObject("audio") {
                putJsonObject("input") {
                    putJsonObject("format") {
                        put("type", "audio/pcm")
                        put("rate", SAMPLE_RATE)
                    }
                    putJsonObject("turn_detection") {
                        put("type", "server_vad")
                        put("create_response", true)
                        put("interrupt_response", true)
                    }
                }
                putJsonObject("output") {
                    putJsonObject("format") {
                        put("type", "audio/pcm")
                        put("rate", SAMPLE_RATE)
                    }
                }
            }
        }
    }.toString()

    /**
     * `session.update` for a Classic speak socket (`?mode=speak`): transcription/VAD off
     * (`create_response:false`), so a read-back server accepts it; the plugin's drive adds the
     * read-aloud instructions.
     */
    fun speakSessionUpdate(): String = buildJsonObject {
        put("type", "session.update")
        putJsonObject("session") {
            put("type", "realtime")
            putJsonArray("output_modalities") { add(JsonPrimitive("audio")) }
            putJsonObject("audio") {
                putJsonObject("input") {
                    putJsonObject("format") {
                        put("type", "audio/pcm")
                        put("rate", SAMPLE_RATE)
                    }
                    putJsonObject("turn_detection") {
                        put("type", "server_vad")
                        put("create_response", false)
                        put("interrupt_response", false)
                    }
                }
                putJsonObject("output") {
                    putJsonObject("format") {
                        put("type", "audio/pcm")
                        put("rate", SAMPLE_RATE)
                    }
                }
            }
        }
    }.toString()

    /** Classic speak: the words to read back as a user item (plugin remembers them for the route). */
    fun speakItem(text: String): String = buildJsonObject {
        put("type", "conversation.item.create")
        putJsonObject("item") {
            put("type", "message")
            put("role", "user")
            putJsonArray("content") {
                add(buildJsonObject {
                    put("type", "input_text")
                    put("text", text)
                })
            }
        }
    }.toString()

    fun speakResponseCreate(): String = buildJsonObject { put("type", "response.create") }.toString()

    /** Agent mode setup: sent before `session.update` (contract §3.5). */
    fun agentConfigure(instructions: String, tools: JsonArray = JsonArray(emptyList())): String =
        buildJsonObject {
            put("type", "conduit.agent")
            put("instructions", instructions)
            put("tools", tools)
        }.toString()

    fun readinessCheck(marker: String): String = buildJsonObject {
        put("type", "response.create")
        putJsonObject("response") {
            put("conversation", "none")
            putJsonArray("input") {
                add(buildJsonObject {
                    put("type", "message")
                    put("role", "user")
                    putJsonArray("content") {
                        add(buildJsonObject {
                            put("type", "input_text")
                            put("text", marker)
                        })
                    }
                })
            }
        }
    }.toString()

    /** `text` split into frames the plugin takes whole (counted in code points, like the iOS client). */
    fun deltaChunks(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        if (text.codePointCount(0, text.length) <= MAX_DELTA_CHARS) return listOf(text)
        val out = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val remaining = text.codePointCount(start, text.length)
            val end = if (remaining <= MAX_DELTA_CHARS) text.length
            else text.offsetByCodePoints(start, MAX_DELTA_CHARS)
            out.add(text.substring(start, end))
            start = end
        }
        return out
    }
}

/**
 * One `/local-live/socket` WebSocket to the conduit_push plugin (docs/CONTRACT_VOICE.md §3.5, §6, §7).
 *
 * The plugin relays every frame verbatim to/from the user's speech server (OpenAI Realtime dialect)
 * and keeps the `conduit.*` turn frames for itself:
 *  - server→client: `conduit.turn {turn_id,text}`, `conduit.turn.cancel {turn_id}`
 *  - client→server: `conduit.turn.delta`, `conduit.turn.done` / `conduit.turn.error`, `conduit.ping`
 *
 * Audio is base64 PCM16 24 kHz inside JSON (`input_audio_buffer.append` out,
 * `response.output_audio.delta` / `response.audio.delta` in). Callbacks arrive on OkHttp's reader
 * thread; the owner is responsible for hopping to its own thread.
 */
class LocalLiveSocket(
    private val api: HermesApi,
    private val listener: Listener,
    /** Classic voice's reply voice: dials `/local-live/socket?mode=speak` (a "speaks" call). */
    val speak: Boolean = false,
) {

    interface Listener {
        fun onOpen()
        fun onSessionUpdated()
        fun onError(message: String)
        fun onAudioDelta(pcm: ByteArray)
        fun onSpeechStarted()
        fun onSpeechStopped()
        fun onInputTranscript(text: String, final: Boolean)
        fun onOutputTranscript(text: String, final: Boolean)
        fun onTurn(turnId: String, text: String)
        fun onTurnCancel(turnId: String)
        fun onStopPlayback()
        fun onClosed(reason: String)
        /** `response.done` with its status (completed/cancelled/failed); null when absent. */
        fun onResponseDone(status: String?) {}
        /** Agent mode: the server's model called a tool the phone owns (contract §3.5). */
        fun onToolCall(callId: String, name: String, arguments: String) {}
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var socket: WebSocket? = null
    @Volatile private var closed = false

    private val wsListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            listener.onOpen()
        }

        override fun onMessage(webSocket: WebSocket, text: String) = onFrame(text)

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (closed) return
            closed = true
            listener.onClosed(describeClose(code, reason))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (closed) return
            closed = true
            val detail = response?.let { "HTTP ${it.code}" }
            listener.onClosed(t.message ?: detail ?: "Local Live connection failed")
        }
    }

    suspend fun connect() {
        val ticket = api.mintTicket()
        val builder = api.httpUrl(LocalLiveApi.SOCKET_PATH).newBuilder()
            .addQueryParameter("ticket", ticket)
        if (speak) builder.addQueryParameter("mode", "speak")
        val url = builder.build()
        val req = Request.Builder()
            .url(url)
            .header("X-Conduit-Client", "android")
            .build()
        socket = api.client.newWebSocket(req, wsListener)
    }

    fun close() {
        closed = true
        socket?.close(1000, "bye")
        socket = null
    }

    // ------------------------------------------------------------ frames out

    fun sendSessionUpdate() = send(LocalLiveApi.sessionUpdate())

    fun sendSpeakSessionUpdate() = send(LocalLiveApi.speakSessionUpdate())

    /** Classic speak request: user item with the words, then response.create to read them back. */
    fun sendSpeak(text: String) {
        send(LocalLiveApi.speakItem(text))
        send(LocalLiveApi.speakResponseCreate())
    }

    fun sendAgent(instructions: String = LocalLiveApi.AGENT_INSTRUCTIONS, tools: JsonArray = JsonArray(emptyList())) =
        send(LocalLiveApi.agentConfigure(instructions, tools))

    fun sendToolResult(callId: String, output: String, speak: Boolean = false) {
        send(buildJsonObject {
            put("type", "conduit.tool.result")
            put("call_id", callId)
            put("output", output.take(16_000))
            if (speak) put("speak", true)
        }.toString())
    }

    fun sendReadiness(marker: String) = send(LocalLiveApi.readinessCheck(marker))

    fun sendPing() = send(buildJsonObject { put("type", "conduit.ping") }.toString())

    fun sendAudio(pcm: ByteArray) {
        if (pcm.isEmpty()) return
        val b64 = Base64.encodeToString(pcm, Base64.NO_WRAP)
        send(buildJsonObject {
            put("type", "input_audio_buffer.append")
            put("audio", b64)
        }.toString())
    }

    fun sendResponseCancel() = send(buildJsonObject { put("type", "response.cancel") }.toString())

    fun sendTurnDelta(turnId: String, text: String) {
        for (chunk in LocalLiveApi.deltaChunks(text)) {
            send(buildJsonObject {
                put("type", "conduit.turn.delta")
                put("turn_id", turnId)
                put("text", chunk)
            }.toString())
        }
    }

    fun sendTurnDone(turnId: String) {
        send(buildJsonObject {
            put("type", "conduit.turn.done")
            put("turn_id", turnId)
        }.toString())
    }

    fun sendTurnError(turnId: String, message: String) {
        send(buildJsonObject {
            put("type", "conduit.turn.error")
            put("turn_id", turnId)
            put("message", message.take(500))
        }.toString())
    }

    private fun send(frame: String): Boolean = socket?.send(frame) ?: false

    // ------------------------------------------------------------- frames in

    private fun onFrame(text: String) {
        val obj = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return
        when (obj.str("type")) {
            // Plugin turn frames first.
            "conduit.turn" -> {
                val id = obj.str("turn_id") ?: return
                if (id.isEmpty()) return
                listener.onTurn(id, obj.str("text") ?: "")
            }
            "conduit.turn.cancel" -> {
                val id = obj.str("turn_id") ?: return
                if (id.isNotEmpty()) listener.onTurnCancel(id)
            }
            "conduit.agent.ready", "conduit.tool.late" -> {}
            "conduit.tool.call" -> {
                val callId = obj.str("call_id") ?: return
                val name = obj.str("name") ?: return
                if (callId.isEmpty() || name.isEmpty()) return
                val raw = obj["arguments"]
                val args = when {
                    raw is JsonPrimitive && raw.isString -> raw.content
                    raw != null && raw !is JsonNull -> raw.toString()
                    else -> "{}"
                }
                listener.onToolCall(callId, name, args)
            }
            // Speech server events (OpenAI Realtime dialect, §3.4/§3.5).
            "session.created" -> {}
            "session.updated" -> listener.onSessionUpdated()
            "error" -> listener.onError(errorMessage(obj))
            "response.output_audio.delta", "response.audio.delta" -> {
                val b64 = obj.str("delta") ?: obj.str("audio") ?: return
                val pcm = try {
                    Base64.decode(b64, Base64.DEFAULT)
                } catch (_: Exception) {
                    return
                }
                if (pcm.isNotEmpty()) listener.onAudioDelta(pcm)
            }
            "response.output_audio_transcript.delta", "response.audio_transcript.delta" -> {
                val d = obj.str("delta") ?: return
                if (d.isNotEmpty()) listener.onOutputTranscript(d, final = false)
            }
            "response.output_audio_transcript.done", "response.audio_transcript.done" -> {
                val t = obj.str("transcript") ?: obj.str("text")
                listener.onOutputTranscript(t ?: "", final = true)
            }
            "conversation.item.input_audio_transcription.delta" -> {
                val d = obj.str("delta") ?: return
                if (d.isNotEmpty()) listener.onInputTranscript(d, final = false)
            }
            "conversation.item.input_audio_transcription.completed" -> {
                val t = obj.str("transcript") ?: obj.str("text") ?: ""
                listener.onInputTranscript(t, final = true)
            }
            "conversation.item.input_audio_transcription.failed" -> {
                listener.onInputTranscript("", final = true)
            }
            "input_audio_buffer.speech_started" -> {
                listener.onStopPlayback()
                listener.onSpeechStarted()
            }
            "input_audio_buffer.speech_stopped" -> listener.onSpeechStopped()
            "output_audio_buffer.clear", "output_audio_buffer.cleared",
            "response.cancel", "response.cancelled" -> listener.onStopPlayback()
            "response.done" -> {
                val status = obj.obj("response")?.str("status")
                if (status == "cancelled") listener.onStopPlayback()
                listener.onResponseDone(status)
            }
        }
    }

    private fun errorMessage(obj: JsonObject): String {
        val err = obj.obj("error")
        return err?.str("message")?.takeIf { it.isNotBlank() }
            ?: err?.str("code")
            ?: obj.str("message")?.takeIf { it.isNotBlank() }
            ?: "Your speech server reported an error."
    }

    private fun describeClose(code: Int, reason: String): String = when (code) {
        4401 -> "Sign-in to the dashboard expired. Reconnect and try again."
        4400 -> if (reason.isBlank()) "Local Live refused the connection" else reason
        4429 -> "Too many Local Live connections. Try again shortly."
        4503 -> "Local Live isn't configured on this Hermes host" + (if (reason.isBlank()) "." else ": $reason")
        4502 -> "Could not reach the speech server from the Hermes host" +
            if (reason.isBlank()) "." else " ($reason)"
        4500 -> "Local Live relay failed" + (if (reason.isBlank()) "." else ": $reason")
        else -> if (reason.isBlank()) "Local Live closed ($code)" else reason
    }
}
