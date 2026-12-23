// The song of Tools/CutScene, half a minute of it, as YouTube has it: Opus in WebM and AAC in an MP4 with its
// index first. Usage: make <song.webm> <song.m4a>
import AVFoundation

@main
struct Make {
    static func main() async throws {
        let seconds = 30.0, song = signal(seconds)
        let opus = URL(fileURLWithPath: CommandLine.arguments[1]), aac = URL(fileURLWithPath: CommandLine.arguments[2])
        guard let encoded = encode(song) else { fatalError("no Opus encoder") }
        // A megabyte, for the app's first range (512 KB) to end halfway.
        let audio = encoded.packets.reduce(0) { $0 + $1.count }
        try webm(encoded.packets, preSkip: encoded.preSkip, duration: seconds, padding: max(0, (1 << 20) - audio) / encoded.packets.count)
            .write(to: opus)
        let plain = aac.deletingLastPathComponent().appending(path: "plain.m4a")
        try write(song, to: plain)
        guard let export = AVAssetExportSession(asset: AVURLAsset(url: plain), presetName: AVAssetExportPresetPassthrough) else {
            fatalError("no export")
        }
        export.shouldOptimizeForNetworkUse = true
        try? FileManager.default.removeItem(at: aac)
        try await export.export(to: aac, as: .m4a)
        let size = try Data(contentsOf: opus).count
        print("song: Opus \(size) bytes, its first 512 KB \(Int(seconds * Double(512 << 10) / Double(size))) s; AAC \(try Data(contentsOf: aac).count) bytes")
        guard size > 700_000 else { fatalError("the song is too small to be cut") }
    }

    /// Closed, with its index, once this returns.
    static func write(_ song: AVAudioPCMBuffer, to url: URL) throws {
        let file = try AVAudioFile(forWriting: url, settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: rate,
                                                               AVNumberOfChannelsKey: 2, AVEncoderBitRateKey: 128_000])
        try file.write(from: song)
    }
}
