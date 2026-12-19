import SwiftUI

/// The albums saved in the library (see `SavedCatalog`), newest first.
struct SavedAlbumsView: View {
    @ObservedObject private var catalog = SavedCatalog.shared

    var body: some View {
        List {
            ForEach(catalog.albums) { album in
                NavigationLink { AlbumView(id: album.id) } label: {
                    SavedItemRow(item: album, round: false)
                }
                .listRowBackground(Color.clear)
            }
            .onDelete { catalog.removeAlbums(atOffsets: $0) }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background { BrowseBackground() }
        .overlay {
            if catalog.albums.isEmpty {
                ContentUnavailableView("Nessun album salvato", systemImage: "square.stack",
                                       description: Text("Tocca Salva nella pagina di un album, o importali dal tuo account Spotify."))
            }
        }
        .navigationTitle("Album")
    }
}

/// The artists followed (see `SavedCatalog`), newest first.
struct FollowedArtistsView: View {
    @ObservedObject private var catalog = SavedCatalog.shared

    var body: some View {
        List {
            ForEach(catalog.artists) { artist in
                NavigationLink { ArtistView(id: artist.id, name: artist.title) } label: {
                    SavedItemRow(item: artist, round: true)
                }
                .listRowBackground(Color.clear)
            }
            .onDelete { catalog.removeArtists(atOffsets: $0) }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background { BrowseBackground() }
        .overlay {
            if catalog.artists.isEmpty {
                ContentUnavailableView("Nessun artista seguito", systemImage: "music.mic",
                                       description: Text("Tocca Segui nella pagina di un artista, o importali dal tuo account Spotify."))
            }
        }
        .navigationTitle("Artisti")
    }
}

private struct SavedItemRow: View {
    let item: SavedItem
    let round: Bool

    var body: some View {
        HStack(spacing: 12) {
            CachedImage(url: item.artworkURL, pixels: 160) { Rectangle().fill(.quaternary) }
                .frame(width: 52, height: 52)
                .clipShape(round ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: 6)))
            VStack(alignment: .leading, spacing: 2) {
                Text(item.title).lineLimit(1)
                if !item.subtitle.isEmpty {
                    Text(item.subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
            }
        }
    }
}
