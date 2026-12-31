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
adb shell input keyevent KEYCODE_HOME
sleep 20
adb shell getprop ro.build.fingerprint > "$output/device-info.txt"
adb shell cat /proc/loadavg >> "$output/device-info.txt"
adb logcat -c -b all || true

capture_diagnostics() {
    adb logcat -b all -d -v threadtime > "$output/device.log" 2>&1 || true
    adb logcat -b crash -d -v threadtime > "$output/crash.log" 2>&1 || true
    adb shell dumpsys activity exit-info "$package" > "$output/exit-info.txt" 2>&1 || true
    adb shell dumpsys dropbox --print data_app_native_crash > "$output/native-crashes.txt" 2>&1 || true
    adb shell dumpsys dropbox --print SYSTEM_TOMBSTONE > "$output/tombstones.txt" 2>&1 || true
    adb shell dumpsys dropbox --print data_app_anr > "$output/app-anrs.txt" 2>&1 || true
}
trap capture_diagnostics EXIT

capture_and_check() {
    local page="$1" kind="$2"
    for attempt in {1..5}; do
        local frame="$output/$page-attempt-$attempt.png"
        adb exec-out screencap -p > "$frame"
        if python3 "$checker" "$kind" "$frame" 2>"$output/$page-check.log"; then
            mv "$frame" "$output/$page.png"
            mv "${frame%.png}.ocr.txt" "$output/$page.ocr.txt"
            return
        fi
        printf '%s frame %s, app pid %s\n' "$page" "$attempt" "$(adb shell pidof "$package" || true)" >&2
        sleep 2
    done
    cat "$output/$page-check.log" >&2
    return 1
}

adb shell am start -W -S -n "$activity" --es scene home --es style seaglass --es mode dark
sleep 15
adb exec-out screencap -p > "$output/seaglass-before-fixture.png"
printf 'App pid on Seaglass Home before the fixture: %s\n' "$(adb shell pidof "$package" || true)"

failure=0
for style in onda classic seaglass; do
    adb shell am start -W -S -n "$activity" --es scene home-playlists-probe --es style "$style" --es mode dark
    sleep 4
    if ! point="$(capture_and_check "$style-home" home)"; then
        failure=1
        continue
    fi
    read -r x y <<< "$point"
    adb shell input tap "$x" "$y"
    sleep 2
    if ! capture_and_check "$style-playlist" playlist; then
        failure=1
        continue
    fi
    echo "$style: playlist section, generated cover and tap verified"
done
exit "$failure"
