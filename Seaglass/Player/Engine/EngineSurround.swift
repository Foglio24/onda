import Foundation
import Synchronization

/// "Audio spaziale Seaglass" as the songs play: the remix of `SpatialUpmixer` made a moment before it is
/// heard, instead of a file made of the whole song. A song in its two parts has the voice in the centre, one
/// in a single piece stays in front with its ambience behind: so it can start at once, and what follows it,
/// AutoMix's mixes too, comes in as in stereo.
final class EngineSurround: @unchecked Sendable {
    /// The channels, as MPEG 5.1 "A" has them, which every multichannel output knows: the one for a film's
    /// deep effects stays silent.
    static let channelCount = 6
    static let left = 0, right = 1, center = 2, low = 3, leftSurround = 4, rightSurround = 5
    static let block = 1_024

    private let renderer: EngineRenderer
    private let effects: EngineEffects
    private let width = Atomic<UInt32>(Float(0.7).bitPattern)

    // The rendering thread's own.
    private var upmixer: SpatialUpmixer?
    private var widthNow: Float = -1
    /// The songs without the voice, the voice, and the two together for the reverb and the echo.
    private let memory: UnsafeMutablePointer<Float>
    private let remixed: UnsafeMutablePointer<UnsafeMutablePointer<Float>>

    init(renderer: EngineRenderer, effects: EngineEffects) {
        self.renderer = renderer
        self.effects = effects
        memory = .allocate(capacity: Self.block * 6)
        memory.initialize(repeating: 0, count: Self.block * 6)
        remixed = .allocate(capacity: SpatialUpmixer.channelCount)
        remixed.initialize(repeating: memory, count: SpatialUpmixer.channelCount)
    }

    deinit {
        memory.deallocate()
        remixed.deallocate()
    }

    func setWidth(_ value: Float) { width.store(value.bitPattern, ordering: .relaxed) }

    /// Only while no sound flows.
    func prepare(rate: Double) {
        widthNow = Float(bitPattern: width.load(ordering: .relaxed))
        upmixer = SpatialUpmixer(sampleRate: rate, width: widthNow)
    }

    /// The songs' next frames around the listener, before the equalizer and the volume.
    func render(into out: UnsafePointer<UnsafeMutablePointer<Float>>, frames: Int) {
        let wanted = Float(bitPattern: width.load(ordering: .relaxed))
        if wanted != widthNow {
            widthNow = wanted
            upmixer?.setWidth(wanted)
        }
        let restLeft = memory, restRight = memory + Self.block
        let voiceLeft = memory + 2 * Self.block, voiceRight = memory + 3 * Self.block
        var done = 0
        while done < frames {
            let count = min(Self.block, frames - done)
            renderer.render(restLeft, restRight, voice: (voiceLeft, voiceRight), frames: count)
            if effects.sounds { addEffects(count) }
            remixed[SpatialUpmixer.left] = out[Self.left] + done
            remixed[SpatialUpmixer.right] = out[Self.right] + done
            remixed[SpatialUpmixer.center] = out[Self.center] + done
            remixed[SpatialUpmixer.leftSurround] = out[Self.leftSurround] + done
            remixed[SpatialUpmixer.rightSurround] = out[Self.rightSurround] + done
            (out[Self.low] + done).update(repeating: 0, count: count)
            upmixer?.process(vocals: (UnsafePointer(voiceLeft), UnsafePointer(voiceRight)),
                             instrumental: (UnsafePointer(restLeft), UnsafePointer(restRight)), count: count, output: remixed)
            done += count
        }
    }

    /// The reverb and the echo hear the whole song. What they add, and what they take off it to make room,
    /// goes with the instruments: in front, and behind with the rest of the ambience.
    private func addEffects(_ count: Int) {
        let restLeft = memory, restRight = memory + Self.block
        let voiceLeft = memory + 2 * Self.block, voiceRight = memory + 3 * Self.block
        let left = memory + 4 * Self.block, right = memory + 5 * Self.block
        for i in 0..<count {
            left[i] = restLeft[i] + voiceLeft[i]
            right[i] = restRight[i] + voiceRight[i]
        }
        effects.process(left, right, frames: count)
        for i in 0..<count {
            restLeft[i] = left[i] - voiceLeft[i]
            restRight[i] = right[i] - voiceRight[i]
        }
    }
}
