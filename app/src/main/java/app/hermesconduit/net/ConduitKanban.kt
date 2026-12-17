package app.hermesconduit.net

import android.net.Uri
import app.hermesconduit.model.KanbanActionResult
import app.hermesconduit.model.KanbanAssignee
import app.hermesconduit.model.KanbanAttachment
import app.hermesconduit.model.KanbanBoard
import app.hermesconduit.model.KanbanBoardMeta
import app.hermesconduit.model.KanbanBoards
import app.hermesconduit.model.KanbanEstimate
import app.hermesconduit.model.KanbanTask
import app.hermesconduit.model.KanbanTaskDetail
import app.hermesconduit.model.KanbanWorkerLog
import app.hermesconduit.model.bool
import app.hermesconduit.model.int
import app.hermesconduit.model.obj
import app.hermesconduit.model.parseKanbanActionResult
import app.hermesconduit.model.parseKanbanAssignees
import app.hermesconduit.model.parseKanbanAttachment
import app.hermesconduit.model.parseKanbanBoard
import app.hermesconduit.model.parseKanbanBoardMeta
import app.hermesconduit.model.parseKanbanBoards
import app.hermesconduit.model.parseKanbanEstimate
import app.hermesconduit.model.parseKanbanTask
import app.hermesconduit.model.parseKanbanTaskDetail
import app.hermesconduit.model.parseKanbanWorkerLog
import app.hermesconduit.model.arr
import app.hermesconduit.model.str
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Result of a Kanban mutation: `value` on success, or the user-facing `detail` on 400/409/404. */
data class KanbanOp<T>(val value: T?, val error: String?)

/**
 * REST client for Hermes' built-in Kanban dashboard plugin (`/api/plugins/kanban/…`,
 * docs/CONTRACT_TASKS_FEEDS.md §2-§4). This plugin has **no** conduit_push capability string:
 * reachability is probed with `GET /boards`; a 404/405/501 (or `Plugin not found`) sets
 * [available] false and the Tasks entry simply hides. Reads swallow errors (null); mutations
 * return [KanbanOp] carrying the server's 400/409 `detail` verbatim because those messages are
 * user-facing ("Cannot move to 'ready': blocked by parent(s) not done — …").
 *
 * Boards are shared/cross-profile: no `profile` parameter is ever sent. Every board/task call
 * sends `?board=<slug>` once a board is selected. `POST /boards/{slug}/switch` is never called
 * (it mutates the host-wide current board pointer); board selection stays client-side.
 */
class ConduitKanban(private val api: HermesApi) {
    @Volatile var available: Boolean = true
        private set
    @Volatile var checked: Boolean = false
        private set

    private fun path(p: String): String = "$BASE/$p"

    /** Reject blank ids and `.`/`..` path segments before building a URL (iOS does the same). */
    private fun safeId(id: String?): String? {
        val v = id?.trim() ?: return null
        if (v.isEmpty() || v == "." || v == ".." || v.contains('/')) return null
        return Uri.encode(v)
    }

    private fun q(vararg pairs: Pair<String, String?>): String {
        val parts = pairs.mapNotNull { (k, v) ->
            v?.takeIf { it.isNotEmpty() }?.let { Uri.encode(k) + "=" + Uri.encode(it) }
        }
        return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    /** 405/501 or a route-level 404 ("Not Found"/"Plugin not found") means the plugin isn't there. */
    private fun routeMissing(e: ApiException): Boolean {
        if (e.status == 405 || e.status == 501) return true
        if (e.status != 404) return false
        val msg = e.message ?: ""
        return msg.contains("Plugin not found", ignoreCase = true) || msg.contains("\"Not Found\"", ignoreCase = true)
    }

    private fun mark(e: ApiException) {
        if (routeMissing(e)) available = false
    }

    private suspend fun <T> call(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        mark(e)
        null
    } catch (_: Exception) {
        null
    }

    private suspend fun <T> mutate(block: suspend () -> T): KanbanOp<T> = try {
        KanbanOp(block(), null)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        mark(e)
        KanbanOp(null, apiErrorDetail(e))
    } catch (e: Exception) {
        KanbanOp(null, e.message ?: "Request failed")
    }

    // ------------------------------------------------------------------ reads

    /** `GET /boards` — first call doubles as the plugin-reachability probe. */
    suspend fun boards(): KanbanBoards? {
        checked = true
        return try {
            val res = api.get(path("boards"), timeoutMs = 20_000)
            available = true
            parseKanbanBoards(res)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405 || e.status == 501) available = false
            null
        } catch (_: Exception) {
            null
        }
    }

    /** `GET /board?board=` — authoritative board snapshot (8 default lanes + task rows). */
    suspend fun board(slug: String?): KanbanBoard? = call {
        val s = if (slug.isNullOrBlank()) null else safeId(slug) ?: return@call null
        parseKanbanBoard(api.get(path("board") + q("board" to s), timeoutMs = 20_000))
    }

    /** `GET /tasks/{id}?board=` — task detail (task, comments, events, attachments, links, runs). */
    suspend fun task(slug: String?, taskId: String): KanbanTaskDetail? = call {
        val id = safeId(taskId) ?: return@call null
        val s = if (slug.isNullOrBlank()) null else safeId(slug) ?: return@call null
        parseKanbanTaskDetail(api.get(path("tasks/$id") + q("board" to s), timeoutMs = 20_000))
    }

    // -------------------------------------------------------------- mutations

    /** `POST /tasks?board=` — body has title (required), optional body/assignee/priority. */
    suspend fun createTask(slug: String?, body: JsonObject): KanbanOp<KanbanTask?> = mutate {
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val res = api.post(path("tasks") + q("board" to s), body, timeoutMs = 20_000)
        res?.obj("task")?.let(::parseKanbanTask)
    }

    /** `PATCH /tasks/{id}?board=` — only the keys present in [patch] are changed server-side. */
    suspend fun patchTask(slug: String?, taskId: String, patch: JsonObject): KanbanOp<KanbanTask?> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val res = api.patch(path("tasks/$id") + q("board" to s), patch, timeoutMs = 20_000)
        res?.obj("task")?.let(::parseKanbanTask)
    }

    /** `DELETE /tasks/{id}?board=` → `{deleted:true, task_id}`. */
    suspend fun deleteTask(slug: String?, taskId: String): KanbanOp<Boolean> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val res = api.delete(path("tasks/$id") + q("board" to s), timeoutMs = 20_000)
        res?.bool("deleted") == true
    }

    /** `POST /tasks/{id}/comments?board=` — body required, author defaults to "dashboard" (we send "conduit"). */
    suspend fun addComment(slug: String?, taskId: String, body: String, author: String = "conduit"): KanbanOp<Boolean> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val payload = buildJsonObject {
            put("body", body)
            put("author", author)
        }
        val res = api.post(path("tasks/$id/comments") + q("board" to s), payload, timeoutMs = 20_000)
        res?.bool("ok") == true
    }

    /** `GET /assignees?board=` → `[{"name","on_disk","counts"}]` (profiles + board assignees). */
    suspend fun assignees(slug: String?): List<KanbanAssignee>? = call {
        val s = if (slug.isNullOrBlank()) null else safeId(slug) ?: return@call null
        parseKanbanAssignees(api.get(path("assignees") + q("board" to s), timeoutMs = 20_000))
    }

    /** `GET /tasks/{id}/log?board=&tail=` — worker stdout/stderr tail (host path + content). */
    suspend fun log(slug: String?, taskId: String, tail: Int = 200_000): KanbanWorkerLog? = call {
        val id = safeId(taskId) ?: return@call null
        val s = if (slug.isNullOrBlank()) null else safeId(slug) ?: return@call null
        parseKanbanWorkerLog(
            api.get(path("tasks/$id/log") + q("board" to s, "tail" to tail.toString()), timeoutMs = 20_000)
        )
    }

    // -------------------------------------------------- recovery & triage actions

    /** `POST /tasks/{id}/reclaim` → `{ok:true}`; 409 detail when the task isn't claimable. */
    suspend fun reclaim(slug: String?, taskId: String, reason: String? = null): KanbanOp<Boolean> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val payload = buildJsonObject { if (!reason.isNullOrBlank()) put("reason", reason) }
        val res = api.post(path("tasks/$id/reclaim") + q("board" to s), payload, timeoutMs = 20_000)
        res?.bool("ok") == true
    }

    /**
     * `POST /tasks/{id}/reassign` — body `{profile, reclaim_first, reason}`; blank/null profile
     * unassigns. iOS sends `reclaim_first: true`; 409 detail when still running and not reclaimed.
     */
    suspend fun reassign(
        slug: String?,
        taskId: String,
        profile: String?,
        reclaimFirst: Boolean = true,
        reason: String? = null,
    ): KanbanOp<Boolean> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val payload = buildJsonObject {
            put("profile", profile?.takeIf { it.isNotBlank() } ?: "")
            put("reclaim_first", reclaimFirst)
            if (!reason.isNullOrBlank()) put("reason", reason)
        }
        val res = api.post(path("tasks/$id/reassign") + q("board" to s), payload, timeoutMs = 30_000)
        res?.bool("ok") == true
    }

    /**
     * `POST /tasks/{id}/specify` — auxiliary-LLM specifier (can be slow: 120 s timeout). HTTP 200
     * even when declined: callers must inspect [KanbanActionResult.ok]/`reason`.
     */
    suspend fun specify(slug: String?, taskId: String): KanbanOp<KanbanActionResult> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val res = api.post(path("tasks/$id/specify") + q("board" to s), buildJsonObject { }, timeoutMs = 120_000)
        parseKanbanActionResult(res) ?: throw IllegalStateException("specify returned no result")
    }

    /**
     * `POST /tasks/{id}/estimate` — auxiliary-LLM rough token/complexity estimate (120 s timeout).
     * HTTP 200 even when `ok:false`; callers inspect `ok`/`reason`.
     */
    suspend fun estimate(slug: String?, taskId: String): KanbanOp<KanbanEstimate> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val res = api.post(path("tasks/$id/estimate") + q("board" to s), buildJsonObject { }, timeoutMs = 120_000)
        parseKanbanEstimate(res) ?: throw IllegalStateException("estimate returned no result")
    }

    /** `POST /dispatch?board=` — dispatcher nudge so the UI doesn't wait out the 60 s tick. */
    suspend fun dispatch(slug: String?): KanbanOp<String> = mutate {
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val res = api.post(path("dispatch") + q("board" to s), buildJsonObject { }, timeoutMs = 90_000)
        val spawned = res?.arr("spawned")?.size ?: 0
        val promoted = res?.int("promoted") ?: 0
        val reclaimed = res?.int("reclaimed") ?: 0
        val skipped = res?.arr("skipped_unassigned")?.size ?: 0
        buildString {
            append("Dispatch: $spawned spawned")
            if (promoted > 0) append(", $promoted promoted")
            if (reclaimed > 0) append(", $reclaimed reclaimed")
            if (skipped > 0) append(", $skipped unassigned skipped")
        }
    }

    // -------------------------------------------------------------- attachments

    /** `POST /tasks/{id}/attachments` multipart (`file` + `uploaded_by=conduit`). */
    suspend fun uploadAttachment(
        slug: String?,
        taskId: String,
        fileName: String,
        contentType: String?,
        bytes: ByteArray,
    ): KanbanOp<KanbanAttachment?> = mutate {
        val id = safeId(taskId) ?: throw IllegalArgumentException("bad task id")
        val s = if (slug.isNullOrBlank()) null else safeId(slug)
        val res = api.postMultipart(
            path = path("tasks/$id/attachments") + q("board" to s),
            fieldName = "file",
            fileName = fileName.ifBlank { "attachment" },
            contentType = contentType,
            bytes = bytes,
            formFields = mapOf("uploaded_by" to "conduit"),
            timeoutMs = 60_000,
        )
        res?.obj("attachment")?.let(::parseKanbanAttachment)
    }

    // ---------------------------------------------------------- board admin (§4.8)

    /** `POST /boards` — `switch` is always false (never mutate the host's current board). */
    suspend fun createBoard(
        slug: String,
        name: String?,
        description: String?,
        icon: String?,
        color: String?,
    ): KanbanOp<KanbanBoardMeta?> = mutate {
        val raw = slug.trim()
        if (raw.isEmpty() || raw == "." || raw == ".." || raw.contains('/')) {
            throw IllegalArgumentException("invalid board slug")
        }
        val payload = buildJsonObject {
            put("slug", raw)
            if (name != null) put("name", name)
            if (description != null) put("description", description)
            if (icon != null) put("icon", icon)
            if (color != null) put("color", color)
            put("switch", false)
        }
        val res = api.post(path("boards"), payload, timeoutMs = 20_000)
        res?.obj("board")?.let(::parseKanbanBoardMeta)
    }

    /** `PATCH /boards/{slug}` — only keys present in [patch] change; `""` clears description/icon/color. */
    suspend fun updateBoard(slug: String, patch: JsonObject): KanbanOp<KanbanBoardMeta?> = mutate {
        val s = safeId(slug) ?: throw IllegalArgumentException("bad board slug")
        val res = api.patch(path("boards/$s"), patch, timeoutMs = 20_000)
        res?.obj("board")?.let(::parseKanbanBoardMeta)
    }

    /** `DELETE /boards/{slug}` — archives (recoverable); `delete=true` is never sent. */
    suspend fun archiveBoard(slug: String): KanbanOp<Boolean> = mutate {
        val s = safeId(slug) ?: throw IllegalArgumentException("bad board slug")
        val res = api.delete(path("boards/$s"), timeoutMs = 30_000)
        res?.obj("result") != null
    }

    // ------------------------------------------------------------- live events

    /** Opens a `/api/plugins/kanban/events` socket for [boardSlug] starting at [since]. */
    fun openEventSocket(
        boardSlug: String?,
        since: Long?,
        onSignal: (KanbanWsSignal) -> Unit,
    ): KanbanEventSocket = KanbanEventSocket(api, boardSlug, since, onSignal)

    private companion object {
        const val BASE = "/api/plugins/kanban"
    }
}
