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
  data/ConnectionStore.kt  SharedPreferences: base_url, token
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
- Token is stored in plain SharedPreferences (TODO: EncryptedSharedPreferences).
- Fields arrive camelCase or snake_case in places; prefer tolerating both (`str()` helpers).
