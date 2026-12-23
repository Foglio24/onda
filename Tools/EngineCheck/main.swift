// Checks the Seaglass engine's core (Seaglass/Player/Engine) on sounds made here:
//  - every sample of a song comes out as it is in its file, at any level, and at another rate cleanly;
//  - songs follow each other on the exact sample; an AutoMix mix is entered and left without a jump,
//    even when its file starts a few milliseconds off; a crossfade never clips;
//  - seeks, pauses, the karaoke's parts and their volumes, a file read too slowly: no click;
//  - a stretch of a song that goes round and round: every round the same length, no click;
//  - the reverb and the echo: nothing at all when off, no click, never over full scale;
//  - an episode or a song too long to be decoded whole: any place of it on the exact sample, a slow or broken
//    network waited for;
//  - the songs around the listener: the remix as they play, made ahead and taken back at a pause or a seek;
//  - the engine itself, playing in real time to a stand-in for the output: the times it tells, the next
//    song, changes of route, failures, and a long run of random orders.
// Run from the repository root: bash Tools/EngineCheck/run.sh
import Foundation

setvbuf(stdout, nil, _IOLBF, 0)
let started = Date()
let part = CommandLine.arguments.dropFirst().first
if part == nil || part == "--core-only" {
    try checkReader()
    checkGapless()
    checkAutoMix()
    checkCrossfade()
    checkSeekAndPause()
    checkKaraoke()
    checkStarving()
    checkFollow()
}
if part == nil || part == "--core-only" || part == "--loops-only" {
    checkLoop()
    checkBars()
    checkTwoAndOne()
}
if part == nil || part == "--core-only" || part == "--effects-only" { checkEffects() }
if part == nil || part == "--long-only" { checkLongFile() }
Task { @MainActor in
    if part == nil || part == "--late-only" { await checkLongOnEngine() }
    if part == nil || part == "--around-only" { await checkAround() }
    if part == nil || part == "--steps-only" || part == "--random-only" { await checkEngine() }
    print(failures == 0 ? "\nAll engine checks passed (\(format(Date().timeIntervalSince(started), 0)) s)" : "\n\(failures) FAILED")
    exit(failures == 0 ? 0 : 1)
}
dispatchMain()
