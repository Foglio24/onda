#!/usr/bin/env bash
set -euo pipefail

apk="$(realpath "$1")"
out="$2"
export ANDROID_SERIAL="${ANDROID_SERIAL:-$("$ADB" get-serialno)}"
[[ "$ANDROID_SERIAL" == emulator-* ]] || exit 1
mkdir -p "$out"
cd "$out"
pkg=com.onda.seaglass
model=UVR-MDX-NET-Voc_FT.onnx

"$ADB" shell cmd connectivity airplane-mode enable
"$ADB" shell svc wifi disable
"$ADB" install -r -g "$apk"
"$ADB" shell pm clear "$pkg"
"$ADB" shell run-as "$pkg" mkdir -p files/karaoke
"$ADB" shell -T "run-as $pkg sh -c 'cat > files/karaoke/$model'" < "$KARAOKE_PROBE_MODEL"
"$ADB" shell cat /proc/meminfo > memory-config.txt
"$ADB" shell cat /sys/devices/system/cpu/online >> memory-config.txt
"$ADB" shell input keyevent 82
"$ADB" logcat -c
SDL_VIDEODRIVER=dummy "$SCRCPY" --no-window --no-video --no-playback --require-audio \
  --audio-source=output --audio-codec=raw --record=output.wav --time-limit=125 > capture.log 2>&1 &
capture=$!
finish() {
  kill -INT "$capture" 2>/dev/null || true
  wait "$capture" 2>/dev/null || true
}
trap finish EXIT
sleep 3
if ! kill -0 "$capture" 2>/dev/null; then cat capture.log; exit 1; fi
"$ADB" shell am start -W -n "$pkg/.MainActivity" --es scene karaoke-probe
deadline=$((SECONDS + 100))
while ((SECONDS < deadline)); do
  pid="$("$ADB" shell pidof -s "$pkg" | tr -d '\r' || true)"
  if [[ "$pid" =~ ^[0-9]+$ ]]; then
    {
      date +%s.%N
      "$ADB" shell run-as "$pkg" cat "/proc/$pid/status" | grep -E '^Vm(HWM|RSS):' || true
    } >> memory.log
  fi
  "$ADB" logcat -d -v epoch -s 'KaraokeProbe:*' 'Karaoke:*' 'AndroidRuntime:E' 'lmkd:*' > player.log
  if grep -q 'Replays finished' player.log; then break; fi
  sleep 2
done
"$ADB" shell dumpsys meminfo -s "$pkg" > after.txt
"$ADB" exec-out screencap -p > phone.png
finish
trap - EXIT

python3 - <<'CHECK'
import array
import math
import re
import subprocess
from pathlib import Path

log = Path("player.log").read_text()
assert "1 worker(s), conserve memory: true" in log, "The constrained runtime profile did not activate"

def timestamp(what):
    line = next((line for line in log.splitlines() if what in line), "")
    assert line, f"{what} was not observed"
    return float(line.split()[0])

start = timestamp("Fixture playing")
first = timestamp("KaraokeTest: piece")
ready = timestamp("Separation result: Ready")
print(f"First piece after {first - start:.2f} s, ready after {ready - start:.2f} s")
assert ready - start < 54, "Separation never played on the first cold start"
memory = Path("memory.log").read_text()
rss = [int(x) for x in re.findall(r"^VmRSS:\s+(\d+)", memory, re.M)]
if rss:
    print(f"Peak sampled app RSS {max(rss)/1024:.1f} MiB, final sampled RSS {rss[-1]/1024:.1f} MiB")
    assert rss[-1] < 2_500_000, "The model left too little room for Android playback"

# The 1273 Hz pilot stays audible even when the generated voice is removed.
pilot = array.array("h")
pilot.frombytes(subprocess.check_output([
    "ffmpeg", "-v", "error", "-i", "output.wav", "-af", "bandpass=f=1273:width_type=h:w=100",
    "-ac", "1", "-ar", "8000", "-f", "s16le", "-"
]))
window = 400
power = [math.sqrt(sum(v*v for v in pilot[i:i + window]) / window) / 32768
         for i in range(0, len(pilot) - window, window)]
first = next(i for i, level in enumerate(power) if level > 0.025)
track = power[first + 5:first + 53 * 20]
assert len(track) >= 52 * 20, "Karaoke capture stopped before the end of the fixture"
silent = longest = 0
for level in track:
    silent = 0 if level > 0.015 else silent + 1
    longest = max(longest, silent)
print(f"Longest pilot interruption while playing: {longest / 20:.2f} s")
assert longest <= 3, "Playback stalled while karaoke prepared"

timestamp("Replays finished")
wet_request = timestamp("Cached vocal removal requested") - start
dry_request = timestamp("Dry replay requested") - start

def pilot_onset(request):
    estimate = first + round(request * 20)
    if estimate >= len(power):
        raise AssertionError("The capture ended before the replay")
    for i in range(max(20, estimate - 22), min(len(power) - 5, estimate + 50)):
        if power[i] > 0.025 and max(power[i - 12:i - 2]) < 0.015 and min(power[i:i + 5]) > 0.025:
            return i
    raise AssertionError("No discrete pilot onset after the replay request")

dry_start = pilot_onset(dry_request)
wet_start = pilot_onset(wet_request)
speech = array.array("h")
speech.frombytes(subprocess.check_output([
    "ffmpeg", "-v", "error", "-i", "output.wav",
    "-af", "highpass=f=220,lowpass=f=3600,bandreject=f=1273:width_type=h:w=140",
    "-ac", "1", "-ar", "8000", "-f", "s16le", "-"
]))

def speech_power(start):
    return [sum(v*v for v in speech[i*window:(i + 1)*window]) / window
            for i in range(start, start + 120)]

dry = speech_power(dry_start)
wet = speech_power(wet_start + 120)
voiced = [i for i in range(len(dry)) if dry[i] > .0001 * 32768**2]
assert voiced, "No speech was found in the generated dry replay"
attenuation = 10 * math.log10(sum(wet[i] for i in voiced) / sum(dry[i] for i in voiced))
print(f"Speech-band change in the cached mono replay: {attenuation:.1f} dB")
assert attenuation <= -3, "The voice remained audible in the mono karaoke output"
CHECK
