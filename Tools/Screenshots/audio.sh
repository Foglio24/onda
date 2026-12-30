# The simulator and Catalyst screenshots use the same generated audio as CutScene.
start_screenshot_audio() {
  screenshot_audio_dir="$(mktemp -d "${TMPDIR:-/tmp}/seaglass-screenshot-audio.XXXXXX")" || return 1
  screenshot_audio_pid=""
  trap 'if [ -n "$screenshot_audio_pid" ]; then kill "$screenshot_audio_pid" 2>/dev/null || true; fi; rm -rf "$screenshot_audio_dir"' EXIT
  swiftc -O -parse-as-library -target "$(uname -m)-apple-macosx15.0" \
    Tools/OpusStreamCheck/WebMWriter.swift Tools/OpusStreamCheck/TestSong.swift Tools/CutScene/make.swift \
    -o "$screenshot_audio_dir/make" || return 1
  "$screenshot_audio_dir/make" "$screenshot_audio_dir/song.webm" "$screenshot_audio_dir/song.m4a" || return 1
  python3 Tools/CutScene/server.py "$screenshot_audio_dir/song.webm" "$screenshot_audio_dir/song.m4a" \
    >"$screenshot_audio_dir/port" 2>"$out/sample-audio.log" &
  screenshot_audio_pid=$!
  for _ in $(seq 1 50); do
    [ -s "$screenshot_audio_dir/port" ] && break
    kill -0 "$screenshot_audio_pid" 2>/dev/null || return 1
    sleep 0.1
  done
  screenshot_audio_port="$(cat "$screenshot_audio_dir/port")"
  [[ "$screenshot_audio_port" =~ ^[0-9]+$ ]]
}
