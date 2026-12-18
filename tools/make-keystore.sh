#!/usr/bin/env bash
# One time only: creates YOUR signing key and stores it as GitHub Actions secrets, so every build is signed with the same
# key and can update the installed app. Needs, in Termux:  pkg install openjdk-21 gh   and   gh auth login
# Usage: tools/make-keystore.sh <github-user>/fx-chart-android
set -euo pipefail
REPO="${1:-}"
[ -n "$REPO" ] || { echo "usage: tools/make-keystore.sh <github-user>/fx-chart-android"; exit 1; }
command -v keytool >/dev/null || { echo "keytool not found: pkg install openjdk-21"; exit 1; }
command -v gh >/dev/null || { echo "gh not found: pkg install gh"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "not logged in: run  gh auth login"; exit 1; }

OUT="${FX_KEYSTORE_OUT:-$HOME/fx-chart-release.jks}"
[ ! -e "$OUT" ] || { echo "$OUT already exists. Not overwriting your key."; exit 1; }

read -r -s -p "Choose a password for the key (8+ characters): " FX_PW; echo
[ "${#FX_PW}" -ge 8 ] || { echo "Too short."; exit 1; }
export FX_PW

keytool -genkeypair -keystore "$OUT" -storetype PKCS12 -alias fxchart -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass:env FX_PW -keypass:env FX_PW -dname "CN=FX Chart, O=Personal"
chmod 600 "$OUT"

base64 -w0 "$OUT" | gh secret set ANDROID_KEYSTORE_BASE64 -R "$REPO"
printf %s "$FX_PW" | gh secret set ANDROID_KEYSTORE_PASSWORD -R "$REPO"
printf %s fxchart | gh secret set ANDROID_KEY_ALIAS -R "$REPO"

echo
echo "Done. Secrets set on $REPO."
echo "BACK UP $OUT and the password somewhere safe (not in git). If you lose them, a new key means uninstalling the app,"
echo "which deletes its data on the phone."
