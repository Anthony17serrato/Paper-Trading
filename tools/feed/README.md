# Feed job

Publishes the app's prices, chart bars and AI league as static JSON on this repo's GitHub Pages,
every 15 minutes in market hours. The format is in [docs/FEED.md](../../docs/FEED.md);
DECISIONS #22 covers why it's built this way (free, a few dozen Alpaca calls per run however many
people play).

It's Python standard library only (fast start in Actions, nothing to install). The workflow is
[`.github/workflows/feed.yml`](../../.github/workflows/feed.yml).

```bash
python3 -m unittest discover tools/feed/tests          # tests against a fake Alpaca, no network
ALPACA_KEY_ID=... ALPACA_SECRET=... python3 tools/feed/feed.py --out /tmp/site --symbols tools/feed/symbols.txt
```

## Why it runs here, and why it's free

This repo is public, so GitHub-hosted Actions runners are free and unlimited, and Pages hosting is
free (~100 GB/month soft bandwidth limit). The data is public market data and AI trades. The only
secret is the Alpaca key, held in Actions secrets, which are never exposed to logs or forks.

## One-time setup

1. Create a free [Alpaca](https://alpaca.markets) account (paper trading is enough) and generate
   an API key.
2. In this repo, go to **Settings → Secrets and variables → Actions** and add `ALPACA_KEY_ID` and
   `ALPACA_SECRET`.
3. Set **Settings → Pages → Build and deployment → Source** to "GitHub Actions".
4. Run **Actions → Publish feed → Run workflow** once. The first run backfills ~3 weeks of AI
   history on real 15-minute bars. Then check
   `https://anthony17serrato.github.io/Paper-Trading/quotes.json`.

The app reads from `AppConfig.FEED_BASE_URL` (Gradle property, environment variable or
`local.properties`, defaulting to `https://anthony17serrato.github.io/Paper-Trading`).

`tools/generate_symbol_directory.py` rewrites `symbols.txt` whenever the app's stock directory is
refreshed.

## Limits worth knowing

- **Schedule drift:** GitHub may start scheduled runs 5–30 minutes late. The files carry their own
  window times, so the app's AI replay stays smooth, but prices can occasionally be older than 15
  minutes. A future Mac mini server can run the same script from `cron` on time.
- **Inactivity:** GitHub disables schedules after ~60 days without commits.
  `feed-keepalive.yml` makes a tiny monthly commit.
- **Alpaca feed:** it tries `delayed_sip` (all US exchanges, 15-minute delayed) and falls back to
  `iex` (real-time, one exchange) if the key isn't allowed delayed SIP. The feed name is in every
  file.
- **Licensing:** check Alpaca's market data terms before a public launch. Showing their data to
  other people may need their written permission.
