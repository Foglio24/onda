import Foundation

var failures = 0
func expect(_ value: @autoclosure () -> Bool, _ message: String) {
    if value() { print("ok   \(message)") }
    else { failures += 1; print("FAIL \(message)") }
}
func near(_ a: Float, _ b: Double) -> Bool { abs(Double(a) - b) < 0.001 }
func decibels(_ gain: Float) -> Double { 20 * log10(Double(gain)) }

// Normal: YouTube's -14 LUFS, as "Volume uniforme" always did.
expect(VolumeLevel.normal.gain(forDecibels: nil) == 1, "normal: a song YouTube didn't measure plays as it is")
expect(VolumeLevel.normal.gain(forDecibels: -3) == 1, "normal: a quieter song isn't raised")
expect(near(VolumeLevel.normal.gain(forDecibels: 6), pow(10, -6.0 / 20)), "normal: 6 dB over the reference is lowered by 6 dB")
expect(near(VolumeLevel.normal.gain(forDecibels: 30), pow(10, -20.0 / 20)), "normal: at most 20 dB counted")

// Loud: -11 LUFS, 3 dB louder than normal for loud songs, never above the song's own level.
expect(near(VolumeLevel.loud.gain(forDecibels: 6), pow(10, -3.0 / 20)), "loud: 6 dB over the reference is lowered by 3 dB")
expect(VolumeLevel.loud.gain(forDecibels: 2) == 1, "loud: a song between -14 and -11 LUFS plays as it is")
expect(VolumeLevel.loud.gain(forDecibels: nil) == 1, "loud: an unmeasured song plays as it is")

// Quiet: -19 LUFS, 5 dB below normal, unmeasured songs lowered too.
expect(near(VolumeLevel.quiet.gain(forDecibels: 6), pow(10, -11.0 / 20)), "quiet: 6 dB over the reference is lowered by 11 dB")
expect(near(VolumeLevel.quiet.gain(forDecibels: nil), pow(10, -5.0 / 20)), "quiet: an unmeasured song counts as at the reference")
expect(VolumeLevel.quiet.gain(forDecibels: -6) == 1, "quiet: a song already under -19 LUFS isn't raised")

// The levels are in order for every song, and never above 1 (no clipping).
for value in stride(from: -10.0, through: 25.0, by: 0.5) {
    let loud = VolumeLevel.loud.gain(forDecibels: value)
    let normal = VolumeLevel.normal.gain(forDecibels: value)
    let quiet = VolumeLevel.quiet.gain(forDecibels: value)
    if !(loud >= normal && normal >= quiet && loud <= 1 && quiet > 0) {
        expect(false, "levels in order at \(value) dB")
    }
}
expect(abs(decibels(VolumeLevel.quiet.gain(forDecibels: 4)) + VolumeLevel.quiet.lowering(forDecibels: 4)) < 0.01,
       "the song's details say the lowering that plays")
expect(VolumeLevel.loud.lowering(forDecibels: 1) == 0, "nothing lowered is shown as left as it is")
expect(VolumeLevel(rawValue: "quiet") == .quiet && VolumeLevel(rawValue: "louder") == nil, "stored values read back, unknown ones don't")

if failures > 0 {
    print("\(failures) failed")
    exit(1)
}
print("All volume level checks passed")
