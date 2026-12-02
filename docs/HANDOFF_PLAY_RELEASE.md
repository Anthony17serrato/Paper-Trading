# Handoff: ship the Paper League beta on Google Play

For Claude Code running on the owner's Mac, with a browser it can drive (Claude in Chrome or the
built-in browser) and the owner signed in to the Google Play Console. Goal: testers can install
the beta from Google Play through **internal testing**.

Read `CLAUDE.md` and `docs/PLAY_RELEASE.md` first. The second has the Play Console click-path,
ready-to-paste store text and the App content answers. This file covers what's done, what's left,
and the order to do it in.

## Already done (on `main`)

- Package name `com.serratocreations.paperleague`, permanent once uploaded.
- Release signing from an upload key that never enters the repo. Gradle reads `UPLOAD_STORE_FILE`,
  `UPLOAD_STORE_PASSWORD`, `UPLOAD_KEY_ALIAS` and `UPLOAD_KEY_PASSWORD`, and the key is PKCS12.
- `.github/workflows/release.yml` ("Release Android", manual run with a `version_name` input)
  builds a signed, R8-shrunk `.aab` and attaches it to the run as an artifact. versionCode is the
  run number. It needs the Actions secrets `UPLOAD_KEY_P12_BASE64` and `UPLOAD_KEY_PASSWORD`.
- `tools/play_setup.sh`: makes the upload key in `~/PaperLeague-keys`, sets those two secrets
  with `gh`, registers the package in Firebase (analytics) and commits the new
  `FIREBASE_ANDROID_APP_ID` to `firebase.properties`. Then it starts the release workflow.
- Privacy policy and data deletion page: `docs/site/privacy.html`. The feed workflow copies it
  into the GitHub Pages site on its next publish:
  `https://anthony17serrato.github.io/Paper-Trading/privacy.html`.
- Verified in the cloud session: an openssl-made PKCS12 key signs the release `.aab` and APK
  (jarsigner and apksigner pass). aapt shows the new package and version.

## Steps

### 0. Remove test players from the live league (terminal)

Before harnesses were isolated, screenshot and typography test runs published fake players to the
real Firebase league: Jordan Lee (`@jordanlee`), "Anthony S" (`@anthonys2` and `@anthonys3`), and
the handle `@alexandria`. Real players see them in Bronze. Remove them with the owner's Firebase
login:

```bash
bash tools/remove_test_players.sh
```

`@anthonys` ("Anthony s", lower-case s) is probably the owner's own earlier install. Ask the owner
before removing it (it isn't in the script). `@anthonyserrato` is the owner's real card: leave it.

### 1. Key, secrets, Firebase, first build (terminal)

```bash
cd ~/Paper-Trading && git pull origin main && bash tools/play_setup.sh
```

- Needs `gh` (logged in), `openssl` and `git`. It installs the Firebase CLI if it's missing.
- Afterwards, remind the owner to back up `~/PaperLeague-keys` (a password manager or an
  encrypted drive). Never commit it or paste its contents anywhere.
- Watch the run: `gh run watch` (or `gh run list -w release.yml`). When it's green, download the
  bundle:

```bash
gh run download -n "$(gh run list -w release.yml -L 1 --json databaseId -q '.[0].databaseId' | xargs -I{} gh api repos/anthony17serrato/paper-trading/actions/runs/{}/artifacts -q '.artifacts[0].name')" -D ~/Desktop/paper-league-aab
```

If that one-liner fails, open the run in the browser and download the artifact zip from the
"Artifacts" section.

### 2. Make sure the privacy page is live

Open `https://anthony17serrato.github.io/Paper-Trading/privacy.html`. If it's a 404, the feed
hasn't published since the page was added. Run the feed workflow once with
`gh workflow run feed.yml` and check again in about 3 minutes.

### 3. Store graphics

The listing needs:
- app icon, 512×512 PNG;
- feature graphic, 1024×500;
- 2–8 phone screenshots, 9:16 (1080×1920 is ideal).

The owner wants them to look **professional**:
- **Brand:** emerald `#006C4C` (dark `#004D36`), mint `#89F8C7`, ink `#002114`, violet accent
  `#6B4FA0`.
- **Font:** Inter Display (Bold or Black) for headlines.
- **Icon:** the launcher artwork in `androidApp/src/main/res/drawable/ic_launcher_foreground.xml`
  (108-unit viewport; show the centre 72 units) on `#006C4C`. Full-bleed square: Play applies the
  rounded mask.
- **Raw app screens:** the harness keeps the online league off and checks that it is (no real
  players appear and nothing is published). If a screen ever shows a real player's name, stop:
  don't use it. Screens come from `composeApp/src/desktopTest/kotlin/com/papertrading/StoreScreenshots.kt`.
  It plays a demo player, "Jordan Lee", never a real user, with rising holdings. Run it with
  `STORE=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*StoreScreenshots*'` (needs JDK 17+
  and the Android SDK as in `CLAUDE.md`; it renders headlessly). Output lands in
  `composeApp/build/store/raw`: `1-home`, `2-league`, `3-stock`, `4-live`, `5-promoted`,
  `6-profile`, each 1081×2341. Verified in the cloud session: every screen renders, with the demo
  player at #1 in Bronze, +4.3% this week.
- **Framing:** put each screen in a phone frame (rounded corners, dark bezel, soft shadow) on an
  emerald gradient, with a short headline at the top. The phone can bleed off the bottom
  edge. Suggested headlines:
  1. Trade real stocks with $10,000 of paper money
  2. Climb weekly leagues, Bronze to Legend
  3. Real market prices. Zero risk.
  4. Watch your league trade live
  5. Top 5 move up every Friday
  6. Scored on skill, not luck
- **Feature graphic:** the icon badge with the "Paper League" wordmark and the tagline
  "Trade real stocks. Climb the leagues.", with a phone showing the league screen on the right.
- Put the finished files in `docs/store/` and commit them. Keep the generator script in
  `tools/store/` so they can be regenerated.

### 4. Play Console (browser)

Follow "One-time setup" in `docs/PLAY_RELEASE.md`:
1. **Create app:**
   - Name **Paper League**, English (US), App, Free.
   - Accept the declarations.
2. **Internal testing → Testers:**
   - Ask the owner which Google accounts to add.
   - Create the email list, save, and copy the **join link**.
3. **Internal testing → Create new release:**
   - If offered, choose Play App Signing with a Google-generated key.
   - Upload the `.aab` from step 1.
   - Release name `0.1.0-beta`; notes are in `docs/PLAY_RELEASE.md`.
   - **Save → Review → Start rollout**.
4. **Store listing:** paste the short and full descriptions and upload the graphics from step 3.
5. **Policy → App content:**
   - Privacy policy URL, Ads, App access, Content rating, Target audience, News, Financial
     features, Data safety, and Data deletion (account deletion URL). Answers are in
     `docs/PLAY_RELEASE.md`.
   - Stop and ask the owner on anything that looks like a legal attestation, and before
     submitting the content rating questionnaire.

## Ground rules

- Ask before anything irreversible or public:
  - creating the app (the package name is permanent);
  - starting a rollout;
  - submitting for review;
  - any payment, or developer-account identity or verification step.
- Never put signing keys, passwords or Google credentials in the repo, in commit messages or in
  chat.
- Before inviting anyone beyond the owner:
  - **Smoke-test the release build:** install it from the internal-testing link. Check
    onboarding, a trade, the league tabs and the Live feed (release builds are R8-shrunk; debug
    builds aren't).
  - **Market data terms:** prices come from Alpaca's free data and are republished to every
    player. The owner should check Alpaca's terms allow that before going beyond a small private
    test.
- If the developer account is a new personal one, production access later needs a **closed test
  with 12+ testers for 14 days**. Internal testing doesn't count.

## Report back

When done, tell the owner:
- the internal-testing join link;
- what's still incomplete in App content or the store listing;
- anything from the smoke test.
