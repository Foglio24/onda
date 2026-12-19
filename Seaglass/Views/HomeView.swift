import SwiftUI

struct HomeView: View {
    /// Regular on an iPad: more tiles to a row.
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    /// The quick access tiles open their page by zooming out of themselves.
    @Namespace private var zoom
    /// Which song plays, not the whole player: the Home doesn't redraw for every player change.
    @EnvironmentObject private var nowPlaying: NowPlayingState
    private var player: PlayerController { .shared }
    @EnvironmentObject private var library: Library
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink

    @State private var quickPicks: [Track] = []
    @State private var busyItem: String?
    @State private var errorText: String?
    /// Classic Home filter: Tutti / Musica / Podcast (nil = Tutti selected via the first pill).
    @State private var homeFilter: HomeFilter = .all
    @State private var showAllRecent = false

    fileprivate enum HomeFilter: Hashable {
        case all, music, podcasts
    }

    private struct Mood: Identifiable {
        let title: String
        /// YouTube Music searches for the mood, one a day (see `Recommendations.moodTracks`).
        let queries: [String]
        let symbol: String
        let tint: Color
        var query: String { queries[0] }
        var id: String { query }
    }

    private let moods = [
        Mood(title: String(localized: "Relax"),
             queries: ["chill relax songs", "acoustic chill", "chill pop", "soft rock chill", "lofi chill beats"],
             symbol: "leaf.fill", tint: .mint),
        Mood(title: String(localized: "Concentrazione"),
             queries: ["lofi focus study", "deep focus instrumental", "piano focus", "ambient study music", "chillhop study"],
             symbol: "brain.head.profile", tint: .indigo),
        Mood(title: String(localized: "Allenamento"),
             queries: ["workout gym motivation songs", "running songs", "hip hop workout", "edm workout", "rock workout"],
             symbol: "figure.run", tint: .orange),
        Mood(title: String(localized: "Festa"),
             queries: ["party dance hits", "dance pop party", "reggaeton party", "house party hits", "2000s party songs"],
             symbol: "party.popper.fill", tint: .pink),
        Mood(title: String(localized: "Malinconia"),
             queries: ["sad songs", "sad pop ballads", "heartbreak songs", "sad indie", "acoustic sad songs"],
             symbol: "cloud.rain.fill", tint: .blue),
        Mood(title: String(localized: "Energia"),
             queries: ["upbeat energetic songs", "feel good songs", "happy upbeat pop", "good vibes songs", "summer hits"],
             symbol: "bolt.fill", tint: .yellow),
        Mood(title: String(localized: "Italiana"),
             queries: ["hit italiane", "pop italiano", "rap italiano", "cantautori italiani", "indie italiano"],
             symbol: "music.mic", tint: .green),
        Mood(title: String(localized: "Anni '80"),
             queries: ["80s hits", "80s synthpop", "80s rock anthems", "italo disco", "80s dance hits"],
             symbol: "radio.fill", tint: .purple),
    ]

    /// On a Mac the Home is laid out as Apple Music's: big cards for the mixes, square covers, the
    /// moods as coloured cards, rows that scroll by page.
    private static let isMac = ProcessInfo.processInfo.isMacCatalystApp
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        NavigationStack {
            ScrollView {
                if style == .onda {
                    ondaSections
                } else if style.isFlat {
                    classicSections
                } else if Self.isMac {
                    macSections
                } else {
                    phoneSections
                }
            }
            .background { BrowseBackground() }
            .navigationTitle(style.isFlat ? "" : String(localized: "Home"))
            .navigationBarTitleDisplayMode(.inline)
            .modifier(ClassicHomeHeader(enabled: style.isFlat, filter: $homeFilter))
            // Once a day, and as soon as there is a first song to go on.
            .task(id: "\(Recommendations.today)|\(library.history.isEmpty)") {
                quickPicks = await Recommendations.quickPicks(refresh: false)
            }
            .refreshable {
                // New "Scelti per te"; the daily mixes stay the day's.
                quickPicks = await Recommendations.quickPicks(refresh: true)
            }
            .alert("Ops", isPresented: Binding(get: { errorText != nil }, set: { if !$0 { errorText = nil } })) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(errorText ?? "")
            }
            .navigationDestination(isPresented: $showAllRecent) {
                TrackCollectionView(collection: .history)
            }
        }
    }

    /// The day and the greeting, with song recognition (the Home's only button for it) always on the
    /// right: a greeting too long for the line wraps or shrinks a little instead of pushing the button
    /// under it, as "Good morning" did. Under each other only at the accessibility text sizes.
    private func welcome(margin: CGFloat) -> some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 16))
            : AnyLayout(HStackLayout(alignment: .center, spacing: 16))
        return layout {
            welcomeTitle
                .frame(maxWidth: .infinity, alignment: .leading)
            RecognitionButton(large: true, tint: accent.color)
        }
        .modifier(BrowsePanel(featured: true))
        .padding(.horizontal, margin)
    }

    private var welcomeTitle: some View {
        VStack(alignment: .leading, spacing: 6) {
            // The date as the system writes it in the user's language (no text of ours to translate).
            Text(Date.now.formatted(.dateTime.weekday(.wide).day().month(.wide)))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(accent.color)
                .textCase(.uppercase)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            Text(greeting)
                .font(.largeTitle.weight(.bold))
                .lineLimit(2)
                .minimumScaleFactor(0.75)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
        }
    }

    private var classicPhone: Bool { style.isFlat && !Self.isMac }

    private var phoneSections: some View {
        VStack(alignment: .leading, spacing: 30) {
            welcome(margin: 16)
                .browseAppear(0)
            if nowPlaying.isIdle, let point = player.resumePoint {
                section("Riprendi da dove eri") {
                    ResumeCard(point: point, accent: accent.color) { player.continueListening(point) }
                        .padding(.horizontal)
                }
                .browseAppear(1)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
            let shortcuts = self.shortcuts
            if !shortcuts.isEmpty { shortcutsSection(shortcuts).browseAppear(2) }
            let mixes = Recommendations.dailyMixes()
            if !mixes.isEmpty { dailyMixesSection(mixes).browseAppear(3) }
            AutoMixDemoCard()
                .padding(.horizontal, 16)
                .browseAppear(3)
            moodsSection.browseAppear(4)
            if !quickPicks.isEmpty { quickPicksShelf.browseAppear(5).transition(.opacity) }
            if !library.history.isEmpty { recentShelf.browseAppear(6) }
        }
        .padding(.vertical, 8)
        // Sections that arrive or leave later (the picks once loaded, the resume card as a song
        // starts) slide in and out instead of jumping.
        .animation(.smooth(duration: 0.35), value: quickPicks.isEmpty)
        .animation(.smooth(duration: 0.35), value: nowPlaying.isIdle)
    }

    /// Classic Home: profile + filter pills, quick-access grid with no title, then Continua /
    /// Recenti as on the common streaming apps.
    private var classicSections: some View {
        VStack(alignment: .leading, spacing: 22) {
            if homeFilter != .podcasts {
                // Tutti and Musica share the music home; Podcast is its own page of followed shows.
                let shortcuts = Array(self.shortcuts.prefix(8))
                if !shortcuts.isEmpty {
                    tileGrid(shortcuts, columns: sizeClass == .regular ? 3 : 2) { shortcutTile($0) }
                        .padding(.horizontal, 16)
                }
                if nowPlaying.isIdle, let point = player.resumePoint {
                    VStack(alignment: .leading, spacing: 12) {
                        ClassicSectionHeader(title: "Continua ad ascoltare")
                        ScrollView(.horizontal) {
                            HStack(spacing: 14) {
                                ResumeCard(point: point, accent: accent.color) { player.continueListening(point) }
                                ForEach(Recommendations.dailyMixes().prefix(6)) { mix in
                                    Button { playMix(mix) } label: {
                                        DailyMixCard(mix: mix, busy: busyItem == mix.id)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 16)
                        }
                        .scrollIndicators(.hidden)
                    }
                } else {
                    let mixes = Recommendations.dailyMixes()
                    if !mixes.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            ClassicSectionHeader(title: "Continua ad ascoltare")
                            ScrollView(.horizontal) {
                                LazyHStack(spacing: 14) {
                                    ForEach(mixes) { mix in
                                        Button { playMix(mix) } label: {
                                            DailyMixCard(mix: mix, busy: busyItem == mix.id)
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                                .padding(.horizontal, 16)
                            }
                            .scrollIndicators(.hidden)
                        }
                    }
                }
                if !quickPicks.isEmpty { classicQuickPicks }
                if !library.history.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        ClassicSectionHeader(title: "Recenti") { showAllRecent = true }
                        ScrollView(.horizontal) {
                            LazyHStack(spacing: 12) {
                                ForEach(library.history.prefix(20)) { track in
                                    Button { player.playRadio(from: track) } label: {
                                        ArtworkView(track: track, size: 112, cornerRadius: 4)
                                            .contextMenu { TrackMenu(track: track) }
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel(Text(track.title))
                                }
                            }
                            .padding(.horizontal, 16)
                        }
                        .scrollIndicators(.hidden)
                    }
                }
                AutoMixDemoCard()
                    .padding(.horizontal, 16)
                moodsSection
            } else {
                classicPodcasts
            }
        }
        .padding(.top, 4)
        .padding(.bottom, 16)
    }

    /// Onda's Home: the day and the greeting, the day's first mix as a big card on the wave's colours,
    /// the other mixes as round bubbles, the shortcuts as pebbles, the moods as capsules, the songs
    /// played last in circles. The Tutti / Musica / Podcast filters are the header's, as in Classico.
    private var ondaSections: some View {
        VStack(alignment: .leading, spacing: 28) {
            if homeFilter == .podcasts {
                classicPodcasts
            } else {
                ondaWelcome
                let mixes = Recommendations.dailyMixes()
                if let first = mixes.first {
                    OndaMixHero(mix: first, busy: busyItem == first.id) { playMix(first) }
                        // A card, not a banner, on an iPad's or a Mac's wide page.
                        .frame(maxWidth: 640, alignment: .leading)
                        .padding(.horizontal, 16)
                }
                if nowPlaying.isIdle, let point = player.resumePoint {
                    ResumeCard(point: point, accent: accent.color) { player.continueListening(point) }
                        .frame(maxWidth: 640, alignment: .leading)
                        .padding(.horizontal, 16)
                        .transition(.opacity.combined(with: .move(edge: .top)))
                }
                if mixes.count > 1 { ondaMixBubbles(Array(mixes.dropFirst())) }
                let shortcuts = Array(self.shortcuts.prefix(6))
                if !shortcuts.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        ClassicSectionHeader(title: "Accesso rapido")
                        tileGrid(shortcuts, columns: sizeClass == .regular ? 3 : 2) { shortcutTile($0) }
                            .padding(.horizontal, 16)
                    }
                }
                ondaMoods
                if !quickPicks.isEmpty { classicQuickPicks.transition(.opacity) }
                AutoMixDemoCard()
                    .padding(.horizontal, 16)
                if !library.history.isEmpty { ondaRecent }
            }
        }
        .padding(.top, 4)
        .padding(.bottom, 16)
        .animation(.smooth(duration: 0.35), value: quickPicks.isEmpty)
        .animation(.smooth(duration: 0.35), value: nowPlaying.isIdle)
    }

    /// The day in aqua, small and spaced, over the greeting in big rounded type.
    private var ondaWelcome: some View {
        VStack(alignment: .leading, spacing: 4) {
            // The date as the system writes it in the user's language (no text of ours to translate).
            Text(Date.now.formatted(.dateTime.weekday(.wide).day().month(.wide)))
                .font(.caption.weight(.heavy))
                .tracking(1.2)
                .textCase(.uppercase)
                .foregroundStyle(ClassicPalette.accent)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            Text(greeting)
                .font(.system(.largeTitle, design: .rounded, weight: .heavy))
                .foregroundStyle(ClassicPalette.primaryText)
                .lineLimit(2)
                .minimumScaleFactor(0.75)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 20)
        .padding(.top, 6)
    }

    private func ondaMixBubbles(_ mixes: [DailyMix]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            ClassicSectionHeader(title: "I tuoi mix del giorno")
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(mixes) { mix in
                        Button { playMix(mix) } label: { OndaMixBubble(mix: mix, busy: busyItem == mix.id) }
                            .buttonStyle(.browsePress)
                    }
                }
                .padding(.horizontal, 16)
            }
            .scrollIndicators(.hidden)
        }
    }

    private var ondaMoods: some View {
        VStack(alignment: .leading, spacing: 12) {
            ClassicSectionHeader(title: "Mood")
            OndaFlowLayout(spacing: 10) {
                ForEach(orderedMoods) { mood in
                    Button { playMood(mood) } label: {
                        OndaMoodChip(title: mood.title, symbol: mood.symbol, tint: mood.tint, busy: busyItem == mood.id)
                    }
                    .buttonStyle(.browsePress)
                }
            }
            .padding(.horizontal, 16)
        }
    }

    private var ondaRecent: some View {
        VStack(alignment: .leading, spacing: 12) {
            ClassicSectionHeader(title: "Ascoltati di recente") { showAllRecent = true }
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(library.history.prefix(20)) { track in
                        Button { player.playRadio(from: track) } label: {
                            VStack(spacing: 8) {
                                ArtworkView(track: track, size: 96, cornerRadius: 48)
                                    .clipShape(.circle)
                                Text(track.title)
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(ClassicPalette.primaryText)
                                    .lineLimit(1)
                            }
                            .frame(width: 96)
                            .contentShape(.rect)
                        }
                        .buttonStyle(.browsePress)
                        .contextMenu { TrackMenu(track: track) }
                        .accessibilityLabel(Text(track.title))
                    }
                }
                .padding(.horizontal, 16)
            }
            .scrollIndicators(.hidden)
        }
    }

    private var classicQuickPicks: some View {
        VStack(alignment: .leading, spacing: 12) {
            ClassicSectionHeader(title: "Scelti per te")
            ScrollView(.horizontal) {
                LazyHGrid(rows: Array(repeating: GridItem(.fixed(58), spacing: 8), count: 4), spacing: 20) {
                    ForEach(Array(quickPicks.enumerated()), id: \.element.id) { position, track in
                        TrackRow(track: track, swipe: .none) {
                            player.play(quickPicks, startAt: position, source: String(localized: "Scelti per te"))
                        }
                        .frame(width: 320)
                    }
                }
                .scrollTargetLayout()
                .padding(.horizontal, 16)
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollIndicators(.hidden)
        }
    }

    private var classicPodcasts: some View {
        let shows = PodcastLibrary.shared.followed
        return VStack(alignment: .leading, spacing: 12) {
            if shows.isEmpty {
                ContentUnavailableView("Nessun podcast", systemImage: "mic",
                                       description: Text("Segui un podcast dalla ricerca: apparirà qui."))
                    .frame(maxWidth: .infinity)
                    .padding(.top, 40)
            } else {
                ClassicSectionHeader(title: "Podcast")
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 14) {
                    ForEach(shows) { show in
                        NavigationLink {
                            MusicPageView(page: .podcast(id: show.id))
                        } label: {
                            VStack(alignment: .leading, spacing: 8) {
                                CachedImage(url: show.artworkURL, pixels: 360) {
                                    Rectangle().fill(ClassicPalette.elevated)
                                }
                                .aspectRatio(1, contentMode: .fit)
                                .clipShape(.rect(cornerRadius: 4))
                                Text(show.title)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(ClassicPalette.primaryText)
                                    .lineLimit(2)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 16)
            }
        }
    }

    // MARK: Sections

    private func section<Content: View>(_ title: LocalizedStringKey,
                                        @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            BrowseHeading(title: title)
                .padding(.horizontal)
            content()
        }
    }

    /// Favourites and the playlists opened most recently (see `PlaylistUsage`), then the downloads if
    /// there is room: up to eight in classic, six otherwise, and twelve on a Mac, whose shelf scrolls.
    private var shortcuts: [HomeShortcut] {
        var items: [HomeShortcut] = []
        if !library.liked.isEmpty { items.append(.liked) }
        items += PlaylistUsage.sorted(library.playlists).map(HomeShortcut.playlist)
        if !library.downloads.isEmpty { items.append(.downloads) }
        return Array(items.prefix(Self.isMac ? 12 : classicPhone ? 8 : 6))
    }

    private func shortcutsSection(_ shortcuts: [HomeShortcut]) -> some View {
        section("Accesso rapido") {
            tileGrid(shortcuts, columns: sizeClass == .regular ? 3 : 2) { shortcutTile($0) }
                .padding(.horizontal)
        }
    }

    /// A plain grid of glass tiles. A LazyVGrid inside a GlassEffectContainer left some tiles
    /// undrawn on iOS 26, so these few tiles go in ordinary rows, each glass on its own.
    private func tileGrid<Item: Identifiable, Tile: View>(_ items: [Item], columns: Int,
                                                          @ViewBuilder tile: @escaping (Item) -> Tile) -> some View {
        let rows = stride(from: 0, to: items.count, by: columns).map {
            Array(items[$0..<min($0 + columns, items.count)])
        }
        return VStack(spacing: 10) {
            ForEach(rows.indices, id: \.self) { row in
                HStack(spacing: 10) {
                    ForEach(rows[row]) { item in tile(item) }
                    // Keeps the last row's tiles as wide as the others.
                    ForEach(rows[row].count..<columns, id: \.self) { _ in
                        Color.clear.frame(maxWidth: .infinity, maxHeight: 0)
                    }
                }
            }
        }
    }

    private func shortcutTile(_ shortcut: HomeShortcut) -> some View {
        shortcutLink(shortcut) {
            ShortcutTile(title: title(of: shortcut), busy: busyItem == shortcut.id) { artwork(of: shortcut) }
        }
    }

    private func title(of shortcut: HomeShortcut) -> String {
        switch shortcut {
        case .liked:
            return classicPhone ? String(localized: "Brani che ti piacciono") : String(localized: "Preferiti")
        case .downloads: return String(localized: "Download")
        case .playlist(let playlist): return playlist.name
        }
    }

    @ViewBuilder private func artwork(of shortcut: HomeShortcut) -> some View {
        switch shortcut {
        // Purple heart tile in classic, as the common streaming apps' liked songs.
        // Onda's heart is the violet of its wave.
        case .liked: SymbolArtwork(symbol: "heart.fill",
                                   tint: style == .classic ? Color(red: 0.45, green: 0.20, blue: 0.85)
                                       : style == .onda ? OndaColors.violet : .pink)
        case .downloads: SymbolArtwork(symbol: "arrow.down.circle.fill", tint: .blue)
        case .playlist(let playlist): PlaylistArtwork(playlist: playlist, cornerRadius: 0)
        }
    }

    /// What a shortcut opens: favourites, downloads or a playlist.
    @ViewBuilder private func shortcutLink<Label: View>(_ shortcut: HomeShortcut,
                                                        @ViewBuilder label: () -> Label) -> some View {
        switch shortcut {
        case .liked:
            NavigationLink { zooming(TrackCollectionView(collection: .liked), from: shortcut) } label: { zoomSource(label(), shortcut) }
                .buttonStyle(.plain)
        case .downloads:
            NavigationLink { zooming(DownloadsView(), from: shortcut) } label: { zoomSource(label(), shortcut) }
                .buttonStyle(.plain)
        case .playlist(let playlist):
            NavigationLink { zooming(PlaylistDetailView(playlistID: playlist.id), from: shortcut) } label: {
                zoomSource(label(), shortcut)
            }
                .buttonStyle(.plain)
        }
    }

    /// A page opened from a tile grows out of it (and shrinks back into it), in Seaglass's style; the
    /// classic style keeps the plain push.
    @ViewBuilder private func zooming<Page: View>(_ page: Page, from shortcut: HomeShortcut) -> some View {
        if style.isFlat {
            page
        } else {
            page.navigationTransition(.zoom(sourceID: shortcut.id, in: zoom))
        }
    }

    @ViewBuilder private func zoomSource<Label: View>(_ label: Label, _ shortcut: HomeShortcut) -> some View {
        if style.isFlat {
            label
        } else {
            label.matchedTransitionSource(id: shortcut.id, in: zoom)
        }
    }

    private func dailyMixesSection(_ mixes: [DailyMix]) -> some View {
        section("I tuoi mix del giorno") {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 14) {
                    ForEach(mixes) { mix in
                        Button { playMix(mix) } label: {
                            DailyMixCard(mix: mix, busy: busyItem == mix.id)
                        }
                        .buttonStyle(.browsePress)
                    }
                }
                .padding(.horizontal)
            }
            .scrollIndicators(.hidden)
        }
    }

    private var moodsSection: some View {
        section("Mood") {
            tileGrid(orderedMoods, columns: sizeClass == .regular ? 4 : 3) { mood in
                Button { playMood(mood) } label: {
                    VStack(alignment: .leading, spacing: 8) {
                        if busyItem == mood.id {
                            ProgressView().controlSize(.small)
                                .frame(height: 22)
                        } else {
                            Image(systemName: mood.symbol)
                                .font(.title3)
                                .frame(height: 22)
                        }
                        Text(mood.title)
                            .font(.footnote.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(.rect(cornerRadius: 18))
                    .modifier(MoodTileLook(tint: mood.tint, classic: style.isFlat))
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal)
        }
    }

    /// The moods that suit the time of day come first: energy in the morning, calm in the evening.
    private var orderedMoods: [Mood] {
        let first: [String]
        switch Calendar.current.component(.hour, from: .now) {
        case 5..<12: first = ["upbeat energetic songs", "workout gym motivation songs", "lofi focus study"]
        case 12..<18: first = ["lofi focus study", "party dance hits"]
        default: first = ["chill relax songs", "sad songs"]
        }
        let preferred = first.compactMap { query in moods.first { $0.query == query } }
        return preferred + moods.filter { !first.contains($0.query) }
    }

    private var quickPicksShelf: some View {
        section("Scelti per te") {
            ScrollView(.horizontal) {
                LazyHGrid(rows: Array(repeating: GridItem(.fixed(58), spacing: 8), count: 4), spacing: 20) {
                    ForEach(Array(quickPicks.enumerated()), id: \.element.id) { position, track in
                        // The shelf scrolls sideways: no swipes on its songs.
                        TrackRow(track: track, swipe: .none) {
                            player.play(quickPicks, startAt: position, source: String(localized: "Scelti per te"))
                        }
                        .frame(width: 320)
                    }
                }
                .scrollTargetLayout()
                .padding(.horizontal)
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollIndicators(.hidden)
        }
    }

    private var recentShelf: some View {
        section("Ascoltati di recente") {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 12) {
                    ForEach(library.history.prefix(20)) { track in
                        Button { player.playRadio(from: track) } label: { TrackCard(track: track, size: 112) }
                            .buttonStyle(.browsePress)
                    }
                }
                .padding(.horizontal)
            }
            .scrollIndicators(.hidden)
        }
    }

    private var greeting: String {
        switch Calendar.current.component(.hour, from: .now) {
        case 5..<12: return String(localized: "Buongiorno")
        case 12..<18: return String(localized: "Buon pomeriggio")
        default: return String(localized: "Buonasera")
        }
    }

    // MARK: Mac

    /// Apple Music's margins on a Mac.
    private static let macMargin: CGFloat = 28

    private var macSections: some View {
        VStack(alignment: .leading, spacing: 26) {
            welcome(margin: Self.macMargin)
                .browseAppear(0)
            if nowPlaying.isIdle, let point = player.resumePoint {
                VStack(alignment: .leading, spacing: 12) {
                    macHeader("Riprendi da dove eri")
                    ResumeCard(point: point, accent: accent.color) { player.continueListening(point) }
                        .frame(maxWidth: 560)
                        .padding(.horizontal, Self.macMargin)
                }
                .browseAppear(1)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
            let mixes = Recommendations.dailyMixes()
            if !mixes.isEmpty {
                MacShelf(title: "I tuoi mix del giorno", count: mixes.count, itemWidth: 230, margin: Self.macMargin) { position in
                    let mix = mixes[position]
                    Button { playMix(mix) } label: {
                        MacPickCard(caption: String(localized: "Mix \(mix.number)"),
                                    title: String(localized: "\(mix.artist) e simili"), busy: busyItem == mix.id) {
                            PlaylistArtwork(playlist: Playlist(id: UUID(), name: mix.artist, tracks: mix.covers,
                                                               createdAt: .distantPast), cornerRadius: 0)
                        }
                    }
                    .buttonStyle(.browsePress)
                }
                .browseAppear(2)
            }
            AutoMixDemoCard()
                .frame(maxWidth: 560, alignment: .leading)
                .padding(.horizontal, Self.macMargin)
                .browseAppear(2)
            if !library.history.isEmpty {
                let recent = Array(library.history.prefix(20))
                MacShelf(title: "Ascoltati di recente", count: recent.count, itemWidth: 180, margin: Self.macMargin) { position in
                    let track = recent[position]
                    Button { player.playRadio(from: track) } label: {
                        MacCoverCard(title: track.title, subtitle: track.artist) {
                            ArtworkView(track: track, cornerRadius: 0)
                        }
                    }
                    .buttonStyle(.browsePress)
                    .contextMenu { TrackMenu(track: track) }
                    .playbackWarmup(track)
                }
                .browseAppear(3)
            }
            let shortcuts = self.shortcuts
            if !shortcuts.isEmpty {
                MacShelf(title: "Accesso rapido", count: shortcuts.count, itemWidth: 180, margin: Self.macMargin) { position in
                    let shortcut = shortcuts[position]
                    shortcutLink(shortcut) {
                        MacCoverCard(title: title(of: shortcut), subtitle: subtitle(of: shortcut),
                                     busy: busyItem == shortcut.id, plays: false) { artwork(of: shortcut) }
                    }
                }
                .browseAppear(3)
            }
            if !quickPicks.isEmpty {
                // Columns of four songs, paged with the shelves' arrows: a sideways grid of its own
                // showed the Mac's scroll bar across it and cut its last column at the window's edge.
                let columns = stride(from: 0, to: quickPicks.count, by: 4).map { Array($0..<min($0 + 4, quickPicks.count)) }
                MacShelf(title: "Scelti per te", count: columns.count, itemWidth: 380, margin: Self.macMargin, spacing: 24) { column in
                    VStack(spacing: 8) {
                        ForEach(columns[column], id: \.self) { position in
                            TrackRow(track: quickPicks[position], swipe: .none) {
                                player.play(quickPicks, startAt: position, source: String(localized: "Scelti per te"))
                            }
                            .frame(height: 58)
                        }
                    }
                }
                .browseAppear(4)
            }
            VStack(alignment: .leading, spacing: 12) {
                macHeader("Mood")
                tileGrid(orderedMoods, columns: 4) { mood in
                    Button { playMood(mood) } label: {
                        MacMoodCard(title: mood.title, symbol: mood.symbol, tint: mood.tint, busy: busyItem == mood.id)
                    }
                    .buttonStyle(.browsePress)
                }
                .padding(.horizontal, Self.macMargin)
            }
            .browseAppear(5)
        }
        .padding(.top, 4)
        .padding(.bottom, 24)
        .animation(.smooth(duration: 0.35), value: quickPicks.isEmpty)
        .animation(.smooth(duration: 0.35), value: nowPlaying.isIdle)
    }

    private func macHeader(_ title: LocalizedStringKey) -> some View {
        Text(title)
            .font(.title2.bold())
            .padding(.horizontal, Self.macMargin)
    }

    /// The line under a shortcut's cover: how many songs, where there is a count.
    private func subtitle(of shortcut: HomeShortcut) -> String? {
        switch shortcut {
        case .liked: return String(localized: "\(library.liked.count) brani")
        case .downloads: return String(localized: "\(library.downloads.count) brani")
        case .playlist(let playlist): return String(localized: "\(playlist.tracks.count) brani")
        }
    }

    // MARK: Actions

    private func playMood(_ mood: Mood) {
        perform(mood.id) {
            let tracks = try await Recommendations.moodTracks(queries: mood.queries)
            player.play(tracks, source: mood.title)
        }
    }

    private func playMix(_ mix: DailyMix) {
        perform(mix.id) {
            let tracks = try await Recommendations.tracks(for: mix)
            guard !tracks.isEmpty else { throw InnerTubeError.notFound }
            player.play(tracks, source: String(localized: "Mix del giorno · \(mix.artist)"))
        }
    }

    /// Runs one action at a time, showing a spinner on the element that started it.
    private func perform(_ id: String, _ work: @escaping () async throws -> Void) {
        guard busyItem == nil else { return }
        busyItem = id
        Task {
            do {
                try await work()
            } catch {
                errorText = error.localizedDescription
            }
            busyItem = nil
        }
    }
}

/// A mood's tile: glass tinted with its colour (Seaglass), or filled with it (classic).
private struct MoodTileLook: ViewModifier {
    let tint: Color
    let classic: Bool

    func body(content: Content) -> some View {
        if classic {
            content
                .foregroundStyle(.white)
                .background(tint.mix(with: .black, by: 0.25), in: .rect(cornerRadius: 6))
        } else {
            content.glassEffect(.regular.tint(tint.opacity(0.3)).interactive(), in: .rect(cornerRadius: 18))
        }
    }
}

/// The classic Home's header: the profile with the Tutti / Musica / Podcast filters beside it, in one
/// row, as the common streaming apps. Seaglass's Home and the Mac's keep the navigation bar.
private struct ClassicHomeHeader: ViewModifier {
    let enabled: Bool
    @Binding var filter: HomeView.HomeFilter

    func body(content: Content) -> some View {
        if enabled {
            content.classicHeader {
                ClassicHeader(title: nil) {
                    HStack(spacing: 8) {
                        // One selected at a time (Tutti by default).
                        ClassicPill(title: "Tutti", selected: filter == .all) { filter = .all }
                        ClassicPill(title: "Musica", selected: filter == .music) { filter = .music }
                        ClassicPill(title: "Podcast", selected: filter == .podcasts) { filter = .podcasts }
                    }
                } trailing: {
                    EmptyView()
                }
            }
        } else {
            content
        }
    }
}
