#!/usr/bin/env bash
# For a try, see drive.cjs.
set -uo pipefail
pkg=com.onda.seaglass
adb install -r -g seaglass.apk || exit 1
adb shell settings put global hide_error_dialogs 1
adb shell dumpsys webviewupdate | grep -i "current webview"
for _ in $(seq 1 48); do load=$(adb shell cat /proc/loadavg | cut -d' ' -f1); awk -v l="$load" 'BEGIN { exit !(l < 4.0) }' && break; sleep 5; done
for kase in never lost; do
  echo "=== $kase"
  adb shell pm clear "$pkg"
  adb shell am set-debug-app --persistent "$pkg"
  adb shell am start -W -S -n "$pkg/.MainActivity" | tail -1
  sleep 12
  adb shell am start -W -S -n "$pkg/.MainActivity" --es scene spotify | tail -1
  sleep 20
  timeout 210 node Tools/SpotifyWebView/drive.cjs "$kase"
done
adb logcat -d | grep -E "AndroidRuntime|FATAL" | head -10; exit 0
