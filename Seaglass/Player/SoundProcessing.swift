import Foundation
import os
#if canImport(CoreAudio)
import CoreAudio // UnsafeMutableAudioBufferListPointer: AVFoundation brings it on iOS, not on a Mac
#endif
import AVFoundation

/// "Loudness dinamica": quiet music sounds thin, as the ear hears less bass and treble at a low level
/// than at a high one (the equal-loudness contours). The lower the device's volume, the more the bass
/// (a shelf at 120 Hz, up to 10 dB) and a little the treble (8 kHz, up to 4 dB) are brought up against
/// the middle; at full volume nothing changes. The whole is lowered by the larger lift, so nothing clips.
enum LoudnessCompensation {
    static let bassFrequency = 120.0
    static let trebleFrequency = 8_000.0

    /// How much quieter than full volume the device plays, in decibels, from its volume (0...1): iOS's
    /// volume steps are roughly logarithmic, about 30 dB from full to a tenth.
    static func attenuation(volume: Float) -> Double {
        let level = Double(max(0.02, min(1, volume)))
        return max(0, min(40, -30 * log10(level)))
    }

    /// The bass and treble lifts for a volume, in decibels.
    static func gains(volume: Float) -> (bass: Double, treble: Double) {
        let attenuation = attenuation(volume: volume)
        return (min(10, attenuation / 3), min(4, attenuation / 8))
    }
}

/// "Crossfeed per cuffie": a record mixed for loudspeakers puts some instruments in one ear only on
/// headphones, which tires on long listening. As from loudspeakers, each ear also gets the other
/// channel, low and a little late: Bauer's stereophonic-to-binaural crossfeed as libbs2b does it
/// (700 Hz, 4.5 dB), the direct path lifted a little in the treble so a centred sound stays about
/// the same. Only on two channels.
struct Crossfeed {
    private let a0Low: Double, b1Low: Double
    private let a0High: Double, a1High: Double, b1High: Double
    private let gain: Double
    private var low = (0.0, 0.0), high = (0.0, 0.0), previous = (0.0, 0.0)

    init(sampleRate: Double, cutoff: Double = 700, feed: Double = 4.5) {
        let lowGainDB = feed * -5 / 6 - 3, highGainDB = feed / 6 - 3
        let lowGain = pow(10, lowGainDB / 20), highGain = 1 - pow(10, highGainDB / 20)
        let highCutoff = cutoff * pow(2, (lowGainDB - 20 * log10(highGain)) / 12)
        var x = exp(-2 * .pi * cutoff / sampleRate)
        a0Low = lowGain * (1 - x)
        b1Low = x
        x = exp(-2 * .pi * highCutoff / sampleRate)
        a0High = 1 - highGain * (1 - x)
        a1High = -x
        b1High = x
        gain = 1 / (1 - highGain + lowGain)
    }

    mutating func reset() {
        low = (0, 0)
        high = (0, 0)
        previous = (0, 0)
    }

    /// One frame: the left and right samples crossfed.
    @inline(__always)
    mutating func run(_ left: Double, _ right: Double) -> (Double, Double) {
        low.0 = a0Low * left + b1Low * low.0
        low.1 = a0Low * right + b1Low * low.1
        high.0 = a0High * left + a1High * previous.0 + b1High * high.0
        high.1 = a0High * right + a1High * previous.1 + b1High * high.1
        previous = (left, right)
        return ((high.0 + low.1) * gain, (high.1 + low.0) * gain)
    }
}

/// A compressor on the level of all channels together (so the image doesn't shift): over a threshold
/// the level rises slower, with a soft knee, and the whole is raised. It reacts within a few
/// milliseconds; the peaks it can't catch in time are rounded by `softClip`.
struct Compressor {
    /// Over `threshold` (dBFS, as a sine's RMS) the level rises `1/ratio` as fast, with a knee `knee`
    /// dB wide; the whole is raised `makeup` dB, and a reduction is let go over `release` seconds.
    struct Curve: Sendable {
        let threshold: Double, ratio: Double, knee: Double, makeup: Double, release: Double
    }

    /// "Modalità notte": the quiet passages come up and the loud ones down, so a film-like song or a
    /// dynamic record can be heard at a low volume without the loud parts startling. 4:1 over -30 dBFS,
    /// raised 10 dB, let go over a quarter of a second.
    static let night = Curve(threshold: -30, ratio: 4, knee: 8, makeup: 10, release: 0.25)
    /// "Rumore della strada" in "Modalità auto": gentler, so the quiet passages stay over the noise of
    /// the road without the music sounding squeezed. 2:1 over -30 dBFS, raised 8 dB, let go more slowly
    /// (0.4 s) so it doesn't pump.
    static let road = Curve(threshold: -30, ratio: 2, knee: 10, makeup: 8, release: 0.4)

    let curve: Curve
    private let attack: Double, release: Double, fall: Double
    private var power = 0.0
    /// The gain reduction now, in decibels (0 or less).
    private(set) var reduction = 0.0

    init(_ curve: Curve, sampleRate: Double) {
        self.curve = curve
        attack = exp(-1 / (0.003 * sampleRate))
        release = exp(-1 / (curve.release * sampleRate))
        fall = exp(-1 / (0.02 * sampleRate))
    }

    mutating func reset() {
        power = 0
        reduction = 0
    }

    /// The static curve: how much a level (dBFS, as a sine's RMS) is turned down, in decibels.
    func reduction(at level: Double) -> Double {
        let over = level - curve.threshold, knee = curve.knee, slope = 1 / curve.ratio - 1
        if 2 * over < -knee { return 0 }
        if 2 * abs(over) <= knee { return slope * (over + knee / 2) * (over + knee / 2) / (2 * knee) }
        return slope * over
    }

    /// The gain for one frame, from its loudest channel's square.
    @inline(__always)
    mutating func gain(peakSquare: Double) -> Double {
        // Rises at once, falls over 20 ms: a sudden loud passage is seen in time.
        power = peakSquare > power ? peakSquare : fall * power + (1 - fall) * peakSquare
        // A sine's peak power is 3 dB over its RMS level, which the curve is drawn for.
        let target = reduction(at: 10 * log10(power + 1e-12) - 3)
        let coefficient = target < reduction ? attack : release
        reduction = coefficient * reduction + (1 - coefficient) * target
        return pow(10, (reduction + curve.makeup) / 20)
    }
}

/// "Restauro alti": an AAC stream at 128 kbps (YouTube's usual one) has nothing above about 16 kHz,
/// cut by the encoder; the air and shine of cymbals and voices go with it. When the octave above
/// 18.5 kHz is empty while the one under it isn't, that cut is there: the top octave is made again from
/// the one below (8-10.5 kHz, rectified, which doubles its frequencies, then kept above 16 kHz) and
/// added at about 9 dB under the 10-15 kHz band, following its level. Streams with their whole band
/// (Opus, AAC 256) are left as they are. Detection and level move over a second, per channel group.
struct TrebleRestorer {
    /// Filters per channel: the source band (2), the new octave (3), the band under the cut (4) and
    /// the octave over it (4).
    static let sectionCount = 13
    /// -9 dB and -32 dB as power ratios (literals, so the audio thread never runs an initializer).
    private static let relative = 0.125_892_541, cutRatio = 0.000_630_957_344

    private let slow: Double, fadeTime: Double
    private var middle = 0.0, made = 0.0, top = 0.0
    /// How much of the new octave goes in (0...1), and its level against the source.
    private(set) var amount = 0.0
    private(set) var level = 0.0

    /// Below 40 kHz there is no octave to restore.
    static func isAvailable(sampleRate: Double) -> Bool { sampleRate >= 40_000 }

    init(sampleRate: Double) {
        slow = 0.3 * sampleRate
        fadeTime = 1.0 * sampleRate
    }

    /// Writes the `sectionCount` filters into `sections`: the source band (0-1), the new octave
    /// (2-4), the band under the cut (5-8) and the octave over it (9-12).
    static func design(sampleRate: Double, into sections: UnsafeMutablePointer<Biquad>) {
        func hp(_ frequency: Double) -> Biquad { .highPass(frequency: frequency, sampleRate: sampleRate) }
        func lp(_ frequency: Double) -> Biquad { .lowPass(frequency: frequency, sampleRate: sampleRate) }
        sections[0] = hp(8_000)
        sections[1] = lp(10_500)
        sections[2] = hp(16_000)
        sections[3] = hp(16_000)
        sections[4] = lp(19_500)
        sections[5] = hp(10_000)
        sections[6] = hp(10_000)
        sections[7] = lp(15_000)
        sections[8] = lp(15_000)
        for index in 9...12 { sections[index] = hp(18_500) }
    }

    mutating func reset() {
        middle = 0
        made = 0
        top = 0
        amount = 0
        level = 0
    }

    /// After a block: its mean squares (the band under the cut, the new octave, the octave over the
    /// cut) over `frames` frames move the detection and the level on.
    mutating func update(middle blockMiddle: Double, made blockMade: Double, top blockTop: Double, frames: Int) {
        guard frames > 0 else { return }
        let k = exp(-Double(frames) / slow)
        middle = k * middle + (1 - k) * blockMiddle
        made = k * made + (1 - k) * blockMade
        top = k * top + (1 - k) * blockTop
        // Silence or a song without treble says nothing about a cut: the last verdict holds.
        if middle > 1e-9 {
            let missing = top < middle * Self.cutRatio ? 1.0 : 0.0
            let f = exp(-Double(frames) / fadeTime)
            amount = f * amount + (1 - f) * missing
        }
        let wanted = made > 1e-14 ? min(4, (middle * Self.relative / made).squareRoot()) : 0
        level = k * level + (1 - k) * wanted
    }
}

/// Keeps a sample within full scale: untouched up to 0.9, then bent smoothly towards 1, so a peak
/// the crossfeed or a lift pushes over is rounded instead of cut.
@inline(__always)
func softClip(_ x: Float) -> Float {
    let magnitude = abs(x)
    guard magnitude > 0.9 else { return x }
    let bent = 0.9 + 0.1 * Float(tanh(Double(magnitude - 0.9) / 0.1))
    return x < 0 ? -bent : bent
}

/// What the audio taps read for Seaglass's own sound (see `SoundProcessor`): written on the main
/// thread, read on the audio thread without waiting.
final class SoundParameters: @unchecked Sendable {
    struct Snapshot: Sendable, Equatable {
        var loudness = false
        var volume: Float = 1
        var crossfeed = false
        /// Headphones without the system's spatial audio (which places the sound itself).
        var plainHeadphones = false
        var nightMode = false
        var restoreTreble = false
        var headphoneCorrection = false
        /// The connected headphones' correction (`flat` with none, or none recognized).
        var correction = HeadphoneCurve.flat
        /// "Modalità auto", switched on; it applies while `inCar`.
        var carMode = false
        /// Playing in a car: CarPlay, or a Bluetooth device taken for one.
        var inCar = false
        var carSeat = CarSeat.left
        var roadNoise = true

        var crossfeedActive: Bool { crossfeed && plainHeadphones }
        /// Not in the car: the car's own volume knob sets the level there, which the device doesn't know.
        var loudnessActive: Bool { loudness && !carActive && LoudnessCompensation.attenuation(volume: volume) >= 0.5 }
        var correctionActive: Bool { headphoneCorrection && correction.count > 0 }
        var carActive: Bool { carMode && inCar }
        /// "Rumore della strada"; "Modalità notte", stronger, takes its place when both are on.
        var roadNoiseActive: Bool { carActive && roadNoise && !nightMode }
        /// Switched on in Settings, whatever the route: a song then gets the processing.
        var anySwitchedOn: Bool { loudness || crossfeed || nightMode || restoreTreble || headphoneCorrection || carMode }

        /// The switches of `saved`, the rest (route, volume, correction) kept.
        mutating func takeSwitches(from saved: Snapshot) {
            loudness = saved.loudness
            crossfeed = saved.crossfeed
            nightMode = saved.nightMode
            restoreTreble = saved.restoreTreble
            headphoneCorrection = saved.headphoneCorrection
            carMode = saved.carMode
            carSeat = saved.carSeat
            roadNoise = saved.roadNoise
        }
    }

    static let shared = SoundParameters()

    private let lock = OSAllocatedUnfairLock(initialState: SoundParameters.saved())

    private init() {}

    /// The switches as Settings saved them (read before taking the lock, which the audio thread wants).
    static func saved() -> Snapshot {
        let defaults = UserDefaults.standard
        var state = Snapshot()
        state.loudness = defaults.bool(forKey: Preferences.loudnessCompensation)
        state.crossfeed = defaults.bool(forKey: Preferences.crossfeed)
        state.nightMode = defaults.bool(forKey: Preferences.nightMode)
        state.restoreTreble = defaults.bool(forKey: Preferences.restoreTreble)
        state.headphoneCorrection = defaults.bool(forKey: Preferences.headphoneCorrection)
        state.carMode = defaults.bool(forKey: Preferences.carMode)
        state.carSeat = (defaults.object(forKey: Preferences.carSeat) as? Int).flatMap(CarSeat.init(rawValue:)) ?? .standard
        state.roadNoise = defaults.object(forKey: Preferences.roadNoise) as? Bool ?? true
        return state
    }

    /// Whether a song needs the audio processing for them (switched on; the volume and the route may
    /// change while it plays).
    var needsProcessing: Bool { lock.withLock { $0.anySwitchedOn } }

    func update(_ change: (inout Snapshot) -> Void) {
        lock.withLock { change(&$0) }
    }

    func snapshotIfAvailable() -> Snapshot? {
        lock.withLockIfAvailable { $0 }
    }
}

/// Runs Seaglass's own sound on one track's audio, after the equalizer, inside the player's audio
/// processing: "Restauro alti", "Modalità notte" (or the road's compression in "Modalità auto"),
/// Loudness dinamica, "Correzione cuffie", then where the sound sits (the crossfeed on headphones, the
/// driver's seat in the car), in that order: what the song lacks first, then its dynamics, then the
/// tone for the volume and the headphones. Nothing here waits or allocates while audio flows: all
/// memory is made in `init`.
final class SoundProcessor {
    private static let maxChannels = 8
    /// Frames handled at once by the stages that look at all channels together.
    private static let blockLength = 4_096
    /// "Modalità auto" leaves 1 dB under full scale (as a literal, so the audio thread runs no
    /// initializer): the car's Bluetooth compresses the sound again, and a loud master's peaks would
    /// distort when the car decodes it.
    private static let headroom: Float = 0.891_250_938
    /// The car's alignment: room for the delay at any sample rate (0.0014 s is 269 frames at 192 kHz).
    private static let delayCapacity = 512
    private let parameters: SoundParameters
    private var snapshot = SoundParameters.Snapshot()
    private var sampleRate = 44_100.0
    private var isFloat = false

    // Loudness dinamica: two shelves; two values of filter memory per shelf and channel.
    private var bass = Biquad.identity, treble = Biquad.identity
    private var preamp: Double = 1
    private let memory = UnsafeMutablePointer<Double>.allocate(capacity: 8 * 4)
    private var designedVolume: Float = -1

    // Correzione cuffie: up to 16 sections, the same on every channel.
    private let correctionSections = UnsafeMutablePointer<Biquad>.allocate(capacity: HeadphoneCurve.capacity)
    private let correctionMemory = UnsafeMutablePointer<Double>.allocate(capacity: 8 * HeadphoneCurve.capacity * 2)
    private var correctionCount = 0
    private var correctionGain: Double = 1
    private var designedCorrection = HeadphoneCurve.flat

    // Modalità notte and the road's compression: one gain per frame, worked out over all channels first.
    private var night = Compressor(Compressor.night, sampleRate: 44_100)
    private var road = Compressor(Compressor.road, sampleRate: 44_100)
    private let frameGains = UnsafeMutablePointer<Double>.allocate(capacity: 4_096)

    // Posto di guida: a delay line per channel; a change of delay crossfades between the two readings.
    private let delayLine = UnsafeMutablePointer<Float>.allocate(capacity: 2 * 512)
    private var delayWrite = 0
    private var seatDelay = 0
    private var delays = (0, 0), previousDelays = (0, 0)
    private var delayFade = 1.0, delayFadeStep = 1.0
    private var alignmentIdle = true
    /// The car's headroom as applied at the end of the last block: it ramps in and out, so the car mode
    /// coming or going doesn't step the level.
    private var headroomGain: Float = 1

    // Restauro alti: the filters' memory per channel, and the new octave's level, ramped per block.
    private var restorer = TrebleRestorer(sampleRate: 44_100)
    private let restorerSections = UnsafeMutablePointer<Biquad>.allocate(capacity: TrebleRestorer.sectionCount)
    private let restorerMemory = UnsafeMutablePointer<Double>.allocate(capacity: 8 * TrebleRestorer.sectionCount * 2)
    private var restoreApplied = 0.0

    private var crossfeed = Crossfeed(sampleRate: 44_100)

    init(parameters: SoundParameters) {
        self.parameters = parameters
        memory.initialize(repeating: 0, count: Self.maxChannels * 4)
        correctionSections.initialize(repeating: .identity, count: HeadphoneCurve.capacity)
        correctionMemory.initialize(repeating: 0, count: Self.maxChannels * HeadphoneCurve.capacity * 2)
        frameGains.initialize(repeating: 1, count: Self.blockLength)
        restorerSections.initialize(repeating: .identity, count: TrebleRestorer.sectionCount)
        restorerMemory.initialize(repeating: 0, count: Self.maxChannels * TrebleRestorer.sectionCount * 2)
        delayLine.initialize(repeating: 0, count: 2 * Self.delayCapacity)
    }

    deinit {
        memory.deallocate()
        correctionSections.deallocate()
        correctionMemory.deallocate()
        frameGains.deallocate()
        restorerSections.deallocate()
        restorerMemory.deallocate()
        delayLine.deallocate()
    }

    /// Called before audio flows (not on the audio thread's hot path): the filters for the format.
    func prepare(format: AudioStreamBasicDescription) {
        isFloat = format.mFormatID == kAudioFormatLinearPCM
            && format.mFormatFlags & kAudioFormatFlagIsFloat != 0 && format.mBitsPerChannel == 32
        sampleRate = format.mSampleRate > 0 ? format.mSampleRate : 44_100
        crossfeed = Crossfeed(sampleRate: sampleRate)
        designedVolume = -1
        memory.update(repeating: 0, count: Self.maxChannels * 4)
        designedCorrection = .flat
        correctionCount = 0
        correctionMemory.update(repeating: 0, count: Self.maxChannels * HeadphoneCurve.capacity * 2)
        night = Compressor(Compressor.night, sampleRate: sampleRate)
        road = Compressor(Compressor.road, sampleRate: sampleRate)
        seatDelay = min(Self.delayCapacity - 1, Int((CarSeat.delay * sampleRate).rounded()))
        delayFadeStep = 1 / (0.05 * sampleRate)
        resetAlignment()
        headroomGain = 1
        restorer = TrebleRestorer(sampleRate: sampleRate)
        TrebleRestorer.design(sampleRate: sampleRate, into: restorerSections)
        restorerMemory.update(repeating: 0, count: Self.maxChannels * TrebleRestorer.sectionCount * 2)
        restoreApplied = 0
    }

    func process(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        guard isFloat else { return }
        if let current = parameters.snapshotIfAvailable() {
            if current.crossfeedActive && !snapshot.crossfeedActive { crossfeed.reset() }
            if current.loudnessActive && !snapshot.loudnessActive { memory.update(repeating: 0, count: Self.maxChannels * 4) }
            if current.nightMode && !snapshot.nightMode { night.reset() }
            if current.roadNoiseActive && !snapshot.roadNoiseActive { road.reset() }
            if current.restoreTreble && !snapshot.restoreTreble {
                restorer.reset()
                restoreApplied = 0
                restorerMemory.update(repeating: 0, count: Self.maxChannels * TrebleRestorer.sectionCount * 2)
            }
            snapshot = current
        }
        let restoring = snapshot.restoreTreble && TrebleRestorer.isAvailable(sampleRate: sampleRate)
        if restoring { restoreTreble(buffers, frames: frames) }
        let car = snapshot.carActive
        if snapshot.nightMode {
            compress(buffers, frames: frames, road: false)
        } else if snapshot.roadNoiseActive {
            compress(buffers, frames: frames, road: true)
        }
        if snapshot.loudnessActive {
            if snapshot.volume != designedVolume { design(volume: snapshot.volume) }
            lift(buffers, frames: frames)
        }
        if snapshot.correctionActive {
            if snapshot.correction != designedCorrection { design(correction: snapshot.correction) }
            correct(buffers, frames: frames)
        }
        // Out of the car (or with every seat chosen) the delay fades out before it stops.
        let seat = car ? snapshot.carSeat : .all
        if seat != .all || !alignmentIdle { align(buffers, frames: frames, seat: seat) }
        let headroom: Float = car ? Self.headroom : 1
        if snapshot.crossfeedActive {
            applyCrossfeed(buffers, frames: frames)
            headroomGain = 1
        } else if car || headroomGain != 1 {
            limit(buffers, frames: frames, from: headroomGain, to: headroom)
            headroomGain = headroom
        } else if restoring || snapshot.nightMode || snapshot.correctionActive {
            limit(buffers, frames: frames)
        }
    }

    // MARK: Per-channel helpers

    /// Calls `body` once per channel with its samples, the step between them and how many there are.
    @inline(__always)
    private func forEachChannel(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int,
                                _ body: (_ channel: Int, _ data: UnsafeMutablePointer<Float>, _ stride: Int, _ count: Int) -> Void) {
        var channel = 0
        for buffer in buffers {
            guard let data = buffer.mData?.assumingMemoryBound(to: Float.self) else { continue }
            let interleaved = max(1, Int(buffer.mNumberChannels))
            let count = min(frames, Int(buffer.mDataByteSize) / (MemoryLayout<Float>.size * interleaved))
            for offset in 0..<interleaved where channel < Self.maxChannels {
                body(channel, data + offset, interleaved, count)
                channel += 1
            }
        }
    }

    // MARK: Loudness dinamica

    private func design(volume: Float) {
        designedVolume = volume
        let gains = LoudnessCompensation.gains(volume: volume)
        bass = .shelf(high: false, frequency: LoudnessCompensation.bassFrequency, gain: gains.bass, sampleRate: sampleRate)
        treble = .shelf(high: true, frequency: LoudnessCompensation.trebleFrequency, gain: gains.treble, sampleRate: sampleRate)
        preamp = pow(10, -max(gains.bass, gains.treble) / 20)
    }

    private func lift(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        let bass = bass, treble = treble, preamp = preamp, memory = memory
        forEachChannel(buffers, frames: frames) { channel, data, stride, count in
            let state = memory + channel * 4
            var bassZ1 = state[0], bassZ2 = state[1], trebleZ1 = state[2], trebleZ2 = state[3]
            var index = 0
            while index < count {
                var y = Double(data[index * stride]) * preamp
                y = bass.run(y, &bassZ1, &bassZ2)
                y = treble.run(y, &trebleZ1, &trebleZ2)
                data[index * stride] = Float(y)
                index += 1
            }
            state[0] = bassZ1
            state[1] = bassZ2
            state[2] = trebleZ1
            state[3] = trebleZ2
        }
    }

    // MARK: Correzione cuffie

    private func design(correction curve: HeadphoneCurve) {
        designedCorrection = curve
        correctionCount = min(curve.count, HeadphoneCurve.capacity)
        for index in 0..<correctionCount { correctionSections[index] = curve.biquad(index, sampleRate: sampleRate) }
        correctionGain = pow(10, Double(curve.preamp) / 20)
        correctionMemory.update(repeating: 0, count: Self.maxChannels * HeadphoneCurve.capacity * 2)
    }

    private func correct(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        let sections = correctionSections, sectionCount = correctionCount, gain = correctionGain, memory = correctionMemory
        forEachChannel(buffers, frames: frames) { channel, data, stride, count in
            let state = memory + channel * HeadphoneCurve.capacity * 2
            var index = 0
            while index < count {
                var y = Double(data[index * stride]) * gain
                var section = 0
                while section < sectionCount {
                    y = sections[section].run(y, &state[section * 2], &state[section * 2 + 1])
                    section += 1
                }
                data[index * stride] = Float(y)
                index += 1
            }
        }
    }

    // MARK: Modalità notte, Rumore della strada

    private func compress(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int, road isRoad: Bool) {
        var start = 0
        while start < frames {
            let length = min(Self.blockLength, frames - start)
            // The loudest channel of each frame sets that frame's gain.
            for index in 0..<length { frameGains[index] = 0 }
            let gains = frameGains
            forEachChannel(buffers, frames: frames) { _, data, stride, count in
                var index = 0
                while index < length, start + index < count {
                    let sample = Double(data[(start + index) * stride])
                    gains[index] = max(gains[index], sample * sample)
                    index += 1
                }
            }
            if isRoad {
                for index in 0..<length { frameGains[index] = road.gain(peakSquare: frameGains[index]) }
            } else {
                for index in 0..<length { frameGains[index] = night.gain(peakSquare: frameGains[index]) }
            }
            forEachChannel(buffers, frames: frames) { _, data, stride, count in
                var index = 0
                while index < length, start + index < count {
                    data[(start + index) * stride] = Float(Double(data[(start + index) * stride]) * gains[index])
                    index += 1
                }
            }
            start += length
        }
    }

    // MARK: Restauro alti

    private func restoreTreble(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        // This block's level and amount are those worked out from the blocks before it, ramped from
        // where the last block ended, so nothing steps.
        let target = restorer.amount * restorer.level
        let from = restoreApplied
        let sections = restorerSections, memory = restorerMemory
        var middleSum = 0.0, madeSum = 0.0, topSum = 0.0, channels = 0
        forEachChannel(buffers, frames: frames) { channel, data, stride, count in
            let state = memory + channel * TrebleRestorer.sectionCount * 2
            let step = count > 0 ? (target - from) / Double(count) : 0
            var mix = from
            var index = 0
            while index < count {
                let x = Double(data[index * stride])
                // The band under the cut and the octave over it, for the detection.
                var middle = sections[5].run(x, &state[10], &state[11])
                middle = sections[6].run(middle, &state[12], &state[13])
                middle = sections[7].run(middle, &state[14], &state[15])
                middle = sections[8].run(middle, &state[16], &state[17])
                var top = sections[9].run(x, &state[18], &state[19])
                top = sections[10].run(top, &state[20], &state[21])
                top = sections[11].run(top, &state[22], &state[23])
                top = sections[12].run(top, &state[24], &state[25])
                // 8-10.5 kHz, rectified (its frequencies doubled), kept from 16 to 19.5 kHz.
                var source = sections[0].run(x, &state[0], &state[1])
                source = sections[1].run(source, &state[2], &state[3])
                var made = sections[2].run(abs(source), &state[4], &state[5])
                made = sections[3].run(made, &state[6], &state[7])
                made = sections[4].run(made, &state[8], &state[9])
                middleSum += middle * middle
                madeSum += made * made
                topSum += top * top
                mix += step
                data[index * stride] = Float(x + mix * made)
                index += 1
            }
            channels += 1
        }
        restoreApplied = target
        let samples = Double(max(1, frames * max(1, channels)))
        restorer.update(middle: middleSum / samples, made: madeSum / samples, top: topSum / samples, frames: frames)
    }

    // MARK: Posto di guida

    /// Delays the side nearer the driver by `seatDelay` (see `CarSeat.delay`), so both sides reach them
    /// together. A change (another seat, the car mode coming or going) crossfades over 50 ms from the
    /// old delay to the new one, so it doesn't click. Two channels only.
    private func align(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int, seat: CarSeat) {
        var channels = 0
        for buffer in buffers { channels += Int(buffer.mNumberChannels) }
        // A five-channel remix or a mono episode has no left and right to line up.
        guard channels == 2 else {
            resetAlignment()
            return
        }
        let wanted = seat == .left ? (seatDelay, 0) : seat == .right ? (0, seatDelay) : (0, 0)
        if wanted != delays {
            // Coming back after a pause: what the line holds is old, so it starts from silence.
            if alignmentIdle { delayLine.update(repeating: 0, count: 2 * Self.delayCapacity) }
            previousDelays = delays
            delays = wanted
            delayFade = 0
            alignmentIdle = false
        }
        let line = delayLine, mask = Self.delayCapacity - 1, start = delayWrite
        let now = delays, before = previousDelays, fadeStart = delayFade, step = delayFadeStep
        var done = 0
        forEachChannel(buffers, frames: frames) { channel, data, stride, count in
            guard channel < 2 else { return }
            let samples = line + channel * Self.delayCapacity
            let delay = channel == 0 ? now.0 : now.1, oldDelay = channel == 0 ? before.0 : before.1
            var write = start, fade = fadeStart
            var index = 0
            while index < count {
                samples[write] = data[index * stride]
                let current = samples[(write - delay) & mask]
                if fade < 1 {
                    let old = samples[(write - oldDelay) & mask]
                    data[index * stride] = old + (current - old) * Float(fade)
                    fade = min(1, fade + step)
                } else {
                    data[index * stride] = current
                }
                write = (write + 1) & mask
                index += 1
            }
            done = max(done, count)
        }
        delayWrite = (start + done) & mask
        delayFade = min(1, fadeStart + Double(done) * step)
        if delayFade >= 1 && delays == (0, 0) { alignmentIdle = true }
    }

    private func resetAlignment() {
        delays = (0, 0)
        previousDelays = (0, 0)
        delayFade = 1
        alignmentIdle = true
    }

    // MARK: Output

    /// Rounds what the stages above pushed over full scale, after a gain ramped from `from` to `to`
    /// over the block (the car's headroom).
    private func limit(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int, from: Float = 1, to: Float = 1) {
        forEachChannel(buffers, frames: frames) { _, data, stride, count in
            let step = count > 0 ? (to - from) / Float(count) : 0
            var gain = from
            var index = 0
            while index < count {
                gain += step
                data[index * stride] = softClip(data[index * stride] * gain)
                index += 1
            }
        }
    }

    /// Two channels only: interleaved in one buffer, or one buffer each.
    private func applyCrossfeed(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        if buffers.count == 1, buffers[0].mNumberChannels == 2, let data = buffers[0].mData?.assumingMemoryBound(to: Float.self) {
            let count = min(frames, Int(buffers[0].mDataByteSize) / (MemoryLayout<Float>.size * 2))
            var index = 0
            while index < count {
                let (left, right) = crossfeed.run(Double(data[index * 2]), Double(data[index * 2 + 1]))
                data[index * 2] = softClip(Float(left))
                data[index * 2 + 1] = softClip(Float(right))
                index += 1
            }
        } else if buffers.count == 2, buffers[0].mNumberChannels == 1, buffers[1].mNumberChannels == 1,
                  let left = buffers[0].mData?.assumingMemoryBound(to: Float.self),
                  let right = buffers[1].mData?.assumingMemoryBound(to: Float.self) {
            let count = min(frames, Int(buffers[0].mDataByteSize) / MemoryLayout<Float>.size,
                            Int(buffers[1].mDataByteSize) / MemoryLayout<Float>.size)
            var index = 0
            while index < count {
                let (l, r) = crossfeed.run(Double(left[index]), Double(right[index]))
                left[index] = softClip(Float(l))
                right[index] = softClip(Float(r))
                index += 1
            }
        } else {
            limit(buffers, frames: frames)
        }
    }
}
