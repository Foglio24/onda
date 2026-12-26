import Foundation

/// Reading the user's own Spotify account (private playlists too, past the 100 songs of a public
/// link) through the web player's own queries ("pathfinder"). The public Web API refuses the web
/// player's token, so this talks to the player's endpoint, with the headers and the query hashes
/// the player itself sends (SpotifySession notes them from its traffic). Seaglass never sees the
/// password: the sign-in happens on Spotify's page. The Windows app does the same (spotify/SpotifyWeb.kt).

struct SpotifyPlaylist: Identifiable, Hashable {
    let uri: String
    let name: String
    let owner: String?
    let imageURL: URL?
    var id: String { uri }
}

/// A song as Spotify describes it: only what is needed to find it on YouTube Music.
struct SpotifySong {
    let title: String
    let artists: [String]
    let album: String?
    let durationSeconds: Double?
}

/// A playlist's songs; nil entries are rows Spotify can't play here (removed, local files, episodes).
struct SpotifyPlaylistContent {
    let name: String?
    let songs: [SpotifySong?]
    /// How many rows Spotify says the playlist has (nil: it didn't say). The sync only trusts a reading
    /// that has them all.
    var total: Int? = nil
    /// Keys (`SpotifyLink.key`) of the songs Spotify lists but can't play (see `SpotifyLink.rows`).
    var unplayable: Set<String> = []

    var isComplete: Bool { total == songs.count }
}

/// An album saved in the user's Spotify library.
struct SpotifyAlbum: Identifiable, Hashable {
    let uri: String
    let name: String
    let artists: [String]
    let imageURL: URL?
    var id: String { uri }
}

/// An artist the user follows on Spotify.
struct SpotifyArtist: Identifiable, Hashable {
    let uri: String
    let name: String
    let imageURL: URL?
    var id: String { uri }
}

/// A podcast the user follows on Spotify.
struct SpotifyShow: Identifiable, Hashable {
    let uri: String
    let name: String
    let publisher: String?
    let imageURL: URL?
    var id: String { uri }
}

/// Everything in the user's Spotify library, as its sidebar lists it.
struct SpotifyLibraryContents {
    var playlists: [SpotifyPlaylist] = []
    var albums: [SpotifyAlbum] = []
    var artists: [SpotifyArtist] = []
    var shows: [SpotifyShow] = []
    /// How many songs "Brani che ti piacciono" has (nil: the library didn't say).
    var likedCount: Int?
}

/// A page of the web player whose query Seaglass learns only when it needs it: the player sends that
/// query only when the page opens (see `SpotifySession.learn`).
enum SpotifyPage: Hashable {
    case likedSongs, home

    var address: String {
        switch self {
        case .likedSongs: return "https://open.spotify.com/collection/tracks"
        case .home: return "https://open.spotify.com/"
        }
    }

    /// Whether a query the player sent is this page's: "fetchLibraryTracks" for the liked songs,
    /// "home" for the Home (variants of the names included).
    func matches(_ name: String) -> Bool {
        switch self {
        case .likedSongs: return name.hasPrefix("fetchLibraryTracks")
        case .home: return name == "home" || name.hasPrefix("homeV") || name == "homeFeed"
        }
    }
}

/// Learns a page's query by opening it in the player (SpotifySession); a check gives them directly.
@MainActor
protocol SpotifyLearner: AnyObject {
    /// The queries the player sent once the page opened, the one with the page's known name first:
    /// reads only, to try in turn (the player's names change; the answer tells which one it was).
    func learn(_ page: SpotifyPage) async throws -> [PathfinderOperation]
}

enum SpotifyImportError: LocalizedError {
    case cancelled
    case unavailable
    case sessionExpired
    case noPlaylists
    /// A playlist imported with its link has no page any more.
    case notPublic
    /// Spotify refused or garbled an answer: which query, and how (shown, so a report says where it failed).
    case failed(String)

    var errorDescription: String? {
        switch self {
        case .cancelled: return String(localized: "Accesso a Spotify annullato.")
        case .unavailable, .sessionExpired:
            return String(localized: "Spotify non ha risposto correttamente. Riprova più tardi.")
        case .notPublic: return String(localized: "Spotify non mostra più questa playlist: forse è diventata privata o è stata eliminata. Qui resta com'è.")
        case .noPlaylists: return String(localized: "Non ci sono playlist nel tuo account Spotify.")
        case .failed(let detail): return String(localized: "Spotify non ha risposto correttamente (\(detail)). Riprova più tardi.")
        }
    }
}

/// One GraphQL query of the web player, as seen in its own traffic. The hash names the query on
/// Spotify's side and changes when the player is updated, so it is read from the live page every
/// time instead of being written here.
struct PathfinderOperation {
    let name: String
    let hash: String
    let url: String
    let variables: [String: Any]

    /// What the web player sent: its URL and a body (a POST) or the query in the URL (a GET).
    static func parse(url: String, body: String?) -> PathfinderOperation? {
        var name = "", variables: [String: Any]?, extensions: [String: Any]?
        if let body, let data = body.data(using: .utf8),
           let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            name = json["operationName"] as? String ?? ""
            variables = json["variables"] as? [String: Any]
            extensions = json["extensions"] as? [String: Any]
        } else if let components = URLComponents(string: url) {
            func object(_ key: String) -> [String: Any]? {
                components.queryItems?.first { $0.name == key }?.value
                    .flatMap { $0.data(using: .utf8) }
                    .flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
            }
            name = components.queryItems?.first { $0.name == "operationName" }?.value ?? ""
            variables = object("variables")
            extensions = object("extensions")
        }
        let hash = J.string(J.value(extensions, "persistedQuery", "sha256Hash")) ?? ""
        guard !name.isEmpty, !hash.isEmpty else { return nil }
        return PathfinderOperation(name: name, hash: hash, url: url.components(separatedBy: "?")[0],
                                   variables: variables ?? [:])
    }
}

struct SpotifyHTTPRequest {
    var method: String
    var url: URL
    var headers: [String: String]
    var body: String?
}

struct SpotifyHTTPResponse {
    var status: Int
    var retryAfter: Double?
    var body: String
}

/// How a request reaches Spotify: SpotifySession sends it from inside the signed-in web page, so it
/// is exactly what the player itself would send; a check feeds canned answers instead.
@MainActor
protocol SpotifyTransport: AnyObject {
    func send(_ request: SpotifyHTTPRequest) async throws -> SpotifyHTTPResponse
}

/// Reads the signed-in user's playlists with the queries the web player sent.
@MainActor
final class SpotifyWeb {
    private let transport: SpotifyTransport
    private let headers: [String: String]
    /// Nil for a reader without an account, which reads public playlists only.
    private let library: PathfinderOperation?
    private let playlist: PathfinderOperation?
    private weak var learner: SpotifyLearner?
    private var learned: [SpotifyPage: PathfinderOperation]

    private static let page = 100
    /// Spotify playlists stop at 10,000 songs; a guard against a loop if a total is wrong.
    private static let maxItems = 10_000

    init(transport: SpotifyTransport, headers: [String: String], library: PathfinderOperation?, playlist: PathfinderOperation?,
         learner: SpotifyLearner? = nil, learned: [SpotifyPage: PathfinderOperation] = [:]) {
        self.transport = transport
        self.headers = headers
        self.library = library
        self.playlist = playlist
        self.learner = learner
        self.learned = learned
    }

    /// A page's query: the one that worked before, else each one the player sent on the page, in turn,
    /// until `read` gets an answer from it. A 401 (the token expired) stops at once.
    private func usingPageQuery<T>(_ page: SpotifyPage, _ read: (PathfinderOperation) async throws -> T) async throws -> T {
        if let known = learned[page] { return try await read(known) }
        guard let learner else { throw SpotifyImportError.unavailable }
        let candidates = try await learner.learn(page)
        var lastError: Error = SpotifyImportError.failed("\(page): no query")
        for candidate in candidates {
            do {
                let result = try await read(candidate)
                learned[page] = candidate
                return result
            } catch SpotifyImportError.sessionExpired {
                throw SpotifyImportError.sessionExpired
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                lastError = error
            }
        }
        // What was tried and how the last one answered: enough to tell from a screenshot what to change.
        var detail = "\(page): tried " + candidates.map(\.name).joined(separator: ", ")
        if case .failed(let last)? = lastError as? SpotifyImportError { detail += " (\(last))" }
        throw SpotifyImportError.failed(detail)
    }

    func playlists() async throws -> [SpotifyPlaylist] {
        guard let library else { throw SpotifyImportError.unavailable }
        var found: [SpotifyPlaylist] = []
        var seen = Set<String>()
        var offset = 0
        while true {
            var variables = library.variables
            variables["offset"] = offset
            variables["limit"] = Self.page
            // Playlists inside folders only show up in a flattened list.
            if variables["flatten"] != nil { variables["flatten"] = true }
            let json = try await query(library, variables)
            for item in SpotifyParse.libraryPlaylists(json) where seen.insert(item.uri).inserted { found.append(item) }
            let total = SpotifyParse.libraryTotal(json)
            let items = SpotifyParse.libraryItemCount(json)
            offset += Self.page
            if items == 0 || total == nil || offset >= total! || offset >= Self.maxItems { break }
        }
        return found
    }

    /// Everything in the library: playlists (in folders too), albums, artists, podcasts and how many
    /// liked songs there are. The same query as `playlists()`, asked for every kind.
    func libraryItems() async throws -> SpotifyLibraryContents {
        do {
            return try await everyKind()
        } catch SpotifyImportError.failed(_) {
            // Spotify refused the library asked for every kind: what the page itself asks for (its
            // playlists), as the import read it before albums, artists and podcasts were added.
            var contents = SpotifyLibraryContents()
            contents.playlists = try await playlists()
            return contents
        }
    }

    private func everyKind() async throws -> SpotifyLibraryContents {
        guard let library else { throw SpotifyImportError.unavailable }
        var contents = SpotifyLibraryContents()
        var seen = Set<String>()
        var offset = 0
        while true {
            var variables = library.variables
            variables["offset"] = offset
            variables["limit"] = Self.page
            if variables["flatten"] != nil { variables["flatten"] = true }
            // The library page may have asked for playlists only.
            if variables["filters"] != nil { variables["filters"] = [String]() }
            let json: Any
            do {
                json = try await query(library, variables)
            } catch SpotifyImportError.failed(_) where offset > 0 {
                // A later page refused: what was read is kept.
                break
            }
            SpotifyParse.libraryContents(json, into: &contents, seen: &seen)
            let items = SpotifyParse.libraryItemCount(json)
            offset += Self.page
            guard let total = SpotifyParse.libraryTotal(json), items > 0, offset < total, offset < Self.maxItems else { break }
        }
        return contents
    }

    /// "Brani che ti piacciono", newest first, as a playlist's content (its count included, so the
    /// sync can tell a whole reading).
    func likedSongs() async throws -> SpotifyPlaylistContent {
        try await usingPageQuery(.likedSongs) { try await likedSongs(using: $0) }
    }

    private func likedSongs(using operation: PathfinderOperation) async throws -> SpotifyPlaylistContent {
        // A query for one playlist is the liked songs' only when it asks for them (their "collection").
        if let uri = operation.variables["uri"] as? String, !uri.contains(":collection") {
            throw SpotifyImportError.failed("\(operation.name): another playlist")
        }
        var songs: [SpotifySong?] = []
        var total: Int?
        while true {
            var variables = operation.variables
            variables["offset"] = songs.count
            variables["limit"] = Self.page
            let page = try SpotifyParse.likedPage(try await query(operation, variables))
            // Rows that are none of them songs: another list (the library's, a page's shelves).
            if songs.isEmpty, !page.songs.isEmpty, page.songs.allSatisfy({ $0 == nil }) {
                throw SpotifyImportError.failed("\(operation.name): no songs")
            }
            total = total ?? page.reportedTotal
            songs += page.songs
            // Spotify may give fewer than asked per page: the next one starts where this one ended.
            if page.songs.isEmpty || songs.count >= page.total || songs.count >= Self.maxItems { break }
        }
        return SpotifyPlaylistContent(name: nil, songs: songs, total: total)
    }

    /// The playlists Spotify made for the user that its Home shows (Discover Weekly, Release Radar,
    /// the Daily Mix…), whether or not they are in the library.
    func homePlaylists() async throws -> [SpotifyPlaylist] {
        try await usingPageQuery(.home) { operation in
            let found = SpotifyParse.madeForYou(try await query(operation, operation.variables))
            // Another of the page's queries (its header, its colours) answers without playlists.
            guard !found.isEmpty else { throw SpotifyImportError.failed("\(operation.name): no playlists") }
            return found
        }
    }

    /// A playlist's songs, or the liked songs (`SpotifyLink.likedURI`).
    func content(of uri: String) async throws -> SpotifyPlaylistContent {
        if uri == SpotifyLink.likedURI { return try await likedSongs() }
        guard let operation = playlist else { throw SpotifyImportError.unavailable }
        var songs: [SpotifySong?] = []
        var name: String?
        var total: Int?
        var offset = 0
        while true {
            var variables = operation.variables
            variables["uri"] = uri
            variables["offset"] = offset
            variables["limit"] = Self.page
            let page = try SpotifyParse.playlistPage(try await query(operation, variables))
            name = name ?? page.name
            total = total ?? page.reportedTotal
            songs += page.songs
            offset += Self.page
            if page.songs.isEmpty || offset >= page.total || offset >= Self.maxItems { break }
        }
        return SpotifyPlaylistContent(name: name, songs: songs, total: total)
    }

    private func query(_ operation: PathfinderOperation, _ variables: [String: Any]) async throws -> Any {
        let extensions: [String: Any] = ["persistedQuery": ["version": 1, "sha256Hash": operation.hash]]
        func text(_ value: Any) -> String {
            String(decoding: (try? JSONSerialization.data(withJSONObject: value, options: [.sortedKeys])) ?? Data(), as: UTF8.self)
        }
        var request: SpotifyHTTPRequest
        if operation.url.contains("/v1/") {
            // The older endpoint takes the query in the URL.
            var components = URLComponents(string: operation.url)
            components?.queryItems = [URLQueryItem(name: "operationName", value: operation.name),
                                      URLQueryItem(name: "variables", value: text(variables)),
                                      URLQueryItem(name: "extensions", value: text(extensions))]
            guard let url = components?.url else { throw SpotifyImportError.unavailable }
            request = SpotifyHTTPRequest(method: "GET", url: url, headers: headers, body: nil)
        } else {
            guard let url = URL(string: operation.url) else { throw SpotifyImportError.unavailable }
            let body: [String: Any] = ["variables": variables, "operationName": operation.name, "extensions": extensions]
            request = SpotifyHTTPRequest(method: "POST", url: url, headers: headers, body: text(body))
            request.headers["content-type"] = "application/json;charset=UTF-8"
        }
        for attempt in 0..<4 {
            let response = try await transport.send(request)
            switch response.status {
            case 401:
                throw SpotifyImportError.sessionExpired
            case 429 where attempt < 3:
                try await Task.sleep(nanoseconds: UInt64(min(max(response.retryAfter ?? 2, 1), 15) * 1_000_000_000))
            case 200..<300:
                guard let data = response.body.data(using: .utf8),
                      let json = try? JSONSerialization.jsonObject(with: data) else {
                    throw SpotifyImportError.failed("\(operation.name): unreadable answer")
                }
                let errors = J.array(J.value(json, "errors"))
                if !errors.isEmpty, J.value(json, "data") == nil || J.value(json, "data") is NSNull {
                    let message = J.string(J.value(errors, 0, "message")) ?? "error"
                    throw SpotifyImportError.failed("\(operation.name): \(message.prefix(80))")
                }
                return json
            default:
                throw SpotifyImportError.failed("\(operation.name): HTTP \(response.status)")
            }
        }
        throw SpotifyImportError.failed("\(operation.name): HTTP 429")
    }
}

/// Reading the web player's answers. The shapes follow what the player received when this was
/// written; they are read loosely (by `uri` and `__typename` wherever they sit) so a moved field
/// doesn't break the import.
enum SpotifyParse {
    struct Page {
        let name: String?
        let total: Int
        let songs: [SpotifySong?]
        /// The count Spotify gave (nil: none; `total` is then the page's own).
        var reportedTotal: Int? = nil
    }

    static func libraryPlaylists(_ json: Any?) -> [SpotifyPlaylist] {
        var found: [SpotifyPlaylist] = []
        var seen = Set<String>()
        J.walk(J.value(json, "data")) { node in
            guard let uri = node["uri"] as? String, uri.hasPrefix("spotify:playlist:"),
                  let name = node["name"] as? String, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                  seen.insert(uri).inserted else { return }
            found.append(SpotifyPlaylist(
                uri: uri,
                name: name,
                owner: J.string(J.value(node, "ownerV2", "data", "name")),
                imageURL: J.string(J.value(node, "images", "items", 0, "sources", 0, "url")).flatMap(URL.init(string:))))
        }
        return found
    }

    /// Adds a library page's items to `contents`: the playlists as `libraryPlaylists` finds them, and the
    /// albums, artists and podcasts listed in the library itself (not the ones its items mention).
    static func libraryContents(_ json: Any?, into contents: inout SpotifyLibraryContents, seen: inout Set<String>) {
        for playlist in libraryPlaylists(json) where seen.insert(playlist.uri).inserted { contents.playlists.append(playlist) }
        func trimmed(_ value: Any?) -> String? {
            guard let text = (value as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else { return nil }
            return text
        }
        func image(_ value: Any?) -> URL? { J.string(value).flatMap(URL.init(string:)) }
        for entry in J.array(J.value(json, "data", "me", "libraryV3", "items")) {
            guard let data = J.dict(J.value(entry, "item", "data")), let uri = data["uri"] as? String else { continue }
            if isLikedSongs(uri) {
                contents.likedCount = (data["count"] as? NSNumber)?.intValue ?? contents.likedCount
                continue
            }
            guard seen.insert(uri).inserted else { continue }
            if uri.hasPrefix("spotify:album:"), let name = trimmed(data["name"]) {
                let artists = J.array(J.value(data, "artists", "items")).compactMap { trimmed(J.value($0, "profile", "name")) }
                contents.albums.append(SpotifyAlbum(uri: uri, name: name, artists: artists,
                                                    imageURL: image(J.value(data, "coverArt", "sources", 0, "url"))))
            } else if uri.hasPrefix("spotify:artist:"), let name = trimmed(J.value(data, "profile", "name")) ?? trimmed(data["name"]) {
                contents.artists.append(SpotifyArtist(uri: uri, name: name,
                                                      imageURL: image(J.value(data, "visuals", "avatarImage", "sources", 0, "url"))))
            } else if uri.hasPrefix("spotify:show:"), let name = trimmed(data["name"]) {
                contents.shows.append(SpotifyShow(uri: uri, name: name, publisher: trimmed(J.value(data, "publisher", "name")),
                                                  imageURL: image(J.value(data, "coverArt", "sources", 0, "url"))))
            } else {
                seen.remove(uri)
            }
        }
    }

    /// The liked songs' place in the library ("spotify:user:…:collection").
    static func isLikedSongs(_ uri: String) -> Bool {
        uri == SpotifyLink.likedURI || (uri.hasPrefix("spotify:user:") && uri.hasSuffix(":collection"))
    }

    /// A page of the liked songs ("fetchLibraryTracks"): read where it was when this was written, else
    /// from the first list with a count.
    static func likedPage(_ json: Any?) throws -> Page {
        var tracks = J.dict(J.value(json, "data", "me", "library", "tracks"))
        if tracks == nil {
            J.walk(J.value(json, "data")) { node in
                if tracks == nil, node["items"] is [Any], node["totalCount"] is NSNumber { tracks = node }
            }
        }
        guard let tracks else { throw SpotifyImportError.failed("no list of songs in the answer") }
        let songs = J.array(tracks["items"]).map { item in
            song(J.dict(J.value(item, "track", "data")) ?? J.dict(J.value(item, "itemV2", "data")) ?? J.dict(J.value(item, "item", "data")))
        }
        let reported = (tracks["totalCount"] as? NSNumber)?.intValue
        return Page(name: nil, total: reported ?? songs.count, songs: songs, reportedTotal: reported)
    }

    /// The playlists Spotify made that its Home shows: owned by Spotify (or with the IDs of its own
    /// playlists, "37i9dQZ…"), in the Home's order, at most 40.
    static func madeForYou(_ json: Any?) -> [SpotifyPlaylist] {
        var found: [SpotifyPlaylist] = []
        var seen = Set<String>()
        J.walk(J.value(json, "data")) { node in
            guard let uri = node["uri"] as? String, uri.hasPrefix("spotify:playlist:"),
                  let name = (node["name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty else { return }
            let owner = J.string(J.value(node, "ownerV2", "data", "name"))
            guard owner == "Spotify" || uri.hasPrefix("spotify:playlist:37i9dQZ"), seen.insert(uri).inserted else { return }
            found.append(SpotifyPlaylist(
                uri: uri, name: name, owner: owner ?? "Spotify",
                imageURL: J.string(J.value(node, "images", "items", 0, "sources", 0, "url")).flatMap(URL.init(string:))))
        }
        return Array(found.prefix(40))
    }

    static func libraryTotal(_ json: Any?) -> Int? {
        (J.value(json, "data", "me", "libraryV3", "totalCount") as? NSNumber)?.intValue
    }

    static func libraryItemCount(_ json: Any?) -> Int {
        J.array(J.value(json, "data", "me", "libraryV3", "items")).count
    }

    static func playlistPage(_ json: Any?) throws -> Page {
        guard let playlist = J.dict(J.value(json, "data", "playlistV2")) else { throw SpotifyImportError.unavailable }
        let content = J.dict(J.value(playlist, "content"))
        // Private, deleted or not given ("NotFound", "GenericError"): not a playlist without songs.
        if content == nil, let type = playlist["__typename"] as? String, type != "Playlist" {
            throw SpotifyImportError.failed("playlistV2: \(type)")
        }
        let songs = J.array(content?["items"]).map { item in
            song(J.dict(J.value(item, "itemV2", "data")) ?? J.dict(J.value(item, "item", "data")))
        }
        let reported = (content?["totalCount"] as? NSNumber)?.intValue
        return Page(name: J.string(playlist["name"]), total: reported ?? songs.count, songs: songs, reportedTotal: reported)
    }

    /// The page Spotify makes to show a playlist or an album inside other sites: its first 100 songs, without an
    /// account and without saying how many there are. Nil when the page isn't a playlist (private, or deleted).
    static func embed(_ json: Any?) -> SpotifyPlaylistContent? {
        guard let entity = J.dict(J.value(json, "props", "pageProps", "state", "data", "entity")),
              let list = entity["trackList"] as? [Any] else { return nil }
        var unplayable = Set<String>()
        let songs = list.map { item -> SpotifySong? in
            let title = (J.string(J.value(item, "title")) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if let type = J.string(J.value(item, "entityType")), type != "track" { return nil }
            guard !title.isEmpty else { return nil }
            // "One,\u{a0}Two": between two artists the space is a no-break one; inside a name ("Name, The Second") it isn't.
            let artists = (J.string(J.value(item, "subtitle")) ?? "").components(separatedBy: ",\u{a0}")
            if (J.value(item, "isPlayable") as? Bool) == false { unplayable.insert(SpotifyLink.key(title: title, artists: artists)) }
            return SpotifySong(title: title, artists: artists, album: nil,
                               durationSeconds: (J.value(item, "duration") as? NSNumber).map { $0.doubleValue / 1000 })
        }
        return SpotifyPlaylistContent(name: J.string(entity["name"]), songs: songs, unplayable: unplayable)
    }

    /// How many songs a playlist's own page says it has.
    static func songCount(in html: String) -> Int? {
        guard let tag = html.range(of: #"<meta[^>]*music:song_count[^>]*>"#, options: .regularExpression),
              let count = html[tag].range(of: #"content="\d+""#, options: .regularExpression) else { return nil }
        return Int(html[tag][count].filter(\.isNumber))
    }

    static func song(_ data: [String: Any]?) -> SpotifySong? {
        guard let data else { return nil }
        if let type = data["__typename"] as? String, !type.isEmpty, type != "Track" { return nil }
        let title = (data["name"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return nil }
        let artists = J.array(J.value(data, "artists", "items")).compactMap { item -> String? in
            guard let name = J.string(J.value(item, "profile", "name")),
                  !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
            return name
        }
        let milliseconds = ((J.value(data, "trackDuration", "totalMilliseconds") ?? J.value(data, "duration", "totalMilliseconds"))
            as? NSNumber)?.doubleValue
        return SpotifySong(title: title, artists: artists, album: J.string(J.value(data, "albumOfTrack", "name")),
                           durationSeconds: milliseconds.map { $0 / 1000 })
    }
}

extension PlaylistImportSource {
    /// A Spotify playlist as the importer reads it; a song Spotify can't play here is reported, not looked up.
    static func spotify(name: String, content: SpotifyPlaylistContent) -> PlaylistImportSource {
        let rows = content.songs.enumerated().map { index, song -> Row in
            guard let song else {
                return Row(track: Track(videoId: nil, title: String(localized: "Brano non disponibile \(index + 1)"), artists: []),
                           issue: .unavailable)
            }
            return Row(track: Track(videoId: nil, title: song.title, artists: song.artists, album: song.album,
                                    duration: song.durationSeconds))
        }
        let fallback = content.name.flatMap { $0.isEmpty ? nil : $0 } ?? String(localized: "Playlist importata")
        return PlaylistImportSource(name: name.isEmpty ? fallback : name, rows: rows)
    }
}
