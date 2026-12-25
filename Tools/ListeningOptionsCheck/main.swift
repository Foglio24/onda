// Checks the rules of Seaglass/Services/ListeningOptions.swift, as the Android and Windows apps' tests do:
// - the volume at zero pauses, raised again it resumes, but only what it paused and only for a while;
// - only a real listen is kept ("Salva i brani che ascolti"): half the song or four minutes;
// - new releases: the artists listened to most; the first look only remembers; then what wasn't there is
//   new, once; a page that couldn't be read changes nothing;
// - the sleep timer brings the music down with no step anyone could hear, pauses in silence, then gives the
//   volume back; turned off half way, at once and without a pause.
// Run from the repository root: bash Tools/ListeningOptionsCheck/run.sh
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

// MARK: Pausa quando il volume è a zero

var gate = VolumePause()
expect(gate.changed(to: 0.5, playing: true, now: 0) == .none, "a volume above zero changes nothing")
expect(gate.changed(to: 0, playing: true, now: 1) == .pause, "zero pauses")
expect(gate.changed(to: 0, playing: false, now: 2) == .none, "once")
expect(gate.changed(to: 0.1, playing: false, now: 60) == .resume, "raising it resumes")
expect(gate.changed(to: 0.2, playing: true, now: 61) == .none, "once")

gate = VolumePause()
expect(gate.changed(to: 0, playing: false, now: 0) == .none && gate.changed(to: 0.4, playing: false, now: 1) == .none, "music the user paused stays paused")
_ = gate.changed(to: 0, playing: true, now: 2)
gate.startedPlaying()
expect(gate.changed(to: 0.3, playing: false, now: 3) == .none, "music started again by hand at zero, then paused, is the user's")
_ = gate.changed(to: 0, playing: true, now: 100)
expect(gate.changed(to: 0.3, playing: false, now: 3_700) == .none, "the volume raised an hour later starts nothing")

// MARK: Salva i brani che ascolti

expect(!HeardSongs.heard(20, of: 200) && HeardSongs.heard(100, of: 200), "half the song is a listen, a tenth isn't")
expect(HeardSongs.heard(240, of: 3_000), "so are four minutes of a long one")
expect(!HeardSongs.heard(20, of: 20) && !HeardSongs.heard(100, of: nil), "a jingle, or a song of unknown length, isn't kept")

// MARK: Nuove uscite

func song(_ id: String, _ artist: String, _ artistID: String?) -> Track {
    Track(videoId: id, title: id, artists: [artist], artistID: artistID)
}
func release(_ id: String, _ artist: String = "a") -> ReleaseNews.Release {
    ReleaseNews.Release(id: id, title: "Titolo \(id)", artistID: artist, artist: "Artista \(artist)")
}
let artists = ReleaseNews.artists(history: [song("1", "Uno", "UC1"), song("2", "Due", "UC2"), song("3", "Due", "UC2"), song("4", "Senza", nil)],
                                  liked: [song("5", "Tre", "UC3"), song("6", "Tre", "UC3"), song("7", "Tre", "UC3")], limit: 2)
expect(artists.map(\.id) == ["UC3", "UC2"] && artists.map(\.name) == ["Tre", "Due"], "the artists listened to most are looked at")

let first = ReleaseNews.compare(known: [:], found: ["a": [release("1"), release("2")]])
expect(first.news.isEmpty && Set(first.known["a"] ?? []) == ["1", "2"], "the first look only remembers")
let before = ["a": ["1", "2"], "b": ["7"]]
let second = ReleaseNews.compare(known: before, found: ["a": [release("3"), release("1")]])
expect(second.news.map(\.id) == ["3"], "what wasn't there is new")
expect(Set(second.known["a"] ?? []) == ["1", "2", "3"], "what fell off the page isn't new when it's back")
expect(second.known["b"] == ["7"], "an artist whose page couldn't be read is kept")
let empty = ReleaseNews.compare(known: before, found: ["a": []])
expect(empty.news.isEmpty && empty.known == before, "an empty page changes nothing")
let shared = ReleaseNews.compare(known: before, found: ["a": [release("9", "a")], "b": [release("9", "b")]])
expect(shared.news.count == 1, "the same record on two artists' pages is one piece of news")

// MARK: Timer di spegnimento

/// The timer's end against a clock of our own: what happened, and when.
@MainActor
final class Night {
    var now = Date(timeIntervalSince1970: 0)
    var volumes: [Float] = []
    var paused: (at: TimeInterval, volume: Float?)?

    func run(until end: TimeInterval, stopAt: TimeInterval = .infinity) async {
        await SleepFade.run(until: Date(timeIntervalSince1970: end), now: { self.now }, wait: { seconds in
            self.now += seconds
            if self.now.timeIntervalSince1970 >= stopAt { throw CancellationError() }
        }, quiet: { self.volumes.append($0) }, pause: { self.paused = (self.now.timeIntervalSince1970, self.volumes.last) })
    }
}

expect(SleepFade.gain(left: SleepFade.length) == 1 && SleepFade.gain(left: 60) == 1 && SleepFade.gain(left: 0) == 0 && SleepFade.gain(left: -1) == 0,
       "the fade starts at the music's own volume and ends in silence")
let night = Night()
await night.run(until: 180)
expect(night.paused.map { abs($0.at - 180) < 0.001 && $0.volume == 0 } == true, "it pauses on time, in silence")
expect(night.volumes.last == 1 && night.now.timeIntervalSince1970 > 180, "the volume comes back once the music has stopped")
let down = Array(night.volumes.dropLast())
expect((198...203).contains(down.count) && zip(down, down.dropFirst()).allSatisfy { $1 <= $0 && $0 - $1 < 0.012 },
       "it goes down over the last twenty seconds only, with no step anyone could hear")
let changed = Night()
await changed.run(until: 60, stopAt: 50)
expect(changed.paused == nil && changed.volumes.contains { $0 < 0.5 } && changed.volumes.last == 1, "turned off half way, the music comes back and goes on")
let late = Night()
late.now = Date(timeIntervalSince1970: 500)
await late.run(until: 60)
expect(late.paused != nil && late.volumes.last == 1, "found over when the app wakes up, it only pauses")

if failures > 0 {
    print("\(failures) checks failed")
    exit(1)
}
print("All the listening options checks passed")
