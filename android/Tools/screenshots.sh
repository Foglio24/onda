#!/usr/bin/env bash
# Screenshots of the Android app's main screens on an emulator, to check the UI without a device.
# Usage: screenshots.sh <apk> <output folder>
set -uo pipefail
apk="$1"
out="$2"
pkg=com.onda.seaglass
mkdir -p "$out"

adb install -r -g "$apk"
# From here on every command has a time limit: an emulator that stops answering costs its own picture, not
# the whole step's time.
adb() { timeout 60 "$(type -P adb)" "$@"; }
# The emulator's own apps (the launcher) can stall on CI's software GPU: their "isn't responding"
# dialogs would cover the screenshots. Seaglass's crashes are still saved below.
adb shell settings put global hide_error_dialogs 1
# On that GPU Seaglass's first frames after a launch take longer than the 5 s input deadline (the
# GPU compiles its shaders), and with the dialogs hidden the system closes it for not responding:
# the screenshots then show the launcher. The emulator is a userdebug build, which skips that
# deadline for the app being debugged, so mark Seaglass as that app (it doesn't wait for a debugger).
adb shell am set-debug-app --persistent "$pkg"
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
sleep 5
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0

# Just after booting, the emulator optimises its apps and starts its services: on CI's software GPU
# that leaves Seaglass missing its input deadlines (ANR) and being closed. Wait (up to 4 minutes)
# until the load falls.
for _ in $(seq 1 48); do
  load=$(adb shell cat /proc/loadavg | cut -d' ' -f1)
  awk -v l="$load" 'BEGIN { exit !(l < 4.0) }' && break
  sleep 5
done
echo "Load before the screenshots: $(adb shell cat /proc/loadavg)"

# Opens the app on a scene (see ui/Launch.kt), waits for it to load, and saves what the screen shows.
# adb joins the arguments into one shell line: values with spaces are quoted twice ("'Daft Punk'").
shot() {
  local name="$1" wait="$2"
  shift 2
  adb shell am start -W -S -n "$pkg/.MainActivity" "$@" > /dev/null
  sleep "$wait"
  adb exec-out screencap -p > "$out/$name.png"
  echo "$name: $(stat -c %s "$out/$name.png") bytes"
  [ -s "$out/$name.png" ] || answers "$name"
}
# An empty picture may be the emulator's screen not answering once; but if the whole emulator has stopped, every
# picture after it would be empty too, for half an hour, in a run that ends green: say it, and stop here.
answers() {
  for _ in 1 2 3; do adb shell echo alive 2> /dev/null | grep -q alive && return; sleep 5; done
  echo "::error::The emulator stopped at $1: this picture and the ones after it are missing. Find out why before publishing."
  ls -la "$out"
  exit 1
}

# A normal launch while signed out shows the required account screen. Home uses a screenshot scene.
shot 01-welcome 20
shot 01-home 20 --es scene home
shot 02-search 15 --es scene search --es query "'Daft Punk'"
shot 03-artist 15 --es scene artist --es query "'Daft Punk'"
shot 04-album 15 --es scene album --es query "'Random Access Memories'"
shot 05-player 25 --es scene player --es query "'Daft Punk Get Lucky'"
shot 06-lyrics 25 --es scene lyrics --es query "'Daft Punk Get Lucky'"
shot 07-library 10 --es scene library
shot 07b-recap 12 --es scene recap
shot 07c-recap-year 12 --es scene recap-year
shot 07d-listening-stats 12 --es scene listening-stats
shot 07d-recognize 10 --es scene recognize
shot 08a-settings-lyrics 8 --es scene settings/lyrics
shot 08a2-settings-listenbrainz 8 --es scene settings/listenbrainz
shot 08-settings 8 --es scene settings
shot 08b-settings-audio 8 --es scene settings/audio
shot 08c-settings-playback 8 --es scene settings/playback
shot 08c2-settings-party 8 --es scene settings/party
shot 08e-account 8 --es scene account
shot 08d-equalizer 8 --es scene equalizer --es query rock
# Importing from Spotify: its sign-in page, and a public playlist read signed out and looked up on YouTube
# Music (what follows the sign-in, which needs an account).
shot 08f-spotify-login 25 --es scene spotify
shot 08f2-spotify-choice 8 --es scene spotify --es query choice
shot 08g-spotify-reading 20 --es scene spotify --es query 37i9dQZF1DXcBWIGoYBM5M
sleep 40
adb exec-out screencap -p > "$out/08h-spotify-imported.png"
shot 09-home-after-listening 20 --es scene home

# The lyrics translated on the phone (an English song into Italian): ML Kit finds its parts and
# downloads the Italian model.
adb shell cmd locale set-app-locales "$pkg" --locales it
shot 06b-lyrics-translated 45 --es scene translate --es query "'Daft Punk Get Lucky'"

# AutoMix: a song into itself from a minute before its end; the mix is planned from the two ends'
# analyses (decoded on the phone), rendered into a file and played about 20 s before the end.
adb shell cmd locale set-app-locales "$pkg" --locales ""
shot 13-automix-before 25 --es scene automix
sleep 22
adb exec-out screencap -p > "$out/14-automix-mixing.png"
sleep 25
adb shell am start -n "$pkg/.MainActivity" --es scene settings/playback > /dev/null
sleep 5
adb exec-out screencap -p > "$out/15-automix-last.png"
adb logcat -d -s AutoMix:* Transitions:* > "$out/automix-log.txt" || true

# AI karaoke: the vocal model downloaded (64 MB), the song separated from the chorus on, the voice
# taken away where it plays.
shot 16-karaoke 90 --es scene karaoke
adb logcat -d -s Karaoke:* > "$out/karaoke-log.txt" || true

# Podcasts: the library's page, a show's, and an episode in the player with its description.
# (Before the downloads: YouTube may refuse searches for a couple of minutes after them.)
shot 18-podcasts 20 --es scene podcasts
shot 18b-podcast 20 --es scene podcast --es query "'BBC Global News Podcast'"
shot 18c-episode 25 --es scene episode --es query "'BBC Global News Podcast'"
shot 18d-episode-notes 25 --es scene episode-notes --es query "'BBC Global News Podcast'"

# Downloads: an album's first songs downloaded (the download service in the foreground), then the
# Downloads page with their progress. A crash here shows in crash.txt at the end.
shot 17-downloads 45 --es scene download
adb logcat -d -s Downloads:* DownloadService:* DownloadManager:* AndroidRuntime:* > "$out/downloads-log.txt" || true

# "Ordina per il mix" on the songs just downloaded: analysed on the phone, then put in order.
shot 19-mix-order 60 --es scene mix-order

# Right to left, and another script.
adb shell cmd locale set-app-locales "$pkg" --locales ar
shot 10-search-arabic 15 --es scene search --es query "Fairuz"
adb shell cmd locale set-app-locales "$pkg" --locales ja
shot 11-player-japanese 25 --es scene player --es query "'YOASOBI Idol'"
adb shell cmd locale set-app-locales "$pkg" --locales ""

# The interface styles (Settings › Aspetto), dark and light: Classico and Onda with their own bars, mini
# player, Home, library and player, Seaglass in the light. The style is kept between launches, so the
# last shot puts Seaglass and the automatic mode back. A cold start can take the emulator's software
# renderer about 9 s to draw its first frame, so even the quick scenes wait longer than that.
shot 20-classic-home 25 --es scene mini --es style classic --es mode dark
shot 21-classic-library 10 --es scene library --es style classic --es mode dark
shot 22-classic-player 25 --es scene player --es query "'Daft Punk Get Lucky'" --es style classic --es mode dark
shot 23-classic-home-light 25 --es scene mini --es style classic --es mode light
shot 24-classic-player-light 25 --es scene player --es query "'Daft Punk Get Lucky'" --es style classic --es mode light
shot 24b-classic-player-cards 35 --es scene player-below --es query "'Daft Punk Get Lucky'" --es style classic --es mode dark
shot 25-onda-home 25 --es scene mini --es style onda --es mode dark
shot 26-onda-library 10 --es scene library --es style onda --es mode dark
shot 27-onda-player 25 --es scene player --es query "'Daft Punk Get Lucky'" --es style onda --es mode dark
shot 27b-onda-player-cards 35 --es scene player-below --es query "'Daft Punk Get Lucky'" --es style onda --es mode dark
shot 28-onda-home-light 25 --es scene mini --es style onda --es mode light
shot 29-onda-search-light 15 --es scene search --es query "'Daft Punk'" --es style onda --es mode light
shot 30-onda-appearance 14 --es scene settings/appearance --es style onda --es mode dark
shot 31-onda-profile 14 --es scene profile --es style onda --es mode dark
shot 31b-onda-welcome-light 14 --es scene account-welcome --es style onda --es mode light
shot 31c-classic-welcome 14 --es scene account-welcome --es style classic --es mode dark
shot 32-seaglass-home-light 20 --es scene home --es style seaglass --es mode light
shot 33-seaglass-settings-light 14 --es scene settings --es style seaglass --es mode light
# The pages that take their colours from a cover (ui/CoverPages.kt), beside the dark Seaglass ones above.
shot 34-seaglass-album-light 15 --es scene album --es query "'Random Access Memories'"
shot 35-seaglass-library-light 12 --es scene library
shot 36-classic-album 15 --es scene album --es query "'Random Access Memories'" --es style classic --es mode dark
shot 37-classic-artist-light 15 --es scene artist --es query "'Daft Punk'" --es style classic --es mode light
shot 38-onda-album 15 --es scene album --es query "'Random Access Memories'" --es style onda --es mode dark
shot 39-onda-podcast 20 --es scene podcast --es query "'BBC Global News Podcast'" --es style onda --es mode dark
shot 39b-onda-episode 25 --es scene episode --es query "'BBC Global News Podcast'" --es style onda --es mode dark
shot 40-classic-podcast-light 20 --es scene podcast --es query "'BBC Global News Podcast'" --es style classic --es mode light
shot 40b-classic-episode 25 --es scene episode --es query "'BBC Global News Podcast'" --es style classic --es mode dark
adb shell am start -W -S -n "$pkg/.MainActivity" --es scene home --es style seaglass --es mode automatic > /dev/null
sleep 3

# The notification shade with the media controls.
adb shell cmd statusbar expand-notifications
sleep 3
adb exec-out screencap -p > "$out/12-notification.png"
adb shell cmd statusbar collapse

# What went wrong, if anything: the app's ANR and crash reports, and the log. ANRs come from the other
# apps only, since Seaglass is marked as being debugged; a stalled Seaglass shows in the screenshots.
# Saved before the tablet's screens too: they are the heaviest, and an emulator that stops there would
# take the reports with it (and leave adb waiting for it: hence the time limits).
reports() {
  adb shell dumpsys dropbox --print data_app_anr > "$out/anr$1.txt" 2>&1 || true
  adb shell dumpsys dropbox --print data_app_crash > "$out/crash$1.txt" 2>&1 || true
  adb logcat -d -b main,system,crash '*:I' > "$out/logcat$1.txt" || true
}
reports ""

# A tablet: the same emulator's screen made 800 × 1280 dp, upright and then turned, for the layouts that
# follow the width (the Home's tiles, the player kept to a phone's proportions, the settings' width).
adb shell wm size 1600x2560
adb shell wm density 320
sleep 3
shot 40-tablet-home 20 --es scene home --es style seaglass --es mode dark
shot 41-tablet-player 25 --es scene player --es query "'Daft Punk Get Lucky'"
shot 41b-tablet-welcome 14 --es scene account-welcome --es style seaglass --es mode dark
shot 42-tablet-updates 12 --es scene settings/updates
shot 42b-tablet-album 20 --es scene album --es query "'Random Access Memories'" --es style seaglass --es mode dark
shot 43-tablet-classic-home 25 --es scene mini --es style classic --es mode dark
shot 44-tablet-classic-player 25 --es scene player --es query "'Daft Punk Get Lucky'" --es style classic --es mode dark
adb shell wm size 2560x1600
sleep 3
shot 45-tablet-landscape-home 20 --es scene home --es style seaglass --es mode automatic
shot 46-tablet-landscape-lyrics 25 --es scene lyrics --es query "'Daft Punk Get Lucky'"
adb shell wm size reset
adb shell wm density reset
sleep 3

adb shell am clear-debug-app || true
reports "-tablet"
ls -la "$out"
