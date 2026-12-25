import Foundation

struct CheckFailure: Error, CustomStringConvertible {
    let description: String
}

@MainActor
func expect(_ condition: @autoclosure () -> Bool, _ message: String) throws {
    if !condition() { throw CheckFailure(description: message) }
}

@MainActor
func item(_ title: String) -> ScrobbleOutbox.Item {
    ScrobbleOutbox.Item(artist: "Test Artist", track: title, album: nil, duration: 180, timestamp: 1_700_000_000)
}

/// Holds the first real outbox send across an actor suspension while the caller switches account.
@MainActor
final class FakeTransport {
    var requests: [(ScrobbleOutbox.Session, [ScrobbleOutbox.Item])] = []
    var firstResponse: CheckedContinuation<ScrobbleOutbox.Delivery, Never>?

    func send(_ session: ScrobbleOutbox.Session, _ items: [ScrobbleOutbox.Item]) async -> ScrobbleOutbox.Delivery {
        requests.append((session, items))
        if requests.count == 1 {
            return await withCheckedContinuation { firstResponse = $0 }
        }
        return .retry
    }
}

@MainActor
func runChecks() async throws {
    let legacy = Data("""
        [{"artist":"Test Artist","track":"Legacy","timestamp":1700000000}]
        """.utf8)

    let migrated = ScrobbleOutbox(legacyData: legacy, legacyOwner: " Alice ")
    migrated.connect(username: "ALICE", key: "session-a")
    try expect(migrated.pendingCount == 1, "Migrate legacy listens to the persisted owner, case-insensitively")
    try expect(migrated.pending(for: "bob").isEmpty, "Legacy migration must not populate another account")
    let restored = ScrobbleOutbox(data: try migrated.encoded(), legacyData: legacy, legacyOwner: "bob")
    try expect(restored.pending(for: "alice") == migrated.pending(for: "alice"), "Persist IDs and ownership across launches")
    try expect(restored.pending(for: "bob").isEmpty, "Do not migrate legacy data a second time")

    let unowned = ScrobbleOutbox(legacyData: legacy)
    unowned.connect(username: "bob", key: "session-b")
    var unownedSends = 0
    await unowned.flush { _, _ in unownedSends += 1; return .accepted }
    try expect(unownedSends == 0 && unowned.pendingCount == 0, "Never send unowned legacy data to a new account")
    try expect(unowned.unattributedLegacyCount == 1, "Preserve unowned legacy data in quarantine")
    let restoredUnowned = ScrobbleOutbox(data: try unowned.encoded())
    try expect(restoredUnowned.unattributedLegacyCount == 1, "Persist the legacy quarantine")

    let isolated = ScrobbleOutbox()
    isolated.connect(username: "alice", key: "session-a")
    isolated.append(item("A"))
    isolated.disconnect()
    try expect(isolated.pendingCount == 0, "Signed-out UI must not show another account's pending count")
    isolated.connect(username: "bob", key: "session-b")
    isolated.append(item("B"))
    await isolated.flush { session, batch in
        try! expect(session.owner == "bob" && batch.map(\.track) == ["B"], "Only send the active owner's queue")
        return .accepted
    }
    try expect(isolated.pending(for: "alice").map(\.track) == ["A"], "Flushing B must preserve A's offline history")
    isolated.connect(username: "alice", key: "session-a-new")
    try expect(isolated.pendingCount == 1, "Restore offline listens when their owner reconnects")

    let batching = ScrobbleOutbox()
    batching.connect(username: "alice", key: "session-a")
    for index in 0..<121 { batching.append(item("Track \(index)")) }
    var batchSizes: [Int] = []
    await batching.flush { _, batch in batchSizes.append(batch.count); return .accepted }
    try expect(batchSizes == [50, 50, 21] && batching.pendingCount == 0, "Respect Last.fm's 50-entry batch limit")
    batching.append(item("Retry"))
    await batching.flush { _, _ in .retry }
    try expect(batching.pendingCount == 1, "Keep the batch after a transient error")
    await batching.flush { _, _ in .rejected }
    try expect(batching.pendingCount == 0, "Remove a permanently rejected batch")
    batching.isEnabled = false
    batching.append(item("Disabled"))
    try expect(batching.pendingCount == 0, "Disabled scrobbling must not enqueue history")

    // 52 queued on A; while its first 50 are awaiting a response, connect B and enqueue its song.
    let switching = ScrobbleOutbox()
    switching.connect(username: "alice", key: "session-a")
    for index in 0..<52 { switching.append(item("A \(index)")) }
    let transport = FakeTransport()
    let flushing = Task { await switching.flush { await transport.send($0, $1) } }
    while transport.firstResponse == nil { await Task.yield() }
    let oldSession = transport.requests[0].0
    switching.disconnect()
    switching.connect(username: "bob", key: "session-b")
    switching.append(item("B preserved"))
    try expect(switching.session != oldSession, "An old response cannot invalidate B's current session")
    // A simultaneous request must not start a second drain of the same queue.
    var duplicateSends = 0
    await switching.flush { _, _ in duplicateSends += 1; return .accepted }
    transport.firstResponse?.resume(returning: .accepted)
    await flushing.value
    try expect(duplicateSends == 0, "Only one flush can send at a time")
    try expect(transport.requests.map { $0.0.owner } == ["alice", "bob"], "Never send A's second batch using its old session after account switch")
    try expect(transport.requests[1].1.map(\.track) == ["B preserved"], "A's acknowledgement must not remove B's queued data")
    try expect(switching.pending(for: "alice").count == 2, "Acknowledge exactly the completed batch belonging to A")
    try expect(switching.pendingCount == 1, "A transient error on B must retain B's queue")

    // Sign-out alone must stop the drain, even when the in-flight request succeeds.
    let signingOut = ScrobbleOutbox()
    signingOut.connect(username: "alice", key: "same-key")
    for index in 0..<51 { signingOut.append(item("A \(index)")) }
    let signingOutTransport = FakeTransport()
    let signingOutFlush = Task { await signingOut.flush { await signingOutTransport.send($0, $1) } }
    while signingOutTransport.firstResponse == nil { await Task.yield() }
    let oldLogin = signingOut.session
    signingOut.disconnect()
    signingOutTransport.firstResponse?.resume(returning: .accepted)
    await signingOutFlush.value
    try expect(signingOutTransport.requests.count == 1, "Do not send another batch after sign-out")
    try expect(signingOut.pending(for: "alice").count == 1, "Keep unsent history after sign-out")
    signingOut.connect(username: "alice", key: "same-key")
    try expect(signingOut.session != oldLogin, "A replacement login with the same key must invalidate old request identity")
}

/// ListenBrainz: what is sent, and what an answer does to the listens that wait.
@MainActor
func runListenBrainzChecks() async throws {
    try expect(ListenBrainzAPI.token("  0f3a-22 \n") == "0f3a-22", "The token without the spaces pasted with it")
    try expect(ListenBrainzAPI.token("") == nil && ListenBrainzAPI.token("a b") == nil && ListenBrainzAPI.token("a\nb") == nil && ListenBrainzAPI.token("è") == nil,
               "What can't be a token never goes in a header")
    try expect(ListenBrainzAPI.owner(in: ["valid": true, "user_name": "marea"]) == "marea", "Whose token it is")
    try expect(ListenBrainzAPI.owner(in: ["valid": false, "user_name": "marea"]) == nil && ListenBrainzAPI.owner(in: ["valid": true]) == nil
               && ListenBrainzAPI.owner(in: ["code": 200, "message": "x"]) == nil, "Not a valid token, or an answer that doesn't say")

    func listen(_ title: String, artist: String = "Test Artist", videoId: String? = "abc") -> ScrobbleOutbox.Item {
        ScrobbleOutbox.Item(artist: artist, track: title, album: "Test Album", duration: 180, timestamp: 1_700_000_000, videoId: videoId)
    }
    func sent(_ items: [ScrobbleOutbox.Item], playingNow: Bool = false) -> [String: Any]? {
        ListenBrainzAPI.body(items, playingNow: playingNow, client: "Seaglass", version: "9.9").flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
    }
    let one = sent([listen("One")])
    let payload = (one?["payload"] as? [[String: Any]])?.first
    let about = payload?["track_metadata"] as? [String: Any], more = about?["additional_info"] as? [String: Any]
    try expect(one?["listen_type"] as? String == "single" && payload?["listened_at"] as? Int == 1_700_000_000, "A listen has its time")
    try expect(about?["artist_name"] as? String == "Test Artist" && about?["track_name"] as? String == "One" && about?["release_name"] as? String == "Test Album", "and its song")
    try expect(more?["duration_ms"] as? Int == 180_000 && more?["origin_url"] as? String == "https://music.youtube.com/watch?v=abc"
               && more?["submission_client_version"] as? String == "9.9", "how long it is, where it was heard and with what")
    let own = ((sent([listen("Mine", videoId: nil)])?["payload"] as? [[String: Any]])?.first?["track_metadata"] as? [String: Any])?["additional_info"] as? [String: Any]
    try expect(own != nil && own?["origin_url"] == nil && own?["music_service"] == nil, "The user's own files aren't on YouTube")
    let now = sent([listen("Now")], playingNow: true)
    try expect(now?["listen_type"] as? String == "playing_now" && (now?["payload"] as? [[String: Any]])?.first?["listened_at"] == nil, "What plays now has no time")
    let several = sent([listen("A"), listen("B"), listen(" "), listen("C", artist: "")])
    try expect(several?["listen_type"] as? String == "import" && (several?["payload"] as? [Any])?.count == 2, "Several go together, without the ones with no title or artist")
    try expect(sent([listen("")]) == nil, "Nothing to say, nothing sent")

    let outbox = ScrobbleOutbox()
    outbox.connect(username: "marea", key: "token")
    for index in 0..<5 { outbox.append(listen("L\(index)")) }
    // "L2" is wrong for ListenBrainz: the others go one by one, and it doesn't stop them.
    var singles: [String] = []
    await outbox.flush { _, batch in
        await ListenBrainzAPI.deliver(batch) { items in
            if items.count == 1 { singles.append(items[0].track) }
            return items.contains { $0.track == "L2" } ? 400 : 200
        }
    }
    try expect(singles == ["L0", "L1", "L2", "L3", "L4"] && outbox.pendingCount == 0, "A listen refused for good is left out, the others go")
    for index in 0..<4 { outbox.append(listen("M\(index)")) }
    // The service stops answering half way through them.
    var calls = 0
    await outbox.flush { _, batch in
        await ListenBrainzAPI.deliver(batch) { items in
            calls += 1
            if items.count > 1 { return 400 }
            return calls <= 3 ? 200 : 503
        }
    }
    try expect(outbox.pending(for: "marea").map(\.track) == ["M2", "M3"], "What went isn't sent again, the rest waits")
    for status in [0, 401, 429, 503] {
        await outbox.flush { _, batch in await ListenBrainzAPI.deliver(batch) { _ in status } }
        try expect(outbox.pendingCount == 2, "Without an answer, a token or the service (\(status)) the listens wait")
    }
    let kept = ScrobbleOutbox(data: try outbox.encoded())
    try expect(kept.pending(for: "marea").first?.videoId == "abc", "The song's page is kept with the listen")
}

do {
    try await runChecks()
    try await runListenBrainzChecks()
    print("Scrobble outbox checks passed (migration, ownership, batching, retries, account switches, sign-out), ListenBrainz too.")
} catch {
    fputs("Scrobble outbox check failed: \(error)\n", stderr)
    exit(1)
}
