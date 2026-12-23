// See run.sh. The files are made here, with the system's own encoders.
import AVFoundation
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

/// Noise and a tone, on exact steps of `bits`, so a lossless file can give back every one of them.
func signal(rate: Double, seconds: Double, bits: Int) -> AVAudioPCMBuffer {
    let format = AVAudioFormat(standardFormatWithSampleRate: rate, channels: 2)!
    let frames = Int(rate * seconds), scale = Double(1 << (bits - 1))
    let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frames))!
    buffer.frameLength = AVAudioFrameCount(frames)
    var noise: UInt32 = 77
    for i in 0..<frames {
        noise = noise &* 1_664_525 &+ 1_013_904_223
        let rough = Double(noise >> 8) / Double(1 << 24) * 2 - 1
        let tone = 0.4 * sin(2 * .pi * 440 * Double(i) / rate)
        buffer.floatChannelData![0][i] = Float(((tone + 0.05 * rough) * scale).rounded() / scale)
        buffer.floatChannelData![1][i] = Float(((0.5 * tone - 0.05 * rough) * scale).rounded() / scale)
    }
    return buffer
}

func write(_ buffer: AVAudioPCMBuffer, to url: URL, settings: [String: Any]) throws {
    var all = settings
    all[AVSampleRateKey] = buffer.format.sampleRate
    all[AVNumberOfChannelsKey] = 2
    let file = try AVAudioFile(forWriting: url, settings: all, commonFormat: .pcmFormatFloat32, interleaved: false)
    try file.write(from: buffer)
}

/// A 16-bit 44.1 kHz FLAC as a CD's rip is, written by hand (each sample as it is, no compression):
/// the depth the system's encoder gives a file made from floating point isn't the one asked for here.
func flac16(_ buffer: AVAudioPCMBuffer) -> Data {
    let frames = Int(buffer.frameLength), block = 4_096
    func big(_ value: Int, _ bytes: Int) -> [UInt8] { (0..<bytes).map { UInt8(truncatingIfNeeded: value >> (8 * (bytes - 1 - $0))) } }
    var out: [UInt8] = Array("fLaC".utf8) + [0x80] + big(34, 3) + big(block, 2) + big(block, 2) + big(0, 6)
    // 20 bits of rate, 3 of channels - 1, 5 of depth - 1, 36 of length; then no checksum of the samples.
    out += big(44_100 << 44 | 1 << 41 | 15 << 36 | frames, 8) + [UInt8](repeating: 0, count: 16)
    for (number, start) in stride(from: 0, to: frames, by: block).enumerated() {
        let count = min(block, frames - start)
        var frame: [UInt8] = [0xFF, 0xF8, count == block ? 0xC9 : 0x79, 0x18]
        frame += number < 0x80 ? [UInt8(number)] : [0xC0 | UInt8(number >> 6), 0x80 | UInt8(number & 0x3F)]
        if count != block { frame += big(count - 1, 2) }
        var crc8: UInt8 = 0
        for byte in frame {
            crc8 ^= byte
            for _ in 0..<8 { crc8 = crc8 & 0x80 != 0 ? crc8 << 1 ^ 0x07 : crc8 << 1 }
        }
        frame.append(crc8)
        for channel in 0..<2 {
            frame.append(0x02)
            for i in start..<(start + count) { frame += big(Int(buffer.floatChannelData![channel][i] * 32_768), 2) }
        }
        var crc16: UInt16 = 0
        for byte in frame {
            crc16 ^= UInt16(byte) << 8
            for _ in 0..<8 { crc16 = crc16 & 0x8000 != 0 ? crc16 << 1 ^ 0x8005 : crc16 << 1 }
        }
        out += frame + big(Int(crc16), 2)
    }
    return Data(out)
}

/// Everything from `start` on (at most `limit` frames), read in uneven pieces.
func read(_ source: EngineSource, from start: Int, limit: Int = .max) throws -> [[Float]] {
    try source.seek(to: start)
    var out: [[Float]] = [[], []]
    var left = [Float](repeating: 0, count: 5_000), right = left
    var piece = 0
    while out[0].count < limit {
        piece += 1
        let count = try source.read(&left, &right, count: min(limit - out[0].count, [4_096, 1, 777, 5_000][piece % 4]))
        if count == 0 { break }
        out[0] += left[..<count]
        out[1] += right[..<count]
    }
    return out
}

func largest(_ a: ArraySlice<Float>, _ b: ArraySlice<Float>) -> Float {
    zip(a, b).reduce(0) { max($0, abs($1.0 - $1.1)) }
}

@main
struct EngineFilesCheck {
    static func main() async {
        let folder = FileManager.default.temporaryDirectory.appending(path: "engine-files-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }

        let lossless: [(name: String, rate: Double, bits: Int, label: String, settings: [String: Any])] = [
            ("cd.flac", 44_100, 16, "FLAC 16 bit / 44.1 kHz", [:]),
            ("studio.flac", 96_000, 24, "FLAC 24 bit / 96 kHz", [AVFormatIDKey: kAudioFormatFLAC, AVEncoderBitDepthHintKey: 24]),
            ("studio.m4a", 48_000, 24, "ALAC 24 bit / 48 kHz", [AVFormatIDKey: kAudioFormatAppleLossless, AVEncoderBitDepthHintKey: 24]),
            ("cd.wav", 44_100, 16, "PCM 16 bit / 44.1 kHz", [AVFormatIDKey: kAudioFormatLinearPCM, AVLinearPCMBitDepthKey: 16,
                                                            AVLinearPCMIsFloatKey: false, AVLinearPCMIsBigEndianKey: false]),
        ]
        for kind in lossless {
            do {
                let url = folder.appending(path: kind.name), made = signal(rate: kind.rate, seconds: 3, bits: kind.bits)
                if kind.settings.isEmpty { try flac16(made).write(to: url) } else { try write(made, to: url, settings: kind.settings) }
                let frames = Int(made.frameLength)
                let wanted = (0..<2).map { Array(UnsafeBufferPointer(start: made.floatChannelData![$0], count: frames)) }
                let source = try EngineAudioFile(url)
                var exact = true
                for start in [0, 1, 4_095, 50_001, frames - 100] {
                    let got = try read(source, from: start)
                    exact = exact && got[0] == Array(wanted[0][start...]) && got[1] == Array(wanted[1][start...])
                }
                expect(exact, "\(kind.name): every sample as it was, from five places")
                let playable = try await EnginePlayable.file(url, label: nil)
                expect(playable.label == "\(kind.label) · offline" && playable.rate == kind.rate && abs((playable.seconds ?? 0) - 3) < 0.001,
                       "\(kind.name): \(playable.label), \(playable.seconds ?? 0) s")
            } catch {
                expect(false, "\(kind.name): \(error)")
            }
        }

        // Compressed: from any place the samples of a straight read, by both readers.
        do {
            let url = folder.appending(path: "song.m4a")
            try write(signal(rate: 44_100, seconds: 6, bits: 16), to: url,
                      settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVEncoderBitRateKey: 128_000])
            let readers: [(String, EngineSource)] = [("AVAudioFile", try EngineAudioFile(url)), ("AVAssetReader", try await asset(url))]
            for (name, source) in readers {
                let whole = try read(source, from: 0)
                var worst: Float = 0
                for start in [3_000, 44_100, 100_001, 200_000] {
                    let got = try read(source, from: start, limit: 20_000)
                    worst = max(worst, got[0].count == 20_000 ? largest(got[0][...], whole[0][start..<(start + 20_000)]) : 1)
                }
                expect(abs(Double(whole[0].count) / 44_100 - 6) < 0.1 && worst < 1e-4,
                       "AAC with \(name): \(whole[0].count) frames, the same from any place (largest difference \(worst))")
            }
        } catch {
            expect(false, "AAC: \(error)")
        }

        // What isn't music is refused, not played as noise.
        let text = folder.appending(path: "not-music.flac")
        try? Data(repeating: 65, count: 20_000).write(to: text)
        expect((try? await EnginePlayable.file(text, label: nil)) == nil, "a file that isn't audio is refused")

        print(failures == 0 ? "EngineFilesCheck: all checks passed" : "EngineFilesCheck: \(failures) failed")
        exit(failures == 0 ? 0 : 1)
    }

    /// Opened away from the tasks' threads, as the engine does (it waits for the media framework).
    static func asset(_ url: URL) async throws -> EngineSource {
        try await withCheckedThrowingContinuation { continuation in
            DispatchQueue.global().async { continuation.resume(with: Result { try EngineAssetFile(url) as EngineSource }) }
        }
    }
}
