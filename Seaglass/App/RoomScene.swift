import Foundation

/// "Ascolta insieme" with nobody else and no network, only for CI's scenes: a room made up in the app, which answers as
/// the account service does (Tools/RoomCheck runs the same app code against the service itself), with Marco in it.
/// Either Marco holds the room, and this says what plays, or the app does, and this hears it.
@MainActor
final class DemoRoom: RoomLine {
    static let shared = DemoRoom()
    static let code = "ABC234"
    /// Each way.
    private static let delay = 0.04

    var opened: (() -> Void)?
    var heard: ((String) -> Void)?
    var closed: ((_ code: Int?, _ status: Int?) -> Void)?

    var appHolds = false
    var songs: [Track] = []
    /// Who added the songs (by their place), told with Marco's queue.
    var added: [Int: Int] = [:]
    /// What the app asked for, and what it said was playing (with the last queue).
    private(set) var asks: [RoomAsk] = []
    private(set) var told: RoomNow?
    private(set) var toldSongs: [Track] = []
    private(set) var tellings = 0
    /// What Marco plays.
    private var now: RoomNow?
    private var songEnd: Task<Void, Never>?
    private var line = 0
    private let start = ContinuousClock.now

    /// The service's clock, in milliseconds.
    var time: Double { 5_000_000 + (ContinuousClock.now - start) / .milliseconds(1) }

    // MARK: Marco

    /// Marco plays the song at `index` from `position`, and then the next ones.
    func plays(_ index: Int, at position: Double, _ playing: Bool = true) {
        let now = RoomNow(index: index, position: position, playing: playing, at: time)
        self.now = now
        tell("now", Self.fields(now))
        songEnd?.cancel()
        guard playing, let length = songs[index].duration, index + 1 < songs.count else { return }
        songEnd = Task {
            try? await Task.sleep(for: .seconds(length - position))
            if !Task.isCancelled { self.plays(index + 1, at: 0) }
        }
    }

    /// Where the room is now: Marco's place, or what the app said last.
    var place: (index: Int, position: Double, playing: Bool)? {
        guard let now = appHolds ? told : now else { return nil }
        return (now.index, now.position + (now.playing ? (time - now.at) / 1000 : 0), now.playing)
    }

    func asks(_ ask: RoomAsk, by person: Double = 2) {
        guard let text = RoomMessages.ask(ask), case .object(var fields)? = Self.json(text) else { return }
        fields["by"] = .number(person)
        tell("ask", fields)
    }

    func leaves() { hear(["type": .string("closed"), "reason": .string("host")]) }

    func forget() {
        asks = []
        told = nil
        toldSongs = []
        now = nil
        songEnd?.cancel()
    }

    // MARK: The service

    private static func json(_ text: String) -> RoomJSON? { try? JSONDecoder().decode(RoomJSON.self, from: Data(text.utf8)) }

    private static func fields(_ now: RoomNow) -> [String: RoomJSON] {
        ["index": .number(Double(now.index)), "position": .number(now.position), "playing": .bool(now.playing), "at": .number(now.at)]
    }

    private var who: [String: RoomJSON] {
        func person(_ id: Double, _ name: String) -> RoomJSON { .object(["id": .number(id), "name": .string(name), "here": .bool(true)]) }
        return ["host": .number(appHolds ? 1 : 2), "open": .bool(true), "people": .array([person(1, "Luca"), person(2, "Marco"), person(3, "Giulia"), person(4, "Sara")])]
    }

    private func tell(_ type: String, _ fields: [String: RoomJSON]) { hear(fields.merging(["type": .string(type)]) { $1 }) }

    private func hear(_ message: [String: RoomJSON]) {
        guard let text = (try? JSONEncoder().encode(RoomJSON.object(message))).map({ String(decoding: $0, as: UTF8.self) }) else { return }
        later { $0.heard?(text) }
    }

    private func later(_ what: @escaping (DemoRoom) -> Void) {
        let mine = line
        Task {
            try? await Task.sleep(for: .seconds(Self.delay))
            if mine == self.line { what(self) }
        }
    }

    func connect(to code: String) {
        line += 1
        later { $0.opened?() }
    }

    func drop() { line += 1 }

    func send(_ text: String) { later { $0.receive(text) } }

    private func receive(_ text: String) {
        guard text != "ping", case .object(var message)? = Self.json(text) else { return }
        switch message["type"]?.string {
        case "hello":
            var room = who
            room["code"] = .string(Self.code)
            room["now"] = now.map { .object(Self.fields($0)) } ?? .null
            room["queue"] = .array(now == nil ? [] : songs.enumerated().map { place, song in
                guard case .object(var fields) = RoomMessages.written(song) else { return .null }
                fields["by"] = added[place].map { .number(Double($0)) }
                return .object(fields)
            })
            tell("welcome", ["v": .number(1), "you": .number(1), "key": .string("key"), "time": .number(time), "room": .object(room)])
        case "time": tell("time", ["id": message["id"] ?? .null, "time": .number(time)])
        case "now":
            guard case .now(let now, let queue, _)? = RoomMessages.read(text) else { return }
            told = now
            tellings += 1
            if let queue { toldSongs = queue }
        case "ask":
            message["by"] = .number(1)
            guard let data = try? JSONEncoder().encode(RoomJSON.object(message)),
                  case .ask(_, let ask)? = RoomMessages.read(String(decoding: data, as: UTF8.self)) else { return }
            asks.append(ask)
            answer(ask)
        default: break
        }
    }

    /// Marco's app does what was asked.
    private func answer(_ ask: RoomAsk) {
        guard let place, !appHolds else { return }
        switch ask {
        case .play: plays(place.index, at: place.position)
        case .pause: plays(place.index, at: place.position, false)
        case .next: plays(min(place.index + 1, songs.count - 1), at: 0)
        case .previous: plays(place.index, at: 0)
        case .seek(let position): plays(place.index, at: position, place.playing)
        case .jump(let index, _): plays(index, at: 0)
        default: break
        }
    }
}

/// Marco's phone, heard over a Bluetooth that isn't there.
@MainActor
final class DemoRadio: NearbyRadio {
    var heard: ((String) -> Void)?
    var changed: (() -> Void)?
    var problem: NearbyProblem? { nil }
    private var saying: Task<Void, Never>?

    func announce(_ code: String?) {}

    func listen(_ on: Bool) {
        guard on else {
            saying?.cancel()
            saying = nil
            return
        }
        guard saying == nil else { return }
        saying = Task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                self.heard?(DemoRoom.code)
            }
        }
    }
}

extension LaunchScene {
    /// Tools/RoomScene: the app's player in a room, on both engines, against `DemoRoom`: how far it is from where the
    /// room says it should be, how many times it had to jump, and what it does of what is asked.
    static func roomCheck() async {
        let player = PlayerController.shared, together = ListenTogether.shared, room = DemoRoom.shared, defaults = UserDefaults.standard
        var failed = false
        func number(_ value: Double?) -> String { value.map { String(format: "%.3f", $0) } ?? "-" }
        func expect(_ condition: Bool, _ text: String) {
            let look = player.roomLook()
            print("room-scene: \(condition ? "ok" : "FAIL") \(text) (song \(look.index + 1) at \(number(look.position)), "
                  + "\(look.playing ? "playing" : "paused")\(look.ready ? "" : ", not ready"); room at \(room.place.map { "song \($0.index + 1) \(number($0.position))" } ?? "-"))")
            if !condition { failed = true }
        }
        func wait(_ seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }
        func until(_ seconds: Double, _ condition: () -> Bool) async -> Bool {
            let start = ContinuousClock.now
            while ContinuousClock.now - start < .seconds(seconds) {
                if condition() { return true }
                await wait(0.03)
            }
            return condition()
        }
        /// How far the room's time as the app believes it is from the real one, in seconds. An answer that takes longer than
        /// its question can't be told from the other way round, on any network; here it is this Mac, when it is busy, that
        /// answers late (0.04 s, once). The place the app keeps is moved by as much, and no jump would put that right.
        func clockError() -> Double { together.room.serviceTime.map { ($0 - room.time) / 1000 } ?? 0 }
        /// How far the player is from the room, by the app's clock; nil when they aren't at the same song, or one plays
        /// without the other.
        func drift() -> Double? {
            let look = player.roomLook()
            guard let place = room.place, look.index == place.index, look.playing == place.playing, look.ready else { return nil }
            return look.position - place.position - (place.playing ? clockError() : 0)
        }
        /// Within `seconds` the player is with the room, for two seconds on end (it may be put right more than once at
        /// first, each time more exactly), and then stays there for `calm` without another jump.
        func staysWith(within seconds: Double, for calm: Double = 5, _ text: String) async {
            let start = ContinuousClock.now
            var since: ContinuousClock.Instant?, seen: [String] = []
            while ContinuousClock.now - start < .seconds(seconds + 2) {
                let now = drift()
                seen.append(now.map(number) ?? "-")
                if let now, abs(now) < 0.08 {
                    if since == nil { since = .now }
                    if let since, ContinuousClock.now - since > .seconds(2) { break }
                } else {
                    since = nil
                }
                await wait(0.03)
            }
            let took = since.map { ($0 - start) / .seconds(1) }
            // (A jump is told by the player's own time: the readings of both waver by 0.03 s, and the least it jumps
            // is `RoomSync.near`.)
            var most = 0.0, jumps = 0, last: Double?, lost = 0, wrong = 0.0
            let from = ContinuousClock.now
            while ContinuousClock.now - from < .seconds(calm) {
                if let now = drift() { most = max(most, abs(now)) } else { lost += 1 }
                wrong = max(wrong, abs(clockError()))
                let own = player.roomLook().position - (ContinuousClock.now - from) / .seconds(1)
                if let last, abs(own - last) > 0.05 { jumps += 1 }
                last = own
                await wait(0.05)
            }
            print("room-drift: \(text): \(number(most)) s at most, \(jumps) jumps, \(lost) times elsewhere, settled in \(number(took)) s, the clock \(number(wrong)) s wrong")
            let stayed = took != nil && most < 0.12 && jumps == 0 && lost == 0 && wrong < 0.08
            if !stayed { print("room-drift: its first readings, 0.03 s apart: \(seen.joined(separator: " "))") }
            expect(stayed, text)
        }

        let ids = ["1", "2", "3", "4"].map { "SeaglassRm\($0)" }
        let songs = ids.enumerated().map { Track(videoId: $1, title: "Room \($0 + 1)", artists: ["Seaglass Demo"], duration: 30) }
        await Task.detached(priority: .userInitiated) {
            for (id, root) in zip(ids, [57, 60, 62, 64]) {
                _ = try? DemoSongs.write(to: Storage.audioFile(for: id), bpm: 120, root: root, introBars: 0, seconds: 30)
            }
        }.value
        player.autoRadio = false

        for engine in [AudioEngineKind.apple, .seaglass] {
            print("room-scene: on \(engine.rawValue)")
            defaults.set(engine.rawValue, forKey: Preferences.audioEngine)
            player.chooseTransition(.autoMix)
            room.forget()
            room.songs = songs

            // Marco holds the room: the player follows.
            room.appHolds = false
            room.plays(1, at: 4)
            together.join(DemoRoom.code, name: "Luca")
            await staysWith(within: 8, "joining in the middle of a song")
            expect(player.queue.map(\.videoId) == ids && together.follows && player.isOnSeaglassEngine == (engine == .seaglass), "with the room's queue")
            room.plays(1, at: room.place?.position ?? 0, false)
            _ = await until(2) { !player.roomLook().playing }
            await wait(1)
            expect(!player.isPlaying && abs(player.roomLook().position - (room.place?.position ?? 0)) < 0.05, "paused where the holder is")
            room.plays(1, at: room.place?.position ?? 0)
            await staysWith(within: 4, "on again")
            room.plays(2, at: 0)
            await staysWith(within: 6, for: 3, "the next song")
            room.plays(2, at: 24)
            await staysWith(within: 5, for: 1, "nearly at its end")
            let next = await until(8) { player.roomLook().index == 3 && player.roomLook().ready }
            expect(next, "the song after it, by itself")
            await staysWith(within: 5, "together in it")

            // What is pressed here is asked of Marco, and heard when the room does it.
            player.pause()
            expect(!player.roomLook().playing, "a pause is heard here at once")
            await wait(0.6)
            expect(room.asks == [.pause] && room.place?.playing == false, "and asked of the holder")
            player.resume()
            await staysWith(within: 4, for: 2, "playing again")
            player.jump(to: 0)
            await staysWith(within: 6, for: 2, "a song of the queue")
            player.seek(to: 15)
            await staysWith(within: 5, for: 2, "another place in it")
            player.pauseHere()
            await wait(2)
            expect(!player.roomLook().playing && room.place?.playing == true, "stopped only here")
            player.resumeHere()
            await staysWith(within: 6, for: 2, "back to the others")
            player.setSongTempo(0.05)
            player.cycleRepeat()
            expect(player.songTempo == 0 && player.repeatMode == .off, "no other tempo and no repeat")
            // (Far from the song's end, where the transition chosen outside the room would begin.)
            room.plays(0, at: 6)
            await staysWith(within: 5, for: 1, "the holder goes back in the song")
            room.leaves()
            let over = await until(2) { !together.inRoom }
            let at = player.roomLook().position
            await wait(2)
            expect(over && player.isPlaying && abs(player.roomLook().position - at - 2) < 0.4, "the room over, the music goes on")
            player.pause()

            // The app holds the room. When its setting is Off, songs still follow without a mix.
            player.chooseTransition(.off)
            room.forget()
            room.appHolds = true
            player.play(songs, source: "Room demo")
            _ = await until(8) { player.roomLook().ready && player.roomLook().position > 1 }
            let before = player.roomLook().position, clock = ContinuousClock.now
            together.join(DemoRoom.code, name: "Luca")
            _ = await until(3) { room.told?.playing == true }
            let gone = (ContinuousClock.now - clock) / .seconds(1)
            expect(together.inRoom && !together.follows && abs(player.roomLook().position - before - gone) < 0.15, "opening a room, the song goes on")
            expect(room.toldSongs.map(\.videoId) == ids, "the room has its queue")
            await staysWith(within: 3, "the room is told where it is")
            let tellings = room.tellings
            await wait(3)
            expect(room.tellings - tellings <= 2, "and not over and over (\(room.tellings - tellings) in 3 s)")
            room.asks(.seek(24))
            await staysWith(within: 4, for: 1, "a guest goes to 24 s")
            let on = await until(9) { room.told?.index == 1 && room.told?.playing == true }
            expect(on && player.streamInfo != "AutoMix", "the next song comes plainly, and the room knows")
            await staysWith(within: 4, for: 3, "the second song")
            room.asks(.pause)
            _ = await until(2) { room.told?.playing == false }
            expect(!player.isPlaying && room.told?.playing == false, "a guest's pause")
            room.asks(.play)
            await staysWith(within: 4, for: 2, "a guest's play")
            room.asks(.remove(index: 2, videoID: ids[2]))
            _ = await until(2) { room.toldSongs.count == 3 }
            expect(player.queue.map(\.videoId) == [ids[0], ids[1], ids[3]] && room.toldSongs.map(\.videoId) == player.queue.map(\.videoId), "a guest removes a song")
            room.asks(.playNext([songs[2]]))
            _ = await until(2) { room.toldSongs.count == 4 }
            expect(player.queue.map(\.videoId) == ids && player.isPlaying, "and puts it back next")
            room.asks(.move(from: 3, to: 2, videoID: ids[3]))
            _ = await until(2) { room.toldSongs.last?.videoId == ids[2] }
            expect(player.queue.map(\.videoId) == [ids[0], ids[1], ids[3], ids[2]], "and moves one")
            room.asks(.start([songs[3], songs[0]], index: 1))
            _ = await until(3) { room.toldSongs.count == 2 }
            await staysWith(within: 6, for: 2, "a guest's own songs")
            expect(player.queue.map(\.videoId) == [ids[3], ids[0]] && player.current?.videoId == ids[0], "from the one chosen")
            let here = player.roomLook().position, leaving = ContinuousClock.now
            together.leave()
            await wait(1.5)
            let since = (ContinuousClock.now - leaving) / .seconds(1)
            expect(!together.inRoom && player.isPlaying && abs(player.roomLook().position - here - since) < 0.15, "out of the room, the music goes on untouched")
            player.pause()
            await wait(0.5)
        }
        // A host with AutoMix on plays a real mix. The virtual guests receive its next track and position.
        // The only audio in this scene is made by DemoSongs.
        let first = Track(videoId: "SeaglassM01", title: "Host mix A", artists: ["Seaglass Demo"], duration: 120)
        let second = Track(videoId: "SeaglassM02", title: "Host mix B", artists: ["Seaglass Demo"], duration: 120)
        do {
            try await Task.detached(priority: .userInitiated) {
                _ = try DemoSongs.write(to: Storage.audioFile(for: "SeaglassM01"), bpm: 124, root: 57, introBars: 0, seconds: 120)
                _ = try DemoSongs.write(to: Storage.audioFile(for: "SeaglassM02"), bpm: 126, root: 60, introBars: 4, seconds: 120)
            }.value
        } catch {
            print("room-scene: FAIL could not generate host mix audio: \(error)")
            print("room-scene: done")
            return
        }
        defaults.set(true, forKey: Preferences.liveMix)
        // A stored DJ tempo is suspended in a room and must not prevent the host from mixing.
        player.setSongTempo(0.08)
        player.chooseTransition(.autoMix)
        for engine in [AudioEngineKind.apple, .seaglass] {
            defaults.set(engine.rawValue, forKey: Preferences.audioEngine)
            defaults.removeObject(forKey: Preferences.lastHandover)
            room.forget()
            room.appHolds = true
            room.songs = [first, second]
            together.join(DemoRoom.code, name: "Luca")
            let hosting = await until(5) { together.inRoom && !together.follows && (together.room.info?.people.count ?? 0) > 1 }
            expect(hosting, "the AutoMix host has connected guests on \(engine.rawValue)")
            if hosting {
                player.play([first, second], source: "Host mix")
                let playing = await until(10) { player.roomLook().ready && player.current?.videoId == first.videoId }
                expect(playing, "the host's first song plays")
                if playing {
                    // Play from the start so analysis and rendering have the whole song to finish.
                    var outgoing = 0.0
                    var rewound = false
                    let mixed = await until(135) {
                        if let told = room.told, told.index == 0 {
                            if told.position + 1 < outgoing { rewound = true }
                            outgoing = max(outgoing, told.position)
                        }
                        let handover = defaults.string(forKey: Preferences.lastHandover) ?? ""
                        let live = handover.contains(String(localized: "mix dal vivo")) && handover.contains("phase ")
                        let rendered = handover.contains(String(localized: "mix preparato"))
                        let engineMix = handover.contains(String(localized: "Motore Seaglass"))
                        return room.told?.index == 1 && room.told?.playing == true && (live || rendered || engineMix)
                    }
                    expect(mixed, "AutoMix played on the host and the room was told the next song")
                    if !mixed {
                        print("room-scene: plan \(defaults.string(forKey: Preferences.lastAutoMixChoice) ?? "-"); handover \(defaults.string(forKey: Preferences.lastHandover) ?? "-")")
                    }
                    expect(!rewound, "the room did not rewind the outgoing track during the mix")
                }
            }
            together.leave()
            player.pause()
        }
        player.setSongTempo(0)

        print(failed ? "room-scene: FAIL" : "room-scene: PASS")
        print("room-scene: done")
    }

    /// The room's screens for the screenshots: `together` outside a room, `together:in` (`together:in:invite` with the
    /// invitation, see `roomOver`), `together:guest` heard from Marco's device, `together:player` with the player open,
    /// `together:invite` from a link, `together:near` with a room next door, `together:card` with it come up by itself.
    static func showRoom(_ kind: String, _ router: AppRouter) {
        let together = ListenTogether.shared, room = DemoRoom.shared
        PlayerController.shared.cue(previewTracks, source: "Seaglass Demo")
        switch String(kind.prefix { $0 != ":" }) {
        case "in", "player":
            // (Held by the app, so that nothing has to play.)
            room.appHolds = true
            together.join(DemoRoom.code, name: "Luca")
            if kind == "player" { router.openPlayer() } else { router.showRoom = true }
            Task {
                // The others add two songs.
                try? await Task.sleep(for: .seconds(0.6))
                for (person, title) in [(2.0, "Harbor Lights"), (3.0, "Salt and Vinyl")] {
                    room.asks(.add([Track(videoId: "DemoRoom00\(Int(person))", title: title, artists: ["Seaglass Demo"], duration: 187)]), by: person)
                    try? await Task.sleep(for: .seconds(0.2))
                }
            }
        case "guest":
            room.songs = previewTracks
            room.added = [1: 4, 2: 2]
            room.plays(0, at: 72, false)
            together.join(DemoRoom.code, name: "Luca", listens: false)
            router.showRoom = true
        case "invite":
            if let link = URL(string: "seaglass://r/\(DemoRoom.code)"), together.invite(link) { router.showRoom = true }
        case "card": break
        default: router.showRoom = true
        }
    }
}
