import Foundation

/// "Scrivi o correggi il testo": the words as they are typed, one line under the other, put back on the times the lyrics had.
enum LyricsEditing {
    /// What the editor starts from: the lines without their times.
    static func text(of state: LyricsState) -> String {
        switch state {
        case .synced(let lines): return lines.map(\.text).joined(separator: "\n")
        case .plain(let text): return text
        case .idle, .loading, .unavailable: return ""
        }
    }

    /// `state` with its words written again as `text`. Text with times of its own (.lrc) keeps those; lyrics that followed
    /// the voice keep following it, unless they are other words altogether; nil when nothing was written.
    static func corrected(_ state: LyricsState, _ text: String) -> LyricsState? {
        let timed = LyricsText.parseLRC(text)
        if !timed.isEmpty { return .synced(timed) }
        let plain = text.replacingOccurrences(of: "\r\n", with: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !plain.isEmpty else { return nil }
        if case .synced(let lines) = state, let kept = retimed(lines, plain.components(separatedBy: "\n")) { return .synced(kept) }
        return .plain(plain)
    }

    /// The seconds between lines added after the last one.
    private static let step = 3.0

    private static func retimed(_ old: [LyricLine], _ rows: [String]) -> [LyricLine]? {
        let new = rows.map { $0.trimmingCharacters(in: .whitespaces) }
        let same = common(old.map(\.text), new)
        let anchors = same.filter { !new[$0.1].isEmpty }.count
        let oldCount = old.filter { !$0.text.isEmpty }.count, newCount = new.filter { !$0.isEmpty }.count
        // Other words with another number of lines: their times would be made up.
        guard oldCount == newCount || anchors > 0 && anchors * 3 >= newCount else { return nil }

        var result: [LyricLine] = []
        func add(_ time: TimeInterval, _ text: String, _ words: [LyricWord] = []) {
            result.append(LyricLine(id: result.count, time: time, text: text, words: words))
        }
        var fromOld = 0, fromNew = 0
        for (oldEnd, newEnd) in same + [(old.count, new.count)] {
            // The lines that changed between two that didn't: one for one, then the added ones in the time that's left.
            let before = old[fromOld..<oldEnd].filter { !$0.text.isEmpty }
            let after = new[fromNew..<newEnd].filter { !$0.isEmpty }
            for (line, text) in zip(before, after) { add(line.time, text, words(of: line, for: text)) }
            let added = after.dropFirst(before.count)
            if !added.isEmpty {
                let start = result.last?.time ?? 0
                let gap = oldEnd < old.count ? max(0, old[oldEnd].time - start) / Double(added.count + 1) : step
                for (position, text) in added.enumerated() { add(start + gap * Double(position + 1), text) }
            }
            if oldEnd < old.count { add(old[oldEnd].time, old[oldEnd].text, old[oldEnd].words) }
            (fromOld, fromNew) = (oldEnd + 1, newEnd + 1)
        }
        return result
    }

    /// The times of the line's words, for a line written again with as many words.
    private static func words(of line: LyricLine, for text: String) -> [LyricWord] {
        let new = text.split(separator: " ")
        guard !line.words.isEmpty, new.count == line.words.count, new.joined(separator: " ") == text else { return [] }
        return zip(line.words, new).enumerated().map { index, pair in
            LyricWord(time: pair.0.time, text: index == new.count - 1 ? String(pair.1) : pair.1 + " ")
        }
    }

    /// The longest run of lines that are the same in both, in order: their places in each.
    private static func common(_ old: [String], _ new: [String]) -> [(Int, Int)] {
        var longest = [[Int]](repeating: [Int](repeating: 0, count: new.count + 1), count: old.count + 1)
        for i in old.indices.reversed() {
            for j in new.indices.reversed() {
                longest[i][j] = old[i] == new[j] ? longest[i + 1][j + 1] + 1 : max(longest[i + 1][j], longest[i][j + 1])
            }
        }
        var result: [(Int, Int)] = [], i = 0, j = 0
        while i < old.count, j < new.count {
            if old[i] == new[j] {
                result.append((i, j))
                i += 1
                j += 1
            } else if longest[i + 1][j] >= longest[i][j + 1] { i += 1 } else { j += 1 }
        }
        return result
    }
}
