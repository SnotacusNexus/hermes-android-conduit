package app.hermesconduit.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.ModelChoice
import app.hermesconduit.model.PulseBackfillEstimate
import app.hermesconduit.model.PulseBriefLine
import app.hermesconduit.model.PulseCard
import app.hermesconduit.model.PulseFeed
import app.hermesconduit.model.PulseFollowup
import app.hermesconduit.model.PulseLeftOut
import app.hermesconduit.model.PulseLesson
import app.hermesconduit.model.PulseMemoryItem
import app.hermesconduit.model.PulsePreference
import app.hermesconduit.model.PulseResult
import app.hermesconduit.model.PulseState
import app.hermesconduit.model.pulseDownReasons
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun pulseFmt(ts: Double?): String {
    if (ts == null || ts <= 0) return ""
    return java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date((ts * 1000).toLong()))
}

private val PULSE_TABS = listOf("Feed", "Followups", "Learned", "Left out", "Memory", "Settings")

/**
 * Pulse screen (docs/CONTRACT_PULSE.md): the feed of cards Pulse brought the user with the
 * per-card actions (Done, Not now / rest choices, rate + down reason, Why?, Do it / Ask,
 * brief-line Done/Not now, proposal Add/Undo/Dismiss, seen marking), plus secondary tabs for
 * what Pulse learned, what it left out, what it remembers, and its on/off settings.
 *
 * Reachable from the chats overflow menu when `pulse` + `pulse_feed` capabilities are present.
 * Polls GET /pulse/feed every 60 s in the ViewModel while this screen is open and in front.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseScreen(state: ConduitUiState, vm: ConduitViewModel) {
    var tab by remember { mutableStateOf("Feed") }
    val caps = state.capabilities
    val feedCap = "pulse_feed" in caps
    val pulseCap = "pulse" in caps
    val undo = state.pulseUndo
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(6000)
            vm.clearPulseUndo()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val onOff = state.pulseState?.let { if (it.enabled) " · On" else " · Off" } ?: ""
                    Text("Pulse$onOff")
                },
                navigationIcon = {
                    IconButton(onClick = { vm.closePulse() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refreshPulse() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (t in PULSE_TABS) {
                    val selected = tab == t
                    TextButton(onClick = { tab = t }) {
                        Text(
                            t,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            Divider()
            state.pulseError?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp)) {
                        Text(
                            err,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        TextButton(onClick = { vm.clearPulseError() }) { Text("✕") }
                    }
                }
            }
            undo?.let { u ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                    ) {
                        Text(
                            u.message,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        if (u.kind in setOf("done", "dismiss", "brief", "proposal")) {
                            TextButton(onClick = { vm.undoPulseAction() }) { Text("Undo") }
                        }
                        TextButton(onClick = { vm.clearPulseUndo() }) { Text("✕") }
                    }
                }
            }
            Box(Modifier.fillMaxSize()) {
                when (tab) {
                    "Feed" -> PulseFeedTab(state, vm, feedCap)
                    "Followups" -> PulseFollowupsTab(state, vm)
                    "Learned" -> PulseLearnedTab(state, vm, feedCap, caps)
                    "Left out" -> PulseLeftOutTab(state, vm, caps)
                    "Memory" -> PulseMemoryTab(state, vm, pulseCap, caps)
                    else -> PulseSettingsTab(state, vm, pulseCap, caps)
                }
            }
        }
    }
}

@Composable
private fun UnavailableCard(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(12.dp),
    ) {
        Text(text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

// ------------------------------------------------------------------ feed tab

@Composable
private fun PulseFeedTab(state: ConduitUiState, vm: ConduitViewModel, feedCap: Boolean) {
    if (!feedCap) {
        UnavailableCard("Pulse isn't available on this host (the conduit_push plugin doesn't report pulse_feed).")
        return
    }
    val feed = state.pulseFeed
    if (feed == null) {
        if (state.pulseFeedLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            UnavailableCard("Couldn't read the Pulse feed. Pull refresh or check the plugin on your host.")
        }
        return
    }
    var showCleared by remember { mutableStateOf(false) }
    val open = feed.cards.filter { !it.isCleared }
    val cleared = feed.cards.filter { it.isCleared }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
        item { PulseFeedHeader(feed, state) }
        if (open.isEmpty()) {
            item {
                Text(
                    "Nothing new from Pulse.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(open, key = { it.id }) { card ->
            PulseCardView(card, feed, state, vm)
        }
        if (cleared.isNotEmpty()) {
            item {
                TextButton(onClick = { showCleared = !showCleared }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text((if (showCleared) "▾ " else "▸ ") + "Done and cleared (${cleared.size})")
                }
            }
            if (showCleared) {
                items(cleared, key = { "c" + it.id }) { card ->
                    PulseCardView(card, feed, state, vm)
                }
            }
        }
    }
}

@Composable
private fun PulseFeedHeader(feed: PulseFeed, state: ConduitUiState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        val bits = mutableListOf<String>()
        if (feed.unseen > 0) bits.add("${feed.unseen} new")
        if (feed.quietNow.isNotEmpty()) {
            bits.add(
                when (feed.quietNow) {
                    "day" -> "Quiet for today"
                    else -> "Quiet until " + pulseFmt(feed.quietEndsAt)
                }
            )
        }
        if (state.pulseState?.enabled == false) bits.add("Pulse is off — only older cards")
        if (bits.isNotEmpty()) {
            Text(
                bits.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        if (feed.trouble.isNotBlank()) {
            Text(
                feed.trouble,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun PulseCardView(card: PulseCard, feed: PulseFeed, state: ConduitUiState, vm: ConduitViewModel) {
    val caps = state.capabilities
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var whyOpen by remember(card.id) { mutableStateOf(false) }
    var restMenu by remember(card.id) { mutableStateOf(false) }
    var downSheet by remember(card.id) { mutableStateOf(false) }
    val dim = card.isInProgress || card.isCleared
    val alpha = if (card.isCleared) 0.55f else if (card.isInProgress) 0.65f else 1f

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f * alpha),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    card.heading,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (card.isHeld) {
                    Text(
                        "Held for the brief",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                if (card.seenAt == null && !card.isCleared) {
                    Text(
                        "New",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            val title = card.displayTitle
            if (title.isNotBlank()) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (card.quote.isNotBlank() && card.quote != title) {
                Text(
                    "“" + card.quote + "”",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (card.news.isNotBlank() && card.news != title) {
                Text(
                    card.news,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    modifier = Modifier.padding(top = 4.dp),
                    maxLines = 12,
                )
            }
            card.look?.let { look ->
                val lookText = listOf(look.line, look.detail).filter { it.isNotBlank() }.joinToString("\n")
                if (look.shape == "brief") {
                    Text(
                        look.briefSummary.ifBlank { lookText },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    PulseBriefSection("Today", look.today, card, vm, alpha)
                    PulseBriefSection("Still open", look.open, card, vm, alpha)
                    if (look.held > 0) {
                        Text(
                            "${look.held} more held for the brief",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                } else if (lookText.isNotBlank()) {
                    Text(
                        lookText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (look.shape != "brief" && look.factLines.isNotEmpty()) {
                    val facts = look.factLines.joinToString(" · ") { (k, v) -> k.replace('_', ' ') + ": " + v }
                    Text(
                        facts,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            card.proposal?.let { pr ->
                Column(Modifier.padding(top = 6.dp)) {
                    if (pr.line.isNotBlank()) {
                        Text(pr.line, style = MaterialTheme.typography.bodyMedium)
                    }
                    val st = pr.stateText
                    if (st.isNotBlank()) {
                        Text(
                            st + if (pr.note.isNotBlank()) " — " + pr.note else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pr.state == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            card.inProgressText(System.currentTimeMillis() / 1000.0)?.let { txt ->
                Text(txt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
            }
            if (card.isCleared) {
                val clearedTxt = card.clearedTitle()
                if (clearedTxt.isNotBlank()) {
                    Text(
                        clearedTxt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else if (card.isAwayForWrongTime) {
                Text("Wrong time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
            val stamp = pulseFmt(card.createdAt)
            if (stamp.isNotBlank()) {
                Text(
                    stamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            if (whyOpen) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (card.why.isNotBlank()) {
                        Text(card.why, style = MaterialTheme.typography.bodySmall)
                    }
                    card.learned?.takeIf { "pulse_explains" in caps }?.let { f ->
                        Text(
                            "Pulse learned: ${f.scope} ${f.value} (effect ${"%.2f".format(f.effect)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    card.lookedText?.takeIf { "pulse_look" in caps }?.let { t ->
                        Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    card.backText?.let { t ->
                        Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            card.kanbanTask?.let { kt ->
                if (kt.isNotEmpty()) {
                    Text(
                        "Kanban task: $kt (open it on the board)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            // ---- action rows ----
            if (card.isProposal && card.proposal != null) {
                val pr = card.proposal
                Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        pr.state == "waiting" && "pulse_proposals" in caps -> {
                            TextButton(onClick = { vm.pulseProposal(pr.id, "add") }) { Text("Add") }
                            TextButton(onClick = { vm.pulseProposal(pr.id, "dismiss") }) { Text("Not now") }
                        }
                        pr.canUndo && "pulse_proposals" in caps -> {
                            TextButton(onClick = { vm.pulseProposal(pr.id, "undo") }) { Text("Undo") }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.padding(top = 2.dp).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (card.doneAt == null && card.doneAllowed(caps)) {
                        TextButton(onClick = { vm.pulseDone(card, true) }) { Text("Done") }
                    }
                    if (card.doneAt != null && card.doneAllowed(caps)) {
                        TextButton(onClick = { vm.pulseDone(card, false) }) { Text("Undo done") }
                    }
                    val restChoices = card.restChoices(caps, feed.night, feed.briefTime)
                    val canRest = !card.isCleared && "pulse_dismiss" in caps &&
                        (restChoices.isNotEmpty() || card.canPutAwayForGood(caps))
                    if (card.isResting) {
                        TextButton(onClick = { vm.pulseDismiss(card, dismissed = false) }) { Text("Put back") }
                    } else if (canRest) {
                        Box {
                            TextButton(onClick = { restMenu = true }) { Text("Not now ▾") }
                            DropdownMenu(expanded = restMenu, onDismissRequest = { restMenu = false }) {
                                for (c in restChoices) {
                                    DropdownMenuItem(
                                        text = { Text(c.title) },
                                        onClick = { restMenu = false; vm.pulseDismiss(card, until = c.wire) },
                                    )
                                }
                                if (card.canPutAwayForGood(caps)) {
                                    DropdownMenuItem(
                                        text = { Text("Don't bring it back") },
                                        onClick = { restMenu = false; vm.pulseDismiss(card, until = null) },
                                    )
                                }
                            }
                        }
                    }
                    if (card.isRatable && "pulse_feed" in caps) {
                        TextButton(onClick = { vm.pulseRate(card, true) }) { Text("👍") }
                        TextButton(onClick = { downSheet = true }) { Text("👎") }
                    }
                    if (card.showsWhy(caps)) {
                        TextButton(onClick = { whyOpen = !whyOpen }) { Text("Why?") }
                    }
                    if ("pulse_acted" in caps && card.actionAllowed(caps)) {
                        TextButton(onClick = { vm.pulseDoIt(card) }) { Text("Do it") }
                    }
                    card.look?.actions?.forEach { act ->
                        when (act.does) {
                            "ask" -> if ("pulse_acted" in caps && !card.isCleared && !card.isProposal) {
                                TextButton(onClick = { vm.pulseDoIt(card, words = act.value) }) {
                                    Text(act.label.ifBlank { "Ask" })
                                }
                            }
                            "open" -> {
                                val url = act.value
                                TextButton(onClick = {
                                    val ok = openPulseUrl(ctx, url)
                                    if (!ok) Toast.makeText(ctx, "Couldn't open that link", Toast.LENGTH_SHORT).show()
                                }) { Text(act.label.ifBlank { "Open link" }) }
                            }
                            "draft" -> TextButton(onClick = {
                                clipboard.setText(AnnotatedString(act.value))
                                Toast.makeText(ctx, "Draft copied", Toast.LENGTH_SHORT).show()
                            }) { Text(act.label.ifBlank { "Draft" }) }
                            else -> {}
                        }
                    }
                    if (card.chatId.isNotEmpty() && card.chatId != feed.homeChatId && card.kanbanTask == null) {
                        TextButton(onClick = { vm.pulseChatLink(card) }) {
                            Text("Open chat" + if (card.chatTitle.isNotBlank()) " “" + card.chatTitle.take(24) + "”" else "")
                        }
                    }
                }
            }
        }
    }

    if (downSheet) {
        val reasons = pulseDownReasons(caps)
        val asks = card.kind == "followup" || "pulse_learns" in caps
        var picked by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { downSheet = false },
            title = { Text(if (asks) "Why not?" else "Not useful?") },
            text = {
                Column {
                    if (asks) {
                        for ((code, title) in reasons) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { picked = code }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (picked == code) "◉ " else "○ ", color = MaterialTheme.colorScheme.primary)
                                Text(title)
                            }
                        }
                    } else {
                        Text("Pulse will bring less like this.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !asks || picked != null,
                    onClick = {
                        downSheet = false
                        vm.pulseRate(card, false, picked)
                    },
                ) { Text("Send") }
            },
            dismissButton = {
                TextButton(onClick = { downSheet = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PulseBriefSection(
    label: String,
    lines: List<PulseBriefLine>,
    card: PulseCard,
    vm: ConduitViewModel,
    alpha: Float,
) {
    if (lines.isEmpty()) return
    Column(Modifier.padding(top = 6.dp)) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        for (line in lines) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                Text(
                    (if (line.marked) "✓ " else "• ") + line.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    modifier = Modifier.weight(1f),
                )
                val item = line.item
                if (item != null && card.kind == "brief" && !card.isCleared) {
                    when {
                        !line.marked -> {
                            TextButton(onClick = { vm.pulseBriefLine(card, item, "done") }) { Text("Done", style = MaterialTheme.typography.labelSmall) }
                            TextButton(onClick = { vm.pulseBriefLine(card, item, "rest") }) { Text("Not now", style = MaterialTheme.typography.labelSmall) }
                        }
                        line.markWhat == "done" && line.markByUser -> {
                            TextButton(onClick = { vm.pulseBriefLine(card, item, null) }) { Text("Undo", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
        }
    }
}

private fun openPulseUrl(ctx: android.content.Context, url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme !in setOf("http", "https", "mailto", "tel", "sms", "geo", "maps")) return false
    return try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }
}

// ------------------------------------------------------------------ learned tab

@Composable
private fun PulseLearnedTab(state: ConduitUiState, vm: ConduitViewModel, feedCap: Boolean, caps: Set<String>) {
    if (!feedCap) {
        UnavailableCard("Pulse isn't available on this host (pulse_feed missing).")
        return
    }
    val learned = state.pulseLearned
    val levels = learned?.levels ?: state.pulseFeed?.levels ?: emptyMap()
    var confirmReset by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        item {
            Text("How Pulse brings each kind", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
        }
        val kinds = listOf("followup" to "Follow-ups", "deadline" to "Deadlines", "next" to "Next steps")
        for ((kind, label) in kinds) {
            item(key = "lvl-$kind") {
                val cur = levels[kind] ?: "brief"
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        for ((wire, title) in listOf("push" to "Push", "screen" to "Screen", "brief" to "Brief", "off" to "Off")) {
                            val sel = cur == wire
                            if (sel) {
                                Text(
                                    "✓ " + title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            } else {
                                TextButton(onClick = { vm.pulseSetLevel(kind, wire) }) {
                                    Text(title, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
        if ("pulse_explains" in caps) {
            item {
                Divider(Modifier.padding(vertical = 8.dp))
                Text("What Pulse learned", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            val lessons = learned?.lessons ?: emptyList()
            if (lessons.isEmpty()) {
                item {
                    Text(
                        "Nothing learned yet. Ratings and Do it / Done teach Pulse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
            }
            items(lessons, key = { it.id }) { l ->
                PulseLessonRow(l, vm)
            }
            val prefs = learned?.preferences ?: emptyList()
            if (prefs.isNotEmpty()) {
                item {
                    Text(
                        "Preferences",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                    )
                }
                items(prefs, key = { it.scope + ":" + it.value }) { p ->
                    PulsePreferenceRow(p)
                }
            }
            item {
                Divider(Modifier.padding(vertical = 8.dp))
                OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Reset everything Pulse learned")
                }
            }
        } else {
            item {
                UnavailableCard("This host's plugin doesn't report pulse_explains, so what Pulse learned isn't shown.")
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset what Pulse learned?") },
            text = { Text("Pulse forgets every rule, level change and rating lesson. You can undo it from the lessons list right after.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    vm.pulseResetLearned("everything", "")
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PulseLessonRow(l: PulseLesson, vm: ConduitViewModel) {
    val text = l.text.ifBlank {
        listOf(l.what, l.kind, l.value, l.cause).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp, end = 4.dp)) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(text, style = MaterialTheme.typography.bodySmall)
                val meta = listOf(pulseFmt(l.createdAt), l.chatTitle).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = { vm.pulseUndoLesson(l.id) }) { Text("Undo") }
        }
    }
}

@Composable
private fun PulsePreferenceRow(p: PulsePreference) {
    val label = listOf(p.scope, p.value, "pushes ${p.pushes}", "useful ${"%.2f".format(p.useful)}")
        .filter { it.isNotBlank() }
        .joinToString(" · ")
    Text(
        label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

// ------------------------------------------------------------------ left out tab

@Composable
private fun PulseLeftOutTab(state: ConduitUiState, vm: ConduitViewModel, caps: Set<String>) {
    if ("pulse_explains" !in caps) {
        UnavailableCard("This host's plugin doesn't report pulse_explains, so what Pulse left out isn't shown.")
        return
    }
    val entries = state.pulseLeftOut
    if (entries.isEmpty()) {
        Text(
            "Nothing left out right now.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        items(entries, key = { it.id }) { e ->
            PulseLeftOutRow(e, vm)
        }
    }
}

@Composable
private fun PulseLeftOutRow(e: PulseLeftOut, vm: ConduitViewModel) {
    val why = listOf(e.decision, e.skip, e.kind, e.why).filter { it.isNotBlank() }.joinToString(" · ")
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp, end = 4.dp)) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(e.text, style = MaterialTheme.typography.bodyMedium)
                if (why.isNotBlank()) {
                    Text(why, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                e.learned?.let { f ->
                    Text(
                        "Rule: ${f.scope} ${f.value} (effect ${"%.2f".format(f.effect)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (e.cardId == null) {
                TextButton(onClick = { vm.pulseBringUp(e.id) }) { Text("Bring it up") }
            }
        }
    }
}

// ------------------------------------------------------------------ memory tab

@Composable
private fun PulseMemoryTab(state: ConduitUiState, vm: ConduitViewModel, pulseCap: Boolean, caps: Set<String>) {
    if (!pulseCap) {
        UnavailableCard("Pulse isn't available on this host (pulse missing).")
        return
    }
    if (state.pulseState?.enabled == false) {
        UnavailableCard("Pulse is off. Turn it on in the Settings tab to have it remember things.")
    }
    var askText by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        if ("pulse_asks" in caps) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = askText,
                        onValueChange = { askText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Ask Pulse to remind you…") },
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            val t = askText.trim()
                            if (t.isNotEmpty()) { vm.pulseAsk(t); askText = "" }
                        }),
                    )
                    TextButton(
                        enabled = askText.isNotBlank(),
                        onClick = {
                            val t = askText.trim()
                            if (t.isNotEmpty()) { vm.pulseAsk(t); askText = "" }
                        },
                    ) { Text("Ask") }
                }
                Text(
                    "Comes up tomorrow morning unless you say when.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Divider()
            }
        }
        if (state.pulseMemoryLoading && state.pulseMemory.isEmpty()) {
            item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        }
        val items = state.pulseMemory
        if (items.isEmpty() && !state.pulseMemoryLoading) {
            item {
                Text(
                    "Pulse hasn't remembered anything yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
        items(items, key = { it.id }) { m ->
            PulseMemoryRow(m, vm)
        }
    }
}

@Composable
private fun PulseMemoryRow(m: PulseMemoryItem, vm: ConduitViewModel) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp, end = 4.dp)) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(m.kind.replace('_', ' '), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(m.text, style = MaterialTheme.typography.bodyMedium)
                val meta = listOf(
                    m.due,
                    if (m.everyYear.isNotBlank()) "every year " + m.everyYear else "",
                    m.place,
                    if (m.fromInbox) "from inbox" else "",
                    m.chatTitleOrEmpty(),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = { vm.pulseForget(m.id) }) { Text("Forget") }
        }
    }
}

private fun PulseMemoryItem.chatTitleOrEmpty(): String =
    if (chatId.isNotBlank()) "chat " + chatId.take(8) else ""

// ------------------------------------------------------------------ followups tab

@Composable
private fun PulseFollowupsTab(state: ConduitUiState, vm: ConduitViewModel) {
    if ("pulse" !in state.capabilities) {
        UnavailableCard("Pulse isn't available on this host (pulse missing).")
        return
    }
    var items by remember { mutableStateOf<List<PulseFollowup>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) {
        loading = true
        vm.pulseFollowups { r ->
            loading = false
            when (r) {
                is PulseResult.Ok -> { items = r.value; err = null }
                else -> err = r.errorText
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Follow-ups Pulse is checking" + (items?.let { " (${it.size})" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { reload++ }, enabled = !loading) { Text(if (loading) "Loading…" else "Refresh") }
            }
            Text(
                "Act on follow-ups from the Feed tab's cards.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        err?.let { e ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Text(e, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }
        }
        val list = items
        if (loading && list == null) {
            item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        } else if (list != null && list.isEmpty()) {
            item {
                Text(
                    "No follow-ups right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        } else if (list != null) {
            items(list, key = { it.id }) { f -> PulseFollowupRow(f) }
        }
    }
}

@Composable
private fun PulseFollowupRow(f: PulseFollowup) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    f.decision.replaceFirstChar { it.uppercase() }.ifBlank { "Waiting" },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                val stamp = pulseFmt(f.updatedAt)
                if (stamp.isNotBlank()) {
                    Text(stamp, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (f.text.isNotBlank()) {
                Text(f.text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
            }
            if (f.news.isNotBlank()) {
                Text(f.news, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 3.dp), maxLines = 8)
            }
            if (f.why.isNotBlank()) {
                Text(f.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
            if (f.evidence.isNotBlank()) {
                Text("“" + f.evidence.take(200) + "”", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
            val meta = buildList {
                if (f.profile.isNotBlank()) add("profile " + f.profile)
                if (f.chatId.isNotBlank()) add("chat " + f.chatId.take(8))
                if (f.checks > 0) add("checked ${f.checks}×")
                f.nextCheckAt?.let { add("next check " + pulseFmt(it)) }
            }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ settings tab

private val PULSE_HM_RE = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

private fun pulseValidHm(s: String): Boolean = PULSE_HM_RE.matches(s.trim())

private fun pulseNextReportTime(times: List<String>): String {
    val defaults = listOf("08:00", "13:00", "18:00", "09:00", "12:00", "15:00", "20:00", "07:00", "22:00", "10:00", "16:00", "21:00")
    return defaults.firstOrNull { d -> times.none { it.trim() == d } } ?: "12:00"
}

private fun pulseModelLabel(m: app.hermesconduit.model.PulseModelRef?): String =
    m?.let { (if (it.provider.isBlank()) "" else it.provider + "/") + it.model } ?: "Default"

@Composable
private fun PulseSection(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun PulseSettingsTab(state: ConduitUiState, vm: ConduitViewModel, pulseCap: Boolean, caps: Set<String>) {
    if (!pulseCap) {
        UnavailableCard("Pulse settings aren't available on this host (pulse missing).")
        return
    }
    val st = state.pulseState
    if (st == null) {
        if (state.pulseStateLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            UnavailableCard("Couldn't read Pulse's state from the host.")
        }
        return
    }
    LaunchedEffect(Unit) { vm.loadProfiles() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
    ) {
        // ---- status ----
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Pulse is ${if (st.enabled) "On" else "Off"}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val sub = mutableListOf<String>()
                    if (st.enabled && st.running) sub.add("running")
                    if (st.enabled && !st.running) sub.add("waiting for its next tick")
                    if (st.staleBuild) sub.add("older plugin build")
                    if (st.quietNow.isNotEmpty()) sub.add(if (st.quietNow == "day") "quiet today" else "quiet until " + pulseFmt(st.quietEndsAt))
                    sub.add("Pulse in ${st.profile ?: "default"}")
                    if (sub.isNotEmpty()) {
                        Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Switch(
                    checked = st.enabled,
                    onCheckedChange = { vm.pulseSetEnabled(it) },
                    enabled = !state.pulseBusy,
                )
            }
        }
        if (st.hostProblem.isNotBlank()) PulseTextRow("Host problem", st.hostProblem, error = true)
        if (st.homeProblem.isNotBlank()) PulseTextRow("Setup", st.homeProblem)
        if (st.turnTrouble != null) PulseTextRow("Turns", st.turnTrouble.line.ifBlank { st.turnTrouble.detail })
        PulseTextRow("Chat", st.homeChat?.title?.ifBlank { st.homeTitle } ?: st.homeTitle.ifBlank { "Pulse" })
        PulseTextRow("Model", pulseModelLabel(st.model))
        PulseTextRow("Next report", st.nextReportAt?.takeIf { st.dailyReport }?.let(::pulseFmt) ?: "Off")
        PulseTextRow("Cards", "unseen ${st.unseenCards} · held ${st.heldCards}")
        if (st.enabled) {
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = { vm.pulseSendReport() }, modifier = Modifier.fillMaxWidth()) {
                Text("Send a report now")
            }
        }
        Spacer(Modifier.height(6.dp))

        PulseScheduleSection(st, vm, caps, state.pulseBusy)
        PulseQuietSection(st, vm, caps, state.pulseBusy)
        PulseBudgetsSection(st, vm, caps, state.pulseBusy)
        if ("pulse_model" in caps) {
            PulseModelSection(st, vm, state.modelOptions, state.pulseBusy)
        }
        PulseProfilesSection(st, vm, caps, state.profiles.map { it.name }, state.pulseBusy)
        if ("pulse_note" in caps) {
            PulseNoteSection(st, vm, state.pulseBusy)
        }
        PulseTogglesSection(st, vm, caps, state.pulseBusy)
        PulseBackfillSection(st, vm, state.pulseBusy)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PulseScheduleSection(st: PulseState, vm: ConduitViewModel, caps: Set<String>, busy: Boolean) {
    var times by remember(st) { mutableStateOf(st.reportTimes) }
    var brief by remember(st) { mutableStateOf(st.briefTime) }
    var tz by remember(st) { mutableStateOf(st.timeZoneSet) }
    val timesValid = times.size in 1..12 && times.all { pulseValidHm(it) }
    val timesChanged = times.map { it.trim() } != st.reportTimes
    PulseSection(
        "Report times",
        "When Pulse sends its daily reports (1–12 times, HH:MM; ${st.timeZone.ifBlank { "host time zone" }}).",
    ) {
        for ((i, t) in times.withIndex()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = t,
                    onValueChange = { v ->
                        times = times.toMutableList().also { it[i] = v.take(5) }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    label = { Text("Report ${i + 1}") },
                    isError = t.isNotBlank() && !pulseValidHm(t),
                )
                TextButton(
                    enabled = times.size > 1,
                    onClick = { times = times.toMutableList().also { it.removeAt(i) } },
                ) { Text("✕") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                enabled = times.size < 12,
                onClick = { times = times + pulseNextReportTime(times) },
            ) { Text("+ Add time") }
            TextButton(
                enabled = timesChanged && timesValid && !busy,
                onClick = {
                    vm.pulseUpdate(buildJsonObject {
                        put("report_times", buildJsonArray { times.forEach { add(JsonPrimitive(it.trim())) } })
                    })
                },
            ) { Text("Save times") }
        }
        if (!timesValid) {
            Text("Every report time must be HH:MM.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Daily report", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = st.dailyReport,
                onCheckedChange = { vm.pulseUpdate(buildJsonObject { put("daily_report", it) }) },
                enabled = !busy,
            )
        }
        if (st.nextReportAt != null && st.dailyReport) {
            Text("Next report: " + pulseFmt(st.nextReportAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if ("pulse_daily_brief" in caps) {
            Divider(Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = brief,
                    onValueChange = { brief = it.take(5) },
                    singleLine = true,
                    label = { Text("Morning brief time") },
                    isError = brief.isNotBlank() && !pulseValidHm(brief),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = brief.trim() != st.briefTime && pulseValidHm(brief) && !busy,
                    onClick = { vm.pulseUpdate(buildJsonObject { put("brief_time", brief.trim()) }) },
                ) { Text("Save") }
            }
        }
        Divider(Modifier.padding(vertical = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = tz,
                onValueChange = { tz = it.take(64) },
                singleLine = true,
                label = { Text("Time zone (blank = automatic)") },
                placeholder = { Text(st.timeZone) },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                enabled = tz.trim() != st.timeZoneSet && !busy,
                onClick = { vm.pulseUpdate(buildJsonObject { put("time_zone", tz.trim()) }) },
            ) { Text("Save") }
        }
    }
}

@Composable
private fun PulseQuietSection(st: PulseState, vm: ConduitViewModel, caps: Set<String>, busy: Boolean) {
    val quietCap = "pulse_quiet" in caps
    val hoursCap = "pulse_hours" in caps
    if (!quietCap && !hoursCap) return
    var days by remember(st) { mutableStateOf(st.quietDays.toSet()) }
    var nightFrom by remember(st) { mutableStateOf(st.night.getOrNull(0) ?: "22:00") }
    var nightTo by remember(st) { mutableStateOf(st.night.getOrNull(1) ?: "07:00") }
    var nightOn by remember(st) { mutableStateOf(st.night.size >= 2) }
    PulseSection("Quiet & night") {
        if (quietCap) {
            val quietStatus = when {
                st.quietNow == "day" -> "Quiet for today"
                st.quietNow.isNotEmpty() -> "Quiet until " + pulseFmt(st.quietEndsAt).ifBlank { "later" }
                else -> "Not quiet"
            }
            Text(quietStatus, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (st.quietNow != "day") {
                    TextButton(
                        enabled = !busy,
                        onClick = { vm.pulseUpdate(buildJsonObject { put("quiet_until", "today") }) },
                    ) { Text("Quiet for today") }
                }
                if (st.quietNow.isNotEmpty() || st.quietUntil != null) {
                    TextButton(
                        enabled = !busy,
                        onClick = { vm.pulseUpdate(buildJsonObject { put("quiet_until", JsonNull) }) },
                    ) { Text("End quiet") }
                }
            }
            Text(
                "QUIET DAYS",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                for (d in 0..6) {
                    val on = d in days
                    TextButton(onClick = { days = if (on) days - d else days + d }) {
                        Text(
                            (if (on) "✓ " else "") + dayNames[d],
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    days.sorted().joinToString(", ") { dayNames[it] }.ifEmpty { "No quiet days" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = days != st.quietDays.toSet() && !busy,
                    onClick = {
                        vm.pulseUpdate(buildJsonObject {
                            put("quiet_days", buildJsonArray { days.sorted().forEach { add(JsonPrimitive(it)) } })
                        })
                    },
                ) { Text("Save quiet days") }
            }
        }
        if (hoursCap) {
            if (quietCap) Divider(Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Night hours", style = MaterialTheme.typography.bodyMedium)
                    if (st.nightNow) {
                        Text("In night hours now", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Switch(checked = nightOn, onCheckedChange = { nightOn = it }, enabled = !busy)
            }
            if (nightOn) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = nightFrom,
                        onValueChange = { nightFrom = it.take(5) },
                        singleLine = true,
                        label = { Text("From") },
                        isError = !pulseValidHm(nightFrom),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = nightTo,
                        onValueChange = { nightTo = it.take(5) },
                        singleLine = true,
                        label = { Text("To") },
                        isError = !pulseValidHm(nightTo),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            val nightValid = !nightOn ||
                (pulseValidHm(nightFrom) && pulseValidHm(nightTo) && nightFrom.trim() != nightTo.trim())
            val nightChanged = if (nightOn) {
                st.night != listOf(nightFrom.trim(), nightTo.trim())
            } else {
                st.night.isNotEmpty()
            }
            Row {
                TextButton(
                    enabled = nightChanged && nightValid && !busy,
                    onClick = {
                        vm.pulseUpdate(buildJsonObject {
                            put(
                                "night",
                                if (nightOn) {
                                    buildJsonArray {
                                        add(JsonPrimitive(nightFrom.trim()))
                                        add(JsonPrimitive(nightTo.trim()))
                                    }
                                } else {
                                    buildJsonArray { }
                                },
                            )
                        })
                    },
                ) { Text("Save night hours") }
            }
            if (!nightValid) {
                Text(
                    "Night hours need two different HH:MM times.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun PulseBudgetsSection(st: PulseState, vm: ConduitViewModel, caps: Set<String>, busy: Boolean) {
    if ("pulse_nudge" !in caps) return
    var nudge by remember(st) { mutableStateOf(st.nudge.ifBlank { "balanced" }) }
    var mem by remember(st) { mutableStateOf(st.dailyTokens.toString()) }
    var followNudge by remember(st) { mutableStateOf(!st.followupDailyTokensSet) }
    var fu by remember(st) { mutableStateOf((st.followupDailyTokens ?: 150000).toString()) }
    val memN = mem.trim().toIntOrNull()
    val fuN = fu.trim().toIntOrNull()
    val memOk = memN != null && memN in 10_000..5_000_000
    val fuOk = followNudge || (fuN != null && fuN in 10_000..5_000_000)
    PulseSection("Budgets", "Daily token budgets (10,000–5,000,000).") {
        Text("Nudge level", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            for ((wire, title) in listOf("gentle" to "Gentle", "balanced" to "Balanced", "eager" to "Eager")) {
                val sel = nudge == wire
                if (sel) {
                    Text(
                        "✓ $title",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                } else {
                    TextButton(onClick = { nudge = wire }) { Text(title, style = MaterialTheme.typography.labelMedium) }
                }
            }
            if (nudge != st.nudge) {
                TextButton(
                    enabled = !busy,
                    onClick = { vm.pulseUpdate(buildJsonObject { put("nudge", nudge) }) },
                ) { Text("Save") }
            }
        }
        Divider(Modifier.padding(vertical = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = mem,
                onValueChange = { mem = it.filter { ch -> ch.isDigit() }.take(8) },
                singleLine = true,
                label = { Text("Memory budget / day") },
                isError = !memOk,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                enabled = memOk && memN != st.dailyTokens && !busy,
                onClick = {
                    val n = mem.trim().toIntOrNull() ?: return@TextButton
                    vm.pulseUpdate(buildJsonObject { put("memory_daily_tokens", n) })
                },
            ) { Text("Save") }
        }
        if (!memOk) {
            Text("Memory budget must be 10,000–5,000,000.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        Text(
            "Memory used today: ${st.memoryTokens} of ${st.dailyTokens} tokens" + if (st.memoryChunks > 0) " · ${st.memoryChunks} chunks" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Follow-up budget follows nudge", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = followNudge,
                onCheckedChange = { on ->
                    followNudge = on
                    if (on) {
                        vm.pulseUpdate(buildJsonObject { put("followup_daily_tokens", JsonNull) })
                    }
                },
                enabled = !busy,
            )
        }
        if (!followNudge) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = fu,
                    onValueChange = { fu = it.filter { ch -> ch.isDigit() }.take(8) },
                    singleLine = true,
                    label = { Text("Follow-up budget / day") },
                    isError = !fuOk,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = fuOk && !busy,
                    onClick = {
                        val n = fu.trim().toIntOrNull() ?: return@TextButton
                        vm.pulseUpdate(buildJsonObject { put("followup_daily_tokens", n) })
                    },
                ) { Text("Save") }
            }
            if (!fuOk) {
                Text("Follow-up budget must be 10,000–5,000,000.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            "Follow-ups used today: ${st.followupTokensToday} tokens" + (st.followupDailyTokens?.let { " of $it" } ?: ""),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PulseModelSection(
    st: PulseState,
    vm: ConduitViewModel,
    existingOptions: List<ModelChoice>,
    busy: Boolean,
) {
    var options by remember(existingOptions) { mutableStateOf(existingOptions) }
    var loading by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var prov by remember(st) { mutableStateOf(st.model?.provider ?: "") }
    var model by remember(st) { mutableStateOf(st.model?.model ?: "") }
    LaunchedEffect(existingOptions) {
        if (options.isEmpty()) {
            loading = true
            vm.pulseModelOptions { opts ->
                options = opts
                loading = false
            }
        }
    }
    PulseSection("Model", "What Pulse runs on. Default uses the chat's own model.") {
        Text(
            "Current: " + pulseModelLabel(st.model) +
                (st.defaultModel?.let { d -> " · Default runs ${pulseModelLabel(d)}" } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { menuOpen = true }, enabled = !busy) {
                Text(if (loading) "Loading models…" else "Choose model ▾")
            }
            if (st.model != null) {
                TextButton(
                    enabled = !busy,
                    onClick = { vm.pulseUpdate(buildJsonObject { put("model", JsonNull) }) },
                ) { Text("Use Default") }
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Default" + (st.defaultModel?.let { d -> " — " + pulseModelLabel(d) } ?: ""), maxLines = 1) },
                onClick = {
                    menuOpen = false
                    vm.pulseUpdate(buildJsonObject { put("model", JsonNull) })
                },
            )
            for (c in options) {
                DropdownMenuItem(
                    text = { Text(c.providerName + " / " + c.model, maxLines = 1) },
                    onClick = {
                        menuOpen = false
                        vm.pulseUpdate(buildJsonObject {
                            put("model", buildJsonObject {
                                put("provider", c.provider)
                                put("model", c.model)
                            })
                        })
                    },
                )
            }
        }
        if (!loading && options.isEmpty()) {
            Text(
                "Couldn't load the host's model list. Enter a provider and model below.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = prov,
                onValueChange = { prov = it.take(100) },
                singleLine = true,
                label = { Text("Provider") },
                modifier = Modifier.weight(0.45f),
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it.take(200) },
                singleLine = true,
                label = { Text("Model") },
                modifier = Modifier.weight(0.55f),
            )
        }
        Row {
            TextButton(
                enabled = model.trim().isNotEmpty() && !busy,
                onClick = {
                    vm.pulseUpdate(buildJsonObject {
                        put("model", buildJsonObject {
                            if (prov.trim().isNotEmpty()) put("provider", prov.trim())
                            put("model", model.trim())
                        })
                    })
                },
            ) { Text("Save model") }
        }
    }
}

@Composable
private fun PulseProfilesSection(
    st: PulseState,
    vm: ConduitViewModel,
    caps: Set<String>,
    knownProfiles: List<String>,
    busy: Boolean,
) {
    val exclCap = "pulse_profile_exclusions" in caps
    var excl by remember(st) { mutableStateOf(st.excludedProfiles.toSet()) }
    val candidates = (st.otherProfiles + knownProfiles + st.excludedProfiles)
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != st.profile }
        .distinct()
        .sorted()
    PulseSection("Profiles", "Pulse runs in ${st.profile ?: "default"}.") {
        Text(
            if (st.reportProfiles == "this") "Reports read only this profile" else "Reports read all profiles",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            for ((wire, title) in listOf("all" to "All profiles", "this" to "This profile only")) {
                val sel = st.reportProfiles == wire
                if (sel) {
                    Text(
                        "✓ $title",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                } else {
                    TextButton(
                        enabled = !busy,
                        onClick = { vm.pulseUpdate(buildJsonObject { put("report_profiles", wire) }) },
                    ) { Text(title, style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
        if (exclCap) {
            Divider(Modifier.padding(vertical = 6.dp))
            Text(
                "EXCLUDED PROFILES",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (candidates.isEmpty()) {
                Text(
                    "No other profiles to exclude.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                for (name in candidates) {
                    val on = name in excl
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { excl = if (on) excl - name else excl + name },
                    ) {
                        Checkbox(
                            checked = on,
                            onCheckedChange = { c -> excl = if (c) excl + name else excl - name },
                            enabled = !busy,
                        )
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row {
                    TextButton(
                        enabled = excl != st.excludedProfiles.toSet() && !busy,
                        onClick = {
                            vm.pulseUpdate(buildJsonObject {
                                put("excluded_profiles", buildJsonArray { excl.sorted().forEach { add(JsonPrimitive(it)) } })
                            })
                        },
                    ) { Text("Save exclusions") }
                }
            }
        }
    }
}

@Composable
private fun PulseNoteSection(st: PulseState, vm: ConduitViewModel, busy: Boolean) {
    var note by remember(st) { mutableStateOf(st.note) }
    PulseSection("Note", "Told to Pulse on every run (up to 1500 characters).") {
        OutlinedTextField(
            value = note,
            onValueChange = { if (it.length <= 1500) note = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            label = { Text("Note for Pulse") },
        )
        Text(
            "${note.length} / 1500",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row {
            TextButton(
                enabled = note != st.note && !busy,
                onClick = { vm.pulseUpdate(buildJsonObject { put("note", note) }) },
            ) { Text("Save note") }
            if (st.note.isNotEmpty()) {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        note = ""
                        vm.pulseUpdate(buildJsonObject { put("note", "") })
                    },
                ) { Text("Clear") }
            }
        }
    }
}

@Composable
private fun PulseTogglesSection(st: PulseState, vm: ConduitViewModel, caps: Set<String>, busy: Boolean) {
    val rows = buildList {
        add(Triple("memory", "Remember things (memory)", st.memory))
        add(Triple("followups", "Follow-ups", st.followups))
        add(Triple("look_ahead", "2-week look ahead", st.lookAhead))
        if ("pulse_inbox" in caps) st.inboxDeadlines?.let { add(Triple("inbox_deadlines", "Inbox deadlines", it)) }
        if ("pulse_look" in caps) st.lookFirst?.let { add(Triple("look_first", "Look things up before writing", it)) }
        if ("pulse_where" in caps) st.where?.let { add(Triple("where", "Where you are", it)) }
        if ("pulse_private" in caps) st.privatePushes?.let { add(Triple("private_pushes", "Private pushes", it)) }
        if ("pulse_spots" in caps) st.spots?.let { add(Triple("spots", "Walking past", it)) }
    }
    if (rows.isEmpty()) return
    PulseSection("More") {
        for ((key, label, value) in rows) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = value,
                    onCheckedChange = { on -> vm.pulseUpdate(buildJsonObject { put(key, on) }) },
                    enabled = !busy,
                )
            }
        }
    }
}

@Composable
private fun PulseBackfillSection(st: PulseState, vm: ConduitViewModel, busy: Boolean) {
    var daysText by remember(st) { mutableStateOf(st.backfillDays.toString()) }
    var estimate by remember(st) { mutableStateOf<PulseBackfillEstimate?>(null) }
    var estimating by remember(st) { mutableStateOf(false) }
    var err by remember(st) { mutableStateOf<String?>(null) }
    val days = daysText.trim().toIntOrNull()
    val daysOk = days != null && days in 1..365
    val bf = st.backfill
    val stateLabel = when (bf.state) {
        "reading" -> "Reading older chats…"
        "paused" -> "Paused"
        "done" -> "Done"
        "cancelled" -> "Cancelled"
        else -> "Not started"
    }
    PulseSection("Backfill", "Read older chats into Pulse's memory (1–365 days).") {
        Text(stateLabel, style = MaterialTheme.typography.bodyMedium)
        val meta = buildList {
            if (bf.from != null) add("from " + pulseFmt(bf.from))
            if (bf.to != null) add("to " + pulseFmt(bf.to))
            bf.days?.let { add("$it days") }
            if (bf.narrow) add("narrow")
            if (bf.unreadable.isNotEmpty()) add("unreadable: " + bf.unreadable.joinToString(", "))
        }.joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = daysText,
                onValueChange = {
                    daysText = it.filter { ch -> ch.isDigit() }.take(3)
                    err = null
                },
                singleLine = true,
                label = { Text("Days to read") },
                isError = !daysOk,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                enabled = daysOk && !estimating && !busy,
                onClick = {
                    val d = days
                    if (d != null) {
                        estimating = true
                        err = null
                        vm.pulseBackfillEstimate(d) { r ->
                            estimating = false
                            when (r) {
                                is PulseResult.Ok -> { estimate = r.value; err = null }
                                else -> { estimate = null; err = r.errorText }
                            }
                        }
                    }
                },
            ) { Text(if (estimating) "Estimating…" else "Estimate") }
        }
        if (!daysOk) {
            Text("Enter a whole number of days from 1 to 365.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        estimate?.let { e ->
            val text = buildList {
                if (e.chats > 0) add("${e.chats} chats")
                if (e.tokens > 0) add("${e.tokens} tokens")
                if (e.chunks > 0) add("${e.chunks} chunks")
                if (e.dailyTokens > 0) add("budget ${e.dailyTokens}/day")
                e.daysNeeded?.let { add("about $it days") }
                if (e.unreadable.isNotEmpty()) add("unreadable: " + e.unreadable.joinToString(", "))
            }.joinToString(" · ")
            Text(
                "Estimate: " + text.ifBlank { "nothing to read" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            when (bf.state) {
                "reading" -> {
                    TextButton(enabled = !busy, onClick = { vm.pulseBackfill("stop") }) { Text("Pause") }
                    TextButton(enabled = !busy, onClick = { vm.pulseBackfill("cancel") }) { Text("Cancel") }
                }
                "paused" -> {
                    TextButton(
                        enabled = daysOk && !busy,
                        onClick = { days?.let { vm.pulseBackfill("start", it) } },
                    ) { Text("Carry on") }
                    TextButton(enabled = !busy, onClick = { vm.pulseBackfill("cancel") }) { Text("Cancel") }
                }
                else -> {
                    TextButton(
                        enabled = daysOk && !busy,
                        onClick = { days?.let { vm.pulseBackfill("start", it) } },
                    ) { Text("Start") }
                }
            }
        }
    }
}

@Composable
private fun PulseTextRow(label: String, value: String, error: Boolean = false) {
    if (value.isBlank()) return
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}
