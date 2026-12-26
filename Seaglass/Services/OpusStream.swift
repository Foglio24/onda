import AVFoundation
import Foundation

/// Plays a WebM/Opus stream from its first seconds while the rest downloads. The file comes in
/// ranges (the first one read as it arrives), `WebMStreamParser` takes the Opus packets out of it,
/// Apple's Opus decoder turns them into 16-bit PCM, and the PCM goes into an audio file that grows,
/// which AVPlayer reads through a resource loader (`makeItem()`), waiting where it isn't decoded
/// yet. So the song is an ordinary AVPlayer item (seeks, audio mix, AutoMix, the system's
/// controls), and nothing is converted ahead: the first seconds play once a few kilobytes are in.
///
/// When the whole song is in, the file is complete and moves to `destination`, the song's cached
/// file (`completedFile()`). A prepared stream (`start(prepareOnly: true)`) reads only its first
/// range, then waits for `resume()`.
///
/// After the first range the file is asked for in 1 MB ranges, four at a time (YouTube serves ranges at full
/// speed, a whole-file request only at about playback speed, see `ChunkedDownload`). On a slow line it is one
/// at a time, played as it comes, until enough of the song is in (see `StreamLead`).
///
/// An address YouTube stops serving, even halfway through the song, is asked for again once (see
/// `StreamAddress`) and the song goes on from the same byte. When the rest can't be had, `completedFile()`
/// throws and the item ends where what is decoded does: `failure` tells that end from the song's own.
final class OpusStream: NSObject, @unchecked Sendable {
    static let scheme = "seaglass-opus"
    static let sampleRate = 48_000
    /// Silence served after the song: before it plays, AVFoundation reads the last block of the
    /// file (64 KB-aligned on a Mac), which would otherwise wait for the whole song to be decoded.
    /// The item stops at the song's own end (`forwardPlaybackEndTime`), so it is never heard, and
    /// the cached file doesn't have it.
    static let tailPadding = 256 << 10
    enum Source: Sendable {
        /// A web address, read in ranges.
        case remote(URL)
        /// A file's bytes in memory, handed over `chunk` at a time, `pace` seconds apart (for the checks).
        case local(Data, chunk: Int, pace: Double = 0)
    }

    /// How the PCM is wrapped for AVPlayer.
    enum Container: Sendable {
        /// WAV: AVFoundation reads the end of the file before it plays (for chunks after the audio).
        case wav
        /// Core Audio Format with the audio chunk's size unknown (it runs to the end of the file),
        /// as for a recording in progress: nothing after the audio to look for.
        case caf

        var headerSize: Int { self == .wav ? 44 : 68 }
        var fileType: AVFileType { self == .wav ? .wav : .caf }
        var pathExtension: String { self == .wav ? "wav" : "caf" }
    }

    enum StreamError: LocalizedError {
        case badResponse
        /// YouTube no longer serves the address (its HTTP status), nor the one asked for in its place.
        case refused(Int)
        case decoderUnavailable

        var errorDescription: String? {
            switch self {
            case .badResponse: return String(localized: "Risposta non valida dal server audio.")
            case .refused(let status): return String(localized: "Risposta non valida dal server audio.") + " (\(status))"
            case .decoderUnavailable: return String(localized: "Decoder Opus non disponibile.")
            }
        }
    }

    /// When each step happened (system uptime), for Settings → Diagnostica.
    struct Timing: Sendable {
        var started: TimeInterval?
        var firstByte: TimeInterval?
        /// The head (channels, pre-skip, length) is in.
        var head: TimeInterval?
        /// The first PCM is decoded.
        var firstAudio: TimeInterval?
        var completed: TimeInterval?
    }

    private struct State {
        var timing = Timing()
        var channels = 2
        /// Frames the file says it holds (from the song's length), known with the first packets.
        var declaredFrames: Int?
        /// PCM bytes in the file after its header.
        var decodedBytes = 0
        var finished = false
        var failure: Error?
        var completed: URL?
        var completionWaiters: [CheckedContinuation<URL, Error>] = []
        var audioWaiters: [(bytes: Int, continuation: CheckedContinuation<Void, Error>)] = []
        /// Threads of Seaglass's own engine waiting for more of the song (see `decoded(through:)`).
        var blocked: [DispatchSemaphore] = []
        var prepareOnly = false
        /// When the song may have started to be heard (system uptime): not while it is only prepared.
        var heardSince: TimeInterval?
        var resumeWaiter: CheckedContinuation<Void, Error>?
        /// The first requests AVFoundation made to the resource loader, for the checks.
        var requestLog: [String] = []
    }

    /// The address AVPlayer reads the song from (served by the resource loader).
    let playbackURL: URL
    private let source: Source
    private let renewed: (@Sendable () async throws -> URL)?
    private let destination: URL?
    private let fallbackDuration: Double?
    private let firstRange: Int
    private let file: URL
    let container: Container
    private let lock = NSLock()
    private var state = State()
    /// Parsing, decoding and writing, in order: the first range urgently (the song is waiting for
    /// it), the rest in the background, which is enough to keep well ahead of playback.
    private let work = DispatchQueue(label: "seaglass.opus-stream", qos: .utility)
    private var parser = WebMStreamParser()
    private var decoder: OpusPacketDecoder?
    private var writer: FileHandle?
    private var network: Task<Void, Never>?
    /// The resource loader's requests and file reader, on `loaderQueue` only.
    private let loaderQueue = DispatchQueue(label: "seaglass.opus-stream.loader", qos: .userInitiated)
    private var requests: [AVAssetResourceLoadingRequest] = []
    private var reader: FileHandle?
    /// The item playing the stream (on the main thread), stopped at the song's own end.
    private weak var playerItem: AVPlayerItem?

    /// `duration` (seconds) stands in for the file's own length when it doesn't give one;
    /// `firstRange` is the first range's size in bytes; `renewed` gives another address of the same
    /// file when `source`'s is refused.
    init(source: Source, destination: URL?, duration: Double?, firstRange: Int = 512 << 10, container: Container = .caf,
         renewed: (@Sendable () async throws -> URL)? = nil) {
        self.source = source
        self.renewed = renewed
        self.destination = destination
        fallbackDuration = duration
        self.firstRange = firstRange
        self.container = container
        let id = UUID().uuidString
        playbackURL = URL(string: "\(Self.scheme)://stream/\(id).\(container.pathExtension)")!
        let folder = destination?.deletingLastPathComponent() ?? FileManager.default.temporaryDirectory
        file = folder.appending(path: ".\(id).streaming.\(container.pathExtension)")
        super.init()
    }

    deinit {
        network?.cancel()
        try? writer?.close()
        try? reader?.close()
        if completedURL == nil { try? FileManager.default.removeItem(at: file) }
    }

    // MARK: Control

    /// Starts reading the file; `prepareOnly` stops after the first range until `resume()`.
    func start(prepareOnly: Bool = false) {
        withState { state in
            state.prepareOnly = prepareOnly
            state.timing.started = ProcessInfo.processInfo.systemUptime
            if !prepareOnly { state.heardSince = state.timing.started }
        }
        network = Task(priority: .userInitiated) { [weak self] in
            await self?.read()
        }
    }

    /// A prepared stream carries on downloading the rest.
    func resume() {
        let waiter = withState { state -> CheckedContinuation<Void, Error>? in
            state.prepareOnly = false
            if state.heardSince == nil { state.heardSince = ProcessInfo.processInfo.systemUptime }
            defer { state.resumeWaiter = nil }
            return state.resumeWaiter
        }
        waiter?.resume()
    }

    func cancel() {
        network?.cancel()
        work.async { self.fail(CancellationError()) }
    }

    var timing: Timing { withState { $0.timing } }
    var loaderRequests: [String] { withState { $0.requestLog } }
    var failure: Error? { withState { $0.failure } }
    var completedURL: URL? { withState { $0.completed } }
    /// Seconds of audio decoded so far.
    var decodedSeconds: Double {
        withState { Double($0.decodedBytes) / Double(2 * $0.channels * Self.sampleRate) }
    }

    /// Waits until `seconds` of audio are decoded (or the whole song, if shorter).
    func waitForAudio(seconds: Double) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            let done = withState { state -> Result<Void, Error>? in
                if let failure = state.failure { return .failure(failure) }
                let bytes = Int(seconds * Double(2 * state.channels * Self.sampleRate))
                if state.finished || (state.declaredFrames != nil && state.decodedBytes >= bytes) { return .success(()) }
                state.audioWaiters.append((bytes, continuation))
                return nil
            }
            if let done { continuation.resume(with: done) }
        }
    }

    /// The finished file, once the whole song is in.
    func completedFile() async throws -> URL {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<URL, Error>) in
            let done = withState { state -> Result<URL, Error>? in
                if let completed = state.completed { return .success(completed) }
                if let failure = state.failure { return .failure(failure) }
                state.completionWaiters.append(continuation)
                return nil
            }
            if let done { continuation.resume(with: done) }
        }
    }

    /// An AVPlayer item reading the song through the resource loader. The stream must be kept
    /// alive as long as the item plays (the loader holds it weakly).
    func makeItem() -> AVPlayerItem {
        let asset = AVURLAsset(url: playbackURL)
        asset.resourceLoader.setDelegate(self, queue: loaderQueue)
        let item = AVPlayerItem(asset: asset)
        playerItem = item
        if let end = playbackEnd { item.forwardPlaybackEndTime = end }
        return item
    }

    /// Where the item stops: at the song's own end, not after the silence that follows, or where a stream that
    /// failed leaves off. Nil while the song's length isn't known.
    private var playbackEnd: CMTime? {
        let (declared, decoded, failure) = withState { ($0.declaredFrames, $0.decodedBytes / (2 * $0.channels), $0.failure) }
        guard let declared else { return nil }
        return Self.time(failure.map(plays(after:)) == true ? min(declared, decoded) : declared)
    }

    private func updatePlaybackEnd() {
        DispatchQueue.main.async { [weak self] in
            guard let self, let end = self.playbackEnd else { return }
            self.playerItem?.forwardPlaybackEndTime = end
        }
    }

    private static func time(_ frames: Int) -> CMTime {
        CMTime(value: CMTimeValue(frames), timescale: CMTimeScale(sampleRate))
    }

    private func withState<T>(_ body: (inout State) throws -> T) rethrows -> T {
        lock.lock()
        defer { lock.unlock() }
        return try body(&state)
    }

    // MARK: Read by Seaglass's own engine

    /// What of the song is decoded.
    struct Decoded: Sendable {
        let channels: Int
        let frames: Int
        /// The whole song: there is nothing after `frames`.
        let isWhole: Bool
    }

    /// Waits, on the engine's own queue, until the song is decoded beyond `frame`, or whole. Throws when it
    /// failed before getting there.
    func decoded(through frame: Int) throws -> Decoded {
        let gate = DispatchSemaphore(value: 0)
        while true {
            let decoded = try withState { state -> Decoded? in
                let frames = state.decodedBytes / (2 * state.channels)
                if state.finished || (state.declaredFrames != nil && frames > frame) {
                    return Decoded(channels: state.channels, frames: frames, isWhole: state.finished)
                }
                if let failure = state.failure { throw failure }
                state.blocked.append(gate)
                return nil
            }
            if let decoded { return decoded }
            gate.wait()
        }
    }

    /// Opens the decoded samples (16 bit, 48 kHz, from `container.headerSize` on). An open file follows the
    /// song when it moves to where it is kept.
    func openDecoded() throws -> FileHandle {
        do {
            return try FileHandle(forReadingFrom: completedURL ?? file)
        } catch {
            // It moved between the two.
            guard let completedURL else { throw error }
            return try FileHandle(forReadingFrom: completedURL)
        }
    }

    private func wakeBlocked() {
        let blocked = withState { state -> [DispatchSemaphore] in
            defer { state.blocked = [] }
            return state.blocked
        }
        blocked.forEach { $0.signal() }
    }

    // MARK: Reading

    private func read() async {
        do {
            switch source {
            case .remote(let url):
                let address = StreamAddress(url, renewed: renewed)
                let (total, speed) = try await streamFirstRange(of: address)
                try await waitIfPrepared()
                if total > firstRange {
                    let start = try await streamLead(of: address, from: firstRange, total: total, speed: speed)
                    try await fetchRest(of: address, from: start, total: total)
                }
            case .local(let data, let chunk, let pace):
                var offset = 0
                while offset < data.count {
                    try Task.checkCancellation()
                    if pace > 0, offset > 0 { try await Task.sleep(for: .seconds(pace)) }
                    let end = min(data.count, offset + max(1, chunk))
                    let piece = data.subdata(in: offset..<end)
                    work.async { self.feed(piece) }
                    offset = end
                    if offset >= firstRange { try await waitIfPrepared() }
                }
            }
            work.async { self.finish() }
        } catch {
            work.async { self.fail(error) }
        }
    }

    private func waitIfPrepared() async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            let waits = withState { state -> Bool in
                guard state.prepareOnly, state.failure == nil else { return false }
                state.resumeWaiter = continuation
                return true
            }
            if !waits { continuation.resume() }
        }
        try Task.checkCancellation()
    }

    /// Reads the first range as it arrives; returns the file's length, and the bytes a second it came at.
    private func streamFirstRange(of address: StreamAddress) async throws -> (total: Int, speed: Double) {
        while true {
            let url = await address.url, began = ProcessInfo.processInfo.systemUptime
            var request = URLRequest(url: url)
            request.setValue("bytes=0-\(firstRange - 1)", forHTTPHeaderField: "Range")
            let receiver = RangeReceiver { [weak self] data in
                guard let self else { return }
                self.work.async(qos: .userInitiated, flags: .enforceQoS) { self.feed(data) }
            }
            let response: HTTPURLResponse
            do {
                response = try await receiver.run(request, in: Self.session)
            } catch StreamError.refused(let status) {
                // Nothing of it came: from the start, by another address.
                try await address.renew(url, refused: status)
                continue
            }
            if response.statusCode == 200 {
                // The whole file came in this one answer.
                return (0, 0)
            }
            guard response.statusCode == 206, let total = Self.length(in: response) else { throw StreamError.badResponse }
            return (total, Self.speed(of: receiver.count, since: began))
        }
    }

    private static func speed(of bytes: Int, since began: TimeInterval) -> Double {
        Double(bytes) / max(ProcessInfo.processInfo.systemUptime - began, 0.001)
    }

    /// The file's whole length, from "Content-Range: bytes 0-524287/3433755".
    fileprivate static func length(in response: HTTPURLResponse?) -> Int? {
        response?.value(forHTTPHeaderField: "Content-Range")?.split(separator: "/").last.flatMap { Int($0) }
    }

    /// The ranges after the first one at a time, played as they come, for as long as four at a time could leave the
    /// song in silence (see `StreamLead`): none, on most lines. Returns where the rest starts.
    private func streamLead(of address: StreamAddress, from start: Int, total: Int, speed: Double) async throws -> Int {
        // The song's length is usually known; if not, Opus at 160 kbit/s is taken for granted.
        let duration = fallbackDuration.flatMap { $0 > 0 ? $0 : nil }
        let lead = StreamLead(total: total, bytesPerSecond: duration.map { Double(total) / $0 } ?? 20_000)
        var received = start, speed = speed
        while received < total {
            let now = ProcessInfo.processInfo.systemUptime
            let heard = now - (withState { $0.heardSince } ?? now)
            if lead.allowsParallel(received: received, speed: speed, heard: heard) { break }
            let end = min(received + StreamLead.rangeSize, total)
            try await streamRange(of: address, from: received, to: end, total: total)
            speed = Self.speed(of: end - received, since: now)
            received = end
        }
        return received
    }

    /// One range, handed to the parser as it comes. Broken off, it is taken up from the byte it stopped at; given up
    /// after three tries in a row that bring nothing, or refused by another address too.
    private func streamRange(of address: StreamAddress, from start: Int, to end: Int, total: Int) async throws {
        var next = start, attempt = 0
        while next < end {
            try Task.checkCancellation()
            let url = await address.url, from = next
            var request = URLRequest(url: url)
            request.setValue("bytes=\(from)-\(end - 1)", forHTTPHeaderField: "Range")
            request.timeoutInterval = 15
            // Another length would be another file: its bytes don't go on from these.
            let receiver = RangeReceiver(limit: end - from, accepts: { answer in
                answer.statusCode == 206 && Self.length(in: answer) == total
                    && answer.value(forHTTPHeaderField: "Content-Range")?.hasPrefix("bytes \(from)-") == true
            }, onData: { [weak self] data in
                guard let self else { return }
                self.work.async(qos: .userInitiated, flags: .enforceQoS) { self.feed(data) }
            })
            var failure: Error = StreamError.badResponse
            do {
                _ = try await receiver.run(request, in: Self.session)
            } catch is CancellationError {
                throw CancellationError()
            } catch StreamError.refused(let status) {
                try await address.renew(url, refused: status)
                continue
            } catch {
                failure = error
            }
            next += receiver.count
            if next > from {
                attempt = 0
            } else {
                attempt += 1
                if attempt >= 3 { throw failure }
                try await Task.sleep(for: .milliseconds(300 * attempt))
            }
        }
    }

    /// The rest in 1 MB ranges, four at a time, handed to the parser in order.
    private func fetchRest(of address: StreamAddress, from start: Int, total: Int) async throws {
        let offsets = Array(stride(from: start, to: total, by: StreamLead.rangeSize))
        try await withThrowingTaskGroup(of: (Int, Data).self) { group in
            var pending = offsets.makeIterator()
            for _ in 0..<StreamLead.parallelRequests {
                guard let offset = pending.next() else { break }
                group.addTask {
                    let data = try await Self.range(address, offset, min(offset + StreamLead.rangeSize, total), of: total)
                    return (offset, data)
                }
            }
            var ready: [Int: Data] = [:]
            var next = start
            while let result = try await group.next() {
                ready[result.0] = result.1
                while let data = ready.removeValue(forKey: next) {
                    work.async { self.feed(data) }
                    next += data.count
                }
                if let offset = pending.next() {
                    group.addTask {
                        let data = try await Self.range(address, offset, min(offset + StreamLead.rangeSize, total), of: total)
                        return (offset, data)
                    }
                }
            }
        }
    }

    /// One range, tried up to three times; one refused by another address too, no more.
    private static func range(_ address: StreamAddress, _ start: Int, _ end: Int, of total: Int) async throws -> Data {
        var attempt = 0
        while true {
            try Task.checkCancellation()
            do {
                let url = await address.url
                var request = URLRequest(url: url)
                request.setValue("bytes=\(start)-\(end - 1)", forHTTPHeaderField: "Range")
                // Someone may be listening to what is left: better asked again than waited for a minute.
                request.timeoutInterval = 15
                let (data, response) = try await session.data(for: request)
                let answer = response as? HTTPURLResponse
                if let status = answer?.statusCode, StreamAddress.isRefusal(status) {
                    try await address.renew(url, refused: status)
                    continue
                }
                // Another length would be another file: its bytes don't go on from these.
                guard answer?.statusCode == 206, data.count == end - start, length(in: answer) == total else {
                    throw StreamError.badResponse
                }
                return data
            } catch is CancellationError {
                throw CancellationError()
            } catch StreamError.refused(let status) {
                throw StreamError.refused(status)
            } catch {
                attempt += 1
                if attempt >= 3 { throw error }
                try await Task.sleep(for: .milliseconds(300 * attempt))
            }
        }
    }

    /// One session for every stream, so the connection to YouTube's audio servers is reused.
    fileprivate static let session: URLSession = {
        let configuration = URLSessionConfiguration.default
        configuration.httpMaximumConnectionsPerHost = 6
        return URLSession(configuration: configuration, delegate: SessionDispatcher.shared, delegateQueue: nil)
    }()

    // MARK: Decoding (on `work`)

    private func feed(_ data: Data) {
        guard withState({ $0.failure == nil && !$0.finished }) else { return }
        do {
            let now = ProcessInfo.processInfo.systemUptime
            withState { state in
                if state.timing.firstByte == nil { state.timing.firstByte = now }
            }
            let packets = try parser.append(data)
            if parser.headIsComplete {
                withState { state in
                    if state.timing.head == nil { state.timing.head = ProcessInfo.processInfo.systemUptime }
                }
            }
            guard !packets.isEmpty else { return }
            if decoder == nil { try open(first: packets[0].data) }
            guard let decoder else { return }
            write(try decoder.decode(packets.map(\.data), final: false))
        } catch {
            fail(error)
        }
    }

    /// The decoder and the file, with the length it declares.
    private func open(first packet: Data) throws {
        let head = parser.head
        let channels = max(1, min(head.channels, 2))
        decoder = try OpusPacketDecoder(channels: channels, preSkip: head.preSkip,
                                        framesPerPacket: WebMStreamParser.framesPerPacket(packet))
        let duration = head.duration ?? fallbackDuration ?? 0
        let frames = max(0, Int((duration * Double(Self.sampleRate)).rounded()) - head.preSkip)
        FileManager.default.createFile(atPath: file.path, contents: header(frames: frames, channels: channels, final: false))
        writer = try FileHandle(forWritingTo: file)
        try writer?.seekToEnd()
        withState { state in
            state.channels = channels
            state.declaredFrames = frames
        }
        // Known before it plays.
        updatePlaybackEnd()
        dataAvailable()
    }

    private func write(_ pcm: Data) {
        guard !pcm.isEmpty, let writer else { return }
        do {
            try writer.write(contentsOf: pcm)
        } catch {
            fail(error)
            return
        }
        let now = ProcessInfo.processInfo.systemUptime
        let ready = withState { state -> [CheckedContinuation<Void, Error>] in
            if state.timing.firstAudio == nil { state.timing.firstAudio = now }
            state.decodedBytes += pcm.count
            let bytes = state.decodedBytes
            let ready = state.audioWaiters.filter { $0.bytes <= bytes }.map(\.continuation)
            state.audioWaiters.removeAll { $0.bytes <= bytes }
            return ready
        }
        ready.forEach { $0.resume() }
        dataAvailable()
    }

    private func finish() {
        guard withState({ $0.failure == nil && !$0.finished }) else { return }
        do {
            guard let decoder else { throw WebMStreamParser.ParseError.notOpus }
            write(try decoder.decode([], final: true))
            guard withState({ $0.failure == nil }) else { return }
            // The header with the real length, then the file where it is kept.
            let (channels, bytes) = withState { ($0.channels, $0.decodedBytes) }
            try writer?.seek(toOffset: 0)
            try writer?.write(contentsOf: header(frames: bytes / (2 * channels), channels: channels, final: true))
            try writer?.close()
            writer = nil
            var completed = file
            if let destination {
                try? FileManager.default.removeItem(at: destination)
                try FileManager.default.moveItem(at: file, to: destination)
                completed = destination
            }
            let now = ProcessInfo.processInfo.systemUptime
            let waiters = withState { state -> ([CheckedContinuation<URL, Error>], [CheckedContinuation<Void, Error>]) in
                state.finished = true
                state.completed = completed
                state.timing.completed = now
                defer {
                    state.completionWaiters = []
                    state.audioWaiters = []
                }
                return (state.completionWaiters, state.audioWaiters.map(\.continuation))
            }
            waiters.0.forEach { $0.resume(returning: completed) }
            waiters.1.forEach { $0.resume() }
            dataAvailable()
        } catch {
            fail(error)
        }
    }

    private func fail(_ error: Error) {
        let waiters = withState { state -> ([CheckedContinuation<URL, Error>], [CheckedContinuation<Void, Error>],
                                           CheckedContinuation<Void, Error>?)? in
            guard state.failure == nil, state.completed == nil else { return nil }
            state.failure = error
            defer {
                state.completionWaiters = []
                state.audioWaiters = []
                state.resumeWaiter = nil
            }
            return (state.completionWaiters, state.audioWaiters.map(\.continuation), state.resumeWaiter)
        }
        guard let waiters else { return }
        network?.cancel()
        try? writer?.close()
        writer = nil
        loaderQueue.async {
            // What is decoded still plays: the file is opened, if it wasn't yet, before it goes.
            if self.plays(after: error), self.reader == nil { self.reader = try? FileHandle(forReadingFrom: self.file) }
            try? FileManager.default.removeItem(at: self.file)
        }
        updatePlaybackEnd()
        waiters.0.forEach { $0.resume(throwing: error) }
        waiters.1.forEach { $0.resume(throwing: error) }
        waiters.2?.resume(throwing: error)
        dataAvailable()
    }

    /// The file's header, 16-bit PCM at 48 kHz: a canonical 44-byte WAV, or a CAF whose audio
    /// chunk runs to the end of the file until it is `final`.
    private func header(frames: Int, channels: Int, final: Bool) -> Data {
        let blockAlign = 2 * channels
        // While streaming, the silence after the song is part of the audio.
        let dataSize = frames * blockAlign + (final ? 0 : Self.tailPadding)
        var data = Data()
        func little<T: FixedWidthInteger>(_ value: T) { withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) } }
        func big<T: FixedWidthInteger>(_ value: T) { withUnsafeBytes(of: value.bigEndian) { data.append(contentsOf: $0) } }
        switch container {
        case .wav:
            data.append(contentsOf: Array("RIFF".utf8))
            little(UInt32(clamping: 36 + dataSize))
            data.append(contentsOf: Array("WAVEfmt ".utf8))
            little(UInt32(16))
            little(UInt16(1))
            little(UInt16(channels))
            little(UInt32(Self.sampleRate))
            little(UInt32(Self.sampleRate * blockAlign))
            little(UInt16(blockAlign))
            little(UInt16(16))
            data.append(contentsOf: Array("data".utf8))
            little(UInt32(clamping: dataSize))
        case .caf:
            data.append(contentsOf: Array("caff".utf8))
            big(UInt16(1))
            big(UInt16(0))
            data.append(contentsOf: Array("desc".utf8))
            big(Int64(32))
            big(Double(Self.sampleRate).bitPattern)
            data.append(contentsOf: Array("lpcm".utf8))
            big(UInt32(2)) // little-endian integers
            big(UInt32(blockAlign))
            big(UInt32(1))
            big(UInt32(channels))
            big(UInt32(16))
            data.append(contentsOf: Array("data".utf8))
            // -1: the audio runs to the end of the file.
            big(final ? Int64(4 + dataSize) : Int64(-1))
            big(UInt32(0)) // edit count
        }
        return data
    }

    // MARK: Serving (on `loaderQueue`)

    /// Whether AVPlayer plays all that was decoded before the stream failed. It isn't told of the failure: it would
    /// stop at once, or play what it has and wait for ever, as it happens. Not for a song hardly begun, which it may
    /// never start.
    private func plays(after failure: Error) -> Bool {
        !(failure is CancellationError) && decodedSeconds >= 2
    }

    private func dataAvailable() {
        wakeBlocked()
        loaderQueue.async { self.serve() }
    }

    private func serve() {
        let snapshot = withState { ($0.declaredFrames, $0.channels, $0.decodedBytes, $0.finished, $0.failure) }
        let (declared, channels, decoded, finished, failure) = snapshot
        requests.removeAll { request in
            if request.isCancelled || request.isFinished { return true }
            if let failure, !plays(after: failure) {
                request.finishLoading(with: failure)
                return true
            }
            // The length is known with the first packets.
            guard let declared else { return false }
            let total = container.headerSize + declared * 2 * channels + Self.tailPadding
            if let information = request.contentInformationRequest {
                information.contentType = container.fileType.rawValue
                information.contentLength = Int64(total)
                information.isByteRangeAccessSupported = true
            }
            guard let dataRequest = request.dataRequest else {
                request.finishLoading()
                return true
            }
            let end = dataRequest.requestsAllDataToEndOfResource
                ? total : min(total, Int(dataRequest.requestedOffset) + dataRequest.requestedLength)
            var offset = Int(dataRequest.currentOffset)
            while offset < end, let piece = bytes(at: offset, upTo: min(end, offset + (512 << 10)),
                                                  declared: declared, channels: channels,
                                                  decoded: decoded, finished: finished, failed: failure != nil) {
                dataRequest.respond(with: piece)
                offset += piece.count
            }
            if offset >= end {
                request.finishLoading()
                return true
            }
            return false
        }
    }

    /// The file's bytes from `offset`: the header, then the PCM decoded so far (silence past the
    /// end of a song shorter than it said). Nil while they aren't decoded yet.
    private func bytes(at offset: Int, upTo end: Int, declared: Int, channels: Int, decoded: Int, finished: Bool,
                       failed: Bool) -> Data? {
        let headerSize = container.headerSize
        if offset < headerSize {
            return header(frames: declared, channels: channels, final: false).subdata(in: offset..<min(headerSize, end))
        }
        let position = offset - headerSize
        let audio = declared * 2 * channels
        // The silence after the song, at once.
        if position >= audio { return Data(count: end - offset) }
        let limit = min(end, headerSize + audio)
        if position < min(decoded, audio) {
            let count = min(limit - offset, min(decoded, audio) - position)
            do {
                // The file moves where it is kept once complete (an open reader follows it).
                if reader == nil { reader = try FileHandle(forReadingFrom: completedURL ?? file) }
                try reader?.seek(toOffset: UInt64(offset))
                guard let data = try reader?.read(upToCount: count), !data.isEmpty else { return nil }
                return data
            } catch {
                return nil
            }
        }
        // AVFoundation reads whole blocks: without some silence after what a failed stream left, its last tenth of a
        // second wouldn't play. The item stops before the silence (see `playbackEnd`).
        let padded = headerSize + decoded + Self.tailPadding
        if failed, offset < padded { return Data(count: min(limit, padded) - offset) }
        // A song shorter than it said: silence up to the length it said.
        guard finished else { return nil }
        return Data(count: limit - offset)
    }
}

extension OpusStream: AVAssetResourceLoaderDelegate {
    func resourceLoader(_ resourceLoader: AVAssetResourceLoader,
                        shouldWaitForLoadingOfRequestedResource loadingRequest: AVAssetResourceLoadingRequest) -> Bool {
        guard loadingRequest.request.url == playbackURL else { return false }
        if let data = loadingRequest.dataRequest {
            let entry = data.requestsAllDataToEndOfResource
                ? "\(data.requestedOffset)-" : "\(data.requestedOffset)+\(data.requestedLength)"
            withState { state in
                if state.requestLog.count < 30 { state.requestLog.append(entry) }
            }
        }
        requests.append(loadingRequest)
        serve()
        return true
    }

    func resourceLoader(_ resourceLoader: AVAssetResourceLoader, didCancel loadingRequest: AVAssetResourceLoadingRequest) {
        requests.removeAll { $0 === loadingRequest }
    }
}

extension LongOpusStream {
    /// From YouTube. An address lasts a few hours: `renewed` gives another one when it is refused.
    static func remote(_ url: URL, renewed: @escaping @Sendable () async throws -> URL) -> LongOpusStream {
        let address = StreamAddress(url, renewed: renewed)
        return LongOpusStream { range in
            while true {
                let url = await address.url
                var request = URLRequest(url: url)
                request.setValue("bytes=\(range.lowerBound)-\(range.upperBound - 1)", forHTTPHeaderField: "Range")
                // Someone may be listening to what is left: better asked again than waited for a minute.
                request.timeoutInterval = 15
                let (data, response) = try await OpusStream.session.data(for: request)
                let answer = response as? HTTPURLResponse
                if let status = answer?.statusCode, StreamAddress.isRefusal(status) {
                    try await address.renew(url, refused: status)
                    continue
                }
                guard answer?.statusCode == 206, let total = OpusStream.length(in: answer) else {
                    throw OpusStream.StreamError.badResponse
                }
                return (data, total)
            }
        }
    }
}

/// A song's address at YouTube's audio servers. It lasts a few hours, and now and then YouTube serves only
/// the first part of the song from one and refuses the rest. Once refused, `renewed` gives another, asked for
/// as the first one was. When that one is refused too, so is the song: YouTube isn't asked again and again.
actor StreamAddress {
    private(set) var url: URL
    private let renewed: (@Sendable () async throws -> URL)?
    private var renewal: Task<Void, Error>?
    private var renewedAt: ContinuousClock.Instant?
    /// An address refused sooner than this after being renewed didn't expire.
    private static let shortestLife = Duration.seconds(600)

    init(_ url: URL, renewed: (@Sendable () async throws -> URL)?) {
        self.url = url
        self.renewed = renewed
    }

    static func isRefusal(_ status: Int) -> Bool { [403, 404, 410].contains(status) }

    /// Another address in the place of `old`, once for all the requests it was refused to. Throws when there is none.
    func renew(_ old: URL, refused status: Int) async throws {
        guard url == old else { return }
        if let renewal { return try await renewal.value }
        guard let renewed, renewedAt.map({ $0.duration(to: .now) > Self.shortestLife }) ?? true else {
            throw OpusStream.StreamError.refused(status)
        }
        let renewal = Task { self.adopt(try await renewed()) }
        self.renewal = renewal
        defer { self.renewal = nil }
        try await renewal.value
    }

    private func adopt(_ new: URL) {
        url = new
        renewedAt = .now
    }
}

/// Hands each streaming task's callbacks to its `RangeReceiver`.
private final class SessionDispatcher: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    static let shared = SessionDispatcher()
    private let lock = NSLock()
    private var receivers: [Int: RangeReceiver] = [:]

    func register(_ receiver: RangeReceiver, for task: URLSessionTask) {
        lock.lock()
        receivers[task.taskIdentifier] = receiver
        lock.unlock()
    }

    private func receiver(for task: URLSessionTask, removing: Bool = false) -> RangeReceiver? {
        lock.lock()
        defer { lock.unlock() }
        return removing ? receivers.removeValue(forKey: task.taskIdentifier) : receivers[task.taskIdentifier]
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        guard let receiver = receiver(for: dataTask) else { return completionHandler(.allow) }
        receiver.received(response, completionHandler: completionHandler)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        receiver(for: dataTask)?.received(data)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        receiver(for: task, removing: true)?.completed(error)
    }
}

/// Reads one range, handing its bytes over as they arrive.
private final class RangeReceiver: @unchecked Sendable {
    private let limit: Int
    private let accepts: (HTTPURLResponse) -> Bool
    private let onData: (Data) -> Void
    /// The bytes handed over: to be read once `run` is over.
    private(set) var count = 0
    private var response: HTTPURLResponse?
    private var continuation: CheckedContinuation<HTTPURLResponse, Error>?
    private var cancelled = false
    /// The status of an answer that isn't the audio.
    private var rejected: Int?

    /// Hands over at most `limit` bytes, of an answer that `accepts` says is the one asked for.
    init(limit: Int = .max, accepts: @escaping (HTTPURLResponse) -> Bool = { [200, 206].contains($0.statusCode) },
         onData: @escaping (Data) -> Void) {
        self.limit = limit
        self.accepts = accepts
        self.onData = onData
    }

    func run(_ request: URLRequest, in session: URLSession) async throws -> HTTPURLResponse {
        let task = session.dataTask(with: request)
        SessionDispatcher.shared.register(self, for: task)
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                self.continuation = continuation
                task.resume()
            }
        } onCancel: {
            self.cancelled = true
            task.cancel()
        }
    }

    // On the session's delegate queue, one at a time.
    func received(_ response: URLResponse, completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        guard let http = response as? HTTPURLResponse, accepts(http) else {
            rejected = (response as? HTTPURLResponse)?.statusCode ?? 0
            completionHandler(.cancel)
            return
        }
        self.response = http
        completionHandler(.allow)
    }

    func received(_ data: Data) {
        let data = data.prefix(limit - count)
        guard !data.isEmpty else { return }
        count += data.count
        onData(data)
    }

    func completed(_ error: Error?) {
        guard let continuation else { return }
        self.continuation = nil
        if cancelled {
            continuation.resume(throwing: CancellationError())
        } else if let rejected {
            continuation.resume(throwing: StreamAddress.isRefusal(rejected) ? OpusStream.StreamError.refused(rejected) : .badResponse)
        } else if let error {
            continuation.resume(throwing: error)
        } else if let response {
            continuation.resume(returning: response)
        } else {
            continuation.resume(throwing: OpusStream.StreamError.badResponse)
        }
    }
}

/// Decodes Opus packets as they come with Apple's decoder, into interleaved 16-bit PCM at
/// 48 kHz, leaving out the encoder's delay ("pre-skip") at the start.
final class OpusPacketDecoder {
    private let converter: AVAudioConverter
    private let opusFormat: AVAudioFormat
    private let pcmFormat: AVAudioFormat
    private let channels: Int
    private var pending: [Data] = []
    private var framesToSkip: Int
    private var ended = false

    init(channels: Int, preSkip: Int, framesPerPacket: UInt32) throws {
        var description = AudioStreamBasicDescription(
            mSampleRate: 48_000, mFormatID: kAudioFormatOpus, mFormatFlags: 0, mBytesPerPacket: 0,
            mFramesPerPacket: framesPerPacket, mBytesPerFrame: 0, mChannelsPerFrame: UInt32(channels),
            mBitsPerChannel: 0, mReserved: 0)
        guard let opusFormat = AVAudioFormat(streamDescription: &description),
              let pcmFormat = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 48_000,
                                            channels: AVAudioChannelCount(channels), interleaved: true),
              let converter = AVAudioConverter(from: opusFormat, to: pcmFormat) else {
            throw OpusStream.StreamError.decoderUnavailable
        }
        self.opusFormat = opusFormat
        self.pcmFormat = pcmFormat
        self.converter = converter
        self.channels = channels
        framesToSkip = preSkip
    }

    /// The PCM of `packets` (and of what the decoder still held, when `final`).
    func decode(_ packets: [Data], final: Bool) throws -> Data {
        guard !ended else { return Data() }
        pending.append(contentsOf: packets)
        var pcm = Data()
        while true {
            guard let output = AVAudioPCMBuffer(pcmFormat: pcmFormat, frameCapacity: 9_600) else {
                throw OpusStream.StreamError.decoderUnavailable
            }
            var conversionError: NSError?
            let status = converter.convert(to: output, error: &conversionError) { _, inputStatus in
                guard !self.pending.isEmpty else {
                    inputStatus.pointee = final ? .endOfStream : .noDataNow
                    return nil
                }
                let batch = self.pending.prefix(64)
                self.pending.removeFirst(batch.count)
                let largest = batch.map(\.count).max() ?? 0
                let buffer = AVAudioCompressedBuffer(format: self.opusFormat, packetCapacity: AVAudioPacketCount(batch.count),
                                                     maximumPacketSize: largest)
                var offset = 0
                for (position, packet) in batch.enumerated() {
                    packet.withUnsafeBytes { raw in
                        if let base = raw.baseAddress {
                            buffer.data.advanced(by: offset).copyMemory(from: base, byteCount: packet.count)
                        }
                    }
                    buffer.packetDescriptions?[position] = AudioStreamPacketDescription(
                        mStartOffset: Int64(offset), mVariableFramesInPacket: 0, mDataByteSize: UInt32(packet.count))
                    offset += packet.count
                }
                buffer.packetCount = AVAudioPacketCount(batch.count)
                buffer.byteLength = UInt32(offset)
                inputStatus.pointee = .haveData
                return buffer
            }
            if status == .error { throw conversionError ?? OpusStream.StreamError.decoderUnavailable }
            append(output, to: &pcm)
            switch status {
            case .haveData:
                continue
            case .endOfStream:
                ended = true
                return pcm
            default:
                // Ran dry: everything given so far is decoded.
                return pcm
            }
        }
    }

    private func append(_ buffer: AVAudioPCMBuffer, to pcm: inout Data) {
        var frames = Int(buffer.frameLength)
        guard frames > 0, let samples = buffer.int16ChannelData?[0] else { return }
        var first = 0
        if framesToSkip > 0 {
            first = min(framesToSkip, frames)
            framesToSkip -= first
            frames -= first
        }
        guard frames > 0 else { return }
        pcm.append(UnsafeBufferPointer(start: samples + first * channels, count: frames * channels))
    }
}
