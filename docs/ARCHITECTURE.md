# Architecture

## Modules

| Module | Role |
| --- | --- |
| `composeApp` | Kotlin Multiplatform library with all shared logic and UI. Targets: `android` (via `com.android.kotlin.multiplatform.library`), `iosArm64`, `iosSimulatorArm64` (static framework `ComposeApp`), `jvm("desktop")` for preview and tests. |
| `androidApp` | Android application: `MainActivity` (edge-to-edge, hosts `App`, asks for notifications), `WeeklyResultNotifier`/`WeeklyResultWorker`, manifest (INTERNET, POST_NOTIFICATIONS), resources and launcher icon. |
| `iosApp` | Xcode project: SwiftUI `ContentView` hosting `MainViewControllerKt.MainViewController()`. |

## Layers

```
ui/  (Compose, Material 3 Expressive)
  │  collects StateFlows, calls repository methods
  ▼
data/  repositories & sources (coroutines, StateFlow)
  │  TradingRepository   LeaderboardRepository   Connectivity
  │  FeedMarketData ─┐                             OnlineLeague (Firebase)
  │  AiLeague ───────┴─ FeedClient ── static feed on GitHub Pages (docs/FEED.md)
  ▼
domain/  pure Kotlin rules (no I/O)
     TradingEngine   ScoreEngine   Progression   Models
```

`AppGraph` is a process-wide singleton (manual DI) created by each platform entry point with a
storage directory. It survives Android configuration changes, so the market and AI keep running.
All background work runs in one `SupervisorJob` scope on `Dispatchers.Default`.

## Key components

| Component | Responsibility |
| --- | --- |
| `TradingEngine` | Executes market orders against an `Account` (cash, positions, average cost, realised P&L). Optional `OrderLimits`: `equity × leverage − market value` buying power, max position. |
| `ScoreEngine` | `PerformanceStats` (return, max drawdown, win rate, profit factor, SQN, exposure, trade volatility) → `RiskRewardScore` (reward, risk, consistency, 0–1000 rating, tier, risk profile, placement confidence). |
| `LeagueCalendar` / `LeagueRules` / `WeeklyScoring` / `LeagueStandings` | Weeks ending Friday 21:00 UTC, group size and promotion/demotion zones, the weekly score (eligible from 3 closed trades), group ranking. |
| `Progression` | Game layer: `$10,000` start, `TradingPower` per league (leverage, max position), buying power, promotion, margin call, bust, `newRun` (archives a `RunSummary`). |
| `TradingRepository` | Owns `PersistedState` (account, settings, retired AI ids, Firebase session). Places orders with limits, samples equity every 10s, enforces rules every 2s (bust → margin call → promotion), and emits `GameEvent`s and the user's `TradeEvent`s. Persists with a 300 ms debounce. |
| `StateStore` | Atomic JSON file (`paper_trading_state.json`) via kotlinx-io + kotlinx.serialization. |
| `FeedMarketData` | The app's single `MarketDataSource`: reads `quotes.json` every minute (15 s while unreachable) and the chart bars for the catalog, watchlist, holdings and the stock being viewed. Change is against the previous close. Status `Delayed(marketOpen, asOf)` or `Error`. |
| `SymbolDirectory` / `SymbolSearch` | Bundled ≈4,400 US listings; ranked, punctuation-insensitive matching (exact ticker → ticker prefix → name prefix → word → contains). |
| `AiLeague` | The AI league from the feed. Replays each AI's published trades through `TradingEngine`, so they're scored like players. Reveals a window's trades over the next window (`visibleAt = ts + (asOf - windowStart)`) and emits them for the live feed. `leagueAt(league, cutoff)` gives the standings at a week's close. |
| `Connectivity` | Online/offline from the platform's network status (`AndroidNetworkMonitor`: a validated default network, whether Wi-Fi, mobile data or VPN; `IosNetworkMonitor`: `NWPathMonitor`). It listens only while the app is in the foreground (started and stopped from `App`'s lifecycle) and re-reads the network on return. Coming back online is instant; going offline must last 3 s. Returning to the app or reconnecting refreshes prices at once. Without a monitor (desktop, tests): offline after 2 failed requests in a row. The UI shows a banner and pauses trading, copying and joining. |
| `LeaderboardRepository` | Three views. **`myGroup`**: you, real players in your league-week and AI filling the seats, ranked by weekly score with zones. **`entries`**: the all-time board by career rating. **`browse(league)`**: another league's group. It also settles weeks at Friday's close (`completeWeeks`), builds the live feed and publishes your cards (all-time and league-week). |
| `OnlineLeague` | Firebase: anonymous `FirebaseAuth` (REST, persisted refresh token) and `RealtimeDatabase` (REST). Checks its league-week every minute: reads the `leagueIndex` change index, then downloads only changed cards. No connection stays open. The all-time board (top 100 by rating) is a one-off read every 5 minutes. |

## Data flows

**Price tick → ranking.** The market source updates `quotes`. `LeaderboardRepository` samples
quotes, rivals, the account and online players every 2s, marks everyone to market, scores them and
sorts. The UI collects `entries`.

**User trade.** `TradeSheet` → `TradingRepository.placeOrder` → `TradingEngine.execute(limits)` →
state update → equity point → `TradeEvent` → feed item. `enforceRules` may then promote (dialog).
`LeaderboardRepository` publishes the updated card to Firebase.

**Week rollover.** Every 30s the leaderboard checks the calendar. When the week has turned, it
rebuilds the final group for the account's week: AI regenerated at the week's end, real players
fetched for that week, and your trades in the window. It ranks the group, then applies the outcome
(`TradingRepository.completeWeeks`), which emits `GameEvent.WeekFinished`.

**Weekly result.** `Account.unseenResult` is the newest `leagueHistory` entry after
`lastSeenResultWeek`. While it is set, `App` overlays `WeeklyResultScreen` on everything, so it
appears on any entry (launcher, notification, resume, after process death). Dismissing calls
`markResultSeen`. Android: `WeeklyResultWorker` (WorkManager, `androidApp`) runs 2 minutes after
the close, waits for the rollover via `AppGraph.awaitUnseenWeeklyResult`, posts the result and
queues next Friday. The permission is asked only from onboarding's explainer step or Profile,
through `PlatformNotifications` (`AndroidNotifications` / `IosNotifications`). A debug-only Profile card (`PlatformDebug` → `LocalDebugActions`) previews
the screen and posts sample notifications. iOS: a repeating `UNCalendarNotificationTrigger` (Friday 21:02 UTC) with
generic text.

**Online.** Device A publishes with one atomic multi-location `PATCH`: `players/{uid}`,
`leagues/{week}/{league}/{uid}` and `leagueIndex/{week}/{league}/{uid} = updatedAt`. Device B's
minute check reads `leagueIndex/{week}/{league}`, sees A's time moved, and downloads A's card.
That updates `OnlineLeague.leaguePlayers` (re-rank) and emits `newTrades` (feed). Cards republish
immediately after a trade, and otherwise at most every 5 minutes as scores drift.

## Persistence schema (`PersistedState`)

```
version, account { profile, startingBalance, cash, positions[], trades[], equityHistory[],
                   runNumber, runStartedAt, league, leagueWeek, weekStartEquity, peakTier,
                   leagueHistory[LeagueResult], lastSeenResultWeek, busted, pastRuns[RunSummary] },
settings { dynamicColor, themeMode, watchlist[] },
retiredAiIds[], firebaseSession { uid, refreshToken }
```

New fields must have defaults; decoding ignores unknown keys.

## Firebase data model

```
/leagues/{week}/{league}/{uid}: same card, written each week to the league it's in (checked per league-week)
/leagueIndex/{week}/{league}/{uid}: the card's updatedAt (the tiny node each device checks every minute)
/handles/{handle}: uid (handle reservations: first come, first served)
/players/{uid}: {
  displayName, handle, emoji, shape, hue, bio,
  rating, reward, risk, consistency, tier, closedTrades, totalTrades,
  totalReturn, maxDrawdown, winRate, equity, startingBalance, runNumber,
  createdAt, updatedAt, week, weeklyScore, weeklyReturn, weeklyClosed, joinedAt,
  trades: [ { id, symbol, side, qty, price, ts, pnl, cost, pv } ]   // last 5
}
```

Rules ([firebase/database.rules.json](../firebase/database.rules.json)): reads need auth; a player
may write only `/players/{their uid}`; field types, ranges, handle format and the 5-trade cap are
validated; `.indexOn: rating` supports the top-100 query. Handles are unique: a player can write
`/handles/{h}` only while it's free (or already theirs) and free only their own, and a card is
accepted only with a handle its author holds. Onboarding reads `/handles` by key prefix to fill in
the closest free handle (`alex` → `alex2`), and reserves it before creating the profile. AI handles
are never offered.

## Threading and lifecycle

- Repositories expose `StateFlow`s. The UI collects them with `collectAsState`.
- `MutableStateFlow.update` lambdas must stay pure (they can retry). Collect side effects, then
  emit them after the update.
- Streams reconnect with exponential backoff (1s → 60s) and refresh the auth token on
  `auth_revoked`.

## Testing strategy

| Kind | Where | Notes |
| --- | --- | --- |
| Domain rules | `commonTest` | Trading, scoring, progression, league policy and seating, formatting. |
| Feed | `FeedTest` | Feed parsing, prices and charts, offline detection, AI trickle-in and week-close standings against Ktor `MockEngine`. The job itself: `tools/feed/tests`. |
| Persistence | `StateStoreTest` | Round-trips via a temporary directory. |
| Backend | `OnlineLeagueEmulatorTest` (desktop) | Two "devices" against the Auth + Database emulators with the real rules. Gated by `FIREBASE_EMULATOR_HOST`. |
| Visual | `Screenshots` (desktop) | Renders the real app headlessly with `ImageComposeScene`. Gated by `SCREENSHOTS=1`. |
