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
  │  TradingRepository   LeaderboardRepository   RivalTradingEngine
  │  MarketDataHub ─┬─ AlpacaMarketData (live)        OnlineLeague (Firebase)
  │                 └─ MarketSimulator (offline)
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
| `MarketDataHub` | The app's single `MarketDataSource`. It switches between `AlpacaMarketData` and `DelayedMarketData` whenever the Alpaca keys in settings change. It also exposes `status`, `search` and `track` (adds searched symbols and persists them to the watchlist). |
| `AlpacaMarketData` | Bootstrap: 60 days of daily bars (1M chart + measured volatility), 5 days of 5-minute bars (latest session = 1D chart), snapshots. Then polls snapshots every 3s, appends a history point per minute, and checks the market clock every 5 min. Search uses the asset list (listed exchanges). |
| `MarketSimulator` | Offline GBM with a persistent AR(1) momentum term over `StockCatalog`'s real companies. Any directory stock can be `track`ed and is seeded from its reference price. |
| `DelayedMarketData` | Default (no keys): overlays Stooq's free delayed quotes and daily closes on the simulator, stock by stock, with backoff when Stooq fails. Status `Delayed` while any real price is in use. |
| `SymbolDirectory` / `SymbolSearch` | Bundled ≈4,400 US listings; ranked, punctuation-insensitive matching (exact ticker → ticker prefix → name prefix → word → contains). |
| `RivalTradingEngine` | AI league: every 0.6–2s one rival acts. Activity is weighted by riskiness and skill. Take-profit / stop-loss / time-out exits; skilled rivals pick by momentum. |
| `CompetitorGenerator` | 174 stable AI (29 per league, stronger higher up). Histories sit on absolute 12-hour slots since a fixed career start, so all devices agree on past results. |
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
settings { dynamicColor, themeMode, alpacaKeyId, alpacaSecret, watchlist[] },
retiredAiIds[], firebaseSession { uid, refreshToken }
```

New fields must have defaults; decoding ignores unknown keys.

## Firebase data model

```
/leagues/{week}/{league}/{uid}: same card, written each week to the league it's in (checked per league-week)
/leagueIndex/{week}/{league}/{uid}: the card's updatedAt (the tiny node each device checks every minute)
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
validated; `.indexOn: rating` supports the top-100 query.

## Threading and lifecycle

- Repositories expose `StateFlow`s. The UI collects them with `collectAsState`.
- `MutableStateFlow.update` lambdas must stay pure (they can retry). Collect side effects, then
  emit them after the update.
- Streams reconnect with exponential backoff (1s → 60s) and refresh the auth token on
  `auth_revoked`.

## Testing strategy

| Kind | Where | Notes |
| --- | --- | --- |
| Domain rules | `commonTest` | Trading, scoring, progression, league policy, formatting, simulator. |
| Live AI league | `LiveLeagueTest` | Books stay consistent; skilled rivals out-earn unskilled ones (so the momentum edge is real). |
| Market data | `MarketDataTest` | Alpaca client and source against Ktor `MockEngine` (documented response shapes); search ranking. |
| Persistence | `StateStoreTest` | Round-trips via a temporary directory. |
| Backend | `OnlineLeagueEmulatorTest` (desktop) | Two "devices" against the Auth + Database emulators with the real rules. Gated by `FIREBASE_EMULATOR_HOST`. |
| Visual | `Screenshots` (desktop) | Renders the real app headlessly with `ImageComposeScene`. Gated by `SCREENSHOTS=1`. |
