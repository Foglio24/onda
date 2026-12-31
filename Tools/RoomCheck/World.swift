import Foundation

func song(_ index: Int, duration: Double? = 60) -> Track {
    Track(videoId: String(format: "song%07d", index), title: "Song \(index)", artists: ["Someone"], album: "Album", duration: duration,
          artworkURL: URL(string: "https://lh3.googleusercontent.com/a=w226-h226"), artistID: "UCabc", albumID: "MPREabc")
}

func songs(_ count: Int) -> [Track] { (0..<count).map { song($0) } }

/// The user's own file, which stays on the device.
func ownSong(_ index: Int) -> Track {
    var track = song(index)
    track.videoId = Track.localPrefix + String(format: "%016x", index)
    return track
}

/// A player: loads for a while, then plays, and goes to the next song by itself.
@MainActor
final class FakePlayer: RoomOutput {
    var loadTakes: Double
    var tracks: [Track] = [] { didSet { if tracks.map(\.videoId) != oldValue.map(\.videoId) { revision += 1 } } }
    var revision = 0
    var index = 0
    var position = 0.0
    var playing = false
    var loading = 0.0
    var inRoom = false
    var hostsPlayback = false
    var hostPlaybackChanges: [Bool] = []
    var broken: Set<String> = []
    /// The next song isn't ready at once when this one ends, as on AVPlayer.
    var startsLate = 0.0
    /// Times the sound heard went to another place, songs following one another aside.
    var jumps = 0
    var loads: [Int] = []
    /// What is heard from another device, as this one shows it: where it is, and whether it plays.
    var shown: (position: Double, playing: Bool)?

    init(loadTakes: Double = 0.3) { self.loadTakes = loadTakes }

    var current: Track { tracks[index] }
    private var isBroken: Bool { tracks.indices.contains(index) && broken.contains(tracks[index].videoId ?? "") }

    func roomLook() -> RoomPlayback {
        RoomPlayback(tracks: tracks, revision: revision, index: index, position: position, playing: playing, ready: loading <= 0 && !isBroken,
                     duration: tracks.indices.contains(index) ? tracks[index].duration : nil, failed: isBroken)
    }

    func roomLoad(_ tracks: [Track], index: Int, position: Double, playing: Bool) {
        let same = self.tracks.indices.contains(self.index) && self.tracks[self.index].videoId == tracks[index].videoId
            && abs(position - self.position) < 1.5
        self.tracks = tracks
        self.index = index
        self.playing = playing
        shown = nil
        loads.append(index)
        if same { return }
        self.position = position
        loading = loadTakes
        jumps += 1
    }

    func roomShow(_ tracks: [Track], index: Int, position: Double, playing: Bool) {
        self.tracks = tracks
        self.index = index
        self.playing = false
        loading = 0
        shown = (position, playing)
    }

    func roomSeek(to position: Double) {
        self.position = position
        loading = loadTakes / 2
        jumps += 1
    }

    func roomSetPlaying(_ playing: Bool) { self.playing = playing }
    func roomEntered() { inRoom = true }
    func roomHostPlayback(allowed: Bool) {
        hostsPlayback = allowed
        hostPlaybackChanges.append(allowed)
    }
    func roomLeft() { inRoom = false; hostsPlayback = false; shown = nil }

    func roomPerform(_ ask: RoomAsk) {
        switch ask {
        case .play: playing = true
        case .pause: playing = false
        case .next: go(index + 1)
        case .previous: go(index - 1)
        case .seek(let place): roomSeek(to: place)
        case .jump(let to, _): go(to)
        // (As the apps' players: the song playing stays.)
        case .remove(let place, _):
            guard place != index else { return }
            tracks.remove(at: place)
            if place < index { index -= 1 }
        case .move(let from, let to, _):
            let track = tracks.remove(at: from)
            tracks.insert(track, at: to)
        case .insert(let added, let place): tracks.insert(contentsOf: added, at: place)
        case .add, .playNext: fail("the room says where")
        case .start(let started, let first):
            tracks = started
            go(first)
            playing = true
        }
    }

    func go(_ to: Int) {
        index = min(max(0, to), tracks.count - 1)
        position = 0
        loading = loadTakes
    }

    func advance(_ seconds: Double) {
        if loading > 0 { loading -= seconds; return }
        guard playing, !tracks.isEmpty, !isBroken else { return }
        position += seconds
        let length = tracks[index].duration ?? 60
        if position >= length, index + 1 < tracks.count {
            index += 1
            position -= length
            loading = startsLate
        }
    }
}

/// One app in the room: its brain, its player, its clock (off from the service's) and its connection (with a delay).
@MainActor
final class Device: RoomWire {
    let room: World
    let name: String
    let delay: Double
    let clockOffset: Double
    let player: FakePlayer
    private(set) var brain: RoomBrain!
    var id = 0
    var online = true
    var connected = false
    var listens = true
    /// The app is stopped by the system: no time passes for it.
    var asleep = false
    /// What the last connection was for (messages of an older one are lost).
    var line = 0

    init(_ room: World, _ name: String, delay: Double, clockOffset: Double, loadTakes: Double) {
        self.room = room
        self.name = name
        self.delay = delay
        self.clockOffset = clockOffset
        player = FakePlayer(loadTakes: loadTakes)
        brain = RoomBrain(output: player, wire: self)
    }

    var mono: Double { room.time + clockOffset }

    func enter(key: String? = nil, listens: Bool = true) { brain.enter("ABC234", name: name, key: key, here: mono, listens: listens) }

    func connect(to code: String) {
        line += 1
        let mine = line
        room.later(delay) {
            guard mine == self.line else { return }
            if self.online { self.connected = true; self.brain.opened(here: self.mono) } else { self.brain.closed(nil, status: nil, here: self.mono) }
        }
    }

    func send(_ text: String) {
        // (What was sent before closing arrives; a lost connection loses it.)
        if connected { room.later(delay) { if self.online { self.room.receive(from: self, text) } } }
    }

    func drop() {
        line += 1
        if connected { connected = false; room.gone(self) }
    }

    func hear(_ text: String) {
        let mine = line
        room.later(delay) { if mine == self.line, self.connected, self.online { self.brain.heard(text, here: self.mono) } }
    }

    func lose() {
        online = false
        connected = false
        line += 1
        room.gone(self)
        brain.closed(1006, status: nil, here: mono)
    }

    func ask(_ ask: RoomAsk) { _ = brain.ask(ask) }
    func choose(_ ask: RoomAsk) { check(brain.choose(ask), "\(name) may choose") }

    /// What this person sees: the songs, who added each ("-": nobody in particular), and which one plays.
    var page: String {
        guard let info = brain.info else { return "" }
        return info.queue.indices.map { at in
            let by = info.people.first { $0.id == info.by[at] }?.name.prefix(1) ?? "-"
            return (at == info.index ? ">" : "") + "\(Int(info.queue[at].videoId!.dropFirst(4))!)" + by
        }.joined(separator: " ")
    }
    func pauseForMe(_ paused: Bool) { brain.pauseForMe(paused, here: mono) }
}

/// A service that passes messages on as the real one does (tests against the real one are in server/account).
@MainActor
final class World {
    var time = 0.0
    var serverTime: Double { 5_000_000 + time * 1000 }
    var devices: [Device] = []
    private var events: [(at: Double, order: Int, run: @MainActor () -> Void)] = []
    private var order = 0
    private var ticked = 0.0
    var people: [(id: Int, name: String)] = []
    var next = 1
    var host = 1
    var open = true
    var now: RoomJSON = .null
    var queue: [RoomJSON] = []
    var announced = 0

    func device(_ name: String, delay: Double, offset: Double, loadTakes: Double = 0.3) -> Device {
        let device = Device(self, name, delay: delay, clockOffset: offset, loadTakes: loadTakes)
        devices.append(device)
        return device
    }

    func later(_ seconds: Double, _ run: @escaping @MainActor () -> Void) {
        events.append((time + seconds, order, run))
        order += 1
    }

    func run(_ seconds: Double, each: @MainActor () -> Void = {}) {
        let end = time + seconds
        while time < end - 1e-9 {
            time += 0.01
            for device in devices { device.player.advance(0.01) }
            while let place = events.indices.filter({ events[$0].at <= time })
                .min(by: { (events[$0].at, events[$0].order) < (events[$1].at, events[$1].order) }) {
                events.remove(at: place).run()
            }
            if time - ticked >= 0.25 {
                ticked = time
                for device in devices where !device.asleep { device.brain.tick(here: device.mono) }
            }
            each()
        }
    }

    private func object(_ type: String?, _ fields: [String: RoomJSON]) -> String {
        var fields = fields
        fields["type"] = type.map(RoomJSON.string)
        return String(decoding: try! JSONEncoder().encode(RoomJSON.object(fields)), as: UTF8.self)
    }

    private var who: [String: RoomJSON] {
        ["host": .number(Double(host)), "open": .bool(open), "people": .array(people.map { person in
            .object(["id": .number(Double(person.id)), "name": .string(person.name),
                     "here": .bool(devices.contains { $0.id == person.id && $0.connected }), "listens": .bool(!isSilent(person.id))])
        })]
    }

    private func isSilent(_ id: Int) -> Bool { devices.contains { $0.id == id && !$0.listens } }

    private func tell(_ text: String, except: Device? = nil) {
        for device in devices where device.connected && device.id != 0 && device !== except { device.hear(text) }
    }

    func gone(_ device: Device) { tell(object("people", who), except: device) }

    func receive(from device: Device, _ text: String) {
        if text == "ping" { return device.hear("pong") }
        guard case .object(var message)? = try? JSONDecoder().decode(RoomJSON.self, from: Data(text.utf8)), let type = message["type"]?.string else {
            return fail("a message the service can't read: \(text)")
        }
        switch type {
        case "hello":
            if device.id == 0 || message["key"]?.string != "key\(device.id)" {
                device.id = next
                next += 1
                people.append((device.id, message["name"]?.string ?? ""))
            }
            device.listens = message["listens"]?.bool ?? true
            var room = who
            room["code"] = .string("ABC234")
            room["now"] = now
            room["queue"] = .array(queue)
            device.hear(object("welcome", ["v": .number(1), "you": .number(Double(device.id)), "key": .string("key\(device.id)"),
                                           "time": .number(serverTime), "room": .object(room)]))
            tell(object("people", who), except: device)
        case "time": device.hear(object("time", ["id": message["id"] ?? .null, "time": .number(serverTime)]))
        case "now":
            check(device.id == host, "only the holder says what plays")
            if let songs = message["queue"]?.array { queue = songs }
            message["rev"] = .number(1)
            message["videoId"] = queue[Int(message["index"]!.number!)]["videoId"]
            announced += 1
            tell(object("now", message), except: device)
            message["queue"] = nil
            message["type"] = nil
            now = .object(message)
        case "ask":
            guard open || device.id == host else { return device.hear(#"{"type":"error","code":"not_open"}"#) }
            message["by"] = .number(Double(device.id))
            devices.first { $0.id == host }?.hear(object("ask", message))
        case "listens":
            device.listens = message["listens"]!.bool!
            tell(object("people", who))
        case "settings":
            open = message["open"]!.bool!
            tell(object("people", who))
        case "leave":
            people.removeAll { $0.id == device.id }
            device.id = 0
            // (The first who came in, but one whose device plays before a silent one.)
            if !people.contains(where: { $0.id == host }), let heir = people.first(where: { !isSilent($0.id) }) ?? people.first { host = heir.id }
            tell(object("people", who))
        default: break
        }
    }
}

/// Everyone sees the same queue: `expected`, when it's said.
@MainActor
func samePage(_ world: World, _ expected: String? = nil, line: Int = #line) {
    let pages = world.devices.filter(\.connected).map(\.page)
    check(Set(pages).count == 1, "line \(line): not the same for everyone: \(pages)")
    if let expected { check(pages.first == expected, "line \(line): \(pages.first ?? "") instead of \(expected)") }
}

/// How far apart two devices are heard, in seconds.
@MainActor
func drift(_ a: Device, _ b: Device) -> Double {
    a.player.index == b.player.index ? abs(a.player.position - b.player.position)
        : abs(Double(a.player.index - b.player.index) * 60 + a.player.position - b.player.position)
}

/// A room of two, the holder already playing the third of five songs.
@MainActor
func aRoom(guestDelay: Double = 0.08, guestLoads: Double = 0.4) -> (World, Device, Device) {
    let world = World()
    let anna = world.device("Anna", delay: 0.03, offset: 100)
    let bruno = world.device("Bruno", delay: guestDelay, offset: 9000, loadTakes: guestLoads)
    anna.player.tracks = songs(5)
    anna.player.index = 2
    anna.player.position = 20
    anna.player.playing = true
    anna.enter(key: "key0")
    world.run(2)
    bruno.enter()
    world.run(12)
    return (world, anna, bruno)
}
