import Foundation
import UIKit

/// What was played, for how long and what was skipped: what the recommendations learn from
/// (see `TasteProfile`), the smart collections count and the monthly recap sums up. Kept only on
/// the device: the last 3000 plays (a few months of listening) here, and the ones before them in the
/// archive the year's recap reads (`ListeningArchive`). One play per song started: a pause,
/// a seek or the song moving to another file (a download, a better stream) adds to the same play,
/// and a song taken up again where it was left (`start(_:resuming:)`) too.
@MainActor
final class ListeningLog {
    static let shared = ListeningLog()

    private(set) var events: [ListenEvent] = []
    /// Bumped on every change, so recommendations know when to look again.
    private(set) var revision = 0
    /// The song playing now is the last event; set while it is.
    private var isOpen = false
    private var skipRequested = false
    /// The song of the open play, for "Salva i brani che ascolti".
    private var current: Track?
    private var saveTask: Task<Void, Never>?
    private static let limit = 3000
    /// How many more there may be before the oldest go to the archive, so it isn't written at every song.
    private static let margin = 200
    private static var file: URL { Storage.support.appending(path: "listening.json") }
    private let archive = ListeningArchive(file: Storage.support.appending(path: "listening-archive.jsonl"))
    /// What the archive was last asked to do: one thing after the other, in the order asked.
    private var archiving: Task<Void, Never>?
    private var isArchiving = false

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([ListenEvent].self, from: data) {
            events = saved
        }
        NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification,
                                               object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { ListeningLog.shared.save() }
        }
    }

    /// A song starts: the previous one is closed. `resuming`: it is the song of the last play taken
    /// up again where it was left (a session restored after the app was closed, the Home's
    /// "Riprendi"), and the listening goes on in that play, so it counts once.
    func start(_ track: Track, resuming: Bool = false) {
        close()
        guard let videoId = track.videoId else { return }
        current = track
        if resuming, let last = events.last, last.videoId == videoId, Date.now.timeIntervalSince(last.date) < 12 * 3600 {
            isOpen = true
            return
        }
        events.append(ListenEvent(videoId: videoId, artist: track.primaryArtist, date: .now, listened: 0,
                                  length: track.duration, skipped: false, title: track.title))
        isOpen = true
        changed()
        archiveOldest()
    }

    /// Makes room, once there are too many: the oldest plays leave the log only when they are in the archive.
    private func archiveOldest() {
        let old = ListeningArchive.overflow(events, limit: Self.limit, margin: Self.margin)
        guard !old.isEmpty, !isArchiving else { return }
        isArchiving = true
        archiving = Task { [archiving] in
            await archiving?.value
            let written = await archive.append(old)
            isArchiving = false
            guard written else { return }
            let archived = Set(old.map(ListeningArchive.Play.init))
            events.removeAll { archived.contains(ListeningArchive.Play($0)) }
            changed()
        }
    }

    /// Every play still remembered, from the oldest: the archive's and the log's. For the year's recap.
    func allPlays() async -> [ListenEvent] {
        await archiving?.value
        let archived = await archive.read()
        return archived.isEmpty ? events : ListeningArchive.joined(archived, events)
    }

    /// Called four times a second while playing: only counts, the file is written when the song
    /// changes or the app goes to the background.
    func addListened(_ seconds: TimeInterval) {
        guard isOpen, !events.isEmpty else { return }
        events[events.count - 1].listened += seconds
    }

    /// "Next" was pressed: the song counts as skipped if it played less than 30 seconds.
    func noteSkip() {
        skipRequested = true
    }

    /// Closes the song that was playing, deciding whether it was skipped.
    func close() {
        defer { skipRequested = false }
        guard isOpen, !events.isEmpty else { return }
        isOpen = false
        let last = events[events.count - 1]
        if UserDefaults.standard.bool(forKey: Preferences.saveWhatPlays), let current, current.videoId == last.videoId,
           HeardSongs.heard(last.listened, of: last.length) {
            DownloadManager.shared.keepHeard(current)
        }
        if skipRequested, last.listened < 30, (last.length ?? 0) > 60 {
            events[events.count - 1].skipped = true
            changed()
        }
    }

    /// Forgets songs removed from the history (all of them when nil).
    func remove(_ videoIds: Set<String>? = nil) {
        if let videoIds { events.removeAll { videoIds.contains($0.videoId) } } else { events.removeAll() }
        isOpen = false
        changed()
        archiving = Task { [archiving] in
            await archiving?.value
            await archive.remove(videoIds)
        }
    }

    private func changed() {
        revision += 1
        saveTask?.cancel()
        saveTask = Task {
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            self.save()
        }
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(events) else { return }
        try? data.write(to: Self.file, options: .atomic)
    }
}
