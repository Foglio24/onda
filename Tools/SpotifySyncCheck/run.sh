#!/usr/bin/env bash
# Imports Spotify playlists by link and keeps them in sync with the app's own code (PlaylistImporter, SpotifySync,
# ImportResume), against a made-up Spotify and YouTube Music: what is added, what is removed, and what never is.
set -euo pipefail
cd "$(dirname "$0")/../.."
folder="$(mktemp -d "${TMPDIR:-/tmp}/onda-spotify-sync-check.XXXXXX")"
trap 'rm -rf "$folder"' EXIT
# The same code with shorter waits: seconds instead of minutes.
faster() { # <file> <constant> <value>
  grep -q "static let $2: TimeInterval = " "$1" || { echo "No $2 in $1"; exit 1; }
  sed -i.bak -E "s|(static let $2: TimeInterval = ).*|\\1$3|" "$1"
}
cp Seaglass/Services/ImportSearch.swift Seaglass/Services/ImportResume.swift "$folder/"
faster "$folder/ImportSearch.swift" interval 0.01
faster "$folder/ImportSearch.swift" slowInterval 0.01
faster "$folder/ImportSearch.swift" rest 2
faster "$folder/ImportResume.swift" pause 1
swiftc -Onone -swift-version 5 -target "$(uname -m)-apple-macosx14.0" \
  Seaglass/Models/Track.swift Seaglass/Models/Playlist.swift Seaglass/Models/PlaylistImportReport.swift Seaglass/Models/SpotifyLink.swift Seaglass/Services/SpotifyLinkSync.swift \
  Seaglass/Services/JSON.swift Seaglass/Services/InnerTube.swift Seaglass/Services/PlaylistImportFile.swift Seaglass/Services/PlaylistExport.swift Seaglass/Services/SongLink.swift "$folder/ImportSearch.swift" \
  Seaglass/Services/SpotifyWeb.swift Seaglass/Services/SpotifySync.swift "$folder/ImportResume.swift" Seaglass/Services/PlaylistImporter.swift \
  Tools/SpotifySyncCheck/App.swift Tools/SpotifySyncCheck/main.swift -o "$folder/check"
"$folder/check"
