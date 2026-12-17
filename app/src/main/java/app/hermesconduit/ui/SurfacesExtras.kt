package app.hermesconduit.ui

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.hermesconduit.ArtifactMediaUi
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.net.WorkspacePreviewClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

// ==========================================================================
// Workspace host dev-server preview (docs/CONTRACT_CARDS.md §5.7)
// ==========================================================================

/** Small prompt for the dev server's loopback port and path (prefilled for an .html file). */
@Composable
internal fun WorkspacePreviewRequestDialog(
    initialPath: String,
    onCancel: () -> Unit,
    onOpen: (Int, String) -> Unit,
) {
    var portText by remember { mutableStateOf("5173") }
    var pathText by remember(initialPath) { mutableStateOf(initialPath.ifBlank { "/" }) }
    val port = portText.trim().toIntOrNull()
    val valid = port != null && port in 1..65535 && pathText.isNotBlank()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Host dev-server preview") },
        text = {
            Column {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Dev server port") },
                    placeholder = { Text("5173") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pathText,
                    onValueChange = { pathText = it },
                    label = { Text("Path") },
                    placeholder = { Text("/") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Opens the dev server running on the Hermes host at localhost:<port>, relayed through " +
                        "/workspace/preview/<port>/<path>. Start it in Host terminals (e.g. `npm run dev` or " +
                        "`python3 -m http.server <port>`). Host terminals must be enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (valid) onOpen(port!!, pathText.trim()) },
                enabled = valid,
            ) { Text("Open preview") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
internal fun WorkspacePreviewDialog(
    port: Int,
    path: String,
    title: String,
    vm: ConduitViewModel,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val client = remember(vm) { vm.workspacePreviewClient() }
    val webRef = remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var pageTitle by remember(port, path) { mutableStateOf(title) }
    val startUrl = remember(client, port, path) { client?.startUrl(path) ?: WorkspacePreviewClient.PSEUDO_ORIGIN + "/" }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(pageTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(
                            "Host dev server · localhost:$port$path",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    IconButton(onClick = {
                        val w = webRef.value
                        if (w != null) {
                            loading = true
                            w.loadUrl(startUrl)
                        }
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Reload preview")
                    }
                    IconButton(onClick = onClose) { Text("✕") }
                }
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (client == null) {
                    Text(
                        "Preview isn't available while disconnected.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    key(client, port, path) {
                        AndroidView(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            factory = { c ->
                                WebView(c).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.javaScriptCanOpenWindowsAutomatically = false
                                    settings.setSupportMultipleWindows(false)
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldInterceptRequest(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): WebResourceResponse? = client.intercept(port, request)

                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): Boolean {
                                            val uri = request?.url ?: return false
                                            val host = uri.host?.lowercase() ?: ""
                                            val samePreview = host == WorkspacePreviewClient.PSEUDO_HOST ||
                                                ((host == "localhost" || host == "127.0.0.1" || host == "::1") &&
                                                    (uri.port == port || uri.port == -1))
                                            if (samePreview) return false
                                            val scheme = uri.scheme?.lowercase()
                                            if ((scheme == "http" || scheme == "https") && request.hasGesture()) {
                                                runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                            }
                                            return true
                                        }

                                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                            loading = true
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            loading = false
                                            val t = view?.title
                                            if (!t.isNullOrBlank()) pageTitle = t
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?,
                                        ) {
                                            if (request?.isForMainFrame == true) loading = false
                                        }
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
                                    loadUrl(startUrl)
                                }
                            },
                            onRelease = { wv ->
                                if (webRef.value === wv) webRef.value = null
                                runCatching { wv.stopLoading() }
                                wv.destroy()
                            },
                        )
                    }
                }
                Text(
                    "Relayed via /workspace/preview/$port — needs a running dev server on the host; GET/HEAD only.",
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}

// ==========================================================================
// Artifact audio/video playback (streamed to cache via /api/fs/download)
// ==========================================================================

private fun fmtMediaBytes(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", n / 1024.0)
    n < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", n / (1024.0 * 1024))
    else -> String.format(Locale.US, "%.2f GB", n / (1024.0 * 1024 * 1024))
}

private fun fmtMs(ms: Int): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

@Composable
internal fun ArtifactMediaDialog(m: ArtifactMediaUi, vm: ConduitViewModel, onClose: () -> Unit) {
    var playerError by remember(m.path, m.file) { mutableStateOf<String?>(null) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        m.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    IconButton(onClick = onClose) { Text("✕") }
                }
                val sourceLabel = when (m.source) {
                    "download" -> "streamed via /api/fs/download"
                    "cache" -> "cached"
                    "media" -> "via /api/media"
                    "data-url" -> "via data URL"
                    else -> m.source
                }
                val meta = listOfNotNull(
                    m.kind,
                    sourceLabel,
                    m.totalBytes?.let { fmtMediaBytes(it) },
                ).joinToString(" · ")
                Text(
                    meta,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        m.loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            val total = m.totalBytes
                            Text(
                                if (total != null && total > 0) {
                                    "Downloading ${fmtMediaBytes(m.progressBytes)} / ${fmtMediaBytes(total)}…"
                                } else {
                                    "Downloading ${fmtMediaBytes(m.progressBytes)}…"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (total != null && total > 0) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { (m.progressBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(0.8f),
                                )
                            } else {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.8f))
                            }
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = onClose) { Text("Cancel") }
                        }
                        m.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Couldn't load media", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                m.error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                maxLines = 8,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row {
                                Button(onClick = { vm.openArtifactPath(m.path, m.kind, m.name) }) { Text("Retry") }
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = onClose) { Text("Close") }
                            }
                        }
                        m.file != null -> Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (m.kind == "video") {
                                VideoPlayer(m.file) { err -> playerError = err }
                            } else {
                                AudioPlayer(m.file, m.mime) { err -> playerError = err }
                            }
                            playerError?.let { err ->
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    err,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
                Text(
                    "Audio/video plays from the app cache after an authenticated stream from the host; " +
                        "codec support depends on the device.",
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun VideoPlayer(file: String, onError: (String) -> Unit) {
    val ctx = LocalContext.current
    val errCb by rememberUpdatedState(onError)
    AndroidView(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
        factory = { c ->
            VideoView(c).apply {
                val controller = MediaController(c)
                controller.setAnchorView(this)
                setMediaController(controller)
                setOnPreparedListener { mp ->
                    runCatching {
                        mp.isLooping = false
                        start()
                    }.onFailure { e -> errCb(e.message ?: "Playback failed") }
                }
                setOnErrorListener { _, what, extra ->
                    errCb("Playback failed ($what/$extra)")
                    true
                }
                try {
                    setVideoURI(Uri.fromFile(File(file)))
                    start()
                } catch (e: Exception) {
                    errCb(e.message ?: "Playback failed")
                }
            }
        },
        onRelease = { vv -> runCatching { vv.stopPlayback() } },
    )
}

@Composable
private fun AudioPlayer(file: String, mime: String, onError: (String) -> Unit) {
    val ctx = LocalContext.current
    val errCb by rememberUpdatedState(onError)
    var prepared by remember(file) { mutableStateOf(false) }
    var playing by remember(file) { mutableStateOf(false) }
    var durationMs by remember(file) { mutableStateOf(0) }
    var positionMs by remember(file) { mutableStateOf(0) }
    val playerRef = remember(file) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(file) {
        val mp = MediaPlayer()
        playerRef.value = mp
        mp.setOnPreparedListener { p ->
            prepared = true
            durationMs = p.duration.coerceAtLeast(0)
            runCatching {
                p.start()
                playing = true
            }.onFailure { e ->
                errCb(e.message ?: "Playback failed")
            }
        }
        mp.setOnCompletionListener { p ->
            playing = false
            positionMs = 0
            runCatching { p.seekTo(0) }
        }
        mp.setOnErrorListener { _, what, extra ->
            prepared = false
            playing = false
            errCb("Playback failed ($what/$extra)")
            true
        }
        try {
            mp.setDataSource(ctx, Uri.fromFile(File(file)))
            // Audio plays with the system media stream; prepareAsync keeps the UI responsive.
            mp.prepareAsync()
        } catch (e: Exception) {
            errCb(e.message ?: "Playback failed")
        }
        onDispose {
            runCatching { mp.stop() }
            runCatching { mp.release() }
            if (playerRef.value === mp) playerRef.value = null
        }
    }

    LaunchedEffect(playing, prepared) {
        while (playing && prepared) {
            runCatching {
                playerRef.value?.let { mp ->
                    if (mp.isPlaying) positionMs = mp.currentPosition
                }
            }
            delay(400)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (mime.startsWith("audio")) "🎵" else "🎬",
            fontSize = 52.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(mime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = {
                if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            },
            modifier = Modifier.fillMaxWidth(0.8f),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            fmtMs(positionMs) + " / " + fmtMs(durationMs),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                val mp = playerRef.value ?: return@Button
                try {
                    if (mp.isPlaying) {
                        mp.pause()
                        playing = false
                    } else {
                        if (prepared) {
                            mp.start()
                            playing = true
                        } else {
                            mp.prepareAsync()
                        }
                    }
                } catch (e: Exception) {
                    errCb(e.message ?: "Playback failed")
                }
            },
            enabled = prepared,
        ) { Text(if (playing) "Pause" else "Play") }
        if (!prepared) {
            Spacer(Modifier.height(6.dp))
            Text("Preparing…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ==========================================================================
// Host terminal settings (GET/POST /terminals/settings)
// ==========================================================================

@Composable
internal fun TerminalSettingsDialog(vm: ConduitViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var enabled by remember { mutableStateOf(false) }
    var supported by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val s = vm.loadTerminalSettingsForUi()
        if (s == null) {
            loading = false
            error = "Couldn't read terminal settings (host terminals may be unavailable)."
        } else {
            enabled = s.enabled
            supported = s.supported
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Host terminal settings") },
        text = {
            Column {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Reading settings…")
                    }
                } else {
                    if (!supported) {
                        Text(
                            "Terminals need a Linux or Mac Hermes host.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Allow host terminals", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "When off, every open host terminal closes and host dev-server previews are refused.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = enabled,
                            enabled = !busy && supported,
                            onCheckedChange = { want ->
                                if (busy) return@Switch
                                busy = true
                                error = null
                                notice = null
                                scope.launch {
                                    val res = vm.setTerminalEnabledForUi(want)
                                    if (res == null) {
                                        error = "Couldn't save terminal settings on the host."
                                    } else {
                                        enabled = res
                                        notice = if (res) "Terminals are enabled." else "Terminals are disabled; open shells were closed."
                                    }
                                    busy = false
                                }
                            },
                        )
                    }
                    if (busy) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Saving…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    notice?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "GET/POST /terminals/settings",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, enabled = !busy) { Text("Done") }
        },
    )
}
