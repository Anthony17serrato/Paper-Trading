# Google Play beta

How Paper League ships to testers on Google Play. Package name: `com.serratocreations.paperleague`
(permanent).

## How it fits together

- **Upload key:** `~/PaperLeague-keys/upload.p12` on the owner's Mac, made by `tools/play_setup.sh`,
  also stored as the Actions secrets `UPLOAD_KEY_P12_BASE64` and `UPLOAD_KEY_PASSWORD`. It never
  goes in the repo. Play App Signing holds the real app signing key, so a lost upload key can be
  reset through Play Console support. Back the folder up anyway.
- **Builds:** the **Release Android** workflow (`.github/workflows/release.yml`) builds a signed,
  code-shrunk `.aab`. Its versionCode is the run number, so every upload is higher than the last.
- **Privacy policy:** `docs/site/privacy.html`, published with the feed at
  `https://anthony17serrato.github.io/Paper-Trading/privacy.html`.

## One-time setup

1. On your Mac, from the repo root: `bash tools/play_setup.sh`. It creates the upload key, stores
   the secrets, registers the package name in Firebase (analytics) and starts the first release
   build.
2. Play Console (https://play.google.com/console) → **Create app**:
   - App name **Paper League**, default language English (US), **App**, **Free**.
   - Accept the declarations.
3. **Test and release → Testing → Internal testing**:
   - **Testers** tab: create an email list with your testers' Google accounts. Copy the **join
     link**.
   - **Create new release**: if asked, choose **Use Google-generated key** (Play App Signing).
   - Upload the `.aab`: GitHub → Actions → Release Android → latest run → Artifacts. Unzip it
     first.
   - Release name `0.1.0-beta`, notes from below → **Next** → **Save and publish**.
4. Fill in **App content** (Policy → App content) with the answers below. Internal testing works
   before the store listing is complete, but App content blocks closed testing and production.
5. Send testers the join link. They accept, then install from the Play Store. The first rollout
   can take a few hours to appear.

Every later release: run **Release Android** from the Actions tab (enter the version name), then
create a new internal-testing release with the new `.aab`.

## Before inviting testers

- **Smoke-test a release build.** Release builds are code-shrunk (R8), which debug builds aren't.
  Install the first internal-testing build yourself and check that onboarding, trading, the league
  and the live feed work.
- **Market data terms.** Prices come from Alpaca's free data (`tools/feed`) and are republished
  to every player. Check that Alpaca's market data terms allow showing it to the public in an
  app before going beyond a small private test. Delayed data is usually treated more leniently,
  but redistribution terms vary.
- **New personal developer accounts** must run a **closed test with at least 12 testers for 14
  days** before production access. Internal testing doesn't count toward that, so start a closed
  test once the internal build is good.

## Store listing

**Short description (80 max):**
Trade real US stocks with paper money. Climb weekly leagues against real players.

**Full description:**
Paper League is a stock trading game with real market prices and pretend money.

Everyone starts with $10,000 of paper money and trades real US stocks at real prices (15-minute
delayed). Your trades are scored for return, risk and consistency, not just raw profit, so
smart, well-sized trades beat lucky all-in bets.

• Weekly leagues, Bronze to Legend: the top 5 move up every Friday after the close, and the
  bottom 5 move down.
• Climb to unlock more buying power and bigger positions.
• A live feed of trades in your league. Copy a move you like.
• An all-time board ranked by career rating.
• Leagues fill with real players as they join; AI traders (always labelled) keep every league
  competitive.
• Start a new run anytime.

No real money, no brokerage account and no ads. Paper League is a game for learning and fun,
not investment advice.

**Category:** Games → Simulation (or Education). **Tags:** simulation, stocks, finance.

**Release notes (0.1.0-beta):** First beta. Weekly leagues, real delayed prices, live league
feed. Feedback welcome!

**Graphics needed:** app icon 512×512 PNG, feature graphic 1024×500, and at least 2 phone
screenshots (16:9 or 9:16, 320–3840 px per side).

## App content answers

- **Privacy policy:** `https://anthony17serrato.github.io/Paper-Trading/privacy.html`
- **Ads:** No ads.
- **App access:** All functionality is available without special access. Profiles are created
  in-app, with no login.
- **Content rating** (IARC questionnaire): category *All other app types*. No violence, sexual
  content, profanity, drugs or gambling. No user-to-user chat; users see each other's display
  names and trades. Simulated trading with no real money, no prizes and no purchases.
- **Target audience:** 18+ (or 13+; not designed for children).
- **News app:** No. **Government app:** No.
- **Financial features:** none. It doesn't provide financial services, real trading, loans or
  crypto. It's a simulation game with no real money.
- **Health:** none.
- **Data safety:**
  - Collected:
    - *Personal info → Name*: display name, optional. App functionality. Shared publicly with other
      players as part of the game.
    - *Personal info → User IDs*: handle and anonymous Firebase ID. App functionality.
    - *App activity → App interactions*: analytics, optional (the user can turn it off).
      Analytics.
    - *Device or other IDs*: Firebase app-instance ID. Analytics.
  - Not collected: location, contacts, financial info (paper trades aren't real financial
    data), messages, photos, files, health.
  - Encrypted in transit: Yes.
  - Users can request deletion: Yes. In-app via Profile → Delete profile; otherwise the request
    method on the privacy policy.
  - Data sold: No.
  - **Account deletion URL** (asked because users create a profile):
    `https://anthony17serrato.github.io/Paper-Trading/privacy.html`, section "Deleting your data".
