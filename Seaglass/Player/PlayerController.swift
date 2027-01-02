import AVFoundation
import Combine
import MediaPlayer
import SwiftUI

enum RepeatMode {
    case off, all, one

    var symbol: String { self == .one ? "repeat.1" : "repeat" }

    var next: RepeatMode {
        switch self {
        case .off: return .all
        case .all: return .one
        case .one: return .off
        }
    }
}

enum SleepTimer: Equatable {
    case off
    case at(Date)
    case endOfTrack
}

struct QueueEntry: Identifiable {
    let index: Int
    let track: Track
    var id: Int { index }
}

enum PlayerError: LocalizedError {
    case unavailable
    /// YouTube sends only the beginning of the song, by whatever link; or of every song (see `CutSongs`).
    case cut, everySongCut

    var errorDescription: String? {
        switch self {
        case .unavailable: String(localized: "Questo brano non è disponibile.")
        case .cut: String(localized: "YouTube dà solo l'inizio di questo brano.")
        case .everySongCut: String(localized: "Per ora YouTube dà a questo dispositivo solo l'inizio dei brani.")
        }
    }
}

/// Playback position, kept apart from `PlayerController` so that only the views
/// showing time re-render several times per second.
@MainActor
final class PlaybackProgress: ObservableObject {
    @Published var currentTime: TimeInterval = 0
    @Published var duration: TimeInterval = 0
    /// Where the transition into the next song will happen, in the song's time (nil: none planned,
    /// or not shown; see `Preferences.transitionMark`).
    @Published var transitionMark: TransitionMark?
}

/// The stretch of the playing song a transition takes: the live mix's window, the prepared mix's,
/// or the crossfade at its end.
struct TransitionMark: Equatable {
    var start: TimeInterval
    var end: TimeInterval
    /// A beat of the playing song in the mix (seconds of its time), when the mix is on the beat: the
    /// cover pulses with it (see `CoverPulse`).
    var beat: TimeInterval? = nil
}

/// What song lists and the Home show about playback: the current song, whether it plays, and
/// whether a session is going. Kept apart from `PlayerController`, and changed only when a value
/// really changes, so lists don't redraw for the player's other updates (loading, karaoke
/// progress, lyrics, colours…).
@MainActor
final class NowPlayingState: ObservableObject {
    @Published private(set) var currentID: String?
    @Published private(set) var isPlaying = false
    /// Nothing loaded, or only the queue restored at launch: the Home offers "Riprendi".
    @Published private(set) var isIdle = true

    /// The playlist whose songs play, as long as they come from one.
    @Published private(set) var playlistID: UUID?
    /// What the queue was started from (a playlist's or an album's name…), and whether it's in shuffle.
    @Published private(set) var source = ""
    @Published private(set) var isShuffled = false

    /// The songs playing were started from this playlist or, for what isn't one, this page.
    func plays(playlist: UUID?, source: String) -> Bool {
        guard !isIdle, currentID != nil else { return false }
        if playlist != nil || playlistID != nil { return playlist == playlistID }
        return !source.isEmpty && source == self.source
    }

    fileprivate func update(currentID: String?, isPlaying: Bool, isIdle: Bool, playlistID: UUID?, source: String,
                            isShuffled: Bool) {
        if self.source != source { self.source = source }
        if self.isShuffled != isShuffled { self.isShuffled = isShuffled }
        if self.playlistID != playlistID { self.playlistID = playlistID }
        if self.currentID != currentID { self.currentID = currentID }
        if self.isPlaying != isPlaying { self.isPlaying = isPlaying }
        if self.isIdle != isIdle { self.isIdle = isIdle }
    }
}

/// The queue and the audio engine: AVPlayer, crossfade, background audio, lock screen and Control Center.
@MainActor
final class PlayerController: ObservableObject {
    static let shared = PlayerController()
    static let defaultTint = Color(red: 0.24, green: 0.18, blue: 0.42)

    @Published private(set) var queue: [Track] = [] {
        didSet {
            if isInRoom, queue.map(\.videoId) != oldValue.map(\.videoId) { roomRevision += 1 }
            scheduleQueueSave()
            syncNowPlaying()
        }
    }
    @Published private(set) var index = 0 {
        didSet {
            // Moving on through the songs added to the queue uses them up; going back starts over.
            if index > oldValue {
                queuedAhead = max(0, oldValue + queuedAhead - index)
            } else if index < oldValue {
                queuedAhead = 0
            }
            if queue.indices.contains(index) { playedInQueue.insert(queue[index].id) }
            scheduleQueueSave()
            syncNowPlaying()
        }
    }
    /// How many songs added to the queue ("Riproduci dopo", "Aggiungi in coda") wait right after the
    /// one playing: the next one added goes after them, before the rest of the album, playlist or
    /// radio, as in Spotify's queue. Shuffle leaves them where they are.
    private var queuedAhead = 0
    /// The songs of this queue that have played (or started): turning shuffle on brings back the
    /// others, those before the song playing too, as Spotify and Apple Music do.
    private var playedInQueue: Set<String> = []
    /// The queue was restored at launch and nothing has been loaded yet: the Home's "Riprendi"
    /// card carries on from the saved position.
    @Published private(set) var isRestoredSession = false {
        didSet { syncNowPlaying() }
    }
    @Published private(set) var isPlaying = false {
        didSet { syncNowPlaying() }
    }
    @Published private(set) var isLoading = false
    @Published private(set) var errorMessage: String? = nil
    @Published private(set) var source = "" {
        didSet { syncNowPlaying() }
    }
    @Published private(set) var lyrics: LyricsState = .idle
    @Published private(set) var artworkColor = PlayerController.defaultTint
    /// Blurred cover for the full-screen player's background (see `ArtworkLoader`).
    @Published private(set) var backdrop: UIImage?
    /// "AAC · 129 kbps", "Opus · 160 kbps", or "… · offline" for downloaded songs.
    @Published private(set) var streamInfo: String? = nil
    @Published private(set) var shuffleEnabled = false {
        didSet {
            syncNowPlaying()
            tellModes()
        }
    }
    @Published private(set) var sleepTimer: SleepTimer = .off
    @Published private(set) var karaokeMode: KaraokeMode = .off
    @Published private(set) var karaokeAmount: Float = 1
    @Published private(set) var karaokeStatus: KaraokeStatus = .idle
    @Published var repeatMode: RepeatMode = .off {
        didSet {
            // On Seaglass's engine the queue's first song follows its last without a gap, mixed in too.
            if repeatMode != oldValue, onEngine { prepareAutoMix() }
            tellModes()
        }
    }
    /// Seaglass is on a car's screen, whose player has buttons for repeat and random order.
    var isInCar = false {
        didSet { tellModes() }
    }
    /// What AutoMix plans for the end of the current song, shown in the queue.
    @Published private(set) var autoMixNote: String?
    @Published var autoRadio: Bool {
        didSet { UserDefaults.standard.set(autoRadio, forKey: "player.autoRadio") }
    }
    /// The speed of podcast episodes.
    @Published private(set) var episodeSpeed: Float
    /// The songs' tempo, -0.15…+0.15, and the key lock (see `PlaybackTempo`).
    @Published private(set) var songTempo: Double = PlaybackTempo.tempo
    @Published private(set) var tempoLimit: Double = PlaybackTempo.limit
    @Published private(set) var keyLock: Bool = PlaybackTempo.keyLock
    /// Seaglass's own engine only: the songs moved by semitones (-6…+6), the reverb and the echo (0…1), and
    /// the loop on the beat.
    @Published private(set) var songKey: Int = PlaybackTempo.key
    @Published private(set) var reverb: Float = PlaybackTempo.reverb
    @Published private(set) var echo: Float = PlaybackTempo.echo
    @Published private(set) var loopState: LoopState = .off
    private var loopTask: Task<Void, Never>?
    /// The song whose beat was looked for, for the echo.
    private var beatSoughtFor: String?
    /// The playing song's own tempo in BPM, once measured (AutoMix's analysis), for the tempo fader.
    @Published private(set) var songBPM: (trackID: String, bpm: Double)?
    /// The song whose tempo is being measured, for the tempo panel's spinner.
    @Published private(set) var measuringBPM: String?

    /// The loop on the beat, as the tempo panel shows it (bars).
    enum LoopState: Equatable {
        case off
        /// The song's beat is being looked for.
        case searching(Int)
        case playing(Int)
        /// No clear beat, or too little of the song left.
        case unavailable
    }
    private var bpmTask: Task<Void, Never>?

    let progress = PlaybackProgress()
    let nowPlaying = NowPlayingState()

    /// Where the last song stopped, for the Home's "Riprendi" card.
    struct ResumePoint: Codable {
        let track: Track
        let time: TimeInterval
    }

    /// Saved every few seconds of playback and on pause; not published, so saving re-renders nothing.
    private(set) var resumePoint: ResumePoint?
    private static let resumeKey = "player.resumePoint"
    /// Where to jump once the song being loaded is ready (see `continueListening`).
    private var pendingStartTime: TimeInterval?
    /// Where an item that starts in the middle of its song begins, until it is heard there: should it fail
    /// before that, the song tries again from there, and its place shown doesn't go through 0.
    private var takenOver: (item: AVPlayerItem, at: TimeInterval)?

    /// The queue as saved for the next launch.
    private struct SavedQueue: Codable {
        let tracks: [Track]
        let index: Int
        let source: String
        let shuffled: Bool
        let unshuffled: [Track]
        /// The playlist the queue was started from, so its Mix plays after a relaunch too.
        var playlist: UUID?
        /// Songs added to the queue still waiting after the one playing (see `queuedAhead`).
        var queued: Int?
    }

    private static var queueFile: URL { Storage.support.appending(path: "queue.json") }
    private var saveQueueTask: Task<Void, Never>?

    var current: Track? { queue.indices.contains(index) ? queue[index] : nil }

    /// The place in the queue of the song that follows by itself. With the queue repeated the first follows
    /// the last: on Seaglass's engine in the same sound, as any other (AVPlayer starts it anew, see `advance`).
    private var nextIndex: Int? {
        if index + 1 < queue.count { return index + 1 }
        return onEngine && repeatMode == .all && !queue.isEmpty ? 0 : nil
    }
    private var nextTrack: Track? { nextIndex.map { queue[$0] } }

    var upcoming: [QueueEntry] {
        queue.indices.filter { $0 > index }.map { QueueEntry(index: $0, track: queue[$0]) }
    }

    /// The player of the current song. During a crossfade a fresh one takes over
    /// while `outgoingPlayer` fades the previous song out.
    private var player = AVPlayer()
    private var outgoingPlayer: AVPlayer?
    private var observedPlayer: AVPlayer?
    private var timeObserver: Any?
    /// iOS 27+ with the iOS 27 SDK: the NowPlaying framework session (`SystemNowPlaying`), used instead of
    /// MPNowPlayingInfoCenter / MPRemoteCommandCenter. Stored type-erased because the type only exists on iOS 27.
    /// (MPNowPlayingSession is not used: removing the player it was created with at the end of a
    /// crossfade crashed the app, and it didn't change which app owned the system player anyway.)
    private var systemNowPlayingBox: AnyObject?
    /// The current song's cover as the iOS 27 player knows it: its name, given with the song, and its picture once here.
    private var systemCover = SystemCover()
    private var coverPicture: Task<UIImage?, Never>?
    /// The song `systemCover` is of.
    private var coverTrackID: String?
    private var playerCancellables = Set<AnyCancellable>()
    private var cancellables = Set<AnyCancellable>()
    private var itemStatus: AnyCancellable?

    private let scrobbler = Scrobbler()
    private let requests = PlaybackRequests()
    private var loadTask: Task<Void, Never>?
    private var retryTask: Task<Void, Never>?
    /// Watches a song waiting for its stream to buffer (see `watchStall`).
    private var stallTask: Task<Void, Never>?
    /// The song whose stream was already reloaded once for a long stall.
    private var stallReloaded: String?
    /// The playing song, once YouTube has refused the rest of it: when its music runs out nothing is waited for.
    /// `reloaded`: by the links looked up again after a stall too, so the song can't be had.
    private var cutSong: (trackID: String, reloaded: Bool)?
    private var cutSongs = CutSongs()
    private var advanceTask: Task<Void, Never>?
    private var lyricsTask: Task<Void, Never>?
    /// The next songs' lyrics, fetched ahead of time, by track id.
    private var prefetchedLyrics: [String: LyricsState] = [:]
    private var artworkTask: Task<Void, Never>?
    private var sleepTask: Task<Void, Never>?
    private var fadeOutTask: Task<Void, Never>?
    private var fadeInTask: Task<Void, Never>?
    /// Prepares the local copy of the streaming song (see `offerLocal`).
    private var upgradeTask: Task<Void, Never>?
    /// At most one upcoming AAC copy; never a speculative Opus conversion.
    private var prefetchTask: Task<Void, Never>?
    private var lyricsPrefetchTask: Task<Void, Never>?
    /// A seek made while streaming, applied when the local copy takes over.
    private var requestedSeek: StreamingSeekPosition?
    /// A local file of the playing song (its copy, or decoded Opus), ready for the next seek.
    /// Swapping files while the song plays is heard as a gap, so the song keeps its stream.
    private var localFile: (trackID: String, url: URL, label: String)?
    /// "Audio spaziale Seaglass": the current song being remixed on five channels (its share done), or
    /// why it couldn't be (see `startSeaglassSpatial`).
    @Published private(set) var spatialStatus: SpatialStatus = .idle
    private var spatialTask: Task<Void, Never>?
    private var spatialNextTask: Task<Void, Never>?
    /// The song `spatialTask` and `spatialStatus` are about.
    private var spatialTrackID: String?
    /// The outputs (`routeID`) the system wouldn't play the engine's songs around the listener on.
    private var surroundRefusedOn: String?
    /// Separates the current song for karaoke.
    private var karaokeTask: Task<Void, Never>?
    /// The song whose karaoke stems are playing right now.
    private var karaokeTrackID: String?
    /// Seconds of fade-in for the song being loaded as part of a crossfade.
    private var pendingFadeIn: TimeInterval?
    /// Brings the next song's audio to the device before a crossfade (see `prepareCrossfade`), and which song.
    private var crossfadeCopyTask: Task<Void, Never>?
    private var crossfadeCopyAsked: String?
    /// Catalogue length of the song fading out, to know how much of it is left.
    private var outgoingLength: TimeInterval = 0
    private var nowPlayingArtwork: MPMediaItemArtwork?
    /// The upcoming songs in their original order, to restore when shuffle is turned off.
    private var unshuffledUpcoming: [Track] = []
    private var playWhenReady = true
    /// A microphone session temporarily owns the shared audio session. Its stop callback must
    /// stop recording and restore the playback category synchronously before playback can resume.
    private struct RecognitionAudioReservation {
        let id: UUID
        let stop: @MainActor () -> Void
        let wasPlaying: Bool
        let queueGeneration: UUID
        let loadGeneration: UUID
        let trackID: String?
        let index: Int
        var mayResume = true
    }
    private var recognitionAudio: RecognitionAudioReservation?
    private var failuresInARow = 0
    private var retriedCurrentItem = false
    /// Set once the current song has ended (or started fading out), so it is never finished twice.
    private var finishedCurrent = false
    /// The song whose preparation (local copy, next song, karaoke) waits for its first note, so
    /// nothing competes with the start of its stream for the connection.
    private var deferredPreparation: (generation: UUID, track: Track)?
    private let startupMetrics = PlaybackStartupMetrics.shared
    private var lastTick: TimeInterval = 0
    /**
     What the lock screen was told: the song's position, when (system uptime), whether it plays, and
     the speed it moves on from there by itself. iOS 27's NowPlaying moves it at normal speed (it
     isn't told the tempo): `tick` sends the position again whenever what it shows strays.
     */
    private var reportedPosition: (elapsed: TimeInterval, at: TimeInterval, playing: Bool, rate: Double)?
    /// When the music paused because the headphones went away (see `handleRouteChange`).
    private var pausedForHeadphones: Date?
    /// Where the sound went at the last route change (for when iOS doesn't say where it was).
    private var lastOutputs: [(kind: AVAudioSession.Port, name: String)] = []
    /// The route's spatial audio when the players were last told (see `refreshSpatialization`).
    private var spatialSignature = PlayerController.currentSpatialSignature
    private var spatialRefresh: Task<Void, Never>?
    /// Telling the players again changes the route's rendering for a moment, and the system announces
    /// that too: what it announces until then is the app's own doing, not the listener's.
    private var spatialQuietUntil = Date.distantPast
    /// AutoMix (see `prepareAutoMix`): the transition into the next song, planned while this one plays.
    private var autoMix: PlannedTransition?
    /// A live AutoMix transition planned by `SeguePolicy` (the next song played on a second player in
    /// step, its lanes in each player's audio processing), and its session once armed. The rendered
    /// mix (`autoMix`) is the fallback when it can't run.
    private var seguePlanned: SeguePlanned?
    private var segueSession: SegueSession?
    /// The pair the policy left as plain playback (no crossfade either), and a pair whose live mix
    /// couldn't be prepared (planned the rendered way instead).
    private var segueNormalPair: String?
    private var segueRefusedPair: String?
    private var autoMixTask: Task<Void, Never>?
    /// The pair of songs being planned for, "current>next".
    private var autoMixPair: String?
    /// The next song's player, loaded and waiting for its moment (see `armTransition`).
    private var armed: ArmedTransition?
    private var armTask: Task<Void, Never>?
    /// The item playing an AutoMix mix: its first `length` seconds are the rendered mix, then the
    /// song carries on from its own time `join` (from `file`). Item time minus `itemOffset` is the
    /// song's time.
    private var mixItem: (item: AVPlayerItem, length: Double, join: Double, file: URL, label: String, window: TransitionMark?)?
    private var itemOffset: TimeInterval = 0
    /// What the current item plays with: its "Volume uniforme" gain and, when AutoMix may hand over
    /// from it, the fader in its audio processing (see `audioMix(for:track:)` and `startOnTime`).
    private var itemEffects: (item: AVPlayerItem, gain: Float, fader: HandoverFader?, segue: SegueStage?)?
    /// The Opus stream the current item plays from while it downloads (see `OpusStream`), and the
    /// one of a song fading out (the stream serves its item until the end).
    private var opusPlayback: (item: AVPlayerItem, stream: OpusStream)?
    private var outgoingOpus: OpusStream?
    /// Between the start of a mix and the end of the song it takes over from.
    private var mixHandover = false
    /// "Motore Seaglass" (beta): the app's own engine, made the first time it plays, and the song on it.
    /// `player` has no item meanwhile; everything around the song (queue, lyrics, scrobble) is the same.
    private var engine: SeaglassEngine?
    private var engineSong: EngineTrack?
    /// What was put in place to follow it, and the next song's own file made ready for that.
    private var engineNext: EngineArrival?
    private var engineNextFile: (trackID: String, playable: EnginePlayable, gain: Float)?
    private var engineNextTask: Task<Void, Never>?
    private var engineNextAsked: String?
    /// With the karaoke on, the next song's two parts, separated while this one plays.
    private var engineNextParts: EngineParts?
    private var engineNextPartsTask: Task<Void, Never>?
    private var engineNextPartsAsked: String?
    /// Times in a row the engine couldn't go on: after three, AVPlayer plays until the app is opened again.
    private var engineFailures = 0
    /// The song starts over on the other engine, at the same point: not another listen.
    private var rejoining = false
    /// The route is between two outputs (see `handleRouteChange`).
    private var routeSettling = false
    /// The playlist the queue was started from, whose Mix then plays (see `playlistMix`).
    private var playlistContext: UUID?
    /// "Ascolta insieme" owns repeat, manual tempo and the transport while this player is in the room.
    private var isInRoom = false
    /// The room follows this player's timeline. Followers leave transitions to the host.
    private var usesHostTransitions = false
    /// Another number whenever the queue holds other songs, in a room.
    private var roomRevision = 0
    private var repeatOutsideRoom = RepeatMode.off

    private init() {
        autoRadio = UserDefaults.standard.object(forKey: "player.autoRadio") as? Bool ?? true
        episodeSpeed = UserDefaults.standard.object(forKey: Preferences.episodeSpeed) as? Float ?? 1
        resumePoint = UserDefaults.standard.data(forKey: Self.resumeKey)
            .flatMap { try? JSONDecoder().decode(ResumePoint.self, from: $0) }
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default)
        try? session.setSupportsMultichannelContent(true)
        lastOutputs = Self.outputs(session.currentRoute)
        // Loudness dinamica and the crossfeed follow the volume and the route from now on.
        SoundSettings.shared.start()
        var usesNowPlayingFramework = false
        #if canImport(NowPlaying) && !targetEnvironment(macCatalyst)
        if #available(iOS 27, *) {
            let system = SystemNowPlaying()
            system.model.handlers = SeaglassMediaSessionModel.Handlers(
                play: { self.resume() },
                pause: { self.pause() },
                togglePlayPause: { self.togglePlayPause() },
                next: { self.next() },
                previous: { self.previous() },
                seek: { self.seek(to: $0) },
                skip: { self.skip(by: $0) },
                again: { self.setRepeat($0) },
                shuffle: { self.setShuffle($0) })
            systemNowPlayingBox = system
            usesNowPlayingFramework = true
        }
        #endif
        if !usesNowPlayingFramework {
            configureRemoteCommands(MPRemoteCommandCenter.shared())
            UserDefaults.standard.removeObject(forKey: Preferences.nowPlayingAccepted)
        }
        UserDefaults.standard.set(usesNowPlayingFramework ? "NowPlaying (iOS 27)" : "MPNowPlayingInfoCenter",
                                  forKey: Preferences.nowPlayingBackend)
        attach(player)
        observeNotifications()
        restoreQueue()
        syncNowPlaying()
    }

    private func syncNowPlaying() {
        nowPlaying.update(currentID: current?.id, isPlaying: isPlaying,
                          isIdle: current == nil || isRestoredSession, playlistID: playlistContext,
                          source: source, isShuffled: shuffleEnabled)
    }

    // MARK: Queue

    /// Replaces the queue. With shuffle on, the chosen song plays first and the rest follow in random order.
    func play(_ tracks: [Track], startAt start: Int = 0, source: String, startRadio: Bool = false,
              shuffled: Bool? = nil, playlist: UUID? = nil) {
        guard tracks.indices.contains(start), !AccountService.shared.needsSignIn else { return }
        if roomTakes(tracks, startAt: start, source: source, shuffled: shuffled) { return }
        stopMusicRecognitionForPlayback()
        playlistContext = playlist
        requests.replaceQueue()
        advanceTask?.cancel()
        if let shuffled { shuffleEnabled = shuffled }
        var list = tracks
        var first = start
        if shuffleEnabled {
            let chosen = list.remove(at: start)
            unshuffledUpcoming = list
            list = [chosen] + list.shuffled()
            first = 0
        } else {
            unshuffledUpcoming = []
        }
        playedInQueue = []
        queue = list
        index = first
        queuedAhead = 0
        self.source = source
        failuresInARow = 0
        loadCurrent()
        // Modalità serata puts a new queue's coming songs in a DJ's order (when it is set to).
        PartySession.shared.queueStarted()
        if startRadio {
            let generation = requests.queueGeneration
            if tracks[start].videoId == nil {
                // A song known only by its title and artist (recognized, from Last.fm) has no
                // radio to ask for until it's found on YouTube Music: it starts then (`loadCurrent`).
                radioAwaitingSong = generation
            } else {
                Task {
                    guard self.requests.isCurrentQueue(generation) else { return }
                    await self.extendQueue()
                }
            }
        }
    }

    /// The queue whose radio waits for its first song to be found on YouTube Music.
    private var radioAwaitingSong: UUID?

    /// Plays a song followed by YouTube Music's radio of similar songs.
    func playRadio(from track: Track) {
        // The user's own song has no radio: it plays on its own.
        if track.isLocal {
            play([track], source: String(localized: "File locali"))
            return
        }
        play([track], source: "Radio · \(track.title)", startRadio: true)
    }

    /// Plays the last song again from where it stopped (from the start when it had almost ended):
    /// within the restored queue when there is one, otherwise followed by its radio.
    func continueListening(_ point: ResumePoint) {
        if isRestoredSession, current?.id == point.track.id {
            resume()
            return
        }
        if point.track.isPodcastEpisode {
            play([point.track], source: point.track.album ?? point.track.artist)
        } else {
            playRadio(from: point.track)
        }
        // (In someone else's room the song was asked for, and starts from its beginning.)
        if !ListenTogether.shared.follows { pendingStartTime = Self.startTime(of: point) }
    }

    /// Plays podcast episodes, each from where it was left (see `loadCurrent`), without a radio after.
    func playEpisodes(_ tracks: [Track], startAt start: Int = 0, source: String) {
        play(tracks, startAt: start, source: source)
    }

    /// Back or forward within the episode (or song).
    func skip(by seconds: TimeInterval) {
        guard current != nil else { return }
        let end = progress.duration > 1 ? progress.duration - 1 : .greatestFiniteMagnitude
        seek(to: max(0, min(end, progress.currentTime + seconds)))
    }

    func setEpisodeSpeed(_ speed: Float) {
        if ListenTogether.shared.forbids(always: true) { return }
        episodeSpeed = speed
        UserDefaults.standard.set(speed, forKey: Preferences.episodeSpeed)
        applyRate()
    }

    /// Songs up to 15 % faster or slower (see `PlaybackTempo`), until set back to 0.
    func setSongTempo(_ tempo: Double) {
        let value = PlaybackTempo.snapped(tempo)
        guard value != songTempo, !ListenTogether.shared.forbids(always: true) else { return }
        let wasMixing = songTempo == 0
        songTempo = value
        UserDefaults.standard.set(value, forKey: Preferences.songTempo)
        // A live mix still finishing (just after its window) gives way to the tempo set, and so does
        // the speed a live mix brought the song in at.
        if let session = segueSession, session.phase == .restoring {
            session.settle()
            segueSession = nil
        }
        liveSpeed = nil
        applyRate()
        // AutoMix and the crossfade pause while the tempo is changed, and come back at 0. Seaglass's engine
        // changes the tempo of the songs already mixed: there they go on.
        if wasMixing != (value == 0), !onEngine {
            if value == 0 { prepareAutoMix() } else { resetAutoMix() }
        }
        // A local copy waiting for a seek takes over now: a stream may not keep up at another speed.
        if value != 0, let local = localFile, let track = current, local.trackID == track.id {
            localFile = nil
            switchItem(to: AVPlayerItem(url: local.url), label: local.label, track: track)
        }
    }

    /// How far the tempo fader goes either way (one of `PlaybackTempo.ranges`); the tempo set stays within it.
    func setTempoLimit(_ limit: Double) {
        guard PlaybackTempo.ranges.contains(limit) else { return }
        tempoLimit = limit
        UserDefaults.standard.set(limit, forKey: Preferences.tempoRange)
        UserDefaults.standard.removeObject(forKey: Preferences.tempoRangeBefore)
        if abs(songTempo) > limit { setSongTempo(songTempo) }
    }

    /// The voice at its own pitch whatever the tempo (on), or higher when faster, as on a turntable (off).
    func setKeyLock(_ on: Bool) {
        keyLock = on
        UserDefaults.standard.set(on, forKey: Preferences.keyLock)
        // Chosen by hand: what it was before a preset doesn't come back.
        UserDefaults.standard.removeObject(forKey: Preferences.keyLockBefore)
        applyRate()
    }

    /// The songs up or down by semitones, at their own speed (Seaglass's engine).
    func setSongKey(_ semitones: Int) {
        let value = max(-PlaybackTempo.keyLimit, min(PlaybackTempo.keyLimit, semitones))
        guard value != songKey else { return }
        songKey = value
        UserDefaults.standard.set(value, forKey: Preferences.songKey)
        applyRate()
    }

    /// The reverb and the echo over the songs (Seaglass's engine), 0…1; nil: as it is.
    func setEffects(reverb: Float? = nil, echo: Float? = nil) {
        if let reverb {
            self.reverb = max(0, min(1, reverb))
            UserDefaults.standard.set(self.reverb, forKey: Preferences.reverb)
        }
        if let echo {
            self.echo = max(0, min(1, echo))
            UserDefaults.standard.set(self.echo, forKey: Preferences.echo)
        }
        applyEffects()
    }

    /// «Slowed + reverb», «Nightcore», or the songs as they are again (nil), with the key lock as it was.
    func setPreset(_ preset: TempoPreset?) {
        let defaults = UserDefaults.standard
        if preset != nil {
            if defaults.object(forKey: Preferences.keyLockBefore) == nil { defaults.set(keyLock, forKey: Preferences.keyLockBefore) }
            keyLock = false
        } else {
            keyLock = defaults.object(forKey: Preferences.keyLockBefore) as? Bool ?? keyLock
            defaults.removeObject(forKey: Preferences.keyLockBefore)
        }
        defaults.set(keyLock, forKey: Preferences.keyLock)
        songKey = 0
        defaults.set(0, forKey: Preferences.songKey)
        setEffects(reverb: preset?.reverb ?? 0, echo: 0)
        let tempo = preset?.tempo ?? 0
        if preset == nil, let before = defaults.object(forKey: Preferences.tempoRangeBefore) as? Double {
            setTempoLimit(before)
        } else if tempoLimit < abs(tempo), let wider = PlaybackTempo.ranges.first(where: { $0 >= abs(tempo) }) {
            let before = defaults.object(forKey: Preferences.tempoRangeBefore) as? Double ?? tempoLimit
            setTempoLimit(wider)
            defaults.set(before, forKey: Preferences.tempoRangeBefore)
        }
        // One change of the sound for all of it.
        if songTempo == tempo { applyRate() } else { setSongTempo(tempo) }
    }

    /// The key, an effect or a loop changes what is heard, on Seaglass's engine.
    var changesSound: Bool {
        guard onEngine else { return false }
        if case .playing = loopState { return true }
        return songKey != 0 || reverb > 0 || echo > 0
    }

    /// The songs as they are: without Premium, all that the tempo panel changes goes.
    func resetTempo() {
        if loopState != .off { setLoop(nil) }
        if songTempo != 0 || songKey != 0 || reverb > 0 || echo > 0 { setPreset(nil) }
    }

    /// The preset that plays: exactly its values.
    var preset: TempoPreset? {
        guard !keyLock, songKey == 0, echo == 0 else { return nil }
        return TempoPreset.allCases.first { abs($0.tempo - songTempo) < 0.0005 && abs($0.reverb - reverb) < 0.005 }
    }

    /// The playing song's tempo, measured by AutoMix's analysis (made once per song), for the fader.
    func measureSongBPM() {
        // Not a long song Seaglass's engine streams: it would be downloaded whole for a number.
        guard let track = current, !track.isPodcastEpisode, let videoId = track.videoId, engineSong?.playable.long == nil,
              songBPM?.trackID != track.id, measuringBPM != track.id else { return }
        bpmTask?.cancel()
        measuringBPM = track.id
        bpmTask = Task {
            let started = Date()
            // The very file playing (the stream's own once it's all in), not a second download of the
            // song, analysed ahead of other work: someone is waiting for the number.
            let file = await self.outgoingFile(for: track, videoId: videoId, source: self.playingSource)
            let found = Date()
            var analysis: TrackAnalysis?
            if let file, !Task.isCancelled {
                // In the background: never ahead of the decoding of the song that plays.
                analysis = await AutoMixLibrary.shared.analysis(of: file, priority: .utility, beats: false)
            }
            if LaunchScene.isActive {
                let times = String(format: "file in %.1f s, analysis in %.1f s", found.timeIntervalSince(started),
                                   Date().timeIntervalSince(found))
                print("tempo-bpm: \(file?.lastPathComponent ?? "no file") (\(times)), tempo \(analysis?.tempo ?? 0), grid fit \(analysis?.gridFit ?? 0)")
            }
            if self.measuringBPM == track.id { self.measuringBPM = nil }
            guard let bpm = analysis?.shownTempo, self.current?.id == track.id else { return }
            self.songBPM = (track.id, bpm)
        }
    }

    /// The current item's speed: podcasts at theirs, songs at the tempo set.
    private var playbackRate: Float {
        if isInRoom {
            // The host can keep a live mix's matched tempo. Manual tempo stays disabled for the room.
            if usesHostTransitions, let live = liveSpeed, live.item === player.currentItem { return live.rate }
            return 1
        }
        if current?.isPodcastEpisode == true { return episodeSpeed }
        // A song a live mix brought in keeps its speed until the return on a fresh player or a pause/seek.
        if let live = liveSpeed, live.item === player.currentItem { return live.rate }
        return PlaybackTempo.rate
    }

    /// The song a live mix brought in, on the item it plays from, and the matched speed it holds
    /// until `adoptOwnSpeed` (or a pause/seek) clears it. A playing player's rate isn't changed in
    /// place (heard as a jump; see `SegueSession`); the return uses a fresh player instead.
    private var liveSpeed: (item: AVPlayerItem, rate: Float)?

    /// The speed the playing song plays at, for the next live mix (1 unless a live mix brought it in).
    private var playingSpeed: Double {
        guard let live = liveSpeed, live.item === player.currentItem, abs(live.rate - 1) > 0.0005 else { return 1 }
        return Double(live.rate)
    }

    /// Notes the speed a live mix's song plays on at, while it is still in force (a pause or a seek
    /// brings it back to its own, and so does its return on a fresh player).
    private func keepLiveSpeed(of session: SegueSession) {
        guard let item = session.item, player.currentItem === item, liveSpeed?.item === item else { return }
        liveSpeed = (item, session.rate)
    }

    /// A pause or a seek hides a change of speed (the player renders its sound again either way):
    /// a song a live mix brought in goes back to its own there.
    private func dropLiveSpeed() {
        if let session = segueSession, session.next.id == current?.id, session.player === player {
            session.dropSpeed()
        }
        if let live = liveSpeed, live.item === player.currentItem {
            liveSpeed = nil
            applyRate()
        }
    }

    /// The song a live mix brought in, started again at its own speed on a fresh player (see
    /// `SegueSession.returnToOwnSpeed`): played from it from now on, its stage the one the next
    /// transition is planned on. False when the song or its player changed meanwhile.
    private func adoptOwnSpeed(_ own: SegueSession.OwnSpeed, from session: SegueSession) -> Bool {
        // Paused as the two crossed over: it stays on its player, paused.
        guard playWhenReady, segueSession === session, current?.id == session.next.id, player === session.player,
              let track = current else { return false }
        player = own.player
        attach(own.player)
        itemEffects = (own.item, session.incomingGain, own.fader, own.stage)
        liveSpeed = nil
        itemStatus = own.item.publisher(for: \.status)
            .receive(on: DispatchQueue.main)
            .sink { [weak item = own.item] status in
                guard let item else { return }
                self.itemStatusChanged(status, item: item, track: track)
            }
        updateNowPlayingInfo()
        return true
    }

    /// How the current item's tempo is changed: songs as the key lock says, podcasts always keeping
    /// the voice's pitch.
    private var pitchAlgorithm: AVAudioTimePitchAlgorithm {
        current?.isPodcastEpisode == true ? .spectral : PlaybackTempo.pitchAlgorithm
    }

    /// The player plays at `playbackRate` from its next `play()` on, and right away if it is playing.
    private func applyRate() {
        if onEngine {
            engine?.setTone(engineTone)
            // In another key the songs are in stereo.
            showEngineLabel()
            updateNowPlayingInfo()
            return
        }
        // A song coming in through a live mix plays at the speed its session sets (the plan's, then
        // its own): nothing here may jump it to another.
        if let session = segueSession, session.player === player, session.phase == .mixing || session.phase == .restoring {
            if session.next.id == current?.id {
                player.defaultRate = session.rate
                updateNowPlayingInfo()
                return
            }
            // Another song plays on its player now (a skip): the session leaves the speed alone.
            session.stop()
            segueSession = nil
        }
        let rate = playbackRate
        if let item = player.currentItem, item.audioTimePitchAlgorithm != pitchAlgorithm {
            item.audioTimePitchAlgorithm = pitchAlgorithm
        }
        player.defaultRate = rate
        if player.timeControlStatus != .paused, player.rate != rate { player.rate = rate }
        requestedSeek?.setRate(Double(rate), now: ProcessInfo.processInfo.systemUptime)
        updateNowPlayingInfo()
    }

    /// Where a saved song should start again: nil (the start) near either end.
    private static func startTime(of point: ResumePoint) -> TimeInterval? {
        let length = point.track.duration ?? 0
        return point.time > 5 && (length == 0 || point.time < length - 15) ? point.time : nil
    }

    /// Brings back the last session's queue, paused on its song, without loading anything:
    /// pressing play carries on from the saved position.
    private func restoreQueue() {
        guard let data = try? Data(contentsOf: Self.queueFile),
              let saved = try? JSONDecoder().decode(SavedQueue.self, from: data),
              saved.tracks.indices.contains(saved.index) else { return }
        queue = saved.tracks
        index = saved.index
        queuedAhead = min(max(0, saved.queued ?? 0), saved.tracks.count - saved.index - 1)
        source = saved.source
        shuffleEnabled = saved.shuffled
        unshuffledUpcoming = saved.unshuffled
        playlistContext = saved.playlist
        playWhenReady = false
        isRestoredSession = true
        let track = saved.tracks[saved.index]
        progress.duration = track.duration ?? 0
        if let point = resumePoint, point.track.id == track.id {
            progress.currentTime = point.time
            lastTick = point.time
        }
        loadArtwork(for: track)
    }

    /// Shows a queue paused on its first song without loading anything, as after a relaunch: for
    /// the screenshots (see `LaunchScene`), as YouTube doesn't hand audio to CI's machines. With
    /// `shuffledPlaylist`, as that playlist left in pause, in shuffle.
    func cue(_ tracks: [Track], source: String, shuffledPlaylist: UUID? = nil) {
        guard let first = tracks.first else { return }
        stopMusicRecognitionForPlayback()
        requests.replaceQueue()
        advanceTask?.cancel()
        playedInQueue = []
        queue = tracks
        index = 0
        queuedAhead = 0
        self.source = source
        unshuffledUpcoming = []
        playlistContext = shuffledPlaylist
        if shuffledPlaylist != nil { shuffleEnabled = true }
        playWhenReady = false
        isRestoredSession = shuffledPlaylist == nil
        progress.duration = first.duration ?? 0
        loadArtwork(for: first)
    }

    private func scheduleQueueSave() {
        saveQueueTask?.cancel()
        saveQueueTask = Task {
            try? await Task.sleep(for: .seconds(1))
            guard !Task.isCancelled else { return }
            self.saveQueue()
        }
    }

    /// Up to 50 songs back and 200 ahead, so long radio sessions stay small.
    private func saveQueue() {
        guard queue.indices.contains(index) else {
            try? FileManager.default.removeItem(at: Self.queueFile)
            return
        }
        let range = max(0, index - 50)..<min(queue.count, index + 201)
        let saved = SavedQueue(tracks: Array(queue[range]), index: index - range.lowerBound, source: source,
                               shuffled: shuffleEnabled, unshuffled: Array(unshuffledUpcoming.prefix(200)),
                               playlist: playlistContext, queued: queuedAhead)
        guard let data = try? JSONEncoder().encode(saved) else { return }
        try? data.write(to: Self.queueFile, options: .atomic)
    }

    /// Plays a song now without losing the queue: it goes right after the song playing and plays,
    /// and the rest follows it as before (the songs added to the queue, then the album, playlist or
    /// radio). With nothing in the queue it starts the song's radio. The classic style's search plays
    /// its songs so, as the common streaming apps keep what was queued when a song is picked there.
    func playNow(_ track: Track) {
        guard !AccountService.shared.needsSignIn else { return }
        guard current != nil else { return playRadio(from: track) }
        if ListenTogether.shared.takes(.playNext([track])) {
            _ = ListenTogether.shared.takes(.next)
            return
        }
        insertNext([track])
        jumpHere(to: index + 1)
    }

    /// Right after the song playing, before the songs added earlier.
    func playNext(_ track: Track) {
        guard current != nil else { return play([track], source: String(localized: "Coda")) }
        if !ListenTogether.shared.takes(.playNext([track])) { insertNext([track]) }
    }

    private func insertNext(_ tracks: [Track]) {
        queue.insert(contentsOf: tracks, at: index + 1)
        queuedAhead += tracks.count
        offerUpcoming()
    }

    /// After the song playing and the songs added before it, ahead of the rest of the queue.
    func addToQueue(_ track: Track) {
        guard current != nil else { return play([track], source: String(localized: "Coda")) }
        if !ListenTogether.shared.takes(.add([track])) { insertLater([track]) }
    }

    private func insertLater(_ tracks: [Track]) {
        queue.insert(contentsOf: tracks, at: min(queue.count, index + 1 + queuedAhead))
        queuedAhead += tracks.count
        offerUpcoming()
    }

    func jump(to position: Int) {
        guard queue.indices.contains(position) else { return }
        if !ListenTogether.shared.takes(.jump(index: position, videoID: queue[position].videoId ?? "")) { jumpHere(to: position) }
    }

    private func jumpHere(to position: Int) {
        guard queue.indices.contains(position) else { return }
        index = position
        loadCurrent()
    }

    func setShuffle(_ isOn: Bool) {
        if isOn != shuffleEnabled { toggleShuffle() }
    }

    func toggleShuffle() {
        if ListenTogether.shared.forbids() { return }
        guard !queue.isEmpty else {
            shuffleEnabled.toggle()
            return
        }
        // The songs added to the queue stay first, in their order; the rest is shuffled or put back.
        queuedAhead = min(queuedAhead, queue.count - index - 1)
        let start = min(queue.count, index + 1 + queuedAhead)
        let upcomingTracks = Array(queue[start...])
        if shuffleEnabled {
            // Back to the original order; songs added while shuffled keep their place at the end.
            let restored = PlaybackQueueOrder.restoring(original: unshuffledUpcoming,
                                                        upcoming: upcomingTracks, id: { $0.id })
            queue.replaceSubrange(start..., with: restored)
            unshuffledUpcoming = []
        } else {
            // Every song of the queue not played yet, those before the one playing too (a song
            // chosen near the end of a playlist doesn't leave only the few after it).
            let earlier = queue[..<index]
            let waiting = earlier.filter { !playedInQueue.contains($0.id) }
            let others = waiting + upcomingTracks
            let played = earlier.filter { playedInQueue.contains($0.id) }
            let playingAndQueued = Array(queue[index..<start])
            let queued = queuedAhead
            unshuffledUpcoming = others
            queue = played + playingAndQueued + others.shuffled()
            index = played.count
            queuedAhead = queued
        }
        shuffleEnabled.toggle()
        offerUpcoming()
    }

    func removeUpcoming(atOffsets offsets: IndexSet) {
        if ListenTogether.shared.inRoom {
            for place in offsets.map({ $0 + index + 1 }).reversed() where queue.indices.contains(place) {
                _ = ListenTogether.shared.takes(.remove(index: place, videoID: queue[place].videoId ?? ""))
            }
            return
        }
        removeHere(atOffsets: offsets)
    }

    private func removeHere(atOffsets offsets: IndexSet) {
        let removed = offsets.map { queue[$0 + index + 1] }
        queuedAhead -= offsets.filter { $0 < queuedAhead }.count
        queue.remove(atOffsets: IndexSet(offsets.map { $0 + index + 1 }))
        unshuffledUpcoming = PlaybackQueueOrder.removing(removed, from: unshuffledUpcoming, id: { $0.id })
        offerUpcoming()
    }

    func moveUpcoming(fromOffsets source: IndexSet, toOffset destination: Int) {
        if ListenTogether.shared.inRoom {
            // (`toOffset` counts the song itself, still in its place.)
            guard let from = source.first, queue.indices.contains(from + index + 1) else { return }
            let to = destination > from ? destination - 1 : destination
            _ = ListenTogether.shared.takes(.move(from: from + index + 1, to: to + index + 1, videoID: queue[from + index + 1].videoId ?? ""))
            return
        }
        moveHere(fromOffsets: source, toOffset: destination)
    }

    private func moveHere(fromOffsets source: IndexSet, toOffset destination: Int) {
        queue.move(fromOffsets: IndexSet(source.map { $0 + index + 1 }), toOffset: destination + index + 1)
        offerUpcoming()
    }

    // MARK: Modalità serata's order

    /// Where the songs Modalità serata may put in order start: after the next song (its transition may
    /// already be planned or rendered, and moving it would drop that) and after the songs added to the
    /// queue ("Riproduci dopo", "Aggiungi in coda"), which stay where the listener put them.
    private var partyStart: Int { index + 1 + max(1, queuedAhead) }

    /// The coming songs Modalità serata may put in order (at most `limit`), with the song before them;
    /// nil when there are fewer than two.
    func partyStretch(limit: Int) -> (start: Int, tracks: [Track], before: Track)? {
        guard current != nil else { return nil }
        let start = partyStart
        let end = min(queue.count, start + limit)
        guard end - start >= 2, queue.indices.contains(start - 1) else { return nil }
        return (start, Array(queue[start..<end]), queue[start - 1])
    }

    /// Puts the songs from `start` in `order` (their places in the stretch), unless the queue changed
    /// meanwhile (the songs there aren't `expected` any more, or the next song moved into them): then
    /// nothing moves. Returns whether it did.
    @discardableResult
    func reorderUpcoming(from start: Int, expected: [String], order: [Int]) -> Bool {
        let end = start + expected.count
        guard start >= partyStart, end <= queue.count, queue[start..<end].map(\.id) == expected,
              order.count == expected.count, Set(order) == Set(expected.indices) else { return false }
        let stretch = Array(queue[start..<end])
        queue.replaceSubrange(start..<end, with: order.map { stretch[$0] })
        offerUpcoming()
        return true
    }

    /// Tells `PreparedPlayback` which song comes next, so "next" can start it at once, and AutoMix,
    /// so the transition into it is planned.
    private func offerUpcoming() {
        resolveUpcoming()
        PreparedPlayback.shared.offerUpcoming(nextTrack)
        prepareAutoMix()
        // "Audio spaziale Seaglass" remixes the next songs before they come.
        prepareNextSeaglassSpatial()
    }

    /// How many songs ahead a song known only by its title and artist is looked up.
    private static let resolveAhead = 5
    /// Songs being looked up ahead, and those YouTube Music didn't have (by their queue id).
    private var upcomingLookups: Set<String> = []
    private var upcomingNotFound: Set<String> = []

    /// Songs known only by their title and artist (Last.fm's, recognized ones) are looked up on
    /// YouTube Music a few places ahead, one after the other, not only when they play: the queue
    /// shows their covers, and AutoMix can analyse the next one (without its audio it could only
    /// fade). The lookup is the one `loadCurrent` makes when such a song starts.
    private func resolveUpcoming() {
        let end = min(queue.count, index + 1 + Self.resolveAhead)
        guard index + 1 < end else { return }
        let pending = queue[(index + 1)..<end].filter {
            $0.videoId == nil && !upcomingLookups.contains($0.id) && !upcomingNotFound.contains($0.id)
        }
        guard !pending.isEmpty else { return }
        upcomingLookups.formUnion(pending.map(\.id))
        let generation = requests.queueGeneration
        Task {
            for track in pending {
                guard self.requests.isCurrentQueue(generation) else { break }
                var found = Library.shared.resolvedTrack(matching: track)
                if found?.videoId == nil {
                    do {
                        found = try await InnerTube.shared.resolve(track)
                    } catch {
                        // Not there: not asked again. Unreachable: asked again with the queue's next change.
                        if case InnerTubeError.notFound = error { self.upcomingNotFound.insert(track.id) }
                    }
                }
                self.upcomingLookups.remove(track.id)
                guard self.requests.isCurrentQueue(generation) else { break }
                guard let found, found.videoId != nil else { continue }
                self.noteResolved(track, as: Library.shared.reconcile(original: track, resolved: found))
            }
            for track in pending { self.upcomingLookups.remove(track.id) }
        }
    }

    /// A song looked up ahead takes its place in the queue (and in the order shuffling goes back to);
    /// next in line, it is offered again, now with its audio.
    private func noteResolved(_ original: Track, as resolved: Track) {
        guard index + 1 < queue.count,
              let position = queue[(index + 1)...].firstIndex(where: { $0.id == original.id }) else { return }
        queue[position] = resolved
        for i in unshuffledUpcoming.indices where unshuffledUpcoming[i].id == original.id {
            unshuffledUpcoming[i] = resolved
        }
        if position == index + 1 {
            PreparedPlayback.shared.offerUpcoming(resolved)
            prepareAutoMix()
        }
    }

    // MARK: Transport

    func togglePlayPause() {
        if isPlaying || (isLoading && playWhenReady) {
            pause()
        } else {
            resume()
        }
    }

    func pause() {
        if !ListenTogether.shared.takes(.pause) { stopHere() }
    }

    /// A pause only this person wants (the sleep timer, headphones pulled out, the volume at zero, a preview):
    /// in a room the others go on.
    func pauseHere() {
        if !ListenTogether.shared.pausesHere(true) { stopHere() }
    }

    /// After such a pause: in a room, back to where the others are.
    func resumeHere() {
        guard !AccountService.shared.needsSignIn else { return }
        if !ListenTogether.shared.pausesHere(false) { startHere() }
    }

    private func stopHere() {
        stopMusicRecognitionForPlayback()
        endCrossfade()
        playWhenReady = false
        stopPreparationWork()
        requestedSeek?.setPlaying(false, now: ProcessInfo.processInfo.systemUptime)
        player.pause()
        if onEngine { engine?.pause() }
        // With nothing on `player` there is no status of its to follow.
        if engine != nil, player.currentItem == nil { isPlaying = false }
        dropLiveSpeed()
        // A live mix not heard yet is armed again after the pause (its plan stays): its players run
        // on the system clock, not with the paused one.
        if let session = segueSession, [.preparing, .ready, .running].contains(session.phase) {
            session.abandon()
            segueSession = nil
        }
        // An AutoMix transition about to start is prepared again after the pause.
        disarm()
        rememberPosition(progress.currentTime)
        updateNowPlayingInfo()
    }

    /// Gives an explicitly requested recognition recording exclusive use of the audio session.
    /// The current song and position stay in place. In-flight startup and delayed automatic skips
    /// are invalidated so they cannot start music over the microphone or change the saved song.
    @discardableResult
    func reserveAudioForMusicRecognition(onStop: @escaping @MainActor () -> Void) -> UUID {
        stopMusicRecognitionForPlayback()
        let wasPlaying = playWhenReady && current != nil && !isRestoredSession
        pauseHere()
        pausedForHeadphones = nil
        resetAutoMix()
        loadTask?.cancel()
        retryTask?.cancel()
        advanceTask?.cancel()
        _ = requests.beginLoad()
        deferredPreparation = nil
        isLoading = false
        isPlaying = false
        PreparedPlayback.shared.suspendForStartup(keeping: nil)
        StemSeparator.releaseEngine()
        let id = UUID()
        recognitionAudio = RecognitionAudioReservation(id: id, stop: onStop, wasPlaying: wasPlaying,
            queueGeneration: requests.queueGeneration, loadGeneration: requests.loadGeneration,
            trackID: current?.id, index: index)
        return id
    }

    /// The recording service restores the audio session before releasing this reservation. By
    /// default music stays paused; optional resumption requires the exact saved playback intent.
    func releaseAudioForMusicRecognition(_ id: UUID, resume: Bool = false) {
        guard let reservation = recognitionAudio, reservation.id == id else { return }
        recognitionAudio = nil
        PreparedPlayback.shared.resumeAfterStartup()
        guard resume, reservation.wasPlaying, reservation.mayResume else { return }
        // (A room goes on meanwhile, whatever this player was at.)
        if ListenTogether.shared.pausesHere(false) { return }
        guard requests.isCurrentQueue(reservation.queueGeneration),
              requests.isCurrentLoad(reservation.loadGeneration),
              current?.id == reservation.trackID, index == reservation.index else { return }
        startHere()
    }

    private func stopMusicRecognitionForPlayback() {
        guard let reservation = recognitionAudio else { return }
        // Clear ownership before the callback, which calls release as part of its cleanup too.
        recognitionAudio = nil
        reservation.stop()
        PreparedPlayback.shared.resumeAfterStartup()
    }

    /// The updater is about to quit the whole Mac app, including its menu-bar session. Persist
    /// playback before releasing every player and invalidate in-flight results before they return.
    func prepareForAppTermination() {
        ListenTogether.shared.leave()
        stopMusicRecognitionForPlayback()
        stopHere()
        saveQueueTask?.cancel()
        saveQueue()
        requests.replaceQueue()
        loadTask?.cancel()
        retryTask?.cancel()
        advanceTask?.cancel()
        lyricsTask?.cancel()
        artworkTask?.cancel()
        bpmTask?.cancel()
        sleepTask?.cancel()
        fadeInTask?.cancel()
        resetAutoMix()
        PreparedPlayback.shared.suspendForStartup(keeping: nil)
        StemSeparator.releaseEngine()
        opusPlayback?.stream.cancel()
        opusPlayback = nil
        deferredPreparation = nil
        itemStatus = nil
        playerCancellables.removeAll()
        cancellables.removeAll()
        if let observedPlayer, let timeObserver { observedPlayer.removeTimeObserver(timeObserver) }
        timeObserver = nil
        observedPlayer = nil
        player.replaceCurrentItem(with: nil)
        leaveEngine()
        isLoading = false
        isPlaying = false
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    func resume() {
        guard !AccountService.shared.needsSignIn else { return }
        if !ListenTogether.shared.takes(.play) { startHere() }
    }

    private func startHere() {
        guard current != nil, !AccountService.shared.needsSignIn else { return }
        stopMusicRecognitionForPlayback()
        pausedForHeadphones = nil
        playWhenReady = true
        if onEngine || player.currentItem.map({ $0.status != .failed }) == true {
            activateSession()
            if onEngine { engine?.play() } else { player.play() }
            // Prepared right here, so the first note doesn't start it again.
            deferredPreparation = nil
            if let track = current {
                if karaokeMode != .off, !isPlayingStems { startKaraoke() }
                else { prepareCurrentAudio(for: track) }
                startSeaglassSpatial()
                prefetchNext()
                prepareAutoMix()
            }
        } else if !isLoading {
            loadCurrent(reason: .resume)
            // After a restored session: carry on where the song was left.
            if let point = resumePoint, point.track.id == current?.id {
                pendingStartTime = Self.startTime(of: point)
            }
        }
    }

    func next() {
        guard !AccountService.shared.needsSignIn else { return }
        if ListenTogether.shared.takes(.next) { return }
        stopMusicRecognitionForPlayback()
        // Counts as a skip for the recommendations if the song played less than 30 seconds.
        ListeningLog.shared.noteSkip()
        skipMixTask?.cancel()
        skipMixTask = nil
        if mixSkip() { return }
        advance(reason: .skip)
    }

    /// The playing song's analysis (its beat grid), once AutoMix has it.
    private var playingGrid: (trackID: String, analysis: TrackAnalysis)? {
        didSet {
            playingBars = playingGrid.flatMap { grid in EngineBars(grid.analysis).map { (grid.trackID, $0) } }
            followBeat()
        }
    }
    /// Its bars, for the loops and the echo of Seaglass's engine.
    private var playingBars: (trackID: String, bars: EngineBars)?
    /// A mix "Avanti" waits to start on the next downbeat.
    private var skipMixTask: Task<Void, Never>?

    /// "Avanti" with AutoMix on, as Settings › AutoMix › Avanti says: the next song mixed in over
    /// three seconds, or over a bar from the playing song's next downbeat (by its beat grid; three
    /// seconds without one), instead of a cut. False (a cut) when nothing plays as a plain song now
    /// (a mix already under way, a prepared mix's file, an episode, the queue's end).
    private func mixSkip() -> Bool {
        if onEngine { return engineMixSkip() }
        let behaviour = Preferences.skipMix
        let inMixFile = mixItem.map { $0.item === player.currentItem && player.currentTime().seconds < $0.length } ?? false
        guard behaviour != .cut, transitionSetting == .autoMix, canCrossfade, outgoingPlayer == nil, !inMixFile,
              player.timeControlStatus == .playing, let track = current else { return false }
        if let session = segueSession {
            guard [.preparing, .ready, .running].contains(session.phase) else { return false }
            session.abandon()
            segueSession = nil
        }
        let rate = Double(max(0.5, player.rate))
        let now = player.currentTime().seconds
        guard now.isFinite else { return false }
        if behaviour == .onBeat, let grid = playingGrid, grid.trackID == track.id, grid.analysis.beatLength > 0 {
            let analysis = grid.analysis
            let bar = 4 * analysis.beatLength
            let first = analysis.gridStart + Double(analysis.downbeat) * analysis.beatLength
            let downbeat = first + ((now + 0.15 - first) / bar).rounded(.up) * bar
            let wait = max(0, (downbeat - now) / rate)
            skipMixTask = Task { [weak self] in
                try? await Task.sleep(for: .seconds(wait))
                guard let self, !Task.isCancelled, self.current?.id == track.id else { return }
                self.skipMixTask = nil
                // Paused (or a mix begun) meanwhile: the skip still happens, as a cut.
                guard self.outgoingPlayer == nil, self.player.timeControlStatus == .playing else {
                    return self.advance(reason: .skip)
                }
                let at = self.player.currentTime().seconds
                self.beginCrossfade(remaining: bar / rate, length: at + bar)
            }
            return true
        }
        beginCrossfade(remaining: 3, length: now + 3 * rate)
        return true
    }

    func previous() {
        guard !AccountService.shared.needsSignIn else { return }
        if !ListenTogether.shared.takes(.previous) { goBack() }
    }

    private func goBack() {
        stopMusicRecognitionForPlayback()
        skipMixTask?.cancel()
        skipMixTask = nil
        if progress.currentTime > 3 || index == 0 {
            seekHere(to: 0)
        } else {
            index -= 1
            loadCurrent(reason: .skip)
        }
    }

    func seek(to seconds: TimeInterval) {
        if !ListenTogether.shared.takes(.seek(seconds)) { seekHere(to: seconds) }
    }

    private func seekHere(to seconds: TimeInterval) {
        recognitionAudio?.mayResume = false
        takenOver = nil
        if outgoingPlayer != nil { endCrossfade() }
        // A live mix not heard yet starts over from the song's new place: its plan stays, and it is
        // armed again as the song nears the window (or, past it, the song ends with a plain fade).
        if let session = segueSession, [.preparing, .ready, .running].contains(session.phase) {
            session.abandon()
            segueSession = nil
        }
        dropLiveSpeed()
        if onEngine {
            seekEngine(to: seconds)
            return
        }
        if let mix = mixItem, player.currentItem === mix.item, let track = current {
            // An AutoMix item holds the song only from the end of its mix: before that, the song's
            // own file takes over.
            if seconds >= mix.join {
                player.seek(to: CMTime(seconds: seconds + itemOffset, preferredTimescale: 600),
                            toleranceBefore: .zero, toleranceAfter: .zero)
            } else {
                switchItem(to: AVPlayerItem(url: mix.file), label: mix.label, track: track, at: seconds)
            }
            progress.currentTime = seconds
            lastTick = seconds
            if seconds < progress.duration - 1 { finishedCurrent = false }
            updateNowPlayingInfo()
            return
        }
        var switched = false
        // An Opus stream seeks like a file (where it isn't decoded yet, it waits for it).
        if let asset = player.currentItem?.asset as? AVURLAsset, !asset.url.isFileURL, asset.url.scheme != OpusStream.scheme {
            // Seeking in YouTube's streams is unreliable: remember it for when the local copy takes over.
            requestedSeek = StreamingSeekPosition(time: seconds,
                                                   isPlaying: player.timeControlStatus == .playing,
                                                   now: ProcessInfo.processInfo.systemUptime,
                                                   rate: Double(playbackRate))
            // A seek pauses the sound anyway: the moment to move to the local file, if it is ready.
            if let local = localFile, let track = current, local.trackID == track.id {
                localFile = nil
                switchItem(to: AVPlayerItem(url: local.url), label: local.label, track: track)
                switched = true
            }
        }
        if !switched {
            player.seek(to: CMTime(seconds: seconds, preferredTimescale: 600),
                        toleranceBefore: .zero, toleranceAfter: .zero)
        }
        progress.currentTime = seconds
        lastTick = seconds
        if seconds < progress.duration - 1 { finishedCurrent = false }
        updateNowPlayingInfo()
    }

    func cycleRepeat() { setRepeat(repeatMode.next) }

    func setRepeat(_ mode: RepeatMode) {
        if ListenTogether.shared.forbids(always: true) { return }
        repeatMode = mode
    }

    // MARK: Sleep timer

    /// The music goes down over the last seconds, then pauses (see `SleepFade`).
    func setSleepTimer(minutes: Int) {
        sleepTask?.cancel()
        let end = Date.now.addingTimeInterval(TimeInterval(minutes * 60))
        sleepTimer = .at(end)
        sleepTask = Task {
            await SleepFade.run(until: end, quiet: { PlaybackVolume.shared.quiet = $0 }, pause: {
                self.sleepTimer = .off
                self.pauseHere()
            })
        }
    }

    func stopAtEndOfTrack() {
        sleepTask?.cancel()
        sleepTimer = .endOfTrack
    }

    func cancelSleepTimer() {
        sleepTask?.cancel()
        sleepTimer = .off
    }

    // MARK: Karaoke

    /// Turns karaoke on or off. The song keeps playing normally while the AI separates it,
    /// then playback moves to the separated stems at the same position.
    func setKaraoke(_ mode: KaraokeMode) {
        let wasOff = karaokeMode == .off
        karaokeMode = mode
        if mode == .off {
            leaveKaraoke()
        } else if isPlayingStems {
            updateKaraokeMix()
            // The two parts were there already, around the listener.
            karaokeStatus = .ready
            showEngineLabel()
        } else {
            startKaraoke()
        }
        if onEngine {
            // The mixes are made of what plays, the songs or their parts: made again when that changes.
            if wasOff != (mode == .off) {
                if !isSurrounding { dropNextParts() }
                resetAutoMix()
                prepareAutoMix()
            }
        } else if mode == .off {
            // Karaoke plays the separated parts of one song: AutoMix waits until it is off.
            prepareAutoMix()
        } else {
            resetAutoMix()
        }
        // Off again: the five-channel remix comes back (from the stems' own file, the song's usual one).
        if mode == .off, Preferences.seaglassSpatialEnabled { startSeaglassSpatial() }
        if mode != .off { spatialTask?.cancel(); spatialStatus = .idle }
    }

    /// How much of the other part is removed: 1 removes it completely.
    func setKaraokeAmount(_ amount: Float) {
        karaokeAmount = amount
        updateKaraokeMix()
    }

    /// The playing stems' volumes, which the voice slider moves while they play (see `StemVolume`).
    private var karaokeVolumes: (item: AVPlayerItem, volumes: KaraokeVolumes)?

    /// The playing song is in its two parts: for the karaoke or, on Seaglass's engine, around the listener.
    private var isPlayingStems: Bool {
        karaokeTrackID != nil && karaokeTrackID == current?.id
            && (engineSong?.isParts == true || player.currentItem?.asset is AVMutableComposition)
    }

    private func startKaraoke() {
        guard playWhenReady, !Self.isInBackground,
              karaokeMode != .off, let track = current, let videoId = track.videoId,
              !track.isPodcastEpisode else { return }
        guard EnergyPolicy.current.allowsKaraoke || StemSeparator.cachedStems(for: videoId) != nil else {
            karaokeStatus = .failed(KaraokeError.energyLimited.localizedDescription)
            return
        }
        guard StemSeparator.isAvailable else {
            karaokeStatus = .failed(KaraokeError.engineUnavailable.localizedDescription)
            return
        }
        karaokeTask?.cancel()
        upgradeTask?.cancel()
        karaokeStatus = .preparing(0, remaining: nil)
        StemSeparator.focus(on: [videoId])
        let clock = KaraokeClock()
        karaokeTask = Task {
            do {
                let stems: StemFiles
                if let cached = StemSeparator.cachedStems(for: videoId) {
                    stems = cached
                } else {
                    let source = try await Self.karaokeSource(for: track, videoId: videoId)
                    try Task.checkCancellation()
                    stems = try await StemSeparator.shared.stems(for: videoId, source: source,
                                                                  duration: track.duration) { value in
                        Task { @MainActor in
                            let controller = PlayerController.shared
                            if case .preparing = controller.karaokeStatus, controller.current?.id == track.id {
                                controller.karaokeStatus = .preparing(value, remaining: clock.remaining(at: value))
                            }
                        }
                    }
                }
                guard !Task.isCancelled, self.current?.id == track.id, self.karaokeMode != .off else { return }
                if let parts = await self.engineParts(of: track, stems: stems) {
                    guard !Task.isCancelled, self.current?.id == track.id, self.karaokeMode != .off else { return }
                    if self.engineSong?.trackID == track.id {
                        self.playParts(parts, track: track)
                        self.karaokeStatus = .ready
                        return
                    }
                }
                let made = try await KaraokeMixer.makeItem(stems: stems, mode: self.karaokeMode,
                                                           amount: self.karaokeAmount)
                guard !Task.isCancelled, self.current?.id == track.id, self.karaokeMode != .off else { return }
                // Where the slider is now (it may have moved while the parts were made).
                made.volumes.set(mode: self.karaokeMode, amount: self.karaokeAmount)
                self.karaokeVolumes = (made.item, made.volumes)
                self.karaokeTrackID = track.id
                self.switchItem(to: made.item, label: String(localized: "Karaoke AI"), track: track)
                self.karaokeStatus = .ready
            } catch {
                guard !Task.isCancelled else { return }
                self.karaokeStatus = .failed(error.localizedDescription)
            }
        }
    }

    private func leaveKaraoke() {
        karaokeTask?.cancel()
        karaokeStatus = .idle
        if isSurrounding {
            // Around the listener the song stays in its two parts, both as they are.
            focusSpatialSeparation()
            if isPlayingStems {
                updateKaraokeMix()
                showEngineLabel()
            }
            return
        }
        // Stop separating: nothing needs the stems now.
        StemSeparator.focus(on: [])
        guard isPlayingStems, let track = current else {
            karaokeTrackID = nil
            return
        }
        karaokeTrackID = nil
        if onEngine {
            leaveParts()
            return
        }
        Task {
            guard let original = try? await self.stream(for: track),
                  self.current?.id == track.id, self.karaokeMode == .off else { return }
            self.switchItem(to: AVPlayerItem(url: original.url), label: original.label, track: track)
        }
    }

    /// The stems' volumes for the mode and amount set: moved where they play, or, when their
    /// processing couldn't be set up, in a new audio mix.
    private func updateKaraokeMix() {
        if engineSong?.isParts == true {
            let gains = karaokeMode.gains(amount: karaokeAmount)
            engine?.setParts(voice: gains.vocals, backing: gains.instrumental)
            return
        }
        guard isPlayingStems, let item = player.currentItem,
              let composition = item.asset as? AVMutableComposition else { return }
        if let karaokeVolumes, karaokeVolumes.item === item, karaokeVolumes.volumes.smooth {
            karaokeVolumes.volumes.set(mode: karaokeMode, amount: karaokeAmount)
            return
        }
        let made = KaraokeMixer.mix(for: composition, mode: karaokeMode, amount: karaokeAmount)
        item.audioMix = made.mix
        karaokeVolumes = (item, made.volumes)
    }

    /// A local file to separate: the download, the cached copy, or a fresh AAC copy.
    nonisolated private static func karaokeSource(for track: Track, videoId: String) async throws -> URL {
        if let local = Storage.localAudio(for: track) { return local }
        if let cached = OpusPipeline.cachedFile(videoId: videoId) { return cached.url }
        return try await prepareCopy(videoId: videoId, quality: .high).url
    }

    // MARK: Audio spaziale Seaglass

    enum SpatialStatus: Equatable {
        case idle, preparing(Double), active
        case failed(String)
    }

    /// Seaglass's five-channel remix applies: switched on, with the app's spatial audio on (without it
    /// the system would fold the five channels back into two), and an output that renders spatial audio
    /// (AirPods and other headphones that do, some speakers), but not in the car with "Modalità auto",
    /// which places the sound for the driver's seat instead.
    private var spatialApplies: Bool {
        Preferences.seaglassSpatialEnabled && Preferences.spatialAudioEnabled && Self.routeIsSpatial && !SoundSettings.carModeActive
    }

    /// It is made before the song plays, in a file for AVPlayer: with the karaoke off, and unless Seaglass's
    /// engine makes it while the song plays (see `updateSurround`).
    var wantsSeaglassSpatial: Bool {
        !isSurrounding && spatialApplies && karaokeMode == .off && !(engineSurrounds && (onEngine || player.currentItem == nil))
    }

    static var routeIsSpatial: Bool {
        LaunchScene.forcesSpatial || AVAudioSession.sharedInstance().currentRoute.outputs.contains { $0.isSpatialAudioEnabled }
    }

    /// The outputs in use, to tell one route from another.
    private static var routeID: String {
        AVAudioSession.sharedInstance().currentRoute.outputs.map(\.uid).joined(separator: "|")
    }

    /// Seaglass's engine can play around the listener here. Over AirPlay the five-channel file does.
    private var engineSurrounds: Bool {
        Preferences.audioEngineSetting == .seaglass && engineFailures < 3 && surroundRefusedOn != Self.routeID
            && !AVAudioSession.sharedInstance().currentRoute.outputs.contains { $0.portType == .airPlay }
    }

    /// The playing song is around the listener, made as it plays.
    private var isSurrounding: Bool { onEngine && engine?.surround != nil }

    /// The songs on the engine are played in their two parts.
    private var playsParts: Bool { karaokeMode != .off || isSurrounding }

    /// The engine around the listener or in stereo, as the settings, the output and the song have it.
    private func updateSurround() {
        guard onEngine else { return }
        let applies = spatialApplies && engineSurrounds && current?.isPodcastEpisode != true
        engine?.setSurround(applies ? Preferences.seaglassSpatialWidthValue : nil)
        showEngineLabel()
    }

    /// The renderer can't, on this output: the five-channel file, as with Apple's engine.
    private func surroundRefused() {
        noteEngine("surround refused")
        surroundRefusedOn = Self.routeID
        updateSeaglassSpatial()
    }

    /// The song playing from its five-channel file.
    var isPlayingSpatial: Bool {
        guard let url = playingURL else { return false }
        return SpatialRenderer.isSpatialFile(url, in: Storage.spatial)
    }

    private var playingURL: URL? { (player.currentItem?.asset as? AVURLAsset)?.url }

    /// The setting, the app's spatial audio, karaoke or the route changed: the song moves to its
    /// five-channel file or back to its usual one, and AutoMix (which mixes the usual files) waits
    /// while the remix plays, as it does for karaoke.
    func updateSeaglassSpatial() {
        updateSurround()
        if onEngine, !isSurrounding, karaokeMode == .off, isPlayingStems {
            // In stereo again, in one piece.
            karaokeTrackID = nil
            leaveParts()
            dropNextParts()
            resetAutoMix()
        }
        if isSurrounding || wantsSeaglassSpatial {
            startSeaglassSpatial()
        } else {
            leaveSeaglassSpatial()
        }
        prepareAutoMix()
    }

    /// The song playing to its five-channel file: at once when made before, else made now (separated
    /// as the karaoke does, then remixed) while the song plays as it is, then taken over at the same
    /// point (the one switch heard: the songs after it are made ahead, `prepareNextSeaglassSpatial`,
    /// and start from their files). Only in the foreground, as the karaoke: in the background only
    /// files already made are used.
    private func startSeaglassSpatial() {
        // Another song: the last one's preparation and its badge don't carry over.
        if spatialTrackID != current?.id {
            spatialTrackID = current?.id
            spatialTask?.cancel()
            spatialStatus = isPlayingSpatial ? .active : .idle
        }
        if isSurrounding { return startSurround() }
        let width = Preferences.seaglassSpatialWidthValue
        guard wantsSeaglassSpatial, playWhenReady, let track = current, let videoId = track.videoId,
              !track.isPodcastEpisode, !track.isLocal,
              // Not already the file for this width (another width: the remix is made again).
              playingURL != SpatialRenderer.file(for: videoId, width: width, in: Storage.spatial),
              // YouTube's Dolby stream is already a multichannel mix of its own.
              streamInfo?.hasPrefix("Dolby") != true else { return }
        if let file = SpatialRenderer.cachedFile(for: videoId, width: width, in: Storage.spatial) {
            playSeaglassSpatial(file, track: track)
            prepareNextSeaglassSpatial()
            return
        }
        guard !Self.isInBackground, StemSeparator.isAvailable,
              EnergyPolicy.current.allowsKaraoke || StemSeparator.cachedStems(for: videoId) != nil else { return }
        spatialTask?.cancel()
        spatialStatus = .preparing(0)
        focusSpatialSeparation()
        spatialTask = Task {
            do {
                let file = try await Self.seaglassSpatialFile(for: track, videoId: videoId, width: width,
                                                              skipsDolby: Self.spatialSkipsDolby) { value in
                    Task { @MainActor in
                        let controller = PlayerController.shared
                        if case .preparing = controller.spatialStatus, controller.current?.id == track.id {
                            controller.spatialStatus = .preparing(value)
                        }
                    }
                }
                guard !Task.isCancelled, self.current?.id == track.id, self.wantsSeaglassSpatial else { return }
                self.playSeaglassSpatial(file, track: track)
                self.prepareNextSeaglassSpatial()
            } catch {
                guard !Task.isCancelled, self.current?.id == track.id else { return }
                self.spatialStatus = error is SpatialSkip ? .idle : .failed(error.localizedDescription)
            }
        }
    }

    /// The song playing on the engine is around the listener from its first moment: as it is in front, with
    /// its ambience behind. Separated (as for the karaoke), its voice then goes to the centre while it plays,
    /// with no switch heard. The songs after it come in separated already (`prepareNextParts`).
    private func startSurround() {
        // The karaoke separates it for both.
        guard karaokeMode == .off else { return }
        guard !isPlayingStems else {
            spatialStatus = .active
            separateAhead()
            return
        }
        if case .preparing = spatialStatus { return }
        guard playWhenReady, let track = current, let videoId = track.videoId, !track.isPodcastEpisode, !track.isLocal, !isLong(track),
              StemSeparator.isAvailable, StemSeparator.cachedStems(for: videoId) != nil
                || (!Self.isInBackground && EnergyPolicy.current.allowsKaraoke) else { return }
        spatialTask?.cancel()
        spatialStatus = .preparing(0)
        focusSpatialSeparation()
        spatialTask = Task {
            do {
                let stems = try await Self.stems(of: track, videoId: videoId) { value in
                    Task { @MainActor in
                        let controller = PlayerController.shared
                        if case .preparing = controller.spatialStatus, controller.current?.id == track.id {
                            controller.spatialStatus = .preparing(value)
                        }
                    }
                }
                let parts = await self.engineParts(of: track, stems: stems)
                guard !Task.isCancelled, self.current?.id == track.id else { return }
                guard let parts, self.engineSong?.trackID == track.id, self.isSurrounding, self.karaokeMode == .off else {
                    self.spatialStatus = .idle
                    self.prepareAutoMix()
                    return
                }
                self.playParts(parts, track: track)
                self.spatialStatus = .active
                self.separateAhead()
            } catch {
                guard !Task.isCancelled, self.current?.id == track.id else { return }
                self.spatialStatus = .failed(error.localizedDescription)
                // It waited for this (see `prepareAutoMix`).
                self.prepareAutoMix()
            }
        }
    }

    /// Nothing more is separated for the songs around the listener. True: AutoMix's mix, which may have waited for it,
    /// has to be made of what there is.
    private func stopSurroundWork() -> Bool {
        guard isSurrounding, karaokeMode == .off else { return false }
        spatialTask?.cancel()
        spatialNextTask?.cancel()
        if case .preparing = spatialStatus { spatialStatus = .idle }
        return playWhenReady
    }

    /// The song after the next is separated too, in the foreground: a few still come in so after the screen is locked.
    private func separateAhead() {
        spatialNextTask?.cancel()
        guard isSurrounding, isPlayingStems, !Self.isInBackground, StemSeparator.isAvailable, EnergyPolicy.current.allowsKaraoke else { return }
        let upcoming = queue.dropFirst(index + 2).prefix(Self.spatialAhead - 1).filter { track in
            guard let videoId = track.videoId, !track.isPodcastEpisode, !track.isLocal, !isLong(track) else { return false }
            return StemSeparator.cachedStems(for: videoId) == nil
        }
        guard !upcoming.isEmpty else { return }
        focusSpatialSeparation()
        let skipsDolby = Self.spatialSkipsDolby, next = engineNextPartsTask
        spatialNextTask = Task {
            // The next one comes first.
            await next?.value
            for track in upcoming {
                guard !Task.isCancelled, let videoId = track.videoId else { return }
                if skipsDolby, (try? await StreamResolver.shared.stream(for: videoId, quality: .max))?.format == .dolby { continue }
                _ = try? await Self.stems(of: track, videoId: videoId) { _ in }
            }
        }
    }

    /// A song's voice and backing, separated now unless they were before.
    nonisolated private static func stems(of track: Track, videoId: String,
                                           progress: @escaping @Sendable (Double) -> Void) async throws -> StemFiles {
        if let cached = StemSeparator.cachedStems(for: videoId) { return cached }
        let source = try await karaokeSource(for: track, videoId: videoId)
        try Task.checkCancellation()
        return try await StemSeparator.shared.stems(for: videoId, source: source, duration: track.duration, progress: progress)
    }

    /// A song not remixed on purpose: YouTube has it in Dolby, a multichannel mix of its own.
    private struct SpatialSkip: Error {}

    /// Songs YouTube has in Dolby play in Dolby: at Massima, with "Dolby quando disponibile".
    private static var spatialSkipsDolby: Bool {
        Preferences.prefersDolby && Preferences.streamingQuality == .max
    }

    /// How many songs ahead are remixed while one plays (in the foreground only, as the karaoke):
    /// each starts in five channels, and a few still do after the screen is locked.
    private static let spatialAhead = 2

    /// The song playing and the next few are the ones the separation keeps working on.
    private func focusSpatialSeparation() {
        let upcoming = queue.dropFirst(index + 1).prefix(Self.spatialAhead).map(\.videoId)
        StemSeparator.focus(on: ([current?.videoId] + upcoming).compactMap { $0 })
    }

    /// The song's five-channel file, when Seaglass's remix applies and was made before: the song
    /// starts from it, rather than from its stream and moving to it a moment later.
    private func readySpatialFile(for track: Track) -> URL? {
        // Seaglass's engine makes it as the song plays.
        guard spatialApplies, karaokeMode == .off, !(engineSurrounds && wantsEngine(for: track)),
              let videoId = track.videoId, !track.isPodcastEpisode, !track.isLocal else { return nil }
        return SpatialRenderer.cachedFile(for: videoId, width: Preferences.seaglassSpatialWidthValue, in: Storage.spatial)
    }

    private func playSeaglassSpatial(_ file: URL, track: Track) {
        guard current?.id == track.id, wantsSeaglassSpatial, playingURL != file else { return }
        // Played now: the last the cache lets go.
        try? FileManager.default.setAttributes([.modificationDate: Date.now], ofItemAtPath: file.path)
        // A local copy or decoded Opus offered meanwhile no longer takes over.
        localFile = nil
        switchItem(to: AVPlayerItem(url: file), label: SpatialRenderer.label, track: track)
        spatialStatus = .active
    }

    /// The next songs' five-channel files (`spatialAhead` of them, in queue order), made while this
    /// one plays, so they start in five channels with no switch. Asked for again whenever the queue
    /// changes; a song already made or being made isn't made twice.
    private func prepareNextSeaglassSpatial() {
        if isSurrounding { return separateAhead() }
        spatialNextTask?.cancel()
        guard wantsSeaglassSpatial, !Self.isInBackground, StemSeparator.isAvailable,
              EnergyPolicy.current.allowsKaraoke else { return }
        let width = Preferences.seaglassSpatialWidthValue
        let upcoming = queue.dropFirst(index + 1).prefix(Self.spatialAhead).filter { track in
            guard let videoId = track.videoId, !track.isPodcastEpisode, !track.isLocal else { return false }
            return SpatialRenderer.cachedFile(for: videoId, width: width, in: Storage.spatial) == nil
        }
        guard !upcoming.isEmpty else { return }
        focusSpatialSeparation()
        let skipsDolby = Self.spatialSkipsDolby
        spatialNextTask = Task {
            for track in upcoming {
                guard !Task.isCancelled, let videoId = track.videoId else { return }
                _ = try? await Self.seaglassSpatialFile(for: track, videoId: videoId, width: width,
                                                        skipsDolby: skipsDolby) { _ in }
            }
        }
    }

    /// Back to the song's usual file, at the same point.
    private func leaveSeaglassSpatial() {
        spatialTask?.cancel()
        spatialNextTask?.cancel()
        spatialStatus = .idle
        guard isPlayingSpatial, let track = current else { return }
        Task {
            guard let original = try? await self.stream(for: track),
                  self.current?.id == track.id, !self.wantsSeaglassSpatial, self.isPlayingSpatial else { return }
            self.switchItem(to: AVPlayerItem(url: original.url), label: original.label, track: track)
        }
    }

    /// A song's five-channel file: made before, or separated (the karaoke's stems, cached too) and
    /// remixed now. `progress` goes from 0 to 1.
    nonisolated private static func seaglassSpatialFile(for track: Track, videoId: String, width: Float, skipsDolby: Bool,
                                                         progress: @escaping @Sendable (Double) -> Void) async throws -> URL {
        if let cached = SpatialRenderer.cachedFile(for: videoId, width: width, in: Storage.spatial) { return cached }
        // At Massima with "Dolby quando disponibile" (`skipsDolby`), a song YouTube has in Dolby plays
        // that instead.
        if skipsDolby, (try? await StreamResolver.shared.stream(for: videoId, quality: .max))?.format == .dolby {
            throw SpatialSkip()
        }
        let stems = try await stems(of: track, videoId: videoId) { progress($0 * 0.9) }
        try Task.checkCancellation()
        let destination = SpatialRenderer.file(for: videoId, width: width, in: Storage.spatial)
        try await SpatialRenderer.renderOnce(vocals: stems.vocals, instrumental: stems.instrumental,
                                             to: destination, width: width)
        progress(1)
        SpatialRenderer.trimCache(in: Storage.spatial)
        return destination
    }

    // MARK: Settings hooks

    /// Applies the "Audio spaziale" preference to the songs playing (and the next one, being mixed in).
    func applySpatialAudioPreference() {
        spatialRefresh?.cancel()
        setSpatialization(Self.spatializationFormats)
        settleSpatialSignature()
        if Preferences.seaglassSpatialEnabled { updateSeaglassSpatial() }
        SoundSettings.shared.updateRoute()
    }

    /// Ignores the announcements of the change just made, then notes the route's spatial audio as it is.
    private func settleSpatialSignature() {
        spatialQuietUntil = .now.addingTimeInterval(1.5)
        spatialRefresh = Task {
            try? await Task.sleep(for: .milliseconds(1500))
            guard !Task.isCancelled else { return }
            self.spatialSignature = Self.currentSpatialSignature
        }
    }

    private func setSpatialization(_ formats: AVAudioSpatializationFormats) {
        for item in [player.currentItem, outgoingPlayer?.currentItem, armed?.player.currentItem].compactMap({ $0 }) {
            item.allowedAudioSpatializationFormats = formats
        }
        segueSession?.setSpatial(formats)
    }

    /// What the route's spatial audio is now: its rendering (spatial or not) and each output's switch.
    /// Fixed and head tracked are both spatial: the system follows the head itself.
    private static var currentSpatialSignature: String {
        let session = AVAudioSession.sharedInstance()
        let outputs = session.currentRoute.outputs.map { $0.isSpatialAudioEnabled ? "1" : "0" }.joined()
        return "\(session.renderingMode.rawValue)|\(outputs)"
    }

    /// The spatial audio was changed outside Seaglass (Control Center: Off, Fixed, Head tracked). A player
    /// takes the change only when its songs are told again what they may spatialize, as the app's own
    /// switch does: told nothing for a moment, then the app's choice. With the app's switch off nothing is
    /// spatialized, whatever Control Center says.
    private func refreshSpatialization() {
        guard Date.now >= spatialQuietUntil else { return }
        let signature = Self.currentSpatialSignature
        guard signature != spatialSignature else { return }
        spatialSignature = signature
        // The engine's songs are around the listener only where the system has them so.
        if onEngine, Preferences.seaglassSpatialEnabled { updateSeaglassSpatial() }
        let formats = Self.spatializationFormats
        guard !formats.isEmpty, player.currentItem != nil else { return }
        spatialRefresh?.cancel()
        spatialQuietUntil = .now.addingTimeInterval(1.5)
        setSpatialization([])
        spatialRefresh = Task {
            try? await Task.sleep(for: .milliseconds(150))
            guard !Task.isCancelled else { return }
            self.setSpatialization(Self.spatializationFormats)
            self.settleSpatialSignature()
        }
    }

    /// Applies the "Colori dinamici" preference to the player tint.
    func applyThemePreference() {
        if Preferences.dynamicColorsEnabled, let track = current {
            loadArtwork(for: track)
        } else {
            artworkColor = Self.defaultTint
        }
    }

    private static var spatializationFormats: AVAudioSpatializationFormats {
        Preferences.spatialAudioEnabled ? .monoStereoAndMultichannel : []
    }

    // MARK: Loading

    /// Loads the song at `index`. As part of a crossfade the previous song keeps playing on `outgoingPlayer`;
    /// an AutoMix transition hands over the next song already playing (`adopting`).
    /// `reason` only sorts the startup timings shown in Settings → Diagnostica.
    private func loadCurrent(crossfading: Bool = false, reason: StartupReason = .selection,
                             adopting transition: ArmedTransition? = nil,
                             adoptingLive live: (item: AVPlayerItem, label: String)? = nil,
                             arriving arrival: EngineArrival? = nil) {
        guard recognitionAudio == nil, !AccountService.shared.needsSignIn else { return }
        if !crossfading { endCrossfade() }
        let generation = requests.beginLoad()
        startupMetrics.begin(generation, reason: crossfading ? .automatic : reason)
        deferredPreparation = nil
        loadTask?.cancel()
        retryTask?.cancel()
        upgradeTask?.cancel()
        prefetchTask?.cancel()
        crossfadeCopyTask?.cancel()
        crossfadeCopyAsked = nil
        lyricsPrefetchTask?.cancel()
        karaokeTask?.cancel()
        // With the karaoke on, or around the listener, this song's separation may have begun during the one before:
        // it goes on.
        if isSurrounding { focusSpatialSeparation() } else { StemSeparator.focus(on: karaokeMode == .off ? [] : [current?.videoId].compactMap { $0 }) }
        karaokeTrackID = nil
        requestedSeek = nil
        localFile = nil
        pendingStartTime = nil
        takenOver = nil
        stallReloaded = nil
        cutSong = nil
        rejoining = false
        isRestoredSession = false
        loopTask?.cancel()
        loopState = .off
        resetAutoMix()
        guard let track = current else { return }
        if track.isPodcastEpisode { pendingStartTime = PodcastLibrary.shared.startTime(for: track.videoId) }
        // The requested song comes first: speculative preparation waits until it plays.
        PreparedPlayback.shared.suspendForStartup(keeping: track.videoId)
        let position = index
        playWhenReady = true
        retriedCurrentItem = false
        finishedCurrent = false
        isLoading = true
        errorMessage = nil
        streamInfo = nil
        itemStatus = nil
        if let opus = opusPlayback {
            // A song fading out still plays from its stream; one left behind stops downloading.
            if crossfading, opus.item === outgoingPlayer?.currentItem {
                outgoingOpus = opus.stream
            } else {
                opus.stream.cancel()
            }
            opusPlayback = nil
        }
        if transition == nil, live == nil {
            player.replaceCurrentItem(with: nil)
            mixItem = nil
            itemOffset = 0
            itemEffects = nil
        } else if live != nil {
            mixItem = nil
            itemOffset = 0
        }
        if arrival == nil { leaveEngine() }
        progress.currentTime = 0
        progress.duration = track.duration ?? 0
        lastTick = 0
        lyrics = .loading
        loadArtwork(for: track)
        updateNowPlayingInfo()

        if let arrival {
            // Seaglass's own engine went on to it by itself: the sound is already the song's.
            startupMetrics.resolved(generation, source: .localFile)
            adoptArrival(arrival, track: track, generation: generation)
            extendQueueIfNeeded()
            return
        }
        if let live {
            // A live mix already started the song on its own player, in step (see `SegueSession`).
            startupMetrics.resolved(generation, source: .localFile)
            begin(live.item, track: track, isRetry: false, alreadyStarted: true)
            streamInfo = "AutoMix"
            extendQueueIfNeeded()
            return
        }
        if let transition, let item = transition.item {
            // AutoMix already started the song (see `startOnTime`), from its mix.
            startupMetrics.resolved(generation, source: .localFile)
            begin(item, track: track, isRetry: false, alreadyStarted: true)
            // Like Apple Music's "Mixing" while the mix plays.
            streamInfo = "AutoMix"
            extendQueueIfNeeded()
            return
        }

        loadTask = Task {
            do {
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation) else { return }
                var playable = Library.shared.resolvedTrack(matching: track) ?? track
                if playable.videoId == nil {
                    // Last.fm tracks only know artist and title: find them on YouTube Music first.
                    playable = try await InnerTube.shared.resolve(track)
                    guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.index == position else { return }
                    playable = Library.shared.reconcile(original: track, resolved: playable)
                }
                if playable != track {
                    self.queue[position] = playable
                    self.loadArtwork(for: playable)
                }
                // Found now: its radio, asked for or automatic, can start (it had no seed before).
                if track.videoId == nil, playable.videoId != nil {
                    if self.radioAwaitingSong == self.requests.queueGeneration {
                        self.radioAwaitingSong = nil
                        let queueGeneration = self.requests.queueGeneration
                        Task {
                            guard self.requests.isCurrentQueue(queueGeneration) else { return }
                            await self.extendQueue()
                        }
                    } else {
                        self.extendQueueIfNeeded()
                    }
                }
                // "Audio spaziale Seaglass": a song remixed before (while the last one played) starts
                // from its five-channel file, not from a stream it would leave a moment later.
                if let spatial = self.readySpatialFile(for: playable) {
                    self.startupMetrics.resolved(generation, source: .localFile)
                    self.streamInfo = SpatialRenderer.label
                    self.start(url: spatial, track: playable)
                    return
                }
                // A player prepared while the song was on screen or next in the queue already
                // has audio buffered: play that one (not during a crossfade, which has its own).
                if !crossfading, let videoId = playable.videoId,
                   let prepared = PreparedPlayback.shared.take(for: videoId, quality: Preferences.initialStreamQuality) {
                    self.startupMetrics.resolved(generation, source: prepared.opus == nil ? .prepared : .opusPrepared)
                    self.streamInfo = prepared.label
                    if await self.startOnEngine(prepared, track: playable, generation: generation) { return }
                    if let opus = prepared.opus, let item = prepared.player.currentItem {
                        opus.resume()
                        self.follow(opus: opus, item: item, track: playable)
                    }
                    self.start(adopting: prepared.player, track: playable)
                    return
                }
                let source = await self.startupSource(for: playable)
                // At the Opus qualities, Opus plays from its first seconds while it downloads.
                let opus = try await self.opusStart(for: playable)
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.index == position else {
                    if case .stream(let stream, _) = opus { stream.cancel() }
                    if case .long(let stream, _) = opus { stream.cancel() }
                    return
                }
                if case .long(let stream, let label) = opus {
                    self.startupMetrics.resolved(generation, source: source == .resolvedURL ? .opusResolvedURL : .opusNetwork)
                    self.streamInfo = label
                    if !crossfading, await self.startOnEngine(.long(stream, label: label), track: playable,
                                                              generation: generation) { return }
                    // AVPlayer plays it from AAC.
                    stream.cancel()
                }
                if case .stream(let stream, let label) = opus {
                    self.startupMetrics.resolved(generation, source: source == .resolvedURL ? .opusResolvedURL : .opusNetwork)
                    self.streamInfo = label
                    if !crossfading, await self.startOnEngine(.stream(stream, label: label), track: playable,
                                                              generation: generation) { return }
                    self.start(opus: stream, track: playable)
                    return
                }
                let stream = try await self.stream(for: playable)
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.index == position else { return }
                self.startupMetrics.resolved(generation, source: source)
                if case .unavailable(let reason) = opus {
                    // Said where the format is shown, as AAC plays instead.
                    self.streamInfo = "\(stream.label) · " + String(localized: "Opus: \(reason)")
                } else {
                    self.streamInfo = stream.label
                }
                if !crossfading, let file = await self.engineFile(stream.url, label: self.streamInfo, track: playable),
                   await self.startOnEngine(file, track: playable, generation: generation) { return }
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.index == position else { return }
                self.start(url: stream.url, track: playable)
            } catch {
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.index == position else { return }
                self.startupMetrics.fail(generation)
                self.fail(error.localizedDescription)
            }
        }
        extendQueueIfNeeded()
    }

    /// Where the song's audio will come from, for the startup timings in Settings.
    private func startupSource(for track: Track) async -> StartupSource {
        if Storage.localAudio(for: track) != nil { return .localFile }
        guard let videoId = track.videoId else { return .network }
        if OpusPipeline.cachedFile(videoId: videoId) != nil { return .localFile }
        return await StreamResolver.shared.isCached(videoId) ? .resolvedURL : .network
    }

    /// How a song starts at the Opus qualities.
    private enum OpusStart {
        /// From a file, or the best rendition isn't Opus (Dolby, AAC 256): the usual way.
        case none
        /// Opus from its first seconds, while it downloads.
        case stream(OpusStream, label: String)
        /// The same for an episode or a long song, decoded as it is heard: Seaglass's engine only.
        case long(LongOpusStream, label: String)
        /// Opus can't play now: AAC does, and says why.
        case unavailable(String)
    }

    /// At the Opus qualities (with "Opus dal primo suono"), the song's Opus stream, started. AAC
    /// plays instead only when Opus can't: a song over 20 minutes (its decoded audio would be too
    /// big), or Low Power Mode or a hot iPhone; the reason is kept for Settings.
    private func opusStart(for track: Track) async throws -> OpusStart {
        let quality = Preferences.streamingQuality
        guard quality.usesOpus, Preferences.playsOpusFromStart, let videoId = track.videoId, !track.isLocal,
              Storage.localAudio(for: track) == nil else { return .none }
        // Decoded Opus from an earlier listen plays as a file.
        if let cached = OpusPipeline.cachedFile(videoId: videoId), cached.label.hasPrefix("Opus") { return .none }
        if isLong(track), wantsEngine(for: track), OpusPipeline.cachedFile(videoId: videoId) == nil {
            do {
                guard let long = try await longStream(for: track) else { return .none }
                return .long(long.stream, label: long.label)
            } catch {
                noteEngine(String(describing: error))
                return noteOpusFallback(String(localized: "non riuscito (\(error.localizedDescription))"))
            }
        }
        if (track.duration ?? 0) > Preferences.opusLengthLimit {
            return noteOpusFallback(String(localized: "brano oltre 20 minuti"))
        }
        guard EnergyPolicy.current.allowsAudioConversion else {
            return noteOpusFallback(String(localized: "risparmio energetico"))
        }
        let stream = try await StreamResolver.shared.stream(for: videoId, quality: quality)
        guard stream.format == .opus else { return .none }
        let opus = OpusStream(source: .remote(stream.url), destination: OpusPipeline.streamFile(videoId: videoId, stream: stream),
                              duration: track.duration, renewed: StreamResolver.shared.renewal(of: videoId, quality: quality))
        opus.start()
        return .stream(opus, label: stream.label)
    }

    /// Too long to be decoded whole ahead of time: over 20 minutes, or an episode nobody knows the length of.
    private func isLong(_ track: Track) -> Bool {
        track.duration.map { $0 > Preferences.opusLengthLimit } ?? track.isPodcastEpisode
    }

    /// An episode's or a long song's Opus stream, its head read. Nil when its best rendition isn't Opus.
    private func longStream(for track: Track) async throws -> (stream: LongOpusStream, label: String)? {
        let quality = Preferences.streamingQuality
        guard let videoId = track.videoId, quality.usesOpus, Preferences.playsOpusFromStart else { return nil }
        let found = try await StreamResolver.shared.stream(for: videoId, quality: quality)
        guard found.format == .opus else { return nil }
        let stream = LongOpusStream.remote(found.url, renewed: StreamResolver.shared.renewal(of: videoId, quality: quality))
        try await stream.open()
        return (stream, found.label)
    }

    /// AAC plays where Opus should have: kept, with the reason, for Settings → Diagnostica.
    private func noteOpusFallback(_ reason: String) -> OpusStart {
        let time = Date.now.formatted(date: .omitted, time: .standard)
        UserDefaults.standard.set("\(time) · \(reason)", forKey: Preferences.lastOpusFallback)
        return .unavailable(reason)
    }

    /// Plays an Opus stream as it downloads (see `OpusStream`).
    private func start(opus stream: OpusStream, track: Track) {
        let item = stream.makeItem()
        item.allowedAudioSpatializationFormats = Self.spatializationFormats
        follow(opus: stream, item: item, track: track)
        player.replaceCurrentItem(with: item)
        begin(item, track: track, isRetry: false)
    }

    /// The Opus stream `item` plays from. Once the song has started AVPlayer says nothing when the rest of
    /// it doesn't come: it would play what it has (half a minute, the first range) and wait for ever, not
    /// paused and silent. So the stream itself is asked: when it gives up, AAC gets ready while what is
    /// decoded still plays, and takes over where that ends (see `observeNotifications`).
    private func follow(opus stream: OpusStream, item: AVPlayerItem, track: Track) {
        opusPlayback = (item, stream)
        Task { [weak item] in
            do {
                _ = try await stream.completedFile()
                self.cutSongs.cameWhole()
            } catch {
                // Hardly begun, the item fails by itself (see `itemStatusChanged`).
                guard let item, self.opusPlayback?.item === item, self.player.currentItem === item,
                      let videoId = track.videoId, stream.decodedSeconds >= 2 else { return }
                _ = self.noteOpusFallback(String(localized: "non riuscito (\(error.localizedDescription))"))
                // Already out of music, it doesn't end: at once.
                if self.isStarved { return self.playAAC(insteadOf: item, track: track) }
                guard let copy = await self.copy(of: track, videoId: videoId, quality: Preferences.streamingQuality),
                      self.opusPlayback?.item === item, self.player.currentItem === item else { return }
                self.offerLocal(copy.url, label: "\(copy.label) · " + String(localized: "Opus non riuscito"), track: track)
            }
        }
    }

    /// An Opus stream failed (the network, or its decoding): AAC carries on from where the song
    /// is, and says so. The only time a song changes format while it plays.
    private func playAAC(insteadOf item: AVPlayerItem, track: Track) {
        guard let opus = opusPlayback, opus.item === item, let videoId = track.videoId else { return }
        let reason = opus.stream.failure?.localizedDescription ?? item.error?.localizedDescription ?? ""
        // Out of music, AVPlayer's time goes on for a couple of seconds before it says it waits.
        let place = min(player.currentTime().seconds, opus.stream.decodedSeconds)
        opus.stream.cancel()
        opusPlayback = nil
        _ = noteOpusFallback(String(localized: "non riuscito (\(reason))"))
        if let local = localFile, local.trackID == track.id {
            // Made ready since the stream gave up (see `follow(opus:item:track:)`).
            localFile = nil
            return switchItem(to: AVPlayerItem(url: local.url), label: local.label, track: track, at: place)
        }
        let generation = requests.loadGeneration
        retryTask?.cancel()
        retryTask = Task {
            let stream = try? await StreamResolver.shared.stream(for: videoId, quality: .high)
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.player.currentItem === item else { return }
            guard let stream else { return self.fail(reason) }
            self.startupMetrics.fellBack(generation)
            self.switchItem(to: AVPlayerItem(url: stream.url),
                            label: "\(stream.label) · " + String(localized: "Opus non riuscito"), track: track, at: place)
        }
    }

    /// Downloaded or cached file when there is one; otherwise the best stream AVPlayer plays as it is,
    /// which starts at once and plays to the end. The local copy (and Opus) made meanwhile serve
    /// seeks and the next listen.
    private func stream(for track: Track) async throws -> (url: URL, label: String) {
        if track.isLocal {
            // The user's own song: its file, on the device and readable (its folder opened again if it had
            // closed, a file in iCloud or a cloud app brought down). Never YouTube: it isn't a YouTube song.
            let file = try await LocalMusic.shared.playableFile(for: track)
            let kind = file.pathExtension.uppercased()
            return (file, "\(kind.isEmpty ? "Audio" : kind) · offline")
        }
        // "Audio spaziale Seaglass": the song's five-channel file, when made before.
        if let spatial = readySpatialFile(for: track) {
            return (spatial, SpatialRenderer.label)
        }
        if let local = Storage.localAudio(for: track) {
            return (local, "\(DownloadManager.formatLabel(for: track) ?? "AAC") · offline")
        }
        guard let videoId = track.videoId else { throw PlayerError.unavailable }
        if let cached = OpusPipeline.cachedFile(videoId: videoId) { return cached }
        // Usually already resolved by StreamPrewarmer while the song was on screen.
        let stream = try await StreamResolver.shared.nativeStream(for: videoId, quality: Preferences.streamingQuality)
        return (stream.url, stream.label)
    }

    /// A local copy of the plain stream (Dolby, AAC 256 or AAC 128/48): quick to fetch,
    /// so the song can seek and crossfade early.
    nonisolated static func prepareCopy(videoId: String, quality: AudioQuality) async throws -> (url: URL, label: String) {
        try Task.checkCancellation()
        var quality = quality
        var stream = try await StreamResolver.shared.stream(for: videoId, quality: quality)
        try Task.checkCancellation()
        if stream.format == .opus {
            quality = quality == .medium ? .low : .high
            stream = try await StreamResolver.shared.stream(for: videoId, quality: quality)
        }
        try Task.checkCancellation()
        do {
            return (try await OpusPipeline.shared.localCopy(videoId: videoId, stream: stream), stream.label)
        } catch let error as URLError where error.code == .badServerResponse {
            // The link may serve only the first part of the song (see `StreamAddress`): once more, by another. The
            // copy is there then when the player, reading the same link, runs out of music.
            try Task.checkCancellation()
            stream = try await StreamResolver.shared.renewedStream(for: videoId, quality: quality)
            guard stream.format != .opus else { throw PlayerError.unavailable }
            return (try await OpusPipeline.shared.localCopy(videoId: videoId, stream: stream), stream.label)
        }
    }

    /// The playing song's copy (`prepareCopy`), or nil. YouTube refusing the rest of the song is remembered, for when
    /// its music runs out, which may have happened already.
    private func copy(of track: Track, videoId: String, quality: AudioQuality) async -> (url: URL, label: String)? {
        let reloaded = stallReloaded == track.id
        do {
            let copy = try await Self.prepareCopy(videoId: videoId, quality: quality)
            cutSongs.cameWhole()
            return copy
        } catch {
            if (error as? URLError)?.code == .badServerResponse, !Task.isCancelled, current?.id == track.id {
                cutSong = (track.id, reloaded)
                watchStall(player.timeControlStatus, player: player)
            }
            return nil
        }
    }

    /// YouTube sends only the beginning of the playing song. The next one follows, unless every song is so.
    private func giveUpCut(_ track: Track, on watched: AVPlayer) {
        cutSongs.gaveUp()
        let time = Date.now.formatted(date: .omitted, time: .standard)
        UserDefaults.standard.set("\(time) · \(track.title) · \(Int(progress.currentTime)) s · ×\(cutSongs.inARow)", forKey: Preferences.lastCutSong)
        // Out of the player: "play" then asks for the song anew, from there.
        watched.pause()
        watched.replaceCurrentItem(with: nil)
        fail((cutSongs.isEverySong ? PlayerError.everySongCut : .cut).localizedDescription, goesOn: !cutSongs.isEverySong)
    }

    /// The decoded Opus file for the top qualities, when YouTube's best stream is Opus. Nil otherwise.
    nonisolated static func prepareOpus(videoId: String, quality: AudioQuality,
                                        duration: TimeInterval?) async -> (url: URL, label: String)? {
        guard !Task.isCancelled, EnergyPolicy.current.allowsAudioConversion,
              quality.usesOpus, (duration ?? 0) <= Preferences.opusLengthLimit,
              let stream = try? await StreamResolver.shared.stream(for: videoId, quality: quality),
              !Task.isCancelled, EnergyPolicy.current.allowsAudioConversion,
              stream.format == .opus else { return nil }
        do {
            let file = try await OpusPipeline.shared.playableFile(videoId: videoId, stream: stream)
            UserDefaults.standard.removeObject(forKey: Preferences.opusLastError)
            return (file, stream.label)
        } catch is CancellationError {
            return nil
        } catch OpusError.energyBudget {
            return nil
        } catch {
            // Shown in Settings, to understand why Opus isn't used.
            UserDefaults.standard.set(error.localizedDescription, forKey: Preferences.opusLastError)
            return nil
        }
    }

    /// A local file of the playing song is ready. It waits for a seek (see `seek`), unless the
    /// user already seeked in the stream: then it takes over at once, where seeking is reliable.
    /// Not while karaoke stems are playing.
    private func offerLocal(_ url: URL, label: String, track: Track) {
        guard current?.id == track.id, let item = player.currentItem,
              (item.asset as? AVURLAsset)?.url != url, !isPlayingStems, !isPlayingSpatial else { return }
        // With Tempo a stream can stall for good (faster than the song, it outruns YouTube, which
        // sends it at about its own speed): the file, which plays at any speed, takes over at once,
        // as it does after a seek, or when the stream has run out.
        if requestedSeek != nil || (!isInRoom && songTempo != 0) || isStarved {
            localFile = nil
            switchItem(to: AVPlayerItem(url: url), label: label, track: track)
        } else {
            localFile = (track.id, url, label)
        }
    }

    /// Out of music: AVPlayer waits for the song's stream with nothing left to play.
    private var isStarved: Bool {
        guard let item = player.currentItem else { return false }
        return player.timeControlStatus == .waitingToPlayAtSpecifiedRate && item.status == .readyToPlay && item.isPlaybackBufferEmpty
    }

    /// Swaps the current item (local copy, karaoke stems, or back to the original) at the same position.
    private func switchItem(to newItem: AVPlayerItem, label: String, track: Track, at time: TimeInterval? = nil) {
        guard current?.id == track.id, player.currentItem != nil || onEngine else { return }
        var position = time ?? (onEngine ? engine?.time ?? 0 : player.currentTime().seconds - itemOffset)
        if let requested = requestedSeek {
            position = requested.position(at: ProcessInfo.processInfo.systemUptime)
        }
        requestedSeek = nil
        if let opus = opusPlayback, opus.item === player.currentItem {
            // Stems or AAC take over: the stream still finishes the song's decoded file.
            let stream = opus.stream
            opusPlayback = nil
            Task { _ = try? await stream.completedFile() }
        }
        // The new item holds the song from its start.
        mixItem = nil
        itemOffset = 0
        let wasPlaying = onEngine ? engine?.state == .playing : player.timeControlStatus != .paused
        // Something only AVPlayer plays (the five-channel remix): the song's stream still finishes its file.
        leaveEngine(keepingStream: true)
        newItem.allowedAudioSpatializationFormats = Self.spatializationFormats
        newItem.audioTimePitchAlgorithm = pitchAlgorithm
        // The same song from another file (its local copy, the karaoke's stems) keeps the speed a live
        // mix brought it in at.
        if let live = liveSpeed, live.item === player.currentItem { liveSpeed = (newItem, live.rate) }
        itemStatus = newItem.publisher(for: \.status)
            .receive(on: DispatchQueue.main)
            .sink { [weak newItem] status in
                guard let newItem else { return }
                self.itemStatusChanged(status, item: newItem, track: track)
            }
        player.replaceCurrentItem(with: newItem)
        takenOver = position.isFinite && position > 0.5 ? (newItem, position) : nil
        if position.isFinite, position > 0.5 {
            player.seek(to: CMTime(seconds: position, preferredTimescale: 600),
                        toleranceBefore: .zero, toleranceAfter: .zero)
        }
        if wasPlaying || playWhenReady { player.play() }
        streamInfo = label
        // Karaoke stems carry their own mix of vocal and instrumental volumes (and the equalizer).
        if !(newItem.asset is AVMutableComposition) { applyAudioEffects(to: newItem, track: track) }
        // The mix into the next song is made from the audio that plays (see `outgoingFile`):
        // another file of the song needs a mix of its own.
        if let autoMix, autoMix.trackID == track.id, (newItem.asset as? AVURLAsset)?.url != autoMix.outgoingFile {
            resetAutoMix()
            prepareAutoMix()
        }
    }

    /// "Volume uniforme" and the equalizer, through the item's audio mix, so the player's own
    /// volume stays free for crossfades. "Volume uniforme" lowers songs louder than YouTube's
    /// reference level.
    private func applyAudioEffects(to item: AVPlayerItem, track: Track) {
        Task {
            let effects = await self.audioMix(for: item, track: track)
            guard self.player.currentItem === item else { return }
            item.audioMix = effects.mix
            self.noteEffects(effects, of: item, track: track)
        }
    }

    /// Normalization and the optional equalizer on the original song. The handover uses the
    /// player's volume, as in 1.15, so AutoMix does not add an audio-processing tap on its own.
    private func audioMix(for item: AVPlayerItem, track: Track) async -> (mix: AVAudioMix?, gain: Float, fader: HandoverFader?, segue: SegueStage?) {
        let gain = await volumeGain(for: track)
        // With AutoMix, a stage for its live transitions out of this song (idle until one is armed).
        let stage = mixesTransitions && !track.isPodcastEpisode && liveMixActive ? SegueStage() : nil
        let effects = await AudioEffects.mix(for: item, gain: gain, segue: stage)
        // The gain the item really plays with: none without an audio mix (its tracks couldn't be read).
        // AutoMix makes its mix at this gain, so that it takes over at the level that is heard.
        return (effects.mix, effects.mix == nil ? 1 : gain, effects.fader, effects.segue)
    }

    /// Keeps what the current item now plays with. A mix into the next song made at another gain
    /// would be louder or quieter than the song where it takes over: it is made again.
    private func noteEffects(_ effects: (mix: AVAudioMix?, gain: Float, fader: HandoverFader?, segue: SegueStage?),
                             of item: AVPlayerItem, track: Track) {
        itemEffects = (item, effects.gain, effects.fader, effects.segue)
        if let autoMix, autoMix.trackID == track.id, autoMix.outgoingGain != effects.gain {
            resetAutoMix()
            prepareAutoMix()
        }
        // A live mix planned on the item's earlier audio processing (the equalizer turned on or off):
        // planned again on the new one.
        if let planned = seguePlanned, planned.trackID == track.id, planned.outgoingStage !== effects.segue {
            resetAutoMix()
            prepareAutoMix()
        }
    }

    /// The "Volume uniforme" gain the current item plays with, once its audio mix is on.
    private var playingGain: Float? {
        if onEngine { return engine?.gain }
        guard let itemEffects, itemEffects.item === player.currentItem else { return nil }
        return itemEffects.gain
    }

    /// The "Volume uniforme" gain of a song (1 with it off).
    private func volumeGain(for track: Track) async -> Float {
        // The user's own songs play as they are (their loudness isn't YouTube's to tell).
        guard Preferences.normalizesVolume, let videoId = track.videoId, !track.isLocal else { return 1 }
        return Preferences.volumeLevelSetting.gain(forDecibels: await Loudness.shared.decibels(for: videoId))
    }

    /// Starts the item once its mix ("Volume uniforme", equalizer) is on: putting a mix on an item
    /// that already plays is heard as a gap. The mix is nearly always ready at once (the loudness
    /// comes with the audio links); if it takes longer than `limit`, the song starts and the mix follows.
    private func startWithEffects(_ item: AVPlayerItem, track: Track, limit: Duration = .milliseconds(600)) {
        let generation = requests.loadGeneration
        var started = false
        let start = {
            guard !started, self.requests.isCurrentLoad(generation), self.player.currentItem === item,
                  self.playWhenReady else { return }
            started = true
            self.activateSession()
            // Start as soon as the first audio arrives instead of waiting for a "safe" buffer;
            // later stalls are still handled by AVPlayer's normal waiting.
            self.player.playImmediately(atRate: self.playbackRate)
        }
        Task {
            let effects = await self.audioMix(for: item, track: track)
            guard self.player.currentItem === item else { return }
            item.audioMix = effects.mix
            self.noteEffects(effects, of: item, track: track)
            start()
        }
        Task {
            try? await Task.sleep(for: limit)
            start()
        }
    }

    /// Applies the "Volume uniforme" and equalizer settings to the song that is playing.
    func applyAudioEffectsPreference() {
        if onEngine, let track = current {
            Task { self.applyGain(await self.volumeGain(for: track), to: track) }
            return
        }
        guard let item = player.currentItem, let track = current else { return }
        // An AutoMix item has its own mix of two parts: the change applies from the next song.
        if mixItem?.item === item { return }
        if isPlayingStems {
            updateKaraokeMix()
        } else {
            applyAudioEffects(to: item, track: track)
        }
    }

    private func start(url: URL, track: Track, isRetry: Bool = false) {
        let item = AVPlayerItem(url: url)
        item.allowedAudioSpatializationFormats = Self.spatializationFormats
        player.replaceCurrentItem(with: item)
        begin(item, track: track, isRetry: isRetry)
    }

    /// Plays a player prepared in advance (see `PreparedPlayback`): its item already has audio
    /// buffered, so the song starts almost at once. It takes the place of the current, idle player.
    private func start(adopting prepared: AVPlayer, track: Track) {
        guard let item = prepared.currentItem else { return }
        // It buffered only a couple of seconds while waiting; playing, AVPlayer decides again.
        item.preferredForwardBufferDuration = 0
        player.pause()
        player.replaceCurrentItem(with: nil)
        player = prepared
        attach(prepared)
        begin(item, track: track, isRetry: false)
    }

    /// Everything once the song's item is on the player. Work that downloads or decodes waits
    /// for the first note (see `startDeferredPreparation`). An AutoMix transition has already
    /// started the song, with its volume and mix (`alreadyStarted`).
    private func begin(_ item: AVPlayerItem, track: Track, isRetry: Bool, alreadyStarted: Bool = false) {
        itemStatus = item.publisher(for: \.status)
            .receive(on: DispatchQueue.main)
            .sink { [weak item] status in
                guard let item else { return }
                self.itemStatusChanged(status, item: item, track: track)
            }

        // Before `play()`, which starts at the player's default rate (a prepared player may already play).
        if !alreadyStarted { item.audioTimePitchAlgorithm = pitchAlgorithm }
        applyRate()
        if !alreadyStarted {
            if pendingFadeIn != nil {
                // Crossfading in: stay silent until the song really plays (see `startPendingFades`).
                PlaybackVolume.shared.setLevel(0, for: player)
            } else if !isRetry {
                fadeInTask?.cancel()
                PlaybackVolume.shared.setLevel(1, for: player)
            }
            if playWhenReady {
                startWithEffects(item, track: track)
            } else {
                applyAudioEffects(to: item, track: track)
            }
        }
        deferredPreparation = (requests.loadGeneration, track)
        guard !isRetry else { return }
        noteStart(of: track)
    }

    /// What goes with a song that starts, whatever plays it: the scrobble, the history, the lyrics.
    private func noteStart(of track: Track) {
        if rejoining {
            // The same listen, going on on the other engine.
            rejoining = false
            if track.isPodcastEpisode { lyrics = .unavailable } else { loadLyrics(for: track) }
        } else if track.isPodcastEpisode {
            beginEpisode(track)
        } else {
            scrobbler.begin(track)
            // A song started at a saved position (a restored session, "Riprendi") goes on with its play.
            ListeningLog.shared.start(track, resuming: pendingStartTime != nil)
            Library.shared.recordPlay(track)
            loadLyrics(for: track)
        }
        updateNowPlayingInfo()
    }

    /// An episode starts: no scrobble, history, recommendations or lyrics. It goes first in
    /// "Continua ad ascoltare", and its exact length is asked for (the lists round it to the minute,
    /// and the player would take that as the end).
    private func beginEpisode(_ track: Track) {
        scrobbler.stop()
        ListeningLog.shared.close()
        lyricsTask?.cancel()
        LyricsTranslator.shared.show([])
        lyrics = .unavailable
        if let episode = PodcastLibrary.shared.episode(track.videoId) { PodcastLibrary.shared.played(episode) }
        guard track.duration == nil, let videoId = track.videoId else { return }
        Task {
            guard let length = try? await InnerTube.shared.episodeLength(videoId) else { return }
            self.noteLength(length, of: videoId)
        }
    }

    /// An episode's exact length, once known: for the scrubber, the lock screen and its progress.
    private func noteLength(_ length: TimeInterval, of videoId: String) {
        PodcastLibrary.shared.noteLength(length, of: videoId)
        for position in queue.indices where queue[position].videoId == videoId {
            queue[position].duration = length
        }
        guard current?.videoId == videoId else { return }
        progress.duration = length
        updateNowPlayingInfo()
    }

    /// Runs once the song is audible: its local copy (and Opus), the next song, karaoke and the
    /// prepared player, which would otherwise compete with the stream's first seconds.
    private func startDeferredPreparation() {
        guard let pending = deferredPreparation, requests.isCurrentLoad(pending.generation),
              current?.id == pending.track.id, !liveMixBringingIn else { return }
        deferredPreparation = nil
        prepareCurrentAudio(for: pending.track)
        prefetchNext()
        // Karaoke stays on from song to song, preparing the current one (Seaglass's engine may already play
        // its parts, separated during the song before: see `prepareNextParts`).
        if karaokeMode != .off, !isPlayingStems { startKaraoke() }
        startSeaglassSpatial()
        PreparedPlayback.shared.resumeAfterStartup()
        offerUpcoming()
    }

    /// Prepare the requested song only. Upcoming songs never run the Opus decoder.
    private func prepareCurrentAudio(for track: Track) {
        upgradeTask?.cancel()
        guard playWhenReady, !isPlayingStems, !isPlayingSpatial, !track.isLocal, Storage.localAudio(for: track) == nil,
              let videoId = track.videoId, let asset = player.currentItem?.asset as? AVURLAsset else { return }
        // An Opus stream becomes the song's decoded file by itself.
        guard asset.url.scheme != OpusStream.scheme else { return }
        let quality = Preferences.streamingQuality
        let isStreaming = !asset.url.isFileURL
        let canConvert = !Self.isInBackground && EnergyPolicy.current.allowsAudioConversion
        guard isStreaming || (quality.usesOpus && canConvert) else { return }
        let generation = requests.loadGeneration
        upgradeTask = Task {
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.playWhenReady else { return }
            if isStreaming, let copy = await self.copy(of: track, videoId: videoId, quality: quality),
               !Task.isCancelled, self.requests.isCurrentLoad(generation), self.playWhenReady {
                self.offerLocal(copy.url, label: copy.label, track: track)
            }
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.playWhenReady,
                  !Self.isInBackground, self.cutSong?.reloaded != true,
                  quality.usesOpus, EnergyPolicy.current.allowsAudioConversion else { return }
            // Decoded Opus plays from the next listen, or from the next seek.
            if let opus = await Self.prepareOpus(videoId: videoId, quality: quality, duration: track.duration),
               !Task.isCancelled, self.requests.isCurrentLoad(generation), self.playWhenReady {
                self.offerLocal(opus.url, label: opus.label, track: track)
            }
        }
    }

    /// In the background as an iPhone counts it, where work beyond the music itself waits. A Mac
    /// keeps working with its window closed or minimised, as Apple Music does: it isn't asleep.
    static var isInBackground: Bool {
        !ProcessInfo.processInfo.isMacCatalystApp && UIApplication.shared.applicationState == .background
    }

    private func stopPreparationWork() {
        upgradeTask?.cancel()
        prefetchTask?.cancel()
        crossfadeCopyTask?.cancel()
        crossfadeCopyAsked = nil
        lyricsPrefetchTask?.cancel()
        karaokeTask?.cancel()
        stopNextParts()
        let waited = stopSurroundWork()
        StemSeparator.focus(on: [])
        if case .preparing = karaokeStatus { karaokeStatus = .idle }
        if waited { prepareAutoMix() }
    }

    private func applyEnergyBudget() {
        let budget = EnergyPolicy.current
        if !budget.allowsSpeculativeWork {
            prefetchTask?.cancel()
            lyricsPrefetchTask?.cancel()
        }
        if !budget.allowsAudioConversion { upgradeTask?.cancel() }
        if !budget.allowsKaraoke {
            karaokeTask?.cancel()
            stopNextParts()
            let waited = stopSurroundWork()
            defer { if waited { prepareAutoMix() } }
            StemSeparator.focus(on: [])
            StemSeparator.releaseEngine()
            if case .preparing = karaokeStatus {
                karaokeStatus = .failed(KaraokeError.energyLimited.localizedDescription)
            }
        }
    }

    private func itemStatusChanged(_ status: AVPlayerItem.Status, item: AVPlayerItem, track: Track) {
        guard recognitionAudio == nil, item === player.currentItem else { return }
        switch status {
        case .readyToPlay:
            isLoading = false
            failuresInARow = 0
            startupMetrics.itemReady(requests.loadGeneration)
            if let start = pendingStartTime {
                pendingStartTime = nil
                seekHere(to: start)
                if start > 0.5 { takenOver = (item, start) }
            }
            updateNowPlayingInfo()
        case .failed:
            if opusPlayback?.item === item { return playAAC(insteadOf: item, track: track) }
            let message = player.currentItem?.error?.localizedDescription
                ?? PlayerError.unavailable.localizedDescription
            if track.isLocal {
                // The user's own song that AVPlayer won't open: decode it here, in this app, which holds the
                // access to the file, and play the copy. Audio only: no video, no cover is needed.
                let detail = Self.describe(item.error)
                guard !retriedCurrentItem, let file = Storage.localAudio(for: track), let id = track.videoId else {
                    return fail(detail.isEmpty ? message : "\(message) [\(detail)]")
                }
                retriedCurrentItem = true
                let generation = requests.loadGeneration
                retryTask?.cancel()
                retryTask = Task {
                    let copy = await LocalPlayable.copy(of: file, key: id, in: Storage.localPlayable)
                    guard !Task.isCancelled, self.requests.isCurrentLoad(generation),
                          self.player.currentItem === item else { return }
                    if let copy {
                        self.streamInfo = "PCM · offline"
                        self.start(url: copy, track: track, isRetry: true)
                    } else {
                        self.fail(detail.isEmpty ? message : "\(message) [\(detail)]")
                    }
                }
                return
            }
            guard !retriedCurrentItem, let videoId = track.videoId, Storage.localAudio(for: track) == nil else {
                return fail(message)
            }
            // Stream URLs expire after a few hours: fetch a fresh one once before giving up.
            retriedCurrentItem = true
            // A song that was playing goes on from where it was, not from its start.
            let place = takenOver?.item === item ? takenOver?.at : progress.currentTime > 1 ? progress.currentTime : nil
            takenOver = nil
            let generation = requests.loadGeneration
            retryTask?.cancel()
            retryTask = Task {
                // Retry with plain AAC: the most reliable rendition.
                PreparedPlayback.shared.invalidate(videoId)
                await StreamResolver.shared.invalidate(videoId)
                let stream = try? await StreamResolver.shared.stream(for: videoId, quality: .high)
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation),
                      self.player.currentItem === item else { return }
                if let stream {
                    self.streamInfo = stream.label
                    if let place { self.pendingStartTime = place }
                    self.start(url: stream.url, track: track, isRetry: true)
                } else {
                    self.fail(message)
                }
            }
        default:
            break
        }
    }

    /// An error as a few technical numbers ("AVFoundationErrorDomain -11828 › NSOSStatusErrorDomain -12847"),
    /// for a message that says why a file wouldn't open (not translated: it is for a report).
    private static func describe(_ error: Error?) -> String {
        guard let error else { return "" }
        let ns = error as NSError
        var parts = ["\(ns.domain) \(ns.code)"]
        if let underlying = ns.userInfo[NSUnderlyingErrorKey] as? NSError { parts.append("\(underlying.domain) \(underlying.code)") }
        return parts.joined(separator: " › ")
    }

    private func fail(_ message: String, goesOn: Bool = true) {
        isLoading = false
        if engine != nil, player.currentItem == nil, !onEngine { isPlaying = false }
        errorMessage = message
        failuresInARow += 1
        let failedIndex = index
        let generation = requests.loadGeneration
        // Skip unplayable songs, but don't spin through a whole broken queue. In someone else's room the song
        // is only missed here: the others are listening to it.
        guard goesOn, failuresInARow < 3, index + 1 < queue.count, !ListenTogether.shared.follows else { return }
        Task {
            try? await Task.sleep(for: .seconds(1.5))
            guard self.requests.isCurrentLoad(generation), self.index == failedIndex,
                  self.errorMessage == message else { return }
            self.index += 1
            self.loadCurrent(reason: .automatic)
        }
    }

    private func advance(reason: StartupReason = .automatic) {
        guard recognitionAudio == nil else { return }
        advanceTask?.cancel()
        if index + 1 < queue.count {
            index += 1
            loadCurrent(reason: reason)
        } else if repeatMode == .all, !queue.isEmpty {
            index = 0
            loadCurrent(reason: reason)
        } else {
            let generation = requests.loadGeneration
            advanceTask = Task {
                // After an episode the queue simply ends: no radio of songs.
                if self.autoRadio, self.current?.isPodcastEpisode != true, !ListenTogether.shared.follows { await self.extendQueue() }
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation) else { return }
                if self.index + 1 < self.queue.count {
                    self.index += 1
                    self.loadCurrent(reason: reason)
                } else {
                    self.player.pause()
                    self.engine?.pause()
                    // (A room has to know that nothing plays any more.)
                    if self.isInRoom { self.playWhenReady = false }
                    self.seekHere(to: 0)
                }
            }
        }
    }

    private func itemFinished() {
        guard recognitionAudio == nil, !finishedCurrent else { return }
        finishedCurrent = true
        if current?.isLocal != true { cutSongs.cameWhole() }
        if let track = current, track.isPodcastEpisode, let videoId = track.videoId {
            PodcastLibrary.shared.setFinished(true, videoId)
        }
        if sleepTimer == .endOfTrack {
            sleepTimer = .off
            pauseHere()
            return
        }
        guard repeatMode == .one, let track = current else { return advance() }
        seekHere(to: 0)
        scrobbler.begin(track)
        // Played again: another listen (until 1.37.0 the repeats added to the first one).
        ListeningLog.shared.start(track)
        if onEngine { engine?.play() } else { player.play() }
    }

    // MARK: Crossfade

    private var canCrossfade: Bool {
        nextIndex != nil && repeatMode != .one && sleepTimer != .endOfTrack && playWhenReady
            && !involvesEpisode && (isInRoom || songTempo == 0 || onEngine)
    }

    /// An episode playing or next: no crossfade, no AutoMix (talk isn't mixed into music).
    private var involvesEpisode: Bool {
        current?.isPodcastEpisode == true || nextTrack?.isPodcastEpisode == true
    }

    /// Starts loading the next song on a fresh player. The fades begin once it actually plays,
    /// so a slow start never leaves a gap of silence.
    private func beginCrossfade(remaining: TimeInterval, length: TimeInterval) {
        finishedCurrent = true
        outgoingPlayer = player
        outgoingLength = length
        fadeOutTask?.cancel()
        fadeOutTask = nil
        let incoming = AVPlayer()
        player = incoming
        attach(incoming)
        pendingFadeIn = min(remaining, plainCrossfadeSeconds)
        index += 1
        loadCurrent(crossfading: true)
    }

    /// Called when the new song starts playing: fades it in and the previous one out over
    /// whatever is left of the previous song.
    private func startPendingFades() {
        // An AutoMix mix has its own volumes.
        guard !mixHandover else { return }
        // What's left of the song, in real time at the tempo it plays.
        let left = outgoingPlayer.map { max(0.5, (outgoingLength - $0.currentTime().seconds) / Double(max(0.5, $0.rate))) }
        if let fadeIn = pendingFadeIn {
            if LaunchScene.isActive { print(String(format: "crossfade: %.2f s heard", left ?? 0)) }
            pendingFadeIn = nil
            let target = player
            fadeInTask?.cancel()
            fadeInTask = Task { await Self.fade(target, in: true, over: min(fadeIn, left ?? fadeIn)) }
        }
        if let outgoing = outgoingPlayer, fadeOutTask == nil, let left {
            fadeOutTask = Task {
                await Self.fade(outgoing, in: false, over: left)
                guard !Task.isCancelled else { return }
                self.endCrossfade(interrupted: false)
            }
        }
    }

    /// Stops the song fading out. At the natural end of the fade the new song keeps fading in;
    /// when the user skips or pauses, the new song jumps to full volume.
    private func endCrossfade(interrupted: Bool = true) {
        fadeOutTask?.cancel()
        fadeOutTask = nil
        mixHandover = false
        // A live mix stopped halfway (a pause, a seek, a skip): the song coming in plays on plainly.
        if interrupted, let session = segueSession, session.phase == .mixing { session.releaseIncoming() }
        guard let outgoing = outgoingPlayer else { return }
        outgoing.pause()
        outgoing.replaceCurrentItem(with: nil)
        outgoingPlayer = nil
        outgoingOpus?.cancel()
        outgoingOpus = nil
        if interrupted {
            fadeInTask?.cancel()
            pendingFadeIn = nil
            PlaybackVolume.shared.setLevel(1, for: player)
        }
        isPlaying = player.timeControlStatus != .paused
    }

    /// Equal-power fade, so the overall loudness stays steady while two songs overlap. By the clock: counted
    /// in steps, each a little late, a long one outlasted the song it faded out.
    private static func fade(_ target: AVPlayer, in fadingIn: Bool, over duration: TimeInterval) async {
        let start = PlaybackVolume.shared.level(of: target)
        let began = ProcessInfo.processInfo.systemUptime
        var progress: Float = 0
        while progress < 1 {
            try? await Task.sleep(for: .milliseconds(40))
            if Task.isCancelled { return }
            progress = Float(min(1, (ProcessInfo.processInfo.systemUptime - began) / max(0.04, duration)))
            PlaybackVolume.shared.setLevel(fadingIn ? sin(progress * .pi / 2) : start * cos(progress * .pi / 2),
                                           for: target)
        }
    }

    /// How long before its moment a crossfade asks for the next song, which takes that long to be heard from a
    /// file on the device.
    private static let crossfadeLead = 0.5

    /// The next song's audio on the device by the time a plain crossfade begins. Asked for only then, over the
    /// network, it came in seconds later, and the two overlapped for that much less than the seconds chosen.
    /// It is the copy the song then plays from: nothing is downloaded twice.
    private func prepareCrossfade(into next: Track) {
        guard crossfadeCopyAsked != next.id, let videoId = next.videoId, !next.isLocal,
              (next.duration ?? 0) <= AutoMixLibrary.lengthLimit else { return }
        crossfadeCopyAsked = next.id
        crossfadeCopyTask?.cancel()
        crossfadeCopyTask = Task {
            async let file = self.analysisFile(for: next, videoId: videoId)
            // Its volume too, which a song's start waits for.
            async let gain = self.volumeGain(for: next)
            _ = await (file, gain)
        }
    }

    // MARK: AutoMix

    /// The Mix of the playlist playing, when it is on: its transitions play, whatever the setting.
    private var playlistMix: PlaylistMix? {
        guard !isInRoom, let id = playlistContext, let mix = Library.shared.playlist(id)?.mix, mix.enabled,
              AccountService.shared.unlocks(.playlistMix) else { return nil }
        return mix
    }

    /// The transitions that play: the setting, with a crossfade instead of AutoMix where AutoMix
    /// needs Premium and there is none.
    private var transitionSetting: SongTransition {
        if isInRoom && !usesHostTransitions { return .off }
        // Modalità serata is AutoMix pushed further: on, the transitions are AutoMix's whatever the setting.
        return TransitionRules.playing(chosen: Preferences.songTransitionSetting, partyOn: partyActive,
                                autoMixUnlocked: AccountService.shared.unlocks(.autoMix))
    }

    /// The playlist playing has its Mix on, which plays whatever is chosen in "Transizioni" (which says so).
    var playsPlaylistMix: Bool { playlistMix != nil }

    /// "Transizioni" chosen in the settings: what is chosen plays, from this song on. Modalità serata, left on,
    /// would go on mixing with AutoMix: it goes off with any other choice.
    func chooseTransition(_ value: SongTransition) {
        let defaults = UserDefaults.standard
        defaults.set(value.rawValue, forKey: Preferences.songTransition)
        if value == .crossfade, Preferences.crossfadeSeconds < 1 {
            defaults.set(Preferences.defaultCrossfade, forKey: Preferences.crossfade)
        }
        if defaults.bool(forKey: PartyMode.onKey), !TransitionRules.partyStaysOn(choosing: value) {
            // (Plans the next transition again too.)
            PartySession.shared.setOn(false)
        } else {
            applyTransitionPreference()
        }
    }

    /// AutoMix (the setting) or a playlist's Mix makes the transitions.
    /// With the tempo fader away from 0, the songs follow each other without AutoMix or crossfade:
    /// the tempo is the listener's, as in a DJ app when the fader is ridden by hand. Not on Seaglass's
    /// engine, which plays the songs already mixed faster or slower.
    private var mixesTransitions: Bool {
        (transitionSetting == .autoMix || playlistMix != nil) && (isInRoom || songTempo == 0 || onEngine)
    }

    /// Modalità serata applies: turned on, and AutoMix unlocked (it is AutoMix pushed further), and not in a room.
    var partyActive: Bool { !isInRoom && UserDefaults.standard.bool(forKey: PartyMode.onKey) && AccountService.shared.unlocks(.autoMix) }

    /// AutoMix's live transitions: the setting, or always while Modalità serata is on (its moments are
    /// the live mix's).
    private var liveMixActive: Bool { Preferences.liveMixEnabled || partyActive }

    /// Seconds of plain crossfade at the end of a song: the setting's with "Dissolvenza incrociata";
    /// with AutoMix, a short one while no plan is ready.
    /// Where the playing song's transition will happen, for the progress bar: the live mix planned
    /// (or armed), the prepared mix, or the crossfade at its end; none when the song just ends, or
    /// the mark is turned off.
    private func transitionMark(length: TimeInterval) -> TransitionMark? {
        guard Preferences.showsTransitionMark, length > 0, let current else { return nil }
        // A rendered Segue under way: its window, in the song it brings in (the item's time less its offset).
        if let mix = mixItem, player.currentItem === mix.item, let window = mix.window,
           progress.currentTime + itemOffset < window.end + 1 {
            return TransitionMark(start: window.start - itemOffset, end: window.end - itemOffset, beat: window.beat)
        }
        if let window = engineSong?.mix?.window, progress.currentTime < window.end + 1 { return window }
        // The live mix under way, in the song it brought in (its start): the cover pulses through it.
        if let session = segueSession, session.next.id == current.id, session.phase == .mixing {
            let plan = session.plan
            return TransitionMark(start: plan.incomingStart, end: plan.incomingTime(atOutgoing: plan.outgoingEnd),
                                  beat: plan.tempo.map { 60 / max(40, $0) * plan.rate })
        }
        guard let next = nextTrack else { return nil }
        if let session = segueSession, session.outgoingTrackID == current.id,
           [.preparing, .ready, .running].contains(session.phase) {
            return TransitionMark(start: session.plan.outgoingStart, end: session.plan.outgoingEnd,
                                  beat: session.plan.tempo.map { 60 / max(40, $0) })
        }
        if let planned = seguePlanned, planned.trackID == current.id {
            return TransitionMark(start: planned.plan.outgoingStart, end: planned.plan.outgoingEnd,
                                  beat: planned.plan.tempo.map { 60 / max(40, $0) })
        }
        if let planned = plannedTransition() { return planned.mark }
        if segueNormalPair == "\(current.id)>\(next.id)" || next.id == current.id { return nil }
        // The crossfade's seconds are the listener's: at another tempo, more or less of the song.
        let crossfade = plainCrossfadeSeconds * (onEngine ? Double(playbackRate) : 1)
        guard crossfade > 0, canCrossfade, length > crossfade * 3 else { return nil }
        return TransitionMark(start: length - crossfade, end: length)
    }

    private var plainCrossfadeSeconds: Double {
        TransitionRules.crossfade(playing: transitionSetting, seconds: Preferences.crossfadeSeconds,
                                  playlistMix: playlistMix != nil)
    }

    /// Applies a change of "Transizioni tra brani".
    func applyTransitionPreference() {
        resetAutoMix()
        prepareAutoMix()
    }

    /// Plans and renders AutoMix's mix into the next song, whatever the two songs are: both songs'
    /// files are analysed (the next song's is the copy it then plays from, so nothing is downloaded
    /// twice), `TransitionPlanner` picks the mix and `AutoMixRenderer` builds it into a file, which
    /// takes over from the playing song at the plan's handover. Until it is ready the song ends with
    /// a short plain crossfade.
    private func prepareAutoMix() {
        // While a live mix brings the playing song in, the next transition waits (see
        // `segueFinished`): its analysis and the vocal model would compete with two players, one of
        // them time-stretched, for the processor.
        if liveMixBringingIn { return }
        // With the tempo changed AutoMix waits, but the tempo panel shows the song's BPM: each song's
        // is measured as it starts, so it's there when the panel opens.
        if songTempo != 0, playWhenReady, !mixesTransitions { measureSongBPM() }
        // With the karaoke on, the next song's parts are made ready too: it comes in without its voice. Around the
        // listener, with its voice in the centre.
        if playsParts, playWhenReady, let next = nextTrack { prepareNextParts(next) }
        guard mixesTransitions, karaokeMode == .off || onEngine, !wantsSeaglassSpatial, playWhenReady, !involvesEpisode,
              let track = current, let next = nextTrack, next.id != track.id else {
            resetAutoMix()
            return
        }
        // The two songs' parts, with the karaoke on: the mix is made twice, of the voices and of the backings.
        var parts: (outgoing: EngineParts, incoming: EngineParts)?
        if karaokeMode != .off {
            guard let playing = engineSong?.parts, let ready = engineNextParts, ready.trackID == next.id else {
                resetAutoMix()
                if engineSong?.isParts == true {
                    autoMixNote = engineNextPartsTask == nil
                        ? String(localized: "Non disponibile per questi brani: dissolvenza semplice")
                        : String(localized: "Karaoke: preparo il prossimo brano…")
                }
                return
            }
            parts = (playing, ready)
        }
        let pair = "\(track.id)>\(next.id)"
        if karaokeMode == .off, isSurrounding {
            // A mix of the songs whole is a good one too, only with the voices in front instead of in the centre.
            if autoMix != nil || autoMixTask != nil, autoMixPair == pair { return }
            var isSeparating = engineNextPartsTask != nil
            if case .preparing = spatialStatus { isSeparating = true }
            if let playing = engineSong?.parts, let ready = engineNextParts, ready.trackID == next.id {
                parts = (playing, ready)
            } else if isSeparating, !isNearEnd {
                resetAutoMix()
                autoMixNote = String(localized: "Audio spaziale: preparo il prossimo brano…")
                return
            }
        }
        if let autoMix, "\(autoMix.trackID)>\(autoMix.nextID)" == pair, autoMix.isParted == (parts != nil) { return }
        if autoMixPair == pair { return }
        resetAutoMix()
        autoMixPair = pair
        let thermal = ProcessInfo.processInfo.thermalState
        guard let videoId = track.videoId, let nextVideoId = next.videoId,
              (track.duration ?? 0) <= AutoMixLibrary.lengthLimit, (next.duration ?? 0) <= AutoMixLibrary.lengthLimit,
              thermal != .serious, thermal != .critical else {
            // The next song still being looked up on YouTube Music: planned once it is found.
            autoMixNote = next.videoId == nil && upcomingLookups.contains(next.id)
                ? String(localized: "Analisi dei brani in corso…")
                : String(localized: "Non disponibile per questi brani: dissolvenza semplice")
            return
        }
        autoMixNote = String(localized: "Analisi dei brani in corso…")
        let generation = requests.loadGeneration
        // A transition designed in the playlist's Mix, when there is one for these two songs.
        let design = playlistMix?.transitions[PlaylistMix.key(from: track.id, to: next.id)]
        // Without their voices, two songs can't sing over each other.
        let isVoiceless = parts != nil && karaokeMode == .noVocals && karaokeAmount > 0.9
        autoMixTask = Task { [given = parts] in
            var parts = given
            let source = self.playingSource
            let outgoingFile = await self.outgoingFile(for: track, videoId: videoId, source: source)
            let incomingFile = await self.analysisFile(for: next, videoId: nextVideoId)
            guard !Task.isCancelled, self.autoMixPair == pair else { return }
            var analyses: (TrackAnalysis?, TrackAnalysis?) = (nil, nil)
            if let outgoingFile, let incomingFile {
                async let outgoingAnalysis = AutoMixLibrary.shared.analysis(of: outgoingFile)
                async let incomingAnalysis = AutoMixLibrary.shared.analysis(of: incomingFile.url)
                analyses = await (outgoingAnalysis, incomingAnalysis)
            }
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.autoMixPair == pair else { return }
            guard let outgoingFile, let incomingFile, let outgoing = analyses.0, let incoming = analyses.1 else {
                self.autoMixTask = nil
                self.autoMixNote = String(localized: "Analisi non riuscita: dissolvenza semplice")
                return
            }
            if let known = parts?.incoming, known.file != incomingFile.url {
                // The next song is mixed from another file of it than the one its parts were set against.
                let song = EngineSong.file(incomingFile.url, trackID: known.trackID, gain: 1)
                let offset = await Self.offset(of: song.segment, in: known.stems, near: [20, 45, 70, 5])
                parts?.incoming = EngineParts(trackID: known.trackID, stems: known.stems, offset: offset, file: incomingFile.url)
                guard !Task.isCancelled, self.autoMixPair == pair else { return }
            }
            // Its beat grid, for "Avanti" mixing on the next downbeat.
            self.playingGrid = (track.id, outgoing)
            // The song's tempo, for the tempo fader.
            if let bpm = outgoing.shownTempo, self.current?.id == track.id { self.songBPM = (track.id, bpm) }
            // At the gain the song plays with, so the mix takes over at its very level.
            let outgoingGain: Float
            if let gain = self.playingGain { outgoingGain = gain } else { outgoingGain = await self.volumeGain(for: track) }
            let incomingGain = await self.volumeGain(for: next)
            guard !Task.isCancelled, self.autoMixPair == pair else { return }
            // Two songs that follow each other on their album, played in order (an album's songs, not
            // a playlist), stay as the album has them.
            let albumOrder = Preferences.autoMixKeepAlbum && self.isPlayingAlbumInOrder(from: track, to: next)
            // Their voices where they meet (this song's end, the next one's start), with the
            // karaoke's vocal model, when there is the energy and the time for it: by a minute and a
            // half before this song's end the mix must be planned and rendered. Without them AutoMix
            // plans carefully.
            var outgoingVocals: VocalActivity?
            var incomingVocals: VocalActivity?
            let remaining = (track.duration ?? outgoing.duration) - self.progress.currentTime
            let budget = min(120, remaining - 90)
            if parts != nil, albumOrder {
                self.autoMixTask = nil
                self.segueNormalPair = pair
                self.autoMixNote = String(localized: "Senza mix: un brano dopo l'altro")
                return
            }
            if isVoiceless {
                (outgoingVocals, incomingVocals) = (.silent(outgoing.duration), .silent(incoming.duration))
            } else if design == nil, !albumOrder, StemSeparator.isAvailable, EnergyPolicy.current.allowsKaraoke, budget >= 10 {
                self.autoMixNote = String(localized: "Ascolto delle voci…")
                let separate: VocalDetector.Separate = { try await StemSeparator.vocals(left: $0, right: $1) }
                let incomingURL = incomingFile.url
                let voices = await Self.within(budget) { () -> (VocalActivity?, VocalActivity?) in
                    async let tail = AutoMixLibrary.shared.vocals(.tail, of: outgoingFile, analysis: outgoing, separate: separate)
                    async let head = AutoMixLibrary.shared.vocals(.head, of: incomingURL, analysis: incoming, separate: separate)
                    return await (tail, head)
                }
                outgoingVocals = voices?.0
                incomingVocals = voices?.1
                if !self.playsParts { StemSeparator.releaseEngine() }
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.autoMixPair == pair else { return }
            }
            // The live transition (see `SeguePolicy`): planned from the analyses, played on two players
            // in step. The rendered mix below stays the fallback when it can't run here, and keeps an
            // album in order exactly as it is (its junction rendered sample for sample).
            let speed = self.playingSpeed
            // Why a Segue wasn't played ahead, when it wasn't (for Settings → Informazioni).
            var renderNote = ""
            if design == nil, !albumOrder, self.segueRefusedPair != pair, let stage = self.segueStage(for: track) {
                // As Settings › AutoMix has it: the style, the tempo's bend, the keys, and Mix Lab.
                var tuning = SegueTuning()
                tuning.maxRateChange = Preferences.autoMixTempoBend.maxRateChange
                if Preferences.mixLabVocals {
                    // Clear vocals: two voices hardly ever at once.
                    tuning.voiceOverlapMax = 0.25
                    tuning.penaltyVoice *= 2
                }
                // A song a rendered mix brought in is handed on from its own file (past the mix's join),
                // where the next file can take over on its very samples.
                var earliest = self.progress.currentTime + SegueSession.longestPrepareLead + 5
                if let mix = self.mixItem, mix.item === self.player.currentItem {
                    earliest = max(earliest, mix.join + SegueRender.lead + 2)
                }
                if let mix = self.engineSong?.mix { earliest = max(earliest, mix.until + SegueRender.lead + 2) }
                var request = SegueRequest(outgoing: SegueSong(outgoing, voices: outgoingVocals),
                                           incoming: SegueSong(incoming, voices: incomingVocals),
                                           earliestExit: earliest,
                                           harmonic: Preferences.autoMixHarmonic,
                                           length: Preferences.mixLength, eq: Preferences.autoMixEqualiser,
                                           outgoingRate: speed, tuning: tuning, families: Preferences.autoMixStyle.families,
                                           bassHandover: Preferences.mixLabBass, echoes: Preferences.mixLabEcho,
                                           fadeOnBeat: Preferences.mixLabBeatFade, byEnergy: Preferences.mixLabEnergy)
                // Modalità serata: planned for the evening's moment (its lengths, shapes and levels). Off,
                // the request stays exactly as Settings › AutoMix has it.
                var partyLine = ""
                if self.partyActive {
                    let phase = PartyMode.phase(PartyMode.Settings.read())
                    phase.apply(to: &request)
                    partyLine = "\nSerata: \(phase.rawValue)"
                }
                let decision = await Task.detached(priority: .userInitiated) { [request] in SeguePolicy.decide(request) }.value
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.autoMixPair == pair else { return }
                let why = (decision.why.isEmpty ? "" : "\n" + decision.why) + partyLine
                if LaunchScene.isActive {
                    print("segue: beats from the model: \(outgoing.modelBeats?.count ?? -1) and \(incoming.modelBeats?.count ?? -1)")
                    print("segue: \(decision.level.rawValue) \(decision.plan.map { "\($0.shape.rawValue) \(Self.describe($0))" } ?? "")\(why)")
                }
                if decision.level == .normal {
                    self.autoMixTask = nil
                    self.segueNormalPair = pair
                    UserDefaults.standard.set("\(track.title) → \(next.title)\nSegue: \(decision.level.rawValue)\(why)",
                                              forKey: Preferences.lastAutoMixChoice)
                    self.autoMixNote = String(localized: "Senza mix: un brano dopo l'altro")
                    return
                }
                if let segue = decision.plan {
                    // Played ahead into a file, both songs' tempos gliding (see `SegueRender`): no tempo
                    // ever changes in a step. When it can't be, the earlier way's mix below is made instead,
                    // a file too: a mix played live on two players changed tempo in steps and changed
                    // player after it, and both were heard.
                    if speed == 1 {
                        self.autoMixNote = String(localized: "Preparazione del mix…")
                        let destination = AutoMixLibrary.newMixFile(keeping: self.mixFilesInUse)
                        // With the karaoke, the voices' own mix.
                        let voiceMix = parts == nil ? nil
                            : AutoMixLibrary.newMixFile(keeping: self.mixFilesInUse.union([destination.lastPathComponent]))
                        let incomingURL = incomingFile.url
                        // Seaglass's engine goes on in the song's own file right after the mix; AVPlayer plays it
                        // to its end from the mix's.
                        let rest: Double? = self.onEngine ? 3 : nil
                        var rendered: SegueRender.Result?
                        var renderFailure = ""
                        do {
                            rendered = try await Task.detached(priority: .userInitiated) { [parts] in
                                if let parts, let voiceMix {
                                    return try await Self.renderParts(segue, from: parts, gains: (outgoingGain, incomingGain),
                                                                      voice: voiceMix, backing: destination, rest: rest)
                                }
                                return try await SegueRender.render(segue, outgoing: outgoingFile, incoming: incomingURL,
                                                                    outgoingGain: outgoingGain, incomingGain: incomingGain,
                                                                    to: destination, rest: rest)
                            }.value
                        } catch {
                            renderFailure = String(describing: error)
                        }
                        guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.autoMixPair == pair else { return }
                        if let rendered, rendered.headDifference < 1e-4, rendered.tailDifference < 1e-4 {
                            // Meanwhile the song moved to another file (a seek, its local copy) or gain: made again.
                            let playing = self.playingSource
                            guard playing == source || playing == outgoingFile, (self.playingGain ?? outgoingGain) == outgoingGain,
                                  (self.engineSong?.isParts ?? false) == (parts != nil)
                                    || (parts == nil && self.karaokeMode == .off && self.isSurrounding) else {
                                try? FileManager.default.removeItem(at: destination)
                                if let voiceMix { try? FileManager.default.removeItem(at: voiceMix) }
                                self.autoMixPair = nil
                                self.prepareAutoMix()
                                return
                            }
                            if LaunchScene.isActive {
                                print(String(format: "segue: rendered %@ %@, playing song 1 → %.4f, next %.4f → %.4f → 1 over %.1f s, "
                                             + "file %.1f s, window %.1f–%.1f s, back at %.1f s, join %.2f s, head %.1e, tail %.1e, "
                                             + "largest speed step %.1e, jumps %d, gains %.2f/%.2f, rest %.1e",
                                             segue.level.rawValue, segue.shape.rawValue, rendered.glide.outgoingRate,
                                             segue.rate, rendered.glide.incomingRate, rendered.glide.incomingGlide, rendered.length,
                                             rendered.windowStart, rendered.windowEnd, rendered.back, rendered.join,
                                             Double(rendered.headDifference), Double(rendered.tailDifference),
                                             rendered.largestSpeedStep, rendered.jumps, Double(outgoingGain), Double(incomingGain),
                                             Double(rendered.restDifference)))
                            }
                            self.autoMixTask = nil
                            let mix = AutoMixRenderer.Mix(url: destination, length: rendered.length, join: rendered.join)
                            self.autoMix = PlannedTransition(
                                trackID: track.id, nextID: next.id, plan: nil, mix: mix, handover: rendered.handover,
                                crossing: SegueRender.crossing, fade: SegueRender.fade,
                                mark: TransitionMark(start: segue.outgoingStart, end: segue.outgoingEnd,
                                                     beat: segue.tempo.map { 60 / max(40, $0) }),
                                segue: RenderedSegue(plan: segue, result: rendered, stage: stage), whole: true,
                                file: incomingFile.url, label: incomingFile.label, incomingGain: incomingGain,
                                outgoingFile: outgoingFile, outgoingGain: outgoingGain,
                                voiceMix: voiceMix, incomingParts: parts?.incoming, engineOnly: rest != nil)
                            UserDefaults.standard.set("\(track.title) → \(next.title)\nSegue: \(Self.describe(segue))\(why)\n"
                                                      + String(format: "SegueRender: %.1f s, gains %.2f/%.2f", rendered.length,
                                                               Double(outgoingGain), Double(incomingGain)),
                                                      forKey: Preferences.lastAutoMixChoice)
                            self.autoMixNote = Self.describe(segue)
                            return
                        }
                        try? FileManager.default.removeItem(at: destination)
                        if let voiceMix { try? FileManager.default.removeItem(at: voiceMix) }
                        renderNote = renderFailure.isEmpty ? "not exact" : renderFailure
                        if LaunchScene.isActive { print("segue: render failed (\(renderNote)), the earlier way's mix instead") }
                    } else {
                        renderNote = "speed \(speed)"
                    }
                }
            }
            // A rendered mix takes the playing song at its own speed: one a live mix brought in at another
            // ends with a plain crossfade instead (its speed is never changed while it is heard). The earlier
            // way's mixes are of whole songs: with the karaoke on, a plain crossfade too.
            if speed != 1 || parts != nil {
                if !renderNote.isEmpty {
                    UserDefaults.standard.set("\(track.title) → \(next.title)\nSegueRender: \(renderNote)", forKey: Preferences.lastAutoMixChoice)
                }
                self.autoMixTask = nil
                self.autoMixNote = String(localized: "Non disponibile per questi brani: dissolvenza semplice")
                return
            }
            let plan: TransitionPlan
            // What Settings → Informazioni shows of this transition ("Ultima scelta AutoMix").
            var diagnostics = "\(track.title) → \(next.title)\n"
            let volumes = String(localized: "Volume uniforme: \(Self.decibels(outgoingGain)) → \(Self.decibels(incomingGain))")
            if let design {
                plan = MixDesigner.plan(from: outgoing, to: incoming, design: design)
                diagnostics += String(localized: "Transizione disegnata nel Mix della playlist") + "\n" + volumes
            } else {
                let context = TransitionContext(outgoingGain: outgoingGain, incomingGain: incomingGain,
                                                outgoingVocals: outgoingVocals, incomingVocals: incomingVocals,
                                                albumOrder: albumOrder)
                // Hundreds of candidates are weighed: away from the main thread.
                let choice = await Task.detached(priority: .userInitiated) {
                    TransitionPlanner.choose(from: outgoing, to: incoming, context: context)
                }.value
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.autoMixPair == pair else { return }
                plan = choice.plan
                diagnostics += choice.summary + "\n" + volumes
            }
            if !renderNote.isEmpty { diagnostics += "\nSegueRender: \(renderNote)" }
            UserDefaults.standard.set(diagnostics, forKey: Preferences.lastAutoMixChoice)
            self.autoMixNote = String(localized: "Preparazione del mix…")
            let destination = AutoMixLibrary.newMixFile(keeping: self.mixFilesInUse)
            let mix: AutoMixRenderer.Mix
            do {
                mix = try await AutoMixRenderer.render(MixSchedule(plan: plan), outgoing: outgoingFile,
                                                       incoming: incomingFile.url, outgoingGain: outgoingGain,
                                                       incomingGain: incomingGain, to: destination)
            } catch {
                guard !Task.isCancelled, self.autoMixPair == pair else { return }
                self.autoMixTask = nil
                self.noteHandover(String(localized: "mix non pronto: dissolvenza semplice"))
                self.autoMixNote = String(localized: "Mix non riuscito: dissolvenza semplice")
                return
            }
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.autoMixPair == pair else { return }
            self.autoMixTask = nil
            // How loud the mix is: where it takes over and hands back, against the songs as they
            // play (measured on the rendered audio), and through the overlap against the louder song
            // alone (as planned). A jump in volume would show here.
            let planned = TransitionJudge(outgoing, incoming, TransitionContext(outgoingGain: outgoingGain, incomingGain: incomingGain))
                .loudness(of: plan).map { $0.together - $0.louder }
            let entry = mix.takeOver.map(Self.decibels(change:)) ?? "—", exit = mix.handBack.map(Self.decibels(change:)) ?? "—"
            let rise = Self.decibels(change: planned.max() ?? 0), dip = Self.decibels(change: planned.min() ?? 0)
            UserDefaults.standard.set(diagnostics + "\n" + String(localized: "Livelli: entrata \(entry), uscita \(exit); durante il mix \(rise) / \(dip) sul brano più forte"),
                                      forKey: Preferences.lastAutoMixChoice)
            // Meanwhile the song moved to another file (a seek, karaoke) or gain: made again.
            let playing = self.playingSource
            guard playing == source || playing == outgoingFile, (self.playingGain ?? outgoingGain) == outgoingGain else {
                self.autoMixPair = nil
                self.prepareAutoMix()
                return
            }
            // The mix and then the next song to its end in one file (see `SegueRender.extend`): an item of
            // two parts needs the audio mix's volume ramps, which aren't held with audio processing on it.
            var played = mix
            var whole = false
            let wholeFile = AutoMixLibrary.newMixFile(keeping: self.mixFilesInUse.union([mix.url.lastPathComponent]))
            let songURL = incomingFile.url
            let extended = (try? await Task.detached(priority: .userInitiated) { () -> Bool in
                try await SegueRender.extend(mix: mix.url, length: mix.length, join: mix.join, song: songURL,
                                             gain: incomingGain, to: wholeFile)
                return true
            }.value) ?? false
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.autoMixPair == pair else { return }
            if LaunchScene.isActive { print("segue: the earlier way's mix \(extended ? "in one file" : "in two parts")") }
            if extended {
                try? FileManager.default.removeItem(at: mix.url)
                played = AutoMixRenderer.Mix(url: wholeFile, length: mix.length, join: mix.join, shift: mix.shift,
                                             takeOver: mix.takeOver, handBack: mix.handBack)
                whole = true
            } else {
                try? FileManager.default.removeItem(at: wholeFile)
            }
            self.autoMix = PlannedTransition(trackID: track.id, nextID: next.id, plan: plan, mix: played,
                                             handover: plan.handover, crossing: 0, fade: AutoMixPlayback.handoverFade,
                                             mark: TransitionMark(start: plan.outStart, end: plan.outEnd,
                                                                  beat: plan.tempoOut > 0 ? 60 / plan.tempoOut : nil),
                                             whole: whole,
                                             file: incomingFile.url, label: incomingFile.label, incomingGain: incomingGain,
                                             outgoingFile: outgoingFile, outgoingGain: outgoingGain)
            self.autoMixNote = Self.describe(plan, from: outgoing, to: incoming)
        }
    }

    /// A gain as "-4.2 dB".
    private static func decibels(_ gain: Float) -> String {
        String(format: "%.1f dB", 20 * log10(Double(max(gain, 1e-6))))
    }

    /// A change in decibels as "+0.3 dB".
    private static func decibels(change: Double) -> String {
        String(format: "%+.1f dB", change)
    }

    /// The queue is an album played in order, and the two songs follow each other on it: not a
    /// playlist (whose Mix, or AutoMix, mixes everything), not shuffled, and most of the queue
    /// from that album.
    private func isPlayingAlbumInOrder(from track: Track, to next: Track) -> Bool {
        guard playlistContext == nil, !shuffleEnabled, let album = track.albumID, next.albumID == album else { return false }
        let fromAlbum = queue.filter { $0.albumID == album }.count
        return fromAlbum >= 2 && fromAlbum * 2 >= queue.count
    }

    /// The result of `work`, unless it takes longer than `seconds` (it is cancelled then).
    private nonisolated static func within<T: Sendable>(_ seconds: Double,
                                                        _ work: @escaping @Sendable () async -> T) async -> T? {
        await withTaskGroup(of: T?.self) { group in
            group.addTask { await work() }
            group.addTask {
                try? await Task.sleep(for: .seconds(seconds))
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    /// The plan in words, for the queue.
    private static func describe(_ plan: TransitionPlan, from outgoing: TrackAnalysis, to incoming: TrackAnalysis) -> String {
        let before = Int((outgoing.duration - plan.outStart).rounded())
        let tempoOut = Int(plan.tempoOut.rounded()), tempoIn = Int(plan.tempoIn.rounded())
        let seconds = Int(plan.overlap.rounded())
        if let design = plan.design {
            return String(localized: "Mix della playlist: \(design.preset.title), \(before) s prima della fine")
        }
        var text: String
        switch plan.style {
        case .beatMatched:
            let bars = plan.bars ?? 0
            text = String(localized: "Mix a tempo: \(bars) battute, \(tempoOut) → \(tempoIn) BPM, \(before) s prima della fine")
        case .fade:
            text = String(localized: "Dissolvenza sul finale: \(seconds) s")
        case .blend:
            text = plan.filterOut != nil
                ? String(localized: "Dissolvenza filtrata: \(seconds) s")
                : String(localized: "Dissolvenza incrociata: \(seconds) s")
        case .gapless:
            text = String(localized: "Senza silenzio tra i brani")
        case .sequence:
            text = String(localized: "Uno dopo l'altro, con una breve pausa")
        case .album:
            text = String(localized: "Come nell'album")
        }
        if plan.inStart - incoming.soundStart > 3 {
            let start = Int(plan.inStart.rounded())
            let time = String(format: "%ld:%02ld", start / 60, start % 60)
            text += " · " + String(localized: "il prossimo parte da \(time)")
        }
        return text
    }

    /// The file a song is analysed from (and, for the next song, played from): its download, its
    /// cached file, or a fresh copy; at the Opus qualities, its Opus decoded (so the song after a
    /// mix plays Opus too).
    private func analysisFile(for track: Track, videoId: String) async -> (url: URL, label: String)? {
        if let local = Storage.localAudio(for: track) {
            return (local, "\(DownloadManager.formatLabel(for: track) ?? "AAC") · offline")
        }
        let cached = OpusPipeline.cachedFile(videoId: videoId)
        if let cached, cached.label.hasPrefix("Opus") || !Preferences.initialStreamQuality.usesOpus { return cached }
        if Preferences.initialStreamQuality.usesOpus, (track.duration ?? 0) <= Preferences.opusLengthLimit,
           EnergyPolicy.current.allowsAudioConversion,
           let stream = try? await StreamResolver.shared.stream(for: videoId, quality: Preferences.streamingQuality),
           stream.format == .opus {
            let opus = OpusStream(source: .remote(stream.url), destination: OpusPipeline.streamFile(videoId: videoId, stream: stream),
                                  duration: track.duration,
                                  renewed: StreamResolver.shared.renewal(of: videoId, quality: Preferences.streamingQuality))
            opus.start()
            let file = await withTaskCancellationHandler {
                try? await opus.completedFile()
            } onCancel: {
                opus.cancel()
            }
            if let file { return (file, stream.label) }
        }
        if let cached { return cached }
        return try? await Self.prepareCopy(videoId: videoId, quality: Preferences.streamingQuality)
    }

    /// What the current song's audio comes from: its file, or the address of its stream.
    private var playingSource: URL? {
        if let engineSong { return engineSong.playable.url }
        if let mixItem, player.currentItem === mixItem.item { return mixItem.file }
        return (player.currentItem?.asset as? AVURLAsset)?.url
    }

    /// The file the playing song's part of the mix is made from: the very audio the player plays
    /// (`source`: its file, or a copy of the same stream), so the mix carries on exactly where the
    /// song is when it takes over. Another file of the song (decoded Opus, AAC 256, made meanwhile
    /// for the next listen) is encoded differently: its music lands some milliseconds off, which is
    /// heard as a jump at the handover.
    private func outgoingFile(for track: Track, videoId: String, source: URL?) async -> URL? {
        if let source, source.isFileURL { return source }
        // An Opus stream: its decoded file, once the whole song is in.
        if let source, source.scheme == OpusStream.scheme, let opus = opusPlayback?.stream ?? engineSong?.playable.stream,
           opus.playbackURL == source,
           let file = try? await opus.completedFile() {
            return file
        }
        if let source, let stream = await StreamResolver.shared.stream(for: videoId, at: source),
           let copy = try? await OpusPipeline.shared.localCopy(videoId: videoId, stream: stream) {
            return copy
        }
        return await analysisFile(for: track, videoId: videoId)?.url
    }

    // MARK: Live mix

    /// The stage in the playing song's audio processing, when a live mix can play out of it (AutoMix
    /// set up when the song started, not karaoke).
    private func segueStage(for track: Track) -> SegueStage? {
        guard liveMixActive, current?.id == track.id else { return nil }
        // The engine joins the songs itself: the stage only stands for "a mix can be made".
        if onEngine { return SegueStage() }
        guard karaokeMode == .off, !isPlayingStems else { return nil }
        guard let itemEffects, itemEffects.item === player.currentItem else { return nil }
        return itemEffects.segue
    }

    /// Prepares the next song's player well before the window; its moment missed (a seek, a slow
    /// start), the song ends with a plain crossfade instead.
    private func followSegue(_ planned: SeguePlanned, at seconds: TimeInterval) {
        let start = planned.plan.outgoingStart
        retireSegue()
        guard segueSession == nil else { return }
        // Armed in time for the playing song's glide to the next one's tempo (see `SegueSession`).
        if seconds >= start - SegueSession.prepareLead(for: planned.plan), seconds < start - SegueSession.runUp - 1 {
            armSegue(planned)
        } else if seconds >= start - SegueSession.runUp - 1 {
            seguePlanned = nil
            autoMixNote = String(localized: "Transizione saltata: dissolvenza semplice")
            noteHandover(String(localized: "Transizione saltata: dissolvenza semplice"))
        }
    }

    private func armSegue(_ planned: SeguePlanned) {
        guard segueSession == nil, let track = current, index + 1 < queue.count, queue[index + 1].id == planned.nextID else { return }
        let offset = itemOffset
        let session = SegueSession(plan: planned.plan, outgoingTrackID: track.id, next: queue[index + 1], file: planned.file,
                                   label: planned.label, incomingGain: planned.incomingGain, outgoingStage: planned.outgoingStage,
                                   outgoingOffset: offset, outgoingRate: planned.outgoingRate,
                                   outgoingFile: planned.outgoingFile, outgoingGain: planned.outgoingGain)
        session.finished = { [weak self, weak session] in
            guard let self, let session else { return }
            self.segueFinished(session)
        }
        session.ownSpeed = { [weak self, weak session] own in
            guard let self, let session else { return false }
            return self.adoptOwnSpeed(own, from: session)
        }
        segueSession = session
        let outgoing = player
        SegueSession.logs = LaunchScene.isActive
        if LaunchScene.isActive { print("segue: arming \(session.summary)") }
        Task {
            guard await session.prepare(spatial: Self.spatializationFormats, pitch: PlaybackTempo.pitchAlgorithm),
                  self.segueSession === session, self.player === outgoing else {
                if self.segueSession === session { self.dropSegue(session, reason: "not ready") }
                return
            }
            // Started when the playing song nears its run-up.
            while self.segueSession === session, self.player === outgoing {
                guard outgoing.timeControlStatus == .playing, let time = outgoing.currentItem?.currentTime().seconds else {
                    try? await Task.sleep(for: .milliseconds(250))
                    continue
                }
                let wait = (planned.plan.outgoingStart - session.startLead) - (time - offset)
                if wait <= 1 { break }
                try? await Task.sleep(for: .seconds(min(wait - 0.8, 2)))
            }
            guard self.segueSession === session, self.player === outgoing, session.start(outgoing: outgoing, offset: offset) else {
                if self.segueSession === session { self.dropSegue(session, reason: "start missed") }
                return
            }
            session.follow(outgoingTime: { [weak outgoing] in
                guard let outgoing, outgoing.timeControlStatus == .playing, let item = outgoing.currentItem else { return nil }
                return item.currentTime().seconds - offset
            }, window: { [weak self] in
                self?.beginSegue(session, outgoing: outgoing)
            }, ended: { [weak self] in
                self?.endSegueWindow(session, outgoing: outgoing)
            }, lost: { [weak self] reason in
                self?.loseSegue(session, reason: reason)
            })
        }
    }

    /// The window starts: the next song becomes the current one (its player already playing in step),
    /// the playing one runs on as `outgoingPlayer` through its lanes.
    private func beginSegue(_ session: SegueSession, outgoing: AVPlayer) {
        guard segueSession === session, player === outgoing, let item = session.item,
              index + 1 < queue.count, queue[index + 1].id == session.next.id else {
            return dropSegue(session, reason: "queue changed")
        }
        seguePlanned = nil
        finishedCurrent = true
        fadeOutTask?.cancel()
        fadeOutTask = nil
        fadeInTask?.cancel()
        pendingFadeIn = nil
        // Carried, the playing song goes on on the player that carries it at the next song's tempo
        // (its own player, silent from here, is let go by the session).
        outgoingPlayer = session.carried ?? outgoing
        outgoingLength = current?.duration ?? 0
        mixHandover = true
        player = session.player
        attach(session.player)
        index += 1
        liveSpeed = (item, session.rate)
        loadCurrent(crossfading: true, reason: .automatic, adoptingLive: (item, session.label))
        itemEffects = (item, session.incomingGain, nil, session.incomingStage)
        if LaunchScene.isActive { print("segue: window \(session.summary), off by \(Int(session.lastError * 1000)) ms") }
    }

    /// The window ends: the outgoing song's player stops once its last sound is out.
    private func endSegueWindow(_ session: SegueSession, outgoing: AVPlayer) {
        if current?.id == session.next.id { streamInfo = session.label }
        keepLiveSpeed(of: session)
        noteHandover(String(localized: "mix dal vivo") + " · " + session.summary)
        if LaunchScene.isActive { print("segue: mixed \(session.summary)") }
        // An echo's repeats ring on in the outgoing song's audio processing: it plays on (silent but
        // for them) until they have died away.
        let tail = session.plan.hasEcho ? SeguePlan.echoTail : 0
        let heard = session.carried ?? outgoing
        Task {
            try? await Task.sleep(for: .seconds(Self.outputLatency + 0.3 + tail))
            if self.outgoingPlayer === heard { self.endCrossfade(interrupted: false) }
        }
    }

    /// Lost while heard (the next song stalled, or drifted far off): it plays on plainly, the playing
    /// song fades out over a second.
    private func loseSegue(_ session: SegueSession, reason: String) {
        guard segueSession === session else { return }
        noteHandover(String(localized: "mix dal vivo") + " · " + reason)
        if LaunchScene.isActive { print("segue: lost (\(reason)) \(session.summary)") }
        session.releaseIncoming()
        keepLiveSpeed(of: session)
        guard let outgoing = outgoingPlayer else { return }
        fadeOutTask?.cancel()
        fadeOutTask = Task {
            await Self.fade(outgoing, in: false, over: 1)
            guard !Task.isCancelled else { return }
            self.endCrossfade(interrupted: false)
        }
    }

    /// Couldn't prepare in time: the session goes, and the pair is planned again the rendered way.
    private func dropSegue(_ session: SegueSession, reason: String) {
        session.abandon()
        if segueSession === session { segueSession = nil }
        seguePlanned = nil
        noteHandover(String(localized: "mix non pronto: dissolvenza semplice") + " (\(reason))")
        if LaunchScene.isActive { print("segue: dropped (\(reason))") }
        guard let track = current, index + 1 < queue.count else { return }
        segueRefusedPair = "\(track.id)>\(queue[index + 1].id)"
        autoMixPair = nil
        prepareAutoMix()
    }

    /// The live mix that brought the playing song in is over (the song at its own speed, the one before
    /// it gone): the session goes, and what waited for it (the song's own preparation, the transition
    /// into the next one) starts.
    private func segueFinished(_ session: SegueSession) {
        guard segueSession === session else { return }
        keepLiveSpeed(of: session)
        segueSession = nil
        guard current?.id == session.next.id else { return }
        startDeferredPreparation()
        prepareAutoMix()
    }

    /// A session that is over, or still finishing for a song that no longer plays, gives way to the
    /// next one; one still finishing for the playing song ends there at once.
    private func retireSegue() {
        guard let session = segueSession else { return }
        switch session.phase {
        case .finished, .abandoned:
            segueSession = nil
        case .restoring:
            if session.next.id == current?.id {
                session.settle()
                keepLiveSpeed(of: session)
            } else {
                session.stop()
            }
            segueSession = nil
        case .preparing, .ready, .running, .mixing:
            break
        }
    }

    /// A live mix is bringing the playing song in: its window, and the moment after it while the song
    /// before it rings out.
    private var liveMixBringingIn: Bool {
        guard let session = segueSession, session.next.id == current?.id else { return false }
        return session.phase == .mixing || session.phase == .restoring
    }

    /// A live plan in words, for the queue.
    /// What a Segue plan does, in a line (the queue's AutoMix note, the AutoMix demo).
    static func describe(_ plan: SeguePlan) -> String {
        let before = Int((plan.outgoingStart).rounded())
        let seconds = Int(plan.length.rounded())
        switch plan.level {
        case .lockedLong, .lockedShort, .lockedBeat:
            let tempo = Int((plan.tempo ?? 0).rounded()), tempoIn = Int(((plan.tempo ?? 0) / plan.rate).rounded())
            return String(localized: "Mix a tempo: \(plan.bars ?? 0) battute, \(tempoIn) → \(tempo) BPM, a \(before) s")
        case .filtered:
            return String(localized: "Dissolvenza filtrata: \(seconds) s")
        case .hard:
            return String(localized: "Stacco sul battere, a \(before) s")
        case .simpleFade:
            return String(localized: "Dissolvenza incrociata: \(seconds) s")
        case .normal:
            return String(localized: "Senza mix: un brano dopo l'altro")
        }
    }

    /// The AutoMix plan from the current song into the next, unless its moment was missed.
    private func plannedTransition() -> PlannedTransition? {
        guard let autoMix, !autoMix.missed, mixesTransitions, karaokeMode == .off || autoMix.isParted,
              autoMix.isParted == (engineSong?.isParts ?? false) || (!autoMix.isParted && isSurrounding), onEngine || !autoMix.engineOnly,
              autoMix.trackID == current?.id, nextTrack?.id == autoMix.nextID
        else { return nil }
        return autoMix
    }

    /// Loads the mix shortly before its handover. A mix whose moment passed (a seek beyond it)
    /// becomes a plain crossfade. Its player starts `startAt` into the file (a rendered Segue's,
    /// seconds after the file's first frame: see `takeOverRun`), so its moment passes only then.
    private func followPlan(_ planned: PlannedTransition, at seconds: TimeInterval) {
        guard outgoingPlayer == nil else { return }
        let handover = planned.handover
        if armed == nil, seconds >= handover - 12, seconds < handover - 1 {
            armTransition(planned)
        } else if seconds > handover + (armed?.startAt ?? 0) + 0.3, armed?.scheduled != true {
            disarm()
            autoMix?.missed = true
            autoMixNote = String(localized: "Transizione saltata: dissolvenza semplice")
        }
    }

    /// Prepares the player of the mix: the rendered mix, then the next song from where the mix
    /// ends (overlapping by 30 ms, crossfaded), with the equalizer; then starts it on time.
    private func armTransition(_ planned: PlannedTransition) {
        guard armed == nil, let track = current, index + 1 < queue.count, queue[index + 1].id == planned.nextID else { return }
        let next = queue[index + 1]
        let incoming = AVPlayer()
        PlaybackVolume.shared.register(incoming)
        // AVPlayer starts at an exact moment (see `startOnTime`) only without its own waiting.
        incoming.automaticallyWaitsToMinimizeStalling = false
        // As in 1.15, the rendered mix starts fading in immediately at its scheduled start; a rendered
        // Segue starts silent and comes in on the playing song's own samples (see `startOnTime`).
        let crossing = planned.crossing
        let fade = planned.fade
        let transition = ArmedTransition(planned: planned, player: incoming, track: next, outgoingTrackID: track.id,
                                         fade: fade)
        transition.crossing = crossing
        // A rendered Segue's file starts, silent, `takeOverRun` before the take-over: its player waits
        // there, prerolled, and starts from there (see `startOnTime`).
        if planned.segue != nil { transition.startAt = max(0, crossing - Self.takeOverRun) }
        armed = transition
        armTask = Task {
            guard let made = await Self.makeMixItem(for: planned, crossing: crossing, fade: fade) else {
                self.noteHandover(String(localized: "mix non pronto: dissolvenza semplice"))
                return self.abandon(transition)
            }
            guard !Task.isCancelled, self.armed === transition else { return }
            let item = made.item
            item.allowedAudioSpatializationFormats = Self.spatializationFormats
            incoming.replaceCurrentItem(with: item)
            transition.item = item
            transition.fader = made.fader
            transition.stage = made.stage
            var waited = 0
            while item.status == .unknown, waited < 50, !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(100))
                waited += 1
            }
            guard !Task.isCancelled, self.armed === transition else { return }
            // Its audio ready to play at once (a preroll that didn't finish is tried once more).
            var ready = item.status == .readyToPlay && incoming.status == .readyToPlay
            if ready, planned.segue != nil {
                let startAt = transition.startAt
                if startAt > 0 {
                    ready = await incoming.seek(to: CMTime(seconds: startAt, preferredTimescale: 48_000),
                                                toleranceBefore: .zero, toleranceAfter: .zero)
                    guard !Task.isCancelled, self.armed === transition else { return }
                }
            }
            if ready {
                let rate = self.isInRoom ? 1 : PlaybackTempo.rate
                ready = await incoming.preroll(atRate: rate)
                if !ready, !Task.isCancelled, self.armed === transition { ready = await incoming.preroll(atRate: rate) }
            }
            guard !Task.isCancelled, self.armed === transition else { return }
            guard ready else {
                self.noteHandover(String(localized: "mix non pronto: dissolvenza semplice"))
                return self.abandon(transition)
            }
            await self.startOnTime(transition)
        }
    }

    /// The item that plays a mix. A whole mix (one file: the mix, then the song to its end at its
    /// level) plays as it is and comes in through its own stage, silent until `crossing`, then in over
    /// `fade`, on the sample; the same stage plays the next take-over out of this song. Nothing in it
    /// uses the audio mix's volume, which isn't held on an item with audio processing (the song came
    /// back at full level after a two-part item's seam). A mix alone (its whole file couldn't be made)
    /// plays in an item of two parts with volume ramps, as in 1.15: the equalizer's processing only
    /// when it is on.
    nonisolated private static func makeMixItem(for planned: PlannedTransition, crossing: Double,
                                                fade: Double) async -> (item: AVPlayerItem, fader: HandoverFader?, stage: SegueStage?)? {
        if planned.whole {
            let item = AVPlayerItem(url: planned.mix.url)
            guard let track = try? await item.asset.loadTracks(withMediaType: .audio).first else { return nil }
            let stage = SegueStage()
            stage.arm(SeguePlan.crossover(at: crossing, length: fade), side: .incoming)
            let parameters = AVMutableAudioMixInputParameters(track: track)
            parameters.audioTapProcessor = EqualizerTap.make(segue: stage)
            let audioMix = AVMutableAudioMix()
            audioMix.inputParameters = [parameters]
            item.audioMix = audioMix
            item.audioTimePitchAlgorithm = PlaybackTempo.pitchAlgorithm
            return (item, nil, stage)
        }
        guard let parts = await AutoMixPlayback.compose(mixURL: planned.mix.url, songURL: planned.file,
            length: planned.mix.length, join: planned.mix.join, incomingGain: planned.incomingGain,
            crossing: crossing, fade: fade) else { return nil }
        if EqualizerParameters.shared.isOn || SoundParameters.shared.needsProcessing {
            parts.mixPart.audioTapProcessor = EqualizerTap.make()
            parts.songPart.audioTapProcessor = EqualizerTap.make()
        }
        let audioMix = AVMutableAudioMix()
        audioMix.inputParameters = [parts.mixPart, parts.songPart]
        let item = AVPlayerItem(asset: parts.composition)
        item.audioMix = audioMix
        // At the songs' tempo (see `PlaybackTempo`): the mix's beats stay matched, faster or slower.
        item.audioTimePitchAlgorithm = PlaybackTempo.pitchAlgorithm
        return (item, nil, nil)
    }

    /// Output latency is included when deciding when to stop the outgoing player.
    private static var outputLatency: TimeInterval {
        let session = AVAudioSession.sharedInstance()
        return max(0, session.outputLatency) + max(0, session.ioBufferDuration)
    }

    /// How long before a rendered Segue's take-over its file's player starts (silent through its
    /// stage until then): at least two seconds, more where the sound leaves late (Bluetooth, CarPlay,
    /// AirPlay), up to the file's whole run before it (`SegueRender.crossing`). Started 0.35 s ahead,
    /// as before 1.36.18, the player came in late on an iPhone playing over Bluetooth (and busy: maps,
    /// a screen recording): it kept in step, but its first half second was never heard, and the
    /// playing song had already gone out by its stage, so every mix began with half a second of
    /// silence. Measured there, it needed about 1.2 s; the iOS figure for the output's delay can be
    /// smaller than the real one, so the margin is generous.
    static var takeOverRun: Double {
        min(SegueRender.crossing, max(2, 2 * outputLatency + 1.2))
    }

    /// How long before its start (on the playing song's clock) the file's player is set going: the
    /// sound's delay out of the device and some, so that its first frames leave in time.
    private static var scheduleLead: Double { max(0.4, outputLatency + 0.4) }

    /// Schedule the preloaded mix as in 1.15. The outgoing player stays audible until that
    /// moment and fades out with its volume; the rendered mix fades in over the same interval.
    private func startOnTime(_ transition: ArmedTransition) async {
        let handover = transition.planned.handover
        // Where the file's player starts in it (a rendered Segue's: `takeOverRun` before the take-over).
        let startAt = transition.startAt
        let outgoing = player
        while true {
            guard !Task.isCancelled, armed === transition, player === outgoing,
                  current?.id == transition.outgoingTrackID, karaokeMode == .off else { return abandon(transition) }
            guard outgoing.timeControlStatus == .playing, let item = outgoing.currentItem else {
                try? await Task.sleep(for: .milliseconds(250))
                continue
            }
            let wait = handover + startAt + itemOffset - item.currentTime().seconds
            // The playing song's fade out, armed seconds ahead (see `armOutgoingFade`).
            if transition.planned.segue != nil, wait <= Self.fadeLead { armOutgoingFade(transition, item: item) }
            let lead = Self.scheduleLead
            if wait <= lead { break }
            try? await Task.sleep(for: .seconds(min(wait - lead + 0.05, 1)))
        }
        guard let item = outgoing.currentItem, let timebase = item.timebase, transition.item != nil else {
            return abandon(transition)
        }
        let rate = CMTimebaseGetRate(timebase)
        let now = CMTimebaseGetTime(timebase).seconds
        let target = handover + startAt + itemOffset
        guard rate > 0, now.isFinite, now <= target + 0.02 else { return abandon(transition) }
        let delay = max(0, (target - now) / rate)
        let start = CMTimeAdd(CMClockGetTime(CMClockGetHostTimeClock()),
                              CMTime(seconds: delay, preferredTimescale: 1_000_000_000))
        // The mix plays at the songs' tempo; its fade, in the mix's own seconds, lasts that much less (or more).
        let tempo = isInRoom ? 1 : PlaybackTempo.rate
        // A rendered Segue's player waits prerolled where it starts: from there (an item time here would
        // seek it again and lose the preroll). The earlier way's mix starts at its beginning, as before.
        transition.player.setRate(tempo, time: transition.planned.segue != nil ? .invalid : .zero, atHostTime: start)
        transition.scheduled = true
        if let segue = transition.planned.segue {
            // A rendered Segue: the file starts with the playing song's own samples, so the two cross over
            // on the same music, in phase. The file comes in through its stage and the playing song goes
            // out through its own, both on the sample; neither tempo changes here.
            let offset = itemOffset
            let cross = handover + transition.crossing
            armOutgoingFade(transition, item: item)
            // In time: the fade was armed before the song's processing reached it. Otherwise (no stage,
            // or the processing already past it) the player's volume fades the song out at that moment.
            let staged = transition.fadeStage != nil && transition.fadeAhead > 0.05
            let run = transition.crossing - startAt
            let over = delay + (run + transition.fade) / Double(tempo)
            beginTransition(transition, outgoingFor: over + Self.outputLatency + 0.3)
            noteHandover(String(localized: "mix preparato") + " · " + Self.describe(segue.plan))
            let begin = run / Double(tempo), span = transition.fade / Double(tempo)
            fadeOutTask = Task {
                while !Task.isCancelled {
                    let elapsed = CMTimeSubtract(CMClockGetTime(CMClockGetHostTimeClock()), start).seconds - begin
                    if staged {
                        // Its stage has it silent by the crossover's end: the player's volume follows just
                        // after, so nothing of it is heard whatever became of the stage.
                        if elapsed >= span + 0.03 {
                            PlaybackVolume.shared.setLevel(0, for: outgoing)
                            break
                        }
                        try? await Task.sleep(for: .milliseconds(max(1, Int((span + 0.03 - elapsed) * 1000))))
                    } else {
                        PlaybackVolume.shared.setLevel(Float(max(0, min(1, 1 - elapsed / span))), for: outgoing)
                        if elapsed >= span { break }
                        try? await Task.sleep(for: .milliseconds(elapsed < 0 ? max(1, Int(-elapsed * 1000)) : 4))
                    }
                }
            }
            if LaunchScene.isActive {
                // How far the file is from the playing song as they cross (both counted from `handover`),
                // and how the playing song went out.
                let filePlayer = transition.player
                let ahead = transition.fadeAhead
                let latency = Self.outputLatency
                Task {
                    try? await Task.sleep(for: .seconds(over + 0.05))
                    let file = filePlayer.currentTime().seconds
                    let song = outgoing.currentTime().seconds - offset - handover
                    let margin = ahead.isFinite ? String(format: "%.2f", ahead) : "unknown"
                    print(String(format: "segue: take-over at %.2f s, %+.1f ms apart", cross, (file - song) * 1000)
                          + ", the playing song out by its \(staged ? "stage" : "player's volume") (armed \(margin) s ahead)"
                          + String(format: "; the file's player started %.2f s before it, %.0f ms after scheduling, output latency %.0f ms",
                                   run, delay * 1000, latency * 1000))
                }
            }
            return
        }
        let fade = transition.fade / Double(tempo)
        beginTransition(transition, outgoingFor: delay + fade + Self.outputLatency + 0.3)
        noteHandover(String(localized: "mix avviato senza controllo"))
        fadeOutTask = Task {
            while !Task.isCancelled {
                let elapsed = CMTimeSubtract(CMClockGetTime(CMClockGetHostTimeClock()), start).seconds
                PlaybackVolume.shared.setLevel(Float(max(0, min(1, 1 - elapsed / fade))), for: outgoing)
                if elapsed >= fade { break }
                try? await Task.sleep(for: .milliseconds(elapsed < 0 ? max(1, Int(-elapsed * 1000)) : 8))
            }
        }
    }

    /// How long before a rendered Segue's take-over the playing song's fade is armed. A song's audio is
    /// processed ahead of what is heard (half a second and more): armed as the take-over was set, the
    /// fade came after the sound it was meant for had been processed, and the song played on, doubled
    /// with the mix's file, for a fifth of a second before it was cut.
    private static let fadeLead = 4.0

    /// Arms the playing song's fade out for `transition`'s take-over on the stage its audio goes
    /// through now (once; again if its audio processing was made anew), by the song's own time.
    private func armOutgoingFade(_ transition: ArmedTransition, item: AVPlayerItem) {
        guard let stage = itemEffects.flatMap({ $0.item === item ? $0.segue : nil }) else { return }
        guard transition.fadeStage !== stage else { return }
        let cross = transition.planned.handover + transition.crossing
        transition.fadeAhead = cross + itemOffset - stage.processedTime
        stage.arm(SeguePlan.crossover(at: cross, length: transition.fade), side: .outgoing, offset: itemOffset)
        transition.fadeStage = stage
    }

    /// The last AutoMix handover and how it went, for Settings → Informazioni.
    private func noteHandover(_ text: String) {
        let time = Date.now.formatted(date: .omitted, time: .standard)
        UserDefaults.standard.set("\(time) · \(text)", forKey: Preferences.lastHandover)
    }

    /// The fader in the item's audio processing, if it has one (`itemEffects` are the current item's).
    private func handoverFader(of item: AVPlayerItem) -> HandoverFader? {
        guard let itemEffects, itemEffects.item === item else { return nil }
        return itemEffects.fader
    }

    /// The mix is starting: the next song becomes the current song (its player plays the mix and
    /// then the song), while the playing one runs to the handover and fades out (as
    /// `outgoingPlayer`), stopping `seconds` from now.
    private func beginTransition(_ transition: ArmedTransition, outgoingFor seconds: TimeInterval) {
        guard let item = transition.item else { return }
        let planned = transition.planned
        armed = nil
        armTask = nil
        let outgoing = player
        finishedCurrent = true
        fadeOutTask?.cancel()
        fadeOutTask = nil
        fadeInTask?.cancel()
        pendingFadeIn = nil
        outgoingPlayer = outgoing
        outgoingLength = current?.duration ?? 0
        mixHandover = true
        player = transition.player
        attach(transition.player)
        index += 1
        loadCurrent(crossfading: true, reason: .automatic, adopting: transition)
        let window = planned.segue.map { segue in
            TransitionMark(start: segue.result.windowStart, end: segue.result.windowEnd,
                           beat: segue.plan.tempo.map { 60 / max(40, $0) / segue.result.glide.outgoingRate })
        }
        mixItem = (item, planned.mix.length, planned.mix.join, planned.file, planned.label, window)
        itemOffset = planned.mix.length - planned.mix.join
        itemEffects = (item, planned.incomingGain, transition.fader, transition.stage)
        Task {
            try? await Task.sleep(for: .seconds(seconds))
            if self.outgoingPlayer === outgoing { self.endCrossfade(interrupted: false) }
        }
    }

    private func resetAutoMix() {
        autoMixTask?.cancel()
        autoMixTask = nil
        autoMixPair = nil
        autoMix = nil
        seguePlanned = nil
        segueNormalPair = nil
        // A live mix not yet heard is dropped; one under way plays on; one that is over is forgotten.
        if let session = segueSession, [.preparing, .ready, .running].contains(session.phase) {
            session.abandon()
            segueSession = nil
        } else if let session = segueSession, session.phase == .finished || session.phase == .abandoned {
            segueSession = nil
        }
        if autoMixNote != nil { autoMixNote = nil }
        disarm()
        // The engine's mix goes with its plan; the next song's own file, put in place, stays.
        if engineNext?.follow == .mix { follow(with: nil) }
    }

    /// The mix files that play or wait to (their names): kept when old ones are cleared.
    private var mixFilesInUse: Set<String> {
        var names: Set<String> = []
        for item in [player.currentItem, outgoingPlayer?.currentItem, armed?.item] {
            if let url = (item?.asset as? AVURLAsset)?.url { names.insert(url.lastPathComponent) }
        }
        if let autoMix {
            names.insert(autoMix.mix.url.lastPathComponent)
            if let voice = autoMix.voiceMix { names.insert(voice.lastPathComponent) }
        }
        if let armed { names.insert(armed.planned.mix.url.lastPathComponent) }
        for url in engine?.files ?? [] { names.insert(url.lastPathComponent) }
        return names
    }

    /// Drops the mix's waiting player.
    private func disarm() {
        armTask?.cancel()
        armTask = nil
        guard let armed else { return }
        // The playing song's fade, if it was armed already: it plays on as it is.
        armed.fadeStage?.disarm()
        armed.player.pause()
        armed.player.replaceCurrentItem(with: nil)
        self.armed = nil
    }

    /// The armed mix can't happen (paused or moved past it, the song changed): the song ends with
    /// a plain crossfade instead.
    private func abandon(_ transition: ArmedTransition) {
        guard armed === transition else { return }
        disarm()
        autoMix?.missed = true
        autoMixNote = String(localized: "Transizione saltata: dissolvenza semplice")
    }

    // MARK: Queue upkeep

    /// Keeps the music going: when few songs are left, appends a radio based on the current one.
    private func extendQueueIfNeeded() {
        guard autoRadio, queue.count - index <= 3, current?.isPodcastEpisode != true, !ListenTogether.shared.follows else { return }
        let generation = requests.queueGeneration
        Task {
            guard self.requests.isCurrentQueue(generation) else { return }
            await self.extendQueue()
        }
    }

    @discardableResult
    private func extendQueue() async -> Bool {
        // Radio follows a YouTube song: the user's own ones have none to ask for.
        var candidates: [Track] = []
        if let current { candidates.append(current) }
        candidates.append(contentsOf: queue.reversed())
        guard let seed = candidates.first(where: { $0.videoId != nil && !$0.isLocal })?.videoId else { return false }
        return await requests.extendQueue { generation in
            guard self.requests.isCurrentQueue(generation), !Task.isCancelled,
                  let found = try? await InnerTube.shared.radio(for: seed),
                  self.requests.isCurrentQueue(generation), !Task.isCancelled else { return false }
            let radio = HiddenArtists.shared.keep(found)
            let known = Set(self.queue.map(\.id))
            let skipLong = Preferences.skipsLongMixes
            let fresh = radio.filter { track in
                !known.contains(track.id) && !(skipLong && (track.duration ?? 0) > Preferences.longMixThreshold)
            }
            guard !fresh.isEmpty else { return false }
            let added = Array(fresh.prefix(30))
            self.unshuffledUpcoming.append(contentsOf: added)
            self.queue.append(contentsOf: self.shuffleEnabled ? added.shuffled() : added)
            self.offerUpcoming()
            return true
        }
    }

    /// Cache at most one upcoming native AAC file when iOS has spare energy.
    private func prefetchNext() {
        prefetchTask?.cancel()
        guard playWhenReady, !Self.isInBackground,
              EnergyPolicy.current.allowsSpeculativeWork else { return }
        prefetchLyrics()
        guard let track = nextTrack else { return }
        // An episode is far bigger than a song: it is only fetched when it plays.
        guard let videoId = track.videoId, !track.isPodcastEpisode, !track.isLocal else { return }
        // With AutoMix the next song's copy is made by `prepareAutoMix`, at the quality it will play.
        // An Opus song starts from its stream (its first seconds are prepared by PreparedPlayback).
        let needsCopy = Storage.localAudio(for: track) == nil && OpusPipeline.cachedFile(videoId: videoId) == nil
            && !mixesTransitions && !Preferences.initialStreamQuality.usesOpus
        let prefetchLoudness = Preferences.normalizesVolume
        guard needsCopy || prefetchLoudness else { return }
        let quality = Preferences.initialStreamQuality
        let generation = requests.loadGeneration
        prefetchTask = Task(priority: .utility) {
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.playWhenReady,
                  EnergyPolicy.current.allowsSpeculativeWork else { return }
            if prefetchLoudness {
                _ = await Loudness.shared.decibels(for: videoId)
            }
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.playWhenReady,
                  EnergyPolicy.current.allowsSpeculativeWork else { return }
            if needsCopy {
                _ = try? await Self.prepareCopy(videoId: videoId, quality: quality)
            }
        }
    }

    /// Loads the lyrics (often already fetched during the previous song) and starts translating them,
    /// so both are ready when the lyrics panel opens.
    private func loadLyrics(for track: Track) {
        lyricsTask?.cancel()
        LyricsTranslator.shared.show([])
        if let prefetched = prefetchedLyrics[track.id] {
            showLyrics(prefetched)
            return
        }
        lyrics = .loading
        lyricsTask = Task {
            let result = await LyricsService.shared.lyrics(for: track)
            guard !Task.isCancelled, self.current?.id == track.id else { return }
            self.showLyrics(result)
        }
    }

    private func showLyrics(_ result: LyricsState) {
        lyrics = result
        if case .synced(let lines) = result { LyricsTranslator.shared.show(lines) }
    }

    /// Fetches the next song's lyrics, and translates them, while this one plays.
    private func prefetchLyrics() {
        lyricsPrefetchTask?.cancel()
        guard playWhenReady, EnergyPolicy.current.allowsSpeculativeWork, let upNext = nextTrack else { return }
        guard prefetchedLyrics[upNext.id] == nil, !upNext.isPodcastEpisode else { return }
        let generation = requests.loadGeneration
        lyricsPrefetchTask = Task {
            let result = await LyricsService.shared.lyrics(for: upNext)
            // A network error also reads as "unavailable": leave it to be fetched again.
            guard !Task.isCancelled, self.requests.isCurrentLoad(generation), self.playWhenReady,
                  EnergyPolicy.current.allowsSpeculativeWork, result != .unavailable else { return }
            if self.prefetchedLyrics.count >= 20 { self.prefetchedLyrics.removeAll() }
            self.prefetchedLyrics[upNext.id] = result
            if case .synced(let lines) = result { LyricsTranslator.shared.prefetch(lines) }
        }
    }

    /// The system's player is told of the song before its cover is here (see `updateNowPlayingInfo`): on iOS 27 with the
    /// cover's name already, as its picture is waited for (`SystemCover`); before that it's told again once it comes.
    private func loadArtwork(for track: Track) {
        artworkTask?.cancel()
        coverTrackID = track.id
        let source = ArtworkLoader.source(of: track)
        if systemCover.show(source?.absoluteString) { nowPlayingArtwork = nil }
        guard let source else {
            coverPicture = nil
            return
        }
        var asked = Task { await ArtworkLoader.picture(at: source) }
        coverPicture = asked
        artworkTask = Task {
            var picture = await asked.value
            var failures = 0
            while picture == nil {
                guard !Task.isCancelled else { return }
                systemCover.failed()
                failures += 1
                guard let wait = SystemCover.wait(after: failures) else { return }
                try? await Task.sleep(for: .seconds(wait))
                guard !Task.isCancelled else { return }
                asked = Task { await ArtworkLoader.picture(at: source) }
                picture = await asked.value
            }
            guard !Task.isCancelled, let picture else { return }
            if systemCover.came() { coverPicture = asked }
            nowPlayingArtwork = Self.makeArtwork(picture)
            // The widgets' cover too (written with the update below).
            WidgetFeed.shared.artwork(picture, for: track.id)
            updateNowPlayingInfo()
            let artwork = await ArtworkLoader.shared.look(of: picture)
            guard !Task.isCancelled else { return }
            backdrop = artwork.backdrop
            if Preferences.dynamicColorsEnabled, let tint = artwork.tint {
                artworkColor = Color(uiColor: tint)
            } else {
                artworkColor = Self.defaultTint
            }
        }
    }

    // MARK: System integration

    private func activateSession() {
        let session = AVAudioSession.sharedInstance()
        // Recording normally restores this category itself. Reclaim it before playback too, so
        // a failed restoration or audio-services reset cannot leave music on a recording route.
        try? session.setCategory(.playback, mode: .default)
        try? session.setActive(true)
        #if canImport(NowPlaying) && !targetEnvironment(macCatalyst)
        if #available(iOS 27, *), let system = systemNowPlayingBox as? SystemNowPlaying {
            system.claim()
        }
        #endif
    }

    /// Moves the time and state observers to the player of the current song.
    private func attach(_ newPlayer: AVPlayer) {
        PlaybackVolume.shared.register(newPlayer)
        if let observedPlayer, let timeObserver {
            observedPlayer.removeTimeObserver(timeObserver)
        }
        playerCancellables.removeAll()
        observedPlayer = newPlayer
        timeObserver = newPlayer.addPeriodicTimeObserver(
            forInterval: CMTime(seconds: 0.25, preferredTimescale: 600), queue: .main
        ) { time in
            let seconds = time.seconds
            MainActor.assumeIsolated {
                // Without an item, it is the last song's time, told once more after the next one was asked for.
                guard !self.onEngine, self.player.currentItem != nil, self.pendingStartTime == nil else { return }
                if let place = self.takenOver, place.item === self.player.currentItem {
                    // Its start, told before it gets to the place asked for: the place shown stays.
                    if seconds < 0.5 { return }
                    self.takenOver = nil
                }
                self.tick(seconds)
            }
        }
        newPlayer.publisher(for: \.timeControlStatus)
            .receive(on: DispatchQueue.main)
            .sink { [weak newPlayer] status in
                guard let newPlayer, newPlayer === self.player, !self.onEngine else { return }
                guard self.recognitionAudio == nil else { return }
                self.requestedSeek?.setPlaying(status == .playing, now: ProcessInfo.processInfo.systemUptime)
                // While the next song loads during a crossfade, the previous one is still audible.
                self.isPlaying = status != .paused || self.outgoingPlayer != nil
                if status == .playing {
                    self.isLoading = false
                    self.startPendingFades()
                    self.startupMetrics.playing(self.requests.loadGeneration)
                    self.noteStartupDetails(self.requests.loadGeneration)
                    self.startDeferredPreparation()
                }
                self.watchStall(status, player: newPlayer)
                self.updateNowPlayingInfo()
            }
            .store(in: &playerCancellables)
    }

    /// A song left waiting for its stream (AVPlayer predicting it can't keep up, which a song played
    /// faster than YouTube sends it never does) gets going again after a few seconds: from its local
    /// copy when there is one (sooner, then), else from a fresh link to its stream, where it was; once per
    /// song. An Opus stream that stopped coming leaves its place to AAC, at once when it has given up.
    /// When YouTube refuses all of it, the player says so rather than stay silent, and soon: that is usually
    /// known before the music runs out (see `cutSong`).
    private func watchStall(_ status: AVPlayer.TimeControlStatus, player watched: AVPlayer) {
        stallTask?.cancel()
        guard status == .waitingToPlayAtSpecifiedRate,
              watched.reasonForWaitingToPlay == .toMinimizeStalls || cutSong?.trackID == current?.id,
              playWhenReady, let track = current, let item = watched.currentItem,
              let url = (item.asset as? AVURLAsset)?.url, !url.isFileURL else { return }
        let opus = opusPlayback?.item === item ? opusPlayback?.stream : nil
        guard opus != nil || url.scheme != OpusStream.scheme else { return }
        stallTask = Task {
            let isKnown = self.localFile?.trackID == track.id || self.cutSong?.trackID == track.id
            if opus?.failure == nil { try? await Task.sleep(for: .seconds(isKnown ? 1 : 8)) }
            guard !Task.isCancelled, self.player === watched, watched.currentItem === item, self.current?.id == track.id,
                  watched.timeControlStatus == .waitingToPlayAtSpecifiedRate, self.playWhenReady else { return }
            if opus != nil { return self.playAAC(insteadOf: item, track: track) }
            if let local = self.localFile, local.trackID == track.id {
                self.localFile = nil
                self.switchItem(to: AVPlayerItem(url: local.url), label: local.label, track: track)
                return
            }
            guard self.stallReloaded != track.id, let videoId = track.videoId else {
                // Still stuck after a reload. The whole file plays even where its stream doesn't; refused too, the
                // song can't be had. With the network slow or gone neither is known: it may still come.
                if let cut = self.cutSong, cut.trackID == track.id, cut.reloaded { return self.giveUpCut(track, on: watched) }
                var copy: (url: URL, label: String)?, isRefused = false
                do {
                    if let videoId = track.videoId {
                        copy = try await Self.prepareCopy(videoId: videoId, quality: Preferences.streamingQuality)
                    }
                } catch {
                    isRefused = (error as? URLError)?.code == .badServerResponse
                }
                guard !Task.isCancelled, self.player === watched, watched.currentItem === item, self.current?.id == track.id,
                      watched.timeControlStatus == .waitingToPlayAtSpecifiedRate, self.playWhenReady else { return }
                if let copy {
                    self.switchItem(to: AVPlayerItem(url: copy.url), label: copy.label, track: track)
                } else if isRefused {
                    self.giveUpCut(track, on: watched)
                } else {
                    // Play what is buffered rather than wait for ever.
                    watched.playImmediately(atRate: watched.defaultRate > 0 ? watched.defaultRate : 1)
                }
                return
            }
            self.stallReloaded = track.id
            await StreamResolver.shared.invalidate(videoId)
            guard let stream = try? await StreamResolver.shared.stream(for: videoId, quality: .high),
                  self.player === watched, watched.currentItem === item, self.current?.id == track.id else { return }
            self.switchItem(to: AVPlayerItem(url: stream.url), label: stream.label, track: track)
            // Its other links were refused: whether this one is too is asked now, not when it stops.
            if self.cutSong?.trackID == track.id { self.prepareCurrentAudio(for: track) }
        }
    }

    private func observeNotifications() {
        NotificationCenter.default.publisher(for: AVPlayerItem.didPlayToEndTimeNotification)
            .receive(on: DispatchQueue.main)
            .sink { note in
                guard let item = note.object as? AVPlayerItem else { return }
                if item === self.player.currentItem {
                    // Where an Opus stream that failed leaves off, not the song's end.
                    if let opus = self.opusPlayback, opus.item === item, opus.stream.failure != nil, let track = self.current {
                        return self.playAAC(insteadOf: item, track: track)
                    }
                    self.itemFinished()
                } else if let outgoing = self.outgoingPlayer, item === outgoing.currentItem {
                    self.endCrossfade(interrupted: false)
                }
            }
            .store(in: &cancellables)

        // A stream that stalls right at its end has simply finished.
        NotificationCenter.default.publisher(for: AVPlayerItem.playbackStalledNotification)
            .receive(on: DispatchQueue.main)
            .sink { note in
                guard (note.object as? AVPlayerItem) === self.player.currentItem,
                      self.progress.duration > 0,
                      self.progress.currentTime >= self.progress.duration - 3 else { return }
                self.itemFinished()
            }
            .store(in: &cancellables)

        NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)
            .receive(on: DispatchQueue.main)
            .sink { note in self.handleInterruption(note) }
            .store(in: &cancellables)

        NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification)
            .receive(on: DispatchQueue.main)
            .sink { note in
                self.handleRouteChange(note)
                // Headphones that render spatial audio came or went: the remix follows them.
                if Preferences.seaglassSpatialEnabled { self.updateSeaglassSpatial() }
            }
            .store(in: &cancellables)

        // Spatial audio switched in Control Center: the system says so, and the players are told again
        // when the route's spatial audio is no longer what it was (see `refreshSpatialization`). Closing
        // Control Center brings the app back: a change the system didn't announce is caught then.
        NotificationCenter.default.publisher(for: AVAudioSession.spatialPlaybackCapabilitiesChangedNotification)
            .merge(with: NotificationCenter.default.publisher(for: AVAudioSession.renderingModeChangeNotification))
            .receive(on: DispatchQueue.main)
            .debounce(for: .milliseconds(200), scheduler: DispatchQueue.main)
            .sink { _ in self.refreshSpatialization() }
            .store(in: &cancellables)
        NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)
            .receive(on: DispatchQueue.main)
            .sink { _ in self.refreshSpatialization() }
            .store(in: &cancellables)

        // Reading thermalState enables its change notifications on iOS.
        _ = EnergyPolicy.current
        NotificationCenter.default.publisher(for: ProcessInfo.thermalStateDidChangeNotification)
            .merge(with: NotificationCenter.default.publisher(for: .NSProcessInfoPowerStateDidChange))
            .receive(on: DispatchQueue.main)
            .sink { _ in self.applyEnergyBudget() }
            .store(in: &cancellables)

        NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)
            .receive(on: DispatchQueue.main)
            .sink { _ in
                guard Self.isInBackground else { return }
                self.stopPreparationWork()
                StemSeparator.releaseEngine()
            }
            .store(in: &cancellables)
        NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)
            .receive(on: DispatchQueue.main)
            .sink { _ in
                guard self.playWhenReady, let track = self.current, self.player.currentItem != nil || self.onEngine else { return }
                if self.karaokeMode != .off, !self.isPlayingStems { self.startKaraoke() }
                else { self.prepareCurrentAudio(for: track) }
                self.startSeaglassSpatial()
                self.prefetchNext()
                self.prepareAutoMix()
            }
            .store(in: &cancellables)

        // A separation the app was closed in the middle of shows up in Settings → Karaoke.
        StemSeparator.noteInterruptedRun()
        StemSeparator.removeLegacyModel()
        // The karaoke model takes a few hundred MB: give it back when iOS asks for memory
        // (after the separation in progress, if any).
        NotificationCenter.default.publisher(for: UIApplication.didReceiveMemoryWarningNotification)
            .sink { _ in StemSeparator.releaseEngine() }
            .store(in: &cancellables)
    }

    private func tick(_ itemTime: TimeInterval) {
        guard itemTime.isFinite else { return }
        // In an AutoMix item, the song's own time.
        let seconds = max(0, itemTime - itemOffset)
        if let mix = mixItem, streamInfo == "AutoMix", itemTime >= mix.length {
            streamInfo = mix.label
            if LaunchScene.isActive { print(String(format: "segue: joined the next song's own samples at %.2f s", mix.join)) }
        }
        if let playing = engineSong, let mix = playing.mix, streamInfo == "AutoMix", seconds >= mix.until {
            streamInfo = engineLabel(playing)
        }
        let delta = seconds - lastTick
        lastTick = seconds
        progress.currentTime = seconds
        // The lock screen's position, moved on by the system since it was sent: sent again when it
        // strays from the song's (with the tempo changed, or after anything that moved the song).
        if let reported = reportedPosition, isSounding {
            let shown = reported.elapsed
                + (reported.playing ? (ProcessInfo.processInfo.systemUptime - reported.at) * reported.rate : 0)
            if abs(shown - seconds) > 0.75 { updateNowPlayingInfo() }
        }
        if abs(seconds - (resumePoint?.time ?? 0)) >= 5 || resumePoint?.track.id != current?.id {
            rememberPosition(seconds)
        }

        // YouTube's audio files often report a wrong (even doubled) length to AVPlayer,
        // so the catalogue length wins; the file's own length is only a fallback.
        let itemLength = (onEngine ? engineSong?.playable.seconds : player.currentItem?.duration.seconds) ?? 0
        let length = current?.duration ?? (itemLength.isFinite && itemLength > 0 ? itemLength : 0)
        if length > 0, abs(progress.duration - length) > 0.5 {
            progress.duration = length
            updateNowPlayingInfo()
        }
        let mark = transitionMark(length: length)
        if progress.transitionMark != mark { progress.transitionMark = mark }
        if isSounding, delta > 0, delta < 1.5 {
            scrobbler.addListeningTime(delta, trackLength: progress.duration)
            ListeningLog.shared.addListened(delta)
        }

        guard length > 0, !finishedCurrent, isSounding else { return }
        let remaining = length - seconds
        if onEngine {
            followEngine(at: seconds, length: length)
            // The engine tells the end of the file itself; what is left is one that goes on in silence.
            if onEngine, remaining < -1.5, !engineEnd(length).isKnown { itemFinished() }
            return
        }
        if let planned = seguePlanned, planned.trackID == current?.id, canCrossfade, outgoingPlayer == nil,
           index + 1 < queue.count, queue[index + 1].id == planned.nextID {
            followSegue(planned, at: seconds)
        } else if let planned = plannedTransition(), canCrossfade {
            followPlan(planned, at: seconds)
        } else if let current, index + 1 < queue.count, segueNormalPair == "\(current.id)>\(queue[index + 1].id)" {
            // Plain playback, as the policy decided: the next song when this one ends.
        } else {
            let crossfade = plainCrossfadeSeconds
            if crossfade > 0, outgoingPlayer == nil, canCrossfade, length > crossfade * 3 {
                if remaining <= crossfade + Self.crossfadeLead {
                    beginCrossfade(remaining: max(0.5, remaining), length: length)
                    return
                }
                // One to download waits for this one's last minute, as on Seaglass's engine.
                if remaining < 60, !mixesTransitions, let next = nextTrack { prepareCrossfade(into: next) }
            }
        }
        if remaining < -1.5 {
            // The file keeps "playing" silence past the real end.
            itemFinished()
        }
    }

    /// A moment after a song starts: Opus's first byte and first decoded audio, and the first
    /// audio through the item's audio processing (see `PlaybackStartupMetrics`).
    private func noteStartupDetails(_ generation: UUID) {
        let timing = (opusPlayback?.stream ?? engineSong?.playable.stream)?.timing
        let fader = player.currentItem.flatMap { handoverFader(of: $0) }
        Task {
            try? await Task.sleep(for: .seconds(1))
            self.startupMetrics.details(generation, firstByte: timing?.firstByte, firstDecoded: timing?.firstAudio,
                                        firstAudio: fader?.firstProcessed)
        }
    }

    /// Saves the current song and position for the Home's "Riprendi" card.
    private func rememberPosition(_ seconds: TimeInterval) {
        guard let track = current, let videoId = track.videoId, seconds.isFinite, seconds >= 0 else { return }
        // An episode resuming hasn't jumped to its saved place yet: that place stays.
        if track.isPodcastEpisode {
            guard pendingStartTime == nil else { return }
            PodcastLibrary.shared.note(position: seconds, length: track.duration, of: videoId)
        }
        let point = ResumePoint(track: track, time: seconds)
        resumePoint = point
        UserDefaults.standard.set(try? JSONEncoder().encode(point), forKey: Self.resumeKey)
    }

    /// Headphones going away (both AirPods out of the ears or in their case, Bluetooth headphones
    /// switched off or out of range, a wired pair unplugged) pause the music instead of moving it
    /// to the speaker; when they come back within half an hour, it carries on. Taking out a single
    /// AirPod, or Beats with ear detection, sends pause and play as remote commands instead
    /// (see `configureRemoteCommands`).
    ///
    /// Whatever reason iOS gives for the change (not always "old device unavailable"), what counts is
    /// the sound moving from somewhere else to the iPhone itself. A route still settling (no output
    /// yet) is looked at again a moment later. The last change is kept for Settings → Informazioni.
    private func handleRouteChange(_ note: Notification) {
        guard recognitionAudio == nil else {
            lastOutputs = Self.outputs(AVAudioSession.sharedInstance().currentRoute)
            return
        }
        let raw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt
        let reason = raw.flatMap(AVAudioSession.RouteChangeReason.init(rawValue:))
        let previous = (note.userInfo?[AVAudioSessionRouteChangePreviousRouteKey] as? AVAudioSessionRouteDescription)
            .map(Self.outputs) ?? lastOutputs
        let current = Self.outputs(AVAudioSession.sharedInstance().currentRoute)
        lastOutputs = current
        var action = String(localized: "nessuna azione")
        if Self.isAway(previous), playWhenReady {
            if current.isEmpty {
                // Still switching: decide once there is an output.
                routeSettling = true
                Task {
                    try? await Task.sleep(for: .milliseconds(600))
                    self.routeSettling = false
                    let settled = Self.outputs(AVAudioSession.sharedInstance().currentRoute)
                    self.lastOutputs = settled
                    guard self.playWhenReady, Self.isOnPhone(settled) else { return }
                    self.pauseForHeadphones()
                    self.noteRouteChange(reason, from: previous, to: settled, action: String(localized: "in pausa"))
                }
                action = String(localized: "in attesa")
            } else if Self.isOnPhone(current) {
                pauseForHeadphones()
                action = String(localized: "in pausa")
            }
        } else if let paused = pausedForHeadphones, Self.isAway(current), !playWhenReady,
                  Date.now.timeIntervalSince(paused) > 2, Date.now.timeIntervalSince(paused) < 30 * 60 {
            resumeHere()
            action = String(localized: "ripresa")
        }
        noteRouteChange(reason, from: previous, to: current, action: action)
    }

    private func pauseForHeadphones() {
        pauseHere()
        pausedForHeadphones = .now
    }

    /// The outputs of a route: their kind and name.
    private static func outputs(_ route: AVAudioSessionRouteDescription) -> [(kind: AVAudioSession.Port, name: String)] {
        route.outputs.map { ($0.portType, $0.portName) }
    }

    /// Playing on the iPhone itself (its speaker or earpiece).
    private static func isOnPhone(_ outputs: [(kind: AVAudioSession.Port, name: String)]) -> Bool {
        !outputs.isEmpty && outputs.allSatisfy { $0.kind == .builtInSpeaker || $0.kind == .builtInReceiver }
    }

    /// Playing somewhere else: headphones, AirPods, a Bluetooth or AirPlay speaker, the car.
    private static func isAway(_ outputs: [(kind: AVAudioSession.Port, name: String)]) -> Bool {
        !outputs.isEmpty && !isOnPhone(outputs)
    }

    private func noteRouteChange(_ reason: AVAudioSession.RouteChangeReason?, from previous: [(kind: AVAudioSession.Port, name: String)],
                                 to current: [(kind: AVAudioSession.Port, name: String)], action: String) {
        let names = { (outputs: [(kind: AVAudioSession.Port, name: String)]) -> String in
            outputs.isEmpty ? "—" : outputs.map(\.name).joined(separator: ", ")
        }
        let time = Date.now.formatted(date: .omitted, time: .standard)
        let text = "\(time) · \(names(previous)) → \(names(current)) (\(reason.map { "\($0.rawValue)" } ?? "?")) · \(action)"
        UserDefaults.standard.set(text, forKey: Preferences.lastRouteChange)
    }

    /// The system took the sound away from a room that was heard here.
    private var interruptedRoom = false

    private func handleInterruption(_ note: Notification) {
        guard recognitionAudio == nil else { return }
        guard let rawType = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: rawType) else { return }
        if type == .began {
            requestedSeek?.setPlaying(false, now: ProcessInfo.processInfo.systemUptime)
            stopPreparationWork()
            endCrossfade()
            // A room, playing or not, does without this device until the sound is given back.
            if let room = ListenTogether.shared.room.info, !room.pausedForMe { interruptedRoom = ListenTogether.shared.pausesHere(true) }
            engine?.interrupt()
            return
        }
        let wasInRoom = interruptedRoom
        interruptedRoom = false
        guard let rawOptions = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt,
              AVAudioSession.InterruptionOptions(rawValue: rawOptions).contains(.shouldResume) else { return }
        if wasInRoom, ListenTogether.shared.pausesHere(false) { return }
        guard playWhenReady else { return }
        startHere()
    }

    private func configureRemoteCommands(_ center: MPRemoteCommandCenter) {
        center.playCommand.addTarget { _ in
            Task { @MainActor in self.resume() }
            return .success
        }
        center.pauseCommand.addTarget { _ in
            Task { @MainActor in self.pause() }
            return .success
        }
        center.togglePlayPauseCommand.addTarget { _ in
            Task { @MainActor in self.togglePlayPause() }
            return .success
        }
        center.nextTrackCommand.addTarget { _ in
            Task { @MainActor in self.next() }
            return .success
        }
        center.previousTrackCommand.addTarget { _ in
            Task { @MainActor in self.previous() }
            return .success
        }
        center.changePlaybackPositionCommand.addTarget { event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            let position = event.positionTime
            Task { @MainActor in self.seek(to: position) }
            return .success
        }
        // For episodes (see `updateNowPlayingInfo`): the lock screen then shows -15 / +30 instead of
        // previous / next.
        center.skipBackwardCommand.preferredIntervals = [15]
        center.skipBackwardCommand.addTarget { _ in
            Task { @MainActor in self.skip(by: -15) }
            return .success
        }
        center.skipForwardCommand.preferredIntervals = [30]
        center.skipForwardCommand.addTarget { _ in
            Task { @MainActor in self.skip(by: 30) }
            return .success
        }
        center.skipBackwardCommand.isEnabled = false
        center.skipForwardCommand.isEnabled = false
        // CarPlay's (see `tellModes`).
        center.changeRepeatModeCommand.addTarget { event in
            guard let event = event as? MPChangeRepeatModeCommandEvent else { return .commandFailed }
            let mode: RepeatMode = event.repeatType == .one ? .one : event.repeatType == .all ? .all : .off
            Task { @MainActor in self.setRepeat(mode) }
            return .success
        }
        center.changeShuffleModeCommand.addTarget { event in
            guard let event = event as? MPChangeShuffleModeCommandEvent else { return .commandFailed }
            let isOn = event.shuffleType != .off
            Task { @MainActor in self.setShuffle(isOn) }
            return .success
        }
        center.changeRepeatModeCommand.isEnabled = false
        center.changeShuffleModeCommand.isEnabled = false
    }

    private func updateNowPlayingInfo() {
        // Whatever changed the song: it isn't shown without its cover, nor with the last one's.
        if let track = current, track.id != coverTrackID { loadArtwork(for: track) }
        // The widgets follow the same changes; they write only when what they show changes.
        WidgetFeed.shared.update(track: current, isPlaying: isPlaying)
        #if canImport(NowPlaying) && !targetEnvironment(macCatalyst)
        if #available(iOS 27, *), let system = systemNowPlayingBox as? SystemNowPlaying {
            let model = system.model
            guard let track = current else {
                model.title = ""
                return
            }
            if let id = systemCover.id, let picture = coverPicture {
                if model.cover?.id != id { model.cover = SystemPicture(id: id, picture: picture) }
            } else if model.cover != nil {
                model.cover = nil
            }
            model.contentID = track.id
            model.title = track.title
            model.artist = track.artist
            model.album = track.album
            model.duration = progress.duration
            model.isPlaying = isSounding
            model.rate = playbackRate
            model.isEpisode = track.isPodcastEpisode
            model.elapsed = progress.currentTime
            model.timestamp = .now
            reportedPosition = (progress.currentTime, ProcessInfo.processInfo.systemUptime, model.isPlaying, Double(playbackRate))
            return
        }
        #endif
        let center = MPNowPlayingInfoCenter.default()
        guard let track = current else {
            center.nowPlayingInfo = nil
            return
        }
        let commands = MPRemoteCommandCenter.shared()
        if commands.skipForwardCommand.isEnabled != track.isPodcastEpisode {
            commands.skipForwardCommand.isEnabled = track.isPodcastEpisode
            commands.skipBackwardCommand.isEnabled = track.isPodcastEpisode
        }
        let rate = Double(playbackRate)
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artist,
            MPMediaItemPropertyPlaybackDuration: progress.duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: progress.currentTime,
            MPNowPlayingInfoPropertyPlaybackRate: isSounding ? rate : 0.0,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: rate,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
        ]
        if let album = track.album { info[MPMediaItemPropertyAlbumTitle] = album }
        if let nowPlayingArtwork { info[MPMediaItemPropertyArtwork] = nowPlayingArtwork }
        center.nowPlayingInfo = info
        reportedPosition = (progress.currentTime, ProcessInfo.processInfo.systemUptime,
                            isSounding, rate)
    }

    /// Repeat and random order as they are, for CarPlay's buttons, which the system draws. Only in the car: no other of
    /// the system's players shows them.
    private func tellModes() {
        #if canImport(NowPlaying) && !targetEnvironment(macCatalyst)
        if #available(iOS 27, *), let system = systemNowPlayingBox as? SystemNowPlaying {
            system.model.modes = isInCar ? (repeatMode, shuffleEnabled) : nil
            return
        }
        #endif
        let commands = MPRemoteCommandCenter.shared()
        commands.changeRepeatModeCommand.isEnabled = isInCar
        commands.changeShuffleModeCommand.isEnabled = isInCar
        guard isInCar else { return }
        switch repeatMode {
        case .off: commands.changeRepeatModeCommand.currentRepeatType = .off
        case .all: commands.changeRepeatModeCommand.currentRepeatType = .all
        case .one: commands.changeRepeatModeCommand.currentRepeatType = .one
        }
        commands.changeShuffleModeCommand.currentShuffleType = shuffleEnabled ? .items : .off
    }

    /// Built outside the main actor: the system calls the handler on a background queue.
    nonisolated private static func makeArtwork(_ image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { _ in image }
    }
}

// MARK: Motore Seaglass

/// A song on Seaglass's own engine.
private struct EngineTrack {
    /// Tells this start of the song from another one.
    let id = UUID()
    let trackID: String
    /// Its own file or stream (its length is filled in once read, for a song that came with a mix).
    var playable: EnginePlayable
    /// The song from it, to go back to when the karaoke is turned off.
    var song: EngineSong
    /// The mix that brought it in: the song's time where its own file goes on, and the mix's window.
    var mix: (until: Double, window: TransitionMark?)?
    /// Its voice and backing, when they play in its place: for the karaoke, or around the listener.
    var parts: EngineParts?
    var isParts: Bool { parts != nil }
}

/// A song's voice and backing, separated for the karaoke.
private struct EngineParts: Sendable {
    let trackID: String
    let stems: StemFiles
    /// How much later (seconds) its music is in them than in `file`, the song's own.
    let offset: Double
    let file: URL

    func song(gain: Float) -> EngineSong { .parts(stems, trackID: trackID, gain: gain, offset: offset) }
}

/// What was put in place to follow the song on the engine.
private struct EngineArrival {
    /// The two songs, "current>next".
    let pair: String
    let follow: EngineFollow
    let next: EngineNext
    let track: EngineTrack
    /// "Avanti" mixing into the next song: the playing song's time where it starts.
    var skipAt: Double?
}

/// Seaglass's own engine in the player's place (Impostazioni › Audio › Motore audio). It plays what is on
/// the device and the Opus streams, and joins the songs itself, on the exact sample: AutoMix's mixes, the
/// crossfade, or one song after the other. What it can't play (Dolby, five channels, AAC streams)
/// and what goes wrong is AVPlayer's, as ever.
private extension PlayerController {
    var onEngine: Bool { engineSong != nil }

    /// Music is coming out, whatever plays it.
    var isSounding: Bool { onEngine ? engine?.state == .playing && engine?.isWaiting == false : player.timeControlStatus == .playing }

    func wantsEngine(for track: Track) -> Bool {
        Preferences.audioEngineSetting == .seaglass && engineFailures < 3
    }

    func ownEngine() -> SeaglassEngine {
        if let engine { return engine }
        let renderer = EngineRenderer()
        let made = SeaglassEngine(output: EngineOutputs.system(renderer: renderer), renderer: renderer)
        made.stateChanged = { self.engineStateChanged($0) }
        made.timeChanged = { time in
            guard self.onEngine else { return }
            self.tick(time)
        }
        // Its stream is late: as a song still loading.
        made.waitingChanged = { waits in
            guard self.onEngine else { return }
            self.isLoading = waits
            self.updateNowPlayingInfo()
            self.watchEngineStall(waits)
        }
        made.arrived = { self.engineArrived($0) }
        made.loopChanged = { self.engineLoopChanged($0) }
        made.finished = {
            guard self.onEngine else { return }
            self.itemFinished()
        }
        made.failed = { self.engineFailed($0, at: $1) }
        // Once the engine is done with it: the song may leave it.
        made.surroundRefused = { Task { self.surroundRefused() } }
        made.nextFailed = { message in
            self.noteEngine(message)
            if self.engineNext?.follow == .mix { self.autoMix?.missed = true }
            self.engineNextFile = nil
            self.follow(with: nil)
        }
        made.mayRecover = {
            // The headphones have just gone: whether that is a pause is being decided (see `handleRouteChange`).
            let now = Self.outputs(AVAudioSession.sharedInstance().currentRoute)
            return !self.routeSettling && !(Self.isAway(self.lastOutputs) && Self.isOnPhone(now))
        }
        PlaybackVolume.shared.follow { [weak made] in made?.setLevel($0) }
        engine = made
        applyEffects()
        return made
    }

    /// Why a song isn't on the engine, for Impostazioni › Diagnostica.
    func noteEngine(_ reason: String) {
        let time = Date.now.formatted(date: .omitted, time: .standard)
        UserDefaults.standard.set("\(time) · \(current?.title ?? "—") · \(reason)", forKey: Preferences.lastEngineFallback)
        if LaunchScene.isActive { print("engine: \(reason)") }
    }

    // MARK: Starting

    /// A song's file, when the engine plays it.
    func engineFile(_ url: URL, label: String?, track: Track) async -> EnginePlayable? {
        guard wantsEngine(for: track), url.isFileURL else { return nil }
        do {
            // The user's own files say what they are: "FLAC 24 bit / 96 kHz".
            return try await EnginePlayable.file(url, label: track.isLocal ? nil : label)
        } catch {
            noteEngine(String(describing: error))
            return nil
        }
    }

    /// Takes over a song made ready for AVPlayer: its stream, or its file.
    func startOnEngine(_ prepared: PreparedPlayback.Result, track: Track, generation: UUID) async -> Bool {
        guard wantsEngine(for: track) else { return false }
        let playable: EnginePlayable?
        if let opus = prepared.opus {
            opus.resume()
            playable = .stream(opus, label: prepared.label)
        } else if let url = (prepared.player.currentItem?.asset as? AVURLAsset)?.url {
            playable = await engineFile(url, label: prepared.label, track: track)
        } else {
            playable = nil
        }
        guard await startOnEngine(playable, track: track, generation: generation) else { return false }
        prepared.player.replaceCurrentItem(with: nil)
        return true
    }

    /// Starts a song on the engine. False when AVPlayer has to play it; true too when another song was
    /// asked for meanwhile: there is nothing left to do for this one.
    func startOnEngine(_ playable: EnginePlayable?, track: Track, generation: UUID) async -> Bool {
        guard !Task.isCancelled, requests.isCurrentLoad(generation) else {
            playable?.cancel()
            return true
        }
        guard let playable, wantsEngine(for: track) else { return false }
        let engine = ownEngine()
        player.pause()
        let started = EngineTrack(trackID: track.id, playable: playable, song: playable.song(trackID: track.id, gain: 1))
        engineSong = started
        countWhole(playable)
        await waitForGain(of: track)
        // Another song, or the microphone (see `reserveAudioForMusicRecognition`), was asked for meanwhile.
        let isCurrent = { self.requests.isCurrentLoad(generation) && self.engineSong?.id == started.id }
        let giveWay = { if self.engineSong?.id == started.id { self.leaveEngine() } }
        guard isCurrent(), let song = engineSong?.song else {
            giveWay()
            return true
        }
        engine.setTone(engineTone)
        updateSurround()
        applyEffects()
        do {
            try await engine.load(song, rate: playable.rate, at: max(0, pendingStartTime ?? 0))
        } catch {
            guard isCurrent(), !(error is CancellationError) else {
                giveWay()
                return true
            }
            noteEngine(String(describing: error))
            engineFailures += 1
            leaveEngine(keepingStream: true)
            return false
        }
        guard isCurrent() else {
            giveWay()
            return true
        }
        isLoading = false
        failuresInARow = 0
        engineFailures = 0
        streamInfo = engineLabel(started)
        startupMetrics.itemReady(generation)
        deferredPreparation = (generation, track)
        noteStart(of: track)
        pendingStartTime = nil
        progress.currentTime = engine.time
        lastTick = progress.currentTime
        followBeat()
        // "Volume uniforme" known only now.
        if let gain = engineSong?.song.segment.gain, gain != engine.gain { engine.setGain(gain) }
        if playWhenReady {
            activateSession()
            engine.play()
        }
        updateNowPlayingInfo()
        return true
    }

    /// A song that comes in whole on the engine ends the count of those cut off, as on AVPlayer (see `follow`):
    /// left before its end, it would go on, and the next one cut off would stop the queue.
    private func countWhole(_ playable: EnginePlayable) {
        guard let stream = playable.stream else { return }
        Task { if (try? await stream.completedFile()) != nil { self.cutSongs.cameWhole() } }
    }

    /// The song's "Volume uniforme" gain, waited for as long as a start can wait; later, it follows.
    func waitForGain(of track: Track) async {
        @MainActor final class Answer { var isIn = false }
        let answer = Answer()
        Task {
            self.applyGain(await self.volumeGain(for: track), to: track)
            answer.isIn = true
        }
        for _ in 0..<30 where !answer.isIn { try? await Task.sleep(for: .milliseconds(20)) }
    }

    /// Lets the engine's song go. `keepingStream`: its download still finishes the song's file.
    func leaveEngine(keepingStream: Bool = false) {
        dropEngineNext()
        guard let left = engineSong else { return }
        engineSong = nil
        if keepingStream { left.playable.long?.cancel() } else { left.playable.cancel() }
        engine?.unload()
    }

    /// The setting changed: the song playing goes on from the same point on the other engine; one in pause
    /// is taken up by it when it plays again.
    func changeEngine() {
        engineFailures = 0
        guard let track = current, recognitionAudio == nil,
              onEngine || player.currentItem != nil || isLoading else { return }
        let time = progress.currentTime
        guard playWhenReady else {
            rememberPosition(time)
            _ = requests.beginLoad()
            loadTask?.cancel()
            retryTask?.cancel()
            resetAutoMix()
            deferredPreparation = nil
            leaveEngine()
            itemStatus = nil
            player.replaceCurrentItem(with: nil)
            karaokeTrackID = nil
            isLoading = false
            isPlaying = false
            return
        }
        loadCurrent(reason: .resume)
        rejoining = true
        pendingStartTime = time > 1 ? time : nil
    }

    // MARK: While it plays

    func engineStateChanged(_ state: SeaglassEngine.State) {
        // While the next song is made ready the player shows it is loading, not a pause.
        guard onEngine, recognitionAudio == nil, state == .playing || !isLoading else { return }
        isPlaying = state == .playing
        if state == .playing {
            isLoading = false
            startupMetrics.playing(requests.loadGeneration)
            noteStartupDetails(requests.loadGeneration)
            startDeferredPreparation()
            followBeat()
        }
        updateNowPlayingInfo()
    }

    func seekEngine(to seconds: TimeInterval) {
        // Not on the engine yet (its level is waited for): the song starts from there.
        if engine?.song == nil { pendingStartTime = seconds }
        engine?.seek(to: seconds)
        // It goes on in its own file from there, not in the mix that brought it in.
        leaveMix()
        // An "Avanti" about to mix is for the place left behind.
        if engineNext?.skipAt != nil { follow(with: nil) }
        progress.currentTime = seconds
        lastTick = seconds
        if seconds < progress.duration - 1 { finishedCurrent = false }
        updateNowPlayingInfo()
    }

    /// The song goes on in its own file, not in the mix that brought it in.
    func leaveMix() {
        guard let playing = engineSong, playing.mix != nil else { return }
        engineSong?.mix = nil
        if streamInfo == "AutoMix" { streamInfo = engineLabel(playing) }
    }

    /// The song's "Volume uniforme" gain, known or changed: a mix made at another would be off its level.
    func applyGain(_ gain: Float, to track: Track) {
        guard engineSong?.trackID == track.id else { return }
        engineSong?.song.segment.gain = gain
        guard let engine, engine.song != nil, engine.gain != gain else { return }
        engine.setGain(gain)
        if let autoMix, autoMix.trackID == track.id, autoMix.outgoingGain != gain {
            resetAutoMix()
            prepareAutoMix()
        }
    }

    /// What the player shows of a song on the engine: "FLAC 24 bit / 96 kHz", or what Seaglass makes of it.
    func engineLabel(_ playing: EngineTrack) -> String? {
        if karaokeMode != .off, playing.isParts { return String(localized: "Karaoke AI") }
        return engine?.isSurround == true ? SpatialRenderer.label : playing.playable.label
    }

    func showEngineLabel() {
        guard let engineSong, !isLoading, streamInfo != "AutoMix" else { return }
        streamInfo = engineLabel(engineSong)
    }

    /// A song's separated files as the engine plays them in its place.
    func engineParts(of track: Track, stems: StemFiles) async -> EngineParts? {
        guard onEngine, let playing = engineSong, playing.trackID == track.id else { return nil }
        // They may come from another file of the song, a few milliseconds off.
        let segment = playing.song.segment, now = progress.currentTime
        let offset = await Self.offset(of: segment, in: stems, near: [now + 0.5, now - 3, now - 9, now - 20])
        return EngineParts(trackID: track.id, stems: stems, offset: offset, file: segment.file)
    }

    /// The song has too little left for what takes a while to make ready for its end.
    var isNearEnd: Bool { progress.duration > 0 && progress.duration - progress.currentTime < 60 }

    /// The song's two parts in its place, at the same moment.
    func playParts(_ parts: EngineParts, track: Track) {
        guard let engine, engineSong != nil else { return }
        follow(with: nil)
        karaokeTrackID = track.id
        engineSong?.parts = parts
        updateKaraokeMix()
        engine.replaceSong(with: parts.song(gain: engine.gain))
        showEngineLabel()
        // AutoMix goes on with the songs' parts; around the listener the mix that is there does for a song about to end.
        if karaokeMode != .off || !isNearEnd { resetAutoMix() }
        prepareAutoMix()
    }

    /// Back to the song as it is.
    func leaveParts() {
        guard let playing = engineSong, playing.isParts else { return }
        follow(with: nil)
        engineSong?.parts = nil
        // Both at full volume they are the song: what still plays of them is already as it was.
        engine?.setParts(voice: 1, backing: 1)
        engine?.replaceSong(with: playing.song)
        showEngineLabel()
    }

    /// How much later a song's music is in its separated parts, looked for near these times of it.
    nonisolated static func offset(of song: EngineSegment, in stems: StemFiles, near times: [Double]) async -> Double {
        await Task.detached(priority: .userInitiated) {
            let parts = EngineSong.parted(voice: stems.vocals, backing: stems.instrumental, offset: 0)
            return (try? EngineAligner.offset(of: song, in: parts, near: times)) ?? 0
        }.value
    }

    /// The next song's parts, separated while this one plays (which has its own by then), so it comes in with
    /// the karaoke already on, or with its voice in the centre. When they aren't there in time it comes in whole, and
    /// has them later.
    func prepareNextParts(_ next: Track) {
        guard engineNextPartsAsked != next.id, onEngine, isPlayingStems, StemSeparator.isAvailable, let videoId = next.videoId,
              !next.isPodcastEpisode, (next.duration ?? 0) <= AutoMixLibrary.lengthLimit,
              StemSeparator.cachedStems(for: videoId) != nil || (!Self.isInBackground && EnergyPolicy.current.allowsKaraoke) else { return }
        dropNextParts()
        engineNextPartsAsked = next.id
        if isSurrounding { focusSpatialSeparation() } else { StemSeparator.focus(on: [current?.videoId, videoId].compactMap { $0 }) }
        engineNextPartsTask = Task {
            self.prepareEngineNext(next)
            await self.engineNextTask?.value
            var made: EngineParts?
            if !Task.isCancelled, let ready = self.engineNextFile, ready.trackID == next.id,
               let stems = try? await StemSeparator.shared.stems(for: videoId, source: ready.playable.url, duration: next.duration) {
                let song = ready.playable.song(trackID: next.id, gain: 1)
                let offset = await Self.offset(of: song.segment, in: stems, near: [20, 45, 70, 5])
                made = EngineParts(trackID: next.id, stems: stems, offset: offset, file: ready.playable.url)
            }
            guard !Task.isCancelled, self.engineNextPartsAsked == next.id, self.playsParts else { return }
            self.engineNextPartsTask = nil
            self.engineNextParts = made
            if LaunchScene.isActive { print("engine: the next song's parts \(made.map { "ready, \($0.offset) s off" } ?? "failed")") }
            self.prepareAutoMix()
        }
    }

    /// Asked for again when there is a reason to: those ready stay.
    func stopNextParts() {
        guard engineNextPartsTask != nil else { return }
        engineNextPartsTask?.cancel()
        engineNextPartsTask = nil
        engineNextPartsAsked = nil
    }

    func dropNextParts() {
        engineNextPartsTask?.cancel()
        engineNextPartsTask = nil
        engineNextPartsAsked = nil
        engineNextParts = nil
    }

    /// A mix of the songs' voices and one of their backings, the same to the sample, for the karaoke. The plan
    /// is in the songs' own times, and so is what is given back.
    nonisolated static func renderParts(_ plan: SeguePlan, from parts: (outgoing: EngineParts, incoming: EngineParts),
                                        gains: (outgoing: Float, incoming: Float), voice: URL, backing: URL,
                                        rest: Double?) async throws -> SegueRender.Result {
        var moved = plan
        moved.outgoingStart += parts.outgoing.offset
        moved.incomingStart += parts.incoming.offset
        let sung = try await SegueRender.render(moved, outgoing: parts.outgoing.stems.vocals, incoming: parts.incoming.stems.vocals,
                                                outgoingGain: gains.outgoing, incomingGain: gains.incoming, to: voice, rest: rest)
        var made = try await SegueRender.render(moved, outgoing: parts.outgoing.stems.instrumental,
                                                incoming: parts.incoming.stems.instrumental,
                                                outgoingGain: gains.outgoing, incomingGain: gains.incoming, to: backing, rest: rest)
        guard sung.sampleRate == made.sampleRate, abs(sung.length - made.length) < 1e-6, abs(sung.join - made.join) < 1e-6,
              abs(sung.handover - made.handover) < 1e-6 else { throw SegueRender.RenderError.range }
        made.headDifference = max(made.headDifference, sung.headDifference)
        made.tailDifference = max(made.tailDifference, sung.tailDifference)
        made.handover -= parts.outgoing.offset
        made.join -= parts.incoming.offset
        return made
    }

    /// A song whose stream stopped coming doesn't hold the engine for ever: after as long as on AVPlayer
    /// (see `watchStall`), AAC goes on from there. An episode's stream asks again by itself.
    func watchEngineStall(_ waits: Bool) {
        stallTask?.cancel()
        guard waits, let song = engineSong, song.playable.stream != nil else { return }
        stallTask = Task {
            try? await Task.sleep(for: .seconds(8))
            guard !Task.isCancelled, self.engineSong?.id == song.id, let engine = self.engine,
                  engine.isWaiting, engine.state == .playing else { return }
            self.engineFailed("the stream stopped coming", at: engine.time)
        }
    }

    /// The engine can't go on: AVPlayer does, from the same point.
    func engineFailed(_ message: String, at time: Double) {
        guard onEngine, let track = current else { return }
        noteEngine(message)
        let isRefused = engineSong?.playable.stream?.failure is OpusStream.StreamError
        engineFailures += 1
        leaveEngine()
        karaokeTrackID = nil
        resetAutoMix()
        isLoading = true
        let generation = requests.loadGeneration
        retryTask?.cancel()
        retryTask = Task {
            do {
                let stream = try await self.stream(for: track)
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation), !self.onEngine else { return }
                self.streamInfo = stream.label
                self.pendingStartTime = time > 0.5 ? time : nil
                self.start(url: stream.url, track: track, isRetry: true)
                // Refused halfway, its AAC may stop there too: known before that is waited for.
                if isRefused { self.prepareCurrentAudio(for: track) }
            } catch {
                guard !Task.isCancelled, self.requests.isCurrentLoad(generation) else { return }
                self.fail(error.localizedDescription)
            }
        }
    }

    // MARK: What follows

    /// Where the song's music ends, whether its file ends there too, and whether that is known for sure.
    func engineEnd(_ length: Double) -> (end: Double, isFileEnd: Bool, isKnown: Bool) {
        let playable = engineSong?.playable
        let file = playable?.stream.map { $0.completedURL == nil ? nil : $0.decodedSeconds } ?? playable?.seconds
        guard let file, file > 1 else { return (length, true, false) }
        // YouTube's files may say a length far beyond the song's, silent after it.
        return file > length + 3 ? (length, false, false) : (file, true, true)
    }

    /// Looked at with the song's time: what follows it, put in place well before its moment.
    func followEngine(at seconds: TimeInterval, length: TimeInterval) {
        // Going round, the song doesn't get to its end: what follows it stays as it is, and waits.
        guard let playing = engineSong, engine?.loop == nil else { return }
        if let at = engineNext?.skipAt {
            // "Avanti", mixing in: if its moment went by all the same, the next song still comes.
            if seconds > at + 1 {
                follow(with: nil)
                advance(reason: .skip)
            }
            return
        }
        let ends = engineEnd(length)
        var now = EngineFollow.Moment(time: seconds, end: ends.end, endsWithFile: ends.isFileEnd)
        now.speed = Double(playbackRate)
        now.follows = nextIndex != nil && repeatMode != .one && sleepTimer != .endOfTrack && playWhenReady
            && !involvesEpisode && !wantsSeaglassSpatial
        guard now.follows, let next = nextTrack else { return follow(with: nil) }
        // The next song's voice is taking long to separate: the two are mixed whole.
        if karaokeMode == .off, isSurrounding, autoMixPair == nil, mixesTransitions, next.id != playing.trackID, isNearEnd { prepareAutoMix() }
        let pair = "\(playing.trackID)>\(next.id)"
        if engineNext != nil, engineNext?.pair != pair { follow(with: nil) }
        let planned = plannedTransition()
        now.mixAt = planned.map { $0.handover + Self.mixEntry($0) }
        now.isPlanning = mixesTransitions && autoMixTask != nil && autoMixPair == pair
        // One song alone in the queue, repeated, isn't faded into itself.
        now.crossfade = segueNormalPair == pair || next.id == playing.trackID ? 0 : plainCrossfadeSeconds * now.speed
        let decision = EngineFollow.decide(now, set: engineNext?.follow ?? .nothing)
        switch decision {
        case .nothing:
            follow(with: nil)
        case .waiting:
            break
        case .mix:
            if let planned { follow(with: arrival(of: planned, next: next, pair: pair)) }
        case .missedMix:
            follow(with: nil)
            autoMix?.missed = true
            autoMixNote = String(localized: "Transizione saltata: dissolvenza semplice")
            noteHandover(String(localized: "Transizione saltata: dissolvenza semplice"))
        case .song(let at, let fade):
            guard let ready = engineNextFile, ready.trackID == next.id else {
                if engineNext?.follow == .mix { follow(with: nil) }
                // One to download waits for this one's last minute.
                if ends.end - seconds < 60 { prepareEngineNext(next) }
                return
            }
            let song = ready.playable.song(trackID: next.id, gain: ready.gain), parts = nextParts(of: ready.playable.url, next)
            let join = at.map { EngineJoin(at: $0, fade: fade, equalPower: true) } ?? EngineJoin()
            let key = "\(pair)|\(at ?? -1)|\(fade)|\(ready.playable.url.lastPathComponent)|\(ready.gain)|\(parts == nil ? 1 : 2)"
            follow(with: EngineArrival(pair: pair, follow: decision,
                                       next: EngineNext(key: key, song: parts?.song(gain: ready.gain) ?? song, join: join),
                                       track: EngineTrack(trackID: next.id, playable: ready.playable, song: song, parts: parts)))
        }
    }

    /// The next song's parts, when it is to come in with them and they are there.
    func nextParts(of file: URL, _ next: Track) -> EngineParts? {
        guard playsParts, let engineNextParts, engineNextParts.trackID == next.id, engineNextParts.file == file else { return nil }
        return engineNextParts
    }

    /// Seconds into a mix's file where it takes over: past its first moments, where it still holds the
    /// playing song alone, so that the two can be lined up on it.
    static func mixEntry(_ planned: PlannedTransition) -> Double { max(planned.crossing, 0.1) }

    /// AutoMix's mix, then the next song's own file from where the mix has it alone at its own speed.
    func arrival(of planned: PlannedTransition, next: Track, pair: String) -> EngineArrival {
        let offset = planned.mix.length - planned.mix.join, entry = Self.mixEntry(planned)
        let mixURL = planned.mix.url
        let playable = EnginePlayable(url: planned.file, label: planned.label, rate: 0, seconds: nil, stream: nil)
        let own = playable.song(trackID: next.id, gain: planned.incomingGain)
        // A whole mix's file goes on with the song: a moment after the mix, away from its last blend.
        let back = planned.whole ? planned.mix.length + 0.5 : planned.mix.length - 0.05
        var song = planned.incomingParts?.song(gain: planned.incomingGain) ?? own
        song.mix = (planned.voiceMix.map { EngineSong.parted(voice: $0, backing: mixURL, offset: offset) }
                        ?? EngineSegment(file: mixURL, open: { [try EngineSong.open(mixURL)] }, offset: offset),
                    EngineJoin(at: back, fade: 0.03, aligned: true), back - offset)
        let window = planned.segue.map { segue in
            TransitionMark(start: segue.result.windowStart - offset, end: segue.result.windowEnd - offset,
                           beat: segue.plan.tempo.map { 60 / max(40, $0) / segue.result.glide.outgoingRate })
        }
        return EngineArrival(pair: pair, follow: .mix,
                             next: EngineNext(key: "\(pair)|\(mixURL.lastPathComponent)", song: song,
                                              join: EngineJoin(at: planned.handover + entry, fade: SegueRender.fade, aligned: true),
                                              from: entry - offset),
                             track: EngineTrack(trackID: next.id, playable: playable, song: own, mix: (back - offset, window),
                                                parts: planned.incomingParts))
    }

    func follow(with arrival: EngineArrival?) {
        guard arrival?.next.key != engineNext?.next.key else { return }
        engineNext = arrival
        engine?.setNext(arrival?.next)
    }

    func dropEngineNext() {
        dropNextParts()
        engineNextTask?.cancel()
        engineNextAsked = nil
        engineNextFile = nil
        engineNext = nil
    }

    /// The next song's own file, whole on the device, to follow without a mix.
    func prepareEngineNext(_ next: Track) {
        guard engineNextAsked != next.id else { return }
        engineNextAsked = next.id
        engineNextTask?.cancel()
        engineNextTask = Task {
            guard let videoId = next.videoId else { return }
            if self.isLong(next), !next.isLocal, Storage.localAudio(for: next) == nil, OpusPipeline.cachedFile(videoId: videoId) == nil,
               let long = try? await self.longStream(for: next) {
                // Not downloaded whole: its first moments, the rest as it is heard.
                let gain = await self.volumeGain(for: next)
                guard !Task.isCancelled, self.engineNextAsked == next.id else { return }
                self.engineNextFile = (next.id, .long(long.stream, label: long.label), gain)
                return
            }
            var file: (url: URL, label: String)?
            if next.isLocal {
                file = (try? await LocalMusic.shared.playableFile(for: next)).map { ($0, "") }
            } else {
                file = await self.analysisFile(for: next, videoId: videoId)
            }
            guard let file, let playable = await self.engineFile(file.url, label: file.label, track: next) else { return }
            let gain = await self.volumeGain(for: next)
            guard !Task.isCancelled, self.engineNextAsked == next.id else { return }
            self.engineNextFile = (next.id, playable, gain)
        }
    }

    /// The engine went on to the next song.
    func engineArrived(_ came: EngineNext) {
        guard onEngine, recognitionAudio == nil else { return }
        let arrival = engineNext
        dropEngineNext()
        guard let arrival, arrival.next.key == came.key, let place = nextIndex, queue[place].id == came.song.trackID,
              arrival.skipAt != nil || (repeatMode != .one && sleepTimer != .endOfTrack) else {
            // What follows was changed too late to be changed in the sound too: it is now, with a cut.
            leaveEngine()
            if arrival != nil, repeatMode == .one { return loadCurrent(reason: .automatic) }
            return itemFinished()
        }
        index = place
        if LaunchScene.isActive { print("engine: on to \(queue[index].title) by \(arrival.follow), join \(came.join)") }
        if arrival.follow == .mix { noteHandover(String(localized: "Motore Seaglass") + " · " + (autoMixNote ?? "AutoMix")) }
        loadCurrent(reason: .automatic, arriving: arrival)
    }

    /// The rest of a song's start, for one already heard.
    func adoptArrival(_ arrival: EngineArrival, track: Track, generation: UUID) {
        engineSong = arrival.track
        countWhole(arrival.track.playable)
        isLoading = false
        failuresInARow = 0
        streamInfo = arrival.track.mix == nil ? engineLabel(arrival.track) : "AutoMix"
        if arrival.track.isParts {
            karaokeTrackID = track.id
            if karaokeMode != .off { karaokeStatus = .ready }
        }
        followBeat()
        startupMetrics.itemReady(generation)
        startupMetrics.playing(generation)
        deferredPreparation = (generation, track)
        noteStart(of: track)
        startDeferredPreparation()
        guard arrival.track.playable.seconds == nil else { return }
        // A song that came with its mix: how long its own file is.
        Task {
            let file = arrival.track.playable
            guard let read = try? await EnginePlayable.file(file.url, label: file.label),
                  self.engineSong?.trackID == track.id, self.engineSong?.playable.url == file.url else { return }
            self.engineSong?.playable = read
        }
    }

    /// "Avanti" with AutoMix on, as `mixSkip`: from a moment ahead, or from the next downbeat, the next
    /// song comes in over the playing one. False (a cut) when its file isn't there yet.
    func engineMixSkip() -> Bool {
        let behaviour = Preferences.skipMix
        guard behaviour != .cut, transitionSetting == .autoMix, canCrossfade, isSounding, let engine, let track = current,
              let playing = engineSong, !wantsSeaglassSpatial, engineNext?.skipAt == nil, engine.loop == nil,
              let next = nextTrack, next.id != track.id,
              progress.currentTime > (playing.mix?.until ?? 0) else { return false }
        let playable: EnginePlayable, gain: Float
        if let ready = engineNextFile, ready.trackID == next.id {
            (playable, gain) = (ready.playable, ready.gain)
        } else if let autoMix, autoMix.nextID == next.id {
            playable = EnginePlayable(url: autoMix.file, label: autoMix.label, rate: 0, seconds: nil, stream: nil)
            gain = autoMix.incomingGain
        } else if let videoId = next.videoId, next.isLocal || Storage.localAudio(for: next) != nil
                    || OpusPipeline.cachedFile(videoId: videoId) != nil {
            // On the device: ready in a moment.
            skipMixTask = Task {
                self.prepareEngineNext(next)
                await self.engineNextTask?.value
                guard !Task.isCancelled, self.current?.id == track.id else { return }
                self.skipMixTask = nil
                guard self.engineNextFile?.trackID == next.id, self.engineMixSkip() else { return self.advance(reason: .skip) }
            }
            return true
        } else {
            return false
        }
        var at = engine.soonest + 0.1, fade = 3 * Double(playbackRate)
        if behaviour == .onBeat, let grid = playingGrid, grid.trackID == track.id, grid.analysis.beatLength > 0 {
            fade = 4 * grid.analysis.beatLength
            let first = grid.analysis.gridStart + Double(grid.analysis.downbeat) * grid.analysis.beatLength
            at = first + ((at - first) / fade).rounded(.up) * fade
        }
        fade = min(fade, engineEnd(progress.duration).end - at)
        guard at.isFinite, fade >= 0.5 else { return false }
        let song = playable.song(trackID: next.id, gain: gain), parts = nextParts(of: playable.url, next)
        follow(with: EngineArrival(pair: "\(track.id)>\(next.id)", follow: .song(at: at, fade: fade),
                                   next: EngineNext(key: "skip|\(next.id)|\(at)", song: parts?.song(gain: gain) ?? song,
                                                    join: EngineJoin(at: at, fade: fade, equalPower: true)),
                                   track: EngineTrack(trackID: next.id, playable: playable, song: song, parts: parts), skipAt: at))
        return true
    }

    // MARK: Key, effects and loops

    /// How the songs are heard: the tempo, the key lock and the key. An episode has a speed of its own, and
    /// always the voice's own pitch.
    var engineTone: EngineTone {
        if isInRoom { return EngineTone(speed: 1, keepsPitch: keyLock) }
        if current?.isPodcastEpisode == true { return EngineTone(speed: episodeSpeed) }
        return EngineTone(speed: playbackRate, keepsPitch: keyLock, semitones: songKey)
    }

    /// The reverb and the echo are for music: an episode has none.
    func applyEffects() {
        let isTalk = current?.isPodcastEpisode == true
        EffectParameters.shared.set(reverb: isTalk ? 0 : reverb, echo: isTalk ? 0 : echo)
        engine?.tail = EffectParameters.shared.tail
        followBeat()
    }

    /// The echo repeats on the playing song's beat, looked for when it is on and nothing has found it yet.
    func followBeat() {
        guard onEngine, let track = current, !track.isPodcastEpisode else { return }
        let bars = playingBars?.trackID == track.id ? playingBars?.bars : nil
        EffectParameters.shared.setEchoTime(EffectParameters.echoTime(beat: bars?.beat))
        guard echo > 0, playWhenReady, playingGrid?.trackID != track.id, beatSoughtFor != track.id else { return }
        beatSoughtFor = track.id
        Task { await self.findGrid(of: track) }
    }

    /// The playing song's beats, analysed now when AutoMix hasn't yet.
    func findGrid(of track: Track) async {
        guard playingGrid?.trackID != track.id, let videoId = track.videoId, (track.duration ?? 0) <= AutoMixLibrary.lengthLimit,
              let file = await outgoingFile(for: track, videoId: videoId, source: playingSource),
              let analysis = await AutoMixLibrary.shared.analysis(of: file, priority: .userInitiated),
              current?.id == track.id, playingGrid?.trackID != track.id else { return }
        playingGrid = (track.id, analysis)
    }

    /// The loop of `bars` bars around where the song is.
    func startLoop(of bars: Int) {
        loopState = .unavailable
        guard let engine, let playing = engineSong, engineNext?.skipAt == nil,
              let playingBars, playingBars.trackID == playing.trackID else { return }
        let now = engine.time
        // While a mix brings the song in, only once it is over.
        let earliest = playing.mix.map { now < $0.until ? $0.until : 0 } ?? 0
        guard let loop = playingBars.bars.loop(of: bars, at: now, from: earliest, changing: engine.loop), engine.setLoop(loop) else { return }
        loopState = .playing(bars)
        if engine.song?.mix == nil { leaveMix() }
        if LaunchScene.isActive { print(String(format: "engine: loop of %d bars, %.3f–%.3f s, at %.2f s", bars, loop.start, loop.end, now)) }
    }

    /// The engine's loop was let go: with its song, or by a seek out of it.
    func engineLoopChanged(_ loop: EngineLoop?) {
        if loop == nil, case .playing = loopState { loopState = .off }
    }
}

extension PlayerController {
    /// The song is on Seaglass's own engine (for CI's scenes).
    var isOnSeaglassEngine: Bool { onEngine }

    /// Applies the "Motore audio" preference to the song playing.
    func applyEnginePreference() { changeEngine() }

    /// A loop on the beat of 1, 2, 4 or 8 bars of the playing song; the one playing, or nil, lets it go on.
    func setLoop(_ bars: Int?) {
        if bars != nil, ListenTogether.shared.forbids(always: true) { return }
        loopTask?.cancel()
        loopTask = nil
        guard let bars, loopState != .playing(bars), onEngine, let track = current, !track.isPodcastEpisode else {
            loopState = .off
            engine?.setLoop(nil)
            return
        }
        if playingGrid?.trackID == track.id { return startLoop(of: bars) }
        loopState = .searching(bars)
        loopTask = Task {
            await self.findGrid(of: track)
            guard !Task.isCancelled, self.current?.id == track.id, self.loopState == .searching(bars) else { return }
            self.startLoop(of: bars)
        }
    }
}

// MARK: Ascolta insieme

/// The player as a room moves it (see `RoomBrain`): everything here is this device's alone, while what a person
/// presses goes through `ListenTogether`, which asks the room.
extension PlayerController: RoomOutput {
    /// A room gets the songs to play, when there is one: a guest's as they will be heard, so that the holder's
    /// player doesn't shuffle them again.
    private func roomTakes(_ tracks: [Track], startAt start: Int, source: String, shuffled: Bool?) -> Bool {
        guard ListenTogether.shared.follows else { return ListenTogether.shared.takes(.start(tracks, index: start)) }
        guard tracks[start].videoId != nil else {
            // Known only by its title and artist (recognized, from Last.fm): the others have to know which one it is.
            Task {
                let known = Library.shared.resolvedTrack(matching: tracks[start])
                guard let found = known?.videoId == nil ? try? await InnerTube.shared.resolve(tracks[start]) : known, found.videoId != nil else {
                    return ListenTogether.shared.say(PlayerError.unavailable.localizedDescription)
                }
                var list = tracks
                list[start] = found
                self.play(list, startAt: start, source: source, shuffled: shuffled)
            }
            return true
        }
        guard shuffled == true, tracks.count > 1 else { return ListenTogether.shared.takes(.start(tracks, index: start)) }
        var rest = tracks
        let chosen = rest.remove(at: start)
        return ListenTogether.shared.takes(.start([chosen] + rest.shuffled(), index: 0))
    }

    /// A song is there to be heard, on either engine.
    private var hasSound: Bool { onEngine ? engine?.song != nil : player.currentItem != nil }

    func roomLook() -> RoomPlayback {
        let place = pendingStartTime ?? takenOver?.at
        let engineTime = onEngine ? engine?.currentSongTime : nil
        let isPlayable = onEngine ? engineTime != nil : player.currentItem?.status == .readyToPlay
        // The engine reports the new track shortly after the audio takes it. Keep the last reading
        // for the outgoing track until the engine can give us the new index and position together.
        let time = !hasSound ? progress.currentTime : onEngine ? engineTime ?? progress.currentTime : player.currentTime().seconds - itemOffset
        return RoomPlayback(tracks: queue, revision: roomRevision, index: index,
                            position: max(0, place ?? (time.isFinite ? time : 0)), playing: playWhenReady,
                            ready: hasSound && isPlayable && !isLoading && place == nil && (isSounding || !playWhenReady),
                            duration: roomLength, failed: errorMessage != nil)
    }

    /// How long the playing song's file is heard, which is when the next one starts here; the catalogue's length
    /// when the file's isn't known, or is one of YouTube's wrong ones (see `tick`).
    private var roomLength: Double? {
        let length = progress.duration
        guard length > 0 else { return nil }
        if onEngine {
            let ends = engineEnd(length)
            return ends.isKnown ? ends.end : length
        }
        guard let file = player.currentItem.map({ $0.duration.seconds - itemOffset }), file.isFinite, abs(file - length) < 3 else { return length }
        return file
    }

    func roomLoad(_ tracks: [Track], index place: Int, position: Double, playing: Bool) {
        guard tracks.indices.contains(place) else { return }
        let look = roomLook()
        let goesOn = look.current?.videoId == tracks[place].videoId && hasSound && !isLoading && !look.failed && abs(look.position - position) < 1.5
        requests.replaceQueue()
        advanceTask?.cancel()
        if tracks.map(\.videoId) != queue.map(\.videoId) {
            // The order is the room's; the playing song stays the one it is here.
            var list = tracks
            if goesOn, let current { list[place] = current }
            shuffleEnabled = false
            unshuffledUpcoming = []
            playlistContext = nil
            playedInQueue = []
            queue = list
            source = String(localized: "Ascolta insieme")
        }
        guard goesOn else {
            failuresInARow = 0
            index = place
            queuedAhead = 0
            loadRoomSong()
            // (Loading means to play, and from the start.)
            playWhenReady = playing
            pendingStartTime = position > 0.05 ? position : nil
            return
        }
        if index != place { index = place }
        queuedAhead = 0
        offerUpcoming()
        if playing != playWhenReady { roomSetPlaying(playing) }
    }

    /// The music comes from the device of who holds the room: here the song is only shown, as with a restored queue.
    func roomShow(_ tracks: [Track], index place: Int, position: Double, playing: Bool) {
        guard tracks.indices.contains(place) else { return }
        let before = current?.id
        if hasSound || isLoading || playWhenReady {
            requests.replaceQueue()
            _ = requests.beginLoad()
            advanceTask?.cancel()
            loadTask?.cancel()
            retryTask?.cancel()
            karaokeTask?.cancel()
            karaokeTrackID = nil
            pendingStartTime = nil
            takenOver = nil
            resetAutoMix()
            stopHere()
            itemStatus = nil
            player.replaceCurrentItem(with: nil)
            leaveEngine()
            isLoading = false
            streamInfo = nil
        }
        isRestoredSession = false
        errorMessage = nil
        // (`Track` compares every field: only a queue that changed is a new one.)
        if tracks.map(\.videoId) != queue.map(\.videoId) {
            shuffleEnabled = false
            unshuffledUpcoming = []
            playlistContext = nil
            playedInQueue = []
            queue = tracks
            source = String(localized: "Ascolta insieme")
        }
        if index != place { index = place }
        queuedAhead = 0
        if let track = current, track.id != before || lyrics == .idle {
            progress.duration = track.duration ?? 0
            loadArtwork(for: track)
            loadLyrics(for: track)
        }
        progress.currentTime = position
        lastTick = position
        // (The player, stopped, may still say so a moment later.)
        if isPlaying != playing { isPlaying = playing }
    }

    func roomSeek(to position: Double) { seekHere(to: max(0, position)) }

    func roomSetPlaying(_ playing: Bool) {
        if playing { startHere() } else { stopHere() }
    }

    func roomPerform(_ ask: RoomAsk) {
        switch ask {
        case .play: startHere()
        case .pause: stopHere()
        case .next: if !mixSkip() { advance(reason: .skip) }
        case .previous: goBack()
        case .seek(let position): seekHere(to: position)
        case .jump(let place, _): jumpHere(to: place)
        case .remove(let place, _):
            guard queue.indices.contains(place), place != index else { return }
            guard place < index else { return removeHere(atOffsets: IndexSet(integer: place - index - 1)) }
            queue.remove(at: place)
            index -= 1
        case .move(let from, let to, _):
            guard from > index, to > index, max(from, to) < queue.count, from != to else { return }
            moveHere(fromOffsets: IndexSet(integer: from - index - 1), toOffset: to - index - 1 + (to > from ? 1 : 0))
        case .insert(let tracks, let place):
            guard place > index, place <= queue.count else { return }
            queue.insert(contentsOf: tracks, at: place)
            if place <= index + 1 + queuedAhead { queuedAhead += tracks.count }
            offerUpcoming()
        // (The room says where they go.)
        case .add, .playNext: break
        case .start(let tracks, let first): roomStart(tracks, at: first)
        }
    }

    /// The music a guest chose, on the player of who holds the room.
    private func roomStart(_ tracks: [Track], at first: Int) {
        guard tracks.indices.contains(first) else { return }
        requests.replaceQueue()
        advanceTask?.cancel()
        shuffleEnabled = false
        unshuffledUpcoming = []
        playlistContext = nil
        playedInQueue = []
        queue = tracks
        index = first
        queuedAhead = 0
        source = String(localized: "Ascolta insieme")
        failuresInARow = 0
        loadRoomSong()
    }

    /// The song at `index`; not while the microphone is in use for "Che canzone è?": the one before it is let go,
    /// and the room's is loaded once the sound is given back.
    private func loadRoomSong() {
        if recognitionAudio != nil {
            itemStatus = nil
            player.replaceCurrentItem(with: nil)
            leaveEngine()
        }
        loadCurrent()
    }

    func roomEntered() {
        guard !isInRoom else { return }
        // Start on a single room timeline. The room then tells the player if it hosts.
        skipMixTask?.cancel()
        skipMixTask = nil
        endCrossfade()
        dropLiveSpeed()
        setLoop(nil)
        isInRoom = true
        usesHostTransitions = false
        roomRevision += 1
        repeatOutsideRoom = repeatMode
        repeatMode = .off
        follow(with: nil)
        applyTransitionPreference()
        applyRate()
    }

    func roomHostPlayback(allowed: Bool) {
        guard isInRoom, usesHostTransitions != allowed else { return }
        usesHostTransitions = allowed
        if !allowed {
            skipMixTask?.cancel()
            skipMixTask = nil
            // A follower needs the current song's own file and tempo, even if a rendered mix was active.
            let inRenderedMix = mixItem.map { $0.item === player.currentItem && player.currentTime().seconds < $0.length } ?? false
            if inRenderedMix || engineSong?.mix != nil {
                seekHere(to: roomLook().position)
            } else {
                endCrossfade()
                dropLiveSpeed()
            }
        }
        applyTransitionPreference()
    }

    func roomLeft() {
        guard isInRoom else { return }
        isInRoom = false
        usesHostTransitions = false
        // (What was only shown isn't playing here.)
        if !hasSound, !isLoading { isPlaying = false }
        repeatMode = repeatOutsideRoom
        applyRate()
        applyTransitionPreference()
    }
}

/// AutoMix's plan for one pair of songs and its rendered mix (see `PlayerController.prepareAutoMix`).
private struct PlannedTransition {
    let trackID: String
    let nextID: String
    /// The rendered planner's plan; nil for a Segue plan rendered with its glides (`segue`).
    let plan: TransitionPlan?
    let mix: AutoMixRenderer.Mix
    /// The playing song's own time where the mix's file starts; when the file comes in (seconds of it,
    /// silent before) and over how long.
    let handover: Double
    let crossing: Double
    let fade: Double
    /// The playing song's stretch on the progress bar, with its beat.
    let mark: TransitionMark
    /// A Segue plan rendered with its glides (see `SegueRender`).
    var segue: RenderedSegue? = nil
    /// The mix's file goes on with the next song to its end (one file, played as it is); false: the
    /// mix alone, played in an item of two parts with the song's own file after it.
    var whole = false
    /// The next song's file, analysed, mixed and played from.
    let file: URL
    let label: String
    let incomingGain: Float
    /// The playing song's file and gain the mix was made from (see `outgoingFile`).
    let outgoingFile: URL
    let outgoingGain: Float
    /// With the karaoke on, `mix` is of the songs' backings and this one of their voices; and the next song's
    /// own parts.
    var voiceMix: URL? = nil
    var incomingParts: EngineParts? = nil
    var isParted: Bool { voiceMix != nil }
    /// The mix's file ends a few seconds after it, not with the song: only for Seaglass's engine.
    var engineOnly = false
    /// Its moment passed without the mix.
    var missed = false
}

/// A Segue plan played ahead into a file (see `SegueRender`): the plan, what the render measured, and
/// the playing song's stage, where it gives way to the file on its own samples.
private struct RenderedSegue {
    let plan: SeguePlan
    let result: SegueRender.Result
    let stage: SegueStage
}

/// A live mix planned for the playing song (see `SegueSession`).
private struct SeguePlanned {
    let trackID: String
    let nextID: String
    let plan: SeguePlan
    /// The next song's file, analysed and played from.
    let file: URL
    let label: String
    let incomingGain: Float
    /// The stage in the playing song's audio processing.
    let outgoingStage: SegueStage
    /// The speed the playing song plays at (see `PlayerController.liveSpeed`).
    let outgoingRate: Double
    /// The playing song's own file and gain, for the player that carries it out of the mix at the
    /// next song's tempo (see `SegueSession.carried`).
    let outgoingFile: URL
    let outgoingGain: Float
}

/// The mix's player, loaded and waiting for its moment.
private final class ArmedTransition {
    let planned: PlannedTransition
    let player: AVPlayer
    let track: Track
    let outgoingTrackID: String
    /// How long the two players cross at the start of the mix, and when (seconds of the mix's file).
    let fade: Double
    var crossing = 0.0
    var item: AVPlayerItem?
    /// The item's fader, when one is in use, and the stage in its song's audio processing (the next
    /// live mix plays out of it).
    var fader: HandoverFader?
    var stage: SegueStage?
    /// The playing song's stage armed with its fade out for the take-over (see `armOutgoingFade`), and
    /// how much of its audio was still to be processed before the fade when it was armed (seconds;
    /// positive: in time).
    var fadeStage: SegueStage?
    var fadeAhead = 0.0
    /// Where its player starts in the mix's file (seconds; a rendered Segue's starts `takeOverRun`
    /// before the take-over, the earlier way's at the beginning).
    var startAt = 0.0
    /// Its start has been set on the system clock.
    var scheduled = false

    init(planned: PlannedTransition, player: AVPlayer, track: Track, outgoingTrackID: String, fade: Double) {
        self.planned = planned
        self.player = player
        self.track = track
        self.outgoingTrackID = outgoingTrackID
        self.fade = fade
    }
}
