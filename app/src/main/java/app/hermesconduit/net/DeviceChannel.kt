package app.hermesconduit.net

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.HermesConnectionService
import app.hermesconduit.MainActivity
import app.hermesconduit.data.ConnectionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Status of the out-of-band phone device channel, surfaced in Settings and the notification.
 */
data class DeviceChannelStatus(
    val running: Boolean = false,
    val state: String = "Off",
    val detail: String = "",
    val deviceId: String = "",
    val root: Boolean = false,
    val paused: Boolean = false,
    val lastOp: String = "",
    val lastOpOk: Boolean? = null,
    val lastOpMs: Long = 0L,
    val lastError: String = "",
)

/**
 * The Conduit side of the phone device channel (`docs/PHONE_AGENT_STUDY.md` §3-§4).
 *
 * Long-polls `GET /api/plugins/conduit_push/device/next` from the foreground service, runs each
 * queued op on this phone (root shell / screencap / input / uiautomator / intents / logcat) and
 * answers on `POST /api/plugins/conduit_push/device/result`. Only runs when the Settings toggle
 * "Device control from Hermes" is on, credentials are saved, and [HermesConnectionService] is
 * alive (the app is signed in / connected). Stopping the toggle or the service stops the loop
 * and removes the "Hermes device channel active" notification.
 */
object DeviceChannel {
    const val BASE = "/api/plugins/conduit_push/device"
    val CAPS = listOf("info", "screencap", "shell", "input", "ui_dump", "intent", "logcat")
    /** Advertised only while Settings → Device control → "Root stealth manager (Magisk)" is on. */
    const val STEALTH_CAP = "device-stealth"
    const val CHANNEL_ID = "hermes_device"
    const val NOTIF_ID = 2002
    const val ACTION_TURN_OFF = "app.hermesconduit.DEVICE_CHANNEL_OFF"
    private const val WAIT_S = 25
    private val ID_RE = Regex("^[A-Za-z0-9_-]{8,64}$")

    private val _status = MutableStateFlow(DeviceChannelStatus())
    val status: StateFlow<DeviceChannelStatus> = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var job: Job? = null

    /** Stable device id: ANDROID_ID when it fits the host's id rule, else a persisted random id. */
    fun deviceId(ctx: Context): String {
        val store = ConnectionStore(ctx.applicationContext)
        val saved = store.deviceId
        if (saved.isNotBlank() && ID_RE.matches(saved)) return saved
        val androidId = runCatching {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val candidate = androidId.takeIf { ID_RE.matches(it) }
            ?: ("phone-" + UUID.randomUUID().toString().replace("-", "").take(24))
        store.deviceId = candidate
        return candidate
    }

    /**
     * Bring the loop in line with the current toggle + service state. `recheck` forces a restart
     * so root (`su -c id`) and device metadata are re-read after the toggle changes.
     */
    fun sync(ctx: Context, recheck: Boolean = false) {
        val app = ctx.applicationContext
        synchronized(lock) {
            val store = ConnectionStore(app)
            val enabled = store.deviceControlEnabled
            val signedIn = store.hasCredentials()
            val serviceUp = HermesConnectionService.isRunning
            val want = enabled && signedIn && serviceUp
            if (!want) {
                job?.cancel()
                job = null
                cancelNotification(app)
                val state = when {
                    !enabled -> "Off"
                    !signedIn -> "Off — sign in to Hermes first"
                    else -> "Off — connect to Hermes to start"
                }
                _status.value = DeviceChannelStatus(
                    running = false, state = state, deviceId = deviceId(app),
                )
                return
            }
            val existing = job
            if (existing != null && existing.isActive && !recheck) return
            existing?.cancel()
            job = scope.launch { runLoop(app) }
        }
    }

    /** Foreground service started: may begin polling if the toggle is on. */
    fun onServiceStart(ctx: Context) = sync(ctx)

    /** Foreground service gone (disconnect / app closed): stop polling and drop the notification. */
    fun onServiceStop() {
        synchronized(lock) {
            job?.cancel()
            job = null
            _status.value = DeviceChannelStatus(
                running = false,
                state = "Off — connect to Hermes to start",
                deviceId = _status.value.deviceId,
            )
        }
        // No context here; the app context is cached on the first sync/start.
        lastContext?.let { cancelNotification(it) }
    }

    private var lastContext: Context? = null

    private suspend fun runLoop(app: Context) {
        lastContext = app
        val store = ConnectionStore(app)
        val id = deviceId(app)
        val name = Build.MODEL ?: "Phone"
        val model = Build.MODEL ?: ""
        val android = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        // Root is checked once per loop start; the toggle flip restarts the loop (recheck).
        val root = checkRoot()

        var lastOp = ""
        var lastOpOk: Boolean? = null
        var lastOpMs = 0L
        var lastError = ""
        var paused = false

        fun publish(state: String, detail: String = lastError, pausedNow: Boolean = paused) {
            val ok = lastOpOk
            _status.value = DeviceChannelStatus(
                running = true, state = state, detail = detail, deviceId = id, root = root,
                paused = pausedNow, lastOp = lastOp, lastOpOk = ok, lastOpMs = lastOpMs,
                lastError = lastError,
            )
        }

        postNotification(app)
        publish("Waiting for ops", detail = if (root) "root available" else "no root — rooted ops will fail")

        var api: HermesApi? = null
        var loggedIn = false
        var backoff = 1000L
        var firstPoll = true

        try {
            while (currentCoroutineContext().isActive) {
                try {
                    val client = api ?: HermesApi(
                        store.baseUrl, store.token,
                        ConnectionStore.parseExtraHeaders(store.extraHeaders),
                    ).also {
                        api = it
                        loggedIn = false
                    }
                    if (!loggedIn && store.username.isNotBlank() && store.password.isNotEmpty()) {
                        client.loginPassword(store.username, store.password, timeoutMs = 15_000)
                        loggedIn = true
                    }
                    val caps = if (store.stealthControlEnabled) CAPS + STEALTH_CAP else CAPS
                    val url = client.httpUrl("$BASE/next").newBuilder()
                        .addQueryParameter("device", id)
                        .addQueryParameter("name", name)
                        .addQueryParameter("model", model)
                        .addQueryParameter("android", android)
                        .addQueryParameter("root", if (root) "1" else "0")
                        .addQueryParameter("caps", caps.joinToString(","))
                        .addQueryParameter("wait", WAIT_S.toString())
                        .build()
                    val obj = client.getUrl(url, timeoutMs = (WAIT_S + 12) * 1000L)
                    backoff = 1000L
                    lastError = ""
                    if (obj == null) {
                        publish(if (paused) "Paused (Stop pressed)" else "Waiting for ops", detail = "empty response from host")
                        delay(1000)
                        continue
                    }
                    val stopped = (obj["stopped"] as? JsonPrimitive)?.booleanOrNull == true
                    val requests = obj["requests"] as? JsonArray ?: JsonArray(emptyList())
                    if (stopped) {
                        paused = true
                    } else if (paused) {
                        paused = false
                    }
                    if (requests.isNotEmpty()) {
                        for (el in requests) {
                            if (!currentCoroutineContext().isActive) break
                            val reqObj = el as? JsonObject ?: continue
                            val rid = (reqObj["id"] as? JsonPrimitive)?.contentOrNull ?: continue
                            val op = (reqObj["op"] as? JsonPrimitive)?.contentOrNull ?: ""
                            val args = reqObj["args"] as? JsonObject ?: buildJsonObject { }
                            if (paused) {
                                // Stop was pressed: answer as stopped, never run it.
                                val stoppedResult = buildJsonObject {
                                    put("ok", false)
                                    put("code", "stopped")
                                }
                                postResult(client, id, rid, stoppedResult)
                                lastOp = op
                                lastOpOk = false
                                lastOpMs = 0L
                                publish("Paused (Stop pressed)", detail = "answered ${op.ifBlank { "op" }} as stopped", pausedNow = true)
                                continue
                            }
                            publish("Running $op…", detail = "op ${rid.take(8)}")
                            val result = DeviceOps.execute(app, op, args)
                            postResult(client, id, rid, result)
                            lastOp = op
                            lastOpOk = (result["ok"] as? JsonPrimitive)?.booleanOrNull != false
                            lastOpMs = (result["ms"] as? JsonPrimitive)?.let { it.longOrNullCompat() } ?: 0L
                            lastError = ""
                            publish(
                                if (paused) "Paused (Stop pressed)" else "Waiting for ops",
                                detail = "last: ${op.ifBlank { "op" }} — ${if (lastOpOk == true) "ok" else "failed"} (${lastOpMs} ms)",
                                pausedNow = paused,
                            )
                        }
                    } else {
                        publish(
                            if (paused) "Paused (Stop pressed)" else if (firstPoll) "Waiting for ops" else "Waiting for ops",
                            detail = if (paused) "Stop pressed on host — pausing until it clears"
                            else if (lastOp.isNotBlank()) "last: $lastOp — ${if (lastOpOk == true) "ok" else "failed"} (${lastOpMs} ms)"
                            else if (root) "root available" else "no root — rooted ops will fail",
                        )
                        if (paused) delay(2500)
                    }
                    firstPoll = false
                    // Yield so a cancelled scope is observed promptly between polls.
                    if (!currentCoroutineContext().isActive) break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is ApiException && (e.status == 401 || e.status == 403)) loggedIn = false
                    lastError = e.message ?: e.javaClass.simpleName
                    publish("Error — retrying", detail = lastError)
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(30_000L)
                }
            }
        } finally {
            cancelNotification(app)
        }
    }

    private suspend fun postResult(api: HermesApi, device: String, id: String, result: JsonObject): Boolean {
        val body = buildJsonObject {
            put("device", device)
            put("id", id)
            put("result", result)
        }
        val res = api.post("$BASE/result", body, timeoutMs = 30_000)
        return (res?.get("taken") as? JsonPrimitive)?.booleanOrNull == true
    }

    private fun JsonPrimitive.longOrNullCompat(): Long? = contentOrNull?.toLongOrNull()

    /** `su -c id` → root when uid=0; cached for the duration of one loop run. */
    private fun checkRoot(): Boolean = runCatching {
        val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
        val finished = p.waitFor(5, TimeUnit.SECONDS)
        if (!finished) {
            runCatching { p.destroyForcibly() }
            return@runCatching false
        }
        val out = p.inputStream.bufferedReader().use { it.readText() }
        p.exitValue() == 0 && out.contains("uid=0")
    }.getOrDefault(false)

    private fun ensureChannel(app: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Device control", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Shown while Hermes can drive this phone"
                        setShowBadge(false)
                    }
                )
            }
        }
    }

    private fun postNotification(app: Context) {
        runCatching {
            ensureChannel(app)
            val open = PendingIntent.getActivity(
                app, 1, Intent(app, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val off = PendingIntent.getBroadcast(
                app, 2,
                Intent(app, DeviceChannelReceiver::class.java).setAction(ACTION_TURN_OFF),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("Hermes device channel active")
                .setContentText("Waiting for ops from Hermes — tap Turn off to stop")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setShowWhen(false)
                .setContentIntent(open)
                .addAction(0, "Turn off", off)
                .build()
            NotificationManagerCompat.from(app).notify(NOTIF_ID, n)
        }
    }

    private fun cancelNotification(app: Context) {
        runCatching { NotificationManagerCompat.from(app).cancel(NOTIF_ID) }
    }
}

/** Notification action ("Turn off") for the device channel. */
class DeviceChannelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DeviceChannel.ACTION_TURN_OFF) return
        val vm = ConduitViewModel.instance
        if (vm != null) {
            vm.setDeviceControlEnabled(false)
        } else {
            val store = ConnectionStore(context.applicationContext)
            store.deviceControlEnabled = false
            DeviceChannel.sync(context)
        }
    }
}

/**
 * Executes one device op locally with `su` and returns the result JsonObject the host's
 * device_tool expects: `{ok, out?, err?, exit?, ms?, image_b64?}`.
 */
object DeviceOps {
    private const val MAX_TEXT_BYTES = 256 * 1024
    private const val MAX_ERR_BYTES = 64 * 1024
    private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
    private const val MAX_UI_XML_BYTES = 2 * 1024 * 1024
    private const val MAX_LOGCAT_BYTES = 1024 * 1024

    private class CappedBuffer(private val cap: Int) {
        private val buf = ByteArrayOutputStream()
        var total = 0L
            private set
        var truncated = false
            private set

        fun write(bytes: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            total += len
            val room = cap - buf.size()
            if (room > 0) buf.write(bytes, off, minOf(room, len))
            if (len > room) truncated = true
        }

        fun text(): String = String(buf.toByteArray(), Charsets.UTF_8)
    }

    private data class ProcResult(
        val exit: Int,
        val out: String,
        val err: String,
        val outTruncated: Boolean,
        val errTruncated: Boolean,
        val timedOut: Boolean,
        val spawnError: String?,
    )

    private fun drain(input: InputStream, out: CappedBuffer) {
        try {
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(chunk)
                if (n <= 0) break
                out.write(chunk, 0, n)
            }
        } catch (_: Exception) {
        }
    }

    private fun runSu(
        cmd: String,
        timeoutMs: Long,
        maxOutBytes: Int = MAX_TEXT_BYTES,
        maxErrBytes: Int = MAX_ERR_BYTES,
    ): ProcResult {
        val process = try {
            ProcessBuilder("su", "-c", cmd).start()
        } catch (e: Exception) {
            return ProcResult(-1, "", "su not available: ${e.message ?: e.javaClass.simpleName}",
                false, false, false, "su not available: ${e.message ?: e.javaClass.simpleName}")
        }
        val outBuf = CappedBuffer(maxOutBytes)
        val errBuf = CappedBuffer(maxErrBytes)
        val tOut = thread(name = "conduit-su-out") { drain(process.inputStream, outBuf) }
        val tErr = thread(name = "conduit-su-err") { drain(process.errorStream, errBuf) }
        val finished = try {
            process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            false
        }
        if (!finished) {
            runCatching { process.destroyForcibly() }
        }
        runCatching { tOut.join(2000) }
        runCatching { tErr.join(2000) }
        val exit = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1
        return ProcResult(exit, outBuf.text(), errBuf.text(), outBuf.truncated, errBuf.truncated, !finished, null)
    }

    private fun result(
        ok: Boolean,
        ms: Long,
        out: String? = null,
        err: String? = null,
        exit: Int? = null,
        imageB64: String? = null,
        code: String? = null,
    ): JsonObject = buildJsonObject {
        put("ok", ok)
        put("ms", ms)
        if (exit != null) put("exit", exit)
        if (!out.isNullOrEmpty()) put("out", out)
        if (!err.isNullOrEmpty()) put("err", err)
        if (!code.isNullOrEmpty()) put("code", code)
        if (!imageB64.isNullOrEmpty()) {
            put("image_b64", imageB64)
            put("mime", "image/png")
        }
    }

    private fun fail(message: String, ms: Long, exit: Int? = null): JsonObject =
        result(false, ms, err = message, exit = exit)

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonObject.intVal(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.doubleVal(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun outText(r: ProcResult): String =
        if (r.outTruncated) r.out + "\n…[output truncated at ${MAX_TEXT_BYTES} bytes]" else r.out

    suspend fun execute(ctx: Context, op: String, args: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        try {
            when (op) {
                "info" -> opInfo(t0)
                "screencap" -> opScreencap(t0)
                "shell" -> opShell(args, t0)
                "input" -> opInput(args, t0)
                "ui_dump" -> opUiDump(t0)
                "intent" -> opIntent(args, t0)
                "logcat" -> opLogcat(args, t0)
                "stealth" -> opStealth(args, t0)
                else -> fail("unsupported op on this build: $op", elapsed(t0))
            }
        } catch (e: Exception) {
            fail("${op.ifBlank { "op" }} failed: ${e.message ?: e.javaClass.simpleName}", elapsed(t0))
        }
    }

    private fun elapsed(t0: Long): Long = System.currentTimeMillis() - t0

    private fun opInfo(t0: Long): JsonObject {
        val script = listOf(
            "echo \"model=\$(getprop ro.product.model)\"",
            "echo \"brand=\$(getprop ro.product.brand)\"",
            "echo \"device=\$(getprop ro.product.device)\"",
            "echo \"android=\$(getprop ro.build.version.release)\"",
            "echo \"sdk=\$(getprop ro.build.version.sdk)\"",
            "echo \"build=\$(getprop ro.build.display.id)\"",
            "echo \"root_uid=\$(id -u)\"",
            "echo \"identity=\$(id)\"",
            "echo \"battery=\$(dumpsys battery | grep -E 'level:|status:|powered:|temperature:' | tr '\\n' ' ')\"",
            "echo \"screen=\$(dumpsys power | grep -E 'mWakefulness=|mScreenOn=|Display Power' | head -3 | tr '\\n' ' ')\"",
            "echo \"uptime=\$(cat /proc/uptime)\"",
            "echo \"mem=\$(grep -E 'MemTotal|MemAvailable' /proc/meminfo | tr '\\n' ' ')\"",
        ).joinToString("\n")
        val r = runSu(script, 20_000)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = r.out, err = "info timed out")
        val out = r.out.trimEnd()
        if (out.isEmpty() && r.exit != 0) {
            return fail(r.err.ifBlank { "su failed (exit ${r.exit})" }, elapsed(t0), r.exit)
        }
        return result(r.exit == 0, elapsed(t0), out = out, err = r.err, exit = r.exit)
    }

    private fun opScreencap(t0: Long): JsonObject {
        val tmp = "/data/local/tmp/conduit_cap_${System.currentTimeMillis()}.png"
        val cmd = "screencap -p $tmp && base64 $tmp; rc=\$?; rm -f $tmp; exit \$rc"
        val r = runSu(cmd, 30_000, maxOutBytes = MAX_IMAGE_BYTES, maxErrBytes = 4096)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return fail("screencap timed out", elapsed(t0))
        if (r.outTruncated) return fail("screenshot too large to return", elapsed(t0))
        val b64 = r.out.filterNot { it.isWhitespace() }
        if (r.exit != 0 || b64.isEmpty()) {
            return fail(r.err.ifBlank { r.out.ifBlank { "screencap failed (exit ${r.exit})" } }.take(400), elapsed(t0), r.exit)
        }
        if (!b64.startsWith("/9j/") && !b64.startsWith("iVBOR")) {
            return fail("screencap returned unexpected data: ${b64.take(24)}", elapsed(t0), r.exit)
        }
        return result(true, elapsed(t0), imageB64 = b64, exit = 0)
    }

    private fun opShell(args: JsonObject, t0: Long): JsonObject {
        val command = args.str("command")
        if (command.isBlank()) return fail("shell needs command", elapsed(t0))
        val timeoutS = (args.doubleVal("timeout_s") ?: 20.0).coerceIn(1.0, 60.0).toLong()
        val r = runSu(command, (timeoutS + 5) * 1000L)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) {
            return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "timed out after ${timeoutS}s" })
        }
        return result(
            r.exit == 0, elapsed(t0),
            out = outText(r),
            err = if (r.errTruncated) r.err + "\n…[err truncated]" else r.err,
            exit = r.exit,
        )
    }

    private fun opInput(args: JsonObject, t0: Long): JsonObject {
        val action = args.str("action").lowercase()
        val cmd: String = when (action) {
            "tap" -> {
                val x = args.intVal("x")
                val y = args.intVal("y")
                if (x == null || y == null) return fail("tap needs x and y", elapsed(t0))
                "input tap $x $y"
            }
            "swipe" -> {
                val x1 = args.intVal("x1")
                val y1 = args.intVal("y1")
                val x2 = args.intVal("x2")
                val y2 = args.intVal("y2")
                if (x1 == null || y1 == null || x2 == null || y2 == null) {
                    return fail("swipe needs x1, y1, x2 and y2", elapsed(t0))
                }
                val dur = args.intVal("duration_ms")
                if (dur != null && dur >= 0) "input swipe $x1 $y1 $x2 $y2 $dur" else "input swipe $x1 $y1 $x2 $y2"
            }
            "text" -> {
                val text = args.str("text")
                if (text.isEmpty()) return fail("text input needs text", elapsed(t0))
                if (text.length > 2000) return fail("text takes at most 2000 characters", elapsed(t0))
                // `input text` splits on spaces; %s is the documented stand-in for a space.
                val escaped = text.replace(" ", "%s")
                "input text " + shellQuote(escaped)
            }
            "keyevent" -> {
                val key = args.str("key").trim()
                if (!Regex("^[A-Za-z0-9_]+$").matches(key)) return fail("keyevent needs a key like KEYCODE_HOME or HOME", elapsed(t0))
                "input keyevent $key"
            }
            else -> return fail("input needs action tap, swipe, text or keyevent", elapsed(t0))
        }
        val r = runSu(cmd, 20_000)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "input timed out" })
        return result(r.exit == 0, elapsed(t0), out = outText(r), err = r.err, exit = r.exit)
    }

    private fun opUiDump(t0: Long): JsonObject {
        val tmp = "/data/local/tmp/conduit_ui_${System.currentTimeMillis()}.xml"
        val cmd = "uiautomator dump $tmp >/dev/null 2>&1 && cat $tmp; rc=\$?; rm -f $tmp; exit \$rc"
        val r = runSu(cmd, 35_000, maxOutBytes = MAX_UI_XML_BYTES, maxErrBytes = 4096)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return fail("ui_dump timed out", elapsed(t0))
        val xml = r.out.trim()
        if (r.exit != 0 || xml.isEmpty() || !xml.contains("<hierarchy")) {
            return fail(
                r.err.ifBlank { "uiautomator dump failed (exit ${r.exit}${if (xml.isNotEmpty()) ": ${xml.take(200)}" else ""})" },
                elapsed(t0), r.exit,
            )
        }
        return result(true, elapsed(t0), out = if (r.outTruncated) "…[truncated]" else r.out, err = r.err, exit = r.exit)
    }

    private fun opIntent(args: JsonObject, t0: Long): JsonObject {
        val activity = args.str("activity").trim()
        val intent = args.str("intent").trim()
        val cmd = when {
            activity.isNotEmpty() -> "am start -n " + shellQuote(activity)
            intent.isNotEmpty() -> "am start $intent"
            else -> return fail("intent needs activity or intent", elapsed(t0))
        }
        val r = runSu(cmd, 20_000)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "intent timed out" })
        return result(r.exit == 0, elapsed(t0), out = outText(r), err = r.err, exit = r.exit)
    }

    private fun opLogcat(args: JsonObject, t0: Long): JsonObject {
        val lines = (args.intVal("lines") ?: 100).coerceIn(1, 5000)
        val tag = args.str("tag").trim()
        val tagArg = if (tag.isNotEmpty() && Regex("^[A-Za-z0-9_.:-]+$").matches(tag)) " -s $tag" else ""
        val cmd = "logcat -d -t $lines$tagArg"
        val r = runSu(cmd, 25_000, maxOutBytes = MAX_LOGCAT_BYTES)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "logcat timed out" })
        return result(r.exit == 0, elapsed(t0), out = outText(r), err = r.err, exit = r.exit)
    }

    // ---- Root stealth manager (study §9) ------------------------------------

    private val PKG_RE = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$")
    private val MODULE_RE = Regex("^[A-Za-z0-9_][A-Za-z0-9._-]{0,63}$")

    private fun validPackage(pkg: String): Boolean = pkg.length <= 128 && PKG_RE.matches(pkg)

    private fun validModuleId(id: String): Boolean = MODULE_RE.matches(id) && !id.contains("..")

    /** Kotlin raw strings can't hold a bare `$`; scripts below use `@` for it. */
    private fun sh(script: String): String = script.replace("@", "\$")

    private fun runStealthScript(script: String, t0: Long, what: String): JsonObject {
        val r = runSu(sh(script), 25_000, maxOutBytes = 64 * 1024, maxErrBytes = 8 * 1024)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "$what timed out" })
        return result(r.exit == 0, elapsed(t0), out = outText(r), err = r.err, exit = r.exit)
    }

    private fun opStealth(args: JsonObject, t0: Long): JsonObject {
        val action = args.str("action").trim().lowercase()
        return when (action) {
            "status" -> runStealthScript(STEALTH_STATUS_SCRIPT, t0, "stealth status")
            "denylist" -> opStealthDenylist(args, t0)
            "module" -> opStealthModule(args, t0)
            "app_reset" -> opStealthAppReset(args, t0)
            "props" -> runStealthScript(STEALTH_PROPS_SCRIPT, t0, "stealth props")
            "keybox" -> runStealthScript(STEALTH_KEYBOX_SCRIPT, t0, "stealth keybox")
            else -> fail("unknown stealth action: ${action.ifBlank { "(none)" }}", elapsed(t0))
        }
    }

    private fun opStealthDenylist(args: JsonObject, t0: Long): JsonObject {
        val deny = args.str("deny_action").trim().lowercase().ifBlank { "ls" }
        val cmd = when (deny) {
            "ls" -> "magisk --denylist ls 2>&1"
            "add", "rm" -> {
                val pkg = args.str("package").trim()
                if (!validPackage(pkg)) return fail("denylist $deny needs a valid package name", elapsed(t0))
                "magisk --denylist $deny " + shellQuote(pkg) + " 2>&1"
            }
            else -> return fail("deny_action must be ls, add or rm", elapsed(t0))
        }
        val r = runSu(cmd, 20_000, maxOutBytes = 64 * 1024, maxErrBytes = 8 * 1024)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "denylist timed out" })
        return result(r.exit == 0, elapsed(t0), out = outText(r), err = r.err, exit = r.exit)
    }

    private fun opStealthModule(args: JsonObject, t0: Long): JsonObject {
        val module = args.str("module").trim()
        if (!validModuleId(module)) return fail("stealth module needs a valid Magisk module id", elapsed(t0))
        val enable = (args["enable"] as? JsonPrimitive)?.booleanOrNull
            ?: return fail("stealth module needs enable: true or false", elapsed(t0))
        val dir = "/data/adb/modules/$module"
        val cmd = buildString {
            append("M=").append(shellQuote(dir)).append('\n')
            append("if [ ! -d \"\$M\" ]; then echo \"no such Magisk module: $module\" >&2; exit 2; fi\n")
            append("if [ -f \"\$M/disable\" ]; then echo \"before: disabled\"; else echo \"before: enabled\"; fi\n")
            if (enable) append("rm -f \"\$M/disable\" && echo \"after: enabled\"")
            else append("touch \"\$M/disable\" && echo \"after: disabled\"")
            append("\necho \"note: Zygisk modules and root-hiding changes usually take effect after a reboot.\"\n")
        }
        val r = runSu(cmd, 20_000, maxOutBytes = 8192, maxErrBytes = 4096)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "module toggle timed out" })
        return result(r.exit == 0, elapsed(t0), out = outText(r), err = r.err, exit = r.exit)
    }

    private fun opStealthAppReset(args: JsonObject, t0: Long): JsonObject {
        val pkg = args.str("package").trim()
        if (pkg.isEmpty()) return fail("app_reset needs package", elapsed(t0))
        if (!validPackage(pkg)) {
            return fail("app_reset: package must be a package name like com.example.app (no wildcards or paths)", elapsed(t0))
        }
        val q = shellQuote(pkg)
        val cmd = "out=\$(pm clear $q 2>&1); rc1=\$?; echo \"pm clear (exit \$rc1): \$out\"\n" +
            "out2=\$(am force-stop $q 2>&1); rc2=\$?; echo \"am force-stop (exit \$rc2): \${out2:-ok}\"\n" +
            "exit \$rc1"
        val r = runSu(cmd, 30_000, maxOutBytes = 8192, maxErrBytes = 4096)
        if (r.spawnError != null) return fail(r.spawnError, elapsed(t0))
        if (r.timedOut) return result(false, elapsed(t0), out = outText(r), err = r.err.ifBlank { "app_reset timed out" })
        return result(r.exit == 0, elapsed(t0), out = outText(r), err = r.err, exit = r.exit)
    }

    private val STEALTH_STATUS_SCRIPT = """
M=/data/adb/modules
echo "magisk: @(magisk -v 2>/dev/null || echo unknown) (code @(magisk -V 2>/dev/null || echo '?'))"
echo "denylist: enforce=@(magisk --sqlite "SELECT value FROM settings WHERE key='denylist'" 2>/dev/null | sed 's/.*=//') entries=@(magisk --denylist ls 2>/dev/null | wc -l | tr -d ' ')"
echo "zygisk: @(magisk --sqlite "SELECT value FROM settings WHERE key='zygisk'" 2>/dev/null | sed 's/.*=//')"
echo "-- modules --"
n=0; dis=0
for d in "@M"/*; do
  [ -d "@d" ] || continue
  id=@(basename "@d")
  [ "@id" = "update" ] && continue
  name=@(grep -m1 '^name=' "@d/module.prop" 2>/dev/null | cut -d= -f2-)
  ver=@(grep -m1 '^version=' "@d/module.prop" 2>/dev/null | cut -d= -f2-)
  st=enabled
  if [ -f "@d/disable" ]; then st=disabled; dis=@((dis+1)); fi
  if [ -f "@d/remove" ]; then st=remove; fi
  n=@((n+1))
  echo "@id | @{name:-@id} | @{ver:-?} | @st"
done
echo "-- modules: @n total, @dis disabled --"
echo "-- stealth stack --"
[ -d "@M/zygisk_shamiko" ] && echo "shamiko: @(grep -m1 '^version=' "@M/zygisk_shamiko/module.prop" 2>/dev/null | cut -d= -f2-) (@(grep -m1 '^description=' "@M/zygisk_shamiko/module.prop" 2>/dev/null | cut -d= -f2- | cut -c1-80))"
[ -d "@M/zygisk-assistant" ] && echo "zygisk-assistant: @(grep -m1 '^version=' "@M/zygisk-assistant/module.prop" 2>/dev/null | cut -d= -f2-)"
[ -d "@M/tricky_store" ] && echo "tricky_store: @( [ -f "@M/tricky_store/disable" ] && echo DISABLED || echo enabled ), keybox=@([ -f /data/adb/tricky_store/keybox.xml ] && echo present || echo absent), targets=@( [ -f /data/adb/tricky_store/target.txt ] && wc -l < /data/adb/tricky_store/target.txt | tr -d ' ' || echo 0)"
[ -f /data/adb/tricky_store/keybox.xml ] && echo "keybox.xml: @(stat -c '%s bytes, mtime %y' /data/adb/tricky_store/keybox.xml 2>/dev/null)"
pif=""
for d in "@M"/*; do
  [ -d "@d" ] || continue
  if [ "@(basename "@d")" = "playintegrityfix" ] || grep -qm1 '^name=.*Play Integrity' "@d/module.prop" 2>/dev/null; then pif="@d"; break; fi
done
if [ -n "@pif" ]; then
  echo "pif: @(basename "@pif") @(grep -m1 '^version=' "@pif/module.prop" 2>/dev/null | cut -d= -f2-), @([ -f "@pif/disable" ] && echo DISABLED || echo enabled)"
  for f in "@pif/custom.pif.prop" "@pif/pif.json" /data/adb/pif.json; do
    [ -f "@f" ] && echo "pif config: @f (@(stat -c %s "@f" 2>/dev/null) bytes, sha256 @(sha256sum "@f" 2>/dev/null | cut -c1-16))"
  done
fi
[ -d "@M/sensitive_props" ] && echo "sensitive_props: present @(grep -m1 '^version=' "@M/sensitive_props/module.prop" 2>/dev/null | cut -d= -f2-), @([ -f "@M/sensitive_props/disable" ] && echo DISABLED || echo enabled)"
""".trimIndent()

    private val STEALTH_PROPS_SCRIPT = """
echo "-- sensitive_props --"
ls -la /data/adb/modules/sensitive_props 2>&1 | head -20
for f in /data/adb/modules/sensitive_props/module.prop /data/adb/modules/sensitive_props/resetprop.sh; do
  if [ -f "@f" ]; then echo "-- @f --"; head -c 1200 "@f"; echo; fi
done
echo "-- PIF --"
ls -la /data/adb/modules/playintegrityfix 2>&1 | head -25
for f in /data/adb/modules/playintegrityfix/custom.pif.prop /data/adb/modules/playintegrityfix/pif.json /data/adb/pif.json; do
  if [ -f "@f" ]; then echo "-- @f --"; head -c 1600 "@f"; echo; fi
done
""".trimIndent()

    private val STEALTH_KEYBOX_SCRIPT = """
f=/data/adb/tricky_store/keybox.xml
if [ -f "@f" ]; then
  echo "keybox.xml: present @(stat -c '%s bytes, mtime %y' "@f" 2>/dev/null)"
  echo "first: @(head -1 "@f" | cut -c1-200)"
  echo "sha256: @(sha256sum "@f" 2>/dev/null | cut -c1-32)"
else
  echo "keybox.xml: absent"
fi
t=/data/adb/tricky_store/target.txt
if [ -f "@t" ]; then echo "target.txt: @(wc -l < "@t" | tr -d ' ') lines, mtime @(stat -c %y "@t" 2>/dev/null)"; else echo "target.txt: absent"; fi
[ -d /data/adb/tricky_store/key_db ] && echo "key_db: @(ls /data/adb/tricky_store/key_db 2>/dev/null | wc -l | tr -d ' ') files"
[ -f /data/adb/tricky_store/tee_status ] && echo "tee_status: @(head -c 100 /data/adb/tricky_store/tee_status 2>/dev/null)"
""".trimIndent()
}
