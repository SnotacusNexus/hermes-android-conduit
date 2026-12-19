# iOS Conduit — real simulator screenshots (GitHub Actions `xcode-27` runner)

Captured 2026-12-18 by `SnotacusNexus/hermes-conduit` workflow `.github/workflows/ios-simulator.yml`
(GitHub-hosted `xcode-27` arm64 runner, macOS 27 + Xcode 27.1, iOS 27.x simulator):

1. `xcodegen generate` → `xcodebuild -scheme Conduit -destination 'generic/platform=iOS Simulator'`
2. boot a single-display iPhone simulator (`xcrun simctl boot`), `simctl install` the built `Conduit.app`
   (bundle id `com.milim.relay`), `simctl launch`, wait 8 s, `simctl io <udid> screenshot`

`ios-sim-launch-1.png` / `ios-sim-launch-2.png` (1260×2736) → the app's first screen: the Conduit
sign-in / "Your Hermes dashboard address" welcome screen (dark backdrop with amber glow, Conduit logo,
Paste / Scan Code, Hermes Cloud, Advanced, Continue, Need help connecting?, Diagnostics & logs).

Why not from the local VM: the `mac26` VM (macOS 26.7.4, Xcode 26.5, iOS 26.5 SDK) **cannot compile**
this repo's `main` — `Shared/AudioSession/AudioSessionInterruption.swift` and
`Conduit/Views/Components/WindowFold.swift` use iOS 27 / watchOS 27 SDK-only symbols
(`AVAudioSession.didBecomeInactiveNotification`, `deactivationContextKey`,
`resumptionRecommendationNotification`, `GeometryProxy.reservedRegions`). Upstream targets Xcode 27
(its own CI uses `xcode-27`). Build requires Xcode 27 → GitHub `xcode-27` runner or a newer Xcode.
