import Foundation

/// A word of a line and when it's sung; `text` keeps the space after it.
struct LyricWord: Hashable {
    let time: TimeInterval
    let text: String
}

struct LyricLine: Identifiable, Hashable {
    let id: Int
    let time: TimeInterval
    let text: String
    /// The line's words with their own times, when the lyrics are timed word by word.
    var words: [LyricWord] = []

    /// How many characters of `text` have been sung at `time`: all of them without word timing.
    func sungLength(at time: TimeInterval) -> Int {
        guard !words.isEmpty else { return text.count }
        return min(text.count, words.reduce(0) { $1.time <= time ? $0 + $1.text.count : $0 })
    }
}

enum LyricsState: Equatable, Hashable {
    case idle
    case loading
    case unavailable
    case synced([LyricLine])
    case plain(String)
}

/// How closely lyrics follow the voice.
enum LyricsTiming {
    case words, lines, none

    var title: String {
        switch self {
        case .words: return String(localized: "Parola per parola")
        case .lines: return String(localized: "Riga per riga")
        case .none: return String(localized: "Solo testo")
        }
    }
}

/// "Fonte dei testi" (Settings › Testi): where lyrics come from.
enum LyricsSource: String, CaseIterable, Identifiable {
    /// LRCLIB, then YouTube Music when LRCLIB has nothing.
    case auto, lrclib, youtube

    var id: String { rawValue }
    var title: String {
        switch self {
        case .auto: return String(localized: "Automatica")
        // Names, the same in every language.
        case .lrclib: return "LRCLIB"
        case .youtube: return "YouTube Music"
        }
    }
}

/// One of the lyrics found for a song, to pick from in "Fonte del testo".
struct LyricsVersion: Identifiable, Equatable {
    /// The id of the user's own (see `LyricsEditing`).
    static let own = "own"

    /// "lrclib:<record>", "youtube" or `own`: what is remembered when the user picks it.
    let id: String
    let source: LyricsSource
    let timing: LyricsTiming
    let state: LyricsState
    /// The length of the recording they were written for, in seconds.
    var duration: TimeInterval?

    var title: String { id == Self.own ? String(localized: "Il tuo testo") : source.title }

    /// The user's own words.
    static func written(_ state: LyricsState) -> LyricsVersion {
        var timing = LyricsTiming.none
        if case .synced(let lines) = state { timing = lines.contains { !$0.words.isEmpty } ? .words : .lines }
        return LyricsVersion(id: own, source: .auto, timing: timing, state: state)
    }
}

/// Reads lyrics and picks the best of several, as the Android and Windows apps do: the ones timed word by
/// word first, then line by line, as long as they were written for a recording of the same length.
enum LyricsText {
    /// The most versions "Fonte del testo" offers from LRCLIB.
    private static let mostVersions = 8
    /// Lyrics written for a recording this much longer or shorter (seconds) are another edit's.
    private static let sameLength = 4.0

    // MARK: LRCLIB's records

    /// The lyrics in LRCLIB's records, each once, the best for a song of `duration` seconds first.
    static func ranked(_ records: [[String: Any]], duration: TimeInterval?) -> [LyricsVersion] {
        var seen = Set<LyricsState>()
        let versions = records.compactMap(version)
            .map { (rank($0, duration), $0) }
            .enumerated()
            // In the records' order among equals (`sorted` alone doesn't promise it).
            .sorted { ($0.element.0, $0.offset) < ($1.element.0, $1.offset) }
            .map(\.element.1)
            .filter { seen.insert($0.state).inserted }
        return Array(versions.prefix(mostVersions))
    }

    private static func version(_ json: [String: Any]) -> LyricsVersion? {
        func text(_ key: String) -> String? {
            (json[key] as? String).flatMap { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0 }
        }
        guard let number = (json["id"] as? NSNumber)?.int64Value else { return nil }
        let length = (json["duration"] as? NSNumber)?.doubleValue
        func made(_ timing: LyricsTiming, _ state: LyricsState) -> LyricsVersion {
            LyricsVersion(id: "lrclib:\(number)", source: .lrclib, timing: timing, state: state, duration: length)
        }
        if json["instrumental"] as? Bool == true { return made(.none, .plain(String(localized: "♪ Brano strumentale"))) }
        let file = text("lyricsfile").map(parseLyricsFile) ?? []
        let spoken = file.filter { !$0.text.isEmpty }.count
        if spoken > 0, file.filter({ !$0.words.isEmpty }).count * 2 >= spoken { return made(.words, .synced(file)) }
        var lines = text("syncedLyrics").map(parseLRC) ?? []
        if lines.isEmpty { lines = file }
        if !lines.isEmpty { return made(lines.contains { !$0.words.isEmpty } ? .words : .lines, .synced(lines)) }
        return text("plainLyrics").map { made(.none, .plain($0.trimmingCharacters(in: .newlines))) }
    }

    /// Lower is better: timed for a recording of this length (word by word before line by line), then timed
    /// for another edit, then plain text; the closest length first among equals.
    private static func rank(_ version: LyricsVersion, _ duration: TimeInterval?) -> Double {
        var off = 30.0
        if let length = version.duration, let duration { off = abs(length - duration) }
        switch version.timing {
        case .words: return off + (off > sameLength ? 100 : 0)
        case .lines: return off + (off > sameLength ? 110 : 10)
        case .none: return off + 100_000
        }
    }

    // MARK: .lrc

    private static let lineStamp = #"\[(\d+):(\d+(?:[.:]\d+)?)\]"#
    private static let wordStamp = #"<(\d+):(\d+(?:[.:]\d+)?)>"#

    /// Parses "[mm:ss.xx] text" lines; a line may carry several timestamps, and its words their own ("<mm:ss.xx>word").
    static func parseLRC(_ lrc: String) -> [LyricLine] {
        guard let lineRegex = try? NSRegularExpression(pattern: lineStamp),
              let wordRegex = try? NSRegularExpression(pattern: wordStamp) else { return [] }
        func matches(_ regex: NSRegularExpression, _ text: NSString) -> [NSTextCheckingResult] {
            regex.matches(in: text as String, range: NSRange(location: 0, length: text.length))
        }
        func seconds(_ match: NSTextCheckingResult, in text: NSString) -> TimeInterval {
            let minutes = Double(text.substring(with: match.range(at: 1))) ?? 0
            let seconds = Double(text.substring(with: match.range(at: 2)).replacingOccurrences(of: ":", with: ".")) ?? 0
            return ((minutes * 60 + seconds) * 1000).rounded() / 1000
        }
        var timed: [LyricLine] = []
        for raw in lrc.components(separatedBy: .newlines) {
            let row = raw as NSString
            let stamps = matches(lineRegex, row)
            guard let last = stamps.last else { continue }
            let text = row.substring(from: last.range.location + last.range.length) as NSString
            let marks = matches(wordRegex, text)
            let words = marks.enumerated().map { position, mark in
                let start = mark.range.location + mark.range.length
                let end = position + 1 < marks.count ? marks[position + 1].range.location : text.length
                return LyricWord(time: seconds(mark, in: text), text: text.substring(with: NSRange(location: start, length: end - start)))
            }
            let plain = marks.isEmpty ? text as String
                : wordRegex.stringByReplacingMatches(in: text as String, range: NSRange(location: 0, length: text.length), withTemplate: "")
            for stamp in stamps {
                // Several times for one line (a chorus): its words are timed for one of them only.
                timed.append(line(at: seconds(stamp, in: row), plain, stamps.count == 1 ? words : []))
            }
        }
        return numbered(timed)
    }

    /// A line with its text trimmed, and its words when they add up to it.
    private static func line(at time: TimeInterval, _ text: String, _ words: [LyricWord]) -> LyricLine {
        var spoken = words.filter { !$0.text.isEmpty }
        if let first = spoken.first {
            spoken[0] = LyricWord(time: first.time, text: String(first.text.drop(while: \.isWhitespace)))
            let last = spoken[spoken.count - 1]
            let kept = last.text.lastIndex { !$0.isWhitespace }.map { String(last.text[...$0]) } ?? ""
            spoken[spoken.count - 1] = LyricWord(time: last.time, text: kept)
        }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return LyricLine(id: 0, time: time, text: trimmed, words: spoken.map(\.text).joined() == trimmed ? spoken : [])
    }

    private static func numbered(_ lines: [LyricLine]) -> [LyricLine] {
        lines.enumerated()
            .sorted { ($0.element.time, $0.offset) < ($1.element.time, $1.offset) }
            .enumerated()
            .map { LyricLine(id: $0.offset, time: $0.element.element.time, text: $0.element.element.text, words: $0.element.element.words) }
    }

    // MARK: LRCLIB's lyricsfile

    private struct Entry {
        var text: String?
        var start: TimeInterval?
        var words: [Entry] = []
    }

    /// The lines of LRCLIB's `lyricsfile`, a small YAML document: under `lines:`, each line's text and
    /// `start_ms`, with its `words:` when timed one by one. Only that part is read, loosely: what doesn't
    /// read is skipped.
    static func parseLyricsFile(_ source: String) -> [LyricLine] {
        let rows = source.components(separatedBy: .newlines)
        func trimmed(_ row: String) -> String { row.trimmingCharacters(in: .whitespaces) }
        func depth(_ row: String) -> Int { row.prefix { $0 == " " || $0 == "\t" }.count }
        guard var at = rows.firstIndex(where: { trimmed($0) == "lines:" && depth($0) == 0 }) else { return [] }
        var entries: [Entry] = []
        var indent: Int?
        /// What the keys read now belong to: the last line or the last of its words.
        var inWord = false
        func change(_ edit: (inout Entry) -> Void) {
            guard !entries.isEmpty else { return }
            let last = entries.count - 1
            if inWord, !entries[last].words.isEmpty {
                edit(&entries[last].words[entries[last].words.count - 1])
            } else {
                edit(&entries[last])
            }
        }
        at += 1
        while at < rows.count {
            let row = rows[at]
            at += 1
            if trimmed(row).isEmpty { continue }
            // The next key of the document ends the lines.
            if !row.hasPrefix(" "), !row.hasPrefix("-") { break }
            var body = trimmed(row)
            let deep = depth(row)
            if body.hasPrefix("- ") {
                let first = indent ?? deep
                indent = first
                inWord = deep > first
                if !inWord { entries.append(Entry()) } else if !entries.isEmpty { entries[entries.count - 1].words.append(Entry()) }
                body = trimmed(String(body.dropFirst(2)))
            }
            guard let colon = body.firstIndex(of: ":") else { continue }
            let value = trimmed(String(body[body.index(after: colon)...]))
            switch body[..<colon] {
            case "start_ms":
                let start = Double(value).map { $0 / 1000 }
                change { $0.start = start }
            case "text":
                var text = yamlText(value)
                if value.hasPrefix("|") || value.hasPrefix(">") {
                    // A text on lines of its own, further in than its key.
                    var block: [String] = []
                    while at < rows.count, trimmed(rows[at]).isEmpty || depth(rows[at]) > deep {
                        block.append(trimmed(rows[at]))
                        at += 1
                    }
                    text = trimmed(block.joined(separator: " "))
                }
                change { $0.text = text }
            default:
                break
            }
        }
        return numbered(entries.compactMap { entry in
            guard let start = entry.start, let text = entry.text else { return nil }
            return line(at: start, text, entry.words.compactMap { word in
                guard let time = word.start, let text = word.text else { return nil }
                return LyricWord(time: time, text: text)
            })
        })
    }

    /// A YAML scalar: plain, 'quoted' or "quoted" (nil when its quote isn't closed).
    private static func yamlText(_ value: String) -> String? {
        if value.hasPrefix("'") {
            guard value.count > 1, value.hasSuffix("'") else { return nil }
            return value.dropFirst().dropLast().replacingOccurrences(of: "''", with: "'")
        }
        if value.hasPrefix("\"") {
            guard value.count > 1, value.hasSuffix("\"") else { return nil }
            return unescaped(value.dropFirst().dropLast())
        }
        return value == "~" || value == "null" ? "" : value
    }

    private static func unescaped(_ text: Substring) -> String {
        var result = ""
        var rest = text
        while let character = rest.popFirst() {
            guard character == "\\", let escape = rest.popFirst() else {
                result.append(character)
                continue
            }
            switch escape {
            case "n", "t", "r":
                result.append(" ")
            case "x", "u":
                let digits = rest.prefix(escape == "x" ? 2 : 4)
                rest = rest.dropFirst(digits.count)
                if let scalar = UInt32(digits, radix: 16).flatMap(Unicode.Scalar.init) { result.unicodeScalars.append(scalar) }
            default:
                result.append(escape)
            }
        }
        return result
    }

    // MARK: YouTube Music

    /// The lyrics tab's page, among the tabs beside a song (its ID starts with "MPLYt").
    static func page(in next: [String: Any]) -> String? {
        J.findAll("tabRenderer", in: next["contents"]).lazy
            .compactMap { J.string(J.value($0, "endpoint", "browseEndpoint", "browseId")) }
            .first { $0.hasPrefix("MPLYt") }
    }

    /// The words of a lyrics page, not timed; nil when it has none.
    static func text(in page: [String: Any]) -> String? {
        guard let shelf = J.findAll("musicDescriptionShelfRenderer", in: page["contents"]).first else { return nil }
        let text = J.array(J.value(shelf, "description", "runs")).compactMap { J.string(J.value($0, "text")) }.joined()
            .replacingOccurrences(of: "\r\n", with: "\n")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return text.isEmpty ? nil : text
    }
}

/// The lyrics kept with the downloaded songs ("Scarica anche i testi"), one .lrc file each: timed lines
/// as "[mm:ss.xxx]", timed words as "<mm:ss.xxx>word" (the extended LRC other players read), or the plain text.
struct SavedLyrics {
    let folder: URL

    func load(_ videoId: String) -> LyricsState? {
        file(videoId).flatMap { try? String(contentsOf: $0, encoding: .utf8) }.flatMap(Self.decode)
    }

    /// Keeps `state`, unless there is nothing in it: a miss would hide lyrics added later.
    func save(_ state: LyricsState, for videoId: String) {
        let text = Self.encode(state)
        guard let file = file(videoId), !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? Data(text.utf8).write(to: file, options: .atomic)
    }

    func remove(_ videoId: String) {
        if let file = file(videoId) { try? FileManager.default.removeItem(at: file) }
    }

    func removeAll() {
        for name in (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? [] where name.hasSuffix(".lrc") {
            try? FileManager.default.removeItem(at: folder.appendingPathComponent(name))
        }
    }

    /// Only names made of an ID's characters: nothing outside the folder.
    private func file(_ videoId: String) -> URL? {
        guard (1...64).contains(videoId.utf8.count),
              videoId.utf8.allSatisfy({ (48...57).contains($0) || (65...90).contains($0) || (97...122).contains($0) || $0 == 45 || $0 == 95 })
        else { return nil }
        return folder.appendingPathComponent("\(videoId).lrc")
    }

    static func encode(_ state: LyricsState) -> String {
        switch state {
        case .synced(let lines):
            return lines.map { line in
                "[\(stamp(line.time))]" + (line.words.isEmpty ? line.text : line.words.map { "<\(stamp($0.time))>\($0.text)" }.joined())
            }.joined(separator: "\n")
        case .plain(let text): return text
        case .idle, .loading, .unavailable: return ""
        }
    }

    static func decode(_ text: String) -> LyricsState? {
        let lines = LyricsText.parseLRC(text)
        if !lines.isEmpty { return .synced(lines) }
        return text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : .plain(text)
    }

    private static func stamp(_ seconds: TimeInterval) -> String {
        let milliseconds = Int((max(0, seconds) * 1000).rounded())
        func padded(_ number: Int, _ digits: Int) -> String {
            let text = String(number)
            return String(repeating: "0", count: max(0, digits - text.count)) + text
        }
        return "\(padded(milliseconds / 60_000, 2)):\(padded(milliseconds / 1000 % 60, 2)).\(padded(milliseconds % 1000, 3))"
    }
}
