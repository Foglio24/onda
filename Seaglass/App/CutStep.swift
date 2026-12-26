import Foundation

/// One change of the position a song is said to be at, for the scene of the songs cut off halfway (`LaunchScene`, "cut").
struct CutStep: Equatable {
    var from, to: Double
    /// Seconds of the clock since the change before.
    var took: Double
    /// The longest the scene itself went without looking meanwhile: it looks every 50 ms, on the main thread too.
    var late: Double

    /// How long the music stood still at most, and where; how far it went back; how much of it was skipped.
    ///
    /// The position comes by the main thread. When that is held up the music goes on, and the position catches up at once:
    /// in one change (17.25, then 18.10 after 0.87 s), or in two that are one step (17.00, then 17.25 after 0.89 s, then
    /// 18.10 after 0.08 s more). Neither is a stop nor music skipped. Only when the scene was held up as well, though, and
    /// for less than a second: anything else is what it looks like.
    static func measure(_ steps: [CutStep]) -> (still: Double, at: Double, back: Double, skipped: Double) {
        var still = 0.0, at = 0.0, back = 0.0, skipped = 0.0, i = 0
        while i < steps.count {
            var step = steps[i], stood = step.took
            let behind = step.took - (step.to - step.from)
            if step.took > 0.5, step.took < 1, step.late > 0.3 {
                if behind <= 0.3 {
                    stood = max(0, behind)
                } else if i + 1 < steps.count {
                    let next = steps[i + 1]
                    if next.took < 0.3, (next.to - next.from) - next.took > 0.3 {
                        step = CutStep(from: step.from, to: next.to, took: step.took + next.took, late: step.late)
                        stood = max(0, step.took - (step.to - step.from))
                        i += 1
                    }
                }
            }
            if stood > still { (still, at) = (stood, step.from) }
            back = max(back, step.from - step.to)
            skipped = max(skipped, step.to - step.from - step.took)
            i += 1
        }
        return (still, at, back, skipped)
    }
}
