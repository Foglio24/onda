import AppIntents

/// What Siri, the Shortcuts app and Spotlight can ask Seaglass without setting anything up. The phrases, in every
/// language, are in `AppShortcuts.strings`: Siri wants the app's name in each of them.
struct SeaglassShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: PlayMusicIntent(), phrases: [
            "Riproduci musica su \(.applicationName)",
            "Riproduci un brano su \(.applicationName)",
        ], shortTitle: "Riproduci musica", systemImageName: "play.fill")
        AppShortcut(intent: PlayOwnPlaylistIntent(), phrases: [
            "Riproduci la playlist \(\.$playlist) su \(.applicationName)",
            "Riproduci \(\.$playlist) su \(.applicationName)",
            "Riproduci una playlist su \(.applicationName)",
        ], shortTitle: "Riproduci una playlist", systemImageName: "music.note.list")
        AppShortcut(intent: PlayLikedIntent(), phrases: [
            "Riproduci i miei preferiti su \(.applicationName)",
        ], shortTitle: "Preferiti", systemImageName: "heart.fill")
        AppShortcut(intent: PlayMyRadioIntent(), phrases: [
            "Avvia la mia radio su \(.applicationName)",
        ], shortTitle: "Radio", systemImageName: "dot.radiowaves.left.and.right")
        AppShortcut(intent: IdentifySongIntent(), phrases: [
            "Riconosci un brano con \(.applicationName)",
        ], shortTitle: "Riconosci un brano", systemImageName: "shazam.logo.fill")
    }
}

/// Asks what to play, when it wasn't said: the phrases can't hold any words, only the library's playlists.
struct PlayMusicIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Riproduci musica"
    static let description = IntentDescription("Riproduce un brano, un artista o una playlist su Seaglass.")

    @Parameter(title: "Cosa vuoi ascoltare?", requestValueDialog: "Cosa vuoi ascoltare?")
    var words: String

    init() {}

    static var parameterSummary: some ParameterSummary { Summary("Riproduci \(\.$words)") }

    @MainActor
    func perform() async throws -> some IntentResult {
        try await SiriPlayer.play(SiriRequest(name: words))
        return .result()
    }
}

struct PlayOwnPlaylistIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Riproduci una playlist"

    @Parameter(title: "Playlist", requestValueDialog: "Quale playlist?")
    var playlist: PlaylistEntity

    init() {}

    static var parameterSummary: some ParameterSummary { Summary("Riproduci \(\.$playlist)") }

    @MainActor
    func perform() async throws -> some IntentResult {
        try await SiriPlayer.play(SiriRequest(kind: .playlist, name: playlist.name))
        return .result()
    }
}

struct PlayLikedIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Preferiti"

    init() {}

    @MainActor
    func perform() async throws -> some IntentResult {
        await QuickStart.favourites.play()
        return .result()
    }
}

struct PlayMyRadioIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Radio"

    init() {}

    @MainActor
    func perform() async throws -> some IntentResult {
        await QuickStart.radio.play()
        return .result()
    }
}

/// Opens Seaglass, which listens: the microphone is only used with the app on the screen.
struct IdentifySongIntent: AppIntent {
    static let title: LocalizedStringResource = "Riconosci un brano"
    static let openAppWhenRun = true

    init() {}

    @MainActor
    func perform() async throws -> some IntentResult {
        AppRouter.shared.openRecognition()
        return .result()
    }
}

/// One of the library's playlists, for the phrases that name it.
struct PlaylistEntity: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Playlist"
    static let defaultQuery = PlaylistEntityQuery()

    let id: UUID
    let name: String

    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(name)") }
}

struct PlaylistEntityQuery: EntityStringQuery {
    @MainActor
    func entities(for identifiers: [UUID]) async throws -> [PlaylistEntity] {
        identifiers.compactMap { Library.shared.playlist($0) }.map { PlaylistEntity(id: $0.id, name: $0.name) }
    }

    @MainActor
    func entities(matching string: String) async throws -> [PlaylistEntity] {
        let key = SiriRequest.key(string)
        return try await suggestedEntities().filter { SiriRequest.key($0.name).contains(key) }
    }

    /// The ones opened last come first: Siri learns only so many.
    @MainActor
    func suggestedEntities() async throws -> [PlaylistEntity] {
        PlaylistUsage.sorted(Library.shared.playlists).filter { !$0.tracks.isEmpty }.map { PlaylistEntity(id: $0.id, name: $0.name) }
    }
}
