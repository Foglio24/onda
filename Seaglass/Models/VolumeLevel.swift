import Foundation

/// "Livello del volume" (Impostazioni › Audio), as Spotify's volume level: how loud "Volume uniforme"
/// plays the songs. It brings the ones louder than the level down to it (YouTube's own -14 LUFS when
/// normal) and leaves the quieter ones as they are, since raising them could clip.
enum VolumeLevel: String, CaseIterable, Identifiable, Sendable {
    case loud, normal, quiet

    var id: Self { self }

    var title: String {
        switch self {
        case .loud: return String(localized: "Volume forte")
        case .normal: return String(localized: "Volume normale")
        case .quiet: return String(localized: "Volume basso")
        }
    }

    /// The level in decibels above YouTube's reference (-14 LUFS): -11, -14 or -19 LUFS, as Spotify's.
    var offset: Double {
        switch self {
        case .loud: return 3
        case .normal: return 0
        case .quiet: return -5
        }
    }

    /// The volume for a song `decibels` louder than YouTube's reference (at most 20 dB counted). A song
    /// YouTube didn't measure counts as being at the reference: "Volume basso" lowers it too.
    func gain(forDecibels decibels: Double?) -> Float {
        let over = min(decibels ?? 0, 20) - offset
        guard over > 0.1 else { return 1 }
        return Float(pow(10, -over / 20))
    }

    /// How many decibels that is, for the song's details (0: left as it is).
    func lowering(forDecibels decibels: Double?) -> Double {
        max(0, min(decibels ?? 0, 20) - offset)
    }
}
