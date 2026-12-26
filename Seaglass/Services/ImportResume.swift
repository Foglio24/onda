import Foundation

/// Finishes by itself the imports YouTube Music cut short: when it refuses (see `ImportPace`), the songs left are
/// looked up again once its rest is over, with nothing to tap. Only with Seaglass in front, with one wait and no
/// polling; it stops for an import the user starts, and goes on after it. Refused again, it waits longer.
@MainActor
final class ImportResume: ObservableObject {
    static let shared = ImportResume()

    /// When the songs left are looked up again, while they wait.
    @Published private(set) var next: Date?

    /// Songs that got no answer for another reason (the network) aren't tried again before this.
    private static let pause: TimeInterval = 15 * 60

    private var task: Task<Void, Never>?
    private var inFront = false
    /// Imports the user started, under way.
    private var paused = 0
    private var lastTry: Date?

    private init() {}

    func appIsInFront(_ front: Bool) {
        inFront = front
        if front { schedule() } else { task?.cancel() }
    }

    /// Starts waiting, if there are songs left. Called whenever an import or a sync may have left some.
    func schedule() {
        guard inFront, paused == 0, task == nil, !SpotifySync.shared.sheetIsOpen,
              !left.isEmpty || !SpotifySync.shared.waiting.isEmpty else { return }
        task = Task {
            await run()
            let stopped = Task.isCancelled
            task = nil
            next = nil
            // Seaglass may be in front again already.
            if stopped { schedule() }
        }
    }

    /// An import of the user's starts: it goes first.
    func pause() async {
        paused += 1
        task?.cancel()
        await task?.value
    }

    func goOn() {
        paused -= 1
        schedule()
    }

    /// The playlists with songs YouTube Music gave no answer for.
    private var left: [UUID] {
        Library.shared.playlists.filter { playlist in
            playlist.importReport != nil && SpotifySync.shared.searchable(in: playlist).contains { $0.issue == .searchFailed }
        }.map(\.id)
    }

    private func run() async {
        while true {
            let rest = await ImportPace.shared.restLeft.map { $0 + 1 } ?? 0
            let delay = max(rest, lastTry.map { Self.pause - Date.now.timeIntervalSince($0) } ?? 0)
            if delay > 0 {
                next = Date(timeIntervalSinceNow: delay)
                try? await Task.sleep(for: .seconds(delay))
                next = nil
            }
            guard !Task.isCancelled, !NetworkMonitor.shared.isOffline else { return }
            lastTry = .now
            for id in left {
                do {
                    try await PlaylistImporter.shared.lookAgain(id, keepsAwake: false) { $0.issue == .searchFailed }
                } catch ImportError.busy {
                    // A sync is looking its songs up: it calls `schedule` when it ends.
                    lastTry = nil
                    return
                } catch {
                    break
                }
                guard !Task.isCancelled else { return }
            }
            if await ImportPace.shared.restLeft == nil { await SpotifySync.shared.sync(SpotifySync.shared.waiting) }
            guard !Task.isCancelled, await ImportPace.shared.restLeft != nil else { return }
            // Refused again: its rest, longer now, is what counts.
            lastTry = nil
        }
    }

    /// Why songs are missing and when they are looked up, while YouTube Music is refusing.
    static func notice() async -> String? {
        guard let left = await ImportPace.shared.restLeft else { return nil }
        return String(localized: "YouTube Music per ora non accetta altre ricerche. Seaglass cerca da sola i brani che mancano dalle \(clock(left)), quando è aperta.")
    }

    /// The minute after a wait of so many seconds.
    static func clock(_ seconds: TimeInterval) -> String {
        Date(timeIntervalSinceNow: seconds + 60).formatted(date: .omitted, time: .shortened)
    }
}
