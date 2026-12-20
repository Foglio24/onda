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
    @State private var filePlaylists: [PlaylistImportSource] = []
    /// Classic library filter chip (nil = everything).
    @State private var filter: LibraryFilter?
    /// The other way of showing the library than the style's own (Classico: the list; Onda: the grid).
    @State private var gridView = false
    @Environment(\.horizontalSizeClass) private var sizeClass

    private enum LibraryFilter: Hashable {
        case playlists, albums, artists, podcasts, local
    }

    /// The classic style, on the iPhone, the iPad and the Mac alike.
    private var classicPhone: Bool { style.isFlat }

    /// Covers in a grid: Onda shows them so unless asked for the list; Classico only when asked.
    private var showsGrid: Bool { style == .onda ? !gridView : gridView }

    /// Favourites' heart: violet as the common streaming apps' in Classico, the violet of the wave in Onda.
    private var likedTint: Color {
        style == .onda ? OndaColors.violet : Color(red: 0.45, green: 0.20, blue: 0.85)
    }

    var body: some View {
        NavigationStack {
            Group {
                if classicPhone {
                    classicBody
                        .classicHeader { classicHeaderView }
                } else {
                    seaglassBody
                }
            }
            .scrollContentBackground(.hidden)
            .background { BrowseBackground() }
            .navigationTitle(classicPhone ? "" : (style.isFlat ? String(localized: "La tua libreria") : String(localized: "Libreria")))
            .navigationBarTitleDisplayMode(classicPhone ? .inline : .large)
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
                Text("Incolla il link di una playlist o di un album pubblico di Spotify, Apple Music, YouTube o YouTube Music. Se Spotify mostra solo i primi 100 brani, puoi importare una lista completa da file.")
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
            } label: {
                Image(systemName: "plus")
            }
            .accessibilityLabel(Text("Nuova playlist"))
        }
    }

    private var seaglassBody: some View {
        List {
            Section {
                NavigationLink { TrackCollectionView(collection: .liked) } label: {
                    shortcut("Preferiti", symbol: "heart.fill", tint: .pink, count: library.liked.count)
                }
                NavigationLink { DownloadsView() } label: {
                    if downloads.batchTotal > 0 {
                        shortcut("Download", symbol: "arrow.down.circle.fill", tint: .blue) {
                            HStack(spacing: 8) {
                                Text("\(downloads.batchTotal - downloads.batchDone) in corso")
                                    .monospacedDigit()
                                ProgressRing(value: downloads.batchFraction, size: 18, showsStop: false)
                            }
                        }
                    } else {
                        shortcut("Download", symbol: "arrow.down.circle.fill", tint: .blue,
                                 count: library.downloads.count)
                    }
                }
                NavigationLink { TrackCollectionView(collection: .history) } label: {
                    shortcut("Cronologia", symbol: "clock.fill", tint: .orange, count: library.history.count)
                }
                NavigationLink { LocalMusicView() } label: {
                    shortcut("File locali", symbol: "internaldrive.fill", tint: .teal, count: local.tracks.count)
                }
                NavigationLink { PodcastsView() } label: {
                    shortcut("Podcast", symbol: "mic.fill", tint: .purple, count: podcasts.followed.count)
                }
                NavigationLink { SavedAlbumsView() } label: {
                    shortcut("Album", symbol: "square.stack.fill", tint: .indigo, count: catalog.albums.count)
                }
                NavigationLink { FollowedArtistsView() } label: {
                    shortcut("Artisti", symbol: "music.mic", tint: .green, count: catalog.artists.count)
                }
            }

            Section {
                ForEach(SmartCollectionKind.allCases) { kind in
                    NavigationLink { SmartCollectionView(kind: kind) } label: {
                        shortcut(kind.titleKey, symbol: kind.symbol, tint: kind.tint,
                                 count: SmartCollectionSource.tracks(kind).count)
                    }
                }
            } header: {
                Text("Raccolte intelligenti")
            } footer: {
                Text("Si aggiornano da sole sul dispositivo: aprile per vedere la regola di ciascuna.")
            }

            Section {
                Button { showRecap = true } label: {
                    shortcut("Riepilogo del mese", symbol: "chart.bar.doc.horizontal.fill", tint: .orange) {
                        Image(systemName: "square.and.arrow.up")
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
            } footer: {
                Text("I tuoi ascolti del mese in una scheda in formato storia, da salvare o condividere.")
            }

            Section {
                playlistActions
                ForEach(library.playlists) { playlist in
                    NavigationLink { PlaylistDetailView(playlistID: playlist.id) } label: {
                        PlaylistRow(playlist: playlist)
                    }
                }
                .onDelete { library.deletePlaylists(atOffsets: $0) }
            } header: {
                Text("Playlist")
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if library.playlists.isEmpty {
                        Text("Crea una playlist qui, oppure dal tasto ··· accanto a qualsiasi brano.")
                    }
                    Text("Per playlist Spotify oltre 100 brani puoi importare un CSV o il file Playlist1.json dei tuoi dati Spotify.")
                }
            }
        }
        .listStyle(.insetGrouped)
    }

    /// Classic: filter pills, Recenti + grid toggle, dense list like the common streaming apps.
    @ViewBuilder private var classicBody: some View {
        if showsGrid {
            // The grid outside a list: in one, every cover's link had a disclosure arrow beside it.
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    classicFilters
                        .padding(.top, 8)
                        .padding(.bottom, 4)
                    classicSortRow
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                    classicGrid
                        .padding(.horizontal, 16)
                        .padding(.top, 8)
                        .padding(.bottom, 16)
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
            NavigationLink { DownloadsView() } label: {
                classicLibraryRow(
                    title: String(localized: "Download"),
                    subtitle: String(localized: "\(library.downloads.count) brani")
                ) {
                    SymbolArtwork(symbol: "arrow.down.circle.fill", tint: .blue)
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
            ForEach(SmartCollectionKind.allCases) { kind in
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
            }
            .onDelete { library.deletePlaylists(atOffsets: $0) }
        }
    }

    private func playlistSubtitle(_ count: Int) -> String {
        String(localized: "Playlist · \(count) brani")
    }

    private var classicGrid: some View {
        // Onda's covers are bigger, in cards: two to a row on the phone.
        let count = style == .onda ? (sizeClass == .regular ? 4 : 2) : 3
        return LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12), count: count),
                         spacing: style == .onda ? 12 : 16) {
            if shows(.playlists) {
                NavigationLink { TrackCollectionView(collection: .liked) } label: {
                    classicGridCell(title: String(localized: "Brani che ti piacciono")) {
                        SymbolArtwork(symbol: "heart.fill",
                                      tint: likedTint)
                    }
                }
                .buttonStyle(.plain)
                ForEach(sortedPlaylists) { playlist in
                    NavigationLink { PlaylistDetailView(playlistID: playlist.id) } label: {
                        classicGridCell(title: playlist.name) {
                            PlaylistArtwork(playlist: playlist, cornerRadius: 4)
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            if shows(.albums) {
                ForEach(catalog.albums) { album in
                    NavigationLink { AlbumView(id: album.id) } label: {
                        classicGridCell(title: album.title) {
                            CachedImage(url: album.artworkURL, pixels: 300) { Rectangle().fill(ClassicPalette.elevated) }
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            if shows(.artists) {
                ForEach(catalog.artists) { artist in
                    NavigationLink { ArtistView(id: artist.id, name: artist.title) } label: {
                        classicGridCell(title: artist.title) {
                            CachedImage(url: artist.artworkURL, pixels: 300) { Circle().fill(ClassicPalette.elevated) }
                                .clipShape(.circle)
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            if shows(.podcasts) {
                ForEach(podcasts.followed) { show in
                    NavigationLink { PodcastShowView(id: show.id) } label: {
                        classicGridCell(title: show.title) {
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
                    classicGridCell(title: String(localized: "File locali")) {
                        SymbolArtwork(symbol: "internaldrive.fill", tint: .teal)
                    }
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func classicGridCell<Artwork: View>(title: String, @ViewBuilder artwork: () -> Artwork) -> some View {
        let onda = style == .onda
        return VStack(alignment: .leading, spacing: onda ? 10 : 8) {
            artwork()
                .aspectRatio(1, contentMode: .fit)
                .clipShape(.rect(cornerRadius: onda ? 18 : 4, style: .continuous))
            Text(title)
                .font(onda ? .subheadline.weight(.bold) : .caption.weight(.semibold))
                .foregroundStyle(ClassicPalette.primaryText)
                .lineLimit(onda ? 1 : 2)
                .padding(.horizontal, onda ? 4 : 0)
        }
        .padding(onda ? 10 : 0)
        .frame(maxWidth: .infinity, alignment: .leading)
        // Onda's cover sits in a card of its own.
        .background {
            if onda { RoundedRectangle(cornerRadius: 26, style: .continuous).fill(ClassicPalette.surface) }
        }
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
            Spacer()
            Button {
                gridView.toggle()
            } label: {
                Image(systemName: showsGrid ? "list.bullet" : "square.grid.2x2")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(ClassicPalette.primaryText)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(showsGrid ? "Elenco" : "Griglia"))
        }
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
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
                .clipShape(.rect(cornerRadius: style == .onda ? 18 : 4, style: .continuous))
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

    @ViewBuilder private var playlistActions: some View {
        Button {
            newName = ""
            showNewPlaylist = true
        } label: {
            Label("Nuova playlist", systemImage: "plus.circle.fill")
        }
        Button {
            guard account.unlocks(.playlistLinks) else {
                paywall = .playlistLinks
                return
            }
            importLink = ""
            showImport = true
        } label: {
            if let status = importer.status {
                HStack(spacing: 10) {
                    ProgressView()
                    Text(status).foregroundStyle(.secondary)
                }
            } else {
                HStack {
                    Label("Importa da Spotify, Apple Music o YouTube", systemImage: "square.and.arrow.down.fill")
                    if !account.unlocks(.playlistLinks) {
                        Spacer()
                        PremiumBadge()
                    }
                }
            }
        }
        .disabled(importer.status != nil)
        Button {
            guard account.unlocks(.playlistLinks) else {
                paywall = .playlistLinks
                return
            }
            showSpotifyAccount = true
        } label: {
            HStack {
                Label("Importa dal tuo account Spotify", systemImage: "person.crop.circle.badge.plus")
                if !account.unlocks(.playlistLinks) {
                    Spacer()
                    PremiumBadge()
                }
            }
        }
        .disabled(importer.status != nil)
        if account.youtubeEnabled {
            Button { showYouTubeAccount = true } label: {
                Label("Importa dal tuo account YouTube", systemImage: "play.rectangle.on.rectangle")
            }
            .disabled(importer.status != nil)
        }
        Button { showImportFile = true } label: {
            Label("Importa playlist da file", systemImage: "doc.badge.plus")
        }
        .disabled(importer.status != nil)
    }

    /// The Spotify sheet has closed: one playlist opens its summary, several are counted.
    private func showSpotifyResult() {
        guard let result = spotifyResult else { return }
        spotifyResult = nil
        if result.notes.isEmpty, result.outcomes.count == 1, result.stopped == nil, result.outcomes[0].playlist.importReport != nil {
            importResult = result.outcomes[0].playlist
            return
        }
        var lines: [String] = []
        if !result.outcomes.isEmpty {
            lines.append(String(localized: "\(result.outcomes.count) playlist importate. Apri una playlist per controllare i brani non trovati."))
        }
        lines += result.notes
        if let stopped = result.stopped { lines.append(stopped) }
        spotifySummary = lines.joined(separator: "\n")
    }

    private func shortcut(_ title: LocalizedStringKey, symbol: String, tint: Color, count: Int) -> some View {
        shortcut(title, symbol: symbol, tint: tint) {
            Text("\(count)")
        }
    }

    @ViewBuilder
    private func shortcut<Detail: View>(_ title: LocalizedStringKey, symbol: String, tint: Color,
                                        @ViewBuilder detail: () -> Detail) -> some View {
        HStack(spacing: 14) {
            Image(systemName: symbol)
                .font(.title3)
                .foregroundStyle(.white)
                .frame(width: 40, height: 40)
                .background(tint.gradient, in: .rect(cornerRadius: 10))
            Text(title).font(.body.weight(.medium))
            Spacer()
            detail().foregroundStyle(.secondary)
        }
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
                .listRowSeparator(style == .onda ? .hidden : .automatic)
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
    }

    /// Onda's head of the page: the collection's symbol on the wave's gradient, its name with the little
    /// wave under it and how many songs it holds, and play and shuffle.
    private var ondaHeader: some View {
        HStack(spacing: 14) {
            Image(systemName: collection.symbol)
                .font(.title2.weight(.bold))
                .foregroundStyle(.white)
                .frame(width: 64, height: 64)
                .background(OndaColors.diagonal, in: .rect(cornerRadius: 20, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(collection.title)
                    .font(.title.weight(.heavy))
                    .foregroundStyle(ClassicPalette.primaryText)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                OndaTitleWave()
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
        if spotifyLink != nil && !editMode.isEditing {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button { spotifySync.syncNow(SpotifySync.likedID) } label: {
                        Label("Sincronizza ora con Spotify", systemImage: "arrow.triangle.2.circlepath")
                    }
                    Button { spotifySync.unlink(SpotifySync.likedID) } label: {
                        Label("Scollega da Spotify", systemImage: "xmark.circle")
                    }
                } label: {
                    Label { Text(verbatim: "Spotify") } icon: { Image(systemName: "ellipsis.circle") }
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
                                   description: Text("Tocca ··· accanto a un brano e scegli Scarica."))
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
