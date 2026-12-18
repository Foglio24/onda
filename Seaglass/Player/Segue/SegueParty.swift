import Foundation

/// The moments of Modalità serata (see `PartyMode`): how far AutoMix pushes its transitions, as a DJ
/// builds an evening. Only a request that carries a moment (`SegueRequest.party`) is planned with the
/// choices below; a request without one (AutoMix as it is, Modalità serata off) never reads them, so
/// AutoMix decides exactly as it always has.
///
/// Every moment still plans `SeguePlan`s with the same candidates, guards and thresholds, played by
/// the same renderer: only which lengths, shapes and levels are tried first changes, never how a
/// plan sounds once chosen.
enum PartyPhase: String, CaseIterable, Identifiable, Codable, Sendable {
    /// Aperitivo: long, soft mixes (16 to 32 bars where the beat holds), the bass passed gently.
    case warmUp
    /// Pista: beat-matched mixes of 8 to 16 bars, with the bass, a filter or an echo, chosen by how
    /// the energy moves from one song into the other.
    case floor
    /// Picco: short, decisive mixes (4 to 8 bars): filters opening, echoes out, crossings on the
    /// downbeat, and a cut on the downbeat before a filtered fade when two songs can't be locked.
    case peak

    var id: Self { self }

    var title: String {
        switch self {
        case .warmUp: return String(localized: "Aperitivo")
        case .floor: return String(localized: "Pista")
        case .peak: return String(localized: "Picco")
        }
    }

    /// The levels tried, in order. At the peak a cut on the downbeat comes before a filtered fade: a
    /// pair too far apart in tempo to lock drops in on the beat rather than fading.
    var levels: [SegueLevel] {
        switch self {
        case .warmUp, .floor: return SegueLevel.allCases.filter { $0 != .normal }
        case .peak: return [.lockedLong, .lockedShort, .lockedBeat, .hard, .filtered, .simpleFade]
        }
    }

    /// How long the mixes may be: up to 32 bars, 16 or 8 (see `SegueLength`).
    var length: SegueLength {
        switch self {
        case .warmUp: return .long
        case .floor: return .normal
        case .peak: return .short
        }
    }

    /// The next song's largest speed change to lock the beats (it moves its pitch with it, as a
    /// turntable does): 6, 8 or 10 %.
    var maxRateChange: Double {
        switch self {
        case .warmUp: return 0.06
        case .floor: return 0.08
        case .peak: return 0.10
        }
    }

    /// The beat-matched shapes to choose from for a window of `bars` bars (the pair itself picks one
    /// of them, as AutoMix does, so a pair always sounds the same and a playlist varies). `rings`: the
    /// playing song has the time after the window for an echo's repeats.
    func lockedShapes(bars: Int, rings: Bool) -> [SegueShape] {
        switch self {
        case .warmUp:
            return bars >= 8 ? [.bassSwap, .threeBand] : [.bassSwap]
        case .floor:
            var shapes: [SegueShape] = bars >= 8 ? [.bassSwap, .threeBand, .filterOpen, .riseOut] : [.bassSwap, .filterOpen]
            if rings, bars >= 4 { shapes.append(.echoTail) }
            return shapes
        case .peak:
            var shapes: [SegueShape] = [.filterOpen, .cutOnBeat, .bassSwap]
            if bars >= 8 { shapes.append(.riseOut) }
            if rings, bars >= 4 { shapes.append(.echoTail) }
            return shapes
        }
    }

    /// The beat-matched shapes wanted when the energy moves by `rise` dB from the playing song into
    /// the next one, the first available one taken: rising, the next song opens up or drops in on
    /// the beat; falling, the playing one is carried away. Nil: the pair's own choice.
    func energyShapes(rise: Double) -> [SegueShape] {
        switch self {
        case .warmUp:
            return []
        case .floor:
            return rise > 2 ? [.filterOpen, .cutOnBeat] : (rise < -2 ? [.echoTail, .riseOut, .threeBand] : [])
        case .peak:
            return rise > 1 ? [.cutOnBeat, .filterOpen] : (rise < -1 ? [.echoTail, .riseOut] : [])
        }
    }

    /// The filtered fades to choose from (when the beats can't be matched), before the voices' own
    /// choice (`quickOut`, `lateOut`) which always wins. AutoMix's echo out (`echoOut`) isn't one of
    /// them: it throws the song into the echo late in the fade, and over a fade of a few seconds the
    /// repeats still ring when the next song is back on its own samples, so `SegueRender`'s end isn't
    /// exact and the player refuses the mix (it makes the earlier way's instead). The beat-matched echo
    /// (`echoTail`) throws it halfway through a longer window, and it has rung out by then.
    var filteredShapes: [SegueShape] {
        switch self {
        case .warmUp: return [.evenFade, .sweepOut]
        case .floor, .peak: return [.sweepOut, .evenFade]
        }
    }

    /// The request as this moment plans it. The equaliser is on (the bass, the filters and the echo
    /// are what the moments are made of), every family is allowed (the moment orders them), the keys
    /// count, and plain fades start on a downbeat; the voices' settings stay the listener's.
    func apply(to request: inout SegueRequest) {
        request.party = self
        request.length = length
        request.tuning.maxRateChange = maxRateChange
        request.eq = true
        request.harmonic = true
        request.families = nil
        request.bassHandover = true
        request.echoes = true
        request.fadeOnBeat = true
        request.byEnergy = self != .warmUp
    }
}
