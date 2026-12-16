# Hermes Conduit for Android

A native Android client for [Hermes Agent](https://github.com/NousResearch/hermes-agent),
a port of [Hermes Conduit](https://github.com/kaishi00/hermes-conduit) (the iPhone/iPad/Apple
Watch app, MIT) to Android.

Kotlin + Jetpack Compose. No Chromium, no WebView: the app speaks the Hermes gateway's
JSON-RPC 2.0 WebSocket protocol directly (`/api/ws`), the same contract the iOS app and
Conduit for desktop use.

## Status

Work in progress. Today's slice:

- Connect to a Hermes dashboard (base URL + optional bearer API token)
- Session list (`session.list`), new chat (`session.create`), open a chat (`session.resume`)
- Streaming replies: `message.start` / `message.delta` / `reasoning.delta` /
  `message.complete` events, `prompt.submit`, `session.interrupt`

Everything else in the iOS feature map (attachments, artifacts, voice, approvals, clarify,
cron, kanban, terminals, notifications…) is still to port. See `ROADMAP.md`.

## Build

Requires JDK 17 and the Android SDK (platform 34).

```sh
export ANDROID_HOME=$HOME/Android/Sdk
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Protocol

The gateway contract is defined in hermes-agent
(`apps/shared/src/gateway-contract.generated.ts`, generated from `tui_gateway/contracts`):

- REST: `POST /api/auth/ws-ticket` → `{"ticket": "..."}` (single-use, 30 s)
- WS: `GET /api/ws?ticket=...` — newline-delimited JSON-RPC 2.0
- After open the server sends an `event` with `type: gateway.ready`
- Requests: `{"jsonrpc":"2.0","id":1,"method":"session.list","params":{...}}`
- Events: `{"jsonrpc":"2.0","method":"event","params":{"type":..., "session_id":..., "payload":{...}}}`

## License

MIT — see `LICENSE`.
