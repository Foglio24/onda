#!/usr/bin/env bash
# Opens Seaglass on an iPhone simulator at each main screen (see Seaglass/App/LaunchScene.swift) and saves
# a screenshot of each, so the UI can be checked without a device. In English (the README shows
# them), with two in Italian. With "ipad", a 13-inch iPad Pro instead (its player also as in landscape).
# Usage: bash Tools/Screenshots/run.sh <Seaglass.app built for the simulator> <output folder> [iphone|ipad|classic|onda|browse|site]
set -uo pipefail
app="$1"
out="$2"
kind="${3:-iphone}"
mkdir -p "$out"
source Tools/Screenshots/audio.sh
start_screenshot_audio || exit 1

device=$(xcrun simctl list devices available -j | KIND="$kind" python3 -c '
import json, os, sys
devices = json.load(sys.stdin)["devices"]
every = [d for runtime, list_ in sorted(devices.items()) if "iOS" in runtime for d in list_]
if os.environ["KIND"] in ("ipad", "browse-ipad"):
    pads = [d for d in every if d["name"].startswith("iPad")]
    big = [d for d in pads if "Pro" in d["name"] and "13" in d["name"]]
    print((big or pads)[-1]["udid"])
else:
    phones = [d for d in every if d["name"].startswith("iPhone")]
    pro = [d for d in phones if "Pro" in d["name"] and "Max" not in d["name"]]
    print((pro or phones)[-1]["udid"])')
echo "Simulator: $device"
# The keyboard on the screen, not the Mac's.
defaults write com.apple.iphonesimulator ConnectHardwareKeyboard -bool false 2>/dev/null || true
xcrun simctl boot "$device" 2>/dev/null || true
xcrun simctl bootstatus "$device" -b >/dev/null
xcrun simctl ui "$device" appearance dark
xcrun simctl status_bar "$device" override --time 9:41 --batteryState charged --batteryLevel 100 \
  --cellularBars 4 --wifiBars 3 2>/dev/null || true
ditto "$app" "$screenshot_audio_dir/Seaglass.app" || exit 1
app="$screenshot_audio_dir/Seaglass.app"
plist="$app/Info.plist"
/usr/libexec/PlistBuddy -c "Add :NSAppTransportSecurity dict" "$plist" 2>/dev/null || true
/usr/libexec/PlistBuddy -c "Add :NSAppTransportSecurity:NSAllowsLocalNetworking bool true" "$plist" || exit 1
xcrun simctl install "$device" "$app" || exit 1
# The widgets: their extension known to the system once the app is installed.
if xcrun simctl spawn "$device" pluginkit -m -A -v -i com.onda.player.widgets 2>/dev/null | grep -q com.onda.player.widgets; then
  echo "Widgets: registered"
  xcrun simctl spawn "$device" pluginkit -m -A -v -i com.onda.player.widgets 2>/dev/null
else
  echo "::warning::The widgets' extension isn't registered on the simulator"
  xcrun simctl spawn "$device" pluginkit -m -A -v -p com.apple.widgetkit-extension 2>/dev/null | head -20
fi

# shot <file name> <language> <seconds to wait> <scene> [more launch arguments]
shot() {
  local name="$1" language="$2" wait="$3" scene="$4"
  shift 4
  xcrun simctl launch --terminate-running-process "$device" com.onda.player \
    -AppleLanguages "($language)" -SeaglassFixturePort "$screenshot_audio_port" -SeaglassScene "$scene" "$@" >/dev/null
  sleep "$wait"
  xcrun simctl io "$device" screenshot "$out/$name.png" >/dev/null || return
  # On a slow machine the simulator may show the app many seconds after it has started (measured in December 2026: up to
  # half a minute on the one with Xcode 27, whichever Xcode built the app): a page not drawn yet is waited for.
  local tries=0
  while [ "$tries" -lt 8 ] && blank "$out/$name.png"; do
    tries=$((tries + 1))
    sleep 5
    xcrun simctl io "$device" screenshot "$out/$name.png" >/dev/null || return
  done
  [ "$tries" -gt 0 ] && echo "$name was drawn $((tries * 5)) seconds late"
  blank "$out/$name.png" && echo "::warning::$name is blank"
  echo "Saved $name"
}

# Whether a picture shows nothing between the status bar and the bottom, where iPadOS 27 draws the window's corner on a page
# that isn't there yet.
blank() {
  sips -s format bmp -Z 120 "$1" --out "$out/.blank.bmp" >/dev/null 2>&1 || return 1
  python3 - "$out/.blank.bmp" <<'PY'
import struct, sys
data = open(sys.argv[1], "rb").read()
start, = struct.unpack_from("<I", data, 10)
width, height = struct.unpack_from("<ii", data, 18)
bits, = struct.unpack_from("<H", data, 28)
row = (width * bits + 31) // 32 * 4
seen = [data[start + y * row + x * (bits // 8) + channel]
        for y in range(abs(height)) if 0.1 <= (y if height > 0 else -height - 1 - y) / abs(height) < 0.9
        for x in range(width) for channel in range(3)]
sys.exit(0 if max(seen) - min(seen) <= 24 else 1)
PY
}

# Focused smoke captures for the Seaglass browsing screens on each device size.
if [ "$kind" = "metrolist" ]; then
  set -e
  recognizer="$screenshot_audio_dir/metrolist-scene"
  swiftc -O Tools/Screenshots/metrolist-scene.swift -o "$recognizer"
  capture_material_scene() {
    local name="$1" scene="$2"
    shift 2
    shot "$name-$mode" en 6 "$scene" -theme.style onda -theme.mode "$mode" "$@" || return 1
    local screenshot="$out/$name-$mode.png"
    for attempt in $(seq 1 9); do
      if "$recognizer" "$name" "$screenshot"; then
        echo "Verified visible $name in $mode mode"
        return 0
      fi
      sleep 3
      xcrun simctl io "$device" screenshot "$screenshot" >/dev/null || return 1
    done
    echo "::error::The $name scene in $mode mode did not show its expected content"
    return 1
  }
  failed=0
  for mode in light dark; do
    xcrun simctl uninstall "$device" com.onda.player
    xcrun simctl install "$device" "$app"
    capture_material_scene home metrolist-home || failed=1
    capture_material_scene library library || failed=1
    capture_material_scene playlist library-playlist || failed=1
    capture_material_scene settings settings || failed=1
    capture_material_scene player player-demo || failed=1
    capture_material_scene lyrics player-demo -SeaglassPanel lyrics || failed=1
    capture_material_scene room together || failed=1
    capture_material_scene recognition recognition || failed=1
  done
  xcrun simctl shutdown "$device" || true
  exit "$failed"
fi

# Focused smoke captures for the Seaglass browsing screens on each device size.
if [[ "$kind" == "browse" || "$kind" == "browse-ipad" ]]; then
  set -e
  shot browse-home-dark en 5 home -theme.style seaglass -theme.mode dark
  shot browse-home-light it 5 home -theme.style seaglass -theme.mode light
  shot browse-search en 5 search -theme.style seaglass
  shot browse-library en 5 library -theme.style seaglass
  shot browse-playlist en 6 library-playlist -theme.style seaglass
  # The playlist that is playing, in shuffle: its button lit, in the three looks.
  shot browse-playlist-shuffled it 6 library-playlist -SeaglassShuffled YES -theme.style seaglass
  shot browse-playlist-shuffled-classic it 6 library-playlist -SeaglassShuffled YES -theme.style classic
  shot browse-playlist-shuffled-onda it 6 library-playlist -SeaglassShuffled YES -theme.style onda
  # The keyboard in the app's own mode, whatever the phone's.
  shot browse-keyboard-dark it 9 "search:Artemide" -SeaglassTyping YES -theme.style classic -theme.mode dark
  shot browse-keyboard-light it 9 "search:Artemide" -SeaglassTyping YES -theme.style classic -theme.mode light
  shot browse-keyboard-onda it 9 "search:Artemide" -SeaglassTyping YES -theme.style onda -theme.mode dark
  shot browse-tempo it 6 player-demo -SeaglassPanel tempo -theme.style seaglass
  shot browse-playlist-end en 8 library-playlist-end -theme.style seaglass
  shot browse-playlist-light it 6 library-playlist -theme.style seaglass -theme.mode light
  shot browse-library-light it 5 library -theme.style seaglass -theme.mode light
  shot browse-album en 9 "album:MPREb_ePmUY37w4pZ" -theme.style seaglass
  shot browse-artist en 10 "artist:UCRr1xG_2WIDs18a6cIiCxeA" -theme.style seaglass
  shot browse-artist-light it 10 "artist:UCRr1xG_2WIDs18a6cIiCxeA" -theme.style seaglass -theme.mode light
  shot browse-lyrics en 6 player-demo -SeaglassPanel lyrics -theme.style seaglass
  xcrun simctl ui "$device" content_size accessibility-extra-extra-extra-large
  shot browse-playlist-large-text en 6 library-playlist -theme.style seaglass -theme.mode light
  xcrun simctl ui "$device" content_size large
  shot browse-settings en 5 settings -theme.style seaglass
  # The account's welcome screen, in the three looks.
  shot browse-account-welcome it 7 account-welcome -theme.style seaglass -theme.mode dark
  shot browse-account-welcome-light en 7 account-welcome -theme.style seaglass -theme.mode light
  shot browse-account-welcome-classic it 7 account-welcome -theme.style classic -theme.mode dark
  shot browse-account-welcome-onda de 7 account-welcome -theme.style onda -theme.mode light
  # "Ascolta insieme": outside a room, in one (held here, or heard from who holds it), what opens over it, a link's
  # question, and the player in a room (see `DemoRoom`).
  shot browse-room it 6 together -theme.style seaglass -theme.mode dark
  shot browse-room-in it 8 together:in -theme.style seaglass -theme.mode dark
  shot browse-room-in-light en 8 together:in -theme.style classic -theme.mode light
  shot browse-room-in-onda tr 8 together:in -theme.style onda -theme.mode dark
  shot browse-room-guest de 8 together:guest -theme.style seaglass -theme.mode light
  shot browse-room-share it 8 together:in:invite -theme.style seaglass -theme.mode dark
  shot browse-room-share-light fr 8 together:in:invite -theme.style classic -theme.mode light
  shot browse-room-people it 8 together:in:people -theme.style onda -theme.mode dark
  shot browse-room-device ru 8 together:guest:device -theme.style classic -theme.mode dark
  shot browse-room-add it 8 together:in:add -theme.style seaglass -theme.mode dark
  shot browse-room-leave de 8 together:in:leave -theme.style onda -theme.mode light
  shot browse-room-invite de 6 together:invite -theme.style onda -theme.mode dark
  # A room next door, found over Bluetooth: in the page's list, and come up over the Home.
  shot browse-room-near it 8 together:near -theme.style seaglass -theme.mode dark
  shot browse-room-near-light de 8 together:near -theme.style classic -theme.mode light
  shot browse-room-card it 8 together:card -theme.style seaglass -theme.mode dark
  shot browse-room-card-light en 8 together:card -theme.style onda -theme.mode light
  shot browse-room-player it 7 together:player -theme.style seaglass
  shot browse-room-player-classic ru 7 together:player -theme.style classic
  shot browse-room-tempo it 8 together:player -SeaglassPanel tempo -theme.style seaglass
  shot browse-widgets en 5 widgets -theme.style seaglass
  shot browse-player-regression en 6 player-demo -theme.style seaglass
  # The demo and "Ordina per il mix" make and analyse their songs as they open: slow in a Debug build, the
  # first time (the second shot of each finds them made).
  shot browse-automix-demo en 90 automix-demo -theme.style seaglass
  shot browse-automix-demo-classic it 20 automix-demo -theme.style classic -theme.mode light
  shot browse-mix-order en 90 mix-order -theme.style seaglass
  shot browse-mix-order-classic en 25 mix-order -theme.style classic
  # The smart collections with an empty library (nothing has played or been liked on this simulator).
  shot browse-smart-library en 6 library -theme.style seaglass
  shot browse-smart-recent-empty en 6 smart:recent -theme.style seaglass
  shot browse-smart-forgotten-empty it 6 smart:forgottenFavourites -theme.style seaglass -theme.mode light
  shot browse-smart-classic en 6 smart:downloaded -theme.style classic
  shot browse-recap en 8 recap -theme.style seaglass
  shot browse-recap-few it 8 recap:few -theme.style seaglass -theme.mode light
  shot browse-recap-classic en 8 recap -theme.style classic
  shot browse-recap-year en 8 recap:year -theme.style seaglass
  shot browse-verse en 10 player-demo -SeaglassPanel lyrics -SeaglassVerse YES -theme.style seaglass
  xcrun simctl shutdown "$device"
  exit 0
fi

# The classic interface style (Settings › Aspetto › Classico): the main pages and the player.
if [ "$kind" = "classic" ]; then
  shot classic-1-home en 14 home -theme.style classic
  shot classic-2-search en 12 "search:daft punk" -theme.style classic
  shot classic-3-library en 6 library -theme.style classic
  shot classic-4-player en 15 "player:K0HSD_i2DvA" -theme.style classic
  shot classic-5-album en 9 "album:MPREb_ePmUY37w4pZ" -theme.style classic
  shot classic-6-artist en 10 "artist:UCRr1xG_2WIDs18a6cIiCxeA" -theme.style classic
  shot classic-7-settings en 5 settings -theme.style classic
  shot classic-8-home-italian it 10 home -theme.style classic
  shot classic-9-browse en 5 search -theme.style classic
  shot classic-10-library-playlist en 6 library-playlist -theme.style classic
  shot classic-10b-library-playlist-end en 8 library-playlist-end -theme.style classic
  shot classic-11-player en 6 player-demo -theme.style classic
  shot classic-12-player-below en 6 player-demo -SeaglassPanel below -theme.style classic
  shot classic-13-lyrics en 6 player-demo -SeaglassPanel lyrics -theme.style classic
  shot classic-14-profile en 5 profile -theme.style classic
  shot classic-15-home-light en 10 home -theme.style classic -theme.mode light
  shot classic-16-library-light en 6 library-playlist -theme.style classic -theme.mode light
  shot classic-17-search-light en 5 search -theme.style classic -theme.mode light
  shot classic-18-queue en 7 player-demo -SeaglassPanel queue -theme.style classic
  xcrun simctl shutdown "$device" || true
  exit 0
fi

# The website's pictures (site/assets/shots): each interface style, dark and light, in English on the
# demo songs. Home comes after the player, so it has something played to show.
if [ "$kind" = "site" ]; then
  # A slow simulator can be photographed before the app has drawn anything: such a picture is nearly
  # all black, so its file is small. It gets more time.
  site_shot() {
    shot "$@"
    for _ in 1 2 3; do
      [ "$(stat -f %z "$out/$1.png" 2>/dev/null || echo 0)" -gt 250000 ] && return
      echo "$1 is empty: taken again"
      sleep 8
      xcrun simctl io "$device" screenshot "$out/$1.png" >/dev/null
    done
  }
  for style in seaglass classic onda; do
    for mode in dark light; do
      # Installed again, so the library holds the demo's playlist once.
      xcrun simctl uninstall "$device" com.onda.player && xcrun simctl install "$device" "$app" || exit 1
      site_shot "site-$style-player-$mode" en 7 player-demo -theme.style "$style" -theme.mode "$mode"
      site_shot "site-$style-playlist-$mode" en 7 library-playlist -theme.style "$style" -theme.mode "$mode"
      site_shot "site-$style-home-$mode" en 12 home -theme.style "$style" -theme.mode "$mode"
    done
    site_shot "site-$style-lyrics-dark" en 7 player-demo -SeaglassPanel lyrics -theme.style "$style" -theme.mode dark
    site_shot "site-$style-queue-dark" en 7 player-demo -SeaglassPanel queue -theme.style "$style" -theme.mode dark
  done
  site_shot site-recap en 8 recap -theme.style seaglass -theme.mode dark
  site_shot site-tempo en 10 player-demo -SeaglassPanel tempo -playback.tempo 0.045 -theme.style seaglass -theme.mode dark
  xcrun simctl shutdown "$device" || true
  exit 0
fi

# The Onda interface style (Settings › Aspetto › Onda): Classico's pages in its own colours, dark and light.
if [ "$kind" = "onda" ]; then
  shot onda-1-home en 14 home -theme.style onda -theme.mode dark
  shot onda-2-search en 12 "search:daft punk" -theme.style onda -theme.mode dark
  shot onda-3-library en 6 library -theme.style onda -theme.mode dark
  shot onda-4-player en 6 player-demo -theme.style onda -theme.mode dark
  shot onda-5-queue en 7 player-demo -SeaglassPanel queue -theme.style onda -theme.mode dark
  shot onda-6-lyrics en 6 player-demo -SeaglassPanel lyrics -theme.style onda -theme.mode dark
  shot onda-7-library-playlist en 6 library-playlist -theme.style onda -theme.mode dark
  shot onda-8-profile en 5 profile -theme.style onda -theme.mode dark
  shot onda-9-settings en 5 settings -theme.style onda -theme.mode dark
  shot onda-10-home-light en 10 home -theme.style onda -theme.mode light
  shot onda-11-library-light en 6 library-playlist -theme.style onda -theme.mode light
  shot onda-11b-library-main-light en 6 library -theme.style onda -theme.mode light
  shot onda-11c-settings-light en 5 settings -theme.style onda -theme.mode light
  shot onda-12-search-light en 5 search -theme.style onda -theme.mode light
  shot onda-13-queue-light en 7 player-demo -SeaglassPanel queue -theme.style onda -theme.mode light
  shot onda-14-player-below en 6 player-demo -SeaglassPanel below -theme.style onda -theme.mode dark
  shot onda-15-browse en 5 search -theme.style onda -theme.mode dark
  shot onda-16-history en 6 history -theme.style onda -theme.mode dark
  shot onda-17-history-light it 12 history -theme.style onda -theme.mode light
  # The tempo panel on Onda's sea, and the lyrics with the karaoke beside them.
  shot onda-18-tempo en 10 player-demo -SeaglassPanel tempo -playback.tempo 0.045 -theme.style onda -theme.mode dark
  shot onda-19-tempo-light en 10 player-demo -SeaglassPanel tempo -playback.tempo 0.045 -theme.style onda -theme.mode light
  shot onda-20-lyrics-light en 6 player-demo -SeaglassPanel lyrics -theme.style onda -theme.mode light
  xcrun simctl shutdown "$device" || true
  exit 0
fi

if [ "$kind" = "recognition" ] || [ "$kind" = "ipad" ]; then
  shot recognition-1-listening en 4 recognition:listening
  shot recognition-2-result en 4 recognition:result
fi
if [ "$kind" = "recognition" ]; then
  xcrun simctl shutdown "$device" || true
  exit 0
fi

if [ "$kind" = "ipad" ]; then
  shot ipad-1-home en 14 home
  shot ipad-2-search en 12 "search:daft punk"
  shot ipad-3-album en 8 "album:MPREb_ePmUY37w4pZ"
  shot ipad-4-library en 5 library
  shot ipad-5-player en 15 "player:K0HSD_i2DvA"
  shot ipad-6-artist en 10 "artist:UCRr1xG_2WIDs18a6cIiCxeA"
  shot ipad-7-settings en 5 settings
  # The player as in landscape, scaled into the portrait screen (see LaunchScene.previewsLandscape).
  shot ipad-8-player-landscape en 15 "player:K0HSD_i2DvA" -SeaglassOrientation landscape
  shot ipad-9-player-queue-landscape en 15 "player:K0HSD_i2DvA" -SeaglassOrientation landscape -SeaglassPanel queue
  xcrun simctl shutdown "$device" || true
  exit 0
fi

shot 1-home en 14 home
shot 2-search en 12 "search:daft punk"
shot 3-artist en 10 "artist:UCRr1xG_2WIDs18a6cIiCxeA"
shot 4-album en 8 "album:MPREb_ePmUY37w4pZ"
shot 5-library en 5 library
shot 6-settings en 5 settings
shot 7-player en 15 "player:K0HSD_i2DvA"
shot 8-home-italian it 10 home

# Downloads: sample songs start downloading, seen once while they run and again later in the same launch.
shot 9-downloading en 9 "downloads"
sleep 30
xcrun simctl io "$device" screenshot "$out/10-downloaded.png" >/dev/null && echo "Saved 10-downloaded"
shot 11-storage en 6 storage
shot 12-album-downloads en 8 "album:MPREb_ePmUY37w4pZ"

shot 13-song-info en 14 "info:MPREb_ePmUY37w4pZ"
shot 14-equalizer en 6 equalizer
shot 15-song-info-italian it 14 "info:MPREb_ePmUY37w4pZ"
# The tempo fader, at +4.5 %.
shot 15b-tempo en 15 "player:K0HSD_i2DvA" -SeaglassPanel tempo -playback.tempo 0.045
# The lyrics with the karaoke beside them, as Apple Music's Sing.
shot 15c-sing en 8 player-demo -SeaglassPanel lyrics
# The lyrics' preview under the cover (Settings › Testi › Anteprima nel player): its space has one
# height, so the cover keeps its size line after line. Classico and Onda are at the end.
shot 15d-player-lyrics en 8 player-demo -lyrics.inPlayer YES

# The player card stopped half way between the mini player and the full screen.
xcrun simctl launch --terminate-running-process "$device" com.onda.player \
  -AppleLanguages "(en)" -SeaglassFixturePort "$screenshot_audio_port" -SeaglassScene "player:K0HSD_i2DvA" -SeaglassCardProgress 0.55 >/dev/null
sleep 12
xcrun simctl io "$device" screenshot "$out/16-player-card.png" >/dev/null && echo "Saved 16-player-card"

# The Mix editor, on two songs it makes itself (YouTube's audio isn't available to CI).
shot 17-mix en 25 mix
shot 18-mix-options en 25 "mix:options"
shot 19-mix-edit en 25 "mix:edit"

# The other languages: Arabic (right to left), Japanese and German (long words).
shot 20-home-arabic ar 10 home
shot 21-player-arabic ar 12 "player:K0HSD_i2DvA"
shot 22-settings-japanese ja 5 settings
shot 23-settings-german de 5 settings

# A system banner ("Ready for Apple Intelligence") can come down over the first ones, a minute or
# so after the simulator starts: these are taken again, long after. (Not Home: by now it shows the
# Mix demo's playlists.)
shot 2-search en 12 "search:daft punk"
shot 3-artist en 10 "artist:UCRr1xG_2WIDs18a6cIiCxeA"

# The lyrics' preview in the other two styles (last, so no other shot follows a style change).
shot 15e-player-lyrics-classic en 8 player-demo -lyrics.inPlayer YES -theme.style classic
shot 15f-player-lyrics-onda en 8 player-demo -lyrics.inPlayer YES -theme.style onda -theme.mode dark

xcrun simctl shutdown "$device" || true
