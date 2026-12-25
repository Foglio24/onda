#!/usr/bin/env bash
# Which transitions play and for how long, from what is chosen (Seaglass/Models/SongTransition.swift):
# what the settings show is what plays, choosing one makes it play whatever was on, and a crossfade
# lasts the seconds chosen.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-transition-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/SongTransition.swift Tools/TransitionCheck/main.swift -o "$binary"
"$binary"
