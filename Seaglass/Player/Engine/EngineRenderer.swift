import Foundation
import Synchronization

/// What the audio thread runs: samples copied from a feed, its volume, and the crossing from one feed to
/// another (a seek, the karaoke's parts). It allocates nothing, waits for nothing (the only lock is
/// tried, and held for a pointer's time), logs nothing and reads no file. Feeds are kept alive by whoever
/// hands them over until `EngineFeed.isReleased`, so none is ever freed here.
///
/// The songs come out on two channels or, to be put around the listener (see `EngineSurround`), on four: the
/// voice of those in two parts on a pair of its own, everything else on the other.
final class EngineRenderer: @unchecked Sendable {
    private static let block = 1_024

    /// Another feed to play.
    private struct Change {
        var feed: Unmanaged<EngineFeed>?
        /// The frame where it takes over, and of which feed: another one playing by then, it doesn't.
        /// Nil: at once.
        var at: (feed: Int, frame: Int)?
        var fade = 0
        var equalPower = false
    }

    private struct Control {
        var change: Change?
    }
    private let control = Mutex(Control())

    /// The volume and the karaoke's two, as bits, moved to in `rampSeconds`.
    private let level = Atomic<UInt32>(Float(0).bitPattern)
    private let voice = Atomic<UInt32>(Float(1).bitPattern)
    private let backing = Atomic<UInt32>(Float(1).bitPattern)
    /// The feed heard now (0: none), the last change that came too late, and whether the sound is at rest.
    private let playingID = Atomic<Int>(0)
    private let missedID = Atomic<Int>(0)
    private let silent = Atomic<Bool>(true)
    /// Times the sound ran out before the feed had more.
    private let gaps = Atomic<Int>(0)

    // The audio thread's own.
    /// A feed heard, and the last frame that came out of it: `sounds` is false until one has, and once it
    /// has run out.
    private struct Strand {
        var feed: Unmanaged<EngineFeed>
        var last = SIMD4<Float>.zero
        var sounds = false
        /// How far it has come back from silence: its own, as it may be left for another before it is done.
        var back: Float = 1
    }
    private var playing: Strand?
    private var leaving: Strand?
    private var change: Change?
    private var fadeLength = 0
    private var fadeDone = 0
    private var fadeEqualPower = false
    private var volume: Float = 0
    /// The feed that plays begins with its song's first sample, not yet heard.
    private var isFresh = false
    private var voiceNow: Float = 1
    private var backingNow: Float = 1
    /// Where they are going, for the stretch being made.
    private var voiceTarget: Float = 1
    private var backingTarget: Float = 1
    /// Where a feed runs out, its last frame dies away instead of stopping dead.
    private var rest = SIMD4<Float>.zero
    private var step: Float = 0.001
    /// A block of each channel being left, then of a song's two parts.
    private let scratch: UnsafeMutablePointer<Float>
    /// Where the songs go, on how many channels, and the same of what is being left.
    private let out: UnsafeMutablePointer<UnsafeMutablePointer<Float>>
    private let was: UnsafeMutablePointer<UnsafeMutablePointer<Float>>
    private var channels = 2
    private static let rampSeconds = 0.02
    private static let decay: Float = 0.996

    init() {
        scratch = .allocate(capacity: Self.block * 8)
        scratch.initialize(repeating: 0, count: Self.block * 8)
        out = .allocate(capacity: 4)
        was = .allocate(capacity: 4)
        for channel in 0..<4 {
            out.advanced(by: channel).initialize(to: scratch)
            was.advanced(by: channel).initialize(to: scratch + channel * Self.block)
        }
    }

    deinit {
        scratch.deallocate()
        out.deallocate()
        was.deallocate()
    }

    // MARK: From the main thread

    /// Before any sound flows (or while the output is stopped): the engine's rate.
    func prepare(rate: Double) { step = Float(1 / (Self.rampSeconds * rate)) }

    /// Plays `feed`, from a frame of the feed that plays (nil: at once), crossing over `fade` frames. Nil
    /// `feed`: silence. A change not yet made gives way to this one.
    func play(_ feed: EngineFeed?, at frame: (feed: Int, frame: Int)? = nil, fade: Int, equalPower: Bool) {
        feed?.handed = true
        let dropped = control.withLock { control -> Unmanaged<EngineFeed>? in
            let old = control.change?.feed
            control.change = Change(feed: feed.map(Unmanaged.passUnretained), at: frame, fade: fade, equalPower: equalPower)
            return old
        }
        dropped?._withUnsafeGuaranteedRef { $0.release() }
    }

    /// Plays `feed` with no crossing: only while the output is stopped, so nothing runs `render`.
    func replaceWhileStopped(with feed: EngineFeed?) {
        let dropped = control.withLock { control -> Unmanaged<EngineFeed>? in
            let old = control.change?.feed
            control.change = nil
            return old
        }
        for old in [dropped, change?.feed, playing?.feed, leaving?.feed] { old?._withUnsafeGuaranteedRef { $0.release() } }
        change = nil
        leaving = nil
        feed?.handed = true
        playing = feed.map { Strand(feed: Unmanaged.passUnretained($0)) }
        playingID.store(feed?.id ?? 0, ordering: .releasing)
        volume = 0
        isFresh = feed?.startsClean ?? false
        rest = .zero
        voiceNow = Float(bitPattern: voice.load(ordering: .relaxed))
        backingNow = Float(bitPattern: backing.load(ordering: .relaxed))
        silent.store(true, ordering: .releasing)
    }

    /// The output stopped by itself, in the middle of the sound: it comes back ramped. Only while stopped.
    func restWhileStopped() {
        volume = 0
        rest = .zero
        silent.store(true, ordering: .releasing)
    }

    func setLevel(_ value: Float) { level.store(max(0, min(1, value)).bitPattern, ordering: .relaxed) }

    func setParts(voice: Float, backing: Float) {
        self.voice.store(max(0, min(1, voice)).bitPattern, ordering: .relaxed)
        self.backing.store(max(0, min(1, backing)).bitPattern, ordering: .relaxed)
    }

    var playingFeed: Int { playingID.load(ordering: .acquiring) }
    var missedFeed: Int { missedID.load(ordering: .acquiring) }
    /// The volume has come down to nothing: the output can stop without a click.
    var isSilent: Bool { silent.load(ordering: .acquiring) }
    var gapCount: Int { gaps.load(ordering: .relaxed) }

    // MARK: On the audio thread

    /// How many frames can be asked for without a hole in them: whoever makes the sound ahead waits for more.
    func ready() -> Int {
        guard let playing else { return .max }
        return playing.feed._withUnsafeGuaranteedRef { $0.isWhole ? .max : $0.available() }
    }

    /// The songs, before the equalizer and the volume.
    func render(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, frames: Int) {
        channels = 2
        render((left, right, left, right), frames: frames)
    }

    /// The same with the voice apart, where a song has it apart.
    func render(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>,
                voice: (left: UnsafeMutablePointer<Float>, right: UnsafeMutablePointer<Float>), frames: Int) {
        channels = 4
        render((left, right, voice.left, voice.right), frames: frames)
    }

    private typealias Quad = (UnsafeMutablePointer<Float>, UnsafeMutablePointer<Float>, UnsafeMutablePointer<Float>, UnsafeMutablePointer<Float>)

    private func render(_ to: Quad, frames: Int) {
        control.withLockIfAvailable { control in
            guard let new = control.change else { return }
            control.change = nil
            // One waiting for its frame gives way.
            if let old = change?.feed { old._withUnsafeGuaranteedRef { $0.release() } }
            change = new
        }
        func aim(at frame: Int) {
            out[0] = to.0 + frame
            out[1] = to.1 + frame
            out[2] = to.2 + frame
            out[3] = to.3 + frame
        }
        let target = Float(bitPattern: level.load(ordering: .relaxed))
        if volume == 0 {
            // Nothing is heard: a change needs no crossing.
            endCrossing()
            if let next = change, next.at == nil {
                take(next)
                endCrossing()
            }
            guard target > 0 else {
                // Paused: the song waits where it is.
                aim(at: 0)
                clear(from: 0, to: frames)
                return
            }
            if isFresh { volume = target }
        }
        isFresh = false
        var done = 0
        while done < frames {
            var count = min(Self.block, frames - done)
            if let next = change {
                if let at = next.at {
                    let ahead = playing.map { $0.feed._withUnsafeGuaranteedRef { $0.id == at.feed ? at.frame - $0.position : -1 } } ?? -1
                    if ahead < 0 || (ahead == 0 && leaving != nil) {
                        // Too late: said, and left to whoever asked.
                        next.feed?._withUnsafeGuaranteedRef { missedID.store($0.id, ordering: .releasing); $0.release() }
                        change = nil
                    } else if ahead == 0 {
                        take(next)
                    } else {
                        count = min(count, ahead)
                    }
                } else if leaving == nil, target > 0 || next.feed == nil {
                    // While the sound goes down to a pause, what is next waits for the silence: it would
                    // lose its first moments to it.
                    take(next)
                }
            }
            // One crossing at a time, each to its end: cut short, it would click.
            if leaving != nil { count = min(count, fadeLength - fadeDone) }
            aim(at: done)
            fill(count: count)
            done += count
        }
    }

    /// The volume, ramped, after everything else.
    func applyVolume(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, frames: Int) {
        out[0] = left
        out[1] = right
        applyVolume(out, count: 2, frames: frames)
    }

    /// The same on any number of channels.
    func applyVolume(_ sound: UnsafePointer<UnsafeMutablePointer<Float>>, count: Int, frames: Int) {
        let target = Float(bitPattern: level.load(ordering: .relaxed))
        if volume == target {
            if volume != 1 {
                for channel in 0..<count {
                    let x = sound[channel]
                    for i in 0..<frames { x[i] *= volume }
                }
            }
        } else {
            for i in 0..<frames {
                volume = volume < target ? min(target, volume + step) : max(target, volume - step)
                for channel in 0..<count { sound[channel][i] *= volume }
            }
        }
        silent.store(volume == 0, ordering: .releasing)
    }

    private func take(_ next: Change) {
        change = nil
        leaving = playing
        playing = next.feed.map { Strand(feed: $0) }
        fadeLength = max(1, next.fade)
        fadeDone = 0
        fadeEqualPower = next.equalPower
        let clean = playing?.feed._withUnsafeGuaranteedRef { $0.startsClean } ?? false
        isFresh = clean
        // Out of silence there is nothing to cross with: a song's first sample is heard as it is, any
        // other moment comes in ramped.
        if leaving == nil, !clean { playing?.back = 0 }
        playingID.store(playing?.feed._withUnsafeGuaranteedRef { $0.id } ?? 0, ordering: .releasing)
    }

    private func endCrossing() {
        guard let going = leaving else { return }
        going.feed._withUnsafeGuaranteedRef { $0.release() }
        leaving = nil
        playing?.back = 1
    }

    private func clear(from first: Int, to end: Int) {
        guard first < end else { return }
        for channel in 0..<channels { (out[channel] + first).update(repeating: 0, count: end - first) }
    }

    /// The next `count` frames, a block at most.
    private func fill(count: Int) {
        // Where a feed ran out in this stretch, and the frame it stopped at.
        var hole = count, holeLast = SIMD4<Float>.zero
        var otherHole = count, otherLast = SIMD4<Float>.zero

        voiceTarget = Float(bitPattern: voice.load(ordering: .relaxed))
        backingTarget = Float(bitPattern: backing.load(ordering: .relaxed))
        let got = playing == nil ? 0 : read(&playing!, out, count: count)
        clear(from: got, to: count)
        if playing != nil { comeBack(&playing!, out, got) }
        defer { moveParts(by: count) }
        if leaving != nil {
            let there = read(&leaving!, was, count: count)
            comeBack(&leaving!, was, there)
            for i in 0..<got {
                let up = crossing(fadeDone + i).up
                for channel in 0..<channels { out[channel][i] *= up }
            }
            for i in 0..<there {
                let down = crossing(fadeDone + i).down
                for channel in 0..<channels { was[channel][i] *= down }
            }
            if let ended = close(&leaving!, was, got: there, of: count) { (otherHole, otherLast) = (there, ended) }
            if playing != nil, let ended = close(&playing!, out, got: got, of: count) { (hole, holeLast) = (got, ended) }
            for channel in 0..<channels {
                let to = out[channel], from = was[channel]
                for i in 0..<there { to[i] += from[i] }
            }
            fadeDone += count
            if fadeDone >= fadeLength {
                leaving!.feed._withUnsafeGuaranteedRef { $0.release() }
                leaving = nil
            }
        } else if playing != nil, let ended = close(&playing!, out, got: got, of: count) {
            (hole, holeLast) = (got, ended)
        }
        guard rest != .zero || hole < count || otherHole < count else { return }
        for i in 0..<count {
            if i == hole { rest += holeLast }
            if i == otherHole { rest += otherLast }
            for channel in 0..<channels {
                rest[channel] = abs(rest[channel]) < 1e-6 ? 0 : rest[channel] * Self.decay
                out[channel][i] += rest[channel]
            }
        }
    }

    @inline(__always)
    private func comeBack(_ strand: inout Strand, _ sound: UnsafeMutablePointer<UnsafeMutablePointer<Float>>, _ count: Int) {
        guard strand.back < 1 else { return }
        for i in 0..<count {
            strand.back = min(1, strand.back + step)
            for channel in 0..<channels { sound[channel][i] *= strand.back }
        }
    }

    @inline(__always)
    private func crossing(_ frame: Int) -> (up: Float, down: Float) {
        let x = min(1, (Float(frame) + 0.5) / Float(fadeLength))
        return fadeEqualPower ? (sinf(x * .pi / 2), cosf(x * .pi / 2)) : (x, 1 - x)
    }

    /// Notes a feed's last frame; gives it back when the feed stops there.
    @inline(__always)
    private func close(_ strand: inout Strand, _ sound: UnsafeMutablePointer<UnsafeMutablePointer<Float>>,
                       got: Int, of count: Int) -> SIMD4<Float>? {
        if got > 0 {
            strand.last = .zero
            for channel in 0..<channels { strand.last[channel] = sound[channel][got - 1] }
            strand.sounds = true
        }
        guard got < count, strand.sounds else { return nil }
        strand.sounds = false
        // The song's end, or a feed that fell behind: it comes back from nothing.
        strand.back = 0
        strand.feed._withUnsafeGuaranteedRef { if !$0.isOver { gaps.add(1, ordering: .relaxed) } }
        return strand.last
    }

    /// The two parts of a loud song are encoded each on its own, and may go over full scale together, where
    /// the output would cut them flat: the last three hundredths are rounded off instead. Below, untouched.
    @inline(__always)
    private static func rounded(_ x: Float) -> Float {
        let size = abs(x)
        guard size > 0.97 else { return x }
        let held = 0.97 + 0.03 * tanhf((size - 0.97) / 0.03)
        return x < 0 ? -held : held
    }

    @inline(__always)
    private static func towards(_ target: Float, from value: Float, by step: Float) -> Float {
        value < target ? min(target, value + step) : max(target, value - step)
    }

    /// The karaoke's volumes after `count` frames.
    @inline(__always)
    private func moveParts(by count: Int) {
        voiceNow = Self.towards(voiceTarget, from: voiceNow, by: step * Float(count))
        backingNow = Self.towards(backingTarget, from: backingNow, by: step * Float(count))
    }

    /// A feed's next frames, its parts together or the voice apart: how many there were.
    private func read(_ strand: inout Strand, _ to: UnsafeMutablePointer<UnsafeMutablePointer<Float>>, count: Int) -> Int {
        strand.feed._withUnsafeGuaranteedRef { feed in
            let got = min(count, feed.available())
            let left = to[0], right = to[1]
            if feed.lanes == EngineFeed.whole {
                feed.copy(lane: 0, left, right, count: got)
                if channels == 4 {
                    to[2].update(repeating: 0, count: got)
                    to[3].update(repeating: 0, count: got)
                }
            } else {
                // A song in one piece is as it is; one in two parts has each at its volume.
                feed.copy(lane: 2, left, right, count: got)
                let parts = scratch + 4 * Self.block
                let apart = channels == 4
                let voiceLeft = apart ? to[2] : parts, voiceRight = apart ? to[3] : parts + Self.block
                let backingLeft = parts + 2 * Self.block, backingRight = parts + 3 * Self.block
                feed.copy(lane: 0, voiceLeft, voiceRight, count: got)
                feed.copy(lane: 1, backingLeft, backingRight, count: got)
                // Two feeds that cross have the same volumes at each frame: moved on after both (`moveParts`).
                var voiceNow = voiceNow, backingNow = backingNow
                for i in 0..<got {
                    voiceNow = Self.towards(voiceTarget, from: voiceNow, by: step)
                    backingNow = Self.towards(backingTarget, from: backingNow, by: step)
                    var l = backingLeft[i] * backingNow, r = backingRight[i] * backingNow
                    if apart {
                        voiceLeft[i] *= voiceNow
                        voiceRight[i] *= voiceNow
                    } else {
                        l = voiceLeft[i] * voiceNow + l
                        r = voiceRight[i] * voiceNow + r
                    }
                    if l != 0 { left[i] = Self.rounded(left[i] + l) }
                    if r != 0 { right[i] = Self.rounded(right[i] + r) }
                }
            }
            feed.consume(got)
            if got < count, feed.isOver { feed.noteSilence(count - got) }
            return got
        }
    }
}
