import Foundation

/// A radio that writes down what it's told.
@MainActor
private final class MadeUpRadio: NearbyRadio {
    var heard: ((String) -> Void)?
    var changed: (() -> Void)?
    var problem: NearbyProblem?
    var announced: String?
    var listens = false
    var starts = 0
    func announce(_ code: String?) { announced = code }
    func listen(_ on: Bool) {
        if on, !listens { starts += 1 }
        listens = on
    }
}

/// A clock that only `run` moves.
@MainActor
private final class Clock {
    private(set) var now = 1000.0
    private var waiting: [(at: Double, order: Int, go: CheckedContinuation<Void, Never>)] = []
    private var order = 0

    func sleep(_ seconds: Double) async {
        await withCheckedContinuation { go in
            order += 1
            waiting.append((now + seconds, order, go))
        }
    }

    /// Everything that is ready to go goes. (A look passes through other threads: a moment of real time for them.)
    private func settle() async {
        for _ in 0..<3 {
            for _ in 0..<30 { await Task.yield() }
            try? await Task.sleep(for: .milliseconds(1))
        }
    }

    func run(_ seconds: Double) async {
        let end = now + seconds
        await settle()
        while let next = waiting.indices.filter({ waiting[$0].at <= end }).min(by: { (waiting[$0].at, waiting[$0].order) < (waiting[$1].at, waiting[$1].order) }) {
            let due = waiting.remove(at: next)
            let slept = order
            now = max(now, due.at)
            due.go.resume()
            // Whoever woke up sleeps again, or is done: only then does the clock go on.
            for _ in 0..<50 where order == slept { try? await Task.sleep(for: .milliseconds(1)) }
            await settle()
        }
        now = end
    }
}

@MainActor
private final class Around {
    let radio = MadeUpRadio()
    let clock = Clock()
    var asked: [String] = []
    var answer: @MainActor (String) async throws -> RoomGlimpse? = { _ in RoomGlimpse(people: 1, host: "Luca", isFull: false) }
    private(set) lazy var nearby = Nearby(radio: radio, look: { [unowned self] code in
        self.asked.append(code)
        return try await self.answer(code)
    }, now: { [clock] in clock.now }, sleep: { [clock] in await clock.sleep($0) })
    var state: NearbyState { nearby.state }
}

private func glimpse(_ people: Int, _ host: String, full: Bool = false) -> RoomGlimpse { RoomGlimpse(people: people, host: host, isFull: full) }

private func bytes(_ uuid: String) -> Data {
    let id = UUID(uuidString: uuid)!.uuid
    return withUnsafeBytes(of: id) { Data($0) }
}

/// The rooms nearby: what goes on the air, which ones are shown and when they're looked up. The same cases as NearbyCheck.kt.
@MainActor
func nearbyCases() async {
    // MARK: The beacon

    section("the code is the end of the service's UUID") {
        check(RoomBeacon.uuid("ABC234") == bytes("5EA61A55-1157-4E70-8A9C-414243323334"), "written as \(RoomBeacon.uuid("ABC234").map { $0 })")
        check(RoomBeacon.code(uuid: RoomBeacon.uuid("ABC234")) == "ABC234", "not read back")
    }

    section("other services are not rooms") {
        // Heart rate, an iPhone's own, our own bytes with letters no code has (I and 0), lower case.
        for other in ["0000180D-0000-1000-8000-00805F9B34FB", "D0611E78-BBB4-4591-A5F8-487910AE4366", "5EA61A55-1157-4E70-8A9C-494243323334",
                      "5EA61A55-1157-4E70-8A9C-414243303334", "5EA61A55-1157-4E70-8A9C-616263323334", "5EA61A55-1157-4E70-8A9D-414243323334",
                      "5EA61A56-1157-4E70-8A9C-414243323334"] {
            check(RoomBeacon.code(uuid: bytes(other)) == nil, "\(other) read as a room")
        }
        // (A short service, as most are.)
        check(RoomBeacon.code(uuid: Data([0x18, 0x0D])) == nil && RoomBeacon.code(uuid: Data()) == nil, "a short one read as a room")
    }

    section("Windows says it in manufacturer data") {
        func said(_ text: String, company: [UInt8] = [0xFF, 0xFF]) -> String? { RoomBeacon.code(manufacturer: Data(company + Array(text.utf8))) }
        check(said("SGR1ZX9K2M") == "ZX9K2M", "not read")
        // Part of a longer piece of data, as the system may hand it over.
        check(RoomBeacon.code(manufacturer: (Data([1, 2]) + Data([0xFF, 0xFF]) + Data("SGR1ZX9K2M".utf8)).dropFirst(2)) == "ZX9K2M", "not read in a slice")
        for other in ["", "SGR1", "SGR1ZX9K2", "SGR1ZX9K2MM", "SGR2ZX9K2M", "SGR1ZX9K2o", "SGR1\0\0\0\0\0\0"] {
            check(said(other) == nil, "\(other) read as a room")
        }
        check(said("SGR1ZX9K2M", company: [0x4C, 0x00]) == nil, "Apple's data read as a room")
    }

    // MARK: Which rooms

    section("a room is shown once the service says whose it is") {
        var rooms = NearbyRooms()
        rooms.heard("ABC234", 0)
        check(rooms.shown(0, own: nil).isEmpty, "shown before")
        check(rooms.due(0, watching: false) == ["ABC234"], "not asked")
        // Asked once, however often it's heard.
        rooms.heard("ABC234", 0.2)
        check(rooms.due(0.2, watching: false).isEmpty, "asked twice")
        rooms.answered("ABC234", glimpse(2, "Luca"), 0.4)
        check(rooms.shown(0.4, own: nil) == [NearbyRoom(code: "ABC234", host: "Luca", people: 2)], "not shown")
    }

    section("a room no longer heard goes away") {
        var rooms = NearbyRooms()
        rooms.heard("ABC234", 0)
        _ = rooms.due(0, watching: false)
        rooms.answered("ABC234", glimpse(1, "Luca"), 0.5)
        rooms.heard("ABC234", 20)
        check(rooms.shown(49, own: nil).count == 1, "gone too soon")
        check(rooms.shown(50.5, own: nil).isEmpty && rooms.isEmpty(50.5), "still there")
    }

    section("no room, a full one and one's own are not shown") {
        var rooms = NearbyRooms()
        for code in ["AAAAAA", "BBBBBB", "CCCCCC"] { rooms.heard(code, 0) }
        check(rooms.due(0, watching: false).count == 3, "not all asked")
        rooms.answered("AAAAAA", nil, 0.1)
        rooms.answered("BBBBBB", glimpse(20, "Anna", full: true), 0.1)
        rooms.answered("CCCCCC", glimpse(3, "Io"), 0.1)
        check(rooms.shown(0.2, own: nil).map(\.host) == ["Io"], "\(rooms.shown(0.2, own: nil))")
        check(rooms.shown(0.2, own: "CCCCCC").isEmpty, "one's own")
    }

    section("\"Non ora\" is remembered") {
        var rooms = NearbyRooms()
        rooms.heard("ABC234", 0)
        _ = rooms.due(0, watching: false)
        rooms.answered("ABC234", glimpse(1, "Luca"), 0.1)
        rooms.dismiss("ABC234")
        check(rooms.shown(0.2, own: nil).isEmpty, "still offered")
        // Also when it went and came back; the page's list still has it.
        rooms.heard("ABC234", 100)
        _ = rooms.due(100, watching: false)
        rooms.answered("ABC234", glimpse(1, "Luca"), 100.1)
        check(rooms.shown(100.2, own: nil).isEmpty, "offered again")
        check(rooms.shown(100.2, own: nil, all: true).map(\.host) == ["Luca"], "not in the list")
    }

    section("only the page asks again") {
        var rooms = NearbyRooms()
        rooms.heard("ABC234", 0)
        _ = rooms.due(0, watching: false)
        rooms.answered("ABC234", glimpse(1, "Luca"), 0.1)
        for at in 1...70 { rooms.heard("ABC234", Double(at)) }
        check(rooms.due(70, watching: false).isEmpty, "asked with nobody looking")
        check(rooms.due(70, watching: true) == ["ABC234"], "not asked")
        rooms.answered("ABC234", glimpse(4, "Luca"), 70.1)
        check(rooms.shown(70.2, own: nil).first?.people == 4, "not up to date")
        // The room closed meanwhile.
        for at in 71...140 { rooms.heard("ABC234", Double(at)) }
        _ = rooms.due(140, watching: true)
        rooms.answered("ABC234", nil, 140.1)
        check(rooms.shown(140.2, own: nil).isEmpty, "a closed room")
    }

    section("a look that failed is tried again later") {
        var rooms = NearbyRooms()
        rooms.heard("ABC234", 0)
        _ = rooms.due(0, watching: false)
        rooms.failed("ABC234", 1)
        rooms.heard("ABC234", 5)
        check(rooms.due(5, watching: false).isEmpty, "at once")
        rooms.heard("ABC234", 22)
        check(rooms.due(22, watching: false) == ["ABC234"], "never")
    }

    // Someone who fills the air with made-up codes.
    section("made-up codes neither flood the service nor hide real rooms") {
        var rooms = NearbyRooms()
        let letters = Array("23456789ABCDEFGHJKLMNPQRSTUVWXYZ")
        var asked = 0
        for step in 0..<600 {
            let now = Double(step) / 10
            rooms.heard("AAA\(letters[step % 32])\(letters[step / 32 % 32])A", now)
            for code in rooms.due(now, watching: true) {
                asked += 1
                rooms.answered(code, nil, now)
            }
        }
        check((1...10).contains(asked), "\(asked) questions")
        // The room next door is heard over and over: it gets its turn.
        for step in 0..<700 {
            let now = 60 + Double(step) / 10
            rooms.heard("ABC234", now)
            for code in rooms.due(now, watching: true) { rooms.answered(code, code == "ABC234" ? glimpse(1, "Luca") : nil, now) }
        }
        check(rooms.shown(130, own: nil).map(\.host) == ["Luca"], "the real one isn't there")
    }

    section("five at most") {
        var rooms = NearbyRooms()
        for (at, code) in ["AAAAAA", "BBBBBB", "CCCCCC", "DDDDDD", "EEEEEE", "FFFFFF", "GGGGGG"].enumerated() {
            let now = Double(at) / 10
            rooms.heard(code, now)
            for due in rooms.due(now, watching: false) { rooms.answered(due, glimpse(1, String(due.prefix(1))), now) }
        }
        // The first heard first, and the same ones as long as they're there.
        check(rooms.shown(1, own: nil).map(\.host) == ["A", "B", "C", "D", "E"], "\(rooms.shown(1, own: nil))")
    }

    // MARK: Looking around

    await section("nothing happens with the switch off") {
        let around = Around()
        around.nearby.update(on: false, room: nil)
        around.nearby.glance()
        around.nearby.watch(true)
        await around.clock.run(5)
        check(!around.radio.listens, "listening")
        around.nearby.update(on: false, room: "ABC234", holds: true)
        check(around.radio.announced == nil, "announced")
    }

    await section("opening the app looks around for a few seconds") {
        let around = Around()
        around.nearby.update(on: true, room: nil)
        around.nearby.glance()
        await around.clock.run(1)
        check(around.radio.listens, "not listening")
        around.radio.heard?("ABC234")
        await around.clock.run(1)
        check(around.state.rooms.map(\.host) == ["Luca"], "not shown")
        await around.clock.run(10)
        check(!around.radio.listens, "still listening")
        // The card stays a little, then goes: nobody is listening any more.
        check(around.state.rooms.count == 1, "gone at once")
        await around.clock.run(30)
        check(around.state.rooms.isEmpty && around.asked == ["ABC234"], "still there, or asked \(around.asked)")
    }

    await section("coming back over and over doesn't start looking over and over") {
        let around = Around()
        around.nearby.update(on: true, room: nil)
        for _ in 0..<10 {
            around.nearby.glance()
            await around.clock.run(1)
            around.nearby.away()
            await around.clock.run(1)
        }
        check(around.radio.starts == 1, "\(around.radio.starts) times")
        await around.clock.run(30)
        around.nearby.glance()
        await around.clock.run(1)
        check(around.radio.starts == 2, "not again later")
    }

    await section("the page keeps looking while it is open") {
        let around = Around()
        around.nearby.update(on: true, room: nil)
        around.nearby.watch(true)
        for _ in 0..<120 {
            around.radio.heard?("ABC234")
            await around.clock.run(1)
        }
        check(around.radio.listens && around.state.rooms.count == 1 && around.asked.count == 2, "asked \(around.asked.count) times")
        around.nearby.watch(false)
        await around.clock.run(1)
        check(!around.radio.listens, "still listening")
    }

    await section("whoever holds a room is found, and looks for no other") {
        let around = Around()
        around.nearby.update(on: true, room: nil)
        around.nearby.watch(true)
        await around.clock.run(1)
        around.nearby.update(on: true, room: "ZX9K2M", holds: true)
        await around.clock.run(1)
        check(around.radio.announced == "ZX9K2M" && !around.radio.listens && !around.state.isLooking, "as the holder")
        // A guest isn't the one who invites.
        around.nearby.update(on: true, room: "ZX9K2M")
        check(around.radio.announced == nil && !around.radio.listens, "as a guest")
        around.nearby.update(on: true, room: nil)
        await around.clock.run(1)
        check(around.radio.listens, "out of the room")
    }

    // A room just left is still next door: it's in the page's list, not in one's face.
    await section("the room just left is not offered") {
        let around = Around()
        around.nearby.update(on: true, room: "ABC234")
        around.nearby.update(on: true, room: nil)
        around.nearby.watch(true)
        around.radio.heard?("ABC234")
        around.radio.heard?("ZX9K2M")
        await around.clock.run(1)
        check(around.state.rooms.map(\.code) == ["ABC234", "ZX9K2M"] && around.state.offered?.code == "ZX9K2M", "\(around.state)")
        around.nearby.dismiss("ZX9K2M")
        check(around.state.offered == nil, "still offered")
    }

    await section("turning it off stops everything") {
        let around = Around()
        around.nearby.update(on: true, room: nil)
        around.nearby.watch(true)
        around.radio.heard?("ABC234")
        await around.clock.run(1)
        check(around.state.rooms.count == 1, "nothing shown")
        around.nearby.update(on: false, room: nil)
        check(!around.radio.listens && around.state == NearbyState(), "not at once")
        // What was on its way finds nothing to show itself in.
        around.radio.heard?("ABC234")
        await around.clock.run(5)
        check(around.state == NearbyState(), "later")
    }

    await section("Bluetooth off is said, and tried again when it comes back") {
        let around = Around()
        around.radio.problem = .off
        around.nearby.update(on: true, room: nil)
        around.nearby.watch(true)
        await around.clock.run(1)
        check(around.state.problem == .off && !around.state.isLooking, "not said")
        around.radio.problem = nil
        around.radio.changed?()
        await around.clock.run(1)
        check(around.state.problem == nil && around.state.isLooking && around.radio.listens, "not again")
    }

    await section("an answer that comes late is still the room's") {
        let around = Around()
        around.answer = { [clock = around.clock] _ in
            await clock.sleep(8.5)
            return glimpse(1, "Luca")
        }
        around.nearby.update(on: true, room: nil)
        around.nearby.watch(true)
        around.radio.heard?("ABC234")
        await around.clock.run(8)
        around.radio.heard?("ABC234")
        check(around.state.rooms.isEmpty, "before the answer")
        await around.clock.run(1)
        check(around.state.rooms.map(\.host) == ["Luca"] && around.asked.count == 1, "asked \(around.asked.count) times, \(around.state)")
    }
}
