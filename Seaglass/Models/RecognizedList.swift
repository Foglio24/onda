import Foundation

/// The songs recognised with the microphone, the last one first: one place for each song, the most recent time it was heard.
struct RecognizedList: Codable, Equatable {
    struct Entry: Codable, Equatable, Identifiable {
        let song: RecognizedSong
        let date: Date
        var id: String { song.track.id }
    }

    static let limit = 200
    private(set) var entries: [Entry] = []

    mutating func add(_ song: RecognizedSong, on date: Date = .now) {
        entries.removeAll { $0.id == song.track.id }
        entries.insert(Entry(song: song, date: date), at: 0)
        entries.removeLast(max(0, entries.count - Self.limit))
    }

    mutating func remove(_ id: String) { entries.removeAll { $0.id == id } }
    mutating func removeAll() { entries = [] }
}
