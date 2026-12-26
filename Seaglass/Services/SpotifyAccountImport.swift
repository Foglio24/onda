import Foundation
import UIKit

/// What the user ticked in the import sheet.
struct SpotifySelection {
    /// "Brani che ti piacciono", into Preferiti.
    var liked = false
    /// From the library, and the ones Spotify made for the user (its Home).
    var playlists: [SpotifyPlaylist] = []
    var albums: [SpotifyAlbum] = []
    var artists: [SpotifyArtist] = []
    var shows: [SpotifyShow] = []

    var count: Int { (liked ? 1 : 0) + playlists.count + albums.count + artists.count + shows.count }
    var isEmpty: Bool { count == 0 }
}

/// Copies what the user keeps in their Spotify account into Seaglass: playlists (private ones too, and
/// past the 100 songs of a public link), the liked songs into Preferiti, saved albums, followed artists
/// and podcasts. Every song is looked up on YouTube Music by PlaylistImporter, as for a link or a
/// file: the same rules, the same summary. Albums, artists and podcasts are found by name (see
/// `SpotifyMatch`). Nothing is written to Spotify.
@MainActor
final class SpotifyAccountImport: ObservableObject {
    static let shared = SpotifyAccountImport()

    /// What the import is doing right now, for the sheet.
    @Published private(set) var status: String?

    struct Result {
        let outcomes: [PlaylistImporter.Outcome]
        /// Why the import stopped before the end, if it did (what came before is kept).
        let stopped: String?
        /// One line for each other kind brought in ("Preferiti: 120 brani aggiunti", …).
        var notes: [String] = []
    }

    private var web: SpotifyWeb?

    /// Followed artists whose best-known songs are fetched for the recommendations: one more request
    /// each, so not for hundreds.
    private static let artistsWithSongs = 50

    private init() {}

    /// The user's library (signing in to Spotify first if needed).
    func library() async throws -> SpotifyLibraryContents {
        defer { status = nil }
        let reader = try await SpotifySession.shared.connect { status = $0 }
        web = reader
        let found = try await reader.libraryItems()
        guard !found.playlists.isEmpty || !found.albums.isEmpty || !found.artists.isEmpty || !found.shows.isEmpty
                || (found.likedCount ?? 0) > 0 else { throw SpotifyImportError.noPlaylists }
        return found
    }

    /// The playlists Spotify made for the user (Discover Weekly, the Daily Mix…), from its Home; empty
    /// when the Home can't be read. Asked once the library shows.
    func homePlaylists() async -> [SpotifyPlaylist] {
        (try? await withSession { try await $0.homePlaylists() }) ?? []
    }

    /// `keepInSync`: each playlist, and Preferiti for the liked songs, stays linked to Spotify (see
    /// `SpotifySync`). A Spotify playlist imported before, under the same name and not linked yet, here or on
    /// another device of the Seaglass account, is linked and brought up to date instead of copied again.
    func importSelection(_ selection: SpotifySelection, keepInSync: Bool) async throws -> Result {
        defer { status = nil }
        var outcomes: [PlaylistImporter.Outcome] = []
        var notes: [String] = []
        func stop(_ error: Error) throws -> Result {
            if error is CancellationError { throw error }
            if outcomes.isEmpty && notes.isEmpty { throw error }
            return Result(outcomes: outcomes, stopped: error.localizedDescription, notes: notes)
        }

        if selection.liked {
            status = String(localized: "Brani che ti piacciono")
            do {
                let added = try await importLiked(keepInSync: keepInSync)
                notes.append(String(localized: "Preferiti: \(added) brani aggiunti"))
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                // The rest is still brought in; the summary says what went wrong here.
                notes.append(String(localized: "Brani che ti piacciono: \(error.localizedDescription)"))
            }
        }

        for (index, playlist) in selection.playlists.enumerated() {
            try Task.checkCancellation()
            let label = String(localized: "Playlist \(index + 1) di \(selection.playlists.count): \(playlist.name)")
            status = label
            do {
                if let outcome = try await importPlaylist(playlist, label: label, keepInSync: keepInSync) { outcomes.append(outcome) }
            } catch {
                return try stop(error)
            }
        }

        if !selection.albums.isEmpty {
            let found = await importAlbums(selection.albums)
            notes.append(String(localized: "Album salvati: \(found) di \(selection.albums.count) trovati su YouTube Music"))
        }
        if !selection.artists.isEmpty {
            let found = await importArtists(selection.artists)
            notes.append(String(localized: "Artisti seguiti: \(found) di \(selection.artists.count) trovati su YouTube Music"))
        }
        if !selection.shows.isEmpty {
            let found = await importShows(selection.shows)
            notes.append(String(localized: "Podcast seguiti: \(found) di \(selection.shows.count) trovati su YouTube Music"))
        }
        try Task.checkCancellation()
        if outcomes.isEmpty && notes.isEmpty { throw ImportError.empty }
        // Why songs, albums or artists are missing, when it is YouTube Music that stopped answering.
        if let refusal = await ImportPace.shared.refusal { notes.append(refusal.localizedDescription) }
        return Result(outcomes: outcomes, stopped: nil, notes: notes)
    }

    // MARK: Songs

    /// The liked songs into Preferiti, through the sync's own merge (the first time, every song is new
    /// to it); returns how many songs Preferiti gained.
    private func importLiked(keepInSync: Bool) async throws -> Int {
        let content = try await withSession { try await $0.likedSongs() }
        status = String(localized: "Brani che ti piacciono")
        let sync = SpotifySync.shared
        let wasLinked = sync.link(of: SpotifySync.likedID) != nil
        sync.linkLiked()
        let change = await sync.update(SpotifySync.likedID, with: content)
        if !keepInSync && !wasLinked { sync.unlink(SpotifySync.likedID) }
        try Task.checkCancellation()
        return change.added
    }

    /// One playlist (nil: it was empty), with its Spotify picture as the cover when it was copied.
    private func importPlaylist(_ playlist: SpotifyPlaylist, label: String, keepInSync: Bool) async throws -> PlaylistImporter.Outcome? {
        let content = try await withSession { try await $0.content(of: playlist.uri) }
        // Signing in again may have changed the text meanwhile.
        status = label
        let sync = SpotifySync.shared
        if keepInSync, let existing = sync.unlinkedImport(named: playlist.name) {
            sync.link(existing.id, uri: playlist.uri, name: playlist.name, report: existing.importReport)
            return await update(existing, with: content)
        }
        if keepInSync, let existing = sync.unlinkedCopy(named: playlist.name, of: content) {
            sync.link(existing, uri: playlist.uri, name: playlist.name, content: content)
            return await update(existing, with: content)
        }
        let source = PlaylistImportSource.spotify(name: playlist.name, content: content)
        let outcome: PlaylistImporter.Outcome
        do {
            outcome = try await PlaylistImporter.shared.importPlaylist(from: source, service: "Spotify")
        } catch ImportError.empty {
            return nil
        }
        if keepInSync {
            sync.link(outcome.playlist.id, uri: playlist.uri, name: playlist.name, report: outcome.playlist.importReport)
        }
        await setCover(playlist.imageURL, for: outcome.playlist.id)
        return outcome
    }

    /// A playlist just linked, brought in step with Spotify.
    private func update(_ existing: Playlist, with content: SpotifyPlaylistContent) async -> PlaylistImporter.Outcome {
        await SpotifySync.shared.update(existing.id, with: content)
        let updated = Library.shared.playlist(existing.id) ?? existing
        return PlaylistImporter.Outcome(playlist: updated, unmatched: updated.importReport?.pending.count ?? 0)
    }

    /// "Collega a Spotify" on a playlist's page: this playlist, whatever its name, follows that one on
    /// Spotify from now on. The songs already in it stay.
    func link(_ playlistID: UUID, to playlist: SpotifyPlaylist) async throws -> Result {
        defer { status = nil }
        status = playlist.name
        let content = try await withSession { try await $0.content(of: playlist.uri) }
        status = playlist.name
        try Task.checkCancellation()
        guard let existing = Library.shared.playlist(playlistID) else { return Result(outcomes: [], stopped: nil) }
        SpotifySync.shared.link(existing, uri: playlist.uri, name: playlist.name, content: content)
        return Result(outcomes: [await update(existing, with: content)], stopped: nil)
    }

    /// A Spotify playlist's picture as the Seaglass playlist's cover: only from Spotify's image servers,
    /// and only when it is a picture (Library re-encodes it). Without one, the playlist keeps its usual
    /// cover of its songs.
    private func setCover(_ url: URL?, for id: UUID) async {
        guard let url, Self.isSpotifyImage(url),
              let image = await ImageCache.shared.image(for: url, pixels: 1200),
              let data = image.jpegData(compressionQuality: 0.9) else { return }
        Library.shared.setCover(data, for: id)
    }

    static func isSpotifyImage(_ url: URL) -> Bool {
        guard url.scheme == "https", let host = url.host?.lowercased() else { return false }
        return host == "scdn.co" || host.hasSuffix(".scdn.co") || host.hasSuffix(".spotifycdn.com")
    }

    // MARK: Albums, artists, podcasts

    /// Saves each album found on YouTube Music (see `SavedCatalog`); returns how many were found.
    private func importAlbums(_ albums: [SpotifyAlbum]) async -> Int {
        var found = 0
        for (index, album) in albums.enumerated() {
            guard !Task.isCancelled else { break }
            status = String(localized: "Album \(index + 1) di \(albums.count): \(album.name)")
            let query = ([album.name] + album.artists.prefix(1)).joined(separator: " ")
            guard let results = try? await ImportPace.shared.ask({ try await InnerTube.shared.searchCatalog(query) }) else { continue }
            let candidates = ([results.top].compactMap { $0 }.filter { $0.kind == .album } + results.albums)
            guard let position = SpotifyMatch.album(title: album.name, artists: album.artists,
                                                    candidates: candidates.map { (title: $0.title, subtitle: $0.subtitle) }) else { continue }
            let item = candidates[position]
            SavedCatalog.shared.save(album: SavedItem(id: item.id, title: item.title,
                                                      subtitle: album.artists.joined(separator: ", "),
                                                      artworkURL: item.artworkURL, savedAt: .now))
            found += 1
        }
        return found
    }

    /// Follows each artist found on YouTube Music, with a few of their best-known songs for the
    /// recommendations (for the first ones); returns how many were found.
    private func importArtists(_ artists: [SpotifyArtist]) async -> Int {
        var found = 0
        for (index, artist) in artists.enumerated() {
            guard !Task.isCancelled else { break }
            status = String(localized: "Artista \(index + 1) di \(artists.count): \(artist.name)")
            guard let results = try? await ImportPace.shared.ask({ try await InnerTube.shared.searchCatalog(artist.name) }) else { continue }
            let candidates = ([results.top].compactMap { $0 } + results.artists).filter(\.isArtist)
            guard let position = SpotifyMatch.name(artist.name, candidates: candidates.map(\.title)) else { continue }
            let item = candidates[position]
            var songs: [Track]?
            if found < Self.artistsWithSongs, let page = try? await ImportPace.shared.ask({ try await InnerTube.shared.artist(item.id) }) {
                songs = Array(page.topSongs.prefix(5))
            }
            SavedCatalog.shared.follow(artist: SavedItem(id: item.id, title: item.title, subtitle: "",
                                                         artworkURL: item.artworkURL, savedAt: .now, tracks: songs))
            found += 1
        }
        return found
    }

    /// Follows each podcast found on YouTube Music (see `PodcastLibrary`); returns how many were found.
    private func importShows(_ shows: [SpotifyShow]) async -> Int {
        var matched: [PodcastShow] = []
        for (index, show) in shows.enumerated() {
            guard !Task.isCancelled else { break }
            status = String(localized: "Podcast \(index + 1) di \(shows.count): \(show.name)")
            guard let results = try? await ImportPace.shared.ask({ try await InnerTube.shared.searchPodcasts(show.name) }),
                  let position = SpotifyMatch.name(show.name, candidates: results.map(\.title), allowContaining: true)
            else { continue }
            matched.append(results[position])
        }
        PodcastLibrary.shared.follow(matched)
        return matched.count
    }

    // MARK: Session

    /// The sheet is gone: the web player is stopped and the reader, which sends through it, is dropped.
    func end() {
        web = nil
        SpotifySession.shared.close()
    }

    func signOut() async {
        web = nil
        await SpotifySession.shared.signOut()
    }

    /// The token lasts about an hour: when it has expired, sign in again (the page is signed in already).
    private func withSession<T>(_ block: (SpotifyWeb) async throws -> T) async throws -> T {
        let current: SpotifyWeb
        if let web { current = web } else {
            current = try await SpotifySession.shared.connect { status = $0 }
            web = current
        }
        do {
            return try await block(current)
        } catch SpotifyImportError.sessionExpired {
            let fresh = try await SpotifySession.shared.connect { status = $0 }
            web = fresh
            return try await block(fresh)
        }
    }
}
