package app.hermesconduit.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Models for the conduit_push host-utility routes:
 *  - memory.py: `GET /memory/context`, `POST /memory/recall`, `GET /personality`
 *  - settings.py: `GET /conduit-prefs`, `GET /conduit-prefs/export`, `POST /conduit-prefs/import`
 *  - media_models.py: `GET/PUT /media-models/{image_gen|video_gen}`
 *  - event_routes.py: `GET/POST/PATCH/DELETE /event-routes`
 * Parsing is defensive: unknown keys ignored, malformed rows dropped.
 */

private fun JsonObject.stringList(key: String): List<String>? =
    arr(key)?.mapNotNull { el -> (el as? JsonPrimitive)?.takeIf { it.isString }?.content }

// ------------------------------------------------------------------- memory

/** `GET /memory/context` — read-only Hermes memory snapshot (+ provider/recall flags). */
data class MemoryContext(
    val available: Boolean = false,
    val provider: String? = null,
    val recall: Boolean = false,
    val context: String = "",
    val reason: String? = null,
)

fun parseMemoryContext(o: JsonObject?): MemoryContext? {
    o ?: return null
    if (!o.containsKey("available") && !o.containsKey("context")) return null
    return MemoryContext(
        available = o.bool("available") == true,
        provider = o.str("provider")?.takeIf { it.isNotBlank() },
        recall = o.bool("recall") == true,
        context = o.str("context") ?: "",
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
    )
}

/** `POST /memory/recall` — external memory provider recall for a query. */
data class MemoryRecallResult(
    val available: Boolean = false,
    val results: String = "",
    val reason: String? = null,
)

fun parseMemoryRecall(o: JsonObject?): MemoryRecallResult? {
    o ?: return null
    if (!o.containsKey("available") && !o.containsKey("results")) return null
    return MemoryRecallResult(
        available = o.bool("available") == true,
        results = o.str("results") ?: "",
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
    )
}

/** `GET /personality` — the profile's SOUL.md as Hermes loads it (read-only). */
data class PersonalityDoc(
    val available: Boolean = false,
    val text: String = "",
)

fun parsePersonality(o: JsonObject?): PersonalityDoc? {
    o ?: return null
    if (!o.containsKey("available") && !o.containsKey("text")) return null
    return PersonalityDoc(
        available = o.bool("available") == true,
        text = o.str("text") ?: "",
    )
}

// ---------------------------------------------------- synced Conduit prefs

/** One synced preference from `GET /conduit-prefs` (`values[key]` entry). */
data class PrefEntry(
    val key: String,
    val valueJson: String,
    val at: Double? = null,
    val byName: String = "",
)

/** `GET /conduit-prefs` / import answer — every synced value and the host revision. */
data class PrefsView(
    val revision: Long = 0,
    val entries: List<PrefEntry> = emptyList(),
)

fun parsePrefsView(o: JsonObject?): PrefsView? {
    o ?: return null
    val revision = o.num("revision")?.toLong() ?: 0L
    val values = o.obj("values") ?: return if (o.containsKey("values")) PrefsView(revision) else null
    val entries = values.entries.mapNotNull { (key, el) ->
        val entry = el as? JsonObject ?: return@mapNotNull null
        if (!entry.containsKey("value")) return@mapNotNull null
        PrefEntry(
            key = key,
            valueJson = entry["value"]?.toString() ?: "null",
            at = entry.num("at"),
            byName = entry.str("by_name") ?: "",
        )
    }.sortedBy { it.key }
    return PrefsView(revision = revision, entries = entries)
}

/** `GET /conduit-prefs/export` — the export document as compact JSON text + how many values it holds. */
data class PrefsExport(
    val json: String,
    val count: Int = 0,
    val exportedAt: Double? = null,
)

fun parsePrefsExport(o: JsonObject?): PrefsExport? {
    val exp = o?.obj("export") ?: return null
    val values = exp.obj("values")
    return PrefsExport(
        json = exp.toString(),
        count = values?.size ?: 0,
        exportedAt = exp.num("exported_at"),
    )
}

// ------------------------------------------------------------ media models

val MEDIA_MODEL_KINDS: List<String> = listOf("image_gen", "video_gen")

fun mediaModelKindLabel(kind: String): String = when (kind) {
    "image_gen" -> "Image"
    "video_gen" -> "Video"
    else -> kind.replaceFirstChar { it.uppercase() }
}

/** One selectable model in `GET /media-models/{kind}`'s `models[]`. */
data class MediaModel(
    val id: String,
    val display: String = "",
    val speed: String = "",
    val strengths: String = "",
    val price: String = "",
)

/** `GET /media-models/{kind}` — active backend, its catalog, current/default pick, env override. */
data class MediaModelsInfo(
    val kind: String = "",
    val hasModels: Boolean = false,
    val provider: String? = null,
    val plugin: String? = null,
    val models: List<MediaModel> = emptyList(),
    val current: String? = null,
    val default: String? = null,
    val overrideEnv: String? = null,
    val overrideModel: String? = null,
)

fun parseMediaModels(o: JsonObject?): MediaModelsInfo? {
    o ?: return null
    if (!o.containsKey("has_models") && !o.containsKey("models")) return null
    val models = o.arr("models")?.mapNotNull { el ->
        val m = el as? JsonObject ?: return@mapNotNull null
        val id = m.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        MediaModel(
            id = id,
            display = m.str("display") ?: id,
            speed = m.str("speed") ?: "",
            strengths = m.str("strengths") ?: "",
            price = m.str("price") ?: "",
        )
    } ?: emptyList()
    val override = o.obj("override")
    return MediaModelsInfo(
        kind = o.str("kind") ?: "",
        hasModels = o.bool("has_models") == true,
        provider = o.str("provider")?.takeIf { it.isNotBlank() },
        plugin = o.str("plugin")?.takeIf { it.isNotBlank() },
        models = models,
        current = o.str("current")?.takeIf { it.isNotBlank() },
        default = o.str("default")?.takeIf { it.isNotBlank() },
        overrideEnv = override?.str("env")?.takeIf { it.isNotBlank() },
        overrideModel = override?.str("model")?.takeIf { it.isNotBlank() },
    )
}

// ------------------------------------------------------------ event routes

/** One connector event rule from `GET /event-routes`'s `rules[]`. */
data class EventRule(
    val id: String,
    val name: String = "",
    val enabled: Boolean = true,
    val source: String = "",
    val delivery: String = "notice",
    val content: String = "excerpt",
    val botChatOnly: Boolean = false,
    val senders: List<String> = emptyList(),
    val chats: List<String> = emptyList(),
    val words: List<String> = emptyList(),
    val createdAt: Double? = null,
    val updatedAt: Double? = null,
)

fun parseEventRule(o: JsonObject): EventRule? {
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    return EventRule(
        id = id,
        name = o.str("name") ?: "",
        enabled = o.bool("enabled") ?: true,
        source = o.str("source") ?: "",
        delivery = o.str("delivery") ?: "notice",
        content = o.str("content") ?: "excerpt",
        botChatOnly = o.bool("bot_chat_only") == true,
        senders = o.stringList("senders") ?: emptyList(),
        chats = o.stringList("chats") ?: emptyList(),
        words = o.stringList("words") ?: emptyList(),
        createdAt = o.num("created"),
        updatedAt = o.num("updated"),
    )
}

/** One matched event in `GET /event-routes`'s `log[]` (newest first). */
data class EventRouteLogEntry(
    val ruleId: String = "",
    val ruleName: String = "",
    val platform: String = "",
    val sender: String = "",
    val chat: String = "",
    val headline: String = "",
    val detail: String = "",
    val outcome: String = "",
    val delivery: String = "",
    val at: Double? = null,
)

fun parseEventRouteLogEntry(o: JsonObject): EventRouteLogEntry? {
    val outcome = o.str("outcome")?.takeIf { it.isNotBlank() } ?: return null
    return EventRouteLogEntry(
        ruleId = o.str("rule_id") ?: "",
        ruleName = o.str("rule") ?: "",
        platform = o.str("platform") ?: "",
        sender = o.str("sender") ?: "",
        chat = o.str("chat") ?: "",
        headline = o.str("headline") ?: "",
        detail = o.str("detail") ?: "",
        outcome = outcome,
        delivery = o.str("delivery") ?: "",
        at = o.num("at"),
    )
}

/** `GET /event-routes` (and POST/PATCH/DELETE answers embed the same state). */
data class EventRoutesState(
    val supported: Boolean = false,
    val rules: List<EventRule> = emptyList(),
    val log: List<EventRouteLogEntry> = emptyList(),
    val sources: List<String> = emptyList(),
    val maxRules: Int? = null,
    val perHour: Int? = null,
)

fun parseEventRoutes(o: JsonObject?): EventRoutesState? {
    o ?: return null
    if (!o.containsKey("rules") && !o.containsKey("supported")) return null
    val limits = o.obj("limits")
    return EventRoutesState(
        supported = o.bool("supported") == true,
        rules = o.arr("rules")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseEventRule) } ?: emptyList(),
        log = o.arr("log")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseEventRouteLogEntry) } ?: emptyList(),
        sources = o.stringList("sources") ?: emptyList(),
        maxRules = limits?.int("rules"),
        perHour = limits?.int("per_hour"),
    )
}
