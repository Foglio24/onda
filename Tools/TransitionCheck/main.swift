// Checks which transitions play and for how long (Seaglass/Models/SongTransition.swift).
// Run from the repository root: bash Tools/TransitionCheck/run.sh
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

typealias Rules = TransitionRules
let states = SongTransition.allCases.flatMap { chosen in
    [true, false].flatMap { party in [true, false].map { (chosen: chosen, party: party, unlocked: $0) } }
}

// What plays, which is also what the settings show.
expect(Rules.playing(chosen: .crossfade, partyOn: false, autoMixUnlocked: true) == .crossfade, "a crossfade chosen: a crossfade")
expect(Rules.playing(chosen: .crossfade, partyOn: true, autoMixUnlocked: true) == .autoMix, "the evening on: AutoMix")
expect(Rules.playing(chosen: .crossfade, partyOn: true, autoMixUnlocked: false) == .crossfade, "the evening on without Premium: what is chosen")
expect(Rules.playing(chosen: .autoMix, partyOn: false, autoMixUnlocked: false) == .crossfade, "AutoMix without Premium: a crossfade")

// Chosen in the settings, it plays: from every state, for every choice there can be. Until 1.53.2 AutoMix
// went on after "Dissolvenza incrociata" was chosen, with Modalità serata left on.
for state in states {
    for value in SongTransition.allCases where value != .autoMix || state.unlocked {
        let party = state.party && Rules.partyStaysOn(choosing: value)
        let playing = Rules.playing(chosen: value, partyOn: party, autoMixUnlocked: state.unlocked)
        expect(playing == value, "\(state.chosen), evening \(state.party), Premium \(state.unlocked), \(value) chosen: plays \(playing)")
    }
}
expect(Rules.partyStaysOn(choosing: .autoMix), "AutoMix chosen: the evening, which is AutoMix's, goes on")

// The queue's AutoMix switch, off: a crossfade chosen before the evening was turned on comes back.
expect(Rules.chosen(afterAutoMix: true, from: .crossfade) == .autoMix, "the queue's switch on: AutoMix")
expect(Rules.chosen(afterAutoMix: false, from: .autoMix) == .off, "off from AutoMix: no transitions")
expect(Rules.chosen(afterAutoMix: false, from: .crossfade) == .crossfade, "off with the evening on over a crossfade: the crossfade")
expect(Rules.chosen(afterAutoMix: false, from: .off) == .off, "off with nothing chosen: nothing")

// The seconds chosen.
for seconds in stride(from: 1.0, through: 12, by: 1) {
    expect(Rules.crossfade(playing: .crossfade, seconds: seconds, playlistMix: false) == seconds, "\(Int(seconds)) s chosen: \(Int(seconds)) s")
}
expect(Rules.crossfade(playing: .crossfade, seconds: 9, playlistMix: true) == 9, "a playlist's Mix without a mix for two songs: the seconds chosen")
expect(Rules.crossfade(playing: .off, seconds: 9, playlistMix: true) == 5, "with no transitions chosen, a short one")
expect(Rules.crossfade(playing: .autoMix, seconds: 9, playlistMix: false) == 5, "AutoMix without a mix: a short one")
expect(Rules.crossfade(playing: .off, seconds: 9, playlistMix: false) == 0, "none chosen: none")
expect(Rules.crossfade(playing: .crossfade, seconds: 0, playlistMix: false) == 1, "never less than a second")

print(failures == 0 ? "\nAll transition checks passed" : "\n\(failures) failed")
exit(failures == 0 ? 0 : 1)
