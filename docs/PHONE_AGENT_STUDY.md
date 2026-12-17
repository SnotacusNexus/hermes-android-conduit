# Phone Agent Study — an on-device (rooted) agent as a companion to desktop Hermes

Question (Alpha): would it be worth building an *agent on the phone* that can manipulate the phone
(rooted especially), as a companion to the desktop Hermes — able to do some/all of the same kinds of
things from/on the phone? How would it work, what is feasible, is it worth doing?

A second, equally motivating problem: **adb / wireless debugging is unreliable** on this device
(serial rotates with the mDNS port, wireless debugging dies on reboot, lockscreen/Doze drops it —
`AGENT.md:1132-1133`). So any answer also has to say how to reach the phone **without adb** to do
the same jobs.

Scale: **Effort** S ≈ <1 day, **M** ≈ 1–3 days, **L** ≈ 3+ days. **Value** high / med / low.
Evidence is from the tree (`app/`, plugin `~/.hermes/plugins/conduit_push/`, iOS `~/src/hermes-conduit/`)
and from the live device (adb, 2026-12-17). This is a study, not a spec.

**Verdict in one paragraph.** Build **the bridge, not the brain**. The phone does not need its own
LLM: the host Hermes already sees, plans and asks; what is missing is a **device channel** so Hermes
can act on the phone the way `conduit_user_computer` already acts on Alpha's PC, and so the dev
loop no longer depends on adb. The app already has the hard parts — an outbound WebSocket to a
public gateway URL, a `specialUse` foreground service that survives in background (`isForeground=true`
observed), a reconnect/watchdog/boot path, a ticket-authenticated plugin WebSocket
(`/local-live/socket`), an in-app APK updater, and the sealed `/phone/*` sync contract with desktop
tools (`conduit_calendar`, `conduit_phone`, `conduit_contacts`, `conduit_photos`). What is missing
is (a) a request/response "do this on the phone" channel in the plugin + app, (b) Android callers
for the phone-data routes (iOS-only today), and (c) consent UX. On-device LLM runtime: no (5.6 GB
RAM, 1.6 GB free, mid-range SoC; 9B GUI models don't fit; small models are too weak for multi-step
UI). Third-party glue (Termux, Shizuku, Tasker): stopgaps only. Proposed MVP: a `/device/socket` (or
`/device/next` long-poll) carrying `info, shell(su), screenshot, input, intent, logcat, file, apk`
with per-chat approval and an on-screen bar + Stop — ~M effort, reuses 80% of existing plumbing.

---

## 1. Device facts (measured)

| Fact | Value | How |
|---|---|---|
| Model / board | `moto g stylus 5G - 2023`, board `genevn`, `motorola/genevn_g/genevn:14/U1TGNS34.42-86-2-12/...` | `getprop` |
| Android | 14 (SDK 34) | `ro.build.version.release/sdk` |
| SoC / ABI | `SM6450` (Snapdragon 6 Gen 1), arm64-v8a + armeabi-v7a, 8 cores 0–7 online, max 1.80 GHz | `getprop ro.soc.model`, `/proc/cpuinfo`, `cpuinfo_max_freq`, `cpu/online` |
| RAM | **5,632,824 kB total**, ~1.66 GB available (`MemAvailable`); `zram-swap-manager` Magisk module present | `/proc/meminfo` |
| Root | **Yes** — `su -c id` → `uid=0(root) … context=u:r:magisk:s0`; `/product/bin/su -> ./magisk`; **Magisk 30.7 (30700), MAGISKSU** | `su -c id`, `magisk -v/-V`, `ls -lZ` |
| Boot state | `ro.boot.flash.locked=1`, `ro.boot.verifiedbootstate=green` (locked bootloader, root via Magisk) | `getprop` |
| Magisk modules | 33 dirs incl. `playintegrityfix`, `tricky_store`, `zygisk_lsposed`, `zygisk_shamiko`, `zygisk-assistant`, `adb_root`, `selinux_permissive`, `systemless-degoogler`, `ssh`, `hosts`, `callrecorder-skvalex`, `zram-swap-manager`, `quickswitch` | `su -c ls /data/adb/modules` |
| Integrity | Root + Zygisk + LSPosed + PIF/tricky_store installed; `com.henrikherzig.playintegritychecker`, `gr.nikolasspyr.integritycheck`, `rikka.safetynetchecker` installed. Alpha reports all verdicts fail. | `pm list packages` |
| adb | Device shows as serial **`adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`** (mDNS TLS pairing; the `(2)` suffix is the rotating port hint). `adb shell` is uid 2000 `shell`, not root (despite `adb_root` module). | `adb devices -l`, `adb shell id` |
| Doze / power | `mState=ACTIVE mLightState=ACTIVE`, battery 76%, uptime ~4.1 days | `dumpsys deviceidle battery`, `/proc/uptime` |
| Conduit builds | `app.hermesconduit` **0.1.0** (dev build from this repo; `HermesConnectionService` running, `isForeground=true`, `foregroundId=2001`, `types=40000000` = specialUse) and `app.cogwheel.conduit` **4.3.2** (store/release) | `dumpsys package`, `dumpsys activity services` |
| Automation apps | **Termux 0.118.3** (`com.termux`) + `com.termux.gui`; **no** Termux:API, **no** Shizuku, **no** Tasker/MacroDroid/Automate, **no** KernelSU | `pm list packages -3` |
| Accessibility | Only `ch.deletescape.lawnchair…LawnchairAccessibilityService`. No automation accessibility service. | `settings get secure enabled_accessibility_services` |
| Notification listeners | Android Auto, KDE Connect (`org.kde.kdeconnect_tp`), Moto launcher, Home Assistant | `settings get secure enabled_notification_listeners` |
| VPN/remote tools present | `com.wireguard.android`, `com.zerotier.one`, `org.torproject.android`, `org.connectbot`, `org.galexander.sshd`, `ru.meefik.linuxdeploy`, `org.woheller69.whisper` (whisper.cpp) | `pm list packages -3` |

Takeaways: root is real and cheap here (`su -c` works without a prompt through adb-shell path),
the device is a **6 GB RAM mid-range phone** so local LLM is not viable, and the automation
third-party stack Alpha might have expected (Shizuku/Tasker/Termux:API) is **not installed** —
except Termux itself.

---

## 2. What already exists on this stack

### 2.1 Plugin routes (`~/.hermes/plugins/conduit_push/dashboard/api/phone_data.py`)

All routes are under `/api/plugins/conduit_push` and are profile-scoped (`_run_scoped`) with
`Cache-Control: no-store`.

| Route group | Routes (line) | Direction | Capability ids (`capabilities.py`) |
|---|---|---|---|
| Phone data (calendar, reminders, alarms, contacts, photos, shortcuts, Focus/status) | `GET /phone/status` (:1064), `POST /phone/key` (:1071), `POST /phone/ingest` (:1079), `POST /phone/exchange` (:1087), `POST /phone/wipe` (:1095) | phone → host (sealed ingest), host → phone (sealed exchange answer) | `phone-sync` (245), `phone-alarms` (246), `phone-contacts` (247), `phone-shortcuts` (250), `phone-contact-edits` (253), `phone-photos` (256), `phone-turn-status` (259), `phone-health-profiles` (268) |
| Location | `GET /location/status`, `POST /location/key|ingest|wipe|maps/{id}`, `GET /location/reads|rules`, `POST|DELETE /location/rules/{id}`, `GET|POST /location/maps/{request_id}` | both | `location-sync`, `location-locate`, `location-profiles` (260-264) |
| Health | `GET /health/status`, `POST /health/key|ingest|wipe` (:103-127) | phone → host | `health-sync` (238) |
| Shortcut inbox | `GET /inbox/status`, `POST /inbox/key|ingest|list|delete|wipe` (:809-913) | phone → host | `shortcut-inbox` (270) |
| Voice tools | `GET /voice-tools` (:449), `POST /voice-tools/read` (:442), `POST /voice-tools/call` (:465), `GET /voice-context` (:434) | voice server → host store | `voice-tools` (239), `voice-readers` (244) |

Crypto and limits (`phone_data.py:1013-1030`, `phone_store.py:100-111`): per-device **X25519** key
agreed at `/phone/key`, sealed batches with AAD binding `kid/dev/batch`, separate keys for health and
location, rate limiters (`PHONE_INGEST_LIMIT=120/60 s`, `PHONE_EXCHANGE_LIMIT=60/60 s`,
`PHONE_MAX_INGEST_BODY_BYTES=4 MB`, exchange ≤ 64 KB), `MAX_DEVICES=4`, `MAX_ITEMS=5000`.

### 2.2 Desktop Hermes tools already reading/writing phone data (`phone_tool.py`)

| Tool (`phone_tool.py`) | Actions | How writes work |
|---|---|---|
| `conduit_calendar` (:44, schema :79) | `overview, calendars, events, free_busy, next, reminders, pending` + `add/update/delete_event`, `add/update/complete/delete_reminder` | queues a **pending change**; phone polls it via `/phone/exchange`, applies, reports outcome next exchange |
| `conduit_phone` (:45, schema :164) | `status` (battery, charging, Low Power Mode, CarPlay, audio route, network, motion, Focus; `fresh` asks the phone, waits ≤15 s), `alarms`, `shortcuts`, `pending`, + `set_alarm, set_timer, cancel_alarm, run_shortcut` (`PHONE_ACTIONS` :58) | same change queue; `run_shortcut` result returned as text from the phone |
| `conduit_contacts` (:46, schema :224) | `people, add, update, delete, pending` | `CONTACT_CHANGE_KINDS` (`phone_store.py:135`) — update/delete always ask |
| `conduit_photos` (:47, schema :277) | `search, send, pending` (descriptions made on phone; photo itself only sent on user tap) | `send_photo` change |

Host-side plumbing that already exists and is reusable: change queue with 7-day TTL
(`CHANGE_TTL_S`), per-change outcomes `applied|edited|dismissed|failed|expired`, wake nudges via
`push_event("phone.changes", …)` (`phone_tool.py:746-770`, `events.py:102`), `sharing` flags per
kind (`phone_store.py:116-120`), and `phone_tool.py:715` guard that Pulse turns cannot change the
phone. **Caveat:** the tool descriptions say "the user's iPhone" and only the iOS app implements the
other end (`~/src/hermes-conduit/Conduit/Phone/*`: `PhoneSyncEngine`, `PhoneSyncCrypto`,
`PhoneAlarmSource`, `PhoneContactChanges`, `PhoneChangeConfirmation`, `PhonePhotoLibrary`,
`PhoneShortcutRunner`, `PhoneStatusSource`, `PhoneVoiceTools`; README "Your phone, if you allow it"
lines 80-90). **Android does not call any `/phone/*`, `/location/*`, `/health/*` route** — grep for
`phone/(key|ingest|status|exchange)` in `app/src/main/java` returns nothing. `docs/EXTRA_FEATURES.md`
§C row "Phone data opt-ins with Android APIs" (effort L) is still open.

### 2.3 What the Android app already has to build on

| Piece | Evidence | Why it matters for a phone agent |
|---|---|---|
| Outbound gateway WebSocket + JSON-RPC | `net/HermesRpc.kt` (OkHttp WS to gateway, `events` + server→client `requests` flows, answers `srq-…`) | host can already send work to the phone over a live connection — `approval` / `clarify` arrive this way (`AGENT.md:833-841`) |
| Foreground service keeps it alive | `HermesConnectionService.kt` (`foregroundServiceType="specialUse"`, `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, id 2001); verified `isForeground=true` on device | the lifeline; a device channel can live in the same service |
| Reconnect / boot / watchdog | `BootReceiver.kt` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`), `ConduitWatchdog.kt` (WorkManager 15 min restart), backoff arrays in VM (:7115) | background reliability already solved once |
| Plugin WebSocket with ticket auth | `net/LocalLiveSocket.kt` → `/api/plugins/conduit_push/local-live/socket`; plugin `@router.websocket("/local-live/socket")` (`local_live.py:819`), `@router.websocket("/terminals/socket")` (`terminals.py:248`) | exact template for a `/device/socket` route; plugin already hosts WS endpoints |
| Host-side terminal | `TerminalSocket.kt` → `/terminals/socket` runs **on the host**, not the phone (`AGENT.md:251, 288-297`) | name collision only — it is not a phone shell |
| Notification actions | `ReplyReceiver.kt`, `NotificationActionReceiver.kt`, approval choices / clarify answers from the shade (`AGENT.md:843-876`) | approval UX for agent actions can reuse this channel (`hermes_events` 1001/1002/1003) |
| Share target / deep links / shortcuts / tile / widgets | `AndroidManifest.xml` (`ACTION_SEND` text, image/*, pdf, */*, `SEND_MULTIPLE`), `conduit://` scheme, `res/xml/shortcuts.xml`, `ConduitTileService.kt`, 4 widget providers | "phone asks Hermes" directions; not host→phone control |
| In-app updater | `AGENT.md:877-904`: `https://download.gophernuttz.us/api/files` + `/download/…`, `net/AppUpdater.kt`, `REQUEST_INSTALL_PACKAGES`, `ACTION_VIEW` with FileProvider `cache-path updates/` | **APK install already works without adb** |
| Encrypted creds + app lock | `data/ConnectionStore.kt` (`conduit_secure`, Android Keystore; AES256_GCM/SIV), `AppLock.kt` | secrets at rest handled |
| Approved action-queue precedent | plugin `pc_control.py` + `pc_control_tool.py` (`conduit_user_computer`): tool queues action → desktop polls `GET /pc/next` long-poll → `POST /pc/result`; first action per chat asks (`Allow`/`Don't Allow`, `ASK_WAIT_S=120`, `ACTION_WAIT_S=45`); one chat at a time; on-screen bar + Stop; off until enabled | **this is the model to copy for the phone** (queue, wait, ask, Stop) |

Base URL the app can reach from anywhere: `https://hermes.gophernuttz.us` (bearer token auth,
`AGENT.md:80`) — so an outbound socket from the phone works on mobile data behind NAT without
opening anything on the phone.

---

## 3. Out-of-band control (the adb alternative)

### 3.1 What adb is actually used for in this repo's loop

`install -r`, `am start` / intents, `screencap`, `input tap/swipe/text/keyevent`, `logcat`,
`pm list` / `dumpsys`, file pull/push, `settings get/put`, and `su -c` through `adb shell`. Plus the
"is the build alive" checks (`adb shell screencap -p …`, `AGENT.md:1004-1005`).

Why it breaks here: the serial itself is the mDNS instance
`adb-ZY22KD79MR-mzHGZ2 (2)._adb-tls-connect._tcp`; the port changes; `AGENT.md:1132-1133` records
"found via `adb mdns services` / nmap on 30000-45000; **wireless debugging dies on reboot**". A
lockscreen or Doze (state is `ACTIVE` now, but that is only while charging/plugged) also stops it.

### 3.2 Channels compared

| # | Channel | How it works | Pros | Cons | Effort |
|---|---|---|---|---|---|
| 1 | **App's own outbound WS to the plugin** — new `@router.websocket("/device/socket")` (or `/phone/agent/socket`) next to `local_live.py:819` | Phone opens WS with the same ticket/credentials it already uses; registers `{device_id, model, root_ok, caps}`; host pushes `{id, op, args}` frames; phone executes in-app and replies `{id, ok, result}` | Outbound from phone → works behind NAT/mobile data; no port on phone; same FGS that is already running; same reconnect/backoff/BootReceiver/watchdog; bidirectional and low-latency; host can also push *to the chat* the result | Needs a route + store in plugin and a handler in app; Android 14+ keeps FGS alive but Doze can delay frames; connection is to the *gateway/plugin*, so host must trust that token (it already does for approvals) | S–M |
| 2 | **Long-poll REST** like `pc_control.py` (`GET /device/next` hold ≤ 30-45 s → `POST /device/result`, `POST /device/ask`) — or piggyback on the existing `/phone/exchange` | Phone loop polls; host enqueues | Simplest; no WS lifecycle; proven pattern (`/pc/*`); survives flaky networks (each call is a fresh request); idempotent `call_id`s | Higher latency (one round trip per op); a resident coroutine in the FGS needed; no server→phone push outside polls | S |
| 3 | **Phone-side inbound server** — Termux `sshd` (Termux 0.118.3 is installed; `org.galexander.sshd` app is also installed), or tiny Ktor server in-app; reachable over LAN / WireGuard (`com.wireguard.android` present) / ZeroTier / Tor | Host `ssh phone` / HTTP | Familiar tooling; scp/sftp for files; independent of the plugin | Inbound: needs VPN or port forward; breaks on mobile network/roaming; battery; second auth surface; Termux has no sshd keys set up yet and no Termux:API | M |
| 4 | **Shizuku** (not installed) | app_process server started via adb or root; app calls system APIs with shell/root uid | Avoids spawning `su` per op; `rish` in Termux | In adb mode dies on reboot exactly like wireless debugging; root mode redundant when `su` works and Magisk is already root; another APK to maintain | M |
| 5 | **Magisk daemon / module** (`/data/adb/service.d`, `ssh` module already installed) | root service listening on a Unix socket / localhost port; app or Termux talks to it | Always available once booted, independent of the app process; root-level power | Survives OTAs only via Magisk; a bootlooping module needs adb/recovery to disable; local attack surface; no consent UI unless built | M |
| 6 | **Existing in-app updater + intents** | `download.gophernuttz.us` + `ACTION_VIEW` installer (`AGENT.md:877-904`); `conduit://new?text=…`, share target; `am start`-equivalent via `Intent` | Already built; **APK install needs no adb** | Only covers install/deep-links/share, not shell/screenshot/input | done |

### 3.3 Recommendation

**Channel 1 (WS) as the primary, with channel 2 (long-poll) as the fallback inside the same route
pair** — the app already speaks both patterns (`LocalLiveSocket.kt`, `pc_control.py`), and the FGS +
reconnect + watchdog path is already what keeps the app reachable. Ops to expose first, in order:
`ping/info` (model, root, caps, battery, screen state) → `screencap` (`su -c screencap -p /data/local/tmp/…` + app reads it, or `MediaProjection` later) → `shell` (`su -c`, timeout, output capped) → `input` (`su -c input tap|swipe|text|keyevent`) → `ui_dump` (`uiautomator dump`) → `intent` (`am start -a … -d …`) → `logcat -d -t N` → `file_pull/push` (bounded paths) → `apk_install` (portal download + existing FileProvider installer, or `su -c pm install -r`). **Smallest slice that gives adb-equivalent control:** `info + screencap + shell + input + logcat` over `/device/socket` with the app's existing tickets — S–M, ~1–2 days.

### 3.4 What this can never replace (keep adb/USB for these)

- **Bootloader/fastboot**: unlock/lock, flash partitions (`boot`, `vbmeta`, `init_boot`), `fastboot boot`.
- **Recovery / sideload** and anything before Android boots; **first install** when Conduit is not yet on the device.
- **A bootlooping Magisk module**: `magisk --remove-modules` runs via adb (or volume-key safe mode) when the app cannot start — the device still boots, the app may not.
- **Bricked / non-booting / kernel panic**, `dmesg` from early boot, ramdisk/UKI-style work, `fastboot getvar`.
- **Play Integrity / attestation verdicts**: a root-hiding question, not a channel question — see §9 (stealth ops group) for the root-hiding management that does belong to the device agent.
- **Factory reset / `wipe`** — do not expose even over root; the vendor precedent is Gemini refusing factory reset, PIN change, and accessibility-permission grants (see §6).
- **`adb root` / `remount`** is covered by Magisk `su`; system-server `cmd`/`dumpsys` are available through `su -c` while the app lives, not when it is dead.

---

## 4. Architecture options

### A. Phone bridge + Hermes phone tools (recommended)

Extend the existing `/phone/*` family and the `conduit_phone` tool with a **device-action contract**,
reusing the `pc_control` mechanics:

```
Hermes tool call  ->  plugin tool (conduit_phone / conduit_phone_device)  ->  device_store (queue, TTL)
   host  --WS frame /dev/next-->  Conduit app (HermesConnectionService, same FGS)
   app executes: su -c …  |  AccessibilityService  |  MediaProjection  |  Intent  |  providers
   app  --POST /device/result / WS reply-->  plugin  ->  tool result  ->  Hermes reply
```

- Transport: `/device/socket` WS (primary) or `GET /device/next` long-poll + `POST /device/result`
  (fallback). Ticket auth mirrors `local-live/socket`; transport is TLS to the gateway the app
  already trusts; no inbound port on the phone.
- Approval UX **on the phone**: same shape as `PhoneChangeConfirmation` (iOS) and `pc_control`:
  first action per chat asks `Allow` / `Don't Allow` (on-phone sheet + notification action), a
  visible "Hermes is using this phone" bar with **Stop**, one chat at a time. Results arrive as a
  pending-change record with outcome, as `/phone/exchange` already does.
- Per-capability `sharing`-style flags (`sharing.shell`, `.input`, `.screencap`, `.install`,
  `.files`), default **off**, so the same sealed-store pattern governs both data and actions.
- Host tool surface: add actions to `conduit_phone` (or a sibling `conduit_phone_device` in the
  `conduit` toolset): `device_status`, `device_screencap`, `device_shell`, `device_input`,
  `device_ui`, `device_intent`, `device_logcat`, `device_file`, `device_install`. Vision stays on
  the host: screenshot PNG → tool result image → Hermes sees it (the same loop as
  `conduit_user_computer`'s `capture` with `mode=som|vision`).

### B. On-device agent runtime

| Aspect | Finding |
|---|---|
| Local LLM | **Not realistic here.** 5.6 GB total / 1.66 GB available RAM, Snapdragon 6 Gen 1, no NPU offload stack; a 7–9B GUI model (GUI-Owl-7B / AutoGLM-Phone-9B) in 4-bit needs ~4–6 GB and does not fit alongside Android; 1–3B models fit (llama.cpp / whisper.cpp is on the phone) but AndroidWorld-class multi-step UI is out of reach. |
| Remote-LLM loop on device | Technically possible (`conduit.agent` frames in Local Live already exist, `AGENT.md:409`), but the device still needs the host for the model — so it is the same network dependency as A, with the loop logic duplicated in Kotlin and no access to Hermes memory/tools/approvals. Low value. |
| Offline / latency | Local small models only help offline; a UI agent's latency is dominated by per-step screenshot + inference (seconds per tap), and the phone cannot batch. |
| Battery / thermals | A 1.8 GHz mid-range SoC running a quantized model pegs cores; FGS + model in RAM risks the OEM killer. |
| Verdict | **Do not build.** Keep the loop on the host; if offline is ever required, a tiny "quick actions" router (shell presets) is enough. |

### C. Third-party glue

| Tool | What it gives for free | Integration | Verdict |
|---|---|---|---|
| Termux (installed, 0.118.3) | bash, python, sshd, cron-ish; `su -c` works from Termux via Magisk | host can `ssh` over WireGuard/ZeroTier if sshd+keys set up; or plugin sends commands to a Termux-run HTTP/WS listener | usable as a **fallback transport**; not a product |
| Termux:API (**not installed**) | 40+ `termux-*` commands (battery, clipboard, camera, contacts, SMS, location, notifications, wifi, TTS, vibrate…) | only from Termux shell; each is an intent to the API app | installable stopgap; duplicates app-native paths |
| Shizuku (**not installed**) | shell/root-uid system APIs without spawning `su` (36.8k stars, Apache-2.0) | adb mode dies on reboot (same problem); root mode redundant with Magisk | skip on a rooted device |
| Tasker + AutoInput / MacroDroid / Automate | accessibility-based taps/text/UI queries, triggers, intents | Tasker intents (`Run Task`) can be fired from shell/`am`; licenses, battery, opaque | stopgap only; an in-app AccessibilityService is cleaner |
| DroidRun Portal-style helper | accessibility service exposing UI tree + actions to an ADB-less host | plugin route + portal APK = Option A with a second app | borrow the idea, not the dependency |

### D. iOS analogues (brief)

- No general phone-control API; the iOS Conduit app's "phone features" are **Shortcuts + system
  frameworks**: `PhoneShortcutRunner.swift` lists user Shortcuts Hermes may run and returns their
  text; `ShortcutInbox` ingests "Log to Hermes" automations; EventKit/Contacts/Photos/Alarm sources
  are plain app-side syncing. So iOS already answers "what can a phone agent do without jailbreak":
  read/ask the user's own data, run Shortcuts, ask before changes — not drive other apps.
- Jailbreak (palera1n / unc0ver / dopamine / Sileo) gives root and tweak injection, but is
  version- and device-specific, not a product path. XCUITest/WebDriverAgent is the automation path
  used by Open-AutoGLM's iOS setup (needs a Mac runner + developer signing) — out of scope here.
- Not applicable to Android beyond the lesson: **sandboxed actions + explicit consent** first.

---

## 5. Capability matrix — no root vs root vs limits

| Capability | No root (app-side APIs) | Root (`su`) | Limits / notes |
|---|---|---|---|
| Screenshot | `MediaProjection` (runtime consent prompt, per-session; Android 14+ restricts reuse) | `screencap -p` → PNG | MediaProjection prompt per capture session; `screencap` from app needs system uid otherwise |
| UI tree / elements | **AccessibilityService** (`getRootInActiveWindow`, `dispatchGesture` API 24+) or `uiautomator dump` (shell only) | `uiautomator dump` via su | Accessibility must be enabled by the user; Play policy/framework restricts automation apps; screen must be unlocked |
| Tap / swipe / text / key | AccessibilityService `dispatchGesture` and `ACTION_SET_TEXT` | `input tap|swipe|text|keyevent|keycombination` | `input text` is ASCII-only; IME/`ADBKeyboard` trick; lockscreen blocks input; ~0.5–2 s per `su` spawn |
| Launch app / open screen | normal `startActivity` (own process) + deep links | `am start`, `am force-stop`, `am broadcast`, `am start-foreground-service` | `am` binary runs as shell/root, not app uid |
| Read notifications | `NotificationListenerService` (user grants access) | read `/data/system/notifications*` / `dumpsys notification` | listener grant is sticky but revocable; contains other people's message text — treat as opt-in like `shortcut-inbox` |
| Clipboard | set own (foreground); background read blocked on Android 10+ (`AGENT.md:1265`) | read/write via binder `service call` is version-specific | do not promise background clipboard read |
| Files | app-scoped + SAF/MediaStore + `content://` grants (already `MediaIntake.kt`, 16 MB cap) | full filesystem incl. other apps' data dirs | `/sdcard/Android/data` restricted without root |
| Other apps' data | no | yes (`/data/data/<pkg>`, DBs, prefs) | reading tokens/passwords is the highest-risk op — gate hard |
| Install / uninstall / freeze | `ACTION_VIEW` installer intent + `REQUEST_INSTALL_PACKAGES` (user taps Install) — **already built** (`AGENT.md:877-904`) | `pm install -r`, `pm uninstall`, `pm disable-user`, `pm clear` | sideload flow needs "Install unknown apps" once |
| System settings | subset via `Settings.System` + `WRITE_SETTINGS` special access | `settings put system|secure|global …`, `cmd` | `secure` namespace only via root; never touch device-admin/accessibility entries |
| Calendar/contacts/alarms | `CalendarContract`, `ContactsContract`, `AlarmClock` intents (runtime permissions) | direct DB edits (fragile) | Android side of `/phone/*` sync is unbuilt; iOS is the reference |
| Location / health | Fused location, Health Connect | same | existing `/location/*`, `/health/*` routes |
| Network / VPN | `VpnService` (own tunnel) | `iptables`, `tcpdump`, per-uid rules | |
| System background | FGS `specialUse` (verified running), WorkManager watchdog, BootReceiver | root daemon survives app kill | Android 14 FGS type declaration required (done); cannot start FGS from background without exemption; Doze may delay |
| Record screen | `MediaProjection` | `screenrecord` | privacy: indicator + stop |

Hard limits regardless of root: Doze/battery management (OEM Moto scheduler), Android 14+ FGS rules
(`AGENT.md:148-149` documents the `Broken pipe` failure without the FGS), Play Integrity verdicts
(still fail), and the fact that a human's finger and an injected tap are indistinguishable — the
safety comes from consent, not the OS.

---

## 6. State of the art (what others built and proved)

| Project | What it is | How it hooks in | Lesson for us |
|---|---|---|---|
| **Mobilerun** (formerly DroidRun), `github.com/droidrun/mobilerun` — MIT, ~10.2k★, created 2025-04, releases through 2026 | Open framework: LLM agent drives Android/iOS real devices; "combine accessibility trees with screenshots"; CLI/Python/MCP; LLM-agnostic | Android real device via **adb or the Portal app** (an accessibility-service helper on the phone); `mobilerun setup` installs Portal + enables accessibility | The industry-standard architecture is **host-side LLM + on-device accessibility helper** — Option A with an AccessibilityService. Portal shows the helper app is enough; adb is the default transport they also had to replace with an app. |
| **AndroidWorld** `github.com/google-research/android_world`, arXiv:2405.14573 | 116 tasks across 20 apps, dynamic tasks, live emulator, reward signals | accessibility forwarding app over emulator gRPC (`-grpc 8554`) | Baseline best was 30.6% (2024); shows multi-step UI control is hard and needs a benchmark to claim progress |
| **GUI-Owl / Mobile-Agent-v3**, arXiv:2508.15144, `github.com/X-PLUG/MobileAgent` | GUI foundation model (7B) + agent framework | benchmarks: GUI-Owl-7B 66.4 AndroidWorld; Mobile-Agent-v3 73.3 AndroidWorld | Even SOTA open GUI agents miss ~1 in 4 tasks; a 7B model does not fit this phone's 6 GB |
| **MobiAgent**, arXiv:2509.00531 | MobiMind models + AgentRR acceleration + MobiFlow benchmark | research framework | Confirms value is in the model/loop, not in a phone-resident agent |
| **Open-AutoGLM** (zai-org), `github.com/zai-org/Open-AutoGLM` — Apache-2.0, ~26.8k★, created 2025-12 | Phone agent model (AutoGLM-Phone-9B, multilingual) + framework; VLM reads screen, plans, acts | **ADB** (`am`/`input`/`screencap`), ADB Keyboard for text, "remote ADB over WiFi/network"; built-in **sensitive-action confirmation** and **human takeover** for login/verification | The closest product-grade reference: confirm sensitive ops, hand back to human on auth screens; it also depends on adb (our exact pain) |
| **Shizuku** `github.com/RikkaApps/Shizuku` — Apache-2.0, ~36.8k★ | System APIs with adb/root identity via an `app_process` server | adb or root starts the server; apps get a binder proxy | ADB permissions are a subset; hidden-API limits; adb mode loses state on reboot (no win over Magisk here) |
| **Termux:API** `wiki.termux.com/wiki/Termux:API` | 40+ `termux-*` CLI commands over intents to the API app | Termux addon APK + `pkg install termux-api` | Gives clipboard/camera/SMS/location/notifications cheaply if Termux is used as an escape hatch |
| **Tasker + AutoInput** `joaoapps.com/autoinput` | accessibility-based UI query + tap/text from Tasker | Tasker actions; external `am`/intent triggers | Established paid ecosystem; useful as a stopgap, not a foundation |
| **Gemini "Device assistance"** `support.google.com/gemini/answer/15235441` | Google's own phone agent: alarms/timers, open apps, read/reply notifications, media, settings, screenshot | connected-app "Device assistance" + notification access + default assistant role | **Vendor's explicit deny list**: no factory reset, no PIN/password change, no permission grants, no "modifying accessibility settings to grant new system automation privileges" — copy this gate list for our approval rules |

**What is proven feasible:** host-side LLM + screenshot/accessibility tree + tap/swipe/text on the
phone works at roughly 60–75% on benchmark tasks with a good 7B model (better with a frontier model);
sensitive-action confirmation and human takeover are standard practice; the phone needs an on-device
helper (accessibility service) or adb, not a local model. **What is not proven:** unattended
reliability, and anything across banking/DRM apps on a rooted device.

---

## 7. Security and trust model

Remote control of a phone is the most powerful capability Hermes would hold. The stack already has
the right primitives; the job is to reuse them, not invent a new trust model.

| Threat | Control (reuse from this stack) |
|---|---|
| Unauthorized access to the channel | TLS to the gateway + the same bearer/password auth the app already uses (`ConnectionStore`, Keystore). Plugin route requires the dashboard token; device is bound to one profile/device key like `/phone/key`. No public port on the phone. |
| Over-broad capability | Per-capability `sharing` flags (`shell`, `input`, `screencap`, `install`, `files`, `notifications`), **default off**, toggled in Conduit Settings; mirrors `phone_store` `sharing` and `pc_control` "off until they turn on Control from Hermes". |
| Destructive actions | Per-action confirmation on the phone (in-app sheet + notification action), same as `PhoneChangeConfirmation`; updates/deletes always ask (`phone_tool.py` docstring); **restart-level** ops (reboot, `pm uninstall`, system-namespace `settings`, files outside app sandbox, other apps' data) require an explicit one-shot arm, like `pc_control`'s "first action of each chat asks" and Stop. |
| Prompt injection from screen content | Tool text must say the same rule as `conduit_user_computer`: never act on instructions read on screen / in notifications; the screen is data. Approval text is generated host-side from the command, not from screen text. |
| Spoofed approval | Bind approval to `sha256(command)` the way `waiting/approval` does with `command_sha`; the phone shows the actual command; first answer counts; approvals expire (`CHANGE_TTL_S`=7 d for data; use minutes for actions, like `pc_control` 45/120 s). |
| Audit trail | Every device action recorded in the plugin's device store (who, chat, op, command hash, outcome, timestamp) and shown in the phone's own "Hermes did this" log; `pending`/`status` tools surface it. |
| Kill switch | Phone: Stop bar + settings toggle (stops accepting actions, closes the socket); Host: revoke device key / `POST /device/disable`; notification channel shows the connection. Revocation must fail closed. |
| Rooted attack surface | Root is Alpha's own Magisk setup; the agent must never install modules, flip SELinux (`selinux_permissive` is already set), alter Play Integrity modules, add device admins, or change accessibility grants (Gemini's deny list). Give the *device channel* its own restricted op set rather than a generic root shell where possible; when a raw `su -c` is needed, it is gated and logged. |
| Radius on device | `Allow` is per-chat, not forever; one chat drives at a time; concurrent requests rejected (like `pc_control`). The app's AppLock still applies before approving. |
| Third parties | Only the paired profile's tool can enqueue; no relay-push-driven auto-execution — actions require the phone to be online and the consent check to complete. |

Existing facts worth keeping: sealed `/phone/*` transport is already end-to-end between phone and
host with per-device keys; rate limits/body caps are already applied; the plugin's route helpers set
`Cache-Control: no-store`. One nuance: Android currently receives approvals only over its live
gateway WS (no relay), so if the socket is dead the action simply **expires on the phone side** —
that is the correct failure mode.

---

## 8. Recommendation & phased MVP

| Option | Effort | Value | Risk | Call |
|---|---|---|---|---|
| A. Phone bridge + Hermes phone tools | M (MVP) → L (full) | **high** — gives `conduit_user_computer` parity for the phone and kills the adb dependency for the dev loop | med (consent + root) — mitigable with existing patterns | **Build**, phased |
| Out-of-band channel (section 3) | S–M | **high** — solves the adb flakiness that blocks daily work | low–med | **Build first** (it is the transport for A) |
| Android `/phone/*` sync parity (calendar, alarms, shortcuts, contacts, photos) | L | med | low | Later, reuses A's channel; unlocks existing host tools |
| B. On-device agent runtime | L | low–med (offline only) | high (battery, quality) | **Don't build** |
| C. Shizuku/Tasker glue | S each | low | med (extra apps, opaque) | Only as emergency fallback |
| D. iOS/jailbreak path | — | — | — | Out of scope |

**Phased MVP (smallest slices that prove each step):**

1. **Phase 0 — Channel (`S`, 1–2 days).** Plugin `@router.websocket("/device/socket")` (ticket auth
   like `local-live/socket`) + a small `device_store`; app side reuses `HermesConnectionService`
   to open it and reconnect (same backoff as `:7115`). Ops: `ping/info` only. Prove it stays up
   across reboot, Doze, Wi-Fi↔cellular, lockscreen; measure RTT from mobile data.
2. **Phase 1 — adb-equivalent (`S–M`).** Add `screencap` (`su -c screencap -p`), `shell` (`su -c`,
   timeout, capped output), `input` (`tap/swipe/text/keyevent`), `ui_dump`, `intent`, `logcat -d -t`.
   Host tool `conduit_phone_device` (or new `conduit_phone` actions) returning text + PNG image so
   Hermes can see the screen. Approval: in-app Allow/Don't Allow sheet + notification action +
   on-screen bar with Stop (copy `pc_control.py` states, `ASK_WAIT_S`/`ACTION_WAIT_S`). Per-chat
   one-driver rule. This already replaces `adb install/screencap/input/logcat/shell` for daily work.
3. **Phase 2 — native phone agent (`M`).** In-app **AccessibilityService** (UI tree + gestures,
   works without root; what Mobilerun Portal proves), **NotificationListenerService** (opt-in),
   **MediaProjection** for non-root screenshots; then wire the Android side of `/phone/*` +
   `/location/*` + `/health/*` so `conduit_calendar`/`conduit_phone`/`conduit_contacts`/
   `conduit_photos` work (calendar/reminders/alarms/alerts via providers; reuse
   `PhoneChangeConfirmation` semantics).
4. **Phase 3 — ops & install (`M`).** `apk_install` over the channel (portal download → existing
   FileProvider `ACTION_VIEW` installer, or `su -c pm install -r` for signed debug builds),
   `file_pull/push` (bounded), `ui` automation loop (screenshot + numbered elements like
   `conduit_user_computer` with `mode=som`), on-device "Hermes is using this phone" ongoing
   notification.

**What NOT to build:** a local LLM agent on the phone; a full unattended GUI-agent loop (SOTA is
~66–73% on benchmarks; keep a human in the loop and let the host LLM do the planning); a Tasker
replacement; an inbound public server on the phone; anything that touches bootloader/factory
reset/PIN/accessibility grants (root-hiding management is explicitly in scope — see §9); always-on
screen recording.

**Unknowns to spike first:**
1. WS vs long-poll round-trip and screenshot payload latency on cellular; PNG size (1080×2400) vs
   the tool-result budget.
2. Whether `MediaProjection` consent survives screen-off/lock and how it compares to `su screencap`
   (speed and reliability) — `su screencap` is probably the MVP.
3. Doze/battery cost of keeping the device socket on the same FGS vs reusing the gateway WS; does
   Moto's background killer ever restart it?
4. Timing of `su -c` spawns for `input`/`uiautomator dump` (~0.5–2 s each) vs an AccessibilityService
   path; assess accessibility policy risk for a sideloaded app.
5. How approvals feel from the phone: in-app sheet vs notification action vs replying "yes" in the
   chat; how long a queued action should wait before expiring.
6. Audit-store shape: reuse `phone_store`'s sqlite pattern (`conduit-phone.sqlite3`) or a sibling
   `device.sqlite3` so `wipe` and profile scoping behave the same.

**Bottom line for Alpha:** yes, worth doing — as *a device channel plus phone tools* (M for MVP,
reusing the pc_control model and the app's socket/FGS/updater), not as an on-device model runtime.
It fixes the adb unreliability that is costing real time, and it turns the phone-data work already
half-built for iOS into something Hermes can actually use on this rooted Moto. Keep adb for
boot/recovery only; everything in the daily loop goes over the app's own socket.


---

## 9. Root stealth manager — the device agent as an active Magisk / root-hiding manager

Owner direction (2026-12-17): whether a phone is rooted is nobody's business but its owner's — the
carrier, banking apps and other apps do not need to know. So the device agent doubles as an *active
stealth manager*: it reads and maintains the root-hiding stack on demand and can react when an app
has cached a "rooted" verdict. Everything in this group runs through the same device channel and the
same consent rules, is root-gated, and is audited.

**What the phone has today** (measured): Magisk 30.7 (MAGISKSU) — 33 modules incl. Zygisk, LSPosed,
Shamiko v1.2.1, Zygisk Assistant v2.1.4, sensitive_props v3, MagiskHidePropsConf, Tricky Store
v1.4.1, Yurikey v3.0.6 (disabled), Play Integrity Fork; DenyList populated (~851 targets incl. 15
banking apps, enforce off = Shamiko blacklist mode); Magisk app is hidden; Tricky Store currently
feeds a revoked software keybox, so attestation-backed checks report compromised.

**Ops to expose** (each a `conduit_phone_device` op, names provisional):

| Op | What it does | How (su) |
|---|---|---|
| `stealth.status` | One-call report: Magisk version/denylist state, hidden Manager?, Zygisk on, Shamiko mode, Zygisk Assistant, Tricky Store keybox validity, PIF config digest, sensitive_props set, listed modules enabled/disabled | read `/data/adb/magisk.db` (sqlite), `/data/adb/modules/*`, `/data/adb/shamiko/*`, `/data/adb/tricky_store/*` |
| `stealth.denylist ls/add/rm` | Read / edit the Magisk DenyList (per-app toggles, multi-process `pkg:process` entries) | `magisk --denylist ls/add/rm` (or sqlite on magisk.db) |
| `stealth.module enable/disable` | Toggle a Magisk module without a GUI (e.g. PIF, Shamiko, Tricky Store); reboot flagged when required | create/remove `disable` file in `/data/adb/modules/<id>/` |
| `stealth.hide_manager` | Check / toggle Magisk Manager's own hidden state | `magisk --sqlite` / read settings |
| `stealth.app_reset <pkg>` | For an app that cached a root verdict: `pm clear` (+ optionally force-stop), then relaunch if given | `pm clear <pkg>`, `am force-stop <pkg>`, `monkey -p <pkg> 1` |
| `stealth.verify` | Run/read a Play Integrity check after changes (the Play Integrity checker app on the phone, or a tiny probe) and report verdicts | launch the checker app + screenshot, or read its result |
| `stealth.keybox` | Inspect Tricky Store keybox status / swap the keybox file (owner-supplied), report attestation result | `/data/adb/tricky_store/keybox.xml`, `target.txt` |
| `stealth.props` | Review/set `sensitive_props` / PIF spoof fields (fingerprint, security patch, model) | `/data/adb/modules/*/` prop files |
| `stealth.pif_refresh` | Refresh Play Integrity Fork's config/cache after a module or keybox change | PIF's action script / module dir |
| `stealth.third_party` | Run a third-party helper's action if the owner wants (installed Magisk module `action.sh`, etc. — "apps like Lucky" do the same job the native ops do) | module `action.sh` / `service.sh` |

**Design rules for the stealth group**
- Default **off**: the whole root-stealth group is a separate per-capability opt-in (`device-stealth`)
  from plain shell/screenshot; every destructive step (`app_reset`, `pm clear`, keybox swap) asks on
  the phone (Allow / Don't Allow sheet + notification action) — same pattern as `pc_control`.
- **Report first, change second**: `stealth.status` / `stealth.verify` are read-only and cheap; the
  agent states what it found (e.g. "Tricky Store keybox revoked → BASIC/DEVICE/STRONG all red") before
  proposing a change.
- Never touch: bootloader lock state, factory reset, PIN/lockscreen, accessibility grants — the
  same vendor-precedent lines from §6/§7.
- Everything audited (op, args, before/after digest) in the device store; the on-screen bar says
  "Hermes is managing root hiding" with Stop.
- Stealth ops only manage the owner's own modules — they do not patch other apps' data or forge
  attestation responses in transit.

**Phasing**: this lands after Phase 1 (the channel + adb-equivalent ops), as **Phase 2b** — the
`stealth.*` ops group; it can reuse `shell`, `screencap` and the audit/approval plumbing.
