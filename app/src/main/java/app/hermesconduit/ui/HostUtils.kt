package app.hermesconduit.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.EventRouteLogEntry
import app.hermesconduit.model.EventRule
import app.hermesconduit.model.MEDIA_MODEL_KINDS
import app.hermesconduit.model.mediaModelKindLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

// ------------------------------------------------------------------ helpers

@Composable
private fun HostBanner(text: String, error: Boolean) {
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
private fun HostSectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

private fun hostAge(at: Double?): String {
    if (at == null || at <= 0) return ""
    val secs = (System.currentTimeMillis() / 1000.0 - at).toLong().coerceAtLeast(0)
    return when {
        secs < 60 -> "${secs}s ago"
        secs < 3600 -> "${secs / 60}m ago"
        secs < 86400 -> "${secs / 3600}h ago"
        else -> "${secs / 86400}d ago"
    }
}

internal fun toastMsg(ctx: Context, msg: String) {
    runCatching { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
}

/** Writes a JSON export to the public Downloads/Conduit folder on API 29+ (no permission needed). */
private fun saveJsonToDownloads(ctx: Context, name: String, json: String): Boolean {
    if (Build.VERSION.SDK_INT < 29) return false
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Conduit")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) } ?: return false
        true
    }.getOrDefault(false)
}

// ------------------------------------------------- memory & personality screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryPersonalityScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val ep = state.extrasPanels
    val caps = state.capabilities
    val canMemory = "memory" in caps
    val canPersonality = "personality" in caps
    val tab = when {
        ep.memoryTab == 1 && canPersonality -> 1
        canMemory -> 0
        else -> 1
    }
    var recallQuery by remember { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Memory & personality") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeMemoryViewer() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadMemoryViewer() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                if (canMemory) {
                    if (tab == 0) Button(onClick = { vm.setMemoryTab(0) }) { Text("Memory") }
                    else OutlinedButton(onClick = { vm.setMemoryTab(0) }) { Text("Memory") }
                    Spacer(Modifier.width(8.dp))
                }
                if (canPersonality) {
                    if (tab == 1) Button(onClick = { vm.setMemoryTab(1) }) { Text("Personality") }
                    else OutlinedButton(onClick = { vm.setMemoryTab(1) }) { Text("Personality") }
                }
            }
            Divider()
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                if (tab == 0) {
                    val mc = ep.memoryContext
                    when {
                        ep.memoryLoading && mc == null -> Text(
                            "Reading Hermes memory…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        mc == null -> {
                            Text(
                                ep.memoryError ?: "Couldn't read Hermes memory from this host.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ep.memoryError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { vm.loadMemoryViewer() }) { Text("Refresh") }
                        }
                        else -> {
                            Text(
                                "Provider: ${mc.provider ?: "built-in"} · recall: ${if (mc.recall) "yes" else "no"} · " +
                                    if (mc.available) "available" else "unavailable",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            if (!mc.available) {
                                Text(
                                    when (mc.reason) {
                                        "disabled" -> "Memory is disabled on this host (no MEMORY.md / USER.md and no memory provider set)."
                                        "unsupported" -> "This Hermes is missing its memory modules, so memory can't be read here."
                                        else -> "No memory is available on this host."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            } else if (mc.context.isBlank()) {
                                Text("The host's memory snapshot is empty.", style = MaterialTheme.typography.bodyMedium)
                            } else {
                                MarkdownContent(
                                    source = mc.context,
                                    codeBg = MaterialTheme.colorScheme.surface,
                                    linkColor = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            ep.memoryError?.let { err ->
                                Spacer(Modifier.height(8.dp))
                                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            if (mc.recall) {
                                Spacer(Modifier.height(20.dp))
                                Divider()
                                Spacer(Modifier.height(12.dp))
                                Text("Recall from provider", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Ask the host's external memory provider a question (POST /memory/recall, read-only).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = recallQuery,
                                        onValueChange = { recallQuery = it },
                                        modifier = Modifier.weight(1f),
                                        label = { Text("Query") },
                                        singleLine = true,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    TextButton(
                                        enabled = !ep.memoryRecallBusy && recallQuery.isNotBlank(),
                                        onClick = { vm.recallMemory(recallQuery) },
                                    ) { Text(if (ep.memoryRecallBusy) "Asking…" else "Recall") }
                                }
                                ep.memoryRecallResult?.let { res ->
                                    Spacer(Modifier.height(8.dp))
                                    Text(res, style = MaterialTheme.typography.bodySmall)
                                }
                                ep.memoryRecallError?.let { err ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                } else {
                    val p = ep.personality
                    when {
                        ep.personalityLoading && p == null -> Text(
                            "Reading SOUL.md…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        p == null -> {
                            Text(
                                ep.personalityError ?: "Couldn't read the personality (SOUL.md) from this host.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ep.personalityError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { vm.loadMemoryViewer() }) { Text("Refresh") }
                        }
                        !p.available || p.text.isBlank() -> Text(
                            "No SOUL.md is set for this profile on the host.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        else -> MarkdownContent(
                            source = p.text,
                            codeBg = MaterialTheme.colorScheme.surface,
                            linkColor = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (p != null) {
                        ep.personalityError?.let { err ->
                            Spacer(Modifier.height(8.dp))
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------- event routes screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventRoutesScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val ep = state.extrasPanels
    val er = ep.eventRoutes
    var showAdd by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<EventRule?>(null) }

    if (showAdd) {
        AddEventRuleDialog(
            sources = er?.sources ?: emptyList(),
            busy = ep.eventRoutesBusy,
            onDismiss = { showAdd = false },
        ) { name, source, delivery, content, botChatOnly, senders, chats, words ->
            vm.addEventRoute(name, source, delivery, content, botChatOnly, senders, chats, words)
            showAdd = false
        }
    }
    deleteTarget?.let { rule ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete event rule?") },
            text = {
                Text(
                    "Delete the rule for ${rule.source.ifBlank { "this source" }}" +
                        (if (rule.name.isNotBlank()) " (“${rule.name}”)" else "") +
                        " and its matched-event log rows? This can't be undone.",
                )
            },
            confirmButton = {
                TextButton(enabled = !ep.eventRoutesBusy, onClick = {
                    vm.deleteEventRoute(rule.id)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Event routes") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeEventRoutes() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadEventRoutes() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { showAdd = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add rule")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            ep.eventRoutesError?.let { HostBanner(it, error = true) }
            ep.eventRoutesNotice?.let { HostBanner(it, error = false) }
            when {
                er == null && ep.eventRoutesLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                er == null -> Column(Modifier.padding(16.dp)) {
                    Text("Couldn't read connector event rules from this host.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "The conduit_push plugin serves them under event-routes; the app needs that capability.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.loadEventRoutes() }) { Text("Refresh") }
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    if (!er.supported) {
                        item {
                            Text(
                                "This Hermes gateway doesn't support connector event rules (no post_gateway_admission hook), so rules can be kept here but the gateway won't fire them.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                    item {
                        HostSectionHeader(
                            "Rules (${er.rules.size}" + (er.maxRules?.let { "/$it" } ?: "") + ")"
                        )
                    }
                    if (er.rules.isEmpty()) {
                        item {
                            Text(
                                "No event rules yet. Add one to send an incoming message (an email from a sender, a Slack message in a channel) to this bot's chat.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    items(er.rules, key = { it.id }) { rule ->
                        EventRuleRow(
                            rule = rule,
                            busy = ep.eventRoutesBusy,
                            onToggle = { on -> vm.toggleEventRoute(rule.id, on) },
                            onDelete = { deleteTarget = rule },
                        )
                        Divider()
                    }
                    if (er.log.isNotEmpty()) {
                        item { HostSectionHeader("Matched events (${er.log.size})") }
                        items(er.log.take(25)) { entry ->
                            EventLogRow(entry)
                            Divider()
                        }
                    }
                    if (er.sources.isNotEmpty()) {
                        item {
                            Text(
                                "Sources: ${er.sources.joinToString(", ")}" +
                                    (er.perHour?.let { " · ${it} events/hour per rule" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventRuleRow(
    rule: EventRule,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    rule.name.ifBlank { rule.source.ifBlank { "Rule" } },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "source: ${rule.source} · delivery: ${rule.delivery} · content: ${rule.content}" +
                        (if (rule.botChatOnly) " · Bot Chat only" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = rule.enabled, enabled = !busy, onCheckedChange = onToggle)
            IconButton(enabled = !busy, onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete rule", tint = MaterialTheme.colorScheme.error)
            }
        }
        val filters = buildList {
            if (rule.senders.isNotEmpty()) add("senders: " + rule.senders.joinToString(", "))
            if (rule.chats.isNotEmpty()) add("chats: " + rule.chats.joinToString(", "))
            if (rule.words.isNotEmpty()) add("words: " + rule.words.joinToString(", "))
        }
        Text(
            if (filters.isEmpty()) "Matches any message on this source." else filters.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val age = hostAge(rule.updatedAt ?: rule.createdAt)
        Text(
            rule.id + (if (age.isNotBlank()) " · updated $age" else ""),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EventLogRow(entry: EventRouteLogEntry) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                entry.outcome.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            val meta = listOfNotNull(
                entry.platform.takeIf { it.isNotBlank() },
                entry.sender.takeIf { it.isNotBlank() },
                entry.ruleName.takeIf { it.isNotBlank() }?.let { "rule $it" },
                hostAge(entry.at).takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    "  ·  $meta",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        (entry.headline.ifBlank { entry.detail }).takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AddEventRuleDialog(
    sources: List<String>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onAdd: (String, String, String, String, Boolean, String, String, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var delivery by remember { mutableStateOf("notice") }
    var content by remember { mutableStateOf("excerpt") }
    var botChatOnly by remember { mutableStateOf(false) }
    var senders by remember { mutableStateOf("") }
    var chats by remember { mutableStateOf("") }
    var words by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New event rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    label = { Text("Source (email, slack, telegram…)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (sources.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        sources.forEach { s ->
                            if (s == source.trim().lowercase()) {
                                Button(onClick = { source = s }, modifier = Modifier.padding(end = 6.dp)) { Text(s) }
                            } else {
                                OutlinedButton(onClick = { source = s }, modifier = Modifier.padding(end = 6.dp)) { Text(s) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Delivery", style = MaterialTheme.typography.labelMedium)
                Row {
                    if (delivery == "notice") Button(onClick = { delivery = "notice" }) { Text("Notice") }
                    else OutlinedButton(onClick = { delivery = "notice" }) { Text("Notice") }
                    Spacer(Modifier.width(6.dp))
                    if (delivery == "wake") Button(onClick = { delivery = "wake" }) { Text("Wake (turn)") }
                    else OutlinedButton(onClick = { delivery = "wake" }) { Text("Wake (turn)") }
                }
                Spacer(Modifier.height(8.dp))
                Text("Content", style = MaterialTheme.typography.labelMedium)
                Row {
                    if (content == "excerpt") Button(onClick = { content = "excerpt" }) { Text("Excerpt") }
                    else OutlinedButton(onClick = { content = "excerpt" }) { Text("Excerpt") }
                    Spacer(Modifier.width(6.dp))
                    if (content == "full") Button(onClick = { content = "full" }) { Text("Full") }
                    else OutlinedButton(onClick = { content = "full" }) { Text("Full") }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Bot Chat only", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Only show matched events in the bot's own chat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = botChatOnly, onCheckedChange = { botChatOnly = it })
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = senders,
                    onValueChange = { senders = it },
                    label = { Text("Senders (comma-separated)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = chats,
                    onValueChange = { chats = it },
                    label = { Text("Chats / channels (comma-separated)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = words,
                    onValueChange = { words = it },
                    label = { Text("Words (comma-separated)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Text(
                    "Leave a filter blank to match anything on this source.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && source.isNotBlank(),
                onClick = { onAdd(name, source, delivery, content, botChatOnly, senders, chats, words) },
            ) { Text("Add rule") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ------------------------------------------------------- settings: memory

@Composable
internal fun MemoryPersonalitySettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val caps = state.capabilities
    val hasMemory = "memory" in caps
    val hasPersonality = "personality" in caps
    if (!hasMemory && !hasPersonality) return
    Spacer(Modifier.height(20.dp))
    Text("Hermes memory & personality", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    val which = buildList {
        if (hasMemory) add("what this Hermes profile remembers (MEMORY.md / USER.md and the memory provider)")
        if (hasPersonality) add("its SOUL.md personality")
    }.joinToString(" and ")
    Text(
        "Read-only view of $which.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Button(onClick = { vm.openMemoryViewer() }) { Text("Open memory & personality") }
}

// ------------------------------------------------------- settings: prefs sync

@Composable
internal fun PrefsSettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val caps = state.capabilities
    if ("conduit-prefs" !in caps) return
    val ep = state.extrasPanels
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var showImport by remember { mutableStateOf(false) }

    if (showImport) {
        PrefsImportDialog(
            busy = ep.prefsBusy,
            onDismiss = { showImport = false },
        ) { json, replace ->
            vm.importPrefs(json, replace)
            showImport = false
        }
    }

    Spacer(Modifier.height(20.dp))
    Text("Preferences sync", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Text(
        "Conduit preferences kept on this host so other devices signed in to this profile share them. Export saves the whole set as JSON for another host; import merges (or replaces) it here.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    val pv = ep.prefsView
    when {
        ep.prefsLoading && pv == null -> Text(
            "Loading preferences…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        pv == null -> Text(
            ep.prefsError ?: "Preferences not loaded.",
            style = MaterialTheme.typography.bodySmall,
            color = if (ep.prefsError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> {
            Text(
                "${pv.entries.size} preference" + (if (pv.entries.size == 1) "" else "s") + " · revision ${pv.revision}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            pv.entries.take(30).forEach { e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        e.key,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(0.42f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        e.valueJson.take(80) + (if (e.valueJson.length > 80) "…" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(0.58f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (pv.entries.size > 30) {
                Text(
                    "…and ${pv.entries.size - 30} more (use Export for the full set).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    ep.prefsNotice?.let {
        Spacer(Modifier.height(4.dp))
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    if (pv != null) {
        ep.prefsError?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(enabled = !ep.prefsLoading, onClick = { vm.loadPrefs() }) { Text("Refresh") }
        Spacer(Modifier.width(8.dp))
        Button(enabled = !ep.prefsBusy, onClick = { vm.exportPrefs() }) {
            Text(if (ep.prefsBusy) "Working…" else "Export")
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(enabled = !ep.prefsBusy, onClick = { showImport = true }) { Text("Import…") }
    }
    val exportJson = ep.prefsExportJson
    if (exportJson != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Export ready (${exportJson.length} chars).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                clip.setText(AnnotatedString(exportJson))
                toastMsg(ctx, "Copied preferences export")
            }) { Text("Copy") }
            TextButton(onClick = {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Conduit preferences export")
                    putExtra(Intent.EXTRA_TEXT, exportJson)
                }
                runCatching { ctx.startActivity(Intent.createChooser(share, "Share preferences export")) }
            }) { Text("Share") }
            if (Build.VERSION.SDK_INT >= 29) {
                TextButton(onClick = {
                    val name = "conduit-prefs-" + System.currentTimeMillis() + ".json"
                    if (saveJsonToDownloads(ctx, name, exportJson)) {
                        toastMsg(ctx, "Saved $name to Downloads/Conduit")
                    } else {
                        toastMsg(ctx, "Couldn't save to Downloads — use Share or Copy")
                    }
                }) { Text("Save to Downloads") }
            }
            TextButton(onClick = { vm.clearPrefsExport() }) { Text("Dismiss") }
        }
    }
}

@Composable
private fun PrefsImportDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onImport: (String, Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val read = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (read.isNullOrBlank()) error = "Couldn't read that file." else {
                text = read
                error = null
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import preferences") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Paste a Conduit preferences export (or pick its JSON file). Imported keys win; replace drops keys the export doesn't have.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    label = { Text("Export JSON") },
                    placeholder = { Text("{\"kind\":\"conduit-prefs\",\"version\":1,\"values\":{…}}") },
                    maxLines = 10,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { picker.launch(arrayOf("application/json", "text/*", "*/*")) }) { Text("Pick file…") }
                    TextButton(onClick = {
                        clip.getText()?.text?.let { pasted ->
                            if (pasted.isBlank()) error = "Clipboard is empty." else {
                                text = pasted
                                error = null
                            }
                        } ?: run { error = "Clipboard has no text." }
                    }) { Text("Paste") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Replace everything", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Drop host keys the export doesn't have.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = replace, onCheckedChange = { replace = it })
                }
                error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && text.isNotBlank(),
                onClick = {
                    val doc = runCatching {
                        Json.parseToJsonElement(text.trim()) as? JsonObject
                    }.getOrNull()
                    if (doc == null) {
                        error = "That isn't a JSON object — paste a Conduit preferences export."
                    } else if (doc["kind"]?.toString()?.trim('"') != "conduit-prefs") {
                        error = "This isn't a Conduit preferences export (its kind must be conduit-prefs)."
                    } else {
                        onImport(text, replace)
                    }
                },
            ) { Text(if (busy) "Importing…" else "Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ------------------------------------------------------ settings: media models

@Composable
internal fun MediaModelsSettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val caps = state.capabilities
    if ("media-models" !in caps) return
    val ep = state.extrasPanels
    Spacer(Modifier.height(20.dp))
    Text("Media models", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Text(
        "The image and video generation models this profile's backends use. Picking a model saves it where the backend reads it (image_gen / video_gen config).",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ep.mediaModelsError?.let {
        Spacer(Modifier.height(4.dp))
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    ep.mediaModelsNotice?.let {
        Spacer(Modifier.height(4.dp))
        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
    }
    MEDIA_MODEL_KINDS.forEach { kind ->
        val info = ep.mediaModels[kind]
        val err = ep.mediaModelsErrors[kind]
        val label = mediaModelKindLabel(kind)
        Spacer(Modifier.height(10.dp))
        Text("$label generation", style = MaterialTheme.typography.titleSmall)
        when {
            info == null && err == null -> Text(
                if (ep.mediaModelsLoading) "Loading $label models…" else "$label models not loaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            info == null -> Text(
                err ?: "Could not load $label models.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            else -> {
                Text(
                    buildString {
                        append("Provider: ${info.provider ?: "none"}")
                        info.plugin?.let { append(" · plugin $it") }
                        append(" · current: ${info.current ?: "none"}")
                        info.default?.let { append(" · default: $it") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                info.overrideEnv?.let { env ->
                    Text(
                        "Host note: $env is set" + (info.overrideModel?.let { " ($it)" } ?: "") +
                            " and overrides the saved pick.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!info.hasModels) {
                    Text(
                        "No ${label.lowercase()} backend with models is set up for this profile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    info.models.forEach { m ->
                        val selected = m.id == info.current
                        val busy = ep.mediaModelsBusyKind != null
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = !busy && !selected) { vm.setMediaModel(kind, m.id) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { if (!selected) vm.setMediaModel(kind, m.id) },
                                enabled = !busy,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    m.display.ifBlank { m.id } + if (m.id != m.display) "  (${m.id})" else "",
                                    style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                                )
                                val meta = listOfNotNull(
                                    m.speed.takeIf { it.isNotBlank() }?.let { "speed $it" },
                                    m.strengths.takeIf { it.isNotBlank() },
                                    m.price.takeIf { it.isNotBlank() }?.let { "price $it" },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    err?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    OutlinedButton(enabled = !ep.mediaModelsLoading, onClick = { vm.loadMediaModels() }) { Text("Refresh models") }
}

// ------------------------------------------------ sign-in: extra headers dialog

@Composable
internal fun ExtraHeadersDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Extra headers") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "One header per line as Name: value. Sent on every request and socket — for example Cloudflare Access service tokens (CF-Access-Client-Id / CF-Access-Client-Secret). Takes effect on the next connect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    label = { Text("Headers") },
                    placeholder = { Text("CF-Access-Client-Id: …\nCF-Access-Client-Secret: …") },
                    maxLines = 8,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Builds the `conduit://connect` setup link for this host (never includes secrets). */
internal fun conduitSetupLink(baseUrl: String, username: String): String {
    val u = Uri.Builder().scheme("conduit").authority("connect")
        .appendQueryParameter("url", baseUrl.trim())
    if (username.isNotBlank()) u.appendQueryParameter("username", username.trim())
    return u.build().toString()
}
