import Foundation

/// Runs a feed and the renderer by hand, as fast as the feed makes the sound.
final class Bench {
    let renderer = EngineRenderer()
    let rate: Double
    var out = Sound(left: [])
    private var feeds: [EngineFeed] = []

    init(rate: Double = 44_100) {
        self.rate = rate
        renderer.prepare(rate: rate)
        renderer.setLevel(1)
        out.rate = rate
    }

    func feed(_ first: EngineSegment, _ steps: [EngineStep] = [], lanes: Int = 1, clean: Bool = true, twin: EngineSegment? = nil) -> EngineFeed {
        let feed = EngineFeed(id: feeds.count + 1, rate: rate, lanes: lanes)
        feed.startsClean = clean
        feeds.append(feed)
        let ready = DispatchSemaphore(value: 0)
        feed.start(first, then: steps, twin: twin, ready: { ready.signal() }, failed: { _ in ready.signal() })
        ready.wait()
        return feed
    }

    /// Renders `frames`, waiting for the feed as the output's own pace would.
    func pull(_ frames: Int, block: Int = 512, waitingFor feed: EngineFeed?) {
        var left = [Float](repeating: 0, count: block), right = left
        var done = 0
        while done < frames {
            let count = min(block, frames - done)
            if let feed {
                while feed.available() < count, !feed.isOver, feed.lastFrame == nil {
                    feed.setFlowing(true)
                    usleep(300)
                }
            }
            renderer.render(&left, &right, frames: count)
            renderer.applyVolume(&left, &right, frames: count)
            out.left += left[..<count]
            out.right += right[..<count]
            done += count
        }
        feed?.setFlowing(true)
    }
}

func checkReader() throws {
    // The file's own rate: its samples, untouched.
    let song = Sound.music(seed: 1, amplitude: 1, seconds: 2)
    let reader = EngineReader(SoundSource(song), outputRate: 44_100)
    try reader.seek(to: 0.5)
    let ahead = try reader.peek(3_000)
    var left = [Float](repeating: 0, count: song.count), right = left
    let got = try reader.read(&left, &right, count: song.count)
    expect(got == song.count - 22_050 && Array(left[..<got]) == Array(song.left[22_050...]) && Array(right[..<got]) == Array(song.right[22_050...])
           && ahead.left == Array(song.left[22_050..<25_050]), "a file at the engine's rate: every sample as it is, from the exact frame, looked at ahead or not")

    for (from, to) in [(48_000.0, 44_100.0), (44_100, 48_000), (96_000, 48_000), (192_000, 48_000), (22_050, 44_100)] {
        for frequency in [997.0, 9_000, 10_500] {
            let tone = Sound.tone([frequency], amplitude: 0.9, seconds: 1, rate: from)
            let reader = EngineReader(SoundSource(tone), outputRate: to)
            var left = [Float](repeating: 0, count: Int(to * 1.1)), right = left
            // Half a second in: the position too must be right.
            try reader.seek(to: 0.25)
            let got = try reader.read(&left, &right, count: left.count)
            var error = 0.0
            for i in 200..<(got - 200) {
                let t = 0.25 + Double(i) / to
                error = max(error, abs(Double(left[i]) - 0.9 * sin(2 * .pi * frequency * t)))
            }
            expect(error < 2e-4 && abs(got - Int(0.75 * to)) <= 2,
                   "\(Int(from)) → \(Int(to)) Hz, \(Int(frequency)) Hz: \(decibels(error / 0.9)) of error, \(got) frames")
        }
    }
    // The highest notes heard are all there.
    for (from, to) in [(48_000.0, 44_100.0), (44_100, 48_000), (96_000, 44_100), (192_000, 48_000)] {
        let reader = EngineReader(SoundSource(.tone([19_500], amplitude: 0.9, seconds: 0.5, rate: from)), outputRate: to)
        var left = [Float](repeating: 0, count: 15_000), right = left
        try reader.seek(to: 0.1)
        _ = try reader.read(&left, &right, count: left.count)
        let level = (left[500..<14_500].reduce(0.0) { $0 + Double($1 * $1) } / 14_000).squareRoot() / (0.9 / 2.squareRoot())
        expect(abs(20 * log10(level)) < 0.1, "\(Int(from)) → \(Int(to)) Hz: 19.5 kHz at \(format(20 * log10(level))) dB")
    }
    // What 48 kHz can't hold is taken out, not folded back as another note.
    let high = Sound.tone([40_000], amplitude: 0.9, seconds: 0.5, rate: 96_000)
    let folded = EngineReader(SoundSource(high), outputRate: 48_000)
    var a = [Float](repeating: 0, count: 20_000), b = a
    try folded.seek(to: 0.1)
    _ = try folded.read(&a, &b, count: a.count)
    let rest = a[200..<18_000].reduce(0.0) { max($0, Double(abs($1))) }
    expect(rest < 1e-4, "a 40 kHz tone at 48 kHz: gone (\(decibels(rest)))")
}

func checkGapless() {
    let a = Sound.music(seed: 2, amplitude: 1, seconds: 7.13), b = Sound.music(seed: 3, amplitude: 1, seconds: 6.4)
    let bench = Bench()
    let feed = bench.feed(segment("a", a), [EngineStep(join: EngineJoin(), segment: segment("b", b), startsSong: true)])
    bench.renderer.play(feed, fade: 1_000, equalPower: true)
    bench.pull(a.count + b.count, waitingFor: feed)
    expect(bench.out.left == a.left + b.left && bench.out.right == a.right + b.right,
           "one song after another: every sample of both, not one more or less, the first included (full scale)")
    expect(bench.renderer.gapCount == 0, "never without sound")
    let place = feed.place(at: a.count + 441)
    expect(place?.song == 1 && abs((place?.time ?? 0) - 0.01) < 1e-9 && feed.place(at: a.count - 1)?.song == 0, "the next song's time starts with its first sample")

    // One that starts further on, right after the end of the song before it.
    let tone = Sound.tone([200, 283], seconds: 2).softened
    let midway = Bench()
    let further = midway.feed(segment("a", tone), [EngineStep(join: EngineJoin(), segment: segment("b", tone, from: 0.7), startsSong: true)])
    midway.renderer.play(further, fade: 1_000, equalPower: true)
    midway.pull(tone.count + 40_000, waitingFor: further)
    let rough = roughness(midway.out.left), in12 = Int(0.012 * 44_100) + 1, from = Int((0.7 * 44_100).rounded())
    expect(rough.value < roughness(tone.left).value + 0.0015
           && Array(midway.out.left[(tone.count + in12)..<(tone.count + 40_000)]) == Array(tone.left[(from + in12)..<(from + 40_000)]),
           "one that starts further on, right after: at the exact frame, no click (\(format(rough.value, 5)) at \(rough.at))")
}

/// The song and a mix made from it: `handover` seconds in, the mix file goes on with the song, sample for
/// sample but `late` frames later than it should be, then into the next song.
func mixPair(late: Int, gain: Float = 0.7) -> (song: Sound, next: Sound, mix: Sound, handover: Double, join: Double, ideal: Sound) {
    let song = Sound.music(seed: 4, seconds: 9), next = Sound.music(seed: 5, seconds: 9)
    let handover = 3.0, start = Int(handover * 44_100)
    // 5 s of the song at its gain (the last 2 of them crossed with the next song), then the next song to its end.
    let alone = song.times(gain)[start..<(start + 3 * 44_100)]
    let fade = 2 * 44_100
    var crossed = song.times(gain)[(start + 3 * 44_100)..<(start + 5 * 44_100)]
    for i in 0..<fade {
        let x = Float(i) / Float(fade)
        crossed.left[i] = crossed.left[i] * (1 - x) + next.left[i] * x
        crossed.right[i] = crossed.right[i] * (1 - x) + next.right[i] * x
    }
    let body = alone + crossed + next[fade..<next.count]
    let ideal = song.times(gain)[0..<start] + body
    let mix = late >= 0 ? Sound.silence(late) + body : body[(-late)..<body.count]
    // In the mix's file the next song is at its own time `t` when the file is at `t + 3`.
    return (song, next, mix, handover, 5, ideal)
}

func checkAutoMix() {
    // A real encoder's delays: none, AAC's 1024 and 2112 minus what is trimmed, MP3's 529 and 1105.
    for late in [0, 1, 529, 1_105, -576, 2_112] {
        let made = mixPair(late: late)
        let crossing = 1.0
        let bench = Bench()
        let mix = segment("mix", made.mix, from: crossing, offset: 3)
        let own = segment("next", made.next, from: 2.5)
        let feed = bench.feed(segment("song", made.song, gain: 0.7), [
            EngineStep(join: EngineJoin(at: made.handover + crossing, fade: 0.08, aligned: true), segment: mix, startsSong: true),
            EngineStep(join: EngineJoin(at: 5.5, fade: 0.08, aligned: true), segment: own),
        ])
        bench.renderer.play(feed, fade: 1_000, equalPower: true)
        bench.pull(made.ideal.count, waitingFor: feed)
        let end = made.ideal.count
        let difference = largestDifference(bench.out.left[..<end], made.ideal.left[..<end])
        let rough = roughness(Array(bench.out.left[..<end])).value, usual = roughness(made.ideal.left).value
        expect(difference < 1e-5 && rough < usual * 1.001 + 1e-5,
               "AutoMix, its file \(late) frames off: into the mix and back out to the song, the same sound throughout (largest difference \(decibels(difference)))")
        let there = feed.place(at: Int(10.0 * 44_100))
        expect(there?.song == 1 && abs((there?.time ?? 0) - 4) < 1.5 / 44_100, "  the next song's time is right after it (\(format(there?.time ?? -1, 5)) s)")
    }
    // A mix that isn't of this music at that point is left where it is said to be, crossed all the same.
    let a = Sound.tone([220, 330], seconds: 6), b = Sound.tone([247, 311], seconds: 6)
    let bench = Bench()
    let feed = bench.feed(segment("a", a), [EngineStep(join: EngineJoin(at: 3, fade: 0.08, aligned: true), segment: segment("b", b, from: 1), startsSong: true)])
    bench.renderer.play(feed, fade: 1_000, equalPower: true)
    bench.pull(Int(7.5 * 44_100), waitingFor: feed)
    expect(largestDifference(bench.out.left[(4 * 44_100)..<(7 * 44_100)], b.left[(2 * 44_100)..<(5 * 44_100)]) == 0, "music that isn't the same: not moved")
}

func checkCrossfade() {
    let a = Sound.tone([220], amplitude: 0.98, seconds: 6), b = Sound.tone([330], amplitude: 0.98, seconds: 8)
    let bench = Bench()
    let feed = bench.feed(segment("a", a), [EngineStep(join: EngineJoin(at: 4, fade: 2, equalPower: true), segment: segment("b", b), startsSong: true)])
    bench.renderer.play(feed, fade: 1_000, equalPower: true)
    bench.pull(12 * 44_100, waitingFor: feed)
    let peak = bench.out.left.reduce(0.0) { max($0, Double(abs($1))) }
    let rough = roughness(Array(bench.out.left[..<(11 * 44_100)])), usual = roughness(b.left).value
    expect(peak <= 0.9851, "two loud songs crossing: never over full scale (\(format(peak)))")
    expect(rough.value < usual * 2.2, "  and no corner, no distortion (\(format(rough.value, 5)) at \(format(Double(rough.at) / 44_100)) s, the songs' own \(format(usual, 5)))")
    let loud = bench.out.left[(5 * 44_100 - 8_820)..<(5 * 44_100 + 8_820)].reduce(0.0) { $0 + Double($1 * $1) } / 17_640
    // Two full-scale tones at equal power peak at 1.39: held under 1 they come to 0.49 at the least.
    expect(loud.squareRoot() > 0.48, "  and no hole in the middle (\(format(loud.squareRoot())) rms)")
}

func checkSeekAndPause() {
    let song = Sound.tone([200, 283], seconds: 12)
    let usual = roughness(song.left).value
    let bench = Bench()
    let first = bench.feed(segment("a", song))
    bench.renderer.play(first, fade: 1_000, equalPower: true)
    bench.pull(30_000, waitingFor: first)
    let second = bench.feed(segment("a", song, from: 7.77), clean: false)
    bench.renderer.play(second, fade: 1_323, equalPower: true)
    bench.pull(30_000, waitingFor: second)
    expect(first.isReleased && !second.isReleased, "after a seek the old sound is let go")
    let after = Int(7.77 * 44_100) + 5_000
    expect(largestDifference(bench.out.left[35_000..<40_000], song.left[after..<(after + 5_000)]) == 0, "a seek: at the exact frame")
    // Paused in the middle of a block, for a while, then on: no sample of the song lost.
    bench.renderer.setLevel(0)
    bench.pull(20_000, waitingFor: second)
    expect(bench.renderer.isSilent && bench.out.left[70_000..<80_000].allSatisfy { $0 == 0 }, "paused: silence")
    let paused = second.position
    bench.pull(20_000, waitingFor: second)
    expect(second.position == paused, "  the song waits where it is")
    bench.renderer.setLevel(1)
    bench.pull(30_000, waitingFor: second)
    // Three seeks on top of each other, a moment apart: each crossing is played to its end.
    var last = second
    for (i, time) in [2.0, 9.0, 4.5].enumerated() {
        last = bench.feed(segment("a", song, from: time), clean: false)
        bench.renderer.play(last, fade: 1_323, equalPower: true)
        bench.pull(300 + 200 * i, block: 100, waitingFor: last)
    }
    bench.pull(20_000, waitingFor: last)
    let rough = roughness(bench.out.left)
    expect(rough.value < usual + 0.0015, "seeks, a pause, seeks on top of each other: no click (\(format(rough.value, 5)) at \(rough.at), the song's own \(format(usual, 5)))")
    expect(bench.renderer.playingFeed == last.id, "  and the last one asked for is the one heard")

    // A seek in the last moments of the song, which ends during the crossing, and one right after its end.
    let edge = Bench()
    let ending = edge.feed(segment("a", song, from: 11.9))
    edge.renderer.play(ending, fade: 1_000, equalPower: true)
    let left = ending.lastFrame ?? 0
    edge.pull(left - 600, waitingFor: ending)
    let again = edge.feed(segment("a", song, from: 3), clean: false)
    edge.renderer.play(again, fade: 1_323, equalPower: true)
    edge.pull(5_000, waitingFor: again)
    let tail = edge.feed(segment("a", song, from: 11.95), clean: false)
    edge.renderer.play(tail, fade: 1_323, equalPower: true)
    edge.pull(tail.lastFrame! + 40, waitingFor: tail)
    let more = edge.feed(segment("a", song, from: 5), clean: false)
    edge.renderer.play(more, fade: 1_323, equalPower: true)
    edge.pull(9_000, waitingFor: more)
    let steps = zip(edge.out.left, edge.out.left.dropFirst()).reduce(0.0) { max($0, Double(abs($1.0 - $1.1))) }
    let own = zip(song.left, song.left.dropFirst()).reduce(0.0) { max($0, Double(abs($1.0 - $1.1))) }
    expect(steps < own * 1.2, "a seek as the song ends, or right after: no jump (\(format(steps, 5)), the song's own \(format(own, 5)))")

    // Another song, and a moment of it asked for before it has come back from silence.
    let hasty = Bench()
    let before = hasty.feed(segment("a", song, from: 1))
    hasty.renderer.play(before, fade: 1_000, equalPower: true)
    hasty.pull(9_000, waitingFor: before)
    hasty.renderer.play(nil, fade: 882, equalPower: false)
    hasty.pull(1_500, block: 100, waitingFor: nil)
    let other = hasty.feed(segment("a", song, from: 5), clean: false)
    hasty.renderer.play(other, fade: 1_323, equalPower: true)
    hasty.pull(400, block: 100, waitingFor: other)
    let moved = hasty.feed(segment("a", song, from: 8), clean: false)
    hasty.renderer.play(moved, fade: 1_323, equalPower: true)
    hasty.pull(9_000, waitingFor: moved)
    let hurried = roughness(hasty.out.left)
    expect(hurried.value < usual + 0.0015, "another moment asked for while the song still comes back from silence: no click (\(format(hurried.value, 5)) at \(hurried.at))")

    // A change put on a frame that has gone by is refused, and said.
    let late = bench.feed(segment("a", song, from: 1), clean: false)
    bench.renderer.play(late, at: (last.id, last.position - 10), fade: 100, equalPower: false)
    bench.pull(1_000, waitingFor: last)
    expect(bench.renderer.missedFeed == late.id && late.isReleased && bench.renderer.playingFeed == last.id, "a change that comes too late isn't made, and is told")
    let wrong = bench.feed(segment("a", song, from: 1), clean: false)
    bench.renderer.play(wrong, at: (second.id, last.position + 500), fade: 100, equalPower: false)
    bench.pull(1_000, waitingFor: last)
    expect(bench.renderer.missedFeed == wrong.id && bench.renderer.playingFeed == last.id, "nor one meant for a sound that no longer plays")
}

func checkKaraoke() {
    let voice = Sound.tone([415], amplitude: 0.3, seconds: 10), backing = Sound.tone([98, 147], amplitude: 0.5, seconds: 10)
    var whole = backing
    for i in 0..<whole.count { whole.left[i] += voice.left[i]; whole.right[i] += voice.right[i] }
    // The song's file starts 700 frames later than the parts made from it.
    let file = Sound.silence(700) + whole
    let parts = EngineSegment(file: URL(fileURLWithPath: "/parts"), open: { [SoundSource(voice), SoundSource(backing)] })
    let bench = Bench()
    let song = bench.feed(segment("song", file))
    bench.renderer.play(song, fade: 1_000, equalPower: true)
    bench.pull(40_000, waitingFor: song)
    let at = song.position + 15_000
    var from = parts, twin = segment("song", file)
    from.from = Double(at) / 44_100
    twin.from = from.from
    let split = bench.feed(from, lanes: EngineFeed.parted, clean: false, twin: twin)
    bench.renderer.play(split, at: (song.id, at), fade: 1_323, equalPower: false)
    bench.pull(60_000, waitingFor: split)
    expect(bench.renderer.playingFeed == split.id && largestDifference(bench.out.left[700..<100_000], whole.left[0..<99_300]) < 2e-6,
           "the karaoke's parts take over from the song on the same sample: nothing is heard to change (\(decibels(largestDifference(bench.out.left[700..<100_000], whole.left[0..<99_300]))))")
    bench.renderer.setParts(voice: 0, backing: 1)
    bench.pull(40_000, waitingFor: split)
    expect(largestDifference(bench.out.left[110_000..<140_000], backing.left[109_300..<139_300]) == 0, "the voice down: only the backing, as it is")
    bench.renderer.setParts(voice: 1, backing: 0.25)
    bench.pull(40_000, waitingFor: split)
    let expected = (149_300..<179_300).map { voice.left[$0] + backing.left[$0] * 0.25 }
    expect(largestDifference(bench.out.left[150_000..<180_000], expected[...]) < 1e-6, "the voice up, the backing low: both at their volumes")
    let rough = roughness(Array(bench.out.left[1_000...])), usual = roughness(whole.left).value
    expect(rough.value < usual + 0.0015, "  moved without a click (\(format(rough.value, 5)), the song's own \(format(usual, 5)))")
}

func checkStarving() {
    let song = Sound.tone([180], seconds: 20)
    let bench = Bench()
    let feed = bench.feed(segment("slow", song, slow: 0.02))
    bench.renderer.play(feed, fade: 1_000, equalPower: true)
    // Far faster than the file is read: it runs out, again and again.
    var left = [Float](repeating: 0, count: 2_048), right = left
    for _ in 0..<150 {
        feed.setFlowing(true)
        bench.renderer.render(&left, &right, frames: 2_048)
        bench.renderer.applyVolume(&left, &right, frames: 2_048)
        bench.out.left += left
        bench.out.right += right
        usleep(8_000)
    }
    let steps = zip(bench.out.left, bench.out.left.dropFirst()).reduce(0.0) { max($0, Double(abs($1.0 - $1.1))) }
    let own = zip(song.left, song.left.dropFirst()).reduce(0.0) { max($0, Double(abs($1.0 - $1.1))) }
    expect(bench.renderer.gapCount > 0 && steps < own * 1.1, "a file read too slowly (\(bench.renderer.gapCount) holes): the sound dips, without a jump (\(format(steps, 5)), the song's own \(format(own, 5)))")

    // A song's file that breaks half way is told; the next one's leaves the playing one alone.
    let told = DispatchSemaphore(value: 0)
    let broken = EngineFeed(id: 90, rate: 44_100, lanes: 1)
    broken.start(segment("broken", song, failsAt: 100_000), then: [], ready: {}, failed: { _ in told.signal() })
    expect(told.wait(timeout: .now() + 5) == .success, "a file that breaks is told")
    let short = Sound.tone([180], seconds: 1)
    let alone = EngineFeed(id: 91, rate: 44_100, lanes: 1)
    let bad = EngineSegment(file: URL(fileURLWithPath: "/missing"), open: { throw SoundSource.Broken() })
    alone.start(segment("fine", short), then: [EngineStep(join: EngineJoin(at: 0.5, fade: 0.2, equalPower: true), segment: bad, startsSong: true)],
                ready: {}, failed: { _ in expect(false, "the song must go on") }, nextFailed: { _ in told.signal() })
    expect(told.wait(timeout: .now() + 5) == .success, "the next song's file missing is told")
    usleep(100_000)
    expect(alone.lastFrame == short.count, "  and the song plays to its end (\(alone.lastFrame ?? -1) of \(short.count) frames)")
    bench.renderer.replaceWhileStopped(with: nil)
}

/// What follows a song (`EngineFollow`), as its time goes by.
func checkFollow() {
    typealias Moment = EngineFollow.Moment
    print("\nWhat follows the song")
    // The whole song, a look every quarter of a second: what is put in place, and when.
    func play(_ moment: Moment, from start: Double = 0, change: (inout Moment) -> Void = { _ in }) -> [(time: Double, follow: EngineFollow)] {
        var now = moment, set = EngineFollow.nothing, found: [(Double, EngineFollow)] = []
        now.time = start
        while now.time < now.end {
            change(&now)
            let next = EngineFollow.decide(now, set: set)
            if next != .waiting, next != set {
                set = next
                found.append((now.time, next))
            }
            now.time += 0.25
            // The next song takes over there: the one playing is another from then on.
            if case .song(let at?, _) = set, now.time >= at { break }
        }
        return found
    }
    let song = Moment(time: 0, end: 200)
    var seen = play(song)
    expect(seen.count == 1 && seen[0].follow == .song(at: nil, fade: 0), "no transition: the next song after the last sample, decided once")
    var faded = song
    faded.crossfade = 6
    seen = play(faded)
    expect(seen.count == 1 && seen[0].follow == .song(at: 194, fade: 6), "a crossfade over the last 6 s, decided once")
    // A seek into the last seconds: a shorter one, which then stays.
    seen = play(faded, from: 196.1)
    expect(seen.count == 1, "a seek 3.9 s from the end: one decision (\(seen.count))")
    if case .song(let at?, let fade)? = seen.first?.follow {
        expect(at + fade == 200 && fade < 3.9 && fade >= 1 && at - 196.1 >= EngineFollow.lead, "over \(format(fade, 1)) s, with the time to set it up")
    } else { expect(false, "over what is left") }
    expect(play(faded, from: 198.5).first?.follow == .song(at: nil, fade: 0), "a second and a half left: no crossfade")
    // Half as fast again, the same seconds of the listener's: more of the song's.
    var quick = faded
    quick.speed = 1.5
    quick.time = 197.4
    faded.time = 197.4
    expect(EngineFollow.decide(faded, set: .nothing) != .song(at: nil, fade: 0) && EngineFollow.decide(quick, set: .nothing) == .song(at: nil, fade: 0),
           "played faster, a crossfade needs to be set up sooner")
    faded.time = 0
    // AutoMix: waited for, put in place, played.
    var mixing = faded
    mixing.isPlanning = true
    seen = play(mixing) { now in
        if now.time >= 60 { now.isPlanning = false; now.mixAt = 170 }
        // The mix takes over: the song playing is another from here on.
        if now.time > 170 { now.follows = true; now.time = 200 }
    }
    expect(seen.map(\.follow).first == .mix && seen.first?.time == 60, "AutoMix's mix, as soon as it is made")
    // Never ready: a crossfade instead, in time.
    seen = play(mixing)
    expect(seen.count == 1 && seen[0].follow == .song(at: 194, fade: 6) && seen[0].time < 193, "a mix that never comes: a crossfade, set at \(format(seen.first?.time ?? 0, 1)) s")
    // Ready late, but in time: the crossfade in place gives way.
    seen = play(mixing) { now in if now.time >= 186 { now.isPlanning = false; now.mixAt = 188 } }
    expect(seen.map(\.follow).contains(.mix), "a mix that comes at the last moment still plays")
    // Too late to be put in place.
    seen = play(mixing) { now in if now.time >= 187.5 { now.isPlanning = false; now.mixAt = now.mixAt == nil && now.time > 187.6 ? nil : 188 } }
    expect(!seen.map(\.follow).contains(.mix), "one that comes too late doesn't")
    // A seek past the mix: something else follows.
    var past = faded
    past.mixAt = 100
    past.time = 120
    expect(EngineFollow.decide(past, set: .mix) == .missedMix && EngineFollow.decide(past, set: .nothing) == .missedMix, "a seek beyond the mix: missed")
    past.time = 100.5
    expect(EngineFollow.decide(past, set: .mix) == .mix, "the mix taking over isn't missed")
    // Another round of the same song, karaoke, the queue's end.
    var alone = faded
    alone.follows = false
    expect(EngineFollow.decide(alone, set: .song(at: 194, fade: 6)) == .nothing, "nothing follows: what was in place goes")
    // The setting changed while it plays.
    var changed = song
    changed.time = 50
    expect(EngineFollow.decide(changed, set: .song(at: 194, fade: 6)) == .song(at: nil, fade: 0), "the crossfade turned off: gone")
    changed.crossfade = 3
    expect(EngineFollow.decide(changed, set: .song(at: 194, fade: 6)) == .song(at: 197, fade: 3), "made shorter: shorter")
    // Until 1.53.2 the one in place stayed: AutoMix's 5 s after a longer crossfade was chosen.
    changed.crossfade = 12
    expect(EngineFollow.decide(changed, set: .song(at: 194, fade: 6)) == .song(at: 188, fade: 12), "made longer: longer")
    // In the last seconds, as long as there is still time for; then it stays.
    changed.time = 190
    let longest = EngineFollow.decide(changed, set: .song(at: 197, fade: 3))
    expect(longest == .song(at: 191.5, fade: 8.5), "made longer 10 s from the end: over what is left (\(longest))")
    changed.time = 190.75
    expect(EngineFollow.decide(changed, set: longest) == longest, "and it stays")
    // Already under way, or about to be: not touched.
    changed.time = 193.5
    expect(EngineFollow.decide(changed, set: .song(at: 194, fade: 6)) == .song(at: 194, fade: 6), "made longer as it starts: as it was")
    // A file that goes on in silence after the music.
    var padded = song
    padded.endsWithFile = false
    seen = play(padded)
    if case .song(let at?, let fade)? = seen.first?.follow {
        expect(seen.count == 1 && at + fade == 200 && fade <= 0.1, "a file longer than its song: the next one as the music ends")
    } else { expect(false, "a file longer than its song: the next one as the music ends") }
    // A jingle of ten seconds isn't faded.
    var short = faded
    short.end = 10
    expect(EngineFollow.decide(short, set: .nothing) == .song(at: nil, fade: 0), "a very short song isn't faded")
}

/// A stretch that goes round and round.
func checkLoop() {
    print("\nLoops")
    let song = Sound.music(seed: 31, seconds: 14), usual = roughness(song.left).value
    let rate = 44_100, fade = Int((EngineLoop.fade * 44_100).rounded())
    // Three quarters of a second in, then round four times; what follows the song waits.
    let bench = Bench()
    let feed = EngineFeed(id: 1, rate: 44_100, lanes: 1)
    let ready = DispatchSemaphore(value: 0)
    feed.startsClean = true
    let length = 2.0 * 60 / 124 * 4, frames = Int((length * 44_100).rounded())
    let loop = EngineLoop(start: 3.217, end: 3.217 + length)
    feed.start(segment("song", song, from: 2.5), then: [EngineStep(join: EngineJoin(at: 5, fade: 0.5), segment: segment("next", song), startsSong: true)],
               loop: loop, ready: { ready.signal() }, failed: { _ in ready.signal() })
    ready.wait()
    bench.renderer.play(feed, fade: 1_000, equalPower: true)
    let first = Int(((loop.end - 2.5) * 44_100).rounded()) - frames
    bench.pull(first + 4 * frames, waitingFor: feed)
    let start = Int((3.217 * 44_100).rounded())
    var worst = 0.0
    for round in 0..<4 {
        // The end falls between two frames: the first round's start is where the song has it, a frame on.
        let from = round == 0 ? start - Int(2.5 * 44_100) : first + round * frames
        worst = max(worst, largestDifference(bench.out.left[from..<(from + frames - fade - 1)], song.left[start..<(start + frames - fade - 1)]))
    }
    expect(worst == 0, "\(format(length)) s of a song, four rounds: every sample of each, each \(frames) frames after the one before")
    let rough = roughness(bench.out.left)
    expect(rough.value < usual * 1.3, "  no click where it goes back (\(format(rough.value, 5)) at \(format(Double(rough.at) / 44_100)) s, the song's own \(format(usual, 5)))")
    let place = feed.place(at: first + 2 * frames + 441)
    expect(place?.song == 0 && abs((place?.time ?? 0) - 3.227) < 1.5 / 44_100, "  its time goes back with it, and the next song waits")
    // Hours of it: what is kept of the rounds gone by doesn't grow.
    let short = EngineFeed(id: 2, rate: 44_100, lanes: 1)
    let brief = Bench()
    short.start(segment("song", song, from: 0), then: [], loop: EngineLoop(start: 0, end: 0.1), ready: { ready.signal() }, failed: { _ in ready.signal() })
    ready.wait()
    brief.renderer.play(short, fade: 1_000, equalPower: true)
    brief.pull(60 * rate, waitingFor: short)
    let own = roughness(Array(brief.out.left[(rate / 5)...])).value
    expect(short.markCount < 200 && own < usual * 1.5, "  600 rounds of the song's first tenth of a second: \(short.markCount) places kept, no click (\(format(own, 5)))")
    // Taken up within its last moments, it keeps the beat.
    let late = EngineFeed(id: 3, rate: 44_100, lanes: 1), last = Bench()
    late.startsClean = true
    late.start(segment("song", song, from: loop.end - 0.0051), then: [], loop: loop, ready: { ready.signal() }, failed: { _ in ready.signal() })
    ready.wait()
    last.renderer.play(late, fade: 1_000, equalPower: true)
    last.pull(2 * rate, waitingFor: late)
    let in5 = Int((0.0051 * 44_100).rounded()) + fade
    expect(largestDifference(last.out.left[in5..<(in5 + rate)], song.left[(start + fade)..<(start + fade + rate)]) == 0, "  taken up in its last moments: still on the beat")
    expect(EngineLoop(start: 10, end: 12).place(of: 12.5) == 10.5 && EngineLoop(start: 10, end: 12).place(of: 17) == 11 && EngineLoop(start: 10, end: 12).place(of: 9) == 9,
           "  a song gone past the end comes back in step")
    for feed in [feed, short, late] { feed.cancel() }
}

/// Where a loop goes in a song, from its beats.
func checkBars() {
    var random = Random(seed: 71)
    // A song at 124 beats a minute, its beats found to the nearest 50th of a second, as the model gives them.
    let beat = 60 / 124.0, beats = (0..<400).map { ((0.713 + Double($0) * beat) * 50).rounded() / 50 }
    let starts = stride(from: 0, to: 400, by: 4).map { beats[$0] }
    let steady = EngineBars(beats: beats, starts: starts, beat: beat, gridStart: 0.713, end: 195)
    let loose = EngineBars(beats: beats, starts: starts, beat: beat * 1.004, gridStart: nil, end: 195)
    var worst = 0.0, worstLength = 0.0, inside = true
    for bars in EngineBars.lengths {
        for _ in 0..<200 {
            let time = 1 + random.unit() * 190
            guard let loop = steady.loop(of: bars, at: time), let other = loose.loop(of: bars, at: time) else { inside = false; continue }
            let length = Double(4 * bars) * beat
            worstLength = max(worstLength, abs(loop.length - length))
            // Right between two bars either will do.
            let apart = (other.start - loop.start) / (4 * beat)
            worst = max(worst, abs(other.length - length), abs(apart - apart.rounded()) * 4 * beat)
            // The bar that plays, or the next one a moment before it starts; near the end, an earlier one.
            if loop.start > time + beat / 2 + 0.05 || (loop.end < time && time < 195 - length - 4 * beat) || loop.end > 195 + beat { inside = false }
        }
    }
    expect(worstLength < 1e-9 && inside, "bars found one by one to 20 ms: a loop is as long as they are together, around the moment it is asked for")
    expect(worst < 0.006, "  without a tempo that holds throughout, from the beats around it: within \(format(worst * 1_000, 1)) ms")
    let four = steady.loop(of: 4, at: 60)!, one = steady.loop(of: 1, at: 66, changing: four)!, eight = steady.loop(of: 8, at: 61, changing: one)!
    expect(four.start == one.start && eight.start == one.start && abs(four.length / one.length - 4) < 1e-9, "  shorter or longer: from the same start")
    let after = steady.loop(of: 2, at: 10, from: 30.2)
    expect((after?.start ?? 0) >= 30.2 && (after?.start ?? 99) < 30.2 + 4 * beat + 0.05, "  while AutoMix brings the song in: from the first bar after the mix")
    expect(steady.loop(of: 8, at: 3, from: 190) == nil && EngineBars(beats: [], starts: [], beat: beat, gridStart: nil, end: 100).loop(of: 1, at: 5) == nil,
           "  none where there aren't that many bars, or no beat")
    // The parts made from another file of the song: how far off they are.
    let voice = Sound.music(seed: 72, amplitude: 0.2, seconds: 9), backing = Sound.music(seed: 73, amplitude: 0.3, seconds: 9)
    var whole = backing
    for i in 0..<whole.count { whole.left[i] += voice.left[i]; whole.right[i] += voice.right[i] }
    let shifted = Sound.silence(1_323)
    let parts = EngineSegment(file: URL(fileURLWithPath: "/p"), open: { [SoundSource(shifted + voice), SoundSource(shifted + backing)] }, parts: 2)
    let same = EngineSegment(file: URL(fileURLWithPath: "/q"), open: { [SoundSource(voice), SoundSource(backing)] }, parts: 2)
    let found = (try? EngineAligner.offset(of: segment("s", whole), in: parts, near: [0, 3, 5])) ?? -1
    let none = (try? EngineAligner.offset(of: segment("s", whole), in: same, near: [3])) ?? -1
    let quiet = (try? EngineAligner.offset(of: segment("s", Sound.silence(400_000)), in: same, near: [3])) ?? -1
    expect(abs(found - 0.03) < 0.5 / 44_100 && none == 0 && quiet == 0, "a song's two parts, 30 ms later than the song in their files: found (\(format(found * 1_000, 2)) ms)")
}

/// Songs in one piece and in the karaoke's two, one after the other.
func checkTwoAndOne() {
    print("\nThe karaoke from song to song")
    func parts(_ name: String, _ voice: Sound, _ backing: Sound, from: Double = 0, gain: Float = 1, offset: Double = 0) -> EngineSegment {
        EngineSegment(file: URL(fileURLWithPath: "/" + name), open: { [SoundSource(voice), SoundSource(backing)] }, from: from, gain: gain, offset: offset)
    }
    func sum(_ a: Sound, _ b: Sound) -> Sound {
        var made = a
        for i in 0..<made.count { made.left[i] += b.left[i]; made.right[i] += b.right[i] }
        return made
    }
    // One song in two parts, one whole, one in two parts again: no voice in those that have it apart.
    let voice = Sound.music(seed: 41, amplitude: 0.2, seconds: 3.1), backing = Sound.music(seed: 42, amplitude: 0.3, seconds: 3.1)
    let whole = Sound.music(seed: 43, amplitude: 0.5, seconds: 2.7)
    let bench = Bench()
    bench.renderer.setParts(voice: 0, backing: 1)
    bench.renderer.prepare(rate: 44_100)
    bench.renderer.replaceWhileStopped(with: nil)
    let feed = bench.feed(parts("a", voice, backing), [
        EngineStep(join: EngineJoin(), segment: segment("b", whole), startsSong: true),
        EngineStep(join: EngineJoin(), segment: parts("c", voice, backing), startsSong: true),
    ], lanes: EngineFeed.parted)
    bench.renderer.play(feed, fade: 1_000, equalPower: true)
    bench.pull(2 * backing.count + whole.count, waitingFor: feed)
    let expected = backing.left + whole.left + backing.left
    expect(largestDifference(bench.out.left[...], expected[...]) < 1e-6, "a backing, a whole song, a backing: every sample of each, no voice (\(decibels(largestDifference(bench.out.left[...], expected[...]))))")
    // AutoMix's mix in two parts: the voices' and the backings', which together are the mix.
    let made = mixPair(late: 529)
    func apart(_ sound: Sound) -> (Sound, Sound) { (sound.times(0.3), sound.times(0.7)) }
    let song = apart(made.song), mix = apart(made.mix), next = apart(made.next)
    let mixing = Bench()
    let join = mixing.feed(parts("song", song.0, song.1, gain: 0.7), [
        EngineStep(join: EngineJoin(at: made.handover + 1, fade: 0.08, aligned: true), segment: parts("mix", mix.0, mix.1, from: 1, offset: 3), startsSong: true),
        EngineStep(join: EngineJoin(at: 5.5, fade: 0.08, aligned: true), segment: parts("next", next.0, next.1, from: 2.5)),
    ], lanes: EngineFeed.parted)
    mixing.renderer.play(join, fade: 1_000, equalPower: true)
    mixing.pull(made.ideal.count, waitingFor: join)
    let off = largestDifference(mixing.out.left[...], made.ideal.left[...])
    expect(off < 1e-5, "AutoMix with the parts of both songs: into the mix and out of it, the same sound throughout (\(decibels(off)))")
    let silent = Bench()
    silent.renderer.setParts(voice: 0, backing: 1)
    silent.renderer.replaceWhileStopped(with: nil)
    let without = silent.feed(parts("song", song.0, song.1, gain: 0.7), [
        EngineStep(join: EngineJoin(at: made.handover + 1, fade: 0.08, aligned: true), segment: parts("mix", mix.0, mix.1, from: 1, offset: 3), startsSong: true),
        EngineStep(join: EngineJoin(at: 5.5, fade: 0.08, aligned: true), segment: parts("next", next.0, next.1, from: 2.5)),
    ], lanes: EngineFeed.parted)
    silent.renderer.play(without, fade: 1_000, equalPower: true)
    silent.pull(made.ideal.count, waitingFor: without)
    let alone = largestDifference(silent.out.left[...], made.ideal.times(0.7).left[...])
    expect(alone < 1e-5, "  without the voices: the backings alone, mixed the same (\(decibels(alone)))")
    // Loud ones, crossed at equal power: held under full scale together.
    let high = Sound.tone([220], amplitude: 0.98, seconds: 5), other = Sound.tone([330], amplitude: 0.98, seconds: 5)
    let loud = Bench()
    let crossing = loud.feed(parts("a", high.times(0.4), high.times(0.6)), [
        EngineStep(join: EngineJoin(at: 3, fade: 1.5, equalPower: true), segment: segment("b", other), startsSong: true),
    ], lanes: EngineFeed.parted)
    loud.renderer.play(crossing, fade: 1_000, equalPower: true)
    loud.pull(7 * 44_100, waitingFor: crossing)
    let peak = loud.out.left.reduce(0.0) { max($0, Double(abs($1))) }
    let rough = roughness(Array(loud.out.left[..<(6 * 44_100)])).value, usual = roughness(other.left).value
    expect(peak < 0.999 && rough < usual * 2.2, "two loud songs, one in parts, crossing: never over full scale (\(format(peak))), no corner (\(format(rough, 5)), their own \(format(usual, 5)))")
}
