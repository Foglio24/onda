import Foundation

/// Decides when the current track counts as listened, for Last.fm and ListenBrainz, following Last.fm's
/// rules (ListenBrainz asks for the same): tracks longer than 30 seconds, played for half their length or
/// for 4 minutes.
@MainActor
final class Scrobbler {
    private var track: Track?
    private var startedAt = Date()
    private var listened: TimeInterval = 0
    private var submitted = false

    func begin(_ track: Track) {
        self.track = track
        startedAt = Date()
        listened = 0
        submitted = false
        Task { await LastFM.shared.updateNowPlaying(track) }
        Task { await ListenBrainz.shared.updateNowPlaying(track) }
    }

    /// Something not to scrobble plays now (a podcast episode): the song before it counts no further.
    func stop() {
        track = nil
    }

    func addListeningTime(_ seconds: TimeInterval, trackLength: TimeInterval) {
        guard let track, !submitted else { return }
        listened += seconds
        let length = trackLength > 0 ? trackLength : (track.duration ?? 0)
        guard length > 30, listened >= min(length / 2, 240) else { return }
        submitted = true
        let timestamp = startedAt
        Task { await LastFM.shared.scrobble(track, startedAt: timestamp) }
        Task { await ListenBrainz.shared.listened(track, startedAt: timestamp) }
    }
}
