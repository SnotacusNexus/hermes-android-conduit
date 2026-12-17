package app.hermesconduit.net

import app.hermesconduit.model.KanbanLiveEvent
import app.hermesconduit.model.parseKanbanEventFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Signals a [KanbanEventSocket] emits on OkHttp's reader thread (the owner hops threads). */
sealed class KanbanWsSignal {
    object Open : KanbanWsSignal()
    data class Events(val events: List<KanbanLiveEvent>, val cursor: Long?) : KanbanWsSignal()
    data class Closed(val code: Int, val reason: String, val httpCode: Int? = null) : KanbanWsSignal()
}

/**
 * One `WS /api/plugins/kanban/events` connection (docs/CONTRACT_TASKS_FEEDS.md §5).
 *
 * Auth is the dashboard's canonical WS gate: a fresh single-use ticket minted with
 * `POST /api/auth/ws-ticket` on every connect (`?ticket=`), plus `?board=<slug>` (pinned at
 * handshake — a board change opens a new socket). `since` is only sent when a valid cursor
 * exists (> 0); omitting it starts at the board's current tail and never replays history.
 * Server frames: `{"events":[{id,task_id,run_id,kind,payload,created_at}],"cursor":int}` —
 * every event is an invalidation, REST (`GET /board`) stays authoritative.
 */
class KanbanEventSocket(
    private val api: HermesApi,
    private val boardSlug: String?,
    private val since: Long?,
    private val onSignal: (KanbanWsSignal) -> Unit,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var socket: WebSocket? = null
    @Volatile private var closed = false

    private val wsListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (!closed) onSignal(KanbanWsSignal.Open)
        }

        override fun onMessage(webSocket: WebSocket, text: String) = onFrame(text)

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (closed) return
            closed = true
            onSignal(KanbanWsSignal.Closed(code, reason))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (closed) return
            closed = true
            onSignal(KanbanWsSignal.Closed(0, t.message ?: "Kanban events connection failed", response?.code))
        }
    }

    /** Mints a fresh single-use ticket and dials the events socket. Throws when minting fails. */
    suspend fun connect() {
        val ticket = api.mintTicket()
        val params = LinkedHashMap<String, String>()
        if (!boardSlug.isNullOrBlank()) params["board"] = boardSlug
        if (since != null && since > 0) params["since"] = since.toString()
        val url = api.wsPathUrl(EVENTS_PATH, ticket, params)
        val req = Request.Builder().url(url).header("X-Conduit-Client", "android").build()
        socket = api.client.newWebSocket(req, wsListener)
    }

    fun close() {
        closed = true
        try {
            socket?.close(1000, "bye")
        } catch (_: Exception) {
        }
        socket = null
    }

    private fun onFrame(text: String) {
        if (closed) return
        val obj = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return
        val frame = parseKanbanEventFrame(obj) ?: return
        onSignal(KanbanWsSignal.Events(frame.events, frame.cursor))
    }

    companion object {
        const val EVENTS_PATH = "/api/plugins/kanban/events"
    }
}
