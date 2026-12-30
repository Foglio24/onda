// Checks the lyrics (Seaglass/Services/LyricsText.swift), as the Android and Windows apps' tests do:
// - LRCLIB's word timing (its `lyricsfile`, YAML) is read whatever its quotes, and a broken one gives no lines;
// - word timing wins, then lines, when the length is the song's; another edit's doesn't beat this song's lines;
// - the same lyrics uploaded twice are one version; an instrumental says so;
// - lyrics kept with a download read back the same, follow it, and can't be written outside their folder;
// - a karaoke .lrc's word stamps are read; how far into its words a line is;
// - YouTube Music's lyrics tab and text are found, and anything else isn't;
// - a song's lyrics move earlier or later, line and words together, and the song remembers it;
// - a verse to share is up to five lines in a row; each alphabet is written in Latin letters as it sounds.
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

// MARK: Tempo del testo

let sung = LyricsState.synced([LyricLine(id: 0, time: 0.5, text: "uno due", words: [LyricWord(time: 0.5, text: "uno "), LyricWord(time: 1, text: "due")]),
                               LyricLine(id: 1, time: 3, text: "tre")])
if case .synced(let later) = sung.delayed(by: 1.5) {
    expect(later.map(\.time) == [2, 4.5] && later[0].words.map(\.time) == [2, 2.5], "the lyrics later: the lines and their words together")
    expect(later[0].sungLength(at: 2) == 4 && later.map(\.id) == [0, 1], "the word being sung follows")
} else {
    expect(false, "delayed lyrics are still timed")
}
expect(sung.delayed(by: 0) == sung && LyricsState.plain("uno").delayed(by: 2) == .plain("uno"), "no delay, or no timing: the same lyrics")

let suite = "Seaglass.LyricsCheck.\(UUID().uuidString)"
if let defaults = UserDefaults(suiteName: suite) {
    defer { defaults.removePersistentDomain(forName: suite) }
    let delays = LyricsDelays(defaults: defaults)
    expect(delays["a"] == 0, "a song never moved has no delay")
    delays["a"] = 0.5
    delays["b"] = -42
    expect(LyricsDelays(defaults: defaults)["a"] == 0.5 && delays["b"] == -10, "the delay is the song's, ten seconds at most")
    delays["a"] = 0
    expect(defaults.stringArray(forKey: "lyrics.delays") == ["b\t-10.0"], "no delay is nothing to keep")
    for index in 0..<520 { delays["s\(index)"] = 1 }
    expect(defaults.stringArray(forKey: "lyrics.delays")?.count == 500 && delays["b"] == 0 && delays["s519"] == 1, "the last 500 songs are kept")
    defaults.set(["x\tnan", "rotto", "y\t2.0"], forKey: "lyrics.delays")
    expect(delays["x"] == 0 && delays["y"] == 2, "what can't be read is no delay")
}

// MARK: Condividi una strofa

let verseLines = ["a", "b", "", "c", "d", "e", "f", "g"]
expect(Verse.toggled(nil, 1, in: verseLines) == 1...1, "a line tapped is picked")
expect(Verse.toggled(1...1, 3, in: verseLines) == 1...3 && Verse.toggled(1...3, 5, in: verseLines) == 1...5, "another stretches the verse to it")
expect(Verse.toggled(1...5, 6, in: verseLines) == 1...6, "up to five lines with words")
expect(Verse.toggled(1...5, 7, in: verseLines) == 7...7, "one too far starts again from there")
expect(Verse.toggled(1...3, 3, in: verseLines) == 1...1 && Verse.toggled(1...5, 1, in: verseLines) == 3...5, "an end tapped again is left out, with the empty line beside it")
expect(Verse.toggled(1...5, 4, in: verseLines) == 4...4 && Verse.toggled(1...1, 1, in: verseLines) == nil, "one in the middle starts again; the only one is dropped")
expect(Verse.toggled(1...1, 2, in: verseLines) == 1...1 && Verse.toggled(1...1, 99, in: verseLines) == 1...1, "an empty line can't be picked, nor one that isn't there")
expect(Verse.text(0...3, in: verseLines) == ["a", "b", "c"] && Verse.text(6...12, in: ["a"]).isEmpty, "its text has no empty lines")

// MARK: Testo in lettere latine

func latin(_ line: String, _ others: String...) -> String? { LyricsRomanizer.romanize([line] + others)?.first }
func reads(_ words: [(String, String)], _ language: String) {
    for (word, expected) in words {
        let read = latin(word)
        expect(read == expected, "\(language): \(word) is \(expected)\(read == expected ? "" : ", not \(read ?? "nil")")")
    }
}
reads([("Привет, мир!", "Privet, mir!"), ("ещё", "yeshchyo"), ("Ещё", "Yeshchyo"), ("моё", "moyo"), ("съешь", "syesh"), ("объявление", "obyavleniye"),
       ("ЩИ", "SHCHI"), ("Щука", "Shchuka"), ("мы это", "my eto"), ("хочу", "khochu"), ("жизнь", "zhizn")], "Russian")
reads([("Київ", "Kyiv"), ("Їжак і ґудзик", "Yizhak i gudzyk"), ("щъркел", "shtarkel"), ("ъгъл", "agal"),
       ("Љубав, џеп, човек, живот", "Ljubav, džep, čovek, život")], "other Cyrillic")
expect(latin("голос", "є") == "holos" && latin("г", "її") == "h", "the song's other lines say which language it is")
reads([("Καλημέρα", "Kalimera"), ("ευχαριστώ", "efcharisto"), ("αύριο", "avrio"), ("αυτό", "afto"), ("ουρανός", "ouranos"), ("Μάιος", "Maios"),
       ("άγγελος", "angelos"), ("Μπαμπάς", "Bampas"), ("ψυχή", "psychi"), ("Θάλασσα", "Thalassa"), ("ντύσου", "dysou")], "Greek")
reads([("사랑해", "saranghae"), ("안녕하세요", "annyeonghaseyo"), ("같이", "gachi"), ("좋아", "joa"), ("좋고", "joko"), ("신라", "silla"),
       ("한국말", "hangungmal"), ("음악", "eumak"), ("독립", "dongnip"), ("없어", "eopseo"), ("읽어", "ilgeo"), ("밖에", "bakke"), ("있어", "isseo"),
       ("값", "gap"), ("노래", "norae"), ("별빛", "byeolbit"), ("많이", "mani"), ("싫어", "sireo"), ("못해", "motae"), ("축하", "chuka"),
       ("십리", "simni"), ("너의 꿈", "neoui kkum"), ("좋네", "jonne")], "Korean")
expect(LyricsRomanizer.romanize(["사랑해 baby", "oh oh", ""]) == ["saranghae baby", "", ""], "only the lines that need it")
expect(LyricsRomanizer.romanize(["una riga", "déjà vu", ""]) == nil && LyricsRomanizer.romanize(["سلام", "שלום"]) == nil, "nothing to write, or vowels nobody writes")
expect(LyricsRomanizer.romanize(["你好"]) == nil && LyricsRomanizer.romanize(["你好"], chinese: { "[\($0)]" }) == ["[你好]"], "Chinese where the system reads it")
expect(LyricsRomanizer.romanize(["世界", "あなたの"], chinese: { "[\($0)]" }) == nil, "Japanese isn't read as Chinese")
expect(LyricsRomanizer.romanize(["世界", "あなたの", "oh"], japanese: { "<\($0)>" }) == ["<世界>", "<あなたの>", ""], "it is read as Japanese, whole")
#if canImport(Darwin)
// What the system reads. Its dictionary may change a little: what is looked at is what we ask of it.
let japanese = LyricsRomanizer.romanizeWithSystem(["海が見える", "行って きます", "空を見て", "ひかり oh yeah", "町へ、君は"]) ?? []
print("     Japanese: \(japanese)")
expect(japanese.count == 5 && japanese.allSatisfy { !$0.isEmpty && $0.unicodeScalars.allSatisfy { $0.value < 0x3000 || $0 == "、" } }, "Japanese is all in Latin letters")
expect(japanese.first?.hasPrefix("umi ") == true, "a kanji is read as it sounds")
expect(japanese.count == 5 && !japanese[1].contains("tsu") && !japanese[1].contains("~") && japanese[1].contains("itte"), "a small tsu makes the next consonant longer")
expect(japanese.count == 5 && japanese[2].contains(" o ") && japanese[3].hasSuffix("oh yeah") && japanese[4].contains(" wa"), "the particles as they're said, the Latin words as they are")
expect(LyricsRomanizer.romanizeWithSystem(["你好"])?.first?.hasPrefix("n") == true, "Chinese in pinyin")
#endif

// The user's own words, on the times the lyrics had.
func edited(_ lines: [(Double, String)], _ text: String) -> [String] {
    let state = LyricsState.synced(lines.enumerated().map { LyricLine(id: $0.offset, time: $0.element.0, text: $0.element.1) })
    switch LyricsEditing.corrected(state, text) {
    case .synced(let result): return result.map { "\($0.time) \($0.text)" }
    case .plain(let text): return ["plain " + text]
    default: return []
    }
}
let verse = [(1.0, "uno"), (2.0, "due"), (3.0, ""), (4.0, "tre"), (8.0, "quattro")]
expect(edited(verse, "uno\ndue!\n\ntre\nquattro") == ["1.0 uno", "2.0 due!", "3.0 ", "4.0 tre", "8.0 quattro"], "a corrected line keeps its time")
expect(edited(verse, "uno\ndue\n\ntre\ntre e mezzo\nquattro") == ["1.0 uno", "2.0 due", "3.0 ", "4.0 tre", "6.0 tre e mezzo", "8.0 quattro"], "an added line comes between its neighbours")
expect(edited(verse, "uno\n\ntre\nquattro\ncinque") == ["1.0 uno", "3.0 ", "4.0 tre", "8.0 quattro", "11.0 cinque"], "one taken away, and one after the last")
expect(edited(verse, "a\nb\nc\nd") == ["1.0 a", "2.0 b", "4.0 c", "8.0 d"], "every line written again, as many as before")
expect(edited(verse, "altre\nparole") == ["plain altre\nparole"], "other words altogether have no times")
expect(edited(verse, "[00:05.00]ciao") == ["5.0 ciao"] && edited(verse, " \n ").isEmpty, "text with times of its own keeps them; nothing isn't lyrics")
let sungLine = LyricLine(id: 0, time: 1, text: "ciao mare", words: [LyricWord(time: 1, text: "ciao "), LyricWord(time: 1.5, text: "mare")])
if case .synced(let kept) = LyricsEditing.corrected(.synced([sungLine]), "caro mare") {
    expect(kept.first?.words == [LyricWord(time: 1, text: "caro "), LyricWord(time: 1.5, text: "mare")] && kept.first?.sungLength(at: 1.2) == 5, "a word corrected is still sung in its time")
} else { expect(false, "a line timed by words stays timed") }
expect(LyricsEditing.corrected(.unavailable, "ciao\nmare\n") == .plain("ciao\nmare") && LyricsEditing.text(of: .plain("a\nb")) == "a\nb", "a song that had no lyrics")

if failures > 0 {
    print("\(failures) checks failed")
    exit(1)
}
print("All the lyrics checks passed")
