import Foundation

extension EngineBars {
    /// A song's bars from AutoMix's analysis: the model's beats, or the steady grid where it has one. Nil for a
    /// song without a clear beat, which has no loops to cut.
    init?(_ analysis: TrackAnalysis) {
        let song = SegueSong(analysis, voices: nil)
        guard song.fromModel || analysis.isGridLocked, !song.barStarts.isEmpty else { return nil }
        // Made to a click, the grid's beat is the finest measure there is of it: it comes from the whole song. Not
        // when it counts twice or half as many beats as the model hears.
        let isSteady = analysis.isGridLocked && abs(analysis.beatLength / song.beatPeriod - 1) < 0.02
        self.init(beats: song.fromModel ? song.beats : (0..<analysis.beatCount).map { analysis.beatTime($0) },
                  starts: song.barStarts, beat: isSteady ? analysis.beatLength : song.beatPeriod,
                  gridStart: isSteady ? analysis.gridStart : nil, end: analysis.soundEnd)
    }
}
