#!/usr/bin/env bash
# Seaglass's own sound (Seaglass/Player/SoundProcessing.swift, HeadphoneCorrection.swift, CarAudio.swift):
# Loudness dinamica's lifts and curve, the crossfeed's levels across the spectrum, every headphone curve (no
# added level, names recognized, applied as drawn), Modalità notte's levels and peaks, Restauro alti on cut
# and whole streams, Modalità auto (cars recognized by name, the driver's seat lined up without a click, the
# road's compression, the headroom), and the audio processing on a real buffer list (untouched when off, at
# full volume or on loudspeakers).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-sound-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O -target "$(uname -m)-apple-macosx14.0" Seaglass/Player/EqualizerDSP.swift Seaglass/Player/SoundProcessing.swift \
  Seaglass/Player/HeadphoneCorrection.swift Seaglass/Player/HeadphoneProfiles.swift \
  Seaglass/Player/CarAudio.swift Tools/SoundCheck/main.swift -o "$binary"
"$binary"
