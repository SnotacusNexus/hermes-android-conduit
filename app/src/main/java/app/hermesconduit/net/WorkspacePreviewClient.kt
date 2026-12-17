package app.hermesconduit.net

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * WebView request relay for the host's dev-server preview (docs/CONTRACT_CARDS.md §5.7).
 *
 * The page is loaded from [PSEUDO_ORIGIN]; every request to that origin (and to
 * `localhost:<port>` / `127.0.0.1:<port>` for absolute URLs the dev server hands back) is
 * forwarded through `ANY /api/plugins/conduit_push/workspace/preview/{port}/{path}`. The page's
 * own headers ride in `X-Conduit-Page-Headers`; the wrapper's `X-Conduit-Page-Status` and
 * `X-Conduit-Page-Headers` become the WebResourceResponse status/headers, so the dev server's
 * Content-Type, redirects and cookies behave as if the phone were the host.
 *
 * Only GET/HEAD are relayed: WebResourceRequest exposes no request body for POST/PUT/PATCH.
 */
class WorkspacePreviewClient(private val api: HermesApi) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val hopHeaders = setOf(
        "connection", "keep-alive", "proxy-connection", "proxy-authenticate",
        "proxy-authorization", "te", "trailer", "transfer-encoding", "upgrade", "host",
        "content-length", "content-encoding", "accept-encoding",
    )

    /** Load this pseudo URL in the preview WebView; every subresource is intercepted too. */
    fun startUrl(path: String): String {
        val raw = path.trim().ifBlank { "/" }
        val query = raw.substringAfter('?', "")
        val rawPath = raw.substringBefore('?').let { if (it.startsWith("/")) it else "/$it" }
        val encodedPath = rawPath.split('/').joinToString("/") { Uri.encode(it) }
        val q = Uri.encode(query, "=&%+-._~:/?@!$'()*,;")
        return PSEUDO_ORIGIN + encodedPath + if (query.isNotEmpty()) "?$q" else ""
    }

    fun intercept(port: Int, request: WebResourceRequest?): WebResourceResponse? {
        val uri = request?.url ?: return null
        val host = uri.host?.lowercase() ?: ""
        val matchesPseudo = host == PSEUDO_HOST
        val matchesLoopback = (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]") &&
            (uri.port == port || uri.port == -1)
        if (!matchesPseudo && !matchesLoopback) return null

        val method = (request.method ?: "GET").uppercase()
        if (method != "GET" && method != "HEAD") {
            return errorResponse(
                405, "Method not allowed",
                "This preview relay supports GET/HEAD only (the WebView interceptor cannot read a request body). " +
                    "The page requested $method ${uri.encodedPath}.",
            )
        }

        val target = (uri.encodedPath.orEmpty().ifBlank { "/" }) +
            (uri.encodedQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" } ?: "")
        val path = "/api/plugins/conduit_push/workspace/preview/$port$target"

        val pageHeaders = buildJsonArray {
            for ((rawName, rawValue) in request.requestHeaders.orEmpty()) {
                val name = rawName.trim()
                val lower = name.lowercase()
                if (lower in hopHeaders || lower == "cookie" || lower == "authorization" ||
                    lower == "x-conduit-client" || lower.startsWith("x-conduit-")) continue
                if (name.isEmpty() || !name.all { it.code in 0x21..0x7e }) continue
                var value = rawValue
                if (lower == "origin" && value.contains(PSEUDO_HOST)) {
                    value = "http://localhost:$port"
                } else if (lower == "referer" && value.contains(PSEUDO_HOST)) {
                    value = value.replace(PSEUDO_ORIGIN, "http://localhost:$port")
                }
                if (value.any { it == '\r' || it == '\n' || it == '\u0000' || it.code < 0x20 && it != '\t' }) continue
                if (!value.all { it.code in 0x20..0x7e || it == '\t' }) continue
                add(buildJsonArray { add(JsonPrimitive(name)); add(JsonPrimitive(value)) })
            }
        }.toString()

        val url = try {
            api.httpUrl(path)
        } catch (e: Exception) {
            return errorResponse(400, "Bad preview path", e.message ?: "Invalid preview URL")
        }
        val reqBuilder = api.newAuthedRequest(url)
            .header("X-Conduit-Page-Headers", pageHeaders)
        val req: Request = if (method == "HEAD") reqBuilder.head().build() else reqBuilder.get().build()
        val call = api.client.newCall(req)
        call.timeout().timeout(135_000, java.util.concurrent.TimeUnit.MILLISECONDS)

        val response: Response = try {
            call.execute()
        } catch (e: Exception) {
            return errorResponse(
                502, "Preview failed",
                "Couldn't reach the Hermes host for this preview: ${e.message ?: "network error"}",
            )
        }

        if (!response.isSuccessful) {
            val raw = runCatching { response.body?.string().orEmpty() }.getOrDefault("").take(1200)
            response.close()
            val detail = runCatching {
                (json.parseToJsonElement(raw) as? JsonObject)?.get("detail")?.let { el ->
                    (el as? JsonPrimitive)?.content
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: raw.ifBlank { "HTTP ${response.code}" }
            return errorResponse(response.code, "Preview unavailable", friendlyError(response.code, detail, port))
        }

        val pageStatus = response.header("X-Conduit-Page-Status")?.trim()?.toIntOrNull() ?: 200
        val pageHeadersRaw = response.header("X-Conduit-Page-Headers")
        val responseHeaders = LinkedHashMap<String, String>()
        var contentType: String? = null
        for (pair in parseHeaderPairs(pageHeadersRaw)) {
            val lower = pair.first.lowercase()
            if (lower == "content-length" || lower == "content-encoding" ||
                lower == "transfer-encoding" || lower == "connection") continue
            responseHeaders[lower] = pair.second
            if (lower == "content-type") contentType = pair.second
        }
        val mime = contentType?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
            ?: guessMime(uri.encodedPath.orEmpty().ifBlank { "/" })
        val charset = contentType?.let(::charsetFrom)
            ?: if (isTextual(mime)) "utf-8" else null

        val bodyStream: InputStream = if (method == "HEAD") {
            response.close()
            ByteArrayInputStream(ByteArray(0))
        } else {
            val body = response.body
            if (body == null) {
                response.close()
                ByteArrayInputStream(ByteArray(0))
            } else {
                wrapStream(body.byteStream(), response)
            }
        }
        return WebResourceResponse(
            mime,
            charset,
            pageStatus.coerceIn(100, 599),
            reasonPhrase(pageStatus),
            responseHeaders,
            bodyStream,
        )
    }

    private fun parseHeaderPairs(raw: String?): List<Pair<String, String>> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        val parsed = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        for (el in parsed) {
            val arr = el as? JsonArray ?: continue
            if (arr.size != 2) continue
            val name = (arr[0] as? JsonPrimitive)?.content ?: continue
            val value = (arr[1] as? JsonPrimitive)?.content ?: continue
            if (name.isBlank()) continue
            out.add(name.trim() to value)
        }
        return out
    }

    private fun friendlyError(status: Int, detail: String, port: Int): String {
        val lower = detail.lowercase()
        return when {
            detail.contains("Nothing on this host answers on port $port") ||
                lower.contains("nothing on this host answers") ->
                "$detail\n\nNo dev server is running on the Hermes host at port $port. " +
                    "Start one in Host terminals (for example `npm run dev` or `python3 -m http.server $port`), " +
                    "then reload the preview."
            status == 403 && lower.contains("terminals") ->
                "$detail\n\nEnable host terminals (Host terminals → Settings) to allow host page previews."
            status == 403 && lower.contains("hosted") ->
                "$detail\n\nHost dev-server previews are unavailable on a hosted Hermes."
            status == 504 -> "$detail\n\nThe dev server on port $port took too long to answer (it may still be compiling)."
            status == 431 -> "$detail\n\nThe page sent too many headers for the preview relay."
            status == 413 -> "$detail\n\nThe request body is larger than the preview relay allows (16 MB)."
            else -> detail
        }
    }

    private fun errorResponse(status: Int, title: String, detail: String): WebResourceResponse {
        val html = "<!doctype html><html><head><meta name='viewport' " +
            "content='width=device-width, initial-scale=1'><style>" +
            "body{font-family:sans-serif;padding:20px;line-height:1.4;background:#111;color:#eee}" +
            "h2{margin:0 0 10px;font-size:18px}p{white-space:pre-wrap;font-size:14px;color:#ddd}" +
            "code{word-break:break-word}" +
            "</style></head><body><h2>${escapeHtml(title)} (HTTP $status)</h2>" +
            "<p>${escapeHtml(detail)}</p></body></html>"
        return WebResourceResponse(
            "text/html",
            "utf-8",
            200,
            "OK",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)),
        )
    }

    private fun wrapStream(raw: InputStream, response: Response): InputStream = object : InputStream() {
        override fun read(): Int = raw.read()
        override fun read(b: ByteArray): Int = raw.read(b)
        override fun read(b: ByteArray, off: Int, len: Int): Int = raw.read(b, off, len)
        override fun available(): Int = raw.available()
        override fun skip(n: Long): Long = raw.skip(n)
        override fun close() {
            runCatching { raw.close() }
            runCatching { response.close() }
        }
    }

    private fun guessMime(path: String): String {
        val ext = path.substringAfterLast('?', path).substringAfterLast('.', "").lowercase()
        return when (ext) {
            "html", "htm" -> "text/html"
            "js", "mjs", "cjs" -> "application/javascript"
            "css" -> "text/css"
            "json", "map" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "wasm" -> "application/wasm"
            "txt" -> "text/plain"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            else -> "application/octet-stream"
        }
    }

    private fun isTextual(mime: String?): Boolean {
        val m = mime?.lowercase() ?: return false
        return m.startsWith("text/") || m.contains("javascript") || m.contains("json") ||
            m.contains("xml") || m.contains("svg")
    }

    private fun charsetFrom(contentType: String): String? {
        val part = contentType.split(';').map { it.trim() }.firstOrNull { it.lowercase().startsWith("charset=") }
        return part?.substringAfter('=')?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        201 -> "Created"
        204 -> "No Content"
        301 -> "Moved Permanently"
        302 -> "Found"
        303 -> "See Other"
        304 -> "Not Modified"
        307 -> "Temporary Redirect"
        308 -> "Permanent Redirect"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        500 -> "Internal Server Error"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        504 -> "Gateway Timeout"
        else -> "OK"
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    companion object {
        const val PSEUDO_HOST = "conduit-workspace-preview.local"
        const val PSEUDO_ORIGIN = "http://$PSEUDO_HOST"
    }
}
