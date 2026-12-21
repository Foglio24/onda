#!/usr/bin/env bash
# Checks "Livello del volume": the volume "Volume uniforme" gives a song at each level
# (Seaglass/Models/VolumeLevel.swift).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/onda-volume-level-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/VolumeLevel.swift Tools/VolumeLevelCheck/main.swift -o "$binary"
"$binary"
