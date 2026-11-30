"""Tests for the feed job against a fake Alpaca (no network). Run: python3 -m unittest discover tools/feed/tests"""
import json
import math
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import ai  # noqa: E402
import feed  # noqa: E402
from alpaca import AlpacaError, iso_ms  # noqa: E402

MINUTE = 60_000
NOW = 1_795_813_200_000  # A Friday, 21:00 UTC.


def price_at(symbol, ts):
    """
    A deterministic price per symbol: a slow daily drift plus minute-to-minute noise, so (like real
    prices) the next 15 minutes are mostly unpredictable.
    """
    base = 20 + (sum(map(ord, symbol)) % 400)
    drift = 0.03 * math.sin(ts / 86_400_000 + len(symbol))
    noise = ((hash_int(f"{symbol}:{ts // 60_000}") % 2001) / 1000 - 1) * 0.004
    return round(base * (1 + drift + noise), 4)


def hash_int(text):
    """A stable hash (Python's hash() is salted per process)."""
    value = 2166136261
    for ch in text.encode():
        value = ((value ^ ch) * 16777619) & 0xFFFFFFFF
    return value


class FakeAlpaca:
    def __init__(self, allow_delayed=True, symbols=("AAPL", "MSFT", "TSLA", "SPY", "KO")):
        self.allow_delayed = allow_delayed
        self.symbols = list(symbols)
        self.calls = []

    def clock(self):
        return {"is_open": True}

    def assets(self):
        return self.symbols

    def snapshots(self, symbols, feed):
        self.calls.append(("snapshots", feed))
        if feed == "delayed_sip" and not self.allow_delayed:
            raise AlpacaError(403, "subscription does not permit")
        return {s: {"latestTrade": {"p": price_at(s, NOW)}, "dailyBar": {"o": price_at(s, NOW - 6 * 3_600_000)},
                    "prevDailyBar": {"c": price_at(s, NOW - 24 * 3_600_000)}} for s in symbols}

    def bars(self, symbols, timeframe, start, end, feed):
        self.calls.append(("bars", timeframe))
        if feed == "delayed_sip":  # Like Alpaca: the bars endpoint has no "delayed_sip".
            raise AlpacaError(400, '{"message":"invalid feed: delayed_sip"}')
        if feed == "sip" and not self.allow_delayed:
            raise AlpacaError(403, "subscription does not permit querying recent SIP data")
        step = {"1Min": MINUTE, "15Min": 15 * MINUTE, "1Day": 24 * 3_600_000}[timeframe]
        s, e = iso_ms(start), iso_ms(end)
        first = -(-s // step) * step
        return {sym: [(t, price_at(sym, t)) for t in range(first, e, step)] for sym in symbols}


class FeedTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.out = Path(self.dir.name)

    def tearDown(self):
        self.dir.cleanup()

    def read(self, path):
        return json.loads((self.out / path).read_text())

    def test_first_run_backfills_and_publishes_every_file(self):
        meta = feed.run(FakeAlpaca(), self.out, None, NOW)
        self.assertEqual("delayed_sip", meta["feed"])
        quotes = self.read("quotes.json")
        self.assertIn("AAPL", quotes["q"])
        self.assertEqual(3, len(quotes["q"]["AAPL"]))
        bars = self.read("bars/AAPL.json")
        self.assertTrue(bars["day"] and bars["month"])
        for league in ai.LEAGUES:
            traders = self.read(f"ai/{league}.json")["traders"]
            self.assertEqual(ai.AI_PER_LEAGUE, len(traders))
        # The backfill gives AI real trading history from day one.
        trades = [t for league in ai.LEAGUES for tr in self.read(f"ai/{league}.json")["traders"] for t in tr["trades"]]
        self.assertGreater(len(trades), 100)

    def test_every_ai_trade_is_at_the_real_price_of_its_minute(self):
        feed.run(FakeAlpaca(), self.out, None, NOW)
        for league in ai.LEAGUES:
            for trader in self.read(f"ai/{league}.json")["traders"]:
                for _id, ts, symbol, side, qty, price in trader["trades"]:
                    self.assertAlmostEqual(price_at(symbol, ts), price, places=3)
                    self.assertIn(side, ("BUY", "SELL"))
                    self.assertGreaterEqual(qty, 1)

    def test_ai_books_replay_consistently(self):
        """Replaying base + trades never overdraws cash or sells shares the trader doesn't hold."""
        feed.run(FakeAlpaca(), self.out, None, NOW)
        for league in ai.LEAGUES:
            for trader in self.read(f"ai/{league}.json")["traders"]:
                cash = trader["base"]["cash"]
                held = {s: q for s, q, _ in trader["base"]["positions"]}
                for _id, _ts, symbol, side, qty, price in trader["trades"]:
                    if side == "BUY":
                        cash -= qty * price
                        held[symbol] = held.get(symbol, 0) + qty
                    else:
                        self.assertGreaterEqual(held.get(symbol, 0), qty)
                        held[symbol] -= qty
                        cash += qty * price
                    self.assertGreaterEqual(cash, -1e-6)

    def test_next_run_continues_from_published_state_with_minute_trades_in_the_window(self):
        feed.run(FakeAlpaca(), self.out, None, NOW)
        state = self.read("state/ai.json")
        later = NOW + 15 * MINUTE
        meta = feed.run(FakeAlpaca(), self.out, state, later)
        self.assertEqual(state["windowEnd"], meta["windowStart"])
        new = [t for league in ai.LEAGUES for tr in self.read(f"ai/{league}.json")["traders"] for t in tr["trades"]
               if t[1] >= meta["windowStart"]]
        for trade in new:  # Stamped inside the window, on a minute.
            self.assertLess(trade[1], meta["windowEnd"])
            self.assertEqual(0, trade[1] % MINUTE)

    def test_same_inputs_give_the_same_league(self):
        feed.run(FakeAlpaca(), self.out, None, NOW)
        first = self.read("ai/GOLD.json")["traders"]
        with tempfile.TemporaryDirectory() as other:
            feed.run(FakeAlpaca(), other, None, NOW)
            second = json.loads((Path(other) / "ai/GOLD.json").read_text())["traders"]
        self.assertEqual(first, second)

    def test_falls_back_to_iex_when_delayed_sip_is_not_allowed(self):
        client = FakeAlpaca(allow_delayed=False)
        meta = feed.run(client, self.out, None, NOW)
        self.assertEqual("iex", meta["feed"])

    def test_bars_use_the_sip_feed_name_when_snapshots_use_delayed_sip(self):
        client = FakeAlpaca()
        meta = feed.run(client, self.out, None, NOW)
        self.assertEqual("delayed_sip", meta["feed"])  # The bars calls didn't raise, so they used "sip".

    def test_day_chart_shows_the_last_session_on_a_weekend(self):
        """On a Sunday there are no bars in the last 24 hours; the 1D chart must show Friday's session."""
        sunday = NOW + 2 * 24 * 3_600_000  # NOW is a Friday 21:00 UTC.

        class Weekend(FakeAlpaca):
            def bars(self, symbols, timeframe, start, end, feed):
                rows = super().bars(symbols, timeframe, start, end, feed)
                # Like the real market: nothing after Friday's close.
                return {s: [(t, c) for t, c in r if t <= NOW] for s, r in rows.items()}

        feed.run(Weekend(), self.out, None, sunday)
        day = self.read("bars/AAPL.json")["day"]
        self.assertGreater(len(day), 10)
        self.assertEqual(NOW // (24 * 3_600_000), day[-1][0] // (24 * 3_600_000))  # One session: Friday's.
        self.assertEqual(day[0][0] // (24 * 3_600_000), day[-1][0] // (24 * 3_600_000))

    def test_nothing_to_publish_when_no_time_has_passed(self):
        feed.run(FakeAlpaca(), self.out, None, NOW)
        state = self.read("state/ai.json")
        self.assertIsNone(feed.run(FakeAlpaca(), self.out, state, NOW))

    def test_old_trades_fold_into_the_base(self):
        trader = ai.create_traders()[0]
        trader["trades"] = [["x-1", 0, "AAPL", "BUY", 10, 100.0], ["x-2", NOW, "AAPL", "SELL", 4, 110.0]]
        trader["positions"] = {"AAPL": [6, 100.0, 0]}
        ai.trim(trader, NOW)
        self.assertEqual([["AAPL", 10, 100.0]], trader["base"]["positions"])
        self.assertAlmostEqual(9_000.0, trader["base"]["cash"])
        self.assertEqual(1, len(trader["trades"]))

    def test_every_ai_is_scored_each_week(self):
        """Every AI holds or sold at least 3 positions in the last week, so none sits unscored."""
        feed.run(FakeAlpaca(), self.out, None, NOW)
        state = self.read("state/ai.json")
        week_start = NOW - 7 * 24 * 3_600_000
        for trader in state["traders"]:
            sold = {t[2] for t in trader["trades"] if t[3] == "SELL" and t[1] >= week_start}
            counted = len(sold) + len(trader["positions"])
            self.assertGreaterEqual(counted, ai.MIN_POSITIONS, trader["id"])
            recent = [t for t in trader["trades"] if t[1] >= week_start]
            self.assertTrue(recent, f"{trader['id']} traded this week")

    def test_ai_carry_long_term_holdings_across_weeks(self):
        """Like players, AI hold core positions from earlier weeks, not only same-week swings."""
        feed.run(FakeAlpaca(), self.out, None, NOW)
        state = self.read("state/ai.json")
        week_start = NOW - 7 * 24 * 3_600_000
        carried = [t["id"] for t in state["traders"] if any(opened < week_start for _, _, opened in t["positions"].values())]
        self.assertGreater(len(carried), len(state["traders"]) // 3, "a good share of AI carry positions from earlier weeks")
        for league in ai.LEAGUES:
            self.assertTrue(any(t.startswith(f"ai-{league.lower()}") for t in carried), league)

    def test_ai_get_stronger_league_by_league(self):
        """Bronze AI lose money, Legend AI make the most: average return rises with the league."""
        feed.run(FakeAlpaca(), self.out, None, NOW)
        state = self.read("state/ai.json")
        prices = {s: q[0] for s, q in self.read("quotes.json")["q"].items()}
        def mean_return(league):
            traders = [t for t in state["traders"] if t["league"] == league]
            return sum(ai.equity(t, prices) / ai.STARTING_BALANCE - 1 for t in traders) / len(traders)
        returns = [mean_return(league) for league in ai.LEAGUES]
        print("mean return by league:", [f"{r:+.1%}" for r in returns])
        self.assertLess(returns[0], 0, "Bronze AI lose money")
        self.assertEqual(returns, sorted(returns), "each league's AI do better than the one below")


if __name__ == "__main__":
    unittest.main()
