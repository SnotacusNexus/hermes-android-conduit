package app.hermesconduit.model

import kotlinx.serialization.json.JsonObject

/**
 * Models for the conduit_push rich-surface routes (docs/CONTRACT_CARDS.md §3 Artifacts,
 * §4 Live Pages, §5 Workspace / git / review-changes / terminals). Every field is parsed
 * defensively: unknown keys ignored, missing/null fields stay null, malformed rows dropped.
 */

// ------------------------------------------------------------------ artifacts (§3)

/** One row of `GET /artifacts` (and the `item` body of `POST /artifacts/pins`). */
data class ArtifactItem(
    val kind: String,
    val source: String,
    val sessionId: String,
    val sessionTitle: String,
    val messageId: Long?,
    val timestamp: Double?,
    val path: String?,
    val name: String,
    val exists: Boolean?,
    val size: Long?,
    val url: String?,
    val host: String?,
    val raw: JsonObject,
) {
    val idKey: String get() = path ?: url ?: "${sessionId}#${messageId ?: 0}#$name"
    val isLink: Boolean get() = !url.isNullOrBlank()
}

fun parseArtifactItem(o: JsonObject): ArtifactItem? {
    val kind = o.str("kind") ?: return null
    val path = o.str("path")
    val url = o.str("url")
    if (path == null && url == null) return null
    val name = o.str("name") ?: path?.substringAfterLast('/') ?: url ?: ""
    return ArtifactItem(
        kind = kind,
        source = o.str("source") ?: "",
        sessionId = o.str("session_id") ?: "",
        sessionTitle = o.str("session_title") ?: "",
        messageId = o.num("message_id")?.toLong(),
        timestamp = o.num("timestamp"),
        path = path,
        name = name,
        exists = o.bool("exists"),
        size = o.num("size")?.toLong(),
        url = url,
        host = o.str("host"),
        raw = o,
    )
}

data class ArtifactPage(val items: List<ArtifactItem>, val nextBefore: Long?)

fun parseArtifactPage(o: JsonObject?): ArtifactPage? {
    o ?: return null
    val items = o.arr("items")?.mapNotNull { (it as? JsonObject)?.let(::parseArtifactItem) } ?: emptyList()
    return ArtifactPage(items, o.num("next_before")?.toLong())
}

/** One row of `GET /artifacts/pins` (also the `pin` of `POST /artifacts/pins`). */
data class ArtifactPin(
    val kind: String,
    val source: String,
    val name: String,
    val sessionId: String,
    val sessionTitle: String,
    val messageId: Long?,
    val timestamp: Double?,
    val path: String?,
    val url: String?,
    val host: String?,
    val note: String?,
    val pinnedAt: Double?,
    val exists: Boolean?,
    val size: Long?,
    val keptPath: String?,
    val keptSize: Long?,
    val notKept: String?,
    val raw: JsonObject,
) {
    val idKey: String get() = path ?: url ?: name
    val isLink: Boolean get() = !url.isNullOrBlank()
}

fun parseArtifactPin(o: JsonObject): ArtifactPin? {
    val path = o.str("path")
    val url = o.str("url")
    if (path == null && url == null) return null
    val name = o.str("name") ?: path?.substringAfterLast('/') ?: url ?: return null
    return ArtifactPin(
        kind = o.str("kind") ?: "file",
        source = o.str("source") ?: "",
        name = name,
        sessionId = o.str("session_id") ?: "",
        sessionTitle = o.str("session_title") ?: "",
        messageId = o.num("message_id")?.toLong(),
        timestamp = o.num("timestamp"),
        path = path,
        url = url,
        host = o.str("host"),
        note = o.str("note"),
        pinnedAt = o.num("pinned_at"),
        exists = o.bool("exists"),
        size = o.num("size")?.toLong(),
        keptPath = o.str("kept_path"),
        keptSize = o.num("kept_size")?.toLong(),
        notKept = o.str("not_kept"),
        raw = o,
    )
}

fun parseArtifactPins(o: JsonObject?): List<ArtifactPin> =
    o?.arr("pins")?.mapNotNull { (it as? JsonObject)?.let(::parseArtifactPin) } ?: emptyList()

fun parseArtifactPinResponse(o: JsonObject?): ArtifactPin? = o?.obj("pin")?.let(::parseArtifactPin)

// ---------------------------------------------------------------- Live Pages (§4)

/** The host's limit on one page-data value (page_store.MAX_DATA_BYTES). */
const val PAGE_DATA_MAX_VALUE_BYTES = 256 * 1024

private val PAGE_DATA_KEY = Regex("""^(?!\.{1,2}$)[A-Za-z0-9._-]{1,128}$""")

/** The keys the host keeps a page's data under (`[A-Za-z0-9._-]{1,128}`, not `.`/`..`). */
fun isPageDataKey(key: String): Boolean = PAGE_DATA_KEY.matches(key)

data class PageSummary(
    val id: String,
    val title: String,
    val description: String?,
    val createdAt: Double?,
    val updatedAt: Double?,
    val current: Int?,
    val versionCount: Int,
)

fun parsePageSummary(o: JsonObject): PageSummary? {
    val id = o.str("id") ?: return null
    return PageSummary(
        id = id,
        title = o.str("title") ?: id,
        description = o.str("description"),
        createdAt = o.num("created_at"),
        updatedAt = o.num("updated_at"),
        current = o.int("current"),
        versionCount = o.int("version_count") ?: 0,
    )
}

fun parsePages(o: JsonObject?): List<PageSummary> =
    o?.arr("pages")?.mapNotNull { (it as? JsonObject)?.let(::parsePageSummary) } ?: emptyList()

data class PageVersion(
    val n: Int,
    val createdAt: Double?,
    val size: Long?,
    val sessionId: String?,
    val note: String?,
)

data class PageMeta(
    val id: String,
    val title: String,
    val description: String?,
    val createdAt: Double?,
    val updatedAt: Double?,
    val current: Int?,
    val versions: List<PageVersion>,
)

fun parsePageMeta(o: JsonObject?): PageMeta? {
    val p = o?.obj("page") ?: return null
    val id = p.str("id") ?: return null
    val versions = p.arr("versions")?.mapNotNull { el ->
        val v = el as? JsonObject ?: return@mapNotNull null
        val n = v.int("n") ?: return@mapNotNull null
        PageVersion(
            n = n,
            createdAt = v.num("created_at"),
            size = v.num("size")?.toLong(),
            sessionId = v.str("session_id"),
            note = v.str("note"),
        )
    } ?: emptyList()
    return PageMeta(
        id = id,
        title = p.str("title") ?: id,
        description = p.str("description"),
        createdAt = p.num("created_at"),
        updatedAt = p.num("updated_at"),
        current = p.int("current"),
        versions = versions,
    )
}

/** `::page{id="…" [v="…"]}` directive in a reply (quoted or bare attributes). */
data class PageDirective(val id: String, val v: Int?)

private val PAGE_DIRECTIVE = Regex("::page\\{([^}]*)\\}")
private val DIRECTIVE_ATTR = Regex("([A-Za-z0-9_-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s}]+))")
private val CODE_FENCE = Regex("(?s)```.*?```")

/** Remove `::page{…}` directives from reply text, leaving fenced code blocks untouched. */
fun stripPageDirectiveText(text: String): String {
    if (!text.contains("::page{")) return text
    val sb = StringBuilder()
    var last = 0
    for (m in CODE_FENCE.findAll(text)) {
        sb.append(text.substring(last, m.range.first).replace(PAGE_DIRECTIVE, ""))
        sb.append(m.value)
        last = m.range.last + 1
    }
    sb.append(text.substring(last).replace(PAGE_DIRECTIVE, ""))
    return sb.toString()
}

fun parsePageDirective(text: String): PageDirective? {
    // Directives inside fenced code blocks are literal text, not page links.
    val m = PAGE_DIRECTIVE.find(CODE_FENCE.replace(text, "")) ?: return null
    var id: String? = null
    var v: Int? = null
    for (a in DIRECTIVE_ATTR.findAll(m.groupValues[1])) {
        val key = a.groupValues[1].lowercase()
        val value = a.groupValues.drop(2).firstOrNull { it.isNotEmpty() } ?: continue
        if (key == "id") id = value.trim()
        if (key == "v") v = value.trim().toIntOrNull()
    }
    val resolved = id?.takeIf { it.isNotBlank() } ?: return null
    return PageDirective(resolved, v)
}

// ------------------------------------------------------------------ workspace (§5)

data class WorkspaceEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long?,
    val mtime: Double?,
)

fun parseWorkspaceEntry(o: JsonObject): WorkspaceEntry? {
    val name = o.str("name") ?: return null
    val path = o.str("path") ?: return null
    return WorkspaceEntry(
        name = name,
        path = path,
        isDirectory = o.bool("isDirectory") ?: false,
        size = o.num("size")?.toLong(),
        mtime = o.num("mtime"),
    )
}

data class WorkspaceListing(
    val path: String,
    val root: String,
    val entries: List<WorkspaceEntry>,
    val truncated: Boolean,
)

fun parseWorkspaceListing(o: JsonObject?): WorkspaceListing? {
    o ?: return null
    val entries = o.arr("entries")?.mapNotNull { (it as? JsonObject)?.let(::parseWorkspaceEntry) } ?: emptyList()
    return WorkspaceListing(
        path = o.str("path") ?: "",
        root = o.str("root") ?: "",
        entries = entries,
        truncated = o.bool("truncated") ?: false,
    )
}

data class WorkspaceRecent(
    val root: String,
    val entries: List<WorkspaceEntry>,
    val truncated: Boolean,
)

fun parseWorkspaceRecent(o: JsonObject?): WorkspaceRecent? {
    o ?: return null
    val entries = o.arr("entries")?.mapNotNull { (it as? JsonObject)?.let(::parseWorkspaceEntry) } ?: emptyList()
    return WorkspaceRecent(root = o.str("root") ?: "", entries = entries, truncated = o.bool("truncated") ?: false)
}

data class WorkspaceSearchLine(
    val line: Int,
    val text: String,
    val matchStart: Int?,
    val matchLength: Int?,
)

data class WorkspaceSearchMatch(
    val path: String,
    val name: String,
    val mtime: Double?,
    val lines: List<WorkspaceSearchLine>,
)

data class WorkspaceSearchResult(
    val root: String,
    val names: List<WorkspaceEntry>,
    val matches: List<WorkspaceSearchMatch>,
    val truncated: Boolean,
)

fun parseWorkspaceSearch(o: JsonObject?): WorkspaceSearchResult? {
    o ?: return null
    val names = o.arr("names")?.mapNotNull { (it as? JsonObject)?.let(::parseWorkspaceEntry) } ?: emptyList()
    val matches = o.arr("matches")?.mapNotNull { el ->
        val m = el as? JsonObject ?: return@mapNotNull null
        val path = m.str("path") ?: return@mapNotNull null
        val lines = m.arr("lines")?.mapNotNull { le ->
            val l = le as? JsonObject ?: return@mapNotNull null
            val line = l.int("line") ?: return@mapNotNull null
            WorkspaceSearchLine(line, l.str("text") ?: "", l.int("matchStart"), l.int("matchLength"))
        } ?: emptyList()
        WorkspaceSearchMatch(path, m.str("name") ?: path.substringAfterLast('/'), m.num("mtime"), lines)
    } ?: emptyList()
    return WorkspaceSearchResult(
        root = o.str("root") ?: "",
        names = names,
        matches = matches,
        truncated = o.bool("truncated") ?: false,
    )
}

/** `GET /workspace/resolve`: `path` null means "no such file on the server". */
data class ResolveResult(val path: String?, val via: String?, val isDirectory: Boolean)

fun parseResolve(o: JsonObject?): ResolveResult? {
    o ?: return null
    return ResolveResult(path = o.str("path"), via = o.str("via"), isDirectory = o.bool("isDirectory") ?: false)
}

// ------------------------------------------------------------------- workspace git

data class GitBranchInfo(
    val head: String?,
    val oid: String?,
    val upstream: String?,
    val ahead: Int?,
    val behind: Int?,
    val detached: Boolean,
)

data class GitFile(
    val path: String,
    val from: String?,
    val staged: String?,
    val unstaged: String?,
    val secret: Boolean,
    val added: Int?,
    val removed: Int?,
    val stagedAdded: Int?,
    val stagedRemoved: Int?,
)

data class GitStatus(
    val repo: Boolean,
    val root: String?,
    val top: String?,
    val machine: String?,
    val branch: GitBranchInfo?,
    val files: List<GitFile>,
    val truncated: Boolean,
)

fun parseGitStatus(o: JsonObject?): GitStatus? {
    o ?: return null
    val files = o.arr("files")?.mapNotNull { el ->
        val f = el as? JsonObject ?: return@mapNotNull null
        val path = f.str("path") ?: return@mapNotNull null
        GitFile(
            path = path,
            from = f.str("from"),
            staged = f.str("staged"),
            unstaged = f.str("unstaged"),
            secret = f.bool("secret") ?: false,
            added = f.int("added"),
            removed = f.int("removed"),
            stagedAdded = f.int("stagedAdded"),
            stagedRemoved = f.int("stagedRemoved"),
        )
    } ?: emptyList()
    val b = o.obj("branch")
    val branch = if (b != null) GitBranchInfo(
        head = b.str("head"),
        oid = b.str("oid"),
        upstream = b.str("upstream"),
        ahead = b.int("ahead"),
        behind = b.int("behind"),
        detached = b.bool("detached") ?: false,
    ) else null
    return GitStatus(
        repo = o.bool("repo") ?: false,
        root = o.str("root"),
        top = o.str("top"),
        machine = o.str("machine"),
        branch = branch,
        files = files,
        truncated = o.bool("truncated") ?: false,
    )
}

data class GitDiff(
    val path: String?,
    val top: String?,
    val staged: Boolean,
    val diff: String,
    val binary: Boolean,
    val truncated: Boolean,
)

fun parseGitDiff(o: JsonObject?): GitDiff? {
    o ?: return null
    return GitDiff(
        path = o.str("path"),
        top = o.str("top"),
        staged = o.bool("staged") ?: false,
        diff = o.str("diff") ?: "",
        binary = o.bool("binary") ?: false,
        truncated = o.bool("truncated") ?: false,
    )
}

data class GitCommit(
    val hash: String,
    val short: String,
    val author: String,
    val time: Long?,
    val subject: String,
    val refs: List<String>,
    val files: Int?,
    val added: Int?,
    val removed: Int?,
)

data class GitLog(
    val repo: Boolean,
    val top: String?,
    val commits: List<GitCommit>,
)

fun parseGitLog(o: JsonObject?): GitLog? {
    o ?: return null
    val commits = o.arr("commits")?.mapNotNull { el ->
        val c = el as? JsonObject ?: return@mapNotNull null
        val hash = c.str("hash") ?: return@mapNotNull null
        val refs = c.arr("refs")?.mapNotNull { r ->
            (r as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        } ?: emptyList()
        GitCommit(
            hash = hash,
            short = c.str("short") ?: hash.take(7),
            author = c.str("author") ?: "",
            time = c.num("time")?.toLong(),
            subject = c.str("subject") ?: "",
            refs = refs,
            files = c.int("files"),
            added = c.int("added"),
            removed = c.int("removed"),
        )
    } ?: emptyList()
    return GitLog(repo = o.bool("repo") ?: true, top = o.str("top"), commits = commits)
}

data class GitBranch(
    val name: String,
    val upstream: String?,
    val current: Boolean,
    val time: Long?,
)

data class GitBranches(
    val top: String?,
    val local: List<GitBranch>,
    val remote: List<GitBranch>,
)

fun parseGitBranches(o: JsonObject?): GitBranches? {
    o ?: return null
    fun rows(key: String): List<GitBranch> = o.arr(key)?.mapNotNull { el ->
        val b = el as? JsonObject ?: return@mapNotNull null
        val name = b.str("name") ?: return@mapNotNull null
        GitBranch(
            name = name,
            upstream = b.str("upstream"),
            current = b.bool("current") ?: false,
            time = b.num("time")?.toLong(),
        )
    } ?: emptyList()
    return GitBranches(top = o.str("top"), local = rows("local"), remote = rows("remote"))
}

// ------------------------------------------------------------ review changes (§5.9)

data class ReviewChange(
    val id: String,
    val area: String,
    val action: String,
    val name: String?,
    val file: String?,
    val text: String?,
    val before: String?,
    val path: String?,
    val folder: String?,
)

data class ReviewChangeSet(
    val id: String,
    val at: Double?,
    val summary: String,
    val changes: List<ReviewChange>,
)

fun parseReviewChanges(o: JsonObject?): List<ReviewChangeSet> =
    o?.arr("reviews")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        val id = r.str("id") ?: return@mapNotNull null
        val changes = r.arr("changes")?.mapNotNull { ce ->
            val c = ce as? JsonObject ?: return@mapNotNull null
            ReviewChange(
                id = c.str("id") ?: "",
                area = c.str("area") ?: "",
                action = c.str("action") ?: "",
                name = c.str("name"),
                file = c.str("file"),
                text = c.str("text"),
                before = c.str("before"),
                path = c.str("path"),
                folder = c.str("folder"),
            )
        } ?: emptyList()
        ReviewChangeSet(
            id = id,
            at = r.num("at"),
            summary = r.str("summary") ?: "",
            changes = changes,
        )
    } ?: emptyList()

// ------------------------------------------------------------------- terminals (§5.8)

data class TerminalRow(
    val id: String,
    val root: String,
    val title: String,
    val created: Double?,
    val exited: Boolean,
    val exitCode: Int?,
    val watched: Boolean,
    val start: Int,
    val end: Int,
    val cols: Int,
    val rows: Int,
)

fun parseTerminalRow(o: JsonObject): TerminalRow? {
    val id = o.str("id") ?: return null
    return TerminalRow(
        id = id,
        root = o.str("root") ?: "",
        title = o.str("title") ?: "",
        created = o.num("created"),
        exited = o.bool("exited") ?: false,
        exitCode = o.int("exitCode") ?: o.int("exit_code"),
        watched = o.bool("watched") ?: false,
        start = o.int("start") ?: 0,
        end = o.int("end") ?: 0,
        cols = o.int("cols") ?: 80,
        rows = o.int("rows") ?: 24,
    )
}

fun parseTerminalResponse(o: JsonObject?): TerminalRow? = o?.obj("terminal")?.let(::parseTerminalRow)

data class PluginTerminalList(
    val available: Boolean,
    val reason: String?,
    val enabled: Boolean,
    val terminals: List<TerminalRow>,
)

fun parsePluginTerminals(o: JsonObject): PluginTerminalList {
    val list = o.arr("terminals")?.mapNotNull { (it as? JsonObject)?.let(::parseTerminalRow) } ?: emptyList()
    return PluginTerminalList(
        available = o.bool("available") ?: true,
        reason = o.str("reason"),
        enabled = o.bool("enabled") ?: false,
        terminals = list,
    )
}

data class TerminalSettings(val enabled: Boolean, val supported: Boolean)

fun parseTerminalSettings(o: JsonObject?): TerminalSettings? {
    o ?: return null
    return TerminalSettings(enabled = o.bool("enabled") ?: false, supported = o.bool("supported") ?: false)
}
