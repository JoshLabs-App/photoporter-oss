#!/usr/bin/env bash
# Create PhotoPorter Desktop app in App Store Connect (requires Apple ID 2FA once).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
export FASTLANE_USER="${FASTLANE_USER:hello@joshlabs.app}"

if [[ -z "${FASTLANE_OTP:-}" ]]; then
  echo "Apple ID: $FASTLANE_USER"
  echo "If prompted, enter the 6-digit 2FA code from your trusted device."
  echo "Or re-run with: FASTLANE_OTP=123456 bash $0"
  echo ""
fi

# Bundle ID already registered via ensure-mac-distribution-signing.mjs
fastlane produce create \
  -u "$FASTLANE_USER" \
  -a app.joshlabs.phonexfer.mac \
  -q "PhotoPorter" \
  -y phonexfer-mac-2026 \
  -j osx \
  -m en-US \
  --skip_devcenter true \
  --team_id AJ2998VZH6

echo ""
echo "→ Verifying…"
node "$ROOT/scripts/mac/ensure-asc-mac-app.mjs"

echo ""
echo "→ Uploading PKG…"
bash "$ROOT/scripts/release-mac.sh"
