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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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

/**
 * Local Live call screen (docs/CONTRACT_VOICE.md §3.5/§7): a live voice call through the user's
 * own speech server, relayed by the conduit_push plugin's `/local-live/socket`. The phone captures
 * 24 kHz PCM16 from the mic, plays the server's 24 kHz deltas, shows the live transcript, and runs
 * each `conduit.turn` the plugin asks for in a Hermes chat, streaming the reply back.
 *
 * Gated on the `local-live` capability + `/local-live/status`; the call button asks for
 * RECORD_AUDIO at runtime.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalLiveScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val context = LocalContext.current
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
    val active = state.localLiveConnected || state.localLiveStarting
    val listState = rememberLazyListState()
    LaunchedEffect(state.localLiveTranscript.size, state.localLivePartial) {
        val count = state.localLiveTranscript.size + if (state.localLivePartial.isNotBlank()) 1 else 0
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
            state.localLiveError?.let { err ->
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
                        state.localLiveReason.ifBlank {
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
                                !state.localLiveConnected && !state.localLiveStarting -> "Local Live calling"
                                state.localLiveStarting -> "Connecting…"
                                !state.localLiveReady -> "Setting up the speech server…"
                                state.localLiveSpeaking -> "Speaking"
                                state.localLiveMuted -> "Muted"
                                else -> "Listening"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.localLiveStarting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }
                    if (!state.localLiveStatusLoaded) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Checking Local Live status…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (!state.localLiveAvailable) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            state.localLiveReason.ifBlank { "Local Live is not available on this Hermes server." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { vm.refreshLocalLiveStatus() }) { Text("Check again") }
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Speech server: " + state.localLiveServerUrl.ifBlank { "configured" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            if (state.localLiveDriveTurns)
                                "Hermes runs the turns (drive_turns on)"
                            else "Speech server answers directly",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.localLiveInCall && !state.localLiveConnected) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Another Local Live call is already open on this Hermes profile.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (!active) {
                Button(
                    onClick = startCall,
                    enabled = state.localLiveAvailable && state.localLiveStatusLoaded && !state.localLiveStarting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Start Local Live call")
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.toggleLocalLiveMute() },
                        enabled = state.localLiveReady,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (state.localLiveMuted) "Unmute" else "Mute")
                    }
                    OutlinedButton(
                        onClick = { vm.interruptLocalLive() },
                        enabled = state.localLiveReady,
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
                        if (state.localLiveMuted) "mic muted" else "mic live · 24 kHz PCM",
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
                if (state.localLiveTranscript.isEmpty() && state.localLivePartial.isBlank()) {
                    Text(
                        when {
                            active && state.localLiveReady -> "Say something — your speech server is listening."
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
                        itemsIndexed(state.localLiveTranscript) { _, line -> TranscriptLine(line) }
                        if (state.localLivePartial.isNotBlank()) {
                            item {
                                TranscriptLine(LocalLiveLine("user", state.localLivePartial, streaming = true))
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
