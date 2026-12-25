import Foundation

extension LyricsState {
    /// The lyrics, with every line and word `seconds` later (earlier when negative).
    func delayed(by seconds: TimeInterval) -> LyricsState {
        guard seconds != 0, case .synced(let lines) = self else { return self }
        return .synced(lines.map { line in
            LyricLine(id: line.id, time: line.time + seconds, text: line.text,
                      words: line.words.map { LyricWord(time: $0.time + seconds, text: $0.text) })
        })
    }
}

/// "Tempo del testo": how much later a song's lyrics come than they were written, in seconds, for those that
/// run early or late on YouTube Music's recording. Kept for the last 500 songs changed.
struct LyricsDelays {
    static let step: TimeInterval = 0.5
    static let limit: TimeInterval = 10
    private static let most = 500
    private static let key = "lyrics.delays"
    var defaults: UserDefaults = .standard

    /// "song <tab> seconds" each, the last changed at the end.
    private var saved: [String] { defaults.stringArray(forKey: Self.key) ?? [] }

    subscript(songID: String) -> TimeInterval {
        get {
            guard let entry = saved.last(where: { $0.hasPrefix(songID + "\t") }),
                  let seconds = Double(entry.dropFirst(songID.count + 1)), seconds.isFinite else { return 0 }
            return min(Self.limit, max(-Self.limit, seconds))
        }
        nonmutating set {
            var entries = saved.filter { !$0.hasPrefix(songID + "\t") }
            if newValue.isFinite, newValue != 0 { entries.append("\(songID)\t\(min(Self.limit, max(-Self.limit, newValue)))") }
            defaults.set(Array(entries.suffix(Self.most)), forKey: Self.key)
        }
    }
}

/// The verse picked to share as an image: a few lines in a row.
enum Verse {
    static let mostLines = 5

    /// What is picked after tapping the line `index`: it stretches to it while no more than `mostLines` lines
    /// with words are in it, or starts again from there; tapping an end leaves it out.
    static func toggled(_ verse: ClosedRange<Int>?, _ index: Int, in lines: [String]) -> ClosedRange<Int>? {
        guard lines.indices.contains(index), hasWords(lines[index]) else { return verse }
        guard let verse else { return index...index }
        if verse == index...index { return nil }
        if index == verse.lowerBound, let next = (index + 1...verse.upperBound).first(where: { hasWords(lines[$0]) }) {
            return next...verse.upperBound
        }
        if index == verse.upperBound, let last = (verse.lowerBound..<index).last(where: { hasWords(lines[$0]) }) {
            return verse.lowerBound...last
        }
        if verse.contains(index) { return index...index }
        let longer = min(index, verse.lowerBound)...max(index, verse.upperBound)
        return text(longer, in: lines).count <= mostLines ? longer : index...index
    }

    /// Its lines, without the empty ones.
    static func text(_ verse: ClosedRange<Int>, in lines: [String]) -> [String] {
        verse.filter(lines.indices.contains).map { lines[$0].trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
    }

    private static func hasWords(_ line: String) -> Bool { !line.allSatisfy(\.isWhitespace) }
}
