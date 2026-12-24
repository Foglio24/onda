import Foundation

// Playlist.swift uses these app services for cover art and mixes; the import tests need neither.
enum Storage { static let covers = URL(fileURLWithPath: "/tmp") }
struct PlaylistMix: Codable, Hashable {}

var failures = 0
func expect(_ value: @autoclosure () -> Bool, _ message: String) {
    if value() { print("ok   \(message)") }
    else { failures += 1; print("FAIL \(message)") }
}
func song(_ title: String, _ artist: String = "Artist", video: String? = nil, duration: Double? = nil) -> Track {
    Track(videoId: video, title: title, artists: [artist], duration: duration)
}

do {
    var csv = "\u{FEFF}Track Name,Artist Name(s),Album Name,Track Duration (ms)\r\n"
    csv += "\"A, B\",\"Artist One, Artist Two\",\"Album \"\"Deluxe\"\"\",210000\r\n"
    for n in 1...150 { csv += "Song \(n),Artist,Album,180000\r\n" }
    csv += ",Artist,Album,180000\r\n"
    let lists = try PlaylistImportFile.read(Data(csv.utf8), fileName: "Long playlist.csv")
    let rows = lists.first?.rows ?? []
    expect(lists.count == 1 && lists[0].name == "Long playlist" && rows.count == 152,
           "CSV retains more than 100 rows and the playlist name")
    expect(rows.first?.track.title == "A, B" && rows.first?.track.album == "Album \"Deluxe\""
           && rows.first?.track.duration == 210 && rows.first?.track.primaryArtist == "Artist One",
           "CSV reads quoted commas, escaped quotes, artists and duration")
    expect(rows.last?.issue == .unavailable, "CSV reports a row whose title is missing")
    let multiline = try PlaylistImportFile.csv("title,artist\r\n\"line 1\nline 2\",Singer\r\n")
    expect(multiline.count == 2 && multiline[1][0] == "line 1\nline 2", "CSV keeps quoted newlines")
    do { _ = try PlaylistImportFile.csv("title,artist\n\"unfinished"); expect(false, "malformed CSV rejected") }
    catch { expect(true, "malformed CSV rejected") }
} catch { expect(false, "CSV parsed: \(error)") }

do {
    let items: [[String: Any]] = (0..<151).map { n in
        ["track": ["trackName": "Song \(n)", "artistName": "Artist", "albumName": "Album"]]
    }
    let data = try JSONSerialization.data(withJSONObject: ["playlists": [
        ["name": "First", "items": items + [["track": NSNull()], ["episode": ["episodeName": "Podcast", "showName": "Show"]]]],
        ["name": "Second", "items": [["localTrack": ["trackName": "Local", "artistName": "Singer"]]]],
    ]])
    let lists = try PlaylistImportFile.read(data, fileName: "Playlist1.json")
    expect(lists.count == 2 && lists[0].rows.count == 153 && lists[0].rows[150].track.title == "Song 150",
           "Spotify JSON retains all 151 songs and lets the user choose among playlists")
    expect(lists[0].rows[151].issue == .unavailable && lists[0].rows[152].issue == .unsupported,
           "unavailable rows and podcast entries remain visible")
    expect(lists[1].rows.first?.track.title == "Local", "Spotify local track metadata can be matched")
} catch { expect(false, "Spotify JSON parsed: \(error)") }

let source = ["A", "B", "C", "D", "E"].map { PlaylistImportSource.Row(track: song($0)) }
let a = song("A", video: "a"), b = song("B", video: "b"), c = song("C", video: "c")
let assembled = PlaylistImportReport.assemble(service: "Spotify", rows: source,
    matches: [.matched(a), .issue(.notFound), .matched(c), .matched(a), .issue(.searchFailed)], mayBeTruncated: true)
var tracks = assembled.tracks, report = assembled.report
expect(tracks.map(\.videoId) == ["a", "c"] && report.entries.count == 5 && report.pending.count == 3,
       "matched, missing, duplicate and failed rows are all accounted for")
expect(report.pending[1].issue == .duplicate && report.pending[2].issue == .searchFailed && report.mayBeTruncated,
       "duplicates, network errors and a possible source limit are distinct")
let bID = report.entries[1].id
expect(report.resolve(bID, with: b, in: &tracks) == .added && tracks.compactMap(\.videoId) == ["a", "b", "c"],
       "a chosen alternative is inserted between its original neighbors")
let duplicateID = report.entries[3].id
expect(report.resolve(duplicateID, with: a, in: &tracks) == .alreadyPresent && tracks.count == 3,
       "choosing a recording already in the playlist doesn't remove or duplicate it")
report.ignore(duplicateID)
expect(report.ignored.count == 1 && report.pending.count == 1, "an ignored entry remains recoverable")
report.restore(duplicateID)
expect(report.pending.count == 2 && report.entries[3].issue == .duplicate, "restoring retains the original reason")
let missing = PlaylistImportReport.assemble(service: "Spotify", rows: source, matches: [], mayBeTruncated: false)
expect(missing.report.pending.count == source.count && missing.report.pending.allSatisfy { $0.issue == .searchFailed },
       "missing search results never silently drop source rows")

do {
    var playlist = Playlist(id: UUID(), name: "Import", tracks: tracks, createdAt: Date(timeIntervalSinceReferenceDate: 0))
    playlist.importReport = report
    let restored = try JSONDecoder().decode(Playlist.self, from: JSONEncoder().encode(playlist))
    expect(restored.importReport == report && restored.tracks == tracks, "import report survives saving and reopening")
    let old = "{\"id\":\"\(UUID().uuidString)\",\"name\":\"Old\",\"tracks\":[],\"createdAt\":0}"
    let legacy = try JSONDecoder().decode(Playlist.self, from: Data(old.utf8))
    expect(legacy.importReport == nil, "older saved playlists still decode")
} catch { expect(false, "playlist persistence: \(error)") }

let wanted = song("Everlong (Live)", "Foo Fighters", duration: 260)
let live = song("Everlong (Live)", "Foo Fighters", video: "live", duration: 260)
let studio = song("Everlong", "Foo Fighters", video: "studio", duration: 260)
let wrongArtist = song("Everlong (Live)", "Someone Else", video: "wrong", duration: 260)
let tooLong = song("Everlong (Live)", "Foo Fighters", video: "long", duration: 600)
expect(InnerTube.bestImportCandidate(in: [studio, wrongArtist, tooLong, live], wanted: wanted)?.videoId == "live",
       "automatic matching checks title, artist, duration and live/remix version")
expect(InnerTube.bestImportCandidate(in: [studio, wrongArtist, tooLong], wanted: wanted) == nil,
       "uncertain versions are left for the user to choose")

// MARK: YouTube Music refusing (ImportPace, ImportSearch)

/// A YouTube Music that answers `patience` searches and then refuses, with a clock that only moves when
/// somebody waits. Everything here runs on the main actor, as the import does.
@MainActor final class FakeYouTube {
    var time: TimeInterval = 0
    var patience: Int
    var asked = 0, refused = 0
    /// Songs it has no answer for, though it does answer.
    var unknown: Set<String> = []
    init(patience: Int) { self.patience = patience }

    func wait(_ seconds: TimeInterval) { time = max(time, time + seconds) }

    func search(_ query: String) throws -> [Track] {
        asked += 1
        guard patience > 0 else { refused += 1; throw InnerTubeError.badResponse(403) }
        patience -= 1
        guard !unknown.contains(query) else { return [] }
        let title = query.replacingOccurrences(of: "Artist ", with: "")
        return [song(title, video: "v-\(title)")]
    }
}

@MainActor func refusalChecks() async {
    // The playlist a user imported: 241 songs, and YouTube Music refusing from about the 134th on.
    let rows = (1...241).map { PlaylistImportSource.Row(track: song("Song \($0)")) }
    let tube = FakeYouTube(patience: 133)
    let pace = ImportPace(now: { await tube.time }, wait: { await tube.wait($0) })
    func lookUp(_ rows: [PlaylistImportSource.Row]) async -> [PlaylistImportMatch] {
        await ImportSearch.run(rows, lookUp: { try await InnerTube.bestImportMatch(for: $0, pace: pace, search: { try await tube.search($0) }) },
                               progress: { _ in })
    }
    let first = PlaylistImportReport.assemble(service: "Spotify", rows: rows, matches: await lookUp(rows), mayBeTruncated: false)
    expect(first.tracks.count == 133 && first.report.unanswered.count == 108,
           "the songs found before a refusal are kept, the others are left to look up again (\(first.tracks.count), \(first.report.unanswered.count))")
    expect(tube.refused >= 1 && tube.refused <= 4,
           "once YouTube Music refuses, the import stops asking (\(tube.refused) searches refused)")
    let status = await pace.refusal
    expect(status?.isRefusal == true && status?.errorDescription?.contains("403") == true, "and says that it was refused")

    // Asked again at once, it asks nothing: YouTube Music is left alone for a while.
    let before = tube.asked
    var tracks = first.tracks, report = first.report
    let early = await lookUp(report.unanswered.map { PlaylistImportSource.Row(track: $0.original) })
    expect(tube.asked == before && early.count == 108, "looked up again at once, nothing is asked")
    for (entry, match) in zip(report.unanswered, early) { report.settle(entry.id, with: match, in: &tracks) }
    expect(report == first.report && tracks == first.tracks, "and nothing changes")

    // Later it answers again: only the songs left are looked up, and they go where they were.
    tube.time += ImportPace.rest + 1
    tube.patience = 1_000
    tube.unknown = ["Artist Song 200", "Song 200 Artist"]
    let left = report.unanswered
    let asked = tube.asked
    let later = await lookUp(left.map { PlaylistImportSource.Row(track: $0.original) })
    for (entry, match) in zip(left, later) { report.settle(entry.id, with: match, in: &tracks) }
    expect(tube.asked - asked == 109, "later, only the songs left are looked up (\(tube.asked - asked) searches)")
    expect(tracks.map(\.title) == rows.map(\.track.title).filter { $0 != "Song 200" },
           "and they go into the playlist where they were in the original")
    expect(report.unanswered.isEmpty && report.pending.map(\.issue) == [.notFound], "a song YouTube Music doesn't have is said to be missing")
    let cleared = await pace.refusal
    expect(cleared == nil, "an answer ends the refusal")

    // A song already there isn't added twice, and one said missing isn't turned into one without an answer.
    var twice = PlaylistImportReport.assemble(service: "Spotify", rows: Array(rows.prefix(3)),
                                              matches: [.matched(song("Song 1", video: "same")), .issue(.searchFailed), .issue(.notFound)], mayBeTruncated: false)
    twice.report.settle(twice.report.entries[1].id, with: .matched(song("Song 2", video: "same")), in: &twice.tracks)
    twice.report.settle(twice.report.entries[2].id, with: .issue(.searchFailed), in: &twice.tracks)
    expect(twice.tracks.count == 1 && twice.report.entries.map(\.issue) == [nil, .duplicate, .notFound],
           "a recording already in the playlist is said to be there, and a missing song stays missing")

    // A lost network isn't a refusal: the other songs are still looked up.
    let lost = FakeYouTube(patience: 1_000)
    let calm = ImportPace(now: { await lost.time }, wait: { await lost.wait($0) })
    let some = await ImportSearch.run(Array(rows.prefix(20)), lookUp: { track in
        if track.title == "Song 3" { throw URLError(.networkConnectionLost) }
        return try await InnerTube.bestImportMatch(for: track, pace: calm, search: { try await lost.search($0) })
    }, progress: { _ in })
    let found = some.filter { if case .matched = $0 { return true } else { return false } }.count
    expect(found == 19, "a search lost with the network costs that song only (\(found) of 20)")

    // A long list goes on at an even pace after its first songs; a short one doesn't wait.
    let slow = FakeYouTube(patience: 1_000)
    let even = ImportPace(now: { await slow.time }, wait: { await slow.wait($0) })
    for n in 1...Int(ImportPace.burst) { _ = try? await even.ask { try await slow.search("Artist Song \(n)") } }
    expect(slow.time == 0, "a playlist of \(Int(ImportPace.burst)) songs is looked up without waiting")
    for n in 1...60 { _ = try? await even.ask { try await slow.search("Artist Song \(n)") } }
    expect(abs(slow.time - 60 * ImportPace.interval) < 1.5, "then one search every \(ImportPace.interval) s (\(slow.time) s for 60)")
}
await refusalChecks()

print(failures == 0 ? "PlaylistImportCheck: all checks passed" : "PlaylistImportCheck: \(failures) failed")
if failures > 0 { exit(1) }
