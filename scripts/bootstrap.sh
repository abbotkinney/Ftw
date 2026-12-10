#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [[ ! -x ./gradlew ]]; then
  echo "Gradle wrapper is missing or not executable" >&2
  exit 1
fi

if [[ ! -d viewer/node_modules ]]; then
  (cd viewer && npm ci)
fi

if [[ ! -d backend-cloudflare/node_modules ]]; then
  (cd backend-cloudflare && npm ci)
fi

printf '\nFTW workspace is ready. Suggested checks:\n'
printf '  ./gradlew :core:test :android:testDebugUnitTest :android-camera:testDebugUnitTest\n'
printf '  (cd viewer && npm run check && npm run build)\n'
printf '  (cd backend-cloudflare && npm run check)\n'
