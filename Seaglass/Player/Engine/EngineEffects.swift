import Foundation
import Synchronization

/// What the listener adds to the songs on Seaglass's own engine: how much reverb and echo, 0 to 1, and the
/// echo's time. Set on the main thread, read by the audio thread.
final class EffectParameters: Sendable {
    static let shared = EffectParameters()

    private let reverbBits = Atomic<UInt32>(Float(0).bitPattern)
    private let echoBits = Atomic<UInt32>(Float(0).bitPattern)
    private let timeBits = Atomic<UInt32>(EffectParameters.usualEcho.bitPattern)
    /// The echo's time when a song's beat isn't known.
    static let usualEcho: Float = 0.36

    var reverb: Float { Float(bitPattern: reverbBits.load(ordering: .relaxed)) }
    var echo: Float { Float(bitPattern: echoBits.load(ordering: .relaxed)) }
    var echoTime: Float { Float(bitPattern: timeBits.load(ordering: .relaxed)) }

    func set(reverb: Float, echo: Float) {
        reverbBits.store(max(0, min(1, reverb)).bitPattern, ordering: .relaxed)
        echoBits.store(max(0, min(1, echo)).bitPattern, ordering: .relaxed)
    }

    func setEchoTime(_ seconds: Float) {
        timeBits.store(max(0.05, min(EngineEffects.longestEcho, seconds)).bitPattern, ordering: .relaxed)
    }

    /// The echo on the song's beat: three quarters of one, as records have it, or half of a slow one's.
    static func echoTime(beat: Double?) -> Float {
        guard let beat, beat.isFinite, beat > 0.2, beat < 2 else { return usualEcho }
        return Float([0.75, 0.5, 0.25].map { $0 * beat }.first { $0 <= Double(EngineEffects.longestEcho) * 0.9 } ?? 0.36)
    }

    /// Seconds what they add goes on for after the sound stops.
    var tail: Double { max(reverb > 0 ? 2.5 : 0, echo > 0 ? 2 : 0) }
}

/// Reverb and echo, on the audio thread: no allocation, no lock. With both at 0 the sound isn't touched at
/// all; turned on, moved and off they glide, so nothing is heard to start or stop. They sit before the
/// change of speed: an echo on the beat stays on it at any tempo.
///
/// The reverb is a hall: the sound, spread by a few all-pass filters, goes round eight delay lines that
/// feed each other, each round duller than the one before.
final class EngineEffects {
    static let longestEcho: Float = 0.8
    private static let lines = 8
    /// Their lengths (seconds), with no common measure: a hall has no note of its own.
    private static let lengths: [Double] = [0.0413, 0.0479, 0.0541, 0.0613, 0.0683, 0.0751, 0.0839, 0.0967]
    private static let spreads: [Double] = [0.0047, 0.0036, 0.0127, 0.0093]
    /// Seconds to a thousandth of its level, and before the first of it.
    private static let decay = 2.6, before = 0.022
    /// How loud all of it is against the song, at 1 (measured on noise in Tools/EngineCheck).
    private static let hall: Float = 0.42

    private let parameters: EffectParameters
    private(set) var rate = 0.0

    // Now, on their way to what is asked for.
    private var reverb: Float = 0
    private var echo: Float = 0
    private var isIdle = true
    /// Something may still be in the hall, or on the echo's tape.
    private var hallSounds = false
    private var echoSounds = false
    /// The song comes into each gradually: cut into in the middle, that cut would come back with it.
    private var intoHall: Float = 0
    private var intoEcho: Float = 0
    private var stepIn: Float = 0
    private var stepUp: Float = 0
    private var stepDown: Float = 0

    // The hall.
    private var hallMask = 0
    private var hallMemory: UnsafeMutablePointer<Float>?
    private let length = UnsafeMutablePointer<Int>.allocate(capacity: EngineEffects.lines)
    private let gain = UnsafeMutablePointer<Float>.allocate(capacity: EngineEffects.lines)
    private let dull = UnsafeMutablePointer<Float>.allocate(capacity: EngineEffects.lines)
    private let round = UnsafeMutablePointer<Float>.allocate(capacity: EngineEffects.lines)
    private let spread = UnsafeMutablePointer<Int>.allocate(capacity: 4)
    private var beforeLength = 0
    private var damping: Float = 0
    /// Four of the lines breathe, by a few frames: without it a long tail rings.
    private var swing = (sine: Float(0), cosine: Float(1))
    private var swingStep = (sine: Float(0), cosine: Float(1))
    private var swingReach: Float = 0
    private var lowLeft: Float = 0, lowRight: Float = 0
    private var lowStep: Float = 0

    // The echo: two lines, each going into the other.
    private var echoMask = 0
    private var echoMemory: UnsafeMutablePointer<Float>?
    private var echoLength = 0
    private var echoBefore = 0
    private var echoFade: Float = 1
    private var echoFadeStep: Float = 0
    private var echoDull: (Float, Float) = (0, 0)
    private var echoLow: (Float, Float) = (0, 0)
    private var echoDulling: Float = 0
    private var echoLowStep: Float = 0

    private var at = 0
    /// What holds the songs and what is added to them under full scale.
    private var held: Float = 1
    private var holding: Float = 0
    private var letting: Float = 0

    init(parameters: EffectParameters) {
        self.parameters = parameters
        length.initialize(repeating: 1, count: Self.lines)
        gain.initialize(repeating: 0, count: Self.lines)
        dull.initialize(repeating: 0, count: Self.lines)
        round.initialize(repeating: 0, count: Self.lines)
        spread.initialize(repeating: 1, count: 4)
    }

    deinit {
        hallMemory?.deallocate()
        echoMemory?.deallocate()
        length.deallocate()
        gain.deallocate()
        dull.deallocate()
        round.deallocate()
        spread.deallocate()
    }

    /// Only while no sound flows. At the same rate as before, what still sounds goes on.
    func prepare(rate: Double) {
        guard rate != self.rate, rate > 1_000 else { return }
        self.rate = rate
        hallMemory?.deallocate()
        echoMemory?.deallocate()
        func size(_ seconds: Double) -> Int {
            var size = 1 << 10
            while Double(size) < seconds * rate + 64 { size <<= 1 }
            return size
        }
        // Eight lines, four spreading filters and the two channels' wait.
        let hallSize = size(0.1)
        hallMask = hallSize - 1
        let hall = UnsafeMutablePointer<Float>.allocate(capacity: hallSize * (Self.lines + 6))
        hall.initialize(repeating: 0, count: hallSize * (Self.lines + 6))
        hallMemory = hall
        let echoSize = size(Double(Self.longestEcho))
        echoMask = echoSize - 1
        let echo = UnsafeMutablePointer<Float>.allocate(capacity: echoSize * 2)
        echo.initialize(repeating: 0, count: echoSize * 2)
        echoMemory = echo
        for i in 0..<Self.lines {
            length[i] = Int((Self.lengths[i] * rate).rounded())
            gain[i] = Float(pow(10, -3 * Self.lengths[i] / Self.decay))
        }
        for i in 0..<4 { spread[i] = Int((Self.spreads[i] * rate).rounded()) }
        beforeLength = Int((Self.before * rate).rounded())
        func pole(_ frequency: Double) -> Float { Float(exp(-2 * .pi * frequency / rate)) }
        damping = pole(6_500)
        lowStep = 1 - pole(140)
        echoDulling = pole(4_200)
        echoLowStep = 1 - pole(160)
        let turn = 2 * Double.pi * 0.43 / rate
        swingStep = (Float(sin(turn)), Float(cos(turn)))
        swingReach = Float(0.00018 * rate)
        stepIn = Float(1 / (0.05 * rate))
        stepUp = Float(1 / (0.12 * rate))
        stepDown = Float(1 / (0.3 * rate))
        echoFadeStep = Float(1 / (0.08 * rate))
        holding = 1 - pole(500)
        letting = 1 - pole(1.6)
        emptyHall()
        emptyEcho()
        reverb = 0
        self.echo = 0
        held = 1
        isIdle = true
    }

    /// Nothing of what was heard before is left: turned on again, each starts from silence.
    private func emptyHall() {
        hallMemory?.update(repeating: 0, count: (hallMask + 1) * (Self.lines + 6))
        dull.update(repeating: 0, count: Self.lines)
        (lowLeft, lowRight) = (0, 0)
        intoHall = 0
        hallSounds = false
    }

    private func emptyEcho() {
        echoMemory?.update(repeating: 0, count: (echoMask + 1) * 2)
        echoDull = (0, 0)
        echoLow = (0, 0)
        echoFade = 1
        intoEcho = 0
        echoSounds = false
    }

    /// Whether they do anything to the next frames.
    var sounds: Bool { !isIdle || parameters.reverb > 0 || parameters.echo > 0 }

    func process(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, frames: Int) {
        guard let hall = hallMemory, let trace = echoMemory else { return }
        let reverbTarget = parameters.reverb, echoTarget = parameters.echo
        if isIdle {
            guard reverbTarget > 0 || echoTarget > 0 else { return }
            isIdle = false
            echoLength = Int(parameters.echoTime * Float(rate))
        }
        if echoFade >= 1 {
            // Another beat: from one time to the other, never through the times between, which would bend it.
            let wanted = min(echoMask - 8, max(8, Int(parameters.echoTime * Float(rate))))
            if abs(wanted - echoLength) > 2 {
                echoBefore = echoLength
                echoLength = wanted
                echoFade = 0
            }
        }
        if reverbTarget > 0 { hallSounds = true }
        if echoTarget > 0 { echoSounds = true }
        // It keeps its size however long it goes on.
        let size = 1 / (swing.sine * swing.sine + swing.cosine * swing.cosine).squareRoot()
        swing = (swing.sine * size, swing.cosine * size)
        let hallSize = hallMask + 1, waitLeft = hall + Self.lines * hallSize, waitRight = waitLeft + hallSize
        let trails = waitRight + hallSize
        let traceRight = trace + echoMask + 1
        let adds = hallSounds || echoSounds
        for i in 0..<frames {
            reverb = reverb < reverbTarget ? min(reverbTarget, reverb + stepUp) : max(reverbTarget, reverb - stepDown)
            echo = echo < echoTarget ? min(echoTarget, echo + stepUp) : max(echoTarget, echo - stepDown)
            let l = left[i], r = right[i]
            var addedLeft: Float = 0, addedRight: Float = 0

            if echoSounds {
                var tapLeft = trace[(at - echoLength) & echoMask], tapRight = traceRight[(at - echoLength) & echoMask]
                if echoFade < 1 {
                    echoFade = min(1, echoFade + echoFadeStep)
                    tapLeft = tapLeft * echoFade + trace[(at - echoBefore) & echoMask] * (1 - echoFade)
                    tapRight = tapRight * echoFade + traceRight[(at - echoBefore) & echoMask] * (1 - echoFade)
                }
                // Each time round duller and thinner, as from a tape: behind the song, not over it.
                let back = 0.28 + 0.3 * echo
                intoEcho = min(1, intoEcho + stepIn)
                let intoLeft = 0.5 * (l + r) * intoEcho + tapRight * back, intoRight = 0.25 * (r - l) * intoEcho + tapLeft * back
                echoDull.0 = settled(intoLeft + (echoDull.0 - intoLeft) * echoDulling)
                echoDull.1 = settled(intoRight + (echoDull.1 - intoRight) * echoDulling)
                echoLow.0 = settled(echoLow.0 + (echoDull.0 - echoLow.0) * echoLowStep)
                echoLow.1 = settled(echoLow.1 + (echoDull.1 - echoLow.1) * echoLowStep)
                trace[at & echoMask] = echoDull.0 - echoLow.0
                traceRight[at & echoMask] = echoDull.1 - echoLow.1
                let level = 0.62 * echo
                addedLeft += (tapLeft * 0.85 + tapRight * 0.15) * level
                addedRight += (tapRight * 0.85 + tapLeft * 0.15) * level
            }

            if hallSounds {
                // What goes in: the song and its echoes, without the bass, a moment late.
                intoHall = min(1, intoHall + stepIn)
                let sentLeft = (l + addedLeft * 0.5) * intoHall, sentRight = (r + addedRight * 0.5) * intoHall
                lowLeft = settled(lowLeft + (sentLeft - lowLeft) * lowStep)
                lowRight = settled(lowRight + (sentRight - lowRight) * lowStep)
                waitLeft[at & hallMask] = sentLeft - lowLeft
                waitRight[at & hallMask] = sentRight - lowRight
                var inLeft = waitLeft[(at - beforeLength) & hallMask], inRight = waitRight[(at - beforeLength) & hallMask]
                inLeft = spreading(inLeft, trails, spread[0])
                inRight = spreading(inRight, trails + hallSize, spread[1])
                inLeft = spreading(inLeft, trails + 2 * hallSize, spread[2])
                inRight = spreading(inRight, trails + 3 * hallSize, spread[3])

                swing = (swing.sine * swingStep.cosine + swing.cosine * swingStep.sine,
                         swing.cosine * swingStep.cosine - swing.sine * swingStep.sine)
                var sum: Float = 0
                for k in 0..<Self.lines {
                    let line = hall + k * hallSize
                    var out: Float
                    if k & 1 == 0 {
                        let moved = (k & 2 == 0 ? swing.sine : swing.cosine) * (k & 4 == 0 ? swingReach : -swingReach) + swingReach + 1
                        let whole = Int(moved), part = moved - Float(whole)
                        let near = line[(at - length[k] + whole) & hallMask], far = line[(at - length[k] + whole + 1) & hallMask]
                        out = near + (far - near) * part
                    } else {
                        out = line[(at - length[k]) & hallMask]
                    }
                    out *= gain[k]
                    dull[k] = settled(out + (dull[k] - out) * damping)
                    round[k] = dull[k]
                    sum += dull[k]
                }
                let shared = sum * (2 / Float(Self.lines))
                for k in 0..<Self.lines {
                    hall[k * hallSize + (at & hallMask)] = round[k] - shared + (k & 1 == 0 ? inLeft : inRight) * 0.5
                }
                let level = Self.hall * 2 * reverb
                addedLeft += (round[0] - round[2] + round[4] - round[6] + 0.4 * (round[1] - round[5])) * level
                addedRight += (round[1] - round[3] + round[5] - round[7] + 0.4 * (round[2] - round[6])) * level
            }

            // About as loud as the song alone: it makes room for what is added.
            let room = 1 / (1 + 0.45 * reverb * reverb + 0.2 * echo * echo).squareRoot()
            var outLeft = (l + addedLeft) * room, outRight = (r + addedRight) * room
            // Peaks are held under full scale, from well below it: the level gives way, it doesn't bend. A song
            // may be at full scale by itself: that is left to it once nothing is added.
            let peak = max(abs(outLeft), abs(outRight))
            let wanted = peak > 0.7 && adds ? (0.7 + 0.27 * tanhf((peak - 0.7) / 0.27)) / peak : 1
            // The last of the way back in even steps: the ones a share of what is left makes end up too small
            // to count.
            held = wanted < held ? held + (wanted - held) * holding : min(wanted, held + max((wanted - held) * letting, 1e-6))
            outLeft *= held
            outRight *= held
            left[i] = adds ? rounded(outLeft) : outLeft
            right[i] = adds ? rounded(outRight) : outRight
            at &+= 1
        }
        if hallSounds, reverb == 0, reverbTarget == 0 { emptyHall() }
        if echoSounds, echo == 0, echoTarget == 0 { emptyEcho() }
        // Off, and the song as it is again.
        if !hallSounds, !echoSounds, held == 1 { isIdle = true }
    }

    /// An all-pass filter: every note as loud as before, over a few milliseconds.
    @inline(__always)
    private func spreading(_ x: Float, _ memory: UnsafeMutablePointer<Float>, _ length: Int) -> Float {
        let old = memory[(at - length) & hallMask]
        let new = settled(x + 0.62 * old)
        memory[at & hallMask] = new
        return old - 0.62 * new
    }

    /// Too small to be anything: numbers that small are slow to work with.
    @inline(__always)
    private func settled(_ x: Float) -> Float { abs(x) < 1e-15 ? 0 : x }

    /// The last hundredths before full scale rounded off, for the first instants of a peak.
    @inline(__always)
    private func rounded(_ x: Float) -> Float {
        let size = abs(x)
        guard size > 0.985 else { return x }
        let bent = 0.985 + 0.015 * tanhf((size - 0.985) / 0.015)
        return x < 0 ? -bent : bent
    }
}
