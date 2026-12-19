// Checks Seaglass's five-channel remix. Run from the repository root: bash Tools/SpatialCheck/run.sh
import AVFoundation
import Foundation

// SoundProcessing.swift (softClip) reads its switches from these keys; the app's Preferences holds them.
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
func rms(_ x: [Float], from start: Int = 2_000) -> Double {
    let part = x[min(start, x.count)...]
    return (part.reduce(0.0) { $0 + Double($1) * Double($1) } / Double(max(1, part.count))).squareRoot()
}
let rate = 44_100.0
let count = 44_100
func sine(_ frequency: Double, _ amplitude: Float = 0.5) -> [Float] {
    (0..<count).map { amplitude * Float(sin(2 * .pi * frequency * Double($0) / rate)) }
}
/// Repeatable white noise (a linear congruential generator), 0.3 RMS.
func noise(seed: UInt64) -> [Float] {
    var state = seed
    return (0..<count).map { _ in
        state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
        let uniform = Double(state >> 11) / Double(1 << 53)
        return Float((uniform - 0.5) * 0.3 * 12.0.squareRoot())
    }
}
let silence = [Float](repeating: 0, count: count)

/// The five channels for two stems, in blocks of `block` frames.
func upmix(vocals: ([Float], [Float]), instrumental: ([Float], [Float]), width: Float = 0.7, block: Int = count) -> [[Float]] {
    var upmixer = SpatialUpmixer(sampleRate: rate, width: width)
    var output = [[Float]](repeating: [Float](repeating: 0, count: count), count: SpatialUpmixer.channelCount)
    var start = 0
    while start < count {
        let length = min(block, count - start)
        let pointers = (0..<SpatialUpmixer.channelCount).map { _ in UnsafeMutablePointer<Float>.allocate(capacity: length) }
        vocals.0[start...].withUnsafeBufferPointer { vl in vocals.1[start...].withUnsafeBufferPointer { vr in
            instrumental.0[start...].withUnsafeBufferPointer { il in instrumental.1[start...].withUnsafeBufferPointer { ir in
                upmixer.process(vocals: (vl.baseAddress!, vr.baseAddress!), instrumental: (il.baseAddress!, ir.baseAddress!),
                                count: length, output: pointers)
            } }
        } }
        for channel in 0..<SpatialUpmixer.channelCount {
            for frame in 0..<length { output[channel][start + frame] = pointers[channel][frame] }
            pointers[channel].deallocate()
        }
        start += length
    }
    return output
}
let C = SpatialUpmixer.center, L = SpatialUpmixer.left, R = SpatialUpmixer.right
let Ls = SpatialUpmixer.leftSurround, Rs = SpatialUpmixer.rightSurround

// The voice, in the middle: to the centre, little left in front, nothing behind.
let voice = sine(440)
var out = upmix(vocals: (voice, voice), instrumental: (silence, silence))
expect(abs(db(rms(out[C])) - db(rms(voice))) < 1.5, "a centred voice goes to the centre (\(db(rms(out[C]))) dB, from \(db(rms(voice))))")
expect(db(rms(out[C])) - db(rms(out[L])) > 5, "with little of it left in front")
expect(rms(out[Ls]) < 1e-6 && rms(out[Rs]) < 1e-6, "and nothing of it behind")

// An instrument on the left only: on the left in front, never on the right or in the centre; its
// ambience behind, at a lower level, the two rears decorrelated.
let guitar = noise(seed: 7)
out = upmix(vocals: (silence, silence), instrumental: (guitar, silence))
expect(rms(out[R]) == 0 && rms(out[C]) == 0, "an instrument on the left doesn't reach the right or the centre")
expect(abs(db(rms(out[L])) - db(rms(guitar))) < 0.01, "and stays in front, as it was")
let rear = db(rms(out[Ls])) - db(rms(guitar))
expect((-20 ... -6).contains(rear), "its ambience goes behind, \(rear) dB under it")
let product = zip(out[Ls], out[Rs]).dropFirst(2_000).reduce(0.0) { $0 + Double($1.0) * Double($1.1) }
let correlation = product / (rms(out[Ls]) * rms(out[Rs]) * Double(count - 2_000))
expect(abs(correlation) < 0.3, "the two rears don't repeat each other (correlation \(correlation))")

// A narrow mix: same on both fronts, a little behind.
out = upmix(vocals: (silence, silence), instrumental: (guitar, guitar))
expect(out[L] == out[R] && rms(out[C]) == 0, "a mono mix stays the same on the two fronts")
expect(db(rms(out[Ls])) - db(rms(out[L])) < -15, "with only a touch of room behind")

// The bass stays in front: the rears get the side of the mix above 120 Hz.
let low = sine(50), mid = sine(2_000)
let bassRear = db(rms(upmix(vocals: (silence, silence), instrumental: (low, low.map { -$0 }), width: 1)[Ls]))
let midRear = db(rms(upmix(vocals: (silence, silence), instrumental: (mid, mid.map { -$0 }), width: 1)[Ls]))
expect(midRear - bassRear > 10, "behind, the bass is \(midRear - bassRear) dB under the middle")

// Width 0: nothing behind. Full scale: nothing over it. Any block size: the same.
out = upmix(vocals: (voice, voice), instrumental: (guitar, silence), width: 0)
expect(rms(out[Ls]) == 0 && rms(out[Rs]) == 0, "at the smallest width nothing goes behind")
let square = (0..<count).map { Float(sin(2 * .pi * 100 * Double($0) / rate) >= 0 ? 1 : -1) }
out = upmix(vocals: (square, square), instrumental: (square, square.map { -$0 }), width: 1)
expect(out.allSatisfy { channel in channel.allSatisfy { abs($0) <= 1 } }, "at full scale no channel goes over it")
let whole = upmix(vocals: (voice, voice), instrumental: (guitar, noise(seed: 3)))
let pieces = upmix(vocals: (voice, voice), instrumental: (guitar, noise(seed: 3)), block: 1_000)
expect(whole == pieces, "blocks of any size give the same remix")

// A real file: two stems in, five AAC channels out, read back.
func writeStem(_ left: [Float], _ right: [Float], to url: URL) throws {
    let file = try AVAudioFile(forWriting: url, settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: rate,
                                                         AVNumberOfChannelsKey: 2, AVEncoderBitRateKey: 256_000],
                               commonFormat: .pcmFormatFloat32, interleaved: false)
    guard let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(left.count)),
          let channels = buffer.floatChannelData else { return }
    for index in left.indices {
        channels[0][index] = left[index]
        channels[1][index] = right[index]
    }
    buffer.frameLength = AVAudioFrameCount(left.count)
    try file.write(from: buffer)
}
let folder = FileManager.default.temporaryDirectory.appending(path: "seaglass-spatial-\(UUID().uuidString)")
try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
defer { try? FileManager.default.removeItem(at: folder) }
let vocalsURL = folder.appending(path: "vocals.m4a"), musicURL = folder.appending(path: "music.m4a")
let destination = SpatialRenderer.file(for: "abc", width: 0.7, in: folder)
do {
    let quiet = guitar.map { $0 * 0.6 }
    try writeStem(voice.map { $0 * 0.8 }, voice.map { $0 * 0.8 }, to: vocalsURL)
    try writeStem(quiet, noise(seed: 11).map { $0 * 0.6 }, to: musicURL)
    try SpatialRenderer.render(vocals: vocalsURL, instrumental: musicURL, to: destination, width: 0.7)
    let made = try AVAudioFile(forReading: destination)
    expect(made.processingFormat.channelCount == 5, "the file has five channels (\(made.processingFormat.channelCount))")
    expect(abs(Double(made.length) - Double(count)) < 4_096, "and the song's length (\(made.length) frames of \(count))")
    if let buffer = AVAudioPCMBuffer(pcmFormat: made.processingFormat, frameCapacity: AVAudioFrameCount(made.length)),
       (try? made.read(into: buffer)) != nil, let channels = buffer.floatChannelData, buffer.format.channelCount == 5 {
        let length = Int(buffer.frameLength)
        let channel = { (index: Int) in Array(UnsafeBufferPointer(start: channels[index], count: length)) }
        expect(rms(channel(C)) > 0.1, "the voice is in its centre channel (\(rms(channel(C))) RMS)")
        expect(rms(channel(Ls)) > 0.003 && rms(channel(Rs)) > 0.003, "and the ambience behind")
    } else {
        expect(false, "the file is read back")
    }
    expect(SpatialRenderer.cachedFile(for: "abc", width: 0.7, in: folder) == destination
           && SpatialRenderer.cachedFile(for: "abc", width: 0.5, in: folder) == nil, "a file is found again for its width only")
    expect(SpatialRenderer.isSpatialFile(destination, in: folder) && !SpatialRenderer.isSpatialFile(vocalsURL.deletingLastPathComponent().deletingLastPathComponent(), in: folder),
           "a five-channel file is told from the others by its folder")
    // Asked for twice at once (as the next song, then as the one playing): written once, both wait for it.
    try FileManager.default.removeItem(at: destination)
    final class Outcome: @unchecked Sendable {
        let lock = NSLock()
        var failures = 0
        var error = ""
    }
    let outcome = Outcome()
    let group = DispatchGroup()
    for _ in 0..<2 {
        group.enter()
        Task.detached {
            do {
                try await SpatialRenderer.renderOnce(vocals: vocalsURL, instrumental: musicURL, to: destination, width: 0.7)
            } catch {
                outcome.lock.withLock {
                    outcome.failures += 1
                    outcome.error = "\(error)"
                }
            }
            group.leave()
        }
    }
    group.wait()
    let leftovers = ((try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []).filter { $0.hasPrefix(".") }
    expect(outcome.failures == 0 && FileManager.default.fileExists(atPath: destination.path) && leftovers.isEmpty,
           "a remix asked for twice at once is made once (\(outcome.failures) failed \(outcome.error), \(leftovers.count) left over)")

    SpatialRenderer.trimCache(in: folder, limit: 0)
    expect(!FileManager.default.fileExists(atPath: destination.path), "the cache lets the oldest files go beyond its limit")
} catch {
    expect(false, "the five-channel file is made: \(error)")
}

print(failures == 0 ? "SpatialCheck: all checks passed" : "SpatialCheck: \(failures) failed")
exit(failures == 0 ? 0 : 1)
