import Foundation

var failures = 0
@MainActor func fail(_ message: String) {
    print("FAIL \(message)")
    failures += 1
}
@MainActor func check(_ condition: Bool, _ message: @autoclosure @MainActor () -> String) { if !condition { fail(message()) } }
@MainActor func section(_ name: String, _ run: @MainActor () -> Void) {
    let before = failures
    run()
    if failures == before { print("ok   \(name)") }
}

@MainActor func section(_ name: String, _ run: @MainActor () async -> Void) async {
    let before = failures
    await run()
    if failures == before { print("ok   \(name)") }
}

/// Together: what a player is left at, and a little for the clocks.
let together = RoomSync.near + 0.02

/// Runs a `RoomSync` against a player `behind` seconds behind, whose jumps take `jumpTakes`; keeps how it went.
struct Drift {
    var sync: RoomSync
    var time = 0.0
    var expected = 100.0
    var actual: Double
    var silent = 0.0
    let jumpTakes: Double
    var jumps: [Double] = []
    var drift: Double { actual - expected }

    init(_ sync: RoomSync, behind: Double, jumpTakes: Double = 0) {
        self.sync = sync
        actual = 100 - behind
        self.jumpTakes = jumpTakes
    }

    mutating func run(_ seconds: Double, noise: (Int) -> Double = { _ in 0 }) {
        for step in 0..<Int(seconds / 0.25) {
            time += 0.25
            expected += 0.25
            if silent > 0 { silent = max(0, silent - 0.25) } else { actual += 0.25 }
            if let jump = sync.step(here: time, expected: expected, actual: silent > 0 ? nil : actual + noise(step)) {
                jumps.append(time)
                // The place asked for is where it is once the jump is done.
                actual = jump
                silent = jumpTakes
            }
        }
    }
}

@MainActor func readBack(_ sent: String?, by: Int) -> RoomMessage? {
    guard let sent, case .object(var fields)? = try? JSONDecoder().decode(RoomJSON.self, from: Data(sent.utf8)) else { return nil }
    fields["by"] = .number(Double(by))
    return RoomMessages.read(String(decoding: try! JSONEncoder().encode(RoomJSON.object(fields)), as: UTF8.self))
}

@MainActor
func roomCases() {
    // MARK: The clock

    section("the quickest answer sets the clock") {
        var clock = RoomClock()
        check(clock.now(here: 0) == nil, "no time before an answer")
        // The service is 1000 s ahead. A slow answer that came back late is off by half a second.
        clock.sent(1, here: 10)
        clock.received(1, serviceTime: 1_010_000, here: 11)
        check(abs(clock.now(here: 11)! - 1_010_500) < 0.001, "half a second off")
        // A quick one is right to a few milliseconds, and wins.
        clock.sent(2, here: 12)
        clock.received(2, serviceTime: 1_012_010, here: 12.02)
        check(abs(clock.now(here: 12.02)! - 1_012_020) < 0.001, "right")
        // Another slow one doesn't move it, nor an answer to nothing asked.
        clock.sent(3, here: 13)
        clock.received(3, serviceTime: 1_013_000, here: 14)
        check(abs(clock.now(here: 14)! - 1_014_000) < 0.001, "a slow one")
        clock.received(99, serviceTime: 5, here: 14)
        check(abs(clock.now(here: 14)! - 1_014_000) < 0.001, "nothing asked")
    }

    section("an old answer makes way for a newer one") {
        var clock = RoomClock()
        clock.sent(1, here: 0)
        clock.received(1, serviceTime: 0, here: 0.02)
        // An hour later this device's clock has run 100 ms fast: an answer a little slower is worth more now.
        clock.sent(2, here: 3600)
        clock.received(2, serviceTime: 3_599_930, here: 3600.06)
        check(abs(clock.now(here: 3600.06)! - 3_599_960) < 0.001, "the newer one")
    }

    // MARK: Putting a player in its place

    section("a small drift is left alone") {
        for behind in [0.05, -0.05] {
            var sync = RoomSync()
            sync.loaded()
            var drift = Drift(sync, behind: behind)
            drift.run(60)
            check(drift.jumps.isEmpty, "jumps for \(behind): \(drift.jumps)")
        }
        // Nor does a reading that wavers around the right place move anything.
        var wavering = Drift(RoomSync(), behind: 0)
        wavering.run(60) { $0 % 3 == 0 ? 0.09 : -0.02 }
        check(wavering.jumps.isEmpty, "jumps for readings that waver: \(wavering.jumps)")
    }

    section("a song just loaded jumps to its place") {
        for behind in [0.6, 0.1, -0.2] {
            var sync = RoomSync()
            sync.loaded()
            var drift = Drift(sync, behind: behind)
            drift.run(30)
            check(drift.jumps.count == 1 && drift.jumps[0] < 1.1, "jumps from \(behind): \(drift.jumps)")
            check(abs(drift.drift) <= 0.001, "in its place, from \(behind): \(drift.drift)")
        }
    }

    section("a place that only looks right at first is put right soon") {
        // Seaglass's engine after a pause: it knows its output's delay a moment late, so its first readings are ahead.
        for late in [0.09, 0.3] {
            var sync = RoomSync()
            sync.loaded()
            var joined = Drift(sync, behind: 5)
            joined.run(5)
            sync = joined.sync
            sync.loaded()
            var again = Drift(sync, behind: late)
            again.time = joined.time
            again.run(6) { $0 < 4 ? late : 0 }
            check(again.jumps.count == 1 && again.jumps[0] - joined.time < 2.6, "jumps for \(late): \(again.jumps)")
            check(abs(again.drift) <= RoomSync.near, "in its place, for \(late): \(again.drift)")
        }
    }

    section("a jump learns how long it takes") {
        var sync = RoomSync()
        sync.loaded()
        // Each jump takes three quarters of a second to be heard: the first lands late, the next doesn't.
        var first = Drift(sync, behind: 5, jumpTakes: 0.75)
        first.run(30)
        check(first.jumps.count == 2, "jumps: \(first.jumps)")
        check(abs(first.drift) <= RoomSync.near, "in its place: \(first.drift)")
        sync = first.sync
        sync.loaded()
        var second = Drift(sync, behind: 5, jumpTakes: 0.75)
        second.time = first.time
        second.run(30)
        check(second.jumps.count == 1, "the second song's jumps: \(second.jumps)")
        check(abs(second.drift) <= RoomSync.near, "on the spot the second time: \(second.drift)")
    }

    section("jumps that never land right are given up") {
        var sync = RoomSync()
        sync.loaded()
        var drift = Drift(sync, behind: 1)
        for step in 0..<400 {
            // Each lands anywhere within half a second.
            if drift.jumps.count > 0, drift.jumps.last == drift.time { drift.actual += step % 2 == 0 ? 0.3 : -0.3 }
            drift.run(0.25)
        }
        check(drift.jumps.count <= 9, "jumps in 100 s: \(drift.jumps)")
    }

    section("a drift nothing explains is put right, in time") {
        var drift = Drift(RoomSync(), behind: 0)
        drift.run(30)
        drift.actual -= 0.2
        drift.run(30)
        check(drift.jumps.count == 1 && abs(drift.drift) < 0.001, "jumps: \(drift.jumps), \(drift.drift)")
        drift.actual -= 0.8
        let from = drift.time
        drift.run(10)
        check(drift.jumps.count == 2 && drift.jumps[1] - from < 7, "a large one, at once: \(drift.jumps)")
    }

    section("a connection that keeps stopping doesn't jump over and over") {
        var drift = Drift(RoomSync(), behind: 0)
        // Every three seconds the sound stops for one.
        for _ in 0..<40 {
            drift.silent = 1
            drift.run(3)
        }
        check((2...8).contains(drift.jumps.count), "jumps: \(drift.jumps)")
        let gaps = zip(drift.jumps.dropFirst(), drift.jumps).map { $0 - $1 }
        check(gaps.allSatisfy { $0 >= 3 }, "never two within three seconds: \(gaps)")
    }

    // MARK: Messages

    section("what a room says is read with care") {
        let message = RoomMessages.read("""
            {"type":"now","rev":3,"index":0,"videoId":"song0000001","position":12.5,"playing":true,"at":1000,"queue":[
              {"videoId":"song0000001","title":"  One\\nline \(String(repeating: "x", count: 400))","artists":["A\\u202eB",7,null],"duration":1e12,"artwork":"http://evil.example/a.jpg","artistId":"../../x","albumId":"MPREabc"},
              {"videoId":"song0000002","title":"Two","artists":[],"artwork":"https://googleusercontent.com.evil.example/a"},
              {"videoId":"song0000003","title":"Three","artists":["C"],"artwork":"https://i.ytimg.com/vi/x.jpg","duration":61}]}
            """)
        guard case .now(let now, let queue?, _)? = message, queue.count == 3 else { return fail("not read: \(String(describing: message))") }
        check(now == RoomNow(index: 0, position: 12.5, playing: true, at: 1000), "\(now)")
        check(queue[0].videoId == "song0000001" && queue[0].title.hasPrefix("One line x") && queue[0].title.count == 200, "a title: \(queue[0].title)")
        check(queue[0].artist == "A B" && queue[0].primaryArtist == "A B", "an artist: \(queue[0].artist)")
        check(queue[0].duration == nil && queue[0].artworkURL == nil && queue[0].artistID == nil && queue[0].albumID == "MPREabc", "\(queue[0])")
        check(queue[1].artworkURL == nil, "a host that only looks like YouTube's")
        check(queue[2].artworkURL?.absoluteString == "https://i.ytimg.com/vi/x.jpg" && queue[2].duration == 61, "\(queue[2])")
    }

    section("a broken message is no message") {
        let song = #"{"videoId":"song0000001","title":"One","artists":[]}"#
        for text in [
            "", "pong", "[]", "{}", #"{"type":"other"}"#, #"{"type":"now"}"#,
            #"{"type":"now","index":0,"position":-1,"playing":true,"at":0}"#,
            // What JSONSerialization would take: 1 for true, true for 1.
            #"{"type":"now","index":0,"position":1,"playing":1,"at":0}"#, #"{"type":"now","index":0,"position":true,"playing":true,"at":0}"#,
            #"{"type":"now","index":1.5,"position":1,"playing":true,"at":0}"#, #"{"type":"now","index":0,"position":1,"playing":true,"at":1e999}"#,
            #"{"type":"now","index":5,"position":1,"playing":true,"at":0,"queue":[\#(song)]}"#,
            #"{"type":"now","index":0,"position":1,"playing":true,"at":0,"queue":[{"videoId":"local-0123456789abcdef"}]}"#,
            #"{"type":"now","index":0,"position":1,"playing":true,"at":0,"queue":[\#(Array(repeating: song, count: 101).joined(separator: ","))]}"#,
            #"{"type":"ask","by":2,"do":"delete"}"#, #"{"type":"ask","by":2,"do":"seek","position":"x"}"#,
            #"{"type":"ask","by":2,"do":"add","tracks":[]}"#, #"{"type":"ask","by":1e40,"do":"play"}"#, #"{"type":"welcome","you":1}"#,
        ] { check(RoomMessages.read(text) == nil, "read: \(text.prefix(120))") }
    }

    section("what is asked comes back the same") {
        for ask: RoomAsk in [
            .play, .pause, .next, .previous, .seek(12.25), .jump(index: 3, videoID: "song0000003"), .remove(index: 2, videoID: "song0000002"),
            .move(from: 1, to: 4, videoID: "song0000001"), .add([song(1)]), .playNext([song(1), song(2)]), .start([song(1), song(2)], index: 1),
        ] { check(readBack(RoomMessages.ask(ask), by: 7) == .ask(by: 7, ask), "\(ask)") }
        // Whole numbers go without a decimal point, as the service wants them.
        check(RoomMessages.time(id: 3).contains(#""id":3"#) && !RoomMessages.time(id: 3).contains("3.0"), RoomMessages.time(id: 3))
        // The device's own files stay on it.
        let mixed = readBack(RoomMessages.ask(.start([ownSong(1), song(2), song(3)], index: 2)), by: 1)
        check(mixed == .ask(by: 1, .start([song(2), song(3)], index: 1)), "\(String(describing: mixed))")
        check(RoomMessages.ask(.add([ownSong(1)])) == nil, "only the device's own files")
        // More than a room takes: those around the one to start from.
        guard case .ask(_, .start(let tracks, let index))? = readBack(RoomMessages.ask(.start(songs(300), index: 250)), by: 1) else { return fail("300 songs") }
        check(tracks[index] == song(250) && tracks.count <= 100, "the 250th of 300: \(tracks.count) songs, \(index)")
    }

    section("the page's songs to come are the room's, each with a name of its own") {
        var info = RoomInfo(code: "ABC234", me: 2, host: 1, open: true, people: [], connected: true, pausedForMe: false, onlyHere: false)
        info.queue = [song(1), song(2), song(1), song(3), song(1)]
        info.by = [nil, 2, 1]
        info.index = 1
        let coming = ComingSong.coming(in: info)
        check(coming.map(\.track.videoId) == [song(1), song(3), song(1)].map(\.videoId) && coming.map(\.place) == [2, 3, 4], "the songs after the one playing, with their places")
        check(coming.map(\.by) == [1, nil, nil], "who added them, where it's known")
        check(Set(coming.map(\.id)).count == 3 && coming[0].id != coming[2].id, "the same song twice is two rows")
        // The first of them went, and the other keeps its name: only one row moves.
        info.index = 2
        check(ComingSong.coming(in: info).map(\.id) == coming.dropFirst().map(\.id), "the names stay when the song changes")
        // From the first to the last place, as SwiftUI says it (the place is counted before the song is taken away), and back.
        check(ComingSong.move(coming, from: 0, to: 3)?.0.map(\.place) == [3, 4, 2] && ComingSong.move(coming, from: 0, to: 3)?.1 == .move(from: 2, to: 4, videoID: song(1).videoId ?? ""), "down to the end")
        check(ComingSong.move(coming, from: 2, to: 0)?.0.map(\.place) == [4, 2, 3] && ComingSong.move(coming, from: 2, to: 0)?.1 == .move(from: 4, to: 2, videoID: song(1).videoId ?? ""), "up to the start")
        check(ComingSong.move(coming, from: 1, to: 1) == nil && ComingSong.move(coming, from: 1, to: 2) == nil && ComingSong.move(coming, from: 7, to: 0) == nil, "left where it was, nothing is asked")
    }

    section("a song's artists are told one by one") {
        let track = Track(videoId: "song0000001", title: "T", artists: ["Tyler, The Creator", "Kali", "Uchis"])
        check(RoomMessages.written(track)["artists"] == .array([.string("Tyler, The Creator"), .string("Kali"), .string("Uchis")]),
              "\(RoomMessages.written(track))")
        let nobody = Track(videoId: "song0000001", title: "T", artists: [])
        check(RoomMessages.written(nobody)["artists"] == .array([]), "an unknown artist isn't told")
    }

    section("a queue of long titles fits in a message") {
        let long = (0..<400).map { index -> Track in
            Track(videoId: song(index).videoId, title: String(repeating: "漢", count: 300), artists: (0..<20).map { _ in String(repeating: "字", count: 100) },
                  album: String(repeating: "本", count: 300), duration: 60)
        }
        let window = RoomQueue.around(long, index: 200)
        let text = RoomMessages.now(RoomNow(index: 200 - window.lowerBound, position: 1, playing: true, at: 5), queue: Array(long[window]), by: window.map { _ in 1_000 })
        check(text.utf8.count < 65_000, "bytes: \(text.utf8.count)")
        check(window.contains(200) && window.upperBound > 206, "some songs after the one playing: \(window)")
    }

    section("a link gives its code") {
        for text in ["ABC234", " abc234 ", "https://account.mystudioappweb.com/r/ABC234", "account.mystudioappweb.com/r/abc234?x=1",
                     "seaglass://r/ABC234", "Vieni! https://account.mystudioappweb.com/r/ABC234 ciao"] {
            check(RoomMessages.code(in: text) == "ABC234", text)
        }
        for text in ["", "ABC23", "ABC2345", "ABC10O", "https://example.com/r/ABC234", "https://account.mystudioappweb.com/r/ABC2345",
                     "seaglass://x/ABC234", "hello!"] {
            check(RoomMessages.code(in: text) == nil, "a code in \(text)")
        }
    }

    // MARK: Whole rooms

    section("who joins hears the same moment") {
        let (world, anna, bruno) = aRoom()
        check(anna.player.jumps == 0, "the holder's music went on untouched")
        check(anna.player.tracks == bruno.player.tracks && bruno.player.index == 2 && bruno.player.playing, "the same song")
        check(drift(anna, bruno) <= together, "together: \(drift(anna, bruno))")
        check(anna.brain.info?.holds == true && bruno.brain.info?.holds == false, "who holds it")
        check(bruno.brain.info?.people.map(\.name) == ["Anna", "Bruno"], "who is there")
        // Nothing moves any more, and the holder has nothing to say.
        let jumps = bruno.player.jumps, said = world.announced
        world.run(15) { check(drift(anna, bruno) <= together, "\(drift(anna, bruno)) at \(world.time)") }
        check(bruno.player.jumps == jumps && world.announced == said, "still: \(bruno.player.jumps - jumps) jumps, \(world.announced - said) said")
    }

    section("only the holder chooses transitions while driving the room") {
        let (world, anna, bruno) = aRoom()
        check(anna.player.hostPlaybackChanges == [true] && !bruno.player.hostsPlayback,
              "only the connected holder can mix, even with a guest listening here")
        anna.player.go(3)
        anna.player.position = 4
        world.run(3)
        check(bruno.player.index == 3 && drift(anna, bruno) <= together && bruno.player.hostPlaybackChanges.isEmpty,
              "the guest follows the early entry and starts no mix of their own")
        anna.pauseForMe(true)
        check(!anna.player.hostsPlayback, "a host paused locally stops choosing transitions")
        anna.pauseForMe(false)
        world.run(9)
        check(anna.player.hostsPlayback && drift(anna, bruno) <= together, "the host drives again on catching up")
        anna.lose()
        check(!anna.player.hostsPlayback, "the disconnected host loses this permission")
    }

    section("songs follow one another for everyone") {
        let (world, anna, bruno) = aRoom()
        let jumps = bruno.player.jumps
        world.run(60) { check(drift(anna, bruno) <= together + 0.02, "\(drift(anna, bruno)) at \(world.time)") }
        check(anna.player.index == 3 && bruno.player.index == 3, "the next song")
        check(bruno.player.jumps == jumps, "no jump at the song's end")
        // Players that take a while to begin the next song, not the same: put together again once it plays.
        let (late, holder, guest) = aRoom()
        holder.player.startsLate = 0.2
        guest.player.startsLate = 0.7
        late.run(60)
        check(guest.player.index == 3 && drift(holder, guest) <= together, "after a late start: \(drift(holder, guest))")
    }

    section("a guest's buttons move everyone") {
        let (world, anna, bruno) = aRoom()
        check(bruno.brain.ask(.pause), "a pause can be asked")
        world.run(1)
        check(!anna.player.playing && !bruno.player.playing, "everyone paused")
        check(drift(anna, bruno) <= together, "at the same place: \(drift(anna, bruno))")
        bruno.ask(.play)
        world.run(5)
        check(anna.player.playing && bruno.player.playing && drift(anna, bruno) <= together, "together again: \(drift(anna, bruno))")
        bruno.ask(.seek(5))
        world.run(8)
        check((12...14).contains(anna.player.position) && drift(anna, bruno) <= together, "after a jump: \(anna.player.position), \(drift(anna, bruno))")
        bruno.ask(.start([song(40), song(41)], index: 1))
        world.run(8)
        check(anna.player.current == song(41) && bruno.player.current == song(41) && drift(anna, bruno) <= together, "other songs")
        // A song added doesn't touch what plays.
        let before = (anna.player.jumps, bruno.player.jumps)
        bruno.ask(.add([song(50)]))
        world.run(3)
        check(bruno.player.tracks.count == 3 && (anna.player.jumps, bruno.player.jumps) == before, "a song added")
    }

    section("jump after jump is followed at once") {
        let (world, anna, bruno) = aRoom()
        // (A holder whose player jumps without a moment of silence, so that no pause announces it.)
        anna.player.loadTakes = 0
        for place in [5.0, 30, 12, 40, 8] {
            anna.player.roomPerform(.seek(place))
            world.run(3)
            check(drift(anna, bruno) <= 0.3, "after going to \(place): \(drift(anna, bruno))")
        }
        world.run(4)
        check(drift(anna, bruno) <= together, "\(drift(anna, bruno))")
    }

    section("the holder's slow load is a pause for all") {
        let (world, anna, bruno) = aRoom()
        anna.player.loadTakes = 3
        anna.player.roomPerform(.next)
        world.run(1)
        check(bruno.player.index == 3 && !bruno.player.playing, "the guest gets the song ready meanwhile")
        world.run(8)
        check(bruno.player.playing && drift(anna, bruno) <= together, "\(drift(anna, bruno))")
    }

    section("a phone call stops only who got it") {
        let (world, anna, bruno) = aRoom()
        bruno.pauseForMe(true)
        world.run(10)
        check(anna.player.playing && !bruno.player.playing, "only the guest")
        bruno.pauseForMe(false)
        world.run(8)
        check(bruno.player.playing && drift(anna, bruno) <= together, "back: \(drift(anna, bruno))")
        // The holder's too: the others go on, into the next song, and the holder finds them there.
        anna.pauseForMe(true)
        world.run(30)
        check(bruno.player.playing && bruno.player.index == 3, "the others go on")
        let before = bruno.player.position
        anna.pauseForMe(false)
        world.run(8)
        check(anna.player.playing && anna.player.index == 3, "the holder is back")
        check(bruno.player.position > before + 6, "the others didn't go back: \(before) → \(bruno.player.position)")
        check(drift(anna, bruno) <= together, "\(drift(anna, bruno))")
    }

    section("a phone call alone in the room loses nothing") {
        let world = World()
        let anna = world.device("Anna", delay: 0.03, offset: 100)
        anna.player.tracks = songs(5)
        anna.player.index = 2
        anna.player.position = 20
        anna.player.playing = true
        anna.enter(key: "key0")
        world.run(3)
        let left = anna.player.position
        anna.pauseForMe(true)
        world.run(300)
        anna.pauseForMe(false)
        world.run(2)
        check(anna.player.playing && anna.player.index == 2 && (left...left + 3).contains(anna.player.position), "from \(left) to \(anna.player.position)")
        // Who comes in then hears what plays.
        let bruno = world.device("Bruno", delay: 0.08, offset: 9000)
        bruno.enter()
        world.run(12)
        check(bruno.player.playing && drift(anna, bruno) <= together, "\(drift(anna, bruno))")
    }

    section("a room paused meanwhile stays paused for who comes back") {
        let (world, anna, bruno) = aRoom()
        anna.pauseForMe(true)
        world.run(2)
        bruno.ask(.pause)
        world.run(2)
        check(!bruno.player.playing, "paused")
        // The call ends, and the phone's player had started again by itself.
        anna.player.playing = true
        anna.pauseForMe(false)
        world.run(3)
        check(!anna.player.playing && !bruno.player.playing, "still paused")
        anna.ask(.play)
        world.run(8)
        check(anna.player.playing && bruno.player.playing && drift(anna, bruno) <= together, "\(drift(anna, bruno))")
        // Coming back with the play button instead is for everyone.
        anna.pauseForMe(true)
        bruno.ask(.pause)
        world.run(2)
        anna.ask(.play)
        world.run(8)
        check(anna.player.playing && bruno.player.playing, "the play button")
    }

    section("the room goes on while its holder is on the phone") {
        let (world, anna, bruno) = aRoom()
        anna.pauseForMe(true)
        world.run(2)
        bruno.ask(.next)
        world.run(3)
        check(bruno.player.index == 3 && bruno.player.playing, "the next song")
        bruno.ask(.playNext([song(70)]))
        world.run(3)
        check(bruno.player.tracks[4] == song(70) && !anna.player.playing, "a song added, the holder silent all along")
        let before = bruno.player.position
        anna.ask(.play)
        world.run(8)
        check(anna.player.playing && anna.player.current == song(3), "the holder is back")
        check(bruno.player.position > before + 6 && drift(anna, bruno) <= together, "\(before) → \(bruno.player.position), \(drift(anna, bruno))")
        check(anna.player.tracks == bruno.player.tracks, "the same queue")
    }

    section("a holder on the phone still has their buttons") {
        let world = World()
        let anna = world.device("Anna", delay: 0.03, offset: 0), bruno = world.device("Bruno", delay: 0.05, offset: 0)
        // A queue longer than the room's part of it, so that places differ.
        anna.player.tracks = songs(300)
        anna.player.index = 200
        anna.player.playing = true
        anna.enter()
        world.run(1)
        bruno.enter()
        world.run(6)
        anna.pauseForMe(true)
        anna.ask(.jump(index: 203, videoID: song(203).videoId!))
        world.run(4)
        check(bruno.player.current == song(203) && !anna.player.playing, "the room moves, the holder is silent")
        // Other music started here is heard here, and by everyone.
        anna.brain.takeOver()
        anna.player.roomPerform(.start([song(7), song(8)], index: 0))
        world.run(12)
        check(anna.player.playing && bruno.player.playing && bruno.player.current == song(7) && drift(anna, bruno) <= together, "\(drift(anna, bruno))")
    }

    section("a lost connection comes back without stopping the music") {
        let (world, anna, bruno) = aRoom()
        let jumps = bruno.player.jumps
        bruno.lose()
        world.run(20)
        check(bruno.brain.info?.connected == false && bruno.player.playing, "it plays on by itself")
        bruno.online = true
        world.run(40)
        check(bruno.brain.info?.connected == true && bruno.id == 2 && world.people.count == 2, "the same person")
        check(drift(anna, bruno) <= together && bruno.player.jumps == jumps, "without a jump: \(bruno.player.jumps - jumps), \(drift(anna, bruno))")
        // Ten minutes without: the room is lost, and the music is one's own again.
        bruno.lose()
        world.run(620)
        check(bruno.brain.end == .lost && bruno.brain.info == nil && !bruno.player.inRoom, "lost")
    }

    section("the holder leaves and the next one takes over") {
        let (world, anna, bruno) = aRoom()
        let carla = world.device("Carla", delay: 0.05, offset: 50)
        carla.enter()
        world.run(8)
        let jumps = bruno.player.jumps
        anna.brain.leave(here: anna.mono)
        check(anna.brain.end == .left && !anna.player.inRoom, "left")
        world.run(3)
        check(bruno.brain.info?.holds == true && bruno.player.playing && carla.player.playing && bruno.player.jumps == jumps, "the music went on")
        check(!anna.player.hostsPlayback && bruno.player.hostsPlayback && !carla.player.hostsPlayback,
              "the host's transition permission moved too")
        // Now Bruno's player is the one the others follow.
        bruno.player.roomPerform(.next)
        world.run(8)
        check(carla.player.index == 3 && drift(bruno, carla) <= together, "\(drift(bruno, carla))")
    }

    section("a room where only the holder chooses") {
        let (world, anna, bruno) = aRoom()
        anna.brain.setOpen(false)
        world.run(1)
        check(bruno.brain.info?.open == false && bruno.brain.info?.mayChoose == false, "closed to the guests")
        check(!bruno.brain.ask(.next), "not even sent")
        world.run(2)
        check(anna.player.index == 2, "nothing moved")
    }

    section("a song is missed by who can't play it") {
        let (world, anna, bruno) = aRoom()
        bruno.player.broken = [song(3).videoId!]
        anna.player.roomPerform(.next)
        world.run(10)
        check(anna.player.playing && bruno.player.index == 3, "it doesn't go to the next by itself")
        check(bruno.player.loads.filter { $0 == 3 }.count == 1, "asked once, not over and over: \(bruno.player.loads)")
        anna.player.roomPerform(.next)
        world.run(8)
        check(bruno.player.index == 4 && drift(anna, bruno) <= together, "\(drift(anna, bruno))")
    }

    section("whatever happens they end up together") {
        struct Chance: RandomNumberGenerator {
            var state: UInt64
            mutating func next() -> UInt64 {
                state &+= 0x9E37_79B9_7F4A_7C15
                var z = state
                z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
                z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
                return z ^ (z >> 31)
            }
        }
        for seed in 1...12 as ClosedRange<UInt64> {
            var chance = Chance(state: seed)
            let world = World()
            let all = (0..<5).map { world.device("P\($0)", delay: 0.02 + 0.05 * Double($0), offset: 100 * Double($0), loadTakes: 0.2 + 0.2 * Double($0)) }
            all[0].player.tracks = songs(12)
            all[0].player.playing = true
            for device in all { device.enter(); world.run(1) }
            world.run(5)
            for _ in 0..<60 {
                let who = all.randomElement(using: &chance)!, tracks = who.player.tracks, at = Int.random(in: tracks.indices, using: &chance)
                switch Int.random(in: 0..<12, using: &chance) {
                case 0: who.ask(.pause)
                case 1, 2: who.ask(.play)
                case 3: who.ask(.next)
                case 4: who.ask(.previous)
                case 5: who.ask(.seek(Double.random(in: 0..<55, using: &chance)))
                case 6: who.ask(.jump(index: at, videoID: tracks[at].videoId!))
                case 7: who.ask(.playNext([song(100 + Int.random(in: 0..<100, using: &chance))]))
                case 8: if at != who.player.index { who.ask(.remove(index: at, videoID: tracks[at].videoId!)) }
                case 9:
                    let started = (0..<8).map { _ in song(Int.random(in: 0..<90, using: &chance)) }
                    who.ask(.start(started, index: Int.random(in: 0..<8, using: &chance)))
                case 10:
                    who.pauseForMe(true)
                    who.player.playing = false
                    world.run(3)
                    who.pauseForMe(false)
                default:
                    who.lose()
                    world.run(6)
                    who.online = true
                }
                world.run(Double.random(in: 0.1..<5, using: &chance))
            }
            world.run(35)
            let holder = all.first { $0.brain.info?.holds == true }!
            holder.ask(.play)
            // (Away from the queue's end, where everyone just stops.)
            holder.ask(.start(songs(5), index: 1))
            world.run(25)
            for other in all {
                check(other.player.tracks == holder.player.tracks, "seed \(seed): \(other.name)'s queue")
                check(other.page == holder.page, "seed \(seed): \(other.name) sees \(other.page) instead of \(holder.page)")
                check(other.brain.info?.connected == true && other.player.playing, "seed \(seed): \(other.name) plays")
                check(drift(holder, other) <= together, "seed \(seed): \(other.name) off by \(drift(holder, other))")
            }
        }
    }

    section("a long queue with the device's own files") {
        let world = World()
        let anna = world.device("Anna", delay: 0.03, offset: 0), bruno = world.device("Bruno", delay: 0.05, offset: 0)
        anna.player.tracks = (0..<300).map { $0 % 10 == 3 ? ownSong($0) : song($0) }
        anna.player.index = 155
        anna.player.playing = true
        anna.enter(key: "key0")
        world.run(1)
        bruno.enter()
        world.run(10)
        check(bruno.player.current == song(155) && (50...100).contains(bruno.player.tracks.count), "\(bruno.player.tracks.count) songs")
        check(!bruno.player.tracks.contains(where: \.isLocal), "none of the device's own")
        // A guest's place in the queue is found again in the holder's own, longer one.
        let place = bruno.player.index + 3
        bruno.ask(.jump(index: place, videoID: bruno.player.tracks[place].videoId!))
        world.run(8)
        check(anna.player.current == song(158) && bruno.player.current == song(158), "the same song in both queues")
    }

    // MARK: The room's queue, as its page shows it

    /// A third person in the room of two.
    func aThird(_ world: World) -> Device {
        let carla = world.device("Carla", delay: 0.05, offset: 50)
        carla.enter()
        world.run(4)
        return carla
    }

    section("everyone sees the same queue and who added what") {
        let (world, anna, bruno) = aRoom()
        let carla = aThird(world)
        samePage(world, "0- 1- >2- 3- 4-")
        // One after the other, before what was already coming.
        bruno.ask(.add([song(50)]))
        world.run(0.5)
        carla.ask(.add([song(60), song(61)]))
        world.run(2)
        samePage(world, "0- 1- >2- 50B 60C 61C 3- 4-")
        anna.ask(.add([song(70)]))
        world.run(2)
        samePage(world, "0- 1- >2- 50B 60C 61C 70A 3- 4-")
        carla.ask(.playNext([song(62)]))
        world.run(2)
        samePage(world, "0- 1- >2- 62C 50B 60C 61C 70A 3- 4-")
        // Moved and removed from the page, by a guest and by the holder: each song keeps its face.
        bruno.choose(.move(from: 3, to: 8, videoID: song(62).videoId!))
        world.run(2)
        anna.choose(.remove(index: 4, videoID: song(60).videoId!))
        world.run(2)
        samePage(world, "0- 1- >2- 50B 61C 70A 3- 62C 4-")
        carla.choose(.jump(index: 4, videoID: song(61).videoId!))
        world.run(4)
        samePage(world, "0- 1- 2- 50B >61C 70A 3- 62C 4-")
        check(world.devices.map(\.player.index) == [4, 4, 4], "the players too: \(world.devices.map(\.player.index))")
        // Something else altogether: nobody's songs.
        bruno.ask(.start([song(61), song(80), song(81)], index: 1))
        world.run(4)
        samePage(world, "61- >80- 81-")
        anna.brain.takeOver()
        anna.player.roomPerform(.start([song(61), song(80), song(81), song(82)], index: 0))
        world.run(4)
        samePage(world, ">61- 80- 81- 82-")
    }

    section("what the player adds by itself is nobody's") {
        let (world, anna, bruno) = aRoom()
        bruno.ask(.add([song(50)]))
        world.run(2)
        // Songs alike, once the queue is about to end; then songs already heard go.
        anna.player.roomPerform(.insert([song(90), song(91)], at: 6))
        world.run(2)
        samePage(world, "0- 1- >2- 50B 3- 4- 90- 91-")
        anna.player.roomPerform(.remove(index: 0, videoID: song(0).videoId!))
        world.run(2)
        samePage(world, "1- >2- 50B 3- 4- 90- 91-")
    }

    section("a song added twice is two songs") {
        let (world, _, bruno) = aRoom()
        let carla = aThird(world)
        bruno.ask(.add([song(4)]))
        world.run(2)
        carla.ask(.add([song(4)]))
        world.run(2)
        samePage(world, "0- 1- >2- 4B 4C 3- 4-")
        bruno.choose(.remove(index: 4, videoID: song(4).videoId!))
        world.run(2)
        samePage(world, "0- 1- >2- 4B 3- 4-")
    }

    section("a long queue looks the same to its holder") {
        let world = World()
        let anna = world.device("Anna", delay: 0.03, offset: 0), bruno = world.device("Bruno", delay: 0.05, offset: 0)
        anna.player.tracks = (0..<300).map { $0 % 10 == 3 ? ownSong($0) : song($0) }
        anna.player.index = 155
        anna.player.playing = true
        anna.enter(key: "key0")
        world.run(1)
        bruno.enter()
        world.run(8)
        samePage(world)
        // What a guest adds comes soon, not after two hundred songs: everyone sees it.
        bruno.ask(.add([song(900)]))
        world.run(2)
        bruno.ask(.add([song(901)]))
        world.run(2)
        samePage(world)
        guard let info = anna.brain.info else { return fail("no room") }
        check(Array(info.queue[info.index...(info.index + 3)]) == [song(155), song(900), song(901), song(156)], "the coming songs")
        check(Array(info.by[info.index...(info.index + 3)]) == [nil, 2, 2, nil], "\(info.by)")
        // The page's places are the room's, not the player's: the holder presses the same song.
        anna.choose(.jump(index: info.queue.firstIndex(of: song(158))!, videoID: song(158).videoId!))
        world.run(5)
        check(anna.player.current == song(158) && bruno.player.current == song(158), "the song pressed")
        // Far down its queue the room moves on to other songs, for everyone, and nothing in it changes hands.
        anna.player.go(250)
        world.run(5)
        samePage(world)
        check(anna.brain.info?.by.allSatisfy { $0 == nil } == true, "sliding along isn't adding")
    }

    section("the faces stay when the holder leaves and for who comes back") {
        let (world, anna, bruno) = aRoom()
        let carla = aThird(world)
        bruno.ask(.add([song(50)]))
        world.run(0.5)
        carla.ask(.add([song(60)]))
        world.run(2)
        carla.lose()
        world.run(3)
        carla.online = true
        world.run(6)
        samePage(world, "0- 1- >2- 50B 60C 3- 4-")
        anna.brain.leave(here: anna.mono)
        world.run(3)
        check(bruno.brain.info?.holds == true, "the next one holds it")
        samePage(world, "0- 1- >2- 50B 60C 3- 4-")
        carla.ask(.add([song(61)]))
        world.run(2)
        samePage(world, "0- 1- >2- 50B 60C 61C 3- 4-")
    }

    section("the page goes on while the holder is on the phone") {
        let (world, anna, bruno) = aRoom()
        anna.pauseForMe(true)
        anna.player.playing = false
        world.run(45)
        samePage(world, "0- 1- 2- >3- 4-")
        bruno.ask(.add([song(50)]))
        world.run(2)
        samePage(world, "0- 1- 2- >3- 50B 4-")
        anna.choose(.jump(index: 5, videoID: song(4).videoId!))
        world.run(2)
        samePage(world, "0- 1- 2- 3- 50B >4-")
        check(!anna.player.playing, "the holder stays silent")
    }

    // MARK: Listening on someone else's device

    /// Bruno next to Anna: the music comes from hers, his only shows it.
    func sideBySide() -> (World, Device, Device) {
        let world = World()
        let anna = world.device("Anna", delay: 0.03, offset: 100), bruno = world.device("Bruno", delay: 0.08, offset: 9000, loadTakes: 0.4)
        anna.player.tracks = songs(5)
        anna.player.index = 2
        anna.player.position = 20
        anna.player.playing = true
        anna.enter(key: "key0")
        world.run(2)
        bruno.player.tracks = [song(9)]
        bruno.player.playing = true
        bruno.enter(listens: false)
        world.run(4)
        return (world, anna, bruno)
    }
    func listening(_ device: Device) -> [Bool] { device.brain.info?.people.map(\.listens) ?? [] }

    section("who listens on the holder's device stays silent") {
        let (world, anna, bruno) = sideBySide()
        @MainActor func together(_ message: String) {
            guard let shown = bruno.player.shown else { return fail("\(message): nothing shown") }
            check(shown.playing == anna.player.playing && bruno.player.index == anna.player.index && abs(shown.position - anna.player.position) < 0.6,
                  "\(message): \(shown), Anna at \(anna.player.position)")
            check(!bruno.player.playing, "\(message): silent")
        }
        together("on arriving")
        check(bruno.brain.info?.listens == false && listening(anna) == [true, false], "the others know")
        samePage(world, "0- 1- >2- 3- 4-")
        // Their buttons are the room's.
        bruno.ask(.next)
        world.run(2)
        check(anna.player.index == 3, "the holder's went on")
        together("the next song")
        bruno.ask(.pause)
        world.run(2)
        check(!anna.player.playing, "the holder's stopped")
        together("paused")
        bruno.ask(.play)
        bruno.ask(.add([song(50)]))
        world.run(2)
        check(anna.player.playing, "the holder's goes on")
        samePage(world, "0- 1- 2- >3- 50B 4-")
        world.run(70)
        together("a song later")
        // A phone call has nothing to stop here, and nothing to say.
        bruno.pauseForMe(true)
        check(bruno.brain.info?.pausedForMe == false, "nothing to stop")
        check(bruno.player.loads.isEmpty, "nothing was ever loaded to be heard")
    }

    section("where it's heard can change") {
        let (world, anna, bruno) = sideBySide()
        bruno.brain.setListens(true, here: bruno.mono)
        world.run(8)
        check(bruno.brain.info?.listens == true && bruno.player.playing && drift(anna, bruno) <= together, "heard here: \(drift(anna, bruno))")
        check(listening(anna) == [true, true], "the others know")
        bruno.brain.setListens(false, here: bruno.mono)
        check(!bruno.player.playing, "silent at once")
        world.run(2)
        check(!bruno.player.playing && bruno.player.shown?.playing == true && anna.player.playing, "the holder's goes on")
        // It stays so when the connection comes back.
        bruno.lose()
        world.run(3)
        bruno.online = true
        world.run(6)
        check(!bruno.player.playing && listening(anna) == [true, false], "still silent")
        // The holder's own device is the one that plays.
        anna.brain.setListens(false, here: anna.mono)
        world.run(1)
        check(anna.brain.info?.listens == true && anna.player.playing, "the holder's plays")
    }

    section("a silent device doesn't take the music by itself") {
        let (world, anna, bruno) = sideBySide()
        let carla = aThird(world)
        world.run(4)
        // Of those who stay, the first who hears it on a device of their own.
        anna.brain.leave(here: anna.mono)
        world.run(3)
        check(carla.brain.info?.holds == true && carla.player.playing && !bruno.player.playing, "Carla holds it")
        // Nobody left but the silent one: the room is theirs, paused where it was. No sound without being asked.
        let at = carla.player.position
        carla.brain.leave(here: carla.mono)
        world.run(3)
        check(bruno.brain.info?.holds == true && bruno.brain.info?.listens == true && !bruno.player.playing, "Bruno's, and paused")
        check(abs(bruno.player.position - at) < 0.6, "where it was: \(bruno.player.position) and \(at)")
        samePage(world, "0- 1- >2- 3- 4-")
        bruno.ask(.play)
        world.run(2)
        check(bruno.player.playing && bruno.player.position > at, "heard here once asked")
    }

    section("a phone that slept finds the room again") {
        let (world, anna, bruno) = sideBySide()
        bruno.lose()
        bruno.asleep = true
        world.run(700)
        bruno.asleep = false
        bruno.online = true
        world.run(6)
        check(bruno.brain.info?.connected == true && bruno.brain.info?.index == anna.brain.info?.index, "back, not given up")
    }

    section("a holder with an older app has no faces") {
        let song = #"{"videoId":"song0000001","title":"One","artists":[]"#
        let text = #"{"type":"now","index":0,"position":1,"playing":true,"at":0,"queue":[\#(song)},\#(song),"by":3},\#(song),"by":"3"},\#(song),"by":-1},\#(song),"by":2.5}]}"#
        guard case .now(_, _, let by)? = RoomMessages.read(text) else { return fail("not read") }
        check(by == [nil, 3, nil, nil, nil], "\(by)")
        let sent = RoomMessages.now(RoomNow(index: 0, position: 0, playing: true, at: 0), queue: songs(2), by: [nil, 4])
        guard case .now(_, _, let back)? = RoomMessages.read(sent) else { return fail("not read back") }
        check(back == [nil, 4] && sent.contains(#""by":4"#), sent)
    }

    section("an empty room waits for its first song") {
        let world = World()
        let anna = world.device("Anna", delay: 0.03, offset: 0), bruno = world.device("Bruno", delay: 0.05, offset: 0)
        anna.enter(key: "key0")
        bruno.player.tracks = [song(9)]
        bruno.player.playing = true
        world.run(1)
        bruno.enter()
        world.run(2)
        check(!bruno.player.playing, "one's own music stops on joining")
        bruno.ask(.start([song(1)], index: 0))
        world.run(6)
        check(anna.player.playing && bruno.player.playing && drift(anna, bruno) <= together, "\(drift(anna, bruno))")
    }

    section("the room's ends are told apart") {
        @MainActor func ending(_ event: @MainActor (Device) -> Void) -> RoomEnd? {
            let (_, _, bruno) = aRoom()
            event(bruno)
            check(bruno.brain.info == nil && !bruno.player.inRoom, "out of the room")
            return bruno.brain.end
        }
        check(ending { $0.brain.heard(#"{"type":"closed","reason":"host"}"#, here: $0.mono) } == .closed, "closed by its holder")
        check(ending { $0.brain.heard(#"{"type":"closed","reason":"expired"}"#, here: $0.mono) } == .expired, "expired")
        check(ending { $0.brain.closed(4005, status: nil, here: $0.mono) } == .elsewhere, "elsewhere")
        check(ending { $0.brain.closed(4010, status: nil, here: $0.mono) } == .update, "update")
        check(ending { $0.brain.closed(4009, status: nil, here: $0.mono) } == .full, "full")
        check(ending { $0.brain.closed(nil, status: 404, here: $0.mono) } == .expired, "gone meanwhile")

        // Never got in: said at once, not after ten minutes of trying.
        @MainActor func refused(_ status: Int?) -> RoomEnd? {
            let world = World(), carla = world.device("Carla", delay: 0.05, offset: 0)
            carla.enter()
            carla.brain.closed(nil, status: status, here: carla.mono)
            return carla.brain.end
        }
        check(refused(404) == .notFound, "404")
        check(refused(429) == .busy, "429")
        check(refused(503) == .unavailable, "503")
        check(refused(nil) == .offline, "no answer")
    }
}
