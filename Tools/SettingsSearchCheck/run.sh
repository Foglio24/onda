#!/usr/bin/env bash
# "Cerca nelle impostazioni": which titles answer what is typed (Seaglass/Services/SettingsSearch.swift).
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-settings-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc Seaglass/Services/SettingsSearch.swift Tools/SettingsSearchCheck/main.swift -o "$binary"
"$binary"
