#!/usr/bin/env bash
# PhotoPorter — build + upload to Google Play internal + App Store Connect.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

export ASC_API_KEY_PATH="${ASC_API_KEY_PATH:-$HOME/.appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8}"
export ASC_API_KEY_ID="${ASC_API_KEY_ID:-YOUR_KEY_ID}"
export ASC_API_KEY_ISSUER_ID="${ASC_API_KEY_ISSUER_ID:-YOUR_ISSUER_ID}"
export GOOGLE_SERVICE_ACCOUNT_KEY_PATH="${GOOGLE_SERVICE_ACCOUNT_KEY_PATH:-$ROOT/../01AskBible/Aa/askbibleme-6e637caa2ceb.json}"

IOS="$ROOT/ios"
ARCHIVE="$IOS/build/PhoneXfer.xcarchive"
EXPORT_DIR="$IOS/build/export"
AAB="$ROOT/android/app/build/outputs/bundle/playRelease/app-play-release.aab"
SIDELOAD_APK="$ROOT/android/app/build/outputs/apk/sideload/release/app-sideload-release.apk"
BUNDLE_ID="app.joshlabs.phonexfer"
TEAM_ID="YOUR_TEAM_ID"
PLAY_TRACK="${PLAY_TRACK:-internal}"

echo "→ Android Play AAB…"
(cd "$ROOT/android" && ./gradlew bundlePlayRelease --no-daemon)

echo ""
echo "→ iOS signing…"
node "$ROOT/scripts/ios/ensure-ios-distribution-signing.mjs"
MAIN_PROFILE_NAME="$(node -e "console.log(JSON.parse(require('fs').readFileSync('$IOS/.local-signing/manifest.json','utf8')).profileName)")"
EXPORT_PLIST="$IOS/build/ExportOptions-appstore-manual.plist"
cat > "$EXPORT_PLIST" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>method</key>
	<string>app-store-connect</string>
	<key>teamID</key>
	<string>${TEAM_ID}</string>
	<key>signingStyle</key>
	<string>manual</string>
	<key>uploadSymbols</key>
	<true/>
	<key>provisioningProfiles</key>
	<dict>
		<key>${BUNDLE_ID}</key>
		<string>${MAIN_PROFILE_NAME}</string>
	</dict>
</dict>
</plist>
PLIST

echo ""
echo "→ Xcode archive…"
(cd "$IOS" && xcodegen generate >/dev/null)
rm -rf "$ARCHIVE" "$EXPORT_DIR"
xcodebuild \
  -project "$IOS/PhoneXfer.xcodeproj" \
  -scheme PhoneXfer \
  -configuration Release \
  -destination "generic/platform=iOS" \
  -archivePath "$ARCHIVE" \
  archive \
  CODE_SIGN_STYLE=Manual \
  DEVELOPMENT_TEAM="$TEAM_ID" \
  CODE_SIGN_IDENTITY="Apple Distribution" \
  PROVISIONING_PROFILE_SPECIFIER="$MAIN_PROFILE_NAME"

echo ""
echo "→ Export IPA…"
xcodebuild \
  -exportArchive \
  -archivePath "$ARCHIVE" \
  -exportPath "$EXPORT_DIR" \
  -exportOptionsPlist "$EXPORT_PLIST"
IPA="$(find "$EXPORT_DIR" -maxdepth 1 -name '*.ipa' | head -1)"
if [[ -z "$IPA" || ! -f "$IPA" ]]; then
  echo "IPA export failed" >&2
  exit 1
fi

echo ""
echo "→ Upload to Google Play (${PLAY_TRACK})…"
fastlane supply run \
  --package_name "$BUNDLE_ID" \
  --aab "$AAB" \
  --track "$PLAY_TRACK" \
  --release_status completed \
  --json_key "$GOOGLE_SERVICE_ACCOUNT_KEY_PATH" \
  --skip_upload_apk true \
  --skip_upload_metadata true \
  --skip_upload_changelogs true \
  --skip_upload_images true \
  --skip_upload_screenshots true

echo ""
echo "→ Upload to App Store Connect…"
xcrun altool --upload-app \
  --type ios \
  --file "$IPA" \
  --apiKey "$ASC_API_KEY_ID" \
  --apiIssuer "$ASC_API_KEY_ISSUER_ID"

echo ""
echo "Done."
echo "  Play:  https://play.google.com/console (package $BUNDLE_ID)"
echo "  iOS:   https://appstoreconnect.apple.com (PhotoPorter)"
echo "  Web APK (full): cd android && ./gradlew assembleSideloadRelease"
echo "                  → $SIDELOAD_APK"
