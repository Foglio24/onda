import Foundation

/// How the rest of a song that is already playing is asked for (see `OpusStream`).
///
/// Several ranges at a time bring a song in sooner, but each plays only once it is whole, and they share the line: nothing
/// more plays until about all of them are in. On a slow line that is longer than what there is to play meanwhile, and the
/// song stops after its first seconds, not paused and silent. One range at a time, played as it comes, doesn't.
struct StreamLead {
    static let rangeSize = 1 << 20
    static let parallelRequests = 4

    /// The file's length in bytes.
    let total: Int
    /// The bytes one second of the song takes.
    let bytesPerSecond: Double

    /// Whether the ranges after the first `received` bytes can be asked for together. `speed` is the bytes a second the
    /// last range came at; `heard`, the seconds the song has been playing for, at most.
    func allowsParallel(received: Int, speed: Double, heard: Double) -> Bool {
        let together = min(total - received, Self.parallelRequests * Self.rangeSize)
        // With half as much again to spare: a line isn't steady, and other songs may be coming by it.
        return Double(together) / max(speed, 1) * 1.5 < Double(received) / max(bytesPerSecond, 1) - heard
    }
}
