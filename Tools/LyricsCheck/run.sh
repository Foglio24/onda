#!/usr/bin/env bash
# The lyrics' logic (Seaglass/Services/LyricsText.swift): word and line timing, the best of several
# versions, the lyrics kept with the downloads, YouTube Music's lyrics tab. Invented lines only.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-lyrics-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Services/JSON.swift Seaglass/Services/LyricsText.swift Tools/LyricsCheck/main.swift -o "$binary"
"$binary"
