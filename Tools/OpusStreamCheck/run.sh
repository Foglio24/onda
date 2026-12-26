#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/onda-opus-stream-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O -parse-as-library -target "$(uname -m)-apple-macosx15.0" \
  Seaglass/Services/JSON.swift Seaglass/Services/SongDetails.swift Seaglass/Services/DirectStreams.swift \
  Seaglass/Services/ChunkedDownload.swift Seaglass/Services/SharedAudioWork.swift Seaglass/Services/EnergyPolicy.swift \
  Seaglass/Services/OpusPipeline.swift Seaglass/Services/WebMStream.swift Seaglass/Services/StreamLead.swift Seaglass/Services/OpusStream.swift \
  Seaglass/Player/Engine/EngineSource.swift Seaglass/Player/Engine/EngineFeed.swift Seaglass/Player/Engine/EngineRenderer.swift \
  Seaglass/Player/Engine/SeaglassEngine.swift Seaglass/Player/Engine/EngineLongStream.swift Seaglass/Player/Engine/EngineFiles.swift \
  Tools/OpusStreamCheck/WebMWriter.swift Tools/OpusStreamCheck/TestSong.swift Tools/OpusStreamCheck/SlowLine.swift Tools/OpusStreamCheck/main.swift -o "$binary"
"$binary"
