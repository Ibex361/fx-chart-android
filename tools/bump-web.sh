#!/usr/bin/env bash
# Moves the pinned web app (submodule web/) to the latest commit of fx-chart-local, after checking it still works here.
set -euo pipefail
cd "$(dirname "$0")/.."
git submodule update --init web
git -C web fetch --quiet origin
echo "Pinned: $(git -C web log -1 --oneline)"
echo "Latest: $(git -C web log -1 --oneline origin/main)"
echo
echo "Changes to files the Android engine replaces or depends on:"
git -C web diff --stat HEAD origin/main -- notify.js server.js startup.js package.json || true
echo
read -r -p "Move the pin to the latest? [y/N] " a
[ "$a" = y ] || exit 0
git -C web checkout --quiet origin/main
(cd web && npm ci --silent && npm test --silent)
node --test engine-overlay/test/*.test.mjs
git add web
echo
echo "Pinned $(git -C web rev-parse --short HEAD). Now:"
echo "  git commit -m \"Pin web app $(git -C web rev-parse --short HEAD)\" && git push"
