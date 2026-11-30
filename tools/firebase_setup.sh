#!/usr/bin/env bash
# Sets up the Firebase project for the online league and analytics (free Spark plan), then commits
# its config to firebase.properties and pushes to main. Run from the repo root on your Mac:
#
#     bash tools/firebase_setup.sh                 # creates a new project
#     bash tools/firebase_setup.sh my-project-id   # uses a project you already made in the console
#
# Safe to re-run: every step skips what already exists.
set -euo pipefail
cd "$(dirname "$0")/.."

say() { printf '\n\033[1;32m▶ %s\033[0m\n' "$*"; }
ask() { printf '\n\033[1;33m%s\033[0m\n' "$*"; read -r -p "Press Enter when done… " _; }

if ! command -v firebase >/dev/null; then
  say "Installing the Firebase CLI (standalone, no Node needed; asks for your Mac password)"
  curl -sL https://firebase.tools | bash
fi

say "Signing in to Firebase (a browser window opens)"
firebase login

PROJECT="${1:-}"
if [ -z "$PROJECT" ]; then
  PROJECT="paper-league-$(openssl rand -hex 3)"
  say "Creating project $PROJECT"
  if ! firebase projects:create "$PROJECT" --display-name "Paper League"; then
    echo
    echo "Couldn't create the project. On a first Firebase use, accept the terms by creating a project at"
    echo "https://console.firebase.google.com (any name, Analytics on), then run:"
    echo "    bash tools/firebase_setup.sh <its project id>"
    exit 1
  fi
fi

say "Android app (package com.papertrading)"
APPS=$(firebase apps:list ANDROID --project "$PROJECT" 2>/dev/null || true)
APP_ID=$(grep -oE '1:[0-9]+:android:[0-9a-f]+' <<<"$APPS" | head -1 || true)
if [ -z "$APP_ID" ]; then
  CREATED=$(firebase apps:create ANDROID "Paper League" --package-name com.papertrading --project "$PROJECT" --json)
  APP_ID=$(grep -oE '1:[0-9]+:android:[0-9a-f]+' <<<"$CREATED" | head -1)
fi
API_KEY=$(firebase apps:sdkconfig ANDROID "$APP_ID" --project "$PROJECT" | grep -oE 'AIza[0-9A-Za-z_-]{35}' | head -1)
echo "App ID: $APP_ID"

say "Realtime Database"
DB_INSTANCE="$PROJECT-default-rtdb"
DB_URL="https://$DB_INSTANCE.firebaseio.com"
# Newer CLIs can create the first database; older ones can't, so fall back to the console.
firebase database:instances:create "$DB_INSTANCE" --location us-central1 --project "$PROJECT" >/dev/null 2>&1 || true

say "Deploying the database security rules"
until firebase deploy --only database --project "$PROJECT" --non-interactive; do
  URL="https://console.firebase.google.com/project/$PROJECT/database"
  open "$URL" 2>/dev/null || true
  ask "In the page that opened ($URL): Create Database → location United States (us-central1) → Next → Start in locked mode → Enable."
done

say "Anonymous sign-in"
signup() { curl -s -X POST -H 'Content-Type: application/json' -d '{"returnSecureToken":true}' \
  "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$API_KEY"; }
until signup | grep -q idToken; do
  URL="https://console.firebase.google.com/project/$PROJECT/authentication/providers"
  open "$URL" 2>/dev/null || true
  ask "In the page that opened ($URL): click Get started if shown, then Anonymous → Enable → Save."
done
echo "Anonymous sign-in works."

say "Google Analytics (optional, for usage stats)"
URL="https://console.firebase.google.com/project/$PROJECT/settings/integrations/analytics"
open "$URL" 2>/dev/null || true
ask "If Analytics isn't on yet: in the page that opened, click Enable / Link and accept the defaults."

say "Saving the config to firebase.properties and pushing it"
cat > firebase.properties <<PROPS
# Firebase project for the online league and analytics. Written by tools/firebase_setup.sh.
# Not secret: these identify the project; firebase/database.rules.json protects the data.
FIREBASE_PROJECT_ID=$PROJECT
FIREBASE_API_KEY=$API_KEY
FIREBASE_ANDROID_APP_ID=$APP_ID
FIREBASE_DATABASE_URL=$DB_URL
PROPS
cat firebase.properties
command -v gh >/dev/null && gh auth setup-git 2>/dev/null || true
git pull -q --rebase origin main
git add firebase.properties
git commit -q -m "Add the Firebase project config" -m "Written by tools/firebase_setup.sh."
git push -q origin HEAD:main
say "Done. Tell Claude it's set up: the next build connects to the online league."
