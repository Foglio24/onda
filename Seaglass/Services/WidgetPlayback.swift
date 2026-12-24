import Foundation

/// Does what the widgets' buttons ask (see `WidgetCommands`), in the app: the system starts it in the
/// background for them, from the Home Screen, the lock screen or a car's display, without opening it.
///
/// Whatever starts music is waited for: iOS suspends the app soon after the intent returns, unless it's
/// already playing, and a song takes a few seconds to arrive.
@MainActor
enum WidgetPlayback {
    private static var player: PlayerController { .shared }
    private static var library: Library { .shared }

    static func perform(_ command: WidgetCommand) async {
        // The user's own songs: their folders opened, as the app's window does when there is one.
        if command.startsMusic { _ = LocalMusic.shared }
        switch command {
        case .togglePlayback:
            let pauses = player.isPlaying || player.isLoading
            player.togglePlayPause()
            if !pauses, player.current != nil { await started() }
        case .next: player.next()
        case .recognize: AppRouter.shared.openRecognition()
        case .favourites: await playFavourites()
        case .lastPlaylist: await playLastPlaylist()
        case .radio: await playRadio()
        }
    }

    /// In random order: from the first one, it would be the same songs at every drive.
    private static func playFavourites() async {
        guard !library.liked.isEmpty else { return await playRadio() }
        player.play(library.liked, startAt: Int.random(in: library.liked.indices),
                    source: String(localized: "Preferiti"), shuffled: true)
        await started()
    }

    /// The playlist opened last, as its page plays it. Already in the queue, it goes on from where it is.
    private static func playLastPlaylist() async {
        guard let playlist = PlaylistUsage.sorted(library.playlists).first(where: { !$0.tracks.isEmpty })
        else { return await playFavourites() }
        if player.nowPlaying.playlistID == playlist.id, player.current != nil {
            if !player.isPlaying { player.resume() }
        } else {
            let start = player.shuffleEnabled ? Int.random(in: playlist.tracks.indices) : 0
            player.play(playlist.tracks, startAt: start, source: playlist.name, playlist: playlist.id)
        }
        await started()
    }

    private static func playRadio() async {
        if let song = QuickPlay.radioSeed(history: library.history, liked: library.liked, playing: player.current?.id,
                                          pick: { Int.random(in: 0..<$0) }) {
            player.playRadio(from: song)
        } else {
            // Nothing listened to yet: a mix for everyone, as the Home's moods.
            guard let songs = try? await Recommendations.moodTracks(queries: ["feel good songs", "pop hits"]), !songs.isEmpty
            else { return }
            player.play(songs, source: String(localized: "Radio"))
        }
        await started()
    }

    /// Until the music is heard, or it can't be: at most twenty seconds, of the thirty an intent has.
    private static func started() async {
        for _ in 0..<80 {
            if player.isPlaying, !player.isLoading { return }
            if player.errorMessage != nil, !player.isLoading { return }
            try? await Task.sleep(for: .milliseconds(250))
        }
    }
}
