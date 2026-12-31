import Foundation

/// Keeps the playlists imported from Spotify, from the user's account or with a link, in step with Spotify (see
/// `SpotifyLink` for what changes and what never does). It reads Spotify the way the import does: through the
/// signed-in web player (`SpotifySession`) for the account's, and without an account for the public ones, from
/// their page when it has all the songs (up to 100), else in the web player as a visitor. No password, no
/// developer account.
///
/// It runs while Seaglass is open (an iPhone gives an app no time to load a web page in the background):
/// when Seaglass comes to the foreground, at most once every six hours (every hour for the playlists a page is
/// enough for), and when asked from a playlist ("Sincronizza ora"). It never runs while an import uses the web view,
/// nor offline; a playlist that needs the Spotify sign-in says so. The links are kept in a file, and in the Seaglass
/// account when there is one (see `SpotifyLinkMerge`): Seaglass installed again goes on from there.
@MainActor
final class SpotifySync: ObservableObject {
    static let shared = SpotifySync()

    @Published private(set) var links: [UUID: SpotifyLink] = [:]
    /// A sync is under way.
    @Published private(set) var isRunning = false
    /// It is reading Spotify's web player: the web view is hosted, unseen (see `SpotifySyncHost`).
    @Published private(set) var usesPage = false
    /// The playlist being synced now, for its page.
    @Published private(set) var current: UUID?
    /// The import sheet has the web view: no sync starts meanwhile.
    @Published var sheetIsOpen = false {
        didSet {
            guard oldValue, !sheetIsOpen else { return }
            syncIfDue()
            ImportResume.shared.schedule()
        }
    }

    /// Automatic syncs come at most this often.
    static let interval: TimeInterval = 6 * 3600
    /// The same for a playlist read from its page alone: two small requests, no web player to load.
    static let shortInterval: TimeInterval = 3600
    /// One that couldn't be read isn't tried again by itself before this.
    static let retry: TimeInterval = 30 * 60

    /// The link of the liked songs ("Brani che ti piacciono" → Preferiti), kept with the playlists' under
    /// this fixed ID, which no playlist has.
    static let likedID = UUID(uuidString: "5B07F1D0-5EA6-4A55-9B07-00000000004C")!

    private var task: Task<Void, Never>?
    /// The web player read for an import by link (see `readPublic`).
    private var reading: Task<SpotifyPlaylistContent?, Never>?
    /// Imports of the user's under way: no sync starts meanwhile.
    private var held = 0
    /// The account's playlists, while a sync runs.
    private var reader: SpotifyWeb?
    /// When each link was last tried, since Seaglass was opened.
    private var tried: [UUID: Date] = [:]
    /// The links a sync hadn't finished when an import took its place: they go on after it.
    private var cut = Set<UUID>()
    private static var file: URL { Storage.support.appending(path: "spotify-links.json") }

    /// The links' file was read. One that can't be isn't taken for links the user took away: the account gives them back.
    private var wasRead = false

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([String: SpotifyLink].self, from: data) {
            for (key, link) in saved { if let id = UUID(uuidString: key) { links[id] = link } }
            wasRead = true
        }
    }

    /// Brings the links in step with the account's, once the library is (its playlists are here), and says what the account
    /// should have. `base`: the links this device had the last time, if it was with this account.
    func merge(account remote: SyncedSpotifyLinks?, base: [String: String]?) -> SyncedSpotifyLinks {
        forgetDeletedPlaylists()
        func byID<Value>(_ values: [String: Value]) -> [UUID: Value] {
            Dictionary(values.compactMap { key, value in UUID(uuidString: key).map { ($0, value) } }, uniquingKeysWith: { first, _ in first })
        }
        // An account without a record isn't one whose links were all taken away.
        let merged = SpotifyLinkMerge.merge(local: links, base: remote == nil || !wasRead ? nil : base.map(byID),
                                            remote: byID(remote?.links ?? [:])) { id in tracks(of: id) != nil }
        wasRead = true
        if merged.local != links {
            links = merged.local
            save()
        }
        return SyncedSpotifyLinks(links: Dictionary(uniqueKeysWithValues: merged.account.map { (SyncedSpotifyLinks.key($0.key), $0.value) }))
            .uploadable()
    }

    /// The links as the account is told of them the next time (see `merge`).
    var addresses: [String: String] { Dictionary(uniqueKeysWithValues: links.map { (SyncedSpotifyLinks.key($0.key), $0.value.uri) }) }

    func link(of playlistID: UUID) -> SpotifyLink? { links[playlistID] }

    /// Links a playlist to its Spotify playlist, as the import found it: the import report holds one
    /// entry per Spotify row, with the song it became.
    func link(_ playlistID: UUID, uri: String, name: String, report: PlaylistImportReport?) {
        link(playlistID, uri: uri, name: name, rows: report.map(SpotifyLink.rows(from:)) ?? [])
    }

    /// Links a playlist to a Spotify playlist as it is now, by the songs the two have in common: for one
    /// that came with the account, without its import's summary, or one the user links by hand, maybe to
    /// another Spotify playlist than the one it was imported from. Linking takes nothing out of it: only
    /// songs Spotify has now are counted as Spotify's.
    func link(_ playlist: Playlist, uri: String, name: String, content: SpotifyPlaylistContent) {
        link(playlist.id, uri: uri, name: name,
             rows: SpotifyLink.rows(recognizing: content.songs.compactMap { $0 }, in: playlist.tracks))
    }

    private func link(_ playlistID: UUID, uri: String, name: String, rows: [SpotifyLink.Row]) {
        links[playlistID] = SpotifyLink(uri: uri, name: name, rows: rows, lastSync: .now, lastError: nil)
        save()
    }

    /// Links Preferiti to the liked songs; the first sync adds them (see `update`).
    func linkLiked() {
        guard links[Self.likedID] == nil else { return }
        links[Self.likedID] = SpotifyLink(uri: SpotifyLink.likedURI, name: "", rows: [], lastSync: nil, lastError: nil)
        save()
    }

    /// The songs of a linked playlist, or Preferiti for the liked songs (nil: the playlist is gone).
    private func tracks(of id: UUID) -> [Track]? {
        id == Self.likedID ? Library.shared.liked : Library.shared.playlist(id)?.tracks
    }

    private func setTracks(_ tracks: [Track], of id: UUID) {
        if id == Self.likedID { Library.shared.setLiked(tracks) } else { Library.shared.setTracks(tracks, in: id) }
    }

    /// The songs that the import's summary can look up again: failed searches, and songs not found, which a
    /// better search may find now.
    func searchable(in playlist: Playlist) -> [PlaylistImportEntry] {
        let entries = (playlist.importReport?.pending ?? []).filter { $0.issue == .searchFailed || $0.issue == .notFound }
        return links[playlist.id]?.stillMissing(entries) ?? entries
    }

    /// Songs of a linked playlist's import found by a later search: the link's, as the others.
    func found(_ entries: [PlaylistImportEntry], in playlistID: UUID) {
        guard !entries.isEmpty, links[playlistID] != nil else { return }
        for entry in entries {
            if let videoId = entry.matchedVideoID { links[playlistID]?.found(entry.original, videoId: videoId) }
        }
        save()
    }

    /// The playlist stays as it is; it just isn't updated from Spotify any more.
    func unlink(_ playlistID: UUID) {
        links[playlistID] = nil
        save()
    }

    /// The Seaglass playlists with this name that aren't linked.
    private func unlinked(named name: String) -> [Playlist] {
        Library.shared.playlists.filter { playlist in
            links[playlist.id] == nil
                && playlist.name.compare(name, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame
        }
    }

    /// A Seaglass playlist imported from Spotify on this device, with this name and not linked (imported
    /// before the sync existed, or unlinked): the import sheet links it instead of making a second copy.
    func unlinkedImport(named name: String) -> Playlist? {
        unlinked(named: name).first { $0.importReport?.service == "Spotify" }
    }

    /// The same for one imported on another device, which came here with the account: only its name and songs
    /// did, neither the link nor the import's summary, so it is told by its songs.
    func unlinkedCopy(named name: String, of content: SpotifyPlaylistContent) -> Playlist? {
        let songs = content.songs.compactMap { $0 }
        return unlinked(named: name).first { $0.importReport == nil && SpotifyLink.isCopy($0.tracks, of: songs) }
    }

    /// Whether a playlist here may be that copy, before its songs on Spotify are read.
    func mayHaveCopy(named name: String) -> Bool {
        unlinked(named: name).contains { $0.importReport == nil && !$0.tracks.isEmpty }
    }

    // MARK: Running

    /// Seaglass came to the foreground: a sync, if the last one is old enough.
    func syncIfDue() {
        forgetDeletedPlaylists()
        let due = links.filter { id, link in
            if cut.contains(id) { return true }
            guard let last = link.lastSync else { return true }
            let light = link.byLink == true && link.rows.count < SpotifyPublicPage.most
            return Date.now.timeIntervalSince(last) >= (light ? Self.shortInterval : Self.interval)
        }.filter { id, _ in tried[id].map { Date.now.timeIntervalSince($0) >= Self.retry } ?? true }
        guard !due.isEmpty else { return }
        if start(Array(due.keys)) { cut = [] }
    }

    /// "Sincronizza ora" on a playlist's page.
    func syncNow(_ playlistID: UUID) {
        start([playlistID])
    }

    /// The import sheet needs the web view: the sync stops and lets it go (it closes the page) before
    /// the sheet loads its own, so the two never load pages in it at once.
    func stop() async {
        reading?.cancel()
        _ = await reading?.value
        guard let running = task else { return }
        running.cancel()
        await running.value
    }

    @discardableResult
    private func start(_ ids: [UUID]) -> Bool {
        guard task == nil, reading == nil, held == 0, !sheetIsOpen else { return false }
        task = Task {
            await run(ids)
            task = nil
        }
        return true
    }

    /// The links whose last sync YouTube Music cut short.
    var waiting: [UUID] { links.filter { $0.value.waits == true }.map(\.key) }

    /// The same as "Sincronizza ora", for several and waited for (`ImportResume`).
    func sync(_ ids: [UUID]) async {
        guard !ids.isEmpty, task == nil else { return }
        start(ids)
        guard let task else { return }
        await withTaskCancellationHandler { await task.value } onCancel: { task.cancel() }
    }

    /// An import of the user's starts: a sync under way stops, and none starts until `letGo`.
    func hold() async {
        held += 1
        await stop()
    }

    func letGo() {
        held -= 1
        if held == 0 { syncIfDue() }
    }

    // MARK: Playlists imported with a link

    /// The playlist here that follows this one on Spotify.
    func playlist(linkedTo uri: String) -> Playlist? {
        Library.shared.playlists.first { links[$0.id]?.uri == uri }
    }

    /// A playlist imported from Spotify on this device before links were kept, with this name and these songs.
    func unlinkedImport(named name: String, of content: SpotifyPlaylistContent) -> Playlist? {
        let keys = content.songs.compactMap { $0 }.map { SpotifyLink.key(title: $0.title, artists: $0.artists) }
        return Library.shared.playlists.first { playlist in
            guard links[playlist.id] == nil, let report = playlist.importReport, report.service == "Spotify",
                  playlist.name.compare(name, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame else { return false }
            return SpotifyLink.isSame(report, as: keys)
        }
    }

    /// Links a playlist imported with its address. Read whole, it is up to date; else the next sync reads the rest.
    func linkPublic(_ playlist: Playlist, uri: String, content: SpotifyPlaylistContent) {
        let rows = playlist.importReport.map { SpotifyLink.rows(from: $0, leaving: content.unplayable) } ?? []
        links[playlist.id] = SpotifyLink(uri: uri, name: content.name ?? playlist.name, rows: rows,
                                         lastSync: content.isComplete ? .now : nil, lastError: nil, byLink: true)
        // Not whole: the web player has just been asked in vain.
        tried[playlist.id] = .now
        save()
    }

    /// A public playlist read to its end in Spotify's web player, for an import by link (nil: it couldn't be, now).
    func readPublic(_ uri: String) async -> SpotifyPlaylistContent? {
        guard task == nil, reading == nil, !sheetIsOpen, !NetworkMonitor.shared.isOffline,
              let id = SpotifyLink.playlistID(of: uri) else { return nil }
        let reading = Task { () -> SpotifyPlaylistContent? in
            await openPage()
            defer { closePage() }
            return try? await SpotifySession.shared.connectToPublic(id).content(of: uri)
        }
        self.reading = reading
        defer { self.reading = nil }
        return await reading.value
    }

    /// The host puts the web view in the window before the page loads.
    private func openPage() async {
        guard !usesPage else { return }
        usesPage = true
        try? await Task.sleep(for: .milliseconds(300))
    }

    private func closePage() {
        reader = nil
        guard usesPage else { return }
        usesPage = false
        SpotifySession.shared.close()
    }

    /// What Spotify has now for a link. `SpotifyImportError.cancelled`: it takes the sign-in.
    private func read(_ link: SpotifyLink) async throws -> SpotifyPlaylistContent {
        let id = SpotifyLink.playlistID(of: link.uri)
        let signedIn = await SpotifySession.shared.isSignedIn()
        if let id, link.byLink == true || !signedIn {
            do {
                let content = try await SpotifyPublicPage.counted(id)
                if content.isComplete { return content }
            } catch SpotifyImportError.notPublic where !signedIn {
                throw link.byLink == true ? SpotifyImportError.notPublic : SpotifyImportError.cancelled
            } catch SpotifyImportError.notPublic {
                // The account may still see it.
            } catch ImportError.pageChanged {
                // A page that can't be read any more: the web player is asked.
            }
        }
        guard signedIn || id != nil else { throw SpotifyImportError.cancelled }
        await openPage()
        try Task.checkCancellation()
        guard signedIn else { return try await SpotifySession.shared.connectToPublic(id ?? "").content(of: link.uri) }
        let web: SpotifyWeb
        if let reader { web = reader } else { web = try await SpotifySession.shared.connect(signIn: false) { _ in } }
        reader = web
        do {
            return try await web.content(of: link.uri)
        } catch SpotifyImportError.sessionExpired {
            let fresh = try await SpotifySession.shared.connect(signIn: false) { _ in }
            reader = fresh
            return try await fresh.content(of: link.uri)
        }
    }

    private func run(_ ids: [UUID]) async {
        let ids = ids.filter { links[$0] != nil && tracks(of: $0) != nil }
        guard !ids.isEmpty else { return }
        guard !NetworkMonitor.shared.isOffline else { return }
        isRunning = true
        defer {
            isRunning = false
            current = nil
            closePage()
            save()
        }
        var left = Set(ids)
        defer {
            // Stopped: the ones not done yet go on later, with no wait before trying again.
            cut.formUnion(left)
            for id in left { tried[id] = nil }
        }
        for id in ids {
            guard !Task.isCancelled else { return }
            guard let link = links[id] else { left.remove(id); continue }
            current = id
            tried[id] = .now
            do {
                let content = try await read(link)
                try Task.checkCancellation()
                if LaunchScene.isActive { print("spotify-sync: \(link.name): \(content.songs.count) of \(content.total ?? -1)") }
                await update(id, with: content)
                if Task.isCancelled { return }
            } catch is CancellationError {
                return
            } catch let error as URLError where error.code == .cancelled {
                return
            } catch SpotifyImportError.cancelled {
                links[id]?.lastError = String(localized: "Accedi di nuovo a Spotify da Libreria › Importa dal tuo account Spotify.")
            } catch {
                if Task.isCancelled { return }
                links[id]?.lastError = error.localizedDescription
            }
            left.remove(id)
        }
    }

    /// Brings one playlist (or Preferiti) in step with what Spotify has now. A reading that isn't whole
    /// (Spotify didn't give its count, or gave more songs than were read) changes nothing once linked: a
    /// song missing from it may only be missing from the reading. The first sync of a link, which has
    /// nothing to remove, takes it as it is. The songs an earlier import or sync got no answer for are
    /// looked up again, unless they are gone from Spotify; the ones that get none now wait for the next sync.
    @discardableResult
    func update(_ playlistID: UUID, with content: SpotifyPlaylistContent) async -> (added: Int, removed: Int) {
        guard let link = links[playlistID], tracks(of: playlistID) != nil else { return (0, 0) }
        guard content.isComplete || link.rows.isEmpty else {
            links[playlistID]?.lastError = String(localized: "Spotify non ha dato tutta la playlist: riprovo più tardi.")
            save()
            return (0, 0)
        }
        // A song Spotify lists but can't play isn't added; one that was here before it couldn't isn't removed either.
        let had = Set(link.rows.map(\.key))
        let songs = content.songs.compactMap { $0 }.filter { song in
            let key = SpotifyLink.key(title: song.title, artists: song.artists)
            return !content.unplayable.contains(key) || had.contains(key)
        }
        let keys = songs.map { SpotifyLink.key(title: $0.title, artists: $0.artists) }
        let lookedUp = SpotifySyncPlan.make(previous: link.rows, current: keys).added
        let wanted = lookedUp.map { position -> PlaylistImportSource.Row in
            let song = songs[position]
            return PlaylistImportSource.Row(track: Track(videoId: nil, title: song.title, artists: song.artists,
                                                         album: song.album, duration: song.durationSeconds))
        }
        let matches = await PlaylistImporter.shared.matchRows(wanted)
        guard !Task.isCancelled else { return (0, 0) }
        var found: [Int: Track] = [:]
        var unanswered = Set<Int>()
        for (index, position) in lookedUp.enumerated() where matches.indices.contains(index) {
            switch matches[index] {
            case .matched(let track) where track.videoId != nil:
                found[position] = track.retainingIdentity(of: wanted[index].track)
            case .issue(.searchFailed): unanswered.insert(position)
            default: break
            }
        }
        let refused = unanswered.isEmpty ? nil : await ImportResume.notice()
        // Everything as it is now, as the search may have taken minutes: the user may have changed the songs,
        // found some from the import's summary, or unlinked the playlist. The plan's positions are Spotify's,
        // so they are the ones looked up.
        guard var link = links[playlistID], let current = tracks(of: playlistID) else { return (0, 0) }
        let plan = SpotifySyncPlan.make(previous: link.rows, current: keys)
        unanswered.formUnion(Set(plan.added).subtracting(lookedUp))
        let result = SpotifySyncPlan.apply(plan, found: found, unanswered: unanswered, to: current,
                                           newAtStart: playlistID == Self.likedID && !link.rows.isEmpty)
        let before = Set(current.compactMap(\.videoId)), after = Set(result.tracks.compactMap(\.videoId))
        if result.tracks != current { setTracks(result.tracks, of: playlistID) }
        link.rows = result.rows
        link.lastSync = .now
        link.lastError = refused
        link.waits = refused == nil ? nil : true
        links[playlistID] = link
        save()
        if content.isComplete { Library.shared.importIsWhole(playlistID) }
        // Still without an answer, they stay in the import's summary, which says so.
        let onSpotify = Set(link.rows.map(\.key))
        try? await PlaylistImporter.shared.lookAgain(playlistID) {
            $0.issue == .searchFailed && onSpotify.contains(SpotifyLink.key(of: $0.original))
        }
        ImportResume.shared.schedule()
        return (after.subtracting(before).count, before.subtracting(after).count)
    }

    private func forgetDeletedPlaylists() {
        let gone = links.keys.filter { $0 != Self.likedID && Library.shared.playlist($0) == nil }
        guard !gone.isEmpty else { return }
        for id in gone { links[id] = nil }
        save()
    }

    private func save() {
        let saved = Dictionary(uniqueKeysWithValues: links.map { ($0.key.uuidString, $0.value) })
        guard let data = try? JSONEncoder().encode(saved) else { return }
        try? data.write(to: Self.file, options: .atomic)
    }
}
