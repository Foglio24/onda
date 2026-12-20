#!/usr/bin/env bash
# Checks how the import from the linked YouTube account reads the account service's answers, and what
# importing a playlist again adds (Seaglass/Models/YouTubeAccountData.swift).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/onda-youtube-import-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/Track.swift Seaglass/Models/YouTubeAccountData.swift Tools/YouTubeImportCheck/main.swift -o "$binary"
"$binary"
