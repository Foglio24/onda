#!/usr/bin/env bash
# The lyrics' logic (Seaglass/Services/LyricsText.swift): word and line timing, the best of several
# versions, the lyrics kept with the downloads, YouTube Music's lyrics tab; the lyrics moved earlier or later,
# a verse picked, and lyrics in Latin letters (LyricsTools.swift, LyricsRomanizer.swift). Invented lines only.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-lyrics-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Services/JSON.swift Seaglass/Services/LyricsText.swift Seaglass/Services/LyricsEditing.swift \
  Seaglass/Services/LyricsTools.swift Seaglass/Services/LyricsRomanizer.swift Tools/LyricsCheck/main.swift -o "$binary"
"$binary"
