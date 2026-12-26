#!/usr/bin/env bash
# How the Seaglass engine reads songs with the system's decoders (Seaglass/Player/Engine/EngineFiles.swift):
# lossless files come out bit for bit, whatever place they are read from; compressed ones the same from any
# place as from the start; and the label says what the file really is.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-engine-files-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O -swift-version 5 -parse-as-library -target "$(uname -m)-apple-macosx15.0" \
  Seaglass/Services/JSON.swift Seaglass/Services/SongDetails.swift Seaglass/Services/DirectStreams.swift \
  Seaglass/Services/ChunkedDownload.swift Seaglass/Services/SharedAudioWork.swift Seaglass/Services/EnergyPolicy.swift \
  Seaglass/Services/OpusPipeline.swift Seaglass/Services/WebMStream.swift Seaglass/Services/StreamLead.swift Seaglass/Services/OpusStream.swift \
  Seaglass/Player/Engine/EngineSource.swift Seaglass/Player/Engine/EngineFeed.swift Seaglass/Player/Engine/EngineRenderer.swift \
  Seaglass/Player/Engine/SeaglassEngine.swift Seaglass/Player/Engine/EngineLongStream.swift Seaglass/Player/Engine/EngineFiles.swift \
  Tools/EngineFilesCheck/main.swift -o "$binary"
"$binary"
