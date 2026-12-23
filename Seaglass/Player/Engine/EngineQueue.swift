import Foundation

/// Where a queue's sound goes: the system's renderer in the app (`EngineAroundOutput`), a stand-in in the checks.
protocol EngineSink: AnyObject, Sendable {
    /// Seconds of the songs heard since `start`, by the clock of what plays them.
    var heard: Double { get }
    /// `frames` more, to be heard from that frame of the songs on. The memory is the caller's again afterwards.
    func take(_ sound: UnsafePointer<UnsafeMutablePointer<Float>>, frames: Int, at frame: Int)
    func start(speed: Float)
    func setSpeed(_ speed: Float)
    /// Lets go of what it holds, which dies away in a few hundredths of a second.
    func close()
}

/// Makes the sound a few tenths of a second ahead, for an output that doesn't ask for it frame by frame but
/// takes it with the moment it is for. A run of it ends for good: what plays next is another one, over the
/// last moments of the one before.
final class EngineQueue: @unchecked Sendable {
    typealias Render = @Sendable (_ into: UnsafePointer<UnsafeMutablePointer<Float>>, _ frames: Int) -> Void

    static let block = EngineSurround.block
    /// How often it is topped up: several times within what it keeps ready.
    private static let interval = 0.05
    /// A song still being read is waited for as long as there is this much, then silence takes its place.
    private static let least = 0.12
    /// Sound asked for this long after its moment is moved past the hole.
    private static let restart = 0.06
    /// The clock still for so long: it doesn't play.
    private static let patience = 3.0

    private let sink: EngineSink
    private let channels: Int
    private let rate: Double
    private let ahead: Double
    private let render: Render
    /// How many frames the songs have now.
    private let ready: @Sendable () -> Int
    /// Told on the queue's own thread: the clock never started (true) or stopped.
    private let stuck: @Sendable (Bool) -> Void
    /// Told on it too, before the first frames after a hole.
    private let late: @Sendable () -> Void

    private let queue = DispatchQueue(label: "engine.queue", qos: .userInteractive)
    private var timer: DispatchSourceTimer?
    private let sound: UnsafeMutablePointer<UnsafeMutablePointer<Float>>
    private var isRunning = false
    private var moved = (heard: 0.0, at: 0.0)

    /// How far the sound is made, read by others than the queue.
    private let lock = NSLock()
    private var made = 0
    private var holes = 0

    init(sink: EngineSink, channels: Int, rate: Double, ahead: Double, render: @escaping Render,
         ready: @escaping @Sendable () -> Int,
         late: @escaping @Sendable () -> Void, stuck: @escaping @Sendable (Bool) -> Void) {
        self.sink = sink
        self.channels = channels
        self.rate = rate
        self.ahead = ahead
        self.render = render
        self.ready = ready
        self.late = late
        self.stuck = stuck
        sound = .allocate(capacity: channels)
        for channel in 0..<channels {
            let memory = UnsafeMutablePointer<Float>.allocate(capacity: Self.block)
            memory.initialize(repeating: 0, count: Self.block)
            (sound + channel).initialize(to: memory)
        }
    }

    deinit {
        for channel in 0..<channels { sound[channel].deallocate() }
        sound.deallocate()
    }

    func start(speed: Float) {
        queue.sync {
            isRunning = true
            moved = (0, ProcessInfo.processInfo.systemUptime)
            topUp()
            sink.start(speed: speed)
            let timer = DispatchSource.makeTimerSource(queue: queue)
            timer.schedule(deadline: .now() + Self.interval, repeating: Self.interval, leeway: .milliseconds(5))
            timer.setEventHandler { [weak self] in self?.look() }
            timer.resume()
            self.timer = timer
        }
    }

    func setSpeed(_ speed: Float) { sink.setSpeed(speed) }

    /// Over. The frames made and not heard: the songs go on from the first of them.
    func stop() -> Int {
        queue.sync {
            guard isRunning else { return 0 }
            isRunning = false
            timer?.cancel()
            timer = nil
            let left = waitingFrames
            sink.close()
            return left
        }
    }

    /// Seconds of the songs made and not heard yet.
    var waiting: Double { Double(waitingFrames) / rate }
    /// Times the sound was asked for too late, and stopped for a moment.
    var holeCount: Int { lock.withLock { holes } }

    private var waitingFrames: Int {
        let made = lock.withLock { made }
        return max(0, made - Int(max(0, sink.heard) * rate))
    }

    private func look() {
        guard isRunning else { return }
        topUp()
        let now = ProcessInfo.processInfo.systemUptime, heard = sink.heard
        if heard > moved.heard {
            moved = (heard, now)
        } else if now - moved.at > Self.patience {
            moved.at = now
            stuck(moved.heard <= 0)
        }
    }

    private func topUp() {
        let now = Int(max(0, sink.heard) * rate)
        var next = lock.withLock { made }
        if now > next || (now == next && now > 0) {
            // The machine was busy for longer than what was ready: silence, then on from the same moment.
            next = now + Int(Self.restart * rate)
            late()
            lock.withLock {
                made = next
                holes += 1
            }
        }
        let end = now + Int(ahead * rate)
        let short = now + Int(min(Self.least, ahead) * rate)
        while next < end, next < short || ready() >= Self.block {
            render(sound, Self.block)
            sink.take(sound, frames: Self.block, at: next)
            next += Self.block
            lock.withLock { made = next }
        }
    }
}
