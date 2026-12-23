import Foundation

/// Stands in for the device: asks for sound at the pace it would be played, from a thread of its own, and
/// keeps it. A route that changes, an output that won't start and the device's delay can be put on.
@MainActor
final class BenchOutput: EngineOutput {
    var stoppedByItself: (() -> Void)?
    private(set) var isRunning = false
    var latency = 0.02
    var failures = 0
    private(set) var preparations = 0
    private(set) var speed: Float = 1
    private var rate = 44_100.0

    let renderer: EngineRenderer
    private var worker: Worker?
    /// Everything that was played, each run of the output on its own.
    private(set) var runs: [[Float]] = []
    /// The runs the device itself cut short (a route gone, a call), where the sound can't but stop dead.
    private(set) var cut: Set<Int> = []

    init(_ renderer: EngineRenderer) { self.renderer = renderer }

    struct NoRoute: Error {}

    func prepare(rate: Double, speed: Float, keepsPitch: Bool) throws {
        precondition(!isRunning, "set up while it runs")
        preparations += 1
        self.rate = rate
        self.speed = speed
    }

    func setSpeed(_ speed: Float) {
        self.speed = speed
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

    func stop() {
        guard isRunning else { return }
        isRunning = false
        runs.append(worker!.finish())
        worker = nil
    }

    func breakRoute() {
        if isRunning { cut.insert(runs.count) }
        stop()
        stoppedByItself?()
    }

    func takenByACall(_ interrupt: () -> Void) {
        if isRunning { cut.insert(runs.count) }
        interrupt()
    }

    /// Everything heard so far, one run after another.
    var played: [Float] { runs.flatMap { $0 } + (worker?.soFar ?? []) }
    var all: [[Float]] { runs + (worker.map { [$0.soFar] } ?? []) }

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
                [Float](unsafeUninitializedCapacity: sound.count) { copy, count in
                    for i in 0..<sound.count { copy[i] = sound[i] }
                    count = sound.count
                }
            }
        }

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

    init() {
        output = BenchOutput(renderer)
        engine = SeaglassEngine(output: output, renderer: renderer)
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
            let goesOn = output.cut.contains(index) || (output.isRunning && index == output.runs.count)
            let x = [0, 0] + run + (goesOn ? [] : [0, 0])
            step = zip(x, x.dropFirst()).reduce(step) { max($0, Double(abs($1.0 - $1.1))) }
            let rough = roughness(x)
            if rough.value > bend { place = "run \(index + 1) of \(output.all.count), frame \(rough.at) of \(run.count)" }
            bend = max(bend, rough.value)
        }
        return (step, bend)
    }
    /// Where the worst corner was.
    private(set) var place = ""
}

func pause(_ seconds: Double) async { try? await Task.sleep(nanoseconds: UInt64(seconds * 1e9)) }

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
        _ = await (playing, joining, mixes, parts, output)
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
    await pause(1)
    let time = engine.time
    expect(abs(time - 1) < 0.12 && player.times.count >= 3 && player.times == player.times.sorted(), "it plays, and tells its time (\(format(time)) s after a second)")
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
    await pause(0.5)
    expect(engine.state == .playing && abs(engine.time - 0.5) < 0.12, "it plays again from the start")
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
    await pause(3)
    expect(player.arrivals.count == 1 && abs((player.arrivals.first?.at.timeIntervalSince(start) ?? 0) - 2.02) < 0.12 && abs(engine.time - 1) < 0.12,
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
    await pause(0.8)
    late.engine.setNext(nil)
    await pause(1.8)
    expect(late.arrivals.isEmpty && abs(late.engine.time - 2.6) < 0.15, "a next song taken back in time doesn't come")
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
    await pause(6)
    expect(player.arrivals.map(\.key) == ["mix"] && abs(engine.time - 0) < 0.12, "AutoMix: the next song's time as its mix plays (\(format(engine.time)) s)")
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
    await pause(1)
    expect(abs(seeking.engine.time - 7) < 0.12 && find(made.next.left[(Int(6.2 * 44_100))..<(Int(6.7 * 44_100))], in: seeking.output.played) != nil,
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
    await pause(0.6)
    // Another route: the output stops by itself, and comes back where it was.
    player.output.failures = 1
    player.output.breakRoute()
    await pause(0.8)
    expect(player.output.isRunning && engine.state == .playing && abs(engine.time - 1.15) < 0.2, "a route change: it goes on by itself (\(format(engine.time)) s)")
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
    engine.setSpeed(1.5, keepsPitch: true)
    await pause(1)
    expect(abs(engine.time - from - 1.4) < 0.25 && player.output.speed == 1.5, "half as fast again: \(format(engine.time - from)) s of song in one")
    engine.setSpeed(1.2, keepsPitch: true)
    let preparations = player.output.preparations
    await pause(0.3)
    expect(player.output.preparations == preparations && player.output.speed == 1.2, "  moved while it plays, without a stop")
    engine.setSpeed(1, keepsPitch: true)
    await pause(0.4)
    engine.setLevel(0.4)
    await pause(0.3)
    expect(player.output.isRunning && player.output.speed == 1 && player.worst.bend < 0.004, "  and back: no click (\(format(player.worst.bend, 5)), \(player.place))")
    player.output.failures = 100
    player.output.breakRoute()
    await pause(2.2)
    expect(player.errors.count == 1 && engine.state == .idle, "an output that never starts again is told")
}

/// What people do, in no order: whatever happens, no click, one song at a time, and the times make sense.
@MainActor
private func checkRandomly() async {
    let rounds = CommandLine.arguments.contains("--long") ? 12 : 4
    var place = ""
    var bend = 0.0, step = 0.0, gaps = 0, wrong = 0, stuck = 0, orders = 0
    await withTaskGroup(of: Void.self) { group in
        for round in 0..<rounds {
            group.addTask { @MainActor in
                var random = Random(seed: UInt64(round) * 77 + 5)
                let sounds = (0..<5).map { Sound.tone([150 + Double($0) * 31, 260 + Double($0) * 17], amplitude: 0.4, seconds: 3 + Double($0) * 0.7).softened }
                let player = Player()
                let engine = player.engine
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
                    engine.setNext(random.unit() < 0.2 ? nil : EngineNext(key: "\(random.next())", song: next, join: join, from: random.unit() < 0.5 ? 0 : 0.7))
                }
                player.onArrival = { came in
                    if engine.song?.trackID != came.song.trackID { wrong += 1 }
                    follow()
                }
                try? await engine.load(anySong(), rate: 44_100)
                follow()
                engine.play()
                for _ in 0..<160 {
                    orders += 1
                    switch random.next() % 14 {
                    case 0, 1, 2: engine.seek(to: random.unit() * 3.2)
                    case 3: engine.pause()
                    case 4, 5: engine.play()
                    case 6, 7: follow()
                    case 8: engine.setGain(random.unit() < 0.5 ? 1 : 0.7)
                    case 9: engine.setParts(voice: Float(random.unit()), backing: Float(random.unit()))
                    case 10: if random.unit() < 0.4 { player.output.breakRoute() }
                    case 11: engine.setSpeed([1, 1, 1.25, 0.8][Int(random.next() % 4)], keepsPitch: random.unit() < 0.5)
                    case 12:
                        let made = anySong()
                        Task { @MainActor in
                            try? await engine.load(made, rate: random.unit() < 0.8 ? 44_100 : 48_000, at: random.unit() < 0.5 ? 0 : 1)
                            follow()
                            engine.play()
                        }
                    default: engine.setLevel(Float(0.3 + 0.7 * random.unit()))
                    }
                    if engine.time < -0.01 || engine.time > 7 { wrong += 1 }
                    await pause(random.unit() * 0.12)
                    if player.ends.count > 0, engine.state == .paused { player.ends = []; engine.seek(to: 0); engine.play() }
                }
                // Left alone it plays on, at a pace that is the song's.
                engine.setSpeed(1, keepsPitch: true)
                engine.setNext(nil)
                try? await engine.load(anySong(), rate: 44_100)
                engine.play()
                await pause(1)
                if abs(engine.time - 1) > 0.25 || engine.state != .playing { stuck += 1 }
                engine.unload()
                await pause(0.7)
                if player.output.isRunning || !player.errors.isEmpty { stuck += 1 }
                let worst = player.worst
                if worst.bend > bend { place = "round \(round), \(player.place)" }
                bend = max(bend, worst.bend)
                step = max(step, worst.step)
                gaps += player.renderer.gapCount
            }
        }
    }
    expect(wrong == 0 && stuck == 0, "\(orders) orders at random: the song heard is the one told, and it always plays on (\(wrong) wrong, \(stuck) stuck)")
    expect(gaps == 0, "  never without sound (\(gaps))")
    expect(step < 0.05 && bend < 0.006, "  no jump and no click (\(format(step, 5)), \(format(bend, 5)), \(place))")
}
