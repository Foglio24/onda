import Foundation

/// Playlists written to a file, to keep or to take elsewhere: one as a CSV (the columns other services and
/// spreadsheets read), the whole library as JSON in the shape of Spotify's own data export. Seaglass reads both
/// back (`PlaylistImportFile`), and finds the very same recordings again by their YouTube ID, without searching.
enum PlaylistExport {
    static let columns = ["Track Name", "Artist Name(s)", "Album Name", "Track Duration (ms)", "YouTube ID", "Cover"]

    static func csv(_ tracks: [Track]) -> Data {
        let rows = tracks.map { track in
            // "; " between artists: a comma can be part of a name.
            [track.title, artists(of: track).joined(separator: "; "), track.album ?? "",
             track.duration.map { String(Int(($0 * 1000).rounded())) } ?? "", youTubeID(track.videoId) ?? "",
             picture(track.artworkURL?.absoluteString)?.absoluteString ?? ""]
        }
        let text = ([columns] + rows).map { $0.map(quoted).joined(separator: ",") }.joined(separator: "\r\n") + "\r\n"
        // The mark tells spreadsheets that accents and other alphabets are UTF-8.
        return Data(("\u{FEFF}" + text).utf8)
    }

    /// Every playlist, the favourites first.
    static func library(liked: [Track], likedName: String, playlists: [Playlist]) -> Data {
        var lists = playlists.map { ($0.name, $0.tracks) }
        if !liked.isEmpty { lists.insert((likedName, liked), at: 0) }
        let root: [String: Any] = ["app": "Seaglass", "playlists": lists.map { name, tracks in
            ["name": name, "items": tracks.map { ["track": item($0)] }] as [String: Any]
        }]
        return (try? JSONSerialization.data(withJSONObject: root, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])) ?? Data()
    }

    private static func item(_ track: Track) -> [String: Any] {
        var item: [String: Any] = ["trackName": track.title, "artistName": track.primaryArtist, "albumName": track.album ?? "",
                                   "artists": artists(of: track)]
        if let duration = track.duration { item["durationMs"] = Int((duration * 1000).rounded()) }
        if let id = youTubeID(track.videoId) { item["youTubeId"] = id }
        if let cover = picture(track.artworkURL?.absoluteString) { item["cover"] = cover.absoluteString }
        return item
    }

    /// The first artist is kept whole ("Tyler, The Creator"); the others are what follows it.
    private static func artists(of track: Track) -> [String] {
        guard !track.primaryArtist.isEmpty else { return [] }
        guard track.artist.hasPrefix(track.primaryArtist + ", ") else { return [track.primaryArtist] }
        return [track.primaryArtist] + track.artist.dropFirst(track.primaryArtist.count + 2).components(separatedBy: ", ")
    }

    private static func quoted(_ field: String) -> String {
        guard field.contains(where: { $0 == "," || $0 == "\"" || $0.isNewline }) else { return field }
        return "\"" + field.replacingOccurrences(of: "\"", with: "\"\"") + "\""
    }

    /// A name every system takes for a file.
    static func fileName(_ name: String) -> String {
        let forbidden = CharacterSet(charactersIn: "/\\:*?\"<>|").union(.controlCharacters).union(.newlines)
        let cleaned = name.components(separatedBy: forbidden).joined(separator: "-")
            .trimmingCharacters(in: CharacterSet(charactersIn: ". ").union(.whitespaces))
        return cleaned.isEmpty ? "Playlist" : String(cleaned.prefix(80))
    }

    // MARK: What a file can bring back

    /// Nil for anything that isn't a YouTube video's: a song of the device has no meaning elsewhere.
    static func youTubeID(_ text: String?) -> String? {
        guard let text, text.count == 11,
              text.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "_" || $0 == "-") }) else { return nil }
        return text
    }

    /// Only YouTube's own pictures: a file made by someone else can't have Seaglass ask any other server for one.
    static func picture(_ text: String?) -> URL? {
        guard let text, let url = URL(string: text), url.scheme == "https", let host = url.host?.lowercased(),
              ["googleusercontent.com", "ggpht.com", "ytimg.com"].contains(where: { host == $0 || host.hasSuffix("." + $0) })
        else { return nil }
        return url
    }
}
