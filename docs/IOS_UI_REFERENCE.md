# iOS Conduit — UI reference & design tokens

Extracted from the real iOS source at `~/src/hermes-conduit` (commit `46a0d32`, App Store
version **2.6.0**, bundle `com.milim.Conduit`, iOS 18.0 / Swift 5.9 / XcodeGen) plus the
App Store listing's real screenshots (see `docs/ui-reference/README.md`).

Primary sources: `Conduit/Theme.swift` (1000 lines), `Conduit/Services/ProfileGlowColors.swift`,
`Shared/WatchVoice/CustomAccentColor.swift`, `Conduit/Views/AuxiliaryViews.swift`
(`AppearanceSettingsDetail`, `AccentColorPicker`, `ConduitSettingsSection`),
`Conduit/Views/V2/V2Shell.swift` (`V2CapsuleTabBar`), `V2TopBar.swift`, `V2ChatsView.swift`,
`V2ConversationScreen.swift`, `V2SessionRow.swift`, `Conduit/Views/Components/ChatTypography.swift`.

> The macOS VM (`docker-osx`, macOS 10.15.7 Catalina) can **not** build this project: it has no
> Xcode/CLT at all and Catalina caps at Xcode 12.4 / iOS 14 SDK vs. the iOS 18.0 target. See
> "VM build attempt" at the bottom.

---

## 1. Colour tokens

All values are sRGB literals from `Theme.swift`. Hex is exact (`round(component × 255)`).

### Accent (amber is the default — the app's signature look)

The accent is a **user choice** in Settings → Appearance → *Accent color* (`#697`,
`AccentColorPicker`), stored under `conduit.accentChoice` (`amber` default). The light-mode
shade is deliberately darker so white text on a sent bubble stays readable ≥ 4.5:1.
`conduitAccentSoft` is the lighter companion used for secondary accents / highlights.

| Preset | Light accent | Dark accent | Light soft | Dark soft |
|---|---|---|---|---|
| **Amber** (default) | `#8C5E21` rgb(0.55, 0.37, 0.13) | `#E0AB47` rgb(0.88, 0.67, 0.28) | `#AB7D47` rgb(0.67, 0.49, 0.28) | `#FAD47A` rgb(0.98, 0.83, 0.48) |
| Blue | `#1F5CCC` rgb(0.12, 0.36, 0.80) | `#5494FA` rgb(0.33, 0.58, 0.98) | `#457AD9` rgb(0.27, 0.48, 0.85) | `#94C2FF` rgb(0.58, 0.76, 1.00) |
| Green | `#177845` rgb(0.09, 0.47, 0.27) | `#4CB878` rgb(0.30, 0.72, 0.47) | `#368F5E` rgb(0.21, 0.56, 0.37) | `#8ADBA3` rgb(0.54, 0.86, 0.64) |
| Teal | `#0A7382` rgb(0.04, 0.45, 0.51) | `#38B2BF` rgb(0.22, 0.70, 0.75) | `#298C99` rgb(0.16, 0.55, 0.60) | `#80DBE3` rgb(0.50, 0.86, 0.89) |
| Purple | `#6E47CC` rgb(0.43, 0.28, 0.80) | `#9E7AF5` rgb(0.62, 0.48, 0.96) | `#8A69D9` rgb(0.54, 0.41, 0.85) | `#C9B2FF` rgb(0.79, 0.70, 1.00) |
| Pink | `#C23070` rgb(0.76, 0.19, 0.44) | `#ED6BA3` rgb(0.93, 0.42, 0.64) | `#D4598F` rgb(0.83, 0.35, 0.56) | `#FFA6C9` rgb(1.00, 0.65, 0.79) |

- **Custom colour**: stored as `#RRGGBB` under the same key; shades are HSL-lightness stepped
  until WCAG AA 4.5:1 against `#F0F2FA` (light) / `#0B0D12` (dark) and white (bubble text).
  Soft shades = mix toward white 20 % (light) / 35 % (dark).
- **`markColor(on:)`**: black or white, whichever has higher WCAG contrast (crosses at luminance
  ≈ 0.179). On amber dark `#E0AB47` this is **black**; on amber light `#8C5E21` it is **white**.
- **Sent bubble fill**: `bubbleColor` is always the **light-mode accent** (in dark mode too —
  the dark accent is too pale under white text). Gradient stops:
  `#8C5E21` → `#704B1B` (0.8 × the accent, opaque, lower-trailing stop).
- **`ConduitAccent.softColor`** in `Theme.swift` is exposed as `conduitAccentSoft`; the
  accent soft is barely used in V2 views, the accent itself dominates.

### Status tokens (always paired with an SF Symbol + a word)

| Token | Light | Dark | Meaning |
|---|---|---|---|
| `conduitAttention` | `#995405` rgb(0.60, 0.33, 0.02) | `#F5A63D` rgb(0.96, 0.65, 0.24) | Approval waiting (amber shield) |
| `conduitSuccess` | `#218745` rgb(0.13, 0.53, 0.27) | `#61CC80` rgb(0.38, 0.80, 0.50) | Finished work (green check) |
| `conduitScheduled` | `#7052CC` rgb(0.44, 0.32, 0.80) | `#AB8FFA` rgb(0.67, 0.56, 0.98) | Scheduled runs (purple clock) |
| `conduitVoice` | `#824FD1` rgb(0.51, 0.31, 0.82) | `#BD87FA` rgb(0.74, 0.53, 0.98) | Hermes speaking in a voice call (violet) |
| `conduitAura` | `#6194FA` rgb(0.38, 0.58, 0.98) | same (fixed) | Blue aura glow, decorative |

### Text, backgrounds, materials

iOS system semantic colours — no custom hex. Light / dark:

| Token | Light | Dark |
|---|---|---|
| `conduitText` (`Color.primary`) | `#000000` (0.85–1.0 alpha label) | `#FFFFFF` |
| `conduitTextSecondary` (`Color.secondary`) | `#3C3C43` @ 60 % ≈ `#66666E` | `#EBEBF5` @ 60 % ≈ `#96969B` |
| `conduitTertiary` (hierarchical `.tertiary`, upgrades to `.secondary` under Increase Contrast) | ≈ 30 % label | ≈ 30 % label |
| `conduitBackground` (`systemBackground`) | `#FFFFFF` | `#000000` |
| `conduitSurface` (`secondarySystemBackground`) | `#F2F2F7` | `#1C1C1E` |
| Backdrop base (`ConduitBackdrop.base`) | `#F0F2FA` rgb(0.94, 0.95, 0.98) | `#0B0D12` rgb(0.045, 0.052, 0.072) |
| Card / glass (iOS 26) | `glassEffect(.regular.tint(tint))`, fallback `.ultraThinMaterial` + `white 0.14` 1 pt stroke | same |
| Control fallback (pre-iOS 26) | `conduitSurface @ 78 %` + `white 0.16` 1 pt stroke; prominent = `tint @ 92 %` | same |

Card/glass fallback corner radius is always the same as the glass branch so geometry does not
shift between OS versions (`conduitGlassSurface(cornerRadius:)` / `conduitGlassControl(cornerRadius:)`).

---

## 2. Background hierarchy (the "living canvas")

`ConduitBackdrop` (Theme.swift, lines ~525–750) is the base of every screen:

1. **Base**: `#0B0D12` dark / `#F0F2FA` light.
2. **Light mode**: a 5 % wash of the glow colour (accent, or the active profile's colour) over
   the whole page so it isn't plain white.
3. **Two drifting glows** (radial gradient discs, not real blurs; 10 fps, 26 s out-and-back):
   - warm glow = accent (or profile colour) at **0.24 light / 0.20 dark** alpha, diameter
     `min(0.92·w, h)`, blur 72 pt, drifting upper-left → upper-right.
   - blue aura = `conduitAura` at **0.10 light / 0.14 dark** alpha, diameter
     `min(0.84·w, h)`, blur 84 pt, drifting along the bottom right → left.
4. **Bottom shade**: `black` gradient `0.18` (dark) / `0` (light) from the bottom edge to centre.

Sheets and pushed detail screens hold the backdrop still; only the main chat, sidebar column and
sign-in drift. Lists scroll **under** floating edge bars (iOS 26 `safeAreaBar` + soft scroll edge).

---

## 3. Typography

SF Pro (system font, default design), Dynamic Type everywhere. Interface chrome is pinned to a
Dynamic Type cap; transcript prose follows `ChatTypography` (system size × chat scale
0.85 / 0.925 / 1.0 / 1.125 / 1.25, style Standard / Rounded / Serif / Mono — code stays mono).

Observed sizes in the V2 UI (`.system(size:, weight:)` / Dynamic Type text styles):

| Role | Size / weight |
|---|---|
| Screen title ("Bots", "Kanban", "Settings") | 22–28 pt bold / semibold (`.title2`–`.largeTitle`) |
| Top-bar capsule label ("Hermes") | 15 pt semibold |
| Tab bar icon / label | 17 pt semibold glyph; `.caption2` semibold label (~11 pt) |
| Section header over a card ("Voice", "Hermes") | `.footnote`/`.subheadline` semibold (~13–15 pt), secondary, with a small symbol |
| List row title (chat / bot) | 16–17 pt medium/regular, `Color.primary` |
| List row subtitle / preview | 13–15 pt regular, `primary @ 0.45–0.5` or `.secondary`, 1–2 lines |
| Chat transcript body | 16–17 pt regular, line spacing comfortable |
| Tool row ("Ran code") | 13–15 pt, secondary; card 16–20 pt radius |
| Captions / hints / timestamps | 11–13 pt, tertiary |
| Buttons / pills | 13–15 pt semibold, capsule |
| Settings row title | 16 pt regular/medium; subtitle 13 pt secondary |

Common weights: `.semibold` for controls/labels, `.medium` for row titles, `.regular` for body.
No custom fonts.

---

## 4. Shapes, corner radii, spacing

Radii inventory across `Conduit/Views/V2` + `Components` (`cornerRadius:` counts):
**13** (40×, list rows / small cards), **16** (20×, cards), **18** (18×, default glass control),
**20** (16×, composer, large cards), **22** (13×, capsule pills / search field / 44 pt circles),
**14**, **12**, **10**, **8**, **28** (tab bar capsule), **30**.

- Floating **tab bar**: glass capsule `cornerRadius: 28`, 4 pt inner padding, 16 pt horizontal
  screen margin, 6 pt bottom; 48 pt min height; selected tab = capsule `primary @ 8 %` fill,
  icon + label tinted `conduitAccent`; unselected `secondary`; 7 pt accent dot for unseen.
- **Main voice button**: separate **gold accent circle** (44–56 pt) to the right of the tab
  capsule, dark waveform glyph.
- **Top bar**: no large title; floats (`minHeight 52`, 16 pt horizontal, 4 top / 8 bottom) over
  the scroll edge. Left = profile avatar strip (24–30 pt circles, unread dot) + "All" chip;
  right = trailing capsule(s) of 44 pt glass icon buttons (folder, grid, filter, compose).
- **Settings**: each group = header (symbol tinted accent + small semibold title, 8 pt above)
  → quiet card with **16 pt inner padding**, 14 pt vertical content spacing, radius 16–20.
  Rows min height 44 pt with chevron; captions `.footnote` secondary.
- **Chat list rows**: leading 32–36 pt avatar circle (tinted 16 % bg + initial) or bot face;
  title + 1–2 line preview; trailing time (secondary); 13 pt top/bottom padding, 16 pt
  horizontal; 0.5 pt hairline separators inset to the text column.
- **Chat**: header centre = capsule title chip (glass, `cornerRadius 22`), back = 44 pt glass
  circle, trailing "…" glass circle with green status dot. Assistant content is **plain text on
  the backdrop** (no bubble), with a 24–28 pt avatar + "Hermes 9:07 AM" identity line; tool
  calls are glass cards (radius ~16–18) with an icon chip, title, preview and chevron; tables in
  a rounded 16 pt card. Composer = glass bar radius 20, `+` glass circle left, text field, gold
  voice circle right. User bubbles = accent gradient fill, white text, radius 20.
- **Voice call**: full-screen backdrop; top row = collapse circle (44 pt), centred "Voice call /
  Hermes · Gemini Live", mute circle right. Transcript top-left: previous line secondary, current
  line bold ~22 pt. Centre = gold waveform (vertical rounded bars, accent) with "Speaking"
  caption. Bottom = 5 circles (Mute, Silence, Interrupt, Transcript, End — End is red `#FF3B30`
  / iOS system red) with captions under them.
- **Bots**: list of 44–56 pt coloured portrait circles (initial letter; Hermes purple, others
  blue/green/orange), title + one-line latest preview + relative time; a 44 pt glass `+` circle
  trailing the "Bots" title; "Group Chats" section header + "New Group Chat" row with `+` in
  accent. (Bots Home is a portrait grid with drag-to-order / drop-to-group on larger widths.)
- **Tasks/Kanban**: segmented control (Board | Scheduled) in a glass capsule; "Kanban" title +
  subtitle "Default"; right row of 44 pt glass circles (board, sort, done, refresh, gold `+`);
  search field capsule; filter chips row with counts; horizontally scrolling lanes, each lane a
  faint rounded container with a coloured status dot + count, cards = glass rounded 16–18 with
  11–13 pt text, coloured dot, "…" and a 6-char id / meta footer.
- **Spacing rhythm**: 16 pt page gutter, 8/12/16/20/24 increments; 44 pt minimum tap target;
  14 pt within cards; 8 pt between section header and card.
- **Motion** (`ConduitMotion`): ease spring response 0.5 damping 0.9 (push/resize/list),
  overshoot spring response 0.45 damping 0.72 (tab highlight, menus, toggles, press), press
  scale 0.95. Reduce Motion falls back to a 0.22 s easeOut.

---

## 5. Accent & appearance settings (iOS)

Settings → **Appearance** (`AppearanceSettingsDetail`, `AuxiliaryViews.swift` ~3995–4075):

| Control | Behaviour |
|---|---|
| Theme | segmented `Dark / Light / System` |
| **Accent color** | row of **32 pt circles** — Amber, Blue, Green, Teal, Purple, Pink + custom colour-wheel well (32 pt, 4 pt inset). Selected shows a `checkmark` in `markColor(on: fill)`. Default **Amber**. Saved `conduit.accentChoice`; a custom pick saves `#RRGGBB`. |
| Avatar shape | segmented (circle / rounded / squircle) |
| Window background | glow / picture / solid / gradient (per-profile) |
| Moving background | toggle (glow drift) |
| App language | segmented/menu |

Swatch colour = the accent *for the current mode* (`dark ? darkShade : lightShade`), so the
swatch and the app agree. The accent is pushed through a UIKit trait (`ConduitAccentTrait`) and
`.tint(.conduitAccent)` on the window so system sheets and the photo picker inherit it.

---

## 6. Screen-by-screen

See `docs/ui-reference/` for the real screenshots these notes come from.

| Screen | Layout |
|---|---|
| **Chats / Sessions** (shell tab "Chats") | Floating top bar: profile strip ("H" avatar + "Hermes") + trailing glass capsule of 4 icon buttons (folder, grid, filter, compose). Full-width glass **search field** ("Search Hermes", radius 22). "Today ▾" section header. Rows: grey rounded avatar circle with chat glyph, title (semibold 16), preview (secondary 13), trailing time 13. Bottom: floating glass tab capsule (Chats · Tasks · Bots · Settings) + gold voice circle. |
| **Chat / Conversation** | Top: 44 pt glass back circle, centre title capsule ("Q3 spending summary"), 44 pt glass "…" circle with green dot. Identity line "H Hermes 9:07 AM". Assistant prose plain; tool card "Ran code" (‹/› icon, preview, chevron); tables in glass card; message action row (reaction, copy, comment, fork, speaker). Composer glass bar with `+` circle, "Message Hermes…", gold waveform button. |
| **Settings** | Scroll of grouped cards: each has a small accent-tinted symbol + section name, then a quiet 16 pt-padded rounded card of rows (icon in accent, title 16, subtitle 13 secondary, chevron). Sections seen: Connection (green dot "Connected · host"), Approvals, Edit profile; Voice, Calls from Hermes; Model, Chat, Memory & delegation, Advanced. Top bar = profile strip "Hermes" + avatar. Tab capsule at bottom with Settings selected. |
| **Bots** | Title "Bots" + 44 pt glass `+` circle. Roster rows: coloured circles (H purple, R blue, R green, C orange), title, latest preview 1 line, relative time. Footnote "Each bot is its own profile with one ongoing conversation." "Group Chats" header → "New Group Chat" row (`+` in accent-soft circle, accent label). |
| **Tasks / Kanban** | Segmented capsule `Board | Scheduled`. "Kanban" + "Default". Toolbar of 44 pt glass circles + gold `+`. Search capsule. Chips row (`Scheduled 0`, `Ready 3` accent-filled, `Running 1`). Lanes as soft containers; cards glass 16–18 radius with coloured dot, title 2 lines, preview, footer id/meta. `Scheduled` shows "Morning briefing" jobs list. |
| **Voice call** (Live voice) | See §4 Voice call above. Gemini/GPT/Qwen/Grok Live; Local Live shares the same shell. |
| **Local Live** | Same call shell as Voice, driven by the user's own speech server; waveform in accent, state caption, transcript lines above. |
| **Pulse / Inbox / Places** | Optional tabs/pages (Settings → Appearance → Tabs). Cards on backdrop with capsule chips; Inbox rows with unread dots and accent/critical pills. |
| **iPad / Mac** | Two-pane: persistent sidebar (chats or bots list) + chat column; floating tab bar can sit beside or under the list; chat composer wider, transcript scales with window width. |

---

## 7. How the Android port maps this

Android theme lives in `app/src/main/java/app/hermesconduit/ui/ConduitTheme.kt`
(`ConduitAccentChoice`, `ConduitColors`, `conduitColorScheme()`, `ConduitTypography`,
`ConduitShapes`, `ConduitBackdrop`) and `ui/Appearance.kt` (process-wide `dynamicColor` +
`accentChoice`, persisted by `ConnectionStore`). `ConduitApp()` builds the Material 3
`ColorScheme` from those tokens for light/dark, unless the user turns on Material You
(`Appearance.dynamicColor`, API 31+) which overrides the palette with wallpaper colours.

| iOS token | Android `ColorScheme` slot |
|---|---|
| accent (mode shade) | `primary`; `onPrimary` = `markColor(accent)` |
| light-mode accent (sent bubble) | `primaryContainer`; `onPrimaryContainer` = white |
| accentSoft | `secondary`; `onSecondary` = `markColor(soft)` |
| assistant bubble | `secondaryContainer`; `onSecondaryContainer` = `onSurface` |
| tool / system card (`conduitSurface`) | `surfaceVariant`; `onSurfaceVariant` = secondary label |
| `conduitVoice` | `tertiary` (violet) |
| iOS system red | `error` (light `#D70015`, dark `#FF453A`); `errorContainer`/`onErrorContainer` tinted |
| backdrop base + glows | `background` = transparent (Scaffold lets `ConduitBackdrop` show through), `ConduitBackdrop` draws base + accent glow + aura + bottom shade |
| card surface | `surface` + `surfaceContainer*` ramp (dark `#0E1117`…; light `#FFFFFF`/`#F2F2F7`) |
| `conduitTextSecondary` | `onSurfaceVariant` |
| hairline `white 0.08–0.14` | `outlineVariant` / `outline` |

Radii: `extraSmall 8 · small 12 · medium 16 · large 20 · extraLarge 28` (bubbles use `medium`
= 16, cards 16, tab capsule-like surfaces 28). Typography sizes per §3.

Deliberate Android deviations: system Roboto instead of SF Pro; Roboto has no SF rounding
metrics, so sizes are matched but glyph widths differ. Dynamic colour (Material You) remains an
opt-in toggle in Settings → Appearance, off by default so the iOS amber palette shows.

---

## 8. VM build attempt (for the record)

`docker-osx` (sickcodes/docker-osx, QEMU/KVM) booted to macOS **10.15.7 Catalina** (build
19H15), user `snotacus`, ssh `127.0.0.1:50922`. Guest state:

```
$ sw_vers
ProductName:  Mac OS X
ProductVersion: 10.15.7
BuildVersion: 19H15

$ xcodebuild -version
xcode-select: error: no developer tools were found at '/Applications/Xcode.app', and no
install could be requested (perhaps no UI is present), please install manually from
'developer.apple.com'.

$ xcodebuild -showsdks
xcode-select: error: no developer tools were found at '/Applications/Xcode.app', ...

$ xcrun simctl list
xcode-select: error: no developer tools were found at '/Applications/Xcode.app', ...
```

`/Applications` has only `Safari.app` and `Utilities`; no `/Library/Developer`, no Xcode, no
Command Line Tools, no Homebrew, no `xcodegen`. The repo has **no committed `.xcodeproj`**
(generated by `xcodegen generate`, `project.yml` requires iOS 18.0 / Swift 5.9 / watchOS 10+ /
iOS 26 SDK frameworks such as ImagePlayground). Catalina caps Xcode at **12.4 (iOS 14.5 SDK)**,
so even a full Xcode install could not compile this target. Result: **the iOS app cannot be
built or run on this VM**; the UI reference is built from source + App Store screenshots.

Newer-macOS feasibility: `docker images` only has `sickcodes/docker-osx:latest` (4.36 GB,
Catalina); `docker manifest inspect sickcodes/docker-osx:{ventura,sonoma,monterey,sequoia}` →
`no such manifest`. A newer guest would require building a fresh Docker-OSX image
(`fetch-macOS.py` multi-GB download, fresh qcow2 without touching `docker-osx_data`), ~30–60 min
unattended install, plus Xcode 16 (~10 GB, Apple ID-gated) and 8 GB guest RAM. Verdict: **not
practical here** — port from source instead.
