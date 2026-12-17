package app.hermesconduit.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, message: String) : Exception("HTTP $status: $message")

private val API_ERR_JSON = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * User-facing message out of an [ApiException]: FastAPI `{"detail":"…"}` (Kanban/feeds refusals
 * like 400/409 are meant to be shown verbatim) or a Feeds `{"detail":"…","code":"…"}`, falling
 * back to the raw body. `ApiException.message` is `"HTTP <status>: <body>"`.
 */
fun apiErrorDetail(e: ApiException): String {
    val raw = e.message ?: return "HTTP ${e.status}"
    val body = raw.substringAfter("HTTP ${e.status}: ", raw).trim()
    val obj = runCatching { API_ERR_JSON.parseToJsonElement(body) as? JsonObject }.getOrNull()
        ?: return body.ifBlank { "HTTP ${e.status}" }
    val detail = obj["detail"]
    val text = when (detail) {
        is JsonPrimitive -> detail.content
        else -> null
    }
    return text?.takeIf { it.isNotBlank() } ?: body.ifBlank { "HTTP ${e.status}" }
}

class RpcException(message: String) : Exception(message)

class BinaryResponse(val bytes: ByteArray, val contentType: String?)

/** Raw text response (e.g. `GET /pages/{id}/html`, which is text/html not JSON). */
class TextResponse(val body: String, val contentType: String?, val headers: Map<String, String>) {
    fun header(name: String): String? = headers[name.lowercase()]
}

/**
 * REST + WebSocket transport for a Hermes dashboard/gateway.
 *
 * Auth: either dashboard username/password (POST /auth/password-login, provider "basic") that
 * sets a session cookie, or a bearer API token. Every socket upgrade mints a single-use ticket
 * with POST /api/auth/ws-ticket and dials /api/ws?ticket=... The socket speaks
 * newline-delimited JSON-RPC 2.0 (hermes-agent tui_gateway/ws.py) and pushes `event`
 * notifications (type / session_id / payload).
 */
class HermesApi(
    baseUrl: String,
    private val token: String,
    private val extraHeaders: Map<String, String> = emptyMap(),
) {
    val baseUrl: String = baseUrl.trim().trimEnd('/')

    private val cookieJar = object : CookieJar {
        private val store = ConcurrentHashMap<String, Cookie>()
        private fun key(c: Cookie) = "${c.name}@${c.domain}@${c.path}"
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (c in cookies) store[key(c)] = c
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store.values.filter { it.matches(url) }
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun httpUrl(path: String): HttpUrl {
        val u = (baseUrl + path).toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid base URL: $baseUrl")
        return u
    }

    fun wsUrl(ticket: String): String {
        // OkHttp's newWebSocket() dials the plain http(s) URL and performs the upgrade
        // itself; a ws:// or wss:// scheme is rejected with "unexpected scheme".
        return httpUrl("/api/ws").newBuilder().addQueryParameter("ticket", ticket).build().toString()
    }

    /**
     * WebSocket URL for an arbitrary plugin path (e.g. `/api/plugins/kanban/events`), with the
     * single-use `ticket` and extra query params (`board`, `since`). Dial it with
     * `api.client.newWebSocket(...)` like the other plugin sockets.
     */
    fun wsPathUrl(path: String, ticket: String, params: Map<String, String> = emptyMap()): String {
        val b = httpUrl(path).newBuilder().addQueryParameter("ticket", ticket)
        for ((k, v) in params) b.addQueryParameter(k, v)
        return b.build().toString()
    }

    private fun Request.Builder.auth(): Request.Builder = apply {
        if (token.isNotBlank()) header("Authorization", "Bearer $token")
        header("X-Conduit-Client", "android")
        for ((name, value) in extraHeaders) {
            if (name.equals("Authorization", true) || name.equals("X-Conduit-Client", true)) continue
            runCatching { header(name, value) }
        }
    }

    /**
     * Request builder for a same-host WebSocket handshake: `X-Conduit-Client` plus the extra
     * headers (Cloudflare Access needs them on the upgrade too). Auth travels as the ws ticket.
     */
    fun wsRequestBuilder(url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("X-Conduit-Client", "android")
        .apply {
            for ((name, value) in extraHeaders) {
                if (name.equals("Authorization", true) || name.equals("X-Conduit-Client", true)) continue
                runCatching { header(name, value) }
            }
        }

    /** A same-host [Request.Builder] carrying the dashboard's bearer/cookie auth (for interceptors). */
    fun newAuthedRequest(url: HttpUrl): Request.Builder = Request.Builder().url(url).auth()

    /** Dashboard sign-in. Provider "basic" is the built-in username/password provider. */
    suspend fun loginPassword(username: String, password: String, provider: String = "basic", timeoutMs: Long = 0) =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("provider", provider)
                put("username", username)
                put("password", password)
            }.toString()
            val req = Request.Builder()
                .url(httpUrl("/auth/password-login"))
                .post(body.toRequestBody(JSON_MEDIA))
                .header("X-Conduit-Client", "android")
                .apply {
                    for ((name, value) in extraHeaders) {
                        if (name.equals("X-Conduit-Client", true)) continue
                        runCatching { header(name, value) }
                    }
                }
                .build()
            val call = client.newCall(req)
            if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            call.execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(resp.code, text.take(300))
            }
        }

    suspend fun mintTicket(timeoutMs: Long = 10_000): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(httpUrl("/api/auth/ws-ticket"))
            .post("{}".toRequestBody(JSON_MEDIA))
            .auth()
            .build()
        val call = client.newCall(req)
        if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        call.execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, body.take(300))
            val obj = json.parseToJsonElement(body) as? JsonObject
                ?: throw ApiException(resp.code, "invalid ws-ticket response")
            (obj["ticket"] as? JsonPrimitive)?.content
                ?: throw ApiException(resp.code, "no ticket in response")
        }
    }

    /**
     * Run a JSON request. `timeoutMs > 0` caps the whole call (the shared client has no read
     * timeout, which the socket-free REST routes can't rely on: plugin extras can take 30-110 s).
     */
    private fun executeJson(req: Request, timeoutMs: Long): JsonObject? {
        val call = client.newCall(req)
        if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        call.execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, text.take(300))
            return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        }
    }

    suspend fun get(path: String, timeoutMs: Long = 0): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(httpUrl(path)).get().auth().build()
        executeJson(req, timeoutMs)
    }

    /** GET a pre-built same-host URL (query params included), with the same auth headers. */
    suspend fun getUrl(url: HttpUrl, timeoutMs: Long = 0): JsonObject? = withContext(Dispatchers.IO) {
        val req = newAuthedRequest(url).get().build()
        executeJson(req, timeoutMs)
    }

    suspend fun post(path: String, body: JsonObject, timeoutMs: Long = 0): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(httpUrl(path)).post(body.toString().toRequestBody(JSON_MEDIA)).auth().build()
        executeJson(req, timeoutMs)
    }

    suspend fun put(path: String, body: JsonObject, timeoutMs: Long = 0): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(httpUrl(path)).put(body.toString().toRequestBody(JSON_MEDIA)).auth().build()
        executeJson(req, timeoutMs)
    }

    suspend fun patch(path: String, body: JsonObject, timeoutMs: Long = 0): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(httpUrl(path)).patch(body.toString().toRequestBody(JSON_MEDIA)).auth().build()
        executeJson(req, timeoutMs)
    }

    suspend fun delete(path: String, timeoutMs: Long = 0): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(httpUrl(path)).delete().auth().build()
        executeJson(req, timeoutMs)
    }

    /**
     * Multipart upload (Kanban attachment: `POST /tasks/{id}/attachments` field `file` + form
     * fields). Same auth/cookie handling as the JSON helpers; errors throw [ApiException].
     */
    suspend fun postMultipart(
        path: String,
        fieldName: String,
        fileName: String,
        contentType: String?,
        bytes: ByteArray,
        formFields: Map<String, String> = emptyMap(),
        timeoutMs: Long = 0,
    ): JsonObject? = withContext(Dispatchers.IO) {
        val media = contentType?.takeIf { it.isNotBlank() }?.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
        builder.addFormDataPart(fieldName, fileName, bytes.toRequestBody(media))
        for ((k, v) in formFields) builder.addFormDataPart(k, v)
        val req = Request.Builder().url(httpUrl(path)).post(builder.build()).auth().build()
        executeJson(req, timeoutMs)
    }

    /** Raw text GET (Live Page HTML, etc). Throws [ApiException] on non-2xx like the JSON helpers. */
    suspend fun getText(path: String, timeoutMs: Long = 0): TextResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(httpUrl(path)).get().auth().build()
        val call = client.newCall(req)
        if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        call.execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, text.take(300))
            val headers = LinkedHashMap<String, String>()
            for (name in resp.headers.names()) headers[name.lowercase()] = resp.header(name) ?: ""
            TextResponse(text, resp.header("Content-Type"), headers)
        }
    }

    /**
     * Stream an authenticated host file/resource to [dest] without holding it in memory
     * (`/api/fs/download` for large artifacts). Writes to a `.part` sibling and renames at the
     * end. Returns null on success, or a readable error (`HTTP <code>: <detail>`) otherwise.
     */
    suspend fun downloadToFile(
        pathOrUrl: String,
        dest: File,
        timeoutMs: Long = 0,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ): String? = withContext(Dispatchers.IO) {
        val url = if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            pathOrUrl.toHttpUrlOrNull()
        } else {
            httpUrl(pathOrUrl)
        } ?: return@withContext "Invalid URL"
        val baseHost = httpUrl("/").host
        val builder = Request.Builder().url(url).get()
        if (url.host == baseHost) builder.auth() else builder.header("X-Conduit-Client", "android")
        val call = client.newCall(builder.build())
        if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        val part = File(dest.parentFile, dest.name + ".part")
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val text = resp.body?.string().orEmpty().take(600)
                    val detail = runCatching {
                        (json.parseToJsonElement(text) as? JsonObject)?.get("detail")?.let { el ->
                            (el as? JsonPrimitive)?.content
                        }
                    }.getOrNull()
                    val shown = detail?.takeIf { it.isNotBlank() } ?: text
                    return@withContext "HTTP ${resp.code}: ${shown.ifBlank { resp.message }}"
                }
                val body = resp.body ?: return@withContext "Empty response"
                val total = body.contentLength().takeIf { it >= 0 }
                dest.parentFile?.mkdirs()
                part.delete()
                var done = 0L
                part.outputStream().use { out ->
                    val source = body.source()
                    val buf = ByteArray(64 * 1024)
                    while (!source.exhausted()) {
                        val n = source.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                    out.flush()
                }
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
            }
            null
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            e.message ?: "Download failed"
        }
    }

    /** Fetch raw bytes for card media/images (same dashboard gets auth; external hosts do not). */
    suspend fun getBinary(urlOrPath: String, timeoutMs: Long = 20_000): BinaryResponse? = withContext(Dispatchers.IO) {
        val url = if (urlOrPath.startsWith("http://") || urlOrPath.startsWith("https://")) {
            urlOrPath.toHttpUrlOrNull()
        } else {
            httpUrl(urlOrPath)
        } ?: return@withContext null
        val baseHost = httpUrl("/").host
        val builder = Request.Builder().url(url).get()
        if (url.host == baseHost) builder.auth() else builder.header("X-Conduit-Client", "android")
        val call = client.newCall(builder.build())
        if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        call.execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            val bytes = resp.body?.bytes() ?: return@withContext null
            BinaryResponse(bytes, resp.header("Content-Type"))
        }
    }

    companion object {
        val JSON_MEDIA = "application/json".toMediaType()
    }
}
