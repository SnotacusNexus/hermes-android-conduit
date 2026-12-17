# Conduit Push — Voice & Calls API Contract (Android)

Source of truth: plugin `/home/snotacus/.hermes/plugins/conduit_push` (installed **v0.290.2**,
capabilities probed 2026-12-17) and iOS app `/home/snotacus/src/hermes-conduit`.
All REST routes are mounted under:

```
https://<dashboard>/api/plugins/conduit_push/<path>
```

All plugin WebSocket routes are mounted on the same base, and take the dashboard's normal
`/api/ws` ticket flow:

```
wss://<dashboard>/api/plugins/conduit_push/<path>?ticket=<ws-ticket>[&profile=<p>][&mode=...]
```

Live samples below were captured from `https://hermes-web.gophernuttz.us` with a dashboard
password-login cookie. They are illustrative and truncated; field shapes are exact.

---

## 1. Conventions

### Auth
- REST: sign in once with `POST /auth/password-login` (`{"provider":"basic","username":"...","password":"..."}`),
  send the session cookie on every plugin request (`HermesApi.loginPassword`, `net/HermesApi.kt:79-90`).
- WS: `POST /api/auth/ws-ticket` (authenticated, body `{}`) → `{"ticket":"...","ttl_seconds":N}`
  (`HermesApi.mintTicket`, L92-106). Dial with `?ticket=...`; the dashboard's own WS auth accepts the
  ticket and/or the signed-in cookie. A refused upgrade is answered after the accept with the
  route's 4xxx close code (see §6), not a bare HTTP 403.
- `X-Conduit-Client: android` and optional `Authorization: Bearer` are added by `HermesApi.auth()`.

### Profile scoping
- Default profile: omit the parameter. Named profile: `?profile=<name>`; `?conduit_profile=<name>` is
  accepted on the same routes (`core._conduit_route_profile`). iOS sends
  `DashboardPath.withProfile(...)` (and `socketProfileItems`). If both disagree the server answers 400.
- Plugin-route `404` with detail `Plugin not found` means the plugin is off for that profile; show the
  feature unavailable, not an error.

### JSON / errors
- Success bodies are JSON objects with `"ok": true` (exceptions noted per route).
- Errors are `{"detail":"..."}` with 400/403/404/405/409/422/429/501/502/503/504. `Cache-Control: no-store`
  (WS routes are not cached anyway).
- Times are Unix epoch **seconds as floats**; ISO timestamps appear on Gemini/Qwen token responses.
- Unknown fields must be ignored (`Json { ignoreUnknownKeys = true }`).

### Capability gate (`GET /capabilities`)
Relevant strings observed on the live host (v0.290.2):

| Feature | Capability |
|---|---|
| Calls settings/watches/presence/outcomes | `hermes-calls`, `hermes-call-presence`, `hermes-call-outcomes` |
| Answer a call's question/approval | `hermes-call-answers` |
| Settings' test call | `call-test` |
| Web search for quick lookups | `web-search` |
| Gemini Live / Qwen Live | `gemini-live`, `qwen-live` |
| GPT-Live | `gpt-live` |
| Grok Live | `grok-live` |
| User's speech server (Classic listen/speak) | `speech-server` |
| Local Live | `local-live` (+ `local-live-read-back`, `local-live-agent`) |
| Voice transcript history | `voice-sessions`, `voice-tags`, `voice-summary`, `voice-chat-calls` |

### Android transport status today
- `HermesApi` implements `get`/`post` only (no `put`/`delete`). Calls routes need `PUT` and `DELETE`.
- `HermesApi.client` is an `OkHttpClient` with a cookie jar and `pingInterval(25s)`. It can open
  plugin WS routes with `client.newWebSocket(Request.Builder().url(httpUrl(...)))` — `httpUrl(subPath)`
  builds an `http(s)` URL from `baseUrl`, which OkHttp upgrades. Do **not** pass `wss://` to OkHttp
  (`HermesApi.wsUrl` comment, L63-65).
- Android has no audio capture/playback path for live voice (`ConduitViewModel` uses server-side
  `voice.toggle`/`voice.record` only) and no WebRTC dependency. See §7.

---

## 2. Hermes Calls — `/calls*`

**Plugin:** `dashboard/api/hermes_calls.py` (routes L396-474), `calls_store.py` (`CallStore`),
`calls.py` (`test_call` L1148).
**iOS:** `Conduit/Voice/HermesCalls.swift` (paths L791-796, GET L807-810, test L815-816, PUT
settings L822, watch L835-847, hold L850-856, cancel L859-860, presence L866-869, outcomes L877;
settings parse L692, payload L713; status parse L745; refusal L920-937),
`Conduit/Services/AppState+HermesCalls.swift` (waiting L940-966),
`Conduit/Voice/HermesCallWaiting.swift` (host copy parse L87-120),
`Shared/WatchVoice/WatchCallAnswer.swift` (answer status handling L126-164).

Rate limits: `/calls*` share 30/min per profile (`Too many call requests; try again shortly`);
`/calls/rings` has its own 60/min bucket (`Too many ring requests; try again shortly`).
All calls routes return `Cache-Control: no-store`.

### 2.1 `GET /calls`
- Query: optional `profile`.
- Response:
  - `paired`: boolean — this profile is paired with an iPhone through the relay.
  - `can_ring`: boolean — an iPhone is paired **or** Conduit on a computer polled `/calls/rings` in the
    last 30 days (`_can_ring`); if false, watches/presence/outcomes refuse with 409.
  - `settings`: object (see PUT): `enabled`, `when_asked`, `decides`, `alerts`, `quiet_at_screen`,
    `min_gap_s`, `per_hour`, `per_day`, `rules`, `avoid_places` (array of place ids), `avoid_unknown_place`.
  - `bounds`: `{"min_gap_s":{"min":30,"max":3600},"per_hour":{"min":1,"max":30},"per_day":{"min":1,"max":60}}`.
  - `rules_max`: integer (500).
  - `watches`: integer — count of unexpired watches.
- Sample (live probe):
```json
{"ok":true,"paired":false,"can_ring":true,"settings":{"enabled":false,"when_asked":true,"decides":false,"alerts":false,"quiet_at_screen":true,"min_gap_s":120,"per_hour":6,"per_day":20,"rules":"","avoid_places":[],"avoid_unknown_place":false},"bounds":{"min_gap_s":{"min":30,"max":3600},"per_hour":{"min":1,"max":30},"per_day":{"min":1,"max":60}},"rules_max":500,"watches":0}
```

### 2.2 `PUT /calls`
- Body (max 4096 bytes): `{"settings": { ... }}`; only the keys sent are changed; **unknown keys are
  rejected** (`400 "unknown setting <k>"`), so only send keys the host reported.
  - booleans: `enabled`, `when_asked`, `decides`, `alerts`, `quiet_at_screen`, `avoid_unknown_place`
    (must be true/false)
  - integers within bounds: `min_gap_s`, `per_hour`, `per_day`
  - `rules`: string up to 500 chars
  - `avoid_places`: array of up to 20 place ids (`[A-Za-z0-9_-]{1,40}`)
- Response: `{"ok":true,"settings":{...full saved settings...}}`.
- Errors: `400 "Expected a JSON object with settings"`, `"settings must be an object"`,
  per-key validation messages from `calls_store.update_settings`.

### 2.3 Watches — `POST /calls/watches`, `PUT|DELETE /calls/watches/{watch_id}`
**Purpose:** Conduit (in a live call) asks Hermes to call when a job's turn ends. Watch ids are
24 lowercase hex chars.
- `POST /calls/watches` body (max 4096):
  - `session_ids`: string array, 1..4 ids (`_session_ids`)
  - `title`: string <=120 chars (optional, default `""`)
  - `hold_s`: number 0..600 while the call is still running
  - `ended_within_s`: number 0..1800 optional — if a matching turn already ended within this many
    seconds, no watch is kept and the answer is `ended`
- Response: `{"ok":true,"status":"watching","id":"<24 hex>"}` or
  `{"ok":true,"status":"ended","outcome":"done"|"failed"|"stopped"}`.
- Errors: `409` when `!can_ring` (`"This Hermes profile isn't paired with Conduit..."`) or calls off
  (`"Calls are off for this Hermes profile"`); `429 "Too many jobs are already waiting to call you"`;
  `400` validation. A retried POST for the same session returns the existing watch id (idempotent).
- `PUT /calls/watches/{watch_id}` body `{"hold_s": 0..600}`. Response status:
  - `{"ok":true,"status":"watching"}` — renewed, or released with nothing pending
  - `{"ok":true,"status":"ended","outcome":"done"|"failed"|"stopped"}` — released (hold_s 0) after the
    job ended during the hold; the watch is consumed and Hermes will not call
  - `{"ok":true,"status":"gone"}` — unknown/fired/removed watch
- `DELETE /calls/watches/{watch_id}` → `{"ok":true,"removed":boolean}`.
- Errors: `400 "Unknown watch id"`; `400` from store for bad `hold_s`.

### 2.4 `PUT /calls/presence`
- Body (max 4096): `hold_s` 0..600 required; optional `device` string, optional `call_id` string.
- Response: `{"ok":true,"status":"present"}` while held, `{"ok":true,"status":"away"}` on 0.
- Semantics: while present, Hermes will not ring (busy). Renew during a live call; send 0 at hang-up.
  `device:"computer"` + `call_id` of a recent ring lets the relay settle a ringing iPhone once;
  answering on any device marks recent ringing rings answered.
- Errors: `409` when `!can_ring`; `400 "Expected a JSON object"`, `"hold_s must be a whole number..."`,
  `"device must be a string"`, `"call_id must be a string"`.

### 2.5 `GET /calls/rings` (computer/desktop ringing feed)
- Query: `after` optional float (the `now` of the previous answer); `profile` optional.
- Response: `{"ok":true,"rings":[...],"now":<float>,"paired":bool}`.
  Each ring (only last 120 s, and `changed > after` when `after` given):
  `id` (24 hex), `kind` (`done|failed|stopped|approval|question|null`), `title` (<=120),
  `reason` (<=200), `session_ids` (array), `name` (<=64), `heading` (<=120), `body` (<=500),
  `at` (float), `state` (`ringing|answered|declined|missed`), `changed` (float), optional `scheduled:true`.
- Side effect: notes this host as a computer listener (`note_computer`), so a host with no iPhone can
  ring it and `can_ring` stays true.
- Sample (live probe): `{"ok":true,"rings":[],"now":1797492652.1056433,"paired":false}`.
- Android note: an Android device that rings for calls itself is "a computer" here (poll every ~2-5 s
  while foregrounded, pass last `now` as `after`); iOS phone does not call this route — it gets
  `call.requested` pushes through the relay.

### 2.6 `GET /calls/waiting?session_id=...`
- Query: `session_id` required non-blank (chat's session id); optional `profile`.
- Response: `{"ok":true,"waiting": <wait|null>}`. `waiting` is only kept while alert calls are on
  (`enabled && alerts`), so it is `null` otherwise.
  - approval: `{"kind":"approval","description":str,"command":str,"command_cut":bool,"answered":bool}`
  - question: `{"kind":"question","questions":[{"number":1-based,"question":str,"choices":[str],"multi_select":bool,"answered":bool,"may_leave_blank":true}]}`
- Errors: `400 "Name the chat's session_id"`.
- Used by iOS when a call from Hermes is answered on the Watch with no chat open
  (`AppState+HermesCalls.swift:940-966`, 6 s total budget across the call's session ids).

### 2.7 `POST /calls/waiting/answer`
- Body (max 4096):
  - `session_id`: string required
  - question answer: `answer` string required (choice number/label, "the recommended one", free text,
    or "skip" to leave blank); optional `question` integer 1-based (default first unanswered)
  - approval answer: `choice` `"once"` | `"deny"`; optional `reason` (used for deny)
- Response shapes:
  - `{"ok":true,"status":"answered","question":N,"answer":"...","skipped":true?,"next":{question object}?}`
    for a question (no `next` on the last one)
  - `{"ok":true,"status":"answered","choice":"once"|"deny"}` for an approval — the HTTP route waits up
    to `APPROVAL_DELIVERY_WAIT_S` (10 s) for Hermes to confirm; if not confirmed it returns
    `{"ok":true,"status":"too_late"|"failed"|"unconfirmed","message":"..."}`
  - `{"ok":true,"status":"not_waiting","message":"Hermes isn't waiting on the user in that chat any more."}`
  - `{"ok":true,"status":"refused","message":"..."}` (approval too long to read whole, or no command)
- Errors: `400 "Expected a JSON object"`, `"session_id must be a session id"`,
  `"choice must be once or deny"`, `"answer must be the user's answer"`,
  `"question must be a number from 1 to N"`.
- iOS: `WatchCallAnswer.swift:126-164` maps these to model messages; `tookAnswer` requires
  `ok && status=="answered" && answer is String`.

### 2.8 `POST /calls/outcomes`
- Body (max 4096): `call_id` (24 hex), `session_ids` (string array, 1..4), `outcome` (`"declined"` |
  `"missed"`), `age_s` number 0..86399 (optional, default 0), optional `kind`
  (`done|failed|stopped|approval|question`), optional `title`, `reason` (<=200).
- Response: `{"ok":true,"status":"recorded"}`. Idempotent by `call_id`; ignored if the ring was already
  answered on another device. Holding up to 24 h until the chat's next turn hears it.
- Errors: `400 "Expected a JSON object"`, `"call_id must be the call's id"`,
  `"outcome must be declined or missed"`, etc.; `409` when `!can_ring`.

### 2.9 `POST /calls/test`
- Query: optional `profile`. Body: none (iOS sends `{}`).
- Response: `{"ok":true,"test":{...}}` where `test` is `calls.test_call`'s answer:
  - `outcome`: `rang` | `not_rung` | `muted` | `apple_refused` | `refused` | `blocked` | `relay_failed` |
    `computer` | `nowhere`
  - `device`: `{installation?:str, name?:str, moved_from?:str}` (the device calls ring now)
  - optional `watch` (bool, always false for a test), `ring_refused`, `reason`, `detail`, `computer`
- Does not ring the Apple Watch; with no iPhone paired rings a computer listener if one is asking.
- Android note: no SSE/relay call delivery on Android yet, so a test call can only report the host's
  relay outcome (useful for settings diagnostics even before ring support).

---

## 3. Live providers — status, tokens, sockets

Summary of what each engine needs and how it connects (live host state 2026-12-17):

| Engine | Status route | Transport | Host state now |
|---|---|---|---|
| Gemini Live | `GET /gemini-live/status`, `POST /gemini-live/token` | phone direct to Google WSS with ephemeral token | unavailable `no_api_key` |
| Qwen Live | `GET /qwen-live/status`, `POST /qwen-live/token` | phone direct to Alibaba WSS with temporary key | unavailable: `CONDUIT_QWEN_LIVE_WORKSPACE` unset |
| GPT-Live | `GET /gpt-live/status`, `POST /gpt-live/session` | WebRTC SDP exchange, audio via WebRTC | unavailable: no Codex sign-in (API path off) |
| Grok Live | `GET /grok-live/status`, WS `/grok-live/socket` | plugin relays WS to xAI (bearer on host) | unavailable: no xAI creds |
| Local Live | `GET /local-live/status`, WS `/local-live/socket` | plugin relays WS to `voice.speech_server.url` | available; speech server currently refusing connection |
| Speech server (Classic listen/speak) | `GET /speech-server/status` (+ presets/test), WS `/speech-server/socket`, `/local-live/socket?mode=speak` | same relay | configured `ws://127.0.0.1:8765/v1/realtime`, `drive_turns:true`; test: `ConnectionRefusedError` |

Common: every status/token route is `Cache-Control: no-store`; token routes also `Pragma: no-cache`.
Statuses are credential-readiness checks only; whether the provider accepts the credential is learned
at connect.

### 3.1 Gemini Live
**Plugin:** `dashboard/api/gemini_qwen_live.py` (routes L481-541; token mint L441-470).
**iOS:** `Conduit/Voice/GeminiLive/GeminiLiveTokenClient.swift` (paths L60-61, status L126, token L138,
parse L307-334), `Shared/GeminiLive/GeminiLiveToken.swift` (`connectURL` L107-120),
`Shared/GeminiLive/GeminiLiveProtocol.swift` (`setupMessage` L102, audio L159, server events L293-330),
`Shared/GeminiLive/GeminiLiveSession.swift` (setup send L557-568).

#### `GET /gemini-live/status`
- Query: optional `profile`.
- Response: `{"ok":true,"available":bool,"model":"gemini-4-live"}` or on failure
  `{"ok":true,"available":false,"reason":"no_api_key","model":"..."}`.
- Live probe:
```json
{"ok":true,"available":false,"reason":"no_api_key","model":"gemini-4-live"}
```
- Note: a mnemonic like `no_api_key` is a reason code; iOS shows localized copy, not the raw code.

#### `POST /gemini-live/token`
- Query: optional `profile`; body: none (iOS sends `{}`), 20 s client timeout (`tokenTimeoutMilliseconds`).
- Response:
  - `ok`: true
  - `token`: string (ephemeral Google auth token, one use, must open a session within 60 s)
  - `expires_at`: ISO-8601 UTC (`2026-…Z`, up to 30 min)
  - `new_session_expires_at`: ISO-8601 UTC (~1 min)
  - `model`: string (`gemini-4-live` or `CONDUIT_GEMINI_LIVE_MODEL`)
  - `websocket_url`: `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.<ver>.GenerativeService.BidiGenerateContentConstrained`
- Errors: `503 "GEMINI_API_KEY is not set on this Hermes host"`;
  `502 "Google rejected the token request (HTTP N)"` / `"Could not reach Google"` /
  `"Google returned an unreadable token response"`; `503` proxy misconfig; `429` (20/min).
- Client connect: append `access_token=<token>` to `websocket_url` as a query item
  (`GeminiLiveToken.swift:107-120`; Qwen uses a header instead). Then send the setup frame (below) and
  wait for `setupComplete`.

**Gemini Live wire (JSON text frames, not OpenAI Realtime):**
- Client → server:
  - setup: `{"setup":{"model":"models/gemini-4-live","generationConfig":{"responseModalities":["AUDIO"],"speechConfig":{...}?,"thinkingConfig":{...}?},"systemInstruction":{"parts":[{"text":"..."}]},"tools":[{"functionDeclarations":[...]},{"googleSearch":{}}],"realtimeInputConfig":{"automaticActivityDetection":{"disabled":false},"activityHandling":"START_OF_ACTIVITY_INTERRUPTS"},"sessionResumption":{"handle"?},"contextWindowCompression":{"slidingWindow":{}},"inputAudioTranscription":{},"outputAudioTranscription":{}}}`
    (`GeminiLiveProtocol.setupMessage` L102; model string must be `models/<name>`).
  - audio: `{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=16000","data":"<base64 PCM16 mono 16 kHz>"}}}` (L159).
  - end of speech/mute: `{"realtimeInput":{"audioStreamEnd":true}}`.
  - text turn: `{"clientContent":{"turns":[{"role":"user","parts":[{"text":"..."}]}],"turnComplete":true}}`.
  - image (camera): `{"realtimeInput":{"video":{"mimeType":"image/jpeg","data":"<base64>"}}}`.
  - tool response: `{"toolResponse":{"functionResponses":[{"id":...,"name":...,"response":{...},"scheduling"?: "WHEN_IDLE"|"SILENT"}]}}`.
- Server → client (decoded at `GeminiLiveProtocol.swift:327-375`):
  - `setupComplete`, `goAway`, `resumptionUpdate`
  - `serverContent`: `modelTurn.parts[].inlineData` (base64 PCM16 audio at **24 kHz**),
    `outputTranscription`, `inputTranscription`, `interrupted`, `turnComplete`,
    `generationComplete`, `interactionStatus` (`IN_PROGRESS`/`IDLE`), `waitingForInput`
  - `toolCall.functionCalls[]`, `toolCallCancellation.ids[]`
- iOS starts a session by sending setup and waiting for `setupComplete`; a GoAway reconnects with the
  resumption handle.

### 3.2 Qwen Live
**Plugin:** `dashboard/api/gemini_qwen_live.py` (qwen status/token L511-541, settings L235-256,
mint L272-319).
**iOS:** `GeminiLiveTokenClient.swift` (same client class, qwen paths L126/L138),
`Shared/GeminiLive/QwenLiveSocket.swift` (request L64-72, session.update L231/L253, append L216,
server-event mapping L290-375, keepalive L120).

#### `GET /qwen-live/status`
- Response: `{"ok":true,"provider":"qwen","available":bool,"model":"qwen3.8-omni-flash-realtime"}`,
  plus `"token_plan":bool` when available, or `"reason":"no_api_key"` / a setup message when not.
- Live probe:
```json
{"ok":true,"provider":"qwen","available":false,"reason":"Set CONDUIT_QWEN_LIVE_WORKSPACE to the Alibaba Cloud workspace ID","model":"qwen3.8-omni-flash-realtime"}
```

#### `POST /qwen-live/token`
- Response:
  - `ok`: true, `provider`: `"qwen"`, `token`: string (`st-…` temporary key, or on a Bailian Token
    Plan that refuses minting the plan key `sk-sp-…` for 120 s), `expires_at`: ISO-8601 UTC,
    `model`: string, `websocket_url`: `wss://<workspace>.<region>.maas.aliyuncs.com/api-ws/v1/realtime?model=<model>`
    (or the Token Plan host `token-plan.cn-beijing.maas.aliyuncs.com`), `voice`: string
    (`Tina` default; `longanqian` on Token Plan), `token_plan`: boolean.
- Errors: `503 "Set DASHSCOPE_API_KEY on the Hermes host"`, `"Set CONDUIT_QWEN_LIVE_WORKSPACE to the
  Alibaba Cloud workspace ID"`, region/model/voice config messages; `502 "Alibaba Cloud rejected the
  temporary token request (HTTP N)"`; `429` (20/min).
- Connect: `Authorization: Bearer <token>` header; URL's `model` query already set by host.
  iOS rejects any URL that is not the expected `.maas.aliyuncs.com` host / `/api-ws/v1/realtime`
  path or a token not starting `st-` (or `sk-sp-` on the plan host) (`QwenLiveSocket.swift:64-72`).
- Wire: OpenAI-Realtime-like events with `event_id` added to each client frame
  (`QwenLiveSocket.emit` L89-93):
  - client: `session.update` (Omni: `{"type":"session.update","session":{"modalities":["text","audio"],"instructions":...,"audio":{"input":{"format":{"type":"pcm","sample_rate":16000}},"output":{"format":{"type":"pcm","sample_rate":24000},"voice":"Tina"}},"input_audio_transcription":{"model":"qwen3-asr-flash-realtime"},"turn_detection":{"type":"server_vad","threshold":0.5,"silence_duration_ms":800},"tools":[...]}}`;
    Token Plan uses flat `modalities`, `voice`, `instructions`, `input_audio_format:"pcm"`,
    `output_audio_format:"pcm"`, `turn_detection`, `tools` — L231-266);
    `input_audio_buffer.append {"audio":"<base64>"}`; `conversation.item.create` for
    `function_call_output`; `response.create`; repeated `session.update` every 120 s idle as keepalive.
  - server: `session.updated`, `response.created`, `response.audio.delta` (base64, 24 kHz),
    `response.audio_transcript.delta` / `response.text.delta`,
    `input_audio_buffer.speech_started/stopped`, `conversation.item.input_audio_transcription.completed`,
    `conversation.item.created`, `response.function_call_arguments.done`, `response.done`, `error`.
    iOS maps these into the Gemini session events (`map` L302-375).

### 3.3 GPT-Live
**Plugin:** `dashboard/api/gpt_live.py` (routes L1257-1330, create L1159-1246, status L506-521,
API path L610-625).
**iOS:** `Conduit/Voice/GPTLive/GPTLiveClient.swift` (paths L175-176, status L208-217,
createSession L220-250, answer parse L293-330), `GPTLiveConversationController.swift`.

#### `GET /gpt-live/status`
- Response: `ok`, `auth:"subscription"`, `model`, `voice`, `source:"hermes"|"plugin"`, `available`,
  `reason`, and nested `api`: `{auth:"api",model,voice,enabled,daily_limit,available,reason}`.
- Live probe:
```json
{"ok":true,"auth":"subscription","model":"gpt-live-1-codex","voice":"cove","source":"plugin","api":{"auth":"api","model":"gpt-live-1","voice":"marin","enabled":false,"daily_limit":20,"available":false,"reason":"GPT-Live on the API key is off for this profile. To allow it, set voice.gpt_live.conduit_api_billing: true in the Hermes config."},"available":false,"reason":"GPT-Live needs a working Codex sign-in on the Hermes host. Run `hermes auth` and choose OpenAI Codex."}
```
- iOS subscription availability requires `ok && available && auth=="subscription"`; API availability
  (`billing:"api"`) reads `api.available && api.auth=="api"` (L255-290).

#### `POST /gpt-live/session`
- Body (max 640 KB): `sdp` (WebRTC offer, required), `billing` (`"subscription"` default |
  `"api"`), optional `voice` (<=name rules), `history` (array of seeded items, last 40 kept),
  `briefing` (<=64 KiB, added to instructions for API / seeded for subscription),
  `greeting` (<=200 chars), `call_opening` boolean.
- Response: `ok`, `auth` (which path actually billed — must match requested), `session:{id}`,
  `transport:{type:"webrtc",sdp:"v=0..."}`, optional `source:"hermes"|"plugin"`, `voice`,
  `briefing_applied`, `briefing_clipped`, `briefing_rest`, `greeting_applied`, optional `events:"ga"`.
- Errors: `503` no Codex sign-in / API off / no calls today, `502` invalid WebRTC answer or session
  start failure, `504 "GPT-Live session timed out"`, `429`; client timeout 40 s.
- **Android:** this is WebRTC (SDP offer/answer) not WebSocket JSON; needs `libwebrtc` or a server-side
  bridge. Not feasible with the current OkHttp-only stack.

### 3.4 Grok Live
**Plugin:** `dashboard/api/grok_live.py` (status L199-214, WS `/grok-live/socket` L387-456, relay
L459+, close codes L66-71).
**iOS:** `Conduit/Voice/GrokLive/GrokLiveClient.swift` (paths L31-32, status L64-72, socket request
L76-80), `Shared/GrokLive/GrokLiveProtocol.swift` (sessionUpdate L73, frames L128-205, decode L283-345),
`Shared/GrokLive/GrokLiveSession.swift` (request/setup L369-381).

#### `GET /grok-live/status`
- Response: `ok`, `model` (`grok-voice-latest`), `voice` (`eve`), `transport:"relay"`, `available`,
  `auth` (`"subscription"` | `"api_key"` | `null`), `reason`.
- Live probe:
```json
{"ok":true,"model":"grok-voice-latest","voice":"eve","transport":"relay","available":false,"auth":null,"reason":"Grok Live needs xAI on the Hermes host: sign in with SuperGrok (`hermes auth add xai-oauth`) or set XAI_API_KEY."}
```

#### WS `/grok-live/socket`
- Query: `ticket` (required by auth), optional `profile` / `conduit_profile`.
- The plugin dials `wss://api.x.ai/v1/realtime?model=<model>` with `Authorization: Bearer <host
  credential>` and relays **every** frame verbatim (no rewriting; Conduit owns `session.update`,
  tools, audio). Frame caps: client 256 KiB, server 16 MiB. Idle 60 s closes the relay.
- Client frames follow OpenAI Realtime beta dialect (`GrokLiveProtocol`):
  - `{"type":"session.update","session":{"instructions":str,"reasoning":{"effort":"none"},"turn_detection":{"type":"server_vad","threshold":0.5,"silence_duration_ms":700,"prefix_padding_ms":300},"audio":{"input":{"format":{"type":"audio/pcm","rate":24000},"transcription":{"model":"grok-transcribe"}},"output":{"format":{"type":"audio/pcm","rate":24000}}},"tools":[{"type":"web_search"},{"type":"x_search"},...functions...],"tool_choice":"auto","voice"?}}`
  - `input_audio_buffer.append {"audio":"<base64 PCM16 24 kHz>"}` (iOS upsamples 16 k capture 3:2)
  - `conversation.item.create` (text turn / `function_call_output`), `response.create`,
    `response.cancel`; muting sends a short `input_audio_buffer.append` of silence.
- Server frames decoded: `session.updated` (accepted function names, turn detection),
  `response.created`, `response.done` (also `turnComplete`), `error`,
  `input_audio_buffer.speech_started` (→ interrupted), `input_audio_buffer.speech_stopped`,
  `conversation.item.input_audio_transcription.completed` (`transcript`, `item_id`, `status`),
  `response.output_audio.delta`/`response.audio.delta` (base64 24 kHz),
  `response.output_audio_transcript.delta`/`response.audio_transcript.delta`,
  `response.output_audio_transcript.done`/`response.audio_transcript.done`,
  `response.function_call_arguments.done`, `response.output_item.done` (function_call fallback).
- Close codes (also used by Local Live/speech relay): `4401` auth (`Dashboard sign-in required`),
  `4429` rate/open limit, `4503` no credential / not configured, `4400` refused (bad profile, upstream
  HTTP 4xx), `4502` unreachable / upstream dropped (retryable), `4500` host failure.
- Limits: 10 connects/min, 30 status/min, max 3 open relays per profile, 8 global.

### 3.5 Local Live
**Plugin:** `dashboard/api/local_live.py` (status L757-779, key L782-815, WS `/local-live/socket`
L819-853, models L899-905, chat/completions L908-1016), `local_live_agent.py`
(`/local-live/v1/tools` L633-645, `/tools/call` L647-674), `local_live_read_back.py`,
`local_live_own_model.py`.
**iOS:** `Shared/LocalLive/LocalLiveProtocol.swift` (paths L22-23, sessionUpdate L65, keepalive L81,
readiness L96, agentConfigure L119, turnDelta L169, turn/cancel frames L193-216, stopsPlayback L221),
`Conduit/Voice/LocalLive/LocalLiveClient.swift` (status L67, socket request L76-80),
`Shared/LocalLive/LocalLiveSession.swift` (first frames L479-485, readiness L708-730),
`Conduit/Voice/LocalLive/LocalLiveTurnRunner.swift`.

#### `GET /local-live/status`
- Query: `profile` (alias `conduit_profile` via `_conduit_route_profile_no_store`).
- Response:
  - `available`: boolean — dashboard token-route seam ready **and** speech server configured/valid.
  - `reason`: string|null
  - `model_path`: `"/api/plugins/conduit_push/local-live/v1"`
  - `model_name`: `"conduit"`
  - `api_key`: string|null — the Local Live key (`cll1.<profile-part>.<secret>`) **only when
    available and the speech server is configured**. Treat as a secret (never log it; iOS shows it
    for pasting into the server).
  - `speech_server`: same object as `/speech-server/status` without `ok`
    (`configured`, `available`, `url`, `has_key`, `drive_turns`, `own_model`, `model`, `voice`,
    `transcription_model`, `reason`).
  - `front_model`: `{configured,available,base_url,model,has_key,reason}` (agent mode fast model,
    `voice.local_live.front_model`).
  - `in_call`: boolean — a live Local Live call (not speak) is open on this profile now.
  - `last_request_at`: float|null — when the voice server last asked for a turn.
  - `answers_alone`: boolean — server answered by itself and plugin isn't driving turns.
- Live probe:
```json
{"ok":true,"available":true,"reason":null,"model_path":"/api/plugins/conduit_push/local-live/v1","model_name":"conduit","api_key":"<redacted cll1 key>","speech_server":{"configured":true,"available":true,"url":"ws://127.0.0.1:8765/v1/realtime","has_key":false,"drive_turns":true,"own_model":false,"model":null,"voice":null,"transcription_model":null,"reason":null},"front_model":{"configured":false,"available":false,"base_url":null,"model":null,"has_key":false,"reason":null},"in_call":false,"last_request_at":null,"answers_alone":false}
```
- Errors: `504 "Local Live status timed out"`; `400`/`403` bad profile.

#### `POST /local-live/key`
- Rotates the profile's Local Live key. Response `{"ok":true,"api_key":"cll1...."}`.
- Errors: `503` auth seam not ready; `400` profile name not allowed; `409 "Set your speech server's
  address first: the key is made for it"`; `504`.
- Note: the same key is also readable from `GET /local-live/status`; rotating invalidates the old key
  (this process immediately; other dashboard processes up to 30 s).

#### `GET /local-live/v1/models`
- Auth: **not** the dashboard cookie; `Authorization: Bearer <api_key>` (the Local Live key).
  The dashboard token-route seam (`hermes_cli.dashboard_auth.token_auth`) maps the key to a profile
  principal `local-live:<profile>`.
- Response: `{"object":"list","data":[{"id":"conduit","object":"model","owned_by":"conduit"}]}`.
- Live probe with the status key: 200 with that body.
- Errors: `401 "The voice server's Local Live key is required"`; `429`.

#### `POST /local-live/v1/chat/completions`
- Auth: Local Live key (speech server's model address points here, with `?api_key`/Bearer configured
  in the server; this route is **for the speech server**, not the phone).
- Body (max 512 KB): OpenAI chat-completions object; the newest `user` message's text is the turn
  (<=4000 chars); `stream:true` requested by the server for SSE.
- Response:
  - non-stream: `{"id":"chatcmpl-conduit-...","object":"chat.completion","created":...,"model":"conduit","choices":[{"index":0,"message":{"role":"assistant","content":...},"finish_reason":"stop"}]}`
  - stream: `text/event-stream`, chunks `{"id","object":"chat.completion.chunk","created","model":"conduit","choices":[{"index":0,"delta":{"content":...},"finish_reason":null|"stop"}]}`, SSE keepalive `: keepalive\n\n` while waiting on a slow phone turn, ends `data: [DONE]\n\n`.
    On a broken/quiet turn: `{"error":{"type":"server_error","code":"local_live_reply_failed","message":"The reply broke off before it finished."}}` then `[DONE]`; non-stream → 502 with that message.
- Semantics: the route hands the turn to the phone on its open `/local-live/socket` as
  `{"type":"conduit.turn","turn_id":"t1","text":...}`; the phone runs it as a Hermes chat turn and
  streams `conduit.turn.delta` / `conduit.turn.done` back; the SSE is what the speech server speaks.
  With no live call: fixed line `"Conduit isn't in a Local Live call right now."` (or nothing for an
  empty warmup request mid-call). With a `?mode=speak` socket open for the same words, it reads the
  words back verbatim instead of starting a turn.
- Errors: `400 "Missing or invalid 'messages' field"`; `401` bad key; `429 "Too many Local Live
  requests; try again shortly"` (120/min per profile); 502 on failed turn.

#### `GET /local-live/v1/tools` and `POST /local-live/v1/tools/call`
- Auth: Local Live key. Used by an engine running its own front model (agent mode).
- `GET /v1/tools` → `{"in_call":bool,"instructions":str|null,"tools":[OpenAI function tool objects]}`.
- `POST /v1/tools/call` body `{name, arguments}` (`arguments` object or JSON string) →
  `{"output": <string>}`. Errors: `400 "Missing or invalid 'name'"`,
  `"'arguments' must be an object or a JSON string"`, `409 "Conduit isn't in a Local Live call right
  now."`, `404 "This call has no tool named ..."`.

#### WS `/local-live/socket`
- Query: `ticket`, optional `profile`/`conduit_profile`, optional `mode=speak`.
- Relay semantics identical to `/speech-server/socket` (§4), plus:
  - `?mode=speak`: Classic voice reply voice; the socket counts as a "speaks" call, does not count as
    the single live call; words sent as `conversation.item.create` user items are remembered so the
    model route reads them back verbatim (`LocalLiveProtocol` / `SpeechServerSpeech.swift`).
  - normal: at most **one** live call per profile (per process); a second is refused (`4400
    "A Local Live call is already running on this Hermes profile"`).
  - plugin turn frames on this socket (client must answer them):
    - server→client `{"type":"conduit.turn","turn_id":"t1","text":"..."}`
    - server→client `{"type":"conduit.turn.cancel","turn_id":"t1"}`
    - client→server `{"type":"conduit.turn.delta","turn_id":"t1","text":"..."}` (<=8000 chars/frame;
      plugin caps whole reply at 32,000 chars and slices further; iOS splits at 4000 code points)
    - client→server `{"type":"conduit.turn.done","turn_id":"t1"}` (or `conduit.turn.error`)
    - client→server `{"type":"conduit.ping"}` — only resets the relay's 60 s idle timer
    - agent mode: client→server `{"type":"conduit.agent","instructions":str,"tools":[function tools]}` →
      server `{"type":"conduit.agent.ready","tools":N}`; server→client `conduit.tool.call {call_id,name,arguments}`;
      client `conduit.tool.result {call_id,output,speak?}`; server `conduit.tool.late {call_id}`;
      client `conduit.agent.note {text}` (context without a reply)
  - client session frames (before anything else): in agent mode send `conduit.agent` first, then
    `session.update`; normal mode just `session.update`:
```json
{"type":"session.update","session":{"type":"realtime","output_modalities":["audio"],
 "audio":{"input":{"format":{"type":"audio/pcm","rate":24000},
   "turn_detection":{"type":"server_vad","create_response":true,"interrupt_response":true}},
  "output":{"format":{"type":"audio/pcm","rate":24000}}}}}
```
  - server's own events are the OpenAI Realtime dialect (same decode list as Grok Live in §3.4:
    `session.created`, `session.updated`, `response.created`, `response.done`,
    `input_audio_buffer.speech_started/stopped`, `conversation.item.input_audio_transcription.completed/delta`,
    `response.audio.delta` / `response.output_audio.delta`, transcript deltas/done,
    `output_audio_buffer.clear`/`response.cancelled` → stop playback).
  - audio: client sends only `input_audio_buffer.append` with base64 PCM16 **24 kHz** (iOS upsamples its
    16 kHz capture); server sends audio deltas at 24 kHz.
  - readiness: after `session.updated`, iOS sends
    `{"type":"response.create","response":{"conversation":"none","input":[{"type":"message","role":"user","content":[{"type":"input_text","text":"conduit-ready-<uuid>"}]}]}}`
    and waits for the plugin to hand it back as a `conduit.turn` (up to 90 s); that proves the server's
    model address and key point at this plugin.
  - **What starts a session:** the speech server sends `session.created` as its first event on the
    upstream link (the plugin's `/speech-server/test` waits for exactly that type, L52/L809-825);
    the relay forwards it to the client. The client's `session.update` is answered by `session.updated`.
    `session.created` carries `session.model`, `session.audio.output.voice`/`session.voice`,
    `turn_detection` — the plugin reads these in `speech_server_abilities` (L400-418) to report
    `{model, voice, answers_alone}` in the test result (not forwarded specially on the call socket).

### 3.6 Speech server (Classic listen/speak, and test/presets)
**Plugin:** `dashboard/api/speech_server.py` (status L729-742, presets L745-749, test L765-828, WS
`/speech-server/socket` L831-888, relay L940-1054, drive logic L130-287, URL/key validation L549-672).
**iOS:** `Conduit/Voice/SpeechServerTranscription.swift` (paths L23-26, sessionUpdate L91, receive/event
handling L253-275), `Conduit/Voice/SpeechServerSpeech.swift` (paths L30-32, sessionUpdate L87,
userItem L101, speak request L418-430).

#### `GET /speech-server/status`
- Response: `ok`, `configured`, `available`, `url` (as set, `ws://...` or `wss://...`; null when
  invalid/unset), `has_key`, `drive_turns`, `own_model`, `model`, `voice`, `transcription_model`,
  `reason`. Live probe:
```json
{"ok":true,"configured":true,"available":true,"url":"ws://127.0.0.1:8765/v1/realtime","has_key":false,"drive_turns":true,"own_model":false,"model":null,"voice":null,"transcription_model":null,"reason":null}
```
- URL rules: `http(s)` is accepted and converted to `ws(s)`; bare host gets `/v1/realtime`; plain
  `ws://` only for loopback/private/link-local/Tailscale/LAN-style names, public needs `wss://`;
  cloud metadata hosts refused.

#### `GET /speech-server/presets`
- Response `{"ok":true,"presets":[...]}` — entries carry `id`, `name`, `needs_key`, `drive_turns`,
  optional `url`/`url_hint`/`docs_url`, `model`, `voice`, `transcription_model`, `models`, `voices`.
  Live probe contains `speech-to-speech` (Hugging Face), `openai-realtime`, `qwen-audio-realtime`.

#### `POST /speech-server/test`
- Dials the configured server from the Hermes host and waits up to 5 s for its first event. Always
  200 (except 429/504/setup errors) with:
  `{"ok":true,"connected":bool,"url":str|null,"latency_ms":int|null,"event":str|null,"abilities":{"model":str|null,"voice":str|null,"answers_alone":bool|null}|null,"reason":str|null}`.
- Live probe while the server was down:
```json
{"ok":true,"connected":false,"url":"ws://127.0.0.1:8765/v1/realtime","latency_ms":null,"event":null,"abilities":null,"reason":"Could not reach the speech server from the Hermes host (ConnectionRefusedError)"}
```
- `abilities.answers_alone` is true when the server has a model and its turn detection starts
  responses (`create_response` not false).

#### WS `/speech-server/socket` — Classic listen (and speech-server `drive_turns` path)
- Query: `ticket`, optional `profile`/`conduit_profile`.
- Handshake probe from the live host (server down): upgrade accepted, then closed
  `4502 "Could not reach the speech server from the Hermes host"`
  (`SPEECH_SERVER_CLOSE_UNREACHABLE`). A client should treat 4xxx as a described refusal and 4502 as
  retryable.
- Client sends OpenAI Realtime events:
  1. `session.update` for transcription only (24 kHz PCM in, no response, no voice):
```json
{"type":"session.update","session":{"type":"realtime","audio":{"input":{"format":{"type":"audio/pcm","rate":24000},
 "turn_detection":{"type":"server_vad","create_response":false,"interrupt_response":false}}}}}
```
  2. `{"type":"input_audio_buffer.append","audio":"<base64 PCM16 24kHz>"}` for each ≤1 s chunk.
  3. At end of utterance: ~0.8 s of silence as another append, then
     `{"type":"input_audio_buffer.commit"}`.
  4. Read until all started segments complete:
     - `input_audio_buffer.speech_started` (segment count)
     - `conversation.item.input_audio_transcription.delta {"delta":"..."}` (partial text)
     - `conversation.item.input_audio_transcription.completed {"transcript":"..."}` (final segment)
     - `conversation.item.input_audio_transcription.failed` (segment failure; message in `error.message`)
     - `error` (ignored if `commit_empty`/`buffer_too_small`, else last error reason)
  5. Close with normal closure when done. Idle 60 s auto-closes; client frame cap 256 KiB.
- **`drive_turns: true`** changes what the relay does with the frames on **Classic's listen/speak
  sockets** (`SpeechServerDrive`, L214-248; used when the plugin runs the turns and the server is only
  listening/TTS):
  - rewrites `session.update`: `session.setdefault("instructions", SPEECH_SERVER_SAY_INSTRUCTIONS)`
    ("You are a text-to-speech voice, not an assistant…"), and if `voice.speech_server.transcription_model`
    is set inserts `audio.input.transcription = {"model": ...}` (or beta
    `input_audio_transcription`), preserving fields the client already sent; adds configured `voice`
    to `audio.output.voice` / `session.voice`.
  - rewrites `response.create`: adds `response.instructions = SPEECH_SERVER_SAY_INSTRUCTIONS` so a
    model-bearing server reads words aloud instead of answering them.
  - On `/local-live/socket` and `/local-live/socket?mode=speak`, the equivalent behavior is handled by
    `SpeechServerDrive`/`SpeechServerOwnModel`/`local_live_read_back`: with `drive_turns:true` the
    plugin intercepts the server's model requests and runs turns over `conduit.turn` frames; with
    `own_model:true` a server that has its own model answers agent-mode calls and gets the call's
    instructions/tools in its `session.update`; with both off a server that answers by itself can
    answer without asking the plugin (`answers_alone`).
- Config's `voice` (when set) is injected into `session.update` if the client didn't name one
  (`SpeechServerSetup.update`, L176-190).

---

## 4. Classic voice relation: `/api/ws` RPC and `/api/audio` vs the plugin

Android today implements **Classic voice as host-side RPC on the main `/api/ws` gateway socket**
(`HermesRpc.call`, `net/HermesRpc.kt`):
- `voice.toggle` with `{"action":"status"}` → `{enabled, tts, available?, details?}`;
  `{"action":"on"|"off"}`; `{"action":"tts"}` toggles read-aloud
  (`ConduitViewModel.kt:803/822/834`).
- `voice.record` with `{"action":"start"|"stop","session_id":"..."}` → `{status:"recording"|"busy"|... , reason?}`;
  Hermes records on the **host** microphone and sends `voice.transcript` / `voice.partial` /
  `voice.status` gateway events (`ConduitViewModel.kt:847-866`, event handling L1709-1713).
- Android sends the resulting transcript as a normal chat prompt (`sendVoiceTranscript`, L884-890).
- These are **Hermes gateway** methods on `/api/ws`, not plugin routes — do not look for them under
  `/api/plugins/conduit_push`.

iOS Classic voice does not use those RPCs: it uses Hermes' REST/socket speech endpoints
(`/api/audio/transcribe`, `/api/audio/transcribe-stream` WS with `{"sample_rate":N}` then binary PCM16
then `{"eos":true}` → `partial` / `final` / `error`, `/api/audio/speak-stream`, `/api/audio/speak`;
`Conduit/Voice/HermesLiveTranscription.swift:8-13`, `Conduit/Voice/HermesVoiceGateway.swift:84,214,276`),
with an optional on-device/own speech server path. Its plugin additions are:
- **Speech server listen/speak**: `/speech-server/*` and `/local-live/socket?mode=speak` (§3.6, §3.5)
  — a relay so the user's own HF speech-to-speech server can be reached without exposing it; the
  listen socket returns transcripts and the speak socket returns audio for text read back verbatim
  (the server's model address points at `/local-live/v1`).
- **Voice transcript history** (`dashboard/api/voice_calls.py`, capabilities `voice-sessions`,
  `voice-tags`, `voice-summary`, `voice-chat-calls`): `POST /voice/sessions` saves a finished call's
  turns (`call_id`, `engine` ∈ `gemini-live|gpt-live|grok-live|qwen-live|local-live|classic`, `turns`
  with monotonic `index` from 0, `role`, `text`, optional `at`, assistant `cards`; optional `title`,
  `session_id`, `chat_id`, `ring_id`, `side_chat_id`) → `{session_id, written, appended, skipped, created}`;
  `GET /voice/chat-calls?chat_id=&call_id=`, `GET/POST /voice/tags` (`kind: classic|job`, `parent_id`),
  `POST /voice/archive` (`session_id`), `GET/POST /voice/summary` (`text`, `covers`). These are how a
  call gets archived/marked as a "classic" or "job" voice chat and summarized — not needed for
  playback, but required if Android should list saved calls like iOS.
- Classic voice with a speech server is therefore: either host-side `voice.toggle/record` (Android
  today, requires host mic) **or** client audio capture → `/api/audio/transcribe-stream` (or plugin
  `/speech-server/socket`) → transcript → `/api/audio/speak-stream` (or `/local-live/socket?mode=speak`).

---

## 5. Config / environment keys per provider

Read by the dashboard plugin inside the profile scope (`hermes_cli.config.load_config`, env via
`get_env_value`); these live on the **Hermes host profile**, not the phone.

| Engine | Env vars | Hermes config / plugin settings |
|---|---|---|
| Gemini Live | `GEMINI_API_KEY` (or `GOOGLE_API_KEY`), `CONDUIT_GEMINI_LIVE_MODEL` (default `gemini-4-live`), `CONDUIT_GEMINI_LIVE_API_VERSION` (`v1alpha` default, `v1beta`/`v1`) | — |
| Qwen Live | `DASHSCOPE_API_KEY` (pay-as-you-go or `sk-sp-` Token Plan), `CONDUIT_QWEN_LIVE_WORKSPACE` (required for non-plan), `CONDUIT_QWEN_LIVE_REGION` (`cn-beijing` default \| `ap-southeast-1`), `CONDUIT_QWEN_LIVE_MODEL` (default `qwen3.8-omni-flash-realtime`; plan `qwen-audio-3.0-realtime-plus`), `CONDUIT_QWEN_LIVE_VOICE` (default `Tina`; plan `longanqian`) | — |
| GPT-Live | host Codex/ChatGPT sign-in via `hermes auth` (OpenAI Codex), or `OPENAI_API_KEY` for API billing | `voice.gpt_live.model`, `.voice`, `.conduit_api_billing: true`, `.conduit_api_daily_calls`, `.base_url`, `.instructions` |
| Grok Live | `XAI_API_KEY` or host SuperGrok sign-in (`hermes auth add xai-oauth`), `CONDUIT_GROK_LIVE_MODEL` (default `grok-voice-latest`) | `voice.grok_live.model`, `.voice` (default `eve`) |
| Local Live | `CONDUIT_PUSH_PROXY` (optional outbound proxy) | `voice.speech_server: {url, api_key?, api_key_file?, drive_turns, own_model, model, voice, transcription_model}`; `voice.local_live.front_model: {base_url, model, api_key?, api_key_file?}` |
| Speech server (Classic) | same `CONDUIT_PUSH_PROXY` | same `voice.speech_server` block (`url`, `api_key` / `api_key_file`, `drive_turns`, `own_model`, `model`, `voice`, `transcription_model`) |
| Calls | — | per-profile `conduit-calls.json` in the Hermes home (managed by `/calls` PUT); push relay pairing from the plugin's pairing state |
| Web search (Gemini lookups) | whatever Hermes' web tools use (SearXNG/Firecrawl/Tavily…) | — |

Host currently: `voice.speech_server.url = ws://127.0.0.1:8765/v1/realtime`, `drive_turns: true`,
no key, no model/voice/transcription_model; `voice.local_live.front_model` unset.

---

## 6. WebSocket relay details shared by `/speech-server/socket`, `/local-live/socket`, `/grok-live/socket`

- Frames are UTF-8 JSON text frames; **audio is base64-encoded PCM16 inside JSON**, not binary frames
  (a binary frame from the client is forwarded verbatim to the upstream, but the standard protocol and
  iOS both use JSON).
- Limits: client frame ≤ 256 KiB (larger → close `1009 Frame too large`); upstream frame caps:
  speech server/local live 4 MiB, Grok 16 MiB. Idle: no client frame for 60 s → close
  `1000 Idle for too long` (iOS sends `conduit.ping` every 20 s on Local Live; any audio also counts).
- Concurrency: max 3 open relay connections per profile, 8 host-wide; connect rate 30/min
  (`429`-equivalent close `4429`); Local Live live calls: exactly 1 per profile.
- Close codes: `4401` dashboard sign-in required / unauthorized; `4400` refused (not configured, bad
  profile, upstream 4xx, another call running); `4429` too many connections; `4503` not configured/no
  credentials; `4502` upstream unreachable/dropped; `4500` host/relay failure. Upstream 3000-4999
  codes are mapped to `4400` with the upstream code in the reason; normal 1000-1014 closes are
  forwarded (1005/1006/1015 become 4502).
- Dialect de-duplication: the speech-server relay watches for servers that send both beta
  (`response.audio.delta`) and GA (`response.output_audio.delta`) names; it keeps the first name a
  connection uses and drops the duplicate (plus `response.audio.done` /
  `response.output_audio.done`, `response.audio_transcript.*` / `response.output_audio_transcript.*`,
  `response.text.*` / `response.output_text.*`). Clients should accept either name.
- Handshake/auth probe (2026-12-17, speech server down):
  `wss://hermes-web.gophernuttz.us/api/plugins/conduit_push/speech-server/socket?ticket=<ticket>` with
  the dashboard cookie opened, then closed `4502 "Could not reach the speech server from the Hermes
  host"`; `/speech-server/test` returned the same reason with `connected:false`.

---

## 7. Android implementation notes

### What is feasible now (no new heavy dependencies)
1. **Calls settings/monitoring (REST)** — feasible with `HermesApi` plus `put`/`delete` helpers:
   - `GET /calls`, `PUT /calls` settings screen (honor `bounds` and `rules_max`; send only keys read).
   - `PUT /calls/presence` (renew during any voice call; 0 at end) and `POST /calls/outcomes`
     (when ring delivery exists).
   - `GET /calls/waiting`, `POST /calls/waiting/answer` (if answering from a call UI) and
     `GET /calls/rings` polling if Android should ring for Hermes calls. Note `POST /calls/test` gives
     useful diagnostics now even before ringing works.
   - `POST/PUT/DELETE /calls/watches` once calls can be started/watch-gated; watch id is 24 hex.
   - Treat 409 detail containing `paired` as "not paired" and other 409 as "calls off"
     (`HermesCalls.swift:920-937`).
2. **Local Live / speech-server relay (WS JSON)** — feasible with OkHttp `WebSocket`:
   - `GET /local-live/status` (and `/speech-server/status`, `/speech-server/test`, presets) to light up
     a settings screen; host currently reports Local Live available and speech server configured but
     refusing connection (`ConnectionRefusedError`), so a call will close `4502` until the HF server
     starts.
   - Dial `/local-live/socket?ticket=...` (and `&profile=` when not default) with OkHttp's
     `httpUrl(subPath)`; send `session.update`, then stream `input_audio_buffer.append` of base64
     PCM16 **24 kHz**, and handle `conduit.turn` → run the turn in the chat (`prompt.submit`/streamed
     deltas) → send `conduit.turn.delta`/`conduit.turn.done`; expect `session.created` then
     `session.updated`; send `conduit.ping` on a 20 s timer; stop on server `response.audio.delta`
     (`24 kHz` PCM16 base64) and playback with `AudioTrack`.
   - Classic speech-server listen: `/speech-server/socket?ticket=...` with transcription-only
     `session.update`, 24 kHz append + trailing silence + `input_audio_buffer.commit`, collect
     `conversation.item.input_audio_transcription.delta/completed`; Classic speak:
     `/local-live/socket?mode=speak` with `conversation.item.create` user text +
     `response.create`, play `response.audio.delta`, cancel with `response.cancel`. `drive_turns:true`
     is already set on the host, so the relay rewrites session/response instructions for a TTS-only
     speech server.
   - Audio work needed: `RECORD_AUDIO` permission, `AudioRecord` 16 kHz mono PCM16 with 3:2 upsample to
     24 kHz (iOS `GrokInputUpsampler` pattern), `AudioTrack` 24 kHz playback, mic mute handling and a
     keepalive while muted. Android has neither today (only `TextToSpeech` `ui/Speaker.kt`).
3. **Grok Live** — same WS relay mechanics as Local Live (different upstream): `/grok-live/socket`,
   OpenAI Realtime session.update/append/response.create and `response.audio.delta` decode, but host
   currently has no xAI credentials (`available:false`). Implementation cost is low once a generic
   Realtime WS client exists; gate by `/grok-live/status`.
4. **Gemini Live / Qwen Live** — feasible as WS clients **if** the host has a key: status → token →
   connect directly to provider WSS. Gemini needs its own non-OpenAI protocol (`setup`,
   `realtimeInput.audio` 16 kHz, `setupComplete`, `serverContent`, 24 kHz audio). Qwen needs Bearer
   header + OpenAI-like frames with `event_id` and `response.audio.delta` mapped to 24 kHz audio
   (~same shape as Grok/Local). Neither is usable on the current host (`gemini-live` no key;
   `qwen-live` missing workspace); show the host's `reason` rather than hardcoding copy.
5. **GPT-Live** — **not feasible** with OkHttp/WebSocket: requires a WebRTC peer (`sdp` offer/answer,
   `transport.type: "webrtc"`), i.e. a `libwebrtc` Android dependency or server-side relay. Defer;
   surface `/gpt-live/status` as unavailable.
6. **Voice history** (`/voice/*` in `voice_calls.py`) — pure REST, same client; add only if Android
   needs to list/archive/summarize saved calls.

### Transport/implementation cautions
- Add `HermesApi.put(path, body)`, `delete(path)`, and a `wsRequest(path, query)` helper that returns
  an OkHttp `Request` built from `httpUrl(path)` with `X-Conduit-Client` and the auth header (cookies
  come from the shared jar). Never construct `wss://` URLs for OkHttp (`HermesApi.wsUrl` note).
- Always mint a fresh ticket (`mintTicket()`) before each WebSocket dial and add `?ticket=` (URL-encode);
  add `profile` only when not `"default"` (use `conduit_profile` if the plugin advertises
  `dashboard-profiles`; both names work server-side).
- Set per-call timeouts: status/token 12-20 s (`GeminiLiveTokenClient.defaultTimeoutMilliseconds=12s`,
  token 20 s), GPT session 40 s, speech-server test ~15 s, local-live status 30 s. `HermesApi`'s shared
  client has `readTimeout(0)` — do not let a stuck status hang UI.
- Validate token URLs before dialing: Gemini `wss://…BidiGenerateContentConstrained` + `access_token`
  query; Qwen host must end `.cn-beijing.maas.aliyuncs.com` or `.ap-southeast-1.maas.aliyuncs.com`
  with path `/api-ws/v1/realtime` and token `st-` (or `sk-sp-` only on the token-plan host).
- Close plugin WS sockets on lifecycle pause/destroy; the host frees a relay slot after 60 s idle and
  enforces 3 per profile / 8 host-wide. On close code: `4502` retryable (server down/upstream lost),
  `4401` re-login, `4429` back off, `4503` show config reason, `4400` show reason (bad profile,
  another Local Live call, upstream refused).
- Base64 PCM16 audio: keep chunks ≤ ~64 KB base64 per frame (host cap 256 KiB), append in
  `input_audio_buffer.append` events; do not send binary frames.
- Calls `GET /local-live/status` includes the `cll1` key in the response: keep it out of logs,
  crash reports, and `Log.d` output; it is a per-profile bearer credential.
- No `.kt` changes were made by this document; it is the contract only.
