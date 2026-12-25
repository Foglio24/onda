import Foundation

/// The plays the listening log made room for (it keeps the last 3000, since it is written again after every
/// song): a line of JSON each, only added to, so that the year's recap has the whole year. Read only for the
/// recap, away from the main thread.
actor ListeningArchive {
    private let file: URL

    init(file: URL) { self.file = file }

    /// Adds `events` at the end; false when they couldn't be written, and the log keeps them. Adding a play
    /// twice is harmless (the app may close between this and the log's own writing): it is read once.
    func append(_ events: [ListenEvent]) -> Bool {
        guard !events.isEmpty else { return true }
        do {
            let encoder = JSONEncoder()
            var data = Data()
            for event in events {
                data.append(try encoder.encode(event))
                data.append(0x0A)
            }
            guard FileManager.default.fileExists(atPath: file.path) else {
                try data.write(to: file, options: .atomic)
                return true
            }
            let handle = try FileHandle(forWritingTo: file)
            defer { try? handle.close() }
            // From a new line: the last one may have been cut short.
            if try handle.seekToEnd() > 0 { data.insert(0x0A, at: 0) }
            try handle.write(contentsOf: data)
            try handle.synchronize()
            return true
        } catch {
            return false
        }
    }

    /// Every play archived, once each, from the oldest. A line that can't be read is skipped.
    func read() -> [ListenEvent] {
        guard let data = try? Data(contentsOf: file) else { return [] }
        let decoder = JSONDecoder()
        return Self.joined(data.split(separator: 0x0A).compactMap { try? decoder.decode(ListenEvent.self, from: Data($0)) }, [])
    }

    /// Forgets songs removed from the history (all of them when nil); false when the file couldn't be changed.
    @discardableResult
    func remove(_ videoIds: Set<String>?) -> Bool {
        guard FileManager.default.fileExists(atPath: file.path) else { return true }
        do {
            guard let videoIds else {
                try FileManager.default.removeItem(at: file)
                return true
            }
            let all = read()
            let kept = all.filter { !videoIds.contains($0.videoId) }
            guard kept.count < all.count else { return true }
            let encoder = JSONEncoder()
            var data = Data()
            for event in kept {
                data.append(try encoder.encode(event))
                data.append(0x0A)
            }
            try data.write(to: file, options: .atomic)
            return true
        } catch {
            return false
        }
    }

    /// The oldest plays of a log grown past `limit` by `margin` (so the archive isn't written after every song), or none.
    static func overflow(_ events: [ListenEvent], limit: Int, margin: Int) -> [ListenEvent] {
        events.count <= limit + margin ? [] : Array(events.prefix(events.count - limit))
    }

    /// The archive's plays and the log's, once each, from the oldest.
    static func joined(_ archive: [ListenEvent], _ log: [ListenEvent]) -> [ListenEvent] {
        var seen = Set<Play>()
        return (archive + log).filter { seen.insert(Play($0)).inserted }.sorted { $0.date < $1.date }
    }

    /// What tells a play from another: nothing else starts at the same moment.
    struct Play: Hashable, Sendable {
        let videoId: String
        let date: Date

        init(_ event: ListenEvent) {
            videoId = event.videoId
            date = event.date
        }
    }
}
