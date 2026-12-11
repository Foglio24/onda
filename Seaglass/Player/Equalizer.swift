import AVFoundation
import Combine
import MediaToolbox
import os
#if canImport(CoreAudio)
import CoreAudio // UnsafeMutableAudioBufferListPointer: AVFoundation brings it on iOS, not on a Mac
#endif

/// The equalizer's settings (Settings → Audio → Equalizzatore, or the player's ··· menu), saved
/// between launches. Songs that are playing follow changes to the curve right away.
@MainActor
final class Equalizer: ObservableObject {
    static let shared = Equalizer()

    @Published var isOn: Bool {
        didSet {
            save()
            // Adds or removes the equalizer on the song that is playing.
            PlayerController.shared.applyAudioEffectsPreference()
        }
    }
    @Published private(set) var preset: EqualizerPreset
    /// The six band gains in decibels: the preset's, the user's own with `custom`, or a saved one's.
    @Published private(set) var gains: [Float]
    /// The user's own curve, kept when another preset is picked.
    @Published private(set) var customGains: [Float]
    /// The curves the user saved under a name ("I tuoi preset"), in the order they were made.
    @Published private(set) var userPresets: [UserEqualizerPreset]
    /// The saved curve playing, if any (it then stands for `preset`): dragging a point changes it.
    @Published private(set) var userPresetID: String?

    /// The saved curve playing, if any.
    var userPreset: UserEqualizerPreset? {
        userPresetID.flatMap { id in userPresets.first { $0.id == id } }
    }

    /// What the curve playing is called: the preset's name, or the one the user gave it.
    var title: String { userPreset?.name ?? preset.title }

    private init() {
        let saved = Self.saved
        isOn = saved.isOn
        preset = saved.preset
        customGains = saved.custom
        userPresets = saved.userPresets
        userPresetID = saved.userPresetID
        gains = saved.gains
    }

    func select(_ preset: EqualizerPreset) {
        userPresetID = nil
        self.preset = preset
        gains = preset.gains ?? customGains
        if !isOn { isOn = true }
        save()
    }

    func select(userPreset id: String) {
        guard let chosen = userPresets.first(where: { $0.id == id }) else { return }
        userPresetID = chosen.id
        gains = chosen.gains
        if !isOn { isOn = true }
        save()
    }

    /// Dragging a point of the curve changes the saved curve playing, or else makes the curve the
    /// user's own ("Personalizzato").
    func setGain(_ value: Float, band: Int) {
        guard gains.indices.contains(band) else { return }
        let rounded = (max(-EqualizerBands.limit, min(EqualizerBands.limit, value)) * 2).rounded() / 2
        if let index = userPresets.firstIndex(where: { $0.id == userPresetID }) {
            guard rounded != gains[band] else { return }
            userPresets[index].gains[band] = rounded
            gains = userPresets[index].gains
        } else {
            guard rounded != gains[band] || preset != .custom else { return }
            if preset != .custom { customGains = gains }
            customGains[band] = rounded
            preset = .custom
            gains = customGains
        }
        if !isOn { isOn = true }
        save()
    }

    /// Saves the curve playing under `name`, as a preset of the user's, and makes it the one playing.
    func saveCurve(as name: String) {
        guard let name = UserEqualizerPreset.cleaned(name) else { return }
        let created = UserEqualizerPreset(name: name, gains: gains)
        userPresets.append(created)
        userPresetID = created.id
        if !isOn { isOn = true }
        save()
    }

    func rename(userPreset id: String, to name: String) {
        guard let name = UserEqualizerPreset.cleaned(name),
              let index = userPresets.firstIndex(where: { $0.id == id }) else { return }
        userPresets[index].name = name
        save()
    }

    /// Deletes a saved curve (only ever because the user asked). If it was playing, the same curve
    /// goes on as "Personalizzato", so the sound doesn't change.
    func delete(userPreset id: String) {
        guard let index = userPresets.firstIndex(where: { $0.id == id }) else { return }
        let removed = userPresets.remove(at: index)
        if userPresetID == id {
            userPresetID = nil
            customGains = removed.gains
            preset = .custom
            gains = customGains
        }
        save()
    }

    private func save() {
        let defaults = UserDefaults.standard
        defaults.set(isOn, forKey: Preferences.equalizerOn)
        defaults.set(preset.rawValue, forKey: Preferences.equalizerPreset)
        defaults.set(customGains, forKey: Preferences.equalizerCustom)
        // Written only when it encodes, so a failure never wipes the saved curves.
        if let data = UserEqualizerPreset.encode(userPresets) { defaults.set(data, forKey: Preferences.equalizerUserPresets) }
        defaults.set(userPresetID, forKey: Preferences.equalizerUserPreset)
        EqualizerParameters.shared.set(isOn: isOn, gains: gains)
    }

    /// The settings as saved, read before the equalizer screen is ever opened.
    nonisolated static var saved: (isOn: Bool, preset: EqualizerPreset, custom: [Float], userPresets: [UserEqualizerPreset],
                                   userPresetID: String?, gains: [Float]) {
        let defaults = UserDefaults.standard
        let preset = defaults.string(forKey: Preferences.equalizerPreset).flatMap(EqualizerPreset.init) ?? .flat
        var custom = (defaults.array(forKey: Preferences.equalizerCustom) as? [NSNumber])?.map(\.floatValue) ?? []
        if custom.count != EqualizerBands.count { custom = Array(repeating: 0, count: EqualizerBands.count) }
        let userPresets = UserEqualizerPreset.decode(defaults.data(forKey: Preferences.equalizerUserPresets))
        // A saved curve that is no longer there (deleted on another version) falls back to the preset.
        let chosen = defaults.string(forKey: Preferences.equalizerUserPreset).flatMap { id in userPresets.first { $0.id == id } }
        return (defaults.bool(forKey: Preferences.equalizerOn), preset, custom, userPresets, chosen?.id,
                chosen?.gains ?? preset.gains ?? custom)
    }
}

/// What the audio taps read: whether the equalizer is on and its band gains. Written on the main
/// thread, read on the audio thread without ever waiting (see `EqualizerProcessor`).
final class EqualizerParameters: @unchecked Sendable {
    struct Snapshot: Sendable {
        var version = 0
        var isOn = false
        var gains = SIMD8<Float>()
    }

    static let shared = EqualizerParameters()

    private let lock: OSAllocatedUnfairLock<Snapshot>

    private init() {
        let saved = Equalizer.saved
        lock = OSAllocatedUnfairLock(initialState: Snapshot(version: 1, isOn: saved.isOn,
                                                            gains: Self.vector(saved.gains)))
    }

    var isOn: Bool { lock.withLock { $0.isOn } }

    func set(isOn: Bool, gains: [Float]) {
        let vector = Self.vector(gains)
        lock.withLock { state in
            state.version += 1
            state.isOn = isOn
            state.gains = vector
        }
    }

    /// The current values, or nil while they are being changed: the audio thread then keeps the
    /// previous ones for one more buffer instead of waiting.
    func snapshotIfAvailable() -> Snapshot? {
        lock.withLockIfAvailable { $0 }
    }

    private static func vector(_ gains: [Float]) -> SIMD8<Float> {
        var vector = SIMD8<Float>()
        for (band, gain) in gains.prefix(EqualizerBands.count).enumerated() { vector[band] = gain }
        return vector
    }
}

/// Runs the equalizer on one track's audio, inside the player's audio processing: nothing here
/// waits or allocates while audio flows.
final class EqualizerProcessor {
    private static let maxChannels = 8
    private let parameters: EqualizerParameters
    private let sections = UnsafeMutablePointer<Biquad>.allocate(capacity: EqualizerBands.count)
    /// Two values of filter memory per section and channel.
    private let memory = UnsafeMutablePointer<Double>.allocate(capacity: maxChannels * EqualizerBands.count * 2)
    private var memoryCount: Int { Self.maxChannels * EqualizerBands.count * 2 }
    private(set) var sampleRate = 44_100.0
    private(set) var isFloat = false
    private var version = -1
    private var isActive = false
    private var preamp: Float = 1

    init(parameters: EqualizerParameters) {
        self.parameters = parameters
        sections.initialize(repeating: .identity, count: EqualizerBands.count)
        memory.initialize(repeating: 0, count: Self.maxChannels * EqualizerBands.count * 2)
    }

    deinit {
        sections.deallocate()
        memory.deallocate()
    }

    func prepare(format: AudioStreamBasicDescription) {
        isFloat = format.mFormatID == kAudioFormatLinearPCM
            && format.mFormatFlags & kAudioFormatFlagIsFloat != 0 && format.mBitsPerChannel == 32
        sampleRate = format.mSampleRate > 0 ? format.mSampleRate : 44_100
        version = -1
        memory.update(repeating: 0, count: memoryCount)
    }

    func process(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        guard isFloat else { return }
        if let snapshot = parameters.snapshotIfAvailable(), snapshot.version != version {
            version = snapshot.version
            let wasActive = isActive
            isActive = snapshot.isOn && snapshot.gains != SIMD8<Float>()
            EqualizerDesign.fill(sections, gains: snapshot.gains, sampleRate: sampleRate)
            preamp = EqualizerDesign.preamp(snapshot.gains)
            if !wasActive { memory.update(repeating: 0, count: memoryCount) }
        }
        guard isActive else { return }
        var channel = 0
        for buffer in buffers {
            guard let data = buffer.mData?.assumingMemoryBound(to: Float.self) else { continue }
            let interleaved = max(1, Int(buffer.mNumberChannels))
            let count = min(frames, Int(buffer.mDataByteSize) / (MemoryLayout<Float>.size * interleaved))
            for offset in 0..<interleaved where channel < Self.maxChannels {
                run(data + offset, count: count, stride: interleaved,
                    memory: memory + channel * EqualizerBands.count * 2)
                channel += 1
            }
        }
    }

    /// Transposed direct form II, one section after the other, in place.
    private func run(_ samples: UnsafeMutablePointer<Float>, count: Int, stride: Int,
                     memory: UnsafeMutablePointer<Double>) {
        if preamp != 1 {
            var index = 0
            while index < count {
                samples[index * stride] *= preamp
                index += 1
            }
        }
        for band in 0..<EqualizerBands.count {
            let filter = sections[band]
            if filter == .identity { continue }
            var z1 = memory[band * 2], z2 = memory[band * 2 + 1]
            var index = 0
            while index < count {
                let x = Double(samples[index * stride])
                let y = filter.b0 * x + z1
                z1 = filter.b1 * x - filter.a1 * y + z2
                z2 = filter.b2 * x - filter.a2 * y
                samples[index * stride] = Float(y)
                index += 1
            }
            memory[band * 2] = z1
            memory[band * 2 + 1] = z2
        }
    }
}

/// A track's volume that moves while it plays (the karaoke's voice slider): set on the main thread,
/// read by the audio thread under a lock it only tries (keeping the last value when it can't), and
/// ramped over each buffer, so a slider dragged never clicks and the item's audio mix, which would
/// set up its processing again, is never replaced for it.
final class StemVolume: @unchecked Sendable {
    private let lock = OSAllocatedUnfairLock()
    /// Written under `lock` on the main thread.
    private var target: Float
    /// The audio thread's own: where the last buffer ended.
    private var current: Float

    init(_ gain: Float) {
        target = max(0, min(1, gain))
        current = target
    }

    func set(_ gain: Float) {
        let value = max(0, min(1, gain))
        lock.withLock { target = value }
    }

    /// Float samples only (the tap checks the format), interleaved or not.
    func process(_ buffers: UnsafeMutableAudioBufferListPointer, frames: Int) {
        let start = current
        let goal = lock.withLockIfAvailable { target } ?? start
        current = goal
        guard frames > 0, start != 1 || goal != 1 else { return }
        let step = (goal - start) / Float(frames)
        for buffer in buffers {
            guard let data = buffer.mData?.assumingMemoryBound(to: Float.self) else { continue }
            let channels = max(1, Int(buffer.mNumberChannels))
            let count = min(frames, Int(buffer.mDataByteSize) / (MemoryLayout<Float>.size * channels))
            var frame = 0
            while frame < count {
                let gain = start + step * Float(frame + 1)
                var channel = 0
                while channel < channels {
                    data[frame * channels + channel] *= gain
                    channel += 1
                }
                frame += 1
            }
        }
    }
}

/// An audio processing tap on a track of an AVPlayerItem: AutoMix's live transition first
/// (`SegueStage`, the song's lanes at its own time), then the equalizer (`EqualizerProcessor`), then
/// Loudness dinamica and the crossfeed (`SoundProcessor`), then,
/// on songs AutoMix may hand over from, the rendered mix's handover fade (`HandoverFader`), and on
/// the karaoke's stems their volume (`StemVolume`).
enum EqualizerTap {
    private final class Context {
        let equalizer = EqualizerProcessor(parameters: .shared)
        let sound = SoundProcessor(parameters: .shared)
        let fader: HandoverFader?
        let segue: SegueStage?
        let volume: StemVolume?
        /// The fade as last read, on the audio thread only.
        var fade = HandoverFader.Fade()

        init(fader: HandoverFader?, segue: SegueStage?, volume: StemVolume?) {
            self.fader = fader
            self.segue = segue
            self.volume = volume
        }
    }

    static func make(fader: HandoverFader? = nil, segue: SegueStage? = nil, volume: StemVolume? = nil) -> MTAudioProcessingTap? {
        let context = Unmanaged.passRetained(Context(fader: fader, segue: segue, volume: volume)).toOpaque()
        var callbacks = MTAudioProcessingTapCallbacks(
            version: kMTAudioProcessingTapCallbacksVersion_0,
            clientInfo: context,
            init: { _, clientInfo, storage in storage.pointee = clientInfo },
            finalize: { tap in
                Unmanaged<Context>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).release()
            },
            prepare: { tap, _, format in
                let context = Unmanaged<Context>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue()
                context.equalizer.prepare(format: format.pointee)
                context.sound.prepare(format: format.pointee)
                let description = format.pointee
                context.segue?.prepare(sampleRate: description.mSampleRate, channels: Int(description.mChannelsPerFrame),
                                       isFloat: description.mFormatFlags & kAudioFormatFlagIsFloat != 0 && description.mBitsPerChannel == 32)
            },
            unprepare: { _ in },
            process: { tap, frames, _, buffers, framesOut, flagsOut in
                // Where the audio is in the item's time, for the handover's fade.
                var range = CMTimeRange()
                guard MTAudioProcessingTapGetSourceAudio(tap, frames, buffers, flagsOut, &range, framesOut) == noErr
                else { return }
                let context = Unmanaged<Context>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue()
                let list = UnsafeMutableAudioBufferListPointer(buffers)
                let count = Int(framesOut.pointee)
                if let segue = context.segue, range.start.isNumeric {
                    segue.process(list, frames: count, time: range.start.seconds,
                                  duration: range.duration.isNumeric ? range.duration.seconds : 0)
                }
                context.equalizer.process(list, frames: count)
                context.sound.process(list, frames: count)
                if let fader = context.fader, context.equalizer.isFloat, range.start.isNumeric {
                    fader.process(list, frames: count, time: range.start.seconds,
                                  sampleRate: context.equalizer.sampleRate, fade: &context.fade)
                }
                if let volume = context.volume, context.equalizer.isFloat {
                    volume.process(list, frames: count)
                }
            })
        var tap: MTAudioProcessingTap?
        let status = MTAudioProcessingTapCreate(kCFAllocatorDefault, &callbacks,
                                                kMTAudioProcessingTapCreationFlag_PostEffects, &tap)
        guard status == noErr, let tap else {
            Unmanaged<Context>.fromOpaque(context).release()
            return nil
        }
        return tap
    }
}

/// A song's audio mix: the "Volume uniforme" gain and the equalizer, and the fade of AutoMix's
/// handover when asked for (`fades`).
enum AudioEffects {
    /// The mix, nil when nothing changes anything, and the fader inside it, when there is one: not
    /// on Dolby Digital Plus, left to play as it does without a tap (unless the equalizer is on).
    /// `segue`: a stage for AutoMix's live transitions (see `SegueStage`), in the audio processing
    /// whenever there is one; returned when it went in (not on Dolby, left to play as it does).
    static func mix(for item: AVPlayerItem, gain: Float, fades: Bool = false,
                    segue: SegueStage? = nil) async -> (mix: AVAudioMix?, fader: HandoverFader?, segue: SegueStage?) {
        // Loudness dinamica and the crossfeed run in the equalizer's processing.
        let equalizer = EqualizerParameters.shared.isOn || SoundParameters.shared.needsProcessing
        guard gain < 0.999 || equalizer || fades || segue != nil,
              let tracks = try? await item.asset.loadTracks(withMediaType: .audio), !tracks.isEmpty else { return (nil, nil, nil) }
        var dolby = false
        if fades || segue != nil { dolby = await isDolby(tracks) }
        let fader = fades && !dolby ? HandoverFader() : nil
        // One stage per item: a song with several audio tracks (rare) mixes as plain playback.
        let stage = dolby || tracks.count != 1 ? nil : segue
        guard gain < 0.999 || equalizer || fader != nil || stage != nil else { return (nil, nil, nil) }
        let mix = AVMutableAudioMix()
        mix.inputParameters = tracks.map { track in
            let parameters = AVMutableAudioMixInputParameters(track: track)
            if gain < 0.999 { parameters.setVolume(gain, at: .zero) }
            if equalizer || fader != nil || stage != nil {
                parameters.audioTapProcessor = EqualizerTap.make(fader: fader, segue: stage)
            }
            return parameters
        }
        return (mix, fader, stage)
    }

    /// Whether the audio is Dolby (AC-3 or Dolby Digital Plus).
    static func isDolby(_ tracks: [AVAssetTrack]) async -> Bool {
        for track in tracks {
            let formats = (try? await track.load(.formatDescriptions)) ?? []
            if formats.contains(where: { [kAudioFormatAC3, kAudioFormatEnhancedAC3].contains(CMFormatDescriptionGetMediaSubType($0)) }) {
                return true
            }
        }
        return false
    }
}
