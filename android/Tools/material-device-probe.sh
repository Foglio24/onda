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
trap 'adb logcat -d -s MaterialProbe:I AndroidRuntime:E > "$output/device.log" || true' EXIT

for mode in light dark; do
    for page in home search library playlist settings appearance player lyrics; do
        adb logcat -c
        adb shell am start -W -S -n "$activity" --es scene "material-probe-$page" --es style onda --es mode "$mode"
        ready=0
        for poll in {1..15}; do
            if adb logcat -d -s MaterialProbe:I | grep -q "ready $mode $page"; then
                ready=1
                break
            fi
            sleep 2
        done
        if [ "$ready" -eq 0 ]; then
            echo "Timed out on $mode $page"
            exit 1
        fi
        adb logcat -d -s MaterialContrast:I > "$output/$mode-$page-colors.txt"
        grep -q "dynamic mode=$mode" "$output/$mode-$page-colors.txt"
        sleep 2
        adb exec-out screencap -p > "$output/$mode-$page.png"
        adb shell uiautomator dump /sdcard/material-window.xml >/dev/null
        adb pull /sdcard/material-window.xml "$output/$mode-$page.xml" >/dev/null
        if [ "$page" = player ]; then
            read -r x y < <(python3 - "$output/$mode-$page.xml" <<'PY_COORDS'
import re
import sys
import xml.etree.ElementTree as ET
for node in ET.parse(sys.argv[1]).iter("node"):
    if node.get("content-desc") != "Coda":
        continue
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    print((left + right) // 2, (top + bottom) // 2)
    break
PY_COORDS
)
            adb shell input tap "$x" "$y"
            sleep 2
            adb exec-out screencap -p > "$output/$mode-queue.png"
            adb shell uiautomator dump /sdcard/material-window.xml >/dev/null
            adb pull /sdcard/material-window.xml "$output/$mode-queue.xml" >/dev/null
        fi
    done
done
