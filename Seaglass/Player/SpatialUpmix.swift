import AVFoundation
import Foundation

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
        // The file's channels are in the order the remix has them.
        var upmixer = SpatialUpmixer(sampleRate: format.sampleRate, width: width)
        // Until the shorter stem ends (they are the same length; reading past the end isn't asked for).
        while voice.framePosition < voice.length, music.framePosition < music.length {
            try Task.checkCancellation()
            try voice.read(into: voiceBuffer, frameCount: chunk)
            try music.read(into: musicBuffer, frameCount: chunk)
            let count = Int(min(voiceBuffer.frameLength, musicBuffer.frameLength))
            guard count > 0, let v = voiceBuffer.floatChannelData, let m = musicBuffer.floatChannelData,
                  let out = outBuffer.floatChannelData else { break }
            upmixer.process(vocals: (UnsafePointer(v[0]), UnsafePointer(v[1])),
                            instrumental: (UnsafePointer(m[0]), UnsafePointer(m[1])), count: count, output: out)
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
