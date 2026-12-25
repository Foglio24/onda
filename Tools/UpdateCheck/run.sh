#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
work="$(mktemp -d "${TMPDIR:-/tmp}/onda-update-check.XXXXXX")"
trap 'rm -rf "$work"' EXIT
# A release's description file as CI writes it (Tools/release_manifest.py), for the app to read.
printf '## Fixed\n- Something.\n' > "$work/notes.md"
printf 'an ipa' > "$work/Seaglass.ipa"
printf 'a mac app' > "$work/Seaglass-mac.zip"
python3 Tools/release_manifest.py v1.38.1 "$work/notes.md" "$work/Seaglass.ipa" "$work/Seaglass-mac.zip" > "$work/manifest.json"
if python3 Tools/release_manifest.py main "$work/notes.md" "$work/Seaglass.ipa" > /dev/null 2>&1; then
  echo "FAIL: release_manifest.py accepted a tag that isn't a version"; exit 1
fi
# Twice: as GitHub's version and as TestFlight's (project.yml turns SEAGLASS_DISTRIBUTION into TESTFLIGHT).
for condition in GITHUB TESTFLIGHT; do
  swiftc -O -D "$condition" Seaglass/Services/ReleaseNotes.swift Seaglass/Services/Distribution.swift \
    Tools/UpdateCheck/main.swift -o "$work/check-$condition"
  "$work/check-$condition" "$work/manifest.json"
done
bash Tools/UpdateDownloadCheck/run.sh
