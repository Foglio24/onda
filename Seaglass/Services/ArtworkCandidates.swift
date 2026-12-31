import Foundation

/// Resolves a cover in preference order. A file can be present without being readable, or its
/// bytes can fail to decode, so only a usable image rules out the next candidate.
enum ArtworkCandidates {
    static func first<Image>(from urls: [URL], load: (URL) async -> Image?) async -> (url: URL, image: Image)? {
        for url in urls {
            if Task.isCancelled { return nil }
            if let image = await load(url) { return (url, image) }
        }
        return nil
    }
}
