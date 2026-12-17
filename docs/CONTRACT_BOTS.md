# Conduit Push — Bots Home / Bot Chat API Contract (Android)

Source of truth: plugin `/home/snotacus/.hermes/plugins/conduit_push` (installed **v0.290.2**,
capabilities probed 2026-12-17) and iOS app `/home/snotacus/src/hermes-conduit`.

**Bots are Hermes profiles.** Bot Mode adds no new server object: a bot is a profile row from
the gateway's JSON-RPC `profiles.list`, its forever chat is the profile's one session titled
exactly `Bot Chat`, and the plugin adds REST routes for workstreams, the bot directory, waiting
and per-bot plugin state. This contract therefore spans two transports:

```
JSON-RPC 2.0 over /api/ws   profiles.list / profiles.describe / profiles.create /
                            profiles.configure / profiles.get_asset / profiles.set_asset /
                            session.list / session.create / session.title / session.resume
REST /api/plugins/conduit_push/...   workstreams, workstreams/settings, directory/*, waiting,
                                     live-steps, profiles/plugin, pet-said
REST /api/profiles/{name}   DELETE (dashboard route, not under the plugin)
```

Live samples below were captured from `https://hermes-web.gophernuttz.us` with a dashboard
password-login cookie (JSON-RPC samples over `/api/ws` with a ws-ticket). They are illustrative
and truncated; field shapes are exact. On this host every bot profile had the Conduit plugin
**off**, so per-bot plugin routes answer `404 {"detail":"Plugin not found"}` — that is the normal
state a new bot starts in (see §9 `bot-plugin`).

---

## 1. Conventions for every route

### Auth (same as the rest of the dashboard)
- REST: sign in once with `POST /auth/password-login`:
  `{"provider":"basic","username":"<user>","password":"<pass>"}` → `200 {"ok":true,"next":"/"}`,
  setting the dashboard session cookie. Send that cookie on every plugin request.
- JSON-RPC: mint a single-use ticket with `POST /api/auth/ws-ticket` → `{"ticket":"...","ttl_seconds":30}`,
  then dial `wss://<dashboard>/api/ws?ticket=<ticket>` with the same cookie. Frames are
  `{"jsonrpc":"2.0","id":n,"method":"...","params":{...}}`.
- `HermesApi` (`app/src/main/java/app/hermesconduit/net/HermesApi.kt`) already has the in-memory
  `CookieJar`, `loginPassword`, `mintTicket()` (L130), `wsUrl(ticket)` (L89) and adds
  `X-Conduit-Client: android` (L108/L122). `HermesRpc` (`net/HermesRpc.kt`) opens the socket:
  `connect()` L71 uses `api.mintTicket()`, `call(method, params, timeoutMs)` L116. Reuse the same
  `HermesApi` instance that signed in; a new instance loses the cookie.
- All plugin routes answer with `Cache-Control: no-store`.

### Profile scoping
- REST plugin routes (workstreams, workstreams/settings, directory/*, waiting) accept
  `?profile=<urlencoded>` **or** its alias `?conduit_profile=<name>` on the same routes
  (`core._conduit_route_profile` / `_conduit_route_profile_no_store`; live: both returned 200 for
  `default`). Default profile: omit the parameter entirely (iOS `DashboardPath.withProfile`,
  `DashboardPath.swift:41-44`).
- iOS sends `conduit_profile` on workstreams/workstreams-settings when the dashboard plugin reports
  `dashboard-profiles` (`NotifierPluginStatus.swift:338-346`), and plain `profile` on directory and
  waiting (`BotDirectory.swift:26,52`, `AppState+NeedsYou.swift:128`). Both names work on either
  route, so Android can just use `profile=` (or omit for default).
- `/profiles/plugin` is the exception: it names the bot with **`?name=<profile>`** (GET) or the body
  `{"name": profile}` (POST), never `profile` (`bot_plugin.py:144-165`).
- JSON-RPC: `profiles.*` methods are sent **unscoped** (no `profile` context) and address the target
  with `name` (or `profile` for session methods). Session-scoped RPCs for a bot's chat carry
  `"profile": <bot>` (iOS `scopeParams`, `HermesClient.swift:2832-2845`).
- Unknown/refused profile on a plugin route can answer `400`/`403`/`404` (`Plugin not found`). Treat
  `404` with detail `Plugin not found` as "plugin off/not loaded for that profile".

### JSON and errors
- Plugin success bodies are JSON objects with `"ok": true` (a few `workstreams`/`directory` shapes
  return `"ok":true` last in the object; JSON objects are unordered).
- Plugin errors are `{"detail":"..."}` (workstream refusals also add `"code":"..."` and optionally
  `"work":{...}`) with HTTP 400/403/404/405/409/413/429/501/502/503/504.
- RPC errors are `{"error":{"code":int,"message":"...","data"?:{...}}}`. Missing method (older
  gateway) is a `-32601`/method-not-found style error — iOS `HermesClient.isMissingRPCMethod`
  classifies it; `profiles.list` missing means "no Bot Mode on this gateway".
- Times are Unix epoch **seconds as floats** on plugin routes. `profiles.list` `last_active` /
  `started_at` are seconds (iOS also tolerates ms > 1e10, `BotsHomeList.swift:118-121`).
- `null` is meaningful (`last_session`, `worker_session`, `ui_meta`, `canonical_session`, `coordination`,
  `workstream_model`, `approval`, `screen_controlling`…). Use nullable types.
- Unknown fields must be ignored (`Json { ignoreUnknownKeys = true }`; Android model helpers are
  `str/num/int/bool/obj/arr` in `model/Models.kt:16-28`).

### Capability gate
`GET /api/plugins/conduit_push/capabilities` (Android `ConduitExtras.loadCapabilities()`,
`ConduitExtras.kt:95-116`). Bot-relevant capabilities present on v0.290.2:

```
bot-directory, bot-plugin, bot-workstreams, waiting-list, waiting-workstreams, waiting-replies,
bot-work-settings, work-adopt, work-call-ended, live-steps, dashboard-profiles,
latest-preview, rooms (group‑chat side), …
```

| Feature | Capability string | Route / method |
|---|---|---|
| Bots list (roster) | none — gateway `profiles.list` (Bot Mode probe) | RPC `profiles.list` |
| Bot Chat lookup/create/open | none (gateway) | RPC `session.list` / `session.create` / `session.resume` / `session.title` |
| Bot avatar | none (gateway) | RPC `profiles.get_asset` / `profiles.set_asset` |
| Bot create/edit/delete | none (gateway + dashboard) | RPC `profiles.create` / `profiles.describe` / `profiles.configure`, `DELETE /api/profiles/{name}` |
| Turn bot's Conduit plugin on | `bot-plugin` | `GET/POST /profiles/plugin` |
| Bot work (workstreams) | `bot-workstreams` | `GET /workstreams`, `POST /workstreams/{ref}/{action}` |
| Bot work settings | `bot-work-settings` | `GET/POST /workstreams/settings` |
| Voice job adopt / call ended | `work-adopt`, `work-call-ended` | `POST /workstreams/adopt`, `POST /workstreams/call-ended` |
| Holds / directory policy | `bot-directory` | `GET/POST /directory/holds*`, `GET/POST /directory/policy` |
| Needs you list | `waiting-list` (+`waiting-workstreams`) | `GET /waiting` |
| Live step ("Thinking", tool, approval) | `live-steps` | `GET /live-steps?profile=<bot>` |
| Latest Bot Chat message line | `latest-preview` | `POST /sessions/latest-preview` (CONTRACT_CHAT_EXTRAS §4) |

### Android transport status (what Android has today)
- `ConduitViewModel.connect()` (`ConduitViewModel.kt:746-749`) builds `HermesApi`, `ConduitExtras`,
  `ConduitSurfaces`, `PulseClient`; loads capabilities at L783 into `ConduitUiState.capabilities`
  (L300). `extras` is private; add bot REST helpers to `ConduitExtras` and RPC calls in the
  ViewModel, not in composables.
- `HermesApi` already has `get/post/put/patch/delete(path, body?, timeoutMs)` (`HermesApi.kt:160-182`)
  and `getBinary`/`getText`. `ConduitExtras` has `available`, `version`, `capabilities`, `has(cap)`,
  and a `call { }` wrapper that swallows failures and flips `available=false` on `404 Plugin not
  found` (`ConduitExtras.kt:84-126`). Add `bot*` methods there following the chat-extras pattern.
- Android's only bot-adjacent code is `ProfilesScreen` / `loadProfiles()`
  (`ConduitViewModel.kt:2298-2330`): `profiles.list {include_sessions:false}` mapped to a flat
  `ProfileInfo` (`name/displayName/model/provider/description/skillCount/isDefault/path`). There is
  no `ui_meta`, `canonical_session`, avatar, Bots Home, Bot Chat, workstreams, directory, waiting
  or bot editor.
- `HermesRpc.call` sends exactly the params object given — it does **not** add a `profile` scope.
  `loadSessions()` (`ConduitViewModel.kt:861`) sends `session.list {limit:200}` and `openSession`
  (L946+) sends `session.resume {session_id, cols:96, source:"desktop"}` with no `profile`. A Bot
  Chat of another profile needs `"profile": <bot>` on resume (and on its later session RPCs).
  `HermesRpc.sessionAuthority` (from `gateway.ready`, `HermesRpc.kt`) tells whether the socket
  speaks the session authority (affects `session.create`/`session.title` shapes; see §3).
- `ConduitApp.kt:147-167` dispatches screens by `ConduitUiState.showX` booleans; `SessionsScreen`'s
  overflow menu (L260-370) gates entries on `state.capabilities`. A Bots entry would be a new
  `showBots` flag + screen, gated on the gateway supporting `profiles.list` (not a plugin
  capability).

---

## 2. Bots list (Bots Home roster) — RPC `profiles.list`

**iOS:** `Conduit/Services/HermesClient.swift:3128` (`botRoster()`, `params: nil`, `scoped: false`),
decoder `Conduit/Services/BotModeModels.swift:197-259` (`BotRosterDecoder`), model
`BotModeModels.swift:50-154` (`BotProfile`), roster refresh
`Conduit/Services/AppState+BotMode.swift:553-681`. Bots Home UI: `Conduit/Views/V2/V2BotsHome.swift`,
list rows `Conduit/Views/V2/BotsHomeList.swift:131+`, `Conduit/Views/BotRosterView.swift` (drawer
shell list).

- Method: `profiles.list`, params `{}` (iOS sends `nil`). Gateway-wide: **do not** put the
  dashboard's profile in params.
- Result:
  - `profiles`: array of profile rows
  - `bot_mode_protocol`: boolean (backend injects the bot-to-bot messaging protocol server-side)
  - `install_id`: string (present on this gateway; ignored by iOS)
- Row fields (exact live keys on v0.290.2):
  - `name`: string, required (non-empty after trim; a row without it is dropped)
  - `path`: string (profile home; ignored by iOS)
  - `is_default`: boolean — the gateway's primary profile (`default`); cannot be deleted/renamed away
  - `model`, `provider`: string (may be `""` — profile inherits; live: default has `deepseek-flash`/`deepseek`, bots `""`/`""`)
  - `description`: string (profile description)
  - `display_name`: string (profile display name, often `""`)
  - `skill_count`: integer (ignored by iOS)
  - `has_avatar`: boolean — whether `profiles.get_asset name, asset:"avatar"` has a picture
  - `ui_meta`: object or `null`/absent. Bots' namespace is `ui_meta["hermes-bots"]`:
    - `title`: string — user's custom bot title
    - `pinned`: boolean
    - `hidden`: boolean — presentation only (kept in the roster for chat-list hygiene, hidden on Bots Home)
    - `color`: string — `hsl(H 68% 58%)` swatch or `#rrggbb`
    - `custom`: boolean, `imageKind`: `"photo"` | `"shape"`, `face`: integer (starter face index),
      `created`: integer ms timestamp, `sectionId` + `sectionName`: bot category (`BotCategories.swift:106-119`)
    - other keys may exist (Desktop's section/group fields) and must round-trip on writes
  - `ui_meta_revisions`: object; `ui_meta_revisions["hermes-bots"]` is the compare-and-swap revision
    (present-but-missing key = revision `0`). Live host: `{}` (no bot ui_meta at all).
  - `last_session`: object | `null` — freshest human conversation:
    `{id, resolved_id, title, root_title, preview, started_at, last_active, message_count}`
  - `worker_session`: object | `null` — background worker/kanban session
    `{id, source, title, last_active}` (not decoded by iOS; ignore)
  - `canonical_session`: object | `null` — the bot's **resolved** canonical "Bot Chat" row
    (`{id, resolved_id, title:"Bot Chat", root_title, preview, started_at, last_active, message_count}`).
    `id` is the durable registry row; `resolved_id` is the compression-lineage tip to resume.
    `preview` is often `""` for an idle Bot Chat.
  - `previous_names`: optional array of strings — old names after renames (mention resolution only)
- Live sample (truncated):
```json
{"jsonrpc":"2.0","id":1,"result":{"profiles":[
  {"name":"default","path":"/home/snotacus/.hermes","is_default":true,"model":"deepseek-flash","provider":"deepseek","description":"","display_name":"","skill_count":117,"ui_meta_revisions":{},"has_avatar":true,
   "last_session":{"id":"local-cfdfc571d087dca3e58b09b0caf924299408dd1b0924ab129800c16c1fd0a1ef","resolved_id":"local-cfdfc571...","title":"Port Conduit iOS app to Android","root_title":"Port Conduit iOS app to Android","preview":"ok work has been postponed so the phone and i are still here with ya. lets keep ...","started_at":1797448838.381994,"last_active":1797503372.9128673,"message_count":921},
   "worker_session":{"id":"local-6ed4382cd812c5de3df49b2aaaae1a74bc5cabf8d081b2f5a12059265a8c5d81","source":"oneshot","title":"","last_active":1797503294.5677516},
   "canonical_session":{"id":"local-b7ba29bf2e4a6b6187e7571e5c3db7a68ded3bf88d0d24876881e7e01d1a8b42","resolved_id":"local-b7ba29bf...","title":"Bot Chat","root_title":"Bot Chat","preview":"","started_at":1796180939.474509,"last_active":1796180939.474509,"message_count":0}},
  {"name":"analyst","path":"/home/snotacus/.hermes/profiles/analyst","is_default":false,"model":"","provider":"","description":"","display_name":"","skill_count":0,"ui_meta_revisions":{},"has_avatar":true,"last_session":null,
   "canonical_session":{"id":"local-eeee5897da2f78454527a350fa21e6436607452cdfea4271007d4cada38448b5","resolved_id":"local-eeee5897...","title":"Bot Chat","root_title":"Bot Chat","preview":"","started_at":1796178412.107148,"last_active":1796178412.107148,"message_count":0}}
 ],"bot_mode_protocol":true,"install_id":"..."}}
```
  With `ui_meta` present a row would additionally carry e.g.
  `"ui_meta":{"hermes-bots":{"title":"Analyst","pinned":true,"color":"hsl(200 68% 58%)","face":3,"imageKind":"photo","sectionId":"ab12","sectionName":"Home"}},"ui_meta_revisions":{"hermes-bots":7}`.
- Decode failures: if `profiles` is not an array, treat as **decode failure**, never as "no bots"
  (iOS throws `invalidResponse`). A row with a blank/missing `name` is dropped.
- Derived fields (client side):
  - **display name** (`BotModeModels.swift:124-135`): main profile's Conduit name if set, else
    `ui_meta["hermes-bots"].title`, else `display_name` unless it equals `name`, else `name`
    capitalized. (iOS also overlays Saved-Dashboard profile display names — not modelled by the gateway.)
  - **pinned** = meta `pinned`; **hidden** from Bots Home = meta `hidden`; **color** = meta `color`
    else its starter face's hex (`StarterFaces.assign` assigns a free `face` per row client-side
    when the roster gave none; `BotProfile.shownColor` L104-107).
  - **category** (`BotCategories.tag`, `BotCategories.swift:115-119`): needs non-empty `sectionId`
    and non-empty trimmed `sectionName` (max 40 chars); group by folded name, uncategorised last
    under "Other". Category order is device-local + synced (`bots.categories`), not a server field.
  - **order** (`BotProfile.displayOrder` L145-153): pinned first, then
    `canonical_session.last_active ?? last_session.last_active ?? 0` descending, then `name`. iOS
    lets the user override with a local `BotOrder` (per dashboard, synced as `bots.order`,
    `BotOrder.swift`); the server has no order field.
  - **last activity** shown on Bots Home: `canonical_session.last_active ?? last_session.last_active`
    (`BotRosterView.swift:2868`).
  - **idle subtitle / "last message"**: (1) `latest-preview` for the canonical chat id
    (`botChatLatestPreviewLine`, `AppState+ChatPreviews.swift:55-60`, needs capability
    `latest-preview`; see CONTRACT_CHAT_EXTRAS §4), else (2) `canonical_session.preview` cleaned,
    else (3) `description`, else the literal wire title `"Bot Chat"` (`BotRosterView.swift:2767-2778`).
    There is **no unread count field** in `profiles.list`; iOS derives read state from preview times
    and its local seen watermarks (CONTRACT_CHAT_EXTRAS §3/§4).
  - **deletable** (`BotModeModels.swift:116-118`, `AppState+BotMode.swift:1932-1934`): never
    `is_default`/`default` and never the dashboard's active profile.
- Errors: RPC error `-32601`/missing method = gateway too old for Bot Mode (`botModePhase =
  .gatewayUnsupported`); network/timeout = transient failure (iOS retries with backoff, keeps last
  roster). Bot Roster also reads `ui_meta["hermes-bots-groups"]` on the `default` row for Desktop
  group chats (`DesktopGroupChatDecoder`) — group chats are a separate contract; ignore those keys
  for the bot list.
- Android gap: only `loadProfiles()`'s flat `ProfileInfo`. Needs full `BotProfile` model, `ui_meta`
  pass-through (`JsonObject` or map for round-trip), `ui_meta_revisions`, `canonical_session`,
  `has_avatar`, and a Bots screen/entry. There is no bot avatar loading (`profiles.get_asset`) or
  caching.

---

## 3. Bot Chat — opening the canonical chat

**iOS:** `Conduit/Services/BotModeModels.swift:15-20` (wire constant `"Bot Chat"`, lookup limit
200), `BotCanonicalSession` L36-44, `BotChatLookupRow`/`BotChatLookupDecoder` L262-323,
`BotChatResolver` L333-373, `BotChatTitleCollision` L384-394, hygiene L413-523;
`Conduit/Services/HermesClient.swift:3141-3205` (`findBotChatSession`, `createBotChatSession`),
`HermesClient.swift:3581-3720` (`openSession`/`resumeSession`); open flow
`Conduit/Services/AppState+OpenChat.swift:126-468` (`openBotChat`, `openBotChatOutcome`,
`resolveAndOpenBotChat` L382, `openCanonicalBotChat` L435, `createAndOpenBotChat` L551).

A Bot Chat is **not** a per-bot chat endpoint. It is the profile's session whose title is exactly
`"Bot Chat"` (a wire constant, never localized, born hidden). Identity is `(profile, "Bot Chat")`,
consulted on every open — no stored client-side pointer.

### 3.1 Identity lookup — RPC `session.list` with exact title
- Params: `{"profile": "<bot>", "title": "Bot Chat", "limit": 200, "include_hidden": true}`
  (`HermesClient.findBotChatSession` L3141-3150).
- Result: `{"sessions":[row...], "scope":"stored"}`, hidden rows included, window-free, at most one
  row by title index. Live (analyst):
```json
{"jsonrpc":"2.0","id":2,"result":{"sessions":[{"session_id":"local-eeee5897da2f78454527a350fa21e6436607452cdfea4271007d4cada38448b5","id":"local-eeee5897da2f78454527a350fa21e6436607452cdfea4271007d4cada38448b5","resolved_id":"local-eeee5897da2f78454527a350fa21e6436607452cdfea4271007d4cada38448b5","title":"Bot Chat","root_title":"Bot Chat","source":"gui","started_at":1796178412.107148,"message_count":0,"running":true}],"scope":"stored"}}
```
- Row fields the client uses: `id` (durable registry id; a row without non-empty `id` makes the
  **whole** lookup untrusted → refusal), `resolved_id` (lineage tip; resume this), `title`,
  `root_title` (root title wins when present), `session_id` (echo). iOS fail-closed: any malformed
  row → lookup failure, never "no chat" (`BotChatLookupDecoder`).
- `session.list` scoped with no title (`{"profile":"analyst"}`) returned `{"sessions":[],"scope":"live"}`
  live — the canonical hidden chat does not show in ordinary listings.

### 3.2 Decision table (`BotChatResolver.resolve`)
Given `rows` (filtered to canonical rows: `root_title` trimmed if non-empty else `title` trimmed
== `"Bot Chat"`) and the roster's `canonical_session.id`:
1. Canonical rows non-empty:
   - if the roster canonical id matches a row's `id` or `resolved_id`, open that row;
   - else open the first canonical row.
   - Open target: `resumeID = row.resolved_id` (non-empty) else `row.id`; `registryID = row.id`.
2. No canonical rows, but roster has a non-empty `canonical_session.id` → **refuse**
   (`unconfirmedAbsence`): the profile backend may be mid-restart; never mint a duplicate. Show
   "couldn't open" / retry.
3. No canonical rows and no roster canonical id → create (§3.3).

### 3.3 Create the forever chat (only on confirmed absence)
- RPC `session.create`, params:
  ```json
  {"profile":"<bot>","title":"Bot Chat","hidden":true,"follow_profile_config":true}
  ```
  (`createBotChatSession` L3160-3178; newer gateways accept `hidden`/`follow_profile_config`,
  older ignore unknown keys). Result has `session_id` (required, non-empty) and optionally
  `stored_session_id` / `storedSessionId` / `session_key`.
- Immediately materialize the lazy row with an eager `session.title`
  `{"session_id": id, "title": "Bot Chat", "profile": "<bot>"}` (iOS `setSessionTitle`,
  `HermesClient.swift:3987-4006`). On session-authority gateways (`gateway.ready` carried
  `session_authority`, Android `HermesRpc.sessionAuthority`) `session.title` is refused and a rename
  is `session.mutate` with operation `rename` (`authorityMutation`); the create itself uses
  `shapedRPC` and resends the authority shape after a shape refusal.
- **Title collision** (`BotChatTitleCollision` L384-394): RPC error code `4022` or a message
  containing "already in use" (at `session.title` or `session.create` where the title is enforced)
  means another writer won the race: re-run the lookup and open the winner (adopt-before-mint).

### 3.4 Open (resume) the canonical chat
- RPC `session.resume`, params:
  ```json
  {"session_id":"<resumeID>","cols":96,"source":"desktop","profile":"<bot>"}
  ```
  iOS adds `"omit_messages": true` when it hydrates history over REST (`history-page`,
  CONTRACT_CHAT_EXTRAS §9) and falls back to the legacy full-transcript resume otherwise;
  `inline_images:false` on legacy non-authority resumes. **The `profile` param is load-bearing**:
  the bot's chat lives in the bot profile's `state.db` (`resumeSessionObject`,
  `HermesClient.swift:3620-3655`); without it resume reads the dashboard profile and cannot see the
  session. iOS remembers the chat→profile mapping (`noteSessionProfile` L2850-2875) so later
  session-scoped RPCs for that chat carry `profile`.
- After that it is an ordinary Conduit chat: messages/stream events arrive on the same `/api/ws`
  socket, sends use the existing `prompt.submit` path, with the session's profile on the wire.
  The chat's title is kept as the bot's display label in iOS UI (`preferredTitle:
  bot.displayLabel`, L451) — not written to the server until renamed.
- One open flight per bot name (`botChatFlightKey` L174-179): double taps join one lookup; a newer
  navigation supersedes an older open.
- Android gap: `openSession` (`ConduitViewModel.kt:946+`) always resumes with the default profile
  and no canonical-chat logic; `loadSessions` lists `session.list {limit:200}` (which hides the
  hidden Bot Chat server-side on modern gateways). Needs `BotChatLookup` + resolver + `session.create`
  + profile-tagged `session.resume`; also must keep canonical Bot Chat rows out of ordinary chat
  lists (`BotChatHygiene.isCanonicalBotChatRow`: row id / stored id / alternate ids match a known
  bot's canonical ids, or title == `"Bot Chat"` stamped with that bot's profile).

---

## 4. Bot overview — Work, Holds, Artifacts

**iOS:** `Conduit/Views/V2/V2BotsHome.swift:1985-2260` (`BotOverviewSheet`), header status
`L2036-2044`, sections: Work (`BotWorkPanel`, `Conduit/Views/BotWorkViews.swift:323`), Holds
(`BotHoldsList`, `Conduit/Views/BotDirectoryViews.swift:7`), Artifacts
(`Conduit/Views/V2/V2ArtifactsViews.swift:93`, plus `BotPagesRow` for Live Pages). Holds shown only
when `servesBotDirectory` (capability `bot-directory`); Work only when `servesBotWorkstreams`
(capability `bot-workstreams`); Artifacts always. Opens from Bots Home status pill / long-press Info
or a Bot Chat header.

The overview has no dedicated endpoint: it composes the roster row (§2), the bot's
`/workstreams` snapshot (§5), `/directory/holds` for that bot (§6), and the artifacts/pages
routes (other contracts). "Chat with <bot>" button simply runs §3.

---

## 5. Bot work (workstreams)

**Plugin:** `dashboard/api/workstreams.py:92-225`, builders `work_tool.py:6646-6881` (`app_list`,
`_app_row`), `app_act` `work_tool.py:6961-7012`, settings `work_tool.py:6527-6600`.
**iOS:** `Conduit/Services/BotWorkstreams.swift` (`BotWorkItem` L10, `BotWorkSnapshot` L504,
`BotWorkstreamsClient` L671, `BotWorkSettings` L800, `BotWorkSettingsClient` L962),
`Conduit/Services/AppState+BotWorkstreams.swift` (`refreshBotWork` L516, `actOnWorkstream` L555,
`readUnreadBotsWork` L906), panel `Conduit/Views/BotWorkViews.swift`.
Capabilities: `bot-workstreams`, `bot-work-settings`, `work-adopt`, `work-call-ended`.

### 5.1 `GET /workstreams`
- Query:
  - `profile` (or `conduit_profile`) — the bot; omit for default. iOS sends `conduit_profile` when
    `dashboard-profiles` is reported.
  - `resolved`: `1`/`true` → the Resolved list instead, last resolved first, a page at a time
    (`APP_RESOLVED_ROWS = 50`), with `more` boolean; `before`: float epoch of the last row's
    `closed_at` for the next page.
- Response (live, default profile, empty):
```json
{"policy":"lookups","bot":"Hermes","bot_chat":"local-b7ba29bf2e4a6b6187e7571e5c3db7a68ded3bf88d0d24876881e7e01d1a8b42","bot_chat_agents":0,"work":[],"counts":{"working":0,"needs_you":0,"ready":0,"waiting":0,"questions":0,"background":0},"max_running":4,"resolved_count":0,"workstream_sessions":[],"screen":{"controlling":null,"last":null,"waiting":[]},"ok":true}
```
  With `resolved=1`: same plus `"more":false`; `work` carries closed rows.
  - `policy`: `"off"` | `"strict"` | `"lookups"` | `"open"`
  - `bot`: bot's display name (`_bot_name`)
  - `bot_chat`: string, the Bot Chat session id (`""` if none)
  - `bot_chat_agents`: integer — background delegate agents the Bot Chat itself started that still run
  - `max_running`: integer
  - `resolved_count`: integer
  - `workstream_sessions`: array of strings — every workstream chat id (open and resolved), so
    clients keep them out of chat lists
  - `counts`: `{working, needs_you, ready, waiting, questions, background}` integers:
    `working` = workstreams status `starting`/`running`; `needs_you` = workstreams waiting on the
    user; `ready` = workstreams status `ready` not needing user; `waiting` = `ask_out` status
    `waiting`; `questions` = open questions the Bot Chat asked (work_propose / kept clarify);
    `background` = running background processes started by the Bot Chat or open workstreams.
  - `screen`: `{controlling: string|null, last: object|null, waiting: array}` (Bot Screen lease)
  - `coordination`: **only present when the bot's work registry exists** (live empty registry
    omitted it): `{mode: "off"|"ask"|"auto", items:[…]}`; items are `flag`/`sent`/`proposal`
    rows (`id, kind, ref, refs?, title, at, text, with?, woke?, state?, status?, answer?, choices?,
    recommended?, going_ahead?, chat?, why:[{ref,title,kind,text,at}], actions:[…]`) —
    `BotWorkCoordination` `BotWorkstreams.swift:293-501`; nil-tolerant.
  - `work`: array of work rows, each (`BotWorkItem` parse L123-174, builder `_app_row`):
    - `ref`: string (`W1`, `A1`, `P1`…), `kind`: `"workstream"` | `"ask_out"` | `"ask_in"`
    - `status`: string (`starting`, `running`, `needs_you`, `waiting`, `ready`, `done`, `failed`,
      `interrupted`, `stopped`, `closed`…) ; `title`, `goal`, `session_id`, `profile` (executor bot)
    - `created_at`, `updated_at`: numbers; `closed`: bool; `closed_at`: number; `resolved_by`:
      `"user"` | `"bot"` | `""`; `pinned`: bool; `left_alone`: bool
    - `model`: `{model, provider?, reasoning_effort?}` | null ; `result`: string (≤600, only when
      reported); `error`: string (failed/interrupted/stopped only)
    - `checklist`: array of `{step, state}` (`state`: `done`|`doing`|`todo`), `step`: string (the
      tool step it is on, e.g. `"terminal: command: make"`), `uncertain`: bool
    - `actions`: array of allowed user actions; `manage`: array of filing actions
    - `approval`: `{request_id, command, description, approvable}` | null (workstream `needs_you`
      only; absent when only its chat can answer)
    - `branch`: string (git worktree branch), `room`: string (reporting group room)
    - `from_call` / `call`: `"phone"` | `"watch"` (a voice call's job / call-started workstream)
    - `screen`: `"controlling"` | `"waiting"` | `""`; `screen_used_at`: number; `screen_ask`: string
    - `agents`: integer (delegate agents still running after its own turn ended)
    - `processes`: integer (running background processes its chat started)
    - for asks (`kind != workstream`): `bot`: the other bot's name, `far`: remote Hermes name,
      `delivered`: bool
- Errors: `429` `"Too many work requests; try again shortly"`; `400`/`403` bad profile;
  `404` `"Plugin not found"` when the plugin is off/not loaded for that bot profile; `502`/`503`
  `core._unexpected` failures.
- Android gap: nothing. Needs `BotWorkItem`/`BotWorkSnapshot` models, per-bot list fetch (and
  polling while a Bot Chat/overview is on screen), hiding workstream sessions from the chat list,
  and a Work panel in the Bot overview.

### 5.2 `POST /workstreams/{ref}/{action}`
- Query: `profile`/`conduit_profile` (bot), body (≤16 KB JSON object; may be `{}`):
  - `action` one of `APP_ACTIONS` (`work_tool.py:6505-6506`):
    `send`, `stop`, `continue`, `check`, `pin`, `unpin`, `resolve`, `reopen`, `approve`, `deny`,
    `leave_alone`, `coordinate`; plus, when `ref` is a question's id, `approve`, `decline`,
    `dismiss`, `answer` (see below).
  - `send`: `{"text": "..."}` (optionally `"how"`); `approve`/`deny` (workstream approval):
    `{"request_id": "..."}`; `check`/`continue`/`stop`/pin/unpin/resolve/reopen/leave_alone/coordinate:
    `{}`.
  - Question id (`P…`, from `coordination.items` or `/waiting` `questions`): `approve`, `decline`,
    `dismiss` with `{}`; `answer` with `{"choice": "<one of the question's choices, or free words>"}`.
- Response: the same list envelope with `"ok":true` and `"work"`: the row as it is now (plus
  `ref`, `title`, sometimes `note`/`status`). For a question answer: `{ok:true, id, status}`.
- Refusals: HTTP `REFUSAL_STATUS` with body `{"detail": note, "code": error, "work"?: row}`
  (`workstreams.py:29-31`): `no_such_work` 404, `missing`/`invalid`/`unknown_choice` 400,
  `unknown_action` 404, `off`/`busy`/`not_now`/`starting`/`still_running`/`open_elsewhere`/`mid_turn`/
  `maybe_sent`/`taken` 409, `too_long` 413, `unavailable` 503, `hermes` 502. `429` `"Too many work
  actions; try again shortly"`.
- Semantics: the user's own action goes straight to the workstream, skipping the Bot Chat's model;
  `send` words go into the workstream chat. iOS treats timeouts/408/502/504 as "may have landed"
  and tells the user to check the chat; busy per-ref guard (`botWork.begin(ref)`).
  `resolve` on running work is refused `still_running`.

### 5.3 Work settings — `GET` / `POST /workstreams/settings`
- Query: `profile`/`conduit_profile`.
- GET response (live):
```json
{"ok":true,"policy":"lookups","policies":["off","strict","lookups","open"],"max_running":4,"max_running_limit":6,"after_restart":"continue","workstream_approvals":"chats","chat_approvals":"manual","workstream_model":null,"coordination":"ask","coordinations":["off","ask","auto"],"quick_steps":5,"quick_steps_choices":[5,10,20],"unavailable":""}
```
  Fields (`BotWorkSettings` L800-960): `policy`; `policies` (accepted values; older plugin omits
  `open`); `max_running`, `max_running_limit`; `after_restart` (`continue`|`ask`);
  `workstream_approvals` (`chats`|`ask`|`off`); `chat_approvals` (`manual`|`smart`|`off`, Hermes'
  approval mode); `workstream_model` `{model, provider?, reasoning_effort?}` | null (null = bot's own);
  `coordination` (`off`|`ask`|`auto`, optional from older plugins); `coordinations`; `quick_steps`
  (optional); `quick_steps_choices`; `unavailable` (why workstreams can't run, `""` if fine).
- POST body (≤16 KB, any subset; only changes): `policy`, `max_running` (1..`max_running_limit`,
  limit 6), `after_restart`, `workstream_approvals`, `coordination`, `quick_steps`,
  `workstream_model` (object, or `null` back to bot's own). Response: settings as now
  (`ok:true`). Invalid value → 400 with `{"detail": note, "code":"invalid"}` and nothing changes.
  `429` `"Too many work actions; try again shortly"`.
- Android gap: no settings UI. Edit Bot > Work uses this.

### 5.4 `POST /workstreams/adopt` and `POST /workstreams/call-ended` (voice only)
- Capabilities `work-adopt`, `work-call-ended`. Body (≤16 KB), `profile`/`conduit_profile`:
  - adopt: `{session_id, title, via: "phone"|"watch", goal?, chat?, result?, call?}`; result
    `{ok:true, work?: row}` (`adopted:false` when the same call's session was already kept; 409
    `taken`/`off` refusals). Keeps a voice job in the bot's registry.
  - call-ended: `{chat, call?}` → `{ok:true, bot_chat: bool}`; releases held Bot Chat updates after
    a call ends.
- Android: skip until voice call jobs exist (CONTRACT_VOICE.md).

---

## 6. Bot directory — Holds and policy

**Plugin:** `dashboard/api/directory.py:1-182` (routes L147-182, row builder L48-62, bots list
L65-67), store `directory_store.py` (`CATEGORIES` L49, `CATEGORY_NAMES` L50,
`SENSITIVE_CATEGORIES` L53, `LEVELS` L56, `MAX_LIVE` L65, `needs_confirmation` L784-787), tool
`directory_tool.py` (`_state` L227-241).
**iOS:** `Conduit/Services/BotDirectory.swift` (`BotDirectoryClient` L10-66, `BotDirectoryLevel`
L69-91, `BotHold` L136-210, `BotHolds` L213-232, `BotDirectoryCategory` L235-252,
`BotDirectoryPolicy` L255-271), UI `Conduit/Views/BotDirectoryViews.swift` (`BotHoldsList` L7,
`BotDirectoryBotsPicker` L278, `BotDirectorySettingsPage` L329).
Capability: `bot-directory` (gates the Holds tab and the policy page). Everything is metadata only;
finding an entry gives a bot nothing (contents move only through asks).

All five routes take `profile`/`conduit_profile` (the bot whose Holds are read/written) and a JSON
object body ≤8 KB; rate limit 120/min → `429 "Too many directory changes; try again shortly"`.

### 6.1 `GET /directory/holds`
- Response (live, default profile, no entries):
```json
{"ok":true,"bot":{"profile":"default","name":"Hermes"},"limit":60,"entries":[],"bots":[{"profile":"default","name":"Hermes"},{"profile":"analyst","name":"Analyst"},{"profile":"audit","name":"Audit"},{"profile":"scout","name":"Scout"},{"profile":"ta","name":"Ta"},{"profile":"trader","name":"Trader"}]}
```
  - `bot`: `{profile, name}` this bot
  - `limit`: integer (`MAX_LIVE` = 60 entries per bot)
  - `bots`: array of `{profile, name}` selectable bots (this bot first, then the other profiles)
  - `entries`: array of hold rows (`_row`, `directory.py:48-62`; parsed by `BotHold.init?`
    `BotDirectory.swift:173-204`):
    - `id`: string; `title`: string; `summary`: string
    - `relation`: `"has"` | `"maintains"` | `"can_get"` (client defaults unknown → `has`)
    - `category`: one of `documents, identity, health, finance, access, inventories, knowledge, duties`;
      `category_name`: display name (e.g. `"identity documents"`)
    - `sensitive`: boolean
    - `aliases`: array of strings; `via`: string (where it is; not contents)
    - `visibility`: `{level: "private"|"selected"|"my_bots", bots: [profiles actually allowed],
      own: "category"|"private"|"selected"|"my_bots", set_by: "user"|"bot"}` — `level` is the
      effective level after the category policy, `own` the entry's own setting
    - `confirmed_at`: number; `confirmed_how`: string; `needs_confirmation`: boolean;
      `check_days`: integer; `checked_at`: number|null; `check_ok`: boolean|null
    - `flag`: `"no_longer_held"` | `"moved"` | null; `flag_detail`: string|null
    - `found`: integer; `asked`: integer; `source`: string
    - `created_at`, `updated_at`, `rev` (integer revision)
    - `state`: string — human line ("confirmed by <owner> 2 h ago", "needs confirmation (file
      missing 1 h ago; last confirmed …)", "<owner> said it moved to …")
- Errors: `400`/`403` bad profile; `404` `"Plugin not found"` (plugin off for that bot).

### 6.2 `POST /directory/holds/remove`
- Body: `{"id": "<entry id>"}`. Response: `{"ok":true,"removed":"<id>"}`.
- Errors: `400 "id is required"`; `404 "This bot has no such entry"` (or directory error detail).

### 6.3 `POST /directory/holds/visibility`
- Body: `{"id": "<entry id>", "visibility": "category"|"private"|"selected"|"my_bots",
  "bots": ["profile", …]}` (`bots` only meaningful for `selected`).
- Response: `{"ok":true,"entry": <row as in 6.1>}` (reflects the updated row).
- Errors: `400 "id and visibility are required"`, store `DirectoryError` detail (400);
  `404 "This bot has no such entry"`. The user may widen (any level); a bot can only narrow.

### 6.4 `GET /directory/policy`
- One host-wide table: every profile reads the same.
- Response (live, truncated): 
```json
{"ok":true,"categories":[{"category":"documents","name":"documents","sensitive":false,"default":"my_bots","level":"my_bots","bots":[]},{"category":"identity","name":"identity documents","sensitive":true,"default":"private","level":"private","bots":[]},{"category":"health","name":"health","sensitive":true,"default":"private","level":"private","bots":[]},{"category":"finance","name":"finance","sensitive":true,"default":"private","level":"private","bots":[]},{"category":"access","name":"accounts and access","sensitive":true,"default":"private","level":"private","bots":[]},{"category":"inventories","name":"inventories","sensitive":false,"default":"my_bots","level":"my_bots","bots":[]},{"category":"knowledge","name":"knowledge","sensitive":false,"default":"my_bots","level":"my_bots","bots":[]},{"category":"duties","name":"duties","sensitive":false,"default":"my_bots","level":"my_bots","bots":[]}],"levels":["private","selected","my_bots"],"bots":[{"profile":"default","name":"Hermes"}, …]}
```
  - `categories[]`: `category` (id), `name`, `sensitive`, `default` (default level for the
    category), `level` (current level), `bots` (picked profiles when `level == "selected"`, else `[]`)
  - `levels`: array of allowed levels
  - `bots`: selectable bots (same shape as 6.1)
  - iOS `BotDirectoryCategory` reads `category, sensitive, level, default, bots`.

### 6.5 `POST /directory/policy`
- Body: `{"category": "<id>", "level": "private"|"selected"|"my_bots", "bots": [profiles]}`
  (iOS sends `bots: []` unless `level == "selected"`).
- Response: `{"ok":true,"category": <one category row as in 6.4>}` (the saved row).
- Errors: `400 "Expected a JSON object"`, `"bots is a list of profiles"`, `DirectoryError` detail;
  `429`.
- Semantics: category policy is the default visibility for every entry in that category; an entry's
  own setting can only narrow it (bot) and the user may widen an entry in 6.3.
- Android gap: nothing. Needs `BotHold`/`BotHolds`/`BotDirectoryPolicy` models, Holds tab in the
  bot overview (list, Remove, visibility picker with bot multi-select), and a policy settings page.

---

## 7. What a bot is doing — Bots Home status

**iOS:** `Conduit/Views/V2/V2BotsHome.swift:1138-1263` (`BotPortraitStatus` and `.of(snapshot,
talkingIn:chats:)` L1168-1188), `Conduit/Services/AppState+LiveStatusEveryProfile.swift:160-290`
(`botLiveChats`, `runBotsHomeLiveStatus` L238, `refreshBotLiveSteps` L254,
`botsHomeLiveStatusInterval = 10` L25), `Conduit/Services/SessionLiveStatusIndex.swift:64-110`
(`BotLiveChats` L93), `Conduit/Services/BotLiveSteps.swift:1-55` (`BotLiveStep`, path L14),
`Conduit/Services/NeedsYou.swift` (`NeedsYouStore`, path L235, poll L243 = 20 s),
`Conduit/Services/AppState+GroupChats.swift:908-995` (talking rooms).

Bots Home has no single "status" endpoint; iOS composes the pill from these inputs:

| Input | Source | Gates |
|---|---|---|
| Work counts (`working`, `needs_you + questions → needs_you`, `bot_chat_agents`, ask rows) | `GET /workstreams` (§5.1) for the bot | `bot-workstreams` |
| Waiting chats/approvals/workstream waits | `GET /waiting` for the bot profile (§8) | `waiting-list` |
| Running/working chats | live session registry over `/api/ws` + chats this phone follows (WS `session.list`/events; iOS `botChatTurnsRunningHere`) | connected |
| Live step of a running chat ("Thinking", "terminal", "Waiting for your approval/answer") | `GET /live-steps?profile=<bot>` (CONTRACT_CHAT_EXTRAS §7), fetched only when the bot has a working chat, timeout 6 s | `live-steps` |
| Talking in group rooms | rooms listing (group-chat contract; iOS `talkingRooms(of:)`) | rooms |
| Last activity / idle subtitle | roster row `canonical_session.last_active`, `latest-preview` | §2 |

`BotPortraitStatus.of` priority (first match wins, exact):
1. `needsYou(n)` where `n = work.needsYouCount + chats.waiting` (`needsYouCount` = workstream
   `counts.needs_you` + `counts.questions`, only when `policy != "off"`) → `n needs you` (orange)
2. `helping(bot)` — an open `ask_in` row with `status` `starting`/`running` and `bot` non-empty
3. `working(n)` — `work.workingCount > 0` → `n working` (blue)
4. `agents(n)` — `snapshot.bot_chat_agents > 0` (works even with workstreams off) → `n agents running`
5. `inRooms([names])` — talking in rooms → `In <room>` / `In N rooms`
6. `replying(step)` — `chats.working > 0`; title is the newest `live-steps` step for its working
   chat ids, else `"Replying"` (blue; an orb, not "working")
7. `waitingOn(bot)` — an open `ask_out` with `status == "waiting"` and `bot` non-empty
8. `idle` — shows the last-message subtitle instead of a pill.

Where `work` is the snapshot only if `snapshot.isOn` (`policy != "off"`), else nil.
`BotLiveChats` fields: `waiting` (max of registry waiting count and `/waiting` rows for the bot
excluding workstream session ids), `working` (max of registry running count and turns this phone
follows), `step` (newest `BotLiveStep` among those chats, by `since`).

Android gap: no WS session-registry index like iOS (Android tracks only the open chat's
`busy`/`liveStep` in `ConduitUiState`, `ConduitViewModel.kt:2926-2950`), no `/waiting` polling, no
bot roster, no rooms. Minimal Android port: roster + `/workstreams` counts + `/waiting` +
`/live-steps` for the open bot; rooms can be left for later.

---

## 8. Needs you — `GET /waiting` (bot-relevant subset)

**Plugin:** `dashboard/api/waiting.py:208-266` (`GET /waiting`), waits rows include workstream
waits (`_with_workstreams` L78-97: `{id:"work-<ref>", kind:"workstream", reason, work, session_ids,
title, summary, questions:0, at}`), `questions` (`_open_questions` L100-135, questions the bot asked
past its turn — answered on the Work panel question route §5.2), `card_answers:true`,
`replies[]` (reply feed for Direct Connection phones, `after` cursor), `now`, `gateway_id`,
`gateways`.
**iOS:** `Conduit/Services/NeedsYou.swift:15-231` (`NeedsYouItem` init L96-140, `items(listed:
profile:)` L148-176, `NeedsYouItem(question:)` L178-196), caller `AppState+NeedsYou.swift:128`
(`DashboardPath.withProfile(NeedsYouStore.path, profile: profile)`), poll every 20 s while on screen.
Capabilities: `waiting-list`, `waiting-workstreams` (workstream rows listed).

- Query: `profile` (or `conduit_profile`), optional `after` (float epoch cursor for replies).
- Response (live, default):
```json
{"ok":true,"waiting":[],"card_answers":true,"replies":[{"id":"local-cfdfc571…-1797503007406","kind":"reply","session_id":"local-cfdfc571…","session_ids":["local-cfdfc571…"],"stored_session_id":"local-cfdfc571…","at":1797503007.4062426,"session_title":"Port Conduit iOS app to Android"}, …],"now":1797503400.0}
```
  - `waiting[]` (rows from `calls_store.waiting_list` + workstream rows): `id` (random, new per
    wait), `kind` (`approval` | `question` | `workstream`), `session_ids` ([stored id, runtime ids]),
    `title`, `summary`, `questions` (count, 0 for approvals), `at` (epoch), optional `room`
    (wait is in a group room), optional `work` (workstream ref when the wait is in a workstream's
    chat), `reason` (for `kind == "workstream"`: `needs_you` | `interrupted` | `screen`),
    for questions optionally `decision`/card fields.
  - `questions[]`: open questions the bot asked (`BotWorkCoordination.Item` shape with `session_ids`,
    `chat_title`, `actions`); nil-tolerant.
  - `replies[]`: `{id, kind:"reply", session_id, session_ids, stored_session_id, at, session_title}`.
- Errors: `429` `"Too many waiting-list reads; try again shortly"`; bad profile 400/403/404
  (`Plugin not found` if plugin off for bot).
- Bot-relevant use: count a bot's waits for Bots Home ("needs you") and the overview header; a
  wait on a workstream opens the Work panel, a chat wait opens that chat.

---

## 9. Create / edit / delete bot, plugin state

**iOS:** `Conduit/Services/BotManagement.swift` (`BotProfileSlug` L40-128, avatar color L152-225,
`BotMetaPatch` L229-256, `BotDuplicate` L261-292, `BotMetaWriteOutcome` L295-318,
`BotAvatarImage` L420-465, `BotProfileDetails` L476-484, `BotCapabilities` L499-618,
`BotEditorDraft` L620-686, `BotCreateRequest` L690-709, `BotModelConfirmation` L722-740,
`BotSaveResult` L750-756), `Conduit/Services/AppState+BotMode.swift` (`createBot` L1337, `saveBotModel`
L1504, `updateBot` L1542, `setBotPinned` L1790, `setBotHidden` L1819, `duplicateBot` L1887,
`deleteBot` L1939, `loadBotDetails` L1174), `Conduit/Services/HermesClient.swift:3190-3430`,
editor UI `Conduit/Views/BotEditorSheet.swift`. Plugin state `Conduit/Services/BotPlugin.swift`.

### 9.1 Identity: `profiles.create` (RPC)
- Profile id (slug) is derived client-side from the typed name (`BotProfileSlug.slug` L43-80):
  ASCII-fold; non-Latin letters/digits → `u<hex>` tokens; lowercase; `[a-z0-9_-]`; collapse dashes;
  trim `-`; max 64 chars; must match `^[a-z0-9][a-z0-9_-]{0,63}$`. `title` = typed name unless it
  already equals the slug.
- Params (`BotCreateRequest.params` L694-715):
  - `name`: slug (required)
  - `description`: string
  - `soul`: string (composed: custom, or generated identity text + optional messaging protocol
    section when `bot_mode_protocol` is false; `BotSoul.compose` L338-363)
  - `no_skills`: boolean
  - `share_auth`: boolean (share the main profile's keys/accounts, don't copy)
  - `clone_from`: source profile name (omit → fresh profile with bundled skills; default clones
    `"default"`)
  - `provider` + `model`: only when both non-empty (one alone inherits)
- Timeout: iOS 60 s (`rpc("profiles.create", params, timeout: 60, scoped: false)`); a cloning create
  can be slow. Error shape: RPC error (e.g. duplicate/refused profile name from the gateway).
- Result: success object; `model_set`: boolean — `false` means the requested model pin failed
  (absent key counts as pinned). iOS then writes the bot's look via `profiles.configure`
  (ui_meta `hermes-bots`: `title`, `color`, `custom`, `face`, `imageKind`, `created` ms,
  `sectionId/sectionName`) and avatar via `profiles.set_asset`, then may run
  `setup.runtime_check {profile}` (L3196) and turns its Conduit plugin on (§9.4).
- Duplicate (`duplicateBot` L1887, `BotDuplicate` L261-292): `profiles.create {name: "<name>-N",
  clone_from: source, description: source.description}`; ui_meta copied with title `"<title> (copy)"`,
  dropping `created`, `hidden`, `pinned`, `chat`.

### 9.2 Edit snapshot: `profiles.describe` (RPC)
- Params: `{"name": "<profile>"}` (unscoped).
- Result (live, truncated): `{"name":"analyst","description":"","soul":"…","model":{"provider":"deepseek","default":"deepseek-flash"},"skills":[{"name":"apple-notes","enabled":true},…],"toolsets":[…],"mcp_servers":[…],"toolsets_pinned":true?}`
  - `description`, `soul` (SOUL.md text; a large string)
  - `model.provider`, `model.default` (profile's own pin; `""` when it inherits)
  - `skills[]`, `toolsets[]`, `mcp_servers[]`: `{name, label?, description?, tool_count?, enabled?}`
    (MCP entries without `enabled` count as on); `toolsets_pinned` boolean (optional).
  - iOS `BotProfileDetails` / `BotCapabilities` (L476-618) sorts skills by name and keeps the rest
    in server order.

### 9.3 Writes: `profiles.configure` (RPC)
- Params (all optional except `name`; sent unscoped):
  - `name`: profile
  - `ui_meta`: `{"hermes-bots": {…}}` — **whole** `hermes-bots` object, merged client-side from the
    roster's copy (carry unknown fields; strip `image`, `pet`, `chat`; `BotMetaPatch.merged` L229-256)
  - `ui_meta_expected_revisions`: `{"hermes-bots": <revision>}` — compare-and-swap against the
    roster snapshot's `ui_meta_revisions["hermes-bots"]` (optional; omitted on older gateways)
  - `description`: string (only when changed)
  - `soul`: string (only when changed)
  - model pin: `provider`, `model` (both) — and `confirm_expensive_model: true` to resend a pick
    after a `confirm_required` answer (`configureBotModel` L3343-3354)
  - capability sections (only changed sections, `BotCapabilities.configureParams` L548-568):
    `disabled_skills: [names not enabled]`, `enabled_toolsets: [names]` (empty list = back to
    Hermes default; never all-off), `enabled_mcp_servers: [names]`
  - (`tool` edits such as `agent.reasoning_effort` go in the same call's model section per iOS
    draft `reasoning`; treat as optional.)
- Result: `{applied: {"ui_meta": bool, "ui_meta_conflicts"?: {...}, "soul"?: bool, "description"?: bool,
  "skills"?: bool, "toolsets"?: bool, "mcp_servers"?: bool, "model"?: bool}, …}`:
  - `applied.ui_meta == true` → persisted; `ui_meta_conflicts` non-empty → CAS conflict (re-read
    roster and retry); false → failed; no `applied` → older gateway (`unsupported`).
    (`BotMetaWriteOutcome` L295-318, `BotConfigureSections` L322-327.)
  - Model pin may return `{confirm_required:true, confirm_message|warning: "…"}` and apply nothing
    until resent with `confirm_expensive_model:true` (`BotModelConfirmation` L722-740).
- Errors: live probe `profiles.configure {"name":"__nope__"}` → RPC error `code 4064`,
  `message: "profile '__nope__' not found"`; other validation errors come as RPC errors.
- `setBotPinned` / `setBotHidden` (L1790-1845): single `profiles.configure` with merged
  `ui_meta.hermes-bots.pinned = false/true` (or `hidden`), same CAS revision, retry on conflict.
- Edit Bot's skills/MCP also read `/api/skills` and the MCP RPCs (`mcp.catalog`,
  `mcp.servers.list/add/test/…`, `AppState+BotMode.swift:929-1167`) — see chat/voice contracts;
  out of scope for Bots Home.

### 9.4 Avatar — `profiles.get_asset` / `profiles.set_asset` (RPC)
- GET: `{"name": "<profile>", "asset": "avatar"}` →
  `{"found":true,"mime":"image/png","size":4818,"data":"data:image/png;base64,iVBOR…"}`
  (live, analyst). `found:false` / missing `data` = no avatar; `BotAvatarImage` decodes the data URL
  (base64 or `data:image/...;base64,`).
- SET: `{"name": "<profile>", "asset": "avatar", "data": "data:image/png;base64,…"}` or
  `"clear": true` to remove. Authored avatars are normalized to a 256×256 PNG, ≤2 MB
  (`BotManagement.avatarEdge` L25, `normalizedPNG` L421-440). iOS writes the PNG **before** setting
  `ui_meta.imageKind = "photo"`, and clears the asset only after `imageKind = "shape"` applies.
  `has_avatar` on the roster says which bots have one; avatars change without a roster revision, so
  re-fetch on pull-to-refresh (`reloadBotRoster` uses `botAvatarGeneration`/`GET asset`).

### 9.5 Delete — `DELETE /api/profiles/{name}` (dashboard REST, not plugin)
- iOS `deleteBot` L1939-1970: `DELETE /api/profiles/<urlencoded name>` via the dashboard bridge,
  timeout 30 s (gateway waits up to 10 s for a running profile gateway to stop). URL-encode name
  with `A-Za-z0-9-_.~` allowed. Dashboard route does not sit under `/api/plugins/conduit_push`.
- Usable from Android via `HermesApi.delete("/api/profiles/" + Uri.encode(name), timeoutMs = 30_000)`.
- Never offered for `is_default`/`default` or the dashboard's active profile.
- Errors: dashboard `{"detail": "..."}` 4xx/5xx; iOS surfaces "Could not delete <bot>: <detail>".
  After success: drop the bot's rows/chats from local caches; refresh roster.

### 9.6 Bot's Conduit plugin — `GET` / `POST /profiles/plugin`
**Plugin:** `dashboard/api/bot_plugin.py:1-165`. **iOS:** `Conduit/Services/BotPlugin.swift:12-179`
(`capability = "bot-plugin"`, `path` L16, `turnOnTimeoutMilliseconds = 100_000` L19).
**Capability:** `bot-plugin` (on the dashboard's own plugin; gates the Turn On offer in Edit Bot and
the New Bot step). A fresh profile (New Bot without Start From, `hermes profile create` without
`--clone`) has the plugin off until this runs.

- Query: `?name=<bot profile>` (required, not `profile`).
- `GET /profiles/plugin?name=<bot>` → live for a bot whose plugin is off:
```json
{"profile":"analyst","on":false,"allowed":false,"linked":false,"can_turn_on":true}
```
  Fields (`bot_plugin_state` L82-99): `profile`; `on` = allowed and linked (Hermes serves the
  plugin's routes for the profile and its chats have a copy); `allowed`; `linked` (profile linked
  to main install); `can_turn_on` = this dashboard can turn it on (runs the main install, not
  managed, profile copies available). iOS uses `on` and `can_turn_on` (`BotPlugin.State` L21-41).
- `POST /profiles/plugin` body `{"name": "<bot>"}` → links the profile's `plugins/conduit_push` to
  the main install, runs `hermes -p <name> plugins enable conduit_push` (server timeout 90 s),
  then answers the same state shape with `"ok":true` (or the error). Use a long client timeout
  (iOS 100 s; Android `timeoutMs` ≥ 100_000).
- Errors: `400 {"detail":"Name a bot's profile"}` (default, invalid id, or name naming a non-bot —
  live for `?name=default`); `404 {"detail":"No profile named <name>"}`; POST: 409 managed / profile
  holds something else, 501 "This dashboard runs a profile's own copy of the plugin, so it can't
  share it", 500 link failure, 504 "Hermes didn't finish turning the plugin on in time", 502
  "Hermes refused to turn the plugin on: …"; 403 for a native ticket for another profile.
- Semantics: Edit Bot shows "Turn On" only when `!on && can_turn_on`; when `!can_turn_on` iOS tells
  the user the host steps (profile's own plugin copy can't share). New Bot calls this for every
  bot it creates (for a fresh bot with plugin too old/not reporting, iOS shows an update warning).
- Android gap: none of this. Without it, every per-bot plugin route (§5-§8) answers 404 for new bots.

---

## 10. Cross-cutting Android implementation notes

1. **Split transports cleanly**: add RPC helpers for `profiles.list/describe/create/configure/
   get_asset/set_asset`, canonical-chat lookup/create/resume in `HermesRpc`/ViewModel; add REST
   helpers to `ConduitExtras` for `workstreams*`, `directory/*`, `waiting`, `profiles/plugin`; use
   `HermesApi.delete` for `DELETE /api/profiles/{name}`. Do not call either from composables.
2. **Profile query helper**: `private fun profileQuery(profile: String?): String` = `""` for null/
   `"default"`, else `"?profile=" + Uri.encode(profile)` (or `&profile=` when a query exists). For
   `workstreams*` either parameter works (`profile` or `conduit_profile`); directory/waiting use
   `profile` like iOS. `/profiles/plugin` uses `name=`.
3. **RPC scoping**: Android's `HermesRpc.call` sends params verbatim; `profiles.*` must go
   unscoped (no dashboard profile in params), and a bot's session calls need explicit
   `"profile": bot` on `session.resume`/`session.list(title)`; remember session-id → profile for
   subsequent calls on that chat (iOS `sessionProfiles`).
4. **Capability gates** (from `ConduitExtras.has`): `bot-workstreams` (Work panel + work status),
   `bot-work-settings` (Work settings), `bot-directory` (Holds + policy), `waiting-list` (+
   `waiting-workstreams` for workstream waits), `live-steps` (step labels), `bot-plugin` (Turn On),
   `work-adopt`/`work-call-ended` (voice), `latest-preview` (idle subtitle). If `profiles.list`
   returns method-not-found, hide Bot Mode entirely; if a per-bot plugin route returns
   `404 Plugin not found`, show the feature as unavailable for that bot (not an error banner).
5. **Timeouts**: `profiles.create` 60 s; `POST /profiles/plugin` ≥ 100 s; `DELETE /api/profiles/{name}`
   30 s; `GET/POST workstreams*` and `directory/*` 20 s (iOS bridge default 20 s); `GET /live-steps`
   6 s (iOS). `HermesApi` has no read timeout by default — pass `timeoutMs` per call.
6. **Models** (`model/Extras.kt` style; `str/num/int/bool/obj/arr` helpers): parse defensively;
   drop malformed rows (`BotProfile` needs non-empty `name`; `BotHold` needs `id`, `title`,
   `category`, `visibility`; `BotWorkItem` needs `ref` and a known `kind`); unknown enum values
   fall back (`relation` → has, checklist state → todo, category level → private, policy → off).
   Keep `ui_meta` as a `JsonObject` (round-trip whole on writes) and `ui_meta_revisions` as int|unknown.
7. **Screen wiring**: `ConduitApp.kt` dispatches on `ConduitUiState.showX` (`L147-167`); the `SessionsScreen`
   overflow menu (`L260-370`) is the established entry point (Pulse, Inbox, Tasks). Add a "Bots"
   entry when connected and `profiles.list` succeeded; a Bots screen with grid/list of bots, a bot
   overview sheet (Work | Holds | Artifacts), and Bot Chat opened through the existing `openSession`
   path extended with the bot's profile and canonical lookup. Reuse `Pulse.kt`'s screen scaffold
   pattern (`PulseScreen` L98: `Scaffold` + `TopAppBar` + back/refresh + `LazyColumn`) and
   ViewModel polling loops (`ConduitViewModel.kt:3309` pattern).
8. **Polling cadence** (when Bots Home/overview is visible and app foregrounded): roster refresh on
   appear; `/workstreams` on roster landing + view appear + after actions; `/waiting` every 20 s
   (per bot profile); live session registry + `/live-steps` every 10 s for bots with working chats;
   stop all loops when the screen closes or app backgrounds.
9. **No `.kt` changes made**: this document is the contract only; Android files are unchanged.

---

## 11. Live probe summary (2026-12-17, host v0.290.2)

Safe GET/RPC samples captured (all with dashboard cookie; no writes):

| Probe | Result |
|---|---|
| `GET /api/plugins/conduit_push/capabilities` | 200, `version: "0.290.2"`, 188 caps; bot-directory/bot-plugin/bot-workstreams/bot-work-settings/waiting-list/waiting-workstreams/live-steps/dashboard-profiles/work-adopt/work-call-ended present |
| RPC `profiles.list {}` | 200, 6 profiles (`default, analyst, audit, scout, ta, trader`), `bot_mode_protocol:true`; every row `ui_meta` null/absent, `canonical_session` present (`title:"Bot Chat"`), `last_session` null for bots, `worker_session` present on default/analyst, `has_avatar:true` on all |
| RPC `profiles.describe {"name":"analyst"}` | 200, `description`, `soul`, `model{provider:"deepseek",default:"deepseek-flash"}`, `skills[]` (44), `toolsets[]`, `mcp_servers[]` |
| RPC `session.list {"profile":"analyst","title":"Bot Chat","limit":200,"include_hidden":true}` | 200, one row (`id/resolved_id local-eeee…`, `title:"Bot Chat"`, `root_title:"Bot Chat"`, `running:true`, `scope:"stored"`) |
| RPC `session.list {"profile":"analyst"}` | 200, `{"sessions":[],"scope":"live"}` (hidden chat not listed) |
| RPC `profiles.get_asset {"name":"analyst","asset":"avatar"}` | 200, `found:true, mime:image/png, size:4818, data:data:image/png;base64,…` |
| RPC `profiles.configure {"name":"__nope__"}` | error `{code:4064, message:"profile '__nope__' not found"}` |
| `GET /directory/holds` | 200, `bot{profile:default,name:Hermes}`, `limit:60`, `entries:[]`, 6 `bots` |
| `GET /directory/policy` | 200, 8 categories with `default`/`level`/`sensitive`/`bots`, `levels`, `bots` |
| `GET /workstreams` | 200, `policy:lookups`, `bot:Hermes`, `bot_chat:local-b7ba…`, `counts` all 0, `screen{controlling:null,last:null,waiting:[]}` |
| `GET /workstreams?resolved=1` | 200, same + `"more":false` |
| `GET /workstreams/settings` | 200, policy lookups, policies 4, max_running 4/6, coordination ask, quick_steps 5/choices [5,10,20] |
| `GET /waiting` | 200, `waiting:[]`, `card_answers:true`, `replies[]` (two reply rows), `now` |
| `GET /profiles/plugin?name=analyst` | 200, `{profile:analyst,on:false,allowed:false,linked:false,can_turn_on:true}` |
| `GET /profiles/plugin?name=default` | 400 `{"detail":"Name a bot's profile"}` |
| `GET /directory/holds?profile=analyst`, `/workstreams?profile=analyst`, `/workstreams?conduit_profile=analyst`, `/workstreams/settings?conduit_profile=analyst`, `/waiting?profile=analyst`, `/live-steps?profile=analyst` | 404 `{"detail":"Plugin not found"}` (plugin off for that bot; `/profiles/plugin` above says so) |
| `GET /api/profiles` (dashboard) | 200, flat profile list (name/path/is_default/model/provider/has_env/skill_count/gateway_running/description/display_name/bot_title/…) — used by Settings, not Bot Mode |
