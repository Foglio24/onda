import Foundation

/// "Pausa quando il volume è a zero": pauses the music when the volume goes to zero and plays it again
/// when it's raised, but only music this paused (not what the user paused), and only for a while: the
/// volume raised an hour later is for something else.
struct VolumePause {
    enum Action { case none, pause, resume }

    static let resumesWithin: TimeInterval = 10 * 60
    /// When the volume paused the music; nil when it isn't paused by it.
    private var pausedAt: TimeInterval?

    /// The volume is now `volume` (0...1; `now`: any clock, in seconds).
    mutating func changed(to volume: Double, playing: Bool, now: TimeInterval) -> Action {
        guard volume <= 0 else {
            guard let since = pausedAt else { return .none }
            pausedAt = nil
            return !playing && now - since <= Self.resumesWithin ? .resume : .none
        }
        guard playing else { return .none }
        pausedAt = now
        return .pause
    }

    /// Music that starts again by other means is the user's from there on.
    mutating func startedPlaying() { pausedAt = nil }
}

/// "Salva i brani che ascolti": which plays are real listens.
enum HeardSongs {
    /// Half of a song `length` long or 4 minutes of it, as Last.fm counts them; songs of 30 seconds or
    /// less, or of unknown length, never are.
    static func heard(_ listened: TimeInterval, of length: TimeInterval?) -> Bool {
        guard let length, length > 30 else { return false }
        return listened >= min(length / 2, 240)
    }
}

/// "Nuove uscite": whose pages are looked at and what is new on them.
enum ReleaseNews {
    struct Release: Hashable {
        /// The album's page ("MPREb…").
        let id: String
        let title: String
        let artistID: String
        let artist: String
    }

    /// The artists of `history` and `liked` with the most songs there (their page and name).
    static func artists(history: [Track], liked: [Track], limit: Int) -> [(id: String, name: String)] {
        var counts: [String: Int] = [:]
        var order: [(id: String, name: String)] = []
        for track in history + liked {
            guard let id = track.artistID, !id.isEmpty else { continue }
            if counts[id] == nil { order.append((id, track.primaryArtist)) }
            counts[id, default: 0] += 1
        }
        let sorted = order.enumerated().sorted { a, b in
            let (first, second) = (counts[a.element.id] ?? 0, counts[b.element.id] ?? 0)
            // Among equals, the one listened to last.
            return first == second ? a.offset < b.offset : first > second
        }
        return sorted.prefix(limit).map(\.element)
    }

    /// What is new in `found` (releases by artist) against `known` (their IDs so far), and what is known
    /// from now on. An artist looked at for the first time has nothing new: their whole page would be.
    static func compare(known: [String: [String]], found: [String: [Release]]) -> (news: [Release], known: [String: [String]]) {
        var news: [Release] = []
        var after = known
        var told = Set<String>()
        for (artist, releases) in found.sorted(by: { $0.key < $1.key }) where !releases.isEmpty {
            let before = known[artist]
            let fresh = releases.map(\.id).filter { before?.contains($0) != true }
            // The same record on two artists' pages is one piece of news.
            if before != nil { news += releases.filter { fresh.contains($0.id) && told.insert($0.id).inserted } }
            after[artist] = (before ?? []) + fresh
        }
        return (news, after)
    }
}
