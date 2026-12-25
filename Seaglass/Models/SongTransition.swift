import Foundation

/// What happens between songs (Impostazioni → Riproduzione → Transizioni tra brani).
enum SongTransition: String, CaseIterable, Identifiable {
    /// Like Apple Music's AutoMix: matched beats or a crossfade suited to the two songs.
    case autoMix
    /// The same overlap every time, of `Preferences.crossfadeSeconds`.
    case crossfade
    case off

    var id: Self { self }

    var title: String {
        switch self {
        case .autoMix: return String(localized: "AutoMix")
        case .crossfade: return String(localized: "Dissolvenza incrociata")
        case .off: return String(localized: "Nessuna")
        }
    }
}

/// Which transitions play, from what is chosen, and how long a crossfade lasts. Kept apart from the
/// player and the settings, which both read it, so that they can't say two different things
/// (`Tools/TransitionCheck`).
enum TransitionRules {
    /// The transitions that play: Modalità serata is AutoMix pushed further, so on it makes them
    /// AutoMix's; where AutoMix needs Premium and there is none, a crossfade.
    static func playing(chosen: SongTransition, partyOn: Bool, autoMixUnlocked: Bool) -> SongTransition {
        if partyOn, autoMixUnlocked { return .autoMix }
        return chosen == .autoMix && !autoMixUnlocked ? .crossfade : chosen
    }

    /// Whether Modalità serata stays on after `value` is chosen in the settings: only with AutoMix, which it
    /// is made of. Left on, it went on mixing whatever was chosen.
    static func partyStaysOn(choosing value: SongTransition) -> Bool { value == .autoMix }

    /// What is chosen after the queue's AutoMix switch is turned on or off. Off with Modalità serata on over
    /// another choice, that choice plays again.
    static func chosen(afterAutoMix on: Bool, from chosen: SongTransition) -> SongTransition {
        if on { return .autoMix }
        return chosen == .autoMix ? .off : chosen
    }

    /// Seconds of plain crossfade at the end of a song: the ones chosen with "Dissolvenza incrociata"; a
    /// short one with AutoMix (or a playlist's Mix) while no mix is ready.
    static func crossfade(playing: SongTransition, seconds: Double, playlistMix: Bool) -> Double {
        switch playing {
        case .crossfade: return max(1, seconds)
        case .autoMix: return 5
        case .off: return playlistMix ? 5 : 0
        }
    }
}
