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

/// Keeps a sample within full scale: untouched up to 0.9, then bent smoothly towards 1, so a peak
/// the crossfeed or a lift pushes over is rounded instead of cut.
@inline(__always)
func softClip(_ x: Float) -> Float {
    let magnitude = abs(x)
    guard magnitude > 0.9 else { return x }
    let bent = 0.9 + 0.1 * Float(tanh(Double(magnitude - 0.9) / 0.1))
    return x < 0 ? -bent : bent
}

/// What the audio taps read for Loudness dinamica and the crossfeed: written on the main thread, read
/// on the audio thread without waiting (see `SoundProcessor`).
final class SoundParameters: @unchecked Sendable {
    struct Snapshot: Sendable, Equatable {
        var loudness = false
        var volume: Float = 1
        var crossfeed = false
        /// Headphones without the system's spatial audio (which places the sound itself).
        var plainHeadphones = false

        var crossfeedActive: Bool { crossfeed && plainHeadphones }
        var loudnessActive: Bool { loudness && LoudnessCompensation.attenuation(volume: volume) >= 0.5 }
    }

    static let shared = SoundParameters()

    private let lock = OSAllocatedUnfairLock(initialState: Snapshot())

    private init() {
        let loudness = UserDefaults.standard.bool(forKey: Preferences.loudnessCompensation)
        let crossfeed = UserDefaults.standard.bool(forKey: Preferences.crossfeed)
        lock.withLock { state in
            state.loudness = loudness
            state.crossfeed = crossfeed
        }
    }

    /// Whether a song needs the audio processing for them (switched on; the volume and the route may
    /// change while it plays).
    var needsProcessing: Bool { lock.withLock { $0.loudness || $0.crossfeed } }

    func update(_ change: (inout Snapshot) -> Void) {
        lock.withLock { change(&$0) }
    }

    func snapshotIfAvailable() -> Snapshot? {
        lock.withLockIfAvailable { $0 }
    }
}

/// Runs Loudness dinamica and the crossfeed on one track's audio, after the equalizer, inside the
/// player's audio processing: nothing here waits or allocates while audio flows.
final class SoundProcessor {
    private static let maxChannels = 8
    private let parameters: SoundParameters
    private var snapshot = SoundParameters.Snapshot()
    private var bass = Biquad.identity, treble = Biquad.identity
    private var preamp: Double = 1
    /// Two values of filter memory per shelf and channel.
    private let memory = UnsafeMutablePointer<Double>.allocate(capacity: 8 * 4)
    private var crossfeed = Crossfeed(sampleRate: 44_100)
    private var sampleRate = 44_100.0
    private var isFloat = false
    private var designedVolume: Float = -1

    init(parameters: SoundParameters) {
        self.parameters = parameters
        memory.initialize(repeating: 0, count: Self.maxChannels * 4)
    }

    deinit { memory.deallocate() }

    func prepare(format: AudioStreamBasicDescription) {
        isFloat = format.mFormatID == kAudioFormatLinearPCM
            && format.mFormatFlags & kAudioFormatFlagIsFloat != 0 && format.mBitsPerChannel == 32
        sampleRate = format.mSampleRate > 0 ? format.mSampleRate : 44_100
        crossfeed = Crossfeed(sampleRate: sampleRate)
        designedVolume = -1
        memory.update(repeating: 0, count: Self.maxChannels * 4)
    }

    func process(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        guard isFloat else { return }
        if let current = parameters.snapshotIfAvailable() {
            if current.crossfeedActive && !snapshot.crossfeedActive { crossfeed.reset() }
            if current.loudnessActive && !snapshot.loudnessActive { memory.update(repeating: 0, count: Self.maxChannels * 4) }
            snapshot = current
        }
        if snapshot.loudnessActive {
            if snapshot.volume != designedVolume { design(volume: snapshot.volume) }
            lift(buffers, frames: frames)
        }
        if snapshot.crossfeedActive { applyCrossfeed(buffers, frames: frames) }
    }

    private func design(volume: Float) {
        designedVolume = volume
        let gains = LoudnessCompensation.gains(volume: volume)
        bass = .shelf(high: false, frequency: LoudnessCompensation.bassFrequency, gain: gains.bass, sampleRate: sampleRate)
        treble = .shelf(high: true, frequency: LoudnessCompensation.trebleFrequency, gain: gains.treble, sampleRate: sampleRate)
        preamp = pow(10, -max(gains.bass, gains.treble) / 20)
    }

    private func lift(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        var channel = 0
        for buffer in buffers {
            guard let data = buffer.mData?.assumingMemoryBound(to: Float.self) else { continue }
            let interleaved = max(1, Int(buffer.mNumberChannels))
            let count = min(frames, Int(buffer.mDataByteSize) / (MemoryLayout<Float>.size * interleaved))
            for offset in 0..<interleaved where channel < Self.maxChannels {
                let state = memory + channel * 4
                var bassZ1 = state[0], bassZ2 = state[1], trebleZ1 = state[2], trebleZ2 = state[3]
                var index = 0
                while index < count {
                    let position = index * interleaved + offset
                    var y = Double(data[position]) * preamp
                    y = bass.run(y, &bassZ1, &bassZ2)
                    y = treble.run(y, &trebleZ1, &trebleZ2)
                    data[position] = Float(y)
                    index += 1
                }
                state[0] = bassZ1
                state[1] = bassZ2
                state[2] = trebleZ1
                state[3] = trebleZ2
                channel += 1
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
        }
    }
}
