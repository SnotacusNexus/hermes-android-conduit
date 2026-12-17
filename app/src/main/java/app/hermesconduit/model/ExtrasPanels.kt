package app.hermesconduit.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Models for the conduit_push routes covered by the Settings / Waiting panels:
 * waiting routes (waiting.py), notification + cron routes (notifications.py),
 * speech-server routes (speech_server.py) and self-update routes (self_update.py).
 * Parsing is defensive: unknown keys ignored, malformed rows dropped.
 */

private fun JsonObject.strings(key: String): List<String>? =
    arr(key)?.mapNotNull { el -> (el as? JsonPrimitive)?.takeIf { it.isString }?.content }

// ------------------------------------------------------------------ waiting

/** One question of a clarify card the plugin kept with a waiting row (`decision`). */
data class WaitingCardQuestion(
    val qid: String,
    val question: String,
    val choices: List<String> = emptyList(),
    val multiSelect: Boolean = false,
)

/** A question's card carried on its waiting row (`decision`, kind clarify). */
data class WaitingCard(
    val requestId: String,
    val question: String = "",
    val choices: List<String> = emptyList(),
    val questions: List<WaitingCardQuestion> = emptyList(),
)

fun parseWaitingCard(o: JsonObject?): WaitingCard? {
    o ?: return null
    val requestId = o.str("request_id")?.takeIf { it.isNotBlank() } ?: return null
    val questions = o.arr("questions")?.mapNotNull { el ->
        val q = el as? JsonObject ?: return@mapNotNull null
        val qid = q.str("qid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        WaitingCardQuestion(
            qid = qid,
            question = q.str("question") ?: "",
            choices = q.strings("choices") ?: emptyList(),
            multiSelect = q.bool("multi_select") == true,
        )
    } ?: emptyList()
    return WaitingCard(
        requestId = requestId,
        question = o.str("question") ?: "",
        choices = o.strings("choices") ?: emptyList(),
        questions = questions,
    )
}

/** One row of `GET /waiting`'s `waiting[]` (docs/CONTRACT_BOTS.md §8). */
data class WaitingRow(
    val id: String,
    val kind: String,
    val title: String = "",
    val summary: String = "",
    val sessionIds: List<String> = emptyList(),
    val questions: Int = 0,
    val at: Double? = null,
    val room: String? = null,
    val work: String? = null,
    val reason: String? = null,
    val card: WaitingCard? = null,
)

fun parseWaitingRow(o: JsonObject): WaitingRow? {
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    val kind = o.str("kind")?.takeIf { it.isNotBlank() } ?: return null
    return WaitingRow(
        id = id,
        kind = kind,
        title = o.str("title") ?: "",
        summary = o.str("summary") ?: "",
        sessionIds = o.strings("session_ids") ?: emptyList(),
        questions = o.int("questions") ?: 0,
        at = o.num("at"),
        room = o.str("room")?.takeIf { it.isNotBlank() },
        work = o.str("work")?.takeIf { it.isNotBlank() },
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
        card = parseWaitingCard(o.obj("decision")),
    )
}

/** A question the bot asked past its turn (`questions[]` in `GET /waiting`). */
data class WaitingAskedQuestion(
    val id: String,
    val ref: String,
    val title: String = "",
    val text: String = "",
    val at: Double? = null,
    val choices: List<String> = emptyList(),
    val recommended: String = "",
    val chat: String = "",
    val chatTitle: String = "",
    val actions: List<String> = emptyList(),
    val sessionIds: List<String> = emptyList(),
)

fun parseWaitingAskedQuestion(o: JsonObject): WaitingAskedQuestion? {
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    return WaitingAskedQuestion(
        id = id,
        ref = o.str("ref")?.takeIf { it.isNotBlank() } ?: id,
        title = o.str("title") ?: "",
        text = o.str("text") ?: "",
        at = o.num("at") ?: o.num("created_at"),
        choices = o.strings("choices") ?: emptyList(),
        recommended = o.str("recommended") ?: "",
        chat = o.str("chat") ?: "",
        chatTitle = o.str("chat_title") ?: "",
        actions = o.strings("actions") ?: emptyList(),
        sessionIds = o.strings("session_ids") ?: emptyList(),
    )
}

/** One finished reply in `GET /waiting`'s `replies[]` feed. */
data class WaitingReply(
    val id: String,
    val sessionId: String = "",
    val sessionIds: List<String> = emptyList(),
    val at: Double? = null,
    val sessionTitle: String = "",
)

fun parseWaitingReply(o: JsonObject): WaitingReply? {
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    return WaitingReply(
        id = id,
        sessionId = o.str("session_id") ?: o.str("stored_session_id") ?: "",
        sessionIds = o.strings("session_ids") ?: emptyList(),
        at = o.num("at"),
        sessionTitle = o.str("session_title") ?: "",
    )
}

/** `GET /waiting` response. */
data class WaitingListing(
    val waiting: List<WaitingRow> = emptyList(),
    val questions: List<WaitingAskedQuestion> = emptyList(),
    val replies: List<WaitingReply> = emptyList(),
    val cardAnswers: Boolean = false,
    val now: Double? = null,
) {
    val isEmpty: Boolean get() = waiting.isEmpty() && questions.isEmpty() && replies.isEmpty()
}

fun parseWaitingListing(o: JsonObject?): WaitingListing? {
    o ?: return null
    return WaitingListing(
        waiting = o.arr("waiting")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseWaitingRow) } ?: emptyList(),
        questions = o.arr("questions")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseWaitingAskedQuestion) } ?: emptyList(),
        replies = o.arr("replies")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseWaitingReply) } ?: emptyList(),
        cardAnswers = o.bool("card_answers") == true,
        now = o.num("now"),
    )
}

// ------------------------------------------------------------- notifications

/** `GET/PUT /notifications/reply-sources` — per-source "reply ready" switch. */
data class ReplySourcesSettings(val sources: Map<String, Boolean>)

fun parseReplySources(o: JsonObject?): ReplySourcesSettings? {
    val sources = o?.obj("sources") ?: return null
    val out = LinkedHashMap<String, Boolean>()
    for ((key, value) in sources) {
        val b = (value as? JsonPrimitive)?.let { if (it.isString) null else it.content.toBooleanStrictOrNull() }
        out[key] = b ?: true
    }
    return ReplySourcesSettings(out)
}

/** `GET/PUT /cron/notifications` — muted job ids, bot-acting job ids, report capability. */
data class CronNotifications(
    val muted: List<String> = emptyList(),
    val act: List<String> = emptyList(),
    val showsReports: Boolean = false,
)

fun parseCronNotifications(o: JsonObject?): CronNotifications? {
    o ?: return null
    if (!o.containsKey("muted") && !o.containsKey("act")) return null
    return CronNotifications(
        muted = o.strings("muted") ?: emptyList(),
        act = o.strings("act") ?: emptyList(),
        showsReports = o.bool("shows_reports") == true,
    )
}

/** `GET /notifications/quiet-turns?session_id=…` — whether the chat's last reply was quiet. */
data class QuietTurnInfo(
    val kept: Boolean,
    val sessionId: String = "",
    val quiet: Boolean = false,
    val ageS: Int? = null,
    val place: String? = null,
)

fun parseQuietTurn(o: JsonObject?): QuietTurnInfo? {
    o ?: return null
    val turn = o.obj("turn")
    if (turn == null) return QuietTurnInfo(kept = false)
    return QuietTurnInfo(
        kept = true,
        sessionId = turn.str("session_id") ?: "",
        quiet = turn.bool("quiet") == true,
        ageS = turn.int("age_s"),
        place = turn.str("place")?.takeIf { it.isNotBlank() },
    )
}

// ------------------------------------------------------------ speech server

/** `GET /speech-server/status` (docs/CONTRACT_VOICE.md §4). */
data class SpeechServerStatus(
    val configured: Boolean = false,
    val available: Boolean = false,
    val url: String? = null,
    val hasKey: Boolean = false,
    val driveTurns: Boolean = false,
    val ownModel: Boolean = false,
    val model: String? = null,
    val voice: String? = null,
    val transcriptionModel: String? = null,
    val reason: String? = null,
)

fun parseSpeechServerStatus(o: JsonObject?): SpeechServerStatus? {
    o ?: return null
    return SpeechServerStatus(
        configured = o.bool("configured") == true,
        available = o.bool("available") == true,
        url = o.str("url")?.takeIf { it.isNotBlank() },
        hasKey = o.bool("has_key") == true,
        driveTurns = o.bool("drive_turns") == true,
        ownModel = o.bool("own_model") == true,
        model = o.str("model")?.takeIf { it.isNotBlank() },
        voice = o.str("voice")?.takeIf { it.isNotBlank() },
        transcriptionModel = o.str("transcription_model")?.takeIf { it.isNotBlank() },
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
    )
}

/** One entry of `GET /speech-server/presets`. */
data class SpeechPreset(
    val id: String,
    val name: String,
    val needsKey: Boolean = false,
    val driveTurns: Boolean = false,
    val url: String? = null,
    val urlHint: String? = null,
    val docsUrl: String? = null,
    val model: String? = null,
    val voice: String? = null,
    val transcriptionModel: String? = null,
)

fun parseSpeechPresets(o: JsonObject?): List<SpeechPreset> =
    o?.arr("presets")?.mapNotNull { el ->
        val p = el as? JsonObject ?: return@mapNotNull null
        val id = p.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = p.str("name")?.takeIf { it.isNotBlank() } ?: id
        SpeechPreset(
            id = id,
            name = name,
            needsKey = p.bool("needs_key") == true,
            driveTurns = p.bool("drive_turns") == true,
            url = p.str("url")?.takeIf { it.isNotBlank() },
            urlHint = p.str("url_hint")?.takeIf { it.isNotBlank() },
            docsUrl = p.str("docs_url")?.takeIf { it.isNotBlank() },
            model = p.str("model")?.takeIf { it.isNotBlank() },
            voice = p.str("voice")?.takeIf { it.isNotBlank() },
            transcriptionModel = p.str("transcription_model")?.takeIf { it.isNotBlank() },
        )
    } ?: emptyList()

/** `POST /speech-server/test` — always 200 with connected true/false (except 429/504). */
data class SpeechTestResult(
    val connected: Boolean = false,
    val url: String? = null,
    val latencyMs: Int? = null,
    val event: String? = null,
    val model: String? = null,
    val voice: String? = null,
    val answersAlone: Boolean? = null,
    val reason: String? = null,
)

fun parseSpeechTest(o: JsonObject?): SpeechTestResult? {
    o ?: return null
    val abilities = o.obj("abilities")
    return SpeechTestResult(
        connected = o.bool("connected") == true,
        url = o.str("url")?.takeIf { it.isNotBlank() },
        latencyMs = o.int("latency_ms"),
        event = o.str("event")?.takeIf { it.isNotBlank() },
        model = abilities?.str("model")?.takeIf { it.isNotBlank() },
        voice = abilities?.str("voice")?.takeIf { it.isNotBlank() },
        answersAlone = abilities?.bool("answers_alone"),
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
    )
}

// ------------------------------------------------------------- self update

/** A `conduit-self-update.json` job as `GET/POST /self/update` returns it. */
data class SelfUpdateJob(
    val id: String = "",
    val step: String = "",
    val detail: String? = null,
    val failedStep: String? = null,
    val code: String? = null,
    val version: String? = null,
    val fromVersion: String? = null,
    val startedAt: Double? = null,
    val updatedAt: Double? = null,
    val finishedAt: Double? = null,
) {
    val running: Boolean
        get() = step in setOf("downloading", "restarting_gateway", "waiting_for_chats", "restarting_dashboard")
}

fun parseSelfUpdateJob(o: JsonObject?): SelfUpdateJob? {
    o ?: return null
    val step = o.str("step")?.takeIf { it.isNotBlank() } ?: return null
    return SelfUpdateJob(
        id = o.str("id") ?: "",
        step = step,
        detail = o.str("detail")?.takeIf { it.isNotEmpty() },
        failedStep = o.str("failed_step")?.takeIf { it.isNotBlank() },
        code = o.str("code")?.takeIf { it.isNotBlank() },
        version = o.str("version")?.takeIf { it.isNotBlank() },
        fromVersion = o.str("from_version")?.takeIf { it.isNotBlank() },
        startedAt = o.num("started_at"),
        updatedAt = o.num("updated_at"),
        finishedAt = o.num("finished_at"),
    )
}

/** `GET /self/update` response. */
data class SelfUpdateStatus(
    val job: SelfUpdateJob? = null,
    val bootId: String? = null,
    val loadedVersion: String? = null,
)

fun parseSelfUpdateStatus(o: JsonObject?): SelfUpdateStatus? {
    o ?: return null
    return SelfUpdateStatus(
        job = parseSelfUpdateJob(o.obj("job")),
        bootId = o.str("boot_id")?.takeIf { it.isNotBlank() },
        loadedVersion = o.str("loaded_version")?.takeIf { it.isNotBlank() },
    )
}
