import Foundation

/// How an import asks YouTube Music for its songs. An import is hundreds of searches in a row, and YouTube
/// Music answers so many and then refuses them all for some minutes, the rest of Seaglass's with them. So
/// the first ones go out at once and the others at an even pace, and a refusal is taken for what it is:
/// nothing more is asked for a while. The songs left are looked up again later, when the user asks for it
/// (the import's summary) or at the next Spotify sync.
actor ImportPace {
    static let shared = ImportPace()

    /// Searches that go out without waiting: most playlists have fewer songs.
    static let burst: Double = 100
    /// Seconds between two searches after those.
    static let interval: TimeInterval = 1
    /// Seconds YouTube Music is left alone after a refusal.
    static let rest: TimeInterval = 5 * 60

    private let now: @Sendable () async -> TimeInterval
    private let wait: @Sendable (TimeInterval) async throws -> Void
    /// Searches that can go out now; below zero, the ones already waiting for their turn.
    private var allowance = ImportPace.burst
    private var counted: TimeInterval?
    private var refused: (status: Int, until: TimeInterval)?

    init(now: (@Sendable () async -> TimeInterval)? = nil, wait: (@Sendable (TimeInterval) async throws -> Void)? = nil) {
        let start = ContinuousClock.now
        self.now = now ?? {
            let passed = ContinuousClock.now - start
            return Double(passed.components.seconds) + Double(passed.components.attoseconds) / 1e18
        }
        self.wait = wait ?? { try await Task.sleep(for: .seconds($0)) }
    }

    /// The refusal in force, nil when YouTube Music can be asked.
    var refusal: InnerTubeError? {
        get async {
            guard let refused, await now() < refused.until else { return nil }
            return .badResponse(refused.status)
        }
    }

    /// Sends one of an import's requests when its turn comes. While YouTube Music is refusing, nothing is
    /// sent and the refusal is thrown.
    nonisolated func ask<T>(_ request: () async throws -> T) async throws -> T {
        try await turn()
        do {
            return try await request()
        } catch let error as InnerTubeError {
            if case .badResponse(let status) = error, error.isRefusal { await stop(status) }
            throw error
        }
    }

    private func turn() async throws {
        if let refusal = await refusal { throw refusal }
        let time = await now()
        if let counted { allowance = min(Self.burst, allowance + max(0, time - counted) / Self.interval) }
        counted = time
        allowance -= 1
        guard allowance < 0 else { return }
        try await wait(-allowance * Self.interval)
        // Refused while this one was waiting.
        if let refusal = await refusal { throw refusal }
    }

    private func stop(_ status: Int) async {
        refused = (status, await now() + Self.rest)
    }
}

enum ImportSearch {
    /// Looks every song up, four at a time, keeping the original order. Once YouTube Music refuses, `lookUp`
    /// throws without asking (see `ImportPace`): the songs left come back without an answer.
    @MainActor
    static func run(_ rows: [PlaylistImportSource.Row], lookUp: @escaping @Sendable (Track) async throws -> Track?,
                    progress: (Int) -> Void) async -> [PlaylistImportMatch] {
        var results = [PlaylistImportMatch](repeating: .issue(.searchFailed), count: rows.count)
        var done = 0
        await withTaskGroup(of: (Int, PlaylistImportMatch).self) { group in
            var next = 0
            func start() {
                guard next < rows.count else { return }
                let position = next, row = rows[position]
                next += 1
                group.addTask {
                    if let issue = row.issue { return (position, .issue(issue)) }
                    do {
                        return (position, try await lookUp(row.track).map { .matched($0) } ?? .issue(.notFound))
                    } catch {
                        return (position, .issue(.searchFailed))
                    }
                }
            }
            for _ in 0..<4 { start() }
            for await (position, match) in group {
                results[position] = match
                done += 1
                progress(done)
                start()
            }
        }
        return results
    }
}

extension InnerTube {
    /// Import is stricter than ordinary playback: never silently substitute an unrelated title,
    /// artist or recognizable live/remix version. Try a second query, then the search without the songs'
    /// filter, before asking the user.
    func bestImportMatch(for wanted: Track) async throws -> Track? {
        try await Self.bestImportMatch(for: wanted, pace: .shared, search: { try await searchSongs($0) },
                                       wider: { try await searchRecordings($0) })
    }

    static func bestImportMatch(for wanted: Track, pace: ImportPace,
                                search: (String) async throws -> [Track],
                                wider: ((String) async throws -> [Recording])? = nil) async throws -> Track? {
        let base = baseTitle(wanted.title)
        let first = "\(wanted.primaryArtist) \(base)".trimmingCharacters(in: .whitespaces)
        let second = "\(wanted.title) \(wanted.primaryArtist)".trimmingCharacters(in: .whitespaces)
        let queries = [first, second].uniquedQueries().filter { !$0.isEmpty }
        for query in queries {
            let results = try await pace.ask { try await search(query) }
            if let found = bestImportCandidate(in: results, wanted: wanted) { return found }
        }
        // Without a length the wider search can't tell a teaser or a concert from the song.
        guard let wider, let query = queries.first, wanted.duration != nil else { return nil }
        let recordings = try await pace.ask { try await wider(query) }
        return bestWiderCandidate(in: recordings, wanted: wanted)
    }
}

private extension Array where Element == String {
    func uniquedQueries() -> [String] {
        var seen = Set<String>()
        return filter { seen.insert($0.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)).inserted }
    }
}
