import Foundation

@MainActor
private final class Gate {
    private var continuation: CheckedContinuation<Void, Never>?
    var isWaiting: Bool { continuation != nil }

    func wait() async {
        await withCheckedContinuation { continuation = $0 }
    }

    func open() {
        let pending = continuation
        continuation = nil
        pending?.resume()
    }
}

/// Exercises the same Foundation helpers used by PlayerController, with network
/// requests suspended explicitly so queue replacement races are deterministic.
@main
private struct PlaybackCheck {
    @MainActor private static var checks = 0

    @MainActor
    private static func expect(_ condition: Bool, _ message: String, line: UInt = #line) {
        guard condition else { fatalError("PlaybackCheck line \(line): \(message)") }
        checks += 1
    }

    /// The cover on the lock screen and in the car: each song goes out with its own from the start.
    @MainActor
    private static func checkCovers() {
        var cover = SystemCover()
        expect(cover.id == nil, "no song has no cover")
        expect(cover.show("a.jpg"), "a new song's cover takes the place of the last one")
        let first = cover.id
        expect(first != nil, "the cover is announced with the song, before its picture is here")
        expect(!cover.came() && cover.id == first, "the picture that comes answers what was announced")
        expect(!cover.show("a.jpg") && cover.id == first, "the same picture stays, for the next song of the album too")

        expect(cover.show("b.jpg"), "the next song's cover takes its place")
        let second = cover.id
        expect(second != nil && second != first, "another picture has another name")
        cover.failed()
        expect(cover.id == second, "a cover that failed isn't announced anew until its picture is here")
        expect(cover.came(), "a picture that comes after a failure goes out again")
        let retried = cover.id
        expect(retried != nil && retried != second, "under another name: the system may keep the failure under the first")
        expect(!cover.came() && cover.id == retried, "once")
        cover.failed()
        expect(!cover.show("b.jpg") && cover.id != retried && cover.id != second, "asked for again, it's announced under a new name")
        expect(!cover.came(), "which the picture answers")

        expect(cover.show(nil) && cover.id == nil, "a song without a cover has none, not the last one's")
        expect(cover.show("a.jpg") && cover.id == first, "a picture seen before has the name the system knows it by")

        var waits: [Double] = []
        while let wait = SystemCover.wait(after: waits.count + 1) { waits.append(wait) }
        expect(waits.count >= 3 && waits.count <= 6, "a cover is tried again a few times, not for ever")
        expect(waits == waits.sorted() && waits[0] <= 3 && waits.reduce(0, +) >= 45,
               "soon at first, then slower, for longer than a tunnel")
    }

    @MainActor
    static func main() async {
        checkCovers()
        let original = ["B", "B", "C"]
        expect(PlaybackQueueOrder.restoring(original: original, upcoming: ["C", "B", "B"], id: { $0 })
               == original, "shuffle must retain repeated queue entries")
        let removed = PlaybackQueueOrder.removing(["B"], from: original, id: { $0 })
        expect(removed == ["B", "C"], "deleting one duplicate must retain the other")
        expect(PlaybackQueueOrder.restoring(original: removed, upcoming: ["C", "B"], id: { $0 })
               == ["B", "C"], "remaining duplicates must still restore their order")
        expect(PlaybackQueueOrder.restoring(original: ["B"], upcoming: ["C", "B", "B", "C"], id: { $0 })
               == ["B", "C", "B", "C"], "new entries and extra copies must survive restoration")
        expect(PlaybackQueueOrder.restoring(original: ["B", "B", "C"], upcoming: ["C"], id: { $0 })
               == ["C"], "consumed entries must not return")

        expect(LyricsOrder.fromSung(count: 5, sung: 3) == [3, 4, 0, 1, 2],
               "lyrics turned on halfway must be translated from the line being sung")
        expect(LyricsOrder.fromSung(count: 3, sung: nil) == [0, 1, 2], "with nothing sung, from the top")
        expect(LyricsOrder.fromSung(count: 3, sung: 9) == [2, 0, 1], "past the end, every line is still translated")
        expect(LyricsOrder.fromSung(count: 0, sung: nil).isEmpty, "no lines, nothing to translate")

        var seek = StreamingSeekPosition(time: 60, isPlaying: true, now: 0)
        seek.setPlaying(false, now: 1)
        seek.setPlaying(true, now: 11)
        expect(seek.position(at: 12) == 62, "a ten-second pause must not advance the requested seek")
        seek.setPlaying(false, now: 12)
        seek.setPlaying(true, now: 32)
        expect(seek.position(at: 33) == 63, "buffering must not advance the requested seek")
        seek.setPlaying(true, now: 34)
        expect(seek.position(at: 35) == 65, "repeated playing notifications must not lose elapsed audio")
        let pausedSeek = StreamingSeekPosition(time: 20, isPlaying: false, now: 100)
        expect(pausedSeek.position(at: 200) == 20, "a seek made while paused must remain fixed")

        let requests = PlaybackRequests()
        let oldLoad = requests.beginLoad()
        expect(requests.isCurrentLoad(oldLoad), "the current load must accept its own result")
        let newLoad = requests.beginLoad()
        expect(!requests.isCurrentLoad(oldLoad) && requests.isCurrentLoad(newLoad),
               "loading another song at the same index must invalidate retry and advance results")
        let oldQueue = requests.queueGeneration
        requests.replaceQueue()
        expect(!requests.isCurrentQueue(oldQueue) && !requests.isCurrentLoad(newLoad),
               "replacing a queue must invalidate old queue and load work")

        var calls = 0
        var appended: [String] = []
        let gate = Gate()
        let first = Task { @MainActor in
            await requests.extendQueue { generation in
                calls += 1
                await gate.wait()
                guard requests.isCurrentQueue(generation) else { return false }
                appended.append("radio")
                return true
            }
        }
        while !gate.isWaiting { await Task.yield() }
        var joined = false
        let advance = Task { @MainActor in
            joined = true
            return await requests.extendQueue { _ in
                calls += 1
                return false
            }
        }
        while !joined { await Task.yield() }
        expect(calls == 1, "advance must join a radio request already in flight")
        gate.open()
        expect(await first.value, "the original radio caller must observe success")
        expect(await advance.value, "advance must await and observe the shared radio success")
        expect(calls == 1 && appended == ["radio"], "a shared request must append its results once")

        let staleGate = Gate()
        let stale = Task { @MainActor in
            await requests.extendQueue { generation in
                calls += 1
                await staleGate.wait()
                guard requests.isCurrentQueue(generation), !Task.isCancelled else { return false }
                appended.append("stale")
                return true
            }
        }
        while !staleGate.isWaiting { await Task.yield() }
        requests.replaceQueue()
        let freshGate = Gate()
        let fresh = Task { @MainActor in
            await requests.extendQueue { generation in
                calls += 1
                await freshGate.wait()
                guard requests.isCurrentQueue(generation) else { return false }
                appended.append("fresh")
                return true
            }
        }
        while !freshGate.isWaiting { await Task.yield() }
        staleGate.open()
        expect(!(await stale.value), "the old queue's request must be rejected")
        expect(!appended.contains("stale"), "an old radio response must not contaminate the new queue")
        var freshJoined = false
        let freshWaiter = Task { @MainActor in
            freshJoined = true
            return await requests.extendQueue { _ in
                calls += 1
                return false
            }
        }
        while !freshJoined { await Task.yield() }
        expect(calls == 3, "an old completion must not clear the newer in-flight request")
        freshGate.open()
        expect(await fresh.value, "the new queue's request must succeed")
        expect(await freshWaiter.value, "the new queue's waiter must share that success")
        expect(appended == ["radio", "fresh"], "only the active queue may receive recommendations")

        // Songs YouTube gives only the beginning of: the player stops at the third in a row (see `CutSongs`).
        var cut = CutSongs()
        cut.gaveUp()
        cut.gaveUp()
        expect(!cut.isEverySong, "two songs cut off are those songs' matter")
        cut.cameWhole()
        cut.gaveUp()
        cut.gaveUp()
        expect(!cut.isEverySong, "a whole song in between starts the count again")
        cut.gaveUp()
        expect(cut.isEverySong, "three in a row: it is every song")
        cut.gaveUp()
        expect(cut.isEverySong && cut.inARow == 4, "and it stays so until one comes in whole")

        // How the scene of the cut songs (Tools/CutScene) tells a position that came late from a stop: as measured on a busy Mac.
        func step(_ from: Double, _ to: Double, after took: Double, late: Double = 0.06) -> CutStep {
            CutStep(from: from, to: to, took: took, late: late)
        }
        let usual = [step(16.5, 16.75, after: 0.25), step(16.75, 17, after: 0.25)]
        let held = CutStep.measure(usual + [step(17, 17.25, after: 0.89, late: 0.7), step(17.25, 18.1, after: 0.08), step(18.1, 18.35, after: 0.25)])
        expect(held.still < 0.3 && held.skipped < 0.2 && held.back == 0, "music that went on while the main thread was held up neither stopped nor skipped")
        let single = CutStep.measure(usual + [step(17.25, 18.1, after: 0.87, late: 0.7), step(18.1, 18.35, after: 0.25)])
        expect(single.still < 0.3 && single.skipped < 0.2, "nor did it when the position came late in one go")
        let unseen = CutStep.measure(usual + [step(17.25, 18.1, after: 0.87), step(18.1, 18.35, after: 0.25)])
        expect(unseen.still == 0.87, "with the scene on time, that is a stop")
        let jumped = CutStep.measure(usual + [step(17, 17.25, after: 0.89), step(17.25, 18.1, after: 0.08)])
        expect(jumped.still == 0.89 && jumped.at == 17 && jumped.skipped > 0.7, "with the scene on time, the same is a stop and music skipped")
        let long = CutStep.measure(usual + [step(17, 17.25, after: 1.6, late: 1.5), step(17.25, 18.6, after: 0.08)])
        expect(long.still == 1.6 && long.skipped > 0.7, "a second and more is a stop, however it came")
        let stopped = CutStep.measure(usual + [step(17, 17.25, after: 0.89, late: 0.7), step(17.25, 17.5, after: 0.25)])
        expect(stopped.still == 0.89, "a stop nothing makes up for stays one")
        let skipped = CutStep.measure(usual + [step(17, 18, after: 0.25)]), back = CutStep.measure(usual + [step(17, 16, after: 0.25)])
        expect(skipped.skipped == 0.75 && back.back == 1, "music skipped, and music heard twice")

        // An Opus song on a slow line (OpusStream, StreamLead): it never stops for what is still to come, as long as the
        // line is faster than the music. Its first range is 128 KB when it was made ready, and heard from its start.
        for (size, name) in [(4_200_000, "3:30"), (9_600_000, "8:00")] {
            for first in [128 << 10, 512 << 10] {
                let stops = [30.0, 60, 100, 150, 250, 400, 600, 1_000, 5_000].map { SlowLine(speed: $0 * 1_000, total: size).silence(first: first) }
                expect(stops.allSatisfy { $0 == 0 }, "a song of \(name) with \(first >> 10) KB in goes on at 240 kbit/s and up: silent for "
                       + stops.map { String(Int($0.rounded())) }.joined(separator: ", ") + " s")
            }
        }
        // As fast as ever where the line allows it.
        for first in [128 << 10, 512 << 10] {
            expect(StreamLead(total: 4_200_000, bytesPerSecond: 20_000).allowsParallel(received: first, speed: 2_000_000, heard: 0),
                   "on a fast line the rest is asked for together after \(first >> 10) KB")
        }
        print("Playback checks passed: \(checks)")
    }
}

/// A line that gives `speed` bytes a second to all the requests together, with a song of 160 kbit/s coming by it.
private struct SlowLine {
    let speed: Double
    let total: Int
    private let music = 20_000.0

    /// The longest the song waits in silence, its first range in and playing from its start.
    func silence(first: Int) -> Double {
        let lead = StreamLead(total: total, bytesPerSecond: music)
        var clock = 0.0, received = first, longest = 0.0, ends = Double(first) / music
        /// What came at `clock` plays from there on, late when all there was has been heard.
        func came(_ bytes: Int) {
            received += bytes
            if clock > ends {
                longest = max(longest, clock - ends)
                ends = clock
            }
            ends += Double(bytes) / music
        }
        while received < total, !lead.allowsParallel(received: received, speed: speed, heard: clock) {
            // Heard as it comes, 16 KB at a time.
            var left = min(StreamLead.rangeSize, total - received)
            while left > 0 {
                let piece = min(16 << 10, left)
                clock += Double(piece) / speed
                came(piece)
                left -= piece
            }
        }
        // The rest a few ranges at a time, each heard only once it is whole and those before it are.
        var asked = received, flying: [(start: Int, left: Double)] = [], whole: Set<Int> = []
        while received < total {
            while flying.count < StreamLead.parallelRequests, asked < total {
                flying.append((asked, Double(min(StreamLead.rangeSize, total - asked))))
                asked += StreamLead.rangeSize
            }
            let least = flying.map(\.left).min() ?? 0
            clock += least * Double(flying.count) / speed
            for index in flying.indices { flying[index].left -= least }
            whole.formUnion(flying.filter { $0.left < 1 }.map(\.start))
            flying.removeAll { $0.left < 1 }
            while whole.remove(received) != nil { came(min(StreamLead.rangeSize, total - received)) }
        }
        return longest
    }
}
