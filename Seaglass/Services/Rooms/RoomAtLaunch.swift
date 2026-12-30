/// "Apri una stanza all'avvio": when Seaglass opens a room of "Ascolta insieme" by itself. Once each time the app is opened,
/// never over a room or an invitation, and again when the one it opened is gone with nobody in it (the service forgets a room
/// left empty for ten minutes, as when the app slept in the background). A room the user leaves or closes stays so.
/// Android has the same rules in RoomAtLaunch.kt.
struct RoomAtLaunch: Equatable {
    /// The app was opened, and has no room yet.
    private(set) var isDue = true
    /// The room, or the way into it, is one opened by itself.
    private(set) var isOwn = false

    /// The app was opened.
    mutating func appOpened() { isDue = true }

    /// Whether to open a room now. `isBusy`: in a room, on the way into one, or invited to one. `canOpen`: there's a
    /// connection; without one it's asked again when the app comes to the front.
    mutating func opens(isOn: Bool, isBusy: Bool, canOpen: Bool) -> Bool {
        guard isDue else { return false }
        guard isOn, !isBusy else {
            isDue = false
            return false
        }
        guard canOpen else { return false }
        isDue = false
        isOwn = true
        return true
    }

    /// The user opened a room or joined one.
    mutating func choseRoom() {
        isDue = false
        isOwn = false
    }

    /// The room ended. True when there's nothing to say, because another will be opened: the user never asked for that one.
    mutating func ended(_ why: RoomEnd, alone: Bool) -> Bool {
        guard isOwn else { return false }
        isOwn = false
        switch why {
        case .expired, .lost, .offline: isDue = alone
        case .left, .closed, .elsewhere, .full, .update, .notFound, .busy, .unavailable: isDue = false
        }
        return isDue
    }

    /// The player ended, and the room with it: the user didn't ask for that either.
    mutating func playerEnded() {
        isDue = isDue || isOwn
        isOwn = false
    }
}
