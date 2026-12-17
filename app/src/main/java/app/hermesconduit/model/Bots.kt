package app.hermesconduit.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.text.Normalizer
import java.util.Locale

/**
 * Bot Mode models (docs/CONTRACT_BOTS.md).
 *
 * A bot is a Hermes profile row from `profiles.list`; its forever chat is the profile's one
 * session titled exactly "Bot Chat" (wire constant [BOT_CHAT_TITLE]). Everything here is parsed
 * defensively and derives the client-side labels/order the contract describes.
 */

const val BOT_CHAT_TITLE = "Bot Chat"

private fun JsonObject.botStrList(key: String): List<String> =
    arr(key)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()

/** The roster's `canonical_session` row (resolved server-side by exact title). */
data class BotCanonicalSession(
    val id: String,
    val resolvedId: String?,
    val lastActive: Double?,
    val preview: String?,
)

data class BotProfile(
    val name: String,
    val botTitle: String? = null,
    val displayName: String = "",
    val description: String = "",
    val model: String = "",
    val provider: String = "",
    val hasAvatar: Boolean = false,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val color: String? = null,
    val sectionId: String = "",
    val sectionName: String = "",
    val face: Int? = null,
    val canonicalSession: BotCanonicalSession? = null,
    val lastActive: Double? = null,
    val isDefault: Boolean = false,
    val uiMeta: JsonObject? = null,
    val metaRevision: Int? = null,
    val previousNames: List<String> = emptyList(),
) {
    /** BotModeModels.swift `displayLabel`: title, else display_name unless it's the id, else id capitalized. */
    val displayLabel: String
        get() {
            val title = botTitle?.trim()?.takeIf { it.isNotEmpty() }
            if (title != null) return title
            val dn = displayName.trim()
            if (dn.isNotEmpty() && dn != name) return dn
            return name.take(1).uppercase(Locale.getDefault()) + name.drop(1)
        }

    /** `ui_meta.hermes-bots.color`, else its starter face hex, else a stable hash colour. */
    val shownColor: String
        get() {
            val kept = color?.trim()?.takeIf { it.isNotEmpty() }
            if (kept != null) return kept
            val f = face
            if (f != null) return STARTER_FACE_HEX[Math.floorMod(f, STARTER_FACE_HEX.size)]
            return STARTER_FACE_HEX[Math.floorMod(name.hashCode(), STARTER_FACE_HEX.size)]
        }

    /** Category tag: needs a non-empty sectionId and non-empty trimmed sectionName (≤ 40 chars). */
    val categoryName: String?
        get() {
            if (sectionId.trim().isEmpty()) return null
            val n = sectionName.trim().take(40)
            return n.ifEmpty { null }
        }

    /** Roster order: pinned first, then last activity descending, then name. */
    val sortActivity: Double get() = canonicalSession?.lastActive ?: lastActive ?: 0.0

    /** Deletable: never the gateway's primary profile. */
    val isDeletable: Boolean get() = !isDefault && name != "default"

    /** Roster's confirmed canonical chat id, if any (non-empty). */
    val canonicalSessionId: String?
        get() = canonicalSession?.id?.trim()?.takeIf { it.isNotEmpty() }

    /** Cleaned last-message subtitle fallback (preview → description). */
    val idleSubtitle: String
        get() {
            val p = canonicalSession?.preview?.trim()
            if (!p.isNullOrEmpty()) return p.replace(Regex("\\s+"), " ").take(120)
            val d = description.trim()
            if (d.isNotEmpty()) return d
            return BOT_CHAT_TITLE
        }
}

val STARTER_FACE_HEX = listOf(
    "#5b8def", "#e07a5f", "#3d9970", "#c77dff", "#e6a23c", "#2ec4b6", "#ef476f", "#7c8db5",
)

/** Parse one `profiles.list` row; null when `name` is blank/missing. */
fun parseBotProfile(o: JsonObject): BotProfile? {
    val name = (o.str("name") ?: "").trim()
    if (name.isEmpty()) return null
    val uiMeta = o.obj("ui_meta")
    val meta = uiMeta?.obj("hermes-bots")
    val rev = o.obj("ui_meta_revisions")?.int("hermes-bots")
    val canonical = o.obj("canonical_session")?.let { c ->
        val id = (c.str("id") ?: "").trim()
        if (id.isEmpty()) null else BotCanonicalSession(
            id = id,
            resolvedId = c.str("resolved_id")?.trim()?.takeIf { it.isNotEmpty() },
            lastActive = c.num("last_active"),
            preview = c.str("preview"),
        )
    }
    val lastActive = o.obj("last_session")?.num("last_active")
    return BotProfile(
        name = name,
        botTitle = meta?.str("title"),
        displayName = o.str("display_name") ?: "",
        description = o.str("description") ?: "",
        model = o.str("model") ?: "",
        provider = o.str("provider") ?: "",
        hasAvatar = o.bool("has_avatar") ?: false,
        isPinned = meta?.bool("pinned") ?: false,
        isHidden = meta?.bool("hidden") ?: false,
        color = meta?.str("color"),
        sectionId = meta?.str("sectionId") ?: "",
        sectionName = meta?.str("sectionName") ?: "",
        face = meta?.int("face"),
        canonicalSession = canonical,
        lastActive = lastActive,
        isDefault = o.bool("is_default") ?: false,
        uiMeta = uiMeta,
        metaRevision = rev,
        previousNames = o.botStrList("previous_names"),
    )
}

/** `profiles.list` result → roster. Null when `profiles` is not an array (decode failure, not "no bots"). */
fun parseBotRoster(result: JsonObject): List<BotProfile>? {
    val arr = result["profiles"] as? JsonArray ?: return null
    return arr.mapNotNull { (it as? JsonObject)?.let(::parseBotProfile) }
        .sortedWith(compareBy<BotProfile> { if (it.isPinned) 0 else 1 }.thenByDescending { it.sortActivity }.thenBy { it.name })
}

// ------------------------------------------------------------- canonical Bot Chat lookup

data class BotChatLookupRow(
    val id: String,
    val resolvedId: String? = null,
    val title: String? = null,
    val rootTitle: String? = null,
) {
    /** Root title wins when present; else plain title. */
    fun isCanonicalTitle(): Boolean {
        val root = rootTitle?.trim() ?: ""
        if (root.isNotEmpty()) return root == BOT_CHAT_TITLE
        return (title?.trim() ?: "") == BOT_CHAT_TITLE
    }

    val resumeTargetId: String
        get() = resolvedId?.trim()?.takeIf { it.isNotEmpty() } ?: id
}

/**
 * FAIL-CLOSED decode of `session.list {profile, title, limit, include_hidden}`: any row without a
 * non-empty `id` makes the whole answer untrusted (null = lookup failed), never "no chat".
 */
fun parseBotChatLookup(result: JsonObject): List<BotChatLookupRow>? {
    val arr = result["sessions"] as? JsonArray ?: return null
    val out = ArrayList<BotChatLookupRow>(arr.size)
    for (el in arr) {
        val o = el as? JsonObject ?: return null
        val id = (o.str("id") ?: "").trim()
        if (id.isEmpty()) return null
        out.add(
            BotChatLookupRow(
                id = id,
                resolvedId = o.str("resolved_id")?.trim()?.takeIf { it.isNotEmpty() },
                title = o.str("title"),
                rootTitle = o.str("root_title"),
            )
        )
    }
    return out
}

sealed class BotChatResolution {
    data class OpenExisting(val registryId: String, val resumeId: String) : BotChatResolution()
    object Create : BotChatResolution()
    object UnconfirmedAbsence : BotChatResolution()
}

/** BotChatResolver.resolve — the contract's decision table (§3.2). */
fun resolveBotChat(rows: List<BotChatLookupRow>, rosterCanonicalId: String?): BotChatResolution {
    val canonical = rows.filter { it.isCanonicalTitle() }
    if (canonical.isNotEmpty()) {
        val confirmed = rosterCanonicalId?.trim()?.takeIf { it.isNotEmpty() }
        if (confirmed != null) {
            canonical.firstOrNull { it.id == confirmed || it.resolvedId == confirmed }?.let { row ->
                return BotChatResolution.OpenExisting(row.id, row.resumeTargetId)
            }
        }
        val match = canonical.first()
        return BotChatResolution.OpenExisting(match.id, match.resumeTargetId)
    }
    val confirmed = rosterCanonicalId?.trim()?.takeIf { it.isNotEmpty() }
    if (confirmed != null) return BotChatResolution.UnconfirmedAbsence
    return BotChatResolution.Create
}

/** BotChatTitleCollision: RPC error code 4022 or a message containing "already in use". */
fun isBotChatTitleCollision(error: Throwable): Boolean {
    val msg = (error.message ?: "").lowercase(Locale.US)
    if (msg.contains("\"code\":4022") || msg.contains("\"code\": 4022")) return true
    return msg.contains("already in use")
}

/** RPC shape refusal when the authority rejects a create shape (mirror of iOS `refusesShape`). */
fun isShapeRefusal(error: Throwable): Boolean {
    val msg = (error.message ?: "").lowercase(Locale.US)
    return msg.contains("invalid_params") || msg.contains("4001") || msg.contains("unexpected") ||
        msg.contains("unknown") || msg.contains("extra")
}

/** True when a `profiles.list` RPC error means the gateway has no Bot Mode (missing method). */
fun isMissingMethodError(message: String?): Boolean {
    val m = (message ?: "").lowercase(Locale.US)
    return m.contains("\"code\":-32601") || m.contains("-32601") || m.contains("method not found") ||
        m.contains("unknown method")
}

// ------------------------------------------------------------------ roster profile slug

object BotSlug {
    const val MAX_LENGTH = 64

    private fun isLetterOrDigit(cp: Int): Boolean {
        val t = Character.getType(cp)
        return Character.isLetterOrDigit(cp) || t == Character.LETTER_NUMBER.toInt() ||
            t == Character.OTHER_NUMBER.toInt()
    }
    private fun isSlugChar(c: Char): Boolean = c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '-'

    /** ASCII-fold, lowercase, `[a-z0-9_-]`, collapse dashes, trim, max 64 (BotProfileSlug.slug). */
    fun slug(raw: String): String {
        val src = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val folded = StringBuilder()
        var i = 0
        while (i < src.length) {
            val cp = src.codePointAt(i)
            val len = Character.charCount(cp)
            i += len
            if (!isLetterOrDigit(cp)) {
                folded.appendCodePoint(cp)
                continue
            }
            if (cp < 128) {
                folded.appendCodePoint(cp)
            } else {
                folded.append("-u").append(Integer.toHexString(cp)).append("-")
            }
        }
        val slug = StringBuilder()
        var pendingDash = false
        for (ch in folded.toString().lowercase(Locale.US)) {
            if (isSlugChar(ch)) {
                if (pendingDash && slug.isNotEmpty()) slug.append('-')
                pendingDash = false
                slug.append(ch)
            } else pendingDash = true
        }
        var s = slug.toString().replace(Regex("-+"), "-").trim('-')
        if (s.length > MAX_LENGTH) {
            val cut = s.substring(0, MAX_LENGTH)
            s = if (s[MAX_LENGTH] == '-') cut.trim('-') else {
                val boundary = cut.lastIndexOf('-')
                if (boundary > 0) cut.substring(0, boundary).trim('-') else cut
            }
        }
        return s
    }

    /** `hermes_cli.profiles` id rule: `^[a-z0-9][a-z0-9_-]{0,63}$`. */
    fun isValid(slug: String): Boolean =
        slug.isNotEmpty() && slug.length <= MAX_LENGTH && (slug[0] in 'a'..'z' || slug[0] in '0'..'9') &&
            slug.all(::isSlugChar)
}

// --------------------------------------------------------------- workstreams (§5) + waiting

data class BotWorkCounts(
    val working: Int = 0,
    val needsYou: Int = 0,
    val ready: Int = 0,
    val waiting: Int = 0,
    val questions: Int = 0,
    val background: Int = 0,
)

data class BotWorkStep(val step: String, val state: String)

data class BotWorkItem(
    val ref: String,
    val kind: String,
    val status: String = "",
    val title: String = "",
    val goal: String = "",
    val bot: String = "",
    val sessionId: String = "",
    val profile: String = "",
    val error: String = "",
    val result: String = "",
    val pinned: Boolean = false,
    val leftAlone: Boolean = false,
    val updatedAt: Double? = null,
    val closed: Boolean = false,
    val checklist: List<BotWorkStep> = emptyList(),
    val actions: List<String> = emptyList(),
    val approvalCommand: String? = null,
    val approvalDescription: String? = null,
    val approvalRequestId: String? = null,
    val approvable: Boolean = false,
    val agents: Int = 0,
    val processes: Int = 0,
)

data class BotWorkSnapshot(
    val policy: String = "off",
    val bot: String = "",
    val botChat: String = "",
    val botChatAgents: Int = 0,
    val maxRunning: Int = 0,
    val resolvedCount: Int = 0,
    val counts: BotWorkCounts = BotWorkCounts(),
    val work: List<BotWorkItem> = emptyList(),
    val workstreamSessions: List<String> = emptyList(),
) {
    val isOn: Boolean get() = policy != "off"
}

fun parseBotWorkSnapshot(o: JsonObject): BotWorkSnapshot? {
    if (!o.containsKey("work") && !o.containsKey("policy")) return null
    val counts = o.obj("counts")
    val items = o.arr("work")?.mapNotNull { el ->
        val w = el as? JsonObject ?: return@mapNotNull null
        val ref = (w.str("ref") ?: "").trim()
        val kind = (w.str("kind") ?: "").trim()
        if (ref.isEmpty() || (kind != "workstream" && kind != "ask_out" && kind != "ask_in")) return@mapNotNull null
        val approval = w.obj("approval")
        BotWorkItem(
            ref = ref,
            kind = kind,
            status = w.str("status") ?: "",
            title = w.str("title") ?: "",
            goal = w.str("goal") ?: "",
            bot = w.str("bot") ?: "",
            sessionId = w.str("session_id") ?: "",
            profile = w.str("profile") ?: "",
            error = w.str("error") ?: "",
            result = w.str("result") ?: "",
            pinned = w.bool("pinned") ?: false,
            leftAlone = w.bool("left_alone") ?: false,
            updatedAt = w.num("updated_at"),
            closed = w.bool("closed") ?: false,
            checklist = w.arr("checklist")?.mapNotNull { s ->
                val so = s as? JsonObject ?: return@mapNotNull null
                BotWorkStep(so.str("step") ?: "", so.str("state") ?: "todo")
            } ?: emptyList(),
            actions = w.arr("actions")?.mapNotNull { a ->
                when (a) {
                    is JsonPrimitive -> if (a.isString) a.content else null
                    is JsonObject -> a.str("action") ?: a.str("id")
                    else -> null
                }
            } ?: emptyList(),
            approvalCommand = approval?.str("command"),
            approvalDescription = approval?.str("description"),
            approvalRequestId = approval?.str("request_id"),
            approvable = approval?.bool("approvable") ?: false,
            agents = w.int("agents") ?: 0,
            processes = w.int("processes") ?: 0,
        )
    } ?: emptyList()
    return BotWorkSnapshot(
        policy = o.str("policy") ?: "off",
        bot = o.str("bot") ?: "",
        botChat = o.str("bot_chat") ?: "",
        botChatAgents = o.int("bot_chat_agents") ?: 0,
        maxRunning = o.int("max_running") ?: 0,
        resolvedCount = o.int("resolved_count") ?: 0,
        counts = BotWorkCounts(
            working = counts?.int("working") ?: 0,
            needsYou = counts?.int("needs_you") ?: 0,
            ready = counts?.int("ready") ?: 0,
            waiting = counts?.int("waiting") ?: 0,
            questions = counts?.int("questions") ?: 0,
            background = counts?.int("background") ?: 0,
        ),
        work = items,
        workstreamSessions = o.botStrList("workstream_sessions"),
    )
}

/** `GET /workstreams/settings` (§5.3). */
data class BotWorkSettings(
    val policy: String = "off",
    val policies: List<String> = listOf("off", "strict", "lookups"),
    val maxRunning: Int = 1,
    val maxRunningLimit: Int = 6,
    val afterRestart: String = "ask",
    val workstreamApprovals: String = "chats",
    val chatApprovals: String = "manual",
    val coordination: String = "ask",
    val coordinations: List<String> = listOf("off", "ask", "auto"),
    val quickSteps: Int = 5,
    val quickStepsChoices: List<Int> = listOf(5, 10, 20),
    val unavailable: String = "",
)

fun parseBotWorkSettings(o: JsonObject?): BotWorkSettings? {
    if (o == null || !o.containsKey("policy")) return null
    fun strList(key: String, fallback: List<String>): List<String> =
        o.arr(key)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: fallback
    val intChoices = o.arr("quick_steps_choices")?.mapNotNull { (it as? JsonPrimitive)?.let { p -> p.content.toIntOrNull() } }
        ?.takeIf { it.isNotEmpty() } ?: listOf(5, 10, 20)
    return BotWorkSettings(
        policy = o.str("policy") ?: "off",
        policies = strList("policies", listOf("off", "strict", "lookups")),
        maxRunning = o.int("max_running") ?: 1,
        maxRunningLimit = o.int("max_running_limit") ?: 6,
        afterRestart = o.str("after_restart") ?: "ask",
        workstreamApprovals = o.str("workstream_approvals") ?: "chats",
        chatApprovals = o.str("chat_approvals") ?: "manual",
        coordination = o.str("coordination") ?: "ask",
        coordinations = strList("coordinations", listOf("off", "ask", "auto")),
        quickSteps = o.int("quick_steps") ?: 5,
        quickStepsChoices = intChoices,
        unavailable = o.str("unavailable") ?: "",
    )
}

/** Count of `waiting[]` rows in `GET /waiting` (a bot's needs-you count). */
fun parseWaitingCount(o: JsonObject?): Int? {
    if (o == null) return null
    val arr = o.arr("waiting") ?: return 0
    return arr.size
}

// ------------------------------------------------------------------ directory (§6)

data class BotRef(val profile: String, val name: String)

data class BotHold(
    val id: String,
    val title: String,
    val summary: String = "",
    val relation: String = "has",
    val category: String = "",
    val categoryName: String = "",
    val sensitive: Boolean = false,
    val visibilityLevel: String = "private",
    val visibilityOwn: String = "private",
    val visibilityBots: List<String> = emptyList(),
    val state: String = "",
    val flag: String? = null,
    val needsConfirmation: Boolean = false,
)

data class BotHolds(
    val botProfile: String = "",
    val botName: String = "",
    val limit: Int = 0,
    val entries: List<BotHold> = emptyList(),
    val bots: List<BotRef> = emptyList(),
)

data class BotDirectoryCategory(
    val category: String,
    val name: String = "",
    val sensitive: Boolean = false,
    val defaultLevel: String = "private",
    val level: String = "private",
    val bots: List<String> = emptyList(),
)

data class BotDirectoryPolicy(
    val categories: List<BotDirectoryCategory> = emptyList(),
    val levels: List<String> = emptyList(),
    val bots: List<BotRef> = emptyList(),
)

private fun parseBotRefs(o: JsonObject?): List<BotRef> =
    o?.arr("bots")?.mapNotNull { el ->
        val b = el as? JsonObject ?: return@mapNotNull null
        val p = b.str("profile") ?: return@mapNotNull null
        BotRef(p, b.str("name") ?: p)
    } ?: emptyList()

fun parseBotHold(e: JsonObject): BotHold? {
    val id = (e.str("id") ?: "").trim()
    val title = (e.str("title") ?: "").trim()
    if (id.isEmpty() || title.isEmpty()) return null
    val vis = e.obj("visibility")
    val rel = e.str("relation")?.takeIf { it == "has" || it == "maintains" || it == "can_get" } ?: "has"
    return BotHold(
        id = id,
        title = title,
        summary = e.str("summary") ?: "",
        relation = rel,
        category = e.str("category") ?: "",
        categoryName = e.str("category_name") ?: "",
        sensitive = e.bool("sensitive") ?: false,
        visibilityLevel = vis?.str("level") ?: "private",
        visibilityOwn = vis?.str("own") ?: "private",
        visibilityBots = vis?.botStrList("bots") ?: emptyList(),
        state = e.str("state") ?: "",
        flag = e.str("flag"),
        needsConfirmation = e.bool("needs_confirmation") ?: false,
    )
}

fun parseBotHolds(o: JsonObject): BotHolds? {
    if (o["entries"] !is JsonArray) return null
    val entries = o.arr("entries")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseBotHold) } ?: emptyList()
    val bot = o.obj("bot")
    return BotHolds(
        botProfile = bot?.str("profile") ?: "",
        botName = bot?.str("name") ?: "",
        limit = o.int("limit") ?: 0,
        entries = entries,
        bots = parseBotRefs(o),
    )
}

fun parseBotDirectoryCategory(c: JsonObject): BotDirectoryCategory? {
    val id = (c.str("category") ?: "").trim()
    if (id.isEmpty()) return null
    val lvl = c.str("level")?.takeIf { it == "private" || it == "selected" || it == "my_bots" } ?: "private"
    val def = c.str("default")?.takeIf { it == "private" || it == "selected" || it == "my_bots" } ?: "private"
    return BotDirectoryCategory(
        category = id,
        name = c.str("name") ?: id,
        sensitive = c.bool("sensitive") ?: false,
        defaultLevel = def,
        level = lvl,
        bots = c.botStrList("bots"),
    )
}

fun parseBotPolicy(o: JsonObject): BotDirectoryPolicy? {
    val arr = o.arr("categories") ?: return null
    val cats = arr.mapNotNull { el -> (el as? JsonObject)?.let(::parseBotDirectoryCategory) }
    return BotDirectoryPolicy(
        categories = cats,
        levels = o.botStrList("levels"),
        bots = parseBotRefs(o),
    )
}

// ------------------------------------------------------- profiles.describe (§9.2) + plugin

data class BotCapabilityRow(
    val name: String,
    val description: String = "",
    val toolCount: Int? = null,
    val enabled: Boolean = true,
)

data class BotDetails(
    val name: String = "",
    val description: String = "",
    val soul: String = "",
    val modelProvider: String = "",
    val modelDefault: String = "",
    val skills: List<BotCapabilityRow> = emptyList(),
    val toolsets: List<BotCapabilityRow> = emptyList(),
    val mcpServers: List<BotCapabilityRow> = emptyList(),
)

private fun parseCapRows(arr: JsonArray?, defaultEnabled: Boolean): List<BotCapabilityRow> =
    arr?.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val n = (o.str("name") ?: "").trim()
        if (n.isEmpty()) return@mapNotNull null
        BotCapabilityRow(
            name = n,
            description = o.str("description") ?: o.str("label") ?: "",
            toolCount = o.int("tool_count"),
            enabled = o.bool("enabled") ?: defaultEnabled,
        )
    } ?: emptyList()

fun parseBotDetails(o: JsonObject): BotDetails {
    val model = o.obj("model")
    return BotDetails(
        name = o.str("name") ?: "",
        description = o.str("description") ?: "",
        soul = o.str("soul") ?: "",
        modelProvider = model?.str("provider") ?: "",
        modelDefault = model?.str("default") ?: "",
        skills = parseCapRows(o.arr("skills"), true).sortedBy { it.name },
        toolsets = parseCapRows(o.arr("toolsets"), true),
        // MCP entries without `enabled` count as on (contract §9.2).
        mcpServers = parseCapRows(o.arr("mcp_servers"), true),
    )
}

/** `GET /profiles/plugin?name=<bot>` state. */
data class BotPluginState(
    val profile: String = "",
    val on: Boolean = false,
    val allowed: Boolean = false,
    val linked: Boolean = false,
    val canTurnOn: Boolean = false,
)

fun parseBotPluginState(o: JsonObject?): BotPluginState? {
    if (o == null) return null
    if (!o.containsKey("on") && !o.containsKey("can_turn_on")) return null
    return BotPluginState(
        profile = o.str("profile") ?: "",
        on = o.bool("on") ?: false,
        allowed = o.bool("allowed") ?: false,
        linked = o.bool("linked") ?: false,
        canTurnOn = o.bool("can_turn_on") ?: false,
    )
}

// ------------------------------------------------------------------ Bots Home status (§7)

data class BotStatus(
    val working: Int = 0,
    val needsYou: Int = 0,
    val agents: Int = 0,
    val waiting: Int = 0,
    val helpingBot: String = "",
    val waitingOnBot: String = "",
    /** Non-null when the bot has a running chat: "Replying" (+ its live step label when known). */
    val replying: String? = null,
    val loaded: Boolean = false,
)

/** BotPortraitStatus.of priority (first match wins): needs you → helping → working → agents → replying → waiting on → idle. */
fun botStatusLine(status: BotStatus?): String {
    if (status == null || !status.loaded) return ""
    val n = status.needsYou + status.waiting
    if (n > 0) return "$n needs you"
    if (status.helpingBot.isNotBlank()) return "Helping ${status.helpingBot}"
    if (status.working > 0) return "${status.working} working"
    if (status.agents > 0) return "${status.agents} agents running"
    if (!status.replying.isNullOrBlank()) return status.replying
    if (status.waitingOnBot.isNotBlank()) return "Waiting on ${status.waitingOnBot}"
    return ""
}

/** Label for a bot's running chat from `GET /live-steps?profile=` — newest step wins (§7). */
fun botReplyingLabel(steps: Map<String, LiveStep>?): String? {
    if (steps.isNullOrEmpty()) return null
    val newest = steps.values.maxByOrNull { it.since ?: 0.0 } ?: return null
    val detail = when (newest.phase) {
        "thinking" -> "thinking"
        "tool" -> newest.tool?.takeIf { it.isNotBlank() } ?: "running a tool"
        "approval" -> "waiting for approval"
        "input" -> "waiting for you"
        else -> newest.phase.ifBlank { "working" }
    }
    return "Replying · " + detail
}

/** Compose a bot's Bots Home status from its /workstreams snapshot + /waiting count. */
fun botStatusFrom(work: BotWorkSnapshot?, waitingCount: Int, replying: String? = null): BotStatus {
    val w = work?.takeIf { it.isOn }
    val helping = w?.work?.firstOrNull { it.kind == "ask_in" && (it.status == "starting" || it.status == "running") && it.bot.isNotBlank() }?.bot ?: ""
    val waitingOn = w?.work?.firstOrNull { it.kind == "ask_out" && it.status == "waiting" && it.bot.isNotBlank() }?.bot ?: ""
    return BotStatus(
        working = w?.counts?.working ?: 0,
        // needsYou from work only when policy != off (same as snapshot.isOn).
        needsYou = if (w != null) w.counts.needsYou + w.counts.questions else 0,
        agents = work?.botChatAgents ?: 0,
        waiting = waitingCount,
        helpingBot = helping,
        waitingOnBot = waitingOn,
        replying = replying,
        loaded = true,
    )
}
