# Conduit Push — Tasks/Kanban + Feeds/Inbox API Contract (Android)

Source of truth: plugin `/home/snotacus/.hermes/plugins/conduit_push` (installed **v0.290.2**,
capabilities probed 2026-12-17), Hermes' own Kanban dashboard plugin
`~/.hermes/hermes-agent/plugins/kanban/dashboard/plugin_api.py` (manifest `plugins/kanban/dashboard/manifest.json`
v1.0.0, hermes-agent checkout `3b42157858`), the Hermes gateway WS contract
(`~/.hermes/hermes-agent/apps/shared/src/gateway-contract.generated.ts`,
`tui_gateway/contracts/canonical.py`), and iOS app `/home/snotacus/src/hermes-conduit`.
All routes are mounted under one of two prefixes:

```
https://<dashboard>/api/plugins/conduit_push/<path>    # feeds, chat-kanban-tasks
https://<dashboard>/api/plugins/kanban/<path>          # the Tasks board itself
```

Live samples below were captured from `https://hermes-web.gophernuttz.us` with a dashboard
password-login cookie on 2026-12-17. They are illustrative and truncated; field shapes are exact.
Only safe GETs were probed; no state was changed.

---

## 1. Conventions for every route

### Auth (same as the rest of the dashboard)
- Sign in once with `POST /auth/password-login`:
  `{"provider":"basic","username":"<user>","password":"<pass>"}` → `200 {"ok":true,"next":"/"}`,
  setting the dashboard session cookie. Send that cookie on every plugin and kanban request.
- `HermesApi` (`app/src/main/java/app/hermesconduit/net/HermesApi.kt`) already has an in-memory
  `CookieJar`, `loginPassword(...)` (L81-97), `mintTicket()` (`POST /api/auth/ws-ticket`, L99-112),
  and adds `X-Conduit-Client: android` plus optional `Authorization: Bearer *** (L76-79).
  Reuse the same `HermesApi` instance that signed in; a new instance loses the in-memory cookie.
- JSON REST helpers today: `get` (L129), `post` (L134), `put` (L139), `delete` (L144),
  `getText` (L150), `getBinary` (L164). **There is no `patch` helper** — Kanban and Feeds both
  need PATCH.
- All plugin routes answer with `Cache-Control: no-store`. Kanban plugin routes do not set it.

### Two namespaces, different gating
- **conduit_push** routes are capability-gated by `GET /api/plugins/conduit_push/capabilities`
  (`{"ok":true,"version":"0.290.2","capabilities":[...]}` — live probe returned 188 entries).
  Both `feeds` and `chat-kanban-tasks` are present on the host:
  - `feeds` → `/feeds*` (Inbox feeds).
  - `chat-kanban-tasks` → `GET /sessions/kanban-tasks` (tasks a chat handed to the board).
- **kanban** routes live under `/api/plugins/kanban/` and belong to Hermes' built-in Kanban
  dashboard plugin (manifest v1.0.0). They have **no** conduit_push capability string and no
  `/capabilities` route of their own; iOS treats transport/404/405/501 as "unavailable" and
  simply stops showing Tasks. On the live host all probed kanban GETs answered `200`.
  A `404` with `{"detail":"Plugin not found"}` on a conduit_push path still means "plugin off
  for this profile".

### Profile scoping
- **conduit_push / feeds**: per-profile. Default profile: omit `profile` entirely. Named profile:
  `?profile=<urlencoded>` (iOS sends it explicitly on every feeds request via
  `DashboardPath.withExplicitProfile`, `Feeds.swift:414-421`). `?conduit_profile=` is the
  accepted alias on dashboard-process routes (`core.py`). The default Android app only speaks
  to the default profile, so omit the parameter.
- **conduit_push / sessions/kanban-tasks**: same profile rules as every other chat-extra route.
- **kanban**: intentionally **shared, cross-profile**. `hermes_cli/kanban_db.py` anchors boards
  at the shared Hermes root; iOS passes **no** `profile` query parameter and explicitly warns
  that switching UI profile must not reload or re-scope Kanban (`KanbanService.swift:85-97`).

### JSON and errors
- conduit_push success bodies are JSON objects with `"ok": true` (Kanban plugin responses are
  **not** wrapped in `ok`; some mutation routes return `{"deleted":true,...}` or
  `{"results":[...]}`).
- conduit_push errors: `{"detail":"...","code":"<machine word>"}` for `FeedError` refusals
  (`feeds.py:309-314`, e.g. `malformed`, `not_found`, `gone`, `unauthorized`, `too_many`,
  `too_large`, `unreadable`), otherwise FastAPI `{"detail":"..."}` with
  `400/403/404/405/409/410/413/422/429/501/503/504`.
- Kanban errors: FastAPI `{"detail":"..."}`. Pydantic body validation is `422`; domain refusals
  are `400`, missing board/task/run/attachment `404`, refused transitions/claims `409`, unexpected
  `500 "<prefix>: <exc>"`. Some routes answer **HTTP 200 with `{"ok":false,"reason":"..."}`** —
  `specify`, `decompose`, `describe-auto`, `estimate` — and that `ok:false` is a semantic refusal
  to display verbatim, not an HTTP error.
- Booleans are real JSON booleans; numbers are JSON numbers. **Times differ by plugin**:
  conduit_push uses Unix epoch **seconds as floats** (`at`, `created`, `updated`,
  `old_token_until`, `up_to`); Kanban uses Unix epoch **seconds as integers** (`created_at`,
  `started_at`, `completed_at`, `now`, `checked_at`, `latest_event_id`, event ids).
- `null` is meaningful (`assignee`, `completed_at`, `error`, `latest`, `next`, `old_token_until`,
  `path`, `progress`, `current_run_started_at`, report `feed_name` on a deleted feed); keep
  nullable types, do not coerce null to `""`.
- Unknown fields must be ignored (iOS parses dictionaries; Android should keep
  `Json { ignoreUnknownKeys = true }`).

### Capability gate summary

| Feature | Plugin / gate | Routes |
|---|---|---|
| Inbox feeds | conduit_push `feeds` | `GET/POST /feeds`, `GET/PUT /feeds/listener`, `GET /feeds/reports`, `GET /feeds/reports/{id}`, `POST /feeds/reports/mark`, `POST /feeds/reports/read-all`, `PATCH /feeds/{id}`, `POST /feeds/{id}/rotate`, `DELETE /feeds/{id}` |
| Chat Kanban tasks line | conduit_push `chat-kanban-tasks` | `GET /sessions/kanban-tasks?session_id=` (also §15 of `CONTRACT_CHAT_EXTRAS.md`) |
| Tasks board, task mutations, board admin, live events | `/api/plugins/kanban/*` (no conduit_push cap) | see §4 |
| Feed sender endpoint (scripts) | feed listener on its own port, Bearer token | `POST /p/<profile>/feeds/<feed_id>`, `GET /health` |
| Scheduled-job Inbox (optional) | gateway JSON-RPC `inbox.list` / `inbox.read` | live host answered `-32601` on 2026-12-17; see §8 |

### Android transport status (what Android has today)
- `ConduitViewModel.connect()` (L653-707) constructs `HermesApi`, logs in, creates
  `ConduitExtras(api)` + `ConduitSurfaces(api, extrasClient)`, opens `HermesRpc` (`/api/ws`), then
  calls `extrasClient.loadCapabilities()` (L699-700) and stores `capabilities` in
  `ConduitUiState` (L268).
- `ConduitExtras` (`net/ConduitExtras.kt`) is the REST client for
  `/api/plugins/conduit_push` chat extras: `BASE` hardcoded to `/api/plugins/conduit_push` (L332),
  `has(cap)` capability gate, `call {}` that swallows errors and flips `available=false` on
  `404 Plugin not found` (L88-99). It has **no** feeds methods and no kanban methods.
- `model/Extras.kt` has done marks, previews, mute, live steps/work, usage, baseline, reply
  speeds, predictions, history page. It has **no** feed or kanban models.
- `ui/ConduitApp.kt` is a single-activity state switch (L142-159: `showCron`, `showMcp`,
  `showProfiles`, ..., `showArts`, `showPages`, `showWorkspace`, `showLocalLive`, `showVoice`,
  `showSettings`, `showProjects`, `ChatScreen`, `SessionsScreen`). The overflow menu in
  `SessionsScreen` (L262-340) conditionally adds entries by capability (e.g. `pages` L303-310,
  `workspace-files`/`workspace-git`/`review-changes` L312-320, `terminals` L323-328,
  `local-live` L330-334). There is **no Tasks or Inbox screen**.
- `HermesApi.wsUrl` (L69-72) hardcodes `/api/ws`; there is no helper for an arbitrary WS path
  (`/api/plugins/kanban/events`), and no multipart upload helper (Kanban attachments).

---

## 2. Kanban plugin — shared conventions (`/api/plugins/kanban`)

- **Board scope**: every board/task route accepts an optional query `board=<slug>`.
  - Omit it to use the dashboard's current board (server-side `current` pointer).
  - Send it explicitly for any board other than the current one; iOS always sends it once a
    board is selected (`KanbanService.swift:554-566`) and warns that a silently dropped `board`
    parameter would retarget a write at the wrong board.
  - Unknown slug → `404 {"detail":"board 'x' does not exist"}`; archived board →
    `404 {"detail":"board 'x' is archived"}`; malformed slug → `400`.
- **Path ids** (`task_id`, board slug, profile name) must be URL-encoded. iOS rejects `.` / `..`
  path segments before sending (`KanbanService.swift:582-590`); do the same.
- **Task ordering** on the board: queue columns keep dispatch order (priority DESC, created_at
  ASC); `done` is sorted `completed_at DESC NULLS LAST, id DESC`.
- **Task object** (`asdict(Task)` from `hermes_cli/kanban_db.py:594-670` plus chat_tasks/board
  enrichments):

  | Field | Type | Notes |
  |---|---|---|
  | `id`, `title`, `status` | string | `id` like `t_ef9caef4`; status one of `triage`, `todo`, `scheduled`, `ready`, `running`, `blocked`, `review`, `done` (or `archived`) |
  | `body` | string \| null | Markdown |
  | `assignee` | string \| null | profile name |
  | `priority` | int | default 0; higher dispatches first |
  | `created_by` | string \| null | `"user"`, `"dashboard"`, `"conduit"`, worker id |
  | `created_at`, `started_at`, `completed_at` | int \| null | epoch seconds |
  | `workspace_kind` | string | `scratch`, `dir`, `worktree` |
  | `workspace_path` | string \| null | absolute host path |
  | `claim_lock`, `claim_expires` | string \| null, int \| null | live claim |
  | `tenant` | string \| null | |
  | `branch_name`, `project_id` | string \| null | |
  | `result` | string \| null | final answer/handoff |
  | `idempotency_key` | string \| null | |
  | `consecutive_failures` | int | |
  | `worker_pid` | int \| null | |
  | `last_failure_error` | string \| null | |
  | `max_runtime_seconds` | int \| null | |
  | `last_heartbeat_at` | int \| null | |
  | `current_run_id` | int \| null | |
  | `workflow_template_id`, `current_step_key` | string \| null | null on default workflow |
  | `skills` | array \| null | `null` = profile defaults, `[]` = explicitly none |
  | `model_override`, `provider_override` | string \| null | |
  | `reasoning_effort` | string \| null | `"none"` is a real value; `null` inherits profile |
  | `max_retries` | int \| null | |
  | `goal_mode` | bool | |
  | `goal_max_turns` | int \| null | |
  | `session_id` | string \| null | originating chat (stamped by `kanban_create`; enables `chat-kanban-tasks`) |
  | `block_kind` | string \| null | `needs_input`, `dependency`, `capability`, `transient`, or null |
  | `block_recurrences` | int | unblock-loop counter |
  | `completion_contract` | string \| null | e.g. `"local-only"` |
  | `age` | object | `{created_age_seconds:number\|null, started_age_seconds:number\|null, time_to_complete_seconds:number\|null}` (server-derived, from `GET /board` and `GET /tasks/{id}`) |
  | `latest_summary` | string \| null | **board**: truncated to 200 chars; **detail**: full text; **create/patch echo**: absent unless added |
  | `current_run_started_at` | int \| null | start of current run (not first-ever start) |

  Board rows (`GET /board`) additionally carry:
  - `link_counts`: `{parents:int, children:int}` (always present on board rows)
  - `comment_count`: int
  - `progress`: `{done:int, total:int}` \| null (null when the task has no children)
  - `warnings`: `{count:int, kinds:{kind:int}, latest_at:int, highest_severity:string|null}` \| null
    (only when active diagnostics exist)
  - `diagnostics`: array of diagnostic objects (only when active diagnostics exist)

  Detail rows (`GET /tasks/{id}`) additionally carry `diagnostics` and `warnings` when active,
  but **not** `link_counts`, `comment_count`, or `progress` (those live at the top level of the
  detail response as `links`, comments, etc.). iOS keeps those fields optional for this reason.

- **Run object** (`asdict(Run)`): `id:int`, `task_id:str`, `profile:str|null`, `step_key:str|null`,
  `status:str`, `claim_lock:str|null`, `claim_expires:int|null`, `worker_pid:int|null`,
  `max_runtime_seconds:int|null`, `last_heartbeat_at:int|null`, `started_at:int`,
  `ended_at:int|null`, `outcome:str|null`, `summary:str|null`, `metadata:object|null`,
  `error:str|null`.

---

## 3. Kanban reads

### 3.1 Boards list — `GET /api/plugins/kanban/boards`
**Plugin:** `plugins/kanban/dashboard/plugin_api.py:1411-1428`.
**iOS:** `KanbanService.fetchBoards()` L129; model `KanbanBoardsResponse` (`KanbanModels.swift:456-480`),
`KanbanBoardMetadata` (L387-454); kept answer route `KanbanService.swift:106`; store `KanbanStore.swift:301`.

- Query: optional `include_archived` (`true`/`false`, default false).
- Response:
  - `boards`: array of board metadata:
    - `slug`: string (required; blank/missing rows should be dropped client-side)
    - `name`, `description`, `icon`, `color`: string \| null
    - `default_workdir`: string \| null (host absolute path)
    - `project_id`: string \| null
    - `created_at`: int \| null
    - `archived`: bool
    - `db_path`: string (host absolute path; display never needed)
    - `is_current`: bool
    - `counts`: object mapping status → int (`{}` for an empty board)
    - `total`: int (live cards only; excludes `archived` tasks)
    - `default_workspace_kind`: `"scratch"` \| `"dir"` \| `"worktree"`
    - `project_name`: string \| null
  - `current`: string (active board slug)
- Live sample:
```json
{"boards":[{"slug":"default","name":"Default","description":"","icon":"","color":"","default_workdir":null,"project_id":null,"created_at":null,"archived":false,"db_path":"/home/snotacus/.hermes/kanban.db","is_current":true,"counts":{},"total":0,"default_workspace_kind":"scratch","project_name":null},{"slug":"candledesk","name":"Candledesk","description":"","icon":"","color":"","default_workdir":null,"project_id":null,"created_at":1796174879,"archived":false,"db_path":"/home/snotacus/.hermes/kanban/boards/candledesk/kanban.db","is_current":false,"counts":{"archived":4,"done":14},"total":14,"default_workspace_kind":"scratch","project_name":null}],"current":"default"}
```

### 3.2 Board snapshot — `GET /api/plugins/kanban/board`
**Plugin:** `plugin_api.py:288-376`.
**iOS:** `KanbanService.fetchBoard(slug:includeArchived:)` L131-138; `KanbanBoard` / `KanbanColumn`
(`KanbanModels.swift:336-385`); store `KanbanStore.swift:319-328`; polled by `KanbanViews.swift:1051-1090`.

- Query: `board` (slug, optional), `tenant` (optional filter), `include_archived` (bool, default
  false; adds an `archived` column), `workflow_template_id`, `current_step_key` (optional filters).
- Response:
  - `columns`: array, always the 8 default lanes in order — `triage`, `todo`, `scheduled`, `ready`,
    `running`, `blocked`, `review`, `done` (plus `archived` when `include_archived=true`) — each
    `{"name":string,"tasks":[Task ...]}`. A task with an unknown status is bucketed into `todo`.
  - `tenants`: array of strings (distinct non-null tenants, sorted)
  - `assignees`: array of **strings** (known assignee profile names; note `GET /assignees` returns
    objects instead — see §3.3)
  - `latest_event_id`: int (watermark for the `/events` WS; 0 on a fresh board)
  - `now`: int (server clock, seconds; iOS intentionally ignores it so an unchanged poll does not
    redraw)
- Live sample (`GET /board?board=candledesk`, task body/result trimmed):
```json
{"columns":[{"name":"triage","tasks":[]},{"name":"todo","tasks":[]},{"name":"scheduled","tasks":[]},{"name":"ready","tasks":[]},{"name":"running","tasks":[]},{"name":"blocked","tasks":[]},{"name":"review","tasks":[]},{"name":"done","tasks":[{"id":"t_ef9caef4","title":"AUDIT · SOL/USD (rerun)","body":"# AUDIT — SOL/USD on kraken · 1h\n…","assignee":"audit","status":"done","priority":0,"created_by":"user","created_at":1796442132,"started_at":1796442135,"completed_at":1796442299,"workspace_kind":"dir","workspace_path":"/home/snotacus/.hermes/trading","claim_lock":null,"claim_expires":null,"tenant":null,"branch_name":null,"project_id":null,"result":"Audit written to briefs/out/audit-2026-12-05.md …","idempotency_key":null,"consecutive_failures":0,"worker_pid":null,"last_failure_error":null,"max_runtime_seconds":null,"last_heartbeat_at":1796442261,"current_run_id":null,"workflow_template_id":null,"current_step_key":null,"skills":null,"model_override":null,"provider_override":null,"reasoning_effort":null,"max_retries":null,"goal_mode":false,"goal_max_turns":null,"session_id":null,"block_kind":null,"block_recurrences":0,"completion_contract":"local-only","age":{"created_age_seconds":1060103,"started_age_seconds":1060100,"time_to_complete_seconds":164},"latest_summary":"Audited the SOL/USD kraken 1h run: wrote briefs/out/audit-2026-12-05.md with four findings …","current_run_started_at":null,"link_counts":{"parents":0,"children":0},"comment_count":0,"progress":null}]}],"tenants":[],"assignees":["analyst","audit","default","scout","ta","trader"],"latest_event_id":0,"now":1797502228}
```
  Empty current board (`GET /board`) sample: all 8 columns empty, `assignees` as above,
  `latest_event_id:0`.
- Board snapshot is the **authoritative** state. Every mutation / WS event is followed by a
  `GET /board` re-read (iOS `KanbanStore.refreshFromEvent` L1099-1126; poll fallback 8 s, 60 s
  while the events stream is healthy, `KanbanViews.swift:3-41`).

### 3.3 Workflow, stats, assignees, config
**iOS:** `KanbanService` does not call `/workflow`; lane labels come from
`KanbanStatusPresentation` (`KanbanV2Support.swift:427+`). `/stats` and `/assignees` are read by
Conduit's SwiftUI/composer paths; writer/reader of `/assignees` response objects is in
`KanbanTaskComposerView.swift`.

- `GET /api/plugins/kanban/workflow` → no `board` param. Response:
  - `columns`: `[{"key":string,"label":string,"icon":string,"drag_target":bool}]` in lane order
  - `manual`: object mapping current status → array of allowed manual target statuses
  - `archived`: `"archived"`
  - Live sample:
```json
{"columns":[{"key":"triage","label":"Triage","icon":"◇","drag_target":true},{"key":"todo","label":"Todo","icon":"◻","drag_target":true},{"key":"scheduled","label":"Scheduled","icon":"⏱","drag_target":false},{"key":"ready","label":"Ready","icon":"▶","drag_target":true},{"key":"running","label":"Running","icon":"●","drag_target":false},{"key":"blocked","label":"Blocked","icon":"⊘","drag_target":true},{"key":"review","label":"Review","icon":"◎","drag_target":false},{"key":"done","label":"Done","icon":"✓","drag_target":true}],"manual":{"triage":["ready","todo"],"todo":["ready","scheduled","triage"],"scheduled":["ready","todo","triage"],"ready":["blocked","done","review","scheduled","todo","triage"],"running":["blocked","done","ready","review","scheduled","todo","triage"],"blocked":["done","ready","scheduled","todo","triage"],"review":["done","ready","todo","triage"],"done":["ready","todo","triage"],"archived":["ready","todo","triage"]},"archived":"archived"}
```
- `GET /api/plugins/kanban/stats?board=` → `by_status:{status:int}`, `by_assignee:{assignee:{status:int}}`,
  `oldest_ready_age_seconds:number|null`, `now:int`.
  Live sample (`candledesk`): `{"by_status":{"done":14},"by_assignee":{"analyst":{"done":3},"audit":{"done":2},"scout":{"done":3},"ta":{"done":3},"trader":{"done":3}},"oldest_ready_age_seconds":null,"now":1797502235}`.
- `GET /api/plugins/kanban/assignees?board=` → `assignees:[{"name":string,"on_disk":bool,"counts":{status:int}}]`.
  Live sample (`candledesk`): `{"assignees":[{"name":"analyst","on_disk":true,"counts":{"done":3}},"…",{"name":"default","on_disk":true,"counts":{}}]}`.
- `GET /api/plugins/kanban/config` → `{default_tenant:string, lane_by_profile:bool,
  include_archived_by_default:bool, render_markdown:bool}`. Live sample:
  `{"default_tenant":"","lane_by_profile":true,"include_archived_by_default":false,"render_markdown":true}`.

### 3.4 Task detail — `GET /api/plugins/kanban/tasks/{task_id}`
**Plugin:** `plugin_api.py:379-433`.
**iOS:** `KanbanService.fetchTask` L140-147; `KanbanTaskDetail` (`KanbanModels.swift:615-656`),
`KanbanTaskLinks` L658, `KanbanComment` L482, `KanbanEvent` L506, `KanbanAttachment` L542,
`KanbanRun` L573; store `KanbanStore.fetchTaskDetail` L378-389; screen `KanbanTaskDetailView.swift:21`.

- Query: `board` (slug, optional), `run_state_type` (`"status"` \| `"outcome"`) and
  `run_state_name` (exact value) — must be passed **together or omitted**, else `400`.
- Response:
  - `task`: Task object (detail form: full `latest_summary`, `current_run_started_at`, `age`,
    optional `diagnostics`/`warnings`; no `link_counts`/`comment_count`/`progress`)
  - `comments`: `[{"id":int,"task_id":str,"author":str,"body":str,"created_at":int}]`
  - `events`: `[{"id":int,"task_id":str,"kind":str,"payload":object|null,"created_at":int,"run_id":int|null}]`
  - `attachments`: `[{"id":int,"task_id":str,"filename":str,"stored_path":str,"content_type":str|null,"size":int,"uploaded_by":str|null,"created_at":int}]`
  - `links`: `{"parents":[task_id], "children":[task_id]}`
  - `link_tasks`: `[{"id":str,"title":str,"status":str}]` (same read's status for the linked tasks)
  - `child_results`: `[{"id":str,"title":str,"status":str,"latest_summary":str|null,"result":str|null}]`
  - `runs`: array of Run objects (filtered by `run_state_*` when given)
- Live sample (`GET /tasks/t_ef9caef4?board=candledesk`, trimmed):
```json
{"task":{"id":"t_ef9caef4","title":"AUDIT · SOL/USD (rerun)","body":"# AUDIT — SOL/USD on kraken · 1h\n…","assignee":"audit","status":"done","priority":0,"created_by":"user","created_at":1796442132,"started_at":1796442135,"completed_at":1796442299,"workspace_kind":"dir","workspace_path":"/home/snotacus/.hermes/trading","claim_lock":null,"claim_expires":null,"tenant":null,"branch_name":null,"project_id":null,"result":"Audit written to briefs/out/audit-2026-12-05.md …","idempotency_key":null,"consecutive_failures":0,"worker_pid":null,"last_failure_error":null,"max_runtime_seconds":null,"last_heartbeat_at":1796442261,"current_run_id":null,"…":"…","age":{"created_age_seconds":1060103,"started_age_seconds":1060100,"time_to_complete_seconds":164},"latest_summary":"Audited the SOL/USD kraken 1h run: wrote briefs/out/audit-2026-12-05.md …","current_run_started_at":null},"comments":[],"events":[…],"attachments":[],"links":{"parents":[],"children":[]},"link_tasks":[],"child_results":[],"runs":[…]}
```
- Errors: `404 {"detail":"task <id> not found"}`; `400` for an unpaired/bad `run_state_*`;
  `404 {"detail":"board 'x' does not exist"}`, etc.
- iOS keeps the detail's unsaved draft (title/body/status) and never overwrites it from the
  4-second poll (`KanbanViews.swift:44-74`, `KanbanTaskDetailView.swift:13-20`).

### 3.5 Worker log — `GET /api/plugins/kanban/tasks/{task_id}/log`
**Plugin:** `plugin_api.py:1255-1267`.
**iOS:** `KanbanService.fetchTaskLog` L149-157; `KanbanWorkerLog` (`KanbanModels.swift:763-776`);
screen `KanbanWorkerLogScreen.swift:12`; store L421-427.

- Query: `board` (optional), `tail` (int 1..2,000,000, optional bytes cap).
- Response: `task_id:string`, `path:string` (host path), `exists:bool`, `size_bytes:int`,
  `content:string` (empty when `exists:false` or log is larger than tail on this read), `truncated:bool`.
- Live sample (`?board=candledesk&tail=200`):
```json
{"task_id":"t_ef9caef4","path":"/home/snotacus/.hermes/kanban/boards/candledesk/logs/t_ef9caef4.log","exists":true,"size_bytes":610,"content":"","truncated":true}
```
- Errors: `404 task <id> not found`; `404`/`422` for bad `tail`/board.

---

## 4. Kanban mutations and administration

### 4.1 Create task — `POST /api/plugins/kanban/tasks`
**Plugin:** `plugin_api.py:435-461` (`CreateTaskBody` L399-419).
**iOS:** `KanbanService.createTask` L242-259; `KanbanCreateTaskRequest` (`KanbanModels.swift:778-834`),
`KanbanCreateTaskResponse` L923; composer `KanbanTaskComposerView.swift:18`; store L460-522.

- Query: `board` (optional).
- Body (`CreateTaskBody`, all optional except `title`):
  - `title`: string, required (pydantic)
  - `body`: string \| null
  - `assignee`: string \| null (profile name; omit/Parked for unassigned)
  - `tenant`: string \| null
  - `priority`: int (default 0)
  - `workspace_kind`: string \| null (`null` = scratch, or the board project's worktree when scoped)
  - `workspace_path`: string \| null
  - `parents`: array of strings (default `[]`)
  - `triage`: bool (default false)
  - `idempotency_key`: string \| null
  - `max_runtime_seconds`: int \| null
  - `skills`: array of strings \| null
  - `goal_mode`: bool (default false)
  - `goal_max_turns`: int \| null
  - `model_override`, `provider_override`, `reasoning_effort`: string \| null
  - `project_id`: string \| null (null inherits the board's scoped project)
- Response: `{"task": Task|null, "warning"?: string}`. `warning` is present only when the created
  task is `ready`+assigned and the host's dispatcher is not running (iOS/listeners should not
  fabricate one if absent). `task` lacks `link_counts`/`comment_count`/`progress`.
- Errors: `422` validation; `400` domain ValueErrors (bad workspace, unknown parent, etc.);
  `404` unknown board.
- Note: there is no explicit target-status field. iOS creates the task then moves it with
  `PATCH /tasks/{id}` if the composer's chosen lane is not the initial one; a failed move is
  surfaced as "task was created but could not move to <status>" (`KanbanService.swift:48-52`).

### 4.2 Update task — `PATCH /api/plugins/kanban/tasks/{task_id}`
**Plugin:** `plugin_api.py:692-717` (`UpdateTaskBody` L549-567, status logic L606-690).
**iOS:** `KanbanService.updateTask` L260-272; `KanbanTaskPatch` (`KanbanModels.swift:836-901`);
store `KanbanStore.updateTask` L524-540; drag/lane move and detail edits call it.

- Query: `board` (optional).
- Body (all fields optional; omit a field = leave unchanged):
  - `status`: string — one of `triage`, `todo`, `scheduled`, `ready`, `running`, `blocked`,
    `review`, `done`, `archived`.
  - `assignee`: string — `""`/`null` unassigns; assigning runs `kanban_db.assign_task`
  - `priority`: int
  - `title`: string (non-empty after trim; empty → `400 "title cannot be empty"`)
  - `body`: string
  - `result`: string (handoff result; used with `status:"done"`)
  - `block_reason`: string (used with `status:"blocked"`/`"scheduled"`)
  - `summary`: string (handoff summary; used with `done`/`review`)
  - `metadata`: object (handoff metadata)
  - `model_override`: string \| null; `provider_override`: string \| null;
    `clear_model_override`: bool (explicit clear — PATCH `null` means "not sent")
  - `reasoning_effort`: string \| null; `clear_reasoning_effort`: bool
- Status semantics (server-side):
  - `"running"` → `400 "Cannot set status to 'running' directly; use the dispatcher/claim path"`
  - unknown → `400 "unknown status: <s>"`
  - `done` → `complete_task(force=True)` (human override of a live claim), with `result`/`summary`/`metadata`
  - `blocked` → `block_task(reason=block_reason)`; `scheduled` → `schedule_task(reason=block_reason)`
  - `review` → `request_review(summary=, metadata=, reviewer=assignee if given, force=True)`
  - `ready`/`todo`/`triage` → drag helpers (`blocked`/`scheduled`→`ready` runs `unblock_task`;
    leaving `review` uses `reopen_review_task`; direct write adds a `status` event and reclaims
    a running worker when leaving `running`)
  - `archived` → `archive_task`
  - refusals: `409` with actionable text, e.g.
    `"Cannot move to 'ready': blocked by parent(s) not done — 'Title' (t_id, status=todo)"`,
    `"cannot move t_… to 'done': unsatisfied parent dependencies: t_parent (todo); complete the parents first (done or archived)"`,
    or `"status transition to 'review' not valid from current state"`.
- Response: `{"task": Task|null}` (re-read after write; includes `current_run_started_at`, not
  board rollups).
- Errors: `404 task <id> not found`; `400`; `409`; `422`.
- iOS note: the detail sheet's structured assignee control uses the dedicated `/reassign`
  endpoint instead of a generic assignee PATCH (`KanbanTaskDetailView.swift:6-8`).

### 4.3 Delete task — `DELETE /api/plugins/kanban/tasks/{task_id}`
**Plugin:** `plugin_api.py:719-726`.
**iOS:** `KanbanService.deleteTask` L274-285; store `KanbanStore.deleteTask` L541-590 (two-step
confirmation staged with board/server context stamp; `PendingCardDelete` `KanbanViews.swift:76-87`).

- Query: `board` (optional). No body.
- Response: `{"deleted":true,"task_id":str}`.
- Errors: `404 {"detail":"task <id> not found"}`.
- iOS also has **no** bulk-delete route: it fans out one DELETE per id (concurrency ≤ 8) and
  reconciles per id (`KanbanService.swift:349-388`, `KanbanBulkOperationSupport.swift`).

### 4.4 Comments — `POST /api/plugins/kanban/tasks/{task_id}/comments`
**Plugin:** `plugin_api.py:794-810`.
**iOS:** `KanbanService.addComment` L287-296; store L591-603.

- Query: `board` (optional).
- Body: `{"body": string (required, non-blank after trim), "author": string (optional, default "dashboard"; iOS sends "conduit")}`.
- Response: `{"ok":true}`.
- Errors: `400 {"detail":"body is required"}`; `404 task … not found`.

### 4.5 Links — `POST /links`, `DELETE /links`
**Plugin:** `plugin_api.py:812-828`.
**iOS:** `KanbanService` has link helpers used by the detail/composer dependency surfaces.

- `POST /api/plugins/kanban/links?board=` body `{"parent_id":string,"child_id":string}` →
  `{"ok":true,"gated":bool}`; bad ids/value errors → `400`; unknown tasks → `404`.
- `DELETE /api/plugins/kanban/links?parent_id=<id>&child_id=<id>&board=` → `{"ok":bool}`.

### 4.6 Recovery & triage actions
**iOS:** `KanbanService.reassignTask` L297-306, `reclaimTask` L308-316, `specifyTask` L328-349,
`decomposeTask` L351-373; `KanbanSpecifyResponse` L1036, `KanbanDecomposeResponse` L1068; store
L604-785; detail screen `KanbanTaskDetailView.swift` (Specify/Decompose only on `triage`).

- `POST /api/plugins/kanban/tasks/{task_id}/reclaim?board=`
  - body `{"reason": string|null}` (optional)
  - `200 {"ok":true,"task_id":str}`
  - `409 {"detail":"cannot reclaim <id>: not in a claimable state (not running, or unknown id)"}`
  - `404 task … not found`
- `POST /api/plugins/kanban/tasks/{task_id}/reassign?board=`
  - body `{"profile": string|null (""/null = unassign), "reclaim_first": bool (default false; iOS sends true), "reason": string|null}`
  - `200 {"ok":true,"task_id":str,"assignee":string|null}`
  - `409` when unknown id or still running without `reclaim_first`
- `POST /api/plugins/kanban/tasks/{task_id}/specify?board=`
  - body `{"author": string|null}` (only author configurable; model/prompt come from
    `auxiliary.triage_specifier` config)
  - `200 {"ok":bool,"task_id":str,"reason":string|null,"new_title":string|null}` — HTTP 200 even
    when `ok:false`; display `reason` verbatim (iOS throws `actionDeclined`, `KanbanService.swift:31-36`)
  - `404` unknown task; `500` unexpected
- `POST /api/plugins/kanban/tasks/{task_id}/decompose?board=`
  - body `{"author": string|null}`
  - `200 {"ok":bool,"task_id":str,"reason":string|null,"fanout":bool,"child_ids":[str],"new_title":string|null}`
    — response is **not** authoritative board state; reload board and root task after success
  - `404` unknown task; `500` unexpected

### 4.7 Bulk update — `POST /api/plugins/kanban/tasks/bulk`
**Plugin:** `plugin_api.py:830-880` (`BulkTaskBody` L570-585).
**iOS:** `KanbanService.bulkUpdateTasks` L375-385; `KanbanBulkTaskRequest` (`KanbanModels.swift:1256-1286`),
`KanbanBulkTaskResponse` L1309-1326; store `KanbanStore.bulkUpdateTasks` L1016-1050;
`KanbanBulkOperationSupport.swift`.

- Query: `board` (optional).
- Body:
  - `ids`: array of strings, required non-empty
  - `status`, `assignee`, `priority`: optional (same semantics as PATCH; `assignee:""` unassigns)
  - `archive`: bool (default false; if true, `status` is ignored for that call)
  - `result`, `summary`, `metadata`: optional handoff fields
  - `reclaim_first`: bool (default false; assign uses `reassign_task(..., reclaim_first=True)`)
  - `model_override`, `provider_override`, `clear_model_override`, `reasoning_effort`,
    `clear_reasoning_effort`: same as PATCH
- Response: `{"results":[{"id":str,"ok":bool,"error":str?}]}`. Iteration is independent per id —
  no rollback/transaction; a failure for one id never aborts siblings. Reconcile by id and then
  remember the authoritative board/task.
- Errors: `400 {"detail":"ids is required"}`; `404` unknown board; otherwise per-id `ok:false`.

### 4.8 Boards administration
**iOS:** `KanbanService.createBoard` L386-398, `updateBoard` L400-411, `archiveBoard` L413-425;
`KanbanCreateBoardRequest` (`KanbanModels.swift:1146-1187`), `KanbanUpdateBoardPatch` L1189-1224,
`KanbanDeleteBoardResult` L1226-1246; screens `KanbanBoardEditorView.swift:22`,
`KanbanBoardAdministrationSupport.swift`; store L810-995.

- `POST /api/plugins/kanban/boards`
  - body: `{"slug":str (required; lowercase alnum, 1-64 chars, -_ allowed after first),
    "name"?, "description"?, "icon"?, "color"?, "default_workdir"?, "project_id"?, "switch":bool (default false)}`
  - idempotent on slug collision (returns the existing metadata; no `created` flag).
  - `switch` must stay `false` from Conduit (never mutate the server-wide current pointer).
  - response: `{"board": BoardMetadata (annotated with default_workspace_kind/project_name),
    "current": slug}`
  - errors: `400` invalid slug, non-absolute/non-existent workdir
    (`"Project directory must be an absolute path."` / `"must be an existing directory"`),
    unknown project (`"project 'x' does not exist"`).
- `PATCH /api/plugins/kanban/boards/{slug}`
  - body: optional `name`, `description`, `icon`, `color`, `default_workdir`, `project_id`.
    Tri-state: field omitted = leave; `""` = clear (`default_workdir`/`project_id`); value = set.
    Slug is immutable.
  - response: `{"board": annotated BoardMetadata}`
  - errors: `404` unknown board; `400` invalid workdir/project/slug.
- `DELETE /api/plugins/kanban/boards/{slug}?delete=false`
  - default archives the board (moves under `_archived/`, recoverable). iOS never passes
    `delete=true`.
  - response: `{"result":{"action":str,"slug":str,"new_path":str?}, "current": slug}`
  - errors: `400` (e.g. archiving default board refused), `404` unknown board.
- `POST /api/plugins/kanban/boards/{slug}/switch` → `{"current": slug}`. **Do not call** — it
  mutates the host-wide current board pointer; Conduit keeps board selection client-side.
- `POST /api/plugins/kanban/boards/{slug}/export` body
  `{"output":str (default ""), "attachments":bool (true), "logs":bool (false)}` → transfer
  result `{...}` (host filesystem path based; not useful on phone).
- `POST /api/plugins/kanban/boards/import` body
  `{"archive":str (required host path), "slug":str?, "switch":bool}` → `{...result, "current":slug}`
  (host filesystem path based; Android must not offer this unless a host-side file picker exists).

### 4.9 Profiles, projects, orchestration, model options
**iOS:** `KanbanService.fetchProfiles` L192-195, `fetchProjects` L197-200,
`fetchOrchestration` L202-204, `fetchModelOptions` L222-234, `updateOrchestration` L317-325,
`updateProfileDescription` L327-339, `autoDescribeProfile` L341-351; models (`KanbanModels.swift`:
`KanbanProfile` L692, `KanbanProject` L712, `KanbanOrchestrationSettings` L726,
`KanbanOrchestrationPatch` L1002, `KanbanAutoDescribeResponse` L1106,
`KanbanModelOptionsResponse` L949, `KanbanModelProviderOption` L962); screens
`KanbanOrchestrationSettingsSheet.swift:16`, `KanbanProfileRoutingScreen.swift:6`.

- `GET /api/plugins/kanban/profiles` → `{"profiles":[{"name":str,"is_default":bool,
  "model":str,"provider":str,"description":str,"description_auto":bool,"skill_count":int}]}`.
  Live sample: `{"profiles":[{"name":"default","is_default":true,"model":"deepseek-flash","provider":"deepseek","description":"","description_auto":false,"skill_count":117},{"name":"analyst",…,"skill_count":44},…]}`.
- `PATCH /api/plugins/kanban/profiles/{profile_name}` body `{"description":str?}` →
  `{"ok":true,"profile":canonicalName,"description":str}` (`""` clears; sets
  `description_auto=false`). Errors: `404 {"detail":"profile 'x' not found"}`; `500`.
- `POST /api/plugins/kanban/profiles/{profile_name}/describe-auto` body `{"overwrite":bool
  (default false)}` → `{"ok":bool,"profile":str,"reason":str|null,"description":str|null}`.
  Non-ok is still HTTP 200; display `reason` inline. `500` on describer crash.
- `GET /api/plugins/kanban/projects` → `{"projects":[{"id":str,"slug":str,"name":str,
  "primary_path":str,"icon":str,"color":str}]}`. Live sample: `{"projects":[]}`.
- `GET /api/plugins/kanban/orchestration` → `{"orchestrator_profile":str,"default_assignee":str,
  "auto_decompose":bool,"auto_promote_children":bool,"resolved_orchestrator_profile":str,
  "resolved_default_assignee":str,"active_profile":str}`. Live sample:
  `{"orchestrator_profile":"","default_assignee":"","auto_decompose":true,"auto_promote_children":true,"resolved_orchestrator_profile":"default","resolved_default_assignee":"default","active_profile":"default"}`.
- `PUT /api/plugins/kanban/orchestration` body (`OrchestrationSettingsBody`, all optional):
  `{"orchestrator_profile":str|null,"default_assignee":str|null,"auto_decompose":bool|null,
  "auto_promote_children":bool|null}`. Only present fields are written; `""` clears an override so
  the server falls back to the active default profile. Response = same shape as GET. Errors:
  `400 {"detail":"profile 'x' does not exist"}`; `500` config load/save failure.
- `GET /api/plugins/kanban/model-options` → `{"providers":[{"slug":str,"label":str,"models":[str]}]}`.
  Curated server-side; on inventory failure returns `{"providers":[]}` (UI falls back to
  free-text). Live sample starts
  `{"providers":[{"slug":"nous","label":"nous","models":["anthropic/claude-fable-5.2",…]},{"slug":"deepseek","label":"deepseek","models":["deepseek-flash","deepseek-v4-pro"]}]}`.

### 4.10 Dispatch, diagnostics, workers, runs, attachments, home channels
**iOS:** `KanbanService.nudgeDispatcher` L375-383 (and debounced auto-nudge L385-412, 400 ms);
`KanbanService.downloadAttachment` L159-173, `streamAttachment` L175-190;
`KanbanStore.fetchTaskLog` L421; detail screen's diagnostics/worker-log surfaces;
`KanbanWorkerLogScreen.swift:12`.

- `POST /api/plugins/kanban/dispatch?board=&dry_run=false&max=8` — dispatcher nudge. Body none/ignored.
  Response `DispatchResult` (dataclass asdict; counters) — iOS discards the body and refreshes
  the board. `404` unknown board; `400` malformed slug.
- `GET /api/plugins/kanban/diagnostics?board=&severity=warning|error|critical` →
  `{"diagnostics":[{"task_id":str,"task_title":str|null,"task_status":str|null,"task_assignee":str|null,
  "diagnostics":[Diagnostic...]}],"count":int}`. `Diagnostic` object:
  `kind:str, severity:str, title:str, detail:str, actions:[{kind:str,label:str,
  payload:object?,suggested:bool?}], count:int, last_seen_at:int?|null, data:object?`.
  Live sample (`candledesk`): `{"diagnostics":[],"count":0}`.
- `GET /api/plugins/kanban/workers/active?board=` →
  `{"workers":[{"run_id":int,"task_id":str,"task_title":str,"task_status":str,"task_assignee":str|null,
  "profile":str|null,"worker_pid":int,"started_at":int,"claim_lock":str,"claim_expires":int|null,
  "last_heartbeat_at":int|null,"max_runtime_seconds":int|null}],"count":int,"checked_at":int}`.
  Live sample: `{"workers":[],"count":0,"checked_at":1797502467}`.
- `GET /api/plugins/kanban/runs/{run_id}?board=` → `{"run": Run}`; `404 run … not found`.
- `GET /api/plugins/kanban/runs/{run_id}/inspect?board=` → when dead/unavailable:
  `{"run_id":int,"alive":false,"reason":str, "pid"? , "error"?}`; alive:
  `{"run_id":int,"pid":int,"alive":true,"cpu_percent":number|null,"memory_rss_bytes":int|null,
  "memory_vms_bytes":int|null,"num_threads":int|null,"num_fds":int|null,"status":str|null,
  "create_time":number|null,"cmdline":[str]|null}` (access-denied: `alive:true,"error":"access denied"`).
- `POST /api/plugins/kanban/runs/{run_id}/terminate?board=` body `{"reason":str|null}` →
  `{"ok":true,"run_id":int,"task_id":str}`; `409 run <id> already ended` /
  `cannot terminate run <id>: task <task_id> is no longer in a reclaimable state`; `404 run … not found`.
- Attachments:
  - `GET /api/plugins/kanban/tasks/{task_id}/attachments?board=` →
    `{"attachments":[{"id":int,"task_id":str,"filename":str,"stored_path":str,
    "content_type":str|null,"size":int,"uploaded_by":str|null,"created_at":int}]}`; `404 task`.
  - `POST /api/plugins/kanban/tasks/{task_id}/attachments?board=` **multipart/form-data**:
    file part `file` (required), form field `uploaded_by` (optional). Response
    `{"attachment":{…}}`; `400` unsafe filename; `413` over `KANBAN_ATTACHMENT_MAX_BYTES`
    (25 MB, `kanban_db.py:136`; message `"attachment exceeds 25 MB limit"`); `404 task`.
    **HermesApi has no multipart helper yet**; low priority for v1.
  - `GET /api/plugins/kanban/attachments/{attachment_id}?board=` → raw file bytes
    (`FileResponse`, `Content-Type: content_type or application/octet-stream`, `Content-Disposition`
    filename); `404` not found / file unavailable / file missing. Android can use
    `HermesApi.getBinary`-style request with cookie (note `getBinary` only sends auth for the
    dashboard host, which is correct here).
  - `DELETE /api/plugins/kanban/attachments/{attachment_id}?board=` → `{"ok":true,"id":int}`;
    `404 attachment not found`.
- Home channels (gateway notify subscriptions):
  - `GET /api/plugins/kanban/home-channels?task_id=&board=` →
    `{"home_channels":[{"platform":str,"chat_id":str,"thread_id":str,"name":str,
    "subscribed":bool}]}`. Live sample: `{"home_channels":[]}`.
  - `POST /api/plugins/kanban/tasks/{task_id}/home-subscribe/{platform}?board=` →
    `{"ok":true,"task_id":str,"home_channel":{platform,chat_id,thread_id,name}}`; `404` no home
    channel configured or unknown task.
  - `DELETE /api/plugins/kanban/tasks/{task_id}/home-subscribe/{platform}?board=` → same shape.
- Estimate (auxiliary LLM, never raises for model errors):
  - `POST /api/plugins/kanban/estimate` body `{"title":str,"body":str|null}`; or
    `POST /api/plugins/kanban/tasks/{task_id}/estimate?board=` (no body) → `404 task` if unknown.
  - Response `{"ok":bool,"est_tokens":int?,"complexity":"S"|"M"|"L"|null,"rationale":str|null,
    "model":str|null,"reason":str?}` (`reason` present when `ok:false`). iOS
    `KanbanTaskEstimate` (`KanbanModels.swift:748`).

---

## 5. Kanban live events WebSocket — `WS /api/plugins/kanban/events`

**Plugin:** `plugin_api.py:1703-1845` (`_EventTail`, `stream_events`).
**iOS:** `KanbanEventStream.swift` (coordinator L304+, live policy L205-300, URL construction
L502-540), `KanbanLiveUpdateSupport.swift:45`, `KanbanStore.swift:1077-1135`,
`KanbanViews.swift:626-670` (stream glue).

- URL: `wss://<dashboard>/api/plugins/kanban/events?ticket=<single-use ticket>&board=<slug>&since=<cursor>`
  - Ticket: mint a **fresh** single-use ticket per connect with
    `POST /api/auth/ws-ticket` (cookie auth; iOS `DashboardTicketBridge.swift:1146-1178`,
    Android `HermesApi.mintTicket()` L99-112 already does exactly this).
  - Auth gate is the dashboard's canonical WS auth (`?ticket=` / `?token=` / `?internal=`).
  - `board`: board slug, pinned at handshake; changing board means opening a new socket.
    Unknown/archived slug → server closes with **1008 policy violation** (do not reconnect).
  - `since`: integer event cursor. Omit it to start at the board's current tail (recommended on
    first open; **does not** replay history). `since=0` explicitly replays the whole
    `task_events` table; never guess a cursor from nothing. iOS requires a valid integer
    `latest_event_id` from the `/board` snapshot (`KanbanLiveUpdatePolicy.isValidInitialWatermark`
    L283-287).
- Frames (server → client, JSON text):
  ```json
  {"events":[{"id":int,"task_id":str,"run_id":int|null,"kind":str,"payload":object|null,"created_at":int}],"cursor":int}
  ```
  Up to 200 events per frame, polled from SQLite every 300 ms; a frame is sent only when events
  exist. iOS models only `id` + `task_id` (`KanbanEventFrame` `KanbanModels.swift:1330-1403`) and
  treats any batch touching the open task/board as an **invalidation**, then re-reads REST
  (`KanbanStore.refreshFromEvent` L1099-1126). REST remains the sole authority; unknown future
  `kind` values must still invalidate.
- Client behavior (iOS policy, good default for Android):
  - Coalesce events with a trailing 300 ms window; one coalescing timer starts on the first
    event, later events merge (no debounce starvation).
  - If the store is busy/loading, retry the same batch once after 750 ms, then drop (poll converges).
  - Heartbeat: ping every 20 s; treat 10 s with no pong as dead; enforce a bounded upgrade timeout.
  - Reconnect backoff: 1, 2, 4, 8, 15, 30, 60 s capped, jitter 75–100 %; reset after 15 s of
    healthy connection; a 1008/refusal ends the stream for that board (up to 3 non-1008 refusals).
  - Poll fallback: board `GET /board` every 8 s (stretches to 15 s then 30 s after unchanged
    reads when no stream; 60 s while stream connected), task detail every 4 s (60 s while stream
    connected). Stop both when the Tasks screen is not visible / app backgrounded.
- Android gap: `HermesApi.wsUrl` is hardcoded to `/api/ws`; add a helper that builds
  `httpUrl("/api/plugins/kanban/events").newBuilder().addQueryParameter("ticket", ...)
  .addQueryParameter("board", ...).addQueryParameter("since", ...)` and dial it with
  `api.client.newWebSocket(...)` (same OkHttp client/pingInterval). `KanbanEventStream`-style
  coordinator needed only if live updates are in v1; polling alone is a correct fallback.

### 5.1 Gateway JSON-RPC kanban methods (for completeness)
Checked `~/.hermes/hermes-agent/apps/shared/src/gateway-contract.generated.ts` and
`tui_gateway/contracts/canonical.py:458-473`. The **only** `kanban.*` gateway method is:

- `kanban.run` (`native-owner only`: "admit the dispatcher's current claim on a kanban task")
  - params: `{"board":str,"task_id":str,"run_id":int,"claim_lock":str,"db"?:str|null}`
  - result: `{"session_id":str,"receipt":AdmissionStatus}`
  - This is the dispatcher/worker admission path (used by `hermes_cli/kanban_worker_client.py`),
    **not** a client task-mutation API. There are no `kanban.list`, `kanban.create`,
    `kanban.update`, etc. gateway methods. All board reads and task/board mutations go through
    the REST plugin above; Android must not try to mutate Kanban over JSON-RPC.

---

## 6. Chat's Kanban tasks line — `GET /api/plugins/conduit_push/sessions/kanban-tasks`

Already specified in `docs/CONTRACT_CHAT_EXTRAS.md` §15; repeated here because it shares the
Tasks UI.

**Plugin:** `dashboard/api/chat_tasks.py:158-178`, `chat_tasks` L126-146. Capability gate:
`chat-kanban-tasks`. Rate limit 240/min. Timeout 10 s, max 50 tasks, all boards, archived
excluded, boards without a `session_id` column are skipped (`supported:false` so the UI shows
nothing rather than "no tasks").
**iOS:** `Conduit/Models/ChatKanbanTasks.swift` (path L45, route L72, parser L77,
refresh interval 15 s while open tasks exist L50, label helper L110-127),
`Conduit/Services/AppState+ChatKanbanTasks.swift` (L19-35 load, L47-53 open in Tasks,
L57-84 load one task for the chat overlay); shown as the line above the composer, tapping opens
the task in Tasks on its board.

- Query: `session_id` (required, stored session id; server strips whitespace → 400 if empty),
  optional `profile`.
- Response: `session_id:str`; `supported:bool`; `tasks` array (max 50, sorted oldest→newest by
  `(created_at, id)`), each:
  `id:str`, `title:str` (may be `""`), `status:str` (`triage|todo|scheduled|ready|running|blocked|review|done`),
  `assignee:str|null`, `board:str` (slug), `board_name:str`, `created_at:number|null`,
  `started_at:number|null`, `completed_at:number|null`, `error:str|null` (only while `blocked`).
- Live sample:
```json
{"session_id":"local-cfdfc571d087dca3e58b09b0caf924299408dd1b0924ab129800c16c1fd0a1ef","supported":true,"tasks":[]}
```
- Errors: `400 "session_id is required"`; `404 "Session not found"`;
  `504 "Reading the chat's Kanban tasks took too long"`; `429 "Too many chat task reads; try again shortly"`.
- Android gap: no model, no poll, no chat composer line. Needs a `ChatKanbanTask` model
  (`id` must be unique by `board + taskID`, since one task id can exist on two boards), a 15 s
  poll while open tasks exist (and while a previously seen task is still shown per iOS
  `ChatKanbanTasks.shown`), and tap → Tasks screen with board/task selection.

---

## 7. Inbox feeds (conduit_push `/feeds*`)

**Plugin:** `dashboard/api/feeds.py:332-401` (routes), `feed_store.py` (store/serialization),
`feed_listener.py` (sender endpoint). Capability gate: `feeds` (plugin 0.258+). Rate limit
600 requests/min. Body cap 64 KB for dashboard routes (`FEEDS_MAX_BODY_BYTES`). Every route runs
under the request profile (`core._calls_home()`), so the same feed name on two profiles is two feeds.
**iOS:** `Conduit/Services/Feeds.swift` (`FeedSummary` L57-99, `FeedReport` L102-243,
`FeedListener` L245-272, `FeedsClient` L286-450, `FeedsListModel` L687-903),
`Conduit/Services/AppState+Feeds.swift` (`feedSources` L25-49, `feedsClient` L71-96,
`refreshFeeds` L154-162, `openFeedReport` L164+), views `V2InboxPage.swift`,
`V2FeedsViews.swift` (`V2FeedsMailbox` L48, `V2FeedLink` L165, `V2FeedReportsPage` L460,
`V2FeedReportView` L906, `V2FeedCreateSheet` L1074, `V2FeedSettingsForm` L1189), plus
`AppState+HermesInbox.swift` and `HermesInbox.swift` for the optional scheduled-job Inbox.

### Identifiers, limits, shapes
- Feed id: regex `^f_[0-9a-f]{12}$` (server-generated; never shown as a name). Report id:
  regex `^r_[0-9a-f]{16}$`.
- Severities: `"info"`, `"warning"`, `"critical"` (default `info`).
- Push settings (`PUSH_SETTINGS`): `"off"`, `"badge"` (default), `"notify"`, `"time-sensitive"`.
- Limits: 500 feeds/profile; name ≤ 60 chars; group ≤ 60; report title ≤ 200; report body ≤ 65536
  chars; ≤ 5 links; link url ≤ 2048 (`http`/`https` only) and link title ≤ 100 (defaults to url);
  sender dedupe id 1–128 chars `[A-Za-z0-9._:@/-]`; keep_days 1..365 (default 30);
  keep_reports 10..50000 (default 5000); page limit 1..200 (default 50); mark ≤ 500 ids.
- **Feed object** (`_feed_row` fed through `_shown_feed`):
  - `id`: string `f_…`
  - `name`: string
  - `group`: string (`""` when no folder)
  - `token`: string (the current Bearer token; sensitive)
  - `old_token_until`: float \| null (Unix seconds an old token still works after a
    `keep_old` rotate; null otherwise/expired)
  - `pinned`: bool, `muted`: bool
  - `push`: `"off"` \| `"badge"` \| `"notify"` \| `"time-sensitive"`
  - `keep_days`: int, `keep_reports`: int
  - `created`, `updated`: float (Unix seconds)
  - `reports`: int (kept reports count), `unread`: int, `critical_unread`: int (unread + critical)
  - `latest`: `{"id":string,"at":float,"title":string,"severity":string}` \| null
  - `path`: string \| null — listener path `/p/<profile>/feeds/<feed_id>`; null when the
    listener cannot reach this profile (profile null). Included on all feed responses from
    `_shown_feed` (list/create/update/rotate).
- **Report object**:
  `id:string`, `feed:string` (feed id), `feed_name:string`, `at:float` (Unix seconds),
  `title:string`, `body:string` (Markdown, line breaks kept; control/invisible chars stripped on
  ingress), `severity:string`, `links:[{"title":string,"url":string}]`, `read:bool`.
- **Listener status**: `enabled:bool`, `port:int` (default 8650, 1024..65535),
  `bind:"auto"|"local"|"network"`, `host:string` (`"127.0.0.1"`, `"0.0.0.0"`, or the dashboard
  bind host), `state:"listening"|"taken"|"off"` (`taken` = another program holds the port).
- **Refusal errors**: `{"detail":"…","code":"…"}` — `malformed` (400), `not_found` (404, also
  `"No such feed"` / `"No such report"`), `gone` (410, deleted feed), `unauthorized` (401 on
  listener only), `too_many` (409, >500 feeds), `too_large` (413), `unreadable` (503, newer schema).
  Route-level: `400 "Expected a JSON object"`, `400 "limit is a number"`,
  `400 "unread is true or false"` / `"unmuted is true or false"`, `400 "enabled is true or false"`,
  `429 "Too many feed requests; try again shortly"`,
  `503 "Feeds can't be read or saved on this host right now"` / `"The feeds on this host can't be read"`.

### 7.1 List feeds — `GET /api/plugins/conduit_push/feeds`
**Plugin:** `feeds.py:332-334`, `list_feeds` L205-210.
**iOS:** `FeedsClient.list()` `Feeds.swift:304-310`; polled by `HermesInboxReader`
(`V2InboxPage.swift:18-68`) while active + on refresh/push.

- Query: optional `profile`.
- Response:
  - `ok`: bool
  - `feeds`: array of Feed objects (each includes `path`)
  - `profile`: string \| null (the profile name the listener uses: `"default"` for the root;
    null for a home outside the Hermes root)
  - `listener`: Listener status object
- Live sample (host has zero feeds):
```json
{"ok":true,"feeds":[],"profile":"default","listener":{"enabled":false,"port":8650,"bind":"auto","host":"0.0.0.0","state":"off"}}
```
- Note: reading this list prunes expired reports at most once per hour per home (`_maybe_prune`).

### 7.2 Create feed — `POST /api/plugins/conduit_push/feeds`
**Plugin:** `feeds.py:337-340`, `create_feed` L213-228.
**iOS:** `FeedsClient.create(name:push:)` `Feeds.swift:312-318`; sheet `V2FeedCreateSheet`
(`V2FeedsViews.swift:1074-1171`).

- Query: optional `profile`.
- Body (max 64 KB): `{"name": string (required; trimmed, ≤60 chars), "group": string (optional), "push": string (optional, default "badge", one of the four push settings)}`.
- Response: `{"ok":true,"feed": Feed (with path), "listener": Listener status}`.
  The **first feed turns the listener on** if nobody has explicitly chosen on/off
  (`enabled_chosen` false); a listener the owner explicitly turned off stays off.
- Errors: `400` `"A feed needs a name"`, `"push is one of: off, badge, notify, time-sensitive"`,
  `"Expected a JSON object"`; `409 "A profile keeps at most 500 feeds"` (`code too_many`).

### 7.3 Update feed — `PATCH /api/plugins/conduit_push/feeds/{feed_id}`
**Plugin:** `feeds.py:383-386`, `update_feed` L231-233; `feed_store.py:422-450`.
**iOS:** `FeedsClient.update(_:_:)` `Feeds.swift:320-325`; settings form `V2FeedSettingsForm`
(L1189-1528) sends one changed field at a time.

- Query: optional `profile`.
- Body (max 64 KB): JSON object with one or more of:
  - `name`: string (trimmed; must remain non-empty)
  - `group`: string (`""` clears; ≤60 chars)
  - `pinned`: bool; `muted`: bool (must be real booleans)
  - `push`: one of the four push settings
  - `keep_days`: int 1..365; `keep_reports`: int 10..50000
  - At least one recognized field, else `400 "Nothing to change"`.
- Response: `{"ok":true,"feed": Feed (with path)}` (`_route` wraps `update_feed`'s
  `{"feed": …}` with `{"ok": true, **result}`).
- Errors: `400` malformed/validation (`"A feed needs a name"`, `"pinned is true or false"`,
  `"push is one of: …"`, `"keep_days is 1 to 365"`, `"keep_reports is 10 to 50000"`);
  `404 "No such feed"`; `410 "This feed was deleted"`.

### 7.4 Rotate token — `POST /api/plugins/conduit_push/feeds/{feed_id}/rotate`
**Plugin:** `feeds.py:389-392`, `rotate_feed` L236-239; `feed_store.py:452-460`.
**iOS:** `FeedsClient.rotate(_:keepOld:)` `Feeds.swift:327-332`; settings confirmation dialog
offers "Replace Now" (`keep_old:false`) or "Keep the Old One for a Day" (`keep_old:true`).

- Query: optional `profile`.
- Body: `{"keep_old": bool}` (optional; only literal `true` keeps the old token; anything else =
  replace now).
- Response: `{"ok":true,"feed": Feed (with new token; old_token_until set if kept, else null)}`.
- Semantics: new token takes effect immediately; old token accepted until `ROTATE_GRACE_S` =
  24 h when `keep_old:true`, then refused. `404`/`410` as above.

### 7.5 Delete feed — `DELETE /api/plugins/conduit_push/feeds/{feed_id}`
**Plugin:** `feeds.py:395-398`, `delete_feed` L242-244; `feed_store.py:462-476`.
**iOS:** `FeedsClient.delete(_:)` `Feeds.swift:334-339`; settings confirm dialog.

- Query: optional `profile`. No body.
- Response: `{"ok":true,"deleted": feed_id}`.
- Semantics: deletes the feed and its reports; keeps a tombstone for 30 days so the listener
  answers `410` (gone) rather than `404` to a still-posting sender. `404 "No such feed"`;
  `410 "This feed was deleted"` if already deleted.

### 7.6 Listener status/get and set — `GET` / `PUT /api/plugins/conduit_push/feeds/listener`
**Plugin:** `feeds.py:343-353`, `listener_status` L195-202, `save_listener` L286-303.
**iOS:** `FeedsClient.saveListener(enabled:port:bind:)` `Feeds.swift:380-388`; settings
`listenerSection` (`V2FeedsViews.swift:1374-1400`).

- `GET /feeds/listener` (optional `profile`): response is `{"ok":true,"enabled":bool,
  "port":int,"bind":str,"host":str,"state":str}` (flat listener status). Live sample:
  `{"ok":true,"enabled":false,"port":8650,"bind":"auto","host":"0.0.0.0","state":"off"}`.
- `PUT /feeds/listener`: **owner-only** (`self_update._owner_only`; non-owner → `403`).
  - Body (max 64 KB): any subset of `{"enabled":bool,"port":int 1024..65535,
    "bind":"auto"|"local"|"network"}`; at least one? (empty object is accepted by
    `write_settings` and returns current state); `enabled` must be a real bool.
  - Response: `{"ok":true,"listener": Listener status}` (nested this time; `PUT` returns the status
    after applying, and starts/stops the listener in-process).
  - Errors: `400 "enabled is true or false"`, `"port is 1024 to 65535"`,
    `"bind is one of: auto, local, network"`, `"Expected a JSON object"`; `403` not owner;
    `503` settings write failure.
- Listener lifecycle: one listener per Hermes root, serving every profile; it is **off until the
  first feed exists** (or an explicit `PUT enabled=true`). In a profile's plugin host it never
  runs; the dashboard process listens and the others retry every 10 s. It binds `127.0.0.1` for
  `local`, `0.0.0.0` for `network`, or follows the dashboard host for `auto`.

### 7.7 List reports — `GET /api/plugins/conduit_push/feeds/reports`
**Plugin:** `feeds.py:356-362`, `list_reports` L255-263; `feed_store.py:562-602`.
**iOS:** `FeedsClient.reports(feed:unread:severity:query:unmuted:before:limit:)` `Feeds.swift:341-356`;
`V2FeedReportsPage` (`V2FeedsViews.swift:460-834`) with severity + unread filters and infinite scroll.

- Query (all optional except defaults):
  - `feed`: feed id (must match feed-id regex, else 404/`not_found`) — omit for every feed
  - `unread`: `"true"`/`"1"`/`"false"`/`"0"`/empty (empty/false/0 = no filter)
  - `severity`: `"info"|"warning"|"critical"`
  - `q`: search text — split into at most 8 whitespace words; each must match title or body via
    SQL LIKE (case-insensitive for ASCII); `%`/`_`/`\` escaped
  - `before`: cursor from an earlier page's `next` (format `<at with 6 decimals>:<r_id>`);
    malformed → `400 "before is a cursor from an earlier page"`
  - `limit`: integer string 1..200; default 50; non-integer → `400 "limit is a number"`;
    out of range → `400 "limit is 1 to 200"`
  - `unmuted`: `"true"`/`"1"` leaves muted feeds out (All unread), else include
  - `profile`: optional
- Response:
  - `ok`: bool
  - `reports`: array of Report objects, newest first (`at DESC, id DESC`); reports older than their
    feed's `keep_days` and reports of deleted feeds are excluded even if not yet pruned
  - `next`: string cursor for the next page (the last report's `"<at:.6f>:<id>"`) or `null` when
    there are no more
- Live sample (no reports):
```json
{"ok":true,"reports":[],"next":null}
```
- Non-empty report shape (illustrative, from `feed_store._report`):
```json
{"ok":true,"reports":[{"id":"r_0123456789abcdef","feed":"f_0123456789ab","at":1797500000.123456,"title":"Backup finished","body":"**ok** — 3 files","severity":"info","links":[{"title":"Log","url":"https://example.com/log"}],"read":false,"feed_name":"Backups"}],"next":null}
```
- Errors: `400` validation (limit/before/flags/severity); `404` bad feed id; `429`; `503`.

### 7.8 Read one report — `GET /api/plugins/conduit_push/feeds/reports/{report_id}`
**Plugin:** `feeds.py:377-380`, `read_report` L266-267; `feed_store.py:604-616`.
**iOS:** `FeedsClient.report(_:)` `Feeds.swift:358-363`.

- Query: optional `profile`.
- Response: `{"ok":true,"report": Report}`.
- Errors: `404 "No such report"` (malformed id, missing, pruned, or feed deleted);
  `400` bad profile; `429`; `503`.

### 7.9 Mark reports read/unread — `POST /api/plugins/conduit_push/feeds/reports/mark`
**Plugin:** `feeds.py:365-368`, `mark_reports` L270-273; `feed_store.py:618-632`.
**iOS:** `FeedsClient.mark(ids:read:)` `Feeds.swift:365-370`; report view marks read on open and
offers toggles (`V2FeedsViews.swift:1036-1057`).

- Query: optional `profile`.
- Body (max 64 KB): `{"ids": [report ids] (required, 1..500, each must match r_id regex), "read": bool (required, real bool)}`.
- Response: `{"ok":true,"changed": int}` (number of rows whose `read` actually changed).
- Errors: `400 "Expected a JSON object"`, `"read is true or false"`,
  `"ids is a list of 1 to 500 report ids"`, `"ids holds report ids"`; `429`; `503`.

### 7.10 Mark all read — `POST /api/plugins/conduit_push/feeds/reports/read-all`
**Plugin:** `feeds.py:371-374`, `read_all` L276-283; `feed_store.py:634-651`.
**iOS:** `FeedsClient.readAll(feed:upTo:unmuted:)` `Feeds.swift:372-378`; feed swipe action
(`V2FeedsViews.swift:238`) and reports page Mark All Read (`V2FeedsViews.swift:814`) pass
`up_to = newest report's at` (what the user saw) and `unmuted = feed == nil` for All unread.

- Query: optional `profile`.
- Body (max 64 KB): `{"feed": feed_id (optional), "up_to": number epoch seconds (optional),
  "unmuted": bool (optional, default false)}`.
- Response: `{"ok":true,"changed": int}`.
- Semantics: marks read every unread report of the feed (or all feeds when `feed` omitted; with
  `unmuted:true`, every non-muted feed) with `at <= up_to` when `up_to` given (and never reports
  filed after the tap). `feed` must match id regex → `404`; `up_to` must be a number →
  `400 "up_to is a time in epoch seconds"`; `unmuted` must be bool → `400 "unmuted is true or false"`.

### 7.11 Report ingress (the feed listener, for the address/curl shown in Inbox)
**Plugin:** `feed_listener.py` (separate HTTP server, default port 8650; `POST /p/<profile>/feeds/<feed_id>`,
`GET /health`).
**iOS:** `FeedsClient.address(path:listener:dashboardURL:)` `Feeds.swift:437-446` and
`FeedsClient.curl(address:token:)` L448-450; shown in `V2FeedSettingsForm` (address + masked token
+ copy test command).

- Service URL: `http://<host>:<port>/p/<profile>/feeds/<feed_id>` (`profile` = `default` or a
  profile name `[a-z0-9][a-z0-9_-]{0,63}`; `feed_id` = `f_…`). Host shown to the user:
  `127.0.0.1` when `listener.hostOnly` (`127.0.0.1`/`localhost`); dashboard host when listener
  binds `0.0.0.0`; otherwise `listener.host` (bracket IPv6).
- Auth: `Authorization: Bearer <feed token>` (old token accepted during its 24 h grace).
- Request body:
  - JSON (`Content-Type: application/json`, or `text/plain` / form-encoded whose body starts
    with `{`): `{"title": str (required, ≤200 after control-char stripping),
    "body": str (optional Markdown, ≤65536), "severity": "info"|"warning"|"critical" (default info),
    "links": [{"url": http(s) URL ≤2048 (required), "title": str ≤100 (defaults to url)}] (≤5),
    "id": str (optional dedupe key 1–128 [A-Za-z0-9._:@/-])}`
  - Plain text / form-encoded (not starting with `{`): first line = title, rest = body.
  - Max body 320 KB (`MAX_BODY_BYTES`); `411` if `Transfer-Encoding` (must send Content-Length).
- Responses (all JSON):
  - `201 {"ok":true,"id":"r_…","duplicate":false}` — filed
  - `200 {"ok":true,"id":"r_…","duplicate":true}` — same `id` within 24 h (`DEDUPE_S`); nothing new filed
  - `400/413/415` errors: `{"ok":false,"error":"malformed"|"too_large"|"unsupported_type","message":str}`
  - `401 {"ok":false,"error":"unauthorized","message":"That isn't this feed's token"}` + `WWW-Authenticate: Bearer`
  - `404 {"ok":false,"error":"not_found"}`; `410 {"ok":false,"error":"gone","message":"This feed was deleted"}`
  - `429 {"ok":false,"error":"rate_limited","message":str}` + `Retry-After: 60` (60/min per feed;
    also 30 refused requests/min per address)
  - `500 {"ok":false,"error":"unavailable","message":"The report couldn't be filed"}`
- `GET /health` → `200 {"ok":true,"service":"conduit-feeds"}`; other method → `405`.
- Push on filing: `feed_store.push_level(feed, severity)` — `muted` or `push=="off"` → none;
  `push=="time-sensitive"` → `time-sensitive`; `push=="notify"` or `severity=="critical"` →
  `active`; `push=="badge"` + non-critical → none (badge count only). Push event type is
  `feed.report` (title=feed name, body=report title, `feed:{id,report,name,severity}`), sent
  through the profile's pairings. Android has no push pipeline yet (out of scope for this screen).

---

## 8. Hermes scheduled-job Inbox (optional half of the Inbox screen)

**iOS:** `Conduit/Services/HermesInbox.swift` (`HermesInboxItem` L12-72,
`HermesInboxListResponse` L73-100, `HermesInboxState` L130+), `Conduit/Services/AppState+HermesInbox.swift`
(L1-314), `HermesClient.swift:5917-5940`, page `V2InboxPage.swift:100+`.
**Gateway RPC contract** (not present in the local `~/.hermes/hermes-agent` checkout):
- `inbox.list` params `{"limit": int 1..200 (iOS sends 200), "profile"?: str}` → result
  `{"items":[{"session_id":str,"job_id":str,"job_name":str,"delivered_at":number (seconds),
  "preview":str,"unread":bool,"running":bool}], "unread_count": int}`.
  (`profile` names another profile's store when All profiles is on; omitted = client's own.)
- `inbox.read` params `{"session_id":str, "read":bool, "profile"?: str}` → result `{"unread":bool}`.
- Missing method → JSON-RPC error `-32601`; iOS treats that as "unsupported" and hides the
  scheduled-jobs Inbox (never retries automatically).
- **Live probe on 2026-12-17**: `inbox.list` over `/api/ws` returned
  `{"code":-32601,"message":"unknown method: inbox.list — not available on this Hermes backend","data":{"reason":"unknown_method"}}`.
  So the Inbox on this host is feeds-only; the iOS Inbox also shows a "Scheduled jobs" row that
  opens the jobs' runs, while Android already has its own `CronScreen` (`ConduitApp.kt:1357`).
- Android note: implement the Inbox from `feeds` first; optionally add `inbox.list`/`inbox.read`
  through `HermesRpc.call(...)` later with the same `-32601` → hide behavior.

---

## 9. Android implementation notes and where things go

1. **Transport additions (`net/HermesApi.kt`)**:
   - Add `suspend fun patch(path: String, body: JsonObject, timeoutMs: Long = 0): JsonObject?`
     mirroring `put` (L139-143). Needed by `PATCH /api/plugins/kanban/tasks/{id}`,
     `PATCH /api/plugins/kanban/boards/{slug}`, `PATCH /api/plugins/kanban/profiles/{name}`,
     `PATCH /api/plugins/conduit_push/feeds/{feed_id}`.
   - Add a WS URL helper for arbitrary paths, e.g.
     `fun wsPathUrl(path: String, ticket: String, params: Map<String,String> = emptyMap()): String`
     building `httpUrl(path).newBuilder().addQueryParameter("ticket", ticket)…` (do not reuse
     `wsUrl` L69-72 which hardcodes `/api/ws`).
   - Existing `get`/`post`/`put`/`delete`/`mintTicket`/`getBinary` are enough for all Feeds routes
     and Kanban reads/mutations; multipart upload (`POST /tasks/{id}/attachments`) and binary
     attachment download (`GET /attachments/{id}`) can wait.
   - Keep reuse of the single authenticated `HermesApi` from `ConduitViewModel.connect()`
     (L653-707) so the session cookie is shared. All calls from `viewModelScope.launch(Dispatchers.IO)`
     (HermesApi already switches to IO inside its methods).
2. **Clients**:
   - Extend `ConduitExtras` (`net/ConduitExtras.kt`) with feed methods gated on `has("feeds")`
     (same `path()`/`call{}` pattern; timeout 15–30 s; missing capability → return null and hide
     the Inbox). It already handles `404 Plugin not found` by flipping `available=false`.
   - Add a separate `ConduitKanban(val api: HermesApi)` (e.g. `net/ConduitKanban.kt`) with
     `BASE = "/api/plugins/kanban"` and **no** conduit_push capability gate; expose an
     `available` flag set false on 404/405/501/"Plugin not found" from its first `/boards` call,
     and swallow errors the same way so Tasks simply hides. Use the `call{}` pattern (return null
     on failure) for reads; mutations should surface `ApiException` detail for 400/409 messages
     because those are user-facing (`"Cannot move to 'ready': blocked by parent(s) not done — …"`,
     `"Cannot set status to 'running' directly…"`, semantic `200 {ok:false,"reason":…}`).
3. **Models**:
   - `model/Feeds.kt` (or extend `model/Extras.kt`): `Feed`, `FeedReport`, `FeedLink`,
     `FeedListener`, `FeedListing`, `FeedReportsPage`; parse defensively with `o.str/num/int/bool/arr/obj`
     from `model/Models.kt`; validate `f_`/`r_` ids; drop malformed rows; keep `latest`, `next`,
     `old_token_until`, `path` nullable.
   - `model/Kanban.kt`: `KanbanBoardMeta`, `KanbanBoards`, `KanbanTask` (all fields nullable except
     `id`, `status`; default title `"Untitled task"` like iOS), `KanbanTaskDetail`, `KanbanComment`,
     `KanbanEvent`, `KanbanAttachment`, `KanbanRun`, `KanbanLinks`, `KanbanChildResult`,
     `KanbanProfile`, `KanbanProject`, `KanbanOrchestration`, `KanbanModelOption`,
     `KanbanWorkflow`, `KanbanWorkerLog`, `KanbanDiagnostic`, `KanbanLiveEvent`,
     `KanbanEventFrame`. Mirror iOS's lossy-array behavior: drop entries missing required identity
     (`id`; board slug) instead of failing the whole response. Keep board rollups
     (`link_counts`, `comment_count`, `progress`, `warnings`) nullable because detail `task` omits them.
   - `ChatKanbanTask` / `ChatKanbanTasks` for `/sessions/kanban-tasks` (unique key = board + taskID).
4. **State + navigation (`ConduitViewModel.kt`, `ui/ConduitApp.kt`)**:
   - `ConduitUiState` (`ConduitViewModel.kt:196+`) already groups feature screens as booleans
     near L223-345 (`showCron`, `showMcp`, …, `showArtifacts`, `showPages`, `showWorkspace`,
     `showLocalLive`). Add `showTasks: Boolean = false` and `showInbox: Boolean = false` plus
     their data (`kanbanBoards`, `kanbanBoard`, `kanbanBoardSlug`, `kanbanTaskDetail`, loading/error
     flags; `feeds`, `feedReports`, `feedReportsNext`, `feedReportsLoading`, listener status).
   - Add `openTasks()`/`closeTasks()` and `openInbox()`/`closeInbox()` next to `openCron()`
     (L1120-1125), `openPages()` (L3183-3188), `openWorkspace()` (L3260-3280); clear them in the
     disconnect reset block (~L729-737) alongside `showArtifacts`/`showPages`/`showWorkspace`.
   - `ConduitApp.kt` `when` switch (L142-159): insert `state.showTasks -> TasksScreen(state, vm)`
     and `state.showInbox -> InboxScreen(state, vm)` before `ChatScreen`/`SessionsScreen`.
   - `SessionsScreen` overflow `DropdownMenu` (L262-340): add a "Tasks" item (show when the
     Kanban plugin answered `/boards`; or always show and let `TasksScreen` render a short
     "Kanban isn't available on this host" empty state after the failed load) and an "Inbox"
     item gated on `"feeds" in state.capabilities` (same pattern as "Live Pages" L303-310). The
     menu is the established Android entry point; iOS puts Tasks in the bottom tab bar and Inbox
     as an optional tab, but Android's single-switch shell should follow the existing menu pattern.
   - Chat composer line: in `ChatScreen` (L523+) render open tasks from
     `extras`/`/sessions/kanban-tasks` above the input; poll every 15 s while open tasks exist;
     tap → `openTasks()` and select `board` + task id (iOS `AppState+ChatKanbanTasks.swift:47-53`).
   - Tasks screen contents (v1 sensible scope): board dropdown from `GET /boards` (always send
     `?board=<selected slug>` on board/task calls), lanes from `GET /board` (or `/workflow` for
     labels/manual-move allow-list), cards, task detail sheet/screen (`GET /tasks/{id}` poll 4 s)
     with title/body edit, status move, comments, assignee reassign, reclaim, delete (confirm twice
     per iOS), Specify/Decompose on triage, bulk actions, and optional board admin/orchestration.
     Do not call `/boards/{slug}/switch`. Never send `status:"running"`.
   - Optional live updates: dial `/api/plugins/kanban/events?ticket=&board=&since=<latest_event_id>`;
     on any frame re-read `/board` with a 300 ms coalesce; poll fallback 8 s board / 4 s detail.
5. **Inbox screen contents**: `GET /feeds` drives rows — "All unread" (unread count, critical
   dot), pinned feeds, folders (group name case-insensitive grouping, `FeedFolder` iOS
   `Feeds.swift:519-534`), loose feeds, muted section; unmatched feeds searchable past 8 feeds.
   Feed actions: mark all read, pin, mute, settings sheet (name, folder, pinned, muted, push,
   keep_days, address/token + copy test command, listener toggle/bind, rotate keep_old choice,
   delete). Reports page for a feed or All unread: filters severity + unread-only, `GET /feeds/reports`
   with `before=next` for next page, swipe mark read/unread (`POST /feeds/reports/mark`), report
   detail renders title/severity/time/feed_name/body/links and marks read on open; render links
   only as http(s). New Feed sheet (`POST /feeds` with name + push) then settings.
   Listener address: `127.0.0.1:port` if `listener.hostOnly`, else if `host=="0.0.0.0"` use the
   dashboard host, else `host`; path from feed's `path`; mask token, never log it.
   Refresh feeds on open, pull-to-refresh, foreground, and after any feed/report mutation; poll
   backstop 60 s while active (iOS `V2InboxPage.swift:52-64`).
6. **Empty/unsupported states**: `GET /feeds` live host returns empty `feeds` and listener
   `enabled:false,state:"off"` — show a first-run empty state with "New Feed"; creating the first
   feed turns the listener on. `GET /feeds/reports` returns `reports:[], next:null`. On
   `404 Plugin not found` or capability absent, hide "Inbox". On `/api/plugins/kanban` 404/405,
   hide "Tasks" (or show unavailable) without an error dialog. `inbox.list` is `-32601` on this
   host; do not show a scheduled-jobs Inbox that depends on it.
7. **Safety/timeouts**: feed mutations can be slow; 15 s GET / 20 s write timeouts are reasonable
   (iOS `AppState+Feeds.swift:84-86`). Kanban service uses a 20 s request timeout
   (`KanbanService.swift:509-515`); Specify/Decompose/Estimate call auxiliary LLMs and can take
   much longer — use ≥60 s or no call timeout for those. Show 409/400 `detail` strings verbatim;
   never invent a success when `{"ok":false}` is in a 200 body.
8. **No `.kt` changes made**: this document is the contract only; Android source files are
   unchanged.
