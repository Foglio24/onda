#!/usr/bin/env bash
set -euo pipefail

apk="$1"
output="$2"
package=com.onda.seaglass
activity="$package/.MainActivity"
checker="$(dirname "$0")/verify-home-playlists-screens.py"
mkdir -p "$output"
adb install -g -r "$apk"
adb shell svc wifi disable
adb shell svc data disable
adb shell cmd locale set-app-locales "$package" --locales it
adb shell wm size 864x1920
adb shell wm density 384
adb shell settings put global hide_error_dialogs 1
trap 'adb logcat -d -s AndroidRuntime:E ActivityTaskManager:I > "$output/device.log" || true' EXIT

capture_and_check() {
    local page="$1" kind="$2"
    for attempt in {1..5}; do
        adb exec-out screencap -p > "$output/$page.png"
        if python3 "$checker" "$kind" "$output/$page.png" 2>"$output/$page-check.log"; then
            return
        fi
        sleep 2
    done
    cat "$output/$page-check.log" >&2
    return 1
}

for style in seaglass classic onda; do
    adb shell am start -W -S -n "$activity" --es scene home-playlists-probe --es style "$style" --es mode dark
    sleep 4
    point="$(capture_and_check "$style-home" home)"
    read -r x y <<< "$point"
    adb shell input tap "$x" "$y"
    sleep 2
    capture_and_check "$style-playlist" playlist
    echo "$style: playlist section, generated cover and tap verified"
done
