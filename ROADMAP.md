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
- [ ] Rich cards (maps, places, media, diff, review) — deferred: card payload spec not in the gateway contract
- [x] HTML `::preview{file="…"}` directives → ▶ Preview button → `GET /api/fs/read-data-url?path=` → full-screen WebView dialog
- [x] Photo attachments (picker → `image.attach_bytes` → chips in composer → `prompt.submit.attachments` on the authority / server staging on legacy; ✕ removes)
- [x] File attachments (paperclip → Photo / File → `file.attach` data_url → `@file:` reference prepended to the prompt text)
- [x] Camera capture (FileProvider cache Uri → `TakePicture` → `image.attach_bytes`)
- [x] Audio file attachment (paperclip → Audio → `file.attach`)
- [ ] Paste-to-attachment — text paste works in the composer; clipboard images deferred
- [x] Chat image rendering: `[Image attached at: <path>]` → thumbnail via `/api/fs/read-data-url`, tap → full-screen viewer
- [ ] Image mosaic/swipe, save/share
- [x] Steer (mid-turn `session.steer`), stop with generation fence, context meter (`session.stats`), Usage dialog, Compress Now (`session.mutate operation=compress`)
- [x] Queue strip (queued admissions from `session.info`/resume/receipt, ✕ → `prompt.cancel`)
- [ ] Cost ($) — blocked: session.stats exposes no cost field
- [x] Rename / archive / delete sessions (row ⋮ menu: `session.mutate` operation=rename|archive|delete on the authority, `session.title`/`session.archive`/`session.delete` otherwise)
- [x] Branch from here (long-press a message → `session.mutate operation=branch payload.through_message_id` → opens the new session)
- [x] Chat error banner (shows refused calls like session_busy, dismissible)
- [ ] Pin / Done / categories — blocked: session.list rows don't return the pinned/unread flags; `session.mutate operation=sidebar` exists but state can't be read back
- [ ] Projects + project chats — deferred: projects.list is untyped in the contract and empty on this gateway
- [x] Files browser + text viewer/editor (`/api/fs/list`, `/api/fs/read-text`, POST `/api/fs/write-text`; folder navigation, monospace view, Edit/Save)
- [ ] Artifacts (pages, media), git diff — deferred: no gateway endpoint beyond /api/fs
- [ ] Live Pages — deferred

## Interaction

- [x] Approvals (server→client `approval` request → choice back as the JSON-RPC response)
- [x] Clarify questions (server→client `clarify` request, single/multiple questions, choice buttons)
- [x] Slash commands (`commands.catalog` suggestions while typing `/…` → `slash.exec`, output shown as a system bubble)

## Voice

- [x] Classic voice mode screen (mic button in composer → voice.toggle status/on/off/tts, voice.record push-to-talk, voice.transcript/partial/status events, send transcript to chat)
- [ ] Live voice providers (Gemini/Qwen/Grok/Live), dedicated call screen, background audio — deferred: classic server voice is done (Voice screen)
- [ ] Voice call screen, minimise bar, background audio — deferred (Voice screen is the input UI; audio plays on the host)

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
- [ ] Kanban — gateway only exposes kanban.run; Code-tab file editor is the Files screen (done)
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
