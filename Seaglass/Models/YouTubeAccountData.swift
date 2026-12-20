import Foundation

/// The linked YouTube account's playlists and songs as the account service gives them, read loosely
/// (an entry that can't be read is skipped, never a crash), and the rule an import follows when the
/// playlist was imported before. `YouTubeImport` makes the requests and changes the library.
enum YouTubeAccountData {
    /// The account's liked videos, as YouTube names that list.
    static let liked = "LL"

    struct Item: Identifiable, Hashable {
        let id: String
        let title: String
        let count: Int?
        let thumbnail: URL?
    }

    struct Listing {
        var channel: String?
        var playlists: [Item]
    }

    /// Why the playlists can't be read, each with its own message and button in the sheet.
    enum Problem: Error, Equatable {
        case notSignedIn, notLinked, reconnect, quota, unavailable
    }

    /// An earlier import: the Seaglass playlist it went into, and the YouTube songs it had.
    struct Link: Codable, Equatable {
        var playlist: UUID
        var seen: Set<String>
    }

    private static let playlistID = #"^[A-Za-z0-9_-]{2,64}$"#
    private static let videoID = #"^[A-Za-z0-9_-]{11}$"#

    static func problem(status: Int, code: String?) -> Problem {
        switch (status, code) {
        case (401, _): return .notSignedIn
        case (_, "youtube_not_linked"): return .notLinked
        case (_, "youtube_reconnect"): return .reconnect
        case (_, "youtube_quota"): return .quota
        default: return .unavailable
        }
    }

    /// The account's own playlists (its liked videos are listed by the sheet, first).
    static func listing(from data: Data) -> Listing? {
        guard let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return nil }
        var playlists: [Item] = []
        for case let item as [String: Any] in root["playlists"] as? [Any] ?? [] {
            guard let id = text(item["id"]), matches(id, playlistID), id != liked,
                  let title = text(item["title"]), !playlists.contains(where: { $0.id == id }) else { continue }
            // JSON numbers only (a Bool is an NSNumber too).
            let number = item["count"] as? NSNumber
            let count = number.flatMap { CFGetTypeID($0) == CFBooleanGetTypeID() ? nil : $0.intValue }.flatMap { $0 >= 0 ? $0 : nil }
            playlists.append(Item(id: id, title: title, count: count, thumbnail: secure(item["thumbnail"])))
        }
        return Listing(channel: text(root["channel"]), playlists: playlists)
    }

    /// One call's songs, and the page to ask for next (nil: there are no more).
    static func page(from data: Data) -> (tracks: [Track], next: String?)? {
        guard let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return nil }
        var tracks: [Track] = []
        for case let item as [String: Any] in root["tracks"] as? [Any] ?? [] {
            guard let id = text(item["videoId"]), matches(id, videoID), let title = text(item["title"]) else { continue }
            tracks.append(Track(videoId: id, title: title, artists: text(item["artist"]).map { [$0] } ?? [],
                                artworkURL: secure(item["thumbnail"])))
        }
        return (tracks, text(root["next"]))
    }

    /// What an import adds to a playlist that has `existing`: the songs of `incoming` that weren't
    /// `seen` at the last import and aren't in it already, once each, in YouTube's order. So what was
    /// removed or moved in Seaglass stays as it is, and nothing is ever removed.
    static func additions(to existing: [Track], from incoming: [Track], seen: Set<String>) -> [Track] {
        var have = Set(existing.compactMap(\.videoId))
        return incoming.filter { track in
            guard let id = track.videoId, !seen.contains(id) else { return false }
            return have.insert(id).inserted
        }
    }

    /// A non-empty string, trimmed; nil for a missing value, JSON null or another type.
    private static func text(_ value: Any?) -> String? {
        guard let string = (value as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !string.isEmpty else { return nil }
        return string
    }

    private static func secure(_ value: Any?) -> URL? {
        guard let string = text(value), let url = URL(string: string), url.scheme == "https" else { return nil }
        return url
    }

    private static func matches(_ value: String, _ pattern: String) -> Bool {
        value.range(of: pattern, options: .regularExpression) != nil
    }
}
