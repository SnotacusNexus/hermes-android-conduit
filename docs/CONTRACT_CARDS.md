# Conduit Push — Rich Cards / Boards / Artifacts / Live Pages / Workspace Contract (Android)

Source of truth: plugin `/home/snotacus/.hermes/plugins/conduit_push` (installed **v0.290.2**,
capabilities probed 2026-12-17), iOS app `/home/snotacus/src/hermes-conduit`, and the Android app
`/home/snotacus/projects/hermes-android-conduit` (READ ONLY). Sibling contract:
`docs/CONTRACT_CHAT_EXTRAS.md` — same conventions (auth cookie, `?profile=`, `Cache-Control: no-store`,
JSON error `{ "detail": "..." }`, unknown fields ignored).

All plugin routes are mounted under:

```
https://<dashboard>/api/plugins/conduit_push/<path>
```

## 0. Capability gates and conventions

Fetch `GET /capabilities` once after connect (live sample: `version: "0.290.2"`, 188 capabilities).
Relevant gates:

| Feature | Capability string | Routes |
|---|---|---|
| Cards in chat (tool answers) | `board-cards`, `composed-cards`, `diff-cards`, `review-cards`, `local-card-media`, `info-cards`, `media-cards`, `live-cards` | no route; parsed from `conduit_show` answer / events |
| Checklist ticks | `board-checklists` | `GET/POST /boards/checklists` |
| Card taps / drop | `card-taps`, `card-tap-drop` | `POST /boards/taps`, `DELETE /boards/taps` |
| Group-room boards | `room-boards` | `GET /boards/rooms` |
| Desktop line boards | `desktop-boards` | `GET /boards/desktop`, `POST /boards/desktop/seen` |
| Long diff body | `diff-cards` | `GET /boards/diffs` |
| Review rounds | `review-cards` | `GET /boards/reviews` |
| Artifacts | `artifacts`, `artifact-video-audio` | `GET /artifacts` |
| Saved artifacts | `artifact-pins` | `GET/POST/DELETE /artifacts/pins` |
| Live Pages | `pages` | `/pages*` |
| Workspace Folder | `workspace-files`, `workspace-copy` | `/workspace/list|search|recent|resolve|<action>` |
| Folder resolve folders | `workspace-resolve`, `workspace-resolve-folders` | `GET /workspace/resolve` → `isDirectory` |
| Workspace Git | `workspace-git` | `/workspace/git/*` |
| Terminals | `terminals` | `/terminals*`, `WS /terminals/socket` |
| Host dev-server preview | `workspace-preview` | `ANY /workspace/preview/{port}/{path}` |
| Review changes list | `review-changes` | `GET /review-changes` |

Profile/query rules are identical to `CONTRACT_CHAT_EXTRAS.md` §1:
- Omit `profile` for the default profile; use `?profile=<urlencoded>` otherwise. `?conduit_profile=`
  is accepted where the dashboard process is needed.
- iOS omits `profile` on some reads (e.g. `LineBoards.readPath` uses explicit profile;
  `PagesClient.route` uses `DashboardPath.withExplicitProfile`). Android currently has no profile
  support — all `HermesApi` calls target the single signed-in dashboard profile.
- Errors are `{"detail": "..."}` with 400/403/404/409/410/413/429/501/502/503/504. `404` with
  `detail: "Plugin not found"` means the plugin is off for that profile.
- `null` is meaningful (`path`, `top`, `entry`, `status`, `size`, `note`, `description`).

### Android transport baseline (what exists today)

- `ConduitViewModel.kt:333` builds `HermesApi`, logs in with `loginPassword`, opens `HermesRpc`
  (`/api/ws`). `api` is `private` (`ConduitViewModel.kt:273`).
- `HermesApi.kt`: in-memory `CookieJar` (L37-55), `loginPassword` (L74-90), `mintTicket` (L92-106),
  `get(path): JsonObject?` (L108-115), `post(path, JsonObject): JsonObject?` (L117-124). Only JSON
  objects; **no PUT, DELETE, encoded-body POST, streaming download, or raw text GET**.
  `OkHttpClient` has `readTimeout(0)` (L48-53); per-call timeouts are needed.
- `HermesRpc.kt` only handles JSON-RPC calls and `event` frames → `StreamEvent` with
  `type/sessionId/text/content/reasoning/messageId/payload` (`Models.kt:89-135`).
- `ConduitViewModel.onEvent` (`L1701-1763`) handles message/thinking/session/error events only; it
  **ignores** `tool.start` and `tool.complete`.
- `Models.kt:51-87` `ChatMessage` has no tool input/output/status; `messageFromRow` only reads
  `role`, `text|content`, `reasoning`, `name`, `row_id`. Tool arguments and results are lost.
- `ui/Markdown.kt` is a Markdown subset renderer only — it has **no directive or card parser**.
  `::preview{file="..."}` is handled by a regex in `ui/ConduitApp.kt:702-746`, which strips it from
  text and renders a "▶ Preview" button; `ConduitViewModel.openPreview` (L975-991) fetches
  `/api/fs/read-data-url?path=...`, decodes the data URL and shows it in a plain `WebView`
  `PreviewDialog` (`ConduitApp.kt:1352-1385`) with JS and DOM storage enabled and no sandbox.
- Existing Files UI uses Hermes' own `/api/fs/*` routes (`default-cwd`, `list`, `read-text`,
  `write-text`, `read-data-url`) in `ConduitViewModel.kt:874-991`, not the plugin `/workspace/*`
  routes. No Artifacts, Live Pages, cards, boards, workspace-git, host terminals, or host preview.

Live samples below were captured from `https://hermes-web.gophernuttz.us` with the dashboard
password-login cookie. They are illustrative and truncated; field shapes are exact.

---

## 1. Rich cards — schema and arrival in chat

### 1.1 Where the schema lives

- `cards/card-schema.json` (`version: 7`, `max_cards: 12`) is the single source; iOS ships a
  byte-identical copy (`Conduit/Cards/card-schema.json`) and `Conduit/Cards/RichCardSchema.swift`
  normalizes with it (L44-110). Plugin normalizer: `card_schema.py:normalize_cards` (L153-196),
  `normalize_card` (L187-196), `_apply_rules` (L453-615).
- `cards/card-vectors.json` has 64 shared test vectors run by both `tests/test_cards.py` and
  `RichCardSchemaTests`. Use them for Android tests.
- Android should either port the schema normalizer or (simpler) consume the already-normalized
  cards in the `conduit_show` answer; still copy `card-schema.json` to render/validate and for
  `show_on_screen` if voice cards are ever added.

### 1.2 How cards arrive in a chat

Cards are **not** a message text marker and not a separate REST resource. They are the structured
result of the Hermes tool `conduit_show`:

1. **Live stream** — the gateway `/api/ws` sends JSON-RPC `event` notifications:
   - `tool.start` / `tool_call`: payload has `name` (e.g. `conduit_show`), optional
     `args_text` | `context` | `input` | `arguments` | `args` (JSON), and `tool_id` |
     `tool_call_id` | `call_id`. iOS: `StreamEventParser.swift:146-161`,
     `AppState+StreamEvents.swift:577-643` (`applyToolStart`).
   - `tool.complete` / `tool_result`: payload has `name`, `tool_id` | `tool_call_id` | `call_id`,
     and `output` | `result` (string — for `conduit_show` this is the board JSON answer).
     iOS: `StreamEventParser.swift:163-169`, `AppState+StreamEvents.swift:645-770`
     (`applyToolComplete`). A tool result can be large (iOS raises the socket frame limit to 64 MiB,
     `HermesClient.swift:1308`); Android's OkHttp/JSON parser must tolerate multi-MB frames.
   - Replays after `session.resume` can resend `tool.start`; iOS deduplicates by stable tool id
     (`AppState+StreamEvents.swift:590-613`).

2. **Stored transcript rows** (`session.resume` / history):
   - An assistant row may carry `tool_calls`; iOS projects each call into a `ChatMessage` with
     `role: "tool"`, `tool: {id, name, input, output, status}` (`HermesClient.swift:7079-7155`,
     `7225-7245`; `Models.swift:279-294`, `867`).
   - The matching `role: "tool"` result row (`tool_call_id`, `name`, `content`) fills `output`
     (`HermesClient.swift:7088-7122`).
   - Compact resume rows may have `context` preview and `args` but no output. iOS deliberately keeps
     a `conduit_show` row's `cards` arguments when the answer is absent so resumed chats still draw
     (`HermesClient.swift:7127-7155`, `RichCard.swift:178-232`, `RichCard.keptNoAnswer` L213-215).

3. **The board JSON answer** (`conduit_show` output, also `show_tool.py:_board` L1214-1234,
   `show_tool.py:_in_chat` L1196-1211):
```json
{
  "ok": true,
  "cards": [ /* normalized card objects, max 12 */ ],
  "layout": "tabs",
  "next": ["Make it $1,500", "Add a day in Sequoia"],
  "markdown": "### Title\n\n...",
  "directive": "::conduit-board{id=\"cb-0123456789ab\"}",
  "problems": ["cards[1].table.rows: ..."],
  "note": "[Conduit: ...]"
}
```
   - `ok` true; `cards` array (may be absent on error/markdown-only replies).
   - `layout`: `"stack"` (default) or `"tabs"`; only present/used when `cards.len > 1`.
   - `next`: up to 4 plain-message follow-ups (`normalize_next`, `card_schema.py:988-1013`):
     rejected if they start with `/` or `!`, contain `` ` ``, or contain `@` followed by
     `[\w/.~]`; duplicates case-insensitive dropped; max 200 chars each.
   - `markdown`: fallback rendering of the whole board (`card_schema.fallback_markdown`, L1471+;
     iOS `RichCardSchema.cleanMarkdown` L359). iOS shows it in place of the board if any card can't
     be drawn (`RichBoard.board(for:)` L266-295).
   - `directive`: optional `::conduit-board{id="cb-<12 hex>"}` line where a reply can place the
     board.
   - `problems`/`note`: model-facing diagnostics; clients ignore.

4. **Reply marker `::conduit-board{id="cb-…"}`**:
   - Syntax: starts a word; attributes `key="value"` or `key='value'`; id must match
     `cb-[0-9a-f]{12}`. It is only recognized outside fenced code, blockquotes and tables
     (`TranscriptDirectives.swift:28-108`, `179-240`; `LineBoards.swift:21-39`).
   - The reply is split at those lines into text/board pieces
     (`TranscriptDirectives.pieces(in:placing:)` L214-240).
   - A board named by a reply in the same turn is taken from the `conduit_show` tool row's answer
     (`LineBoards.placement` L81-149). If no row drew it, iOS reads the board from
     `GET /boards/desktop?id=cb-…` (`AppState+LineBoards.swift:24-93`), which is the plugin's
     path for boards whose `conduit_show` call leaked out as text (`__init__.py:2455-2539`).
   - A line naming an earlier turn's board draws nothing; a board placed by a reply hides its
     `conduit_show` row (`LineBoards.Placement.hiddenRows` L55-57).
   - Android equivalent: strip `::conduit-board{...}` lines from display text, match to the
     `conduit_show` row in the same turn, and fall back to `GET /boards/desktop` only when the
     plugin reports `desktop-boards`.

5. **Group room boards** — `GET /boards/rooms?profile=&room_id=…` returns boards shown by agents in
   a room this host runs; each is drawn under the agent's next message (match `profile` to speaker,
   `created_at >= at - 5s` and `<= at + 15 min`; `RoomBoards.swift:33-66`).

6. **Voice live cards** — live models' `show_on_screen` parameter is built from the same schema
   (`RichCardSchema.swift:1-14`, `GeminiLiveToolBridge.swift:180`), and cards are kept with the
   voice turn in `voice_calls.py:214`. Not required for chat parity.

7. **`live` replacement** — a card with `live: "order-4411"` replaces earlier cards with the same
   live name in the conversation. Only the first card in one `conduit_show` set keeps a duplicate
   live name (`card_schema.py:174-180`; iOS `RichCard.latestLiveRows` L256-268). Checklist ticks are
   keyed by `live`, else `title`, else `"checklist"`, lowercased (`RichChecklistMemory.listKey`
   L148-156; `checklist_store.list_key` L63-70).

### 1.3 Card object — shared fields and schema (version 7)

Every card: `type` (required), optional `title` (≤80), `live` (≤60), `source` (all types except
`map`/`place`/`places`), `actions` (≤3). Each type keeps only its own field(s):

```
type = map | place | places | stats | chart | weather | comparison | steps | media | contact |
       status | table | timeline | checklist | list | progress | callout | diff | review | composed
```

Shared sub-shapes:

- `source`: `{ "name": str≤40 (required), "url": "https://…"≤500 (optional) }`. Required on
  `weather` and `media`; also `diff` example carries one.
- `actions[]`: `{ label≤40 (required), action: "open"|"copy"|"send"|"tap" (required), id≤40,
  target≤1000, symbol≤60, style: "primary"|"plain"|"destructive", confirm≤120 }`.
  - `tap` needs unique `id` and a plain-message `label` (no leading `/`/`!`, no `` ` ``, no
    `@[letter/digit/_/./~]`), no `target`.
  - `open`/`copy`/`send` need `target`; `open` allows only `https://`, `maps:`, `tel:`, `sms:`,
    `mailto:`, `calshow:`, `x-apple-reminderkit:` with no spaces/quotes, and `send` needs a plain
    message. One `primary` button per card (extra primaries downgraded to `plain`).
  - Rules: `card_schema.py:_button_rules` L801-837; iOS `RichComposedCard.swift:27-63`.
- Maximum 6 fields across a composed card (`_field_rules` L746-748); field labels/ids/placeholders
  that look like secrets (password/pin/otp/cvv/etc.) are dropped (`names_secret` L672-678).

#### Type-by-type example JSON (all valid normalized outputs from `card-vectors.json`)

**map** (`places[]` 1..10, optional `route{to, from?, mode: driving|walking|transit|cycling}`):
```json
{"type":"map","title":"Dinner and the show","places":[{"name":"Kin Khao","address":"55 Cyril Magnin St, San Francisco","lat":37.7853,"lon":-122.4089,"note":"Get the khao soi."},{"name":"Orpheum Theatre","lat":37.779,"lon":-122.4148}],"route":{"to":1,"from":0,"mode":"walking"}}
```
A place: `{name≤120 (required), address≤200, lat -90..90, lon -180..180, place_id≤200,
note≤300, rating{value 0..5, count?, source, url?}, hours{text,source,url?},
price{text,source,url?}, photo{url(https),source,page_url?}}`. Photos must be https. A route is
kept only on a map when every place survived and indices are valid and `from != to`.
Place rules: `card_schema.py:_place_rules` L1061-1084; iOS `RichCard.swift:283-359`.

**place** (keeps only the first place; iOS shows detail card + Apple Maps lookup):
```json
{"type":"place","title":"Kin Khao","places":[{"name":"Kin Khao","address":"55 Cyril Magnin St, San Francisco","lat":37.7853,"lon":-122.4089,"note":"Get the khao soi."}]}
```
`RichCard.swift:34, 76, 139-158`; lookup in `RichPlaceLookup.swift`.

**places** (carousel; `places[]` 1..10):
```json
{"type":"places","places":[{"name":"Tartine","rating":{"value":4.6,"count":5120,"source":"Google","url":"https://maps.google.com/?cid=1"}}]}
```

**stats** (`stats[]` 1..6; `label≤40`, `value≤24`, `detail≤60`, `change≤16`,
`trend: up|down|flat`, `tone: good|bad|neutral`, `spark[]` 2..30 numbers):
```json
{"type":"stats","title":"This week","source":{"name":"Health","url":"https://example.com/health"},"stats":[{"label":"Steps","value":"58,204","detail":"daily average 8,315","change":"+12%","trend":"up","tone":"good","spark":[7012,8120,9433,6022,8811,9302,9504]},{"label":"Sleep","value":"7 h 05 min","trend":"flat"}]}
```

**chart** (`kind: line|bar|area|pie`, `labels[]` 1..24, `series[]` 1..4, each series
`{name?, values[]}` with one value per label; pie keeps only first series and no negative values;
`unit?`):
```json
{"type":"chart","title":"Sales","source":{"name":"Shopify"},"chart":{"kind":"bar","labels":["Mon","Tue","Wed"],"series":[{"name":"This week","values":[120,95.5,140]},{"name":"Last week","values":[100,110,90]}],"unit":"USD"}}
```
`card_schema.py:_chart_rules` L1086-1106; iOS `RichInfoCard.swift`.

**weather** (`source` required; `weather{place?, unit: C|F (required), now?{temp, condition,
text?}, hours?[], days?[]}`; conditions `clear, partly_cloudy, cloudy, fog, drizzle, rain,
heavy_rain, thunderstorm, snow, sleet, wind`; a day with low > high is dropped; needs at least
`now`, `hours` or `days`):
```json
{"type":"weather","title":"Berlin today","source":{"name":"Open-Meteo","url":"https://open-meteo.com/"},"weather":{"place":"Berlin","unit":"C","now":{"temp":18.5,"condition":"partly_cloudy","text":"Feels like 17"},"hours":[{"time":"14:00","temp":19,"condition":"cloudy","precip":20},{"time":"15:00","temp":20}],"days":[{"day":"Today","low":12,"high":21,"condition":"rain","precip":60},{"day":"Wed","low":10,"high":16}]}}
```
Rules: `_apply_rules` L493-508; iOS `RichInfoCard.swift`.

**comparison** (`options[]` 2..4; each `{name≤60, summary?, facts?[{label,value}], pros?, cons?,
recommended?}`; one recommended at most):
```json
{"type":"comparison","title":"Which phone","source":{"name":"Apple"},"options":[{"name":"iPhone 17","summary":"The sensible pick.","facts":[{"label":"Price","value":"$799"}],"pros":["Great value"],"cons":["60 Hz"],"recommended":true},{"name":"iPhone 17 Pro","facts":[{"label":"Price","value":"$1,099"}]},{"name":"iPhone Air","recommended":false}]}
```
Rules: L509-516; iOS `RichInfoCard.swift`.

**steps** (`steps[]` 1..20 `{text≤300, timer? seconds 1..86400}`, optional `needs[]` ≤30 of ≤120):
```json
{"type":"steps","title":"Soft-boiled eggs","needs":["2 eggs","A small pot"],"steps":[{"text":"Bring water to a boil."},{"text":"Lower the eggs in and simmer.","timer":390},{"text":"Cool them in cold water."},{"text":"Wait a day"}]}
```
iOS `RichInfoCard.swift`; ticks are local only (not host-synced).

**media** (`source` required; `media[]` 1..12 `{kind: image|video|audio, url(https or local
MEDIA:<path> image), title?, by?, caption?, duration? 1..86400, artwork? (https, video/audio),
page? (https), mtime? (local image only)}`):
```json
{"type":"media","title":"Apollo 11","source":{"name":"NASA","url":"https://nasa.gov"},"media":[{"kind":"image","url":"https://a.test/moon.jpg","title":"Moon","page":"https://a.test/moon"},{"kind":"video","url":"https://a.test/launch.m3u8","by":"NASA TV","duration":300,"artwork":"https://a.test/launch.jpg"},{"kind":"audio","url":"https://a.test/talk.mp3","caption":"The landing"}]}
```
Image does not keep duration/artwork. Local image shorthand: `"media": "/path/shot.png"` or an item
with `media` instead of `url` is expanded (`_prepared_media` L233-253). Rules: L517-549; iOS
`RichMediaCard.swift`; local card images load via `/api/media?path=` then
`/api/fs/read-data-url` (`AppState+ChatSupport.swift:145-167`).

**contact** (`people[]` 1..6 `{name≤80, detail?, phone?, email?, url?, address?, note?,
message?≤1000, photo?{url,source,page_url?}}`; phone must match digits/`+ - ( ) .` with 3..20
digits; email validated; `message` kept only with phone or email; photo https):
```json
{"type":"contact","source":{"name":"Yelp"},"people":[{"name":"Dr Lee","detail":"Dentist","phone":"+1 (415) 555-0100","email":"front@lee.example","url":"https://lee.example","address":"1 Main St","note":"Open Saturdays","photo":{"url":"https://a.test/lee.jpg","source":"Yelp"}},{"name":"Sam"},{"name":"Ana"},{"name":"Bo"}]}
```
Rules: L550-567; iOS `RichMediaCard.swift` (contact lookup against device contacts).

**status** (`status{state≤60, phase: waiting|active|done|problem, progress 0..1, detail≤200,
eta≤40, milestones?[{label,done}]}`; usually has `live`):
```json
{"type":"status","title":"Your order","live":"order-4411","source":{"name":"UPS"},"status":{"state":"Out for delivery","phase":"active","progress":0.75,"detail":"3 stops away","eta":"14:20","milestones":[{"label":"Ordered","done":true},{"label":"Shipped","done":true},{"label":"Delivered"}]}}
```
iOS `RichMediaCard.swift`.

**table** (`table{columns[] 1..6 ≤40, rows[][] 1..50 each row exactly len(columns) ≤6 cells ≤80}`;
cells prepared as text; numeric/null blanks become `–`):
```json
{"type":"table","title":"Top companies","source":{"name":"Yahoo Finance"},"table":{"columns":["Company","Cap ($T)","Change","4"],"rows":[["Apple","3.1","+1.2%","1"],["Nvidia","2.95","-0.5%","–"],["Microsoft","–","–","–"],["Meta","1.5","0.25","-7"]]}}
```
Rules: `_prepared` L204-230, L568-582; iOS `RichBoardCard.swift:13+`.

**timeline** (`timeline[]` 1..14 `{label≤40, title?, stops[] 1..12 {time?, text≤200, place?,
note?}}`):
```json
{"type":"timeline","title":"Yosemite in May","timeline":[{"label":"Day 1","title":"The Valley","stops":[{"time":"09:00","text":"Mist Trail to Vernal Fall","place":"Vernal Fall, Yosemite","note":"Start early"},{"time":"Evening","text":"Dinner at the Ahwahnee"}]}]}
```

**checklist** (`checklist[]` 1..40 `{text≤120, group?}`; duplicate text case-insensitive dropped;
ticks synced by `POST /boards/checklists`, keyed by live/title):
```json
{"type":"checklist","title":"Iceland in June","live":"packing","checklist":[{"text":"Rain jacket","group":"Clothes"},{"text":"Swimsuit","group":"Clothes"},{"text":"Passport"}]}
```
iOS `RichBoardCard.swift:167+`, `RichChecklistMemory.swift`; tick backend §2.3.

**list** (`list[]` 1..20 `{title≤80, detail?, value?, url?, photo?{url(https),source}}`;
optional `ranked: bool`):
```json
{"type":"list","title":"Biggest companies","list":[{"title":"Apple","detail":"Phones and services","value":"$3.1T","url":"https://apple.com","photo":{"url":"https://img.test/a.jpg","source":"Wikimedia"}},{"title":"Nvidia","value":"$2.9T"},{"title":"Microsoft"}],"ranked":true}
```

**progress** (`progress[]` 1..6 `{label≤40, value≥0, goal>0, unit?}`; goal 0 dropped):
```json
{"type":"progress","title":"Goals","progress":[{"label":"Savings","value":1250,"goal":5000,"unit":"USD"},{"label":"Over","value":12,"goal":10}]}
```

**callout** (`callout{text≤500, tone: tip|note|warning}`):
```json
{"type":"callout","callout":{"text":"Book Half Dome permits months ahead.","tone":"warning"}}
```

**diff** (`diff{files[] 1..300, added, removed, more_files?, id?}`; each file `{path≤300,
old_path?, status: modified|added|deleted|renamed, binary?, added, removed, cut?,
hunks?[{old_start, new_start, context?, lines[]}]}`; hunk lines must start with `+`, `-` or
space and keep whitespace; `id` is host format `cd-[0-9a-f]{16}`; input may be
`inputs.diff {patch|patch_file|before+after, name?}` which the plugin parses):
```json
{"type":"diff","title":"Fix the login retry","source":{"name":"PR #1713","url":"https://github.com/example/app/pull/1713"},"diff":{"files":[{"path":"Sources/Login.swift","status":"modified","added":2,"removed":1,"hunks":[{"old_start":40,"new_start":40,"context":"func retry() {","lines":["     let delay = 2.0","-    attempts += 2","+    attempts += 1","+    log(attempts)","     return delay"]}]},{"path":"docs/login.md","old_path":"docs/sign-in.md","status":"renamed","added":0,"removed":0},{"path":"Assets/logo.png","status":"added","binary":true,"added":0,"removed":0}],"added":2,"removed":1,"more_files":3,"id":"cd-0123456789abcdef"}}
```
A diff too long for the answer carries files without hunks + `id`; the full diff is read from
`GET /boards/diffs?id=cd-…` when opened (§2.1). Rules: `_diff_rules` L903-928, `read_diff` L1150+,
`carries_whole`/`answer_diff` L1446-1469. iOS `RichDiffCard.swift:18-229`, loader L236-281.

**review** (`review{id (rv-[0-9a-f]{16}), round 1..99, for? (W[0-9]{1,6}), decisions[] 1..6
{id, title≤80, text?, layout: side|switch|before_after, options[] 2..6 {id, label≤60, text?,
recommended?, kind: page|image, url (https, image only)}}, settled?[{title, mark: approve|skip,
choice?, round?}]}`):
```json
{"type":"review","title":"Recipe app home","review":{"id":"rv-0123456789abcdef","round":2,"for":"W3","decisions":[{"id":"layout","title":"Home layout","text":"How the first screen reads","layout":"switch","options":[{"id":"A","label":"Cards","recommended":true,"kind":"page"},{"id":"B","label":"List","text":"Denser","kind":"page"},{"id":"C","label":"Photo","kind":"image","url":"https://img.test/c.png"}]}],"settled":[{"title":"Save button colour","mark":"approve","choice":"Amber","round":1}]}}
```
The tool input uses `inputs.review[]` where each option carries one of `html`, `file` or `image`;
the plugin stores pages and replaces them with ids/server refs. The card carries only ids/labels;
pages come from `GET /boards/reviews` (§2.2). Marks go through `POST /boards/taps` with
`action:"review"` (§2.4). Rules: `_review_rules` L930-981; iOS `RichReviewCard.swift:20-208`.

**composed** (`sections[]` 1..8, each `{layout: column|row, more?: bool, items[] 1..6}`, element
`kind: text|metric|badge|icon|image|progress|divider|field|button`; `field` inputs
`text|choice|toggle|date|number`; `button` uses shared button fields):
```json
{"type":"composed","title":"Email to Mei","live":"email-mei","source":{"name":"Gmail"},"sections":[{"items":[{"kind":"badge","text":"Not sent","tone":"warning"}]},{"layout":"row","items":[{"kind":"field","value":"mei@example.com","input":"text","label":"To","id":"to"},{"kind":"field","value":"Friday","input":"text","label":"Subject","id":"subject"}]},{"more":true,"items":[{"kind":"field","value":"Hi Mei, see you Friday.","input":"text","lines":6,"placeholder":"Message","id":"body"}]},{"items":[{"kind":"text","text":"Nothing is sent until you tap Send.","role":"caption"},{"kind":"divider"},{"kind":"metric","tone":"accent","value":"3","change":"+1","label":"Attachments"},{"kind":"icon","symbol":"paperclip"},{"kind":"progress","progress":0.5,"label":"Uploaded"},{"kind":"image","url":"https://a.test/p.png","label":"Preview"}]}],"actions":[{"label":"Send","action":"tap","id":"send","symbol":"paperplane.fill","style":"primary","confirm":"Send to Mei?"},{"label":"Discard","action":"tap","id":"discard","style":"destructive"},{"label":"Open Gmail","action":"open","target":"https://mail.google.com/"}]}
```
Rules: `_composed_rules` L696-735, `_element_rules` L713-735, `_field_rules` L738-780; iOS
`RichComposedCard.swift:19-203`, views `RichComposedCardViews.swift`.

### 1.4 Saved templates (`card_templates.py`)

`conduit_show` accepts `save_templates[]` (≤4) to save/delete composed templates and a card of
`type: "template"` to fill one. **Templates are expanded server-side before normalization**, so
clients never see `type:"template"`; they receive a normal `type:"composed"` card. A template is a
composed card with `{{slot}}` placeholders; a section with `"repeat":"slot"` is repeated per list
item using `{{slot.key}}` (max 20 items, and total sections ≤8). Saved per profile in
`conduit-card-templates.json`, max 50 templates, ≤16 KB each.
iOS schema has no template type; `RichCardSchema.swift` only handles normalized composed cards.

---

## 2. Boards — endpoints and actions

All are under `/api/plugins/conduit_push`. Every response is `no-store`. Rate limits: boards reads
240/min; checklists 240/min; taps 60/min; tap drops 60/min.

### 2.1 `GET /boards/diffs` — whole diff kept for a long diff card

- **Query**: `id` (required) `cd-[0-9a-f]{16}`; `profile` optional.
- **Response**: `{"diff": RichDiff}` (no `ok`), where `diff` is the same shape as the card's
  `diff` object (§1.3 diff: `files[]` with hunks, `added`, `removed`, `more_files?`, `id?`).
  Invalid id → 400 `{"detail":"id names a diff: cd- and 16 hex digits"}`; gone → 404
  `{"detail":"That diff is gone"}`.
- **Store**: `room_boards.KeptDiffs` in root home (`conduit-diffs/<id>.json`), newest 200, keeps
  30 days (`room_boards.py:227-291`). Route: `dashboard/api/boards.py:299-313`.
- **iOS**: `RichDiffCard.swift:236-281` (`RichDiffLoader.diff`, path L240, `readPath` L254),
  capability `diff-cards`; reader installed in `AppState+Boards.swift:200-207`.
- **Live** (`id=cd-0123456789abcdef`):
```json
HTTP 404
{"detail":"That diff is gone"}
```
- **Android notes**: add `HermesApi.get("/api/plugins/conduit_push/boards/diffs?id=…")`; no
  Android diff card or loader exists. If implementing only fallback Markdown, this can be skipped
  until diff cards render.

### 2.2 `GET /boards/reviews` — one round of a review card

- **Query**: `id` (required) `rv-[0-9a-f]{16}`, `round` optional positive integer (default latest);
  `profile` optional.
- **Response**: `{"review": RichReviewRound}` (no `ok`):
  - `id`: string
  - `round`: integer, `rounds`: integer (total rounds)
  - `title`: string
  - `for?`: string (workstream ref, e.g. `W3`)
  - `decisions[]`: same decision shape as the card
  - `pages`: object mapping `"<decision_id>/<option_id>"` → HTML string (each page ≤300k chars from
    `html`, files ≤1 MB, total round pages ≤6 MB; images are wrapped as base64 HTML pages;
    `review_store.py:83-123`)
  - `marks`: `null` or `{decisions:[{decision, mark, option?, note?}], note?, at?, tap?}`
    (`tap` stripped by `_shown_marks` L195-199).
  - Errors: 400 invalid id/round; 404 `{"detail":"That review is gone"}`.
- **Store**: `review_store.KeptReviews.read` (`review_store.py:352-370`), root home
  `conduit-reviews/rv-*/`; route `boards.py:338-353`.
- **iOS**: `RichReviewCard.swift:155-208` (`RichReviewRound`), `RichReviewLoader` L244-339
  (`readPath` L275 builds `id` + `round`), capability `review-cards`; installed in
  `AppState+Boards.swift:212-219`.
- **Live** (`id=rv-0123456789abcdef`):
```json
HTTP 404
{"detail":"That review is gone"}
```
- **Android notes**: missing. Reviewer UI needs GET + `PUT`/`DELETE` later only for pages; for
  reviews just GET; marks sent via `/boards/taps` (§2.4). Android has no `PUT`/`DELETE` in
  `HermesApi`.

### 2.3 `GET` / `POST /boards/checklists` — checklist ticks

**GET `/boards/checklists`**
- **Query**: `session` repeated (up to 4 kept per save; read accepts list), `profile` optional.
- **Response**:
```json
{"ticks": {"<checklist-key>": ["Ticked item text", "..."]}}
```
  No `ok`. Key is `live` or `title` or `"checklist"` lowercased (`checklist_store.list_key` L63-70).
  Ticks are compared case-insensitively; items max 40, ≤120 chars; wrong/missing `session` → 400
  `{"detail":"sessions is a list of the chat's ids"}` / `"sessions needs the chat's id"`.
- **Store**: `checklist_store.ChecklistStore.ticks` L162-172; keeps 90 days; route `boards.py:68-83`.

**POST `/boards/checklists`**
- **Body** (max 32 KB):
```json
{
  "sessions": ["<chat-runtime-id>", "<chat-durable-id>"],
  "key": "packing",
  "title": "Iceland in June",
  "items": ["Rain jacket", "Swimsuit", "Passport"],
  "change": {"item": "Rain jacket", "ticked": true}
}
```
  - `sessions`: required list, 1..4 non-empty ≤200 chars each, deduped.
  - `key`: required, ≤80 chars, lowercased by server.
  - `items`: list ≤40 of strings ≤120, deduped case-insensitively.
  - Either `change` `{item, ticked:boolean}` (single tick applied to newest host state) **or**
    `ticked: ["..."]` (replace whole state). `title` optional ≤80.
- **Response**: same `{"ticks": {…}}` for the chat after the save.
- **Store**: `checklist_store.ChecklistStore.save` L174-216; next `pre_llm_call` gives Hermes a note
  of what changed (L220-248). Route `boards.py:85-100`.
- **iOS**: `RichChecklistMemory.swift:16-83` (`RichChecklistContext` paths L60-73; ticks parser
  L76-82), `RichChecklistMemory` L110-309 (sends `change` one at a time L255-284); wired in
  `AppState+Boards.swift:29-52`, capability `board-checklists`.
- **Live** (`GET ?session=probe-session`):
```json
{"ticks":{}}
```
- **Android notes**: implement GET on chat resume/open and POST on checkbox toggle with optimistic
  local state + queue (iOS pattern). Checklist cards don't render yet; at minimum parse
  `checklist` cards and sync ticks once card UI exists. `HermesApi.post` accepts `JsonObject`, fine.

### 2.4 `POST /boards/taps` and `DELETE /boards/taps` — card buttons and review marks

**POST `/boards/taps`** (max body 1 MiB; `card_actions.TapStore.save`, `card_actions.py:286-372`;
route `boards.py:130-143`)

Tap button body:
```json
{
  "sessions": ["<chat-id>", "<chat-alias-id>"],
  "card": { "type": "composed", "...": "the normalized card exactly as shown" },
  "action": "send",
  "values": {"to": "mei@example.com", "subject": "Friday", "body": "Hi Mei..."}
}
```
- `sessions`: required list of the chat's ids (up to 4 used).
- `card`: required normalized card JSON; `card_actions` re-normalizes it.
- `action`: the tapped button's `id` (must match a button with `action:"tap"` in `card.actions` or
  in a composed section's items).
- `values`: optional map field-id → user-entered value; server keeps only the card's own `field`
  elements, coerces bool/number, validates choice/date/number against field rules, text ≤2000 chars.
- Response: `{"ok": true, "id": "<32 hex tap id>"}`.
- Errors 400 e.g. `"action names none of the card's tap buttons"`, `"sessions needs the chat's id"`,
  `"card is the card the user tapped, as the chat holds it"`.

Review tap body (`action` must be `"review"`):
```json
{
  "sessions": ["<chat-id>"],
  "card": { "type": "review", "review": { "id": "rv-0123456789abcdef", "round": 2, "...": "..." } },
  "action": "review",
  "review": {
    "round": 2,
    "label": "Sent review",
    "marks": [
      {"decision": "layout", "mark": "approve", "option": "A"},
      {"decision": "color", "mark": "change", "option": "B", "note": "Use amber"},
      {"decision": "font", "mark": "skip"}
    ],
    "note": "Ship Friday"
  }
}
```
- `action` must be `"review"` for a review card.
- `review.round` must match the card's current round (and the latest round on host); marks are
  checked against the round's decisions (`review_store.MARKS = approve|change|skip`; `approve`
  requires `option`; `option` must be one of that decision's options; one mark per decision;
  notes ≤2000 chars). `label` overrides message prefix (defaults `"Picked"` for one decision,
  `"Sent review"` otherwise).
- Response `{"ok": true, "id": "<tap id>"}`.

**How taps go back to Hermes (`card_actions.py`)**:
1. Conduit POSTs the tap, then immediately sends the user's chat message about it:
   `"<label>"` or `"<label> · <title>"` for ordinary tap buttons
   (`RichCardActionContext.message`, `RichComposedCard.swift:253-259`); for a review quick pick:
   `"<label> <option_id> · <option_label>"` (`RichReviewTap.message` L234-241).
2. The plugin's `pre_llm_call` hook calls `TapStore.note(session_id, message)` (`card_actions.py:390-427`).
   It matches the first unheard tap in that chat whose label the message starts with (preferring a
   card title match / longest label / newest), marks it heard, and injects a `[Conduit: the user
   tapped "..."]` note containing the card's Markdown and field values. Unheard taps expire after
   15 minutes (`KEEP_S`, max 100 taps).
3. For a review, the note is `[Conduit: the user sent their marks on round N ...]`; if the review
   has `for: W…` the plugin forwards the marks to that workstream (`work_tool.forward_review`)
   and tells Hermes not to resend.
4. If Conduit posts a tap but then cannot send the message (chat switched, composer got text or a
   staged attachment, app offline), it calls `DELETE /boards/taps?id=<tap id>` (capability
   `card-tap-drop`) so a later unrelated message starting with the label can't consume it. The
   delete also gives back any review marks saved by that tap (`_locked` L262-267).

**DELETE `/boards/taps`**
- **Query**: `id` required (tap id, ≤64 chars); `profile` optional.
- **Response**: `{"ok": true, "dropped": bool}` (`dropped` false if unknown or already heard).
- **Route**: `boards.py:156-170`. **iOS**: `RichComposedCard.swift:241-245` `dropPath`,
  `AppState+Boards.swift:79-104` (tap + conditional drop), `RichCardTapMemory` L360-408.
- **Live**: not probed (POST/DELETE are state-changing; contract only allows safe GETs).

### 2.5 `GET /boards/rooms` — group-room boards

- **Query**: `room_id` required; `profile` optional (the route is profile-scoped for plugin
  availability, but boards live in the shared root home). Missing `room_id` → 400
  `{"detail":"room_id names the room"}`.
- **Response**:
```json
{"boards": [
  {
    "profile": "default",
    "at": 1797492500.0,
    "board": {"cards": [ /* normalized cards */ ], "layout": "tabs", "next": ["..."], "markdown": "..."}
  }
]}
```
  Oldest first. `board` is the room's saved board (cards/layout/next/markdown as in the
  `conduit_show` answer, minus `ok`). Kept per room max 100, total 1000, 30 days
  (`room_boards.py:142-170`; route `boards.py:191-205`).
- **iOS**: `RoomBoards.swift:13-66` (path L19, `readPath` L26, parser L35-48, placement L53-66),
  capability `room-boards`; refresh in `AppState+RoomBoards.swift:34-57`.
- **Live** (`room_id=probe-room`):
```json
{"boards":[]}
```
- **Android notes**: only needed when group-room UI exists; render read-only (room checklists keep
  no ticks; no follow-ups).

### 2.6 `GET /boards/desktop` and `POST /boards/desktop/seen` — line boards

- **GET `/boards/desktop`**: query `id` required `cb-[0-9a-f]{12}`, optional `profile`.
  Response `{"board": {cards, layout?, next?, markdown?}}` (no `ok`). Invalid id → 400
  `{"detail":"id names a board: cb- and 12 hex digits"}`; missing → 404
  `{"detail":"That board is gone"}`. Store `room_boards.DesktopBoards` in root home
  `conduit-desktop/boards.json`, max 500, 30 days (`room_boards.py:173-224`; route
  `boards.py:243-257`). **iOS**: `LineBoards.swift:21-39, 182-189`; reader in
  `AppState+LineBoards.swift:24-93`, capability `desktop-boards`. Live:
```json
HTTP 404
{"detail":"That board is gone"}
```
- **POST `/boards/desktop/seen`**: body optional object `{"gone": true}` (marks Desktop half
  loaded, or turned off when `gone` is true); max 1 KB. Response `{"ok": true}`. Desktop-only
  heartbeat (`boards.py:260-275`); Android need not call it.
- **Android notes**: implement desktop fallback only for boards whose `::conduit-board` line has no
  matching `conduit_show` row.

---

## 3. Artifacts — routes and media fetching

### 3.1 `GET /artifacts`

- **Query**: `profile` optional; `before` optional integer message-id cursor; `session_id`
  repeated (up to 16 ids ≤200 chars; empty = every chat in profile); `kind` optional one of
  `images | videos | audios | pages | files | links` (groups: images=image+video, videos=video,
  audios=audio, pages=page, files=audio+document+file, links=link); `q` search string (split words
  all match name/session_title/path/url, ≤200 chars); `limit` 1..200 (default 60); `missing=show`
  or `hide` (hide drops files whose `exists` is false; default show).
- **Response**:
```json
{
  "ok": true,
  "items": [
    {
      "kind": "image|video|audio|page|document|file|link",
      "source": "delivered|preview|written|attached|link",
      "session_id": "…",
      "session_title": "…",
      "message_id": 40912,
      "timestamp": 1797492493.8151608,
      "path": "/abs/path/file",          // file items (all but link)
      "name": "file.ext",
      "exists": true,                    // file items when this host can stat
      "size": 1492                       // when exists
      // links: "url": "https://…", "host": "example.com", "name": label/host
    }
  ],
  "next_before": 40783                   // null when history exhausted
}
```
  `source` meanings: `delivered` = `MEDIA:` tag or cron report attachment; `preview` =
  `::preview{file="…"}`; `written` = tool-written media/document/page (`write_file`,
  `image_generate`, `text_to_speech`, etc.); `attached` = user `@file:`; `link` = URL in a reply
  or `image_generate` URL image. Newest first, one path/url per page. Errors: 400 bad `kind`/`missing`;
  429 rate; 503 store busy/busy reader; 504 timeout.
- **Plugin**: `dashboard/api/workspace.py:163-244`, index `artifacts_index.py:533-685` (`list_artifacts`),
  kind maps at L60-81, item builder L345-393. Reads `state.db` read-only; excludes hidden sessions
  and bots' workstreams (except Bot Chat lineage).
- **iOS**: `Artifacts.swift:7-111` (`ArtifactItem`), `ArtifactsClient` L352-479 (`requestPath`
  L434-450, `parse` L452-460), capability `artifacts` (+ `artifact-video-audio` L356).
- **Live** (`?limit=2`):
```json
{"ok":true,"items":[{"kind":"document","source":"written","session_id":"local-cfdfc571d087dca3e58b09b0caf924299408dd1b0924ab129800c16c1fd0a1ef","session_title":"Port Conduit iOS app to Android","message_id":40912,"timestamp":1797492493.8151608,"path":"/home/snotacus/src/speech-to-speech/docker-compose.local.yml","name":"docker-compose.local.yml","exists":true,"size":1492},{"kind":"document","source":"written","session_id":"20261217_010954_a9af7f","session_title":"Subagent: Produce a precise Android implementation…","message_id":40783,"timestamp":1797487905.2807884,"path":"/home/snotacus/projects/hermes-android-conduit/docs/CONTRACT_CHAT_EXTRAS.md","name":"CONTRACT_CHAT_EXTRAS.md","exists":true,"size":40277}],"next_before":40783}
```
- **Android notes**: implement `GET /artifacts` with `before` paging; `HermesApi.get` returns
  `JsonObject` fine. For lists >60 keep cursor; dedupe by `path ?: url` client-side.

### 3.2 `GET` / `POST` / `DELETE /artifacts/pins` — saved artifacts

- **GET `/artifacts/pins`**: optional `profile`. Response:
```json
{"ok": true, "pins": [
  {
    "kind": "image", "source": "written", "name": "shot.png",
    "session_id": "…", "session_title": "…", "message_id": 123, "timestamp": 1797492500.0,
    "path": "/abs/shot.png",            // or link: url + host
    "note": "client-approved",          // optional, ≤200 chars, one line
    "pinned_at": 1797492600.0,
    "exists": true, "size": 20480,      // when original on this host
    "kept_path": "…/conduit-saved-artifacts/<hash>-<hex>/shot.png",
    "kept_size": 20480
    // or "not_kept": "sensitive|missing|not_a_file|too_large|no_room|changing|unreadable|remote|outside"
  }
]}
```
  Sorted newest `pinned_at` first. Max 500 pins. Files are copied on save (≤200 MB each, 2 GB total
  across copies) unless secret/too large/remote; links keep only the row.
- **POST `/artifacts/pins`** (max 32 KB): body `{"item": <artifact row from GET /artifacts>, "note": "…"}`
  (note optional ≤200 chars; normalized single-line). Existing path/url only updates note.
  Response `{"ok": true, "pin": <described pin row>}`. 400 invalid; 409 `too_many`.
- **DELETE `/artifacts/pins?id=<path or url>`** (URL-encoded): query `id` required; response
  `{"ok": true, "removed": bool}`; removes the copied folder.
- **Plugin**: `dashboard/api/workspace.py:472-488`; store `artifact_pins.py:128-307` (PinStore),
  persistence `conduit-artifact-pins.json` + `conduit-saved-artifacts/`.
- **iOS**: `ArtifactPins.swift:9-73` (`list` L26, `save` L45, `remove` L56, `row` L76),
  capability `artifact-pins`; `ArtifactItem(savedRow:)` L167-173.
- **Live** (`GET`):
```json
{"ok":true,"pins":[]}
```
- **Android notes**: `HermesApi` lacks DELETE; add `delete(path)`. POST body uses `item` row as
  returned by `/artifacts` (don't invent fields); path must be absolute and link URL http/https.

### 3.3 Fetching artifact files and media

Artifacts themselves are metadata; bytes come through Hermes' own file/media routes (not plugin
routes):

- **Text read**: `GET /api/fs/read-text?path=<urlencoded>&profile=…` → JSON
  `{path, binary, byteSize, language, mimeType, text, truncated}`.
  iOS `AppState+Workspace.swift:359-384` (`readWorkspaceText`).
- **Data URL** (images, PDFs, audio/video ≤16 MB, HTML preview files, gateway local card images):
  `GET /api/fs/read-data-url?path=<urlencoded>&profile=…` → JSON `{"dataUrl":"data:<mime>;base64,…"}`
  (or `data_url`). iOS `AppState+ChatSupport.swift:128-143` (`gatewayMediaRead` L134-143);
  Android uses this at `ConduitViewModel.kt:965, 981`.
- **Gateway-local card media**: `GET /api/media?path=<urlencoded>` first, falling back to
  `/api/fs/read-data-url` for non-default profiles (`AppState+ChatSupport.swift:145-167`).
- **Large/streaming download** (>16 MB videos/audio/docs): `GET /api/fs/download?path=<urlencoded>&profile=…`
  with session auth; streams bytes to disk (iOS max 512 MB; supports range requests for playback,
  `AppState+ChatSupport.swift:183-225`, `DashboardFileDownload.swift:31-60`).
- **Write/save (text editor)**: `POST /api/fs/write-text` `{path, content}` (Android
  `ConduitViewModel.kt:941-952`).
- **List fallback**: `GET /api/fs/list?path=…` and `GET /api/fs/default-cwd`.
- **Android notes**: `loadImage` and `openPreview` already use `/api/fs/read-data-url` and decode
  base64 (`decodeDataUrl` L993-1003). Add `GET /api/media` fallback for local card media; add
  `/api/fs/download` streaming for >16 MB artifacts; don't hold huge files in memory.

---

## 4. Live Pages (`/pages`) — routes and payload

Capability `pages`. Live Page viewer/doc: iOS `Pages.swift:1-10`; UI `V2PagesViews.swift`.
Routes: `dashboard/api/pages.py`; store `page_store.py`.

Page IDs: `^[a-z0-9-]{3,64}$`. Data keys: `^(?!\.\.?$)[A-Za-z0-9._-]{1,128}$`.
Limits: HTML ≤2 MB/version, ≤50 versions/page, ≤500 pages/profile, data ≤256 KB/page,
total storage 512 MB/profile. Errors map: `not_found`→404, `too_large`/`too_many`/`full`→413,
`bad_key`/`invalid`→400, OSError→503. All responses except `/html` include `"ok": true`.

### 4.1 `GET /pages`
- **Query**: `profile` optional.
- **Response**: `{"ok":true,"pages":[{id,title,description|null,created_at,updated_at,current,version_count}]}`
  sorted updated desc. No `versions` in summaries (`page_store.summary` L334-338).
- **iOS**: `PagesClient.list` `Pages.swift:89-93`; `PageSummary` L11-33; `PagesListModel` L225-370.
- **Live**:
```json
{"ok":true,"pages":[]}
```

### 4.2 `GET /pages/{page_id}`
- **Response**: `{"ok":true,"page":{id,title,description,created_at,updated_at,current,
  versions:[{n,created_at,size,session_id|null,note|null}]}}` (versions ascending `n` from store).
- **iOS**: `PagesClient.meta` L96-102; `PageMeta`/`PageVersion` L35-64.

### 4.3 `GET /pages/{page_id}/html`
- **Query**: optional `v=<version>`; `profile` optional.
- **Response**: **raw** `text/html; charset=utf-8` body (not JSON), headers:
  - `Cache-Control: no-store`
  - `Content-Security-Policy: sandbox allow-scripts allow-forms allow-popups allow-modals allow-downloads`
  - `X-Content-Type-Options: nosniff`
  - `X-Conduit-Page-Version: <n>`
  Invalid `v` → 400 `{"detail":"v is a version number"}`; missing page/version → 404.
- **iOS**: `PagesClient.html` L106-113 — its page bridge wraps raw `text/html` into a dictionary
  under `value` (or plugin JSON `html`); Android needs a raw-string HTTP helper (not `HermesApi.get`
  which parses JSON).
- **Marker in replies**: `::page{id="<id>"}` or `::page{id="<id>" v="<n>"}`
  (`page_store.directive` L92-94; iOS `TranscriptDirectives.swift:350-383`, parsed at L79-82;
  drawn by `HTMLPreviewBlock` `hosted` path L371-400, L417-440). Bare attributes (`id=abc v=2`)
  are also accepted.
- **Android notes**: `::preview` handling is currently regex-only in `ConduitApp.kt:702-746`; add
  `::page` parsing to strip/route it and load via `/pages/{id}/html`. Current PreviewDialog loads
  `loadDataWithBaseURL(null, html, …)` without sandbox; for untrusted page HTML use
  `WebViewAssetLoader`/origin isolation and disable file access; CSP sandbox is only applied by the
  direct browser route.

### 4.4 `DELETE /pages/{page_id}`
- **Response**: `{"ok":true,"deleted":"<page_id>"}`.
- **iOS**: `PagesClient.delete` L116-119; list model optimistic delete L326-351.

### 4.5 `GET /pages/{page_id}/data`
- **Response**: `{"ok":true,"data":{ "<key>": <any JSON> }}`.
- **iOS**: `PagesClient.data` L123-127.

### 4.6 `PUT /pages/{page_id}/data/{key}`
- **Body** (max 257 KB): `{"value": <any JSON>}`. Missing `value` → 400
  `{"detail":"Expected a JSON object with the key's value: {\"value\": …}"}`.
- **Response**: `{"ok":true,"key":"<key>","value":<any JSON>}`.
- **iOS**: `PagesClient.setData` L131-135. Used by `window.hermes.storage.set` via
  `PageStorageBridge.swift:21-151` (postMessage handler `conduitPageStorage`, per-page storage
  read once, writes host-first; older version pages are read-only; `send` returns `undelivered`).
- **Android notes**: requires `HermesApi.put(path, JsonObject)`; WebView needs a
  `@JavascriptInterface` bridge or `WebViewCompat.addWebMessageListener` implementing
  get/set/remove/keys.

### 4.7 `DELETE /pages/{page_id}/data/{key}`
- **Response**: `{"ok":true,"key":"<key>","removed": bool}`.
- **iOS**: `PagesClient.removeData` L138-142.

---

## 5. Workspace — files, resolve, git, copy, preview, terminals

Capability `workspace-files` plus `workspace-copy`, `workspace-git`, `terminals`,
`workspace-preview`. Every path is confined to the `root` given (path traversal/symlinks refused),
hidden dirs (`.git`, `.hg`, `.svn`, `.cache`, `.next`, `.turbo`, `.venv`, `__pycache__`, `build`,
`dist`, `node_modules`, `target`, `venv`) and sensitive files (`.env`, keys, credential stores) are
omitted. Limits: list 2000 entries; search 200 results, 5 matches/file, 20k files, 8 s deadline,
2 MB/file, 200 chars query; save 8 MB; upload 25 MB (route body limit 36 MB); recent 40. Cached
reads: list/recent/search. Errors from `WorkspaceError` carry status 400/403/404/409/413/500/503/504.

### 5.1 `GET /workspace/list`
- **Query**: `root` required, `path` optional (default root), `profile` optional.
- **Response**:
```json
{"ok": true, "path": "/abs/folder", "root": "/abs/root",
 "entries": [
   {"name": "docs", "path": "/abs/folder/docs", "isDirectory": true, "size": null, "mtime": 1797450490.68},
   {"name": "a.md", "path": "/abs/folder/a.md", "isDirectory": false, "size": 120, "mtime": 1797450491.1}
 ],
 "truncated": false}
```
  Entries sorted folders first then name. `size` null for folders. `mtime` Unix seconds float.
  Plugin `workspace_files.py:258-284`; route `workspace.py:820-824`.
- **iOS**: `WorkspaceFiles.swift:51-70` (`list`, `listing`), `WorkspaceEntry` decode L305-316;
  model/UI `WorkspaceExplorer.swift:11-163`, `Models.swift:1064-1074`.
- **Live** (`root=/home/snotacus/.hermes/cache/scratch`):
```json
{"ok":true,"path":"/home/snotacus/.hermes/cache/scratch","root":"/home/snotacus/.hermes/cache/scratch","entries":[{"name":"069e166b9db4590e8a0bb83b1085e81e","path":"/home/snotacus/.hermes/cache/scratch/069e166b9db4590e8a0bb83b1085e81e","isDirectory":true,"size":null,"mtime":1797450490.6895986}],"truncated":false}
```
- **Android notes**: existing Files UI uses `/api/fs/list` and has no sizes/mtime; add plugin list
  when `workspace-files` reported. `Items` can map to existing `FsEntry` after adding size/mtime.

### 5.2 `GET /workspace/search`
- **Query**: `root` required, `q` (≤200 chars; empty returns empty lists), `contents=true|false`
  (default true; false searches names only), `profile` optional.
- **Response**:
```json
{"ok":true,"root":"/abs/root",
 "names":[{"name":"a.md","path":"/abs/root/a.md","isDirectory":false,"size":40277,"mtime":1797487905.4}],
 "matches":[{"path":"/abs/root/a.md","name":"a.md","mtime":1797487905.4,
   "lines":[{"line":12,"text":"…snippet…","matchStart":4,"matchLength":7}]}],
 "truncated":false}
```
  `lines` max 5 per file, snippet up to ~160 chars, offsets in characters/bytes? (`matchStart`/
  `matchLength` computed on decoded line in `workspace_files.py:141-150`). Plugin L316-349; route
  `workspace.py:827-831`. iOS `WorkspaceFiles.swift:73-83`, `WorkspaceSearchMatch` L269-296.
- **Live** (`root=.../docs&q=CONTRACT&contents=false`):
```json
{"ok":true,"root":"/home/snotacus/projects/hermes-android-conduit/docs","names":[{"name":"CONTRACT_CHAT_EXTRAS.md","path":"/home/snotacus/projects/hermes-android-conduit/docs/CONTRACT_CHAT_EXTRAS.md","isDirectory":false,"size":40277,"mtime":1797487905.4199336}],"matches":[],"truncated":false}
```
- **Android notes**: 45 s client timeout in iOS (`AppState+Workspace.swift:110`); route gives up
  after 30 s (`workspace.py:688`) and returns 504.

### 5.3 `GET /workspace/recent`
- **Query**: `root` required, `profile` optional.
- **Response**: `{"ok":true,"root":"…","entries":[{name,path,isDirectory:false,size,mtime}], "truncated":bool}`
  newest mtime first, max 40. Plugin `workspace_files.py:351-366`; route `workspace.py:834-837`.
  iOS `WorkspaceFiles.swift:87-101`.
- **Live**:
```json
{"ok":true,"root":"/home/snotacus/.hermes/cache/scratch","entries":[{"name":"hermes-snap-615a256bb808.sh","path":"/home/snotacus/.hermes/cache/scratch/hermes-snap-615a256bb808.sh","isDirectory":false,"size":7731,"mtime":1797492674.7095087}],"truncated":false}
```

### 5.4 `GET /workspace/resolve`
- **Query**: `path` required (bare name, relative path, or absolute path), `session_id` repeated
  (up to 16), `profile` optional.
- **Response**: `{"ok":true,"path": "/abs/file" | null, "via": "absolute"|"folder"|"chat", "isDirectory": bool}`
  (`via`/`isDirectory` present only when found; `isDirectory` may be absent on older plugin).
  Resolution order (`artifacts_index.resolve_name` L839-936, route `workspace.py:628-673`):
  absolute path checked directly; else chat's working folder → chat's git repo top → terminal.cwd
  (when no folder recorded) → newest absolute path ending in the name found in the chat's own
  tool calls/results/replies. Sensitive/outside files treated as nonexistent; `null` = no such file.
  Timeout 25 s → 504; busy → 503.
- **iOS**: `WorkspaceFiles.swift:168-189` (`resolve`), called by `AppState+Workspace.swift:240-290`
  (`revealWorkspaceFile` L236, capability checks L254-256, folder suffix handling L181-188).
- **Live** (`path=CONTRACT_CHAT_EXTRAS.md&session_id=20261217_010954_a9af7f`):
```json
{"ok":true,"path":"/home/snotacus/projects/hermes-android-conduit/docs/CONTRACT_CHAT_EXTRAS.md","via":"chat","isDirectory":false}
```
- **Android notes**: parse reply file paths into clickable links (iOS rules
  `WorkspacePathLinks` L349-489) and call resolve before opening Files; null shows "isn't on the
  server" notice. No Android path-link handling today.

### 5.5 `POST /workspace/{action}` — file changes

Actions exactly: `mkdir`, `new-file`, `save`, `move`, `duplicate`, `delete`, `upload`; unknown
→ 404 `{"detail":"Not found"}`. All require `root` (non-empty string) and `profile` optional query.
Body examples (from `dashboard/api/workspace.py:857-910`; store `workspace_files.py`):

| Action | Body fields | Result |
|---|---|---|
| `mkdir` | `root, path` (parent folder), `name` | `{"ok":true,"entry":{…}}` |
| `new-file` | `root, path`, `name`, `content?` (default "") | `{"ok":true,"entry":{…}}` |
| `save` | `root, path` (file), `content` (string, ≤8 MB), `expected_mtime?` number (seconds) | `{"ok":true,"entry":{…}}`; 409 if file changed since `expected_mtime` |
| `move` | `root, path`, `to` (folder), `name`, `overwrite?` bool | `{"ok":true,"entry":{…}}` (rename = move in same folder) |
| `duplicate` | `root, path`, `to?` folder | `{"ok":true,"entry":{…}}`; without `to`, copy beside it; with `to`, paste there keeping name when free (`workspace-copy`). Candidate names `a copy`, `a copy 2`… |
| `delete` | `root, path` | `{"ok":true,"path":"/abs/deleted"}` |
| `upload` | `root, path` (folder), `name`, `data` (base64 string, empty allowed), `overwrite?` bool | `{"ok":true,"entry":{…}}`; base64 invalid → 400 `data must be base64`; >25 MB → 413 from store |

- Entry shape: `{name, path, isDirectory:false, size, mtime}`.
- Timeouts: 30 s route; a timeout during a change returns 504 with
  `"That's taking too long and may still finish; check the folder before trying again"` — client
  must re-list rather than retry blindly.
- **iOS**: `WorkspaceFiles.swift:106-162` (all actions), `WorkspaceExplorer.swift:700-790`
  (`change`), large bodies encoded off main thread (`changeEncoded`; upload off-page).
- **Live**: not probed (state-changing).
- **Android notes**: add plugin action helpers; `HermesApi.post` handles JSON `JsonObject`, but
  uploads can be > few MB — add encoded-body `POST` (and timeout scaling) like iOS
  `AppState+Workspace.swift:111-121`; add `expected_mtime` from the listed entry so saves don't
  clobber concurrent edits.

### 5.6 `/workspace/git/*` — source control (desktop Changes view)

Plugin `workspace_git.py`; routes `dashboard/api/source_control.py`. **iOS has no Git client or
UI** (grep finds only docs mention; the workbench Changes view lives in the desktop app). Android
implementation is optional for phone parity; capability `workspace-git` is reported by the live
host (v0.290.2: present). All routes require `root` (Git repo folder); disabled/refused on hosted
Hermes (403), timeouts 100 s route (`git call` L88-129); body max 64 KB.

- **`GET /workspace/git/status?root=`** → `{"ok":true,"repo":false,"root":"…","machine":"local"}`
  when not a repo; otherwise:
```json
{"ok":true,"repo":true,"root":"/…","top":"/…","machine":"local",
 "branch":{"head":"main","oid":"fc3e…","upstream":"origin/main","ahead":2,"behind":0,"detached":false},
 "files":[{"path":"file","from":null,"staged":"modified|null","unstaged":"untracked|modified|…|conflict|null",
           "secret":false,"added":1,"removed":0,"stagedAdded":null,"stagedRemoved":null}],
 "truncated":false}
```
  `staged`/`unstaged` values use `STATUS_NAMES`: modified/added/deleted/renamed/copied/conflict/untracked.
  Files with `secret:true` never get a diff. `status()` L284-374.
- **`GET /workspace/git/diff?root=&path=&staged=false`** → `{"ok":true,"path":"rel","top":"…",
  "staged":false,"diff":"<unified diff text>","binary":bool,"truncated":bool}` (`diff()` L376-409;
  max 512 KB; untracked files shown as added against /dev/null).
- **`GET /workspace/git/log?root=&limit=50&path=`** → `{"ok":true,"repo":true,"top":"…",
  "commits":[{"hash","short","author","time":int,"subject","refs":["HEAD -> main"],"files":int|null,
  "added":int|null,"removed":int|null}]}` (`log()` L411-442; limit 1..200).
- **`GET /workspace/git/branches?root=`** → `{"ok":true,"top":"…",
  "local":[{"name","upstream","current","time"}],"remote":[…]}` (`branches()` L444-463;
  `/HEAD` refs skipped; max 300).
- **`POST /workspace/git/{action}`** actions `init, stage, unstage, discard, commit, switch, pull,
  push, fetch`; body `{root, ...}`:
  - `stage`: `{paths?: [string], all?: true}`; `unstage`: `{paths?: [...], all?: true}`;
    `discard`: `{paths: [...]}` (requires paths);
  - `commit`: `{message (required ≤10000), all?: true}` → response includes `commit` short hash
    (or null) plus `status`;
  - `switch`: `{branch (required), create?: true}`;
  - `init`, `pull` (ff-only), `push` (sets upstream if none), `fetch` (prune): no extra fields.
  - Every action except commit returns `{"ok":true,"status":<status object>}`; commit returns
    `{"ok":true,"commit":"<short>|null","status":{...}}`. (`change()` L467-490.)
- **Live** (`root=/home/snotacus/projects/hermes-android-conduit`):
  - status:
```json
{"ok":true,"repo":true,"root":"/home/snotacus/projects/hermes-android-conduit","top":"/home/snotacus/projects/hermes-android-conduit","machine":"local","branch":{"head":"main","oid":"fc3e6622ee9edd7610b82a74ff9e12c89dcd479b","upstream":"origin/main","ahead":2,"behind":0,"detached":false},"files":[],"truncated":false}
```
  - log (`limit=2`):
```json
{"ok":true,"repo":true,"top":"/home/snotacus/projects/hermes-android-conduit","commits":[{"hash":"fc3e6622ee9edd7610b82a74ff9e12c89dcd479b","short":"fc3e662","author":"James Padgett","time":1797492509,"subject":"docs: conduit_push chat-extras contract (done, mute, live steps, usage, predict, side-question, ...)","refs":["HEAD -> main"],"files":1,"added":699,"removed":0}]}
```
  - branches:
```json
{"ok":true,"top":"/home/snotacus/projects/hermes-android-conduit","local":[{"name":"main","upstream":"origin/main","current":true,"time":1797492509}],"remote":[{"name":"origin/main","upstream":null,"current":false,"time":1797487725}]}
```
  - diff clean file:
```json
{"ok":true,"path":"AGENT.md","top":"/home/snotacus/projects/hermes-android-conduit","staged":false,"diff":"","binary":false,"truncated":false}
```
  - non-repo status: `{"ok":true,"repo":false,"root":"/home/snotacus/.hermes/cache/scratch","machine":"local"}`.
- **Android notes**: no UI/client today. If added, read-only status/diff/log/branches are safe GETs;
  POST actions need long timeout (network 90 s), and 409/401 detail messages are user-facing.

### 5.7 Host dev-server preview — `ANY /workspace/preview/{port}/{path}?{query}`

Plugin `dashboard/api/workspace_preview.py`; capability `workspace-preview`. Disabled unless
terminals are enabled (`GET /terminals/settings` / `terminals.py:75-85`), refused on hosted Hermes
or for the dashboard's own port. Routes to this host's loopback (`127.0.0.1` then `::1`) only.

- **Request**: any method in `GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS`; path after
  `/workspace/preview/{port}` is forwarded verbatim plus query string. Optional request header
  `X-Conduit-Page-Headers: JSON [[name, value], ...]` for the page's own headers; hop headers
  dropped; body max 16 MB.
- **Response**: always HTTP 200 for any dev-server answer with:
  - `X-Conduit-Page-Status: <dev server status>`
  - `X-Conduit-Page-Headers: JSON [[name, value], ...]`
  - body = dev server body, streamed; `Content-Type` is `application/octet-stream` on the wrapper
    (client reads real type from `X-Conduit-Page-Headers`).
  Plugin's own refusals are JSON `{"detail": "..."}`: 400 bad port; 403 pages off / hosted / own
  port; 431 headers too long; 502 unreachable/bad answer; 504 timeout; 503 too many waiting; 413
  body too large. Rate limit 6000/min; up to 6 concurrent; connect 5 s, server timeout 120 s.
  (`workspace_preview.py:51-306`.)
- **iOS**: **none** (desktop workbench Browser tab feature; no `/workspace/preview` code in iOS).
- **Android notes**: not needed for phone parity; would need a `WebViewClient` request interceptor
  mapping a pseudo-origin to this route with `X-Conduit-Page-Headers` and custom headers.

### 5.8 Terminals — shells on the Hermes host

Plugin `dashboard/api/terminals.py`, host `terminal_host.py`. Capability `terminals`. POSIX hosts
only (501 on Windows); refused when terminals are turned off (403), on hosted Hermes (403), or on
SSH profiles (501). Limits: 8 terminals/profile, 32 total, 256 KB scrollback, 7 days unwatched
reap, title ≤80 chars, cols 2..500, rows 2..200. Objects:
`TerminalRow = {id, root, title, created (float), exited (bool), exitCode (int|null), watched (bool),
start (int), end (int), cols (int), rows (int)}` (`terminal_host.py:284-290`).

- **`GET /terminals?root=`** (root optional filter; `profile` optional) →
  `{"ok":true,"available":bool,"reason":str|null,"enabled":bool,"terminals":[TerminalRow]}`.
  If unavailable, returns `available:false, reason:<why>, enabled:<switch>, terminals:[]`.
  Route `terminals.py:156-171`. **iOS**: `CodeTerminal.swift:20-32` (`listPath` sends
  `?conduit_profile=<profile>&root=<encoded>`), `DashboardCodeHost.list` `DashboardCodeHost.swift:47-55`.
- **`POST /terminals`** body `{root (required), title?, cols?, rows?}` (max 16 KB) →
  `{"ok":true,"terminal":TerminalRow}`. Route L174-189; iOS `DashboardCodeHost.create` L57-62.
- **`POST /terminals/rename`** body `{id, title}` → `{"ok":true,"terminal":TerminalRow}` (L192-202).
- **`DELETE /terminals?id=`** → `{"ok":true}` (L205-216).
- **`GET /terminals/settings`** → `{"ok":true,"enabled":bool,"supported":bool}` (L219-223).
- **`POST /terminals/settings`** body `{"enabled": bool}` → `{"ok":true,"enabled":bool}`; turning
  off closes every shell; owner-only (native ticket 403) (L226-245).
- **`WS /terminals/socket?id=&since=&ticket=&conduit_profile=<profile>`** (or `?profile=`):
  one-time dashboard WS ticket required (mint with `POST /api/auth/ws-ticket`); unauthorized close
  codes 4401 auth, 4403 refused/off, 4404 closed/gone, 4408 slow client, 4500 relay failed.
  Server→client frames:
  - `{"type":"hello","terminal":TerminalRow,"start":int,"end":int}`
  - `{"type":"output","b64":"<base64 PTY bytes>","end":int}`
  - `{"type":"exit","code":int|null,"end":int}`
  Client→server frames:
  - `{"type":"input","data":"<utf-8 text>"}` (max 128 KB frame; server caps input 64 KB)
  - `{"type":"resize","cols":int,"rows":int}`
  Reconnect with `since=<last end>` to replay missed bytes; if `start > your end`, host dropped
  old scrollback and client should clear (iOS sends ESC c, `CodeTerminal.swift:65-92`).
  Route `terminals.py:248-356`; iOS `CodeTerminal.swift:5-122`, `DashboardCodeHost.open` L64-80,
  `DashboardCodeSocket` L83-105.
- **iOS**: client in `CodeTerminal.swift` + `DashboardCodeHost.swift`; capability checked at
  `DashboardCodeHost.swift:28`.
- **Live**:
```json
GET /terminals
{"ok":true,"available":true,"reason":null,"enabled":true,"terminals":[]}

GET /terminals/settings
{"ok":true,"enabled":true,"supported":true}
```
- **Android notes**: existing `runShell` terminal in `ConduitViewModel.kt:1074-1125` is an RPC
  command log, unrelated to host PTYs. A terminal drawer needs OkHttp WebSocket + JSON frames and
  a terminal emulator view; `HermesApi.mintTicket` already exists. DELETE needs `HermesApi.delete`.

### 5.9 Related: `GET /review-changes` (review card extras)

iOS `ReviewChanges.swift:46-156` also reads self-improvement review changes for a chat:
`GET /review-changes?session_id=<repeat>&profile=` → `{"ok":true,"reviews":[{id, at, summary,
changes:[{id, area: memory|user|skill, action: added|changed|removed, name?, file?, text?,
before?, path?, folder?}]}]}` (`review_changes.py`; live with unknown session: `{"ok":true,"reviews":[]}`).
Not in the prompt's core list but linked from review/summary cards. Capability `review-changes`.

---

## 6. Android implementation checklist (read-only map of gaps)

- **`Models.kt`**: add tool fields to `ChatMessage` or a separate `ToolRow` (`id,name,input,output,
  status`). Parse `tool.start`/`tool.complete` in `parseStreamEvent` (currently only `text`/
  `content`/`reasoning`). Parse stored `tool_calls` + `role:"tool"` result rows; keep
  `conduit_show` args when output is absent (iOS `HermesClient.swift:7079-7155`).
- **`ConduitViewModel.onEvent`**: handle `tool.start`, `tool.complete`; upsert by tool id; expose a
  board model per `conduit_show` row; ignore board lines in display text.
- **`net/HermesApi.kt`**: add `put`, `delete`, raw-string `getText` (for `/pages/{id}/html`),
  encoded-body `postBytes`, and per-call timeout/read timeout overrides (`newBuilder()` or
  `call.timeout()`). Keep the one logged-in instance — cookie is in memory. Add
  `X-Conduit-Client: android` (already) on all calls.
- **`ui/Markdown.kt`**: add a directive scanner before Markdown rendering (grammar from
  `TranscriptDirectives.swift:42-109`): directives only at line start after optional whitespace;
  `key="value"`/`key='value'`; skip inside fenced code, blockquotes and GFM tables; recognize
  `conduit-board` (hidden/placement), `preview` (`file`), `page` (`id`, optional `v`); other
  `::name{attrs}` are desktop cards (render as a note or hide).
- **`ui/ConduitApp.kt`**: replace the `::preview` regex (L702-746) with the scanner; keep `openPreview`
  for files but add Live Page loading via `GET /pages/{id}/html` and host the WebView sandbox/storage;
  add card composables (or fallback `markdown` from the board answer).
- **Cards**: either port `card_schema.py` normalizer + `card-schema.json` (recommended for
  fidelity and `card-vectors.json` tests) or consume normalized `answer.cards` and only parse.
  Render checklist ticks through `GET/POST /boards/checklists`; taps through `POST /boards/taps`
  then send the message, with `DELETE /boards/taps?id=` when the send is abandoned. Review marks
  need `GET /boards/reviews` and `action:"review"` taps. Long diffs need `GET /boards/diffs`.
- **Line boards**: parse `::conduit-board{id="cb-…"}` in replies, match to same-turn
  `conduit_show` row, fallback `GET /boards/desktop?id=` (only if `desktop-boards`).
- **Artifacts / Pages / Workspace / Terminals**: add typed REST clients; there is no existing
  screen. For file bytes reuse `/api/fs/read-data-url` (already used at `ConduitViewModel.kt:965,
  981`) and `/api/fs/download` for >16 MB; for media bytes `/api/media?path=` first.
- **Timeouts**: plugin routes have their own long limits (artifacts/resolve 25 s, workspace 30 s,
  git 100 s, preview up to ~135 s, terminals 15 s, pages 20-30 s). `HermesApi.client` has no read
  timeout; set per-call timeouts before shipping.
- **Never** infer cards from Markdown: the only canonical card payload is `conduit_show`'s answer
  `cards` (or args when answer is absent); `markdown` is only the fallback.
