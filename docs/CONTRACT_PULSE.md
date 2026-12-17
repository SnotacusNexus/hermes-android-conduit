# Conduit Push — Pulse API Contract (Android)

Source of truth: plugin `/home/snotacus/.hermes/plugins/conduit_push` (installed **v0.290.2**,
capabilities probed 2026-12-17) and iOS app `/home/snotacus/src/hermes-conduit`.
All routes are mounted under:

```
https://<dashboard>/api/plugins/conduit_push/<path>
```

Pulse is **one per host**, in the dashboard's own Hermes home, so **none of these routes take a
`profile` query parameter**. The host's route module is `dashboard/api/pulse.py` (limiters,
error mapping); business logic lives in `pulse_control.py` + `pulse_*.py` stores.

Live samples below were captured from `https://hermes-web.gophernuttz.us` (plugin 0.290.2,
Pulse currently **off** on that host: `enabled:false`, empty lists) with the dashboard
password-login cookie. They are exact responses, truncated only where noted.

---

## 1. Conventions for every Pulse route

### Auth & transport
- Same dashboard auth as every plugin route: `POST /auth/password-login`
  `{"provider":"basic","username":"<user>","password":"<pass>"}` → `200 {"ok":true,"next":"/"}`
  sets the session cookie. Send that cookie on every request.
- Android `HermesApi` (`app/src/main/java/app/hermesconduit/net/HermesApi.kt`) already has the
  cookie jar, `loginPassword` (L81), `get` (L129), `post` (L134), `put` (L139), `delete` (L144),
  each with an optional per-call `timeoutMs` (`executeJson` L119 applies `call.timeout()`), and
  sends `X-Conduit-Client: android` + optional bearer token.
- **PUT is already implemented** in Android (`api.put`), so `/pulse`, `/pulse/levels` need no
  transport work.
- Every Pulse response sets `Cache-Control: no-store`.

### Body limits, rate limit, errors
- JSON bodies capped at **32 KB** (`PULSE_MAX_BODY_BYTES = 32*1024`, `pulse.py:26`).
- Per-host route limiter: **60 requests / 60 s** (`PULSE_LIMIT`, `pulse.py:27-30`), message
  `"Too many Pulse requests; try again shortly"`.
- Refusals are typed error codes, not prose:
  - `Refused("invalid", ...)` → HTTP **400** with
    `{"detail": {"code": "invalid", "field": "<field>"}}` (`pulse.py:45-49`).
  - Every other `Refused` code → HTTP **409** with `{"detail": {"code": "<code>", ...extra}}`
    (extra keys can include `from`, `days`, `problem`, `error`, `note`).
  - `POST /pulse/backfill` and `POST /pulse/feed/seen` and `POST /pulse/brief_line` also answer
    bare **400** `{"detail": {"code": "invalid", "field": "..."}}` before dispatch.
  - Unexpected failures → plugin `_unexpected` (5xx).
- iOS parses these in `PulseRefusal` (`Conduit/Services/PulseSettings.swift:730-786`): reads
  `detail` JSON, takes `code` and optional `note`. Word known codes in the app; show `note` for
  unknown code when present. Known codes and their iOS wording:
  `reading`, `paused`, `already_read`, `memory_off`, `pulse_off`, `no_home_chat`, `unreadable`,
  `not_running`, `nothing_to_cancel`, `changed`, `invalid`, `past`, `too_far`, `reminders_off`,
  `already_added`, `dismissed`, `expired`, `not_found`, `not_added`, `already_undone`,
  `unknown_event`, `unknown_reminder`.
- Success bodies are JSON objects with `"ok": true` plus route fields (the `ok` wrapper is added
  by `_pulse_route`, `pulse.py:52-62`).
- **Nulls are meaningful** (`home_chat`, `quiet_until`, `next_report_at`, `rest_until`,
  `model`, `default_model`, `night` entries, `due_at`, `place`, …). Parse nullable.
- Epoch times are **Unix seconds as floats** (`at`, `created_at`, `due_at`, `rest_until`,
  `seen_at`, `done_at`, …). Booleans are real JSON booleans.

### Capability gate
Fetch `GET /api/plugins/conduit_push/capabilities` once after connect. The Pulse capability set
present on host 0.290.2:

```json
{"ok":true,"version":"0.290.2","capabilities":["...","pulse","pulse_feed","pulse_model","pulse_nudge","pulse_done","pulse_acted","pulse_acted_chat","pulse_do_it_elsewhere","pulse_do_it_like","pulse_habits","pulse_dismiss","pulse_daily_brief","pulse_found_actions","pulse_note","pulse_asks","pulse_rest","pulse_half_hour","pulse_card_why","pulse_quiet","pulse_learns","pulse_explains","pulse_hours","pulse_dates","pulse_inbox","pulse_look","pulse_proposals","pulse_where","pulse_private","pulse_next","pulse_looks","pulse_spots","pulse_profile_exclusions","pulse_profile_exclusion_toggle","..."]}
```

| Capability | Gates | Route / field |
|---|---|---|
| `pulse` | Settings > Pulse page, `GET/PUT /pulse`, `/pulse/report`, `/pulse/backfill`, `/pulse/memory*`, `/pulse/asks` | `PulseClient.capability` (`PulseSettings.swift:795`) |
| `pulse_feed` | Pulse screen, `/pulse/feed*`, `/pulse/rate`, `/pulse/done`, `/pulse/dismiss`, `/pulse/brief_line`, `/pulse/acted`, `/pulse/learned*`, `/pulse/left_out*`, `/pulse/levels` | `PulseClient.feedCapability` (`PulseFeed.swift:1951`) |
| `pulse_model` | `PUT /pulse` key `model` | `PulseFeed.swift:1953` |
| `pulse_nudge` | `PUT /pulse` keys `nudge`, `memory_daily_tokens`, `followup_daily_tokens` | `PulseFeed.swift:1955` |
| `pulse_done` | `POST /pulse/done`; card Done button | `PulseFeed.swift:1957` |
| `pulse_acted` | `POST /pulse/acted` | `PulseFeed.swift:1959` |
| `pulse_acted_chat` | `/pulse/acted` body key `chat: {profile,id}` | `PulseFeed.swift:1962` |
| `pulse_do_it_elsewhere` | card field `do_it_elsewhere`; `/pulse/acted` key `chat` for a card with a chat, and `new_chat` | `PulseFeed.swift:1965` |
| `pulse_do_it_like` | card field `do_it_like` | `PulseFeed.swift:1967` |
| `pulse_dismiss` | `POST /pulse/dismiss`; card fields `brief`, `dismissed_at` | `PulseFeed.swift:1969` |
| `pulse_daily_brief` | `PUT /pulse` key `brief_time`; morning brief cards | `PulseFeed.swift:1971` |
| `pulse_found_actions` | Done/Do it on report items Pulse found on its own (`item_id == null`) | `PulseFeed.swift:1974` |
| `pulse_note` | `PUT /pulse` key `note`; state field `note` | `PulseFeed.swift:1976` |
| `pulse_asks` | `POST /pulse/asks`; memory item field `asked` | `PulseFeed.swift:1986` |
| `pulse_rest` | `POST /pulse/dismiss` key `until` | `PulseFeed.swift:1979` |
| `pulse_half_hour` | `until: "half_hour"` offered in Not now | `PulseFeed.swift:1983` |
| `pulse_card_why` | card field `why` on non-followup cards | `PulseFeed.swift:1989` |
| `pulse_quiet` | `PUT /pulse` keys `quiet_days`, `quiet_until`; state/feed `quiet_now`/`quiet_ends_at`; notification Quiet-for-today | `PulseFeed.swift:1992` |
| `pulse_profile_exclusions` | state `excluded_profiles`; `PUT /pulse` key `excluded_profiles` | capabilities.py |
| `pulse_profile_exclusion_toggle` | `PUT /pulse` keys `exclude_profile` / `include_profile` | `PulseFeed.swift:1995` |
| `pulse_learns` | ratings/Do it/Done teach levels; `/pulse/learned` semantic | `PulseFeed.swift:1998` |
| `pulse_explains` | card `learned`; `/pulse/left_out*`; `/pulse/learned` `preferences` + `/pulse/learned/reset` | `PulseFeed.swift:2002` |
| `pulse_habits` | `/pulse/learned` `preferences` entries with `scope:"habit"`; reset scope `habit` | capabilities.py |
| `pulse_hours` | `PUT /pulse` key `night`; feed `night`/`brief_time`; rate reason `wrong_time` | `PulseFeed.swift:2005` |
| `pulse_dates` | birthdays/annual dates, `every_year`, `/pulse/left_out` `from:"look_ahead"` | `PulseFeed.swift:2009` |
| `pulse_inbox` | `PUT /pulse` key `inbox_deadlines`; mem items `from_inbox`, `deadline` topic | `PulseFeed.swift:2014` |
| `pulse_look` | `PUT /pulse` key `look_first`; card `looked` | `PulseFeed.swift:2019` |
| `pulse_proposals` | `GET /pulse/feed?proposals=1`, proposal cards, `/pulse/proposals/{id}/add|dismiss|undo` | `PulseFeed.swift:2022` |
| `pulse_where` | `PUT /pulse` key `where`; state `where`, `where_ready`; memory `place` | `PulseFeed.swift:2026` |
| `pulse_private` | `PUT /pulse` key `private_pushes`; state `private_pushes` | `PulseFeed.swift:2029` |
| `pulse_next` | level/topic `next` | capabilities.py |
| `pulse_looks` | `GET /pulse/feed?looks=1`; card `look`, `card_ref`, `subject`, `updated_at`; brief look | `PulseFeed.swift:2032` |
| `pulse_spots` | `PUT /pulse` key `spots`; state `spots` | capabilities.py |

### Android transport status (what Android has today)
- `ConduitViewModel.kt`: `extras: ConduitExtras?` is **private** (L432), created in `connect()`
  alongside `api` (L516-518); `extrasClient.loadCapabilities()` runs once after connect and puts
  the caps in `ConduitUiState.capabilities` (L268, `ConduitViewModel.kt:551-553`). `refreshChatExtras()`
  (L2576) fetches chat extras after caps arrive.
- `ConduitExtras` (`net/ConduitExtras.kt`): `has(cap)` (L55), `call{}` swallows failures and flips
  `available=false` on `404 Plugin not found` (L88-98), `BASE = "/api/plugins/conduit_push"`
  (L332). Every REST helper pattern to copy lives here; calls use `api.get/post/put/delete` with
  `timeoutMs = 15_000` (or longer).
- Nothing Pulse-related exists yet in Android: no models, no screen, no settings section, no
  `PulseClient` equivalent. `Models.kt`/`Extras.kt` have no pulse classes.
- `ConduitApp.kt:141-154` is the screen router (`when { state.showArtifacts -> … state.showPages -> … }`);
  `SessionsScreen` (L235) top-bar overflow menu (L256-340) is where capability-gated entry points
  are added (Artifacts L301-305, Pages L307-311, Workspace L313-319, Host terminals L321-326,
  Local Live L327-332). Pulse should follow that exact pattern.

---

## 2. Pulse state — `GET` / `PUT /pulse`

**Plugin:** `dashboard/api/pulse.py:65-81`; logic `pulse_control.py:state` L949-1047,
`update` L218-369 (`SETTINGS` L190-195), `backfill_estimate` L138-155, `backfill_start` L158-183.
**iOS:** `Conduit/Services/PulseSettings.swift` — `PulseState` model + parser L118-288,
`PulseClient.state()` L811-814, `PulseClient.update(_:)` L821-824, `PulseClient.path` L796;
`AppState+Pulse.swift:36-65` (request routing); UI `Conduit/Views/PulseSettingsViews.swift`
(`PulseSettingsPage` L18, `load()` L1131, `run()` L1182, `change()` L1229).

### GET `/pulse`
- Query: none (no profile).
- Response: full state object (`ok` + fields below). Live sample (host 0.290.2, Pulse off):

```json
{"ok":true,"enabled":false,"running":false,"stale_build":false,"host_problem":"","home_chat":null,"home_problem":"Pulse has no chat titled \"Pulse\" yet; set it up in Settings > Pulse","turn_trouble":null,"home_title":"Pulse","profile":"default","model":null,"default_model":null,"checks":{},"recent":[],"daily_report":true,"report_times":["08:00","13:00","18:00"],"time_zone":"EST","time_zone_set":"","next_report_at":1797512400.0,"report_profiles":"all","other_profiles":["analyst","audit","scout","ta","trader"],"excluded_profiles":[],"memory":true,"memory_counts":{},"followups":true,"followups_active":false,"followup_counts":{},"look_ahead":true,"inbox_deadlines":true,"look_first":true,"where":false,"where_ready":false,"private_pushes":true,"spots":true,"followup_usage":{"checks":0,"tokens":0,"failed":0},"followup_daily_tokens":150000,"followup_tokens_today":0,"followup_daily_tokens_set":false,"nudge":"balanced","note":"","levels":{"followup":"push","deadline":"brief","next":"brief"},"unseen_cards":0,"brief_time":"07:00","quiet_days":[],"quiet_until":null,"quiet_now":"","quiet_ends_at":null,"night":["22:00","07:00"],"night_now":true,"held_cards":0,"memory_chunks":0,"memory_tokens":0,"daily_tokens":300000,"tokens_today":0,"backfill":{"state":"none"},"backfill_days":30,"ratings":{}}
```

Typed fields (all present on 0.290.2; iOS parser treats most as optional for older plugins):

| Field | Type | Notes |
|---|---|---|
| `enabled` | boolean | **Required**; iOS `PulseState.init?` returns nil without it |
| `running` | boolean | tick within `STALE_TICK_S` |
| `stale_build` | boolean | running on an older plugin build |
| `host_problem` | string | `"hermes_too_old"` or `""` |
| `home_chat` | `{id:string,title:string,pinned:boolean}` \| null | Pulse's chat |
| `home_problem` | string | problem text incl. trouble line, joined by `\n` |
| `turn_trouble` | `{failed:int,since:number,detail:string,line:string}` \| null | consecutive failed turns |
| `home_title` | string | default `"Pulse"` |
| `profile` | string \| null | profile Pulse runs in (iOS trims/empties→null) |
| `model` | `{provider:string,model:string}` \| null | null = Default (chat's own model) |
| `default_model` | `{provider,model}` \| null | what Default runs on |
| `checks` | `{state:string: int}` | check counts by state |
| `recent` | array of `{at:number,kind:string,state:string,detail:string}` | last 5 probe/report attempts |
| `daily_report` | boolean | |
| `report_times` | array of `"HH:MM"` strings | |
| `time_zone` | string | resolved IANA/abbrev zone (e.g. `"EST"`) |
| `time_zone_set` | string | `""` = automatic |
| `next_report_at` | number \| null | null when `daily_report` off |
| `report_profiles` | `"all"` \| `"this"` | |
| `other_profiles` | array of strings | profiles read when `"all"` |
| `excluded_profiles` | array of strings | profiles left out by name |
| `memory` | boolean | |
| `memory_counts` | `{kind:string: int}` | open items by kind |
| `followups` | boolean | switch value |
| `followups_active` | boolean | on AND memory on (0.290.2 extra; iOS ignores) |
| `followup_counts` | `{string:int}` | (0.290.2 extra; iOS ignores) |
| `look_ahead` | boolean | daily 2-week look ahead (newer plugin; iOS reads in Settings UI) |
| `inbox_deadlines` | boolean \| null | `null` from older plugin |
| `look_first` | boolean \| null | |
| `where` | boolean \| null | Where you are |
| `where_ready` | boolean | phone shares location in background |
| `private_pushes` | boolean \| null | |
| `spots` | boolean \| null | Walking past |
| `followup_usage` | `{checks:int,tokens:int,failed:int}` | (0.290.2 extra) |
| `followup_daily_tokens` | int | budget |
| `followup_tokens_today` | int | |
| `followup_daily_tokens_set` | boolean | budget set by hand vs nudge level |
| `nudge` | `"gentle"` \| `"balanced"` \| `"eager"` | |
| `note` | string | <= 1500 chars |
| `levels` | `{kind: string: "push"\|"screen"\|"brief"\|"off"}` | (0.290.2 extra; iOS ignores) |
| `unseen_cards` | int | (0.290.2 extra; iOS ignores) |
| `brief_time` | `"HH:MM"` | morning brief |
| `quiet_days` | array of ints 0-6 | Monday=0 … Sunday=6 |
| `quiet_until` | number \| null | epoch seconds |
| `quiet_now` | `""` \| `"until"` \| `"day"` | |
| `quiet_ends_at` | number \| null | |
| `night` | `[from,to]` two `"HH:MM"` \| `[]` | iOS models nil for `[]`/invalid/equal times |
| `night_now` | boolean | (0.290.2 extra; iOS ignores) |
| `held_cards` | int | held for brief (0.290.2 extra) |
| `memory_chunks` | int | |
| `memory_tokens` | int | |
| `daily_tokens` | int | memory daily budget |
| `tokens_today` | int | |
| `backfill` | object | `{"state":"none"}` or `{state,from,to,days,narrow,unreadable}` |
| `backfill_days` | int 1..365 | last asked |
| `ratings` | `{kind: {"yes":int,"no":int}}` | |

`backfill.state` is one of `none`, `reading`, `paused`, `done`, `cancelled`; `from`/`to` are
epoch seconds, `days` int|null, `narrow` boolean, `unreadable` array of strings.

### PUT `/pulse`
- Body (max 32 KB): JSON object with **any subset** of `SETTINGS` (unknown keys refused).
- Keys and validation (`pulse_control.update` L218-369):
  - booleans: `enabled`, `memory`, `followups`, `daily_report`, `look_ahead`, `inbox_deadlines`,
    `look_first`, `where`, `private_pushes`, `spots`
  - `report_profiles`: `"all"` | `"this"`
  - `excluded_profiles`: array of <=64 non-empty profile names (<=40 chars each), replaces list
  - `exclude_profile` / `include_profile`: one profile name (<=40 chars); changes stored list in
    place (mutually exclusive with `excluded_profiles`); refused `changed` if CAS loses 8 times
  - `report_times`: array of 1..12 `"HH:MM"` strings
  - `brief_time`: one `"HH:MM"` string
  - `time_zone`: IANA name or `""` (<=64 chars)
  - `model`: `{provider?: string <=100, model: string <=200}` (non-blank) or `null` (chat's own)
  - `nudge`: `"gentle"` | `"balanced"` | `"eager"`
  - `memory_daily_tokens`: int 10 000..5 000 000
  - `followup_daily_tokens`: int 10 000..5 000 000 or `null` (follow nudge)
  - `note`: string <= 1500 code points (stripped; only `\n`/`\t` control chars allowed), `""` clears
  - `quiet_days`: array of unique ints 0..6 (Monday=0)
  - `quiet_until`: `null` | `"today"` | `"YYYY-MM-DD"` | epoch seconds (future, <= 1 year ahead)
  - `night`: `["HH:MM","HH:MM"]` (start != end) or `[]` for none
- All values validated before any write; one bad value changes nothing.
- Response: **the new state** (same shape as GET).
- Errors: 400 `{"detail":{"code":"invalid","field":"<key>"}}`; 409 `{"code":"changed"}` (toggle race).
- iOS `update` refs: `PulseSettings.swift:821-824`; Settings UI calls `change([...])` in
  `PulseSettingsViews.swift:1229`, `saveNote` L1221, `setModel` L943, `editTimes` L1267,
  `quietPulseForToday` `AppState+Pulse.swift:196-239` (sends `{"quiet_until":"today"}`).

### POST `/pulse/report`
- Body: `{}` (ignored). Asks Pulse for a report now; answers `{"ok":true}` (no state).
- Errors: 409 `{"code":"pulse_off"}` while Pulse is off.
- iOS: `PulseClient.sendReport()` `PulseSettings.swift:826-828`; button `PulseSettingsViews.swift:723`.
- Android: only show when `"pulse"` and state `enabled`.

### POST `/pulse/backfill`
- Body: `{"action": "estimate"|"start"|"stop"|"cancel", "days"?: 1..365}`
- Response:
  - `action:"estimate"` → `{"ok":true,"estimate":{days,from,to,chats,chars,chunks,tokens,daily_tokens,days_needed,unreadable}}`
    (iOS `PulseBackfillEstimate` `PulseSettings.swift:510-539`).
  - others → `{"ok":true, ...state}` (full state; `backfill` reflects step).
- Errors: 400 invalid (`field` `action` or `days`); 409 codes `reading` (`from`), `paused` (`from`),
  `already_read` (`days`), `memory_off`, `no_home_chat` (`problem`), `unreadable` (`error`),
  `not_running`, `nothing_to_cancel`, `changed`.
- iOS: `estimate(days:)` `PulseSettings.swift:830-834`, `backfill(_:days:)` L836-841; UI
  `PulseSettingsViews.swift:970-1051` (Start/Carry on/Pause/Cancel/estimate).

### GET `/pulse/memory`
- Query: optional `kind` — one of `pulse_memory.ALL_KINDS` (`commitment`, `promise`, `intention`,
  `interest`, `fact`, `watch`, `deadline`); unknown kind → 409/400 `invalid` field `kind`.
- Response: `{"ok":true,"items":[...]}` open items, most recently mentioned first, max 200.
- Item fields (`pulse_control.items` L419-444; iOS `PulseMemoryItem` `PulseSettings.swift:575-619`):
  - `id`: int (required by iOS; rows without int `id` or string `text` dropped)
  - `kind`: string
  - `text`: string
  - `evidence`: string
  - `explicit`: boolean
  - `due`: string (as chat said it, `""` possible)
  - `due_at`: number|null
  - `mentioned_at`: number|null
  - `profile`: string
  - `chat_id`: string (empty for inbox/asked)
  - `every_year`: string (`"MM-DD"` or `"YYYY-MM-DD"`, `""` otherwise)
  - `occasion`: string (what the yearly date is; 0.290.2; iOS ignores)
  - `from_inbox`: boolean
  - `sender`: string
  - `asked`: `"chat"` | `"screen"` | `""` (0.290.2; iOS ignores)
  - `logged_at`: number|null (inbox item `valid_from`, else null)
  - `place`: `{words:string, on:"arrive"|"leave", saved:string|null}` | null
- Live sample (Pulse off → empty store):
```json
{"ok":true,"items":[]}
```
- iOS: `PulseClient.memory()` `PulseSettings.swift:843-849`; memory list UI
  `PulseSettingsViews.swift:1339-1464`.

### GET `/pulse/followups`
- Response: `{"ok":true,"followups":[...]}` newest decision first, max 200. Each:
  - `id`: int (item id)
  - `text`, `evidence`, `profile`, `chat_id`: strings
  - `message_id`: int|null
  - `decision`: string (default `"waiting"`)
  - `why`, `news`: strings
  - `checks`: int
  - `next_check_at`: number|null
  - `updated_at`: number
- Live sample:
```json
{"ok":true,"followups":[]}
```
- iOS does not parse `/pulse/followups` in `PulseClient` (agent/CLI data); Android may skip or show
  a list.

### POST `/pulse/asks`
- Body: `{"what": string (<= ~2000, required, whitespace-folded), "when"?: "YYYY-MM-DD" |
  "YYYY-MM-DDTHH:MM" (Pulse's zone), "at"?: epoch seconds (wins over "when")}`. Neither time =
  tomorrow morning.
- Response: `{"ok":true,"item":{"id":int,"text":string,"due":string,"due_at":number|null,"at":number}}`
  (`at` = when it comes up; server strips `at_local`).
- Errors: 400 invalid `field:"what"`; 409 `past`, `too_far`, `pulse_off`, `reminders_off`
  (memory or follow-ups off).
- iOS: `PulseClient.ask(what:at:)` `PulseSettings.swift:853-860` (sends `{"what", "at": epoch}`);
  screen `+` in V2PulsePage.

### POST `/pulse/memory/forget`
- Body: `{"id": int >= 1}` (required).
- Response: `{"ok":true,"forgotten":boolean}` (`false` if the item wasn't open).
- Errors: 400 invalid `field:"id"`.
- iOS: `PulseClient.forget(id:)` `PulseSettings.swift:863-866`; undo bar
  `V2PulsePage.swift:1287-1307`; memory list `PulseSettingsViews.swift:1374-1381`.

### GET `/pulse/feed`
- Query: `proposals=1` (include suggestion cards, kind `"proposal"`, and count them unseen);
  `looks=1` (each card carries `look`, `card_ref`, `subject`, `updated_at`; brief look parts).
  Both default off; iOS builds query at `PulseFeed.swift:1224-1227`.
- Response (`pulse_control.feed` L544-627; iOS `PulseFeedPage` `PulseFeed.swift:843-904`):
  - `cards`: array of Pulse card objects (see §3; newest first, max `pulse_learning.CARDS`)
  - `unseen`: int
  - `levels`: `{kind: "push"|"screen"|"brief"|"off"}`
  - `home_chat_id`: string (`""` when none/off)
  - `profile`: string (Pulse's profile, default `"default"`)
  - `quiet_now`: `""` | `"until"` | `"day"`
  - `quiet_ends_at`: number|null
  - `trouble`: string (`""` while turns get through)
  - `night`: `["HH:MM","HH:MM"]` | `[]`
  - `night_now`: boolean (0.290.2; iOS ignores)
  - `brief_time`: `"HH:MM"`
- Live samples (Pulse off, empty list) — both `GET /pulse/feed` and
  `GET /pulse/feed?proposals=1&looks=1`:
```json
{"ok":true,"cards":[],"unseen":0,"levels":{"followup":"push","deadline":"brief","next":"brief"},"home_chat_id":"","profile":"default","quiet_now":"","quiet_ends_at":null,"trouble":"","night":["22:00","07:00"],"night_now":true,"brief_time":"07:00"}
```
- No dedicated limiter beyond the shared one. Errors: 409/400 from store.
- iOS: `PulseClient.feed(proposals:looks:)` `PulseFeed.swift:1217-1222`; screen refresh loop
  `V2PulsePage.swift:51-67` and `333-364` (every 60 s while visible and scene active).

### POST `/pulse/feed/seen`
- Body: `{"ids": [int,...] up to 500 | null, "proposals"?: boolean}` — `ids:null` marks every card
  the app's feed shows; `proposals:true` includes suggestion cards as `?proposals=1` does.
- Response: `{"ok":true,"seen":int}`
- Errors: 400 `{"detail":{"code":"invalid","field":"ids"}}` when `ids` missing or bad (non-int /
  >500 / not list-or-null); invalid `proposals`.
- iOS: `PulseClient.markSeen(_:proposals:)` `PulseFeed.swift:1254-1258`; auto-call once per visit
  when `unseen > 0` (`V2PulsePage.swift:2415`).

### POST `/pulse/proposals/{proposal_id}/add|dismiss|undo`
- Path param `proposal_id`: int (the suggestion card's `proposal.id`).
- Body: `{}` (unused).
- Response: `{"ok":true,"proposal":{...}}` where proposal is:
  - `id`: int
  - `kind`: `"add_event"` | `"add_reminder"`
  - `line`: string (human line, e.g. `"Add to Personal: Dinner at Nopa, Sat 25 Oct, 19:00 to 21:00"`)
  - `state`: `"waiting"` | `"adding"` | `"added"` | `"changed"` | `"failed"` | `"not_added"` |
    `"expired"` | `"removing"` | `"removed"` (unknown state → iOS drops proposal)
  - `note`: string (optional; phone's reason for `failed`/`changed`)
  - `expires_at`: number|null
  - `change_id`: string (present when `state=="adding"` — phone change to apply)
  - `undo_id`: string (present when `state=="removing"` — delete change to apply)
- `add` errors (409): `already_added`, `dismissed`, `expired`, `not_found`, or phone-store code
  (`unknown_event`, `unknown_reminder`, …) with `note`.
- `dismiss` errors (409): `already_added`, `dismissed`, `expired`, `not_found`.
- `undo` errors (409): `not_added`, `already_undone`, or phone-store code with `note`.
- iOS: `addProposal`/`dismissProposal`/`undoProposal` `PulseFeed.swift:1231-1250`; UI handlers
  `V2PulsePage.swift:2610-2690`; applies `change_id`/`undo_id` via phone change queue
  (`applyPulseApproval`, `kind` from `phoneChangeKind`). An Android build with no phone
  calendar/reminders store cannot apply the change; still show state from feed/card.
- Android: gate on `"pulse_proposals"` and render only for kind `"proposal"` cards from
  `?proposals=1`.

### POST `/pulse/rate`
- Body: `{"card": int, "rating": "up"|"down", "reason"?: "not_relevant"|"already_knew"|
  "too_late"|"too_often"|"wrong_time"}` (reason only for `down`; iOS omits reason on up).
- Response: `{"ok":true,"learned":[lesson...], "rest_until": number|null}` — `rest_until` only
  set for `reason:"wrong_time"` (when card comes back); else null.
  Lesson shape in §2 `/pulse/learned`.
- Errors: 409 `pulse_off` (rating refused while Pulse off), 400 invalid (`field` `card` /
  `rating` / `reason`).
- Semantics: `wrong_time` swipes the card away until a better time and keeps that kind's pushes
  out of that part of day. `asksPulseDownReason` (`PulseFeed.swift:1631`) — follow-ups always ask
  reason; report items ask only with `pulse_learns`. `wrong_time` offered only with `pulse_hours`
  (`PulseDownReason.offered` `PulseFeed.swift:703`).
- iOS: `PulseClient.rate(card:up:reason:)` `PulseFeed.swift:1262-1268`; `PulseRated` L2158-2162;
  UI `V2PulsePage.swift:2435-2500`, reason sheet L449-453.

### POST `/pulse/done`
- Body: `{"card": int, "done": boolean}` — `done` required (`false` = Undo).
- Response: `{"ok":true,"changed":boolean}`
- Semantics: follow-up / report-item card only (`pulse_learning.action_card`; other kinds → 400
  invalid `field:"card"`); `done:true` closes the promise behind it, no rating. Report items
  Pulse found on its own need `pulse_found_actions` on the client.
- Errors: 400 invalid `card` / `done`; 409 `pulse_off`.
- iOS: `PulseClient.markDone(card:done:)` `PulseFeed.swift:1273-1276`; UI `V2PulsePage.swift:2538`,
  eligibility `canMarkPulseCardDone` `PulseFeed.swift:1543`.

### POST `/pulse/dismiss`
- Body: `{"card": int, "dismissed": boolean, "until"?: "half_hour"|"later_today"|"tomorrow"|
  "next_week"}` — `dismissed` required; `until` only with `dismissed:true` and `pulse_rest`
  (`half_hour` only with `pulse_half_hour`). No `until` = away for good.
- Response: `{"ok":true,"changed":boolean,"rest_until": number|null}`
- Errors: 400 invalid `card` / `dismissed` / `until`; 409 `pulse_off`.
- iOS: `PulseClient.dismiss(card:dismissed:until:)` `PulseFeed.swift:1310-1316`; `PulseDismissal`
  L2152-2155; `PulseRest` choices L2040-2149 (`choices(now:night:brief:halfHour:)` L2084); UI
  `V2PulsePage.swift:501-513, 2501-2537`; "Don't bring it back" eligibility
  `canPutPulseCardAwayForGood` `PulseFeed.swift:1567`.

### POST `/pulse/brief_line`
- Body: `{"card": int, "item": int, "mark": "done"|"rest"|null}` — `mark` key required (`null` =
  Undo).
- Response: `{"ok":true,"changed":boolean}`
- Semantics: Done (`"done"`) closes remembered item; Not now (`"rest"`) keeps it out of brief and
  report for a week; `null` undoes.
- Errors: 400 invalid `mark` / `card` / `item`; 409 `pulse_off`.
- iOS: `PulseClient.markBriefLine(card:item:mark:)` `PulseFeed.swift:1283-1292`;
  `PulseBriefLine` `PulseLook.swift:299-334`; UI `V2PulsePage.swift:2571-2608`.

### POST `/pulse/acted` (Do it)
- Body: `{"card": int, "chat"?: {"profile": string, "id": string}, "new_chat"?: boolean}`
  - `chat` names the chat Do it used when it is not the card's own (bot Bot Chat) — needs
    `pulse_acted_chat`; `new_chat:true` (only when `chat` absent) for a new chat opened in place
    of the card's own — needs `pulse_do_it_elsewhere`.
- Response: `{"ok":true,"booked":boolean}` (whether a check was booked).
- Semantics: Pulse later reads the chat and marks the card done if it got done. Pure notification
  to the host; call after opening the chat/composer.
- Errors: 400 invalid `card`; 409 `pulse_off`.
- iOS: `PulseClient.acted(card:chat:newChat:)` `PulseFeed.swift:1298-1303`; UI
  `V2PulsePage.swift:2245, 2278`; Do-it routing rules `pulseDoItOpensOwnChat` (`PulseFeed.swift:1509`),
  `pulseDoItMessage` L1530, `actionMessage` L334-363.

### GET `/pulse/learned`
- Response (`pulse_control.learned` L745-761; iOS `PulseLearned` `PulseFeed.swift:907-944`):
  - `lessons`: array newest first, each:
    - `id`: int (required by iOS)
    - `kind`: string (a card kind or topic; `"everything"` for reset-all)
    - `what`: string (`"level"`, `"rule"`, `"sooner"`, `"seen"`, `"reset"`, `"part"`) — required
    - `value`: string (level, rule topic, reset scope/value, part of day)
    - `cause`: string (`"set"`, `"2 thumbs down"`, `"too often"`, …)
    - `created_at`: number|null
    - `chat_id`: string, `profile`: string, `card_id`: int|null (0.290.2; iOS ignores)
    - `text`: string (English description; iOS ignores)
    - `chat_title`: string (added for reset lessons about a chat; iOS reads it)
  - `levels`: `{kind: "push"|"screen"|"brief"|"off"}`
  - `preferences`: array strongest first, each (`PulsePreference` `PulseFeed.swift:949-1096`):
    - `scope`: `"all"` | `"kind"` | `"place"` | `"timely"` | `"loud"` | `"quiet"` | `"habit"`
    - `value`: string (kind, `"chat:<profile>:<chat id>"`, `"area:<name>"`, `"source:<src>"`,
      `"yes"`/`"no"`, `""` for all)
    - `effect`: number (log-odds; habit entries omit it, iOS treats as 0)
    - `useful`: number, `votes`: number (fractions possible)
    - `pushes`: int
    - `chat_title`: string (for chat places)
    - `profile`, `chat_id`: strings on `place` entries for chats
    - `quiet`: array of `"morning"|"midday"|"evening"` (habit)
    - `acts_in`: array of those + `"night"` (habit)
    - `parts`: `{part: {"acted":int,"pushes":int}}` (habit)
- Live sample:
```json
{"ok":true,"lessons":[],"levels":{"followup":"push","deadline":"brief","next":"brief"},"preferences":[]}
```

### POST `/pulse/learned/undo`
- Body: `{"id": int}` (lesson id).
- Response: `{"ok":true,"undone":boolean, ...learned}` (same as GET `/pulse/learned` + `undone`).
- Errors: invalid `id`; 409 `pulse_off`.
- iOS: `PulseClient.undo(lesson:)` `PulseFeed.swift:1324-1328`; UI `V2PulsePage.swift:2858`.

### POST `/pulse/learned/reset`
- Body: `{"scope": "kind"|"place"|"timely"|"loud"|"quiet"|"habit"|"everything", "value": string}`
  (`value` `""` for everything; scope `"everything"` with no `value` also accepted — iOS sends
  `{"scope":"everything","value":""}`). Refused for `scope:"all"` (reset-all is only `everything`).
- Response: `{"ok":true,"reset":{lesson}, ...learned}` — the reset lesson (undoable via
  `/pulse/learned/undo`) plus current learned state.
- Errors: 409 `pulse_off`; 400 invalid `scope` / `value`.
- iOS: `PulseClient.reset(_:)` `PulseFeed.swift:1339-1345`; UI `V2PulsePage.swift` What Pulse
  learned reset buttons.

### GET `/pulse/left_out`
- Response: `{"ok":true,"left_out":[...]}` (max 100; learning's/user's rules' first).
- Entry (`pulse_control.left_out` L848-885; iOS `PulseLeftOut` `PulseFeed.swift:1130-1211`):
  - `id`: int (required, candidate id)
  - `text`: non-empty string (required)
  - `kind`: string (report topic)
  - `decision`: `"quieted"|"muted"|"off"|"over_limit"|"skipped"|"not_picked"|"resting"|"unanswered"`
  - `skip`: string (`"done"`, `"covered"`, `"underway"`, `"raised"`, `"rated"`, `"minor"`,
    `"shapeless"`, or reason for `skipped`/`resting`)
  - `learned`: factor object | null (`scope,value,effect,useful,votes,[profile,chat_id,chat_title]`)
  - `why`: string, `value`: number|null, `origin`: string, `source`: string, `area`: string
  - `profile`, `chat_id`, `chat_title`: strings
  - `item_id`: int|null, `due_at`: number|null
  - `card_id`: int|null (card Bring it up already made, if any)
  - `created_at`: number
  - `from`: `"report"` | `"look_ahead"`
- Live sample:
```json
{"ok":true,"left_out":[]}
```
- iOS: `PulseClient.leftOut()` `PulseFeed.swift:1348-1352`.

### POST `/pulse/left_out/bring_up`
- Body: `{"id": int}` (candidate id from left_out).
- Response: `{"ok":true,"card":{...}}` — the full Pulse card object as `/pulse/feed` would list it
  (without `look`/`card_ref` unless feed asks; includes `kanban_task`/`do_it_elsewhere`/`do_it_like`
  when applicable).
- Errors: 400 invalid `field:"id"`; 409 `pulse_off` (also refused for surfaced/empty candidate).
- iOS: `PulseClient.bringUp(_:)` `PulseFeed.swift:1356-1360`.

### PUT `/pulse/levels`
- Body: `{"kind": string, "level": "push"|"screen"|"brief"|"off"}`
- Response: `{"ok":true, ...learned}` (learned object with its new lesson).
- Errors: 409 `pulse_off`; 400 invalid `kind` / `level`.
- iOS: `PulseClient.setLevel(_:for:)` `PulseFeed.swift:1330-1334`; UI `V2PulsePage.swift:2830`.

---

## 3. Pulse card shape + actions

A card is one thing Pulse brought the user: `"followup"`, `"noticed"` (one report item),
`"report"`, `"brief"`, `"proposal"` (suggestion). Server builder:
`pulse_learning.card_entry` (`pulse_learning.py:587-607`) + `pulse_control.feed` extras L587-610.

### Card fields (as listed by `/pulse/feed`)
| Field | Type | Notes |
|---|---|---|
| `id` | int | **required**; iOS drops card without it |
| `kind` | string | `followup` / `noticed` / `report` / `brief` / `proposal` |
| `item_id` | int\|null | remembered item behind it; null for found-on-its-own report items and report/brief |
| `level` | string | `"push"` \| `"screen"` \| `"brief"` |
| `title`, `quote`, `news`, `why` | string | `news` is Hermes' reply (markdown except followups); `why` may be `""` without `pulse_card_why` |
| `profile`, `chat_id`, `chat_title` | string | `chat_id ""` for no-chat cards |
| `message_id` | int\|null | Hermes message id (chat Pulse mark) |
| `topic` | string | report topic (`commitment`, `promise`, `date`, `follow-up`, `reminder`, `watch`, `intention`, `interest`, `fact`, `deadline`, `next`) |
| `created_at`, `seen_at`, `briefed_at` | number\|null | |
| `brief` | string | morning brief id it belongs to; `""` otherwise (needs `pulse_dismiss`) |
| `dismissed_at` | number\|null | swiped / wrong-time put away |
| `rest_until` | number\|null | when it comes back as new; null = for good |
| `done_at` | number\|null | |
| `done_by` | string | `""`, `"user"`, `"pulse"`, `"moved"`, `"calendar"` |
| `rating` | string | `"up"` \| `"down"` \| `""` |
| `reason` | string | down reason |
| `rated_at` | number\|null | |
| `back` | string | `""`, `"unsent"`, `"not_done"` (came back after stalled Do it) |
| `back_acted_at` | number\|null | |
| `acted_at` | number\|null | last Do it tap (in-progress marker) |
| `learned` | factor\|null | `{scope,value,effect,useful,votes}` (needs `pulse_explains`) |
| `looked` | array of strings | `calendar`, `phone`, `contacts`, `maps`, `web`, `location` (needs `pulse_look`) |
| `kanban_task` | string | present only for worker-chat cards (`""` unknown task) |
| `do_it_elsewhere` | string | present when `pulse_do_it_elsewhere` applies: `"gateway"` \| `"idle"` |
| `do_it_like` | `{route:"bot"\|"new"\|"own", profile:string}` | present with `pulse_do_it_like` |
| `proposal` | object | present on proposal cards (shape §2 proposals) |
| `look` | object | only with `?looks=1` (see below) |
| `card_ref` | string | only with `?looks=1`, `"pc_<id>"` |
| `subject` | string | only with `?looks=1`, e.g. `"item:41"`, `"job:default:3"` |
| `updated_at` | number\|null | only with `?looks=1`; rewritten card |

### Derived client state (iOS rules, `PulseFeed.swift:178-300`)
- **Cleared**: `done_at != null || dismissed_at != null || (isProposal && proposal?.isOpen != true)`.
- **Held**: `level == "brief" && briefed_at == null`.
- **In progress**: `acted_at != null && !cleared && acted_at >= created_at` — dim card, show
  "In progress".
- **Resting**: `dismissed_at != null && done_at == null`. `isAwayForWrongTime`: `dismissed_at` and
  `rated_at` within 1 s and `reason == "wrong_time"`.
- **Ratable**: `kind == "followup" || kind == "noticed"` (report/brief cards are Hermes replies).
- **Done eligible**: `(kind == "followup" || kind == "noticed") && item_id != null` plus, for
  `noticed && item_id == null`, `pulse_found_actions`; gate `pulse_done`.
- **Actionable (Do it)**: `(followup || (noticed && item_id != null)) && (!chat_id.isEmpty ||
  topic == "deadline" || kanban_task != null) && (news or title non-empty)`, plus found items
  with text when `pulse_found_actions`; never when `look.reminder == true`.
- **Chat link**: `!chat_id.isEmpty && chat_id != home_chat_id && kanban_task == null`.
- **Do it opens own chat**: if card has a chat and `pulse_do_it_elsewhere` is off → own chat;
  with it on, own chat only when `do_it_elsewhere == null` (or user/habit picks own). Otherwise
  new chat (in Pulse's profile) or the picked bot's Bot Chat, and append `cameFromLine` to the
  reminder text so the model can search the source session.

### Card actions (what buttons appear, `V2PulsePage.swift:1591-2100`)
| Action | Trigger | Request | Notes |
|---|---|---|---|
| **Why?** | `why` non-empty (followup always, others with `pulse_card_why`), or `learned` (`pulse_explains`), or `looked` (`pulse_look`) | none | Shows `why`, `learned` subject, `lookedText`, and `back` reason. |
| **Do it** | actionable rule above; label from `look.actions[].does=="ask"` words if present | `POST /pulse/acted` after opening chat | Opens card's chat (or new/Bot Chat) with `actionMessage` prefilled; call `acted` with `chat`/`new_chat` when not own chat. |
| **Ask** (look action) | `look.actions` has `does:"ask"` and card not cleared/proposal | `POST /pulse/acted` | Uses action's `say` words instead of `actionMessage`; leaves them in composer. |
| **Done** | done-eligible + `pulse_done` | `POST /pulse/done {card, done:true}` | Undo sends `done:false`. |
| **Not now** | not cleared | `POST /pulse/dismiss {card, dismissed:true, until?}` | Menu of `PulseRest` choices respecting `pulse_rest`/`pulse_half_hour`, `night`, `brief_time`; "Don't bring it back" (no `until`) only when card has no Done. Undo sends `dismissed:false`. |
| **Thumbs up/down** | ratable | `POST /pulse/rate {card, rating}` (+`reason` for down if asked) | Down reason sheet: not relevant, already knew, too late, too often, wrong time (wrong time only with `pulse_hours`). |
| **Brief line Done/Not now** | brief card `look.shape=="brief"`, line has `item` | `POST /pulse/brief_line {card, item, mark:"done"\|"rest"\|null}` | `facts.line_marks[item]` gives existing `{what:"done"|"rest", by:"user"|...}`. |
| **Proposal Add / Not now / Undo** | kind `proposal` | `/pulse/proposals/{id}/add\|dismiss\|undo` | Apply `change_id`/`undo_id` on phone if supported; else reflect returned state. |
| **Open link** | `look.actions` `does:"open"` (`url`) | none | Meeting links add a `Join` open action. |
| **Draft** | `look.actions` `does:"draft"` (`text`) | none | Message text to send someone. |
| **Card chat link / task link** | chat link rule / `kanban_task` | none | Opens chat at `message_id` or Kanban task. |

### `look` object (`PulseLook.swift:20-259`, server `pulse_picks.look` L523-536)
Only requested with `?looks=1`; present on all cards then. Shape:
`{"shape": string, "facts": object, "actions": [...], "line": string, "detail": string,
"reminder"?: true}`.
- Shapes: `date` (`day`, `what`, `whose`), `due` (`due`, `noticed`, time optional in `due`),
  `runs` (`job`, `results`: array of `"ok"|"fail"`), `promise` (`said`, `person`, `where`,
  `when`), `status` (`label`, `state`: `"ok"|"warn"|"fail"`), `steps` (`names` array >=2, `at`
  index), `number` (`label`, `value`, `unit`, `was?`, `limit?`, `better?`: `"up"|"down"`),
  `waiting` (`person`, `what`, `since?`), `found` (`asked`, `answer`, `where`), `drawn`
  (`body`: rich card), `brief` (`summary`, `today[]`, `today_items[]`, `open[]`, `open_items[]`,
  `counts:{held}`, `line_marks:{<item>:{what,by}}`), `plain`.
  Date/due strings are `"YYYY-MM-DD"` or `"YYYY-MM-DDTHH:MM"` in the phone time zone (Gregorian).
- Note: `number`, `waiting`, `found` are gated shapes requiring the client to advertise
  semantics `pulse-more-shapes` (iOS does); other clients treat unknown as `plain`.
- `actions`: at most 2, unique `does` per card: `{label, does, say?|text?|url?}` where
  `does:"ask"` carries `say`, `does:"draft"` carries `text`, `does:"open"` carries `url`,
  `does:"done"`/`"later"` carry no value (`done`/`later` map to the card's own Done / Not now).
- `reminder: true` = calendar card with no named step: no Do it, only Done and Not now.

### Layout rules (iOS `PulseLayout` `PulseFeed.swift:508-608`, `V2PulsePage.swift`)
- Newest morning brief groups its `brief`-id cards (`brief` string matches) as a section; held
  cards without `briefed_at` appear in that next brief. New cards (unseen) show a "new" count /
  filter chips (`PulseFilter`).
- Order: open cards newest first; cleared cards (`Done and cleared`) collapsed toggle.

---

## 4. Android implementation notes

1. **Entry points / screens**
   - `ConduitUiState` (`ConduitViewModel.kt:196+`): add `showPulse`, `pulseState`, `pulseFeed`,
     `pulseLearned`, `pulseLeftOut`, `pulseMemory`, `pulseError`, etc. (nullable, default empty).
   - `ConduitApp.kt:141-154` `when` router: add `state.showPulse -> PulseScreen(state, vm)` before
     the chat branch.
   - `SessionsScreen` overflow menu (`ConduitApp.kt:256-340`): add a `"Pulse"` `DropdownMenuItem`
     gated `if ("pulse" in state.capabilities && "pulse_feed" in state.capabilities)` calling
     `vm.openPulse()` — same pattern as Artifacts/Pages/Local Live at L301-332. A badge can use
     `feed.unseen` (the iOS tab shows a dot when `pulseUnseen > 0`, `V2TabLayout.swift:28`).
   - Settings: add a "Pulse" section/screen reachable from the existing Settings flow, gated on
     `"pulse"`; render `PulseState` read-only + toggles that call `updatePulse(map)` (single
     source of truth: always replace state from the PUT response, as iOS `run/change` does).
   - Memory list ("What Pulse remembers") can be a sub-screen of the Pulse screen/settings:
     `GET /pulse/memory`, swipe/forget via `POST /pulse/memory/forget` with undo bar.
   - "What Pulse learned" (`GET /pulse/learned`, undo/reset, level picker `PUT /pulse/levels`)
     and "What Pulse left out" (`GET /pulse/left_out`, bring-up) are sub-screens of Pulse,
     gated on `pulse_feed` / `pulse_explains`.
2. **Transport / client**
   - Extend `ConduitExtras` with pulse helpers, each `has(...)`-gated and wrapped in `call{}`
     like the rest (L88-98): `pulseState()`, `updatePulse(body)` (PUT), `requestPulseReport()`,
     `pulseBackfill(action, days)`, `pulseMemory(kind?)`, `pulseAsk(what, at)`,
     `forgetPulseItem(id)`, `pulseFeed(proposals, looks)`, `markPulseSeen(ids, proposals)`,
     `pulseProposals` add/dismiss/undo, `pulseRate(card, up, reason?)`, `pulseDone(card, done)`,
     `pulseDismiss(card, dismissed, until?)`, `pulseBriefLine(card, item, mark?)`,
     `pulseActed(card, chat?, newChat?)`, `pulseLearned()`, `pulseUndoLesson(id)`,
     `pulseReset(scope, value)`, `pulseLeftOut()`, `pulseBringUp(id)`, `pulseSetLevel(kind, level)`.
     Use `timeoutMs = 15_000` (PUT `/pulse` and `/pulse/feed` can read Hermes chat titles on the
     host, so 20 000 is safer for `learned`/`left_out`/`feed`).
   - **Important:** `ConduitExtras.call{}` swallows every error. For Pulse actions you must
     surface refusals to the user, so add a request helper that returns the parsed error
     `detail` (`code` + optional `note`/`field`) on `ApiException(400/409/429)` — copy the
     `PulseRefusal` wording table from `PulseSettings.swift:752-779`.
   - Do not cache across base URL switch; tag in-flight requests with the connected baseUrl (iOS
     keeps state per dashboard).
3. **Models** (`model/Extras.kt` style, new `PulseModels` section or file)
   - Parse defensively with existing helpers `str/arr/obj/int/num/bool`; drop rows missing
     required keys (`id`, `text` for memory; `id`, `state` for proposal; `id`, `text` non-empty
     for left_out; `id`, `what` for lesson; `enabled` boolean for state). Keep nullable fields
     nullable (`Double?` for epochs), never coerce null to 0. Mirror iOS computed helpers
     (`isCleared`, `isHeld`, `isInProgress`, `isRatable`, `canBeDone`, `isActionable`,
     `heading`, `actionMessage`, `restChoices`) in Kotlin so UI logic is testable.
   - `levels`/`ratings`/`memory_counts` are JSON objects with dynamic keys → `Map<String, String>`
     / `Map<String, Int>`.
4. **Screen behavior**
   - Poll `GET /pulse/feed?proposals=1&looks=1` every 60 s while the Pulse screen is visible
     (iOS `V2PulsePage.swift:51-67, 333-364`); refresh Chats list counts via the same feed call
     (`?proposals=1&looks=0` is enough for badge) after connect and on returning to Chats.
   - On first render with `unseen > 0`, call `POST /pulse/feed/seen {"ids":null,"proposals":true}`
     once (`V2PulsePage.swift:2415`).
   - Card buttons per §3 action table, gated by capabilities and derived state. Optimistic
     updates are fine but reset from the next feed/response; show an undo bar (~6 s) for Done,
     Not now, Ask, and proposal Undo exactly like iOS (`V2PulsePage.swift:1278-1330`).
   - **Do it / Ask** needs a composer prefill in Android: `ChatScreen`'s `draft` is local
     (`ConduitApp.kt:523+`), so add a `pendingDraft` (or `draftRequest`) field in
     `ConduitUiState` that `openSession()`/the composer consumes. Open the card's chat (or new
     chat / Bot Chat), prefill `card.actionMessage` (or `look.actions[ask].say`), then call
     `POST /pulse/acted` with `{"card":id}` plus `{"chat":{profile,id}}` when a bot Bot Chat was
     opened (`pulse_acted_chat`) or `{"new_chat":true}` when a new chat replaced the card's own
     chat (`pulse_do_it_elsewhere`).
   - If a `proposal` card's phone change cannot be applied (Android has no calendar/reminders
     phone store), still call `add`/`undo` and show the returned state; label the limitation
     ("Added to your calendar" comes from the host/phone bridge, not the app).
   - Filter out Pulse's own chat (`home_chat_id`, in `profile`) from the Chats list once known
     (iOS `isPulseHomeChat`, `PulseFeed.swift:1451-1467`), and hide settings/backfill UI when
     `pulse` capability is absent.
5. **Never invent `"android"` capability requirements**: `pulse-more-shapes` is advertised by
   capability negotiation only if Android can draw `number`/`waiting`/`found`; until then render
   those looks as `plain`. No plugin route accepts a client surface type for Pulse.
6. **No `.kt` changes made**: this is the contract only.

---

## 5. Route summary

| Method | Path | Capability | iOS ref |
|---|---|---|---|
| GET | `/pulse` | `pulse` | `PulseSettings.swift:811` |
| PUT | `/pulse` | `pulse` (+ per-key caps) | `PulseSettings.swift:821` |
| POST | `/pulse/report` | `pulse` | `PulseSettings.swift:826` |
| POST | `/pulse/backfill` | `pulse` | `PulseSettings.swift:830,836` |
| GET | `/pulse/memory` | `pulse` | `PulseSettings.swift:843` |
| GET | `/pulse/followups` | `pulse` | (not parsed by iOS) |
| POST | `/pulse/asks` | `pulse_asks` | `PulseSettings.swift:853` |
| POST | `/pulse/memory/forget` | `pulse` | `PulseSettings.swift:863` |
| GET | `/pulse/feed` | `pulse_feed` (+`pulse_proposals`,`pulse_looks`) | `PulseFeed.swift:1217` |
| POST | `/pulse/feed/seen` | `pulse_feed` | `PulseFeed.swift:1254` |
| POST | `/pulse/proposals/{id}/add` | `pulse_proposals` | `PulseFeed.swift:1231` |
| POST | `/pulse/proposals/{id}/dismiss` | `pulse_proposals` | `PulseFeed.swift:1236` |
| POST | `/pulse/proposals/{id}/undo` | `pulse_proposals` | `PulseFeed.swift:1242` |
| POST | `/pulse/rate` | `pulse_feed` | `PulseFeed.swift:1262` |
| POST | `/pulse/done` | `pulse_done` | `PulseFeed.swift:1273` |
| POST | `/pulse/dismiss` | `pulse_dismiss` (+`pulse_rest`,`pulse_half_hour`) | `PulseFeed.swift:1310` |
| POST | `/pulse/brief_line` | `pulse_feed` | `PulseFeed.swift:1283` |
| POST | `/pulse/acted` | `pulse_acted` (+`pulse_acted_chat`,`pulse_do_it_elsewhere`) | `PulseFeed.swift:1298` |
| GET | `/pulse/learned` | `pulse_feed` | `PulseFeed.swift:1318` |
| POST | `/pulse/learned/undo` | `pulse_feed` | `PulseFeed.swift:1324` |
| POST | `/pulse/learned/reset` | `pulse_explains` | `PulseFeed.swift:1339` |
| GET | `/pulse/left_out` | `pulse_explains` | `PulseFeed.swift:1348` |
| POST | `/pulse/left_out/bring_up` | `pulse_explains` | `PulseFeed.swift:1356` |
| PUT | `/pulse/levels` | `pulse_feed` | `PulseFeed.swift:1330` |
