// Checks how Spotify's listening history is read from its data download and kept.
// Run from the repository root: bash Tools/SpotifyHistoryCheck/run.sh
import Foundation

// SpotifyHistory keeps its file in the app's folder; the checks use only its pure functions.
enum Storage { static let support = URL(fileURLWithPath: NSTemporaryDirectory()) }

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

// "Account data": StreamingHistory_music_0.json, to the minute, in UTC.
let account = Data("""
[
  {"endTime": "2024-03-01 21:15", "artistName": "Måneskin", "trackName": "Zitti e buoni", "msPlayed": 194000},
  {"endTime": "2024-03-01 21:18", "artistName": "Måneskin", "trackName": "Zitti e buoni", "msPlayed": 12000},
  {"endTime": "2024-03-02 08:00", "podcastName": "Un podcast", "episodeName": "Puntata 1", "msPlayed": 600000},
  {"endTime": "not a date", "artistName": "X", "trackName": "Y", "msPlayed": 1000},
  {"endTime": "2024-03-03 10:00", "artistName": "X", "trackName": "Y", "msPlayed": 0},
  "not a row"
]
""".utf8)
let accountPlays = SpotifyHistory.plays(in: account)
expect(accountPlays.count == 2, "songs are read; a podcast, a bad date, an empty play and a stray value are not (\(accountPlays.count))")
let utc = ISO8601DateFormatter()
expect(accountPlays.first?.end == utc.date(from: "2024-03-01T21:15:00Z") && accountPlays.first?.milliseconds == 194000
       && accountPlays.first?.title == "Zitti e buoni" && accountPlays.first?.artist == "Måneskin",
       "a play has its song, artist, length and end (in UTC)")

// The extended history: Streaming_History_Audio_2024.json, to the second; episodes have no song.
let extended = Data("""
[
  {"ts": "2024-03-01T21:15:40Z", "ms_played": 194000, "master_metadata_track_name": "Zitti e buoni",
   "master_metadata_album_artist_name": "Måneskin", "skipped": null},
  {"ts": "2024-03-04T09:00:00Z", "ms_played": 9000, "master_metadata_track_name": "Beggin'",
   "master_metadata_album_artist_name": "Måneskin", "skipped": true},
  {"ts": "2024-03-05T09:00:00Z", "ms_played": 1800000, "master_metadata_track_name": null,
   "episode_name": "Puntata 2", "episode_show_name": "Un podcast"}
]
""".utf8)
let extendedPlays = SpotifyHistory.plays(in: extended)
expect(extendedPlays.count == 2 && extendedPlays.last?.skipped == true, "the extended history is read, its episodes left out")
expect(SpotifyHistory.plays(in: Data(#"{"not":"a list"}"#.utf8)).isEmpty && SpotifyHistory.plays(in: Data("junk".utf8)).isEmpty,
       "a file that isn't a history gives no plays")

// Kept once: the same play in both kinds of file (to the minute and to the second) counts once.
let (first, addedFirst) = SpotifyHistory.merge(accountPlays, into: SpotifyHistory.Store(), limit: 100)
expect(addedFirst == 2 && first.songs.count == 1 && first.plays.count == 2, "two plays of one song: the song is stored once")
let (both, addedBoth) = SpotifyHistory.merge(extendedPlays, into: first, limit: 100)
expect(addedBoth == 1 && both.plays.count == 3 && both.songs.count == 2, "a play already imported from the other file isn't added again")
let (again, addedAgain) = SpotifyHistory.merge(accountPlays + extendedPlays, into: both, limit: 100)
expect(addedAgain == 0 && again == both, "importing the same files again changes nothing")
expect(both.plays.map { $0[0] } == both.plays.map { $0[0] }.sorted(), "plays are kept in time order")

// The limit: the oldest plays go.
let many = (0..<10).map { SpotifyPlay(title: "Song \($0)", artist: "A", end: Date(timeIntervalSince1970: TimeInterval(1_700_000_000 + $0 * 600)),
                                       milliseconds: 60000) }
let (limited, _) = SpotifyHistory.merge(many, into: SpotifyHistory.Store(), limit: 4)
expect(limited.plays.count == 4 && limited.plays.first?[0] == 1_700_000_000 + 6 * 600, "beyond the limit the oldest plays go")

// As events: started when they ended less what was played, a song ID of their own, skips under 30 s.
let events = SpotifyHistory.events(of: both)
expect(events.count == 3 && events.allSatisfy { $0.videoId.hasPrefix("spotify-history:") && $0.title != nil },
       "every play becomes an event with its title and an ID no YouTube song has")
let firstEvent = events.first { $0.title == "Zitti e buoni" && $0.listened == 194 }
expect(firstEvent?.date == utc.date(from: "2024-03-01T21:15:00Z")?.addingTimeInterval(-194), "a play starts when it ended less its length")
expect(events.first { $0.title == "Beggin'" }?.skipped == true, "a play Spotify skipped within 30 seconds counts as skipped")
expect(SpotifyHistory.events(of: SpotifyHistory.Store(songs: [["Only one"]], plays: [[1, 0, 1000], [2, 5, 1000]])).isEmpty,
       "broken stored rows are left out")

// The recap counts them like Seaglass's own plays.
var march = DateComponents()
march.year = 2024; march.month = 3; march.day = 15
var calendar = Calendar(identifier: .gregorian)
calendar.timeZone = TimeZone(identifier: "UTC")!
let recap = MonthlyRecap.make(events: events, month: calendar.date(from: march)!, calendar: calendar) { _ in nil }
expect(recap.listens == 1 && recap.topArtists.first?.name == "Måneskin", "the recap counts the listens of 30 seconds or more (\(recap.listens))")

print(failures == 0 ? "SpotifyHistoryCheck: all checks passed" : "SpotifyHistoryCheck: \(failures) failed")
exit(failures == 0 ? 0 : 1)
