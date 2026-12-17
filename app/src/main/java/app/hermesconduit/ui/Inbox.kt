package app.hermesconduit.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.FEED_PUSH_SETTINGS
import app.hermesconduit.model.Feed
import app.hermesconduit.model.FeedListener
import app.hermesconduit.model.FeedReport
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun feedFmt(ts: Double?): String {
    if (ts == null || ts <= 0) return ""
    return java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date((ts * 1000).toLong()))
}

private fun severityColor(severity: String): androidx.compose.ui.graphics.Color = when (severity) {
    "critical" -> androidx.compose.ui.graphics.Color(0xFFC62828)
    "warning" -> androidx.compose.ui.graphics.Color(0xFFEF6C00)
    else -> androidx.compose.ui.graphics.Color(0xFF757575)
}

private fun openHttpUrl(ctx: android.content.Context, url: String) {
    val u = url.trim()
    if (!u.startsWith("http://") && !u.startsWith("https://")) return
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
    } catch (_: ActivityNotFoundException) {
    } catch (_: Exception) {
    }
}

@Composable
private fun FeedBanner(text: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp)) {
            Text(
                text,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            TextButton(onClick = onDismiss) { Text("✕") }
        }
    }
}

/**
 * Inbox screen (docs/CONTRACT_TASKS_FEEDS.md §7): conduit_push feeds, gated on the `feeds`
 * capability (`inbox.list` is -32601 on this host, so there is no scheduled-jobs half).
 *
 * Feeds page: All unread row, pinned feeds, folders (group, case-insensitive), loose feeds,
 * muted section; per-feed menu (mark all read, unread only, pin/unpin, mute/unmute, delete);
 * New Feed dialog. Reports page: unread-first list for a feed or All unread, unread-only filter,
 * Mark all read, load more by `next` cursor, per-row read/unread toggle. Report detail renders
 * title/severity/time/feed/body (Markdown) + http(s) links and marks read on open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InboxScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val report = state.feedReport
    val feedsCap = "feeds" in state.capabilities
    val inReports = state.feedView == "reports"
    var newFeedOpen by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Feed?>(null) }
    var listenerOpen by remember { mutableStateOf(false) }
    // Set once PUT /feeds/listener answers 403 (owner-only): controls disable, error stays shown.
    var listenerLocked by remember { mutableStateOf(false) }
    var rotateTarget by remember { mutableStateOf<Feed?>(null) }
    var rotatedFeed by remember { mutableStateOf<Feed?>(null) }
    var settingsTarget by remember { mutableStateOf<Feed?>(null) }
    // Report filter fields live in Compose remember (ConduitUiState ctor slots are capped); the
    // ViewModel mirrors them for paging and resets on open/close.
    var severityFilter by remember(inReports, state.feedReportsFeedId) { mutableStateOf<String?>(null) }
    var queryText by remember(inReports, state.feedReportsFeedId) { mutableStateOf("") }
    val reportsFeed = state.feedReportsFeedId?.let { id -> state.feeds.firstOrNull { it.id == id } }
    val title = when {
        report != null -> "Report"
        inReports -> reportsFeed?.name ?: "All unread"
        else -> "Inbox"
    }
    val onBack: () -> Unit = {
        when {
            report != null -> vm.closeFeedReport()
            inReports -> vm.closeFeedReports()
            else -> vm.closeInbox()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (inReports && report == null) {
                        TextButton(onClick = { vm.markAllFeedsRead(state.feedReportsFeedId) }) { Text("Mark all read") }
                    }
                    if (!inReports && report == null && feedsCap) {
                        IconButton(onClick = { newFeedOpen = true }) {
                            Icon(Icons.Filled.Add, contentDescription = "New feed")
                        }
                    }
                    IconButton(onClick = {
                        vm.loadFeeds()
                        if (inReports) vm.loadFeedReports(reset = true)
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.feedError?.let { err -> FeedBanner(err) { vm.clearFeedError() } }
            if (!feedsCap) {
                Text(
                    "Inbox isn't available on this host (the feeds plugin capability is missing).",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            when {
                report != null -> ReportDetailPane(report, state, vm) { vm.setFeedReportRead(report, !report.read) }
                inReports -> ReportsPane(
                    state = state,
                    vm = vm,
                    severity = severityFilter,
                    query = queryText,
                    onQueryChange = { queryText = it },
                    onSeverityChange = { sev ->
                        severityFilter = sev
                        vm.setFeedReportsFilters(sev, queryText)
                    },
                    onSearch = { vm.setFeedReportsFilters(severityFilter, queryText) },
                )
                else -> FeedsPane(
                    state = state,
                    vm = vm,
                    onNewFeed = { newFeedOpen = true },
                    onDelete = { deleteTarget = it },
                    onOpenListener = { listenerOpen = true },
                    onSettings = { settingsTarget = it },
                    onRotate = { rotateTarget = it },
                )
            }
        }
    }
    if (newFeedOpen) NewFeedDialog(state, vm) { newFeedOpen = false }
    if (listenerOpen && state.feedListener != null) {
        ListenerDialog(
            state = state,
            vm = vm,
            locked = listenerLocked,
            onLock = { listenerLocked = true },
            onClose = { listenerOpen = false },
        )
    }
    rotateTarget?.let { f ->
        RotateConfirmDialog(
            feed = f,
            busy = state.feedBusy,
            onConfirm = { keepOld ->
                rotateTarget = null
                vm.rotateFeed(f.id, keepOld) { updated, _ ->
                    if (updated != null) rotatedFeed = updated
                }
            },
            onClose = { rotateTarget = null },
        )
    }
    rotatedFeed?.let { f ->
        RotatedTokenDialog(feed = f) { rotatedFeed = null }
    }
    settingsTarget?.let { f ->
        FeedSettingsDialog(feed = f, state = state, vm = vm) { settingsTarget = null }
    }
    deleteTarget?.let { f ->
        AlertDialog(
            onDismissRequest = { if (!state.feedBusy) deleteTarget = null },
            title = { Text("Delete feed?") },
            text = { Text("“${f.name}” and its reports will be deleted. Scripts using its token will get “this feed was deleted”.") },
            confirmButton = {
                TextButton(
                    enabled = !state.feedBusy,
                    onClick = {
                        deleteTarget = null
                        vm.deleteFeed(f.id)
                    },
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ListenerCard(listener: FeedListener, onConfigure: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Feed listener",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(listenerLine(listener) + " · state: ${listener.state}", style = MaterialTheme.typography.bodySmall)
            Text(
                "enabled: ${listener.enabled} · port: ${listener.port} · bind: ${listener.bind} · host: ${listener.host}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
        TextButton(onClick = onConfigure) { Text("Configure") }
    }
}

@Composable
private fun FeedsPane(
    state: ConduitUiState,
    vm: ConduitViewModel,
    onNewFeed: () -> Unit,
    onDelete: (Feed) -> Unit,
    onOpenListener: () -> Unit,
    onSettings: (Feed) -> Unit,
    onRotate: (Feed) -> Unit,
) {
    val feeds = state.feeds
    val listener = state.feedListener
    if (state.feedsLoading && feeds.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            listener?.let { ListenerCard(it, onOpenListener); Divider() }
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
        }
        return
    }
    if (feeds.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            listener?.let { ListenerCard(it, onOpenListener); Divider() }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { vm.openFeedReports(null, unreadOnly = true) }
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("All unread", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.openFeedReports(null, unreadOnly = true) }) { Text("Search") }
            }
            Divider()
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No feeds yet.", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "A feed is an inbox your scripts post reports to. Create one, then POST to its address with its token.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onNewFeed) { Text("New Feed") }
            }
        }
        return
    }
    val active = feeds.filter { !it.muted }
    val muted = feeds.filter { it.muted }
    val pinned = active.filter { it.pinned }.sortedBy { it.name.lowercase() }
    val loose = active.filter { !it.pinned && it.group.isBlank() }.sortedBy { it.name.lowercase() }
    val groups = active.filter { !it.pinned && it.group.isNotBlank() }
        .groupBy { it.group.lowercase() }
        .toSortedMap()
    val totalUnread = feeds.sumOf { it.unread }
    val totalCritical = feeds.sumOf { it.criticalUnread }

    LazyColumn(Modifier.fillMaxSize()) {
        listener?.let { l ->
            item(key = "listener-card") {
                ListenerCard(l, onOpenListener)
                Divider()
            }
        }
        item(key = "all-unread") {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { vm.openFeedReports(null, unreadOnly = true) }
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (totalCritical > 0) {
                    Text("●", color = severityColor("critical"), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    "All unread",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (totalUnread > 0) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                )
                if (totalUnread > 0) {
                    Text("$totalUnread", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                }
                TextButton(onClick = { vm.markAllFeedsRead(null) }) { Text("Mark all read") }
            }
            Divider()
        }
        if (pinned.isNotEmpty()) {
            item(key = "sec-pinned") { FeedSectionHeader("Pinned") }
            items(pinned, key = { "feed-${it.id}" }) { f ->
                FeedRow(f, state, vm, onDelete, onSettings, onRotate); Divider()
            }
        }
        for ((g, list) in groups) {
            val label = list.firstOrNull()?.group ?: g
            item(key = "sec-g-$g") { FeedSectionHeader(label) }
            items(list.sortedBy { it.name.lowercase() }, key = { "feed-${it.id}" }) { f ->
                FeedRow(f, state, vm, onDelete, onSettings, onRotate); Divider()
            }
        }
        if (loose.isNotEmpty()) {
            if (pinned.isNotEmpty() || groups.isNotEmpty()) item(key = "sec-loose") { FeedSectionHeader("Feeds") }
            items(loose, key = { "feed-${it.id}" }) { f ->
                FeedRow(f, state, vm, onDelete, onSettings, onRotate); Divider()
            }
        }
        if (muted.isNotEmpty()) {
            item(key = "sec-muted") { FeedSectionHeader("Muted") }
            items(muted.sortedBy { it.name.lowercase() }, key = { "feed-${it.id}" }) { f ->
                FeedRow(f, state, vm, onDelete, onSettings, onRotate); Divider()
            }
        }
        item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
    }
}

private fun listenerLine(l: FeedListener): String = when (l.state) {
    "listening" -> "listening on :${l.port} (${l.bind})"
    "taken" -> "port ${l.port} is taken by another program"
    else -> if (l.enabled) "starting on :${l.port}" else "off"
}

@Composable
private fun FeedSectionHeader(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun FeedRow(
    feed: Feed,
    state: ConduitUiState,
    vm: ConduitViewModel,
    onDelete: (Feed) -> Unit,
    onSettings: (Feed) -> Unit,
    onRotate: (Feed) -> Unit,
) {
    var menu by remember(feed.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { vm.openFeedReports(feed.id) }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (feed.criticalUnread > 0) {
            Text("●", color = severityColor("critical"), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                (if (feed.pinned) "📌 " else "") + feed.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (feed.unread > 0) FontWeight.Bold else FontWeight.Normal,
                maxLines = 2,
            )
            val meta = buildList {
                if (feed.unread > 0) add("${feed.unread} unread") else add("no unread")
                if (feed.reports > 0) add("${feed.reports} reports")
                feed.latest?.title?.takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (feed.unread > 0) {
            Text("${feed.unread}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(4.dp))
        }
        IconButton(onClick = { menu = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Feed menu")
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Mark all read") },
                onClick = { menu = false; vm.markAllFeedsRead(feed.id) },
            )
            DropdownMenuItem(
                text = { Text("Unread only") },
                onClick = { menu = false; vm.openFeedReports(feed.id, unreadOnly = true) },
            )
            DropdownMenuItem(
                text = { Text(if (feed.pinned) "Unpin" else "Pin") },
                onClick = {
                    menu = false
                    vm.updateFeed(feed.id, buildJsonObject { put("pinned", !feed.pinned) })
                },
            )
            DropdownMenuItem(
                text = { Text(if (feed.muted) "Unmute" else "Mute") },
                onClick = {
                    menu = false
                    vm.updateFeed(feed.id, buildJsonObject { put("muted", !feed.muted) })
                },
            )
            DropdownMenuItem(
                text = { Text("Settings…") },
                onClick = {
                    menu = false
                    onSettings(feed)
                },
            )
            DropdownMenuItem(
                text = { Text("Rotate token…") },
                onClick = {
                    menu = false
                    onRotate(feed)
                },
            )
            DropdownMenuItem(
                text = { Text("Delete…") },
                onClick = {
                    menu = false
                    onDelete(feed)
                },
            )
        }
    }
}

@Composable
private fun ReportsPane(
    state: ConduitUiState,
    vm: ConduitViewModel,
    severity: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    onSeverityChange: (String?) -> Unit,
    onSearch: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val sevs = listOf(null to "Any", "info" to "Info", "warning" to "Warning", "critical" to "Critical")
            for ((value, label) in sevs) {
                val selected = severity == value
                TextButton(onClick = { onSeverityChange(value) }) {
                    Text(
                        (if (selected) "● " else "") + label,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Search reports (q)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSearch) { Text("Search") }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { vm.toggleFeedReportsUnread() }) {
                Text(
                    (if (state.feedReportsUnreadOnly) "☑ " else "☐ ") + "Unread only",
                    color = if (state.feedReportsUnreadOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Divider()
        if (state.feedReportsLoading && state.feedReports.isEmpty()) {
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            return@Column
        }
        if (state.feedReports.isEmpty()) {
            Text(
                when {
                    severity != null || query.isNotBlank() -> "No matching reports."
                    state.feedReportsUnreadOnly -> "No unread reports."
                    else -> "No reports yet."
                },
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.feedReports, key = { it.id }) { r ->
                ReportRow(r) { vm.openFeedReport(r) }
                Divider()
            }
            if (state.feedReportsNext != null) {
                item(key = "more") {
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.Center) {
                        if (state.feedReportsMore) {
                            CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp))
                        } else {
                            TextButton(onClick = { vm.loadFeedReports(reset = false) }) { Text("Load more") }
                        }
                    }
                }
            }
            item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ReportRow(r: FeedReport, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text("●", color = severityColor(r.severity), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                r.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (r.read) FontWeight.Normal else FontWeight.Bold,
                maxLines = 2,
            )
            val meta = listOfNotNull(
                r.feedName ?: "Feed",
                r.severity.takeIf { it != "info" },
                feedFmt(r.at).takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (r.body.isNotBlank()) {
                Text(
                    r.body.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun ReportDetailPane(r: FeedReport, state: ConduitUiState, vm: ConduitViewModel, onToggleRead: () -> Unit) {
    val ctx = LocalContext.current
    val codeBg = MaterialTheme.colorScheme.surface
    val linkColor = MaterialTheme.colorScheme.primary
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "head") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("●", color = severityColor(r.severity), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        listOfNotNull(
                            r.severity,
                            r.feedName ?: "Feed",
                            feedFmt(r.at).takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(r.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onToggleRead, enabled = !state.feedBusy) {
                        Text(if (r.read) "Mark unread" else "Mark read")
                    }
                }
            }
            Divider()
        }
        if (r.body.isNotBlank()) {
            item(key = "body") {
                Text(
                    renderMarkdown(r.body, codeBg, linkColor),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (r.links.isNotEmpty()) {
            item(key = "links-header") {
                Text(
                    "Links",
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(r.links, key = { "link-${it.url}" }) { l ->
                TextButton(
                    onClick = { openHttpUrl(ctx, l.url) },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Text(l.title, maxLines = 2)
                }
            }
        }
        item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun NewFeedDialog(state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var push by remember { mutableStateOf("badge") }
    AlertDialog(
        onDismissRequest = { if (!state.feedBusy) onClose() },
        title = { Text("New Feed") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Push", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (p in FEED_PUSH_SETTINGS) {
                        val selected = p == push
                        TextButton(onClick = { push = p }) {
                            Text(
                                p,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.trim().isNotEmpty() && !state.feedBusy,
                onClick = { vm.createFeed(name, push) { ok -> if (ok) onClose() } },
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/**
 * Feed listener admin (`GET/PUT /feeds/listener`): status (enabled/port/bind/host/state), toggle
 * enable, edit port + bind, Save. PUT is owner-only: a 403 detail ("…answers the dashboard's
 * owner only") is shown verbatim and the controls lock for the rest of the Inbox session.
 */
@Composable
private fun ListenerDialog(
    state: ConduitUiState,
    vm: ConduitViewModel,
    locked: Boolean,
    onLock: () -> Unit,
    onClose: () -> Unit,
) {
    val l = state.feedListener ?: return
    var enabled by remember { mutableStateOf(l.enabled) }
    var portText by remember { mutableStateOf(l.port.toString()) }
    var bind by remember { mutableStateOf(l.bind) }
    var error by remember { mutableStateOf<String?>(null) }
    var savedNote by remember { mutableStateOf<String?>(null) }
    val disabled = locked || state.feedBusy
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Feed listener") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("State: ${l.state} · ${listenerLine(l)}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Host: ${l.host} · enabled: ${l.enabled} · port: ${l.port} · bind: ${l.bind}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Enabled", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it; savedNote = null },
                        enabled = !disabled,
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { c -> c.isDigit() }.take(5); savedNote = null },
                    label = { Text("Port (1024–65535)") },
                    singleLine = true,
                    enabled = !disabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Bind", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (b in listOf("auto", "local", "network")) {
                        val selected = b == bind
                        TextButton(
                            enabled = !disabled,
                            onClick = { bind = b; savedNote = null },
                        ) {
                            Text(
                                b,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
                if (locked) {
                    Text(
                        "Listener settings are owner-only; this dashboard session can view status but not change it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                savedNote?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !disabled,
                onClick = {
                    val port = portText.trim().toIntOrNull()
                    if (port == null) {
                        error = "port is 1024 to 65535"
                    } else {
                        error = null
                        vm.saveFeedListener(enabled, port, bind) { err ->
                            if (err != null) {
                                error = err
                                savedNote = null
                                if (err.contains("owner only", ignoreCase = true)) onLock()
                            } else {
                                savedNote = "Saved"
                            }
                        }
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun RotateConfirmDialog(
    feed: Feed,
    busy: Boolean,
    onConfirm: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    var keepOld by remember(feed.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Rotate token?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "“${feed.name}” gets a new token. Scripts posting with the old one will be refused unless you keep it for 24 hours.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Keep old token for 24 h", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = keepOld, onCheckedChange = { keepOld = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = { onConfirm(keepOld) }) { Text("Rotate") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } },
    )
}

/** Shows the rotated feed's new token exactly once, with Copy. Never persisted or logged. */
@Composable
private fun RotatedTokenDialog(feed: Feed, onClose: () -> Unit) {
    val clip = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("New token") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Copy this token now — it is shown once for “${feed.name}”.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        feed.token,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                feed.oldTokenUntil?.let { until ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Old token works until ${feedFmt(until)}.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (copied) {
                    Spacer(Modifier.height(6.dp))
                    Text("Copied to clipboard.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clip.setText(AnnotatedString(feed.token))
                copied = true
            }) { Text("Copy") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

/** Feed settings sheet: PATCH name/group/pinned/muted/push/keep_days/keep_reports (contract §7.3). */
@Composable
private fun FeedSettingsDialog(feed: Feed, state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    var name by remember(feed.id) { mutableStateOf(feed.name) }
    var group by remember(feed.id) { mutableStateOf(feed.group) }
    var push by remember(feed.id) { mutableStateOf(feed.push) }
    var pinned by remember(feed.id) { mutableStateOf(feed.pinned) }
    var muted by remember(feed.id) { mutableStateOf(feed.muted) }
    var keepDays by remember(feed.id) { mutableStateOf(feed.keepDays.toString()) }
    var keepReports by remember(feed.id) { mutableStateOf(feed.keepReports.toString()) }
    var error by remember(feed.id) { mutableStateOf<String?>(null) }
    val save: () -> Unit = save@{
        val n = name.trim()
        val g = group.trim()
        val kd = keepDays.trim().toIntOrNull()
        val kr = keepReports.trim().toIntOrNull()
        if (n.isEmpty()) {
            error = "A feed needs a name"
            return@save
        }
        if (kd == null || kd !in 1..365) {
            error = "keep_days is 1 to 365"
            return@save
        }
        if (kr == null || kr !in 10..50000) {
            error = "keep_reports is 10 to 50000"
            return@save
        }
        val patch = buildJsonObject {
            if (n != feed.name) put("name", n.take(60))
            if (g != feed.group) put("group", g.take(60))
            if (pinned != feed.pinned) put("pinned", pinned)
            if (muted != feed.muted) put("muted", muted)
            if (push != feed.push) put("push", push)
            if (kd != feed.keepDays) put("keep_days", kd)
            if (kr != feed.keepReports) put("keep_reports", kr)
        }
        if (patch.isEmpty()) {
            onClose()
        } else {
            error = null
            vm.updateFeedResult(feed.id, patch) { err ->
                if (err != null) error = err else onClose()
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!state.feedBusy) onClose() },
        title = { Text("Feed settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = group,
                    onValueChange = { group = it.take(60) },
                    label = { Text("Folder (group)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Push", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (p in FEED_PUSH_SETTINGS) {
                        val selected = p == push
                        TextButton(onClick = { push = p }) {
                            Text(
                                p,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pinned", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Muted", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = muted, onCheckedChange = { muted = it })
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keepDays,
                        onValueChange = { keepDays = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("Keep days") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = keepReports,
                        onValueChange = { keepReports = it.filter { c -> c.isDigit() }.take(5) },
                        label = { Text("Keep reports") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !state.feedBusy, onClick = save) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
