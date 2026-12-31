#if canImport(CoreGraphics)
import CoreGraphics
#endif
import Foundation

/// What a car's screen lists, apart from CarPlay itself (`CarScreen`) so that it can be checked.
///
/// A car shows only so many rows, a dozen while it moves: they cut what is listed, never what is played.
enum CarMenu {
    /// Some songs a page lists and its rows play.
    struct SongList {
        var title: String
        var tracks: [Track]
        /// The library's playlist they are, whose Mix then plays.
        var playlist: UUID?
    }

    /// The places in the list of the songs a page has room for, after the row that plays them all at random.
    static func rows(of list: SongList, most: Int) -> [Int] {
        Array(list.tracks.indices.prefix(max(0, most - 1)))
    }

    /// The rows each section of a page gets, of the `most` it has: the first sections come first.
    static func share(_ wanted: [Int], most: Int) -> [Int] {
        var left = max(0, most)
        return wanted.map { count in
            let given = min(count, left)
            left -= given
            return given
        }
    }

    /// The places in the queue of the songs that come next.
    static func upcoming(_ queue: [Track], after index: Int, most: Int) -> [Int] {
        guard index + 1 < queue.count else { return [] }
        return Array((index + 1..<queue.count).prefix(max(0, most)))
    }

    /// Where a song listed as coming is now: the queue may have changed since. Nil when it isn't coming any more.
    static func place(of id: String, listedAt place: Int, in queue: [Track], after index: Int) -> Int? {
        if place > index, queue.indices.contains(place), queue[place].id == id { return place }
        return queue.indices.first { $0 > index && queue[$0].id == id }
    }

    /// The last songs listened to, once each. An episode has no radio to go on with.
    static func recent(_ history: [Track], most: Int) -> [Track] {
        var seen = Set<String>()
        var songs: [Track] = []
        for track in history where songs.count < most && !track.isPodcastEpisode && seen.insert(track.id).inserted { songs.append(track) }
        return songs
    }

    /// A compact card at the top of the Home, two by two.
    enum Card: Equatable {
        case favourites, playlist(UUID), radio
    }

    /// Saved playlists come first. The liked songs and radio follow when there is room.
    static func cards(liked: Bool, playlists: [UUID], radio: Bool, most: Int) -> [Card] {
        guard most > 0 else { return [] }
        var shortcuts: [Card] = liked ? [.favourites] : []
        if radio { shortcuts.append(.radio) }
        let lists = playlists.prefix(max(1, most - shortcuts.count)).map(Card.playlist)
        return Array((lists + shortcuts).prefix(most))
    }

    /// A playlist whose page was opened, and when.
    struct Opened {
        let id: UUID
        let at: Date
        /// Its songs' ids.
        let songs: Set<String>
    }

    enum Recent: Equatable {
        case playlist(UUID), song(Track), episode(String)
    }

    /// What was opened or heard lately, the last first. `heard`: when each song of the history was; one whose hour isn't
    /// known stays by the one before it. A song heard from the playlist opened last isn't listed beside it: a playlist's
    /// twenty songs would push everything else away.
    static func recents(playlists: [Opened], songs: [Track], heard: [String: Date], episodes: [(id: String, at: Date)], most: Int) -> [Recent] {
        let opened = playlists.sorted { $0.at > $1.at }
        var found: [(what: Recent, at: Date)] = opened.map { (.playlist($0.id), $0.at) } + episodes.map { (.episode($0.id), $0.at) }
        var last = Date.distantFuture
        for song in recent(songs, most: songs.count) {
            let at = heard[song.id].map { min($0, last) } ?? last
            last = at
            if opened.first(where: { $0.at <= at })?.songs.contains(song.id) == true { continue }
            found.append((.song(song), at))
        }
        // (Sorting keeps no order among equals.)
        return found.enumerated().sorted { ($0.element.at, $1.offset) > ($1.element.at, $0.offset) }.prefix(max(0, most)).map(\.element.what)
    }

    /// An artist or an album, to open its page on YouTube Music.
    struct Page: Equatable {
        /// Its browse ID there.
        let id: String
        let title: String
        let detail: String
        let artwork: URL?
    }

    /// The artists followed, then those heard the most: whoever follows none finds theirs too.
    static func artists(followed: [Page], songs: [Track], most: Int) -> [Page] {
        adding(songs, to: followed, most: most) { song in
            guard let id = song.artistID, !song.primaryArtist.isEmpty else { return nil }
            return Page(id: id, title: song.primaryArtist, detail: "", artwork: song.artworkURL)
        }
    }

    /// The albums saved, then those the songs are on.
    static func albums(saved: [Page], songs: [Track], most: Int) -> [Page] {
        adding(songs, to: saved, most: most) { song in
            guard let id = song.albumID, let album = song.album, !album.isEmpty else { return nil }
            return Page(id: id, title: album, detail: song.primaryArtist, artwork: song.artworkURL)
        }
    }

    private static func adding(_ songs: [Track], to first: [Page], most: Int, page: (Track) -> Page?) -> [Page] {
        let known = Set(first.map(\.id))
        var pages: [Page] = [], times: [String: Int] = [:]
        for case let found? in songs.lazy.filter({ !$0.isPodcastEpisode }).map(page) where !known.contains(found.id) {
            if times[found.id] == nil { pages.append(found) }
            times[found.id, default: 0] += 1
        }
        let others = pages.enumerated().sorted { a, b in
            let one = times[a.element.id] ?? 0, other = times[b.element.id] ?? 0
            return one != other ? one > other : a.offset < b.offset
        }
        return Array((first + others.map(\.element)).prefix(max(0, most)))
    }

    /// How many of the open pages stay for `adding` more: CarPlay takes five, one on the other, and stops an app that
    /// goes past them.
    static func kept(of pages: Int, adding: Int, most: Int = 5) -> Int { max(1, min(pages, most - adding)) }

    /// The songs whose covers make up a list's own: four of them, or the first one's alone (as `PlaylistArtwork`).
    static func covers(_ tracks: [Track]) -> [Track] {
        tracks.count >= 4 ? Array(tracks.prefix(4)) : Array(tracks.prefix(1))
    }

    /// Where a picture is drawn to fill a square whole, its longer sides going past the edges: a video's cover is wide.
    static func filling(_ square: CGRect, with picture: CGSize) -> CGRect {
        guard picture.width > 0, picture.height > 0 else { return square }
        let scale = max(square.width / picture.width, square.height / picture.height)
        let size = CGSize(width: picture.width * scale, height: picture.height * scale)
        return CGRect(x: square.midX - size.width / 2, y: square.midY - size.height / 2, width: size.width, height: size.height)
    }
}
