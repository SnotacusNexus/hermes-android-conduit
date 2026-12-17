package app.hermesconduit.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.VoiceHistoryUi
import app.hermesconduit.model.VoiceChatCallRef
import app.hermesconduit.model.VoiceHistoryRow
import app.hermesconduit.model.VoiceTranscriptLine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun voiceKindLabel(kind: String): String = when (kind) {
    "call" -> "Call"
    "classic" -> "Classic voice"
    "job" -> "Voice job"
    else -> kind.replaceFirstChar { it.uppercase() }
}

private fun voiceEngineLabel(engine: String?): String = when (engine) {
    "gemini-live" -> "Gemini Live"
    "qwen-live" -> "Qwen Live"
    "gpt-live" -> "GPT-Live"
    "grok-live" -> "Grok Live"
    "local-live" -> "Local Live"
    "classic" -> "Classic"
    null, "" -> ""
    else -> engine
}

private fun voiceDate(at: Double?): String {
    if (at == null || at <= 0) return ""
    return SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date((at * 1000).toLong()))
}

private fun voiceDuration(started: Double?, ended: Double?): String {
    if (started == null || ended == null || ended <= started) return ""
    val secs = (ended - started).toLong().coerceAtLeast(0)
    return when {
        secs < 60 -> "${secs}s"
        secs < 3600 -> "${secs / 60}m ${secs % 60}s"
        else -> "${secs / 3600}h ${(secs % 3600) / 60}m"
    }
}

private fun oneLine(text: String, limit: Int = 160): String {
    val flat = text.replace(Regex("\\s+"), " ").trim()
    return if (flat.length > limit) flat.take(limit - 1) + "…" else flat
}

/**
 * Voice history: saved live calls and voice chats the conduit_push plugin tags in Hermes'
 * state_meta (`GET /voice/tags`, cap voice-sessions/voice-tags), with a detail view (transcript
 * via /sessions/history-page, stored summary via /voice/summary, archive via POST /voice/archive,
 * delete via DELETE /api/sessions/{id}), kind filter chips, and the calls kept with chats
 * (`chat_calls[]`, cap voice-chat-calls) opening their chat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceHistoryScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val h = state.voice.history
    val caps = state.capabilities
    val detail = h.detailRow

    h.confirmDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { vm.cancelDeleteVoiceHistory() },
            title = { Text("Delete voice session?") },
            text = {
                Text(
                    "“" + target.title.ifBlank { voiceKindLabel(target.kind) } +
                        "” and its saved transcript will be deleted for good.",
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.deleteVoiceHistoryRow(target) }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelDeleteVoiceHistory() }) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (detail != null) {
                        Text(
                            detail.title.ifBlank { voiceKindLabel(detail.kind) },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text("Voice history")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (detail != null) vm.closeVoiceHistoryDetail() else vm.closeVoiceHistory() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (detail != null) vm.openVoiceHistoryDetail(detail) else vm.loadVoiceHistory()
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            h.error?.let { err -> VoiceHistoryBanner(err, error = true) }
            h.notice?.let { msg -> VoiceHistoryBanner(msg, error = false) }
            if (detail != null) {
                VoiceHistoryDetail(state, vm, detail)
            } else {
                VoiceHistoryList(state, vm, h, caps)
            }
        }
    }
}

@Composable
private fun VoiceHistoryBanner(text: String, error: Boolean) {
    Surface(
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun VoiceHistoryList(state: ConduitUiState, vm: ConduitViewModel, h: VoiceHistoryUi, caps: Set<String>) {
    val hasChatCalls = "voice-chat-calls" in caps
    val tab = if (hasChatCalls && h.tab == "chat_calls") "chat_calls" else "sessions"
    val filtered = when (h.filter) {
        "call", "classic", "job" -> h.rows.filter { it.kind == h.filter }
        else -> h.rows
    }

    Column(Modifier.fillMaxSize()) {
        if (hasChatCalls && (h.rows.isNotEmpty() || h.chatCalls.isNotEmpty())) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = tab == "sessions",
                    onClick = { vm.setVoiceHistoryTab("sessions") },
                    label = { Text("Sessions" + if (h.rows.isNotEmpty()) " (${h.rows.size})" else "") },
                )
                FilterChip(
                    selected = tab == "chat_calls",
                    onClick = { vm.setVoiceHistoryTab("chat_calls") },
                    label = { Text("Chat calls" + if (h.chatCalls.isNotEmpty()) " (${h.chatCalls.size})" else "") },
                )
            }
        }
        if (tab == "sessions" && h.rows.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for ((key, label) in listOf(
                    "all" to "All",
                    "call" to "Calls",
                    "classic" to "Classic",
                    "job" to "Jobs",
                )) {
                    val count = if (key == "all") h.rows.size else h.rows.count { it.kind == key }
                    FilterChip(
                        selected = h.filter == key,
                        onClick = { vm.setVoiceHistoryFilter(key) },
                        label = { Text(if (count > 0) "$label ($count)" else label) },
                    )
                }
            }
        }

        when {
            h.loading && !h.loaded -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            !h.loaded -> {
                Column(Modifier.padding(16.dp)) {
                    Text("Couldn't read voice history from this host.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.loadVoiceHistory() }) { Text("Refresh") }
                }
            }
            tab == "chat_calls" -> {
                if (h.chatCalls.isEmpty()) {
                    VoiceHistoryEmpty(
                        "No calls in chats yet",
                        "Calls started inside a chat are kept with that chat and listed here.",
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(h.chatCalls, key = { "cc:${it.callId}" }) { call ->
                            VoiceChatCallRow(call) { vm.openVoiceHistoryChat(call.chatId, call.chatTitle) }
                            Divider()
                        }
                    }
                }
            }
            h.rows.isEmpty() -> {
                VoiceHistoryEmpty(
                    "No voice history yet",
                    "Saved live calls and Classic voice chats from your Hermes host show up here, with their transcripts.",
                )
            }
            filtered.isEmpty() -> {
                VoiceHistoryEmpty(
                    "No calls with this tag",
                    "Pick another tag chip to see the rest of your voice history.",
                )
            }
            else -> {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(filtered, key = { it.sessionId }) { row ->
                        VoiceHistoryRowCard(row) { vm.openVoiceHistoryDetail(row) }
                        Divider()
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceHistoryEmpty(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VoiceHistoryRowCard(row: VoiceHistoryRow, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                voiceKindLabel(row.kind).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            val engine = voiceEngineLabel(row.engine)
            if (engine.isNotBlank()) {
                Text("  ·  $engine", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (row.archived) {
                Text("  ·  Archived", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            row.title.ifBlank { voiceKindLabel(row.kind) },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val whenText = voiceDate(row.lastActive ?: row.startedAt)
        val meta = buildList {
            if (whenText.isNotBlank()) add(whenText)
            if (row.messageCount > 0) add("${row.messageCount} messages")
            row.parentTitle?.let { add("from $it") }
        }
        if (meta.isNotEmpty()) {
            Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (row.preview.isNotBlank()) {
            Text(
                oneLine(row.preview),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VoiceChatCallRow(call: VoiceChatCallRef, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "CALL",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            val engine = voiceEngineLabel(call.engine)
            if (engine.isNotBlank()) {
                Text("  ·  $engine", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            call.chatTitle.ifBlank { "Chat" },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val started = voiceDate(call.startedAt)
        val dur = voiceDuration(call.startedAt, call.endedAt)
        val meta = buildList {
            if (started.isNotBlank()) add(started)
            if (dur.isNotBlank()) add(dur)
        }
        if (meta.isNotEmpty()) {
            Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onOpen) { Text("Open chat") }
    }
}

@Composable
private fun VoiceHistoryDetail(state: ConduitUiState, vm: ConduitViewModel, row: VoiceHistoryRow) {
    val h = state.voice.history
    val caps = state.capabilities
    val busy = h.busyId != null
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        voiceKindLabel(row.kind).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    val engine = voiceEngineLabel(row.engine)
                    if (engine.isNotBlank()) {
                        Text("  ·  $engine", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (row.archived) {
                        Text("  ·  Archived", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (row.title.isBlank()) {
                    Text(voiceKindLabel(row.kind), style = MaterialTheme.typography.titleMedium)
                }
                val meta = buildList {
                    val started = voiceDate(row.startedAt)
                    if (started.isNotBlank()) add(started)
                    if (row.messageCount > 0) add("${row.messageCount} messages")
                    row.parentTitle?.let { add("from chat “$it”") }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        meta.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = { vm.openVoiceHistorySession(row) }) { Text("Open as chat") }
                    if (row.kind == "classic" && !row.archived) {
                        OutlinedButton(enabled = !busy, onClick = { vm.archiveVoiceHistoryRow(row) }) { Text("Archive") }
                    }
                    TextButton(enabled = !busy, onClick = { vm.askDeleteVoiceHistory(row) }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if ("voice-summary" in caps) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Summary", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        when {
                            h.summaryLoading -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Loading summary…", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            else -> {
                                val summary = h.summary
                                if (summary != null && summary.available) {
                                    Text(summary.text, style = MaterialTheme.typography.bodyMedium)
                                    if (summary.covers > 0) {
                                        Text(
                                            "Covers ${summary.covers} turns",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                } else {
                                    Text(
                                        "No summary saved for this call yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Transcript" + if (!h.detailLines.isNullOrEmpty()) " (${h.detailLines.size})" else "",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
        }

        when {
            h.detailLoading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            h.detailLines == null -> item {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        h.detailError ?: "Couldn't read this call's transcript.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.openVoiceHistoryDetail(row) }) { Text("Try again") }
                }
            }
            h.detailLines.isEmpty() -> item {
                Text(
                    "No transcript turns were saved for this call.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            else -> itemsIndexed(h.detailLines, key = { index, line -> "$index:${line.role}:${line.text.hashCode()}" }) { _, line ->
                VoiceTranscriptRow(line)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun VoiceTranscriptRow(line: VoiceTranscriptLine) {
    val isUser = line.role == "user"
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (isUser) "You" else "Hermes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    val at = voiceDate(line.at)
                    if (at.isNotBlank()) {
                        Text("  ·  $at", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(line.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
