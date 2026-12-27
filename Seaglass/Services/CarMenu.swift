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
