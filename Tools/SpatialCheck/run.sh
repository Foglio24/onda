#!/usr/bin/env bash
# "Audio spaziale Seaglass" (Seaglass/Player/SpatialUpmixer.swift, SpatialUpmix.swift): where the voice, the instruments and the
# ambience go among the five channels, the rears decorrelated and above the bass, nothing over full scale,
# the same result in any block size, and a real five-channel AAC file made from two stems and read back.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-spatial-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O -target "$(uname -m)-apple-macosx14.0" Seaglass/Player/EqualizerDSP.swift Seaglass/Player/SoundProcessing.swift \
  Seaglass/Player/HeadphoneCorrection.swift Seaglass/Player/HeadphoneProfiles.swift Seaglass/Player/CarAudio.swift \
  Seaglass/Player/SpatialUpmixer.swift Seaglass/Player/SpatialUpmix.swift Tools/SpatialCheck/main.swift -o "$binary"
"$binary"
