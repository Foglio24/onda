#!/usr/bin/env bash
# A try, to be removed: photographs the locked iPhone's player while the four songs go by, in each way.
set -uo pipefail
out="$1"; mkdir -p "$out"; here="$(dirname "$0")"; id=com.onda.covertry
sdk=$(xcrun --sdk iphonesimulator --show-sdk-path); mkdir -p CoverTry.app
xcrun swiftc -swift-version 5 -O -sdk "$sdk" -target arm64-apple-ios27.0-simulator "$here/main.swift" -module-name CoverTry -o CoverTry.app/CoverTry || exit 1
python3 - <<'PY'
import plistlib
plistlib.dump({"CFBundleIdentifier": "com.onda.covertry", "CFBundleExecutable": "CoverTry", "CFBundleName": "CoverTry", "CFBundlePackageType": "APPL",
  "CFBundleVersion": "1", "CFBundleShortVersionString": "1.0", "UIBackgroundModes": ["audio"], "LSRequiresIPhoneOS": True, "UILaunchScreen": {}, "UIApplicationSceneManifest": {"UIApplicationSupportsMultipleScenes": False, "UISceneConfigurations": {}},
  "MinimumOSVersion": "27.0", "UIDeviceFamily": [1], "CFBundleSupportedPlatforms": ["iPhoneSimulator"]}, open("CoverTry.app/Info.plist", "wb"))
PY
codesign -s - -f CoverTry.app
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
every = [d for runtime, list_ in sorted(json.load(sys.stdin)["devices"].items()) if "iOS-27" in runtime for d in list_]
print([d for d in every if d["name"].startswith("iPhone")][0]["udid"])')
xcrun simctl boot "$phone"; xcrun simctl bootstatus "$phone" -b > /dev/null; xcrun simctl install "$phone" CoverTry.app
photo() { xcrun simctl io "$phone" screenshot --type=jpeg "$out/$1.jpg" > /dev/null 2>&1; }
log="$(xcrun simctl get_app_container "$phone" $id data)/Documents/log.txt"
# How long after the app opens each song is photographed, with the app behind the home screen: its cover is in the island.
for mode in awaited today revision failed music; do
  echo "=== $mode $SECONDS"
  xcrun simctl launch "$phone" $id -mode $mode || { xcrun simctl spawn "$phone" log show --last 2m --predicate 'eventMessage CONTAINS "covertry"' | tail -40; break; }
  sleep 4; photo "$mode-app"
  xcrun simctl launch "$phone" com.apple.Preferences > /dev/null; sleep 2; photo "$mode-1"
  for song in 2 3 4; do
    until grep -q "$mode-$song" "$log"; do sleep 0.5; [ $SECONDS -gt 900 ] && break; done
    sleep 4; photo "$mode-$song"; sleep 3; photo "$mode-$song-late"
  done
  sleep 1; xcrun simctl terminate "$phone" $id; xcrun simctl terminate "$phone" com.apple.Preferences
done
cat "$log" | tee "$out/log.txt"
exit 0
