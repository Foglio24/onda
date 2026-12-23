import Foundation

/// The reverb and the echo (`EngineEffects`), in blocks as uneven as a device's.
final class EffectBench {
    let parameters = EffectParameters()
    let effects: EngineEffects
    var out = Sound(left: [])
    private var random = Random(seed: 3)

    init(rate: Double = 44_100) {
        effects = EngineEffects(parameters: parameters)
        effects.prepare(rate: rate)
        out.rate = rate
    }

    func play(_ sound: Sound) {
        var left = sound.left, right = sound.right
        var done = 0
        while done < sound.count {
            let count = min(sound.count - done, 64 + Int(random.next() % 1_000))
            left.withUnsafeMutableBufferPointer { l in
                right.withUnsafeMutableBufferPointer { r in effects.process(l.baseAddress! + done, r.baseAddress! + done, frames: count) }
            }
            done += count
        }
        out.left += left
        out.right += right
    }
}

/// Something with everything in it, as loud everywhere: noise, a little duller than white.
private func hiss(seconds: Double, amplitude: Float, seed: UInt64) -> Sound {
    var random = Random(seed: seed), last: Float = 0
    return Sound(left: (0..<Int(seconds * 44_100)).map { _ in
        last += (Float(random.unit()) * 2 - 1 - last) * 0.5
        return last * amplitude
    })
}

private extension Sound {
    /// As loud as a record: its highest peak right under full scale.
    var atFullScale: Sound { times(0.98 / (left.map(abs).max() ?? 1)) }
}

private func power(_ x: ArraySlice<Float>) -> Double { x.reduce(0.0) { $0 + Double($1 * $1) } / Double(max(1, x.count)) }

func checkEffects() {
    print("\nReverb and echo")
    let rate = 44_100
    let song = Sound.music(seed: 21, seconds: 30).atFullScale, usual = roughness(song.left).value
    let part = 6 * rate
    // Off: nothing at all happens to the sound; on, moved and off, it is the song again.
    let bench = EffectBench()
    bench.play(song[0..<part])
    expect(bench.out.left == Array(song.left[0..<part]) && bench.out.right == Array(song.right[0..<part]), "off: every sample as it is")
    for (i, (reverb, echo)) in [(Float(0.7), Float(0.6)), (0, 0.6), (0.4, 0), (0, 0)].enumerated() {
        bench.parameters.set(reverb: reverb, echo: echo)
        bench.play(song[((i + 1) * part)..<((i + 2) * part)])
    }
    let worst = roughness(bench.out.left)
    expect(worst.value < usual * 1.5, "turned on, moved and off: no click (\(format(worst.value, 5)) at \(format(Double(worst.at) / 44_100)) s, the song's own \(format(usual, 5)))")
    let last = song.count - 3 * rate
    expect(largestDifference(bench.out.left[last...], song.left[last...]) == 0, "  and once off, every sample as it is again, at full scale too")
    // On again: nothing of what was played before comes back.
    bench.parameters.set(reverb: 1, echo: 1)
    bench.play(.silence(rate))
    expect(bench.out.left[song.count...].allSatisfy { abs($0) < 1e-6 }, "  on again in silence: silence")

    // One click: how the hall dies away.
    var click = Sound.silence(5 * rate)
    click.left[rate] = 0.5
    click.right[rate] = 0.5
    let hall = EffectBench()
    hall.parameters.set(reverb: 1, echo: 0)
    hall.play(click)
    func level(_ from: Double, _ x: [Float]) -> Double { 10 * log10(power(x[Int((1 + from) * Double(rate))..<Int((1.1 + from) * Double(rate))]) + 1e-20) }
    let early = level(0.2, hall.out.left), late = level(1.7, hall.out.left), right = level(0.2, hall.out.right)
    let time = 60 / (early - late) * 1.5
    expect(time > 1.6 && time < 3.2 && abs(early - right) < 3, "a click in the hall: gone in \(format(time, 1)) s, the same on both sides (\(format(early, 1)) and \(format(right, 1)) dB)")
    // No note of its own: no moment of the tail far above the ones around it.
    let tail = Array(hall.out.left[(13 * rate / 10)..<(23 * rate / 10)])
    var peaks: [Double] = []
    for block in 0..<100 { peaks.append(10 * log10(power(tail[(block * 441)..<((block + 1) * 441)]) + 1e-20) + Double(block) * 0.01 * 60 / time) }
    let mean = peaks.reduce(0, +) / 100, spread = peaks.map { abs($0 - mean) }.max() ?? 0
    expect(spread < 7, "  evenly: within \(format(spread, 1)) dB of a straight fall")
    // How much it adds.
    var noise = hiss(seconds: 6, amplitude: 0.5, seed: 5)
    // As a song is: most of it in the middle.
    noise.right = zip(noise.left, hiss(seconds: 6, amplitude: 0.5, seed: 6).left).map { $0 * 0.8 + $1 * 0.6 }
    func added(_ reverb: Float, _ echo: Float) -> Double {
        let bench = EffectBench()
        bench.parameters.set(reverb: reverb, echo: echo)
        bench.play(noise)
        return 10 * log10(power(bench.out.left[(3 * rate)...]) / power(noise.left[(3 * rate)...]))
    }
    let levels = [(Float(1), Float(0)), (0.5, 0), (0, 1), (0, 0.5), (1, 1)].map { added($0.0, $0.1) }
    expect(levels.allSatisfy { abs($0) < 1.6 }, "with them the song is about as loud as without: \(levels.map { format($0, 1) }.joined(separator: ", ")) dB")

    // The echo: on its time, and lower each round.
    let trace = EffectBench()
    trace.parameters.set(reverb: 0, echo: 1)
    trace.parameters.setEchoTime(0.375)
    trace.play(click)
    let both = zip(trace.out.left, trace.out.right).map { abs($0) + abs($1) }
    var heard: [(Int, Float)] = []
    for round in 1...4 {
        let around = rate + Int(0.375 * Double(rate)) * round
        let place = ((around - 400)..<(around + 400)).max { both[$0] < both[$1] }!
        heard.append((place - around, both[place]))
    }
    expect(heard.allSatisfy { $0.0 >= -1 && $0.0 < 16 } && zip(heard, heard.dropFirst()).allSatisfy { $0.1 > $1.1 * 1.3 },
           "the echo comes on its time, lower each round (\(heard.map { "\($0.0) frames, \(format(Double($0.1), 3))" }.joined(separator: "; ")))")
    // Another song, another beat.
    let moved = EffectBench()
    moved.parameters.set(reverb: 0.3, echo: 0.8)
    for (i, time) in [Float(0.36), 0.51, 0.29].enumerated() {
        moved.parameters.setEchoTime(time)
        moved.play(song[(i * 3 * rate)..<((i + 1) * 3 * rate)])
    }
    let bend = roughness(moved.out.left).value
    expect(bend < usual * 1.5, "  its time changed while it sounds: no click (\(format(bend, 5)))")
    expect(EffectParameters.echoTime(beat: 0.5) == 0.375 && abs(EffectParameters.echoTime(beat: 1.1) - 0.55) < 1e-6 && EffectParameters.echoTime(beat: nil) == 0.36,
           "  three quarters of a beat, half of a slow one")

    // The loudest music, both at the most.
    let loud = Sound.tone([110, 220.7, 331.1], amplitude: 1.35, seconds: 6), own = roughness(loud.left).value
    var full = loud
    for i in 0..<full.count { full.left[i] = max(-1, min(1, loud.left[i])) * 0.98 }
    let pushed = EffectBench()
    pushed.parameters.set(reverb: 1, echo: 1)
    pushed.play(full)
    let peak = pushed.out.left.reduce(0.0) { max($0, Double(abs($1))) }
    expect(peak <= 1, "at the most, over the loudest song: never over full scale (\(format(peak)))")
    let gentle = Sound.tone([110, 220.7], amplitude: 0.97, seconds: 6)
    let held = EffectBench()
    held.parameters.set(reverb: 1, echo: 1)
    held.play(gentle)
    // Harmonics that weren't there would be distortion: far above the notes, where the hall has nothing.
    func above(_ x: ArraySlice<Float>) -> Double {
        // Twice the slope of slopes: 24 dB down for each octave down.
        let a = Array(x)
        var sum = 0.0
        for i in 2..<(a.count - 2) { let d = Double(a[i - 2] - 4 * a[i - 1] + 6 * a[i] - 4 * a[i + 1] + a[i + 2]); sum += d * d }
        return 10 * log10(sum / Double(a.count) / power(x) + 1e-20)
    }
    let clean = above(gentle.left[(3 * rate)...]), after = above(held.out.left[(3 * rate)...])
    expect(after < -75, "  held there without distortion (\(format(after, 1)) dB in the highest notes, the song's own \(format(clean, 1)); corners \(format(own, 5)))")

    // At other rates, and how long it takes.
    for other in [48_000.0, 96_000, 192_000] {
        let bench = EffectBench(rate: other)
        bench.parameters.set(reverb: 1, echo: 1)
        bench.play(.tone([330], amplitude: 0.6, seconds: 1, rate: other))
        bench.play(Sound(left: [Float](repeating: 0, count: Int(other * 6)), rate: other))
        let rest = bench.out.left.suffix(1_000).reduce(0.0) { max($0, Double(abs($1))) }
        expect(rest < 2e-3 && bench.out.left.allSatisfy { $0.isFinite && abs($0) <= 1 }, "at \(Int(other)) Hz: it dies away (\(decibels(rest)))")
    }
    let begun = Date()
    let timed = EffectBench()
    timed.parameters.set(reverb: 1, echo: 1)
    timed.play(noise)
    expect(Date().timeIntervalSince(begun) < 1.2, "six seconds of sound in \(format(Date().timeIntervalSince(begun) * 1000, 0)) ms")
}
