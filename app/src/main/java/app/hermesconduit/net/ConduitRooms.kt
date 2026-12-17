package app.hermesconduit.net

import android.net.Uri
import app.hermesconduit.model.GroupCapabilities
import app.hermesconduit.model.GroupPendingApproval
import app.hermesconduit.model.GroupRoomContext
import app.hermesconduit.model.GroupRoomState
import app.hermesconduit.model.GroupLogPage
import app.hermesconduit.model.RoomApproval
import app.hermesconduit.model.RoomChoicesInfo
import app.hermesconduit.model.RoomCopy
import app.hermesconduit.model.RoomDraftsListing
import app.hermesconduit.model.RoomInvite
import app.hermesconduit.model.RoomPeople
import app.hermesconduit.model.RoomsPage
import app.hermesconduit.model.SendReceipt
import app.hermesconduit.model.bool
import app.hermesconduit.model.int
import app.hermesconduit.model.obj
import app.hermesconduit.model.parseGroupCapabilities
import app.hermesconduit.model.parseGroupEvent
import app.hermesconduit.model.parseGroupLogPage
import app.hermesconduit.model.parseGroupRoomContext
import app.hermesconduit.model.parseGroupRoomState
import app.hermesconduit.model.parseRoomApprovals
import app.hermesconduit.model.parseRoomChoicesInfo
import app.hermesconduit.model.parseRoomCopies
import app.hermesconduit.model.parseRoomDrafts
import app.hermesconduit.model.parseRoomInvite
import app.hermesconduit.model.parseRoomInvites
import app.hermesconduit.model.parseRoomPeople
import app.hermesconduit.model.parseRoomsPage
import app.hermesconduit.model.str
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Result of a Rooms mutation/write: [value] on success, or the user-facing [error] on refusal. */
data class RoomOp<T>(val value: T?, val error: String? = null)

/** Extract the human message (+ data.reason when present) out of a JSON-RPC error envelope. */
fun rpcErrorMessage(e: Throwable): String {
    val raw = e.message?.trim().orEmpty().ifBlank { "Request failed" }
    val start = raw.indexOf('{')
    if (start < 0) return raw
    val obj = runCatching {
        Json.parseToJsonElement(raw.substring(start)) as? JsonObject
    }.getOrNull() ?: return raw
    val msg = obj.str("message") ?: raw
    val reason = obj.obj("data")?.str("reason")
    return if (!reason.isNullOrBlank() && reason != msg) "$msg ($reason)" else msg
}

/**
 * Group Chats / Rooms client (docs/CONTRACT_ROOMS.md).
 *
 * Two transports on the already-authenticated instances:
 *  - gateway JSON-RPC `groups.*` (unscoped — never sends `profile`) for hosted rooms;
 *  - conduit_push plugin REST under `/api/plugins/conduit_push/rooms/…` for Linked Rooms
 *    (copies, invites, drafts, approvals, people, choices, leave), capability-gated via
 *    [ConduitExtras.has]. Reads swallow errors (null / empty); writes return [RoomOp] so the
 *    plugin's human `detail` reaches the UI verbatim.
 */
class ConduitRooms(
    private val rpc: HermesRpc,
    private val api: HermesApi,
    private val extras: ConduitExtras,
) {
    private fun path(p: String): String = "/api/plugins/conduit_push/$p"

    fun pluginHas(cap: String): Boolean = extras.has(cap)

    // ------------------------------------------------------------ RPC helpers

    suspend fun capabilities(): GroupCapabilities? = try {
        parseGroupCapabilities(rpc.call("groups.capabilities", buildJsonObject { }, 15_000) as? JsonObject)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun list(
        includeDisbanded: Boolean = false,
        limit: Int = 100,
        offset: Int? = null,
    ): RoomsPage? = try {
        val params = buildJsonObject {
            put("include_disbanded", includeDisbanded)
            put("limit", limit)
            if (offset != null) put("offset", offset)
        }
        parseRoomsPage(rpc.call("groups.list", params, 30_000) as? JsonObject)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun state(roomId: String): RoomOp<GroupRoomState> = rpcOp(
        "groups.state",
        buildJsonObject {
            put("room_id", roomId)
            put("include_disbanded", true)
        },
    ) { parseGroupRoomState(it) ?: throw IllegalStateException("Unexpected room state answer") }

    suspend fun log(
        roomId: String,
        sinceSeq: Int,
        limit: Int? = null,
        includeDisbanded: Boolean = true,
    ): RoomOp<GroupLogPage> = rpcOp(
        "groups.log",
        buildJsonObject {
            put("room_id", roomId)
            put("since_seq", sinceSeq)
            if (limit != null) put("limit", limit)
            put("include_disbanded", includeDisbanded)
        },
    ) { parseGroupLogPage(it) ?: throw IllegalStateException("Unexpected room log answer") }

    suspend fun send(
        roomId: String,
        eventId: String,
        text: String,
        threadId: String = "",
        attachments: List<JsonObject> = emptyList(),
    ): RoomOp<SendReceipt> = rpcOp(
        "groups.send",
        buildJsonObject {
            put("room_id", roomId)
            put("event_id", eventId)
            putJsonObject("payload") {
                put("text", text)
                put("thread_id", threadId)
            }
            if (attachments.isNotEmpty()) {
                put("attachments", buildJsonArray { attachments.forEach { add(it) } })
            }
        },
    ) { obj ->
        SendReceipt(
            event = obj.obj("event")?.let(::parseGroupEvent),
            accepted = obj.bool("accepted") ?: true,
            driverStarted = obj.bool("driver_started") ?: false,
        )
    }

    suspend fun stop(roomId: String): RoomOp<Int> = rpcOp(
        "groups.stop",
        buildJsonObject { put("room_id", roomId) },
    ) { it.int("cancelled") ?: 0 }

    suspend fun continueRoom(roomId: String, discussionEventId: String): RoomOp<Boolean> = rpcOp(
        "groups.continue",
        buildJsonObject {
            put("room_id", roomId)
            put("discussion_event_id", discussionEventId)
        },
    ) { true }

    suspend fun disband(roomId: String): RoomOp<Boolean> = rpcOp(
        "groups.disband",
        buildJsonObject { put("room_id", roomId) },
    ) { true }

    suspend fun approve(roomId: String, pending: GroupPendingApproval, choice: String): RoomOp<Boolean> = rpcOp(
        "groups.approve",
        buildJsonObject {
            put("room_id", roomId)
            put("member_id", pending.memberId)
            put("task_id", pending.taskId)
            put("execution_generation", pending.executionGeneration)
            put("request_id", pending.requestId)
            put("choice", choice)
        },
    ) { obj ->
        // resolved == 0 means the request settled elsewhere (delivered but nothing resolved).
        val resolved = obj.obj("result")?.int("resolved") ?: obj.int("resolved")
        resolved == null || resolved > 0
    }

    suspend fun context(
        roomId: String,
        eventId: String,
        purpose: String,
        notes: String,
        routing: String? = null,
        leadMemberId: String? = null,
    ): RoomOp<GroupRoomContext> = rpcOp(
        "groups.context",
        buildJsonObject {
            put("room_id", roomId)
            put("event_id", eventId)
            put("purpose", purpose)
            put("notes", notes)
            if (routing != null) put("routing", routing)
            if (leadMemberId != null) put("lead_member_id", leadMemberId)
        },
    ) { parseGroupRoomContext(it.obj("context")) ?: GroupRoomContext(purpose, notes, routing, leadMemberId) }

    private suspend fun <T> rpcOp(
        method: String,
        params: JsonObject,
        timeoutMs: Long = 30_000,
        parse: (JsonObject) -> T,
    ): RoomOp<T> {
        return try {
            val res = rpc.call(method, params, timeoutMs) as? JsonObject
            if (res == null) RoomOp(null, "Unexpected answer from the host")
            else RoomOp(parse(res), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RoomOp(null, rpcErrorMessage(e))
        }
    }

    // ----------------------------------------------------------- REST helpers

    private suspend fun <T> restRead(cap: String?, timeoutMs: Long = 20_000, block: suspend () -> T?): T? {
        if (cap != null && !extras.has(cap)) return null
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun <T> restOp(
        timeoutMs: Long,
        parse: (JsonObject) -> T,
        block: suspend () -> JsonObject?,
    ): RoomOp<T> {
        return try {
            val obj = block()
            when {
                obj == null -> RoomOp(null, "No answer from the host")
                obj.bool("ok") == false -> RoomOp(null, obj.str("detail") ?: "Request refused")
                else -> RoomOp(parse(obj), null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            RoomOp(null, apiErrorDetail(e))
        } catch (e: Exception) {
            RoomOp(null, e.message ?: "Request failed")
        }
    }

    // ------------------------------------------------------------- copies

    suspend fun roomCopies(): List<RoomCopy>? = restRead("room-copies") {
        parseRoomCopies(api.get(path("rooms/copies"), timeoutMs = 20_000))
    }

    suspend fun copyLog(roomId: String, sinceSeq: Int, limit: Int = 200): GroupLogPage? =
        restRead("room-copies") {
            val q = "room_id=" + Uri.encode(roomId) + "&since_seq=" + sinceSeq + "&limit=" + limit.coerceIn(1, 500)
            parseGroupLogPage(api.get(path("rooms/copies/log") + "?" + q, timeoutMs = 25_000))
        }

    // ----------------------------------------------------------- approvals

    suspend fun roomApprovals(): List<RoomApproval>? = restRead("room-approvals", 30_000) {
        parseRoomApprovals(api.get(path("rooms/approvals"), timeoutMs = 30_000))
    }

    suspend fun answerRoomApproval(runId: String, requestId: String, choice: String): RoomOp<Boolean> {
        if (!extras.has("room-approvals")) return RoomOp(null, "Room approvals aren't available on this host")
        return restOp(
            timeoutMs = 35_000,
            parse = { true },
        ) {
            api.post(
                path("rooms/approvals/answer"),
                buildJsonObject {
                    put("run_id", runId)
                    put("request_id", requestId)
                    put("choice", choice)
                },
                timeoutMs = 35_000,
            )
        }
    }

    // ------------------------------------------------------------- invites

    suspend fun roomInvites(): List<RoomInvite>? = restRead("room-invites") {
        parseRoomInvites(api.get(path("rooms/invites"), timeoutMs = 20_000))
    }

    /** Decline a waiting invite (`agents: []`); mailbox-waiting route → 60 s timeout. */
    suspend fun declineInvite(link: String, roomId: String): RoomOp<RoomInvite?> {
        if (!extras.has("room-invites")) return RoomOp(null, "Room invites aren't available on this host")
        return restOp(
            timeoutMs = 60_000,
            parse = { obj -> obj.obj("invite")?.let(::parseRoomInvite) },
        ) {
            api.post(
                path("rooms/invites/answer"),
                buildJsonObject {
                    put("link", link)
                    put("room_id", roomId)
                    put("agents", buildJsonArray { })
                },
                timeoutMs = 60_000,
            )
        }
    }

    /** Remove a finished invite (cap `room-invites-remove`); does not wait on the mailbox. */
    suspend fun removeInvite(link: String, roomId: String): RoomOp<RoomInvite?> {
        if (!extras.has("room-invites-remove")) return RoomOp(null, "Removing invites isn't available on this host")
        return restOp(
            timeoutMs = 20_000,
            parse = { obj -> obj.obj("invite")?.let(::parseRoomInvite) },
        ) {
            api.post(
                path("rooms/invites/remove"),
                buildJsonObject {
                    put("link", link)
                    put("room_id", roomId)
                },
                timeoutMs = 20_000,
            )
        }
    }

    // -------------------------------------------------------------- drafts

    suspend fun roomDrafts(): RoomDraftsListing? = restRead("room-invites") {
        parseRoomDrafts(api.get(path("rooms/drafts"), timeoutMs = 20_000))
    }

    // -------------------------------------------------------------- people

    suspend fun roomPeople(roomId: String): RoomPeople? {
        val canPeople = extras.has("room-leave") || extras.has("room-links") ||
            extras.has("room-invites") || extras.has("room-copies")
        if (!canPeople) return null
        return restRead(null) {
            parseRoomPeople(api.get(path("rooms/people") + "?room_id=" + Uri.encode(roomId), timeoutMs = 20_000))
        }
    }

    /** Your agents leave a room someone else hosts (cap `room-leave`; mailbox wait → 60 s). */
    suspend fun leaveRoom(link: String, roomId: String, agents: List<String>? = null): RoomOp<RoomInvite?> {
        if (!extras.has("room-leave")) return RoomOp(null, "Leaving rooms isn't available on this host")
        return restOp(
            timeoutMs = 60_000,
            parse = { obj -> obj.obj("invite")?.let(::parseRoomInvite) },
        ) {
            api.post(
                path("rooms/leave"),
                buildJsonObject {
                    put("link", link)
                    put("room_id", roomId)
                    if (agents == null) {
                        put("agents", kotlinx.serialization.json.JsonNull)
                    } else {
                        put("agents", buildJsonArray { agents.forEach { add(JsonPrimitive(it)) } })
                    }
                },
                timeoutMs = 60_000,
            )
        }
    }

    // ------------------------------------------------------------- choices

    suspend fun roomChoices(roomId: String): RoomChoicesInfo? = restRead("room-rules") {
        parseRoomChoicesInfo(
            api.get(path("rooms/choices") + "?room_id=" + Uri.encode(roomId), timeoutMs = 15_000)
        )
    }
}
