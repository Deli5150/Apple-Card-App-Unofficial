#!/usr/bin/env bash
# Build a signed release APK and publish it as a GitHub Release.
# Usage: scripts/release.sh [notes-file]
# Before running: bump versionCode and versionName in app/build.gradle.kts and commit.
set -euo pipefail
cd "$(dirname "$0")/.."

: "${JAVA_HOME:=/opt/homebrew/opt/openjdk@17}"; export JAVA_HOME
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
NAME=$(sed -nE 's/.*versionName = "([^"]+)".*/\1/p' app/build.gradle.kts)
TAG="v$NAME"
NOTES="${1:-}"

[[ -f "$HOME/.android/card-wallet-release.properties" || -n "${CARD_WALLET_SIGNING:-}" ]] \
  || { echo "Release signing key not found (~/.android/card-wallet-release.properties)"; exit 1; }
git diff --quiet && git diff --cached --quiet || { echo "Commit your changes first."; exit 1; }
git rev-parse "$TAG" >/dev/null 2>&1 && { echo "Tag $TAG already exists — bump versionName."; exit 1; }

./gradlew --console=plain -q clean :app:assembleRelease
APK=app/build/outputs/apk/release/app-release.apk
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
"$BT/apksigner" verify "$APK"
mkdir -p dist
OUT="dist/AppleCard-$NAME.apk"
cp "$APK" "$OUT"

PRE=(); [[ "$NAME" == *beta* ]] && PRE=(--prerelease)
git tag -a "$TAG" -m "$TAG"
git push origin HEAD "$TAG"
if [[ -n "$NOTES" ]]; then
  gh release create "$TAG" "$OUT" ${PRE[@]+"${PRE[@]}"} --title "Apple Card $NAME" --notes-file "$NOTES"
else
  gh release create "$TAG" "$OUT" ${PRE[@]+"${PRE[@]}"} --title "Apple Card $NAME" --generate-notes
fi
echo "Published $TAG"
