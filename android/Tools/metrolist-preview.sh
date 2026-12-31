#!/usr/bin/env bash
set -euo pipefail

apk="$1"
output="$2"
package=com.onda.seaglass
activity="$package/.MainActivity"
mkdir -p "$output"
adb install -g -r "$apk"
adb shell svc wifi disable
adb shell svc data disable
adb shell cmd locale set-app-locales "$package" --locales it
adb shell wm size 864x1920
adb shell wm density 384
adb shell settings put global hide_error_dialogs 1
adb shell input keyevent KEYCODE_HOME
sleep 8
trap 'adb logcat -d -s MetrolistPreview:I AndroidRuntime:E > "$output/device.log" || true' EXIT

capture() {
    local style="$1" mode="$2" page="$3"
    local name="$style-$mode-$page"
    adb logcat -c
    adb shell am start -W -S -n "$activity" --es scene "metrolist-preview-$page" --es style "$style" --es mode "$mode"
    for attempt in {1..18}; do
        if adb logcat -d -s MetrolistPreview:I | grep -q "ready $mode $page"; then
            sleep 2
            adb exec-out screencap -p > "$output/$name.png"
            if [ "$page" = home ] && adb shell uiautomator dump /sdcard/metrolist-window.xml >/dev/null; then
                adb pull /sdcard/metrolist-window.xml "$output/$name.xml" >/dev/null
            fi
            return
        fi
        sleep 2
    done
    echo "::error::Timed out on $name"
    return 1
}

if [ "${3:-}" = home ]; then
    capture classic dark home
    capture seaglass dark home
    capture onda dark home
    exit 0
fi

for mode in light dark; do
    for page in home library playlist settings player lyrics room recognition; do
        capture onda "$mode" "$page"
    done
done
for style in seaglass classic; do
    capture "$style" dark home
done
