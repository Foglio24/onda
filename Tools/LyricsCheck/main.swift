// Checks the lyrics (Seaglass/Services/LyricsText.swift), as the Android and Windows apps' tests do:
// - LRCLIB's word timing (its `lyricsfile`, YAML) is read whatever its quotes, and a broken one gives no lines;
// - word timing wins, then lines, when the length is the song's; another edit's doesn't beat this song's lines;
// - the same lyrics uploaded twice are one version; an instrumental says so;
// - lyrics kept with a download read back the same, follow it, and can't be written outside their folder;
// - a karaoke .lrc's word stamps are read; how far into its words a line is;
// - YouTube Music's lyrics tab and text are found, and anything else isn't.
// Run from the repository root: bash Tools/LyricsCheck/run.sh
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

let wordFile = """
version: '1.0'
metadata:
  title: Placeholder
  duration_ms: 200000
lines:
- text: Paper boats
  start_ms: 13140
  end_ms: 14571
  words:
  - text: 'Paper '
    start_ms: 13179
  - text: boats
    start_ms: 13900
- text: "it's a \\"test\\""
  start_ms: 27100
  words:
  - text: 'it''s '
    start_ms: 27139
  - text: "a "
    start_ms: 27528
  - text: '"test"'
    start_ms: 27819
- text: ''
  start_ms: 30000
- text: no words here
  start_ms: 31000
plain: |-
  Paper boats
"""

func record(_ id: Int, _ duration: Double, synced: String? = nil, plain: String? = nil, file: String? = nil) -> [String: Any] {
    var json: [String: Any] = ["id": id, "duration": duration, "instrumental": false]
    json["syncedLyrics"] = synced ?? NSNull()
    json["plainLyrics"] = plain ?? NSNull()
    json["lyricsfile"] = file ?? NSNull()
    return json
}
func ranked(_ records: [[String: Any]]) -> [LyricsVersion] { LyricsText.ranked(records, duration: 200) }

// MARK: Word timing

let lines = LyricsText.parseLyricsFile(wordFile)
expect(lines.map(\.text) == ["Paper boats", "it's a \"test\"", "", "no words here"], "LRCLIB's lines are read, whatever their quotes")
expect(lines.map(\.time) == [13.14, 27.1, 30, 31] && lines.map(\.id) == [0, 1, 2, 3], "with their times, in order")
expect(lines.first?.words == [LyricWord(time: 13.179, text: "Paper "), LyricWord(time: 13.9, text: "boats")], "and their words")
expect(lines.dropFirst().first?.words.map(\.text).joined() == "it's a \"test\"", "quoted words too")
expect(lines.suffix(2).allSatisfy { $0.words.isEmpty }, "a line without word timing has none")
expect(LyricsText.parseLyricsFile("").isEmpty
       && LyricsText.parseLyricsFile("lines:\n- text: 'open\n  start_ms: abc\n- start_ms: 10\n").isEmpty
       && LyricsText.parseLyricsFile("lines:\n- text: \"\\").isEmpty, "a broken lyrics file gives no lines rather than an error")
expect(LyricsText.parseLyricsFile("lines:\r\n- text: Paper boats\r\n  start_ms: 1000\r\n").map(\.text) == ["Paper boats"], "Windows line ends are fine")

// MARK: The best version

let versions = ranked([record(1, 200, plain: "Paper boats"), record(2, 200, synced: "[00:13.14] Paper boats"),
                       record(3, 201, synced: "[00:13.14] Paper boats", file: wordFile)])
expect(versions.map(\.id) == ["lrclib:3", "lrclib:2", "lrclib:1"] && versions.map(\.timing) == [.words, .lines, .none],
       "word timing wins, then lines, then plain text, when the length is the song's")
expect(ranked([record(1, 263, synced: "[00:20.00] Paper boats", file: wordFile), record(2, 200, synced: "[00:13.14] Paper boats")]).first?.id == "lrclib:2",
       "another edit's word timing doesn't beat this song's lines")
expect(ranked([record(1, 263, synced: "[00:20.00] Paper boats"), record(3, 200, plain: "x")]).first?.id == "lrclib:1",
       "but beats plain text, as before")
expect(ranked([record(1, 200, synced: "[00:13.14] Paper boats"), record(2, 200, synced: "[00:13.14] Paper boats\n"),
               record(3, 200, synced: "[00:15.00] Paper boats"), record(4, 200)]).map(\.id) == ["lrclib:1", "lrclib:3"],
       "the same lyrics uploaded twice are one version, and an empty record none")
var instrumental = record(9, 200)
instrumental["instrumental"] = true
if case .plain(let text)? = ranked([instrumental]).first?.state {
    expect(text.hasPrefix("♪"), "an instrumental says so")
} else {
    expect(false, "an instrumental says so")
}
expect(ranked([["id": "text", "duration": "long"], [:]]).isEmpty, "a record that isn't as expected is left out")

// MARK: Kept with the downloads

let synced = LyricsState.synced(lines)
expect(SavedLyrics.encode(synced).hasPrefix("[00:13.140]") && SavedLyrics.decode(SavedLyrics.encode(synced)) == synced, "lyrics kept with a download read back the same, words included")
let twoLines = LyricsState.synced([LyricLine(id: 0, time: 1.5, text: "one"), LyricLine(id: 1, time: 65.25, text: "two")])
expect(SavedLyrics.decode(SavedLyrics.encode(twoLines)) == twoLines, "so do lines")
expect(SavedLyrics.decode(SavedLyrics.encode(.plain("one\n\ntwo"))) == .plain("one\n\ntwo") && SavedLyrics.decode("  \n") == nil, "and plain text; nothing is nothing")

let folder = FileManager.default.temporaryDirectory.appendingPathComponent("lyrics-\(UUID().uuidString)")
let saved = SavedLyrics(folder: folder)
let state = LyricsState.synced([LyricLine(id: 0, time: 1.5, text: "one")])
saved.save(state, for: "abc_-123")
expect(saved.load("abc_-123") == state, "kept by the song's ID")
saved.save(.unavailable, for: "abc_-123")
expect(saved.load("abc_-123") == state, "a miss isn't kept: it would hide lyrics added later")
saved.remove("abc_-123")
expect(saved.load("abc_-123") == nil, "and gone with the download")
saved.save(state, for: "../escape")
expect(saved.load("../escape") == nil && !FileManager.default.fileExists(atPath: folder.deletingLastPathComponent().appendingPathComponent("escape.lrc").path),
       "an ID can't lead out of the folder")
saved.save(state, for: "one")
saved.save(state, for: "two")
saved.removeAll()
expect(saved.load("one") == nil && saved.load("two") == nil, "all of them go with all the downloads")
try? FileManager.default.removeItem(at: folder)

// MARK: .lrc

let karaoke = LyricsText.parseLRC("[ar:Nobody]\n[00:01.00]<00:01.00>one <00:01.50>two\n[00:03.00] three")
expect(karaoke.map(\.text) == ["one two", "three"] && karaoke.first?.words == [LyricWord(time: 1, text: "one "), LyricWord(time: 1.5, text: "two")]
       && karaoke.last?.words.isEmpty == true, "a karaoke .lrc's word stamps are read")
expect(LyricsText.parseLRC("[00:05.00][00:01:50] chorus\nno time").map(\.time) == [1.5, 5], "a line with several times is sung at each")
if let line = lines.first {
    expect(line.sungLength(at: 13.1) == 0 && line.sungLength(at: 13.2) == "Paper ".count && line.sungLength(at: 14) == line.text.count, "how far into its words a line is")
}
expect(LyricLine(id: 0, time: 1, text: "one").sungLength(at: 1) == 3, "without word timing the whole line is the one being sung")

// MARK: YouTube Music

func tab(_ id: String) -> [String: Any] { ["tabRenderer": ["endpoint": ["browseEndpoint": ["browseId": id]]]] }
expect(LyricsText.page(in: ["contents": ["tabs": [["tabRenderer": [String: Any]()], tab("MPLYt_x"), tab("MPTRt_x")]]]) == "MPLYt_x", "YouTube Music's lyrics tab is found")
expect(LyricsText.page(in: ["contents": ["tabs": [tab("MPTRt_x")]]]) == nil && LyricsText.page(in: [:]) == nil, "and only that one")
expect(LyricsText.text(in: ["contents": ["musicDescriptionShelfRenderer": ["description": ["runs": [["text": "Paper boats\r\non a lake"]]]]]]) == "Paper boats\non a lake", "with its text")
expect(LyricsText.text(in: ["contents": ["messageRenderer": [String: Any]()]]) == nil, "a page that says there are none has none")

if failures > 0 {
    print("\(failures) checks failed")
    exit(1)
}
print("All the lyrics checks passed")
