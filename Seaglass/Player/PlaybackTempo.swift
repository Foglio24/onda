import AVFoundation

/// The songs' tempo, as a DJ app's tempo fader (djay Pro's, say): faster or slower by up to 15 % (or
/// 8, 25 or 50 %), with the key lock on (the voice keeps its pitch: the audio is time-stretched) or
/// off (as on a turntable: faster is higher, slower is lower). It stays until it's set back to 0.
/// Podcasts keep their own speed. AutoMix's mixes play at the same tempo as the songs, so their beats
/// stay matched.
enum PlaybackTempo {
    /// The fader's ranges, either way.
    static let ranges: [Double] = [0.08, 0.15, 0.25, 0.5]

    /// How far the fader goes either way.
    static var limit: Double {
        let stored = UserDefaults.standard.double(forKey: Preferences.tempoRange)
        return ranges.contains(stored) ? stored : 0.15
    }

    static var range: ClosedRange<Double> { -limit...limit }

    /// The tempo set (0: the song's own), within the range.
    static var tempo: Double {
        let value = UserDefaults.standard.double(forKey: Preferences.songTempo)
        return value.isFinite ? min(limit, max(-limit, value)) : 0
    }

    static var keyLock: Bool {
        UserDefaults.standard.object(forKey: Preferences.keyLock) as? Bool ?? true
    }

    /// Seaglass's own engine only: semitones up or down, and how much reverb and echo.
    static let keyLimit = 6

    static var key: Int { max(-keyLimit, min(keyLimit, UserDefaults.standard.integer(forKey: Preferences.songKey))) }
    static var reverb: Float { amount(Preferences.reverb) }
    static var echo: Float { amount(Preferences.echo) }

    private static func amount(_ key: String) -> Float {
        let value = UserDefaults.standard.float(forKey: key)
        return value.isFinite ? max(0, min(1, value)) : 0
    }

    /// The rate songs play at.
    static var rate: Float { Float(1 + tempo) }

    /// How the player changes the tempo: keeping the pitch (spectral, the best for music) or not.
    static var pitchAlgorithm: AVAudioTimePitchAlgorithm {
        keyLock ? .spectral : .varispeed
    }

    /// A tempo to the nearest 0.1 %, kept in the range [limit], with values close to 0 back on 0 (the
    /// fader's detent).
    static func snapped(_ value: Double, limit: Double = PlaybackTempo.limit) -> Double {
        let clamped = min(limit, max(-limit, value))
        let rounded = (clamped * 1000).rounded() / 1000
        return abs(rounded) < 0.003 ? 0 : rounded
    }
}

/// Two ways of hearing a song that have a name of their own: its tempo as on a turntable (slower is lower,
/// faster is higher), and the first in a large hall. On Seaglass's own engine only.
enum TempoPreset: CaseIterable, Identifiable {
    case slowed, nightcore

    var id: Self { self }
    var tempo: Double { self == .slowed ? -0.15 : 0.25 }
    var reverb: Float { self == .slowed ? 0.45 : 0 }
    /// Names, the same in every language.
    var title: String { self == .slowed ? "Slowed + reverb" : "Nightcore" }
    var symbol: String { self == .slowed ? "moon.stars" : "bolt" }
}
