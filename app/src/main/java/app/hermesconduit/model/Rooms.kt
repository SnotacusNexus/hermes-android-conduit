package app.hermesconduit.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Group Chats / Rooms models (docs/CONTRACT_ROOMS.md).
 *
 * Two planes: gateway JSON-RPC `groups.*` (rooms this Hermes hosts) and conduit_push REST
 * (`/rooms/copies`, `/rooms/invites`, `/rooms/drafts`, `/rooms/approvals`, `/rooms/people`,
 * `/rooms/choices`, `/rooms/leave`). Every parser is defensive: unknown fields are ignored,
 * required keys are checked, malformed rows are dropped instead of throwing.
 */

// ---------------------------------------------------------------- capabilities

data class GroupCapabilities(
    val protocolVersion: Int = 2,
    val driver: Boolean = false,
    val persistentProcess: Boolean? = null,
    val authorityGatewayId: String = "",
    val roomLinkEnabled: Boolean? = null,
    val roomLinkReason: String? = null,
    val features: List<String> = emptyList(),
    val methods: Set<String> = emptySet(),
    val maxLogLimit: Int = 500,
    val seatableProfiles: List<String>? = null,
) {
    fun has(method: String): Boolean = method in methods

    /** iOS `GroupCapabilities.foundationSupported` — gates the whole Group Chats surface. */
    val foundationSupported: Boolean
        get() = listOf(
            "groups.list", "groups.create", "groups.state",
            "groups.send", "groups.log", "groups.disband",
        ).all { it in methods }
}

fun parseGroupCapabilities(o: JsonObject?): GroupCapabilities? {
    o ?: return null
    val methods = o.arr("methods")?.mapNotNull { el ->
        (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    } ?: return null
    // Empty methods list is never "no rooms" — treat it as a protocol failure.
    if (methods.isEmpty()) return null
    val link = o.obj("room_link")
    val features = o.arr("features")?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
    val seatable = o.arr("seatable_profiles")?.mapNotNull { (it as? JsonPrimitive)?.content }
    return GroupCapabilities(
        protocolVersion = o.int("protocol_version") ?: 2,
        driver = o.bool("driver") ?: false,
        persistentProcess = o.bool("persistent_process"),
        authorityGatewayId = o.str("authority_gateway_id") ?: "",
        roomLinkEnabled = link?.bool("enabled"),
        roomLinkReason = link?.str("reason"),
        features = features,
        methods = methods.toSet(),
        maxLogLimit = (o.int("max_log_limit") ?: 500).coerceAtLeast(1),
        seatableProfiles = seatable,
    )
}

// --------------------------------------------------------------------- roster

data class GroupMember(
    val memberId: String? = null,
    val profile: String? = null,
    val handle: String? = null,
    val displayName: String? = null,
    val isPeer: Boolean = false,
    val previousNames: List<String> = emptyList(),
) {
    /** Identity key: member_id → profile → handle (never display_name). */
    val identityKey: String
        get() = firstNonBlank(memberId, profile, handle) ?: ""

    val label: String
        get() = firstNonBlank(
            displayName,
            handle?.let { if (it.startsWith("@")) it else "@$it" },
            profile,
            memberId,
        ) ?: "?"
}

fun parseGroupMember(o: JsonObject): GroupMember? {
    val memberId = o.str("member_id")?.takeIf { it.isNotBlank() }
    val profile = o.str("profile")?.takeIf { it.isNotBlank() }
    val handle = o.str("handle")?.takeIf { it.isNotBlank() }
    val displayName = o.str("display_name")?.takeIf { it.isNotBlank() }
    if (memberId == null && profile == null && handle == null && displayName == null) return null
    val target = o.obj("target")
    val kind = target?.str("kind")
    val prev = o.arr("previous_names")?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
    return GroupMember(
        memberId = memberId,
        profile = profile,
        handle = handle,
        displayName = displayName,
        isPeer = kind == "peer",
        previousNames = prev,
    )
}

data class GroupRoom(
    val roomId: String,
    val name: String,
    val members: List<GroupMember> = emptyList(),
    val authorityGatewayId: String = "",
    val authorityEpoch: Int = 1,
    val revision: Int = 0,
    val createdAt: Double = 0.0,
    val updatedAt: Double = 0.0,
    val disbandedAt: Double? = null,
    val latestSeq: Int? = null,
) {
    val displayName: String get() = name.ifBlank { roomId }
    val isDisbanded: Boolean get() = disbandedAt != null
    val isLinked: Boolean get() = members.any { it.isPeer }
    val memberLabels: List<String> get() = members.map { it.label }
}

fun parseGroupRoom(o: JsonObject): GroupRoom? {
    val id = o.str("room_id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val members = o.arr("members")?.mapNotNull { (it as? JsonObject)?.let(::parseGroupMember) } ?: emptyList()
    return GroupRoom(
        roomId = id,
        name = o.str("name")?.takeIf { it.isNotBlank() } ?: id,
        members = members,
        authorityGatewayId = o.str("authority_gateway_id") ?: "",
        authorityEpoch = o.int("authority_epoch") ?: 1,
        revision = o.int("revision") ?: 0,
        createdAt = o.num("created_at") ?: 0.0,
        updatedAt = o.num("updated_at") ?: 0.0,
        disbandedAt = o.num("disbanded_at"),
        latestSeq = o.int("latest_seq"),
    )
}

data class RoomsPage(val rooms: List<GroupRoom>, val nextOffset: Int?)

fun parseRoomsPage(o: JsonObject?): RoomsPage? {
    o ?: return null
    val arr = o.arr("rooms") ?: return null
    return RoomsPage(
        rooms = arr.mapNotNull { (it as? JsonObject)?.let(::parseGroupRoom) },
        nextOffset = o.int("next_offset"),
    )
}

// -------------------------------------------------------------------- context

data class GroupRoomContext(
    val purpose: String = "",
    val notes: String = "",
    val routing: String? = null,
    val leadMemberId: String? = null,
) {
    /** Unknown routing strings are kept raw and read as "everyone" (contract §9a). */
    val effectiveRouting: String
        get() = routing?.takeIf { it == "everyone" || it == "lead" || it == "auto" } ?: "everyone"
}

fun parseGroupRoomContext(o: JsonObject?): GroupRoomContext? {
    o ?: return null
    return GroupRoomContext(
        purpose = o.str("purpose") ?: "",
        notes = o.str("notes") ?: "",
        routing = o.str("routing")?.takeIf { it.isNotBlank() },
        leadMemberId = o.str("lead_member_id")?.takeIf { it.isNotBlank() },
    )
}

// ---------------------------------------------------------------------- events

data class GroupActor(
    val kind: String = "system",
    val id: String = "",
    val profile: String? = null,
    val displayName: String? = null,
)

fun parseGroupActor(o: JsonObject?): GroupActor {
    o ?: return GroupActor()
    return GroupActor(
        kind = o.str("kind") ?: "system",
        id = o.str("id") ?: "",
        profile = o.str("profile")?.takeIf { it.isNotBlank() },
        displayName = o.str("display_name")?.takeIf { it.isNotBlank() },
    )
}

data class GroupEvent(
    val roomId: String,
    val seq: Int,
    val eventId: String,
    val kind: String,
    val actor: GroupActor,
    val authorityEpoch: Int? = null,
    val payload: JsonObject = JsonObject(emptyMap()),
    val createdAt: Double = 0.0,
    val postBy: String? = null,
) {
    val text: String get() = payload.str("text") ?: ""
    val threadId: String get() = payload.str("thread_id") ?: ""
    val discussionEventId: String? get() = payload.str("discussion_event_id")?.takeIf { it.isNotBlank() }
    val isUserMessage: Boolean get() = kind == "message.user"
    val isMemberMessage: Boolean get() = kind == "message.member"
    val isMessage: Boolean get() = isUserMessage || isMemberMessage
}

fun parseGroupEvent(o: JsonObject): GroupEvent? {
    val roomId = o.str("room_id")?.takeIf { it.isNotBlank() } ?: return null
    val seq = o.int("seq")?.takeIf { it >= 1 } ?: return null
    val post = o.obj("post")
    return GroupEvent(
        roomId = roomId,
        seq = seq,
        eventId = o.str("event_id") ?: "",
        kind = o.str("kind") ?: "unknown",
        actor = parseGroupActor(o.obj("actor")),
        authorityEpoch = o.int("authority_epoch"),
        payload = o.obj("payload") ?: JsonObject(emptyMap()),
        createdAt = o.num("created_at") ?: 0.0,
        postBy = post?.str("by")?.takeIf { it.isNotBlank() },
    )
}

data class GroupLogPage(
    val events: List<GroupEvent>,
    val cursor: Int = 0,
    val latestSeq: Int,
    val hasMore: Boolean = false,
    val gatewayId: String = "",
    val epoch: Int = 0,
)

fun parseGroupLogPage(o: JsonObject?): GroupLogPage? {
    o ?: return null
    val events = o.arr("events") ?: return null
    val latest = o.int("latest_seq") ?: return null
    val authority = o.obj("authority")
    return GroupLogPage(
        events = events.mapNotNull { (it as? JsonObject)?.let(::parseGroupEvent) }
            .sortedBy { it.seq }
            .distinctBy { it.seq },
        cursor = o.int("cursor") ?: 0,
        latestSeq = latest,
        hasMore = o.bool("has_more") ?: false,
        gatewayId = authority?.str("gateway_id") ?: "",
        epoch = authority?.int("epoch") ?: 0,
    )
}

// ---------------------------------------------------------------- driver state

data class GroupPendingApproval(
    val memberId: String,
    val taskId: String,
    val executionGeneration: Int,
    val requestId: String,
    val command: String,
    val description: String,
    val choices: List<String>,
)

data class GroupPeerRoute(val memberId: String, val status: String)
data class GroupMemberActivity(val memberId: String, val status: String, val threadId: String?)

data class GroupDriverStatus(
    val running: Boolean = false,
    val working: Boolean = false,
    val blocked: Boolean = false,
    val counts: Map<String, Int> = emptyMap(),
    val pendingApprovals: List<GroupPendingApproval> = emptyList(),
    val peerRoutes: List<GroupPeerRoute> = emptyList(),
    val memberActivity: List<GroupMemberActivity>? = null,
    val maxContinues: Int? = null,
    val routingModes: List<String>? = null,
    val maxRounds: Int? = null,
) {
    val isActive: Boolean get() = running || working
}

fun parseGroupPendingApproval(o: JsonObject): GroupPendingApproval? {
    val memberId = o.str("member_id")?.takeIf { it.isNotBlank() } ?: return null
    val taskId = o.str("task_id")?.takeIf { it.isNotBlank() } ?: return null
    val approval = o.obj("approval")
    val requestId = firstNonBlank(o.str("request_id"), approval?.str("request_id")) ?: return null
    val rawChoices = approval?.arr("choices")?.mapNotNull { (it as? JsonPrimitive)?.content }
    val choices = rawChoices?.filter { it == "once" || it == "deny" }?.takeIf { it.isNotEmpty() }
        ?: listOf("once", "deny")
    return GroupPendingApproval(
        memberId = memberId,
        taskId = taskId,
        executionGeneration = o.int("execution_generation") ?: 0,
        requestId = requestId,
        command = approval?.str("command") ?: "",
        description = approval?.str("description") ?: "",
        choices = choices,
    )
}

fun parseGroupDriverStatus(o: JsonObject?): GroupDriverStatus? {
    o ?: return null
    val counts = LinkedHashMap<String, Int>()
    o.obj("counts")?.forEach { (k, v) -> (v as? JsonPrimitive)?.content?.toIntOrNull()?.let { counts[k] = it } }
    val pending = o.arr("pending_actions")?.mapNotNull { el ->
        val row = el as? JsonObject ?: return@mapNotNull null
        if (row.str("kind") != "approval") return@mapNotNull null
        parseGroupPendingApproval(row)
    } ?: emptyList()
    val routes = o.arr("peer_routes")?.mapNotNull { el ->
        val row = el as? JsonObject ?: return@mapNotNull null
        val id = row.str("member_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val status = row.str("status") ?: return@mapNotNull null
        GroupPeerRoute(id, status)
    } ?: emptyList()
    val activity = o.arr("member_activity")?.mapNotNull { el ->
        val row = el as? JsonObject ?: return@mapNotNull null
        val id = row.str("member_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val status = row.str("status") ?: return@mapNotNull null
        GroupMemberActivity(id, status, row.str("thread_id")?.takeIf { it.isNotBlank() })
    }
    val routingModes = o.arr("routing_modes")?.mapNotNull { (it as? JsonPrimitive)?.content }
        ?.takeIf { it.isNotEmpty() }
    return GroupDriverStatus(
        running = o.bool("running") ?: false,
        working = o.bool("working") ?: false,
        blocked = o.bool("blocked") ?: false,
        counts = counts,
        pendingApprovals = pending,
        peerRoutes = routes,
        memberActivity = activity,
        maxContinues = o.int("max_continues"),
        routingModes = routingModes,
        maxRounds = o.int("max_rounds"),
    )
}

data class GroupRoomState(
    val room: GroupRoom,
    val driverStatus: GroupDriverStatus? = null,
    val context: GroupRoomContext? = null,
)

fun parseGroupRoomState(o: JsonObject?): GroupRoomState? {
    o ?: return null
    val room = o.obj("room")?.let(::parseGroupRoom) ?: return null
    return GroupRoomState(
        room = room,
        driverStatus = parseGroupDriverStatus(o.obj("driver_status")),
        context = parseGroupRoomContext(o.obj("context")),
    )
}

data class SendReceipt(val event: GroupEvent?, val accepted: Boolean, val driverStarted: Boolean)

// -------------------------------------------------------------- REST: copies

data class RoomCopyMember(
    val memberId: String = "",
    val handle: String? = null,
    val displayName: String? = null,
    val owner: String? = null,
) {
    val label: String get() = firstNonBlank(displayName, handle?.let { "@$it" }, memberId) ?: "?"
}

data class RoomCopyYours(val memberId: String = "", val profile: String? = null, val handle: String? = null)
data class RoomCopyActivity(val memberId: String = "", val status: String = "")
data class RoomCopyRoute(val memberId: String = "", val status: String = "")

data class RoomCopy(
    val roomId: String,
    val name: String,
    val link: String = "",
    val from: String = "",
    val members: List<RoomCopyMember> = emptyList(),
    val yours: List<RoomCopyYours> = emptyList(),
    val justMe: Boolean = false,
    val status: String = "started",
    val reason: String? = null,
    val startedAt: Double? = null,
    val endedAt: Double? = null,
    val working: Boolean = false,
    val activity: List<RoomCopyActivity> = emptyList(),
    val routes: List<RoomCopyRoute> = emptyList(),
    val out: Map<String, String> = emptyMap(),
    val lastSeq: Int = 0,
    val latestSeq: Int = 0,
    val updatedAt: Double = 0.0,
) {
    val displayName: String get() = name.ifBlank { roomId }
    val isOver: Boolean get() = status == "ended" || status == "left"
}

fun parseRoomCopy(o: JsonObject): RoomCopy? {
    val id = o.str("room_id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val members = o.arr("members")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        RoomCopyMember(
            memberId = r.str("member_id") ?: "",
            handle = r.str("handle")?.takeIf { it.isNotBlank() },
            displayName = r.str("display_name")?.takeIf { it.isNotBlank() },
            owner = r.str("owner")?.takeIf { it.isNotBlank() },
        )
    } ?: emptyList()
    val yours = o.arr("yours")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        RoomCopyYours(r.str("member_id") ?: "", r.str("profile"), r.str("handle"))
    } ?: emptyList()
    val state = o.obj("state")
    val activity = state?.arr("activity")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        val id2 = r.str("member_id") ?: return@mapNotNull null
        RoomCopyActivity(id2, r.str("status") ?: "")
    } ?: emptyList()
    val routes = state?.arr("routes")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        val id2 = r.str("member_id") ?: return@mapNotNull null
        RoomCopyRoute(id2, r.str("status") ?: "")
    } ?: emptyList()
    val out = LinkedHashMap<String, String>()
    o.obj("out")?.forEach { (k, v) -> (v as? JsonPrimitive)?.content?.let { out[k] = it } }
    return RoomCopy(
        roomId = id,
        name = o.str("name")?.takeIf { it.isNotBlank() } ?: id,
        link = o.str("link") ?: "",
        from = o.str("from") ?: "",
        members = members,
        yours = yours,
        justMe = o.bool("just_me") ?: false,
        status = o.str("status") ?: "started",
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
        startedAt = o.num("started_at"),
        endedAt = o.num("ended_at"),
        working = state?.bool("working") ?: false,
        activity = activity,
        routes = routes,
        out = out,
        lastSeq = o.int("last_seq") ?: 0,
        latestSeq = o.int("latest_seq") ?: 0,
        updatedAt = o.num("updated_at") ?: 0.0,
    )
}

fun parseRoomCopies(o: JsonObject?): List<RoomCopy>? {
    o ?: return null
    val arr = o.arr("copies") ?: return null
    return arr.mapNotNull { (it as? JsonObject)?.let(::parseRoomCopy) }
}

// ------------------------------------------------------------- REST: invites

data class RoomInviteAgent(val profile: String = "", val handle: String? = null, val displayName: String? = null) {
    val label: String get() = firstNonBlank(displayName, handle, profile) ?: "?"
}

data class RoomInviteGone(
    val profile: String = "",
    val handle: String? = null,
    val displayName: String? = null,
    val reason: String? = null,
) {
    val label: String get() = firstNonBlank(displayName, handle, profile) ?: "?"
}

data class RoomInvite(
    val roomId: String,
    val link: String,
    val from: String = "",
    val name: String = "",
    val people: List<String> = emptyList(),
    val agents: List<String> = emptyList(),
    val slots: Int = 0,
    val expiresAt: Double? = null,
    val removed: Boolean = false,
    val status: String = "waiting",
    val reason: String? = null,
    val joined: List<RoomInviteAgent> = emptyList(),
    val gone: List<RoomInviteGone> = emptyList(),
    val justMe: Boolean = false,
    val justMeOffered: Boolean = false,
) {
    val key: String get() = "$link/$roomId"
    val displayName: String get() = name.ifBlank { roomId }
    val isWaiting: Boolean get() = status == "waiting"
    val isFinished: Boolean get() = status != "waiting" && status != "joined"
}

fun parseRoomInvite(o: JsonObject): RoomInvite? {
    val roomId = o.str("room_id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val link = o.str("link") ?: ""
    fun agentsOf(key: String): List<RoomInviteAgent> = o.arr(key)?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        RoomInviteAgent(r.str("profile") ?: "", r.str("handle"), r.str("display_name"))
    } ?: emptyList()
    fun namesOf(key: String): List<String> = o.arr(key)?.mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.content.takeIf { it.isNotBlank() }
            is JsonObject -> el.str("display_name") ?: el.str("name")
            else -> null
        }
    } ?: emptyList()
    val gone = o.arr("gone")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        RoomInviteGone(r.str("profile") ?: "", r.str("handle"), r.str("display_name"), r.str("reason"))
    } ?: emptyList()
    return RoomInvite(
        roomId = roomId,
        link = link,
        from = o.str("from") ?: "",
        name = o.str("name")?.takeIf { it.isNotBlank() } ?: roomId,
        people = namesOf("people"),
        agents = o.arr("agents")?.mapNotNull { el ->
            when (el) {
                is JsonObject -> el.str("display_name") ?: el.str("name")
                is JsonPrimitive -> el.content.takeIf { it.isNotBlank() }
                else -> null
            }
        } ?: emptyList(),
        slots = o.int("slots") ?: 0,
        expiresAt = o.num("expires_at"),
        removed = o.bool("removed") ?: false,
        status = o.str("status") ?: "waiting",
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
        joined = agentsOf("joined"),
        gone = gone,
        justMe = o.bool("just_me") ?: false,
        justMeOffered = o.bool("just_me_offered") ?: false,
    )
}

fun parseRoomInvites(o: JsonObject?): List<RoomInvite>? {
    o ?: return null
    val arr = o.arr("invites") ?: return null
    return arr.mapNotNull { (it as? JsonObject)?.let(::parseRoomInvite) }
}

// -------------------------------------------------------------- REST: drafts

data class RoomDraftPerson(
    val link: String = "",
    val name: String = "",
    val status: String = "waiting",
    val justMe: Boolean = false,
    val agents: List<RoomInviteAgent> = emptyList(),
) {
    val label: String get() = firstNonBlank(name, link) ?: "?"
}

data class RoomDraft(
    val roomId: String,
    val name: String,
    val status: String = "waiting",
    val reason: String? = null,
    val createdAt: Double? = null,
    val expiresAt: Double? = null,
    val startedAt: Double? = null,
    val agents: List<RoomInviteAgent> = emptyList(),
    val people: List<RoomDraftPerson> = emptyList(),
    val cutOff: List<String> = emptyList(),
    val left: List<String> = emptyList(),
    val removed: List<String> = emptyList(),
) {
    val displayName: String get() = name.ifBlank { roomId }

    /** iOS `RoomDraft.rows`: waiting/starting and ended drafts, except disbanded/withdrawn. */
    val isListed: Boolean
        get() = when (status) {
            "waiting", "starting" -> true
            else -> reason != "disbanded" && reason != "withdrawn"
        }
}

fun parseRoomDraft(o: JsonObject): RoomDraft? {
    val id = o.str("room_id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    fun agentsOf(key: String): List<RoomInviteAgent> = o.arr(key)?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        RoomInviteAgent(r.str("profile") ?: "", r.str("handle"), r.str("display_name"))
    } ?: emptyList()
    val people = o.arr("people")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        val agents = r.arr("agents")?.mapNotNull { a ->
            val ao = a as? JsonObject ?: return@mapNotNull null
            RoomInviteAgent(ao.str("profile") ?: "", ao.str("handle"), ao.str("display_name"))
        } ?: emptyList()
        RoomDraftPerson(
            link = r.str("link") ?: "",
            name = r.str("name") ?: "",
            status = r.str("status") ?: "waiting",
            justMe = r.bool("just_me") ?: false,
            agents = agents,
        )
    } ?: emptyList()
    fun strings(key: String): List<String> = o.arr(key)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
    return RoomDraft(
        roomId = id,
        name = o.str("name")?.takeIf { it.isNotBlank() } ?: id,
        status = o.str("status") ?: "waiting",
        reason = o.str("reason")?.takeIf { it.isNotBlank() },
        createdAt = o.num("created_at"),
        expiresAt = o.num("expires_at"),
        startedAt = o.num("started_at"),
        agents = agentsOf("agents"),
        people = people,
        cutOff = strings("cut_off"),
        left = strings("left"),
        removed = strings("removed"),
    )
}

data class RoomDraftsListing(
    val drafts: List<RoomDraft>,
    val startsAvailable: Boolean = true,
    val startsReason: String? = null,
)

fun parseRoomDrafts(o: JsonObject?): RoomDraftsListing? {
    o ?: return null
    val arr = o.arr("drafts") ?: return null
    val starts = o.obj("starts")
    return RoomDraftsListing(
        drafts = arr.mapNotNull { (it as? JsonObject)?.let(::parseRoomDraft) },
        startsAvailable = starts?.bool("available") ?: true,
        startsReason = starts?.str("reason"),
    )
}

// ----------------------------------------------------------- REST: approvals

data class RoomApprovalAgent(val profile: String? = null, val handle: String? = null, val displayName: String? = null) {
    val label: String get() = firstNonBlank(displayName, handle, profile) ?: "agent"
}

data class RoomApproval(
    val runId: String,
    val requestId: String,
    val roomId: String? = null,
    val room: String? = null,
    val link: String? = null,
    val from: String? = null,
    val agent: RoomApprovalAgent = RoomApprovalAgent(),
    val sessionKey: String? = null,
    val description: String = "",
    val command: String = "",
    val choices: List<String> = emptyList(),
) {
    val roomLabel: String get() = firstNonBlank(room, roomId) ?: "Room"
}

fun parseRoomApprovals(o: JsonObject?): List<RoomApproval>? {
    o ?: return null
    val arr = o.arr("approvals") ?: return null
    return arr.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        val runId = r.str("run_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val requestId = r.str("request_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val agentObj = r.obj("agent")
        val rawChoices = r.arr("choices")?.mapNotNull { (it as? JsonPrimitive)?.content }
        val choices = rawChoices?.filter { it == "once" || it == "deny" }?.takeIf { it.isNotEmpty() }
            ?: listOf("once", "deny")
        RoomApproval(
            runId = runId,
            requestId = requestId,
            roomId = r.str("room_id")?.takeIf { it.isNotBlank() },
            room = r.str("room")?.takeIf { it.isNotBlank() },
            link = r.str("link")?.takeIf { it.isNotBlank() },
            from = r.str("from")?.takeIf { it.isNotBlank() },
            agent = RoomApprovalAgent(
                profile = agentObj?.str("profile")?.takeIf { it.isNotBlank() },
                handle = agentObj?.str("handle")?.takeIf { it.isNotBlank() },
                displayName = agentObj?.str("display_name")?.takeIf { it.isNotBlank() },
            ),
            sessionKey = r.str("session_key"),
            description = r.str("description") ?: "",
            command = r.str("command") ?: "",
            choices = choices,
        )
    }
}

// -------------------------------------------------------------- REST: people

data class RoomPersonMember(
    val memberId: String = "",
    val handle: String? = null,
    val displayName: String? = null,
    val owner: String? = null,
    val status: String = "in",
) {
    val label: String get() = firstNonBlank(displayName, handle?.let { "@$it" }, memberId) ?: "?"
}

data class RoomPeople(
    val roomId: String,
    val home: String? = null,
    val you: String? = null,
    val ownHermes: Boolean = false,
    val justMe: List<String> = emptyList(),
    val members: List<RoomPersonMember> = emptyList(),
)

fun parseRoomPeople(o: JsonObject?): RoomPeople? {
    o ?: return null
    val roomId = o.str("room_id") ?: return null
    val members = o.arr("members")?.mapNotNull { el ->
        val r = el as? JsonObject ?: return@mapNotNull null
        RoomPersonMember(
            memberId = r.str("member_id") ?: "",
            handle = r.str("handle")?.takeIf { it.isNotBlank() },
            displayName = r.str("display_name")?.takeIf { it.isNotBlank() },
            owner = r.str("owner")?.takeIf { it.isNotBlank() },
            status = r.str("status") ?: "in",
        )
    } ?: emptyList()
    return RoomPeople(
        roomId = roomId,
        home = o.str("home")?.takeIf { it.isNotBlank() },
        you = o.str("you")?.takeIf { it.isNotBlank() },
        ownHermes = o.bool("own_hermes") ?: false,
        justMe = o.arr("just_me")?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
        members = members,
    )
}

// ------------------------------------------------------- REST: room choices

data class RoomChoices(
    val tools: String = "talk",
    val customTools: List<String> = emptyList(),
    val share: String = "ask",
    val searchChats: Boolean = false,
    val runWork: Boolean? = null,
    val takesPart: String = "joins",
    val dailyLimit: Int = 40,
    val note: String = "",
) {
    val toolsLine: String
        get() = when (tools) {
            "talk" -> "Talk only"
            "look" -> "Can look (read files/web)"
            "data" -> "Can use my data"
            "custom" -> "Custom tools" + if (customTools.isNotEmpty()) ": " + customTools.joinToString(", ") else ""
            else -> tools
        }
    val shareLine: String
        get() = when (share) {
            "helps" -> "Share what helps"
            "ask" -> "Ask before sharing"
            "nothing" -> "Share nothing"
            else -> share
        }
    val takesPartLine: String
        get() = when (takesPart) {
            "joins" -> "Joins the conversation"
            "asked" -> "Speaks when asked"
            "listens" -> "Listens only"
            else -> takesPart
        }
}

fun parseRoomChoices(o: JsonObject?): RoomChoices? {
    o ?: return null
    val tools = o.str("tools") ?: "talk"
    return RoomChoices(
        tools = tools,
        customTools = o.arr("custom_tools")?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
        share = o.str("share") ?: "ask",
        searchChats = o.bool("search_chats") ?: false,
        runWork = o.bool("run_work"),
        takesPart = o.str("takes_part") ?: "joins",
        dailyLimit = o.int("daily_limit") ?: 40,
        note = o.str("note") ?: "",
    )
}

data class RoomChoicesInfo(val roomId: String, val choices: RoomChoices, val saved: Boolean)

fun parseRoomChoicesInfo(o: JsonObject?): RoomChoicesInfo? {
    o ?: return null
    val roomId = o.str("room_id") ?: return null
    val choices = parseRoomChoices(o.obj("choices")) ?: return null
    return RoomChoicesInfo(roomId, choices, o.bool("saved") ?: false)
}

/** Who said a room event, for bubbles: post attribution → roster member → actor fields. */
fun roomSpeakerLabel(event: GroupEvent, members: List<GroupMember>): String {
    event.postBy?.takeIf { it.isNotBlank() }?.let { return it }
    if (event.isUserMessage) return "You"
    fun find(id: String?): GroupMember? {
        id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val key = id.trim().lowercase()
        val groups = listOf(
            members.filter { it.memberId?.trim()?.lowercase() == key },
            members.filter { it.identityKey.lowercase() == key },
            members.filter { it.profile?.trim()?.lowercase() == key },
            members.filter { it.handle?.trim()?.lowercase() == key },
        )
        return groups.firstOrNull { it.size == 1 }?.firstOrNull()
    }
    find(event.payload.str("member_id"))?.let { return it.label }
    if (event.actor.kind == "member") {
        find(event.actor.id)?.let { return it.label }
        return firstNonBlank(event.actor.displayName, event.actor.profile, event.actor.id, "Member") ?: "Member"
    }
    return firstNonBlank(event.actor.displayName, event.actor.profile, event.actor.id, "System") ?: "System"
}

// ------------------------------------------------------------ derived helpers

/**
 * Discussions paused at their cap that `groups.continue` can reopen (simplified mirror of
 * iOS `GroupRoomTurns.continuablePauses`): a latest `room.activity` with status `bounded`
 * per discussion, not ended by a later stop or a newer user message in the same thread,
 * and the granted budget (room.continued count + 1) within `maxContinues`.
 * Returns event id → discussion event id.
 */
fun continuableRoomPauses(
    events: List<GroupEvent>,
    maxContinues: Int?,
): Map<String, String> {
    val cap = maxContinues ?: return emptyMap()
    if (cap <= 0) return emptyMap()
    val latestBounded = LinkedHashMap<String, GroupEvent>()
    val grants = HashMap<String, Int>()
    for (e in events) {
        val did = e.discussionEventId ?: continue
        when (e.kind) {
            "room.continued" -> {
                grants[did] = (grants[did] ?: 0) + 1
                latestBounded.remove(did)
            }
            "room.activity" -> if (e.payload.str("status") == "bounded") latestBounded[did] = e
        }
    }
    val stops = events.filter { it.kind == "room.stop_requested" }.map { it.seq }.maxOrNull() ?: 0
    val out = LinkedHashMap<String, String>()
    for ((did, bounded) in latestBounded) {
        val grant = (grants[did] ?: 0) + 1
        if (grant > cap) continue
        val sourceSeq = events.firstOrNull { it.eventId == did }?.seq ?: bounded.seq
        val thread = bounded.threadId
        val ended = events.any { e ->
            (e.kind == "room.stop_requested" && e.seq > sourceSeq) ||
                (e.seq > bounded.seq && e.isUserMessage && e.threadId == thread)
        }
        if (!ended) out[bounded.eventId] = did
    }
    return out
}
