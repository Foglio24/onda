// Checks Seaglass's own sound: Loudness dinamica, the crossfeed, Correzione cuffie, Modalità notte and
// Restauro alti. Run from the repository root: bash Tools/SoundCheck/run.sh
import AVFoundation
import Foundation

// SoundParameters reads its switches from these keys; the app's Preferences holds them.
enum Preferences {
    static let loudnessCompensation = "check.loudness"
    static let crossfeed = "check.crossfeed"
    static let nightMode = "check.nightMode"
    static let restoreTreble = "check.restoreTreble"
    static let headphoneCorrection = "check.headphoneCorrection"
    static let carMode = "check.carMode"
    static let carSeat = "check.carSeat"
    static let roadNoise = "check.roadNoise"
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

// MARK: Running a whole signal through the processing

/// The signal on both channels (one buffer each), through a fresh processor in blocks as the player
/// hands them over; the left channel comes back.
func processed(_ signal: [Double], _ snapshot: SoundParameters.Snapshot, block: Int = 4_096) -> [Double] {
    processedPair(signal, snapshot, block: block).left
}

/// As `processed`, both channels back; from frame `switchFrame` on (a block's start), the processing
/// reads `later` instead, as when a setting or the route changes while a song plays.
func processedPair(_ signal: [Double], _ snapshot: SoundParameters.Snapshot, block: Int = 4_096,
                   then later: SoundParameters.Snapshot? = nil, at switchFrame: Int = 0) -> (left: [Double], right: [Double]) {
    let parameters = SoundParameters.shared
    parameters.update { $0 = snapshot }
    let processor = SoundProcessor(parameters: parameters)
    processor.prepare(format: AudioStreamBasicDescription(mSampleRate: rate, mFormatID: kAudioFormatLinearPCM,
        mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsNonInterleaved, mBytesPerPacket: 4, mFramesPerPacket: 1,
        mBytesPerFrame: 4, mChannelsPerFrame: 2, mBitsPerChannel: 32, mReserved: 0))
    let list = AudioBufferList.allocate(maximumBuffers: 2)
    let left = UnsafeMutablePointer<Float>.allocate(capacity: block), right = UnsafeMutablePointer<Float>.allocate(capacity: block)
    defer { free(list.unsafeMutablePointer); left.deallocate(); right.deallocate() }
    var output: [Double] = [], outputRight: [Double] = []
    output.reserveCapacity(signal.count)
    outputRight.reserveCapacity(signal.count)
    var start = 0
    while start < signal.count {
        if let later, start == switchFrame { parameters.update { $0 = later } }
        let count = min(block, signal.count - start)
        for index in 0..<count {
            left[index] = Float(signal[start + index])
            right[index] = Float(signal[start + index])
        }
        list[0] = AudioBuffer(mNumberChannels: 1, mDataByteSize: UInt32(count * 4), mData: left)
        list[1] = AudioBuffer(mNumberChannels: 1, mDataByteSize: UInt32(count * 4), mData: right)
        processor.process(list, frames: count)
        for index in 0..<count {
            output.append(Double(left[index]))
            outputRight.append(Double(right[index]))
        }
        start += count
    }
    return (output, outputRight)
}
func filtered(_ signal: [Double], _ sections: [Biquad]) -> [Double] {
    var memory = [Double](repeating: 0, count: sections.count * 2)
    return signal.map { sample in
        var y = sample
        for (index, section) in sections.enumerated() {
            var z1 = memory[index * 2], z2 = memory[index * 2 + 1]
            y = section.run(y, &z1, &z2)
            memory[index * 2] = z1
            memory[index * 2 + 1] = z2
        }
        return y
    }
}
func level(_ signal: [Double], from start: Int) -> Double { db(rms(signal[start...])) }

// MARK: Correzione cuffie

let profiles = HeadphoneProfile.all
expect(profiles.count >= 50 && Set(profiles.map(\.id)).count == profiles.count, "\(profiles.count) models, each with its own id")
let allKeys = profiles.flatMap(\.keys)
expect(Set(allKeys).count == allKeys.count, "a name key points to one model only")
expect(profiles.allSatisfy { !$0.filters.isEmpty && $0.filters.count <= HeadphoneCurve.capacity && $0.preamp <= 0 },
       "every curve has its filters (at most \(HeadphoneCurve.capacity)) and lowers the level first")
let loudest = profiles.map { ($0.id, max($0.peakGain(sampleRate: 44_100), $0.peakGain(sampleRate: 48_000))) }
    .max { $0.1 < $1.1 } ?? ("", 99)
expect(loudest.1 < 0.5, "no curve adds level, so nothing clips (highest: \(loudest.0), \(loudest.1) dB)")
let names: [(String, String)] = [
    ("AirPods Pro di Luca", "airpods-pro-2"), ("Luca’s AirPods Max", "airpods-max"), ("AirPods", "airpods-4"),
    ("WH-1000XM4", "sony-wh-1000xm4"), ("LE_WH-1000XM5", "sony-wh-1000xm5"), ("Galaxy Buds2 Pro (A1B2)", "galaxy-buds2-pro"),
    ("Galaxy Buds2 (A1B2)", "galaxy-buds2"), ("Beats Studio Buds +", "beats-studio-buds-plus"), ("Beats Studio Buds", "beats-studio-buds"),
    ("Bose QC Ultra Earbuds", "bose-qc-ultra-earbuds"), ("Pixel Buds Pro 2", "pixel-buds-pro-2"), ("MOMENTUM 4", "momentum-4"),
]
for (name, id) in names {
    let found = HeadphoneProfile.match(name: name)?.id
    expect(found == id, "\"\(name)\" is taken for \(id) (\(found ?? "none"))")
}
expect(HeadphoneProfile.match(name: "Cuffie") == nil && HeadphoneProfile.match(name: "Headphones") == nil,
       "a wired pair's name says nothing about the model")
if let pro = HeadphoneProfile.profile(id: "airpods-pro-2") {
    let curve = HeadphoneCurve(pro)
    let drift = (0..<curve.count).map { index in
        abs(curve.biquad(index, sampleRate: rate).response(at: 1_000, sampleRate: rate)
            - pro.filters[index].biquad(sampleRate: rate).response(at: 1_000, sampleRate: rate))
    }.max() ?? 99
    expect(curve.count == pro.filters.count && drift < 0.01, "the curve the audio thread reads is the model's (\(drift) dB apart)")
    var snapshot = SoundParameters.Snapshot()
    snapshot.headphoneCorrection = true
    snapshot.correction = curve
    for frequency in [100.0, 1_000, 3_400] {
        let input = sine(frequency, 0.3, count: 44_100)
        let change = level(processed(input, snapshot), from: 22_050) - level(input, from: 22_050)
        let expected = pro.preamp + pro.filters.reduce(0) { $0 + $1.biquad(sampleRate: rate).response(at: frequency, sampleRate: rate) }
        expect(abs(change - expected) < 0.3, "at \(Int(frequency)) Hz the correction gives \(change) dB, as the curve says (\(expected))")
    }
    snapshot.headphoneCorrection = false
    let input = sine(1_000, 0.3, count: 8_192)
    expect(processed(input, snapshot) == input.map { Double(Float($0)) }, "switched off, the curve isn't applied")
} else {
    expect(false, "AirPods Pro 2 are in the list")
}

// MARK: Modalità notte

var nightOn = SoundParameters.Snapshot()
nightOn.nightMode = true
for (input, expected) in [(-50.0, -40.0), (-40.0, -30.0), (-10.0, -15.0), (-6.0, -14.0)] {
    let tone = sine(1_000, pow(10, input / 20) * 2.0.squareRoot(), count: 88_200)
    let out = level(processed(tone, nightOn), from: 66_150)
    expect(abs(out - expected) < 1, "at \(Int(input)) dB a song comes out at \(out) dB (about \(Int(expected)))")
}
let quietThenLoud = sine(1_000, pow(10, -36.0 / 20) * 2.0.squareRoot(), count: 66_150)
    + sine(1_000, pow(10, -8.0 / 20) * 2.0.squareRoot(), count: 66_150)
let night = processed(quietThenLoud, nightOn)
let quietOut = db(rms(night[44_100..<66_150])), loudOut = db(rms(night[110_250...]))
expect(loudOut - quietOut < 14, "loud and quiet passages come closer: \(loudOut - quietOut) dB apart instead of 28")
expect(night.allSatisfy { abs($0) <= 1 }, "a sudden loud passage never goes over full scale")

// MARK: Restauro alti

/// Tones from 200 Hz up to `top`, softer as they go up as in music, with scattered phases.
func tones(upTo top: Double, count: Int = 132_300) -> [Double] {
    var signal = [Double](repeating: 0, count: count)
    var seed: UInt32 = 12_345
    for tone in 0..<48 {
        let frequency = 200 * pow(top / 200, Double(tone) / 47)
        seed = seed &* 1_103_515_245 &+ 12_345
        let phase = Double(seed % 1_000_000) / 1_000_000 * 2 * .pi
        let amplitude = 1 / (frequency / 200).squareRoot()
        for index in 0..<count { signal[index] += amplitude * sin(2 * .pi * frequency * Double(index) / rate + phase) }
    }
    let peak = signal.map(abs).max() ?? 1
    return signal.map { $0 / peak * 0.4 }
}
var restoreOn = SoundParameters.Snapshot()
restoreOn.restoreTreble = true
let aboveCut = Array(repeating: Biquad.highPass(frequency: 16_500, sampleRate: rate), count: 4)
let underCut = [Biquad.highPass(frequency: 10_000, sampleRate: rate), .highPass(frequency: 10_000, sampleRate: rate),
                .lowPass(frequency: 15_000, sampleRate: rate), .lowPass(frequency: 15_000, sampleRate: rate)]
let cut = tones(upTo: 15_000)
let restored = processed(cut, restoreOn)
let added = zip(restored, cut).map { $0 - $1 }
let newOctave = level(filtered(added, aboveCut), from: 110_250) - level(filtered(cut, underCut), from: 110_250)
expect((-22 ... -8).contains(newOctave), "a stream cut at 15 kHz gets its top octave back, \(newOctave) dB under the one below")
let underChange = level(filtered(added, underCut), from: 110_250) - level(filtered(cut, underCut), from: 110_250)
expect(underChange < -20, "and what was there is barely touched (\(underChange) dB, at the edge of the cut)")
let fullBand = tones(upTo: 20_000)
let untouched = zip(processed(fullBand, restoreOn), fullBand).map { $0 - $1 }
expect(level(untouched, from: 110_250) < level(fullBand, from: 110_250) - 60, "a stream with its whole band is left alone")
let lone = sine(1_000, 0.5, count: 132_300)
let loneAdded = zip(processed(lone, restoreOn), lone).map { $0 - $1 }
expect(level(loneAdded, from: 110_250) < -80, "a song without treble gets none made up")

// MARK: Modalità auto

let carNames = ["Uconnect 5170", "UConnect5170", "Audi MMI 3815", "VW BT 1234", "BMW 12345", "My Car", "MB Bluetooth",
                "CAR MULTIMEDIA", "SYNC", "Citroën", "ŠKODA", "Peugeot 208", "Tesla Model Y", "Opel IntelliLink"]
let notCars = ["AirPods Pro di Luca", "JBL Synchros E50BT", "LE_WH-1000XM5", "Galaxy Buds2 Pro (A1B2)", "Bose SoundLink Mini",
               "Carlo's AirPods", "Scarlett 2i2 USB", "Pixel Buds Pro 2", "Cuffie"]
let missedCars = carNames.filter { !CarNames.matches($0) }, mistakenCars = notCars.filter { CarNames.matches($0) }
expect(missedCars.isEmpty, "a car's Bluetooth is recognized by its name (missed: \(missedCars))")
expect(mistakenCars.isEmpty, "headphones and speakers aren't taken for a car (taken: \(mistakenCars))")
let seats: [CarSeat] = ["IT", "US", nil, "GB", "jp"].map { CarSeat.standard(region: $0) }
expect(seats == [CarSeat.left, CarSeat.left, CarSeat.left, CarSeat.right, CarSeat.right],
       "the driver sits on the left in Italy and on the right in the UK and Japan (\(seats))")

var inCar = SoundParameters.Snapshot()
inCar.carMode = true
inCar.inCar = true
inCar.carSeat = .left
inCar.roadNoise = false
let headroom = pow(10.0, -1.0 / 20)
let delayFrames = Int((CarSeat.delay * rate).rounded())

/// Noise under the soft clip's knee, the same every run.
func noise(count: Int, amplitude: Double = 0.3) -> [Double] {
    var seed: UInt32 = 987_654_321
    var samples: [Double] = []
    for _ in 0..<count {
        seed = seed &* 1_664_525 &+ 1_013_904_223
        let unit: Double = Double(seed) / Double(UInt32.max)
        samples.append((unit * 2 - 1) * amplitude)
    }
    return samples
}
/// The largest gap between the output and the input `delay` frames earlier, 1 dB lower, over the second half.
func misalignment(_ output: [Double], _ input: [Double], delay: Int) -> Double {
    var largest = 0.0
    for index in input.count / 2..<input.count {
        let expected: Double = headroom * Double(Float(input[index - delay]))
        largest = max(largest, abs(output[index] - expected))
    }
    return largest
}
let carNoise = noise(count: 22_050)
let leftSeat = processedPair(carNoise, inCar)
expect(misalignment(leftSeat.left, carNoise, delay: delayFrames) < 1e-5 && misalignment(leftSeat.right, carNoise, delay: 0) < 1e-5,
       "driving on the left, the left side plays \(delayFrames) frames (1.4 ms) later; both sides 1 dB lower")
var rightSeat = inCar
rightSeat.carSeat = .right
let rightSide = processedPair(carNoise, rightSeat)
expect(misalignment(rightSide.right, carNoise, delay: delayFrames) < 1e-5 && misalignment(rightSide.left, carNoise, delay: 0) < 1e-5,
       "driving on the right, the right side does")
var everySeat = inCar
everySeat.carSeat = .all
let unaligned = processedPair(carNoise, everySeat)
expect(misalignment(unaligned.left, carNoise, delay: 0) < 1e-5 && misalignment(unaligned.right, carNoise, delay: 0) < 1e-5,
       "for every seat neither side is delayed")

let carTone = sine(1_000, 0.3, count: 44_100)
/// The largest change from one sample to the next: a click is a jump far over a tone's own.
func largestStep(_ samples: [Double]) -> Double {
    var largest = 0.0
    for index in 1..<samples.count { largest = max(largest, abs(samples[index] - samples[index - 1])) }
    return largest
}
func largestStep(_ pair: (left: [Double], right: [Double])) -> Double {
    max(largestStep(pair.left), largestStep(pair.right))
}
let naturalStep = largestStep(carTone)
let moved = processedPair(carTone, inCar, block: 512, then: rightSeat, at: 22_016)
expect(largestStep(moved) < naturalStep * 1.2, "moving to the other seat doesn't click (largest step \(largestStep(moved)), the tone's own \(naturalStep))")
var parked = inCar
parked.inCar = false
let leaving = processedPair(carTone, inCar, block: 512, then: parked, at: 22_016)
var leftAlone = true
for index in 33_075..<carTone.count {
    let original = Double(Float(carTone[index]))
    if leaving.left[index] != original || leaving.right[index] != original { leftAlone = false }
}
expect(largestStep(leaving) < naturalStep * 1.2 && leftAlone,
       "out of the car the delay and the headroom fade away without a click (largest step \(largestStep(leaving))), then the sound is left as it is")
expect(processed(carTone, parked) == carTone.map { Double(Float($0)) }, "switched on but out of the car, nothing changes")

let fullScale = sine(1_000, 1, count: 22_050)
let carPeak: Double = processed(fullScale, everySeat)[11_025...].map { abs($0) }.max() ?? 0
expect(abs(carPeak - headroom) < 0.001, "a full-scale song keeps 1 dB under full scale for the car's Bluetooth (peak \(carPeak))")

var loudCar = everySeat
loudCar.loudness = true
loudCar.volume = 0.2
let deepTone = sine(40, 0.3, count: 44_100)
let deepInCar: Double = level(processed(deepTone, loudCar), from: 22_050) - level(deepTone, from: 22_050)
expect(abs(deepInCar + 1) < 0.05, "in the car Loudness dinamica stays off, the car's knob sets the level (40 Hz: \(deepInCar) dB)")

var roadOn = everySeat
roadOn.roadNoise = true
for (input, expected) in [(-50.0, -43.0), (-40.0, -33.0), (-10.0, -13.0), (-6.0, -11.0)] {
    let tone = sine(1_000, pow(10, input / 20) * 2.0.squareRoot(), count: 88_200)
    let out = level(processed(tone, roadOn), from: 66_150)
    expect(abs(out - expected) < 0.5, "with the road's noise, at \(Int(input)) dB a song comes out at \(out) dB (about \(Int(expected)), 1 dB of it headroom)")
}
var nightInCar = roadOn
nightInCar.nightMode = true
let quietAmplitude: Double = pow(10, -50.0 / 20) * 2.0.squareRoot()
let nightQuiet: Double = level(processed(sine(1_000, quietAmplitude, count: 88_200), nightInCar), from: 66_150)
expect(abs(nightQuiet + 41) < 0.5, "with Modalità notte on too, the night's stronger curve applies (-50 dB comes out at \(nightQuiet))")

print(failures == 0 ? "SoundCheck: all checks passed" : "SoundCheck: \(failures) failed")
exit(failures == 0 ? 0 : 1)
