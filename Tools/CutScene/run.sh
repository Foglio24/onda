#!/usr/bin/env bash
# Songs whose links stop halfway, as some of YouTube's do, in the Mac app for real (LaunchScene "cut"): the music goes
# on from where it was, on both engines, or the app says it can't. Usage: bash Tools/CutScene/run.sh <Seaglass.app> <output folder>
set -uo pipefail
app="$1"
out="$2"
mkdir -p "$out"
work="$(mktemp -d "${TMPDIR:-/tmp}/cut-scene.XXXXXX")"
server=""
trap '[ -z "$server" ] || kill "$server" 2>/dev/null; rm -rf "$work"' EXIT

swiftc -O -parse-as-library -target "$(uname -m)-apple-macosx15.0" Tools/OpusStreamCheck/WebMWriter.swift \
  Tools/OpusStreamCheck/TestSong.swift Tools/CutScene/make.swift -o "$work/make" && "$work/make" "$work/song.webm" "$work/song.m4a" || exit 1
python3 Tools/CutScene/server.py "$work/song.webm" "$work/song.m4a" >"$work/port" 2>"$out/cut-server.log" &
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
NSUnbufferedIO=YES "$work/Seaglass.app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene cut -SeaglassStreams "$port" >"$out/cut.log" 2>&1 &
pid=$!
for _ in $(seq 1 660); do
  grep -q "^cut: done" "$out/cut.log" && break
  kill -0 "$pid" 2>/dev/null || { echo "::error::The app quit during the scene"; break; }
  sleep 1
done
kill "$pid" 2>/dev/null
grep -E "^(cut|engine):" "$out/cut.log"
cat "$out/cut-server.log"
grep -q "^cut: PASS" "$out/cut.log" || { echo "::error::A song cut off halfway didn't go on"; tail -20 "$out/cut.log"; exit 1; }
