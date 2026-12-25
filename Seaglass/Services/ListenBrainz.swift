import Combine
import Foundation

enum ListenBrainzError: LocalizedError {
    case badToken
    case badResponse

    var errorDescription: String? {
        switch self {
        case .badToken: return String(localized: "Token non valido: copialo di nuovo dalla pagina di ListenBrainz.")
        case .badResponse: return String(localized: "Risposta non valida da ListenBrainz.")
        }
    }
}

/// ListenBrainz (https://listenbrainz.org), MetaBrainz's open alternative to Last.fm: the listens the user
/// wants there, with the token of their own ListenBrainz page. What counts is decided as for Last.fm (see
/// `Scrobbler`). The token is kept in the keychain; listens that can't go wait, each for the account they were
/// heard with, and go with the next one.
@MainActor
final class ListenBrainz: ObservableObject {
    static let shared = ListenBrainz()

    /// The account connected, or nil.
    @Published private(set) var username: String?
    @Published private(set) var pendingCount = 0
    @Published var sendingEnabled: Bool {
        didSet {
            UserDefaults.standard.set(sendingEnabled, forKey: Keys.sending)
            outbox.isEnabled = sendingEnabled
            if sendingEnabled { Task { await flush() } }
        }
    }

    private let outbox: ScrobbleOutbox
    private let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1"
    private let client = ProcessInfo.processInfo.isMacCatalystApp ? "Seaglass for Mac" : "Seaglass for iPhone and iPad"

    private enum Keys {
        static let token = "listenbrainz.token"
        static let username = "listenbrainz.username"
        static let sending = "listenbrainz.sending"
        static let pending = "listenbrainz.pending"
    }

    private init() {
        let defaults = UserDefaults.standard
        sendingEnabled = defaults.object(forKey: Keys.sending) as? Bool ?? true
        outbox = ScrobbleOutbox(data: defaults.data(forKey: Keys.pending))
        outbox.isEnabled = sendingEnabled
        if let name = defaults.string(forKey: Keys.username), let token = Keychain.get(Keys.token) {
            username = name
            outbox.connect(username: name, key: token)
        }
        outbox.onChange = { [weak self] in self?.save() }
        pendingCount = outbox.pendingCount
    }

    /// Connects with the user's token, once ListenBrainz says whose it is.
    func connect(_ text: String) async throws {
        guard let token = ListenBrainzAPI.token(text) else { throw ListenBrainzError.badToken }
        let (data, response) = try await URLSession.shared.data(for: request("validate-token", token: token))
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw ListenBrainzError.badResponse }
        guard let name = ListenBrainzAPI.owner(in: json) else { throw ListenBrainzError.badToken }
        Keychain.set(token, for: Keys.token)
        UserDefaults.standard.set(name, forKey: Keys.username)
        username = name
        outbox.connect(username: name, key: token)
        await flush()
    }

    func disconnect() {
        Keychain.set(nil, for: Keys.token)
        UserDefaults.standard.removeObject(forKey: Keys.username)
        username = nil
        outbox.disconnect()
    }

    /// "Now playing": only of the moment, so when it can't go it's of no use later.
    func updateNowPlaying(_ track: Track) async {
        guard sendingEnabled, let session = outbox.session else { return }
        _ = await send([item(track, startedAt: .now)], playingNow: true, session: session)
    }

    func listened(_ track: Track, startedAt: Date) async {
        guard sendingEnabled, outbox.session != nil else { return }
        outbox.append(item(track, startedAt: startedAt))
        await flush()
    }

    /// Sends what waits. The first problem of the service or the network stops it until the next song.
    func flush() async {
        guard sendingEnabled, username != nil else { return }
        await outbox.flush { session, batch in
            await ListenBrainzAPI.deliver(batch) { await send($0, playingNow: false, session: session) }
        }
    }

    /// The answer's status, or 0 without an answer.
    private func send(_ items: [ScrobbleOutbox.Item], playingNow: Bool, session: ScrobbleOutbox.Session) async -> Int {
        // Nothing ListenBrainz would take: done with.
        guard let body = ListenBrainzAPI.body(items, playingNow: playingNow, client: client, version: version) else { return 200 }
        var request = request("submit-listens", token: session.key)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = body
        guard let (_, response) = try? await URLSession.shared.data(for: request) else { return 0 }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        // The token was changed on ListenBrainz's page: the listens wait for the new one. An old request must
        // not disconnect a newly connected account.
        if status == 401, outbox.session == session { disconnect() }
        return status
    }

    private func request(_ path: String, token: String) -> URLRequest {
        var request = URLRequest(url: ListenBrainzAPI.server.appending(path: path))
        request.setValue("Token \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("Seaglass/\(version)", forHTTPHeaderField: "User-Agent")
        return request
    }

    private func item(_ track: Track, startedAt: Date) -> ScrobbleOutbox.Item {
        // Without an artist `artist` says so in words: ListenBrainz isn't told that.
        return ScrobbleOutbox.Item(artist: track.primaryArtist.isEmpty ? "" : track.artist, track: track.title, album: track.album, duration: track.duration.map { Int($0) },
                                   timestamp: Int(startedAt.timeIntervalSince1970), videoId: track.isLocal ? nil : track.videoId)
    }

    private func save() {
        if let data = try? outbox.encoded() { UserDefaults.standard.set(data, forKey: Keys.pending) }
        pendingCount = outbox.pendingCount
    }
}
