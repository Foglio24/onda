import Foundation

#if canImport(NowPlaying) && !targetEnvironment(macCatalyst)
import NowPlaying
import Observation
import UIKit

/// What iOS 27's NowPlaying framework reads to draw the lock screen and Dynamic Island player.
/// On iOS 27 this replaces MPNowPlayingInfoCenter / MPRemoteCommandCenter entirely: Apple documents
/// mixing the two for local playback as undefined, and with the old path iOS shows Seaglass's song
/// but hands the player (and taps on it) to another music app.
///
/// Framework structs (Artwork, content) are only built inside computed properties, never stored,
/// so nothing breaks on iOS 26, where the framework is absent and its symbols are weakly linked.
@available(iOS 27, *)
@Observable
@MainActor
final class SeaglassMediaSessionModel: @MainActor MediaSessionRepresentable {
    struct Handlers {
        let play: @MainActor () -> Void
        let pause: @MainActor () -> Void
        let togglePlayPause: @MainActor () -> Void
        let next: @MainActor () -> Void
        let previous: @MainActor () -> Void
        let seek: @MainActor (TimeInterval) -> Void
        let skip: @MainActor (TimeInterval) -> Void
        let again: @MainActor (RepeatMode) -> Void
        let shuffle: @MainActor (Bool) -> Void
    }

    /// One session per app.
    let id = (Bundle.main.bundleIdentifier ?? "com.onda.player") + ".nowplaying"

    var contentID = "none"
    var title = ""
    var artist: String?
    var album: String?
    var duration: TimeInterval = 0
    var isPlaying = false
    /// The speed it plays at: an episode's, or a song's with "Tempo".
    var rate: Float = 1
    /// An episode goes back 15 seconds and on 30, as with the older player.
    var isEpisode = false
    var elapsed: TimeInterval = 0
    var timestamp = Date()
    /// The current song's cover, given with the song: the system waits for its picture. One added to a song already
    /// shown isn't looked at.
    var cover: SystemPicture?
    var handlers: Handlers?
    /// Repeat and random order, in a car (see `PlayerController.tellModes`).
    var modes: (again: RepeatMode, isShuffled: Bool)?

    var content: (any MediaContentRepresentable)? {
        guard !title.isEmpty else { return nil }
        var artwork: Artwork?
        if let cover {
            // The system keeps pictures by this id (see `SystemCover`).
            artwork = Artwork(id: cover.id) { _ in try ArtworkRepresentation(data: try await cover.data()) }
        }
        let length: MediaDuration = duration > 0 ? .finite(duration) : .continuous
        if let artist, let album, !album.isEmpty, !isEpisode {
            return MusicContent(id: contentID, songTitle: title, artistName: artist, albumName: album, type: .audio,
                                duration: length, artwork: artwork)
        }
        return GenericContent(id: contentID, title: title, subtitle: artist, type: .audio,
                              duration: length, artwork: artwork)
    }

    var playbackSnapshot: MediaPlaybackSnapshot? {
        let state: MediaPlaybackSnapshot.PlaybackState = isPlaying ? .playing(rate: rate) : .paused
        return MediaPlaybackSnapshot(state: state, elapsedTime: elapsed, timestamp: timestamp)
    }

    var commands: [MediaCommand] {
        guard let handlers else { return [] }
        let skips: [MediaCommand] = isEpisode ? [
            .skipBackward(preferredIntervals: [15]) { handlers.skip(-$0) },
            .skipForward(preferredIntervals: [30]) { handlers.skip($0) },
        ] : []
        var carButtons: [MediaCommand] = []
        if let modes {
            let again: MediaCommand.RepeatMode = modes.again == .one ? .one : modes.again == .all ? .all : .off
            carButtons = [
                .changeRepeatMode(current: again) { handlers.again($0 == .one ? .one : $0 == .all ? .all : .off) },
                .changeShuffleMode(current: modes.isShuffled ? .items : .off, supported: [.off, .items]) { handlers.shuffle($0 != .off) },
            ]
        }
        return [
            .play { handlers.play() },
            .pause { handlers.pause() },
            .togglePlayPause { handlers.togglePlayPause() },
        ] + skips + [
            .next { handlers.next() },
            .previous { handlers.previous() },
            .seekToPosition { handlers.seek($0) },
        ] + carButtons
    }
}

/// A cover on its way: whoever asks for it waits.
struct SystemPicture: Sendable {
    let id: String
    let picture: Task<UIImage?, Never>

    func data() async throws -> Data {
        guard let data = await picture.value?.jpegData(compressionQuality: 0.85) else { throw URLError(.resourceUnavailable) }
        return data
    }
}

/// Owns Seaglass's MediaSession and asks iOS to make it the primary one once music plays.
@available(iOS 27, *)
@MainActor
final class SystemNowPlaying {
    let model = SeaglassMediaSessionModel()
    private var session: MediaSession<SeaglassMediaSessionModel>?
    private var primaryRequest: Task<Void, Never>?

    /// Called right after the audio session is activated for playback, the order Apple asks for.
    func claim() {
        guard session == nil else { return }
        let session = MediaSession(model)
        self.session = session
        primaryRequest = Task { [weak self] in
            do {
                try await session.requestToBecomeApplicationPrimary()
                UserDefaults.standard.set(1, forKey: Preferences.nowPlayingAccepted)
                // Best effort: also ask for the system-wide card (honoured only in the foreground).
                try? await session.requestToBecomeSystemPrimary()
            } catch {
                UserDefaults.standard.set(0, forKey: Preferences.nowPlayingAccepted)
                // Drop it so the next playback retries.
                if self?.session === session { self?.session = nil }
            }
        }
    }
}
#endif
