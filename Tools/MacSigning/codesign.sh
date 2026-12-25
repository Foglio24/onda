#!/usr/bin/env bash
# Signs the Mac app, what is inside it first, under macOS's hardened runtime (which notarization asks for)
# with only the permissions the app uses (Entitlements/SeaglassMac.entitlements):
#   bash Tools/MacSigning/codesign.sh <Seaglass.app> [<identity>]
# With no identity the signature is ad hoc, for CI's checks: they then run the app under the same runtime as
# the one published. Ad hoc code has no team, so that one alone may load a plug-in "of another team".
set -euo pipefail
app="$1"
identity="${2:--}"
entitlements="Entitlements/SeaglassMac.entitlements"
options=(--force --options runtime --sign "$identity")
if [ "$identity" = - ]; then
  work="$(mktemp -d "${TMPDIR:-/tmp}/seaglass-sign.XXXXXX")"
  trap 'rm -rf "$work"' EXIT
  cp "$entitlements" "$work/adhoc.entitlements"
  /usr/libexec/PlistBuddy -c "Add :com.apple.security.cs.disable-library-validation bool true" "$work/adhoc.entitlements" >/dev/null
  entitlements="$work/adhoc.entitlements"
  options+=(--timestamp=none)
else
  options+=(--timestamp)
fi
find "$app/Contents" -depth \( -name "*.framework" -o -name "*.dylib" -o -name "*.appex" -o -name "*.xpc" \) -print0 |
  while IFS= read -r -d '' code; do codesign "${options[@]}" "$code"; done
# The AppKit plug-in (menu bar, updates): there, and signed with the app.
test -x "$app/Contents/PlugIns/SeaglassMac.bundle/Contents/MacOS/SeaglassMac"
codesign "${options[@]}" "$app/Contents/PlugIns/SeaglassMac.bundle"
codesign "${options[@]}" --entitlements "$entitlements" "$app"
codesign --verify --deep --strict "$app"
