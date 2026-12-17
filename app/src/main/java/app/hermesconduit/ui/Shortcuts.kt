package app.hermesconduit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * One-shot UI signals from MainActivity's hardware-keyboard shortcut handler (dispatchKeyEvent)
 * into Compose screens. Flags are reset to false by the screen that consumes them.
 */
object ShortcutBus {
    /** Ctrl+K — focus the chats search field (on phones the chat is closed first). */
    var searchFocusPending by mutableStateOf(false)

    /** Ctrl+F — open the in-chat message search field. */
    var chatSearchPending by mutableStateOf(false)
}

val KEYBOARD_SHORTCUTS: List<Pair<String, String>> = listOf(
    "Ctrl+N" to "New chat",
    "Ctrl+K" to "Search chats",
    "Ctrl+F" to "Search messages in the open chat",
    "Ctrl+W / Ctrl+B / Esc" to "Back out: close chat or overflow screen to the chats list",
    "Ctrl+R" to "Refresh the chats list",
)

@Composable
fun ShortcutsDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Keyboard shortcuts") },
        text = {
            Column {
                Text(
                    "With a hardware keyboard (tablet, foldable, Chromebook):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                for ((keys, label) in KEYBOARD_SHORTCUTS) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(
                            keys,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
