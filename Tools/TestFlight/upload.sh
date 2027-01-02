#!/usr/bin/env bash
# Signs an archive prepared by prepare.sh with the App Store Connect key and uploads it to TestFlight:
# internal testers get it at once, the public link's after Apple's review.
#   bash Tools/TestFlight/upload.sh Seaglass.xcarchive [testflight|testflight_internal]
# Needs APPLE_TEAM_ID, APPSTORE_KEY_ID, APPSTORE_ISSUER_ID and APPSTORE_PRIVATE_KEY (credentials.py).
# Apple keeps the distribution certificate and signs for the key: no certificate is stored here.
set -euo pipefail
archive="$1"
edition="${2:-testflight}"
umask 077
work="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/seaglass-testflight.XXXXXX")"
trap 'rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }

source_app="$archive/Products/Applications/Seaglass.app"
archive_edition=$(/usr/libexec/PlistBuddy -c 'Print :SeaglassDistribution' "$source_app/Info.plist")
[ "$archive_edition" = "$edition" ] || fail "The archive does not match the requested TestFlight edition"
case "$edition" in
  testflight) internal_only=false; downloads=no ;;
  testflight_internal) internal_only=true; downloads=yes ;;
  *) fail "Unknown TestFlight edition" ;;
esac
bash Tools/check_downloads.sh "$source_app" "$downloads"

# Pasted by hand, sometimes with a space or a line break after them.
for name in APPLE_TEAM_ID APPSTORE_KEY_ID APPSTORE_ISSUER_ID; do
  printf -v "$name" '%s' "$(tr -d '[:space:]' <<< "${!name:-}")"
  export "${name?}"
done
key="$work/AuthKey.p8"
python3 Tools/TestFlight/credentials.py "$key"
openssl pkey -in "$key" -noout 2>/dev/null || fail "APPSTORE_PRIVATE_KEY isn't a complete key: paste the whole .p8 file again"

# The logs are public, and the account is a person's: Apple's messages name it in the certificate
# ("Apple Distribution: Name (TEAM)") and in the team ("Team "Name""). Xcode writes to a file, and only
# this comes out of it.
anonymous() {
  sed -E -e 's/((Apple|iPhone|iOS) (Distribution|Development)|Developer ID [A-Za-z]+): [^(]*/\1: *** /g' \
         -e 's/([Tt]eam:? )["“][^"”]*["”]/\1"***"/g' \
         -e 's/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/***/g'
}

# The method, team and testing audience are the same both times: first the signed app comes here to be
# checked, then the same archive goes to App Store Connect.
export_archive() {
  local destination="$1" log="$work/$1.log"
  cat > "$work/$destination.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>method</key><string>app-store-connect</string>
	<key>destination</key><string>$destination</string>
	<key>teamID</key><string>$APPLE_TEAM_ID</string>
	<key>signingStyle</key><string>automatic</string>
	<key>testFlightInternalTestingOnly</key><$internal_only/>
	<key>manageAppVersionAndBuildNumber</key><false/>
	<key>uploadSymbols</key><true/>
</dict>
</plist>
PLIST
  if ! xcodebuild -exportArchive -archivePath "$archive" -exportPath "$work/$destination" \
      -exportOptionsPlist "$work/$destination.plist" -allowProvisioningUpdates \
      -authenticationKeyPath "$key" -authenticationKeyID "$APPSTORE_KEY_ID" \
      -authenticationKeyIssuerID "$APPSTORE_ISSUER_ID" > "$log" 2>&1; then
    grep -iE "error|invalid|missing|requires|unable|not (found|allowed|registered)" "$log" | anonymous | sort -u | head -40 || true
    fail "$2"
  fi
}

export_archive export "Apple didn't sign the app: see above, and HANDOFF.md (TestFlight)"
mkdir "$work/signed"
unzip -q "$work"/export/*.ipa -d "$work/signed"
app="$work/signed/Payload/Seaglass.app"
codesign --verify --deep --strict "$app"
bash Tools/check_downloads.sh "$app" "$downloads"
for bundle in "$app" "$app/PlugIns/SeaglassWidgets.appex"; do
  name="$(basename "$bundle")"
  signed="$(codesign --display --entitlements - --xml "$bundle" 2>/dev/null)"
  grep -q "group.com.onda.player" <<< "$signed" || fail "$name was signed without its App Group: the widgets would stay empty"
  signer="$(codesign --display --verbose=2 "$bundle" 2>&1)"
  grep -q "^Authority=Apple Distribution" <<< "$signer" || fail "$name isn't signed for distribution"
done
# Apple grants it to this account: it's in the profile once "CarPlay Audio App" is on in the App ID's Capabilities.
codesign --display --entitlements - --xml "$app" 2>/dev/null | grep -q "com.apple.developer.carplay-audio" \
  || fail "The app was signed without CarPlay's entitlement: is CarPlay Audio App on for com.onda.player (Identifiers)?"
codesign --display --entitlements - --xml "$app" 2>/dev/null | grep -q "com.apple.developer.siri" \
  || fail "The app was signed without Siri's entitlement: is Siri on for com.onda.player (Identifiers)?"
python3 Tools/check_privacy.py "$app"
python3 Tools/TestFlight/carplay.py --check "$app/Info.plist"
echo "Signed by Apple, with its App Group, CarPlay and Siri."

export_archive upload "App Store Connect refused the upload: see above"
if [ "$internal_only" = true ]; then
  echo "Uploaded for TestFlight internal testing only."
else
  echo "Uploaded. Apple takes a few minutes to process it, then it's in TestFlight."
fi
