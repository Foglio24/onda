#!/usr/bin/env bash
# Spotify's listening history from its data download (Seaglass/Services/SpotifyHistory.swift): both kinds of
# file read, podcasts and broken rows left out, a play kept once across files, the limit, and the plays as
# the recap and the recommendations see them.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-spotify-history-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/Track.swift Seaglass/Services/Recommender.swift Seaglass/Services/MonthlyRecap.swift \
  Seaglass/Services/SpotifyHistory.swift Tools/SpotifyHistoryCheck/main.swift -o "$binary"
"$binary"
