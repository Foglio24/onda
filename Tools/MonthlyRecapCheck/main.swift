// Checks the monthly recap (Seaglass/Services/MonthlyRecap.swift):
// - plays recorded before this version (no title) still decode, and new ones keep their title;
// - in plays recorded before 1.37.0, a song taken up again where it was left is one listen; a song
//   played whole twice is two; a pause of more than 12 hours, or another song between, keeps plays
//   apart; plays recorded since (with a title) are taken as they are, the player joining resumed ones;
// - the month counts only its own plays: listens (from 30 seconds), minutes (all the time listened),
//   artists (one whatever their case), the top artists and songs (titles from the library for older
//   plays, none invented);
// - discoveries only when the log reaches back before the month; the period covered starts with the
//   log when it starts within the month; a month with few listens says so; an empty one is empty.
// - the year adds its months up, with the minutes of each; the archive keeps every play once, forgets what
//   the history forgets, and survives a line cut short.
// Run from the repository root: bash Tools/MonthlyRecapCheck/run.sh
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

var calendar = Calendar(identifier: .gregorian)
calendar.timeZone = TimeZone(identifier: "Europe/Rome") ?? .current
func day(_ month: Int, _ day: Int, _ hour: Int = 12, _ minute: Int = 0) -> Date {
    calendar.date(from: DateComponents(year: 2026, month: month, day: day, hour: hour, minute: minute)) ?? .distantPast
}
func play(_ id: String, _ artist: String, _ date: Date, _ listened: TimeInterval, length: TimeInterval = 200,
          title: String? = nil) -> ListenEvent {
    ListenEvent(videoId: id, artist: artist, date: date, listened: listened, length: length, skipped: false, title: title)
}

// MARK: Stored plays

let old = #"[{"videoId":"a","artist":"Old","date":800000000,"listened":120,"length":200,"skipped":false}]"#
if let decoded = try? JSONDecoder().decode([ListenEvent].self, from: Data(old.utf8)) {
    expect(decoded.count == 1 && decoded[0].title == nil, "a play recorded before this version still decodes, without a title")
} else {
    expect(false, "a play recorded before this version still decodes")
}
let withTitle = play("b", "New", day(11, 2), 100, title: "Song B")
if let data = try? JSONEncoder().encode([withTitle]), let back = try? JSONDecoder().decode([ListenEvent].self, from: data) {
    expect(back == [withTitle], "a new play keeps its title")
}

// MARK: One listen or two

let resumed = ListenHistory.merged([play("s", "A", day(11, 3, 20), 90), play("s", "A", day(11, 4, 7), 80)])
expect(resumed.count == 1 && resumed[0].listened == 170, "taken up again the next morning where it was left: one listen of 170 s")
let twice = ListenHistory.merged([play("s", "A", day(11, 3, 20), 200), play("s", "A", day(11, 3, 20, 4), 195)])
expect(twice.count == 2, "played whole twice: two listens")
let later = ListenHistory.merged([play("s", "A", day(11, 3, 8), 60), play("s", "A", day(11, 3, 21), 60)])
expect(later.count == 2, "more than 12 hours apart: two plays")
let between = ListenHistory.merged([play("s", "A", day(11, 3, 8), 60), play("t", "B", day(11, 3, 8, 5), 60),
                                    play("s", "A", day(11, 3, 8, 10), 60)])
expect(between.count == 3, "another song between: three plays")
let recorded = ListenHistory.merged([play("s", "A", day(11, 3, 20), 45, title: "S"), play("s", "A", day(11, 3, 20, 2), 45, title: "S")])
expect(recorded.count == 2, "two plays recorded since 1.37.0 (with a title) are two listens: the player joins a resumed one itself")
expect(ListenHistory.counts(play("x", "A", day(11, 1), 30)) && !ListenHistory.counts(play("x", "A", day(11, 1), 29)),
       "a listen counts from 30 seconds")

// MARK: A month

var events: [ListenEvent] = []
// October: Alpha and Beta.
events += [play("a1", "Alpha", day(10, 20), 180, title: "Alpha One"), play("b1", "Beta", day(10, 25), 180)]
// November: Alpha ×5, beta ×3 (another case), Gamma ×2 (new), Delta ×1 (new, its title only in the library),
// a play left at once, and a song taken up again (one listen).
for d in 1...5 { events.append(play("a1", "Alpha", day(11, d), 200, title: "Alpha One")) }
for d in 6...8 { events.append(play("b1", "beta ", day(11, d), 150)) }
events += [play("g1", "Gamma", day(11, 9), 120, title: "Gamma Ray"), play("g1", "Gamma", day(11, 10), 120, title: "Gamma Ray"),
           play("d1", "Delta", day(11, 11), 100),
           play("e1", "Epsilon", day(11, 12), 5, title: "Gone"),
           // Recorded before 1.37.0 (no title): a session restored the next morning, one listen.
           play("g2", "Gamma", day(11, 13, 22), 60), play("g2", "Gamma", day(11, 14, 9), 70)]
// December: one play, not November's.
events.append(play("a1", "Alpha", day(12, 1, 10), 200, title: "Alpha One"))
let november = MonthlyRecap.make(events: events.shuffled(), month: day(11, 15), calendar: calendar) { $0 == "d1" ? "Delta Song" : nil }
print("November: \(november.listens) listens, \(november.minutes) min, artists \(november.topArtists.map { "\($0.name) \($0.listens)" }), "
      + "songs \(november.topSongs.map { "\($0.title) \($0.listens)" }), discoveries \(november.discoveries ?? ["?"])")
expect(november.listens == 12, "November's listens: 5 + 3 + 2 + 1 + the one taken up again; the play left at once doesn't count (\(november.listens))")
let seconds = 5 * 200 + 3 * 150 + 2 * 120 + 100 + 5 + 60 + 70
expect(november.minutes == Int((Double(seconds) / 60).rounded()), "its minutes are all the time listened in it (\(november.minutes))")
expect(november.artistCount == 4, "four artists counted, Beta once whatever its case (\(november.artistCount))")
expect(november.topArtists.map(\.name) == ["Alpha", "beta", "Gamma", "Delta"],
       "the most listened artists first, equals by time listened (\(november.topArtists.map(\.name)))")
expect(november.topArtists.first?.listens == 5, "Alpha five times")
expect(november.topSongs.first?.title == "Alpha One" && november.topSongs.contains { $0.title == "Gamma Ray" },
       "the top songs with their titles")
expect(!november.topSongs.contains { $0.videoId == "b1" }, "a song with no title anywhere isn't shown (none invented)")
expect(MonthlyRecap.make(events: events, month: day(11, 15), calendar: calendar) { $0 == "d1" ? "Delta Song" : nil }
        .topSongs.count == 3, "three top songs at most")
expect(november.discoveries == ["Gamma", "Delta"], "discoveries: the artists never heard before November (\(november.discoveries ?? []))")
expect(november.coveredFrom == day(11, 1, 0), "a month the log covers whole starts on its first day")
expect(!november.hasFewListens, "twelve listens aren't few")

// The log's first month: it starts in the middle, and first times can't be told.
let october = MonthlyRecap.make(events: events, month: day(10, 1), calendar: calendar)
expect(october.coveredFrom == day(10, 20), "the period covered starts with the log's first play (20 October)")
expect(october.discoveries == nil, "no discoveries where the log doesn't reach back before the month")
expect(october.hasFewListens && october.listens == 2, "two listens are few: the recap says so")

// An empty month, and the months there are.
let september = MonthlyRecap.make(events: events, month: day(9, 10), calendar: calendar)
expect(september.listens == 0 && september.minutes == 0 && september.topArtists.isEmpty && september.coveredFrom == nil,
       "a month before the log is empty and covers nothing")
let none = MonthlyRecap.make(events: [], month: day(11, 10), calendar: calendar)
expect(none.listens == 0 && none.logStart == nil && none.discoveries == nil, "with no log the recap is empty")
let months = MonthlyRecap.months(events: events, now: day(12, 5), calendar: calendar)
expect(months == [day(12, 1, 0), day(11, 1, 0), day(10, 1, 0)], "the months with plays, the most recent first")
expect(MonthlyRecap.months(events: [], now: day(12, 5), calendar: calendar) == [day(12, 1, 0)], "with no plays, this month only")

// MARK: The year

func date(_ year: Int, _ month: Int, _ day: Int) -> Date {
    calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12)) ?? .distantPast
}
var yearPlays: [ListenEvent] = []
for index in 0..<6 { yearPlays.append(play("m\(index % 2)", "Marea", date(2026, 3, 2 + index), 180, title: "Marea \(index % 2)")) }
for index in 0..<4 { yearPlays.append(play("o", "Onda", date(2026, 8, 2 + index), 120, title: "Onda")) }
yearPlays.append(play("v", "Vecchio", date(2025, 12, 31), 600, length: 700, title: "Vecchio"))
yearPlays.append(play("n", "Nuovo", calendar.date(from: DateComponents(year: 2027, month: 1, day: 1)) ?? .distantPast, 100, title: "Nuovo"))
let year = MonthlyRecap.make(events: yearPlays.shuffled(), period: .year(date(2026, 7, 1)), calendar: calendar)
expect(year.isYear && year.listens == 10 && year.minutes == 26, "the year has its own plays only: \(year.listens) listens, \(year.minutes) minutes")
expect(year.minutesByMonth == [0, 0, 18, 0, 0, 0, 0, 8, 0, 0, 0, 0] && year.busiestMonth == 3, "its months, and the one with the most music")
expect(year.topArtists.map(\.name) == ["Marea", "Onda"] && year.topSongs.first?.videoId == "o", "its artists and songs")
expect(year.discoveries == ["Marea", "Onda"], "who was new that year")
expect(year.start == calendar.date(from: DateComponents(year: 2026)) && year.coveredFrom == year.start, "from its first day, when the log goes back before it")
let march = MonthlyRecap.make(events: yearPlays, month: date(2026, 3, 10), calendar: calendar)
expect(!march.isYear && march.minutesByMonth.isEmpty && march.busiestMonth == nil, "a month has no months")
// Italy's year and month start an hour before Greenwich's.
expect(year.fileName(calendar) == "Seaglass 2026" && march.fileName(calendar) == "Seaglass 2026-03", "its picture is named after it: \(year.fileName(calendar)), \(march.fileName(calendar))")
expect(MonthlyRecap.years(events: yearPlays, now: date(2026, 12, 5), calendar: calendar).map { calendar.component(.year, from: $0) } == [2027, 2026, 2025],
       "the years with plays, the most recent first")
expect(MonthlyRecap.make(events: [], period: .year(date(2026, 7, 1)), calendar: calendar).busiestMonth == nil, "a year without music has no busiest month")

// MARK: The archive

let folder = FileManager.default.temporaryDirectory.appendingPathComponent("SeaglassArchive-\(UUID().uuidString)")
try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
let archiveFile = folder.appendingPathComponent("listening-archive.jsonl")
let archive = ListeningArchive(file: archiveFile)
let plays = (0..<20).map { play("p\($0 % 5)", "Artista", date(2026, 1, 1).addingTimeInterval(Double($0) * 1000 + 0.123), 60, title: "Riga\n\($0)") }
let nothing = await archive.read()
expect(nothing.isEmpty, "no archive, no plays")
_ = await archive.append(Array(plays[0..<10]))
_ = await archive.append(Array(plays[8..<20]))
let archived = await archive.read()
expect(archived == plays, "every play once, though two were written twice, exactly as they were")
if let handle = try? FileHandle(forWritingTo: archiveFile) {
    _ = try? handle.seekToEnd()
    handle.write(Data("{\"videoId\":\"cut".utf8))
    try? handle.close()
}
let last = play("z", "Artista", date(2026, 6, 1), 60)
_ = await archive.append([last])
let afterCut = await archive.read()
expect(afterCut == plays + [last], "a line cut short is skipped, and the next one isn't lost with it")
_ = await archive.remove(["p1", "none"])
let forgotten = await ListeningArchive(file: archiveFile).read()
expect(forgotten == (plays + [last]).filter { $0.videoId != "p1" }, "a song removed from the history leaves the archive")
_ = await archive.remove(nil)
let cleared = await archive.read()
expect(cleared.isEmpty && !FileManager.default.fileExists(atPath: archiveFile.path), "clearing the history clears it")
try? FileManager.default.removeItem(at: folder)
expect(ListeningArchive.overflow(plays, limit: 10, margin: 10).isEmpty, "the log has some margin")
expect(ListeningArchive.overflow(plays, limit: 10, margin: 9) == Array(plays[0..<10]), "then its oldest plays go, down to the limit")
expect(ListeningArchive.joined(plays, Array(plays[15...]) + [last]) == plays + [last], "a play in both is one")

// The listening statistics: hours, days of the week, a month's days, and days in a row.
let heard = [play("s1", "A", day(11, 2, 8), 600, length: 600, title: "One"), play("s1", "A", day(11, 2, 23, 50), 600, length: 600, title: "One"),
             play("s2", "B", day(11, 3, 8), 300, length: 300, title: "Two"), play("s3", "B", day(11, 4, 8), 10, length: 300, title: "Three"),
             play("s2", "B", day(10, 31, 12), 120, length: 300, title: "Two"), play("s4", "C", day(11, 1, 12), 120, length: 300)]
let stats = ListeningStats.make(events: heard.shuffled(), month: day(11, 15), now: day(11, 4, 20), calendar: calendar)
expect(stats.minutes == 27 && stats.listens == 4 && stats.activeDays == 3 && stats.minutesADay == 9, "a month's minutes, listens and days")
expect(stats.minutesByHour.count == 24 && stats.minutesByHour[8] == 15 && stats.minutesByHour[23] == 10, "a play belongs to the hour it started in")
expect(stats.minutesByDay.count == 30 && Array(stats.minutesByDay[0..<4]) == [2, 20, 5, 0], "and to its day")
let monday = calendar.component(.weekday, from: day(11, 2)) - 1
expect(stats.minutesByWeekday.count == 7 && stats.minutesByWeekday[monday] == 20, "and to its day of the week")
expect(stats.streak == 4 && stats.bestStreak == 4, "days in a row go over the month's end; today isn't over")
let whole = ListeningStats.make(events: heard, month: nil, now: day(11, 9), calendar: calendar)
expect(whole.minutes == 29 && whole.minutesByDay.isEmpty && whole.streak == 0 && whole.bestStreak == 4, "everything; a streak that ended is only the best one")
let silence = ListeningStats.make(events: [], month: day(2, 1), now: day(2, 1), calendar: calendar)
expect(silence.minutes == 0 && silence.minutesADay == 0 && silence.streak == 0 && silence.minutesByDay.count == 28, "no listening")
let onTheDay = ListeningStats.songs(events: heard, on: day(11, 2, 3), calendar: calendar)
expect(onTheDay.map(\.id) == ["s1"] && onTheDay.first?.listens == 2, "a day's songs, each once")
expect(ListeningStats.songs(events: heard, on: day(11, 1), calendar: calendar).isEmpty, "a song without a title is left out")
expect(ListeningStats.songs(events: heard, on: day(11, 1), calendar: calendar) { _ in "Four" }.map(\.title) == ["Four"], "unless the library knows it")

print(failures == 0 ? "MonthlyRecapCheck: all passed" : "MonthlyRecapCheck: \(failures) failed")
exit(failures == 0 ? 0 : 1)
