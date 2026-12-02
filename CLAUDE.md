# CLAUDE.md

Working guide for this repo. Product context is in [docs/PRODUCT.md](docs/PRODUCT.md), the system
design in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), and the reasoning behind major choices in
[docs/DECISIONS.md](docs/DECISIONS.md). Read those before changing game rules, scoring, the
backend or the navigation.

## What this is

**Paper League**: a ranked paper-trading game for Android and iOS (Kotlin Multiplatform + Compose
Multiplatform, Material 3 Expressive). Everyone starts each run with $10,000, trades real US stocks
(real prices, ~15 minutes delayed, from a free feed this repo publishes), and climbs a league ranked by a
risk-adjusted score. The app needs a connection: there are no simulated or offline fallbacks.
Weekly Duolingo-style leagues (Bronze → Legend; top 5 up, bottom 5 down every Friday after the
close) set your rank and unlock trading power; an all-time board ranks career ratings. AI traders
fill the league seats. A shared online league runs on
Firebase (free Spark plan).

## Commands

```bash
# Android debug APK (needs Android SDK with platform 37 and build-tools 35+; set sdk.dir in local.properties)
./gradlew :androidApp:assembleDebug          # → androidApp/build/outputs/apk/debug/androidApp-debug.apk
./gradlew :androidApp:installDebug

# All unit tests (JVM / desktop target). The fastest full check of shared code.
./gradlew :composeApp:desktopTest

# Desktop preview window (fast UI iteration, same UI as mobile)
./gradlew :composeApp:run

# Headless screenshots of the real app → composeApp/build/screenshots/*.png
SCREENSHOTS=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*Screenshots*'

# Typography matrix: onboarding and the main screens at 320–1280dp, 1–3× density, 0.85–2× font scale (Android 14 non-linear
# curve) → composeApp/build/typography/<config>/*.png
TYPOGRAPHY=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*TypographyMatrix*'

# End-to-end test against the Firebase Auth + Realtime Database emulators (real security rules)
firebase emulators:exec --project demo-paper-league --only auth,database \
  "FIREBASE_EMULATOR_HOST=127.0.0.1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*Emulator*'"

# Release (Google Play): the "Release Android" workflow builds the signed .aab from Actions secrets.
# One-time key + secrets setup on the owner's Mac: bash tools/play_setup.sh. See docs/PLAY_RELEASE.md.
./gradlew :androidApp:bundleRelease          # unsigned locally unless UPLOAD_STORE_FILE etc. are set

# Refresh the bundled US stock directory used by search (commits a generated Kotlin file)
python3 tools/generate_symbol_directory.py

# iOS: open iosApp/iosApp.xcodeproj in Xcode (macOS only). The build phase runs
# :composeApp:embedAndSignAppleFrameworkForXcode. Set TEAM_ID in iosApp/Configuration/Config.xcconfig.
```

Env-gated tests (`SCREENSHOTS`, `FIREBASE_EMULATOR_HOST`) need `--no-daemon`: a reused Gradle daemon
doesn't see new environment variables, so the test silently skips.

## Layout

```
composeApp/                 KMP library: all shared code and UI (android / iosArm64 / iosSimulatorArm64 / jvm "desktop")
  src/commonMain/kotlin/com/papertrading/
    domain/                 Pure Kotlin, no Compose, no I/O: Models, TradingEngine, ScoreEngine, Progression
    data/                   Repositories and sources: TradingRepository, LeaderboardRepository, LeaguePolicy,
                            Connectivity, StockCatalog, StateStore
      feed/                 FeedClient, FeedMarketData (prices + charts), AiLeague (AI from the feed, trickle-in)
      market/               Bundled symbol directory and SymbolSearch
      remote/               Firebase Auth + Realtime Database over REST/SSE, OnlineLeague
    ui/                     Compose: theme/, components/, home/, markets/ (Trade tab), leaderboard/ (League tab),
                            live/ (feed rows), game/ (perks, dialogs, WeeklyResultScreen), profile/, onboarding/
    App.kt                  Session gate + 3-tab NavigationSuiteScaffold shell
    AppGraph.kt             Process-wide manual DI graph
  src/commonTest/           Unit tests (domain, data, the feed against a mock engine, JSON stream patching)
  src/desktopTest/          Emulator end-to-end test, screenshot + typography harnesses (FakeFeed serves a fake feed)
androidApp/                 Thin Android application module (MainActivity, weekly-result WorkManager notifier, manifest, resources)
iosApp/                     Xcode project (SwiftUI host for the shared Compose UI)
firebase/                   Realtime Database security rules (deploy with `firebase deploy --only database`)
docs/                       Product, architecture, decisions, screenshots
```

## Configuration

Build-time values are read from Gradle properties, environment variables, `local.properties`
(gitignored) or `firebase.properties` (committed; written by `tools/firebase_setup.sh`), and generated into `com.papertrading.AppConfig` by the `generateAppConfig` task:

| Key | Purpose |
| --- | --- |
| `FIREBASE_API_KEY`, `FIREBASE_DATABASE_URL` | Online league. Missing = offline league on the device. |
| `FIREBASE_EMULATOR_HOST` | Dev only: point the app at local emulators (`127.0.0.1`, or `10.0.2.2` from an Android emulator). |

| `FIREBASE_PROJECT_ID`, `FIREBASE_ANDROID_APP_ID` | Google Analytics for Firebase (Android). Missing = no analytics. |
| `FEED_BASE_URL` | Where prices, charts and the AI league are published. Defaults to this repo's GitHub Pages. |

Prices come from the feed job (`tools/feed`, `.github/workflows/feed.yml`): it calls Alpaca with a
key held only in the repo's Actions secrets. The app never holds a market-data key. See
[docs/FEED.md](docs/FEED.md).

## Conventions

- **Game logic lives in `domain/` and is unit-tested.** `TradingEngine`, `ScoreEngine`,
  `Progression` and `Leagues.kt` (calendar, rules, weekly scoring) are pure functions. `Tier` is the
  league enum (the name predates leagues). Changing a rule (weights, tiers, unlocks, margin, bust) means
  updating its test and the docs (README "Game rules" and the scoring explainer in `ProfileScreen`).
- **One source of truth for state:** `TradingRepository` owns the persisted `PersistedState`
  (account, settings, retired AI, Firebase session). Mutate it only through its methods; state
  updates use `MutableStateFlow.update` and must stay side-effect free (collect side effects, emit
  after; see `enforceRules`).
- **Everything a user does as a trade goes through `TradingEngine.execute` with tier limits**
  (`Progression.limitsFor`). AI rivals use the same engine without limits.
- **UI:**
  - Material 3 Expressive APIs are opted in globally (see `compilerOptions.optIn` in
    `composeApp/build.gradle.kts`).
  - Read `MaterialTheme.motionScheme` in composable scope and capture it. Don't call it inside
    `transitionSpec` lambdas, which aren't composable.
  - Use `AppTheme.marketColors` for gain, loss and risk colours, and `Tier.color()` /
    `containerColor()` for tiers.
  - Use expressive shapes via `AppShapes` / `MorphingBlob`.
  - Adaptive layouts switch at 760–840dp (`BoxWithConstraints`). Check phone and tablet widths.
  - **Text must survive 2× font scale on a 320dp phone.** Big numbers and single words use
    `autoSize = fitting(style)` (shrinks instead of clipping or breaking mid-word). Side-by-side
    layouts stack when `isLargeText()` (font scale ≥ 1.3). Buttons use `heightIn(min = …)`, never a
    fixed `height`. Check changes with the typography matrix.
  - **Bottom-pinned actions sit on a fade, never a hard edge:** use `PinnedActionsLayout` for a
    scrolling screen, or `FadingActions` as a `Scaffold` bottom bar (and let the content run under
    it with bottom padding). The fade shows there's more content underneath.
- **Information architecture is deliberately minimal:** three tabs (Home, Trade, League), with
  Profile behind the avatar. Don't add tabs or dashboard cards without a strong reason (see
  DECISIONS #10).
- **AI profiles must always be labelled** (`TraderProfile.isAi` → `AiBadge`), and retired per
  `LeaguePolicy`.
- **Icons** come from `material-icons-extended` 1.7.3. Check that an icon exists before using it.
  Prefer `Icons.AutoMirrored.*` where offered.
- **Commits:** imperative subject; explain the *why* in the body.

## Analytics

`Analytics` (common) with `AndroidAnalytics` (Firebase, configured from `AppConfig`, no
google-services.json). Every event is listed in `AnalyticsEvent`: no names, handles, amounts or
symbols. Nothing is sent until saved settings load and allow it (`GatedAnalytics`, Profile →
Settings → "Share anonymous usage"). Ad IDs and ad personalization are off in the manifest. iOS has
no analytics yet (needs the Firebase iOS SDK added in Xcode).

## Debug menu

Debuggable Android builds, iOS debug binaries and the desktop preview pass `PlatformDebug` to `App`,
which adds a **Debug** card at the end of Profile (`ui/debug/DebugMenu.kt`): preview the weekly
result screen (promoted / held / demoted / missed) without touching state, replay your last real
result, and (Android) post a sample Friday notification. Release builds get none of it.

## Gotchas

- **AGP 9 layout:** `composeApp` must stay a KMP *library* (`com.android.kotlin.multiplatform.library`).
  The installable app is `androidApp`.
- **compileSdk 37 / AGP ≥ 9.1 are required:** Material 3 1.12 (CMP) pulls androidx
  `material3-adaptive-navigation-suite` 1.5.0-alpha, which demands them.
- **Maven Central returns HTTP 429** under load in CI-like environments. Retry the build.
- **Persisted JSON evolves:** new fields need defaults; the store uses `ignoreUnknownKeys`. Runs
  started on old builds may hold symbols that no longer exist (valued at cost); "New run" fixes it.
- **No offline mode:** the app shows a banner and pauses trading when it can't reach the feed, and a
  full-screen message if nothing has loaded. Tests and screenshots use `FakeFeed` via
  `AppGraph.get(dir, feedHttp)`.
- **Feed job changes** need `python3 -m unittest discover tools/feed/tests`. The job runs from
  `main` on a schedule, so a broken job breaks prices for everyone.
- **Package name is `com.serratocreations.paperleague`** (Play identity, permanent; the Kotlin
  namespace stays `com.papertrading`). Release builds are R8-shrunk: smoke-test one before shipping.
- **Lint `InvalidFragmentVersionForActivityResult` is disabled:** the app has no fragments; Play
  services (via Firebase Analytics) pulls an old `androidx.fragment`. Don't add Fragment to silence it.
- **iOS hasn't been built or run yet:** no Mac was available. The Swift host, `MainViewController`
  and Ktor Darwin engine are written but unverified.

## Before you ship a change

1. `./gradlew :androidApp:assembleDebug :composeApp:desktopTest` is green.
2. For UI changes: render screenshots and look at them (phone and, for layout changes, tablet). For
   text or layout changes, also run the typography matrix.
3. For `data/remote` or rules changes: run the emulator end-to-end test.
4. Update the README / docs when behaviour, rules or setup change.
