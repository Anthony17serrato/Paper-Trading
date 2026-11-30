# Paper League — ranked paper trading

A Kotlin Multiplatform + Compose Multiplatform app for **Android and iOS** that turns paper trading
into a game. Everyone starts each run with the same $10,000, trades real US stocks (prices ~15 minutes delayed), and
climbs a league ranked by a **risk/reward score** computed from their trade history. Ranking up
**unlocks more trading power**. If a run goes badly, start a new one; your career keeps the history.

The UI is built on **Material 3 Expressive**: `MaterialExpressiveTheme`, the expressive motion
scheme, shape-morphing `MaterialShapes`, connected button groups, wavy progress indicators,
flexible app bars and the expressive navigation suite. It is **adaptive**: a short navigation bar on
phones, a wide navigation rail on tablets, foldables and desktop, and list–detail panes on wide
windows.

<p align="center">
  <img src="docs/screenshots/home.png" width="19%" alt="Home" />
  <img src="docs/screenshots/league.png" width="19%" alt="My league this week" />
  <img src="docs/screenshots/league-alltime.png" width="19%" alt="All-time board" />
  <img src="docs/screenshots/league-live.png" width="19%" alt="Live trades with Copy" />
  <img src="docs/screenshots/result-promoted.png" width="19%" alt="Weekly result: promoted" />
</p>

**Docs:** [Product](docs/PRODUCT.md) · [Architecture](docs/ARCHITECTURE.md) ·
[Decisions](docs/DECISIONS.md) · [Contributor & agent guide](CLAUDE.md)

## Features

Three tabs that mirror the core loop: **how am I doing → trade → who's winning**.

| Tab | What's there |
| --- | --- |
| **Home** | Your money (equity, chart, buying power), your league this week (rank, promotion/demotion zone, countdown to Friday) with the trading power it unlocks, and your holdings. Your avatar opens **Profile**. |
| **Trade** | Search any US stock by name or ticker ("nvidia", "TSLA"), live prices; every stock is tradable from day one. The stock page has a 1D/1M chart, your position, live league trades in that stock (with **Copy**), and a bottom-sheet order ticket. |
| **League** | **My league**: your weekly group of 30, ranked by weekly score, with promotion and demotion zones; browse any other league from the badge row. **All-time**: everyone across all leagues by career rating (podium, "Humans only"). **Live**: every fill in your league, stamped with the trader's rank; Copy is disabled with a reason when a trade can't be mirrored ("Not held", "Run over"). Tap anyone for their week, score breakdown, holdings and trades. |
| **Profile** | Score breakdown, recent league weeks, career (every run; start a new run), market data connection, theme, and a collapsible "How it works". |

AI traders pre-seed the league and are always labelled **AI**.

## Market data

Search covers **every NYSE/Nasdaq/AMEX stock** (≈4,400, bundled in the app). Matching ignores
punctuation and spacing, so "Take-two", "take two" and "TTWO" all find Take-Two.

- **Real prices, free, for everyone:** every 15 minutes in market hours a GitHub Actions job in this
  repo fetches prices and chart bars for all of those stocks from Alpaca (15-minute-delayed
  full-market data), plus the AI league. It publishes them as static JSON on GitHub Pages
  ([docs/FEED.md](docs/FEED.md), [tools/feed](tools/feed)). The app only reads those files: a few
  dozen Alpaca calls per run cover every player, and the Alpaca key lives only in Actions secrets.
- **Charts:** today in 15-minute steps (1D) and a month of daily closes (1M).
- **AI traders trade real prices:** every AI trade happened at a real minute's price. A window's
  trades trickle into the Live feed over the next 15 minutes, in step with the delayed prices.
- **Connection required:** there are no simulated or offline fallbacks. Without a connection the app
  shows a banner and pauses trading, copying and joining.
- Regenerate the bundled directory with `python3 tools/generate_symbol_directory.py` (source:
  [US-Stock-Symbols](https://github.com/rreichel3/US-Stock-Symbols), from nasdaq.com listings).

## Backend: Firebase (free Spark plan)

The shared league runs on **Firebase Authentication (anonymous)** and the **Realtime Database**,
called over REST from common Kotlin (Ktor). There are no native SDKs, so Android and iOS share one
implementation.

- Each device signs in anonymously once (identity persisted) and publishes a small public card to
  `/players/{uid}`: name, avatar, rating, tier, return and its last 5 trades.
- Each device checks its league-week **every minute**. It reads a tiny change index
  (`leagueIndex/{week}/{league}`) and downloads only the cards that changed. No connection stays
  open, so the free tier's 100-simultaneous-connection cap doesn't limit players.
- The all-time board (top 100 by rating) is a one-off read every 5 minutes.
- The Realtime Database bills by bandwidth, not per-document reads. Changes-only checks keep a
  player at roughly 0.5–1 MB per trading day, so the free tier serves a few hundred daily players.
- AI traders stay on each device as backfill. Once 10 real players finish placement, any AI ranked
  above a real player is retired (see `LeaguePolicy`).
- **Trust model:** Spark has no server code, so scores are computed on-device. The rules in
  [`firebase/database.rules.json`](firebase/database.rules.json) enforce ownership, shape and value
  ranges, but a modified client could still post a fake score. Moving scoring to Cloud Functions
  needs the Blaze plan.

### Setup

Run the setup script from the repo root (on a machine with a browser):

```bash
bash tools/firebase_setup.sh                 # creates a new project
bash tools/firebase_setup.sh my-project-id   # or uses one you made in the console
```

It signs you in, creates the project, the Android app (`com.papertrading`) and the Realtime
Database, and deploys `firebase/database.rules.json`. Then it opens the console for the two steps
the CLI can't do (enabling **Anonymous** sign-in, which it checks, and optionally **Google
Analytics**). Last, it writes `firebase.properties` and pushes it. Those values identify the
project and aren't secret, so builds pick them up with no further setup. Re-running it is safe.
After changing the rules, run `firebase deploy --only database`.

Builds without these values run the league offline on the device.

### Testing against the emulators

```bash
firebase emulators:exec --project demo-paper-league --only auth,database \
  "FIREBASE_EMULATOR_HOST=127.0.0.1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*Emulator*'"
```

## Game rules

Implemented in [`Leagues.kt`](composeApp/src/commonMain/kotlin/com/papertrading/domain/Leagues.kt)
and [`Progression`](composeApp/src/commonMain/kotlin/com/papertrading/domain/Progression.kt).

### Weekly leagues

- Six leagues: **Bronze → Silver → Gold → Platinum → Diamond → Legend**. Your league is your rank.
- You compete in a **group of 30** in your league: real players in that league this week, with AI
  filling the empty seats.
- Groups are ranked by **weekly score**: this week's trades, scored with the risk-adjusted formula.
  Positions you still hold count too, valued at the current price (as if sold now), so scores
  move with the market. It counts once you **hold or have sold 3 positions** in the week; positions
  from earlier weeks keep you in play, but count **half** as much as positions opened this week.
- Every **Friday at 21:00 UTC** (after the US close) the **top 5 move up** and the **bottom 5 move
  down**. You can't be promoted without a score, and inactive players sink.
- When the market closes on Friday you get a **notification** (if you turned it on: onboarding
  explains it before asking, and Profile → Settings changes it) (Android: the actual result; iOS: a
  reminder). The next time you open the app, from any entry point, a **full-screen weekly result**
  plays: the badge morphs into your new league, your rank counts down to your finish, the group
  ladder shows the zones, and confetti marks a promotion. Missed weeks are settled as inactive.
- Other leagues can be browsed. The **all-time board** ranks everyone by career rating.

### Leagues unlock trading power

| League | Buying power | Max single position |
| --- | --- | --- |
| Bronze | 1× equity (cash only) | 25% |
| Silver | 1.25× | 35% |
| Gold | 1.5× | 50% |
| Platinum | 2× | 75% |
| Diamond | 3× | 100% |
| Legend | 4× | 150% |

Every US stock is tradable in every league; leagues only change how much you can deploy.

- **Same start:** every run begins with $10,000 in Bronze, and rivals start there too.
- **Power follows your current league:** a promotion adds it, a demotion takes it away (borrowed
  positions above the new limit get margin-called).
- **Margin:** buying power above 1× is borrowed (cash goes negative). If leveraged positions exceed
  1.15× your allowed exposure, a **margin call** sells your largest positions until you're back
  within limits.
- **Bust:** if equity falls to 20% of the starting balance, positions are liquidated and the run
  ends.
- **New run:** anytime. The current run is archived to your career and you restart at $10,000 in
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

A shared `composeApp` KMP library (domain rules → data/repositories → Compose UI), a thin
`androidApp`, and an `iosApp` Xcode host. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for
components, data flows, the persistence schema and the Firebase data model.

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

# Headless screenshots of the real app → composeApp/build/screenshots
SCREENSHOTS=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*Screenshots*'
```

For a device build on iOS, set `TEAM_ID` in `iosApp/Configuration/Config.xcconfig`.

### Versions

Kotlin 2.4.21 · Compose Multiplatform 1.12.2 · Material 3 (CMP) 1.12.0-alpha03 · AGP 9.4.1 ·
Gradle 9.7.1 · compile SDK 37 · target SDK 36 · min SDK 26 · iOS 16+.

## Status and roadmap

See [docs/PRODUCT.md](docs/PRODUCT.md#status) for what's verified (Android build, tests, Firebase
emulator end-to-end), what still needs a device or config (iOS build, Firebase
project), and the next steps.
