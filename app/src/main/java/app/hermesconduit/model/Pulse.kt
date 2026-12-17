package app.hermesconduit.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

/**
 * Models for the conduit_push plugin's Pulse routes (docs/CONTRACT_PULSE.md).
 *
 * Every field is parsed defensively (unknown keys ignored, nulls kept null), rows missing a
 * required key are dropped, and the iOS derived-state rules (`PulseFeed.swift:178-300`) are
 * mirrored as Kotlin helpers so the UI logic stays simple and testable.
 */

private fun stringList(a: JsonArray?): List<String> =
    a?.mapNotNull { el -> (el as? JsonPrimitive)?.takeIf { it.isString }?.content } ?: emptyList()

private fun intList(a: JsonArray?): List<Int> =
    a?.mapNotNull { el -> (el as? JsonPrimitive)?.let { if (it.isString) null else it.content.toIntOrNull() } } ?: emptyList()

private fun JsonObject.strMap(key: String): Map<String, String> {
    val o = obj(key) ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    for ((k, v) in o) {
        val p = v as? JsonPrimitive ?: continue
        if (p is JsonNull || !p.isString) continue
        out[k] = p.content
    }
    return out
}

private fun JsonObject.intMap(key: String): Map<String, Int> {
    val o = obj(key) ?: return emptyMap()
    val out = LinkedHashMap<String, Int>()
    for ((k, v) in o) {
        val n = (v as? JsonPrimitive)?.let { if (it.isString) it.content.toDoubleOrNull() else it.content.toDoubleOrNull() }
        if (n != null) out[k] = n.toInt()
    }
    return out
}

// ------------------------------------------------------------------ state (§2 GET/PUT /pulse)

data class PulseModelRef(val provider: String, val model: String)

data class PulseHomeChat(val id: String, val title: String, val pinned: Boolean)

data class PulseTurnTrouble(
    val failed: Int,
    val since: Double?,
    val detail: String,
    val line: String,
)

data class PulseBackfill(
    val state: String,
    val from: Double?,
    val to: Double?,
    val days: Int?,
    val narrow: Boolean,
    val unreadable: List<String>,
)

data class PulseState(
    val enabled: Boolean,
    val running: Boolean,
    val staleBuild: Boolean,
    val hostProblem: String,
    val homeChat: PulseHomeChat?,
    val homeProblem: String,
    val turnTrouble: PulseTurnTrouble?,
    val homeTitle: String,
    val profile: String?,
    val model: PulseModelRef?,
    val defaultModel: PulseModelRef?,
    val checks: Map<String, Int>,
    val dailyReport: Boolean,
    val reportTimes: List<String>,
    val timeZone: String,
    val timeZoneSet: String,
    val nextReportAt: Double?,
    val reportProfiles: String,
    val otherProfiles: List<String>,
    val excludedProfiles: List<String>,
    val memory: Boolean,
    val memoryCounts: Map<String, Int>,
    val followups: Boolean,
    val followupsActive: Boolean,
    val followupCounts: Map<String, Int>,
    val lookAhead: Boolean,
    val inboxDeadlines: Boolean?,
    val lookFirst: Boolean?,
    val where: Boolean?,
    val whereReady: Boolean,
    val privatePushes: Boolean?,
    val spots: Boolean?,
    val nudge: String,
    val note: String,
    val levels: Map<String, String>,
    val unseenCards: Int,
    val briefTime: String,
    val quietDays: List<Int>,
    val quietUntil: Double?,
    val quietNow: String,
    val quietEndsAt: Double?,
    val night: List<String>,
    val nightNow: Boolean,
    val heldCards: Int,
    val memoryChunks: Int,
    val memoryTokens: Int,
    val dailyTokens: Int,
    val tokensToday: Int,
    val backfill: PulseBackfill,
    val backfillDays: Int,
    val ratings: Map<String, Map<String, Int>>,
    // 0.290.2 extras used by the Settings tab (budgets + follow-up usage).
    val followupDailyTokens: Int? = null,
    val followupTokensToday: Int = 0,
    val followupDailyTokensSet: Boolean = false,
)

private fun parseModelRef(o: JsonObject?): PulseModelRef? {
    o ?: return null
    val model = o.str("model")?.trim() ?: return null
    if (model.isEmpty()) return null
    return PulseModelRef(provider = o.str("provider") ?: "", model = model)
}

private fun parseBackfill(o: JsonObject?): PulseBackfill {
    val st = o?.str("state") ?: "none"
    return PulseBackfill(
        state = st,
        from = o?.num("from"),
        to = o?.num("to"),
        days = o?.int("days"),
        narrow = o?.bool("narrow") ?: false,
        unreadable = stringList(o?.arr("unreadable")),
    )
}

/** `GET /pulse` / PUT response. Returns null without a boolean `enabled` (iOS rule). */
fun parsePulseState(o: JsonObject?): PulseState? {
    o ?: return null
    val enabled = o.bool("enabled") ?: return null
    val home = o.obj("home_chat")?.let { h ->
        PulseHomeChat(
            id = h.str("id") ?: "",
            title = h.str("title") ?: "",
            pinned = h.bool("pinned") ?: false,
        )
    }
    val trouble = o.obj("turn_trouble")?.let { t ->
        PulseTurnTrouble(
            failed = t.int("failed") ?: 0,
            since = t.num("since"),
            detail = t.str("detail") ?: "",
            line = t.str("line") ?: "",
        )
    }
    val ratings = LinkedHashMap<String, Map<String, Int>>()
    o.obj("ratings")?.forEach { (k, v) ->
        val r = v as? JsonObject ?: return@forEach
        ratings[k] = mapOf("yes" to (r.int("yes") ?: 0), "no" to (r.int("no") ?: 0))
    }
    return PulseState(
        enabled = enabled,
        running = o.bool("running") ?: false,
        staleBuild = o.bool("stale_build") ?: false,
        hostProblem = o.str("host_problem") ?: "",
        homeChat = home,
        homeProblem = o.str("home_problem") ?: "",
        turnTrouble = trouble,
        homeTitle = o.str("home_title") ?: "Pulse",
        profile = o.str("profile")?.trim()?.takeIf { it.isNotEmpty() },
        model = parseModelRef(o.obj("model")),
        defaultModel = parseModelRef(o.obj("default_model")),
        checks = o.intMap("checks"),
        dailyReport = o.bool("daily_report") ?: true,
        reportTimes = stringList(o.arr("report_times")),
        timeZone = o.str("time_zone") ?: "",
        timeZoneSet = o.str("time_zone_set") ?: "",
        nextReportAt = o.num("next_report_at"),
        reportProfiles = o.str("report_profiles") ?: "all",
        otherProfiles = stringList(o.arr("other_profiles")),
        excludedProfiles = stringList(o.arr("excluded_profiles")),
        memory = o.bool("memory") ?: false,
        memoryCounts = o.intMap("memory_counts"),
        followups = o.bool("followups") ?: false,
        followupsActive = o.bool("followups_active") ?: false,
        followupCounts = o.intMap("followup_counts"),
        lookAhead = o.bool("look_ahead") ?: false,
        inboxDeadlines = o.bool("inbox_deadlines"),
        lookFirst = o.bool("look_first"),
        where = o.bool("where"),
        whereReady = o.bool("where_ready") ?: false,
        privatePushes = o.bool("private_pushes"),
        spots = o.bool("spots"),
        nudge = o.str("nudge") ?: "",
        note = o.str("note") ?: "",
        levels = o.strMap("levels"),
        unseenCards = o.int("unseen_cards") ?: 0,
        briefTime = o.str("brief_time") ?: "",
        quietDays = intList(o.arr("quiet_days")),
        quietUntil = o.num("quiet_until"),
        quietNow = o.str("quiet_now") ?: "",
        quietEndsAt = o.num("quiet_ends_at"),
        night = stringList(o.arr("night")),
        nightNow = o.bool("night_now") ?: false,
        heldCards = o.int("held_cards") ?: 0,
        memoryChunks = o.int("memory_chunks") ?: 0,
        memoryTokens = o.int("memory_tokens") ?: 0,
        dailyTokens = o.int("daily_tokens") ?: 0,
        tokensToday = o.int("tokens_today") ?: 0,
        backfill = parseBackfill(o.obj("backfill")),
        backfillDays = o.int("backfill_days") ?: 30,
        ratings = ratings,
        followupDailyTokens = o.int("followup_daily_tokens"),
        followupTokensToday = o.int("followup_tokens_today") ?: 0,
        followupDailyTokensSet = o.bool("followup_daily_tokens_set") ?: false,
    )
}

// ------------------------------------------------------------------ followups (§2 GET /pulse/followups)

data class PulseFollowup(
    val id: Int,
    val text: String,
    val evidence: String,
    val profile: String,
    val chatId: String,
    val messageId: Int?,
    val decision: String,
    val why: String,
    val news: String,
    val checks: Int,
    val nextCheckAt: Double?,
    val updatedAt: Double?,
)

fun parsePulseFollowup(o: JsonObject?): PulseFollowup? {
    o ?: return null
    val id = o.int("id") ?: return null
    return PulseFollowup(
        id = id,
        text = o.str("text") ?: "",
        evidence = o.str("evidence") ?: "",
        profile = o.str("profile") ?: "",
        chatId = o.str("chat_id") ?: "",
        messageId = o.int("message_id"),
        decision = o.str("decision") ?: "waiting",
        why = o.str("why") ?: "",
        news = o.str("news") ?: "",
        checks = o.int("checks") ?: 0,
        nextCheckAt = o.num("next_check_at"),
        updatedAt = o.num("updated_at"),
    )
}

fun parsePulseFollowups(o: JsonObject?): List<PulseFollowup>? {
    val arr = o?.arr("followups") ?: return null
    return arr.mapNotNull { (it as? JsonObject)?.let(::parsePulseFollowup) }
}

// ------------------------------------------------------------------ backfill estimate (§2 POST /pulse/backfill)

data class PulseBackfillEstimate(
    val days: Int?,
    val from: Double?,
    val to: Double?,
    val chats: Int,
    val chars: Int,
    val chunks: Int,
    val tokens: Int,
    val dailyTokens: Int,
    val daysNeeded: Int?,
    val unreadable: List<String>,
)

fun parsePulseBackfillEstimate(o: JsonObject?): PulseBackfillEstimate? {
    o ?: return null
    return PulseBackfillEstimate(
        days = o.int("days"),
        from = o.num("from"),
        to = o.num("to"),
        chats = o.int("chats") ?: 0,
        chars = o.int("chars") ?: 0,
        chunks = o.int("chunks") ?: 0,
        tokens = o.int("tokens") ?: 0,
        dailyTokens = o.int("daily_tokens") ?: 0,
        daysNeeded = o.int("days_needed"),
        unreadable = stringList(o.arr("unreadable")),
    )
}

// ------------------------------------------------------------------ learn / preferences

data class PulseFactor(
    val scope: String,
    val value: String,
    val effect: Double,
    val useful: Double,
    val votes: Double,
    val chatTitle: String = "",
    val profile: String = "",
    val chatId: String = "",
)

fun parsePulseFactor(o: JsonObject?): PulseFactor? {
    o ?: return null
    val scope = o.str("scope") ?: return null
    return PulseFactor(
        scope = scope,
        value = o.str("value") ?: "",
        effect = o.num("effect") ?: 0.0,
        useful = o.num("useful") ?: 0.0,
        votes = o.num("votes") ?: 0.0,
        chatTitle = o.str("chat_title") ?: "",
        profile = o.str("profile") ?: "",
        chatId = o.str("chat_id") ?: "",
    )
}

data class PulseLesson(
    val id: Int,
    val kind: String,
    val what: String,
    val value: String,
    val cause: String,
    val createdAt: Double?,
    val text: String,
    val chatTitle: String,
)

fun parsePulseLesson(o: JsonObject?): PulseLesson? {
    o ?: return null
    val id = o.int("id") ?: return null
    val what = o.str("what")?.takeIf { it.isNotBlank() } ?: return null
    return PulseLesson(
        id = id,
        kind = o.str("kind") ?: "",
        what = what,
        value = o.str("value") ?: "",
        cause = o.str("cause") ?: "",
        createdAt = o.num("created_at"),
        text = o.str("text") ?: "",
        chatTitle = o.str("chat_title") ?: "",
    )
}

data class PulsePreference(
    val scope: String,
    val value: String,
    val effect: Double,
    val useful: Double,
    val votes: Double,
    val pushes: Int,
    val chatTitle: String,
    val quiet: List<String>,
    val actsIn: List<String>,
)

fun parsePulsePreference(o: JsonObject?): PulsePreference? {
    o ?: return null
    val scope = o.str("scope") ?: return null
    return PulsePreference(
        scope = scope,
        value = o.str("value") ?: "",
        effect = o.num("effect") ?: 0.0,
        useful = o.num("useful") ?: 0.0,
        votes = o.num("votes") ?: 0.0,
        pushes = o.int("pushes") ?: 0,
        chatTitle = o.str("chat_title") ?: "",
        quiet = stringList(o.arr("quiet")),
        actsIn = stringList(o.arr("acts_in")),
    )
}

data class PulseLearned(
    val lessons: List<PulseLesson> = emptyList(),
    val levels: Map<String, String> = emptyMap(),
    val preferences: List<PulsePreference> = emptyList(),
)

fun parsePulseLearned(o: JsonObject?): PulseLearned {
    o ?: return PulseLearned()
    return PulseLearned(
        lessons = o.arr("lessons")?.mapNotNull { (it as? JsonObject)?.let(::parsePulseLesson) } ?: emptyList(),
        levels = o.strMap("levels"),
        preferences = o.arr("preferences")?.mapNotNull { (it as? JsonObject)?.let(::parsePulsePreference) } ?: emptyList(),
    )
}

// ------------------------------------------------------------------ left out

data class PulseLeftOut(
    val id: Int,
    val text: String,
    val kind: String,
    val decision: String,
    val skip: String,
    val learned: PulseFactor?,
    val why: String,
    val cardId: Int?,
    val createdAt: Double?,
    val from: String,
)

fun parsePulseLeftOut(o: JsonObject?): PulseLeftOut? {
    o ?: return null
    val id = o.int("id") ?: return null
    val text = o.str("text")?.takeIf { it.isNotBlank() } ?: return null
    return PulseLeftOut(
        id = id,
        text = text,
        kind = o.str("kind") ?: "",
        decision = o.str("decision") ?: "",
        skip = o.str("skip") ?: "",
        learned = parsePulseFactor(o.obj("learned")),
        why = o.str("why") ?: "",
        cardId = o.int("card_id"),
        createdAt = o.num("created_at"),
        from = o.str("from") ?: "",
    )
}

fun parsePulseLeftOutList(o: JsonObject?): List<PulseLeftOut> =
    o?.arr("left_out")?.mapNotNull { (it as? JsonObject)?.let(::parsePulseLeftOut) } ?: emptyList()

// ------------------------------------------------------------------ memory items

data class PulseMemoryItem(
    val id: Int,
    val kind: String,
    val text: String,
    val evidence: String,
    val explicit: Boolean,
    val due: String,
    val dueAt: Double?,
    val mentionedAt: Double?,
    val profile: String,
    val chatId: String,
    val everyYear: String,
    val fromInbox: Boolean,
    val sender: String,
    val asked: String,
    val place: String,
)

fun parsePulseMemoryItem(o: JsonObject?): PulseMemoryItem? {
    o ?: return null
    val id = o.int("id") ?: return null
    val text = o.str("text") ?: return null
    return PulseMemoryItem(
        id = id,
        kind = o.str("kind") ?: "",
        text = text,
        evidence = o.str("evidence") ?: "",
        explicit = o.bool("explicit") ?: false,
        due = o.str("due") ?: "",
        dueAt = o.num("due_at"),
        mentionedAt = o.num("mentioned_at"),
        profile = o.str("profile") ?: "",
        chatId = o.str("chat_id") ?: "",
        everyYear = o.str("every_year") ?: "",
        fromInbox = o.bool("from_inbox") ?: false,
        sender = o.str("sender") ?: "",
        asked = o.str("asked") ?: "",
        place = o.obj("place")?.str("words") ?: "",
    )
}

fun parsePulseMemory(o: JsonObject?): List<PulseMemoryItem> =
    o?.arr("items")?.mapNotNull { (it as? JsonObject)?.let(::parsePulseMemoryItem) } ?: emptyList()

// ------------------------------------------------------------------ proposal

data class PulseProposal(
    val id: Int,
    val kind: String,
    val line: String,
    val state: String,
    val note: String,
    val expiresAt: Double?,
    val changeId: String?,
    val undoId: String?,
) {
    val isEvent: Boolean get() = kind == "add_event"

    /** Still to settle: waiting for Add, or on its way to the phone (iOS PulseProposal.isOpen). */
    val isOpen: Boolean get() = state == "waiting" || state == "adding"

    /** Undo takes it off the phone again. */
    val canUndo: Boolean get() = state == "added" || state == "changed"

    val isInFlight: Boolean get() = state == "adding" || state == "removing"

    val stateText: String
        get() = when (state) {
            "waiting" -> ""
            "adding" -> "Adding…"
            "added" -> if (isEvent) "Added to your calendar" else "Added to your reminders"
            "changed" -> "Added, then changed on your phone"
            "failed" -> "Couldn't add it"
            "not_added" -> "Not added"
            "expired" -> "Expired"
            "removing" -> "Removing…"
            "removed" -> if (isEvent) "Removed from your calendar" else "Removed from your reminders"
            else -> ""
        }
}

private val PROPOSAL_STATES = setOf(
    "waiting", "adding", "added", "changed", "failed", "not_added",
    "expired", "removing", "removed",
)

/** Unknown state → null (iOS drops the proposal / card buttons). */
fun parsePulseProposal(o: JsonObject?): PulseProposal? {
    o ?: return null
    val id = o.int("id") ?: return null
    val state = o.str("state")?.takeIf { it in PROPOSAL_STATES } ?: return null
    return PulseProposal(
        id = id,
        kind = o.str("kind") ?: "",
        line = o.str("line") ?: "",
        state = state,
        note = o.str("note") ?: "",
        expiresAt = o.num("expires_at"),
        changeId = o.str("change_id")?.takeIf { it.isNotEmpty() },
        undoId = o.str("undo_id")?.takeIf { it.isNotEmpty() },
    )
}

// ------------------------------------------------------------------ look (§3)

data class PulseLookAction(
    val label: String,
    val does: String,
    val value: String,
) {
    val url: String? get() = if (does == "open") value else null
}

fun parsePulseLookAction(o: JsonObject?): PulseLookAction? {
    o ?: return null
    val does = o.str("does") ?: return null
    if (does !in setOf("ask", "open", "draft", "done", "later")) return null
    val label = (o.str("label") ?: "").trim()
    val value = when (does) {
        "ask" -> o.str("say") ?: ""
        "draft" -> o.str("text") ?: ""
        "open" -> o.str("url") ?: ""
        else -> ""
    }
    val needsValue = does == "ask" || does == "draft" || does == "open"
    if (label.isEmpty() && !needsValue) return null
    if (needsValue && value.trim().isEmpty()) return null
    return PulseLookAction(label = label, does = does, value = value)
}

data class PulseBriefLine(
    val text: String,
    val item: Int?,
    val markWhat: String,
    val markByUser: Boolean,
) {
    val marked: Boolean get() = markWhat.isNotEmpty()
}

data class PulseLook(
    val shape: String,
    val line: String,
    val detail: String,
    val reminder: Boolean,
    val actions: List<PulseLookAction>,
    val facts: Map<String, String>,
    val briefSummary: String = "",
    val today: List<PulseBriefLine> = emptyList(),
    val open: List<PulseBriefLine> = emptyList(),
    val held: Int = 0,
) {
    val ask: PulseLookAction? get() = actions.firstOrNull { it.does == "ask" }
    val openAction: PulseLookAction? get() = actions.firstOrNull { it.does == "open" }
    val draftAction: PulseLookAction? get() = actions.firstOrNull { it.does == "draft" }

    /** Generic facts for shapes this build doesn't specially render (plain key/value lines). */
    val factLines: List<Pair<String, String>>
        get() = facts.entries.filter { it.value.isNotBlank() }.map { it.key to it.value }
}

private fun parseBriefLines(
    texts: JsonArray?,
    items: JsonArray?,
    marks: JsonObject?,
): List<PulseBriefLine> {
    val out = mutableListOf<PulseBriefLine>()
    if (texts == null) return out
    val ids = intList(items)
    texts.forEachIndexed { i, el ->
        val t = (el as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@forEachIndexed
        val item = ids.getOrNull(i)
        val mark = item?.let { id -> marks?.obj(id.toString()) }
        val what = mark?.str("what") ?: ""
        out.add(PulseBriefLine(t, item, what, what == "done" && mark?.str("by") == "user"))
    }
    return out
}

fun parsePulseLook(o: JsonObject?): PulseLook? {
    o ?: return null
    val shape = o.str("shape") ?: return null
    val facts = o.obj("facts")
    var actions = mutableListOf<PulseLookAction>()
    o.arr("actions")?.forEach { el ->
        if (actions.size >= 2) return@forEach
        val a = parsePulseLookAction(el as? JsonObject) ?: return@forEach
        if (actions.none { it.does == a.does }) actions.add(a)
    }
    val factMap = LinkedHashMap<String, String>()
    facts?.forEach { (k, v) ->
        if (v is JsonNull) return@forEach
        if (v is JsonPrimitive && v.isString && k != "line_marks") factMap[k] = v.content.trim()
    }
    var briefSummary = ""
    var today: List<PulseBriefLine> = emptyList()
    var open: List<PulseBriefLine> = emptyList()
    var held = 0
    if (shape == "brief") {
        briefSummary = facts?.str("summary") ?: ""
        val marks = facts?.obj("line_marks")
        today = parseBriefLines(facts?.arr("today"), facts?.arr("today_items"), marks)
        open = parseBriefLines(facts?.arr("open"), facts?.arr("open_items"), marks)
        held = facts?.obj("counts")?.int("held") ?: 0
    }
    return PulseLook(
        shape = shape,
        line = o.str("line") ?: "",
        detail = o.str("detail") ?: "",
        reminder = o.bool("reminder") ?: false,
        actions = actions,
        facts = factMap,
        briefSummary = briefSummary,
        today = today,
        open = open,
        held = held,
    )
}

// ------------------------------------------------------------------ card (§3)

data class PulseCard(
    val id: Int,
    val kind: String,
    val itemId: Int?,
    val level: String,
    val title: String,
    val quote: String,
    val news: String,
    val why: String,
    val profile: String,
    val chatId: String,
    val chatTitle: String,
    val messageId: Int?,
    val topic: String,
    val createdAt: Double?,
    val seenAt: Double?,
    val briefedAt: Double?,
    val brief: String,
    val dismissedAt: Double?,
    val restUntil: Double?,
    val doneAt: Double?,
    val doneBy: String,
    val rating: String,
    val reason: String,
    val ratedAt: Double?,
    val back: String,
    val backActedAt: Double?,
    val actedAt: Double?,
    val learned: PulseFactor?,
    val looked: List<String>,
    val kanbanTask: String?,
    val doItElsewhere: String?,
    val doItLike: PulseDoItLike?,
    val proposal: PulseProposal?,
    val look: PulseLook?,
    val cardRef: String,
    val subject: String,
    val updatedAt: Double?,
) {
    val isNoticed: Boolean get() = kind == "noticed"

    /** A report item Pulse found on its own (nothing remembered is behind it). */
    val isFound: Boolean get() = isNoticed && itemId == null

    val isProposal: Boolean get() = kind == "proposal"

    /** Done, swiped away, or a suggestion that's settled. */
    val isCleared: Boolean
        get() = doneAt != null || dismissedAt != null || (isProposal && proposal?.isOpen != true)

    /** Held for the morning brief and not in one yet. */
    val isHeld: Boolean get() = level == "brief" && briefedAt == null

    /** Do it was tapped and the card isn't cleared: dim, show "In progress". */
    val isInProgress: Boolean
        get() {
            val a = actedAt ?: return false
            if (isCleared) return false
            val c = createdAt ?: return true
            return a >= c
        }

    val isResting: Boolean get() = dismissedAt != null && doneAt == null

    val isAwayForWrongTime: Boolean
        get() {
            val d = dismissedAt ?: return false
            val r = ratedAt ?: return false
            return reason == "wrong_time" && abs(d - r) < 1.0
        }

    val isPutAwayByCalendar: Boolean get() = !isResting && (doneBy == "moved" || doneBy == "calendar")

    /** Follow-ups and report items take ratings; a whole report or brief is Hermes' reply. */
    val isRatable: Boolean get() = kind == "followup" || isNoticed

    /** A follow-up or remembered report item can be marked done. */
    val canBeDone: Boolean get() = (kind == "followup" || isNoticed) && itemId != null

    val hasReminder: Boolean get() = !(news.isEmpty() && title.isEmpty())

    /** Do it can be pressed on something with a place to act (chat, inbox deadline, Kanban task). */
    val isActionable: Boolean
        get() = (kind == "followup" || (isNoticed && itemId != null)) &&
            (chatId.isNotEmpty() || topic == "deadline" || kanbanTask != null) &&
            hasReminder

    /** Does this build show the Done button on the card (needs `pulse_done`)? */
    fun doneAllowed(caps: Set<String>): Boolean =
        "pulse_done" in caps &&
            (canBeDone || (isFound && hasReminder && "pulse_found_actions" in caps))

    /** Does this build show Do it on the card (found items need `pulse_found_actions`)? */
    fun actionAllowed(caps: Set<String>): Boolean {
        if (look?.reminder == true) return false
        return isActionable || (isFound && hasReminder && "pulse_found_actions" in caps)
    }

    /** Chip/heading label: a report item's topic, else its kind. */
    val heading: String
        get() = if (isNoticed) pulseTopicTitle(topic) else pulseKindTitle(kind)

    /** "In progress · Do it 5 min. ago" text for a dimmed card. */
    fun inProgressText(now: Double): String? {
        if (!isInProgress) return null
        val a = actedAt ?: return null
        return "In progress · Do it " + pulseRelative(a, now)
    }

    /** Cleared-row label (what put it away and when it comes back, or done). */
    fun clearedTitle(): String {
        if (!isResting) {
            return when (doneBy) {
                "pulse" -> "Done, seen in the chat"
                "moved" -> "The day changed"
                "calendar" -> "No longer on the calendar"
                else -> "Done"
            }
        }
        val away = if (isAwayForWrongTime) "Wrong time" else "Not now"
        val until = restUntil ?: return away
        return away + " · " + pulseBackText(until)
    }

    /** The card's words for display: title, falling back to quote then news. */
    val displayTitle: String
        get() = title.ifBlank { quote.ifBlank { news.lineSequence().firstOrNull()?.take(80) ?: "" } }

    /** What Do it leaves in the composer (iOS actionMessage, English). */
    val actionMessage: String
        get() {
            val reminder = if (news.isEmpty()) title else news
            val kt = kanbanTask
            if (kt != null) {
                return if (kt.isEmpty())
                    "Pulse reminded me: $reminder\n\nIt came up in the work on a Kanban task. Find the task on the board, and if it's stuck, get it going again."
                else
                    "Pulse reminded me: $reminder\n\nIt came up in the work on Kanban task $kt. Check the task on the board, and if it's stuck, get it going again."
            }
            if (showsProblem) return "Pulse brought this up: $reminder\n\nFind out what's wrong and fix it."
            return when (if (kind == "followup") "promise" else topic) {
                "promise" -> "Pulse reminded me: $reminder\n\nGo ahead with it now."
                "commitment", "reminder", "intention", "follow-up", "next" -> "Pulse reminded me: $reminder\n\nLet's take care of it now."
                "date" -> "Pulse brought this up: $reminder\n\nHelp me get ready for it."
                "deadline" -> "Pulse brought this up: $reminder\n\nHelp me take care of it before then."
                "watch" -> "Pulse brought this up: $reminder\n\nWhere does that stand now?"
                "interest" -> "Pulse brought this up: $reminder\n\nTell me more."
                else -> "Pulse brought this up: $reminder\n\nLet's look into it."
            }
        }

    /** Where the card came from, appended when Do it opens another chat. */
    val cameFromLine: String
        get() {
            val session = if (profile.isEmpty()) chatId else "$profile/$chatId"
            return if (chatTitle.isEmpty())
                "This came up in another chat of mine (session $session). Look there if you need more of what was said."
            else
                "This came up in my chat “$chatTitle” (session $session). Look there if you need more of what was said."
        }

    /** The look shows something wrong (a warning/failing status, or a job whose last run failed). */
    val showsProblem: Boolean
        get() {
            val l = look ?: return false
            if (l.shape == "status") return (l.facts["state"] ?: "").let { it.isNotEmpty() && it != "ok" }
            if (l.shape == "runs") {
                val r = l.facts["results"] ?: return false
                return r.contains("fail")
            }
            return false
        }

    /** "Before writing this, Pulse looked at …" (null when nothing known). */
    val lookedText: String?
        get() {
            val names = looked.mapNotNull { label ->
                when (label) {
                    "calendar" -> "your calendar"
                    "phone" -> "your phone"
                    "contacts" -> "your contacts"
                    "maps" -> "your maps"
                    "web" -> "the web"
                    "location" -> "your location"
                    else -> null
                }
            }
            if (names.isEmpty()) return null
            val list = if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
            return "Before writing this, Pulse looked at $list."
        }

    val backText: String?
        get() {
            val at = backActedAt ?: return null
            val whenText = pulseRelative(at, System.currentTimeMillis() / 1000.0)
            return when (back) {
                "unsent" -> "You tapped Do it $whenText but didn't send it."
                "not_done" -> "You tapped Do it $whenText, and it isn't done yet."
                else -> null
            }
        }

    /** Why? is worth showing on this card (with capability gates). */
    fun showsWhy(caps: Set<String>): Boolean {
        val hasWhy = why.isNotEmpty() && (kind == "followup" || "pulse_card_why" in caps)
        val hasLearned = "pulse_explains" in caps && learned != null
        val hasLooked = "pulse_look" in caps && lookedText != null
        return hasWhy || hasLearned || hasLooked
    }

    /** Rest choices offered in Not now, respecting `pulse_rest` and `pulse_half_hour`. */
    fun restChoices(caps: Set<String>, night: List<String>, briefTime: String): List<PulseRest> {
        if ("pulse_rest" !in caps) return emptyList()
        val halfHour = "pulse_half_hour" in caps
        return PulseRest.choices(System.currentTimeMillis() / 1000.0, night, briefTime, halfHour)
    }

    /** "Don't bring it back" is offered only when the card has no Done button. */
    fun canPutAwayForGood(caps: Set<String>): Boolean = !doneAllowed(caps)
}

/** `do_it_like`: {route: "bot"|"new"|"own", profile}. */
data class PulseDoItLike(val route: String, val profile: String)

fun parseDoItLike(o: JsonObject?): PulseDoItLike? {
    o ?: return null
    val route = o.str("route") ?: return null
    return PulseDoItLike(route = route, profile = o.str("profile") ?: "")
}

fun parsePulseCard(o: JsonObject?): PulseCard? {
    o ?: return null
    val id = o.int("id") ?: return null
    val looked = stringList(o.arr("looked"))
    return PulseCard(
        id = id,
        kind = o.str("kind") ?: "",
        itemId = o.int("item_id"),
        level = o.str("level") ?: "",
        title = o.str("title") ?: "",
        quote = o.str("quote") ?: "",
        news = o.str("news") ?: "",
        why = o.str("why") ?: "",
        profile = o.str("profile") ?: "",
        chatId = o.str("chat_id") ?: "",
        chatTitle = o.str("chat_title") ?: "",
        messageId = o.int("message_id"),
        topic = o.str("topic") ?: "",
        createdAt = o.num("created_at"),
        seenAt = o.num("seen_at"),
        briefedAt = o.num("briefed_at"),
        brief = o.str("brief") ?: "",
        dismissedAt = o.num("dismissed_at"),
        restUntil = o.num("rest_until"),
        doneAt = o.num("done_at"),
        doneBy = o.str("done_by") ?: "",
        rating = o.str("rating") ?: "",
        reason = o.str("reason") ?: "",
        ratedAt = o.num("rated_at"),
        back = o.str("back") ?: "",
        backActedAt = o.num("back_acted_at"),
        actedAt = o.num("acted_at"),
        learned = parsePulseFactor(o.obj("learned")),
        looked = looked,
        kanbanTask = if (o.containsKey("kanban_task")) (o.str("kanban_task") ?: "") else null,
        doItElsewhere = o.str("do_it_elsewhere"),
        doItLike = parseDoItLike(o.obj("do_it_like")),
        proposal = parsePulseProposal(o.obj("proposal")),
        look = parsePulseLook(o.obj("look")),
        cardRef = o.str("card_ref") ?: "",
        subject = o.str("subject") ?: "",
        updatedAt = o.num("updated_at"),
    )
}

// ------------------------------------------------------------------ feed page

data class PulseFeed(
    val cards: List<PulseCard> = emptyList(),
    val unseen: Int = 0,
    val levels: Map<String, String> = emptyMap(),
    val homeChatId: String = "",
    val profile: String = "default",
    val quietNow: String = "",
    val quietEndsAt: Double? = null,
    val trouble: String = "",
    val night: List<String> = emptyList(),
    val nightNow: Boolean = false,
    val briefTime: String = "",
)

fun parsePulseFeed(o: JsonObject?): PulseFeed? {
    o ?: return null
    return PulseFeed(
        cards = o.arr("cards")?.mapNotNull { (it as? JsonObject)?.let(::parsePulseCard) } ?: emptyList(),
        unseen = o.int("unseen") ?: 0,
        levels = o.strMap("levels"),
        homeChatId = o.str("home_chat_id") ?: "",
        profile = o.str("profile") ?: "default",
        quietNow = o.str("quiet_now") ?: "",
        quietEndsAt = o.num("quiet_ends_at"),
        trouble = o.str("trouble") ?: "",
        night = stringList(o.arr("night")),
        nightNow = o.bool("night_now") ?: false,
        briefTime = o.str("brief_time") ?: "",
    )
}

// ------------------------------------------------------------------ labels / relative time

fun pulseKindTitle(kind: String): String = when (kind) {
    "followup" -> "Follow-up"
    "report" -> "Report"
    "brief" -> "Morning brief"
    "noticed" -> "Noticed"
    "proposal" -> "Suggestion"
    else -> kind
}

fun pulseTopicTitle(topic: String): String = when (topic) {
    "commitment" -> "Commitment"
    "promise" -> "Promise"
    "date" -> "Date"
    "follow-up" -> "Follow-up"
    "reminder" -> "Reminder"
    "watch" -> "Watching"
    "intention" -> "Intention"
    "interest" -> "Interest"
    "fact" -> "Fact"
    "deadline" -> "Deadline"
    "next" -> "Next step"
    "" -> "Noticed"
    else -> topic.replaceFirstChar { it.uppercase() }
}

/** Down reasons offered for a thumbs down; Wrong time only with `pulse_hours`. */
fun pulseDownReasons(caps: Set<String>): List<Pair<String, String>> {
    val all = listOf(
        "not_relevant" to "Not relevant",
        "already_knew" to "I already knew",
        "too_late" to "Too late",
        "too_often" to "Too often",
        "wrong_time" to "Wrong time",
    )
    return if ("pulse_hours" in caps) all else all.filter { it.first != "wrong_time" }
}

/** Not now choices (iOS PulseRest). */
enum class PulseRest(val wire: String, val title: String) {
    HalfHour("half_hour", "+30 minutes"),
    LaterToday("later_today", "Later today"),
    Tomorrow("tomorrow", "Tomorrow"),
    NextWeek("next_week", "Next week");

    companion object {
        private val TIMED = listOf(LaterToday, Tomorrow, NextWeek)

        /** Mirrors iOS `PulseRest.choices(now:night:brief:halfHour:)`. */
        fun choices(nowEpoch: Double, night: List<String>, briefTime: String, halfHour: Boolean): List<PulseRest> {
            val cal = java.util.Calendar.getInstance()
            cal.timeInMillis = (nowEpoch * 1000).toLong()
            val minute = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
            var end = 23 * 60
            val nightStart = night.getOrNull(0)?.let(::parseHm)
            val nightEnd = night.getOrNull(1)?.let(::parseHm)
            var timed = TIMED
            if (nightStart != null && nightEnd != null && nightStart != nightEnd) {
                val inNight = if (nightStart <= nightEnd) minute in nightStart until nightEnd
                else minute >= nightStart || minute < nightEnd
                if (inNight) {
                    val briefMin = parseHm(briefTime) ?: 7 * 60
                    val today = briefMin - 10 - minute >= 30
                    timed = if (today) TIMED else listOf(Tomorrow, NextWeek)
                    return if (halfHour) listOf(HalfHour) + timed else timed
                }
                if (nightStart > minute) end = minOf(end, nightStart)
            }
            timed = if (minute >= end - 30) listOf(Tomorrow, NextWeek) else TIMED
            return if (halfHour) listOf(HalfHour) + timed else timed
        }

        private fun parseHm(s: String): Int? {
            val parts = s.trim().split(":")
            if (parts.size != 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }

        fun backText(restUntil: Double, nowEpoch: Double = System.currentTimeMillis() / 1000.0): String {
            val cal = java.util.Calendar.getInstance()
            fun dayStart(epoch: Double): Long {
                val c = java.util.Calendar.getInstance()
                c.timeInMillis = (epoch * 1000).toLong()
                c.set(java.util.Calendar.HOUR_OF_DAY, 0)
                c.set(java.util.Calendar.MINUTE, 0)
                c.set(java.util.Calendar.SECOND, 0)
                c.set(java.util.Calendar.MILLISECOND, 0)
                return c.timeInMillis
            }
            val days = ((dayStart(restUntil) - dayStart(nowEpoch)) / (24 * 60 * 60 * 1000.0)).toInt()
            return when {
                days <= 0 -> "Back later today"
                days == 1 -> "Back tomorrow"
                days < 7 -> "Back in $days days"
                else -> "Back next week"
            }
        }
    }
}

fun pulseBackText(until: Double): String = PulseRest.backText(until)

/** Rough relative time ("5 min. ago", "2 hours ago") for card timestamps. */
fun pulseRelative(epoch: Double, now: Double = System.currentTimeMillis() / 1000.0): String {
    val s = (now - epoch).let { if (it < 0) 0.0 else it }
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${(s / 60).toInt()} min. ago"
        s < 86400 -> {
            val h = (s / 3600).toInt()
            if (h == 1) "1 hour ago" else "$h hours ago"
        }
        else -> {
            val d = (s / 86400).toInt()
            if (d == 1) "yesterday" else "$d days ago"
        }
    }
}

// ------------------------------------------------------------------ refusal & action results

/** A Pulse step the plugin refused (400/409), parsed from `detail` (`PulseRefusal` in iOS). */
data class PulseRefusal(val code: String, val note: String = "") {
    val message: String
        get() = when (code) {
            "reading" -> "Pulse is already reading older chats."
            "paused" -> "A paused read is waiting. Carry on or cancel it first."
            "already_read" -> "Pulse has already read back that far."
            "memory_off" -> "Turn on Pulse's memory first."
            "pulse_off" -> "Turn on Pulse first."
            "no_home_chat" -> "Pulse needs its chat first."
            "unreadable" -> "Pulse couldn't read Hermes' chats on the host."
            "not_running" -> "Nothing is being read right now."
            "nothing_to_cancel" -> "There's nothing to cancel."
            "changed" -> "Pulse changed in the meantime. Try again."
            "invalid" -> "Pulse didn't accept that value" + (if (note.isNotBlank()) " ($note)." else ".")
            "past" -> "That time has already passed."
            "too_far" -> "Pick a time within a year."
            "reminders_off" -> "Turn on Pulse's memory and follow-ups first."
            "already_added" -> "This suggestion was already added."
            "dismissed" -> "This suggestion was set aside with Not now."
            "expired" -> "This suggestion has expired."
            "not_found" -> "Pulse no longer has this suggestion."
            "not_added" -> "There's nothing on your phone to remove."
            "already_undone" -> "Undo was already tapped for this suggestion."
            "unknown_event", "unknown_reminder" -> "Your phone hasn't told Hermes about it yet. Try again in a moment."
            else -> if (note.isNotBlank()) note else "Pulse didn't take that step."
        }
}

/** Result of a Pulse call: ok with a parsed value, or a refusal message for the user. */
sealed class PulseResult<out T> {
    data class Ok<T>(val value: T) : PulseResult<T>()
    data class Refused(val refusal: PulseRefusal) : PulseResult<Nothing>()
    data class Failed(val message: String) : PulseResult<Nothing>()

    val errorText: String?
        get() = when (this) {
            is Ok -> null
            is Refused -> refusal.message
            is Failed -> message
        }
}
