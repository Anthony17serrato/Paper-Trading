# Paper League — ranked paper trading

A Kotlin Multiplatform + Compose Multiplatform app for **Android and iOS** that turns paper trading
into a game. Everyone starts each run with the same $10,000, trades a live simulated market, and
climbs a league ranked by a **risk/reward score** computed from their trade history. Ranking up
**unlocks more trading power**. If a run goes badly, start a new one; your career keeps the history.

The UI is built on **Material 3 Expressive**: `MaterialExpressiveTheme`, the expressive motion
scheme, shape-morphing `MaterialShapes`, connected button groups, wavy progress indicators,
flexible app bars and the expressive navigation suite. It is **adaptive**: a short navigation bar on
phones, a wide navigation rail on tablets, foldables and desktop, and list–detail panes on wide
windows.

## Features

Three tabs that mirror the core loop: **how am I doing → trade → who's winning**.

| Tab | What's there |
| --- | --- |
| **Home** | Your money (equity, chart, buying power), your rank with the trading power it unlocks and progress to the next unlock, and your holdings. Your avatar opens **Profile**. |
| **Trade** | Search any US stock by name or ticker ("nvidia", "TSLA"), live prices, locked stocks marked with the tier that unlocks them. The stock page has a 1D/1M chart, your position, live league trades in that stock (with **Copy**), and a bottom-sheet order ticket. |
| **League** | **Rankings** (podium, rank, tier, rating; "Humans only" filter) and **Live trades** (every fill stamped with the trader's rank; Top 10 filter; Copy) behind one toggle. Tap anyone for their score breakdown, holdings and recent trades. |
| **Profile** | Score breakdown, career (every run; start a new run), live market data connection, theme, and a collapsible "How it works". |

AI traders pre-seed the league and are always labelled **AI**.

## Market data

- **Live (recommended):** add a free [Alpaca](https://alpaca.markets) API key pair in **Profile → Live
  market data**. The app streams real-time IEX prices for ~50 popular stocks and ETFs, loads the
  latest session (1D chart) and two months of daily closes (1M chart, and the volatility that
  decides which tier unlocks a stock). You can also add any listed US stock through search. Keys
  are stored only on the device. For a public release, proxy the calls through a backend instead of
  shipping user keys.
- **Offline:** without keys, a simulator drives the same real companies from reference prices, and
  the app labels prices as simulated.

## Backend: Firebase (free Spark plan)

The shared league runs on **Firebase Authentication (anonymous)** and the **Realtime Database**,
called over REST from common Kotlin (Ktor). There are no native SDKs, so Android and iOS share one
implementation.

- Each device signs in anonymously once (identity persisted) and publishes a small public card to
  `/players/{uid}`: name, avatar, rating, tier, return and its last 5 trades.
- Each device keeps **one** streaming connection (server-sent events) to the top 100 cards ordered
  by rating. That single stream feeds both the global rankings and the live feed of real players'
  trades, so the free tier's 100 simultaneous connections go a long way.
- The Realtime Database bills by bandwidth, not per-document reads, so a live leaderboard stays
  within the free tier.
- AI traders stay on each device as backfill. Once 10 real players finish placement, any AI ranked
  above a real player is retired (see `LeaguePolicy`).
- **Trust model:** Spark has no server code, so scores are computed on-device. The rules in
  [`firebase/database.rules.json`](firebase/database.rules.json) enforce ownership, shape and value
  ranges, but a modified client could still post a fake score. Moving scoring to Cloud Functions
  needs the Blaze plan.

### Setup

1. Create a project at [console.firebase.google.com](https://console.firebase.google.com) (Spark plan).
2. **Authentication → Sign-in method → Anonymous → Enable.**
3. **Realtime Database → Create database**, then paste `firebase/database.rules.json` into the
   **Rules** tab and publish (or run `firebase deploy --only database`).
4. **Project settings → Your apps → Add web app**, and copy `apiKey` and `databaseURL`.
5. Add them to `local.properties` (or as Gradle properties / environment variables):

   ```properties
   FIREBASE_API_KEY=AIza...
   FIREBASE_DATABASE_URL=https://your-project-default-rtdb.firebaseio.com
   ```

Builds without these values run the league offline on the device.

### Testing against the emulators

```bash
firebase emulators:exec --project demo-paper-league --only auth,database \
  "FIREBASE_EMULATOR_HOST=127.0.0.1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*Emulator*'"
```

## Game rules

Implemented in [`Progression`](composeApp/src/commonMain/kotlin/com/papertrading/domain/Progression.kt).

| Tier (rating) | Buying power | Max single position | Tradable stocks |
| --- | --- | --- | --- |
| Bronze (0+) | 1× equity (cash only) | 25% | 9 of 20 (volatility ≤ 35%) |
| Silver (400+) | 1.25× | 35% | 13 |
| Gold (520+) | 1.5× | 50% | 17 |
| Platinum (640+) | 2× | 75% | 20 |
| Diamond (760+) | 3× | 100% | 20 |
| Legend (860+) | 4× | 150% | 20 |

- **Same start:** every run begins with $10,000 at Bronze, and rivals start there too.
- **Unlocks** follow the *peak* tier of the current run, so a dip never forces you to sell. A
  promotion dialog shows what you just unlocked.
- **Margin:** buying power above 1× is borrowed (cash goes negative). If leveraged positions exceed
  1.15× your allowed exposure, a **margin call** sells your largest positions until you're back
  within limits.
- **Bust:** if equity falls to 20% of the starting balance, positions are liquidated and the run
  ends.
- **New run:** anytime. The current run is archived to your career and you restart at $10,000 and
  Bronze.
- Leverage is a double-edged sword. Bigger positions and drawdowns raise your *risk* score, so
  power used carelessly costs rating.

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

- **Placement:** every run starts at 350. Real performance phases in linearly over the first 10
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
│   ├── data/          market/ (Alpaca client, live source, hub, search), MarketSimulator,
│   │                  StockCatalog, CompetitorGenerator, LeaguePolicy,
│   │                  RivalTradingEngine (live rival trading), StateStore,
│   │                  Trading/Leaderboard repositories (rankings + live ranked feed)
│   ├── ui/            theme/ components/ onboarding/ home/ markets/ live/ leaderboard/ game/ profile/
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
