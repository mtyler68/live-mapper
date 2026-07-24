#!/usr/bin/env bash
# Build a native macOS app (.app + .dmg) with a bundled Java runtime via jpackage.
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "macOS packaging must run on a Mac." >&2
  exit 1
fi

if ! command -v jpackage >/dev/null 2>&1; then
  echo "jpackage not found. Install a full JDK 21+ (not a JRE-only distribution)." >&2
  exit 1
fi

./mvnw -q clean verify -Pnative-mac
echo
echo "Native macOS packages:"
ls -la target/dist/
echo
echo "Open the app:  open \"target/dist/Live Mapper.app\""
echo "Or mount DMG:  open \"target/dist/Live Mapper-1.2.0-DEV.dmg\""
