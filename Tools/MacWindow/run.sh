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
told=0
one() { # <scene> [more arguments]
  local scene="$1"; shift
  script -q "$tool/log" "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene "$scene" "$@" >/dev/null 2>&1 </dev/null &
  local found="" i
  for i in $(seq 1 24); do found=$("$tool/windows"); [ -n "$found" ] && break; sleep 0.5; done
  sleep 1.5; found=$("$tool/windows")
  echo "window: $scene $*: ${found:-NONE}"
  if [ -z "$found" ] && [ "$told" -lt 2 ]; then
    told=$((told + 1))
    echo "all of them: $("$tool/windows" all)"
    echo "--- its own output"; tail -20 "$tool/log"
    echo "--- the system's log"
    log show --last 16s --style compact --predicate 'process == "Seaglass" AND (subsystem CONTAINS "UIKit" OR subsystem CONTAINS "AppKit" OR subsystem CONTAINS "FrontBoard" OR category CONTAINS[c] "window" OR category CONTAINS[c] "scene" OR messageType >= 16)' 2>/dev/null | cut -c1-260 | tail -45
    sample Seaglass 1 -mayDie 2>/dev/null | grep -A45 "Call graph" | cut -c1-170 | head -45
  fi
  pkill -x Seaglass; for i in $(seq 1 20); do pgrep -x Seaglass >/dev/null || break; sleep 0.2; done
}
one home; one home
for round in 1 2; do
  one library-playlist
  one library-playlist -theme.style seaglass
  one library-playlist -SeaglassWindowSize 960x640
  one library-playlist -theme.style seaglass -SeaglassWindowSize 960x640
  one sidebar-demo -theme.style seaglass
  one library-playlist -theme.style seaglass -SeaglassWindowSize 960x640
  one sidebar-demo -SeaglassWindowSize 960x640
  one player-demo -SeaglassWindowSize 1440x900
  one library-playlist -SeaglassWindowSize 1440x900
  one library-playlist-end -SeaglassWindowSize 960x640
done
