#!/usr/bin/env bash
# How long the app takes to draw its first page, over a few launches, on the newest iPhone simulator of this machine.
# One slower than five seconds is sampled, to see what it was doing.
# Usage: bash Tools/LaunchTime/run.sh <launches> <output folder> <name>=<Seaglass.app>...
set -uo pipefail
launches="$1"; out="$2"; shift 2
mkdir -p "$out"
cat > "$out/drawn.py" <<'PY'
import struct, sys
data = open(sys.argv[1], "rb").read()
start, = struct.unpack_from("<I", data, 10)
width, height = struct.unpack_from("<ii", data, 18)
bits, = struct.unpack_from("<H", data, 28)
step = bits // 8
row = (width * bits + 31) // 32 * 4
rows = range(abs(height))
# Without the status bar.
rows = [r for r in rows if (r if height > 0 else -height - 1 - r) < abs(height) * 0.9]
brightest = max(max(data[start + r * row + x * step + c] for c in range(3)) for r in rows for x in range(width))
darkest = min(min(data[start + r * row + x * step + c] for c in range(3)) for r in rows for x in range(width))
sys.exit(0 if brightest - darkest > 24 else 1)
PY
device=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
found = [(tuple(int(n) for n in runtime.split("iOS-")[1].split("-")), d["udid"], d["name"]) for runtime, devices in json.load(sys.stdin)["devices"].items() if "iOS-" in runtime
         for d in devices if d["name"].startswith("iPhone") and "Pro" in d["name"] and "Max" not in d["name"]]
found.sort()
print(found[-1][1]); print(found[-1][0], found[-1][2], file=sys.stderr)')
xcrun simctl boot "$device"; xcrun simctl bootstatus "$device" >/dev/null
xcrun simctl ui "$device" appearance dark
now() { python3 -c 'import time; print(time.time())'; }
for pair in "$@"; do
  name="${pair%%=*}"; app="${pair#*=}"
  xcrun simctl uninstall "$device" com.onda.player 2>/dev/null
  xcrun simctl install "$device" "$app" || exit 1
  times=""
  for i in $(seq 1 "$launches"); do
    begun=$(now)
    pid=$(xcrun simctl launch --terminate-running-process "$device" com.onda.player -AppleLanguages "(it)" -SeaglassScene library -theme.style seaglass | awk '{print $2}')
    started=$(now); sampled=""
    while :; do
      xcrun simctl io "$device" screenshot "$out/shot.png" >/dev/null 2>&1
      seen=$(now)
      sips -s format bmp -Z 80 "$out/shot.png" --out "$out/shot.bmp" >/dev/null 2>&1
      python3 "$out/drawn.py" "$out/shot.bmp" && break
      waited=$(python3 -c "print(int($seen - $started))")
      if [ "$waited" -ge 4 ] && [ -z "$sampled" ]; then
        sampled=yes
        sample "$pid" 2 -file "$out/$name-$i.sample.txt" >/dev/null 2>&1
        cp "$out/shot.png" "$out/$name-$i.png"
      fi
      [ "$waited" -ge 40 ] && break
    done
    times="$times $(python3 -c "print('%.1f+%.1f' % ($started - $begun, $seen - $started))")"
  done
  echo "launch: $name:$times"
done
rm -f "$out"/shot.* "$out/drawn.py"
