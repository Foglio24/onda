#!/usr/bin/env bash
# Opens Seaglass from a simulated car's screen, with the app closed on the iPhone, and photographs each page.
set -uo pipefail
app="$1"; out="$2"; mkdir -p "$out"
id=com.onda.player
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
every = [d for runtime, list_ in sorted(json.load(sys.stdin)["devices"].items()) if "iOS" in runtime for d in list_]
print([d for d in every if d["name"].startswith("iPhone 1")][-1]["udid"])')
said() { xcrun simctl spawn "$phone" log show --last 6m --style compact --predicate 'eventMessage CONTAINS "CARTRY" AND process == "Seaglass"' 2>/dev/null | grep -o "CARTRY.*"; }
wait_for() { for _ in $(seq 1 "$2"); do said | grep -q "$1" && return 0; sleep 3; done; echo "::warning::never: $1"; return 1; }
car() { xcrun simctl io "$phone" screenshot --display=external "$out/$1.png" > /dev/null 2>&1 && echo "Saved $1"; }

xcrun simctl boot "$phone"; xcrun simctl bootstatus "$phone" -b > /dev/null
# In Italian, the car's screen too.
xcrun simctl spawn "$phone" defaults write -g AppleLanguages -array it-IT
xcrun simctl spawn "$phone" defaults write -g AppleLocale it_IT
xcrun simctl shutdown "$phone"; xcrun simctl boot "$phone"; xcrun simctl bootstatus "$phone" -b > /dev/null
xcrun simctl install "$phone" "$app"
echo "=== songs"
xcrun simctl launch "$phone" $id -AppleLanguages "(it)" -CarSeed "K0HSD_i2DvA,$SECOND" > /dev/null
wait_for "CARTRY seeded" 30; said | sort -u; sleep 4
xcrun simctl terminate "$phone" $id
echo "=== the car"
open -a "$(xcode-select -p)/Applications/Simulator.app" --args -CurrentDeviceUDID "$phone"; sleep 12
osascript -e 'tell application "Simulator" to activate' -e 'delay 1' -e 'tell application "System Events" to tell process "Simulator" to click menu item "CarPlay" of menu 1 of menu item "External Displays" of menu 1 of menu bar item "I/O" of menu bar 1' > /dev/null
sleep 15; car 0-auto
place=$(osascript -e 'tell application "System Events" to tell process "Simulator" to get position of (first window whose name contains "CarPlay")'); echo "window $place"
x=${place%%,*}; y=${place##*, }
# The screen is half its size in the window, under the title and inside the frame; the icon is at 202,282 on it.
which cliclick > /dev/null || brew install cliclick > /dev/null 2>&1
data=$(xcrun simctl get_app_container "$phone" $id data); rm -f "$data/Documents/step"
cliclick "c:$((x + 27 + 101)),$((y + 60 + 141))"
wait_for "CARTRY car connected" 12 || { screencapture -x "$out/mac.png"; cliclick "dc:$((x + 27 + 101)),$((y + 60 + 141))"; wait_for "CARTRY car connected" 8; }
sleep 12
names=(- 1-home 2-home-mix 3-home-scelti 4-home-recenti 5-playlist 6-playlist-aperta 7-preferiti 8-in-riproduzione 9-coda 10-brano-dalla-coda 11-fine)
for step in 1 2 3 4 5 6 7 8 9 10 11; do
  echo "$step" > "$data/Documents/step"
  case $step in 8|10) sleep 9 ;; *) sleep 5 ;; esac
  car "${names[$step]}"
done
xcrun simctl io "$phone" screenshot "$out/telefono.png" > /dev/null 2>&1
screencapture -x "$out/mac.png"
said
ls -t ~/Library/Logs/DiagnosticReports 2>/dev/null | grep -i seaglass | head; exit 0
