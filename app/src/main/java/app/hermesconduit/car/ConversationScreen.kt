package app.hermesconduit.car

import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.messaging.model.CarMessage
import androidx.car.app.messaging.model.ConversationCallback
import androidx.car.app.messaging.model.ConversationItem
import androidx.car.app.model.Action
import androidx.car.app.model.CarText
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Template
import androidx.core.app.Person
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.ChatMessage

/**
 * Templated conversation (Car App Library API 7): a [ListTemplate] holding one [ConversationItem]
 * for the chosen chat. The host reads the last ≤5 messages aloud; dictation comes back through
 * [ConversationCallback.onTextReply] → `sendQuickReplyToSession` (prompt.submit on that session).
 *
 * A null [sessionId] follows the open chat (used by New chat); an explicit id reopens that chat on
 * the phone so `state.messages` streams in (same as CarPlay opening the chat on the iPhone).
 */
class ConversationScreen(carContext: CarContext, private val sessionId: String?) : Screen(carContext) {
    private val vm: ConduitViewModel = CarAutoBridge.vm(carContext)

    init {
        if (!sessionId.isNullOrBlank()) CarAutoBridge.requestOpenSession(vm, sessionId)
        CarAutoBridge.observe(this, vm) { CarAutoBridge.conversationSignature(it, sessionId) }
    }

    override fun onGetTemplate(): Template {
        val st = vm.state.value
        val cur = st.current
        val sid = sessionId?.takeIf { it.isNotBlank() } ?: cur?.id
        val loaded = cur != null && (sessionId.isNullOrBlank() || cur.id == sessionId)
        val rowTitle = st.sessions.firstOrNull { it.id == sid }?.title
            ?: cur?.takeIf { it.id == sid }?.title
        val title = rowTitle?.trim()?.ifBlank { null } ?: "Chat"

        // ConversationItem.validateSender requires both a name and a key on every Person.
        val selfPerson = Person.Builder().setName("You").setKey("conduit-self").build()
        val hermesPerson = Person.Builder().setName("Hermes").setKey("hermes").build()

        val visible: List<ChatMessage> = if (loaded) {
            st.messages
                .filter { it.role == "user" || it.role == "assistant" }
                .filter { it.text.isNotBlank() }
        } else {
            emptyList()
        }

        val now = System.currentTimeMillis()
        val carMessages = ArrayList<CarMessage>()
        val tail = visible.takeLast(if (st.busy && visible.lastOrNull()?.role == "user") 4 else 5)
        tail.forEachIndexed { idx, msg ->
            val body = msg.text.trim().take(2000)
            if (body.isEmpty()) return@forEachIndexed
            val fromUser = msg.role == "user"
            carMessages += CarMessage.Builder()
                .setSender(if (fromUser) selfPerson else hermesPerson)
                .setBody(CarText.create(body))
                .setReceivedTimeEpochMillis(now - (tail.size - idx).toLong() * 1000L)
                .setRead(true)
                .build()
        }
        if (st.busy && visible.lastOrNull()?.let { it.role == "user" || it.streaming } != false) {
            if (carMessages.size >= 5) carMessages.removeAt(0)
            carMessages += CarMessage.Builder()
                .setSender(hermesPerson)
                .setBody(CarText.create("Thinking…"))
                .setReceivedTimeEpochMillis(now)
                .setRead(true)
                .build()
        }
        if (carMessages.isEmpty()) {
            val placeholder = when {
                !st.connected -> "Connecting to Hermes…"
                !loaded -> "Opening chat…"
                st.busy -> "Thinking…"
                else -> "No messages yet. Reply by voice to ask Hermes."
            }
            carMessages += CarMessage.Builder()
                .setSender(hermesPerson)
                .setBody(CarText.create(placeholder))
                .setReceivedTimeEpochMillis(now)
                .setRead(true)
                .build()
        }

        val callback = object : ConversationCallback {
            override fun onMarkAsRead() {
                android.util.Log.i("ConduitReply", "car onMarkAsRead sid=" + (sid?.take(8) ?: "-"))
                val ctx = carContext.applicationContext ?: carContext
                CarAutoBridge.markConversationRead(ctx, sid)
            }

            override fun onTextReply(text: String) {
                val trimmed = text.trim()
                android.util.Log.i(
                    "ConduitReply",
                    "car onTextReply len=" + trimmed.length + " sid=" + (sid?.take(8) ?: "-"),
                )
                val toastText = if (sid.isNullOrBlank() || trimmed.isEmpty()) {
                    "No chat open"
                } else {
                    val ok = CarAutoBridge.sendQuickReplyToSession(vm, sid, trimmed)
                    if (ok) "Sent to Hermes" else "Not connected — open Conduit to reply"
                }
                Handler(Looper.getMainLooper()).post {
                    runCatching { CarToast.makeText(carContext, toastText, CarToast.LENGTH_SHORT).show() }
                }
            }
        }

        val item = ConversationItem.Builder()
            .setId(sid ?: "conduit-new")
            .setTitle(CarText.create(title.take(60)))
            .setSelf(selfPerson)
            .setGroupConversation(false)
            .setMessages(carMessages)
            .setConversationCallback(callback)
            .build()

        val list = ItemList.Builder().addItem(item).build()
        return ListTemplate.Builder()
            .setTitle(title.take(60))
            .setHeaderAction(Action.BACK)
            .setSingleList(list)
            .build()
    }
}
