import AVFoundation
#if canImport(CoreAudio)
import CoreAudio // UnsafeMutableAudioBufferListPointer: AVFoundation brings it on iOS, not on a Mac
#endif
import Foundation

/// The engine's sound out of the device in stereo: AVAudioEngine, with the reverb and echo, the equalizer and Seaglass's
/// own processing in the same callback as the songs, and the system's time stretching only when the tempo or
/// the key is changed. As the songs are, the sound goes through nothing else.
@MainActor
final class EngineAudioOutput: EngineOutput {
    var stoppedByItself: (() -> Void)?
    var refusedSurround: (() -> Void)?
    let isQueued = false

    private let renderer: EngineRenderer
    /// Kept from one setup to the next: what a reverb holds goes on through a change of tempo.
    private let effects: EngineEffects
    private var engine: AVAudioEngine?
    private var unit: AVAudioUnit?
    /// The device's rate the engine was set up for.
    private var deviceRate = 0.0
    private var observers: [NSObjectProtocol] = []
    private var configurationObserver: NSObjectProtocol?
    private var measured = (latency: 0.0, at: -1.0)

    init(renderer: EngineRenderer, effects: EngineEffects) {
        self.renderer = renderer
        self.effects = effects
        // Everything audio was thrown away and made anew by the system: the engine too.
        observers.append(NotificationCenter.default.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let self, self.engine != nil else { return }
                    let session = AVAudioSession.sharedInstance()
                    try? session.setCategory(.playback, mode: .default)
                    try? session.setActive(true)
                    self.discard()
                    self.stoppedByItself?()
                }
            })
    }

    var isRunning: Bool { engine?.isRunning ?? false }

    /// Asked for several times a second: measured once a second at most.
    var latency: Double {
        let now = ProcessInfo.processInfo.systemUptime
        if now - measured.at > 1 || measured.at < 0 {
            let session = AVAudioSession.sharedInstance()
            measured = (max(0, session.outputLatency) + max(0, session.ioBufferDuration) + max(0, unit?.auAudioUnit.latency ?? 0), now)
        }
        return measured.latency
    }

    struct NoOutput: LocalizedError {
        var errorDescription: String? { "no audio output" }
    }

    func setWidth(_ width: Float) {}

    func prepare(rate: Double, tone: EngineTone, surround: Float?) throws {
        discard()
        followRate(rate)
        guard let format = AVAudioFormat(standardFormatWithSampleRate: rate, channels: 2) else { throw NoOutput() }
        let engine = AVAudioEngine()
        effects.prepare(rate: rate)
        let source = Self.makeSource(renderer, effects: effects, format: format)
        engine.attach(source)
        switch tone.path {
        case .none: unit = nil
        case .stretch: unit = AVAudioUnitTimePitch()
        // As a turntable: faster is higher.
        case .turntable: unit = AVAudioUnitVarispeed()
        }
        if let unit {
            setTone(tone)
            engine.attach(unit)
            engine.connect(source, to: unit, format: format)
            engine.connect(unit, to: engine.mainMixerNode, format: format)
        } else {
            engine.connect(source, to: engine.mainMixerNode, format: format)
        }
        deviceRate = engine.outputNode.outputFormat(forBus: 0).sampleRate
        guard deviceRate > 0 else {
            unit = nil
            throw NoOutput()
        }
        if let folder = LaunchScene.engineRecording {
            // Through a tempo or a key too: what goes into it can be compared with the songs to the sample.
            if unit != nil { Self.record(source, format: format, in: folder, as: "-before") }
            Self.record(unit ?? source, format: format, in: folder)
        }
        engine.prepare()
        // The route changed, or its format: the system stopped the engine, which has to be made for the new one.
        configurationObserver = NotificationCenter.default.addObserver(
            forName: .AVAudioEngineConfigurationChange, object: engine, queue: .main) { [weak self, weak engine] _ in
                MainActor.assumeIsolated {
                    guard let self, let engine, self.engine === engine, !engine.isRunning else { return }
                    self.stoppedByItself?()
                }
            }
        self.engine = engine
        measured.at = -1
    }

    func setTone(_ tone: EngineTone) {
        if let stretch = unit as? AVAudioUnitTimePitch {
            stretch.rate = tone.speed
            stretch.pitch = tone.cents
        }
        (unit as? AVAudioUnitVarispeed)?.rate = tone.speed
    }

    func start() throws {
        // Between two routes there is no output for a moment: started then, it would come out of whatever is next.
        guard let engine, !AVAudioSession.sharedInstance().currentRoute.outputs.isEmpty,
              engine.outputNode.outputFormat(forBus: 0).sampleRate == deviceRate else { throw NoOutput() }
        try engine.start()
        measured.at = -1
    }

    @discardableResult
    func stop() -> Int? {
        engine?.stop()
        return nil
    }

    private func discard() {
        if let configurationObserver { NotificationCenter.default.removeObserver(configurationObserver) }
        configurationObserver = nil
        engine?.stop()
        engine = nil
        unit = nil
    }

    /// An external converter plays a file at the file's own rate (a 96 kHz FLAC at 96 kHz). The iPhone's
    /// speaker, Bluetooth and AirPlay have a rate of their own, and a Mac's is the user's to choose.
    private func followRate(_ rate: Double) {
        guard !ProcessInfo.processInfo.isMacCatalystApp else { return }
        let session = AVAudioSession.sharedInstance()
        let wired: Set<AVAudioSession.Port> = [.usbAudio, .lineOut, .HDMI]
        guard session.currentRoute.outputs.contains(where: { wired.contains($0.portType) }),
              abs(session.sampleRate - rate) > 1 else { return }
        try? session.setPreferredSampleRate(rate)
    }

    /// CI (Tools/EngineScene) listens to what comes out: a file for each time the engine is set up.
    nonisolated private static func record(_ node: AVAudioNode, format: AVAudioFormat, in folder: URL, as suffix: String = "") {
        let made = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        let number = made.filter { !$0.contains("-") }.count + 1
        guard let file = try? AVAudioFile(forWriting: folder.appending(path: String(format: "%03d", number) + suffix + ".caf"), settings: format.settings,
                                          commonFormat: .pcmFormatFloat32, interleaved: false) else { return }
        var expected: AVAudioFramePosition?
        node.installTap(onBus: 0, bufferSize: 4_096, format: format) { buffer, time in
            if let expected, time.sampleTime != expected {
                print("engine-recording: \(number)\(suffix) lost \(time.sampleTime - expected) frames after \(file.length)")
            }
            expected = time.sampleTime + AVAudioFramePosition(buffer.frameLength)
            try? file.write(from: buffer)
        }
    }

    /// Made outside the main actor: the audio thread runs what is in here.
    nonisolated private static func makeSource(_ renderer: EngineRenderer, effects: EngineEffects, format: AVAudioFormat) -> AVAudioSourceNode {
        let equalizer = EqualizerProcessor(parameters: .shared), sound = SoundProcessor(parameters: .shared)
        equalizer.prepare(format: format.streamDescription.pointee)
        sound.prepare(format: format.streamDescription.pointee)
        return AVAudioSourceNode(format: format) { _, _, frames, list -> OSStatus in
            let buffers = UnsafeMutableAudioBufferListPointer(list)
            guard buffers.count == 2, let left = buffers[0].mData?.assumingMemoryBound(to: Float.self),
                  let right = buffers[1].mData?.assumingMemoryBound(to: Float.self) else { return noErr }
            let count = Int(frames)
            renderer.render(left, right, frames: count)
            effects.process(left, right, frames: count)
            equalizer.process(buffers, frames: count)
            sound.process(buffers, frames: count)
            renderer.applyVolume(left, right, frames: count)
            return noErr
        }
    }
}

extension EngineSong {
    /// A song played from the karaoke's two parts. `offset`: how much later its music is in them than in the
    /// song's own file (see `EngineAligner`).
    static func parts(_ stems: StemFiles, trackID: String, gain: Float, offset: Double) -> EngineSong {
        EngineSong(trackID: trackID, segment: parted(voice: stems.vocals, backing: stems.instrumental, gain: gain, offset: offset))
    }

    /// Two files heard together, each at its own volume.
    static func parted(voice: URL, backing: URL, gain: Float = 1, offset: Double) -> EngineSegment {
        EngineSegment(file: backing, open: { [try open(voice), try open(backing)] }, gain: gain, offset: offset, parts: 2, voice: voice)
    }
}
