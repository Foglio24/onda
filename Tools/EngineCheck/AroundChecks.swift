import Foundation

// The songs around the listener: what goes where, the queue made ahead for the system's renderer, and the engine
// on it, where a pause, a seek and another song have to be heard at once although the sound is made early.

/// Stands in for the system's renderer: keeps what it is given with the moment it is for, and plays it by a clock.
final class BenchSink: EngineSink, @unchecked Sendable {
    static let fade = 0.04
    private let lock = NSLock()
    private let rate: Double
    private let output: BenchOutput
    private var channels = [[Float]](repeating: [], count: EngineSurround.channelCount)
    private var since: UInt64?
    private var before = 0.0
    private var speed = 1.0
    private var isStill = false
    private var wasCut = false

    init(rate: Double, output: BenchOutput) {
        self.rate = rate
        self.output = output
    }

    /// The app's outputs, with this one in place of the system's.
    @MainActor static func outputs(with bench: BenchOutput, renderer: EngineRenderer, still: @escaping () -> Bool = { false },
                                   broken: @escaping () -> Bool = { false }) -> EngineOutputs {
        let around = EngineAroundOutput(renderer: renderer, effects: EngineEffects(parameters: EffectParameters()), ahead: { 0.3 },
                                        finish: { _ in { _, _ in } }, sink: { rate, tone in
            if bench.failures > 0 {
                bench.failures -= 1
                throw BenchOutput.NoRoute()
            }
            if broken() { throw EngineError.unsupported("surround") }
            let sink = BenchSink(rate: rate, output: bench)
            sink.isStill = still()
            bench.sink = sink
            return sink
        })
        return EngineOutputs(stereo: bench, around: around)
    }

    private var now: Double {
        before + (since.map { Double(DispatchTime.now().uptimeNanoseconds - $0) / 1e9 } ?? 0) * speed
    }
    var heard: Double { lock.withLock { isStill ? 0 : now } }

    func take(_ sound: UnsafePointer<UnsafeMutablePointer<Float>>, frames: Int, at frame: Int) {
        lock.withLock {
            for channel in channels.indices {
                channels[channel] += [Float](repeating: 0, count: max(0, frame - channels[channel].count))
                channels[channel] += UnsafeBufferPointer(start: sound[channel], count: frames)
            }
        }
    }

    func start(speed: Float) {
        lock.withLock {
            self.speed = Double(speed)
            since = DispatchTime.now().uptimeNanoseconds
        }
    }

    var pace: Float { lock.withLock { Float(speed) } }

    /// The route is gone, and the sound with it.
    func breakOff() { lock.withLock { wasCut = true } }

    /// Every channel, as far as it was heard.
    var sound: [[Float]] { lock.withLock { channels.map { Array($0.prefix(Int(now * rate))) } } }
    var soFar: [Float] { lock.withLock { Array(channels[EngineSurround.left].prefix(Int(now * rate))) } }

    func close() {
        let run = lock.withLock { () -> [Float] in
            let end = Int(now * rate), fade = wasCut ? 0 : Int(Self.fade * rate * speed)
            var run = Array(channels[EngineSurround.left].prefix(end + fade))
            for i in 0..<fade where end + i < run.count { run[end + i] *= 1 - Float(i + 1) / Float(fade) }
            return run
        }
        // From the main thread, which waits for the queue.
        MainActor.assumeIsolated {
            output.keep(run)
            if output.sink === self { output.sink = nil }
        }
    }
}

func checkSurround() {
    print("\nAround the listener: what goes where")
    /// The six channels of a song (or of its two parts), as the engine makes them.
    func remix(_ segment: EngineSegment, frames: Int, width: Float = 0.7, voice: Float = 1, block: Int = 700,
               effects parameters: EffectParameters = EffectParameters()) -> [[Float]] {
        let renderer = EngineRenderer(), effects = EngineEffects(parameters: parameters)
        renderer.prepare(rate: 44_100)
        effects.prepare(rate: 44_100)
        let surround = EngineSurround(renderer: renderer, effects: effects)
        surround.setWidth(width)
        surround.prepare(rate: 44_100)
        let feed = EngineFeed(id: 1, rate: 44_100, lanes: segment.parts == 1 ? EngineFeed.whole : EngineFeed.parted)
        feed.startsClean = true
        let ready = DispatchSemaphore(value: 0)
        feed.start(segment, then: [], ready: { ready.signal() }, failed: { _ in ready.signal() }, nextFailed: { _ in })
        feed.setFlowing(true)
        ready.wait()
        renderer.setParts(voice: voice, backing: 1)
        renderer.replaceWhileStopped(with: feed)
        renderer.setLevel(1)
        var made = [[Float]](repeating: [Float](repeating: 0, count: frames), count: EngineSurround.channelCount)
        let table = UnsafeMutablePointer<UnsafeMutablePointer<Float>>.allocate(capacity: made.count)
        let memory = (0..<made.count).map { _ in UnsafeMutablePointer<Float>.allocate(capacity: block) }
        for (i, channel) in memory.enumerated() { (table + i).initialize(to: channel) }
        var done = 0
        while done < frames {
            let count = min(block, frames - done)
            while feed.available() < count, !feed.isOver, feed.lastFrame == nil { usleep(500) }
            surround.render(into: table, frames: count)
            renderer.applyVolume(table, count: made.count, frames: count)
            for (i, channel) in memory.enumerated() { for k in 0..<count { made[i][done + k] = channel[k] } }
            done += count
        }
        feed.cancel()
        memory.forEach { $0.deallocate() }
        table.deallocate()
        return made
    }
    func level(_ x: [Float]) -> Double {
        let part = x.dropFirst(6_000)
        return (part.reduce(0.0) { $0 + Double($1) * Double($1) } / Double(max(1, part.count))).squareRoot()
    }

    let music = Sound.music(seed: 21, amplitude: 0.25, seconds: 3, rate: 44_100).softened, count = 120_000
    let whole = remix(segment("whole", music), frames: count)
    expect(whole[EngineSurround.left] == Array(music.left[..<count]) && whole[EngineSurround.right] == Array(music.right[..<count]),
           "a song in one piece stays in front, every sample as it is")
    expect(whole[EngineSurround.center].allSatisfy { $0 == 0 } && whole[EngineSurround.low].allSatisfy { $0 == 0 }
           && level(whole[EngineSurround.leftSurround]) > 0.02 * level(music.left) && level(whole[EngineSurround.leftSurround]) < level(music.left),
           "  with its ambience behind (\(format(level(whole[EngineSurround.leftSurround]) / level(music.left)))), nothing in the centre")

    let voice = Sound.tone([310, 470], amplitude: 0.2, seconds: 3).softened, backing = Sound.music(seed: 22, amplitude: 0.2, seconds: 3, rate: 44_100).softened
    let parted = EngineSegment(file: URL(fileURLWithPath: "/parted"), open: { [SoundSource(voice), SoundSource(backing)] }, parts: 2)
    let parts = remix(parted, frames: count)
    // The same as the file the present way makes, to the sample.
    var upmixer = SpatialUpmixer(sampleRate: 44_100, width: 0.7)
    var file = [[Float]](repeating: [Float](repeating: 0, count: count), count: SpatialUpmixer.channelCount)
    let pointers = file.indices.map { _ in UnsafeMutablePointer<Float>.allocate(capacity: count) }
    voice.left.withUnsafeBufferPointer { vl in voice.right.withUnsafeBufferPointer { vr in
        backing.left.withUnsafeBufferPointer { bl in backing.right.withUnsafeBufferPointer { br in
            upmixer.process(vocals: (vl.baseAddress!, vr.baseAddress!), instrumental: (bl.baseAddress!, br.baseAddress!), count: count, output: pointers)
        } }
    } }
    for (i, pointer) in pointers.enumerated() {
        file[i] = Array(UnsafeBufferPointer(start: pointer, count: count))
        pointer.deallocate()
    }
    expect(parts[EngineSurround.center] == file[SpatialUpmixer.center] && parts[EngineSurround.left] == file[SpatialUpmixer.left]
           && parts[EngineSurround.right] == file[SpatialUpmixer.right] && parts[EngineSurround.leftSurround] == file[SpatialUpmixer.leftSurround]
           && parts[EngineSurround.rightSurround] == file[SpatialUpmixer.rightSurround], "a song in two parts: the remix made for its file, to the sample")
    let odd = remix(parted, frames: count, block: 1_024), odder = remix(parted, frames: count, block: 333)
    expect(odd == parts && odder == parts, "  the same in blocks of any size")
    let sung = remix(parted, frames: count, voice: 0)
    expect(level(sung[EngineSurround.center]) < 1e-6 && zip(sung[EngineSurround.left].dropFirst(3_000), backing.left.dropFirst(3_000)).allSatisfy { abs($0 - $1) < 1e-6 },
           "  with the karaoke on, the voice is gone from the centre and the rest stays")
    let narrow = remix(parted, frames: count, width: 0.2)
    expect(level(narrow[EngineSurround.leftSurround]) < 0.4 * level(parts[EngineSurround.leftSurround]), "  narrower: less behind")

    let hall = EffectParameters()
    hall.set(reverb: 0.6, echo: 0)
    let wet = remix(parted, frames: count, effects: hall)
    expect(level(wet[EngineSurround.leftSurround]) > 1.05 * level(parts[EngineSurround.leftSurround])
           && wet.allSatisfy { $0.allSatisfy { abs($0) <= 1 } }, "the reverb is heard behind too (\(format(level(wet[EngineSurround.leftSurround]) / level(parts[EngineSurround.leftSurround]))) times as loud), nothing over full scale")
}

@MainActor
func checkAround() async {
    checkSurround()
    print("\nAround the listener: the engine")
    async let pausing: Void = checkAroundPlaying()
    async let changes: Void = checkAroundChanges()
    async let refused: Void = checkAroundRefused()
    async let random: Void = checkRandomly(around: true)
    _ = await (pausing, changes, refused, random)
}

/// Where the music of `sound` is at frame `at` of what was played.
private func placed(_ sound: Sound, in played: [Float], at: Int) -> Int? {
    guard at >= 0, at + 1_500 <= played.count else { return nil }
    return find(played[at..<(at + 1_500)], in: sound.left)
}

@MainActor
private func checkAroundPlaying() async {
    let a = Sound.music(seed: 31, amplitude: 0.3, seconds: 9, rate: 44_100, top: 900).softened
    let player = Player(around: true)
    let engine = player.engine
    engine.setSurround(0.7)
    try? await engine.load(song("a", a), rate: 44_100)
    engine.play()
    var late = await pause(1)
    expect(abs(engine.time - 1 - late) < 0.12, "it plays, and tells the time that is heard, not the one made ahead (\(format(engine.time)) s after a second)")
    // A pause: heard at once, and nothing of what was ready is lost or doubled.
    let before = player.output.place.frame
    engine.pause()
    let paused = engine.time
    expect(player.output.sink == nil && player.output.runs.count == 1 && player.output.runs[0].count - before < 3_000 && engine.state == .paused,
           "a pause is heard at once, not after what is ready")
    await pause(0.3)
    expect(engine.time == paused, "  and the time stays (\(format(paused)) s)")
    engine.play()
    await pause(0.7)
    let first = player.output.runs[0]
    // The first run dies away over its last moments; the second takes up where that began.
    let end = first.count - Int(BenchSink.fade * 44_100), again = player.output.played.dropFirst(first.count)
    let from = placed(a, in: Array(again), at: 2_000).map { $0 - 2_000 }
    expect(from.map { abs($0 - end) < 40 } ?? false, "  playing again, it goes on from the very sample (\(from ?? -1) after \(end))")
    // A seek: at once too.
    let asked = player.output.place.frame
    engine.seek(to: 5)
    late = await pause(0.12)
    expect(player.output.runs.count == 2 && player.output.runs[1].count - asked < 8_000, "a seek isn't heard late")
    late += await pause(0.4)
    let heard = Array(player.output.played.dropFirst(player.output.runs.reduce(0) { $0 + $1.count }))
    let place = placed(a, in: heard, at: 3_000).map { $0 - 3_000 }
    expect(place == 5 * 44_100 && abs(engine.time - 5.5 - late) < 0.15, "  it plays from there (\(format(engine.time)) s)")
    // Faster: a new run, on from the very sample; then the end.
    engine.setTone(EngineTone(speed: 1.5, keepsPitch: true))
    let runs = player.output.runs.count, time = engine.time
    late = await pause(0.8)
    expect(player.output.runs.count == runs + 1 && abs(engine.time - time - 1.14 - 1.5 * late) < 0.12, "faster: \(format(engine.time - time)) s in \(format(0.8 + late))")
    // The one left behind, less the moments it dies away in.
    let last = player.output.runs[runs].count - Int(BenchSink.fade * 44_100)
    let slow = placed(a, in: heard, at: 3_000).map { $0 - 3_000 + last }, fast = placed(a, in: player.output.sink?.soFar ?? [], at: 3_000).map { $0 - 3_000 }
    expect(slow != nil && fast != nil && abs(slow! - fast!) < 40, "  from where it was (\(fast ?? 0) after \(slow ?? 0))")
    await pause(2)
    expect(player.ends.count == 1 && engine.state == .paused, "the end is told once")
    await pause(0.6)
    expect(player.output.sink == nil && find(a.left[(8 * 44_100)..<(9 * 44_100 - 40)], in: player.output.played) != nil, "  after its last sample, and the output rests")
    expect(player.worst.step < 0.1 && player.worst.bend < 0.012, "no click anywhere (\(format(player.worst.bend, 5)), \(player.place))")
}

@MainActor
private func checkAroundChanges() async {
    let a = Sound.music(seed: 41, amplitude: 0.3, seconds: 9, rate: 44_100, top: 900).softened, b = Sound.music(seed: 42, amplitude: 0.3, seconds: 4, rate: 44_100, top: 900).softened
    let player = Player(around: true)
    let engine = player.engine
    try? await engine.load(song("a", a), rate: 44_100)
    engine.play()
    var late = await pause(0.6)
    // On, while it plays in stereo; off; and on again.
    engine.setSurround(0.7)
    late += await pause(0.7)
    expect(player.output.sink != nil && !player.output.isRunning && engine.isSurround && abs(engine.time - 1.2 - late) < 0.2, "turned on while a song plays: it goes on (\(format(engine.time)) s)")
    engine.setSurround(nil)
    late += await pause(0.5)
    expect(player.output.sink == nil && player.output.isRunning && abs(engine.time - 1.7 - late) < 0.2, "  and off (\(format(engine.time)) s)")
    engine.setSurround(0.5)
    await pause(0.4)
    // In another key: in stereo, and back.
    engine.setTone(EngineTone(semitones: 2))
    await pause(0.4)
    expect(player.output.isRunning && !engine.isSurround && player.output.tone.semitones == 2, "in another key it is in stereo")
    engine.setTone(EngineTone())
    await pause(0.4)
    expect(player.output.sink != nil && engine.isSurround, "  and back around when it is over")
    // A finger on the tempo: one new run when it is over, from the same moment.
    var before = player.output.runs.count, at = engine.time
    late = 0
    // Steps the machine left further apart than a finger's (0.12 s): the engine may take each for the last.
    var apart = 0
    for step in 1...6 {
        engine.setTone(EngineTone(speed: 1 + Float(step) * 0.05))
        let more = await pause(0.03)
        late += more
        if more > 0.08 { apart += 1 }
    }
    late += await pause(0.4)
    expect((before + 1...before + 1 + apart).contains(player.output.runs.count) && player.output.sink?.pace == 1.3 && abs(engine.time - at - 0.7 - 1.3 * late) < 0.2,
           "the tempo changed six times in a moment: one new run at the last (\(player.output.runs.count - before), \(format(engine.time - at)) s on)")
    (before, at) = (player.output.runs.count, engine.time)
    engine.setTone(EngineTone(speed: 1.2))
    engine.pause()
    await pause(0.3)
    let isStill = player.output.sink == nil
    engine.play()
    await pause(0.2)
    expect(isStill && player.output.sink?.pace == 1.2 && engine.time > at, "  and a pause right after a change: it plays on at the new one")
    engine.setTone(EngineTone())
    await pause(0.4)
    // The voice comes to the centre once the song is separated: on the same moment, without a stop.
    let runs = player.output.runs.count
    engine.replaceSong(with: EngineSong(trackID: "a", segment: EngineSegment(file: URL(fileURLWithPath: "/a2"), open: {
        [SoundSource(a.times(0.5)), SoundSource(a.times(0.5))] }, parts: 2)))
    await pause(1)
    let center = player.output.sink?.sound[EngineSurround.center] ?? []
    let start = center.firstIndex { $0 != 0 } ?? 0
    expect(player.output.runs.count == runs && start > 1_000 && center.count - start > 8_000, "the song's parts take its place while it plays: the voice goes to the centre")
    let front = player.output.sink?.soFar ?? []
    expect(find(front[1_000..<2_500], in: a.left).map { place in
        // What stays in front of the voice is a known share of it, on the same samples.
        let at = place - 1_000 + start + 3_000, share = Double(front[start + 3_000]) / Double(a.left[at])
        return zip(front[(start + 3_000)..<(start + 5_000)], a.left[at..<(at + 2_000)]).allSatisfy { abs(Double($0) - share * Double($1)) < 0.05 }
    } ?? false, "  on the same samples")
    // The next song, joined on the sample.
    engine.setNext(EngineNext(key: "b", song: song("b", b), join: EngineJoin()))
    var waited = 0
    while player.arrivals.isEmpty, waited < 120 {
        await pause(0.05)
        waited += 1
    }
    await pause(0.3)
    expect(player.arrivals.map(\.key) == ["b"] && player.output.runs.count == runs && find(b.left[0..<3_000], in: player.output.played) != nil,
           "the next song follows without a stop, from its first sample")
    // The route: gone and back; a call.
    player.output.failures = 1
    player.output.breakRoute()
    await pause(0.8)
    expect(player.output.sink != nil && engine.state == .playing, "a route change: it goes on by itself")
    player.output.takenByACall { engine.interrupt() }
    let held = engine.time
    await pause(0.3)
    expect(player.output.sink == nil && engine.time == held && engine.state == .paused, "a call: it waits")
    expect(player.worst.step < 0.1 && player.worst.bend < 0.012 && player.errors.isEmpty, "no click anywhere (\(format(player.worst.step)), \(format(player.worst.bend, 5)), \(player.place))")
}

@MainActor
private func checkAroundRefused() async {
    // A renderer that takes the sound and never plays it, and one that can't be made.
    for (name, still, broken) in [("never plays", true, false), ("can't be made", false, true)] {
        let renderer = EngineRenderer(), bench = BenchOutput(renderer)
        let engine = SeaglassEngine(output: BenchSink.outputs(with: bench, renderer: renderer, still: { still }, broken: { broken }), renderer: renderer)
        var refusals = 0, errors = 0
        engine.surroundRefused = { refusals += 1 }
        engine.failed = { _, _ in errors += 1 }
        engine.setSurround(0.7)
        let a = Sound.tone([210, 300], seconds: 8).softened
        try? await engine.load(song("a", a), rate: 44_100)
        engine.play()
        await pause(4)
        expect(refusals == 1 && errors == 0 && bench.isRunning && !engine.isSurround && engine.time > 0.3 && engine.time < 4.1,
               "an output that \(name): in stereo, from where it was (\(format(engine.time)) s)")
        // As in the app, the output outlives the song: it stops by itself a moment later.
        engine.unload()
        await pause(0.7)
        expect(!bench.isRunning, "  and it rests when the song is let go")
        _ = engine
    }
}
