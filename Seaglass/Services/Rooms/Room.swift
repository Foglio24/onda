import Combine
import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// What is known of a room before joining it.
struct RoomGlimpse: Equatable {
    let people: Int
    let host: String
    let isFull: Bool
}

struct RoomState: Equatable {
    /// The room, once in it.
    var info: RoomInfo?
    /// On the way in: opening one, or connecting for the first time.
    var entering = false
    /// Why the last one ended, until the next (or `Room.forget`).
    var end: RoomEnd?
}

/// The connection, and who hears what it says.
@MainActor
protocol RoomLine: RoomWire {
    var opened: (() -> Void)? { get set }
    var heard: ((String) -> Void)? { get set }
    var closed: ((_ code: Int?, _ status: Int?) -> Void)? { get set }
}

/// "Ascolta insieme" with a real connection: `RoomBrain` decides, this connects it to the account service and gives
/// it the time. Nothing runs outside a room.
@MainActor
final class Room: ObservableObject {
    private static let playing = 0.25
    private static let resting = 1.0
    private static let patience = 15.0

    @Published private(set) var state = RoomState()
    /// Something asked that couldn't be done (`host_away`, `not_open`…).
    var onRefused: ((String) -> Void)?

    private let origin: URL
    private let wire: RoomLine
    private let brain: RoomBrain
    private var opening: Task<Void, Never>?
    private var ticker: Task<Void, Never>?
    /// The brain has nothing to show: the last room's end was read, or a new one is being opened.
    private var forgotten = true

    /// `line`: another connection, for a room made up on the device (see `LaunchScene`).
    init(origin: URL, output: RoomOutput, line: RoomLine? = nil) {
        self.origin = origin
        let wire = line ?? Wire(origin: origin)
        self.wire = wire
        brain = RoomBrain(output: output, wire: wire)
        brain.onRefused = { [weak self] in self?.onRefused?($0) }
        wire.opened = { [weak self] in self?.told { $0.opened(here: Self.here) } }
        wire.heard = { [weak self] text in self?.told { $0.heard(text, here: Self.here) } }
        wire.closed = { [weak self] code, status in self?.told { $0.closed(code, status: status, here: Self.here) } }
    }

    private static let start = ContinuousClock.now
    /// The device's steady clock in seconds, one that also counts while the device sleeps.
    private static var here: Double {
        let since = start.duration(to: .now).components
        return Double(since.seconds) + Double(since.attoseconds) / 1e18
    }

    func link(to code: String) -> URL { origin.appendingPathComponent("r").appendingPathComponent(code) }

    // MARK: In and out

    /// Opens a room and goes in: this device holds it.
    func open(name: String) {
        leave()
        forgotten = true
        state = RoomState(entering: true)
        opening = Task {
            var request = URLRequest(url: self.origin.appendingPathComponent("v1/rooms"), timeoutInterval: Self.patience)
            request.httpMethod = "POST"
            let answer = try? await URLSession.shared.data(for: request)
            guard !Task.isCancelled else { return }
            self.opening = nil
            let status = (answer?.1 as? HTTPURLResponse)?.statusCode
            let json = answer.flatMap { try? JSONDecoder().decode(RoomJSON.self, from: $0.0) }
            guard status == 201, let code = json?["code"]?.string, let key = json?["key"]?.string else {
                self.state = RoomState(end: status == nil ? .offline : status == 429 ? .busy : .unavailable)
                return
            }
            self.enter(code, name: name, key: key)
        }
    }

    /// Joins the room of `code` (`RoomMessages.code` finds it in a link).
    func join(_ code: String, name: String, listens: Bool = true) {
        leave()
        enter(code, name: name, key: nil, listens: listens)
    }

    private func enter(_ code: String, name: String, key: String?, listens: Bool = true) {
        brain.enter(code, name: name, key: key, here: Self.here, listens: listens)
        publish()
        turn()
    }

    func leave() {
        if let opening {
            opening.cancel()
            self.opening = nil
            state = RoomState()
        }
        brain.leave(here: Self.here)
        publish()
    }

    /// Ends the room for everyone; a guest only leaves it.
    func close() {
        brain.close(here: Self.here)
        publish()
    }

    /// The reason the last room ended has been read.
    func forget() {
        guard !brain.active, !state.entering else { return }
        forgotten = true
        state = RoomState()
    }

    /// What a room is like before joining it; nil when there isn't one.
    func look(at code: String) async throws -> RoomGlimpse? {
        let request = URLRequest(url: origin.appendingPathComponent("v1/rooms").appendingPathComponent(code), timeoutInterval: Self.patience)
        let (data, answer) = try await URLSession.shared.data(for: request)
        let status = (answer as? HTTPURLResponse)?.statusCode
        if status == 404 { return nil }
        guard status == 200, let json = try? JSONDecoder().decode(RoomJSON.self, from: data) else { throw URLError(.badServerResponse) }
        return RoomGlimpse(people: json["people"]?.number.flatMap { Int(exactly: $0) } ?? 0,
                           host: RoomMessages.line(json["host"]?.string, limit: RoomMessages.nameLimit), isFull: json["full"]?.bool ?? false)
    }

    // MARK: The music

    var info: RoomInfo? { brain.info }

    /// See `RoomBrain.serviceTime`.
    var serviceTime: Double? { brain.serviceTime(here: Self.here) }

    /// See `RoomBrain.ask`.
    func ask(_ ask: RoomAsk) -> Bool {
        defer { changed() }
        return brain.ask(ask)
    }

    /// See `RoomBrain.pauseForMe`.
    func pauseForMe(_ paused: Bool) {
        brain.pauseForMe(paused, here: Self.here)
        changed()
    }

    /// See `RoomBrain.takeOver`.
    func takeOver() {
        brain.takeOver()
        changed()
    }

    func appIsInFront(_ inFront: Bool) {
        brain.isInFront = inFront
        changed()
    }

    /// See `RoomBrain.setListens`.
    func setListens(_ listens: Bool) {
        brain.setListens(listens, here: Self.here)
        changed()
    }

    /// What's pressed on the room's page: see `RoomBrain.choose`.
    func choose(_ ask: RoomAsk) -> Bool {
        defer { changed() }
        return brain.choose(ask)
    }

    func setOpen(_ open: Bool) {
        brain.setOpen(open)
        publish()
    }

    /// The player changed: the room looks at it now, not at the next turn (nor in the middle of the change).
    func changed() {
        publish()
        guard brain.active else { return }
        ticker?.cancel()
        ticker = Task { if !Task.isCancelled { self.turn() } }
    }

    // MARK: Time

    /// Looks at the room, and again in a moment, as long as there is one.
    private func turn() {
        ticker?.cancel()
        ticker = nil
        brain.tick(here: Self.here)
        publish()
        guard brain.active else { return }
        let wait = brain.resting ? Self.resting : Self.playing
        ticker = Task {
            try? await Task.sleep(for: .seconds(wait))
            if !Task.isCancelled { self.turn() }
        }
    }

    private func told(_ what: (RoomBrain) -> Void) {
        what(brain)
        publish()
    }

    private func publish() {
        if brain.active { forgotten = false }
        guard !forgotten else { return }
        let now = RoomState(info: brain.info, entering: brain.entering, end: brain.end)
        if now != state { state = now }
    }

    // MARK: The connection

    /// One socket at a time; what an older one still has to say isn't heard. Everything of it happens on the main queue.
    private final class Wire: NSObject, RoomLine, URLSessionWebSocketDelegate {
        var opened: (() -> Void)?
        var heard: ((String) -> Void)?
        var closed: ((_ code: Int?, _ status: Int?) -> Void)?

        private let origin: URL
        private var socket: URLSessionWebSocketTask?
        /// Texts given to the socket that aren't out yet: it is closed after them.
        private var leaving = 0
        private lazy var session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: .main)

        init(origin: URL) {
            var parts = URLComponents(url: origin, resolvingAgainstBaseURL: false)
            parts?.scheme = origin.scheme == "http" ? "ws" : "wss"
            self.origin = parts?.url ?? origin
        }

        func connect(to code: String) {
            socket?.cancel()
            let task = session.webSocketTask(with: origin.appendingPathComponent("v1/rooms/\(code)/socket"))
            socket = task
            leaving = 0
            task.resume()
        }

        func send(_ text: String) {
            guard let socket else { return }
            leaving += 1
            socket.send(.string(text)) { _ in
                Task { @MainActor [weak self] in
                    guard let self, self.socket === socket else { return }
                    self.leaving -= 1
                }
            }
        }

        func drop() {
            guard let socket else { return }
            self.socket = nil
            guard leaving > 0 else { return socket.cancel(with: .normalClosure, reason: nil) }
            // What was sent before it (that this person leaves, for one) still goes out: a ping comes back after it.
            // (Closing twice does nothing.)
            socket.sendPing { _ in socket.cancel(with: .normalClosure, reason: nil) }
            DispatchQueue.main.asyncAfter(deadline: .now() + 2) { socket.cancel(with: .normalClosure, reason: nil) }
        }

        private func listen(to task: URLSessionWebSocketTask) {
            task.receive { result in
                Task { @MainActor [weak self] in
                    // (Why it can't be read any more is told by the delegate.)
                    guard let self, self.socket === task, case .success(let message) = result else { return }
                    if case .string(let text) = message { self.heard?(text) }
                    if self.socket === task { self.listen(to: task) }
                }
            }
        }

        private func ended(_ task: URLSessionTask, code: Int?, status: Int?) {
            guard socket === task else { return }
            socket = nil
            closed?(code, status)
        }

        nonisolated func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didOpenWithProtocol name: String?) {
            MainActor.assumeIsolated {
                guard socket === webSocketTask else { return }
                listen(to: webSocketTask)
                opened?()
            }
        }

        nonisolated func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask,
                                    didCloseWith code: URLSessionWebSocketTask.CloseCode, reason: Data?) {
            MainActor.assumeIsolated { ended(webSocketTask, code: code.rawValue, status: nil) }
        }

        nonisolated func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
            // The room's own reasons to close come as the close's code, which may be told only here.
            let code = (task as? URLSessionWebSocketTask)?.closeCode.rawValue ?? 0
            let status = (task.response as? HTTPURLResponse)?.statusCode
            MainActor.assumeIsolated { ended(task, code: code > 0 ? code : nil, status: status == 101 ? nil : status) }
        }
    }
}
