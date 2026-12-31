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
  --audio-source=output --audio-codec=raw --record=output.wav --time-limit=240 > capture.log 2>&1 &
capture=$!
finish() {
  kill -INT "$capture" 2>/dev/null || true
  wait "$capture" 2>/dev/null || true
}
trap finish EXIT
sleep 3
if ! kill -0 "$capture" 2>/dev/null; then cat capture.log; exit 1; fi
"$ADB" shell am start -W -n "$pkg/.MainActivity" --es scene karaoke-probe
deadline=$((SECONDS + 215))
while ((SECONDS < deadline)); do
  pid="$("$ADB" shell pidof -s "$pkg" | tr -d '\r' || true)"
  if [[ "$pid" =~ ^[0-9]+$ ]]; then
    {
      date +%s.%N
      "$ADB" shell run-as "$pkg" cat "/proc/$pid/status" | grep -E '^Vm(HWM|RSS):' || true
    } >> memory.log
  fi
  "$ADB" logcat -d -v epoch -s 'KaraokeProbe:*' 'Karaoke:*' 'AndroidRuntime:E' 'lmkd:*' > player.log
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
assert "2 worker(s), conserve memory: true" in log, "The constrained runtime profile did not activate"

def timestamp(what):
    line = next((line for line in log.splitlines() if what in line), "")
    assert line, f"{what} was not observed"
    return float(line.split()[0])

start = timestamp("Fixture playing")
first = timestamp("KaraokeTest: piece")
ready = timestamp("Separation result: Ready")
position = int(re.search(r"Separation result: Ready at (\d+) ms", log).group(1)) / 1000
print(f"First piece after {first - start:.2f} s, ready after {ready - start:.2f} s at playback position {position:.2f} s")
assert position < 180, "Separation never played on the first cold start"
memory = Path("memory.log").read_text()
rss = [int(x) for x in re.findall(r"^VmRSS:\s+(\d+)", memory, re.M)]
hwm = [int(x) for x in re.findall(r"^VmHWM:\s+(\d+)", memory, re.M)]
assert rss and hwm, "App memory measurements are absent"
print(f"Kernel app RSS peak {max(hwm)/1024:.1f} MiB, final sampled RSS {rss[-1]/1024:.1f} MiB")

# The 1273 Hz pilot stays audible even when the generated voice is removed.
pilot = array.array("h")
pilot.frombytes(subprocess.check_output([
    "ffmpeg", "-v", "error", "-i", "output.wav", "-af", "bandpass=f=1273:width_type=h:w=100",
    "-ac", "1", "-ar", "8000", "-f", "s16le", "-"
]))
window = 400
power = [math.sqrt(sum(v*v for v in pilot[i:i + window]) / window) / 32768
         for i in range(0, len(pilot) - window, window)]
pilot_level = sorted(power)[int(len(power) * .85)]
assert pilot_level > .0001, "The generated pilot is absent"
first = next(i for i, level in enumerate(power) if level > .4 * pilot_level)
track = power[first + 5:first + 178 * 20]
assert len(track) >= 177 * 20, "Karaoke capture stopped before the end of the fixture"
silent = longest = 0
for level in track:
    silent = 0 if level > .25 * pilot_level else silent + 1
    longest = max(longest, silent)
print(f"Longest pilot interruption while playing: {longest / 20:.2f} s")
assert longest / 20 <= .4, "Playback stalled while karaoke prepared"
assert re.search(r"Offset at \d+: -?\d+$", log, re.M), "The player never aligned the separated audio"

speech = array.array("h")
speech.frombytes(subprocess.check_output([
    "ffmpeg", "-v", "error", "-i", "output.wav",
    "-af", "highpass=f=220,lowpass=f=3600,bandreject=f=1273:width_type=h:w=140",
    "-ac", "1", "-ar", "8000", "-f", "s16le", "-"
]))

def speech_power(start):
    return [sum(v*v for v in speech[i*window:(i + 1)*window]) / window
            for i in range(start, start + 120)]

dry = speech_power(first)
level = max(dry) * .12
comparisons = []
for cycle in range(120, 180 * 20, 120):
    voiced = [i for i in range(120) if dry[i] > level and position + 1.5 < (cycle + i) / 20 < 179.5]
    if len(voiced) >= 6:
        wet = speech_power(first + cycle)
        ratio = sum(wet[i] for i in voiced) / sum(dry[i] for i in voiced)
        comparisons.append(10 * math.log10(ratio))
assert comparisons, "No completed spoken phrase was captured after karaoke became ready"
attenuation = sorted(comparisons)[len(comparisons) // 2]
print(f"Speech-band change after karaoke became ready: {attenuation:.1f} dB")
assert attenuation <= -3, "The voice remained audible in the mono karaoke output"
CHECK
