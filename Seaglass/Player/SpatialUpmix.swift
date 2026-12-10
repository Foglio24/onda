import AVFoundation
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
struct SpatialUpmixer {
    /// The file's channels, in the order of the MPEG 5.0 "D" layout.
    static let channelCount = 5
    static let center = 0, left = 1, right = 2, leftSurround = 3, rightSurround = 4

    private let centerGain: Double, frontVoice: Double, surround: Double, direct: Double
    private let highPass: Biquad, lowPass: Biquad, directLowPass: Biquad
    private var highPassMemory = (0.0, 0.0), lowPassMemory = (0.0, 0.0), directMemory = (0.0, 0.0)
    private var leftDelay: Delay, rightDelay: Delay, directDelay: Delay
    private var leftDiffusers: (Allpass, Allpass), rightDiffusers: (Allpass, Allpass)

    init(sampleRate: Double, width: Float) {
        let width = Double(max(0, min(1, width)))
        // The share of the voice's middle that goes to the centre; the rest stays in front, with the
        // power kept (centre and front together carry what the two fronts carried).
        let share = 0.75 + 0.2 * width
        centerGain = share * 2.0.squareRoot() * 0.85
        frontVoice = (1 - share * share).squareRoot()
        surround = 1.1 * width
        direct = 0.3 * width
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
                          count: Int, output: [UnsafeMutablePointer<Float>]) {
        guard output.count >= Self.channelCount else { return }
        // The filters' memory in locals for the loop, written back after it.
        var (highPass1, highPass2) = highPassMemory, (lowPass1, lowPass2) = lowPassMemory
        var (direct1, direct2) = directMemory
        defer {
            highPassMemory = (highPass1, highPass2)
            lowPassMemory = (lowPass1, lowPass2)
            directMemory = (direct1, direct2)
        }
        for frame in 0..<count {
            let voiceLeft = Double(vocals.0[frame]), voiceRight = Double(vocals.1[frame])
            let left = Double(instrumental.0[frame]), right = Double(instrumental.1[frame])
            let voiceMiddle = (voiceLeft + voiceRight) / 2, voiceSide = (voiceLeft - voiceRight) / 2
            let middle = (left + right) / 2, side = (left - right) / 2

            var ambience = highPass.run(side + 0.6 * voiceSide, &highPass1, &highPass2)
            ambience = lowPass.run(ambience, &lowPass1, &lowPass2)
            let filtered = directLowPass.run(middle, &direct1, &direct2)
            let room = directDelay.run(filtered) * direct
            var rearLeft = leftDelay.run(ambience + room)
            rearLeft = leftDiffusers.0.run(rearLeft)
            rearLeft = leftDiffusers.1.run(rearLeft)
            var rearRight = rightDelay.run(-ambience + room)
            rearRight = rightDiffusers.0.run(rearRight)
            rearRight = rightDiffusers.1.run(rearRight)

            output[Self.center][frame] = softClip(Float(centerGain * voiceMiddle))
            output[Self.left][frame] = softClip(Float(left + frontVoice * voiceMiddle + voiceSide))
            output[Self.right][frame] = softClip(Float(right + frontVoice * voiceMiddle - voiceSide))
            output[Self.leftSurround][frame] = softClip(Float(surround * rearLeft))
            output[Self.rightSurround][frame] = softClip(Float(surround * rearRight))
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

/// Makes and keeps the songs' five-channel files (AAC, 320 kbps): from the karaoke's stems, on the
/// device, once per song and width. The files are a cache: the oldest go beyond `cacheLimit`.
enum SpatialRenderer {
    /// Bumped when the remix changes, so files made by an earlier one are made again.
    static let version = 1
    static let cacheLimit: Int64 = 600 << 20
    static var label: String { String(localized: "Spazio Seaglass") + " · 5.0" }

    enum RenderError: Error { case unreadableStems, unwritable }

    static func file(for videoId: String, width: Float, in folder: URL) -> URL {
        folder.appending(path: "\(videoId)-w\(Int((width * 10).rounded()))-v\(version).m4a")
    }

    static func cachedFile(for videoId: String, width: Float, in folder: URL) -> URL? {
        let url = file(for: videoId, width: width, in: folder)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    /// Whether a file is one of these (the song playing from its five-channel file).
    static func isSpatialFile(_ url: URL, in folder: URL) -> Bool {
        url.isFileURL && url.deletingLastPathComponent().standardizedFileURL.path == folder.standardizedFileURL.path
    }

    /// Reads the two stems and writes the five channels to `destination` (through a temporary file
    /// that replaces it only once complete). Slow: not on the main thread.
    static func render(vocals: URL, instrumental: URL, to destination: URL, width: Float) throws {
        let voice = try AVAudioFile(forReading: vocals)
        let music = try AVAudioFile(forReading: instrumental)
        let format = voice.processingFormat
        guard format.channelCount == 2, music.processingFormat.channelCount == 2,
              music.processingFormat.sampleRate == format.sampleRate,
              let layout = AVAudioChannelLayout(layoutTag: kAudioChannelLayoutTag_MPEG_5_0_D) else {
            throw RenderError.unreadableStems
        }
        let layoutData = Data(bytes: layout.layout, count: MemoryLayout<AudioChannelLayout>.size)
        let temporary = destination.deletingLastPathComponent().appending(path: ".\(UUID().uuidString).m4a")
        var output: AVAudioFile? = try AVAudioFile(forWriting: temporary, settings: [
            AVFormatIDKey: kAudioFormatMPEG4AAC,
            AVSampleRateKey: format.sampleRate,
            AVNumberOfChannelsKey: SpatialUpmixer.channelCount,
            AVEncoderBitRateKey: 320_000,
            AVChannelLayoutKey: layoutData,
        ], commonFormat: .pcmFormatFloat32, interleaved: false)
        defer { try? FileManager.default.removeItem(at: temporary) }
        let chunk: AVAudioFrameCount = 32_768
        guard let writer = output,
              let voiceBuffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: chunk),
              let musicBuffer = AVAudioPCMBuffer(pcmFormat: music.processingFormat, frameCapacity: chunk),
              let outBuffer = AVAudioPCMBuffer(pcmFormat: writer.processingFormat, frameCapacity: chunk),
              writer.processingFormat.channelCount == AVAudioChannelCount(SpatialUpmixer.channelCount) else {
            throw RenderError.unwritable
        }
        var upmixer = SpatialUpmixer(sampleRate: format.sampleRate, width: width)
        // Until the shorter stem ends (they are the same length; reading past the end isn't asked for).
        while voice.framePosition < voice.length, music.framePosition < music.length {
            try Task.checkCancellation()
            try voice.read(into: voiceBuffer, frameCount: chunk)
            try music.read(into: musicBuffer, frameCount: chunk)
            let count = Int(min(voiceBuffer.frameLength, musicBuffer.frameLength))
            guard count > 0, let v = voiceBuffer.floatChannelData, let m = musicBuffer.floatChannelData,
                  let out = outBuffer.floatChannelData else { break }
            let channels = (0..<SpatialUpmixer.channelCount).map { out[$0] }
            upmixer.process(vocals: (UnsafePointer(v[0]), UnsafePointer(v[1])),
                            instrumental: (UnsafePointer(m[0]), UnsafePointer(m[1])), count: count, output: channels)
            outBuffer.frameLength = AVAudioFrameCount(count)
            try writer.write(from: outBuffer)
        }
        // Closing the file finalizes it.
        autoreleasepool { output = nil }
        try? FileManager.default.removeItem(at: destination)
        try FileManager.default.moveItem(at: temporary, to: destination)
    }

    /// `render`, off the caller's thread, once per file: a song asked for twice at the same time (as
    /// the next song, then as the one playing) is written once, and both wait for it.
    static func renderOnce(vocals: URL, instrumental: URL, to destination: URL, width: Float) async throws {
        try await Renders.shared.render(vocals: vocals, instrumental: instrumental, to: destination, width: width)
    }

    private actor Renders {
        static let shared = Renders()
        private var running: [URL: Task<Void, Error>] = [:]

        func render(vocals: URL, instrumental: URL, to destination: URL, width: Float) async throws {
            if FileManager.default.fileExists(atPath: destination.path) { return }
            if let task = running[destination] { return try await task.value }
            let task = Task.detached(priority: .utility) {
                try SpatialRenderer.render(vocals: vocals, instrumental: instrumental, to: destination, width: width)
            }
            running[destination] = task
            defer { running[destination] = nil }
            try await task.value
        }
    }

    /// Keeps the folder under `cacheLimit`, the files least recently played going first.
    static func trimCache(in folder: URL, limit: Int64 = cacheLimit) {
        let keys: Set<URLResourceKey> = [.fileSizeKey, .contentModificationDateKey]
        let files = ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: Array(keys))) ?? [])
            .filter { $0.pathExtension == "m4a" && !$0.lastPathComponent.hasPrefix(".") }
        var entries = files.map { url -> (url: URL, size: Int64, date: Date) in
            let values = try? url.resourceValues(forKeys: keys)
            return (url, Int64(values?.fileSize ?? 0), values?.contentModificationDate ?? .distantPast)
        }
        var total = entries.reduce(0) { $0 + $1.size }
        entries.sort { $0.date < $1.date }
        for entry in entries where total > limit {
            try? FileManager.default.removeItem(at: entry.url)
            total -= entry.size
        }
    }
}
