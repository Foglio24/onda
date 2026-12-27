#!/usr/bin/env bash
# Opens Seaglass from a simulated car's screen, with the app closed on the iPhone, and photographs each page.
set -uo pipefail
app="$1"; out="$2"; mkdir -p "$out"
id=com.onda.player
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
every = [d for runtime, list_ in sorted(json.load(sys.stdin)["devices"].items()) if "iOS" in runtime for d in list_]
print([d for d in every if d["name"].startswith("iPhone 1")][-1]["udid"])')
said() { xcrun simctl spawn "$phone" log show --last 5m --style compact --predicate 'eventMessage CONTAINS "CARTRY" AND process == "Seaglass"' 2>/dev/null | grep -o "CARTRY.*"; }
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
swiftc -O "$(dirname "$0")/touch.swift" -o touch
data=$(xcrun simctl get_app_container "$phone" $id data); rm -f "$data/Documents/step"
runs() { sleep 6; xcrun simctl spawn "$phone" launchctl list | grep "$id" | grep -v "^-"; }
key() { osascript -e 'tell application "Simulator" to activate' -e "tell application \"System Events\" to key code $1"; sleep 1; }
ax() { osascript -e "tell application \"System Events\" to tell process \"Simulator\" to $1" 2>&1 | cut -c1-1500; }
menu() { osascript -e 'tell application "Simulator" to activate' -e "tell application \"System Events\" to tell process \"Simulator\" to click menu item \"$1\" of menu 1 of menu item \"External Displays\" of menu 1 of menu bar item \"I/O\" of menu bar 1" > /dev/null 2>&1; }
where() { osascript -e 'tell application "System Events" to tell process "Simulator" to get position of (first window whose name contains "CarPlay")' 2>/dev/null; }
press() {
  local w; w=$(where); [ -n "$w" ] || { echo "no window"; return 1; }
  ./touch $((${w%%,*} + 27 + 101)) $((${w##*, } + 60 + 141)); runs
}
open_it() {
  # Others found that the car's window takes the touches only after it, or the Simulator, is opened again.
  for time in 1 2 3; do
    menu Disabled; sleep 4; menu CarPlay; sleep 12
    press && { echo "opened after $time"; return; }
  done
  for time in 1 2; do
    osascript -e 'tell application "Simulator" to quit'; sleep 6
    open -a "$(xcode-select -p)/Applications/Simulator.app" --args -CurrentDeviceUDID "$phone"; sleep 15
    [ -n "$(where)" ] || { menu CarPlay; sleep 12; }
    press && { echo "opened after the Simulator's restart $time"; return; }
  done
  car 0-dopo-tocco; screencapture -x "$out/mac-chiusa.png"
  echo "--- what SimulatorKit can send"
  local kit; kit="$(xcode-select -p)/Library/PrivateFrameworks/SimulatorKit.framework/Versions/A/SimulatorKit"
  xcrun nm -gU "$kit" 2>/dev/null | grep " _Indigo" | cut -c18-
  for symbol in _IndigoHIDMessageForMouseNSEvent _IndigoHIDTargetForScreen; do
    echo "--- $symbol"; xcrun otool -arch arm64 -tV -p "$symbol" "$kit" 2>/dev/null | head -90 | cut -f2-
  done
  echo "::warning::not opened"
}
open_it
sleep 8; car 0-aperta
runs > /dev/null || { said; exit 0; }
sleep 12
names=(- 1-home 2-home-mix 3-home-scelti 4-home-recenti 5-playlist 6-playlist-aperta 7-preferiti 8-in-riproduzione 9-coda 10-brano-dalla-coda 11-fine)
for step in 1 2 3 4 5 6 7 8 9 10 11; do
  echo "$step" > "$data/Documents/step"
  case $step in 8) sleep 3; car 8-dopo-3; sleep 14 ;; 10) sleep 9 ;; *) sleep 5 ;; esac
  car "${names[$step]}"
done
# The same with the app on the iPhone's screen too, to tell the car's faults from the simulator's.
xcrun simctl launch "$phone" $id > /dev/null; sleep 8; echo 12 > "$data/Documents/step"; sleep 12; car 12-anche-sul-telefono
xcrun simctl io "$phone" screenshot "$out/telefono.png" > /dev/null 2>&1
screencapture -x "$out/mac.png"
said
for report in $(ls -t ~/Library/Logs/DiagnosticReports 2>/dev/null | grep -i "seaglass.*ips" | head -2); do echo "=== $report"; head -c 9000 ~/Library/Logs/DiagnosticReports/$report; done; exit 0
