import Foundation

/// The order the lines of a song's lyrics are translated in.
enum LyricsOrder {
    /// From the line being sung to the end, then the ones already sung: when the translation is turned on
    /// halfway through a song, what is about to be heard comes first. From the top with nothing sung yet.
    static func fromSung(count: Int, sung: Int?) -> [Int] {
        guard count > 0 else { return [] }
        let start = min(max(0, sung ?? 0), count - 1)
        return Array(start..<count) + Array(0..<start)
    }
}
