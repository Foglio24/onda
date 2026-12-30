import Foundation

/// A link to one song of Spotify, Apple Music or YouTube, pasted in Search. Spotify and Apple Music only say
/// which song it is (title, artists, length): it is then looked for on YouTube Music as an import does.
enum SongLink: Equatable, Sendable {
    case spotify(String)
    /// `country` is the store the link comes from: a song can be missing in the others.
    case appleMusic(id: String, country: String)
    case youTube(String)
    /// Spotify's short links (spotify.link, spoti.fi) say what they are only once followed.
    case short(URL)

    /// Nil for anything else, the links of a playlist or an album included. Shared links often come with words around them.
    static func parse(_ text: String) -> SongLink? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("spotify:track:") {
            let id = String(trimmed.dropFirst("spotify:track:".count))
            return isSpotifyID(id) ? .spotify(id) : nil
        }
        guard let range = trimmed.range(of: #"https?://\S+"#, options: [.regularExpression, .caseInsensitive]),
              let parts = URLComponents(string: String(trimmed[range])), let url = parts.url,
              let host = parts.host?.lowercased() else { return nil }
        let path = parts.path.split(separator: "/").map(String.init)
        func value(_ name: String) -> String? { parts.queryItems?.first { $0.name == name }?.value }

        if belongs(host, to: "spotify.com") {
            guard let at = path.firstIndex(of: "track"), at + 1 < path.count, isSpotifyID(path[at + 1]) else { return nil }
            return .spotify(path[at + 1])
        }
        if belongs(host, to: "spotify.link") || belongs(host, to: "spoti.fi") { return .short(url) }
        if belongs(host, to: "music.apple.com") || belongs(host, to: "itunes.apple.com") {
            // An album's link with "i" is one of its songs; the newer ones are /it/song/name/123.
            let id = value("i") ?? (path.contains("song") ? path.last : nil)
            guard let id, !id.isEmpty, id.allSatisfy({ $0.isASCII && $0.isNumber }) else { return nil }
            let country = path.first.flatMap { $0.count == 2 ? $0.lowercased() : nil } ?? "us"
            return .appleMusic(id: id, country: country)
        }
        if belongs(host, to: "youtu.be") { return path.first.flatMap(youTubeSong) }
        if belongs(host, to: "youtube.com") {
            if path.first == "watch" { return value("v").flatMap(youTubeSong) }
            if path.count > 1, ["shorts", "live", "embed"].contains(path[0]) { return youTubeSong(path[1]) }
        }
        return nil
    }

    private static func belongs(_ host: String, to domain: String) -> Bool {
        host == domain || host.hasSuffix("." + domain)
    }

    private static func isSpotifyID(_ id: String) -> Bool {
        !id.isEmpty && id.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber) }
    }

    private static func youTubeSong(_ id: String) -> SongLink? {
        id.count == 11 && id.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "_" || $0 == "-") } ? .youTube(id) : nil
    }

    // MARK: What the services say

    /// The song in the page Spotify makes to show it inside other sites.
    static func spotifySong(_ json: Any?) -> Track? {
        guard let entity = J.dict(J.value(json, "props", "pageProps", "state", "data", "entity")),
              J.string(entity["type"]) == "track" else { return nil }
        let artists = J.array(entity["artists"]).compactMap { J.string(J.value($0, "name")) }
        return song(J.string(entity["title"]) ?? J.string(entity["name"]), artists: artists, album: nil,
                    milliseconds: entity["duration"])
    }

    /// The song in the answer of Apple's public search service.
    static func appleSong(_ json: Any?) -> Track? {
        let results = J.array(J.value(json, "results"))
        guard let found = results.first(where: { J.string(J.value($0, "kind")) == "song" }) else { return nil }
        return song(J.string(J.value(found, "trackName")), artists: [J.string(J.value(found, "artistName")) ?? ""],
                    album: J.string(J.value(found, "collectionName")), milliseconds: J.value(found, "trackTimeMillis"))
    }

    private static func song(_ title: String?, artists: [String], album: String?, milliseconds: Any?) -> Track? {
        guard let title = title?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty else { return nil }
        let names = artists.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        let length = (milliseconds as? NSNumber).map { $0.doubleValue / 1000 }.flatMap { $0 > 0 ? $0 : nil }
        return Track(videoId: nil, title: title, artists: names, album: album, duration: length)
    }

    // MARK: The search it becomes

    /// What to search for `wanted`, as an import does first.
    static func words(for wanted: Track) -> String {
        "\(wanted.primaryArtist) \(InnerTube.baseTitle(wanted.title))".trimmingCharacters(in: .whitespaces)
    }

    /// The song of the link before the other results, when it is among them. A song YouTube Music already
    /// knows (its own link) needs no comparing.
    static func first(_ wanted: Track, in results: [Track]) -> [Track] {
        let song = wanted.videoId == nil ? InnerTube.bestImportCandidate(in: results, wanted: wanted) : wanted
        guard let song else { return results }
        return [song] + results.filter { $0.videoId != song.videoId }
    }
}
