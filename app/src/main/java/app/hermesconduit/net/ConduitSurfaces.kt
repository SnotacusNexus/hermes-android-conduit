package app.hermesconduit.net

import android.net.Uri
import app.hermesconduit.model.ArtifactPage
import app.hermesconduit.model.ArtifactPin
import app.hermesconduit.model.GitBranches
import app.hermesconduit.model.GitDiff
import app.hermesconduit.model.GitLog
import app.hermesconduit.model.GitStatus
import app.hermesconduit.model.PageMeta
import app.hermesconduit.model.PageSummary
import app.hermesconduit.model.PluginTerminalList
import app.hermesconduit.model.ResolveResult
import app.hermesconduit.model.ReviewChangeSet
import app.hermesconduit.model.TerminalRow
import app.hermesconduit.model.TerminalSettings
import app.hermesconduit.model.WorkspaceListing
import app.hermesconduit.model.WorkspaceRecent
import app.hermesconduit.model.WorkspaceSearchResult
import app.hermesconduit.model.parseArtifactPage
import app.hermesconduit.model.parseArtifactPinResponse
import app.hermesconduit.model.parseArtifactPins
import app.hermesconduit.model.parseGitBranches
import app.hermesconduit.model.parseGitDiff
import app.hermesconduit.model.parseGitLog
import app.hermesconduit.model.parseGitStatus
import app.hermesconduit.model.parsePageMeta
import app.hermesconduit.model.parsePages
import app.hermesconduit.model.parsePluginTerminals
import app.hermesconduit.model.parseResolve
import app.hermesconduit.model.parseReviewChanges
import app.hermesconduit.model.parseTerminalResponse
import app.hermesconduit.model.parseTerminalSettings
import app.hermesconduit.model.parseWorkspaceListing
import app.hermesconduit.model.parseWorkspaceRecent
import app.hermesconduit.model.bool
import app.hermesconduit.model.obj
import app.hermesconduit.model.str
import app.hermesconduit.model.parseWorkspaceSearch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Result of a git write action: the repository status after it (success), or the server's `detail`. */
data class GitOp(val status: GitStatus?, val body: JsonObject?, val error: String?)

/**
 * REST client for the conduit_push rich-surface routes (`docs/CONTRACT_CARDS.md` §3-§5):
 * artifacts + pins, Live Pages, workspace files/actions, workspace git (read views),
 * review-changes and plugin host terminals.
 *
 * Shares the logged-in [HermesApi] (cookie jar) and the capability set probed by [ConduitExtras].
 * Every helper is capability-gated via [has] and swallows plugin/network errors so a missing or
 * old plugin simply leaves the feature hidden. No `profile` query parameter is sent: the app
 * only speaks to the default profile.
 */
class ConduitSurfaces(private val api: HermesApi, private val extras: ConduitExtras) {

    fun has(cap: String): Boolean = extras.has(cap)

    private fun path(p: String): String = "$BASE/$p"

    private suspend fun <T> call(block: suspend () -> T?): T? = try {
        block()
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------- artifacts (§3)

    suspend fun artifacts(
        before: Long? = null,
        kind: String? = null,
        query: String? = null,
        limit: Int = 60,
    ): ArtifactPage? = call {
        if (!has("artifacts")) return@call null
        val q = buildList {
            add("limit=" + limit.coerceIn(1, 200))
            add("missing=show")
            if (!kind.isNullOrBlank()) add("kind=" + Uri.encode(kind))
            if (!query.isNullOrBlank()) add("q=" + Uri.encode(query.take(200)))
            if (before != null && before > 0) add("before=$before")
        }.joinToString("&")
        parseArtifactPage(api.get(path("artifacts") + "?" + q, timeoutMs = 25_000))
    }

    suspend fun pins(): List<ArtifactPin>? = call {
        if (!has("artifact-pins")) return@call null
        parseArtifactPins(api.get(path("artifacts/pins"), timeoutMs = 20_000))
    }

    /** POST /artifacts/pins with the artifact row exactly as returned by GET /artifacts. */
    suspend fun pinArtifact(item: JsonObject, note: String? = null): ArtifactPin? = call {
        if (!has("artifact-pins")) return@call null
        val body = buildJsonObject {
            put("item", item)
            if (!note.isNullOrBlank()) put("note", note.trim().take(200))
        }
        parseArtifactPinResponse(api.post(path("artifacts/pins"), body, timeoutMs = 25_000))
    }

    suspend fun unpinArtifact(id: String): Boolean = call {
        if (!has("artifact-pins") || id.isBlank()) return@call false
        api.delete(path("artifacts/pins") + "?id=" + Uri.encode(id), timeoutMs = 20_000)?.bool("ok") == true
    } ?: false

    // ------------------------------------------------------------ Live Pages (§4)

    suspend fun pages(): List<PageSummary>? = call {
        if (!has("pages")) return@call null
        parsePages(api.get(path("pages"), timeoutMs = 20_000))
    }

    suspend fun pageMeta(id: String): PageMeta? = call {
        if (!has("pages") || id.isBlank()) return@call null
        parsePageMeta(api.get(path("pages/${Uri.encode(id)}"), timeoutMs = 20_000))
    }

    /** Raw text/html body of a Live Page (optionally a specific version `v`). */
    suspend fun pageHtml(id: String, version: Int? = null): TextResponse? = call {
        if (!has("pages") || id.isBlank()) return@call null
        val q = version?.let { "?v=$it" } ?: ""
        api.getText(path("pages/${Uri.encode(id)}/html") + q, timeoutMs = 25_000)
    }

    suspend fun deletePage(id: String): Boolean = call {
        if (!has("pages") || id.isBlank()) return@call false
        api.delete(path("pages/${Uri.encode(id)}"), timeoutMs = 20_000) != null
    } ?: false

    suspend fun pageData(id: String): JsonObject? = call {
        if (!has("pages") || id.isBlank()) return@call null
        api.get(path("pages/${Uri.encode(id)}/data"), timeoutMs = 20_000)?.get("data") as? JsonObject
    }

    suspend fun setPageData(id: String, key: String, value: JsonElement): JsonObject? = call {
        if (!has("pages") || id.isBlank() || key.isBlank()) return@call null
        val body = buildJsonObject { put("value", value) }
        api.put(path("pages/${Uri.encode(id)}/data/${Uri.encode(key)}"), body, timeoutMs = 20_000)
    }

    suspend fun removePageData(id: String, key: String): Boolean = call {
        if (!has("pages") || id.isBlank() || key.isBlank()) return@call false
        api.delete(path("pages/${Uri.encode(id)}/data/${Uri.encode(key)}"), timeoutMs = 20_000) != null
    } ?: false

    // ------------------------------------------------------------ workspace (§5.1-5.5)

    suspend fun wsList(root: String, pathInRoot: String? = null): WorkspaceListing? = call {
        if (!has("workspace-files") || root.isBlank()) return@call null
        val q = "root=" + Uri.encode(root) +
            if (!pathInRoot.isNullOrBlank()) "&path=" + Uri.encode(pathInRoot) else ""
        parseWorkspaceListing(api.get(path("workspace/list") + "?" + q, timeoutMs = 30_000))
    }

    suspend fun wsSearch(root: String, query: String, contents: Boolean = true): WorkspaceSearchResult? = call {
        if (!has("workspace-files") || root.isBlank()) return@call null
        val q = "root=" + Uri.encode(root) + "&q=" + Uri.encode(query.take(200)) +
            "&contents=" + (if (contents) "true" else "false")
        parseWorkspaceSearch(api.get(path("workspace/search") + "?" + q, timeoutMs = 45_000))
    }

    suspend fun wsRecent(root: String): WorkspaceRecent? = call {
        if (!has("workspace-files") || root.isBlank()) return@call null
        parseWorkspaceRecent(api.get(path("workspace/recent") + "?root=" + Uri.encode(root), timeoutMs = 30_000))
    }

    suspend fun wsResolve(pathQuery: String, sessionIds: List<String>): ResolveResult? = call {
        if (!has("workspace-files") || pathQuery.isBlank()) return@call null
        val q = buildList {
            add("path=" + Uri.encode(pathQuery))
            for (sid in sessionIds.filter { it.isNotBlank() }.distinct().take(16)) {
                add("session_id=" + Uri.encode(sid))
            }
        }.joinToString("&")
        parseResolve(api.get(path("workspace/resolve") + "?" + q, timeoutMs = 30_000))
    }

    /** POST /workspace/{action} (`mkdir`, `new-file`, `save`, `move`, `duplicate`, `delete`, `upload`). */
    suspend fun wsAction(action: String, body: JsonObject): JsonObject? = call {
        if (!has("workspace-files")) return@call null
        if (action == "duplicate" && !has("workspace-copy")) return@call null
        api.post(path("workspace/$action"), body, timeoutMs = 60_000)
    }

    // -------------------------------------------------------- workspace git (§5.6)

    suspend fun gitStatus(root: String): GitStatus? = call {
        if (!has("workspace-git") || root.isBlank()) return@call null
        parseGitStatus(api.get(path("workspace/git/status") + "?root=" + Uri.encode(root), timeoutMs = 100_000))
    }

    suspend fun gitDiff(root: String, pathInRepo: String, staged: Boolean = false): GitDiff? = call {
        if (!has("workspace-git") || root.isBlank()) return@call null
        val q = "root=" + Uri.encode(root) + "&path=" + Uri.encode(pathInRepo) +
            "&staged=" + (if (staged) "true" else "false")
        parseGitDiff(api.get(path("workspace/git/diff") + "?" + q, timeoutMs = 100_000))
    }

    suspend fun gitLog(root: String, limit: Int = 50, pathInRepo: String? = null): GitLog? = call {
        if (!has("workspace-git") || root.isBlank()) return@call null
        val q = "root=" + Uri.encode(root) + "&limit=" + limit.coerceIn(1, 200) +
            if (!pathInRepo.isNullOrBlank()) "&path=" + Uri.encode(pathInRepo) else ""
        parseGitLog(api.get(path("workspace/git/log") + "?" + q, timeoutMs = 100_000))
    }

    suspend fun gitBranches(root: String): GitBranches? = call {
        if (!has("workspace-git") || root.isBlank()) return@call null
        parseGitBranches(api.get(path("workspace/git/branches") + "?root=" + Uri.encode(root), timeoutMs = 100_000))
    }

    /**
     * `POST /workspace/git/{action}` (`init|stage|unstage|discard|commit|switch|pull|push|fetch`).
     * [body] must include `root` plus the action's parameters (`paths`/`all`, `message`, `branch`,
     * optional `create`). [GitOp.error] is the server's `detail` verbatim (no-repo, no remote,
     * conflicts, auth, "Nothing is staged to commit", …); on success [GitOp.status] is the
     * repository status returned by the action so the view redraws from one answer.
     */
    suspend fun gitAction(action: String, body: JsonObject): GitOp = try {
        if (!has("workspace-git")) {
            GitOp(null, null, "Git isn't available on this host (workspace-git capability missing)")
        } else {
            val res = api.post(path("workspace/git/$action"), body, timeoutMs = 110_000)
            when {
                res == null -> GitOp(null, null, "The host sent an empty answer")
                res.bool("ok") == false -> GitOp(null, res, res.str("detail") ?: "Git action failed")
                else -> GitOp(parseGitStatus(res.obj("status")), res, null)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        GitOp(null, null, apiErrorDetail(e))
    } catch (e: Exception) {
        GitOp(null, null, e.message ?: "Git action failed")
    }

    // -------------------------------------------------------- review changes (§5.9)

    suspend fun reviewChanges(sessionIds: List<String>): List<ReviewChangeSet>? = call {
        if (!has("review-changes")) return@call null
        val q = sessionIds.filter { it.isNotBlank() }.distinct().take(16)
            .joinToString("&") { "session_id=" + Uri.encode(it) }
        val suffix = if (q.isEmpty()) "" else "?$q"
        parseReviewChanges(api.get(path("review-changes") + suffix, timeoutMs = 25_000))
    }

    // ------------------------------------------------------------ terminals (§5.8)

    suspend fun terminals(root: String? = null): PluginTerminalList? = call {
        if (!has("terminals")) return@call null
        val q = if (root.isNullOrBlank()) "" else "?root=" + Uri.encode(root)
        val res = api.get(path("terminals") + q, timeoutMs = 20_000) ?: return@call null
        parsePluginTerminals(res)
    }

    suspend fun createTerminal(root: String, title: String? = null, cols: Int = 80, rows: Int = 24): TerminalRow? = call {
        if (!has("terminals") || root.isBlank()) return@call null
        val body = buildJsonObject {
            put("root", root)
            if (!title.isNullOrBlank()) put("title", title.take(80))
            put("cols", cols.coerceIn(2, 500))
            put("rows", rows.coerceIn(2, 200))
        }
        parseTerminalResponse(api.post(path("terminals"), body, timeoutMs = 20_000))
    }

    suspend fun renameTerminal(id: String, title: String): TerminalRow? = call {
        if (!has("terminals") || id.isBlank()) return@call null
        val body = buildJsonObject {
            put("id", id)
            put("title", title.take(80))
        }
        parseTerminalResponse(api.post(path("terminals/rename"), body, timeoutMs = 20_000))
    }

    suspend fun deleteTerminal(id: String): Boolean = call {
        if (!has("terminals") || id.isBlank()) return@call false
        api.delete(path("terminals") + "?id=" + Uri.encode(id), timeoutMs = 20_000) != null
    } ?: false

    suspend fun terminalSettings(): TerminalSettings? = call {
        if (!has("terminals")) return@call null
        parseTerminalSettings(api.get(path("terminals/settings"), timeoutMs = 15_000))
    }

    suspend fun setTerminalSettings(enabled: Boolean): Boolean? = call {
        if (!has("terminals")) return@call null
        val body = buildJsonObject { put("enabled", enabled) }
        api.post(path("terminals/settings"), body, timeoutMs = 20_000)?.bool("enabled")
    }

    private companion object {
        const val BASE = "/api/plugins/conduit_push"
    }
}
