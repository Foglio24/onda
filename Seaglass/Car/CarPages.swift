#if canImport(CarPlay) && !targetEnvironment(macCatalyst)
import CarPlay
import SwiftUI
import UIKit

/// What the car's pages list, and what their rows do.
///
/// A page from YouTube Music opens when it has arrived: until then its row says it's working, and there is no empty page to
/// look at while driving.
extension CarScreen {
    // MARK: Home

    /// Compact cards, two by two, for what is opened the most; then rows of covers.
    func showHome() {
        let lists = PlaylistUsage.sorted(library.playlists).filter { !$0.tracks.isEmpty }
        let cards = CarMenu.cards(liked: !library.liked.isEmpty, playlists: lists.map(\.id),
                                  radio: !library.history.isEmpty || !library.liked.isEmpty, most: 6)
        let mixes = Recommendations.dailyMixes()
        let artists = self.artists(most: 20), albums = self.albums(most: 20), shows = Array(PodcastLibrary.shared.followed.prefix(20))
        let content = ["\(cards)"] + lists.prefix(6).map(Self.look(of:)) + mixes.map { "\($0.id) \($0.artist)" } + picks.map(\.id)
            + artists.map(\.id) + albums.map(\.id) + shows.map(\.id)
        write(home, showing: content) { draft in
            var rows: [any CPListTemplateItem] = []
            if !cards.isEmpty { rows.append(self.cards(cards, in: &draft)) }
            if !mixes.isEmpty {
                rows.append(tiles(String(localized: "I tuoi mix del giorno"), mixes.map { mix in
                    Tile(title: mix.artist, symbol: "music.note.list", urls: Self.urls(CarMenu.covers(mix.covers))) { [weak self] in await self?.play(mix) }
                }, in: &draft) { [weak self] in self?.openMixes(mixes) })
            }
            if !picks.isEmpty {
                let chosen = CarMenu.SongList(title: String(localized: "Scelti per te"), tracks: picks)
                rows.append(tiles(chosen.title, picks.indices.map { place in
                    Tile(title: picks[place].title, detail: picks[place].artist, symbol: "music.note", urls: Self.urls([picks[place]])) { [weak self] in
                        self?.start(chosen, at: place)
                    }
                }, in: &draft) { [weak self] in self?.openSongs(chosen) })
            }
            if !artists.isEmpty {
                rows.append(tiles(String(localized: "Artisti"), artists.map(artistTile), in: &draft) { [weak self] in self?.openArtists() })
            }
            if !albums.isEmpty {
                rows.append(tiles(String(localized: "Album"), albums.map(albumTile), in: &draft) { [weak self] in self?.openAlbums() })
            }
            if !shows.isEmpty {
                rows.append(tiles(String(localized: "Podcast"), shows.map(showTile), in: &draft) { [weak self] in self?.openShows() })
            }
            // (A car that lists a dozen rows while it moves has room for all of these.)
            draft.add(Array(rows.prefix(CPListTemplate.maximumItemCount)))
        }
        // Nothing listened to and nothing saved: the rest of the page is empty too.
        home.emptyViewTitleVariants = [String(localized: "Cronologia vuota")]
        home.emptyViewSubtitleVariants = [String(localized: "I brani che ascolti appariranno qui.")]
    }

    /// The Home's compact cards: a small cover and a name.
    private func cards(_ cards: [CarMenu.Card], in draft: inout Draft) -> CPListImageRowItem {
        let side = CPListImageRowItemCondensedElement.maximumImageSize.width
        var entries: [(card: CarMenu.Card, title: String, image: UIImage, urls: ArtworkLinks)] = []
        for card in cards {
            var title = "", image = Self.picture("music.note.list"), urls = ArtworkLinks()
            switch card {
            case .favourites:
                title = String(localized: "Preferiti")
                image = Self.picture("heart.fill")
            case .playlist(let id):
                guard let playlist = library.playlist(id) else { continue }
                title = playlist.name
                urls = Self.urls(of: playlist)
            case .radio:
                title = String(localized: "Radio")
                image = Self.picture("dot.radiowaves.left.and.right", on: UIColor(red: 0.05, green: 0.42, blue: 0.48, alpha: 1))
            }
            entries.append((card, title, image, urls))
        }
        let row = CPListImageRowItem(text: nil, condensedElements: entries.map { Self.cardElement($0.title, image: $0.image) },
                                     allowsMultipleLines: true)
        for (place, entry) in entries.enumerated() {
            Self.loadCover(entry.urls, at: place, in: row, side: side, draft: &draft) { [title = entry.title] in
                Self.cardElement(title, image: $0)
            }
        }
        let shownCards = entries.map { $0.card }
        row.listImageRowHandler = { [weak self] _, place, done in
            guard let self, shownCards.indices.contains(place) else { return done() }
            switch shownCards[place] {
            case .favourites:
                self.openFavourites()
                done()
            case .playlist(let id):
                self.openPlaylist(id)
                done()
            case .radio:
                Task {
                    await QuickStart.radio.play()
                    done()
                    self.showPlayer()
                }
            }
        }
        return row
    }

    private static func cardElement(_ title: String, image: UIImage) -> CPListImageRowItemCondensedElement {
        CPListImageRowItemCondensedElement(image: image, imageShape: .roundedRectangle, title: title,
                                           subtitle: nil, accessorySymbolName: nil)
    }

    // MARK: Recenti

    /// Playlists opened, songs and episodes heard, the last first.
    func showRecents() {
        let podcasts = PodcastLibrary.shared
        var heard: [String: Date] = [:]
        for event in ListeningLog.shared.events.suffix(500) { heard[event.videoId] = event.date }
        let opened = library.playlists.compactMap { playlist in
            PlaylistUsage.opened(playlist.id).map { CarMenu.Opened(id: playlist.id, at: $0, songs: Set(playlist.tracks.map(\.id))) }
        }
        let episodes = podcasts.recent.prefix(20).compactMap { episode in
            podcasts.progress[episode.videoId].map { (id: episode.videoId, at: $0.updated) }
        }
        let recents = CarMenu.recents(playlists: opened, songs: Array(library.history.prefix(100)), heard: heard, episodes: episodes,
                                      most: min(50, CPListTemplate.maximumItemCount))
        let content = recents.map { recent in
            switch recent {
            case .playlist(let id): library.playlist(id).map(Self.look(of:)) ?? ""
            case .song(let song): song.id
            case .episode(let id): "episode \(id)"
            }
        }
        write(self.recents, showing: content) { draft in
            draft.add(recents.compactMap { recent -> CPListItem? in
                switch recent {
                case .playlist(let id): return library.playlist(id).map { playlistRow($0, detail: String(localized: "Playlist"), in: &draft) }
                case .song(let track): return song(track, in: &draft) { $0.player.playRadio(from: track) }
                case .episode(let id): return podcasts.episode(id).map { episode($0, in: &draft) }
                }
            })
        }
    }

    // MARK: Cerca

    /// Nothing to type while driving: genres and moods, as on the phone's Cerca, and the podcasts.
    func showBrowse() {
        write(browse, showing: ["browse"]) { draft in
            let first = BrowseTile.categories.map { tile in
                tile.query == "podcasts" ? row(for: tile) { screen, _ in await screen.openShelves() } : row(for: tile) { await $0.openGenre($1) }
            }
            let room = CPListTemplate.maximumItemCount - first.count
            let genres = BrowseTile.all.prefix(max(0, room)).map { tile in row(for: tile) { await $0.openGenre($1) } }
            draft.add(first)
            draft.add(Array(genres), title: String(localized: "Sfoglia tutto"))
        }
    }

    private func row(for tile: BrowseTile, touched: @escaping @MainActor (CarScreen, BrowseTile) async -> Void) -> CPListItem {
        let item = CPListItem(text: String(localized: tile.title), detailText: nil, image: Self.picture(tile.symbol, on: UIColor(tile.tint)),
                              accessoryImage: nil, accessoryType: .disclosureIndicator)
        item.handler = { [weak self] _, done in
            Task {
                if let self { await touched(self, tile) }
                done()
            }
        }
        return item
    }

    private func openGenre(_ tile: BrowseTile) async {
        await waiting {
            let tracks = try await Recommendations.moodTracks(queries: [tile.query])
            return { $0.openSongs(CarMenu.SongList(title: String(localized: tile.title), tracks: tracks)) }
        }
    }

    /// The podcasts followed, and those YouTube Music suggests.
    private func openShelves() async {
        await waiting {
            let shelves = try await InnerTube.shared.podcastShelves()
            return { screen in
                screen.openPage(String(localized: "Podcast"), empty: String(localized: "Nessun podcast")) { [weak screen] page in
                    guard let screen else { return }
                    let followed = PodcastLibrary.shared.followed
                    screen.write(page, showing: followed.map(\.id) + shelves.map(\.title)) { draft in
                        var rows: [any CPListTemplateItem] = []
                        if !followed.isEmpty {
                            rows.append(screen.tiles(String(localized: "Podcast"), followed.map(screen.showTile), in: &draft) { [weak screen] in screen?.openShows() })
                        }
                        rows += shelves.map { screen.tiles($0.title, $0.shows.map(screen.showTile), in: &draft) }
                        draft.add(Array(rows.prefix(CPListTemplate.maximumItemCount)))
                    }
                }
            }
        }
    }

    // MARK: Libreria

    func showShelf() {
        write(shelf, showing: ["shelf"]) { draft in
            let pages: [(String, String, @MainActor (CarScreen) -> Void)] = [
                (String(localized: "Preferiti"), "heart", { $0.openFavourites() }),
                (String(localized: "Playlist"), "music.note.list", { $0.openPlaylists() }),
                (String(localized: "Artisti"), "music.microphone", { $0.openArtists() }),
                (String(localized: "Album"), "square.stack", { $0.openAlbums() }),
                (String(localized: "Podcast"), "mic", { $0.openShows() }),
            ]
            draft.add(pages.map { title, symbol, open in
                let item = CPListItem(text: title, detailText: nil, image: Self.symbol(symbol), accessoryImage: nil, accessoryType: .disclosureIndicator)
                item.handler = { [weak self] _, done in
                    if let self { open(self) }
                    done()
                }
                return item
            })
        }
    }

    private func openFavourites() {
        openPage(String(localized: "Preferiti"), empty: String(localized: "Nessun preferito")) { [weak self] page in
            guard let self else { return }
            self.show(CarMenu.SongList(title: String(localized: "Preferiti"), tracks: self.library.liked), on: page)
        }
    }

    private func openPlaylists() {
        openPage(String(localized: "Playlist"), empty: String(localized: "Nessuna playlist")) { [weak self] page in
            guard let self else { return }
            let all = PlaylistUsage.sorted(self.library.playlists).filter { !$0.tracks.isEmpty }.prefix(CPListTemplate.maximumItemCount)
            self.write(page, showing: all.map(Self.look(of:))) { draft in
                draft.add(all.map { self.playlistRow($0, detail: $0.countLabel, in: &draft) })
            }
        }
    }

    private func openPlaylist(_ id: UUID) {
        guard let playlist = library.playlist(id) else { return }
        PlaylistUsage.noteOpened(id)
        openPage(playlist.name, empty: String(localized: "La playlist è vuota.")) { [weak self] page in
            guard let self else { return }
            // Deleted meanwhile, on this iPhone or on another device: an empty page, until it's left.
            let playlist = self.library.playlist(id)
            self.show(CarMenu.SongList(title: playlist?.name ?? "", tracks: playlist?.tracks ?? [], playlist: id), on: page)
        }
        // (The Home and Recenti are under this page: they can be put in order again.)
        showHome()
        showRecents()
    }

    private func openMixes(_ mixes: [DailyMix]) {
        openPage(String(localized: "I tuoi mix del giorno")) { [weak self] page in
            guard let self else { return }
            self.write(page, showing: mixes.map { "\($0.id) \($0.artist)" }) { draft in
                draft.add(mixes.map { mix in
                    self.row(mix.artist, urls: Self.urls(CarMenu.covers(mix.covers)), symbol: "music.note.list", in: &draft) { await $0.play(mix) }
                })
            }
        }
    }

    private func openSongs(_ list: CarMenu.SongList) {
        openPage(list.title, empty: String(localized: "Nessun brano trovato")) { [weak self] in self?.show(list, on: $0) }
    }

    // MARK: Artists and albums

    /// Those followed, then those of the songs in the library: whoever follows none finds theirs too.
    private func artists(most: Int) -> [CarMenu.Page] {
        let followed = SavedCatalog.shared.artists.map { CarMenu.Page(id: $0.id, title: $0.title, detail: "", artwork: $0.artworkURL) }
        let hidden = HiddenArtists.shared.keep(librarySongs)
        return CarMenu.artists(followed: followed, songs: hidden, most: most)
    }

    private func albums(most: Int) -> [CarMenu.Page] {
        let saved = SavedCatalog.shared.albums.map { CarMenu.Page(id: $0.id, title: $0.title, detail: $0.subtitle, artwork: $0.artworkURL) }
        return CarMenu.albums(saved: saved, songs: HiddenArtists.shared.keep(librarySongs), most: most)
    }

    private var librarySongs: [Track] { Array(library.history.prefix(300)) + library.liked.prefix(1000) }

    private func openArtists() {
        openPage(String(localized: "Artisti"), empty: String(localized: "Nessun artista seguito")) { [weak self] page in
            guard let self else { return }
            let artists = self.artists(most: min(100, CPListTemplate.maximumItemCount))
            self.write(page, showing: artists.map(\.id)) { draft in
                draft.add(artists.map { artist in
                    self.row(artist.title, urls: Self.urls(of: artist), symbol: "music.microphone", isRound: true, opens: true, in: &draft) {
                        await $0.openArtist(artist)
                    }
                })
            }
        }
    }

    private func openAlbums() {
        openPage(String(localized: "Album"), empty: String(localized: "Nessun album salvato")) { [weak self] page in
            guard let self else { return }
            let albums = self.albums(most: min(100, CPListTemplate.maximumItemCount))
            self.write(page, showing: albums.map(\.id)) { draft in
                draft.add(albums.map { album in
                    self.row(album.title, detail: album.detail, urls: Self.urls(of: album), symbol: "square.stack", opens: true, in: &draft) {
                        await $0.openAlbum(album.id)
                    }
                })
            }
        }
    }

    /// An artist's best-known songs, then their albums and singles.
    private func openArtist(_ artist: CarMenu.Page) async {
        await waiting {
            let found = try await InnerTube.shared.artist(id: artist.id, name: artist.title)
            let list = CarMenu.SongList(title: found.name, tracks: found.topSongs)
            let shelves = found.shelves.map { (title: $0.title, albums: $0.items.filter { !$0.isArtist && $0.id.hasPrefix("MPRE") }) }
                .filter { !$0.albums.isEmpty }
            guard !list.tracks.isEmpty || !shelves.isEmpty else { throw InnerTubeError.notFound }
            return { screen in
                screen.openPage(found.name) { [weak screen] page in
                    guard let screen else { return }
                    screen.write(page, showing: ["artist"]) { draft in
                        let rows = screen.rows(of: list, most: CPListTemplate.maximumItemCount - shelves.count, in: &draft)
                        draft.add(rows, title: String(localized: "Brani più ascoltati"))
                        draft.add(shelves.map { shelf in
                            screen.tiles(shelf.title, shelf.albums.map { album in
                                Tile(title: album.title, detail: album.subtitle, symbol: "square.stack", urls: ArtworkLinks(album.artworkURL?.artwork(pixels: 544)),
                                     opens: true) { [weak screen] in await screen?.openAlbum(album.id) }
                            }, in: &draft)
                        })
                    }
                }
            }
        }
    }

    func openAlbum(_ id: String) async {
        await waiting {
            let album = try await InnerTube.shared.album(id)
            return { $0.openSongs(CarMenu.SongList(title: album.title, tracks: album.tracks)) }
        }
    }

    // MARK: Podcasts

    private func openShows() {
        openPage(String(localized: "Podcast"), empty: String(localized: "Nessun podcast")) { [weak self] page in
            guard let self else { return }
            let shows = PodcastLibrary.shared.followed.prefix(CPListTemplate.maximumItemCount)
            self.write(page, showing: shows.map(\.id)) { draft in
                draft.add(shows.map { show in
                    self.row(show.title, detail: show.author, urls: Self.urls(of: show), symbol: "mic.fill", opens: true, in: &draft) { await $0.openShow(show) }
                })
            }
        }
    }

    private func openShow(_ show: PodcastShow) async {
        await waiting {
            let found = try await InnerTube.shared.podcast(show.id)
            return { screen in
                screen.openPage(found.show.title, empty: String(localized: "Podcast non disponibile")) { [weak screen] page in
                    guard let screen else { return }
                    screen.write(page, showing: found.episodes.map(\.id)) { draft in
                        draft.add(found.episodes.prefix(CPListTemplate.maximumItemCount).map { screen.episode($0, in: &draft) })
                    }
                }
            }
        }
    }

    // MARK: Rows

    /// A page of songs: the row that plays them all at random, then each of them.
    private func show(_ list: CarMenu.SongList, on page: CPListTemplate) {
        write(page, showing: [list.title] + list.tracks.map(\.id)) { draft in
            draft.add(rows(of: list, most: CPListTemplate.maximumItemCount, in: &draft))
        }
    }

    private func rows(of list: CarMenu.SongList, most: Int, in draft: inout Draft) -> [CPListItem] {
        guard !list.tracks.isEmpty, most > 0 else { return [] }
        let shuffle = CPListItem(text: String(localized: "Riproduzione casuale"), detailText: nil, image: Self.picture("shuffle"))
        shuffle.handler = { [weak self] _, done in
            self?.start(list, at: Int.random(in: list.tracks.indices), shuffled: true)
            done()
        }
        return [shuffle] + CarMenu.rows(of: list, most: most).map { place in
            song(list.tracks[place], in: &draft) { $0.start(list, at: place) }
        }
    }

    /// A row with a cover. `opens`: a page, whose arrow it has.
    private func row(_ title: String, detail: String? = nil, urls: ArtworkLinks, symbol: String, isRound: Bool = false, opens: Bool = false,
                     in draft: inout Draft, touched: @escaping @MainActor (CarScreen) async -> Void) -> CPListItem {
        let item = CPListItem(text: title, detailText: detail, image: Self.picture(symbol, isRound: isRound), accessoryImage: nil,
                              accessoryType: opens ? .disclosureIndicator : .none)
        if !urls.isEmpty {
            draft.covers.append(Cover(urls: urls, side: CPListItem.maximumImageSize.width, isRound: isRound) { [weak item] in item?.setImage($0) })
        }
        item.handler = { [weak self] _, done in
            Task {
                if let self { await touched(self) }
                done()
            }
        }
        return item
    }

    func row(_ track: Track, in draft: inout Draft) -> CPListItem {
        row(track.title, detail: track.artist, urls: Self.urls([track]), symbol: "music.note", in: &draft) { _ in }
    }

    private func song(_ track: Track, in draft: inout Draft, plays: @escaping @MainActor (CarScreen) -> Void) -> CPListItem {
        let item = row(track.title, detail: track.artist, urls: Self.urls([track]), symbol: "music.note", in: &draft) { screen in
            plays(screen)
            screen.showPlayer()
        }
        return marked(item, in: &draft) { $0.currentID == track.id }
    }

    private func playlistRow(_ playlist: Playlist, detail: String, in draft: inout Draft) -> CPListItem {
        let id = playlist.id
        let item = row(playlist.name, detail: detail, urls: Self.urls(of: playlist), symbol: "music.note.list", opens: true, in: &draft) { $0.openPlaylist(id) }
        return marked(item, in: &draft) { $0.playlistID == id }
    }

    private func episode(_ episode: PodcastEpisode, in draft: inout Draft) -> CPListItem {
        let detail = [episode.showTitle, episode.date ?? ""].filter { !$0.isEmpty }.joined(separator: " · ")
        let item = row(episode.title, detail: detail, urls: Self.urls([episode.track]), symbol: "mic.fill", in: &draft) { screen in
            PodcastLibrary.shared.play(episode)
            screen.showPlayer()
        }
        return marked(item, in: &draft) { $0.currentID == episode.videoId }
    }

    private func marked(_ item: CPListItem, in draft: inout Draft, plays: @escaping @MainActor (NowPlayingState) -> Bool) -> CPListItem {
        item.playingIndicatorLocation = .trailing
        draft.marks.append(Mark(item: item, plays: plays))
        return item
    }

    // MARK: Rows of covers

    /// A cover in a row of them, with what it plays or opens.
    struct Tile {
        let title: String
        var detail: String?
        let symbol: String
        let urls: ArtworkLinks
        var isRound = false
        /// It opens a page; what plays shows Now Playing instead.
        var opens = false
        let touched: @MainActor () async -> Void
    }

    private func artistTile(_ artist: CarMenu.Page) -> Tile {
        Tile(title: artist.title, symbol: "music.microphone", urls: Self.urls(of: artist), isRound: true, opens: true) { [weak self] in await self?.openArtist(artist) }
    }

    private func albumTile(_ album: CarMenu.Page) -> Tile {
        Tile(title: album.title, detail: album.detail, symbol: "square.stack", urls: Self.urls(of: album), opens: true) { [weak self] in await self?.openAlbum(album.id) }
    }

    private func showTile(_ show: PodcastShow) -> Tile {
        Tile(title: show.title, detail: show.author, symbol: "mic.fill", urls: Self.urls(of: show), opens: true) { [weak self] in await self?.openShow(show) }
    }

    /// Covers side by side under a title. `all`: what the title opens, when there is more than fits.
    private func tiles(_ title: String, _ tiles: [Tile], in draft: inout Draft, all: (@MainActor () -> Void)? = nil) -> CPListImageRowItem {
        let shown = Array(tiles.prefix(Int(CPMaximumNumberOfGridImages)))
        let side = CPListImageRowItemRowElement.maximumImageSize.width
        let elements = shown.map { tile in
            CPListImageRowItemRowElement(image: Self.picture(tile.symbol, isRound: tile.isRound),
                                         title: tile.title, subtitle: tile.detail)
        }
        let row = CPListImageRowItem(text: title, elements: elements, allowsMultipleLines: false)
        for (place, tile) in shown.enumerated() {
            Self.loadCover(tile.urls, at: place, in: row, side: side, isRound: tile.isRound, draft: &draft) {
                [title = tile.title, detail = tile.detail] in
                CPListImageRowItemRowElement(image: $0, title: title, subtitle: detail)
            }
        }
        row.listImageRowHandler = { [weak self] _, place, done in
            guard shown.indices.contains(place) else { return done() }
            Task {
                await shown[place].touched()
                if !shown[place].opens { self?.showPlayer() }
                done()
            }
        }
        if let all {
            row.handler = { _, done in
                all()
                done()
            }
        }
        return row
    }

    // MARK: Playing

    private func start(_ list: CarMenu.SongList, at place: Int, shuffled: Bool? = nil) {
        player.play(list.tracks, startAt: place, source: list.title, shuffled: shuffled, playlist: list.playlist)
        showPlayer()
    }

    private func play(_ mix: DailyMix) async {
        await waiting {
            let tracks = try await Recommendations.tracks(for: mix)
            guard !tracks.isEmpty else { throw InnerTubeError.notFound }
            return {
                $0.player.play(tracks, source: String(localized: "Mix del giorno · \(mix.artist)"))
                $0.showPlayer()
            }
        }
    }

    /// Asks YouTube Music for something, then shows it; or says why it can't.
    private func waiting(_ ask: () async throws -> @MainActor (CarScreen) -> Void) async {
        do {
            let show = try await ask()
            show(self)
        } catch {
            say(error.localizedDescription)
        }
    }

    // MARK: Covers

    private static func loadCover(_ urls: ArtworkLinks, at place: Int, in row: CPListImageRowItem, side: CGFloat,
                                  isRound: Bool = false, draft: inout Draft,
                                  make: @escaping @MainActor (UIImage) -> CPListImageRowItemElement) {
        guard !urls.isEmpty else { return }
        draft.covers.append(Cover(urls: urls, side: side, isRound: isRound) { [weak row] image in
            guard let row else { return }
            var elements = row.elements
            guard elements.indices.contains(place) else { return }
            // CarPlay redraws a list image row when its elements are assigned. Updating the
            // original element alone can leave the car displaying the initial placeholder.
            elements[place] = make(image)
            row.elements = elements
        })
    }

    private static func urls(of playlist: Playlist) -> ArtworkLinks {
        urls(CarMenu.covers(playlist.tracks), custom: playlist.customCoverURL)
    }

    private static func urls(of page: CarMenu.Page) -> ArtworkLinks { ArtworkLinks(page.artwork?.artwork(pixels: 544)) }

    private static func urls(of show: PodcastShow) -> ArtworkLinks { ArtworkLinks(show.artworkURL?.artwork(pixels: 544)) }

    /// All that a playlist's row or card shows of it.
    private static func look(of playlist: Playlist) -> String {
        "\(playlist.id) \(playlist.name) \(playlist.tracks.count) \(playlist.coverFile ?? "") "
            + CarMenu.covers(playlist.tracks).map { "\($0.id) \($0.artworkURL?.absoluteString ?? "")" }.joined(separator: " ")
    }
}
#endif
