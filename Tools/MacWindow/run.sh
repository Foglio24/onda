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
cat > "$tool/screen.swift" <<'SWIFT'
import CoreGraphics
let display = CGMainDisplayID()
let modes = (CGDisplayCopyAllDisplayModes(display, nil) as? [CGDisplayMode] ?? []).filter { $0.isUsableForDesktopGUI() }
print("modes:", Set(modes.map { "\($0.width)x\($0.height)" }).sorted())
if CommandLine.arguments.count > 1, let largest = modes.max(by: { $0.width * $0.height < $1.width * $1.height }) {
    var change: CGDisplayConfigRef?
    CGBeginDisplayConfiguration(&change)
    CGConfigureDisplayWithDisplayMode(change, display, largest, nil)
    print("set:", CGCompleteDisplayConfiguration(change, .forSession).rawValue)
}
print("screen:", CGDisplayBounds(display))
SWIFT
swiftc "$tool/screen.swift" -o "$tool/screen" || exit 1
one() { # <size> <half seconds> [more arguments]: opens, says what window there is, closes
  local size="$1" tries="$2"; shift 2
  "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene library-playlist -theme.style seaglass -SeaglassWindowSize "$size" "$@" >/dev/null 2>&1 &
  local found="" i
  for i in $(seq 1 "$tries"); do found=$("$tool/windows"); [ -n "$found" ] && break; sleep 0.5; done
  sleep 1.5; pkill -x Seaglass; for i in $(seq 1 20); do pgrep -x Seaglass >/dev/null || break; sleep 0.2; done
  echo "${found:-NONE}"
}
echo "first: $(one 960x640 40)"
"$tool/screen"
for round in 1 2; do
  one 960x640 20 >/dev/null; echo "window: nothing: $(one 1440x900 14)"
  one 960x640 20 >/dev/null; echo "window: ignoring the state: $(one 1440x900 14 -ApplePersistenceIgnoreState YES)"
done 2>&1 | grep -v Terminated
"$tool/screen" larger
for round in 1 2 3; do
  one 960x640 20 >/dev/null; echo "window: on the larger screen: $(one 1440x900 14)"
done 2>&1 | grep -v Terminated
