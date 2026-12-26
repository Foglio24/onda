import Foundation

/// How a player that is not where the room is gets there, asked a few times a second: by jumping, and only when
/// something has just happened to it (the song was loaded, or stopped for the network). Songs then stay together by
/// themselves: two devices' clocks part by about a hundredth of a second in a song.
///
/// Not as on Android and Windows, which catch up by playing 2 % faster or slower: here a change of speed is itself
/// heard as a jump (AVPlayer's time moves by 20–40 ms, see `SegueSession`; Seaglass's engine sets its output up
/// again), so a few hundredths are left as they are, which aren't heard as two songs.
struct RoomSync {
    /// Close enough, in seconds: left alone.
    static let near = 0.06
    /// So far that it is put right even when nothing explains it.
    private static let far = 0.5
    /// Readings waver (the sound card's, mostly): decided on the middle one of the last few.
    private static let readings = 5
    private static let needed = 3
    /// Jumps in a row at a song's start, each more exact than the last (see `jumpTakes`), and later on.
    private static let first = 3
    private static let again = 2
    /// Seconds between two corrections later on, doubled each time one was needed again soon.
    private static let shortestPause = 3.0
    private static let longestPause = 60.0
    /// The same for a small drift that nothing explains.
    private static let calm = 20.0
    /// Seconds in its place before that is believed, at a start. Seaglass's engine learns its output's delay a moment after it
    /// starts, so what it says at first can be a little ahead of what is heard: taken at its word, it stayed about
    /// 0.09 s behind for `calm` after every pause.
    private static let steady = 1.5

    private var drifts: [Double] = []
    private var jumpsLeft = 0
    /// It stopped since it was last in its place.
    private var stopped = false
    /// It has just started, and since when it has been in its place.
    private var starting = false
    private var nearSince: Double?
    private var jumped = -Double.infinity
    private var pause = Self.shortestPause
    /// How long a jump takes to be heard here, learned from the last ones, and whether the last is still to be judged.
    private var jumpTakes = 0.0
    private var judging = false

    /// A song has just been loaded or started again, or the room went elsewhere: it is put in its place at once.
    mutating func loaded() {
        drifts = []
        jumpsLeft = Self.first
        judging = false
        starting = true
        nearSince = nil
    }

    /// At `here` (seconds) the room is at `expected` and the player at `actual`, or not playing yet (nil). Returns
    /// where to jump to, when it has to.
    mutating func step(here: Double, expected: Double, actual: Double?) -> Double? {
        guard let actual else {
            drifts = []
            stopped = true
            nearSince = nil
            return nil
        }
        drifts.append(actual - expected)
        if drifts.count > Self.readings { drifts.removeFirst() }
        guard drifts.count >= Self.needed else { return nil }
        let last = drifts.suffix(drifts.count % 2 == 0 ? drifts.count - 1 : drifts.count).sorted()
        let drift = last[last.count / 2]
        if judging {
            judging = false
            jumpTakes = min(3, max(0, jumpTakes - drift))
        }
        guard abs(drift) > Self.near else {
            let since = nearSince ?? here
            nearSince = since
            if !starting || here - since >= Self.steady {
                jumpsLeft = 0
                stopped = false
                starting = false
            }
            return nil
        }
        nearSince = nil
        if jumpsLeft == 0 {
            let since = here - jumped
            if since > 2 * Self.longestPause { pause = Self.shortestPause }
            guard since >= (stopped || abs(drift) > Self.far ? pause : max(pause, Self.calm)) else { return nil }
            if since < Self.longestPause { pause = min(pause * 2, Self.longestPause) }
            jumpsLeft = Self.again
            starting = false
        }
        jumpsLeft -= 1
        stopped = false
        jumped = here
        judging = true
        drifts = []
        return expected + jumpTakes
    }
}
