#!/usr/bin/env bash
set -euo pipefail
binary="$(mktemp "${TMPDIR:-/tmp}/onda-playback-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O -parse-as-library Seaglass/Player/PlaybackState.swift Seaglass/Services/LyricsOrder.swift \
  Seaglass/App/CutStep.swift Seaglass/Services/StreamLead.swift Seaglass/Player/SystemCover.swift Tools/PlaybackCheck/main.swift -o "$binary"
"$binary"
