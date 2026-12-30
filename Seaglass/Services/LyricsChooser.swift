import Combine
import Foundation

/// "Fonte del testo": the versions of the playing song's lyrics, and the one the user picked. The pick is
/// remembered (`LyricsService.choose`) and used by the player from the song's next lookup; until then it is
/// shown in place of the lyrics the player already loaded. Every lyric on screen comes from here, "Tempo del
/// testo" (see `LyricsDelays`) included.
@MainActor
final class LyricsChooser: ObservableObject {
    static let shared = LyricsChooser()

    /// The sheet with the versions is open.
    @Published var isOpen = false
    /// The page where the user writes the lyrics is open, in the sheet.
    @Published var isEditing = false
    /// Every version found of `track`'s lyrics; nil while they are looked for.
    @Published private(set) var versions: [LyricsVersion]?
    /// The version picked for `track`; nil when Seaglass chooses.
    @Published private(set) var chosen: String?
    /// Picked since launch, by song.
    @Published private var picked: [String: LyricsState] = [:]

    /// The song and lines of "Condividi una strofa" while its sheet is open: kept here, over the lyrics, so the
    /// next song doesn't close or change it.
    @Published var sharing: VerseSource?

    private(set) var track: Track?
    /// The lyrics the player had for `track`: it goes on to other songs while the sheet is open.
    private var loaded: LyricsState = .loading
    private var search: Task<Void, Never>?

    /// How much later each song's lyrics come, as read or set since launch.
    private var delays: [String: TimeInterval] = [:]

    private init() {}

    /// The lyrics to show for `track`, for which the player loaded `loaded`.
    func lyrics(for track: Track?, _ loaded: LyricsState) -> LyricsState {
        guard let track else { return loaded }
        return asWritten(for: track, loaded).delayed(by: delay(of: track))
    }

    /// The same, with the times they were written with.
    func asWritten(for track: Track?, _ loaded: LyricsState) -> LyricsState {
        track.flatMap { picked[$0.id] } ?? loaded
    }

    /// The lyrics of `track`, the sheet's song, as they were written, while the player plays `playing` and has `lyrics`.
    func shown(playing: Track?, _ lyrics: LyricsState) -> LyricsState {
        if playing?.id == track?.id { loaded = lyrics }
        return asWritten(for: track, loaded)
    }

    func delay(of track: Track) -> TimeInterval {
        if let known = delays[track.id] { return known }
        let saved = LyricsDelays()[track.id]
        delays[track.id] = saved
        return saved
    }

    func setDelay(_ seconds: TimeInterval, of track: Track) {
        objectWillChange.send()
        LyricsDelays()[track.id] = seconds
        delays[track.id] = LyricsDelays()[track.id]
    }

    /// Opens the sheet for `track`, looking for its versions unless they're known already. None found is
    /// looked for again: the connection may have been missing.
    func open(for track: Track, editing: Bool = false) {
        isOpen = true
        isEditing = editing
        guard self.track?.id != track.id || (versions?.isEmpty != false && search == nil) else { return }
        self.track = track
        loaded = .loading
        versions = nil
        chosen = Preferences.lyricsChoice(for: track.id)
        search?.cancel()
        search = Task {
            let found = await LyricsService.shared.versions(of: track)
            guard !Task.isCancelled else { return }
            versions = found
            search = nil
        }
    }

    /// Shows `version` now and whenever the song plays; nil: Seaglass chooses again.
    func choose(_ version: LyricsVersion?) {
        guard let track else { return }
        chosen = version?.id
        LyricsService.shared.choose(version, for: track)
        if let version {
            show(version.state, for: track)
        } else {
            Task {
                let found = await LyricsService.shared.lyrics(for: track)
                // Something else was picked meanwhile.
                if self.track?.id != track.id || chosen == nil { show(found, for: track) }
            }
        }
    }

    /// Keeps `text`, typed over the lyrics `state`, as the user's own, and shows it.
    func write(_ text: String, over state: LyricsState, for track: Track) {
        guard let written = LyricsEditing.corrected(state, text) else { return }
        LyricsService.shared.write(written, for: track)
        if self.track?.id == track.id {
            chosen = LyricsVersion.own
            versions = [.written(written)] + (versions ?? []).filter { $0.id != LyricsVersion.own }
        }
        show(written, for: track)
    }

    /// Deletes the lyrics the user wrote: Seaglass chooses again.
    func removeOwn(of track: Track) {
        LyricsService.shared.write(nil, for: track)
        guard self.track?.id == track.id else { return }
        versions?.removeAll { $0.id == LyricsVersion.own }
        choose(nil)
    }

    /// The version shown, given the lyrics on screen as they were written.
    func current(showing state: LyricsState) -> LyricsVersion? {
        versions?.first { $0.id == chosen } ?? versions?.first { $0.state == state }
    }

    /// "Prova un'altra fonte": the version after the one shown, round and round.
    func tryAnother(showing state: LyricsState) {
        guard let versions, !versions.isEmpty else { return }
        let position = versions.firstIndex { $0 == current(showing: state) } ?? -1
        choose(versions[(position + 1) % versions.count])
    }

    private func show(_ state: LyricsState, for track: Track) {
        picked[track.id] = state
        // The translation is of the lyrics on screen.
        guard PlayerController.shared.current?.id == track.id else { return }
        if case .synced(let lines) = state { LyricsTranslator.shared.show(lines) } else { LyricsTranslator.shared.show([]) }
    }
}
