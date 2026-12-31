#!/usr/bin/env bash
set -euo pipefail

apk="$(realpath "$1")"
out="$2"
root="$(cd "$(dirname "$0")" && pwd)"
export ANDROID_SERIAL="${ANDROID_SERIAL:-$("$ADB" get-serialno)}"
[[ "$ANDROID_SERIAL" == emulator-* ]] || { echo "Use an isolated Android emulator." >&2; exit 1; }
mkdir -p "$out"
cd "$out"
pkg=com.onda.seaglass
node "$root/room-probe.mjs" > room.log 2>&1 &
service=$!
capture=
finish() {
  if [[ -n "$capture" ]]; then
    kill -INT "$capture" 2>/dev/null || true
    wait "$capture" 2>/dev/null || true
  fi
  kill "$service" 2>/dev/null || true
  wait "$service" 2>/dev/null || true
}
trap finish EXIT
for _ in $(seq 1 10); do
  if grep -q '^Room probe listening$' room.log; then break; fi
  sleep 1
done
grep -q '^Room probe listening$' room.log

test -s "$apk"
for _ in $(seq 1 36); do
  ready="$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [[ "$ready" == 1 ]]; then break; fi
  sleep 5
done
[[ "$ready" == 1 ]]
# The fixture-only build and its room use loopback; Internet audio is disabled at the emulator.
"$ADB" shell cmd connectivity airplane-mode enable
"$ADB" shell svc wifi disable
"$ADB" reverse tcp:8789 tcp:8789
"$ADB" install -r -g "$apk"
"$ADB" shell pm clear "$pkg"
"$ADB" shell input keyevent 82
"$ADB" logcat -c
SDL_VIDEODRIVER=dummy "$SCRCPY" --no-window --no-video --no-playback --require-audio \
  --audio-source=output --audio-codec=raw --record=output.wav --time-limit=330 > capture.log 2>&1 &
capture=$!
sleep 3
if ! kill -0 "$capture" 2>/dev/null; then cat capture.log; exit 1; fi
"$ADB" shell am start -W -n "$pkg/.MainActivity" --es scene automix --es query room-probe
deadline=$((SECONDS + 298))
while ((SECONDS < deadline)); do
  "$ADB" logcat -d -v epoch -s 'RoomProbe:*' 'AutoMix:*' 'Transitions:*' 'AndroidRuntime:E' > player.log
  if grep -q 'Handing back' player.log; then
    sleep 26
    break
  fi
  sleep 2
done
"$ADB" logcat -d -v epoch -s 'RoomProbe:*' 'AutoMix:*' 'Transitions:*' 'AndroidRuntime:E' > player.log
"$ADB" exec-out screencap -p > phone.png
finish
trap - EXIT
ffprobe -v error -select_streams a:0 -show_entries stream=codec_name,duration \
  -of default=noprint_wrappers=1 output.wav
grep -E 'Host and a listening guest|BEAT_MATCHED|Taking over|Handing back' player.log
grep -q 'Host and a listening guest' player.log
grep -q 'BEAT_MATCHED' player.log
grep -q 'Handing back' player.log

python3 - <<'CHECK'
import json
from pathlib import Path

messages = [json.loads(line) for line in Path('room.log').read_text().splitlines() if line.startswith('{')]
assert any(m['kind'] == 'join' and m['identity'] == 2 and m['listened'] for m in messages), 'No listening guest entered'
states = [m for m in messages if m['kind'] == 'guest-now']
start = next(i for i, state in enumerate(states) if state['videoId'] == 'AutoMixA124' and state['playing'])
first_incoming = next(i for i, state in enumerate(states) if state['videoId'] == 'AutoMixB132' and state['playing'])
assert first_incoming > start
assert all(state['playing'] for state in states[start:first_incoming + 1]), 'Host reported a pause during the mix'
print(f'Guest received {len(states)} playback packets, including a playing handoff at {states[first_incoming]["position"]:.3f} s in the second track.')
CHECK
