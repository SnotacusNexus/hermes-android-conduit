package app.hermesconduit.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.LocalLiveLine
import app.hermesconduit.model.cardsAvailable

/**
 * Local Live call screen (docs/CONTRACT_VOICE.md §3.5/§7): a live voice call through the user's
 * own speech server, relayed by the conduit_push plugin's `/local-live/socket`. The phone captures
 * 24 kHz PCM16 from the mic, plays the server's 24 kHz deltas, shows the live transcript, and runs
 * each `conduit.turn` the plugin asks for in a Hermes chat, streaming the reply back.
 *
 * Also surfaces the host status bits: greeting-on-ready (sent back as the readiness reply),
 * `answers_alone` / `drive_turns` / `own_model`, the agent-mode toggle (`conduit.agent`), and
 * `conduit_show` card boards produced during the call (rendered with [RichBoardView]).
 *
 * Gated on the `local-live` capability + `/local-live/status`; the call button asks for
 * RECORD_AUDIO at runtime.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalLiveScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val context = LocalContext.current
    val ll = state.localLive
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startLocalLive()
        else vm.reportLocalLiveError("Microphone permission is needed for a Local Live call.")
    }
    val startCall: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) vm.startLocalLive() else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val capable = "local-live" in state.capabilities
    val active = ll.connected || ll.starting
    val listState = rememberLazyListState()
    LaunchedEffect(ll.transcript.size, ll.partial) {
        val count = ll.transcript.size + if (ll.partial.isNotBlank()) 1 else 0
        if (count > 0) listState.scrollToItem(count - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Local Live") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeLocalLive() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!active) {
                        IconButton(onClick = { vm.refreshLocalLiveStatus() }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh status")
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            ll.error?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                ) {
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            if (!capable) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        ll.reason.ifBlank {
                            "Update the Conduit plugin on your Hermes host to use Local Live."
                        },
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                return@Column
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                !ll.connected && !ll.starting -> "Local Live calling"
                                ll.starting -> "Connecting…"
                                !ll.ready -> "Setting up the speech server…"
                                ll.speaking -> "Speaking"
                                ll.muted -> "Muted"
                                else -> "Listening"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (ll.starting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }
                    if (!ll.statusLoaded) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Checking Local Live status…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (!ll.available) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            ll.reason.ifBlank { "Local Live is not available on this Hermes server." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { vm.refreshLocalLiveStatus() }) { Text("Check again") }
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Speech server: " + ll.serverUrl.ifBlank { "configured" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            when {
                                ll.ownModel -> "Speech server's own model answers agent calls (own_model on)"
                                ll.driveTurns -> "Hermes runs the turns (drive_turns on)"
                                else -> "Speech server answers directly"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (ll.answersAlone) {
                            Text(
                                "Server answered by itself — Hermes turns are off for this call (answers_alone).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (ll.frontModelAvailable) {
                            Text(
                                "Fast front model: " + ll.frontModelName.ifBlank { "configured" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (ll.frontModelConfigured) {
                            Text(
                                "Fast front model is configured but not available.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (ll.inCall && !ll.connected) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Another Local Live call is already open on this Hermes profile.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Agent mode", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (ll.frontModelAvailable || ll.ownModel)
                                    "Send conduit.agent before session.update: the fast front model answers and hands work to Hermes."
                                else
                                    "Needs voice.local_live.front_model or voice.speech_server.own_model on the host.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = ll.agentMode,
                            enabled = !active && (ll.frontModelAvailable || ll.ownModel),
                            onCheckedChange = { vm.setLocalLiveAgentMode(it) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (!active) {
                Button(
                    onClick = startCall,
                    enabled = ll.available && ll.statusLoaded && !ll.starting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Start Local Live call")
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.toggleLocalLiveMute() },
                        enabled = ll.ready,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (ll.muted) "Unmute" else "Mute")
                    }
                    OutlinedButton(
                        onClick = { vm.interruptLocalLive() },
                        enabled = ll.ready,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Stop reply")
                    }
                    Button(
                        onClick = { vm.stopLocalLive() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("End call")
                    }
                }
            }

            if (ll.cards.isNotEmpty() && cardsAvailable(state.capabilities)) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Cards on this call",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(max = 240.dp),
                ) {
                    Column(
                        Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ll.cards.forEach { card ->
                            RichBoardView(
                                board = card.board,
                                messageKey = card.key,
                                latestLiveRows = emptyMap(),
                                capabilities = state.capabilities,
                                checklistTicks = state.checklistTicks,
                                diffCache = state.diffCache,
                                reviewRounds = state.reviewRounds,
                                imgData = state.imgData,
                                onLoadImage = { url -> vm.loadCardImage(url) },
                                onOpenHtml = { _, _ -> },
                                onTap = { cardData, action, values -> vm.tapCard(cardData, action, values) },
                                onSend = { text -> vm.sendPrompt(text) },
                                onChecklist = { cardData, key, item, ticked -> vm.toggleChecklist(cardData, key, item, ticked) },
                                onReviewSubmit = { cardData, marks, note, onDone -> vm.sendReviewMarks(cardData, marks, note, onDone) },
                                onLoadDiff = { id -> vm.loadDiff(id) },
                                onLoadReview = { id, round -> vm.loadReviewRound(id, round) },
                                onRefreshReview = { id, round -> vm.refreshReviewRound(id, round) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Transcript",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (active) {
                    Text(
                        if (ll.muted) "mic muted" else "mic live · 24 kHz PCM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp),
            ) {
                if (ll.transcript.isEmpty() && ll.partial.isBlank()) {
                    Text(
                        when {
                            active && ll.ready -> "Say something — your speech server is listening."
                            active -> "Connecting to your speech server…"
                            else -> "Start a call to talk with Hermes through your speech server. Each turn runs in your Hermes chat."
                        },
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(ll.transcript) { _, line -> TranscriptLine(line) }
                        if (ll.partial.isNotBlank()) {
                            item {
                                TranscriptLine(LocalLiveLine("user", ll.partial, streaming = true))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptLine(line: LocalLiveLine) {
    Column {
        Text(
            if (line.role == "user") "You" else "Hermes",
            style = MaterialTheme.typography.labelSmall,
            color = if (line.role == "user") MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.tertiary,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            line.text + (if (line.streaming) "…" else ""),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
