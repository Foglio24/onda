#!/usr/bin/env bash
# The monthly recap (Seaglass/Services/MonthlyRecap.swift): what counts as a listen, plays joined when a
# song was taken up again, the month's and the year's figures, the period the data cover, months with few
# listens; and the archive that keeps the plays the log makes room for (ListeningArchive.swift).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-monthly-recap-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/Track.swift Seaglass/Services/Recommender.swift Seaglass/Services/MonthlyRecap.swift Seaglass/Services/ListeningStats.swift Seaglass/Services/ListeningArchive.swift \
  Tools/MonthlyRecapCheck/main.swift -o "$binary"
"$binary"
