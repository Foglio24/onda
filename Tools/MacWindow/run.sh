#!/usr/bin/env bash
# Temporary: does Seaglass for Mac always open its window? Opens each app again and again, as the pictures' script does
# (its binary, closed with a signal) and as a person does (`open`, then Quit), and says how long the window took.
# Usage: bash Tools/MacWindow/run.sh <launches> <output folder> <name>=<Seaglass.app>...
set -uo pipefail
launches="$1"; out="$2"; shift 2
mkdir -p "$out"
cat > "$out/windows.swift" <<'SWIFT'
import CoreGraphics
let all = CommandLine.arguments.count > 1
let list = CGWindowListCopyWindowInfo(all ? [.optionAll] : [.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] ?? []
for window in list where (window[kCGWindowOwnerName as String] as? String) == "Seaglass" {
    let layer = window[kCGWindowLayer as String] as? Int ?? -1
    guard all || layer == 0 else { continue }
    print(window[kCGWindowNumber as String] ?? "?", "layer", layer, "on screen", window[kCGWindowIsOnscreen as String] ?? false,
          "alpha", window[kCGWindowAlpha as String] ?? "?", window[kCGWindowBounds as String] as? [String: Double] ?? [:])
}
SWIFT
swiftc -O "$out/windows.swift" -o "$out/windows" || exit 1
now() { python3 -c 'import time; print(time.time())'; }
sw_vers -productVersion
for pair in "$@"; do
  name="${pair%%=*}"; app="${pair#*=}"
  for mode in binary open; do
    times=""
    for i in $(seq 1 "$launches"); do
      size=960x640; [ $((i % 2)) = 0 ] && size=1440x900
      begun=$(now)
      if [ "$mode" = binary ]; then
        NSUnbufferedIO=YES "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene library-playlist \
          -theme.style seaglass -SeaglassWindowSize "$size" > "$out/last.log" 2>&1 &
      else
        open "$app"
      fi
      found=""
      while [ "$(python3 -c "print(int($(now) - $begun))")" -lt 20 ]; do
        found=$("$out/windows"); [ -n "$found" ] && break
        sleep 0.2
      done
      took=$(python3 -c "print('%.1f' % ($(now) - $begun))")
      if [ -z "$found" ]; then
        took="NONE"
        {
          echo "== $name $mode $i ($size)"; "$out/windows" all
          pid=$(pgrep -x Seaglass | head -1); echo "pid $pid, in front: $(lsappinfo front | xargs -I{} lsappinfo info -only name {} 2>/dev/null)"
          [ "$mode" = binary ] && tail -20 "$out/last.log"
          log show --last 30s --style compact --predicate 'process == "Seaglass" OR (process == "WindowServer" AND eventMessage CONTAINS "Seaglass") OR (process == "runningboardd" AND eventMessage CONTAINS "com.onda.player")' 2>/dev/null > "$out/$name-$mode-$i.log"
          grep -i -E "window|scene|activat|restor|order" "$out/$name-$mode-$i.log" | cut -c1-260 | head -60
        } | tee "$out/$name-$mode-$i.txt"
        [ -n "$(pgrep -x Seaglass)" ] && sample "$(pgrep -x Seaglass | head -1)" 1 -file "$out/$name-$mode-$i.sample.txt" >/dev/null 2>&1
        screencapture -x "$out/$name-$mode-$i.png"
        # What a click on the Dock's icon does.
        open "$app"; sleep 3; echo "opened again: $("$out/windows" | head -1)"
      fi
      sleep 1.5
      if [ "$mode" = binary ]; then
        pkill -x Seaglass
      else
        osascript -e 'tell application "Seaglass" to quit' >/dev/null 2>&1 || echo "(quit refused)"
      fi
      for _ in $(seq 1 25); do pgrep -x Seaglass >/dev/null || break; sleep 0.2; done
      pkill -9 -x Seaglass && echo "(had to be killed)"
      times="$times $took"
    done
    echo "window: $name $mode:$times"
  done
done 2>&1 | grep -v "Terminated: 15"
rm -f "$out/windows" "$out/windows.swift"
