# Roadmap — Hermes Conduit for Android

Port of the iOS feature set (see `~/src/hermes-conduit/README.md` and `docs/FEATURE_MAP.md`).
Checked boxes are in the code today.

## v0.1 — shell (this week)

- [x] Connect to Hermes dashboard (base URL + bearer token), ws-ticket + `/api/ws`
- [x] Session list, refresh, new chat
- [x] Open a chat with history (`session.resume`)
- [x] Send prompt, stream deltas, complete message, interrupt
- [x] Markdown subset (fenced code, inline code, bold, italic, headings, bullets, links)
- [x] Tool-call rows + reasoning fold (▸ Thinking toggle expands reasoning; tool rows show ⚙ tool name)
- [x] Theme picker (System / Light / Dark, persisted)
- [x] Chats search filter
- [x] In-chat message search (magnifier in top bar → filter by text/reasoning, match count)
- [x] Settings screen (URL, username, password, bearer token, Save & reconnect, Disconnect, About)
- [x] Auto-connect on launch (saved creds) + reopen last chat (`last_session` pref)

## Chat

- [x] Markdown: headings, bullets, fenced code, inline code, bold/italic/strike, tables (monospace columns), task boxes, blockquotes, rules, clickable links
- [x] Lightweight syntax highlighting in fenced code (comments, strings, numbers, keywords)
- [ ] Math (LaTeX), Mermaid — deferred: needs a rendering engine
- [x] Thinking / tool calls live and folded
- [x] Long-press a message to copy its text
- [x] Read aloud via Android TextToSpeech (long-press menu; shared engine, singleton `Speaker`)
- [x] Empty assistant tool-call rows and empty bubbles are dropped from the transcript
- [x] Rich cards + boards (conduit_show card schema v7 parsing/rendering, checklists, taps, diffs, reviews — docs/CONTRACT_CARDS.md)
- [x] HTML `::preview{file="…"}` directives → ▶ Preview button → `GET /api/fs/read-data-url?path=` → full-screen WebView dialog
- [x] Photo attachments (picker → `image.attach_bytes` → chips in composer → `prompt.submit.attachments` on the authority / server staging on legacy; ✕ removes)
- [x] File attachments (paperclip → Photo / File → `file.attach` data_url → `@file:` reference prepended to the prompt text)
- [x] Camera capture (FileProvider cache Uri → `TakePicture` → `image.attach_bytes`)
- [x] Audio file attachment (paperclip → Audio → `file.attach`)
- [ ] Paste-to-attachment — text paste works in the composer; clipboard images deferred
- [x] Chat image rendering: `[Image attached at: <path>]` → thumbnail via `/api/fs/read-data-url`, tap → full-screen viewer
- [x] Image mosaic/swipe, save/share (transcript mosaic, swipeable pinch/double-tap viewer, save to gallery, share)
- [x] Steer (mid-turn `session.steer`), stop with generation fence, context meter (`session.stats`), Usage dialog, Compress Now (`session.mutate operation=compress`)
- [x] Queue strip (queued admissions from `session.info`/resume/receipt, ✕ → `prompt.cancel`)
- [ ] Cost ($) — blocked: session.stats exposes no cost field
- [x] Rename / archive / delete sessions (row ⋮ menu: `session.mutate` operation=rename|archive|delete on the authority, `session.title`/`session.archive`/`session.delete` otherwise)
- [x] Branch from here (long-press a message → `session.mutate operation=branch payload.through_message_id` → opens the new session)
- [x] Chat error banner (shows refused calls like session_busy, dismissible)
- [x] Pin (local set) / Done marks (`/chats/done`) / unread (last-visible) / mute (`/notifications/muted-chats`) via conduit_push (docs/CONTRACT_CHAT_EXTRAS.md)
- [ ] Projects + project chats — deferred: projects.list is untyped in the contract and empty on this gateway
- [x] Files browser + text viewer/editor (`/api/fs/list`, `/api/fs/read-text`, POST `/api/fs/write-text`; folder navigation, monospace view, Edit/Save)
- [x] Artifacts (`/artifacts` + pins), mobile media preview, workspace git read views (`/workspace/git/*`), review changes
- [x] Live Pages screen (+ `::page{id v}` directive in chat), workspace files/git/reviews, host terminals (`/terminals*` + WS socket)

## Interaction

- [x] Approvals (server→client `approval` request → choice back as the JSON-RPC response)
- [x] Clarify questions (server→client `clarify` request, single/multiple questions, choice buttons)
- [x] Slash commands (`commands.catalog` suggestions while typing `/…` → `slash.exec`, output shown as a system bubble)

## Voice

- [x] Classic voice mode screen (mic button in composer → voice.toggle status/on/off/tts, voice.record push-to-talk, voice.transcript/partial/status events, send transcript to chat)
- [x] Local Live voice calls — local-live socket relay, 24k PCM16 mic capture, streaming playback, barge-in, transcript, turn forwarding (docs/CONTRACT_VOICE.md); speech server: ~/src/speech-to-speech docker stack 192.168.9.104:8765 + host fallback
- [ ] Voice call screen mini-bar / background audio / hosted live providers (Gemini/Qwen/GPT/Grok) — deferred

## Host surfaces

- [x] Profiles list (`profiles.list`: default ★, model/provider, skill count)
- [ ] Multi-dashboard / profile switching — deferred: single connection per process; profile list is viewable
- [x] Model picker (`model.options` → `session.mutate` operation=model on the authority, `config.set` otherwise)
- [x] Cron jobs list (schedule, next/last run, last status, prompt preview) with Pause/Resume/Remove (`cron.manage`, `name`=job_id)
- [x] MCP servers status list (`mcp.servers.status`: transport, tool count, connected/disabled)
- [x] Skills browser (`skills.manage list`: categories → names, filter field)
- [x] Cron job create (name / schedule / prompt → `cron.manage action=add`)
- [x] Tools screen (`tools.list`: toolsets with ✓/○ enabled state, counts, descriptions, expandable tool names)
- [x] Terminal screen (`shell.exec` with the canonical `session_id` shape: command → stdout/stderr/exit, Clear)
- Cron job edit blocked: `cron.manage` has no update and `list` only returns a truncated `prompt_preview`, so an edit would corrupt prompts
- [x] Tasks board (kanban plugin `/api/plugins/kanban/*`: boards, lanes, task detail, edit, comments, runs) + Inbox/Feeds (`/feeds*`) screens (docs/CONTRACT_TASKS_FEEDS.md)
- [ ] Push relay / Notifier plugin — deferred: local notifications + foreground service already cover background delivery

## Device features

- [x] Home-screen widget (Hermes Conduit tile: New chat button + open-app; AppWidgetProvider `HermesWidgetProvider`)
- [x] Widget shows the last chat title (`last_title` pref, refreshed on open/title change)
- [x] Local notifications while backgrounded (approval / clarify / reply ready via POST_NOTIFICATIONS channel; cleared on foreground)
- [x] Notification quick reply (RemoteInput → ReplyReceiver → sends into the open chat when the socket is alive; falls back to share text)
- [x] Foreground service (`HermesConnectionService`, type `specialUse`, ongoing notification id 2001) started while connected → the websocket survives backgrounding (verified: 2+ min background, refresh RPC still answers)
- [ ] Push relay — deferred: foreground service keeps the socket alive in background (verified)
- [x] Share sheet intent (ACTION_SEND text/plain → new chat with the text in the composer)
- [x] App shortcuts (long-press launcher: New chat, Ask Hermes → new chat via intent actions)
- [x] Foreground service (HermesConnectionService) keeps the connection alive while backgrounded

iOS-only by nature (not applicable): Apple Watch, CarPlay, Live Activities, HealthKit,
iCloud, App Clips, Shortcuts app, SF Symbols.

## conduit_push surfaces (2026-12-17, all phone-verified where noted)

- [x] Chat extras: done marks, unread / last-visible, mute dialog, live-steps / live-work "working…" line, usage extras (cost/speeds/context baseline), history paging, predict chips, side question
- [x] Rich cards + boards (rendered in transcript; checklist ticks; taps; diff/review fetch)
- [x] Artifacts, Live Pages, workspace files/git/reviews, host terminals
- [x] Local Live voice call screen (hub socket relay; speech server live)
- [x] Pulse screen (feed/cards/actions/undo, Learned/Left out/Memory/Settings tabs, 60 s polling, home-chat hide)
- [x] Tasks (kanban plugin) + Inbox/Feeds
- [x] Bots Home (roster grid/list/avatars, canonical Bot Chat, overview, create/delete)
- [x] Rooms / group chats (CONTRACT_ROOMS.md): list, invites, drafts, copies, room chat via groups.* RPC, members/people, approvals, context settings, leave/disband
- [x] In-app updates: Settings → Check for updates (download.gophernuttz.us/api/files → download → installer, daily auto-check, Chats banner)
- [x] Launcher icon (Android-ified iOS-style: robot head silhouette + gold headphone / green earcup orb + gold traces; adaptive + monochrome + legacy mipmaps; design in ~/.hermes/cache/scratch/icon_design)
- [ ] Bots Rooms follow-ons: workstream actions, holds/policy writes, edit/dup bot, avatar upload
- [x] Extra features backlog — docs/EXTRA_FEATURES.md (ranked top 15 "do next")

## Extra features (docs/EXTRA_FEATURES.md, post-parity)

- [x] #1 Notification actions: approval/clarify choice buttons + quick-reply to recent chats from the shade (NotificationActionReceiver; live RPC or /waiting/approval fallback)
- [x] #2 Home-screen widgets: Bots faces, Pulse (Done/Not now), Inbox unread (+All read), Plan limits (usage windows)
- [x] #3 Math (LaTeX) + Mermaid in chat markdown (offline KaTeX 0.16.11 + Mermaid 11.4.1 assets, self-sizing WebViews, fallbacks)
- [x] #4 Multi-decision review sheet with notes (per-decision mark+note, one-pass /boards/taps submit, read-only sent state)
- [x] #5 Tablet/foldable two-pane (>=600dp: chats list | chat) + hardware keyboard shortcuts (Ctrl+N/K/F/W/B/R, Esc; dialog in Settings → About)
- [x] #6 Workspace git write actions (init/stage/unstage/discard/commit/branch switch/pull/push/fetch, confirms + verbatim errors)
- [x] #7 Pulse settings beyond on/off (report times, brief time, timezone, quiet/night, budgets, model picker, profiles, note, toggles, backfill) + Followups tab
- [x] #8 Image mosaic + swipe viewer + save/share
- [x] #9 Share-to-Conduit images/PDF/files (ACTION_SEND + MULTIPLE, 16 MB cap, staged chips) + paste clipboard image attachment
- [x] #10 Feeds admin (listener config dialog, rotate token w/ keep_old, severity/q filters, feed settings PATCH sheet)
- [x] #11 Classic ?mode=speak socket (Read aloud card) + Local Live: greeting-on-ready, cards on call, agent-mode status/toggle; nested VoiceUi/LocalLiveUi (slots 215)
- [x] #12 Live Pages: window.hermes.storage JS bridge (get/set/remove/keys, 500-key validation), Data editor dialog, Present slides runtime (slides-v1)
- [x] #13 Bots advanced: edit bot (soul/model/skills/tools), duplicate, avatar upload/clear, workstream actions + settings, holds/policy edit, live-steps Replying pill
- [x] #14 Kanban live events WS (ticket, since cursor, backoff, 60 s poll fallback, ● live) + reclaim/reassign/specify/estimate/worker log/attachment upload + board admin (new/edit/archive/dispatch)
- [x] #15 EncryptedSharedPreferences + app lock (credentials in Keystore-backed `conduit_secure` with plaintext migration; Settings → Security app-lock toggle, biometric/device-credential prompt on foreground after >5 s, Locked screen, no-auth fallback)

## Android-native polish

- [x] Quick Settings tile "Talk to Hermes" (ConduitTileService → OPEN_LOCAL_LIVE)
- [x] Extra app shortcuts (Talk / Pulse / Bots / Inbox)
- [x] Boot auto-reconnect (BootReceiver) + WorkManager watchdog (ConduitWatchdog)
- [x] Material You dynamic colour toggle (Settings → Appearance)
- [x] iOS Conduit theme alignment: `ui/ConduitTheme.kt` (`ConduitAccentChoice` six presets amber default, `ConduitColors` attention/success/scheduled/voice/aura/backdrop tokens, `conduitColorScheme()` light+dark, `ConduitTypography`, `ConduitShapes`, `ConduitBackdrop` radial-glow canvas), accent picker in Settings → Appearance (`Appearance.accentChoice`, `ConnectionStore.accentChoice`), status bar follows backdrop; reference `docs/IOS_UI_REFERENCE.md` + real screenshots in `docs/ui-reference/`
- [x] conduit:// deep links (new?text=…, chat/<id>)

## Android Auto (plan: docs/CONTRACT_ANDROID_AUTO.md)

CarPlay parity on Android Auto. Sideload rule: `MessagingStyle` notifications (Unknown sources works);
Car App Library templates are NOT covered by Unknown sources — gated on the AAXLU spike.

- [x] Phase 0 spike: sideloaded template app appears in the AA 18.1 launcher under AAXLU 2.0.1 and the templates render (DHU 2026-12-17: home/Talk/Chats/Jobs/Voice + conversation)
- [x] Phase 0 spike: `MessagingStyle` reply notification shows in AA as a conversation with Play aloud + Reply (semantic reply/mark-as-read actions, showsUserInterface=false)
- [x] Phase 0 spike: cold-start `CarAppService` connect (force-stop → AA rebinds, templates delivered, state loads)
- [ ] Phase 0 spikes: `ConversationCallback` voice reply without Play; Local Live audio route in car (needs real car / Assistant dictation)
- [x] Manifest/build: `androidx.car.app:app:1.8.0` + `app-projected`, `CarAppService` + `MESSAGING` category, `minCarApiLevel 7`, `res/xml/automotive_app_desc.xml` (`notification` + `template`), `com.google.android.gms.car.application` meta-data
- [x] Notification messaging: `notifyReply` → `MessagingStyle` + reply/mark-as-read actions (existing `ReplyReceiver`, per-session id), importance ≤ default
- [x] `CarAutoBridge` over `ConduitViewModel.instance` (sessions, `sendQuickReplyToSession`, Local Live controls, state flow → `Screen.invalidate`) — sessions/state flow verified live; sendQuickReply/Local Live from the car not exercised
- [x] CarHomeScreen: Talk (new voice chat / continue / shortcuts), Chats (pinned + recent), Jobs (running chats/cron — no VoiceBackgroundJob on Android), Voice (Classic + Local Live only) — all four rendered on DHU
- [x] ConversationScreen: `ConversationItem`/`CarMessage` API 7, host read-aloud, `onTextReply` → `prompt.submit` — renders with Play aloud; onTextReply not exercised (no dictation in DHU)
- [x] CarVoiceScreen: Ready/Listening/Thinking/Speaking/Error over Local Live (phone mic + phone audio), Listen/Mute/Stop/End/Browse, earcons; not `voice.record` (host mic) — built + DHU-verified 2026-12-18: error path first (server down: Thinking → Error with Listen/Browse, retry, Browse back), then **success path with speech server up** — rapid capture Thinking (+0.31 s) → Listening (+0.54 s) → Speaking (+0.79 s) → Listening (+1.51 s), Mute → Ready (muted)/Unmute → Listening, Stop cancels the server response (server `Response cancelled`) and returns to Listening, End ends the call (plugin `in_call:false`, audio focus abandoned) and pops to the Voice tab, Ready/Listen/Browse captured and Browse pops back; real drive_turns loop observed (speech server ws session + gateway `inbound message: platform=local msg="I'm listening."` / `"In this I"` + spoken Hermes reply). Earcons synth unit-tested only, not audible-verified (no earcon fired — state goes Listening→Speaking without a Listening→Thinking transition). Known quirk: opening the phone Local Live screen mid-call resets the car screen to Ready while plugin `in_call` stays true)
- [x] Phase 2 wiring: `CarAutoBridge` localLive StateFlow snapshot + `observeLocalLive` invalidation; Talk "New voice chat"/Continue + Voice tab "Voice controls (Local Live)" open CarVoiceScreen; `Listen on Android Auto` auto-starts Local Live on AA session create (verified error path, phone stays on its screen); audio focus (`AUDIOFOCUS_GAIN_TRANSIENT`, USAGE_MEDIA/SPEECH) requested for car-originated calls, released on stop (verified live in logcat: requestAudioFocus GAIN_TRANSIENT granted by HU on each car start, `abandonAudioFocus()` on End/close, 24 kHz mono AudioTrack started), `AUDIOFOCUS_LOSS`/`LOSS_TRANSIENT` ends the call cleanly; Classic marked not usable in the car
- [x] Settings → Android Auto section: Choose a chat first, Status sounds, Shortcuts (≤8), Listen on Android Auto (no wake phrase), voice mode — section renders; add-shortcut dialog and Choose-first reorder not exercised
- [x] Phase 3: Telecom "Call Hermes" + media browse fallback. **Telecom** via Jetpack `androidx.core:core-telecom:1.0.1` (stable; 1.1.0 needs compileSdk 36/AGP 8.9.1): `CallSession` state machine (DISCONNECTED→CONNECTING→ACTIVE→DISCONNECTED, mute + hold), `HermesCalls` self-managed outgoing call (`CallAttributesCompat`, `CallsManager.addCall`, `isMuted` flow → Local Live mute, `onSetInactive` hold, hang-up via `disconnect(LOCAL)`), wired to Local Live (`startLocalLiveForTelecom` — no duplicate car audio focus, `setLocalLiveMuted`; hang-up → `stopLocalLive`), `HermesCallService` `phoneCall` FGS posting `Notification.CallStyle` (channel `hermes_call`, id 1004; API 34 requires CallStyle inside an FGS), `CallActionReceiver`, `MODE_IN_COMMUNICATION` during the call restored on end; manifest `MANAGE_OWN_CALLS`/`MODIFY_AUDIO_SETTINGS`/`FOREGROUND_SERVICE_PHONE_CALL`, `CALLING` category alongside `MESSAGING`, Settings → Android Auto "Call Hermes (Telecom test)" row + Talk screen "Call Hermes" row. **Media**: `HermesMediaBrowserService` (`MediaBrowserServiceCompat` + `MediaSessionCompat`, "Hermes chats" → chats → playable replies spoken with TTS; play/pause/stop/next/prev) + `automotive_app_desc.xml` `<uses name="media" />` + manifest `android.media.browse.MediaBrowserService` service. Build green + 5 `CallSessionTest` unit tests (18 total). **Phone-verified 2026-12-18**: Settings → Call Hermes placed a self-managed outgoing call (`dumpsys telecom` ACTIVE, `prop=[ self_mng]`, FGS delegation granted), CallStyle notification 1004 + `HermesCallService` foreground (type `phoneCall`), Local Live started (24 kHz `USAGE_MEDIA` AudioTrack, Telecom held `USAGE_VOICE_COMMUNICATION` focus), Hang up removed the call, stopped the FGS, cleared the notification and restored audio mode NORMAL, no FATAL; device channel alive after install. **Not verified**: AA in-call UI/calling listing on real car or DHU, Telecom/AA mute flow live (unit-tested only), car mic via HFP/audio routing, media browse binding/playback; calling is beta/closed testing per docs

## Vehicle (plan: docs/CONTRACT_VEHICLE_OBD.md)

- [x] **Live canbox frames + door decode (2026-12-18 in-car)**: `2e 24 02 41 00 98` = driver (FL) door open, `2e 24 02 01 00 d8` = closed; `CanSignals` maps type 0x24 payload[0] → FL 0x40 / FR 0x80 / RL 0x10 / RR 0x20 / BACK 0x08 / BACK2 0x04 (from `CanbusDoor.RxData :sswitch_3c`) and `vehicle read` prints a `doors=` line; frames are event-driven (`last_frame_age_s`), `canbox_connected` follows `canbus_str`.
- [x] Head-unit Vehicle Module v0 (`vehicle-module/`, `app.hermesconduit.vehicle`): foreground service + runtime receiver on `xy.auto.canbus.RX_DATA_CON` (+ air/outtemp/key/cmd), `canbox_rx_uart` framer (`2E | b1 | len | payload | checksum`, `~sum & 0xff`), 200-frame ring buffer, self-broadcast selftest, conduit_push device-channel client (`caps=vehicle`) with `vehicle status | read | can_monitor`; plugin `conduit_phone_device op=vehicle` gated on the `vehicle` cap (+ capability `device-vehicle`). Verified live on the Q91 radio 2026-12-18 (installed, online `caps:["vehicle"]`, status reports com.xygala.canbus 9.13.0, `XINPU-Jeep Cherokee--V9.13.0--disconnect`, protocol 2008004, canbox_connected=false, frames 0; synthetic self-broadcast frame parsed into `type=0x21`). Real canbox frames still untested until the canbox is attached.

- [x] Phase A: Tier 0 Android Auto CarInfo telemetry (model/speed/fuel/battery/range/odometer, statuses preserved) in `CarAutoBridge` + `CarVehicleTelemetry`; AA `Vehicle` home row → `CarVehicleScreen`; phone `Vehicle` screen from the Chats overflow (telemetry / empty state + disabled Sources list); GMS `CAR_SPEED`/`CAR_FUEL`/`CAR_MILEAGE` manifest perms — build green, 4 formatting unit tests pass, `ConduitUiState` ctor 218/255 slots; **verified on DHU + phone 2026-12-18**: DHU `Vehicle` screen shows Model "2015 Google Desktop Head Unit", mock DHU sensor console (`speed 0`, `fuel 50`, `range 420`, `odometer 12345 12`) populates Speed 0 km/h / Fuel 50% / Range 420 km / Odometer 12 km + Source "Android Auto (CarInfo) — read-only · updated" (`aa_vehicle_dhu*.png`); phone Vehicle screen shows the same live data + Sources "Connected" (`vehicle_screen.png`). Note: first open triggers `CarAppPermissionActivity` (CAR_SPEED/FUEL/MILEAGE grant) — listeners registered before the grant stay silent until an AA session restart (does not invalidate the values shown after restart)

## Phone sync v1 (sealed /phone/… sync)

- [x] Android side of conduit_push sealed `/phone/*` routes: `phone/PhoneSyncCrypto.kt` (pure-Kotlin X25519 + HKDF-SHA256 + ChaCha20-Poly1305, AAD kid/dev/batch & op/kid/dev/call; host `sealing.py` vector test), `PhoneSyncSources.kt` (CalendarContract calendars/events, ContactsContract, battery/charging/network/audio status, next alarm; applies add/update/delete_event + set_alarm/set_timer/cancel_alarm), `PhoneSyncEngine.kt` (key registration, diff ingest, exchange loop, 10 min + foreground scheduling in HermesConnectionService)
- [x] Settings → Phone sync: master switch (default off), runtime permission requests (calendar/contacts/phone state), status/last sync/counts/error, Sync now; `ExtrasPanelsUi` nested state (ConduitUiState 211/255 slots); manifest permissions
- [x] Live-verified 2026-12-18 on device `1698da5bf17b5155`: host status counts events 12 / calendars 15 / contacts 82 / alarms 1, status + alarm ingested, host add_event applied on phone (`e_xzTdjziKakFEuR72Le7TWC`) and round-tripped, delete_event applied and cleaned up; switch left ON
- [ ] Deferred: reminders, contact edits, shortcuts, photos, health, Focus, turn_status, voice reads
