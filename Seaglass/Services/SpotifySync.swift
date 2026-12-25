import Foundation

/// Keeps the playlists imported from the user's Spotify account in step with Spotify (see `SpotifyLink`
/// for what changes and what never does). It reads Spotify the way the import does, through the
/// signed-in web player (`SpotifySession`), so it needs nothing more than that sign-in: no password,
/// no developer account.
///
/// It runs while Seaglass is open (an iPhone gives an app no time to load a web page in the background):
/// when Seaglass comes to the foreground, at most once every six hours, and when asked from a playlist
/// ("Sincronizza ora"). It never runs while the import sheet uses the web view, nor offline, nor without
/// the Spotify sign-in (then the playlist says so). The links are kept in a file of this device's own.
@MainActor
final class SpotifySync: ObservableObject {
    static let shared = SpotifySync()

    @Published private(set) var links: [UUID: SpotifyLink] = [:]
    /// A sync is reading Spotify: the web view is hosted, unseen (see `SpotifySyncHost`).
    @Published private(set) var isRunning = false
    /// The playlist being synced now, for its page.
    @Published private(set) var current: UUID?
    /// The import sheet has the web view: no sync starts meanwhile.
    @Published var sheetIsOpen = false

    /// Automatic syncs come at most this often.
    static let interval: TimeInterval = 6 * 3600

    /// The link of the liked songs ("Brani che ti piacciono" → Preferiti), kept with the playlists' under
    /// this fixed ID, which no playlist has.
    static let likedID = UUID(uuidString: "5B07F1D0-5EA6-4A55-9B07-00000000004C")!

    private var task: Task<Void, Never>?
    private static var file: URL { Storage.support.appending(path: "spotify-links.json") }

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([String: SpotifyLink].self, from: data) {
            for (key, link) in saved { if let id = UUID(uuidString: key) { links[id] = link } }
        }
    }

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
        let due = links.filter { _, link in
            guard let last = link.lastSync else { return true }
            return Date.now.timeIntervalSince(last) >= Self.interval
        }
        guard !due.isEmpty else { return }
        start(Array(due.keys))
    }

    /// "Sincronizza ora" on a playlist's page.
    func syncNow(_ playlistID: UUID) {
        start([playlistID])
    }

    /// The import sheet needs the web view: the sync stops and lets it go (it closes the page) before
    /// the sheet loads its own, so the two never load pages in it at once.
    func stop() async {
        guard let running = task else { return }
        running.cancel()
        await running.value
    }

    private func start(_ ids: [UUID]) {
        guard task == nil, !sheetIsOpen else { return }
        task = Task {
            await run(ids)
            task = nil
        }
    }

    private func run(_ ids: [UUID]) async {
        let ids = ids.filter { links[$0] != nil && tracks(of: $0) != nil }
        guard !ids.isEmpty else { return }
        guard !NetworkMonitor.shared.isOffline else { return }
        guard await SpotifySession.shared.isSignedIn() else {
            for id in ids {
                links[id]?.lastError = String(localized: "Accedi di nuovo a Spotify da Libreria › Importa dal tuo account Spotify.")
            }
            save()
            return
        }
        isRunning = true
        defer {
            isRunning = false
            current = nil
            SpotifySession.shared.close()
            save()
        }
        // The host puts the web view in the window before the page loads.
        try? await Task.sleep(for: .milliseconds(300))
        var reader: SpotifyWeb?
        for (index, id) in ids.enumerated() {
            guard !Task.isCancelled else { return }
            guard let link = links[id] else { continue }
            current = id
            do {
                if reader == nil { reader = try await SpotifySession.shared.connect(signIn: false) { _ in } }
                guard let web = reader else { return }
                let content: SpotifyPlaylistContent
                do {
                    content = try await web.content(of: link.uri)
                } catch SpotifyImportError.sessionExpired {
                    let fresh = try await SpotifySession.shared.connect(signIn: false) { _ in }
                    reader = fresh
                    content = try await fresh.content(of: link.uri)
                }
                try Task.checkCancellation()
                if LaunchScene.isActive { print("spotify-sync: \(link.name): \(content.songs.count) of \(content.total ?? -1)") }
                await update(id, with: content)
            } catch is CancellationError {
                return
            } catch SpotifyImportError.cancelled {
                // Signed out meanwhile: the same for this playlist and the ones left.
                for id in ids[index...] where links[id] != nil {
                    links[id]?.lastError = String(localized: "Accedi di nuovo a Spotify da Libreria › Importa dal tuo account Spotify.")
                }
                return
            } catch {
                links[id]?.lastError = error.localizedDescription
            }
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
        let songs = content.songs.compactMap { $0 }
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
        let refusal = unanswered.isEmpty ? nil : await ImportPace.shared.refusal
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
        link.lastError = refusal?.localizedDescription
        links[playlistID] = link
        save()
        // Still without an answer, they stay in the import's summary, which says so.
        let onSpotify = Set(link.rows.map(\.key))
        try? await PlaylistImporter.shared.searchAgain(playlistID) {
            $0.issue == .searchFailed && onSpotify.contains(SpotifyLink.key(of: $0.original))
        }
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
