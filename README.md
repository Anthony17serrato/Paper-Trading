# Paper League — ranked paper trading

A Kotlin Multiplatform + Compose Multiplatform app for **Android and iOS**. Create a trader
profile, trade a live simulated market with virtual cash, and climb a league table ranked by a
**risk/reward score** computed from your trade history.

The UI is built on **Material 3 Expressive**: `MaterialExpressiveTheme`, the expressive motion
scheme, shape-morphing `MaterialShapes`, connected button groups, wavy progress indicators,
flexible app bars and the expressive navigation suite. It is **adaptive**: a short navigation bar on
phones, a wide navigation rail on tablets, foldables and desktop, and list–detail panes on wide
windows.

## Features

| Area | What you get |
| --- | --- |
| **Onboarding** | Pick a display name, handle, emoji avatar, expressive avatar shape, colour, risk appetite and starting balance ($10K – $1M). |
| **Portfolio** | Live equity with a scrubbable chart, all-time P&L, buying power, holdings with unrealised P&L, recent activity, and your league rank, tier and progress. |
| **Live** | Every fill in the league as it happens, stamped with the trader's **rank and tier at that moment**. Filter to the top 3, top 10 or everyone. "Hot with the top 10" shows the symbols the leaders are crowding into and their buy/sell split. **Copy** opens the order ticket pre-filled with the same side at the same share of *your* portfolio. Each stock page also shows live league trades in that symbol. |
| **Markets** | 20 simulated stocks across 6 sectors ticking every second. Search, sector filters, sparklines, a detail view with an interactive chart and range toggles, position and stats cards, and a bottom-sheet trade ticket (quick-size chips, exposure warnings). |
| **League** | 30 rival traders plus you, ranked live. Rivals **trade continuously** against the live market in their own style, so ranks move as you watch. Podium for the top 3, sorting by score, return or lowest risk, and filters by risk profile. Each trader's page shows a rating dial, the reward/risk/consistency breakdown, a track record, current holdings, an equity curve and recent trades. |
| **Profile** | Your score breakdown, a plain-English explainer of the scoring, tier ladder, theme (system/light/dark), Material You dynamic colour on Android 12+, reset portfolio, delete profile. |

All state is persisted on-device as JSON (atomic writes).

## The risk/reward score

Implemented in [`ScoreEngine`](composeApp/src/commonMain/kotlin/com/papertrading/domain/ScoreEngine.kt).
The score uses only *trade-level* and *equity-curve* statistics, so it doesn't depend on how often
equity is sampled.

| Component (0–100) | Inputs |
| --- | --- |
| **Reward** | total return (40%, tanh-squashed), win rate (25%), profit factor (35%) |
| **Risk** | max drawdown (45%), average position size as % of portfolio (30%), stdev of per-trade returns (25%) |
| **Consistency** | System Quality Number `√n · mean(R) / stdev(R)` (n capped at 100) |

```
rating (0–1000) = 1000 × [ 0.45 · reward · (1 − ½·risk) + 0.35 · consistency + 0.20 · (1 − risk) ]
```

- **Placement:** everyone starts at 350. Real performance phases in linearly over the first 10
  closed trades (`confidence = closed / 10`).
- **Tiers:** Bronze 0 · Silver 400 · Gold 520 · Platinum 640 · Diamond 760 · Legend 860.
- **Risk profile:** Conservative < 25 ≤ Balanced < 50 ≤ Aggressive < 75 ≤ High risk.

Because reward is discounted by risk, steady and well-sized gains outrank lucky all-in bets.
`ScoreEngineTest` checks this property.

## Architecture

```
composeApp/src
├── commonMain/kotlin/com/papertrading
│   ├── domain/        Models, TradingEngine (pure order execution), ScoreEngine
│   ├── data/          MarketSimulator (GBM + momentum), StockCatalog, CompetitorGenerator,
│   │                  RivalTradingEngine (live rival trading), StateStore,
│   │                  Trading/Leaderboard repositories (rankings + live ranked feed)
│   ├── ui/            theme/ components/ onboarding/ portfolio/ markets/ live/ leaderboard/ profile/
│   ├── App.kt         Session gate + adaptive NavigationSuiteScaffold shell
│   └── AppGraph.kt    Process-wide DI graph (survives Android config changes)
├── commonTest/        Trading, scoring, formatting, simulator and persistence tests
├── androidMain/       Dynamic colour, system back handling
├── iosMain/           MainViewController (embedded from SwiftUI)
└── desktopMain/       Desktop preview entry point (developer convenience)
androidApp/            Android application module (MainActivity, manifest, resources)
iosApp/                Xcode project (SwiftUI host)
```

`composeApp` is a KMP library (`com.android.kotlin.multiplatform.library`) and `androidApp` is the
installable app, which is the module layout AGP 9 requires.

- **Market data** sits behind `MarketDataSource`. Swap `MarketSimulator` for a real provider to
  trade real symbols. The catalogue uses fictional companies because prices are simulated.
- **League** rivals come from `CompetitorGenerator` (deterministic history) and then trade live via
  `RivalTradingEngine`. Each rival's hidden *riskiness* drives position size, stop distance and
  activity. Their *skill* drives momentum-based stock picking and loss discipline. The market has
  persistent short-term trends, so that skill is a real edge (`LiveLeagueTest` checks that skilled
  rivals out-earn unskilled ones). Rival orders go through the same `TradingEngine` and are scored
  by the same `ScoreEngine` as yours. Replace `LeaderboardRepository`'s rival source
  with a backend to make the league global across devices.

## Running

Requirements: JDK 17+, a recent Android Studio with AGP 9.4 support with the Kotlin Multiplatform plugin,
and Xcode 15+ for iOS.

```bash
# Android
./gradlew :androidApp:installDebug

# iOS: open in Xcode and run (the build phase compiles the Kotlin framework)
open iosApp/iosApp.xcodeproj

# Desktop preview (fast UI iteration)
./gradlew :composeApp:run

# Tests (JVM)
./gradlew :composeApp:desktopTest
```

For a device build on iOS, set `TEAM_ID` in `iosApp/Configuration/Config.xcconfig`.

### Versions

Kotlin 2.4.21 · Compose Multiplatform 1.12.2 · Material 3 (CMP) 1.12.0-alpha03 · AGP 9.4.1 ·
Gradle 9.7.1 · compile SDK 37 · target SDK 36 · min SDK 26 · iOS 16+.

## Roadmap ideas

- Backend league (Ktor + Postgres) with auth, seasons and friend leagues.
- Real market data provider; limit/stop orders; fractional shares.
- Weekly seasons with tier promotion and demotion; achievements.
