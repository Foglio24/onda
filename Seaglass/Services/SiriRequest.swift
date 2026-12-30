import Foundation

/// What Siri was asked to play, and what that is in Seaglass: apart from Siri itself (`SiriPlayer`) so that it can
/// be checked. The words come from whoever speaks, so nothing here expects them to be written as in the library.
struct SiriRequest: Equatable, Sendable {
    enum Kind: Sendable { case any, song, album, artist, playlist, genre }

    var kind = Kind.any
    var name = ""
    var artist = ""
    var album = ""
    /// "La mia musica", "my music".
    var isMine = false

    enum Choice: Equatable {
        /// What was playing, or the listener's radio when nothing was.
        case resume
        case favourites
        /// One of the library's.
        case playlist(UUID)
        case song(title: String, artist: String)
        case album(String)
        case artist(String)
        /// Only its name was said: an artist called so, or else the song.
        case named(String)
        /// Someone else's playlist, on YouTube Music.
        case list(String)
        case genre(String)
    }

    /// `playlists` with songs in them, by name; `favourites`: what the liked songs are called in the app's language.
    func choice(playlists: [(id: UUID, name: String)], favourites: String) -> Choice {
        let name = clean(self.name), artist = clean(self.artist), album = clean(self.album)
        if kind == .genre, !name.isEmpty { return .genre(name) }
        if name.isEmpty {
            if !album.isEmpty { return .album(joined(album, artist)) }
            if !artist.isEmpty { return .artist(artist) }
            return isMine ? .favourites : .resume
        }
        let key = Self.key(name)
        if artist.isEmpty, kind == .any || kind == .playlist || kind == .song {
            // A playlist of one's own wins over a song called the same: whoever made it knows its name.
            if let own = playlists.first(where: { Self.key($0.name) == key }) { return .playlist(own.id) }
            if ([Self.key(favourites)] + Self.favourites).contains(key) { return .favourites }
        }
        switch kind {
        case .playlist:
            // "Estate" for "Estate 2026": the shortest name that has the words, unless they are too few to tell.
            let near = playlists.filter { key.count >= 4 && Self.key($0.name).contains(key) }.min { $0.name.count < $1.name.count }
            return near.map { .playlist($0.id) } ?? .list(name)
        case .album: return .album(joined(name, artist))
        case .artist: return .artist(name)
        case .song: return .song(title: name, artist: artist)
        case .any, .genre: return artist.isEmpty ? .named(name) : .song(title: name, artist: artist)
        }
    }

    private func clean(_ text: String) -> String { text.trimmingCharacters(in: .whitespacesAndNewlines) }
    private func joined(_ first: String, _ second: String) -> String { second.isEmpty ? first : "\(first) \(second)" }

    /// Case, accents, spaces, punctuation and emoji don't count: nobody says them.
    static func key(_ text: String) -> String {
        let folded = text.folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil)
        return String(String.UnicodeScalarView(folded.unicodeScalars.filter(CharacterSet.alphanumerics.contains)))
    }

    /// Other ways to say the liked songs, whatever Seaglass's language is.
    private static let favourites = ["preferiti", "i miei preferiti", "brani preferiti", "i miei brani preferiti", "canzoni preferite",
                                     "le mie canzoni preferite", "brani che mi piacciono", "favorites", "favourites", "my favorites", "my favourites",
                                     "favorite songs", "favourite songs", "liked songs", "my liked songs"].map(key)
}
