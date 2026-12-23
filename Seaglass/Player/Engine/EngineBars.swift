import Foundation

/// A song's beats and where its bars start, for loops cut on them. Beats found one by one are each a few
/// milliseconds off, which a loop repeats at every round until it limps: its length comes from many of them
/// together.
struct EngineBars: Equatable, Sendable {
    /// Every beat, and those that start a bar (seconds of the song).
    let beats: [Double]
    let starts: [Double]
    /// A beat's length, as a whole.
    let beat: Double
    /// The song keeps one tempo throughout: its beats are at `gridStart` and every `beat` from there.
    let gridStart: Double?
    /// Where its sound ends.
    let end: Double

    /// The loops there are, in bars.
    static let lengths = [1, 2, 4, 8]
    /// A loop's two ends come this long before the beats: a beat's attack starts before the moment it is
    /// counted at, and is heard whole.
    static let early = 0.02

    /// The loop of `bars` bars around `time`: from the bar playing, or from the next one when it is about to
    /// start. `earliest`: it can't start before that. `current`: the loop already going round, which keeps its
    /// start. Nil: there aren't that many bars.
    func loop(of bars: Int, at time: Double, from earliest: Double = 0, changing current: EngineLoop? = nil) -> EngineLoop? {
        guard bars > 0, beat > 0.2, beat < 2, !starts.isEmpty else { return nil }
        let length = Double(4 * bars) * beat, wanted = current.map { $0.start + Self.early } ?? time + beat / 2
        // The last bar begun by then; where too little is left, an earlier one.
        let fits = starts.filter { $0 - Self.early >= max(0, earliest) && $0 + length <= end + beat }
        guard let start = fits.last(where: { $0 <= wanted + 0.05 }) ?? fits.first, start < max(time, earliest) + 8 * beat else { return nil }
        let place = steady(start, bars: bars)
        // Made longer or shorter, it keeps the very start it has.
        let kept = current.flatMap { abs($0.start + Self.early - start) < 0.1 ? $0.start : nil }
        let from = max(0, kept ?? place.start - Self.early)
        return EngineLoop(start: from, end: from + place.length)
    }

    /// The bar's start and the stretch's length, freed from the error of any one beat.
    private func steady(_ start: Double, bars: Int) -> (start: Double, length: Double) {
        let count = Double(4 * bars)
        if let gridStart {
            let near = gridStart + ((start - gridStart) / beat).rounded() * beat
            if abs(near - start) < beat / 4 { return (near, count * beat) }
        }
        // The straight line nearest to the beats around it: two bars before, two after.
        var numbers: [Double] = [], times: [Double] = []
        for time in beats where time > start - 8.5 * beat && time < start + (count + 8.5) * beat {
            let number = ((time - start) / beat).rounded()
            // Counted from the beat before, so a tempo that moves doesn't lose count.
            let counted = zip(numbers, times).suffix(1).map { $0 + max(1, ((time - $1) / beat).rounded()) }.first ?? number
            numbers.append(counted)
            times.append(time)
        }
        guard numbers.count >= 6 else { return (start, count * beat) }
        let meanNumber = numbers.reduce(0, +) / Double(numbers.count), meanTime = times.reduce(0, +) / Double(times.count)
        var over = 0.0, under = 0.0
        for (number, time) in zip(numbers, times) {
            over += (number - meanNumber) * (time - meanTime)
            under += (number - meanNumber) * (number - meanNumber)
        }
        let slope = over / max(under, 1e-9)
        guard abs(slope / beat - 1) < 0.1, let own = zip(numbers, times).min(by: { abs($0.1 - start) < abs($1.1 - start) }) else {
            return (start, count * beat)
        }
        let made = meanTime + slope * (own.0 - meanNumber)
        return abs(made - start) < beat / 4 ? (made, count * slope) : (start, count * slope)
    }
}
