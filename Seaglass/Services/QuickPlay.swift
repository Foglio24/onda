import Foundation

/// What the quick-play widget's Radio starts from (see `WidgetPlayback`).
enum QuickPlay {
    /// How far back in the history it looks.
    static let recentSongs = 25

    /// One of the last songs listened to, or a favourite when there is no history; not the one playing
    /// (its id is `playing`) unless it's the only one. The user's own files and podcast episodes have no radio.
    /// `pick` chooses among as many as it's given: `Int.random(in:)`, but for the checks.
    static func radioSeed(history: [Track], liked: [Track], playing: String?, pick: (Int) -> Int) -> Track? {
        func seeds(_ tracks: [Track]) -> [Track] { tracks.filter { !$0.isLocal && !$0.isPodcastEpisode } }
        let recent = Array(seeds(history).prefix(recentSongs))
        let candidates = recent.isEmpty ? seeds(liked) : recent
        let others = candidates.filter { $0.id != playing }
        let songs = others.isEmpty ? candidates : others
        return songs.isEmpty ? nil : songs[pick(songs.count)]
    }
}
