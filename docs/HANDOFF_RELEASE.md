# Handoff: ship a new Paper League beta to Google Play

For Claude Code Desktop on the owner's Mac, with a browser it can drive (Claude in Chrome or the
built-in browser) and the owner signed in to the Google Play Console. Use it for every beta
release. First-time setup (key, Firebase app, store graphics, creating the Play app) is in
`docs/HANDOFF_PLAY_RELEASE.md`; it's already done unless step 1 below finds otherwise.

Read `CLAUDE.md` first. `docs/PLAY_RELEASE.md` has the listing text and the App content answers.

## State as of Dec 5, 2026

- Package: `com.serratocreations.paperleague`. Upload key in `~/PaperLeague-keys` and in Actions
  secrets. Firebase Android app registered.
- **Release Android** workflow runs (Actions tab), all green: Dec 2 05:12, Dec 2 05:45 and Dec 3
  03:21 UTC. The Dec 3 build has the WorkManager/Room R8 fix (`0215124`); 0.1.0-beta crashed on
  launch without it.
- Store graphics are in `docs/store/`: icon, feature graphic and 4 screenshots (demo data only).
  The generator is `tools/store/make_store_graphics.py`.
- Since the last release build:
  - `bb66879`: weekly settlement waits for prices, the AI league and the online league to load.
    Without it, a result could read "#1 of 1" with a 0.0% return.

## Steps

### 1. Find out where Play stands (browser, read-only)

In Play Console → Paper League, note:
- whether the app exists;
- which versions are on **Internal testing** (version names and codes);
- whether a release is in draft;
- what **Dashboard** and **Policy → App content** still list as incomplete.

If the app doesn't exist yet, do `docs/HANDOFF_PLAY_RELEASE.md` step 4 first, asking the owner
before creating it.

Also check the live league for leftover test players:
`firebase database:get /handles --project paper-league-97b887`. If `jordanlee`, `anthonys2`,
`anthonys3` or `alexandria` are still there, run `bash tools/remove_test_players.sh`.

### 2. Build the release (terminal)

```bash
cd ~/Paper-Trading && git pull origin main
gh workflow run release.yml -f version_name=0.1.1-beta
sleep 15 && gh run watch "$(gh run list -w release.yml -L 1 --json databaseId -q '.[0].databaseId')"
```

- Use the next version name after what's on Play (`0.1.1-beta`, then `0.1.2-beta`…). The
  versionCode is the run number, so it's always higher than the last upload.
- If the run fails on a Maven Central 429 or a dependency download, re-run it.
- If it fails for any other reason, read the log (`gh run view --log-failed`), fix it, commit with
  an imperative subject and a why-body, push, and run again.

Download the bundle:

```bash
id=$(gh run list -w release.yml -L 1 --json databaseId -q '.[0].databaseId')
gh run download "$id" -D ~/Desktop/paper-league-release && ls ~/Desktop/paper-league-release/*/
```

### 3. Upload to internal testing (browser)

Play Console → **Test and release → Testing → Internal testing → Create new release**:
- Upload the `.aab` from `~/Desktop/paper-league-release`.
- Release name: the version name (e.g. `0.1.1-beta`).
- Release notes: plain language, what testers will notice. For 0.1.1-beta:
  ```
  <en-US>
  Fixes weekly results that could show "#1 of 1" with a 0% return.
  Fixes a crash on launch.
  </en-US>
  ```
  Drop the crash line if 0.1.0-beta with the fix was already uploaded.
- **Next**. Read any warnings and errors.
  - Errors block the release: report them to the owner.
  - The usual warnings are fine to proceed past (no deobfuscation file; the app bundle contains
    native code).
- **Ask the owner before** pressing **Save and publish** / **Start rollout**.

### 4. Smoke-test from Play (owner's phone)

Once the release shows as available (minutes to a few hours), ask the owner to update or install
from the internal-testing link and check:
- [ ] The app opens (no crash on launch).
- [ ] Prices load and holdings show real gains and losses, not exactly the purchase value.
- [ ] Buy and sell work.
- [ ] League: My league shows a full group of AI and players, and the Live tab shows trades.
- [ ] Profile: no **Debug** card (release builds have none).
- [ ] Notifications permission prompt appears after its explanation, in onboarding (fresh install
  only).

### 5. Report back

Tell the owner:
- the version name and code uploaded, and the rollout status;
- the internal-testing join link (Internal testing → Testers);
- anything still incomplete in Dashboard / App content;
- smoke-test results.

## Ground rules

- Ask before anything irreversible or public:
  - starting a rollout;
  - promoting to closed, open or production testing;
  - submitting for review;
  - legal attestations;
  - payments or identity verification.
- Never put keys, passwords or Google credentials in the repo, commit messages or chat. The
  upload key lives only in `~/PaperLeague-keys` and in Actions secrets.
- Don't change the package name, the signing setup or `firebase.properties` without the owner.
- Feed job changes (`tools/feed`) need `python3 -m unittest discover tools/feed/tests`: a broken
  job breaks prices for every player.
