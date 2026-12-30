#!/usr/bin/env bash
# Opens Seaglass for Mac at a few screens (see Seaglass/App/LaunchScene.swift) and saves a picture
# of its window each time, as run.sh does on the simulators. In English, in dark mode.
# Usage: bash Tools/Screenshots/mac.sh <Seaglass.app built for Mac> <output folder> [classic|onda|browse|engine]
set -uo pipefail
app="$1"
out="$2"
mkdir -p "$out"
source Tools/Screenshots/audio.sh
start_screenshot_audio || exit 1
# Permit loopback HTTP in the copy used by the screenshot runner.
ditto "$app" "$screenshot_audio_dir/Seaglass.app" || exit 1
app="$screenshot_audio_dir/Seaglass.app"
plist="$app/Contents/Info.plist"
/usr/libexec/PlistBuddy -c "Add :NSAppTransportSecurity dict" "$plist" 2>/dev/null || true
/usr/libexec/PlistBuddy -c "Add :NSAppTransportSecurity:NSAllowsLocalNetworking bool true" "$plist" || exit 1
codesign --force --sign - --timestamp=none "$app" || exit 1
binary="$app/Contents/MacOS/Seaglass"

# A small tool that prints the number of Seaglass's main window, for screencapture -l.
tools=$(mktemp -d)
cat > "$tools/window.swift" <<'SWIFT'
import CoreGraphics

let windows = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID)
    as? [[String: Any]] ?? []
func area(_ window: [String: Any]) -> Double {
    let bounds = window[kCGWindowBounds as String] as? [String: Double] ?? [:]
    return (bounds["Width"] ?? 0) * (bounds["Height"] ?? 0)
}
let ours = windows.filter {
    ($0[kCGWindowOwnerName as String] as? String) == "Seaglass" && ($0[kCGWindowLayer as String] as? Int) == 0
}
if let window = ours.max(by: { area($0) < area($1) }), let number = window[kCGWindowNumber as String] {
    print(number)
}
SWIFT
swiftc -O "$tools/window.swift" -o "$tools/window" || true

logs=$(mktemp -d)

# The newest crash report of Seaglass, if there is one: why it stopped and where.
crash() {
  sleep 3
  local report
  report=$(ls -t "$HOME"/Library/Logs/DiagnosticReports/Seaglass*.ips 2>/dev/null | head -1)
  [ -n "$report" ] || { echo "No crash report"; return; }
  echo "Crash report: $report"
  python3 - "$report" <<'PY'
import json, sys
text = open(sys.argv[1]).read()
header, _, body = text.partition("\n")
report = json.loads(body)
print("exception:", report.get("exception"))
print("termination:", report.get("termination", {}).get("indicator"), report.get("termination", {}).get("reasons"))
for key in ("asi", "lastExceptionBacktrace"):
    if key in report:
        print(key, json.dumps(report[key])[:1500])
images = report.get("usedImages", [])
thread = report["threads"][report.get("faultingThread", 0)]
print("thread:", thread.get("name") or thread.get("queue"))
for frame in thread.get("frames", [])[:40]:
    image = images[frame["imageIndex"]].get("name", "?") if frame.get("imageIndex", -1) < len(images) else "?"
    print(f'  {image:28} {frame.get("symbol", hex(frame.get("imageOffset", 0)))} +{frame.get("symbolLocation", 0)}', frame.get("sourceFile", ""), frame.get("sourceLine", ""))
PY
  rm -f "$report"
}

# shot <file name> <seconds to wait> <scene> [more launch arguments]
shot() {
  local name="$1" wait="$2" scene="$3"
  shift 3
  pkill -x Seaglass 2>/dev/null || true
  sleep 1
  # Unbuffered, so its output is in the log even though it's stopped with a signal.
  NSUnbufferedIO=YES "$binary" -AppleLanguages "(en)" -AppleInterfaceStyle Dark -SeaglassFixturePort "$screenshot_audio_port" -SeaglassScene "$scene" "$@" \
    >"$logs/$name.log" 2>&1 &
  local pid=$!
  # The first launch on a new machine can take a while: the scene's time starts with its window.
  local tries=0
  while [ -x "$tools/window" ] && [ "$tries" -lt 45 ] && kill -0 "$pid" 2>/dev/null && [ -z "$("$tools/window")" ]; do
    sleep 1
    tries=$((tries + 1))
  done
  [ "$tries" -gt 5 ] && echo "The window of $name took $tries seconds"
  sleep "$wait"
  if ! kill -0 "$pid" 2>/dev/null; then
    echo "::warning::Seaglass quit at $name"
    grep -i -E "fatal|error|exception|assert" "$logs/$name.log" | tail -20
    crash
    if [[ "$name" == mac-browse-* ]]; then return 1; fi
  fi
  local window=""
  [ -x "$tools/window" ] && window=$("$tools/window")
  if [ -n "$window" ]; then
    screencapture -x -o -l"$window" "$out/$name.png" && echo "Saved $name (window $window)"
  else
    if [[ "$name" == mac-browse-* ]]; then
      echo "::error::No Seaglass window for $name"
      screencapture -x "$out/$name-screen.png" || true
      tail -40 "$logs/$name.log"
      return 1
    fi
    screencapture -x "$out/$name.png" && echo "Saved $name (whole screen: no window found)"
  fi
}

# The classic interface style only (the Interface preview workflow): its pages, its player, light mode.
if [ "${3:-}" = "classic" ]; then
  # Dark, as the runner's Mac may be light (the light mode has its own shots below).
  shot mac-classic-1-home 16 home -theme.style classic -theme.mode dark
  shot mac-classic-2-player 8 player-demo -theme.style classic -SeaglassWindowSize 1440x900
  shot mac-classic-3-lyrics 8 player-demo -SeaglassPanel lyrics -theme.style classic -SeaglassWindowSize 1440x900
  shot mac-classic-4-queue 8 player-demo -SeaglassPanel queue -theme.style classic -SeaglassWindowSize 1440x900
  shot mac-classic-5-search 14 "search:daft punk" -theme.style classic -theme.mode dark
  shot mac-classic-6-library 8 library-playlist -theme.style classic -theme.mode dark
  shot mac-classic-6b-library-end 10 library-playlist-end -theme.style classic -theme.mode dark
  shot mac-classic-7-sidebar 6 sidebar-demo -theme.style classic
  shot mac-classic-8-settings 6 settings -theme.style classic
  shot mac-classic-9-home-light 16 home -theme.style classic -theme.mode light
  shot mac-classic-10-library-light 8 library-playlist -theme.style classic -theme.mode light
  pkill -x Seaglass 2>/dev/null
  exit 0
fi

# The Onda interface style only: Classico's panels in Onda's colours, dark and light.
if [ "${3:-}" = "onda" ]; then
  shot mac-onda-1-home 16 home -theme.style onda -theme.mode dark
  shot mac-onda-2-player 8 player-demo -theme.style onda -theme.mode dark -SeaglassWindowSize 1440x900
  shot mac-onda-3-queue 8 player-demo -SeaglassPanel queue -theme.style onda -theme.mode dark -SeaglassWindowSize 1440x900
  shot mac-onda-4-library 8 library-playlist -theme.style onda -theme.mode dark
  shot mac-onda-5-settings 6 settings -theme.style onda -theme.mode dark
  shot mac-onda-6-home-light 16 home -theme.style onda -theme.mode light
  shot mac-onda-7-library-light 8 library-playlist -theme.style onda -theme.mode light
  pkill -x Seaglass 2>/dev/null
  exit 0
fi

# The tempo panel with Motore Seaglass: its fader, and what is below it.
if [ "${3:-}" = "engine" ]; then
  shot mac-engine-1-tempo 7 player-demo -SeaglassPanel tempo -audio.engine seaglass -theme.style seaglass -theme.mode dark
  shot mac-engine-2-effects 7 player-demo -SeaglassPanel tempo-end -audio.engine seaglass -playback.tempo 0.25 -playback.tempoRange 0.25 -playback.keyLock NO -theme.style seaglass -theme.mode dark
  shot mac-engine-3-effects-onda 7 player-demo -SeaglassPanel tempo-end -audio.engine seaglass -playback.key 2 -playback.echo 0.3 -theme.style onda -theme.mode dark
  shot mac-engine-4-effects-light 7 player-demo -SeaglassPanel tempo-end -audio.engine seaglass -playback.reverb 0.45 -playback.tempo 0.045 -theme.style seaglass -theme.mode light
  pkill -x Seaglass 2>/dev/null
  exit 0
fi

if [ "${3:-}" = "browse" ]; then
  set -e
  shot mac-browse-home 8 home -theme.style seaglass -SeaglassWindowSize 1440x900
  shot mac-browse-search 6 search -theme.style seaglass
  shot mac-browse-sidebar 6 sidebar-demo -theme.style seaglass
  shot mac-browse-playlist-small 8 library-playlist -theme.style seaglass -SeaglassWindowSize 960x640
  shot mac-browse-playlist-end 10 library-playlist-end -theme.style seaglass -SeaglassWindowSize 960x640
  shot mac-browse-playlist-wide 8 library-playlist -theme.style seaglass -SeaglassWindowSize 1440x900 -theme.mode light
  shot mac-browse-player-regression 8 player-demo -theme.style seaglass
  # Dark, set by the app (the runner's Mac is light): the wash behind the sidebar and the pages.
  shot mac-browse-home-dark 8 home -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1440x900
  # The account's welcome screen: over the whole window, and in a low one with its buttons at the side.
  shot mac-browse-account-welcome 7 account-welcome -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1280x820
  shot mac-browse-account-welcome-small 7 account-welcome -theme.style classic -theme.mode light -SeaglassWindowSize 980x640
  # "Ascolta insieme" with a room made up in the app (see `DemoRoom`).
  shot mac-browse-room 8 together:in -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1280x820
  shot mac-browse-room-share 8 together:in:invite -theme.style seaglass -theme.mode light -SeaglassWindowSize 1280x820
  shot mac-browse-room-panel 8 together:in -theme.style classic -theme.mode dark -SeaglassWindowSize 1280x820
  shot mac-browse-room-near 8 together:near -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1280x820
  shot mac-browse-room-card 8 together:card -theme.style seaglass -theme.mode light -SeaglassWindowSize 1280x820
  shot mac-browse-room-player 8 together:player -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1280x820
  shot mac-browse-room-player-queue 8 together:player -SeaglassPanel queue -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1280x820
  shot mac-browse-room-player-small 8 together:player -theme.style classic -SeaglassWindowSize 960x640
  shot mac-browse-playlist-dark 8 library-playlist -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1440x900
  shot mac-browse-search-dark 6 search -theme.style seaglass -theme.mode dark
  shot mac-browse-automix-demo 75 automix-demo -theme.style seaglass -SeaglassWindowSize 1440x900
  shot mac-browse-mix-order 75 mix-order -theme.style seaglass -SeaglassWindowSize 1440x900
  shot mac-browse-recap 10 recap -theme.style seaglass -SeaglassWindowSize 1440x900
  shot mac-browse-recap-dark 10 recap -theme.style seaglass -theme.mode dark -SeaglassWindowSize 1440x900
  pkill -x Seaglass 2>/dev/null || true
  exit 0
fi

shot mac-1-home 16 home
# The whole screen too: Seaglass's note in the menu bar (the AppKit plug-in), on the right.
screencapture -x -m "$out/mac-0-screen.png" && echo "Saved the screen"
shot mac-2-player 16 "player:K0HSD_i2DvA"
shot mac-3-player-queue 16 "player:K0HSD_i2DvA" -SeaglassPanel queue
# The same player at both bounds: cover sizing and lyrics/queue type must follow the window.
shot mac-7-player-small 6 player-demo -SeaglassWindowSize 960x640
shot mac-8-player-large 6 player-demo -SeaglassWindowSize 1440x900
shot mac-9-lyrics-small 6 player-demo -SeaglassPanel lyrics -SeaglassWindowSize 960x640
shot mac-10-lyrics-large 6 player-demo -SeaglassPanel lyrics -SeaglassWindowSize 1440x900
shot mac-11-queue-small 6 player-demo -SeaglassPanel queue -SeaglassWindowSize 960x640
shot mac-12-queue-large 6 player-demo -SeaglassPanel queue -SeaglassWindowSize 1440x900
shot mac-13-sidebar 6 sidebar-demo
shot mac-14-recognition-listening 4 recognition:listening
shot mac-15-recognition-result 4 recognition:result
# A playlist opened inside the library, a song cued: the player bar must stay over the page.
shot mac-16-library-playlist 8 library-playlist
# The tempo panel on a song made at 124 BPM: its BPM must show (the log says how it was measured).
shot mac-17-tempo 30 tempo-demo -SeaglassPanel tempo
grep "tempo-bpm" "$logs/mac-17-tempo.log" || echo "::warning::The tempo panel said nothing about the BPM"
# The same with a real song streamed (live: YouTube may refuse CI's machines, so a warning only).
shot mac-17b-tempo-stream 60 "tempo-stream" -SeaglassPanel tempo
grep -e "tempo-bpm" -e "tempo-stream" "$logs/mac-17b-tempo-stream.log" || true
grep -q "tempo-stream: PASS" "$logs/mac-17b-tempo-stream.log" || echo "::warning::The sample stream's BPM did not show"
# The zoom at 130 % from the start, and changed to 150 % with the window open: everything bigger.
shot mac-18-zoom 6 settings -mac.zoom 130
grep "zoom:" "$logs/mac-18-zoom.log" || echo "::warning::The zoom said nothing"
shot mac-18b-zoom-change 8 zoom-change
grep "zoom:" "$logs/mac-18b-zoom-change.log" || echo "::warning::The zoom change said nothing"
# The AirPlay menu opened from the player bar: the whole screen, as the menu is a window of its own.
pkill -x Seaglass 2>/dev/null
NSUnbufferedIO=YES "$binary" -AppleLanguages "(en)" -AppleInterfaceStyle Dark -SeaglassFixturePort "$screenshot_audio_port" -SeaglassScene airplay >"$logs/airplay.log" 2>&1 &
sleep 8
screencapture -x "$out/mac-19-airplay.png" && echo "Saved mac-19-airplay"
grep -e "airplay:" -e "window:" "$logs/airplay.log"
pkill -x Seaglass 2>/dev/null
shot mac-4-search 12 "search:daft punk"
shot mac-5-settings 6 settings
# The Home with songs listened to (a song's radio, see LaunchScene): recent covers and mixes.
shot mac-6-home-played 20 "home:K0HSD_i2DvA"
pkill -x Seaglass 2>/dev/null

# The app's own volume reaches both fade players without changing the output device.
NSUnbufferedIO=YES "$binary" -SeaglassFixturePort "$screenshot_audio_port" -SeaglassScene "volume:0.25" >"$logs/volume.log" 2>&1 &
sleep 8
grep "volume: PASS" "$logs/volume.log" || echo "::warning::The app volume check failed"
pkill -x Seaglass 2>/dev/null

exit 0
