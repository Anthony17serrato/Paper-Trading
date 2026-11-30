# Market + AI feed

Prices and the AI league reach the app as static JSON on this repo's GitHub Pages site, published
by a scheduled job ([`.github/workflows/feed.yml`](../.github/workflows/feed.yml), source in
[`tools/feed`](../tools/feed)). See DECISIONS #22 for why. Everything here is public data. The
Alpaca key lives only in the repo's Actions secrets.

Base URL: `AppConfig.FEED_BASE_URL` (default `https://anthony17serrato.github.io/Paper-Trading`).

## Cadence

The job runs every 15 minutes while the US market is open (plus one run after the close). Each run
covers one **window** `[windowStart, windowEnd)` that ends at the latest complete minute. GitHub may
start runs late, so the app treats the window bounds in the files as the truth, not the clock.

## Files

### `quotes.json`, every run

```json
{
  "v": 1,
  "asOf": 1795813200000,          // publish time (ms)
  "windowStart": 1795812300000,
  "windowEnd": 1795813200000,
  "marketOpen": true,
  "feed": "delayed_sip",          // Alpaca feed the prices came from
  "q": { "AAPL": [229.84, 231.02, 230.10] }   // [price, previousClose, sessionOpen]
}
```

### `bars/{SYMBOL}.json`, every run (symbols with prices)

```json
{ "asOf": 1795813200000,
  "day":   [[1795793400000, 230.1], ...],    // 15-minute closes, latest session
  "month": [[1793145600000, 226.4], ...] }   // daily closes, last ~30 sessions
```

Symbols containing `/` or `.` are written with `-` (e.g. `BRK.B` → `bars/BRK-B.json`).

### `ai/{LEAGUE}.json`, every run (`BRONZE` … `LEGEND`)

```json
{
  "v": 1, "asOf": ..., "windowStart": ..., "windowEnd": ...,
  "traders": [{
    "id": "ai-bronze-03", "name": "Ava Chen", "handle": "avachen12", "emoji": "🦊",
    "shape": 3, "hue": 140.0, "bio": "...", "appetite": "BALANCED",
    "base": { "at": 1790000000000, "cash": 10000.0, "positions": [["AAPL", 5, 221.3]] },
    "trades": [["ai-bronze-03-118", 1795812960000, "AAPL", "BUY", 5, 229.71]],
    "equity": [[1795750000000, 10312.4], ...]
  }]
}
```

- `trades`: `[id, timestamp, symbol, side, quantity, price]`. Every price is the real close of the
  minute the trade is stamped with.
- `base`: the account state before the first retained trade. The file keeps about 60 days of trades.
  The app replays `trades` on top of `base` with the same `TradingEngine` as players, then scores it.
- `equity`: end-of-day equity points (drawdown and the equity chart).
- AI traders stay in their league. They only fill seats real players haven't taken (see below).

### `state/ai.json`

The job's own state (cash, positions, trades and RNG positions per trader). Each run reads the
previously published copy back, so the job needs no database.

## Every AI is scored, holds and trades

The app scores a league week once a trader holds or has sold 3 positions in it, counting positions
carried over from earlier weeks. The AI book works like a player's:

- **Core holdings** (up to `MAX_CORE` = 3): long-term positions held 2–4 weeks with wide targets
  (+12% / −10%, wider for riskier AI), carried across league weeks. Cautious AI make more of their
  positions core.
- **Swing trades** on top: closed within ~3 days, at a 1–4% target or a tight stop. Every AI has
  swing slots, so it keeps trading even while its core holdings sit.
- At least 3 positions open (`MIN_POSITIONS`): one with fewer acts at once to rebuild its book, and
  every AI acts in at least `MIN_ACTIVITY` of windows. So none sits unscored or idle.

Whether a position is core is derived from the trader, symbol and open time, so it needs no extra
state.

## AI get stronger league by league

Each AI's skill comes from its league (`LEAGUE_SKILL`: Bronze −1.0 … Legend 0.8, plus ±0.15 per
trader), and sets:

- **Reading the next minutes:** how often it buys the candidate about to rise rather than the one
  about to fall (`0.5 + 0.4 × skill`), and whether it sells swing trades ahead of a drop (sharp) or at
  the bottom before a rebound (weak). The lookahead is the rest of the window being processed (at
  most ~15 minutes). Players see AI trades 15+ minutes later, so it can't be copied.
- **Discipline:** skilled AI cut losers fast and let winners run. Weak ones take tiny gains and let
  losses run.
- **Sizing** (`LEAGUE_SIZING`): weak AI over-bet, which the score counts as risk.
- **Bronze is deliberately bad** (skill −1, 2.2× sizing): every Bronze AI loses money over a few
  weeks, so a new player who simply holds steady outperforms them.

On the test feed (a daily drift plus minute noise) the average 3-week return climbs from about −13%
(Bronze) to +3% (Legend), and the risk-adjusted score widens the gap. To rebuild the AI league
under new rules, run the **Publish feed** workflow with **reset_ai**.

## Scheduling

The cron in `.github/workflows/feed.yml` only has to start the day. While the market is open, or the
last run still had new bars (just after the close), each run waits for the next quarter-hour mark
(:04, :19, :34, :49) and queues the next run itself. GitHub's scheduler often runs late or skips
runs, and the day's runs don't depend on it. A run skips queuing when another is already lined up,
so there's only ever one chain. GitHub also may not run a schedule last edited by a bot account. If
scheduled runs never appear, make any commit to the workflow from a personal account.

## Trickle-in replay

Trades for a window are published together, but the app reveals each one at

```
trickleStart = max(windowStart, windowEnd - 15 min)
visibleAt    = trade.timestamp + (asOf - trickleStart)   for trades at or after trickleStart
visibleAt    = trade.timestamp                            for older trades
```

So a window's trades play out one by one over the next window. A publish that spans longer (the
first run's three-week backfill, or catching up after missed runs) shows everything but its last
15 minutes at once. Delaying all of it by the whole span would hide the backfill for weeks. Prices are 15-minute delayed too,
so a trade's price matches the price shown at the moment it appears.

## Seats: real players first

A league-week's groups are computed the same way on every device:
1. Real players in the league-week (from `leagueIndex`, including you) are sorted by `joinedAt`,
   then uid, and chunked into groups of 30.
2. Only the last group can have empty seats, and AI fill them in the league's published order.
3. A real player joining mid-week takes a seat from the last AI.
