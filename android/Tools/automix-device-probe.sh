#!/usr/bin/env bash
# Run only against the isolated test emulator and its synthesized assets.
set -euo pipefail
apk="$1"
out="$2"
mode="${3:-clean}"
mkdir -p "$out"
pkg=com.onda.seaglass
serial="${ANDROID_SERIAL:-$("$ADB" get-serialno)}"
[[ "$serial" == emulator-* ]] || { echo "Use an isolated Android emulator." >&2; exit 1; }

# The emulator can restart its ADB transport shortly after the runner reports boot complete.
# Wait through short disconnects and confirm the privileged shell before injecting the fixture.
rooted=false
for _ in $(seq 1 12); do
  if timeout 8 "$ADB" wait-for-device; then
    uid="$(timeout 5 "$ADB" shell id -u 2>/dev/null | tr -d '\r' || true)"
    if [[ "$uid" == 0 ]]; then
      rooted=true
      break
    fi
    timeout 6 "$ADB" root || true
  fi
  sleep 4
done
if [[ "$rooted" != true ]]; then
  "$ADB" devices -l >&2
  echo "The isolated emulator did not provide a root shell." >&2
  exit 1
fi
"$ADB" shell input keyevent 82
"$ADB" install -r -g "$apk"
"$ADB" shell pm clear "$pkg"
"$ADB" shell cmd connectivity airplane-mode enable
"$ADB" shell svc wifi disable
if [[ "$mode" == poisoned ]]; then
  cache="/data/user/0/$pkg/cache"
  app_uid="$("$ADB" shell "stat -c '%u' /data/user/0/$pkg" | tr -d '\r')"
  [[ "$app_uid" =~ ^[0-9]+$ ]]
  printf 'Partial WebM copy from an interrupted stream.\n' > "$out/truncated.audio"
  "$ADB" push "$out/truncated.audio" /data/local/tmp/onda-truncated.audio
  "$ADB" shell "mkdir -p '$cache/automix' && cp /data/local/tmp/onda-truncated.audio '$cache/automix/AutoMixA124.audio' && chown -R '$app_uid:$app_uid' '$cache/automix' && restorecon -RF '$cache/automix'"
fi

"$ADB" logcat -c
SDL_VIDEODRIVER=dummy "$SCRCPY" --no-window --no-video --no-playback --require-audio --audio-source=output --audio-codec=raw --record="$out/output.wav" --time-limit=330 > "$out/capture.log" 2>&1 &
capture=$!
finish() {
  kill -INT "$capture" 2>/dev/null || true
  wait "$capture" 2>/dev/null || true
}
trap finish EXIT
sleep 3
if ! kill -0 "$capture" 2>/dev/null; then
  cat "$out/capture.log" >&2
  exit 1
fi
"$ADB" shell am start -W -n "$pkg/.MainActivity" --es scene automix --es query natural
deadline=$((SECONDS + 298))
while ((SECONDS < deadline)); do
  "$ADB" logcat -d -v epoch -s 'AutoMix:*' 'Transitions:*' 'AndroidRuntime:E' > "$out/player.log"
  if grep -q 'Handing back' "$out/player.log"; then
    sleep 26
    break
  fi
  sleep 2
done
"$ADB" logcat -d -v epoch -s 'AutoMix:*' 'Transitions:*' 'AndroidRuntime:E' > "$out/player.log"
"$ADB" exec-out screencap -p > "$out/playing.png"
"$ADB" shell am start -W -n "$pkg/.MainActivity" --es scene settings/playback >/dev/null
sleep 3
"$ADB" exec-out screencap -p > "$out/settings.png"
finish
trap - EXIT
ffprobe -v error -select_streams a:0 -show_entries stream=codec_name,duration \
  -of default=noprint_wrappers=1 "$out/output.wav" | tee "$out/audio-info.txt"
test -s "$out/output.wav"
