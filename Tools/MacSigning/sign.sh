#!/usr/bin/env bash
# Signs the Mac app with the owner's Developer ID certificate and has Apple notarize it, so that it opens
# like any other app downloaded from the web:
#   bash Tools/MacSigning/sign.sh Seaglass-mac.zip
# The zip is replaced by the signed one. Needs MACOS_CERTIFICATE_P12 (the certificate and its key, in
# base64), MACOS_CERTIFICATE_PASSWORD, and the App Store Connect key TestFlight uploads with (credentials.py).
set -euo pipefail
zip="$1"
umask 077
work="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/seaglass-mac.XXXXXX")"
keychain="$work/signing.keychain-db"
trap 'security delete-keychain "$keychain" 2>/dev/null || true; rm -rf "$work"' EXIT
fail() { echo "::error::$1"; exit 1; }

# The logs are public, and the certificate is a person's: its name is in the signature for whoever looks at
# the app, not here.
anonymous() {
  sed -E -e 's/(Developer ID [A-Za-z]+): [^(]*/\1: *** /g' \
         -e 's/([Tt]eam:? )["“][^"”]*["”]/\1"***"/g' \
         -e 's/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/***/g'
}
# Runs a command; what it says comes out only if it fails, without the name.
quietly() {
  "$@" > "$work/said.log" 2>&1 || { anonymous < "$work/said.log" | tail -30; return 1; }
}

for name in APPLE_TEAM_ID APPSTORE_KEY_ID APPSTORE_ISSUER_ID MACOS_CERTIFICATE_PASSWORD; do
  printf -v "$name" '%s' "$(tr -d '[:space:]' <<< "${!name:-}")"
  export "${name?}"
done
[ -n "${MACOS_CERTIFICATE_P12:-}" ] || fail "MACOS_CERTIFICATE_P12 is missing: the certificate's text (HANDOFF.md, Mac signature)"
[ -n "$MACOS_CERTIFICATE_PASSWORD" ] || fail "MACOS_CERTIFICATE_PASSWORD is missing (HANDOFF.md, Mac signature)"
key="$work/AuthKey.p8"
python3 Tools/TestFlight/credentials.py "$key"

# A keychain of this run's own, locked with a password nobody knows.
tr -d '[:space:]' <<< "$MACOS_CERTIFICATE_P12" | base64 --decode > "$work/certificate.p12" 2>/dev/null \
  || fail "MACOS_CERTIFICATE_P12 isn't whole: paste its text again"
secret="$(openssl rand -hex 24)"
security create-keychain -p "$secret" "$keychain"
security set-keychain-settings -lut 7200 "$keychain"
security unlock-keychain -p "$secret" "$keychain"
quietly security import "$work/certificate.p12" -k "$keychain" -f pkcs12 -P "$MACOS_CERTIFICATE_PASSWORD" -T /usr/bin/codesign \
  || fail "The certificate doesn't open: wrong password, or a text not whole"
quietly security import Tools/MacSigning/DeveloperIDG2CA.cer -k "$keychain" || true
quietly security set-key-partition-list -S apple-tool:,apple: -s -k "$secret" "$keychain" || fail "The key can't be used by codesign"
IFS=$'\n' read -r -d '' -a others < <(security list-keychains -d user | sed -E 's/^ *"(.*)"$/\1/' && printf '\0')
security list-keychains -d user -s "$keychain" "${others[@]}"
identity="$(security find-identity -v -p codesigning "$keychain" | sed -nE 's/^ *[0-9]+\) ([0-9A-F]{40}) "Developer ID Application: .*\(([A-Z0-9]+)\)"$/\1 \2/p' | head -1)"
[ -n "$identity" ] || fail "There is no valid Developer ID Application certificate with its key in MACOS_CERTIFICATE_P12"
[ "${identity#* }" = "$APPLE_TEAM_ID" ] || fail "The certificate is another team's, not APPLE_TEAM_ID's"

ditto -x -k "$zip" "$work/app"
app="$work/app/Seaglass.app"
quietly bash Tools/MacSigning/codesign.sh "$app" "${identity% *}" || fail "codesign refused the app: see above"

# Apple's check, which is automatic: it looks for malware and for what a signature lacks.
ditto -c -k --keepParent "$app" "$work/notarize.zip"
notary=(--key "$key" --key-id "$APPSTORE_KEY_ID" --issuer "$APPSTORE_ISSUER_ID")
xcrun notarytool submit "$work/notarize.zip" "${notary[@]}" --wait --timeout 60m --output-format json \
  > "$work/notary.json" 2> "$work/notary.log" || true
field() { python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1])).get(sys.argv[2], ""))' "$work/notary.json" "$1" 2>/dev/null || true; }
status="$(field status)"
echo "Apple's notary service: ${status:-no answer}"
if [ "$status" != Accepted ]; then
  anonymous < "$work/notary.log" | tail -20
  anonymous < "$work/notary.json" | tail -20
  id="$(field id)"
  [ -z "$id" ] || xcrun notarytool log "$id" "${notary[@]}" 2>&1 | anonymous | head -80 || true
  fail "Apple didn't notarize the app"
fi
quietly xcrun stapler staple "$app" || fail "Apple's ticket couldn't be attached to the app"

# What a Mac that downloads it will ask.
quietly codesign --verify --deep --strict "$app" || fail "The signature isn't valid"
codesign --display --verbose=4 "$app" > "$work/signature.txt" 2>&1
grep -q "^TeamIdentifier=$APPLE_TEAM_ID$" "$work/signature.txt" || fail "The app isn't signed by the team"
grep -q "^Timestamp=" "$work/signature.txt" || fail "The signature has no date"
grep -Eq "^CodeDirectory .*flags=[^ ]*runtime" "$work/signature.txt" || fail "The app isn't under the hardened runtime"
if codesign --display --entitlements - --xml "$app" 2>/dev/null | grep -Eq "disable-library-validation|get-task-allow"; then
  fail "The app was signed with the checks' permissions"
fi
spctl --assess --type execute --verbose=4 "$app" > "$work/gatekeeper.txt" 2>&1 || true
grep -q ": accepted" "$work/gatekeeper.txt" && grep -q "source=Notarized Developer ID" "$work/gatekeeper.txt" \
  || { anonymous < "$work/gatekeeper.txt"; fail "Gatekeeper wouldn't open the app"; }

rm -f "$zip"
ditto -c -k --sequesterRsrc --keepParent "$app" "$zip"
echo "Signed with Developer ID, notarized by Apple, accepted by Gatekeeper."
