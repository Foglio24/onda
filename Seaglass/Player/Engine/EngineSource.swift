import Foundation

// The Seaglass engine ("Motore Seaglass", a beta beside AVPlayer) in four parts:
//  - `EngineSource`, `EngineReader`: a file's samples, at the engine's rate;
//  - `EngineFeed`: one continuous stretch of sound, joined from songs and AutoMix's mixes ahead of time,
//    away from the audio thread, and kept a few seconds ahead of what is heard;
//  - `EngineRenderer`: what the audio thread runs: it only copies samples that are ready;
//  - `SeaglassEngine`: the output (AVAudioEngine) and what the player calls.
// The first three know nothing of AVFoundation, so `Tools/EngineCheck` measures them sample by sample.

/// A file decoded in order: stereo (a mono file on both sides), at its own rate. Used from one queue only.
protocol EngineSource: AnyObject {
    var sampleRate: Double { get }
    /// Goes to a frame of the file; past the end, the next read gives nothing.
    func seek(to frame: Int) throws
    /// Up to `count` frames from where the last read stopped; 0 at the end.
    func read(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int
    /// What it reads isn't wanted any more: a read that waits for the network throws, and so do those after it.
    /// Unlike the rest, called from any thread.
    func stopWaiting()
}

extension EngineSource {
    /// A file on the device keeps nobody waiting.
    func stopWaiting() {}
}

/// Reads a source at the engine's rate. At the source's own rate the samples are the file's, untouched;
/// at another they go through a windowed sinc (Kaiser), flat to nine tenths of the narrower of the two
/// bands: 20 kHz at 44.1 kHz. What is read can be looked at ahead of time (`peek`) without losing it.
final class EngineReader {
    private static let phases = 512
    private static let block = 4_096

    private let source: EngineSource
    private let outputRate: Double
    /// Source frames for each frame of the engine.
    private let step: Double
    private let isDirect: Bool
    /// The filter's length in source frames: longer when the engine's rate is the lower one, for the same
    /// steepness.
    private let taps: Int
    private let kernel: [Float]

    /// Source frames still needed by the filter; `inputStart` is the source's frame of the first.
    private var inputLeft: [Float] = [], inputRight: [Float] = []
    private var inputStart = 0
    private var inputEnded = false
    /// The position of the next frame, as `origin + made * step`: worked out anew for each frame, so
    /// nothing adds up over a long song.
    private var origin = 0.0
    private var made = 0
    /// Frames made and not yet read (`peek`).
    private var aheadLeft: [Float] = [], aheadRight: [Float] = []
    private var aheadStart = 0
    private var scratchLeft: [Float], scratchRight: [Float]

    init(_ source: EngineSource, outputRate: Double) {
        self.source = source
        self.outputRate = outputRate
        step = source.sampleRate / outputRate
        isDirect = abs(step - 1) < 1e-9
        taps = isDirect ? 0 : 128 * max(1, Int(step.rounded(.up)))
        kernel = isDirect ? [] : Self.makeKernel(taps: taps, cutoff: min(1, 1 / step))
        scratchLeft = [Float](repeating: 0, count: Self.block)
        scratchRight = [Float](repeating: 0, count: Self.block)
    }

    /// Goes to `seconds` of the file, to the nearest frame of the engine's rate.
    func seek(to seconds: Double) throws {
        origin = max(0, seconds) * source.sampleRate
        if isDirect { origin = origin.rounded() }
        made = 0
        aheadLeft.removeAll(keepingCapacity: true)
        aheadRight.removeAll(keepingCapacity: true)
        aheadStart = 0
        inputLeft.removeAll(keepingCapacity: true)
        inputRight.removeAll(keepingCapacity: true)
        inputEnded = false
        inputStart = isDirect ? Int(origin) : max(0, Int(origin.rounded(.down)) - taps / 2)
        try source.seek(to: inputStart)
    }

    /// The next `count` frames, left where they are for the next read. Fewer at the file's end.
    func peek(_ count: Int) throws -> (left: [Float], right: [Float]) {
        try fill(count)
        let end = min(aheadLeft.count, aheadStart + count)
        return (Array(aheadLeft[aheadStart..<end]), Array(aheadRight[aheadStart..<end]))
    }

    /// Up to `count` frames; 0 at the file's end.
    func read(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        var done = 0
        let waiting = min(count, aheadLeft.count - aheadStart)
        if waiting > 0 {
            for i in 0..<waiting {
                left[i] = aheadLeft[aheadStart + i]
                right[i] = aheadRight[aheadStart + i]
            }
            aheadStart += waiting
            done = waiting
            if aheadStart == aheadLeft.count {
                aheadLeft.removeAll(keepingCapacity: true)
                aheadRight.removeAll(keepingCapacity: true)
                aheadStart = 0
            }
        }
        while done < count {
            let got = try make(left + done, right + done, count: count - done)
            if got == 0 { break }
            done += got
        }
        return done
    }

    private func fill(_ count: Int) throws {
        while aheadLeft.count - aheadStart < count {
            let wanted = min(Self.block, count - (aheadLeft.count - aheadStart))
            var left = [Float](repeating: 0, count: wanted), right = [Float](repeating: 0, count: wanted)
            let got = try left.withUnsafeMutableBufferPointer { l in
                try right.withUnsafeMutableBufferPointer { r in try make(l.baseAddress!, r.baseAddress!, count: wanted) }
            }
            if got == 0 { break }
            aheadLeft.append(contentsOf: left[..<got])
            aheadRight.append(contentsOf: right[..<got])
        }
    }

    private func make(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        guard isDirect else { return try resample(left, right, count: count) }
        let got = try source.read(left, right, count: count)
        made += got
        return got
    }

    private func resample(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        let half = taps / 2
        let last = origin + Double(made + count - 1) * step
        while !inputEnded, inputStart + inputLeft.count <= Int(last) + half + 1 {
            let got = try scratchLeft.withUnsafeMutableBufferPointer { l in
                try scratchRight.withUnsafeMutableBufferPointer { r in
                    try source.read(l.baseAddress!, r.baseAddress!, count: Self.block)
                }
            }
            if got == 0 { inputEnded = true; break }
            inputLeft.append(contentsOf: scratchLeft[..<got])
            inputRight.append(contentsOf: scratchRight[..<got])
        }
        let end = inputStart + inputLeft.count
        var done = 0
        kernel.withUnsafeBufferPointer { kernel in
            inputLeft.withUnsafeBufferPointer { inLeft in
                inputRight.withUnsafeBufferPointer { inRight in
                    while done < count {
                        let position = origin + Double(made + done) * step
                        // The song ends with its last sample.
                        if inputEnded, position > Double(end - 1) { break }
                        let base = Int(position.rounded(.down))
                        let phase = (position - Double(base)) * Double(Self.phases)
                        let row = min(Self.phases - 1, Int(phase))
                        let blend = Float(phase - Double(row))
                        let low = row * taps, high = low + taps
                        let first = base - (half - 1) - inputStart
                        var l: Float = 0, r: Float = 0
                        let from = max(0, -first), to = min(taps, inLeft.count - first)
                        var j = from
                        if to - from == taps {
                            // All of it, eight at a time: nearly every frame.
                            var sumL = SIMD8<Float>.zero, sumR = SIMD8<Float>.zero
                            let lowRow = UnsafeRawPointer(kernel.baseAddress! + low), highRow = UnsafeRawPointer(kernel.baseAddress! + high)
                            let atLeft = UnsafeRawPointer(inLeft.baseAddress! + first), atRight = UnsafeRawPointer(inRight.baseAddress! + first)
                            while j < taps {
                                let offset = j * MemoryLayout<Float>.stride
                                let near = lowRow.loadUnaligned(fromByteOffset: offset, as: SIMD8<Float>.self)
                                let far = highRow.loadUnaligned(fromByteOffset: offset, as: SIMD8<Float>.self)
                                let weight = near + (far - near) * blend
                                sumL += atLeft.loadUnaligned(fromByteOffset: offset, as: SIMD8<Float>.self) * weight
                                sumR += atRight.loadUnaligned(fromByteOffset: offset, as: SIMD8<Float>.self) * weight
                                j += 8
                            }
                            l = sumL.sum()
                            r = sumR.sum()
                        }
                        while j < to {
                            let weight = kernel[low + j] + (kernel[high + j] - kernel[low + j]) * blend
                            l += inLeft[first + j] * weight
                            r += inRight[first + j] * weight
                            j += 1
                        }
                        left[done] = l
                        right[done] = r
                        done += 1
                    }
                }
            }
        }
        made += done
        // What the filter no longer reaches goes, a good piece at a time.
        let needed = Int((origin + Double(made) * step).rounded(.down)) - half
        if needed - inputStart > 4 * Self.block {
            let drop = min(needed - inputStart, inputLeft.count)
            inputLeft.removeFirst(drop)
            inputRight.removeFirst(drop)
            inputStart += drop
        }
        return done
    }

    /// The filter for each fraction of a frame. `cutoff` 1 keeps the source's whole band; lower, what the
    /// engine's rate can't hold is taken out first. Each row adds up to exactly 1, so the level is the song's.
    private static func makeKernel(taps: Int, cutoff: Double) -> [Float] {
        let half = taps / 2, beta = 9.0
        let band = cutoff < 1 ? cutoff * 0.955 : 1
        func bessel0(_ x: Double) -> Double {
            var sum = 1.0, term = 1.0, k = 1.0
            while term > 1e-12 * sum {
                term *= (x / (2 * k)) * (x / (2 * k))
                sum += term
                k += 1
            }
            return sum
        }
        let norm = bessel0(beta)
        var table = [Float](repeating: 0, count: (phases + 1) * taps)
        for phase in 0...phases {
            let fraction = Double(phase) / Double(phases)
            var row = [Double](repeating: 0, count: taps)
            for j in 0..<taps {
                let t = Double(j - (half - 1)) - fraction
                let ratio = t / Double(half)
                guard abs(ratio) < 1 else { continue }
                let x = Double.pi * t * band
                row[j] = band * (abs(x) < 1e-12 ? 1 : sin(x) / x) * bessel0(beta * (1 - ratio * ratio).squareRoot()) / norm
            }
            let sum = row.reduce(0, +)
            for j in 0..<taps { table[phase * taps + j] = Float(row[j] / sum) }
        }
        return table
    }
}

/// Where the same music is in two recordings of it. A song and the mix AutoMix made from it are decoded
/// by different parts of the system, which don't always agree on where a compressed file starts (up to a
/// few dozen milliseconds, on some MP3s): crossed over as they are, the song would jump by that much.
enum EngineAligner {
    /// How far they may be apart, and how much is compared (seconds).
    static let reach = 0.06
    static let window = 0.09

    /// How much later (seconds) the music of `song` is in `other`, another file of it or its two parts: looked
    /// for near each of `times` until it is found. 0: they agree, or can't be told apart. Reads files: not to be
    /// called where something waits.
    static func offset(of song: EngineSegment, in other: EngineSegment, near times: [Double], rate: Double = 44_100) throws -> Double {
        func mono(_ readers: [EngineReader], from time: Double, count: Int) throws -> [Float] {
            var sum = [Float](repeating: 0, count: count)
            for reader in readers {
                try reader.seek(to: time)
                let made = try reader.peek(count)
                for i in made.left.indices { sum[i] += (made.left[i] + made.right[i]) / 2 }
            }
            return sum
        }
        let one = try song.open().map { EngineReader($0, outputRate: rate) }
        let two = try other.open().map { EngineReader($0, outputRate: rate) }
        let count = Int(window * rate), ahead = Int(reach * rate)
        for time in times where time >= reach {
            let expected = try mono(one, from: time, count: count)
            let found = try mono(two, from: time - reach, count: count + 2 * ahead)
            if let frames = offset(of: expected, in: found, reach: ahead) { return Double(frames) / rate }
        }
        return 0
    }

    /// How many frames later `reference` is found in `candidate`, whose first `reach` frames come before
    /// where it is expected. Nil when it isn't clearly there.
    static func offset(of reference: [Float], in candidate: [Float], reach: Int) -> Int? {
        let count = min(reference.count, candidate.count - 2 * reach)
        guard count > 256, reach > 0 else { return nil }
        return reference.withUnsafeBufferPointer { a in
            candidate.withUnsafeBufferPointer { b in
                var energyA = 0.0, energyB = 0.0
                for i in 0..<count {
                    energyA += Double(a[i] * a[i])
                    energyB += Double(b[i] * b[i])
                }
                // Silence, or close: nothing to find, and nothing that could be heard to jump.
                guard energyA / Double(count) > 1e-8 else { return nil }
                var best = (score: 0.0, lag: 0), centre = 0.0
                for lag in 0...(2 * reach) {
                    if lag > 0 {
                        let out = b[lag - 1], new = b[lag + count - 1]
                        energyB = max(0, energyB - Double(out * out) + Double(new * new))
                    }
                    var dot: Float = 0
                    var i = 0
                    while i + 8 <= count {
                        let x = UnsafeRawPointer(a.baseAddress! + i).loadUnaligned(as: SIMD8<Float>.self)
                        let y = UnsafeRawPointer(b.baseAddress! + lag + i).loadUnaligned(as: SIMD8<Float>.self)
                        dot += (x * y).sum()
                        i += 8
                    }
                    let score = Double(dot) / ((energyA * energyB).squareRoot() + 1e-12)
                    if lag == reach { centre = score }
                    if score > best.score { best = (score, lag) }
                }
                // Moved only for a clear match, and one that leaves less than half of what staying put would.
                guard best.score > 0.9, 1 - centre > 2 * (1 - best.score) + 1e-6 else { return nil }
                return best.lag - reach
            }
        }
    }
}
