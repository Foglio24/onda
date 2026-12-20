import Foundation

/// "Importa dal tuo account YouTube": the playlists of the YouTube account linked on the account page,
/// copied into the library. The account service reads them with YouTube's official Data API, read-only:
/// nothing is ever written to YouTube. Free, as YouTube links are; offered once the service says it
/// can link YouTube accounts (`AccountService.youtubeEnabled`).
///
/// Each import is remembered on this device in youtube-links.json (the YouTube playlist, the Seaglass
/// playlist it went into and the songs it had). Imported again, a playlist gets only the songs added on
/// YouTube since, at the end (see `YouTubeAccountData.additions`). The record isn't synced: on another
/// device the same playlist imported again is a new playlist. Android does the same (YouTubeImport.kt).
@MainActor
enum YouTubeImport {
    typealias Item = YouTubeAccountData.Item
    typealias Problem = YouTubeAccountData.Problem

    /// The service gives 200 songs a call: up to 5,000 from one playlist.
    private static let maxCalls = 25

    static func playlists() async throws -> YouTubeAccountData.Listing {
        guard let listing = YouTubeAccountData.listing(from: try await request("v1/youtube/playlists")) else {
            throw Problem.unavailable
        }
        return listing
    }

    /// Every song of the playlist, 200 a call, up to 5,000.
    static func tracks(of id: String) async throws -> [Track] {
        var songs: [Track] = []
        var page: String?
        for _ in 0..<maxCalls {
            let query = page.map { [URLQueryItem(name: "page", value: $0)] } ?? []
            guard let result = YouTubeAccountData.page(from: try await request("v1/youtube/playlists/\(id)", query: query)) else {
                throw Problem.unavailable
            }
            songs += result.tracks
            guard let next = result.next else { break }
            page = next
        }
        return songs
    }

    /// A request to the account service. Its own limit (60 a minute for each account) is waited out,
    /// twice at most; everything else that goes wrong is a `Problem`.
    private static func request(_ path: String, query: [URLQueryItem] = []) async throws -> Data {
        var attempt = 0
        while true {
            do {
                return try await AccountService.shared.get(path, query: query)
            } catch let refusal as AccountService.ServiceRefusal {
                if refusal.code == "youtube_rate_limited", attempt < 2 {
                    attempt += 1
                    try await Task.sleep(for: .seconds(20))
                    continue
                }
                throw YouTubeAccountData.problem(status: refusal.status, code: refusal.code)
            }
        }
    }

    /// Copies `item` into the library, as `title`: a new playlist the first time, the songs added on
    /// YouTube since when it was imported before and its playlist is still in the library.
    static func importPlaylist(_ item: Item, title: String) async throws -> Playlist {
        let songs = try await tracks(of: item.id)
        var links = loadLinks()
        let library = Library.shared
        let playlist: Playlist
        var seen: Set<String> = []
        if let link = links[item.id], let existing = library.playlist(link.playlist) {
            let added = YouTubeAccountData.additions(to: existing.tracks, from: songs, seen: link.seen)
            if !added.isEmpty { library.appendTracks(added, to: existing.id) }
            playlist = library.playlist(existing.id) ?? existing
            seen = link.seen
        } else {
            var unique = Set<String>()
            playlist = library.createPlaylist(named: title, tracks: songs.filter { unique.insert($0.videoId ?? $0.id).inserted })
        }
        seen.formUnion(songs.compactMap(\.videoId))
        links[item.id] = YouTubeAccountData.Link(playlist: playlist.id, seen: seen)
        saveLinks(links)
        return playlist
    }

    /// The YouTube playlists imported before whose playlist is still in the library.
    static func imported() -> Set<String> {
        Set(loadLinks().filter { Library.shared.playlist($0.value.playlist) != nil }.keys)
    }

    // MARK: The record of imports

    private struct Record: Codable {
        var links: [String: YouTubeAccountData.Link]
    }

    private static var url: URL { Storage.support.appending(path: "youtube-links.json") }

    private static func loadLinks() -> [String: YouTubeAccountData.Link] {
        guard let data = try? Data(contentsOf: url), let record = try? JSONDecoder().decode(Record.self, from: data) else { return [:] }
        return record.links
    }

    private static func saveLinks(_ links: [String: YouTubeAccountData.Link]) {
        guard let data = try? JSONEncoder().encode(Record(links: links)) else { return }
        try? data.write(to: url, options: .atomic)
    }
}
