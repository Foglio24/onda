import Foundation
import SwiftUI

/// An album or an artist kept in the library: its YouTube Music page and what to show for it.
struct SavedItem: Codable, Hashable, Identifiable {
    /// The page's browse ID ("MPREb_…" an album, "UC…" an artist).
    let id: String
    var title: String
    /// An album's artist; empty for an artist.
    var subtitle: String
    var artworkURL: URL?
    var savedAt: Date
    /// An artist's best-known songs (a few), which the recommendations can start from: an artist
    /// followed and never played has no songs of theirs in the library.
    var tracks: [Track]?
}

/// The albums saved and the artists followed, in the Library. Kept on this device, like the podcasts
/// followed: the account syncs songs and playlists only. Saved from an album's or an artist's page,
/// or brought from Spotify (see `SpotifyAccountImport`); followed artists also count for the
/// recommendations (see `Recommendations.profile`).
@MainActor
final class SavedCatalog: ObservableObject {
    static let shared = SavedCatalog()

    @Published private(set) var albums: [SavedItem] = []
    @Published private(set) var artists: [SavedItem] = []
    /// Bumped on every change, so the recommendations know when to look again.
    private(set) var revision = 0

    private struct Saved: Codable {
        var albums: [SavedItem]
        var artists: [SavedItem]
    }

    private static var file: URL { Storage.support.appending(path: "saved-catalog.json") }

    private init() {
        if let data = try? Data(contentsOf: Self.file), let saved = try? JSONDecoder().decode(Saved.self, from: data) {
            albums = saved.albums
            artists = saved.artists
        }
    }

    // MARK: Albums

    func isSaved(album id: String) -> Bool { albums.contains { $0.id == id } }

    /// Saves an album (newest first); one already saved stays where it is.
    func save(album: SavedItem) {
        guard !album.id.isEmpty, !isSaved(album: album.id) else { return }
        albums.insert(album, at: 0)
        changed()
    }

    func removeAlbum(_ id: String) {
        albums.removeAll { $0.id == id }
        changed()
    }

    func removeAlbums(atOffsets offsets: IndexSet) {
        albums.remove(atOffsets: offsets)
        changed()
    }

    // MARK: Artists

    func isFollowing(artist id: String) -> Bool { artists.contains { $0.id == id } }

    /// Follows an artist (newest first); one already followed keeps its place, and gets the songs if it had none.
    func follow(artist: SavedItem) {
        guard !artist.id.isEmpty else { return }
        if let index = artists.firstIndex(where: { $0.id == artist.id }) {
            guard artists[index].tracks?.isEmpty ?? true, let tracks = artist.tracks, !tracks.isEmpty else { return }
            artists[index].tracks = tracks
        } else {
            artists.insert(artist, at: 0)
        }
        changed()
    }

    func unfollowArtist(_ id: String) {
        artists.removeAll { $0.id == id }
        changed()
    }

    func removeArtists(atOffsets offsets: IndexSet) {
        artists.remove(atOffsets: offsets)
        changed()
    }

    // MARK: Saving

    private func changed() {
        revision += 1
        guard let data = try? JSONEncoder().encode(Saved(albums: albums, artists: artists)) else { return }
        try? data.write(to: Self.file, options: .atomic)
    }
}
