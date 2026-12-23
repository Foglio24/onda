import Foundation

/// The songs around the listener (see `EngineSurround`), made a few tenths of a second ahead for a renderer that
/// takes them with the moment they are for: the only way the system places many channels around the head, and
/// follows it, for any app. Each time it starts with a new renderer, over the last moments of the one before.
@MainActor
final class EngineAroundOutput: EngineOutput {
    /// The app's own processing after the remix (the equalizer and the rest), for songs at a rate.
    typealias MakeFinish = @MainActor (_ rate: Double) -> EngineQueue.Render
    typealias MakeSink = @MainActor (_ rate: Double, _ tone: EngineTone) throws -> EngineSink

    var stoppedByItself: (() -> Void)?
    var refusedSurround: (() -> Void)?
    let isQueued = true

    private let renderer: EngineRenderer
    private let effects: EngineEffects
    private let surround: EngineSurround
    private let makeFinish: MakeFinish
    private let makeSink: MakeSink
    /// Seconds made ahead: what the device itself keeps, and enough for a busy moment.
    private let ahead: @MainActor () -> Double
    private var queue: EngineQueue?
    private var sink: EngineSink?
    private var rate = 44_100.0
    private var tone = EngineTone()
    /// Runs so far: one that is over has nothing more to say.
    private var run = 0

    init(renderer: EngineRenderer, effects: EngineEffects, ahead: @escaping @MainActor () -> Double,
         finish: @escaping MakeFinish, sink: @escaping MakeSink) {
        self.renderer = renderer
        self.effects = effects
        self.ahead = ahead
        surround = EngineSurround(renderer: renderer, effects: effects)
        makeFinish = finish
        makeSink = sink
    }

    var isRunning: Bool { queue != nil }
    /// In the device's seconds: at twice the speed what is ready lasts half as long.
    var latency: Double { (queue?.waiting ?? 0) / Double(max(0.1, tone.speed)) }

    func prepare(rate: Double, tone: EngineTone, surround width: Float?) throws {
        stop()
        self.rate = rate
        self.tone = tone
        effects.prepare(rate: rate)
        if let width { surround.setWidth(width) }
    }

    /// The system's renderer throws away what it holds when its speed changes: another one is another run (see
    /// `SeaglassEngine.setTone`).
    func setTone(_ tone: EngineTone) {}

    func setWidth(_ width: Float) { surround.setWidth(width) }

    func start() throws {
        guard queue == nil else { return }
        let sink = try makeSink(rate, tone), finish = makeFinish(rate)
        surround.prepare(rate: rate)
        run += 1
        let run = run, renderer = renderer, surround = surround
        let queue = EngineQueue(sink: sink, channels: EngineSurround.channelCount, rate: rate,
                                // All of it is heard again after a stop: no more than a feed still has.
                                ahead: min(ahead(), EngineFeed.history * 0.8),
                                render: { sound, frames in
                                    surround.render(into: sound, frames: frames)
                                    finish(sound, frames)
                                    renderer.applyVolume(sound, count: EngineSurround.channelCount, frames: frames)
                                },
                                ready: { renderer.ready() },
                                late: { renderer.restWhileStopped() },
                                stuck: { [weak self] never in
                                    Task { @MainActor in
                                        guard let self, self.run == run, self.queue != nil else { return }
                                        if never { self.refusedSurround?() } else { self.stoppedByItself?() }
                                    }
                                })
        self.queue = queue
        self.sink = sink
        queue.start(speed: tone.speed)
    }

    @discardableResult
    func stop() -> Int? {
        guard let queue else { return nil }
        self.queue = nil
        sink = nil
        return queue.stop()
    }

    func isPlaying(_ other: EngineSink) -> Bool { sink === other }

    /// The renderer let its sound go, or can't play it: said by whoever made it.
    func broke(refused: Bool) {
        guard queue != nil else { return }
        if refused { refusedSurround?() } else { stoppedByItself?() }
    }
}

/// The engine's two outputs, one at a time: in stereo, where the sound goes through nothing else, and around
/// the listener.
@MainActor
final class EngineOutputs: EngineOutput {
    private let stereo: EngineOutput, around: EngineOutput
    private var used: EngineOutput

    init(stereo: EngineOutput, around: EngineOutput) {
        self.stereo = stereo
        self.around = around
        used = stereo
    }

    var stoppedByItself: (() -> Void)? {
        didSet {
            // The one at rest may hear of a new route too.
            for output in [stereo, around] {
                output.stoppedByItself = { [weak self, weak output] in
                    guard let self, output === self.used else { return }
                    self.stoppedByItself?()
                }
            }
        }
    }
    var refusedSurround: (() -> Void)? {
        didSet { around.refusedSurround = refusedSurround }
    }
    var isRunning: Bool { used.isRunning }
    var latency: Double { used.latency }
    var isQueued: Bool { used.isQueued }

    func prepare(rate: Double, tone: EngineTone, surround: Float?) throws {
        let wanted = surround == nil ? stereo : around
        if wanted !== used { used.stop() }
        used = wanted
        try used.prepare(rate: rate, tone: tone, surround: surround)
    }

    func setTone(_ tone: EngineTone) { used.setTone(tone) }
    func setWidth(_ width: Float) { used.setWidth(width) }
    func start() throws { try used.start() }
    @discardableResult func stop() -> Int? { used.stop() }
}
