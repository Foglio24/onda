import Foundation

/// "Audio spaziale Seaglass": a stereo song remixed on five channels (centre, front left and right,
/// rear left and right), so the system's spatial audio places it around the listener (head tracked
/// on AirPods) as it does a multichannel mix. Not Dolby Atmos, which is Dolby's licensed format, and
/// not a studio's multichannel mix: the songs are stereo, and this spreads them out.
///
/// It starts from the karaoke's separation (see `StemSeparator`): the voice goes to the centre, mostly,
/// with its stereo width kept in front; the instruments stay in front as they were; the rears get the
/// mix's ambience (what differs between left and right: reverb, room, wide pads), above the bass and
/// below the top treble, a little late and decorrelated so it surrounds rather than echoes, with a
/// touch of the instruments' middle at low level so a narrow mix isn't empty behind. `width` (0...1)
/// sets how much goes to the centre and the rears. Every sample stays within full scale.
///
/// A song that isn't separated can go through as instruments alone: it stays in front as it is, with its
/// ambience behind.
struct SpatialUpmixer {
    /// The channels, in the order of the MPEG 5.0 "D" layout.
    static let channelCount = 5
    static let center = 0, left = 1, right = 2, leftSurround = 3, rightSurround = 4

    /// The voice's middle in the centre and in front, the ambience and the instruments' middle behind.
    private var gains: SIMD4<Double>
    /// Where they are going, and how fast (`setWidth`).
    private var aim: SIMD4<Double>
    private let glide: Double
    private let highPass: Biquad, lowPass: Biquad, directLowPass: Biquad
    private var highPassMemory = (0.0, 0.0), lowPassMemory = (0.0, 0.0), directMemory = (0.0, 0.0)
    private var leftDelay: Delay, rightDelay: Delay, directDelay: Delay
    private var leftDiffusers: (Allpass, Allpass), rightDiffusers: (Allpass, Allpass)

    private static func gains(width: Float) -> SIMD4<Double> {
        let width = Double(max(0, min(1, width)))
        // The share of the voice's middle that goes to the centre; the rest stays in front, with the
        // power kept (centre and front together carry what the two fronts carried).
        let share = 0.75 + 0.2 * width
        return [share * 2.0.squareRoot() * 0.85, (1 - share * share).squareRoot(), 1.1 * width, 0.3 * width]
    }

    /// Another width, moved to in a tenth of a second or so.
    mutating func setWidth(_ width: Float) { aim = Self.gains(width: width) }

    init(sampleRate: Double, width: Float) {
        gains = Self.gains(width: width)
        aim = gains
        glide = 1 - exp(-1 / (0.03 * sampleRate))
        highPass = .highPass(frequency: 120, sampleRate: sampleRate)
        lowPass = .lowPass(frequency: 9_000, sampleRate: sampleRate)
        directLowPass = .lowPass(frequency: 4_000, sampleRate: sampleRate)
        leftDelay = Delay(length: Int(0.010 * sampleRate))
        rightDelay = Delay(length: Int(0.013 * sampleRate))
        directDelay = Delay(length: Int(0.020 * sampleRate))
        // Different lengths on each side, prime numbers of samples at 44.1 kHz: the two rears don't
        // correlate, so the ambience comes from around rather than from a point behind.
        let scale = sampleRate / 44_100
        func length(_ samples: Double) -> Int { max(1, Int((samples * scale).rounded())) }
        leftDiffusers = (Allpass(length: length(347)), Allpass(length: length(113)))
        rightDiffusers = (Allpass(length: length(293)), Allpass(length: length(151)))
    }

    /// Remixes `count` frames of the two stems into the five channels (`output[channel][frame]`).
    mutating func process(vocals: (UnsafePointer<Float>, UnsafePointer<Float>),
                          instrumental: (UnsafePointer<Float>, UnsafePointer<Float>),
                          count: Int, output: UnsafePointer<UnsafeMutablePointer<Float>>) {
        // The filters' memory in locals for the loop, written back after it.
        var (highPass1, highPass2) = highPassMemory, (lowPass1, lowPass2) = lowPassMemory
        var (direct1, direct2) = directMemory
        var gains = gains
        let moves = gains != aim
        defer {
            highPassMemory = (highPass1, highPass2)
            lowPassMemory = (lowPass1, lowPass2)
            directMemory = (direct1, direct2)
            let left = aim - gains
            self.gains = (left * left).sum() < 1e-10 ? aim : gains
        }
        for frame in 0..<count {
            if moves { gains += (aim - gains) * glide }
            let voiceLeft = Double(vocals.0[frame]), voiceRight = Double(vocals.1[frame])
            let left = Double(instrumental.0[frame]), right = Double(instrumental.1[frame])
            let voiceMiddle = (voiceLeft + voiceRight) / 2, voiceSide = (voiceLeft - voiceRight) / 2
            let middle = (left + right) / 2, side = (left - right) / 2

            var ambience = highPass.run(side + 0.6 * voiceSide, &highPass1, &highPass2)
            ambience = lowPass.run(ambience, &lowPass1, &lowPass2)
            let filtered = directLowPass.run(middle, &direct1, &direct2)
            let room = directDelay.run(filtered) * gains[3]
            var rearLeft = leftDelay.run(ambience + room)
            rearLeft = leftDiffusers.0.run(rearLeft)
            rearLeft = leftDiffusers.1.run(rearLeft)
            var rearRight = rightDelay.run(-ambience + room)
            rearRight = rightDiffusers.0.run(rearRight)
            rearRight = rightDiffusers.1.run(rearRight)

            output[Self.center][frame] = softClip(Float(gains[0] * voiceMiddle))
            output[Self.left][frame] = softClip(Float(left + gains[1] * voiceMiddle + voiceSide))
            output[Self.right][frame] = softClip(Float(right + gains[1] * voiceMiddle - voiceSide))
            output[Self.leftSurround][frame] = softClip(Float(gains[2] * rearLeft))
            output[Self.rightSurround][frame] = softClip(Float(gains[2] * rearRight))
        }
    }

    /// A fixed delay, its memory allocated once.
    struct Delay {
        private var buffer: [Double]
        private var index = 0

        init(length: Int) { buffer = Array(repeating: 0, count: max(1, length) + 1) }

        @inline(__always)
        mutating func run(_ x: Double) -> Double {
            buffer[index] = x
            let read = (index + 1) % buffer.count
            index = read
            return buffer[read]
        }
    }

    /// Schroeder's all-pass: every frequency at the same level, the phase scattered.
    struct Allpass {
        private var buffer: [Double]
        private var index = 0
        private let gain = 0.5

        init(length: Int) { buffer = Array(repeating: 0, count: max(1, length)) }

        @inline(__always)
        mutating func run(_ x: Double) -> Double {
            let delayed = buffer[index]
            let v = x + gain * delayed
            buffer[index] = v
            index = (index + 1) % buffer.count
            return delayed - gain * v
        }
    }
}
