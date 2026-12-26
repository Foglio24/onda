#!/usr/bin/env bash
# Temporary: on macOS 27 a window whose least size is larger than the one it had last (only CI asks for that) doesn't open.
# What has to be forgotten for it to open? Usage: bash Tools/MacWindow/run.sh <Seaglass.app>
set -uo pipefail
app="$1"; tool=$(mktemp -d)
cat > "$tool/windows.swift" <<'SWIFT'
import CoreGraphics
let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] ?? []
for window in list where (window[kCGWindowOwnerName as String] as? String) == "Seaglass" && (window[kCGWindowLayer as String] as? Int) == 0 {
    print(window[kCGWindowBounds as String] as? [String: Double] ?? [:])
}
SWIFT
swiftc "$tool/windows.swift" -o "$tool/windows" || exit 1
saved="$HOME/Library/Saved Application State/com.onda.player.savedState"
frames() { defaults export com.onda.player - 2>/dev/null | python3 -c 'import plistlib,sys; print("\n".join(k for k in plistlib.loads(sys.stdin.buffer.read()) if "Frame" in k or "Scene" in k))'; }
one() { # <size> <seconds>: opens, says what window there is, closes
  "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene library-playlist -theme.style seaglass -SeaglassWindowSize "$1" >/dev/null 2>&1 &
  local found="" i
  for i in $(seq 1 "$2"); do found=$("$tool/windows"); [ -n "$found" ] && break; sleep 0.5; done
  sleep 1.5; pkill -x Seaglass; for i in $(seq 1 20); do pgrep -x Seaglass >/dev/null || break; sleep 0.2; done
  echo "${found:-NONE}"
}
forget_frames() { frames | while read -r key; do defaults delete com.onda.player "$key"; done; }
echo "first: $(one 960x640 40)"
echo "kept: $(frames | tr '\n' ' ') $(ls -d "$saved" 2>/dev/null)"
for round in 1 2; do
  for way in nothing saved frames both; do
    one 960x640 20 >/dev/null
    case "$way" in saved|both) rm -rf "$saved";; esac
    case "$way" in frames|both) forget_frames;; esac
    echo "window: forgetting $way: $(one 1440x900 14)"
  done
done 2>&1 | grep -v Terminated
