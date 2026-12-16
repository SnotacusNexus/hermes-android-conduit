package app.hermesconduit.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, message: String) : Exception("HTTP $status: $message")

class RpcException(message: String) : Exception(message)

/**
 * REST + WebSocket transport for a Hermes dashboard/gateway.
 *
 * Auth: an optional bearer token (the dashboard API key). Every socket upgrade mints a
 * single-use ticket with POST /api/auth/ws-ticket and dials /api/ws?ticket=... The socket
 * speaks newline-delimited JSON-RPC 2.0 (tui_gateway/ws.py) and pushes `event`
 * notifications (type / session_id / payload).
 */
class HermesApi(baseUrl: String, private val token: String) {
    val baseUrl: String = baseUrl.trim().trimEnd('/')

    val client: OkHttpClient = OkHttpClient.Builder()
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
        val http = httpUrl("/api/ws").newBuilder().addQueryParameter("ticket", ticket).build()
        return http.newBuilder()
            .scheme(if (http.isHttps) "wss" else "ws")
            .build().toString()
    }

    private fun Request.Builder.auth(): Request.Builder = apply {
        if (token.isNotBlank()) header("Authorization", "Bearer $token")
        header("X-Conduit-Client", "android")
    }

    suspend fun mintTicket(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(httpUrl("/api/auth/ws-ticket"))
            .post("{}".toRequestBody(JSON_MEDIA))
            .auth()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, body.take(300))
            val obj = json.parseToJsonElement(body) as? JsonObject
                ?: throw ApiException(resp.code, "invalid ws-ticket response")
            (obj["ticket"] as? JsonPrimitive)?.content
                ?: throw ApiException(resp.code, "no ticket in response")
        }
    }

    suspend fun get(path: String): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(httpUrl(path)).get().auth().build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, body.take(300))
            json.parseToJsonElement(body) as? JsonObject
        }
    }

    companion object {
        val JSON_MEDIA = "application/json".toMediaType()
    }
}
