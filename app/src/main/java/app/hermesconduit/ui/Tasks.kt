package app.hermesconduit.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.ChatKanbanTask
import app.hermesconduit.model.KANBAN_STATUS_ORDER
import app.hermesconduit.model.KanbanBoardMeta
import app.hermesconduit.model.KanbanTask
import app.hermesconduit.model.KanbanTaskDetail
import app.hermesconduit.model.kanbanStatusLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun kanbanFmt(ts: Long?): String {
    if (ts == null || ts <= 0) return ""
    return java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(ts * 1000))
}

private fun chatKanbanFmt(ts: Double?): String {
    if (ts == null || ts <= 0) return ""
    return java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date((ts * 1000).toLong()))
}

private fun kanbanFmtSize(n: Long?): String = when {
    n == null -> ""
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format("%.1f KB", n / 1024.0)
    else -> String.format("%.1f MB", n / (1024.0 * 1024))
}

/** Statuses a human may PATCH directly; "running" is rejected by the server (dispatcher only). */
private val MOVABLE_STATUSES = KANBAN_STATUS_ORDER.filter { it != "running" }

@Composable
private fun KanbanBanner(text: String, isError: Boolean = true, onDismiss: (() -> Unit)? = null) {
    Surface(
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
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

/**
 * Tasks screen (docs/CONTRACT_TASKS_FEEDS.md §2-§5, §6): Hermes' built-in Kanban dashboard
 * plugin under `/api/plugins/kanban/…`. No conduit_push capability gate — reachability is the
 * `/boards` probe; a 404/405/501 renders the unavailable state and the menu entry hides.
 *
 * Board chips + snapshot lanes (8 default lanes from GET /board), add task, task detail
 * (fields / links / child results / comments / runs / attachments), edit title/body/status via
 * PATCH, add comment, delete with confirm, plus the chat's `/sessions/kanban-tasks` line as a
 * "This chat" section. Live updates ride the `/api/plugins/kanban/events` WS (ViewModel); polling
 * (board 8 s, detail 4 s) is the fallback and stretches to 60 s while the stream is healthy.
 *
 * Advanced actions in task detail: reclaim (running), reassign picker (`GET /assignees`),
 * specify (triage), estimate, worker log, attachment upload, plus board admin in the overflow
 * (new / edit / archive board, dispatch nudge).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TasksScreen(state: ConduitUiState, vm: ConduitViewModel) {
    var addOpen by remember { mutableStateOf(false) }
    var boardMenu by remember { mutableStateOf(false) }
    var newBoardOpen by remember { mutableStateOf(false) }
    var editBoardOpen by remember { mutableStateOf(false) }
    var archiveBoardOpen by remember { mutableStateOf(false) }
    var dispatchOpen by remember { mutableStateOf(false) }
    val detailId = state.kanbanTaskDetailId
    val selectedBoard = state.kanbanBoards.firstOrNull { it.slug == state.kanbanBoardSlug }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (detailId != null) "Task" else "Tasks", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (detailId != null) vm.closeKanbanTask() else vm.closeTasks()
                    }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refreshTasks() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    if (detailId == null && state.kanbanAvailable) {
                        IconButton(onClick = { addOpen = true }) {
                            Icon(Icons.Filled.Add, contentDescription = "Add task")
                        }
                        IconButton(onClick = { boardMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Board actions")
                        }
                        DropdownMenu(expanded = boardMenu, onDismissRequest = { boardMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("New board…") },
                                onClick = { boardMenu = false; newBoardOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Edit board…") },
                                enabled = selectedBoard != null && !state.kanbanBusy,
                                onClick = { boardMenu = false; editBoardOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Archive board…") },
                                enabled = selectedBoard != null && !state.kanbanBusy,
                                onClick = { boardMenu = false; archiveBoardOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Dispatch now…") },
                                enabled = !state.kanbanBusy,
                                onClick = { boardMenu = false; dispatchOpen = true },
                            )
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!state.kanbanAvailable) {
                Text(
                    "Kanban isn't available on this host (the dashboard Kanban plugin didn't answer).",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            state.kanbanError?.let { err -> KanbanBanner(err, isError = true) { vm.clearKanbanError() } }
            state.kanbanExtra.notice?.let { n -> KanbanBanner(n, isError = false) { vm.clearKanbanNotice() } }
            if (detailId != null) {
                TaskDetailPane(state, vm)
            } else {
                BoardPane(state, vm)
            }
        }
    }
    if (addOpen) AddTaskDialog(state, vm) { addOpen = false }
    if (newBoardOpen) BoardEditorDialog(state, vm, null) { newBoardOpen = false }
    if (editBoardOpen && selectedBoard != null) {
        BoardEditorDialog(state, vm, selectedBoard) { editBoardOpen = false }
    }
    if (archiveBoardOpen && selectedBoard != null) {
        ArchiveBoardDialog(state, vm, selectedBoard) { archiveBoardOpen = false }
    }
    if (dispatchOpen) DispatchDialog(state, vm) { dispatchOpen = false }
}

@Composable
private fun BoardPane(state: ConduitUiState, vm: ConduitViewModel) {
    val board = state.kanbanBoard
    Column(Modifier.fillMaxSize()) {
        if (state.kanbanBoards.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (b in state.kanbanBoards) {
                    val selected = b.slug == state.kanbanBoardSlug
                    TextButton(onClick = { vm.selectKanbanBoard(b.slug) }) {
                        Text(
                            text = (b.icon?.takeIf { it.isNotBlank() }?.let { "$it " } ?: "") + b.name +
                                if (b.total > 0) " (${b.total})" else "",
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
                if (state.kanbanExtra.live) {
                    Text(
                        "● live",
                        modifier = Modifier.padding(start = 4.dp, end = 8.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor("done"),
                    )
                }
            }
            Divider()
        }
        if (board == null) {
            if (state.kanbanBoardLoading) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            } else {
                Text(
                    "Kanban isn't available on this host, or no board could be read.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }
        val anyTasks = board.columns.any { it.tasks.isNotEmpty() }
        LazyColumn(Modifier.fillMaxSize()) {
            val chatTasks = state.kanbanChatTasks
            if (state.current != null && state.kanbanChatTasksSupported && chatTasks.isNotEmpty()) {
                item(key = "chat-header") {
                    Text(
                        "This chat",
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(chatTasks, key = { "chat-${it.key}" }) { task ->
                    ChatTaskRow(task) { vm.openChatKanbanTask(task) }
                }
                item(key = "chat-divider") { Divider() }
            }
            if (!anyTasks) {
                item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "No tasks on this board.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Tap + in the top bar to add one.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            for (col in board.columns) {
                if (col.tasks.isEmpty()) continue
                item(key = "col-${col.name}") {
                    Text(
                        kanbanStatusLabel(col.name) + "  ·  ${col.tasks.size}",
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(col.tasks, key = { "task-${col.name}-${it.id}" }) { task ->
                    TaskRow(task) { vm.openKanbanTask(task.id) }
                    Divider()
                }
            }
            item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ChatTaskRow(task: ChatKanbanTask, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                task.title.ifBlank { "Untitled task" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (task.isOpen) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
            )
            val sub = buildString {
                append(kanbanStatusLabel(task.status))
                if (task.assignee != null) append(" · ${task.assignee}")
                append(" · ${task.boardName}")
                if (task.isOpen) append(" · open")
            }
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            task.error?.takeIf { it.isNotBlank() }?.let { e ->
                Text(e, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
            }
        }
        Text("Open", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}

private fun statusColor(status: String): androidx.compose.ui.graphics.Color = when (status) {
    "done" -> androidx.compose.ui.graphics.Color(0xFF2E7D32)
    "blocked" -> androidx.compose.ui.graphics.Color(0xFFC62828)
    "running" -> androidx.compose.ui.graphics.Color(0xFF1565C0)
    "review" -> androidx.compose.ui.graphics.Color(0xFF6A1B9A)
    else -> androidx.compose.ui.graphics.Color(0xFF757575)
}

@Composable
private fun TaskRow(task: KanbanTask, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("●", color = statusColor(task.status), style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                task.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (task.status == "done") FontWeight.Normal else FontWeight.Medium,
                maxLines = 2,
            )
            val meta = buildList {
                task.assignee?.let { add(it) }
                if (task.priority != 0) add("priority ${task.priority}")
                task.commentCount?.takeIf { it > 0 }?.let { add("$it comments") }
                task.linkCountsParents?.takeIf { it > 0 }?.let { add("$it parents") }
                task.linkCountsChildren?.takeIf { it > 0 }?.let { add("$it children") }
                if (task.progressTotal != null && task.progressTotal > 0) {
                    add("${task.progressDone ?: 0}/${task.progressTotal} steps")
                }
                task.createdAt?.let { add(kanbanFmt(it)) }
            }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            task.latestSummary?.takeIf { it.isNotBlank() }?.let { s ->
                Text(s, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@Composable
private fun AddTaskDialog(state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!state.kanbanBusy) onClose() },
        title = { Text("Add task") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Body (Markdown, optional)") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 180.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.trim().isNotEmpty() && !state.kanbanBusy,
                onClick = {
                    vm.createKanbanTask(title, body.takeIf { it.isNotBlank() }) { ok -> if (ok) onClose() }
                },
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun TaskDetailPane(state: ConduitUiState, vm: ConduitViewModel) {
    val detail = state.kanbanTaskDetail
    val taskId = state.kanbanTaskDetailId
    if (detail == null || detail.task.id != taskId) {
        if (state.kanbanDetailLoading) {
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
        } else {
            Text(
                "Couldn't load this task.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val task = detail.task
    var editOpen by remember(taskId) { mutableStateOf(false) }
    var deleteOpen by remember(taskId) { mutableStateOf(false) }
    var reassignOpen by remember(taskId) { mutableStateOf(false) }
    var logOpen by remember(taskId) { mutableStateOf(false) }
    var comment by remember(taskId) { mutableStateOf("") }
    val codeBg = MaterialTheme.colorScheme.surface
    val linkColor = MaterialTheme.colorScheme.primary
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickAttachment = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                if (bytes == null || bytes.isEmpty()) return@launch
                var name = "attachment"
                runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
                    }
                }
                val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
                vm.kanbanUploadAttachment(task.id, name, mime, bytes)
            }
        }
    }
    val estimate = state.kanbanExtra.estimate?.takeIf {
        state.kanbanExtra.estimateTaskId == task.id && it.ok
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "head") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(task.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("●", color = statusColor(task.status), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        listOfNotNull(
                            kanbanStatusLabel(task.status),
                            task.assignee?.let { "assigned to $it" },
                            if (task.priority != 0) "priority ${task.priority}" else null,
                            task.createdBy?.let { "by $it" },
                            task.createdAt?.let { kanbanFmt(it) },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (task.workspacePath != null || task.workspaceKind != null) {
                    Text(
                        listOfNotNull(task.workspaceKind, task.workspacePath).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                if (task.blockKind != null) {
                    Text("Blocked: ${task.blockKind}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { editOpen = true },
                        enabled = !state.kanbanBusy,
                    ) { Text("Edit") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { reassignOpen = true },
                        enabled = !state.kanbanBusy && state.kanbanBoards.isNotEmpty(),
                    ) { Text("Reassign") }
                    if (task.status == "triage") {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { vm.kanbanSpecify(task.id) },
                            enabled = !state.kanbanBusy,
                        ) { Text("Specify") }
                    }
                    if (task.status == "running") {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { vm.kanbanReclaim(task.id) },
                            enabled = !state.kanbanBusy,
                        ) { Text("Reclaim") }
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { vm.kanbanEstimate(task.id) },
                        enabled = !state.kanbanBusy && !state.kanbanExtra.estimating,
                    ) { Text(if (state.kanbanExtra.estimating) "Estimating…" else "Estimate") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { logOpen = true },
                        enabled = !state.kanbanBusy,
                    ) { Text("Worker log") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { deleteOpen = true },
                        enabled = !state.kanbanBusy,
                    ) { Text("Delete") }
                    if (state.kanbanBusy) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp))
                    }
                }
            }
            Divider()
        }
        if (state.kanbanExtra.estimating || estimate != null) {
            item(key = "estimate") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (state.kanbanExtra.estimating) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Estimating with the auxiliary model…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (estimate != null) {
                        val head = buildList {
                            add("Estimate")
                            estimate.estTokens?.let { add("~${it} tokens") }
                            estimate.complexity?.let { add("complexity $it") }
                        }.joinToString(" · ")
                        Text(head, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        estimate.rationale?.let { r ->
                            Spacer(Modifier.height(4.dp))
                            Text(r, style = MaterialTheme.typography.bodySmall)
                        }
                        estimate.model?.let { m ->
                            Text("model: $m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        task.body?.takeIf { it.isNotBlank() }?.let { b ->
            item(key = "body") {
                Text(
                    renderMarkdown(b, codeBg, linkColor),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        task.result?.takeIf { it.isNotBlank() }?.let { r ->
            item(key = "result") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Result", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text(renderMarkdown(r, codeBg, linkColor), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        task.latestSummary?.takeIf { it.isNotBlank() }?.let { s ->
            item(key = "summary") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Latest summary", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text(s, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        task.lastFailureError?.takeIf { it.isNotBlank() }?.let { e ->
            item(key = "failure") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        "Last failure" + if (task.consecutiveFailures > 1) " (${task.consecutiveFailures}×)" else "",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(e, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (detail.linkTasks.isNotEmpty()) {
            item(key = "links-header") {
                Text(
                    "Linked tasks",
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(detail.linkTasks, key = { "link-${it.id}" }) { lt ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { vm.openKanbanTask(lt.id) }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("●", color = statusColor(lt.status), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(8.dp))
                    Text(lt.title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(kanbanStatusLabel(lt.status), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (detail.childResults.isNotEmpty()) {
            item(key = "children-header") {
                Text(
                    "Child results",
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(detail.childResults, key = { "child-${it.id}" }) { c ->
                Column(
                    Modifier.fillMaxWidth().clickable { vm.openKanbanTask(c.id) }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Text("${c.title}  ·  ${kanbanStatusLabel(c.status)}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    (c.latestSummary ?: c.result)?.takeIf { it.isNotBlank() }?.let { s ->
                        Text(s, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
        }
        item(key = "att-header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Attachments (${detail.attachments.size})",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                TextButton(
                    onClick = { runCatching { pickAttachment.launch(arrayOf("*/*")) } },
                    enabled = !state.kanbanBusy,
                ) { Text("Attach") }
            }
        }
        if (detail.attachments.isEmpty()) {
            item(key = "no-att") {
                Text(
                    "No attachments.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(detail.attachments, key = { "att-${it.id}" }) { a ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(
                    "${a.filename}  (${kanbanFmtSize(a.size)})",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                )
                val sub = listOfNotNull(
                    a.contentType?.takeIf { it.isNotBlank() },
                    a.uploadedBy?.takeIf { it.isNotBlank() }?.let { "by $it" },
                    kanbanFmt(a.createdAt).ifBlank { null },
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        item(key = "comments-header") {
            Text(
                "Comments (${detail.comments.size})",
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (detail.comments.isEmpty()) {
            item(key = "no-comments") {
                Text(
                    "No comments yet.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(detail.comments, key = { "comment-${it.id}" }) { c ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    c.author + kanbanFmt(c.createdAt).let { if (it.isBlank()) "" else " · $it" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(c.body, style = MaterialTheme.typography.bodySmall)
            }
        }
        item(key = "comment-box") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Add a comment") },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp, max = 120.dp),
                )
                Spacer(Modifier.width(6.dp))
                TextButton(
                    enabled = comment.trim().isNotEmpty() && !state.kanbanBusy,
                    onClick = {
                        vm.commentKanbanTask(task.id, comment) { ok -> if (ok) comment = "" }
                    },
                ) { Text("Post") }
            }
        }
        if (detail.runs.isNotEmpty()) {
            item(key = "runs-header") {
                Text(
                    "Runs (${detail.runs.size})",
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(detail.runs.sortedByDescending { it.id }.take(10), key = { "run-${it.id}" }) { run ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(
                        listOfNotNull(
                            "run ${run.id}",
                            run.status.ifBlank { null },
                            run.outcome?.takeIf { it.isNotBlank() },
                            run.profile?.takeIf { it.isNotBlank() },
                            kanbanFmt(run.startedAt).ifBlank { null },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    run.error?.takeIf { it.isNotBlank() }?.let { e ->
                        Text(e, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
                    }
                }
            }
        }
        item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
    }

    if (editOpen) EditTaskDialog(task, state, vm) { editOpen = false }
    if (reassignOpen) ReassignDialog(task, state, vm) { reassignOpen = false }
    if (logOpen) WorkerLogDialog(task.id, state, vm) { logOpen = false }
    if (deleteOpen) {
        AlertDialog(
            onDismissRequest = { if (!state.kanbanBusy) deleteOpen = false },
            title = { Text("Delete task?") },
            text = { Text("“${task.title}” will be removed from the board. This can't be undone.") },
            confirmButton = {
                TextButton(
                    enabled = !state.kanbanBusy,
                    onClick = {
                        deleteOpen = false
                        vm.deleteKanbanTask(task.id)
                    },
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EditTaskDialog(task: KanbanTask, state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    var title by remember(task.id) { mutableStateOf(task.title) }
    var body by remember(task.id) { mutableStateOf(task.body ?: "") }
    var status by remember(task.id) { mutableStateOf(task.status) }
    AlertDialog(
        onDismissRequest = { if (!state.kanbanBusy) onClose() },
        title = { Text("Edit task") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Status", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (s in MOVABLE_STATUSES) {
                        val selected = s == status
                        TextButton(onClick = { status = s }) {
                            Text(
                                kanbanStatusLabel(s),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
                if (status != task.status && status == "done") {
                    Text(
                        "Marking done completes the task (and any live claim).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Body (Markdown)") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 200.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.kanbanBusy,
                onClick = {
                    val patch: JsonObject = buildJsonObject {
                        val newTitle = title.trim()
                        if (newTitle.isNotEmpty() && newTitle != task.title) put("title", newTitle)
                        if (body != (task.body ?: "")) put("body", body)
                        if (status != task.status) put("status", status)
                    }
                    if (patch.isEmpty()) {
                        onClose()
                    } else {
                        vm.editKanbanTask(task.id, patch) { ok -> if (ok) onClose() }
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun ReassignDialog(task: KanbanTask, state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    val choices = remember(state.kanbanExtra.assignees, state.kanbanBoard?.assignees, task.assignee) {
        val out = LinkedHashSet<String>()
        state.kanbanExtra.assignees.forEach { if (it.isNotBlank()) out.add(it) }
        state.kanbanBoard?.assignees?.forEach { if (it.isNotBlank()) out.add(it) }
        task.assignee?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        out.toList()
    }
    var selected by remember(task.id) { mutableStateOf(task.assignee ?: "") }
    AlertDialog(
        onDismissRequest = { if (!state.kanbanBusy) onClose() },
        title = { Text("Reassign task") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Reassigning releases any live claim first (reclaim_first).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                for (p in listOf("") + choices) {
                    val sel = selected == p
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { selected = p }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (sel) "◉" else "○",
                            color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (p.isEmpty()) "Unassigned" else p,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
                if (choices.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "No profiles reported by the host yet — you can still unassign.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.kanbanBusy,
                onClick = {
                    vm.kanbanReassign(task.id, selected.takeIf { it.isNotBlank() })
                    onClose()
                },
            ) { Text("Reassign") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !state.kanbanBusy) { Text("Cancel") } },
    )
}

@Composable
private fun WorkerLogDialog(taskId: String, state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    LaunchedEffect(taskId) { vm.kanbanLoadLog(taskId) }
    val extra = state.kanbanExtra
    val log = extra.log?.takeIf { extra.logTaskId == taskId || extra.logTaskId == null }
    AlertDialog(
        onDismissRequest = {
            vm.clearKanbanLog()
            onClose()
        },
        title = { Text("Worker log") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (extra.logLoading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Loading log…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (log == null) {
                    Text(
                        "Couldn't load the worker log for this task.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val meta = listOfNotNull(
                        if (log.exists) "exists" else "no log yet",
                        kanbanFmtSize(log.sizeBytes).ifBlank { null },
                        if (log.truncated) "truncated" else null,
                    ).joinToString(" · ")
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    log.path?.let { path ->
                        Text(
                            path,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (log.content.isBlank()) {
                        Text(
                            if (log.exists) "The log is empty on this read (${log.sizeBytes} bytes on disk)." else "This task hasn't spawned a worker yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            log.content,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    vm.clearKanbanLog()
                    onClose()
                },
            ) { Text("Close") }
        },
        dismissButton = { TextButton(onClick = { vm.kanbanLoadLog(taskId) }) { Text("Reload") } },
    )
}

private val BOARD_SLUG_RE = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")

@Composable
private fun BoardEditorDialog(
    state: ConduitUiState,
    vm: ConduitViewModel,
    existing: KanbanBoardMeta?,
    onClose: () -> Unit,
) {
    val isNew = existing == null
    var slug by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var icon by remember { mutableStateOf(existing?.icon ?: "") }
    var color by remember { mutableStateOf(existing?.color ?: "") }
    val slugOk = isNew && BOARD_SLUG_RE.matches(slug.trim())
    AlertDialog(
        onDismissRequest = { if (!state.kanbanBusy) onClose() },
        title = { Text(if (isNew) "New board" else "Edit board") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (isNew) {
                    OutlinedTextField(
                        value = slug,
                        onValueChange = { slug = it },
                        label = { Text("Slug") },
                        placeholder = { Text("my-board") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Lowercase letters, digits, - and _ (starts alnum, max 64). Immutable once created.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "Slug: ${existing.slug} (immutable)",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 140.dp),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = icon,
                        onValueChange = { icon = it },
                        label = { Text("Icon") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = color,
                        onValueChange = { color = it },
                        label = { Text("Color") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (isNew) {
                    Text(
                        "The board is created without switching the host's current board.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "Only changed fields are saved. The slug is immutable.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.kanbanBusy && (!isNew || slugOk),
                onClick = {
                    if (isNew) {
                        vm.createKanbanBoard(
                            slug = slug.trim(),
                            name = name.trim().takeIf { it.isNotEmpty() },
                            description = description.takeIf { it.isNotBlank() },
                            icon = icon.trim().takeIf { it.isNotEmpty() },
                            color = color.trim().takeIf { it.isNotEmpty() },
                        ) { ok -> if (ok) onClose() }
                    } else if (existing != null) {
                        val patch: JsonObject = buildJsonObject {
                            val nm = name.trim()
                            if (nm.isNotEmpty() && nm != existing.name) put("name", nm)
                            if (description != (existing.description ?: "")) put("description", description)
                            if (icon.trim() != (existing.icon ?: "")) put("icon", icon.trim())
                            if (color.trim() != (existing.color ?: "")) put("color", color.trim())
                        }
                        if (patch.isEmpty()) onClose() else vm.updateKanbanBoard(existing.slug, patch) { ok -> if (ok) onClose() }
                    }
                },
            ) { Text(if (isNew) "Create" else "Save") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !state.kanbanBusy) { Text("Cancel") } },
    )
}

@Composable
private fun ArchiveBoardDialog(
    state: ConduitUiState,
    vm: ConduitViewModel,
    board: KanbanBoardMeta,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.kanbanBusy) onClose() },
        title = { Text("Archive board?") },
        text = {
            Text(
                "“${board.name}” (${board.total} task${if (board.total == 1) "" else "s"}) will be archived on the host " +
                    "(moved aside, recoverable). This never hard-deletes. The default board can't be archived.",
            )
        },
        confirmButton = {
            TextButton(
                enabled = !state.kanbanBusy,
                onClick = {
                    vm.archiveKanbanBoard(board.slug) { ok -> if (ok) onClose() }
                },
            ) { Text("Archive") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !state.kanbanBusy) { Text("Cancel") } },
    )
}

@Composable
private fun DispatchDialog(state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!state.kanbanBusy) onClose() },
        title = { Text("Dispatch now?") },
        text = {
            Text(
                "Asks the host dispatcher to run a pass right away instead of waiting for its next tick. " +
                    "Ready, assigned tasks may start running.",
            )
        },
        confirmButton = {
            TextButton(
                enabled = !state.kanbanBusy,
                onClick = {
                    vm.kanbanDispatch()
                    onClose()
                },
            ) { Text("Dispatch") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !state.kanbanBusy) { Text("Cancel") } },
    )
}
