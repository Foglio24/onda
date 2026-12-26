#!/usr/bin/env bash
# "Ascolta insieme" in the Mac app for real (LaunchScene "room"), on Apple's player and on Seaglass's engine, with a
# room made up in the app: how far the player is from where the room is, how many times it jumps, and what it does of
# what the others ask. Tools/RoomCheck checks the room's logic, and its connection to the service.
# Usage: bash Tools/RoomScene/run.sh <Seaglass.app>
set -uo pipefail
app="$1"
log="$(mktemp "${TMPDIR:-/tmp}/room-scene.XXXXXX")"
trap 'rm -f "$log"' EXIT

pkill -x Seaglass 2>/dev/null
sleep 1
NSUnbufferedIO=YES "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene room >"$log" 2>&1 &
pid=$!
for _ in $(seq 1 480); do
  grep -q "^room-scene: done" "$log" && break
  kill -0 "$pid" 2>/dev/null || { echo "::error::The app quit during the scene"; break; }
  sleep 1
done
kill "$pid" 2>/dev/null
grep -E "^room-" "$log"
grep -q "^room-scene: PASS" "$log" && exit 0
echo "::error::Listening together didn't pass"
tail -40 "$log"
exit 1
