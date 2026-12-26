import Foundation

/// A song still to come in a room: its place in the room's queue and who added it. (As Android's and Windows' RoomOrder.kt.)
struct ComingSong: Identifiable, Equatable {
    let track: Track
    let by: Int?
    let place: Int
    /// What tells it from the same song added twice, and stays when the songs before it go.
    let id: String

    static func coming(in info: RoomInfo) -> [ComingSong] {
        var seen: [String: Int] = [:]
        return info.queue.enumerated().map { place, track in
            // (In a room every song is YouTube's: its ID is there.)
            let song = track.videoId ?? ""
            let times = seen[song, default: 0] + 1
            seen[song] = times
            return ComingSong(track: track, by: info.by.indices.contains(place) ? info.by[place] : nil, place: place, id: "\(song) \(times)")
        }
        .filter { $0.place > info.index }
    }

    /// A song dragged from a row to another, as `onMove` says it (`to` counts the song itself): the songs as they are
    /// then, and what to ask of the room. Nil when it was left where it was.
    static func move(_ songs: [ComingSong], from: Int, to: Int) -> ([ComingSong], RoomAsk)? {
        let target = to > from ? to - 1 : to
        guard songs.indices.contains(from), songs.indices.contains(target), target != from else { return nil }
        var moved = songs
        let song = moved.remove(at: from)
        moved.insert(song, at: target)
        return (moved, .move(from: song.place, to: songs[target].place, videoID: song.track.videoId ?? ""))
    }
}
