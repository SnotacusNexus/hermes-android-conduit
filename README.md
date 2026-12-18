# Hermes Conduit for Android

![Hermes Conduit icon](branding/preview_sheet.png)

A native Android client for [Hermes Agent](https://github.com/NousResearch/hermes-agent) — the
Android port of [Hermes Conduit](https://github.com/kaishi00/hermes-conduit) (the iPhone / iPad /
Apple Watch app, MIT). **Kotlin + Jetpack Compose, zero WebView chrome, zero Chromium.**

It speaks the Hermes gateway's JSON-RPC 2.0 WebSocket protocol (`/api/ws`) and the `conduit_push`
plugin's REST surfaces directly — the same contracts the iOS app and Conduit for desktop use.
60 Kotlin files, ~41k lines, `app.hermesconduit`, minSdk 26, targetSdk 34.

> iOS parity is done. The repo is now in post-parity extras and **the phone-agent device channel**:
> an out-of-band control link that lets Hermes drive a rooted phone without adb. See
> [The edge: the phone becomes the agent's hands](#the-edge-the-phone-becomes-the-agents-hands).

---

## What it can actually do

### Chats & streaming

- Session list, new chat, resume with history, streaming deltas, reasoning fold, tool-call rows,
  interrupt, steer mid-turn, generation fence, context meter, usage dialog, compress-now, queue strip
- Markdown: fenced code with syntax highlighting, tables, task boxes, blockquotes, links — plus
  **LaTeX (KaTeX) and Mermaid diagrams** rendered offline via bundled assets
- Rich cards + boards (schema v7): checklists with taps, diffs, review sheets, multi-decision
  sheets with per-decision notes, one-pass `/boards/taps` submit
- Approvals, clarify questions (choice buttons), slash-command suggestions → `slash.exec`
- Branch from a message, rename / archive / delete, in-chat search, copy, read aloud (TTS)
- Attachments: photo picker, file picker, camera capture, audio file, paste clipboard image,
  share-to-Conduit (text / images / PDF / files, up to 16 MB, multiple), staged chips
- Image mosaic in transcript + swipeable pinch/double-tap viewer, save to gallery, share
- Chat extras: done marks, unread / last-visible, mute, live-steps / live-work "working…" line,
  usage extras (cost/speeds/context baseline), history paging, predict chips, side question
- HTML `::preview{file="…"}` directives → in-app WebView dialog; Live Pages `::page{id v}` directive

### Voice

- **Classic voice mode**: push-to-talk, `voice.toggle` / `voice.record` / `voice.transcript`, TTS
- **Local Live calls**: the `?mode=speak` socket relay — 24k PCM16 mic capture, streaming playback,
  barge-in, greeting-on-ready, transcripts, agent-mode toggle, cards on call
  (see `docs/CONTRACT_VOICE.md`, `docs/SPEECH_SERVER.md`)
- "Read aloud via speech server" card in Voice

### Bots, Rooms, Pulse, Tasks, Inbox

- **Bots**: roster grid/list with avatars, canonical Bot Chat, overview (plugin status, Work/Holds,
  skills), create / edit / duplicate / delete, avatar upload, workstream actions + settings,
  holds/policy edit
- **Rooms** (group chats): `groups.*` RPC, invites, drafts, members/people, approvals, context
  settings, leave / disband (`docs/CONTRACT_ROOMS.md`)
- **Pulse**: feed / cards / actions / undo, Learned, Left out, Memory, Settings (report times, brief
  time, timezone, quiet/night, budgets, model picker, profiles, toggles, backfill), Followups tab;
  reports `Pulse · Off` when the plugin's pulse is off (`docs/CONTRACT_PULSE.md`)
- **Tasks** (kanban plugin, `/api/plugins/kanban/*`): boards, lanes, task detail, edit, comments,
  runs, live-events WebSocket (● live) with poll fallback, reclaim/reassign/specify/estimate/worker
  log/attachment upload, board admin (`docs/CONTRACT_TASKS_FEEDS.md`)
- **Inbox / Feeds**: feed list, report filters (severity, q, unread), listener card + configure
  dialog, rotate token (shown once), feed settings sheet

### Host surfaces

- **Artifacts** + pins, mobile media preview, artifact AV playback (video / audio / image streaming)
- **Live Pages**: list + publish, `window.hermes.storage` JS bridge (`get/set/remove/keys`, 500-key
  cap), Data editor dialog, Present slides runtime (`slides-v1`), navigation isolation
- **Workspace**: files browser + text viewer/editor, git read views + write actions
  (init / stage / unstage / discard / commit / branch switch / pull / push / fetch), review changes,
  port-preview WebView relay (`conduit_push/workspace/preview/{port}/{path}`)
- **Host terminals**: `/terminals*` + WebSocket, terminal settings dialog, pread resize frames
- **Waiting**: approvals, questions, workstreams, bot questions/replies (15 s poll; approve/deny,
  answer)
- **Profiles**, model picker, cron jobs (list, create, pause/resume/remove), MCP server status,
  skills browser, tools screen (toolsets ✓/○)
- **Memory & personality viewer**: `GET /memory/context` markdown snapshot + recall field,
  `GET /personality` (SOUL.md)
- **Preferences sync** (`/conduit-prefs`): view, export (copy / share / save to Downloads), import
  (paste JSON / pick file / clipboard, replace switch)
- **Media models**: `image_gen` / `video_gen` pickers (`/media-models/{kind}`)
- **Event routes**: rules list, enable toggle, delete, matched-event log, Add dialog
- **Settings**: connection (URL, username/password, bearer token, extra headers), notifications,
  speech server (status + presets + Test), About + in-app updates

### Android-native, where the OS is the point

- **Foreground service** (`HermesConnectionService`, `specialUse`) keeps the socket alive; boot
  auto-reconnect (`BootReceiver`) + WorkManager watchdog (`ConduitWatchdog`)
- **Notification actions**: approve / deny, clarify choice buttons + free-text RemoteInput, reply
  from the shade (up to 2 recent chats); `NotificationActionReceiver`, `ReplyReceiver`
- **Home-screen widgets**: Pulse (top card + Done / Not now), Inbox unread (+ All read), Bots grid,
  Plan limits; **Quick Settings tile** "Talk to Hermes"
- App shortcuts (New chat, Ask Hermes, Talk, Pulse, Bots, Inbox), share target, `conduit://` deep
  links (`new?text=…`, `chat/<id>`), `conduit://connect` setup links
- **In-app updates**: `download.gophernuttz.us/api/files` → download → installer intent; daily
  silent check + banner; Settings → About → Updates
- **Security**: credentials in Keystore-backed EncryptedSharedPreferences (`conduit_secure`),
  optional biometric app lock, encrypted extra headers applied to REST + all WS handshakes
- **Tablet / foldable two-pane** (≥600 dp) + hardware keyboard shortcuts
  (Ctrl+N / K / F / W / B / R, Esc)
- Material You dynamic colour toggle, theme picker, launcher icon: Android robot head silhouette +
  gold headphone band + Android-green earcup orb (adaptive, round, monochrome, legacy mipmaps;
  sources in `branding/`)

### iOS-only by nature (doesn't port)

Apple Watch, CarPlay, Live Activities, HealthKit, iCloud, App Clips, the Shortcuts app, SF Symbols.
The iOS feature map is otherwise fully covered — see `ROADMAP.md`.

**Android Auto parity** is planned separately (CarPlay → AA mechanisms, sideload-visibility
verdicts, phasing): see `docs/CONTRACT_ANDROID_AUTO.md` and the Android Auto checklist in
`ROADMAP.md`. Not built yet.

---

## The edge: the phone becomes the agent's hands

`docs/PHONE_AGENT_STUDY.md` is the full feasibility study. Verdict: **build the bridge, not the
brain** — the host LLM plans, the phone executes, and the transport is **the app's own outbound
connection** (no USB, no adb, no inbound server; works behind NAT and re-dials itself).

**Why:** wireless adb is flaky — the mDNS serial, rotating port, and off-after-reboot. Everything in
the daily dev loop should go over the app's own socket. adb stays only for fastboot / recovery /
first install / bootlooping rescue.

### Phase 0+1 — Device Channel (`conduit_phone_device`)

Plugin side is live: `conduit_push` v0.290.2+ has `/api/plugins/conduit_push/device/{next,result,stop,state,ops}`
(plain HTTP long-poll, 90 s request TTL, 12 MB result cap, audit log), caps `device-channel` /
`device-shell`, and the Hermes tool **`conduit_phone_device`**.

| Op | What Hermes gets |
|---|---|
| `info` | model, Android version, root state, battery, screen, uptime |
| `screencap` | PNG of the phone screen, returned as a vision image |
| `shell` | `su -c` command → stdout / stderr / exit / ms, timeout, output capped |
| `input` | tap, swipe, text, keyevent |
| `ui_dump` | `uiautomator` XML hierarchy |
| `intent` | `am start` / explicit intents |
| `logcat` | logcat tail (lines / tag) |
| `wait` | host-side queue wait, no device round-trip |

Android side (in progress): long-poll loop in the foreground service, Settings → **Device control**
master switch (default off), `su` op executors, persistent "Hermes device channel active"
notification with Turn off. Requests carry a consent prompt and a Stop — same model as
`conduit_user_computer`.

### Phase 2b — Root Stealth Manager

Owner's rule: **whether a phone is rooted is nobody's business but its owner's.** The device agent
doubles as an active Magisk / root-hiding manager (study §9), gated behind its own `device-stealth`
opt-in (default off, destructive steps ask on the phone, everything audited):

| Op | Job |
|---|---|
| `stealth.status` | one-call report: Magisk version, DenyList size/policy, Manager hidden?, Zygisk / Shamiko / Zygisk Assistant modes, Tricky Store keybox validity, PIF + sensitive_props config, module states |
| `stealth.denylist ls/add/rm` | read / edit the DenyList per app (incl. `pkg:process` entries) |
| `stealth.module enable/disable` | toggle modules (PIF, Shamiko, Tricky Store, …) without the Manager GUI |
| `stealth.app_reset <pkg>` | for an app that cached a "rooted" verdict: `pm clear`, force-stop, relaunch, re-verify |
| `stealth.verify` | read / trigger a Play Integrity check after changes (BASIC / DEVICE / STRONG) |
| `stealth.keybox` | inspect / swap the Tricky Store keybox, report attestation |
| `stealth.props` | review / set PIF + sensitive_props spoof fields |
| `stealth.pif_refresh` | refresh PIF config/cache after a module or keybox change |
| `stealth.third_party` | run an installed module's `action.sh` for the same job done natively |

Then: **Phase 2** — AccessibilityService UI tree + gestures (no root), NotificationListener,
MediaProjection, and the Android side of `/phone/*` (calendar, alarms, shortcuts, contacts, photos,
location, health) so the existing host tools work on Android. **Phase 3** — install/files/UI
automation loop with a live "Hermes is using this phone" status.

### Head-unit Vehicle Module v0 (`vehicle-module/`)

A small standalone APK (`app.hermesconduit.vehicle`) for the Q91/AC8227L head unit: a foreground
service with a runtime `BroadcastReceiver` on the xygala canbus broadcasts (`xy.auto.canbus.RX_DATA_CON`
raw frames + air/outtemp/key/cmd supplements), a `canbox_rx_uart` parser (`2E | b1 | len | payload | checksum`,
checksum `~sum & 0xff`), a 200-frame ring buffer and a long-poll client for the same device channel
(`caps=vehicle` → `vehicle status | read | can_monitor`). Rootless; read-only. Details and live
findings: `docs/HEADUNIT_VEHICLE_MODULE.md` §12. Build: `cd vehicle-module && ./gradlew :app:assembleDebug`
(Java 17 + Android SDK 34).

### What it will never do

No local LLM on the phone (5.6 GB RAM — 7–9B models don't fit; host plans, phone executes), no
unattended GUI agent loop (SOTA benchmark bots are ~66–73%; a human stays in the loop), no inbound
public server on the phone, no bootloader / factory reset / PIN / accessibility-grant tampering.
Security model, state-of-the-art survey (DroidRun, AndroidWorld, Mobile-Agent-v3, Open-AutoGLM,
Shizuku, Tasker+AutoInput, Gemini device assistance) and the full capability matrix live in
`docs/PHONE_AGENT_STUDY.md`.

---

## Build

Requires **JDK 17** and the **Android SDK** (platform 34, build-tools 34.0.0).

```sh
export ANDROID_HOME=$HOME/Android/Sdk
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Gradle 8.9 wrapper, AGP 8.5.2, Kotlin 2.0.21, Compose BOM 2024.10.01, minSdk 26, targetSdk 34.

### Releases

Signed APKs are published on **GitHub Releases**:
[`github.com/SnotacusNexus/hermes-android-conduit/releases`](https://github.com/SnotacusNexus/hermes-android-conduit/releases/latest)
(`hermes-conduit-<ver>.apk` and `hermes-vehicle-module-<ver>.apk`, plus `SHA256SUMS.txt`).

```sh
git tag v0.2.0 && git push origin v0.2.0     # triggers .github/workflows/release.yml
# or: Actions → Release → Run workflow, type the tag
```

The workflow builds both release APKs, signs them with the `KEYSTORE_*` repository secrets, verifies
the signatures with `apksigner`, and attaches them to the GitHub Release. `ci.yml` builds and
unit-tests the app and vehicle module on every push to `main` and on PRs. Local `assembleRelease`
builds without `KEYSTORE_FILE` fall back to the debug key so they stay installable.
Update APKs are also mirrored through the download portal
(`https://download.gophernuttz.us`) and the app updates itself from there.

First run: point it at a Hermes dashboard (base URL + username/password or bearer token). Or share a
`conduit://connect?url=…&username=…` link.

## Protocol in one breath

- REST: `POST /api/auth/ws-ticket` → single-use ticket (30 s)
- WS: `GET /api/ws?ticket=…` → newline-delimited JSON-RPC 2.0, first event `gateway.ready`
- `conduit_push` plugin REST under `/api/plugins/conduit_push/…` (pulse, feeds, voice, pages,
  workspace, terminals, waiting, device, conduit-prefs, media-models, event-routes, …)
- Dedicated sockets: `local-live/socket` (voice), `terminals/socket`, kanban events WS
- Authoritative contract: `hermes-agent` `apps/shared/src/gateway-contract.generated.ts`; reference
  Swift client: `hermes-conduit/Conduit/Services/HermesClient.swift`

## Repo map

| Path | What's in it |
|---|---|
| `app/src/main/java/app/hermesconduit/` | Kotlin sources: `ui/` (Compose screens), `net/` (REST, RPC, sockets), `model/`, `data/`, services, receivers, widgets |
| `vehicle-module/` | Standalone head-unit APK (`app.hermesconduit.vehicle`): canbox RX_DATA_CON capture + `vehicle` device-channel ops (v0) |
| `docs/CONTRACT_*.md` | Live contracts for chat extras, voice, cards, pulse, tasks/feeds, bots, rooms |
| `docs/EXTRA_FEATURES.md` | Ranked post-parity backlog (all 15 top items shipped) |
| `docs/PHONE_AGENT_STUDY.md` | On-device phone agent / out-of-band adb alternative + root stealth manager |
| `docs/SPEECH_SERVER.md` | Local speech-to-speech server setup |
| `docs/PARITY_PLAN.md` | iOS → Android feature map and what was deferred |
| `ROADMAP.md` | Checked-off feature inventory |
| `AGENT.md` | Handoff notes for the next session/agent (build, slot budget, deferrals) |
| `branding/` | Launcher icon sources + preview sheet |

## License

MIT — see `LICENSE`. Upstream iOS app: [kaishi00/hermes-conduit](https://github.com/kaishi00/hermes-conduit) (MIT).
