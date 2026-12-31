import SwiftUI
import UniformTypeIdentifiers

struct LibraryView: View {
    @Environment(\.interfaceStyle) private var style
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: DownloadManager
    @EnvironmentObject private var router: AppRouter
    @ObservedObject private var importer = PlaylistImporter.shared
    @ObservedObject private var podcasts = PodcastLibrary.shared
    @ObservedObject private var local = LocalMusic.shared
    @ObservedObject private var catalog = SavedCatalog.shared
    @State private var showDownloads = false
    /// Cronologia opened directly, only by CI (see `LaunchScene.opensHistory`).
    @State private var showHistory = false
    /// Opened directly only by CI (see `LaunchScene.opensPlaylistInLibrary`).
    @State private var openedPlaylist: UUID?
    /// A smart collection opened directly, only by CI (see `LaunchScene.opensSmartCollection`).
    @State private var openedCollection: SmartCollectionKind?
    @State private var showNewPlaylist = false
    @State private var showImport = false
    @State private var newName = ""
    @State private var importLink = ""
    @State private var errorText: String?
    @State private var importResult: Playlist?
    @State private var importSuccess: String?
    @State private var showImportFile = false
    /// The monthly recap (see `MonthlyRecapView`).
    @State private var showRecap = false
    @State private var showSpotifyAccount = false
    @State private var spotifyResult: SpotifyAccountImport.Result?
    /// What an import from the Spotify account brought, when it was more than one playlist.
    @State private var spotifySummary: String?
    @State private var showYouTubeAccount = false
    /// How many playlists an import from the YouTube account made or updated.
    @State private var youtubeImported: Int?
    @ObservedObject private var account = AccountService.shared
    @State private var paywall: PremiumFeature?
    @State private var showFilePlaylists = false
    @State private var exported: ExportedFile?
    @State private var filePlaylists: [PlaylistImportSource] = []
    /// Classic library filter chip (nil = everything).
    @State private var filter: LibraryFilter?
    /// Seaglass's library shows one kind at a time, under the four tiles.
    @State private var shown: LibraryFilter = .playlists
    @AppStorage(Preferences.libraryGrid) private var grid = true
    /// Onda's library as a list instead of its grid, until the app closes.
    @State private var ondaList = false
    @State private var deleting: Playlist?
    @Environment(\.horizontalSizeClass) private var sizeClass

    private enum LibraryFilter: Hashable {
        case playlists, albums, artists, podcasts, local, smart
    }

    /// The classic style, on the iPhone, the iPad and the Mac alike.
    private var classicPhone: Bool { style.isFlat }

    /// Covers in a grid, unless asked for the list.
    private var showsGrid: Bool { style == .onda ? !ondaList : grid }

    private func toggleGrid() {
        withAnimation(.smooth(duration: 0.3)) {
            if style == .onda { ondaList.toggle() } else { grid.toggle() }
        }
    }

    /// Favourites' heart: violet as the common streaming apps' in Classico, the violet of the wave in Onda.
    private var likedTint: Color {
        style == .onda ? MaterialYou.tertiary : Color(red: 0.45, green: 0.20, blue: 0.85)
    }

    private var titleMode: ToolbarTitleDisplayMode {
        if classicPhone { return .inline }
        // On a Mac and an iPad under the bar, where an iPad has the tabs.
        return ProcessInfo.processInfo.isMacCatalystApp || sizeClass == .regular ? .large : .inlineLarge
    }

    private var asksToDelete: Binding<Bool> {
        Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })
    }

    /// The page itself, with its title and buttons (`body` adds the sheets and the alerts: all in one,
    /// it was too much for the compiler).
    private var page: some View {
        Group {
            if style == .onda {
                classicBody
                    .classicHeader {
                        MaterialPageHeader(title: "Libreria") { addMenu }
                    }
            } else if classicPhone {
                classicBody
                    .classicHeader { classicHeaderView }
            } else {
                seaglassBody
            }
        }
        .scrollContentBackground(.hidden)
        .background { BrowseBackground() }
        .navigationTitle(classicPhone ? "" : String(localized: "Libreria"))
        .toolbarTitleDisplayMode(titleMode)
        .toolbar {
            if !classicPhone {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button(action: toggleGrid) {
                        Label(showsGrid ? "Elenco" : "Griglia", systemImage: showsGrid ? "list.bullet" : "square.grid.2x2")
                    }
                    addMenu
                }
            }
        }
        .confirmationDialog("Eliminare questa playlist?", isPresented: asksToDelete, titleVisibility: .visible,
                            presenting: deleting) { playlist in
            Button("Elimina", role: .destructive) { withAnimation { library.deletePlaylist(playlist.id) } }
        } message: { playlist in
            Text(verbatim: playlist.name)
        }
    }

    var body: some View {
        NavigationStack {
            // Apart from the import's own file panel, below: a view has one of them.
            page.exports($exported)
            // Opened directly only by the CI screenshots (see `LaunchScene`).
            .navigationDestination(isPresented: $showDownloads) { DownloadsView() }
            .navigationDestination(isPresented: $showHistory) { TrackCollectionView(collection: .history) }
            .task {
                if LaunchScene.opensDownloads { showDownloads = true }
                if LaunchScene.opensHistory { showHistory = true }
                if LaunchScene.opensPlaylistInLibrary { openedPlaylist = LaunchScene.longPlaylistID ?? library.playlists.first?.id }
                if let kind = LaunchScene.opensSmartCollection { openedCollection = kind }
                if LaunchScene.opensRecap { showRecap = true }
                if LaunchScene.opensMixOrder, let playlist = await LaunchScene.mixOrderPlaylist?.value {
                    openedPlaylist = playlist.id
                }
            }
            .navigationDestination(item: $openedPlaylist) { PlaylistDetailView(playlistID: $0) }
            .navigationDestination(item: $openedCollection) { SmartCollectionView(kind: $0) }
            .alert("Nuova playlist", isPresented: $showNewPlaylist) {
                TextField("Nome", text: $newName)
                Button("Crea") { library.createPlaylist(named: newName) }
                Button("Annulla", role: .cancel) {}
            }
            .premiumPaywall($paywall)
            .alert("Importa playlist", isPresented: $showImport) {
                TextField("Link della playlist", text: $importLink)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button("Importa") { importPlaylist() }
                Button("Annulla", role: .cancel) {}
            } message: {
                Text("Incolla il link di una playlist o di un album pubblico di Spotify, Apple Music, YouTube o YouTube Music. Le playlist di Spotify restano sincronizzate: i brani aggiunti o tolti lì cambiano anche qui.")
            }
            .alert("Ops", isPresented: Binding(get: { errorText != nil }, set: { if !$0 { errorText = nil } })) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(errorText ?? "")
            }
            .alert("Playlist importata", isPresented: Binding(get: { importSuccess != nil },
                                                              set: { if !$0 { importSuccess = nil } })) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(importSuccess ?? "")
            }
            .alert("Importato da Spotify", isPresented: Binding(get: { spotifySummary != nil },
                                                                set: { if !$0 { spotifySummary = nil } })) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(spotifySummary ?? "")
            }
            .alert("Account YouTube", isPresented: Binding(get: { youtubeImported != nil },
                                                           set: { if !$0 { youtubeImported = nil } })) {
                Button("OK", role: .cancel) {}
            } message: {
                Text("Playlist importate: \(youtubeImported ?? 0)")
            }
            .fileImporter(isPresented: $showImportFile, allowedContentTypes: [.json, .commaSeparatedText, .plainText]) { result in
                importFile(result)
            }
            .sheet(item: $importResult) { playlist in
                NavigationStack {
                    PlaylistImportReviewView(playlistID: playlist.id)
                        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Fine") { importResult = nil } } }
                }
                .appEnvironment()
            }
            .sheet(isPresented: $showRecap) {
                MonthlyRecapView()
                    .appEnvironment()
                    .classicPageSheet(ProcessInfo.processInfo.isMacCatalystApp)
            }
            .sheet(isPresented: $showSpotifyAccount, onDismiss: showSpotifyResult) {
                SpotifyImportSheet { spotifyResult = $0 }
                    .appEnvironment()
            }
            .sheet(isPresented: $showYouTubeAccount) {
                YouTubeImportSheet { youtubeImported = $0.count }
                    .appEnvironment()
            }
            .sheet(isPresented: $showFilePlaylists) {
                NavigationStack {
                    List(filePlaylists) { source in
                        Button {
                            showFilePlaylists = false
                            importFilePlaylist(source)
                        } label: {
                            HStack {
                                Text(source.name)
                                Spacer()
                                Text("\(source.rows.count) brani").foregroundStyle(.secondary)
                            }
                        }
                    }
                    .navigationTitle("Scegli una playlist")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Annulla") { showFilePlaylists = false } } }
                }
                .appEnvironment()
            }
        }
    }

    /// The classic library's header: profile and title on the left, search and new playlist on the right.
    private var classicHeaderView: some View {
        ClassicHeader(title: "La tua libreria") {
            // A Mac has Cerca in its sidebar.
            if !ProcessInfo.processInfo.isMacCatalystApp {
                Button { router.pendingTab = .search } label: {
                    Image(systemName: "magnifyingglass")
                }
                .accessibilityLabel(Text("Cerca"))
            }
            addMenu
        }
    }

    /// A new playlist, or one from elsewhere.
    private var addMenu: some View {
        Menu {
            Button { newName = ""; showNewPlaylist = true } label: {
                Label("Nuova playlist", systemImage: "plus")
            }
            Button {
                guard account.unlocks(.playlistLinks) else { paywall = .playlistLinks; return }
                importLink = ""; showImport = true
            } label: {
                Label("Importa da Spotify, Apple Music o YouTube", systemImage: "square.and.arrow.down")
            }
            Button {
                guard account.unlocks(.playlistLinks) else { paywall = .playlistLinks; return }
                showSpotifyAccount = true
            } label: {
                Label("Importa dal tuo account Spotify", systemImage: "person.crop.circle.badge.plus")
            }
            // Free, as YouTube links are; offered once the account service can link YouTube.
            if account.youtubeEnabled {
                Button { showYouTubeAccount = true } label: {
                    Label("Importa dal tuo account YouTube", systemImage: "play.rectangle.on.rectangle")
                }
            }
            Button { showImportFile = true } label: {
                Label("Importa playlist da file", systemImage: "doc.badge.plus")
            }
            if !library.playlists.isEmpty || !library.liked.isEmpty {
                Divider()
                Button { exported = .library(library) } label: {
                    Label("Esporta la libreria in un file", systemImage: "doc.badge.arrow.up")
                }
            }
        } label: {
            Image(systemName: "plus")
        }
        .accessibilityLabel(Text("Nuova playlist"))
    }

    // MARK: Seaglass

    private var wide: Bool { CoverPageLayout.isWide(sizeClass) }
    private var margin: CGFloat {
        if ProcessInfo.processInfo.isMacCatalystApp { return 28 }
        // Where the system puts the page's large title.
        return sizeClass == .regular ? 20 : 16
    }

    /// Seaglass: the user's own songs on four tiles of glass, then what they saved as covers, one kind at
    /// a time.
    private var seaglassBody: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 20) {
                seaglassTiles
                    .padding(.horizontal, margin)
                if let status = importer.status {
                    importRow(status)
                        .padding(.horizontal, margin)
                }
                seaglassFilters
                seaglassContent
                    .padding(.horizontal, margin)
            }
            .padding(.top, 10)
            .padding(.bottom, 24)
        }
    }

    private func importRow(_ status: String) -> some View {
        HStack(spacing: 10) {
            ProgressView()
            Text(status).font(.subheadline).foregroundStyle(.secondary)
        }
    }

    private var seaglassTiles: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12), count: wide ? 4 : 2), spacing: 12) {
            NavigationLink { TrackCollectionView(collection: .liked) } label: {
                tile("Preferiti", symbol: "heart.fill", tint: .pink, count: library.liked.count)
            }
            if library.showsDownloads {
                NavigationLink { DownloadsView() } label: {
                    if downloads.batchTotal > 0 {
                        tile("Download", symbol: "arrow.down", tint: .blue,
                             detail: String(localized: "\(downloads.batchTotal - downloads.batchDone) in corso"),
                             progress: downloads.batchFraction)
                    } else {
                        tile("Download", symbol: "arrow.down", tint: .blue, count: library.downloads.count)
                    }
                }
            } else {
                // Four tiles in any case, as many as the grid's columns ask for.
                NavigationLink { PodcastsView() } label: {
                    tile("Podcast", symbol: "mic.fill", tint: .purple,
                         detail: String(localized: "\(podcasts.followed.count) seguiti"))
                }
            }
            NavigationLink { TrackCollectionView(collection: .history) } label: {
                tile("Cronologia", symbol: "clock.fill", tint: .orange, count: library.history.count)
            }
            NavigationLink { LocalMusicView() } label: {
                tile("File locali", symbol: "internaldrive.fill", tint: .teal, count: local.tracks.count)
            }
        }
        .buttonStyle(.browsePress)
    }

    private func tile(_ title: LocalizedStringKey, symbol: String, tint: Color, count: Int) -> some View {
        tile(title, symbol: symbol, tint: tint, detail: String(localized: "\(count) brani"))
    }

    private func tile(_ title: LocalizedStringKey, symbol: String, tint: Color, detail: String,
                      progress: Double? = nil) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Group {
                if let progress {
                    ProgressRing(value: progress, size: 20, showsStop: false)
                } else {
                    Image(systemName: symbol).font(.title3.weight(.semibold))
                }
            }
            .foregroundStyle(tint)
            .tint(tint)
            .frame(height: 24)
            VStack(alignment: .leading, spacing: 1) {
                Text(title)
                    .font(.callout.weight(.semibold))
                    .minimumScaleFactor(0.8)
                Text(detail)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }
            .lineLimit(1)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(.rect(cornerRadius: 26))
        .glassEffect(.regular.interactive(), in: .rect(cornerRadius: 26, style: .continuous))
    }

    @ViewBuilder private var seaglassFilters: some View {
        let chips = HStack(spacing: 8) {
            chip("Playlist", .playlists)
            chip("Album", .albums)
            chip("Artisti", .artists)
            chip("Podcast", .podcasts)
            chip("Raccolte intelligenti", .smart)
        }
        ScrollView(.horizontal) {
            chips
                .padding(.horizontal, margin)
                // Room for the glass as it swells under the finger.
                .padding(.vertical, 6)
        }
        .scrollIndicators(.hidden)
        .scrollClipDisabled()
        .padding(.vertical, -6)
    }

    private func chip(_ title: LocalizedStringKey, _ kind: LibraryFilter) -> some View {
        Button { withAnimation(.smooth(duration: 0.25)) { shown = kind } } label: {
            GlassChip(title: Text(title), selected: shown == kind)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(shown == kind ? .isSelected : [])
    }

    @ViewBuilder private var seaglassContent: some View {
        switch shown {
        case .playlists, .local:
            if library.playlists.isEmpty {
                VStack(spacing: 16) {
                    Text("Crea una playlist qui, oppure dal tasto ··· accanto a qualsiasi brano.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                    Button { newName = ""; showNewPlaylist = true } label: {
                        Label("Nuova playlist", systemImage: "plus").font(.subheadline.weight(.semibold))
                    }
                    .styledButton()
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 32)
            } else {
                covers {
                    ForEach(sortedPlaylists) { playlist in
                        NavigationLink { PlaylistDetailView(playlistID: playlist.id) } label: {
                            cover(playlist.name, String(localized: "\(playlist.tracks.count) brani")) {
                                PlaylistArtwork(playlist: playlist, cornerRadius: 0)
                            }
                        }
                        .contextMenu { deleteButton(playlist) }
                    }
                }
            }
        case .albums:
            if catalog.albums.isEmpty {
                ContentUnavailableView("Nessun album salvato", systemImage: "square.stack",
                                       description: Text("Tocca Salva nella pagina di un album, o importali dal tuo account Spotify."))
            } else {
                covers {
                    ForEach(catalog.albums) { album in
                        NavigationLink { AlbumView(id: album.id) } label: {
                            cover(album.title, album.subtitle) { picture(album.artworkURL) }
                        }
                        .contextMenu { removeButton(album) }
                    }
                }
            }
        case .artists:
            if catalog.artists.isEmpty {
                ContentUnavailableView("Nessun artista seguito", systemImage: "music.mic",
                                       description: Text("Tocca Segui nella pagina di un artista, o importali dal tuo account Spotify."))
            } else {
                covers {
                    ForEach(catalog.artists) { artist in
                        NavigationLink { ArtistView(id: artist.id, name: artist.title) } label: {
                            cover(artist.title, nil, round: true) { picture(artist.artworkURL) }
                        }
                        .contextMenu { unfollowButton(artist) }
                    }
                }
            }
        case .podcasts:
            covers {
                // The page with the suggestions, the topics and the search.
                NavigationLink { PodcastsView() } label: {
                    cover(String(localized: "Podcast e puntate"), nil) {
                        SymbolArtwork(symbol: "mic.fill", tint: .purple, large: showsGrid)
                    }
                }
                ForEach(podcasts.followed) { show in
                    NavigationLink { PodcastShowView(id: show.id) } label: {
                        cover(show.title, show.author) { picture(show.artworkURL) }
                    }
                }
            }
        case .smart:
            covers {
                ForEach(SmartCollectionKind.shown(in: library)) { kind in
                    NavigationLink { SmartCollectionView(kind: kind) } label: {
                        cover(kind.title, String(localized: "\(SmartCollectionSource.tracks(kind).count) brani")) {
                            SymbolArtwork(symbol: kind.symbol, tint: kind.tint, large: showsGrid)
                        }
                    }
                }
                Button { showRecap = true } label: {
                    cover(String(localized: "Riepilogo del mese"), String(localized: "Scheda da salvare o condividere")) {
                        SymbolArtwork(symbol: "chart.bar.fill", tint: .orange, large: showsGrid)
                    }
                }
            }
        }
    }

    private func picture(_ url: URL?) -> some View {
        CachedImage(url: url, pixels: showsGrid ? 540 : 200) { Rectangle().fill(.quaternary) }
    }

    /// The covers two to a row (more on an iPad or a Mac), or one under the other.
    @ViewBuilder private func covers<Covers: View>(@ViewBuilder _ content: () -> Covers) -> some View {
        let columns = showsGrid
            ? (wide ? [GridItem(.adaptive(minimum: 170, maximum: 240), spacing: 20, alignment: .top)]
                    : Array(repeating: GridItem(.flexible(), spacing: 16, alignment: .top), count: 2))
            : [GridItem(.flexible())]
        LazyVGrid(columns: columns, alignment: .leading, spacing: showsGrid ? 22 : 14) { content() }
            .buttonStyle(.browsePress)
    }

    @ViewBuilder private func cover<Artwork: View>(_ title: String, _ subtitle: String?, round: Bool = false,
                                                   @ViewBuilder artwork: () -> Artwork) -> some View {
        if showsGrid {
            CoverCard(title: title, subtitle: subtitle, size: nil, round: round, artwork: artwork)
        } else {
            HStack(spacing: 14) {
                Color.clear
                    .frame(width: 58, height: 58)
                    .overlay { artwork() }
                    .clipShape(round ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: 14, style: .continuous)))
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.body.weight(.medium))
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                .lineLimit(1)
                Spacer(minLength: 0)
            }
            .contentShape(.rect)
        }
    }

    // MARK: Removing, from a cover's menu

    private func deleteButton(_ playlist: Playlist) -> some View {
        Button(role: .destructive) { deleting = playlist } label: { Label("Elimina playlist", systemImage: "trash") }
    }

    private func removeButton(_ album: SavedItem) -> some View {
        Button(role: .destructive) { withAnimation { catalog.removeAlbum(album.id) } } label: {
            Label("Togli dagli album salvati", systemImage: "bookmark.slash")
        }
    }

    private func unfollowButton(_ artist: SavedItem) -> some View {
        Button(role: .destructive) { withAnimation { catalog.unfollowArtist(artist.id) } } label: {
            Label("Rimuovi", systemImage: "person.badge.minus")
        }
    }

    // MARK: Classico and Onda

    /// Classic: filter pills, Recenti + grid toggle, dense list like the common streaming apps.
    @ViewBuilder private var classicBody: some View {
        if showsGrid {
            // The grid outside a list: in one, every cover's link had a disclosure arrow beside it.
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    classicFilters
                        .padding(.top, 8)
                        .padding(.bottom, 4)
                    if style == .classic, let status = importer.status {
                        importRow(status)
                            .padding(.horizontal, 16)
                            .padding(.top, 8)
                    }
                    classicSortRow
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                    classicGrid
                        .padding(.horizontal, 16)
                        .padding(.top, 8)
                        .padding(.bottom, 16)
                    if style == .onda {
                        Button {
                            newName = ""
                            showNewPlaylist = true
                        } label: {
                            Label("Nuova playlist", systemImage: "plus")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(MaterialYou.onPrimaryContainer)
                                .padding(.horizontal, 16)
                                .frame(height: 48)
                                .background(MaterialYou.primaryContainer, in: .capsule)
                        }
                        .buttonStyle(.plain)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        .padding(.horizontal, 16)
                        .padding(.bottom, 16)
                    }
                }
            }
        } else {
            List {
                Section {
                    classicFilters
                        .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 4, trailing: 0))
                    classicSortRow
                        .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 8, trailing: 16))
                }
                .classicRows(true)

                Section {
                    classicListRows
                }
                .classicRows(true)
            }
            .modifier(ClassicList(classic: true))
        }
    }

    @ViewBuilder private var classicListRows: some View {
        if shows(.playlists) {
            NavigationLink { TrackCollectionView(collection: .liked) } label: {
                classicLibraryRow(
                    title: String(localized: "Brani che ti piacciono"),
                    subtitle: playlistSubtitle(library.liked.count),
                    pinned: true
                ) {
                    SymbolArtwork(symbol: "heart.fill",
                                  tint: likedTint)
                }
            }
            if library.showsDownloads {
                NavigationLink { DownloadsView() } label: {
                    classicLibraryRow(
                        title: String(localized: "Download"),
                        subtitle: String(localized: "\(library.downloads.count) brani")
                    ) {
                        SymbolArtwork(symbol: "arrow.down.circle.fill", tint: .blue)
                    }
                }
            }
            NavigationLink { TrackCollectionView(collection: .history) } label: {
                classicLibraryRow(
                    title: String(localized: "Cronologia"),
                    subtitle: String(localized: "\(library.history.count) brani")
                ) {
                    SymbolArtwork(symbol: "clock.fill", tint: .orange)
                }
            }
        }
        if shows(.playlists) {
            ForEach(SmartCollectionKind.shown(in: library)) { kind in
                NavigationLink { SmartCollectionView(kind: kind) } label: {
                    classicLibraryRow(
                        title: kind.title,
                        subtitle: String(localized: "Raccolta intelligente · \(SmartCollectionSource.tracks(kind).count) brani")
                    ) {
                        SymbolArtwork(symbol: kind.symbol, tint: kind.tint)
                    }
                }
            }
        }
        if shows(.playlists) {
            Button { showRecap = true } label: {
                classicLibraryRow(
                    title: String(localized: "Riepilogo del mese"),
                    subtitle: String(localized: "Scheda da salvare o condividere")
                ) {
                    SymbolArtwork(symbol: "chart.bar.doc.horizontal.fill", tint: .orange)
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
        }
        if shows(.local) {
            NavigationLink { LocalMusicView() } label: {
                classicLibraryRow(
                    title: String(localized: "File locali"),
                    subtitle: String(localized: "\(local.tracks.count) brani")
                ) {
                    SymbolArtwork(symbol: "internaldrive.fill", tint: .teal)
                }
            }
        }
        if shows(.podcasts) {
            NavigationLink { PodcastsView() } label: {
                classicLibraryRow(
                    title: String(localized: "Podcast"),
                    subtitle: String(localized: "\(podcasts.followed.count) seguiti")
                ) {
                    SymbolArtwork(symbol: "mic.fill", tint: .purple)
                }
            }
        }
        if shows(.artists) {
            ForEach(catalog.artists) { artist in
                NavigationLink { ArtistView(id: artist.id, name: artist.title) } label: {
                    classicLibraryRow(title: artist.title, subtitle: String(localized: "Artista")) {
                        CachedImage(url: artist.artworkURL, pixels: 200) { Circle().fill(ClassicPalette.elevated) }
                            .clipShape(.circle)
                    }
                }
            }
            .onDelete { catalog.removeArtists(atOffsets: $0) }
        }
        if shows(.albums) {
            ForEach(catalog.albums) { album in
                NavigationLink { AlbumView(id: album.id) } label: {
                    classicLibraryRow(title: album.title, subtitle: String(localized: "Album · \(album.subtitle)")) {
                        CachedImage(url: album.artworkURL, pixels: 200) { Rectangle().fill(ClassicPalette.elevated) }
                    }
                }
            }
            .onDelete { catalog.removeAlbums(atOffsets: $0) }
        }
        if shows(.playlists) {
            ForEach(sortedPlaylists) { playlist in
                NavigationLink { PlaylistDetailView(playlistID: playlist.id) } label: {
                    classicLibraryRow(
                        title: playlist.name,
                        subtitle: playlistSubtitle(playlist.tracks.count)
                    ) {
                        PlaylistArtwork(playlist: playlist, cornerRadius: 4)
                    }
                }
                // Recent order can differ from storage order. Confirm the very playlist shown in this row.
                .swipeActions { deleteButton(playlist) }
            }
        }
    }

    private func playlistSubtitle(_ count: Int) -> String {
        String(localized: "Playlist · \(count) brani")
    }

    private var classicGrid: some View {
        let columns = wide
            ? [GridItem(.adaptive(minimum: 150, maximum: 220), spacing: 16, alignment: .top)]
            : Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: 3)
        return LazyVGrid(columns: columns,
                         spacing: style == .onda ? 12 : 16) {
            if shows(.playlists) {
                NavigationLink { TrackCollectionView(collection: .liked) } label: {
                    classicGridCell(title: String(localized: "Brani che ti piacciono"),
                                    subtitle: playlistSubtitle(library.liked.count)) {
                        SymbolArtwork(symbol: "heart.fill", tint: likedTint, large: style == .classic)
                    }
                }
                .buttonStyle(.plain)
                if style == .classic, library.showsDownloads {
                    NavigationLink { DownloadsView() } label: {
                        classicGridCell(title: String(localized: "Download"),
                                        subtitle: String(localized: "\(library.downloads.count) brani")) {
                            SymbolArtwork(symbol: "arrow.down", tint: .blue, large: true)
                        }
                    }
                    .buttonStyle(.plain)
                }
                ForEach(sortedPlaylists) { playlist in
                    NavigationLink { PlaylistDetailView(playlistID: playlist.id) } label: {
                        classicGridCell(title: playlist.name, subtitle: playlistSubtitle(playlist.tracks.count)) {
                            PlaylistArtwork(playlist: playlist, cornerRadius: 4)
                        }
                    }
                    .buttonStyle(.plain)
                    .contextMenu { deleteButton(playlist) }
                }
            }
            if shows(.albums) {
                ForEach(catalog.albums) { album in
                    NavigationLink { AlbumView(id: album.id) } label: {
                        classicGridCell(title: album.title, subtitle: String(localized: "Album · \(album.subtitle)")) {
                            CachedImage(url: album.artworkURL, pixels: 300) { Rectangle().fill(ClassicPalette.elevated) }
                        }
                    }
                    .buttonStyle(.plain)
                    .contextMenu { removeButton(album) }
                }
            }
            if shows(.artists) {
                ForEach(catalog.artists) { artist in
                    NavigationLink { ArtistView(id: artist.id, name: artist.title) } label: {
                        classicGridCell(title: artist.title, subtitle: String(localized: "Artista")) {
                            CachedImage(url: artist.artworkURL, pixels: 300) { Circle().fill(ClassicPalette.elevated) }
                                .clipShape(.circle)
                        }
                    }
                    .buttonStyle(.plain)
                    .contextMenu { unfollowButton(artist) }
                }
            }
            if shows(.podcasts) {
                if style == .classic {
                    // The page with the suggestions, the topics and the search.
                    NavigationLink { PodcastsView() } label: {
                        classicGridCell(title: String(localized: "Podcast"),
                                        subtitle: String(localized: "\(podcasts.followed.count) seguiti")) {
                            SymbolArtwork(symbol: "mic.fill", tint: .purple, large: true)
                        }
                    }
                    .buttonStyle(.plain)
                }
                ForEach(podcasts.followed) { show in
                    NavigationLink { PodcastShowView(id: show.id) } label: {
                        classicGridCell(title: show.title, subtitle: String(localized: "Podcast")) {
                            CachedImage(url: show.artworkURL, pixels: 300) {
                                Rectangle().fill(ClassicPalette.elevated)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            if shows(.local) {
                NavigationLink { LocalMusicView() } label: {
                    classicGridCell(title: String(localized: "File locali"),
                                    subtitle: String(localized: "\(local.tracks.count) brani")) {
                        SymbolArtwork(symbol: "internaldrive.fill", tint: .teal, large: style == .classic)
                    }
                }
                .buttonStyle(.plain)
            }
            if style == .classic, shows(.playlists) {
                NavigationLink { TrackCollectionView(collection: .history) } label: {
                    classicGridCell(title: String(localized: "Cronologia"),
                                    subtitle: String(localized: "\(library.history.count) brani")) {
                        SymbolArtwork(symbol: "clock.fill", tint: .orange, large: true)
                    }
                }
                .buttonStyle(.plain)
                ForEach(SmartCollectionKind.shown(in: library)) { kind in
                    NavigationLink { SmartCollectionView(kind: kind) } label: {
                        classicGridCell(title: kind.title,
                                        subtitle: String(localized: "\(SmartCollectionSource.tracks(kind).count) brani")) {
                            SymbolArtwork(symbol: kind.symbol, tint: kind.tint, large: true)
                        }
                    }
                    .buttonStyle(.plain)
                }
                Button { showRecap = true } label: {
                    classicGridCell(title: String(localized: "Riepilogo del mese"),
                                    subtitle: String(localized: "Scheda da salvare o condividere")) {
                        SymbolArtwork(symbol: "chart.bar.fill", tint: .orange, large: true)
                    }
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func classicGridCell<Artwork: View>(title: String, subtitle: String, @ViewBuilder artwork: () -> Artwork) -> some View {
        let material = style == .onda
        return VStack(alignment: .leading, spacing: 7) {
            artwork()
                .aspectRatio(1, contentMode: .fit)
                .clipShape(.rect(cornerRadius: material ? MaterialYou.small : 8))
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(material ? .subheadline.weight(.medium) : .footnote.weight(.semibold))
                    .foregroundStyle(ClassicPalette.primaryText)
                Text(subtitle)
                    .font(.caption)
                    .foregroundStyle(ClassicPalette.secondaryText)
            }
            .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var classicFilters: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ClassicPill(title: "Playlist", selected: filter == .playlists) {
                    filter = filter == .playlists ? nil : .playlists
                }
                if !catalog.albums.isEmpty {
                    ClassicPill(title: "Album", selected: filter == .albums) {
                        filter = filter == .albums ? nil : .albums
                    }
                }
                if !catalog.artists.isEmpty {
                    ClassicPill(title: "Artisti", selected: filter == .artists) {
                        filter = filter == .artists ? nil : .artists
                    }
                }
                ClassicPill(title: "Podcast", selected: filter == .podcasts) {
                    filter = filter == .podcasts ? nil : .podcasts
                }
                ClassicPill(title: "File locali", selected: filter == .local) {
                    filter = filter == .local ? nil : .local
                }
            }
            .padding(.horizontal, 16)
        }
        .scrollIndicators(.hidden)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private var classicSortRow: some View {
        HStack {
            Label("Recenti", systemImage: "arrow.up.arrow.down")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(ClassicPalette.primaryText)
                .padding(.horizontal, style == .onda ? 13 : 0)
                .padding(.vertical, style == .onda ? 10 : 0)
                .background(style == .onda ? MaterialYou.surfaceHigh : Color.clear, in: .capsule)
            if style == .onda, !ProcessInfo.processInfo.isMacCatalystApp {
                Button { router.pendingTab = .search } label: {
                    Image(systemName: "magnifyingglass")
                        .foregroundStyle(MaterialYou.onSurfaceVariant)
                        .frame(width: 42, height: 42)
                        .background(MaterialYou.surfaceHigh, in: .circle)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Cerca"))
            }
            Spacer(minLength: 4)
            if style == .onda {
                HStack(spacing: 2) {
                    materialGridChoice(false, symbol: "list.bullet", title: "Elenco")
                    materialGridChoice(true, symbol: "square.grid.2x2.fill", title: "Griglia")
                }
                .padding(3)
                .background(MaterialYou.surfaceLow, in: .capsule)
            } else {
                Button {
                    toggleGrid()
                } label: {
                    Image(systemName: showsGrid ? "list.bullet" : "square.grid.2x2")
                        .font(.body.weight(.semibold))
                        .foregroundStyle(ClassicPalette.primaryText)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text(showsGrid ? "Elenco" : "Griglia"))
            }
        }
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private func materialGridChoice(_ grid: Bool, symbol: String, title: LocalizedStringKey) -> some View {
        let selected = grid == showsGrid
        return Button {
            if !selected { toggleGrid() }
        } label: {
            Image(systemName: symbol)
                .foregroundStyle(selected ? MaterialYou.onPrimary : MaterialYou.onSurfaceVariant)
                .frame(width: 40, height: 36)
                .background(selected ? MaterialYou.primary : Color.clear, in: .capsule)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(title))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private var sortedPlaylists: [Playlist] {
        PlaylistUsage.sorted(library.playlists)
    }

    private func shows(_ kind: LibraryFilter) -> Bool {
        filter == nil || filter == kind
    }

    private func classicLibraryRow<Artwork: View>(title: String, subtitle: String, pinned: Bool = false,
                                                  @ViewBuilder artwork: () -> Artwork) -> some View {
        HStack(spacing: 12) {
            artwork()
                .frame(width: 64, height: 64)
                .clipShape(.rect(cornerRadius: style == .onda ? 18 : 6, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(ClassicPalette.primaryText)
                    .lineLimit(1)
                HStack(spacing: 4) {
                    if pinned {
                        Image(systemName: "pin.fill")
                            .font(.caption2)
                            .foregroundStyle(ClassicPalette.accent)
                    }
                    Text(subtitle)
                        .font(.subheadline)
                        .foregroundStyle(ClassicPalette.secondaryText)
                        .lineLimit(1)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 2)
    }

    /// The Spotify sheet has closed: one playlist opens its summary (which says when its songs left are looked up),
    /// several are counted.
    private func showSpotifyResult() {
        guard let result = spotifyResult else { return }
        spotifyResult = nil
        if result.notes.isEmpty, result.outcomes.count == 1, result.stopped == nil, result.outcomes[0].playlist.importReport != nil {
            importResult = result.outcomes[0].playlist
            return
        }
        var lines: [String] = []
        if result.outcomes.count == 1 {
            lines.append(String(localized: "Una playlist importata. Aprila per controllare i brani non trovati."))
        } else if !result.outcomes.isEmpty {
            lines.append(String(localized: "\(result.outcomes.count) playlist importate. Apri una playlist per controllare i brani non trovati."))
        }
        lines += result.notes
        if let refused = result.refused { lines.append(refused) }
        if let stopped = result.stopped { lines.append(stopped) }
        spotifySummary = lines.joined(separator: "\n")
    }

    private func importPlaylist() {
        let link = importLink
        Task {
            do {
                let outcome = try await importer.importPlaylist(from: link)
                if outcome.playlist.importReport != nil { importResult = outcome.playlist }
                else { importSuccess = "\"\(outcome.playlist.name)\": \(outcome.playlist.countLabel)." }
            } catch {
                errorText = error.localizedDescription
            }
        }
    }

    private func importFile(_ result: Result<URL, Error>) {
        do {
            let url = try result.get()
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            let sources = try PlaylistImportFile.read(Data(contentsOf: url), fileName: url.lastPathComponent)
            guard !sources.isEmpty else { throw PlaylistImportFileError.unsupported }
            if sources.count == 1 { importFilePlaylist(sources[0]) }
            else { filePlaylists = sources; showFilePlaylists = true }
        } catch let error as CocoaError where error.code == .userCancelled {
            return
        } catch {
            errorText = error.localizedDescription
        }
    }

    private func importFilePlaylist(_ source: PlaylistImportSource) {
        Task {
            do { importResult = try await importer.importPlaylist(from: source).playlist }
            catch { errorText = error.localizedDescription }
        }
    }
}

enum TrackCollection {
    case liked, downloads, history

    var title: String {
        switch self {
        case .liked: return String(localized: "Preferiti")
        case .downloads: return String(localized: "Download")
        case .history: return String(localized: "Cronologia")
        }
    }

    /// The symbol of its tile in the library, on Onda's header.
    var symbol: String {
        switch self {
        case .liked: return "heart.fill"
        case .downloads: return "arrow.down.circle.fill"
        case .history: return "clock.fill"
        }
    }
}

/// Preferiti, Download and Cronologia.
struct TrackCollectionView: View {
    let collection: TrackCollection

    @EnvironmentObject private var library: Library
    private var player: PlayerController { .shared }
    @EnvironmentObject private var downloads: DownloadManager
    @State private var editMode: EditMode = .inactive
    @ObservedObject private var spotifySync = SpotifySync.shared
    @ObservedObject private var newSongs = NewSongDownloads.shared
    /// "Collega a Spotify" (see `SpotifyImportSheet.linking`).
    @State private var showSpotifyLink = false
    @State private var paywall: PremiumFeature?
    @Environment(\.interfaceStyle) private var style

    /// Preferiti linked to the liked songs on Spotify (see `SpotifySync`).
    private var spotifyLink: SpotifyLink? {
        collection == .liked ? spotifySync.link(of: SpotifySync.likedID) : nil
    }

    private var tracks: [Track] {
        switch collection {
        case .liked: return library.liked
        case .downloads: return library.downloads
        case .history: return library.history
        }
    }

    private var canReorder: Bool { collection == .liked && tracks.count >= 2 }

    var body: some View {
        List {
            if style == .onda {
                ondaHeader
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            } else if !tracks.isEmpty {
                PlayShuffleButtons(tracks: tracks, source: collection.title)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }
            if let spotifyLink, !editMode.isEditing {
                SpotifyLinkRow(playlistID: SpotifySync.likedID, link: spotifyLink)
                    .listRowBackground(Color.clear)
            }
            ForEach(Array(tracks.enumerated()), id: \.element.id) { position, track in
                TrackRow(track: track, remove: { delete(IndexSet(integer: position)) }) {
                    player.play(tracks, startAt: position, source: collection.title)
                }
                .allowsHitTesting(!editMode.isEditing)
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }
            .onDelete(perform: delete)
            .onMove { source, destination in
                // Only favourites keep a custom order; downloads and history are sorted by date.
                guard collection == .liked else { return }
                library.moveLiked(fromOffsets: source, toOffset: destination)
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background { BrowseBackground() }
        .environment(\.editMode, $editMode)
        .overlay {
            if tracks.isEmpty { emptyState }
        }
        .navigationTitle(collection.title)
        // Onda draws its own title on the page (below), so the bar shows none: the name isn't written twice.
        // The navigation title stays for the back button's menu and VoiceOver.
        .navigationBarTitleDisplayMode(style == .onda ? .inline : .automatic)
        .toolbar {
            if style == .onda {
                ToolbarItem(placement: .principal) { Color.clear.frame(width: 1, height: 1).accessibilityHidden(true) }
            }
            collectionToolbar
        }
        .sheet(isPresented: $showSpotifyLink) {
            SpotifyImportSheet(linking: SpotifySync.likedID) { _ in }
                .appEnvironment()
        }
        .premiumPaywall($paywall)
    }

    /// Collection title, track count and playback actions in Material You.
    private var ondaHeader: some View {
        HStack(spacing: 14) {
            Image(systemName: collection.symbol)
                .font(.title2.weight(.bold))
                .foregroundStyle(MaterialYou.onPrimaryContainer)
                .frame(width: 64, height: 64)
                .background(MaterialYou.primaryContainer, in: .rect(cornerRadius: MaterialYou.large))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(collection.title)
                    .font(.title.weight(.heavy))
                    .foregroundStyle(ClassicPalette.primaryText)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                Text("\(tracks.count) brani")
                    .font(.subheadline)
                    .foregroundStyle(ClassicPalette.secondaryText)
            }
            Spacer(minLength: 8)
            if !tracks.isEmpty {
                PlayShuffleButtons(tracks: tracks, source: collection.title, fillsWidth: false)
            }
        }
        .padding(.vertical, 6)
    }

    @ToolbarContentBuilder private var collectionToolbar: some ToolbarContent {
        if editMode.isEditing {
            ToolbarItem(placement: .confirmationAction) {
                Button("Fine") { withAnimation { editMode = .inactive } }
            }
        } else if canReorder {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    withAnimation { editMode = .active }
                } label: {
                    Label("Riordina i brani", systemImage: "line.3.horizontal")
                }
            }
        }
        if collection == .history && !tracks.isEmpty && !editMode.isEditing {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Svuota") { library.clearHistory() }
            }
        }
        if collection == .liked && !editMode.isEditing {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    if spotifyLink != nil {
                        Button { spotifySync.syncNow(SpotifySync.likedID) } label: {
                            Label("Sincronizza ora con Spotify", systemImage: "arrow.triangle.2.circlepath")
                        }
                        Button { spotifySync.unlink(SpotifySync.likedID) } label: {
                            Label("Scollega da Spotify", systemImage: "xmark.circle")
                        }
                    } else {
                        Button {
                            guard AccountService.shared.unlocks(.playlistLinks) else { paywall = .playlistLinks; return }
                            showSpotifyLink = true
                        } label: {
                            Label("Collega a Spotify", systemImage: "arrow.triangle.2.circlepath")
                        }
                    }
                    if Distribution.current.allowsDownloads,
                       newSongs.kept.keeps(KeptPlaylists.liked) || tracks.contains(where: { downloads.isDownloaded($0) }) {
                        Toggle(isOn: Binding { newSongs.kept.keeps(KeptPlaylists.liked) } set: { newSongs.setKept(KeptPlaylists.liked, $0) }) {
                            Label("Scarica i nuovi brani", systemImage: "arrow.down.to.line")
                        }
                    }
                } label: {
                    Label("Opzioni", systemImage: "ellipsis.circle")
                }
            }
        }
    }

    @ViewBuilder private var emptyState: some View {
        switch collection {
        case .liked:
            ContentUnavailableView("Nessun preferito", systemImage: "heart",
                                   description: Text("Tocca il cuore nel player, o scorri un brano verso destra."))
        case .downloads:
            ContentUnavailableView("Nessun download", systemImage: "arrow.down.circle",
                                   description: Distribution.current.allowsDownloads
                                       ? Text("Tocca ··· accanto a un brano e scegli Scarica.") : nil)
        case .history:
            ContentUnavailableView("Cronologia vuota", systemImage: "clock",
                                   description: Text("I brani che ascolti appariranno qui."))
        }
    }

    private func delete(_ offsets: IndexSet) {
        let selected = offsets.map { tracks[$0] }
        switch collection {
        case .liked:
            for track in selected { library.toggleLike(track) }
        case .downloads:
            for track in selected { downloads.remove(track) }
        case .history:
            library.removeFromHistory(selected)
        }
    }
}
