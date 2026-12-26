import Foundation

// What the import and the sync need of the app, made small: the library in memory, no screen, and a Spotify web
// player that answers from the same made-up playlists as its pages.

enum Storage {
    static let support: URL = {
        let folder = FileManager.default.temporaryDirectory.appending(path: "spotify-sync-check-\(ProcessInfo.processInfo.processIdentifier)")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
    }()
    static let covers = support
}
struct PlaylistMix: Codable, Hashable {}
enum LaunchScene { static let isActive = false }
final class NetworkMonitor: @unchecked Sendable {
    static let shared = NetworkMonitor()
    var isOffline = false
}
@MainActor final class UIApplication {
    static let shared = UIApplication()
    var isIdleTimerDisabled = false
}

@MainActor final class Library {
    static let shared = Library()
    var playlists: [Playlist] = []
    var liked: [Track] = []

    func playlist(_ id: UUID) -> Playlist? { playlists.first { $0.id == id } }
    func createPlaylist(named name: String, tracks: [Track] = [], importReport: PlaylistImportReport? = nil) -> Playlist {
        var playlist = Playlist(id: UUID(), name: name, tracks: tracks.uniqued(), createdAt: .now)
        playlist.importReport = importReport
        playlists.insert(playlist, at: 0)
        return playlist
    }
    func change(_ id: UUID, _ change: (inout Playlist) -> Void) {
        guard let position = playlists.firstIndex(where: { $0.id == id }) else { return }
        change(&playlists[position])
    }
    func setTracks(_ tracks: [Track], in id: UUID) { change(id) { $0.tracks = tracks } }
    func setLiked(_ tracks: [Track]) { liked = tracks }
    func importIsWhole(_ id: UUID) { change(id) { $0.importReport?.isWhole() } }
    func settleImportedTracks(_ matches: [(UUID, PlaylistImportMatch)], in id: UUID) -> [PlaylistImportEntry] {
        var added = Set<UUID>()
        change(id) { playlist in
            guard var report = playlist.importReport else { return }
            for (entry, match) in matches where report.settle(entry, with: match, in: &playlist.tracks) { added.insert(entry) }
            playlist.importReport = report
        }
        return playlist(id)?.importReport?.entries.filter { added.contains($0.id) } ?? []
    }
}

/// A playlist on the made-up Spotify.
struct FakePlaylist {
    var name: String
    var songs: [(title: String, artists: [String])]
    var isPublic = true
    /// How many its page says it has (nil: as many as it has).
    var says: Int?
    /// The songs Spotify lists but can't play: in the page, not in the player.
    var unplayable: Set<String> = []
}

@MainActor final class SpotifySession: SpotifyTransport {
    static let shared = SpotifySession()
    var signedIn = false
    /// The web player answers (a page that doesn't load, else).
    var works = true
    var opened = 0

    func isSignedIn() async -> Bool { signedIn }
    func close() {}
    func connect(signIn: Bool = true, status: (String) -> Void) async throws -> SpotifyWeb {
        guard signedIn else { throw SpotifyImportError.cancelled }
        return try await connectToPublic("")
    }
    func connectToPublic(_ id: String) async throws -> SpotifyWeb {
        opened += 1
        guard works else { throw SpotifyImportError.failed("fetchPlaylist: not sent by the player") }
        let operation = PathfinderOperation(name: "fetchPlaylist", hash: "h", url: "https://api-partner.spotify.com/pathfinder/v2/query", variables: [:])
        return SpotifyWeb(transport: self, headers: [:], library: nil, playlist: operation)
    }
    func send(_ request: SpotifyHTTPRequest) async throws -> SpotifyHTTPResponse {
        let body = try JSONSerialization.jsonObject(with: Data((request.body ?? "{}").utf8)) as? [String: Any]
        let variables = body?["variables"] as? [String: Any] ?? [:]
        let id = (variables["uri"] as? String ?? "").components(separatedBy: ":").last ?? ""
        let answer: [String: Any]
        if let playlist = FakeNetwork.playlists[id], playlist.isPublic || signedIn {
            let songs = playlist.songs.filter { !playlist.unplayable.contains($0.title) }
            let offset = variables["offset"] as? Int ?? 0, limit = variables["limit"] as? Int ?? 25
            let items: [[String: Any]] = songs.dropFirst(offset).prefix(limit).map { song in
                ["itemV2": ["data": ["__typename": "Track", "name": song.title,
                                     "artists": ["items": song.artists.map { ["profile": ["name": $0]] }]]]]
            }
            answer = ["__typename": "Playlist", "name": playlist.name, "content": ["totalCount": songs.count, "items": items]]
        } else {
            answer = ["__typename": "NotFound", "message": "not found"]
        }
        let data = try JSONSerialization.data(withJSONObject: ["data": ["playlistV2": answer]])
        return SpotifyHTTPResponse(status: 200, retryAfter: nil, body: String(decoding: data, as: UTF8.self))
    }
}
