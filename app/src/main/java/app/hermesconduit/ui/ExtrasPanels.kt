package app.hermesconduit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.SpeechPreset
import app.hermesconduit.model.WaitingAskedQuestion
import app.hermesconduit.model.WaitingCard
import app.hermesconduit.model.WaitingCardQuestion
import app.hermesconduit.model.WaitingReply
import app.hermesconduit.model.WaitingRow

// ------------------------------------------------------------------ helpers

private fun waitingAge(at: Double?): String {
    if (at == null || at <= 0) return ""
    val secs = (System.currentTimeMillis() / 1000.0 - at).toLong().coerceAtLeast(0)
    return when {
        secs < 60 -> "${secs}s ago"
        secs < 3600 -> "${secs / 60}m ago"
        secs < 86400 -> "${secs / 3600}h ago"
        else -> "${secs / 86400}d ago"
    }
}

private fun waitingKindLabel(kind: String): String = when (kind) {
    "approval" -> "Approval"
    "question" -> "Question"
    "workstream" -> "Workstream"
    else -> kind.replaceFirstChar { it.uppercase() }
}

private fun workReasonLabel(reason: String?): String = when (reason) {
    "screen" -> "Wants the screen"
    "interrupted" -> "Cut off by a restart"
    "needs_you" -> "Needs you"
    else -> reason.orEmpty()
}

@Composable
private fun Banner(text: String, error: Boolean, onDismiss: (() -> Unit)? = null) {
    Surface(
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp)) {
            Text(
                text,
                color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            if (onDismiss != null) TextButton(onClick = onDismiss) { Text("✕") }
        }
    }
}

// ----------------------------------------------------------- Waiting screen

/**
 * "Waiting" / Needs you screen: what Hermes waits on (`GET /waiting`, waiting.py) — approvals,
 * questions and workstream waits, plus the bot's open questions and the recent reply feed.
 * Polls every 15 s while visible; actions:
 *  - approvals: Deny via `POST /waiting/approval` (pushed approvals only; Approve stays on the
 *    chat card / notification because the list never exposes the command_sha it needs);
 *  - questions with a kept `decision` card: answer via `POST /waiting/answer`;
 *  - asked questions (`questions[]`): approve/decline/answer/dismiss via `/workstreams/{id}/{action}`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WaitingScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val ep = state.extrasPanels
    val listing = ep.waitingListing
    var cardRow by remember { mutableStateOf<WaitingRow?>(null) }
    var askedAnswer by remember { mutableStateOf<WaitingAskedQuestion?>(null) }

    cardRow?.let { row ->
        val card = row.card
        if (card != null) {
            WaitingCardDialog(card, busy = ep.waitingBusyId != null, onDismiss = { cardRow = null }) { qid, ans ->
                vm.answerWaitingCard(row, qid, ans)
                cardRow = null
            }
        }
    }
    askedAnswer?.let { q ->
        AskedAnswerDialog(q, busy = ep.waitingBusyId != null, onDismiss = { askedAnswer = null }) { choice ->
            vm.actWaitingQuestion(q, "answer", choice)
            askedAnswer = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Waiting on you") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeWaiting() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadWaiting() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            ep.waitingError?.let { err -> Banner(err, error = true) }
            ep.waitingNotice?.let { msg -> Banner(msg, error = false) }
            when {
                ep.waitingLoading && listing == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                listing == null -> {
                    Column(Modifier.padding(16.dp)) {
                        Text("Couldn't read what Hermes waits on from this host.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "The conduit_push plugin lists waits under waiting-list. Pull refresh to try again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { vm.loadWaiting() }) { Text("Refresh") }
                    }
                }
                listing.isEmpty -> {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Nothing is waiting for you.", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Approvals, questions and workstreams that need you show up here as they happen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    LazyColumn(Modifier.fillMaxSize()) {
                        if (listing.waiting.isNotEmpty()) {
                            item { SectionHeader("Waiting (${listing.waiting.size})") }
                            items(listing.waiting, key = { it.id }) { row ->
                                WaitingRowCard(
                                    row = row,
                                    caps = state.capabilities,
                                    busy = ep.waitingBusyId != null,
                                    onOpenChat = { sid, title -> vm.openWaitingChat(sid, title) },
                                    onDeny = { vm.denyWaitingApproval(row) },
                                    onAnswer = { cardRow = row },
                                )
                                Divider()
                            }
                        }
                        if (listing.questions.isNotEmpty()) {
                            item { SectionHeader("Questions for you (${listing.questions.size})") }
                            items(listing.questions, key = { "q:${it.id}" }) { q ->
                                AskedQuestionCard(
                                    q = q,
                                    caps = state.capabilities,
                                    busy = ep.waitingBusyId != null,
                                    onAction = { action -> vm.actWaitingQuestion(q, action) },
                                    onAnswer = { askedAnswer = q },
                                    onOpenChat = { sid -> vm.openWaitingChat(sid, q.chatTitle.ifBlank { q.title }) },
                                )
                                Divider()
                            }
                        }
                        if (listing.replies.isNotEmpty()) {
                            item { SectionHeader("Recent replies (${listing.replies.size})") }
                            items(listing.replies, key = { "r:${it.id}" }) { reply ->
                                ReplyRowCard(reply, onOpenChat = { sid -> vm.openWaitingChat(sid, reply.sessionTitle) })
                                Divider()
                            }
                        }
                        if (!listing.cardAnswers) {
                            item {
                                Text(
                                    "This host doesn't take card answers here (waiting.py card_answers is false).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun WaitingRowCard(
    row: WaitingRow,
    caps: Set<String>,
    busy: Boolean,
    onOpenChat: (String, String) -> Unit,
    onDeny: () -> Unit,
    onAnswer: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                waitingKindLabel(row.kind).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            val age = waitingAge(row.at)
            if (age.isNotBlank()) {
                Text(
                    "  ·  $age",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (row.title.isNotBlank()) {
            Text(row.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        }
        if (row.summary.isNotBlank()) {
            Text(row.summary, style = MaterialTheme.typography.bodyMedium)
        }
        val meta = buildList {
            if (row.questions > 1) add("${row.questions} questions")
            row.work?.let { add("work $it") }
            row.room?.let { add("room $it") }
            row.reason?.let { r -> workReasonLabel(r).takeIf { it.isNotBlank() }?.let { add(it) } }
        }
        if (meta.isNotEmpty()) {
            Text(
                meta.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (row.kind == "approval") {
            Text(
                if ("approval-push-answers" in caps) "Approve in the chat card or its notification; Deny works from a pushed approval."
                else "Open the chat to answer this approval.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val sid = row.sessionIds.firstOrNull()
            if (!sid.isNullOrBlank()) {
                TextButton(onClick = { onOpenChat(sid, row.title) }) { Text("Open chat") }
            }
            if (row.kind == "question" && row.card != null) {
                TextButton(enabled = !busy, onClick = onAnswer) { Text("Answer") }
            }
            if (row.kind == "approval" && "approval-push-answers" in caps && !sid.isNullOrBlank()) {
                OutlinedButton(enabled = !busy, onClick = onDeny) { Text("Deny") }
            }
        }
    }
}

@Composable
private fun AskedQuestionCard(
    q: WaitingAskedQuestion,
    caps: Set<String>,
    busy: Boolean,
    onAction: (String) -> Unit,
    onAnswer: () -> Unit,
    onOpenChat: (String) -> Unit,
) {
    val canAct = "bot-workstreams" in caps
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        val heading = q.title.ifBlank { q.chatTitle }
        if (heading.isNotBlank()) {
            Text(heading, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        }
        if (q.text.isNotBlank()) {
            Text(q.text, style = MaterialTheme.typography.bodyMedium)
        }
        if (q.chatTitle.isNotBlank() && q.chatTitle != heading) {
            Text("in ${q.chatTitle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (q.recommended.isNotBlank()) {
            Text("Recommended: ${q.recommended}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        val age = waitingAge(q.at)
        if (age.isNotBlank()) {
            Text(age, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val sid = q.chat.ifBlank { q.sessionIds.firstOrNull().orEmpty() }
            if (sid.isNotBlank()) {
                TextButton(onClick = { onOpenChat(sid) }) { Text("Open chat") }
            }
            if (canAct) {
                if ("approve" in q.actions) TextButton(enabled = !busy, onClick = { onAction("approve") }) { Text("Approve") }
                if ("decline" in q.actions) TextButton(enabled = !busy, onClick = { onAction("decline") }) { Text("Decline") }
                if ("answer" in q.actions) TextButton(enabled = !busy, onClick = onAnswer) { Text("Answer") }
                if ("dismiss" in q.actions) TextButton(enabled = !busy, onClick = { onAction("dismiss") }) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun ReplyRowCard(reply: WaitingReply, onOpenChat: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                reply.sessionTitle.ifBlank { reply.sessionId.ifBlank { reply.id } },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            val age = waitingAge(reply.at)
            if (age.isNotBlank()) {
                Text(age, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val sid = reply.sessionIds.firstOrNull() ?: reply.sessionId.takeIf { it.isNotBlank() }
        if (!sid.isNullOrBlank()) {
            TextButton(onClick = { onOpenChat(sid) }) { Text("Open chat") }
        }
    }
}

@Composable
private fun WaitingCardDialog(
    card: WaitingCard,
    busy: Boolean,
    onDismiss: () -> Unit,
    onAnswer: (String, String) -> Unit,
) {
    val items = if (card.questions.isNotEmpty()) card.questions
    else listOf(WaitingCardQuestion("q0", card.question, card.choices, false))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Answer Hermes") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.forEach { q ->
                    key(q.qid) {
                        if (q.question.isNotBlank()) {
                            Text(q.question, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                        }
                        if (q.choices.isNotEmpty()) {
                            if (q.multiSelect) {
                                var selected by remember(q.qid) { mutableStateOf(setOf<String>()) }
                                q.choices.forEach { c ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = c in selected,
                                            onCheckedChange = { on ->
                                                selected = if (on) selected + c else selected - c
                                            },
                                        )
                                        Text(c, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                OutlinedButton(
                                    enabled = !busy && selected.isNotEmpty(),
                                    onClick = { onAnswer(q.qid, selected.joinToString(", ")) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Send selected") }
                            } else {
                                q.choices.forEach { c ->
                                    OutlinedButton(
                                        enabled = !busy,
                                        onClick = { onAnswer(q.qid, c) },
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    ) { Text(c) }
                                }
                            }
                        }
                        var text by remember(q.qid) { mutableStateOf("") }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = text,
                                onValueChange = { text = it },
                                modifier = Modifier.weight(1f),
                                label = { Text("Your answer") },
                                singleLine = true,
                            )
                            Spacer(Modifier.width(6.dp))
                            TextButton(enabled = !busy && text.isNotBlank(), onClick = { onAnswer(q.qid, text.trim()) }) {
                                Text("Send")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun AskedAnswerDialog(
    q: WaitingAskedQuestion,
    busy: Boolean,
    onDismiss: () -> Unit,
    onAnswer: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Answer the question") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (q.text.isNotBlank()) Text(q.text, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                q.choices.forEach { c ->
                    OutlinedButton(
                        enabled = !busy,
                        onClick = { onAnswer(c) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) { Text(c) }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Your answer") },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && text.isNotBlank(), onClick = { onAnswer(text.trim()) }) { Text("Send") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ------------------------------------------------- settings: notifications

private fun replySourceTitle(source: String): String = when (source) {
    "conduit" -> "Conduit"
    "desktop" -> "Hermes Desktop and web"
    "messaging" -> "Messaging apps"
    "terminal" -> "Terminal"
    else -> source.replaceFirstChar { it.uppercase() }
}

private fun replySourceDetail(source: String): String = when (source) {
    "conduit" -> "Messages you send in this app and its widgets"
    "desktop" -> "The Hermes Desktop app and the web dashboard"
    "messaging" -> "Telegram, Discord, Slack and other platforms Hermes is on"
    "terminal" -> "hermes chat on the host"
    else -> ""
}

/**
 * Settings > Notifications (notifications.py): reply sources switches (GET/PUT
 * /notifications/reply-sources), cron-notifications muted/acting job lists (GET/PUT
 * /cron/notifications), a read-only quiet-turn check for the open chat (GET
 * /notifications/quiet-turns), and a note about on-screen / computer-in-use holds
 * (PUT /notifications/on-screen, /notifications/computer-in-use — client-reported holds, and the
 * plugin's device kinds have no Android entry).
 */
@Composable
internal fun NotificationSettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val caps = state.capabilities
    val ep = state.extrasPanels
    val replyCap = "reply-sources" in caps
    val cronCap = "cron-notifications" in caps
    val quietCap = "quiet-turns" in caps
    val holdsCap = "chat-on-screen" in caps || "computer-in-use" in caps
    if (!replyCap && !cronCap && !quietCap && !holdsCap) return

    Spacer(Modifier.height(20.dp))
    Text("Notifications", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))

    if (replyCap) {
        Text("Replies to messages from", style = MaterialTheme.typography.titleSmall)
        Text(
            "A reply to a message you sent from a source turned off here sends no Response ready notification. Applies to this profile on this host.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        val sources = ep.replySources
        when {
            sources == null && ep.replySourcesError == null -> Text(
                "Loading reply sources…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            sources != null -> {
                val order = listOf("conduit", "desktop", "messaging", "terminal")
                val keys = order.filter { sources.containsKey(it) } +
                    sources.keys.filter { it !in order }.sorted()
                keys.forEach { src ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(replySourceTitle(src), style = MaterialTheme.typography.titleSmall)
                            val detail = replySourceDetail(src)
                            if (detail.isNotBlank()) {
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Switch(
                            checked = sources[src] ?: true,
                            enabled = ep.replySourcesBusy == null,
                            onCheckedChange = { vm.setReplySource(src, it) },
                        )
                    }
                }
            }
        }
        ep.replySourcesError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(10.dp))
    }

    if (cronCap) {
        Text("Scheduled job notifications", style = MaterialTheme.typography.titleSmall)
        Text(
            "Jobs whose runs push notifications, and jobs whose Bot Chat report starts the bot's turn.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val cn = ep.cronNotifications
        when {
            cn == null && ep.cronNotificationsError == null -> Text(
                "Loading scheduled job settings…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            cn != null -> {
                if (cn.muted.isEmpty() && cn.act.isEmpty()) {
                    Text(
                        "All scheduled jobs notify; no job's report starts a bot turn.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                cn.muted.forEach { jobId ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Job $jobId", style = MaterialTheme.typography.titleSmall)
                            Text("Push notifications turned off", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = false,
                            enabled = ep.cronNotificationsBusy == null,
                            onCheckedChange = { on -> if (on) vm.setCronJobNotify(jobId, true) },
                        )
                    }
                }
                cn.act.forEach { jobId ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Job $jobId", style = MaterialTheme.typography.titleSmall)
                            Text("Bot acts on its Bot Chat report", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = true,
                            enabled = ep.cronNotificationsBusy == null,
                            onCheckedChange = { on -> if (!on) vm.setCronJobAct(jobId, false) },
                        )
                    }
                }
                if (!cn.showsReports) {
                    Text(
                        "This Hermes can't deliver scheduled reports to a Bot Chat, so jobs can't ask the bot to act on them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        ep.cronNotificationsError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(10.dp))
    }

    if (quietCap) {
        Text("Quiet turns", style = MaterialTheme.typography.titleSmall)
        Text(
            "The host keeps whether each chat's last reply sent a push (silent turns, Bot Chat waits, workstream turns). Conduit for desktop checks it so it stays quiet too; there is no host-wide switch here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val cur = state.current
        if (cur == null) {
            Text(
                "Open a chat to check its last reply's quiet decision.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Current chat: " + cur.title.ifBlank { cur.id },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.checkQuietTurn() }) { Text("Check last reply") }
            }
            val qt = ep.quietTurn?.takeIf { ep.quietTurnCheckedId == cur.id }
            if (qt != null) {
                val line = if (!qt.kept) {
                    "No reply decision kept for this chat yet."
                } else {
                    (if (qt.quiet) "Last reply was quiet (no push sent)" else "Last reply was notified") +
                        (qt.ageS?.let { " · ${it}s ago" } ?: "")
                }
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (qt.kept && qt.quiet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                qt.place?.let {
                    Text("Place: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ep.quietTurnError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.height(10.dp))
    }

    if (holdsCap) {
        Text("Reply holds", style = MaterialTheme.typography.titleSmall)
        val which = buildList {
            if ("chat-on-screen" in caps) add("chat-on-screen")
            if ("computer-in-use" in caps) add("computer-in-use")
        }.joinToString(" / ")
        Text(
            "This host supports reply holds ($which): clients report while a chat is on screen or the desktop is in use so reply pushes stay quiet. The plugin's device kinds have no Android entry yet, so this phone doesn't hold chats on screen; the routes are wired in ConduitExtras for a later on-screen reporter.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
    }
}

// -------------------------------------------------------- speech server

@Composable
internal fun SpeechServerSettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val caps = state.capabilities
    if ("speech-server" !in caps) return
    val ep = state.extrasPanels
    Spacer(Modifier.height(20.dp))
    Text("Speech server", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    val st = ep.speechStatus
    if (st == null) {
        Text(
            if (ep.speechStatusLoading) "Loading speech server status…" else (ep.speechStatusError ?: "Speech server status not loaded."),
            style = MaterialTheme.typography.bodySmall,
            color = if (ep.speechStatusError != null && !ep.speechStatusLoading) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(
            "Configured: ${if (st.configured) "yes" else "no"} · Available: ${if (st.available) "yes" else "no"}",
            style = MaterialTheme.typography.bodySmall,
        )
        st.url?.let { Text("URL: $it", style = MaterialTheme.typography.bodySmall) }
        Text(
            "Key: ${if (st.hasKey) "set" else "none"} · Drive turns: ${if (st.driveTurns) "on" else "off"} · Own model: ${if (st.ownModel) "on" else "off"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        listOfNotNull(
            st.model?.let { "Model: $it" },
            st.voice?.let { "Voice: $it" },
            st.transcriptionModel?.let { "Transcription model: $it" },
        ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        st.reason?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    ep.speechStatusError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !ep.speechTesting, onClick = { vm.testSpeechServer() }) {
            Text(if (ep.speechTesting) "Testing…" else "Test server")
        }
        Spacer(Modifier.width(8.dp))
        TextButton(enabled = !ep.speechStatusLoading, onClick = { vm.loadSpeechServer() }) { Text("Refresh") }
    }
    ep.speechTestError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    ep.speechTest?.let { t ->
        val line = if (t.connected) {
            "Connected" + (t.latencyMs?.let { " · ${it} ms" } ?: "") + (t.event?.let { " · first event: $it" } ?: "")
        } else {
            "Not connected" + (t.reason?.let { ": $it" } ?: "")
        }
        Text(
            line,
            style = MaterialTheme.typography.bodySmall,
            color = if (t.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        if (t.connected) {
            t.url?.let { Text("URL: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val abilities = listOfNotNull(
                t.model?.let { "model $it" },
                t.voice?.let { "voice $it" },
                t.answersAlone?.let { "answers alone ${if (it) "yes" else "no"}" },
            )
            if (abilities.isNotEmpty()) {
                Text("Abilities: " + abilities.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val presets = ep.speechPresets
    if (presets.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text("Presets", style = MaterialTheme.typography.titleSmall)
        presets.forEach { p -> SpeechPresetRow(p) }
    }
}

@Composable
private fun SpeechPresetRow(p: SpeechPreset) {
    Column(Modifier.padding(vertical = 3.dp)) {
        Text("${p.name} (${p.id})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        val meta = listOfNotNull(
            p.url,
            p.urlHint?.let { "e.g. $it" },
            p.model?.let { "model $it" },
            p.voice?.let { "voice $it" },
            p.transcriptionModel?.let { "transcribe $it" },
            if (p.needsKey) "needs key" else null,
            if (p.driveTurns) "drive turns" else null,
            p.docsUrl,
        ).joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------ plugin self-update

/**
 * Settings > About: conduit plugin version from capabilities + the self-update job
 * (`GET/POST /self/update`). The Update button asks for confirmation before POSTing; the job's
 * step/detail are shown verbatim and polled while running. No Restart button: the update
 * restarts the gateway/dashboard itself once turns finish.
 */
@Composable
internal fun PluginAboutSection(state: ConduitUiState, vm: ConduitViewModel) {
    val ep = state.extrasPanels
    val caps = state.capabilities
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Update the Conduit plugin?") },
            text = {
                Text(
                    "The Hermes host pulls the latest conduit_push plugin, then restarts its gateway and dashboard once running chats finish. You'll get a notification when it's done.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    vm.startPluginUpdate()
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
    val version = ep.pluginVersion.ifBlank { "unknown" }
    Text(
        "Conduit plugin: $version" + (if (ep.pluginManaged) " · managed by the host" else "") +
            (if (ep.pluginRestartNeeded) " · restart needed" else ""),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (ep.pluginLoadedVersion.isNotBlank() && ep.pluginLoadedVersion != ep.pluginVersion) {
        Text(
            "Loaded: ${ep.pluginLoadedVersion}",
            style = MaterialTheme.typography.bodySmall,
            color = if (ep.pluginRestartNeeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val job = ep.selfUpdate?.job
    if (job != null) {
        Spacer(Modifier.height(4.dp))
        val lines = listOfNotNull(
            "Update step: ${job.step}" + (job.failedStep?.let { " (failed at $it)" } ?: ""),
            job.code?.let { "Code: $it" },
            job.detail,
            job.fromVersion?.let { f -> "From $f" + (job.version?.let { " to $it" } ?: "") },
        )
        lines.forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (job.step == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    ep.selfUpdateError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    if ("self-update" in caps) {
        Spacer(Modifier.height(6.dp))
        val running = job?.running == true
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = !ep.selfUpdateBusy && !running,
                onClick = { confirm = true },
            ) {
                Text(
                    when {
                        ep.selfUpdateBusy -> "Starting…"
                        running -> "Updating…"
                        else -> "Update plugin"
                    }
                )
            }
            if (ep.selfUpdateLoading) {
                Spacer(Modifier.width(8.dp))
                Text("Checking update status…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            "No separate restart button: the update restarts the plugin's gateway and dashboard itself.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
