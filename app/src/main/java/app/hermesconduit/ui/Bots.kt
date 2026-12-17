package app.hermesconduit.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.BotDirectoryCategory
import app.hermesconduit.model.BotHolds
import app.hermesconduit.model.BotPluginState
import app.hermesconduit.model.BotProfile
import app.hermesconduit.model.BotSlug
import app.hermesconduit.model.BotStatus
import app.hermesconduit.model.BotWorkSnapshot
import app.hermesconduit.model.botStatusLine

// ------------------------------------------------------------------ helpers

private fun botFmtTime(ts: Double?): String {
    if (ts == null || ts <= 0.0) return ""
    return java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date((ts * 1000).toLong()))
}

private val BOT_COLOR_FALLBACK = listOf(
    0xFF5B8DEF.toInt(), 0xFFE07A5F.toInt(), 0xFF3D9970.toInt(),
    0xFFC77DFF.toInt(), 0xFFE6A23C.toInt(), 0xFF2EC4B6.toInt(),
)

/** `hsl(H S% L%)`, `#rrggbb`, or a stable palette colour from the name. */
internal fun botColor(spec: String, seed: String): Color {
    val s = spec.trim()
    if (s.startsWith("#")) {
        runCatching { return Color(android.graphics.Color.parseColor(s)) }
    }
    val m = Regex("hsl\\(\\s*([0-9.]+)[,\\s]+([0-9.]+)%[,\\s]+([0-9.]+)%\\s*\\)", RegexOption.IGNORE_CASE).find(s)
    if (m != null && m.groupValues.size >= 4) {
        val h = (m.groupValues[1].toFloatOrNull() ?: 0f) / 360f
        val sat = ((m.groupValues[2].toFloatOrNull() ?: 60f) / 100f).coerceIn(0f, 1f)
        val l = ((m.groupValues[3].toFloatOrNull() ?: 55f) / 100f).coerceIn(0f, 1f)
        val c = (1f - Math.abs(2f * l - 1f)) * sat
        val hp = (h * 6f).let { if (it < 0f) it + 6f else it } % 6f
        val x = c * (1f - Math.abs(hp % 2f - 1f))
        val (r1, g1, b1) = when (hp.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val mm = l - c / 2f
        return Color(
            red = (r1 + mm).coerceIn(0f, 1f),
            green = (g1 + mm).coerceIn(0f, 1f),
            blue = (b1 + mm).coerceIn(0f, 1f),
        )
    }
    return Color(BOT_COLOR_FALLBACK[Math.floorMod(seed.hashCode(), BOT_COLOR_FALLBACK.size)])
}

private fun botInitials(label: String): String {
    val parts = label.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
    }
}

@Composable
private fun BotPortrait(bot: BotProfile, avatar: String?, size: Dp = 56.dp) {
    if (avatar != null) {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            DataUrlImage(avatar, Modifier.fillMaxSize())
        }
    } else {
        Box(
            Modifier.size(size).clip(CircleShape).background(botColor(bot.shownColor, bot.name)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                botInitials(bot.displayLabel),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.36f).sp,
            )
        }
    }
}

@Composable
private fun BotStatusPill(text: String) {
    if (text.isBlank()) return
    val bg = when {
        text.contains("needs you") -> Color(0xFFE6A23C)
        else -> Color(0xFF5B8DEF)
    }
    Text(
        text,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Idle subtitle: latest-preview for the canonical chat → roster preview → description → "Bot Chat". */
private fun botSubtitle(state: ConduitUiState, bot: BotProfile): String {
    val cid = bot.canonicalSessionId
    if (cid != null) {
        val pv = state.previews[cid]
        if (pv != null && pv.text.isNotBlank()) {
            val line = pv.text.replace(Regex("\\s+"), " ").trim()
            return if (pv.role == "user") "You: " + line.take(110) else line.take(110)
        }
    }
    return bot.idleSubtitle
}

private data class BotSection(val title: String, val bots: List<BotProfile>)

/** Visible bots grouped: Pinned row first, then categories (with a categoryName), uncategorised last under Other. */
private fun botSections(bots: List<BotProfile>): List<BotSection> {
    val visible = bots.filter { !it.isHidden }
    val pinned = visible.filter { it.isPinned }
    val rest = visible.filter { !it.isPinned }
    val out = ArrayList<BotSection>()
    if (pinned.isNotEmpty()) out.add(BotSection("Pinned", pinned))
    val grouped = rest.groupBy { it.categoryName ?: "Other" }
    val names = grouped.keys.sortedWith(
        compareBy<String> { if (it == "Other") 1 else 0 }.thenBy { it.lowercase() }
    )
    for (n in names) out.add(BotSection(n, grouped[n].orEmpty()))
    return out
}

// --------------------------------------------------------------- chats strip

/**
 * Compact Bots row on the Chats screen: visible whenever the roster is non-empty (and Bot Mode
 * was supported by the gateway). Tapping "Bots" opens the full Bots Home screen.
 */
@Composable
fun BotsStrip(state: ConduitUiState, vm: ConduitViewModel) {
    val visible = state.bots.filter { !it.isHidden }
    if (!state.botsSupported || visible.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Bots", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(
                "See all",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { vm.openBots() },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (b in visible.take(20)) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { vm.openBotChat(b) }
                        .padding(vertical = 4.dp),
                ) {
                    BotPortrait(b, state.botAvatars[b.name], size = 44.dp)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        b.displayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// --------------------------------------------------------------- Bots Home

/**
 * Bots Home (docs/CONTRACT_BOTS.md §2): roster from `profiles.list` as a grid or list, pinned
 * row + categories, portrait/initials with roster colour, derived display label, status pill
 * (needs you / working / agents — from /workstreams + /waiting when those capabilities exist)
 * and idle subtitle. Tap opens the canonical Bot Chat (§3); ⋯ or long-press opens the overview.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BotsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    var showCreate by remember { mutableStateOf(false) }
    LaunchedEffect(state.botNotice) {
        if (state.botNotice != null) showCreate = false
    }
    if (showCreate) NewBotDialog(state, vm) { showCreate = false }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bots") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeBots() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { vm.setBotsView(if (state.botsView == "grid") "list" else "grid") }) {
                        Text(if (state.botsView == "grid") "List" else "Grid")
                    }
                    IconButton(onClick = { vm.loadBotRoster() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { showCreate = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "New bot")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.botNotice?.let { n ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(n, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.clearBotNotice() }) { Text("✕") }
                }
            }
            state.botOpError?.let { e ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        e,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { vm.clearBotNotice() }) { Text("✕") }
                }
            }
            state.botsError?.let { e ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        e,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { vm.loadBotRoster() }) { Text("Retry") }
                }
            }
            val visible = state.bots.filter { !it.isHidden }
            when {
                state.botsLoading && state.bots.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                !state.botsSupported && state.bots.isEmpty() -> {
                    Column(Modifier.padding(20.dp)) {
                        Text("Bots aren't available on this gateway.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Bot Mode needs a gateway that answers profiles.list.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                visible.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("No bots yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "A bot is a Hermes profile with its own memory, skills and Bot Chat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { showCreate = true }) { Text("New bot") }
                    }
                }
                else -> {
                    val sections = remember(state.bots) { botSections(state.bots) }
                    val grid = state.botsView == "grid"
                    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                        for (sec in sections) {
                            item(key = "h-" + sec.title) {
                                Text(
                                    sec.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp),
                                )
                            }
                            if (grid) {
                                val chunks = sec.bots.chunked(3)
                                items(count = chunks.size, key = { i -> "g-${sec.title}-$i" }) { i ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        for (b in chunks[i]) {
                                            BotGridCard(
                                                state = state,
                                                bot = b,
                                                modifier = Modifier.weight(1f),
                                                onOpen = { vm.openBotChat(b) },
                                                onInfo = { vm.openBotOverview(b) },
                                            )
                                        }
                                        repeat(3 - chunks[i].size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                items(sec.bots, key = { b -> "l-" + b.name }) { b ->
                                    BotListRow(
                                        state = state,
                                        bot = b,
                                        onOpen = { vm.openBotChat(b) },
                                        onInfo = { vm.openBotOverview(b) },
                                    )
                                }
                            }
                        }
                        item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotGridCard(
    state: ConduitUiState,
    bot: BotProfile,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
) {
    val status = botStatusLine(state.botStatuses[bot.name])
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier.combinedClickable(onClick = onOpen, onLongClick = onInfo),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.align(Alignment.Center)) {
                    BotPortrait(bot, state.botAvatars[bot.name], size = 56.dp)
                }
                Box(Modifier.align(Alignment.TopEnd)) {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Bot menu", modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Overview") },
                            onClick = { menu = false; onInfo() },
                        )
                        DropdownMenuItem(
                            text = { Text("Chat") },
                            onClick = { menu = false; onOpen() },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                bot.displayLabel,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                BotStatusPill(status)
            }
            Spacer(Modifier.height(3.dp))
            Text(
                botSubtitle(state, bot),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val t = botFmtTime(bot.sortActivity.takeIf { it > 0 })
            if (t.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotListRow(
    state: ConduitUiState,
    bot: BotProfile,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
) {
    val status = botStatusLine(state.botStatuses[bot.name])
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onOpen, onLongClick = onInfo)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BotPortrait(bot, state.botAvatars[bot.name], size = 44.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    bot.displayLabel,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (status.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    BotStatusPill(status)
                }
            }
            Text(
                botSubtitle(state, bot),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val t = botFmtTime(bot.sortActivity.takeIf { it > 0 })
            if (t.isNotEmpty()) {
                Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        var menu by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Bot menu")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Overview") }, onClick = { menu = false; onInfo() })
                DropdownMenuItem(text = { Text("Chat") }, onClick = { menu = false; onOpen() })
            }
        }
    }
}

@Composable
private fun NewBotDialog(state: ConduitUiState, vm: ConduitViewModel, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    val slug = BotSlug.slug(name)
    val valid = BotSlug.isValid(slug)
    AlertDialog(
        onDismissRequest = { if (!state.botBusy) onClose() },
        title = { Text("New bot") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (slug.isEmpty()) "A bot is a new Hermes profile." else "Profile id: " + slug,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (slug.isEmpty() || valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = provider,
                    onValueChange = { provider = it },
                    label = { Text("Provider (optional)") },
                    placeholder = { Text("deepseek") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model (optional)") },
                    placeholder = { Text("deepseek-flash") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "A model is pinned only when both provider and model are filled in; otherwise the new bot inherits.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.botOpError?.let { e ->
                    Spacer(Modifier.height(6.dp))
                    Text(e, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { vm.createBot(name, description, provider, model) },
                enabled = valid && !state.botBusy,
            ) {
                if (state.botBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onClose, enabled = !state.botBusy) { Text("Cancel") }
        },
    )
}

// ---------------------------------------------------------------- overview

/**
 * Bot overview (§4): roster row + `profiles.describe` details + plugin state (`/profiles/plugin`),
 * Work (`/workstreams`, cap bot-workstreams), Holds (`/directory/holds`) and the host-wide
 * directory policy (`/directory/policy`, cap bot-directory) — each shown only when its
 * capability exists and the bot's plugin answers (per-bot 404 Plugin not found → unavailable line).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotOverviewScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val name = state.botOverviewName ?: ""
    val bot = state.bots.firstOrNull { it.name == name }
    state.botDeleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { vm.cancelDeleteBot() },
            title = { Text("Delete bot?") },
            text = {
                Text(
                    "“" + target.displayLabel + "” and its profile (memory, skills, chats) will be deleted. This can't be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.cancelDeleteBot(); vm.deleteBot(target) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { vm.cancelDeleteBot() }) { Text("Cancel") } },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(bot?.displayLabel ?: name.ifBlank { "Bot" }, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { vm.closeBotOverview() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refreshBotOverview() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        if (bot == null) {
            Column(Modifier.padding(pad).padding(20.dp)) {
                Text("This bot is no longer in the roster.", style = MaterialTheme.typography.bodyMedium)
            }
            return@Scaffold
        }
        val caps = state.capabilities
        LazyColumn(Modifier.padding(pad).fillMaxSize().padding(horizontal = 14.dp)) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BotPortrait(bot, state.botAvatars[bot.name], size = 64.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(bot.displayLabel, style = MaterialTheme.typography.headlineSmall)
                            Text(
                                "profile: " + bot.name + (if (bot.isDefault) " · default" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val status = botStatusLine(state.botStatuses[bot.name])
                            if (status.isNotBlank()) {
                                Spacer(Modifier.height(3.dp))
                                BotStatusPill(status)
                            }
                        }
                    }
                    if (bot.description.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(bot.description, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { vm.openBotChat(bot) },
                        enabled = !state.botBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Chat with " + bot.displayLabel) }
                }
            }
            state.botOpError?.let { e ->
                item(key = "err") {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            e,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { vm.clearBotNotice() }) { Text("✕") }
                    }
                }
            }
            if ("bot-plugin" in caps) {
                item(key = "plugin") { BotPluginSection(state, bot, vm) }
            }
            item(key = "details") { BotDetailsSection(state, bot) }
            if ("bot-workstreams" in caps) {
                item(key = "work") { BotWorkSection(state) }
            }
            if ("bot-directory" in caps) {
                item(key = "holds") { BotHoldsSection(state) }
                item(key = "policy") { BotPolicySection(state) }
            }
            if (bot.isDeletable) {
                item(key = "delete") {
                    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)) {
                        Divider()
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { vm.askDeleteBot(bot) },
                            enabled = !state.botBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Delete bot…", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            item(key = "tail") { Spacer(Modifier.height(28.dp)) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun BotPluginSection(state: ConduitUiState, bot: BotProfile, vm: ConduitViewModel) {
    val p: BotPluginState? = state.botPlugin
    Column(Modifier.fillMaxWidth()) {
        SectionTitle("Conduit plugin")
        when {
            p == null && state.botPluginBusy -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Turning the plugin on…", style = MaterialTheme.typography.bodySmall)
            }
            p == null && (bot.isDefault || bot.name == "default") -> Text(
                "The default profile runs this dashboard's own Conduit plugin.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            p == null -> Text(
                "Plugin state isn't available for this bot.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            p.on -> Text("On — this bot's Conduit plugin routes are live.", style = MaterialTheme.typography.bodySmall)
            else -> Column {
                if (state.botPluginBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Turning the plugin on…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (p.canTurnOn) {
                    Text(
                        "Off — Work, Holds and status for this bot stay unavailable until its plugin is on.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { vm.turnOnBotPlugin(bot.name) },
                        enabled = !state.botPluginBusy,
                    ) { Text("Turn On") }
                } else {
                    Text(
                        "Off — this host can't turn it on (the profile keeps its own copy of the plugin or is managed).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun BotDetailsSection(state: ConduitUiState, bot: BotProfile) {
    val d = state.botDetails
    Column(Modifier.fillMaxWidth()) {
        SectionTitle("Details")
        if (d == null && state.botDetailsLoading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Loading bot details…", style = MaterialTheme.typography.bodySmall)
            }
            return@Column
        }
        val prov = d?.modelProvider?.takeIf { it.isNotBlank() } ?: bot.provider
        val mdl = d?.modelDefault?.takeIf { it.isNotBlank() } ?: bot.model
        Text(
            "Model: " + (if (prov.isNotBlank() && mdl.isNotBlank()) "$prov/$mdl" else mdl.ifBlank { "inherits the profile default" }),
            style = MaterialTheme.typography.bodySmall,
        )
        if (d == null) {
            Text(
                "Skills and toolsets aren't available for this bot.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (d.description.isNotBlank() && d.description != bot.description) {
            Spacer(Modifier.height(3.dp))
            Text("Description: " + d.description, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(6.dp))
        val enabledSkills = d.skills.filter { it.enabled }
        val offSkills = d.skills.filter { !it.enabled }
        Text(
            "Skills: ${enabledSkills.size} of ${d.skills.size} enabled" +
                (if (offSkills.isNotEmpty()) " · off: " + offSkills.take(8).joinToString(", ") { it.name } +
                    (if (offSkills.size > 8) " +${offSkills.size - 8}" else "") else ""),
            style = MaterialTheme.typography.bodySmall,
        )
        if (enabledSkills.isNotEmpty()) {
            Text(
                enabledSkills.take(24).joinToString(", ") { it.name } + (if (enabledSkills.size > 24) " …" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        if (d.toolsets.isNotEmpty()) {
            val on = d.toolsets.filter { it.enabled }
            Text(
                "Toolsets: " + on.joinToString(", ") { it.name.ifBlank { "?" } } +
                    (if (on.size < d.toolsets.size) " (+${d.toolsets.size - on.size} off)" else ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (d.mcpServers.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "MCP servers: " + d.mcpServers.joinToString(", ") { it.name + (if (it.enabled) "" else " (off)") },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun BotWorkSection(state: ConduitUiState) {
    val w: BotWorkSnapshot? = state.botWork
    Column(Modifier.fillMaxWidth()) {
        SectionTitle("Work")
        when {
            w == null && state.botWorkLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Loading work…", style = MaterialTheme.typography.bodySmall)
            }
            w == null -> Text(
                "Work isn't available for this bot (its Conduit plugin is off or the route failed).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Column {
                Text(
                    "Policy: ${w.policy.ifBlank { "off" }} · max running ${w.maxRunning} · resolved ${w.resolvedCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (w.policy == "off") {
                    Spacer(Modifier.height(4.dp))
                    Text("Workstreams are off for this bot.", style = MaterialTheme.typography.bodySmall)
                } else {
                    val c = w.counts
                    Text(
                        "Working ${c.working} · needs you ${c.needsYou} · ready ${c.ready} · waiting ${c.waiting} · questions ${c.questions} · background ${c.background}" +
                            (if (w.botChatAgents > 0) " · agents ${w.botChatAgents}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (w.work.isEmpty()) {
                        Text(
                            "No open work.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        for (item in w.work.take(12)) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    .padding(8.dp),
                            ) {
                                Text(
                                    "${item.ref} · ${item.kind} · ${item.status.ifBlank { "?" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (item.title.isNotBlank()) {
                                    Text(item.title, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (item.bot.isNotBlank()) {
                                    Text("with " + item.bot, style = MaterialTheme.typography.labelSmall)
                                }
                                if (item.goal.isNotBlank() && item.goal != item.title) {
                                    Text(
                                        item.goal,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (item.approvalCommand != null || item.approvalDescription != null) {
                                    Text(
                                        "Approval: " + (item.approvalDescription ?: "") +
                                            (if (item.approvalCommand != null) " · " + item.approvalCommand else ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (item.error.isNotBlank()) {
                                    Text(item.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                                if (item.result.isNotBlank()) {
                                    Text(
                                        item.result,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val doing = item.checklist.firstOrNull { it.state == "doing" }
                                    ?: item.checklist.lastOrNull { it.state == "done" }
                                if (doing != null && doing.step.isNotBlank()) {
                                    Text("Step: " + doing.step, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (w.work.size > 12) {
                            Text("+${w.work.size - 12} more", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(
                        "Read-only here — act on work from the bot's chat or the host.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BotHoldsSection(state: ConduitUiState) {
    val h: BotHolds? = state.botHolds
    Column(Modifier.fillMaxWidth()) {
        SectionTitle("Holds")
        when {
            h == null && state.botHoldsLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Loading holds…", style = MaterialTheme.typography.bodySmall)
            }
            h == null -> Text(
                "Holds aren't available for this bot (its Conduit plugin is off or the route failed).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Column {
                if (h.entries.isEmpty()) {
                    Text(
                        "No holds — this bot hasn't listed anything it keeps or can get.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    for (e in h.entries.take(40)) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(e.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (e.sensitive) {
                                    Text(
                                        "sensitive",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Text(
                                listOf(
                                    e.categoryName.ifBlank { e.category },
                                    e.relation,
                                    "visibility: " + e.visibilityLevel,
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (e.summary.isNotBlank()) {
                                Text(
                                    e.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val tags = listOfNotNull(
                                if (e.needsConfirmation) "needs confirmation" else null,
                                e.flag?.takeIf { it.isNotBlank() },
                            )
                            if (tags.isNotEmpty()) {
                                Text(tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = Color(0xFFE6A23C))
                            }
                            if (e.state.isNotBlank()) {
                                Text(e.state, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (h.entries.size > 40) {
                        Text("+${h.entries.size - 40} more (limit ${h.limit})", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text(
                    "Metadata only — finding an entry gives the bot nothing; contents move only through asks.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun BotPolicySection(state: ConduitUiState) {
    val p = state.botPolicy
    Column(Modifier.fillMaxWidth()) {
        SectionTitle("Directory policy (host-wide)")
        when {
            p == null && state.botPolicyLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Loading policy…", style = MaterialTheme.typography.bodySmall)
            }
            p == null -> Text(
                "Policy isn't available from this host.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Column {
                for (c in p.categories) {
                    PolicyLine(c)
                }
                Text(
                    "Read-only here — edit the directory policy on the host.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun PolicyLine(c: BotDirectoryCategory) {
    val same = c.level == c.defaultLevel
    Text(
        c.name.ifBlank { c.category } + " — " + c.level + (if (!same) " (default ${c.defaultLevel})" else "") +
            (if (c.sensitive) " · sensitive" else "") +
            (if (c.level == "selected" && c.bots.isNotEmpty()) " [" + c.bots.joinToString(", ") + "]" else ""),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}
