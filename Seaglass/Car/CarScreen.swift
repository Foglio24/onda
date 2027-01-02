#if canImport(CarPlay) && !targetEnvironment(macCatalyst)
import CarPlay
import Combine
import MediaPlayer
import UIKit

/// The pages of Seaglass on a car's screen: Home, Recenti, Cerca and Libreria, what opens from them, the coming songs, and
/// the system's Now Playing. Only Apple's templates, as CarPlay asks of an audio app: no lyrics and nothing to type.
///
/// What each page lists is in `CarPages`, the pictures in `CarPictures`, what can be checked without a car in `CarMenu`.
@MainActor
final class CarScreen: NSObject {
    let controller: CPInterfaceController
    var player: PlayerController { .shared }
    var library: Library { .shared }

    let home = CPListTemplate(title: String(localized: "Home"), sections: [])
    let recents = CPListTemplate(title: String(localized: "Recenti"), sections: [])
    let browse = CPListTemplate(title: String(localized: "Cerca"), sections: [])
    let shelf = CPListTemplate(title: String(localized: "Libreria"), sections: [])
    /// The songs that come next, over the Now Playing page.
    private let queue = CPListTemplate(title: String(localized: "Coda"), sections: [])

    /// The pages opened that show the library: how each is written again when it changes.
    private var refreshes: [ObjectIdentifier: () -> Void] = [:]
    private var watching: Set<AnyCancellable> = []
    /// Each page's covers on their way.
    private var covers: [ObjectIdentifier: Task<Void, Never>] = [:]
    /// Covers whose preferred image was unavailable while the page was written.
    private var failedCovers: [ObjectIdentifier: [Cover]] = [:]
    /// Each page's rows that may be what plays, to mark them.
    private var marks: [ObjectIdentifier: [Mark]] = [:]
    /// What each page shows: made again, a page goes back to its top, so only when something changed.
    private var shown: [ObjectIdentifier: [String]] = [:]
    private(set) var picks: [Track] = []
    private var picksTask: Task<Void, Never>?

    /// A row, and whether it's what plays.
    struct Mark {
        let item: CPListItem
        let plays: @MainActor (NowPlayingState) -> Bool
    }

    init(_ controller: CPInterfaceController) {
        self.controller = controller
        super.init()
        // The user's own songs: their folders opened, as the app's window does when there is one.
        _ = LocalMusic.shared

        for (page, title, symbol) in [(home, String(localized: "Home"), "house.fill"), (recents, String(localized: "Recenti"), "clock.fill"),
                                      (browse, String(localized: "Cerca"), "magnifyingglass"), (shelf, String(localized: "Libreria"), "books.vertical.fill")] {
            page.tabTitle = title
            page.tabImage = UIImage(systemName: symbol)
        }
        // "Chiedi a Siri", as the system writes it: nothing can be typed while driving.
        if SeaglassDelegate.hasSiri {
            home.assistantCellConfiguration = CPAssistantCellConfiguration(position: .top, visibility: .always, assistantAction: .playMedia)
        }
        recents.emptyViewTitleVariants = [String(localized: "Cronologia vuota")]
        recents.emptyViewSubtitleVariants = [String(localized: "I brani che ascolti appariranno qui.")]
        queue.emptyViewTitleVariants = [String(localized: "La coda è vuota")]

        let nowPlaying = CPNowPlayingTemplate.shared
        nowPlaying.isUpNextButtonEnabled = true
        nowPlaying.upNextTitle = String(localized: "Coda")
        nowPlaying.add(self)
        player.isInCar = true

        showLibrary()
        showBrowse()
        showShelf()
        updatePlayer()
        showRoot()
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
        failedCovers = [:]
        marks = [:]
        refreshes = [:]
        CPNowPlayingTemplate.shared.remove(self)
        player.isInCar = false
    }

    // MARK: What changes

    private func showRoot() {
        let root: CPTemplate
        if AccountService.shared.needsSignIn {
            let signIn = CPListTemplate(title: String(localized: "Seaglass"), sections: [])
            signIn.emptyViewTitleVariants = [String(localized: "Accedi a Seaglass sul tuo iPhone.")]
            root = signIn
        } else {
            root = CPTabBarTemplate(templates: [home, recents, browse, shelf])
        }
        controller.setRootTemplate(root, animated: false, completion: nil)
    }

    private func watch() {
        AccountService.shared.$isSignedIn.dropFirst()
            .receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.showRoot() }
            .store(in: &watching)
        // (Published values come before they are set: the pages read the library a moment later.)
        let saved = SavedCatalog.shared, podcasts = PodcastLibrary.shared
        Publishers.MergeMany(library.$liked.map { _ in () }.eraseToAnyPublisher(), library.$playlists.map { _ in () }.eraseToAnyPublisher(),
                             library.$history.map { _ in () }.eraseToAnyPublisher(), saved.$albums.map { _ in () }.eraseToAnyPublisher(),
                             saved.$artists.map { _ in () }.eraseToAnyPublisher(), podcasts.$followed.map { _ in () }.eraseToAnyPublisher(),
                             podcasts.$recent.map { _ in () }.eraseToAnyPublisher())
            .dropFirst(7)
            .debounce(for: .seconds(1), scheduler: RunLoop.main)
            .sink { [weak self] in self?.showLibrary() }
            .store(in: &watching)
        player.nowPlaying.$currentID.combineLatest(player.nowPlaying.$isPlaying, player.nowPlaying.$playlistID)
            .receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.markPlaying() }
            .store(in: &watching)
        player.nowPlaying.$currentID.map { _ in () }.merge(with: library.$liked.map { _ in () })
            .receive(on: RunLoop.main)
            .sink { [weak self] in self?.updatePlayer() }
            .store(in: &watching)
        player.$queue.map { _ in () }.merge(with: player.$index.map { _ in () })
            .debounce(for: .milliseconds(300), scheduler: RunLoop.main)
            .sink { [weak self] in
                guard let self, self.controller.topTemplate === self.queue else { return }
                self.showQueue()
            }
            .store(in: &watching)
        // A cover read while protected data was unavailable can be tried when iOS opens it again.
        NotificationCenter.default.publisher(for: UIApplication.protectedDataDidBecomeAvailableNotification)
            .receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.retryCovers() }
            .store(in: &watching)
        // The music doesn't start, or stops: whoever drives isn't looking at the iPhone, which says why.
        player.$errorMessage.dropFirst().compactMap { $0 }
            .receive(on: RunLoop.main)
            .sink { [weak self] in self?.say($0) }
            .store(in: &watching)
    }

    private func showLibrary() {
        showHome()
        showRecents()
        for refresh in refreshes.values { refresh() }
    }

    private func markPlaying() {
        let now = player.nowPlaying
        for mark in marks.values.joined() {
            let plays = now.isPlaying && mark.plays(now)
            if mark.item.isPlaying != plays { mark.item.isPlaying = plays }
        }
    }

    // MARK: Pages

    /// What a page is made of, put together as its rows are.
    struct Draft {
        var sections: [CPListSection] = []
        var marks: [Mark] = []
        var covers: [Cover] = []

        /// (CarPlay leaves out a section with nothing in it: with its title too.)
        mutating func add(_ items: [any CPListTemplateItem], title: String? = nil) {
            guard !items.isEmpty else { return }
            sections.append(CPListSection(items: items, header: title, sectionIndexTitle: nil))
        }
    }

    /// Writes a page, unless it already shows the same `content`.
    func write(_ page: CPListTemplate, showing content: [String], _ make: (inout Draft) -> Void) {
        let id = ObjectIdentifier(page)
        guard shown[id] != content else { return }
        shown[id] = content
        var draft = Draft()
        make(&draft)
        marks[id] = draft.marks
        page.updateSections(draft.sections)
        markPlaying()
        loadCovers(draft.covers, for: id)
    }

    private func loadCovers(_ wanted: [Cover], for id: ObjectIdentifier) {
        covers.removeValue(forKey: id)?.cancel()
        failedCovers[id] = nil
        guard !wanted.isEmpty else { return }
        covers[id] = load(wanted) { [weak self] retry in
            self?.covers[id] = nil
            if !retry.isEmpty { self?.failedCovers[id] = retry }
        }
    }

    /// Retry after the car's scene comes back or the phone's data becomes readable.
    func retryCovers() {
        let failed = failedCovers
        for (id, wanted) in failed { loadCovers(wanted, for: id) }
    }

    /// Opens a page over the ones there are. `write` fills it, and again each time the library changes.
    func openPage(_ title: String, empty: String? = nil, write: @escaping (CPListTemplate) -> Void) {
        for id in Set(refreshes.keys).subtracting(controller.templates.map { ObjectIdentifier($0) }) { forget(id) }
        let page = CPListTemplate(title: title, sections: [])
        if let empty { page.emptyViewTitleVariants = [empty] }
        refreshes[ObjectIdentifier(page)] = { [weak page] in if let page { write(page) } }
        write(page)
        push(page)
    }

    private func forget(_ id: ObjectIdentifier) {
        refreshes[id] = nil
        covers.removeValue(forKey: id)?.cancel()
        failedCovers[id] = nil
        marks[id] = nil
        shown[id] = nil
    }

    /// Over the pages there are, or in the last ones' place when there would be too many. `above`: how many more may open over it.
    private func push(_ page: CPTemplate, above: Int = 0) {
        let pages = controller.templates, kept = CarMenu.kept(of: pages.count, adding: 1 + above)
        guard pages.count > kept else { return controller.pushTemplate(page, animated: true, completion: nil) }
        controller.pop(to: pages[kept - 1], animated: false) { [weak self] _, _ in
            self?.controller.pushTemplate(page, animated: true, completion: nil)
        }
    }

    /// The system's page of the song playing, once: under the queue's page it is gone back to.
    func showPlayer() {
        let nowPlaying = CPNowPlayingTemplate.shared
        guard player.current != nil, controller.topTemplate !== nowPlaying else { return }
        if controller.templates.contains(where: { $0 === nowPlaying }) {
            controller.pop(to: nowPlaying, animated: true, completion: nil)
        } else {
            // Room for the queue, or the song's album, over it.
            push(nowPlaying, above: 1)
        }
    }

    func say(_ message: String) {
        guard controller.presentedTemplate == nil else { return }
        let ok = CPAlertAction(title: String(localized: "OK"), style: .cancel) { [weak self] _ in
            self?.controller.dismissTemplate(animated: true, completion: nil)
        }
        controller.presentTemplate(CPAlertTemplate(titleVariants: [message], actions: [ok]), animated: true, completion: nil)
    }

    // MARK: The queue

    private func showQueue() {
        shown[ObjectIdentifier(queue)] = nil
        write(queue, showing: []) { draft in
            let tracks = player.queue
            draft.add(CarMenu.upcoming(tracks, after: player.index, most: CPListTemplate.maximumItemCount).map { place in
                let track = tracks[place]
                let item = row(track, in: &draft)
                item.handler = { [weak self] _, done in
                    self?.jump(to: track, listedAt: place)
                    done()
                }
                return item
            })
        }
    }

    private func jump(to track: Track, listedAt place: Int) {
        if let place = CarMenu.place(of: track.id, listedAt: place, in: player.queue, after: player.index) { player.jump(to: place) }
        showPlayer()
    }

    // MARK: Now Playing

    /// The buttons under the song: liked, at random, again, its radio. The second and the third are the system's own, which
    /// takes their look from what the player tells it (`PlayerController.tellModes`).
    private func updatePlayer() {
        let page = CPNowPlayingTemplate.shared
        guard let track = player.current else {
            page.isAlbumArtistButtonEnabled = false
            return page.updateNowPlayingButtons([])
        }
        page.isAlbumArtistButtonEnabled = track.albumID != nil && !track.isPodcastEpisode
        guard !track.isPodcastEpisode else { return page.updateNowPlayingButtons([]) }
        var buttons: [CPNowPlayingButton] = []
        if let heart = UIImage(systemName: library.isLiked(track) ? "heart.fill" : "heart") {
            buttons.append(CPNowPlayingImageButton(image: heart) { [weak self] _ in
                guard let self, let track = self.player.current else { return }
                self.library.toggleLike(track)
            })
        }
        buttons.append(CPNowPlayingShuffleButton { [weak self] _ in self?.player.toggleShuffle() })
        buttons.append(CPNowPlayingRepeatButton { [weak self] _ in self?.player.cycleRepeat() })
        if !track.isLocal, let radio = UIImage(systemName: "dot.radiowaves.left.and.right") {
            buttons.append(CPNowPlayingImageButton(image: radio) { [weak self] _ in
                guard let self, let track = self.player.current else { return }
                self.player.playRadio(from: track)
            })
        }
        page.updateNowPlayingButtons(buttons)
    }
}

extension CarScreen: CPNowPlayingTemplateObserver {
    func nowPlayingTemplateUpNextButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        guard controller.topTemplate !== queue else { return }
        showQueue()
        overPlayer(queue)
    }

    func nowPlayingTemplateAlbumArtistButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        guard let track = player.current, let album = track.albumID else { return }
        Task { await openAlbum(album) }
    }

    /// A page over Now Playing. The system opens that one too, over any page of ours: when there are already five, those
    /// under it make room.
    private func overPlayer(_ page: CPListTemplate) {
        let nowPlaying = CPNowPlayingTemplate.shared
        guard controller.topTemplate === nowPlaying, controller.templates.count >= 5 else { return push(page) }
        controller.popToRootTemplate(animated: false) { [weak self] _, _ in
            self?.controller.pushTemplate(nowPlaying, animated: false) { _, _ in
                self?.controller.pushTemplate(page, animated: true, completion: nil)
            }
        }
    }
}
#endif
