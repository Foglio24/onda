#!/usr/bin/env bash
# For a try: three transitions in a row on an emulator with a working sound output, recorded and listened to.
set -uo pipefail
pkg=com.onda.seaglass
adb root; sleep 3; adb wait-for-device
adb install -r -g seaglass.apk || exit 1
adb shell settings put global hide_error_dialogs 1
adb shell am set-debug-app --persistent "$pkg"
adb shell mkdir -p /data/local/tmp/mixtry
adb push songs/*.webm /data/local/tmp/mixtry/ > /dev/null
adb shell chmod 755 /data/local/tmp/mixtry; adb shell chmod 644 "/data/local/tmp/mixtry/*"
adb shell am start -W -S -n "$pkg/.MainActivity" | tail -1
for _ in $(seq 1 48); do load=$(adb shell cat /proc/loadavg | cut -d' ' -f1); awk -v l="$load" 'BEGIN { exit !(l < 4.0) }' && break; sleep 5; done
echo "load $(adb shell cat /proc/loadavg)"; pactl list short clients
for mode in crossfade automix automix-slow; do
  [ "$mode" = automix-slow ] && { adb shell "echo 2500 > /data/local/tmp/mixtry/delay; chmod 644 /data/local/tmp/mixtry/delay"; }
  adb logcat -c
  parec -d phone.monitor --format=s16le --rate=48000 --channels=2 > "$mode.raw" 2> /dev/null &
  rec=$!
  adb shell am start -W -S -n "$pkg/.MainActivity" --es scene mixtry --es query "${mode%-slow}" | tail -1
  sleep 195
  kill "$rec"
  echo "=== $mode"
  adb logcat -d -s AutoMix:* Transitions:* AndroidRuntime:E | grep -v "	at "
  echo "sound output's errors: $(adb logcat -d | grep -c "pcm_writei failed")"
  adb shell am force-stop "$pkg"
  sleep 2
done
exit 0
