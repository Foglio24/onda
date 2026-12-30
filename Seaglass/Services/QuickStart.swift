import Foundation

/// Music started with one touch, without choosing a song: the quick-play widget's buttons (`WidgetPlayback`) and the
/// first rows of the car's screen (`CarScreen`). The app may have been started in the background for it, with no window.
@MainActor
enum QuickStart {
    case favourites, lastPlaylist, radio

    private static var player: PlayerController { .shared }
    private static var library: Library { .shared }

    /// Starts it, and returns when it's heard.
    func play() async {
        // The user's own songs: their folders opened, as the app's window does when there is one.
        _ = LocalMusic.shared
        switch self {
        case .favourites: await Self.playFavourites()
        case .lastPlaylist: await Self.playLastPlaylist()
        case .radio: await Self.playRadio()
        }
    }

    /// In random order: from the first one, it would be the same songs at every drive.
    private static func playFavourites() async {
        guard !library.liked.isEmpty else { return await playRadio() }
        player.play(library.liked, startAt: Int.random(in: library.liked.indices),
                    source: String(localized: "Preferiti"), shuffled: true)
        await started()
    }

    /// The playlist opened last, in its order, as its page's play button does. Already in the queue, it goes
    /// on from where it is.
    private static func playLastPlaylist() async {
        guard let playlist = PlaylistUsage.sorted(library.playlists).first(where: { !$0.tracks.isEmpty })
        else { return await playFavourites() }
        if player.nowPlaying.playlistID == playlist.id, player.current != nil {
            if !player.isPlaying { player.resume() }
        } else {
            player.play(playlist.tracks, source: playlist.name, shuffled: false, playlist: playlist.id)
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
    static func started(within seconds: TimeInterval = 20) async {
        for _ in 0..<Int(seconds * 4) {
            if player.isPlaying, !player.isLoading { return }
            if player.errorMessage != nil, !player.isLoading { return }
            try? await Task.sleep(for: .milliseconds(250))
        }
    }
}
