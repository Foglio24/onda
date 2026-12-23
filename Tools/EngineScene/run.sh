#!/usr/bin/env bash
# Motore Seaglass in the Mac app, for real (LaunchScene "engine"): three songs made by the app, two of AutoMix's
# mixes in a row, a pause, seeks, the tempo, the karaoke's parts and "Avanti", each looked at in the player; then
# (LaunchScene "engine:more") what only this engine does, and (LaunchScene "engine:around") the songs around the
# listener, six channels as the system's renderer is given them. What
# comes out is recorded (a file for each time the engine is set up), with the songs and the mixes to compare it
# to. With a video id, songs streamed from YouTube too: only reported, as YouTube may refuse CI's machines.
# Usage: bash Tools/EngineScene/run.sh <Seaglass.app> <output folder> [video id]; ONLY=around for that one alone.
set -uo pipefail
app="$1"
out="$2"
binary="$app/Contents/MacOS/Seaglass"
mkdir -p "$out/recording"
out=$(cd "$out" && pwd)

run() {
  local name="$1" scene="$2" seconds="$3"
  pkill -x Seaglass 2>/dev/null
  sleep 1
  NSUnbufferedIO=YES "$binary" -AppleLanguages "(en)" -SeaglassScene "$scene" "${@:4}" >"$out/$name.log" 2>&1 &
  local pid=$!
  for _ in $(seq 1 "$seconds"); do
    grep -q "^$name: done" "$out/$name.log" && break
    kill -0 "$pid" 2>/dev/null || { echo "::error::The app quit during $name"; break; }
    sleep 1
  done
  pkill -x Seaglass 2>/dev/null
  sleep 1
  grep -E "^(engine|segue|automix)" "$out/$name.log" | cut -c1-420
}

failed=0
around() {
  mkdir -p "$out/recording-around" "$out/files-around"
  run engine-around engine:around 420 -SeaglassEngineRecording "$out/recording-around"
  grep -q "^engine-around: PASS" "$out/engine-around.log" || { echo "::error::The songs around the listener didn't pass"; tail -30 "$out/engine-around.log"; failed=1; }
  local songs stems mixes
  IFS='|' read -r songs stems mixes < <(sed -n 's/^engine-around: files \(.*\) | \(.*\) | \(.*\)$/\1|\2|\3/p' "$out/engine-around.log")
  [ -n "${songs:-}" ] && cp "$songs"/SeaglassEngineDemo* "$stems"/SeaglassEngineDemo* "$mixes"/*.caf "$out/files-around/" 2>/dev/null
}
if [ "${ONLY:-}" = around ]; then
  around
  exit $failed
fi
run engine-scene engine 420 -SeaglassEngineRecording "$out/recording"
grep -q "^engine-scene: PASS" "$out/engine-scene.log" || { echo "::error::Motore Seaglass didn't pass"; tail -30 "$out/engine-scene.log"; failed=1; }
# The only stop is the pause's.
if awk '/^engine-recording: .* lost/ && last !~ /ok paused/ { bad = 1 } { last = $0 } END { exit !bad }' "$out/engine-scene.log"; then
  echo "::error::The sound stopped for a moment"; failed=1
fi
# The songs, the karaoke's parts and the mixes, to compare the recording to.
IFS='|' read -r songs stems mixes < <(sed -n 's/^engine-scene: files \(.*\) | \(.*\) | \(.*\)$/\1|\2|\3/p' "$out/engine-scene.log")
mkdir -p "$out/files"
[ -n "${songs:-}" ] && cp "$songs"/SeaglassEngineDemo* "$stems"/SeaglassEngineDemo* "$mixes"/*.caf "$out/files/" 2>/dev/null
# What only this engine does: AutoMix at another tempo and with the karaoke, the key, loops, effects, the queue round.
mkdir -p "$out/recording-more" "$out/files-more"
run engine-more engine:more 540 -SeaglassEngineRecording "$out/recording-more"
grep -q "^engine-more: PASS" "$out/engine-more.log" || { echo "::error::Motore Seaglass's own functions didn't pass"; tail -30 "$out/engine-more.log"; failed=1; }
if grep -q "^engine-recording: .* lost" "$out/engine-more.log"; then echo "The recording has gaps: see the log"; fi
[ -n "${songs:-}" ] && cp "$songs"/SeaglassEngineDemo* "$stems"/SeaglassEngineDemo* "$mixes"/*.caf "$out/files-more/" 2>/dev/null
around
if [ -n "${3:-}" ]; then
  run engine-live "engine:$3" 420
  echo "On Apple's engine:"
  mv "$out/engine-live.log" "$out/engine-live-seaglass.log"
  run engine-live "engine:$3" 420 -audio.engine apple
fi
exit $failed
