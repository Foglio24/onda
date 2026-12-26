#!/usr/bin/env bash
# For a try, see drive.cjs.
set -uo pipefail
pkg=com.onda.seaglass
adb install -r -g seaglass.apk || exit 1
adb shell settings put global hide_error_dialogs 1
adb shell dumpsys webviewupdate | grep -i "current webview"
sleep 15
for kase in late nobody slow; do
  echo "=== $kase"
  adb shell pm clear "$pkg"
  adb shell am set-debug-app --persistent "$pkg"
  adb shell am start -W -S -n "$pkg/.MainActivity" | tail -1
  sleep 12
  adb shell am start -W -S -n "$pkg/.MainActivity" --es scene spotify | tail -1
  sleep 20
  timeout 170 node Tools/SpotifyWebView/drive.cjs "$kase"
done
adb logcat -d | grep -E "AndroidRuntime|FATAL" | head -10
