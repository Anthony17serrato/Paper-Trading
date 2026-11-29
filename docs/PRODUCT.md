# Product

## Vision

Make learning to trade feel like a game. Players practise with paper money on real stocks and
compete in a league that rewards **skill with discipline**: good, well-sized trades, not lucky
all-in bets. Watching what the best traders do, live, is part of the fun.

**Platforms:** Android and iOS from one Kotlin Multiplatform codebase, with a beautiful, adaptive
Material 3 Expressive UI.

## Core loop

**How am I doing → trade → who's winning.** That loop *is* the navigation:

| Tab | Job |
| --- | --- |
| **Home** | Money (equity, chart, buying power), rank + the trading power it unlocks + progress to the next unlock, holdings. Avatar → Profile. |
| **Trade** | Search any stock, see live prices, open a stock (chart, position, league trades in it), buy/sell. |
| **League** | Rankings (podium + table) and Live trades (every fill, stamped with the trader's rank), with Copy. |

**Profile:** score breakdown, career/runs, live market data connection, theme, "How it works".

## Owner requirements (in the order they were given)

1. Ranked paper-trading app: user profiles and a leaderboard of the best traders with a **risk/reward
   score from historical trade performance**. Beautiful, adaptive, Material 3 Expressive, KMP for
   Android + iOS.
2. **See ranked trades live from top traders.** → Live feed, rank-stamped, with Copy trading.
3. **Make it a game:**
   - Everyone starts with the same amount: **$10,000**.
   - A player can **restart** if they don't like where a run is heading.
   - **Rise through ranks with good trades to unlock more trading power.**
4. Unlocked spending power is **borrowed buying power (margin)**, confirmed over cash grants.
5. Pre-seeded **AI profiles** are welcome. **Once real users arrive, AI ranked above real users
   should be deleted**, and AI must be **clearly labelled**.
6. **Simplify** the design, tabs and feature set ("as a senior staff designer").
7. Search was weak (couldn't find NVIDIA) → **real live market data**.
8. Use **Firebase free-tier APIs as the backend**.
9. Search still failed without setup ("Take-two") → **search every US stock with no keys**, with free
   delayed prices (chosen over simulated prices or keeping keys required).
10. **Duolingo-style weekly leagues:** be placed with similar performers, move up and down named
    leagues every week (Friday after the close), and browse other leagues. Chosen: **leagues
    replace tiers** (one ladder; your league unlocks trading power) and a **risk-adjusted weekly
    score** (over weekly return %).
11. Keep **all-time top performers** easy to see alongside the leagues.
12. Copy looked broken when it disappeared. **Always show Copy, and explain when it's unavailable**
    (locked league, or a sell of a stock you don't own).
13. **Weekly results:** a notification when the market closes on Friday, and a beautiful,
    expressive **full-screen result** on the next app entry, whatever the entry point.
14. **No stocks locked by league.** Every stock is tradable from Bronze; leagues unlock only
    buying power and position size.
15. **Explain before asking for notifications:** an onboarding step (and a Profile setting) says
    the only notification is the Friday result, before any system prompt.
16. **Real data only:** real prices and a real-price AI league from one free feed. No simulated or
    offline fallbacks; the app says when it's offline. Leagues are truly multiplayer: real players
    take seats, and AI only fill the empty ones.

## Game rules (summary)

Details and exact numbers are in the README ("Game rules", "The risk/reward score") and in code:
`Progression.kt`, `ScoreEngine.kt`.

- **Runs:** start at $10,000 and Bronze. Start a new run anytime; past runs go to the career.
- **Score:** Reward (return, win rate, profit factor), Risk (drawdown, position sizing, dispersion)
  and Consistency (SQN) combine into a 0–1000 risk-adjusted score.
  - The **weekly score** applies it to this week's trades, once 3 are closed.
  - The **career rating** applies it to the whole run and drives the all-time board.
- **Leagues:** Bronze, Silver, Gold, Platinum, Diamond, Legend. Groups of 30; the top 5 move up and
  the bottom 5 move down every Friday at 21:00 UTC.
- **Unlocks by current league:** buying power 1×→4× (margin), and max position 25%→150%. Every
  stock is tradable in every league. Demotion removes the extra power again.
- **Margin call** when leveraged exposure breaches maintenance (sells the largest positions).
  **Bust** below 20% of the starting balance ends the run.
- **AI:** labelled everywhere. Once **10 real players have finished placement**, any AI ranked above a
  placed real player is retired permanently.

## Design principles

- **One job per screen.** No dashboards of every metric; show detail one tap away.
- **Expressive, not busy:** shape morphs, wavy progress and emphasised type carry personality;
  density stays low.
- **Explain the game in place:**
  - Home says where you stand ("Promotion zone: on track for Gold", countdown to Friday) and what
    the next league unlocks.
  - Disabled Copy buttons say why ("Not held", "Run over").
- **Honest data:** prices are real (labelled 15-minute delayed), every AI trade happened at a real price,
  and AI is labelled as AI.

## Status

| Area | State |
| --- | --- |
| Android | Builds (AGP 9.4.1, SDK 37); debug APK shared for testing. |
| iOS | Code and Xcode project written; **not yet built** (needs a Mac). |
| Search | All ≈4,400 listed US stocks bundled; punctuation-insensitive matching (tested). |
| Real prices + AI league (feed) | Live: the job publishes to GitHub Pages every 15 minutes in market hours (first run verified). The app reads it; tests use a mock feed. **Needs a check on a device against the live feed.** |
| Weekly result notification | Android: WorkManager job after Friday's close, built but **not yet seen firing on a device**. iOS: repeating local notification, unbuilt. |
| Online league (Firebase) | Implemented and verified end-to-end on the emulators; **needs the owner's Firebase project config** (`FIREBASE_API_KEY`, `FIREBASE_DATABASE_URL`). |

## Open questions / next steps

- **Anti-cheat:** the Spark plan has no server code, so scores are computed on-device and trusted.
  Moving scoring and validation to Cloud Functions needs the Blaze plan.
- **Market data licensing:** check Alpaca's terms on showing its data to other people before a
  public launch.
- **Scheduler:** GitHub may start scheduled runs late. The Mac mini could run the feed job from
  `cron` on time, and later host the league.
- **Accounts:** anonymous auth ties a player to a device. Add account linking (Google/Apple
  sign-in) to move between devices.
- **Seasons:** periodic league resets with rewards; weekly leagues; friends leagues.
- **Orders:** limit/stop orders, fractional shares, short selling.
- **Release:** signing configs, store listings, CI (build + tests + emulator test).
