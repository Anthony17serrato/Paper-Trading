#!/usr/bin/env bash
# Removes fake players that screenshot and typography test runs published to the live league before
# harnesses were isolated (fixed: graphs built with the fake feed now keep the online league off).
# Needs the project owner's Firebase login (the database rules only let a player delete their own
# card, and the test sessions are gone). Run from the repo root on the owner's Mac:
#
#     bash tools/remove_test_players.sh
set -euo pipefail
cd "$(dirname "$0")/.."
PROJECT=$(grep '^FIREBASE_PROJECT_ID=' firebase.properties | cut -d= -f2)
WEEK=2969 LEAGUE=BRONZE
# uid → handle of each test player (Jordan Lee, two "Anthony S", and the typography test's handle).
TEST_PLAYERS="9li7FoJaLWZjDiJQBrS6luja1cE3:jordanlee kzfwZ5bQDKZ9YtrQyQczKOQ3lvo2:anthonys2 z6FsrMsBr0QgjGGSMpVIV0CCenL2:anthonys3 zsKXo19BOHgkejlCcGVU9FmQRPo1:alexandria"
for entry in $TEST_PLAYERS; do
  uid=${entry%%:*} handle=${entry#*:}
  for path in "players/$uid" "leagues/$WEEK/$LEAGUE/$uid" "leagueIndex/$WEEK/$LEAGUE/$uid" "handles/$handle"; do
    firebase database:remove "/$path" --project "$PROJECT" --force >/dev/null && echo "removed /$path"
  done
done
echo "Done. Real players (e.g. @anthonyserrato) are untouched."
