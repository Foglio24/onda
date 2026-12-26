import Foundation

/// The real connection (`Room`) against a local copy of the account service: opening, joining, following, leaving,
/// and every way a room says no.
@MainActor
func liveCases(_ address: URL) async {
    /// Waits for something to be so, for as long as a slow machine may need.
    func eventually(_ what: String, _ seconds: Double = 15, _ condition: @MainActor () -> Bool) async {
        let end = ContinuousClock.now.advanced(by: .seconds(seconds))
        while !condition(), .now < end { try? await Task.sleep(for: .milliseconds(20)) }
        if condition() { print("ok   live: \(what)") } else { fail("live: \(what)") }
    }
    /// The players run in real time.
    var players: [FakePlayer] = []
    let clock = Task { @MainActor in
        var last = ContinuousClock.now
        while !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(5))
            let now = ContinuousClock.now, passed = last.duration(to: now).components
            last = now
            for player in players { player.advance(Double(passed.seconds) + Double(passed.attoseconds) / 1e18) }
        }
    }
    defer { clock.cancel() }
    func device() -> (room: Room, player: FakePlayer) {
        let player = FakePlayer(loadTakes: 0.1)
        players.append(player)
        return (Room(origin: address, output: player), player)
    }

    let anna = device(), bruno = device(), carla = device()
    anna.player.tracks = songs(5)
    anna.player.index = 2
    anna.player.position = 20
    anna.player.playing = true
    anna.room.open(name: "Anna")
    check(anna.room.state.entering, "live: on the way in at once")
    await eventually("a room opens") { anna.room.state.info?.connected == true }
    guard let code = anna.room.info?.code else { return fail("live: no room") }
    check(anna.room.info?.holds == true && RoomMessages.code(in: anna.room.link(to: code).absoluteString) == nil, "live: a local link isn't the service's")

    let glimpse = try? await bruno.room.look(at: code)
    check(glimpse == RoomGlimpse(people: 1, host: "Anna", isFull: false), "live: before joining: \(String(describing: glimpse))")
    let nothing = try? await bruno.room.look(at: "ZZZZZZ")
    check(nothing == .some(nil), "live: no such room: \(String(describing: nothing))")
    bruno.room.join(code, name: "Bruno")
    await eventually("the guest hears the same moment") {
        bruno.player.playing && bruno.player.index == anna.player.index && abs(bruno.player.position - anna.player.position) <= 0.1
    }
    try? await Task.sleep(for: .seconds(2))
    check(abs(bruno.player.position - anna.player.position) <= 0.1, "live: still together: \(bruno.player.position - anna.player.position)")
    check(bruno.player.tracks.map(\.videoId) == anna.player.tracks.map(\.videoId), "live: the same queue")

    check(bruno.room.ask(.next), "live: asked")
    await eventually("a guest's button moves everyone") { anna.player.index == 3 && bruno.player.index == 3 }
    _ = bruno.room.ask(.pause)
    await eventually("and stops everyone") { !anna.player.playing && !bruno.player.playing }

    // What is sent just before the connection closes arrives.
    anna.room.leave()
    check(anna.room.state.end == .left && !anna.player.inRoom, "live: out at once")
    await eventually("the holder leaves, the guest takes over", 4) { bruno.room.info?.holds == true && bruno.room.info?.people.count == 1 }

    // Every way a room says no is told apart.
    carla.room.join("ZZZZZZ", name: "Carla")
    await eventually("a room that isn't there") { carla.room.state.end == .notFound }
    carla.room.forget()
    check(carla.room.state == RoomState(), "live: read and forgotten")
    carla.room.join(code, name: "Carla")
    await eventually("another guest") { carla.room.info?.connected == true }
    bruno.room.close()
    await eventually("closed for everyone") { carla.room.state.end == .closed && !carla.player.inRoom }

    let nobody = Room(origin: URL(string: "http://127.0.0.1:9")!, output: FakePlayer())
    nobody.join(code, name: "Dario")
    await eventually("no answer") { nobody.state.end == .offline }
    nobody.open(name: "Dario")
    await eventually("no answer to opening one") { nobody.state.end == .offline }
}
