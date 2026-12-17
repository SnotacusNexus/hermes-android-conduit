# Parity Plan — Conduit plugin era

Host: Hermes Conduit Notifier plugin (`conduit_push`) **v0.290.2** is now installed on the
Hermes host (`~/.hermes/plugins/conduit_push`) and the dashboard exposes it at
`/api/plugins/conduit_push/...` (auth: same dashboard password-login cookie as `/api/ws`).

iOS reference: `~/src/hermes-conduit` (Swift). Android port: this repo.

Verified host state (2026-12-17):
- `GET /api/plugins/conduit_push/capabilities` → 200, `version: 0.290.2`
- `GET .../link-status` → `app.state: connected`, `push.state: not_paired` (pairing code comes from the phone)
- `.../local-live/status` → unavailable: needs `voice.speech_server.url`
- `.../gemini-live/status` → `no_api_key`; `qwen-live` → needs workspace; `grok-live` → needs `XAI_API_KEY`; `gpt-live` → needs sign-in
- AllTalk TTS (`http://127.0.0.1:7851`, container `alltalk-tts`) wired as Hermes TTS command provider (`tts.provider: alltalk` → `~/.hermes/scripts/alltalk_tts.py`); `voice.tts` returns `{"status":"speaking"}`
- A1111 (`~/opt/stable-diffusion-webui`, conda env `sd-webui`, `--api --listen --medvram`) at `http://127.0.0.1:7860`

## Workstreams

### A. Host — image generation (local A1111)
- [ ] `image_gen` provider plugin that calls A1111 `POST /sdapi/v1/txt2img` (base64 → file), registered so `image.generate` works with `image_gen.provider: a1111`
- [ ] Confirm through the gateway (image.generate RPC) and set config

### B. Chat extras from the plugin (highest user value)
Endpoints under `/api/plugins/conduit_push/`:
- done marks: `GET/POST .../chats/done`
- unread/last visible: `POST .../sessions/last-visible`
- mute: `.../chat-mute`; on-screen: `.../chat-on-screen`
- live steps: `GET .../live-steps`; live work: `GET .../sessions/live-work`
- history paging: `POST .../sessions/history-page`
- usage/speeds: `session-usage`, `context-baseline`, `reply-speeds`
- predict: `POST .../predict`
- side question: `POST .../side-question`
- latest preview: `POST .../sessions/latest-preview`
- kanban tasks in chat: `GET .../sessions/kanban-tasks`
- **Note**: `session.list` rows lack pinned/unread — these endpoints fix the "Pin / Done / categories" gap in ROADMAP.

### C. Rich cards + artifacts + pages + workspace
- card schema / templates (`cards/`, `card_schema.py`, `card_templates.py`)
- diff cards / review cards / boards: `/boards/diffs`, `/boards/reviews`, `/boards/checklists`, `/boards/taps`
- artifacts index + pins: `artifacts`, `artifact_pins`
- pages (Live Pages): `pages`
- workspace: files/git/preview/terminals (`workspace-files`, `workspace-git`, `workspace-preview`, `terminals`)

### D. Voice calls + live voice
- `calls`, `calls/rings`, `calls/waiting`, `calls/watches`, `calls/outcomes`
- live providers: `gemini-live/token`, `qwen-live/token`, `gpt-live/session`, `grok-live/socket`, `local-live` (`v1/chat/completions`, `v1/models`, `key`), `speech-server`
- needs host config/keys (see statuses above) or a speech server (`voice.speech_server.url`, OpenAI-realtime protocol)
- **LIVE 2026-12-17**: clean-room speech server (see `docs/SPEECH_SERVER.md`) at `ws://127.0.0.1:8765/v1/realtime` (`hermes-speech-server.service`), AllTalk TTS + faster-whisper STT; plugin `/speech-server/test` → `connected:true`; `/local-live/status` → `available:true, drive_turns:true`; Caddy `wss://speech.gophernuttz.us` → host `192.168.9.5:8765`

### E. Rooms / feeds / pulse / notifications pairing (later)
- `rooms/*`, `feeds/*`, `event-routes`, `pulse*`
- e2e notifications: requires `hermes conduit-push pair <CODE>` with a code shown by the phone (iOS flow); Android needs the same pairing UI

### F. Android device extras (mission: "any that we think would be cool from android")
- notification actions (approve/clarify from shade)
- calendar/contacts/alarms/location syncing (`phone-*`, `location-sync` capabilities)

## Verification
- Live probes against `https://hermes-web.gophernuttz.us` with dashboard cookie
- Android: build via `./gradlew :app:assembleDebug`, install + screenshot on the moto g stylus (`adb -s <ip:port> install -r …`), vision check
