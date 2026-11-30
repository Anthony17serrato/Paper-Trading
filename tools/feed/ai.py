"""The AI league: 29 persistent AI traders per league, trading on real prices.

Every AI decision uses a real minute close inside the run's window, and the trade is stamped with
that minute. The app replays these trades with the same TradingEngine as players and scores them
with the same ScoreEngine, so AI and humans are ranked identically.
"""
import random

LEAGUES = ["BRONZE", "SILVER", "GOLD", "PLATINUM", "DIAMOND", "LEGEND"]
AI_PER_LEAGUE = 29
STARTING_BALANCE = 10_000.0
RETAIN_MS = 60 * 24 * 3_600_000  # Trades kept in the published file (older ones fold into `base`).
DAY_MS = 24 * 3_600_000
MAX_HOLD_MS = 3 * DAY_MS  # Swing positions are closed after ~3 days whatever the P&L.
# Core positions are long-term holdings carried across league weeks, like most players' portfolios:
# wide targets, held 2–4 weeks. Cautious AI make more of their positions core.
CORE_HOLD_MS = (14 * DAY_MS, 28 * DAY_MS)
CORE_TAKE, CORE_STOP = 0.12, 0.10
MAX_CORE = 3  # At most this many core holdings (enough to stay scored); the rest turns over as swing trades.
# The app scores a week once a trader holds or has sold 3 positions in it. Every AI keeps at least
# this many open, so none sits unscored, however cautious: cautious ones just size them smaller.
MIN_POSITIONS = 3
MIN_ACTIVITY = 0.12  # Floor on the chance of acting in a window, so every AI trades most days.

# Skill by league, -1 (hopeless) to 1 (sharp), plus a little per-trader spread. It sets how often an
# AI picks the stock that's about to rise, times exits well, cuts losers and sizes sensibly, so
# Bronze AI are easy to beat and Legend AI are hard to. Edge comes from the rest of the window
# being processed (at most ~15 minutes ahead): players see AI trades 15+ minutes later, so it
# can't be copied.
LEAGUE_SKILL = {"BRONZE": -0.75, "SILVER": -0.4, "GOLD": -0.05, "PLATINUM": 0.3, "DIAMOND": 0.55, "LEGEND": 0.8}
SKILL_SPREAD = 0.15
# Position size multiplier: weaker AI over-bet (which the score counts as risk).
LEAGUE_SIZING = {"BRONZE": 1.7, "SILVER": 1.4, "GOLD": 1.1, "PLATINUM": 0.9, "DIAMOND": 0.75, "LEGEND": 0.6}


def skill_of(trader):
    """The trader's skill: its league's, plus a fixed per-trader spread."""
    spread = random.Random(f"skill:{trader['id']}").uniform(-SKILL_SPREAD, SKILL_SPREAD)
    return max(-1.0, min(1.0, LEAGUE_SKILL[trader["league"]] + spread))

# Liquid names the AI trade (a subset of the app's catalog, all with plenty of minute bars).
UNIVERSE = [
    "AAPL", "MSFT", "NVDA", "GOOGL", "AMZN", "META", "TSLA", "AMD", "AVGO", "ORCL", "CRM", "ADBE", "NFLX", "INTC",
    "PLTR", "UBER", "SHOP", "COIN", "LLY", "UNH", "JNJ", "PFE", "ABBV", "MRNA", "XOM", "CVX", "NEE", "ENPH", "JPM",
    "BAC", "GS", "V", "MA", "PYPL", "WMT", "COST", "KO", "MCD", "NKE", "DIS", "SBUX", "HD", "BA", "CAT", "GE", "LMT",
    "UPS", "SPY", "QQQ", "IWM", "ARKK",
]

HANDCRAFTED = [
    ("Ava Chen", "avaquant", "🦊", "Mean reversion maximalist.", 0.35),
    ("Marcus Webb", "thetamarcus", "🐺", "Small size, high conviction.", 0.45),
    ("Priya Nair", "priyaprofits", "🦋", "Momentum and patience.", 0.3),
    ("Leo Martins", "leoleverage", "🦁", "Go big or go home.", 0.95),
    ("Sofia Rossi", "sofiaswing", "🐬", "Swing trader. Coffee first.", 0.5),
    ("Kenji Sato", "kenjicharts", "🐉", "Charts don't lie (often).", 0.55),
    ("Amara Okafor", "amaraalpha", "🦒", "Hunting asymmetric bets.", 0.7),
    ("Noah Fischer", "noahfills", "🐻", "Slow and steady compounding.", 0.1),
    ("Isla Novak", "islaindex", "🐧", "Diversify everything.", 0.15),
    ("Diego Alvarez", "diegodips", "🐯", "Buying every dip since forever.", 0.6),
    ("Hana Kim", "hanahedge", "🦉", "Risk first, returns second.", 0.05),
    ("Omar Haddad", "omaroptions", "🦅", "Volatility is opportunity.", 0.8),
    ("Freya Lund", "freyafundamentals", "🦌", "Valuation nerd.", 0.25),
    ("Mateo Silva", "mateomomentum", "🐆", "Trend is my friend.", 0.65),
    ("Zara Patel", "zaraz", "🦄", "Quant by day, DJ by night.", 0.5),
    ("Elias Berg", "eliasbreakout", "🐙", "Breakouts only.", 0.7),
    ("Chloe Dubois", "chloecandles", "🐝", "Candlestick whisperer.", 0.55),
    ("Yusuf Demir", "yusufyield", "🐢", "Dividends and discipline.", 0.12),
    ("Maya Johnson", "mayamacro", "🦜", "Macro tourist.", 0.45),
    ("Tomas Horvat", "tomastape", "🦈", "Reading the tape.", 0.4),
    ("Nia Mensah", "niamoves", "🐼", "Small caps, big dreams.", 0.85),
    ("Arjun Rao", "arjunarb", "🦓", "Spreads and stat-arb.", 0.2),
    ("Lena Vogel", "lenalongterm", "🐨", "Holding through the noise.", 0.2),
    ("Kai Nakamura", "kaiyolo", "🚀", "YOLO, responsibly.", 1.0),
    ("Rosa Ortega", "rosarisk", "🌵", "Position sizing is everything.", 0.15),
    ("Felix Grant", "felixflow", "🐳", "Following the flow.", 0.5),
    ("Ines Costa", "inescompounder", "🌻", "Compounding quietly.", 0.1),
    ("Samir Aziz", "samirscalps", "⚡", "Scalping the open.", 0.75),
    ("Mila Petrov", "milavalue", "🍀", "Deep value, deep patience.", 0.3),
    ("Jonah Price", "jonahgamma", "🎯", "Precision entries.", 0.4),
]
FIRST = ["Liam", "Olivia", "Ethan", "Mia", "Lucas", "Aria", "Mason", "Layla", "Theo", "Nora", "Ravi", "Elena", "Jonas",
         "Sara", "Tariq", "Yuki", "Bruno", "Clara", "Andre", "Leila", "Owen", "Ivy", "Hugo", "Zoe", "Kofi", "Anya",
         "Mateus", "Grace", "Dev", "Lucia", "Finn", "Maya", "Rohan", "Elsa", "Caleb", "Nadia", "Pablo", "Ruby", "Seth",
         "Tara"]
LAST = ["Shaw", "Ibarra", "Kowalski", "Mendes", "Okoro", "Lindqvist", "Park", "Rahman", "Bauer", "Costa", "Dahl",
        "Ferreira", "Grant", "Hughes", "Iyer", "Jensen", "Keller", "Lopez", "Moreau", "Nakamura", "Olsen", "Petrov",
        "Quinn", "Rossi", "Silva", "Tanaka", "Ueda", "Varga", "Walsh", "Young", "Zhou", "Adler", "Becker", "Chopra",
        "Duarte", "Engel"]
BIOS = ["Trend follower.", "Buy the rumor, sell the news.", "Risk first.", "Earnings season enjoyer.",
        "Patient capital.", "Momentum or nothing.", "Value with a catalyst.", "Small size, many shots.",
        "Charts and coffee.", "Index plus a little spice."]
EMOJIS = ["🦊", "🐺", "🦋", "🦁", "🐬", "🐉", "🦒", "🐻", "🐧", "🐯", "🦉", "🦅", "🦌", "🐆", "🦄", "🐙", "🐝", "🐢",
          "🦜", "🦈", "🐼", "🦓", "🐨", "🚀", "🌵", "🐳", "🌻", "⚡", "🍀", "🎯", "🦔", "🐸", "🦩", "🐞", "🌊", "🔥",
          "🌙", "⭐", "🍄", "🦭"]


def create_traders(seed=7):
    """The fixed AI roster: 29 per league, stronger higher up. Deterministic for a given seed."""
    traders = []
    for index in range(AI_PER_LEAGUE * len(LEAGUES)):
        rnd = random.Random(seed * 7_919 + index * 104_729)
        league = index // AI_PER_LEAGUE
        slot = index % AI_PER_LEAGUE
        hand = league * 5 + slot // 6
        if slot % 6 == 0 and hand < len(HANDCRAFTED):
            name, handle, emoji, bio, risk = HANDCRAFTED[hand]
        else:
            first, last = FIRST[(index * 7 + 3) % len(FIRST)], LAST[(index * 11 + league * 5) % len(LAST)]
            name = f"{first} {last}"
            handle = "".join(c for c in (first + last).lower() if "a" <= c <= "z")[:16] + str(index % 97)
            emoji, bio, risk = EMOJIS[index % len(EMOJIS)], BIOS[index % len(BIOS)], rnd.random()
        riskiness = min(1.0, max(0.0, risk + (rnd.random() - 0.5) * 0.2))
        traders.append({
            "id": f"ai-{LEAGUES[league].lower()}-{slot:02d}",
            "league": LEAGUES[league],
            "name": name, "handle": handle, "emoji": emoji, "shape": index, "hue": float((index * 47) % 360), "bio": bio,
            "appetite": "CONSERVATIVE" if riskiness < 0.33 else "BALANCED" if riskiness < 0.66 else "AGGRESSIVE",
            "riskiness": round(riskiness, 4),
            # Chance of acting in a 15-minute window.
            "activity": round(0.05 + riskiness * 0.12 + rnd.random() * 0.05, 4),
            "cash": STARTING_BALANCE, "positions": {},  # symbol -> [quantity, average cost, opened at]
            "trades": [], "equity": [], "counter": 0,
            "base": {"at": 0, "cash": STARTING_BALANCE, "positions": []},
        })
    return traders


def equity(trader, prices):
    return trader["cash"] + sum(q * prices.get(s, cost) for s, (q, cost, _) in trader["positions"].items())


def _execute(trader, ts, symbol, side, quantity, price):
    """Same accounting as the app's TradingEngine without limits (cash-only, long-only)."""
    positions = trader["positions"]
    if side == "BUY":
        cost = quantity * price
        if quantity < 1 or cost > trader["cash"] + 1e-9:
            return None
        held = positions.get(symbol)
        if held:
            q, avg, opened = held
            positions[symbol] = [q + quantity, (q * avg + cost) / (q + quantity), opened]
        else:
            positions[symbol] = [quantity, price, ts]
        trader["cash"] -= cost
    else:
        held = positions.get(symbol)
        if not held or quantity > held[0]:
            return None
        trader["cash"] += quantity * price
        if quantity == held[0]:
            del positions[symbol]
        else:
            positions[symbol] = [held[0] - quantity, held[1], held[2]]
    trader["counter"] += 1
    trade = [f"{trader['id']}-{trader['counter']}", ts, symbol, side, quantity, round(price, 4)]
    trader["trades"].append(trade)
    return trade


def step(trader, window_start, minute_bars, prices, ahead=None):
    """
    Lets one AI act within [window_start, window_end): at random real minutes it takes profit,
    cuts losses or opens a new position. minute_bars: symbol -> [(ts, close)] for the window;
    ahead: the next window's bars when already known (backfill), for the same lookahead live runs
    get from the rest of the window. Deterministic for a given trader and window. Returns the trades.
    """
    rnd = random.Random(f"{trader['id']}:{window_start}")
    minutes = sorted({ts for rows in minute_bars.values() for ts, _ in rows})
    if not minutes:
        return []
    made = []
    actions = sorted(rnd.sample(minutes, k=min(len(minutes), 2)))
    activity = max(trader["activity"], MIN_ACTIVITY)
    for ts in actions:
        # Below the minimum number of positions an AI always acts, to build its book back up.
        if len(trader["positions"]) >= MIN_POSITIONS and rnd.random() > activity * 2:
            continue
        close_at = {s: c for s, rows in minute_bars.items() for t, c in rows if t == ts}
        trade = _decide(trader, rnd, ts, close_at, minute_bars, ahead or {})
        if trade:
            made.append(trade)
    return made


def _core_symbols(trader):
    """
    The trader's long-term core holdings: its oldest positions whose open drew "core" (cautious AI
    draw it more often), at most [MAX_CORE]. Derived from the positions alone, so it needs no extra
    state and every run agrees.
    """
    share = 0.65 - trader["riskiness"] * 0.4
    drawn = [s for s, (_, _, opened) in sorted(trader["positions"].items(), key=lambda p: (p[1][2], p[0]))
             if random.Random(f"{trader['id']}:{s}:{opened}").random() < share]
    return set(drawn[:MAX_CORE])


def _style(trader, symbol, opened, core_symbols):
    """Whether a position is core, and how long it may be held."""
    if symbol not in core_symbols:
        return False, MAX_HOLD_MS
    return True, random.Random(f"{trader['id']}:{symbol}:{opened}:hold").randint(*CORE_HOLD_MS)


def _future(symbol, ts, minute_bars, ahead, price):
    """Return from [price] at [ts] to the last known close after it (rest of the window, or the next)."""
    later = [c for t, c in minute_bars.get(symbol, []) if t > ts] + [c for _, c in ahead.get(symbol, [])]
    return later[-1] / price - 1 if later and price > 0 else 0.0


def _decide(trader, rnd, ts, close_at, minute_bars, ahead):
    risk, skill = trader["riskiness"], skill_of(trader)
    disciplined = skill > 0.2
    # Chance of reading the next minutes right (Bronze mostly wrong, Legend mostly right).
    reads_right = 0.5 + 0.4 * skill
    # 1) Manage open positions on this minute's real price.
    core_symbols = _core_symbols(trader)
    for symbol, (quantity, avg, opened) in list(trader["positions"].items()):
        price = close_at.get(symbol)
        if price is None:
            continue
        pnl = price / avg - 1
        core, hold = _style(trader, symbol, opened, core_symbols)
        if core:
            take, stop = CORE_TAKE + risk * 0.08, CORE_STOP + risk * 0.05
        elif disciplined:
            # Cut losers fast, let winners run.
            take, stop = 0.015 + risk * 0.03 + skill * 0.01, 0.008 + risk * 0.01
        else:
            # The classic beginner: grab small gains, let losses run.
            take, stop = 0.004 + risk * 0.006, 0.04 + risk * 0.06 - skill * 0.02
        if pnl >= take or pnl <= -stop or ts - opened > hold:
            return _execute(trader, ts, symbol, "SELL", quantity, price)
        # Timing (swing trades): sharp AI sell ahead of a drop; weak ones sell the bottom before a rebound.
        if not core and rnd.random() < abs(skill) * 0.3:
            future = _future(symbol, ts, minute_bars, ahead, price)
            if skill > 0 and future < -0.002 and pnl > -stop / 2:
                return _execute(trader, ts, symbol, "SELL", quantity, price)
            if skill < 0 and future > 0.002 and pnl < 0:
                return _execute(trader, ts, symbol, "SELL", quantity, price)
    # 2) Out of cash (over-betting does that): free some by selling the oldest position.
    total = trader["cash"] + sum(q * close_at.get(s, c) for s, (q, c, _) in trader["positions"].items())
    if trader["cash"] < total * 0.03:
        priced = [(o, s) for s, (_, _, o) in trader["positions"].items() if s in close_at]
        if priced:
            symbol = min(priced)[1]
            return _execute(trader, ts, symbol, "SELL", trader["positions"][symbol][0], close_at[symbol])
    # 3) Open a new position: always while below the minimum, else maybe (riskier AI hold more).
    held = len(trader["positions"])
    # Swing slots come on top of core holdings, so every AI keeps trading.
    swing = held - len(core_symbols)
    if swing >= 2 + int(risk * 2) or (held >= MIN_POSITIONS and rnd.random() > 0.55 + risk * 0.4):
        return None
    candidates = [s for s in close_at if s not in trader["positions"]]
    if not candidates:
        return None
    rnd.shuffle(candidates)
    candidates = candidates[:4]
    # Pick the stock about to rise (read right) or the one about to fall (read wrong).
    future = {s: _future(s, ts, minute_bars, ahead, close_at[s]) for s in candidates}
    pick = max(candidates, key=future.get) if rnd.random() < reads_right else min(candidates, key=future.get)
    price = close_at[pick]
    # Cautious AI spread smaller positions; aggressive ones concentrate.
    fraction = (0.05 + risk * 0.30) * (0.6 + 0.8 * rnd.random()) * LEAGUE_SIZING[trader["league"]]
    quantity = int(min(total * fraction, trader["cash"] * 0.98) / price)
    return _execute(trader, ts, pick, "BUY", quantity, price) if quantity >= 1 else None


def record_equity(trader, ts, prices, day_ms=24 * 3_600_000):
    """One equity point per UTC day (the latest of the day wins)."""
    value = round(equity(trader, prices), 2)
    points = trader["equity"]
    if points and points[-1][0] // day_ms == ts // day_ms:
        points[-1] = [ts, value]
    else:
        points.append([ts, value])


def trim(trader, now):
    """Folds trades older than the retention window into `base` so the published file stays small."""
    cutoff = now - RETAIN_MS
    old = [t for t in trader["trades"] if t[1] < cutoff]
    if not old:
        return
    base = trader["base"]
    replay = {"cash": base["cash"], "positions": {p[0]: [p[1], p[2], 0] for p in base["positions"]}, "trades": [],
              "counter": 0, "id": trader["id"]}
    for trade in old:
        _execute(replay, trade[1], trade[2], trade[3], trade[4], trade[5])
    trader["base"] = {"at": old[-1][1], "cash": round(replay["cash"], 6),
                      "positions": [[s, q, round(c, 6)] for s, (q, c, _) in replay["positions"].items()]}
    trader["trades"] = [t for t in trader["trades"] if t[1] >= cutoff]
    trader["equity"] = [p for p in trader["equity"] if p[0] >= cutoff]


PUBLIC_FIELDS = ("id", "name", "handle", "emoji", "shape", "hue", "bio", "appetite", "base", "trades", "equity")


def public(trader):
    return {k: trader[k] for k in PUBLIC_FIELDS}
