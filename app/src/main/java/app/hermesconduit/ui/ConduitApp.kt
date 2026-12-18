package app.hermesconduit.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import java.util.Locale
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.font.FontFamily
import app.hermesconduit.ApprovalRequest
import app.hermesconduit.ClarifyRequest
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import app.hermesconduit.phone.PhoneSync
import app.hermesconduit.call.CallState
import app.hermesconduit.call.HermesCalls
import java.text.SimpleDateFormat
import java.util.Date
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import app.hermesconduit.PreviewPayload
import app.hermesconduit.FsFile
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.hermesconduit.AppLock
import app.hermesconduit.BuildConfig
import app.hermesconduit.AttachmentTooLargeException
import app.hermesconduit.MediaIntake
import app.hermesconduit.ConduitUiState
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.data.AaShortcut
import androidx.biometric.BiometricManager
import androidx.compose.material.icons.filled.Lock
import app.hermesconduit.CronJob
import app.hermesconduit.McpServer
import app.hermesconduit.ProfileInfo
import app.hermesconduit.ProjectInfo
import app.hermesconduit.SkillCategory
import app.hermesconduit.Toolset
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.model.ChatMessage
import app.hermesconduit.model.CardAction
import app.hermesconduit.model.RichCard
import app.hermesconduit.model.RichDiff
import app.hermesconduit.model.ReviewMarkEntry
import app.hermesconduit.model.ReviewRound
import app.hermesconduit.model.cardsAvailable
import app.hermesconduit.model.latestLiveRows
import app.hermesconduit.model.LatestPreview
import app.hermesconduit.model.LiveStep
import app.hermesconduit.model.SessionRow
import app.hermesconduit.model.parsePageDirective
import app.hermesconduit.model.stripPageDirectiveText
import app.hermesconduit.model.LivePresentation
import androidx.compose.runtime.key
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ConduitApp(vm: ConduitViewModel, onRequestUnlock: () -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val dark = when (state.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    // Status/nav bar match the iOS backdrop base instead of the platform's light window.
    val rootView = LocalView.current
    SideEffect {
        val window = (ctx as? android.app.Activity)?.window ?: return@SideEffect
        val base = if (dark) ConduitColors.BackdropDark.toArgb() else ConduitColors.BackdropLight.toArgb()
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = base
            window.navigationBarColor = base
        }
        val bars = WindowCompat.getInsetsController(window, rootView)
        bars.isAppearanceLightStatusBars = !dark
        bars.isAppearanceLightNavigationBars = !dark
    }
    val dynamic = Appearance.dynamicColor && Build.VERSION.SDK_INT >= 31
    val scheme = when {
        dynamic && dark -> dynamicDarkColorScheme(ctx)
        dynamic -> dynamicLightColorScheme(ctx)
        // iOS Conduit tokens (Theme.swift) — accent choice, amber default, backdrop base, shapes.
        else -> conduitColorScheme(dark, Appearance.accentChoice)
    }
    val accent = if (dynamic) scheme.primary else Appearance.accentChoice.accent(dark)
    MaterialTheme(colorScheme = scheme, typography = ConduitTypography, shapes = ConduitShapes) {
        ConduitBackdrop(dark = dark, accent = accent) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent) {
            if (locked) {
                AppLockScreen(onRequestUnlock)
                return@Surface
            }
            state.muteTarget?.let { target ->
                MuteDialog(target, onCancel = { vm.cancelMute() }) { muteS -> vm.setChatMuted(target, muteS) }
            }
            // Live Page / artifact previews are global so both chat directives and the page list use them.
            state.pagePreview?.let { p ->
                PreviewDialog(p, state.pagePreviewLoading, sandboxed = true, vm = vm) { vm.closePagePreview() }
            }
            state.mediaDataUrl?.let { url -> ImageViewerDialog(url) { vm.closeMedia() } }
            state.surfacesExtras.artifactMedia?.let { m ->
                ArtifactMediaDialog(m, vm) { vm.closeArtifactMedia() }
            }
            when {
                !state.connected -> ConnectionScreen(state, vm)
                state.showCron -> CronScreen(state, vm)
                state.showMcp -> McpScreen(state, vm)
                state.showProfiles -> ProfilesScreen(state, vm)
                state.showSkills -> SkillsScreen(state, vm)
                state.showTools -> ToolsScreen(state, vm)
                state.showTerminal -> TerminalScreen(state, vm)
                state.showPluginTerminals -> PluginTerminalsScreen(state, vm)
                state.showFiles -> FilesScreen(state, vm)
                state.showArtifacts -> ArtifactsScreen(state, vm)
                state.showPages -> PagesScreen(state, vm)
                state.showWorkspace -> WorkspaceScreen(state, vm)
                state.localLive.show -> LocalLiveScreen(state, vm)
                state.showPulse -> PulseScreen(state, vm)
                state.showTasks -> TasksScreen(state, vm)
                state.showInbox -> InboxScreen(state, vm)
                state.extrasPanels.showWaiting -> WaitingScreen(state, vm)
                state.extrasPanels.showMemory -> MemoryPersonalityScreen(state, vm)
                state.extrasPanels.showEventRoutes -> EventRoutesScreen(state, vm)
                state.extrasPanels.showVehicle -> VehicleScreen(state, vm)
                state.rooms.openRoomId != null -> RoomChatScreen(state, vm)
                state.rooms.showRooms -> RoomsScreen(state, vm)
                state.botOverviewName != null -> BotOverviewScreen(state, vm)
                state.showBots -> BotsScreen(state, vm)
                state.voice.history.show -> VoiceHistoryScreen(state, vm)
                state.voice.show -> VoiceScreen(state, vm)
                state.showSettings -> SettingsScreen(state, vm)
                state.showProjects -> ProjectsScreen(state, vm)
                // Wide windows (tablet / unfolded foldable): two-pane chats list + chat. Phones keep the stack.
                LocalConfiguration.current.screenWidthDp >= 600 -> TwoPaneMain(state, vm)
                state.current != null -> ChatScreen(state, vm)
                else -> SessionsScreen(state, vm)
            }
        }
        }
    }
}

@Composable
private fun TwoPaneMain(state: ConduitUiState, vm: ConduitViewModel) {
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(0.42f).fillMaxHeight()) {
            SessionsScreen(state, vm)
        }
        VerticalDivider(Modifier.fillMaxHeight())
        Box(Modifier.weight(0.58f).fillMaxHeight()) {
            if (state.current != null) {
                ChatScreen(state, vm)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Pick a chat", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Select a conversation on the left, or start a new one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var showHeaders by remember { mutableStateOf(false) }
    if (showHeaders) {
        ExtraHeadersDialog(vm.extraHeadersText(), onDismiss = { showHeaders = false }) { text ->
            vm.setExtraHeaders(text)
            toastMsg(ctx, "Extra headers saved — they apply when you connect")
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Hermes Conduit", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text("Connect to your Hermes dashboard", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = state.baseUrl,
            onValueChange = vm::setBaseUrl,
            label = { Text("Dashboard URL") },
            placeholder = { Text("https://hermes.example.com") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.username,
            onValueChange = vm::setUsername,
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.password,
            onValueChange = vm::setPassword,
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.token,
            onValueChange = vm::setToken,
            label = { Text("API token (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showHeaders = true }) { Text("Extra headers (Cloudflare Access…)") }
            if (state.baseUrl.isNotBlank()) {
                TextButton(onClick = {
                    clip.setText(AnnotatedString(conduitSetupLink(state.baseUrl, state.username)))
                    toastMsg(ctx, "Setup link copied")
                }) { Text("Copy setup link") }
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { vm.connect() },
            enabled = !state.connecting && state.baseUrl.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.size(8.dp))
            }
            Text(if (state.connecting) "Connecting…" else "Connect")
        }
        state.error?.let { err ->
            Spacer(Modifier.height(16.dp))
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(ShortcutBus.searchFocusPending) {
        if (ShortcutBus.searchFocusPending) {
            ShortcutBus.searchFocusPending = false
            runCatching { searchFocus.requestFocus() }
            keyboard?.show()
        }
    }
    state.renameTarget?.let { target ->
        RenameDialog(target, onCancel = { vm.cancelRename() }) { title -> vm.renameSession(target, title) }
    }
    state.deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { vm.cancelDelete() },
            title = { Text("Delete chat?") },
            text = { Text("“" + target.title.ifBlank { "(untitled)" } + "” and its messages will be deleted for good.") },
            confirmButton = {
                TextButton(onClick = { vm.cancelDelete(); vm.deleteSession(target) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { vm.cancelDelete() }) { Text("Cancel") } },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chats") },
                actions = {
                    IconButton(onClick = { vm.loadSessions() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        for ((key, label) in listOf("system" to "Theme: System", "light" to "Theme: Light", "dark" to "Theme: Dark")) {
                            DropdownMenuItem(
                                text = { Text((if (state.theme == key) "✓ " else "  ") + label) },
                                onClick = { menu = false; vm.setTheme(key) },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Scheduled jobs") },
                            onClick = { menu = false; vm.openCron() },
                        )
                        DropdownMenuItem(
                            text = { Text("MCP servers") },
                            onClick = { menu = false; vm.openMcp() },
                        )
                        DropdownMenuItem(
                            text = { Text("Profiles") },
                            onClick = { menu = false; vm.openProfiles() },
                        )
                        DropdownMenuItem(
                            text = { Text("Skills") },
                            onClick = { menu = false; vm.openSkills() },
                        )
                        DropdownMenuItem(
                            text = { Text("Tools") },
                            onClick = { menu = false; vm.openTools() },
                        )
                        DropdownMenuItem(
                            text = { Text("Terminal") },
                            onClick = { menu = false; vm.openTerminal() },
                        )
                        DropdownMenuItem(
                            text = { Text("Files") },
                            onClick = { menu = false; vm.openFiles() },
                        )
                        DropdownMenuItem(
                            text = { Text("Projects") },
                            onClick = { menu = false; vm.openProjects() },
                        )
                        if ("artifacts" in state.capabilities || "artifact-pins" in state.capabilities) {
                            DropdownMenuItem(
                                text = { Text("Artifacts") },
                                onClick = { menu = false; vm.openArtifacts() },
                            )
                        }
                        if ("pages" in state.capabilities) {
                            DropdownMenuItem(
                                text = { Text("Live Pages") },
                                onClick = { menu = false; vm.openPages() },
                            )
                        }
                        if ("workspace-files" in state.capabilities || "workspace-git" in state.capabilities ||
                            "review-changes" in state.capabilities
                        ) {
                            DropdownMenuItem(
                                text = { Text("Workspace") },
                                onClick = { menu = false; vm.openWorkspace() },
                            )
                        }
                        if ("terminals" in state.capabilities) {
                            DropdownMenuItem(
                                text = { Text("Host terminals") },
                                onClick = { menu = false; vm.openPluginTerminals() },
                            )
                        }
                        if ("local-live" in state.capabilities) {
                            DropdownMenuItem(
                                text = { Text("Local Live call") },
                                onClick = { menu = false; vm.openLocalLive() },
                            )
                        }
                        if (state.kanbanAvailable) {
                            DropdownMenuItem(
                                text = { Text("Tasks") },
                                onClick = { menu = false; vm.openTasks() },
                            )
                        }
                        if ("feeds" in state.capabilities) {
                            val unread = state.feeds.sumOf { it.unread }
                            DropdownMenuItem(
                                text = { Text(if (unread > 0) "Inbox ($unread unread)" else "Inbox") },
                                onClick = { menu = false; vm.openInbox() },
                            )
                        }
                        if ("pulse" in state.capabilities && "pulse_feed" in state.capabilities) {
                            val unseen = state.pulseFeed?.unseen ?: 0
                            DropdownMenuItem(
                                text = { Text(if (unseen > 0) "Pulse ($unseen new)" else "Pulse") },
                                onClick = { menu = false; vm.openPulse() },
                            )
                        }
                        if (state.botsSupported) {
                            DropdownMenuItem(
                                text = { Text("Bots") },
                                onClick = { menu = false; vm.openBots() },
                            )
                        }
                        if (vm.roomsEntryAvailable(state)) {
                            DropdownMenuItem(
                                text = { Text("Rooms") },
                                onClick = { menu = false; vm.openRooms() },
                            )
                        }
                        if ("waiting-list" in state.capabilities) {
                            val waits = state.extrasPanels.waitingListing?.waiting?.size ?: 0
                            DropdownMenuItem(
                                text = { Text(if (waits > 0) "Waiting ($waits)" else "Waiting") },
                                onClick = { menu = false; vm.openWaiting() },
                            )
                        }
                        if ("memory" in state.capabilities || "personality" in state.capabilities) {
                            DropdownMenuItem(
                                text = { Text("Memory & personality") },
                                onClick = { menu = false; vm.openMemoryViewer() },
                            )
                        }
                        if ("event-routes" in state.capabilities) {
                            DropdownMenuItem(
                                text = { Text("Event routes") },
                                onClick = { menu = false; vm.openEventRoutes() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Vehicle") },
                            onClick = { menu = false; vm.openVehicle() },
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            onClick = { menu = false; vm.openSettings() },
                        )
                        DropdownMenuItem(
                            text = { Text("Disconnect") },
                            onClick = { menu = false; vm.disconnect() },
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            // iOS-style accent circle (the gold voice circle in the iOS tab bar).
            FloatingActionButton(
                onClick = { vm.newSession() },
                modifier = Modifier.navigationBarsPadding(),
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Filled.Add, contentDescription = "New chat")
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            var query by remember { mutableStateOf("") }
            if (state.update.updateAvailable) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().clickable { vm.openSettings() },
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Update available" + if (state.update.updateReleaseSize.isNotBlank()) " (" + state.update.updateReleaseSize + ")" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text("Open Settings", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            BotsStrip(state, vm)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).focusRequester(searchFocus),
                placeholder = { Text("Search chats") },
                singleLine = true,
            )
            val homeChatId = state.pulseFeed?.homeChatId ?: ""
            val visible = if (homeChatId.isNotBlank()) state.sessions.filter { it.id != homeChatId } else state.sessions
            val shown = if (query.isBlank()) visible else visible.filter {
                it.title.contains(query, ignoreCase = true) || it.preview.contains(query, ignoreCase = true)
            }
            if (state.loadingSessions && state.sessions.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { row ->
                    val pv = state.previews[row.id]
                    val seen = state.seenAt[row.id]
                    SessionItem(
                        row = row,
                        pinned = row.id in state.pinned,
                        done = vm.isDoneChat(row.id),
                        muted = vm.isMutedChat(row.id),
                        latest = pv,
                        unread = pv?.at != null && seen != null && pv.at > seen,
                        canDone = "chat-done" in state.capabilities,
                        canMute = "chat-mute" in state.capabilities,
                        onOpen = { vm.openSession(row) },
                        onRename = { vm.askRename(row) },
                        onArchive = { vm.archiveSession(row) },
                        onDelete = { vm.confirmDelete(row) },
                        onPin = { vm.togglePin(row) },
                        onToggleDone = { vm.toggleChatDone(row) },
                        onToggleMute = { vm.toggleChatMute(row) },
                    )
                    Divider()
                }
            }
        }
    }
}

@Composable
private fun MuteDialog(row: SessionRow, onCancel: () -> Unit, onMute: (Double?) -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Mute notifications") },
        text = {
            Column {
                Text(
                    "“" + row.title.ifBlank { "(untitled)" } + "”",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                for ((label, secs) in listOf<Pair<String, Double?>>(
                    "15 minutes" to 900.0,
                    "1 hour" to 3600.0,
                    "1 day" to 86400.0,
                    "Until unmuted" to null,
                )) {
                    TextButton(onClick = { onMute(secs) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun SessionItem(
    row: SessionRow,
    pinned: Boolean = false,
    done: Boolean = false,
    muted: Boolean = false,
    latest: LatestPreview? = null,
    unread: Boolean = false,
    canDone: Boolean = false,
    canMute: Boolean = false,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onPin: (() -> Unit)? = null,
    onToggleDone: (() -> Unit)? = null,
    onToggleMute: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val marks = buildString {
        if (pinned) append("📌 ")
        if (row.running) append("● ")
        if (done) append("✓ ")
        if (muted) append("🔕 ")
    }
    val previewText = if (latest != null)
        (if (latest.role == "user") "You: " else "") + latest.text
    else row.preview
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    marks + row.title.ifBlank { "(untitled)" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        row.running -> MaterialTheme.colorScheme.primary
                        done -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                )
                if (unread && !row.running) {
                    Text(
                        " ●",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (previewText.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    previewText,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Session menu")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (onPin != null) {
                    DropdownMenuItem(text = { Text(if (pinned) "Unpin" else "Pin") }, onClick = { menu = false; onPin() })
                }
                if (canDone && onToggleDone != null) {
                    DropdownMenuItem(
                        text = { Text(if (done) "Mark not done" else "Mark done") },
                        onClick = { menu = false; onToggleDone() },
                    )
                }
                if (canMute && onToggleMute != null) {
                    DropdownMenuItem(
                        text = { Text(if (muted) "Unmute" else "Mute…") },
                        onClick = { menu = false; onToggleMute() },
                    )
                }
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("Archive") }, onClick = { menu = false; onArchive() })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

/** Image URI in the primary clipboard clip (image MIME or image file extension), if any. */
private fun clipboardImageUri(ctx: Context): Uri? {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    val desc = clip.description
    for (i in 0 until clip.itemCount) {
        val uri = clip.getItemAt(i).uri ?: continue
        val declared = desc.getMimeType(i)
        val resolved = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
        val mime = resolved?.takeIf { it.isNotBlank() } ?: declared.orEmpty()
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase() ?: ""
        if (mime.startsWith("image/") || desc.hasMimeType("image/*") ||
            ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif")
        ) return uri
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(state: ConduitUiState, vm: ConduitViewModel) {
    var draft by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var chatQuery by remember { mutableStateOf("") }
    val chatSearchFocus = remember { FocusRequester() }
    LaunchedEffect(ShortcutBus.chatSearchPending) {
        if (ShortcutBus.chatSearchPending) {
            ShortcutBus.chatSearchPending = false
            searching = true
        }
    }
    LaunchedEffect(searching) {
        if (searching) runCatching { chatSearchFocus.requestFocus() }
    }
    var viewerTarget by remember { mutableStateOf<ImageGalleryTarget?>(null) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Single-select photo picker: one tap on a thumbnail returns it straight away (the GetContent
    // picker opened Google Photos' multi-select UI, which waits for a Done tap before returning).
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
            val rawName = uri.lastPathSegment?.substringAfterLast('/') ?: "image.jpg"
            val name = if (rawName.contains('.')) rawName else "$rawName.jpg"
            scope.launch(Dispatchers.IO) {
                val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                if (bytes != null) vm.attachImage(name, mime, bytes)
            }
        }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
            var name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "file"
            runCatching {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) name = c.getString(0) ?: name
                }
            }
            scope.launch(Dispatchers.IO) {
                val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                if (bytes != null) vm.attachFile(name, mime, bytes)
            }
        }
    }
    var attachMenu by remember { mutableStateOf(false) }
    var cameraFile by remember { mutableStateOf<java.io.File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) {
            scope.launch(Dispatchers.IO) {
                val bytes = runCatching { f.readBytes() }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    vm.attachImage("camera_" + System.currentTimeMillis() + ".jpg", "image/jpeg", bytes)
                }
            }
        }
    }
    val submit = {
        val t = draft.trim()
        // An attach RPC is still in flight: send later so the photo isn't dropped from the prompt.
        if (t.isNotEmpty() && !state.attaching) {
            vm.sendPrompt(t)
            draft = ""
        }
    }
    // Clipboard image paste: Android ClipboardManager exposes the image URI (Compose's
    // LocalClipboardManager only carries text). Listener refreshes the offered paste button.
    val clipImageUriState = remember { mutableStateOf<Uri?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(ctx, lifecycleOwner) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val listener = android.content.ClipboardManager.OnPrimaryClipChangedListener {
            main.post { clipImageUriState.value = clipboardImageUri(ctx) }
        }
        cm?.addPrimaryClipChangedListener(listener)
        // Background clipboard changes aren't delivered to the listener; refresh when we return.
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) clipImageUriState.value = clipboardImageUri(ctx)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        clipImageUriState.value = clipboardImageUri(ctx)
        onDispose {
            cm?.removePrimaryClipChangedListener(listener)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val pasteClipboardImage: () -> Unit = {
        val uri = clipImageUriState.value
        if (uri == null) {
            Toast.makeText(ctx, "Clipboard has no image", Toast.LENGTH_SHORT).show()
        } else {
            val mime = MediaIntake.mimeOf(ctx, uri, "image/*").let { if (it.startsWith("image/")) it else "image/jpeg" }
            val name = MediaIntake.displayName(ctx, uri, mime)
            scope.launch {
                MediaIntake.readBytes(ctx, uri).onSuccess { bytes ->
                    if (bytes.isNotEmpty()) vm.attachImage(name, mime, bytes)
                    else Toast.makeText(ctx, "Clipboard image is empty", Toast.LENGTH_SHORT).show()
                }.onFailure { e ->
                    val msg = when (e) {
                        is SecurityException -> "Clipboard image access denied"
                        is AttachmentTooLargeException -> e.message ?: "Clipboard image is too large"
                        else -> e.message ?: "Couldn't read clipboard image"
                    }
                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    LaunchedEffect(state.sharedText) {
        state.sharedText?.let { t ->
            draft = t
            vm.clearSharedText()
        }
    }
    LaunchedEffect(state.current?.id, state.capabilities) {
        vm.loadChatKanbanTasks()
    }
    LaunchedEffect(state.pendingDraft) {
        state.pendingDraft?.let { t ->
            draft = t
            vm.clearPendingDraft()
        }
    }
    val listState = rememberLazyListState()
    val latestState by rememberUpdatedState(state)
    var htmlPreview by remember { mutableStateOf<PreviewPayload?>(null) }
    val latestLive = remember(state.messages) { latestLiveRows(state.messages) }
    var lastHistoryEpoch by remember(state.current?.id) { mutableStateOf(state.historyEpoch) }
    val shownMessages = if (chatQuery.isBlank()) state.messages else {
        val q = chatQuery.trim()
        state.messages.filter { it.text.contains(q, ignoreCase = true) || (it.reasoning ?: "").contains(q, ignoreCase = true) }
    }
    LaunchedEffect(state.messages.lastOrNull()?.key, chatQuery, state.historyEpoch) {
        // Older-page prepends bump historyEpoch: keep the scroll position instead of jumping down.
        if (lastHistoryEpoch != state.historyEpoch) {
            lastHistoryEpoch = state.historyEpoch
            return@LaunchedEffect
        }
        if (chatQuery.isBlank() && shownMessages.isNotEmpty()) listState.animateScrollToItem(shownMessages.size - 1)
    }
    LaunchedEffect(state.current?.id) {
        snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { idx ->
            if (idx == 0 && latestState.hasMoreHistory && !latestState.loadingOlder) vm.loadOlderMessages()
        }
    }
    state.approval?.let { a ->
        ApprovalDialog(a) { choice -> vm.respondApproval(choice) }
    }
    state.clarify?.let { c ->
        ClarifyDialog(c) { answers -> vm.respondClarify(answers) }
    }
    if (state.showModelPicker) ModelPickerDialog(state, vm)
    state.preview?.let { p ->
        PreviewDialog(p, state.previewLoading) { vm.closePreview() }
    }
    htmlPreview?.let { p ->
        PreviewDialog(p, false) { htmlPreview = null }
    }
    viewerTarget?.let { target ->
        ImageViewerDialog(target.urls, target.start) { viewerTarget = null }
    }
    if (state.showStats) StatsDialog(state, vm)
    if (state.showSideQuestion) SideQuestionDialog(state, vm)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.current?.title?.ifBlank { "Chat" } ?: "Chat", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { vm.closeSession() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searching = !searching
                        if (!searching) chatQuery = ""
                    }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search chat")
                    }
                    state.stats?.takeIf { it.contextTokens > 0 }?.let { st ->
                        val label = if (st.contextLength != null && st.contextLength > 0)
                            "${fmtTokens(st.contextTokens)}/${fmtTokens(st.contextLength)}"
                        else fmtTokens(st.contextTokens)
                        TextButton(onClick = { vm.openStats() }) {
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                    TextButton(onClick = { vm.openModelPicker() }) {
                        Text(
                            state.model?.substringAfterLast('/') ?: "Model",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                    if (state.busy) {
                        IconButton(onClick = { vm.interrupt() }) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop")
                        }
                    }
                    var chatMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { chatMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Chat menu")
                        }
                        DropdownMenu(expanded = chatMenu, onDismissRequest = { chatMenu = false }) {
                            val curRow = state.current
                            if (curRow != null && "chat-done" in state.capabilities) {
                                val done = vm.isDoneChat(curRow.id)
                                DropdownMenuItem(
                                    text = { Text(if (done) "Mark not done" else "Mark done") },
                                    onClick = { chatMenu = false; vm.setChatDone(curRow, !done) },
                                )
                            }
                            if (curRow != null && "chat-mute" in state.capabilities) {
                                val muted = vm.isMutedChat(curRow.id)
                                DropdownMenuItem(
                                    text = { Text(if (muted) "Unmute" else "Mute…") },
                                    onClick = { chatMenu = false; vm.toggleChatMute(curRow) },
                                )
                            }
                            if ("side-question" in state.capabilities) {
                                DropdownMenuItem(
                                    text = { Text("Side question…") },
                                    onClick = { chatMenu = false; vm.openSideQuestion() },
                                )
                            }
                            if (state.kanbanAvailable) {
                                DropdownMenuItem(
                                    text = { Text("Tasks") },
                                    onClick = { chatMenu = false; vm.openTasks() },
                                )
                            }
                            if ("feeds" in state.capabilities) {
                                DropdownMenuItem(
                                    text = { Text("Inbox") },
                                    onClick = { chatMenu = false; vm.openInbox() },
                                )
                            }
                            if (vm.roomsEntryAvailable(state)) {
                                DropdownMenuItem(
                                    text = { Text("Rooms") },
                                    onClick = { chatMenu = false; vm.openRooms() },
                                )
                            }
                            val botName = state.currentBotProfile
                            val botRow = if (botName != null) state.bots.firstOrNull { it.name == botName } else null
                            if (botRow != null) {
                                DropdownMenuItem(
                                    text = { Text("Bot info") },
                                    onClick = { chatMenu = false; vm.openBotOverview(botRow) },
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
                if (draft.startsWith("/") && !draft.contains(' ') && state.commands.isNotEmpty()) {
                    val q = draft.drop(1).lowercase()
                    val matches = state.commands.filter { it.name.drop(1).lowercase().startsWith(q) }.take(8)
                    if (matches.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                            for (c in matches) {
                                TextButton(onClick = { draft = c.name + " " }, modifier = Modifier.fillMaxWidth()) {
                                    Text("${c.name}  ${c.desc}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                state.error?.let { err ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 3,
                        )
                        TextButton(onClick = { vm.clearError() }) { Text("✕") }
                    }
                }
                if (state.queued.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        for (q in state.queued) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "⏳ " + q.text.lineSequence().firstOrNull().orEmpty().take(80),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                )
                                TextButton(onClick = { vm.cancelQueued(q) }) { Text("✕") }
                            }
                        }
                    }
                }
                if (state.attachments.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        for (a in state.attachments) {
                            TextButton(onClick = { vm.removeAttachment(a) }) { Text("📎 ${a.name} ✕") }
                        }
                    }
                }
                if (state.predictions.isNotEmpty() && !state.busy) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            for (p in state.predictions) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.padding(vertical = 2.dp).clickable { draft = p.text },
                                ) {
                                    Text(
                                        p.text,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }
                        TextButton(onClick = { vm.clearPredictions() }) { Text("✕") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.openVoice() }) {
                    Icon(Icons.Filled.Mic, contentDescription = "Voice")
                }
                Box {
                    IconButton(onClick = {
                        clipImageUriState.value = clipboardImageUri(ctx)
                        attachMenu = true
                    }) {
                        Icon(Icons.Filled.AttachFile, contentDescription = "Attach")
                    }
                    DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                        DropdownMenuItem(text = { Text("Photo") }, onClick = { attachMenu = false; pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                        DropdownMenuItem(
                            text = { Text("Camera") },
                            onClick = {
                                attachMenu = false
                                val dir = java.io.File(ctx.cacheDir, "camera").apply { mkdirs() }
                                val f = java.io.File(dir, "shot_" + System.currentTimeMillis() + ".jpg")
                                cameraFile = f
                                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                                takePicture.launch(uri)
                            },
                        )
                        DropdownMenuItem(text = { Text("Audio") }, onClick = { attachMenu = false; pickFile.launch(arrayOf("audio/*")) })
                        DropdownMenuItem(text = { Text("File") }, onClick = { attachMenu = false; pickFile.launch(arrayOf("*/*")) })
                        if (clipImageUriState.value != null) {
                            DropdownMenuItem(
                                text = { Text("Paste image from clipboard") },
                                onClick = { attachMenu = false; pasteClipboardImage() },
                            )
                        }
                    }
                }
                if (clipImageUriState.value != null) {
                    IconButton(onClick = { pasteClipboardImage() }) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = "Paste image")
                    }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message Hermes") },
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                )
                IconButton(onClick = { submit() }) {
                    Icon(Icons.Filled.Send, contentDescription = "Send")
                }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            WorkingLine(state)
            if (searching) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = chatQuery,
                        onValueChange = { chatQuery = it },
                        modifier = Modifier.weight(1f).focusRequester(chatSearchFocus),
                        placeholder = { Text("Search messages") },
                        singleLine = true,
                    )
                    if (chatQuery.isNotBlank()) {
                        Text(
                            "${shownMessages.size} match" + if (shownMessages.size == 1) "" else "es",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                state = listState,
            ) {
                if (state.loadingOlder) {
                    item(key = "loading-older") {
                        Text(
                            "Loading older messages…",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(shownMessages, key = { it.key }) { m ->
                    MessageBubble(
                        m,
                        onBranch = { vm.branchFrom(m) },
                        onPreview = { vm.openPreview(it) },
                        imgData = state.imgData,
                        onLoadImage = { vm.loadImage(it) },
                        onViewImage = { paths, idx ->
                            val loaded = state.imgData
                            val urls = paths.mapNotNull { loaded[it] }
                            val start = paths.take(idx).count { loaded[it] != null }
                                .coerceIn(0, (urls.size - 1).coerceAtLeast(0))
                            if (urls.isNotEmpty()) viewerTarget = ImageGalleryTarget(urls, start)
                        },
                        showCards = cardsAvailable(state.capabilities),
                        latestLiveRows = latestLive,
                        capabilities = state.capabilities,
                        checklistTicks = state.checklistTicks,
                        diffCache = state.diffCache,
                        reviewRounds = state.reviewRounds,
                        onLoadCardImage = { vm.loadCardImage(it) },
                        onCardTap = { card, action, values -> vm.tapCard(card, action, values) },
                        onCardSend = { vm.sendPrompt(it) },
                        onChecklistToggle = { card, key, item, ticked -> vm.toggleChecklist(card, key, item, ticked) },
                        onReviewSubmit = { card, marks, note, onDone -> vm.sendReviewMarks(card, marks, note, onDone) },
                        onLoadDiff = { vm.loadDiff(it) },
                        onLoadReview = { id, round -> vm.loadReviewRound(id, round) },
                        onRefreshReview = { id, round -> vm.refreshReviewRound(id, round) },
                        onOpenHtml = { title, html -> htmlPreview = PreviewPayload(title, html) },
                        onOpenPage = { id, v -> vm.openLivePage(id, v) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkingLine(state: ConduitUiState) {
    val lw = state.liveWork
    val step = state.liveStep ?: lw?.step
    val agents = lw?.agents ?: emptyList()
    val queued = lw?.queued ?: emptyList()
    val working = state.busy || lw?.running == true || step != null
    if (!working) return
    var expanded by remember { mutableStateOf(false) }
    val label = if (step != null) stepLabel(step) else "Working…"
    val meta = buildList {
        val ac = step?.agents ?: agents.size
        if (ac > 0) add("$ac agent" + (if (ac == 1) "" else "s"))
        val qc = lw?.queuedCount ?: queued.size
        if (qc > 0) add("$qc queued")
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "● " + label + (if (meta.isNotEmpty()) " · " + meta.joinToString(" · ") else ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Text(
                if (expanded) "▾" else "▸",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            for (a in agents) {
                Text(
                    "  ⚙ " + a.goal.ifBlank { a.id }.take(80) + " — " + a.phase +
                        (a.tool?.let { " (" + it + ")" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            for (q in queued) {
                val line = q.text.lineSequence().firstOrNull().orEmpty().take(80)
                val suffix = (if (q.automation) " (auto)" else "") + (if (q.status != "queued") " · " + q.status else "")
                Text(
                    "  ⏳ " + line + suffix,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (agents.isEmpty() && queued.isEmpty() && step == null) {
                Text(
                    "  Waiting for the host's live status…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun stepLabel(step: LiveStep): String = when (step.phase) {
    "thinking" -> "Working… (thinking)"
    "tool" -> "Working… (" + (step.tool ?: "tool") + ")"
    "approval" -> "Waiting for approval"
    "input" -> "Waiting for input"
    else -> "Working… (" + step.phase + ")"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    m: ChatMessage,
    onBranch: (() -> Unit)? = null,
    onPreview: ((String) -> Unit)? = null,
    imgData: Map<String, String> = emptyMap(),
    onLoadImage: ((String) -> Unit)? = null,
    onViewImage: ((List<String>, Int) -> Unit)? = null,
    showCards: Boolean = false,
    latestLiveRows: Map<String, String> = emptyMap(),
    capabilities: Set<String> = emptySet(),
    checklistTicks: Map<String, List<String>> = emptyMap(),
    diffCache: Map<String, RichDiff> = emptyMap(),
    reviewRounds: Map<String, ReviewRound> = emptyMap(),
    onLoadCardImage: ((String) -> Unit)? = null,
    onCardTap: ((RichCard, CardAction, Map<String, String>) -> Unit)? = null,
    onCardSend: ((String) -> Unit)? = null,
    onChecklistToggle: ((RichCard, String, String, Boolean) -> Unit)? = null,
    onReviewSubmit: ((RichCard, List<ReviewMarkEntry>, String?, (String?) -> Unit) -> Unit)? = null,
    onLoadDiff: ((String) -> Unit)? = null,
    onLoadReview: ((String, Int?) -> Unit)? = null,
    onRefreshReview: ((String, Int?) -> Unit)? = null,
    onOpenHtml: ((String, String) -> Unit)? = null,
    onOpenPage: ((String, Int?) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    val isUser = m.role == "user"
    var showReasoning by remember { mutableStateOf(false) }
    val bg = when {
        m.error -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        m.role == "tool" || m.role == "system" -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(start = if (isUser) 32.dp else 0.dp, end = if (isUser) 0.dp else 32.dp),
        ) {
            if (!m.reasoning.isNullOrBlank()) {
                Text(
                    if (showReasoning) "▾ Thinking" else "▸ Thinking",
                    modifier = Modifier.clickable { showReasoning = !showReasoning },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (showReasoning) {
                    Text(
                        m.reasoning,
                        modifier = Modifier.padding(bottom = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (m.role == "tool" && !m.toolName.isNullOrBlank()) {
                Text(
                    "⚙ " + m.toolName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val previewPath = remember(m.key) {
                Regex("::preview\\{file=\"([^\"]+)\"\\}").find(m.text)?.groupValues?.get(1)
            }
            val pageDirective = remember(m.key) { parsePageDirective(m.text) }
            val attachedImagePaths = remember(m.key) {
                Regex("\\[Image attached at: ([^\\]]+)\\]").findAll(m.text)
                    .map { it.groupValues[1] }
                    .filter { it.isNotBlank() }
                    .toList()
            }
            if (attachedImagePaths.isNotEmpty()) {
                LaunchedEffect(attachedImagePaths) {
                    attachedImagePaths.forEach { onLoadImage?.invoke(it) }
                }
                if (attachedImagePaths.size == 1) {
                    val path = attachedImagePaths[0]
                    val dataUrl = imgData[path]
                    if (dataUrl != null) {
                        DataUrlImage(
                            dataUrl = dataUrl,
                            modifier = Modifier
                                .heightIn(max = 260.dp)
                                .clickable { onViewImage?.invoke(attachedImagePaths, 0) },
                        )
                    }
                } else {
                    ImageMosaic(
                        paths = attachedImagePaths,
                        dataUrls = attachedImagePaths.map { imgData[it] },
                        onOpen = { idx -> onViewImage?.invoke(attachedImagePaths, idx) },
                    )
                }
            }
            if (m.text.isNotBlank() || m.streaming) Surface(
                color = bg,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.combinedClickable(
                    onClick = { },
                    onLongClick = { menu = true },
                ),
            ) {
                val displayText = stripPageDirectiveText(
                    m.text
                        .replace(Regex("::preview\\{file=\"([^\"]+)\"\\}"), "")
                        .let { txt ->
                            if (attachedImagePaths.isEmpty()) txt
                            else txt.replace(Regex("\\[Image attached at: [^\\]]+\\]"), "")
                        }
                ).trim()
                val cleanedText = displayText
                    .replace(Regex("(?m)^\\s*::conduit-board\\{[^}]*\\}\\s*$"), "")
                    .trim()
                MarkdownContent(
                    source = cleanedText.ifBlank { if (m.streaming) "…" else "" },
                    codeBg = MaterialTheme.colorScheme.surface,
                    linkColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = if (m.role == "tool" || m.role == "system") MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                )
            }
            if (previewPath != null && onPreview != null) {
                TextButton(onClick = { onPreview(previewPath) }) {
                    Text("▶ Preview " + previewPath.substringAfterLast('/'))
                }
            }
            if (pageDirective != null && onOpenPage != null) {
                TextButton(onClick = { onOpenPage(pageDirective.id, pageDirective.v) }) {
                    Text("▶ Page " + pageDirective.id + (pageDirective.v?.let { " v$it" } ?: ""))
                }
            }
            val board = m.board
            if (showCards && board != null) {
                RichBoardView(
                    board = board,
                    messageKey = m.key,
                    latestLiveRows = latestLiveRows,
                    capabilities = capabilities,
                    checklistTicks = checklistTicks,
                    diffCache = diffCache,
                    reviewRounds = reviewRounds,
                    imgData = imgData,
                    onLoadImage = { url -> onLoadCardImage?.invoke(url) },
                    onOpenHtml = { title, html -> onOpenHtml?.invoke(title, html) },
                    onTap = { card, action, values -> onCardTap?.invoke(card, action, values) },
                    onSend = { text -> onCardSend?.invoke(text) },
                    onChecklist = { card, key, item, ticked -> onChecklistToggle?.invoke(card, key, item, ticked) },
                    onReviewSubmit = { card, marks, note, onDone ->
                        val cb = onReviewSubmit
                        if (cb != null) cb(card, marks, note, onDone) else onDone("Not connected to the host")
                    },
                    onLoadDiff = { id -> onLoadDiff?.invoke(id) },
                    onLoadReview = { id, round -> onLoadReview?.invoke(id, round) },
                    onRefreshReview = { id, round -> onRefreshReview?.invoke(id, round) },
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Copy") },
                    onClick = {
                        menu = false
                        clip.setText(AnnotatedString(m.text))
                        Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Read aloud") },
                    onClick = {
                        menu = false
                        Speaker.speak(ctx, m.text)
                    },
                )
                if (onBranch != null && m.key.toLongOrNull() != null) {
                    DropdownMenuItem(
                        text = { Text("Branch from here") },
                        onClick = { menu = false; onBranch() },
                    )
                }
            }
        }
    }
}


@Composable
private fun ApprovalDialog(a: ApprovalRequest, onChoice: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = { },
        title = { Text("Approval needed") },
        text = {
            Column {
                if (a.description.isNotBlank()) Text(a.description)
                if (a.command.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(a.command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                for (choice in a.choices) {
                    TextButton(
                        onClick = { onChoice(choice) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(choice) }
                }
            }
        },
        confirmButton = { },
    )
}

@Composable
private fun ClarifyDialog(c: ClarifyRequest, onDone: (Map<String, String>) -> Unit) {
    val answers = remember(c.requestId) { mutableStateMapOf<String, String>() }
    AlertDialog(
        onDismissRequest = { },
        title = { Text("Hermes asks") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (q in c.questions) {
                    Text(q.question, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    for (choice in q.choices) {
                        val selected = answers[q.qid] == choice
                        TextButton(onClick = { answers[q.qid] = choice }, modifier = Modifier.fillMaxWidth()) {
                            Text((if (selected) "✓ " else "") + choice)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(answers.toMap()) }) { Text("Send") } },
        dismissButton = { TextButton(onClick = { onDone(emptyMap()) }) { Text("Skip") } },
    )
}


@Composable
private fun ModelPickerDialog(state: ConduitUiState, vm: ConduitViewModel) {
    AlertDialog(
        onDismissRequest = { vm.closeModelPicker() },
        title = { Text("Model") },
        text = {
            if (state.loadingModels) {
                CircularProgressIndicator()
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(state.modelOptions) { c ->
                        val label = "${c.provider}/${c.model}"
                        TextButton(onClick = { vm.pickModel(c) }, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = if (label == state.model) "✓ $label" else label,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.closeModelPicker() }) { Text("Close") } },
    )
}


@Composable
private fun RenameDialog(row: SessionRow, onCancel: () -> Unit, onRename: (String) -> Unit) {
    var title by remember(row.id) { mutableStateOf(row.title) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Rename chat") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (title.isNotBlank()) onRename(title.trim()) }) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}


private fun fmtTokens(n: Int): String = when {
    n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    n >= 100_000 -> "${n / 1000}k"
    n >= 1_000 -> String.format(Locale.US, "%.1fk", n / 1_000.0)
    else -> n.toString()
}

@Composable
private fun StatsDialog(state: ConduitUiState, vm: ConduitViewModel) {
    val st = state.stats
    AlertDialog(
        onDismissRequest = { vm.closeStats() },
        title = { Text("Usage") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (st == null) {
                    Text("Loading…")
                } else {
                    val pct = if (st.contextLength != null && st.contextLength > 0)
                        " (${(100.0 * st.contextTokens / st.contextLength).toInt()}%)" else ""
                    Text("Context: ${fmtTokens(st.contextTokens)}" + (st.contextLength?.let { " / ${fmtTokens(it)}" } ?: "") + pct)
                    Spacer(Modifier.height(4.dp))
                    Text("In ${fmtTokens(st.inputTokens)} · Out ${fmtTokens(st.outputTokens)} · Cache ${fmtTokens(st.cacheReadTokens)}")
                    Spacer(Modifier.height(4.dp))
                    Text("Total ${fmtTokens(st.totalTokens)} · Compressions ${st.compressions}")
                    Spacer(Modifier.height(4.dp))
                    Text("${st.provider}/${st.model}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val u = state.chatUsage
                if (u != null) {
                    Spacer(Modifier.height(8.dp))
                    u.costUsd?.let { c ->
                        Text(String.format(Locale.US, "Cost $%.4f (%s)", c, u.costStatus))
                    }
                    Text(
                        "Chain: in ${fmtTokens(u.inputTokens)} · out ${fmtTokens(u.outputTokens)} · cache R ${fmtTokens(u.cacheReadTokens)} W ${fmtTokens(u.cacheWriteTokens)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Reasoning ${fmtTokens(u.reasoningTokens)} · API calls ${u.apiCallCount} · tools ${u.toolCallCount}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Compressions ${u.compressions} · subagent runs ${u.subagentRuns}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.replySpeeds.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val last = state.replySpeeds.last()
                    val avg = state.replySpeeds.map { it.tokensPerS }.average()
                    Text(
                        String.format(Locale.US, "Reply speed: %.1f tok/s last · %.1f avg (%d replies)", last.tokensPerS, avg, state.replySpeeds.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                state.contextBaseline?.let { b ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Context baseline: ${fmtTokens(b.estimatedTotal)} / ${fmtTokens(b.contextMax)} (${b.contextPercent}%)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    for (c in b.categories) {
                        Text(
                            "  ${c.label}: ${fmtTokens(c.tokens)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.compressNow() }) { Text("Compress now") }
        },
        dismissButton = { TextButton(onClick = { vm.closeStats() }) { Text("Close") } },
    )
}

@Composable
private fun SideQuestionDialog(state: ConduitUiState, vm: ConduitViewModel) {
    var q by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { vm.closeSideQuestion() },
        title = { Text("Side question") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Asks about this chat without adding a turn to it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = q,
                    onValueChange = { q = it },
                    label = { Text("Question") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 160.dp),
                    enabled = !state.sideQuestionBusy,
                )
                if (state.sideQuestionBusy) {
                    Spacer(Modifier.height(8.dp))
                    Text("Asking…", style = MaterialTheme.typography.bodySmall)
                }
                state.sideQuestionAnswer?.let { ans ->
                    Spacer(Modifier.height(8.dp))
                    Text(ans.ifBlank { "(empty answer)" }, style = MaterialTheme.typography.bodyMedium)
                }
                state.sideQuestionError?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { vm.askSideQuestion(q) },
                enabled = q.isNotBlank() && !state.sideQuestionBusy,
            ) { Text("Ask") }
        },
        dismissButton = { TextButton(onClick = { vm.closeSideQuestion() }) { Text("Close") } },
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CronScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scheduled jobs") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeCron() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadCron() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        var showAdd by remember { mutableStateOf(false) }
        if (showAdd) AddCronDialog(onDismiss = { showAdd = false }) { name, schedule, prompt ->
            vm.addCron(name, schedule, prompt)
            showAdd = false
        }
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Add scheduled job") }
            }
            if (state.loadingCron && state.cronJobs.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            if (!state.loadingCron && state.cronJobs.isEmpty()) {
                Text(
                    "No scheduled jobs on this profile.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.cronJobs, key = { it.id }) { job ->
                    CronJobItem(job) { action -> vm.cronAction(job, action) }
                    Divider()
                }
            }
        }
    }
}

@Composable
private fun CronJobItem(job: CronJob, onAction: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            job.name.ifBlank { job.id },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
        )
        if (job.schedule.isNotBlank()) {
            Text("⏱ " + job.schedule, style = MaterialTheme.typography.bodySmall)
        }
        val meta = buildList {
            job.nextRun?.let { add("next " + it) }
            job.lastStatus?.let { add("last " + it) }
            if (!job.enabled) add("paused")
            job.deliver?.let { add("→ " + it) }
        }
        if (meta.isNotEmpty()) {
            Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (job.promptPreview.isNotBlank()) {
            Text(
                job.promptPreview,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row {
            if (job.enabled) {
                TextButton(onClick = { onAction("pause") }) { Text("Pause") }
            } else {
                TextButton(onClick = { onAction("resume") }) { Text("Resume") }
            }
            TextButton(onClick = { onAction("remove") }) { Text("Remove") }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun McpScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MCP servers") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeMcp() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadMcp() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            if (state.loadingMcp && state.mcpServers.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.mcpServers, key = { it.name }) { s ->
                    McpServerItem(s)
                    Divider()
                }
            }
        }
    }
}

@Composable
private fun McpServerItem(s: McpServer) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            (if (s.connected) "● " else "○ ") + s.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = if (s.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "${s.transport} · ${s.tools} tools · ${s.status}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilesScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profiles") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeProfiles() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadProfiles() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            if (state.loadingProfiles && state.profiles.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.profiles, key = { it.name }) { p ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(
                            p.name + if (p.isDefault) "  ★" else "",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (p.displayName.isNotBlank()) {
                            Text(p.displayName, style = MaterialTheme.typography.bodySmall)
                        }
                        val meta = buildList {
                            if (p.provider.isNotBlank() || p.model.isNotBlank()) add(p.provider + "/" + p.model)
                            add("${p.skillCount} skills")
                        }
                        Text(
                            meta.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (p.description.isNotBlank()) {
                            Text(p.description, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                    }
                    Divider()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkillsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Skills") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeSkills() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadSkills() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            var filter by remember { mutableStateOf("") }
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                placeholder = { Text("Filter skills") },
                singleLine = true,
            )
            val q = filter.trim().lowercase()
            if (state.loadingSkills && state.skillCategories.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                state.skillCategories.forEach { cat ->
                    val list = if (q.isEmpty()) cat.skills else cat.skills.filter {
                        it.lowercase().contains(q) || cat.name.lowercase().contains(q)
                    }
                    if (list.isEmpty()) return@forEach
                    item(key = "cat-" + cat.name) {
                        Text(
                            cat.name.uppercase(Locale.US) + "  (${list.size})",
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    items(list, key = { cat.name + "/" + it }) { name ->
                        Text(
                            name,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun AddCronDialog(onDismiss: () -> Unit, onAdd: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var schedule by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New scheduled job") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = schedule, onValueChange = { schedule = it }, label = { Text("Schedule (e.g. every 30m, 0 9 * * *)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("Prompt") }, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 160.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank() && schedule.isNotBlank() && prompt.isNotBlank()) onAdd(name.trim(), schedule.trim(), prompt.trim()) },
                enabled = name.isNotBlank() && schedule.isNotBlank() && prompt.isNotBlank(),
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tools") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeTools() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadTools() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            if (state.loadingTools && state.toolsets.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.toolsets, key = { it.name }) { ts ->
                    var expanded by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                (if (ts.enabled) "✓ " else "○ ") + ts.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${ts.toolCount} tools " + (if (expanded) "▾" else "▸"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (ts.description.isNotBlank()) {
                            Text(ts.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (expanded) {
                            for (t in ts.tools) {
                                Text(
                                    "  " + t,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }
                    Divider()
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TerminalScreen(state: ConduitUiState, vm: ConduitViewModel) {
    var cmd by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(state.terminalLog.size) {
        if (state.terminalLog.isNotEmpty()) listState.animateScrollToItem(state.terminalLog.size - 1)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Terminal") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeTerminal() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { vm.clearTerminal() }) { Text("Clear") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            if (state.terminalLog.isEmpty()) {
                Text(
                    "Runs a command on the Hermes host as the gateway user. Dangerous commands are blocked by the gateway.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                items(state.terminalLog.size) { idx ->
                    Text(
                        state.terminalLog[idx],
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = cmd,
                    onValueChange = { cmd = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("command") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (!state.terminalBusy && cmd.isNotBlank()) { vm.runShell(cmd); cmd = "" }
                    }),
                )
                IconButton(
                    onClick = { if (!state.terminalBusy && cmd.isNotBlank()) { vm.runShell(cmd); cmd = "" } },
                    enabled = !state.terminalBusy,
                ) {
                    Icon(Icons.Filled.Send, contentDescription = "Run")
                }
            }
        }
    }
}


@Composable
internal fun PreviewDialog(
    p: PreviewPayload,
    loading: Boolean,
    sandboxed: Boolean = false,
    vm: ConduitViewModel? = null,
    onClose: () -> Unit,
) {
    var presenting by remember(p.pageId, p.html) { mutableStateOf(false) }
    val canPresent = sandboxed && p.pageId != null && !loading && LivePresentation.recognizes(p.html)
    val storageActive = sandboxed && p.pageId != null && vm != null && !presenting
    val scope = rememberCoroutineScope()
    val webRef = remember { mutableStateOf<WebView?>(null) }
    val bridge = remember(p.pageId, p.readOnly, storageActive, vm) {
        if (storageActive) {
            PageStorageBridge(
                pageId = p.pageId!!,
                readOnly = p.readOnly,
                scope = scope,
                webView = { webRef.value },
                load = { id -> vm!!.loadPageDataForBridge(id) },
                save = { id, key, value -> vm!!.savePageDataForBridge(id, key, value) },
                remove = { id, key -> vm!!.removePageDataForBridge(id, key) },
            )
        } else {
            null
        }
    }
    val controlFont = (16f * LocalDensity.current.fontScale).roundToInt().coerceIn(16, 64)
    val htmlToLoad = remember(p.html, presenting, canPresent, storageActive, sandboxed, controlFont) {
        when {
            presenting && canPresent -> LivePresentation.injectIntoHead(
                p.html,
                LivePresentation.prelude("Previous slide", "Next slide", "Slide", controlFont) +
                    PageStorageBridge.NO_STORAGE_SCRIPT,
            )
            storageActive -> LivePresentation.injectIntoHead(p.html, PageStorageBridge.STORAGE_SCRIPT)
            sandboxed -> LivePresentation.injectIntoHead(p.html, PageStorageBridge.NO_STORAGE_SCRIPT)
            else -> p.html
        }
    }
    Dialog(
        onDismissRequest = { if (presenting) presenting = false else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1)
                    if (!presenting && canPresent) {
                        TextButton(onClick = { presenting = true }) { Text("Present slides") }
                    }
                    if (presenting) {
                        TextButton(onClick = { presenting = false }) { Text("Done") }
                    } else {
                        IconButton(onClick = onClose) { Text("✕") }
                    }
                }
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                } else {
                    key(htmlToLoad) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    if (sandboxed) {
                                        // Live Page HTML is untrusted: no file/content access, no DOM storage.
                                        settings.allowFileAccess = false
                                        settings.allowContentAccess = false
                                        settings.domStorageEnabled = false
                                        settings.javaScriptCanOpenWindowsAutomatically = false
                                        settings.setSupportMultipleWindows(false)
                                    } else {
                                        settings.domStorageEnabled = true
                                    }
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    if (bridge != null) {
                                        addJavascriptInterface(bridge, PageStorageBridge.INTERFACE_NAME)
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): Boolean {
                                            val uri = request?.url ?: return false
                                            return interceptPreviewNavigation(uri, ctx, request.hasGesture())
                                        }

                                        @Suppress("DEPRECATION")
                                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                                            interceptPreviewNavigation(url?.let(Uri::parse), ctx, true)
                                    }
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onCreateWindow(
                                            view: WebView?,
                                            isDialog: Boolean,
                                            isUserGesture: Boolean,
                                            resultMsg: android.os.Message?,
                                        ): Boolean = false
                                    }
                                    webRef.value = this
                                    loadDataWithBaseURL(null, htmlToLoad, "text/html", "utf-8", null)
                                }
                            },
                            onRelease = { wv ->
                                wv.removeJavascriptInterface(PageStorageBridge.INTERFACE_NAME)
                                if (webRef.value === wv) webRef.value = null
                                wv.destroy()
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * A preview never navigates away from its own document: `http(s)` links the user tapped
 * open in the browser, everything else is cancelled (same as iOS navigationDecision).
 */
private fun interceptPreviewNavigation(uri: Uri?, ctx: Context, userGesture: Boolean): Boolean {
    if (uri == null) return false
    if (uri.toString() == "about:blank") return false
    val scheme = uri.scheme?.lowercase()
    if ((scheme == "http" || scheme == "https") && userGesture) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }
    return true
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Files", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { vm.closeFiles() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadDir(state.fsPath) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            val f = state.fsFile
            if (f != null) {
                FileViewer(
                    f = f,
                    loading = state.fsFileLoading,
                    saving = state.fsSaving,
                    onClose = { vm.fsCloseFile() },
                    onSave = { vm.fsSave(f.path, it) },
                )
            } else {
                Text(
                    state.fsPath,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (state.fsLoading && state.fsEntries.isEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    if (state.fsPath.isNotBlank() && state.fsPath != "/") {
                        item(key = "..") {
                            val parent = state.fsPath.trimEnd('/').substringBeforeLast('/', "").ifBlank { "/" }
                            Text(
                                "📁 ..",
                                modifier = Modifier.fillMaxWidth().clickable { vm.loadDir(parent) }.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    items(state.fsEntries, key = { it.path }) { e ->
                        Text(
                            (if (e.isDir) "📁 " else "📄 ") + e.name,
                            modifier = Modifier.fillMaxWidth().clickable { vm.fsOpen(e) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileViewer(f: FsFile, loading: Boolean, saving: Boolean, onClose: () -> Unit, onSave: (String) -> Unit) {
    var editing by remember(f.path) { mutableStateOf(false) }
    var text by remember(f.path) { mutableStateOf(f.text) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back to files")
            }
            Text(
                f.path.substringAfterLast('/'),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
            )
            if (editing) {
                TextButton(onClick = { onSave(text) }, enabled = !saving) {
                    Text(if (saving) "Saving…" else "Save")
                }
            } else {
                TextButton(onClick = { text = f.text; editing = true }) { Text("Edit") }
            }
        }
        when {
            loading -> CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            editing -> OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxSize().padding(8.dp),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            )
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)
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


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Voice") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeVoice() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if ("voice-sessions" in state.capabilities) {
                        TextButton(onClick = { vm.openVoiceHistory() }) { Text("History") }
                    }
                    IconButton(onClick = { vm.loadVoiceStatus() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
            }
            if ("voice-sessions" in state.capabilities) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Voice history", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Past calls and voice chats saved on your Hermes host: transcripts, summaries and tags.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { vm.openVoiceHistory() }) { Text("Open Voice history") }
                    }
                }
            }
            if ("local-live" in state.capabilities) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Local Live", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "A live voice call through your own speech server (relayed by Hermes). " +
                                "The phone captures the mic and plays the replies; turns run in your Hermes chat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { vm.openLocalLive() }) { Text("Open Local Live") }
                    }
                }
            }
            var speakText by remember { mutableStateOf("") }
            LaunchedEffect(state.voice.transcript) {
                if (state.voice.transcript.isNotBlank()) speakText = state.voice.transcript
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Voice mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        state.voice.details.ifBlank {
                            when (state.voice.available) {
                                true -> "Available on the gateway"
                                false -> "Not available on the gateway"
                                null -> "Checking…"
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                    )
                }
                Switch(checked = state.voice.on, onCheckedChange = { vm.setVoiceOn(it) })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speak replies (TTS)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = state.voice.tts, onCheckedChange = { vm.toggleVoiceTts() })
            }
            Spacer(Modifier.height(20.dp))
            Text("Transcript", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
            ) {
                val shown = state.voice.transcript.ifBlank { state.voice.partial }
                    .ifBlank { if (state.voice.recording) "Listening…" else "Nothing yet — press Start talking" }
                Text(
                    shown,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.voiceRecord(!state.voice.recording) }) {
                    Text(if (state.voice.recording) "⏹ Stop" else "🎤 Start talking")
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { vm.clearVoiceTranscript() }) { Text("Clear") }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.sendVoiceTranscript() },
                enabled = state.voice.transcript.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Send transcript to chat") }

            if ("local-live" in state.capabilities) {
                Spacer(Modifier.height(20.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Read aloud via speech server", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Classic speak socket (?mode=speak): your speech server reads the words back verbatim. " +
                                "Counts as a speaks call, not a Local Live call.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = speakText,
                            onValueChange = { speakText = it },
                            label = { Text("Text to read aloud") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { vm.speakWithSpeechServer(speakText) },
                                enabled = speakText.isNotBlank() && !state.voice.speakActive,
                            ) { Text("Speak") }
                            Spacer(Modifier.width(8.dp))
                            if (state.voice.speakActive || state.voice.speakSpeaking) {
                                OutlinedButton(onClick = { vm.stopVoiceSpeak() }) { Text("Stop") }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    state.voice.speakActive -> "Opening…"
                                    state.voice.speakSpeaking -> "Speaking…"
                                    else -> ""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        state.voice.speakError?.let { err ->
                            Spacer(Modifier.height(4.dp))
                            Text(
                                err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row {
                            if (state.voice.transcript.isNotBlank()) {
                                TextButton(onClick = { speakText = state.voice.transcript }) { Text("Use transcript") }
                            }
                            val lastReply = state.messages.lastOrNull {
                                it.role == "assistant" && !it.streaming && it.text.isNotBlank()
                            }?.text
                            if (!lastReply.isNullOrBlank()) {
                                TextButton(onClick = { speakText = lastReply }) { Text("Use last reply") }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun AppLockScreen(onRequestUnlock: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ConnectionStore(ctx) }
    val authAvailable = remember {
        runCatching {
            BiometricManager.from(ctx).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            ) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
    }
    LaunchedEffect(Unit) {
        if (authAvailable) onRequestUnlock()
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text("Locked", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        if (authAvailable) {
            Text(
                "Unlock with your fingerprint, face, or screen lock to see your chats.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRequestUnlock) { Text("Unlock") }
        } else {
            Text(
                "No biometrics or screen lock are set up on this device. Set up a screen lock in Android Settings to protect Hermes Conduit; for now you can turn app lock off.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                store.appLockEnabled = false
                AppLock.onUnlocked()
            }) { Text("Turn off app lock") }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRequestUnlock) { Text("Try unlocking") }
        }
    }
}

/** Settings → Device control: master switch + channel status for the phone device channel. */
@Composable
private fun DeviceControlSettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val ep = state.extrasPanels
    val st = ep.deviceChannelStatus
    Spacer(Modifier.height(16.dp))
    Text("Device control", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Device control from Hermes", style = MaterialTheme.typography.titleSmall)
            Text(
                "Let Hermes drive this phone through the Conduit device channel: info, screenshots, root shell, taps/swipes/text/key events, UI hierarchy dump, intents and logcat. Runs only while Conduit is connected and this switch is on; rooted ops use su.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = ep.deviceControlEnabled,
            onCheckedChange = { vm.setDeviceControlEnabled(it) },
        )
    }
    Spacer(Modifier.height(4.dp))
    val statusLine = buildString {
        append("Channel: ").append(st.state)
        if (st.deviceId.isNotBlank()) append(" · id ").append(st.deviceId)
        if (st.running) append(if (st.root) " · root" else " · no root")
    }
    Text(statusLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (st.detail.isNotBlank()) {
        Text(st.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (st.lastOp.isNotBlank()) {
        val okText = when (st.lastOpOk) {
            true -> "ok"
            false -> "failed"
            else -> ""
        }
        val tail = if (okText.isNotEmpty()) " ($okText, ${st.lastOpMs} ms)" else ""
        Text("Last op: ${st.lastOp}$tail", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (st.lastError.isNotBlank() && st.state.startsWith("Error")) {
        Text(st.lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Root stealth manager (Magisk)", style = MaterialTheme.typography.titleSmall)
            Text(
                "Let Hermes read and maintain the phone's root-hiding stack over the device channel: Magisk DenyList, module enable/disable, Play Integrity / sensitive_props configs, Tricky Store keybox status, and app data reset (pm clear). Default off; only while on does the channel advertise the device-stealth cap.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = ep.stealthControlEnabled,
            onCheckedChange = { vm.setStealthControlEnabled(it) },
        )
    }
    Spacer(Modifier.height(4.dp))
    val stealthLine = when {
        !ep.deviceControlEnabled -> "Stealth manager: ${if (ep.stealthControlEnabled) "armed" else "off"} — device control is off"
        ep.stealthControlEnabled -> "Stealth manager: ON — channel advertises device-stealth"
        else -> "Stealth manager: off — stealth ops refused (device-stealth not advertised)"
    }
    Text(stealthLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val capsText = "info, screencap, shell, input, ui_dump, intent, logcat" +
        if (ep.stealthControlEnabled) ", device-stealth" else ""
    Text(
        "Ops offered: $capsText. While on, a persistent notification shows \"Hermes device channel active\" with a Turn off action. The per-chat Allow / Don't Allow approval sheet is not built yet — turning this on trusts the signed-in Hermes dashboard.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Settings → Phone sync: sealed /phone/… sync (status, calendar, contacts, alarms). */
@Composable
private fun PhoneSyncSettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val ctx = LocalContext.current
    val ep = state.extrasPanels
    val st = ep.phoneSyncStatus
    val permissions = listOf(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_PHONE_STATE,
    )
    var permTick by remember { mutableStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permTick++
        PhoneSync.requestSync()
    }
    val missing = remember(permTick) {
        permissions.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
    }
    Spacer(Modifier.height(16.dp))
    Text("Phone sync", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Share phone data with Hermes", style = MaterialTheme.typography.titleSmall)
            Text(
                "Send your calendars (past 7 days to next 60 days), contacts (names, phones, emails, organizations, birthdays), phone status (battery, charging, low power, network, audio route) and next alarm to Hermes on this dashboard. Bodies are sealed end to end (X25519 + ChaCha20-Poly1305). While on, Hermes may add, change or delete calendar events and set alarms on this phone. Off by default.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = ep.phoneSyncEnabled,
            onCheckedChange = { vm.setPhoneSyncEnabled(it) },
        )
    }
    Spacer(Modifier.height(6.dp))
    if (missing.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { launcher.launch(missing.toTypedArray()) }) { Text("Grant permissions") }
            Spacer(Modifier.width(10.dp))
            Text(
                "Missing: " + missing.joinToString(", ") { it.substringAfterLast('.') },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    } else {
        Text("Permissions: calendar and contacts granted", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(4.dp))
    Text("Sync: ${st.state}", style = MaterialTheme.typography.bodySmall)
    if (st.deviceId.isNotBlank()) {
        Text("Device: ${st.deviceId}" + if (st.kid.isNotBlank()) " · key ${st.kid.take(8)}…" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (st.lastSyncAt > 0L) {
        val whenText = remember(st.lastSyncAt) { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(st.lastSyncAt)) }
        Text("Last sync: $whenText · batches ${st.batches}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (st.calendars > 0 || st.events > 0 || st.contacts > 0 || st.alarms > 0) {
        Text(
            "Shared: ${st.calendars} calendars · ${st.events} events · ${st.contacts} contacts · ${st.alarms} alarms",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (st.detail.isNotBlank()) {
        Text(st.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (st.lastError.isNotBlank()) {
        Text(st.lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    if (ep.phoneSyncEnabled) {
        TextButton(onClick = { PhoneSync.requestSync() }) { Text("Sync now") }
    }
}

@Composable
private fun AndroidAutoSettingsSection(state: ConduitUiState, vm: ConduitViewModel) {
    val ctx = LocalContext.current
    val store = remember { ConnectionStore(ctx) }
    Spacer(Modifier.height(20.dp))
    Text("Android Auto", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Text(
        "CarPlay-style surface for Android Auto. Reply notifications are MessagingStyle conversations Android Auto can read aloud and take a dictated reply from (works on a sideloaded build with Unknown sources). The template screens (Talk / Chats / Jobs / Voice) appear when the Android Auto host lists this app.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))

    var chooseFirst by remember { mutableStateOf(store.aaChooseChatFirst) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Choose a chat first", style = MaterialTheme.typography.titleSmall)
            Text(
                "Land on Chats and pick a chat before talking.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = chooseFirst,
            onCheckedChange = {
                chooseFirst = it
                store.aaChooseChatFirst = it
            },
        )
    }

    var statusSounds by remember { mutableStateOf(store.aaStatusSounds) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Status sounds", style = MaterialTheme.typography.titleSmall)
            Text(
                "Play soft earcons when a voice turn moves from listening to thinking (Classic / Local Live).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = statusSounds,
            onCheckedChange = {
                statusSounds = it
                store.aaStatusSounds = it
            },
        )
    }

    var listenOnAuto by remember { mutableStateOf(store.aaListenOnAuto) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Listen on Android Auto", style = MaterialTheme.typography.titleSmall)
            Text(
                "Start a Local Live voice chat when Android Auto connects (phone mic + phone audio; there is no always-on wake phrase on Android).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = listenOnAuto,
            onCheckedChange = {
                listenOnAuto = it
                store.aaListenOnAuto = it
            },
        )
    }

    val callState by HermesCalls.state.collectAsStateWithLifecycle()
    val callMuted by HermesCalls.muted.collectAsStateWithLifecycle()
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Call Hermes (Telecom test)", style = MaterialTheme.typography.titleSmall)
            Text(
                when (callState) {
                    CallState.ACTIVE ->
                        "Call active" + (if (callMuted) " · muted" else "") +
                            " — Android Auto shows the in-call UI while the call is up."
                    CallState.CONNECTING -> "Placing call…"
                    CallState.DISCONNECTED ->
                        "Self-managed Telecom call wired to Local Live: answering starts voice, hang-up ends it, mute maps to Local Live mute. Calling is a beta Android Auto category (closed testing)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (callState == CallState.DISCONNECTED) {
            Button(onClick = {
                val ok = HermesCalls.placeCall(ctx)
                if (!ok) Toast.makeText(ctx, "A call is already active", Toast.LENGTH_SHORT).show()
            }) { Text("Call") }
        } else {
            Button(onClick = { HermesCalls.hangUp(ctx) }) { Text("Hang up") }
        }
    }

    Spacer(Modifier.height(8.dp))
    var voiceMode by remember { mutableStateOf(store.aaVoiceMode) }
    Text("Car voice mode", style = MaterialTheme.typography.titleSmall)
    listOf(
        "local_live" to "Local Live — phone mic + phone audio (works in the car)",
        "classic" to "Classic — host-side push-to-talk (the Hermes host mic records, not the phone)",
    ).forEach { (value, label) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable {
                voiceMode = value
                store.aaVoiceMode = value
            },
        ) {
            Text(
                if (voiceMode == value) "✓ " else "○ ",
                style = MaterialTheme.typography.bodySmall,
                color = if (voiceMode == value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }

    Spacer(Modifier.height(8.dp))
    var shortcuts by remember { mutableStateOf(store.aaShortcuts) }
    var editorOpen by remember { mutableStateOf(false) }
    var editorIndex by remember { mutableStateOf(-1) }
    Text(
        "Shortcuts (${shortcuts.size}/${ConnectionStore.MAX_AA_SHORTCUTS})",
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        "One-tap Talk rows on Android Auto: a title and what to ask Hermes.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    shortcuts.forEachIndexed { idx, sc ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(sc.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    sc.prompt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            TextButton(onClick = {
                editorIndex = idx
                editorOpen = true
            }) { Text("Edit") }
            TextButton(onClick = {
                val next = shortcuts.toMutableList()
                if (idx in next.indices) next.removeAt(idx)
                shortcuts = next
                store.aaShortcuts = next
            }) { Text("Delete") }
        }
    }
    if (shortcuts.isEmpty()) {
        Text("No shortcuts yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (shortcuts.size < ConnectionStore.MAX_AA_SHORTCUTS) {
        TextButton(onClick = {
            editorIndex = -1
            editorOpen = true
        }) { Text("Add shortcut…") }
    }
    if (editorOpen) {
        val initial = shortcuts.getOrNull(editorIndex)
        AaShortcutDialog(initial, onDismiss = { editorOpen = false }) { sc ->
            val next = shortcuts.toMutableList()
            if (editorIndex in next.indices) next[editorIndex] = sc else next.add(sc)
            shortcuts = next.take(ConnectionStore.MAX_AA_SHORTCUTS)
            store.aaShortcuts = shortcuts
            editorOpen = false
        }
    }
    Spacer(Modifier.height(4.dp))
    Text(
        "Shortcuts and car settings are stored on this phone. Shortcut rows submit their prompt to the open chat (or start a new chat) and the reply is read back through the phone's speech path.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AaShortcutDialog(initial: AaShortcut?, onDismiss: () -> Unit, onSave: (AaShortcut) -> Unit) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var prompt by remember { mutableStateOf(initial?.prompt ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add shortcut" else "Edit shortcut") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40) },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("What to ask Hermes") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.trim().isNotEmpty() && prompt.trim().isNotEmpty(),
                onClick = { onSave(AaShortcut(title.trim(), prompt.trim())) },
            ) { Text(if (initial == null) "Add" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val ctx = LocalContext.current
    val store = remember { ConnectionStore(ctx) }
    val clip = LocalClipboardManager.current
    var showShortcuts by remember { mutableStateOf(false) }
    var showHeaders by remember { mutableStateOf(false) }
    if (showShortcuts) ShortcutsDialog { showShortcuts = false }
    // Launch the Android package installer once a downloaded APK is ready.
    LaunchedEffect(state.update.updateInstallPath) {
        val path = state.update.updateInstallPath ?: return@LaunchedEffect
        val apk = java.io.File(path)
        if (!apk.exists()) {
            vm.setUpdateNotice("Downloaded file is missing; tap Check for updates again.")
            vm.consumeUpdateInstall()
            return@LaunchedEffect
        }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            vm.setUpdateNotice("Allow 'Install unknown apps' for Hermes Conduit, then tap Check again.")
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                )
            }
            vm.consumeUpdateInstall()
            return@LaunchedEffect
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(intent) }
            .onFailure { vm.setUpdateNotice("Couldn't open installer: " + (it.message ?: "error")) }
        vm.consumeUpdateInstall()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeSettings() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
            }
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val dynamicSupported = Build.VERSION.SDK_INT >= 31
            var dynamicColor by remember { mutableStateOf(store.dynamicColor) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Material You colours", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (dynamicSupported) "Use the wallpaper-based colour scheme (Android 12+)."
                        else "Requires Android 12 or newer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = dynamicColor && dynamicSupported,
                    enabled = dynamicSupported,
                    onCheckedChange = {
                        dynamicColor = it
                        store.dynamicColor = it
                        Appearance.dynamicColor = it
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            // iOS-accent picker (Settings > Appearance > Accent color, #697): six presets, amber
            // default. Same sRGB literals as ConduitAccentChoice in Theme.swift.
            val darkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            Text("Accent colour", style = MaterialTheme.typography.titleSmall)
            Text(
                if (dynamicSupported && dynamicColor) "Material You colours are on and override this pick."
                else "Amber is the iOS default. Used for your messages and Conduit highlights.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (choice in ConduitAccentChoice.entries) {
                    val fill = choice.accent(darkTheme)
                    val selected = Appearance.accentChoice == choice
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(fill)
                            .clickable {
                                Appearance.accentChoice = choice
                                store.accentChoice = choice.key
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "Selected: " + choice.label,
                                tint = ConduitColors.markColor(fill),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Background", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            var reconnectBoot by remember { mutableStateOf(store.reconnectOnBoot) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Reconnect on boot", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Restart the background connection service after a reboot when credentials are saved (periodic watchdog checks every 15 min).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = reconnectBoot,
                    onCheckedChange = {
                        reconnectBoot = it
                        store.reconnectOnBoot = it
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            Text("Connection", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.baseUrl,
                onValueChange = vm::setBaseUrl,
                label = { Text("Dashboard URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.username,
                onValueChange = vm::setUsername,
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.password,
                onValueChange = vm::setPassword,
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.token,
                onValueChange = vm::setToken,
                label = { Text("Bearer token (optional)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showHeaders = true }) { Text("Extra headers…") }
                if (state.baseUrl.isNotBlank()) {
                    TextButton(onClick = {
                        clip.setText(AnnotatedString(conduitSetupLink(state.baseUrl, state.username)))
                        toastMsg(ctx, "Setup link copied")
                    }) { Text("Copy setup link") }
                }
            }
            Text(
                "Extra headers are sent on every request and socket (e.g. Cloudflare Access service tokens CF-Access-Client-Id / CF-Access-Client-Secret); save & reconnect to apply. The setup link (conduit://connect?url=…&username=…) opens Conduit prefilled and never carries secrets. Incoming conduit://connect links are handled automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showHeaders) {
                ExtraHeadersDialog(vm.extraHeadersText(), onDismiss = { showHeaders = false }) { text ->
                    vm.setExtraHeaders(text)
                    toastMsg(ctx, "Extra headers saved — save & reconnect to apply")
                }
            }
            if ("predict" in state.capabilities) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Predictive reply chips", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Suggest quick replies after each turn (uses a host model call).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.predictEnabled, onCheckedChange = { vm.setPredictEnabled(it) })
                }
            }
            DeviceControlSettingsSection(state, vm)
            PhoneSyncSettingsSection(state, vm)
            AndroidAutoSettingsSection(state, vm)
            NotificationSettingsSection(state, vm)
            SpeechServerSettingsSection(state, vm)
            PrefsSettingsSection(state, vm)
            MediaModelsSettingsSection(state, vm)
            MemoryPersonalitySettingsSection(state, vm)
            Spacer(Modifier.height(16.dp))
            Row {
                Button(onClick = {
                    vm.closeSettings()
                    vm.saveAndReconnect()
                }) { Text("Save & reconnect") }
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = {
                    vm.closeSettings()
                    vm.disconnect()
                }) { Text("Disconnect") }
            }
            Spacer(Modifier.height(24.dp))
            Text("About", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Hermes Conduit for Android " + BuildConfig.VERSION_NAME + " — native client for the Hermes gateway (WS JSON-RPC + dashboard HTTP).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PluginAboutSection(state, vm)
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { showShortcuts = true }) { Text("Keyboard shortcuts") }
            Spacer(Modifier.height(20.dp))
            Text("Security", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            var lockEnabled by remember { mutableStateOf(store.appLockEnabled) }
            val authAvailable = remember {
                runCatching {
                    BiometricManager.from(ctx).canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    ) == BiometricManager.BIOMETRIC_SUCCESS
                }.getOrDefault(false)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("App lock", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Ask for biometrics or your screen lock when Hermes Conduit comes back to the foreground.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = lockEnabled,
                    onCheckedChange = {
                        lockEnabled = it
                        store.appLockEnabled = it
                    },
                )
            }
            if (lockEnabled && !authAvailable) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "No biometrics or screen lock are set up on this device. Set one in Android Settings to use app lock; until then you can turn it off from the lock screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Saved passwords and bearer tokens are stored encrypted with the Android Keystore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Text("Updates", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            if (state.update.updateStatus.isNotBlank()) {
                Text(
                    state.update.updateStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.update.updateAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
            }
            if (state.update.updateDownloading) {
                val p = state.update.updateProgress
                if (p != null) {
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(4.dp))
                Text(state.update.updateProgressText, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { vm.checkForUpdates() },
                    enabled = !state.update.updateChecking && !state.update.updateDownloading,
                ) { Text(if (state.update.updateChecking) "Checking…" else "Check for updates") }
                if (state.update.updateAvailable && !state.update.updateDownloading) {
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = {
                        if (!ctx.packageManager.canRequestPackageInstalls()) {
                            vm.setUpdateNotice("Allow 'Install unknown apps' for Hermes Conduit, then tap Check again.")
                            runCatching {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                                )
                            }
                        } else {
                            vm.downloadUpdate()
                        }
                    }) {
                        Text(if (state.update.updateReleaseSize.isNotBlank()) "Download (" + state.update.updateReleaseSize + ")" else "Download")
                    }
                }
            }
        }
    }
}


internal fun decodeDataUrl(dataUrl: String): Bitmap? = runCatching {
    val b64 = dataUrl.substringAfter(",", "")
    val bytes = Base64.decode(b64, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}.getOrNull()

@Composable
internal fun DataUrlImage(
    dataUrl: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val bmp = remember(dataUrl) { decodeDataUrl(dataUrl)?.asImageBitmap() }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale,
        )
    }
}

private data class ImageGalleryTarget(val urls: List<String>, val start: Int)

/// A message's images as one mosaic: 1 picture full width, 2 side by side,
/// 3 = one wide over two, 4 = 2x2, more = 2x2 with "+N" on the last tile.
/// Mirrors iOS `PictureGrid`.
@Composable
private fun ImageMosaic(
    paths: List<String>,
    dataUrls: List<String?>,
    onOpen: (Int) -> Unit,
) {
    val shown = paths.size.coerceAtMost(4)
    val more = if (paths.size > 4) paths.size - 4 + 1 else null
    val gap = 2.dp
    BoxWithConstraints(
        modifier = Modifier
            .widthIn(max = 300.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)),
    ) {
        val w = maxWidth
        when (shown) {
            1 -> MosaicTile(paths, dataUrls, 0, more, onOpen, Modifier.width(w).height(w * 0.75f))
            2 -> Row(
                modifier = Modifier.width(w).height(w * 0.6f),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                MosaicTile(paths, dataUrls, 0, more, onOpen, Modifier.weight(1f).fillMaxHeight())
                MosaicTile(paths, dataUrls, 1, more, onOpen, Modifier.weight(1f).fillMaxHeight())
            }
            3 -> Column(
                modifier = Modifier.width(w).height(w * 0.75f),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                MosaicTile(paths, dataUrls, 0, more, onOpen, Modifier.fillMaxWidth().weight(0.6f))
                Row(
                    modifier = Modifier.fillMaxWidth().weight(0.4f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    MosaicTile(paths, dataUrls, 1, more, onOpen, Modifier.weight(1f).fillMaxHeight())
                    MosaicTile(paths, dataUrls, 2, more, onOpen, Modifier.weight(1f).fillMaxHeight())
                }
            }
            else -> Column(
                modifier = Modifier.width(w).height(w),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    MosaicTile(paths, dataUrls, 0, more, onOpen, Modifier.weight(1f).fillMaxHeight())
                    MosaicTile(paths, dataUrls, 1, more, onOpen, Modifier.weight(1f).fillMaxHeight())
                }
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    MosaicTile(paths, dataUrls, 2, more, onOpen, Modifier.weight(1f).fillMaxHeight())
                    MosaicTile(paths, dataUrls, 3, more, onOpen, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun MosaicTile(
    paths: List<String>,
    dataUrls: List<String?>,
    index: Int,
    more: Int?,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dataUrl = dataUrls.getOrNull(index)
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (dataUrl != null) Modifier.clickable { onOpen(index) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (dataUrl != null) {
            DataUrlImage(dataUrl, Modifier.fillMaxSize(), ContentScale.Crop)
        } else {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        if (index == 3 && more != null) {
            Box(
                modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("+$more", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ImageViewerDialog(dataUrl: String, onClose: () -> Unit) {
    ImageViewerDialog(listOf(dataUrl), 0, onClose)
}

@Composable
private fun ImageViewerDialog(dataUrls: List<String>, startIndex: Int, onClose: () -> Unit) {
    if (dataUrls.isEmpty()) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeStart = startIndex.coerceIn(0, dataUrls.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeStart) { dataUrls.size }
    var zoomed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.currentPage) { zoomed = false }
    val currentUrl = dataUrls.getOrNull(pagerState.currentPage) ?: dataUrls.first()

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Box(Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !zoomed && dataUrls.size > 1,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    ZoomableImage(
                        dataUrl = dataUrls[page],
                        onZoomChanged = { z -> if (page == pagerState.currentPage) zoomed = z },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                    }
                    Text(
                        if (dataUrls.size > 1) "${pagerState.currentPage + 1} / ${dataUrls.size}" else "",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp).padding(end = 4.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    } else {
                        IconButton(
                            onClick = {
                                saving = true
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { saveDataUrlToGallery(ctx, currentUrl) }
                                    saving = false
                                    Toast.makeText(
                                        ctx,
                                        if (ok != null) "Saved to $ok" else "Could not save image",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = "Save", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { shareDataUrl(ctx, currentUrl) }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share", tint = Color.White)
                    }
                }
                if (dataUrls.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(dataUrls.size) { i ->
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (i == pagerState.currentPage) Color.White
                                        else Color.White.copy(alpha = 0.4f)
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(dataUrl: String, onZoomChanged: (Boolean) -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(scale) { onZoomChanged(scale > 1.01f) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(dataUrl) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    },
                )
            }
            .pointerInput(dataUrl) {
                // Pinch zooms; one finger pans only once zoomed, otherwise the
                // pager keeps the horizontal swipe.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed > 1) {
                            val next = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            scale = next
                            offset = if (next <= 1f) Offset.Zero else offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (scale > 1f) {
                            offset += event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        DataUrlImage(
            dataUrl = dataUrl,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/** Saves a data URL as PNG. Returns the visible location on success, null on failure. */
private fun saveDataUrlToGallery(ctx: android.content.Context, dataUrl: String): String? {
    val bmp = decodeDataUrl(dataUrl) ?: return null
    val name = "conduit_${System.currentTimeMillis()}.png"
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Conduit")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            val out = resolver.openOutputStream(uri) ?: return null
            out.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            "Pictures/Conduit"
        } else {
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Conduit")
            dir.mkdirs()
            val file = File(dir, name)
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            file.absolutePath
        }
    }.getOrNull()
}

private fun shareDataUrl(ctx: android.content.Context, dataUrl: String) {
    runCatching {
        val bmp = decodeDataUrl(dataUrl) ?: return
        val dir = File(ctx.cacheDir, "shared_images")
        dir.mkdirs()
        val file = File(dir, "conduit_${System.currentTimeMillis()}.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Share image"))
    }.onFailure {
        Toast.makeText(ctx, "Could not share image", Toast.LENGTH_SHORT).show()
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectsScreen(state: ConduitUiState, vm: ConduitViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Projects") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeProjects() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadProjects() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.error?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            }
            if (state.loadingProjects && state.projects.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
            if (!state.loadingProjects && state.projects.isEmpty()) {
                Text(
                    "No projects on this gateway yet.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.projects, key = { it.id }) { p ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        if (p.path.isNotBlank()) {
                            Text(p.path, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Divider()
                }
            }
        }
    }
}
