import Foundation

/// The sleep timer's end: over its last `length` seconds the music goes down little by little, then pauses, so
/// it doesn't stop dead on someone falling asleep. The same curve as the Android and Windows apps'.
enum SleepFade {
    static let length: TimeInterval = 20
    /// How often the volume is set while it goes down: a step no one can hear.
    static let step: TimeInterval = 0.1
    /// What is already on its way to the speaker when the music pauses.
    private static let after: TimeInterval = 0.5

    /// How loud the music plays `left` seconds before the pause, of its own volume: the ear hears the square
    /// go down evenly.
    static func gain(left: TimeInterval) -> Float {
        let part = Float(min(1, max(0, left / length)))
        return part * part
    }

    /// Waits for `end`, goes down through `quiet` and pauses. The volume comes back only once the music has
    /// stopped, or at once if the timer is turned off (the task cancelled: `wait` throws).
    @MainActor
    static func run(until end: Date, now: () -> Date = { .now },
                    wait: (TimeInterval) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
                    quiet: (Float) -> Void, pause: () -> Void) async {
        defer { quiet(1) }
        do {
            let before = end.timeIntervalSince(now()) - length
            if before > 0 { try await wait(before) }
            while true {
                let left = end.timeIntervalSince(now())
                quiet(gain(left: left))
                if left <= 0 { break }
                try await wait(min(step, left))
            }
            pause()
            try await wait(after)
        } catch {
            // Turned off, or set again.
        }
    }
}
