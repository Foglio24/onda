import UIKit
#if canImport(Intents) && !targetEnvironment(macCatalyst)
import Intents
#endif

/// "Riproduci … su Seaglass" said to Siri in any words, and the car's "Chiedi a Siri" row (`CarScreen`): SiriKit's
/// own request to play something, which wants Apple's Siri permission. Only the version Apple signs has it, and only
/// that one declares it (`Tools/TestFlight/carplay.py`): the others have the phrases of `SeaglassShortcuts`.
final class SeaglassDelegate: NSObject, UIApplicationDelegate {
    /// The app declares SiriKit's request: CarPlay stops an app that shows its row without it.
    static let hasSiri = (Bundle.main.object(forInfoDictionaryKey: "INIntentsSupported") as? [String])?.contains("INPlayMediaIntent") == true

    #if canImport(Intents) && !targetEnvironment(macCatalyst)
    @MainActor private lazy var siri = SiriMedia()

    func application(_ application: UIApplication, handlerFor intent: INIntent) -> Any? {
        intent is INPlayMediaIntent ? siri : nil
    }
    #endif
}

#if canImport(Intents) && !targetEnvironment(macCatalyst)
@MainActor
final class SiriMedia: NSObject, @MainActor INPlayMediaIntentHandling {
    /// What was found for Siri to name, until it says to play it.
    private var found: [String: SiriPlayer.Found] = [:]

    func resolveMediaItems(for intent: INPlayMediaIntent) async -> [INPlayMediaMediaItemResolutionResult] {
        do {
            let media = try await SiriPlayer.find(SiriRequest(intent.mediaSearch))
            let id = UUID().uuidString
            found = [id: media]
            return [.success(with: INMediaItem(identifier: id, title: media.title, type: .music, artwork: nil, artist: media.artist))]
        } catch {
            return [.unsupported(forReason: error is URLError ? .serviceUnavailable : .unsupportedMediaType)]
        }
    }

    func handle(intent: INPlayMediaIntent) async -> INPlayMediaIntentResponse {
        do {
            let known = intent.mediaItems?.first?.identifier.flatMap { found[$0] }
            found = [:]
            if let known { await known.start() } else { try await SiriPlayer.play(SiriRequest(intent.mediaSearch)) }
            return INPlayMediaIntentResponse(code: .success, userActivity: nil)
        } catch {
            return INPlayMediaIntentResponse(code: .failure, userActivity: nil)
        }
    }
}

extension SiriRequest {
    init(_ search: INMediaSearch?) {
        self.init()
        guard let search else { return }
        name = search.mediaName ?? ""
        artist = search.artistName ?? ""
        album = search.albumName ?? ""
        isMine = search.reference == .my
        switch search.mediaType {
        case .song: kind = .song
        case .album: kind = .album
        case .artist: kind = .artist
        case .playlist: kind = .playlist
        default: kind = .any
        }
        if name.isEmpty, artist.isEmpty, album.isEmpty, let mood = search.genreNames?.first ?? search.moodNames?.first {
            kind = .genre
            name = mood
        }
    }
}
#endif
