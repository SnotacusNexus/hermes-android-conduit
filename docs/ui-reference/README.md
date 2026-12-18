# ui-reference — real screenshots of the iOS Conduit app

Reference imagery for the Android port's theme/layout alignment. All images are real captures of
Hermes Conduit for iOS (App Store version **2.6.0**); none are mock-ups.

## App Store listing screenshots

Source: iTunes Lookup API `https://itunes.apple.com/lookup?id=6790977764&country=us`, original
`*bb.jpg` marketing screenshots downloaded at full resolution (iPhone 1287×2796, iPad 2048×2731;
the listing page is https://apps.apple.com/us/app/hermes-conduit/id6790977764).

| File | Screen shown |
|---|---|
| `iphone-01-chats.jpg` | Sessions/Chats list, profile strip, search field, floating tab capsule + gold voice button |
| `iphone-02-spending-summary.jpg` | Chat: assistant prose, "Ran code" tool card, table card, composer |
| `iphone-03-travel.jpg` | Chat: rich cards (maps/places) |
| `iphone-04-code.jpg` | Chat: code / diffs |
| `iphone-05-kanban.jpg` | Tasks → Kanban board, segmented Board/Scheduled, lanes and cards |
| `iphone-06-scheduled.jpg` | Tasks → Scheduled jobs |
| `iphone-07-bots.jpg` | Bots roster + Group Chats |
| `iphone-08-settings.jpg` | Settings grouped cards (Connection, Approvals, Voice, Model, …) |
| `iphone-09-voice-speaking.jpg` | Live voice call, gold waveform, 5-circle call controls |
| `iphone-10-voice-listening.jpg` | Live voice listening state |
| `ipad-01-voice.jpg` | iPad voice call |
| `ipad-02-kanban.jpg` | iPad Kanban |
| `ipad-03-code.jpg` | iPad code/chat |
| `ipad-04-automation.jpg` | iPad automation/scheduled |
| `ipad-05-insights.jpg` | iPad Pulse/insights |

## Captures from the iOS source repo (`~/src/hermes-conduit`)

| File | Source | Notes |
|---|---|---|
| `smoke-en.jpg` | `.smoke/l10n-smoke-en.png` (1206×2622 simulator capture) | Real app screenshot: dark chat empty state ("Start a conversation / Conduit is ready when you are."), floating top controls, composer with model chip |
| `smoke-zh.jpg` | `.smoke/l10n-smoke-zh.png` | Same screen, Simplified Chinese |
| `voice.webp` | `docs/media/voice.webp` | Animated WebP (270×587) of the live-voice screen from the README |
| `watch-approval.webp` | `docs/media/watch-approval.webp` | Watch approval prompt (animated) |
| `watch-speaking.webp` | `docs/media/watch-speaking.webp` | Watch speaking state (animated) |

Token/spec details extracted from `Conduit/Theme.swift` and the V2 views are in
`../IOS_UI_REFERENCE.md`.
