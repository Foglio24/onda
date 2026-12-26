import Foundation

/// How an import asks YouTube Music for its songs. An import is hundreds of searches in a row, and YouTube
/// Music answers so many and then refuses them all for some minutes, the rest of Seaglass's with them. So
/// the first ones go out at once and the others at an even pace, and a refusal is taken for what it is:
/// nothing more is asked for a while, for longer each time it refuses again, and slowly after that. The songs
/// left are looked up later (`ImportResume`). Its numbers are careful guesses: YouTube Music doesn't say its limits.
///
/// What was asked and refused is remembered when Seaglass is closed: opening it again isn't a way to ask more.
actor ImportPace {
    static let shared = ImportPace(load: {
        UserDefaults.standard.data(forKey: "importPace").flatMap { try? JSONDecoder().decode(State.self, from: $0) }
    }, save: { state in
        if let data = try? JSONEncoder().encode(state) { UserDefaults.standard.set(data, forKey: "importPace") }
    })

    /// Searches that go out without waiting: most playlists have fewer songs.
    static let burst: Double = 60
    /// Seconds between two searches after those.
    static let interval: TimeInterval = 1.5
    /// The same after a refusal, for as long as it is remembered (`caution`), and how many go out together.
    static let slowInterval: TimeInterval = 3
    static let slowBurst: Double = 4
    /// Seconds YouTube Music is left alone after a refusal. Each one that follows doubles them, up to an hour.
    static let rest: TimeInterval = 5 * 60
    static let longestRest: TimeInterval = 60 * 60
    /// Seconds a refusal is remembered after its rest.
    static let caution: TimeInterval = 60 * 60

    struct State: Codable, Equatable {
        /// Searches that can go out now; below zero, the ones already waiting for their turn.
        var allowance = ImportPace.burst
        var counted: TimeInterval?
        /// The last refusal: its HTTP status, when its rest ends, and how many came one after the other.
        var status = 0
        var until: TimeInterval?
        var refusals = 0
    }

    private let now: @Sendable () async -> TimeInterval
    private let wait: @Sendable (TimeInterval) async throws -> Void
    private let save: @Sendable (State) -> Void
    private var state: State

    init(now: (@Sendable () async -> TimeInterval)? = nil, wait: (@Sendable (TimeInterval) async throws -> Void)? = nil,
         load: () -> State? = { nil }, save: @escaping @Sendable (State) -> Void = { _ in }) {
        self.now = now ?? { Date.now.timeIntervalSince1970 }
        self.wait = wait ?? { try await Task.sleep(for: .seconds($0)) }
        self.save = save
        state = load() ?? State()
    }

    /// Seconds before YouTube Music can be asked again, nil when it can be.
    var restLeft: TimeInterval? {
        get async { rest(at: await now()) }
    }

    private func rest(at time: TimeInterval) -> TimeInterval? {
        guard let until = state.until, time < until, until - time <= Self.longestRest else { return nil }
        return until - time
    }

    /// The refusal in force, nil when YouTube Music can be asked.
    var refusal: InnerTubeError? {
        get async { await restLeft == nil ? nil : .badResponse(state.status) }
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

    /// A refusal is remembered for a while after its rest (a clock set back would remember it for ever).
    private func isCautious(_ time: TimeInterval) -> Bool {
        guard let until = state.until else { return false }
        return abs(time - until) < Self.caution
    }

    private func turn() async throws {
        if let refusal = await refusal { throw refusal }
        let time = await now()
        let cautious = isCautious(time)
        let interval = cautious ? Self.slowInterval : Self.interval
        if let counted = state.counted {
            state.allowance = min(cautious ? Self.slowBurst : Self.burst, state.allowance + max(0, time - counted) / interval)
        }
        state.counted = time
        state.allowance -= 1
        save(state)
        guard state.allowance < 0 else { return }
        try await wait(-state.allowance * interval)
        // Refused while this one was waiting.
        if let refusal = await refusal { throw refusal }
    }

    private func stop(_ status: Int) async {
        let time = await now()
        // Those that were on their way with the first one refused: the same refusal.
        guard rest(at: time) == nil else { return }
        state.refusals = isCautious(time) ? state.refusals + 1 : 1
        state.status = status
        let until = time + min(Self.longestRest, Self.rest * pow(2, Double(state.refusals - 1)))
        state.until = until
        state.allowance = 1
        state.counted = until
        save(state)
    }
}

/// The songs an import needs no search for: the ones an earlier import (or the Spotify sync) already found, which
/// keep what they were in the original (`Track.sourceIDs`). The same playlist imported again, or another one with
/// songs in common, asks YouTube Music for the new ones only.
struct ImportKnownSongs: Sendable {
    private var songs: [String: [Track]] = [:]

    init(_ tracks: [Track]) {
        for track in tracks where track.videoId != nil {
            for id in track.sourceIDs ?? [] { songs[id, default: []].append(track) }
        }
    }

    /// Only one that an import would choose itself: an unresolved song of Last.fm's keeps the first result it got.
    func match(_ wanted: Track) -> Track? {
        songs[wanted.id].flatMap { InnerTube.bestImportCandidate(in: $0, wanted: wanted) }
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

extension InnerTube {
    /// Suggestions are not automatic matches: the user can choose an alternate recording. While YouTube Music is
    /// refusing it isn't asked for these either (`ImportPace`), and the refusal is thrown.
    func importSuggestions(for wanted: Track, query: String? = nil) async throws -> [Track] {
        let typed = query?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let search = typed.isEmpty ? "\(wanted.primaryArtist) \(wanted.title)" : typed
        let songs = try await ImportPace.shared.ask { try await searchSongs(search) }
        // The wider search is a bonus: without it, the songs found are still shown.
        let others = (try? await ImportPace.shared.ask { try await searchRecordings(search) })?.map(\.track) ?? []
        return (songs + others).uniqued().filter { $0.videoId != nil }.sorted { Self.matchScore($0, wanted) > Self.matchScore($1, wanted) }
    }
}

private extension Array where Element == String {
    func uniquedQueries() -> [String] {
        var seen = Set<String>()
        return filter { seen.insert($0.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)).inserted }
    }
}
