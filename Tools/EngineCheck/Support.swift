import Foundation

nonisolated(unsafe) var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}
func format(_ value: Double, _ digits: Int = 3) -> String { String(format: "%.\(digits)f", value) }
func decibels(_ value: Double) -> String { String(format: "%.1f dB", 20 * log10(max(value, 1e-12))) }

/// A stereo sound made here; the right side is told from the left by its sign and level.
struct Sound: Sendable {
    var left: [Float]
    var right: [Float]
    var rate = 44_100.0
    var count: Int { left.count }

    init(left: [Float], rate: Double = 44_100) {
        self.left = left
        right = left.map { $0 * -0.5 }
        self.rate = rate
    }

    /// Low sines: smooth, so that any jump in what comes out stands out.
    static func tone(_ frequencies: [Double], amplitude: Double = 0.5, seconds: Double, rate: Double = 44_100, phase: Double = 0) -> Sound {
        let count = Int((seconds * rate).rounded())
        return Sound(left: (0..<count).map { i in
            let t = Double(i) / rate
            return Float(frequencies.enumerated().reduce(0.0) { $0 + sin(2 * .pi * $1.element * t + phase + Double($1.offset)) } * amplitude / Double(frequencies.count))
        }, rate: rate)
    }

    /// Something like music: many tones that never repeat, so that one moment is told from another.
    static func music(seed: UInt64, amplitude: Double = 0.5, seconds: Double, rate: Double = 44_100, top: Double = 900) -> Sound {
        var random = Random(seed: seed)
        var frequencies: [Double] = []
        for _ in 0..<14 { frequencies.append(60 + random.unit() * (top - 60)) }
        return tone(frequencies, amplitude: amplitude * 2.5, seconds: seconds, rate: rate, phase: random.unit() * 6)
    }

    /// Comes in and goes out over a few milliseconds, as songs do: what jumps is then never the song itself.
    var softened: Sound {
        var made = self
        let edge = Int(0.02 * rate)
        for i in 0..<min(edge, count / 2) {
            let gain = Float(0.5 - 0.5 * cos(.pi * Double(i) / Double(edge)))
            for j in [i, count - 1 - i] {
                made.left[j] *= gain
                made.right[j] *= gain
            }
        }
        return made
    }

    static func silence(_ count: Int) -> Sound { Sound(left: [Float](repeating: 0, count: count)) }

    func times(_ gain: Float) -> Sound {
        var made = self
        made.left = left.map { $0 * gain }
        made.right = right.map { $0 * gain }
        return made
    }

    static func + (a: Sound, b: Sound) -> Sound {
        var made = a
        made.left += b.left
        made.right += b.right
        return made
    }

    subscript(_ range: Range<Int>) -> Sound {
        var made = self
        made.left = Array(left[range])
        made.right = Array(right[range])
        return made
    }
}

struct Random {
    var state: UInt64
    init(seed: UInt64) { state = seed &* 0x9E37_79B9_7F4A_7C15 | 1 }
    mutating func next() -> UInt64 {
        state ^= state << 13
        state ^= state >> 7
        state ^= state << 17
        return state
    }
    mutating func unit() -> Double { Double(next() >> 11) / Double(1 << 53) }
}

/// A sound as a file: read in uneven pieces, now and then slowly, as from a disk.
final class SoundSource: EngineSource {
    let sound: Sound
    let sampleRate: Double
    let failsAt: Int?
    let slow: Double
    private var position = 0
    private var random = Random(seed: 7)

    init(_ sound: Sound, failsAt: Int? = nil, slow: Double = 0) {
        self.sound = sound
        sampleRate = sound.rate
        self.failsAt = failsAt
        self.slow = slow
    }

    struct Broken: Error {}

    func seek(to frame: Int) throws { position = min(max(0, frame), sound.count) }

    func read(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        if slow > 0 { Thread.sleep(forTimeInterval: slow) }
        if let failsAt, position >= failsAt { throw Broken() }
        let wanted = max(1, min(count, 700 + Int(random.next() % 3_000)))
        let got = min(wanted, sound.count - position)
        for i in 0..<got {
            left[i] = sound.left[position + i]
            right[i] = sound.right[position + i]
        }
        position += got
        return got
    }
}

func segment(_ name: String, _ sound: Sound, from: Double = 0, gain: Float = 1, offset: Double = 0, failsAt: Int? = nil,
             slow: Double = 0) -> EngineSegment {
    EngineSegment(file: URL(fileURLWithPath: "/" + name), open: { [SoundSource(sound, failsAt: failsAt, slow: slow)] },
                  from: from, gain: gain, offset: offset)
}

/// The largest second difference: a jump, a corner or a hole in a smooth sound shows here.
func roughness(_ x: [Float]) -> (value: Double, at: Int) {
    var worst = (value: 0.0, at: 0)
    guard x.count > 2 else { return worst }
    for i in 1..<(x.count - 1) {
        let bend = Double(abs(x[i + 1] - 2 * x[i] + x[i - 1]))
        if bend > worst.value { worst = (bend, i) }
    }
    return worst
}

func largestDifference(_ a: ArraySlice<Float>, _ b: ArraySlice<Float>) -> Double {
    zip(a, b).reduce(0.0) { max($0, Double(abs($1.0 - $1.1))) }
}

#if os(Linux)
// The equalizer's file, compiled here for its filters, has the names of its presets too.
extension String {
    init(localized text: String) { self = text }
}
#endif
