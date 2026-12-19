#!/usr/bin/env bash
# Modalità serata (Seaglass/Player/PartyMode.swift, Seaglass/Player/Segue/SegueParty.swift): each
# moment's transitions as the policy plans them (lengths, shapes, the cut at the peak), played ahead
# by the same renderer as any AutoMix mix and measured for steps, clicks and jumps in loudness; the
# queue's DJ order; the evening's arc and its settings.
set -euo pipefail
cd "$(dirname "$0")/../.."
binary="$(mktemp "${TMPDIR:-/tmp}/seaglass-party-mode-check.XXXXXX")"
trap 'rm -f "$binary"' EXIT
swiftc -O -target "$(uname -m)-apple-macosx14.0" Seaglass/Player/AutoMixAnalysis.swift Seaglass/Player/AutoMixPlanner.swift \
  Seaglass/Player/AutoMixFilters.swift Seaglass/Player/AutoMixSelection.swift Seaglass/Player/MixDesign.swift \
  Seaglass/Player/Segue/SeguePlan.swift Seaglass/Player/Segue/SeguePolicy.swift Seaglass/Player/Segue/SegueParty.swift Seaglass/Player/Segue/SegueCompiler.swift \
  Seaglass/Player/Segue/SegueStage.swift Seaglass/Player/Segue/SegueRender.swift Seaglass/Player/MixOrder.swift \
  Seaglass/Player/PartyMode.swift Tools/PartyModeCheck/main.swift -o "$binary"
"$binary"
