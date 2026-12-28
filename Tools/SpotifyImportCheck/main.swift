import Foundation

// Playlist.swift uses these app services for cover art and mixes; the checks need neither.
enum Storage { static let covers = URL(fileURLWithPath: "/tmp") }
struct PlaylistMix: Codable, Hashable {}

var failures = 0
func expect(_ value: @autoclosure () -> Bool, _ message: String) {
    if value() { print("ok   \(message)") }
    else { failures += 1; print("FAIL \(message)") }
}
func json(_ text: String) -> Any { try! JSONSerialization.jsonObject(with: Data(text.utf8)) }

// What the web player answers with ("libraryV3" and "fetchPlaylist"), trimmed to what the import reads.
let library = json("""
{"data":{"me":{"libraryV3":{"__typename":"LibraryPage","totalCount":3,"items":[
  {"item":{"data":{"__typename":"Playlist","uri":"spotify:playlist:AAA","name":"Estate",
    "ownerV2":{"data":{"name":"Luca"}},
    "images":{"items":[{"sources":[{"url":"https://i.scdn.co/image/a"}]}]}}}},
  {"item":{"data":{"__typename":"Album","uri":"spotify:album:BBB","name":"Un album"}}},
  {"item":{"data":{"__typename":"Folder","uri":"spotify:user:x:folder:1","name":"Cartella",
    "playlists":[{"data":{"__typename":"Playlist","uri":"spotify:playlist:CCC","name":"Dentro la cartella"}}]}}}
]}}}}
""")
let playlistPage = json("""
{"data":{"playlistV2":{"__typename":"Playlist","name":"Estate","content":{"totalCount":250,"items":[
  {"itemV2":{"data":{"__typename":"Track","name":"Bohemian Rhapsody - Remastered 2011",
    "artists":{"items":[{"profile":{"name":"Queen"}}]},
    "albumOfTrack":{"name":"A Night at the Opera"},
    "trackDuration":{"totalMilliseconds":354320}}}},
  {"itemV2":{"data":{"__typename":"NotFound"}}},
  {"itemV2":{"data":{"__typename":"Episode","name":"Un podcast"}}}
]}}}}
""")

let playlists = SpotifyParse.libraryPlaylists(library)
expect(playlists.map(\.uri) == ["spotify:playlist:AAA", "spotify:playlist:CCC"], "playlists come from the library, folders included, albums left out")
expect(playlists.first?.owner == "Luca" && playlists.first?.imageURL?.absoluteString == "https://i.scdn.co/image/a", "owner and cover are read")
expect(SpotifyParse.libraryTotal(library) == 3 && SpotifyParse.libraryItemCount(library) == 3, "total and page size are read")

let page = try SpotifyParse.playlistPage(playlistPage)
expect(page.name == "Estate" && page.total == 250 && page.songs.count == 3, "a playlist page keeps every row")
expect(page.songs[0]?.title == "Bohemian Rhapsody - Remastered 2011" && page.songs[0]?.artists == ["Queen"]
       && page.songs[0]?.album == "A Night at the Opera" && abs((page.songs[0]?.durationSeconds ?? 0) - 354.32) < 0.001,
       "a song is read with artist, album and duration")
expect(page.songs[1] == nil && page.songs[2] == nil, "an unavailable row and an episode stay as gaps")
expect((try? SpotifyParse.playlistPage(json(#"{"data":{}}"#))) == nil, "an answer without a playlist is refused")

let source = PlaylistImportSource.spotify(name: "", content: SpotifyPlaylistContent(
    name: "Estate", songs: [SpotifySong(title: "Song", artists: ["A", "B"], album: "Album", durationSeconds: 200), nil]))
expect(source.name == "Estate" && source.rows.count == 2 && source.rows[0].track.title == "Song"
       && source.rows[0].track.primaryArtist == "A" && source.rows[1].issue == .unavailable, "a playlist becomes import rows, unavailable songs reported")
expect(PlaylistImportSource.spotify(name: "Mia", content: SpotifyPlaylistContent(name: "Estate", songs: [])).name == "Mia", "the chosen name wins")

// The whole library: albums, artists and podcasts beside the playlists, and the liked songs' count.
let fullLibrary = json("""
{"data":{"me":{"libraryV3":{"totalCount":6,"items":[
  {"item":{"data":{"__typename":"PseudoPlaylist","uri":"spotify:user:luca:collection","name":"Brani che ti piacciono","count":321}}},
  {"item":{"data":{"__typename":"Playlist","uri":"spotify:playlist:AAA","name":"Estate"}}},
  {"item":{"data":{"__typename":"Album","uri":"spotify:album:BBB","name":" Random Access Memories ",
    "artists":{"items":[{"uri":"spotify:artist:DP","profile":{"name":"Daft Punk"}}]},
    "coverArt":{"sources":[{"url":"https://i.scdn.co/image/album"}]}}}},
  {"item":{"data":{"__typename":"Artist","uri":"spotify:artist:CCC","profile":{"name":"Måneskin"},
    "visuals":{"avatarImage":{"sources":[{"url":"https://i.scdn.co/image/artist"}]}}}}},
  {"item":{"data":{"__typename":"Podcast","uri":"spotify:show:DDD","name":"Il podcast","publisher":{"name":"Editore"}}}},
  {"item":{"data":{"__typename":"Album","uri":"spotify:album:EEE","name":""}}}
]}}}}
""")
var contents = SpotifyLibraryContents()
var seenItems = Set<String>()
SpotifyParse.libraryContents(fullLibrary, into: &contents, seen: &seenItems)
expect(contents.playlists.map(\.uri) == ["spotify:playlist:AAA"], "the library's playlists are kept")
expect(contents.albums.map(\.name) == ["Random Access Memories"] && contents.albums.first?.artists == ["Daft Punk"]
       && contents.albums.first?.imageURL?.absoluteString == "https://i.scdn.co/image/album", "a saved album is read with its artists and cover")
expect(contents.artists.map(\.name) == ["Måneskin"], "a followed artist is read, not the artists an album mentions")
expect(contents.shows.first?.name == "Il podcast" && contents.shows.first?.publisher == "Editore", "a followed podcast is read")
expect(contents.likedCount == 321, "the liked songs' count is read")
SpotifyParse.libraryContents(fullLibrary, into: &contents, seen: &seenItems)
expect(contents.albums.count == 1 && contents.artists.count == 1, "an item on two pages is kept once")

// The liked songs ("fetchLibraryTracks").
let likedPage = try SpotifyParse.likedPage(json("""
{"data":{"me":{"library":{"tracks":{"totalCount":2,"items":[
  {"track":{"_uri":"spotify:track:1","data":{"__typename":"Track","name":"Zitti e buoni",
    "artists":{"items":[{"profile":{"name":"Måneskin"}}]},"albumOfTrack":{"name":"Teatro d'ira"},
    "duration":{"totalMilliseconds":194000}}}},
  {"track":{"_uri":"spotify:local:x","data":{"__typename":"LocalTrack"}}}
]}}}}}
"""))
expect(likedPage.total == 2 && likedPage.reportedTotal == 2 && likedPage.songs.count == 2, "a liked songs page keeps every row and its count")
expect(likedPage.songs[0]?.title == "Zitti e buoni" && likedPage.songs[0]?.artists == ["Måneskin"]
       && abs((likedPage.songs[0]?.durationSeconds ?? 0) - 194) < 0.001 && likedPage.songs[1] == nil,
       "a liked song is read with its duration; a local file stays a gap")
let movedLiked = try? SpotifyParse.likedPage(json(#"{"data":{"me":{"libraryV2":{"saved":{"totalCount":1,"items":[{"track":{"data":{"name":"X","artists":{"items":[]}}}}]}}}}}"#))
expect(movedLiked?.songs.count == 1 && movedLiked?.reportedTotal == 1, "a liked songs list that moved is still found by its count")
expect((try? SpotifyParse.likedPage(json(#"{"data":{}}"#))) == nil, "an answer without liked songs is refused")

// The Home: the playlists Spotify made for the user.
let home = SpotifyParse.madeForYou(json("""
{"data":{"home":{"sectionContainer":{"sections":{"items":[
  {"data":{"title":{"text":"Fatti per Luca"}},"sectionItems":{"items":[
    {"content":{"data":{"__typename":"Playlist","uri":"spotify:playlist:37i9dQZEVXcDW","name":"Discover Weekly",
      "ownerV2":{"data":{"name":"Spotify"}}}}},
    {"content":{"data":{"__typename":"Playlist","uri":"spotify:playlist:37i9dQZF1E1","name":"Daily Mix 1"}}},
    {"content":{"data":{"__typename":"Playlist","uri":"spotify:playlist:USER1","name":"Di un amico",
      "ownerV2":{"data":{"name":"Marco"}}}}},
    {"content":{"data":{"__typename":"Album","uri":"spotify:album:X","name":"Un album"}}}
  ]}}
]}}}}}
"""))
expect(home.map(\.name).sorted() == ["Daily Mix 1", "Discover Weekly"], "the Home's playlists made by Spotify are found, others left out")

// The queries the web player sent: a POST with a body, or a GET with the query in the URL.
let post = PathfinderOperation.parse(url: "https://api-partner.spotify.com/pathfinder/v2/query",
    body: #"{"operationName":"libraryV3","variables":{"filters":[],"limit":50},"extensions":{"persistedQuery":{"version":1,"sha256Hash":"abc123"}}}"#)
expect(post?.name == "libraryV3" && post?.hash == "abc123" && post?.url.hasSuffix("/pathfinder/v2/query") == true
       && (post?.variables["limit"] as? Int) == 50, "a POST query is read")
let ext = #"{"persistedQuery":{"version":1,"sha256Hash":"def456"}}"#.addingPercentEncoding(withAllowedCharacters: .alphanumerics)!
let vars = #"{"uri":"spotify:playlist:AAA"}"#.addingPercentEncoding(withAllowedCharacters: .alphanumerics)!
let get = PathfinderOperation.parse(url: "https://api-partner.spotify.com/pathfinder/v1/query?operationName=fetchPlaylist&variables=\(vars)&extensions=\(ext)", body: nil)
expect(get?.name == "fetchPlaylist" && get?.hash == "def456" && get?.url == "https://api-partner.spotify.com/pathfinder/v1/query"
       && (get?.variables["uri"] as? String) == "spotify:playlist:AAA", "a GET query is read from its URL")
expect(PathfinderOperation.parse(url: "https://x/pathfinder/v2/query", body: #"{"operationName":"x"}"#) == nil, "a query without a hash is not kept")

// The reader: pages through the library and a playlist, retries a 429, says when the token expired.
@MainActor final class FakeTransport: SpotifyTransport {
    var requests: [SpotifyHTTPRequest] = []
    var answers: [SpotifyHTTPResponse] = []
    func send(_ request: SpotifyHTTPRequest) async throws -> SpotifyHTTPResponse {
        requests.append(request)
        return answers.isEmpty ? SpotifyHTTPResponse(status: 500, retryAfter: nil, body: "") : answers.removeFirst()
    }
}
@MainActor final class FakeLearner: SpotifyLearner {
    var candidates: [PathfinderOperation] = []
    func learn(_ page: SpotifyPage) async throws -> [PathfinderOperation] { candidates }
}
func text(_ value: Any) -> String { String(decoding: try! JSONSerialization.data(withJSONObject: value), as: UTF8.self) }
func libraryPage(total: Int, uris: [String]) -> String {
    text(["data": ["me": ["libraryV3": ["totalCount": total, "items": uris.map { uri in
        ["item": ["data": ["__typename": "Playlist", "uri": uri, "name": "N " + uri]]] }]]]])
}

@MainActor func readerChecks() async {
    let transport = FakeTransport()
    let library = PathfinderOperation(name: "libraryV3", hash: "h1", url: "https://api-partner.spotify.com/pathfinder/v2/query",
                                      variables: ["flatten": false, "limit": 50])
    let reader = SpotifyWeb(transport: transport, headers: ["authorization": "Bearer t"], library: library, playlist: nil)
    let first = (0..<100).map { "spotify:playlist:P\($0)" }
    transport.answers = [
        SpotifyHTTPResponse(status: 429, retryAfter: 1, body: ""),
        SpotifyHTTPResponse(status: 200, retryAfter: nil, body: libraryPage(total: 130, uris: first)),
        SpotifyHTTPResponse(status: 200, retryAfter: nil, body: libraryPage(total: 130, uris: (100..<130).map { "spotify:playlist:P\($0)" })),
    ]
    let all = (try? await reader.playlists()) ?? []
    expect(all.count == 130, "the library is read page after page (and a 429 is retried)")
    expect(transport.requests.count == 3 && transport.requests.allSatisfy { $0.method == "POST" && $0.headers["authorization"] == "Bearer t" },
           "every request carries the player's headers")
    let body = (json(transport.requests[2].body ?? "{}") as? [String: Any]) ?? [:]
    let variables = body["variables"] as? [String: Any]
    expect((variables?["offset"] as? Int) == 100 && (variables?["limit"] as? Int) == 100 && (variables?["flatten"] as? Bool) == true,
           "the second page asks from 100, and folders are flattened")
    expect(((body["extensions"] as? [String: Any])?["persistedQuery"] as? [String: Any])?["sha256Hash"] as? String == "h1", "the query's hash is sent")
    expect(transport.requests[0].headers["content-type"] == "application/json;charset=UTF-8", "a POST says it is JSON")

    transport.answers = [SpotifyHTTPResponse(status: 401, retryAfter: nil, body: "")]
    var expired = false
    do { _ = try await reader.playlists() } catch SpotifyImportError.sessionExpired { expired = true } catch {}
    expect(expired, "a 401 means the session expired")

    let playlistOperation = PathfinderOperation(name: "fetchPlaylist", hash: "h2",
                                                url: "https://api-partner.spotify.com/pathfinder/v1/query", variables: ["limit": 25])
    let withPlaylist = SpotifyWeb(transport: transport, headers: [:], library: library, playlist: playlistOperation)
    func songs(_ range: Range<Int>, total: Int) -> String {
        text(["data": ["playlistV2": ["name": "Estate", "content": ["totalCount": total, "items": range.map { n in
            ["itemV2": ["data": ["__typename": "Track", "name": "Song \(n)", "artists": ["items": [["profile": ["name": "A"]]]]]]] }]]]])
    }
    transport.requests = []
    transport.answers = [SpotifyHTTPResponse(status: 200, retryAfter: nil, body: songs(0..<100, total: 120)),
                         SpotifyHTTPResponse(status: 200, retryAfter: nil, body: songs(100..<120, total: 120))]
    let content = try? await withPlaylist.content(of: "spotify:playlist:AAA")
    expect(content?.songs.count == 120 && content?.name == "Estate", "a playlist past 100 songs is read whole")
    expect(content?.total == 120 && content?.isComplete == true, "Spotify's own count says the reading is whole")
    expect(transport.requests.allSatisfy { $0.method == "GET" && $0.url.query?.contains("operationName=fetchPlaylist") == true },
           "the older endpoint is asked with the query in the URL")
    let sentQuery = transport.requests.first?.url.query?.removingPercentEncoding ?? ""
    expect(sentQuery.contains(#""uri":"spotify:playlist:AAA""#) && sentQuery.contains(#""offset":0"#), "the playlist's address goes in the query")

    // The whole library, every kind asked for even when the library page asked for playlists only.
    let filtered = PathfinderOperation(name: "libraryV3", hash: "h1", url: "https://api-partner.spotify.com/pathfinder/v2/query",
                                       variables: ["filters": ["Playlists"], "limit": 50])
    let everything = SpotifyWeb(transport: transport, headers: [:], library: filtered, playlist: nil)
    transport.requests = []
    transport.answers = [SpotifyHTTPResponse(status: 200, retryAfter: nil, body: text(fullLibrary))]
    let items = try? await everything.libraryItems()
    let sentFilters = ((json(transport.requests.first?.body ?? "{}") as? [String: Any])?["variables"] as? [String: Any])?["filters"] as? [Any]
    expect(items?.albums.count == 1 && items?.artists.count == 1 && items?.shows.count == 1 && items?.likedCount == 321,
           "the library is read with every kind")
    expect(sentFilters?.isEmpty == true && transport.requests.count == 1, "no filter is sent, and one page of six is the end")

    // Spotify refuses the library asked for every kind: the page's own query (its playlists) is read instead.
    transport.requests = []
    transport.answers = [SpotifyHTTPResponse(status: 400, retryAfter: nil, body: #"{"errors":[{"message":"bad filters"}]}"#),
                         SpotifyHTTPResponse(status: 200, retryAfter: nil, body: libraryPage(total: 2, uris: ["spotify:playlist:X", "spotify:playlist:Y"]))]
    let fallback = try? await everything.libraryItems()
    let fallbackFilters = ((json(transport.requests.last?.body ?? "{}") as? [String: Any])?["variables"] as? [String: Any])?["filters"] as? [String]
    expect(fallback?.playlists.count == 2 && fallback?.albums.isEmpty == true && fallbackFilters == ["Playlists"],
           "when the whole library is refused, the playlists are read as the page asks for them")
    // An error says which query failed and how.
    transport.answers = [SpotifyHTTPResponse(status: 500, retryAfter: nil, body: ""), SpotifyHTTPResponse(status: 500, retryAfter: nil, body: "")]
    var detail = ""
    do { _ = try await everything.libraryItems() } catch { detail = error.localizedDescription }
    expect(detail.contains("libraryV3") && detail.contains("HTTP 500"), "the error names the query and the answer (\(detail))")
    transport.answers = [SpotifyHTTPResponse(status: 200, retryAfter: nil, body: #"{"errors":[{"message":"PersistedQueryNotFound"}],"data":null}"#)]
    detail = ""
    do { _ = try await reader.playlists() } catch { detail = error.localizedDescription }
    expect(detail.contains("PersistedQueryNotFound"), "Spotify's own error message is shown (\(detail))")

    // The liked songs, with the query the player sends on its own page; pages shorter than asked.
    let likedOperation = PathfinderOperation(name: "fetchLibraryTracks", hash: "h3",
                                             url: "https://api-partner.spotify.com/pathfinder/v2/query", variables: ["limit": 50])
    let liked = SpotifyWeb(transport: transport, headers: [:], library: library, playlist: nil, learned: [.likedSongs: likedOperation])
    func likedSongs(_ range: Range<Int>, total: Int) -> String {
        text(["data": ["me": ["library": ["tracks": ["totalCount": total, "items": range.map { n in
            ["track": ["data": ["__typename": "Track", "name": "Liked \(n)", "artists": ["items": [["profile": ["name": "A"]]]]]]] }]]]]])
    }
    transport.requests = []
    transport.answers = [SpotifyHTTPResponse(status: 200, retryAfter: nil, body: likedSongs(0..<50, total: 70)),
                         SpotifyHTTPResponse(status: 200, retryAfter: nil, body: likedSongs(50..<70, total: 70))]
    let likedContent = try? await liked.content(of: SpotifyLink.likedURI)
    let secondOffset = ((json(transport.requests.last?.body ?? "{}") as? [String: Any])?["variables"] as? [String: Any])?["offset"] as? Int
    expect(likedContent?.songs.count == 70 && likedContent?.isComplete == true, "the liked songs are read whole through their link")
    expect(secondOffset == 50, "the next page starts where a short page ended")
    var unlearned = false
    do { _ = try await SpotifyWeb(transport: transport, headers: [:], library: library, playlist: nil).likedSongs() }
    catch SpotifyImportError.unavailable { unlearned = true } catch {}
    expect(unlearned, "without the player's query the liked songs can't be read")

    // The player renamed its query: each one the liked songs' page sent is tried in turn. One that
    // answers with something other than songs, or asks for another playlist, is passed over.
    let learner = FakeLearner()
    let url = "https://api-partner.spotify.com/pathfinder/v2/query"
    learner.candidates = [
        PathfinderOperation(name: "fetchPlaylist", hash: "p", url: url, variables: ["uri": "spotify:playlist:OTHER"]),
        PathfinderOperation(name: "fetchLibraryShelves", hash: "s", url: url, variables: [:]),
        PathfinderOperation(name: "fetchSavedTracksV2", hash: "t", url: url, variables: [:]),
    ]
    let renamed = SpotifyWeb(transport: transport, headers: [:], library: library, playlist: nil, learner: learner)
    transport.requests = []
    transport.answers = [SpotifyHTTPResponse(status: 200, retryAfter: nil, body: text(fullLibrary)),
                         SpotifyHTTPResponse(status: 200, retryAfter: nil, body: likedSongs(0..<3, total: 3))]
    let renamedContent = try? await renamed.likedSongs()
    expect(renamedContent?.songs.count == 3 && renamedContent?.isComplete == true,
           "the liked songs are read with whichever query of their page answers with songs")
    expect(transport.requests.count == 2, "another playlist's query isn't even asked; the library's list is passed over")
    transport.requests = []
    transport.answers = [SpotifyHTTPResponse(status: 200, retryAfter: nil, body: likedSongs(0..<1, total: 1))]
    _ = try? await renamed.likedSongs()
    expect(transport.requests.first?.body?.contains("fetchSavedTracksV2") == true, "the query that worked is used again")
    let none = FakeLearner()
    none.candidates = [PathfinderOperation(name: "fetchLibraryShelves", hash: "s", url: url, variables: [:])]
    var tried = ""
    transport.answers = [SpotifyHTTPResponse(status: 200, retryAfter: nil, body: text(fullLibrary))]
    do { _ = try await SpotifyWeb(transport: transport, headers: [:], library: library, playlist: nil, learner: none).likedSongs() }
    catch { tried = error.localizedDescription }
    expect(tried.contains("fetchLibraryShelves") && tried.contains("no songs"), "the error says what was tried and how it answered (\(tried))")

    let without = SpotifyWeb(transport: transport, headers: [:], library: library, playlist: nil)
    var missing = false
    do { _ = try await without.content(of: "spotify:playlist:AAA") } catch SpotifyImportError.unavailable { missing = true } catch {}
    expect(missing, "a playlist can't be read before the player has asked for one")
}

await readerChecks()

// MARK: A public playlist's pages, read without an account (SpotifyParse.embed, songCount)

func embed(_ rows: [[String: Any]], name: String = "Estate") -> Any {
    ["props": ["pageProps": ["state": ["data": ["entity": ["name": name, "trackList": rows]]]]]]
}
do {
    // Spotify writes a no-break space after the commas.
    let page = SpotifyParse.embed(embed([
        ["title": "Duet", "subtitle": "A,\u{a0}B", "duration": 200_000, "entityType": "track", "isPlayable": true],
        ["title": "Gone", "subtitle": "C", "duration": 100_000, "entityType": "track", "isPlayable": false],
        ["title": " ", "subtitle": "D"],
        ["title": "Episode", "subtitle": "Show", "entityType": "episode"],
        ["title": "Solo", "subtitle": "Name, The Second,\u{a0}E"],
    ]))
    expect(page?.songs.last??.artists == ["Name, The Second", "E"], "a comma in an artist's name doesn't make two of it")
    expect(page?.name == "Estate" && page?.songs.count == 5, "the embedded page gives the name and a row per song")
    expect(page?.songs.first??.artists == ["A", "B"] && page?.songs.first??.durationSeconds == 200, "the artists are told apart")
    expect(page?.songs[1]?.title == "Gone" && page?.songs[2] == nil && page?.songs[3] == nil, "a row without a title, or that isn't a song, has none")
    expect(page?.unplayable == ["gone|c"], "a song Spotify can't play is looked up, but isn't counted as Spotify's")
    expect(page?.isComplete == false, "the page doesn't say how many songs there are: alone it isn't whole")
    expect(SpotifyLink.key(title: "Duet", artists: page?.songs.first??.artists ?? []) == SpotifyLink.key(title: "Duet", artists: ["A", "B"]),
           "and the songs have the same key as in the player")
    // What Spotify answers for a private playlist, or one that isn't there: a page without a list.
    expect(SpotifyParse.embed(["props": ["pageProps": ["status": 500, "title": "Page not available"]]]) == nil, "a page that isn't a playlist isn't an empty one")
    expect(SpotifyParse.songCount(in: #"<head><meta property="og:title" content="x"/><meta name="music:song_count" content="150"/>"#) == 150,
           "the playlist's page says how many songs it has")
    expect(SpotifyParse.songCount(in: "<meta name=\"description\" content=\"150\"/>") == nil, "and nothing is made up when it doesn't")
}
do {
    let missing: Any = ["data": ["playlistV2": ["__typename": "GenericError", "message": "Failed to fetch playlist"]]]
    let gone: Any = ["data": ["playlistV2": ["__typename": "NotFound", "message": "not found"]]]
    expect((try? SpotifyParse.playlistPage(missing)) == nil && (try? SpotifyParse.playlistPage(gone)) == nil,
           "a playlist Spotify can't give isn't read as an empty one")
}

// MARK: Keeping an imported playlist in step with Spotify (SpotifyLink, SpotifySyncPlan)

func song(_ id: String, _ title: String) -> Track {
    Track(videoId: id, title: title, artists: ["Artist"], duration: 200)
}
func key(_ title: String) -> String { SpotifyLink.key(title: title, artists: ["Artist"]) }

expect(SpotifyLink.key(title: "  Café   del Mar ", artists: ["Énergie"]) == SpotifyLink.key(title: "cafe del mar", artists: ["energie"]),
       "a song's key ignores case, accents and extra spaces")
expect(SpotifyLink.key(title: "Song", artists: ["A"]) != SpotifyLink.key(title: "Song", artists: ["B"]), "another artist is another song")
// An earlier import kept only the joined names (Track.artist): its songs must have the same keys.
expect(SpotifyLink.key(of: Track(videoId: nil, title: "Duet", artists: ["A", " B "])) == SpotifyLink.key(title: "Duet", artists: ["a", "b"]),
       "a kept song and a Spotify song with the same artists have the same key")
expect(SpotifyLink.key(of: Track(videoId: nil, title: "Nobody", artists: [])) == SpotifyLink.key(title: "Nobody", artists: []),
       "a song without artists isn't keyed by the placeholder name")

// The link an import leaves: one row per playable Spotify row, with the song it matched.
let imported = PlaylistImportReport.assemble(
    service: "Spotify",
    rows: [PlaylistImportSource.Row(track: Track(videoId: nil, title: "One", artists: ["Artist"])),
           PlaylistImportSource.Row(track: Track(videoId: nil, title: "Brano non disponibile 2", artists: []), issue: .unavailable),
           PlaylistImportSource.Row(track: Track(videoId: nil, title: "Two", artists: ["Artist"])),
           PlaylistImportSource.Row(track: Track(videoId: nil, title: "Lost", artists: ["Artist"]))],
    matches: [.matched(song("v1", "One")), .issue(.unavailable), .matched(song("v2", "Two")), .issue(.notFound)],
    mayBeTruncated: false)
let linkRows = SpotifyLink.rows(from: imported.report)
expect(linkRows == [SpotifyLink.Row(key: key("One"), videoId: "v1"), SpotifyLink.Row(key: key("Two"), videoId: "v2"),
                    SpotifyLink.Row(key: key("Lost"), videoId: nil)],
       "the link keeps the playable rows in order, with the songs found (and none for one not found)")

// The link of a playlist imported with its address: without the songs Spotify can't play, which another reading may leave out.
expect(SpotifyLink.rows(from: imported.report, leaving: [key("Two")]).map(\.key) == [key("One"), key("Lost")], "a row left out isn't the link's")

// The same name isn't the same playlist: linking another one's songs would take the first's out.
expect(SpotifyLink.isSame(imported.report, as: [key("One"), key("New"), key("Two")]), "a playlist imported before is told by its songs")
expect(!SpotifyLink.isSame(imported.report, as: [key("X"), key("Y"), key("One"), key("Z")]), "one with the same name and other songs isn't it")
expect(!SpotifyLink.isSame(imported.report, as: []), "nor is an empty reading")

do {
    // The links kept by earlier versions, without the new fields.
    let old = #"{"uri":"spotify:playlist:X","name":"X","rows":[{"key":"a|b","videoId":"v"}],"lastSync":0}"#
    let link = try? JSONDecoder().decode(SpotifyLink.self, from: Data(old.utf8))
    expect(link?.rows.count == 1 && link?.byLink == nil && link?.waits == nil, "the links of earlier versions still open")
    expect(SpotifyLink.playlistID(of: "spotify:playlist:AbC123") == "AbC123" && SpotifyLink.playlistID(of: SpotifyLink.likedURI) == nil,
           "only a playlist has a public page, the liked songs don't")
}

// Nothing changed on Spotify: nothing changes here.
let same = SpotifySyncPlan.make(previous: linkRows, current: [key("One"), key("Two"), key("Lost")])
expect(same.added.isEmpty && same.removedVideoIds.isEmpty && same.rows == linkRows, "the same playlist changes nothing")

// Added on Spotify between One and Two, and at the end; Two removed there. In Seaglass meanwhile the
// user added a song of their own, removed One and moved things around.
let plan = SpotifySyncPlan.make(previous: linkRows, current: [key("One"), key("New"), key("Lost"), key("Last")])
expect(plan.added == [1, 3], "the songs added on Spotify are found (\(plan.added))")
expect(plan.removedVideoIds == ["v2"], "the song removed on Spotify is to go (\(plan.removedVideoIds))")
let mine = song("v9", "Mine")
let seaglass = [mine, song("v2", "Two")]
let applied = SpotifySyncPlan.apply(plan, found: [1: song("v3", "New"), 3: song("v4", "Last")], to: seaglass)
expect(applied.tracks.map(\.videoId) == ["v9", "v3", "v4"],
       "Spotify's additions come in, its removal goes, the user's own song stays and the song they removed isn't back (\(applied.tracks.compactMap(\.videoId)))")
expect(applied.rows.map(\.videoId) == ["v1", "v3", nil, "v4"], "the link remembers the songs found for the new rows")

// An added song goes next to its Spotify neighbours.
let neighbours = SpotifySyncPlan.make(previous: [SpotifyLink.Row(key: key("A"), videoId: "a"), SpotifyLink.Row(key: key("C"), videoId: "c")],
                                      current: [key("A"), key("B"), key("C")])
let placed = SpotifySyncPlan.apply(neighbours, found: [1: song("b", "B")], to: [song("a", "A"), song("x", "X"), song("c", "C")])
expect(placed.tracks.map(\.videoId) == ["a", "b", "x", "c"], "a song added on Spotify goes after the one before it there")
let first = SpotifySyncPlan.make(previous: [SpotifyLink.Row(key: key("C"), videoId: "c")], current: [key("B"), key("C")])
let atStart = SpotifySyncPlan.apply(first, found: [0: song("b", "B")], to: [song("x", "X"), song("c", "C")])
expect(atStart.tracks.map(\.videoId) == ["x", "b", "c"], "or before the one after it when it is first")

// Liked songs: one liked on Spotify since goes first, before everything (newest first).
let likedPlan = SpotifySyncPlan.make(previous: [SpotifyLink.Row(key: key("A"), videoId: "a")], current: [key("N"), key("A")])
let likedApplied = SpotifySyncPlan.apply(likedPlan, found: [0: song("n", "N")], to: [song("x", "X"), song("a", "A")], newAtStart: true)
expect(likedApplied.tracks.map(\.videoId) == ["n", "x", "a"], "a song newly liked on Spotify goes first in Preferiti")

// A song already in the playlist isn't added twice; a song not found leaves the playlist alone.
let twice = SpotifySyncPlan.make(previous: [], current: [key("A"), key("Z")])
let noDuplicate = SpotifySyncPlan.apply(twice, found: [0: song("a", "A")], to: [song("a", "A")])
expect(noDuplicate.tracks.count == 1 && noDuplicate.rows.map(\.videoId) == [nil, nil],
       "a song already there isn't added again nor taken as the sync's; one not found adds nothing")
// So when Spotify later drops it, it stays: the user had it before the sync.
let dropped = SpotifySyncPlan.make(previous: noDuplicate.rows, current: [key("Z")])
expect(dropped.removedVideoIds.isEmpty, "a song the user had before isn't removed when Spotify drops it")

// A song whose search got no answer (YouTube Music refusing) isn't remembered: the next sync, which
// would otherwise take it for one already known, looks it up again.
let cut = SpotifySyncPlan.make(previous: [SpotifyLink.Row(key: key("A"), videoId: "a")], current: [key("A"), key("B"), key("C"), key("D")])
let cutApplied = SpotifySyncPlan.apply(cut, found: [1: song("b", "B")], unanswered: [2], to: [song("a", "A")])
expect(cutApplied.tracks.map(\.videoId) == ["a", "b"] && cutApplied.rows.map(\.key) == [key("A"), key("B"), key("D")],
       "a song whose search got no answer isn't remembered, one not found is")
let next = SpotifySyncPlan.make(previous: cutApplied.rows, current: [key("A"), key("B"), key("C"), key("D")])
expect(next.added == [2], "so the next sync looks it up again (\(next.added))")
let nextApplied = SpotifySyncPlan.apply(next, found: [2: song("c", "C")], to: cutApplied.tracks)
expect(nextApplied.tracks.map(\.videoId) == ["a", "b", "c"], "and adds it in its place")

// A song of the import found later, all together, is the link's: gone from Spotify, it goes here too.
var late = SpotifyLink(uri: "spotify:playlist:X", name: "X", rows: linkRows, lastSync: nil, lastError: nil)
late.found(Track(videoId: nil, title: "Lost", artists: ["Artist"]), videoId: "v7")
expect(late.rows.map(\.videoId) == ["v1", "v2", "v7"], "the link learns the song found later")
late.found(Track(videoId: nil, title: "One", artists: ["Artist"]), videoId: "v8")
expect(late.rows.map(\.videoId) == ["v1", "v2", "v7"], "and never changes one it had")

// Looked up again from the import's summary: only what Spotify still has, or the sync would never take it out.
let leftOut = PlaylistImportReport.assemble(
    service: "Spotify",
    rows: ["One", "Two", "Three"].map { PlaylistImportSource.Row(track: Track(videoId: nil, title: $0, artists: ["Artist"])) },
    matches: [.matched(song("v1", "One")), .issue(.searchFailed), .issue(.notFound)], mayBeTruncated: false).report
let shorter = SpotifyLink(uri: "spotify:playlist:A", name: "A",
                          rows: SpotifyLink.rows(from: leftOut).filter { $0.key != key("Two") }, lastSync: nil, lastError: nil)
expect(shorter.stillMissing(leftOut.pending).map(\.original.title) == ["Three"], "a song taken off Spotify meanwhile isn't looked up again")

// What the summary found while a sync was searching is kept: the plan is made again from the link as it is
// then, and its positions are the same, being Spotify's.
let duringSync = ["One", "Two", "Three", "New"].map(key)
var linkMeanwhile = SpotifyLink(uri: "spotify:playlist:A", name: "A", rows: SpotifyLink.rows(from: leftOut), lastSync: nil, lastError: nil)
let planBefore = SpotifySyncPlan.make(previous: linkMeanwhile.rows, current: duringSync)
linkMeanwhile.found(Track(videoId: nil, title: "Two", artists: ["Artist"]), videoId: "v2")
let planAfter = SpotifySyncPlan.make(previous: linkMeanwhile.rows, current: duringSync)
let keptBoth = SpotifySyncPlan.apply(planAfter, found: [3: song("v4", "New")], to: [song("v1", "One"), song("v2", "Two")])
expect(planBefore.added == [3] && planAfter.added == [3] && keptBoth.rows.map(\.videoId) == ["v1", "v2", nil, "v4"],
       "a song found from the summary during a sync stays the sync's")

// A song on Spotify twice is two rows; taking one away keeps the song here.
let doubled = [SpotifyLink.Row(key: key("A"), videoId: "a"), SpotifyLink.Row(key: key("A"), videoId: "a")]
let oneLess = SpotifySyncPlan.make(previous: doubled, current: [key("A")])
expect(oneLess.added.isEmpty && oneLess.removedVideoIds.isEmpty, "one of two copies removed on Spotify leaves the song here")

// Everything removed on Spotify, read whole: everything that came from it goes, nothing else.
let emptied = SpotifySyncPlan.make(previous: linkRows, current: [])
let afterEmptied = SpotifySyncPlan.apply(emptied, found: [:], to: [song("v1", "One"), mine, song("v2", "Two")])
expect(afterEmptied.tracks.map(\.videoId) == ["v9"], "an emptied Spotify playlist leaves only the user's own songs")

// Only a whole reading is used (SpotifySync checks this before planning).
expect(!SpotifyPlaylistContent(name: nil, songs: [nil], total: 2).isComplete, "a reading with fewer rows than Spotify's count isn't whole")
expect(!SpotifyPlaylistContent(name: nil, songs: []).isComplete, "a reading without Spotify's count isn't whole")

// A playlist that came from another device with the Seaglass account: its songs, without the import's summary
// nor the link, which stay on the device that made them. Each song still says which Spotify song it was.
let elsewhere = SpotifyPlaylistContent(name: "Trip", songs: [
    SpotifySong(title: "Città vuota", artists: ["Mina"], album: nil, durationSeconds: 180),
    nil,
    SpotifySong(title: "Duet", artists: ["Uno", "Due"], album: nil, durationSeconds: 200),
    SpotifySong(title: "Never found", artists: ["Uno"], album: nil, durationSeconds: 210),
], total: 4)
let tripSource = PlaylistImportSource.spotify(name: "Trip", content: elsewhere)
let tripImport = PlaylistImportReport.assemble(service: "Spotify", rows: tripSource.rows, matches: tripSource.rows.map { row in
    switch row.track.title {
    // As YouTube Music writes them, not as Spotify does.
    case "Città vuota": return .matched(Track(videoId: "yt-citta", title: "Citta vuota (It\'s a Lonely Town)", artists: ["Mina Mazzini"]))
    case "Duet": return .matched(Track(videoId: "yt-duet", title: "Duet (feat. Due)", artists: ["Uno"]))
    default: return .issue(.notFound)
    }
}, mayBeTruncated: false)
let throughAccount = try! JSONDecoder().decode([Track].self, from: JSONEncoder().encode(tripImport.tracks))
let ownSong = song("yt-own", "Added here")
let tripSongs = elsewhere.songs.compactMap { $0 }
let recognized = SpotifyLink.rows(recognizing: tripSongs, in: [ownSong] + throughAccount)
expect(recognized == [SpotifyLink.Row(key: SpotifyLink.key(title: "Città vuota", artists: ["Mina"]), videoId: "yt-citta"),
                      SpotifyLink.Row(key: SpotifyLink.key(title: "Duet", artists: ["Uno", "Due"]), videoId: "yt-duet")],
       "songs that came through the account are recognized as Spotify\'s, whatever YouTube Music calls them")
let tripKeys = tripSongs.map { SpotifyLink.key(title: $0.title, artists: $0.artists) }
let tripPlan = SpotifySyncPlan.make(previous: recognized, current: tripKeys)
expect(tripPlan.added == [2] && tripPlan.removedVideoIds.isEmpty,
       "linked again, only the song it doesn\'t have is looked up, and nothing is taken out")
let tripApplied = SpotifySyncPlan.apply(tripPlan, found: [2: song("yt-late", "Never found")], to: [ownSong] + throughAccount)
expect(tripApplied.tracks.map(\.videoId) == ["yt-own", "yt-citta", "yt-duet", "yt-late"],
       "the songs already there stay, none twice, with the ones added in Seaglass")
let tripShorter = SpotifySyncPlan.make(previous: tripApplied.rows, current: Array(tripKeys.dropFirst()))
expect(SpotifySyncPlan.apply(tripShorter, found: [:], to: tripApplied.tracks).tracks.map(\.videoId) == ["yt-own", "yt-duet", "yt-late"],
       "from then on it follows Spotify: a song taken off there goes, one added in Seaglass doesn\'t")

// Linked by hand to another Spotify playlist, which has only one of its songs.
let otherSongs = [tripSongs[1], SpotifySong(title: "Elsewhere", artists: ["Tre"], album: nil, durationSeconds: nil)]
let otherPlan = SpotifySyncPlan.make(previous: SpotifyLink.rows(recognizing: otherSongs, in: tripApplied.tracks),
                                     current: otherSongs.map { SpotifyLink.key(title: $0.title, artists: $0.artists) })
expect(otherPlan.added == [1] && otherPlan.removedVideoIds.isEmpty
        && SpotifySyncPlan.apply(otherPlan, found: [:], to: tripApplied.tracks).tracks == tripApplied.tracks,
       "linking to another Spotify playlist takes no song out")

expect(SpotifyLink.isCopy(throughAccount, of: tripSongs), "a playlist with Spotify\'s songs is that playlist\'s copy")
expect(SpotifyLink.isCopy([ownSong] + throughAccount, of: tripSongs), "with a song added in Seaglass too")
expect(!SpotifyLink.isCopy([ownSong, song("yt-other", "Another")], of: tripSongs), "another playlist with the same name isn\'t")
expect(!SpotifyLink.isCopy([ownSong, song("yt-b", "B"), song("yt-c", "C")] + throughAccount.prefix(1), of: tripSongs),
       "nor is one that only has a song in common")
expect(!SpotifyLink.isCopy([], of: tripSongs) && !SpotifyLink.isCopy(throughAccount, of: []), "nor an empty one")
// The songs an import cut short left out (131 of 241) are missing here, not different.
let long = (0..<241).map { SpotifySong(title: "Song \($0)", artists: ["Artist"], album: nil, durationSeconds: nil) }
let cutShort = long.prefix(131).enumerated().map { index, item in
    Track(videoId: "yt\(index)", title: item.title, artists: item.artists)
        .retainingIdentity(of: Track(videoId: nil, title: item.title, artists: item.artists))
}
expect(SpotifyLink.isCopy(cutShort, of: long), "a copy that an import left half empty is still a copy")

// The links kept in the account: they come back after a new installation, and only their user takes them away.
let road = UUID(), party = UUID(), gone = UUID()
func linkTo(_ uri: String, _ songs: [String], at time: Double?, byLink: Bool? = nil, error: String? = nil) -> SpotifyLink {
    SpotifyLink(uri: "spotify:playlist:" + uri, name: uri, rows: songs.map { SpotifyLink.Row(key: $0 + "|artist", videoId: $0 == "none" ? nil : "video-" + $0.prefix(5)) },
                lastSync: time.map { Date(timeIntervalSince1970: $0) }, lastError: error, byLink: byLink)
}
let roadLink = linkTo("Road", ["song1", "none"], at: 1_000, byLink: true), partyLink = linkTo("Party", ["song2"], at: 1_000)
func merged(_ local: [UUID: SpotifyLink], _ base: [UUID: SpotifyLink]?, _ remote: [UUID: SpotifyLink], library: Set<UUID> = [road, party])
    -> (local: [UUID: SpotifyLink], account: [UUID: SyncedSpotifyLink]) {
    SpotifyLinkMerge.merge(local: local, base: base?.mapValues(\.uri), remote: remote.mapValues(SyncedSpotifyLink.init), exists: library.contains)
}
let installedAgain = merged([:], nil, [road: roadLink, party: partyLink])
expect(installedAgain.local == [road: roadLink, party: partyLink] && installedAgain.account.count == 2,
       "installed again, the playlists follow Spotify from where they were")
let firstTime = merged([road: roadLink], nil, [:])
expect(firstTime.local == [road: roadLink] && firstTime.account[road] == SyncedSpotifyLink(roadLink), "the first time, this device's links go to the account")
expect(merged([road: roadLink], [road: roadLink, party: partyLink], [road: roadLink, party: partyLink]).account.keys.sorted { $0.uuidString < $1.uuidString } == [road],
       "a playlist unlinked here is unlinked in the account")
expect(merged([road: roadLink, party: partyLink], [road: roadLink, party: partyLink], [road: roadLink]).local == [road: roadLink],
       "one unlinked on another device is unlinked here")
let coming = merged([road: roadLink], [road: roadLink], [road: roadLink, gone: partyLink])
expect(coming.local == [road: roadLink] && coming.account[gone] != nil, "a playlist that isn't here yet keeps its link in the account")
expect(merged(coming.local, coming.local, coming.account.mapValues(\.link), library: [road, gone]).local.keys.contains(gone), "and has it here once it comes")
let later = linkTo("Road", ["song1", "song3"], at: 2_000, byLink: true)
expect(merged([road: linkTo("Road", ["song1"], at: 1_000, error: "no")], [road: roadLink], [road: later]).local[road] == later,
       "another device's later sync is the one to go on from")
expect(merged([road: later], [road: roadLink], [road: roadLink]).account[road] == SyncedSpotifyLink(later), "and this device's, when it is the later")
expect(merged([road: linkTo("Road", ["song1"], at: 2_000.75, error: "no")], nil, [road: later]).local[road]?.lastError == "no",
       "what this device says of its last try stays, when nobody synced since")
let other = linkTo("Other", ["song9"], at: 500)
expect(merged([road: other], [road: roadLink], [road: later]).local[road] == other && merged([road: later], [road: roadLink], [road: other]).local[road] == other,
       "linked to another Spotify playlist, on either device, that is the one")
expect(merged([road: other], [road: roadLink], [:]).local[road] == other && merged([:], [road: roadLink], [road: other]).local[road] == other,
       "even when the other device unlinked it")
var odd = roadLink
odd.rows += [SpotifyLink.Row(key: "x|y", videoId: "not a video"), SpotifyLink.Row(key: String(repeating: "k", count: 1001), videoId: nil)]
expect(SyncedSpotifyLink(odd) == SyncedSpotifyLink(roadLink), "songs the service would refuse aren't sent")
let sent = SyncedSpotifyLinks(links: [SyncedSpotifyLinks.key(road): SyncedSpotifyLink(roadLink), SyncedSpotifyLinks.key(party): SyncedSpotifyLink(linkTo("Party", Array(repeating: "song2", count: 50), at: 1))])
expect((try? JSONDecoder().decode(SyncedSpotifyLinks.self, from: JSONEncoder().encode(sent))) == sent, "the account's record reads back the same")
expect(String(decoding: (try? JSONEncoder().encode(sent)) ?? Data(), as: UTF8.self).contains(#"["none|artist",null]"#), "a song without a match has none in it")
let short = sent.uploadable(900)
expect(short.links[SyncedSpotifyLinks.key(party)]?.rows == [] && short.links[SyncedSpotifyLinks.key(road)] == SyncedSpotifyLink(roadLink) && sent.uploadable() == sent,
       "too much for the service: the longest playlist goes without its songs")
var strange = sent
strange.links["x"] = SyncedSpotifyLink(linkTo("not an address", [], at: 1))
expect(strange.uploadable() == sent, "an address that isn't a playlist's isn't sent: the service would refuse them all")
var withoutSongs = later
withoutSongs.rows = []
expect(merged([road: roadLink], [road: roadLink], [road: withoutSongs]).local[road]?.rows == roadLink.rows, "and the ones known here stay")

// Albums, artists and podcasts are found on YouTube Music by name, and only when the names agree.
expect(SpotifyMatch.baseTitle("Abbey Road (Remastered 2019)") == "Abbey Road" && SpotifyMatch.baseTitle("Abbey Road - Deluxe") == "Abbey Road",
       "an album's edition is left out of its title")
let albumCandidates = [(title: "Abbey Road", subtitle: "Album • Tribute Band • 2020"),
                       (title: "Abbey Road (Super Deluxe Edition)", subtitle: "Album • The Beatles • 2019"),
                       (title: "Abbey Road", subtitle: "Album • The Beatles • 1969")]
expect(SpotifyMatch.album(title: "Abbey Road (Remastered 2019)", artists: ["The Beatles"], candidates: albumCandidates) == 1,
       "the album by the same artist is found, edition aside, before another artist's")
expect(SpotifyMatch.album(title: "Abbey Road", artists: ["Nobody Else"], candidates: albumCandidates) == nil,
       "an album by another artist isn't taken")
expect(SpotifyMatch.album(title: "Il disco", artists: [], candidates: [(title: "Il Disco", subtitle: "Album • 2001")]) == 0,
       "without artists, the same title is enough")
expect(SpotifyMatch.name("AC/DC", candidates: ["ACDC Tribute", "AC DC"]) == 1, "an artist is found by name, punctuation aside")
expect(SpotifyMatch.name("Måneskin", candidates: ["Maneskin Cover Band"]) == nil, "a different artist isn't taken")
expect(SpotifyMatch.name("Il podcast di Luca", candidates: ["Altro", "Il podcast di Luca - Radio"], allowContaining: true) == 1,
       "a podcast is found when one name contains the other")
expect(SpotifyMatch.name("Tg", candidates: ["Tg1 Mattina"], allowContaining: true) == nil, "a short podcast name doesn't match by containing")

if failures > 0 { print("\(failures) check(s) failed"); exit(1) }
print("All Spotify import checks passed")
