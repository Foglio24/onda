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

    /// The day's "Scelti per te"; shown without the artists hidden since (`quickPicks`).
    @State private var picks: [Track] = []
    @ObservedObject private var hiddenArtists = HiddenArtists.shared
    private var quickPicks: [Track] { hiddenArtists.keep(picks) }
    @State private var busyItem: String?
    @State private var errorText: String?
    /// Classic Home filter: Tutti / Musica / Podcast (nil = Tutti selected via the first pill).
    @State private var homeFilter: HomeFilter = .all
    @State private var showAllRecent = false
    /// The day's mix saved as a playlist from its card (Classico).
    @State private var savedMix: String?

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
            .background {
                if style == .classic { ClassicWash.home } else { BrowseBackground() }
            }
            .modifier(HomeHeader(greeting: greeting, filter: $homeFilter))
            // Once a day, and as soon as there is a first song to go on.
            .task(id: "\(Recommendations.today)|\(library.history.isEmpty)") {
                picks = await Recommendations.quickPicks(refresh: false)
            }
            .refreshable {
                // New "Scelti per te"; the daily mixes stay the day's.
                picks = await Recommendations.quickPicks(refresh: true)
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

    /// The greeting on a Mac, with song recognition on the right (on the iPhone and the iPad they are in
    /// the page's bar, see `HomeHeader`). Under each other only at the accessibility text sizes.
    private var macWelcome: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 16))
            : AnyLayout(HStackLayout(alignment: .center, spacing: 16))
        return layout {
            Text(greeting)
                .font(.system(size: 38, weight: .bold))
                .lineLimit(2)
                .minimumScaleFactor(0.75)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)
            RecognitionButton(large: true)
        }
        .padding(.horizontal, Self.macMargin)
        .padding(.top, 8)
    }

    private var classicPhone: Bool { style.isFlat && !Self.isMac }

    /// Seaglass's pages start where the system puts their large title.
    private var phoneMargin: CGFloat { sizeClass == .regular ? 20 : 16 }

    /// Seaglass on the iPhone and the iPad: the day's mix big, the moods in a row, then rows of covers.
    private var phoneSections: some View {
        let mixes = Recommendations.dailyMixes()
        let heroes = sizeClass == .regular ? 2 : 1
        return VStack(alignment: .leading, spacing: 28) {
            savedPlaylists
            if !mixes.isEmpty { mixHeroes(Array(mixes.prefix(heroes)), margin: phoneMargin).browseAppear(0) }
            moodChips(margin: phoneMargin).browseAppear(1)
            coversRow
            if mixes.count > heroes { dailyMixesSection(Array(mixes.dropFirst(heroes))).browseAppear(3) }
            if !quickPicks.isEmpty { quickPicksShelf.browseAppear(4).transition(.opacity) }
            if !library.history.isEmpty { recentShelf.browseAppear(5) }
            AutoMixDemoCard()
                .padding(.horizontal, phoneMargin)
                .browseAppear(6)
        }
        .padding(.top, 10)
        .padding(.bottom, 16)
        // Sections that arrive or leave later (the picks once loaded, the song to resume as another
        // starts) slide in and out instead of jumping.
        .animation(.smooth(duration: 0.35), value: quickPicks.isEmpty)
        .animation(.smooth(duration: 0.35), value: nowPlaying.isIdle)
    }

    /// The day's first mix across the page, two beside each other where there's room.
    private func mixHeroes(_ mixes: [DailyMix], margin: CGFloat) -> some View {
        HStack(spacing: 18) {
            ForEach(mixes) { mix in
                MixHeroCard(mix: mix, busy: busyItem == mix.id) { playMix(mix) }
            }
        }
        .padding(.horizontal, margin)
    }

    /// The moods as capsules of glass: a row that scrolls on a phone, as many rows as they need on a
    /// wider page (a mouse can't scroll sideways).
    @ViewBuilder private func moodChips(margin: CGFloat) -> some View {
        let chips = ForEach(orderedMoods) { mood in
            Button { playMood(mood) } label: { GlassChip(title: Text(verbatim: mood.title), busy: busyItem == mood.id) }
                .buttonStyle(.plain)
        }
        if Self.isMac || sizeClass == .regular {
            OndaFlowLayout(spacing: 10) { chips }
                .padding(.horizontal, margin)
        } else {
            ScrollView(.horizontal) {
                HStack(spacing: 8) { chips }
                    .padding(.horizontal, margin)
                    // Room for the glass as it swells under the finger.
                    .padding(.vertical, 6)
            }
            .scrollIndicators(.hidden)
            // The chips' shadow isn't cut into a band.
            .scrollClipDisabled()
            .padding(.vertical, -6)
        }
    }

    /// The song to carry on with, then favourites and downloads, as covers.
    @ViewBuilder private var coversRow: some View {
        let point = nowPlaying.isIdle ? player.resumePoint : nil
        let shortcuts = self.shortcuts
        if point != nil || !shortcuts.isEmpty {
            section(point == nil ? "Accesso rapido" : "Riprendi da dove eri") {
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 14) {
                        if let point {
                            ResumeCoverCard(point: point) { player.continueListening(point) }
                                .transition(.opacity)
                        }
                        ForEach(shortcuts) { shortcut in
                            shortcutLink(shortcut) {
                                CoverCard(title: title(of: shortcut), subtitle: subtitle(of: shortcut), busy: busyItem == shortcut.id) {
                                    artwork(of: shortcut, large: true)
                                }
                            }
                        }
                    }
                    .padding(.horizontal, phoneMargin)
                    // Room for the covers' shadows.
                    .padding(.bottom, 14)
                }
                .scrollIndicators(.hidden)
                .scrollClipDisabled()
                .padding(.bottom, -14)
            }
            .browseAppear(2)
        }
    }

    /// Classic Home: profile + filter pills, quick-access grid with no title, the day's mix on a card of
    /// its cover's colour, then the other mixes and the songs, as on the common streaming apps.
    private var classicSections: some View {
        VStack(alignment: .leading, spacing: 26) {
            if homeFilter != .podcasts {
                // Tutti and Musica share the music home; Podcast is its own page of followed shows.
                savedPlaylists
                let shortcuts = Array(self.shortcuts.prefix(8))
                if !shortcuts.isEmpty {
                    tileGrid(shortcuts, columns: sizeClass == .regular ? 3 : 2, spacing: 8) { shortcutTile($0) }
                        .padding(.horizontal, 16)
                }
                let mixes = Recommendations.dailyMixes()
                if let first = mixes.first {
                    VStack(alignment: .leading, spacing: 12) {
                        ClassicSectionHeader(title: "Il tuo mix di oggi")
                        ClassicMixCard(mix: first, busy: busyItem == first.id, saved: savedMix == first.id) {
                            saveMix(first)
                        } action: {
                            playMix(first)
                        }
                        .frame(maxWidth: 560)
                        .padding(.horizontal, 16)
                    }
                }
                let point = nowPlaying.isIdle ? player.resumePoint : nil
                if point != nil || mixes.count > 1 {
                    VStack(alignment: .leading, spacing: 12) {
                        ClassicSectionHeader(title: point == nil ? "I tuoi mix del giorno" : "Continua ad ascoltare")
                        ScrollView(.horizontal) {
                            LazyHStack(alignment: .top, spacing: 12) {
                                if let point {
                                    ResumeCard(point: point, accent: accent.color) { player.continueListening(point) }
                                }
                                ForEach(mixes.dropFirst()) { mix in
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
                if !quickPicks.isEmpty { classicQuickPicks }
                if !library.history.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        ClassicSectionHeader(title: "Recenti") { showAllRecent = true }
                        ScrollView(.horizontal) {
                            LazyHStack(spacing: 12) {
                                ForEach(library.history.prefix(20)) { track in
                                    Button { player.playRadio(from: track) } label: {
                                        ArtworkView(track: track, size: 112, cornerRadius: 8)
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
        .padding(.top, 8)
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
                savedPlaylists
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
                .padding(.horizontal, phoneMargin)
            content()
        }
    }

    @ViewBuilder private var savedPlaylists: some View {
        let playlists = library.playlists
        let heading: LocalizedStringKey = "Le tue playlist"
        if !playlists.isEmpty {
            if Self.isMac {
                MacShelf(title: heading, count: playlists.count, itemWidth: 180, margin: style.isFlat ? 16 : Self.macMargin) { index in
                    let shortcut = HomeShortcut.playlist(playlists[index])
                    shortcutLink(shortcut) {
                        MacCoverCard(title: title(of: shortcut), subtitle: subtitle(of: shortcut), plays: false) {
                            artwork(of: shortcut)
                        }
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: 12) {
                    if style.isFlat {
                        ClassicSectionHeader(title: heading)
                    } else {
                        BrowseHeading(title: heading)
                            .padding(.horizontal, phoneMargin)
                    }
                    ScrollView(.horizontal) {
                        LazyHStack(alignment: .top, spacing: 14) {
                            ForEach(playlists) { playlist in
                                let shortcut = HomeShortcut.playlist(playlist)
                                shortcutLink(shortcut) {
                                    CoverCard(title: playlist.name, subtitle: subtitle(of: shortcut), size: 128) {
                                        artwork(of: shortcut)
                                            .overlay(alignment: .bottomTrailing) {
                                                if style == .classic && isPlaying(shortcut) {
                                                    Image(systemName: "waveform")
                                                        .font(.footnote.weight(.bold))
                                                        .foregroundStyle(Color.white)
                                                        .padding(8)
                                                        .background(Color.black.opacity(0.65), in: .circle)
                                                        .symbolEffect(.variableColor.iterative, isActive: true)
                                                        .padding(6)
                                                        .accessibilityLabel(Text("In riproduzione"))
                                                }
                                            }
                                    }
                                }
                            }
                        }
                        .padding(.horizontal, phoneMargin)
                    }
                    .scrollIndicators(.hidden)
                }
            }
        }
    }

    /// The other library destinations stay in Quick Access.
    private var shortcuts: [HomeShortcut] {
        var items: [HomeShortcut] = []
        if !library.liked.isEmpty { items.append(.liked) }
        if !library.downloads.isEmpty { items.append(.downloads) }
        return items
    }

    /// A plain grid of tiles, in ordinary rows: they are few.
    private func tileGrid<Item: Identifiable, Tile: View>(_ items: [Item], columns: Int, spacing: CGFloat = 10,
                                                          @ViewBuilder tile: @escaping (Item) -> Tile) -> some View {
        let rows = stride(from: 0, to: items.count, by: columns).map {
            Array(items[$0..<min($0 + columns, items.count)])
        }
        return VStack(spacing: spacing) {
            ForEach(rows.indices, id: \.self) { row in
                HStack(spacing: spacing) {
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
            ShortcutTile(title: title(of: shortcut), busy: busyItem == shortcut.id) {
                artwork(of: shortcut)
            }
        }
    }

    private func isPlaying(_ shortcut: HomeShortcut) -> Bool {
        guard case .playlist(let playlist) = shortcut else { return false }
        return nowPlaying.isPlaying && nowPlaying.playlistID == playlist.id
    }

    private func title(of shortcut: HomeShortcut) -> String {
        switch shortcut {
        case .liked:
            return classicPhone ? String(localized: "Brani che ti piacciono") : String(localized: "Preferiti")
        case .downloads: return String(localized: "Download")
        case .playlist(let playlist): return playlist.name
        }
    }

    @ViewBuilder private func artwork(of shortcut: HomeShortcut, large: Bool = false) -> some View {
        switch shortcut {
        // Purple heart tile in classic, as the common streaming apps' liked songs.
        // Onda's heart is the violet of its wave.
        case .liked: SymbolArtwork(symbol: "heart.fill",
                                   tint: style == .classic ? Color(red: 0.45, green: 0.20, blue: 0.85)
                                       : style == .onda ? MaterialYou.tertiary : .pink, large: large)
        case .downloads: SymbolArtwork(symbol: large ? "arrow.down" : "arrow.down.circle.fill", tint: .blue, large: large)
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
                .padding(.horizontal, phoneMargin)
            }
            .scrollIndicators(.hidden)
        }
    }

    /// Classico's moods: tiles filled with their colour.
    private var moodsSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            ClassicSectionHeader(title: "Mood")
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
                    .foregroundStyle(.white)
                    .background(mood.tint.mix(with: .black, by: 0.25), in: .rect(cornerRadius: 8, style: .continuous))
                    .contentShape(.rect(cornerRadius: 8))
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 16)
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
                .padding(.horizontal, phoneMargin)
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollIndicators(.hidden)
        }
    }

    private var recentShelf: some View {
        section("Ascoltati di recente") {
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(library.history.prefix(20)) { track in
                        Button { player.playRadio(from: track) } label: { TrackCard(track: track, size: 124) }
                            .buttonStyle(.browsePress)
                    }
                }
                .padding(.horizontal, phoneMargin)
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
        let mixes = Recommendations.dailyMixes()
        return VStack(alignment: .leading, spacing: 28) {
            macWelcome
                .browseAppear(0)
            savedPlaylists
            if !mixes.isEmpty { mixHeroes(Array(mixes.prefix(2)), margin: Self.macMargin).browseAppear(1) }
            moodChips(margin: Self.macMargin).browseAppear(1)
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
            if mixes.count > 2 {
                let others = Array(mixes.dropFirst(2))
                MacShelf(title: "I tuoi mix del giorno", count: others.count, itemWidth: 230, margin: Self.macMargin) { position in
                    let mix = others[position]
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
                                     busy: busyItem == shortcut.id, plays: false) { artwork(of: shortcut, large: true) }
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
            AutoMixDemoCard()
                .frame(maxWidth: 560, alignment: .leading)
                .padding(.horizontal, Self.macMargin)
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

    /// Puts the day's mix in the library, as a playlist of its own that stays when the day's changes.
    private func saveMix(_ mix: DailyMix) {
        perform(mix.id) {
            let tracks = try await Recommendations.tracks(for: mix)
            guard !tracks.isEmpty else { throw InnerTubeError.notFound }
            library.createPlaylist(named: String(localized: "\(mix.artist) e simili"), tracks: tracks)
            withAnimation { savedMix = mix.id }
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

/// The top of the Home. Classico and Onda: the profile with the Tutti / Musica / Podcast filters beside it,
/// in one row, as the common streaming apps. Seaglass: the greeting, large, in line with song recognition
/// and the profile in glass. The Mac's page starts with the greeting instead (see `macWelcome`).
private struct HomeHeader: ViewModifier {
    let greeting: String
    @Binding var filter: HomeView.HomeFilter
    @Environment(\.interfaceStyle) private var style
    @Environment(\.horizontalSizeClass) private var sizeClass
    @EnvironmentObject private var router: AppRouter
    @ObservedObject private var account = AccountService.shared

    func body(content: Content) -> some View {
        if style.isFlat {
            content
                .navigationTitle("")
                .navigationBarTitleDisplayMode(.inline)
                .classicHeader {
                    ClassicHeader(title: nil, washed: true) {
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
        } else if ProcessInfo.processInfo.isMacCatalystApp {
            content
                .navigationTitle("Home")
                .navigationBarTitleDisplayMode(.inline)
        } else {
            content
                .navigationTitle(greeting)
                // On an iPad the tabs are in the bar and take the title's place there: it goes under them.
                .toolbarTitleDisplayMode(sizeClass == .regular ? .large : .inlineLarge)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) { RecognitionButton().labelStyle(.iconOnly) }
                    // Each in a glass circle of its own.
                    ToolbarSpacer(.fixed, placement: .topBarTrailing)
                    if account.isAvailable {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button { router.profilePage = .account } label: {
                                Text(verbatim: ProfileButton.letter(for: account))
                                    .font(.headline.weight(.bold))
                                    .frame(minWidth: 24)
                            }
                            .accessibilityLabel(Text("Profilo"))
                        }
                    }
                }
                .tint(.primary)
        }
    }
}
