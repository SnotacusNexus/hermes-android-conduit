package app.hermesconduit

import android.content.Context
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.model.PulseResult
import app.hermesconduit.model.arr
import app.hermesconduit.model.bool
import app.hermesconduit.model.int
import app.hermesconduit.model.num
import app.hermesconduit.model.obj
import app.hermesconduit.model.parseBotRoster
import app.hermesconduit.model.str
import app.hermesconduit.net.ConduitExtras
import app.hermesconduit.net.HermesApi
import app.hermesconduit.net.HermesRpc
import app.hermesconduit.net.PulseClient
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Refreshes widget caches with the stored connection credentials (password login cookie or
 * bearer token from [ConnectionStore]) using short REST/RPC calls — no WebSocket needed except a
 * brief `profiles.list` for the Bots widget. Every failure keeps the last cached data so the
 * widgets never blank out or crash.
 */
object WidgetUpdater {

    /** Build an authenticated [HermesApi] from stored creds; null when not configured/reachable. */
    suspend fun apiFor(context: Context): HermesApi? {
        val store = ConnectionStore(context)
        if (store.baseUrl.isBlank()) return null
        val api = HermesApi(store.baseUrl, store.token, ConnectionStore.parseExtraHeaders(store.extraHeaders))
        if (store.username.isNotBlank() && store.password.isNotEmpty()) {
            try {
                api.loginPassword(store.username, store.password, timeoutMs = 8_000)
            } catch (_: Exception) {
                return null
            }
        }
        return api
    }

    suspend fun refreshPulse(context: Context) {
        val api = apiFor(context) ?: return
        try {
            val extras = ConduitExtras(api)
            val caps = extras.loadCapabilities()
            val client = PulseClient(api, extras)
            if (!client.has("pulse_feed")) {
                WidgetCache.savePulse(
                    context,
                    PulseWidgetData(emptyText = "Pulse isn't available on this host"),
                )
                return
            }
            if (client.has("pulse")) {
                val st = client.state()
                if (st is PulseResult.Ok && !st.value.enabled) {
                    WidgetCache.savePulse(context, PulseWidgetData(emptyText = "Pulse is off"))
                    return
                }
            }
            val r = client.feed(proposals = client.has("pulse_proposals"), looks = client.has("pulse_looks"))
            if (r is PulseResult.Ok) {
                WidgetCache.savePulse(context, WidgetCache.pulseDataFromFeed(r.value, caps))
            }
        } catch (_: Exception) {
            // keep cached data
        }
    }

    suspend fun refreshInbox(context: Context) {
        val api = apiFor(context) ?: return
        try {
            val extras = ConduitExtras(api)
            extras.loadCapabilities()
            if (!extras.has("feeds")) {
                WidgetCache.saveInbox(
                    context,
                    InboxWidgetData(unread = 0, emptyText = "Feeds aren't available on this host"),
                )
                return
            }
            val listing = extras.feeds() ?: return
            val reportList = extras.feedReports(unread = true, unmuted = true, limit = 3)?.reports
            WidgetCache.saveInbox(context, WidgetCache.inboxDataFromListing(listing.feeds, reportList))
        } catch (_: Exception) {
            // keep cached data
        }
    }

    suspend fun refreshBots(context: Context) {
        val api = apiFor(context) ?: return
        val rpc = HermesRpc(api)
        try {
            val res = withTimeoutOrNull(9_000) {
                rpc.connect()
                rpc.call("profiles.list", buildJsonObject { }, timeoutMs = 7_000) as? JsonObject
            } ?: return
            val roster = parseBotRoster(res) ?: return
            WidgetCache.saveBots(context, WidgetCache.botsDataFromRoster(roster))
        } catch (_: Exception) {
            // keep cached data
        } finally {
            try { rpc.close() } catch (_: Exception) {}
        }
    }

    suspend fun refreshPlan(context: Context) {
        val api = apiFor(context) ?: return
        try {
            val res = api.get("/api/model/options?explicit_only=true", timeoutMs = 10_000) ?: return
            val providers = parsePlanProviders(res)
            val text = if (providers.isEmpty()) "No plan limits reported" else "Open Conduit to see plan limits"
            WidgetCache.savePlan(context, PlanWidgetData(providers = providers, emptyText = text))
        } catch (_: Exception) {
            // keep cached data
        }
    }

    // ------------------------------------------------------------ plan limits parsing

    private fun parsePlanProviders(res: JsonObject): List<PlanProvider> {
        val rows = res.arr("providers") as? JsonArray ?: return emptyList()
        val now = System.currentTimeMillis() / 1000.0
        val out = ArrayList<PlanProvider>()
        val seen = HashSet<String>()
        for (el in rows) {
            val row = el as? JsonObject ?: continue
            val slug = (row.str("slug") ?: row.str("id") ?: row.str("name"))?.trim() ?: continue
            if (slug.isEmpty() || !seen.add(slug)) continue
            val title = row.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: slug
            val usage = row.obj("usage")
            var windows = parseWindows(usage?.arr("windows"), now)
            var account = ""
            var isLimited = false
            var limitedUntil: Double? = null

            val limit = row.obj("limit")
            if (limit?.str("scope") == "account") {
                val until = parseEpoch(limit["resets_at"])
                if (until == null || until > now) {
                    isLimited = true
                    limitedUntil = until
                }
            }

            if (windows.isEmpty()) {
                val accounts = (usage?.arr("accounts") as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
                if (accounts.isNotEmpty()) {
                    val signedIn = accounts.filter { it.str("state") != "unavailable" }
                    val limited = signedIn.filter { it.str("state") == "limited" }
                    val ready = accounts.filter { it.str("state") == "ready" || it.str("state") == "unknown" }
                        .map { it to parseWindows(it.arr("windows"), now) }
                        .filter { it.second.isNotEmpty() }
                    val best = ready.minByOrNull { (_, ws) -> ws.minOfOrNull { w -> 1.0 - (w.usedPercent / 100.0) } ?: 1.0 }
                    if (best != null) {
                        windows = best.second
                        account = best.first.str("label")?.trim() ?: ""
                    } else {
                        val borrowed = limited.firstOrNull { parseWindows(it.arr("windows"), now).isNotEmpty() }
                        if (borrowed != null) {
                            windows = parseWindows(borrowed.arr("windows"), now)
                            account = borrowed.str("label")?.trim() ?: ""
                        }
                        if (!isLimited && limited.isNotEmpty() &&
                            signedIn.all { it.str("state") == "limited" || (it.str("state") == "unknown" && parseWindows(it.arr("windows"), now).isEmpty()) }
                        ) {
                            isLimited = true
                            limitedUntil = limited.mapNotNull { parseEpoch(it["resets_at"]) }.minOrNull()
                        }
                    }
                }
            }
            if (windows.isEmpty() && !isLimited) continue
            if (isLimited && limitedUntil != null && limitedUntil <= now) isLimited = false
            if (windows.isEmpty() && !isLimited) continue
            out.add(
                PlanProvider(
                    title = title,
                    account = account,
                    isLimited = isLimited,
                    windows = windows.take(3),
                )
            )
            if (out.size >= 2) break
        }
        return out
    }

    private fun parseWindows(arr: JsonArray?, now: Double): List<PlanWindow> {
        arr ?: return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<PlanWindow>()
        for (el in arr) {
            val w = el as? JsonObject ?: continue
            val label = w.str("label")?.trim() ?: continue
            if (label.isEmpty() || !seen.add(label)) continue
            val used = w.num("used_percent") ?: continue
            val resets = parseEpoch(w["resets_at"])
            if (resets != null && resets <= now) continue
            out.add(PlanWindow(label = label, usedPercent = used, resetsAt = resets))
        }
        return out
    }

    private fun parseEpoch(v: Any?): Double? {
        val p = v as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        val s = p.content.trim()
        if (s.isEmpty()) return null
        s.toDoubleOrNull()?.let { n -> return if (n > 1e12) n / 1000.0 else n }
        return runCatching {
            java.time.OffsetDateTime.parse(s).toEpochSecond().toDouble()
        }.recoverCatching {
            java.time.Instant.parse(s).epochSecond.toDouble()
        }.recoverCatching {
            java.time.LocalDateTime.parse(s).atZone(java.time.ZoneId.systemDefault()).toEpochSecond().toDouble()
        }.getOrNull()
    }
}
