import Foundation

/// The room service's time on this device: everyone's place in a song is told in it. Worked out from a few
/// questions and answers. The time in an answer is somewhere between the question and its arrival, so the
/// quickest one is the most exact; clocks run at slightly different speeds, so an old one counts for less.
///
/// Times "here" are seconds of the device's steady clock (never its date, which the user can change).
struct RoomClock {
    /// How far apart two devices' clocks may run, in seconds a second.
    private static let drift = 5e-5
    private static let kept = 20

    private var asked: [(id: Int, at: Double)] = []
    /// The service's milliseconds at this device's time zero, and how uncertain that was when measured.
    private var offset: Double?
    private var uncertainty = 0.0
    private var measured = 0.0

    mutating func sent(_ id: Int, here: Double) {
        asked.removeAll { $0.id == id }
        asked.append((id, here))
        if asked.count > Self.kept { asked.removeFirst() }
    }

    mutating func received(_ id: Int, serviceTime: Double, here: Double) {
        guard let place = asked.firstIndex(where: { $0.id == id }) else { return }
        let half = (here - asked.remove(at: place).at) / 2
        guard half >= 0 else { return }
        if offset != nil, half >= uncertainty + (here - measured) * Self.drift { return }
        offset = serviceTime + half * 1000 - here * 1000
        uncertainty = half
        measured = here
    }

    /// The service's time in milliseconds; nil before the first answer.
    func now(here: Double) -> Double? { offset.map { $0 + here * 1000 } }

    mutating func clear() {
        asked = []
        offset = nil
    }
}
