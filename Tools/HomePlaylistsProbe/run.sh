#!/usr/bin/env bash
# Capture the saved playlist at the top of Home in all three Apple themes.
set -euo pipefail

app="$1"
out="$2"
id=com.onda.player
simulator="$HOME_PLAYLIST_PROBE_SIM"
mkdir -p "$out"
xcrun simctl bootstatus "$simulator" -b
xcrun simctl ui "$simulator" appearance light
xcrun simctl install "$simulator" "$app"
checker="$RUNNER_TEMP/verify-home-playlists"
swiftc -O Tools/HomePlaylistsProbe/heading.swift -o "$checker"

for theme in seaglass classic onda; do
  xcrun simctl launch --terminate-running-process "$simulator" "$id" \
    -AppleLanguages "(en)" -SeaglassScene home-playlists-probe -theme.style "$theme" -theme.mode light
  shot="$out/$theme.png"
  checked=0
  for attempt in $(seq 1 10); do
    sleep 4
    xcrun simctl io "$simulator" screenshot "$shot"
    if "$checker" "$shot"; then
      checked=1
      break
    fi
  done
  if [ "$checked" -ne 1 ]; then
    echo "::error::Playlist heading or item does not appear first in $theme"
    exit 1
  fi
done
"$HOME_PLAYLIST_PROBE_PYTHON" Tools/HomePlaylistsProbe/pixels.py "$out"
