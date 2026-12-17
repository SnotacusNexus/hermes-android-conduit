package app.hermesconduit.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Models for Hermes' built-in Kanban dashboard plugin (`/api/plugins/kanban/…`) and the
 * conduit_push `/sessions/kanban-tasks` chat line (docs/CONTRACT_TASKS_FEEDS.md §2-§6).
 *
 * Parsing is defensive everywhere: only the identity fields (`id` on tasks/comments/…, `slug`
 * on boards, `name` on columns) are required; malformed rows are dropped, unknown keys ignored,
 * and fields the server may omit (board rollups on detail rows, `age`, `latest`, `next`) stay
 * nullable. Times are Unix epoch seconds.
 */

private fun JsonObject.long(key: String): Long? = num(key)?.toLong()

private fun JsonObject.strArr(key: String): List<String> =
    arr(key)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()

// ------------------------------------------------------------------ boards (§3.1)

data class KanbanBoardMeta(
    val slug: String,
    val name: String,
    val description: String?,
    val icon: String?,
    val color: String?,
    val archived: Boolean,
    val isCurrent: Boolean,
    val counts: Map<String, Int>,
    val total: Int,
    val defaultWorkspaceKind: String?,
    val projectName: String?,
)

data class KanbanBoards(
    val boards: List<KanbanBoardMeta>,
    val current: String?,
)

fun parseKanbanBoardMeta(o: JsonObject): KanbanBoardMeta? {
    val slug = o.str("slug")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val counts = LinkedHashMap<String, Int>()
    o.obj("counts")?.let { c ->
        for ((k, v) in c) {
            val n = (v as? JsonPrimitive)?.content?.toIntOrNull()
            if (n != null) counts[k] = n
        }
    }
    return KanbanBoardMeta(
        slug = slug,
        name = o.str("name")?.takeIf { it.isNotBlank() } ?: slug,
        description = o.str("description"),
        icon = o.str("icon"),
        color = o.str("color"),
        archived = o.bool("archived") ?: false,
        isCurrent = o.bool("is_current") ?: false,
        counts = counts,
        total = o.int("total") ?: counts.values.sum(),
        defaultWorkspaceKind = o.str("default_workspace_kind"),
        projectName = o.str("project_name"),
    )
}

fun parseKanbanBoards(o: JsonObject?): KanbanBoards? {
    o ?: return null
    val arr = o.arr("boards") ?: return null
    val boards = arr.mapNotNull { el -> (el as? JsonObject)?.let(::parseKanbanBoardMeta) }
    return KanbanBoards(boards = boards, current = o.str("current")?.takeIf { it.isNotBlank() })
}

// ------------------------------------------------------------------- tasks (§2, §3.2)

data class KanbanTask(
    val id: String,
    val title: String,
    val status: String,
    val body: String?,
    val assignee: String?,
    val priority: Int,
    val createdBy: String?,
    val createdAt: Long?,
    val startedAt: Long?,
    val completedAt: Long?,
    val workspaceKind: String?,
    val workspacePath: String?,
    val result: String?,
    val lastFailureError: String?,
    val consecutiveFailures: Int,
    val sessionId: String?,
    val blockKind: String?,
    val completionContract: String?,
    val latestSummary: String?,
    val currentRunId: Int?,
    val workflowTemplateId: String?,
    val currentStepKey: String?,
    val goalMode: Boolean,
    // board-only rollups (nullable: detail responses omit them, §2)
    val linkCountsParents: Int?,
    val linkCountsChildren: Int?,
    val commentCount: Int?,
    val progressDone: Int?,
    val progressTotal: Int?,
)

fun parseKanbanTask(o: JsonObject): KanbanTask? {
    val id = o.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val linkCounts = o.obj("link_counts")
    val progress = o.obj("progress")
    return KanbanTask(
        id = id,
        title = o.str("title")?.takeIf { it.isNotBlank() } ?: "Untitled task",
        status = o.str("status")?.takeIf { it.isNotBlank() } ?: "todo",
        body = o.str("body"),
        assignee = o.str("assignee")?.takeIf { it.isNotBlank() },
        priority = o.int("priority") ?: 0,
        createdBy = o.str("created_by"),
        createdAt = o.long("created_at"),
        startedAt = o.long("started_at"),
        completedAt = o.long("completed_at"),
        workspaceKind = o.str("workspace_kind"),
        workspacePath = o.str("workspace_path"),
        result = o.str("result"),
        lastFailureError = o.str("last_failure_error"),
        consecutiveFailures = o.int("consecutive_failures") ?: 0,
        sessionId = o.str("session_id"),
        blockKind = o.str("block_kind"),
        completionContract = o.str("completion_contract"),
        latestSummary = o.str("latest_summary"),
        currentRunId = o.int("current_run_id"),
        workflowTemplateId = o.str("workflow_template_id"),
        currentStepKey = o.str("current_step_key"),
        goalMode = o.bool("goal_mode") ?: false,
        linkCountsParents = linkCounts?.int("parents"),
        linkCountsChildren = linkCounts?.int("children"),
        commentCount = o.int("comment_count"),
        progressDone = progress?.int("done"),
        progressTotal = progress?.int("total"),
    )
}

data class KanbanColumn(
    val name: String,
    val tasks: List<KanbanTask>,
)

data class KanbanBoard(
    val columns: List<KanbanColumn>,
    val tenants: List<String>,
    val assignees: List<String>,
    val latestEventId: Long,
    val now: Long?,
)

fun parseKanbanBoard(o: JsonObject?): KanbanBoard? {
    o ?: return null
    val cols = o.arr("columns") ?: return null
    val columns = cols.mapNotNull { el ->
        val c = el as? JsonObject ?: return@mapNotNull null
        val name = c.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val tasks = c.arr("tasks")?.mapNotNull { t -> (t as? JsonObject)?.let(::parseKanbanTask) } ?: emptyList()
        KanbanColumn(name = name, tasks = tasks)
    }
    return KanbanBoard(
        columns = columns,
        tenants = o.strArr("tenants"),
        assignees = o.strArr("assignees"),
        latestEventId = o.long("latest_event_id") ?: 0L,
        now = o.long("now"),
    )
}

// -------------------------------------------------------------- task detail (§3.4)

data class KanbanComment(
    val id: Int,
    val taskId: String,
    val author: String,
    val body: String,
    val createdAt: Long?,
)

fun parseKanbanComment(o: JsonObject): KanbanComment? {
    val id = o.int("id") ?: return null
    return KanbanComment(
        id = id,
        taskId = o.str("task_id") ?: "",
        author = o.str("author")?.takeIf { it.isNotBlank() } ?: "dashboard",
        body = o.str("body") ?: "",
        createdAt = o.long("created_at"),
    )
}

data class KanbanEvent(
    val id: Int,
    val taskId: String,
    val kind: String,
    val createdAt: Long?,
    val runId: Int?,
)

fun parseKanbanEvent(o: JsonObject): KanbanEvent? {
    val id = o.int("id") ?: return null
    return KanbanEvent(
        id = id,
        taskId = o.str("task_id") ?: "",
        kind = o.str("kind") ?: "",
        createdAt = o.long("created_at"),
        runId = o.int("run_id"),
    )
}

data class KanbanAttachment(
    val id: Int,
    val taskId: String,
    val filename: String,
    val contentType: String?,
    val size: Long,
    val uploadedBy: String?,
    val createdAt: Long?,
)

fun parseKanbanAttachment(o: JsonObject): KanbanAttachment? {
    val id = o.int("id") ?: return null
    val name = o.str("filename")?.takeIf { it.isNotBlank() } ?: return null
    return KanbanAttachment(
        id = id,
        taskId = o.str("task_id") ?: "",
        filename = name,
        contentType = o.str("content_type"),
        size = o.long("size") ?: 0L,
        uploadedBy = o.str("uploaded_by"),
        createdAt = o.long("created_at"),
    )
}

data class KanbanRun(
    val id: Int,
    val taskId: String,
    val status: String,
    val profile: String?,
    val startedAt: Long?,
    val endedAt: Long?,
    val outcome: String?,
    val summary: String?,
    val error: String?,
)

fun parseKanbanRun(o: JsonObject): KanbanRun? {
    val id = o.int("id") ?: return null
    return KanbanRun(
        id = id,
        taskId = o.str("task_id") ?: "",
        status = o.str("status") ?: "",
        profile = o.str("profile"),
        startedAt = o.long("started_at"),
        endedAt = o.long("ended_at"),
        outcome = o.str("outcome"),
        summary = o.str("summary"),
        error = o.str("error"),
    )
}

data class KanbanLinks(
    val parents: List<String>,
    val children: List<String>,
)

data class KanbanLinkTask(
    val id: String,
    val title: String,
    val status: String,
)

data class KanbanChildResult(
    val id: String,
    val title: String,
    val status: String,
    val latestSummary: String?,
    val result: String?,
)

data class KanbanTaskDetail(
    val task: KanbanTask,
    val comments: List<KanbanComment>,
    val events: List<KanbanEvent>,
    val attachments: List<KanbanAttachment>,
    val links: KanbanLinks,
    val linkTasks: List<KanbanLinkTask>,
    val childResults: List<KanbanChildResult>,
    val runs: List<KanbanRun>,
)

fun parseKanbanTaskDetail(o: JsonObject?): KanbanTaskDetail? {
    o ?: return null
    val task = o.obj("task")?.let(::parseKanbanTask) ?: return null
    val linksObj = o.obj("links")
    val links = KanbanLinks(
        parents = linksObj?.strArr("parents") ?: emptyList(),
        children = linksObj?.strArr("children") ?: emptyList(),
    )
    return KanbanTaskDetail(
        task = task,
        comments = o.arr("comments")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseKanbanComment) } ?: emptyList(),
        events = o.arr("events")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseKanbanEvent) } ?: emptyList(),
        attachments = o.arr("attachments")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseKanbanAttachment) } ?: emptyList(),
        links = links,
        linkTasks = o.arr("link_tasks")?.mapNotNull { el ->
            val t = el as? JsonObject ?: return@mapNotNull null
            val id = t.str("id") ?: return@mapNotNull null
            KanbanLinkTask(id = id, title = t.str("title")?.takeIf { it.isNotBlank() } ?: "Untitled task", status = t.str("status") ?: "")
        } ?: emptyList(),
        childResults = o.arr("child_results")?.mapNotNull { el ->
            val t = el as? JsonObject ?: return@mapNotNull null
            val id = t.str("id") ?: return@mapNotNull null
            KanbanChildResult(
                id = id,
                title = t.str("title")?.takeIf { it.isNotBlank() } ?: "Untitled task",
                status = t.str("status") ?: "",
                latestSummary = t.str("latest_summary"),
                result = t.str("result"),
            )
        } ?: emptyList(),
        runs = o.arr("runs")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseKanbanRun) } ?: emptyList(),
    )
}

// -------------------------------------------- chat's Kanban tasks line (§6, chat_tasks.py)

/** One task a chat handed to the board. Unique key is `board + "/" + id` (same id can exist on two boards). */
data class ChatKanbanTask(
    val id: String,
    val board: String,
    val boardName: String,
    val title: String,
    val status: String,
    val assignee: String?,
    val createdAt: Double?,
    val startedAt: Double?,
    val completedAt: Double?,
    val error: String?,
) {
    val key: String get() = "$board/$id"
    val isOpen: Boolean get() = status != "done"
}

data class ChatKanbanTasks(
    val sessionId: String,
    val supported: Boolean,
    val tasks: List<ChatKanbanTask>,
)

fun parseChatKanbanTasks(o: JsonObject?): ChatKanbanTasks? {
    o ?: return null
    val tasks = o.arr("tasks")?.mapNotNull { el ->
        val t = el as? JsonObject ?: return@mapNotNull null
        val id = t.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val board = t.str("board")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        ChatKanbanTask(
            id = id,
            board = board,
            boardName = t.str("board_name")?.takeIf { it.isNotBlank() } ?: board,
            title = t.str("title") ?: "",
            status = t.str("status")?.takeIf { it.isNotBlank() } ?: "todo",
            assignee = t.str("assignee")?.takeIf { it.isNotBlank() },
            createdAt = t.num("created_at"),
            startedAt = t.num("started_at"),
            completedAt = t.num("completed_at"),
            error = t.str("error"),
        )
    } ?: emptyList()
    return ChatKanbanTasks(
        sessionId = o.str("session_id") ?: "",
        supported = o.bool("supported") ?: false,
        tasks = tasks,
    )
}

// --------------------------------------- advanced actions (§3.3, §3.5, §4.6, §5)

/** `GET /assignees` row (objects, unlike the board snapshot's plain string list). */
data class KanbanAssignee(
    val name: String,
    val onDisk: Boolean,
    val counts: Map<String, Int>,
)

fun parseKanbanAssignees(o: JsonObject?): List<KanbanAssignee> {
    o ?: return emptyList()
    return o.arr("assignees")?.mapNotNull { el ->
        val a = el as? JsonObject ?: return@mapNotNull null
        val name = a.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val counts = LinkedHashMap<String, Int>()
        a.obj("counts")?.let { c ->
            for ((k, v) in c) {
                val n = (v as? JsonPrimitive)?.content?.toIntOrNull()
                if (n != null) counts[k] = n
            }
        }
        KanbanAssignee(name = name, onDisk = a.bool("on_disk") ?: false, counts = counts)
    } ?: emptyList()
}

/** `GET /tasks/{id}/log` — worker stdout/stderr log (host path + tail content). */
data class KanbanWorkerLog(
    val taskId: String,
    val path: String?,
    val exists: Boolean,
    val sizeBytes: Long,
    val content: String,
    val truncated: Boolean,
)

fun parseKanbanWorkerLog(o: JsonObject?): KanbanWorkerLog? {
    o ?: return null
    return KanbanWorkerLog(
        taskId = o.str("task_id") ?: "",
        path = o.str("path")?.takeIf { it.isNotBlank() },
        exists = o.bool("exists") ?: false,
        sizeBytes = o.num("size_bytes")?.toLong() ?: 0L,
        content = o.str("content") ?: "",
        truncated = o.bool("truncated") ?: false,
    )
}

/** `POST /tasks/{id}/estimate` (or `/estimate`) — rough token/complexity read, HTTP 200 even on `ok:false`. */
data class KanbanEstimate(
    val ok: Boolean,
    val estTokens: Int?,
    val complexity: String?,
    val rationale: String?,
    val model: String?,
    val reason: String?,
)

fun parseKanbanEstimate(o: JsonObject?): KanbanEstimate? {
    o ?: return null
    return KanbanEstimate(
        ok = o.bool("ok") ?: false,
        estTokens = o.int("est_tokens"),
        complexity = o.str("complexity")?.takeIf { it.isNotBlank() && it != "null" },
        rationale = o.str("rationale")?.takeIf { it.isNotBlank() },
        model = o.str("model")?.takeIf { it.isNotBlank() },
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
    )
}

/** `POST /tasks/{id}/specify` — HTTP 200 even when the specifier declines (`ok:false` + `reason`). */
data class KanbanActionResult(
    val ok: Boolean,
    val reason: String?,
    val newTitle: String?,
    val fanout: Boolean = false,
    val childIds: List<String> = emptyList(),
)

fun parseKanbanActionResult(o: JsonObject?): KanbanActionResult? {
    o ?: return null
    return KanbanActionResult(
        ok = o.bool("ok") ?: false,
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
        newTitle = o.str("new_title")?.takeIf { it.isNotBlank() },
        fanout = o.bool("fanout") ?: false,
        childIds = o.arr("child_ids")?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList(),
    )
}

/** One row of a `/api/plugins/kanban/events` WS frame (docs/CONTRACT_TASKS_FEEDS.md §5). */
data class KanbanLiveEvent(
    val id: Long,
    val taskId: String?,
    val runId: Int?,
    val kind: String?,
    val createdAt: Long?,
)

/** `{"events":[...],"cursor":int}` — any event is an invalidation; REST stays authoritative. */
data class KanbanEventFrame(
    val events: List<KanbanLiveEvent>,
    val cursor: Long?,
)

fun parseKanbanEventFrame(o: JsonObject?): KanbanEventFrame? {
    o ?: return null
    val events = o.arr("events")?.mapNotNull { el ->
        val e = el as? JsonObject ?: return@mapNotNull null
        val id = e.num("id")?.toLong() ?: return@mapNotNull null
        KanbanLiveEvent(
            id = id,
            taskId = e.str("task_id")?.takeIf { it.isNotBlank() },
            runId = e.int("run_id"),
            kind = e.str("kind")?.takeIf { it.isNotBlank() },
            createdAt = e.num("created_at")?.toLong(),
        )
    } ?: emptyList()
    return KanbanEventFrame(events = events, cursor = o.num("cursor")?.toLong())
}

/** Lane labels/icons from iOS `KanbanStatusPresentation` (used before/without `/workflow`). */
val KANBAN_STATUS_ORDER = listOf("triage", "todo", "scheduled", "ready", "running", "blocked", "review", "done")

fun kanbanStatusLabel(status: String): String = when (status) {
    "triage" -> "Triage"
    "todo" -> "Todo"
    "scheduled" -> "Scheduled"
    "ready" -> "Ready"
    "running" -> "Running"
    "blocked" -> "Blocked"
    "review" -> "Review"
    "done" -> "Done"
    "archived" -> "Archived"
    else -> status.replaceFirstChar { it.uppercase() }
}
