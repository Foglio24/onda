import Combine
import Foundation

// The rooms nearby ("Dispositivi vicini"): found by the code each says over Bluetooth, and nothing else. Android's and
// Windows' is Nearby.kt, with the same cases in its check.

/// A room's code as Bluetooth carries it. iPhone, iPad, Mac and Android say it as the end of a service UUID (the only
/// thing an iPhone may advertise), Windows as manufacturer data (it may not advertise services); everyone reads both.
enum RoomBeacon {
    /// The ten bytes every room's UUID starts with; the last six are the code's letters.
    private static let service: [UInt8] = [0x5E, 0xA6, 0x1A, 0x55, 0x11, 0x57, 0x4E, 0x70, 0x8A, 0x9C]
    /// Before the letters in the manufacturer data: the company reserved for uses that have none (0xFFFF), and "SGR1".
    private static let mark: [UInt8] = [0xFF, 0xFF] + Array("SGR1".utf8)

    /// The sixteen bytes of the service.
    static func uuid(_ code: String) -> Data { Data(service + Array(code.utf8)) }

    static func code(uuid: Data) -> String? { letters(after: service, in: uuid) }

    /// As the system gives the manufacturer data: the company first.
    static func code(manufacturer data: Data) -> String? { letters(after: mark, in: data) }

    private static func letters(after start: [UInt8], in data: Data) -> String? {
        guard data.count == start.count + RoomMessages.codeLength, data.starts(with: start),
              let text = String(bytes: data.dropFirst(start.count), encoding: .ascii), RoomMessages.code(in: text) == text else { return nil }
        return text
    }
}

/// A room next door: whose it is and how many are in it, as the account service says.
struct NearbyRoom: Equatable, Identifiable {
    let code: String
    let host: String
    let people: Int
    var id: String { code }
}

/// Which of the codes heard are rooms to show, and when to ask the service about them. Times are seconds of any clock.
struct NearbyRooms {
    private struct Heard {
        let code: String
        var last: Double
        var times = 1
        var asked: Double?
        var failed = false
        var room: NearbyRoom?
    }

    private static let shown = 5
    private static let remembered = 30
    /// How long a room no longer heard stays.
    private static let kept = 30.0
    /// Questions to the service in a minute, whatever is on the air.
    private static let looks = 10

    /// In the order they were first heard.
    private var all: [Heard] = []
    private var dismissed: Set<String> = []
    private var looks: [Double] = []

    mutating func heard(_ code: String, _ now: Double) {
        forgetOld(now)
        if let known = all.firstIndex(where: { $0.code == code }) {
            all[known].last = now
            all[known].times += 1
            return
        }
        // Someone filling the air with codes: those heard once make way for the others.
        if all.count >= Self.remembered, let least = all.indices.min(by: { rank(all[$0]) < rank(all[$1]) }) { all.remove(at: least) }
        all.append(Heard(code: code, last: now))
    }

    private func rank(_ heard: Heard) -> (Int, Int, Double) { (heard.room == nil ? 0 : 1, heard.times, heard.last) }

    /// The codes to ask the service about now: each once, and again from time to time only while someone is `watching` the list.
    mutating func due(_ now: Double, watching: Bool) -> [String] {
        forgetOld(now)
        looks.removeAll { now - $0 > 60 }
        let waiting = all.indices.filter { index in
            guard let asked = all[index].asked else { return true }
            return all[index].failed ? now - asked > 20 : watching && now - asked > 60
        }
        let due = waiting.sorted { (all[$1].times, $0) < (all[$0].times, $1) }.prefix(Self.looks - looks.count)
        for index in due {
            all[index].asked = now
            all[index].failed = false
            looks.append(now)
        }
        return due.map { all[$0].code }
    }

    /// What the service said of `code`: nil when there's no such room.
    mutating func answered(_ code: String, _ room: RoomGlimpse?, _ now: Double) {
        guard let index = all.firstIndex(where: { $0.code == code }) else { return }
        all[index].room = room.flatMap { $0.isFull ? nil : NearbyRoom(code: code, host: $0.host, people: $0.people) }
        all[index].asked = now
    }

    mutating func failed(_ code: String, _ now: Double) {
        guard let index = all.firstIndex(where: { $0.code == code }) else { return }
        all[index].failed = true
        all[index].asked = now
    }

    /// "Non ora": no longer offered until the app is closed.
    mutating func dismiss(_ code: String) { dismissed.insert(code) }

    /// The rooms to show; `all` of them, or without those answered "Non ora". `own` is the one the user is in.
    mutating func shown(_ now: Double, own: String?, all everyone: Bool = false) -> [NearbyRoom] {
        forgetOld(now)
        return Array(all.compactMap(\.room).filter { $0.code != own && (everyone || !dismissed.contains($0.code)) }.prefix(Self.shown))
    }

    mutating func isEmpty(_ now: Double) -> Bool {
        forgetOld(now)
        return all.isEmpty
    }

    mutating func clear() { all = [] }

    private mutating func forgetOld(_ now: Double) { all.removeAll { now - $0.last > Self.kept } }
}

/// Why there's nothing to be heard.
enum NearbyProblem { case missing, off, notAllowed }

/// The device's Bluetooth. It does what it's told as soon as it can.
@MainActor
protocol NearbyRadio: AnyObject {
    /// A room's code was heard.
    var heard: ((String) -> Void)? { get set }
    /// `problem` changed.
    var changed: (() -> Void)? { get set }
    var problem: NearbyProblem? { get }
    /// Says `code` to whoever is near; nil: nothing.
    func announce(_ code: String?)
    func listen(_ on: Bool)
}

struct NearbyState: Equatable {
    var rooms: [NearbyRoom] = []
    /// The one to offer to whoever isn't looking at the list.
    var offered: NearbyRoom?
    var isLooking = false
    var problem: NearbyProblem?
}

/// When to look around and when to be found. Looks only with the app in front: for a few seconds when it's opened, and as
/// long as the page is open. Whoever holds a room is found for as long as it lasts, and looks for no other.
@MainActor
final class Nearby: ObservableObject {
    private static let glance = 10.0
    private static let pause = 30.0

    @Published private(set) var state = NearbyState()

    private let radio: NearbyRadio
    private let look: @MainActor (String) async throws -> RoomGlimpse?
    private let now: () -> Double
    private let sleep: @MainActor (Double) async throws -> Void

    private var rooms = NearbyRooms()
    private var isOn = false
    private var room: String?
    private var holds = false
    private var isFront = true
    private var isWatched = false
    private var glanceEnd = -Double.infinity
    private var lastGlance = -Double.infinity
    private var ticker: Task<Void, Never>?

    init(radio: NearbyRadio, look: @escaping @MainActor (String) async throws -> RoomGlimpse?,
         now: @escaping () -> Double = { ProcessInfo.processInfo.systemUptime },
         sleep: @escaping @MainActor (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }) {
        self.radio = radio
        self.look = look
        self.now = now
        self.sleep = sleep
        radio.heard = { [weak self] code in
            guard let self, self.listens else { return }
            self.rooms.heard(code, self.now())
            self.step()
        }
        radio.changed = { [weak self] in self?.step() }
    }

    private var listens: Bool { isOn && room == nil && isFront && (isWatched || now() < glanceEnd) }

    /// The switch, and the `room` the user is in (`holds`: it's theirs to invite to).
    func update(on: Bool, room: String?, holds: Bool = false) {
        // Next door is where it stays: not to be offered again to whoever has just left it.
        if let left = self.room, left != room { rooms.dismiss(left) }
        if !on || room != nil { rooms.clear() }
        isOn = on
        self.room = room
        self.holds = holds
        step()
    }

    /// The app came to the front. (Not a new look each time.)
    func glance() {
        isFront = true
        if now() - lastGlance >= Self.pause {
            lastGlance = now()
            glanceEnd = now() + Self.glance
        }
        step()
    }

    /// The app is no longer in front.
    func away() {
        isFront = false
        glanceEnd = -.infinity
        step()
    }

    /// The page with the list opened, or closed.
    func watch(_ open: Bool) {
        isWatched = open
        step()
    }

    func dismiss(_ code: String) {
        rooms.dismiss(code)
        step()
    }

    private func step() {
        let listens = listens
        radio.announce(isOn && holds ? room : nil)
        radio.listen(listens)
        if listens {
            for code in rooms.due(now(), watching: isWatched) {
                Task {
                    do { self.rooms.answered(code, try await self.look(code), self.now()) } catch { self.rooms.failed(code, self.now()) }
                    self.step()
                }
            }
        }
        var new = NearbyState()
        if isOn {
            new.rooms = rooms.shown(now(), own: room, all: true)
            new.offered = rooms.shown(now(), own: room).first
            new.problem = radio.problem
            new.isLooking = listens && new.problem == nil
        }
        if new != state { state = new }
        // Something is going to end or go away: only then is there a timer.
        if ticker == nil, listens || !rooms.isEmpty(now()) {
            ticker = Task {
                while self.listens || !self.rooms.isEmpty(self.now()) {
                    try? await self.sleep(2)
                    self.step()
                }
                self.ticker = nil
            }
        }
    }
}
