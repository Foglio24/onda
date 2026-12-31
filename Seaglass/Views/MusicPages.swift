import SwiftUI

/// An artist, album or playlist page, or a song's details, opened as a sheet from anywhere
/// (see `AppRouter.page`).
struct MusicPageSheet: View {
    let page: MusicPage
    @EnvironmentObject private var router: AppRouter

    var body: some View {
        NavigationStack {
            MusicPageView(page: page)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Fine") { router.page = nil }
                    }
                }
        }
        .presentationDetents(detents)
        // On an iPad a page opens as a large sheet, not a small window in the middle.
        .classicPageSheet(!isSongDetails)
        .sheet(item: router.addToPlaylistBinding(for: .page)) { track in
            AddToPlaylistSheet(track: track).appEnvironment()
        }
        .trackToasts(.page)
    }

    /// A song's details start at half height, like a card pulled up from the player.
    private var detents: Set<PresentationDetent> {
        isSongDetails ? [.medium, .large] : [.large]
    }

    private var isSongDetails: Bool {
        if case .song = page { return true }
        return false
    }
}

struct MusicPageView: View {
    let page: MusicPage

    var body: some View {
        switch page {
        case .artist(let id, let name): ArtistView(id: id, name: name)
        case .album(let id): AlbumView(id: id)
        case .playlist(let id, let title): RemotePlaylistView(id: id, title: title)
        case .podcast(let id): PodcastShowView(id: id)
        case .song(let track): SongInfoView(track: track)
        }
    }
}

/// Opens the item's page, or plays it when it is a song or video.
struct MusicLink<Label: View>: View {
    let item: MusicItem
    @ViewBuilder let label: Label
    private var player: PlayerController { .shared }

    var body: some View {
        if case .song(let track) = item.kind {
            Button { player.playRadio(from: track) } label: { label }
                .buttonStyle(.plain)
        } else if let page = MusicPage(item) {
            NavigationLink { MusicPageView(page: page) } label: { label }
                .buttonStyle(.plain)
        }
    }
}

/// Square card (round for artists) used in horizontal shelves.
struct MusicItemCard: View {
    let item: MusicItem
    var size: CGFloat = 140
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        VStack(alignment: item.isArtist ? .center : .leading, spacing: 6) {
            CachedImage(url: item.artworkURL, pixels: Int(size * 3)) {
                Rectangle().fill(.quaternary)
            }
            .frame(width: size, height: size)
            .clipShape(item.isArtist ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: style == .seaglass ? 20 : style.coverRadius(14))))
            Text(item.title)
                .font(.subheadline.weight(.semibold))
                .lineLimit(1)
            if !item.subtitle.isEmpty {
                Text(item.subtitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
        .frame(width: size, alignment: item.isArtist ? .center : .leading)
        .contentShape(.rect)
    }
}

/// A list row for an artist, album or playlist (search's top result). The list adds the chevron.
struct MusicItemRow: View {
    let item: MusicItem
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        HStack(spacing: 12) {
            CachedImage(url: item.artworkURL, pixels: 192) { Rectangle().fill(.quaternary) }
                .frame(width: 64, height: 64)
                .clipShape(item.isArtist ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: style == .seaglass ? 14 : style.coverRadius(10))))
            VStack(alignment: .leading, spacing: 2) {
                Text(item.title)
                    .font(.headline)
                    .lineLimit(1)
                Text(item.subtitle)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .contentShape(.rect)
    }
}

/// A horizontal row of cards with a title.
struct MusicShelfView: View {
    let title: String
    let items: [MusicItem]
    var size: CGFloat = 140

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title)
                .font(.title3.bold())
                .padding(.horizontal)
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(items) { item in
                        MusicLink(item: item) { MusicItemCard(item: item, size: size) }
                    }
                }
                .padding(.horizontal)
            }
            .scrollIndicators(.hidden)
        }
    }
}

/// Loading and failure states shared by the pages.
private struct PageState<Content: View>: View {
    let isLoaded: Bool
    let failure: String?
    let failureTitle: LocalizedStringKey
    @ViewBuilder let content: Content

    var body: some View {
        if isLoaded {
            content
        } else if let failure {
            ContentUnavailableView(failureTitle, systemImage: "wifi.exclamationmark", description: Text(failure))
                .padding(.top, 80)
        } else {
            ProgressView()
                .frame(maxWidth: .infinity)
                .padding(.top, 140)
        }
    }
}

// MARK: Artist

struct ArtistView: View {
    let id: String?
    let name: String

    private var player: PlayerController { .shared }
    @Environment(\.interfaceStyle) private var style
    @Environment(\.colorScheme) private var scheme
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @State private var tone: CoverTone?
    @State private var scroll = PageScroll()
    @State private var page: ArtistPage?
    @State private var failure: String?
    /// The page's own ID: an artist opened by name (a song from Last.fm) has none until it loads.
    @State private var browseID: String?
    @ObservedObject private var catalog = SavedCatalog.shared

    var body: some View {
        ScrollView {
            PageState(isLoaded: page != nil, failure: failure, failureTitle: "Artista non disponibile") {
                if let page { content(page) }
            }
        }
        .tracksPageScroll(scroll)
        .tint(style == .onda ? MaterialYou.primary : (style == .seaglass ? tone?.accent(scheme) ?? accent.color : accent.color))
        .background { CoverPageBackdrop(url: page?.artworkURL, scroll: scroll, tone: $tone) }
        .modifier(CoverPageTitle(title: page?.name ?? name, scroll: scroll))
        .task { await load() }
    }

    private func load() async {
        guard page == nil else { return }
        do {
            if let id {
                browseID = id
                page = try await InnerTube.shared.artist(id: id, name: name)
            } else {
                let found = try await InnerTube.shared.artistID(named: name)
                guard let found else { throw InnerTubeError.notFound }
                browseID = found
                page = try await InnerTube.shared.artist(found)
            }
        } catch {
            failure = error.localizedDescription
        }
    }

    /// Follows the artist (see `SavedCatalog`), with their best-known songs for the recommendations.
    private func toggleFollow(_ page: ArtistPage) {
        guard let browseID else { return }
        if catalog.isFollowing(artist: browseID) {
            catalog.unfollowArtist(browseID)
        } else {
            catalog.follow(artist: SavedItem(id: browseID, title: page.name, subtitle: "", artworkURL: page.artworkURL,
                                             savedAt: .now, tracks: Array(page.topSongs.prefix(5))))
        }
    }

    private func content(_ page: ArtistPage) -> some View {
        VStack(alignment: .leading, spacing: 28) {
            head(page)

            if !page.topSongs.isEmpty {
                VStack(alignment: .leading, spacing: 10) {
                    Text("Brani più ascoltati")
                        .font(.title3.bold())
                    ForEach(Array(page.topSongs.enumerated()), id: \.offset) { position, track in
                        TrackRow(track: track, swipe: .drag) {
                            player.play(page.topSongs, startAt: position, source: page.name)
                        }
                    }
                    if let playlist = page.songsPlaylistID {
                        NavigationLink {
                            RemotePlaylistView(id: playlist, title: String(localized: "\(page.name): tutti i brani"))
                        } label: {
                            Label("Tutti i brani", systemImage: "music.note.list")
                                .font(.subheadline.weight(.semibold))
                        }
                    }
                }
                .padding(.horizontal)
            }

            ForEach(page.shelves) { shelf in
                MusicShelfView(title: shelf.title, items: shelf.items)
            }

            if let about = page.about, !about.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Informazioni")
                        .font(.title3.bold())
                    Text(about)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .lineLimit(10)
                }
                .padding(.horizontal)
            }
        }
        .padding(.top, style == .onda ? 0 : 16)
        .padding(.bottom, 16)
    }

    @ViewBuilder private func head(_ page: ArtistPage) -> some View {
        if style == .onda {
            ondaHead(page)
        } else {
            CoverPageHeader(title: page.name, details: "", hasCover: page.artworkURL != nil) { size in
                CachedImage(url: page.artworkURL, pixels: 720) { Circle().fill(.quaternary) }
                    .frame(width: size, height: size)
                    .clipShape(.circle)
            } subtitle: {
                if let browseID {
                    let following = catalog.isFollowing(artist: browseID)
                    Button { toggleFollow(page) } label: {
                        Label(following ? "Seguito" : "Segui", systemImage: following ? "checkmark" : "plus")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Color.primary)
                    }
                    .styledButton()
                }
            } actions: {
                if let first = page.topSongs.first {
                    HStack(spacing: 10) {
                        if style.isFlat {
                            Button { player.playRadio(from: first) } label: {
                                Image(systemName: "dot.radiowaves.left.and.right").classicRowIcon()
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Text("Radio dell'artista"))
                        }
                        PlayShuffleButtons(tracks: page.topSongs, source: page.name)
                        if !style.isFlat {
                            Button { player.playRadio(from: first) } label: {
                                Image(systemName: "dot.radiowaves.left.and.right").roundGlass()
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Text("Radio dell'artista"))
                        }
                    }
                }
            }
            .padding(.horizontal)
        }
    }

    private func ondaHead(_ page: ArtistPage) -> some View {
        VStack(alignment: .leading, spacing: 15) {
            if let url = page.artworkURL {
                MaterialYou.surfaceLow
                    .aspectRatio(1.05, contentMode: .fit)
                    .overlay {
                        CachedImage(url: url, pixels: 1080) { MaterialYou.surfaceLow }
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                    .clipped()
                    .overlay(alignment: .bottom) {
                        LinearGradient(colors: [.clear, MaterialYou.surface], startPoint: .top, endPoint: .bottom)
                            .frame(height: 110)
                    }
                    .accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 12) {
                Text(page.name)
                    .font(.largeTitle.weight(.medium))
                    .foregroundStyle(MaterialYou.onSurface)
                    .accessibilityAddTraits(.isHeader)
                HStack(spacing: 6) {
                    if let browseID {
                        let following = catalog.isFollowing(artist: browseID)
                        Button { toggleFollow(page) } label: {
                            Text(following ? "Seguito" : "Segui")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(MaterialYou.onSecondaryContainer)
                                .padding(.horizontal, 12)
                                .frame(height: 44)
                                .background(MaterialYou.secondaryContainer, in: .capsule)
                        }
                        .buttonStyle(.plain)
                    }
                    Spacer(minLength: 0)
                    if let first = page.topSongs.first {
                        Button { player.playRadio(from: first) } label: {
                            Image(systemName: "dot.radiowaves.left.and.right")
                                .font(.body.weight(.medium))
                                .foregroundStyle(MaterialYou.onSecondaryContainer)
                                .frame(width: 40, height: 44)
                                .background(MaterialYou.secondaryContainer, in: .rect(cornerRadius: MaterialYou.small))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text("Radio dell'artista"))
                        PlayShuffleButtons(tracks: page.topSongs, source: page.name, fillsWidth: false)
                    }
                }
            }
            .padding(.horizontal, 16)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

}

// MARK: Album

struct AlbumView: View {
    let id: String

    private var player: PlayerController { .shared }
    @EnvironmentObject private var library: Library
    @State private var page: AlbumPage?
    @State private var failure: String?
    @State private var saved = false
    @State private var tone: CoverTone?
    @State private var scroll = PageScroll()
    @Environment(\.interfaceStyle) private var style
    @Environment(\.colorScheme) private var scheme
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @ObservedObject private var catalog = SavedCatalog.shared

    var body: some View {
        ScrollView {
            PageState(isLoaded: page != nil, failure: failure, failureTitle: "Album non disponibile") {
                if let page { content(page) }
            }
        }
        .tracksPageScroll(scroll)
        .tint(style == .onda ? MaterialYou.primary : (style == .seaglass ? tone?.accent(scheme) ?? accent.color : accent.color))
        .background { CoverPageBackdrop(url: page?.artworkURL, scroll: scroll, tone: $tone) }
        .modifier(CoverPageTitle(title: page?.title ?? "", scroll: scroll))
        .toolbar {
            if let page {
                if style == .seaglass, Distribution.current.allowsDownloads {
                    ToolbarItem(placement: .topBarTrailing) { CollectionDownloadIcon(tracks: page.tracks) }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    let inLibrary = catalog.isSaved(album: id)
                    Button {
                        if inLibrary {
                            catalog.removeAlbum(id)
                        } else {
                            catalog.save(album: SavedItem(id: id, title: page.title, subtitle: page.artist,
                                                          artworkURL: page.artworkURL, savedAt: .now))
                        }
                    } label: {
                        Label(inLibrary ? "Togli dagli album salvati" : "Salva nella libreria",
                              systemImage: inLibrary ? "bookmark.fill" : "bookmark")
                    }
                }
            }
        }
        .task {
            guard page == nil else { return }
            do {
                page = try await InnerTube.shared.album(id)
            } catch {
                failure = error.localizedDescription
            }
        }
    }

    private func content(_ page: AlbumPage) -> some View {
        VStack(alignment: .leading, spacing: 24) {
            if style == .onda { ondaHead(page) } else { head(page) }

            VStack(alignment: .leading, spacing: 10) {
                ForEach(Array(page.tracks.enumerated()), id: \.offset) { position, track in
                    HStack(spacing: 10) {
                        Text("\(position + 1)")
                            .font(.subheadline.monospacedDigit())
                            .foregroundStyle(.secondary)
                            .frame(width: 22)
                        TrackRow(track: track, swipe: .drag) {
                            player.play(page.tracks, startAt: position, source: page.title)
                        }
                    }
                }
            }
        }
        .padding()
        .readableWidth()
    }

    private func artistLink(_ page: AlbumPage) -> some View {
        NavigationLink {
            ArtistView(id: page.artistID, name: page.artist)
        } label: {
            Text(page.artist)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(Color.primary)
        }
        .buttonStyle(.plain)
    }

    private func details(_ page: AlbumPage) -> String {
        [page.kindAndYear, page.details].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    private func saveAsPlaylist(_ page: AlbumPage) {
        library.createPlaylist(named: page.title, tracks: page.tracks)
        saved = true
    }

    private func head(_ page: AlbumPage) -> some View {
        CoverPageHeader(title: page.title, details: details(page), hasCover: page.artworkURL != nil) { size in
            CachedImage(url: page.artworkURL, pixels: 720) { Rectangle().fill(.quaternary) }
                .frame(width: size, height: size)
                .clipShape(.rect(cornerRadius: style.coverRadius(28), style: .continuous))
        } subtitle: {
            artistLink(page)
        } actions: {
            HStack(spacing: style.isFlat ? 6 : 10) {
                if style.isFlat {
                    if Distribution.current.allowsDownloads {
                        CollectionDownloadIcon(tracks: page.tracks)
                            .buttonStyle(.plain)
                            .classicRowIcon()
                    }
                    SaveAsPlaylistButton(saved: saved) { saveAsPlaylist(page) }
                }
                PlayShuffleButtons(tracks: page.tracks, source: page.title)
                if !style.isFlat { SaveAsPlaylistButton(saved: saved) { saveAsPlaylist(page) } }
            }
        }
    }

    /// Onda's head: everything on a panel, the title and the artist on the left under the cover.
    private func ondaHead(_ page: AlbumPage) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            CachedImage(url: page.artworkURL, pixels: 720) { Rectangle().fill(.quaternary) }
                .frame(width: 230, height: 230)
                .clipShape(.rect(cornerRadius: style.coverRadius(22)))
                .frame(maxWidth: .infinity)
                .padding(.bottom, 6)
            Text(page.title)
                .font(.title.bold())
            artistLink(page)
            Text(details(page))
                .font(.subheadline)
                .foregroundStyle(.secondary)
            PlayShuffleButtons(tracks: page.tracks, source: page.title)
            HStack(spacing: 10) {
                if Distribution.current.allowsDownloads {
                    CollectionDownloadButton(tracks: page.tracks, compact: true)
                        .styledButton()
                }
                Button { saveAsPlaylist(page) } label: {
                    Label(saved ? "Salvato" : "Salva come playlist",
                          systemImage: saved ? "checkmark" : "text.badge.plus")
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 4)
                }
                .styledButton()
                .disabled(saved)
            }
        }
        .frame(maxWidth: .infinity)
        .modifier(BrowsePanel(featured: true))
    }
}

/// "Save as a playlist" as a symbol beside an album's or a playlist's play button.
private struct SaveAsPlaylistButton: View {
    let saved: Bool
    let action: () -> Void
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        Button(action: action) {
            let symbol = Image(systemName: saved ? "checkmark" : "text.badge.plus")
                .contentTransition(.symbolEffect(.replace))
            if style.isFlat { symbol.classicRowIcon(on: saved) } else { symbol.roundGlass() }
        }
        .buttonStyle(.plain)
        .disabled(saved)
        .accessibilityLabel(Text(saved ? "Salvato" : "Salva come playlist"))
    }
}

// MARK: YouTube playlist

/// A public YouTube Music playlist (an artist's songs, featured playlists), shown without importing it.
struct RemotePlaylistView: View {
    let id: String
    let title: String

    private var player: PlayerController { .shared }
    @EnvironmentObject private var library: Library
    @State private var tracks: [Track]?
    @State private var loadedTitle: String?
    @State private var failure: String?
    @State private var saved = false
    @State private var tone: CoverTone?
    @State private var scroll = PageScroll()
    @Environment(\.interfaceStyle) private var style
    @Environment(\.colorScheme) private var scheme
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink

    var body: some View {
        ScrollView {
            PageState(isLoaded: tracks != nil, failure: failure, failureTitle: "Playlist non disponibile") {
                if let tracks { content(tracks) }
            }
        }
        .tracksPageScroll(scroll)
        .tint(style == .onda ? MaterialYou.primary : (style == .seaglass ? tone?.accent(scheme) ?? accent.color : accent.color))
        .background { CoverPageBackdrop(url: tracks?.first?.coverURL, scroll: scroll, tone: $tone) }
        .modifier(CoverPageTitle(title: loadedTitle ?? title, scroll: scroll))
        .task {
            guard tracks == nil else { return }
            do {
                let result = try await InnerTube.shared.playlist(id: id)
                loadedTitle = result.title
                tracks = result.tracks
            } catch {
                failure = error.localizedDescription
            }
        }
    }

    private func content(_ tracks: [Track]) -> some View {
        let name = loadedTitle ?? title
        return VStack(alignment: .leading, spacing: 16) {
            if style == .onda { ondaHead(tracks) } else { head(tracks) }
            ForEach(Array(tracks.enumerated()), id: \.offset) { position, track in
                TrackRow(track: track, swipe: .drag) {
                    player.play(tracks, startAt: position, source: name)
                }
            }
        }
        .padding()
        .readableWidth()
    }

    private func save(_ tracks: [Track]) {
        library.createPlaylist(named: loadedTitle ?? title, tracks: tracks)
        saved = true
    }

    private func head(_ tracks: [Track]) -> some View {
        CoverPageHeader(title: loadedTitle ?? title, details: String(localized: "\(tracks.count) brani"),
                        hasCover: tracks.first?.coverURL != nil) { size in
            PlaylistArtwork(playlist: Playlist(id: UUID(), name: title, tracks: Array(tracks.prefix(4)), createdAt: .distantPast),
                            size: size, cornerRadius: 28)
        } subtitle: {
            EmptyView()
        } actions: {
            HStack(spacing: style.isFlat ? 6 : 10) {
                if style.isFlat { SaveAsPlaylistButton(saved: saved) { save(tracks) } }
                PlayShuffleButtons(tracks: tracks, source: loadedTitle ?? title)
                if !style.isFlat { SaveAsPlaylistButton(saved: saved) { save(tracks) } }
            }
        }
    }

    @ViewBuilder private func ondaHead(_ tracks: [Track]) -> some View {
        let name = loadedTitle ?? title
        Text(name)
            .font(.title2.bold())
        Text("\(tracks.count) brani")
            .font(.subheadline)
            .foregroundStyle(.secondary)
        PlayShuffleButtons(tracks: tracks, source: name)
        Button {
            save(tracks)
        } label: {
            Label(saved ? "Salvato" : "Salva come playlist", systemImage: saved ? "checkmark" : "text.badge.plus")
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity)
                .padding(.vertical, 4)
        }
        .styledButton()
        .disabled(saved)
    }
}
