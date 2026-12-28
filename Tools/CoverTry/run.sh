#!/usr/bin/env bash
# A try, to be removed: photographs the locked iPhone's player while the four songs go by, in each way.
set -uo pipefail
out="$1"; mkdir -p "$out"; here="$(dirname "$0")"; id=com.onda.covertry
sdk=$(xcrun --sdk iphonesimulator --show-sdk-path); mkdir -p CoverTry.app
xcrun swiftc -swift-version 5 -O -sdk "$sdk" -target arm64-apple-ios27.0-simulator "$here/main.swift" -module-name CoverTry -o CoverTry.app/CoverTry || exit 1
python3 - <<'PY'
import plistlib
plistlib.dump({"CFBundleIdentifier": "com.onda.covertry", "CFBundleExecutable": "CoverTry", "CFBundleName": "CoverTry", "CFBundlePackageType": "APPL",
  "CFBundleVersion": "1", "CFBundleShortVersionString": "1.0", "UIBackgroundModes": ["audio"], "LSRequiresIPhoneOS": True, "UILaunchScreen": {},
  "MinimumOSVersion": "27.0", "UIDeviceFamily": [1], "CFBundleSupportedPlatforms": ["iPhoneSimulator"]}, open("CoverTry.app/Info.plist", "wb"))
PY
codesign -s - -f CoverTry.app
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
every = [d for runtime, list_ in sorted(json.load(sys.stdin)["devices"].items()) if "iOS-27" in runtime for d in list_]
print([d for d in every if d["name"].startswith("iPhone")][0]["udid"])')
xcrun simctl boot "$phone"; xcrun simctl bootstatus "$phone" -b > /dev/null; xcrun simctl install "$phone" CoverTry.app
open -a "$(xcode-select -p)/Applications/Simulator.app" --args -CurrentDeviceUDID "$phone"; sleep 20
lock() { osascript -e 'tell application "Simulator" to activate' -e 'delay 1' -e 'tell application "System Events" to tell process "Simulator" to click menu item "Lock" of menu 1 of menu bar item "Device" of menu bar 1' 2>&1 | cut -c1-200; }
photo() { xcrun simctl io "$phone" screenshot "$out/$1.png" > /dev/null 2>&1 && echo "Saved $1"; }
for mode in today awaited revision failed; do
  echo "=== $mode"
  xcrun simctl launch "$phone" $id -mode $mode; begun=$SECONDS
  sleep 8; photo "$mode-app"; lock; sleep 2; lock; sleep 2; photo "$mode-1"
  # Each song lasts some 15 seconds (18 when its first cover fails).
  each=16; [ $mode = failed ] && each=19
  for song in 2 3 4; do
    while [ $((SECONDS - begun)) -lt $(((song - 1) * each + 7)) ]; do sleep 1; done
    photo "$mode-$song"
  done
  sleep 6; xcrun simctl terminate "$phone" $id
  # Unlocked again: the home screen, for the next one.
  osascript -e 'tell application "Simulator" to activate' -e 'tell application "System Events" to keystroke "h" using {command down, shift down}'; sleep 3
done
cat "$(xcrun simctl get_app_container "$phone" $id data)/Documents/log.txt" | tee "$out/log.txt"
exit 0
