import Combine
import Foundation
#if canImport(UIKit)
import UIKit
#endif

enum ImportError: LocalizedError {
    case unsupportedLink
    case songLink
    case unreadableSong
    case pageChanged
    case empty
    case nothingMatched
    case busy

    var errorDescription: String? {
        switch self {
        case .unsupportedLink:
            return String(localized: "Link non riconosciuto. Incolla il link di una playlist o di un album di YouTube Music, Spotify o Apple Music.")
        case .songLink:
            return String(localized: "Questo è il link di un brano: incollalo in Cerca.")
        case .unreadableSong:
            return String(localized: "Non riesco a leggere il brano di questo link.")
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

    /// An import the user starts goes before what Seaglass does by itself: the sync and the songs left by other
    /// imports stop, and go on after it.
    private func makeRoom() async {
        await ImportResume.shared.pause()
        await SpotifySync.shared.hold()
    }

    private func leaveRoom() {
        SpotifySync.shared.letGo()
        ImportResume.shared.goOn()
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

        init(title: String?, rows: [PlaylistImportSource.Row], mayBeTruncated: Bool) {
            self.title = title
            self.rows = rows
            self.mayBeTruncated = mayBeTruncated
        }

        init(_ content: SpotifyPlaylistContent, mayBeTruncated: Bool) {
            self.init(title: content.name, rows: PlaylistImportSource.spotify(name: content.name ?? "", content: content).rows,
                      mayBeTruncated: mayBeTruncated)
        }
    }

    private static let userAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

    private init() {}

    func importPlaylist(from text: String) async throws -> Outcome {
        await makeRoom()
        defer { leaveRoom() }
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
            return try await importSpotify(kind: kind, id: id)
        case .appleMusic(let url):
            return try await finish(try await Self.appleMusicPage(url), service: "Apple Music")
        }
    }

    /// Imports one playlist from a user-selected Spotify JSON export or CSV file, or from the user's
    /// own Spotify account (SpotifyAccountImport): the same lookup, summary and review either way.
    func importPlaylist(from source: PlaylistImportSource, service: String = "File") async throws -> Outcome {
        await makeRoom()
        defer { leaveRoom() }
        guard active == 0 else { throw ImportError.busy }
        begin()
        defer { end() }
        status = String(localized: "Lettura della playlist…")
        return try await finish(Page(title: source.name, rows: source.rows, mayBeTruncated: false), service: service)
    }

    /// A public playlist or album of Spotify's, without an account. A playlist stays linked (see `SpotifySync`): the
    /// songs added or removed there later change here too. One that is already here, linked or imported before, is
    /// linked and brought up to date instead of copied again.
    private func importSpotify(kind: String, id: String) async throws -> Outcome {
        var content: SpotifyPlaylistContent
        do {
            content = kind == "playlist" ? try await SpotifyPublicPage.counted(id) : try await SpotifyPublicPage.read(kind: kind, id: id)
        } catch SpotifyImportError.notPublic {
            throw ImportError.pageChanged
        }
        guard !content.songs.isEmpty else { throw ImportError.empty }
        guard kind == "playlist" else {
            return try await finish(Page(content, mayBeTruncated: content.songs.count >= SpotifyPublicPage.most), service: "Spotify")
        }
        let sync = SpotifySync.shared, uri = "spotify:playlist:" + id
        // The page stops at 100 songs, the web player doesn't.
        if !content.isComplete, let whole = await sync.readPublic(uri), whole.isComplete { content = whole }
        try Task.checkCancellation()
        if let existing = sync.playlist(linkedTo: uri) ?? sync.unlinkedImport(named: content.name ?? "", of: content) {
            if sync.link(of: existing.id) == nil { sync.linkPublic(existing, uri: uri, content: content) }
            await sync.update(existing.id, with: content)
            let updated = Library.shared.playlist(existing.id) ?? existing
            return Outcome(playlist: updated, unmatched: updated.importReport?.pending.count ?? 0)
        }
        let outcome = try await finish(Page(content, mayBeTruncated: !content.isComplete), service: "Spotify")
        sync.linkPublic(outcome.playlist, uri: uri, content: content)
        return outcome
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
    /// The songs an earlier import already found are taken from the library, without asking for them again.
    /// `keepsAwake` false: nobody is waiting for it (`ImportResume`), so the screen goes off as usual.
    private func match(_ rows: [PlaylistImportSource.Row], keepsAwake: Bool = true) async -> [PlaylistImportMatch] {
        status = String(localized: "Ricerca su YouTube Music: \(0)/\(rows.count)")
        if keepsAwake { UIApplication.shared.isIdleTimerDisabled = true }
        let known = ImportKnownSongs(Library.shared.playlists.flatMap(\.tracks) + Library.shared.liked)
        return await ImportSearch.run(rows, lookUp: { wanted in
            // A file Seaglass wrote says which recording it is.
            if wanted.videoId != nil { return wanted }
            if let song = known.match(wanted) { return song }
            return try await InnerTube.shared.bestImportMatch(for: wanted)
        }) { done in
            status = String(localized: "Ricerca su YouTube Music: \(done)/\(rows.count)")
        }
    }

    /// Looks up again, all together, the songs still to review of an imported playlist that `wanted` takes.
    /// What is found goes into the playlist where it was in the original. Throws the refusal if YouTube
    /// Music is still refusing. Songs gone from a linked Spotify playlist are left alone.
    func searchAgain(_ playlistID: UUID, _ wanted: (PlaylistImportEntry) -> Bool) async throws {
        await ImportResume.shared.pause()
        defer { ImportResume.shared.goOn() }
        try await lookAgain(playlistID, wanted)
    }

    /// The same for the sync and for `ImportResume`, which can't wait for itself.
    func lookAgain(_ playlistID: UUID, keepsAwake: Bool = true, _ wanted: (PlaylistImportEntry) -> Bool) async throws {
        guard active == 0 else { throw ImportError.busy }
        guard let playlist = Library.shared.playlist(playlistID) else { return }
        let entries = SpotifySync.shared.searchable(in: playlist).filter(wanted)
        guard !entries.isEmpty else { return }
        begin()
        defer { end() }
        let matches = await match(entries.map { PlaylistImportSource.Row(track: $0.original) }, keepsAwake: keepsAwake)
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
        do {
            return try await list(from: text)
        } catch ImportError.unsupportedLink where SongLink.parse(text) != nil {
            throw ImportError.songLink
        }
    }

    private nonisolated static func list(from text: String) async throws -> Source {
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
        if host.hasSuffix("spotify.link") || host.hasSuffix("spoti.fi") { url = try await followed(url) }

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
            // A song's page lists no songs; an album's link that points at one of them is still the album's.
            if url.pathComponents.contains("song") { throw ImportError.unsupportedLink }
            return .appleMusic(url)
        }
        if finalHost.contains("youtube.com") || finalHost.contains("youtu.be"),
           let id = InnerTube.playlistID(from: url.absoluteString) {
            return .youTube(id)
        }
        throw ImportError.unsupportedLink
    }

    // MARK: Pages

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

    /// Where a short link leads.
    fileprivate nonisolated static func followed(_ url: URL) async throws -> URL {
        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        let (_, response) = try await URLSession.shared.data(for: request)
        return response.url ?? url
    }

    fileprivate nonisolated static func fetch(_ url: URL) async throws -> String {
        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("it-IT,it;q=0.9,en;q=0.8", forHTTPHeaderField: "Accept-Language")
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw ImportError.pageChanged }
        return String(decoding: data, as: UTF8.self)
    }

    /// The JSON inside the first `<script …>` tag whose attributes contain `marker`.
    fileprivate nonisolated static func scriptJSON(in html: String, after marker: String) -> Any? {
        guard let markerRange = html.range(of: marker),
              let open = html.range(of: ">", range: markerRange.upperBound..<html.endIndex),
              let close = html.range(of: "</script>", range: open.upperBound..<html.endIndex) else { return nil }
        return try? JSONSerialization.jsonObject(with: Data(html[open.upperBound..<close.lowerBound].utf8))
    }
}

/// A public playlist or album read from Spotify's own pages, without an account.
enum SpotifyPublicPage {
    /// The songs the embedded page lists at most.
    static let most = 100

    /// Its first songs, from the page Spotify makes to show it inside other sites. That page doesn't say how many
    /// there are. `SpotifyImportError.notPublic`: Spotify shows no such playlist without an account.
    static func read(kind: String, id: String) async throws -> SpotifyPlaylistContent {
        guard let url = URL(string: "https://open.spotify.com/embed/\(kind)/\(id)") else { throw ImportError.unsupportedLink }
        let html = try await PlaylistImporter.fetch(url)
        guard let json = PlaylistImporter.scriptJSON(in: html, after: #"id="__NEXT_DATA__""#) else { throw ImportError.pageChanged }
        guard let content = SpotifyParse.embed(json) else { throw SpotifyImportError.notPublic }
        return content
    }

    /// The same with the count its page gives, so that the sync can tell whether these are all.
    static func counted(_ id: String) async throws -> SpotifyPlaylistContent {
        guard let page = URL(string: "https://open.spotify.com/playlist/\(id)") else { throw ImportError.unsupportedLink }
        var content = try await read(kind: "playlist", id: id)
        // Past the first 100 the count changes nothing: the web player reads them all. An empty list is left to it too.
        guard !content.songs.isEmpty, content.songs.count < most else { return content }
        // Without its count the songs are still good for an import; the sync asks the web player.
        content.total = (try? await PlaylistImporter.fetch(page)).flatMap { SpotifyParse.songCount(in: $0) }
        return content
    }
}

extension SongLink {
    /// The song it points at. One of Spotify's or Apple Music's has no `videoId` yet: see `first(_:in:)`.
    func song() async throws -> Track {
        switch self {
        case .spotify(let id):
            guard let url = URL(string: "https://open.spotify.com/embed/track/\(id)") else { throw ImportError.unreadableSong }
            let html = try await Self.page(url)
            guard let song = Self.spotifySong(PlaylistImporter.scriptJSON(in: html, after: #"id="__NEXT_DATA__""#)) else {
                throw ImportError.unreadableSong
            }
            return song
        case .appleMusic(let id, let country):
            guard let url = URL(string: "https://itunes.apple.com/lookup?id=\(id)&country=\(country)") else { throw ImportError.unreadableSong }
            let answer = try await Self.page(url)
            guard let song = Self.appleSong(try? JSONSerialization.jsonObject(with: Data(answer.utf8))) else {
                throw ImportError.unreadableSong
            }
            return song
        case .youTube(let id):
            // The radio of a song starts with the song itself.
            guard let song = try await InnerTube.shared.radio(for: id).first(where: { $0.videoId == id }) else {
                throw ImportError.unreadableSong
            }
            return song
        case .short(let url):
            // Followed once: a short link that leads to another one, or to a playlist, isn't a song's.
            guard let link = SongLink.parse(try await PlaylistImporter.followed(url).absoluteString) else { throw ImportError.unreadableSong }
            if case .short = link { throw ImportError.unreadableSong }
            return try await link.song()
        }
    }

    /// A page that answers with an error is a song that can't be read, not a playlist.
    private static func page(_ url: URL) async throws -> String {
        do {
            return try await PlaylistImporter.fetch(url)
        } catch ImportError.pageChanged {
            throw ImportError.unreadableSong
        }
    }
}
