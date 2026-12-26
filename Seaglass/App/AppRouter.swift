import Combine
import SwiftUI

/// A YouTube Music page that can be opened from anywhere (song menus, the player, search).
enum MusicPage: Identifiable, Hashable {
    /// `id` is nil for songs known only by artist name (e.g. from Last.fm): the page looks it up.
    case artist(id: String?, name: String)
    case album(id: String)
    case playlist(id: String, title: String)
    /// A podcast's page ("MPSP…").
    case podcast(id: String)
    /// "Informazioni sul brano": a song's release date, label, credits and so on.
    case song(Track)

    init?(_ item: MusicItem) {
        switch item.kind {
        case .artist: self = .artist(id: item.id, name: item.title)
        case .album: self = .album(id: item.id)
        case .playlist: self = .playlist(id: item.id, title: item.title)
        case .podcast: self = .podcast(id: item.id)
        case .song: return nil
        }
    }

    var id: String {
        switch self {
        case .artist(let id, let name): return "artist-\(id ?? name)"
        case .album(let id): return "album-\(id)"
        case .playlist(let id, _): return "playlist-\(id)"
        case .podcast(let id): return "podcast-\(id)"
        case .song(let track): return "song-\(track.id)"
        }
    }
}

/// App-wide presentation state: the full-screen player, the "add to playlist" sheet and artist,
/// album and playlist pages, which can be asked for from any song menu.
@MainActor
final class AppRouter: ObservableObject {
    static let shared = AppRouter()

    /// Who shows sheets right now: the one on top.
    enum Presenter {
        case root, player, page
    }

    @Published var showPlayer = false
    /// Song recognition, opened from its Control Center control (see `openRecognition`), and the
    /// Premium page in its place where recognition needs Premium.
    @Published var showRecognition = false
    @Published var recognitionPaywall: PremiumFeature?
    /// "Ascolta insieme" (see `RoomSheet`): from the player, or a room's link.
    @Published var showRoom = false
    /// The Home's AutoMix demo (see `AutoMixDemoView`).
    @Published var showAutoMixDemo = false
    /// The account's welcome screen (see `offerAccountWelcome`).
    @Published var showAccountWelcome = false
    /// CI only: the widgets' faces drawn in the app (`LaunchScene`'s "widgets").
    @Published var showWidgetPreview = false
    /// The settings as a sheet: the classic style's profile button (it has no Settings tab).
    @Published var showSettings = false
    /// The classic style's profile menu (Recenti, Impostazioni…); not friends or messages.
    @Published var showProfileMenu = false
    /// A page of the classic profile menu, opened in a sheet (see `ClassicProfileDrawer`).
    @Published var profilePage: ProfilePage?
    /// The classic style's song actions as a bottom sheet (see `TrackActionSheet`).
    @Published var trackActions: Track?
    /// Classic Mac: the right queue / now-playing panel (toggled from the player bar).
    @Published var showMacQueuePanel = UserDefaults.standard.object(forKey: Preferences.macClassicQueueVisible) as? Bool ?? true
    /// Where the mini player is on screen, for the player card to grow out of (see `PlayerCard`).
    /// Not published: it changes with every layout and nothing needs to redraw for it.
    var miniPlayerFrame: CGRect = .zero
    @Published var trackToAdd: Track?
    @Published var page: MusicPage?
    /// A search to run when the Search tab appears (used by `LaunchScene`).
    @Published var pendingSearch: String?
    /// Switch the classic bottom tabs (Library's search icon → Cerca).
    @Published var pendingTab: AppTab?
    /// A playlist's Mix opened from outside its page (used by `LaunchScene`).
    @Published var mixTarget: MixTarget?
    /// The note after a swipe on a song (see `TrackRow`), for a few seconds.
    @Published var toast: TrackToast?

    private init() {}

    func show(_ toast: TrackToast) {
        self.toast = toast
        Task {
            try? await Task.sleep(for: .seconds(3.5))
            if self.toast?.id == toast.id { self.toast = nil }
        }
    }

    /// The presenter on top shows sheets and notes.
    func isOnTop(_ presenter: Presenter) -> Bool {
        topPresenter == presenter
    }

    /// Shows the player. The cover appears without the system's animation: `PlayerCard` grows
    /// out of the mini player itself.
    /// As the recognition button does: the listening sheet, or the Premium page where it needs Premium.
    func openRecognition() {
        guard !closesAccountWelcome(then: openRecognition) else { return }
        if AccountService.shared.unlocks(.recognition) { showRecognition = true } else { recognitionPaywall = .recognition }
    }

    /// The room, or the invitation a link brought: over the player when it is open, once the sheets of the app's
    /// pages are out of the way (only one can be open).
    func openRoom() {
        guard !closesAccountWelcome(then: openRoom) else { return }
        guard hasSheet else {
            showRoom = true
            return
        }
        page = nil
        trackToAdd = nil
        showSettings = false
        profilePage = nil
        trackActions = nil
        showRecognition = false
        recognitionPaywall = nil
        showAutoMixDemo = false
        mixTarget = nil
        Task {
            try? await Task.sleep(for: .seconds(0.7))
            showRoom = true
        }
    }

    /// A sheet of the app's pages is open.
    private var hasSheet: Bool {
        page != nil || trackToAdd != nil || showSettings || profilePage != nil || trackActions != nil || showRecognition
            || recognitionPaywall != nil || showAutoMixDemo || mixTarget != nil
    }

    /// Only the app's pages are on the screen, with nothing over them: a room found nearby may come up.
    var showsOnlyPages: Bool { !hasSheet && !showPlayer && !showRoom && !showAccountWelcome && !showProfileMenu && !showWidgetPreview }

    func roomBinding(fromPlayer: Bool) -> Binding<Bool> {
        Binding(get: { self.showRoom && self.showPlayer == fromPlayer }, set: { self.showRoom = $0 })
    }

    func openPlayer() {
        guard !closesAccountWelcome(then: openPlayer) else { return }
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction) { showPlayer = true }
    }

    /// Invites whoever has no account to make one, when it is time (see `AccountWelcome`) and the app is
    /// doing nothing else: never over the player, a page, an update or a sign-in.
    func offerAccountWelcome() {
        let account = AccountService.shared, updater = AppUpdater.shared
        guard account.welcomeIsDue, !LaunchScene.isActive, !showAccountWelcome, !showRoom, !updater.showsNotice, !updater.showsRestartPrompt,
              UIApplication.shared.applicationState == .active else { return }
        let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }
        guard !windows.isEmpty, windows.allSatisfy({ $0.rootViewController?.presentedViewController == nil }) else { return }
        account.welcomeWasShown()
        showAccountWelcome = true
    }

    /// Asked for from outside the app (a widget) while the welcome screen is open: that closes first, as
    /// two screens can't come over the app at once.
    private func closesAccountWelcome(then open: @escaping () -> Void) -> Bool {
        guard showAccountWelcome else { return false }
        showAccountWelcome = false
        Task {
            try? await Task.sleep(for: .seconds(0.7))
            open()
        }
        return true
    }

    /// The panel the player opens with, once (the Mac's player bar opens it on the lyrics or the queue).
    enum PlayerPanel { case lyrics, queue }
    @Published var playerPanel: PlayerPanel?

    func openPlayer(on panel: PlayerPanel) {
        playerPanel = panel
        openPlayer()
    }

    func toggleMacQueuePanel() {
        showMacQueuePanel.toggle()
        UserDefaults.standard.set(showMacQueuePanel, forKey: Preferences.macClassicQueueVisible)
    }

    func setMacQueuePanel(_ open: Bool) {
        guard showMacQueuePanel != open else { return }
        showMacQueuePanel = open
        UserDefaults.standard.set(open, forKey: Preferences.macClassicQueueVisible)
    }

    /// Removes the player at once, after `PlayerCard` has shrunk it into the mini player.
    func closePlayerNow() {
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction) { showPlayer = false }
    }

    private var topPresenter: Presenter {
        if page != nil { return .page }
        return showPlayer ? .player : .root
    }

    /// Binding for the presenter that is on top: the player while it is open, the tab view otherwise.
    func addToPlaylistBinding(fromPlayer: Bool) -> Binding<Track?> {
        addToPlaylistBinding(for: fromPlayer ? .player : .root)
    }

    func addToPlaylistBinding(for presenter: Presenter) -> Binding<Track?> {
        Binding(
            get: { self.topPresenter == presenter ? self.trackToAdd : nil },
            set: { self.trackToAdd = $0 }
        )
    }

    /// Pages open over the player while it is shown, over the tabs otherwise.
    func pageBinding(fromPlayer: Bool) -> Binding<MusicPage?> {
        Binding(
            get: { self.showPlayer == fromPlayer ? self.page : nil },
            set: { self.page = $0 }
        )
    }
}
