package app.hermesconduit.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.WorkspaceFile
import app.hermesconduit.WorkspaceGitOps
import app.hermesconduit.model.GitBranch
import app.hermesconduit.model.GitFile
import app.hermesconduit.model.PAGE_DATA_MAX_VALUE_BYTES
import app.hermesconduit.model.PageSummary
import app.hermesconduit.model.TerminalRow
import app.hermesconduit.model.WorkspaceEntry
import app.hermesconduit.model.isPageDataKey
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private fun fmtEpoch(ts: Double?): String {
    if (ts == null || ts <= 0) return ""
    return java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date((ts * 1000).toLong()))
}

private fun fmtSize(n: Long?): String = when {
    n == null -> ""
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format("%.1f KB", n / 1024.0)
    n < 1024L * 1024 * 1024 -> String.format("%.1f MB", n / (1024.0 * 1024))
    else -> String.format("%.1f GB", n / (1024.0 * 1024 * 1024))
}

private fun kindIcon(kind: String): String = when (kind) {
    "image" -> "🖼"
    "video" -> "🎬"
    "audio" -> "🎵"
    "page" -> "📄"
    "link" -> "🔗"
    "document" -> "📝"
    else -> "📎"
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ErrorLine(text: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 3,
        )
        TextButton(onClick = onDismiss) { Text("✕") }
    }
}

@Composable
private fun NameDialog(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String = "Save",
    allowBlank: Boolean = false,
    onCancel: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                enabled = allowBlank || text.isNotBlank(),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

// ==========================================================================
// Artifacts (docs/CONTRACT_CARDS.md §3)
// ==========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArtifactsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var pinsOnly by remember { mutableStateOf(false) }
    val canArtifacts = "artifacts" in state.capabilities
    val canPins = "artifact-pins" in state.capabilities

    state.preview?.let { p -> PreviewDialog(p, false) { vm.closePreview() } }

    fun copyLink(url: String) {
        clip.setText(AnnotatedString(url))
        Toast.makeText(ctx, "Copied link", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Artifacts", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { vm.closeArtifacts() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { pinsOnly = !pinsOnly }) { Text(if (pinsOnly) "All" else "Pinned") }
                    IconButton(onClick = { vm.loadArtifacts(reset = true); vm.loadArtifactPins() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err -> ErrorLine(err) { vm.clearError() } }
            if (!canArtifacts && !canPins) {
                Text(
                    "Artifacts aren't available on this host (plugin capability missing).",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            if (canArtifacts) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = state.artifactsQuery,
                        onValueChange = { vm.setArtifactQuery(it) },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Search artifacts") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.searchArtifacts() }),
                    )
                    IconButton(onClick = { vm.searchArtifacts() }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                ) {
                    val kinds = listOf(
                        "all" to "All",
                        "images" to "Images",
                        "videos" to "Videos",
                        "audios" to "Audio",
                        "pages" to "Pages",
                        "files" to "Files",
                        "links" to "Links",
                    )
                    for ((k, label) in kinds) {
                        val selected = state.artifactsKind == k
                        TextButton(onClick = { vm.setArtifactKind(k) }, enabled = !selected) {
                            Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }

            if (pinsOnly) {
                if (state.artifactPins.isEmpty()) {
                    Text(
                        "No saved artifacts yet.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.artifactPins, key = { it.idKey }) { pin ->
                        val subtitle = listOfNotNull(
                            pin.kind,
                            pin.note,
                            pin.sessionTitle.takeIf { it.isNotBlank() },
                            fmtSize(pin.keptSize ?: pin.size).takeIf { it.isNotBlank() },
                            pin.notKept?.let { "not kept: $it" } ?: if (pin.exists == false && !pin.isLink) "missing" else null,
                        ).joinToString(" · ")
                        ArtifactRow(
                            title = pin.name,
                            subtitle = subtitle,
                            link = pin.url,
                            icon = kindIcon(pin.kind),
                            pinned = true,
                            canPin = canPins,
                            onOpen = { vm.openArtifactPath(pin.path, pin.kind, pin.name, pin.size) },
                            onCopyLink = if (pin.url != null) ({ copyLink(pin.url ?: "") }) else null,
                            onPinToggle = { vm.unpinArtifactByKey(pin.idKey) },
                        )
                        Divider()
                    }
                }
            } else if (!canArtifacts) {
                Text(
                    "The artifacts list isn't available on this host — saved pins only.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (state.artifactsLoading && state.artifacts.isEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                }
                if (!state.artifactsLoading && state.artifacts.isEmpty()) {
                    Text(
                        "No artifacts match.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.artifacts, key = { it.idKey }) { item ->
                        val pinned = state.artifactPins.any { it.idKey == item.idKey }
                        val subtitle = listOfNotNull(
                            item.kind + (if (item.source.isNotBlank()) " / " + item.source else ""),
                            item.sessionTitle.takeIf { it.isNotBlank() },
                            fmtSize(item.size).takeIf { it.isNotBlank() },
                            if (item.exists == false && !item.isLink) "missing" else null,
                            item.host?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        ArtifactRow(
                            title = item.name,
                            subtitle = subtitle,
                            link = item.url,
                            icon = kindIcon(item.kind),
                            pinned = pinned,
                            canPin = canPins,
                            onOpen = { if (!item.isLink) vm.openArtifact(item) },
                            onCopyLink = if (item.url != null) ({ copyLink(item.url ?: "") }) else null,
                            onPinToggle = if (canPins) ({ vm.togglePinArtifact(item) }) else null,
                        )
                        Divider()
                    }
                    if (state.artifactsNextBefore != null) {
                        item(key = "more") {
                            TextButton(
                                onClick = { vm.loadMoreArtifacts() },
                                enabled = !state.artifactsLoadingMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(if (state.artifactsLoadingMore) "Loading…" else "Load more") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtifactRow(
    title: String,
    subtitle: String,
    link: String?,
    icon: String,
    pinned: Boolean,
    canPin: Boolean,
    onOpen: () -> Unit,
    onCopyLink: (() -> Unit)? = null,
    onPinToggle: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            if (!link.isNullOrBlank()) {
                Text(
                    link,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
        if (onPinToggle != null && canPin) {
            TextButton(onClick = onPinToggle) { Text(if (pinned) "Unpin" else "Pin") }
        }
        if (onCopyLink != null) {
            TextButton(onClick = onCopyLink) { Text("Copy") }
        }
    }
}

// ==========================================================================
// Live Pages (docs/CONTRACT_CARDS.md §4)
// ==========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PagesScreen(state: ConduitUiState, vm: ConduitViewModel) {
    var deleteTarget by remember { mutableStateOf<PageSummary?>(null) }
    var dataTarget by remember { mutableStateOf<PageSummary?>(null) }
    deleteTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete page?") },
            text = { Text("“" + p.title.ifBlank { p.id } + "” and all its versions will be deleted.") },
            confirmButton = {
                TextButton(onClick = { deleteTarget = null; vm.deletePage(p.id) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
    dataTarget?.let { p ->
        PageDataDialog(p, vm) { dataTarget = null }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Live Pages", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { vm.closePages() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if ("pages" in state.capabilities) {
                        TextButton(onClick = { vm.createPresentationDraft() }) { Text("Create presentation") }
                    }
                    IconButton(onClick = { vm.loadPages() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err -> ErrorLine(err) { vm.clearError() } }
            if ("pages" !in state.capabilities) {
                Text(
                    "Live Pages aren't available on this host (plugin capability missing).",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            if (state.pagesLoading && state.pages.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            if (!state.pagesLoading && state.pages.isEmpty()) {
                Text(
                    "No Live Pages yet.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.pages, key = { it.id }) { p ->
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { vm.togglePageMeta(p.id) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    p.title.ifBlank { p.id },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                )
                                val meta = buildString {
                                    append(p.id)
                                    if (p.versionCount > 0) append(" · v${p.current ?: p.versionCount}")
                                    val updated = fmtEpoch(p.updatedAt)
                                    if (updated.isNotBlank()) append(" · $updated")
                                }
                                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                if (!p.description.isNullOrBlank()) {
                                    Text(p.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                }
                            }
                            TextButton(onClick = { vm.openLivePage(p.id) }) { Text("Open") }
                            TextButton(onClick = { dataTarget = p }) { Text("Data") }
                            TextButton(onClick = { deleteTarget = p }) { Text("Delete") }
                        }
                        val meta = state.pagesMeta?.takeIf { it.id == p.id }
                        if (meta != null) {
                            if (meta.versions.isEmpty()) {
                                Text(
                                    "No versions recorded.",
                                    modifier = Modifier.padding(start = 32.dp, top = 2.dp, bottom = 8.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            for (v in meta.versions.sortedByDescending { it.n }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { vm.openLivePage(p.id, v.n) }
                                        .padding(start = 32.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "v${v.n}" + if (v.n == meta.current) " (current)" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (v.n == meta.current) FontWeight.Bold else FontWeight.Normal,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    val line = listOfNotNull(
                                        fmtEpoch(v.createdAt).takeIf { it.isNotBlank() },
                                        fmtSize(v.size).takeIf { it.isNotBlank() },
                                        v.note,
                                    ).joinToString(" · ")
                                    if (line.isNotBlank()) {
                                        Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    }
                                }
                            }
                        }
                        Divider()
                    }
                }
            }
        }
    }
}

private data class PageDataRow(val key: String, val value: String)

/**
 * Edit a Live Page's host-side data (`GET/PUT/DELETE /pages/{id}/data`), the same
 * key/value store `window.hermes.storage` reads and writes. Edits and additions are
 * local until Save; removing a key deletes it on Save. Values are JSON.
 */
@Composable
private fun PageDataDialog(page: PageSummary, vm: ConduitViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember(page.id) { mutableStateOf(true) }
    var saving by remember(page.id) { mutableStateOf(false) }
    var error by remember(page.id) { mutableStateOf<String?>(null) }
    var rows by remember(page.id) { mutableStateOf(listOf<PageDataRow>()) }
    var original by remember(page.id) { mutableStateOf(mapOf<String, String>()) }
    var newKey by remember(page.id) { mutableStateOf("") }
    var newValue by remember(page.id) { mutableStateOf("") }

    LaunchedEffect(page.id) {
        loading = true
        error = null
        val data = vm.loadPageDataForBridge(page.id)
        if (data == null) {
            loading = false
            error = "Couldn't load this page's data."
            rows = emptyList()
            original = emptyMap()
        } else {
            val map = data.mapValues { it.value.toString() }
            original = map
            rows = map.entries.sortedBy { it.key }.map { PageDataRow(it.key, it.value) }
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = { Text("Data · " + page.title.ifBlank { page.id }, maxLines = 2) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                }
                error?.let { msg ->
                    Text(
                        msg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                if (!loading && rows.isEmpty()) {
                    Text(
                        "No data saved yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                rows.forEachIndexed { index, row ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                row.key,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            TextButton(
                                enabled = !saving,
                                onClick = { rows = rows.filterIndexed { i, _ -> i != index } },
                            ) { Text("Remove") }
                        }
                        OutlinedTextField(
                            value = row.value,
                            onValueChange = { updated ->
                                rows = rows.mapIndexed { i, r -> if (i == index) r.copy(value = updated) else r }
                            },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                            maxLines = 8,
                        )
                    }
                    Divider()
                }
                Spacer(Modifier.height(8.dp))
                Text("Add key", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = newKey,
                    onValueChange = { newKey = it },
                    enabled = !saving,
                    label = { Text("Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = newValue,
                    onValueChange = { newValue = it },
                    enabled = !saving,
                    label = { Text("Value (JSON)") },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    maxLines = 8,
                )
                TextButton(
                    enabled = !saving && !loading,
                    onClick = {
                        val k = newKey.trim()
                        val v = newValue.trim()
                        when {
                            !isPageDataKey(k) -> error = "Key must be 1-128 characters: letters, digits, . _ -"
                            rows.any { it.key == k } -> error = "Key \"$k\" is already listed."
                            else -> {
                                val parsed = runCatching { Json.parseToJsonElement(v) }.getOrNull()
                                if (parsed == null) {
                                    error = "Value must be JSON (e.g. \"text\", 42, true, null, [...], {...})."
                                } else {
                                    rows = rows + PageDataRow(k, parsed.toString())
                                    newKey = ""
                                    newValue = ""
                                    error = null
                                }
                            }
                        }
                    },
                ) { Text("Add") }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !loading && !saving,
                onClick = {
                    val parsed = LinkedHashMap<String, JsonElement>()
                    var problem: String? = null
                    for (row in rows) {
                        if (!isPageDataKey(row.key)) {
                            problem = "Invalid key: ${row.key}"
                            break
                        }
                        val text = row.value.trim()
                        val el = runCatching { Json.parseToJsonElement(text) }.getOrNull()
                        if (el == null) {
                            problem = "Value for ${row.key} must be JSON."
                            break
                        }
                        if (text.toByteArray(Charsets.UTF_8).size > PAGE_DATA_MAX_VALUE_BYTES) {
                            problem = "Value for ${row.key} is over 256 KB."
                            break
                        }
                        parsed[row.key] = el
                    }
                    if (problem != null) {
                        error = problem
                        return@TextButton
                    }
                    saving = true
                    error = null
                    scope.launch {
                        var failed: String? = null
                        val removed = original.keys.filter { it !in parsed }
                        val changed = parsed.filter { (k, v) -> original[k] != v.toString() }
                        for (k in removed) {
                            if (!vm.removePageDataForBridge(page.id, k)) {
                                failed = "Couldn't remove \"$k\"."
                                break
                            }
                        }
                        if (failed == null) {
                            for ((k, v) in changed) {
                                if (!vm.savePageDataForBridge(page.id, k, v)) {
                                    failed = "Couldn't save \"$k\"."
                                    break
                                }
                            }
                        }
                        saving = false
                        if (failed != null) error = failed else onClose()
                    }
                },
            ) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onClose) { Text("Cancel") } },
    )
}

// ==========================================================================
// Workspace (docs/CONTRACT_CARDS.md §5.1-5.6, §5.9)
// ==========================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspaceScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val canFiles = "workspace-files" in state.capabilities
    val canGit = "workspace-git" in state.capabilities
    val canReviews = "review-changes" in state.capabilities
    val canPreview = "workspace-preview" in state.capabilities

    var rootText by remember(state.wsRoot) { mutableStateOf(state.wsRoot) }
    var createFile by remember { mutableStateOf(false) }
    var createDir by remember { mutableStateOf(false) }
    var moveTarget by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var askPreviewPath by remember { mutableStateOf<String?>(null) }
    var previewTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }

    askPreviewPath?.let { initial ->
        WorkspacePreviewRequestDialog(
            initialPath = initial,
            onCancel = { askPreviewPath = null },
            onOpen = { port, path ->
                askPreviewPath = null
                previewTarget = port to path
            },
        )
    }
    previewTarget?.let { (port, path) ->
        WorkspacePreviewDialog(
            port = port,
            path = path,
            title = "Host preview :$port$path",
            vm = vm,
            onClose = { previewTarget = null },
        )
    }

    if (createFile) {
        NameDialog("New file", "File name", "", "Create", onCancel = { createFile = false }) { name ->
            createFile = false
            vm.workspaceNewFile(name)
        }
    }
    if (createDir) {
        NameDialog("New folder", "Folder name", "", "Create", onCancel = { createDir = false }) { name ->
            createDir = false
            vm.workspaceMkdir(name)
        }
    }
    moveTarget?.let { entry ->
        MoveDialog(entry, state.wsRoot, onCancel = { moveTarget = null }) { name, folder ->
            moveTarget = null
            vm.workspaceMove(entry, name, folder)
        }
    }
    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete " + (if (entry.isDirectory) "folder" else "file") + "?") },
            text = { Text("“" + entry.name + "” will be deleted from the host.") },
            confirmButton = {
                TextButton(onClick = { deleteTarget = null; vm.workspaceDelete(entry) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Workspace", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { vm.closeWorkspace() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (canPreview) {
                        TextButton(onClick = { askPreviewPath = "/" }) { Text("Preview") }
                    }
                    IconButton(onClick = { vm.refreshWorkspace() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!canFiles && !canGit && !canReviews) {
                Text(
                    "Workspace features aren't available on this host (plugin capabilities missing).",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            val wsFile = state.wsFile
            if (wsFile != null) {
                WorkspaceFileEditor(
                    state,
                    vm,
                    wsFile,
                    onPreview = if (canPreview) ({ p -> askPreviewPath = p }) else null,
                )
                return@Column
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = rootText,
                    onValueChange = { rootText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Workspace root") },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { vm.setWorkspaceRoot(rootText) }),
                )
                TextButton(onClick = { vm.setWorkspaceRoot(rootText) }) { Text("Open") }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            ) {
                val modes = buildList {
                    if (canFiles) {
                        add("files" to "Files")
                        add("search" to "Search")
                        add("recent" to "Recent")
                    }
                    if (canGit) add("git" to "Git")
                    if (canReviews) add("reviews" to "Reviews")
                }
                for ((m, label) in modes) {
                    val sel = state.wsMode == m
                    TextButton(onClick = { vm.setWorkspaceMode(m) }, enabled = !sel) {
                        Text(label, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            state.wsError?.let { err ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 3,
                    )
                    TextButton(onClick = { vm.clearWorkspaceError() }) { Text("✕") }
                }
            }
            when (state.wsMode) {
                "search" -> WorkspaceSearchPane(state, vm)
                "recent" -> WorkspaceRecentPane(state, vm)
                "git" -> WorkspaceGitPane(state, vm)
                "reviews" -> WorkspaceReviewsPane(state, vm)
                else -> WorkspaceFilesPane(
                    state,
                    vm,
                    onCreateFile = { createFile = true },
                    onCreateDir = { createDir = true },
                    onMove = { moveTarget = it },
                    onDelete = { deleteTarget = it },
                    onPreview = if (canPreview) ({ p -> askPreviewPath = p }) else null,
                )
            }
        }
    }
}

@Composable
private fun MoveDialog(
    entry: WorkspaceEntry,
    root: String,
    onCancel: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    val parent = entry.path.trimEnd('/').substringBeforeLast('/', "")
    var name by remember(entry.path) { mutableStateOf(entry.name) }
    var folder by remember(entry.path) { mutableStateOf(parent.ifBlank { root }) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Rename / Move") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text("Folder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, folder) },
                enabled = name.isNotBlank() && folder.isNotBlank(),
            ) { Text("Move") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

private fun workspacePreviewPath(root: String, filePath: String): String {
    val r = root.trimEnd('/')
    val rel = if (r.isNotEmpty() && filePath.startsWith(r)) {
        filePath.removePrefix(r).trimStart('/')
    } else {
        filePath.trimStart('/')
    }
    return "/" + rel
}

@Composable
private fun WorkspaceFilesPane(
    state: ConduitUiState,
    vm: ConduitViewModel,
    onCreateFile: () -> Unit,
    onCreateDir: () -> Unit,
    onMove: (WorkspaceEntry) -> Unit,
    onDelete: (WorkspaceEntry) -> Unit,
    onPreview: ((String) -> Unit)? = null,
) {
    var resolveText by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = resolveText,
                onValueChange = { resolveText = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Resolve path or file name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { vm.resolveWorkspace(resolveText); resolveText = "" }),
            )
            TextButton(onClick = { vm.resolveWorkspace(resolveText); resolveText = "" }) { Text("Resolve") }
        }
        state.wsResolveResult?.let { r ->
            val msg = if (r.path == null) {
                "Not on the server"
            } else {
                r.path + (r.via?.let { " · via $it" } ?: "") + (if (r.isDirectory) " (folder)" else "")
            }
            Text(
                msg,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                style = MaterialTheme.typography.labelSmall,
                color = if (r.path == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
        val root = state.wsRoot
        val path = state.wsPath.ifBlank { root }
        Text(
            path,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (path.isNotBlank() && path != root) {
                TextButton(onClick = {
                    val parent = path.trimEnd('/').substringBeforeLast('/', "")
                    val p = if (parent.isBlank() || !parent.startsWith(root.trimEnd('/'))) root else parent
                    vm.loadWorkspaceDir(p)
                }) { Text("↑ Up") }
            }
            TextButton(onClick = onCreateFile) { Text("+ File") }
            TextButton(onClick = onCreateDir) { Text("+ Folder") }
            if (state.wsTruncated) {
                Text(
                    "truncated",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        if (state.wsLoading && state.wsEntries.isEmpty()) {
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
        }
        if (!state.wsLoading && state.wsEntries.isEmpty()) {
            Text(
                "Empty folder.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.wsEntries, key = { it.path }) { e ->
                var menu by remember(e.path) { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        modifier = Modifier.weight(1f).clickable { vm.workspaceOpen(e) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            (if (e.isDirectory) "📁 " else "📄 ") + e.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                        val meta = listOfNotNull(
                            if (e.isDirectory) null else fmtSize(e.size).takeIf { it.isNotBlank() },
                            fmtEpoch(e.mtime).takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Entry menu")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val lowerName = e.name.lowercase()
                            if (!e.isDirectory && onPreview != null &&
                                (lowerName.endsWith(".html") || lowerName.endsWith(".htm"))
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Open preview") },
                                    onClick = {
                                        menu = false
                                        onPreview(workspacePreviewPath(state.wsRoot, e.path))
                                    },
                                )
                            }
                            DropdownMenuItem(text = { Text("Rename / Move…") }, onClick = { menu = false; onMove(e) })
                            if ("workspace-copy" in state.capabilities) {
                                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; vm.workspaceDuplicate(e) })
                            }
                            DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete(e) })
                        }
                    }
                }
                Divider()
            }
        }
    }
}

@Composable
private fun WorkspaceFileEditor(
    state: ConduitUiState,
    vm: ConduitViewModel,
    f: WorkspaceFile,
    onPreview: ((String) -> Unit)? = null,
) {
    var editing by remember(f.path) { mutableStateOf(false) }
    var text by remember(f.path) { mutableStateOf(f.text) }
    LaunchedEffect(f.path, f.text) { if (!editing) text = f.text }
    val htmlFile = f.path.lowercase().let { it.endsWith(".html") || it.endsWith(".htm") }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.closeWorkspaceFile() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back to files")
            }
            Text(
                f.path.substringAfterLast('/'),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
            )
            if (htmlFile && onPreview != null) {
                TextButton(onClick = { onPreview(workspacePreviewPath(state.wsRoot, f.path)) }) { Text("Preview") }
            }
            if (editing) {
                TextButton(onClick = { vm.saveWorkspaceFile(f.path, text) }, enabled = !state.wsSaving) {
                    Text(if (state.wsSaving) "Saving…" else "Save")
                }
            } else if (!f.binary) {
                TextButton(onClick = { text = f.text; editing = true }) { Text("Edit") }
            }
        }
        Text(
            f.path,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        when {
            state.wsFileLoading -> CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            f.binary -> Text(
                "[binary file — no text preview]",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            editing -> OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxSize().padding(8.dp),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            )
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
            ) {
                Text(
                    if (f.truncated) f.text + "\n…" else f.text,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun WorkspaceSearchPane(state: ConduitUiState, vm: ConduitViewModel) {
    var contents by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.wsQuery,
                onValueChange = { vm.setWorkspaceQuery(it) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search in workspace") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.searchWorkspace(contents) }),
            )
            IconButton(onClick = { vm.searchWorkspace(contents) }) {
                Icon(Icons.Filled.Search, contentDescription = "Search")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { contents = !contents }) {
                Text(if (contents) "Contents: on" else "Contents: off")
            }
            if (state.wsSearching) {
                Text(
                    "Searching…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val res = state.wsSearch
        if (res == null) {
            Text(
                "Type a query and search files under the workspace root.",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (res.names.isEmpty() && res.matches.isEmpty()) {
            Text("No matches.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (res.names.isNotEmpty()) item { SectionHeader("Names") }
            items(res.names, key = { "n-" + it.path }) { e ->
                Column(
                    Modifier.fillMaxWidth().clickable { vm.workspaceOpen(e) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text((if (e.isDirectory) "📁 " else "📄 ") + e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    Text(e.path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Divider()
            }
            if (res.matches.isNotEmpty()) item { SectionHeader("Contents") }
            items(res.matches, key = { "m-" + it.path }) { m ->
                Column(
                    Modifier.fillMaxWidth().clickable { vm.openWorkspaceFile(m.path, m.mtime) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(m.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
                    Text(m.path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    for (l in m.lines.take(5)) {
                        Text(
                            "${l.line}: " + l.text.trim().take(160),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                }
                Divider()
            }
            if (res.truncated) {
                item {
                    Text(
                        "Results truncated — narrow the query.",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceRecentPane(state: ConduitUiState, vm: ConduitViewModel) {
    Column(Modifier.fillMaxSize()) {
        if (state.wsLoading && state.wsRecent.isEmpty()) {
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
        }
        if (!state.wsLoading && state.wsRecent.isEmpty()) {
            Text(
                "No recent files in this workspace.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.wsRecent, key = { "r-" + it.path }) { e ->
                Column(
                    Modifier.fillMaxWidth().clickable { vm.workspaceOpen(e) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text((if (e.isDirectory) "📁 " else "📄 ") + e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    Text(e.path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    val meta = listOfNotNull(
                        fmtSize(e.size).takeIf { it.isNotBlank() },
                        fmtEpoch(e.mtime).takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                Divider()
            }
        }
    }
}

@Composable
private fun GitOpsBanner(ops: WorkspaceGitOps, vm: ConduitViewModel) {
    ops.error?.let { err ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                err,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = 6,
            )
            TextButton(onClick = { vm.clearWorkspaceGitOps() }) { Text("✕") }
        }
    }
    ops.notice?.let { n ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                n,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = 4,
            )
            TextButton(onClick = { vm.clearWorkspaceGitOps() }) { Text("✕") }
        }
    }
}

@Composable
private fun WorkspaceGitPane(state: ConduitUiState, vm: ConduitViewModel) {
    val st = state.wsGitStatus
    val ops = state.wsGitOps
    var commitOpen by remember { mutableStateOf(false) }
    var discardTarget by remember { mutableStateOf<GitFile?>(null) }
    var switchTarget by remember { mutableStateOf<GitBranch?>(null) }
    if (commitOpen) {
        var message by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { commitOpen = false },
            title = { Text("Commit changes") },
            text = {
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("Commit message") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !ops.busy,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { commitOpen = false; vm.gitCommit(message) },
                    enabled = !ops.busy && message.isNotBlank(),
                ) { Text("Commit") }
            },
            dismissButton = { TextButton(onClick = { commitOpen = false }) { Text("Cancel") } },
        )
    }
    discardTarget?.let { f ->
        AlertDialog(
            onDismissRequest = { discardTarget = null },
            title = { Text("Discard changes?") },
            text = {
                Text("Changes to “${f.path}” will be lost. New files are removed; tracked files go back to the last commit.")
            },
            confirmButton = {
                TextButton(onClick = { discardTarget = null; vm.gitDiscard(f.path) }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { discardTarget = null }) { Text("Cancel") } },
        )
    }
    switchTarget?.let { b ->
        val dirty = st?.files?.isNotEmpty() == true
        AlertDialog(
            onDismissRequest = { switchTarget = null },
            title = { Text("Switch branch?") },
            text = {
                Text(
                    "Switch to “${b.name}”?" +
                        if (dirty) " You have uncommitted changes; Git will refuse if they would be overwritten."
                        else "",
                )
            },
            confirmButton = {
                TextButton(onClick = { switchTarget = null; vm.gitSwitch(b.name) }) { Text("Switch") }
            },
            dismissButton = { TextButton(onClick = { switchTarget = null }) { Text("Cancel") } },
        )
    }
    state.wsGitDiff?.let { d ->
        AlertDialog(
            onDismissRequest = { vm.closeGitDiff() },
            title = { Text(d.path ?: "Diff", maxLines = 2) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        when {
                            d.binary -> "[binary]"
                            d.diff.isBlank() -> "(no diff)"
                            else -> d.diff + if (d.truncated) "\n… (truncated)" else ""
                        },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { vm.closeGitDiff() }) { Text("Close") } },
        )
    }
    Column(Modifier.fillMaxSize()) {
        if (state.wsGitLoading && st == null) {
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            return@Column
        }
        if (st == null) {
            Text(
                "Git status is unavailable for this folder.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (!st.repo) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "Not a git repository: " + (st.root ?: state.wsRoot),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.gitInit() }, enabled = !ops.busy) { Text("Init repository") }
                    if (ops.busy) {
                        Spacer(Modifier.width(10.dp))
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Initializing…", style = MaterialTheme.typography.labelSmall)
                    }
                }
                GitOpsBanner(ops, vm)
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { vm.gitStageAll() }, enabled = !ops.busy && st.files.isNotEmpty()) {
                        Text("Stage all")
                    }
                    TextButton(onClick = { vm.gitUnstageAll() }, enabled = !ops.busy && st.files.isNotEmpty()) {
                        Text("Unstage all")
                    }
                    TextButton(onClick = { commitOpen = true }, enabled = !ops.busy) { Text("Commit") }
                    TextButton(onClick = { vm.gitPull() }, enabled = !ops.busy) { Text("Pull") }
                    TextButton(onClick = { vm.gitPush() }, enabled = !ops.busy) { Text("Push") }
                    TextButton(onClick = { vm.gitFetch() }, enabled = !ops.busy) { Text("Fetch") }
                    if (ops.busy) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
                if (ops.busy) {
                    Text(
                        (ops.action ?: "git") + "…",
                        modifier = Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                GitOpsBanner(ops, vm)
            }
            item {
                val b = st.branch
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        if (b?.detached == true) "detached @ " + (b.oid?.take(7) ?: "?")
                        else "branch " + (b?.head ?: "?"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    val meta = listOfNotNull(
                        b?.upstream,
                        b?.ahead?.takeIf { it > 0 }?.let { "ahead $it" },
                        b?.behind?.takeIf { it > 0 }?.let { "behind $it" },
                        if (st.files.isEmpty()) "clean" else "${st.files.size} changed",
                        if (st.truncated) "status truncated" else null,
                    ).joinToString(" · ")
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (st.files.isNotEmpty()) {
                item { SectionHeader("Changes") }
                items(st.files, key = { "f-" + it.path }) { f ->
                    Column(
                        Modifier.fillMaxWidth().clickable(enabled = !f.secret) { vm.loadGitDiff(f.path, f.staged != null) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(f.path, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        val parts = buildList {
                            if (f.staged != null) add("staged: " + f.staged)
                            if (f.unstaged != null) add("unstaged: " + f.unstaged)
                            if (f.secret) add("secret (no diff)")
                            if (f.added != null && f.added > 0) add("+" + f.added)
                            if (f.removed != null && f.removed > 0) add("-" + f.removed)
                        }
                        Text(
                            parts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Row {
                            if (f.unstaged != null) {
                                TextButton(onClick = { vm.gitStage(f.path) }, enabled = !ops.busy) {
                                    Text("Stage", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (f.staged != null) {
                                TextButton(onClick = { vm.gitUnstage(f.path) }, enabled = !ops.busy) {
                                    Text("Unstage", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (f.unstaged != null || f.staged != null) {
                                TextButton(onClick = { discardTarget = f }, enabled = !ops.busy) {
                                    Text("Discard", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    Divider()
                }
            }
            val log = state.wsGitLog
            if (log != null && log.commits.isNotEmpty()) {
                item { SectionHeader("Commits") }
                items(log.commits, key = { "c-" + it.hash }) { c ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(c.subject.ifBlank { c.short }, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        val meta = listOfNotNull(
                            c.short,
                            c.author.takeIf { it.isNotBlank() },
                            fmtEpoch(c.time?.toDouble()).takeIf { it.isNotBlank() },
                            c.refs.takeIf { it.isNotEmpty() }?.joinToString(", "),
                        ).joinToString(" · ")
                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Divider()
                }
            }
            val br = state.wsGitBranches
            if (br != null && (br.local.isNotEmpty() || br.remote.isNotEmpty())) {
                item { SectionHeader("Branches") }
                items(br.local, key = { "bl-" + it.name }) { b ->
                    Text(
                        (if (b.current) "● " else "  ") + b.name + (b.upstream?.let { " → $it" } ?: ""),
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = !b.current && !ops.busy) { switchTarget = b }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                    )
                }
                items(br.remote, key = { "br-" + it.name }) { b ->
                    Text(
                        "  remote: " + b.name,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceReviewsPane(state: ConduitUiState, vm: ConduitViewModel) {
    Column(Modifier.fillMaxSize()) {
        if (state.wsReviewsLoading && state.wsReviews.isEmpty()) {
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
        }
        if (!state.wsReviewsLoading && state.wsReviews.isEmpty()) {
            Text(
                "No review changes for this chat.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.wsReviews, key = { it.id }) { r ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (r.summary.isNotBlank()) {
                        Text(r.summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    val at = fmtEpoch(r.at)
                    if (at.isNotBlank()) {
                        Text(at, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    for (c in r.changes) {
                        Spacer(Modifier.height(4.dp))
                        val head = listOfNotNull(
                            c.area.takeIf { it.isNotBlank() },
                            c.action.takeIf { it.isNotBlank() },
                            c.name ?: c.file,
                        ).joinToString(" · ")
                        if (head.isNotBlank()) {
                            Text(head, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
                        }
                        val bodyText = c.text ?: c.before ?: c.path ?: c.folder
                        if (!bodyText.isNullOrBlank()) {
                            Text(
                                bodyText.take(600),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 8,
                            )
                        }
                    }
                }
                Divider()
            }
        }
    }
}

// ==========================================================================
// Host terminals (docs/CONTRACT_CARDS.md §5.8)
// ==========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PluginTerminalsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    var showNew by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<TerminalRow?>(null) }
    var deleteTarget by remember { mutableStateOf<TerminalRow?>(null) }

    if (showSettings) {
        TerminalSettingsDialog(vm) { showSettings = false }
    }

    if (showNew) {
        NameDialog(
            "New host terminal",
            "Title (optional)",
            "",
            "Create",
            allowBlank = true,
            onCancel = { showNew = false },
        ) { title ->
            showNew = false
            vm.createPluginTerminal(title)
        }
    }
    renameTarget?.let { t ->
        NameDialog("Rename terminal", "Title", t.title, onCancel = { renameTarget = null }) { title ->
            renameTarget = null
            vm.renamePluginTerminal(t.id, title)
        }
    }
    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete terminal?") },
            text = { Text("“" + t.title.ifBlank { t.id } + "” and its shell will be closed on the host.") },
            confirmButton = {
                TextButton(onClick = { deleteTarget = null; vm.deletePluginTerminal(t.id) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Host terminals", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { vm.closePluginTerminals() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if ("terminals" in state.capabilities) {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Terminal settings")
                        }
                    }
                    IconButton(onClick = { vm.loadPluginTerminals() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(
                        onClick = { showNew = true },
                        enabled = state.pluginTerminalsAvailable && state.pluginTerminalEnabled,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "New terminal")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if ("terminals" !in state.capabilities) {
                Text(
                    "Host terminals aren't available on this host (plugin capability missing).",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            val active = state.pluginTerminal
            if (active != null) {
                PluginTerminalView(state, vm, active)
                return@Column
            }
            state.pluginTerminalsReason?.let { reason ->
                Text(
                    reason,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (!state.pluginTerminalsLoading && !state.pluginTerminalsAvailable) {
                Text(
                    "Terminals are off or unsupported on the host.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.pluginTerminalsLoading && state.pluginTerminals.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            if (!state.pluginTerminalsLoading && state.pluginTerminals.isEmpty() && state.pluginTerminalsAvailable) {
                Text(
                    "No host terminals yet — tap + to open one. (The Terminal screen in the menu runs single shell.exec commands.)",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.pluginTerminals, key = { it.id }) { t ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            modifier = Modifier.weight(1f).clickable { vm.openPluginTerminal(t) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                (if (t.exited) "⏹ " else "● ") + t.title.ifBlank { t.id },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                            val meta = listOfNotNull(
                                t.root.takeIf { it.isNotBlank() },
                                "${t.cols}×${t.rows}",
                                if (t.exited) "exit " + (t.exitCode?.toString() ?: "?") else "running",
                                fmtEpoch(t.created).takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        Box {
                            var menu by remember(t.id) { mutableStateOf(false) }
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Terminal menu")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Rename…") }, onClick = { menu = false; renameTarget = t })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleteTarget = t })
                            }
                        }
                    }
                    Divider()
                }
            }
        }
    }
}

@Composable
private fun PluginTerminalView(state: ConduitUiState, vm: ConduitViewModel, t: TerminalRow) {
    var input by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val cellW = remember(density) { with(density) { 8.dp.toPx() }.coerceAtLeast(1f) }
    val cellH = remember(density) { with(density) { 16.dp.toPx() }.coerceAtLeast(1f) }
    var viewCols by remember(t.id) { mutableStateOf(t.cols.coerceIn(2, 500)) }
    var viewRows by remember(t.id) { mutableStateOf(t.rows.coerceIn(2, 200)) }
    var sentCols by remember(t.id) { mutableStateOf(0) }
    var sentRows by remember(t.id) { mutableStateOf(0) }
    LaunchedEffect(state.pluginTerminalOutput.length) { scroll.animateScrollTo(scroll.maxValue) }
    // The socket documents {type:"resize", cols, rows}: keep the host PTY matched to the view width.
    LaunchedEffect(viewCols, viewRows, state.pluginTerminalConnected, t.id) {
        if (state.pluginTerminalConnected && viewCols > 0 && viewRows > 0 &&
            (viewCols != sentCols || viewRows != sentRows)
        ) {
            vm.resizePluginTerminal(viewCols, viewRows)
            sentCols = viewCols
            sentRows = viewRows
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.closePluginTerminal() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back to terminals")
            }
            Column(Modifier.weight(1f)) {
                Text(t.title.ifBlank { t.id }, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                val status = if (state.pluginTerminalExited) "exit " + (state.pluginTerminalExitCode?.toString() ?: "?")
                else if (state.pluginTerminalConnected) "connected" else "disconnected"
                Text(
                    status + " · " + t.root,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            TextButton(onClick = { vm.sendPluginTerminalCtrlC() }) { Text("^C") }
            TextButton(onClick = { vm.clearPluginTerminalOutput() }) { Text("Clear") }
        }
        if (!state.pluginTerminalConnected && !state.pluginTerminalsReason.isNullOrBlank()) {
            Text(
                state.pluginTerminalsReason ?: "",
                modifier = Modifier.padding(horizontal = 12.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged { size ->
                    val cols = (size.width / cellW).toInt().coerceIn(20, 500)
                    val rows = (size.height / cellH).toInt().coerceIn(5, 200)
                    if (cols != viewCols) viewCols = cols
                    if (rows != viewRows) viewRows = rows
                }
                .verticalScroll(scroll).padding(8.dp),
        ) {
            Text(
                state.pluginTerminalOutput.ifEmpty { "(no output yet)" },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("send to terminal") },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    vm.sendPluginTerminalInput(input)
                    input = ""
                }),
            )
            IconButton(onClick = {
                vm.sendPluginTerminalInput(input)
                input = ""
            }) {
                Icon(Icons.Filled.Send, contentDescription = "Send")
            }
        }
    }
}
