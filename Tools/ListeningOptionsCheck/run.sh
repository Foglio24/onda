#!/usr/bin/env bash
# The rules behind Settings › Playback's and Storage's options (Seaglass/Services/ListeningOptions.swift):
# the pause at volume zero, what counts as listened to, the new releases; and the sleep timer's end
# (Seaglass/Player/SleepFade.swift).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-listening-options-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/Track.swift Seaglass/Services/ListeningOptions.swift Seaglass/Player/SleepFade.swift \
  Tools/ListeningOptionsCheck/main.swift -o "$binary"
"$binary"
