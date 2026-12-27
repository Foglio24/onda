#if canImport(CarPlay) && !targetEnvironment(macCatalyst)
import CarPlay
import Combine
import UIKit

/// The pages of Seaglass on a car's screen: Home, Playlist and Preferiti, the songs of a playlist, the coming
/// ones, and the system's Now Playing. Only Apple's templates, as CarPlay asks of an audio app: no lyrics and
/// nothing to type.
///
/// Shuffling is a row of each list. CarPlay's own shuffle and repeat buttons take their state from
/// MPRemoteCommandCenter, which can't be used beside iOS 27's NowPlaying framework (see `SystemNowPlaying`),
/// and Apple asks not to imitate them.
@MainActor
final class CarScreen: NSObject {
    private let controller: CPInterfaceController
    private var player: PlayerController { .shared }
    private var library: Library { .shared }

    private let home = CPListTemplate(title: String(localized: "Home"), sections: [])
    private let playlists = CPListTemplate(title: String(localized: "Playlist"), sections: [])
    private let favourites = CPListTemplate(title: String(localized: "Preferiti"), sections: [])
    /// The songs that come next, over the Now Playing page.
    private let queue = CPListTemplate(title: String(localized: "Coda"), sections: [])
    /// The playlist's page that is open.
    private var opened: CPListTemplate?
    private var openedID: UUID?

    private var watching: Set<AnyCancellable> = []
    /// Each page's covers on their way.
    private var covers: [ObjectIdentifier: Task<Void, Never>] = [:]
    /// Each page's rows that are songs, to mark the one playing.
    private var songRows: [ObjectIdentifier: [(item: CPListItem, id: String)]] = [:]
    /// What each page shows: made again, a page goes back to its top, so only when something changed.
    private var shown: [ObjectIdentifier: [String]] = [:]
    private var picks: [Track] = []
    private var picksTask: Task<Void, Never>?

    init(_ controller: CPInterfaceController) {
        self.controller = controller
        super.init()
        // The user's own songs: their folders opened, as the app's window does when there is one.
        _ = LocalMusic.shared

        home.tabTitle = String(localized: "Home")
        home.tabImage = UIImage(systemName: "house.fill")
        playlists.tabTitle = String(localized: "Playlist")
        playlists.tabImage = UIImage(systemName: "music.note.list")
        favourites.tabTitle = String(localized: "Preferiti")
        favourites.tabImage = UIImage(systemName: "heart.fill")
        home.emptyViewTitleVariants = [String(localized: "Cronologia vuota")]
        home.emptyViewSubtitleVariants = [String(localized: "I brani che ascolti appariranno qui.")]
        playlists.emptyViewTitleVariants = [String(localized: "Nessuna playlist")]
        favourites.emptyViewTitleVariants = [String(localized: "Nessun preferito")]
        queue.emptyViewTitleVariants = [String(localized: "La coda è vuota")]

        let nowPlaying = CPNowPlayingTemplate.shared
        nowPlaying.isUpNextButtonEnabled = true
        nowPlaying.upNextTitle = String(localized: "Coda")
        nowPlaying.isAlbumArtistButtonEnabled = false
        nowPlaying.add(self)

        showLibrary()
        updateHeart()
        controller.setRootTemplate(CPTabBarTemplate(templates: [home, playlists, favourites]), animated: false, completion: nil)
        watch()
        picksTask = Task { [weak self] in
            let picks = await Recommendations.quickPicks(refresh: false)
            guard !Task.isCancelled, let self else { return }
            self.picks = HiddenArtists.shared.keep(picks)
            self.showHome()
        }
    }

    func close() {
        watching = []
        picksTask?.cancel()
        for task in covers.values { task.cancel() }
        covers = [:]
        songRows = [:]
        CPNowPlayingTemplate.shared.remove(self)
    }

    // MARK: What changes

    private func watch() {
        // (Published values come before they are set: the pages read the library a moment later.)
        Publishers.Merge3(library.$liked.map { _ in () }, library.$playlists.map { _ in () }, library.$history.map { _ in () })
            .dropFirst(3)
            .debounce(for: .seconds(1), scheduler: RunLoop.main)
            .sink { [weak self] in self?.showLibrary() }
            .store(in: &watching)
        player.nowPlaying.$currentID.combineLatest(player.nowPlaying.$isPlaying)
            .receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.markPlaying() }
            .store(in: &watching)
        player.nowPlaying.$currentID.map { _ in () }.merge(with: library.$liked.map { _ in () })
            .receive(on: RunLoop.main)
            .sink { [weak self] in self?.updateHeart() }
            .store(in: &watching)
        player.$queue.map { _ in () }.merge(with: player.$index.map { _ in () })
            .debounce(for: .milliseconds(300), scheduler: RunLoop.main)
            .sink { [weak self] in
                guard let self, self.controller.topTemplate === self.queue else { return }
                self.showQueue()
            }
            .store(in: &watching)
        // The music doesn't start, or stops: whoever drives isn't looking at the iPhone, which says why.
        player.$errorMessage.dropFirst().compactMap { $0 }
            .receive(on: RunLoop.main)
            .sink { [weak self] in self?.say($0) }
            .store(in: &watching)
    }

    private func markPlaying() {
        let id = player.nowPlaying.currentID, isPlaying = player.nowPlaying.isPlaying
        for rows in songRows.values {
            for row in rows where row.item.isPlaying != (isPlaying && row.id == id) { row.item.isPlaying.toggle() }
        }
    }

    // MARK: Pages

    private func showLibrary() {
        showHome()
        showPlaylists()
        show(CarMenu.SongList(title: String(localized: "Preferiti"), tracks: library.liked), on: favourites)
        if let opened, let openedID {
            // A playlist deleted meanwhile, on this iPhone or on another device: an empty page, until it's left.
            let playlist = library.playlist(openedID)
            show(CarMenu.SongList(title: playlist?.name ?? "", tracks: playlist?.tracks ?? [], playlist: openedID), on: opened)
        }
    }

    private func showHome() {
        let mixes = Recommendations.dailyMixes()
        let recent = CarMenu.recent(library.history, most: 20)
        let last = PlaylistUsage.sorted(library.playlists).first { !$0.tracks.isEmpty }
        let hasMusic = !library.history.isEmpty || !library.liked.isEmpty
        let starts = (library.liked.isEmpty ? 0 : 1) + (last == nil ? 0 : 1) + (hasMusic ? 1 : 0)
        let room = CarMenu.share([starts, mixes.isEmpty ? 0 : 1, picks.count, recent.count], most: CPListTemplate.maximumItemCount)
        let page = ObjectIdentifier(home)
        let content = ["\(room)", last?.id.uuidString ?? "", last?.name ?? ""] + mixes.map { "\($0.id) \($0.artist)" }
            + picks.map(\.id) + recent.map(\.id)
        guard shown[page] != content else { return }
        shown[page] = content

        var wanted: [Cover] = []
        var rows: [(CPListItem, String)] = []
        var sections: [CPListSection] = []

        var quick: [CPListItem] = []
        if !library.liked.isEmpty {
            quick.append(start(String(localized: "Preferiti"), String(localized: "Riproduzione casuale"), symbol: "heart.fill", .favourites))
        }
        if let last { quick.append(start(String(localized: "Ultima playlist"), last.name, symbol: "music.note.list", .lastPlaylist)) }
        if hasMusic { quick.append(start(String(localized: "Radio"), nil, symbol: "dot.radiowaves.left.and.right", .radio)) }
        sections.append(CPListSection(items: Array(quick.prefix(room[0])), header: String(localized: "Avvio rapido"), sectionIndexTitle: nil))

        if room[1] > 0 {
            let row = mixRow(mixes, covers: &wanted)
            sections.append(CPListSection(items: [row]))
        }
        let chosen = CarMenu.SongList(title: String(localized: "Scelti per te"), tracks: picks)
        let songs = picks.indices.prefix(room[2]).map { place in
            song(picks[place], covers: &wanted, rows: &rows) { $0.start(chosen, at: place) }
        }
        sections.append(CPListSection(items: songs, header: chosen.title, sectionIndexTitle: nil))
        let listened = recent.prefix(room[3]).map { track in
            song(track, covers: &wanted, rows: &rows) { $0.player.playRadio(from: track) }
        }
        sections.append(CPListSection(items: listened, header: String(localized: "Ascoltati di recente"), sectionIndexTitle: nil))
        fill(home, sections, rows: rows, covers: wanted)
    }

    private func showPlaylists() {
        let all = PlaylistUsage.sorted(library.playlists).filter { !$0.tracks.isEmpty }.prefix(CPListTemplate.maximumItemCount)
        let page = ObjectIdentifier(playlists)
        let content = all.map { playlist in
            "\(playlist.id) \(playlist.name) \(playlist.tracks.count) \(playlist.coverFile ?? "") "
                + CarMenu.covers(playlist.tracks).map(\.id).joined(separator: " ")
        }
        guard shown[page] != content else { return }
        shown[page] = content
        var wanted: [Cover] = []
        let items = all.map { playlist in
            let item = CPListItem(text: playlist.name, detailText: playlist.countLabel, image: Self.picture("music.note.list"),
                                  accessoryImage: nil, accessoryType: .disclosureIndicator)
            wanted.append(Cover(urls: playlist.customCoverURL.map { [$0] } ?? Self.urls(CarMenu.covers(playlist.tracks))) { [weak item] in item?.setImage($0) })
            item.handler = { [weak self] _, done in
                self?.open(playlist.id)
                done()
            }
            return item
        }
        fill(playlists, [CPListSection(items: Array(items))], rows: [], covers: wanted)
    }

    private func open(_ id: UUID) {
        guard let playlist = library.playlist(id) else { return }
        PlaylistUsage.noteOpened(id)
        if let opened { forget(opened) }
        let page = CPListTemplate(title: playlist.name, sections: [])
        page.emptyViewTitleVariants = [String(localized: "La playlist è vuota.")]
        opened = page
        openedID = id
        show(CarMenu.SongList(title: playlist.name, tracks: playlist.tracks, playlist: id), on: page)
        controller.pushTemplate(page, animated: true, completion: nil)
    }

    /// A page of songs: the row that plays them all at random, then each of them.
    private func show(_ list: CarMenu.SongList, on page: CPListTemplate) {
        let content = [list.title] + list.tracks.map(\.id)
        guard shown[ObjectIdentifier(page)] != content else { return }
        shown[ObjectIdentifier(page)] = content
        guard !list.tracks.isEmpty else { return fill(page, [], rows: [], covers: []) }
        var wanted: [Cover] = []
        var rows: [(CPListItem, String)] = []
        let shuffle = CPListItem(text: String(localized: "Riproduzione casuale"), detailText: nil, image: Self.picture("shuffle"))
        shuffle.handler = { [weak self] _, done in
            self?.start(list, at: Int.random(in: list.tracks.indices), shuffled: true)
            self?.showPlayer()
            done()
        }
        let songs = CarMenu.rows(of: list, most: CPListTemplate.maximumItemCount).map { place in
            song(list.tracks[place], covers: &wanted, rows: &rows) { $0.start(list, at: place) }
        }
        fill(page, [CPListSection(items: [shuffle] + songs)], rows: rows, covers: wanted)
    }

    private func showQueue() {
        var wanted: [Cover] = []
        let tracks = player.queue
        let items = CarMenu.upcoming(tracks, after: player.index, most: CPListTemplate.maximumItemCount).map { place in
            let track = tracks[place]
            let item = row(track, covers: &wanted)
            item.handler = { [weak self] _, done in
                self?.jump(to: track, listedAt: place)
                done()
            }
            return item
        }
        fill(queue, items.isEmpty ? [] : [CPListSection(items: items)], rows: [], covers: wanted)
    }

    private func jump(to track: Track, listedAt place: Int) {
        if let place = CarMenu.place(of: track.id, listedAt: place, in: player.queue, after: player.index) { player.jump(to: place) }
        showPlayer()
    }

    private func fill(_ page: CPListTemplate, _ sections: [CPListSection], rows: [(CPListItem, String)], covers wanted: [Cover]) {
        let id = ObjectIdentifier(page)
        songRows[id] = rows.map { (item: $0.0, id: $0.1) }
        page.updateSections(sections.filter { !$0.items.isEmpty })
        markPlaying()
        covers[id]?.cancel()
        covers[id] = load(wanted)
    }

    private func forget(_ page: CPListTemplate) {
        let id = ObjectIdentifier(page)
        covers.removeValue(forKey: id)?.cancel()
        songRows[id] = nil
        shown[id] = nil
    }

    // MARK: Rows

    /// What the quick-play widget's buttons do too. The row says it's working until the music is heard.
    private func start(_ title: String, _ detail: String?, symbol: String, _ quick: QuickStart) -> CPListItem {
        let item = CPListItem(text: title, detailText: detail, image: Self.picture(symbol))
        item.handler = { [weak self] _, done in
            Task {
                await quick.play()
                done()
                self?.showPlayer()
            }
        }
        return item
    }

    private func row(_ track: Track, covers wanted: inout [Cover]) -> CPListItem {
        let item = CPListItem(text: track.title, detailText: track.artist, image: Self.picture("music.note"))
        wanted.append(Cover(urls: Self.urls([track])) { [weak item] in item?.setImage($0) })
        return item
    }

    private func song(_ track: Track, covers wanted: inout [Cover], rows: inout [(CPListItem, String)],
                      plays: @escaping (CarScreen) -> Void) -> CPListItem {
        let item = row(track, covers: &wanted)
        item.playingIndicatorLocation = .trailing
        item.handler = { [weak self] _, done in
            if let self {
                plays(self)
                self.showPlayer()
            }
            done()
        }
        rows.append((item, track.id))
        return item
    }

    /// The day's mixes, side by side.
    private func mixRow(_ mixes: [DailyMix], covers wanted: inout [Cover]) -> CPListImageRowItem {
        let shown = Array(mixes.prefix(Int(CPMaximumNumberOfGridImages)))
        let elements = shown.map { mix in
            let element = CPListImageRowItemRowElement(image: Self.picture("music.note.list"), title: mix.artist, subtitle: nil)
            wanted.append(Cover(urls: Self.urls(CarMenu.covers(mix.covers))) { [weak element] in element?.image = $0 })
            return element
        }
        let row = CPListImageRowItem(text: String(localized: "I tuoi mix del giorno"), elements: elements, allowsMultipleLines: false)
        row.listImageRowHandler = { [weak self] _, place, done in
            guard let self, shown.indices.contains(place) else { return done() }
            Task {
                await self.play(shown[place])
                done()
            }
        }
        return row
    }

    // MARK: Playing

    private func start(_ list: CarMenu.SongList, at place: Int, shuffled: Bool? = nil) {
        player.play(list.tracks, startAt: place, source: list.title, shuffled: shuffled, playlist: list.playlist)
    }

    private func play(_ mix: DailyMix) async {
        do {
            let tracks = try await Recommendations.tracks(for: mix)
            guard !tracks.isEmpty else { throw InnerTubeError.notFound }
            player.play(tracks, source: String(localized: "Mix del giorno · \(mix.artist)"))
            showPlayer()
        } catch {
            say(error.localizedDescription)
        }
    }

    /// The system's page of the song playing, once: under the queue's page it is gone back to.
    private func showPlayer() {
        let nowPlaying = CPNowPlayingTemplate.shared
        guard player.current != nil, controller.topTemplate !== nowPlaying else { return }
        if controller.templates.contains(where: { $0 === nowPlaying }) {
            controller.pop(to: nowPlaying, animated: true, completion: nil)
        } else {
            controller.pushTemplate(nowPlaying, animated: true, completion: nil)
        }
    }

    private func updateHeart() {
        guard let track = player.current, !track.isPodcastEpisode else { return CPNowPlayingTemplate.shared.updateNowPlayingButtons([]) }
        guard let image = UIImage(systemName: library.isLiked(track) ? "heart.fill" : "heart") else { return }
        let heart = CPNowPlayingImageButton(image: image) { [weak self] _ in
            guard let self, let track = self.player.current else { return }
            self.library.toggleLike(track)
        }
        CPNowPlayingTemplate.shared.updateNowPlayingButtons([heart])
    }

    private func say(_ message: String) {
        guard controller.presentedTemplate == nil else { return }
        let ok = CPAlertAction(title: String(localized: "OK"), style: .cancel) { [weak self] _ in
            self?.controller.dismissTemplate(animated: true, completion: nil)
        }
        controller.presentTemplate(CPAlertTemplate(titleVariants: [message], actions: [ok]), animated: true, completion: nil)
    }

    // MARK: Covers

    private struct Cover {
        let urls: [URL]
        let show: @MainActor (UIImage) -> Void
    }

    /// The pixels of a row's picture on the sharpest car screens.
    private static var pixels: Int { Int(max(CPListItem.maximumImageSize.width, 44) * 3) }

    private static func urls(_ tracks: [Track]) -> [URL] {
        tracks.compactMap { Storage.localArtwork(for: $0) ?? $0.mediumArtworkURL }
    }

    /// A few at a time, from the top, and not beyond what anyone scrolls to while driving.
    private func load(_ wanted: [Cover]) -> Task<Void, Never> {
        let pixels = Self.pixels
        return Task {
            for start in stride(from: 0, to: min(wanted.count, 120), by: 6) {
                await withTaskGroup(of: (Int, UIImage?).self) { group in
                    for place in start..<min(start + 6, wanted.count) {
                        let urls = wanted[place].urls
                        group.addTask { (place, await Self.image(urls, pixels: pixels)) }
                    }
                    for await (place, image) in group {
                        if let image, !Task.isCancelled { wanted[place].show(image) }
                    }
                }
                if Task.isCancelled { return }
            }
        }
    }

    /// A cover, or four of them, filling a square.
    private nonisolated static func image(_ urls: [URL], pixels: Int) async -> UIImage? {
        var images: [UIImage] = []
        for url in urls {
            guard let image = await ImageCache.shared.image(for: url, pixels: urls.count == 4 ? pixels / 2 : pixels) else { continue }
            images.append(image)
        }
        guard let first = images.first else { return nil }
        if images.count < 4, first.size.width == first.size.height { return first }
        let side = CGFloat(pixels), half = side / 2
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { context in
            func draw(_ image: UIImage, in square: CGRect) {
                context.cgContext.saveGState()
                context.clip(to: square)
                image.draw(in: CarMenu.filling(square, with: image.size))
                context.cgContext.restoreGState()
            }
            guard images.count == 4 else { return draw(first, in: CGRect(x: 0, y: 0, width: side, height: side)) }
            for (place, image) in images.enumerated() {
                draw(image, in: CGRect(x: place % 2 == 0 ? 0 : half, y: place < 2 ? 0 : half, width: half, height: half))
            }
        }
    }

    /// A symbol on the app's colours, for the rows without a cover and until one arrives.
    private static func picture(_ symbol: String) -> UIImage {
        if let made = pictures[symbol] { return made }
        let size = CGSize(width: 100, height: 100)
        let made = UIGraphicsImageRenderer(size: size).image { context in
            UIColor(red: 0.24, green: 0.18, blue: 0.42, alpha: 1).setFill()
            context.fill(CGRect(origin: .zero, size: size))
            let configuration = UIImage.SymbolConfiguration(pointSize: 40, weight: .semibold)
            guard let image = UIImage(systemName: symbol, withConfiguration: configuration)?.withTintColor(.white, renderingMode: .alwaysOriginal)
            else { return }
            image.draw(at: CGPoint(x: (size.width - image.size.width) / 2, y: (size.height - image.size.height) / 2))
        }
        pictures[symbol] = made
        return made
    }

    private static var pictures: [String: UIImage] = [:]
}

extension CarScreen: CPNowPlayingTemplateObserver {
    func nowPlayingTemplateUpNextButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        guard controller.topTemplate !== queue else { return }
        showQueue()
        controller.pushTemplate(queue, animated: true, completion: nil)
    }

    func nowPlayingTemplateAlbumArtistButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {}
}
#endif
