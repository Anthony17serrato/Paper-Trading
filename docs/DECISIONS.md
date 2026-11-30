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

### 14. Duolingo-style weekly leagues replace rating tiers
The owner wanted weekly leagues: groups of similar performers moving up and down every week. Two
ladders (rating tiers *and* leagues) would confuse players, so **leagues replace tiers**.

**How weeks work:**
- The league is the rank, and it unlocks trading power. Power follows the *current* league, which
  supersedes "peak tier" from #5. Demotion is a real stake.
- Players are ranked inside a **group of 30** by a **risk-adjusted weekly score**: `ScoreEngine` on
  the week's trades, fully weighted from 3 closed trades. Weekly return % was rejected because it
  rewards all-in bets.
- **Every Friday at 21:00 UTC:** the top 5 move up and the bottom 5 move down.
- Ineligible players can't be promoted. Missed weeks are settled as inactive (capped at 8).

**AI population:**
- 174 stable AI traders (29 per league), stronger in higher leagues.
- Their trades sit on absolute 12-hour slots since a fixed career start, so every device and every
  launch agrees on past weekly results.
- Only the player's league's AI trade live.

**Without server code (Spark):**
- Each device publishes `leagues/{week}/{league}/{uid}` and streams only its own league-week.
- Real players take seats from AI. Big leagues split into groups by join order.
- Each device settles its own week from the final standings it can see. That's trusted, like
  scoring (#12).

**The all-time board stays:** the owner asked that top performers remain easy to see. It ranks
career rating across all leagues and is read with a one-off request every 5 minutes.

### 15. Copy is always visible, with a reason when blocked
A hidden Copy button looked like a bug. Copy now always shows (except on your own trades). When
blocked, it's disabled and labelled: a lock and the unlocking league for locked stocks, "Not held"
for sells of stocks you don't own, "Run over" when busted.

### 16. Weekly results: Friday notification + state-driven full-screen reveal
The owner wanted a notification at Friday's close and a full-screen result on the next entry,
whatever the entry point.
- **State, not events:** the screen shows while `Account.unseenResult` is set (persisted
  `lastSeenResultWeek`). A one-shot event would be lost if the week settled in the background or
  the process died, and a notification tap, launcher or resume would each need their own wiring.
  It replaces the old `WeekFinished` dialog.
- **Android notification:** a WorkManager one-off job 2 minutes after the close (no exact-alarm
  permission needed; a few minutes of drift is fine). It boots the app graph, waits for the same
  rollover the UI uses, and posts the real outcome. It then queues the next Friday.
- **iOS notification:** iOS doesn't run apps at a chosen time, so it's a repeating local
  notification with generic text. The real result is on the full screen.

### 17. Every stock is tradable in every league
The owner didn't like stocks being locked by league (e.g. TSLA "Unlocks at Platinum"). Gating by
volatility also blocked the names new players most want to trade and made Copy look broken. Leagues
now unlock only **buying power (margin) and max position size**, which already cap risk. This
supersedes the stock-access lever in #5 and the lock reason in #15 (`LOCKED_SYMBOL` is gone).

### 18. Typography holds from 0.85× to 2× font scale
The owner asked for type that works across densities and text sizes. A typography matrix
(`TypographyMatrix`, desktop) renders the main screens at 320–1280dp, 1–3× density and 0.85–2× font
scale, using Android 14's non-linear font curve (large text grows less than body text). It found
clipped balances and prices, words broken mid-word ("Demote/d", "MSF/T") and fixed-height buttons
cutting labels. The rules now:
- **Shrink, don't clip:** big numbers, headlines and badges use `fitting()`, a word-safe auto-size
  that shrinks until nothing overflows *and* every line ends on a word boundary. Compose's own
  step-based auto-size accepts mid-word breaks as a fit.
- **Stack at large text:** at font scale ≥ 1.3, side-by-side rows stack (the ticket header, summary
  rows, Copy under the trade, three-up stat tiles, onboarding's risk options) and the market list
  drops its sparklines.
- **Buttons grow:** minimum heights, not fixed heights.

### 19. Notifications are asked for in context, never on launch
The owner flagged a bare permission prompt as an anti-pattern. The app no longer asks on launch.
- **Onboarding:** after "Join the league", a step explains the one notification the app sends (the
  Friday league result), with a preview of it, before the system prompt. "Not now" skips it. It
  only appears when the system can still ask.
- **Profile → Settings:** a "Weekly result notification" row shows the state. It offers "Turn on" (the
  prompt) or "Settings" when the system will no longer prompt. Existing players get it here.
- **Platforms:** `PlatformNotifications` (Android `AndroidNotifications`, iOS `IosNotifications`)
  sits behind both. Android may prompt twice, then sends people to settings. iOS schedules its Friday
  reminder only once allowed.

### 20. Pinned actions fade into the content
The owner preferred a gradient to a hard border above bottom-anchored buttons, because it shows that
the content continues underneath. `FadingActions` and `PinnedActionsLayout` (`ui/components`) are
the one implementation. They're used by the weekly result screen, the notification step and the
stock page's Buy / Sell bar. The content scrolls underneath with bottom padding equal to the
measured actions height, which grows with the font size.

### 21. League: check every minute, download only what changed
Firebase Spark caps a database at **100 simultaneous connections** (it can't be raised) and **10 GB
of downloads a month**. Exceeding either switches the app off. One open stream per device meant
about 100 concurrent players at most. The owner wanted a 1-minute refresh without showing any less
league data.
- Each device checks `leagueIndex/{week}/{league}` (uid → `updatedAt`, a few bytes per player)
  every minute. It downloads only cards whose time moved, or the whole league-week in one read when
  more than 6 changed. The rest comes from its local copy, so the League tab is unchanged.
- No connection stays open, so the 100-connection cap stops limiting players.
- Publishing is one atomic multi-location `PATCH` (card, league card, index). Trades publish
  immediately; score drift at most every 5 minutes, since every republish costs each groupmate one
  card download.
- Estimate: ~1–3 KB per check including overhead, so 0.5–1 MB per player per trading day. That's
  roughly 300–600 daily players on the free plan. AI traders are computed on-device and cost nothing.
- Prices will not go through Firebase (they'll come from a static feed), keeping its quota for the
  league.

### 22. Real prices and a real-price AI league from one free feed job
The owner asked for real data and maximum free-ness, with no on-device fallbacks.
- **One fetcher, many readers:** a scheduled GitHub Actions job in this repo (it's public, so
  Actions minutes and Pages hosting are free) calls Alpaca a few dozen times per run, however many
  people play. It publishes static JSON to GitHub Pages (~100 GB/month soft limit, no connection
  cap). Prices never go through Firebase, which is kept for the league.
- **The key stays secret:** the Alpaca key exists only in the repo's Actions secrets. Shipping it
  in the app would expose it, and Firebase can't hide data the app can read.
- **Every AI trade is real:** the job runs the AI league on real minute closes. Each trade is
  stamped with the minute it used, and the first run backfills ~3 weeks on real 15-minute bars. The
  app replays AI trades through its own `TradingEngine` and `ScoreEngine`, so AI and humans are
  scored identically.
- **Trickle-in:** a window's AI trades are revealed over the next window
  (`visibleAt = ts + (asOf - windowStart)`), so the feed shows them one by one, in step with the
  15-minute-delayed prices.
- **Alternatives considered:** every phone calling a free API (exposes the key, and free tiers
  allow ~200 calls/min in total); a Cloudflare Worker proxy (another vendor); Firebase Blaze with
  Cloud Functions (needs a card on file). A Mac mini server can later run the same script on time.

### 23. The app runs on the feed alone: no fallbacks, real multiplayer
The owner asked for no on-device AI and no fallbacks (the app requires a connection), AI replaced
by real players as they arrive, and AI trades trickling into the feed.
- **Removed:** the market simulator, Stooq overlay, Alpaca client and in-app Alpaca keys (one price
  source for everyone), the on-device AI generator and rival engine.
- **Prices:** `FeedMarketData` reads the feed every minute. Charts are 1D (15-minute closes) and 1M.
- **AI:** `AiLeague` replays each AI's published, real-price trades through `TradingEngine` and
  scores them like players. Trades are revealed over the window after they happened. Feed items
  are dated when they appear, so the Live feed reads like a live feed on the app's ~15-minute delay.
- **Seats (`LeagueSeating`):** real players in a league-week, ordered by join time then uid, fill
  groups of 30. Only the last group has empty seats, which AI fill in the league's published order.
  Every device computes the same groups, and a joining player takes the next seat from an AI.
- **Offline:** `Connectivity` tracks reachability from the app's own requests. Offline, a banner shows
  over the last data and trading, copying and joining are paused. With nothing loaded, a full-screen
  message explains why. Retries run every 15 seconds.

### 24. Anonymous analytics with Firebase, opt-out in Profile
The owner wanted usage tracked with Firebase.
- Google Analytics for Firebase on Android (free, with no meaningful limits, and separate from the
  database quotas), initialized from build config so there's no google-services.json.
- **Events:** only what happened (`AnalyticsEvent`): the onboarding funnel, the notification choice,
  tabs, stock views, searches, trades (side, league, copied), runs, weekly results, league browsing.
  No names, handles, amounts or symbols.
- **Consent and privacy:** "Share anonymous usage" in Profile → Settings is on by default and can be
  switched off. Nothing is sent before the saved setting loads. Ad IDs, SSAID and ad
  personalization are disabled.
- iOS needs the Firebase iOS SDK added through Xcode, so it logs nothing for now.

### 25. Online/offline comes from the platform, not from requests
Deciding offline from the app's own requests flapped: a single slow request on mobile data showed
"offline", and a real disconnect wasn't noticed until the next check failed. Android's validated
default network (any transport, mobile data included) and iOS's `NWPathMonitor` now decide, and
reconnecting refreshes prices immediately. The request-based fallback, used only on desktop and in
tests, needs 2 failures in a row.

### 26. Score open positions; detect the network only in the foreground
- **Open positions are scored at the current price**, as if sold now. Only sells used to count, so
  ranks barely moved until players sold. The trade-off is that a position held across weeks counts
  its whole gain since purchase.
- **Network detection runs only while the app is on screen.** In Doze and App Standby, Android cuts
  a background app's network and holds back callbacks, so a listener left registered reported
  stale state on return (offline while online, or the reverse). The monitors now start on the UI's
  `ON_START` and re-read the current network, then stop on `ON_STOP`. Going offline must last
  3 seconds, which absorbs the brief unvalidated moment after waking or switching Wi-Fi to mobile
  data. Returning to the app also refreshes prices immediately.

### 27. Handles are unique, reserved on the server
Onboarding used to check a new handle only against the league loaded on the device, so two
players could share a handle. Handles are now reserved at `handles/{handle} = uid`. The rules let
a player take a free handle and require every published card to use a handle its author holds, so
a race between two devices has one winner. The name-based suggestion fills in the closest free
handle (the lowest number added), and the form says whether a typed handle is available. A
profile from before this change that finds its handle taken moves to the closest free one. AI
handles are never offered. Without Firebase config, only AI handles can clash.

### 28. This week's trades outweigh positions carried in
Open positions from earlier weeks keep a player eligible (they count toward the 3 in full), but in
the weekly score they and sells of them weigh `CARRIED_WEIGHT` = 0.5 next to positions opened this
week. Inside the score they have half the say in win rate, profit factor and consistency. Across
players they only half back the score's confidence, so a week coasting on old holdings is pulled
toward the baseline while one with fresh trades isn't. A position added to this week counts as
this week's. The weekly return already counts only this week's price move. The career rating is
unweighted.
