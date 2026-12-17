package app.hermesconduit

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.model.ChatMessage
import app.hermesconduit.model.SessionRow
import app.hermesconduit.model.StreamEvent
import app.hermesconduit.model.bool
import app.hermesconduit.model.messageFromRow
import app.hermesconduit.model.parseSessionRow
import app.hermesconduit.model.obj
import app.hermesconduit.model.str
import app.hermesconduit.net.HermesApi
import app.hermesconduit.net.HermesRpc
import app.hermesconduit.net.ServerRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

data class ApprovalRequest(
    val requestId: String,
    val sessionId: String,
    val command: String,
    val description: String,
    val choices: List<String>,
)

data class ClarifyQuestion(
    val qid: String,
    val question: String,
    val choices: List<String>,
    val multiSelect: Boolean,
)

data class ClarifyRequest(val requestId: String, val sessionId: String, val questions: List<ClarifyQuestion>)

data class ConduitUiState(
    val baseUrl: String = "",
    val username: String = "",
    val password: String = "",
    val token: String = "",
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val error: String? = null,
    val sessions: List<SessionRow> = emptyList(),
    val loadingSessions: Boolean = false,
    val current: SessionRow? = null,
    val messages: List<ChatMessage> = emptyList(),
    val busy: Boolean = false,
    val approval: ApprovalRequest? = null,
    val clarify: ClarifyRequest? = null,
)

class ConduitViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ConnectionStore(app)

    private val _state = MutableStateFlow(
        ConduitUiState(
            baseUrl = store.baseUrl,
            username = store.username,
            password = store.password,
            token = store.token,
        )
    )
    val state: StateFlow<ConduitUiState> = _state.asStateFlow()

    private var rpc: HermesRpc? = null
    private var eventJob: Job? = null
    private var closedJob: Job? = null
    private var requestJob: Job? = null

    fun setBaseUrl(v: String) {
        store.baseUrl = v.trim()
        _state.update { it.copy(baseUrl = v.trim()) }
    }

    fun setUsername(v: String) {
        store.username = v.trim()
        _state.update { it.copy(username = v.trim()) }
    }

    fun setPassword(v: String) {
        store.password = v
        _state.update { it.copy(password = v) }
    }

    fun setToken(v: String) {
        store.token = v.trim()
        _state.update { it.copy(token = v.trim()) }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun connect() {
        val s = _state.value
        if (s.connecting) return
        viewModelScope.launch {
            _state.update { it.copy(connecting = true, error = null) }
            try {
                val api = HermesApi(s.baseUrl, s.token)
                if (s.username.isNotBlank() && s.password.isNotEmpty()) {
                    api.loginPassword(s.username, s.password)
                }
                val client = HermesRpc(api)
                client.connect()
                rpc = client

                eventJob?.cancel()
                eventJob = launch {
                    client.events.collect { onEvent(it) }
                }
                requestJob?.cancel()
                requestJob = launch {
                    client.requests.collect { onServerRequest(it) }
                }
                closedJob?.cancel()
                closedJob = launch {
                    client.closed.collect { reason ->
                        if (reason != null && rpc === client) {
                            rpc = null
                            _state.update { it.copy(connected = false, error = reason) }
                        }
                    }
                }
                _state.update { it.copy(connected = true, connecting = false) }
                launch {
                    try {
                        client.call("client.capabilities", buildJsonObject { put("server_requests", true) })
                    } catch (_: Exception) {
                    }
                }
                loadSessions()
            } catch (e: Exception) {
                _state.update { it.copy(connecting = false, error = e.message ?: "Connection failed") }
            }
        }
    }

    fun disconnect() {
        rpc?.close()
        rpc = null
        eventJob?.cancel()
        closedJob?.cancel()
        requestJob?.cancel()
        _state.update { it.copy(connected = false, current = null, messages = emptyList()) }
    }

    fun loadSessions() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingSessions = true) }
            try {
                val res = client.call("session.list", buildJsonObject { put("limit", 200) })
                val arr = (res.jsonObject as? JsonObject)?.get("sessions") as? JsonArray
                val rows = arr?.mapNotNull { (it as? JsonObject)?.let(::parseSessionRow) } ?: emptyList()
                _state.update { it.copy(sessions = rows, loadingSessions = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loadingSessions = false, error = e.message) }
            }
        }
    }

    fun newSession() {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                // A session authority (webapp) rejects `cols` and wants source "gui" + request_id.
                val createParams = if (client.sessionAuthority.value) buildJsonObject {
                    put("source", "gui")
                    put("request_id", UUID.randomUUID().toString())
                } else buildJsonObject {
                    put("cols", 96)
                    put("source", "desktop")
                }
                val res = client.call("session.create", createParams)
                val sid = res.jsonObject.str("session_id") ?: return@launch
                val row = SessionRow(id = sid, title = "New chat")
                _state.update { it.copy(current = row, messages = emptyList(), busy = false) }
                loadSessions()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun openSession(row: SessionRow) {
        val client = rpc ?: return
        _state.update { it.copy(current = row, messages = emptyList(), busy = false, error = null) }
        viewModelScope.launch {
            try {
                val res = client.call("session.resume", buildJsonObject {
                    put("session_id", row.id)
                    put("cols", 96)
                    put("source", "desktop")
                }, timeoutMs = 120_000)
                val msgs = (res.jsonObject["messages"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonObject)?.let(::messageFromRow) }
                    ?: emptyList()
                _state.update { it.copy(messages = msgs) }
                // Approvals/clarify requests still waiting (reconnect snapshot).
                (res.jsonObject["open_requests"] as? JsonArray)?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    val id = o.str("id") ?: return@forEach
                    val method = o.str("method") ?: return@forEach
                    onServerRequest(ServerRequest(id, method, o.obj("params") ?: JsonObject(emptyMap())))
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun closeSession() {
        _state.update { it.copy(current = null, messages = emptyList()) }
        loadSessions()
    }

    fun sendPrompt(text: String) {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        if (text.isBlank()) return
        val userMsg = ChatMessage(key = "u-" + UUID.randomUUID(), role = "user", text = text)
        _state.update { it.copy(messages = it.messages + userMsg, error = null) }
        viewModelScope.launch {
            try {
                // A session authority admits a prompt by its own id and rejects extra keys like `surface`.
                client.call("prompt.submit", buildJsonObject {
                    put("session_id", cur.id)
                    put("text", text)
                    if (client.sessionAuthority.value) put("submission_id", UUID.randomUUID().toString())
                })
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun interrupt() {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            try {
                client.call("session.interrupt", buildJsonObject { put("session_id", cur.id) })
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    // ------------------------------------------------------- server->client requests

    private fun onServerRequest(req: ServerRequest) {
        val curId = _state.value.current?.id
        val reqSid = req.params.str("session_id") ?: ""
        // Only surface prompts for the chat that is open (or session-less prompts).
        val forUs = curId == null || reqSid.isEmpty() || reqSid == curId
        when (req.method) {
            "approval" -> {
                if (!forUs) return
                val p = req.params
                val choices = (p["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                    ?: listOf("approve", "deny")
                _state.update {
                    it.copy(
                        approval = ApprovalRequest(
                            requestId = req.id,
                            sessionId = p.str("session_id") ?: "",
                            command = p.str("command") ?: "",
                            description = p.str("description") ?: "",
                            choices = choices,
                        )
                    )
                }
            }
            "clarify" -> {
                if (!forUs) return
                val p = req.params
                val qs = (p["questions"] as? JsonArray)?.mapNotNull { el ->
                    val q = el as? JsonObject ?: return@mapNotNull null
                    ClarifyQuestion(
                        qid = q.str("qid") ?: "",
                        question = q.str("question") ?: "",
                        choices = (q["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
                        multiSelect = q.bool("multi_select") ?: false,
                    )
                } ?: emptyList()
                _state.update {
                    it.copy(clarify = ClarifyRequest(req.id, p.str("session_id") ?: "", qs))
                }
            }
            else -> rpc?.respondError(req.id, -32601, "not supported by this client")
        }
    }

    fun respondApproval(choice: String) {
        val a = _state.value.approval ?: return
        rpc?.respond(a.requestId, buildJsonObject { put("choice", choice) })
        _state.update { it.copy(approval = null) }
    }

    fun respondClarify(answers: Map<String, String>) {
        val c = _state.value.clarify ?: return
        rpc?.respond(c.requestId, buildJsonObject {
            putJsonObject("answers") { for ((k, v) in answers) put(k, v) }
        })
        _state.update { it.copy(clarify = null) }
    }

    // ------------------------------------------------------------------ events

    private fun onEvent(e: StreamEvent) {
        val cur = _state.value.current
        val mine = cur != null && e.sessionId == cur.id
        when (e.type) {
            "message.start" -> if (mine) appendStreaming()
            "message.delta", "thinking.delta" -> if (mine) appendText(e.text)
            "reasoning.delta", "message.reasoning", "message.reasoning.delta" ->
                if (mine) appendReasoning(e.reasoning ?: e.text)
            "message.complete" -> if (mine) completeMessage(e)
            "message.interim" -> if (mine) appendStreaming()
            "message.error", "error" -> if (mine || e.sessionId.isEmpty()) {
                _state.update {
                    it.copy(messages = it.messages + ChatMessage("e-" + UUID.randomUUID(), "system", e.message ?: "Hermes reported an error.", error = true))
                }
            }
            "message.interrupted", "session.interrupted" -> if (mine) _state.update { it.copy(busy = false) }
            "request.cancel" -> _state.update { st ->
                val rid = e.messageId
                st.copy(
                    approval = if (st.approval?.requestId == rid) null else st.approval,
                    clarify = if (st.clarify?.requestId == rid) null else st.clarify,
                )
            }
            "session.busy" -> if (mine) _state.update { it.copy(busy = e.busy == true) }
            "session.title" -> if (e.sessionId.isNotEmpty() && e.title != null) {
                _state.update { st ->
                    val updated = st.sessions.map { if (it.id == e.sessionId) it.copy(title = e.title) else it }
                    st.copy(
                        sessions = updated,
                        current = st.current?.let { c -> if (c.id == e.sessionId) c.copy(title = e.title) else c },
                    )
                }
            }
            "sessions.changed" -> loadSessions()
        }
    }

    private fun appendStreaming() {
        _state.update { st ->
            val existing = st.messages.lastOrNull()
            if (existing != null && existing.streaming) st
            else st.copy(messages = st.messages + ChatMessage("s-" + UUID.randomUUID(), "assistant", "", streaming = true))
        }
    }

    private fun appendText(text: String) {
        if (text.isEmpty()) return
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            val idx = msgs.indexOfLast { it.streaming }
            if (idx < 0) {
                msgs.add(ChatMessage("s-" + UUID.randomUUID(), "assistant", text, streaming = true))
            } else {
                msgs[idx] = msgs[idx].copy(text = msgs[idx].text + text)
            }
            st.copy(messages = msgs)
        }
    }

    private fun appendReasoning(text: String?) {
        if (text.isNullOrEmpty()) return
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            val idx = msgs.indexOfLast { it.streaming }
            if (idx < 0) {
                msgs.add(ChatMessage("s-" + UUID.randomUUID(), "assistant", "", reasoning = text, streaming = true))
            } else {
                val m = msgs[idx]
                msgs[idx] = m.copy(reasoning = ((m.reasoning ?: "") + text))
            }
            st.copy(messages = msgs)
        }
    }

    private fun completeMessage(e: StreamEvent) {
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            val idx = msgs.indexOfLast { it.streaming }
            val text = e.content ?: e.text
            if (idx < 0) {
                if (!text.isNullOrEmpty()) msgs.add(ChatMessage(e.messageId ?: ("c-" + UUID.randomUUID()), "assistant", text))
            } else {
                val m = msgs[idx]
                msgs[idx] = m.copy(
                    text = text ?: m.text,
                    streaming = false,
                )
            }
            st.copy(messages = msgs, busy = false)
        }
    }
}
