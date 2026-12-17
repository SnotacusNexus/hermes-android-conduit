package app.hermesconduit.net

import android.net.Uri
import app.hermesconduit.model.KanbanBoard
import app.hermesconduit.model.KanbanBoards
import app.hermesconduit.model.KanbanTask
import app.hermesconduit.model.KanbanTaskDetail
import app.hermesconduit.model.bool
import app.hermesconduit.model.obj
import app.hermesconduit.model.parseKanbanBoard
import app.hermesconduit.model.parseKanbanBoards
import app.hermesconduit.model.parseKanbanTask
import app.hermesconduit.model.parseKanbanTaskDetail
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

    private companion object {
        const val BASE = "/api/plugins/kanban"
    }
}
