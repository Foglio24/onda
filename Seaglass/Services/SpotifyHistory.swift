import Foundation

/// One play read from Spotify's own data download.
struct SpotifyPlay: Equatable {
    let title: String
    let artist: String
    /// When it ended, as Spotify writes it.
    let end: Date
    let milliseconds: Int
    /// Spotify says it was skipped (the full history only).
    var skipped = false
}

/// Spotify's history as kept on the device: songs once each ([title, artist]); plays point at them:
/// [end in seconds, song, milliseconds, skipped 0/1]. A few megabytes for years of listening.
struct SpotifyHistoryStore: Codable, Equatable, Sendable {
    var songs: [[String]] = []
    var plays: [[Int]] = []
}

/// Spotify's listening history, from the files of its data download (Spotify › Account › Privacy:
/// "Account data", or the "Extended streaming history"): what the user listened to there, for the
/// monthly recap and the recommendations. The files are the user's own and are read as untrusted
/// data: loosely, and only the fields used. Podcasts, audiobooks and videos are left out.
///
/// Kept on this device in a compact file of its own, beside the listening log (which keeps only
/// Seaglass's last 3000 plays), and never synced. Deleting it leaves Seaglass's own plays alone.
@MainActor
final class SpotifyHistory {
    static let shared = SpotifyHistory()

    /// The plays as the recap and the recommendations read them, oldest first.
    private(set) var events: [ListenEvent] = []
    /// Bumped on every change, so the recommendations know when to look again.
    private(set) var revision = 0

    /// Beyond this many plays the oldest ones go: a full history of many years stays well under it.
    static let limit = 200_000

    typealias Store = SpotifyHistoryStore
    private var store = Store()

    private static var file: URL { Storage.support.appending(path: "spotify-history.json") }

    private init() {
        if let data = try? Data(contentsOf: Self.file), let saved = try? JSONDecoder().decode(Store.self, from: data) {
            store = saved
            events = Self.events(of: saved)
        }
    }

    var isEmpty: Bool { store.plays.isEmpty }
    var playCount: Int { store.plays.count }

    /// Whether some imported plays fall in a month (the recap says so).
    func hasPlays(in interval: DateInterval) -> Bool {
        events.contains { interval.contains($0.date) }
    }

    /// Adds the plays of some files; a play already there (the same song ending in the same minute,
    /// from the same file or another one) is kept once. Returns how many were new.
    @discardableResult
    func add(_ plays: [SpotifyPlay]) -> Int {
        let (merged, added) = Self.merge(plays, into: store, limit: Self.limit)
        guard added > 0 else { return 0 }
        store = merged
        events = Self.events(of: store)
        changed()
        return added
    }

    func removeAll() {
        store = Store()
        events = []
        changed()
    }

    private func changed() {
        revision += 1
        if store.plays.isEmpty {
            try? FileManager.default.removeItem(at: Self.file)
        } else if let data = try? JSONEncoder().encode(store) {
            try? data.write(to: Self.file, options: .atomic)
        }
    }

    // MARK: Reading the files (pure, for the checks)

    /// The plays in one file of Spotify's data download: the music history of "Account data"
    /// (`StreamingHistory_music_0.json`, `StreamingHistory0.json`: endTime, artistName, trackName,
    /// msPlayed) or the extended one (`Streaming_History_Audio_2023.json`, `endsong_0.json`: ts,
    /// master_metadata_track_name, master_metadata_album_artist_name, ms_played). Anything else in
    /// it (a podcast's episode, a row without a song) is skipped; a file that isn't a list of plays
    /// gives none.
    nonisolated static func plays(in data: Data) -> [SpotifyPlay] {
        guard let rows = (try? JSONSerialization.jsonObject(with: data)) as? [Any] else { return [] }
        let minutes = DateFormatter()
        minutes.locale = Locale(identifier: "en_US_POSIX")
        minutes.timeZone = TimeZone(identifier: "UTC")
        minutes.dateFormat = "yyyy-MM-dd HH:mm"
        let iso = ISO8601DateFormatter()
        func text(_ value: Any?) -> String? {
            guard let string = (value as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !string.isEmpty else { return nil }
            return String(string.prefix(300))
        }
        return rows.compactMap { row in
            guard let row = row as? [String: Any],
                  let title = text(row["trackName"]) ?? text(row["master_metadata_track_name"]),
                  let artist = text(row["artistName"]) ?? text(row["master_metadata_album_artist_name"]),
                  let milliseconds = ((row["msPlayed"] ?? row["ms_played"]) as? NSNumber)?.intValue, milliseconds > 0,
                  milliseconds < 24 * 3600 * 1000 else { return nil }
            let end: Date?
            if let stamp = row["ts"] as? String {
                end = iso.date(from: stamp)
            } else if let stamp = row["endTime"] as? String {
                end = minutes.date(from: stamp)
            } else {
                end = nil
            }
            guard let end else { return nil }
            return SpotifyPlay(title: title, artist: artist, end: end, milliseconds: milliseconds,
                               skipped: (row["skipped"] as? Bool) ?? false)
        }
    }

    /// `plays` added to `store`, each song once, without the plays it already has (the same song ending
    /// in the same minute: the two kinds of file give the time to the minute and to the second).
    /// Kept in time order, the oldest beyond `limit` dropped. Returns the store and how many were new.
    nonisolated static func merge(_ plays: [SpotifyPlay], into store: Store, limit: Int) -> (Store, Int) {
        var result = store
        var songIndex: [String: Int] = [:]
        for (index, song) in result.songs.enumerated() where song.count == 2 { songIndex[song[0] + "\u{1F}" + song[1]] = index }
        var seen = Set(result.plays.compactMap { play -> String? in
            guard play.count >= 2 else { return nil }
            return "\(play[0] / 60)|\(play[1])"
        })
        var added = 0
        for play in plays {
            let songKey = play.title + "\u{1F}" + play.artist
            let song: Int
            if let known = songIndex[songKey] {
                song = known
            } else {
                song = result.songs.count
                result.songs.append([play.title, play.artist])
                songIndex[songKey] = song
            }
            let end = Int(play.end.timeIntervalSince1970)
            guard seen.insert("\(end / 60)|\(song)").inserted else { continue }
            result.plays.append([end, song, play.milliseconds, play.skipped ? 1 : 0])
            added += 1
        }
        guard added > 0 else { return (store, 0) }
        result.plays.sort { ($0.first ?? 0) < ($1.first ?? 0) }
        if result.plays.count > limit { result.plays.removeFirst(result.plays.count - limit) }
        return (result, added)
    }

    /// The stored plays as listening log events: started when they ended less what was played, the
    /// song's ID a name of its own ("spotify-history:" and its number) that no YouTube song has.
    /// A play Spotify says was skipped counts as one when it lasted less than 30 seconds, as Seaglass's.
    nonisolated static func events(of store: Store) -> [ListenEvent] {
        store.plays.compactMap { play in
            guard play.count >= 3, store.songs.indices.contains(play[1]), store.songs[play[1]].count == 2 else { return nil }
            let song = store.songs[play[1]]
            let seconds = TimeInterval(play[2]) / 1000
            let skipped = play.count >= 4 && play[3] == 1 && seconds < 30
            return ListenEvent(videoId: "spotify-history:\(play[1])", artist: song[1],
                               date: Date(timeIntervalSince1970: TimeInterval(play[0]) - seconds),
                               listened: seconds, length: nil, skipped: skipped, title: song[0])
        }
    }
}
