package app.hermesconduit.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** An APK published on the download portal (https://download.gophernuttz.us). */
data class UpdateRelease(
    val name: String,
    val url: String,
    val modifiedMillis: Long,
    val sizeBytes: Long,
    val sizeLabel: String,
)

/**
 * In-app update source: the public download portal.
 *
 * `GET /api/files` → `{files:[{name,size_bytes,modified_timestamp,modified,size}],...}`
 * `GET /download/<name>` serves the APK (Range supported; plain full GET is fine).
 * The publish path on the host is /var/www/downloads, published as both
 * hermes-conduit-latest.apk and hermes-conduit-<version>-debug-<date>.apk.
 */
object AppUpdater {
    const val PORTAL_BASE = "https://download.gophernuttz.us"
    const val LATEST_NAME = "hermes-conduit-latest.apk"
    private const val PREFIX = "hermes-conduit-"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000L -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }

    /** Newest Conduit APK on the portal: prefers `hermes-conduit-latest.apk`, else newest by mtime. */
    suspend fun fetchLatest(): UpdateRelease? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$PORTAL_BASE/api/files").get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiException(resp.code, "portal /api/files")
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@withContext null
            val files = root["files"] as? JsonArray ?: return@withContext null
            val candidates = files.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = (o["name"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                if (!name.startsWith(PREFIX) || !name.endsWith(".apk")) return@mapNotNull null
                val ts = (o["modified_timestamp"] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }
                    ?: 0.0
                val sizeBytes = (o["size_bytes"] as? JsonPrimitive)?.longOrNull
                    ?: ((o["size"] as? JsonPrimitive)?.content?.let { parseSizeLabel(it) } ?: 0L)
                val sizeLabel = (o["size"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                    ?: formatBytes(sizeBytes)
                val url = "$PORTAL_BASE/download/" + name
                UpdateRelease(name, url, (ts * 1000.0).toLong(), sizeBytes, sizeLabel)
            }
            if (candidates.isEmpty()) return@withContext null
            candidates.firstOrNull { it.name == LATEST_NAME }
                ?: candidates.maxByOrNull { it.modifiedMillis }
        }
    }

    private fun parseSizeLabel(s: String): Long {
        val m = Regex("""([\d.]+)\s*([KMG]?)B?""", RegexOption.IGNORE_CASE).find(s) ?: return 0L
        val n = m.groupValues[1].toDoubleOrNull() ?: return 0L
        val mult = when (m.groupValues[2].uppercase()) {
            "G" -> 1_000_000_000.0
            "M" -> 1_000_000.0
            "K" -> 1_000.0
            else -> 1.0
        }
        return (n * mult).toLong()
    }

    /**
     * Stream the APK to [dest], reporting (bytesDone, totalBytes) throttled to ~8 updates/sec.
     * Throws on non-2xx / IO error; callers surface the message in the status line.
     */
    suspend fun download(release: UpdateRelease, dest: File, onProgress: (Long, Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val url = release.url.toHttpUrlOrNull() ?: throw IllegalArgumentException("Bad update URL")
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException(resp.code, "download ${release.name}")
                val body = resp.body ?: throw IllegalStateException("empty response")
                val total = body.contentLength().takeIf { it > 0 } ?: release.sizeBytes
                dest.parentFile?.mkdirs()
                body.byteStream().use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        var done = 0L
                        var lastReport = 0L
                        onProgress(0L, total)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 120 || (total > 0 && done >= total)) {
                                lastReport = now
                                onProgress(done, total)
                            }
                        }
                        out.flush()
                        onProgress(done, total)
                    }
                }
            }
        }
}
