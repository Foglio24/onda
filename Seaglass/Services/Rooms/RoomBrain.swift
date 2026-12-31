import Foundation

/// The app's player as a room sees it.
struct RoomPlayback {
    var tracks: [Track] = []
    /// Another number whenever `tracks` aren't the same songs as before.
    var revision = 0
    var index = 0
    var position = 0.0
    /// Whether it means to play, and whether it can right now (not loading, not waiting for the network).
    var playing = false
    var ready = false
    /// The playing song's own length, once known.
    var duration: Double?
    /// The song can't be played here.
    var failed = false

    var current: Track? { tracks.indices.contains(index) ? tracks[index] : nil }
}

/// What a room does with the app's player.
@MainActor
protocol RoomOutput: AnyObject {
    /// Asked for a few times a second.
    func roomLook() -> RoomPlayback
    /// Makes `tracks` the queue, with the song at `index` from `position`. When that song is already playing there or
    /// nearly (a second and a half), it goes on untouched and only the queue around it changes.
    func roomLoad(_ tracks: [Track], index: Int, position: Double, playing: Bool)
    /// The music is heard from the holder's device: this one stays silent and loads nothing, and only shows `tracks`, the
    /// song at `index` and where it is. Told a few times a second, until `roomLoad` or `roomLeft`.
    func roomShow(_ tracks: [Track], index: Int, position: Double, playing: Bool)
    func roomSeek(to position: Double)
    func roomSetPlaying(_ playing: Bool)
    /// Does what someone asked, on the player of who holds the room.
    func roomPerform(_ ask: RoomAsk)
    /// While following a room, this player does not choose transitions, repeat or tempo.
    func roomEntered()
    /// The holder's player may use their chosen transitions while it drives the room.
    func roomHostPlayback(allowed: Bool)
    func roomLeft()
}

extension RoomOutput {
    func roomHostPlayback(allowed: Bool) {}
}

/// The connection to the room, which answers through `RoomBrain.opened`, `heard` and `closed`.
@MainActor
protocol RoomWire: AnyObject {
    func connect(to code: String)
    func send(_ text: String)
    /// Closes the connection, or stops trying: nothing more is heard from it.
    func drop()
}

/// Why a room ended here.
enum RoomEnd: Equatable {
    case left, closed, expired, lost, elsewhere, full, update, notFound, busy, unavailable, offline
}

struct RoomInfo: Equatable {
    var code: String
    var me: Int
    var host: Int
    /// Everyone may choose the music, not only who holds the room.
    var open: Bool
    var people: [RoomPerson]
    var connected: Bool
    /// Stopped only here: a phone call, or a pause where only the holder chooses.
    var pausedForMe: Bool
    /// The holder is playing a file of the device's own, which the others can't have.
    var onlyHere: Bool
    /// The room's queue and which song of it plays: the same on every device, also when the holder's own is longer.
    /// What's pressed on it goes through `RoomBrain.choose`.
    var queue: [Track] = []
    var index = 0
    /// Who added each song of `queue` (a `RoomPerson.id`); nil when nobody in particular did.
    var by: [Int?] = []
    /// False: the music is heard from the holder's device, and this one is silent (see `RoomBrain.setListens`).
    var listens = true

    var holds: Bool { me == host }
    var mayChoose: Bool { holds || open }
    var hostName: String { people.first { $0.id == host }?.name ?? "" }
}

/// "Ascolta insieme": everything a room does on this device, with no threads and no clock of its own. Its owner
/// calls it on the main actor: when the connection says something, and `tick` a few times a second. One person holds
/// the room: their player is the truth and this says where it is (`announce`). Everyone else's follows (`follow`):
/// they have the same queue, so songs go on by themselves, and only what goes wrong is put right (`RoomSync`).
///
/// `here` is the device's steady clock, in seconds.
@MainActor
final class RoomBrain {
    /// The holder's place is told again when it strays this far from what was said (it had to load)…
    private static let stray = 0.15
    /// …and also when it's off by less, for this many readings in a row: the others follow what was said.
    private static let slight = 0.025
    private static let readings = 4
    /// Between two announcements: the service refuses more than 4 messages a second.
    private static let pace = 0.3
    /// A stop for the network shorter than this isn't told as a pause.
    private static let stall = 0.4
    /// At a song's end two players change song within this of each other, each on its own.
    private static let boundary = 1.5
    private static let ping = 30.0
    private static let silence = 45.0
    private static let helloWait = 15.0
    private static let timeEvery = 60.0
    private static let givesUp = 600.0
    private static let waits = [1.0, 2, 4, 8, 16, 30]

    private let output: RoomOutput
    private let wire: RoomWire

    /// The room as the screens show it; nil outside one, and until it lets this device in.
    private(set) var info: RoomInfo?
    /// Why the last room ended; nil while in one, or entering it.
    private(set) var end: RoomEnd?
    var entering: Bool { code != nil && info == nil }
    /// In a room or on the way in: `tick` has something to do.
    var active: Bool { code != nil }
    /// Whether anyone is looking at the app: a device that only shows the music has little to do otherwise.
    var isInFront = true
    /// Nothing moves: the room is paused, and connected.
    var resting: Bool { info?.connected == true && (pausedForMe || !listens && !isInFront || now?.playing != true && !output.roomLook().playing) }
    /// Something the service refused (`host_away`, `not_open`…), for a notice.
    var onRefused: ((String) -> Void)?

    private var code: String?
    private var name = ""
    private var key: String?
    private var clock = RoomClock()
    private var sync = RoomSync()

    // The connection.
    private var linked = false
    private var trying = false
    private var retryAt = 0.0
    private var attempts = 0
    private var lostAt = 0.0
    private var heardAt = 0.0
    private var pingAt = 0.0
    private var timeAt = 0.0
    private var timeID = 0
    private var questions = 0
    private var helloAt = 0.0
    private var lastHere = 0.0

    // What the room plays: told by the holder, who is this device or another.
    private var now: RoomNow? { didSet { nowRevision += 1 } }
    private var nowRevision = 0
    private var queue: [Track] = [] { didSet { queueRevision += 1 } }
    private var queueRevision = 0
    private var queueBy: [Int?] = []

    // Following.
    /// The queue the player was given (its `queueRevision`).
    private var given: Int?
    private var givenAt = -Double.infinity
    /// The song it was last seen at.
    private var followed: Int?
    /// The `now` (its `nowRevision`) this player was last brought to while paused.
    private var pausedAt: Int?
    /// A pause asked of the holder is heard here at once: until this moment the room's "playing" is old news.
    private var hushedUntil = 0.0
    private var lastAsk: RoomAsk?
    private var allowsHostPlayback = false
    private var pausedForMe = false
    /// Where the room was when the music stopped only here.
    private var leftAt: RoomNow?
    /// The music is heard here too, and not only from the holder's device.
    private var listens = true

    // Holding.
    /// The holder was away from their own room (a phone call) and gets back to it as a guest would.
    private var returning = false
    /// The player's queue the room was told about.
    private var told: (tracks: [Track], revision: Int)?
    private var toldBy: [Int?] = []
    /// `told` has changed since the room was last given it.
    private var unsaid = false
    /// Songs on their way into the holder's queue, and who asked for them.
    private var asked: [(videoID: String?, by: Int)] = []
    /// Since when another queue is on its way in place of this one.
    private var startingAt: Double?
    /// Places, in the holder's queue, of the songs the others can have, and which of those the room was given.
    private var shared: [Int] = []
    private var window = 0..<0
    private var saidAt = -Double.infinity
    private var stalledAt: Double?
    private var slightly = 0

    init(output: RoomOutput, wire: RoomWire) {
        self.output = output
        self.wire = wire
    }

    // MARK: In and out

    /// Goes into the room of `code`; `key` is the one its opener got with it. Without `listens` the music stays on the
    /// holder's device: next to it, this one would only double it.
    func enter(_ code: String, name: String, key: String?, here: Double, listens: Bool = true) {
        if self.code != nil { finish(.left) }
        self.code = code
        self.name = name
        self.key = key
        self.listens = listens
        end = nil
        lostAt = here
        connect(here)
    }

    func leave(here: Double) {
        guard code != nil else { return }
        lastHere = here
        wire.send(RoomMessages.leave())
        finish(.left)
    }

    /// Ends the room for everyone (only who holds it can).
    func close(here: Double) {
        guard info?.holds == true else { return leave(here: here) }
        wire.send(RoomMessages.close())
        finish(.left)
    }

    func setOpen(_ open: Bool) {
        guard info?.holds == true else { return }
        info?.open = open
        wire.send(RoomMessages.settings(open: open))
    }

    private func finish(_ why: RoomEnd) {
        let inside = info != nil
        wire.drop()
        code = nil
        key = nil
        info = nil
        end = why
        linked = false
        trying = false
        attempts = 0
        clock.clear()
        now = nil
        queue = []
        queueBy = []
        given = nil
        followed = nil
        pausedAt = nil
        hushedUntil = 0
        lastAsk = nil
        pausedForMe = false
        listens = true
        returning = false
        told = nil
        toldBy = []
        unsaid = false
        asked = []
        startingAt = nil
        shared = []
        window = 0..<0
        saidAt = -.infinity
        stalledAt = nil
        slightly = 0
        allowsHostPlayback = false
        if inside { output.roomLeft() }
    }

    // MARK: The connection

    private func connect(_ here: Double) {
        guard let code else { return }
        trying = true
        helloAt = here
        wire.connect(to: code)
    }

    func opened(here: Double) {
        guard trying else { return }
        helloAt = here
        heardAt = here
        // The welcome carries the time: the first measure of the clock.
        clock.sent(0, here: here)
        wire.send(RoomMessages.hello(name: name, key: key, listens: listens))
    }

    /// The connection ended, with the socket's `closing` code or the answer's `status` when it never opened.
    func closed(_ closing: Int?, status: Int?, here: Double) {
        guard code != nil, trying else { return }
        let inside = info != nil, why: RoomEnd?
        switch (closing, status) {
        case (4000, _): why = .closed
        case (4005, _): why = .elsewhere
        case (4009, _): why = .full
        case (4010, _): why = .update
        case (_, 404): why = inside ? .expired : .notFound
        case _ where inside: why = nil
        case (_, 429): why = .busy
        case (_, .some): why = .unavailable
        default: why = .offline
        }
        if let why { return finish(why) }
        if linked {
            lostAt = here
            attempts = 0
        }
        linked = false
        trying = false
        info?.connected = false
        updateHostPlayback()
        retryAt = here + Self.waits[min(attempts, Self.waits.count - 1)]
        attempts += 1
        if givesUp(here) { finish(.lost) }
    }

    /// (A device that slept through all that time tries again before giving up.)
    private func givesUp(_ here: Double) -> Bool { here - lostAt >= Self.givesUp && attempts > 3 }

    private func keepConnection(_ here: Double) {
        guard trying else {
            if givesUp(here) { return finish(.lost) }
            if here >= retryAt { connect(here) }
            return
        }
        guard linked else {
            if here - helloAt >= Self.helloWait {
                wire.drop()
                closed(nil, status: nil, here: here)
            }
            return
        }
        if here - heardAt >= Self.silence {
            wire.drop()
            return closed(1006, status: nil, here: here)
        }
        if here >= pingAt {
            pingAt = here + Self.ping
            wire.send("ping")
        }
        if here >= timeAt {
            // A handful on arriving, one at each tick, then one a minute.
            questions += 1
            timeAt = questions < 6 ? here : here + Self.timeEvery
            timeID += 1
            clock.sent(timeID, here: here)
            wire.send(RoomMessages.time(id: timeID))
        }
    }

    func heard(_ text: String, here: Double) {
        guard code != nil else { return }
        lastHere = here
        heardAt = here
        switch RoomMessages.read(text) {
        case nil: return
        case .welcome(let message)?: welcome(message, here)
        case .time(let id, let time)?: clock.received(id, serviceTime: time, here: here)
        case .people(let message)?: people(message)
        case .now(let told, let songs, let by)?:
            guard info?.holds == false else { return }
            if let songs { receive(songs, by) }
            guard queue.indices.contains(told.index) else { return }
            now = told
            // Wherever the room is said to be, this player goes there at once if it isn't there already.
            sync.loaded()
            hushedUntil = 0
            act(here)
        case .ask(let by, let ask)?:
            guard info?.holds == true else { return }
            serve(ask, by, here)
            act(here)
        case .closed(let reason)?: finish(reason == "expired" ? .expired : .closed)
        case .error(let code)?: refused(code, here)
        }
    }

    private func welcome(_ message: RoomMessage.Welcome, _ here: Double) {
        clock.received(0, serviceTime: message.time, here: here)
        key = message.key
        let first = info == nil
        linked = true
        attempts = 0
        questions = 0
        timeAt = here
        pingAt = here + Self.ping
        now = message.now.flatMap { message.queue.indices.contains($0.index) ? $0 : nil }
        receive(message.queue, message.by)
        info = RoomInfo(code: message.code, me: message.me, host: message.people.host, open: message.people.open,
                        people: message.people.people, connected: true, pausedForMe: pausedForMe, onlyHere: false,
                        queue: queue, index: now?.index ?? 0, by: queueBy, listens: listens)
        if first {
            output.roomEntered()
            // (One's own music stops, whether or not the room's is heard here.)
            if info?.holds == false, now == nil || !listens { output.roomSetPlaying(false) }
        }
        act(here)
    }

    /// The room's queue, as it was said. The same songs as before (only who added them is new) are the same queue: the player keeps them.
    private func receive(_ songs: [Track], _ by: [Int?]) {
        if songs.map(\.videoId) != queue.map(\.videoId) { queue = songs }
        queueBy = songs.indices.map { by.indices.contains($0) ? by[$0] : nil }
    }

    private func people(_ message: RoomMessage.People) {
        guard let room = info else { return }
        info?.host = message.host
        info?.open = message.open
        info?.people = message.people
        if !room.holds, message.host == room.me {
            // From here on this player is the truth, as it is.
            told = nil
            window = 0..<0
            if !listens {
                // The device the music came from is gone. It's here now, stopped where it was: no sound without being asked.
                if let time = clock.now(here: lastHere), let place = place(time, output.roomLook()) {
                    output.roomLoad(queue, index: place.index, position: place.position, playing: false)
                }
                hearHere(true)
            }
        }
        updateHostPlayback()
    }

    private func refused(_ error: String, _ here: Double) {
        // Nobody to stop everyone: at least it stops here.
        if error == "host_away", lastAsk == .pause { pauseForMe(true, here: here) }
        onRefused?(error)
    }

    // MARK: Buttons

    /// What this person wants of the music. False when it can't be asked for: only the holder chooses, or the
    /// connection is lost. A pause always works: for everyone, or else only here.
    func ask(_ ask: RoomAsk) -> Bool {
        guard let room = info else { return false }
        if ask == .play, pausedForMe {
            pauseForMe(false, here: lastHere)
            if now?.playing != false { return true }
        }
        if room.holds {
            // (On the phone, their own buttons move the room as a guest's do.)
            if pausedForMe || returning {
                if let theirs = theirs(ask) { serve(theirs, room.me, lastHere) }
            } else {
                switch ask {
                case .add, .playNext: serve(ask, room.me, lastHere)
                default: output.roomPerform(ask)
                }
            }
            return true
        }
        guard room.open, room.connected else {
            if ask == .pause { pauseForMe(true, here: lastHere) }
            return ask == .pause
        }
        guard let text = RoomMessages.ask(ask) else { return false }
        wire.send(text)
        lastAsk = ask
        if ask == .pause {
            hushedUntil = lastHere + 2
            output.roomSetPlaying(false)
        }
        return true
    }

    /// What was pressed on the room's own queue (`RoomInfo.queue`), whose places are the same for everyone: see `ask`.
    func choose(_ ask: RoomAsk) -> Bool {
        guard let room = info else { return false }
        guard room.holds else { return self.ask(ask) }
        serve(ask, room.me, lastHere)
        act(lastHere)
        return true
    }

    /// The holder starts other music here: from now on this player is the truth again, whatever the room was at.
    func takeOver() {
        guard info?.holds == true else { return }
        pausedForMe = false
        returning = false
        startsOver()
        info?.pausedForMe = false
        updateHostPlayback()
    }

    private func startsOver() {
        asked = []
        startingAt = lastHere
    }

    /// Stops the music only here, or gets it back to where the room is: a phone call, headphones pulled out.
    func pauseForMe(_ paused: Bool, here: Double) {
        // (Silent, there's nothing to stop.)
        guard let room = info, pausedForMe != paused, listens else { return }
        lastHere = here
        pausedForMe = paused
        info?.pausedForMe = paused
        let alone = room.holds && !room.people.contains { $0.here && $0.id != room.me }
        if paused {
            updateHostPlayback()
            leftAt = now
            output.roomSetPlaying(false)
        } else if alone, let now, now.playing, now == leftAt {
            // Nobody went on meanwhile: the music starts again from where it was, not from where it would be by now.
            given = nil
            returning = false
            output.roomSetPlaying(true)
            act(here)
        } else {
            given = nil
            returning = room.holds && now?.playing == true
            // Back to the room as it is: paused meanwhile, it stays paused, even if this player went on by itself.
            if room.holds, now?.playing == false { output.roomSetPlaying(false) }
            act(here)
        }
    }

    /// Whether the music is heard here too, or only from the holder's device (the holder's own always plays).
    func setListens(_ listens: Bool, here: Double) {
        guard let room = info, !room.holds, self.listens != listens else { return }
        lastHere = here
        pausedForMe = false
        info?.pausedForMe = false
        given = nil
        if !listens { output.roomSetPlaying(false) }
        hearHere(listens)
        act(here)
    }

    private func hearHere(_ listens: Bool) {
        self.listens = listens
        info?.listens = listens
        wire.send(RoomMessages.listens(listens))
    }

    // MARK: A few times a second

    func tick(here: Double) {
        guard code != nil else { return }
        lastHere = here
        keepConnection(here)
        act(here)
    }

    private func updateHostPlayback() {
        let allowed = info?.holds == true && info?.connected == true && !pausedForMe && !returning
        guard allowed != allowsHostPlayback else { return }
        allowsHostPlayback = allowed
        output.roomHostPlayback(allowed: allowed)
    }

    private func act(_ here: Double) {
        guard let room = info else { return }
        updateHostPlayback()
        if !pausedForMe { if room.holds, !returning { announce(here) } else if listens { follow(here) } else { mirror(here) } }
        show(here)
    }

    /// What is heard from the holder's device, shown here.
    private func mirror(_ here: Double) {
        guard let now, let time = clock.now(here: here), let place = place(time, output.roomLook()), queue.indices.contains(place.index) else { return }
        output.roomShow(queue, index: place.index, position: min(place.position, queue[place.index].duration ?? place.position), playing: now.playing)
    }

    /// The queue as the screens show it, with the song everyone is at: also for who is away from it for a while.
    private func show(_ here: Double) {
        guard var room = info else { return }
        let announces = room.holds && !pausedForMe && !returning
        room.index = (announces ? nil : clock.now(here: here).flatMap { place($0, output.roomLook())?.index }) ?? now?.index ?? 0
        room.queue = queue
        room.by = queueBy
        if room != info { info = room }
    }

    // MARK: Following

    private struct Place {
        var index: Int
        var position: Double
        var guessed: Bool
    }

    /// Where the room is now. Past a song's end it's in the next one, as the players go on by themselves:
    /// roughly, because lengths are the catalogue's (`Place.guessed`), until the holder says so.
    private func place(_ time: Double, _ look: RoomPlayback) -> Place? {
        guard let now else { return nil }
        var index = now.index, position = at(now, time)
        while now.playing, index < queue.count - 1, let length = length(index, look), position >= length {
            position -= length
            index += 1
        }
        return Place(index: index, position: position, guessed: index != now.index)
    }

    /// The service's time as it is believed here, in milliseconds: Tools/RoomScene measures how right that is.
    func serviceTime(here: Double) -> Double? { clock.now(here: here) }

    /// Where in its song `now` is at `time`.
    private func at(_ now: RoomNow, _ time: Double) -> Double { now.position + (now.playing ? max(0, time - now.at) / 1000 : 0) }

    private func length(_ index: Int, _ look: RoomPlayback) -> Double? {
        if look.index == mine(index), let length = look.duration { return length }
        return queue.indices.contains(index) ? queue[index].duration : nil
    }

    /// The place, in this player's queue, of the room's song at `index` (the same, except for a holder with more songs).
    private func mine(_ index: Int) -> Int {
        guard info?.holds == true, shared.indices.contains(window.lowerBound + index) else { return index }
        return shared[window.lowerBound + index]
    }

    private func follow(_ here: Double) {
        guard let now, let time = clock.now(here: here), here >= hushedUntil else { return }
        let look = output.roomLook()
        guard let place = place(time, look), queue.indices.contains(place.index) else { return }
        let index = mine(place.index), length = length(place.index, look)
        let tracks: [Track]
        if info?.holds == true {
            guard let told else { return }
            tracks = told.tracks
        } else {
            tracks = queue
        }
        guard tracks.indices.contains(index) else { return }
        let there = look.index == index && look.current?.videoId == queue[place.index].videoId
        if given != queueRevision {
            return give(tracks, index, place.position, now.playing, here, untouched: there && abs(look.position - place.position) < Self.boundary)
        }
        guard there else {
            let left = (look.duration ?? .greatestFiniteMagnitude) - look.position
            let lastMoments = look.index == index - 1 && look.playing && left < Self.boundary && place.position < Self.boundary
            let firstMoments = look.index == index + 1 && look.position < 2 * Self.boundary && place.position > (length ?? .infinity) - Self.boundary
            if !lastMoments, !firstMoments, here - givenAt >= 1 { give(tracks, index, place.position, now.playing, here, untouched: false) }
            return
        }
        if followed != look.index {
            // It went on to this song by itself: it starts when it can, a little after or before the others'.
            followed = look.index
            sync.loaded()
        }
        // The queue's end, or a song this device can't play: silent here until the room goes on.
        if look.failed { return }
        if now.playing, let length, place.position >= length - 0.5 { return }
        guard now.playing else {
            if look.playing { output.roomSetPlaying(false) }
            // Where the holder stopped, to start from there together.
            if pausedAt != nowRevision, look.ready {
                pausedAt = nowRevision
                if abs(look.position - place.position) > 0.03 { output.roomSeek(to: place.position) }
            }
            return
        }
        guard look.playing else {
            output.roomSetPlaying(true)
            sync.loaded()
            return
        }
        // Songs went by and the holder hasn't said so yet: a length of the catalogue's is right to a second or two.
        if place.guessed, !returning, look.ready, abs(look.position - place.position) < 2 { return }
        if let jump = sync.step(here: here, expected: place.position, actual: look.ready ? look.position : nil) {
            if jump < (length ?? .infinity) - 0.5 { output.roomSeek(to: jump) }
        } else if returning, look.ready, abs(look.position - place.position) <= RoomSync.near {
            returning = false
            updateHostPlayback()
        }
    }

    private func give(_ tracks: [Track], _ index: Int, _ position: Double, _ playing: Bool, _ here: Double, untouched: Bool) {
        given = queueRevision
        givenAt = here
        if !untouched { sync.loaded() }
        output.roomLoad(tracks, index: index, position: position, playing: playing)
        followed = index
    }

    // MARK: Holding

    /// The holder's queue as it is now: which of its songs the others can have, and who added each.
    private func learn(_ look: RoomPlayback, _ here: Double) {
        guard look.revision != told?.revision else {
            // (The same music started again: nothing new is coming.)
            if let since = startingAt, here - since > 2 { startingAt = nil }
            return
        }
        toldBy = startingAt != nil ? Array(repeating: nil, count: look.tracks.count)
            : RoomQueue.whose(told?.tracks ?? queue, by: told != nil ? toldBy : queueBy, now: look.tracks, asked: &asked)
        startingAt = nil
        told = (look.tracks, look.revision)
        shared = look.tracks.indices.filter { RoomMessages.isSong(look.tracks[$0]) }
        unsaid = true
    }

    /// The songs the room gets, around the one at `at` of `shared`.
    private func part(_ at: Int) -> [Track] {
        guard let told else { return [] }
        let all = shared.map { told.tracks[$0] }
        window = RoomQueue.around(all, index: at)
        return Array(all[window])
    }

    private var partBy: [Int?] { window.map { toldBy[shared[$0]] } }

    /// Does what the person `by` asked, in the room's places: here, or, with the holder on the phone, for the others only.
    private func serve(_ ask: RoomAsk, _ by: Int, _ here: Double) {
        switch ask {
        case .add(let tracks), .playNext(let tracks): asked += tracks.map { ($0.videoId, by) }
        case .start: startsOver()
        default: break
        }
        if pausedForMe || returning { performAway(ask, here) } else if let own = own(ask, here) { output.roomPerform(own) }
    }

    /// The first of the shared songs at `index` of the holder's queue or after it.
    private func shared(from index: Int) -> Int { shared.firstIndex { $0 >= index } ?? shared.count }

    /// Says what plays here when it isn't what the room was told: another song, a pause, a jump, another queue.
    private func announce(_ here: Double) {
        guard let time = clock.now(here: here), info?.connected == true, here - saidAt >= Self.pace else { return }
        let look = output.roomLook(), said = now
        learn(look, here)
        let at = shared(from: look.index)
        let onlyHere = !look.tracks.isEmpty && (at >= shared.count || shared[at] != look.index)
        if info?.onlyHere != onlyHere { info?.onlyHere = onlyHere }
        guard at < shared.count else {
            // Nothing the others can hear from here on.
            if let said, said.playing {
                say(RoomNow(index: said.index, position: self.at(said, time), playing: false, at: time), nil, here)
            }
            return
        }
        var songs: [Track]?
        if unsaid || !window.contains(at) || at > window.upperBound - 6 && window.upperBound < shared.count {
            let part = part(at)
            if part.map(\.videoId) != queue.map(\.videoId) || partBy != queueBy { songs = part }
            unsaid = false
        }
        let index = at - window.lowerBound
        let position = onlyHere ? 0 : look.position
        let moved = said == nil || songs != nil || index != said?.index
        let strayed = said.map { abs(position - self.at($0, time)) } ?? 0
        let sounds = look.playing && look.ready && !onlyHere
        if look.playing, !look.ready, !moved, strayed < Self.boundary {
            // Waiting for the network: a moment isn't worth stopping everyone.
            let since = stalledAt ?? here
            stalledAt = since
            if here - since < Self.stall { return }
        } else {
            stalledAt = nil
        }
        slightly = strayed > Self.slight ? slightly + 1 : 0
        if moved || sounds != said?.playing || strayed > Self.stray || slightly >= Self.readings {
            say(RoomNow(index: index, position: position, playing: sounds, at: time), songs, here)
        }
    }

    private func say(_ now: RoomNow, _ songs: [Track]?, _ here: Double) {
        self.now = now
        if let songs { receive(songs, partBy) }
        saidAt = here
        slightly = 0
        wire.send(RoomMessages.now(now, queue: songs, by: queueBy))
    }

    /// A guest's request in this player's terms: the song is found again by its ID, as near as it was. Nil when it's gone.
    private func own(_ ask: RoomAsk, _ here: Double) -> RoomAsk? {
        let look = output.roomLook()
        learn(look, here)
        func place(_ index: Int, _ videoID: String) -> Int? {
            let near = mine(index)
            return told?.tracks.indices.filter { told?.tracks[$0].videoId == videoID }.min { abs($0 - near) < abs($1 - near) }
        }
        switch ask {
        case .jump(let index, let videoID): return place(index, videoID).map { .jump(index: $0, videoID: videoID) }
        case .remove(let index, let videoID): return place(index, videoID).map { .remove(index: $0, videoID: videoID) }
        case .move(let from, let to, let videoID): return place(from, videoID).map { .move(from: $0, to: mine(to), videoID: videoID) }
        case .playNext(let tracks), .add(let tracks):
            guard !look.tracks.isEmpty else { return .start(tracks, index: 0) }
            var at = look.index + 1
            if case .add = ask {
                // After those added before it and ahead of the rest: not at the end of an album, where nobody would see it.
                while at < look.tracks.count, toldBy[at] != nil { at += 1 }
            }
            return .insert(tracks, at: at)
        default: return ask
        }
    }

    /// The holder's own request, in the terms of the queue the room was given; nil for a song the room doesn't have.
    private func theirs(_ ask: RoomAsk) -> RoomAsk? {
        func place(_ index: Int) -> Int? {
            shared.firstIndex(of: index).map { $0 - window.lowerBound }.flatMap { queue.indices.contains($0) ? $0 : nil }
        }
        switch ask {
        case .jump(let index, let videoID): return place(index).map { .jump(index: $0, videoID: videoID) }
        case .remove(let index, let videoID): return place(index).map { .remove(index: $0, videoID: videoID) }
        case .move(let from, let to, let videoID):
            guard let from = place(from), let to = place(to) else { return nil }
            return .move(from: from, to: to, videoID: videoID)
        default: return ask
        }
    }

    /// A guest's request while the holder is on the phone: the room moves, and this player stays silent.
    private func performAway(_ ask: RoomAsk, _ here: Double) {
        guard let time = clock.now(here: here), let said = now else { return }
        let look = output.roomLook()
        guard let place = place(time, look), queue.indices.contains(place.index) else { return }
        func go(_ index: Int, _ position: Double = 0, playing: Bool = true) {
            say(RoomNow(index: min(max(0, index), queue.count - 1), position: position, playing: playing, at: time), nil, here)
        }
        switch ask {
        case .play: go(place.index, place.position)
        case .pause: go(place.index, place.position, playing: false)
        case .next: if place.index < queue.count - 1 { go(place.index + 1, playing: said.playing) }
        case .previous: go(place.position > 3 ? place.index : place.index - 1, playing: said.playing)
        case .seek(let position): go(place.index, position, playing: said.playing)
        case .jump(let index, let videoID):
            if queue.indices.contains(index), queue[index].videoId == videoID { go(index) }
        default:
            // The queue changes in the player, brought first to the song the room is at.
            let current = mine(place.index), song = queue[place.index]
            if look.index != current {
                guard let told, told.tracks.indices.contains(current) else { return }
                output.roomLoad(told.tracks, index: current, position: place.position, playing: false)
            }
            guard let own = own(ask, here) else { return }
            output.roomPerform(own)
            output.roomSetPlaying(false)
            let after = output.roomLook()
            learn(after, here)
            guard let at = shared.firstIndex(of: after.index) else { return }
            let songs = part(at)
            unsaid = false
            var goesOn = after.current?.videoId == song.videoId
            if case .start = own { goesOn = false }
            say(RoomNow(index: at - window.lowerBound, position: goesOn ? place.position : 0, playing: goesOn ? said.playing : true, at: time),
                songs, here)
        }
    }
}
