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
        skill = min(1.2, max(-0.8, rnd.gauss(0, 0.3) - 0.25 + league * 0.17))
        traders.append({
            "id": f"ai-{LEAGUES[league].lower()}-{slot:02d}",
            "league": LEAGUES[league],
            "name": name, "handle": handle, "emoji": emoji, "shape": index, "hue": float((index * 47) % 360), "bio": bio,
            "appetite": "CONSERVATIVE" if riskiness < 0.33 else "BALANCED" if riskiness < 0.66 else "AGGRESSIVE",
            "riskiness": round(riskiness, 4), "skill": round(skill, 4),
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


def step(trader, window_start, minute_bars, prices):
    """
    Lets one AI act within [window_start, window_end): at random real minutes it takes profit,
    cuts losses or opens a new position. minute_bars: symbol -> [(ts, close)] for the window.
    Deterministic for a given trader and window. Returns the trades made.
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
        trade = _decide(trader, rnd, ts, close_at, minute_bars)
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


def _decide(trader, rnd, ts, close_at, minute_bars):
    risk, skill = trader["riskiness"], trader["skill"]
    disciplined = skill > 0.3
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
        else:
            take = 0.01 + risk * 0.03 + max(skill, 0) * 0.01
            stop = (0.008 + risk * 0.01) if disciplined else (0.02 + risk * 0.04)
        if pnl >= take or pnl <= -stop or ts - opened > hold:
            return _execute(trader, ts, symbol, "SELL", quantity, price)
    # 2) Open a new position: always while below the minimum, else maybe (riskier AI hold more).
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
    if rnd.random() < min(max(skill, 0), 0.95):
        def momentum(s):
            rows = [c for t, c in minute_bars[s] if t <= ts]
            return rows[-1] / rows[0] - 1 if len(rows) > 1 else 0.0
        pick = max(candidates, key=momentum)
    else:
        pick = candidates[0]
    price = close_at[pick]
    total = trader["cash"] + sum(q * close_at.get(s, c) for s, (q, c, _) in trader["positions"].items())
    # Cautious AI spread smaller positions; aggressive ones concentrate.
    fraction = (0.05 + risk * 0.30) * (0.6 + 0.8 * rnd.random())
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
