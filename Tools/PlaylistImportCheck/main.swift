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
do {
    var cut = assembled.report
    cut.isWhole()
    expect(!cut.mayBeTruncated && cut.entries == assembled.report.entries, "once the whole playlist was read, the summary no longer says it may be cut")
}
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

/// What a refusal costs, and what is remembered of it when Seaglass is closed and opened again.
@MainActor func restChecks() async {
    final class Kept: @unchecked Sendable { var state: ImportPace.State? }
    let tube = FakeYouTube(patience: 0), kept = Kept()
    func open() -> ImportPace {
        ImportPace(now: { await tube.time }, wait: { await tube.wait($0) }, load: { kept.state }, save: { kept.state = $0 })
    }
    func ask(_ pace: ImportPace) async -> Bool { (try? await pace.ask { try await tube.search("Artist Song") }) != nil }
    var pace = open()
    // Four searches go out together: refused together, they are one refusal.
    await withTaskGroup(of: Void.self) { group in for _ in 0..<4 { group.addTask { _ = await ask(pace) } } }
    var left = await pace.restLeft
    expect(left == ImportPace.rest, "the searches refused together are one refusal (\(left ?? 0) s of rest)")

    // Closed and opened again: the same rest, and nothing asked.
    pace = open()
    tube.time += 60
    let asked = tube.asked
    let early = await ask(pace)
    left = await pace.restLeft
    expect(!early && tube.asked == asked && left == ImportPace.rest - 60, "a refusal outlives Seaglass being closed")

    // Refused again as soon as it asks: twice the rest, then twice again, never more than an hour.
    var rests: [TimeInterval] = []
    for _ in 0..<5 {
        tube.time += (await pace.restLeft ?? 0) + 1
        let before = tube.asked
        _ = await ask(pace)
        expect(tube.asked == before + 1, "after the rest, it asks again")
        rests.append(await pace.restLeft ?? 0)
    }
    expect(rests == [600, 1200, 2400, 3600, 3600], "each refusal that follows doubles the rest (\(rests))")

    // Answered again after a rest: no hundred searches at once, an even and slower pace.
    tube.time += (await pace.restLeft ?? 0) + 1
    tube.patience = 10_000
    var start = tube.time
    for _ in 1...61 { _ = await ask(pace) }
    expect(abs(tube.time - start - 60 * ImportPace.slowInterval) < 2, "after a refusal the searches go out one at a time (\(tube.time - start) s for 60)")
    // Long after, as if it had never happened.
    tube.time += ImportPace.caution + ImportPace.burst * ImportPace.interval
    start = tube.time
    for _ in 1...Int(ImportPace.burst) { _ = await ask(pace) }
    expect(tube.time == start, "an hour later, a playlist goes at once again")
    tube.patience = 0
    _ = await ask(pace)
    left = await pace.restLeft
    expect(left == ImportPace.rest, "and a new refusal starts from the short rest")

    // The searches made count for the next opening too.
    tube.time += (left ?? 0) + ImportPace.caution + 1_000
    tube.patience = 10_000
    pace = open()
    for _ in 1...Int(ImportPace.burst) { _ = await ask(pace) }
    start = tube.time
    pace = open()
    _ = await ask(pace)
    expect(tube.time > start, "opening Seaglass again doesn't give another \(Int(ImportPace.burst)) searches at once")

    // A clock set back doesn't leave YouTube Music refusing for days.
    tube.patience = 0
    _ = await ask(pace)
    tube.time -= 3 * 86_400
    left = await pace.restLeft
    expect(left == nil, "a clock set back ends the rest")
}
await restChecks()

// MARK: Songs already in the library

do {
    let hotline = Track(videoId: nil, title: "Hotline", artists: ["Drake", "Guest"], duration: 200)
    let there = song("Hotline", "Drake", video: "h1", duration: 201).retainingIdentity(of: hotline)
    let known = ImportKnownSongs([song("Other", "Drake", video: "o1"), there])
    expect(known.match(hotline)?.videoId == "h1", "a song an import already brought in is taken from the library, without a search")
    expect(known.match(song("Hotline", "Someone")) == nil, "another artist's isn't")
    expect(known.match(song("Hotline", "Drake", duration: 320)) == nil, "nor a version of another length")
    // A song of Last.fm's keeps its first search result, whatever it was: only a song that agrees is taken.
    let wrong = song("Something else", "Tribute Band", video: "w1").retainingIdentity(of: song("Rare", "Singer"))
    expect(ImportKnownSongs([wrong]).match(song("Rare", "Singer")) == nil, "nor a song that only once stood for it")
    expect(ImportKnownSongs([song("Hotline", "Drake", video: "h1")]).match(hotline) == nil, "nor one that never came from an import")
}

// MARK: The wider search

func run(_ text: String, artist: Bool = false) -> [String: Any] {
    artist ? ["text": text, "navigationEndpoint": ["browseEndpoint": ["browseId": "UC1", "browseEndpointContextSupportedConfigs":
        ["browseEndpointContextMusicConfig": ["pageType": "MUSIC_PAGE_TYPE_ARTIST"]]]]] : ["text": text]
}
func titleRun(_ title: String, _ video: String, _ type: String) -> [String: Any] {
    ["text": title, "navigationEndpoint": ["watchEndpoint": ["videoId": video, "watchEndpointMusicSupportedConfigs":
        ["watchEndpointMusicConfig": ["musicVideoType": type]]]]]
}
func row(_ title: String, _ video: String, _ type: String, _ byline: [[String: Any]]) -> [String: Any] {
    ["musicResponsiveListItemRenderer": ["flexColumns": [
        ["musicResponsiveListItemFlexColumnRenderer": ["text": ["runs": [titleRun(title, video, type)]]]],
        ["musicResponsiveListItemFlexColumnRenderer": ["text": ["runs": byline]]],
    ]]]
}
/// The unfiltered search for "Drake Hotline Bling" as YouTube Music answered on 2026-12-24, trimmed: the
/// song itself is missing, its official video is the top result.
let hotlineAnswer: [String: Any] = ["contents": ["sections": [
    ["musicCardShelfRenderer": [
        "title": ["runs": [titleRun("Hotline Bling", "uxpDa-c-4Mc", "MUSIC_VIDEO_TYPE_OMV")]],
        "subtitle": ["runs": [run("Video"), run(" • "), run("Drake", artist: true), run(" • "), run("2.1B views"), run(" • "), run("4:56")]],
    ]],
    ["musicShelfRenderer": ["contents": [
        row("Drake - Hotline Bling", "FRemCHE1XBE", "MUSIC_VIDEO_TYPE_UGC", [run("Video"), run(" • "), run("Drake Media"), run(" • "), run("44K views")]),
        row("Hotline Bling", "Hp73gMKFpKI", "MUSIC_VIDEO_TYPE_ATV", [run("Song"), run(" • "), run("Carlos Zaur", artist: true)]),
    ]]],
]]]
do {
    let hotline = song("Hotline Bling", "Drake", duration: 267)
    let found = InnerTube.recordings(in: hotlineAnswer)
    expect(found.map(\.track.videoId) == ["uxpDa-c-4Mc", "FRemCHE1XBE", "Hp73gMKFpKI"] && found.map(\.isOfficial) == [true, false, true],
           "the wider search reads the top result first, and tells official recordings from users' videos")
    expect(found.first?.track.primaryArtist == "Drake" && found.first?.track.duration == 296, "the top result has its artist and length")
    expect(InnerTube.bestWiderCandidate(in: found, wanted: hotline)?.videoId == "uxpDa-c-4Mc",
           "a song missing from the songs is matched to its official video")
    expect(InnerTube.bestWiderCandidate(in: Array(found.dropFirst()), wanted: hotline) == nil,
           "a user's video or another artist's version is never matched by itself")
    expect(InnerTube.bestWiderCandidate(in: found, wanted: song("Hotline Bling", "Drake", duration: 180)) == nil,
           "nor is an official video of another length")
    let unknownLength = InnerTube.Recording(track: song("Hotline Bling", "Drake", video: "x"), isOfficial: true)
    expect(InnerTube.bestWiderCandidate(in: [unknownLength], wanted: hotline) == nil, "nor one whose length isn't known")
    func official(_ title: String, _ duration: TimeInterval) -> InnerTube.Recording {
        InnerTube.Recording(track: song(title, "Drake", video: "x", duration: duration), isOfficial: true)
    }
    for title in ["Hotline Bling (En Vivo)", "Hotline Bling (Dal vivo)", "Hotline Bling - Ao Vivo", "Hotline Bling (Official Teaser)"] {
        expect(InnerTube.bestWiderCandidate(in: [official(title, 270)], wanted: hotline) == nil, "nor another version: \(title)")
    }
    for title in ["Hotline Bling (Official Video)", "Hotline Bling [Official Music Video]", "Hotline Bling (feat. Someone)", "Hotline Bling (Video ufficiale)"] {
        expect(InnerTube.bestWiderCandidate(in: [official(title, 270)], wanted: hotline) != nil, "the same song is taken: \(title)")
    }
    expect(InnerTube.bestWiderCandidate(in: [official("Hotline Bling", 270)], wanted: song("Hotline Bling (En Vivo)", "Drake", duration: 267)) == nil,
           "nor the studio version for a live one")
    expect(InnerTube.bestWiderCandidate(in: [official("Hotline Bling", 30)], wanted: Track(videoId: nil, title: "Hotline Bling", artists: ["Drake"])) == nil,
           "nor anything for a song whose own length isn't known")
    // A guest is the same song; other musicians, or a concert named after the guest, aren't.
    for title in ["Hotline Bling (Con Banda)", "Hotline Bling (Con Mariachi)", "Hotline Bling (With Orchestra)", "Hotline Bling (feat. Someone, En Vivo)",
                  "Hotline Bling (feat. Someone [En Vivo])", "Hotline Bling - feat. Someone - Dal vivo", "Hotline Bling (with Someone, Live Session)"] {
        expect(InnerTube.bestWiderCandidate(in: [official(title, 270)], wanted: hotline) == nil, "nor another recording: \(title)")
    }
    expect(InnerTube.bestWiderCandidate(in: [official("Hotline Bling", 270)], wanted: song("Hotline Bling (Con Banda)", "Drake", duration: 267)) == nil,
           "nor the plain song for the one with a band")
    let duet = Track(videoId: nil, title: "Hotline Bling (with Someone)", artists: ["Drake", "Someone"], duration: 267)
    expect(InnerTube.bestWiderCandidate(in: [official("Hotline Bling", 270)], wanted: duet) != nil, "a duet is taken when the note names its other artist")
    // YouTube Music writes the guest in the language of the app (read from its answers on 2026-12-24).
    let war = Track(videoId: nil, title: "War (feat. Lil Tjay)", artists: ["Pop Smoke", "Lil Tjay"], duration: 224)
    for title in ["War (feat. Lil Tjay)", "War (con Lil Tjay)", "War (avec Lil Tjay)", "War (part. Lil Tjay)", "War（合作音乐人：Lil Tjay）",
                  "War（feat. Lil Tjay）", "\u{202b}War (بمشاركة Lil Tjay)"] {
        let translated = song(title, "Pop Smoke", video: "x", duration: 222)
        expect(InnerTube.bestImportCandidate(in: [translated], wanted: war) != nil, "a guest in another language is the same song: \(title)")
        expect(InnerTube.bestWiderCandidate(in: [InnerTube.Recording(track: translated, isOfficial: true)], wanted: war) != nil,
               "in the wider search too: \(title)")
    }
    expect(InnerTube.bestWiderCandidate(in: [InnerTube.Recording(track: song("War (Lil Tjay Remix)", "Pop Smoke", video: "x", duration: 222), isOfficial: true)],
                                        wanted: war) == nil, "but not the guest's remix")
    // Remixers are credited as artists too: their name in the note isn't enough, on either side.
    for note in ["Someone Edit", "Someone Mix", "Someone Rework", "Someone Dub", "Edit by Someone", "Mix by Someone", "Rework by Someone"] {
        func credited(_ title: String) -> Track { Track(videoId: "x", title: title, artists: ["Drake", "Someone"], duration: 267) }
        for (theirs, ours) in [("Hotline Bling (\(note))", "Hotline Bling"), ("Hotline Bling", "Hotline Bling (\(note))"), ("Hotline Bling - \(note)", "Hotline Bling")] {
            expect(InnerTube.bestWiderCandidate(in: [InnerTube.Recording(track: credited(theirs), isOfficial: true)], wanted: credited(ours)) == nil,
                   "a remixer's version isn't the song: \(theirs) for \(ours)")
        }
    }
    // Without a link to the artist the byline is plain text, after what YouTube Music calls the row in each
    // language of the app (read from its answers on 2026-12-24).
    for label in ["Song", "Brano", "Titre", "Canción", "Titel", "Música", "歌曲", "曲", "Композиция", "Şarkı", "أغنية",
                  "Video", "Vidéo", "Vídeo", "视频", "動画", "Видео", "فيديو"] {
        let answer = ["contents": [row("Song", "v", "MUSIC_VIDEO_TYPE_ATV", [run(label), run(" • "), run("Various Artists"), run(" • "), run("3:45")])]]
        expect(InnerTube.recordings(in: answer).first?.track.artist == "Various Artists", "\(label) is never taken for the artist")
    }
    expect(InnerTube.recordings(in: ["contents": ["x": 1]]).isEmpty, "an answer with another shape gives nothing")
}
@MainActor func widerSearchChecks() async {
    // It is asked last, once, at the import's pace, and never after a refusal.
    let hotline = song("Hotline Bling", "Drake", duration: 267)
    let tube = FakeYouTube(patience: 1_000)
    tube.unknown = ["Drake Hotline Bling", "Hotline Bling Drake"]
    let pace = ImportPace(now: { await tube.time }, wait: { await tube.wait($0) })
    var wider = 0
    func lookUp(_ wanted: Track) async throws -> Track? {
        try await InnerTube.bestImportMatch(for: wanted, pace: pace, search: { try await tube.search($0) },
                                            wider: { _ in wider += 1; return InnerTube.recordings(in: hotlineAnswer) })
    }
    let found = try? await lookUp(hotline)
    expect(found?.videoId == "uxpDa-c-4Mc" && tube.asked == 2 && wider == 1, "a song the songs' filter leaves out is found by the wider search")
    _ = try? await lookUp(song("Song 1", duration: 200))
    expect(wider == 1, "which isn't asked for a song already found")
    _ = try? await lookUp(song("Hotline Bling", "Drake"))
    expect(wider == 1, "nor for one whose length isn't known")
    tube.patience = 0
    do { _ = try await lookUp(hotline); expect(false, "a refusal is thrown") } catch { expect(wider == 1, "nor once YouTube Music refuses") }
}
await widerSearchChecks()

// MARK: The link of one song (SongLink), pasted in Search

func songLinkChecks() {
    func link(_ text: String) -> SongLink? { SongLink.parse(text) }
    expect(link("Ascolta: https://open.spotify.com/intl-it/track/4uLU6hMCjMI75M1A2tKUQC?si=abc bella") == .spotify("4uLU6hMCjMI75M1A2tKUQC")
           && link("spotify:track:4uLU6hMCjMI75M1A2tKUQC") == .spotify("4uLU6hMCjMI75M1A2tKUQC"), "a Spotify song's link, with words around it")
    expect(link("https://music.apple.com/it/album/x/1559523357?i=1559523359") == .appleMusic(id: "1559523359", country: "it")
           && link("https://music.apple.com/us/song/x/1559523359") == .appleMusic(id: "1559523359", country: "us"), "Apple Music's two kinds of link")
    let video = SongLink.youTube("dQw4w9WgXcQ")
    expect(link("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMx") == video && link("https://youtu.be/dQw4w9WgXcQ?si=a") == video
           && link("https://www.youtube.com/shorts/dQw4w9WgXcQ") == video, "YouTube's links")
    expect(link("https://spotify.link/AbC") == .short(URL(string: "https://spotify.link/AbC")!), "Spotify's short link")
    let others = ["https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", "https://open.spotify.com/track/", "https://open.spotify.com/track/../x",
                  "https://music.apple.com/it/album/x/1559523357", "https://music.apple.com/it/album/x/1?i=1%26country=us",
                  "https://music.youtube.com/playlist?list=PLx", "https://youtu.be/short", "https://notspotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
                  "https://spotify.com.evil.com/track/4uLU6hMCjMI75M1A2tKUQC", "never gonna give you up", "", "https://", "spotify:track:"]
    expect(others.allSatisfy { link($0) == nil }, "a list's link, another site's and plain words aren't a song's link")

    let page: [String: Any] = ["props": ["pageProps": ["state": ["data": ["entity": [
        "type": "track", "title": "Never Gonna Give You Up", "artists": [["name": "Rick Astley"], ["name": " "]], "duration": 213_560]]]]]]
    let wanted = SongLink.spotifySong(page)
    expect(wanted?.title == "Never Gonna Give You Up" && wanted?.artist == "Rick Astley" && wanted?.duration == 213.56, "Spotify's page says the song")
    let apple = SongLink.appleSong(["resultCount": 1, "results": [["kind": "song", "trackName": "Never Gonna Give You Up", "artistName": "Rick Astley",
                                                                    "collectionName": "3 Originals", "trackTimeMillis": 213_573]]])
    expect(apple?.primaryArtist == "Rick Astley" && apple?.album == "3 Originals" && apple?.duration == 213.573, "Apple's answer says the song")
    expect(SongLink.spotifySong(["props": 3]) == nil && SongLink.spotifySong(nil) == nil && SongLink.appleSong(["results": []]) == nil
           && SongLink.appleSong(["results": [["kind": "song"]]]) == nil, "an answer that changed is no song, not a crash")

    guard let wanted else { return }
    let cover = song("Never Gonna Give You Up", "Somebody Else", video: "cover", duration: 213)
    let right = song("Never Gonna Give You Up", "Rick Astley", video: "right", duration: 214)
    expect(SongLink.words(for: wanted) == "Rick Astley Never Gonna Give You Up", "it is searched by artist and title")
    expect(SongLink.first(wanted, in: [cover, right]).map(\.videoId) == ["right", "cover"], "the song of the link comes first")
    expect(SongLink.first(wanted, in: [cover]).map(\.videoId) == ["cover"], "without it the results stay as they are")
    expect(SongLink.first(right, in: [cover, right]).map(\.videoId) == ["right", "cover"], "a YouTube link's song isn't there twice")
}
songLinkChecks()

// MARK: Playlists written to a file (PlaylistExport), and read back

func exportChecks() {
    let cover = URL(string: "https://lh3.googleusercontent.com/abc=w120-h120")!
    let first = Track(videoId: "dQw4w9WgXcQ", title: "One, \"Two\"", artists: ["Tyler, The Creator", "Kali Uchis"], album: "A\nB", duration: 213.5, artworkURL: cover)
    let second = song("Città 日本", "Björk", video: "abcdefghi_-")
    let own = song("Registrazione", "Io", video: "local-0123456789abcdef")
    let unresolved = song("Senza video", "Qualcuno")
    let tracks = [first, second, own, unresolved]

    let file = PlaylistExport.csv(tracks)
    let read = try? PlaylistImportFile.read(file, fileName: "Estate 2026.csv")
    let rows = read?.first?.rows.map(\.track) ?? []
    expect(read?.count == 1 && read?.first?.name == "Estate 2026" && rows.count == 4, "an exported playlist is read back, by its file's name")
    expect(rows.first == first, "a song comes back the same: recording, artists with a comma, album, length and picture")
    expect(rows.count == 4 && rows[1].videoId == second.videoId && rows[1].title == second.title && rows[1].duration == nil, "other alphabets and a missing length too")
    expect(rows.count == 4 && rows[2].videoId == nil && rows[2].title == own.title && rows[3].videoId == nil, "a song of the device is only its name")
    expect(!String(decoding: file, as: UTF8.self).contains("local-"), "whose ID stays on the device")

    let library = PlaylistExport.library(liked: [second], likedName: "Preferiti", playlists: [
        Playlist(id: UUID(), name: "Estate", tracks: tracks, createdAt: .now), Playlist(id: UUID(), name: "Vuota", tracks: [], createdAt: .now)])
    let lists = (try? PlaylistImportFile.read(library, fileName: "Seaglass.json")) ?? []
    expect(lists.map(\.name) == ["Preferiti", "Estate", "Vuota"] && lists.map(\.rows.count) == [1, 4, 0], "the whole library, the favourites first")
    expect(lists.count == 3 && lists[1].rows.first?.track == first && lists[0].rows.first?.track == second, "with the very same songs")

    let foreign = "Track Name,Artist Name(s),YouTube ID,Cover\r\nX,Y,../../../etc,http://evil.example/a.png\r\nZ,Y,dQw4w9WgXcQ,https://evil.example/ytimg.com\r\n"
    let odd = (try? PlaylistImportFile.read(Data(foreign.utf8), fileName: "x.csv"))?.first?.rows.map(\.track) ?? []
    expect(odd.count == 2 && odd[0].videoId == nil && odd[1].videoId == "dQw4w9WgXcQ" && odd.allSatisfy { $0.artworkURL == nil },
           "a file made by someone else can't bring another ID or another server's picture")
    expect(PlaylistExport.fileName("AC/DC: \"live\"?") == "AC-DC- -live--" && PlaylistExport.fileName(" .. ") == "Playlist"
           && PlaylistExport.fileName("Estate 2026") == "Estate 2026", "a playlist's name becomes a file's")
}
exportChecks()


print(failures == 0 ? "PlaylistImportCheck: all checks passed" : "PlaylistImportCheck: \(failures) failed")
if failures > 0 { exit(1) }
