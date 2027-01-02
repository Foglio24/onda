#!/usr/bin/env bash
# Gets an unsigned archive of Seaglass ready to be signed for TestFlight, after checking that it's what
# Apple accepts and what the testers should have:
#   bash Tools/TestFlight/prepare.sh Seaglass.xcarchive [testflight|testflight_internal]
set -euo pipefail
archive="$1"
edition="${2:-testflight}"
app="$archive/Products/Applications/Seaglass.app"
widgets="$app/PlugIns/SeaglassWidgets.appex"
fail() { echo "::error::$1"; exit 1; }
value() { /usr/libexec/PlistBuddy -c "Print :$2" "$1/Info.plist" 2>/dev/null || true; }

test -x "$app/Seaglass" || fail "The archive has no app"
test -x "$widgets/SeaglassWidgets" || fail "The widgets aren't in the app"
test ! -e "$app/PlugIns/SeaglassMac.bundle" || fail "The Mac's plug-in is in the iPhone app"
test "$(value "$app" SeaglassDistribution)" = "$edition" || fail "The archive has the wrong SeaglassDistribution"
case "$edition" in
  testflight) bash Tools/check_downloads.sh "$app" no ;;
  testflight_internal) bash Tools/check_downloads.sh "$app" yes ;;
  *) fail "Unknown TestFlight edition" ;;
esac
test "$(value "$app" ITSAppUsesNonExemptEncryption)" = false || fail "ITSAppUsesNonExemptEncryption isn't declared"
# App Store Connect wants the same version and build in the app and in what it holds.
for key in CFBundleShortVersionString CFBundleVersion; do
  test -n "$(value "$app" $key)" || fail "The app has no $key"
  test "$(value "$app" $key)" = "$(value "$widgets" $key)" || fail "$key differs between the app and the widgets"
done
python3 Tools/check_privacy.py "$app"
python3 Tools/TestFlight/carplay.py --check "$app/Info.plist"

# The archive is built without a signature, so its binaries don't say which App Group they share, nor that the
# app is a CarPlay one, and the signing below takes that from them: written with an ad hoc signature, which Apple's replaces.
# (Archiving with Xcode's automatic signing would ask for a development profile, and Apple makes one
# only for an account with a registered device.)
codesign --force --sign - --timestamp=none --entitlements Entitlements/SeaglassWidgets.entitlements "$widgets"
codesign --force --sign - --timestamp=none --entitlements Entitlements/SeaglassTestFlight.entitlements "$app"
codesign --verify --deep --strict "$app"
for bundle in "$app" "$widgets"; do
  signed="$(codesign --display --entitlements - --xml "$bundle" 2>/dev/null)"
  grep -q "group.com.onda.player" <<< "$signed" || fail "$(basename "$bundle") has no App Group"
done
codesign --display --entitlements - --xml "$app" 2>/dev/null | grep -q "com.apple.developer.carplay-audio" || fail "The app has no CarPlay entitlement"
codesign --display --entitlements - --xml "$app" 2>/dev/null | grep -q "com.apple.developer.siri" || fail "The app has no Siri entitlement"
echo "Seaglass $(value "$app" CFBundleShortVersionString) ($(value "$app" CFBundleVersion)) is ready to be signed."
