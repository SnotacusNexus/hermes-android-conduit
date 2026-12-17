package app.hermesconduit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.GroupEvent
import app.hermesconduit.model.GroupMember
import app.hermesconduit.model.GroupPendingApproval
import app.hermesconduit.model.GroupRoom
import app.hermesconduit.model.RoomApproval
import app.hermesconduit.model.RoomChoices
import app.hermesconduit.model.RoomCopy
import app.hermesconduit.model.RoomDraft
import app.hermesconduit.model.RoomInvite
import app.hermesconduit.model.continuableRoomPauses
import app.hermesconduit.model.roomSpeakerLabel

// ------------------------------------------------------------------ helpers

private fun roomFmtTime(ts: Double?): String {
    if (ts == null || ts <= 0.0) return ""
    val ms = (ts * 1000).toLong()
    val now = System.currentTimeMillis()
    return if (kotlin.math.abs(now - ms) < 24L * 60 * 60 * 1000) {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
    } else {
        java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
    }
}

private fun roomInitials(label: String): String {
    val parts = label.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
    }
}

@Composable
private fun MemberAvatar(label: String, size: Dp = 28.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(botColor("", label)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            roomInitials(label),
            color = androidx.compose.ui.graphics.Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun RoomBanner(text: String, isError: Boolean = false, onDismiss: (() -> Unit)? = null) {
    Surface(
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp)) {
            Text(
                text,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            if (onDismiss != null) TextButton(onClick = onDismiss) { Text("✕") }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

private fun roomTypeLabel(room: GroupRoom): String = if (room.isLinked) "Linked" else "Own bots"

private fun inviteStatusLabel(invite: RoomInvite): String = when (invite.status) {
    "waiting" -> "Waiting for your answer"
    "joined" -> "Joined"
    "started" -> "Started"
    "declined" -> "Declined"
    "cancelled" -> "Cancelled"
    "left" -> "Left"
    "ended" -> "Ended"
    "lapsed" -> "Lapsed"
    else -> invite.status.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

private fun draftStatusLabel(d: RoomDraft): String {
    val base = when (d.status) {
        "waiting" -> "Waiting for people"
        "starting" -> "Starting…"
        "started" -> "Started"
        "ended" -> "Ended"
        else -> d.status.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
    val reason = d.reason?.replace('_', ' ')?.takeIf { it.isNotBlank() }
    return if (reason != null) "$base (${reason})" else base
}

private fun copyStatusLabel(c: RoomCopy): String = when {
    c.status == "started" -> if (c.working) "Working…" else "Active"
    c.status == "left" -> "You left"
    c.status == "ended" -> "Ended" + (c.reason?.let { " (" + it + ")" } ?: "")
    else -> c.status.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

// ------------------------------------------------------------------ list screen

/**
 * Rooms list (docs/CONTRACT_ROOMS.md §3, §12-§15, §19b): approvals first, then invites /
 * drafts / copies (conduit_push REST, capability-gated), then hosted rooms (`groups.list`).
 * Empty state is a clean centered message; never crashes on partial/missing plugin data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoomsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val caps = state.capabilities
    val hostedRooms = state.rooms.groupRooms.filter { !it.isDisbanded }
    val roomIds = hostedRooms.map { it.roomId }.toSet()
    val drafts = state.rooms.roomDrafts.filter { it.isListed && !(it.status == "started" && it.roomId in roomIds) }
    val invites = state.rooms.roomInvites.filter { inv ->
        !inv.removed && !(inv.status == "started" && inv.roomId in roomIds) &&
            (inv.status == "waiting" || inv.status == "joined" || inv.status == "started" ||
                inv.status == "declined" || inv.status == "cancelled" || inv.status == "left" ||
                inv.status == "ended" || inv.status == "lapsed")
    }
    val approvals = if ("room-approvals" in caps) state.rooms.roomApprovals else emptyList()
    val copies = if ("room-copies" in caps) state.rooms.roomCopies else emptyList()
    val isEmpty = approvals.isEmpty() && invites.isEmpty() && drafts.isEmpty() &&
        copies.isEmpty() && hostedRooms.isEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rooms") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeRooms() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refreshRooms() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.rooms.roomNotice?.let { msg -> RoomBanner(msg, false) { vm.clearRoomNotice() } }
            state.rooms.roomsError?.let { msg -> RoomBanner(msg, true) { vm.clearRoomNotice() } }

            when {
                state.rooms.roomsLoading && isEmpty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                isEmpty && state.rooms.roomsError == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Text("No rooms yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Group chats your Hermes hosts or follows show up here, along with invitations and approvals.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    if (approvals.isNotEmpty()) {
                        item(key = "h-approvals") { SectionHeader("Approvals needed") }
                        items(approvals, key = { "appr-${it.runId}-${it.requestId}" }) { a ->
                            RoomApprovalCard(a) { choice -> vm.approveRoomElsewhere(a, choice) }
                        }
                    }
                    if (invites.isNotEmpty()) {
                        item(key = "h-invites") { SectionHeader("Invitations") }
                        items(invites, key = { "inv-${it.key}" }) { inv ->
                            InviteCard(
                                inv,
                                canDecline = ("room-invites" in caps) && inv.status == "waiting",
                                canRemove = ("room-invites-remove" in caps) && inv.isFinished,
                                busy = state.rooms.openRoomBusy,
                                onDecline = { vm.declineInvite(inv) },
                                onRemove = { vm.removeInvite(inv) },
                            )
                        }
                    }
                    if (drafts.isNotEmpty()) {
                        item(key = "h-drafts") { SectionHeader("Drafts") }
                        items(drafts, key = { "draft-${it.roomId}" }) { d -> DraftCard(d) }
                    }
                    if (copies.isNotEmpty()) {
                        item(key = "h-copies") { SectionHeader("Rooms hosted elsewhere") }
                        items(copies, key = { "copy-${it.roomId}" }) { c ->
                            CopyRow(c) { vm.openCopyRoom(c) }
                        }
                    }
                    if (hostedRooms.isNotEmpty()) {
                        item(key = "h-hosted") { SectionHeader("Rooms") }
                        items(hostedRooms, key = { "room-${it.roomId}" }) { r ->
                            HostedRoomRow(r, state.rooms.roomPreviews[r.roomId]) { vm.openRoom(r) }
                        }
                    }
                    item(key = "bottom") { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun HostedRoomRow(room: GroupRoom, preview: String?, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MemberAvatar(room.displayName, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        room.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val members = room.members.joinToString(", ") { it.label }.ifBlank { "No members" }
                    Text(
                        members,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        roomTypeLabel(room),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val t = roomFmtTime(if (room.updatedAt > 0) room.updatedAt else room.createdAt)
                    if (t.isNotBlank()) {
                        Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (!preview.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CopyRow(copy: RoomCopy, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MemberAvatar(copy.displayName, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(copy.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(
                        (if (copy.from.isNotBlank()) "Hosted by " + copy.from else "Hosted elsewhere") +
                            " · " + copyStatusLabel(copy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (copy.members.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    copy.members.joinToString(", ") { m ->
                        if (m.owner != null) "${m.label} (${m.owner})" else m.label
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun InviteCard(
    inv: RoomInvite,
    canDecline: Boolean,
    canRemove: Boolean,
    busy: Boolean,
    onDecline: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(inv.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                (if (inv.from.isNotBlank()) "From " + inv.from + " · " else "") + inviteStatusLabel(inv),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (inv.agents.isNotEmpty()) {
                Text("Agents: " + inv.agents.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            }
            if (inv.people.isNotEmpty()) {
                Text("People: " + inv.people.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            }
            if (inv.joined.isNotEmpty()) {
                Text("Joined: " + inv.joined.joinToString(", ") { it.label }, style = MaterialTheme.typography.bodySmall)
            }
            if (inv.slots > 0) {
                Text("Places for your bots: ${inv.slots}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val exp = roomFmtTime(inv.expiresAt)
            if (exp.isNotBlank() && inv.status == "waiting") {
                Text("Expires $exp", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canDecline || canRemove) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canDecline) {
                        OutlinedButton(onClick = onDecline, enabled = !busy) { Text("Decline") }
                    }
                    if (canRemove) {
                        OutlinedButton(onClick = onRemove, enabled = !busy) { Text("Remove") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftCard(d: RoomDraft) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(d.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(draftStatusLabel(d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (d.agents.isNotEmpty()) {
                Text("Your bots: " + d.agents.joinToString(", ") { it.label }, style = MaterialTheme.typography.bodySmall)
            }
            if (d.people.isNotEmpty()) {
                Text(
                    "People: " + d.people.joinToString(", ") { p -> "${p.label} (${p.status})" },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun RoomApprovalCard(a: RoomApproval, onChoice: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "APPROVAL NEEDED",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary,
            )
            Text(
                a.roomLabel + " · " + a.agent.label + (if (a.from != null) " (hosted by " + a.from + ")" else ""),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (a.description.isNotBlank()) {
                Text(a.description, style = MaterialTheme.typography.bodySmall)
            }
            if (a.command.isNotBlank()) {
                Text(
                    a.command,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ("once" in a.choices) Button(onClick = { onChoice("once") }) { Text("Allow once") }
                if ("deny" in a.choices) OutlinedButton(onClick = { onChoice("deny") }) { Text("Deny") }
            }
        }
    }
}

// ------------------------------------------------------------------ room chat screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoomChatScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val room = state.rooms.openRoom
    val copy = state.rooms.openRoomCopy
    val isCopy = state.rooms.openRoomKind == "copy"
    val caps = state.rooms.groupCapabilities
    val pluginCaps = state.capabilities
    val title = when {
        isCopy -> copy?.displayName ?: state.rooms.openRoomId ?: "Room"
        else -> room?.displayName ?: state.rooms.openRoomId ?: "Room"
    }
    val members: List<GroupMember> = room?.members ?: emptyList()
    val driver = state.rooms.openRoomDriver
    val canStop = !isCopy && caps?.has("groups.stop") == true && driver?.isActive == true
    val canDisband = !isCopy && caps?.has("groups.disband") == true
    val canLeave = isCopy && copy != null && !copy.isOver && "room-leave" in pluginCaps
    val canApprove = !isCopy && caps?.has("groups.approve") == true
    val canContinueCap = !isCopy && caps?.has("groups.continue") == true &&
        (driver?.maxContinues ?: 0) > 0
    val pauses = if (canContinueCap) {
        continuableRoomPauses(state.rooms.openRoomEvents, driver?.maxContinues)
    } else emptyMap()
    val pendingHosted = if (canApprove) driver?.pendingApprovals ?: emptyList() else emptyList()
    val pendingPlugin = if ("room-approvals" in pluginCaps) {
        state.rooms.roomApprovals.filter { it.roomId == state.rooms.openRoomId }
    } else emptyList()
    val canPost = !isCopy && !state.rooms.openRoomLoading && state.rooms.openRoomError == null
    val listState = rememberLazyListState()
    var draft by remember(state.rooms.openRoomId) { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var membersOpen by remember { mutableStateOf(false) }
    var confirmDisband by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }

    if (confirmDisband) {
        AlertDialog(
            onDismissRequest = { confirmDisband = false },
            title = { Text("Delete group chat?") },
            text = { Text("“$title” will be disbanded for everyone. Its work stops and members are cut off. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDisband = false; vm.disbandRoom() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDisband = false }) { Text("Cancel") } },
        )
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave this room?") },
            text = { Text("Your agents leave “" + title + "”. The host stops routing the room to them; their hidden chats stay until deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    copy?.let { vm.leaveRoomCopy(it) }
                }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
        )
    }
    if (settingsOpen) {
        RoomSettingsDialog(state, vm) { settingsOpen = false }
    }
    if (membersOpen) {
        RoomMembersDialog(state) { membersOpen = false }
    }

    LaunchedEffect(state.rooms.openRoomId, state.rooms.openRoomEvents.size) {
        if (state.rooms.openRoomEvents.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(state.rooms.openRoomEvents.size - 1) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = when {
                            state.rooms.openRoomLoading -> "Loading…"
                            isCopy -> (if (copy?.from?.isNotBlank() == true) "Hosted by " + copy.from else "Hosted elsewhere") +
                                " · " + (copy?.let { copyStatusLabel(it) } ?: "")
                            driver?.blocked == true -> "Needs you"
                            driver?.isActive == true -> "Working…"
                            else -> when {
                                members.isNotEmpty() -> "${members.size} members"
                                room != null -> roomTypeLabel(room)
                                else -> ""
                            }
                        }
                        Text(
                            sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.closeRoom() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (canStop && !state.rooms.openRoomBusy) {
                        TextButton(onClick = { vm.stopRoom() }) { Text("Stop") }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Room menu")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Group info") },
                                onClick = { menu = false; membersOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Group settings") },
                                onClick = { menu = false; settingsOpen = true },
                            )
                            if (canStop) {
                                DropdownMenuItem(
                                    text = { Text("Stop work") },
                                    onClick = { menu = false; vm.stopRoom() },
                                )
                            }
                            if (canDisband) {
                                DropdownMenuItem(
                                    text = { Text("Delete group chat…") },
                                    onClick = { menu = false; confirmDisband = true },
                                )
                            }
                            if (canLeave) {
                                DropdownMenuItem(
                                    text = { Text("Leave room…") },
                                    onClick = { menu = false; confirmLeave = true },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(8.dp),
            ) {
                state.rooms.openRoomNotice?.let { RoomBanner(it, false) { vm.clearOpenRoomError() } }
                state.rooms.openRoomError?.let { RoomBanner(it, true) { vm.clearOpenRoomError() } }
                if (!isCopy && driver?.isActive == true && canStop) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Members are working…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (!state.rooms.openRoomBusy) {
                            OutlinedButton(onClick = { vm.stopRoom() }) { Text("Stop") }
                        }
                    }
                }
                state.rooms.roomPendingSend?.let { p ->
                    Surface(
                        color = if (p.error != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    ) {
                        Column(Modifier.padding(8.dp)) {
                            Text(
                                if (p.sending) "Sending “${p.text.take(80)}”…"
                                else "Couldn't send “${p.text.take(80)}”: ${p.error}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (!p.sending) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { vm.retryRoomSend() }) { Text("Retry") }
                                    TextButton(onClick = { vm.discardRoomSend() }) { Text("Discard") }
                                }
                            }
                        }
                    }
                }
                if (isCopy) {
                    Text(
                        when {
                            copy == null -> "Read-only room."
                            copy.isOver -> "This room is over."
                            else -> "Read-only copy — posting to rooms hosted elsewhere isn't supported in this build."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(6.dp),
                    )
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Message the room") },
                            maxLines = 4,
                            enabled = canPost && !state.rooms.roomSendBusy,
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val text = draft
                                draft = ""
                                vm.sendRoomMessage(text)
                            },
                            enabled = canPost && draft.isNotBlank() && !state.rooms.roomSendBusy,
                        ) {
                            if (state.rooms.roomSendBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text("Send")
                            }
                        }
                    }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (state.rooms.openRoomLoading && state.rooms.openRoomEvents.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            val codeBg = MaterialTheme.colorScheme.surface
            val linkColor = MaterialTheme.colorScheme.primary
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                if (state.rooms.openRoomEvents.isEmpty() && pendingHosted.isEmpty() && pendingPlugin.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("No messages yet", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (isCopy) "The room's messages will appear here."
                                else "Send a message to start the room.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(state.rooms.openRoomEvents, key = { "ev-${it.seq}" }) { ev ->
                    if (ev.isMessage) {
                        RoomMessageBubble(ev, members, codeBg, linkColor)
                    } else {
                        val caption = roomEventCaption(ev, members)
                        val discussion = pauses[ev.eventId]
                        if (caption != null || discussion != null) {
                            RoomEventLine(
                                caption = caption ?: "",
                                time = roomFmtTime(ev.createdAt),
                                continueEnabled = discussion != null && !state.rooms.openRoomBusy,
                                onContinue = { discussion?.let { vm.continueRoomDiscussion(it) } },
                            )
                        }
                    }
                }
                if (pendingHosted.isNotEmpty()) {
                    item(key = "h-pending") { SectionHeader("Approvals needed") }
                    items(pendingHosted, key = { "pa-${it.memberId}-${it.requestId}" }) { p ->
                        PendingApprovalCard(
                            p,
                            memberLabel = members.firstOrNull {
                                it.memberId == p.memberId || it.identityKey == p.memberId || it.profile == p.memberId
                            }?.label ?: p.memberId,
                            enabled = !state.rooms.openRoomBusy,
                            onChoice = { choice -> vm.approveRoomPending(p, choice) },
                        )
                    }
                }
                if (pendingPlugin.isNotEmpty()) {
                    item(key = "h-pending-plugin") { SectionHeader("Approvals needed") }
                    items(pendingPlugin, key = { "ppa-${it.runId}-${it.requestId}" }) { a ->
                        RoomApprovalCard(a) { choice -> vm.approveRoomElsewhere(a, choice) }
                    }
                }
                item(key = "bottom") { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

@Composable
private fun RoomMessageBubble(
    ev: GroupEvent,
    members: List<GroupMember>,
    codeBg: androidx.compose.ui.graphics.Color,
    linkColor: androidx.compose.ui.graphics.Color,
) {
    val mine = ev.isUserMessage
    val sender = roomSpeakerLabel(ev, members)
    val time = roomFmtTime(ev.createdAt)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!mine) {
                MemberAvatar(sender, 20.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                sender + if (time.isNotBlank()) " · " + time else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(2.dp))
        Surface(
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                val text = ev.text
                if (text.isNotBlank()) {
                    Text(
                        renderMarkdown(text, codeBg, linkColor),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val attachments = ev.payload["attachments"] as? kotlinx.serialization.json.JsonArray
                if (attachments != null && attachments.isNotEmpty()) {
                    for (el in attachments) {
                        val o = el as? kotlinx.serialization.json.JsonObject ?: continue
                        val name = o["name"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                            ?: "attachment"
                        Text(
                            "📎 " + name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (text.isBlank() && (attachments == null || attachments.isEmpty())) {
                    Text("(empty message)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Caption for non-message room events; null hides purely internal routing/turn bookkeeping. */
private fun roomEventCaption(ev: GroupEvent, members: List<GroupMember>): String? {
    fun memberName(): String? {
        val id = ev.payload.strRoom("member_id") ?: ev.actor.id
        return members.firstOrNull {
            it.memberId == id || it.identityKey == id || it.profile == id || it.handle == id
        }?.label ?: ev.actor.displayName ?: ev.actor.profile ?: id.takeIf { it.isNotBlank() }
    }
    return when (ev.kind) {
        "room.context_set" -> "Room settings updated"
        "room.members_changed" -> "Members changed"
        "room.continued" -> "Discussion continued"
        "room.stop_requested" -> "Stop requested"
        "room.disbanded" -> "Room disbanded"
        "room.activity" -> when (ev.payload.strRoom("status")) {
            "working" -> "Members are working…"
            "settled" -> "Discussion finished"
            "bounded" -> "Discussion paused at the round limit"
            null -> null
            else -> "Room activity: " + ev.payload.strRoom("status")
        }
        "turn.started" -> memberName()?.let { "$it is thinking…" }
        "turn.settled", "room.routed", "room.assignment" -> null
        else -> ev.kind.replace('.', ' ').replace('_', ' ')
    }
}

private fun kotlinx.serialization.json.JsonObject.strRoom(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content

@Composable
private fun RoomEventLine(
    caption: String,
    time: String,
    continueEnabled: Boolean,
    onContinue: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (caption.isNotBlank()) {
            Text(
                caption + if (time.isNotBlank()) " · " + time else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (continueEnabled) {
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = onContinue) { Text("Continue") }
        }
    }
}

@Composable
private fun PendingApprovalCard(
    p: GroupPendingApproval,
    memberLabel: String,
    enabled: Boolean,
    onChoice: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "APPROVAL NEEDED",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary,
            )
            Text(memberLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (p.description.isNotBlank()) {
                Text(p.description, style = MaterialTheme.typography.bodySmall)
            }
            if (p.command.isNotBlank()) {
                Text(
                    p.command,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ("once" in p.choices) {
                    Button(onClick = { onChoice("once") }, enabled = enabled) { Text("Allow once") }
                }
                if ("deny" in p.choices) {
                    OutlinedButton(onClick = { onChoice("deny") }, enabled = enabled) { Text("Deny") }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ dialogs

@Composable
private fun RoomSettingsDialog(state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    val room = state.rooms.openRoom
    val ctx = state.rooms.openRoomContext
    val caps = state.rooms.groupCapabilities
    val routingModes = state.rooms.openRoomDriver?.routingModes
    val canEdit = room != null && caps?.has("groups.context") == true && ctx != null
    val members = room?.members ?: emptyList()
    var purpose by remember(ctx) { mutableStateOf(ctx?.purpose ?: "") }
    var notes by remember(ctx) { mutableStateOf(ctx?.notes ?: "") }
    var routing by remember(ctx) {
        mutableStateOf(ctx?.routing?.takeIf { it == "everyone" || it == "lead" || it == "auto" })
    }
    var lead by remember(ctx) { mutableStateOf(ctx?.leadMemberId ?: "") }
    val choices: RoomChoices? = state.rooms.openRoomChoices?.choices
    val choicesSaved = state.rooms.openRoomChoices?.saved ?: false

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Group settings") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (canEdit) {
                    OutlinedTextField(
                        value = purpose,
                        onValueChange = { if (it.length <= 500) purpose = it.replace('\n', ' ') },
                        label = { Text("Purpose") },
                        placeholder = { Text("What is this room for?") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { if (it.length <= 4096) notes = it },
                        label = { Text("Notes") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 5,
                    )
                    if (routingModes != null && routingModes.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Who answers", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (mode in routingModes) {
                                val label = when (mode) {
                                    "everyone" -> "Everyone"
                                    "lead" -> "Lead"
                                    "auto" -> "Auto"
                                    else -> mode
                                }
                                if (routing == mode) {
                                    Button(onClick = { routing = mode }) { Text(label) }
                                } else {
                                    OutlinedButton(onClick = { routing = mode }) { Text(label) }
                                }
                            }
                        }
                        if (routing == "lead" && members.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("Lead member", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Column {
                                for (m in members) {
                                    val id = m.memberId ?: m.identityKey
                                    if (id.isNotBlank()) {
                                        val selected = lead == id
                                        TextButton(onClick = { lead = id }) {
                                            Text((if (selected) "✓ " else "  ") + m.label)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        if (room == null) "Settings aren't available for this room."
                        else "Purpose and notes are read-only on this host.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Purpose", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text(ctx?.purpose?.takeIf { it.isNotBlank() } ?: "—", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Text("Notes", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text(ctx?.notes?.takeIf { it.isNotBlank() } ?: "—", style = MaterialTheme.typography.bodyMedium)
                    ctx?.routing?.let { r ->
                        Spacer(Modifier.height(8.dp))
                        Text("Who answers", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(r, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (choices != null) {
                    Spacer(Modifier.height(12.dp))
                    Divider()
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Your agents here (rules)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (!choicesSaved) {
                        Text(
                            "Using this agent's defaults for the room",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Tools: " + choices.toolsLine, style = MaterialTheme.typography.bodySmall)
                    Text("Sharing: " + choices.shareLine, style = MaterialTheme.typography.bodySmall)
                    Text("Conversation: " + choices.takesPartLine, style = MaterialTheme.typography.bodySmall)
                    Text("Daily limit: ${choices.dailyLimit}", style = MaterialTheme.typography.bodySmall)
                    choices.runWork?.let { Text("Run work: " + if (it) "on" else "off", style = MaterialTheme.typography.bodySmall) }
                    if (choices.note.isNotBlank()) {
                        Text("Note: " + choices.note, style = MaterialTheme.typography.bodySmall)
                    }
                }
                room?.let { r ->
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Room id: ${r.roomId}" + (if (r.revision > 0) " · revision ${r.revision}" else ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (canEdit) {
                TextButton(
                    onClick = {
                        vm.saveRoomContext(purpose, notes, routing, lead.ifBlank { null })
                        onClose()
                    },
                    enabled = !state.rooms.openRoomBusy,
                ) { Text("Save") }
            } else {
                TextButton(onClick = onClose) { Text("Close") }
            }
        },
        dismissButton = {
            if (canEdit) TextButton(onClick = onClose) { Text("Cancel") }
        },
    )
}

@Composable
private fun RoomMembersDialog(state: ConduitUiState, onClose: () -> Unit) {
    val room = state.rooms.openRoom
    val copy = state.rooms.openRoomCopy
    val people = state.rooms.openRoomPeople
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Group info") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                val roomMembers = room?.members ?: emptyList()
                if (roomMembers.isNotEmpty()) {
                    Text("Members", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    for (m in roomMembers) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                            MemberAvatar(m.label, 28.dp)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.label, style = MaterialTheme.typography.bodyMedium)
                                val detail = listOfNotNull(
                                    m.profile?.let { "profile $it" },
                                    m.handle?.let { "@$it" },
                                    if (m.isPeer) "other Hermes" else null,
                                ).joinToString(" · ")
                                if (detail.isNotBlank()) {
                                    Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if (copy != null && copy.members.isNotEmpty()) {
                    Text("Members", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    for (m in copy.members) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                            MemberAvatar(m.label, 28.dp)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.label + if (m.owner != null) " — " + m.owner else "", style = MaterialTheme.typography.bodyMedium)
                                if (copy.out[m.memberId] != null) {
                                    Text("Out: " + copy.out[m.memberId], style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (copy.from.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("Hosted by " + copy.from, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (people != null) {
                    Spacer(Modifier.height(8.dp))
                    Text("People", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    if (people.home != null) {
                        Text("Hosted by " + people.home, style = MaterialTheme.typography.bodySmall)
                    }
                    if (people.you != null) {
                        Text("You are " + people.you + " here", style = MaterialTheme.typography.bodySmall)
                    }
                    if (people.ownHermes) {
                        Text("Every Hermes here is yours", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    for (p in people.members) {
                        val owner = p.owner?.let { " — $it" } ?: ""
                        Text(
                            "• ${p.label}$owner" + if (p.status != "in") " (${p.status.replace('_', ' ')})" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    for (name in people.justMe) {
                        Text("• $name (just me)", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (people == null && roomMembers.isEmpty() && (copy == null || copy.members.isEmpty())) {
                    Text("No member details available.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RoomApprovalStateNote(state)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun RoomApprovalStateNote(state: ConduitUiState) {
    val room = state.rooms.openRoom ?: return
    val driver = state.rooms.openRoomDriver ?: return
    if (driver.isActive || driver.blocked) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Driver: " + listOfNotNull(
                if (driver.running) "running" else null,
                if (driver.working) "working" else null,
                if (driver.blocked) "blocked" else null,
            ).joinToString(", "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val routes = driver.peerRoutes
    if (routes.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text("Routes", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        for (r in routes) {
            val label = room.members.firstOrNull { it.memberId == r.memberId || it.identityKey == r.memberId }?.label ?: r.memberId
            val status = when (r.status) {
                "ready" -> "ready"
                "needs_reauthorization" -> "needs reauthorization"
                "unavailable" -> "unreachable"
                else -> r.status
            }
            Text("• $label — $status", style = MaterialTheme.typography.bodySmall)
        }
    }
}
