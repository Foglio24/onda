#!/usr/bin/env bash
# Temporary: with which launch arguments does the Mac app's window not come on screen on macOS 27?
# Usage: bash Tools/MacWindow/run.sh <Seaglass.app>
set -uo pipefail
app="$1"; tool=$(mktemp -d)
cat > "$tool/windows.swift" <<'SWIFT'
import CoreGraphics
let all = CommandLine.arguments.count > 1
let list = CGWindowListCopyWindowInfo(all ? [.optionAll] : [.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] ?? []
for window in list where (window[kCGWindowOwnerName as String] as? String) == "Seaglass" && (all || (window[kCGWindowLayer as String] as? Int) == 0) {
    let b = window[kCGWindowBounds as String] as? [String: Double] ?? [:]
    print("\(Int(b["Width"] ?? 0))x\(Int(b["Height"] ?? 0))@\(Int(b["X"] ?? 0)),\(Int(b["Y"] ?? 0))", all ? "layer \(window[kCGWindowLayer as String] ?? "?") alpha \(window[kCGWindowAlpha as String] ?? "?") on \(window[kCGWindowIsOnscreen as String] ?? 0)" : "", terminator: all ? "; " : " ")
}
SWIFT
swiftc "$tool/windows.swift" -o "$tool/windows" || exit 1
busy() { ps -o %cpu= -p "$(pgrep -x Seaglass | head -1)" 2>/dev/null | tr -d ' '; }
one() { # <app> <label> <seconds> <scene> [more arguments]
  local app="$1" label="$2" seconds="$3" scene="$4"; shift 4
  script -q "$tool/log" "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene "$scene" "$@" >/dev/null 2>&1 </dev/null &
  sleep "$seconds"
  echo "window: $label $scene $*: $("$tool/windows") cpu $(busy)"
  if [ -n "${TELL:-}" ]; then
    sample Seaglass 2 -mayDie -file "$tool/sample.txt" >/dev/null 2>&1
    echo "--- the app's own frames, and the deepest ones"
    grep -E "\(in Seaglass\)" "$tool/sample.txt" | sed -E 's/^[ +!:|]*//' | cut -c1-230 | sort | uniq -c | sort -rn | head -40
    awk '/Call graph/{on=1} /Total number in stack/{on=0} on' "$tool/sample.txt" | awk '/main-thread/{on=1;print;next} /Thread_/{on=0} on' | sed -E 's/^[ +!:|]*//' | cut -c1-200 | sed -n '30,230p'
    echo "--- most seen"; sed -n '/Sort by top of stack/,$p' "$tool/sample.txt" | head -25
  fi
  pkill -9 -x Seaglass; for i in $(seq 1 20); do pgrep -x Seaglass >/dev/null || break; sleep 0.2; done
}
old="$tool/old"; mkdir "$old"
curl -sSL -o "$tool/old.zip" https://github.com/Foglio24/onda/releases/download/v1.53.5/Seaglass-mac.zip && ditto -x -k "$tool/old.zip" "$old"
old="$old/Seaglass.app"
one "$app" new 12 home
TELL=1 one "$app" new 14 library-playlist
one "$old" 1.53.5 14 library-playlist
one "$old" 1.53.5 14 library-playlist-end
one "$app" new 14 library-playlist-end
one "$app" new 14 library-playlist -theme.style classic
one "$app" new 14 library-playlist -theme.style onda
one "$app" new 14 library-playlist -theme.mode light
one "$app" new 14 library-playlist -SeaglassShuffled YES
TELL=1 one "$app" new 80 mix-order
one "$app" new 14 history
one "$app" new 14 library-playlist
