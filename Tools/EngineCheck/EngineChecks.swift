import Foundation

/// Stands in for the device: asks for sound at the pace it would be played, from a thread of its own, and
/// keeps it. A route that changes, an output that won't start and the device's delay can be put on.
@MainActor
final class BenchOutput: EngineOutput {
    var stoppedByItself: (() -> Void)?
    var refusedSurround: (() -> Void)?
    let isQueued = false
    private(set) var isRunning = false
    var latency = 0.02
    var failures = 0
    private(set) var preparations = 0
    private(set) var tone = EngineTone()
    var speed: Float { tone.speed }
    private var rate = 44_100.0

    let renderer: EngineRenderer
    private var worker: Worker?
    /// Everything that was played, each run of the output on its own.
    private(set) var runs: [[Float]] = []
    /// The runs the device itself cut short (a route gone, a call), where the sound can't but stop dead.
    private(set) var cut: Set<Int> = []
    /// What plays around the listener, when it does (see AroundChecks.swift): its front left is kept as a run.
    var sink: BenchSink?

    func keep(_ run: [Float]) { runs.append(run) }

    init(_ renderer: EngineRenderer) { self.renderer = renderer }

    struct NoRoute: Error {}

    func setWidth(_ width: Float) {}

    func prepare(rate: Double, tone: EngineTone, surround: Float?) throws {
        precondition(!isRunning, "set up while it runs")
        preparations += 1
        self.rate = rate
        self.tone = tone
    }

    func setTone(_ tone: EngineTone) {
        precondition(tone.path == self.tone.path, "the sound's path changed while it runs")
        self.tone = tone
        worker?.speed = Double(speed)
    }

    func start() throws {
        precondition(preparations > 0 && !isRunning)
        if failures > 0 {
            failures -= 1
            throw NoRoute()
        }
        isRunning = true
        let worker = Worker(renderer, rate: rate, speed: Double(speed))
        self.worker = worker
        worker.start()
    }

    @discardableResult
    func stop() -> Int? {
        guard isRunning else { return nil }
        isRunning = false
        runs.append(worker!.finish())
        worker = nil
        return nil
    }

    func breakRoute() {
        if sounds { cut.insert(runs.count) }
        if let sink { sink.breakOff() } else { stop() }
        stoppedByItself?()
    }

    func takenByACall(_ interrupt: () -> Void) {
        if sounds { cut.insert(runs.count) }
        interrupt()
    }

    /// Everything heard so far, one run after another.
    var played: [Float] { all.flatMap { $0 } }
    var all: [[Float]] { runs + (worker.map { [$0.soFar] } ?? sink.map { [$0.soFar] } ?? []) }
    /// The run going on (or to come), and how far it is.
    var place: (run: Int, frame: Int) { (runs.count, worker?.count ?? sink?.soFar.count ?? 0) }
    var sounds: Bool { isRunning || sink != nil }

    private final class Worker: @unchecked Sendable {
        let renderer: EngineRenderer
        let rate: Double
        private let lock = NSLock()
        private var stopping = false
        private var pace: Double
        private var sound: [Float] = []
        private let done = DispatchSemaphore(value: 0)

        init(_ renderer: EngineRenderer, rate: Double, speed: Double) {
            self.renderer = renderer
            self.rate = rate
            pace = speed
        }

        var speed: Double {
            get { lock.withLock { pace } }
            set { lock.withLock { pace = newValue } }
        }
        /// A copy of its own, made under the lock: an array shared between two threads looks like a race to
        /// the thread sanitizer.
        var soFar: [Float] {
            lock.withLock {
                sound.isEmpty ? [] : [Float](unsafeUninitializedCapacity: sound.count) { copy, count in
                    for i in 0..<sound.count { copy[i] = sound[i] }
                    count = sound.count
                }
            }
        }

        var count: Int { lock.withLock { sound.count } }

        func start() {
            let thread = Thread { [self] in
                var left = [Float](repeating: 0, count: 4_096), right = left
                var due = 0.0
                var last = DispatchTime.now().uptimeNanoseconds
                while !lock.withLock({ stopping }) {
                    let now = DispatchTime.now().uptimeNanoseconds
                    // A machine that was busy for a while doesn't owe the sound of all that time.
                    due += min(0.05, Double(now - last) / 1e9) * rate * speed
                    last = now
                    while due >= 256 {
                        renderer.render(&left, &right, frames: 256)
                        renderer.applyVolume(&left, &right, frames: 256)
                        lock.withLock { sound += left[..<256] }
                        due -= 256
                    }
                    usleep(1_500)
                }
                done.signal()
            }
            thread.stackSize = 1 << 20
            thread.start()
        }

        func finish() -> [Float] {
            lock.withLock { stopping = true }
            done.wait()
            return soFar
        }
    }
}

@MainActor
final class Player {
    let renderer = EngineRenderer()
    let output: BenchOutput
    let engine: SeaglassEngine
    var times: [Double] = []
    var arrivals: [(key: String, at: Date)] = []
    var ends: [Date] = []
    var errors: [(String, Double)] = []
    var nextErrors = 0
    /// What a player does when the next song comes.
    var onArrival: ((EngineNext) -> Void)?

    /// As in the app, a player lives as long as the program.
    private static var all: [Player] = []

    /// `around`: it can play around the listener too.
    init(around: Bool = false) {
        let output = BenchOutput(renderer)
        self.output = output
        engine = SeaglassEngine(output: around ? BenchSink.outputs(with: output, renderer: renderer) : output, renderer: renderer)
        Self.all.append(self)
        engine.timeChanged = { [unowned self] in times.append($0) }
        engine.arrived = { [unowned self] in arrivals.append(($0.key, Date())); onArrival?($0) }
        engine.finished = { [unowned self] in ends.append(Date()) }
        engine.failed = { [unowned self] in errors.append(($0, $1)) }
        engine.nextFailed = { [unowned self] _ in nextErrors += 1 }
    }

    /// The worst jump from one frame to the next, and the worst corner, over every run of the output.
    var worst: (step: Double, bend: Double) {
        var step = 0.0, bend = 0.0
        for (index, run) in output.all.enumerated() where run.count > 2 {
            // The device starts and stops on silence: what comes before and after is 0.
            let goesOn = output.cut.contains(index) || (output.sounds && index == output.runs.count)
            let x = [0, 0] + run + (goesOn ? [] : [0, 0])
            step = zip(x, x.dropFirst()).reduce(step) { max($0, Double(abs($1.0 - $1.1))) }
            let rough = roughness(x)
            if rough.value > bend {
                place = "run \(index + 1) of \(output.all.count), frame \(rough.at) of \(run.count)"
                worstAt = (index, rough.at)
            }
            bend = max(bend, rough.value)
        }
        return (step, bend)
    }
    /// Where the worst corner was.
    private(set) var place = ""
    private var worstAt = (run: 0, frame: 0)
    /// What was asked for, and where the sound was then: the last of it before the worst corner is likely why.
    private var asked: [(run: Int, frame: Int, what: String)] = []
    func note(_ what: @autoclosure () -> String) { asked.append((output.place.run, output.place.frame, what())) }
    var story: String {
        let before = asked.filter { ($0.run, $0.frame) <= (worstAt.run, worstAt.frame) }.suffix(24)
        return before.map { "      run \($0.run + 1), \($0.frame): \($0.what)" }.joined(separator: "\n")
    }
}

/// Waits, and tells how much longer than asked it took: a busy machine wakes it late, and the sound, which goes by the
/// clock, is that much further on.
@discardableResult func pause(_ seconds: Double) async -> Double {
    let began = DispatchTime.now().uptimeNanoseconds
    try? await Task.sleep(nanoseconds: UInt64(seconds * 1e9))
    return Double(DispatchTime.now().uptimeNanoseconds - began) / 1e9 - seconds
}

func song(_ name: String, _ sound: Sound, gain: Float = 1) -> EngineSong {
    EngineSong(trackID: name, segment: segment(name, sound, gain: gain))
}

/// Finds `piece` in `sound` exactly: the frame it starts at.
func find(_ piece: ArraySlice<Float>, in sound: [Float]) -> Int? {
    let first = Array(piece.prefix(64))
    guard sound.count >= piece.count else { return nil }
    for i in 0...(sound.count - piece.count) where sound[i] == first[0] && sound[i + 1] == first[1] && sound[i + 63] == first[63] {
        if Array(sound[i..<(i + piece.count)]) == Array(piece) { return i }
    }
    return nil
}

@MainActor
func checkEngine() async {
    // They play in real time, and mostly wait: side by side.
    if !CommandLine.arguments.contains("--random-only") {
        async let playing: Void = checkPlaying()
        async let joining: Void = checkJoining()
        async let mixes: Void = checkMixes()
        async let parts: Void = checkParts()
        async let output: Void = checkOutput()
        async let loops: Void = checkLoops()
        async let singing: Void = checkSinging()
        async let tones: Void = checkTones()
        _ = await (playing, joining, mixes, parts, output)
        _ = await (loops, singing, tones)
    }
    if !CommandLine.arguments.contains("--steps-only") { await checkRandomly() }
}

@MainActor
private func checkPlaying() async {
    let a = Sound.tone([210, 300], seconds: 4).softened
    let player = Player()
    let engine = player.engine
    try? await engine.load(song("a", a), rate: 44_100)
    expect(engine.state == .paused && engine.time == 0 && player.output.played.isEmpty, "a song made ready: paused, at its start, no sound")
    engine.play()
    var late = await pause(1)
    let time = engine.time
    expect(abs(time - 1 - late) < 0.12 && player.times.count >= 3 && player.times == player.times.sorted(), "it plays, and tells its time (\(format(time)) s after a second; told \(player.times.map { format($0) }))")
    engine.pause()
    await pause(0.3)
    let stopped = engine.time
    expect(!player.output.isRunning && engine.state == .paused, "paused, the output rests")
    engine.play()
    await pause(0.4)
    engine.seek(to: 2.5)
    expect(engine.time == 2.5, "a seek tells the new time at once")
    await pause(2.4)
    expect(player.ends.count == 1 && engine.state == .paused && !player.output.isRunning, "the end is told once, and the output rests")
    let heard = player.output.played
    let whole = find(a.left[0..<Int(stopped * 44_100 - 2_000)], in: heard)
    expect(whole != nil && heard[..<(whole ?? 0)].allSatisfy { $0 == 0 }, "from its first sample, nothing missing or doubled")
    expect(find(a.left[(Int(2.55 * 44_100))...].dropLast(10), in: heard) != nil, "after the seek, to its last")
    expect(player.worst.step < 0.04 && player.worst.bend < 0.004, "no click anywhere (\(format(player.worst.bend, 5)), \(player.place))")
    // Again from the start, as "Ripeti il brano" does.
    engine.seek(to: 0)
    engine.play()
    late = await pause(0.5)
    expect(engine.state == .playing && abs(engine.time - 0.5 - late) < 0.12, "it plays again from the start")
    engine.unload()
    expect(engine.state == .idle && engine.time == 0, "let go")
    await pause(0.7)
    expect(!player.output.isRunning && player.worst.bend < 0.004, "  with no click, and the output rests")
}

@MainActor
private func checkJoining() async {
    let a = Sound.tone([210, 300], seconds: 2).softened, b = Sound.tone([170, 260], seconds: 2).softened, c = Sound.tone([190, 240], seconds: 1.5).softened
    let player = Player()
    let engine = player.engine
    try? await engine.load(song("a", a), rate: 44_100)
    engine.setNext(EngineNext(key: "a>b", song: song("b", b), join: EngineJoin()))
    player.onArrival = { if $0.key == "a>b" { engine.setNext(EngineNext(key: "b>b", song: song("b", b), join: EngineJoin())) }
                         if $0.key == "b>b" { engine.setNext(EngineNext(key: "b>c", song: song("c", c), join: EngineJoin())) } }
    let start = Date()
    engine.play()
    let overslept = await pause(3)
    expect(player.arrivals.count == 1 && abs((player.arrivals.first?.at.timeIntervalSince(start) ?? 0) - 2.02) < 0.12 && abs(engine.time - 1 - overslept) < 0.12,
           "the next song is told as it is heard (\(format(player.arrivals.first?.at.timeIntervalSince(start) ?? 0)) s), and its own time runs (\(format(engine.time)) s)")
    await pause(5.2)
    let heard = player.output.played
    expect(player.arrivals.map(\.key) == ["a>b", "b>b", "b>c"] && player.ends.count == 1, "the same song twice in a row counts as two; the last one's end is told")
    expect(find((a.left + b.left + b.left + c.left)[...], in: heard) != nil, "four songs in a row: every sample of each, nothing in between")

    // The next one changed when what was ready already went into it: made again, and nothing heard of it.
    let long = Sound.tone([210, 300], seconds: 10).softened
    let late = Player()
    try? await late.engine.load(song("long", long), rate: 44_100, at: 0)
    late.engine.setNext(EngineNext(key: "long>b", song: song("b", b), join: EngineJoin(at: 2, fade: 0.5, equalPower: true)))
    late.engine.play()
    var more = await pause(0.8)
    late.engine.setNext(nil)
    more += await pause(1.8)
    expect(late.arrivals.isEmpty && abs(late.engine.time - 2.6 - more) < 0.15, "a next song taken back in time doesn't come")
    late.engine.setNext(EngineNext(key: "long>c", song: song("c", c), join: EngineJoin(at: 3.6, fade: 0.5, equalPower: true)))
    await pause(1.6)
    expect(late.arrivals.map(\.key) == ["long>c"], "another one, put in a second ahead, does")
    let kept = late.output.played
    let origin = find(long.left[0..<2_000], in: kept) ?? 0
    expect(largestDifference(kept[origin...], long.left[..<Int(3.59 * 44_100)]) < 1e-6, "  and the song playing never stirred")
    expect(late.worst.bend < 0.004, "  no click (\(format(late.worst.bend, 5)), \(late.place))")

    // The next song's file is missing: this one plays to its end.
    let alone = Player()
    try? await alone.engine.load(song("c", c), rate: 44_100)
    var bad = song("bad", c)
    bad.segment = EngineSegment(file: URL(fileURLWithPath: "/missing"), open: { throw SoundSource.Broken() })
    alone.engine.setNext(EngineNext(key: "bad", song: bad, join: EngineJoin()))
    alone.engine.play()
    await pause(2)
    expect(alone.nextErrors == 1 && alone.ends.count == 1 && alone.errors.isEmpty, "the next song's file missing: told, and this one ends as it should")
    // A song that can't be opened, and one that breaks while it plays.
    var refused = false
    do { try await alone.engine.load(bad, rate: 44_100) } catch { refused = !(error is CancellationError) }
    expect(refused, "a song whose file can't be opened is refused")
    try? await alone.engine.load(EngineSong(trackID: "x", segment: segment("x", long, failsAt: Int(8.5 * 44_100))), rate: 44_100, at: 1)
    alone.engine.play()
    await pause(0.6)
    alone.engine.seek(to: 5.2)
    await pause(0.5)
    expect(alone.errors.count == 1 && alone.engine.state == .idle && (alone.errors.first?.1 ?? 0) == 5.2, "a file that breaks is told, with where the song was")
}

@MainActor
private func checkMixes() async {
    // Two AutoMix transitions in a row, their files off by an encoder's delay; the output changes route,
    // and the volume, in the middle.
    let made = mixPair(late: 1_105, gain: 1)
    let player = Player()
    let engine = player.engine
    try? await engine.load(song("song", made.song.softened), rate: 44_100)
    var next = EngineSong(trackID: "next", segment: segment("next", made.next))
    next.mix = (segment("mix", made.mix, offset: 3), EngineJoin(at: 5.5, fade: 0.08, aligned: true), 2.5)
    engine.setNext(EngineNext(key: "mix", song: next, join: EngineJoin(at: 4, fade: 0.08, aligned: true), from: -2))
    let last = Sound.tone([190, 240], seconds: 1.5).softened
    player.onArrival = { if $0.key == "mix" { engine.setNext(EngineNext(key: "last", song: song("last", last), join: EngineJoin(at: 7, fade: 0.5, equalPower: true))) } }
    engine.play()
    let late = await pause(6)
    expect(player.arrivals.map(\.key) == ["mix"] && abs(engine.time - late) < 0.12, "AutoMix: the next song's time as its mix plays (\(format(engine.time)) s)")
    await pause(6)
    let heard = player.output.played
    let from = 1_000
    let start = (find(made.ideal.left[from..<(from + 2_000)], in: heard) ?? from) - from
    let end = min(heard.count - start, Int(9.9 * 44_100))
    expect(largestDifference(heard[(start + from)..<(start + end)], made.ideal.left[from..<end]) < 1e-6, "  the song, the mix and the next song, as if they were one file")
    await pause(2.2)
    expect(player.arrivals.map(\.key) == ["mix", "last"] && player.worst.bend < 0.012, "  and on into the one after (\(player.arrivals.map(\.key)), \(format(player.worst.bend, 5)), \(player.place))")

    // A seek while the mix plays: the song's own file from there.
    let seeking = Player()
    try? await seeking.engine.load(song("song", made.song), rate: 44_100, at: 3.5)
    seeking.engine.setNext(EngineNext(key: "mix", song: next, join: EngineJoin(at: 4, fade: 0.08, aligned: true), from: -2))
    seeking.engine.play()
    await pause(1.5)
    seeking.engine.seek(to: 6)
    let more = await pause(1)
    expect(abs(seeking.engine.time - 7 - more) < 0.12 && find(made.next.left[(Int(6.2 * 44_100))..<(Int(6.7 * 44_100))], in: seeking.output.played) != nil,
           "a seek during a mix: the song's own file, there")
}

@MainActor
private func checkParts() async {
    let voice = Sound.tone([415], amplitude: 0.25, seconds: 8).softened, backing = Sound.tone([98, 147], amplitude: 0.5, seconds: 8).softened
    var whole = backing
    for i in 0..<whole.count { whole.left[i] += voice.left[i]; whole.right[i] += voice.right[i] }
    let player = Player()
    let engine = player.engine
    try? await engine.load(song("s", whole), rate: 44_100)
    engine.play()
    await pause(0.7)
    var parts = EngineSong(trackID: "s", segment: EngineSegment(file: URL(fileURLWithPath: "/parts"), open: { [SoundSource(voice), SoundSource(backing)] }))
    parts.parts = 2
    engine.setParts(voice: 1, backing: 1)
    engine.replaceSong(with: parts)
    await pause(1)
    let heard = player.output.played
    let start = find(whole.left[0..<2_000], in: heard) ?? 0
    expect(largestDifference(heard[start...], whole.left[...]) < 1e-5, "the karaoke's parts come in: nothing is heard to change")
    engine.setParts(voice: 0, backing: 1)
    await pause(0.8)
    let now = player.output.played.count
    expect(find(backing.left[(Int(1.9 * 44_100))..<(Int(2.2 * 44_100))], in: player.output.played) != nil, "  then the voice goes, the slider heard at once")
    engine.seek(to: 5)
    await pause(0.6)
    engine.replaceSong(with: song("s", whole))
    await pause(0.8)
    let after = player.output.played
    expect(now > 0 && find(backing.left[(Int(5.05 * 44_100))..<(Int(5.4 * 44_100))], in: after) != nil
           && find(whole.left[(Int(6.1 * 44_100))..<(Int(6.25 * 44_100))], in: after) != nil, "  a seek keeps it; off, the song is back whole at the same moment")
    engine.pause()
    await pause(0.2)
    engine.replaceSong(with: parts)
    engine.play()
    await pause(0.4)
    expect(player.worst.bend < 0.006 && engine.state == .playing, "  no click, turned on while paused too (\(format(player.worst.bend, 5)), \(player.place))")
}

@MainActor
private func checkOutput() async {
    let a = Sound.tone([210, 300], seconds: 9).softened
    let player = Player()
    let engine = player.engine
    try? await engine.load(song("a", a), rate: 44_100)
    engine.play()
    var late = await pause(0.6)
    // Another route: the output stops by itself, and comes back where it was.
    player.output.failures = 1
    player.output.breakRoute()
    late += await pause(0.8)
    expect(player.output.isRunning && engine.state == .playing && abs(engine.time - 1.15 - late) < 0.2, "a route change: it goes on by itself (\(format(engine.time)) s)")
    // Headphones pulled out: whoever plays asks for a pause, and nothing comes out of the speaker.
    let before = player.output.played.count
    player.output.breakRoute()
    engine.pause()
    await pause(0.5)
    expect(!player.output.isRunning && player.output.played.count - before < 2_000 && engine.state == .paused, "headphones gone and a pause: it stays quiet")
    engine.play()
    await pause(0.3)
    player.output.takenByACall { engine.interrupt() }
    let held = engine.time
    await pause(0.3)
    expect(!player.output.isRunning && engine.state == .paused && engine.time == held, "a call: stopped at once, and it waits")
    engine.play()
    // The tempo: faster, then back, and the song's time with it.
    let from = engine.time
    engine.setTone(EngineTone(speed: 1.5, keepsPitch: true))
    late = await pause(1)
    expect(abs(engine.time - from - 1.4 - 1.5 * late) < 0.25 && player.output.speed == 1.5, "half as fast again: \(format(engine.time - from)) s of song in one")
    engine.setTone(EngineTone(speed: 1.2, keepsPitch: true))
    let preparations = player.output.preparations
    await pause(0.3)
    expect(player.output.preparations == preparations && player.output.speed == 1.2, "  moved while it plays, without a stop")
    engine.setTone(EngineTone(speed: 1, keepsPitch: true))
    await pause(0.4)
    engine.setLevel(0.4)
    await pause(0.3)
    expect(player.output.isRunning && player.output.speed == 1 && player.worst.bend < 0.004, "  and back: no click (\(format(player.worst.bend, 5)), \(player.place))")
    player.output.failures = 100
    player.output.breakRoute()
    await pause(2.2)
    expect(player.errors.count == 1 && engine.state == .idle, "an output that never starts again is told")
}

/// A stretch of the song goes round while it plays, is changed, and let go.
@MainActor
private func checkLoops() async {
    let a = Sound.music(seed: 51, amplitude: 0.35, seconds: 12).softened, b = Sound.music(seed: 52, amplitude: 0.35, seconds: 4).softened
    let usual = max(roughness(a.left).value, roughness(b.left).value)
    let player = Player()
    let engine = player.engine
    var told: [EngineLoop?] = []
    engine.loopChanged = { told.append($0) }
    try? await engine.load(song("a", a), rate: 44_100, at: 1)
    engine.setNext(EngineNext(key: "a>b", song: song("b", b), join: EngineJoin(at: 11, fade: 0.5, equalPower: true)))
    engine.play()
    await pause(0.5)
    // Asked for at 1.5 s, inside it: round and round.
    let loop = EngineLoop(start: 1.2, end: 2.4)
    expect(engine.setLoop(loop) && engine.loop == loop, "a loop, while the song plays")
    var times: [Double] = []
    for _ in 0..<30 { await pause(0.1); times.append(engine.time) }
    expect(times.allSatisfy { $0 > 1.15 && $0 < 2.45 } && zip(times, times.dropFirst()).filter { $0 > $1 }.count >= 2, "  the song's time goes round with it")
    let turns = player.output.played
    let piece = Array(a.left[Int(1.5 * 44_100)..<Int(1.9 * 44_100)])
    var found: [Int] = [], from = 0
    while let at = find(piece[...], in: Array(turns[from...])) { found.append(from + at); from += at + piece.count }
    let gaps = zip(found, found.dropFirst()).map { $1 - $0 }
    expect(found.count >= 2 && gaps.allSatisfy { $0 == Int((1.2 * 44_100).rounded()) }, "  each round \(Int((1.2 * 44_100).rounded())) frames after the one before (\(gaps))")
    // Halved: the song may be past the new end, and comes back in step.
    engine.setLoop(EngineLoop(start: 1.2, end: 1.8))
    await pause(1.6)
    times = []
    for _ in 0..<12 { times.append(engine.time); await pause(0.05) }
    expect(times.allSatisfy { $0 > 1.15 && $0 < 1.85 }, "  halved while it plays: the shorter one (\(format(times.min() ?? 0, 2))–\(format(times.max() ?? 0, 2)) s)")
    // A seek inside keeps it, a pause too; one out of it lets it go.
    engine.seek(to: 1.4)
    expect(engine.loop != nil, "  a seek inside keeps it")
    engine.pause()
    await pause(0.2)
    engine.play()
    await pause(1)
    expect(engine.time > 1.15 && engine.time < 1.85, "  so does a pause")
    let before = engine.time
    engine.setLoop(nil)
    await pause(1)
    expect(engine.loop == nil && engine.time > 1.9 && engine.time - before < 1.2, "  let go: the song goes on from where it is (\(format(before, 2)) → \(format(engine.time, 2)) s)")
    engine.setLoop(EngineLoop(start: 2, end: 4))
    engine.seek(to: 9)
    expect(engine.loop == nil && told.last == .some(nil), "  a seek out of it lets it go, and says so")
    // Asked for after its end: back into it on the beat.
    await pause(0.5)
    engine.setLoop(EngineLoop(start: 8, end: 9))
    await pause(1)
    expect(engine.time >= 7.98 && engine.time < 9.02, "  asked for when the song has just gone past it: back in it (\(format(engine.time, 2)) s)")
    // Paused, let go, and the next song still comes.
    engine.pause()
    await pause(0.2)
    engine.setLoop(nil)
    await pause(0.2)
    engine.play()
    engine.seek(to: 10.4)
    await pause(1.4)
    expect(player.arrivals.map(\.key) == ["a>b"] && engine.loop == nil, "  and the next song comes in as it was to")
    engine.setLoop(EngineLoop(start: 0.4, end: 1))
    await pause(0.3)
    try? await engine.load(song("a", a), rate: 44_100)
    expect(engine.loop == nil && told.last == .some(nil), "  another song: no loop")
    expect(!engine.setLoop(EngineLoop(start: 3, end: 3.05)), "  too short to be one: refused")
    let worst = player.worst
    expect(worst.bend < usual * 1.6 + 0.0015 && player.renderer.gapCount == 0, "  no click anywhere (\(format(worst.bend, 5)), the songs' own \(format(usual, 5)), \(player.place))")

    // On the karaoke's parts, turned on and off while it goes round.
    let voice = Sound.music(seed: 53, amplitude: 0.15, seconds: 8).softened, backing = Sound.music(seed: 54, amplitude: 0.3, seconds: 8).softened
    var whole = backing
    for i in 0..<whole.count { whole.left[i] += voice.left[i]; whole.right[i] += voice.right[i] }
    let singer = Player()
    // The song's own file starts 700 frames later than the parts made from it.
    try? await singer.engine.load(song("s", Sound.silence(700) + whole), rate: 44_100, at: 1)
    singer.engine.play()
    await pause(0.3)
    singer.engine.setLoop(EngineLoop(start: 1, end: 2))
    await pause(0.8)
    var parts = EngineSong(trackID: "s", segment: EngineSegment(file: URL(fileURLWithPath: "/parts"), open: { [SoundSource(voice), SoundSource(backing)] }))
    parts.parts = 2
    singer.engine.setParts(voice: 1, backing: 1)
    singer.engine.replaceSong(with: parts)
    await pause(1.4)
    singer.engine.setParts(voice: 0, backing: 1)
    await pause(1.2)
    let sung = singer.output.played
    let middle = Array(backing.left[Int(1.3 * 44_100)..<Int(1.6 * 44_100)])
    expect(singer.engine.loop != nil && singer.engine.time < 2.05 && find(middle[...], in: sung) != nil, "a loop with the karaoke turned on in it: round again, without the voice")
    let own = roughness(whole.left).value
    expect(singer.worst.bend < own * 1.6 + 0.0015, "  no click (\(format(singer.worst.bend, 5)), the song's own \(format(own, 5)), \(singer.place))")

    // Parts whose file starts 25 ms before the song's own: its times, its loops and its level stay the song's.
    let early = Player()
    var late = EngineSong(trackID: "s", segment: EngineSegment(file: URL(fileURLWithPath: "/late"), open: {
        [SoundSource(Sound.silence(1_103) + voice), SoundSource(Sound.silence(1_103) + backing)]
    }, offset: 1_103.0 / 44_100, parts: 2))
    try? await early.engine.load(song("s", whole), rate: 44_100, at: 1)
    early.engine.play()
    await pause(0.3)
    early.engine.replaceSong(with: late)
    await pause(0.8)
    late.segment.gain = 0.98
    early.engine.setGain(0.98)
    await pause(0.8)
    early.engine.setLoop(EngineLoop(start: 3, end: 4))
    await pause(3)
    let heard = early.output.played
    let start = find(whole.left[Int(1.05 * 44_100)..<Int(1.25 * 44_100)], in: heard) ?? 0
    // A second and a half on, after two changes: the song hasn't moved.
    let there = start + Int(1.75 * 44_100), song = Int(1.05 * 44_100) + Int(1.75 * 44_100)
    expect(largestDifference(heard[there..<(there + 3_000)], whole.times(0.98).left[song..<(song + 3_000)]) < 1e-4,
           "parts from another file of the song: another level and a loop later, on the same samples (\(decibels(largestDifference(heard[there..<(there + 3_000)], whole.times(0.98).left[song..<(song + 3_000)]))))")
    let round = there + Int(0.2 * 44_100) + 44_100 + 600
    let first = 3 * 44_100 + 600
    expect(largestDifference(heard[round..<(round + 8_000)], whole.times(0.98).left[first..<(first + 8_000)]) < 1e-4, "  the loop where the song has it")
    expect(early.worst.bend < own * 1.6 + 0.0015, "  no click (\(format(early.worst.bend, 5)), \(early.place))")
}

/// The karaoke from one song to the next, whichever of them is in two parts.
@MainActor
private func checkSinging() async {
    func apart(_ name: String, _ seed: UInt64, seconds: Double) -> (song: EngineSong, backing: Sound) {
        let voice = Sound.music(seed: seed, amplitude: 0.15, seconds: seconds).softened, backing = Sound.music(seed: seed + 1, amplitude: 0.3, seconds: seconds).softened
        var song = EngineSong(trackID: name, segment: EngineSegment(file: URL(fileURLWithPath: "/" + name), open: { [SoundSource(voice), SoundSource(backing)] }))
        song.parts = 2
        return (song, backing)
    }
    let a = apart("a", 61, seconds: 2.5), c = apart("c", 65, seconds: 2)
    let b = Sound.music(seed: 63, amplitude: 0.4, seconds: 2).softened
    let player = Player()
    let engine = player.engine
    engine.setParts(voice: 0, backing: 1)
    try? await engine.load(a.song, rate: 44_100)
    engine.setNext(EngineNext(key: "a>b", song: song("b", b), join: EngineJoin()))
    player.onArrival = { if $0.key == "a>b" { engine.setNext(EngineNext(key: "b>c", song: c.song, join: EngineJoin())) } }
    engine.play()
    await pause(7.3)
    let heard = player.output.played
    expect(player.arrivals.map(\.key) == ["a>b", "b>c"] && player.ends.count == 1
           && find((a.backing.left + b.left + c.backing.left)[...], in: heard) != nil, "a karaoke song, a whole one, a karaoke song: no gap, no voice, every sample")
    // A whole song that plays, and one in parts put after it: room is made for its parts.
    let later = Player()
    later.engine.setParts(voice: 0, backing: 1)
    try? await later.engine.load(song("b", b), rate: 44_100)
    later.engine.play()
    await pause(0.4)
    later.engine.setNext(EngineNext(key: "b>c", song: c.song, join: EngineJoin(at: 1.6, fade: 0.3, equalPower: true)))
    await pause(1.7)
    expect(later.arrivals.map(\.key) == ["b>c"] && find(c.backing.left[15_000..<19_000], in: later.output.played) != nil && later.worst.bend < 0.012,
           "  put in after a whole one that plays: only its backing, and no click (\(format(later.worst.bend, 5)), \(later.place))")
}

/// The key and the speed: what the sound goes through for them, and when that has to be set up again.
@MainActor
private func checkTones() async {
    expect(EngineTone().path == .none && EngineTone(keepsPitch: false).path == .none && EngineTone(speed: 1.1).path == .stretch
           && EngineTone(speed: 1.1, keepsPitch: false).path == .turntable && EngineTone(semitones: -3).path == .stretch
           && EngineTone(speed: 0.9, keepsPitch: false, semitones: 2).path == .stretch, "the song as it is goes through nothing; a key or a speed through what it needs")
    expect(EngineTone(speed: 1.2, semitones: -3).cents == -300 && abs(EngineTone(speed: 2, keepsPitch: false, semitones: 1).cents - 1_300) < 0.01
           && abs(EngineTone(speed: 0.85, keepsPitch: false, semitones: 0).cents + 281.36) < 0.1, "  the key moves by as much as asked, on top of a turntable's own change")
    let a = Sound.tone([210, 300], seconds: 9).softened
    let player = Player()
    let engine = player.engine
    try? await engine.load(song("a", a), rate: 44_100)
    engine.setTone(EngineTone(semitones: 2))
    engine.play()
    await pause(0.5)
    let set = player.output.preparations
    expect(player.output.tone.semitones == 2, "a key set before the song starts")
    for semitones in [3, 4, 5, 6, -6, -1] {
        engine.setTone(EngineTone(semitones: semitones))
        await pause(0.05)
    }
    engine.setTone(EngineTone(speed: 1.1, semitones: -1))
    await pause(0.2)
    expect(player.output.preparations == set && player.output.tone == EngineTone(speed: 1.1, semitones: -1), "  moved while it plays, without a stop")
    engine.setTone(EngineTone(speed: 1.1, keepsPitch: false))
    await pause(0.5)
    expect(player.output.preparations == set + 1 && player.output.isRunning, "  a turntable's instead: set up again, and it goes on")
    engine.setTone(EngineTone())
    await pause(0.4)
    expect(player.output.tone.path == .none && engine.state == .playing && player.worst.bend < 0.004, "  and as it is again: no click (\(format(player.worst.bend, 5)), \(player.place))")
    // A reverb goes on after the last song's end; a song started meanwhile isn't cut by it.
    let short = Sound.tone([210, 300], seconds: 0.8).softened
    let ringing = Player()
    ringing.engine.tail = 0.8
    try? await ringing.engine.load(song("s", short), rate: 44_100)
    ringing.engine.play()
    await pause(1.2)
    expect(ringing.ends.count == 1 && ringing.output.isRunning && !ringing.renderer.isSilent, "the last song's end: what a reverb holds goes on")
    await pause(1)
    expect(!ringing.output.isRunning, "  and then the output rests")
    ringing.engine.seek(to: 0)
    ringing.engine.play()
    await pause(1.1)
    ringing.engine.seek(to: 0)
    ringing.engine.play()
    let late = await pause(0.6)
    expect(ringing.output.isRunning && ringing.engine.state == .playing && abs(ringing.engine.time - 0.6 - late) < 0.15, "  played again before that: it plays")
}

/// What people do, in no order: whatever happens, no click, one song at a time, and the times make sense.
@MainActor
func checkRandomly(around: Bool = false) async {
    let rounds = CommandLine.arguments.contains("--long") ? 12 : 4
    // Other orders than the usual ones: `--random-only --seed 7`.
    let seed = CommandLine.arguments.firstIndex(of: "--seed").flatMap { CommandLine.arguments.dropFirst($0 + 1).first }.flatMap { UInt64($0) } ?? 0
    var place = "", story = ""
    var bend = 0.0, step = 0.0, gaps = 0, wrong = 0, stuck = 0, orders = 0
    await withTaskGroup(of: Void.self) { group in
        for round in 0..<rounds {
            group.addTask { @MainActor in
                var random = Random(seed: (UInt64(round) + seed * 100) * 77 + 5)
                let sounds = (0..<5).map { Sound.tone([150 + Double($0) * 31, 260 + Double($0) * 17], amplitude: 0.4, seconds: 3 + Double($0) * 0.7).softened }
                let player = Player(around: around)
                let engine = player.engine
                if around { engine.setSurround(0.7) }
                @MainActor func anySong() -> EngineSong {
                    let i = Int(random.next() % 5)
                    var made = song("s\(i)", sounds[i], gain: random.unit() < 0.5 ? 1 : 0.6)
                    if random.unit() < 0.15 {
                        let sound = sounds[i]
                        made.segment = EngineSegment(file: URL(fileURLWithPath: "/p\(i)"), open: { [SoundSource(sound.times(0.4)), SoundSource(sound.times(0.6))] })
                        made.parts = 2
                    }
                    return made
                }
                @MainActor func follow() {
                    let next = anySong()
                    let join: EngineJoin
                    switch random.next() % 3 {
                    case 0: join = EngineJoin()
                    case 1: join = EngineJoin(at: 1 + random.unit() * 1.8, fade: 0.05 + random.unit() * 0.5, equalPower: true)
                    default: join = EngineJoin(at: 1 + random.unit() * 1.8, fade: 0.08, aligned: true)
                    }
                    player.note("next \(next.trackID) in \(next.parts), \(join)")
                    engine.setNext(random.unit() < 0.2 ? nil : EngineNext(key: "\(random.next())", song: next, join: join, from: random.unit() < 0.5 ? 0 : 0.7))
                }
                player.onArrival = { came in
                    player.note("arrived \(came.song.trackID)")
                    if engine.song?.trackID != came.song.trackID { wrong += 1 }
                    follow()
                }
                try? await engine.load(anySong(), rate: 44_100)
                follow()
                engine.play()
                for _ in 0..<160 {
                    orders += 1
                    let order = random.next() % (around ? 18 : 16)
                    player.note("order \(order) at \(format(engine.time)) of \(engine.song?.trackID ?? "-") in \(engine.song?.parts ?? 0), loop \(engine.loop.map { "\(format($0.start))–\(format($0.end))" } ?? "none"), \(engine.tone.path)")
                    switch order {
                    case 0, 1, 2: engine.seek(to: random.unit() * 3.2)
                    case 3: engine.pause()
                    case 4, 5: engine.play()
                    case 6, 7: follow()
                    case 8: engine.setGain(random.unit() < 0.5 ? 1 : 0.7)
                    case 9: engine.setParts(voice: Float(random.unit()), backing: Float(random.unit()))
                    case 10: if random.unit() < 0.4 { player.output.breakRoute() }
                    case 11: engine.setTone(EngineTone(speed: [1, 1, 1.25, 0.8][Int(random.next() % 4)], keepsPitch: random.unit() < 0.5))
                    case 12:
                        let made = anySong()
                        Task { @MainActor in
                            try? await engine.load(made, rate: random.unit() < 0.8 ? 44_100 : 48_000, at: random.unit() < 0.5 ? 0 : 1)
                            follow()
                            engine.play()
                        }
                    case 14:
                        let start = random.unit() * 2
                        engine.setLoop(random.unit() < 0.3 ? nil : EngineLoop(start: start, end: start + 0.15 + random.unit()))
                    case 16: engine.setSurround([nil, 0.4, 0.7, 1][Int(random.next() % 4)])
                    case 15: engine.setTone(EngineTone(semitones: Int(random.next() % 3) - 1))
                    default: engine.setLevel(Float(0.3 + 0.7 * random.unit()))
                    }
                    if engine.time < -0.01 || engine.time > 7 { wrong += 1 }
                    await pause(random.unit() * 0.12)
                    if player.ends.count > 0, engine.state == .paused { player.ends = []; engine.seek(to: 0); engine.play() }
                }
                // Left alone it plays on, at a pace that is the song's.
                engine.setLoop(nil)
                engine.setTone(EngineTone(speed: 1, keepsPitch: true))
                engine.setNext(nil)
                try? await engine.load(anySong(), rate: 44_100)
                engine.play()
                let late = await pause(1)
                if abs(engine.time - 1 - late) > 0.25 || engine.state != .playing { stuck += 1 }
                engine.unload()
                await pause(0.7)
                if player.output.sounds || !player.errors.isEmpty { stuck += 1 }
                let worst = player.worst
                if worst.bend > bend { (place, story) = ("round \(round), \(player.place)", player.story) }
                bend = max(bend, worst.bend)
                step = max(step, worst.step)
                gaps += player.renderer.gapCount
            }
        }
    }
    expect(wrong == 0 && stuck == 0, "\(orders) orders at random\(around ? ", around the listener and not" : ""): the song heard is the one told, and it always plays on (\(wrong) wrong, \(stuck) stuck)")
    expect(gaps == 0, "  never without sound (\(gaps))")
    expect(step < 0.05 && bend < 0.006, "  no jump and no click (\(format(step, 5)), \(format(bend, 5)), \(place))")
    if !(step < 0.05 && bend < 0.006) { print(story) }
}
