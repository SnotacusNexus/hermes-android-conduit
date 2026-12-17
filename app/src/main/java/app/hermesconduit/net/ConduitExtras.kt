package app.hermesconduit.net

import android.net.Uri
import app.hermesconduit.model.ChatDoneMark
import app.hermesconduit.model.ChatKanbanTasks
import app.hermesconduit.model.ChatLiveWork
import app.hermesconduit.model.ContextBaseline
import app.hermesconduit.model.Feed
import app.hermesconduit.model.FeedListener
import app.hermesconduit.model.FeedListing
import app.hermesconduit.model.FeedReport
import app.hermesconduit.model.FeedReportsPage
import app.hermesconduit.model.HistoryPage
import app.hermesconduit.model.isValidFeedId
import app.hermesconduit.model.isValidReportId
import app.hermesconduit.model.parseChatKanbanTasks
import app.hermesconduit.model.parseFeed
import app.hermesconduit.model.parseFeedListener
import app.hermesconduit.model.parseFeedListing
import app.hermesconduit.model.parseFeedReport
import app.hermesconduit.model.parseFeedReportOne
import app.hermesconduit.model.parseFeedReportsPage
import app.hermesconduit.model.LatestPreview
import app.hermesconduit.model.LiveStep
import app.hermesconduit.model.MutedChat
import app.hermesconduit.model.Prediction
import app.hermesconduit.model.ReplySpeed
import app.hermesconduit.model.ReviewRound
import app.hermesconduit.model.RichDiff
import app.hermesconduit.model.SessionUsage
import app.hermesconduit.model.bool
import app.hermesconduit.model.parseContextBaseline
import app.hermesconduit.model.parseDiffResponse
import app.hermesconduit.model.parseDoneMark
import app.hermesconduit.model.parseDoneMarks
import app.hermesconduit.model.parseHistoryPage
import app.hermesconduit.model.parseLatestPreviews
import app.hermesconduit.model.parseLiveSteps
import app.hermesconduit.model.parseLiveWork
import app.hermesconduit.model.parseMutedChats
import app.hermesconduit.model.parsePredictions
import app.hermesconduit.model.parseReplySpeeds
import app.hermesconduit.model.parseReviewRound
import app.hermesconduit.model.parseSessionUsage
import app.hermesconduit.model.CronNotifications
import app.hermesconduit.model.QuietTurnInfo
import app.hermesconduit.model.SelfUpdateJob
import app.hermesconduit.model.SelfUpdateStatus
import app.hermesconduit.model.SpeechPreset
import app.hermesconduit.model.SpeechServerStatus
import app.hermesconduit.model.SpeechTestResult
import app.hermesconduit.model.VoiceSummary
import app.hermesconduit.model.VoiceTagsAnswer
import app.hermesconduit.model.WaitingListing
import app.hermesconduit.model.EventRoutesState
import app.hermesconduit.model.MediaModelsInfo
import app.hermesconduit.model.MemoryContext
import app.hermesconduit.model.MemoryRecallResult
import app.hermesconduit.model.PersonalityDoc
import app.hermesconduit.model.PrefsExport
import app.hermesconduit.model.PrefsView
import app.hermesconduit.model.parseEventRoutes
import app.hermesconduit.model.parseMediaModels
import app.hermesconduit.model.parseMemoryContext
import app.hermesconduit.model.parseMemoryRecall
import app.hermesconduit.model.parsePersonality
import app.hermesconduit.model.parsePrefsExport
import app.hermesconduit.model.parsePrefsView
import app.hermesconduit.model.parseCronNotifications
import app.hermesconduit.model.parseQuietTurn
import app.hermesconduit.model.parseReplySources
import app.hermesconduit.model.parseSelfUpdateJob
import app.hermesconduit.model.parseSelfUpdateStatus
import app.hermesconduit.model.parseSpeechPresets
import app.hermesconduit.model.parseSpeechServerStatus
import app.hermesconduit.model.parseSpeechTest
import app.hermesconduit.model.parseVoiceSummary
import app.hermesconduit.model.parseVoiceTags
import app.hermesconduit.model.parseWaitingListing
import app.hermesconduit.model.parseTicks
import app.hermesconduit.model.arr
import app.hermesconduit.model.int
import app.hermesconduit.model.obj
import app.hermesconduit.model.str
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Result of POST /chats/done: ok=false on failure; mark=null when the chat is open/unmarked. */
data class DoneUpdate(val ok: Boolean, val mark: ChatDoneMark?)

/**
 * Result of POST /boards/taps: ok=false on failure; id is the tap id to drop if the chat message
 * fails; error is the server's refusal detail verbatim (e.g. "review.round is not this round").
 */
data class TapResult(val ok: Boolean, val id: String?, val error: String? = null)

/** Result of a feeds mutation: `value` on success, or the user-facing `detail` on 4xx/5xx. */
data class FeedOp<T>(val value: T?, val error: String?)

/** Answer to POST /feeds: the created feed (with `path`) + listener status after the create. */
data class FeedCreate(val feed: Feed?, val listener: FeedListener?)

/**
 * REST client for the conduit_push dashboard plugin's chat-extras routes
 * (`docs/CONTRACT_CHAT_EXTRAS.md`). Uses the already-authenticated [HermesApi] (same cookie jar
 * and headers as the rest of the dashboard). No profile query parameter is sent: the app only
 * speaks to the default profile.
 *
 * Every call is capability-gated via [has] and swallows plugin errors (404/405/501, old plugin,
 * network failure) so the features simply stay hidden instead of surfacing errors. A `404 Plugin
 * not found` flips [available] off for the rest of the connection.
 */
class ConduitExtras(private val api: HermesApi) {
    @Volatile var available: Boolean = false
        private set
    @Volatile var version: String = ""
        private set
    @Volatile var loadedVersion: String = ""
        private set
    @Volatile var restartNeeded: Boolean = false
        private set
    @Volatile var managed: Boolean = false
        private set
    @Volatile var capabilities: Set<String> = emptySet()
        private set

    fun has(cap: String): Boolean = available && cap in capabilities

    private fun path(p: String): String = "$BASE/$p"

    private fun sid(value: String): String = "session_id=" + Uri.encode(value)

    /** GET capabilities once after connect; false when the plugin isn't installed for this profile. */
    suspend fun loadCapabilities(): Set<String> {
        val res = try {
            api.get(path("capabilities"), timeoutMs = 10_000)
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405 || e.status == 501) {
                available = false
                capabilities = emptySet()
            }
            return capabilities
        } catch (_: Exception) {
            return capabilities
        }
        if (res == null) return capabilities
        available = true
        version = res.str("version") ?: ""
        loadedVersion = res.str("loaded_version") ?: version
        restartNeeded = res.bool("restart_needed") == true
        managed = res.bool("managed") == true
        val caps = res.arr("capabilities")?.mapNotNull { el ->
            (el as? JsonPrimitive)?.takeIf { it.isString }?.content
        }?.toSet() ?: emptySet()
        capabilities = caps
        return caps
    }

    /** Run one plugin call; null on any failure (including a plugin switched off mid-session). */
    private suspend fun <T> call(block: suspend () -> T?): T? = try {
        block()
    } catch (e: ApiException) {
        if (e.status == 404 && (e.message ?: "").contains("Plugin not found")) {
            available = false
        }
        null
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------- done marks

    suspend fun doneMarks(): List<ChatDoneMark>? = call {
        if (!has("chat-done")) return@call null
        api.get(path("chats/done"), timeoutMs = 15_000)?.let(::parseDoneMarks)
    }

    /** Marks/unmarks the chat; ok=false when the call failed, mark is null when unmarked. */
    suspend fun setChatDone(ids: List<String>, done: Boolean): DoneUpdate {
        if (!has("chat-done") || ids.isEmpty()) return DoneUpdate(false, null)
        return try {
            val body = buildJsonObject {
                put("ids", buildJsonArray { for (id in ids.take(8)) add(JsonPrimitive(id)) })
                put("done", done)
            }
            val res = api.post(path("chats/done"), body, timeoutMs = 15_000)
            if (res == null) DoneUpdate(false, null) else DoneUpdate(true, parseDoneMark(res))
        } catch (e: ApiException) {
            if (e.status == 404 && (e.message ?: "").contains("Plugin not found")) available = false
            DoneUpdate(false, null)
        } catch (_: Exception) {
            DoneUpdate(false, null)
        }
    }

    // -------------------------------------------------------- unread / previews

    /** Newest shown row time per chat id (null value = chat has no such row, absent = unknown). */
    suspend fun lastVisible(ids: List<String>): Map<String, Double?>? = call {
        if (!has("last-visible") || ids.isEmpty()) return@call null
        val body = buildJsonObject {
            put("ids", buildJsonArray { for (id in ids.take(200)) add(JsonPrimitive(id)) })
        }
        val res = api.post(path("sessions/last-visible"), body, timeoutMs = 15_000) ?: return@call null
        val map = res["sessions"] as? JsonObject ?: return@call null
        val out = LinkedHashMap<String, Double?>()
        for ((id, v) in map) {
            val p = v as? JsonPrimitive
            out[id] = if (p == null || p is JsonNull || p.isString) null else p.content.toDoubleOrNull()
        }
        out
    }

    suspend fun latestPreviews(ids: List<String>): Map<String, LatestPreview>? = call {
        if (!has("latest-preview") || ids.isEmpty()) return@call null
        val body = buildJsonObject {
            put("ids", buildJsonArray { for (id in ids.take(200)) add(JsonPrimitive(id)) })
        }
        val res = api.post(path("sessions/latest-preview"), body, timeoutMs = 15_000)
        parseLatestPreviews(res ?: return@call null)
    }

    // ------------------------------------------------------------------- mute

    suspend fun mutedChats(): List<MutedChat>? = call {
        if (!has("chat-mute")) return@call null
        api.get(path("notifications/muted-chats"), timeoutMs = 15_000)?.let(::parseMutedChats)
    }

    /** `muteS`: seconds, null = until unmuted, 0 = unmute. Returns the updated mute list. */
    suspend fun setMuted(sessionIds: List<String>, muteS: Double?): List<MutedChat>? = call {
        if (!has("chat-mute") || sessionIds.isEmpty()) return@call null
        val body = buildJsonObject {
            put("session_ids", buildJsonArray { for (id in sessionIds.take(16)) add(JsonPrimitive(id)) })
            put("mute_s", if (muteS == null) JsonNull else JsonPrimitive(muteS))
        }
        val res = api.put(path("notifications/muted-chats"), body, timeoutMs = 15_000)
        parseMutedChats(res ?: return@call null)
    }

    // ------------------------------------------------------- live steps / work

    suspend fun liveSteps(): Map<String, LiveStep> = call {
        if (!has("live-steps")) return@call emptyMap()
        parseLiveSteps(api.get(path("live-steps"), timeoutMs = 8_000))
    } ?: emptyMap()

    suspend fun liveWork(sessionId: String): ChatLiveWork? = call {
        if (!has("chat-live-work") || sessionId.isBlank()) return@call null
        parseLiveWork(api.get(path("sessions/live-work") + "?" + sid(sessionId), timeoutMs = 12_000))
    }

    // ------------------------------------------------------------ usage extras

    suspend fun usage(sessionId: String): SessionUsage? = call {
        if (!has("session-usage") || sessionId.isBlank()) return@call null
        parseSessionUsage(api.get(path("sessions/usage") + "?" + sid(sessionId), timeoutMs = 20_000))
    }

    suspend fun contextBaseline(model: String?): ContextBaseline? = call {
        if (!has("context-baseline")) return@call null
        val q = if (model.isNullOrBlank()) "" else "?model=" + Uri.encode(model)
        // First measurement can take seconds; the plugin caches it ~10 min.
        parseContextBaseline(api.get(path("context/baseline") + q, timeoutMs = 65_000))
    }

    suspend fun replySpeeds(sessionId: String): List<ReplySpeed> = call {
        if (!has("reply-speeds") || sessionId.isBlank()) return@call emptyList()
        parseReplySpeeds(api.get(path("sessions/reply-speeds") + "?" + sid(sessionId), timeoutMs = 20_000))
    } ?: emptyList()

    // ---------------------------------------------------------- history paging

    suspend fun historyPage(sessionId: String, limit: Int, offset: Int, order: String = "latest"): HistoryPage? = call {
        if (!has("history-page") || sessionId.isBlank()) return@call null
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("limit", limit)
            put("offset", offset)
            put("order", order)
        }
        parseHistoryPage(api.post(path("sessions/history-page"), body, timeoutMs = 35_000))
    }

    // -------------------------------------------------------- predict / side Q

    suspend fun predictReplies(sessionId: String, count: Int = 3, waitS: Double = 20.0): List<Prediction> = call {
        if (!has("predict") || sessionId.isBlank()) return@call emptyList()
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("kind", "replies")
            put("count", count.coerceIn(1, 5))
            put("model", "fast")
            put("wait_s", waitS)
        }
        parsePredictions(api.post(path("predict"), body, timeoutMs = (waitS * 1000).toLong() + 5_000))
    } ?: emptyList()

    suspend fun sideQuestion(sessionId: String, question: String, waitS: Double = 100.0): String? = call {
        if (!has("side-question") || sessionId.isBlank() || question.isBlank()) return@call null
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("question", question.take(40_000))
            put("wait_s", waitS)
        }
        api.post(path("side-question"), body, timeoutMs = (waitS * 1000).toLong() + 8_000)?.str("text")
    }

    // ------------------------------------------------- rich cards: boards routes

    /** GET /boards/checklists?session=… — ticked item texts per checklist key for a chat. */
    suspend fun checklistTicks(sessions: List<String>): Map<String, List<String>>? = call {
        if (!has("board-checklists")) return@call null
        val ids = sessions.filter { it.isNotBlank() }.take(4)
        if (ids.isEmpty()) return@call null
        val q = ids.joinToString("&") { "session=" + Uri.encode(it) }
        parseTicks(api.get(path("boards/checklists") + "?" + q, timeoutMs = 15_000))
    }

    /** POST /boards/checklists with one `change` {item, ticked}; returns the chat's ticks after it. */
    suspend fun saveChecklist(
        sessions: List<String>,
        key: String,
        title: String,
        items: List<String>,
        changeItem: String,
        ticked: Boolean,
    ): Map<String, List<String>>? = call {
        if (!has("board-checklists")) return@call null
        val ids = sessions.filter { it.isNotBlank() }.distinct().take(4)
        if (ids.isEmpty()) return@call null
        val body = buildJsonObject {
            put("sessions", buildJsonArray { for (id in ids) add(JsonPrimitive(id)) })
            put("key", key.lowercase().take(80))
            if (title.isNotBlank()) put("title", title.take(80))
            put("items", buildJsonArray {
                for (item in items.distinctBy { it.lowercase() }.take(40)) add(JsonPrimitive(item.take(120)))
            })
            putJsonObject("change") {
                put("item", changeItem.take(120))
                put("ticked", ticked)
            }
        }
        parseTicks(api.post(path("boards/checklists"), body, timeoutMs = 15_000))
    }

    /** POST /boards/taps — a card button tap, or a review mark when [review] is given (action="review"). */
    suspend fun postTap(
        sessions: List<String>,
        card: JsonObject,
        action: String,
        values: JsonObject? = null,
        review: JsonObject? = null,
    ): TapResult {
        if (!has("card-taps") || action.isBlank()) return TapResult(false, null, "Card taps are not available on this host")
        val ids = sessions.filter { it.isNotBlank() }.distinct().take(4)
        if (ids.isEmpty()) return TapResult(false, null, "No chat to send this to")
        return try {
            val body = buildJsonObject {
                put("sessions", buildJsonArray { for (id in ids) add(JsonPrimitive(id)) })
                put("card", card)
                put("action", action)
                if (values != null && values.isNotEmpty()) put("values", values)
                if (review != null) put("review", review)
            }
            val res = api.post(path("boards/taps"), body, timeoutMs = 20_000)
            if (res == null) TapResult(false, null, "No answer from the host")
            else if (res.bool("ok") == true) TapResult(true, res.str("id"))
            else TapResult(false, null, res.str("detail") ?: "The host refused the tap")
        } catch (e: ApiException) {
            if (e.status == 404 && (e.message ?: "").contains("Plugin not found")) available = false
            TapResult(false, null, apiErrorDetail(e))
        } catch (e: Exception) {
            TapResult(false, null, e.message ?: "Could not reach the host")
        }
    }

    /** DELETE /boards/taps?id=… — forget a tap whose chat message could not be sent. */
    suspend fun dropTap(id: String): Boolean = call {
        if (!has("card-tap-drop") || id.isBlank()) return@call false
        val res = api.delete(path("boards/taps") + "?id=" + Uri.encode(id), timeoutMs = 15_000)
        res?.bool("ok") == true
    } ?: false

    /** GET /boards/diffs?id=cd-… — whole diff kept for a long diff card. */
    suspend fun diff(id: String): RichDiff? = call {
        if (!has("diff-cards") || id.isBlank()) return@call null
        parseDiffResponse(api.get(path("boards/diffs") + "?id=" + Uri.encode(id), timeoutMs = 20_000))
    }

    /** GET /boards/reviews?id=rv-…[&round=N] — one round of a review card (decisions + HTML pages). */
    suspend fun reviewRound(id: String, round: Int? = null): ReviewRound? = call {
        if (!has("review-cards") || id.isBlank()) return@call null
        val q = "id=" + Uri.encode(id) + (round?.let { "&round=$it" } ?: "")
        parseReviewRound(api.get(path("boards/reviews") + "?" + q, timeoutMs = 25_000))
    }

    // ------------------------------------------------ feeds / Inbox (CONTRACT_TASKS_FEEDS §7)

    /**
     * Classify a feeds mutation into [FeedOp]. Capability-gated on `feeds`; 404 `Plugin not
     * found` flips [available] off like the reads. 400/404/409/410/413/429/503 `detail`
     * strings are shown verbatim (the plugin's refusals are written for people).
     */
    private suspend fun <T> feedMutate(block: suspend () -> T?): FeedOp<T> {
        if (!has("feeds")) return FeedOp(null, null)
        return try {
            val v = block()
            if (v == null) FeedOp(null, "Unexpected answer from the host") else FeedOp(v, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 404 && (e.message ?: "").contains("Plugin not found")) available = false
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    private fun feedQuery(vararg pairs: Pair<String, String?>): String {
        val parts = pairs.mapNotNull { (k, v) ->
            v?.takeIf { it.isNotEmpty() }?.let { Uri.encode(k) + "=" + Uri.encode(it) }
        }
        return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    /** `GET /feeds` — feeds, profile, listener status. Null when absent/failed. */
    suspend fun feeds(): FeedListing? = call {
        if (!has("feeds")) return@call null
        parseFeedListing(api.get(path("feeds"), timeoutMs = 15_000))
    }

    /** `POST /feeds` — name (≤60) + push; the first feed turns the listener on. */
    suspend fun createFeed(name: String, push: String = "badge"): FeedOp<FeedCreate> = feedMutate {
        val body = buildJsonObject {
            put("name", name.trim().take(60))
            put("push", push)
        }
        val res = api.post(path("feeds"), body, timeoutMs = 20_000) ?: return@feedMutate null
        FeedCreate(
            feed = res.obj("feed")?.let(::parseFeed),
            listener = parseFeedListener(res.obj("listener")),
        )
    }

    /** `PATCH /feeds/{id}` — any subset of name/group/pinned/muted/push/keep_days/keep_reports. */
    suspend fun updateFeed(feedId: String, patch: JsonObject): FeedOp<Feed> = feedMutate {
        if (!isValidFeedId(feedId)) return@feedMutate null
        val res = api.patch(path("feeds/$feedId"), patch, timeoutMs = 20_000) ?: return@feedMutate null
        res.obj("feed")?.let(::parseFeed)
    }

    /** `DELETE /feeds/{id}` — returns the deleted feed id. */
    suspend fun deleteFeed(feedId: String): FeedOp<String> = feedMutate {
        if (!isValidFeedId(feedId)) return@feedMutate null
        val res = api.delete(path("feeds/$feedId"), timeoutMs = 20_000) ?: return@feedMutate null
        res.str("deleted")?.takeIf { it.isNotBlank() } ?: feedId
    }

    /** `POST /feeds/{id}/rotate` — a new token; `keepOld` keeps the old one for 24 h. */
    suspend fun rotateFeed(feedId: String, keepOld: Boolean = false): FeedOp<Feed> = feedMutate {
        if (!isValidFeedId(feedId)) return@feedMutate null
        val body = buildJsonObject { put("keep_old", keepOld) }
        val res = api.post(path("feeds/$feedId/rotate"), body, timeoutMs = 20_000) ?: return@feedMutate null
        res.obj("feed")?.let(::parseFeed)
    }

    /** `GET /feeds/listener` — the host's listener status (flat object, not nested). */
    suspend fun feedListener(): FeedListener? = call {
        if (!has("feeds")) return@call null
        parseFeedListener(api.get(path("feeds/listener"), timeoutMs = 15_000))
    }

    /**
     * `PUT /feeds/listener` — owner-only; any subset of enabled/port/bind.
     * Answer nests the status under `listener`. 403 detail is returned verbatim.
     */
    suspend fun saveFeedListener(enabled: Boolean? = null, port: Int? = null, bind: String? = null): FeedOp<FeedListener> = feedMutate {
        val body = buildJsonObject {
            if (enabled != null) put("enabled", enabled)
            if (port != null) put("port", port)
            if (bind != null) put("bind", bind)
        }
        val res = api.put(path("feeds/listener"), body, timeoutMs = 20_000) ?: return@feedMutate null
        res.obj("listener")?.let(::parseFeedListener)
    }

    /** `GET /feeds/reports` — newest first; pass the previous page's `next` as [before]. */
    suspend fun feedReports(
        feedId: String? = null,
        unread: Boolean = false,
        unmuted: Boolean = false,
        severity: String? = null,
        before: String? = null,
        limit: Int = 50,
        q: String? = null,
    ): FeedReportsPage? = call {
        if (!has("feeds")) return@call null
        if (feedId != null && !isValidFeedId(feedId)) return@call null
        val query = feedQuery(
            "feed" to feedId,
            "unread" to if (unread) "true" else null,
            "unmuted" to if (unmuted) "true" else null,
            "severity" to severity?.takeIf { it in setOf("info", "warning", "critical") },
            "q" to q?.trim()?.takeIf { it.isNotEmpty() },
            "before" to before,
            "limit" to limit.coerceIn(1, 200).toString(),
        )
        parseFeedReportsPage(api.get(path("feeds/reports") + query, timeoutMs = 15_000))
    }

    /** `GET /feeds/reports/{id}` — one report. */
    suspend fun feedReport(reportId: String): FeedReport? = call {
        if (!has("feeds") || !isValidReportId(reportId)) return@call null
        parseFeedReportOne(api.get(path("feeds/reports/$reportId"), timeoutMs = 15_000))
    }

    /** `POST /feeds/reports/mark` — read/unread up to 500 report ids; value = changed rows. */
    suspend fun markFeedReports(ids: List<String>, read: Boolean): FeedOp<Int> = feedMutate {
        val valid = ids.filter(::isValidReportId).distinct().take(500)
        if (valid.isEmpty()) return@feedMutate null
        val body = buildJsonObject {
            put("ids", buildJsonArray { for (id in valid) add(JsonPrimitive(id)) })
            put("read", read)
        }
        val res = api.post(path("feeds/reports/mark"), body, timeoutMs = 20_000) ?: return@feedMutate null
        res.int("changed") ?: 0
    }

    /** `POST /feeds/reports/read-all` — all unread of a feed (or every feed when null) ≤ [upTo]. */
    suspend fun markFeedsReadAll(feedId: String? = null, upTo: Double? = null, unmuted: Boolean = false): FeedOp<Int> = feedMutate {
        if (feedId != null && !isValidFeedId(feedId)) return@feedMutate null
        val body = buildJsonObject {
            if (feedId != null) put("feed", feedId)
            if (upTo != null) put("up_to", upTo)
            if (unmuted) put("unmuted", true)
        }
        val res = api.post(path("feeds/reports/read-all"), body, timeoutMs = 20_000) ?: return@feedMutate null
        res.int("changed") ?: 0
    }

    // ---------------------------------------- chat's Kanban tasks line (CONTRACT_TASKS_FEEDS §6)

    /** `GET /sessions/kanban-tasks?session_id=` — tasks a chat handed to the board (cap `chat-kanban-tasks`). */
    suspend fun chatKanbanTasks(sessionId: String): ChatKanbanTasks? = call {
        if (!has("chat-kanban-tasks") || sessionId.isBlank()) return@call null
        parseChatKanbanTasks(api.get(path("sessions/kanban-tasks") + "?" + sid(sessionId), timeoutMs = 10_000))
    }

    // ---------------------------------------- Bots Home REST (docs/CONTRACT_BOTS.md §5-§9)

    /**
     * Per-bot plugin routes answer 404 `Plugin not found` when the bot's own Conduit plugin is
     * off; that is a normal per-bot state and must NOT flip the dashboard's [available] off,
     * so bot helpers use this catcher instead of [call].
     */
    private suspend fun <T> botCall(block: suspend () -> T?): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** `?profile=<name>` — omitted for the default profile (contract §10.2). */
    private fun profileQuery(profile: String?, extra: String = ""): String {
        val parts = ArrayList<String>()
        val p = profile?.trim() ?: ""
        if (p.isNotEmpty() && p != "default") parts.add("profile=" + Uri.encode(p))
        if (extra.isNotEmpty()) parts.add(extra)
        return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    /** `GET /workstreams` for one bot (cap `bot-workstreams`). Null when plugin is off for it. */
    suspend fun botWorkstreams(profile: String?): app.hermesconduit.model.BotWorkSnapshot? = botCall {
        if (!has("bot-workstreams")) return@botCall null
        val res = api.get(path("workstreams") + profileQuery(profile), timeoutMs = 20_000) ?: return@botCall null
        app.hermesconduit.model.parseBotWorkSnapshot(res)
    }

    /** `GET /waiting?profile=` → count of the bot's waiting rows (cap `waiting-list`). */
    suspend fun botWaitingCount(profile: String?): Int? = botCall {
        if (!has("waiting-list")) return@botCall null
        val res = api.get(path("waiting") + profileQuery(profile), timeoutMs = 20_000)
        app.hermesconduit.model.parseWaitingCount(res)
    }

    /** `GET /live-steps?profile=<bot>` (cap `live-steps`, 6 s timeout). */
    suspend fun botLiveSteps(profile: String?): Map<String, LiveStep> = botCall {
        if (!has("live-steps")) return@botCall emptyMap()
        parseLiveSteps(api.get(path("live-steps") + profileQuery(profile), timeoutMs = 6_000))
    } ?: emptyMap()

    /** `GET /directory/holds?profile=` (cap `bot-directory`). */
    suspend fun botHolds(profile: String?): app.hermesconduit.model.BotHolds? = botCall {
        if (!has("bot-directory")) return@botCall null
        val res = api.get(path("directory/holds") + profileQuery(profile), timeoutMs = 20_000) ?: return@botCall null
        app.hermesconduit.model.parseBotHolds(res)
    }

    /** `GET /directory/policy` — host-wide table (cap `bot-directory`). */
    suspend fun botPolicy(): app.hermesconduit.model.BotDirectoryPolicy? = botCall {
        if (!has("bot-directory")) return@botCall null
        val res = api.get(path("directory/policy"), timeoutMs = 20_000) ?: return@botCall null
        app.hermesconduit.model.parseBotPolicy(res)
    }

    /** `GET /profiles/plugin?name=<bot>` (cap `bot-plugin`). Names the bot with `name=`, never `profile=`. */
    suspend fun botPluginState(name: String): app.hermesconduit.model.BotPluginState? = botCall {
        if (!has("bot-plugin") || name.isBlank()) return@botCall null
        val res = api.get(path("profiles/plugin") + "?name=" + Uri.encode(name), timeoutMs = 20_000)
        app.hermesconduit.model.parseBotPluginState(res)
    }

    /**
     * `POST /profiles/plugin {name}` — turns the bot's own Conduit plugin on (server timeout 90 s;
     * client 100 s). Returns the state, or sets [error] to the plugin's `detail`.
     */
    suspend fun botTurnOnPlugin(name: String): FeedOp<app.hermesconduit.model.BotPluginState> {
        if (!has("bot-plugin") || name.isBlank()) return FeedOp(null, "This host can't turn the plugin on.")
        return try {
            val body = buildJsonObject { put("name", name) }
            val res = api.post(path("profiles/plugin"), body, timeoutMs = 100_000)
            val st = app.hermesconduit.model.parseBotPluginState(res)
            if (st == null) FeedOp(null, "Unexpected answer from the host") else FeedOp(st, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    /**
     * `POST /workstreams/{ref}/{action}` (cap `bot-workstreams`). [body] is `{}` or `{text}` /
     * `{request_id}` / `{choice}` per FIVE.2. Returns the answer object or the refusal `detail`.
     */
    suspend fun botWorkAction(
        profile: String?,
        ref: String,
        action: String,
        body: JsonObject,
    ): FeedOp<JsonObject> {
        if (ref.isBlank() || action.isBlank()) return FeedOp(null, "Missing work action")
        if (!has("bot-workstreams")) return FeedOp(null, "Work actions aren't available on this host.")
        return try {
            val url = path("workstreams/" + Uri.encode(ref) + "/" + Uri.encode(action)) + profileQuery(profile)
            val res = api.post(url, body, timeoutMs = 20_000)
            if (res == null) FeedOp(null, "Unexpected answer from the host")
            else if (res.bool("ok") == false) FeedOp(null, res.str("detail") ?: "The host refused that action")
            else FeedOp(res, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    /** `GET /workstreams/settings?profile=` (cap `bot-work-settings`). */
    suspend fun botWorkSettings(profile: String?): app.hermesconduit.model.BotWorkSettings? = botCall {
        if (!has("bot-work-settings")) return@botCall null
        val res = api.get(path("workstreams/settings") + profileQuery(profile), timeoutMs = 20_000) ?: return@botCall null
        app.hermesconduit.model.parseBotWorkSettings(res)
    }

    /** `POST /workstreams/settings?profile=` — any subset of policy/max_running/after_restart/… */
    suspend fun saveBotWorkSettings(
        profile: String?,
        patch: JsonObject,
    ): FeedOp<app.hermesconduit.model.BotWorkSettings> {
        if (!has("bot-work-settings")) return FeedOp(null, "Work settings aren't available on this host.")
        if (patch.isEmpty()) return FeedOp(null, "Nothing changed")
        return try {
            val res = api.post(path("workstreams/settings") + profileQuery(profile), patch, timeoutMs = 20_000)
            val st = app.hermesconduit.model.parseBotWorkSettings(res)
            if (st == null) FeedOp(null, "Unexpected answer from the host") else FeedOp(st, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    /** `POST /directory/holds/remove?profile=` {id} (cap `bot-directory`). */
    suspend fun removeBotHold(profile: String?, entryId: String): FeedOp<String> {
        if (entryId.isBlank()) return FeedOp(null, "Missing hold id")
        if (!has("bot-directory")) return FeedOp(null, "Holds aren't available on this host.")
        return try {
            val body = buildJsonObject { put("id", entryId) }
            val res = api.post(path("directory/holds/remove") + profileQuery(profile), body, timeoutMs = 20_000)
            if (res == null) FeedOp(null, "Unexpected answer from the host")
            else FeedOp(res.str("removed") ?: entryId, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    /** `POST /directory/holds/visibility?profile=` {id, visibility, bots} (cap `bot-directory`). */
    suspend fun setBotHoldVisibility(
        profile: String?,
        entryId: String,
        visibility: String,
        bots: List<String>,
    ): FeedOp<app.hermesconduit.model.BotHold> {
        if (entryId.isBlank() || visibility.isBlank()) return FeedOp(null, "Missing hold id or visibility")
        if (!has("bot-directory")) return FeedOp(null, "Holds aren't available on this host.")
        return try {
            val body = buildJsonObject {
                put("id", entryId)
                put("visibility", visibility)
                put("bots", buildJsonArray {
                    if (visibility == "selected") for (b in bots.distinct().take(60)) add(JsonPrimitive(b))
                })
            }
            val res = api.post(path("directory/holds/visibility") + profileQuery(profile), body, timeoutMs = 20_000)
            val entry = res?.obj("entry")?.let { app.hermesconduit.model.parseBotHold(it) }
            if (entry == null) FeedOp(null, "Unexpected answer from the host") else FeedOp(entry, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    /** `POST /directory/policy` {category, level, bots} (host-wide, cap `bot-directory`). */
    suspend fun saveBotPolicy(
        category: String,
        level: String,
        bots: List<String>,
    ): FeedOp<app.hermesconduit.model.BotDirectoryCategory> {
        if (category.isBlank() || level.isBlank()) return FeedOp(null, "Missing category or level")
        if (!has("bot-directory")) return FeedOp(null, "Directory policy isn't available on this host.")
        return try {
            val body = buildJsonObject {
                put("category", category)
                put("level", level)
                put("bots", buildJsonArray {
                    if (level == "selected") for (b in bots.distinct().take(60)) add(JsonPrimitive(b))
                })
            }
            val res = api.post(path("directory/policy"), body, timeoutMs = 20_000)
            val cat = res?.obj("category")?.let { app.hermesconduit.model.parseBotDirectoryCategory(it) }
            if (cat == null) FeedOp(null, "Unexpected answer from the host") else FeedOp(cat, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    // ------------------------------------------------ waiting / notifications / speech / self

    /** Like [feedMutate] but gated on an arbitrary [cap]; captures the plugin's refusal detail. */
    private suspend fun <T> extrasOp(cap: String, block: suspend () -> T?): FeedOp<T> {
        if (!has(cap)) return FeedOp(null, null)
        return try {
            val v = block()
            if (v == null) FeedOp(null, "Unexpected answer from the host") else FeedOp(v, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 404 && (e.message ?: "").contains("Plugin not found")) available = false
            FeedOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            FeedOp(null, e.message ?: "Request failed")
        }
    }

    /** `GET /waiting[?after=]` — waits (approvals/questions/workstreams), asked questions, reply feed. */
    suspend fun waitingListing(after: Double? = null): FeedOp<WaitingListing> = extrasOp("waiting-list") {
        val q = if (after != null) "?after=" + after else ""
        parseWaitingListing(api.get(path("waiting") + q, timeoutMs = 15_000))
    }

    /**
     * `POST /waiting/approval` — answer a *pushed* approval (`choice` "once" or "deny", `commandSha` the
     * command the notification showed). The answer is `{status, message?}` on 200 (status can be
     * `not_waiting`, `changed`, `refused`, `too_late`, `failed`, `unconfirmed`), or a 4xx detail.
     */
    suspend fun answerWaitingApproval(sessionId: String, choice: String, commandSha: String = ""): FeedOp<JsonObject> =
        extrasOp("approval-push-answers") {
            if (sessionId.isBlank()) return@extrasOp null
            val body = buildJsonObject {
                put("session_id", sessionId)
                put("choice", choice)
                put("command_sha", commandSha)
            }
            api.post(path("waiting/approval"), body, timeoutMs = 30_000)
        }

    /** `POST /waiting/answer` — answer one question of a waiting row's `decision` card. */
    suspend fun answerWaitingCard(requestId: String, questionId: String, answer: String): FeedOp<JsonObject> =
        extrasOp("waiting-list") {
            if (requestId.isBlank() || questionId.isBlank()) return@extrasOp null
            val body = buildJsonObject {
                put("request_id", requestId)
                put("question_id", questionId)
                put("answer", answer)
            }
            api.post(path("waiting/answer"), body, timeoutMs = 20_000)
        }

    /** `GET /notifications/reply-sources` → per-source reply notifications switch. */
    suspend fun replySourcesSettings(): FeedOp<Map<String, Boolean>> = extrasOp("reply-sources") {
        parseReplySources(api.get(path("notifications/reply-sources"), timeoutMs = 15_000))?.sources
    }

    /** `PUT /notifications/reply-sources {source, notify}` → updated sources map. */
    suspend fun setReplySource(source: String, notify: Boolean): FeedOp<Map<String, Boolean>> =
        extrasOp("reply-sources") {
            val body = buildJsonObject {
                put("source", source)
                put("notify", notify)
            }
            parseReplySources(api.put(path("notifications/reply-sources"), body, timeoutMs = 15_000))?.sources
        }

    /** `GET /cron/notifications` → muted/acting job ids + whether reports can go to a Bot Chat. */
    suspend fun cronNotifications(): FeedOp<CronNotifications> = extrasOp("cron-notifications") {
        parseCronNotifications(api.get(path("cron/notifications"), timeoutMs = 15_000))
    }

    /** `PUT /cron/notifications {job_id, notify}` — turn one job's pushes on/off. */
    suspend fun setCronJobNotify(jobId: String, notify: Boolean): FeedOp<CronNotifications> =
        extrasOp("cron-notifications") {
            if (jobId.isBlank()) return@extrasOp null
            val body = buildJsonObject {
                put("job_id", jobId)
                put("notify", notify)
            }
            parseCronNotifications(api.put(path("cron/notifications"), body, timeoutMs = 15_000))
        }

    /** `PUT /cron/notifications {job_id, act}` — let the bot act on one job's Bot Chat report. */
    suspend fun setCronJobAct(jobId: String, act: Boolean): FeedOp<CronNotifications> =
        extrasOp("cron-notifications") {
            if (jobId.isBlank()) return@extrasOp null
            val body = buildJsonObject {
                put("job_id", jobId)
                put("act", act)
            }
            parseCronNotifications(api.put(path("cron/notifications"), body, timeoutMs = 15_000))
        }

    /** `GET /notifications/quiet-turns?session_id=…` — whether the chat's last reply sent no push. */
    suspend fun quietTurn(sessionIds: List<String>): FeedOp<QuietTurnInfo> = extrasOp("quiet-turns") {
        val ids = sessionIds.filter { it.isNotBlank() }.distinct().take(4)
        if (ids.isEmpty()) return@extrasOp null
        val q = ids.joinToString("&") { "session_id=" + Uri.encode(it) }
        parseQuietTurn(api.get(path("notifications/quiet-turns") + "?" + q, timeoutMs = 15_000))
    }

    /** `PUT /notifications/on-screen {device, session_ids, hold_s}` — holds reply pushes for the chat. */
    suspend fun reportOnScreen(device: String, sessionIds: List<String>, holdS: Double): FeedOp<JsonObject> =
        extrasOp("chat-on-screen") {
            val body = buildJsonObject {
                put("device", device)
                put("session_ids", buildJsonArray { for (id in sessionIds.distinct().take(16)) add(JsonPrimitive(id)) })
                put("hold_s", holdS)
            }
            api.put(path("notifications/on-screen"), body, timeoutMs = 10_000)
        }

    /** `PUT /notifications/computer-in-use {device, hold_s}` — desktop in use, no reply pushes. */
    suspend fun reportComputerInUse(device: String, holdS: Double): FeedOp<JsonObject> =
        extrasOp("computer-in-use") {
            val body = buildJsonObject {
                put("device", device)
                put("hold_s", holdS)
            }
            api.put(path("notifications/computer-in-use"), body, timeoutMs = 10_000)
        }

    /** `GET /speech-server/status` — configuration + whether the server target is valid. */
    suspend fun speechServerStatus(): FeedOp<SpeechServerStatus> = extrasOp("speech-server") {
        parseSpeechServerStatus(api.get(path("speech-server/status"), timeoutMs = 20_000))
    }

    /** `GET /speech-server/presets` — known servers the host can fill in. */
    suspend fun speechServerPresets(): List<SpeechPreset> = call {
        if (!has("speech-server")) return@call null
        parseSpeechPresets(api.get(path("speech-server/presets"), timeoutMs = 10_000))
            .takeIf { it.isNotEmpty() }
    } ?: emptyList()

    /** `POST /speech-server/test` — dials the server from the host and waits for its first event. */
    suspend fun speechServerTest(): FeedOp<SpeechTestResult> = extrasOp("speech-server") {
        parseSpeechTest(api.post(path("speech-server/test"), buildJsonObject {}, timeoutMs = 30_000))
    }

    /** `GET /self/update` — plugin self-update job status + loaded version. */
    suspend fun selfUpdateStatus(): FeedOp<SelfUpdateStatus> = extrasOp("self-update") {
        parseSelfUpdateStatus(api.get(path("self/update"), timeoutMs = 20_000))
    }

    /** `POST /self/update` — asks the host to pull the plugin and restart gateway/dashboard. */
    suspend fun startSelfUpdate(): FeedOp<SelfUpdateJob> = extrasOp("self-update") {
        val res = api.post(path("self/update"), buildJsonObject {}, timeoutMs = 30_000) ?: return@extrasOp null
        parseSelfUpdateJob(res.obj("job"))
    }

    // ------------------------------------------------ voice history (voice_calls.py)

    /** `GET /voice/tags` — voice labels keyed by session id + calls kept with chats. */
    suspend fun voiceTags(): FeedOp<VoiceTagsAnswer> = extrasOp("voice-tags") {
        parseVoiceTags(api.get(path("voice/tags"), timeoutMs = 15_000))
    }

    /** `GET /voice/summary?session_id=` — stored call summary (`available` false when none). */
    suspend fun voiceSummary(sessionId: String): FeedOp<VoiceSummary> = extrasOp("voice-summary") {
        if (sessionId.isBlank()) return@extrasOp null
        parseVoiceSummary(api.get(path("voice/summary") + "?" + sid(sessionId), timeoutMs = 12_000))
    }

    /** `POST /voice/archive {session_id}` — archives a Classic voice chat; true when the host archived it. */
    suspend fun voiceArchive(sessionId: String): FeedOp<Boolean> = extrasOp("voice-sessions") {
        if (sessionId.isBlank()) return@extrasOp null
        val res = api.post(path("voice/archive"), buildJsonObject { put("session_id", sessionId) }, timeoutMs = 15_000)
            ?: return@extrasOp null
        res.bool("archived") == true
    }

    // ------------------------------------------------ host utilities: memory / prefs / media / event routes

    /** `GET /memory/context` — read-only Hermes memory snapshot (MEMORY.md/USER.md + provider). */
    suspend fun memoryContext(): FeedOp<MemoryContext> = extrasOp("memory") {
        parseMemoryContext(api.get(path("memory/context"), timeoutMs = 25_000))
    }

    /** `POST /memory/recall {query}` — external memory provider recall (read-only; 20 s cap). */
    suspend fun memoryRecall(query: String): FeedOp<MemoryRecallResult> = extrasOp("memory") {
        val q = query.trim()
        if (q.isBlank()) return@extrasOp null
        val body = buildJsonObject { put("query", q) }
        parseMemoryRecall(api.post(path("memory/recall"), body, timeoutMs = 20_000))
    }

    /** `GET /personality` — the profile's SOUL.md as Hermes loads it (read-only). */
    suspend fun personalityDoc(): FeedOp<PersonalityDoc> = extrasOp("personality") {
        parsePersonality(api.get(path("personality"), timeoutMs = 15_000))
    }

    /** `GET /conduit-prefs` — preferences synced across devices (view: revision + values map). */
    suspend fun conduitPrefs(): FeedOp<PrefsView> = extrasOp("conduit-prefs") {
        parsePrefsView(api.get(path("conduit-prefs"), timeoutMs = 15_000))
    }

    /** `GET /conduit-prefs/export` — the whole prefs map as a portable JSON export document. */
    suspend fun exportConduitPrefs(): FeedOp<PrefsExport> = extrasOp("conduit-prefs") {
        parsePrefsExport(api.get(path("conduit-prefs/export"), timeoutMs = 15_000))
    }

    /**
     * `POST /conduit-prefs/import?replace=…` — takes an export document (`{kind:"conduit-prefs",…}`);
     * imported keys win, `replace` drops the keys it lacks. Returns the view afterwards; refusals
     * carry the plugin's detail verbatim.
     */
    suspend fun importConduitPrefs(document: JsonObject, replace: Boolean): FeedOp<PrefsView> =
        extrasOp("conduit-prefs") {
            val q = if (replace) "?replace=true" else "?replace=false"
            parsePrefsView(api.post(path("conduit-prefs/import") + q, document, timeoutMs = 25_000))
        }

    /** `GET /media-models/{kind}` (kind `image_gen` or `video_gen`). */
    suspend fun mediaModels(kind: String): FeedOp<MediaModelsInfo> = extrasOp("media-models") {
        if (kind.isBlank()) return@extrasOp null
        parseMediaModels(api.get(path("media-models/" + Uri.encode(kind)), timeoutMs = 15_000))
    }

    /** `PUT /media-models/{kind} {model}` — saves a pick where the backend reads it. */
    suspend fun setMediaModel(kind: String, model: String): FeedOp<String> = extrasOp("media-models") {
        if (kind.isBlank() || model.isBlank()) return@extrasOp null
        val res = api.put(path("media-models/" + Uri.encode(kind)), buildJsonObject { put("model", model) }, timeoutMs = 20_000)
            ?: return@extrasOp null
        res.str("model") ?: model
    }

    /** `GET /event-routes` — connector event rules, match log, source list and limits. */
    suspend fun eventRoutes(): FeedOp<EventRoutesState> = extrasOp("event-routes") {
        parseEventRoutes(api.get(path("event-routes"), timeoutMs = 15_000))
    }

    /** `POST /event-routes` — adds a rule (`source` required) and returns the full new state. */
    suspend fun addEventRoute(body: JsonObject): FeedOp<EventRoutesState> = extrasOp("event-routes") {
        parseEventRoutes(api.post(path("event-routes"), body, timeoutMs = 15_000))
    }

    /** `PATCH /event-routes/{rule_id}` — updates a rule and returns the full new state. */
    suspend fun updateEventRoute(ruleId: String, body: JsonObject): FeedOp<EventRoutesState> =
        extrasOp("event-routes") {
            if (ruleId.isBlank()) return@extrasOp null
            parseEventRoutes(api.patch(path("event-routes/" + Uri.encode(ruleId)), body, timeoutMs = 15_000))
        }

    /** `DELETE /event-routes/{rule_id}` — removes a rule and returns the full new state. */
    suspend fun deleteEventRoute(ruleId: String): FeedOp<EventRoutesState> = extrasOp("event-routes") {
        if (ruleId.isBlank()) return@extrasOp null
        parseEventRoutes(api.delete(path("event-routes/" + Uri.encode(ruleId)), timeoutMs = 15_000))
    }

    private companion object {
        const val BASE = "/api/plugins/conduit_push"
    }
}
