"""Minimal Alpaca market-data client (standard library only, so the scheduled job starts fast)."""
import json
import time
import urllib.error
import urllib.parse
import urllib.request

DATA = "https://data.alpaca.markets"
TRADING = "https://paper-api.alpaca.markets"


class AlpacaError(Exception):
    def __init__(self, status, body):
        super().__init__(f"Alpaca HTTP {status}: {body[:200]}")
        self.status = status


class Alpaca:
    """Market data via one key pair. Retries rate limits (HTTP 429) and transient 5xx errors."""

    def __init__(self, key_id, secret, opener=urllib.request.urlopen):
        self.headers = {"APCA-API-KEY-ID": key_id, "APCA-API-SECRET-KEY": secret, "Accept": "application/json"}
        self.opener = opener

    def _get(self, base, path, params=None):
        url = f"{base}{path}"
        if params:
            url += "?" + urllib.parse.urlencode({k: v for k, v in params.items() if v is not None})
        for attempt in range(5):
            try:
                with self.opener(urllib.request.Request(url, headers=self.headers), timeout=60) as response:
                    return json.load(response)
            except urllib.error.HTTPError as error:
                body = error.read().decode("utf-8", "replace")
                if error.code in (429, 500, 502, 503, 504) and attempt < 4:
                    time.sleep(2 ** attempt)
                    continue
                raise AlpacaError(error.code, body) from None
        raise AlpacaError(0, "unreachable")

    def clock(self):
        """{"timestamp", "is_open", "next_open", "next_close"} from the trading API."""
        return self._get(TRADING, "/v2/clock")

    def assets(self):
        """Active, tradable US equities on listed exchanges."""
        rows = self._get(TRADING, "/v2/assets", {"status": "active", "asset_class": "us_equity"})
        listed = {"NYSE", "NASDAQ", "AMEX", "ARCA", "BATS"}
        return sorted(a["symbol"] for a in rows if a.get("tradable") and a.get("exchange") in listed)

    def snapshots(self, symbols, feed, batch=500):
        """symbol -> snapshot (latestTrade, dailyBar, prevDailyBar, ...)."""
        out = {}
        for i in range(0, len(symbols), batch):
            chunk = symbols[i:i + batch]
            data = self._get(DATA, "/v2/stocks/snapshots", {"symbols": ",".join(chunk), "feed": feed})
            # The v2 endpoint returns {symbol: snapshot} (older shape nests it under "snapshots").
            out.update(data.get("snapshots", data) if isinstance(data, dict) else {})
        return out

    def bars(self, symbols, timeframe, start, end, feed, batch=200):
        """symbol -> [(epoch_ms, close)], oldest first, across all pages."""
        out = {}
        for i in range(0, len(symbols), batch):
            chunk = symbols[i:i + batch]
            token = None
            while True:
                data = self._get(DATA, "/v2/stocks/bars", {
                    "symbols": ",".join(chunk), "timeframe": timeframe, "start": start, "end": end,
                    "limit": 10000, "feed": feed, "adjustment": "split", "page_token": token,
                })
                for symbol, rows in (data.get("bars") or {}).items():
                    out.setdefault(symbol, []).extend((iso_ms(r["t"]), float(r["c"])) for r in rows)
                token = data.get("next_page_token")
                if not token:
                    break
        return out


def iso_ms(text):
    """RFC 3339 timestamp (Alpaca's) -> epoch milliseconds."""
    from datetime import datetime
    return int(datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp() * 1000)


def ms_iso(ms):
    from datetime import datetime, timezone
    return datetime.fromtimestamp(ms / 1000, tz=timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
