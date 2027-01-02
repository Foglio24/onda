import Combine
import Foundation
import UIKit

/// "Ascolta insieme" in this app: the room, joined to the player. In a room the player's buttons go through here
/// (`takes`), the app's as the lock screen's and the headphones': on a guest's device they ask the holder's app,
/// which is the one everyone follows.
@MainActor
final class ListenTogether: ObservableObject {
    static let shared = ListenTogether()

    let room: Room
    /// The room as the screens show it.
    @Published private(set) var state = RoomState()
    /// A room to join, from a link or found next door: the app asks first.
    @Published private(set) var invitation: Invitation?
    /// A short message for whichever screen is open; it goes away by itself.
    @Published private(set) var notice: String?

    struct Invitation: Equatable {
        let code: String
        /// The room next door, as it was when it was found.
        var nearby: NearbyRoom?
    }

    /// The rooms next door ("Dispositivi vicini").
    @Published private(set) var around = NearbyState()

    /// The room's page is open somewhere: it says itself why the last room ended, and keeps looking around.
    var pagesOpen = 0 {
        didSet { if (pagesOpen > 0) != (oldValue > 0) { nearby.watch(pagesOpen > 0) } }
    }

    private var justOpened = false
    /// "Apri una stanza all'avvio".
    private var atLaunch = RoomAtLaunch()
    private var isInFront = false
    private let nearby: Nearby
    private var noticeTask: Task<Void, Never>?
    private var watching: Set<AnyCancellable> = []

    private init() {
        // (Without the account service in the build there are no rooms, and nothing that opens one.)
        let room = Room(origin: AccountService.shared.origin ?? URL(fileURLWithPath: "/"), output: PlayerController.shared, line: LaunchScene.roomLine)
        self.room = room
        nearby = Nearby(radio: LaunchScene.radio ?? BluetoothRadio(), look: { code in
            if let glimpse = LaunchScene.roomGlimpse { return glimpse }
            return try await room.look(at: code)
        })
        room.onRefused = { [weak self] in self?.refused($0) }
        room.$state.sink { [weak self] in self?.tell($0) }.store(in: &watching)
        nearby.$state.sink { [weak self] in self?.around = $0 }.store(in: &watching)
    }

    /// The room as it is now; why it ended is said once, wherever the user is.
    private func tell(_ new: RoomState) {
        let ended = new.end != nil && new.end != state.end
        let alone = state.info.map { info in !info.people.contains { $0.here && $0.id != info.me } } ?? true
        let entered = state.info == nil && new.info != nil
        state = new
        updateNearby()
        // (Nobody pressed anything for this one: it says that it's there.)
        if entered, atLaunch.isOwn, let info = new.info { say(info.line) }
        guard ended, let why = new.end else { return }
        if atLaunch.ended(why, alone: alone) {
            // (Once the room has finished telling its end. Without a connection the next one waits for the app to come back.)
            Task {
                self.forget()
                if why != .offline { self.openAtLaunch() }
            }
            return
        }
        Task {
            guard self.pagesOpen == 0, let message = self.state.end?.message else { return }
            self.say(message)
            self.forget()
        }
    }

    var inRoom: Bool { room.info != nil }
    /// Someone else holds the room: this player plays what theirs does.
    var follows: Bool { room.info.map { !$0.holds } ?? false }

    // MARK: Nearby

    /// "Dispositivi vicini": whoever is near finds the room opened here, and theirs are found here.
    var findsNearby: Bool {
        get { UserDefaults.standard.bool(forKey: Preferences.roomNearby) || LaunchScene.radio != nil }
        set {
            objectWillChange.send()
            UserDefaults.standard.set(newValue, forKey: Preferences.roomNearby)
            updateNearby()
        }
    }

    private func updateNearby() {
        nearby.update(on: findsNearby && AccountService.shared.origin != nil, room: state.info?.code, holds: state.info?.holds == true)
    }

    /// The app came to the front, or left it.
    func appIsInFront(_ inFront: Bool) {
        if inFront { nearby.glance() } else { nearby.away() }
        room.appIsInFront(inFront)
        isInFront = inFront
        if inFront { openAtLaunch() }
    }

    // MARK: At launch

    /// "Apri una stanza all'avvio", on iPhone and iPad: a Mac's app stays open for days.
    static let canOpenAtLaunch = !ProcessInfo.processInfo.isMacCatalystApp

    private func openAtLaunch() {
        guard atLaunch.isDue else { return }
        Task {
            // A room's link that opened the app is given to it a moment later: the question it asks comes first.
            try? await Task.sleep(for: .seconds(1))
            guard self.isInFront else { return }
            let account = AccountService.shared
            let isOn = Self.canOpenAtLaunch && !account.needsSignIn &&
                UserDefaults.standard.bool(forKey: Preferences.roomAtLaunch) && account.isAvailable
            let isBusy = self.inRoom || self.state.entering || self.invitation != nil
            guard self.atLaunch.opens(isOn: isOn, isBusy: isBusy, canOpen: !NetworkMonitor.shared.isOffline) else { return }
            self.room.open(name: self.name.isEmpty ? self.unnamed : self.name)
        }
    }

    /// Who the others see when no name was ever typed: "iPhone" or "iPad".
    var unnamed: String { UIDevice.current.model }

    /// A room next door, chosen or come up by itself (once: it's not offered again): as with a link, the question comes first.
    func enter(_ room: NearbyRoom) {
        nearby.dismiss(room.code)
        invitation = Invitation(code: room.code, nearby: room)
    }

    // MARK: In and out

    /// The name the others see: the one typed last, or to begin with the account's first name.
    var name: String {
        let typed = UserDefaults.standard.string(forKey: Preferences.roomName) ?? ""
        return typed.isEmpty ? accountName : typed
    }

    private var accountName: String { AccountService.shared.details?.profile?.firstName?.trimmingCharacters(in: .whitespaces) ?? "" }

    /// Who the others see in a room opened at launch when no name was typed.
    var nameWithoutTyping: String { accountName.isEmpty ? unnamed : accountName }

    func open(name: String) {
        keep(name)
        atLaunch.choseRoom()
        justOpened = true
        room.open(name: name)
    }

    /// Whether the room was opened here a moment ago; said once, to the page that begins with the invitation.
    func takeJustOpened() -> Bool {
        defer { justOpened = false }
        return justOpened
    }

    /// `listens`: the music is heard here too; otherwise only on the device of who holds the room.
    func join(_ code: String, name: String, listens: Bool = true) {
        keep(name)
        atLaunch.choseRoom()
        justOpened = false
        room.join(code, name: name, listens: listens)
    }

    func setListens(_ listens: Bool) { room.setListens(listens) }

    func keep(_ name: String) {
        UserDefaults.standard.set(name.trimmingCharacters(in: .whitespacesAndNewlines), forKey: Preferences.roomName)
    }

    func leave() { room.leave() }
    func close() { room.close() }
    func setOpen(_ open: Bool) { room.setOpen(open) }

    /// What's pressed in the room's own queue (its places, not the player's).
    func choose(_ ask: RoomAsk) {
        if !room.choose(ask) { say(cantChoose(ask)) }
    }
    func forget() { room.forget() }

    /// A room's link was opened (`seaglass://r/<code>`): nothing is joined by a link alone.
    func invite(_ link: URL) -> Bool {
        guard link.scheme == "seaglass", link.host() == "r", let code = RoomMessages.code(in: link.absoluteString) else { return false }
        if room.info?.code != code { invitation = Invitation(code: code) }
        return true
    }

    func closeInvitation() { invitation = nil }

    // MARK: The player's buttons

    /// True when the room took `ask`, so the player has nothing to do by itself.
    func takes(_ ask: RoomAsk) -> Bool {
        guard let info = room.info else { return false }
        if info.holds, case .start = ask {
            // The holder plays something else: that's what the room plays now.
            room.takeOver()
            return false
        }
        if !room.ask(ask) { say(cantChoose(ask)) }
        return true
    }

    /// True, and says so, when what was pressed would part the devices (`always`), or isn't a guest's to change.
    func forbids(always: Bool = false) -> Bool {
        guard let info = room.info else { return false }
        if always {
            say(String(localized: "Non disponibile in una stanza."))
        } else if !info.holds {
            say(String(localized: "Lo sceglie chi tiene la stanza."))
        } else if info.pausedForMe {
            say(String(localized: "In pausa solo per te: gli altri continuano."))
        } else {
            return false
        }
        return true
    }

    /// A pause that is only this person's (a phone call, the sleep timer, the volume at zero): the others go on.
    /// False outside a room.
    func pausesHere(_ paused: Bool) -> Bool {
        guard inRoom else { return false }
        room.pauseForMe(paused)
        return true
    }

    private func cantChoose(_ ask: RoomAsk) -> String {
        guard let info = room.info else { return "" }
        if !info.connected { return String(localized: "Connessione alla stanza persa: sto riprovando.") }
        if !info.mayChoose { return String(localized: "In questa stanza la musica la sceglie solo \(info.hostName).") }
        switch ask {
        case .add, .playNext, .start: return String(localized: "I file del dispositivo non si possono ascoltare insieme.")
        default: return String(localized: "Non disponibile in una stanza.")
        }
    }

    private func refused(_ code: String) {
        switch code {
        case "host_away": say(String(localized: "\(room.info?.hostName ?? "") ha perso la connessione: riprova tra poco."))
        case "not_open": say(cantChoose(.play))
        default: break
        }
    }

    // MARK: Notices

    func say(_ text: String) {
        guard !text.isEmpty else { return }
        notice = text
        noticeTask?.cancel()
        noticeTask = Task {
            try? await Task.sleep(for: .seconds(3.5))
            if !Task.isCancelled { self.notice = nil }
        }
    }

    func closeNotice() { notice = nil }
}

extension RoomEnd {
    /// Why a room ended, in words; nil when there's nothing to say (the user left it).
    var message: String? {
        switch self {
        case .left: nil
        case .closed: String(localized: "La stanza è stata chiusa.")
        case .expired, .notFound: String(localized: "Questa stanza non c'è più: chiedi un nuovo link.")
        case .lost: String(localized: "Connessione alla stanza persa.")
        case .elsewhere: String(localized: "Ora sei nella stanza da un'altra finestra o un altro dispositivo.")
        case .full: String(localized: "Questa stanza è al completo.")
        case .update: String(localized: "Per entrare serve l'ultima versione di Seaglass.")
        case .busy: String(localized: "Troppi tentativi: riprova tra qualche minuto.")
        case .unavailable: String(localized: "Le stanze non sono disponibili in questo momento: riprova più tardi.")
        case .offline: String(localized: "Connessione non riuscita. Controlla la rete e riprova.")
        }
    }
}

extension RoomInfo {
    /// The room in one line: what matters most of how it is.
    var line: String {
        let others = people.filter { $0.here && $0.id != me }
        if !connected { return String(localized: "Connessione alla stanza persa: sto riprovando.") }
        if pausedForMe { return String(localized: "In pausa solo per te: gli altri continuano.") }
        if onlyHere {
            return holds ? String(localized: "Questo brano è un file del tuo dispositivo: gli altri non lo sentono.")
                : String(localized: "\(hostName) ascolta un file del suo dispositivo.")
        }
        switch others.count {
        case 0: return String(localized: "Stanza aperta: manda il link per ascoltare insieme.")
        case 1: return String(localized: "Ascolti insieme a \(others[0].name).")
        default: return String(localized: "Ascoltate insieme in \(others.count + 1).")
        }
    }
}
