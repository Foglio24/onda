#!/usr/bin/env bash
# The Seaglass engine's core (Seaglass/Player/Engine), measured sample by sample: songs that follow each
# other without a gap, AutoMix's mixes entered and left without a jump, the karaoke's parts, seeks,
# pauses, loops, a feed that falls behind, the reverb and the echo, and a long run of random orders. No sound card and no Apple audio
# framework: it runs on Linux too. `SANITIZE=thread` looks for races between the threads as well.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-engine-check.XXXXXX")"
trap 'rm -f "$binary" "$binary".*' EXIT
flags=(-O -swift-version 5)
if [ "$(uname -s)" = Darwin ]; then flags+=(-target "$(uname -m)-apple-macosx15.0"); fi
if [ -n "${SANITIZE:-}" ]; then flags+=("-sanitize=$SANITIZE"); fi
"${SWIFTC:-swiftc}" "${flags[@]}" Seaglass/Player/Engine/EngineSource.swift Seaglass/Player/Engine/EngineFeed.swift \
  Seaglass/Player/Engine/EngineRenderer.swift Seaglass/Player/Engine/SeaglassEngine.swift Seaglass/Player/Engine/EngineFollow.swift \
  Seaglass/Player/Engine/EngineEffects.swift Seaglass/Player/Engine/EngineBars.swift \
  Tools/EngineCheck/Support.swift Tools/EngineCheck/EffectChecks.swift Tools/EngineCheck/CoreChecks.swift Tools/EngineCheck/EngineChecks.swift \
  Tools/EngineCheck/main.swift -o "$binary"
# The parts don't depend on each other, and mostly wait: together they take as long as the longest.
if [ $# -gt 0 ]; then "$binary" "$@"; exit; fi
if [ -n "${KEEP:-}" ]; then cp "$binary" "$KEEP"; fi
status=0
"$binary" --core-only > "$binary.core" & core=$!
"$binary" --steps-only > "$binary.steps" & steps=$!
"$binary" --random-only > "$binary.random" & random=$!
wait $core || status=1
wait $steps || status=1
wait $random || status=1
cat "$binary.core" "$binary.steps" "$binary.random"
exit $status
