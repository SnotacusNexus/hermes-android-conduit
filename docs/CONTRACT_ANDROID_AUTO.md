# Android Auto parity — covering the iOS CarPlay features

Question: the iOS app has a CarPlay surface (`Conduit/CarPlay/`, `Views/CarPlaySettingsSection.swift`).
What would it take to give Hermes Conduit for Android the same thing on Android Auto? Which AA
mechanism covers each CarPlay feature, what shows up on a **sideloaded** build, what do we build,
in what order, and how do we prove it works?

Scale: **Effort** S ≈ <1 day, **M** ≈ 1–3 days, **L** ≈ 3+ days. Evidence is from the iOS tree
(`~/src/hermes-conduit/`), this repo (`app/...`), the live device (moto g stylus 5G 2023, Android 14;
AA 18.1.664444-release; `com.google.android.projection.gearhead.xunlocked` 2.0.1 installed —
`dumpsys package`, 2026-12-17), and developer.android.com. This is a design + plan, not a spec for
Kotlin edits.

**Verdict in one paragraph.** CarPlay's surface is a **voice-control state template** (5 states, no
transcript, no cards) taking turns with a **four-tab list home** (Talk/Chats/Jobs/Voice). Android
Auto has no voice-control template and template apps cannot capture the mic, so the honest parity is
two layers: (a) **notification-powered messaging** (`MessagingStyle` + `RemoteInput` reply, existing
`ReplyReceiver`) that works on a sideloaded app with Unknown sources and gives "AA reads the reply,
Assistant dictates your answer"; and (b) a **Car App Library template app** (home + templated
conversation + a voice-state screen that drives the phone's Local Live call) which is the only way to
get a browsable app in the AA launcher — but Google's Unknown-sources switch explicitly **does not
cover Car App Library apps**, so it appears on this phone only if the `xunlocked` LSPosed module
actually bypasses the Play-install check. **That is spike #1; do it before writing template code.**
Phase 1 = manifest + `MessagingStyle` notifications + `CarAppService` home/chats. Phase 2 = voice
state screen over Local Live. Phase 3 = Telecom "Call Hermes" + optional media browse tree.

---

## 1. What iOS CarPlay actually does today

| CarPlay feature | Evidence | Behaviour |
|---|---|---|
| Root voice template | `CarPlay/CarPlayVoiceTemplateFactory.swift:5-20,186-250` | `CPVoiceControlTemplate`, exactly 5 states (`ready, listening, processing, responding, error`), state icons (`CarPlayVoiceArtwork`), action buttons (iOS 26.4+, max 2). A state's buttons are fixed once shown, so controls changing installs a new template (`:15-19`, #361). |
| State mapping | `CarPlay/CarPlayVoiceStateMapping.swift:17-41,46-69,74-104` | Classic: idle→ready, listening→listening, transcribing/thinking→processing, speaking/muted→responding, failed→error. Live modes map phases the same way. Titles: Ready, Listening…, Thinking…, Responding…, Error ("Something went wrong. See your iPhone." or the `VoiceSetupIssue` fix). Ready names the chat ("Ready · <title>" ≤ 28 chars). |
| Buttons per state | `CarPlayVoiceTemplateFactory.swift:97-155` | Ready/Error: **Listen**, **Browse**. Active: **Mute/Unmute** (classic paused mic shows Listen/resume) + **End**. Responding (classic, Gemini, Grok — not GPT-Live): **Stop** + **End**. |
| Never a chat window | `CarPlayVoiceStateMapping.swift:8-15`; `docs/FEATURE_MAP.md:199` | No transcript, reasoning, or failure detail crosses the boundary. No cards: "Apple allows only the voice control template while voice runs, so the ask is spoken and the listening window takes the answer" (`FEATURE_MAP.md:199`); approvals/questions answered in the listening window (`FEATURE_MAP.md:86,199-201`). |
| Home tabs | `CarPlay/CarPlayBrowseTemplates.swift:5-14,301-324,344-371` | `CPTabBarTemplate` with 4 tabs: **Talk**, **Chats**, **Jobs**, **Voice**. With "Choose a chat first" on, Chats leads and End lands on Chats (`:351-356`, coordinator `:2446-2448`). Voice screen and home take turns as root; depth ≤ 2. |
| Talk tab | `CarPlayBrowseTemplates.swift:404-455` | "New voice chat" → starts a voice conversation; "Continue" row = the chat Listen currently talks in; then up to 8 **shortcuts** (`CarPlayPreferences.maximumShortcuts:33`) or a hint if none: "Add them on your iPhone in Settings, Voice." |
| Chats tab | `CarPlayBrowseTemplates.swift:71-153,518-570` | New voice chat + **Pinned** then **Recent** unarchived chats, ≤ 11 chats + New = 12 rows (driving limit `:77-90`). Icons by source (`voice` waveform, `voiceJob` checklist, `cron` clock). The attached chat shows a playing indicator. Picking a chat starts voice in it immediately (`CarPlayVoiceCoordinator.swift:1768-1832`). |
| Jobs tab | `CarPlayBrowseTemplates.swift:41-48,155-211,572-591` | **Voice Jobs** = `VoiceBackgroundJob`s (non-thread-turn), ≤ 12 rows, prioritised needsInput > starting/running > settled. Status text Running / Waiting for you / Done / Failed / Cancelled; tapping a settled job replays its outcome (`coordinator:1875-1897`). |
| Voice tab | `CarPlayBrowseTemplates.swift:213-235,248-284,596-637` | 6 voice modes: Classic, Gemini Live, Qwen Live, GPT-Live, Grok Live, Local Live; selecting ends the running conversation and saves the mode like Settings (`coordinator:1932-1960`). Agent picker (Hermes profiles across combined dashboards) appears only when >1; capping keeps the selected row visible. |
| Connect behaviour | `CarPlayVoiceCoordinator.swift:2466-2498` | A conversation already running on the phone is shown as-is; otherwise with "Choose a chat first" the driver gets the chat picker, else Voice starts listening straight away (launcher tap = listen intent). A live call attaches to the picked chat (waits ≤3 s for the phone to open it). |
| Shortcuts | `CarPlayPreferences.swift:16-26,65-95` | Title + prompt; tapping starts the prompt as a **Voice Job** and opens a conversation that speaks the result (`coordinator:1899-1930`). Up to 8, blank refused, stored device-wide. |
| Earcons | `CarPlay/CarPlayEarcons.swift:15-36`; `coordinator:1132-1137` | Classic mode only, when "Status sounds" is on: soft two-note rise (660→880 Hz) on Listening→Thinking; low note (330 Hz) on entering Error. Synthesised tones, no files. |
| Audio interruptions | `coordinator:513-569` | A phone call/Siri interruption ends classic; when audio comes back (or a Call from Hermes activates audio, `:529-541`) it listens again after a moment if the phone screen isn't showing the conversation. |
| Calls from Hermes | `FEATURE_MAP.md:59,191,199-201,931`; `coordinator:529-530,922-930` | iOS CallKit "call from Hermes" rings on CarPlay, is answered in classic voice, can join its chat's turn paused on an approval/question. |
| Settings | `Views/CarPlaySettingsSection.swift:26-85`; `CarPlayPreferences.swift:32-44` | Settings → CarPlay & Watch → CarPlay: **Choose a chat first** toggle, **Status sounds** toggle, **Shortcuts** list (add/edit/delete, title + "What to ask Hermes"). Note: **"Listen on CarPlay"** (wake phrase listens through the iPhone mic) is in the Voice wake **settings** (`VoiceSettingsView.swift:2283-2294`), not this section. |
| Scope limit | `FEATURE_MAP.md:887-892,1063` | CarPlay follows the phone's voice mode/chat; car has no mode menu other than the Voice tab; group rooms' voice-button setting not followed; no composer, no cards. |

---

## 2. Android Auto capability map

Platform mechanisms (verified 2026-12-17):

- **Template app** — Android for Cars App Library (`androidx.car.app:app:1.8.0` stable; latest alpha 1.9.0-alpha03; `app-projected` for AA). Categories include `androidx.car.app.category.MESSAGING` (ConversationItem needs `minCarApiLevel` **7**; templated messaging is **beta**: publishes only to Internal Testing / Closed Testing tracks, Open/Production rejected — developer.android.com/training/cars/communication/templated-messaging) and `CALLING` (calling is beta, internal/closed tracks only, and requires Telecom Jetpack integration — developer.android.com/training/cars/communication/calling). Manifest: `CarAppService` with `<action androidx.car.app.CarAppService>` + category; `<meta-data android:name="com.google.android.gms.car.application" android:resource="@xml/automotive_app_desc"/>`; `automotive_app_desc.xml` must declare `<uses name="template"/>` (plus `notification` if also messaging) — developer.android.com/training/cars/apps/auto, .../communication/templated-messaging.
- **Notification-powered messaging** — `NotificationCompat.MessagingStyle` + reply `Action` with `RemoteInput` + mark-as-read `Action`; same manifest meta-data, `automotive_app_desc.xml` `<uses name="notification"/>`. AA reads the conversation aloud and Assistant takes the dictated reply. AA only shows message history from notifications received during the **active** AA session (developer.android.com/training/cars/communication/notification-messaging).
- **Media app** — `MediaBrowserService`/`MediaLibraryService` + `MediaSession`, browse tree with `FLAG_BROWSABLE`/`FLAG_PLAYABLE`, `automotive_app_desc.xml` `<uses name="media"/>` (developer.android.com/training/cars/media).
- **Calling** — Telecom Jetpack (`androidx.core:core-telecom`) / self-managed `ConnectionService`; AA supplies the in-call UI and the car mic via HFP/Bluetooth; a templated `CALLING` listing is optionally added. Beta path, high effort.
- **Parked apps** — games only; video/browser are AAOS-only. Nothing to reuse for chat/voice; skip.

### Sideload visibility — the make-or-break table

This app is sideloaded (`app.hermesconduit` 0.1.0, not on Play; `PHONE_AGENT_STUDY.md:47`). Google's
docs are explicit: AA's developer option **"Allow unknown sources" applies to media, messaging
notifications, and parked apps but doesn't apply to apps built using the Android for Cars App
Library** (developer.android.com/training/cars/testing). Device-side, the owner has AA 18.1 plus
`com.google.android.projection.gearhead.xunlocked` 2.0.1 (AAXLU, an LSPosed module that hooks AA's
"installed as Google Play" checks per its README) and Magisk/LSPosed (`PHONE_AGENT_STUDY.md:41-43`).

| Mechanism | Unknown sources | AAXLU-patched AA 18.1 | Play closed track | Verdict |
|---|---|---|---|---|
| MessagingStyle notifications (`<uses name="notification"/>`) | **Yes** (docs) | unnecessary | not needed | **Primary Phase 1 path — works without hacks.** Needs AA developer mode if app isn't recognised, plus `automotive_app_desc.xml`. |
| Car App Library templates (`<uses name="template"/>`, MESSAGING) | **No** (docs explicitly exclude it) | **Must test** (spike #1) — the module targets exactly this "not from Play" block, but AA 18.1 may still hide unknown packages in the launcher | Internal app sharing / closed testing (needs upload to Play) | **Gated on spike #1.** If AAXLU fails, templates are only reachable via Play closed track — which contradicts sideload distribution. Plan B = notifications + media. |
| Media (`<uses name="media"/>`) | **Yes** (docs) | unnecessary | not needed | Fallback for browse/read-aloud in the car; needs `MediaBrowserService` + `MediaSession`. |
| Telecom call (`ConnectionService` / core-telecom) | not documented as covered by Unknown sources; telecom in-call UI is OS-level so likely visible | likely works; must test | Internal/closed (calling beta) | Phase 3; treat as spike #3. |
| Parked (games) | Yes | — | — | Not applicable. |

### Feature → mechanism map

| CarPlay feature | AA mechanism that can cover it | Effort | Sideload gate | Risk |
|---|---|---|---|---|
| Voice-control state template (5 states, buttons) | Template app screen (`ListTemplate`/`MessageTemplate` rows + actions) showing state; **no mic capture in templates** — phone mic + phone audio through AA/Bluetooth | L | AAXLU | No native equivalent; audio routing while a HFP call is active must be tested. |
| Home tabs Talk/Chats/Jobs/Voice | Template app: root `ListTemplate` (4 rows) → sub-lists (`TabTemplate` exists in 1.8 but AA support isn't guaranteed — don't depend on it) | M | AAXLU | Row/depth limits per template; task flow limits. |
| Templated conversation (read replies, reply by voice) | Template app `ConversationItem` + `CarMessage` in `ListTemplate`; host plays messages aloud, dictation comes back via `ConversationCallback.onTextReply`; mark-read via `onMarkAsRead` (API 7) | L | AAXLU + beta tracks | `ConversationCallbackDelegate` voice reply on a sideloaded app (spike #2). |
| Read reply aloud + reply from car | Notification `MessagingStyle` + `RemoteInput` reply action (+ mark-read action) → AA read-aloud + Assistant dictation; reuse `ReplyReceiver` | S | **None** (Unknown sources) | Notification only appears when app is backgrounded (`!inForeground` today); AA shows only active-session history. |
| Talk shortcuts (one-tap Voice Job) | Template app rows; Android has no Voice Job supervisor — shortcut = `prompt.submit` on a fresh/current chat + read aloud via speech socket/TTS | M | AAXLU | No job semantics; result is a normal chat reply. |
| Chats list (pinned/recent) | Template app list from `state.sessions` + `state.pinned`; open = `requestOpenSession` | S/M | AAXLU | None major (see §3.1 bridge). |
| Jobs tab (Voice Jobs) | Android has no `VoiceBackgroundJob`; map to **running chats** (`SessionRow.running`) and/or cron jobs (`state.cronJobs`) — or omit in Phase 1 | S | AAXLU | Semantics differ; be explicit in the row subtitle. |
| Voice mode picker (6 modes) | Android has only **Classic** and **Local Live** (live providers deferred, `ROADMAP.md:56-60`); list those two + Local Live agent-mode toggle | S | AAXLU | No Gemini/Qwen/GPT/Grok parity unless those are implemented. |
| Agent/profile picker | Android is single-connection, profile switching deferred (`ROADMAP.md:65`); show profiles read-only or omit | S | AAXLU | Not equivalent to iOS combined dashboards. |
| Approvals / clarify answered by voice | Notification actions already exist (`NotificationActionReceiver`); for spoken answers either MessagingStyle reply text mapped to clarify answer, or template conversation text | M | none / AAXLU | Asking the user to read approval text aloud is driver-distracting; keep explicit notify actions. |
| Earcons | Synthesised tones (`ToneGenerator`/`AudioTrack`) on Listening→Thinking / →Error when "Status sounds" on, classic/Local Live only | S | none | Keep volume low; don't play over TTS while live mic open (same rule as iOS `CarPlayEarcons.swift:6-9`). |
| Audio interruption resume | `AudioManager` audio-focus / `AudioRecordingCallback` equivalent; resume Local Live after call ends when phone screen isn't showing the call | M | none | Android 14 background mic-start restrictions (foreground service type `microphone` needed). |
| Calls from Hermes | None in Android today (`docs/CONTRACT_VOICE.md:64-74`: `/calls*` unused, `HermesApi` lacks PUT/DELETE) | L | spike | Phase 3 at best: Telecom self-managed call "Call Hermes" = car UI + car mic via HFP; CarPlay CallKit analogue. |
| Settings (Choose first / sounds / shortcuts / voice mode) | Normal phone Settings section; no AA dependency | S | none | Android has no wake phrase → "Listen on CarPlay" maps to "start listening when AA connects" (Local Live) or is dropped. |

---

## 3. Recommended architecture (against this codebase)

### 3.1 State bridge: `CarAutoBridge` (same process as the app)

`CarAppService` runs in the app's process, so it can share the live `ConduitViewModel` the way iOS's
coordinator binds `AppState` (`CarPlayVoiceCoordinator.swift:36-44,160-171`). We already have the
singleton seam used by notifications: `ConduitViewModel.instance` (`ConduitViewModel.kt:10076-10082`).

- Add `app/src/main/java/app/hermesconduit/car/CarAutoBridge.kt` (`object`): exposes
  `fun acquire(app: Application): ConduitViewModel` → returns `ConduitViewModel.instance` or creates
  one (`ConduitViewModel(app)` + `connect()` from saved `ConnectionStore`, the pattern notifications
  rely on at `ReplyReceiver.kt:22-24` and `MainActivity.kt:1020-1029`), registering it as `instance`.
- Methods the car screens call (all already in the VM — no new business logic):
  - sessions: `state.sessions` (`:588`), `state.pinned` (`:630`), `requestOpenSession(id)` (`:1013-1030`), `newSession()`.
  - prompt to a chosen session: `sendQuickReplyToSession(sessionId, text)` (`:1051-1069`, sends
    `prompt.submit` with `session_id`/`text`/`submission_id` over the existing ws RPC). This is the
    equivalent of iOS CarPlay's `prompt.submit` path and works without the phone showing the chat.
  - open a session for streaming transcript: `requestOpenSession(row.id)`; then `state.current` (`:590`),
    `state.messages` (`:591`), `state.busy` (`:592`), `state.approval`/`clarify` (`:593-594`).
  - Local Live: `startLocalLive()` (`:3490-3527`), `toggleLocalLiveMute()` (`:3528-3534`),
    `interruptLocalLive()` (`:3535-3540`), `stopLocalLive()` (`:3541-3571`), `setLocalLiveAgentMode()` (`:3479-3484`);
    state `state.localLive` (`LocalLiveUi`, `:328-353`): `starting/connected/ready/muted/speaking/error`.
  - Classic: `openVoice()`/`closeVoice()` (`:2913-2921`), `voiceRecord()` (`:2969-2991`), `sendVoiceTranscript()`
    (`:2995-3000`), `speakWithSpeechServer()` (`:3008-3094`), `stopVoiceSpeak()` (`:3096-3114`);
    state `state.voice` (`VoiceUi`, `:395-410`).
- Lifecycle: the bridge registers a listener on `state`; `CarAppService` calls `invalidate()` on the
  active `Screen` to refresh templates (developer.android.com/training/cars/communication/templated-messaging
  "Update conversations"). Tear down listeners in `Screen.onStop`/service destroy; never leak the VM.

### 3.2 Manifest + Gradle changes

`app/build.gradle.kts:10` has `compileSdk = 34`, `minSdk = 26`, deps at `:43-62`.

- Add `implementation("androidx.car.app:app:1.8.0")` and `implementation("androidx.car.app:app-projected:1.8.0")`
  (latest stable per releases page, 2026-12-17). Check the library's `minCompileSdk` (may need 35) and
  the `core-telecom` artifact only when Phase 3 starts.
- `AndroidManifest.xml` (`<application>` at `:15-22`): add
  ```xml
  <meta-data android:name="com.google.android.gms.car.application"
             android:resource="@xml/automotive_app_desc" />
  <meta-data android:name="androidx.car.app.minCarApiLevel" android:value="7" />
  <service android:name=".car.ConduitCarAppService"
           android:exported="true" android:label="@string/app_name">
      <intent-filter>
          <action android:name="androidx.car.app.CarAppService" />
          <category android:name="androidx.car.app.category.MESSAGING" />
          <!-- Phase 3: <category android:name="androidx.car.app.category.CALLING" /> -->
      </intent-filter>
  </service>
  ```
- New `app/src/main/res/xml/automotive_app_desc.xml`:
  `<automotiveApp><uses name="notification" /><uses name="template" /></automotiveApp>`
  (add `<uses name="media" />` only if the media browser service ships; templated messaging requires both
  `notification` and `template` — developer.android.com/training/cars/communication/templated-messaging).
- `CarAppService` boilerplate (`car/ConduitCarAppService.kt`): `createHostValidator()` (allow Android
  Auto host package `com.google.android.projection.gearhead`), `createSession()` → `ConduitCarSession`
  with `onCreateScreen` → `CarHomeScreen`; `CarAppActivity` from `app-automotive` is **not** needed for
  Android Auto (that's AAOS); the existing Compose `MainActivity` stays untouched on the phone.
- `QUERY_ALL_PACKAGES` is not needed; host validation uses the documented allowlist.

### 3.3 CarHomeScreen (mirrors CarPlay's four tabs)

Because `TabTemplate`'s AA support isn't guaranteed, build the home as a root `ListTemplate` titled
"Hermes" with four rows that push sub-screens (`Screen.push`), mirroring the tab content:

| Row | Template | Rows (source) |
|---|---|---|
| **Talk** | `ListTemplate` | "New voice chat" (starts Local Live via bridge, or opens new session + voice); "Continue" = `state.current` (`:590`) if any; shortcuts from prefs (≤ 8, title + prompt) → submit prompt to a fresh/current session, read reply aloud (`speakWithSpeechServer`, `:3008`). |
| **Chats** | `ListTemplate` | New chat; Pinned (ids in `state.pinned` `:630`) then Recent from `state.sessions` (`:588`, `SessionRow` at `Model/Models.kt:31-39`), ≤ ~11 rows (CarPlay cap 12 `CarPlayBrowseTemplates.swift:77-90`). Row detail: `preview`/`messageCount`, icon by `source` (`voice`/`cron`/chat). Tap → bridge `requestOpenSession(id)` → push `ConversationScreen`. |
| **Jobs** | `ListTemplate` | Honest stand-in: running chats (`SessionRow.running`) + cron jobs (`state.cronJobs` `:608`, name/schedule/lastStatus). No `VoiceBackgroundJob` exists on Android (gap). Empty state: "No voice jobs". |
| **Voice** | `ListTemplate` | Modes: **Classic** (host-side push-to-talk) and **Local Live** (`local-live` capability, `LocalLive.kt:60`); selecting calls bridge + saves via existing prefs. Local Live agent-mode toggle. Profiles row read-only (single connection, `ROADMAP.md:65`) or omitted. |

### 3.4 Templated conversation (`ConversationScreen`)

- Screen = `ListTemplate` containing a `ConversationItem` (API 7) for the chosen session, with
  `CarMessage`s built from `state.messages` (`:591`): `CarMessage.Builder().setSender(...)`
  ("Hermes"/"You") `.setBody(text)` `.setReceivedTimeEpochMillis(...)` `.setRead(...)` — see
  developer.android.com/training/cars/communication/templated-messaging.
- `ConversationCallback` (`ConversationCallbackDelegate` with `onMarkAsRead` and `onTextReply`,
  `@RequiresCarApi(7)`, API reference): `onTextReply(text)` → `bridge` calls
  `sendQuickReplyToSession(sessionId, text)` (`:1051-1069`). `onMarkAsRead` → update local read state /
  clear the corresponding notification.
- Host reads messages aloud (the `ConversationItem` "play" action) — no TTS in our app required for
  this path; for the voice screen we do our own audio (below).
- Refresh: bridge listener on `state.messages`/`busy` → `invalidate()`; while `state.busy` show the
  last message as "Thinking…" row/status (iOS maps transcribing/thinking → processing,
  `CarPlayVoiceStateMapping.swift:74-82`).
- If the chosen session isn't open on the phone, either (a) `requestOpenSession` it so the VM's
  `messages` stream fills, or (b) keep a per-car-session message buffer fed from gateway events
  (`notifyReply` hook, `ConduitViewModel.kt:7028-7030`). (a) matches iOS (`openChat` opens the chat on
  the phone, `CarPlayVoiceCoordinator.swift:1771-1832`) and reuses existing state; pick (a).

### 3.5 Live voice in the car

There is no AA `CPVoiceControlTemplate` and template apps **cannot open the mic themselves**. Design:

- **Audio path**: the phone's mic (`audio/LocalLiveAudio.kt:18-130` `LocalLiveMic`) captures; audio
  replies play from the phone (`LocalLivePlayer`, `:171+`, `USAGE_MEDIA`/`CONTENT_TYPE_SPEECH`
  `:194-197`, or `Speaker` TTS `ui/Speaker.kt:10-48`) and route to the car over AA/Bluetooth media.
  No car-mic access unless Phase 3's Telecom call (below).
- **Screen** (`CarVoiceScreen`): a `ListTemplate`/`MessageTemplate` that reflects state in the first
  row + actions, mapping **Ready / Listening / Thinking / Speaking / Error** exactly like
  `CarPlayVoiceStateMapping.swift:74-104`:
  - Local Live: `!starting && !connected` → Ready; `starting`/`!ready` → Thinking ("Setting up the
    speech server…"); `muted` → Ready (muted); `speaking` → Speaking; else Listening; `error` → Error.
    (`LocalLiveUi`, `:328-353`; screen strings in `ui/LocalLive.kt:151-158`.)
  - Classic: `voice.on/available/recording/transcript/speakActive/speakSpeaking/speakError`
    (`VoiceUi`, `:395-410`).
- **Actions** (rows or `Action`s): **Listen/Start** → `bridge.startLocalLive()` (`:3490`) or
  `openVoice`; **Mute/Unmute** → `toggleLocalLiveMute()` (`:3528`); **Stop** → `interruptLocalLive()`
  (`:3535`, aborts speech + cancels response); **End** → `stopLocalLive()` (`:3541`); **Browse** →
  pop to home. Map buttons per state like `CarPlayVoiceButton.buttons(for:controls:)`
  (`CarPlayVoiceTemplateFactory.swift:110-126`): Ready/Error → Listen, Browse; active → Mute/Unmute
  (classic paused → Listen) + End; Speaking (classic/Local Live) → Stop + End.
- **Warning — Classic is host-mic today**: `voice.record` (`:2969-2991`) records on the **Hermes
  host** mic, not the phone (`CONTRACT_VOICE.md:591-599`). In a car the host mic hears nothing;
  in-car voice must use **Local Live** (phone mic → `local-live/socket`, `LocalLiveSocket.kt:40-61,467+`)
  or a client-side capture → `/speech-server/socket` path that Android doesn't implement yet. Do not
  present Classic as usable while driving.
- **Earcons**: optional synthesised notes on Listening→Thinking / →Error in classic/Local Live when
  Status sounds is on; same as `CarPlayEarcons.swift:15-36` (no sound files).
- **Phase 3 car-mic route**: Telecom self-managed `ConnectionService` (or Jetpack Telecom) placing a
  "Call Hermes" call; AA shows its in-call UI and gives the car mic over HFP while the app plays audio
  on the call route. CarPlay CallKit analogue (`FEATURE_MAP.md:59,931`). High effort; audio route
  conflicts with media playback (HFP is narrowband unless the car supports wideband).

### 3.6 Notification-powered messaging (works on sideload, no templates)

This is the only path guaranteed by the docs with Unknown sources (developer.android.com/training/cars/testing).

- `notifyReply(text, sessionId)` (`ConduitViewModel.kt:4168-4196`) → switch from `BigTextStyle`
  (`postEventNotification`, `:4074-4105`) to `NotificationCompat.MessagingStyle(title = chat title)`
  with `MessagingStyle.Message("Hermes", text, now)`; keep the existing `RemoteInput` reply action
  (`:4171-4177`, key `ReplyReceiver.KEY_REPLY`, `ReplyReceiver.kt:15-41`) and add a **mark-as-read**
  action (docs require reply + mark-as-read actions); set notification priority
  `IMPORTANCE_DEFAULT`/`PRIORITY_DEFAULT` so AA doesn't treat it as a heads-up (docs: "Set
  notification importance appropriately").
- Conversation identity: per-session notification id or `MessagingStyle.setConversationTitle`; the
  existing reply `Intent` already carries `EXTRA_SESSION_ID` (`:4189-4193`) so `ReplyReceiver` →
  `onQuickReply` → `sendQuickReplyToSession` (`:1051-1069`) works unchanged.
- `automotive_app_desc.xml` must include `<uses name="notification"/>`; manifest meta-data
  `com.google.android.gms.car.application` (see §3.2) — required for AA to consume the notification
  (docs, notification-messaging).
- Approvals/clarify: `notifyApproval`/`notifyClarify` (`:4108-4162`) already have buttons and a
  RemoteInput; keep them, optionally also emit a MessagingStyle "Hermes asks: …" message so AA can
  read it, but do not turn approvals into free-text-only.
- Two caveats to code around: notifications are only posted when `!inForeground` (`:4778,4794,7028-7030`)
  and `setInForeground(true)` cancels all (`:4034-4044`); AA connected with phone screen locked is
  background, so this works, but phone-open + AA connected suppresses them. AA only shows message
  history from notifications received in the active AA session (docs).

### 3.7 Media option (fallback if templates are invisible under AAXLU)

- `MediaBrowserServiceCompat` + `MediaSessionCompat`/Media3 (`androidx.media3`), `automotive_app_desc`
  `<uses name="media"/>`. Browse tree: root "Hermes chats" (browsable) → chats (browsable) → recent
  replies (playable, `FLAG_PLAYABLE`); "Next/prev" moves across recent replies in the chat.
- Playback of a reply = `Speaker.speak` TTS (`ui/Speaker.kt:15-43`) or the existing
  `speakWithSpeechServer` (`ConduitViewModel.kt:3008-3094`, `?mode=speak` socket → `LocalLivePlayer`).
  Implement a `MediaSession` `PlaybackState` (state, position, queue) for listen/skip/pause; media
  audio routes through AA's media channel (no HFP conflict). Works with Unknown sources (docs).
- Effort M/L; value: read replies + transport controls in the car even if template app won't show;
  not a substitute for voice conversation (no mic).

### 3.8 Settings parity

New `AndroidAutoSettingsSection` in `SettingsScreen` (`ui/ConduitApp.kt:2710,2878-2883`, beside
`NotificationSettingsSection` and `SpeechServerSettingsSection`), persisted in `ConnectionStore`
prefs (same store as theme/app-lock):

- **Choose a chat first** — if on, AA home lands on Chats (matches `CarPlayPreferences.choosesChatFirstKey`
  `:36,41-44`; CarPlay root order `CarPlayBrowseTemplates.swift:354-356`).
- **Status sounds** — earcons toggle (default on, like `CarPlayPreferences:72`).
- **Shortcuts** — list of title + prompt, add/edit/delete, max 8, blank refused
  (`CarPlayPreferences.swift:32-33,80-109`); stored device-wide.
- **Listen on Android Auto** — iOS's wake-phrase toggle (`VoiceSettingsView.swift:2283-2294`) has no
  Android Auto analogue (no always-listening wake phrase in Android today); map to "Start a Local
  Live voice chat when Android Auto connects" or omit it and say so in the caption.
- **Voice mode / agent** — Classic / Local Live only; profile switch deferred (`ROADMAP.md:65`).

---

## 4. Phasing and verification

### Phase 0 — spikes (do first; each is a go/no-go)

| # | Question | How to test | If NO |
|---|---|---|---|
| 1 | Does a **sideloaded** Car App Library app appear in AA 18.1 with AAXLU 2.0.1? | Minimal `CarAppService` + `<uses name="template"/>` + `MESSAGING` category, `adb install -r`; AA developer mode → Customise launcher / app list, and phone-screen view. Docs say Unknown sources alone never covers templates (developer.android.com/training/cars/testing), so this is purely the AAXLU hook. | Drop templates; ship Phase 1 notifications + §3.7 media only (both work with Unknown sources). Re-evaluate Play internal track. |
| 2 | Does `ConversationCallback.onTextReply` voice dictation work without Play? | Templated messaging is beta/internal-closed only (developer.android.com/training/cars/communication/templated-messaging); run DHU (`Start head unit server`; `adb forward tcp:5277 tcp:5277`; `$ANDROID_HOME/extras/google/auto/desktop-head-unit`) and real car; speak a reply and check `sendQuickReplyToSession` log (`ConduitReply` Logcat tag already at `ReplyReceiver.kt:19`). | Reply via notification RemoteInput only; keep conversation read-only. |
| 3 | Does phone mic + `LocalLivePlayer` audio (`USAGE_MEDIA`, `LocalLiveAudio.kt:194-197`) route through AA/Bluetooth while the screen is off, and does it survive a HFP call? | Start Local Live from template action; `dumpsys audio`; play music in another app; place a phone call mid-call. | Use TTS/`?mode=speak` media route; restrict voice screen to parked/stopped. |
| 4 | Does `MessagingStyle` notification from sideloaded app show in AA (Unknown sources on)? | Turn on AA developer mode + Unknown sources; background the app; trigger `notifyReply`; check AA notification card, read-aloud, dictated reply. | Fix `automotive_app_desc` / importance; fall back to template conversation only (if #1 passes). |
| 5 | Cold-start: does AA bind `CarAppService` with the app process dead, and does `ConduitViewModel.acquire` restore creds/connect in time? | `adb shell am force-stop app.hermesconduit`; connect to DHU/car; check connect within the wait budget (iOS waits ~ connection timeout, `CarPlayVoiceCoordinator.swift:180-186`). | Show "Connecting…" state and retry; keep foreground service recommended. |

### Phase 1 — S/M: notification messaging + template home/chats

- `MessagingStyle` notifications + mark-as-read + `automotive_app_desc.xml` (`<uses name="notification"/>`,
  `<uses name="template"/>`), manifest meta-data, gradle deps. **Works on sideload regardless of AAXLU.**
- `CarAppService` + `CarAutoBridge` + `CarHomeScreen` (4-row root) + `ChatsScreen` +
  `ConversationScreen` (`ConversationItem`, API 7) — gated on spike #1.
- Settings: Choose a chat first, Status sounds, Shortcuts (store only; car wiring can follow).
- Verify: DHU + real car; AA notification read-aloud/dictation; chat list pinned/recent with
  `state.sessions`; sending from car appears in phone chat and vice versa; no crash when phone process
  is killed/restarted; deep links unaffected (`MainActivity.kt:103-120`).

### Phase 2 — M/L: voice state screen + Local Live in-car + earcons

- `CarVoiceScreen` mirroring the 5 states/button policy of `CarPlayVoiceStateMapping` /
  `CarPlayVoiceTemplateFactory` over `LocalLiveUi`/`VoiceUi`; actions wired to existing VM methods
  (`startLocalLive`, `toggleLocalLiveMute`, `interruptLocalLive`, `stopLocalLive`,
  `speakWithSpeechServer`); earcons; audio-focus/resume; "Listen on AA" preference.
- Verify: start/stop from car screen; mic captured on phone with screen off (foreground service type
  `microphone` if needed); audio audible on car speakers; barge-in/Stop; error states name the fix;
  no `voice.record` use while driving (host mic).
- Settings parity complete.

### Phase 3 — L: Telecom "Call Hermes" + media (+ calls-from-Hermes if ever built)

- Telecom self-managed call (Jetpack Telecom / `ConnectionService`), `CALLING` category, car mic via
  HFP; requires `/calls*` client work first (`CONTRACT_VOICE.md:64-74` — `HermesApi` has no PUT/DELETE,
  no wake/call-ring code in the app).
- Optional `MediaBrowserService` (§3.7) if template app is still uncertain or as a listening fallback.
- Verify: call appears on AA, audio routes to car, hang-up returns to media; calling is beta/closed
  track per docs.

### Testing toolkit (verified from developer.android.com/training/cars/testing + /dhu)

1. AA developer mode: Settings → Apps → Android Auto → Advanced → Additional settings in the app →
   About → tap **Version** 10× (docs). Overflow menu → **Start head unit server**.
2. On the Linux box: `adb forward tcp:5277 tcp:5277`, then
   `$ANDROID_HOME/extras/google/auto/desktop-head-unit` (needs `libc++1`/`libc++abi1`, glibc ≥ 2.32).
3. Real car: enable **Unknown sources** in AA developer settings for notifications/media; templates
   still require spike #1. Internal App Sharing / internal test track if a Play-distributed build is
   acceptable for testing (docs "Test in real vehicles").
4. On-phone: AA settings has a phone-screen view; `adb logcat -s ConduitReply` already traces quick
   replies (`ReplyReceiver.kt:19`).

---

## 5. What will never map, and what iOS never had

**Never map (CarPlay-only):**

- `CPVoiceControlTemplate` itself: the animated state artwork/repeats (`CarPlayVoiceArtwork.swift`),
  the system-drawn 5-state carousel, icon-only action buttons (iOS 26.4+ `CPButton`), and Apple's
  "voice app opens straight into voice" rule (`CarPlayPreferences.swift:41-44`). AA templates are
  list/grid/message based; our voice screen is an approximation.
- Native CarPlay tab-bar home (`CPTabBarTemplate`) with per-tab lists and the car's automatic row
  cap; AA uses pushed lists (and possibly `TabTemplate`, unverified on AA).
- Siri/CarPlay wake phrase "Listen on CarPlay" (`VoiceSettingsView.swift:2283-2294`) — no AA
  equivalent; Android wake-word always-listening would be a new microphone foreground service (L,
  privacy/Doze risk), not Android Auto parity.
- CarPlay/CallKit "call from Hermes" ringing UI — needs a Telecom call implementation iOS has and
  Android doesn't.
- iOS's combined-dashboard agent picker across multiple profiles (`CarPlayVoiceTemplateFactory`/`CarPlayBrowseTemplates.swift:213-235`)
  — Android is single-connection (`ROADMAP.md:65`).
- Cards/transcript are absent on CarPlay and remain absent on AA templates for the same driver-safety
  reason (AA's own guidelines); approvals stay notification actions.

**What iOS never had (AA-specific wins to design for, not copy):**

- Notification-shade messaging: `MessagingStyle` + `RemoteInput` reply read-aloud/dictated by AA
  (works with Unknown sources) — iOS has in-app notifications but CarPlay doesn't surface them as a
  messaging conversation.
- Media browse tree + playback controls (`MediaBrowserService`/`MediaSession`) for replaying replies
  and next/prev across them — no CarPlay media equivalent.
- AA's own in-call Telecom UI for a "Call Hermes" call (CarPlay uses CallKit, but the AA route is
  independent of templates).
- Multiple device-wide quick-reply actions in one notification (Android already has reply-to-recent-chats
  actions, `notifyReply` `:4167-4194`; AA can expose them as messaging actions).
