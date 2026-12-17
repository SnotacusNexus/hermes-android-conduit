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
import androidx.compose.ui.platform.LocalContext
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
                inReports -> ReportsPane(state, vm)
                else -> FeedsPane(state, vm, onNewFeed = { newFeedOpen = true }, onDelete = { deleteTarget = it })
            }
        }
    }
    if (newFeedOpen) NewFeedDialog(state, vm) { newFeedOpen = false }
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
private fun FeedsPane(
    state: ConduitUiState,
    vm: ConduitViewModel,
    onNewFeed: () -> Unit,
    onDelete: (Feed) -> Unit,
) {
    val feeds = state.feeds
    if (state.feedsLoading && feeds.isEmpty()) {
        CircularProgressIndicator(modifier = Modifier.padding(24.dp))
        return
    }
    if (feeds.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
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
            items(pinned, key = { "feed-${it.id}" }) { f -> FeedRow(f, state, vm, onDelete); Divider() }
        }
        for ((g, list) in groups) {
            val label = list.firstOrNull()?.group ?: g
            item(key = "sec-g-$g") { FeedSectionHeader(label) }
            items(list.sortedBy { it.name.lowercase() }, key = { "feed-${it.id}" }) { f -> FeedRow(f, state, vm, onDelete); Divider() }
        }
        if (loose.isNotEmpty()) {
            if (pinned.isNotEmpty() || groups.isNotEmpty()) item(key = "sec-loose") { FeedSectionHeader("Feeds") }
            items(loose, key = { "feed-${it.id}" }) { f -> FeedRow(f, state, vm, onDelete); Divider() }
        }
        if (muted.isNotEmpty()) {
            item(key = "sec-muted") { FeedSectionHeader("Muted") }
            items(muted.sortedBy { it.name.lowercase() }, key = { "feed-${it.id}" }) { f -> FeedRow(f, state, vm, onDelete); Divider() }
        }
        state.feedListener?.let { l ->
            item(key = "listener") {
                Text(
                    "Feed listener: " + listenerLine(l),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
private fun FeedRow(feed: Feed, state: ConduitUiState, vm: ConduitViewModel, onDelete: (Feed) -> Unit) {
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
private fun ReportsPane(state: ConduitUiState, vm: ConduitViewModel) {
    Column(Modifier.fillMaxSize()) {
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
                if (state.feedReportsUnreadOnly) "No unread reports." else "No reports yet.",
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
