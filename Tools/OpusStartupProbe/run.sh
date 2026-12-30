#!/usr/bin/env bash
# Measures AAC and Opus startup over loopback HTTP using the synthesized CutScene fixture.
set -euo pipefail
cd "$(dirname "$0")/../.."
work="$(mktemp -d "${TMPDIR:-/tmp}/onda-opus-startup-probe.XXXXXX")"
server=""
cleanup() {
  if [ -n "$server" ]; then kill "$server" 2>/dev/null || true; fi
  rm -rf "$work"
}
trap cleanup EXIT
target="$(uname -m)-apple-macosx15.0"

swiftc -O -parse-as-library -target "$target" \
  Tools/OpusStreamCheck/WebMWriter.swift Tools/OpusStreamCheck/TestSong.swift Tools/CutScene/make.swift -o "$work/make"
"$work/make" "$work/signal.webm" "$work/signal.m4a"

swiftc -O -parse-as-library -target "$target" \
  Seaglass/Services/JSON.swift Seaglass/Services/SongDetails.swift Seaglass/Services/DirectStreams.swift \
  Seaglass/Services/ChunkedDownload.swift Seaglass/Services/SharedAudioWork.swift Seaglass/Services/EnergyPolicy.swift \
  Seaglass/Services/OpusPipeline.swift Seaglass/Services/WebMStream.swift Seaglass/Services/StreamLead.swift Seaglass/Services/OpusStream.swift \
  Tools/OpusStartupProbe/main.swift -o "$work/probe"

python3 Tools/CutScene/server.py "$work/signal.webm" "$work/signal.m4a" > "$work/port" 2> "$work/server.log" &
server=$!
for _ in $(seq 1 300); do
  [ -s "$work/port" ] && break
  kill -0 "$server" 2>/dev/null || break
  sleep 0.1
done
if [ ! -s "$work/port" ]; then
  cat "$work/server.log" >&2
  exit 1
fi

address="http://127.0.0.1:$(cat "$work/port")/sglProbeA/1"
"$work/probe" "$address/aac.m4a" "$address/opus"
