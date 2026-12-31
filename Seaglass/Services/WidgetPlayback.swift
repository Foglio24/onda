import Foundation

/// Does what the widgets' buttons ask (see `WidgetCommands`), in the app: the system starts it in the
/// background for them, from the Home Screen, the lock screen or a car's display, without opening it.
///
/// Whatever starts music is waited for (`QuickStart`): iOS suspends the app soon after the intent returns, unless
/// it's already playing, and a song takes a few seconds to arrive.
@MainActor
enum WidgetPlayback {
    private static var player: PlayerController { .shared }

    static func perform(_ command: WidgetCommand) async {
        // The user's own songs: their folders opened, as the app's window does when there is one.
        if command == .togglePlayback { _ = LocalMusic.shared }
        switch command {
        case .togglePlayback:
            let pauses = player.isPlaying || player.isLoading
            player.togglePlayPause()
            if !pauses, player.current != nil { await QuickStart.started() }
        case .next: player.next()
        case .recognize: AppRouter.shared.openRecognition()
        case .favourites: await QuickStart.favourites.play()
        case .lastPlaylist: await QuickStart.lastPlaylist.play()
        case .radio: await QuickStart.radio.play()
        }
    }
}
