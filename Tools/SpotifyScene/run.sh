#!/usr/bin/env bash
# A public playlist of Spotify's with more than 100 songs, read in the Mac app (the same code as on an iPhone) as an
# import by link reads it: with no account, from its page and then from the web player. It talks to Spotify, so it
# isn't a check a release waits for: it says when Spotify has changed something. It asks YouTube Music nothing.
# Usage: bash Tools/SpotifyScene/run.sh <Seaglass.app>
set -uo pipefail
app="$1"
# "All Out 2010s", one of Spotify's own.
playlist=37i9dQZF1DX5Ejj0EkURtP
log=$(mktemp)
pkill -x Seaglass 2>/dev/null
sleep 1
NSUnbufferedIO=YES "$app/Contents/MacOS/Seaglass" -AppleLanguages "(en)" -SeaglassScene "spotify-public:$playlist" >"$log" 2>&1 &
pid=$!
for _ in $(seq 1 120); do
  grep -q "^spotify-public: done" "$log" && break
  kill -0 "$pid" 2>/dev/null || break
  sleep 1
done
pkill -x Seaglass 2>/dev/null
grep "^spotify-public: " "$log"
if grep -qE "^spotify-public: (PASS|skipped)" "$log"; then rm -f "$log"; exit 0; fi
echo "::warning::Spotify's web player didn't give a whole public playlist"
tail -40 "$log"
rm -f "$log"
exit 1
