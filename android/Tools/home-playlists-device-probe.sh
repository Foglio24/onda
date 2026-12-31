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

capture() {
    local page="$1" label="$2"
    for attempt in {1..10}; do
        adb shell rm -f /sdcard/home-playlists-window.xml
        if adb shell uiautomator dump /sdcard/home-playlists-window.xml >/dev/null &&
            adb pull /sdcard/home-playlists-window.xml "$output/$page.xml" >/dev/null 2>&1 &&
            grep -qF "text=\"$label\"" "$output/$page.xml"; then
            adb exec-out screencap -p > "$output/$page.png"
            return
        fi
        sleep 1
    done
    adb exec-out screencap -p > "$output/$page.png"
    printf 'Could not find %s on %s\n' "$label" "$page" >&2
    return 1
}

for style in seaglass classic onda; do
    adb shell am start -W -S -n "$activity" --es scene home-playlists-probe --es style "$style" --es mode dark
    sleep 4
    capture "$style-home" "Le tue playlist"
    read -r x y < <(python3 - "$output/$style-home.xml" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

nodes = {node.get("text"): node.get("bounds") for node in ET.parse(sys.argv[1]).iter("node") if node.get("text")}

def center(text):
    left, top, right, bottom = map(int, re.findall(r"\d+", nodes[text]))
    return (left + right) // 2, (top + bottom) // 2

heading = center("Le tue playlist")
first = center("Prima sessione")
second = center("Seconda sessione")
assert heading[1] < first[1] and first[0] < second[0], nodes
later_titles = ("Preferiti", "Brani che ti piacciono", "Accesso rapido", "Il tuo mix di oggi", "Mood", "Scelti per te", "Ascoltati di recente", "Recenti")
visible = [title for title in later_titles if title in nodes]
assert visible and all(center(title)[1] > heading[1] for title in visible), nodes
print(*second)
PY
)
    adb shell input tap "$x" "$y"
    sleep 3
    capture "$style-playlist" "Brezza di prova"
    python3 - "$output/$style-playlist.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET
texts = {node.get("text") for node in ET.parse(sys.argv[1]).iter("node")}
assert {"Seconda sessione", "Brezza di prova"} <= texts and "Le tue playlist" not in texts, texts
PY
done
