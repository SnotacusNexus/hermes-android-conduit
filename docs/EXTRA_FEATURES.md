# Extra Features — ranked backlog after iOS parity

What to build on Android once the iOS feature set is done. Three buckets:

- **A. iOS parity leftovers** — features the iOS app has that Android has not ported or explicitly deferred (evidence: `ROADMAP.md` unchecked boxes, `AGENT.md` "Deferred / Not implemented" notes, iOS `README.md` Features).
- **B. Plugin capabilities not surfaced** — routes in `conduit_push` v0.290.2 (`GET /capabilities` → 188 ids; `dashboard/api/*.py` route decorators) with no Android caller yet. Android currently references ~60 of the 188.
- **C. Android-native extras** — things iOS cannot do or does differently (widgets beyond one tile, Quick Settings, share targets, notification actions, app shortcuts, fold/tablet layouts, Dynamic Color, Android Auto, phone data via Android APIs).

Scale: **Effort** S ≈ <1 day, M ≈ 1–3 days, L ≈ 3+ days. **Value** high / med / low.
File hints are relative to `app/src/main/java/app/hermesconduit/` unless noted.

---

## Top 15 — do next

| # | Feature | Bucket | Effort | Value | One-line why |
|---|---------|--------|--------|-------|--------------|
| 1 | Notification actions: Approve/Reject + clarify answer from the shade, quick-reply to any recent chat | C (also iOS parity) | M | high | iOS's headline convenience; `HermesConnectionService` + `ReplyReceiver` + `hermes_events` channel already exist, plugin has `POST /waiting/approval` (`approval-push-answers`) |
| 2 | Home-screen widgets: Bots faces, Pulse (Done / Not now), Inbox unread, Plan limits | C (iOS parity) | M–L | high | iOS ships all four (`README.md` widgets); `HermesWidgetProvider` + `res/xml/widget_hermes_info.xml` is the template — just needs per-widget providers + appwidget configs |
| 3 | Math (LaTeX) and Mermaid in Markdown | A | M | high | largest visible chat gap vs iOS (`ROADMAP.md` "deferred: needs a rendering engine"); `ui/Markdown.kt` is the single insertion point |
| 4 | Multi-decision review sheet with notes (and `::conduit-board` line placement / desktop-board fallback, `::page` directives) | A | M | high | iOS review cards let you mark several Approve/Change/Skip with notes per round; Android only has single-decision quick picks (`AGENT.md` Cards deferrals) |
| 5 | Tablet / foldable two-pane chat list + chat, hardware-keyboard shortcuts | C (iOS has iPad split) | M | med-high | Compose adaptive ListDetail is cheap here; no phone-only assumption in `ConduitApp.kt` router yet (single screen stack) |
| 6 | Git write actions in Workspace (init/stage/unstage/discard/commit/switch/pull/push/fetch) | A | S | high | `POST /workspace/git/{action}` and `ConduitSurfaces` git client exist; UI is read-only today (`AGENT.md` Surfaces deferral) |
| 7 | Pulse settings beyond on/off (report times, brief time, quiet, night hours, budgets, model picker, backfill) + `/pulse/followups` | A | S–M | high | `ConduitViewModel.pulseUpdate` already PUTs any `PUT /pulse` key; only the UI is missing (`AGENT.md` Pulse deferrals) |
| 8 | Image mosaic + swipeable viewer + save/share | A | S–M | med | iOS draws images as one mosaic and swipes/share/saves; Android shows single thumbnails (`ROADMAP.md` unchecked) |
| 9 | Share-to-Conduit for images/files/PDF + paste clipboard image as attachment | A + C | S + S | med | manifest only accepts `ACTION_SEND text/plain` today (`AndroidManifest.xml`); paste-to-attachment is an explicit `ROADMAP.md` deferral |
| 10 | Feeds admin: listener enable/port/bind, rotate token, severity filter + `q` search, feed settings sheet | A/B | S | med | routes exist (`GET/PUT /feeds/listener`, `POST /feeds/{id}/rotate`, `feeds.py`); `Inbox.kt` only creates/deletes/pins/mutes |
| 11 | Classic speak socket (`?mode=speak`) + Local Live deferred bits (agent mode, greeting-on-ready, cards on call, `answers_alone`) | A | M | med | `CONTRACT_VOICE.md` §3.5 / `AGENT.md` voice deferral; speech server is live on this host (`docs/SPEECH_SERVER.md`) |
| 12 | Live Pages: `window.hermes.storage` JS bridge, page-data editing UI, presentations (`present-v1`, Present slides) | A/B | M | med | client methods exist in `ConduitSurfaces`/`ConduitViewModel`; data routes `GET/PUT /pages/{id}/data/{key}` and `present-v1` cap are unused |
| 13 | Bots advanced: edit/duplicate bot, avatar upload, workstream actions + settings, holds/policy edit, live-steps "replying" status | A/B | M–L | med | routes exist (`profiles.*` RPC, `/workstreams/{ref}/{action}`, `/workstreams/settings`, `/directory/holds/*`, `/directory/policy`); `ui/Bots.kt` overview is read-only |
| 14 | Kanban live events WebSocket + advanced actions (board create/edit/archive, task attachments, worker log, reclaim/reassign) | A/B | M | med | `HermesApi.wsPathUrl` was added for `/api/plugins/kanban/events`; polling 8s/4s is the stopgap (`AGENT.md` Tasks deferral) |
| 15 | Security hygiene: EncryptedSharedPreferences + biometric app lock | A/C | S | med | token/password sit in plain SharedPreferences (`ConnectionStore.kt` TODO, `AGENT.md` gotchas); iOS has Face ID + Keychain |

---

## A. iOS parity leftovers (missing or deferred)

### A1. Chat rendering
| Feature | Effort | Value | Evidence / where |
|---|---|---|---|
| Math (LaTeX `$…$`, `\\(…\\)`, `$$…$$`, `\\[…\\]`) | M | high | `ROADMAP.md:24`; `ui/Markdown.kt` |
| Mermaid diagrams | M | high | `ROADMAP.md:24`; same — WebView or Mermaid-ink/JS bridge |
| Interact-in-place `::preview` (up to 900 pts, tap Interact, foot fade) | M | med | iOS README Chat; Android `PreviewDialog` is open-only (`ui/ConduitApp.kt:1879`) |
| Inline HTML in replies (`<details>`, `<mark>`, `<kbd>`, styled `<span>`) | M | low–med | iOS README Chat; `ui/Markdown.kt` |
| Quote a message / react to message | S–M | med | absent in `ui/ConduitApp.kt`; reactions plugin route exists (`reactions.py`) |
| Cost ($) per session | — | — | blocked: `session.stats` has no cost field (`ROADMAP.md:40`); plugin `/sessions/usage` does return cost and is wired in Usage dialog, so drop or relabel the roadmap item |
| Image mosaic, swipe gallery, thumbnail strip/grid, pinch-zoom, save/share | S–M | med | `ROADMAP.md:37`; `ImageViewerDialog` (`ui/ConduitApp.kt:2330`) is single-image, no zoom/share/save |
| Paste-to-attachment (clipboard image → attachment) | S | med | `ROADMAP.md:35`; composer uses `LocalClipboardManager` for text only (`ui/ConduitApp.kt:1069`) |
| Attach video recorded on the spot; drag-drop (desktop) | S / n/a | low | iOS README; Android has photo+camera+audio+file only |

### A2. Cards / boards / reviews
| Feature | Effort | Value | Evidence / where |
|---|---|---|---|
| Multi-decision review sheet with per-decision notes | M | high | `AGENT.md:230`; `ui/Cards.kt` review section |
| `::conduit-board{id=cb-…}` line placement + desktop-board fallback | M | med | `AGENT.md:229`; `GET /boards/desktop`, `POST /boards/desktop/seen` unused |
| Group-room boards | S–M | low | `AGENT.md:230`; `GET /boards/rooms` (`boards.py`) unused |
| `::page` directives in message text (card placement) | S | med | `AGENT.md:230`; `parsePageDirective` exists (`model/Surfaces.kt`) but only the button renders |

### A3. Surfaces (artifacts / pages / workspace / terminals)
| Feature | Effort | Value | Evidence / where |
|---|---|---|---|
| Host dev-server workspace preview (`/workspace/preview/…`, `X-Conduit-Page-Headers`) | M | med | `AGENT.md:271-272`; `workspace_preview.py` / cap `workspace-preview` |
| Git write actions | S | high | `AGENT.md:273`; `POST /workspace/git/{action}` (`source_control.py`) |
| Artifact audio/video playback, streaming download >16 MB, `/api/media` fallback | M | med | `AGENT.md:274-276`; caps `artifact-video-audio` |
| Live Page JS storage bridge + page-data editing UI | S–M | med | `AGENT.md:275`; `GET/PUT/DELETE /pages/{id}/data` |
| Live presentations (deck slides / Present slides / Create presentation) | M | med | iOS `README.md` Live Pages; iOS `docs/LIVE_PRESENTATIONS.md`; cap `present-v1` |
| Terminal: real VT emulator, viewport resize, enable/disable settings toggle | M | med | `AGENT.md:277`; `GET/POST /terminals/settings` unused |
| Saved artifacts ("Saved" with notes, host-side copies) | S | low | iOS README Artifacts; pins exist (`artifact-pins`), notes don't |

### A4. Voice / calls
| Feature | Effort | Value | Evidence / where |
|---|---|---|---|
| Live voice providers Gemini Live / Qwen Live / GPT-Live / Grok Live | L | med | `ROADMAP.md:59`; routes `gemini-live/token`, `qwen-live/token`, `gpt-live/session`, `grok-live/socket` (`gemini_qwen_live.py`, `gpt_live.py`, `grok_live.py`); host statuses in `docs/PARITY_PLAN.md:12-15` |
| Call screen with waveform, minimise bar, background audio | M | med | `ROADMAP.md:60`; `ui/LocalLive.kt` is full-screen only |
| Classic speak server (`?mode=speak`) path | S | med | `AGENT.md:321`; `docs/SPEECH_SERVER.md` |
| Local Live agent mode (`conduit.agent`, `conduit.tool.*`, `own_model`) | M | med | `AGENT.md:320`; `local_live_agent.py` caps `local-live-agent` |
| Greeting-on-ready, spoken/visual splitter + cards on call screen | M | low–med | `AGENT.md:321`; `local_live_read_back` cap |
| Voice history (`/voice/sessions`, `/voice/archive`, `/voice/tags`, `/voice/summary`, `/voice/chat-calls`) | M | med | `voice_calls.py`; caps `voice-sessions`, `voice-tags`, `voice-summary`, `voice-chat-calls` |
| "Hermes calls you" (CallKit analogue): watches + rings + ringtone + full-screen incoming call | L | high | `hermes_calls.py` (`/calls`, `/calls/watches`, `/calls/rings`, `/calls/waiting`), caps `hermes-calls`, `call-rings`; needs pairing (`pairing.py`) |
| Voice "what's new in Inbox" during a call (voice-readers) | S–M | low | cap `voice-readers` |
| Read aloud for every reply as it arrives; spoken Stop/End | S | med | `ROADMAP.md`; `ui/Speaker.kt` already shared singleton — add per-reply auto-play toggle |

### A5. Sessions / lists / projects / profiles
| Feature | Effort | Value | Evidence / where |
|---|---|---|---|
| Chat categories, In-progress/Done filters, source filters | M | med | iOS README Chat; `ROADMAP.md:44` "Pin / Done / categories" — Done landed via plugin (`chat-done`), categories are pure client-side+sync |
| Projects: project chats, project page, create from folder, ordering | M | med | `ROADMAP.md:45`; `ProjectsScreen` only lists (`ui/ConduitApp.kt:2346`) |
| Multi-dashboard / profile switching, combined dashboards | L | med-high | `ROADMAP.md:65`; single connection per process |
| Saved chats opening instantly while reconnecting | M | med | iOS README; needs local transcript cache (`data/ConnectionStore.kt`) |
| Model providers connect (paste API keys, OAuth, quota bars), helper models | L | med | iOS README Notifications/control; `media-models.py`, `hermes_update.py`, `helper_models.py` caps; mostly dashboard API work |
| Skills install/hub, connectors/OAuth, plugin catalog with settings, gateway logs | M–L | med | `ROADMAP.md` skills list view only; plugin routes `/plugin-catalog`, `/desktop-plugins`, `/config/unset`, `/media-models/{kind}` |
| Notifications: approve/reject from shade, badge count, per-chat previews, reply-sources / quiet-turns / cron-notifications settings | M | high | iOS parity + native; see Top #1; routes `/notifications/*`, `/cron/notifications`, `/waiting/approval` |
| E2E pairing + device list (`/pair`, `/e2e`, `/e2e/rotate`, `/pair/remove`) | L | med | `docs/PARITY_PLAN.md:52`; required for rings/"Hermes calls you" on relay; Android can rely on its own socket instead |
| Sign-in extras: QR/setup links, Cloudflare Access service token, extra headers, `conduit://connect` | S–M | low–med | iOS README Connecting; `MainActivity.kt` handles intents |
| Localization (14 iOS locales) | M | low | `res/values` only (`app/src/main/res/values`), no `values-*` |
| EncryptedSharedPreferences + biometric lock | S | med | `data/ConnectionStore.kt:8` TODO |

---

## B. Plugin capabilities / route groups not surfaced in Android

Checklist from `GET /api/plugins/conduit_push/capabilities` (188 ids) vs cap strings in `net/*.kt`. Groups Android never calls:

| Route group | Files / cap ids | What it does | Effort | Value |
|---|---|---|---|---|
| `/calls*` (`GET/PUT /calls`, `/calls/rings`, `/calls/waiting`, `/calls/watches*`, `/calls/outcomes`, `/calls/test`, `/calls/presence`) | `hermes_calls.py`; `hermes-calls`, `hermes-call-presence`, `hermes-call-outcomes`, `hermes-call-answers`, `call-rings`, `call-test` | Incoming "Hermes calls you" rings, watched jobs, answer approvals from a call | L | high (with pairing) |
| `/rooms/*` remainder | `linked_rooms.py`, `rooms.py`; `room-links`, `room-own-links`, `room-own-bots`, `room-own-peers`, `room-setup`, `room-looks`, `room-looks-you`, `room-drafts`, `room-chats`, `room-free-busy`, `room-run-work`, `room-boards`, `room-forget`, `room-posts`, `room-identity`, `room-images`, `room-files` | Invite links, room look/persona, drafts, "Ask your agent about this room", free/busy, run-work, group boards, room images. Android has `net/ConduitRooms.kt` + `model/Rooms.kt` uncommitted (copies/approvals/invites/people/choices/leave); UI not wired yet | M–L | med |
| `/pulse` remainder (`/pulse/followups`, `/pulse/backfill`, settings keys) | `pulse.py`; `pulse_model`, `pulse_nudge`, `pulse_quiet`, `pulse_hours`, `pulse_dates`, `pulse_private`, `pulse_where`, `pulse_look(s)`, `pulse_spots`, `pulse_profile_exclusions`, `pulse_card_why`, `pulse_inbox`, `pulse_next`, `pulse_found_actions`, `pulse_daily_brief`, `pulse_note`) | Full settings tab, followups list, backfill estimate/start/pause, richer card shapes | S–M | high (UI absent, `pulseUpdate` already supports keys) |
| `/feeds/listener`, `/feeds/{id}/rotate`, PATCH feed settings, report `severity`/`q` filters | `feeds.py`; `feeds` | Listener admin, token rotate, feed rename/group/keep, report search | S | med |
| `/event-routes*` | `event_routes.py`; `event-routes` | CRUD rules that route Hermes events to feeds/notifications | S | low |
| `/studio*` | `studio.py`, `studio_engine.py`, `studio_move.py`; `studio`, `studio-films`, `studio-host`, `studio-move` | Conduit Studio films: list, preview, inbox, act/note, moves — iOS has a Studio poster in Places; desktop runs the work | L | low–med |
| `/settings`, `/conduit-prefs`, `/conduit-prefs/export|import` | `settings.py`; `conduit-settings`, `conduit-prefs` | Preferences synced across devices; export/import | S | med |
| `/memory/context`, `/personality`, `/memory/recall` | `memory.py`; `memory`, `personality` | Read-only Hermes memory + SOUL.md | S | low–med |
| `/web-search*` | `gemini_qwen_live.py`; `web-search` | Web search status/toggle | S | low |
| `/media-models/{kind}`, `/plugin-catalog`, `/desktop-plugins*`, `/config/unset` | `media_models.py`, `plugin_catalog.py`, `desktop_plugins.py`, `config_unset.py` | Image/voice model picks, plugin catalog UI, settings reset | S–M | med |
| `/sessions/takeover`, `/turn-surface*`, `/browser/closed`, `/sessions/desktop-views` | `chats.py`, `desktop_views.py`; `session-takeover`, `turn-surface*`, `desktop-views`, `browser-closed` | Take over a busy chat from desktop; report what desktop is showing. Desktop-first; low phone value | M | low |
| `/pc/*` | `pc_control.py`; `pc-control`, `pc-asks` | Conduit-for-desktop PC control queue (desktop daemon side) | — | n/a on phone |
| `/notifications/*` | `notifications.py`; `reply-sources`, `quiet-turns`, `cron-notifications`, `computer-in-use`, `chat-on-screen` | Notification settings: which chats reply, quiet turns, cron push outcomes; chat-on-screen holds | S | med |
| `/waiting*`, `/waiting/approval` | `waiting.py`; `waiting-list`, `waiting-workstreams`, `waiting-replies`, `approval-push-answers` | What Hermes waits on + approve/deny from notification | S–M | high |
| `/workstreams/*` actions + `/workstreams/settings`, `/workstreams/adopt` | `workstreams.py`; `bot-work-settings`, `work-adopt`, `work-call-ended` | Approve/answer/steer bot work, adopt work into chats | M | med |
| `/directory/holds/remove|visibility`, `POST /directory/policy` | `directory.py`; `bot-directory` | Edit bot-directory holds and category policy (Android reads only) | S | low |
| `/links/asks`, `/links/rules` | `link_asks.py`; `link-asks` | Calendar/reminder link ask inbox + rules | M | low |
| `/pet-said` | `pets.py`; `pet-said` | Hermes pet line (novelty) | S | low |
| `/phone/*`, `/location/*`, `/health/*`, `/inbox/*` bridge, `/shortcut-inbox` | `phone_data.py`; `phone-sync`, `phone-alarms`, `phone-contacts`, `phone-shortcuts`, `phone-contact-edits`, `phone-photos`, `phone-turn-status`, `location-*`, `health-sync` | Opt-in phone data for Hermes (iOS counterpart) | L | med |
| `/pairing*` (`/pair`, `/pair/main`, `/pair/remove`, `/e2e*`, `/pairing-devices`) | `pairing.py`; `pairing`, `pairing-devices`, `e2e-notifications` | Pair phone to host for relay notifications/calls, device list, key rotation | L | med |
| `/self/*` (update, restart, gateway-work) | `self_update.py`; `self-update`, `self-restart`, `gateway-work` | Plugin self-update from Settings (iOS has "Conduit plugin version + update") | S–M | med |
| `/speech-server/*` (`status`, `presets`, `test`) | `speech_server.py`; `speech-server` | Speech server status/test — currently only seen via `/local-live/status` | S | low |
| `/voice-tools`, `/voice-tools/call`, `/voice-tools/read`, `/voice-context` | `phone_data.py`; `voice-tools`, `voice-readers` | Let a live call use phone tools (location, calendar…) | M | low–med |
| `/media-models`, `/predict` (done), `/side-question` (done) | `chats.py` | Predictions/side-question already in `ConduitExtras`; custom instructions (`predict-custom-instructions`) not exposed | S | low |
| `history-page` `known` digests | `history.py` | Send held-row fingerprints to avoid full re-fetch on older pages (`AGENT.md:196`) | S | low–med |

---

## C. Android-native extras (things iOS cannot do)

| Feature | Effort | Value | Notes / where |
|---|---|---|---|
| Notification actions: Approve/Reject, clarify answer inline, quick reply to the chat that got the reply, Mark done | M | high | `ReplyReceiver.kt`, `HermesConnectionService.kt`, `HermesWidgetProvider`-style channel `hermes_events` (ids 1001/1002/1003); add PendingIntent actions + `RemoteInput` for clarify; plugin `POST /waiting/approval` for parity |
| Home-screen widgets: Bots (faces → Bot Chat), Pulse cards (Done / Not now via `GlanceStateDefinition` + broadcast), Inbox unread list, Plan limits | M–L | high | `HermesWidgetProvider.kt` is the template; need `appwidget-provider` xml per widget and a small cache in `ConnectionStore` (widgets can't hold the WS) |
| Quick Settings tile: New chat / Talk to Hermes (Local Live) | S | med | `TileService` in new `ConduitTileService.kt`, reuse `NEW_CHAT`/`ASK` intents (`MainActivity.kt`) |
| Share target for images/PDF/files (not just text) → chat attachment | S | med–high | `AndroidManifest.xml` `ACTION_SEND` filter only has `text/plain`; add `image/*`, `application/pdf`, `SEND_MULTIPLE`; route through existing `file.attach`/`image.attach_bytes` |
| App shortcuts: Talk (voice), Pulse, Bots, Inbox, "Ask about clipboard" | S | med | `res/xml/shortcuts.xml` has New chat + Ask only; static shortcuts + `ShortcutInfoCompat` dynamic ones |
| Tablet/fold layouts: two-pane list/chat, `WindowSizeClass`, hinge-aware | M | med–high | `ui/ConduitApp.kt` is a single stack; Compose Material3 adaptive scaffolding |
| Multi-window / desktop mode: two chats side by side, resize-aware chat width | M | med | Android 12L+ split-screen free with adaptive layout; second chat via separate activity task |
| Dynamic Color (Material You) + proper light/dark tokens | S | med | `ui/ConduitApp.kt` theme picker has System/Light/Dark; add `dynamicColorScheme` on API 31+ |
| Predictive back + edge-to-edge + themed icon (monochrome launcher icon) | S | low | `MainActivity.kt`, `res/drawable` |
| Android Auto / Assistant voice entry: "Hey Google, talk to Hermes" via App Actions / slicing, or Automotive template for calls | L | low | needs Android Auto app; minimal is a `slice`/shortcut for voice |
| Wear OS companion tile/complication (call status, approvals) | L | low | iOS has Apple Watch; Android equivalent is optional, high effort |
| Phone data opt-ins with Android APIs: CalendarContract, ContactsContract, Health Connect, location, alarms | L | med | mirrors iOS "Your phone, if you allow it" — pairs with plugin `phone-*` / `location-*` / `health-*` routes; needs `phone/key` exchange + per-permission onboarding |
| Background reliability: WorkManager watchdog to restart `HermesConnectionService`, boot receiver to reconnect | S–M | med | `HermesConnectionService.kt` currently starts on connect only; `RECEIVE_BOOT_COMPLETED` + `BOOT_COMPLETED` receiver keeps "always connected" true after reboot |
| Biometric app lock + EncryptedSharedPreferences | S | med | `data/ConnectionStore.kt`; `BiometricPrompt` |
| Live notification / ongoing activity while a reply runs (Android 16 Live Updates / `Notification.ProgressStyle`) | S | low–med | mirrors iOS Live Activity; `HermesConnectionService` notification id 2001 |
| System share-out of chat messages/files (share sheet from message long-press, save image to MediaStore/Pictures) | S | low–med | `ui/ConduitApp.kt` long-press copy only |
| `conduit://` deep links (`new?text=…`, open chat by id) + verified app links from hermesconduit.app | S | low–med | manifest intent filters; iOS supports `conduit://new` |
| Direct-reply / bubble support (Notification Bubbles) for active chats | M | low | niche |

---

## Deliberately low priority / not applicable

- **iOS-only by nature**: Apple Watch, CarPlay, Live Activities/Island, HealthKit-as-such, iCloud, App Clips, Shortcuts app, SF Symbols, Siri/Spotlight (Android analogue is app search, see C).
- **Desktop-daemon routes**: `/pc/*`, `/studio/next|result`, `/turn-surface*`, `/sessions/desktop-views`, `/browser/closed` exist for Conduit-for-desktop (or a paired browser); a phone client is the wrong endpoint for the polling side. Studio *viewing* (list/preview) is the only phone-relevant slice.
- **Push relay / e2e pairing**: Android keeps the WS alive with the foreground service (`HermesConnectionService`, verified 2+ min background in `ROADMAP.md`), so the notifier relay is optional; only worth doing if "Hermes calls you" rings are wanted.
- **Cost ($) in `session.stats`**: gateway doesn't expose it; the plugin `/sessions/usage` already returns cost — use that instead of waiting on the gateway.

## Sources checked

- Android: `AGENT.md` (deferral notes 195-197, 229-232, 271-277, 320-324, 385-397, 471-483, 557-568), `ROADMAP.md`, `docs/PARITY_PLAN.md`, `docs/CONTRACT_*.md`, `app/src/main/java/app/hermesconduit/**`, `AndroidManifest.xml`, `res/xml/*`, `res/` dirs.
- iOS: `~/src/hermes-conduit/README.md` Features, `docs/FEATURE_MAP.md` headings.
- Plugin: `~/.hermes/plugins/conduit_push/dashboard/api/capabilities.py` (`ROUTE_CAPABILITIES`, 188 ids) and `@router.*` decorators across `dashboard/api/*.py`.
