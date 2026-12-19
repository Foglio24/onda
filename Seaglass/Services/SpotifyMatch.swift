import Foundation

/// Finding on YouTube Music, by name, what the user keeps on Spotify besides songs: a saved album, a
/// followed artist, a followed podcast. A wrong match is worse than none (it would put someone else's
/// album or artist in the library), so only names that agree are taken.
enum SpotifyMatch {
    /// Letters and digits only, without case or accents: "AC/DC" and "ac dc" are both "acdc".
    static func key(_ text: String) -> String {
        let folded = text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "en_US_POSIX"))
        return String(String.UnicodeScalarView(folded.unicodeScalars.filter(CharacterSet.alphanumerics.contains)))
    }

    /// An album's title without its edition: "Abbey Road (Remastered 2019)", "Abbey Road - Deluxe" and
    /// "Abbey Road [Live]" are all "Abbey Road".
    static func baseTitle(_ title: String) -> String {
        var result = title
        for marker in [" (", " [", " - "] {
            if let range = result.range(of: marker), range.lowerBound > result.startIndex {
                result = String(result[..<range.lowerBound])
            }
        }
        return result.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// The album among `candidates` (YouTube Music's title and subtitle, "Album • Daft Punk • 2013") with
    /// the same title, edition aside, by one of the same artists; else the same title alone when the
    /// album has no artist to compare. Nil when none agrees.
    static func album(title: String, artists: [String], candidates: [(title: String, subtitle: String)]) -> Int? {
        let wanted = key(baseTitle(title))
        guard !wanted.isEmpty else { return nil }
        let artistKeys = artists.map(key).filter { !$0.isEmpty }
        func sameTitle(_ candidate: (title: String, subtitle: String)) -> Bool {
            key(baseTitle(candidate.title)) == wanted || key(candidate.title) == key(title)
        }
        func byArtist(_ candidate: (title: String, subtitle: String)) -> Bool {
            let subtitle = key(candidate.subtitle)
            return artistKeys.contains { subtitle.contains($0) }
        }
        if let exact = candidates.firstIndex(where: { sameTitle($0) && byArtist($0) }) { return exact }
        if artistKeys.isEmpty { return candidates.firstIndex(where: sameTitle) }
        return nil
    }

    /// The candidate with the same name (an artist, a podcast); for a podcast, also one whose name
    /// contains the other's, when that is at least five letters long ("Il podcast di X" and "Il podcast
    /// di X - Rai Radio"). Nil when none agrees.
    static func name(_ name: String, candidates: [String], allowContaining: Bool = false) -> Int? {
        let wanted = key(name)
        guard !wanted.isEmpty else { return nil }
        let keys = candidates.map(key)
        if let exact = keys.firstIndex(of: wanted) { return exact }
        guard allowContaining else { return nil }
        return keys.firstIndex { candidate in
            let shorter = candidate.count < wanted.count ? candidate : wanted
            return shorter.count >= 5 && (candidate.contains(wanted) || wanted.contains(candidate))
        }
    }
}
