// Checks Modalità serata (Seaglass/Player/PartyMode.swift, Seaglass/Player/Segue/SegueParty.swift) on
// songs made here, whose beats are known:
// - turned off (no moment in the request) nothing changes: the levels are tried in AutoMix's own
//   order and the shapes are AutoMix's own;
// - each moment plans as it says: Aperitivo long (16 to 32 bars) with the bass passed gently, Pista
//   up to 16 bars, Picco up to 8 with filters, echoes and crossings on the downbeat, and a cut on the
//   downbeat before a filtered fade when two songs are too far apart in tempo to lock;
// - every moment's mix, and every shape a moment can choose, played ahead by the same renderer as any
//   AutoMix mix: it starts on the playing song's own samples and ends on the next one's exactly, no
//   deck's speed changes in a step, the lanes' processing never jumps, a mix of two sine tones has
//   no click, and its loudness never jumps (more than 3 dB from one 50 ms to the next, over 100 ms);
// - the queue's DJ order keeps every song once, leaves the songs without an analysis in their
//   places, follows the evening (the energy rising with its arc, high from the start at the peak),
//   puts close tempos and keys together, is the same every time and is quick;
// - the evening's arc (its moments' thresholds) and its settings, read leniently.
// Run from the repository root: bash Tools/PartyModeCheck/run.sh
import CoreAudio
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}
func format(_ value: Double, _ digits: Int = 3) -> String { String(format: "%.\(digits)f", value) }
let rate = TrackAnalyzer.sampleRate

/// SplitMix64, so the noise is the same on every run.
struct Random {
    var state: UInt64
    mutating func next() -> Float {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        z ^= z >> 31
        return Float(Double(z >> 11) / Double(1 << 53)) * 2 - 1
    }
}
var random = Random(state: 11)

func note(_ midi: Int) -> Double { 440 * pow(2, Double(midi - 69) / 12) }

/// A song made to a click (as SegueCheck's): a kick on every beat (stronger on the first of the bar),
/// a hi-hat between beats and a chord on every bar, with silence before and after.
func song(bpm: Double, seconds: Double, root: Int, lead: Double = 1.5, tail: Double = 2) -> [Float] {
    let beat = 60 / bpm
    let count = Int((seconds - lead - tail) / beat)
    var x = [Float](repeating: 0, count: Int(seconds * rate))
    let chords = [root, root + 5, root + 7, root]
    for k in 0..<count {
        let t = lead + Double(k) * beat
        let start = Int(t * rate)
        for i in 0..<Int(0.25 * rate) where start + i < x.count {
            let time = Double(i) / rate
            let accent: Double = k % 4 == 0 ? 1.4 : 1
            let sweep: Double = 55 + 90 * exp(-time * 40)
            x[start + i] += Float(0.8 * sin(2 * Double.pi * sweep * time) * exp(-time * 18) * accent)
        }
        let hat = Int((t + beat / 2) * rate)
        for i in 0..<Int(0.05 * rate) where hat + i < x.count {
            x[hat + i] += 0.15 * random.next() * Float(exp(-Double(i) / rate * 60))
        }
        if k % 4 == 0 {
            let chord = chords[(k / 4) % chords.count]
            let pitches = [chord, chord + 4, chord + 7, chord + 12].map(note)
            for i in 0..<Int(4 * beat * rate) where start + i < x.count {
                let time = Double(i) / rate
                var value = 0.0
                for pitch in pitches {
                    value += sin(2 * .pi * pitch * time) + 0.4 * sin(4 * .pi * pitch * time)
                }
                x[start + i] += Float(value * min(1, time / 0.02) * 0.08)
            }
        }
    }
    let peak = x.map { abs($0) }.max() ?? 1
    return x.map { $0 / peak * 0.8 }
}

func sine(_ frequency: Double, seconds: Double, amplitude: Float = 0.4) -> [Float] {
    (0..<Int(seconds * rate)).map { amplitude * Float(sin(2 * .pi * frequency * Double($0) / rate)) }
}

func audio(_ samples: [Float]) -> SegueAudio {
    SegueAudio(left: samples, right: samples, origin: 0, sampleRate: rate)
}

// MARK: Songs

let seconds = 210.0
print("analysing the test songs…")
let samplesA = song(bpm: 124, seconds: seconds, root: 57)
let samplesB = song(bpm: 126, seconds: seconds, root: 60)
let samplesFar = song(bpm: 95, seconds: seconds, root: 62)
guard let a = TrackAnalyzer.analyze(samplesA, sampleRate: rate),
      let b = TrackAnalyzer.analyze(samplesB, sampleRate: rate),
      let far = TrackAnalyzer.analyze(samplesFar, sampleRate: rate) else {
    print("PartyModeCheck: analysis failed")
    exit(1)
}
let songA = audio(samplesA), songB = audio(samplesB), songFar = audio(samplesFar)
// Two tones under every plan, for clicks and loudness: they hold their level, so whatever moves it is the mix.
let toneA = audio(sine(220, seconds: seconds)), toneB = audio(sine(330, seconds: seconds))
let gains: (outgoing: Float, incoming: Float) = (0.8, 0.9)

func request(_ x: TrackAnalysis, _ y: TrackAnalysis, _ phase: PartyPhase?) -> SegueRequest {
    var r = SegueRequest(outgoing: SegueSong(x, voices: nil), incoming: SegueSong(y, voices: nil), earliestExit: 0)
    phase?.apply(to: &r)
    return r
}

func describe(_ decision: SegueDecision) -> String {
    guard let plan = decision.plan else { return "\(decision.level.rawValue) — \(decision.why)" }
    return "\(plan.level.rawValue) \(plan.shape.rawValue), \(plan.bars.map { "\($0) bars, " } ?? "")\(format(plan.length, 1)) s, rate \(format(plan.rate, 4))"
}

// MARK: Off: AutoMix as it is

let request0 = request(a, b, nil)
expect(request0.party == nil, "a request without Modalità serata carries no moment")
let applied = request(a, b, .peak)
let appliedMoment: Bool = applied.party == PartyPhase.peak && applied.length == SegueLength.short
let appliedSpeed: Bool = abs(applied.tuning.maxRateChange - 0.10) < 1e-12
let appliedChoices: Bool = applied.eq && applied.families == nil && applied.harmonic && applied.byEnergy && applied.fadeOnBeat
expect(appliedMoment && appliedSpeed && appliedChoices,
       "a moment sets its length, its speed change, the equaliser and every family on the request")
let ownLevels: [SegueLevel] = SegueLevel.allCases.filter { $0 != .normal }
expect(PartyPhase.warmUp.levels == ownLevels && PartyPhase.floor.levels == ownLevels, "Aperitivo and Pista try the levels in AutoMix's own order")
expect(PartyPhase.peak.levels == [.lockedLong, .lockedShort, .lockedBeat, .hard, .filtered, .simpleFade],
       "Picco tries a cut on the downbeat before a filtered fade")
let farOff = SeguePolicy.decide(request(a, far, nil))
print("124 → 95 without Modalità serata: \(describe(farOff))")
let triedOff = farOff.attempts.map(\.level)
let placesOff = triedOff.compactMap { SegueLevel.allCases.firstIndex(of: $0) }
expect(!triedOff.isEmpty && zip(placesOff, placesOff.dropFirst()).allSatisfy { $0 <= $1 },
       "off, the levels are tried in AutoMix's order (\(triedOff.map(\.rawValue).joined(separator: ", ")))")
// The shapes, windows of every length and pair: off, AutoMix's own; Aperitivo never filters or echoes.
var offShapes = Set<SegueShape>(), warmShapes = Set<SegueShape>()
for step in 0..<200 {
    let exitTime = 60 + Double(step) * 0.731
    for bars in [4, 8, 16, 32] {
        offShapes.insert(SeguePolicy.lockedShapeForCheck(bars: bars, rings: true, energyRise: nil, exitTime: exitTime))
        warmShapes.insert(SeguePolicy.lockedShapeForCheck(bars: bars, rings: true, energyRise: nil, exitTime: exitTime, party: .warmUp))
    }
}
expect(offShapes == [.bassSwap, .threeBand, .filterOpen, .riseOut, .echoTail],
       "off, the shapes are AutoMix's own (\(offShapes.map(\.rawValue).sorted().joined(separator: ", ")))")
expect(warmShapes == [.bassSwap, .threeBand], "Aperitivo passes the bass gently: bass swap or three bands (\(warmShapes.map(\.rawValue).sorted().joined(separator: ", ")))")

// MARK: The moments' choices

expect(SeguePolicy.lockedShapeForCheck(bars: 8, rings: true, energyRise: 4, party: .peak) == .cutOnBeat,
       "Picco, the energy rising: the next song drops in on the downbeat")
expect(SeguePolicy.lockedShapeForCheck(bars: 8, rings: true, energyRise: -4, party: .peak) == .echoTail,
       "Picco, the energy falling: the playing song leaves in an echo")
expect(SeguePolicy.lockedShapeForCheck(bars: 8, rings: false, energyRise: -4, party: .peak) == .riseOut,
       "and without room for the echo's repeats: rising out")
expect(SeguePolicy.lockedShapeForCheck(bars: 16, rings: true, energyRise: 4, party: .floor) == .filterOpen,
       "Pista, the energy rising: the next song's filter opens")
expect([SegueShape.bassSwap, .threeBand].contains(SeguePolicy.lockedShapeForCheck(bars: 16, rings: true, energyRise: 6, party: .warmUp)),
       "Aperitivo, whatever the energy: the bass passed gently")
expect(SeguePolicy.lockedShapeForCheck(bars: 4, rings: true, energyRise: nil, overlapRisk: true, party: .warmUp) == .cutOnBeat,
       "voices that would meet in a short window still cross on the downbeat, in every moment")
let throwsLate = PartyPhase.allCases.contains { $0.filteredShapes.contains(.echoOut) }
expect(!throwsLate && PartyPhase.warmUp.filteredShapes == [.evenFade, .sweepOut] && PartyPhase.peak.filteredShapes.first == .sweepOut,
       "the filtered fades: Picco sweeps out first, Aperitivo fades evenly, and no moment throws a short fade into the echo (its repeats would outlast it)")

// MARK: Each moment's plan

/// What a plan must sound like, played ahead: exact at both ends, no step in speed, no jump in the
/// lanes, no click, no jump in loudness.
func checkRender(_ plan: SeguePlan, outgoing: SegueAudio, incoming: SegueAudio, _ name: String) {
    var music: [Float] = []
    do {
        let result = try SegueRender.mix(plan, a: outgoing, b: incoming, gains: gains) { left, _, count in
            music.append(contentsOf: UnsafeBufferPointer(start: left, count: count))
        }
        expect(result.headDifference == 0 && result.tailDifference == 0,
               "\(name): starts on the playing song's own samples and ends on the next one's, exactly (\(result.headDifference), \(result.tailDifference))")
        expect(result.largestSpeedStep < 1e-4, "\(name): no deck's speed changes in a step (largest \(String(format: "%.1e", result.largestSpeedStep)) per frame)")
        expect(result.jumps == 0, "\(name): the lanes' processing never jumps (\(result.jumps))")
        expect(!music.isEmpty && music.allSatisfy { $0.isFinite && abs($0) < 2 }, "\(name): the sound stays finite and in range")
    } catch {
        expect(false, "\(name): renders (\(error))")
    }
    // The tones: without the echo (its repeats add up, legitimately, past what one tone can move).
    var smooth = plan
    smooth.lanes.removeAll { $0.target == .echo }
    smooth.echoDelay = nil
    var tones: [Float] = []
    do {
        let result = try SegueRender.mix(smooth, a: toneA, b: toneB, gains: gains) { left, _, count in
            tones.append(contentsOf: UnsafeBufferPointer(start: left, count: count))
        }
        expect(result.headDifference == 0 && result.tailDifference == 0, "\(name), on two tones: exact at both ends")
    } catch {
        expect(false, "\(name): renders on two tones (\(error))")
        return
    }
    guard tones.count > Int(rate) else {
        expect(false, "\(name): a mix of two tones (\(tones.count) frames)")
        return
    }
    // From one sample to the next the sound may move no more than the tones themselves can (with room
    // for the filters and for a speed up to 10 % faster): any larger step is a click.
    var largest: Float = 0
    var at = 0
    for i in 1..<tones.count {
        let step = abs(tones[i] - tones[i - 1])
        if step > largest { largest = step; at = i }
    }
    let bound = Float(1.6 * 2 * Double.pi * (220 * Double(gains.outgoing) + 330 * Double(gains.incoming)) * 1.1 * 0.4 / rate)
    expect(largest <= bound, "\(name): no click from start to end (largest step \(format(Double(largest), 4)) at \(format(Double(at) / rate, 2)) s, bound \(format(Double(bound), 4)))")
    // The loudness before, through and after the window, over 100 ms every 50 ms (about what the ear
    // takes in at once: a cut's 30 ms anti-click ramp is part of the cut, not a jump): it may move, never
    // jump.
    let span = Int(0.1 * rate), hop = Int(0.05 * rate)
    var levels: [Double] = []
    var i = 0
    while i + span <= tones.count {
        var sum = 0.0
        for j in i..<(i + span) { sum += Double(tones[j]) * Double(tones[j]) }
        levels.append(10 * log10(max(1e-12, sum / Double(span))))
        i += hop
    }
    var worst = 0.0
    var worstAt = 0
    for k in levels.indices.dropFirst() where abs(levels[k] - levels[k - 1]) > worst {
        worst = abs(levels[k] - levels[k - 1])
        worstAt = k
    }
    expect(levels.count > 20 && worst <= 3,
           "\(name): the loudness never jumps (largest change \(format(worst, 2)) dB in 50 ms, at \(format(Double(worstAt * hop) / rate, 2)) s)")
}

var plans: [PartyPhase: SeguePlan] = [:]
for phase in PartyPhase.allCases {
    let decision = SeguePolicy.decide(request(a, b, phase))
    print("124 → 126, \(phase.rawValue): \(describe(decision))")
    guard let plan = decision.plan else {
        expect(false, "\(phase.rawValue): a plan for two songs close in tempo (\(decision.why))")
        continue
    }
    plans[phase] = plan
    let problems = SegueValidator.problems(plan, outgoingDuration: a.duration, incomingDuration: b.duration)
    expect(problems.isEmpty, "\(phase.rawValue): the plan is valid \(problems)")
    expect(plan.level.isLocked, "\(phase.rawValue): two songs close in tempo are beat-matched (\(plan.level.rawValue))")
    let bars = plan.bars ?? 0
    switch phase {
    case .warmUp:
        expect(bars >= 16, "Aperitivo: a long mix (\(bars) bars)")
    case .floor:
        expect(bars >= 4 && bars <= 16, "Pista: 16 bars at most (\(bars))")
    case .peak:
        expect(bars >= 2 && bars <= 8, "Picco: 8 bars at most (\(bars))")
    }
    expect(phase.lockedShapes(bars: bars, rings: true).contains(plan.shape) || plan.shape == .cutOnBeat,
           "\(phase.rawValue): one of the moment's shapes (\(plan.shape.rawValue))")
    expect(SeguePolicy.decide(request(a, b, phase)).plan == plan, "\(phase.rawValue): the same songs, the same plan")
    checkRender(plan, outgoing: songA, incoming: songB, "\(phase.rawValue) mix")
}
if let warm = plans[.warmUp]?.bars, let peak = plans[.peak]?.bars {
    expect(warm > peak, "the evening goes from long mixes to short ones (\(warm) bars, then \(peak))")
}

// Too far apart in tempo to lock (124 and 95 BPM, 30 %): at the peak a cut on the downbeat wherever
// one can be made, before a filtered fade; every moment's plan still plays without a jump.
var hardOnly = request(a, far, .peak)
hardOnly.families = [.hard]
let cutPossible = SeguePolicy.decide(hardOnly).plan?.level == .hard
for phase in PartyPhase.allCases {
    let decision = SeguePolicy.decide(request(a, far, phase))
    print("124 → 95, \(phase.rawValue): \(describe(decision))")
    expect(!decision.level.isLocked, "\(phase.rawValue): tempos 30 % apart are not beat-matched")
    if phase == .peak {
        if cutPossible {
            expect(decision.level == .hard, "Picco: a cut on the downbeat when the songs are too far apart (\(decision.level.rawValue))")
        } else {
            expect(decision.attempts.contains(where: { $0.level == .hard }) || decision.level == .normal,
                   "Picco: the cut was tried first (\(decision.why))")
        }
    }
    if let plan = decision.plan {
        let problems = SegueValidator.problems(plan, outgoingDuration: a.duration, incomingDuration: far.duration)
        expect(problems.isEmpty, "\(phase.rawValue), far apart: the plan is valid \(problems)")
        checkRender(plan, outgoing: songA, incoming: songFar, "\(phase.rawValue) mix, far apart")
    }
}

// MARK: Every shape a moment can choose

// Whatever the pair picks, every shape the moments can choose plays without a step, a click or a jump:
// on beat-matched windows from 32 bars (Aperitivo's longest) to 4 (Picco's shortest), and the filtered
// fades at their shortest and longest. The windows are placed here, with room after them for an echo.
let compiler = SegueCompiler(tuning: SegueTuning())
let lockedChoices = Set(PartyPhase.allCases.flatMap { $0.lockedShapes(bars: 16, rings: true) + $0.lockedShapes(bars: 4, rings: true) })
let barA = 4 * 60 / 124.0
for bars in [32, 16, 8, 4] {
    for shape in lockedChoices.sorted(by: { $0.rawValue < $1.rawValue }) {
        let lanes = compiler.locked(shape, swap: 0.5, beatShare: 1 / Double(bars * 4), matchA: 1, matchB: 1)
        let echo: Double? = lanes.contains(where: { $0.target == .echo }) ? 60 / 124.0 : nil
        let level: SegueLevel = bars >= 16 ? .lockedLong : .lockedShort
        let plan = SeguePlan(level: level, shape: shape, outgoingStart: 100, incomingStart: 20,
                             rate: 124 / 126.0, length: Double(bars) * barA, bars: bars, tempo: 124, phaseMedian: 0.001, phaseP95: 0.002,
                             lanes: lanes, swap: 0.5, echoDelay: echo)
        let problems = SegueValidator.problems(plan, outgoingDuration: a.duration, incomingDuration: b.duration)
        expect(problems.isEmpty, "\(shape.rawValue) over \(bars) bars: a valid plan \(problems)")
        checkRender(plan, outgoing: songA, incoming: songB, "\(shape.rawValue) over \(bars) bars")
    }
}
let filteredChoices = Set(PartyPhase.allCases.flatMap { $0.filteredShapes })
for length in [4.0, 14.0] {
    for shape in filteredChoices.sorted(by: { $0.rawValue < $1.rawValue }) {
        let lanes = compiler.filtered(shape, matchA: 1, matchB: 1)
        let echo: Double? = lanes.contains(where: { $0.target == .echo }) ? 60 / 124.0 : nil
        let plan = SeguePlan(level: .filtered, shape: shape, outgoingStart: 150, incomingStart: 20, rate: 1, length: length, bars: nil,
                             tempo: nil, phaseMedian: nil, phaseP95: nil, lanes: lanes, swap: SegueTuning().filteredSwap,
                             echoDelay: echo)
        let problems = SegueValidator.problems(plan, outgoingDuration: a.duration, incomingDuration: far.duration)
        expect(problems.isEmpty, "\(shape.rawValue) over \(format(length, 0)) s: a valid plan \(problems)")
        checkRender(plan, outgoing: songA, incoming: songFar, "\(shape.rawValue) over \(format(length, 0)) s")
    }
}

// MARK: The queue's order

func features(_ tempo: Double?, _ camelot: Int?, _ minor: Bool, _ energy: Double?) -> MixFeatures {
    MixFeatures(tempo: tempo, camelot: camelot, minor: minor, energy: energy)
}
func isPermutation(_ order: [Int], _ count: Int) -> Bool { order.count == count && Set(order) == Set(0..<count) }

// Thirty songs of one tempo and key, their energies spread and shuffled: only the evening orders them.
let spread = (0..<30).map { i in
    PartyOrder.Item(position: i, features: features(124, 8, false, -20 + Double((i * 7) % 30) * 0.5), duration: 210)
}
func energies(_ order: [Int]) -> [Double] { order.compactMap { spread[$0].features?.energy } }
func mean(_ x: ArraySlice<Double>) -> Double { x.isEmpty ? 0 : x.reduce(0, +) / Double(x.count) }

let evening = PartyOrder.arrange(spread, arc: .evening(progress: 0, length: 2 * 3600), after: nil)
expect(isPermutation(evening, spread.count), "every song is kept, once")
let eveningEnergy = energies(evening)
print("the evening from its start: \(eveningEnergy.map { format($0, 1) }.joined(separator: " "))")
expect(mean(eveningEnergy[20...]) - mean(eveningEnergy[..<10]) > 5,
       "from its start, the energy rises with the evening (first ten \(format(mean(eveningEnergy[..<10]), 1)) dB, last ten \(format(mean(eveningEnergy[20...]), 1)) dB)")
expect(PartyOrder.arrange(spread, arc: .evening(progress: 0, length: 2 * 3600), after: nil) == evening, "the same songs, the same order")

let peakOrder = PartyOrder.arrange(spread, arc: .moment(.peak), after: nil)
let warmOrder = PartyOrder.arrange(spread, arc: .moment(.warmUp), after: nil)
let peakEnergy = energies(peakOrder), warmEnergy = energies(warmOrder)
expect(isPermutation(peakOrder, spread.count) && isPermutation(warmOrder, spread.count), "a moment keeps every song once too")
expect(mean(peakEnergy[..<6]) > mean(warmEnergy[..<6]) + 5,
       "at the peak the set starts high, at the aperitivo low (first six \(format(mean(peakEnergy[..<6]), 1)) and \(format(mean(warmEnergy[..<6]), 1)) dB)")

// Songs without an analysis, or without their energy, keep their places.
var mixed = spread
mixed[3] = PartyOrder.Item(position: 3, features: nil, duration: nil)
mixed[10] = PartyOrder.Item(position: 10, features: features(124, nil, false, nil), duration: 200)
mixed[29] = PartyOrder.Item(position: 29, features: nil, duration: 180)
let mixedOrder = PartyOrder.arrange(mixed, arc: .evening(progress: 0.4, length: 3600), after: features(124, 8, false, -12))
expect(isPermutation(mixedOrder, mixed.count), "with songs not analysed: every song kept once")
expect(mixedOrder[3] == 3 && mixedOrder[10] == 10 && mixedOrder[29] == 29, "and those songs stay in their places")

// After a song at 124 BPM in 8B, the next one is the song close in tempo and key.
let neighbours = [
    PartyOrder.Item(position: 0, features: features(90, 3, true, -10), duration: 200),
    PartyOrder.Item(position: 1, features: features(125, 8, false, -10), duration: 200),
    PartyOrder.Item(position: 2, features: features(100, 1, true, -10), duration: 200),
]
let fit = PartyOrder.arrange(neighbours, arc: .moment(.warmUp), after: features(124, 8, false, -10))
expect(fit.first == 1, "after 124 BPM in 8B comes 125 BPM in 8B (\(fit.map(String.init).joined(separator: " ")))")

// A long queue is put in order quickly.
var lcg: UInt64 = 5
func nextUnit() -> Double {
    lcg = lcg &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
    return Double(lcg >> 11) / Double(1 << 53)
}
var long: [PartyOrder.Item] = []
for i in 0..<200 {
    let tempo = 90 + 50 * nextUnit()
    let camelot = 1 + Int(nextUnit() * 12) % 12
    let minor = nextUnit() < 0.5
    let energy = -22 + 16 * nextUnit()
    let known: MixFeatures? = i % 9 == 0 ? nil : features(tempo, camelot, minor, energy)
    long.append(PartyOrder.Item(position: i, features: known, duration: 150 + 120 * nextUnit()))
}
let started = Date()
let longOrder = PartyOrder.arrange(long, arc: .evening(progress: 0.2, length: 3 * 3600), after: nil)
let took = Date().timeIntervalSince(started)
expect(isPermutation(longOrder, long.count), "200 songs: every one kept once")
expect(long.indices.filter { $0 % 9 == 0 }.allSatisfy { longOrder[$0] == $0 }, "200 songs: the ones not analysed stay in their places")
expect(took < 1, "200 songs put in order in \(format(took * 1000, 1)) ms")
expect(PartyOrder.arrange(long, arc: .evening(progress: 0.2, length: 3 * 3600), after: nil) == longOrder, "and the same order every time")

// MARK: The evening's arc and its settings

expect(PartyMode.phase(progress: 0) == .warmUp && PartyMode.phase(progress: 0.29) == .warmUp, "the first 30 % of the evening: Aperitivo")
expect(PartyMode.phase(progress: 0.3) == .floor && PartyMode.phase(progress: 0.74) == .floor, "then Pista to 75 %")
expect(PartyMode.phase(progress: 0.75) == .peak && PartyMode.phase(progress: 1) == .peak, "then Picco, to the end")
let now = Date(timeIntervalSince1970: 2_000_000_000)
expect(PartyMode.progress(start: nil, hours: 2, now: now) == 0, "an evening not started is at its start")
expect(abs(PartyMode.progress(start: now.addingTimeInterval(-3600), hours: 2, now: now) - 0.5) < 1e-9, "an hour into two: halfway")
expect(PartyMode.progress(start: now.addingTimeInterval(-5 * 3600), hours: 2, now: now) == 1, "past its hours it stays at its end")
expect(PartyMode.progress(start: now.addingTimeInterval(3600), hours: 2, now: now) == 0, "a start in the future (a clock changed) is its start")
var chosen = PartyMode.Settings()
chosen.automatic = false
chosen.phase = .peak
chosen.start = now.addingTimeInterval(-60)
expect(PartyMode.phase(chosen, now: now) == .peak, "a moment chosen by hand stays whatever the time")
chosen.automatic = true
expect(PartyMode.phase(chosen, now: now) == .warmUp, "following the evening, a minute in: Aperitivo")
var targets: [Double] = []
for song in 0..<60 {
    for progress in [0.0, 0.5, 1.0] { targets.append(PartyMode.targetEnergy(progress: progress, song: song)) }
    for phase in PartyPhase.allCases { targets.append(PartyMode.targetEnergy(phase: phase, song: song)) }
}
expect(targets.allSatisfy { $0 >= 0 && $0 <= 1 }, "the energy asked for stays between 0 and 1")

let suite = "seaglass.party-mode-check.\(UUID().uuidString)"
if let defaults = UserDefaults(suiteName: suite) {
    let fresh = PartyMode.Settings.read(defaults)
    expect(fresh == PartyMode.Settings(), "nothing stored: off, following a two-hour evening, the queue reordered")
    expect(!fresh.on, "off unless turned on")
    defaults.set("tonight", forKey: PartyMode.hoursKey)
    defaults.set("rave", forKey: PartyMode.phaseKey)
    defaults.set("yes", forKey: PartyMode.onKey)
    defaults.set(-5.0, forKey: PartyMode.startKey)
    let odd = PartyMode.Settings.read(defaults)
    expect(odd == PartyMode.Settings(), "values of the wrong kind are read as the defaults")
    defaults.set(7, forKey: PartyMode.hoursKey)
    expect(PartyMode.Settings.read(defaults).hours == 2, "hours out of the choices: two")
    defaults.set(3, forKey: PartyMode.hoursKey)
    defaults.set(PartyPhase.peak.rawValue, forKey: PartyMode.phaseKey)
    defaults.set(true, forKey: PartyMode.onKey)
    defaults.set(false, forKey: PartyMode.automaticKey)
    defaults.set(false, forKey: PartyMode.reorderKey)
    defaults.set(now.timeIntervalSince1970, forKey: PartyMode.startKey)
    let stored = PartyMode.Settings.read(defaults)
    var expected = PartyMode.Settings()
    expected.on = true
    expected.hours = 3
    expected.phase = .peak
    expected.automatic = false
    expected.reorder = false
    expected.start = now
    expect(stored == expected, "what was stored is read back")
    defaults.removePersistentDomain(forName: suite)
} else {
    expect(false, "a settings suite for the check")
}

if failures > 0 {
    print("PartyModeCheck: \(failures) failed")
    exit(1)
}
print("PartyModeCheck passed")
