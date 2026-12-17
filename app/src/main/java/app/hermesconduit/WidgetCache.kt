package app.hermesconduit

import android.content.Context
import android.content.SharedPreferences
import app.hermesconduit.model.BotProfile
import app.hermesconduit.model.Feed
import app.hermesconduit.model.FeedReport
import app.hermesconduit.model.PulseCard
import app.hermesconduit.model.PulseFeed
import app.hermesconduit.model.arr
import app.hermesconduit.model.bool
import app.hermesconduit.model.int
import app.hermesconduit.model.num
import app.hermesconduit.model.obj
import app.hermesconduit.model.pulseRelative
import app.hermesconduit.model.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Small on-disk cache the home-screen widgets render from. Widgets can't hold the app's
 * WebSocket: the ViewModel writes here whenever it loads Pulse/feeds/bots, and the widget
 * updaters write here after their own short REST/RPC refreshes. All data is plain JSON in
 * SharedPreferences ("conduit_widgets"), never credentials.
 */

data class PulseWidgetData(
    val hasCard: Boolean = false,
    val cardId: Int = 0,
    val heading: String = "",
    val title: String = "",
    val sentence: String = "",
    val timeText: String = "",
    val canDone: Boolean = false,
    val canDismiss: Boolean = false,
    val emptyText: String = "Open Conduit to see Pulse",
)

data class InboxWidgetData(
    val unread: Int = 0,
    val titles: List<String> = emptyList(),
    val canReadAll: Boolean = false,
    val emptyText: String = "Open Conduit to see your feeds",
)

data class BotFace(val name: String, val label: String, val color: String) {
    val initial: String get() = label.trim().take(1).uppercase().ifBlank { "?" }
}

data class BotsWidgetData(
    val bots: List<BotFace> = emptyList(),
    val emptyText: String = "Open Conduit to see your bots",
)

data class PlanWindow(val label: String, val usedPercent: Double, val resetsAt: Double?)

data class PlanProvider(
    val title: String,
    val account: String = "",
    val isLimited: Boolean = false,
    val windows: List<PlanWindow> = emptyList(),
)

data class PlanWidgetData(
    val providers: List<PlanProvider> = emptyList(),
    val emptyText: String = "Open Conduit to see plan limits",
)

object WidgetCache {
    private const val PREFS = "conduit_widgets"
    private const val KEY_PULSE = "pulse"
    private const val KEY_INBOX = "inbox"
    private const val KEY_BOTS = "bots"
    private const val KEY_PLAN = "plan"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ pulse

    fun savePulse(context: Context, data: PulseWidgetData) {
        val obj = buildJsonObject {
            put("has_card", data.hasCard)
            put("card_id", data.cardId)
            put("heading", data.heading)
            put("title", data.title)
            put("sentence", data.sentence)
            put("time_text", data.timeText)
            put("can_done", data.canDone)
            put("can_dismiss", data.canDismiss)
            put("empty_text", data.emptyText)
        }
        prefs(context).edit().putString(KEY_PULSE, obj.toString()).apply()
    }

    fun loadPulse(context: Context): PulseWidgetData {
        val raw = prefs(context).getString(KEY_PULSE, null) ?: return PulseWidgetData()
        val o = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return PulseWidgetData()
        return PulseWidgetData(
            hasCard = o.bool("has_card") ?: false,
            cardId = o.int("card_id") ?: 0,
            heading = o.str("heading") ?: "",
            title = o.str("title") ?: "",
            sentence = o.str("sentence") ?: "",
            timeText = o.str("time_text") ?: "",
            canDone = o.bool("can_done") ?: false,
            canDismiss = o.bool("can_dismiss") ?: false,
            emptyText = o.str("empty_text") ?: "Open Conduit to see Pulse",
        )
    }

    /** Open follow-ups/report items as the widget lists them (mirrors iOS PulseWidgetFeed.isListed). */
    fun openPulseCards(feed: PulseFeed): List<PulseCard> =
        feed.cards.filter { c ->
            (c.kind == "followup" || c.kind == "noticed") &&
                !c.isCleared && !c.isInProgress && !c.isHeld
        }.sortedByDescending { it.createdAt ?: 0.0 }

    fun pulseDataFromFeed(feed: PulseFeed, caps: Set<String>): PulseWidgetData {
        val open = openPulseCards(feed)
        val top = open.firstOrNull()
        if (top == null) {
            val empty = when {
                feed.quietNow.isNotBlank() -> "Pulse is quiet"
                else -> "Nothing open in Pulse"
            }
            return PulseWidgetData(emptyText = empty)
        }
        val canDone = "pulse_done" in caps &&
            (top.itemId != null || (top.isFound && "pulse_found_actions" in caps))
        val canDismiss = "pulse_dismiss" in caps
        val title = top.displayTitle.ifBlank { top.look?.line ?: "" }
        val sentence = top.look?.detail?.takeIf { it.isNotBlank() } ?: top.quote.ifBlank { top.news }
        val time = top.createdAt?.let { pulseRelative(it) } ?: ""
        return PulseWidgetData(
            hasCard = true,
            cardId = top.id,
            heading = top.heading,
            title = title,
            sentence = sentence.lineSequence().firstOrNull()?.take(140) ?: "",
            timeText = time,
            canDone = canDone,
            canDismiss = canDismiss,
        )
    }

    // ------------------------------------------------------------------ inbox

    fun saveInbox(context: Context, data: InboxWidgetData) {
        val obj = buildJsonObject {
            put("unread", data.unread)
            put("can_read_all", data.canReadAll)
            put("empty_text", data.emptyText)
            put("titles", buildJsonArray { for (t in data.titles.take(3)) add(JsonPrimitive(t)) })
        }
        prefs(context).edit().putString(KEY_INBOX, obj.toString()).apply()
    }

    fun loadInbox(context: Context): InboxWidgetData {
        val raw = prefs(context).getString(KEY_INBOX, null) ?: return InboxWidgetData()
        val o = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return InboxWidgetData()
        val titles = (o["titles"] as? JsonArray)?.mapNotNull { el ->
            (el as? JsonPrimitive)?.takeIf { it.isString }?.content
        } ?: emptyList()
        return InboxWidgetData(
            unread = o.int("unread") ?: 0,
            titles = titles,
            canReadAll = o.bool("can_read_all") ?: false,
            emptyText = o.str("empty_text") ?: "Open Conduit to see your feeds",
        )
    }

    fun inboxDataFromListing(feeds: List<Feed>, reports: List<FeedReport>? = null): InboxWidgetData {
        val live = feeds.filter { !it.muted }
        val unread = live.sumOf { it.unread }
        if (unread <= 0) return InboxWidgetData(unread = 0, canReadAll = false, emptyText = "No unread reports")
        val titles = reports?.takeIf { it.isNotEmpty() }?.map { it.title }
            ?: live.filter { it.unread > 0 }
                .sortedByDescending { it.latest?.at ?: 0.0 }
                .mapNotNull { f -> f.latest?.title?.takeIf { it.isNotBlank() } ?: f.name }
        return InboxWidgetData(
            unread = unread,
            titles = titles.take(3),
            canReadAll = true,
            emptyText = "No unread reports",
        )
    }

    // ------------------------------------------------------------------ bots

    fun saveBots(context: Context, data: BotsWidgetData) {
        val obj = buildJsonObject {
            put("empty_text", data.emptyText)
            put("bots", buildJsonArray {
                for (b in data.bots.take(8)) add(buildJsonObject {
                    put("name", b.name)
                    put("label", b.label)
                    put("color", b.color)
                })
            })
        }
        prefs(context).edit().putString(KEY_BOTS, obj.toString()).apply()
    }

    fun loadBots(context: Context): BotsWidgetData {
        val raw = prefs(context).getString(KEY_BOTS, null) ?: return BotsWidgetData()
        val o = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return BotsWidgetData()
        val bots = (o["bots"] as? JsonArray)?.mapNotNull { el ->
            val b = el as? JsonObject ?: return@mapNotNull null
            val name = b.str("name") ?: return@mapNotNull null
            BotFace(name = name, label = b.str("label") ?: name, color = b.str("color") ?: "#5b8def")
        } ?: emptyList()
        return BotsWidgetData(bots = bots, emptyText = o.str("empty_text") ?: "Open Conduit to see your bots")
    }

    fun botsDataFromRoster(roster: List<BotProfile>): BotsWidgetData {
        val visible = roster.filter { !it.isHidden }.take(8)
        val faces = visible.map { BotFace(name = it.name, label = it.displayLabel, color = it.shownColor) }
        return BotsWidgetData(
            bots = faces,
            emptyText = if (faces.isEmpty()) "No bots yet" else "Open Conduit to see your bots",
        )
    }

    // ------------------------------------------------------------------ plan limits

    fun savePlan(context: Context, data: PlanWidgetData) {
        val obj = buildJsonObject {
            put("empty_text", data.emptyText)
            put("providers", buildJsonArray {
                for (p in data.providers.take(2)) add(buildJsonObject {
                    put("title", p.title)
                    put("account", p.account)
                    put("is_limited", p.isLimited)
                    put("windows", buildJsonArray {
                        for (w in p.windows.take(3)) add(buildJsonObject {
                            put("label", w.label)
                            put("used_percent", w.usedPercent)
                            if (w.resetsAt != null) put("resets_at", w.resetsAt)
                        })
                    })
                })
            })
        }
        prefs(context).edit().putString(KEY_PLAN, obj.toString()).apply()
    }

    fun loadPlan(context: Context): PlanWidgetData {
        val raw = prefs(context).getString(KEY_PLAN, null) ?: return PlanWidgetData()
        val o = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return PlanWidgetData()
        val providers = (o["providers"] as? JsonArray)?.mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            val windows = (p["windows"] as? JsonArray)?.mapNotNull { wel ->
                val w = wel as? JsonObject ?: return@mapNotNull null
                val label = w.str("label") ?: return@mapNotNull null
                PlanWindow(
                    label = label,
                    usedPercent = w.num("used_percent") ?: 0.0,
                    resetsAt = w.num("resets_at"),
                )
            } ?: emptyList()
            PlanProvider(
                title = p.str("title") ?: "Provider",
                account = p.str("account") ?: "",
                isLimited = p.bool("is_limited") ?: false,
                windows = windows,
            )
        } ?: emptyList()
        return PlanWidgetData(providers = providers, emptyText = o.str("empty_text") ?: "Open Conduit to see plan limits")
    }
}
