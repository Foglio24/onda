#!/usr/bin/env bash
# Open only the car scene on a freshly seeded simulator and compare the external display pixels.
set -euo pipefail
app="$1"
out="$2"
mkdir -p "$out"
id=com.onda.player
probe=Tools/CarPlayCoverProbe
probe_python="${CAR_COVER_PROBE_PYTHON:-python3}"
phone="$(xcrun simctl list devices available -j | python3 -c '
import json, sys
devices = json.load(sys.stdin)["devices"]
for runtime, phones in sorted(devices.items(), reverse=True):
    if "iOS" in runtime:
        preferred = [d for d in phones if d["name"] == "iPhone 17 Pro"]
        any_phone = [d for d in phones if d["name"].startswith("iPhone")]
        if preferred or any_phone:
            print((preferred or any_phone)[0]["udid"])
            break')"
test -n "$phone"
xcrun simctl boot "$phone" 2>/dev/null || true
xcrun simctl bootstatus "$phone" -b
xcrun simctl install "$phone" "$app"
data="$(xcrun simctl get_app_container "$phone" "$id" data)"
"$probe_python" "$probe/artwork.py" seed "$data"

touch_tool="$RUNNER_TEMP/car-cover-touch"
swiftc -O "$probe/touch.swift" -o "$touch_tool"
sim="$(xcode-select -p)/Applications/Simulator.app"
open -a "$sim" --args -CurrentDeviceUDID "$phone"
sleep 12
menu() {
  osascript -e 'tell application "Simulator" to activate'     -e "tell application \"System Events\" to tell process \"Simulator\" to click menu item \"$1\" of menu 1 of menu item \"External Displays\" of menu 1 of menu bar item \"I/O\" of menu bar 1" >/dev/null
}
frame() {
  osascript -e 'tell application "System Events" to tell process "Simulator" to get {position, size} of (first window whose name contains "CarPlay")' 2>/dev/null
}
log() {
  xcrun simctl spawn "$phone" log show --last 6m --style compact --predicate     'process == "Seaglass" AND eventMessage CONTAINS "CAR-COVER-PROBE"' > "$out/scene.log"
}
capture() { xcrun simctl io "$phone" screenshot --display=external "$1" >/dev/null; }

for attempt in 1 2 3; do
  menu Disabled || true
  sleep 4
  menu CarPlay
  sleep 9
  placement="$(frame)"
  capture "$out/car-before.png"
  # Convert launcher coordinates from the external screenshot to the current Simulator window scale.
  if [[ ! "$placement" =~ ^(-?[0-9]+),[[:space:]]*(-?[0-9]+),[[:space:]]*([0-9]+),[[:space:]]*([0-9]+)$ ]]; then
    echo "Unexpected CarPlay window placement: $placement" >&2
    exit 1
  fi
  x=${BASH_REMATCH[1]} y=${BASH_REMATCH[2]} width=${BASH_REMATCH[3]} height=${BASH_REMATCH[4]}
  top=$(( y + height - width * 480 / 800 ))
  echo "CarPlay window: ${width}×${height} at ${x},${y}; content starts at y=${top}"
  if (( attempt == 2 )); then
    "$touch_tool" "$(( x + width * 52 / 800 ))" "$(( top + width * 203 / 800 ))"
  else
    "$touch_tool" "$(( x + width * 201 / 800 ))" "$(( top + width * 282 / 800 ))"
  fi
  for _ in $(seq 1 8); do
    sleep 3
    log
    if grep -Fq 'CAR-COVER-PROBE car scene; phone foreground false' "$out/scene.log"; then
      xcrun simctl io "$phone" screenshot "$out/phone-unopened.png" >/dev/null
      for _ in $(seq 1 5); do
        capture "$out/car-home.png"
        if "$probe_python" "$probe/artwork.py" check "$out/car-before.png" "$out/car-home.png" "$out/car-viewport.png" | tee "$out/pixels.txt"; then
          exit 0
        fi
        sleep 2
      done
      exit 1
    fi
  done
  echo "CarPlay launch attempt $attempt did not connect"
done
cat "$out/scene.log"
echo "CarPlay did not open from its own screen while the phone scene was inactive" >&2
exit 1
