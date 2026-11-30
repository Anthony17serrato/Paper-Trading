#!/usr/bin/env python3
"""
Publishes the Paper League feed (see docs/FEED.md): quotes, chart bars and the AI league, as
static JSON for GitHub Pages. Runs every 15 minutes in market hours from the public
paper-league-data repository. The Alpaca key comes from that repo's Actions secrets.

    ALPACA_KEY_ID=... ALPACA_SECRET=... python3 feed.py --out site --state-url https://.../state/ai.json

Exit code 0 with `published=false` in $GITHUB_OUTPUT means there was nothing new (market closed).
"""
import argparse
import copy
import json
import os
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

import ai
from alpaca import Alpaca, AlpacaError, ms_iso

MINUTE = 60_000
WINDOW = 15 * MINUTE
DAY = 24 * 3_600_000
BACKFILL_DAYS = 21  # First run: AI histories start this far back, on real 15-minute bars.
FEED_DELAY = {"delayed_sip": 16 * MINUTE, "sip": 16 * MINUTE, "iex": MINUTE}
# The snapshot endpoint takes `delayed_sip`, but the bars endpoint rejects that name: free keys
# read full-market (SIP) bars as `sip`, as long as the range ends at least 15 minutes ago.
BARS_FEED = {"delayed_sip": "sip"}


def file_name(symbol):
    return symbol.replace("/", "-").replace(".", "-")


def load_state(source):
    """The previous run's state: a URL (the published copy) or a local path. None on first run."""
    if not source:
        return None
    try:
        if source.startswith("http"):
            with urllib.request.urlopen(f"{source}?t={int(time.time())}", timeout=30) as response:
                return json.load(response)
        path = Path(source)
        return json.loads(path.read_text()) if path.exists() else None
    except (urllib.error.URLError, ValueError):
        return None


def pick_feed(client, preferred, probe, now):
    """The preferred feed if this key may use it for snapshots and bars (delayed SIP), else IEX."""
    for feed in (preferred, "iex"):
        try:
            client.snapshots([probe], feed)
            end = now - FEED_DELAY[feed]
            client.bars([probe], "1Day", ms_iso(end - 10 * DAY), ms_iso(end), BARS_FEED.get(feed, feed))
            return feed
        except AlpacaError as error:
            if error.status not in (401, 403, 422):
                raise
            print(f"feed {feed} not available ({error.status}), trying next", file=sys.stderr)
    raise SystemExit("No usable Alpaca feed for this key")


def windows(start, end, bars_1m, bars_15m):
    """
    Splits [start, end) into 15-minute AI windows. Recent spans use real minute bars; long gaps
    (first-run backfill, missed runs) use 15-minute bars, one decision point per bar.
    """
    source = bars_1m if bars_1m is not None else bars_15m
    buckets = {}  # window start -> symbol -> [(ts, close)], built in one pass over the bars
    for symbol, rows in source.items():
        for t, c in rows:
            if start <= t < end:
                w = start + (t - start) // WINDOW * WINDOW
                buckets.setdefault(w, {}).setdefault(symbol, []).append((t, c))
    return sorted(buckets.items())


def run(client, out_dir, state, now, preferred_feed="delayed_sip", symbols=None):
    out = Path(out_dir)
    clock = client.clock()
    feed = pick_feed(client, preferred_feed, "SPY", now)
    bars_feed = BARS_FEED.get(feed, feed)
    window_end = (now - FEED_DELAY[feed]) // MINUTE * MINUTE

    first_run = state is None
    state = copy.deepcopy(state)  # Never mutate the caller's copy.
    if first_run:
        state = {"v": 1, "windowEnd": window_end - BACKFILL_DAYS * DAY, "traders": ai.create_traders()}
    window_start = state["windowEnd"]
    if window_end - window_start < MINUTE:
        return None

    # AI league: advance every trader through the new span on real prices.
    span = window_end - window_start
    if span <= 2 * WINDOW:
        bars = client.bars(ai.UNIVERSE, "1Min", ms_iso(window_start), ms_iso(window_end), bars_feed)
        spans = windows(window_start, window_end, bars, None)
    else:
        bars = client.bars(ai.UNIVERSE, "15Min", ms_iso(window_start), ms_iso(window_end), bars_feed)
        spans = windows(window_start, window_end, None, bars)
    if not spans and not clock.get("is_open") and not first_run:
        state["windowEnd"] = window_end  # Market closed and nothing traded: nothing to publish.
        return None

    last_price = {}
    for i, (w_start, chunk) in enumerate(spans):
        for symbol, rows in chunk.items():
            last_price[symbol] = rows[-1][1]
        # In a backfill the next window is already known; live runs see the rest of the window.
        ahead = spans[i + 1][1] if i + 1 < len(spans) else None
        for trader in state["traders"]:
            ai.step(trader, w_start, chunk, last_price, ahead)
            ai.record_equity(trader, w_start + WINDOW, last_price)

    # Quotes for every symbol.
    universe = sorted(set(symbols or client.assets()) | set(ai.UNIVERSE))
    snaps = client.snapshots(universe, feed)
    quotes = {}
    for symbol, snap in snaps.items():
        trade, daily, prev = snap.get("latestTrade") or {}, snap.get("dailyBar") or {}, snap.get("prevDailyBar") or {}
        price = trade.get("p") or daily.get("c")
        if not price:
            continue
        quotes[symbol] = [round(price, 4), round(prev.get("c") or price, 4), round(daily.get("o") or prev.get("c") or price, 4)]
    prices = {s: q[0] for s, q in quotes.items()}
    for trader in state["traders"]:
        ai.record_equity(trader, window_end, {**last_price, **prices})
        ai.trim(trader, now)
    state["windowEnd"] = window_end

    # Chart bars: the latest session (15-minute closes) and ~30 sessions of daily closes.
    # Look back a week so nights, weekends and holidays still chart the latest session (kept below).
    day_bars = client.bars(list(quotes), "15Min", ms_iso(window_end - 7 * DAY), ms_iso(window_end), bars_feed)
    month_bars = client.bars(list(quotes), "1Day", ms_iso(window_end - 45 * DAY), ms_iso(window_end), bars_feed)

    meta = {"v": 1, "asOf": now, "windowStart": window_start, "windowEnd": window_end,
            "marketOpen": bool(clock.get("is_open")), "feed": feed}
    write(out / "quotes.json", {**meta, "q": quotes})
    (out / "bars").mkdir(parents=True, exist_ok=True)
    for symbol in quotes:
        day = day_bars.get(symbol, [])
        if day:  # Keep only the latest session.
            last_day = day[-1][0] // DAY
            day = [p for p in day if p[0] // DAY == last_day]
        write(out / "bars" / f"{file_name(symbol)}.json",
              {"asOf": now, "day": [list(p) for p in day], "month": [list(p) for p in month_bars.get(symbol, [])[-30:]]})
    for league in ai.LEAGUES:
        traders = [ai.public(t) for t in state["traders"] if t["league"] == league]
        write(out / "ai" / f"{league}.json", {**meta, "traders": traders})
    write(out / "state" / "ai.json", state)
    (out / ".nojekyll").write_text("")
    (out / "index.html").write_text("<!doctype html><title>Paper League feed</title><p>Data feed for Paper League.</p>")
    return meta


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, separators=(",", ":"), ensure_ascii=False))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default="site")
    parser.add_argument("--state-url", help="Previous run's state/ai.json (URL or path)")
    parser.add_argument("--symbols", help="Optional file with one symbol per line (defaults to Alpaca's asset list)")
    args = parser.parse_args()
    if not os.environ.get("ALPACA_KEY_ID") or not os.environ.get("ALPACA_SECRET"):
        # Not set up yet: skip quietly instead of failing every scheduled run.
        print("ALPACA_KEY_ID / ALPACA_SECRET are not configured; nothing published (see tools/feed/README.md)")
        if os.environ.get("GITHUB_OUTPUT"):
            with open(os.environ["GITHUB_OUTPUT"], "a") as output:
                output.write("published=false\n")
        return
    client = Alpaca(os.environ["ALPACA_KEY_ID"], os.environ["ALPACA_SECRET"])
    market_open = bool(client.clock().get("is_open"))
    symbols = None
    if args.symbols and Path(args.symbols).exists():
        symbols = [line.strip() for line in Path(args.symbols).read_text().splitlines() if line.strip()]
    meta = run(client, args.out, load_state(args.state_url), int(time.time() * 1000),
               os.environ.get("ALPACA_FEED", "delayed_sip"), symbols)
    published = meta is not None
    print(json.dumps(meta) if published else "Nothing new to publish")
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            output.write(f"published={'true' if published else 'false'}\n")
            # The workflow queues its next run while there's new data to publish (docs/FEED.md).
            output.write(f"market_open={'true' if market_open else 'false'}\n")


if __name__ == "__main__":
    main()
