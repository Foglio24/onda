import AudioToolbox
import AVFoundation
import Foundation

/// A song's file read by the system's decoders (FLAC, ALAC, WAV, AIFF, MP3, AAC, Opus in CAF…), as floating
/// point at the file's own rate: a 24-bit file comes out with every one of its bits.
final class EngineAudioFile: EngineSource {
    let sampleRate: Double
    private let file: AVAudioFile
    private let buffer: AVAudioPCMBuffer
    private let isMono: Bool
    /// Frames still to be thrown away: a compressed file is read from a little before, as its decoder needs
    /// the packets before a place to get it right.
    private var ahead = 0
    private static let runUp = 8_192

    /// What a file holds, for the format shown and to choose the engine's rate.
    struct Info: Sendable {
        let rate: Double
        let seconds: Double
        /// "FLAC", "ALAC", "AAC"…
        let format: String
        /// A lossless file's depth.
        let bits: Int?

        /// "FLAC 24 bit / 96 kHz".
        var label: String {
            let kilohertz = String(format: "%g kHz", rate / 1_000)
            return bits.map { "\(format) \($0) bit / \(kilohertz)" } ?? "\(format) \(kilohertz)"
        }
    }

    init(_ url: URL) throws {
        file = try AVAudioFile(forReading: url, commonFormat: .pcmFormatFloat32, interleaved: false)
        let format = file.processingFormat
        guard Self.isPlayable(file) else { throw EngineError.unsupported("\(Self.name(of: file)), \(format.channelCount) ch") }
        guard file.length > 0, format.sampleRate > 0,
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 8_192) else {
            throw EngineError.unreadable(url.lastPathComponent)
        }
        self.buffer = buffer
        sampleRate = format.sampleRate
        isMono = format.channelCount == 1
    }

    /// The file's facts, or why the engine doesn't play it. Reads only its header.
    static func info(of url: URL) throws -> Info {
        let file = try AVAudioFile(forReading: url)
        guard isPlayable(file) else {
            throw EngineError.unsupported("\(name(of: file)), \(file.processingFormat.channelCount) ch")
        }
        let rate = file.processingFormat.sampleRate
        guard file.length > 0, rate > 0 else { throw EngineError.unreadable(url.lastPathComponent) }
        return Info(rate: rate, seconds: Double(file.length) / rate, format: name(of: file), bits: flacDepth(of: url) ?? depth(of: file))
    }

    /// Mono and stereo. Dolby is the system player's: it has more channels, and places them in space.
    private static func isPlayable(_ file: AVAudioFile) -> Bool {
        let id = file.fileFormat.streamDescription.pointee.mFormatID
        return (1...2).contains(file.processingFormat.channelCount)
            && ![kAudioFormatAC3, kAudioFormatEnhancedAC3].contains(id)
    }

    private static func name(of file: AVAudioFile) -> String {
        switch file.fileFormat.streamDescription.pointee.mFormatID {
        case kAudioFormatFLAC: return "FLAC"
        case kAudioFormatAppleLossless: return "ALAC"
        case kAudioFormatLinearPCM: return "PCM"
        case kAudioFormatMPEGLayer3: return "MP3"
        case kAudioFormatOpus: return "Opus"
        case kAudioFormatAC3, kAudioFormatEnhancedAC3: return "Dolby"
        case kAudioFormatMPEG4AAC, kAudioFormatMPEG4AAC_HE, kAudioFormatMPEG4AAC_HE_V2, kAudioFormatMPEG4AAC_LD: return "AAC"
        default: return "Audio"
        }
    }

    /// A FLAC file's own word for its depth, in its first block (STREAMINFO).
    static func flacDepth(of url: URL) -> Int? {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        guard let head = try? handle.read(upToCount: 22), head.count == 22, head.prefix(4) == Data("fLaC".utf8),
              head[4] & 0x7F == 0 else { return nil }
        // Five bits, across two bytes, after the rate (20 bits) and the channels (3).
        return Int((head[20] & 1) << 4 | head[21] >> 4) + 1
    }

    private static func depth(of file: AVAudioFile) -> Int? {
        let format = file.fileFormat.streamDescription.pointee
        switch format.mFormatID {
        case kAudioFormatLinearPCM:
            return format.mBitsPerChannel > 0 ? Int(format.mBitsPerChannel) : nil
        case kAudioFormatFLAC, kAudioFormatAppleLossless:
            // Both say the depth of what they were made from in their flags.
            switch format.mFormatFlags {
            case kAppleLosslessFormatFlag_16BitSourceData: return 16
            case kAppleLosslessFormatFlag_20BitSourceData: return 20
            case kAppleLosslessFormatFlag_24BitSourceData: return 24
            case kAppleLosslessFormatFlag_32BitSourceData: return 32
            default: return nil
            }
        default:
            return nil
        }
    }

    func seek(to frame: Int) throws {
        let target = min(max(0, frame), Int(file.length))
        let isCompressed = file.fileFormat.streamDescription.pointee.mFormatID != kAudioFormatLinearPCM
        ahead = isCompressed ? min(target, Self.runUp) : 0
        file.framePosition = AVAudioFramePosition(target - ahead)
    }

    func read(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        while ahead > 0 {
            guard try fill(ahead) > 0 else { return 0 }
            ahead -= Int(buffer.frameLength)
        }
        let got = try fill(count)
        guard got > 0, let channels = buffer.floatChannelData else { return 0 }
        left.update(from: channels[0], count: got)
        right.update(from: channels[isMono ? 0 : 1], count: got)
        return got
    }

    /// The next frames into the buffer, at most `count`; 0 at the end.
    private func fill(_ count: Int) throws -> Int {
        guard file.framePosition < file.length else { return 0 }
        do {
            try file.read(into: buffer, frameCount: AVAudioFrameCount(min(count, Int(buffer.frameCapacity))))
        } catch {
            // A length that was only estimated (some MP3s): the file ends a little before it says.
            if Double(file.length - file.framePosition) < 2 * sampleRate { return 0 }
            throw error
        }
        return Int(buffer.frameLength)
    }
}

/// The files AVAudioFile doesn't open: YouTube's AAC comes in pieces (a fragmented MP4), which the media
/// framework reads.
final class EngineAssetFile: EngineSource {
    let sampleRate: Double
    let seconds: Double
    let format: String
    private let asset: AVURLAsset
    private let track: AVAssetTrack
    private var reader: AVAssetReader?
    private var output: AVAssetReaderTrackOutput?
    /// Interleaved samples read and not taken yet, and where in them the next one is.
    private var waiting: [Float] = []
    private var taken = 0
    /// The frame asked for, until the first samples say where they are.
    private var target: Int?
    private static let runUp = 0.2

    init(_ url: URL) throws {
        let asset = AVURLAsset(url: url)
        self.asset = asset
        // Waited for here and now: this runs on a queue of the engine's, never on a task's thread.
        final class Found: @unchecked Sendable {
            var track: AVAssetTrack?
            var format: AudioStreamBasicDescription?
            var length = 0.0
            var problem: Error?
        }
        let found = Found(), loaded = DispatchSemaphore(value: 0)
        Task.detached(priority: .userInitiated) {
            defer { loaded.signal() }
            do {
                guard let track = try await asset.loadTracks(withMediaType: .audio).first else { return }
                let (descriptions, range) = try await track.load(.formatDescriptions, .timeRange)
                found.format = descriptions.first.flatMap { CMAudioFormatDescriptionGetStreamBasicDescription($0)?.pointee }
                found.length = range.duration.seconds
                found.track = track
            } catch {
                found.problem = error
            }
        }
        loaded.wait()
        guard let track = found.track, let basic = found.format, basic.mSampleRate > 0 else {
            throw found.problem ?? EngineError.unreadable(url.lastPathComponent)
        }
        self.track = track
        guard basic.mChannelsPerFrame <= 2, basic.mFormatID != kAudioFormatAC3, basic.mFormatID != kAudioFormatEnhancedAC3 else {
            throw EngineError.unsupported("\(basic.mChannelsPerFrame) ch")
        }
        // HE-AAC may say the rate of its lower half.
        sampleRate = basic.mSampleRate < 32_000 ? basic.mSampleRate * 2 : basic.mSampleRate
        seconds = found.length.isFinite ? max(0, found.length) : 0
        format = basic.mFormatID == kAudioFormatMPEGLayer3 ? "MP3" : "AAC"
    }

    func seek(to frame: Int) throws {
        reader?.cancelReading()
        waiting.removeAll(keepingCapacity: true)
        taken = 0
        target = max(0, frame)
        let reader = try AVAssetReader(asset: asset)
        let from = max(0, Double(frame) / sampleRate - Self.runUp)
        reader.timeRange = CMTimeRange(start: CMTime(seconds: from, preferredTimescale: 1_000_000), end: .positiveInfinity)
        let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVLinearPCMBitDepthKey: 32,
            AVLinearPCMIsFloatKey: true,
            AVLinearPCMIsBigEndianKey: false,
            AVLinearPCMIsNonInterleaved: false,
            AVSampleRateKey: sampleRate,
            AVNumberOfChannelsKey: 2,
        ])
        output.alwaysCopiesSampleData = false
        guard reader.canAdd(output) else { throw EngineError.unreadable("output") }
        reader.add(output)
        guard reader.startReading() else { throw reader.error ?? EngineError.unreadable("reader") }
        self.reader = reader
        self.output = output
    }

    func read(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        if reader == nil { try seek(to: 0) }
        while waiting.count - taken < 2 {
            guard try fill() else { return 0 }
        }
        let got = min(count, (waiting.count - taken) / 2)
        for i in 0..<got {
            left[i] = waiting[taken + 2 * i]
            right[i] = waiting[taken + 2 * i + 1]
        }
        taken += 2 * got
        return got
    }

    /// The next samples; false at the end.
    private func fill() throws -> Bool {
        waiting.removeAll(keepingCapacity: true)
        taken = 0
        guard let reader, let output else { return false }
        guard let sample = output.copyNextSampleBuffer() else {
            if reader.status == .failed { throw reader.error ?? EngineError.unreadable("reader") }
            return false
        }
        guard let block = CMSampleBufferGetDataBuffer(sample) else { return true }
        let count = CMBlockBufferGetDataLength(block) / MemoryLayout<Float>.size
        guard count >= 2 else { return true }
        waiting = [Float](repeating: 0, count: count)
        let status = waiting.withUnsafeMutableBytes { bytes in
            CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: count * MemoryLayout<Float>.size,
                                       destination: bytes.baseAddress!)
        }
        guard status == noErr else { throw EngineError.unreadable("\(status)") }
        if let target {
            // It starts a little before what was asked for: the rest up to there is thrown away.
            let time = CMSampleBufferGetPresentationTimeStamp(sample).seconds
            let first = time.isFinite ? Int((time * sampleRate).rounded()) : 0
            let ahead = max(0, target - first)
            taken = min(count, 2 * ahead)
            self.target = first + count / 2 >= target ? nil : target
        }
        return true
    }
}

/// An Opus song as it comes in: the samples `OpusStream` decodes, waited for where they aren't there yet.
final class EngineStreamFile: EngineSource {
    let sampleRate = Double(OpusStream.sampleRate)
    private let stream: OpusStream
    private var handle: FileHandle?
    private var position = 0

    init(_ stream: OpusStream) { self.stream = stream }

    deinit { try? handle?.close() }

    func seek(to frame: Int) throws { position = max(0, frame) }

    func read(_ left: UnsafeMutablePointer<Float>, _ right: UnsafeMutablePointer<Float>, count: Int) throws -> Int {
        let decoded = try stream.decoded(through: position)
        let wanted = min(count, decoded.frames - position), channels = decoded.channels
        guard wanted > 0 else { return 0 }
        let handle = try handle ?? stream.openDecoded()
        self.handle = handle
        try handle.seek(toOffset: UInt64(stream.container.headerSize + position * 2 * channels))
        guard let data = try handle.read(upToCount: wanted * 2 * channels) else { throw EngineError.unreadable("stream") }
        let got = data.count / (2 * channels)
        guard got > 0 else { throw EngineError.unreadable("stream") }
        data.withUnsafeBytes { bytes in
            for i in 0..<got {
                left[i] = Float(Int16(littleEndian: bytes.loadUnaligned(fromByteOffset: i * 2 * channels, as: Int16.self))) / 32_768
                right[i] = channels == 1 ? left[i]
                    : Float(Int16(littleEndian: bytes.loadUnaligned(fromByteOffset: i * 4 + 2, as: Int16.self))) / 32_768
            }
        }
        position += got
        return got
    }
}

extension OpusPacketDecoder: OpusDecoding {}

/// What a song plays from on the engine: its file on the device, or its Opus stream, decoded whole as it comes
/// in or, for an episode or a long song, as it is heard.
struct EnginePlayable: Sendable {
    /// The file, or the stream's address (see `PlayerController.playingSource`).
    let url: URL
    let label: String
    let rate: Double
    /// Seconds of music, when known.
    let seconds: Double?
    let stream: OpusStream?
    var long: LongOpusStream?

    /// Its stream, if it is one, stops downloading.
    func cancel() {
        stream?.cancel()
        long?.cancel()
    }

    /// A file, once its header is read. Throws when the engine doesn't play it.
    static func file(_ url: URL, label: String?) async throws -> EnginePlayable {
        try await withCheckedThrowingContinuation { continuation in
            // Reading a header can wait for the disk, and for the media framework.
            DispatchQueue.global(qos: .userInitiated).async {
                continuation.resume(with: Result { try read(url, label: label) })
            }
        }
    }

    private static func read(_ url: URL, label: String?) throws -> EnginePlayable {
        do {
            let info = try EngineAudioFile.info(of: url)
            return EnginePlayable(url: url, label: label ?? "\(info.label) · offline", rate: info.rate, seconds: info.seconds, stream: nil)
        } catch let error as EngineError {
            if case .unsupported = error { throw error }
        } catch {}
        let asset = try EngineAssetFile(url)
        return EnginePlayable(url: url, label: label ?? "\(asset.format) · offline", rate: asset.sampleRate, seconds: asset.seconds, stream: nil)
    }

    static func stream(_ stream: OpusStream, label: String) -> EnginePlayable {
        EnginePlayable(url: stream.playbackURL, label: label, rate: Double(OpusStream.sampleRate), seconds: nil, stream: stream)
    }

    /// Its head is there already (`LongOpusStream.open`).
    static func long(_ stream: LongOpusStream, label: String) -> EnginePlayable {
        EnginePlayable(url: stream.id, label: label, rate: 48_000, seconds: stream.seconds, stream: nil, long: stream)
    }

    func song(trackID: String, gain: Float) -> EngineSong {
        if let long {
            return EngineSong(trackID: trackID, segment: EngineSegment(file: url, open: {
                [EngineLongFile(long) { try OpusPacketDecoder(channels: $0, preSkip: $1, framesPerPacket: $2) }]
            }, gain: gain))
        }
        guard let stream else { return .file(url, trackID: trackID, gain: gain) }
        return EngineSong(trackID: trackID, segment: EngineSegment(file: url, open: { [EngineStreamFile(stream)] }, gain: gain))
    }
}

extension EngineSong {
    static func open(_ url: URL) throws -> EngineSource {
        do {
            return try EngineAudioFile(url)
        } catch let error as EngineError {
            if case .unsupported = error { throw error }
        } catch {}
        return try EngineAssetFile(url)
    }

    /// A song played from its file.
    static func file(_ url: URL, trackID: String, gain: Float) -> EngineSong {
        EngineSong(trackID: trackID, segment: EngineSegment(file: url, open: { [try open(url)] }, gain: gain))
    }
}
