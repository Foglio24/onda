#!/usr/bin/env bash
# Loudness dinamica and the crossfeed (Seaglass/Player/SoundProcessing.swift): the lifts for each volume
# and their curve, the crossfeed's levels across the spectrum, nothing over full scale, and the audio
# processing on a real buffer list (untouched when off, at full volume or on loudspeakers).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-sound-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O -target "$(uname -m)-apple-macosx14.0" Seaglass/Player/EqualizerDSP.swift Seaglass/Player/SoundProcessing.swift \
  Tools/SoundCheck/main.swift -o "$binary"
"$binary"
