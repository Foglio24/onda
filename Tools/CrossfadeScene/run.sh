#!/usr/bin/env bash
# "Dissolvenza incrociata" in the Mac app for real (LaunchScene "crossfade"), on Apple's player and on Seaglass's
# engine: chosen while Modalità serata was left on, AutoMix stops at once, and three songs overlap for the seconds
# chosen (4, then 8, changed while the second plays). They come from a server that answers two and a half seconds
# late, as a slow network does: asked for only when its crossfade begins, a song would overlap for that much less.
# Usage: bash Tools/CrossfadeScene/run.sh <Seaglass.app>
set -uo pipefail
app="$1"
work="$(mktemp -d "${TMPDIR:-/tmp}/crossfade-scene.XXXXXX")"
server=""
trap '[ -z "$server" ] || kill "$server" 2>/dev/null; rm -rf "$work"' EXIT

swiftc -O -parse-as-library -target "$(uname -m)-apple-macosx15.0" Tools/OpusStreamCheck/WebMWriter.swift \
  Tools/OpusStreamCheck/TestSong.swift Tools/CutScene/make.swift -o "$work/make" && "$work/make" "$work/song.webm" "$work/song.m4a" || exit 1
python3 Tools/CutScene/server.py "$work/song.webm" "$work/song.m4a" >"$work/port" 2>"$work/server.log" &
server=$!
for _ in $(seq 1 300); do [ -s "$work/port" ] && break; sleep 0.1; done
port=$(cat "$work/port")
[ -n "$port" ] || { echo "::error::The links' server didn't start"; exit 1; }

# A copy of the app that may talk to this machine without TLS, which the real one can't.
cp -R "$app" "$work/Seaglass.app"
plist="$work/Seaglass.app/Contents/Info.plist"
/usr/libexec/PlistBuddy -c "Add :NSAppTransportSecurity dict" "$plist" 2>/dev/null
/usr/libexec/PlistBuddy -c "Add :NSAppTransportSecurity:NSAllowsLocalNetworking bool true" "$plist"
codesign --force --sign - --timestamp=none "$work/Seaglass.app"

pkill -x Seaglass 2>/dev/null
log="$work/app.log"
NSUnbufferedIO=YES "$work/Seaglass.app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene crossfade -SeaglassStreams "$port" >"$log" 2>&1 &
pid=$!
for _ in $(seq 1 420); do
  grep -q "^crossfade-scene: done" "$log" && break
  kill -0 "$pid" 2>/dev/null || { echo "::error::The app quit during the scene"; break; }
  sleep 1
done
kill "$pid" 2>/dev/null
grep -E "^(crossfade|crossfade-scene|engine: on to|segue|automix)" "$log"

failed=0
grep -q "^crossfade-scene: PASS" "$log" || { echo "::error::Choosing the crossfade didn't stop AutoMix, or a song didn't come in"; cat "$work/server.log"; tail -30 "$log"; failed=1; }
# Nothing of AutoMix's from the choice on, in each run.
if awk '/^crossfade-scene: run /{on=0} /^crossfade-scene: chosen/{on=1} on && /^(segue|automix)/' "$log" | grep .; then
  echo "::error::AutoMix went on after the crossfade was chosen"; failed=1
fi
# Apple's player: what is left of the song when the next one is heard, in both runs, first 4 then 8 s (the
# scene's choices: it asks for the 8 as soon as the second song is the one playing).
want=(4 8 4 8)
i=0
while read -r heard; do
  echo "Apple's player: ${want[$i]:-no} s chosen, $heard s heard"
  if [ "$i" -ge 4 ] || awk -v w="${want[$i]:-0}" -v h="$heard" 'BEGIN { exit !(h - w > 0.6 || w - h > 0.4) }'; then
    echo "::error::A crossfade of ${want[$i]:-0} s lasted $heard s"; failed=1
  fi
  i=$((i + 1))
done < <(sed -nE 's/^crossfade: ([0-9.]+) s heard$/\1/p' "$log")
[ "$i" -eq 4 ] || { echo "::error::$i crossfades on Apple's player instead of 4"; failed=1; }
# Seaglass's engine joins them on the sample.
fades=$(sed -nE 's/^engine: on to Slow [BC] by song.*fade: ([0-9.]+)\), join.*/\1/p' "$log" | tr '\n' ' ')
echo "Seaglass's engine: $fades"
[ "$fades" = "4.0 8.0 " ] || { echo "::error::Crossfades of $fades on Seaglass's engine instead of 4.0 8.0"; failed=1; }
exit "$failed"
