import Foundation

/// What follows the song playing on Seaglass's own engine, looked at a few times a second. Kept apart from
/// the player so it can be checked by itself: a wrong turn here is a mix missed or a song cut short.
enum EngineFollow: Equatable, Sendable {
    /// It ends alone.
    case nothing
    /// Not known yet: AutoMix is still at work, and there is time.
    case waiting
    /// AutoMix's mix.
    case mix
    /// The mix's moment went by (a seek beyond it): something else follows.
    case missedMix
    /// The next song's own file, from its start: over `fade` seconds from the playing song's time `at`;
    /// nil: right after its last sample.
    case song(at: Double?, fade: Double)

    /// How the playing song is at the moment.
    struct Moment {
        /// Its own time, and where its music ends.
        var time: Double
        var end: Double
        /// Whether that is its file's very last sample (YouTube's files may go on in silence).
        var endsWithFile = true
        /// How fast it plays: what follows is put in place in the listener's time, not the song's.
        var speed = 1.0
        /// Something may follow in the same sound: there is a next song, not another round of this one.
        var follows = true
        /// Its time where AutoMix's mix takes over, once there is one.
        var mixAt: Double?
        /// AutoMix is still at work on it.
        var isPlanning = false
        /// Seconds of plain crossfade: the setting's, or AutoMix's while it has no mix. 0: one after the other.
        var crossfade = 0.0
    }

    /// The least time what follows needs to be put in place, with room to spare.
    static let lead = 1.0
    /// How long before the end a mix still on its way is no longer waited for.
    private static let patience = 10.0

    /// `set`: what was put in place for this song, which stays unless something better came.
    static func decide(_ now: Moment, set: EngineFollow) -> EngineFollow {
        guard now.follows else { return .nothing }
        let lead = lead * max(1, now.speed), patience = patience * max(1, now.speed)
        if let at = now.mixAt {
            // In place, it is only late when its moment has clearly gone by without it.
            return now.time > (set == .mix ? at + lead : at - lead) ? .missedMix : .mix
        }
        // Short songs aren't faded into each other: there would be little left of them.
        let wanted = now.end > now.crossfade * 3 ? max(0, now.crossfade) : 0
        let possible = min(wanted, now.end - now.time - lead - 0.5)
        if now.isPlanning, now.end - now.time > wanted + patience { return .waiting }
        // What is in place stays, while it is what is wanted and can still happen.
        if case .song(let at, let fade) = set {
            if at == nil, wanted == 0, now.endsWithFile { return set }
            // (A shorter one stays only while there is no more time for a longer one: the seconds chosen can grow.)
            if let at, now.time < at + lead, abs(at + fade - now.end) < 0.01, fade <= max(wanted, unheard) + 0.001,
               fade >= possible - 0.001, (fade > unheard) == (wanted > 0) { return set }
        }
        // Little left (a seek near the end): a shorter crossfade, or none.
        let fade = possible
        if fade >= 1 { return .song(at: now.end - fade, fade: fade) }
        if now.endsWithFile { return .song(at: nil, fade: 0) }
        return .song(at: now.end - unheard, fade: unheard)
    }

    /// From a song's music to the next one's, over what is silence in its file.
    private static let unheard = 0.1
}
