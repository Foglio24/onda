import Combine
import Foundation

/// "Scarica i nuovi brani": a song added to a playlist that is on the device (by hand, from another device, by Spotify's
/// sync) downloads by itself, on a connection that isn't metered and while there is room (see `KeptPlaylists`). It looks
/// when the library or the downloads change and when Seaglass comes to the front, never on a timer.
@MainActor
final class NewSongDownloads: ObservableObject {
    static let shared = NewSongDownloads()

    @Published private(set) var kept: KeptPlaylists {
        didSet {
            guard kept != oldValue, let data = try? JSONEncoder().encode(kept) else { return }
            UserDefaults.standard.set(data, forKey: Preferences.keptPlaylists)
        }
    }

    /// When each song was last tried: one that fails isn't asked for again and again.
    private var tried: [String: Date] = [:]
    private static let pause: TimeInterval = 6 * 3600
    /// Songs at a time: the connection and the room are looked at again before the next ones.
    private static let few = 3
    private var changes: AnyCancellable?

    private init() {
        kept = UserDefaults.standard.data(forKey: Preferences.keptPlaylists)
            .flatMap { try? JSONDecoder().decode(KeptPlaylists.self, from: $0) } ?? KeptPlaylists()
    }

    func start() {
        guard Distribution.current.allowsDownloads, changes == nil else { return }
        let library = Library.shared
        changes = Publishers.Merge3(library.$playlists.map { _ in }, library.$liked.map { _ in }, DownloadManager.shared.$revision.map { _ in })
            .debounce(for: .seconds(3), scheduler: DispatchQueue.main)
            .sink { [weak self] in self?.look() }
    }

    func setKept(_ playlist: String, _ on: Bool) {
        kept.keep(playlist, on, songs: songs[playlist] ?? [])
    }

    /// The user asked for these songs, stopped them or deleted them (nil: all).
    func asked(_ tracks: [Track]) { kept.asked(Self.ids(tracks), of: songs) }
    func left(_ tracks: [Track]?) { kept.left(tracks.map(Self.ids), of: songs) }

    func look() {
        guard Distribution.current.allowsDownloads else { return }
        let downloads = DownloadManager.shared
        let tracks = Dictionary((Library.shared.liked + Library.shared.playlists.flatMap(\.tracks)).map { ($0.id, $0) }) { first, _ in first }
        let isDownloaded = { (id: String) in tracks[id].map(downloads.isDownloaded) ?? false }
        let songs = songs
        var kept = kept
        kept.start(songs, isDownloaded: isDownloaded)
        let now = Date()
        let due = kept.due(songs, isDownloaded: isDownloaded).filter { tried[$0].map { now.timeIntervalSince($0) > Self.pause } ?? true }
        self.kept = kept
        // (When the downloads under way end, well or not, it looks again.)
        guard !due.isEmpty, !downloads.isBusy, downloads.canDownloadUnasked else { return }
        let next = due.prefix(Self.few)
        for id in next { tried[id] = now }
        downloads.queue(next.compactMap { tracks[$0] }, isAsked: false)
    }

    private var songs: [String: [String]] {
        var songs = Dictionary(Library.shared.playlists.map { ($0.id.uuidString, Self.ids($0.tracks)) }) { first, _ in first }
        songs[KeptPlaylists.liked] = Self.ids(Library.shared.liked)
        return songs
    }

    /// The user's own files are on the device already, and aren't on YouTube.
    private static func ids(_ tracks: [Track]) -> [String] { tracks.filter { !$0.isLocal && !$0.isPodcastEpisode }.map(\.id) }
}
