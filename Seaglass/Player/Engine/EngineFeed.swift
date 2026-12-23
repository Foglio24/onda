import Foundation
import Synchronization

/// A stretch of one file as the engine plays it.
struct EngineSegment: Sendable {
    let file: URL
    /// Opens what plays: the file, or the karaoke's two (the voice, then the backing).
    let open: @Sendable () throws -> [EngineSource]
    /// Where it starts, in the file's seconds.
    var from = 0.0
    var gain: Float = 1
    /// The file's time less the song's: a mix's file starts before the song does, and the karaoke's two parts
    /// may have been made from another file of the song.
    var offset = 0.0
    /// How many `open` gives.
    var parts = 1
    /// The file of the first of two parts (`file` is the other's).
    var voice: URL?

    var files: [URL] { [file, voice].compactMap { $0 } }
}

/// How a segment follows the one before it.
struct EngineJoin: Sendable, Equatable {
    /// The time, in the file of the segment before, where this one takes over; nil: at its last sample.
    var at: Double?
    /// Seconds the two cross over.
    var fade = 0.0
    /// Two different pieces of music cross at equal power, held under full scale; the same music (a song
    /// and the mix made from it) crosses linearly, which leaves it as it is.
    var equalPower = false
    /// Both hold the same music there: lined up on it to the sample (see `EngineAligner`).
    var aligned = false
}

struct EngineStep: Sendable {
    var join: EngineJoin
    var segment: EngineSegment
    /// It starts another song (the same one again, too), and isn't the same one going on in another file.
    var startsSong = false
}

/// A stretch of the playing song that goes round and round, in its file's seconds. What follows the song
/// waits until it is let go.
struct EngineLoop: Sendable, Equatable {
    var start: Double
    var end: Double
    /// The last moments before `end` cross into those before `start`: the beat at `start` is heard whole, and
    /// every round is as long as the stretch, to the sample.
    static let fade = 0.012
    /// Frames of that before the end: none for a song's very first moments, which have nothing before them and
    /// cross with what comes after the end.
    func lead(rate: Double) -> Int { start >= Self.fade + 0.001 ? Int((Self.fade * rate).rounded()) : 0 }

    var length: Double { end - start }

    /// Where a song at `time` is in the stretch: as it is before its end; past it, as many beats into it as
    /// it has gone beyond.
    func place(of time: Double) -> Double {
        guard time >= end, length > 0 else { return time }
        return start + (time - start).truncatingRemainder(dividingBy: length)
    }
}

/// A continuous stretch of sound: segments joined to the sample on a queue of its own, a few seconds
/// ahead of what is heard, into a ring the audio thread reads without waiting. One writer (the queue),
/// one reader (the audio thread).
final class EngineFeed: @unchecked Sendable {
    /// Seconds kept ready. What changes later than this before it is heard needs another feed.
    static let depth = 5.0
    /// Seconds already read that stay in the ring: what a device that went away took with it is heard again,
    /// and so is what was made ahead for one that is stopped (see `EngineQueue`). With `depth` it fits in the
    /// ring a song at 44.1 kHz has.
    static let history = 0.9
    private static let chunk = 4_096

    let id: Int
    let rate: Double
    /// 1, or 3 with the karaoke: the voice and the backing, each at its volume as it is heard, and whole songs,
    /// which come before or after a song in two parts and are heard as they are.
    let lanes: Int
    static let whole = 1, parted = 3
    let capacity: Int
    private let mask: Int
    private let kept: Int
    private let samples: UnsafeMutablePointer<Float>

    /// Frames written and read since the start, and where the sound ends (`Int.max` until known).
    private let written = Atomic<Int>(0)
    private let taken = Atomic<Int>(0)
    private let end = Atomic<Int>(Int.max)
    /// Silent frames played after the end: what was last heard is still on its way out of the device.
    private let after = Atomic<Int>(0)
    /// The audio thread is done with it.
    private let released = Atomic<Bool>(false)
    /// The audio thread was given it, and may read it until it says it is done (the main thread's own).
    var handed = false
    /// It begins with a song's first sample: heard as it is, with no ramp in (the main thread's own, before
    /// it is handed over).
    var startsClean = false
    private var furthest = 0

    /// Where each segment starts in the feed, in the order they are heard.
    struct Mark: Sendable {
        let frame: Int
        /// Which of the feed's songs it is: 0 is the one it started with.
        let song: Int
        /// The song's own time there.
        let time: Double
    }
    private let marks = Mutex<[Mark]>([])

    /// What the feed reads, to be told when nobody wants it any more: it may be waiting for the network.
    private struct Opened {
        struct Source { weak var source: EngineSource? }
        var sources: [Source] = []
        var isCancelled = false
    }
    private let opened = Mutex(Opened())

    // The queue's own.
    private let queue: DispatchQueue
    private final class Voice {
        let segment: EngineSegment
        let song: Int
        let readers: [EngineReader]
        /// The feed's lane of the first reader; the others follow.
        let firstLane: Int
        /// The file's time of its first frame, and the frames read since.
        var start: Double
        var frames = 0

        init(_ segment: EngineSegment, song: Int, in feed: EngineFeed) throws {
            self.segment = segment
            self.song = song
            let lanes = feed.lanes
            readers = try feed.open(segment)
            guard readers.count == 1 || (readers.count == 2 && lanes == EngineFeed.parted) else { throw EngineFeedError.lanes }
            firstLane = readers.count == 1 ? lanes - 1 : 0
            start = segment.from
        }

        func seek(to seconds: Double) throws {
            start = max(0, seconds)
            frames = 0
            for reader in readers { try reader.seek(to: start) }
        }
    }
    private var voice: Voice?
    private var steps: [EngineStep] = []
    private var loop: EngineLoop?
    /// A crossing, made whole and then written as there is room: the lanes that sound in it.
    private struct Crossing {
        var lanes: [(lane: Int, left: [Float], right: [Float])]
        let count: Int
        var written = 0
    }
    private var crossed: Crossing?
    private var ended = false
    private var cancelled = false
    private var flowing = false
    private var waiting = false
    private var ready: (@Sendable () -> Void)?
    private var failed: (@Sendable (String) -> Void)?
    private var nextFailed: (@Sendable (String) -> Void)?
    private var bufferLeft: [[Float]]
    private var bufferRight: [[Float]]

    init(id: Int, rate: Double, lanes: Int) {
        self.id = id
        self.rate = rate
        self.lanes = lanes
        var size = 1 << 12
        while Double(size) < (Self.depth + Self.history) * rate { size <<= 1 }
        capacity = size
        kept = Int(Self.history * rate)
        mask = size - 1
        samples = .allocate(capacity: size * lanes * 2)
        samples.initialize(repeating: 0, count: size * lanes * 2)
        queue = DispatchQueue(label: "seaglass.engine.feed", qos: .userInitiated)
        bufferLeft = Array(repeating: [Float](repeating: 0, count: Self.chunk), count: lanes)
        bufferRight = bufferLeft
    }

    deinit { samples.deallocate() }

    // MARK: Making

    /// Starts making the sound: `first` from its `from`, then `steps`. `twin`, the same music in the file
    /// playing now, from the same moment of the song: `first` is lined up on it. `loop`: the song's own file
    /// goes round there, and `steps` wait. `ready` is called once,
    /// when there is enough to start; `failed` when the song can't be read (or the feed is cancelled before
    /// it is ready); `nextFailed` when only the song after it can't: this one plays on to its end.
    func start(_ first: EngineSegment, then steps: [EngineStep], twin: EngineSegment? = nil, loop: EngineLoop? = nil,
               ready: @escaping @Sendable () -> Void, failed: @escaping @Sendable (String) -> Void,
               nextFailed: @escaping @Sendable (String) -> Void = { _ in }) {
        queue.async {
            guard !self.cancelled else { return failed("cancelled") }
            self.ready = ready
            self.failed = failed
            self.nextFailed = nextFailed
            self.steps = steps
            do {
                let voice = try Voice(first, song: 0, in: self)
                var shift = 0
                if let twin {
                    let readers = try self.open(twin)
                    for reader in readers { try reader.seek(to: twin.from) }
                    shift = try self.offset(of: readers, in: voice, near: first.from)
                }
                try voice.seek(to: first.from + Double(shift) / self.rate)
                self.voice = voice
                self.loop = loop.map { loop in
                    // Lined up as the song is.
                    let moved = Double(shift) / self.rate
                    return EngineLoop(start: loop.start + moved, end: loop.end + moved)
                }
                self.mark(voice, at: 0, shift: shift)
                try self.pump()
            } catch {
                self.fail(error)
            }
        }
    }

    /// Replaces what follows the feed's song number `song`. `done(false)`: too late, it is already made
    /// another way.
    func replaceNext(after song: Int, with next: [EngineStep], done: @escaping @Sendable (Bool) -> Void) {
        queue.async {
            guard !self.cancelled, let voice = self.voice, voice.song == song else { return done(false) }
            // The song's own steps (its file after the mix that brings it in) stay.
            let own = Array(self.steps.prefix { !$0.startsSong })
            if own.isEmpty, let at = next.first?.join.at, at < voice.start + Double(voice.frames) / self.rate { return done(false) }
            // Made to the end, and nearly heard to it: the end can't be taken back any more.
            if self.ended, !next.isEmpty,
               Double(self.written.load(ordering: .relaxed) - self.taken.load(ordering: .acquiring)) < 0.1 * self.rate { return done(false) }
            self.steps = own + next
            if self.ended, !next.isEmpty {
                // Made to its last sample already: the next song goes on from there.
                self.ended = false
                self.end.store(Int.max, ordering: .releasing)
            }
            done(true)
            do { try self.pump() } catch { self.fail(error) }
        }
    }

    /// Keeps the ring full while the sound plays; stopped (a pause), it fills once and rests.
    func setFlowing(_ on: Bool) {
        queue.async {
            self.flowing = on
            guard on else { return }
            do { try self.pump() } catch { self.fail(error) }
        }
    }

    func cancel() {
        let sources = opened.withLock { opened -> [EngineSource] in
            opened.isCancelled = true
            return opened.sources.compactMap(\.source)
        }
        sources.forEach { $0.stopWaiting() }
        queue.async {
            if self.ready != nil { self.failed?("cancelled") }
            self.cancelled = true
            self.ready = nil
            self.failed = nil
            self.nextFailed = nil
            self.voice = nil
            self.steps = []
            self.crossed = nil
        }
    }

    /// A segment's sources, read at the feed's rate.
    private func open(_ segment: EngineSegment) throws -> [EngineReader] {
        let sources = try segment.open()
        let isCancelled = opened.withLock { opened in
            opened.sources.removeAll { $0.source == nil }
            opened.sources += sources.map { Opened.Source(source: $0) }
            return opened.isCancelled
        }
        // Too late to be told by `cancel`.
        if isCancelled { sources.forEach { $0.stopWaiting() } }
        return sources.map { EngineReader($0, outputRate: rate) }
    }

    /// Nobody wants it any more: what goes wrong from here on isn't the song's fault.
    private var isUnwanted: Bool { opened.withLock { $0.isCancelled } }

    private func fail(_ error: Error) {
        // `cancel` says the rest.
        guard !cancelled, !isUnwanted else { return }
        let failed = failed
        self.failed = nil
        nextFailed = nil
        ready = nil
        cancelled = true
        voice = nil
        failed?(String(describing: error))
    }

    /// Fills the ring, and looks again in a second while the sound plays.
    private func pump() throws {
        guard !cancelled else { return }
        while !ended, capacity - kept - (written.load(ordering: .relaxed) - taken.load(ordering: .acquiring)) >= Self.chunk {
            try produce()
            if ready != nil, ended || Double(written.load(ordering: .relaxed)) >= 0.25 * rate {
                let ready = ready
                self.ready = nil
                ready?()
            }
        }
        guard flowing, !ended, !waiting else { return }
        waiting = true
        queue.asyncAfter(deadline: .now() + 1) { [weak self] in
            guard let self else { return }
            self.waiting = false
            guard self.flowing else { return }
            do { try self.pump() } catch { self.fail(error) }
        }
    }

    /// Up to a chunk more of the sound.
    private func produce() throws {
        if var waiting = crossed {
            let count = min(Self.chunk, waiting.count - waiting.written)
            for part in waiting.lanes {
                part.left.withUnsafeBufferPointer { left in
                    part.right.withUnsafeBufferPointer { right in
                        write(left.baseAddress! + waiting.written, right.baseAddress! + waiting.written, count: count, lane: part.lane)
                    }
                }
            }
            for lane in 0..<lanes where !waiting.lanes.contains(where: { $0.lane == lane }) { silence(count, lane: lane) }
            advance(count)
            waiting.written += count
            crossed = waiting.written == waiting.count ? nil : waiting
            return
        }
        guard let voice else { return finish() }
        var count = Self.chunk
        // The song's own file, after the mix that brings it in, comes before the loop.
        if let loop, steps.first?.startsSong ?? true {
            let left = Int(((loop.end - voice.start) * rate).rounded()) - loop.lead(rate: rate) - voice.frames
            if left <= 0 { return try goRound(loop, in: voice, late: -left) }
            count = min(count, left)
        } else if let at = steps.first?.join.at {
            let left = Int(((at - voice.start) * rate).rounded()) - voice.frames
            if left <= 0 { return try cross(from: voice) }
            count = min(count, left)
        }
        var got = 0
        for part in voice.readers.indices {
            let made = try read(voice, part: part, count: count)
            // Two parts of a song may end a few frames apart: the shorter goes on in silence.
            got = max(got, made)
        }
        if got > 0 {
            for part in voice.readers.indices {
                bufferLeft[part].withUnsafeBufferPointer { left in
                    bufferRight[part].withUnsafeBufferPointer { right in
                        write(left.baseAddress!, right.baseAddress!, count: got, lane: voice.firstLane + part)
                    }
                }
            }
            for lane in 0..<lanes where !(voice.firstLane..<voice.firstLane + voice.readers.count).contains(lane) {
                silence(got, lane: lane)
            }
            voice.frames += got
            advance(got)
        }
        guard got < count else { return }
        // Its last sample: the next one follows on it, or the sound ends.
        guard !steps.isEmpty else { return finish() }
        let step = steps.removeFirst()
        do {
            let next = try Voice(step.segment, song: voice.song + (step.startsSong ? 1 : 0), in: self)
            try next.seek(to: step.segment.from)
            if step.segment.from > 0 {
                // Not from its first sample: in the middle of its sound, it comes in over a moment.
                let total = Int((EngineLoop.fade * rate).rounded())
                let coming = try Self.stretch(of: next, count: total)
                next.frames = coming.got
                crossed = blend([], from: 0, into: coming.parts, from: next.firstLane, count: total, equalPower: false)
            }
            mark(next, at: written.load(ordering: .relaxed), shift: 0)
            self.voice = next
        } catch {
            try giveUp(on: step, after: voice, error)
            finish()
        }
    }

    /// A segment that can't be opened: the next song is left out, and the one playing goes on to its end.
    /// The song's own file, after the mix that brought it in, can't be done without.
    private func giveUp(on step: EngineStep, after voice: Voice, _ error: Error) throws {
        guard step.startsSong, !isUnwanted else { throw error }
        steps.removeAll()
        nextFailed?(String(describing: error))
    }

    private func finish() {
        ended = true
        end.store(written.load(ordering: .relaxed), ordering: .releasing)
    }

    /// The next segment takes over from `outgoing`, which is where the join has it.
    private func cross(from outgoing: Voice) throws {
        let step = steps.removeFirst()
        let total = Int((step.join.fade * rate).rounded())
        let incoming: Voice
        var coming: [(left: [Float], right: [Float])] = []
        do {
            // Everything that can go wrong with the next one, before the playing one moves on.
            incoming = try Voice(step.segment, song: outgoing.song + (step.startsSong ? 1 : 0), in: self)
            var shift = 0
            if step.join.aligned { shift = try offset(of: outgoing.readers, in: incoming, near: step.segment.from) }
            try incoming.seek(to: step.segment.from + Double(shift) / rate)
            if total > 0 {
                (coming, incoming.frames) = try Self.stretch(of: incoming, count: total)
            }
            // A mix lined up on the song before it is that much off its own times; the song's own file,
            // after the mix, is where its times come from.
            mark(incoming, at: written.load(ordering: .relaxed), shift: step.startsSong ? shift : 0)
        } catch {
            return try giveUp(on: step, after: outgoing, error)
        }
        voice = incoming
        guard total > 0 else { return }
        // A song that ends within the crossing goes on in silence.
        let going = try Self.stretch(of: outgoing, count: total).parts
        crossed = blend(going, from: outgoing.firstLane, into: coming, from: incoming.firstLane, count: total,
                        equalPower: step.join.equalPower)
    }

    /// The loop's end: the song goes back to its start, `late` frames past the join.
    private func goRound(_ loop: EngineLoop, in voice: Voice, late: Int) throws {
        let total = max(1, Int((EngineLoop.fade * rate).rounded()))
        let going = try Self.stretch(of: voice, count: total).parts
        let from = loop.start + Double(late - loop.lead(rate: rate)) / rate
        try voice.seek(to: from)
        let coming = try Self.stretch(of: voice, count: total).parts
        voice.frames = total
        mark(voice, at: written.load(ordering: .relaxed), shift: 0)
        crossed = blend(going, from: voice.firstLane, into: coming, from: voice.firstLane, count: total, equalPower: false)
    }

    /// The next frames of each of a voice's parts at its gain, silence after their end, and how many there were.
    private static func stretch(of voice: Voice, count: Int) throws -> (parts: [(left: [Float], right: [Float])], got: Int) {
        var parts: [(left: [Float], right: [Float])] = [], most = 0
        let gain = voice.segment.gain
        for reader in voice.readers {
            var left = [Float](repeating: 0, count: count), right = left
            if count > 0 {
                most = max(most, try left.withUnsafeMutableBufferPointer { l in
                    try right.withUnsafeMutableBufferPointer { r in try reader.read(l.baseAddress!, r.baseAddress!, count: count) }
                })
            }
            if gain != 1 {
                for i in 0..<count {
                    left[i] *= gain
                    right[i] *= gain
                }
            }
            parts.append((left, right))
        }
        return (parts, most)
    }

    /// Two stretches of the same length, the first giving way to the second, lane by lane.
    private func blend(_ going: [(left: [Float], right: [Float])], from goingLane: Int,
                       into coming: [(left: [Float], right: [Float])], from comingLane: Int, count: Int, equalPower: Bool) -> Crossing {
        var made: [(lane: Int, left: [Float], right: [Float])] = []
        for lane in 0..<lanes {
            let old = going.indices.contains(lane - goingLane) ? going[lane - goingLane] : nil
            let new = coming.indices.contains(lane - comingLane) ? coming[lane - comingLane] : nil
            guard old != nil || new != nil else { continue }
            var left = [Float](repeating: 0, count: count), right = left
            for i in 0..<count {
                let x = (Double(i) + 0.5) / Double(count)
                let down = Float(equalPower ? cos(x * .pi / 2) : 1 - x), up = Float(equalPower ? sin(x * .pi / 2) : x)
                if let old {
                    left[i] += old.left[i] * down
                    right[i] += old.right[i] * down
                }
                if let new {
                    left[i] += new.left[i] * up
                    right[i] += new.right[i] * up
                }
            }
            made.append((lane, left, right))
        }
        if equalPower, let gains = Self.hold(made, count: count, rate: rate) {
            for lane in made.indices {
                for i in 0..<count {
                    made[lane].left[i] *= gains[i]
                    made[lane].right[i] *= gains[i]
                }
            }
        }
        return Crossing(lanes: made, count: count)
    }

    /// Two songs together may go over full scale, which the output would cut flat. The level comes down
    /// around such a peak instead, a few milliseconds before it and back after it, too slowly to be heard
    /// as anything but the level; the stretch's two ends stay as they are, so it joins the rest. The gain of
    /// each frame, for all the lanes, which are counted all sounding; nil when nothing needs it.
    private static func hold(_ lanes: [(lane: Int, left: [Float], right: [Float])], count: Int, rate: Double) -> [Float]? {
        let ceiling: Float = 0.985
        // The least gain needed within `reach` of each frame, by blocks, then smoothed over the same
        // reach: never above what a peak needs, never a corner.
        var needed = [Float](repeating: 1, count: count)
        var goesOver = false
        for i in 0..<count {
            var left: Float = 0, right: Float = 0
            for lane in lanes {
                left += lane.left[i]
                right += lane.right[i]
            }
            let peak = max(abs(left), abs(right))
            if peak > ceiling {
                needed[i] = ceiling / peak
                goesOver = true
            }
        }
        guard goesOver else { return nil }
        let reach = max(8, Int(0.008 * rate))
        var lowest = [Float](repeating: 1, count: count)
        var window: [Int] = []
        var head = 0
        for i in 0..<(count + reach) {
            if i < count {
                while window.count > head, needed[window[window.count - 1]] >= needed[i] { window.removeLast() }
                window.append(i)
            }
            let centre = i - reach
            guard centre >= 0 else { continue }
            while window[head] < centre - reach { head += 1 }
            lowest[centre] = needed[window[head]]
        }
        for _ in 0..<2 {
            // Two running means of half the reach: a smooth curve within `reach` of the lowest.
            let half = reach / 2
            var smooth = lowest
            var total: Double = 0
            for i in -2 * half..<(count + half) {
                let entering = i + half
                if entering < count + half { total += Double(lowest[min(count - 1, max(0, entering))]) }
                if i - half - 1 >= -half { total -= Double(lowest[min(count - 1, max(0, i - half - 1))]) }
                if i >= 0, i < count { smooth[i] = min(1, Float(total / Double(2 * half + 1))) }
            }
            lowest = smooth
        }
        let edge = max(1, min(count / 4, Int(0.02 * rate)))
        return (0..<count).map { i in
            let inside = Float(min(edge, min(i, count - 1 - i))) / Float(edge)
            return 1 + (lowest[i] - 1) * inside
        }
    }

    /// How many frames later than `time` the music `reference` is about to play is in `voice`.
    private func offset(of reference: [EngineReader], in voice: Voice, near time: Double) throws -> Int {
        let reach = min(Int(EngineAligner.reach * rate), Int(time * rate)), count = Int(EngineAligner.window * rate)
        guard reach > 0 else { return 0 }
        for reader in voice.readers { try reader.seek(to: time - Double(reach) / rate) }
        let expected = try mono(reference, count: count), found = try mono(voice.readers, count: count + 2 * reach)
        return EngineAligner.offset(of: expected, in: found, reach: reach) ?? 0
    }

    /// The next frames of all a song's parts together, one channel, left to be read.
    private func mono(_ readers: [EngineReader], count: Int) throws -> [Float] {
        var sum: [Float] = []
        for reader in readers {
            let ahead = try reader.peek(count)
            if ahead.left.count > sum.count { sum += [Float](repeating: 0, count: ahead.left.count - sum.count) }
            for i in ahead.left.indices { sum[i] += (ahead.left[i] + ahead.right[i]) / 2 }
        }
        return sum
    }

    /// One part's next frames, at the segment's gain, silence after its end.
    private func read(_ voice: Voice, part: Int, count: Int) throws -> Int {
        let gain = voice.segment.gain
        return try bufferLeft[part].withUnsafeMutableBufferPointer { left in
            try bufferRight[part].withUnsafeMutableBufferPointer { right in
                let got = try voice.readers[part].read(left.baseAddress!, right.baseAddress!, count: count)
                if gain != 1 {
                    for i in 0..<got {
                        left[i] *= gain
                        right[i] *= gain
                    }
                }
                for i in got..<max(got, count) {
                    left[i] = 0
                    right[i] = 0
                }
                return got
            }
        }
    }

    private func mark(_ voice: Voice, at frame: Int, shift: Int) {
        // Lined up on the music, the song's time is where the music is, not where the files disagree.
        let time = voice.start - Double(shift) / rate - voice.segment.offset
        // A loop leaves one at each round: those long gone by, further than the output can go back, go.
        let gone = taken.load(ordering: .acquiring) - 4 * kept
        marks.withLock { marks in
            if marks.count > 64, let last = marks.lastIndex(where: { $0.frame <= gone }), last > 0 { marks.removeFirst(last) }
            marks.append(Mark(frame: frame, song: voice.song, time: time))
        }
    }

    private func silence(_ count: Int, lane: Int) {
        let start = written.load(ordering: .relaxed)
        let l = samples + lane * 2 * capacity, r = l + capacity
        for i in 0..<count {
            l[(start + i) & mask] = 0
            r[(start + i) & mask] = 0
        }
    }

    private func write(_ left: UnsafePointer<Float>, _ right: UnsafePointer<Float>, count: Int, lane: Int) {
        let start = written.load(ordering: .relaxed)
        let l = samples + lane * 2 * capacity, r = l + capacity
        var done = 0
        while done < count {
            let index = (start + done) & mask
            let run = min(count - done, capacity - index)
            (l + index).update(from: left + done, count: run)
            (r + index).update(from: right + done, count: run)
            done += run
        }
    }

    private func advance(_ count: Int) {
        written.store(written.load(ordering: .relaxed) + count, ordering: .releasing)
    }

    // MARK: Hearing (the audio thread)

    /// The next frame to be read.
    var position: Int { taken.load(ordering: .acquiring) }

    /// Copies up to `count` frames of a part, without moving on. What isn't there is left out of the count.
    @inline(__always)
    func available() -> Int {
        max(0, min(written.load(ordering: .acquiring), end.load(ordering: .acquiring)) - taken.load(ordering: .relaxed))
    }

    @inline(__always)
    func copy(lane: Int, _ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) {
        let start = taken.load(ordering: .relaxed)
        let l = samples + lane * 2 * capacity, r = l + capacity
        var done = 0
        while done < count {
            let index = (start + done) & mask
            let run = min(count - done, capacity - index)
            (left + done).update(from: l + index, count: run)
            (right + done).update(from: r + index, count: run)
            done += run
        }
    }

    @inline(__always)
    func consume(_ count: Int) { taken.store(taken.load(ordering: .relaxed) + count, ordering: .releasing) }

    /// All of it is there, to its last frame.
    var isWhole: Bool { written.load(ordering: .acquiring) >= end.load(ordering: .acquiring) }

    @inline(__always)
    var isOver: Bool { taken.load(ordering: .relaxed) >= end.load(ordering: .acquiring) }

    @inline(__always)
    func noteSilence(_ count: Int) { after.store(after.load(ordering: .relaxed) + count, ordering: .releasing) }

    @inline(__always)
    func release() { released.store(true, ordering: .releasing) }

    // MARK: Following (the main thread)

    var isReleased: Bool { released.load(ordering: .acquiring) }

    /// Goes back over the last `frames` read, as far as they are still there. Only while the output is stopped.
    func rewind(_ frames: Int) {
        let now = taken.load(ordering: .acquiring)
        furthest = max(furthest, now)
        // The silence after its end first.
        let silent = after.load(ordering: .acquiring), back = max(0, frames)
        after.store(max(0, silent - back), ordering: .releasing)
        taken.store(max(0, furthest - kept, now - max(0, back - silent)), ordering: .releasing)
    }

    /// Which of its songs is at a frame of the feed, and that song's time there.
    func place(at frame: Int) -> (song: Int, time: Double)? {
        marks.withLock { marks in
            guard let mark = marks.last(where: { $0.frame <= frame }) ?? marks.first else { return nil }
            return (mark.song, mark.time + Double(max(0, frame - mark.frame)) / rate)
        }
    }

    /// The frame where another song starts after `frame`, when it is known.
    func nextSong(after frame: Int) -> Int? {
        marks.withLock { marks in
            guard let now = marks.last(where: { $0.frame <= frame }) ?? marks.first else { return nil }
            return marks.first { $0.frame > frame && $0.song != now.song }?.frame
        }
    }

    /// Places kept: few, however long a loop goes on.
    var markCount: Int { marks.withLock { $0.count } }

    /// The last frame, once known.
    var lastFrame: Int? {
        let frame = end.load(ordering: .acquiring)
        return frame == Int.max ? nil : frame
    }

    /// The frame coming out of the device, `latency` frames after it is read.
    func heard(latency: Int) -> Int { max(0, position + after.load(ordering: .acquiring) - latency) }
}

enum EngineFeedError: Error {
    /// The file has more parts than the feed was made for.
    case lanes
}
