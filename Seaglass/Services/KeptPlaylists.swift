import Foundation

/// The playlists whose new songs download by themselves, and the songs of each that have had their chance: downloaded, or
/// stopped or deleted by the user, who doesn't get them back. Only songs' IDs: `NewSongDownloads` does the rest.
/// Android and Windows have the same rules in KeptPlaylists.kt.
struct KeptPlaylists: Codable, Equatable {
    /// By playlist (`liked` for Preferiti).
    private(set) var known: [String: Set<String>] = [:]
    /// The playlists already whole on the device when this came out have been looked for.
    private(set) var isStarted = false

    static let liked = "liked"

    func keeps(_ playlist: String) -> Bool { known[playlist] != nil }

    /// The first time: the playlists that are whole on the device go on being so.
    mutating func start(_ playlists: [String: [String]], isDownloaded: (String) -> Bool) {
        guard !isStarted else { return }
        isStarted = true
        for (playlist, songs) in playlists where songs.count > 1 && songs.allSatisfy(isDownloaded) { known[playlist] = Set(songs) }
    }

    /// The menu's switch: from now on, the songs that come.
    mutating func keep(_ playlist: String, _ on: Bool, songs: [String]) {
        known[playlist] = on ? Set(songs) : nil
    }

    /// The user downloads these songs: when they are a whole playlist, it's kept from now on.
    mutating func asked(_ songs: [String], of playlists: [String: [String]]) {
        guard songs.count > 1 else { return }
        for (playlist, all) in playlists where !keeps(playlist) && Set(all) == Set(songs) { known[playlist] = [] }
    }

    /// The user stops or deletes these downloads (nil: all of them). A whole playlist isn't kept any more.
    mutating func left(_ songs: [String]?, of playlists: [String: [String]]) {
        guard let songs = songs.map(Set.init) else { known = [:]; return }
        for (playlist, seen) in known {
            let all = Set(playlists[playlist] ?? [])
            known[playlist] = !all.isEmpty && all.isSubset(of: songs) ? nil : seen.union(all.intersection(songs))
        }
    }

    /// The songs to download now, in their playlists' order.
    mutating func due(_ playlists: [String: [String]], isDownloaded: (String) -> Bool) -> [String] {
        var wanted: [String] = []
        var isWanted = Set<String>()
        for playlist in known.keys.sorted() {
            // (One that was deleted is forgotten. A song taken away and added again is new.)
            guard let songs = playlists[playlist] else { known[playlist] = nil; continue }
            var seen = known[playlist, default: []].intersection(songs)
            for song in songs where !seen.contains(song) {
                if isDownloaded(song) { seen.insert(song) } else if isWanted.insert(song).inserted { wanted.append(song) }
            }
            known[playlist] = seen
        }
        return wanted
    }
}
