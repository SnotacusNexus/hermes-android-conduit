# Conduit Push — Chat-Extras API Contract (Android)

Source of truth: plugin `/home/snotacus/.hermes/plugins/conduit_push` (installed **v0.290.2**,
capabilities probed 2026-12-17) and iOS app `/home/snotacus/src/hermes-conduit`.
All routes are mounted under:

```
https://<dashboard>/api/plugins/conduit_push/<path>
```

Live samples below were captured from `https://hermes-web.gophernuttz.us` with a dashboard
password-login cookie. They are illustrative and truncated; field shapes are exact.

---

## 1. Conventions for every route

### Auth (same as the rest of the dashboard)
- Sign in once with `POST /auth/password-login`:
  `{"provider":"basic","username":"<user>","password":"<pass>"}` → `200 {"ok":true,"next":"/"}`,
  setting the dashboard session cookie. Send that cookie on every plugin request.
- `HermesApi` (`app/src/main/java/app/hermesconduit/net/HermesApi.kt`) already has an in-memory
  `CookieJar`, `loginPassword(...)` (L74-90), and adds `X-Conduit-Client: android` plus optional
  `Authorization: Bearer <token>` (L68-71). Reuse the same `HermesApi` instance that signed in;
  a new instance loses the in-memory cookie.
- All plugin routes answer with `Cache-Control: no-store`.

### Profile scoping
- Default profile: omit the query parameter entirely.
- Named profile: `?profile=<urlencoded>` (iOS omits it when the profile is `"default"`,
  `DashboardPath.swift:41-44`).
- `?conduit_profile=<name>` is an accepted alias on the same routes (and is what iOS sends on
  routes that need the dashboard process when the plugin advertises `dashboard-profiles`;
  see `NotifierPluginStatus.swift:338-346` and `core.py` `_conduit_route_profile`, L281-313).
  If both are sent with different values the server answers `400`.
- Unknown/refused profile can answer `400`/`403`/`404` (`Plugin not found`). Treat plugin-route
  `404` with detail `Plugin not found` as "plugin off for this profile".

### JSON and errors
- Success bodies are JSON objects, usually with `"ok": true`.
- Errors from FastAPI/plugin are `{"detail":"..."}` with HTTP 400/403/404/405/429/501/502/503/504.
- Booleans are real JSON booleans; numbers are JSON numbers. Many counts are integers; times are
  Unix epoch **seconds as floats** (host clock), not milliseconds.
- `null` is meaningful on several fields (`at`, `text`, `tool`, `cost_usd`, `nudge`,
  `ask_again_in_seconds`, `remaining_s`, `until`). Use nullable types; do not coerce null to `""`.
- Unknown fields must be ignored (iOS parses dictionaries; Android should keep
  `Json { ignoreUnknownKeys = true }`.

### Capability gate
Fetch `GET /api/plugins/conduit_push/capabilities` once after connect. Sample (truncated):

```json
{"ok":true,"version":"0.290.2","capabilities":["gemini-live","qwen-live","...","last-visible","latest-preview","turn-surface","turn-surface-discard","history-page","session-usage","context-baseline","reply-speeds","chat-kanban-tasks","chat-done","chat-on-screen","chat-mute","predict","predict-custom-instructions","side-question","live-steps","chat-live-work","session-takeover"]}
```

| Feature | Capability string | Route |
|---|---|---|
| Done chats | `chat-done` | `GET/POST /chats/done` |
| Last visible row | `last-visible` | `POST /sessions/last-visible` |
| Latest chat preview | `latest-preview` | `POST /sessions/latest-preview` |
| Muted chats | `chat-mute` | `GET/PUT /notifications/muted-chats` |
| Chat on screen | `chat-on-screen` | `PUT /notifications/on-screen` |
| Bots live steps | `live-steps` | `GET /live-steps` |
| Open chat live work/queue | `chat-live-work` | `GET /sessions/live-work` |
| History paging | `history-page` | `POST /sessions/history-page` |
| Chat usage | `session-usage` | `GET /sessions/usage` |
| Context baseline | `context-baseline` | `GET /context/baseline` |
| Reply speeds | `reply-speeds` | `GET /sessions/reply-speeds` |
| Predictive | `predict` (+`predict-custom-instructions`) | `GET/POST /predict` |
| Step summaries | `side-question` | `POST /side-question` |
| Chat Kanban tasks | `chat-kanban-tasks` | `GET /sessions/kanban-tasks` |
| Chat takeover | `session-takeover` | `POST /sessions/takeover` |
| Message surface | `turn-surface` (+`turn-surface-discard`) | `POST /turn-surface`, `POST /turn-surface/discard` |

### Android transport status (what Android has today)
- `ConduitViewModel.kt:333` constructs `HermesApi`, logs in, opens `HermesRpc` (`/api/ws`).
  `HermesRpc.call(...)` talks JSON-RPC; none of these chat-extra routes are JSON-RPC methods —
  they are REST calls through `HermesApi.get(path)` / `HermesApi.post(path, body)`.
- `HermesApi.get` (L108-115) and `.post` (L117-124) return `JsonObject?` and throw
  `ApiException(status, body.take(300))` on non-2xx. `api` is currently `private` in
  `ConduitViewModel`; expose a scoped accessor (or add typed helpers) instead of wiring calls in UI.
- `HermesApi`'s `OkHttpClient` has `readTimeout(0)` (no timeout). `GET /context/baseline` can take
  seconds, `POST /predict` up to `wait_s + 1` (max 31 s), `POST /side-question` up to 111 s, and
  `POST /sessions/history-page` up to 31 s. Add per-call timeouts (`client.newBuilder()` / a
  call timeout or explicit `call.cancel`) before shipping these.
- `HermesApi.post` takes a `JsonObject` only — fine for all POST bodies here. PUT is **not**
  implemented yet: `muted-chats` and `on-screen` need `HermesApi.put(path, body)`.
- Current Android state has none of these features: `Models.kt` has only `SessionRow` from
  `session.list`; the sessions UI (`ConduitApp.kt` `SessionsScreen` L209+, `SessionItem` L330-383)
  shows title/preview and a local-only `pinned` set; `ChatScreen` (L385+) only renders messages,
  no usage/speeds/kanban/live work; there is no predictive, side-question, takeover, turn-surface,
  on-screen reporting, done/mute marks, or history paging.

---

## 2. Done chats — `GET` / `POST /chats/done`

**Plugin:** `dashboard/api/chat_marks.py:55-65` (`chat_marks_store.py`), rate limit 240/min.
**iOS:** `Conduit/Models/ChatDoneMarks.swift` (path L23; body L93; parser L98), calls in
`Conduit/Services/AppState+ChatDone.swift` (POST L72, GET L128).

### GET `/chats/done`
- Query: optional `profile`.
- Response:
  - `ok`: boolean
  - `done`: array of mark objects, newest mark first:
    - `ids`: array of strings (<= 8 chat ids; lineage root + session/alternate ids)
    - `at`: number (Unix seconds when marked)
    - `by`: `"user"` | `"agent"`
- Sample:
```json
{"ok":true,"done":[]}
```
  With marks, shape: `{"ok":true,"done":[{"ids":["2026...","local-..."],"at":1797480000.0,"by":"user"}]}`.

### POST `/chats/done`
- Body (JSON object, max 16 KB):
  - `ids`: array of strings, required, 1..8 cleaned unique ids (control chars stripped, each <=200 chars)
  - `done`: boolean, required
  - (`by` is server-set to `"user"` on this route)
- Response:
  - `ok`: boolean
  - `mark`: `{"ids":[...],"at":number,"by":"user"}` when `done:true`, else `null` (unmarked/open)
- Errors: `400` `"Expected a JSON object"`, `"ids needs the chat's id"`, `"done is true or false"`,
  `"Too many Done changes; try again shortly"`; `503` `"The chat can't be marked right now"`.
- Semantics: marking drops any existing mark sharing an id; a chat is done until someone opens it
  again (new turns do not clear it). Clients should send all known ids (root first) so a
  compaction/renumber still matches.
- Android gap: nothing. `SessionRow` has only `id`, no alternate/root ids; `loadSessions()` only
  stores `sessions` (L385-407). Needs model + GET on list refresh + menu action + POST, and
  treating `SessionItem` (ConduitApp L330) as done (e.g. hide/filter/checkmark).

---

## 3. Unread support: last visible row — `POST /sessions/last-visible`

**Plugin:** `dashboard/api/chat_unread.py:33-51`, `chat_unread.py:38-53` (`last_visible`).
**iOS:** `Conduit/Services/AppState+ChatList.swift:1066-1138` (POST L1091-1095; parser L1124).

- Method/path: `POST /sessions/last-visible`
- Query: optional `profile`.
- Body (max 64 KB):
  - `ids`: array of strings, required, only first **200** text ids are considered.
- Response:
  - `ok`: boolean
  - `sessions`: object mapping chat id → **number (Unix seconds)** of its newest row the chat
    actually shows, or **`null`** when the chat has no such row. Chats the server can't tell for
    (past 200 ids, newest 1000 shown rows are all silence markers, odd timestamp) are **omitted**
    from the object (not `null`).
- Sample:
```json
{"ok":true,"sessions":{"local-cfdfc571d087dca3e58b09b0caf924299408dd1b0924ab129800c16c1fd0a1ef":1797487804.0675864}}
```
- Errors: `400` `"Expected a JSON object with ids"` (non-object / missing `ids` list);
  `503` `"Hermes' chats can't be read right now"`.
- Purpose: count-based unread logic marks a chat unread on hidden/tool/silence rows. Compare this
  time against when the user last viewed the chat; if no newer time, keep it read.
- Android gap: no unread/seen model, no read watermarks, no call. iOS batches at most 200 per
  profile and calls only for chats whose count moved (`refreshLastVisibleIfNeeded`).

---

## 4. Chat list latest preview — `POST /sessions/latest-preview`

**Plugin:** `dashboard/api/chat_previews.py:34-54`, `chat_unread.py:81-93` (`latest_preview`).
**iOS:** `Conduit/Services/ChatLatestPreviews.swift` (parser L98), `AppState+ChatPreviews.swift`
(L16-23 refresh, L87-91 POST, L119-131 display).

- Method/path: `POST /sessions/latest-preview`
- Query: optional `profile`.
- Body (max 64 KB):
  - `ids`: array of strings, required, first **200** text ids.
- Response:
  - `ok`: boolean
  - `sessions`: object mapping chat id → `null` (no shown message) or:
    - `role`: `"user"` | `"assistant"`
    - `text`: string (whitespace folded, prompt cleaned of context footer/picture markers,
      max 300 chars; can be empty for assistant? server keeps assistant text as-is folded)
    - `at`: number (Unix seconds) | null
  - Chats it can't tell for are omitted (same rules as last-visible plus rows whose cleaned text
    is empty).
- Sample (truncated):
```json
{"ok":true,"sessions":{"local-cfdfc571d087dca3e58b09b0caf924299408dd1b0924ab129800c16c1fd0a1ef":{"role":"assistant","text":"Gateway's back, and the plugin's already live — here's the whole picture...","at":1797487804.0675864}}}
```
- Errors: `400` `"Expected a JSON object with ids"`; `503` `"Hermes' chats can't be read right now"`.
- Android note: iOS keys requests by `storedSessionId ?? id`, caches by `(messageCount, lastActivityAt)`,
  and renders `"You: <text>"` when `role == "user"`. Android `SessionRow` has `messageCount` but no
  `lastActivityAt`/stored id, and list UI shows Hermes' `preview` (first prompt) at ConduitApp L357-360.

---

## 5. Muted chats ("chat-mute") — `GET` / `PUT /notifications/muted-chats`

There is **no** `/chat-mute` path; the iOS capability `chat-mute` maps to this route.
**Plugin:** `dashboard/api/notifications.py:412-422`, `chat_mute.py` (`parse` L59, `ChatMuteStore`).
**iOS:** `Conduit/Models/ChatMutes.swift` (path L47; profile path L117; body L122; parser L129),
`Conduit/Services/AppState+ChatMute.swift` (PUT L59, GET L121).

### GET `/notifications/muted-chats`
- Query: optional `profile`.
- Response:
  - `ok`: boolean
  - `chats`: array of active mutes, oldest choice first:
    - `session_ids`: array of strings (the chat's ids, expanded across compressions; first id is
      the chat's first session)
    - `until`: number (Unix seconds when mute ends) | `null` (until unmuted)
    - `remaining_s`: integer seconds left (ceil, >= 0) | `null` (until unmuted)
- Sample:
```json
{"ok":true,"chats":[]}
```
- Errors: `429` `"Too many muted chat requests; try again shortly"`.

### PUT `/notifications/muted-chats`
- Query: optional `profile`.
- Body (max 8 KB):
  - `session_ids`: array of strings, required, 1..16 ids, each non-empty <=200 chars. Send the
    chat's own ids (stored/runtime + alternates), **not** its lineage root, so muting a branch
    doesn't mute the parent; the server expands compressions itself.
  - `mute_s`: required; `null` = until unmuted, `0` = unmute, otherwise number of seconds
    `0 < mute_s <= 366*86400` (366 days).
- Response: same shape as GET (`{"ok":true,"chats":[...]}`), reflecting the updated host state.
- Errors: `400` `"Expected a JSON object with session_ids and mute_s"`,
  `"session_ids must be a list of 1 to 16 chat ids"`, `"mute_s is required: seconds, null for
  until unmuted, or 0 to unmute"`, range errors; `429`.
- Semantics: host hooks skip reply-ready and turn-failed pushes for muted chats (approvals,
  questions, calls still notify). Durations offered in iOS: 15 min / 1 h / 1 day / until unmuted.
- Android gap: needs `HermesApi.put`, mute model, list refresh + chat menu action. No push hooks
  on Android yet, but state should still be shared/honored.

---

## 6. Chat on screen ("chat-on-screen") — `PUT /notifications/on-screen`

There is no `/chat-on-screen` path; capability `chat-on-screen` maps to this route.
**Plugin:** `dashboard/api/notifications.py:300-314`, `chat_on_screen.py` (`parse` L81, `hold` L105).
**iOS:** `Conduit/Services/ChatOnScreen.swift` (path L23, body L79, Tracker L86), sender in
`AppState+ChatOnScreen.swift` (L190 PUT; tracker updates L150+).

- Method/path: `PUT /notifications/on-screen`
- Query: optional `profile`.
- Body (max 4 KB):
  - `device`: string, one of `iphone`, `ipad`, `mac`, `windows`, `linux`, `vision`, `watch`
  - `hold_s`: number, 0..600. `0` releases the hold (no `session_ids` needed).
  - `session_ids`: array of strings, <=16, required non-empty when `hold_s > 0`
- Response:
  - `ok`: boolean
  - `on_screen`: boolean — `true` while a hold is kept, `false` on release (`hold_s: 0`)
- Sample (expected): `{"ok":true,"on_screen":true}` or `{"ok":true,"on_screen":false}`.
- Errors: `400` `"Expected a JSON object with device, session_ids and hold_s"`,
  `"device must be one of ..."`, `"hold_s must be a number of seconds from 0 to 600"`,
  `"A hold needs the chat's session_ids"`; `429` `"Too many on-screen reports; try again shortly"`.
- Semantics: while a turn runs in the open chat and the user is active, renew the hold (iOS
  renews every 30 s stretched, hold = 3 renewals, max 600). Send 0 on leaving chat/app or after
  2 min of no interaction. The host hides "reply ready" pushes for a held chat.
- Android gap: needs put helper; Android has no push notification parity yet, so low priority,
  but implement when chat notifications arrive.

---

## 7. Live steps — `GET /live-steps`

**Plugin:** `dashboard/api/live_steps.py:51-66`, `live_steps.py` (`read` L335-363).
**iOS:** `Conduit/Services/BotLiveSteps.swift` (path L14, parser L35), called per bot in
`AppState+LiveStatusEveryProfile.swift` (L268-269, timeout 6 s).

- Query: optional `profile`; no `session_id` (returns all running chats of the profile).
- Response:
  - `ok`: boolean
  - `steps`: object mapping session id → step object:
    - `phase`: `"thinking"` | `"tool"` | `"approval"` | `"input"`
    - `tool`: string | null (coarse tool category, only when `phase == "tool"`; never tool name)
    - `since`: number | null (Unix seconds when the step began)
    - `agents`: integer (optional; present only when the turn has delegate agents running)
- Stale files (>12 h) or unreadable return `steps: {}`.
- Sample:
```json
{"ok":true,"steps":{}}
```
  Non-empty: `{"ok":true,"steps":{"<session_id>":{"phase":"tool","tool":"terminal","since":1797487800.0,"agents":2}}}`.
- Errors: `400`/`403` for bad profile; `429` `"Too many live-step reads; try again shortly"`.
- Android gap: no bot list/profile polling, no step model. Note: a step is only meaningful for a
  chat the live registry also says is working (iOS reads it for bots with working > 0).

---

## 8. Open chat live work + queue — `GET /sessions/live-work`

**Plugin:** `dashboard/api/live_work.py:160-188`, builder L109-147.
**iOS:** `Conduit/Models/ChatLiveWork.swift` (path L20, route L54, parser L68, agent/queued L72-93),
`AppState+ChatLiveWork.swift` (L20-35 GET, refresh interval 5 s).

- Query:
  - `session_id`: string, required (stored session id; server strips whitespace). Empty → 400.
  - `profile`: optional.
- Response:
  - `session_id`: string (echo)
  - `supported`: boolean — whether this Hermes keeps a session queue (`session_admissions` table)
  - `running`: boolean — whether a turn runs in the gateway
  - `step`: `{"phase":str,"tool":str|null,"since":number}` | `null`
  - `agents`: array of delegate-agent objects (empty when none):
    - `id`: string (child session id)
    - `goal`: string (first line, <=200 chars)
    - `phase`: string, `tool`: string|null
    - `since`: number|null, `started`: number|null (Unix seconds)
  - `queued`: array oldest first, max 20, each:
    - `admission_id`: string
    - `input_id`: string (submission id, may be `""`)
    - `text`: string (<=4000 chars, ellipsis if cut)
    - `status`: `"queued"` | `"started"` | `"unknown"` (unknown = restart cut it off)
    - `sequence`: number
    - `automation`: boolean (`true` = Hermes queued it itself, not the user)
  - `queued_count`: integer (full count, may exceed `queued` length)
  - `started`: array of strings (admission ids whose turn runs now)
- Sample (live probe):
```json
{"session_id":"local-cfdfc571...","supported":true,"running":false,"step":null,"agents":[],"queued":[],"queued_count":0,"started":[]}
```
- Errors: `400` `"session_id is required"`; `404` `"Session not found"`; `504` `"Reading the chat's
  live work took too long"`; `429` `"Too many live-work reads; try again shortly"`.
- Android gap: no live-work reading; Android relies on WS events only and `QueuedPrompt`
  (ConduitViewModel.kt:70) is minimal (`admissionId`, `text`). Needs full model + polling while a
  chat runs/is queued + composer queue dock.

---

## 9. Chat history page — `POST /sessions/history-page`

**Plugin:** `dashboard/api/history.py:89-141`, digest `row_digest` L47-51.
**iOS:** `Conduit/Services/HistoryPage.swift` (path L12, body L37, rebuild L57),
`Conduit/Services/AppState+TranscriptHistory.swift` (L414-430 POST). Capability `history-page`.

- Query: optional `profile`.
- Body (max 64 KB):
  - `session_id`: string, required
  - `limit`: integer >= 0, optional (Hermes caps it)
  - `offset`: integer >= 0, optional (default 0)
  - `order`: string, optional (iOS sends `"latest"` for the newest page; passed through to Hermes)
  - `include_compacted`: boolean, optional (default `false`)
  - `inline_images`: boolean, optional (default `true`)
  - `known`: array of up to 500 fingerprint strings, each exactly **24 lowercase hex chars**
    (SHA-256 of the row's JSON with sorted keys, truncated to 24). Rows whose fingerprint is in
    `known` are sent as placeholders instead of full rows.
- Response: Hermes' own `/api/sessions/{id}/messages` page object, augmented:
  - `session_id`: string, `profile`: string (sample shows echo)
  - `messages`: array; for each original row, either the full raw row object **or**
    `{"conduit_known":"<24-char digest>"}`
  - `row_digests`: array of strings, same length/order as `messages` (the digest of every row)
  - any other Hermes page fields are passed through unchanged.
- Sample (truncated):
```json
{"session_id":"local-cfdfc571...","profile":"default","messages":[{"id":40433,"session_id":"local-cfdfc571...","role":"tool","content":"{\"output\": \"a1111 000..."}],"row_digests":["<24 hex chars>", "..."]}
```
  With known rows, a message can appear as `{"conduit_known":"0123456789abcdef01234567"}`.
- Errors: `400` `"Expected a JSON object"`, `"session_id is required"`,
  `"limit must be a whole number"`, `"offset must be a whole number"`,
  `"include_compacted must be true or false"`, `"inline_images must be true or false"`;
  Hermes' own 400/404 pass through; `501` `"Reading history pages needs a newer Hermes on this host."`;
  `504` `"Reading the chat took too long"`; `429` `"Too many chat history reads; try again shortly"`.
- Android note: client must maintain a map digest → raw row for held rows; rebuild placeholders by
  matching digests, drop `row_digests` before rendering, and fall back to Hermes' own messages route
  on 405/501 or fingerprint mismatch. Android currently opens chats via WS `session.resume` (no
  history paging route usage).

---

## 10. Chat usage — `GET /sessions/usage`

**Plugin:** `dashboard/api/session_usage.py:225-245`, `chat_usage` L161-200.
**iOS:** `Conduit/Models/SessionUsage.swift` (path L30, route L48, parser L53, 404 handling L95-108),
`Conduit/Services/AppState+Usage.swift` (L94-170; calls L149).

- Query:
  - `session_id`: string, required (stored id; server strips)
  - `profile`: optional
- Response (flat object, no `ok` wrapper):
  - `session_id`: string (asked id)
  - `newest_session_id`: string (latest compression continuation, same as session_id if none)
  - `model`: string
  - `started_at`: number|null (chain start, Unix seconds)
  - `compressions`: integer (number of continuation rows)
  - `subagent_runs`: integer
  - `input_tokens`, `output_tokens`, `cache_read_tokens`, `cache_write_tokens`,
    `reasoning_tokens`, `api_call_count`, `tool_call_count`: integers
  - `cost_usd`: number|null (sum of priced rows; **null**, never 0, when nothing was priced)
  - `cost_status`: `"actual"` | `"estimated"` | `"included"` | `"partial"` | `"unknown"`
- Sample (live probe):
```json
{"session_id":"local-cfdfc571...","newest_session_id":"local-cfdfc571...","model":"deepseek-flash","started_at":1797448838.381994,"compressions":0,"subagent_runs":4,"input_tokens":1831442,"output_tokens":575139,"cache_read_tokens":376231808,"cache_write_tokens":0,"reasoning_tokens":256752,"api_call_count":1355,"tool_call_count":239,"cost_usd":1.748495,"cost_status":"estimated"}
```
- Errors: `400` `"session_id is required"`; `404` `"Session not found"` (iOS shows "nothing yet");
  `404` `"Plugin not found"` (plugin off for profile); `501` `"Chat usage needs a newer Hermes on
  this host."`; `504` `"Reading the chat's usage took too long"`; `429` `"Too many chat usage reads;
  try again shortly"`.
- Android note: StatsDialog (`ConduitApp.kt:884`) currently uses WS `session.stats` (context/input/
  output totals only). This route adds cost, cache, compressions, subagent runs, chain totals.

---

## 11. Context baseline before first message — `GET /context/baseline`

**Plugin:** `dashboard/api/context_baseline.py:179-197`, `read_baseline` L160-176.
**iOS:** `Conduit/Services/HermesClient.swift:6371-6411` (`ContextBreakdown`, path L6375,
`baselineRoute` L6379, parser L6394), caller `AppState+Reconciliation.swift:4314-4324`
(timeout 60 s, capability `context-baseline`).

- Query:
  - `model`: string, optional (empty = profile's configured model; route strips whitespace)
  - `provider`: string, optional (empty = profile's provider)
  - `profile`: optional
- Response:
  - `categories`: array of `{"id":string,"label":string,"tokens":integer}`. Known ids/labels in
    order: `system_prompt`/`System prompt`, `tool_definitions`/`Tool definitions`, `rules`/`Rules`,
    `skills`/`Skills`, `memory`/`Memory`. Only positive categories included, always `system_prompt`.
  - `estimated_total`: integer (sum of category tokens)
  - `context_used`: integer (estimated_total capped to window)
  - `context_max`: integer (model's context window; 0 if unknown)
  - `context_percent`: integer 0..100 (rounded; 0 when window unknown)
  - `context_estimated`: boolean (`true`)
  - `context_source`: string (`"baseline"`)
  - `model`: string (resolved model name)
- Sample (live probe):
```json
{"categories":[{"id":"system_prompt","label":"System prompt","tokens":10007},{"id":"tool_definitions","label":"Tool definitions","tokens":15980},{"id":"rules","label":"Rules","tokens":193},{"id":"skills","label":"Skills","tokens":2278},{"id":"memory","label":"Memory","tokens":954}],"estimated_total":29412,"context_used":29412,"context_max":1048576,"context_percent":3,"context_estimated":true,"context_source":"baseline","model":"deepseek-flash"}
```
- Errors: `400`/`403` bad profile; `504` `"Measuring the context took too long"` or
  `"Measuring the prompt took too long"`; `500`/`502` Hermes measurement failure; `429` `"Too many
  context baseline reads; try again shortly"`. Server caches the prompt measurement ~10 min and
  serializes measuring per profile, so first call can take seconds.
- Android note: no context ring / baseline model. iOS only shows this for a brand-new chat before
  first message; treat `context_max <= 0` as unusable.

---

## 12. Reply speeds — `GET /sessions/reply-speeds`

**Plugin:** `dashboard/api/session_usage.py:321-341`, `reply_speed.py:216-248`.
**iOS:** `Conduit/Models/ReplySpeeds.swift` (path L19, route L35, parser L46),
`AppState+ReplySpeeds.swift` (L17-31, capability `reply-speeds`).

- Query:
  - `session_id`: string, required
  - `profile`: optional
- Response:
  - `session_id`: string
  - `replies`: array, oldest turn first:
    - `row_id`: integer|null — Hermes message id of the assistant reply; `null` when that reply
      isn't saved yet (still streaming)
    - `tokens_per_s`: number (1 decimal; >0)
    - `output_tokens`: integer
    - `seconds`: number (2 decimals, writing time)
    - `ended_at`: number (Unix seconds)
- Sample (live probe):
```json
{"session_id":"local-cfdfc571...","replies":[{"row_id":40224,"tokens_per_s":111.6,"output_tokens":1361,"seconds":12.19,"ended_at":1797487404.135298},{"row_id":40462,"tokens_per_s":155.3,"output_tokens":25168,"seconds":162.06,"ended_at":1797487804.0211177}]}
```
- Errors: `400` `"session_id is required"`; `404` `"Session not found"`; `501` `"Reply speed needs
  a newer Hermes on this host."`; `504` `"Reading the chat's reply speeds took too long"`; `429`.
- Android note: no speed UI or model. iOS matches `row_id` to `ChatMessage.rowId` (Android
  `ChatMessage.key` stores row_id string when present, `Models.kt:79`) and shows unsaved speed for
  the newest streaming assistant row.

---

## 13. Predictions — `GET /predict` and `POST /predict`

**Plugin:** `dashboard/api/chats.py:579-623`, `predict.py` (`parse` L115, `answer` L327).
**iOS:** `Conduit/Services/Predictive.swift` (path L35, body L203-235, guesses L242,
turnAnswer L257, HostStatus L180), `AppState+Predictive.swift` (POST L207-232 & L501-517,
GET L542-549), capability `predict`; `custom_instructions` requires `predict-custom-instructions`.

### GET `/predict`
- Query: optional `profile`.
- Response:
  - `ok`: boolean
  - `fast_model`: string|null (profile's `auxiliary.conduit_predict.model`, null if none)
  - `today`: integer (predictions answered today on this host, server local date)
- Sample: `{"ok":true,"fast_model":null,"today":0}`.
- Errors: `400`/`403` bad profile, `429` `"Too many predictions; try again shortly"`.

### POST `/predict`
- Query: optional `profile` (the fork runs under the chat's own profile; rate limit is host-wide).
- Body (max 40960 bytes):
  - `session_id`: string, required, the chat's **runtime** session id (open/live chat)
  - `kind`: `"replies"` | `"draft"` | `"turn"`, required
  - `count`: integer 1..5, optional (default 3; replies/draft complete-message count)
  - `draft`: string <=2000 chars; optional except required with non-blank text for `kind == "draft"`
  - `language`: string <=40 chars, optional
  - `model`: `"chat"` | `"fast"`, optional (default `"chat"`)
  - `wait_s`: number `0 < wait_s <= 30`, optional (default 20; iOS uses 20/4/30 for replies/draft/turn)
  - `custom_instructions`: string <=1000 chars, optional (only send if capability present)
  - `facts`: required for `kind == "turn"`, object:
    - `last_reply_s`: number seconds >= 0
    - `on_screen_s`: number seconds >= 0
    - `check`: integer >= 1
    - `max_checks`: integer, `1 <= check <= max_checks <= 10` (iOS uses 4)
    - `local_time`: string <=60 chars, optional (iOS sends e.g. `"Sunday 09:14"`)
- Response (`{"ok":true, ...answer}`, shape depends on `kind`):
  - common: `parsed`: boolean (false = model answer wasn't the requested JSON, treat as no guesses)
  - `kind == "replies"`:
    - `replies`: array of `{"text":string,"p":number}` (p 0..1, >=0.1, sorted best first, max `count`, text <=200 chars)
  - `kind == "draft"`:
    - `next`: array of `{"text":string,"p":number}` (max 3, text <=60 chars, leading space kept)
    - `replies`: array of `{"text":string,"p":number}` (max `count`, text <=200 chars)
  - `kind == "turn"`:
    - `take_turn`: boolean
    - `why`: string (<=160 chars)
    - `ask_again_in_seconds`: integer|null (clamped 30..900; `null` if `take_turn` true or model said null)
    - `nudge`: string — present only when `take_turn` is true; hidden turn text to send (iOS checks it)
- Sample shape (illustrative): `{"ok":true,"parsed":true,"replies":[{"text":"Sounds good","p":0.7}]}`.
- Errors: `400` validation messages from `predict.py` (`"body must be an object"`,
  `"session_id must be a chat's runtime session id"`, `"kind must be one of replies, draft, turn"`,
  `"count must be a whole number from 1 to 5"`, `"a draft question needs the draft"`,
  `"a turn question needs facts"`, etc.); `404` `"That chat isn't open on the host"` or
  `"That chat's agent isn't loaded on the host"`; `429` `"A prediction for this chat is still
  running"`; `503` `"The host is busy with other predictions; try again shortly"`;
  `501` `"This plugin install is missing predict.py; update the plugin"` or `"This Hermes can't
  answer side questions; update Hermes"`; `504` `"The prediction took too long"`; `502` agent lookup failure.
- Android gap: completely absent. Requires live chat open (runtime id), per-chat concurrency guard,
  suggestion UI, settings (all off by default on iOS), and timeout >= wait_s + 2 s.

---

## 14. Side question (step summaries) — `POST /side-question`

**Plugin:** `dashboard/api/chats.py:753-781`; body check `_side_question_body` L660-675.
**iOS:** `Conduit/Services/ChatStepSummaries.swift` (path L22, body L27-29, answer L32-36),
`AppState+StepSummaries.swift` (ask L110-130, timeout wait+5 s); capability `side-question`.

- Query: optional `profile` (answer runs under chat's own profile; host-wide rate limit).
- Body (max ~241 KB):
  - `session_id`: string, required, <=200 chars, chat's runtime id
  - `question`: string, required, non-empty, <=40000 chars
  - `wait_s`: number, optional default 90, `0 < wait_s <= 110` (iOS sends 100)
- Response:
  - `ok`: boolean (`true`)
  - `text`: string (the answer; server strips; can be empty)
- Sample shape: `{"ok":true,"text":"..."}`.
- Errors: `400` `"body must be an object"`, `"session_id must be a chat's runtime session id"`,
  `"question must be text of at most 40000 characters"`, `"wait_s must be a number of seconds up
  to 110"`; `404` `"That chat isn't open on the host"`; `429` `"This chat's side questions are
  still running"` (max 2/chat); `503` `"The host is busy with other side questions; try again
  shortly"`; `501` Hermes too old / missing side-question support; `504` `"The side question took
  too long"`; `502` agent lookup failure.
- Android gap: no step-summary concept. Requires passing chat's runtime id, a long request timeout
  (~105 s), and non-blocking background call (do not hold the send/socket loop).

---

## 15. Chat Kanban tasks — `GET /sessions/kanban-tasks`

**Plugin:** `dashboard/api/chat_tasks.py:158-178`, `chat_tasks` L126-146.
**iOS:** `Conduit/Models/ChatKanbanTasks.swift` (path L45, route L72, parser L77),
`AppState+ChatKanbanTasks.swift` (L19-35, capability `chat-kanban-tasks`, refresh every 15 s
while open tasks exist).

- Query:
  - `session_id`: string, required (stored session id)
  - `profile`: optional
- Response:
  - `session_id`: string (echo)
  - `supported`: boolean — `false` when no board has the `session_id` column (older Hermes) or
    the sessions table predates chain columns; UI should show nothing rather than "no tasks"
  - `tasks`: array (max 50, sorted oldest→newest by `(created_at, id)`):
    - `id`: string
    - `title`: string (may be `""`)
    - `status`: string (`triage`, `todo`, `scheduled`, `ready`, `running`, `blocked`, `review`, `done`; archived excluded)
    - `assignee`: string|null
    - `board`: string (slug)
    - `board_name`: string
    - `created_at`: number|null
    - `started_at`: number|null
    - `completed_at`: number|null
    - `error`: string|null (only populated while `status == "blocked"`)
- Sample (live probe):
```json
{"session_id":"local-cfdfc571...","supported":true,"tasks":[]}
```
- Errors: `400` `"session_id is required"`; `404` `"Session not found"`; `504` `"Reading the chat's
  Kanban tasks took too long"`; `429` `"Too many chat task reads; try again shortly"`.
- Android gap: no Kanban feature/model. Needs chat-header/composer line and polling while open
  tasks exist.

---

## 16. Chat takeover — `POST /sessions/takeover`

**Plugin:** `dashboard/api/chats.py:132-164`, rules/logic `chat_takeover.py:405-500`.
**iOS:** `Conduit/Services/ChatTakeover.swift` (path L179, maxSessionIDs L180, body L195,
outcome parser L215), `AppState+ChatTakeover.swift` (poll loop L237-282); capability
`session-takeover` (iOS checks before offering).

- Query: optional `profile` (or `conduit_profile`; iOS uses `dashboardProfileParameter`).
- Body (max 4096 bytes):
  - `session_ids`: array of strings, required, 1..4 unique non-empty ids (<=200 chars) of **one**
    chat — its stored id and live/runtime id(s).
- Response:
  - `ok`: boolean (`true`)
  - `status`: string:
    - `"taken_over"` — other process/claims dropped; send again
    - `"free"` — nobody held it; send again
    - `"busy"` — owner is running a turn (or ledger holds it); retry shortly
    - `"same_host"` — this dashboard process itself holds it (another device/web chat); no retry
  - `surface`: string (optional; present with `taken_over`, `busy`, `same_host`; e.g. `"desktop"`,
    `"cli"`, `"tui"`, `"bot"`, `"gateway"`; empty string possible)
- Sample shapes: `{"ok":true,"status":"free"}` / `{"ok":true,"status":"busy","surface":"desktop"}`
  / `{"ok":true,"status":"same_host","surface":"desktop"}`.
- Errors: `400` `"session_ids must list 1 to 4 chat ids"`, `"session_ids must be non-empty strings
  of at most 200 characters"`; `429` `"Too many takeover requests; try again shortly"`;
  `501` `"This Hermes version can't hand a chat over"`; `503` `"Hermes can't read who owns this
  chat right now"`; `504` `"Chat takeover timed out"`.
- Semantics: used after Hermes refuses a send with `SESSION_NOT_OWNED`. On `busy`, poll (iOS polls
  with transient retries up to its wait limit); on `same_host`, show "held on another device/web".
  Android has no takeover handling when `sendPrompt` receives ownership refusal (`ConduitViewModel.kt:527+`).
- Android gap: needs error-detail parsing, PUT/POST helper, retry loop and UI notice; never send
  while the turn is busy.

---

## 17. Turn surface — `POST /turn-surface` (+ `POST /turn-surface/discard`)

**Plugin:** `dashboard/api/chats.py:281-322`, validation `turn_surface.py` (`parse` L722-745,
`parse_discard` L919-930).
**iOS:** `Conduit/Services/TurnSurface.swift` (path L42, discardPath L46, body L106-112,
discardBody L115-118), sender `AppState+TurnSurface.swift` (POST L29-44, discard/retry L60-80);
capabilities `turn-surface` and `turn-surface-discard`.

### POST `/turn-surface`
- Query: optional `profile` (route is `@core.follows_chats`; profile can be `profile` or `conduit_profile`).
- Body (max 256 KB):
  - `session_id`: string, required, chat's runtime id (<=200 chars)
  - `text_sha256`: string, required, lowercase 64-char hex SHA-256 of the **exact** message text
    that will be sent in `prompt.submit` (UTF-8)
  - `surface`: string, required, one of:
    `iphone`, `ipad`, `mac`, `windows`, `linux`, `vision`, `watch`, `carplay`, `siri`, `widget`
  - `input`: `"typed"` | `"spoken"`, optional
  - `heard`: boolean, optional (default false; typed message whose reply is also read aloud)
  - `shared_browser`: boolean, optional (default false; desktop shared browser present)
  - `browser`: object, optional (desktop shared browser page):
    - `url`: string, required if present, `http(s)://` address <=2048 chars
    - `title`: string <=200 chars optional
    - `selection`: string <=2000 chars optional
    - `marks`: array <=9 optional, each:
      - `n`: integer 1..9 unique
      - `what`: string <=120 chars (server normalizes/cuts)
      - `text`: string <=200 chars optional
      - `selector`: string <=300 chars optional (only Conduit-style selectors kept)
      - `link`, `image`: `http(s)://` string <=500 chars optional
- Response:
  - `ok`: boolean (`true`)
  - `recorded`: boolean (`true` when kept for a live chat/authority; `false` when no live record
    to attach to — send still succeeds)
- Sample: `{"ok":true,"recorded":true}`.
- Errors: `400` validation messages (`"body must be an object"`, `"session_id must be a chat's
  runtime session id"`, `"text_sha256 must be the lowercase hex SHA-256 of the message's text"`,
  `"surface must be one of ..."`, `"input must be one of typed, spoken, or left out"`, browser
  errors), `429`? (no dedicated limiter), `500` unexpected.
- Semantics: call just before sending a message; iOS waits at most 600 ms for it and sends anyway
  on failure/slowness. The plugin adds `[Conduit: this message came from ...]` to the turn's
  context only when the next turn's text hash matches.

### POST `/turn-surface/discard`
- Body (max 256 KB): `session_id`: string required, `text_sha256`: 64-char lowercase hex required.
- Response: `{"ok":true,"discarded":boolean}` (`discarded:false` if no report existed; it also
  holds the hash briefly to drop a late report).
- iOS retries transient failures (0/408/429/5xx) after 1 s, 3 s, 9 s; does not retry 4xx
  (`TurnSurface.swift:49-62`).
- Android gap: no surface reporting before sends. Android only sends via JSON-RPC, so it must
  compute SHA-256 over exactly the text passed to `prompt.submit` and report the Android surface;
  `TurnSurface.Place` has no `"android"` value yet — the plugin's `SURFACES` accepts only the
  listed keys, so an Android app must use one of them (likely `"iphone"` is iOS-phone specific;
  `"widget"`/`"siri"` are semantic, so pick policy with the host owner; do not invent `"android"`
  until the plugin adds it, otherwise the route returns 400).

---

## 18. Cross-cutting Android implementation notes

1. **Add transport helpers** (`net/HermesApi.kt`): `put(path, body)` alongside `get`/`post`, and
   optional per-request timeout. Keep the same `CookieJar` and `X-Conduit-Client: android` header.
   Expose the authenticated `HermesApi` from `ConduitViewModel` (`connect()` at L327-372) to a
   dedicated `ConduitExtrasRepository` rather than calling REST inside composables.
2. **Never block UI**: wrap calls in `viewModelScope.launch(Dispatchers.IO)`; guard against stale
   dashboard/profile responses (iOS checks `dashboardID`/profile after await; Android should
   tag requests with `baseUrl` + active profile + generation).
3. **Profiles**: store profile on `SessionRow` if Android adds profile switching; otherwise send no
   `profile` param for the default profile. When a `?profile=` returns `404 Plugin not found`,
   hide the feature rather than erroring.
4. **JSON models**: add kotlinx models to `model/Models.kt` with nullable fields as specified.
   Parse arrays defensively: iOS `compactMap`s malformed rows and drops entries missing required
   keys (`id`, `phase`, `row_id`, etc.); mirror that instead of throwing.
5. **IDs**: read routes (`usage`, `reply-speeds`, `live-work`, `kanban-tasks`, `history-page`,
   `last-visible`, `latest-preview`) want the **stored session id** (`storedSessionId ?? id` on
   iOS); actions that target a live chat (`predict`, `side-question`, `turn-surface`, `takeover`)
   want the **runtime/live id** (and takeover wants all ids of one chat, max 4).
6. **Missing capability / old plugin**: treat `404`/`405` on a plugin path or capability absent
   from `/capabilities` as "feature unavailable", matching iOS `needsPluginUpdate` behavior.
7. **No `.kt` changes made**: this document is the contract only; Android files are unchanged.
