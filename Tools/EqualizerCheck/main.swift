// Checks the equalizer's filters: each band reaches its gain where it should, the presets stay in
// range, the preamp keeps boosts from clipping, and every filter is stable. Also the curves saved under
// a name: read back as written, and whatever can't be read left out without losing the rest.
// Run from the repository root: bash Tools/EqualizerCheck/run.sh
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

func close(_ value: Double, _ target: Double, within tolerance: Double) -> Bool {
    abs(value - target) <= tolerance
}

for sampleRate in [44_100.0, 48_000.0] {
    // Peaks reach their full gain at their own frequency.
    for band in 1...4 {
        let frequency = EqualizerBands.frequencies[band]
        for gain: Float in [-12, -6, 6, 12] {
            let response = EqualizerDesign.section(band: band, gain: gain, sampleRate: sampleRate)
                .response(at: frequency, sampleRate: sampleRate)
            expect(close(response, Double(gain), within: 0.01),
                   "\(Int(sampleRate)) Hz: \(Int(frequency)) Hz band at \(gain) dB gives \(String(format: "%.2f", response)) dB")
        }
    }
    // Shelves give half their gain at the corner and nearly all of it beyond.
    let low = EqualizerDesign.section(band: 0, gain: 8, sampleRate: sampleRate)
    expect(close(low.response(at: 60, sampleRate: sampleRate), 4, within: 0.05), "low shelf: half the gain at 60 Hz")
    expect(close(low.response(at: 15, sampleRate: sampleRate), 8, within: 0.4), "low shelf: full gain at 15 Hz")
    expect(close(low.response(at: 2_000, sampleRate: sampleRate), 0, within: 0.1), "low shelf: nothing at 2 kHz")
    let high = EqualizerDesign.section(band: 5, gain: -8, sampleRate: sampleRate)
    expect(close(high.response(at: 15_000, sampleRate: sampleRate), -4, within: 0.05), "high shelf: half the gain at 15 kHz")
    expect(close(high.response(at: 1_000, sampleRate: sampleRate), 0, within: 0.1), "high shelf: nothing at 1 kHz")

    // AutoMix's high-pass: half the power at its corner, nothing above, a lot below.
    let highPass = Biquad.highPass(frequency: 400, sampleRate: sampleRate)
    expect(close(highPass.response(at: 400, sampleRate: sampleRate), -3.01, within: 0.05), "high-pass: -3 dB at 400 Hz")
    expect(close(highPass.response(at: 4_000, sampleRate: sampleRate), 0, within: 0.1), "high-pass: nothing at 4 kHz")
    expect(highPass.response(at: 40, sampleRate: sampleRate) < -38, "high-pass: about -40 dB at 40 Hz")

    // Every section of every preset is stable: both poles inside the unit circle.
    for preset in EqualizerPreset.allCases {
        guard let gains = preset.gains else { continue }
        for (band, gain) in gains.enumerated() {
            let filter = EqualizerDesign.section(band: band, gain: gain, sampleRate: sampleRate)
            let stable = abs(filter.a2) < 1 && abs(filter.a1) < 1 + filter.a2
            if !stable { expect(false, "\(preset.rawValue) band \(band) is unstable") }
        }
    }
}

// Flat changes nothing; a gain of 0 is no filter at all.
expect(EqualizerDesign.section(band: 2, gain: 0, sampleRate: 44_100) == .identity, "0 dB is no filter")
for frequency in [30.0, 250, 1_000, 8_000, 18_000] {
    let response = EqualizerDesign.response(gains: EqualizerPreset.flat.gains!, at: frequency)
    expect(close(response, 0, within: 0.001), "flat at \(Int(frequency)) Hz: \(response) dB")
}

// Presets: six bands within ±12 dB, and with the preamp no frequency goes above 0 dB by more
// than the overlap of neighbouring bands allows.
for preset in EqualizerPreset.allCases {
    guard let gains = preset.gains else {
        expect(preset == .custom, "only the custom preset has no gains")
        continue
    }
    expect(gains.count == EqualizerBands.count && gains.allSatisfy { abs($0) <= EqualizerBands.limit },
           "\(preset.rawValue): six gains within ±\(Int(EqualizerBands.limit)) dB")
    let peak = stride(from: 20.0, through: 20_000, by: 10).map {
        EqualizerDesign.response(gains: gains, at: $0)
    }.max() ?? 0
    expect(peak < 2.5, "\(preset.rawValue): loudest frequency \(String(format: "%+.2f", peak)) dB after the preamp")
}
expect(Set(EqualizerPreset.allCases.map(\.title)).count == EqualizerPreset.allCases.count, "preset names are distinct")

// Saved presets ("I tuoi preset"): kept as JSON, read back as written; what can't be read is left out
// without losing the rest.
let made = UserEqualizerPreset(name: "  Auto  ", gains: [3, -2.26, 40, .nan, 1])
let madeGains: [Float] = [3, -2.5, 12, 0, 1, 0]
expect(made.name == "Auto" && made.gains == madeGains,
       "a saved curve keeps six gains in range, in half decibels, and its name without spaces (\(made.gains))")
let longName = String(repeating: "a", count: 60)
expect(UserEqualizerPreset.cleaned(longName)?.count == UserEqualizerPreset.maxNameLength && UserEqualizerPreset.cleaned("   ") == nil,
       "a name is at most 40 characters, and a blank one isn't taken")
let twoPresets = [made, UserEqualizerPreset(name: "Treno", gains: [1, 1, 1, 1, 1, 1])]
expect(UserEqualizerPreset.decode(UserEqualizerPreset.encode(twoPresets)) == twoPresets, "saved curves read back as written")
expect(twoPresets[0].id != twoPresets[1].id, "each saved curve has its own id")
let unreadable: [Data?] = [nil, Data("not json".utf8), Data("{}".utf8)]
expect(unreadable.allSatisfy { UserEqualizerPreset.decode($0).isEmpty }, "stored data that isn't a list gives no curves, not a crash")
let mixed = Data("""
[{"id":"a","name":"Uno","gains":[1,2,3,4,5,6]},{"id":"a","name":"Doppio","gains":[]},{"name":"Senza id"},
 {"id":"b","name":"Strano","gains":"x"},{"id":"c","name":"Corto","gains":[2]},{"id":"d","name":"  "},42]
""".utf8)
let readBack = UserEqualizerPreset.decode(mixed)
let readIDs: [String] = readBack.map(\.id)
let flatGains: [Float] = [0, 0, 0, 0, 0, 0], shortGains: [Float] = [2, 0, 0, 0, 0, 0]
expect(readIDs == ["a", "b", "c"] && readBack[1].gains == flatGains && readBack[2].gains == shortGains,
       "an odd entry is left out or made flat, the others kept (\(readIDs))")
let firstName = UserEqualizerPreset.suggestedName(after: [])
let secondName = UserEqualizerPreset.suggestedName(after: [UserEqualizerPreset(name: firstName, gains: [])])
expect(firstName != secondName && !firstName.isEmpty, "a new curve is offered a name not taken (\(firstName), then \(secondName))")

print(failures == 0 ? "EqualizerCheck: all checks passed" : "EqualizerCheck: \(failures) failed")
exit(failures == 0 ? 0 : 1)
