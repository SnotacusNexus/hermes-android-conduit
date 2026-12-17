package app.hermesconduit.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * Rich cards (docs/CONTRACT_CARDS.md, card schema v7).
 *
 * Cards are the structured result of Hermes' `conduit_show` tool: the tool output is a board JSON
 * object `{ok, cards[], layout, next, markdown}`. Cards arrive already normalized by the plugin, so
 * this file parses defensively (unknown types drop, missing fields default, nothing throws).
 */

val CARD_CAPABILITIES: Set<String> = setOf(
    "board-cards", "composed-cards", "diff-cards", "review-cards",
    "local-card-media", "info-cards", "media-cards", "live-cards",
)

fun cardsAvailable(caps: Set<String>): Boolean = caps.any { it in CARD_CAPABILITIES }

fun cardTypeAllowed(type: String, caps: Set<String>): Boolean = when (type) {
    "composed" -> "composed-cards" in caps
    "diff" -> "diff-cards" in caps
    "review" -> "review-cards" in caps
    "media" -> "media-cards" in caps
    "status" -> "live-cards" in caps || "info-cards" in caps || "board-cards" in caps
    else -> "info-cards" in caps || "board-cards" in caps
}

data class CardSource(val name: String, val url: String? = null)

data class CardAction(
    val label: String,
    val action: String,
    val id: String? = null,
    val target: String? = null,
    val symbol: String? = null,
    val style: String? = null,
    val confirm: String? = null,
)

data class CardPlace(
    val name: String,
    val address: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val placeId: String? = null,
    val note: String? = null,
    val ratingValue: Double? = null,
    val ratingCount: Int? = null,
    val ratingSource: String? = null,
    val ratingUrl: String? = null,
    val hours: String? = null,
    val hoursSource: String? = null,
    val price: String? = null,
    val priceSource: String? = null,
    val photoUrl: String? = null,
    val photoSource: String? = null,
    val photoPageUrl: String? = null,
)

data class CardRoute(val from: Int? = null, val to: Int? = null, val mode: String = "driving")

data class CardStat(
    val label: String,
    val value: String,
    val detail: String? = null,
    val change: String? = null,
    val trend: String? = null,
    val tone: String? = null,
    val spark: List<Double> = emptyList(),
)

data class ChartSeries(val name: String? = null, val values: List<Double> = emptyList())
data class CardChart(
    val kind: String,
    val labels: List<String>,
    val series: List<ChartSeries>,
    val unit: String? = null,
)

data class WeatherNow(val temp: Double? = null, val condition: String? = null, val text: String? = null)
data class WeatherHour(val time: String?, val temp: Double?, val condition: String?, val precip: Double?)
data class WeatherDay(val day: String?, val low: Double?, val high: Double?, val condition: String?, val precip: Double?)
data class CardWeather(
    val place: String? = null,
    val unit: String = "C",
    val now: WeatherNow? = null,
    val hours: List<WeatherHour> = emptyList(),
    val days: List<WeatherDay> = emptyList(),
)

data class ComparisonOption(
    val name: String,
    val summary: String? = null,
    val facts: List<Pair<String, String>> = emptyList(),
    val pros: List<String> = emptyList(),
    val cons: List<String> = emptyList(),
    val recommended: Boolean = false,
)

data class StepItem(val text: String, val timer: Int? = null)
data class CardMediaItem(
    val kind: String,
    val url: String,
    val title: String? = null,
    val by: String? = null,
    val caption: String? = null,
    val duration: Int? = null,
    val artwork: String? = null,
    val page: String? = null,
    val mtime: Double? = null,
)

data class ContactPerson(
    val name: String,
    val detail: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val url: String? = null,
    val address: String? = null,
    val note: String? = null,
    val message: String? = null,
    val photoUrl: String? = null,
    val photoSource: String? = null,
)

data class StatusMilestone(val label: String, val done: Boolean = false)
data class CardStatus(
    val state: String,
    val phase: String? = null,
    val progress: Double? = null,
    val detail: String? = null,
    val eta: String? = null,
    val milestones: List<StatusMilestone> = emptyList(),
)

data class CardTable(val columns: List<String>, val rows: List<List<String>>)
data class TimelineStop(val time: String? = null, val text: String = "", val place: String? = null, val note: String? = null)
data class TimelineDay(val label: String? = null, val title: String? = null, val stops: List<TimelineStop> = emptyList())
data class ChecklistItem(val text: String, val group: String? = null)
data class ListItem(
    val title: String,
    val detail: String? = null,
    val value: String? = null,
    val url: String? = null,
    val photoUrl: String? = null,
    val photoSource: String? = null,
)
data class ProgressItem(val label: String, val value: Double, val goal: Double, val unit: String? = null)
data class Callout(val text: String, val tone: String = "note")

data class DiffHunk(
    val oldStart: Int? = null,
    val newStart: Int? = null,
    val context: String? = null,
    val lines: List<String> = emptyList(),
)

data class DiffFile(
    val path: String,
    val oldPath: String? = null,
    val status: String = "modified",
    val binary: Boolean = false,
    val added: Int = 0,
    val removed: Int = 0,
    val cut: Boolean = false,
    val hunks: List<DiffHunk> = emptyList(),
)

data class RichDiff(
    val files: List<DiffFile>,
    val added: Int = 0,
    val removed: Int = 0,
    val moreFiles: Int? = null,
    val id: String? = null,
)

data class ReviewOption(
    val id: String,
    val label: String,
    val text: String? = null,
    val recommended: Boolean = false,
    val kind: String = "page",
    val url: String? = null,
)

data class ReviewDecision(
    val id: String,
    val title: String,
    val text: String? = null,
    val layout: String = "side",
    val options: List<ReviewOption> = emptyList(),
)

data class ReviewSettled(
    val title: String,
    val mark: String,
    val choice: String? = null,
    val round: Int? = null,
)

data class RichReview(
    val id: String,
    val round: Int,
    val forRef: String? = null,
    val decisions: List<ReviewDecision>,
    val settled: List<ReviewSettled> = emptyList(),
)

/**
 * One mark on one decision: what GET /boards/reviews returns under `marks.decisions` and what
 * POST /boards/taps `action:"review"` carries in its `marks[]` array (contract §2.2/§2.4).
 * `mark` is `approve|change|skip`; `approve` needs an option, `skip` carries none.
 */
data class ReviewMarkEntry(
    val decision: String,
    val mark: String,
    val option: String? = null,
    val note: String? = null,
)

/** Response shape of GET /boards/reviews (`review` object, not the card's smaller review). */
data class ReviewRound(
    val id: String,
    val round: Int,
    val rounds: Int? = null,
    val title: String? = null,
    val forRef: String? = null,
    val decisions: List<ReviewDecision> = emptyList(),
    val pages: Map<String, String> = emptyMap(),
    /** Marks already sent on this round (empty until answered). */
    val marks: List<ReviewMarkEntry> = emptyList(),
    /** The round-level note sent with the marks, if any. */
    val note: String? = null,
) {
    val wasSent: Boolean get() = marks.isNotEmpty() || note != null

    fun markFor(decisionId: String): ReviewMarkEntry? = marks.firstOrNull { it.decision == decisionId }
}

data class ComposedItem(
    val kind: String,
    val text: String? = null,
    val role: String? = null,
    val tone: String? = null,
    val value: String? = null,
    val change: String? = null,
    val label: String? = null,
    val symbol: String? = null,
    val url: String? = null,
    val progress: Double? = null,
    // field
    val input: String? = null,
    val id: String? = null,
    val placeholder: String? = null,
    val lines: Int? = null,
    val choices: List<String> = emptyList(),
    val fieldValue: String? = null,
    // button (shared button fields)
    val button: CardAction? = null,
)

data class ComposedSection(
    val layout: String = "column",
    val more: Boolean = false,
    val items: List<ComposedItem> = emptyList(),
)

data class RichCard(
    val type: String,
    val title: String? = null,
    val live: String? = null,
    val source: CardSource? = null,
    val actions: List<CardAction> = emptyList(),
    val raw: JsonObject,
    val places: List<CardPlace> = emptyList(),
    val route: CardRoute? = null,
    val stats: List<CardStat> = emptyList(),
    val chart: CardChart? = null,
    val weather: CardWeather? = null,
    val options: List<ComparisonOption> = emptyList(),
    val needs: List<String> = emptyList(),
    val steps: List<StepItem> = emptyList(),
    val media: List<CardMediaItem> = emptyList(),
    val people: List<ContactPerson> = emptyList(),
    val status: CardStatus? = null,
    val table: CardTable? = null,
    val timeline: List<TimelineDay> = emptyList(),
    val checklist: List<ChecklistItem> = emptyList(),
    val list: List<ListItem> = emptyList(),
    val ranked: Boolean = false,
    val progress: List<ProgressItem> = emptyList(),
    val callout: Callout? = null,
    val diff: RichDiff? = null,
    val review: RichReview? = null,
    val sections: List<ComposedSection> = emptyList(),
)

data class RichBoard(
    val cards: List<RichCard>,
    val layout: String = "stack",
    val next: List<String> = emptyList(),
    val markdown: String? = null,
)

private val CARD_TYPES = setOf(
    "map", "place", "places", "stats", "chart", "weather", "comparison", "steps", "media",
    "contact", "status", "table", "timeline", "checklist", "list", "progress", "callout",
    "diff", "review", "composed",
)

private val LENIENT_CARD_JSON = Json { ignoreUnknownKeys = true; isLenient = true }

private fun JsonElement?.scalarOrNull(): String? = when {
    this == null || this is JsonNull -> null
    this is JsonPrimitive -> content
    else -> null
}

private fun JsonObject.scalar(key: String): String? = this[key].scalarOrNull()

private fun JsonObject.strList(key: String): List<String> =
    arr(key)?.mapNotNull { el ->
        (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    } ?: emptyList()

private fun JsonArray.doubles(): List<Double> = mapNotNull { el ->
    (el as? JsonPrimitive)?.let { if (it.isString) it.content.toDoubleOrNull() else it.doubleOrNull }
}

private fun parseSource(o: JsonObject?): CardSource? {
    o ?: return null
    val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return null
    return CardSource(name = name, url = o.str("url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") })
}

private fun parseAction(o: JsonObject): CardAction? {
    val label = o.str("label")?.takeIf { it.isNotBlank() } ?: return null
    val action = o.str("action") ?: return null
    if (action != "open" && action != "copy" && action != "send" && action != "tap") return null
    val id = o.str("id")?.takeIf { it.isNotBlank() }
    val target = o.str("target")?.takeIf { it.isNotBlank() }
    if (action == "tap" && id == null) return null
    if (action != "tap" && target == null) return null
    return CardAction(
        label = label,
        action = action,
        id = id,
        target = target,
        symbol = o.str("symbol"),
        style = o.str("style"),
        confirm = o.str("confirm")?.takeIf { it.isNotBlank() },
    )
}

private fun parsePlace(o: JsonObject): CardPlace? {
    val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return null
    val rating = o.obj("rating")
    val hours = o.obj("hours")
    val price = o.obj("price")
    val photo = o.obj("photo")
    return CardPlace(
        name = name,
        address = o.str("address"),
        lat = o.num("lat"),
        lon = o.num("lon"),
        placeId = o.str("place_id"),
        note = o.str("note"),
        ratingValue = rating?.num("value"),
        ratingCount = rating?.int("count"),
        ratingSource = rating?.str("source"),
        ratingUrl = rating?.str("url"),
        hours = hours?.str("text"),
        hoursSource = hours?.str("source"),
        price = price?.str("text"),
        priceSource = price?.str("source"),
        photoUrl = photo?.str("url"),
        photoSource = photo?.str("source"),
        photoPageUrl = photo?.str("page_url"),
    )
}

private fun parseStat(o: JsonObject): CardStat? {
    val label = o.str("label")?.takeIf { it.isNotBlank() } ?: return null
    val value = o.scalar("value") ?: return null
    return CardStat(
        label = label,
        value = value,
        detail = o.str("detail"),
        change = o.scalar("change"),
        trend = o.str("trend"),
        tone = o.str("tone"),
        spark = o.arr("spark")?.doubles() ?: emptyList(),
    )
}

private fun parseChart(o: JsonObject?): CardChart? {
    o ?: return null
    val labels = o.strList("labels")
    if (labels.isEmpty()) return null
    val series = o.arr("series")?.mapNotNull { el ->
        val s = el as? JsonObject ?: return@mapNotNull null
        val values = s.arr("values")?.doubles() ?: emptyList()
        if (values.isEmpty()) return@mapNotNull null
        ChartSeries(name = s.str("name"), values = values)
    } ?: emptyList()
    if (series.isEmpty()) return null
    return CardChart(
        kind = o.str("kind") ?: "line",
        labels = labels,
        series = series,
        unit = o.str("unit"),
    )
}

private fun parseWeather(o: JsonObject?): CardWeather? {
    o ?: return null
    val unit = o.str("unit") ?: "C"
    val now = o.obj("now")?.let { n ->
        WeatherNow(temp = n.num("temp"), condition = n.str("condition"), text = n.str("text"))
    }
    val hours = o.arr("hours")?.mapNotNull { el ->
        val h = el as? JsonObject ?: return@mapNotNull null
        WeatherHour(time = h.str("time"), temp = h.num("temp"), condition = h.str("condition"), precip = h.num("precip"))
    } ?: emptyList()
    val days = o.arr("days")?.mapNotNull { el ->
        val d = el as? JsonObject ?: return@mapNotNull null
        WeatherDay(day = d.str("day"), low = d.num("low"), high = d.num("high"), condition = d.str("condition"), precip = d.num("precip"))
    } ?: emptyList()
    if (now == null && hours.isEmpty() && days.isEmpty()) return null
    return CardWeather(place = o.str("place"), unit = unit, now = now, hours = hours, days = days)
}

private fun parseComparisonOption(o: JsonObject): ComparisonOption? {
    val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return null
    val facts = o.arr("facts")?.mapNotNull { el ->
        val f = el as? JsonObject ?: return@mapNotNull null
        val label = f.str("label") ?: return@mapNotNull null
        val value = f.scalar("value") ?: return@mapNotNull null
        label to value
    } ?: emptyList()
    return ComparisonOption(
        name = name,
        summary = o.str("summary"),
        facts = facts,
        pros = o.strList("pros"),
        cons = o.strList("cons"),
        recommended = o.bool("recommended") ?: false,
    )
}

private fun parseMediaItem(el: JsonElement): CardMediaItem? {
    if (el is JsonPrimitive && el.isString) {
        val u = el.content.takeIf { it.isNotBlank() } ?: return null
        return CardMediaItem(kind = "image", url = u)
    }
    val o = el as? JsonObject ?: return null
    val url = (o.str("url") ?: o.str("media"))?.takeIf { it.isNotBlank() } ?: return null
    val kind = o.str("kind") ?: "image"
    return CardMediaItem(
        kind = kind,
        url = url,
        title = o.str("title"),
        by = o.str("by"),
        caption = o.str("caption"),
        duration = o.int("duration"),
        artwork = o.str("artwork"),
        page = o.str("page"),
        mtime = o.num("mtime"),
    )
}

private fun parsePerson(o: JsonObject): ContactPerson? {
    val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return null
    val photo = o.obj("photo")
    return ContactPerson(
        name = name,
        detail = o.str("detail"),
        phone = o.str("phone"),
        email = o.str("email"),
        url = o.str("url"),
        address = o.str("address"),
        note = o.str("note"),
        message = o.str("message"),
        photoUrl = photo?.str("url"),
        photoSource = photo?.str("source"),
    )
}

private fun parseStatus(o: JsonObject?): CardStatus? {
    o ?: return null
    val state = o.str("state")?.takeIf { it.isNotBlank() } ?: return null
    val milestones = o.arr("milestones")?.mapNotNull { el ->
        val m = el as? JsonObject ?: return@mapNotNull null
        val label = m.str("label") ?: return@mapNotNull null
        StatusMilestone(label = label, done = m.bool("done") ?: false)
    } ?: emptyList()
    return CardStatus(
        state = state,
        phase = o.str("phase"),
        progress = o.num("progress"),
        detail = o.str("detail"),
        eta = o.str("eta"),
        milestones = milestones,
    )
}

private fun cellText(el: JsonElement?): String = when {
    el == null || el is JsonNull -> "–"
    el is JsonPrimitive -> el.content.ifBlank { "–" }
    else -> el.toString()
}

private fun parseTable(o: JsonObject?): CardTable? {
    o ?: return null
    val columns = o.strList("columns")
    if (columns.isEmpty()) return null
    val rows = o.arr("rows")?.mapNotNull { el ->
        val arr = el as? JsonArray ?: return@mapNotNull null
        arr.take(columns.size).map { cellText(it) }
    } ?: emptyList()
    if (rows.isEmpty()) return null
    return CardTable(columns = columns, rows = rows)
}

private fun parseTimelineDay(o: JsonObject): TimelineDay? {
    val stops = o.arr("stops")?.mapNotNull { el ->
        val s = el as? JsonObject ?: return@mapNotNull null
        val text = s.str("text")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        TimelineStop(time = s.str("time"), text = text, place = s.str("place"), note = s.str("note"))
    } ?: emptyList()
    if (stops.isEmpty() && o.str("label") == null && o.str("title") == null) return null
    return TimelineDay(label = o.str("label"), title = o.str("title"), stops = stops)
}

private fun parseChecklistItem(o: JsonObject): ChecklistItem? {
    val text = o.str("text")?.takeIf { it.isNotBlank() } ?: return null
    return ChecklistItem(text = text, group = o.str("group")?.takeIf { it.isNotBlank() })
}

private fun parseListItem(o: JsonObject): ListItem? {
    val title = o.str("title")?.takeIf { it.isNotBlank() } ?: return null
    val photo = o.obj("photo")
    return ListItem(
        title = title,
        detail = o.str("detail"),
        value = o.scalar("value"),
        url = o.str("url"),
        photoUrl = photo?.str("url"),
        photoSource = photo?.str("source"),
    )
}

private fun parseProgressItem(o: JsonObject): ProgressItem? {
    val label = o.str("label") ?: return null
    val value = o.num("value") ?: return null
    val goal = o.num("goal") ?: return null
    if (goal <= 0.0) return null
    return ProgressItem(label = label, value = value, goal = goal, unit = o.str("unit"))
}

private fun parseHunk(o: JsonObject): DiffHunk? {
    val lines = o.arr("lines")?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        ?: emptyList()
    return DiffHunk(
        oldStart = o.int("old_start"),
        newStart = o.int("new_start"),
        context = o.str("context"),
        lines = lines,
    )
}

private fun parseDiffFile(o: JsonObject): DiffFile? {
    val path = o.str("path")?.takeIf { it.isNotBlank() } ?: return null
    val hunks = o.arr("hunks")?.mapNotNull { (it as? JsonObject)?.let(::parseHunk) } ?: emptyList()
    return DiffFile(
        path = path,
        oldPath = o.str("old_path"),
        status = o.str("status") ?: "modified",
        binary = o.bool("binary") ?: false,
        added = o.int("added") ?: 0,
        removed = o.int("removed") ?: 0,
        cut = o.bool("cut") ?: false,
        hunks = hunks,
    )
}

fun parseDiff(o: JsonObject?): RichDiff? {
    o ?: return null
    val files = o.arr("files")?.mapNotNull { (it as? JsonObject)?.let(::parseDiffFile) } ?: emptyList()
    if (files.isEmpty()) return null
    return RichDiff(
        files = files,
        added = o.int("added") ?: files.sumOf { it.added },
        removed = o.int("removed") ?: files.sumOf { it.removed },
        moreFiles = o.int("more_files"),
        id = o.str("id")?.takeIf { it.isNotBlank() },
    )
}

private fun parseReviewOption(o: JsonObject): ReviewOption? {
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    val label = o.str("label")?.takeIf { it.isNotBlank() } ?: id
    return ReviewOption(
        id = id,
        label = label,
        text = o.str("text"),
        recommended = o.bool("recommended") ?: false,
        kind = o.str("kind") ?: "page",
        url = o.str("url"),
    )
}

private fun parseReviewDecision(o: JsonObject): ReviewDecision? {
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    val title = o.str("title")?.takeIf { it.isNotBlank() } ?: id
    val options = o.arr("options")?.mapNotNull { (it as? JsonObject)?.let(::parseReviewOption) } ?: emptyList()
    if (options.isEmpty()) return null
    return ReviewDecision(
        id = id,
        title = title,
        text = o.str("text"),
        layout = o.str("layout") ?: "side",
        options = options,
    )
}

private fun parseReview(o: JsonObject?): RichReview? {
    o ?: return null
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    val round = o.int("round") ?: 1
    val decisions = o.arr("decisions")?.mapNotNull { (it as? JsonObject)?.let(::parseReviewDecision) } ?: emptyList()
    if (decisions.isEmpty()) return null
    val settled = o.arr("settled")?.mapNotNull { el ->
        val s = el as? JsonObject ?: return@mapNotNull null
        val title = s.str("title") ?: return@mapNotNull null
        ReviewSettled(title = title, mark = s.str("mark") ?: "skip", choice = s.str("choice"), round = s.int("round"))
    } ?: emptyList()
    return RichReview(
        id = id,
        round = round,
        forRef = o.str("for"),
        decisions = decisions,
        settled = settled,
    )
}

private fun parseComposedItem(o: JsonObject): ComposedItem? {
    val kind = o.str("kind") ?: return null
    val recognized = setOf("text", "metric", "badge", "icon", "image", "progress", "divider", "field", "button")
    if (kind !in recognized) return null
    if (kind == "button") {
        val btn = parseAction(o) ?: return null
        return ComposedItem(kind = kind, label = btn.label, button = btn)
    }
    val choices = o.arr("options")?.mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.content
            is JsonObject -> el.str("label") ?: el.str("value") ?: el.str("id")
            else -> null
        }
    } ?: emptyList()
    return ComposedItem(
        kind = kind,
        text = o.str("text") ?: o.scalar("text"),
        role = o.str("role"),
        tone = o.str("tone"),
        value = o.scalar("value"),
        change = o.scalar("change"),
        label = o.str("label"),
        symbol = o.str("symbol"),
        url = o.str("url"),
        progress = if (kind == "progress") o.num("progress") ?: o.num("value") else null,
        input = o.str("input"),
        id = o.str("id"),
        placeholder = o.str("placeholder"),
        lines = o.int("lines"),
        choices = choices,
        fieldValue = if (kind == "field") o.scalar("value") else null,
    )
}

private fun parseComposedSections(o: JsonObject): List<ComposedSection> =
    o.arr("sections")?.mapNotNull { el ->
        val sec = el as? JsonObject ?: return@mapNotNull null
        val items = sec.arr("items")?.mapNotNull { (it as? JsonObject)?.let(::parseComposedItem) } ?: emptyList()
        if (items.isEmpty()) return@mapNotNull null
        ComposedSection(
            layout = sec.str("layout") ?: "column",
            more = sec.bool("more") ?: false,
            items = items,
        )
    } ?: emptyList()

fun parseCard(o: JsonObject): RichCard? {
    val type = o.str("type") ?: return null
    if (type !in CARD_TYPES) return null
    val source = parseSource(o.obj("source"))
    val actions = o.arr("actions")?.mapNotNull { (it as? JsonObject)?.let(::parseAction) } ?: emptyList()

    val placesAll = o.arr("places")?.mapNotNull { (it as? JsonObject)?.let(::parsePlace) } ?: emptyList()
    val places = if (type == "place") placesAll.take(1) else placesAll
    val route = o.obj("route")?.let { r ->
        val to = r.int("to")
        val from = r.int("from")
        if (to != null && to in places.indices && (from == null || (from in places.indices && from != to))) {
            CardRoute(from = from, to = to, mode = r.str("mode") ?: "driving")
        } else null
    }
    val stats = o.arr("stats")?.mapNotNull { (it as? JsonObject)?.let(::parseStat) } ?: emptyList()
    val chart = parseChart(o.obj("chart"))
    val weather = parseWeather(o.obj("weather"))
    val options = o.arr("options")?.mapNotNull { (it as? JsonObject)?.let(::parseComparisonOption) } ?: emptyList()
    val needs = o.strList("needs")
    val steps = o.arr("steps")?.mapNotNull { el ->
        val s = el as? JsonObject ?: return@mapNotNull null
        val text = s.str("text")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        StepItem(text = text, timer = s.int("timer"))
    } ?: emptyList()
    val media = o.arr("media")?.mapNotNull(::parseMediaItem) ?: emptyList()
    val people = o.arr("people")?.mapNotNull { (it as? JsonObject)?.let(::parsePerson) } ?: emptyList()
    val status = parseStatus(o.obj("status"))
    val table = parseTable(o.obj("table"))
    val timeline = o.arr("timeline")?.mapNotNull { (it as? JsonObject)?.let(::parseTimelineDay) } ?: emptyList()
    val checklist = o.arr("checklist")?.mapNotNull { (it as? JsonObject)?.let(::parseChecklistItem) } ?: emptyList()
    val list = o.arr("list")?.mapNotNull { (it as? JsonObject)?.let(::parseListItem) } ?: emptyList()
    val progress = o.arr("progress")?.mapNotNull { (it as? JsonObject)?.let(::parseProgressItem) } ?: emptyList()
    val callout = o.obj("callout")?.let { c ->
        val text = c.str("text")?.takeIf { it.isNotBlank() } ?: return@let null
        Callout(text = text, tone = c.str("tone") ?: "note")
    }
    val diff = parseDiff(o.obj("diff"))
    val review = parseReview(o.obj("review"))
    val sections = parseComposedSections(o)

    val ok = when (type) {
        "map", "place", "places" -> places.isNotEmpty()
        "stats" -> stats.isNotEmpty()
        "chart" -> chart != null
        "weather" -> weather != null && source != null
        "comparison" -> options.size >= 2
        "steps" -> steps.isNotEmpty()
        "media" -> media.isNotEmpty() && source != null
        "contact" -> people.isNotEmpty()
        "status" -> status != null
        "table" -> table != null
        "timeline" -> timeline.isNotEmpty()
        "checklist" -> checklist.isNotEmpty()
        "list" -> list.isNotEmpty()
        "progress" -> progress.isNotEmpty()
        "callout" -> callout != null
        "diff" -> diff != null
        "review" -> review != null
        "composed" -> sections.isNotEmpty()
        else -> true
    }
    if (!ok) return null

    return RichCard(
        type = type,
        title = o.str("title")?.takeIf { it.isNotBlank() },
        live = o.str("live")?.takeIf { it.isNotBlank() },
        source = source,
        actions = actions,
        raw = o,
        places = places,
        route = route,
        stats = stats,
        chart = chart,
        weather = weather,
        options = options,
        needs = needs,
        steps = steps,
        media = media,
        people = people,
        status = status,
        table = table,
        timeline = timeline,
        checklist = checklist,
        list = list,
        ranked = o.bool("ranked") ?: false,
        progress = progress,
        callout = callout,
        diff = diff,
        review = review,
        sections = sections,
    )
}

/** Unwrap a `cards` value: an array, a JSON string of one, or a `{"cards": …}` wrapper. */
fun unwrapCards(el: JsonElement?): JsonArray? {
    if (el == null || el is JsonNull) return null
    return when (el) {
        is JsonArray -> {
            if (el.size == 1) {
                val only = el[0]
                if (only is JsonArray) return only
                if (only is JsonPrimitive && only.isString && only.content.trimStart().startsWith("[")) {
                    return unwrapCards(parseJsonElement(only.content))
                }
            }
            el
        }
        is JsonPrimitive -> if (el.isString) unwrapCards(parseJsonElement(el.content)) else null
        is JsonObject -> when {
            el.containsKey("cards") -> unwrapCards(el["cards"])
            el.containsKey("type") -> JsonArray(listOf(el))
            else -> null
        }
        else -> null
    }
}

fun parseJsonElement(text: String?): JsonElement? {
    val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { LENIENT_CARD_JSON.parseToJsonElement(t) }.getOrNull()
}

fun normalizeNext(el: JsonElement?): List<String> {
    val arr = el as? JsonArray ?: return emptyList()
    val out = mutableListOf<String>()
    val seen = HashSet<String>()
    val mention = Regex("@[\\w/.~]")
    for (item in arr) {
        val raw = (item as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: continue
        if (raw.isEmpty()) continue
        val text = raw.take(200)
        if (text.startsWith("/") || text.startsWith("!") || text.contains('`') || mention.containsMatchIn(text)) continue
        if (seen.add(text.lowercase())) out.add(text)
        if (out.size >= 4) break
    }
    return out
}

private fun boardFromCards(
    cardsEl: JsonArray,
    layout: String?,
    next: List<String>,
    markdown: String?,
): RichBoard? {
    val objs = cardsEl.mapNotNull { it as? JsonObject }.take(12)
    if (objs.isEmpty()) return null
    val parsed = objs.mapNotNull(::parseCard)
    // Only the first card of a set keeps a duplicate live name (contract §1.2.7).
    val seenLive = HashSet<String>()
    val deduped = parsed.map { c ->
        val live = c.live
        if (live != null && !seenLive.add(live)) c.copy(live = null) else c
    }
    if (deduped.size < objs.size && !markdown.isNullOrBlank()) {
        return RichBoard(cards = emptyList(), layout = "stack", next = next, markdown = markdown)
    }
    if (deduped.isEmpty()) return null
    return RichBoard(
        cards = deduped,
        layout = if (layout == "tabs" && deduped.size > 1) "tabs" else "stack",
        next = next,
        markdown = markdown,
    )
}

/**
 * The board a `conduit_show` tool row shows (docs/CONTRACT_CARDS.md §1.2.3, iOS RichBoard.board(for:)).
 * An answer with `cards` wins; an answer with `ok: true` or no answer at all falls back to the
 * call's arguments' cards (resumed chats keep them). A failed answer draws nothing.
 */
fun boardForTool(name: String?, input: String?, output: String?): RichBoard? {
    if (name == null || !name.equals("conduit_show", ignoreCase = true)) return null
    val outText = output?.trim().orEmpty()
    val inputText = input?.trim().orEmpty()
    val answer = parseJsonElement(outText) as? JsonObject
    val markdown = answer?.str("markdown")?.trim()?.takeIf { it.isNotEmpty() }
    val layout = answer?.str("layout")
    val next = normalizeNext(answer?.get("next"))

    val answerCards = answer?.let { unwrapCards(it["cards"]) }
    if (answerCards != null) {
        boardFromCards(answerCards, layout, next, markdown)?.let { return it }
    }

    val ok = answer?.bool("ok") == true
    val noAnswer = outText.isEmpty()
    if (!(ok || noAnswer || answerCards != null)) return null

    val args = parseJsonElement(inputText) as? JsonObject ?: return null
    val argCards = unwrapCards(args["cards"]) ?: return null
    return boardFromCards(argCards, layout, next, markdown)
}

/** Latest row per live card name: an earlier card with the same `live` is replaced by this one. */
fun latestLiveRows(messages: List<ChatMessage>): Map<String, String> {
    val out = HashMap<String, String>()
    for (m in messages) {
        val board = m.board ?: continue
        for (c in board.cards) {
            val live = c.live?.takeIf { it.isNotBlank() } ?: continue
            out[live] = m.key
        }
    }
    return out
}

private val MENTION_REF = Regex("@[\\w/.~]")

/** Plain-message rule for card button labels and follow-ups (contract §1.2.3 / §1.3). */
fun isPlainCardMessage(text: String): Boolean =
    text.isNotBlank() && !text.startsWith("/") && !text.startsWith("!") &&
        !text.contains('`') && !MENTION_REF.containsMatchIn(text)

fun tapMessage(label: String, title: String?): String {
    if (title.isNullOrBlank()) return label
    val withTitle = "$label · $title"
    return if (isPlainCardMessage(withTitle)) withTitle else label
}

/** Checklist state key: live, else title, else "checklist", lowercased. */
fun checklistKey(card: RichCard): String =
    (card.live ?: card.title ?: "checklist").lowercase()

fun parseTicks(o: JsonObject?): Map<String, List<String>> {
    val ticks = o?.obj("ticks") ?: return emptyMap()
    val out = LinkedHashMap<String, List<String>>()
    for ((key, value) in ticks) {
        val arr = value as? JsonArray ?: continue
        out[key] = arr.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    }
    return out
}

fun parseDiffResponse(o: JsonObject?): RichDiff? = parseDiff(o?.obj("diff"))

fun parseReviewRound(o: JsonObject?): ReviewRound? {
    val r = o?.obj("review") ?: return null
    val id = r.str("id")?.takeIf { it.isNotBlank() } ?: return null
    val decisions = r.arr("decisions")?.mapNotNull { (it as? JsonObject)?.let(::parseReviewDecision) } ?: emptyList()
    val pages = LinkedHashMap<String, String>()
    r.obj("pages")?.forEach { (k, v) ->
        val html = (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@forEach
        pages[k] = html
    }
    val given = r.obj("marks")
    val marks = given?.arr("decisions")?.mapNotNull { el ->
        val m = el as? JsonObject ?: return@mapNotNull null
        val decision = m.str("decision")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val mark = m.str("mark")?.takeIf { it in REVIEW_MARKS } ?: return@mapNotNull null
        ReviewMarkEntry(
            decision = decision,
            mark = mark,
            option = m.str("option")?.takeIf { it.isNotBlank() },
            note = m.str("note")?.takeIf { it.isNotBlank() }?.take(REVIEW_NOTE_MAX),
        )
    } ?: emptyList()
    val roundNote = given?.str("note")?.takeIf { it.isNotBlank() }?.take(REVIEW_NOTE_MAX)
    return ReviewRound(
        id = id,
        round = r.int("round") ?: 1,
        rounds = r.int("rounds"),
        title = r.str("title"),
        forRef = r.str("for"),
        decisions = decisions,
        pages = pages,
        marks = marks,
        note = roundNote,
    )
}

/** Review mark kinds the plugin stores (`review_store.MARKS`) and the note cap (`MAX_VALUE_CHARS`). */
val REVIEW_MARKS: Set<String> = setOf("approve", "change", "skip")
const val REVIEW_NOTE_MAX: Int = 2_000

/** Whether a mark can be sent: an approval names its option; change/skip may omit it. */
fun ReviewMarkEntry.isComplete(): Boolean =
    decision.isNotBlank() && mark in REVIEW_MARKS &&
        (mark != "approve" || !option.isNullOrBlank())

/** Build the `review` object POST /boards/taps carries for a set of marks (contract §2.4). */
fun reviewTapBody(round: Int, label: String, marks: List<ReviewMarkEntry>, note: String?): JsonObject =
    buildJsonObject {
        put("round", round)
        put("label", label)
        put("marks", buildJsonArray {
            for (m in marks) {
                if (!m.isComplete()) continue
                add(buildJsonObject {
                    put("decision", m.decision)
                    put("mark", m.mark)
                    if (m.mark != "skip" && !m.option.isNullOrBlank()) put("option", m.option)
                    val n = m.note?.trim()
                    if (!n.isNullOrEmpty()) put("note", n.take(REVIEW_NOTE_MAX))
                })
            }
        })
        val rn = note?.trim()
        if (!rn.isNullOrEmpty()) put("note", rn.take(REVIEW_NOTE_MAX))
    }
