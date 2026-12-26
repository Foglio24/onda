#!/usr/bin/env bash
# For a try, see drive.cjs.
set -uo pipefail
pkg=com.onda.seaglass
adb install -r -g seaglass.apk || exit 1
adb shell settings put global hide_error_dialogs 1
adb shell am set-debug-app --persistent "$pkg"
adb shell dumpsys webviewupdate | grep -i "current webview"
sleep 20
adb shell am start -W -S -n "$pkg/.MainActivity" | tail -2
sleep 20
adb shell am start -W -S -n "$pkg/.MainActivity" --es scene spotify | tail -2
sleep 25
adb exec-out screencap -p > sign-in.png
adb shell cat /proc/net/unix | grep -o "@webview_devtools_remote.*"
node Tools/SpotifyWebView/drive.cjs
adb logcat -d | grep -E "AndroidRuntime|FATAL" | head -10
