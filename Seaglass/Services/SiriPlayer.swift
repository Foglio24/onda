import Foundation

/// Finds what Siri was asked for (`SiriRequest`) and plays it. The app may have been started in the background
/// for it, with no window.
@MainActor
enum SiriPlayer {
    /// Something found, not playing yet.
    struct Found {
        let title: String
        let artist: String?
        let artwork: URL?
        let start: @MainActor () async -> Void
    }

    private static var player: PlayerController { .shared }
    private static var library: Library { .shared }

    static func play(_ request: SiriRequest) async throws {
        try await find(request).start()
    }

    static func find(_ request: SiriRequest) async throws -> Found {
        let playlists = PlaylistUsage.sorted(library.playlists).filter { !$0.tracks.isEmpty }
        let youTube = InnerTube.shared
        switch request.choice(playlists: playlists.map { ($0.id, $0.name) }, favourites: String(localized: "Preferiti")) {
        case .resume:
            guard let current = player.current else { return radio }
            return Found(title: current.title, artist: current.artist, artwork: current.artworkURL) {
                if !player.isPlaying { player.resume() }
                await QuickStart.started(within: patience)
            }
        case .favourites:
            guard let first = library.liked.first else { return radio }
            return Found(title: String(localized: "Preferiti"), artist: nil, artwork: first.artworkURL) { await QuickStart.favourites.play() }
        case .playlist(let id):
            guard let playlist = library.playlist(id) else { throw InnerTubeError.notFound }
            return list(playlist.name, playlist.tracks, playlist: id)
        case .song(let title, let artist):
            return try await song(title, by: artist)
        case .artist(let name):
            return try await self.artist(name)
        case .named(let name):
            if let found = try? await youTube.searchCatalog(name).artist(named: name), let page = try? await self.artist(found.title, id: found.id) { return page }
            return try await song(name, by: "")
        case .album(let words):
            guard let album = try await youTube.searchCatalog(words).albums.first else { throw InnerTubeError.notFound }
            let page = try await youTube.album(album.id)
            return try whole(list(page.title, page.tracks, artist: page.artist), of: page.tracks)
        case .list(let name):
            guard let found = try await youTube.searchPlaylists(name).first else { throw InnerTubeError.notFound }
            let page = try await youTube.playlist(id: found.id)
            return try whole(list(page.title ?? found.title, page.tracks), of: page.tracks)
        case .genre(let name):
            let tracks = try await Recommendations.moodTracks(queries: ["\(name) hits"])
            return try whole(list(name, tracks), of: tracks)
        }
    }

    /// Siri gives an app ten seconds: a song that takes longer goes on arriving.
    private static let patience: TimeInterval = 7

    private static var radio: Found {
        Found(title: String(localized: "Radio"), artist: nil, artwork: nil) { await QuickStart.radio.play() }
    }

    /// Followed by its radio, as from the search.
    private static func song(_ title: String, by artist: String) async throws -> Found {
        let results = try await InnerTube.shared.searchSongs(artist.isEmpty ? title : "\(artist) \(title)")
        let wanted = Track(videoId: nil, title: title, artists: [artist])
        guard let song = InnerTube.bestImportCandidate(in: results, wanted: wanted) ?? results.first else { throw InnerTubeError.notFound }
        return Found(title: song.title, artist: song.artist, artwork: song.artworkURL) {
            player.playRadio(from: song)
            await QuickStart.started(within: patience)
        }
    }

    private static func artist(_ name: String, id: String? = nil) async throws -> Found {
        let page = try await InnerTube.shared.artist(id: id, name: name)
        return try whole(list(page.name, page.topSongs), of: page.topSongs)
    }

    private static func list(_ title: String, _ tracks: [Track], artist: String? = nil, playlist: UUID? = nil) -> Found {
        Found(title: title, artist: artist, artwork: tracks.first?.artworkURL) {
            player.play(tracks, source: title, playlist: playlist)
            await QuickStart.started(within: patience)
        }
    }

    /// A page without songs isn't something to play.
    private static func whole(_ found: Found, of tracks: [Track]) throws -> Found {
        guard !tracks.isEmpty else { throw InnerTubeError.notFound }
        return found
    }
}
