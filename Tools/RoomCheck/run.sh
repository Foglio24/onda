#!/usr/bin/env bash
# "Ascolta insieme" (Seaglass/Services/Rooms): the clock, how a player is put in its place, the messages, and
# whole rooms of simulated players over a simulated service. The same cases as Android's and Windows' RoomCheck.
# With SEAGLASS_ROOMS=http://… (a local copy of the account service: node test/serve.mjs in server/account) it
# also goes through the real connection.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-room-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O Seaglass/Models/Track.swift Seaglass/Services/Rooms/*.swift Tools/RoomCheck/*.swift -o "$binary"
"$binary"
