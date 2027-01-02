#!/usr/bin/env bash
# Checks whether an app holds the code that saves YouTube's songs on the device. The complete edition
# includes it. The edition for Apple review compiles without it (Seaglass/Services/DownloadManager.swift).
#   bash Tools/check_downloads.sh Seaglass.app yes|no
# It looks for the name of the file a download is written to first, which only that code has. The check
# of GitHub's version is what says that the one of TestFlight's looks for the right thing.
set -euo pipefail
binary="$1/Seaglass"
test -f "$binary" || { echo "::error::No app at $1"; exit 1; }
found=no
if LC_ALL=C grep -aqF "seaglass-download.webm" "$binary"; then found=yes; fi
if [ "$found" != "$2" ]; then
  echo "::error::The app's code that downloads songs: found \"$found\", expected \"$2\""
  exit 1
fi
echo "The app's code that downloads songs: $found, as expected."
