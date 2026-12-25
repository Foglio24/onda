import Foundation

/// What Seaglass writes to ListenBrainz (https://listenbrainz.readthedocs.io) and how it reads the answers,
/// apart from the network so that it can be checked without sending anyone's listens.
enum ListenBrainzAPI {
    static let server = URL(string: "https://api.listenbrainz.org/1/")!
    /// The page with the user's token.
    static let tokenPage = URL(string: "https://listenbrainz.org/settings/")!

    /// The token as pasted, without the spaces around it; nil when it can't be one (it goes in a header).
    static func token(_ text: String) -> String? {
        let token = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !token.isEmpty, token.unicodeScalars.allSatisfy({ (33...126).contains($0.value) }) else { return nil }
        return token
    }

    /// Whose token it is, from the answer to "validate-token"; nil when it isn't valid.
    static func owner(in json: [String: Any]) -> String? {
        guard json["valid"] as? Bool == true, let name = json["user_name"] as? String, !name.isEmpty else { return nil }
        return name
    }

    /// The song as ListenBrainz wants it; nil without a title or an artist, which it refuses.
    static func metadata(_ item: ScrobbleOutbox.Item, client: String, version: String) -> [String: Any]? {
        guard !item.artist.allSatisfy(\.isWhitespace), !item.track.allSatisfy(\.isWhitespace) else { return nil }
        var more: [String: Any] = ["media_player": "Seaglass", "submission_client": client, "submission_client_version": version]
        if let duration = item.duration, duration > 0 { more["duration_ms"] = duration * 1000 }
        if let id = item.videoId {
            more["music_service"] = "music.youtube.com"
            more["origin_url"] = "https://music.youtube.com/watch?v=\(id)"
        }
        var about: [String: Any] = ["artist_name": item.artist, "track_name": item.track, "additional_info": more]
        if let album = item.album, !album.allSatisfy(\.isWhitespace) { about["release_name"] = album }
        return about
    }

    /// The body of "submit-listens": what plays now, or listens with their time.
    static func body(_ items: [ScrobbleOutbox.Item], playingNow: Bool = false, client: String, version: String) -> Data? {
        let payload = items.compactMap { item -> [String: Any]? in
            guard let about = metadata(item, client: client, version: version) else { return nil }
            return playingNow ? ["track_metadata": about] : ["listened_at": item.timestamp, "track_metadata": about]
        }
        guard !payload.isEmpty else { return nil }
        let type = playingNow ? "playing_now" : payload.count == 1 ? "single" : "import"
        return try? JSONSerialization.data(withJSONObject: ["listen_type": type, "payload": payload])
    }

    /// Sends `items`, whose answer's status `send` gives (0: none). One that ListenBrainz calls wrong is left
    /// out rather than tried forever, and the others beside it go one by one.
    @MainActor
    static func deliver(_ items: [ScrobbleOutbox.Item], send: ([ScrobbleOutbox.Item]) async -> Int) async -> ScrobbleOutbox.Delivery {
        switch await send(items) {
        case 200..<300: return .accepted
        case 400 where items.count == 1: return .rejected
        case 400:
            for (index, item) in items.enumerated() {
                let status = await send([item])
                guard (200..<300).contains(status) || status == 400 else { return .first(index) }
            }
            return .accepted
        default: return .retry
        }
    }
}
