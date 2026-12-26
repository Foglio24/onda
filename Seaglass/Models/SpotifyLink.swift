import Foundation

/// A Seaglass playlist kept in step with a playlist of the user's Spotify account (see `SpotifySync`).
/// Kept on this device only, never synced: the device that reads Spotify is the one that changes the
/// playlist, and the account sync carries the change to the others.
///
/// The sync goes one way, from Spotify to Seaglass, and is a three-way merge: what Spotify had at the
/// last sync (`rows`), what it has now, and the Seaglass playlist as it is. Songs added on Spotify since
/// are looked up on YouTube Music and added; songs removed on Spotify since are taken out, but only the
/// ones the sync itself put there. What was done in Seaglass stays: a song added there is never removed,
/// one removed there is not added again, an order changed there is kept.
struct SpotifyLink: Codable, Equatable {
    /// The liked songs ("Brani che ti piacciono"), linked to Seaglass's Preferiti (`SpotifySync.likedID`).
    static let likedURI = "spotify:collection:tracks"

    /// The Spotify playlist ("spotify:playlist:…") and its name when it was linked.
    var uri: String
    var name: String
    /// Spotify's songs at the last sync, in its order, each with the YouTube Music song it became
    /// (nil: none was found). Rows Spotify can't play (removed songs, episodes, local files) aren't kept.
    var rows: [Row]
    var lastSync: Date?
    /// Why the last attempt didn't sync (shown on the playlist); nil after a sync.
    var lastError: String?
    /// Imported with its address: a public playlist, read from its pages, without the account (nil: from the account).
    var byLink: Bool?
    /// The last sync left songs without an answer from YouTube Music: `ImportResume` syncs it again.
    var waits: Bool?

    /// The playlist's ID in its Spotify address; nil for the liked songs, which have no page of their own.
    static func playlistID(of uri: String) -> String? {
        let parts = uri.split(separator: ":")
        return parts.count == 3 && parts[0] == "spotify" && parts[1] == "playlist" ? String(parts[2]) : nil
    }

    /// Whether a playlist imported before is this Spotify playlist (`keys`: its songs now): at least half of the
    /// shorter of the two, as an import may have read the first 100 only and Spotify may have changed since. The
    /// name alone isn't enough: linked to another playlist, its songs would be taken for removed on Spotify.
    static func isSame(_ report: PlaylistImportReport, as keys: [String]) -> Bool {
        let before = Set(rows(from: report).map(\.key)), now = Set(keys)
        let common = before.intersection(now).count
        return common > 0 && common * 2 >= min(before.count, now.count)
    }

    /// The rows an import by link leaves, without the songs Spotify listed but can't play (`out`: their keys). Another
    /// reading may not have them: counted here, they would look like songs removed on Spotify.
    static func rows(from report: PlaylistImportReport, leaving out: Set<String>) -> [Row] {
        rows(from: report).filter { !out.contains($0.key) }
    }

    struct Row: Codable, Equatable {
        /// The song's title and artists, folded (see `SpotifyLink.key`): what is compared between syncs.
        var key: String
        var videoId: String?
    }

    /// A song's identity between two readings of the same playlist: its title and artists, without
    /// case, accents or extra spaces. Spotify's own song IDs aren't used: the playlists imported before
    /// the sync existed kept only titles and artists, and the two must compare.
    /// The artists are joined as a `Track` joins them, so a song read from Spotify and one kept by an
    /// earlier import (which keeps only the joined names) have the same key.
    static func key(title: String, artists: [String]) -> String {
        func fold(_ text: String) -> String {
            text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "en_US_POSIX"))
                .split(whereSeparator: \.isWhitespace).joined(separator: " ")
        }
        let names = artists.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        return fold(title) + "|" + fold(names.joined(separator: ", "))
    }

    /// A song as an import kept it. Without artists a `Track` shows a placeholder name, which isn't one.
    static func key(of track: Track) -> String {
        key(title: track.title, artists: track.primaryArtist.isEmpty ? [] : [track.artist])
    }

    /// The rows an import leaves: one per source row it found playable, with the song it matched.
    /// The report keeps one entry per source row, in order (see `PlaylistImportReport.assemble`).
    static func rows(from report: PlaylistImportReport) -> [Row] {
        report.entries.compactMap { entry in
            guard entry.issue != .unavailable, entry.issue != .unsupported else { return nil }
            return Row(key: key(of: entry.original), videoId: entry.matchedVideoID)
        }
    }

    /// The rows of a playlist that was imported on another device and came here with the Seaglass account,
    /// without its import's summary: one per song of Spotify's that is in it. A song brought in by an import
    /// or a sync keeps which one it was on Spotify (`Track.sourceIDs`), and the account keeps that too, so
    /// it is recognized whatever YouTube Music calls it. The others have no row: the sync takes them for
    /// added and looks them up.
    static func rows(recognizing songs: [SpotifySong], in tracks: [Track]) -> [Row] {
        var videoIds: [String: String] = [:]
        for track in tracks {
            guard let videoId = track.videoId else { continue }
            for id in track.sourceIDs ?? [] where videoIds[id] == nil { videoIds[id] = videoId }
        }
        return songs.compactMap { song in
            videoIds[Track(videoId: nil, title: song.title, artists: song.artists).id]
                .map { Row(key: key(title: song.title, artists: song.artists), videoId: $0) }
        }
    }

    /// Whether these are a Spotify playlist's songs: at least half of the shorter of the two, as an import
    /// can leave many out and the user can add their own. The same name alone isn't enough.
    static func isCopy(_ tracks: [Track], of songs: [SpotifySong]) -> Bool {
        let known = rows(recognizing: songs, in: tracks).count
        return known > 0 && known * 2 >= min(tracks.count, songs.count)
    }

    /// The import's songs that Spotify still has and that have no song here yet: one taken off Spotify
    /// stays in the summary, but looking it up again would add it for good.
    func stillMissing(_ entries: [PlaylistImportEntry]) -> [PlaylistImportEntry] {
        let keys = Set(rows.filter { $0.videoId == nil }.map(\.key))
        return entries.filter { keys.contains(Self.key(of: $0.original)) }
    }

    /// A song of the import found by a later search (see `PlaylistImporter.searchAgain`): it is the link's
    /// as the others are, so the sync takes it out when it goes from Spotify.
    mutating func found(_ original: Track, videoId: String) {
        let key = Self.key(of: original)
        guard let position = rows.firstIndex(where: { $0.key == key && $0.videoId == nil }) else { return }
        rows[position].videoId = videoId
    }
}

/// What one sync changes, worked out from the last reading, the current one and nothing else.
struct SpotifySyncPlan: Equatable {
    /// The new rows, in Spotify's current order: the ones already known keep their song; the added
    /// ones have none yet (looked up on YouTube Music, then set).
    var rows: [SpotifyLink.Row]
    /// Positions in `rows` of the songs added on Spotify since the last sync.
    var added: [Int]
    /// Songs removed on Spotify since the last sync: to take out of the Seaglass playlist (unless
    /// another row still has the same song).
    var removedVideoIds: [String]

    /// `current`: the keys of the playable songs Spotify has now, in its order. Repeats count: a song
    /// twice in the playlist is two rows.
    static func make(previous: [SpotifyLink.Row], current: [String]) -> SpotifySyncPlan {
        var waiting: [String: [Int]] = [:]
        for (index, row) in previous.enumerated() { waiting[row.key, default: []].append(index) }
        var rows: [SpotifyLink.Row] = []
        var added: [Int] = []
        for key in current {
            if var known = waiting[key], !known.isEmpty {
                let index = known.removeFirst()
                waiting[key] = known
                rows.append(previous[index])
            } else {
                added.append(rows.count)
                rows.append(SpotifyLink.Row(key: key, videoId: nil))
            }
        }
        let kept = Set(rows.compactMap(\.videoId))
        let gone = waiting.values.flatMap { $0 }.sorted().compactMap { previous[$0].videoId }
        var removed: [String] = []
        for videoId in gone where !kept.contains(videoId) && !removed.contains(videoId) { removed.append(videoId) }
        return SpotifySyncPlan(rows: rows, added: added, removedVideoIds: removed)
    }

    /// Applies the plan to a playlist's songs: removes the songs removed on Spotify and puts each song
    /// found for an added row next to its Spotify neighbours (after the closest one before it that is in
    /// the playlist, else before the closest one after it, else at the end). A song already in the
    /// playlist isn't added twice, nor counted as the sync's (its row keeps no song, so removing it on
    /// Spotify leaves it here). `found[i]` is the song found for `rows[i]` (nil: none).
    /// `unanswered`: the added rows whose search got no answer. They aren't kept, so the next sync takes them
    /// for added again and looks them up; kept without a song, they would never be looked up any more.
    /// `newAtStart`: a song with nothing before it on Spotify goes first (the liked songs, newest first).
    static func apply(_ plan: SpotifySyncPlan, found: [Int: Track], unanswered: Set<Int> = [], to tracks: [Track],
                      newAtStart: Bool = false) -> (tracks: [Track], rows: [SpotifyLink.Row]) {
        var result = tracks.filter { track in
            guard let id = track.videoId else { return true }
            return !plan.removedVideoIds.contains(id)
        }
        var rows = plan.rows
        for position in plan.added {
            guard let track = found[position], let videoId = track.videoId else { continue }
            // Already there (liked or added in Seaglass): not the sync's, so never taken out by it.
            if result.contains(where: { $0.videoId == videoId }) { continue }
            rows[position].videoId = videoId
            var insertAt: Int?
            for before in rows[..<position].reversed() {
                if let id = before.videoId, let index = result.firstIndex(where: { $0.videoId == id }) {
                    insertAt = index + 1
                    break
                }
            }
            if insertAt == nil, newAtStart {
                insertAt = 0
            }
            if insertAt == nil {
                for after in rows[(position + 1)...] {
                    if let id = after.videoId, let index = result.firstIndex(where: { $0.videoId == id }) {
                        insertAt = index
                        break
                    }
                }
            }
            result.insert(track, at: insertAt ?? result.count)
        }
        return (result, rows.enumerated().filter { !unanswered.contains($0.offset) }.map(\.element))
    }
}
