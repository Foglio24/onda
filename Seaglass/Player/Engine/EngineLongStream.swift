import Foundation

/// An Opus episode or song too long to be decoded whole ahead of time, as `OpusStream` does with a song: an
/// hour of it would be 700 MB. What is near the place being heard is kept in memory as YouTube has it,
/// compressed (a few minutes of it), and Seaglass's engine decodes it as it goes (`EngineLongFile`). The file's
/// index says where each moment is, so any place is a request or two away, whatever comes before it.
///
/// Nothing but the file's head is fetched until something reads it.
final class LongOpusStream: @unchecked Sendable {
    /// Some of the file's bytes, and how many it has.
    typealias Fetch = @Sendable (Range<Int>) async throws -> (data: Data, total: Int)

    enum StreamError: Error {
        /// Fewer bytes than asked for.
        case short
        /// Another file than the one its first bytes came from.
        case changed
    }

    struct Limits: Sendable {
        /// The unit kept in memory: about eight seconds.
        var piece = 128 << 10
        /// Pieces asked for at once when someone is waiting, and when nobody is.
        var first = 2, run = 8
        /// Pieces kept after the place being read: filled up to `ahead` when fewer than `low` are left, in one
        /// go, so the radio rests in between. And before it, for a step back.
        var ahead = 48, low = 24, behind = 8
        var requests = 3
        /// Seconds someone waits for a network that doesn't answer, before giving up.
        var patience = 90.0
        /// Seconds between one try and the next, at first.
        var pause = 0.5
    }

    /// A made-up address, to tell this stream from others.
    let id = URL(string: "seaglass-long://stream/\(UUID().uuidString)")!
    private let fetch: Fetch
    private let limits: Limits

    private struct State {
        var index: WebMIndex?
        var total: Int?
        var pieces: [Int: Data] = [:]
        var loading: Set<Int> = []
        var calledOff = 0
        var tasks: [Int: (run: Range<Int>, task: Task<Void, Never>)] = [:]
        var lastTask = 0
        /// The piece read last, and whether anything was read at all.
        var focus: Int?
        var isFilling = true
        /// After a request that failed with nobody waiting: no more of them until then (system uptime).
        var restsUntil = 0.0
        var waiting: [Int: Waiting] = [:]
        var lastReader = 0
        var gone: Set<Int> = []
        var opening: [CheckedContinuation<WebMIndex, Error>] = []
        var failure: Error?
    }
    /// A thread of the engine's waiting for a piece (the head, without a number).
    private struct Waiting {
        let piece: Int?
        let gate: DispatchSemaphore
        let since: TimeInterval
    }
    private let lock = NSLock()
    private var state = State()

    init(limits: Limits = Limits(), fetch: @escaping Fetch) {
        self.limits = limits
        self.fetch = fetch
    }

    deinit { state.tasks.values.forEach { $0.task.cancel() } }

    private func withState<T>(_ body: (inout State) throws -> T) rethrows -> T {
        lock.lock()
        defer { lock.unlock() }
        return try body(&state)
    }

    private static var now: TimeInterval { ProcessInfo.processInfo.systemUptime }

    // MARK: From the player

    /// The file's head and index, fetched now unless they are there.
    @discardableResult
    func open() async throws -> WebMIndex {
        try await withCheckedThrowingContinuation { continuation in
            let known = withState { state -> Result<WebMIndex, Error>? in
                if let index = state.index { return .success(index) }
                if let failure = state.failure { return .failure(failure) }
                state.opening.append(continuation)
                return nil
            }
            if let known { return continuation.resume(with: known) }
            fill()
        }
    }

    /// Seconds of music, once `open`.
    var seconds: Double? {
        withState { state in
            state.index.flatMap { index in index.head.duration.map { max(0, $0 - Double(index.head.preSkip) / 48_000) } }
        }
    }

    /// Nothing more is fetched, and whoever waits is let go.
    func cancel() { fail(CancellationError()) }

    var failure: Error? { withState { $0.failure } }
    /// Pieces in memory, for the checks.
    var kept: Int { withState { $0.pieces.count } }
    /// Requests given up because their place was left, for the checks.
    var called: Int { withState { $0.calledOff } }

    // MARK: From the engine's threads

    func addReader() -> Int {
        withState { state in
            state.lastReader += 1
            return state.lastReader
        }
    }

    /// The reader isn't listened to any more: if it waits, it is let go.
    func removeReader(_ reader: Int) {
        let gate = withState { state -> DispatchSemaphore? in
            state.gone.insert(reader)
            return state.waiting.removeValue(forKey: reader)?.gate
        }
        gate?.signal()
    }

    /// The file's head and index, waited for.
    func index(for reader: Int) throws -> WebMIndex {
        try wait(reader, for: nil) { $0.index }
    }

    /// Up to `count` bytes from `offset` on, waited for when they aren't there yet; none at the file's end.
    func bytes(from offset: Int, count: Int, for reader: Int) throws -> Data {
        let number = offset / limits.piece
        let found = try wait(reader, for: number) { state -> Data? in
            if let total = state.total, offset >= total { return Data() }
            state.focus = number
            guard let piece = state.pieces[number] else { return nil }
            let start = offset - number * limits.piece
            return piece.subdata(in: start..<min(piece.count, start + count))
        }
        fill()
        return found
    }

    private func wait<T>(_ reader: Int, for piece: Int?, _ look: (inout State) throws -> T?) throws -> T {
        let gate = DispatchSemaphore(value: 0), since = Self.now
        while true {
            let found = try withState { state -> T? in
                if state.gone.contains(reader) { throw CancellationError() }
                if let found = try look(&state) {
                    state.waiting[reader] = nil
                    return found
                }
                if let failure = state.failure { throw failure }
                state.waiting[reader] = Waiting(piece: piece, gate: gate, since: since)
                return nil
            }
            if let found { return found }
            fill()
            gate.wait()
        }
    }

    // MARK: Fetching

    /// Starts the requests there is a reason for.
    private func fill() {
        let runs = withState { state -> [(id: Int, run: Range<Int>)] in
            let runs = plan(&state)
            return runs.map { run in
                state.loading.formUnion(run)
                state.lastTask += 1
                return (state.lastTask, run)
            }
        }
        for (id, run) in runs {
            let task = Task(priority: .userInitiated) { [weak self, fetch, limits] in
                await Self.load(run, id: id, fetch: fetch, limits: limits) { self }
            }
            withState { state in
                // Not over already.
                if state.loading.isSuperset(of: run), state.failure == nil { state.tasks[id] = (run, task) } else { task.cancel() }
            }
        }
    }

    private func plan(_ state: inout State) -> [Range<Int>] {
        guard state.failure == nil else { return [] }
        let last = state.total.map { ($0 - 1) / limits.piece } ?? Int.max
        func isNeeded(_ piece: Int, _ taken: [Range<Int>]) -> Bool {
            piece <= last && state.pieces[piece] == nil && !state.loading.contains(piece) && !taken.contains { $0.contains(piece) }
        }
        func run(from piece: Int, upTo count: Int, _ taken: [Range<Int>]) -> Range<Int> {
            var end = piece + 1
            while end < piece + count, isNeeded(end, taken) { end += 1 }
            return piece..<end
        }
        guard state.index != nil else {
            // The head, from the start on until the index is in.
            var next = 0
            while state.pieces[next] != nil { next += 1 }
            return state.loading.isEmpty && !(state.opening.isEmpty && state.waiting.isEmpty) && isNeeded(next, []) ? [next..<next + 1] : []
        }
        // What someone waits for comes alone.
        let wanted = Set(state.waiting.values.compactMap(\.piece)).filter { state.pieces[$0] == nil }
        guard wanted.isEmpty else {
            // What was asked for a place left behind would only be in its way.
            if let focus = state.focus {
                let near = focus - limits.behind..<focus + limits.ahead
                for (id, old) in state.tasks where !old.run.overlaps(near) && !wanted.contains(where: old.run.contains) {
                    old.task.cancel()
                    state.calledOff += 1
                    state.tasks[id] = nil
                    state.loading.subtract(old.run)
                }
            }
            return wanted.reduce(into: []) { runs, piece in
                if isNeeded(piece, runs) { runs.append(run(from: piece, upTo: limits.first, runs)) }
            }
        }
        guard let focus = state.focus, Self.now >= state.restsUntil else { return [] }
        var there = 0
        while state.pieces[focus + there] != nil { there += 1 }
        if focus + there > last || there >= limits.ahead { state.isFilling = false } else if there < limits.low { state.isFilling = true }
        guard state.isFilling else { return [] }
        var runs: [Range<Int>] = [], piece = focus
        while state.tasks.count + runs.count < limits.requests, piece < focus + limits.ahead, piece <= last {
            guard isNeeded(piece, runs) else {
                piece += 1
                continue
            }
            let next = run(from: piece, upTo: min(limits.run, focus + limits.ahead - piece), runs)
            runs.append(next)
            piece = next.upperBound
        }
        return runs
    }

    private static func load(_ run: Range<Int>, id: Int, fetch: Fetch, limits: Limits, _ stream: () -> LongOpusStream?) async {
        var attempt = 0
        while !Task.isCancelled {
            do {
                let start = run.lowerBound * limits.piece
                guard let end = stream().map({ min(run.upperBound * limits.piece, $0.total ?? Int.max) }) else { return }
                let got = try await fetch(start..<end)
                guard got.data.count == min(end, got.total) - start else { throw StreamError.short }
                stream()?.store(got.data, total: got.total, run: run, id: id)
                return
            } catch {
                attempt += 1
                guard !Task.isCancelled, stream()?.goesOn(after: error, attempt: attempt, run: run, id: id) == true else { return }
                try? await Task.sleep(nanoseconds: UInt64(limits.pause * min(8, pow(2, Double(attempt - 1))) * 1e9))
            }
        }
    }

    private var total: Int? { withState { $0.total } }

    private func store(_ data: Data, total: Int, run: Range<Int>, id: Int) {
        let (gates, opening) = withState { state -> ([DispatchSemaphore], [CheckedContinuation<WebMIndex, Error>]) in
            state.tasks[id] = nil
            state.loading.subtract(run)
            guard state.failure == nil else { return ([], []) }
            if let known = state.total, known != total { return (giveUp(StreamError.changed, &state), []) }
            state.total = total
            for piece in run {
                let start = (piece - run.lowerBound) * limits.piece
                guard start < data.count else { break }
                state.pieces[piece] = data.subdata(in: start..<min(data.count, start + limits.piece))
            }
            makeRoom(&state)
            var opened: [CheckedContinuation<WebMIndex, Error>] = []
            if state.index == nil {
                do {
                    var start = Data(), piece = 0
                    while let next = state.pieces[piece] {
                        start.append(next)
                        piece += 1
                    }
                    state.index = try WebMIndex(start)
                    // All of a file that never gets to it, or megabytes of one.
                    if state.index == nil, state.pieces.count * limits.piece >= min(total, 4 << 20) { throw WebMIndex.IndexError.missing }
                } catch {
                    return (giveUp(error, &state), [])
                }
                if state.index != nil { swap(&opened, &state.opening) }
            }
            return (state.waiting.values.map(\.gate), opened)
        }
        if let index = withState({ $0.index }) { opening.forEach { $0.resume(returning: index) } }
        gates.forEach { $0.signal() }
        if withState({ $0.failure }) == nil { fill() } else { tellOpening() }
    }

    /// What is far from the place being read goes, what is behind it first.
    private func makeRoom(_ state: inout State) {
        guard let focus = state.focus else { return }
        let most = limits.behind + limits.ahead + limits.run
        while state.pieces.count > most {
            let far = state.pieces.keys.max { a, b in
                func distance(_ piece: Int) -> Int { piece < focus ? (focus - piece) * limits.ahead / limits.behind : piece - focus }
                return distance(a) < distance(b)
            }
            guard let far else { return }
            state.pieces[far] = nil
        }
    }

    /// Whether to ask again after a request that failed.
    private func goesOn(after error: Error, attempt: Int, run: Range<Int>, id: Int) -> Bool {
        let (goesOn, gates) = withState { state -> (Bool, [DispatchSemaphore]) in
            guard state.failure == nil else { return (false, []) }
            if attempt < 3 { return (true, []) }
            // Without its head nothing plays: whoever asked has another way, better sooner than later.
            if state.index == nil { return (false, giveUp(error, &state)) }
            if let since = state.waiting.values.map(\.since).min() {
                return Self.now - since < limits.patience ? (true, []) : (false, giveUp(error, &state))
            }
            state.tasks[id] = nil
            state.loading.subtract(run)
            state.restsUntil = Self.now + 5
            return (false, [])
        }
        gates.forEach { $0.signal() }
        if !gates.isEmpty || failure != nil { tellOpening() }
        return goesOn
    }

    private func fail(_ error: Error) {
        withState { giveUp(error, &$0) }.forEach { $0.signal() }
        tellOpening()
    }

    private func giveUp(_ error: Error, _ state: inout State) -> [DispatchSemaphore] {
        guard state.failure == nil else { return [] }
        state.failure = error
        state.tasks.values.forEach { $0.task.cancel() }
        state.tasks = [:]
        state.loading = []
        state.pieces = [:]
        return state.waiting.values.map(\.gate)
    }

    private func tellOpening() {
        let (opening, failure) = withState { state -> ([CheckedContinuation<WebMIndex, Error>], Error?) in
            guard let failure = state.failure else { return ([], nil) }
            defer { state.opening = [] }
            return (state.opening, failure)
        }
        if let failure { opening.forEach { $0.resume(throwing: failure) } }
    }
}

/// Opus packets to samples: Apple's decoder in the app (`OpusPacketDecoder`).
protocol OpusDecoding: AnyObject {
    /// The samples of `packets`, 16 bit, interleaved, 48 kHz; with `final`, all that was still held too.
    func decode(_ packets: [Data], final: Bool) throws -> Data
}

/// A long Opus stream as the engine reads it: decoded from a little before the place asked for, on the exact
/// sample it has when the file is decoded from its start.
final class EngineLongFile: EngineSource {
    /// A decoder that leaves out its first `skip` frames.
    typealias MakeDecoder = @Sendable (_ channels: Int, _ skip: Int, _ framesPerPacket: UInt32) throws -> OpusDecoding

    let sampleRate = 48_000.0
    private let stream: LongOpusStream
    private let makeDecoder: MakeDecoder
    private let reader: Int
    /// The frame of the song read next.
    private var position = 0

    private var parser: WebMStreamParser?
    private var decoder: OpusDecoding?
    private var channels = 2
    /// The file's byte read next, and the sample (the encoder's delay included) wanted first.
    private var offset = 0
    private var target = 0
    private var samples = Data()
    /// Bytes of `samples` given already.
    private var given = 0
    private var ended = false

    /// An Opus decoder is right 80 ms after it starts in the middle of a file; this is well over.
    private static let runUp = 9_600
    /// Compressed bytes decoded at a time: about two seconds.
    private static let portion = 32 << 10

    init(_ stream: LongOpusStream, decoder: @escaping MakeDecoder) {
        self.stream = stream
        makeDecoder = decoder
        reader = stream.addReader()
    }

    deinit { stream.removeReader(reader) }

    func stopWaiting() { stream.removeReader(reader) }

    func seek(to frame: Int) throws {
        position = max(0, frame)
        parser = nil
        decoder = nil
        samples = Data()
        given = 0
        ended = false
    }

    func read(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        while given >= samples.count {
            guard !ended else { return 0 }
            samples = try decodeMore()
            given = 0
        }
        let frame = 2 * channels
        let got = min(count, (samples.count - given) / frame)
        guard got > 0 else {
            given = samples.count
            return 0
        }
        samples.withUnsafeBytes { bytes in
            for i in 0..<got {
                let at = given + i * frame
                left[i] = Float(Int16(littleEndian: bytes.loadUnaligned(fromByteOffset: at, as: Int16.self))) / 32_768
                right[i] = channels == 1 ? left[i]
                    : Float(Int16(littleEndian: bytes.loadUnaligned(fromByteOffset: at + 2, as: Int16.self))) / 32_768
            }
        }
        given += got * frame
        position += got
        return got
    }

    /// The samples of the next packets: none yet, some, or the last ones (`ended`).
    private func decodeMore() throws -> Data {
        if parser == nil {
            let index = try stream.index(for: reader)
            channels = max(1, min(2, index.head.channels))
            target = position + index.head.preSkip
            offset = index.cue(at: Double(max(0, target - Self.runUp)) / sampleRate).offset
            parser = WebMStreamParser(from: index.head)
        }
        let bytes = try stream.bytes(from: offset, count: Self.portion, for: reader)
        guard !bytes.isEmpty else {
            ended = true
            return try decoder?.decode([], final: true) ?? Data()
        }
        offset += bytes.count
        var packets = try parser!.append(bytes)[...]
        if decoder == nil {
            // From the first packet of the run-up on.
            var start = 0, time = -1.0
            while let packet = packets.first {
                let length = Int(WebMStreamParser.framesPerPacket(packet.data))
                // Several of them in a block have the block's time.
                start = packet.time == time ? start + length : Self.sample(at: packet.time, length: length)
                time = packet.time
                if start + length > target - Self.runUp { break }
                packets.removeFirst()
            }
            guard let first = packets.first else { return Data() }
            decoder = try makeDecoder(channels, max(0, target - start), WebMStreamParser.framesPerPacket(first.data))
        }
        return try decoder!.decode(packets.map(\.data), final: false)
    }

    /// The sample a packet starts at: its time is to the millisecond, but packets of the same length follow
    /// each other without a gap.
    private static func sample(at time: Double, length: Int) -> Int {
        let exact = time * 48_000
        guard length > 0 else { return Int(exact.rounded()) }
        let whole = (exact / Double(length)).rounded() * Double(length)
        return Int((abs(whole - exact) <= 96 ? whole : exact).rounded())
    }
}
