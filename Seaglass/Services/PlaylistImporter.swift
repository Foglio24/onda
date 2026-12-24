import Combine
import UIKit

enum ImportError: LocalizedError {
    case unsupportedLink
    case pageChanged
    case empty
    case nothingMatched
    case busy

    var errorDescription: String? {
        switch self {
        case .unsupportedLink:
            return String(localized: "Link non riconosciuto. Incolla il link di una playlist o di un album di YouTube Music, Spotify o Apple Music.")
        case .pageChanged:
            return String(localized: "Non riesco a leggere la playlist. Controlla che sia pubblica.")
        case .empty:
            return String(localized: "La playlist è vuota.")
        case .nothingMatched:
            return String(localized: "Nessun brano della playlist è stato trovato su YouTube Music.")
        case .busy:
            return String(localized: "C'è già un'importazione in corso.")
        }
    }
}

/// Imports public playlists and albums from YouTube Music, Spotify and Apple Music links.
/// Spotify and Apple Music only give titles and artists: each song is then looked up on YouTube Music.
@MainActor
final class PlaylistImporter: ObservableObject {
    static let shared = PlaylistImporter()

    /// What the import is doing right now, nil when idle.
    @Published private(set) var status: String?
    /// The imports and lookups under way: a sync, an import and the summary's can overlap, and `status`
    /// (which refuses another import) has to go when the last one ends, whichever it is.
    private var active = 0

    private func begin() { active += 1 }
    private func end() {
        active -= 1
        guard active == 0 else { return }
        status = nil
        UIApplication.shared.isIdleTimerDisabled = false
    }

    struct Outcome {
        let playlist: Playlist
        let unmatched: Int
    }

    private enum Source {
        case youTube(String)
        case spotify(kind: String, id: String)
        case appleMusic(URL)
    }

    private struct Page {
        let title: String?
        let rows: [PlaylistImportSource.Row]
        let mayBeTruncated: Bool
    }

    private static let userAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

    private init() {}

    func importPlaylist(from text: String) async throws -> Outcome {
        guard active == 0 else { throw ImportError.busy }
        begin()
        defer { end() }
        status = String(localized: "Lettura della playlist…")

        switch try await Self.source(from: text) {
        case .youTube(let id):
            let result = try await InnerTube.shared.playlist(id: id)
            let playlist = Library.shared.createPlaylist(named: result.title ?? String(localized: "Playlist importata"),
                                                         tracks: result.tracks)
            return Outcome(playlist: playlist, unmatched: 0)
        case .spotify(let kind, let id):
            return try await finish(try await Self.spotifyPage(kind: kind, id: id), service: "Spotify")
        case .appleMusic(let url):
            return try await finish(try await Self.appleMusicPage(url), service: "Apple Music")
        }
    }

    /// Imports one playlist from a user-selected Spotify JSON export or CSV file, or from the user's
    /// own Spotify account (SpotifyAccountImport): the same lookup, summary and review either way.
    func importPlaylist(from source: PlaylistImportSource, service: String = "File") async throws -> Outcome {
        guard active == 0 else { throw ImportError.busy }
        begin()
        defer { end() }
        status = String(localized: "Lettura della playlist…")
        return try await finish(Page(title: source.name, rows: source.rows, mayBeTruncated: false), service: service)
    }

    private func finish(_ page: Page, service: String) async throws -> Outcome {
        guard !page.rows.isEmpty else { throw ImportError.empty }
        let results = await match(page.rows)
        let assembled = PlaylistImportReport.assemble(service: service, rows: page.rows, matches: results,
                                                      mayBeTruncated: page.mayBeTruncated)
        let playlist = Library.shared.createPlaylist(named: page.title ?? String(localized: "Playlist da \(service)"),
                                                     tracks: assembled.tracks, importReport: assembled.report)
        // Even when nothing matches, retain the source rows so they can be reviewed and recovered.
        return Outcome(playlist: playlist, unmatched: assembled.report.pending.count)
    }

    /// Looks songs up as an import does, four at a time, in order (the Spotify sync's new songs, the
    /// liked songs). The progress shows where an import's would.
    func matchRows(_ rows: [PlaylistImportSource.Row]) async -> [PlaylistImportMatch] {
        guard !rows.isEmpty else { return [] }
        begin()
        defer { end() }
        return await match(rows)
    }

    /// Looks every song up on YouTube Music (see `ImportSearch`), saying how far it is. A long list takes
    /// minutes, and iOS suspends an app soon after the iPhone locks itself: the screen stays on until `end`.
    private func match(_ rows: [PlaylistImportSource.Row]) async -> [PlaylistImportMatch] {
        status = String(localized: "Ricerca su YouTube Music: \(0)/\(rows.count)")
        UIApplication.shared.isIdleTimerDisabled = true
        return await ImportSearch.run(rows, lookUp: { try await InnerTube.shared.bestImportMatch(for: $0) }) { done in
            status = String(localized: "Ricerca su YouTube Music: \(done)/\(rows.count)")
        }
    }

    /// Looks up again, all together, the songs still to review of an imported playlist that `wanted` takes.
    /// What is found goes into the playlist where it was in the original. Throws the refusal if YouTube
    /// Music is still refusing. Songs gone from a linked Spotify playlist are left alone.
    func searchAgain(_ playlistID: UUID, _ wanted: (PlaylistImportEntry) -> Bool) async throws {
        guard active == 0 else { throw ImportError.busy }
        guard let playlist = Library.shared.playlist(playlistID) else { return }
        let entries = SpotifySync.shared.searchable(in: playlist).filter(wanted)
        guard !entries.isEmpty else { return }
        begin()
        defer { end() }
        let matches = await match(entries.map { PlaylistImportSource.Row(track: $0.original) })
        // A sync may have ended during the search: what it found gone from Spotify isn't added either.
        guard let now = Library.shared.playlist(playlistID) else { return }
        let missing = Set(SpotifySync.shared.searchable(in: now).map(\.id))
        let settled = zip(entries.map(\.id), matches).filter { missing.contains($0.0) }
        let added = Library.shared.settleImportedTracks(settled, in: playlistID)
        SpotifySync.shared.found(added, in: playlistID)
        if let refusal = await ImportPace.shared.refusal { throw refusal }
    }

    // MARK: Links

    private nonisolated static func source(from text: String) async throws -> Source {
        // Shared links often come with text around them ("Ascolta su Spotify: https://…").
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let link = trimmed.range(of: #"https?://\S+"#, options: .regularExpression).map { String(trimmed[$0]) } ?? trimmed

        if link.hasPrefix("spotify:") {
            let parts = link.split(separator: ":")
            if parts.count >= 3, ["playlist", "album"].contains(String(parts[1])) {
                return .spotify(kind: String(parts[1]), id: String(parts[2]))
            }
            throw ImportError.unsupportedLink
        }
        guard var url = URL(string: link), let host = url.host?.lowercased() else {
            if let id = InnerTube.playlistID(from: trimmed) { return .youTube(id) }
            throw ImportError.unsupportedLink
        }

        // Short links (spotify.link, spoti.fi) redirect to open.spotify.com.
        if host.hasSuffix("spotify.link") || host.hasSuffix("spoti.fi") {
            var request = URLRequest(url: url)
            request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
            let (_, response) = try await URLSession.shared.data(for: request)
            if let resolved = response.url { url = resolved }
        }

        let finalHost = url.host?.lowercased() ?? host
        if finalHost.hasSuffix("spotify.com") {
            let components = url.pathComponents
            for kind in ["playlist", "album"] {
                if let position = components.firstIndex(of: kind), position + 1 < components.count {
                    return .spotify(kind: kind, id: components[position + 1])
                }
            }
            throw ImportError.unsupportedLink
        }
        if finalHost.hasSuffix("music.apple.com") || finalHost.hasSuffix("itunes.apple.com") {
            return .appleMusic(url)
        }
        if finalHost.contains("youtube.com") || finalHost.contains("youtu.be"),
           let id = InnerTube.playlistID(from: url.absoluteString) {
            return .youTube(id)
        }
        throw ImportError.unsupportedLink
    }

    // MARK: Pages

    /// Spotify's embed page carries the first 100 songs as JSON, no account needed.
    private nonisolated static func spotifyPage(kind: String, id: String) async throws -> Page {
        guard let url = URL(string: "https://open.spotify.com/embed/\(kind)/\(id)") else {
            throw ImportError.unsupportedLink
        }
        let html = try await fetch(url)
        guard let json = scriptJSON(in: html, after: #"id="__NEXT_DATA__""#) else { throw ImportError.pageChanged }
        let entity = J.value(json, "props", "pageProps", "state", "data", "entity")
        let items = J.array(J.value(entity, "trackList"))
        let rows = items.enumerated().map { index, item -> PlaylistImportSource.Row in
            guard let title = J.string(J.value(item, "title")), !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                return .init(track: Track(videoId: nil, title: String(localized: "Brano non disponibile \(index + 1)"), artists: []), issue: .unavailable)
            }
            let artists = (J.string(J.value(item, "subtitle")) ?? "").components(separatedBy: ", ")
            let milliseconds = J.value(item, "duration") as? Double
            return .init(track: Track(videoId: nil, title: title, artists: artists,
                                      duration: milliseconds.map { $0 / 1000 }))
        }
        return Page(title: J.string(J.value(entity, "name")), rows: rows, mayBeTruncated: items.count >= 100)
    }

    /// Apple Music's public page embeds its track list in the "serialized-server-data" script.
    private nonisolated static func appleMusicPage(_ url: URL) async throws -> Page {
        let html = try await fetch(url)
        guard let json = scriptJSON(in: html, after: #"id="serialized-server-data""#) else { throw ImportError.pageChanged }
        var items: [[String: Any]] = []
        J.walk(json) { object in
            if let id = object["id"] as? String, id.hasPrefix("track-lockup"), object["title"] is String {
                items.append(object)
            }
        }
        let tracks = items.compactMap { item -> Track? in
            guard let title = item["title"] as? String else { return nil }
            let artist = item["artistName"] as? String
                ?? J.string(J.value(item, "subtitleLinks", 0, "title")) ?? ""
            let milliseconds = item["duration"] as? Double
            return Track(videoId: nil, title: title, artists: [artist], duration: milliseconds.map { $0 / 1000 })
        }
        let title = scriptJSON(in: html, after: "application/ld+json").flatMap { J.string(J.value($0, "name")) }
        return Page(title: title, rows: tracks.map { PlaylistImportSource.Row(track: $0) }, mayBeTruncated: false)
    }

    private nonisolated static func fetch(_ url: URL) async throws -> String {
        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("it-IT,it;q=0.9,en;q=0.8", forHTTPHeaderField: "Accept-Language")
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw ImportError.pageChanged }
        return String(decoding: data, as: UTF8.self)
    }

    /// The JSON inside the first `<script …>` tag whose attributes contain `marker`.
    private nonisolated static func scriptJSON(in html: String, after marker: String) -> Any? {
        guard let markerRange = html.range(of: marker),
              let open = html.range(of: ">", range: markerRange.upperBound..<html.endIndex),
              let close = html.range(of: "</script>", range: open.upperBound..<html.endIndex) else { return nil }
        return try? JSONSerialization.jsonObject(with: Data(html[open.upperBound..<close.lowerBound].utf8))
    }
}
