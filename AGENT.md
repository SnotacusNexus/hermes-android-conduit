# AGENT.md — Hermes Conduit for Android

Read this first when picking up the project. It is the handoff note.

## What this is

Android (Kotlin + Jetpack Compose) port of **Hermes Conduit**, a native client for
Hermes Agent. Upstream iOS source of truth: `~/src/hermes-conduit` (clone of
`kaishi00/hermes-conduit`, MIT, 1420 Swift files / ~800k lines, SwiftUI, iOS 18+).

The iOS app needs Xcode 27.1 / iOS 27.1 SDK (`project.yml`, README "Requirements"), so it
cannot be built on the macOS Catalina VM on this box; the Android port proceeds from
source, not from the IPA.

## Build (verified)

```sh
export ANDROID_HOME=$HOME/Android/Sdk      # platform android-34, build-tools 34.0.0
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Gradle 8.9 wrapper, AGP 8.5.2, Kotlin 2.0.21, Compose BOM 2024.10.01, minSdk 26,
targetSdk 34, JDK 17. Wrapper and build files are modelled on
`~/projects/candledesk/android` (the known-good Android project on this box).

## Layout

```
app/src/main/java/app/hermesconduit/
  MainActivity.kt        entry point; hosts ConduitApp
  ConduitViewModel.kt    UI state + gateway session/streaming logic
  data/ConnectionStore.kt  SharedPreferences: base_url, username, theme, …; password/token in
                           EncryptedSharedPreferences (`conduit_secure`, Android Keystore)
  model/Models.kt        SessionRow, ChatMessage, StreamEvent + lenient JsonObject helpers
  net/HermesApi.kt       OkHttp REST: POST /api/auth/ws-ticket; URL helpers
  net/HermesRpc.kt       JSON-RPC 2.0 over WebSocket (pending calls + event flow)
  ui/ConduitApp.kt       Compose screens: Connection, Sessions, Chat
```

## The gateway protocol (what we implement)

Authoritative, machine-readable contract from hermes-agent:
`~/.hermes/hermes-agent/apps/shared/src/gateway-contract.generated.ts` (7513 lines, every
method's TS params/result interfaces; grep it before implementing anything).
Server implementation: `~/.hermes/hermes-agent/tui_gateway/` (`@method("...")` handlers,
`ws.py` transport). Reference client in Swift: `~/src/hermes-conduit/Conduit/Services/
HermesClient.swift` (8553 lines) + `StreamEventParser.swift`.

Handshake:

1. `POST {base}/api/auth/ws-ticket` with `Authorization: Bearer <token>` →
   `{"ticket":"...","ttl_seconds":30}` (single-use).
2. `GET {base}/api/ws?ticket=...` (ws/wss). Header `X-Conduit-Client: conduit` on the
   iOS client; we send `android` and `X-Conduit-Client: android`.
3. Server pushes `event` type `gateway.ready`. Client then calls
   `client.capabilities {"server_requests": true}`.

Frames: JSON-RPC 2.0. Requests carry `id`; responses `result` or `error`. Events are
notifications `{"method":"event","params":{"type","session_id","payload"}}`.
Key request/response methods we use:

- `session.list {limit: 200}` → `{sessions: [{id,title,preview,started_at,message_count,source}]}`
- `session.create {cols: 96, source:"desktop"}` → `{session_id, messages, info, ...}`
- `session.resume {session_id, cols: 96, source:"desktop", inline_images: false}` →
  `{session_id, message_count, messages: [TranscriptMessage], ...}` (large; 120 s timeout in VM)
- `prompt.submit {session_id, text, surface}` → `{status, user_row_id, ...}`
- `session.interrupt {session_id}`
- Streaming events: `message.start`, `message.delta` (payload.text), `reasoning.delta`
  (payload.reasoning/reasoning_content/text), `message.complete`
  (payload.content/text/rendered), `message.error`/`error`, `session.busy`
  (payload.busy), `session.title` (payload.session_id/title), `sessions.changed`.

Model: `SessionRow`, `ChatMessage(key, role, text, reasoning, streaming, error)`,
`StreamEvent(type, sessionId, text, content, reasoning, messageId, busy, status, title, message)`.

## Test target

`https://hermes.gophernuttz.us` — Hermes gateway for this box, bearer token auth.
The phone (moto g stylus, `adb` wireless debugging) is the test device; waydroid also
exists on this box if needed.

## Roadmap / next steps (see ROADMAP.md)

Ported so far: connect, session list, new chat, open chat, streaming reply, interrupt.
Next: message Markdown/code rendering, approval + clarify prompts (server→client
requests), attachments/images, folders/projects, model picker (`model.options`,
`model.set`), profiles, settings screen, notifications, then the big surfaces
(voice, artifacts, cron, kanban, terminals, widgets).

## Gotchas

- `session.resume` can be slow on a big session; keep the 120 s timeout.
- Events for other sessions arrive too; filter by `session_id` (except `sessions.changed`).
- `session.create` source `"desktop"` matches what the iOS client sends; the gateway
  filters some sources out of chat lists.
- Credentials (password, bearer token) live in EncryptedSharedPreferences (`conduit_secure`, Android
  Keystore); legacy plaintext values in `conduit` are migrated and removed on first construction.
  Never read/write those two keys via the plain prefs file.
- Fields arrive camelCase or snake_case in places; prefer tolerating both (`str()` helpers).


## Session-authority shaping (learned the hard way)

`gateway.ready.payload.session_authority == true` on the webapp gateway. When true:
- `session.create` rejects `cols` and wants `{"source": "gui", "request_id": "<uuid>"}` (4001
  invalid_params otherwise).
- `prompt.submit` rejects `surface` and wants `{"session_id", "text", "submission_id": "<uuid>"}`.
- `session.resume` accepts `{session_id, cols: 96, source: "desktop"}` but rejects `inline_images`.

The iOS client tolerates older gateways by catching `refusesUnknownParam(field)` and retrying without;
our client shapes for authority up-front from `HermesRpc.sessionAuthority`.

**Execution generation is the turn fence** (this is the one that bites):
- `session.interrupt` and `session.steer` take `execution_generation` on the authority; send 0 or omit it
  and the gateway answers `stale_generation`. We keep it from `session.resume`, from every event's
  `execution_generation` field (only moves forward), and from the `prompt.submit` receipt.
- On `stale_generation`, re-`session.resume` to read the fresh fences and retry the control once.
- A turn already running: `session.steer {session_id, execution_generation, text}` instead of a second
  `prompt.submit` (`status: rejected` → fall back to submit).
- Compression: `session.mutate {operation: "compress", expected_generation, payload: {}}` on the authority
  (long timeout — 10 min), not `slash.exec "/compress"`; legacy is `session.compress`. Re-resume after to
  adopt the compressed transcript.
- Image attach: `image.attach_bytes` only works on a resumed session (`permission_denied` otherwise);
  staged images go with `prompt.submit.attachments: [{path, mime}]` on the authority.
- `session.stats` → `context_tokens / context_length / compression_count / input_tokens / …` powers the
  top-bar meter (tap → Usage dialog → Compress now).
- `session.mutate operation=delete` (and model/compress/branch/rewind/reset) requires
  `expected_generation` — omitting it is a bare `invalid_params` (hermes_state_runtime.py:
  `if operation in {'delete', ...} and expected_generation is None: raise invalid_params`).
  `authorityMutate` retries on revision_conflict/stale_generation by reading the fresh
  revision/generation numbers out of the error JSON and resending once.
- `shell.exec {session_id, command}` (canonical shape) runs a host command (30 s, dangerous ones blocked);
  the legacy `{command}` shape is `invalid_params` on the authority.
- `session.mutate operation=branch payload={through_message_id: <row_id>}` cuts a new session at a
  transcript row; refused with `session_busy` while a turn runs on that session. Rows in
  `session.resume.messages` carry `row_id`, which is our `ChatMessage.key` for loaded messages.
- Session metadata ops go through `operation: "sidebar"` with any of `title/archived/hidden/pinned/unread`
  (title/archived have their own ops); `session.list` rows only report `running` (for the list dot),
  not pin flags.
- App shortcuts + the home-screen widget fire `app.hermesconduit.NEW_CHAT` / `.ASK` intent actions into
  MainActivity (singleTop); share-sheet text arrives as `ACTION_SEND text/plain` → `state.sharedText`.
- Gateway files over plain HTTP (cookie/bearer): `GET /api/fs/read-data-url?path=` → `{"dataUrl":"data:…;base64,…"}`
  (used by `::preview{file="…"}` WebView); `GET /api/fs/default-cwd` → `{cwd, branch}`; `GET /api/fs/list?path=`
  → `{entries:[{name,path,isDirectory}]}`; `GET /api/fs/read-text?path=` → `{text,binary,truncated,…}`;
  `POST /api/fs/write-text {path, content}` → `{ok:true,byteSize}`. Files browser/editor screens use these.
- Background survival: `HermesConnectionService` (foreground service, `foregroundServiceType="specialUse"` on API 34 with
  `FOREGROUND_SERVICE_SPECIAL_USE` permission + property) is started when `connect()` succeeds and stopped on
  disconnect/close — without it the WS dies in the background with `Broken pipe` after ~1 min.
- Quick reply: RemoteInput "Reply" → `ReplyReceiver` (broadcast) → `ConduitViewModel.instance.onQuickReply()` directly (a
  background activity start is blocked by BAL: "Indirect notification activity start (trampoline) blocked"). Only works while
  the socket is alive — the WS dies in background after ~1 min ("Broken pipe"), so reliable delivery needs a foreground service.
- Local notifications (no push relay needed while the socket lives): MainActivity onStart/onStop → vm.setInForeground;
  approval/clarify server requests and message.complete while backgrounded post to channel `hermes_events`
  (ids 1001/1002/1003); returning to foreground cancels them. POST_NOTIFICATIONS requested on API 33+.
- Voice is server-side: `voice.toggle {action: status|on|off|tts}` → `{enabled, tts, available, details}`;
  `voice.record {action: start|stop, session_id}` (needs voice mode on) → `voice.transcript`/`voice.partial`/`voice.status`
  events; the host mic records, local faster-whisper transcribes. The phone needs no mic permission for this.
- `session.info` events carry `{pending, running, execution_generation, revision}` — `pending` rows with
  `status: "queued"` are the queue strip; cancel with `prompt.cancel {session_id, admission_id}`.
  `prompt.submit` receipts with `status: "queued"` add a row too.

## conduit_push chat extras (Android REST layer)

Plugin routes live under `{base}/api/plugins/conduit_push/` and use the dashboard password-login
cookie (same `HermesApi` instance that signed in; no `profile` param = default profile). Contract:
`docs/CONTRACT_CHAT_EXTRAS.md`. Implementation notes:

- `net/HermesApi.kt`: added `put(path, body, timeoutMs)` and optional per-call timeout on
  `get`/`post`/`put` (OkHttp `call.timeout().timeout(...)`; `timeoutMs = 0` keeps the old
  no-timeout behaviour). Needed because the shared client has `readTimeout(0)`.
- `net/ConduitExtras.kt`: `ConduitExtras(api)` — capability probe (`GET capabilities`, flips
  `available=false` on 404/405/501 or `404 Plugin not found`) + one typed helper per route:
  done marks, last-visible, latest-preview, muted-chats (GET/PUT), live-steps, live-work,
  usage, context/baseline, reply-speeds, history-page, predict, side-question. All helpers
  swallow errors (return null/empty) and are gated with `has("<capability>")`; UI hides any
  feature whose capability is absent from `ConduitUiState.capabilities`.
- `model/Extras.kt`: nullable-field models + defensive parsers for every shape above.
- `ConduitViewModel`: owns the `ConduitExtras` instance (created in `connect()`, dropped in
  `disconnect()`), refreshes done/mute/latest-preview after `loadSessions()`, posts
  `sessions/last-visible` on open/leave and keeps a per-chat read watermark in
  `ConnectionStore.seenAt`, clears a Done mark when a chat is opened, polls
  `sessions/live-work` (fallback `live-steps`) every 4 s while a turn/queue is active and
  clears on `message.complete`/interrupt/busy=false, pages older history via
  `sessions/history-page` (`order=latest`, `offset` = raw rows held from `session.resume` +
  pages), fetches usage/reply-speeds/context-baseline when the Usage dialog opens, and calls
  `POST predict` (`kind=replies`) after each assistant turn only if the Settings toggle
  `predictReplies` is on (default off). Side question uses `POST side-question` with a
  105 s call timeout.
- UI (`ui/ConduitApp.kt`): chats list shows ✓ done, 🔕 muted, an unread dot (latest-preview
  `at` newer than seen watermark) and the plugin's latest preview ("You: …" for user rows);
  row menu + chat overflow have Mark done / Mute… (15 min / 1 h / 1 day / until unmuted) /
  Unmute / Side question; ChatScreen has an expandable "working…" line (phase/tool, agents,
  queued), predictive chips above the composer, a "Loading older messages…" row when
  scrolling to the top, and the Usage dialog shows cost/cache/reasoning/chain counts, reply
  speed and context baseline by category.
- Not implemented (out of this slice): chat-on-screen holds, kanban tasks, takeover,
  turn-surface, and `known` digests on history-page (older pages are fetched in full and
  deduped by row key). `mute_s` from chat list targets `row.id` only (no lineage root).

## conduit_push rich cards (Android)

Contract: `docs/CONTRACT_CARDS.md` (card schema v7). Cards are the structured result of the
`conduit_show` tool, not message text.

- `model/Cards.kt`: defensive parser for all 20 card types + composed elements/fields, board answer
  shape (`cards[]`, `layout`, `next`, `markdown`), and `boardForTool(name, input, output)` — uses the
  answer's cards, falls back to the call's `cards` arguments when the answer is absent (`ok:true` or
  no output), and switches to the plugin's `markdown` when any card can't be drawn. Unknown card
  types drop; duplicate `live` names in one set keep only the first. `latestLiveRows()` + renderer
  filter implement `live` replacement (a later card with the same `live` hides earlier rows' copies).
- `model/Models.kt`: `ChatMessage` now carries `toolName/toolId/toolInput/toolOutput/board`;
  `messagesFromRows()` projects stored `tool_calls` + `role:"tool"` result rows and keeps
  `conduit_show` args for answerless resume rows.
- `ConduitViewModel`: handles `tool.start`/`tool_call` and `tool.complete`/`tool_result` (dedupe by
  tool id), stores the parsed board on the tool row; new state `checklistTicks`, `diffCache`,
  `reviewRounds`; actions `tapCard` (POST `/boards/taps` then send the tap message; drops the tap
  via DELETE `/boards/taps` if chat switched / staged attachment / submit failed),
  `sendReviewMarks` (POST `/boards/taps` action `"review"` with every mark + per-decision notes +
  round note in one pass; callback gets the server `detail` verbatim on refusal/failure, and on
  success the round is re-read via GET `/boards/reviews`), `sendReviewMark` (single-mark wrapper),
  `toggleChecklist` (optimistic + POST `/boards/checklists`), `loadDiff` (GET `/boards/diffs`),
  `loadReviewRound` (GET `/boards/reviews`, cached), `refreshReviewRound` (same GET, replaces the
  kept round), `loadCardImage` (https via `HermesApi.getBinary` or `MEDIA:` via
  `/api/fs/read-data-url`).
- `model/Cards.kt` review models: `ReviewRound` now parses the host's saved `marks` (`decisions[]`
  with `decision/mark/option/note`, `note`) so `wasSent`/`markFor(id)` show settled marks;
  `ReviewMarkEntry` + `isComplete()` + `reviewTapBody()` build the §2.4 mark payload.
- `net/HermesApi.kt`: added `delete(path, timeoutMs)` and `getBinary(urlOrPath, timeoutMs)`.
  `net/ConduitExtras.kt`: capability-gated `checklistTicks`, `saveChecklist`, `postTap`, `dropTap`,
  `diff`, `reviewRound` (caps `board-checklists`, `card-taps`, `card-tap-drop`, `diff-cards`,
  `review-cards`). `TapResult` carries `error` (the server's `detail` via `apiErrorDetail`).
- `ui/Cards.kt`: Compose renderer for boards/cards/elements under the tool row in `ui/ConduitApp.kt`
  (tabs layout, title/source/actions with confirm dialog, checklist ticks, composed fields with
  values sent on tap, review decisions + pages via PreviewDialog, diff hunks + Load full diff,
  follow-up `next` chips). Review cards: a single decision stays a quick pick in the chat (tap an
  option or Skip → one POST); several decisions list their rows and open the **review sheet**
  (Dialog) with each decision's options, Approve / Change / Skip marks, a per-decision note field,
  a round note, and Submit that sends every selected mark in one POST (`Sent review` message).
  Pending picks stay in the sheet until Submit; errors show the server `detail` verbatim; after
  Submit the round reloads (marks show as settled / read-only, `Sent` on the card); sheets open
  read-only for a sent round and refresh the round on open. Everything is gated on the card
  capability strings (`CARD_CAPABILITIES` / `cardTypeAllowed`); absent caps render nothing and
  sending requires `card-taps`.
- Not implemented (out of this slice): `::conduit-board{id=cb-…}` line placement / desktop-board
  fallback, group-room boards, `::page` directives, earlier-round browsing in the review sheet
  (the sheet reloads the card's own round after Submit; iOS's width/appearance menu and round
  picker are not ported), local steps ticks are in-memory only.

## conduit_push rich surfaces (Android): artifacts, Live Pages, workspace, host terminals

Contract: `docs/CONTRACT_CARDS.md` §3-§5. All routes are on the plugin base
`/api/plugins/conduit_push` and capability-gated (absent caps hide the chats overflow entry and
the screen renders an "unavailable" line instead of crashing).

- `model/Surfaces.kt`: defensive parsers/types for `ArtifactItem`/`ArtifactPin`, `PageSummary`/
  `PageMeta`/`PageVersion`, `WorkspaceEntry`/listing/search/recent/`ResolveResult`, git status/
  diff/log/branches, `ReviewChangeSet`, `TerminalRow`/`PluginTerminalList`/`TerminalSettings`,
  plus `parsePageDirective` (`::page{id="…" v="…"}`, quoted or bare attrs, skips fenced code),
  `stripPageDirectiveText`, and page-data helpers `PAGE_DATA_MAX_VALUE_BYTES` (256 KB) /
  `isPageDataKey` (`[A-Za-z0-9._-]{1,128}`, not `.`/`..`).
- `model/LivePresentation.kt`: iOS `LivePresentation` port — `recognizes(html)` (`<!doctype html>`
  + `<!-- conduit:slides-v1 -->` in first 256 bytes, case-insensitive), `PROMPT` for
  "Create presentation" (left in the composer of a new chat, not sent), `prelude(prev,next,label,size)`
  (CSS + JS slide runtime: `main[data-conduit-deck] > section[data-conduit-slide]`, prev/next
  buttons, counter, Arrow/PageUp/PageDown/Home/End keys, horizontal swipe), and `injectIntoHead`
  (skips `<head>` inside comments, falls back to doctype/prepend).
- `ui/PageStorageBridge.kt`: Live Page `window.hermes.storage` JS bridge (`get`, `set`, `remove`,
  `keys` — exact iOS API names/Promises; also `window.hermes.maxLength` and
  `window.hermes.send` returning `undelivered`). `@JavascriptInterface` `ConduitPageStorage.call`
  hands a callback id to JS; Kotlin runs `GET/PUT/DELETE /pages/{id}/data` via the ViewModel,
  caches the data for the open page (mutex-serialized), validates key/256 KB/JSON and read-only
  older versions, then calls `window.__conduitStorageReply(id, error, jsonText)` on the main
  thread. Refusals mirror iOS: `bad_request`, `bad_key`, `too_large`, `read_only`, `unavailable`.
  `NO_STORAGE_SCRIPT` supplies `window.hermes.send` for other sandboxed previews/presentation.
- `net/ConduitSurfaces.kt`: capability-gated REST client over the signed-in `HermesApi`
  (artifacts + pins GET/POST/DELETE, pages list/meta/html/delete/data, workspace list/search/
  recent/resolve + actions `mkdir|new-file|save|move|duplicate|delete`, git status/diff/log/
  branches, git write action (`POST /workspace/git/{action}`: `init|stage|unstage|discard|commit|
  switch|pull|push|fetch`, returns the post-action status + the server's `detail` verbatim on
  failure), `review-changes`, terminals list/create/rename/delete/settings). Reads swallow errors
  → null/false like `ConduitExtras`; mutations return the detail.
- `net/HermesApi.kt`: added `getText(path, timeoutMs)` returning raw body + headers (`/pages/{id}/html`
  is text/html, not JSON) and `TextResponse`; `downloadToFile` streams an authenticated host file
  to a `.part` sibling (used for artifact media via `/api/fs/download`); `newAuthedRequest(url)`
  builds same-host authed OkHttp requests for interceptors.
- `net/TerminalSocket.kt`: `PluginTerminalSocket` — OkHttp WebSocket to
  `/terminals/socket?id=&since=&ticket=` (mints a ws ticket), JSON `hello`/`output`(base64)/`exit`
  frames in, `input`/`resize` out, close-code reasons mapped.
- `net/WorkspacePreviewClient.kt`: WebView relay for the host dev-server preview
  (`workspace-preview`, `ANY /workspace/preview/{port}/{path}`). Loads a pseudo-origin
  (`http://conduit-workspace-preview.local/`); `shouldInterceptRequest` forwards GET/HEAD for that
  origin and `localhost/127.0.0.1:<port>` through the plugin proxy with auth and
  `X-Conduit-Page-Headers`, maps `X-Conduit-Page-Status`/`X-Conduit-Page-Headers` back into the
  `WebResourceResponse` (real Content-Type, redirects), and renders plugin refusals (502 unreachable,
  403 terminals off/hosted, 504 timeout, 413/431) as a clear HTML error page. POST bodies are not
  relayed (WebResourceRequest exposes none).
- `ConduitViewModel.kt`: state + actions for all of the above (`openArtifacts`, artifacts paging by
  `before`, pins toggle, artifact open via `/api/fs/read-data-url` (images/html) or
  `/api/fs/read-text` (text in a `<pre>` preview); audio/video artifacts stream to the app cache
  via `/api/fs/download` (no 16 MB cap) with `/api/media` and `/api/fs/read-data-url` fallbacks,
  progress/error nested in `surfacesExtras: SurfacesExtrasUi`;  `openPages`, `openLivePage(id, v?)`, `togglePageMeta`, `deletePage`,
  `createPresentationDraft` (closes Pages, `newSession()`, sets `pendingDraft` to the slides prompt),
  and suspend `loadPageDataForBridge`/`savePageDataForBridge`/`removePageDataForBridge` used by the
  JS bridge and Data dialog; workspace root/mode, dir listing, file open in editor + save
  with `expected_mtime`, resolve (navigates to the file/folder), search/recent, create/move/
  duplicate/delete actions, git status/diff/log/branches read views + `gitMutate` write actions
  (`gitInit`/`gitStage`/`gitStageAll`/`gitUnstage`/`gitUnstageAll`/`gitDiscard`/`gitCommit`/
  `gitSwitch`/`gitPull`/`gitPush`/`gitFetch`; one `wsGitOps: WorkspaceGitOps` state field holds
  busy/notice/error so the `ConduitUiState` ctor stays under the JVM slot cap; re-reads log/branches
  and the file list after tree-changing actions), review-changes; host
  terminal list/create/delete/rename, one active terminal with ANSI-stripped output buffer capped
  at 64k chars, input + Ctrl-C, viewport `resize` frames, suspend terminal settings GET/POST for the
  dialog (`loadTerminalSettingsForUi`/`setTerminalEnabledForUi`), `workspacePreviewClient()`;
  `ws*`/host-terminal state reset on disconnect).
- `ui/SurfacesExtras.kt`: `WorkspacePreviewRequestDialog` (port/path prompt, prefilled for .html),
  `WorkspacePreviewDialog` (intercepting WebView), `ArtifactMediaDialog` (streaming download
  progress/error + `VideoView`/`MediaPlayer` inline playback from the cached file),
  `TerminalSettingsDialog` (GET/POST `/terminals/settings`, enable switch, supported/host note).
- `ui/Surfaces.kt`: `ArtifactsScreen` (kind chips, search, paging, pin/unpin, pinned view, link
  copy, image viewer via root `ImageViewerDialog`), `PagesScreen` (list, versions expand,
  open/delete, per-page **Data** dialog: list GET `/pages/{id}/data`, edit/add/remove JSON keys and
  Save via PUT/DELETE, local until Save; top-bar **Create presentation**), `WorkspaceScreen` (root field, Files/Search/Recent/Git/Reviews tabs, resolve
  field, entry menu, editor, git diff dialog, Git tab write actions: init when not a repo, toolbar
  Stage all/Unstage all/Commit/Pull/Push/Fetch, per-file Stage/Unstage/Discard, tap a local branch
  to switch; confirm dialogs for discard/switch, commit-message dialog, spinner/disabled while a
  mutation runs, server detail shown verbatim; top-bar **Preview** + .html entry/editor **Open
  preview** when `workspace-preview` exists), `PluginTerminalsScreen` (+ `PluginTerminalView`, settings
  icon → `TerminalSettingsDialog`, `onSizeChanged` → socket resize) and root
  `ArtifactMediaDialog` overlay in `ConduitApp.kt`.
- `ui/ConduitApp.kt`: chats overflow entries Artifacts / Live Pages / Workspace / Host terminals
  (capability-gated, next to Files/Projects); root-level preview dialogs (`pagePreview` sandboxed
  WebView: no file/content access, no DOM storage, external http(s) navigation intercept → browser,
  other navigation/`window.open` blocked; `mediaDataUrl` image viewer); `::page` button
  in `MessageBubble` opens the page via `openLivePage`; `PreviewDialog` gained `sandboxed`,
  `pageId`/`readOnly` storage bridge injection, and **Present slides** for `slides-v1` pages
  (full-screen framed deck, no storage bridge, Done returns to the page; font size follows system
  scale at launch).
- Not implemented (deferred): host preview relays GET/HEAD only (no POST/PUT bodies, no WebSocket
  HMR); terminal is plain ANSI-stripped text (no VT emulator); `::conduit-board` line placement;
  Live Page bridge maps failed host writes to `unavailable` rather than separating 404 `gone` /
  413 `too_large` (client pre-checks key/256 KB); older-version read-only is inferred from
  `version < current` (a `::page` directive naming the current version is editable, unlike iOS's
  named-version read-only); presentations are client-side `slides-v1` only — `present-v1` is the
  unrelated confirm-prompt capability, and deck creation is prompt-only (no deck editor/API).

## Local Live voice calls (Android): plugin relay + on-device audio

Contract: `docs/CONTRACT_VOICE.md` §3.5 (Local Live), §6 (relay), §7 (Android notes).

- `net/LocalLiveSocket.kt`: `LocalLiveApi.status(api)` reads `GET /local-live/status`
  (`available`/`reason`/`speech_server.{url,drive_turns,own_model}`/`front_model.{configured,available,model}`/
  `in_call`/`answers_alone`; the `api_key` field is never read or logged) and builds the wire frames
  like iOS `LocalLiveProtocol`: `session.update` (24 kHz PCM both ways, `server_vad` with
  `create_response`/`interrupt_response`, no tools/instructions), readiness `response.create`
  (`conversation:"none"`, `input_text: conduit-ready-<uuid>`), `input_audio_buffer.append`
  (base64 PCM16 24 kHz), `response.cancel`, `conduit.ping`, `conduit.turn.delta` (code-point chunks
  ≤ 4000) / `conduit.turn.done` / `conduit.turn.error`. Classic speak frames (`?mode=speak`):
  `speakSessionUpdate()` (`create_response:false` so a read-back server accepts it),
  `conversation.item.create` user item (`speakItem`) + `response.create` (`sendSpeak`). Agent mode:
  `conduit.agent {instructions, tools}` (`sendAgent`, sent before `session.update`) and
  `conduit.tool.result` (`sendToolResult`); `conduit.tool.call` decodes to
  `Listener.onToolCall`. `LocalLiveSocket` dials
  `httpUrl("/api/plugins/conduit_push/local-live/socket")?ticket=…` (+ `&mode=speak` for the
  Classic speak socket) with OkHttp `newWebSocket` (fresh ws ticket per dial, shared cookie jar +
  `X-Conduit-Client: android`), decodes plugin turn frames first (`conduit.turn`,
  `conduit.turn.cancel`, `conduit.tool.call`) then OpenAI Realtime server events (`session.created/updated`,
  `error`, `response.output_audio.delta`/`response.audio.delta`, output/input transcript delta/done,
  `speech_started/stopped`, `output_audio_buffer.clear`, `response.cancel*`, `response.done` status
  via `Listener.onResponseDone`), and maps 4xxx close codes to copy (4502 = speech server unreachable,
  4400 = reason, 4401 re-login, 4429 back off, 4503 config, 4500 host).
- `audio/LocalLiveAudio.kt`: `LocalLiveMic` = `AudioRecord` mono PCM16 at 24 kHz (~40 ms chunks;
  falls back to 16 kHz with linear 3:2 upsample), VOICE_RECOGNITION source, mute flag drops chunks;
  `LocalLivePlayer` = streaming `AudioTrack` 24 kHz mono with a writer thread + queue cap (~6 s),
  `clear()` for barge-in (drops queue, pause+flush+play) and an `onSpeaking(bool)` callback. Reused
  by the Classic speak path.
- `ConduitViewModel.kt`: Local Live state is nested under `ConduitUiState.localLive: LocalLiveUi`
  (Classic voice under `voice: VoiceUi`, replacing the old flat fields to keep the JVM ctor slots
  under 255; `javap` verified). Flow: open (gated on the `local-live` capability + status) →
  `startLocalLive` → on open send `conduit.agent` first when agent mode is on (contract §3.5), then
  `session.update`, 20 s `conduit.ping` keepalive → on `session.updated` send readiness check (90 s
  timeout) → when the plugin hands the marker back as `conduit.turn`, reply with the greeting
  (`LocalLiveApi.DEFAULT_GREETING`) as `conduit.turn.delta` + `conduit.turn.done` (shown in
  transcript; plugin/read-back/own_model reads it aloud) and start mic + playback → ready. Real
  `conduit.turn {turn_id,text}` runs a Hermes chat turn (`prompt.submit` on the open chat, or a new
  `session.create`; `session.steer` on an authority when busy) and `onEvent` forwards that session's
  `message.delta` → `conduit.turn.delta`, `message.complete` → `conduit.turn.done`, interrupt/error
  → done/error; `conduit_show` `tool.start`/`tool.complete` payloads for the call's chat become
  `localLive.cards` (latest 6, deduped). `conduit.turn.cancel` drops the turn id (reply still lands
  in the chat). Server audio deltas → player; `speech_started`/clear events → `player.clear()`
  (barge-in) + speaking=false. Agent-mode tool calls are answered with an error `conduit.tool.result`
  (no phone call tools wired yet). `stopLocalLive` closes socket, mic, player, jobs; called from End
  call, close, `disconnect()`, `onCleared()`. Classic speak: `speakWithSpeechServer(text)` opens
  `/local-live/socket?mode=speak`, sends `session.update` (speak) then item + `response.create`,
  plays audio deltas via `LocalLivePlayer`, closes on `response.done`; `stopVoiceSpeak()` sends
  `response.cancel` and tears down (also from `closeVoice()`, `disconnect()`, `onCleared()`).
- `ui/LocalLive.kt`: `LocalLiveScreen` — capability gate, host status card (speech server url,
  drive_turns/own_model, answers_alone warning, front-model availability, in_call warning), Agent
  mode switch (`conduit.agent`; enabled when `front_model.available` or `own_model`), Start button
  (runtime RECORD_AUDIO request via `rememberLauncherForActivityResult`), status line
  (Connecting…/Setting up…/Speaking/Muted/Listening), Mute / Stop reply / End call, call cards
  section (`RichBoardView` reusing `Cards.kt` with the chat card actions), auto-scrolling transcript
  (You/Hermes lines + partial input, greeting included), error banner. Reachable from the Voice
  screen card ("Open Local Live") and the Chats overflow ("Local Live call"), both gated on
  `local-live`. `ui/ConduitApp.kt` VoiceScreen adds a "Read aloud via speech server" card
  (`?mode=speak`) with editable text, Speak/Stop, Use transcript / Use last reply.
- `AndroidManifest.xml`: added `RECORD_AUDIO`.
- Not implemented (deferred): agent-mode phone tools (the `conduit.agent` frame is sent with an
  empty tool list and any `conduit.tool.call` gets an error result — job tools like start_job /
  list_jobs / cancel_job aren't wired on Android yet); the spoken/visual splitter (what's written to
  be seen stays out of what's spoken) and `conduit.tool.result {speak}` late updates;
  `answers_alone` is the host's `voice.speech_server.drive_turns` switch, so Android only surfaces
  the status flag (no socket parameter exists to toggle it); the host's
  `answers_alone` fallback copy. Voice history lives on its own screen now (`ui/VoiceHistory.kt`,
  see the Voice history section below). The mic/playback path is exercised only by a short on-device
  start/stop handshake (call reached Listening and the greeting round-tripped) — no long-running
  audio soak.

## conduit_push Pulse (Android)

Contract: `docs/CONTRACT_PULSE.md` (all 24 Pulse routes, card/feed shape, derived client states,
action rules, capability map). Pulse is reachable from the chats overflow menu ("Pulse", badge
with unseen count) only when both `pulse` and `pulse_feed` are in the probed capabilities; the
screen renders an "unavailable" card instead of crashing when a cap is missing.

- `model/Pulse.kt`: defensive parsers + types for `PulseState` (requires boolean `enabled`),
  `PulseCard` (id required; look / proposal / learned / do_it_like parsed nullable),
  `PulseFeed`, `PulseProposal` (unknown state → null), `PulseLook`/`PulseLookAction` (at most 2,
  unique `does`, ask/open/draft values validated; brief lines paired with `today_items` +
  `line_marks`), `PulseLearned` (`lessons`, `levels`, `preferences`), `PulseLeftOut`,
  `PulseMemoryItem` (id + text required), `PulseFollowup` + `parsePulseFollowups`
  (`GET /pulse/followups`), `PulseBackfillEstimate` + parser, `PulseRefusal` (iOS wording
  table + `note` fallback; `invalid` appends the note/field), `PulseResult` (Ok / Refused /
  Failed). `PulseState` also parses `followup_daily_tokens`, `followup_tokens_today`,
  `followup_daily_tokens_set`. iOS derived-state rules mirrored as Kotlin helpers:
  `isCleared`, `isHeld`, `isInProgress`, `isResting`, `isAwayForWrongTime`, `isRatable`,
  `canBeDone`, `doneAllowed(caps)`, `isActionable`, `actionAllowed(caps)`, `showsWhy(caps)`,
  `actionMessage`, `cameFromLine`, `lookedText`, `backText`, `restChoices(caps, night, briefTime)`,
  `canPutAwayForGood(caps)`, `heading`/`displayTitle`; `PulseRest.choices` mirrors iOS
  (night / brief-time aware, `half_hour` only with `pulse_half_hour`), `pulseDownReasons(caps)`
  drops `wrong_time` without `pulse_hours`.
- `net/PulseClient.kt`: capability-gated REST client over `HermesApi` (20 s timeouts on
  state/feed/learned/left_out/bring_up, 15 s on actions). Unlike `ConduitExtras`, calls return
  `PulseResult` so 400/409 `{"detail":{"code","note"}}` refusals reach the UI with the iOS wording;
  missing cap → `Failed("… (cap missing)")`. Routes: GET/PUT `/pulse`, POST `/pulse/report`,
  GET `/pulse/memory` (+`kind`), POST `/pulse/memory/forget`, POST `/pulse/asks`,
  GET `/pulse/feed?proposals=1&looks=1`, POST `/pulse/feed/seen`, `/pulse/rate`, `/pulse/done`,
  `/pulse/dismiss`, `/pulse/brief_line`, `/pulse/acted`, `/pulse/proposals/{id}/add|dismiss|undo`,
  GET `/pulse/learned`, POST `/pulse/learned/undo`, `/pulse/learned/reset`, GET `/pulse/left_out`,
  POST `/pulse/left_out/bring_up`, PUT `/pulse/levels`, GET `/pulse/followups`, POST
  `/pulse/backfill` (`estimate` → `PulseBackfillEstimate`; `start|stop|cancel` → full state).
  Refusal `note` falls back to `detail.field` / `problem` / `error` when `note` is absent.
- `ConduitViewModel.kt`: state `showPulse`, `pulseFeed`, `pulseState`, `pulseLearned`,
  `pulseLeftOut`, `pulseMemory`, `pulseError`, `pulseUndo`, `pulseBusy`, `pendingDraft`
  (`ChatScreen` consumes it into the composer once, like `sharedText`). `openPulse()` loads
  feed/state/learned/left_out/memory and starts a 60 s poll job that stops when the screen closes,
  a chat opens, the app is backgrounded (`inForeground` false skips fetches) or on disconnect.
  Feed is refetched after every action; the first feed with `unseen > 0` in a visit POSTs
  `/pulse/feed/seen {"ids":null,"proposals":true}` once. Actions: `pulseRate`, `pulseDone`,
  `pulseDismiss(until?)`, `pulseBriefLine(mark: done|rest|null)`, `pulseProposal(id, add|dismiss|undo)`,
  `pulseDoIt(card, words?)` (opens the card's chat or a new chat, prefills `actionMessage` /
  Ask `say` (+ `cameFromLine` in another chat), then POSTs `/pulse/acted` with `new_chat:true`
  when the card's own chat was passed over), `pulseChatLink`, `pulseUpdate(json)`/`pulseSetEnabled`,
  `pulseSendReport`, `pulseUndoLesson`, `pulseResetLearned`, `pulseSetLevel`, `pulseBringUp`,
  `pulseForget`, `pulseAsk`, `pulseBackfill(action, days?)` (replaces `pulseState` from the
  returned full state); callback helpers `pulseFollowups`, `pulseBackfillEstimate` and
  `pulseModelOptions` (`model.options` RPC) keep their transient results in Compose `remember`
  so no `ConduitUiState` constructor slot was added (still 237/255); `undoPulseAction()` reverses
  the ~6 s undo bar (Done, Not now, brief-line mark, proposal Add → `/undo`).
- `ui/Pulse.kt`: `PulseScreen` with tabs Feed / Followups / Learned / Left out / Memory / Settings. Feed tab:
  "N new" + quiet + trouble header, cards (heading, new / held labels, title/quote/news, look
  line/detail + generic facts, brief sections with per-line Done/Not now/Undo on `item` lines,
  proposal line + state + Add/Not now/Undo, in-progress / cleared / resting labels, timestamps),
  action row gated per §3 capability table (Done / Undo done, Not now menu with rest choices +
  "Don't bring it back" when the card has no Done, 👍/👎 with down-reason dialog, Why? expander
  with why/learned/looked/back, Do it, look Ask / Open / Draft(copy), Open chat), cleared cards
  collapsed behind "Done and cleared (N)". Learned tab: level pickers (followup/deadline/next →
  push/screen/brief/off), lessons with Undo, preference lines, Reset everything (confirm, gated
  `pulse_explains`). Left out tab: entries + Bring it up. Followups tab: `GET /pulse/followups`
  list (decision, text, news, why, evidence, profile/chat/checks/next-check/updated) with Refresh.
  Memory tab: Ask field (`pulse_asks`) + items with Forget. Settings tab: status card + enabled
  Switch (PUT `enabled`), host/home problems, chat/model/next-report/cards rows, Send a report
  now when enabled; grouped sections — **Report times** (1–12 editable `HH:MM` rows, add/remove,
  Save `report_times`; `daily_report` Switch; `brief_time` editor gated `pulse_daily_brief`;
  `time_zone` editor), **Quiet & night** (`quiet_until` "today"/null buttons; Mon–Sun
  `quiet_days` toggles + Save; `night` on/off + from/to + Save; gated `pulse_quiet`/`pulse_hours`),
  **Budgets** (`nudge` gentle/balanced/eager; `memory_daily_tokens`; `followup_daily_tokens`
  editor + "follows nudge" Switch sending `null`; gated `pulse_nudge`), **Model** (Dropdown from
  `model.options` RPC + Default/Use Default (`model:null`) + manual provider/model Save; gated
  `pulse_model`), **Profiles** (`report_profiles` all/this; `excluded_profiles` checkboxes from
  `other_profiles` + known profiles + current exclusions, Save; gated `pulse_profile_exclusions`),
  **Note** (1500-char editor + Save/Clear; gated `pulse_note`), **More** (memory, followups,
  look_ahead, inbox_deadlines, look_first, where, private_pushes, spots Switches gated per
  capability), **Backfill** (state/from/to/days metadata, days 1–365 field, Estimate (shows
  chats/tokens/chunks/budget/days needed), Start / Carry on / Pause (`stop`) / Cancel). Client-side
  HH:MM / 10k–5M budget / 1–365 day validation disables Save and shows inline error. All PUTs send
  only that section's known keys (partial PUT; unknown GET fields preserved on the host) and the
  state is replaced from the PUT response. Error banner shows refusals; undo bar auto-clears after 6 s.
- `ui/ConduitApp.kt`: overflow entry gated on `pulse` + `pulse_feed`, router branch
  `showPulse -> PulseScreen`, `pendingDraft` consumed by ChatScreen, chats list hides the known
  Pulse home chat (`feed.homeChatId`).
- Deferred (not in this slice): Do it's Bot Chat target (`do_it_like.route:"bot"` falls back to a
  new chat; another profile's chat can't be opened from the default-profile gateway); proposal
  phone changes (`change_id`/`undo_id` are not applied to a phone calendar/reminders store —
  Add/Undo still call the host and show the returned state); Kanban task deep link (shown as
  text only); `pulse-more-shapes` (`number`/`waiting`/`found` looks render as generic key/value
  facts, not advertised); per-preference reset buttons (reset-everything works); brief-line marks
  update only after the feed refresh; no "held for next brief" grouping section — held cards
  stay in the open list with a "Held for the brief" tag; `/pulse/followups` rows are read-only
  (the list carries no card id, so Done/Not now/answer stay on the Feed cards); `POST /pulse/asks`
  with a chosen time is not wired in the UI; `quiet_until` only offers "today"/clear (no custom
  date/time picker).

## Tasks/Kanban + Feeds/Inbox (Android)

Contract: `docs/CONTRACT_TASKS_FEEDS.md`. Two namespaces with different gating:

- **Tasks** lives on Hermes' own Kanban dashboard plugin `/api/plugins/kanban/*` — **no**
  conduit_push capability string. Reachability is the `GET /boards` probe; a 404/405/501 (or
  `Plugin not found`) flips `kanbanAvailable=false`, which hides the "Tasks" menu entry;
  `TasksScreen` also renders an "unavailable" line if the probe failed in some other way.
  Boards are shared/cross-profile (never send `profile`; board selection is client-side;
  `/boards/{slug}/switch` is never called). Every board/task call sends `?board=<slug>` once
  selected; ids go through a `.`/`..`/slash reject + URL-encode guard.
- **Feeds/Inbox** lives on conduit_push `/feeds*`, gated on the `feeds` capability;
  `inbox.list` is `-32601` on this host so there is no scheduled-jobs half (feeds-only Inbox).
  The `/sessions/kanban-tasks` chat line is gated on `chat-kanban-tasks`.

What landed:

- `net/HermesApi.kt`: added `patch(path, body, timeoutMs)`, `wsPathUrl(path, ticket, params)`
  (used by the Kanban events socket), `postMultipart(path, field, fileName, contentType,
  bytes, formFields, timeoutMs)` (Kanban attachment upload), and `apiErrorDetail(ApiException)`
  which pulls FastAPI `{"detail":"…"}` (or feeds `{"detail","code"}`) out for verbatim display.
- `net/ConduitKanban.kt`: `ConduitKanban(api)` — `BASE=/api/plugins/kanban`, no conduit_push
  gate, `available`/`checked` flags. Reads (`boards()`, `board(slug)`, `task(slug, id)`,
  `assignees(slug)`, `log(slug, id, tail)`) swallow errors; mutations (`createTask`,
  `patchTask`, `deleteTask`, `addComment`, `reclaim`, `reassign`, `specify`, `estimate`,
  `dispatch`, `uploadAttachment`, `createBoard`, `updateBoard`, `archiveBoard`) return
  `KanbanOp(value, error)` so 400/409 details reach the UI (specify/estimate 120 s because
  they call the auxiliary LLM; dispatch 90 s; upload 60 s; normal writes 20 s; `createBoard`
  always sends `switch:false`; `archiveBoard` never sends `delete=true`). `openEventSocket`
  builds a `KanbanEventSocket`. Boards are shared/cross-profile (no `profile`, never `/switch`).
- `net/KanbanEventSocket.kt` (new): one `WS /api/plugins/kanban/events?ticket=&board=&since=`
  connection — fresh single-use ticket per connect via `mintTicket()`, `since` only when a
  valid cursor > 0 (never 0/guessed), `board` pinned at handshake; parses
  `{"events":[{id,task_id,run_id,kind,created_at}],"cursor":int}` into `KanbanLiveEvent`s and
  emits `KanbanWsSignal.Open/Events/Closed(code, reason, httpCode)` on OkHttp's reader thread.
- `net/ConduitExtras.kt`: feeds methods gated on `feeds` — `feeds()`, `createFeed`,
  `updateFeed`, `deleteFeed`, `feedReports(feedId, unread, unmuted, severity, before, limit)`,
  `feedReport(id)` (reads via `call{}`), and `markFeedReports`, `markFeedsReadAll` returning
  `FeedOp(value, error)` so refusals show verbatim; `chatKanbanTasks(sessionId)` gated on
  `chat-kanban-tasks` (10 s). Mutations use 20 s, reads 15 s.
- `model/Kanban.kt`: `KanbanBoardMeta`/`KanbanBoards`, `KanbanTask` (all nullable except
  id/status, title defaults `"Untitled task"`; board rollups `link_counts/comment_count/progress`
  nullable), `KanbanColumn`/`KanbanBoard`, `KanbanTaskDetail` (+ comment/event/attachment/run/
  link-task/child-result), `ChatKanbanTask`/`ChatKanbanTasks` (key = `board/id`),
  `KanbanAssignee`, `KanbanWorkerLog`, `KanbanEstimate`, `KanbanActionResult`,
  `KanbanLiveEvent`/`KanbanEventFrame`, `KANBAN_STATUS_ORDER`, `kanbanStatusLabel`.
  Malformed rows dropped.
- `model/Feeds.kt`: `Feed`/`FeedLatest`/`FeedListener`/`FeedListing`, `FeedReport`/`FeedLink`
  (feed ids validated `^f_[0-9a-f]{12}$`, report ids `^r_[0-9a-f]{16}$`, malformed dropped),
  `FeedReportsPage`, `FEED_PUSH_SETTINGS`. `token` is held but never rendered/logged.
- `ConduitViewModel.kt`: state `showTasks`, `kanbanAvailable`, `kanbanBoards`,
  `kanbanBoardSlug`, `kanbanBoard`, `kanbanBoardLoading`, `kanbanTaskDetail`,
  `kanbanTaskDetailId`, `kanbanDetailLoading`, `kanbanBusy`, `kanbanError`, `kanbanChatTasks`,
  `kanbanChatTasksSupported`, plus `kanbanExtra: KanbanExtraUi` (nested data class for the
  JVM ctor slot cap — `ConduitUiState` 216/255 slots, javap-checked: assignees, live,
  log/logTaskId/logLoading, estimate/estimateTaskId/estimating, notice); `showInbox`,
  `feedView` ("feeds"/"reports"), `feeds`, `feedsLoading`, `feedListener`, `feedReports`,
  `feedReportsNext`, `feedReportsLoading`, `feedReportsMore`, `feedReportsFeedId`,
  `feedReportsUnreadOnly`, `feedReport`, `feedBusy`, `feedError`. Connect: creates
  `ConduitKanban`, probes `/boards` (also seeds `kanbanBoardSlug` from `current`/first),
  preloads feeds when the cap exists. Actions: `openTasks/closeTasks/refreshTasks`,
  `loadKanbanBoards/selectKanbanBoard/loadKanbanBoard`, `loadKanbanAssignees`,
  `openKanbanTask/closeKanbanTask/loadKanbanTask`, `createKanbanTask` (POST then PATCH if a
  target status was picked), `editKanbanTask` (PATCH only changed keys; never sends
  `status:"running"`), `deleteKanbanTask`, `commentKanbanTask` (author `conduit`),
  `kanbanReclaim`, `kanbanReassign` (reclaim_first=true; blank unassigns), `kanbanSpecify`
  (ok:false reason verbatim), `kanbanEstimate`, `kanbanDispatch`, `kanbanLoadLog` /
  `clearKanbanLog`, `kanbanUploadAttachment`, `createKanbanBoard`/`updateKanbanBoard`/
  `archiveKanbanBoard`, `clearKanbanNotice`, `loadChatKanbanTasks`, `openChatKanbanTask`;
  `openInbox/closeInbox`, `loadFeeds`, `openFeedReports/closeFeedReports/toggleFeedReportsUnread/
  loadFeedReports` (reset + `before=next` paging), `openFeedReport` (marks read on open,
  fetches full, updates counts), `setFeedReportRead`, `markAllFeedsRead` (up_to = newest
  shown; unmuted for All unread), `createFeed`, `deleteFeed`, `updateFeed`.
  **Live events WS** (`startKanbanWs`/`stopKanbanWs`/`onKanbanLiveEvents`): connected while
  the Tasks screen is visible + foreground; one socket per selected board (`startKanbanWs`
  reopens on board change, closes on closeTasks/background/disconnect); fresh ticket each
  connect; cursor from `/board.latest_event_id` when > 0, omitted otherwise; any frame
  coalesces in a 300 ms trailing window then re-reads `GET /board` (+ open task detail;
  750 ms retry when `kanbanBusy`, dropped otherwise); reconnect backoff 1/2/4/8/15/30/60 s
  with 75–100% jitter, reset after 15 s healthy; 1008 policy violation or HTTP 401/403/404
  ends the stream for that board (polling carries on); 3 consecutive handshake failures
  also stop until refresh/board change. Polling: Tasks screen 4 s tick — fallback: detail
  every tick, board every other (8 s); while `kanbanExtra.live`: both every 60 s; skipped
  while `kanbanBusy`/background; Inbox 60 s feed poll. All new state reset on `disconnect()`
  and poll/WS jobs cancelled there. `setInForeground` stops/starts the Kanban WS.
- `ui/Tasks.kt`: `TasksScreen` — board chips (+ "● live" when the WS is healthy) with an
  overflow menu (New board…, Edit board…, Archive board…, Dispatch now…; confirm/editor
  dialogs; new board is created with switch=false and selected client-side, archive is
  recoverable and never hard-deletes), lanes with task rows (status dot, assignee, priority,
  comment/link counts, progress, summary), "This chat" section (chat tasks with board name +
  status, tap opens on its board), add-task dialog (title + body), task detail (fields, body
  Markdown, result, latest summary, last failure, linked tasks, child results, attachments
  with Attach upload via OpenDocument picker + names/sizes/content-type/uploader,
  comments + post box, runs), horizontal action row (Edit, Reassign picker from
  `/assignees`, Specify on triage, Reclaim on running, Estimate + estimate card with tokens/
  complexity/rationale/model, Worker log dialog with exists/size/path/content/Reload,
  Delete confirm), edit dialog (title/body/status — no `running`). Top-bar back returns
  detail → board → caller.
- `ui/Inbox.kt`: `InboxScreen` — All unread row (counts, critical dot, Mark all read),
  pinned/folder/loose/muted sections, feed row menu (mark all read, unread only, pin/unpin,
  mute/unmute, delete confirm), New Feed dialog (name + push), listener status line; reports
  page with "Unread only" toggle, per-row read/unread state, Mark all read, Load more (paging
  by `next`); report detail (severity/feed/time, title, Mark read/unread, Markdown body via
  `renderMarkdown`, http(s)-only link buttons).
- `ui/ConduitApp.kt`: router branches `showTasks -> TasksScreen`, `showInbox -> InboxScreen`;
  "Tasks" in the Chats overflow (gated `state.kanbanAvailable`) and the Chat overflow;
  "Inbox" (with unread count from preloaded feeds) gated on `feeds` in both menus; ChatScreen
  `LaunchedEffect(current?.id, capabilities)` calls `loadChatKanbanTasks()`.

Deferred (not in this slice): decompose (only specify/reclaim/reassign/estimate/dispatch/log/
attachments upload/board admin landed); bulk update; workflow labels + `/workflow` manual-move
allow-list; profiles/projects/orchestration/model-option editors; attachment download/delete
(only upload + listing); diagnostics, active workers, run inspect/terminate, task events list;
home channels; board export/import and hard-delete; task detail keeps no unsaved inline draft
(edits go through a dialog, so the poll/WS refresh can replace the detail safely); Feeds
settings sheet (rename/group/push/keep_days/keep_reports), rotate token, feed address/token +
copy test command, listener enable/port/bind admin (`PUT /feeds/listener`, composer-side),
severity filter and `q` search on reports, scheduled-jobs Inbox (`inbox.list`/`inbox.read` —
unsupported on this host); chat composer "tasks line" above the input (only the Tasks screen
"This chat" section + chat menu entry exist) and 15 s chat-task polling while open tasks
exist.

## Bots Home / Bot Chat (Android)

Contract: `docs/CONTRACT_BOTS.md` (dual transport: JSON-RPC `profiles.*` / `session.*` on the
existing `/api/ws` socket + conduit_push REST). Reachable from the Chats overflow ("Bots", gated
on `botsSupported` = a successful `profiles.list`, never a plugin capability) and from a compact
**Bots strip** at the top of the Chats list whenever the roster is non-empty.

- `model/Bots.kt`: defensive parsers + derived rules — `BotProfile` (`profiles.list` row: name,
  `ui_meta["hermes-bots"]` title/pinned/hidden/color/face/sectionId/sectionName, `canonical_session`,
  `last_session.last_active`, `has_avatar`, `ui_meta_revisions`), `displayLabel` (title → display_name
  unless it equals the id → id capitalised), `shownColor` (meta color → starter-face hex → hash
  palette), `categoryName` (sectionId + trimmed sectionName ≤ 40), roster order (pinned first, then
  last activity desc, then name). `parseBotRoster` returns null when `profiles` isn't an array
  (decode failure ≠ no bots). Bot Chat: `parseBotChatLookup` is fail-closed (a row without a
  non-empty `id` → null), `resolveBotChat` mirrors `BotChatResolver.resolve` (canonical rows →
  roster-confirmed id match else first; none + roster canonical id → `UnconfirmedAbsence`; none +
  no roster id → `Create`), `isBotChatTitleCollision` (code 4022 / "already in use"),
  `isShapeRefusal`, `isMissingMethodError` (-32601 → Bot Mode hidden), `BotSlug` (ASCII fold,
  `u<hex>` non-Latin tokens, `[a-z0-9_-]`, max 64, `^[a-z0-9][a-z0-9_-]{0,63}$`). Workstreams
  (`BotWorkSnapshot`/`BotWorkItem`/`BotWorkCounts`, rows need `ref` + known `kind`; approval
  `request_id` parsed), `BotWorkSettings` (`/workstreams/settings`), `BotHolds`/`BotHold`
  (visibility `level`+`own`+`bots`)/`BotDirectoryPolicy`/`BotDirectoryCategory`, `BotDetails`
  (description + `soul` + `BotCapabilityRow`s from `profiles.describe`), `BotPluginState`
  (`/profiles/plugin`), `parseWaitingCount`, and the Bots Home status composition `BotStatus` +
  `botStatusFrom(work, waitingCount, replying)` + `botStatusLine` (needs you → helping → working →
  agents running → replying → waiting on → idle; `botReplyingLabel` maps the newest `/live-steps`
  step of a bot's running chat to "Replying · thinking/tool/…"; rooms remain deferred).
- `net/ConduitExtras.kt`: bot REST helpers gated on their caps — `botWorkstreams(profile)`,
  `botWaitingCount(profile)`, `botLiveSteps(profile)` (now used for the "replying" pill),
  `botHolds(profile)`, `botPolicy()`, `botPluginState(name)` (`?name=`, never `profile=`),
  `botTurnOnPlugin(name)` (`POST {name}`, 100 s timeout, returns `FeedOp` so 400/409/501/504
  `detail` reaches the UI), and the write helpers: `botWorkAction(profile, ref, action, body)`
  (`POST /workstreams/{ref}/{action}`), `botWorkSettings(profile)` / `saveBotWorkSettings(profile,
  patch)` (`GET/POST /workstreams/settings`), `removeBotHold(profile, id)`,
  `setBotHoldVisibility(profile, id, visibility, bots)`, `saveBotPolicy(category, level, bots)`
  (all return `FeedOp` with the server's `detail` on refusal).
  They use a `botCall` catcher that does **not** flip the dashboard's `available=false` on a
  per-bot `404 Plugin not found` (that is the normal "plugin off for this bot" state, shown as an
  unavailable line in the overview). `profileQuery` omits `profile` for `default`.
- `ConduitViewModel.kt`: state `botsSupported`, `showBots`, `bots`, `botsLoading`, `botsError`,
  `botsView` (grid|list), `botNotice`, `botOpError`, `botAvatars`, `botStatuses`,
  `botOverviewName`, `botDetails*`, `botWork*`, `botHolds*`, `botPolicy*`, `botPlugin*`,
  `botBusy`, `botDeleteTarget`, `currentBotProfile`, `currentBotLabel`, plus
  `botsAdvanced: BotWorkSettingsUi` (nested data class for the JVM ctor slot cap: `ConduitUiState`
  at 207/255 params: editTarget/editBusy, avatarBusy, workBusyRef, workSettings*/holdBusyId/
  policyBusy). Roster:
  `loadBotRoster()` on connect (silent), from `loadSessions()` while unsupported, on Bots open and
  every 20 s while Bots/overview is open and foregrounded (`startBotsPolling`); `profiles.get_asset`
  avatars once per connection; `latest-preview` merged into `previews` for canonical chat ids.
  `refreshBotStatuses` also fetches `GET /live-steps?profile=` for each visible bot (cap
  `live-steps`) to compose the "replying" pill.
  Canonical open: `openBotChat(bot)` = one flight per bot (`botOpenFlight`) → `session.list
  {profile, title:"Bot Chat", limit:200, include_hidden:true}` → decision table; create uses
  `session.create {profile, title:"Bot Chat", hidden:true, follow_profile_config:true}` (authority
  shape `source:"gui"` + `request_id`, retried on shape refusal) + eager `session.title` (or
  `authorityMutate rename` on the authority, now takes `profile`), collision/no-stored-id →
  re-lookup and adopt. Open = `openSession(row, profile, label)`: `sessionProfiles[id] = bot`
  for every session-scoped RPC (`profiled()` adds `profile` to `session.resume`, `prompt.submit`,
  `session.steer`, `slash.exec`, `session.interrupt`, `session.stats`, `commands.catalog`,
  `session.title`, `authorityMutate` rename; background fences/transcript resumes too); the chat
  title shows the bot's display label without writing it; `store.lastSession` is not set from
  bot chats. Overview: `openBotOverview` loads `profiles.describe`, `/workstreams`,
  `/workstreams/settings`, `/directory/holds`, `/directory/policy`, `/profiles/plugin`;
  `turnOnBotPlugin`; `refreshBotOverview`; `closeBotOverview`. Create: `createBot(name,
  description, provider, model)` → `profiles.create` (slug from typed name; provider+model pinned
  only when both filled; `model_set:false` noted; then `POST /profiles/plugin` in the background
  when `bot-plugin` exists). Edit: `openBotEdit`/`closeBotEdit`/`saveBotEdit` →
  `profiles.configure` with only changed sections (description, soul, provider+model pin,
  `disabled_skills`, `enabled_toolsets`, `enabled_mcp_servers`; bot title edit merges
  `ui_meta["hermes-bots"]` carrying unknown keys, strips image/pet/chat, sends
  `ui_meta_expected_revisions`; `applied.ui_meta_conflicts` shown as retry; `confirm_required`
  surfaced as message). Duplicate: `duplicateBot` → `profiles.create {name:"<name>-N",
  clone_from, description}` then `profiles.configure` copies ui_meta with title "<title> (copy)"
  dropping created/hidden/pinned/chat. Avatar: `setBotAvatar(name, bytes)` center-crops to 256×256
  PNG, base64 data URL ≤2 MB → `profiles.set_asset {name, asset:"avatar", data}`;
  `clearBotAvatar` sends `clear:true`. Work/Holds/Policy edits: `botWorkAction(ref, action,
  text?/requestId?/choice?)`, `saveBotWorkSettings(patch)`, `removeBotHold(id)`,
  `setBotHoldVisibility(id, level, bots)`, `saveBotPolicy(category, level, bots)` (refusal
  `detail` → `botOpError`, success notices reload affected data). Delete:
  `askDeleteBot` → `deleteBot` → `DELETE /api/profiles/<encoded>` (30 s) with `apiErrorDetail`.
  Everything resets on `disconnect()`.
- `ui/Bots.kt`: `BotsStrip` (Chats top row), `BotsScreen` (grid of 3 / list toggle, Pinned row +
  category sections with uncategorised last under "Other", real avatars via `DataUrlImage` or
  initials on `shownColor` (hsl/#hex parsed client-side), status pill, idle subtitle from
  latest-preview/roster preview/description/"Bot Chat", last-activity time, ⋯ menu Overview/Chat,
  long-press = Overview, New Bot dialog with slug preview & disabled Create until valid),
  `BotOverviewScreen` (portrait + label + profile id + status, "Chat with <bot>", Edit (top bar),
  Change/Set avatar + Remove avatar + Duplicate, Conduit plugin
  section: On / Off + Turn On when `can_turn_on` / host-steps copy when not / default-profile copy,
  Details: model, description, skills enabled/off, toolsets, MCP servers; Work: policy, counts,
  work rows with approval/error/result/step + action chips for `actions` (Send dialog for `send`,
  Approve/Deny with `request_id`, other allowed actions one tap) + Settings dialog editing
  policy/coordination/after_restart/workstream_approvals/quick_steps/max_running (changed values
  only); Holds: entries with category/relation/visibility/summary/flag/needs-confirmation +
  Visibility dialog (private/selected/my_bots/category with bot multi-select) + Remove confirm;
  Directory policy: host-wide category levels with Edit dialog (level + selected bots); Delete
  bot… with confirm). `EditBotDialog` edits title, description, soul, provider/model, skills,
  toolsets and MCP toggles (only changed sections; profile id read-only). `ui/ConduitApp.kt`:
  router `state.botOverviewName != null -> BotOverviewScreen`, `state.showBots -> BotsScreen`;
  Chats overflow "Bots" gated on `botsSupported`; `BotsStrip` above the search field; Chat
  overflow "Bot info" when the open chat is a Bot Chat.
- Verified on the phone (`hermes-web.gophernuttz.us`): roster (6 bots, avatars), Bot Chat opens for
  `analyst` and `default` with profile-scoped resume (model resolved per profile), overview shows
  plugin Off + Turn On for analyst and Work/Holds data for default, policy table, New Bot dialog;
  slice #13 verified read-only: overview renders Edit / Change avatar / Remove avatar / Duplicate /
  Work Settings; Edit Bot dialog and Policy Edit dialog open and cancel; Work settings dialog shows
  live values (lookups / ask / continue / chats / 5 / max 4); Holds empty + full directory policy
  rows render; no FATAL in logcat.
- Deferred (not in this slice): Bots Home rooms + live session registry (only workstream counts +
  waiting count + `/live-steps` "replying" inferred per visible bot; no WS session registry index,
  no in-room status); voice adopt/call-ended (`POST /workstreams/adopt|call-ended`); model change
  `confirm_expensive_model` resend (currently `confirm_required` message is surfaced and the edit
  can be retried after the model is confirmed in Hermes); bot section/category editing, local bot
  order/categories sync (`bots.order`/`bots.categories`); create writes no `ui_meta`
  title/soul/color and no `clone_from` choice (fresh profile, display label = slug); Bot Chat
  hygiene filter on ordinary chat lists (modern gateways hide the row server-side);
  `workstream_sessions` filtering out of the chat list; overview Artifacts row (artifacts screen
  exists, not embedded in the overview); non-authority `session.create` with `inline_images` etc.;
  open-flight join for a second tap on the same bot while the first is in flight (second tap is
  ignored, not joined); workstream coordination/question `answer` dialog (model supports the
  call but only ref actions from `work` rows are rendered).

## Group Rooms / Group Chats (Android)

Contract: `docs/CONTRACT_ROOMS.md` (dual transport: gateway JSON-RPC `groups.*` on `/api/ws` +
conduit_push REST `/rooms/…`). Reachable from the Chats overflow (and Chat overflow) as
**"Rooms"**, gated on `roomsSupported` (`groups.capabilities` foundation methods:
`list/create/state/send/log/disband`) OR Linked Rooms plugin caps (`room-invites`,
`room-copies`, `room-approvals`, `room-links`, `room-leave`).

- `model/Rooms.kt`: defensive parsers/types — `GroupCapabilities` (`foundationSupported`,
  `maxLogLimit`), `GroupMember` (identityKey member_id→profile→handle, `isPeer`), `GroupRoom`,
  `GroupRoomState` (`GroupDriverStatus`, pending approvals, peer routes, member activity,
  `maxContinues`, `routingModes`), `GroupEvent`/`GroupLogPage` (raw `kind`, lenient actor/payload),
  `GroupRoomContext`, `SendReceipt`, `RoomCopy`, `RoomInvite`, `RoomDraft`, `RoomApproval`,
  `RoomPeople`, `RoomChoices`/`RoomChoicesInfo`, plus `roomSpeakerLabel` and
  simplified `continuableRoomPauses` (bounded `room.activity` + `room.continued` grants within
  `max_continues`, ended by stop/new user message).
- `net/ConduitRooms.kt`: `ConduitRooms(rpc, api, extras)` — RPC helpers `capabilities`, `list`,
  `state` (include_disbanded=true), `log`, `send` (client `event_id` retry key, `payload.text/
  thread_id`), `stop`, `continueRoom`, `disband`, `approve` (`choice` once/deny, `resolved==0`
  → already settled), `context`; errors via `RoomOp(value, error)` with `rpcErrorMessage`
  (JSON-RPC message + data.reason). REST helpers capability-gated on `ConduitExtras.has`:
  `roomCopies`, `copyLog`, `roomApprovals` + `answerRoomApproval` (35 s), `roomInvites` +
  `declineInvite`/`removeInvite` (60 s mailbox wait), `roomDrafts`, `roomPeople`, `leaveRoom`
  (agents:null, 60 s), `roomChoices`. Reads swallow errors; writes show the plugin `detail`.
- `ConduitViewModel.kt`: `ConduitUiState` was split to stay under the JVM 255-slot constructor
  limit — `RoomsUiState` (nested as `rooms`) and `UpdateUiState` (nested as `update`), plus all
  references migrated (`state.rooms.…`, `state.update.…`); remaining ctor slots ~236 synthetic.
  ⚠️ Headroom is only ~19 slots: any new field group on `ConduitUiState` MUST be a nested
  data class (like `RoomsUiState`), never loose top-level params. Verify after changes:
  `javap -p app/build/tmp/kotlin-classes/debug/app/hermesconduit/ConduitUiState.class` — every
  constructor (incl. the default-args synthetic with int masks + DefaultConstructorMarker) must
  stay ≤ 255 slots (long/double = 2 slots) or ART dies at startup with a NPE on `<init>`.
  Room state/actions: probe `groups.capabilities` on connect; `openRooms/closeRooms/
  refreshRooms` (groups.list page-walk up to 10 pages + copies/invites/drafts/approvals +
  log-tail previews per room); `openRoom/openCopyRoom/closeRoom`; open hosted room =
  `groups.state` + bounded tail `groups.log` (window `min(200, max_log_limit)`,
  `since_seq = max(0, latest-window)`); poll every 3 s while the room screen is visible and the
  app is foregrounded (log delta, gap detection / state+tail resync, `takeLast(400)`, state
  refresh every tick when idle else every 4th, disband/not-found closes the surface with a
  list notice); copies poll `GET /rooms/copies/log` read-only; `sendRoomMessage` with
  optimistic append and `roomPendingSend` keeping the `event_id` for `retryRoomSend`;
  `stopRoom`, `continueRoomDiscussion`, `approveRoomPending`, `approveRoomElsewhere`,
  `disbandRoom`, `saveRoomContext`, `leaveRoomCopy`, `declineInvite`, `removeInvite`; all state
  resets and jobs cancelled on `disconnect()`.
- `ui/Rooms.kt`: `RoomsScreen` — approvals first, then invitations (Decline/Remove), drafts,
  copies ("Hosted by X"), hosted rooms (name, member labels, Linked/Own-bots chip, last-message
  preview, time), clean centered "No rooms yet" empty state. `RoomChatScreen` — title/subtitle
  (members/working/needs you/hosted by), markdown message bubbles with sender + time +
  attachments names, compact captions for non-message events (Continue button on continuable
  bounded discussions), hosted approvals (`groups.approve`) + plugin approvals
  (`/rooms/approvals/answer`), composer + Stop + failed-send Retry/Discard, Group info dialog
  (members + `/rooms/people` owners/status + peer routes), Group settings dialog (purpose/notes/
  routing/lead via `groups.context` when advertised and context present; read-only otherwise;
  room choices read-only), delete/disband and leave confirm dialogs.
- `ui/ConduitApp.kt`: router branches `openRoomId != null -> RoomChatScreen`,
  `showRooms -> RoomsScreen`; "Rooms" in Chats and Chat overflow menus gated on
  `vm.roomsEntryAvailable(state)`.
- Verified on the phone (`hermes-web.gophernuttz.us`): build installs and launches (crash from
  oversized ConduitUiState constructor fixed via nested state classes, javap-checked); Rooms
  menu entry shows; host has no rooms/copies/invites/approvals (contract live samples) so the
  screen shows the clean empty state (`rooms.png`).
- Deferred (not in this slice): New Group Chat create flows (`groups.create`, `POST /rooms/drafts`,
  invite accept/join with agent choices, draft start/withdraw, `groups.members.update` roster
  edits, `groups.rename/retry/discard/peer.*`); posting in copies (`POST /rooms/copies/messages`;
  copies are read-only) and deleting/forgetting copies (`room-forget`); room attachments
  (`groups.attachment.upload/download`, `/room-files` staging, `@file:` refs); room pictures
  (`/room-images`), looks (`/rooms/looks`), Links/identity/own-bots management, room chats
  ("Ask your agent about this room"), setup (`/rooms/setup`), boards in rooms (`/boards/rooms`),
  room choices editing (`PUT /rooms/choices`, defaults); unread watermarks per room (list shows
  last-message preview instead); WS push stream for room logs (polling is the supported
  mechanism — no server push exists); profile-scoped room routes (default profile only);
  invite "just me" / agent selection; accepting/continuing from a room's host when
  `groups.continue` budget data is absent.

## Server→client requests (approval / clarify)

Frames arrive with a string id `srq-…` and a method (not "event"). Reply with a JSON-RPC response
frame: `{"jsonrpc":"2.0","id":"srq-…","result":{…}}`.
- `approval`: params session_id, request_id, command, description, choices[] → `{"choice": <choice>}`
- `clarify`: params session_id, questions[{qid, question, choices[], multi_select}] →
  `{"answers": {qid: answer}}` (empty map = skip)
- `request.cancel` event carries the withdrawn id in payload.id (`StreamEvent.messageId`).
- Unknown methods get `-32601` so the gateway stops waiting.

## Notification actions (approval / clarify / quick reply to recent chats)

Shade actions on the three local notifications (`hermes_events` channel, ids 1001 approval / 1002
clarify / 1003 reply):

- `ConduitViewModel.notifyApproval` adds one broadcast action per approval choice (up to 3; label
  mapped by `approvalLabel`).
- `ConduitViewModel.notifyClarify` adds up to 3 choice actions for the first question plus a
  `RemoteInput` "Reply" action (`NotificationActionReceiver.KEY_CLARIFY_REPLY`) for free text.
- `ConduitViewModel.notifyReply` keeps the existing open-chat `RemoteInput` Reply action and adds
  up to 2 more `RemoteInput` actions for recent chats from `state.sessions`, each carrying
  `ReplyReceiver.EXTRA_SESSION_ID`.
- `NotificationActionReceiver` (explicit broadcast, `exported=false` in the manifest): tapping an
  approval/clarify action first answers the live server→client JSON-RPC request through
  `ConduitViewModel.answerApprovalFromNotification` / `answerClarifyFromNotification`
  (`HermesRpc.respond` now returns whether the frame was sent). If the WS/process is gone,
  approvals fall back to `POST /api/plugins/conduit_push/waiting/approval` with
  `{session_id, choice: "once"|"deny", command_sha: sha256(command)}` using the stored
  `ConnectionStore` creds (password login cookie or bearer); success is `status == "answered"`.
  Answered actions cancel 1001/1002 and toast "Answered"; failures toast the plugin message and
  leave the notification up. Clarify has no equivalent plugin route for a server request id, so a
  dead socket toasts "Not connected — open Conduit to answer".
- `ReplyReceiver` passes `EXTRA_SESSION_ID` to `ConduitViewModel.onQuickReply(text, sessionId)`: a
  session other than the open chat goes through `sendQuickReplyToSession` (`prompt.submit` to that
  session, `submission_id` on the authority, profile-scoped via `profiled` for bot chats); otherwise
  the old open-chat path runs. `MainActivity` forwards the session id through `ACTION_REPLY_TEXT`
  when the process was dead.
- Deferrals: only the first clarify question's choices (and its qid for free text) are offered
  from the shade — multi-question clarify still needs the in-app dialog. The approval plugin
  fallback only works for relay-pushed approvals recorded in `calls_store` (`pushed: true` +
  matching command sha); Direct Connection approvals whose socket died can't be answered. Clarify
  has no REST fallback. Android shows at most 3 notification actions, so >3 choices expose the
  first 3. Recent-chat labels are truncated titles and follow `session.list` order.

## In-app update (Settings → Check for updates)

- Source: the public download portal `https://download.gophernuttz.us` (no auth):
  `GET /api/files` → `{files:[{name,size_bytes,modified_timestamp,modified,size}],...}` and
  `GET /download/<filename>` serves the APK (Range supported). New builds are published on the
  host as `hermes-conduit-<version>-debug-<date>.apk` + `hermes-conduit-latest.apk` in
  `/var/www/downloads` → `https://download.gophernuttz.us/download/hermes-conduit-latest.apk`.
- `net/AppUpdater.kt`: OkHttp fetch of `/api/files` (picks `hermes-conduit-latest.apk` if present,
  else the newest `hermes-conduit-*.apk` by `modified_timestamp`) + streaming download to
  `cacheDir/updates/hermes-conduit-update.apk` with throttled progress callbacks.
- `ConduitViewModel`: compares the release `modified_timestamp` (ms) with the installed package's
  `lastUpdateTime` → `updateStatus` is "Update available (18.3 MB)" or "Up to date" (errors are
  shown in the status line, never crash). `maybeAutoCheckUpdates()` runs a silent check once per
  24 h on ViewModel init (`ConnectionStore.updateLastCheck`), setting `updateAvailable` which
  shows an "Update available" banner at the top of the Chats list (tap → Settings).
- `ui/ConduitApp.kt` Settings → About has an Updates section: status line, "Check for updates"
  button, and a "Download (18.3 MB)" button when an update is available with a
  `LinearProgressIndicator` + bytes/total line while downloading.
- Install: `REQUEST_INSTALL_PACKAGES` permission in the manifest. Download button checks
  `packageManager.canRequestPackageInstalls()` — if false it opens
  `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for this package and tells the user to allow
  "Install unknown apps" then tap Check again. When the APK is ready a `LaunchedEffect` on
  `updateInstallPath` launches `ACTION_VIEW` with the existing FileProvider URI
  (`${applicationId}.fileprovider`, `cache-path updates/` in `file_paths.xml`), type
  `application/vnd.android.package-archive`, `FLAG_GRANT_READ_URI_PERMISSION`.
- Test note: comparing against `lastUpdateTime` means a build installed *after* the portal file's
  mtime reports "Up to date" — publish a newer APK (newer mtime) to see "Update available".

## Home-screen widgets (Pulse / Inbox / Bots / Plan limits)

- `ConduitWidgetProviders.kt`: four `AppWidgetProvider`s (`PulseWidgetProvider`, `InboxWidgetProvider`,
  `BotsWidgetProvider`, `PlanLimitsWidgetProvider`) sharing `ConduitAsyncWidgetProvider` (paints from
  cache immediately, then refreshes in a `goAsync()` coroutine with a 12 s cap and repaints) and
  `WidgetRender` (RemoteViews layouts `widget_pulse/inbox/bots/plan.xml`, click PendingIntents). Manifest
  declares all four receivers (`exported=false`, `APPWIDGET_UPDATE` filter + `xml/widget_*_info.xml`
  with `updatePeriodMillis=1800000`) plus `WidgetActionReceiver` (`exported=false`).
- `WidgetCache.kt`: JSON cache in SharedPreferences `conduit_widgets` (no credentials): pulse top open
  card (heading/title/sentence/time + capability flags `canDone`/`canDismiss`), inbox unread count +
  up to 3 newest titles, bot faces (name/label/hex color, no bitmap avatars), plan providers/windows.
  `ConduitViewModel` writes it on `loadPulseFeed` Ok, `loadFeeds` Ok, and `loadBotRoster` Ok and repaints
  the matching widget; the cache is what the widgets show before/without a refresh.
- `WidgetUpdater.kt`: standalone short REST/RPC refreshes using `ConnectionStore` creds (password login
  cookie or bearer): Pulse `GET /pulse/feed` (plus `GET /pulse` enabled check; off → "Pulse is off");
  Inbox `GET /feeds` + `GET /feeds/reports?unread=true&unmuted=true&limit=3` (cap `feeds` missing →
  "Feeds aren't available on this host"); Bots short `HermesRpc` `profiles.list` (9 s cap, socket closed
  after) — the app cache is the primary path; Plan limits `GET /api/model/options?explicit_only=true`
  (provider `usage.windows`/pool accounts/`limit` account scope, windows whose reset passed dropped;
  empty → "No plan limits reported"). Failures keep the cached data. `HermesApi.loginPassword` and
  `mintTicket` gained optional `timeoutMs` so widget broadcasts can't hang on a dead host.
- `WidgetActionReceiver.kt`: widget buttons open their own REST session (same routes as the app):
  Pulse Done → `POST /pulse/done {card, done:true}`; Not now → `POST /pulse/dismiss {card,
  dismissed:true, until:"later_today"}` when `pulse_rest` is present; Inbox "All read" →
  `POST /feeds/reports/read-all`; the ↻ button re-fetches that widget. Each action refreshes the cache
  and repaints.
- Taps: Pulse root opens `MainActivity` with action `app.hermesconduit.OPEN_PULSE` →
  `ConduitViewModel.requestOpenPulse()` (opens now if connected, else waits for `connect()` and opens
  right after capabilities load — private `pendingOpenPulse`, no `ConduitUiState` field added); Inbox/
  Bots/Plan roots and bot faces open MainActivity.
- Deferrals (not in this slice): widget avatars use initials + colored circles (no per-bot image fetch/
  download); tapping a bot opens the app's main screen, not that bot's Bot Chat directly; Pulse widget
  shows only the top open card with Done / Not now (no Do it, no multi-card scrolling); Inbox has only
  "All read" + latest titles (no per-report open); Plan limits shows up to 2 providers × 2 windows and
  uses plain system progress bars, not Material You; refresh is the 30-minute `updatePeriodMillis`
  (+ manual ↻ + app-state writes), no WorkManager; widgets still read from SharedPreferences cache
  (plain, like `ConnectionStore`).

## Math (LaTeX) and Mermaid in chat Markdown

- `ui/Markdown.kt`: `parseMarkdownBlocks` splits a reply into `MdBlock.Prose` (still rendered by
  the original single-`Text` `renderMarkdown`), `MdBlock.InlineLine` (a line mixing prose chunks and
  `$…$` / `\(…\)` / `$$…$$` inline formulas), `MdBlock.MathBlock` (`$$…$$` or `\[…\]` on their own
  lines) and `MdBlock.Mermaid` (fenced ```mermaid). Unclosed math blocks / mermaid fences stay as
  prose so a streaming reply never renders half a diagram. Inline `$` follows the iOS/Pandoc rule
  (no space after open, no space before close, no letter/digit after close) so `$5 and $10` stays
  text; backtick code spans are not scanned.
- `MarkdownContent` composable replaces `Text(renderMarkdown(...))` in `MessageBubble`
  (`ui/ConduitApp.kt`). Prose-only messages take the exact old path (no WebView created).
- Assets (bundled offline, no CDN at runtime): `app/src/main/assets/katex/` (KaTeX 0.16.11
  `katex.min.js` + `katex.min.css` + 20 woff2 fonts, ~450 KB) and
  `app/src/main/assets/mermaid/mermaid.min.js` (11.4.1, 2.57 MB).
- Each formula/diagram renders in a small non-interactive `PassiveWebView` (touch events return
  false so Compose/LazyColumn scroll passes through; transparent background; `blockNetworkLoads =
  true`, JS enabled, file access to `file:///android_asset/` only; destroyed in `DisposableEffect`).
  A `SizeBridge` (`AndroidBridge.size(w,h)` / `AndroidBridge.fail(msg)`) reports CSS px dimensions
  (1 CSS px == 1 dp) which size the Compose `AndroidView`; heights are clamped 1..4000 dp and the
  JS reports only on render / fonts.ready (mermaid: ResizeObserver + delayed re-checks), no
  measure loop. Formula colour comes from `LocalContentColor`; display math sits in a `surface`
  rounded box; mermaid picks `dark`/`default` theme from content colour luminance. Wide formulas
  are CSS-scaled down to the available width.
- Fallbacks: KaTeX `throwOnError:false` renders bad TeX in red; if JS fails or no size arrives in
  6 s (math) / 8 s (mermaid), math falls back to monospace source and mermaid to the original
  plain highlighted code block. No `ConduitUiState` fields added (ctor still 236/255 JVM slots).
- Verified on the phone (moto g stylus, WebView 158): scratch session reply with inline `$E=mc^2$`
  + `\(a^2+b^2=c^2\)`, a `$$…$$` integral, and a ```mermaid flowchart rendered typeset; no FATAL
  in logcat. Screenshot: `~/.hermes/cache/scratch/math_mermaid.png`.
- Deferrals (not in this slice): tap-to-open-fullscreen / zoom / pan for diagrams and formulas
  (iOS opens a zoomable sheet); inline math uses a separate FlowRow line per source line, so a
  long paragraph containing inline math loses word-wrap continuity between prose chunks and
  bold/italic spans crossing a formula boundary don't carry across; no SVG-fence diagrams (only
  ```mermaid); no copy-as-source affordance beyond the bubble Copy menu (which still copies the
  raw message text); no caching between sessions/recomposition across list recycling (WebView is
  rebuilt when a bubble re-enters composition); KaTeX font scale ignores system font scale.

## Tablet / foldable two-pane + hardware-keyboard shortcuts (Android-native)

- `ui/ConduitApp.kt`: the router checks `LocalConfiguration.current.screenWidthDp >= 600`
  **after** all overflow screens (Settings, Pulse, Tasks, Rooms, Bots, etc. stay full-screen
  over the top) and before the chat/list stack. Wide → `TwoPaneMain(state, vm)`: a `Row` with a
  vertical divider, left pane weight 0.42f = the normal `SessionsScreen` (Chats top bar, Bots
  strip, search field, list, FAB), right pane weight 0.58f = `ChatScreen` when `state.current !=
  null`, else a centered "Pick a chat" placeholder. Selecting a row in wide mode calls the same
  `vm.openSession(row)`; the chat renders in the right pane and the list stays. No
  `ConduitUiState` fields were added (still 234/255 ctor slots, javap-checked); activity is
  recreated on configuration change (no `configChanges` in the manifest), so unfolding /
  resizing between narrow and wide recomposes the router. Phone (<600dp) keeps the exact old
  stack: `current != null -> ChatScreen else SessionsScreen`.
- `MainActivity.kt` (`dispatchKeyEvent`) + `ui/Shortcuts.kt` (`ShortcutBus` snapshot flags +
  `ShortcutsDialog`): hardware-keyboard shortcuts only claim Ctrl-modified keys and plain Esc,
  so normal typing in text fields passes through. **Ctrl+N** new chat (`vm.newSession()`),
  **Ctrl+K** focus the chats search field (on phones leaves the open chat first; sets
  `ShortcutBus.searchFocusPending`, consumed by `SessionsScreen` via `FocusRequester` +
  software keyboard show), **Ctrl+F** open + focus the in-chat search field
  (`ShortcutBus.chatSearchPending` consumed by `ChatScreen`), **Ctrl+W / Ctrl+B / Esc** back
  out one level (closes the open chat or whichever overflow screen is showing, back to the
  chats list; overflow close fns are enumerated in `handleCloseOrBack`), **Ctrl+R** refresh the
  chats list (`vm.loadSessions()`). Settings → About has a "Keyboard shortcuts" button that
  opens `ShortcutsDialog`.
- Verified on the phone (serial `adb-ZY22KD79MR-mzHGZ2._adb-tls-connect._tcp`): build green,
  `install -r`, launch, no FATAL. Phone screenshot `~/.hermes/cache/scratch/two_pane_phone.png`
  (single-pane chat). Simulated tablet with `wm size 1600x1000` + `wm density 240`:
  `~/.hermes/cache/scratch/two_pane_wide.png` (list left, chat right),
  `two_pane_empty.png` (after `input keycombination KEYCODE_CTRL_LEFT KEYCODE_W` → "Pick a
  chat"), `two_pane_open.png` (row tap reopens chat in right pane), Ctrl+K showed the IME
  (`mInputShown=true`). Reset with `wm size reset; wm density reset` (back to 1080x2400 @400).
- Deferred (not in this slice): Material3 `adaptive`/`WindowSizeClass` dependency — width
  threshold is a plain `LocalConfiguration.screenWidthDp >= 600` check (no hinge/half-open
  folding-feature awareness, no three-pane tabletop); in wide mode both panes keep their own
  `Scaffold`/top bar (so "Chats" and the chat title bars sit side by side, and the list FAB
  floats in the left pane) rather than a single merged `NavigationSuite`/drawer; the chat
  composer/actions are not recollected per-pane state beyond what the composables already keep
  locally; Ctrl+Enter / Ctrl+Shift+Enter send semantics and Ctrl+1..9 chat jumping are not
  implemented (Enter/Send in the composer still goes through the IME action); shortcut handling
  is Activity-level `dispatchKeyEvent`, so it does not apply inside other windows (dialogs
  handle their own keys) and does not rebind; no swipe/nav-rail redesign for phones in
  landscape; no per-shortcut remapping or discoverability hints outside Settings.

## Image mosaic + swipeable viewer + save/share (Android)

- `ui/ConduitApp.kt` `MessageBubble`: parses **all** `[Image attached at: <path>]` markers
  (`Regex.findAll`, not just the first) and loads each via the existing `loadImage`
  (`/api/fs/read-data-url`). One image keeps the old full-width `heightIn(max = 260.dp)` flow.
  Two or more render as `ImageMosaic`, a port of iOS `PictureGrid`: 1 = full width 4:3,
  2 = side-by-side 3:5, 3 = one wide over two (4:3), 4 = 2x2 square, >4 = 2x2 with a `+N` badge
  on the fourth tile (`N = total - 3`); max 300.dp wide, 2.dp gaps, 14.dp outer clip, tiles
  `ContentScale.Crop` with a spinner placeholder until loaded. The markers are stripped from
  the displayed message text once images render. Tapping a tile opens the viewer at that
  image's index (filtered to images already loaded in `imgData`).
- `ImageViewerDialog` (same file): `ImageViewerDialog(dataUrls: List<String>, startIndex, onClose)`
  backs the mosaic; the old `ImageViewerDialog(dataUrl, onClose)` overload delegates to it with
  one item so `mediaDataUrl` (root overlay) and existing single-image callers are unchanged.
  Black full-screen dialog with `HorizontalPager` across the message's images, page indicator
  `n / N` + bottom dots, close / download / share top bar. `ZoomableImage` = pinch zoom
  (1x–5x) + one-finger pan only while zoomed (custom `awaitEachGesture` so an unzoomed
  horizontal swipe goes to the pager, `userScrollEnabled = !zoomed`) and double-tap
  zoom 2.5x / reset, all via `graphicsLayer` scale/translation.
- Save: download button (spinner while saving, toast on result) decodes the data URL to a
  bitmap and writes PNG. API 29+ inserts into `MediaStore.Images` (`Pictures/Conduit/`,
  `IS_PENDING` then cleared), no permission needed; API <29 writes to app-specific
  `getExternalFilesDir(Pictures)/Conduit/` (no storage permission). Share: writes
  `cacheDir/shared_images/conduit_<ts>.png`, FileProvider URI with authority
  `${applicationId}.fileprovider`, `ACTION_SEND` `image/png` chooser; `res/xml/file_paths.xml`
  gained a `cache-path shared_images/` entry.
- No `ConduitUiState` fields added (viewer target + mosaic state live in Compose `remember`);
  `ConduitUiState` still 237/255 JVM ctor slots (check-jvm-ctor-slots: synthetic 237, declared
  228). Build green; installed on `adb-ZY22KD79MR-mzHGZ2._adb-tls-connect._tcp`, launched, no
  FATAL. Verified on the phone with a scratch chat + 3 attached PNGs (`img1/2/3` in
  `/sdcard/Pictures/ConduitTest` pushed and media-scanned, attached via the paperclip → Photo
  picker): 3-tile mosaic rendered wide-over-two in the transcript with marker text stripped,
  tapping the green tile opened the viewer at `2 / 3`, swipe to `3 / 3` blue, double-tap
  zoomed 2.5x and second double-tap reset, save showed "Saved to Pictures/Conduit" and created
  `/sdcard/Pictures/Conduit/conduit_*.png` + MediaStore row, share opened the Android chooser
  with `cache/shared_images/conduit_*.png` written. Screenshots in
  `~/.hermes/cache/scratch/{t2..t8}.png`.
- Deferred (not in this slice): the iOS full-screen thumbnail grid overlay (the `+N` tile opens
  the viewer at the fourth image, not a grid); pinch-zoom multi-touch gesture was not
  exercised over adb (double-tap zoom, swipe paging and 1x pager handoff were); API <29 save
  branch is untested on the API 34+ handset; photos still attach one at a time (GetContent
  single-select, no multi-select picker); `[screenshot]` placeholder lines the server adds are
  untouched; shared image cache files are not pruned; no swipe-down-to-dismiss or chrome
  auto-hide in the viewer.

## Share-to-Conduit + paste clipboard image as attachment (Android)

- `AndroidManifest.xml`: kept the existing `ACTION_SEND text/plain` filter; added `ACTION_SEND`
  with `image/*`, `application/pdf`, `*/*` (generic files) and `ACTION_SEND_MULTIPLE` with
  `image/*` on `MainActivity`.
- `MediaIntake.kt` (new, package `app.hermesconduit`): `readBytes(ctx, uri, maxBytes = 16 MB)`
  streams a `content://` URI on `Dispatchers.IO` with a 16 MB cap
  (`AttachmentTooLargeException`), `mimeOf` prefers `contentResolver.getType`, `displayName`
  queries `OpenableColumns.DISPLAY_NAME` and appends an image extension when missing. Used by
  both the share intent intake and the clipboard paste.
- `MainActivity.kt`: `handleShareIntent` handles `ACTION_SEND` / `ACTION_SEND_MULTIPLE`
  streams on cold start (`savedInstanceState == null` guard so rotation doesn't re-share) and
  `onNewIntent`. Reads `IntentCompat.getParcelableExtra/getParcelableArrayListExtra(EXTRA_STREAM)`,
  resolves mime/name, enforces the size cap, and calls `vm.shareAttachments`; failures are
  toasted (`Couldn't attach <name>: permission denied / File is too large (max 16 MB) / …`).
  A non-blank `EXTRA_TEXT` caption still goes to `vm.onShareText`; shares with no stream fall
  back to the old text-to-composer path.
- `ConduitViewModel.kt`: added top-level `ShareAttachmentInput(name, mime, bytes)` + a private
  `pendingShareAttachments` list (no `ConduitUiState` fields — still 237/255 JVM ctor slots,
  declared 228). `shareAttachments` clears any chips staged in the previous chat, then opens a
  fresh chat (`newSession()` when connected; otherwise `pendingNewChat = true` + ensure
  `connect()`, and `loadSessions()` now honours `pendingNewChat` even when a chat is already
  open). Attachments are drained from `openSession` only after `session.resume` succeeds
  (`image.attach_bytes` needs a resumed session): `image/*` via `attachImage`, everything else
  via `attachFile` (`file.attach` data URL → `@file:` ref).
- `ui/ConduitApp.kt`: paste-clipboard-image. Android `ClipboardManager` is used because Compose's
  `LocalClipboardManager` only reads text; `clipboardImageUri` inspects `primaryClip` items for
  a URI with `image/*` mime (or image file extension). A `DisposableEffect` registers
  `OnPrimaryClipChangedListener` and an `ON_RESUME` lifecycle observer (Android 10+ doesn't
  notify background apps of clipboard changes). When an image URI is present, a
  `ContentPaste` icon button appears next to the paperclip and the attach menu gains
  "Paste image from clipboard"; tapping reads via `MediaIntake.readBytes` (16 MB cap) →
  `vm.attachImage`, with toasts for `SecurityException`/oversize/empty/unreadable.
- Verified on the phone (`adb-ZY22KD79MR-mzHGZ2._adb-tls-connect._tcp`): build green, `install -r`,
  no FATAL in logcat/crash buffer. `cmd package query-activities` shows `app.hermesconduit.MainActivity`
  for `ACTION_SEND image/png`, `ACTION_SEND application/pdf`, and `ACTION_SEND_MULTIPLE image/png`.
  Cold-start `ACTION_SEND image/png` from a FileProvider URI opened a new chat and staged a
  gateway-uploaded chip; cold-start PDF staged `test-2.pdf`; warm image share opened a fresh
  chat with only the new chip (old chip cleared). Real Chrome share sheet → Hermes Conduit
  (`image/png` + URL caption) opened a new chat with the uploaded image chip and the URL in the
  composer draft. Copied an image in Chrome ("Copy image"), returned to Conduit → clipboard
  paste icon appeared, tap staged an image chip (`upload_…png`). Screenshot
  `~/.hermes/cache/scratch/share_to_conduit.png`; other captures `share_cold2.png`,
  `share_cold3.png`, `share_pdf_cold.png`, `paste_offer3.png`, `paste_result.png`,
  `share_sheet_result.png`.
- Deferred (not in this slice): the system text-field long-press Paste action is not
  intercepted when the clipboard holds only an image (Compose `OutlinedTextField` has no paste
  hook) — the dedicated paste button/menu item is the affordance; bitmap-only clips without a
  URI are not handled; the attachment chip row still does not wrap (pre-existing — >2 chips
  can run off-screen); shared files are staged only, not auto-sent (user taps Send), and no
  upload progress indicator; `ACTION_SEND_MULTIPLE` is filtered only for `image/*` (not PDFs or
  mixed generic), and multi-URI was not exercised over adb; shared content from `file://` URIs
  still needs storage permission (real shares use `content://` grants); PDFs are staged as
  `@file:` references only (no inline PDF preview/render); a share received with no saved
  credentials waits in `pendingNewChat` until the user connects manually.

## Waydroid testing notes

- The guest needs a default route in the `eth0` table + DNS when its connectivity service has no
  network: `ip route add 192.168.240.0/24 dev eth0 table eth0; ip route add default via 192.168.240.1 dev eth0 table eth0; setprop net.dns1 192.168.240.1`.
- Its floating taskbar overlaps the composer (container overlay, same as candledesk) — on a real
  phone the composer sits above the nav bar.
- `sudo waydroid shell -- sh -c 'screencap -p /sdcard/s.png; base64 /sdcard/s.png' | base64 -d > out.png`
  is the reliable screenshot path; `uiautomator dump` returns nothing there.
- Phone (wireless debugging, port changes): `adb connect 192.168.10.159:<port>` (found via
  `adb mdns services` / nmap on 30000-45000); wireless debugging dies on reboot.
- `waydroid app install` returns before the package replace settles: force-stop, install, wait ~12 s
  before launching or `installPackageLI` kills the process you just started.

## Feeds admin (Extra #10, Android)

- **Transport (`net/ConduitExtras.kt`)**: added `rotateFeed(feedId, keepOld)` (`POST /feeds/{id}/rotate`,
  body `{"keep_old": bool}` → parses `feed`), `feedListener()` (`GET /feeds/listener`, flat object),
  `saveFeedListener(enabled?, port?, bind?)` (`PUT /feeds/listener`, body has only the provided
  fields, answer nests `listener`), and added `q` to `feedReports(...)` (only info/warning/critical
  severity and non-blank trimmed `q` are sent). All gated on `has("feeds")`; refusals go through
  `feedMutate` so 400/403/404/410/503 `detail` strings surface verbatim. `HermesApi.get/put/post`
  already existed; no transport changes.
- **ViewModel (`ConduitViewModel.kt`)**: `saveFeedListener(enabled, port, bind, onDone(String?))`
  updates `feedListener` from the PUT answer and refreshes; `rotateFeed(feedId, keepOld,
  onDone(Feed?, String?))` replaces the feed row and hands the rotated feed (new token) to the
  caller once without storing/logging the token; `updateFeedResult(feedId, patch, onDone(String?))`
  (existing `updateFeed` delegates to it) surfaces PATCH refusals inside the settings dialog.
  Report filters (`severity`, `q`) are **not** in `ConduitUiState` (ctor slots capped): Compose
  `remember` holds the field/chip values, `vm.setFeedReportsFilters(severity, q)` mirrors them in
  private fields for paging/refresh/toggle, and `openInbox`/`openFeedReports`/`closeFeedReports`
  reset them. Stale page responses are dropped if feed/unread/severity/q changed mid-flight.
  `ConduitUiState` still has the same JVM ctor slots (measured 227 declared args / 236 with the
  default-mask synthetic ctor = unchanged 237/255 slot count).
- **UI (`ui/Inbox.kt`)**: Feeds page always renders a **Feed listener card** (status line +
  `enabled/port/bind/host/state`) with **Configure** → `ListenerDialog` (Switch enable, port field,
  bind auto/local/network, Save; shows PUT error detail verbatim; a 403/"owner only" error locks
  the controls for the Inbox session while status stays viewable). Empty feed list also keeps the
  All unread row so the reports page/filters are reachable. Per-feed menu gained **Settings…**
  (`FeedSettingsDialog`: PATCH name, folder/group, pinned, muted, push, keep_days, keep_reports —
  only changed fields sent; local validation uses the server's wording) and **Rotate token…**
  (`RotateConfirmDialog` with keep-old-24h switch → `RotatedTokenDialog` showing the new token
  once in monospace with a Copy button via `LocalClipboardManager`, cleared on dismiss, never
  logged/stored in UI state). Reports page has severity chips (Any/Info/Warning/Critical), a `q`
  search field + Search button, and the unread-only toggle; all three are passed as query params
  and respected by Load more. Report rows/detail unchanged.
- **Verified on `adb-ZY22KD79MR-mzHGZ2._adb-tls-connect._tcp`**: build green, install -r, launch,
  no FATAL in logcat. Inbox opened against the live host (0 feeds, read-only): listener card showed
  `off · state: off`, `enabled: false · port: 8650 · bind: auto · host: 0.0.0.0`; Configure dialog
  showed the live status + enabled/port/bind controls (not saved — host state untouched); reports
  page rendered Any/Info/Warning/Critical chips, `Search reports (q)`, Search, `☑ Unread only`,
  `No unread reports.`; tapping Critical selected `● Critical` and showed `No matching reports.`.
  Screenshots: `~/.hermes/cache/scratch/inbox_admin.png` (Inbox listener card),
  `~/.hermes/cache/scratch/inbox_filters.png` (reports filters).
- Deferrals (not in this slice): listener Save/rotate/token-copy and feed settings PATCH were not
  exercised against the live host (read-only verification; host has 0 feeds and rotates would
  change tokens); no dedicated "owner" probe — non-owner handling relies on the PUT 403 detail
  locking the dialog; feed sender address / curl test command and token reveal in settings are not
  shown (settings sheet has the seven editable contract fields only); no confirm for Mark all read
  or unreported `keep_reports`/`keep_days` sliders (plain numeric fields); report search is applied
  on the Search button only (no live debounce per keystroke); severity filter is single-select, no
  multi-select; no pull-to-refresh gesture (Refresh icon + 60 s poll remain); `inbox.list` stays
  unported (`-32601` on this host); no offline caching beyond the existing inbox widget.

## Security hygiene (Extra #15, Android)

- **Encrypted storage (`data/ConnectionStore.kt`)**: added `androidx.security:security-crypto:1.1.0-alpha06`.
  `password` and `token` now read/write an `EncryptedSharedPreferences` file `conduit_secure`
  (`MasterKey` `AES256_GCM`, pref keys `AES256_SIV`, values `AES256_GCM`); every other setting
  (`base_url`, `username`, theme, pins, `app_lock_enabled`, …) stays in plain `conduit` prefs. The
  getters/setters and property names are unchanged so all callers (ViewModel, widgets, receivers)
  keep working. Legacy migration runs on construction (once per process, synchronized): legacy
  plaintext values are committed into the secure prefs first, then removed from `conduit` (plain
  prefs only cleared after `commit()` succeeds). The secure prefs instance is cached process-wide
  (synchronized) so widget/receiver instances don't race on Keystore creation. If the Keystore or
  EncryptedSharedPreferences fails (e.g. corrupted keyset), secrets fall back to an in-process
  `ConcurrentHashMap` plus the legacy plain prefs so the app still starts and login works; on the
  next launch with a healthy Keystore the plaintext is migrated then.
- **App lock (`AppLock.kt` + `MainActivity.kt` + `ui/ConduitApp.kt`)**: `ConnectionStore.appLockEnabled`
  (pref `app_lock_enabled`, default off) is toggled in **Settings → Security**. `AppLock` holds a
  process-wide `MutableStateFlow<Boolean> locked` (no new `ConduitUiState` fields — JVM ctor still
  ≤255) and the foreground timer: `MainActivity.onStop` records `elapsedRealtime`, `onStart` locks
  on cold start or when away >5 s (`RELOCK_AFTER_MS`), so quick app switches don't re-prompt.
  `MainActivity` now extends `FragmentActivity` (required by `androidx.biometric.BiometricPrompt`,
  dependency `androidx.biometric:biometric:1.1.0` + explicit `androidx.fragment:fragment:1.8.4`);
  the prompt allows `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` (no negative button when device credential
  is allowed) and unlocks the `AppLock` flow on success. `ConduitApp(vm, onRequestUnlock)` renders a
  full-screen **Locked** screen instead of all screens/dialogs while locked (auto-prompts via
  `LaunchedEffect`, plus an Unlock button). If `BiometricManager.canAuthenticate` fails (no
  biometrics/screen lock enrolled) the lock screen explains that and offers **Turn off app lock**
  (clears the pref + unlocks) and a Try unlocking button. Manifest adds `USE_BIOMETRIC` and
  `USE_FINGERPRINT`.
- **Verified on waydroid** (phone serial `adb-ZY22KD79MR-mzHGZ2…` was off the network/wireless adb
  refused during this slice; waydroid at `192.168.240.112:5555`, app data already present): build
  green; existing plaintext `conduit.xml` had `password` = plain string; after install -r + launch
  `conduit.xml` had only `base_url`/`username`/`update_last_check` (no password) and
  `conduit_secure.xml` existed with AES/SIV base64 keyset + encrypted value; app launched with no
  FATAL and auto-connected using the migrated password (chats/Bots rendered). Forcing
  `app_lock_enabled=true` showed the **Locked** screen with chat content hidden and the no-auth
  message; tapping **Turn off app lock** cleared the pref and returned to the app. `ConduitUiState`
  JVM constructor params verified 208 (≤255) after build.
- **Deferrals (not in this slice)**: biometric/device-credential *success* path was not exercised on
  device (waydroid has no enrolled lock/biometric; `BiometricPrompt` success callback compiles and
  the no-auth fallback path was tested); phone install/verification deferred (device unreachable);
  widgets, `NotificationActionReceiver`/`ReplyReceiver` and foreground service still read creds
  without an app-lock gate (UI-only lock); recents thumbnail is not masked; no key-rotation/keyset
  invalidation recovery beyond the in-memory + legacy fallback (if the Keystore key is invalidated,
  stored secrets may need re-entry); `androidx.security:security-crypto` is deprecated upstream
  (future migration to DataStore or direct Keystore AES recommended); no lock-now button and no
  immediate lock on `onStop` (5 s grace per spec).

## Android-native polish (tile, shortcuts, boot watchdog, dynamic colour, conduit:// links)

- **Quick Settings tile** (`ConduitTileService.kt`, manifest `BIND_QUICK_SETTINGS_TILE` +
  `QS_TILE`): single "Talk to Hermes" tile; tap calls `unlockAndRun { startActivityAndCollapse }`
  (`PendingIntent` on API 34+, deprecated Intent form below) to open MainActivity with
  `app.hermesconduit.OPEN_LOCAL_LIVE` → `vm.requestOpenLocalLive()`. Tile icon `ic_tile_conduit.xml`.
- **App shortcuts** (`res/xml/shortcuts.xml`): New chat, Ask Hermes, Talk (`OPEN_LOCAL_LIVE`),
  Pulse (`OPEN_PULSE`), Bots (`OPEN_BOTS`), Inbox (`OPEN_INBOX`). MainActivity handles the three new
  action constants; VM `requestOpenLocalLive/Bots/Inbox` open immediately when connected or queue
  a pending flag consumed after `connect()` loads conduit_push capabilities (same pattern as
  `pendingOpenPulse`).
- **Boot auto-reconnect + watchdog**: `RECEIVE_BOOT_COMPLETED`; `BootReceiver` on `BOOT_COMPLETED`
  and `MY_PACKAGE_REPLACED` re-arms the WorkManager periodic worker (15 min,
  `ExistingPeriodicWorkPolicy.KEEP`, unique name `conduit_service_watchdog`, dependency
  `androidx.work:work-runtime-ktx:2.9.1`) and, if `ConnectionStore.hasCredentials()` and
  `reconnectOnBoot` (default on, Settings → Background) are true, starts
  `HermesConnectionService` (tracks `isRunning` for the worker). Both starts are wrapped: Android
  12+ background FGS restrictions can refuse them, in which case the service restarts on next
  foreground launch. Note the service keeps the process alive; the gateway WebSocket itself is
  dialled when `ConduitViewModel` starts (full headless WS ownership in the service is deferred).
- **Dynamic colour** (Material You): `ConnectionStore.dynamicColor` (default off) + process-wide
  `ui/Appearance.dynamicColor` (kept out of `ConduitUiState`); Settings → Appearance toggle
  enabled only on API 31+, switching `ConduitApp` between `dynamicLight/DarkColorScheme(context)`
  and the existing `lightColorScheme()/darkColorScheme()`. `ConduitUiState` ctor unchanged at
  208 params / 216 descriptor slots (≤255).
- **`conduit://` deep links** (manifest VIEW/DEFAULT/BROWSABLE filter): `conduit://new?text=…`
  (also `?message=`) → new chat with composer pre-filled via `requestNewChatWithText`;
  `conduit://chat/<sessionId>` → `requestOpenSession` (resume when connected, else pending until
  `loadSessions`); `conduit://pulse`, `conduit://talk` (also `local-live`/`locallive`),
  `conduit://bots`, `conduit://inbox`. Handled in MainActivity `onCreate`/`onNewIntent` via
  `handleConduitLink`.
- **Deferrals**: no "Ask about clipboard" shortcut (clipboard has no safe background read);
  no dynamic/ShortcutInfoCompat shortcuts; no Android Auto/Assistant voice slice; verified via
  build + `aapt2 dump xmltree/badging` only (phone off adb); no device runtime test of tile,
  boot receiver, WorkManager worker or dynamic colour toggle.

## Waiting screen + notification settings + speech-server panel + plugin self-update

- **Waiting screen** (`ui/ExtrasPanels.kt:WaitingScreen`; overflow menu entry **Waiting** gated on
  `waiting-list`; state in nested `ExtrasPanelsUi`, `GET /waiting` via
  `ConduitExtras.waitingListing`). Renders `waiting[]` rows (kind badge, title, summary, age,
  questions/work/room/reason meta), the bot's open `questions[]` (`WaitingAskedQuestion`), and the
  `replies[]` feed; clean empty state ("Nothing is waiting for you."). Polls every 15 s while
  visible/foreground; Refresh icon; re-reads after every action.
  - Approval rows: **Open chat** + **Deny** when `approval-push-answers` is present
    (`POST /waiting/approval {session_id, choice:"deny", command_sha:""}`; plugin status/message
    shown verbatim, non-`answered` status becomes an error banner). **Approve is deliberately not
    offered from the list**: the list never carries the command_sha `POST /waiting/approval` needs,
    and the plugin only answers a *pushed* approval; approve stays on the chat card / notification
    (iOS parity: the Needs you list only opens chats).
  - Question rows with a kept `decision` card: **Answer** dialog posts one question at a time to
    `POST /waiting/answer {request_id, question_id, answer}` (choices as buttons; multi-select
    checkboxes; free-text field; single-question cards use qid `q0`).
  - Asked `questions[]`: approve / decline / answer (choices + free words) / dismiss via
    `POST /workstreams/{question-id}/{action}` (`botWorkAction`, `bot-workstreams` cap).
  - Rows with `session_ids` open that chat (`openWaitingChat` → `openSession`, synthetic row when
    it isn't in the list); room waits open their chat, not the room panel.
- **Settings → Notifications** (`ui/ExtrasPanels.kt:NotificationSettingsSection`, gated per cap):
  - `reply-sources`: four switches (conduit / desktop / messaging / terminal) from
    `GET/PUT /notifications/reply-sources {source, notify}` with iOS-matching labels; busy/error
    states; refusal detail verbatim in `replySourcesError`.
  - `cron-notifications`: `GET /cron/notifications` → muted job ids (Switch off, toggling on sends
    `PUT {job_id, notify:true}`), acting job ids (Switch on, toggling off sends
    `PUT {job_id, act:false}`), `shows_reports` note when Hermes can't deliver to a Bot Chat.
  - `quiet-turns`: read-only; explains the host record, and for the open chat a **Check last reply**
    button calls `GET /notifications/quiet-turns?session_id=…` and shows kept/quiet/age/place or
    "no decision kept".
  - `chat-on-screen` / `computer-in-use`: informational row only. Both are *client-reported hold*
    routes, not settings; `ConduitExtras.reportOnScreen` / `reportComputerInUse` are wired for
    completeness but no Android UI calls them because chat_on_screen.py's `DEVICES` list has no
    Android kind (`iphone/ipad/mac/windows/linux/vision/watch`), so an Android report would be
    rejected (`device must be one of …`).
- **Settings → Speech server** (`SpeechServerSettingsSection`, `speech-server` cap): loads
  `GET /speech-server/status` + `GET /speech-server/presets` on Settings open and after a test;
  shows configured/available/url/has_key/drive_turns/own_model/model/voice/transcription_model/
  reason; **Test server** POSTs `/speech-server/test` and renders connected, `latency_ms`,
  first `event`, abilities (model/voice/answers_alone) or the verbatim `reason`/error detail;
  presets listed with url/url_hint/model/voice/transcription/needs_key/drive_turns/docs_url.
- **Settings → About** (`PluginAboutSection`, `self-update` cap): shows the conduit plugin version
  from capabilities (`ConduitExtras.version`, plus loaded version/restart-needed/managed flags now
  parsed) and the `/self/update` job (`GET /self/update` on Settings open); **Update plugin**
  confirms then `POST /self/update`, rendering the job's step/failed_step/code/detail/version
  verbatim and polling every 4 s while the job step is running (`downloading`,
  `restarting_gateway`, `waiting_for_chats`, `restarting_dashboard`). No Restart button: the
  update restarts the gateway/dashboard itself (and `POST /self/restart` refuses with 409 while
  turns run); UI note says so.
- **Models/net**: new `model/ExtrasPanels.kt` (waiting, reply-sources, cron notifications,
  quiet-turn, speech status/presets/test, self-update job/status parsers);
  `net/ConduitExtras.kt` gained `extrasOp(cap)` refusal-detail helper, `loadedVersion` /
  `restartNeeded` / `managed`, and the routes above.
- **State**: added nested `ExtrasPanelsUi` (`extrasPanels` field) — one extra ConduitUiState param;
  `javap` measured 209 params / 209 slots (≤255). Jobs `waitingPollJob` / `selfUpdatePollJob`
  cancelled on close/disconnect; `disconnect()` resets `extrasPanels`.
- **Verified on `adb-ZY22KD79MR-mzHGZ2._adb-tls-connect._tcp`**: build green, install -r, launch,
  no FATAL in logcat. Waiting screen opened against the live host (read-only): showed
  `Recent replies (1)` with `Port Conduit iOS app to Android · 6m ago · Open chat` (no pending
  waits). Settings loaded live notification + speech data: reply sources heading, scheduled jobs
  "All scheduled jobs notify…", Quiet turns (no chat open note), Reply holds note, Speech server
  `Configured: yes · Available: yes · URL: ws://192.168.9.104:8765/v1/realtime · Key: none ·
  Drive turns: on · Own model: off` + Test/Refresh + 3 presets; About showed
  `Conduit plugin: 0.290.2` + Update plugin + no-restart note. Composite screenshot:
  `~/.hermes/cache/scratch/waiting_notif.png` (panels: Waiting, Settings top, notifications+speech,
  About).
- **Deferrals**: no action button was exercised against the live host (read-only: no deny/answer
  POST, no speech test, no self-update POST, no restart); Approve from the list is not possible
  without a command_sha (chat card / notification only); workstream waits open their chat rather
  than a Work panel card, and room waits don't jump to the room panel; cron notification switches
  only show currently-muted/acting job ids (no per-job list of unmuted jobs from this route);
  quiet-turns is read-only by API design; chat-on-screen/computer-in-use have no Android device
  kind, so the phone doesn't report holds; self-update job fields beyond step/detail/failed_step/
  code/version/from_version (gateway_stage, running_chats, gateway_restart_at) aren't rendered;
  no `POST /self/gateway-work/restart-now` or `/self/restart` UI; no managed-host "update with
  host" explanatory branch beyond the "managed by the host" version suffix; Waiting screen reply
  feed is display-only (no `after` cursor notification sweep).

## Voice history (Extra #A4, Android)

- **Entry**: `ui/ConduitApp.kt:VoiceScreen` — a "Voice history" card (Open Voice history button) and
  top-bar **History** action, both gated on the `voice-sessions` capability. Router:
  `state.voice.history.show -> VoiceHistoryScreen` before `state.voice.show`; `MainActivity`
  close/back handles history (detail → list → Voice).
- **Models** (`model/VoiceHistory.kt`): `VoiceSessionTag` (kind `call|classic|job`, engine, archived,
  parent_id/parent_title), `VoiceChatCallRef` (call_id, chat_id, engine, started_at, ended_at),
  `parseVoiceTags` (`GET /voice/tags` `tags{}` + `chat_calls[]`), `VoiceSummary`/`parseVoiceSummary`
  (`GET /voice/summary`), `VoiceSessionMeta`/`parseVoiceSessionMetas` (Hermes
  `GET /api/sessions?archived=include&order=recent&limit=100`), `mergeVoiceHistory` (joins host tags
  with session rows → `VoiceHistoryRow`), `VoiceTranscriptLine` + `parseVoiceTranscriptRows` /
  `parseVoiceTranscript` (history-page / `/messages` rows).
- **Net** (`net/ConduitExtras.kt`): `voiceTags()` (cap `voice-tags`), `voiceSummary(sessionId)`
  (cap `voice-summary`), `voiceArchive(sessionId)` (`POST /voice/archive`, cap `voice-sessions`).
  Session metadata, transcript fallback and delete use Hermes REST directly (`GET /api/sessions`,
  `GET /api/sessions/{id}/messages`, `DELETE /api/sessions/{id}`).
- **State** (`ConduitViewModel.kt`): nested `VoiceHistoryUi` under `VoiceUi.history` (tab, kind
  filter, rows, chatCalls, detailRow/detailLines/summary/detailLoading, busyId, confirmDelete).
  `ConduitUiState` gained no params; `javap` still measures primary ctor 209 params (218 JVM slots
  incl. default masks, ≤255). Routers: `openVoiceHistory`, `closeVoiceHistory`,
  `openVoiceHistoryDetail`, `closeVoiceHistoryDetail`, `setVoiceHistoryTab/Filter`,
  `loadVoiceHistory(silent)`, `askDeleteVoiceHistory`/`cancelDeleteVoiceHistory`/
  `deleteVoiceHistoryRow`, `archiveVoiceHistoryRow`, `openVoiceHistorySession`,
  `openVoiceHistoryChat`.
- **UI** (`ui/VoiceHistory.kt:VoiceHistoryScreen`):
  - List: **Sessions** / **Chat calls** chips (Chat calls shown when `voice-chat-calls` cap and the
    host lists any), kind filter chips All/Calls/Classic/Jobs with counts; rows show kind badge,
    engine, title, date (`last_active`), message count, preview, Archived flag, parent title
    ("from …"); clean empty state ("No voice history yet" with copy) and filtered-empty state.
    Chat-call rows show chat title, engine, started date + duration and open the chat
    (`openSession`).
  - Detail: header (kind/engine/archived/date/message count/parent), actions **Open as chat**,
    **Archive** (only `kind == "classic"` and not archived → `POST /voice/archive`), **Delete**
    (confirm dialog → `DELETE /api/sessions/{id}`, removes row and reloads); **Summary** card at
    the top from `GET /voice/summary?session_id=` (loading / text + covers / "No summary saved
    for this call yet."); **Transcript** from `POST /sessions/history-page` (`order=oldest`,
    limit 500, cap `history-page`) with `GET /api/sessions/{id}/messages` fallback; You/Hermes
    bubbles with timestamps; refresh re-reads list or detail.
- **Verified on `adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`**: build green, install -r,
  launch, no FATAL in logcat. Host has no voice history (`conduit.voice.chat_call_index` is `[]`),
  so the live check showed the clean empty state on the Voice history screen: "No voice history
  yet / Saved live calls and Classic voice chats from your Hermes host show up here, with their
  transcripts." Entry via open chat → Voice mic → "Open Voice history"; screenshot
  `~/.hermes/cache/scratch/voice_history.png`.
- **Deferrals**: host has no voice history, so populated list/detail, filter chips, chat-calls tab,
  summary card text, transcript bubbles, archive and delete were not exercised live (read-only
  host; no test data written). The plugin has no voice-history list route: the list is built from
  `GET /voice/tags` joined with Hermes' `GET /api/sessions?archived=include&limit=100`, so tagged
  rows older than that 100-row page don't appear (a tag whose session is gone/deleted is skipped
  too); chat-call transcripts aren't shown in-app (chat-calls list opens the chat; the per-chat
  `GET /voice/chat-calls?chat_id=&call_id=` turns route isn't used); no tag editing UI
  (`POST /voice/tags` only accepts kind classic|job for marking a chat, no free-form labels) and
  no summary writing (`POST /voice/summary` needs client-side text+covers; no summarizer on
  Android); no unarchive/restore of archived live calls (only classic archive via
  `/voice/archive`); no chat-call detail screen or pagination; no polling on the history screen
  (manual Refresh).

## Host utilities (Extra #B "HOST UTILITIES"): memory/personality, prefs sync, media models, event routes, sign-in extras

Pragmatic slice over the conduit_push host-utility routes; all reads are capability-gated on the
plugin's probed caps and every new state field lives in the existing nested `ExtrasPanelsUi`
(`ConduitUiState` ctor unchanged: javap measured 210 params / 210 slots primary, 218 synthetic
incl. default masks — ≤255).

- **Models (`model/HostUtils.kt`, new)**: defensive parsers/types — `MemoryContext`,
  `MemoryRecallResult`, `PersonalityDoc` (memory.py), `PrefEntry`/`PrefsView`/`PrefsExport`
  (settings.py), `MediaModel`/`MediaModelsInfo` + `MEDIA_MODEL_KINDS` (`image_gen`, `video_gen`)
  + `mediaModelKindLabel` (media_models.py), `EventRule`/`EventRouteLogEntry`/`EventRoutesState`
  (event_routes.py). Malformed rows dropped; unknown keys ignored.
- **Net (`net/ConduitExtras.kt`)**: `extrasOp`-gated helpers — `memoryContext()` (GET
  `/memory/context`, 25 s), `memoryRecall(query)` (POST `/memory/recall {query}`, 20 s),
  `personalityDoc()` (GET `/personality`, 15 s) — caps `memory` / `personality`;
  `conduitPrefs()` (GET `/conduit-prefs`), `exportConduitPrefs()` (GET `/conduit-prefs/export` →
  `{kind,version,exported_at,values}` as compact JSON), `importConduitPrefs(document, replace)`
  (POST `/conduit-prefs/import?replace=true|false`, body = the export document, returns the view;
  refusals verbatim) — cap `conduit-prefs`; `mediaModels(kind)` (GET `/media-models/{kind}`),
  `setMediaModel(kind, model)` (PUT `/media-models/{kind} {model}`, answer `{model}`; refusal
  detail verbatim) — cap `media-models`; `eventRoutes()`, `addEventRoute(body)` (POST
  `/event-routes`, `source` required), `updateEventRoute(id, body)` (PATCH
  `/event-routes/{id}`), `deleteEventRoute(id)` (DELETE `/event-routes/{id}`) — cap
  `event-routes`, each returns the full state (`rules`, `log`, `sources`, `limits`).
- **ViewModel**: actions `openMemoryViewer`/`closeMemoryViewer`/`setMemoryTab`/
  `loadMemoryViewer`/`recallMemory`, `loadPrefs`/`exportPrefs`/`clearPrefsExport`/
  `importPrefs(text, replace)` (locally validates the JSON is an object before POSTing; host
  refusal text kept verbatim), `loadMediaModels`/`setMediaModel` (re-reads the kind after save),
  `openEventRoutes`/`closeEventRoutes`/`loadEventRoutes`/`addEventRoute` (comma-separated
  senders/chats/words → JSON arrays, max 20 each, unknown/blank skipped) /`toggleEventRoute`
  (PATCH `{enabled}`) /`deleteEventRoute`. `loadSettingsExtras()` also loads prefs and media
  models when the caps exist; `disconnect()` resets `extrasPanels` (already). No poll jobs.
- **UI (`ui/HostUtils.kt`, new)**:
  - `MemoryPersonalityScreen` (router `extrasPanels.showMemory`; Chats overflow **Memory &
    personality**, gated on `memory` or `personality`; Settings section **Hermes memory &
    personality** → Open): Memory / Personality buttons, Refresh; memory shows
    `Provider: … · recall: yes/no · available`, reason copy for `disabled`/`unsupported`, the
    snapshot via `MarkdownContent`, and when `recall` is true a Query field + Recall
    (`POST /memory/recall`, read-only); personality shows SOUL.md via `MarkdownContent` or
    "No SOUL.md is set…". Both tabs keep last data on refresh errors (error shown).
  - `PrefsSettingsSection` (Settings, cap `conduit-prefs`): `N preferences · revision R` +
    key/value previews (first 30), Refresh / **Export** / **Import…**. Export fetches
    `/conduit-prefs/export` into state and offers **Copy** (clipboard), **Share**
    (`ACTION_SEND text/plain` chooser), **Save to Downloads** (MediaStore
    `Downloads/Conduit/conduit-prefs-<ts>.json`, API 29+ only), **Dismiss**; notice "Exported N
    preferences." Import dialog: multiline Export JSON field, **Pick file…** (OpenDocument
    `application/json`/`text/*`), **Paste** (clipboard), **Replace everything** switch
    (`?replace=true`), local checks (valid JSON object, `kind == "conduit-prefs"`); Import
    posts and the result view replaces the list ("Imported; N preferences now on the host
    (revision R)."); host refusals shown verbatim.
  - `MediaModelsSettingsSection` (Settings, cap `media-models`): Image generation / Video
    generation per kind — provider · plugin · current · default, env-override warning
    (`override.env`/`model`), models as radio rows (display, id, speed/strengths/price); tapping
    a row (or its radio) PUTs the pick and re-reads the kind; has_models false → "No <kind>
    backend with models is set up for this profile."; Refresh models.
  - `EventRoutesScreen` (router `extrasPanels.showEventRoutes`; Chats overflow **Event routes**,
    gated `event-routes`): unsupported-host note (`supported=false`), `Rules (N/max)` rows
    (name/source/delivery/content/bot_chat_only, filters, enabled Switch → PATCH, Delete icon →
    confirm → DELETE), matched-event log rows (outcome/platform/sender/rule/age/headline),
    sources + per-hour limit footer; **+** opens `New event rule` dialog (name, source field +
    plugin source chips, Notice/Wake, Excerpt/Full, Bot Chat only switch, comma-separated
    senders/chats/words; Add disabled until source is non-blank). Add closes the dialog and the
    new state/notice/error banner appears above the list.
- **Sign-in extras**:
  - `data/ConnectionStore.kt`: `extraHeaders` (encrypted prefs key `extra_headers`, added to
    `SECRET_KEYS`) + `parseExtraHeaders(text)` — `Name: value` lines, `#`/blank/malformed names
    skipped.
  - `net/HermesApi.kt`: constructor `extraHeaders: Map<String,String> = emptyMap()`; applied in
    `auth()` (all REST + `newAuthedRequest`), in `loginPassword`'s request and in the new
    `wsRequestBuilder(url)` now used by `HermesRpc`, `KanbanEventSocket`, `LocalLiveSocket`,
    `TerminalSocket` so Cloudflare Access headers reach socket handshakes too. `connect()` and
    the widget/receiver `HermesApi` constructions pass `ConnectionStore.parseExtraHeaders(...)`.
  - `ui/HostUtils.kt:ExtraHeadersDialog` + VM `extraHeadersText()/setExtraHeaders()`: opened from
    the Connection screen ("Extra headers (Cloudflare Access…)") and Settings → Connection
    ("Extra headers…"); takes effect on next connect / Save & reconnect.
  - `conduit://connect` (and `conduit://setup`): `MainActivity.handleConduitLink` →
    `vm.applyConnectLink(uri)` reads `url`/`base`/`server`, `username`/`user`,
    `token`/`api_token`, `auto=false` to only prefill; with a URL + credential it disconnects
    (if needed) and connects, otherwise shows the prefilled Connection screen. `Copy setup link`
    on Connection screen and Settings copies `conduit://connect?url=…&username=…` (no secrets).
- **Verified on `adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`** (read-only on the live host):
  build green, `install -r`, launch, no FATAL in logcat/crash buffer. Memory screen: `Provider:
  hindsight · recall: yes · available`, MEMORY.md snapshot rendered as markdown (2,171/2,200
  chars) with the Recall field at the bottom; Personality tab rendered SOUL.md markdown. Event
  routes: `Rules (0/50)`, empty-state copy, `Sources: email, slack, …`, Add dialog opened and
  cancelled. Settings: `0 preferences · revision 0` + Refresh/Export/Import…; Export →
  `Exported 0 preferences.` + `Export ready (81 chars).` Copy/Share/Save to Downloads/Dismiss;
  Import dialog rendered with Pick file…/Paste/Replace everything. Media models: Image generation
  `Provider: Automatic1111 (local) · plugin a1111 · current: local · default: local` with one
  radio model row; Video generation `Provider: none · current: none` + no-backend copy. Deep
  link `conduit://connect?url=https%3A%2F%2Fhermes-web.gophernuttz.us&username=snotacus&auto=false`
  dropped to the prefilled Connection screen showing Extra headers + Copy setup link; Extra
  headers dialog opened/cancelled; Connect restored the session (chats list, no FATAL).
  Composite screenshot `~/.hermes/cache/scratch/host_utils.png`.
- **Deferrals (not in this slice)**: no writes exercised against the live host (read-only: no
  prefs import/replace, no media-model PUT, no event-rule add/toggle/delete, no memory recall
  POST); `/settings` (`PUT /conduit-settings`, Hermes-changeable settings sync) and device-prefs
  `PUT /conduit-prefs` push are not surfaced (view/export/import only); prefs list previews
  values only (no per-key editor, timestamps/`by_name` parsed but not rendered, >30 keys
  truncated); import "Save to Downloads" is API 29+ only (older devices use Share/Copy); no
  QR-code camera scanner for setup links (copyable `conduit://connect` link + deep-link handling
  only; no QR generator either); extra headers need a reconnect (not applied to an already-open
  socket) and are stored as one encrypted text blob; media models are the plugin's two kinds
  (`image_gen` / `video_gen`, not voice); event rules are the default profile only (no
  `profile=` selector), have no edit dialog beyond the enable switch (PATCH of other fields is
  in `ConduitExtras.updateEventRoute` but not wired), and the log is capped to 25 rows; the
  `conduit-settings` capability is unused.

## Phone device channel (Android): long-poll client + root ops executor

Phase 0+1 Android side of the out-of-band phone control channel described in
`docs/PHONE_AGENT_STUDY.md` §3–§4. Host plugin contract (already live at
`/api/plugins/conduit_push/device/*`): `dashboard/api/device.py`, `device_store.py`, `device_tool.py`
in `~/.hermes/plugins/conduit_push/`. No adb needed at runtime: the app long-polls the plugin.

- **`net/DeviceChannel.kt` (new)**:
  - `DeviceChannel` (object) owns the long-lived coroutine loop, launched from
    `HermesConnectionService.onStartCommand` (`onServiceStart`) and stopped in `onDestroy`
    (`onServiceStop`) / when the toggle turns off. Only runs when `ConnectionStore.deviceControlEnabled`
    (default **off**) AND credentials are saved AND the foreground service is running (`isRunning`),
    so it only polls while the app is signed in/connected. `sync(ctx, recheck)` compares that state;
    `recheck=true` (on toggle) restarts the loop and re-reads root.
  - Each iteration builds its own `HermesApi` from `ConnectionStore` (base URL, bearer token, extra
    headers) and signs in with `loginPassword` when username/password are saved; `GET
    /api/plugins/conduit_push/device/next?device=&name=&model=&android=&root=0|1&caps=&wait=25`
    via new `HermesApi.getUrl(url, timeoutMs)` (37 s call timeout), error backoff 1 s → 2 s → … →
    30 s (reset after a good poll), re-login on 401/403. Device id = `Settings.Secure.ANDROID_ID`
    when it matches the host rule `^[A-Za-z0-9_-]{8,64}$`, else a persisted random `phone-…` id in
    `ConnectionStore.deviceId`; name/model = `Build.MODEL`; android = release + SDK; caps =
    `info,screencap,shell,input,ui_dump,intent,logcat`; root = `su -c id` contains `uid=0` (5 s
    timeout, checked once per loop start / toggle flip, cached for the run).
  - `stopped` responses (host `POST /device/stop` or phone Stop) pause execution: any claimed op is
    answered `{ok:false,code:"stopped"}` without running, status shows "Paused (Stop pressed)", and
    the loop waits 2.5 s then resumes polling until a response has `stopped:false`. Results go to
    `POST /api/plugins/conduit_push/device/result` as `{device,id,result}`.
  - `DeviceChannelStatus` StateFlow (`running, state, detail, deviceId, root, paused, lastOp,
    lastOpOk, lastOpMs, lastError`) drives the Settings status line.
  - Notification: channel `hermes_device` (IMPORTANCE_LOW), id 2002, "Hermes device channel active"
    with a **Turn off** action → `DeviceChannelReceiver` (new receiver, `exported=false` in the
    manifest) flips `ConnectionStore.deviceControlEnabled=false` through the ViewModel (or directly
    if the process/VM is gone) and `sync()` stops the loop; posting/cancel is wrapped in `runCatching`
    (POST_NOTIFICATIONS may be denied).
  - `DeviceOps` (same file): `execute(ctx, op, args)` runs on `Dispatchers.IO` via
    `ProcessBuilder("su","-c",cmd)` with per-op timeouts, drained stdout/stderr threads and output
    caps (256 KB text, 12 MB screencap base64, 2 MB UI XML, 1 MB logcat). Results match
    `device_tool.py`: `{ok, out?, err?, exit?, ms?, image_b64? (+mime)}`. Missing/denied `su`
    returns `ok:false` with a clear `err`.
    - `info` — model/brand/device/android/sdk/build, root uid + full `id`, battery (level/status/
      powered/temp), screen wakefulness, `/proc/uptime`, memory.
    - `screencap` — `screencap -p /data/local/tmp/conduit_cap_<ts>.png && base64 …; rm -f …`
      (temp file always deleted), whitespace-stripped base64 → `image_b64`; validates PNG magic.
    - `shell` — `command`, `timeout_s` (1–60, default 20); returns out/err/exit/ms, `ok` = exit 0.
    - `input` — action `tap` (x,y), `swipe` (x1,y1,x2,y2[,duration_ms]), `text` (spaces → `%s`,
      shell-quoted, ≤2000 chars), `keyevent` (key validated `[A-Za-z0-9_]+`).
    - `ui_dump` — `uiautomator dump <tmp> >/dev/null && cat <tmp>; rm -f <tmp>` → XML in `out`
      (host tool still truncates its summary at 4000 chars).
    - `intent` — `am start -n <activity>` (quoted) or `am start <intent>` raw args string.
    - `logcat` — `logcat -d -t <lines>` (1–5000, default 100) + optional `-s <tag>` (sanitized).
    - `wait` is host-side only; unknown ops return `ok:false`.
- **`data/ConnectionStore.kt`**: `deviceControlEnabled` (`device_control_enabled`, default false)
  and `deviceId` (`device_id`, plain prefs).
- **`HermesConnectionService.kt`**: calls `DeviceChannel.onServiceStart(this)` after `startForeground`
  and `DeviceChannel.onServiceStop()` in `onDestroy`.
- **`ConduitViewModel.kt`**: new state lives in `ExtrasPanelsUi` (`deviceControlEnabled`,
  `deviceChannelStatus`) — no top-level `ConduitUiState` fields; ctor unchanged (javap: same
  params/slots, still under 255). `init` seeds the toggle from the store and collects
  `DeviceChannel.status` into state. `setDeviceControlEnabled(on)` saves the store flag, updates
  state and calls `DeviceChannel.sync(app, recheck = true)`. `disconnect()` resets `extrasPanels`
  but preserves the toggle + current status.
- **`ui/ConduitApp.kt`**: Settings → **Device control** section (`DeviceControlSettingsSection`):
  master Switch "Device control from Hermes" (default off), status line (`Channel: <state> · id …
  · root/no root`, detail, last op with ok/ms, error in error colour), description of ops, and a
  note that the persistent notification has a Turn off action. Deferred: the per-chat
  Allow / Don't Allow approval sheet + on-screen Stop bar from the study (the notification stands
  in for the bar for now; turning the toggle on trusts the signed-in dashboard to send ops).
- **Verified on the phone (`adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`, live gateway)**:
  build green; installed; Settings toggle turned on via UI (`uiautomator`/`input tap`); notification
  2002 "Hermes device channel active" posted with Turn off action; `GET /device/state` showed
  `{device:"1698da5bf17b5155", name/model:"moto g stylus 5G - 2023", root:true, caps:[info,
  screencap, shell, input, ui_dump, intent, logcat], online:true}`. Root initially denied by Magisk
  (policy for uid 10754 was deny) → granted with `magisk --sqlite "UPDATE policies SET policy=2
  WHERE uid=10754"`, recheck on toggle → `root:true`. Queued through the real `device_tool.handle`
  path (session `device-channel-test`): `info` ok (408 ms, root uid 0, battery 88%, uptime/mem),
  `screencap` ok (544 ms; PNG 101637 bytes saved `~/.hermes/cache/scratch/device_channel_test.png`),
  `shell id` ok (105 ms, `uid=0(root) … context=u:r:magisk:s0`), `ui_dump` ok (2216 ms, hierarchy
  XML), `logcat lines=5` ok (102 ms, 6 lines); `GET /device/ops` audit listed all of them with
  ok/ms. Turn-off notification broadcast (root) flipped the switch off, status showed `Channel: Off`
  and the notification was cancelled; toggling back on rechecked root and resumed polling. Toggle
  left **ON** at the end (owner wants the channel live). Screenshot of the section:
  `~/.hermes/cache/scratch/device_control_settings.png`.
- **Deferred (not in this slice)**: per-chat Allow/Don't Allow approval sheet + in-app
  "Hermes is using this phone" bar with Stop (notification only for now; no per-chat one-driver
  rule, no command approval); per-capability sharing flags (single master toggle); file pull/push,
  apk_install, MediaProjection/AccessibilityService paths and the §9 `stealth.*` op group (not in
  the host plugin yet); the phone does not POST `/device/stop` itself (Stop is host/dashboard
  driven; the notification Turn off flips the local toggle instead); no local "Hermes did this"
  action log on the phone (only the host audit); `input text` uses the `%s` space workaround (ASCII
  only, no IME text injection); shell/`info`/`logcat` output caps noted above and the host tool still
  truncates summaries at 4000 chars; root was granted to the app uid in Magisk on this handset
  during testing.

## Root stealth manager (study §9): `stealth` op + `device-stealth` cap

Phase 2b Android side. Host plugin: `device_tool.py` op `stealth` (schema/action enum/args/caps
gate), `device_store.py` op list, `dashboard/api/capabilities.py` cap `device-stealth`;
`conduit_phone_device` refuses `stealth` unless the phone advertised `device-stealth`
(`error: unsupported`). The host queue audit row is `op:"stealth"` with a short args summary
(`stealth status`, `stealth module disable <id>`, …).

- **Capability gating**: one master switch on the phone adds/removes the cap.
  `DeviceChannel` builds `caps` per poll: `CAPS + "device-stealth"` while
  `ConnectionStore.stealthControlEnabled` is true, else base caps only.
- **Tool schema** (one op, one action arg): `op:"stealth"` +
  - `action`: `status | denylist | module | app_reset | props | keybox`
  - `package`: denylist add/rm + app_reset (validated `^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$`, ≤128;
    no wildcards/paths)
  - `module`: Magisk module id (validated, no `..`)
  - `deny_action`: `ls | add | rm` (default `ls`)
  - `enable`: bool for `module` (true removes `disable`, false touches it)
  - Host validates args before queueing; phone `DeviceOps.opStealth` validates again and runs
    under the existing `su` runner.
- **`net/DeviceChannel.kt`**: `STEALTH_CAP = "device-stealth"`; `DeviceOps` ops via `su`:
  - `status` (read-only): `magisk -v/-V`, denylist enforce + entry count
    (`magisk --sqlite "SELECT value FROM settings WHERE key='denylist'"` + `--denylist ls | wc -l`),
    Zygisk (`settings.zygisk`), module list from `/data/adb/modules` (id | name | version |
    enabled/disabled/remove; skips `update`), Shamiko + Zygisk Assistant versions, Tricky Store
    module/keybox/target count, PIF module + `custom.pif.prop` size/sha256 prefix, sensitive_props.
  - `denylist` `ls`: `magisk --denylist ls` (host truncates at 4000 chars); `add`/`rm`:
    `magisk --denylist add|rm <pkg>`.
  - `module`: checks `/data/adb/modules/<id>` exists (exit 2 otherwise), prints before/after,
    creates/removes `disable` and notes Zygisk modules may need a reboot.
  - `app_reset`: `pm clear <pkg>` then `am force-stop <pkg>`, reports both exit statuses; skips
    empty/invalid packages.
  - `props` (read-only): sensitive_props dir listing + module.prop/resetprop.sh (1.2 KB head) and
    PIF dir + `custom.pif.prop`/`pif.json` (1.6 KB head).
  - `keybox` (read-only): `keybox.xml` size/mtime/first line/sha256-32, `target.txt` line count,
    `key_db` file count, `tee_status`.
- **`data/ConnectionStore.kt`**: `stealthControlEnabled` (`stealth_control_enabled`, default false).
- **`ConduitViewModel.kt`**: `ExtrasPanelsUi.stealthControlEnabled` (nested, no new top-level
  `ConduitUiState` fields; ctor javap: primary 210 params/210 slots, synthetic 218/255 — 218 slots).
  `setStealthControlEnabled(on)` saves prefs, updates state and calls
  `DeviceChannel.sync(app, recheck = true)` so the poll re-registers caps immediately. Init/reset
  seed the pref.
- **`ui/ConduitApp.kt`**: Settings → Device control second switch **"Root stealth manager
  (Magisk)"** (default off) with description; status line (`Stealth manager: ON — channel advertises
  device-stealth` / off — refused / device control off); ops-offered line appends `device-stealth`
  while on. Deferred (documented): in-app Allow/Don't Allow confirmation sheet + on-screen
  "Hermes is managing root hiding" bar (host audit + existing notification stand in); `hide_manager`,
  `verify`, `pif_refresh`, `third_party`, keybox swap/attestation verdicts; no Play-Integrity forgery,
  no bootloader/PIN/accessibility changes; no per-chat approval.
- **Verified live (read-only on the rooted phone, id `1698da5bf17b5155`, Magisk 30.7)**:
  build green (`:app:assembleDebug`), installed, both Device control switches left ON via the real
  UI; `GET /device/state` caps = `info, screencap, shell, input, ui_dump, intent, logcat,
  device-stealth`; queued through the host `device_tool.handle` path:
  `stealth status` ok 4234 ms (2615 chars: `30.7:MAGISK:R (code 30700)`, denylist enforce=0
  entries=279, zygisk=1, 36 modules / 11 disabled, Shamiko v1.2.1 blacklist mode, Zygisk Assistant
  v2.1.4, tricky_store disabled + keybox present, PIF v19 custom.pif.prop 806 bytes sha256
  c4d1cebb36bdaa8e, sensitive_props v3);
  `stealth denylist ls` ok 103 ms (16743 chars → host cut to 4000, `truncated:true`);
  `stealth props` ok 203 ms (3349 chars); `stealth keybox` ok 307 ms (keybox.xml 5909 bytes, mtime
  2026-11-26 08:21:57, sha256 3f57d17b…, target.txt 851 lines, key_db 3 files, teeBroken=false);
  `stealth module` bogus id `no-such-module-xyz` → clean refusal (exit 2, `no such Magisk module`);
  `stealth app_reset` on non-existent `com.example.definitely.not.installed` → clean failure
  (`pm clear (exit 1): Failed`, `am force-stop (exit 0): ok`). No real module toggled, no real app
  cleared. `GET /device/ops` audit shows all six rows. Settings screenshot (both switches ON):
  `~/.hermes/cache/scratch/stealth_settings.png`. Plugin tests: `test_device_channel.py`,
  `test_capabilities.py`, `test_calls.py` → 325 passed; `upstream/contract.py write` produced no
  contract diff (routes unchanged).

## Android Auto (Phase 0+1): CarAppService templates + MessagingStyle + DHU verification

Design: `docs/CONTRACT_ANDROID_AUTO.md`. Phase 0+1 shipped in this slice; Phase 2 (CarVoiceScreen,
earcons, in-car Local Live audio) shipped in the next slice (see "Android Auto Phase 2" below);
Phase 3 (Telecom "Call Hermes", media browse tree) not built.

- **Gradle / manifest**: `androidx.car.app:app:1.8.0` + `app-projected:1.8.0`
  (`app/build.gradle.kts`). `AndroidManifest.xml`: `com.google.android.gms.car.application` →
  `@xml/automotive_app_desc`, `androidx.car.app.minCarApiLevel=7`, exported
  `.car.ConduitCarAppService` with `androidx.car.app.CarAppService` +
  `androidx.car.app.category.MESSAGING`. `app/src/main/res/xml/automotive_app_desc.xml`:
  `<uses name="notification"/>` + `<uses name="template"/>`.
- **`car/ConduitCarAppService.kt`**: `CarAppService` (`createHostValidator` allows the
  `com.google.android.projection.gearhead` host, `createSession` → `ConduitCarSession`) with
  `onCreateScreen` → `CarHomeScreen`. Runs in the app process next to `MainActivity`.
- **`car/CarAutoBridge.kt`**: acquires `ConduitViewModel.instance` (or builds + connects one from
  `ConnectionStore` when AA cold-starts the process), `observe(screen, vm, signature)` listens on
  `state` and calls `screen.invalidate()` only when the signature (chat list / open chat / messages /
  localLive / profiles) changes, plus thin wrappers: `newSession`, `requestOpenSession`,
  `sendQuickReplyToSession`, `sendCarPrompt` (→ `ConduitViewModel.sendCarPrompt`), `startLocalLive`,
  `setLocalLiveAgentMode`, `refreshLocalLiveStatus`, `loadProfiles`, `markConversationRead`,
  `conversationSignature`, `listSignature`.
- **`car/CarHomeScreen.kt`**: root `ListTemplate` "Hermes" with the four CarPlay tabs as pushed
  screens — **Talk** (New voice chat / Continue = open chat / shortcut rows ≤8 or hint), **Chats**
  (New chat + pinned then recent, ≤11 + New), **Jobs** (running chats + cron jobs; "No voice jobs"),
  **Voice** (✓ Local Live / Classic selector, Local Live agent-mode `Toggle`, read-only Profile).
  "Choose a chat first" swaps Chats above Talk. Row titles/statuses only (no reply text).
- **`car/ConversationScreen.kt`**: `ListTemplate` with one `ConversationItem` (API 7) whose
  `CarMessage`s come from `state.messages` (last ≤5, "Thinking…" while busy), `ConversationCallback`
  `onTextReply` → `sendQuickReplyToSession` (+ `CarToast`) and `onMarkAsRead` → cancel the reply
  notification. `Person`s carry both `name` and `key` — `ConversationItem.validateSender` throws
  NPE on a null key (`CarMessage.Builder.build` crashes the app process otherwise; fixed during
  DHU testing).
- **`ConduitViewModel.kt`**: `notifyReply` now posts a `NotificationCompat.MessagingStyle`
  notification on its own `hermes_messages` channel (IMPORTANCE_DEFAULT, `CATEGORY_MESSAGE`,
  `PRIORITY_DEFAULT`) with per-session notification id (`ReplyReceiver.notificationId(sid)`,
  legacy 1003 when no session), last-5-messages history per chat (self flag + Hermes), conversation
  title = chat title, reply `RemoteInput` actions (primary "Reply" + up to 2 recent chats) and a
  "Mark as read" action. For Android Auto's `GH.MsgNotifParser`: reply actions carry
  `.setSemanticAction(SEMANTIC_ACTION_REPLY)`, mark-as-read has
  `SEMANTIC_ACTION_MARK_AS_READ`, and **both need `.setShowsUserInterface(false)`** — otherwise AA
  logs "is a semantic reply action, but getShowsUserInterface() is true" and drops them. Also added
  `sendCarPrompt(text)` (submit to the open chat, or create a session then submit). No new
  `ConduitUiState` top-level fields.
- **`ReplyReceiver.kt`**: handles `ACTION_MARK_READ` (cancels by `EXTRA_NOTIF_ID`) and replies
  (cancels per-session id, logs `ConduitReply`); `notificationId(sessionId)` helper.
- **`data/ConnectionStore.kt`**: `aaChooseChatFirst`, `aaStatusSounds`, `aaListenOnAA`,
  `aaVoiceMode` (`local_live` default), `aaShortcuts` (encoded title/prompt list, ≤8) in plain
  prefs.
- **`ui/ConduitApp.kt`**: Settings → **Android Auto** section (Choose a chat first, Status sounds,
  Listen on Android Auto, Car voice mode Local Live/Classic, Shortcuts 0/8 + Add shortcut…).
  Rendered and screenshot-checked (`~/.hermes/cache/scratch/aa_phone_settings.png`).

### Verified on the phone + DHU (2026-12-17, AA 18.1.664444, AAXLU 2.0.1, DHU 2.0)

- Build green (`:app:assembleDebug`), installed over wireless adb (`192.168.10.159:42659`), app
  launches with no FATAL; existing Chats/chat UI intact (`aa_phone_main.png`).
- `dumpsys package app.hermesconduit` lists `.car.ConduitCarAppService` with
  `androidx.car.app.CarAppService` + `category.MESSAGING`.
- **AA/DHU spike #1 PASS**: the Hermes Conduit icon appears in the AA 18.1 app launcher under
  AAXLU 2.0.1 (`aa_dhu_11.png`) and the template app runs:
  home `Talk/Chats/Jobs/Voice` (`aa_dhu_12.png`), Chats with live sessions
  (`aa_dhu_13.png`), conversation `ConversationItem` for "Port Conduit iOS app to Android" with
  Play aloud (`aa_dhu_17.png`), Talk (`aa_dhu_talk.png`), Voice incl. Local Live ✓ + agent toggle
  (`aa_dhu_voice.png`), Jobs empty state (`aa_dhu_jobs.png`).
- **MessagingStyle in AA PASS**: `dumpsys notification` showed `MessagingStyle` with
  `android.messages` (sender Hermes, text OK), `conversationTitle`, 3 actions (Reply / recent chat /
  Mark as read) on channel `hermes_messages` importance 3. AA's notification center renders it as
  the chat conversation with **Play aloud** + **Reply** + mute buttons
  (`aa_dhu_notifcenter.png`); `GH.MsgNotifParser: Ignoring secondary reply action … (keeping
  Reply)` confirms the semantic actions are accepted (`aa_msgnotif_log.txt`).
- **Cold-start PASS**: `su -c am force-stop app.hermesconduit` while the AA template was open →
  AA rebound `ConduitCarAppService`, process restarted, `Host received new template
  (ListTemplate)` and the home screen showed live state ("2 chats · pinned + recent").
- **Not exercised / deferred**: `ConversationCallback.onTextReply` dictation (no Assistant voice
  dictation in DHU; Reply button present but not spoken), on-car Local Live audio routing,
  shortcut add → tap-from-car round trip, Choose-a-chat-first reorder, Mark-as-read tap from AA.
  (CarVoiceScreen + earcons + audio focus landed in Phase 2 below; Telecom CALLING + media tree
  remain Phase 3.)

### DHU on this box — how to actually run it (learned the hard way)

- Libs: `LD_LIBRARY_PATH=$HOME/.hermes/cache/scratch/dhu-libs` (symlinks to Android Studio's
  `libc++.so.1` / `libc++abi.so.1`).
- **Give the DHU a TTY stdin**: without one its readline console reads EOF and the process exits(0)
  ~0.4s after connecting (looks like "connected then quit", "ReaderThread: end of stream" on the
  phone). Run it in a pty (`terminal(background=true, pty=true)`): `cd ~/Android/Sdk/extras/google/auto &&
  LD_LIBRARY_PATH=… DISPLAY=:0 WAYLAND_DISPLAY=wayland-1 XDG_RUNTIME_DIR=/run/user/1000
  ./desktop-head-unit -c config/default.ini -i touch -a localhost:5277`.
- Head unit server: the activity/service that backs AA's "Start head unit server" is
  `com.google.android.projection.gearhead/.companion.DeveloperHeadUnitNetworkService`
  (not exported) → `adb shell "su -c 'am start-foreground-service -n
  com.google.android.projection.gearhead/.companion.DeveloperHeadUnitNetworkService'"`, then
  `adb forward tcp:5277 tcp:5277`. It listens on 5277; `su -c am stopservice -n …` stops it.
  `car_force_logging=true` in `action_developer_settings.xml` (AA stopped first) gets
  `GH.DHU*`/`CAR.GAL*` logcat lines; set it back to false when done.
- First connect: the phone shows the AA preflight **"Welcome to Android Auto … Continue"**
  (`com.google.android.apps.auto.components.preflight.phone.PreflightPhoneWelcomeActivity`,
  started via `su -c am start -n …`); tap Continue (phone coords ~750,2126) once and the DHU
  leaves "When safe, check your phone to start Android Auto" and shows AA.
- UI: Hyprland window `desktop-head-unit` at 1927,782 1267x1381 → `grim -g "1927,782 1267x1381"
  out.png`. **`xdotool` does not move the Hyprland cursor** (hyprctl cursorpos unchanged) for
  ydotool needs; use `ydotool` (`YDOTOOL_SOCKET=/run/user/1000/.ydotool_socket`) with damped
  relative moves in a `hyprctl cursorpos` feedback loop (`~/.hermes/cache/scratch/click_dhu.py X Y --click`).
  **But SDL input to the DHU works with `xdotool` on its X11 window** (`DISPLAY=:0 xdotool search
  --name "Desktop Head Unit"`): `mousemove --window $WID X Y click 1`, and slow drags with
  `mousedown 1` + `mousemove_relative` steps + `mouseup 1` to scroll lists (wheel doesn't scroll).
  Window coords == the 1900x1026 DHU screenshot pixels (displayed/2x when viewing downscaled).
  If SDL_Init fails with "wayland not available", set `SDL_VIDEODRIVER=x11` (this run) — the
  window then lands tiled at [3206,1479] 1267x684 (`grim -g "3206,1479 1267x684"`).
- AA preflight/TapHeadUnit: when DHU sits on "Waiting for phone..." and the phone shows
  `frx.phonescreen.TapHeadUnitActivity` ("select Android Auto on your vehicle screen"), enable
  `car_force_logging=true` in `action_developer_settings.xml` (stop AA first), start the head-unit
  service, then launch DHU; projection starts and the launcher appears. Opening the Vehicle
  screen triggers `CarAppPermissionActivity` (grant the three CAR_* permissions on the phone).
- The phone's AA projection is a **live device**: the owner may be using the phone while you poke
  it; don't rely on long UI scripts staying in the foreground.

### Cleanup state left on the device

App installed (final build), device channel still ON, AA preflight accepted,
`car_force_logging` restored to false, head unit server stopped, `adb forward` removed, DHU
window killed. Test prompts ("Android Auto notification test…", "notification test: reply OK" →
"OK") were added to the project chat session.

## Vehicle Phase A (Android Auto CarInfo Tier 0, read-only)

Contract: `docs/CONTRACT_VEHICLE_OBD.md` (Tier 0 table §1.1, phone screen §4.2, AA row §4.3,
permissions §4.6). Shipped in this slice; Tier 1+ (OBD-II/CAN) and the `vehicle.*` device ops are
not built.

- **`car/CarVehicleTelemetry.kt`** (new): `VehicleTelemetry` snapshot + formatting/status helpers
  (`modelDisplay`, `speedDisplay`, `fuelBatteryDisplay`, `rangeDisplay`, `odometerDisplay`,
  `lowEnergyWarning`, `moving`, `carStatusLabel`, `signature`). `CarVehicleTelemetry` resolves
  `carContext.getCarService(CarHardwareManager::class.java).carInfo`, calls `fetchModel` and
  registers `addSpeedListener` / `addEnergyLevelListener` / `addMileageListener` on the main
  executor (`ContextCompat.getMainExecutor`), requests the three GMS car permissions via
  `carContext.requestPermissions`, keeps each value only when its `CarValue.status == STATUS_SUCCESS`
  (statuses `UNKNOWN/SUCCESS/UNIMPLEMENTED/UNAVAILABLE` + `VEHICLE_STATUS_NOT_RECEIVED=-1` are all
  kept so the UI can say "Not available on this car" instead of blank), and `stop()` removes all
  three listeners. Failures are caught per call and surfaced in `VehicleTelemetry.error`.
- **`car/CarAutoBridge.kt`**: singleton `vehicleTelemetry: StateFlow<VehicleTelemetry>` (survives
  while the phone screen is open), `startVehicleTelemetry(carContext)` (idempotent),
  `stopVehicleTelemetry()`, `refreshVehicleTelemetry()` (re-`fetchModel`), `updateVehicle`,
  `observeVehicle(screen)` (invalidates only when the snapshot signature changes).
- **`car/ConduitCarAppService.kt`**: session `onCreateScreen` starts telemetry; service
  `onDestroy` stops it (unregisters listeners).
- **`car/CarHomeScreen.kt`**: fifth root row **Vehicle** ("Car telemetry (read-only) — model,
  speed, fuel, range, odometer") → `CarVehicleScreen`; `carRow` made `internal`.
- **`car/CarVehicleScreen.kt`** (new): `ListTemplate` "Vehicle" — rows Model, Speed
  (display + raw/unit), Fuel / Battery %, Range, Odometer, Low energy warning (when
  `energyIsLowStatus == SUCCESS && energyIsLow`), "Parked tools are available while stopped"
  note when a known speed is > 0, and Source "Android Auto (CarInfo) — read-only". Each telemetry
  row shows `—` if not received / "Not available on this car" when `CarValue` status isn't
  SUCCESS. No click actions, read-only.
- **`ui/Vehicle.kt`** (new): phone `VehicleScreen` (Chats overflow → **Vehicle**, unconditional);
  collects `CarAutoBridge.vehicleTelemetry` — with AA active shows "from Android Auto · read-only ·
  updated HH:mm:ss", Model/Speed/Fuel-Battery/Range/Odometer (with status caption on non-success),
  low-energy banner; without AA shows the empty state "Connect Android Auto, or an adapter, to see
  vehicle data"; always shows the disabled **Sources** list ("Android Auto (CarInfo) — read-only",
  "OBD-II adapter (ELM327) — not set up yet", "Head-unit vehicle module — not set up yet") and a
  Refresh button. No network calls, nothing persisted.
- **`ConduitViewModel.kt`**: `ExtrasPanelsUi.showVehicle` (nested — `ConduitUiState` ctor slots
  unchanged; `javap` measured declared 210 / synthetic 218, ≤255) + `openVehicle()`/`closeVehicle()`
  (no network, no persistence).
- **`ui/ConduitApp.kt` / `MainActivity.kt`**: router branch `showVehicle -> VehicleScreen`,
  Chats-overflow item "Vehicle" before Settings, Esc/Ctrl+W back closes it.
- **`AndroidManifest.xml`**: `com.google.android.gms.permission.CAR_SPEED`, `CAR_FUEL`,
  `CAR_MILEAGE` (verified in the built APK with `aapt2 dump permissions`); `app-projected:1.8.0`
  was already present.
- **`app/src/test/.../car/CarVehicleTelemetryFormatTest.kt`** (new): 4 JVM tests for model/speed/
  energy/range/odometer/low-energy/moving formatting and status gating — all pass
  (`:app:testDebugUnitTest`).

### Verified in this slice

- `:app:assembleDebug` green (2026-12-18); `:app:testDebugUnitTest` 4 tests, 0 failures.
- `javap` on `ConduitUiState.class`: declared ctor 210 JVM slots, default-args synthetic 218
  slots (≤255; `ExtrasPanelsUi.showVehicle` added no `ConduitUiState` param).
- `aapt2 dump permissions` on `app-debug.apk` lists the three `com.google.android.gms.permission.CAR_*`
  permissions.
- **DHU + phone verification (2026-12-18, follow-up):** DHU (AA 18.1, `default_sensors.ini`,
  SDL X11) → Hermes → Vehicle shows **Model "2015 Google Desktop Head Unit"** (fetchModel
  SUCCESS), Speed/Fuel/Range `—` before sensors feed
  (`~/.hermes/cache/scratch/aa_vehicle_dhu.png`). After feeding the DHU console
  `speed 0`, `fuel 50`, `range 420`, `odometer 12345 12` the screen shows **Speed 0 km/h,
  Fuel 50%, Range 420 km, Odometer 12 km**, Source "Android Auto (CarInfo) — read-only · updated"
  (`aa_vehicle_dhu2.png`, `aa_vehicle_dhu_populated.png`, `aa_vehicle_dhu_bottom.png`).
  **Gotcha:** opening Vehicle the first time launches `CarAppPermissionActivity` on the phone to
  grant `CAR_SPEED`/`CAR_FUEL`/`CAR_MILEAGE`; listeners registered before the grant stay silent
  ("—"), so sensors only populated after force-stopping the app (AA rebound `CarAppService` and
  re-registered listeners with permissions granted). Phone Vehicle screen (Chats overflow →
  Vehicle) shows the same live data + "from Android Auto · read-only · updated HH:mm:ss" + Sources
  "Android Auto (CarInfo) — read-only — Connected" (`~/.hermes/cache/scratch/vehicle_screen.png`);
  no FATAL in logcat.

### Not verified / deferred (honest state)

- (Superseded 2026-12-18) The phone + DHU Vehicle evidence originally missing; the wireless adb
  endpoint for this run was `adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`. Screenshots are
  listed in "Verified" above.
- **Known bug, not fixed in this slice:** first-open CarInfo listeners are added before the
  `CarAppPermissionActivity` grant and don't re-register on grant, so values stay "—" until an AA
  session restart (`CarVehicleTelemetry.start()` could re-add listeners in the
  `requestPermissions` callback).
- Dependence on the sideload/AAXLU gate is unchanged (`CONTRACT_ANDROID_AUTO.md` spike #1).
- Not built (later phases): OBD-II ELM327/STN/CAN transports, `vehicle.*` ops on the device
  channel, `CarSensors` (compass/accel), `fetchEnergyProfile`, Tier 3. The phone screen only sees
  CarInfo data when an AA session has populated the in-process singleton bridge (known limit:
  CarInfo is only readable from the car context).

## Android Auto Phase 2 — CarVoiceScreen, earcons, audio focus, Listen on Android Auto

Contract: `docs/CONTRACT_ANDROID_AUTO.md` §3.5, §3.8, §4 Phase 2. Builds on Phase 0+1; no new
`ConduitUiState` top-level fields (measured 211 declared / 219 synthetic JVM ctor slots ≤255).

- **`car/CarVoiceScreen.kt`** (new): `CarVoiceState` (READY/LISTENING/THINKING/SPEAKING/ERROR) +
  pure `carVoiceStateOf(LocalLiveUi)` mirroring iOS `CarPlayVoiceStateMapping` /
  contract §3.5: `error` → Error; no call → Ready; starting / not ready → Thinking ("Setting up the
  speech server…"); muted → Ready (muted); speaking → Speaking; else Listening.
  `carVoiceButtons(state, muted, active)` mirrors `CarPlayVoiceButton.buttons`: Ready/Error →
  **Listen** (`vm.startLocalLiveForCar` via bridge; refreshes status/toast if unavailable) +
  **Browse** (`screenManager.pop`); active → **Mute/Unmute** (`toggleLocalLiveMute`) + **End**
  (`stopLocalLive` + pop); Speaking → **Stop** (`interruptLocalLive`) + **End**. `ListTemplate`
  titled "Voice": first row is the state (never a transcript/reply text), then the action rows.
  Earcons collector plays `CarEarcons` on Listening→Thinking and →Error when
  `store.aaStatusSounds` is on; `CarAutoBridge.observeLocalLive(this)` invalidates on changes.
  Never uses `voice.record` (Classic host mic).
- **`car/CarEarcons.kt`** (new): `CarEarcon` SENT/FAILED, `carEarconFor(old, new)` (same rules as
  `CarPlayEarcons.swift:15-36`), `carEarconNotes` (660→880 Hz 70/90 ms rise; 330 Hz 160 ms fail),
  `synthesizeEarconPcm16` (sine, 8 ms fades, 35% volume) and `CarEarconPlayer` (AudioTrack
  MODE_STATIC, `USAGE_ASSISTANCE_SONIFICATION`, background daemon thread, throttled 120 ms,
  best-effort). No sound asset files.
- **`car/CarAutoBridge.kt`**: added `localLive: StateFlow<LocalLiveUi>` mirrored from
  `vm.state.localLive` once per VM (`mirrorLocalLive`, called from `acquire` and screens),
  `observeLocalLive(screen)` (signature-based invalidate), `localLiveSignature`,
  `listenOnAutoConnect(vm)` (waits ≤25 s for connected + `local-live` capability, then calls
  `vm.startLocalLiveForCar()`), `startLocalLiveForCar(vm)`; `startLocalLive(vm)` now routes
  through the car-initiated VM entry point so car calls request audio focus.
- **`car/ConduitCarAppService.kt`**: `ConduitCarSession.onCreateScreen` checks
  `ConnectionStore.aaListenOnAuto` and calls `listenOnAutoConnect` — "Listen on Android Auto"
  auto-starts a Local Live call when AA connects; the VM path keeps `localLive.show=false` so the
  phone's screen is not pulled over (doesn't fight the Activity flow).
- **`ConduitViewModel.kt`**: private `startLocalLiveForCar()` (loads status if needed, marks
  `localLiveCarPending`, auto-starts when `/local-live/status` reports available, or surfaces the
  host reason as the call error for the car's Error state); private
  `localLiveCarCall`/`localLiveCarPending` flags, no new `ConduitUiState` fields.
  **Audio focus:** car-originated calls request `AUDIOFOCUS_GAIN_TRANSIENT` with
  `USAGE_MEDIA`/`CONTENT_TYPE_SPEECH` via `AudioFocusRequest` (API 26+), abandon it in
  `stopLocalLive`; `AUDIOFOCUS_LOSS` / `LOSS_TRANSIENT` posts `stopLocalLive()` on the main
  thread when a car call is active (call ends cleanly, no crash); `CAN_DUCK` ignored. Phone-started
  calls don't request focus (phone behaviour unchanged). `loadLocalLiveStatus` gained the
  pending-car-start hook; `stopLocalLive` clears the car flags + releases focus.
  (Local Live is still started from the VM's `viewModelScope`; background-mic restrictions on
  Android 14 when the Activity isn't foreground are unchanged — the car call needs the app allowed
  to record / a foreground service of type microphone for long background runs.)
- **`car/CarHomeScreen.kt`**: Talk **New voice chat** pushes `CarVoiceScreen` + starts Local Live
  (when available; else opens it with a toast/status refresh); Talk status row pushes the voice
  screen; **Continue** now goes to the voice screen + starts Local Live when available (falls back
  to `ConversationScreen` when Local Live isn't); Voice tab gained **Voice controls (Local Live)**
  row (pushes voice screen + starts when available) and the Classic row/subtitle now says it is
  not usable in the car (host mic).
- **`ui/ConduitApp.kt` / `data/ConnectionStore.kt`**: updated the Listen on Android Auto caption
  and pref comment (now wired).
- **`app/src/test/.../car/CarVoiceStateTest.kt`** (new): 5 JVM tests for the state mapping, button
  policy, earcon transitions/notes and PCM synthesis (1280 samples at 8 kHz, zero edges).

### Verified for Phase 2 (2026-12-18, phone `adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp` + DHU)

- `:app:assembleDebug` green; `:app:testDebugUnitTest` green (Vehicle 4 + Voice 5 tests).
  Installed with `install -r`, launched, **no FATAL** in logcat.
- DHU (SDL X11, `default_sensors.ini`, AA 18.1) → Hermes → Talk → **New voice chat**:
  `CarVoiceScreen` shows **Thinking… / "Setting up the speech server…"** with **Mute / End**
  (`~/.hermes/cache/scratch/aa_voice_ready.png`), then **Error** with the host reason and
  **Listen / Browse** (`aa_voice_after3s.png`, `aa_voice_error2.png`). Tapping **Listen** retried
  (Thinking → Error again, `aa_voice_listen_retry.png`); **Browse** popped back to Talk with the
  status row `Local Live · Error` (`aa_voice_browse_back.png`). Voice tab shows the new
  "Voice controls (Local Live)" row + Classic "Not usable in the car" note
  (`aa_voice_tab_p2.png`).
- **Listen on Android Auto**: pref flipped to `aa_listen_on_auto=true`, app force-stopped →
  AA rebound `ConduitCarAppService` → Local Live auto-started (Talk showed `Local Live · Error`
  without any tap; speech server `192.168.9.104:8765` was down so Error is the expected state)
  while the phone stayed on its launcher (no call screen pulled up,
  `aa_talk_listen_auto.png`, `phone_listen_auto_1.png`). Pref restored to false afterwards.
- **Not exercised in that run** (speech server unreachable — superseded by the success-path run
  below for Listening/Speaking/Mute/Unmute/Stop/End): phone ping to 192.168.9.104 failed and the
  host relay returned 4502. Still untested from that list: real in-car audio routing /
  phone-mic-while-screen-off; audible earcon playback (synth/transition unit-tested only);
  foreground-service background mic on Android 14.

### Verified for Phase 2 — success path (2026-12-18 follow-up, speech server up)

Speech server `ws://192.168.9.104:8765/v1/realtime` reachable (`curl /` → 404 = alive; plugin
status `available:true, speech_server.available:true, drive_turns:true`), echo LLM
`hermes-echo-llm` (192.168.9.5:8790) active. DHU (AA 18.1, SDL X11, `-a 127.0.0.1:5277`; window
`[3206,1479] 1267x684`, SDL X11 window 1901x1026; input via `xdotool --window $WID`), phone
`adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`.

- **State progression captured** with a 0.12 s `grim` loop (`~/.hermes/cache/scratch/seq/f00..f25_*.png`)
  after tapping Voice tab → **Voice controls (Local Live)**:
  **Thinking… / "Setting up the speech server…"** with Mute/End at +0.31 s (`aa_voice_thinking.png`)
  → **Listening… / "Speak now — phone mic, audio on the car speakers"** with Mute/End at +0.54 s
  (`aa_voice_listening.png`) → **Speaking… / "Hermes is answering — tap Stop to interrupt"** with
  Stop/End at +0.79 s (`aa_voice_speaking.png`) → back to **Listening…** at +1.51 s
  (`aa_voice_listening_after_speaking.png`). Server side: `Client connected to pipeline 0
  (session …)` → `Session configuration updated` → LLM dispatch to echo LLM (HTTP 200) →
  `ASSISTANT: Hi, I'm listening.` TTS 1.32 s → `Response done (status=completed)`.
- **Controls exercised:**
  - **Mute** → **Ready (muted) / "Microphone muted — tap Unmute to talk"** with Unmute/End
    (`aa_voice_muted.png`); **Unmute** → **Listening…** with Mute/End (`aa_voice_unmuted.png`).
  - **Stop** while **Speaking…** (`aa_voice_stop_before.png`) → state returns to **Listening…**
    (`aa_voice_after_stop.png`); speech server logged `Response cancelled, listening re-enabled`
    (16:23:24.042Z); call stays active (`in_call:true`).
  - **End** → call ends: plugin status `in_call:false`, logcat `abandonAudioFocus()` for app
    pid 25229, screen pops to the Voice tab (`aa_voice_after_end.png`).
  - **Ready / Listen / Browse** (`aa_voice_ready.png`): Ready row + Listen + Browse; tapping
    **Browse** popped back to the Voice tab (`aa_voice_browse.png`).
- **Real Local Live drive_turns loop:** during the call the phone mic picked up the TTS greeting;
  the speech server transcribed it (`Transcription completed: chars=14`) and drove a Hermes turn
  through the plugin: gateway log `inbound message: platform=local … msg="I'm listening."` (11:23:01)
  → Hermes reply "Standing by, Alpha. …" streamed back and TTS'd (`ASSISTANT: synthesizing...Standing
  by, Alpha.`), then a second mic turn `In this I` (11:23:12) → "That came through cut off, Alpha —
  just In this I and nothing after it." Phone chat screenshots show both user/assistant turns
  (`phone_now.png`, `phone_after_close.png`); plugin status was `in_call:true` while in the call
  and `false` after End/Browse cleanup (checked at 11:22, 11:23, 11:24).
- **Audio focus (live logcat):** `requestAudioFocus()` from uid/pid 10754/25229 with
  `USAGE_MEDIA/CONTENT_TYPE_SPEECH` on each car-initiated start (11:22:00, 11:22:58, 11:23:22),
  `CAR.AUDIO.FOCUS` sent `AUDIO_FOCUS_GAIN_TRANSIENT` to the HU and got `GAIN_TRANSIENT` back;
  `abandonAudioFocus()` on End / phone close (11:22:37, 11:23:17, 11:24:06). Playback AudioTrack
  started `CHANNEL_OUT_MONO`, 24000 Hz, `USAGE_MEDIA/CONTENT_TYPE_SPEECH`.
- **Earcons:** `CarEarcons` synth + transition remain unit-tested only; **no earcon AudioTrack
  fired** during this run (logcat shows no app `USAGE_ASSISTANCE_SONIFICATION`/44100 Hz track).
  Reason from code: `carVoiceStateOf` only yields THINKING when `starting || !ready`, and
  `ready` is only cleared in `stopLocalLive` (→ READY), so a mid-call turn goes
  LISTENING → SPEAKING directly and the `LISTENING → THINKING` `SENT` earcon transition is never
  reached in the current flow. Audible output not verifiable remotely in any case.
- **Known quirk observed (not fixed here):** opening the phone's Local Live screen while a car
  call is active (`am start -a app.hermesconduit.OPEN_LOCAL_LIVE`) calls `openLocalLive()`, which
  resets `localLive` to a fresh `LocalLiveUi(show=true, …)`: the car screen then flips to
  **Ready / Listen / Browse** while the plugin still reports `in_call:true` (phone screen shows
  "Another Local Live call is already open on this Hermes profile."). This was the path used to
  reach the Ready screen on the car; the phone screen's back arrow (`closeLocalLive` →
  `stopLocalLive`) closed the dangling socket (`in_call:false`) and released audio focus.
- **Remaining untested:** on-car audio routing (DHU has no car speakers) and real phone-mic
  speech (turns above came from the phone mic picking up TTS playback); phone-mic while the
  phone screen is off / Android 14 foreground-service microphone; audible earcons;
  "Listen on Android Auto" auto-start with the speech server up (the auto-start trigger itself
  was verified via the Error path in the earlier run); AAXLU/real-car projection.


## Android Auto Phase 3 — Telecom "Call Hermes", CALLING category, media browse fallback

Contract: `docs/CONTRACT_ANDROID_AUTO.md` §3.5/§3.7, §4 Phase 3. No new `ConduitUiState` top-level
fields (constructor slot count unchanged: 3 ctors incl. default/synthetic). No vehicle-module edits.

- **API choice — Jetpack Telecom `androidx.core:core-telecom:1.0.1`** (stable, not alpha02):
  resolves from Google Maven with `minCompileSdk=34`, `minAndroidGradlePluginVersion=8.1.1` —
  fits our `compileSdk 34` / AGP 8.5.2. `1.1.0` requires `compileSdk 36` + AGP 8.9.1 (not usable);
  `1.0.0-alpha02` also resolves but 1.0.1 is stable with the same API. On Android 14 it uses the
  platform transactional `TelecomManager.addCall` path (`CallControl`); API 26–33 fall back to the
  library's legacy `ConnectionService` (`JetpackConnectionService`, merged from the AAR manifest).
  Chosen over a hand-rolled `ConnectionService` because it builds cleanly, handles phone-account
  registration + both API paths, and exposes mute/hold callbacks. Manifest adds
  `MANAGE_OWN_CALLS`, `MODIFY_AUDIO_SETTINGS`, `FOREGROUND_SERVICE_PHONE_CALL` (the AAR also merges
  `BLUETOOTH_CONNECT`, `JetpackConnectionService`, `MuteStateReceiver`).
- **`call/CallSession.kt`** (new, pure Kotlin): state machine `CallState { DISCONNECTED, CONNECTING,
  ACTIVE }`; `start()` (→ CONNECTING + `onVoiceStart`), `activate()` (CONNECTING → ACTIVE),
  `setMuted`/`toggleMute` (effective mute = user mute OR held; emits `onMuteChanged` only on
  change), `setHeld(true/false)` (Telecom `onSetInactive`/`onSetActive` pauses mic and restores the
  user mute on unhold), `end()` (idempotent → DISCONNECTED + `onVoiceStop`, clears mute/hold).
- **`call/HermesCalls.kt`** (new): singleton + `state: StateFlow<CallState>` / `muted: StateFlow<Boolean>`.
  `placeCall(ctx)`: acquires the VM through `CarAutoBridge.acquire`, builds `CallSession`
  (`onVoiceStart` → `vm.startLocalLiveForTelecom()`, `onVoiceStop` → `CarAutoBridge.stopLocalLive`,
  `onMuteChanged` → `vm.setLocalLiveMuted`), sets `audioManager.mode = MODE_IN_COMMUNICATION`
  (saved/restored), starts `HermesCallService`, then `CallsManager.registerAppWithTelecom(
  CAPABILITY_BASELINE)` once and `addCall(CallAttributesCompat("Hermes", sip:hermes,
  DIRECTION_OUTGOING, CALL_TYPE_AUDIO_CALL, 0), onAnswer, onDisconnect, onSetActive, onSetInactive,
  block)`. The `CallControlScope` block runs `setActive()` (call → ACTIVE) and collects
  `isMuted` → `CallSession.setMuted` (Telecom/AA in-call mute → Local Live mute); `onAnswer` /
  `onSetActive` activate the session, `onSetInactive` holds, `onDisconnect` ends Local Live.
  `hangUp()` calls `scope.disconnect(DisconnectCause(LOCAL))` (or flags pending if the call is still
  being added); `cleanup` in the addCall `finally` ends the session, stops the FGS, cancels
  notification 1004, restores audio mode and resets state. Coroutines launched inside the block run
  on the object's own scope (addCall's `coroutineScope` would otherwise wait on infinite `isMuted`
  collection); canceled in cleanup.
- **`call/HermesCallService.kt`** (new): `service foregroundServiceType="phoneCall"`, `startForeground`
  with `Notification.CallStyle.forOngoingCall(Person("Hermes"), hangUpPendingIntent)` (channel
  `hermes_call`, id 1004; plain notification + Hang up action on API <31). Required on API 34:
  posting CallStyle via `NotificationManager.notify` without an FGS fails ("CallStyle notifications
  must be for a foreground service or user initated job or use a fullScreenIntent") — verified
  before the fix. Hang-up PendingIntent → `CallActionReceiver`.
- **`call/CallActionReceiver.kt`** (new, `exported=false`): `ACTION_HANGUP` → `HermesCalls.hangUp`;
  `ACTION_PLACE` (`app.hermesconduit.CALL_PLACE`, internal test hook).
- **`ConduitViewModel.kt`**: `setLocalLiveMuted(Boolean)` (absolute mute for Telecom; mic flag +
  `localLive.muted`; `toggleLocalLiveMute` delegates to it); `startLocalLiveForTelecom()` +
  `localLiveTelecomCall` flag: starts Local Live without the separate `AUDIOFOCUS_GAIN_TRANSIENT`
  car-media focus request and without treating `AUDIOFOCUS_LOSS` as a call stop — Telecom owns the
  call's audio focus/route, and in the first live run our own focus request was abandoned 83 ms
  later when Telecom took focus, killing local voice. Pending status path preserves the flag;
  `stopLocalLive` resets it. Existing phone/car Local Live paths unchanged.
- **Manifest**: `<category android:name="androidx.car.app.category.CALLING" />` added to the same
  `ConduitCarAppService` intent filter as `MESSAGING` (docs require both in one filter for apps
  supporting both); `CallActionReceiver`; `HermesCallService` (phoneCall);
  `HermesMediaBrowserService` (`exported=true`, `android.media.browse.MediaBrowserService` filter);
  permissions above.
- **`ui/ConduitApp.kt`**: Settings → Android Auto gains **Call Hermes (Telecom test)** row: status
  (Placing… / Call active [· muted]) + Call / Hang up button, collecting `HermesCalls.state` /
  `muted` (no new `ConduitUiState` fields).
- **`car/CarHomeScreen.kt`**: Talk screen gains a **Call Hermes** row (place / hang up, status from
  `HermesCalls`, observed via `Screen.lifecycleScope` → `invalidate()`); subtitle notes car mic /
  Local Live availability.
- **`car/HermesMediaBrowserService.kt`** (new, media fallback §3.7): `MediaBrowserServiceCompat` +
  `MediaSessionCompat`. `onGetRoot` → `hermes_chats` ("Hermes chats"); children = browsable chat
  items from `state.sessions` (up to 50, title + preview); chat children = playable replies — up to
  20 non-streaming assistant messages of the chat currently open on the phone, otherwise one
  playable `:latest` item from the session preview. IDs are cached with their text/description in
  service memory (rebuilt on each browse). Own `TextToSpeech` + `UtteranceProgressListener` drives
  `MediaSessionCompat` PlaybackState (BUFFERING/PLAYING/PAUSED/STOPPED/ERROR) and metadata;
  callback implements onPlay (replay current, else newest reply of the open/first chat),
  onPause/onStop, onPlayFromMediaId, onSkipToNext/Previous across the chat's queue (clamped, no
  wrap). No MediaStyle notification; not a voice-call replacement.
- **`automotive_app_desc.xml`**: added `<uses name="media" />` (notification + template retained).
- **`app/src/test/.../call/CallSessionTest.kt`** (new): 5 JVM tests — lifecycle
  disconnected→connecting→active→disconnected + idempotence, activate requires connecting, mute
  toggle/idempotence (and ignored when disconnected), hold mutes mic and restores user mute, end
  clears mute and a new call restarts unmuted voice.
- **Phase 2 deferral status (part C)**: `ConversationScreen` already implements
  `ConversationCallback.onTextReply` → `sendQuickReplyToSession` and `onMarkAsRead` →
  `CarAutoBridge.markConversationRead` (cancels the ReplyReceiver notification); **Choose a chat
  first** reorder already lands on Chats in `CarHomeScreen`; shortcut tap-from-car submits
  `sendCarPrompt` to the open/new chat (no `speakWithSpeechServer` reply read-aloud) — still
  deferred.
- **Verified live 2026-12-18 (phone `adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`, Android 14,
  before the owner's live-AA hold)**: build green, `:app:testDebugUnitTest` green (18 tests:
  CallSession 5, Voice 5, Vehicle 4, PhoneSync 4), `install -r`, perms
  MANAGE_OWN_CALLS/MODIFY_AUDIO_SETTINGS/FOREGROUND_SERVICE_PHONE_CALL granted, no FATAL.
  Settings → Android Auto → **Call** → `dumpsys telecom`: outgoing self-managed call ACTIVE
  (`tpac=ComponentInfo{app.hermesconduit/app.hermesconduit}`, `prop=[ self_mng]`, voip=true,
  `GAINED_FGS_DELEGATION`), phone account `Capabilities: SelfManaged TransactOps` with
  `isCoreTelecomAccount`; `dumpsys activity services`: `HermesCallService isForeground=true
  foregroundId=1004 types=00000004` (PHONE_CALL); notification id 1004 channel `hermes_call`
  category=call actions=1; Telecom requested `USAGE_VOICE_COMMUNICATION` focus; Local Live started
  (AudioTrack started 24 kHz `USAGE_MEDIA/CONTENT_TYPE_SPEECH`; no `requestAudioFocus` from our
  app, no early abandon); Logcat `ConduitCall: setActive result=CallControlResult(Success)`;
  `mode (internal) = NORMAL` after Hang up (was MODE_IN_COMMUNICATION during call), Telecom
  `mCalls` empty, HermesCallService gone, notification only in archive, `ConduitCall: call cleaned
  up`; no FATAL. After install the device channel UI line read "Channel: Waiting for ops · id
  1698da5bf17b5155 · root".
- **Not verified live**: AA in-call UI on real car / DHU (`CALLING` listing + system in-call
  UI); DHU connected (AA launcher, Hermes icon visible in app grid) but app-open tap and
  calling/media UI were not exercised before the owner's live-AA hold; Telecom/AA mute →
  `isMuted` → Local Live mute (unit-tested only; no in-call mute surface on the phone); car mic
  via HFP, actual in-car audio route, `MODE_IN_COMMUNICATION` on real BT/HFP; media
  `MediaBrowserService` binding/browse/TTS playback (service declared in `dumpsys package` only);
  API 26–33 legacy ConnectionService path (phone is Android 14); `onAnswer`/`onSetActive`/
  `onSetInactive` remote-surface paths (implemented, not fired).
- **Deferred (not in this slice)**: templated CALLING listing beyond the home/Talk rows (AA's
  system in-call UI comes from Telecom; no contacts/call-log template); `/calls*` client work from
  `CONTRACT_VOICE.md:64-74` (Call Hermes is a Local Live voice call, not a Hermes telephony call);
  media browse for chats not open on the phone exposes only one preview item; media session has no
  notification / no auto-advance; mute from Local Live UI is not echoed back to Telecom (core-
  telecom 1.0.1 has no setMute call); shortcut tap-from-car reply read-aloud.

## Head-unit Vehicle Module v0 (Q91 radio canbox capture)

New standalone Gradle project `vehicle-module/` (Java, no deps; package `app.hermesconduit.vehicle`,
minSdk 26 / targetSdk 29 / compileSdk 34) — read-only canbox capture + `vehicle` device-channel ops,
per `docs/HEADUNIT_VEHICLE_MODULE.md` §12. Plugin: `device_tool.py` `op: "vehicle"` with
`action: status|read|can_monitor`, optional `limit` (1..200, default 40) and `enable` (bool, for
can_monitor), gated on the device's `vehicle` cap; `device-vehicle` added to
`dashboard/api/capabilities.py` + `tests/test_capabilities.py`; tests in
`tests/test_device_channel.py` (schema, cap refusal, round-trip args, truncation, bad args).
Wire request shape: op `vehicle`, args `{action, limit?, enable?}`; the APK also accepts
`vehicle.status` / `vehicle.read` / `vehicle.can_monitor` op names.

APK pieces (`vehicle-module/app/src/main/java/app/hermesconduit/vehicle/`):
- `CanboxParser` — `2E | b1 | len | payload[len] | checksum`, checksum `~(b1+len+sum(payload)) & 0xff`,
  max 100 bytes (matches `CanbusSerial.canbox_rx_uart()` smali). 5 unit tests
  (`./gradlew --offline :app:assembleDebug :app:testDebugUnitTest`).
- `CanState` — 200-frame ring, per-type counts/last hex, supplemental counters, persisted
  `filesDir/last_frames.txt`, `statusText` / `readText` / `canMonitorText`.
- `VehicleService` — foreground service, runtime receiver (API 27 old `registerReceiver(receiver, filter)`
  with priority 1000) for `xy.auto.canbus.RX_DATA_CON` (`KEY_RXDATA`), `RX_AIR_CON` (`KEY_DATA`/`KEY_USER`),
  `RX_OUTTEMP_CON` (`KEY_OUTTEMPDATA`), `canbus.intent.action.key` (`canbus_key`),
  `canbus.intent.action.cmd` (`mcu_cmd`); long-poll loop (`/api/plugins/conduit_push/device/next`,
  `caps=vehicle`, device id prefs default `q91-headunit`, name `Q91 Head Unit`) + `/auth/password-login`
  cookie login; `status` reads com.xygala.canbus PackageInfo + `canbus_str` (Settings.System then
  `settings get system` via shell), maps `Jeep Cherokee` → protocol `2008004 (0x1ea3c4)`.
- `MainActivity` — base URL / username / password / device id / enable + Save+Start / Stop / Inject test
  frame; accepts `am start` extras `url|base_url`, `user|username`, `pass|password`, `device_id`,
  `--ez autostart true`, `--ez selftest true` (loaded after prefs so extras win, saved to prefs).
- `SelfTestReceiver` — exported debug receiver: `am broadcast -a app.hermesconduit.vehicle.SELFTEST
  -p app.hermesconduit.vehicle [--es hex <frame>]` self-broadcasts `RX_DATA_CON` `KEY_RXDATA` to prove
  the parse path (default frame `2e 21 02 00 00 dc`).

Verified live 2026-12-18 on the Q91 radio (`adb -s 192.168.10.185:5555`, `am start ... --ez autostart true`):
installed, foreground service up, `ARMED receivers=5`, `/device/state` shows `q91-headunit`
`online:true`, `model:Q91-V2-A5-CPL`, `caps:["vehicle"]`; direct-import device_tool calls returned
status (`com.xygala.canbus version=9.13.0 (versionCode=913)`, `canbus_str=XINPU-Jeep Cherokee--V9.13.0--disconnect`,
`profile=XINPU-Jeep Cherokee`, `protocol_id=2008004 (0x1ea3c4)`, `canbox_connected=false`,
`frames_total=0`, `last_frame_age_s=none`), read (`no frames — canbox not connected`), can_monitor
on/off, and after SELFTEST read returned `type=0x21 n=1 last=2e21020000dc` + recent line (service was
then force-stopped/restarted with autostart to reset state; monitor default on). No real canbox frames
exist on the bench (`--disconnect`); mapping `byte[1]` types to signals waits for a canbox capture.
Not verified: live canbox traffic, boot persistence (service starts only via app Start/autostart; no
BOOT_COMPLETED receiver), battery/reboot behavior. Gateway was NOT restarted (reload needed to expose
`op: vehicle` in the Hermes tool schema); the new plugin code is locally committed only.

**Live in-car (2026-12-18)**: with the radio back in the Jeep and running, the canbox emits event-driven
frames on `RX_DATA_CON` (door open/close → `2e 24 02 41 00 98`, closed → `2e 24 02 01 00 d8`). Decoder
`CanSignals` maps type `0x24` payload[0] → doors (0x40 FL, 0x80 FR, 0x10 RL, 0x20 RR, 0x08 BACK,
0x04 BACK2) from `CanbusDoor.RxData :sswitch_3c`; `readText()` adds a `doors=` line. `canbox_connected`
now follows only the `canbus_str` suffix (frames are event-driven). Nothing arrives on ttyMT2/3 while
parked: the framework's `com.mediatek.server.CanbusMonitor` (`mediatek-services.vdex`) owns the serial
and hands bytes to the app via `ICanbusInterface.onResult` → `canbusRxCmd()` → `sendPduses()`.

## Phone sync v1 (Android side of the sealed /phone/* routes)

Implemented the first Android slice of the conduit_push phone-data contract (`docs/PHONE_AGENT_STUDY.md` §2.1/Phase 2; host source of truth `~/.hermes/plugins/conduit_push/phone_store.py` + `dashboard/api/phone_data.py`; iOS reference `~/src/hermes-conduit/Conduit/Phone/`).

- **Crypto (`phone/PhoneSyncCrypto.kt`)**: pure-Kotlin X25519 (Montgomery ladder, RFC 7748 vector + host `sealing.py` vector unit-tested in `PhoneSyncCryptoTest`), HKDF-SHA256, **ChaCha20-Poly1305** (JCA; the host uses ChaCha20-Poly1305, not AES-GCM), base64url, AAD `conduit-phone/1` binding `kid/dev/batch` (ingest) and `op/kid/dev/call` (exchange request/answer). One agreement at `POST /phone/key`, three HKDF keys (ingest, exchange request, exchange answer). Keyring persisted in Keystore-backed `conduit_secure` (`phone_sync_keyring`), sync bookkeeping in plain prefs (`phone_sync_state`).
- **Sources (`phone/PhoneSyncSources.kt`)**: calendars (`CalendarContract.Calendars`, hashed `c_…` ids), events from `Instances` (past 7 days → next 61 days, hashed `e_…` per occurrence, availability/status/recurring/location), contacts (`ContactsContract` phones/emails/organization/birthday, hashed `p_…`, ≤200), status (battery 0..1, charging, low_power, network, audio_route, carplay=false, activity=unknown), alarms (`AlarmManager.nextAlarmClock` as id `next` + alarms Hermes set). Applies `add_event`/`update_event`/`delete_event` via CalendarContract (insert/update/delete, optional reminders, writable-calendar checks) and `set_alarm`/`set_timer`/`cancel_alarm` via AlarmClock intents (cancel uses `ACTION_DISMISS_ALARM` only when the tracked alarm is the next alarm and verifies it changed). Unsupported kinds report `failed` with a note.
- **Engine (`phone/PhoneSyncEngine.kt`)**: `object PhoneSync` run from `HermesConnectionService` while Settings → Phone sync is on; `GET /phone/status` → register key if needed → sealed `POST /phone/ingest` (diff batches, 24 h full sync, 15 min status refresh, batch_id/sent_at/time_zone/sharing envelope `v:1`) → sealed `POST /phone/exchange` (op `changes`, reports outcomes, applies host changes, loops to report results, max 6 rounds). Syncs on service start, every 10 min, on app foreground / Sync now, 30 s backoff on errors, 5 min pause on 404/405 (plugin missing), re-registers on 409 key refusal.
- **Settings (`ui/ConduitApp.kt` → Phone sync section, state in `ExtrasPanelsUi`, no new `ConduitUiState` fields — 211/255 constructor slots)**: master switch "Share phone data with Hermes" (default off), Grant permissions button (READ/WRITE_CALENDAR, READ_CONTACTS, READ_PHONE_STATE), permission line, status/last sync/batches/counts/last error, Sync now. Manifest adds those permissions + `com.android.alarm.permission.SET_ALARM`.
- **Wire keys implemented**: sharing (calendar full / calendar_read_only when no WRITE_CALENDAR, details false, status true, alarms true, contacts true when granted, reminders/focus/shortcuts/photos/turn_status/contacts_edit false, past_days 7, future_days 60), `calendars`, `events {full,from,to,upsert,delete}`, `status`, `alarms`, `contacts`, `batch_id`/`sent_at`/`time_zone`/`sharing`; exchange results `{id,outcome,item_id,note}` and change kinds `add_event/update_event/delete_event/set_alarm/set_timer/cancel_alarm` applied.
- **Deferred**: reminders, contact add/update/delete changes, shortcuts, photos, health, Focus, turn_status, voice reads.
- **Verified live 2026-12-18** (moto g stylus 5G, Android 14, device `1698da5bf17b5155`, phone left with switch ON and permissions granted): unit tests (4 crypto vectors) pass; `assembleDebug` green; installed, no FATAL; first batch ingested: host `/phone/status` `counts {events:12, calendars:15, contacts:82, alarms:1}`, kid `7c85635f29d99ce09104221cdf18b78c`, generation `f3ca71ab46f2a9fa`; sqlite `~/.hermes/conduit-phone.sqlite3` has 12 events / 15 calendars / 82 contacts / status (battery 0.86 charging, wifi, speaker) / next alarm `2026-12-18T14:30:00-05:00`; queued host `add_event` "Hermes sync test" (Family/primary calendar) → phone applied, item_id `e_xzTdjziKakFEuR72Le7TWC`, event appeared in CalendarContract + host sqlite after next sync; queued `delete_event` → phone deleted (no result in provider), host events back to 12, both changes `applied`, unreported empty; UI shows "Sync: Synced", "15 calendars · 12 events · 82 contacts · 1 alarms", batches 3. No plugin edits, no gateway restart.

## iOS Conduit theme alignment (palette, shapes, backdrop, accent picker)

Reference: `docs/IOS_UI_REFERENCE.md` (exact token tables from `~/src/hermes-conduit/Conduit/Theme.swift`, typography, radii, screen sketches) + `docs/ui-reference/` (15 real App Store screenshots at full res + `.smoke` simulator captures + README webhooks, provenance in its `README.md`).

- **Why source and not a VM build**: the macOS VM (`docker-osx`, Catalina 10.15.7) booted and ssh'd fine, but has no Xcode/CLT (`xcode-select: error: no developer tools were found at '/Applications/Xcode.app'`), no xcodegen, no committed `.xcodeproj`, and Catalina caps at Xcode 12.4 / iOS 14 SDK vs. the project's iOS 18.0 target. Docker Hub has no newer `sickcodes/docker-osx` tags (`manifest inspect` → no such manifest for ventura/sonoma/monterey/sequoia), so a fresh image + Xcode 16 was judged not practical. Full error text and verdict in `docs/IOS_UI_REFERENCE.md` §8.
- **`ui/ConduitTheme.kt`** (new): `ConduitAccentChoice` — amber/blue/green/teal/purple/pink with the exact iOS light/dark accent + soft sRGB literals (amber default `#8C5E21` light / `#E0AB47` dark); `ConduitColors` — `Attention`, `Success`, `Scheduled`, `Voice`, `Aura #6194FA`, backdrop `#0B0D12`/`#F0F2FA`, iOS system red, surface/outline ramp; `conduitColorScheme(dark, choice)` — M3 `ColorScheme`: `primary`=accent with `onPrimary`=WCAG `markColor` (black on amber dark, white on amber light), `primaryContainer`=light-mode accent (sent bubble, white text, iOS rule in both modes), `secondary`=accentSoft, `secondaryContainer`=assistant bubble card, `surfaceVariant`=tool/system cards, `tertiary`=voice violet, `background`=Transparent, `surface`+`surfaceContainer*` ramp; `ConduitTypography` (SF sizes on Roboto: 22/16/15/16/15/13sp for title/body/labels, SemiBold titles), `ConduitShapes` (8/12/16/20/28dp); `ConduitBackdrop(dark, accent)` — base + 5 % light wash + warm accent radial glow top-left (0.20 dark/0.24 light) + blue aura bottom-right (0.14/0.10) + 0.18 black bottom shade, iOS `ConduitBackdrop` constants.
- **`ui/Appearance.kt`**: added `accentChoice` `mutableStateOf` alongside `dynamicColor` (still process-wide, `ConduitUiState` untouched — slot count unchanged). `ConnectionStore.accentChoice` (`accent_choice` pref, default `"amber"`); `ConduitViewModel.init` seeds it.
- **`ui/ConduitApp.kt`**: scheme = Material You dynamic schemes when `Appearance.dynamicColor` on (API 31+), else `conduitColorScheme(dark, Appearance.accentChoice)`; `MaterialTheme(colorScheme, typography = ConduitTypography, shapes = ConduitShapes)`; root `ConduitBackdrop` wrapping transparent `Surface` (Scaffolds default to `background` → backdrop shows through every screen; bar `surface` stays opaque); root `SideEffect` sets status/navigation bar colors to the backdrop base + light/dark icons (was a white strip in dark mode); Sessions FAB = `CircleShape` with `primary`/`onPrimary` (iOS gold circle); Settings → Appearance adds the 6-swatch **Accent colour** row (32dp circles, check in `markColor`, caption notes Material You overrides it) persisted to `ConnectionStore`.
- **Verified live 2026-12-18** on moto g stylus 5G (Android 14, `adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`, 3-button nav): `:app:assembleDebug` + `:app:testDebugUnitTest` green; APK installed (`adb install -r`), launched `MainActivity`, no FATAL/crash buffer entries; Chats list renders the dark backdrop with amber glow top-left, gold FAB/accents, dark status bar; Settings shows the swatch row with Amber selected; tapping Blue re-themed switches/checks/glow live and persisted `accent_choice=blue`, then reverted to Amber (`Selected: Amber`). Radio (192.168.10.185) untouched; gateway not restarted; phone not rebooted.
