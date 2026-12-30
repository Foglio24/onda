#!/usr/bin/env bash
# The playlists whose new songs download by themselves (KeptPlaylists).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/onda-kept-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -Onone Seaglass/Services/KeptPlaylists.swift Tools/KeptPlaylistsCheck/main.swift -o "$binary"
"$binary"
