#!/usr/bin/env bash
# Capture Play + App Store screenshots from iOS Simulator and Android device/emulator.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
IOS="$ROOT/ios"
ANDROID="$ROOT/android"
RAW_IOS="$ROOT/dist/store/raw/ios"
RAW_AND="$ROOT/dist/store/raw/android"
PLAY="$ROOT/fastlane/metadata/android/en-US/images/phoneScreenshots"
ASC="$ROOT/dist/store/ios-screenshots-1290x2796"
BUNDLE_IOS="app.joshlabs.phonexfer"
BUNDLE_AND="app.joshlabs.phonexfer"
SIM_NAME="${IOS_SIMULATOR:-iPhone 17 Pro}"
DERIVED="/tmp/PhoneXferDerivedDebug"

mkdir -p "$RAW_IOS" "$RAW_AND" "$PLAY" "$ASC"

echo ">>> Build iOS Simulator app"
cd "$IOS"
xcodegen generate >/dev/null
xcodebuild -project PhoneXfer.xcodeproj -scheme PhoneXfer -configuration Debug \
  -destination "platform=iOS Simulator,name=${SIM_NAME}" \
  -derivedDataPath "$DERIVED" build | tail -3
APP="$DERIVED/Build/Products/Debug-iphonesimulator/PhoneXfer.app"
[[ -d "$APP" ]] || { echo "Missing $APP" >&2; exit 1; }

SIM_UDID="$(xcrun simctl list devices available | grep "${SIM_NAME} (" | grep -oE '[A-F0-9-]{36}' | head -1)"
[[ -n "$SIM_UDID" ]] || { echo "Simulator not found: $SIM_NAME" >&2; exit 1; }

xcrun simctl boot "$SIM_UDID" 2>/dev/null || true
open -a Simulator
xcrun simctl bootstatus "$SIM_UDID" -b
xcrun simctl uninstall "$SIM_UDID" "$BUNDLE_IOS" 2>/dev/null || true
xcrun simctl install "$SIM_UDID" "$APP"
xcrun simctl privacy "$SIM_UDID" grant photos "$BUNDLE_IOS"

echo ">>> Seed iOS prefs (paired receiver demo)"
xcrun simctl launch "$SIM_UDID" "$BUNDLE_IOS" >/dev/null || true
sleep 2
DATA="$(xcrun simctl get_app_container "$SIM_UDID" "$BUNDLE_IOS" data 2>/dev/null || true)"
if [[ -n "$DATA" ]]; then
  PLIST="$DATA/Library/Preferences/${BUNDLE_IOS}.plist"
  defaults write "$PLIST" dest_host -string "192.168.1.20"
  defaults write "$PLIST" dest_port -int 8765
  defaults write "$PLIST" dest_token -string "demo-token-phonexfer"
  defaults write "$PLIST" device -string "iPhone Demo"
  defaults write "$PLIST" peers -string "Inbox|demo-token-phonexfer|192.168.1.20|8765"
  defaults write "$PLIST" watch_since -float "$(date +%s)"
fi
xcrun simctl terminate "$SIM_UDID" "$BUNDLE_IOS" 2>/dev/null || true

capture_ios() {
  local slug="$1"
  local file="$RAW_IOS/${slug}.png"
  sleep 2
  xcrun simctl io "$SIM_UDID" screenshot "$file"
  # ASC 6.7" reference size
  sips -z 2796 1290 "$file" --out "$ASC/${slug}.png" >/dev/null
  cp "$file" "$PLAY/${slug}.png"
  echo "    ok $slug"
}

echo ">>> iOS captures"
xcrun simctl launch "$SIM_UDID" "$BUNDLE_IOS" >/dev/null
sleep "${INITIAL_LOAD_DELAY:-4}"
capture_ios "01-send"

echo ">>> Build & install Android debug"
cd "$ANDROID"
./gradlew installDebug --no-daemon -q
ADB="${ANDROID_SERIAL:-$(adb devices | awk '/device$/{print $1; exit}')}"
[[ -n "$ADB" ]] || { echo "No Android device/emulator" >&2; exit 1; }
export ANDROID_SERIAL="$ADB"

adb shell pm grant "$BUNDLE_AND" android.permission.READ_MEDIA_IMAGES 2>/dev/null || true
adb shell pm grant "$BUNDLE_AND" android.permission.READ_MEDIA_VIDEO 2>/dev/null || true
adb shell pm grant "$BUNDLE_AND" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell pm grant "$BUNDLE_AND" android.permission.CAMERA 2>/dev/null || true

capture_and() {
  local slug="$1"
  local file="$RAW_AND/${slug}.png"
  sleep 2
  adb exec-out screencap -p > "$file"
  cp "$file" "$PLAY/and-${slug}.png"
  echo "    ok $slug"
}

run_maestro() {
  local flow="$1"
  maestro test "$flow" --device "$SIM_UDID" 2>/dev/null || maestro test "$flow" 2>/dev/null || true
}

if command -v maestro >/dev/null 2>&1; then
  cat > /tmp/phonexfer-ios-send.yaml <<YAML
appId: ${BUNDLE_IOS}
---
- launchApp
- extendedWaitUntil:
    visible: "Send|发送"
    timeout: 15000
YAML
  run_maestro /tmp/phonexfer-ios-send.yaml
fi

cat > /tmp/phonexfer-android.yaml <<YAML
appId: ${BUNDLE_AND}
---
- launchApp:
    clearState: true
- extendedWaitUntil:
    visible: "Send|发送|Receive|接收"
    timeout: 20000
- takeScreenshot: /tmp/phonexfer-and-01-role.png
- tapOn: "Receive|接收"
- extendedWaitUntil:
    visible: "Receive|接收"
    timeout: 10000
- takeScreenshot: /tmp/phonexfer-and-02-receive.png
- tapOn:
    id: ".*change.*role.*|.*role.*"
    optional: true
- tapOn: "Send|发送"
- extendedWaitUntil:
    visible: "Send|发送"
    timeout: 10000
- takeScreenshot: /tmp/phonexfer-and-03-send.png
YAML

if command -v maestro >/dev/null 2>&1; then
  maestro test /tmp/phonexfer-android.yaml --device "$ADB" 2>/dev/null || maestro test /tmp/phonexfer-android.yaml 2>/dev/null || true
  for f in /tmp/phonexfer-and-*.png; do
    [[ -f "$f" ]] || continue
    base="$(basename "$f" .png)"
    cp "$f" "$RAW_AND/${base#phonexfer-and-}.png"
    cp "$f" "$PLAY/${base#phonexfer-and-}.png"
  done
fi

# Fallback adb taps if maestro screenshots missing
if [[ ! -f "$RAW_AND/02-receive.png" ]]; then
  adb shell am force-stop "$BUNDLE_AND"
  adb shell am start -n "${BUNDLE_AND}/.MainActivity" >/dev/null
  sleep 3
  # role unset: tap center-bottom receive then capture
  adb shell input tap 540 1800 2>/dev/null || true
  sleep 2
  capture_and "02-receive"
  adb shell input tap 540 1500 2>/dev/null || true
  sleep 2
  capture_and "03-send"
fi

# Ensure Play has at least 2 phone shots
if [[ -f "$RAW_IOS/01-send.png" ]]; then
  cp "$RAW_IOS/01-send.png" "$PLAY/01-send.png"
fi
if [[ ! -f "$PLAY/02-receive.png" && -f "$RAW_AND/02-receive.png" ]]; then
  cp "$RAW_AND/02-receive.png" "$PLAY/02-receive.png"
fi

echo ""
echo "iOS raw: $RAW_IOS"
ls -1 "$RAW_IOS"/*.png 2>/dev/null || true
echo "Android raw: $RAW_AND"
ls -1 "$RAW_AND"/*.png 2>/dev/null || true
echo "Play phoneScreenshots: $PLAY"
ls -1 "$PLAY"/*.png 2>/dev/null || true
echo "ASC 1290x2796: $ASC"
ls -1 "$ASC"/*.png 2>/dev/null || true
