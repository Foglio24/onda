import Foundation

/// The made-up Spotify pages and YouTube Music, answering the app's requests: nothing leaves this computer.
final class FakeNetwork: URLProtocol {
    static var playlists: [String: FakePlaylist] = [:]
    /// YouTube Music refuses once it has answered so many searches (nil: never).
    static var refusesAfter: Int?
    static var searches: [String] = []
    /// The searches it was sent while it was refusing.
    static var refused = 0
    /// How long it takes to answer.
    static var delay: TimeInterval = 0
    private static let lock = NSLock()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    private var stopped = false
    override func stopLoading() { stopped = true }

    override func startLoading() {
        guard Self.delay > 0 else { return load() }
        DispatchQueue.global().asyncAfter(deadline: .now() + Self.delay) { [self] in if !stopped { load() } }
    }

    private func load() {
        let (status, body) = Self.lock.withLock { answer() }
        let response = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "text/html"])!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: body)
        client?.urlProtocolDidFinishLoading(self)
    }

    private func answer() -> (Int, Data) {
        let url = request.url!, id = url.lastPathComponent
        if url.host == "music.youtube.com" { return search() }
        guard url.host == "open.spotify.com" else { return (404, Data()) }
        let playlist = Self.playlists[id].flatMap { $0.isPublic ? $0 : nil }
        if url.path.hasPrefix("/embed/") {
            var state: [String: Any] = ["status": 404, "title": "Page not available"]
            if let playlist {
                let songs: [[String: Any]] = playlist.songs.prefix(100).map { song in
                    ["title": song.title, "subtitle": song.artists.joined(separator: ",\u{a0}"), "entityType": "track",
                     "isPlayable": !playlist.unplayable.contains(song.title)]
                }
                state = ["state": ["data": ["entity": ["name": playlist.name, "trackList": songs]]]]
            }
            let json = try! JSONSerialization.data(withJSONObject: ["props": ["pageProps": state]])
            return (200, Data("<html><script id=\"__NEXT_DATA__\" type=\"application/json\">".utf8) + json + Data("</script></html>".utf8))
        }
        guard let playlist else { return (400, Data()) }
        return (200, Data("<meta name=\"music:song_count\" content=\"\(playlist.says ?? playlist.songs.count)\"/>".utf8))
    }

    private func search() -> (Int, Data) {
        if let limit = Self.refusesAfter, Self.searches.count >= limit {
            Self.refused += 1
            return (403, Data())
        }
        var data = request.httpBody ?? Data()
        if data.isEmpty, let stream = request.httpBodyStream {
            stream.open()
            var buffer = [UInt8](repeating: 0, count: 4096)
            while case let count = stream.read(&buffer, maxLength: buffer.count), count > 0 { data.append(buffer, count: count) }
            stream.close()
        }
        let query = ((try? JSONSerialization.jsonObject(with: data)) as? [String: Any])?["query"] as? String ?? ""
        Self.searches.append(query)
        // Every song there is, but the ones called "Introvabile", which it has never heard of.
        var items: [[String: Any]] = []
        for song in Self.playlists.values.flatMap(\.songs) where query == "\(song.artists[0]) \(song.title)" && !song.title.hasPrefix("Introvabile") {
            items = [["musicResponsiveListItemRenderer": ["flexColumns": [
                ["musicResponsiveListItemFlexColumnRenderer": ["text": ["runs": [
                    ["text": song.title, "navigationEndpoint": ["watchEndpoint": ["videoId": videoID(song.title)]]]]]]],
                ["musicResponsiveListItemFlexColumnRenderer": ["text": ["runs": [["text": song.artists.joined(separator: ", ")]]]]],
            ]]]]
        }
        return (200, try! JSONSerialization.data(withJSONObject: ["contents": items]))
    }
}

/// As YouTube's: 11 characters, always the same for a title.
func videoID(_ title: String) -> String {
    let hash = title.utf8.reduce(14_695_981_039_346_656_037 as UInt64) { ($0 ^ UInt64($1)) &* 1_099_511_628_211 }
    return String(("00000000000" + String(hash, radix: 36)).suffix(11))
}

var failures = 0
func expect(_ condition: Bool, _ what: String) {
    print("\(condition ? "ok" : "FAILED") – \(what)")
    if !condition { failures += 1 }
}

func song(_ number: Int, of name: String = "Canzone") -> (title: String, artists: [String]) { ("\(name) \(number)", ["Artista \(number)", "Ospite"]) }

@MainActor func titles(_ id: UUID) -> [String] { Library.shared.playlist(id)?.tracks.map(\.title) ?? [] }

/// Waits for something that happens by itself, for a while.
@MainActor func waitUntil(_ seconds: TimeInterval = 10, _ condition: () -> Bool) async -> Bool {
    let end = Date.now.addingTimeInterval(seconds)
    while Date.now < end {
        if condition() { return true }
        try? await Task.sleep(for: .milliseconds(20))
    }
    return condition()
}

@MainActor func run() async throws {
    _ = URLProtocol.registerClass(FakeNetwork.self)
    UserDefaults.standard.removeObject(forKey: "importPace")
    let library = Library.shared, sync = SpotifySync.shared, importer = PlaylistImporter.shared, player = SpotifySession.shared
    let resume = ImportResume.shared
    resume.appIsInFront(true)
    func link(_ id: String) -> String { "https://open.spotify.com/playlist/\(id)?si=abc" }
    func syncNow(_ id: UUID) async { await sync.sync([id]) }

    // A short playlist: its page is enough.
    FakeNetwork.playlists["breve"] = FakePlaylist(name: "Breve", songs: (1...6).map { song($0) })
    let short = try await importer.importPlaylist(from: "Ascolta \(link("breve"))").playlist
    expect(titles(short.id) == (1...6).map { "Canzone \($0)" }, "a playlist imported by link has its songs, in order")
    expect(sync.link(of: short.id)?.uri == "spotify:playlist:breve" && sync.link(of: short.id)?.lastSync != nil,
           "and stays linked to Spotify, with nothing to turn on")
    expect(player.opened == 0 && FakeNetwork.searches.count == 6, "without the web player, with one search for each song")

    // What changes on Spotify changes here; what the user did here stays.
    let own = Track(videoId: "mine", title: "Mia", artists: ["Io"])
    library.setTracks((library.playlist(short.id)?.tracks ?? []).filter { $0.title != "Canzone 5" } + [own], in: short.id)
    FakeNetwork.playlists["breve"]?.songs.removeAll { $0.title == "Canzone 2" }
    FakeNetwork.playlists["breve"]?.songs.append(song(7))
    await syncNow(short.id)
    expect(Set(titles(short.id)) == ["Canzone 1", "Canzone 3", "Canzone 4", "Canzone 6", "Canzone 7", "Mia"],
           "the sync adds and removes what changed on Spotify, and only that: \(titles(short.id))")
    expect(FakeNetwork.searches.count == 7 && player.opened == 0, "and looks up the new song only")
    expect(sync.link(of: short.id)?.lastError == nil, "with nothing to say")

    // The same link again.
    FakeNetwork.playlists["breve"]?.songs.append(song(8))
    let again = try await importer.importPlaylist(from: link("breve")).playlist
    expect(again.id == short.id && library.playlists.count == 1 && titles(short.id).contains("Canzone 8"),
           "the same link pasted again brings the playlist up to date, without a second copy")

    // A song that Spotify lists but can't play.
    FakeNetwork.playlists["breve"]?.songs.append(song(9))
    FakeNetwork.playlists["breve"]?.unplayable = ["Canzone 9", "Canzone 1"]
    await syncNow(short.id)
    expect(!titles(short.id).contains("Canzone 9") && titles(short.id).contains("Canzone 1"),
           "a song Spotify can't play isn't added, and one that was here isn't removed")
    FakeNetwork.playlists["breve"]?.unplayable = []

    // Readings that can't be trusted change nothing.
    let before = titles(short.id)
    FakeNetwork.playlists["breve"]?.says = 40
    player.works = false
    await syncNow(short.id)
    expect(titles(short.id) == before && sync.link(of: short.id)?.lastError != nil, "a page with fewer songs than it says changes nothing")
    FakeNetwork.playlists["breve"]?.says = nil
    FakeNetwork.playlists["breve"]?.isPublic = false
    await syncNow(short.id)
    expect(titles(short.id) == before && sync.link(of: short.id)?.lastError == SpotifyImportError.notPublic.localizedDescription,
           "a playlist that became private stays as it is here, and says so")
    FakeNetwork.playlists["breve"]?.isPublic = true
    let opened = player.opened
    NetworkMonitor.shared.isOffline = true
    await syncNow(short.id)
    NetworkMonitor.shared.isOffline = false
    expect(titles(short.id) == before && player.opened == opened, "offline nothing is asked")
    player.works = true
    await syncNow(short.id)
    expect(titles(short.id).contains("Canzone 9") && sync.link(of: short.id)?.lastError == nil, "and it goes on once it can be read")

    // Longer than its page.
    library.liked = (1...140).map { number in
        let song = song(number, of: "Lunga")
        return Track(videoId: videoID(song.title), title: song.title, artists: song.artists)
            .retainingIdentity(of: Track(videoId: nil, title: song.title, artists: song.artists))
    }
    FakeNetwork.playlists["lunga"] = FakePlaylist(name: "Lunga", songs: (1...150).map { song($0, of: "Lunga") })
    FakeNetwork.searches = []
    let openedBefore = player.opened
    let long = try await importer.importPlaylist(from: link("lunga")).playlist
    expect(titles(long.id) == (1...150).map { "Lunga \($0)" }, "a playlist of 150 songs is imported whole: \(titles(long.id).count)")
    expect(player.opened == openedBefore + 1 && !sync.usesPage && long.importReport?.mayBeTruncated == false, "from the web player, closed afterwards")
    expect(FakeNetwork.searches.count == 10, "and the 140 songs already in the library aren't looked up again: \(FakeNetwork.searches.count)")
    FakeNetwork.playlists["lunga"]?.songs.removeAll { $0.title == "Lunga 149" }
    await syncNow(long.id)
    expect(titles(long.id).count == 149 && !titles(long.id).contains("Lunga 149"), "its sync sees what changes past the first 100")

    // The web player doesn't load: the first 100 now, the rest later.
    player.works = false
    FakeNetwork.playlists["a pezzi"] = FakePlaylist(name: "A pezzi", songs: (1...120).map { song($0, of: "Lunga") })
    FakeNetwork.playlists["pezzi"] = FakeNetwork.playlists.removeValue(forKey: "a pezzi")
    let pieces = try await importer.importPlaylist(from: link("pezzi")).playlist
    expect(titles(pieces.id).count == 100 && pieces.importReport?.mayBeTruncated == true && sync.link(of: pieces.id)?.lastSync == nil,
           "without the web player the first 100 songs are imported, and the summary says so")
    player.works = true
    await syncNow(pieces.id)
    expect(titles(pieces.id) == (1...120).map { "Lunga \($0)" } && library.playlist(pieces.id)?.importReport?.mayBeTruncated == false,
           "the sync brings the rest")

    // Playlists imported before links were kept.
    FakeNetwork.playlists["vecchia"] = FakePlaylist(name: "Vecchia", songs: (1...5).map { song($0, of: "Vecchia") })
    let old = try await importer.importPlaylist(from: link("vecchia")).playlist
    sync.unlink(old.id)
    var count = library.playlists.count
    FakeNetwork.playlists["vecchia"]?.songs.append(song(6, of: "Vecchia"))
    let linked = try await importer.importPlaylist(from: link("vecchia")).playlist
    expect(linked.id == old.id && library.playlists.count == count && titles(old.id).count == 6 && sync.link(of: old.id) != nil,
           "one imported before links were kept is linked and brought up to date")
    sync.unlink(old.id)
    FakeNetwork.playlists["omonima"] = FakePlaylist(name: "Vecchia", songs: (1...5).map { song($0, of: "Altra") })
    let other = try await importer.importPlaylist(from: link("omonima")).playlist
    expect(other.id != old.id && library.playlists.count == count + 1 && titles(old.id).count == 6 && sync.link(of: old.id) == nil,
           "one with the same name but other songs is another playlist: neither is touched")

    // From the account, then signed out: the public ones still sync, the private ones ask to sign in.
    sync.link(old.id, uri: "spotify:playlist:vecchia", name: "Vecchia", report: library.playlist(old.id)?.importReport)
    FakeNetwork.playlists["vecchia"]?.songs.append(song(7, of: "Vecchia"))
    await syncNow(old.id)
    expect(titles(old.id).contains("Vecchia 7"), "a public playlist of the account syncs without the sign-in too")
    FakeNetwork.playlists["vecchia"]?.isPublic = false
    FakeNetwork.playlists["vecchia"]?.songs.append(song(8, of: "Vecchia"))
    await syncNow(old.id)
    expect(!titles(old.id).contains("Vecchia 8") && sync.link(of: old.id)?.lastError != nil, "a private one asks for it")
    player.signedIn = true
    await syncNow(old.id)
    expect(titles(old.id).contains("Vecchia 8") && sync.link(of: old.id)?.lastError == nil, "and goes on after it")
    player.signedIn = false

    // YouTube Music refuses halfway through an import.
    FakeNetwork.playlists["rifiutata"] = FakePlaylist(name: "Rifiutata", songs: (1...20).map { song($0, of: "Rifiutata") })
    FakeNetwork.searches = []
    FakeNetwork.refusesAfter = 8
    let cut = try await importer.importPlaylist(from: link("rifiutata"))
    expect(titles(cut.playlist.id).count == 8 && cut.unmatched == 12 && FakeNetwork.refused <= 4, "an import YouTube Music refuses keeps what it found")
    let waits = await waitUntil(1) { resume.next != nil }
    let sent = FakeNetwork.refused
    let notice = await ImportResume.notice()
    expect(waits && notice != nil, "Seaglass says when it looks up the others")
    let suggestions = try? await InnerTube.shared.importSuggestions(for: Track(videoId: nil, title: "Rifiutata 20", artists: ["Artista 20"]))
    expect(suggestions == nil && FakeNetwork.refused == sent, "and asks for nothing meanwhile, alternatives included")
    FakeNetwork.refusesAfter = nil
    let done = await waitUntil { titles(cut.playlist.id).count == 20 }
    expect(done && titles(cut.playlist.id) == (1...20).map { "Rifiutata \($0)" }, "then it finds them by itself, each in its place: \(titles(cut.playlist.id).count)")
    expect(library.playlist(cut.playlist.id)?.importReport?.pending.isEmpty == true && !UIApplication.shared.isIdleTimerDisabled, "with nothing left to review")
    _ = await waitUntil(1) { resume.next == nil }

    // The same in a sync, with Seaglass put away in the middle.
    FakeNetwork.playlists["rifiutata"]?.songs += (21...30).map { song($0, of: "Rifiutata") }
    FakeNetwork.searches = []
    FakeNetwork.refusesAfter = 3
    await syncNow(cut.playlist.id)
    expect(titles(cut.playlist.id).count == 23 && sync.link(of: cut.playlist.id)?.waits == true && sync.link(of: cut.playlist.id)?.lastError != nil,
           "a sync YouTube Music refuses adds what it found and waits: \(titles(cut.playlist.id).count)")
    resume.appIsInFront(false)
    FakeNetwork.refusesAfter = nil
    let asked = FakeNetwork.searches.count
    // Longer than any rest here.
    try await Task.sleep(for: .seconds(5))
    expect(FakeNetwork.searches.count == asked, "nothing is asked while Seaglass is in the background")
    resume.appIsInFront(true)
    let synced = await waitUntil { titles(cut.playlist.id).count == 30 && sync.link(of: cut.playlist.id)?.waits == nil }
    expect(synced && sync.link(of: cut.playlist.id)?.lastError == nil, "and the rest comes when it is back: \(titles(cut.playlist.id).count)")

    // An import started while a sync runs goes first, and the sync after it.
    FakeNetwork.delay = 0.05
    FakeNetwork.playlists["breve"]?.songs += (20...40).map { song($0) }
    FakeNetwork.playlists["prima"] = FakePlaylist(name: "Prima", songs: (1...3).map { song($0, of: "Prima") })
    count = titles(short.id).count
    sync.syncNow(short.id)
    _ = await waitUntil(2) { importer.status != nil }
    let first = try await importer.importPlaylist(from: link("prima")).playlist
    expect(titles(first.id).count == 3, "an import isn't refused because a sync is under way")
    let after = await waitUntil { titles(short.id).count == count + 21 }
    expect(after, "and the sync goes on after it: \(titles(short.id).count - count) of 21")

    // Deleted here: forgotten.
    library.playlists.removeAll { $0.id == long.id }
    sync.syncIfDue()
    expect(sync.link(of: long.id) == nil, "a playlist deleted here isn't followed any more")

    // With the Seaglass account: the links go there, and come back to who hasn't them any more.
    let key = SyncedSpotifyLinks.key(first.id), link = sync.link(of: first.id)
    let record = sync.merge(account: nil, base: ["x": "y"])
    expect(record.links[key]?.uri == link?.uri && record.links.count == sync.links.count, "the links go to the account")
    let addresses = sync.addresses
    sync.unlink(first.id)
    expect(sync.merge(account: record, base: nil).links[key] != nil && sync.link(of: first.id)?.rows == link?.rows,
           "installed again, with the playlists come from the account, they are followed from where they were")
    sync.syncNow(first.id)
    let followed = await waitUntil { !sync.isRunning && sync.link(of: first.id)?.lastSync ?? .distantPast > link?.lastSync ?? .distantFuture }
    expect(followed && titles(first.id).count == 3, "and the next sync adds nothing twice")
    sync.unlink(first.id)
    expect(sync.merge(account: record, base: addresses).links[key] == nil && sync.link(of: first.id) == nil, "one unlinked here leaves the account")
}

setvbuf(stdout, nil, _IOLBF, 0)
let checks = Task { @MainActor in
    do { try await run() } catch { expect(false, "an error: \(error)") }
    try? FileManager.default.removeItem(at: Storage.support)
    if failures > 0 { print("\(failures) check(s) failed"); exit(1) }
    print("All Spotify sync checks passed")
    exit(0)
}
dispatchMain()
