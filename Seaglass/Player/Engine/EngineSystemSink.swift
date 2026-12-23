import AVFoundation
#if canImport(CoreAudio)
import CoreAudio // UnsafeMutableAudioBufferListPointer: AVFoundation brings it on iOS, not on a Mac
#endif
import Foundation

/// The system's own renderer of multichannel sound, fed with the songs around the listener: it places the
/// channels, follows the head on AirPods and applies the listener's own profile, as it does for any film.
/// One for each run of the sound (see `EngineQueue`).
final class EngineSystemSink: EngineSink, @unchecked Sendable {
    /// How long the last of it takes to die away.
    private static let fade = 0.04
    /// From when it is asked to start to when it does.
    private static let lead = 0.04

    private let renderer = AVSampleBufferAudioRenderer()
    private let synchronizer = AVSampleBufferRenderSynchronizer()
    private let format: CMAudioFormatDescription
    private let rate: Double
    /// Told when the renderer gives up (true: it can't play this at all).
    private let broke: @Sendable (Bool) -> Void
    private var observers: [NSObjectProtocol] = []
    private var hasFailed = false
    /// Where the system threw the rest away (another route): its clock goes on, but nothing of it was heard.
    private let lock = NSLock()
    private var thrownAway: Double?
    private let recording: Recording?

    init(rate: Double, tone: EngineTone, recordingIn folder: URL?, broke: @escaping @Sendable (Bool) -> Void) throws {
        // MPEG 5.1 "A": the order of `EngineSurround`'s channels.
        guard let layout = AVAudioChannelLayout(layoutTag: kAudioChannelLayoutTag_MPEG_5_1_A) else {
            throw EngineError.unsupported("5.1")
        }
        format = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: rate, interleaved: true, channelLayout: layout).formatDescription
        self.rate = rate
        self.broke = broke
        recording = folder.flatMap { Recording(in: $0, rate: rate) }
        renderer.allowedAudioSpatializationFormats = .multichannel
        // As a turntable: faster is higher.
        renderer.audioTimePitchAlgorithm = tone.keepsPitch ? .spectral : .varispeed
        // It would wait for more than is ever made ahead.
        synchronizer.delaysRateChangeUntilHasSufficientMediaData = false
        synchronizer.addRenderer(renderer)
        // Another route, or the system needing the output for itself: what it held is gone.
        observers.append(NotificationCenter.default.addObserver(
            forName: .AVSampleBufferAudioRendererWasFlushedAutomatically, object: renderer, queue: nil) { [weak self] note in
                let time = (note.userInfo?[AVSampleBufferAudioRendererFlushTimeKey] as? NSValue)?.timeValue.seconds
                self?.lost(at: time ?? .nan)
            })
        // Everything audio was thrown away and made anew by the system: this too.
        observers.append(NotificationCenter.default.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: nil) { [weak self] _ in
                let session = AVAudioSession.sharedInstance()
                try? session.setCategory(.playback, mode: .default)
                try? session.setActive(true)
                self?.lost(at: .nan)
            })
    }

    deinit { observers.forEach { NotificationCenter.default.removeObserver($0) } }

    private func lost(at time: Double) {
        let now = clock
        lock.withLock { if thrownAway == nil { thrownAway = time.isFinite ? min(now, max(0, time)) : now } }
        broke(false)
    }

    private var clock: Double {
        let time = synchronizer.currentTime().seconds
        return time.isFinite ? max(0, time) : 0
    }

    var heard: Double { lock.withLock { thrownAway } ?? clock }

    func take(_ sound: UnsafePointer<UnsafeMutablePointer<Float>>, frames: Int, at frame: Int) {
        if renderer.status == .failed {
            // Not when the system's audio starts anew: that is told above.
            if !hasFailed, (renderer.error as? AVError)?.code != .mediaServicesWereReset { broke(true) }
            hasFailed = true
            return
        }
        let channels = EngineSurround.channelCount, bytes = frames * channels * MemoryLayout<Float>.size
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(
            allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: bytes, blockAllocator: kCFAllocatorDefault,
            customBlockSource: nil, offsetToData: 0, dataLength: bytes, flags: kCMBlockBufferAssureMemoryNowFlag,
            blockBufferOut: &block) == noErr, let block else { return }
        var start: UnsafeMutablePointer<CChar>?
        guard CMBlockBufferGetDataPointer(block, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: nil,
                                          dataPointerOut: &start) == noErr, let start else { return }
        start.withMemoryRebound(to: Float.self, capacity: frames * channels) { samples in
            for channel in 0..<channels {
                let from = sound[channel]
                for i in 0..<frames { samples[i * channels + channel] = from[i] }
            }
            recording?.write(samples, count: frames * channels, at: frame)
        }
        var sample: CMSampleBuffer?
        guard CMAudioSampleBufferCreateReadyWithPacketDescriptions(
            allocator: kCFAllocatorDefault, dataBuffer: block, formatDescription: format, sampleCount: frames,
            presentationTimeStamp: CMTime(value: CMTimeValue(frame), timescale: CMTimeScale(rate)),
            packetDescriptions: nil, sampleBufferOut: &sample) == noErr, let sample else { return }
        renderer.enqueue(sample)
    }

    func start(speed: Float) {
        // A moment from now, so that it has its first samples by then: else they would be late, and not heard.
        let start = CMTimeAdd(CMClockGetTime(CMClockGetHostTimeClock()), CMTime(seconds: Self.lead, preferredTimescale: 1_000_000))
        synchronizer.setRate(speed, time: .zero, atHostTime: start)
    }

    func close() {
        recording?.close(heard: Int(heard * rate))
        // Down in small steps, then away; it stays alive as long as these do.
        let steps = 8
        for step in 1...steps {
            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + Self.fade * Double(step) / Double(steps)) {
                self.renderer.volume = 1 - Float(step) / Float(steps)
                guard step == steps else { return }
                self.synchronizer.rate = 0
                self.renderer.flush()
            }
        }
    }

    /// CI (Tools/EngineScene) listens to what the system is given: six channels of raw samples for each run.
    private final class Recording: @unchecked Sendable {
        private let file: FileHandle
        private let name: String
        private var next = 0

        init?(in folder: URL, rate: Double) {
            let made = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
            name = String(format: "around-%03d-%.0f.f32", made.filter { $0.hasPrefix("around") }.count + 1, rate)
            let url = folder.appending(path: name)
            guard FileManager.default.createFile(atPath: url.path, contents: nil),
                  let file = try? FileHandle(forWritingTo: url) else { return nil }
            self.file = file
        }

        func write(_ samples: UnsafePointer<Float>, count: Int, at frame: Int) {
            if frame != next { print("engine-recording: \(name) late: \(frame - next) frames after \(next)") }
            next = frame + count / EngineSurround.channelCount
            try? file.write(contentsOf: Data(bytes: samples, count: count * MemoryLayout<Float>.size))
        }

        func close(heard: Int) {
            print("engine-recording: \(name) heard \(heard) of \(next) frames")
            try? file.close()
        }
    }
}

/// The equalizer and Seaglass's own processing, on the six channels.
private final class EngineAroundProcessing: @unchecked Sendable {
    private let equalizer = EqualizerProcessor(parameters: .shared), sound = SoundProcessor(parameters: .shared)
    private let list = AudioBufferList.allocate(maximumBuffers: EngineSurround.channelCount)

    init(rate: Double) {
        guard let layout = AVAudioChannelLayout(layoutTag: kAudioChannelLayoutTag_MPEG_5_1_A) else { return }
        let format = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: rate, interleaved: false, channelLayout: layout)
        equalizer.prepare(format: format.streamDescription.pointee)
        sound.prepare(format: format.streamDescription.pointee)
    }

    deinit { free(list.unsafeMutablePointer) }

    func process(_ channels: UnsafePointer<UnsafeMutablePointer<Float>>, frames: Int) {
        for channel in 0..<EngineSurround.channelCount {
            list[channel] = AudioBuffer(mNumberChannels: 1, mDataByteSize: UInt32(frames * MemoryLayout<Float>.size), mData: channels[channel])
        }
        equalizer.process(list, frames: frames)
        sound.process(list, frames: frames)
    }
}

extension EngineOutputs {
    /// The app's: AVAudioEngine in stereo, the system's renderer around the listener.
    static func system(renderer: EngineRenderer) -> EngineOutputs {
        // One for both: what a reverb holds goes on from one to the other.
        let effects = EngineEffects(parameters: .shared)
        let made = Made()
        let around = EngineAroundOutput(renderer: renderer, effects: effects, ahead: {
            // What a Bluetooth output keeps for itself is asked for that much earlier.
            0.25 + min(0.4, max(0, AVAudioSession.sharedInstance().outputLatency))
        }, finish: { rate in
            let processing = EngineAroundProcessing(rate: rate)
            return { processing.process($0, frames: $1) }
        }, sink: { rate, tone in
            // Between two routes there is no output for a moment: started then, it would come out of whatever is next.
            guard !AVAudioSession.sharedInstance().currentRoute.outputs.isEmpty else { throw EngineAudioOutput.NoOutput() }
            // Told of the run it is about, never of the next one.
            let run = Run()
            let sink = try EngineSystemSink(rate: rate, tone: tone, recordingIn: LaunchScene.engineRecording) { refused in
                Task { @MainActor in
                    guard let sink = run.sink, let output = made.output, output.isPlaying(sink) else { return }
                    output.broke(refused: refused)
                }
            }
            run.sink = sink
            return sink
        })
        made.output = around
        return EngineOutputs(stereo: EngineAudioOutput(renderer: renderer, effects: effects), around: around)
    }

    // Only touched on the main thread.
    private final class Made: @unchecked Sendable { weak var output: EngineAroundOutput? }
    private final class Run: @unchecked Sendable { weak var sink: EngineSystemSink? }
}
