# Decision log

Short records of choices that shape the codebase. Newest last. When you change one, add a new
entry rather than editing history.

### 1. Kotlin Multiplatform + Compose Multiplatform, one shared UI
Android and iOS share all logic *and* UI (`composeApp`). The platform modules are thin hosts. A
JVM desktop target exists for fast preview, unit tests and headless screenshots.

### 2. Material 3 Expressive from the CMP material3 artifacts
We use `MaterialExpressiveTheme`, `MotionScheme.expressive()`, `MaterialShapes` morphing, connected
toggle buttons, wavy progress, flexible app bars and the expressive `NavigationSuiteScaffold`. These
APIs are experimental, so they're opted in globally.

### 3. Manual DI and StateFlow, no ViewModel or navigation library
`AppGraph` is a process-scoped singleton. Navigation is a little state in `App.kt` (3 tabs plus
selected symbol/trader plus a profile flag), with adaptive list/detail panes. That's fewer
dependencies and moving parts.

### 4. Risk-adjusted rating, period-agnostic statistics
The rating uses trade-level statistics and drawdown instead of time-based Sharpe ratios, because
equity is sampled irregularly. Reward is discounted by risk, so oversized lucky bets rank below
steady, well-sized gains (tested). Placement (10 closed trades) blends from a 350 baseline.

### 5. Game: equal starts, runs, unlocks by *peak* tier, borrowed buying power
- **Equal starts:** everyone starts at $10,000.
- **Runs:** restarting archives the run to the career.
- **Unlocks:** these levers grow with tier: leverage, max position size, and access to stocks by
  volatility.
- **Peak tier:** unlocks key off the run's peak tier, so demotion never forces liquidation.
- **Borrowed buying power:** the owner chose margin over cash grants. That brings margin calls and
  busts, and leverage raises the risk score, so the system balances itself.

### 6. AI rivals as clearly labelled backfill, retired as humans arrive
- The league needs to feel alive on day one, so 30 deterministic personas with hidden skill and
  riskiness trade live through the same engine.
- They are always marked **AI**.
- **Retirement:** once 10 real players have finished placement, any AI ranked above a placed real
  player is retired permanently. Placement players don't count, so an inactive sign-up can't purge
  the league.

### 7. Simulated market with momentum
The offline simulator is GBM plus a persistent AR(1) trend, so momentum is a real but noisy edge.
That lets skill (human or AI) matter. Tick size and trend strength are tuned so session moves stay
in a realistic ±1–8%.

### 8. AGP 9 module layout, compileSdk 37
Material 3 1.12 (CMP) depends on androidx adaptive libraries that require compileSdk 37 and
AGP ≥ 9.1. AGP 9 forbids `com.android.application` in a KMP module, so the shared code is a KMP
library and `androidApp` is the app.

### 9. Live feed and Copy trading
- **Rank stamp:** every fill (AI, online players, you) becomes a `FeedItem` stamped with the
  trader's rank and tier at that moment.
- **Copy:** opens a ticket with the same side, sized at the same share of the *user's* portfolio.
- **Eligibility:** Copy is offered only when the trade can be mirrored (stock unlocked, position
  held for sells, run active).

### 10. Information architecture: three tabs
A design review found the app too busy: five tabs, a dashboard with seven cards, and triple filters.
We reduced it to Home / Trade / League, put Profile behind the avatar, cut Home to three cards,
merged Live into League behind a toggle, and allowed one filter chip per view. New surfaces must
justify themselves against this.

### 11. Real market data via Alpaca (user-supplied keys), simulator fallback
Search failed for real companies, and the owner chose real live data. Alpaca's free tier offers
real-time IEX quotes, intraday and daily bars, and a full asset list for search through one key
pair. We considered alternatives:
- **Finnhub:** its free tier has no historical candles, which charts need.
- **Twelve Data / Alpha Vantage:** their free quotas are too low.

How it works:
- **Keys:** users enter their keys in Profile and they're stored on the device. For a public
  release, proxy market data through a backend instead.
- **Fallback:** without keys, the simulator drives the same real companies, labelled "Simulated".

### 12. Firebase Spark backend: anonymous Auth + Realtime Database over REST/SSE
- **Database choice:** Firestore bills per document read, which a live leaderboard would exhaust
  (50k/day) almost immediately. Realtime Database bills by bandwidth and streams changes.
- **One connection per device:** each device publishes a compact player card (score + last 5
  trades) and holds one SSE stream of the top 100. That single stream powers rankings and the live
  feed and respects the 100-concurrent-connection limit.
- **REST via Ktor instead of native SDKs:** this keeps one shared implementation for Android and
  iOS, with no CocoaPods/SPM or google-services setup.
- **Known gap:** Spark has no server code, so scores are computed on-device. Rules validate
  ownership, shape and ranges only. Server-side scoring needs Cloud Functions on the Blaze plan.
- **Verification:** an end-to-end test runs against the emulators with the real rules.

### 13. Search every stock without setup: bundled directory + free delayed prices
Requiring Alpaca keys before search worked was too much friction ("Take-two" found nothing).

**Directory:**
- The app bundles all ≈4,400 listed US common stocks (symbol, name, sector, reference price,
  market cap), generated by `tools/generate_symbol_directory.py`.
- It's stored as chunked string constants because the JVM limits a string constant to 64 KB.
- Search is instant and offline, and ignores punctuation and spacing.

**Prices:**
- The default market is `DelayedMarketData`: Stooq's free CSV quotes (~15 min delay) and daily
  history, layered over the simulator.
- **Per-stock fallback:** if Stooq fails (unofficial, rate limits, format changes), that stock stays
  simulated from its reference price. After 5 failures in a row the app backs off for 10 minutes.
- **Unlocks:** volatility is measured from real daily closes, or estimated from market cap until then.
- **Alpaca** stays the optional real-time upgrade.
