# Conduit Push — Group Chats / Rooms API Contract (Android)

Source of truth: plugin `/home/snotacus/.hermes/plugins/conduit_push` (installed **v0.290.2**,
capabilities probed 2026-12-17) and iOS app `/home/snotacus/src/hermes-conduit`.
Group Chats have **two planes**:

1. **Gateway JSON-RPC over `/api/ws`** — Hermes' hosted-room methods `groups.*`
   (`tui_gateway/methods_groups.py`, protocol version 2). This is the room itself: list, room
   state, log/thread, sending, members, settings (purpose/notes/who answers), approvals,
   stop/continue/disband, attachments.
2. **Plugin REST under `/api/plugins/conduit_push/…`** — Linked Rooms extras: room choices
   ("rules"), agent looks, room pictures/files/boards, Links identity/links, drafts, invites,
   people, copies of rooms hosted elsewhere, posting into copies, leaving/taking out, room
   approvals from other hosts, room chats ("Ask your agent about this room"), setup.

Live samples below were captured from `https://hermes-web.gophernuttz.us` with a dashboard
password-login cookie and a gateway ws ticket. They are illustrative; field shapes are exact.

---

## 1. Conventions for every route

### Auth
- Sign in once with `POST /auth/password-login`:
  `{"provider":"basic","username":"<user>","password":"<pass>"}` → `200 {"ok":true,"next":"/"}`,
  setting the dashboard session cookie. Send that cookie on every plugin request.
- `HermesApi` (`app/src/main/java/app/hermesconduit/net/HermesApi.kt`) already has an in-memory
  `CookieJar`, `loginPassword(...)`, `get`/`post`/`put`/`patch`/`delete` (L160-183, all take
  `timeoutMs`), and adds `X-Conduit-Client: android` plus optional `Authorization: Bearer ***
  (L100-104). Reuse the same `HermesApi` instance that signed in.
- `groups.*` uses the same WebSocket as chats: mint a single-use ticket with
  `POST /api/auth/ws-ticket`, dial `/api/ws?ticket=…` (`HermesRpc`, `net/HermesRpc.kt:33-51`).
  `HermesRpc.call(method, params, timeoutMs)` (L116-145) is JSON-RPC 2.0; errors surface as
  `RpcException(error.toString())` (`HermesRpc.kt:96`), so the JSON-RPC `error.data.reason` only
  survives as text — parse it if a feature must branch on reasons.
- All plugin routes answer with `Cache-Control: no-store`.

### Profile scoping
- Default profile: omit the query parameter entirely. Android only speaks to the default
  profile today; every plugin client in this contract may ignore profiles.
- Named profile: `?profile=<urlencoded>` (iOS omits it when the profile is `"default"`,
  `DashboardPath.swift:41-44`). On `POST /rooms/drafts` and `GET/POST /rooms/setup` iOS sends
  `?conduit_profile=` instead **when the plugin advertises `room-dashboard-profiles`**
  (`DashboardPath.swift:22-25`, `RoomDrafts.swift:267-270`, `RoomSetup.swift:162-164`), so the
  request stays in the dashboard process that can start the room / restart the gateway. If both
  `profile` and `conduit_profile` are sent with different values the server answers `400`.
- `groups.*` calls are sent **UNSCOPED** — no `profile` param on the RPC (`HermesClient.swift`
  comment before the Groups section, L5930-5936): rooms are gateway-wide and a dashboard
  profile must never shrink the room catalog.
- Unknown/refused profile can answer `400`/`403`/`404` (`Plugin not found`). Treat plugin-route
  `404` with detail `Plugin not found` as "plugin off for this profile".
- Linked-Rooms routes that are "the installation's" (`/rooms/links*`, `/rooms/identity`,
  `/rooms/own-bots`, `/rooms/drafts`, `/rooms/invites`, `/rooms/people`, `/rooms/leave`,
  `/rooms/copies*`, `/rooms/approvals`, `/rooms/looks`, `/rooms/setup` reads) take no profile.
  Per-profile ones: `/rooms/choices` (`GET`/`PUT`), `/rooms/chats`, `/rooms/sessions`,
  `/rooms/drafts` **POST only**, `/rooms/setup` (`profile`/`conduit_profile`).

### JSON and errors
- Plugin success bodies are JSON objects starting with `"ok": true`.
- Two error envelopes:
  - HTTPException routes (`/rooms/choices`, `/rooms/setup` read, `/room-files`, `/room-images`):
    `{"detail":"..."}` with 400/403/404/405/413/415/429/507/501/502/503/504.
  - Linked-Rooms refusal routes (`/rooms/links*`, `/rooms/drafts*`, `/rooms/invites*`,
    `/rooms/leave`, `/rooms/people`, `/rooms/copies*`, `/rooms/approvals*`, `/rooms/looks`,
    `/rooms/chats`, `/rooms/identity`, `/rooms/own-bots`): `{"detail":"...","code":"..."}`
    (`phone_data._store_refusal`, `dashboard/api/phone_data.py:90-100`) with the same status
    codes. `code` is the machine word (e.g. `bad_room`, `no_invite`, `answered`, `not_in`,
    `no_copy`, `timed_out`, `no_room`). `detail` is written for people and can be shown.
- `groups.*` errors are JSON-RPC error objects (`{"code":…,"message":…,"data":{…}}`); iOS
  checks `RpcError.reason` (e.g. `room_membership_busy`) and `HermesClient.isRoomNotFoundError`.
- Booleans are real JSON booleans; numbers are JSON numbers. Times are Unix epoch **seconds as
  floats** (host clock), not milliseconds. Room log `seq` and `revision` are integers.
- `null` is meaningful on several fields (`disbanded_at`, `latest_seq`, `reason`, `next_offset`,
  `owner`, `you`, `home`, `lead_member_id`, `restart`, `error`, `words`). Use nullable types; do
  not coerce null to `""`.
- Unknown fields must be ignored (iOS parses dictionaries and `compactMap`s malformed rows;
  Android should use `Json { ignoreUnknownKeys = true }` and drop rows missing required keys
  instead of throwing). Unknown room event kinds are kept verbatim as strings, never crashed on.
- Linked-Rooms routes that wait on the rooms mailbox (`mailbox=True` in `linked_rooms.py`:
  link invite/accept/unlink/cancel, `PUT /rooms/links/own`, draft create/withdraw, invite
  answer, `POST /rooms/leave`, `POST /rooms/drafts/remove`, `POST /rooms/copies/messages`) wait
  up to **50 s**; iOS uses a **55 s** request timeout
  (`RoomLinksClient.mailboxTimeoutMilliseconds`) and treats `504` as "still on its way".

### Capability gate
Fetch `GET /api/plugins/conduit_push/capabilities` once after connect. Android already does this
through `ConduitExtras.loadCapabilities()` and stores the result in `ConduitUiState.capabilities`
(`ConduitViewModel.kt:783-789`, state field L300). Live sample (room-related entries):

```json
{"ok":true,"version":"0.290.2","capabilities":[
  "room-files","room-file-pictures","room-file-reads","room-files-linked","room-images",
  "room-rules","room-forget","room-links","room-own-links","room-own-peers","room-own-bots",
  "room-setup","room-invites","room-invites-remove","room-leave","room-approvals",
  "room-copies","room-posts","room-looks","room-looks-you","room-chats",
  "room-dashboard-profiles","room-free-busy","room-run-work","room-boards"
]}
```

| Feature | Capability string(s) | Route / method |
|---|---|---|
| Room list / thread / send / state | gateway `groups.*` (see `groups.capabilities`) | JSON-RPC `groups.capabilities`, `groups.list`, `groups.state`, `groups.log`, `groups.create`, `groups.send`, `groups.stop`, `groups.continue`, `groups.disband`, `groups.approve`, `groups.context`, `groups.members.update`, `groups.attachment.upload`, `groups.attachment.download` |
| Room choices ("rules") | `room-rules` (+`room-free-busy` for Use my data, `room-run-work` for Run work) | `GET/PUT /rooms/choices`, `GET/PUT /rooms/defaults` |
| Room chats ("Ask your agent") | `room-chats` | `GET/PUT /rooms/chats` |
| Links & identity | `room-links` | `GET /rooms/identity`, `GET /rooms/links`, `POST /rooms/links`, `POST /rooms/links/invites`, `POST /rooms/links/preview`, `DELETE /rooms/links`, `DELETE /rooms/links/invites` |
| Own Link | `room-own-links` | `PUT /rooms/links/own` |
| Own other-Hermes bots | `room-own-bots` | `GET /rooms/own-bots` |
| Own peers | `room-own-peers` | `GET/PUT /rooms/own-peers` (not surfaced by iOS) |
| Drafts (hosted with linked people) | `room-invites` | `GET/POST /rooms/drafts`, `POST /rooms/drafts/start`, `DELETE /rooms/drafts` (`POST` takes `conduit_profile` if `room-dashboard-profiles`) |
| Invites (join card) | `room-invites`, `room-invites-remove` | `GET /rooms/invites`, `POST /rooms/invites/answer`, `POST /rooms/invites/remove` |
| Taking agents out | `room-leave` | `POST /rooms/leave`, `POST /rooms/drafts/remove`, `GET /rooms/people` |
| Approvals in rooms hosted elsewhere | `room-approvals` | `GET /rooms/approvals`, `POST /rooms/approvals/answer` |
| Copies of rooms hosted elsewhere | `room-copies` | `GET /rooms/copies`, `GET /rooms/copies/log` |
| Delete copy / hidden chats | `room-forget` | `DELETE /rooms/copies`, `DELETE /rooms/sessions` |
| Posting in a copy | `room-posts` | `POST/GET /rooms/copies/messages` |
| Looks | `room-looks`, `room-looks-you` | `PUT/GET /rooms/looks` |
| Room files | `room-files` | `POST /room-files` |
| Read stored room file | `room-file-pictures` (pictures, 0.142+), `room-file-reads` (any file, 0.143+), `room-files-linked` (copy of another host's file, 0.149+) | `GET /room-files/data-url` |
| Room pictures | `room-images` | `GET /room-images`, `GET/PUT/DELETE /room-images/{room_id}` |
| Room setup | `room-setup` (+`room-dashboard-profiles`) | `GET/POST /rooms/setup` |
| Boards shown in rooms | `room-boards` | `GET /boards/rooms?room_id=…` |

`groups.*` is gated by negotiation, not plugin capabilities: call `groups.capabilities` first;
`foundationSupported` requires `groups.list`, `groups.create`, `groups.state`, `groups.send`,
`groups.log`, `groups.disband` in `methods` (`GroupChatModels.swift:20-26`). Optional methods:
`groups.stop`, `groups.rename`, `groups.approve`, `groups.retry`, `groups.context`,
`groups.continue`; `groups.approve`, `groups.context`, `groups.continue`,
`groups.members.update`, `groups.attachment.upload/download` each hide their UI when absent.

### Android transport status (what Android has today)
- **No group-chat or room support exists yet**: `grep -i "room\|group chat" app/src/main/java`
  finds nothing. `ConduitUiState` has no room models; `ConduitExtras` only has chat extras/
  feeds/board helpers; `ConduitViewModel` has no `groups.*` calls.
- Available plumbing: `HermesApi` (`get/post/put/delete` with per-call timeout), `HermesRpc`
  (`call`) and `ConduitExtras` (`has`, `call`, authenticated `api`) — all private fields on
  `ConduitViewModel` (`rpc`, `api`, `extras` declared at L654-660, built in `connect()` at
  L746-751). Add a `ConduitRooms`-style client (or
  extend `ConduitExtras` with room methods) and a typed state slice rather than calling REST/RPC
  from composables.
- Screens are switched by flags in `ConduitUiState` and a `when` in `ConduitApp.kt:146-166`
  (`showPulse`, `showTasks`, `showInbox` → `PulseScreen`/`TasksScreen`/`InboxScreen`); menu
  entries live in the sessions overflow menu (`ConduitApp.kt:268-365`, gated on
  `"pulse" in state.capabilities` etc.) and in the chat overflow menu (L715-760).
- Patterns to copy: `ui/Pulse.kt` / `ui/Tasks.kt` (Scaffold + TopAppBar + `LazyColumn` +
  `LaunchedEffect` polling while visible), `model/Pulse.kt` / `model/Extras.kt` (defensive
  `JsonObject` parsing with `str/num/int/bool/arr/obj` helpers, nullable fields, compactMap),
  `net/PulseClient.kt` (own client class on `HermesApi`), `ConduitViewModel.kt:3286` `openPulse(…)`
  and `4512` `openTasks(…)` for open/close state.
- No profiles/combined dashboards on Android: ignore `?profile=`/`?conduit_profile=` unless a
  profile switch is added later (`SessionRow` has no profile field).

---

## 2. Gateway capability negotiation — `groups.capabilities`

**Plugin/upstream:** gateway `tui_gateway/methods_groups.py` (protocol version 2, shapes from
`tui_gateway/contracts/groups_bot_relay.py` / `gateway/hosted_rooms.py`, pinned upstream SHA
`fdec926e`, see `GroupChatModels.swift:1-14`).
**iOS:** `HermesClient.swift:5939-5947` (`groupsCapabilities`), decoder
`GroupCapabilitiesDecoder` (`GroupChatModels.swift:49-68`), used by
`AppState+GroupChats.swift:304-309`.

- Method: JSON-RPC `groups.capabilities`, no params (unscoped).
- Result:
  - `protocol_version`: integer (`2`; negotiation is by **method list**, not this constant)
  - `driver`: boolean — the gateway runs the hosted-room worker (rooms execute server-side and
    keep running without the client)
  - `persistent_process`: boolean (optional; present on this host)
  - `authority_gateway_id`: string
  - `room_link`: object (optional; `{enabled:bool, reason:string}`; live host shows
    `{"enabled":false,"reason":"endpoint_required"}`)
  - `features`: array of strings (live: `room_identity`, `monotonic_log`, `replayable_disband`,
    `peer_renewal_horizon`)
  - `methods`: array of strings — the supported method names; empty → not a capabilities envelope,
    treat as protocol failure, never as "no rooms"
  - `max_log_limit`: integer (default 500) — hard ceiling on `groups.log` `limit`
  - `seatable_profiles`: array of strings | absent — profiles this gateway can seat in a room
    (nil → `members.update` Add-member UI hides the seatable filter, `AppState+RoomMembers.swift:32-33`)
- Live sample:

```json
{"jsonrpc":"2.0","id":1,"result":{"protocol_version":2,"driver":true,"persistent_process":true,"authority_gateway_id":"install:6074ad8ce5c340479d326718b14193c5","room_link":{"enabled":false,"reason":"endpoint_required"},"features":["room_identity","monotonic_log","replayable_disband","peer_renewal_horizon"],"methods":["groups.capabilities","groups.list","groups.state","groups.log","groups.create","groups.rename","groups.context","groups.disband","groups.send","groups.attachment.upload","groups.attachment.download","groups.stop","groups.continue","groups.retry","groups.discard","groups.approve","groups.peer.register","groups.peer.invite","groups.peer.revoke"],"max_log_limit":500,"seatable_profiles":["analyst","audit","default","scout","ta","trader"]}}
```

Note this host does **not** advertise `groups.members.update`, so iOS hides Add/remove member.
`groups.rename`, `groups.retry`, `groups.discard` and `groups.peer.*` are advertised but iOS has
no client call for them (no UI). Errors: JSON-RPC `-32601` when the gateway predates the method
(iOS `isMissingRPCMethod` → `gatewayUnsupported`, no Group Chats).

---

## 3. Room list — `groups.list`

**iOS:** `HermesClient.swift:5950-5966`, page-walker `AppState+CombinedRooms.swift:167-196`
(`everyGroupRoom`: page by page while `next_offset` is non-nil, max 10 pages), roster
`AppState+GroupChats.swift:860+` (`refreshGroupRooms`).

- Params: `include_disbanded` (boolean, optional default `false`), `limit` (integer, optional),
  `offset` (integer, optional).
- Result:
  - `rooms`: array of `GroupRoom`:
    - `room_id`: string (required, non-empty after trim)
    - `name`: string (defaults to `room_id` if absent)
    - `members`: array of `GroupMember`:
      - `member_id`: string | null
      - `profile`: string | null
      - `handle`: string | null
      - `display_name`: string | null
      - `target`: object | null (routing metadata; `{"kind":"local"}` | `{"kind":"peer",…}` —
        `isPeer` is `target.kind == "peer"`)
      - `previous_names`: array of strings (optional; keep for @mention styling)
      - other keys preserved verbatim in `extra`; never drop or use for identity
    - `authority_gateway_id`: string (default `""`)
    - `authority_epoch`: integer (default 1)
    - `revision`: integer (default 0) — sent back as `expected_revision` on roster edits
    - `created_at`, `updated_at`: number (Unix seconds)
    - `disbanded_at`: number | null (non-nil = tombstoned, never reopens)
    - `latest_seq`: integer | null
  - `next_offset`: integer | null — pass as `offset` for the next page.
- Live sample:

```json
{"jsonrpc":"2.0","id":2,"result":{"rooms":[],"next_offset":null}}
```

- Row order: gateway returns rooms most recently changed first. A row missing `room_id` is
  dropped; a listing tolerates one bad row.
- Semantics: `isLinked` is derived (`members.contains { $0.isPeer }`). Disbanded rooms are
  normally hidden; iOS opens/inspects tombstones via `groups.state` with `include_disbanded:true`.
- Android gap: no model, no pagination, no room list UI. Room list screen must also merge
  `/rooms/copies` (copies of rooms hosted elsewhere), `/rooms/invites`, `/rooms/drafts` and
  `/rooms/approvals` (approvals listed first) — see iOS `GroupChatView` list sources
  (`AppState+CombinedRooms.swift`, `RoomCopies.swift`, `RoomDrafts.swift`, `RoomInvites.swift`,
  `RoomApprovals.swift`). Approvals come first, then invites/drafts/copies/own rooms.

---

## 4. Create a room — `groups.create` (own bots) or `POST /rooms/drafts` (with linked people)

### 4a. Own bots only — `groups.create`
**iOS:** `HermesClient.swift:5967-5989`, caller in `AppState+GroupChats.swift` create flow;
limits `GroupCreateLimits` in `RoomDrafts.swift:151-215`.

- Params:
  - `room_id`: string, **required, client-minted and the idempotency key**: Conduit names every
    room it makes `conduit-<uuid>` (`room_settings.py` docstring); validator accepts
    `^[A-Za-z0-9][A-Za-z0-9._:-]*$` up to 128 chars (a UUID fits). Reuse the same id on retry.
  - `name`: string
  - `members`: array of proposed roster rows for local bots:
    `{member_id, profile, handle, display_name}` (all strings; `member_id`/`profile` are the bot
    profile name). Gateway re-validates the frozen **2–6 roster** and refuses ambiguous,
    duplicated or reserved handles.
- Result: `{room: GroupRoom}` (same shape as §3).
- Limits in iOS: 2–6 bots; with linked people (draft) 1–5 people, at least 1 bot, total members
  ≤ 6 (`GroupCreateLimits.canCreate`).

### 4b. With linked people — `POST /rooms/drafts`
**Plugin:** `dashboard/api/linked_rooms.py:531-552`; `room_invites.Store.draft` L164-245.
**iOS:** `RoomDrafts.swift:261-360`.

- Query: optional `profile` (`conduit_profile` on a plugin reporting `room-dashboard-profiles`).
- Body (max 64 KB):
  - `name`: string, 1..NAME_MAX on one line
  - `agents`: array of `{profile, handle, display_name, choices}` — `choices` is `null` (iOS
    sends `NSNull`) to use the profile's last room with the same people, else defaults; or a
    choices object (see §9)
  - `links`: array of Link ids to invite (1..5; each must be `linked`, else 404 `not_linked`)
  - `bring`: object optional `{link_id: [profile, …]}` — bots of your own other Hermes, by own
    Link, that join by themselves (plugin 0.171+); must be an own Link, each profile once,
    and the room then invites nobody else. Adds `room-own-bots` gate on iOS.
- Response: `{"ok":true,"draft": RoomDraft}` (shape §14). Errors (with `code`): `bad_name`,
  `bad_agents`, `bad_choices`, `bad_links`, `too_many`, `too_many_drafts` (409),
  `not_linked` (404), `unsupported` (501 — Hermes can't host linked rooms), `bad_bring`,
  `not_own`, `timed_out` (504). Waits on the mailbox (up to 50 s).
- Semantics: starts by itself once everyone invited answered; `POST /rooms/drafts/start` starts
  now with whoever joined; the started room appears in `groups.list` under the same `room_id`.

---

## 5. Open a room: state, replay tail, thread — `groups.state` + `groups.log`

### 5a. `groups.state`
**iOS:** `HermesClient.swift:5990-6009`, decoder `GroupDecoders.driverStatus` L692-729; open
path `AppState+GroupChats.swift:1200-1250`.

- Params: `room_id` (string, required), `include_disbanded` (boolean; iOS sends `true` so a poller
  can observe a disband/tombstone instead of "room not found").
- Result:
  - `room`: `GroupRoom` (§3)
  - `driver_status`: object | absent:
    - `running`: boolean
    - `working`: boolean
    - `blocked`: boolean — driver waits on an approval or clarify (presentation "needs you")
    - `counts`: object of string→int
    - `pending_actions`: array of raw action objects; rows with `kind == "approval"` decode to:
      - `member_id`, `task_id`: string (non-empty)
      - `execution_generation`: integer
      - `request_id`: string (top-level or inside `approval`)
      - `approval`: `{command, description, choices: ["once","deny"]}` (command/description may
        be empty; unknown choices filtered to `once`/`deny`, default both)
    - `peer_routes`: array `{member_id, status}`; status ∈ `ready`, `needs_reauthorization`
      (iOS `.cutOff`), `unavailable` (iOS `.unreachable`), or another string (kept raw)
    - `member_activity`: array | absent `{member_id, status, thread_id?}`; status `queued`,
      `running`, `stopping` (`isWorking` = running/stopping); nil → who's live comes from the log
    - `max_continues`: integer | absent (Continue budget; absent = no Continue)
    - `routing_modes`: array of strings | absent (`everyone`, `lead`, `auto`; absent = host
      routes every message to everyone, room settings show only purpose + notes)
    - `max_rounds`: integer | absent
  - `context`: object | absent — room settings (§9a): `{purpose, notes, routing, lead_member_id}`
- Tombstoned room open → `disbanded_at` non-nil; iOS closes the room surface and refreshes the
  roster. `room not found` (when `include_disbanded` false) → iOS treats as gone.

### 5b. `groups.log` — room thread / replay
**iOS:** `HermesClient.swift:6150-6163`, decoder `GroupDecoders.logPage` L733-746, replay engine
`GroupRoomReplay` (`GroupChatModels.swift:751-950`), poller `AppState+GroupChats.swift:1256-1375`.

- Params: `room_id` (string), `since_seq` (integer, 0 = from start), `limit` (integer, optional,
  clamped by gateway `max_log_limit`), `include_disbanded` (boolean, iOS sends `true` on polls).
- Result:
  - `events`: array ascending by `seq`:
    - `room_id`: string, `seq`: integer ≥ 1 (identity; monotonic per room)
    - `event_id`: string
    - `kind`: string, **kept raw** — e.g. `message.user`, `message.member`,
      `turn.started`, `room.activity`, `room.context_set`, `room.members_changed`,
      `room.continued`, `room.stop_requested`, `room.assignment`, `room.routed`, plus future kinds
    - `actor`: `{kind, id, profile?, display_name?, connection_id?}`; kind ∈ `user|member|gateway|system`
      (unknown kept verbatim, rendered neutral)
    - `authority_epoch`: integer | null
    - `payload`: object (message text at `payload.text`, thread at `payload.thread_id`, files at
      `payload.attachments` for `message.user`)
    - `created_at`: number (Unix seconds)
    - `post`: `{by: string|null}` | optional — only in copies of rooms hosted elsewhere, whose
      message the home posted for a person
  - `cursor`: integer — server resume cursor (diagnostics; iOS advances only over accepted
    events)
  - `latest_seq`: integer (required for a valid page)
  - `has_more`: boolean
  - `authority`: `{gateway_id, epoch}`
- Open path (iOS): `groups.state` → let `latest = room.latest_seq ?? 0`, `window = min(200,
  max_log_limit)` (tail window is 200), `start = max(0, latest - 200)`, fetch
  `groups.log(since_seq=start, limit=window)`, adopt as bounded tail, then poll.
- Poll: every **3 s** while the room screen is visible and the app is in front
  (`AppState+GroupChats.swift:1256-1270`): `groups.log(since_seq=replay.sinceSeq)`; when caught up
  or no fresh events, also `groups.state` to refresh driver status / revision. Gap detection
  (`pageSkipsAhead`, first event seq > cursor+1 or seq ≤ cursor): resync from authoritative state
  + bounded tail; events at/below cursor are dropped; out-of-order pages sorted defensively.
- No client push stream for room logs: polling is the supported mechanism.
- Android gap: needs `GroupRoom`, `GroupMember`, `GroupActor`, `GroupEvent`, `GroupLogPage`,
  `GroupDriverStatus` models and the replay/adopt tail logic; `HermesRpc.call("groups.log", …)`.

---

## 6. Posting messages

### 6a. In a room this Hermes hosts — `groups.send`
**iOS:** `HermesClient.swift:6067-6096`, caller `AppState+GroupChats.swift:1377-1505`, composer
files `GroupRoomFiles.swift:210-380`.

- Params:
  - `room_id`: string
  - `event_id`: string — **client retry key**, minted once per logical message and reused on
    retry; the gateway maps it to server-owned `user:<sha256>` and deduplicates
  - `payload`: `{text: string, thread_id: string}` (`thread_id` required; use `""` for the room's
    main thread unless replying in one); optional `attachments`: array of manifests
    `{attachment_id, kind, name, size, mime}` (from §10d)
- Result: `{event: GroupEvent, accepted: boolean, driver_started: boolean}` (`accepted` defaults
  true; non-throwing means delivered).
- Composer text rules in iOS: `@handle` mentions route; `@file:<path>` lines (from `/room-files`)
  go above the typed text; quoting prefixed text handled in `GroupChatModels.swift:1217-1240`.
- Android gap: none of this exists; needs optimistic row keyed by `event_id`, retry with same id
  on ambiguous failure, and attachment manifest support.

### 6b. In a room hosted elsewhere (a copy) — `POST /rooms/copies/messages`
**Plugin:** `dashboard/api/linked_rooms.py:843-854`; `room_posts.py`.
**iOS:** `RoomPosts.swift:163-215`.

- Query: none (installation-wide).
- Body (max 64 KB):
  - `room_id`: string, required (non-empty, else 400 `bad_room` "Name the room")
  - `event_id`: string, required, 1..64 chars `[A-Za-z0-9._:-]` starting letter/digit — retry
    key; same id again is the same post, a different text under the same id → 409 `event_id_taken`
  - `text`: string (server trims/limits; too long is refused by the home as `too_long`)
- Response: `{"ok":true,"message": {event_id, text, status, seq, error, created_at}}`
  - `status`: `"sending"` (sent to home, not answered yet) | `"posted"` (`seq`: integer ≥ 1) |
    `"refused"` (`error`: `ended` | `not_in` | `too_long` | `too_many` | `unavailable` |
    `bad_post` | newer)
- GET `/rooms/copies/messages?room_id=…`: `{"ok":true,"messages":[…]}`, oldest first, same
  message shape. Missing/empty room_id → 400 `{"detail":"Name the room","code":"bad_room"}`.
- Errors: 400 `bad_room`/`bad_event_id`, 409 `not_in` ("Your agents aren't in that room, so you
  can't post in it"), 409 `event_id_taken`, 504 `timed_out` ("The rooms mailbox didn't answer in
  time; look at the room again in a minute"), 429 `"Too many room requests; try again shortly"`.
- Semantics: post goes to your Hermes, which sends it over the Link to the room's home; the home
  posts it named for you ("Eric: …") and answers `room.posted`; the copy's events then carry
  `post.by` / `Event.post` (whose each message is) and the room's people `posts`/`you` (§11).
  iOS treats 504 as "still on its way", not failure, and keeps polling the message list.
- Android gap: no copies, no posts.

---

## 7. Members, roster edits, people

### 7a. Roster edit on a hosted room — `groups.members.update`
**iOS:** `HermesClient.swift:6033-6049`; caller `AppState+RoomMembers.swift`; gated on
`groups.members.update` + room not a copy + not disbanded.

- Params:
  - `room_id`: string
  - `event_id`: string — idempotency/retry key
  - `expected_revision`: integer — `room.revision` from the last `groups.state` / answer;
    refused when the room changed meanwhile
  - `members`: array — **the whole roster after the change**, kept members' rows exactly as the
    host gave them (`{member_id, profile, handle, display_name?, target?}`), plus any added bot as
    `{member_id: profile, profile, handle, display_name}`.
- Result: `{room: GroupRoom}` (new members + revision). Log gets `room.members_changed`
  (joined/left decode via `GroupEvent.membersChange`); a member added catches up from purpose,
  notes and recent messages on its first turn.
- Refusals: JSON-RPC reason `room_membership_busy` when the room is mid-turn; stale revision
  refused → iOS re-reads the room with `groups.state` and returns the refusal message. Roster
  limits: 2–6 members; a bot's handle must not collide (case-insensitive).
- iOS derives "can remove": local member, room keeps ≥ 2 after; "can add": not seated, in
  `seatable_profiles` (if present), free @handle, room < 6.

### 7b. Who's who in a Linked room — `GET /rooms/people`
**Plugin:** `dashboard/api/linked_rooms.py:655-661`, `room_invites.people` L1341-1410.
**iOS:** `RoomCopies.swift:333-341`, parser `RoomLeave.swift:164-181` (`RoomPeople.people`),
callers `AppState+GroupChats.swift` (`readActiveRoomPeople`).

- Query: `room_id` (string, required — server has no default; iOS always passes it).
- Response (host-side room, i.e. this Hermes hosts it):
  - `ok`: boolean
  - `room_id`: string
  - `home`: `null`
  - `own_hermes`: boolean — every seated Hermes is your own (linked/own peers)
  - `just_me`: array of names — people joined with no agents
  - `members`: array `{member_id, handle, display_name, owner: string|null, status}`
    - `owner`: the person's name for a linked member; `null` for your own
    - `status`: `"in"` (default) | `"left"` | `"removed"`
  - `posts`: array `{event_id, seq, by}` — latest posts the plugin made for linked people on this
    host (attribution for user-message rows: `by` = poster name)
- Response (guest-side room, this Hermes invited):
  - `room_id`, `home`: host's owner name as your Link names them, `you`: what the host calls you
    (`null` if unknown), `own_hermes`: boolean, `members`: same shape with `owner` resolved
    (null for your own agents), no `posts`/`just_me`.
- Live sample (non-existent room): `404 {"detail":"There's no room over Links with that id here","code":"no_room"}`.
- Errors: `404 no_room`, `503 unreadable` (`detail` "This Hermes couldn't read …", 503 from
  `_room_people` mapping? actual mapping: 404 `no_room`, 503 unreadable), 504 `timed_out`,
  429 `"Too many room requests; try again shortly"`.
- Android gap: none. Needed for linked-room member owner chips, just-me rows, post attribution.

---

## 8. Stopping, continuing, disbanding

| Method | Params | Result | iOS | Notes |
|---|---|---|---|---|
| `groups.stop` | `room_id` | `{cancelled: integer}` | `HermesClient.swift:6172-6174`, `AppState+GroupChats.swift:1551-1565` | Durably cancels queued/running work. Offered only when advertised; UI button hidden otherwise. |
| `groups.continue` | `room_id`, `discussion_event_id` | indeterminate | `HermesClient.swift:6051-6056`, `AppState+GroupChats.swift:1571-1590` | Gives a discussion paused at its cap one more round/message budget. Requires `max_continues` in driver status; only when advertised. |
| `groups.disband` | `room_id` | indeterminate | `HermesClient.swift:6166-6168`, `AppState+GroupChats.swift:1714-1725` | Permanently tombstones a hosted room; gateway stops work and revokes peer routes. Requires foundation (`groups.disband`). |

Errors: JSON-RPC errors (e.g. room not found, method missing → hide). A disbanded room closes
every open surface on the next `groups.log`/`groups.state` poll.

---

## 9. Room settings: purpose, notes, who answers — `groups.context`; rules — `/rooms/choices`

### 9a. Room context — `groups.context`
**iOS:** `HermesClient.swift:6011-6031`; model `GroupRoomContext` `GroupChatModels.swift:514-547`;
UI `GroupChatView.swift:2623-3060` (settings sheet).

- Params:
  - `room_id`: string, required
  - `event_id`: string, required — idempotent retry key
  - `purpose`: string (one line; iOS trims/joins whitespace; max 500 chars, client-checked)
  - `notes`: string (shared notes; max 4 KB bytes, client-checked)
  - `routing`: string optional — `"everyone"` | `"lead"` | `"auto"`; omit to keep the room's
    current routing (older hosts / hosts without `routing_modes`)
  - `lead_member_id`: string optional — member id of the lead; empty unless `routing == "lead"`
- Result: `{context: {purpose, notes, routing, lead_member_id}}` — the settings as kept.
- Semantics: lives in the room log as `room.context_set` events; every member reads purpose and
  notes with each message; applies from the next message. The log event payload and
  `groups.state.context` have the same shape; unknown routing strings are kept raw
  (`newerRouting`) and read as `everyone`.
- Errors: JSON-RPC (room not found, stale/denied, method missing). Only offered when
  `groups.context` advertised and `driver_status.roomContext != nil` / `routing_modes` present
  for routing controls.

### 9b. Room choices ("what my agents may do in this room") — `GET` / `PUT /rooms/choices`
**Plugin:** `dashboard/api/linked_rooms.py:100-127`; `room_choices.py`
(`RoomChoices.as_dict` L103-110, `ChoicesStore`).
**iOS:** `RoomChoices.swift` (path L70, GET L86-90, PUT L93-96, parser L120-158), UI
`GroupRoomInfoView.swift:442-620`, callers in `AppState+GroupChats.swift`; capabilities
`room-rules` (+`room-free-busy`, `room-run-work` noted in body/UI).

Choices object (all keys except `run_work` present on this plugin):
  - `tools`: `"talk"` | `"look"` | `"data"` | `"custom"`
  - `custom_tools`: array of strings (tool names when `tools == "custom"`)
  - `share`: `"helps"` | `"ask"` | `"nothing"`
  - `search_chats`: boolean
  - `run_work`: boolean (optional; absent on plugins before 0.137; iOS only sends it when the
    first read included it)
  - `takes_part`: `"joins"` | `"asked"` | `"listens"` (default `"joins"` from older plugins)
  - `daily_limit`: integer 1..500 (default 40)
  - `note`: string (≤1000 code points, client-clipped)

### GET `/rooms/choices`
- Query: optional `room_id`; optional `profile` (default profile omitted).
- With `room_id`: `{"ok":true,"room_id":…,"choices":{…},"saved":bool}` — `saved:false` means the
  room has none of its own and these are the agent's defaults.
- Without `room_id`: `{"ok":true,"defaults":{…},"rooms":{room_id:{"choices":{…},"at":number}}}`.
- Live samples:
```json
{"ok":true,"defaults":{"tools":"talk","custom_tools":[],"share":"ask","search_chats":false,"run_work":false,"takes_part":"joins","daily_limit":40,"note":""},"rooms":{}}
```
```json
{"ok":true,"room_id":"x","choices":{"tools":"talk","custom_tools":[],"share":"ask","search_chats":false,"run_work":false,"takes_part":"joins","daily_limit":40,"note":""},"saved":false}
```

### PUT `/rooms/choices`
- Query: optional `profile`.
- Body (max 16 KB): `{"room_id": string, "choices": {subset of the keys above}}` — only the
  changes; the plugin keeps the rest and fills omitted ones from defaults.
- Response: `{"ok":true,"room_id":…,"choices":{…}}` (no `saved`; after a set the room has its own).
- Errors: 400 `Expected {"room_id": ..., "choices": {...}}`, validation reasons from
  `ChoicesError` (bad `tools`/`share`/`takes_part`, too many custom tools, bad daily limit, note
  too long); 429 `"Too many room choice changes; try again shortly"`.
- Semantics: enforced by the plugin's room rules (`room_rules.py`). In a room this Hermes hosts
  iOS hides `takes_part`/`daily_limit` (its agents always join); shown for rooms hosted elsewhere.
  "Use my data" (`tools == "data"`) is offered when `room-free-busy` is present (else only if
  already chosen). "Run work" only when `run_work` is present in the GET.

### `GET` / `PUT /rooms/defaults` (plugin route; iOS does not call it)
- GET → `{"ok":true,"choices":{…}}`. PUT body `{"choices":{…}}` (no `room_id`) → same shape.
- Live: `{"ok":true,"choices":{"tools":"talk",…}}`.

---

## 10. Files, pictures, boards, attachments

### 10a. Upload a room file — `POST /room-files`
**Plugin:** `dashboard/api/rooms.py:233-260` (`store_room_file` L163-219).
**iOS:** `GroupRoomFiles.swift:8-180`, capability `room-files`.

- Query: optional `profile`.
- Body (max ~66.7 MB JSON = 50 MB file ×4/3 + 64 KB):
  - `name`: string, uploaded filename (sanitized server-side; ≤180 UTF-8 bytes kept, defaults
    `file`)
  - `data_base64`: string, required, base64 of the file (≤ **50 MB**, else 413 "The file is too
    large")
- Response: `{"ok":true,"path":"<abs path>","name":"<stored name>","size":int,"ref_text":"@file:…"}`
  - `ref_text`: the `@file:` reference to put on its own line above the message (path quoted if
    it holds whitespace/brackets/quotes)
  - `path` under `<hermes home>/conduit/room-files/<YYYYMMDD-uuid>/<name>`
- Errors: 400 `Expected a JSON object` / `data_base64 is required` / `data_base64 is not base64`;
  413; 507 `The host is low on disk space`; 429 `Too many file uploads; try again shortly`
  (60/10 min per profile); 400/403 bad profile.
- Semantics: files live per host, swept after 30 days, total cap 2 GB, keep ≥1 GB free. A room
  with other people's agents caps a file at **16 MB** (linked carriage), own rooms 50 MB; iOS
  deduces the cap from whether members include peers (`roomFileCapMegabytes`). iOS sets a 180 s
  minimum timeout and adds ~1 s per 64 KB.

### 10b. Read a stored room file — `GET /room-files/data-url`
**Plugin:** `rooms.py:408-420`, `read_room_file_picture` L358-387.
**iOS:** `GroupRoomFiles.swift:22-47` (readPath), picture/file viewers.

- Query: `path` (string, required — must be a stored room file path; absolute or another host's
  path tail `/conduit/room-files/<upload>/<name>`), optional `profile`.
- Response (no `ok` wrapper): `{"dataUrl":"data:<mime>;base64,…","size":int}`.
  - MIME is sniffed from bytes for JPEG/PNG/GIF/WebP/HEIC/AVIF; other files by name, never a
    picture type the bytes don't back; HTML/JS/SVG/XML become `application/octet-stream`.
- Errors: 400 `path must be a stored room file`; 404 `Not a room file` / `The file is gone`;
  413 `The file is too large to read here` (max 16 MB); 429 `Too many file reads; try again
  shortly` (240/min).
- Capabilities: `room-file-pictures` (pictures, 0.142), `room-file-reads` (any file, 0.143),
  `room-files-linked` (another host's path via local carried copy, 0.149).

### 10c. Room pictures — `/room-images`
**Plugin:** `rooms.py:677-735`; **iOS:** `GroupRoomPictures.swift:10-130`, capability
`room-images`. (Hermes rooms carry no picture; the plugin stores one per room under
`<hermes home>/conduit/room-images/`.)

- `GET /room-images` → `{"ok":true,"revisions":{room_id: rev_string}}`. Live:
  `{"ok":true,"revisions":{}}`. No `profile` (host-wide).
- `GET /room-images/{room_id}` → `{"ok":true,"room_id","rev","mime","data_base64"}`.
  - `room_id` charset `^[A-Za-z0-9._:-]{1,200}$` (400 `Invalid room id`).
  - Live miss: `404 {"detail":"No picture for this room"}`.
- `PUT /room-images/{room_id}` body `{"data_base64": "…"}` (JPEG or PNG only, ≤ 512 KB; iOS
  sends a 256 px square JPEG q0.82) → `{"ok":true,"room_id","rev","mime"}`.
  - Errors: 400 `Expected a JSON object` / `data_base64 is required` / `data_base64 is not base64`;
    413 `The picture is too large`; 415 `The picture must be a JPEG or PNG`; 507; 429 `Too many
    picture changes; try again shortly` (60/10 min host-wide).
- `DELETE /room-images/{room_id}` → `{"ok":true,"removed":bool}`.
- Semantics: `rev` is `"<epoch ms>-<sha256[:12]>"`; clients list revisions and fetch only changed
  pictures. iOS caches pictures on the phone.
- Android gap: none.

### 10d. Hermes-native attachments — `groups.attachment.upload` / `.download`
**iOS:** `HermesClient.swift:6097-6147`, `GroupRoomFiles.swift:184-380`. Capability: method
presence (`groups.attachment.upload` / `groups.attachment.download`); iOS only uses this in rooms
it hosts and **not** in linked rooms (peer routes carry no files).

- `groups.attachment.upload` params: `room_id`, `upload_id` (idempotency key per file),
  `kind` (`image` | `pdf` | `file`), `name`, `mime`, `data_base64`.
  - Result: `{attachment_id, kind, name, size, mime}` (all required).
  - Limits: ≤ **15 MB** per file, ≤ **8** per message, ≤ **25 MB** total per message; iOS
    timeout is at least 180 s, plus base64 bytes / 65 536 s.
- `groups.attachment.download` params: `room_id`, `event_id`, `attachment_id` (optional `size`
  only used for client timeout). Result: `{data_base64, mime}` (iOS builds a data URL).
- A message's `payload.attachments` holds the manifests above (Hermes 0.22.6+); rows render via
  `/conduit-room-attachments/<room>/<attachment>/<name>` parsed by `GroupRoomAttachment.parse`.

### 10e. Boards shown in rooms — `GET /boards/rooms`
**Plugin:** `dashboard/api/boards.py:182-204` (`get_room_boards`); **iOS:** `Conduit/Cards/RoomBoards.swift`
(path L18, `readPath` L27-33), capability `room-boards`.

- Query: `room_id` (string, required — 400 `{"detail":"room_id names the room"}`), `profile`
  (iOS always sends the agent's profile explicitly here).
- Response: `{"boards":[{"profile","at":number,"board":{…}}]}` — **no `ok` field** (live:
  `{"boards":[]}`). `board` is the same rich-board/card shape used by card tools; iOS builds
  `RichBoard` from it and places each board under the first message that agent posted at/after
  `at` (within 15 min + 5 s slack). Unparseable boards are dropped; sorted by `at`.
- Errors: 400 as above; 429 (room-boards limiter).

### 10f. Files in copies / linked rooms
Rooms hosted elsewhere take no file upload (`canAttachRoomFiles` false on copies); linked rooms
carry files as `@file:` refs through `/room-files` (≤16 MB) since Hermes' peer route carries no
attachments. Files sent to a hosted room travel to guests' hosts as carried copies readable via
`/room-files/data-url` (`room-files-linked`).

---

## 11. Linked Rooms: identity, Links, invites, own bots

**Plugin:** `dashboard/api/linked_rooms.py:316-446`; `room_links.py`, `room_own_bots.py`,
`room_own_peers.py`. **iOS:** `RoomLinks.swift` (client L185-370), UI in Settings > Multiplayer /
`RoomLink*` views. All routes installation-wide: **no profile**. Mailbox-waiting calls get iOS's
55 s timeout.

### 11a. `GET /rooms/identity`
- Response: `{"ok":true,"words": null | ["w1","w2","w3","w4"], "crypto": bool}`.
  - `words`: this installation's four fingerprint words (compare in person); null until the
    first invite/accept makes its keys.
  - `crypto`: false on a Hermes without Python `cryptography` (Links impossible).
- Live: `{"ok":true,"words":null,"crypto":true}`.

### 11b. `GET /rooms/links`
- Response:
  - `ok`: boolean
  - `links`: array:
    - `id`: string, `name`: string, `status`: `"waiting"` | `"linked"` | `"unanswered"` (newer
      statuses kept raw), `words`: 4 strings, `created_at`: number
    - `plugin`: string (other side's plugin version; absent before 0.167.4)
    - `behind`: `"theirs"` | `"yours"` | absent (whose plugin needs updating)
    - `own`, `their_own`, `own_link`: booleans (default false; own-link marks, 0.169+)
  - `invites`: array `{id, name, expires_at}` — invites made here and still valid
  - `mailbox`: `{url: string, reading: boolean}` (`reading` false while nothing reads the rooms
    mailbox)
- Live: `{"ok":true,"links":[],"invites":[],"mailbox":{"url":"https://rooms.milim.dev","reading":true}}`.
- Rows without id/name/status/words are skipped by iOS rather than failing the list.

### 11c. `POST /rooms/links/invites` (mailbox wait)
- Body: `{"name": string}` — who the invite is from (1..64 chars).
- Response: `{"ok":true,"url":"conduit://link/<base64url>","invite":{"id","name","expires_at"},"words":[4]}`
  - `url` is also the QR payload; valid for **one accept within 24 h**; never log it.
- Errors: `bad_name`, `bad_invite`, `timed_out` (504), 429 `"Too many link requests; try again
  shortly"` (60/min).

### 11d. `POST /rooms/links/preview`
- Body: `{"url": "conduit://link/…"}`.
- Response: `{"ok":true,"name":string,"words":[4],"mailbox":host string,"expires_at":number,
  "expired":bool,"own":bool,"linked_as":string|null}` — whether it is this Hermes' own invite,
  expired, or already linked (link id); does not wait on the mailbox.

### 11e. `POST /rooms/links` (accept invite; mailbox wait)
- Body: `{"url": "...", "name": "<your name>"}`.
- Response: `{"ok":true,"link": <RoomLink>}` (waiting for the inviter's Hermes to confirm).
- Errors (with `code`): `bad_invite`, `expired`, `invite_used`, `already_linked`, `clock_off`,
  `bad_name`, `own`, `timed_out` (504).

### 11f. `DELETE /rooms/links?link_id=…` (unlink / Block; mailbox wait)
- Response: `{"ok":true,"removed":boolean}` (false if already gone).
- Semantics: unlink is also "Block" from Group Info (`RoomBlock.swift`); the other Hermes drops
  the Link when it reads why; rooms shared with them stop; link again takes a new invite.
  Refused/expired `?link_id` is still a `removed:false` answer, not 400.

### 11g. `DELETE /rooms/links/invites?invite_id=…` (mailbox wait)
- Response: `{"ok":true,"cancelled":boolean}` (false if already used/cancelled/expired).

### 11h. `PUT /rooms/links/own` (capability `room-own-links`; mailbox wait)
- Body: `{"link_id": string, "own": boolean}`. Invalid types → 400 `Expected link_id and own:
  true or false`.
- Response: `{"ok":true,"link": <RoomLink>}`; 404 `not_found` "This Hermes has no such Link".
- Semantics: marks a Link as your own Hermes on both sides; only `own_link` (both sides marked)
  lets a room of your own Hermes run without owner rules.

### 11i. `GET /rooms/own-bots` (capability `room-own-bots`; no profile)
- Response: `{"ok":true,"links":{link_id:{"name":string,"bots":[{"profile","handle",
  "display_name","ready":bool}],"brings":bool}}}`.
- Live: `{"ok":true,"links":{}}`.
- Semantics: bots of your other Hermes as last reported over own Links; `brings` true when the
  other side takes `room.bring` (offered in New Group Chat and a draft's `bring`).

### 11j. `GET` / `PUT /rooms/own-peers` (capability `room-own-peers`; **not surfaced by iOS**)
- `GET` → `{"ok":true,"peers":[{"peer_id": string, "handles": [string], "rooms": [{"room_id",
  "name"}], "own": bool}]}` (marked peers no room names now appear with empty `rooms`/`handles`
  and `own:true`). `PUT` body `{"peer_id": string, "own": bool}` → `{"ok":true,"peer":{…}}`.
- Errors (with `code`): `bad_peer`, `bad_own`, `link_peer` (409), `too_many`, `links_unreadable`
  (500). Android can omit; no iOS UI calls it.

---

## 12. Drafts — rooms hosted with linked people

**Plugin:** `dashboard/api/linked_rooms.py:531-590, 616-652`; `room_invites.py` L164-345,
`_shown_draft` L1302-1339. **iOS:** `RoomDrafts.swift` (client L258-360), `RoomInvite.swift`
(for types), UI New Group Chat.

Draft object (`_shown_draft` / `RoomDraft`):
- `room_id`: string (id kept once the room starts), `name`: string
- `status`: `"waiting"` | `"starting"` | `"started"` | `"ended"` (a waiting draft past
  `expires_at` reads as `ended` with `reason: "lapsed"`)
- `reason`: `null` | `withdrawn` | `lapsed` | `too_few` | `start_failed` | `disbanded`
- `created_at`, `expires_at`, `started_at`: numbers | null
- `agents`: array `{profile, handle, display_name}` — your agents in it
- `people`: array `{link, name, status, just_me, agents:[{member_id,handle,display_name}]}`;
  `status` ∈ `waiting` | `joined` | `declined` (| `left` for just-me who left, plugin 0.167.5+)
- `cut_off`: array of member_id strings (members still in whose Hermes the room can't reach)
- `left`, `removed`: arrays of member_id strings
- `members`: `null` until started | array `{member_id, handle, display_name, owner}`

### `GET /rooms/drafts`
- Response: `{"ok":true,"drafts":[RoomDraft…] (newest first),"starts":{"available":bool,"reason":
  null|"unsupported"}}`.
- Live: `{"ok":true,"drafts":[],"starts":{"available":true,"reason":null}}`.
- iOS lists: waiting/starting drafts and ended drafts until dismissed, except `disbanded` and
  `withdrawn` (`RoomDraft.rows`).

### `POST /rooms/drafts/start`
- Body `{"room_id": string}`. Response `{"ok":true,"draft": RoomDraft}`.
- Errors: 404 `no_draft`, 409 `not_waiting`, 504 `timed_out`. Starts with whoever joined; the
  rest are told it started without them. iOS offers "Start now" only when `canStartNow`
  (waiting, someone hasn't answered, and someone joined or ≥2 of your agents).

### `DELETE /rooms/drafts?room_id=…` (withdraw; mailbox wait)
- Response `{"ok":true,"draft": RoomDraft}`. Errors 404 `no_draft`, 409 `not_waiting`,
  504 `timed_out`. Everyone invited who hasn't declined is told; their Hermes undoes joins.

### `POST /rooms/drafts/remove` (take another person's agent out of a room you host; capability `room-leave`; mailbox wait)
- Body: `{"room_id": string, "member": "<member id or @handle>"}`. (iOS sends the member id.)
- Response: `{"ok":true,"draft": RoomDraft}` (members list updated; member marked removed).
- Errors: 404 `no_draft`/`no_member`, 409 `ended`/`not_started`/`own_agent`/`not_in`,
  504 `timed_out`.

---

## 13. Invites (join card) — rooms others invited this Hermes to

**Plugin:** `linked_rooms.py:592-613, 442-446`; `room_invites.py` `_shown_invite` L1272-1300,
`answer` L350-430, `remove_invite` L430-445. **iOS:** `RoomInvites.swift` (client L231-290),
join card views.

Invite object (`_shown_invite` / `RoomInvite`):
- `room_id`, `link`: strings — key is `"<link>/<room_id>"`
- `from`: string (who invited you, as the Link names them; `""` if unnamed), `name`: room name
- `people`: array of names (other people invited), `agents`: array of objects with `display_name`
  (the host's agents; iOS shows names)
- `slots`: integer (how many of your agents it has places for)
- `expires_at`: number, `removed`: boolean
- `status`: `"waiting"` | `"joined"` | `"declined"` | `"started"` | `"cancelled"` | `"left"` |
  `"ended"` | `"lapsed"` (newer statuses kept raw)
- `reason`: `null` | `withdrawn` | `lapsed` | `too_few` | `start_failed` | `refused` |
  `started_without_you` | `removed` | `disbanded` | `left`
- `joined`: array `{profile, handle, display_name}` — your agents in it
- `gone`: array `{profile, handle, display_name, reason}` — your agents out of it (`left`,
  `removed`, `ended`), or out when it ended; hidden chats stay until deleted (`DELETE /rooms/sessions`)
- `profiles`: array `{profile, choices:{…}}` — profiles that can join, each with its choices for
  the room (last room with the same people, else defaults)
- `just_me`: boolean (joined with no agents), `just_me_offered`: boolean (host's plugin takes it)

### `GET /rooms/invites`
- Response: `{"ok":true,"invites":[RoomInvite…]}` (newest first). Live: `{"ok":true,"invites":[]}`.
- iOS rows: waiting/joined always; started/cancelled/lapsed/ended until `removed` or dismissed.

### `POST /rooms/invites/answer` (mailbox wait)
- Body: `{"link": string, "room_id": string, "agents": [{profile, handle, display_name, choices}],
  "just_me": boolean optional}`.
  - `agents` lists the picked bots with handles (`RoomInviteAgent.body` sends all choices keys);
    for a decline send `agents: []` (empty); `just_me: true` joins with none (requires host
    `just_me_offered`). Joining limits: 1..min(slots, 5).
- Response: `{"ok":true,"invite": RoomInvite}`.
- Errors (with `code`): 404 `no_invite`/`not_linked`, 409 `answered`/`too_few`/`too_many`,
  400 `bad_agents`/`bad_choices`, 410 `lapsed`/`ended`, 503 `home_too_old` (Just me), 504
  `timed_out`. iOS keeps polling `invites` after a 504 ("still sending").

### `POST /rooms/invites/remove` (capability `room-invites-remove`)
- Body: `{"link": string, "room_id": string}`.
- Response: `{"ok":true,"invite": RoomInvite}` with `removed: true`.
- Errors: 404 `no_invite`, 409 `not_finished` ("An invite waiting on an answer or on its room
  can't be removed"). Removes finished invites from every phone; does not wait on the mailbox
  (iOS uses normal timeout).

---

## 14. Copies — rooms hosted elsewhere that this Hermes follows

**Plugin:** `linked_rooms.py:802-864`; `room_copies.py` (`_shown` L810-826, `log` L560-592).
**iOS:** `RoomCopies.swift` (client L196-345).

Copy object (`GET /rooms/copies`, changed-last first):
- `room_id`, `name`, `link`: strings; `from`: host's owner name from the Link (`""` if none)
- `members`: array `{member_id, handle, display_name, owner}` (`owner` null for the host's own)
- `yours`: array `{member_id, profile, handle}` — your agents still in it (empty once out)
- `just_me`: boolean
- `status`: `"started"` | `"left"` | `"ended"` (newer kept raw); `reason`: `disbanded` |
  `removed` | `left` | null
- `started_at`, `ended_at`: number | null
- `state`: object `{working: bool, activity?: [{member_id,status}], routes?: [{member_id,status}],
  ended?: …}` — the copy's driver view; **never includes the home's approvals**. iOS maps
  `routes` → `GroupPeerRoute`, `activity` → `GroupMemberActivity`, `working` → `working`.
- `out`: object `{member_id: "left"|"removed"}` — who left/was removed (0.166+ both sides)
- `last_seq`: integer (last event held), `latest_seq`: integer (home's latest),
  `updated_at`: number
- Live: `{"ok":true,"copies":[]}`.

### `GET /rooms/copies/log`
- Query: `room_id` (string; empty → 400 `{"detail":"Name the room","code":"bad_room"}`),
  `since_seq` (integer, default 0, negative clamped 0), `limit` (integer, default 100, iOS clamps
  1..500 = `room_copies.MAX_LOG_LIMIT`).
- Response: `{"ok":true,"events":[GroupEvent…],"cursor":int,"latest_seq":int,"has_more":bool,
  "authority":{"gateway_id":string,"epoch":int}}` — same page shape as `groups.log`; events may
  carry `post:{by}`. Copy events may have `authority_epoch: null`.
- Errors: 404 `no_copy`, 400 `bad_room`/`bad_since`/`bad_limit`, 504 `timed_out`, 429.

### `DELETE /rooms/copies?room_id=…` (capability `room-forget`)
- Response: `{"ok":true,"room_id":string,"forgotten":boolean}` (`forgotten:false` when no copy
  row existed; the posts are forgotten either way).
- Errors (with `code`): 400 `bad_room` ("Name the room"), 409 `hosted` ("This Hermes hosts that
  room: it keeps no copy of it"), 409 `still_in` ("Your agents are still in that room: leave it
  first"), 503 `unreadable` ("This Hermes can't read its rooms now: try again"), 504 `timed_out`,
  429. iOS only offers Delete when the copy `isOver` (status ended/left) and `room-forget` is
  present.

### `DELETE /rooms/sessions?room_id=…` (per profile; deletes your agents' hidden chats for a room)
- Plugin: `linked_rooms.py:147-155`, `room_cleanup.forget_room`; iOS `RoomCopies.swift:237-245`.
- Query: `room_id` (string), optional `profile`.
- Response: `{"ok":true, …}` (cleanup result; includes `kept` count for chats a turn is still
  finishing in). Errors: 409 when the room is still going here, 429 `"Too many room chat deletes;
  try again shortly"` (10/min).

---

## 15. Leaving / taking agents out

**Plugin:** `linked_rooms.py:629-641`; `room_invites.py` `leave` L448-497, `remove` L283-312.
**iOS:** `RoomLeave.swift` (client L124-175), capability `room-leave`, mailbox wait (55 s).

### `POST /rooms/leave` — your agents leave a room someone else hosts
- Body: `{"link": string, "room_id": string, "agents": [profile…] | null}` — `null` = every agent
  still in; a list = those profiles only (each once, profiles must exist).
- Response: `{"ok":true,"invite": RoomInvite}` (updated: joined→gone, status `left`, or `ended`
  if it was a just-me guest leaving).
- Errors (with `code`): 404 `no_invite`, 409 `not_started` (decline instead)/`not_in`/
  `bad_agents`, 504 `timed_out`. Agents undone locally and the host told (cuts their route off);
  hidden chats stay until `DELETE /rooms/sessions`. iOS treats 504 as "still on its way".

### `POST /rooms/drafts/remove` — see §12 (take a linked person's agent out of a room you host).

### `GET /rooms/people` — see §7b (who left/was removed: member `status`).

---

## 16. How everyone looks — `GET` / `PUT /rooms/looks`

**Plugin:** `linked_rooms.py:670-696`; `room_looks.py` (`put_own` L97-120, `you` L123-126,
`shown` L250-276). **iOS:** `RoomLooks.swift` (model L14-108, upload L110-160, client requests
L230-410), capabilities `room-looks` (PUT/room GET) and `room-looks-you` (GET without room_id).

Look object: `{"picture": base64 JPEG/PNG ≤ 8 KB | null, "color": "#RRGGBB" | null}` — a look
with neither is invalid; iOS ignores color values that don't parse.

### PUT `/rooms/looks`
- Body (max 512 KB): `{"agents": {profile: lookup}, "person": lookup | null}` — send any subset;
  a key sent replaces what was there, one left out stays. `person` null clears your picture.
- Response: `{"ok":true,"looks":{"agents":[sorted profile strings],"person":bool}}`.
- Errors: 400 `bad_looks` (`detail` explains; e.g. "Send agents ({profile: {picture, color}}),
  person ({picture, color} or null), or both; one left out stays as it was"), 504 `timed_out`,
  429. Changed looks propagate to each started room's people over the rooms loop.

### GET `/rooms/looks`
- Without `room_id` (`room-looks-you`): `{"ok":true,"person": look|null}` — your own look as
  your devices last gave it. Live: `{"ok":true,"person":null}`.
- With `room_id`: `{"ok":true,"room_id":string,"members":{member_id: look},"people":[{"name",
  "poster","look":look}],"home":look|null}` — other people's agents by member id; each other
  person (not the host) by Link name `name` and post name `poster`; the host's look in `home`.
  Live (`room_id=x`): `{"ok":true,"room_id":"x","members":{},"people":[],"home":null}`.
- Errors: 504 `timed_out`, 429, 404? (no room_id validation; returns empties).
- Semantics: iOS reads this for the open linked room (`readActiveRoomLooksIfDue`), plus
  `/rooms/people`'s `own_hermes` to draw all-own rooms without owner chips.

---

## 17. Room chats ("Ask your agent about this room") — `GET` / `PUT /rooms/chats`

**Plugin:** `linked_rooms.py:158-195`; `room_chats.py` (`Store.view` L93-99, `open_chat`
L197-215). **iOS:** `RoomChats.swift` (client L24-65, opener L80-230), capability `room-chats`.

- Each profile keeps one private chat per room; each turn there is told which room it's about
  (the agent reads it with its room tool). Nothing written there goes to the room. An agent that
  only listens leaves notes there once the room goes quiet. Group Info's "Ask … about this room"
  and "Wrap Up with …" use it.

### GET `/rooms/chats` (query optional `profile`)
- Response: `{"ok":true,"chats":[{"room_id","chat_id","notes_seq":int}]}`.
- Live: `{"ok":true,"chats":[]}`.

### PUT `/rooms/chats` (query optional `profile`)
- Body (max 4 KB): `{"room_id": string, "chat_id": string}` — `chat_id` is this profile's chat
  about the room from now on (the latest kept; replaces the prior one).
- Response: `{"ok":true,"chat":{"room_id","chat_id","notes_seq":int}}`.
- Errors: 400 `Expected {"room_id": ..., "chat_id": ...}`; 404 `no_room` ("That room isn't one
  your Hermes knows"; from `open_chat`), 400 `invalid`, 503 `unreadable` (`room_chats.ChatsError`
  mapped 404/400/503).
- iOS opener sequence: GET chats → if a kept chat exists try to open it; if gone, create a chat
  in the profile, register it with PUT (using the **stored** id), title it (titles unique per
  profile, " (2)" suffix retries), open; Wrap Up sends the fixed prompt in that chat. Never
  creates a new chat while the kept one may still exist.

---

## 18. Host setup — `GET` / `POST /rooms/setup`

**Plugin:** `linked_rooms.py:874-1024`; `room_setup.py` (`_view` L740-757, `state` L762-768,
`apply` L771-810). **iOS:** `RoomSetup.swift` (client L156-250, `parseState` L202-245), capability
`room-setup`; query `profile` (or `conduit_profile` when `room-dashboard-profiles`).

### GET `/rooms/setup`
- Response (`{"ok":true, …}`):
  - `ready`: boolean — nothing to do, no blockers
  - `needs`: array — what setup would do, in order: `api_server`, `ceiling`, `plugin_tools`,
    `approvals`, `restart`
  - `changes`: array — what is missing/changed: `api_server_key`, `profile_key`,
    `api_server_port`, `api_server_enabled`, `ceiling`, `plugin_tools`, `approvals`
  - `blockers`: array `{code, message}` — e.g. YOLO mode, managed install, standalone profile,
    no free port
  - `profile`: string (resolved profile name)
  - `api_server`: `{enabled, key_set, profile_key_set, address: string, running, error: string|null}`
    (`address` required; the key itself never leaves the host)
  - `ceiling`: array of toolset ids rooms may use
  - `choices`: array `{id, label, description, lookup: bool, never: [tool names]}`
  - `mcp_servers`: array of strings (profile MCP servers the ceiling names)
  - `mcp_choices`: array `{id: string}` (enabled MCP servers the ceiling can name)
  - `approvals`: string | null (`manual` | `smart` | `off`, the profile's approval mode)
  - `policy`: object (profile's room policy; iOS ignores it)
- Live sample (truncated): `{"ok":true,"ready":false,"needs":["ceiling","plugin_tools"],"blockers":[],"profile":"default","api_server":{"enabled":true,"key_set":true,"profile_key_set":true,"address":"0.0.0.0:8642","running":true,"error":null},"changes":["ceiling","plugin_tools"],"ceiling":["session_search","vision","web","x_search"],"choices":[{"id":"web","label":"Web Search & Scraping","description":"web_search, web_extract","lookup":true,"never":[]},…]}`

### POST `/rooms/setup`
- Body (max 8 KB): `{"interrupt": boolean (required if present; default false), "ceiling": [toolset
  ids] optional, "mcp_servers": [names] optional}` — omitted `ceiling`/`mcp_servers` keep the
  saved ones; a listed toolset must exist, listed MCP servers must be enabled on the profile.
- Response: same state object + `changed`: array of names it changed + `restart` (only when
  `restart` ∈ needs): `{started: bool, busy: bool, error: string|null}`.
  - `busy: true` while chats run on the gateway; `interrupt:true` forces the restart.
  - `error` may be: "This Hermes can't restart its gateway from here; restart it on the host
    (hermes gateway restart)"; "The gateway didn't restart (this Hermes' log says why); restore
    …"; or the plugin-host variant ("Hermes runs this profile's plugins apart from its
    dashboard, …; restart it on the host …, or update Conduit").
- Errors (with `code`, `_store_refusal`): `bad_request` (400; `Expected {"ceiling": [...],
  "mcp_servers": [...], "interrupt": false}` or `interrupt is true or false`), `bad_ceiling`
  (400), `bad_mcp_servers` (400), `bad_config` (409), `unsupported` (501 "This Hermes is missing
  what Linked Rooms setup needs; update Hermes"), blocker refusals 409 before any write (codes
  `yolo`, `managed`, `standalone_profile`, `no_port`); 429 `"Too many setup changes; try again
  in a few minutes"` (6/10 min) and `"Too many setup checks; try again shortly"` (30/min on GET).
- Android gap: none; setup is Settings > Multiplayer only (no room list dependency). Lowest
  priority for Android parity.

---

## 19. Approvals

There are two distinct approval surfaces:

### 19a. Hosted room: member approvals from `groups.state` → answer with `groups.approve`
**iOS:** `HermesClient.swift:6176-6200` (params L6181-6190), pending row model
`GroupPendingApproval` (`GroupChatModels.swift:550-590`), caller `AppState+GroupChats.swift:1651+`.

- `groups.state` → `driver_status.pending_actions` rows with `kind: "approval"` (shape in §5a).
  A member turn has no attached client, so this row is the **only** way to see it.
- `groups.approve` params:
  - `room_id`, `member_id`, `task_id`, `execution_generation`: from the pending row
  - `request_id`: from the row (top-level or `approval.request_id`)
  - `choice`: `"once"` | `"deny"` only (rooms answer once or deny)
- Result: `{result: {resolved: integer}}` — `resolved == 0` means the request settled elsewhere
  (gateway answered but resolved nothing → iOS returns false); a peer member's receipt has no
  count and counts as delivered. Only offered when `groups.approve` advertised.
- Errors: JSON-RPC (stale request refused, room not found, method missing).

### 19b. Rooms hosted elsewhere: your agents' approvals via plugin
**Plugin:** `linked_rooms.py:699-767`; `room_approvals.py` `waiting` L66-89, `answer` L91-115.
**iOS:** `RoomApprovals.swift` (model L15-42, client L80-140), capability `room-approvals`;
polled every few seconds while Group Chats shows (60/min limiter).

#### GET `/rooms/approvals` (no profile; installation-wide)
- Response: `{"ok":true,"approvals":[…]}` oldest turn first:
  - `run_id`: string, `request_id`: string (required — rows lacking either are dropped)
  - `room_id`: string?, `room`: string? (room name), `link`: string?, `from`: string? (host name)
  - `agent`: `{profile?, handle? (handle in the room), display_name?}`
  - `session_key`: string? — the session its "Approval needed" notification names
  - `description`: string, `command`: string
  - `choices`: `["once","deny"]` (filtered; default both)
- Live: `{"ok":true,"approvals":[]}`.
- Errors: 504 → plugin returns 503 `{"detail":"This Hermes' API server didn't answer in time;
  check that its gateway runs","code":"api_server"}`; 429 `"Too many approval requests; try
  again shortly"`. Reads go through this Hermes' own API server, never the room's home;
  each read waits up to 10 s, route total 30 s.

#### POST `/rooms/approvals/answer` (no profile; mailbox? no — runs in approvals pool, 35 s iOS timeout)
- Body (max 8 KB): `{"run_id": string, "request_id": string, "choice": "once" | "deny"}`.
- Response: `{"ok":true,"approval":{"run_id","request_id","choice"}}`.
- Errors (with `code`): 400 `bad_choice` ("A room turn's approval is answered once or deny") /
  `bad_request` ("That isn't an approval's request id"); 404 `no_approval` ("None of your agents'
  turns in a room elsewhere waits for that approval here"); 409 `not_pending` / `refused`;
  503 `api_server`; 504 answer timeout; 429.
- Semantics: answers with a grant made for this answer alone, through this Hermes' API server.
  While a room is open, a room's own pending approvals answer via `groups.approve`;
  `/rooms/approvals` only covers turns running on your Hermes for rooms hosted elsewhere.

---

## 20. Cross-cutting Android implementation notes

1. **Two clients, one view model**: put `groups.*` RPC calls behind a new `ConduitRooms` (or
   `GroupChatsClient`) wrapping `HermesRpc.call(…, timeoutMs)`, and REST calls on `HermesApi`
   with the `ConduitExtras` pattern (path prefix `/api/plugins/conduit_push`, capability `has`,
   swallow 404/405/501 into "unavailable"). Both need the authenticated instances created in
   `ConduitViewModel.connect()` (L746-751); expose them to a repository/VM method rather than
   calling them inside composables.
2. **Room state machine** (mirror iOS `AppState+GroupChats`/`GroupRoomReplay`):
   `capabilities` → `rooms: List<GroupRoom>` (page walk via `next_offset`, stop at 10 pages) →
   open room: `groups.state` (include_disbanded=true) + bounded tail `groups.log` (window
   `min(200, max_log_limit)`, `since_seq = max(0, latest_seq - window)`) → poll every 3 s while
   room visible & app foregrounded (log delta; when caught up also state for driver status and
   `room.revision`). Gap → resync from state+tail; seq at/below cursor dropped; disbanded room
   (tombstone via `state` or not-found) closes the screen and refreshes the list. Skip polling
   when backgrounded.
3. **Event decoding**: keep `kind` raw, tolerate unknown `actor.kind` and unknown payload keys;
   `GroupEvent` optional/nullable `authority_epoch`, `post.by`; `GroupMember` preserves unknown
   fields and uses `member_id` → `profile` → `handle` as identity key (never `display_name`).
   Drop a row missing `room_id`/`seq` (event) or `room_id` (room) instead of throwing.
4. **Capability gating tables**: §1 table; each feature hides its entry when its cap is missing
   from `state.capabilities` or when the plugin flips `available=false` after `404 Plugin not
   found`. `groups.*` features gate on `groupCapabilities.methods` (refresh after reconnect;
   clear on disconnect, like `capabilities = emptySet()` at `ConduitViewModel.kt:830`).
   `room-free-busy` / `room-run-work` toggle individual controls inside `/rooms/choices`.
5. **Timeouts**: mailbox-waiting REST calls (link invite/accept/unlink/cancel, `PUT
   /rooms/links/own`, draft create/withdraw, invite answer, leave, drafts/remove, copies/messages
   POST) need ≥ **55 s**. `/rooms/approvals/answer` gets 35 s; file uploads
   `max(180 s, bodyBytes/64 s)`; `/rooms/setup` POST can restart the gateway — give it 60 s+.
   `groups.*` default 30 s is fine except `groups.attachment.upload/download` (≥180 s).
6. **Error surfaces**: show plugin `detail` verbatim for 4xx refusals (they are human-written);
   `code` drives branching (`timed_out` → "still on its way", keep polling; `no_invite`/`answered`
   → refresh invites; `not_in`/`ended` → disable composer; `no_copy` → drop copy).
   Android `HermesApi` throws `ApiException(status, body.take(300))`; use `apiErrorDetail(e)` for
   `detail` and parse the JSON body for `code` (existing pattern in `ConduitExtras.feedMutate`).
7. **Room list composition** (iOS `GroupChatView`): approvals first, then invites + drafts
   (waiting/starting/ended), then copies, then hosted rooms (`groups.list`). Rows from several
   endpoints share `room_id`; a started draft appears in `groups.list` under the same id (do not
   render it twice — prefer the `groups.list` row once status is `started`). Copies render with
   "Hosted by X" framing and read-only composer unless `room-posts` is present and the copy is
   not over; room hosted by this Hermes uses `groups.send`; copy uses `POST /rooms/copies/messages`.
8. **New Group Chat**: ≥2 own bots (or 1 bot + linked people, or bots of one own other Hermes
   with no other people) → own-bots-only uses `groups.create` (client-minted `conduit-<uuid>` id,
   reused on retry); with linked people → `POST /rooms/drafts` with `agents` choices null and
   `links` (plus optional `bring` when `room-own-bots`). Group info/settings sheets:
   - purpose/notes/who answers (`groups.context`) + members (`groups.members.update`) for hosted
     rooms, gated on method support;
   - room choices (`/rooms/choices`) for both hosted and linked rooms;
   - room picture (`PUT /room-images/{id}`), room looks (`PUT/GET /rooms/looks`), Ask-your-agent
     chats (`/rooms/chats`), Block/Unlink (`DELETE /rooms/links`), settings for linked rooms.
9. **Files**: composer staging uploads to `POST /room-files`, gets `ref_text`, prepends those
   `@file:` lines above text on `groups.send` (linked rooms ≤16 MB; own-hosted rooms ≤50 MB; or
   Hermes-native `groups.attachment.upload` when advertised and the room has no peers/copy).
   Stored pictures/files read via `GET /room-files/data-url?path=…` (cache by path; only read
   paths recognized as stored room files). Room pictures cache by `rev` from `GET /room-images`.
10. **No `.kt` changes made**: this document is the contract only; Android files are unchanged.
    There is currently no group-chat/rooms code in the Android repo to extend; everything above
    is net-new (`model/Rooms.kt`, `net/ConduitRooms.kt`, `ui/Rooms.kt`, state flags in
    `ConduitUiState`, `openRooms()/openRoom()` in `ConduitViewModel`, menu entry in `ConduitApp`).

---

## 21. Appendix — plugin room routes not surfaced by iOS today

| Route | Capability | Notes |
|---|---|---|
| `GET /rooms/defaults`, `PUT /rooms/defaults` | `room-rules` | Global default choices; iOS only reads/writes per-room choices. Body `{"choices":{…}}`. |
| `GET /rooms/own-peers`, `PUT /rooms/own-peers` | `room-own-peers` | Marks a Hermes peer as your own for hosted rooms; no iOS client/UI. |
| `DELETE /rooms/copies` response `forgotten` | `room-forget` | iOS only checks `ok`. |
| `groups.rename`, `groups.retry`, `groups.discard`, `groups.peer.register/invite/revoke` | gateway methods | Advertised by `/capabilities`; iOS has no call/UI. |

Also present in the plugin but unrelated to Group Chats: `GET /api/plugins/conduit_push/boards/rooms` is
covered in §10e; the room planner/cutoff/wakeups guards in `dashboard/api/rooms.py:738-837` run
server-side only (no routes).
