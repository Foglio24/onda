#!/usr/bin/env bash
# Opens Seaglass from a simulated car's screen, with the app closed on the iPhone, and photographs each page.
set -uo pipefail
app="$1"; out="$2"; mkdir -p "$out"
id=com.onda.player
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
every = [d for runtime, list_ in sorted(json.load(sys.stdin)["devices"].items()) if "iOS" in runtime for d in list_]
print([d for d in every if d["name"].startswith("iPhone 1")][-1]["udid"])')
said() { xcrun simctl spawn "$phone" log show --last 3m --style compact --predicate 'eventMessage CONTAINS "CARTRY" AND process == "Seaglass"' 2>/dev/null | grep -o "CARTRY.*"; }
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
open_it() {
  # Does a touch reach the iPhone? Its Safari is in the dock.
  ./touch 483 655; sleep 5; xcrun simctl io "$phone" screenshot "$out/0-telefono-tocco.png" > /dev/null 2>&1
  xcrun simctl spawn "$phone" launchctl list | grep -i "mobilesafari" | grep -v "^-" && echo "touches reach the iPhone"
  echo "--- what the car's window says it holds"
  ax 'get {role, name, description} of every UI element of (first window whose name contains "CarPlay")'
  ax 'get {role, name, description} of entire contents of (first window whose name contains "CarPlay")'
  ax 'click (first UI element of entire contents of (first window whose name contains "CarPlay") whose description contains "Seaglass")'
  runs && { echo "opened by its name"; return; }
  echo "--- the window first, then the icon"
  ./touch $((x + 200)) $((y + 16)); sleep 1; ./touch $((x + 27 + 101)) $((y + 60 + 141)); runs && { echo "opened by a second touch"; return; }
  echo "--- without the frame"
  ax 'click menu item "Show Device Bezels" of menu 1 of menu bar item "Window" of menu bar 1'; sleep 3
  screencapture -x "$out/mac-senza-cornice.png"
  ax 'get {name, position, size} of every window'
  local w; w=$(ax 'get position of (first window whose name contains "CarPlay")'); local h; h=$(ax 'get size of (first window whose name contains "CarPlay")')
  local wx=${w%%,*} wy=${w##*, } ww=${h%%,*} wh=${h##*, }
  ./touch $((wx + ww * 202 / 800)) $((wy + wh - ww * 480 / 800 + ww * 282 / 800)); runs && { echo "opened without the frame"; return; }
  echo "--- what SimulatorKit can send"
  local kit; kit=$(find "$(xcode-select -p)" -name SimulatorKit -type f 2>/dev/null | head -1); echo "$kit"
  xcrun nm -gU "$kit" 2>/dev/null | grep -i "indigo\|HIDClient" | cut -c18- | head -60
  xcrun simctl io "$phone" enumerate 2>&1 | grep -i "screen\|port:\|class\|UUID" | head -40
  echo "::warning::not opened"
}
open_it
sleep 8; car 0-aperta
runs > /dev/null || { said; exit 0; }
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
for report in $(ls -t ~/Library/Logs/DiagnosticReports 2>/dev/null | grep -i "seaglass.*ips" | head -2); do echo "=== $report"; head -c 9000 ~/Library/Logs/DiagnosticReports/$report; done; exit 0
