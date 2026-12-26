import Foundation

// Episodes and songs too long to be decoded whole: any place of the file, on the exact sample, with few
// requests, and the engine waiting for a slow or broken network without a click.

/// A made-up codec: a packet holds the number of its first sample, and a decoder that starts in the middle is
/// wrong at first, as Opus is.
final class FakeDecoder: OpusDecoding {
    private let sound: [Int16]
    private var skip: Int
    private var error: Double
    private var started = false

    init(_ sound: [Int16], skip: Int) {
        self.sound = sound
        self.skip = skip
        error = 9_000
    }

    static func packets(_ frames: Int, size: Int) -> [Data] {
        stride(from: 0, to: frames, by: 960).map { start in
            // Its first byte says 20 ms, as Opus's.
            Data([31 << 3] + withUnsafeBytes(of: UInt32(start).bigEndian) { Array($0) }) + Data(repeating: UInt8(start / 960 & 0xFF), count: size)
        }
    }

    func decode(_ packets: [Data], final: Bool) throws -> Data {
        var made: [Int16] = []
        for packet in packets {
            let start = packet.dropFirst().prefix(4).reduce(0) { $0 << 8 | Int($1) }
            if !started, start == 0 { error = 0 }
            started = true
            for i in start..<(start + 960) {
                let value = Double(i < sound.count / 2 ? sound[2 * i] : 0) + error
                error *= 0.997
                if skip > 0 {
                    skip -= 1
                    continue
                }
                made += [Int16(max(-32_768, min(32_767, value.rounded()))), i < sound.count / 2 ? sound[2 * i + 1] : 0]
            }
        }
        return made.withUnsafeBytes { Data($0) }
    }
}

/// A web server that holds one file, as slow and as broken as wanted.
final class FakeServer: @unchecked Sendable {
    private let file: Data
    private let lock = NSLock()
    private var delay = 0.0
    private var broken = false
    private var asked: [Range<Int>] = []

    init(_ file: Data) { self.file = file }

    struct Unreachable: Error {}

    func set(delay: Double? = nil, broken: Bool? = nil) {
        lock.withLock {
            self.delay = delay ?? self.delay
            self.broken = broken ?? self.broken
        }
    }
    var requests: [Range<Int>] { lock.withLock { asked } }
    func forget() { lock.withLock { asked = [] } }

    func fetch(_ range: Range<Int>) async throws -> (data: Data, total: Int) {
        let (delay, broken) = lock.withLock { () -> (Double, Bool) in
            asked.append(range)
            return (self.delay, self.broken)
        }
        if delay > 0 { try await Task.sleep(nanoseconds: UInt64(delay * 1e9)) }
        if broken { throw Unreachable() }
        return (file.subdata(in: min(range.lowerBound, file.count)..<min(range.upperBound, file.count)), file.count)
    }
}

/// An episode made here: its samples as they are heard, and the file that holds them.
struct Episode {
    let sound: Sound
    let coded: [Int16]
    let server: FakeServer
    let preSkip = 312

    init(seconds: Double, seed: UInt64, packet: Int = 320, late: Int = 0, indexed: Bool = true) {
        let made = Sound.music(seed: seed, amplitude: 0.35, seconds: seconds, rate: 48_000, top: 500).softened
        let whole = made.left.map { Int16(max(-32_768, min(32_767, ($0 * 32_768).rounded()))) }
        let other = made.right.map { Int16(max(-32_768, min(32_767, ($0 * 32_768).rounded()))) }
        var heard = made
        heard.left = whole.map { Float($0) / 32_768 }
        heard.right = other.map { Float($0) / 32_768 }
        sound = heard
        var coded = [Int16](repeating: 0, count: 2 * (whole.count + 312))
        for i in whole.indices {
            coded[2 * (i + 312)] = whole[i]
            coded[2 * (i + 312) + 1] = other[i]
        }
        self.coded = coded
        server = FakeServer(webm(FakeDecoder.packets(whole.count + 312, size: packet), preSkip: 312,
                                 duration: Double(whole.count + 312) / 48_000, indexed: indexed, late: late))
    }

    func stream(_ limits: LongOpusStream.Limits = Self.small) -> LongOpusStream {
        LongOpusStream(limits: limits) { [server] in try await server.fetch($0) }
    }

    func source(_ stream: LongOpusStream) -> EngineLongFile {
        EngineLongFile(stream) { [coded] _, skip, _ in FakeDecoder(coded, skip: skip) }
    }

    func song(_ stream: LongOpusStream, _ name: String = "episode") -> EngineSong {
        let make: @Sendable () throws -> [EngineSource] = { [self] in [source(stream)] }
        return EngineSong(trackID: name, segment: EngineSegment(file: stream.id, open: make))
    }

    /// The app's, for a file a tenth as big.
    static var small: LongOpusStream.Limits {
        var limits = LongOpusStream.Limits()
        limits.piece = 12 << 10
        limits.patience = 1.5
        limits.pause = 0.05
        return limits
    }
}

/// Waits here for what is done elsewhere: only on a thread of the checks' own.
private final class Answer<T>: @unchecked Sendable { var value: Result<T, Error>? }
func waitFor<T>(_ body: @escaping @Sendable () async throws -> T) -> Result<T, Error> {
    let box = Answer<T>(), done = DispatchSemaphore(value: 0)
    Task.detached {
        do { box.value = .success(try await body()) } catch { box.value = .failure(error) }
        done.signal()
    }
    done.wait()
    return box.value!
}

func checkLongFile() {
    print("\nLong episodes: the file")
    let episode = Episode(seconds: 240, seed: 91)
    func read(_ source: EngineLongFile, _ count: Int) -> (left: [Float], right: [Float])? {
        var left = [Float](repeating: 0, count: count), right = left, done = 0
        while done < count {
            let got = left.withUnsafeMutableBufferPointer { l in
                right.withUnsafeMutableBufferPointer { r in
                    try? source.read(l.baseAddress! + done, r.baseAddress! + done, count: min(3_000, count - done))
                }
            }
            guard let got else { return nil }
            if got == 0 { break }
            done += got
        }
        return (Array(left[..<done]), Array(right[..<done]))
    }

    let stream = episode.stream(), source = episode.source(stream)
    guard case .success(let index) = waitFor({ try await stream.open() }) else { return expect(false, "the head and the index are read") }
    expect(index.cues.count == 49 && index.head.preSkip == 312 && abs((stream.seconds ?? 0) - 240) < 0.001
           && episode.server.requests.count == 1,
           "the head and the index (\(index.cues.count) places) with one request, and nothing more until it is read")
    try? source.seek(to: 0)
    let first = read(source, 48_000)
    expect(first?.left == Array(episode.sound.left[..<48_000]) && first?.right == Array(episode.sound.right[..<48_000]), "its first second, every sample")
    Thread.sleep(forTimeInterval: 0.3)
    let kept = stream.kept, limits = Episode.small
    expect(kept >= limits.ahead && kept <= limits.ahead + limits.behind + limits.run, "\(kept) pieces kept ahead, not the whole file")

    // Anywhere, in any order: the sample it has from the start.
    var random = Random(seed: 5), wrong = 0, most = 0
    for _ in 0..<40 {
        let at = Int(random.unit() * 239 * 48_000)
        episode.server.forget()
        try? source.seek(to: at)
        if read(source, 9_000)?.left != Array(episode.sound.left[at..<(at + 9_000)]) { wrong += 1 }
        most = max(most, stream.kept)
    }
    expect(wrong == 0, "40 places at random: each on its exact sample (\(wrong) wrong)")
    expect(most <= limits.ahead + limits.behind + limits.run, "never more than \(most) pieces in memory")
    try? source.seek(to: 200 * 48_000)
    let rest = read(source, 60 * 48_000)
    expect(rest.map { $0.left.count >= 40 * 48_000 && $0.left.count < 40 * 48_000 + 960 && Array($0.left[..<(40 * 48_000)]) == Array(episode.sound.left[(200 * 48_000)...]) } ?? false,
           "from 200 s to the end: \(rest?.left.count ?? 0) frames")
    try? source.seek(to: 400 * 48_000)
    expect(read(source, 100)?.left.isEmpty == true, "past the end there is nothing")

    // Times rounded to the millisecond.
    let rounded = Episode(seconds: 30, seed: 92, late: 1)
    let other = rounded.source(rounded.stream())
    var off = 0
    for at in [0, 137_001, 700_123, 1_200_000] {
        try? other.seek(to: at)
        if read(other, 5_000)?.left != Array(rounded.sound.left[at..<(at + 5_000)]) { off += 1 }
    }
    expect(off == 0, "packets whose times are a millisecond off: still on the exact sample")

    // No index, or not a WebM at all: said, so that something else plays it.
    let plain = Episode(seconds: 20, seed: 93, indexed: false).stream()
    if case .failure(let error) = waitFor({ try await plain.open() }) {
        expect(error as? WebMIndex.IndexError == .missing, "a file without an index says so")
    } else { expect(false, "a file without an index says so") }
    let junk = FakeServer(Data(repeating: 7, count: 90_000))
    let nothing = LongOpusStream(limits: limits) { try await junk.fetch($0) }
    if case .failure = waitFor({ try await nothing.open() }) { expect(true, "what isn't a WebM is refused") } else { expect(false, "what isn't a WebM is refused") }

    // The network goes and comes back while someone waits; then it goes for good.
    let away = episode.stream(), waiting = episode.source(away)
    _ = waitFor { try await away.open() }
    episode.server.set(broken: true)
    DispatchQueue.global().asyncAfter(deadline: .now() + 0.6) { episode.server.set(broken: false) }
    try? waiting.seek(to: 120 * 48_000)
    expect(read(waiting, 4_000)?.left == Array(episode.sound.left[(120 * 48_000)..<(120 * 48_000 + 4_000)]), "the network away for a moment: it goes on when it is back")
    episode.server.set(broken: true)
    let asked = Date()
    try? waiting.seek(to: 10 * 48_000)
    expect(read(waiting, 4_000) == nil && Date().timeIntervalSince(asked) < 5 && away.failure != nil,
           "away for good: it gives up after \(format(Date().timeIntervalSince(asked), 1)) s")
    let closed = episode.stream()
    if case .failure = waitFor({ try await closed.open() }) { expect(true, "no network at all: said at once") } else { expect(false, "no network at all: said at once") }
    episode.server.set(broken: false)

    // A place left behind on a slow network: what was asked for it is called off, and doesn't hold up the next.
    episode.server.set(delay: 0.4)
    let hurried = episode.stream(), reader = episode.source(hurried)
    _ = waitFor { try await hurried.open() }
    for place in [30, 200, 60] {
        let left = episode.source(hurried)
        try? left.seek(to: place * 48_000)
        DispatchQueue.global().asyncAfter(deadline: .now() + 0.05) { left.stopWaiting() }
        _ = read(left, 100)
    }
    let began = Date()
    try? reader.seek(to: 130 * 48_000)
    let last = read(reader, 4_000)
    // Its bytes come in two or three requests, one after another.
    expect(last?.left == Array(episode.sound.left[(130 * 48_000)..<(130 * 48_000 + 4_000)]) && Date().timeIntervalSince(began) < 1.4 && hurried.called == 3,
           "three places left behind on a slow network: their requests are called off (\(hurried.called)), the fourth comes in \(format(Date().timeIntervalSince(began), 2)) s")
    episode.server.set(delay: 0)

    // Nobody wants it any more: whoever waits is let go.
    episode.server.set(delay: 30)
    let left = Episode.small, slow = LongOpusStream(limits: left) { try await episode.server.fetch($0) }
    let late = episode.source(slow)
    DispatchQueue.global().asyncAfter(deadline: .now() + 0.2) { late.stopWaiting() }
    let since = Date()
    expect(read(late, 100) == nil && Date().timeIntervalSince(since) < 2, "a reader nobody wants any more doesn't wait for the network")
    slow.cancel()
    episode.server.set(delay: 0)
}

/// The engine itself with an episode: places not there yet, a network that stops, the song after it.
@MainActor
func checkLongOnEngine() async {
    let episode = Episode(seconds: 240, seed: 94)
    let stream = episode.stream()
    let player = Player()
    var waits: [Bool] = []
    player.engine.waitingChanged = { waits.append($0) }
    do {
        try await player.engine.load(episode.song(stream), rate: 48_000, at: 60)
    } catch { return expect(false, "an episode starts where it was left (\(error))") }
    player.engine.play()
    let late = await pause(1)
    let left = episode.sound.left
    expect(abs(player.engine.time - 61 - late) < 0.15 && find(player.output.played[2_000..<20_000], in: Array(left[(59 * 48_000)..<(62 * 48_000)])) != nil,
           "an episode starts where it was left: at \(format(player.engine.time)) s after a second")

    // A place not there yet, from a slow network: the old one goes down, silence, then the new one.
    // The moment to look at is counted in samples played: a machine that wakes late would look once the place has come.
    episode.server.set(delay: 1.4)
    let asked = player.output.played.count, look = asked + 21_600
    player.engine.seek(to: 200)
    for _ in 0..<120 where player.output.played.count < look { await pause(0.01) }
    let place = player.engine.time, waiting = player.engine.isWaiting, heard = player.output.played
    let sounding = heard.count < look ? -1 : heard[(look - 3_000)..<look].filter { $0 != 0 }.count
    expect(place == 200 && waiting && sounding == 0,
           "a place still on its way is waited for in silence, and said (at \(format(place)) s, \(waiting ? "waiting" : "not waiting"), \(sounding) samples not silent)")
    // As long as the network takes, and then by the clock.
    var waited = 0
    while player.engine.isWaiting, waited < 300 {
        await pause(0.02)
        waited += 1
    }
    let came = player.engine.time, more = await pause(0.3)
    expect(came >= 200 && came < 200.3 && abs(player.engine.time - came - 0.3 - more) < 0.1 && !player.engine.isWaiting && waits == [true, false],
           "then it plays from there (from \(format(came)) to \(format(player.engine.time)) s)")
    expect(find(player.output.played.suffix(6_000)[...], in: Array(left[(200 * 48_000)..<(202 * 48_000)])) != nil, "every sample of it")

    // Several places one after another: only the last one counts.
    episode.server.set(delay: 0.7)
    for place in [20.0, 230, 45, 150] {
        player.engine.seek(to: place)
        await pause(0.1)
    }
    await pause(1.8)
    expect(player.engine.time > 150.2 && player.engine.time < 152.2, "four places in a row: it plays the last one (\(format(player.engine.time)) s)")
    episode.server.set(delay: 0)

    // The network stops for longer than what is ready: the sound dies away and comes back on the next sample.
    let far = LongOpusStream(limits: { var limits = Episode.small; limits.ahead = 4; limits.low = 2; limits.run = 2; limits.patience = 30; return limits }()) {
        try await episode.server.fetch($0)
    }
    let other = Player()
    var said: [Bool] = []
    other.engine.waitingChanged = { said.append($0) }
    try? await other.engine.load(episode.song(far), rate: 48_000, at: 10)
    other.engine.play()
    await pause(0.5)
    episode.server.set(broken: true)
    waited = 0
    while !other.engine.isWaiting, waited < 400 {
        await pause(0.05)
        waited += 1
    }
    let stopped = other.engine.time
    await pause(0.6)
    expect(other.engine.isWaiting && abs(other.engine.time - stopped) < 0.1, "the network gone: it waits at \(format(stopped)) s (\(format(other.engine.time)) s, \(said), \(other.errors))")
    episode.server.set(broken: false)
    waited = 0
    while other.engine.isWaiting, waited < 200 {
        await pause(0.05)
        waited += 1
    }
    await pause(0.5)
    let played = other.output.played
    // What came after the last real silence (a sample of the music may be 0 too).
    var zeros = 0, resumed = 0
    for (i, value) in played.enumerated() {
        zeros = value == 0 ? zeros + 1 : 0
        if zeros >= 1_000 { resumed = i + 1 }
    }
    guard played.count - resumed > 8_000 else { return expect(false, "back again it goes on (\(said), \(other.errors), \(played.count - resumed) frames)") }
    let back = find(played[(resumed + 2_000)..<(resumed + 8_000)], in: Array(left[(Int(stopped - 1) * 48_000)..<(Int(stopped + 4) * 48_000)]))
    expect(said == [true, false] && other.errors.isEmpty && back.map { Double($0) / 48_000 + Double(Int(stopped - 1)) < stopped + 0.4 } ?? false,
           "back again it goes on from there, with nothing lost (\(said), \(other.errors), \(back ?? -1))")

    // Faster, and to the end; the song after it follows on the sample.
    let short = Episode(seconds: 8, seed: 95), next = Sound.music(seed: 96, seconds: 3, rate: 48_000).softened
    let third = Player()
    try? await third.engine.load(short.song(short.stream()), rate: 48_000, at: 0)
    third.engine.setTone(EngineTone(speed: 2, keepsPitch: true))
    third.engine.setNext(EngineNext(key: "next", song: song("next", next), join: EngineJoin()))
    third.engine.play()
    await pause(6.5)
    let whole = third.output.played, ended = short.sound.left.suffix(3_000) + Array(repeating: 0, count: 0)
    let place = find(ended.prefix(2_000)[...], in: whole), start = find(next.left[1_000..<3_000], in: whole)
    expect(third.arrivals.count == 1 && third.ends.count == 1 && place != nil && start != nil && start! - place! - 4_000 < 960 && start! > place!,
           "at twice the speed, to its end, and the song after it with it")
    for player in [player, other, third] {
        let worst = player.worst
        expect(worst.step < 0.09 && worst.bend < 0.02, "no click (largest step \(format(worst.step)), corner \(format(worst.bend, 4)), \(player.place))")
    }

    // Left while it waits: nothing is left behind.
    episode.server.set(delay: 20)
    let last = Player(), gentle = episode.stream()
    let loading = Task { @MainActor in try? await last.engine.load(episode.song(gentle), rate: 48_000, at: 100) }
    await pause(0.2)
    last.engine.unload()
    let since = Date()
    _ = await loading.value
    expect(Date().timeIntervalSince(since) < 1 && last.errors.isEmpty, "a song left while it is waited for lets go at once")
    episode.server.set(delay: 0)
}
