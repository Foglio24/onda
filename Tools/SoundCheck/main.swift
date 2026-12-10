// Checks Loudness dinamica and the crossfeed. Run from the repository root: bash Tools/SoundCheck/run.sh
import AVFoundation
import Foundation

// SoundParameters reads its switches from these keys; the app's Preferences holds them.
enum Preferences {
    static let loudnessCompensation = "check.loudness"
    static let crossfeed = "check.crossfeed"
}

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}
func db(_ value: Double) -> Double { 20 * log10(max(value, 1e-12)) }
func rms(_ x: ArraySlice<Double>) -> Double { (x.reduce(0) { $0 + $1 * $1 } / Double(max(1, x.count))).squareRoot() }
let rate = 44_100.0
func sine(_ frequency: Double, _ amplitude: Double = 0.5, count: Int = 22_050) -> [Double] {
    (0..<count).map { amplitude * sin(2 * .pi * frequency * Double($0) / rate) }
}

// MARK: Loudness dinamica

let full = LoudnessCompensation.gains(volume: 1)
expect(full.bass == 0 && full.treble == 0, "at full volume nothing is lifted")
let half = LoudnessCompensation.gains(volume: 0.5)
expect(abs(half.bass - 3.01) < 0.05 && abs(half.treble - 1.13) < 0.05, "at half volume the bass goes up 3 dB, the treble 1 (\(half))")
let low = LoudnessCompensation.gains(volume: 0.05)
expect(low.bass == 10 && low.treble == 4, "very low, the lifts stop at 10 and 4 dB")
let quiet = LoudnessCompensation.gains(volume: 0.15)
func curve(_ frequency: Double) -> Double {
    -max(quiet.bass, quiet.treble)
        + Biquad.shelf(high: false, frequency: LoudnessCompensation.bassFrequency, gain: quiet.bass, sampleRate: rate).response(at: frequency, sampleRate: rate)
        + Biquad.shelf(high: true, frequency: LoudnessCompensation.trebleFrequency, gain: quiet.treble, sampleRate: rate).response(at: frequency, sampleRate: rate)
}
expect(abs(curve(40)) < 0.5, "the deep bass keeps its level (\(curve(40)) dB): nothing goes over")
expect((7...9.5).contains(curve(40) - curve(1_000)), "against the middle, the bass is \(curve(40) - curve(1_000)) dB up at a low volume")
expect((1.5...4).contains(curve(12_000) - curve(1_000)), "and the treble \(curve(12_000) - curve(1_000)) dB")

// MARK: Crossfeed

func crossfed(_ left: [Double], _ right: [Double]) -> ([Double], [Double]) {
    var crossfeed = Crossfeed(sampleRate: rate)
    var outLeft: [Double] = [], outRight: [Double] = []
    for index in left.indices {
        let (l, r) = crossfeed.run(left[index], right[index])
        outLeft.append(l)
        outRight.append(r)
    }
    return (outLeft, outRight)
}
let settle = 4_410
let centred = sine(1_000)
let (centredLeft, _) = crossfed(centred, centred)
let centredChange = db(rms(centredLeft[settle...])) - db(rms(centred[settle...]))
expect((-2.5...0).contains(centredChange), "a centred sound stays about as it is (\(centredChange) dB)")
let silence = [Double](repeating: 0, count: 22_050)
let bass = sine(200)
let (bassLeft, bassRight) = crossfed(bass, silence)
let bassOther = db(rms(bassRight[settle...])) - db(rms(bass[settle...]))
let bassOwn = db(rms(bassLeft[settle...])) - db(rms(bass[settle...]))
expect((-11 ... -7).contains(bassOther), "a sound on the left only reaches the right ear too, at \(bassOther) dB in the bass")
expect((-5.5 ... -2.5).contains(bassOwn), "and its own ear at \(bassOwn) dB")
let treble = sine(8_000)
let (_, trebleRight) = crossfed(treble, silence)
let trebleOther = db(rms(trebleRight[settle...])) - db(rms(treble[settle...]))
expect(trebleOther < -25, "the treble barely crosses (\(trebleOther) dB), as the head shades it")
let square = (0..<22_050).map { sin(2 * .pi * 100 * Double($0) / rate) >= 0 ? 1.0 : -1.0 }
let (wideLeft, _) = crossfed(square, square.map { -$0 })
expect(wideLeft.map { abs(Double(softClip(Float($0)))) }.max() ?? 2 <= 1.0, "a wide sound at full scale is rounded off, never over")

// MARK: The audio processing, on a buffer list

func processorChecks() {
    let frames = 8_192
    let list = AudioBufferList.allocate(maximumBuffers: 2)
    defer { free(list.unsafeMutablePointer) }
    let left = UnsafeMutablePointer<Float>.allocate(capacity: frames), right = UnsafeMutablePointer<Float>.allocate(capacity: frames)
    defer { left.deallocate(); right.deallocate() }
    func fill(_ frequency: Double = 200) {
        for index in 0..<frames {
            left[index] = Float(0.5 * sin(2 * .pi * frequency * Double(index) / rate))
            right[index] = 0
        }
        list[0] = AudioBuffer(mNumberChannels: 1, mDataByteSize: UInt32(frames * 4), mData: left)
        list[1] = AudioBuffer(mNumberChannels: 1, mDataByteSize: UInt32(frames * 4), mData: right)
    }
    var format = AudioStreamBasicDescription(mSampleRate: rate, mFormatID: kAudioFormatLinearPCM,
                                             mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsNonInterleaved,
                                             mBytesPerPacket: 4, mFramesPerPacket: 1, mBytesPerFrame: 4, mChannelsPerFrame: 2,
                                             mBitsPerChannel: 32, mReserved: 0)
    let parameters = SoundParameters.shared
    let processor = SoundProcessor(parameters: parameters)
    processor.prepare(format: format)

    parameters.update { $0 = SoundParameters.Snapshot(loudness: true, volume: 1, crossfeed: true, plainHeadphones: false) }
    fill()
    processor.process(list, frames: frames)
    expect((0..<frames).allSatisfy { right[$0] == 0 } && left[100] == Float(0.5 * sin(2 * .pi * 200 * 100 / rate)),
           "on loudspeakers and at full volume the song is untouched")

    parameters.update { $0 = SoundParameters.Snapshot(loudness: false, volume: 1, crossfeed: true, plainHeadphones: true) }
    fill()
    processor.process(list, frames: frames)
    let crossed = (frames / 2..<frames).map { Double(right[$0]) }
    expect(db(rms(crossed[...])) - db(0.5 / 2.0.squareRoot()) < -6 && rms(crossed[...]) > 0.01,
           "on headphones, the left channel reaches the right at a lower level")

    parameters.update { $0 = SoundParameters.Snapshot(loudness: true, volume: 0.1, crossfeed: false, plainHeadphones: true) }
    func change(at frequency: Double) -> Double {
        processor.prepare(format: format)
        fill(frequency)
        let before = (frames / 2..<frames).map { Double(left[$0]) }
        processor.process(list, frames: frames)
        let after = (frames / 2..<frames).map { Double(left[$0]) }
        return db(rms(after[...])) - db(rms(before[...]))
    }
    let deep = change(at: 40), middle = change(at: 1_000)
    expect(deep > -2 && deep < 0.5, "at a low volume the deep bass keeps its level (\(deep) dB)")
    expect(middle > -11 && middle < -8.5, "while the middle goes down (\(middle) dB): the bass is lifted against it")
    format.mFormatFlags = 0
    processor.prepare(format: format)
    fill()
    processor.process(list, frames: frames)
    expect(left[100] == Float(0.5 * sin(2 * .pi * 200 * 100 / rate)), "audio that isn't float is left alone")
}
processorChecks()

print(failures == 0 ? "SoundCheck: all checks passed" : "SoundCheck: \(failures) failed")
exit(failures == 0 ? 0 : 1)
