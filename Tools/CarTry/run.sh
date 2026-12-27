#!/usr/bin/env bash
# Opens Seaglass on a simulated iPhone with a car's screen beside it, and says what happens.
set -uo pipefail
app="$1"; out="$2"; mkdir -p "$out"
pick() { xcrun simctl list devices available -j | KIND="$1" python3 -c '
import json, os, sys
every = [d for runtime, list_ in sorted(json.load(sys.stdin)["devices"].items()) if "iOS" in runtime for d in list_]
print([d for d in every if d["name"].startswith(os.environ["KIND"])][-1]["udid"])'; }
said() { xcrun simctl spawn "$1" log show --last 10m --style compact --predicate 'eventMessage CONTAINS "CARTRY"' 2>/dev/null | grep -o "CARTRY.*" | sort | uniq -c; }
xcodebuild -version; xcrun simctl list runtimes | grep iOS

echo "=== iPad"
pad=$(pick iPad); xcrun simctl boot "$pad"; xcrun simctl bootstatus "$pad" -b > /dev/null
xcrun simctl install "$pad" "$app"; xcrun simctl launch "$pad" com.onda.player -AppleLanguages "(it)" -SeaglassScene home > /dev/null
sleep 45; xcrun simctl io "$pad" screenshot "$out/ipad.png" > /dev/null; said "$pad"; xcrun simctl shutdown "$pad"

echo "=== iPhone"
phone=$(pick "iPhone 1"); xcrun simctl boot "$phone"; xcrun simctl bootstatus "$phone" -b > /dev/null
simulator="$(xcode-select -p)/Applications/Simulator.app"; ls -d "$simulator" "$(xcode-select -p)/Applications/"* 
open -a "$simulator" --args -CurrentDeviceUDID "$phone"; sleep 20
xcrun simctl install "$phone" "$app"
codesign -d --entitlements - "$app" 2>&1 | grep -A1 carplay
osascript -e 'tell application "System Events" to tell process "Simulator" to get name of every menu bar item of menu bar 1' 2>&1
osascript -e 'tell application "System Events" to tell process "Simulator" to get name of every menu item of menu 1 of menu bar item "I/O" of menu bar 1' 2>&1
osascript -e 'tell application "System Events" to tell process "Simulator" to get name of every menu item of menu 1 of menu item "External Displays" of menu 1 of menu bar item "I/O" of menu bar 1' 2>&1
osascript -e 'tell application "Simulator" to activate' -e 'delay 1' -e 'tell application "System Events" to tell process "Simulator" to click menu item "CarPlay" of menu 1 of menu item "External Displays" of menu 1 of menu bar item "I/O" of menu bar 1' 2>&1
sleep 25; screencapture -x "$out/1-mac.png"
xcrun simctl io "$phone" enumerate 2>&1 | grep -i -B2 -A8 "display class\|external" | head -40
xcrun simctl io "$phone" screenshot --display=external "$out/1-car.png" 2>&1 | tail -1
osascript -e 'tell application "System Events" to tell process "Simulator" to get {name, position, size} of every window' 2>&1
xcrun simctl launch "$phone" com.onda.player -AppleLanguages "(it)" -SeaglassScene home > /dev/null; sleep 40
xcrun simctl io "$phone" screenshot "$out/2-phone.png" > /dev/null; xcrun simctl io "$phone" screenshot --display=external "$out/2-car.png" 2>&1 | tail -1
screencapture -x "$out/2-mac.png"; said "$phone"
bash "$(dirname "$0")/clicks.sh" "$phone" "$out"
screencapture -x "$out/9-mac.png"; said "$phone"
ls -t ~/Library/Logs/DiagnosticReports 2>/dev/null | grep -i seaglass | head; exit 0
