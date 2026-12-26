#!/usr/bin/env bash
# A playlist open in the Mac app (LaunchScene "library-playlist"), several times and at two sizes: its window comes on
# screen and the app then rests. On macOS 27 the page's head was laid out for ever: the app froze, with no window.
# Usage: bash Tools/MacPageCheck/run.sh <Seaglass.app>
set -uo pipefail
app="$1"
work=$(mktemp -d)
trap 'pkill -9 -x Seaglass 2>/dev/null; rm -rf "$work"' EXIT
cat > "$work/windows.swift" <<'SWIFT'
import CoreGraphics
let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] ?? []
for window in list where (window[kCGWindowOwnerName as String] as? String) == "Seaglass" && (window[kCGWindowLayer as String] as? Int) == 0 {
    let bounds = window[kCGWindowBounds as String] as? [String: Double] ?? [:]
    print("\(Int(bounds["Width"] ?? 0))x\(Int(bounds["Height"] ?? 0))", terminator: " ")
}
SWIFT
swiftc "$work/windows.swift" -o "$work/windows" || exit 1

failed=0
opens() { # <scene> [more launch arguments]
  local window="" cpu="" pid
  "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -theme.style seaglass -SeaglassScene "$@" >/dev/null 2>&1 &
  pid=$!
  for _ in $(seq 1 40); do window=$("$work/windows"); [ -n "$window" ] && break; sleep 0.5; done
  # At rest within a few seconds: `ps` says how busy it was lately.
  for _ in $(seq 1 20); do
    cpu=$(ps -o %cpu= -p "$pid" | cut -d. -f1 | tr -d ' ')
    [ "${cpu:-100}" -lt 40 ] && break
    sleep 1
  done
  if [ -n "$window" ] && [ "${cpu:-100}" -lt 40 ]; then
    echo "mac-page: ok $* ($window, $cpu% busy)"
  else
    failed=1
    echo "::error::mac-page: $* froze (window: ${window:-none}, ${cpu:-?}% busy)"
    sample "$pid" 1 -mayDie 2>/dev/null | grep -E "in Seaglass\)|sizeThatFits" | head -30
  fi
  kill -9 "$pid" 2>/dev/null
  wait "$pid" 2>/dev/null
}
for _ in 1 2 3; do
  opens library-playlist
  opens library-playlist -SeaglassWindowSize 960x640
done
opens library-playlist -SeaglassWindowSize 1440x900
opens library-playlist-end
[ "$failed" -eq 0 ] && echo "mac-page: PASS"
exit "$failed"
