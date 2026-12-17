package app.hermesconduit.net

import android.util.Base64
import app.hermesconduit.model.TerminalRow
import app.hermesconduit.model.int
import app.hermesconduit.model.obj
import app.hermesconduit.model.parseTerminalRow
import app.hermesconduit.model.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * One `/terminals/socket` WebSocket to the conduit_push plugin (docs/CONTRACT_CARDS.md §5.8).
 * Frames are JSON: server→client `hello` / `output` (base64 PTY bytes) / `exit`; client→server
 * `input` (utf-8 text) / `resize`. Reconnect with `since = <last end>` to replay missed bytes.
 */
class PluginTerminalSocket(
    private val api: HermesApi,
    private val terminalId: String,
    private val since: Int,
    private val listener: Listener,
) {
    interface Listener {
        fun onOpen()
        fun onHello(row: TerminalRow?, start: Int, end: Int)
        fun onOutput(text: String, end: Int)
        fun onExit(code: Int?, end: Int)
        fun onClosed(reason: String)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var socket: WebSocket? = null
    @Volatile private var closed = false

    private val wsListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            listener.onOpen()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val obj = try {
                json.parseToJsonElement(text) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return
            when (obj.str("type")) {
                "hello" -> listener.onHello(
                    obj.obj("terminal")?.let(::parseTerminalRow),
                    obj.int("start") ?: 0,
                    obj.int("end") ?: 0,
                )
                "output" -> {
                    val b64 = obj.str("b64") ?: return
                    val bytes = try {
                        Base64.decode(b64, Base64.DEFAULT)
                    } catch (_: Exception) {
                        return
                    }
                    listener.onOutput(String(bytes, Charsets.UTF_8), obj.int("end") ?: 0)
                }
                "exit" -> {
                    val code = if (obj.containsKey("code") && obj["code"] !is JsonNull) obj.int("code") else null
                    listener.onExit(code, obj.int("end") ?: 0)
                }
            }
        }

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
            listener.onClosed(t.message ?: "Terminal connection failed")
        }
    }

    suspend fun connect() {
        val ticket = api.mintTicket()
        val url = api.httpUrl("/api/plugins/conduit_push/terminals/socket").newBuilder()
            .addQueryParameter("id", terminalId)
            .addQueryParameter("since", since.toString())
            .addQueryParameter("ticket", ticket)
            .build()
        val req = Request.Builder().url(url).header("X-Conduit-Client", "android").build()
        socket = api.client.newWebSocket(req, wsListener)
    }

    fun sendInput(data: String) {
        send(buildJsonObject {
            put("type", "input")
            put("data", data)
        })
    }

    fun sendResize(cols: Int, rows: Int) {
        send(buildJsonObject {
            put("type", "resize")
            put("cols", cols)
            put("rows", rows)
        })
    }

    private fun send(frame: JsonObject) {
        socket?.send(frame.toString())
    }

    fun close() {
        closed = true
        socket?.close(1000, "bye")
        socket = null
    }

    private fun describeClose(code: Int, reason: String): String = when (code) {
        4401 -> "Terminal auth failed"
        4403 -> "Terminals are off or refused"
        4404 -> "Terminal closed"
        4408 -> "Terminal client too slow"
        4500 -> "Terminal relay failed"
        else -> if (reason.isBlank()) "Terminal closed ($code)" else "Terminal closed: $reason"
    }
}
