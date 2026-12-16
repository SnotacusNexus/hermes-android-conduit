package app.hermesconduit.net

import app.hermesconduit.model.StreamEvent
import app.hermesconduit.model.parseStreamEvent
import app.hermesconduit.model.str
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * JSON-RPC 2.0 client over the Hermes gateway WebSocket.
 * Frames: {"jsonrpc":"2.0","id":n,"method":"...","params":{...}} ->
 *         {"jsonrpc":"2.0","id":n,"result":{...}} or {"error":{...}}
 * Events: {"jsonrpc":"2.0","method":"event","params":{"type":"message.delta",...}}
 */
class HermesRpc(private val api: HermesApi) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonElement>>()
    private val _events = MutableSharedFlow<StreamEvent>(extraBufferCapacity = 512)
    val events: SharedFlow<StreamEvent> = _events
    private val _closed = MutableStateFlow<String?>(null)
    val closed: StateFlow<String?> = _closed
    /** From the `gateway.ready` event's `session_authority` flag (webapp sessions). */
    private val _sessionAuthority = MutableStateFlow(false)
    val sessionAuthority: StateFlow<Boolean> = _sessionAuthority
    private var socket: WebSocket? = null
    @Volatile private var open = false

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            open = true
        }

        override fun onMessage(webSocket: WebSocket, text: String) = onFrame(text)

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            shutdown(if (reason.isBlank()) "Connection closed ($code)" else "Connection closed: $reason")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            shutdown(t.message ?: "Connection failed")
        }
    }

    suspend fun connect() {
        val ticket = api.mintTicket()
        val request = Request.Builder()
            .url(api.wsUrl(ticket))
            .header("X-Conduit-Client", "android")
            .build()
        socket = api.client.newWebSocket(request, listener)
        withTimeout(15_000) {
            while (!open && _closed.value == null) delay(50)
        }
        _closed.value?.let { throw IllegalStateException(it) }
    }

    fun onFrame(text: String) {
        val obj = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return

        val id = obj["id"]
        if (id is JsonPrimitive && (obj.containsKey("result") || obj.containsKey("error"))) {
            val key = id.longOrNull ?: return
            val waiter = pending.remove(key) ?: return
            val error = obj["error"]
            if (error != null && error != JsonNull) waiter.completeExceptionally(RpcException(error.toString()))
            else waiter.complete(obj["result"] ?: JsonNull)
            return
        }
        if (obj.str("method") == "event") {
            val params = obj["params"] as? JsonObject ?: return
            val ev = parseStreamEvent(params)
            if (ev.type == "gateway.ready") _sessionAuthority.value = ev.authority == true
            _events.tryEmit(ev)
        }
    }

    suspend fun call(
        method: String,
        params: JsonObject = buildJsonObject { },
        timeoutMs: Long = 30_000,
    ): JsonElement {
        val id = nextId.getAndIncrement()
        val waiter = CompletableDeferred<JsonElement>()
        pending[id] = waiter
        val frame = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        val sent = socket?.send(frame.toString()) ?: false
        if (!sent) {
            pending.remove(id)
            throw IllegalStateException("Not connected")
        }
        return try {
            withTimeout(timeoutMs) { waiter.await() }
        } finally {
            pending.remove(id)
        }
    }

    fun close() {
        socket?.close(1000, "bye")
        socket = null
        open = false
    }

    private fun shutdown(reason: String) {
        if (_closed.value != null) return
        _closed.value = reason
        pending.values.forEach { it.cancel() }
        pending.clear()
    }
}
