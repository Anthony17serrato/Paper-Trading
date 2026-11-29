# Feed job

Publishes the app's prices, chart bars and AI league as static JSON on GitHub Pages, every 15
minutes in market hours. The format is in [docs/FEED.md](../../docs/FEED.md); DECISIONS #22 covers
why it's built this way (free, one Alpaca call per run however many people play).

It's Python standard library only (fast start in Actions, nothing to install).

```bash
python3 -m unittest discover tools/feed/tests          # tests against a fake Alpaca, no network
ALPACA_KEY_ID=... ALPACA_SECRET=... python3 tools/feed/feed.py --out /tmp/site --symbols tools/feed/symbols.txt
```

## Where it runs: the public `paper-league-data` repo

It runs from a **public** repository so its Actions minutes and Pages hosting are free. The data is
public market data and AI trades; the only secret is the Alpaca key, held in Actions secrets,
which are never exposed to logs or forks.

### One-time setup

1. Create a **public**, empty repo named `paper-league-data`.
2. Copy into it:
   - `tools/feed/*.py` and `tools/feed/symbols.txt` → `feed/`
   - `tools/feed/github/workflows/*.yml` → `.github/workflows/`
3. Create a free [Alpaca](https://alpaca.markets) account (paper trading is enough). Generate an
   API key, then in the repo go to **Settings → Secrets and variables → Actions** and add
   `ALPACA_KEY_ID` and `ALPACA_SECRET`.
4. **Settings → Pages → Build and deployment → Source: GitHub Actions.**
5. **Actions → Publish feed → Run workflow** once. The first run backfills ~3 weeks of AI history
   on real 15-minute bars. Then check `https://<owner>.github.io/paper-league-data/quotes.json`.

The app reads from `AppConfig.FEED_BASE_URL` (Gradle property / env / `local.properties`,
defaulting to `https://anthony17serrato.github.io/paper-league-data`).

### Keeping it in sync

This folder is the source of truth. After changing it, copy the files to the data repo again.
`tools/generate_symbol_directory.py` rewrites `symbols.txt` whenever the app's stock directory is
refreshed.

## Limits worth knowing

- **Schedule drift:** GitHub may start scheduled runs 5–30 minutes late. The files carry their
  own window times, so the app's AI replay stays smooth, but prices can occasionally be older than
  15 minutes. A future Mac mini server can run the same script from `cron` on time.
- **Alpaca feed:** it tries `delayed_sip` (all US exchanges, 15-minute delayed) and falls back to
  `iex` (real-time, one exchange) if the key isn't allowed delayed SIP. The feed name is in every
  file.
- **Licensing:** check Alpaca's market data terms before a public launch. Showing their data to
  other people may need their written permission.
