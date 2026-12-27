#!/usr/bin/env bash
# PhotoPorter Desktop — archive + upload to App Store Connect.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MAC="$ROOT/mac"
ARCHIVE="$MAC/build/PhotoPorterMac.xcarchive"
EXPORT_DIR="$MAC/build/export"
BUNDLE_ID="app.joshlabs.phonexfer.mac"

export ASC_API_KEY_PATH="${ASC_API_KEY_PATH:-$HOME/.appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8}"
export ASC_API_KEY_ID="${ASC_API_KEY_ID:-YOUR_KEY_ID}"
export ASC_API_KEY_ISSUER_ID="${ASC_API_KEY_ISSUER_ID:-YOUR_ISSUER_ID}"

echo "→ XcodeGen…"
(cd "$MAC" && xcodegen generate >/dev/null)

echo ""
echo "→ Mac signing…"
node "$ROOT/scripts/mac/ensure-mac-distribution-signing.mjs"
MAC_PROFILE_NAME="$(node -e "console.log(JSON.parse(require('fs').readFileSync('$MAC/.local-signing/manifest.json','utf8')).profileName)")"

echo ""
echo "→ Unit tests (Debug)…"
xcodebuild \
  -project "$MAC/PhotoPorterMac.xcodeproj" \
  -scheme PhotoPorterMac \
  -configuration Debug \
  -destination "platform=macOS" \
  test \
  -quiet

echo ""
echo "→ Archive…"
rm -rf "$ARCHIVE" "$EXPORT_DIR"
xcodebuild \
  -project "$MAC/PhotoPorterMac.xcodeproj" \
  -scheme PhotoPorterMac \
  -configuration Release \
  -destination "generic/platform=macOS" \
  -archivePath "$ARCHIVE" \
  archive \
  CODE_SIGN_STYLE=Manual \
  DEVELOPMENT_TEAM="AJ2998VZH6" \
  CODE_SIGN_IDENTITY="Apple Distribution" \
  PROVISIONING_PROFILE_SPECIFIER="$MAC_PROFILE_NAME"

EXPORT_PLIST="$MAC/build/ExportOptions-appstore.plist"
cat > "$EXPORT_PLIST" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>method</key>
	<string>app-store-connect</string>
	<key>teamID</key>
	<string>AJ2998VZH6</string>
	<key>signingStyle</key>
	<string>manual</string>
	<key>uploadSymbols</key>
	<true/>
	<key>provisioningProfiles</key>
	<dict>
		<key>${BUNDLE_ID}</key>
		<string>${MAC_PROFILE_NAME}</string>
	</dict>
	<key>installerSigningCertificate</key>
	<string>3rd Party Mac Developer Installer: ruiyan zeng (AJ2998VZH6)</string>
</dict>
</plist>
PLIST

echo ""
echo "→ Export…"
xcodebuild \
  -exportArchive \
  -archivePath "$ARCHIVE" \
  -exportPath "$EXPORT_DIR" \
  -exportOptionsPlist "$EXPORT_PLIST"

PKG="$(find "$EXPORT_DIR" -maxdepth 1 -name '*.pkg' | head -1)"
if [[ -z "$PKG" || ! -f "$PKG" ]]; then
  echo "PKG export failed" >&2
  exit 1
fi

echo ""
echo "→ Upload to App Store Connect (macOS)…"
xcrun altool --upload-app \
  --type macos \
  --file "$PKG" \
  --apiKey "$ASC_API_KEY_ID" \
  --apiIssuer "$ASC_API_KEY_ISSUER_ID"

echo ""
echo "Done. Mac bundle: $BUNDLE_ID"
echo "  ASC: https://appstoreconnect.apple.com (add macOS app if not created yet)"
