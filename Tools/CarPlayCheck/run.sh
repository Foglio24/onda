#!/usr/bin/env bash
# What the car's screen lists and plays, however few rows the car allows: bash Tools/CarPlayCheck/run.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-carplay-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/Track.swift Seaglass/Models/PlaylistShare.swift Seaglass/Services/CarMenu.swift Seaglass/Services/ArtworkCandidates.swift Seaglass/Services/SiriRequest.swift Tools/CarPlayCheck/main.swift -o "$binary"
"$binary"
