#!/usr/bin/env bash
# One-time Google Play setup (docs/PLAY_RELEASE.md). Run from the repo root on your Mac:
#
#     bash tools/play_setup.sh
#
# 1. Creates the Play *upload key* in ~/PaperLeague-keys (outside the repo; back that folder up).
# 2. Stores it as GitHub Actions secrets, so the "Release Android" workflow can sign bundles.
# 3. Registers the app's package name in Firebase (analytics) and commits the new app ID.
# 4. Starts the first release build.
# Safe to re-run: every step skips what already exists.
set -euo pipefail
cd "$(dirname "$0")/.."

PACKAGE="com.serratocreations.paperleague"
PROJECT=$(grep '^FIREBASE_PROJECT_ID=' firebase.properties | cut -d= -f2)
KEYS="$HOME/PaperLeague-keys"
say() { printf '\n\033[1;32m▶ %s\033[0m\n' "$*"; }

for tool in gh openssl git; do command -v "$tool" >/dev/null || { echo "Missing $tool"; exit 1; }; done
gh auth status >/dev/null 2>&1 || gh auth login

say "Upload key"
mkdir -p "$KEYS" && chmod 700 "$KEYS"
if [ ! -f "$KEYS/upload.p12" ]; then
  PASSWORD=$(openssl rand -base64 24 | tr -d '/+=' | cut -c1-24)
  openssl req -x509 -newkey rsa:2048 -nodes -days 10950 -subj "/CN=Serrato Creations/O=Serrato Creations" \
    -keyout "$KEYS/upload-key.pem" -out "$KEYS/upload-cert.pem" 2>/dev/null
  openssl pkcs12 -export -name upload -inkey "$KEYS/upload-key.pem" -in "$KEYS/upload-cert.pem" \
    -out "$KEYS/upload.p12" -passout "pass:$PASSWORD"
  rm "$KEYS/upload-key.pem"
  printf '%s\n' "$PASSWORD" > "$KEYS/upload-password.txt"
  chmod 600 "$KEYS"/*
  echo "Created $KEYS/upload.p12 (password in upload-password.txt). Back this folder up somewhere safe."
else
  echo "Already exists: $KEYS/upload.p12"
fi

say "GitHub secrets for the release workflow"
base64 < "$KEYS/upload.p12" | tr -d '\n' | gh secret set UPLOAD_KEY_P12_BASE64
gh secret set UPLOAD_KEY_PASSWORD < "$KEYS/upload-password.txt"
echo "Set UPLOAD_KEY_P12_BASE64 and UPLOAD_KEY_PASSWORD."

say "Firebase Android app for $PACKAGE"
command -v firebase >/dev/null || curl -sL https://firebase.tools | bash
NAME="Paper League ($PACKAGE)"
APP_ID=$(firebase apps:list ANDROID --project "$PROJECT" 2>/dev/null | grep -F "$PACKAGE" | grep -oE '1:[0-9]+:android:[0-9a-f]+' | head -1 || true)
if [ -z "$APP_ID" ]; then
  CREATED=$(firebase apps:create ANDROID "$NAME" --package-name "$PACKAGE" --project "$PROJECT" --json)
  APP_ID=$(grep -oE '1:[0-9]+:android:[0-9a-f]+' <<<"$CREATED" | head -1)
fi
echo "App ID: $APP_ID"
git pull -q --rebase origin main
if ! grep -q "^FIREBASE_ANDROID_APP_ID=$APP_ID$" firebase.properties; then
  sed -i.bak "s/^FIREBASE_ANDROID_APP_ID=.*/FIREBASE_ANDROID_APP_ID=$APP_ID/" firebase.properties && rm firebase.properties.bak
  git add firebase.properties
  git commit -q -m "Use the Firebase Android app for $PACKAGE" -m "Written by tools/play_setup.sh."
  git push -q origin HEAD:main
  echo "Committed the new app ID."
fi

say "Starting the first release build"
gh workflow run release.yml -f version_name=0.1.0-beta
echo
echo "Done. In ~10 minutes the signed bundle is under GitHub → Actions → Release Android → the latest run → Artifacts."
echo "Next: the Play Console steps in docs/PLAY_RELEASE.md."
