import Foundation

/// A song as the app knows it. Tracks coming from Last.fm have no `videoId`
/// until the player looks them up on YouTube Music.
struct Track: Codable, Hashable, Identifiable {
    var id: String
    var videoId: String?
    var title: String
    var artist: String
    var primaryArtist: String
    var album: String?
    var duration: TimeInterval?
    var artworkURL: URL?
    /// Original Last.fm identities, retained when YouTube uses a different title or artist.
    /// Optional so libraries saved by older versions still decode.
    var sourceIDs: [String]?
    /// YouTube Music pages of the first artist and of the album, when known ("Vai all'artista").
    var artistID: String?
    var albumID: String?
    /// The podcast (its "MPSP…" page) when this is one of its episodes: episodes play from where
    /// they were left and stay out of AutoMix, Last.fm, the history and the recommendations.
    var podcastID: String?

    var isPodcastEpisode: Bool { podcastID != nil }

    init(videoId: String?, title: String, artists: [String], album: String? = nil,
         duration: TimeInterval? = nil, artworkURL: URL? = nil, artistID: String? = nil, albumID: String? = nil) {
        let names = artists.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        self.videoId = videoId
        self.title = title
        self.artist = names.isEmpty ? String(localized: "Artista sconosciuto") : names.joined(separator: ", ")
        self.primaryArtist = names.first ?? ""
        self.album = album
        self.duration = duration
        self.artworkURL = artworkURL
        self.artistID = artistID
        self.albumID = albumID
        self.id = videoId ?? "\(names.first?.lowercased() ?? "")|\(title.lowercased())"
    }

    var subtitle: String {
        [artist, album].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    var mediumArtworkURL: URL? { artwork(pixels: 226) }
    var largeArtworkURL: URL? { artwork(pixels: 1080) }

    func artwork(pixels: Int) -> URL? { artworkURL?.artwork(pixels: pixels) }

    var shareURL: URL? {
        guard !isLocal else { return nil }
        return videoId.flatMap { URL(string: "https://music.youtube.com/watch?v=\($0)") }
    }

    /// A song from a file the user keeps on the device (see `LocalMusic`): its "video ID" is `local-`
    /// and 16 hexadecimal digits, 22 characters, never a YouTube one (those have 11).
    static let localPrefix = "local-"

    static func isLocalID(_ id: String) -> Bool { id.count == 22 && id.hasPrefix(localPrefix) }

    var isLocal: Bool { videoId.map(Track.isLocalID) ?? false }

    /// Metadata can identify an unresolved Last.fm song, but must never merge two
    /// different YouTube recordings (for example a studio and a live version).
    func isSameRecording(as other: Track) -> Bool {
        if let videoId, let otherID = other.videoId { return videoId == otherID }
        if id == other.id { return true }
        if videoId == nil, other.sourceIDs?.contains(id) == true { return true }
        if other.videoId == nil, sourceIDs?.contains(other.id) == true { return true }
        let artist = Self.identityText(self.primaryArtist)
        let title = Self.identityText(self.title)
        return !artist.isEmpty && !title.isEmpty
            && artist == Self.identityText(other.primaryArtist)
            && title == Self.identityText(other.title)
    }

    func retainingIdentity(of original: Track) -> Track {
        var result = self
        var aliases = Set(sourceIDs ?? [])
        aliases.formUnion(original.sourceIDs ?? [])
        if original.videoId == nil { aliases.insert(original.id) }
        result.sourceIDs = aliases.isEmpty ? nil : aliases.sorted()
        return result
    }

    /// Folded texts, kept because rows on screen compare unresolved songs with the whole library.
    private static let identityCache = NSCache<NSString, NSString>()

    private static func identityText(_ value: String) -> String {
        if let cached = identityCache.object(forKey: value as NSString) { return cached as String }
        let folded = value.folding(options: [.caseInsensitive, .diacriticInsensitive],
                                   locale: Locale(identifier: "en_US_POSIX"))
            .split(whereSeparator: \.isWhitespace).joined(separator: " ")
        identityCache.setObject(folded as NSString, forKey: value as NSString)
        return folded
    }

}

extension URL {
    /// The same YouTube Music picture at another size: its address carries one, as a `=wNNN-hNNN` suffix.
    func artwork(pixels: Int) -> URL {
        let string = absoluteString
        guard let range = string.range(of: #"=w\d+-h\d+"#, options: .regularExpression) else { return self }
        return URL(string: string.replacingCharacters(in: range, with: "=w\(pixels)-h\(pixels)")) ?? self
    }
}

extension Array where Element == Track {
    /// Keeps order, preferring the resolved copy of an unresolved duplicate.
    func uniqued() -> [Track] {
        var result: [Track] = []
        for track in self {
            if let position = result.firstIndex(where: { $0.isSameRecording(as: track) }) {
                if result[position].videoId == nil, track.videoId != nil {
                    result[position] = track.retainingIdentity(of: result[position])
                } else {
                    result[position] = result[position].retainingIdentity(of: track)
                }
            } else {
                result.append(track)
            }
        }
        return result
    }

    /// Replaces unresolved references and removes a duplicate of the chosen video,
    /// while preserving any other resolved video with matching title/artist.
    func reconciling(original: Track, resolved: Track) -> [Track] {
        let canonical = resolved.retainingIdentity(of: original)
        return map { track in
            if track.videoId != nil {
                return track.isSameRecording(as: canonical) ? canonical.retainingIdentity(of: track) : track
            }
            return track.isSameRecording(as: original) || track.isSameRecording(as: canonical)
                ? canonical.retainingIdentity(of: track) : track
        }.uniqued()
    }
}
