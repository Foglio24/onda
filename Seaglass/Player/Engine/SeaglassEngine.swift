import Foundation

/// How the listener has the songs: faster or slower, and higher or lower.
struct EngineTone: Sendable, Equatable {
    var speed: Float = 1
    /// The songs in their own key whatever the speed; else faster is higher, as on a turntable.
    var keepsPitch = true
    /// Moved by that many semitones, at any speed.
    var semitones = 0

    /// What the sound goes through for it. Nothing at all as the songs are; from one to another the output
    /// has to be set up again.
    enum Path: Sendable { case none, stretch, turntable }
    var path: Path {
        if speed == 1, semitones == 0 { return .none }
        return keepsPitch || semitones != 0 ? .stretch : .turntable
    }
    /// Hundredths of a semitone, for the unit that changes speed and pitch each on its own.
    var cents: Float { Float(semitones * 100) + (keepsPitch ? 0 : 1_200 * log2f(max(0.01, speed))) }
}

/// Where the engine's sound goes: in the app AVAudioEngine or, around the listener, the system's renderer of
/// multichannel sound (see `EngineOutputs`); a stand-in in the checks.
@MainActor
protocol EngineOutput: AnyObject {
    /// It stopped by itself (the route or its format changed).
    var stoppedByItself: (() -> Void)? { get set }
    var isRunning: Bool { get }
    /// It can't play around the listener after all.
    var refusedSurround: (() -> Void)? { get set }
    /// Seconds from when a frame is asked for to when it is heard.
    var latency: Double { get }
    /// As it is set up now, the sound is made a few tenths of a second ahead: a pause, a seek or another song
    /// would be heard that late. So it is stopped instead, which dies away by itself, and started again.
    var isQueued: Bool { get }
    /// Set up for songs at `rate`, played with `tone` and, when `surround` says how wide, around the listener:
    /// called while stopped, before `start`.
    func prepare(rate: Double, tone: EngineTone, surround: Float?) throws
    /// Another tone while it runs; not to one that needs `prepare` (see `SeaglassEngine.Setup`).
    func setTone(_ tone: EngineTone)
    /// Another width, while it plays around the listener.
    func setWidth(_ width: Float)
    func start() throws
    /// The songs' frames it had taken and not played; nil when it can't tell.
    @discardableResult func stop() -> Int?
}

/// A song as the engine plays it.
struct EngineSong: Sendable {
    let trackID: String
    /// Its file (or the karaoke's two), from the start.
    var segment: EngineSegment
    var parts: Int {
        get { segment.parts }
        set { segment.parts = newValue }
    }
    /// The mix that brings it in, and the song's time from which it is its own file.
    var mix: (segment: EngineSegment, join: EngineJoin, until: Double)?

    /// What plays it from `time` on.
    func steps(from time: Double) -> (first: EngineSegment, then: [EngineStep]) {
        var own = segment
        guard let mix, time < mix.until else {
            own.from = max(0, time + own.offset)
            return (own, [])
        }
        var first = mix.segment
        first.from = max(0, time + first.offset)
        own.from = mix.until + own.offset
        return (first, [EngineStep(join: mix.join, segment: own)])
    }
}

/// The song after the one playing, and how it comes in.
struct EngineNext: Sendable {
    /// Tells one plan from another: the same key is never set up twice.
    let key: String
    let song: EngineSong
    /// How: `at` in the playing song's own time.
    let join: EngineJoin
    /// Where the song starts (its own time): a mix starts before the song does.
    var from = 0.0

    /// What to put in a feed that plays `playing`.
    func steps(after playing: EngineSong) -> [EngineStep] {
        let made = song.steps(from: from)
        var join = join
        join.at = join.at.map { $0 + playing.segment.offset }
        return [EngineStep(join: join, segment: made.first, startsSong: true)] + made.then
    }
}

/// Seaglass's own player ("Motore Seaglass", beta), for songs in files on the device: one sound from song
/// to song, put together ahead of time by `EngineFeed`, so AutoMix's mixes, the songs that follow each
/// other and the karaoke's parts meet on the exact sample. A change in what plays (a seek, the karaoke
/// turned on) is made ready first and then crossed into; nothing stops meanwhile.
@MainActor
final class SeaglassEngine {
    enum State { case idle, paused, playing }

    private(set) var state = State.idle {
        didSet { if state != oldValue { stateChanged?(state) } }
    }
    var stateChanged: ((State) -> Void)?
    /// The song's time, four times a second while it plays.
    var timeChanged: ((Double) -> Void)?
    /// The next song started; it is the one playing now.
    var arrived: ((EngineNext) -> Void)?
    var finished: (() -> Void)?
    /// The song can't go on here (a file that can't be read, an output that won't start), and where it was.
    var failed: ((String, Double) -> Void)?
    /// The next song's file can't be read: the one playing goes on to its end.
    var nextFailed: ((String) -> Void)?
    /// Playing, but with nothing to play: the song comes from the network, which is late.
    private(set) var isWaiting = false {
        didSet { if isWaiting != oldValue { waitingChanged?(isWaiting) } }
    }
    var waitingChanged: ((Bool) -> Void)?
    /// Whether the output may start again after it stopped by itself: not on the speaker when the headphones
    /// have just gone, for one.
    var mayRecover: (() -> Bool)?

    private let output: EngineOutput
    let renderer: EngineRenderer
    private(set) var song: EngineSong?
    private(set) var next: EngineNext?
    private(set) var rate = 44_100.0
    private(set) var tone = EngineTone()
    private var speed: Float { tone.speed }
    /// The speed the output plays at: one that makes its sound ahead takes another a moment later.
    private var heardSpeed: Float = 1
    /// The songs around the listener, and how wide (0 to 1): "Audio spaziale Seaglass". In another key they
    /// are in stereo: what changes it does so on two channels.
    private(set) var surround: Float?
    var isSurround: Bool { surround != nil && tone.semitones == 0 }
    /// The output can't play around the listener: the songs are in stereo again.
    var surroundRefused: (() -> Void)?

    /// What the output is set up for: from one to another it is stopped and made again.
    enum Setup: Equatable { case stereo(EngineTone.Path), around(turntable: Bool) }
    private var setup: Setup {
        isSurround ? .around(turntable: !tone.keepsPitch && speed != 1) : .stereo(tone.path)
    }
    private var level: Float = 1
    /// The stretch of the song that goes round, in its own time.
    private(set) var loop: EngineLoop? {
        didSet { if loop != oldValue { loopChanged?(loop) } }
    }
    /// The loop set, or gone with its song, a seek out of it, or no time left for it.
    var loopChanged: ((EngineLoop?) -> Void)?
    /// Seconds what is added to the songs (a reverb) goes on for after the last one's end.
    var tail = 0.0

    /// Feeds the audio thread may still read, and what follows the song in each: as it was asked for, and
    /// as the feed really has it (it may be too late to change).
    private var feeds: [Int: EngineFeed] = [:]
    private var asked: [Int: String] = [:]
    private var plans: [Int: EngineNext] = [:]
    private var lastID = 0
    /// The feed playing, as asked for (the audio thread takes it a moment later), and which of its songs is
    /// heard.
    private var currentID = 0
    private var turn = 0
    /// A feed being made ready or waiting for its frame: a seek (with where to), or a change ahead.
    private var pending: (id: Int, seek: Double?, attempt: Int)?
    /// What the change ahead takes the place of, when that is another file of the song: lined up on it.
    private var replaced: EngineSong?
    /// A feed that broke right after it was ready, while its song was still being put in place.
    private var broken: (id: Int, message: String)?
    private var wantsPlay = false
    private var ended = false
    private var preparedRate = 0.0
    /// The output has to be set up again before it starts.
    private var needsSetup = true
    private var timer: DispatchSourceTimer?
    private var closeLook = false
    private var stopToken = 0
    private var recoveries = 0
    private var toneChanges = 0
    /// The sound is going down for the output to be set up otherwise.
    private var isChanging = false
    /// The output's latency while it ran: it can't tell once it has stopped by itself.
    private var lastLatency = 0.0

    /// A crossing after a seek, and one between two versions of the same moment.
    private static let seekFade = 0.03
    private static let changeFade = 0.03
    /// A place not ready within this is waited for in silence: the one left behind doesn't go on meanwhile.
    private static let seekPatience = 0.25
    /// How far ahead of what is read a change is put, so its feed is ready by then.
    private static let changeLead = 0.35

    init(output: EngineOutput, renderer: EngineRenderer) {
        self.output = output
        self.renderer = renderer
        output.stoppedByItself = { [weak self] in self?.recover() }
        output.refusedSurround = { [weak self] in self?.dropSurround() }
    }

    // MARK: What plays

    /// Gets a song ready at `time`, paused, in place of what plays. Throws when it can't be read, or
    /// `CancellationError` when something else was asked for meanwhile.
    func load(_ song: EngineSong, rate: Double, at time: Double = 0) async throws {
        clear()
        self.song = song
        pending = (0, time, 0)
        let feed = makeFeed(rate: rate, lanes: lanes(for: song))
        feed.startsClean = time <= 0
        pending = (feed.id, time, 0)
        let error: String? = await withCheckedContinuation { continuation in
            let once = Once(continuation)
            let plan = song.steps(from: time)
            feed.start(plan.first, then: plan.then,
                       ready: { once.resume(nil) },
                       failed: { message in
                           once.resume(message)
                           Task { @MainActor in self.feedFailed(feed.id, message) }
                       },
                       nextFailed: { message in Task { @MainActor in self.nextFeedFailed(feed.id, message) } })
        }
        guard pending?.id == feed.id else { throw CancellationError() }
        if let error = error ?? (broken?.id == feed.id ? broken?.message : nil) {
            pending = nil
            feed.cancel()
            feeds[feed.id] = nil
            self.song = nil
            throw EngineError.unreadable(error)
        }
        if output.isRunning, preparedRate != rate {
            // The device goes to the song's own rate: once the song before has died away.
            await untilSilent()
            guard pending?.id == feed.id else { throw CancellationError() }
            output.stop()
        }
        let target = pending?.seek ?? time
        pending = nil
        self.rate = rate
        ended = false
        put(feed)
        // Moved elsewhere meanwhile, or given a song to follow it.
        if target != time { seek(to: target) } else { followNext() }
        // Asked to play meanwhile.
        if wantsPlay { play() } else { state = .paused }
    }

    private func untilSilent() async {
        for _ in 0..<12 where output.isRunning && !renderer.isSilent { try? await Task.sleep(nanoseconds: 8_000_000) }
        try? await Task.sleep(nanoseconds: UInt64(drain * 1e9))
    }

    /// Lets the song go. The output stops a moment later unless another song starts first.
    func unload() {
        guard song != nil || pending != nil else { return }
        clear()
        state = .idle
        rest(after: 0.5)
    }

    private func clear() {
        wantsPlay = false
        stopTimer()
        song = nil
        next = nil
        loop = nil
        pending = nil
        ended = false
        isWaiting = false
        currentID = 0
        turn = 0
        renderer.setLevel(0)
        if output.isRunning, !output.isQueued {
            renderer.play(nil, fade: Int(0.02 * rate), equalPower: false)
        } else {
            output.stop()
            renderer.replaceWhileStopped(with: nil)
        }
        for feed in feeds.values { feed.cancel() }
        letGo()
    }

    func play() {
        guard song != nil else { return }
        if ended { seek(to: 0) }
        stopToken += 1
        wantsPlay = true
        state = .playing
        // Still being made ready: it starts by itself (see `load`).
        guard currentID != 0 else { return }
        feeds[currentID]?.setFlowing(true)
        startTimer()
        startSound()
    }

    /// The output on, set up for what plays. One that runs set up otherwise is stopped first, in silence.
    private func startSound() {
        guard output.isRunning, needsSetup || preparedRate != rate else {
            isChanging = false
            // Before the first frames are asked for: one that makes them ahead would have them silent.
            renderer.setLevel(level)
            do {
                try startOutput()
            } catch {
                giveUp(String(describing: error))
            }
            return
        }
        if output.isQueued {
            lose()
            return startSound()
        }
        isChanging = true
        renderer.setLevel(0)
        let token = stopToken
        Task { @MainActor in
            await self.untilSilent()
            guard self.wantsPlay, self.stopToken == token, self.isChanging else { return }
            self.output.stop()
            self.renderer.restWhileStopped()
            self.startSound()
        }
    }

    func pause() {
        guard song != nil else { return }
        wantsPlay = false
        isWaiting = false
        stopTimer()
        state = .paused
        guard !output.isQueued else {
            stopToken += 1
            if output.isRunning { lose() }
            renderer.setLevel(0)
            feeds[currentID]?.setFlowing(false)
            letGo()
            return
        }
        renderer.setLevel(0)
        rest(after: 0.08 + drain)
    }

    /// The system took the sound away (a call): it stopped by itself, and waits to be asked again.
    func interrupt() {
        guard song != nil else { return }
        wantsPlay = false
        isWaiting = false
        stopTimer()
        stopToken += 1
        renderer.setLevel(0)
        lose()
        feeds[currentID]?.setFlowing(false)
        state = .paused
    }

    /// The song's own time, as it is heard now.
    var time: Double { currentSongTime ?? 0 }

    /// There is no position for the published song once the audio has reached the next one.
    var currentSongTime: Double? {
        settle()
        if let target = pending?.seek { return target }
        guard let feed = feeds[currentID] else { return nil }
        // The audio thread takes a new feed with its next frames; until then this one is at its start.
        let frame = renderer.playingFeed == currentID ? feed.heard(latency: latencyFrames) : 0
        guard let place = feed.place(at: frame), place.song == turn else { return nil }
        return place.time
    }

    /// The feed the audio thread went on to by itself (a change put ahead) is the current one.
    private func settle() {
        let playing = renderer.playingFeed
        guard playing > currentID, feeds[playing] != nil, currentID != 0 else { return }
        currentID = playing
        turn = 0
        if pending?.id == playing { pending = nil }
    }

    /// Seconds for what was already asked for to be heard, so that a stop cuts nothing off.
    private var drain: Double { min(0.5, max(0, output.latency)) }

    /// Stops the output at once: what it had taken and not played is heard again when it starts.
    private func lose() {
        let frames = output.stop() ?? Int(lastLatency * rate * Double(heardSpeed))
        renderer.restWhileStopped()
        settle()
        feeds[currentID]?.rewind(frames)
    }

    /// The song's time from which something new can still be put in: what comes before is already on its
    /// way out.
    var soonest: Double {
        settle()
        guard renderer.playingFeed == currentID, let feed = feeds[currentID],
              let place = feed.place(at: feed.position), place.song == turn else { return time + 0.5 }
        return place.time + (Self.changeLead + 0.1) * Double(max(1, speed))
    }

    /// The files that play, or are about to: not to be cleared.
    var files: [URL] {
        ([song, next?.song] + plans.values.map(\.song)).compactMap { $0 }.flatMap { $0.segment.files + ($0.mix?.segment.files ?? []) }
    }

    private var latencyFrames: Int {
        output.isRunning ? Int(max(0, output.latency) * rate * Double(heardSpeed)) : 0
    }

    func seek(to time: Double) {
        guard let song else { return }
        // Still being made ready: it goes there as it is (see `load`).
        guard currentID != 0 else {
            pending?.seek = max(0, time)
            return
        }
        if let loop, time < loop.start - 0.01 || time >= loop.end { self.loop = nil }
        // The song's own file, wherever it goes (AutoMix's mix isn't the song).
        var own = song
        own.mix = nil
        self.song = own
        ended = false
        change(to: own, at: max(0, time))
    }

    // MARK: What follows

    /// The song after this one, or nil: put in place when what is ready ahead allows it, else what plays is
    /// made again from a moment ahead.
    func setNext(_ next: EngineNext?) {
        guard next?.key != self.next?.key else { return }
        self.next = next
        followNext()
    }

    private func followNext() {
        settle()
        let next = next
        guard pending == nil, let feed = feeds[currentID], asked[currentID] != next?.key else { return }
        let id = currentID, turn = turn
        asked[id] = next?.key
        // A song in one piece before one in two parts: what plays is made again with room for them.
        if let song, feed.lanes < lanes(for: song) {
            changeAhead()
            return
        }
        feed.replaceNext(after: turn, with: song.flatMap { next?.steps(after: $0) } ?? []) { done in
            Task { @MainActor in
                guard self.feeds[id] != nil, self.asked[id] == next?.key else { return }
                if done {
                    self.plans[id] = next
                } else if self.currentID == id, self.turn == turn, self.pending == nil {
                    self.changeAhead()
                }
            }
        }
    }

    /// What a feed that plays `song`, and the one after it, needs.
    private func lanes(for song: EngineSong) -> Int {
        let segments = [song, next?.song].compactMap { $0 }.flatMap { [$0.segment] + ($0.mix.map { [$0.segment] } ?? []) }
        return segments.allSatisfy { $0.parts == 1 } ? EngineFeed.whole : EngineFeed.parted
    }

    /// The same, when its join is still ahead of `time`.
    private func follower(of song: EngineSong, from time: Double) -> EngineNext? {
        guard let next else { return nil }
        if let at = next.join.at, at < time + 0.05 { return nil }
        return next
    }

    // MARK: Changes while it plays

    /// The same song played from other files (the karaoke's parts, and back), or at another level, from the
    /// same moment on: crossed into on the same sample. After the mix that brings it in, if one plays.
    func replaceSong(with other: EngineSong) {
        guard currentID != 0, let old = song, old.trackID == other.trackID else { return }
        var changed = other
        changed.mix = old.mix
        song = changed
        if let target = pending?.seek { return change(to: changed, at: target) }
        changeAhead(from: old)
    }

    /// The song's level ("Volume uniforme").
    func setGain(_ gain: Float) {
        guard let song, song.segment.gain != gain else { return }
        var changed = song
        changed.segment.gain = gain
        replaceSong(with: changed)
    }

    var gain: Float { song?.segment.gain ?? 1 }

    /// The voice and the backing's volumes, while the karaoke's parts play.
    func setParts(voice: Float, backing: Float) { renderer.setParts(voice: voice, backing: backing) }

    func setLevel(_ level: Float) {
        self.level = level
        if wantsPlay, !isChanging { renderer.setLevel(level) }
    }

    func setTone(_ tone: EngineTone) {
        guard tone != self.tone else { return }
        // As the songs are the sound goes through nothing at all; otherwise it needs a unit in the way.
        let before = setup
        self.tone = tone
        // Not set up for it yet: it will be, with this one.
        if setup == before {
            guard !needsSetup || output.isQueued, setup != .stereo(.none) else { return }
            if output.isQueued { return startAgainSoon() }
            output.setTone(tone)
            heardSpeed = speed
        } else {
            setUpAgain()
        }
    }

    /// Around the listener, this wide, or in stereo (nil).
    func setSurround(_ width: Float?) {
        guard width != surround else { return }
        let before = setup
        surround = width
        if setup != before {
            setUpAgain()
        } else if let width, isSurround, !needsSetup {
            output.setWidth(width)
        }
    }

    /// Another speed for a sound made ahead: it starts again with it, once, when a run of changes (a finger on
    /// the slider) is over.
    private func startAgainSoon() {
        needsSetup = true
        toneChanges += 1
        let change = toneChanges
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) { [weak self] in
            MainActor.assumeIsolated {
                guard let self, self.toneChanges == change, self.needsSetup else { return }
                self.setUpAgain()
            }
        }
    }

    /// Down, changed, and up again: a tenth of a second or so.
    private func setUpAgain() {
        needsSetup = true
        if output.isRunning, wantsPlay, currentID != 0 { startSound() }
    }

    /// In stereo from where the song is, whatever was wanted.
    private func dropSurround() {
        guard surround != nil else { return }
        surround = nil
        needsSetup = true
        if output.isRunning {
            lose()
            if wantsPlay, currentID != 0 { startSound() }
        }
        surroundRefused?()
    }

    /// Goes round a stretch of the song, its own time, from now until told otherwise (nil) or until a seek
    /// out of it. A song already past the end goes back into it, in step. False: there is no time left for it.
    @discardableResult
    func setLoop(_ loop: EngineLoop?) -> Bool {
        guard loop != self.loop else { return true }
        guard var song, currentID != 0 else { return false }
        if let loop {
            guard loop.start >= 0, loop.length >= 0.1 else { return false }
            if let mix = song.mix {
                // The mix that brings it in isn't the song: once it is over, the song's own file from here on.
                guard time >= mix.until || loop.start >= mix.until else { return false }
                if time >= mix.until { song.mix = nil }
                self.song = song
            }
        }
        let before = self.loop
        self.loop = loop
        if let target = pending?.seek {
            change(to: song, at: target)
            return true
        }
        guard changeAhead() else {
            self.loop = before
            return false
        }
        return true
    }

    /// Makes what plays again from a moment ahead, and crosses into it there. `old`: what plays now, when it
    /// is another file, to line the new one up on. False: the next song is too near.
    @discardableResult
    private func changeAhead(from old: EngineSong? = nil, attempt: Int = 0) -> Bool {
        settle()
        guard let song else { return false }
        // A change not yet heard gives way to this one, which has to be lined up on the same.
        let old = (pending == nil ? nil : replaced) ?? old
        replaced = old
        guard output.isRunning, wantsPlay, let feed = feeds[currentID], renderer.playingFeed == currentID else {
            change(to: song, at: time, isSeek: false)
            return true
        }
        var frame = feed.position + Int(Self.changeLead * Double(attempt + 1) * rate * Double(max(1, speed)))
        guard let near = feed.place(at: frame), near.song == turn else {
            // The next song is about to start: this one is left as it is.
            return false
        }
        // Not in the middle of the mix that brings it in: that isn't this song's file yet.
        if let mix = song.mix, old != nil, near.time < mix.until + 0.1 { frame += Int((mix.until + 0.1 - near.time) * rate) }
        guard let place = feed.place(at: frame), place.song == turn, frame < feed.lastFrame ?? Int.max else { return false }
        // Past the end of the loop by then: in it, on the same beat.
        let start = loop?.place(of: place.time) ?? place.time
        let made = makeFeed(rate: rate, lanes: lanes(for: song))
        let id = made.id, playing = currentID
        pending = (id, nil, attempt)
        let plan = song.steps(from: start)
        var twin: EngineSegment?
        if let old, old.segment.file != song.segment.file || old.parts != song.parts {
            twin = old.segment
            twin?.from = start + old.segment.offset
        }
        let next = follower(of: song, from: start)
        plans[id] = next
        asked[id] = self.next?.key
        made.start(plan.first, then: plan.then + (next?.steps(after: song) ?? []), twin: twin, loop: loop(in: song), ready: {
            Task { @MainActor in
                guard self.pending?.id == id, self.feeds[id] != nil else { return }
                guard self.output.isRunning, self.wantsPlay else {
                    // Paused meanwhile: it starts from where the song stopped.
                    return self.change(to: song, at: self.time, isSeek: false)
                }
                self.renderer.play(made, at: (playing, frame), fade: Int(Self.changeFade * self.rate), equalPower: false)
                made.setFlowing(true)
                self.lookClosely()
            }
        }, failed: { message in Task { @MainActor in self.feedFailed(id, message) } },
           nextFailed: { message in Task { @MainActor in self.nextFeedFailed(id, message) } })
        return true
    }

    /// The loop in the times of a song's file.
    private func loop(in song: EngineSong) -> EngineLoop? {
        loop.map { EngineLoop(start: $0.start + song.segment.offset, end: $0.end + song.segment.offset) }
    }

    /// Plays `song` from `time`, crossing into it as soon as it is ready. Not a seek: from the moment it is
    /// paused at.
    private func change(to song: EngineSong, at time: Double, isSeek: Bool = true) {
        let time = loop?.place(of: time) ?? time
        // The place left behind has seconds ready, and won't need more: from the network, reading on from there
        // would only be in the way of the new one.
        if isSeek { feeds[currentID]?.cancel() }
        let made = makeFeed(rate: rate, lanes: lanes(for: song))
        let id = made.id
        pending = (id, time, 0)
        let plan = song.steps(from: time)
        let next = follower(of: song, from: time)
        plans[id] = next
        asked[id] = self.next?.key
        made.start(plan.first, then: plan.then + (next?.steps(after: song) ?? []), loop: loop(in: song), ready: {
            Task { @MainActor in
                guard self.pending?.id == id else { return }
                self.pending = nil
                self.isWaiting = false
                // Playing again meanwhile: the same moment twice would be heard, so it goes in ahead.
                if !isSeek, self.wantsPlay, !self.renderer.isSilent {
                    self.changeAhead()
                    return
                }
                self.put(made)
                if self.wantsPlay {
                    made.setFlowing(true)
                    self.startTimer()
                    if self.output.isQueued, !self.output.isRunning { self.startSound() }
                }
                self.followNext()
            }
        }, failed: { message in Task { @MainActor in self.feedFailed(id, message) } },
           nextFailed: { message in Task { @MainActor in self.nextFeedFailed(id, message) } })
        if isSeek { hush(for: id) }
    }

    /// The place asked for is still on its way: what plays from the old one goes down.
    private func hush(for id: Int) {
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.seekPatience) { [weak self] in
            MainActor.assumeIsolated {
                guard let self, self.pending?.id == id, self.pending?.seek != nil, self.wantsPlay else { return }
                self.isWaiting = true
                guard self.output.isRunning else { return }
                if self.output.isQueued {
                    self.output.stop()
                    self.renderer.replaceWhileStopped(with: nil)
                } else {
                    self.renderer.play(nil, fade: Int(Self.seekFade * self.rate), equalPower: false)
                }
            }
        }
    }

    /// Hands a feed to the audio thread, to play at once.
    private func put(_ feed: EngineFeed) {
        currentID = feed.id
        turn = 0
        if output.isRunning, preparedRate == feed.rate, !output.isQueued {
            renderer.play(feed, fade: Int(Self.seekFade * feed.rate), equalPower: true)
        } else {
            // `load` has it stopped already when the rate changes.
            output.stop()
            renderer.prepare(rate: feed.rate)
            renderer.replaceWhileStopped(with: feed)
            if preparedRate != feed.rate { needsSetup = true }
        }
        letGo()
    }

    private func makeFeed(rate: Double, lanes: Int) -> EngineFeed {
        // One that waited to take over gives way.
        if let old = pending?.id, old != currentID, let feed = feeds[old] {
            feed.cancel()
        }
        lastID += 1
        let feed = EngineFeed(id: lastID, rate: rate, lanes: lanes)
        feeds[lastID] = feed
        return feed
    }

    /// Frees the feeds the audio thread is done with.
    private func letGo() {
        for (id, feed) in feeds where id != currentID && id != pending?.id {
            feed.cancel()
            // Never handed over, or let go by the audio thread.
            if feed.isReleased || !feed.handed {
                feeds[id] = nil
                plans[id] = nil
                asked[id] = nil
            }
        }
    }

    // MARK: The output

    private func startOutput() throws {
        guard !output.isRunning else { return }
        func prepare() throws {
            needsSetup = true
            try output.prepare(rate: rate, tone: tone, surround: isSurround ? surround : nil)
            preparedRate = rate
            heardSpeed = speed
            needsSetup = false
        }
        if needsSetup || preparedRate != rate {
            renderer.prepare(rate: rate)
            try prepare()
        }
        do {
            try output.start()
        } catch EngineError.unsupported where isSurround {
            // Not around the listener, then.
            surround = nil
            try prepare()
            try output.start()
            surroundRefused?()
        } catch {
            // Set up for a route that is gone: once more from the start.
            try prepare()
            try output.start()
        }
    }

    /// Stops the output once the sound has come down, unless it is wanted again. `fadingAt`: brought down
    /// only then.
    private func rest(after seconds: Double, fadingAt fading: Double? = nil) {
        stopToken += 1
        let token = stopToken
        if let fading {
            DispatchQueue.main.asyncAfter(deadline: .now() + fading) { [weak self] in
                MainActor.assumeIsolated {
                    guard let self, self.stopToken == token, !self.wantsPlay else { return }
                    self.renderer.setLevel(0)
                }
            }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds) { [weak self] in
            MainActor.assumeIsolated {
                guard let self, self.stopToken == token, !self.wantsPlay else { return }
                self.output.stop()
                self.renderer.restWhileStopped()
                self.feeds[self.currentID]?.setFlowing(false)
                self.letGo()
            }
        }
    }

    /// The output stopped by itself: the route changed. It starts again in a moment, once whoever decides
    /// what the change means (headphones gone: a pause) has had the time to.
    private func recover() {
        needsSetup = true
        lose()
        guard wantsPlay, currentID != 0 else { return }
        recoveries += 1
        let attempt = recoveries, token = stopToken
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { [weak self] in
            MainActor.assumeIsolated {
                guard let self, self.wantsPlay, self.stopToken == token, self.recoveries == attempt else { return }
                do {
                    guard self.mayRecover?() ?? true else { throw EngineError.unsupported("route") }
                    self.renderer.setLevel(self.level)
                    try self.startOutput()
                    self.recoveries = 0
                    self.isChanging = false
                } catch {
                    if attempt >= 8 {
                        self.recoveries = 0
                        self.giveUp(String(describing: error))
                    } else {
                        self.recover()
                    }
                }
            }
        }
    }

    private func giveUp(_ message: String) {
        let time = time
        clear()
        state = .idle
        rest(after: 0.05 + drain)
        failed?(message, time)
    }

    private func feedFailed(_ id: Int, _ message: String) {
        guard feeds[id] != nil, message != "cancelled", song != nil else { return }
        if id == pending?.id, currentID == 0 {
            // `load` says it, by throwing.
            broken = (id, message)
        } else if id == currentID || id == pending?.id {
            giveUp(message)
        }
    }

    private func nextFeedFailed(_ id: Int, _ message: String) {
        guard id == currentID || id == pending?.id else { return }
        nextFailed?(message)
    }

    // MARK: Following

    private func startTimer() {
        guard timer == nil else { return }
        let timer = DispatchSource.makeTimerSource(queue: .main)
        timer.schedule(deadline: .now() + 0.25, repeating: 0.25, leeway: .milliseconds(20))
        timer.setEventHandler { [weak self] in
            MainActor.assumeIsolated { self?.look() }
        }
        timer.resume()
        self.timer = timer
    }

    private func stopTimer() {
        timer?.cancel()
        timer = nil
    }

    /// Looks again very soon: something is about to happen.
    private func lookClosely(in seconds: Double = 0.03) {
        guard !closeLook else { return }
        closeLook = true
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds) { [weak self] in
            MainActor.assumeIsolated {
                guard let self else { return }
                self.closeLook = false
                if self.wantsPlay { self.look(tells: false) }
            }
        }
    }

    /// What the audio thread did since the last look. `tells`: says the time too.
    private func look(tells: Bool = true) {
        if let waiting = pending, waiting.seek == nil {
            settle()
            if pending == nil {
                // The change is made.
                followNext()
            } else if renderer.missedFeed == waiting.id {
                pending = nil
                feeds[waiting.id]?.cancel()
                if waiting.attempt < 3 {
                    changeAhead(from: replaced, attempt: waiting.attempt + 1)
                } else if let song {
                    change(to: song, at: time)
                }
            } else {
                lookClosely()
            }
        }
        letGo()
        if output.isRunning { lastLatency = max(0, output.latency) }
        if pending?.seek == nil {
            isWaiting = wantsPlay && !isChanging && feeds[currentID].map { $0.available() == 0 && $0.lastFrame == nil } ?? false
        }
        guard let feed = feeds[currentID], pending?.seek == nil, renderer.playingFeed == currentID else { return }
        let heard = feed.heard(latency: latencyFrames)
        guard let place = feed.place(at: heard) else { return }
        if place.song != turn {
            // The next song, as the feed had it: what follows it isn't known yet.
            guard let came = plans[currentID] else { return }
            turn = place.song
            song = came.song
            if next?.key == came.key { next = nil }
            loop = nil
            plans[currentID] = nil
            asked[currentID] = nil
            arrived?(came)
            // Whoever was told may have asked for something else.
            guard currentID == feed.id, pending?.seek == nil else { return }
            // A change that was meant for the song before is made for this one.
            if pending == nil { followNext() }
        }
        if tells { timeChanged?(place.time) }
        guard currentID == feed.id, wantsPlay, !ended else { return }
        if let last = feed.lastFrame, heard >= last {
            ended = true
            wantsPlay = false
            stopTimer()
            state = .paused
            // What a reverb still holds dies away by itself.
            if tail > 0 { rest(after: tail + 0.1, fadingAt: tail) } else {
                renderer.setLevel(0)
                rest(after: 0.5)
            }
            finished?()
            return
        }
        // The next song's start, or the end, to the hundredth of a second.
        if let event = feed.nextSong(after: heard) ?? feed.lastFrame {
            let left = Double(event - heard) / (rate * Double(max(0.1, speed)))
            if left < 0.27 { lookClosely(in: max(0.005, left + 0.005)) }
        }
    }

    /// Resumes a continuation once, whoever comes first.
    private final class Once: @unchecked Sendable {
        private let lock = NSLock()
        private var continuation: CheckedContinuation<String?, Never>?

        init(_ continuation: CheckedContinuation<String?, Never>) { self.continuation = continuation }

        func resume(_ value: String?) {
            lock.lock()
            let waiting = continuation
            continuation = nil
            lock.unlock()
            waiting?.resume(returning: value)
        }
    }
}

enum EngineError: LocalizedError {
    /// A file the engine doesn't play (Dolby, more than two channels).
    case unsupported(String)
    case unreadable(String)

    var errorDescription: String? {
        switch self {
        case .unsupported(let what), .unreadable(let what): return what
        }
    }
}
