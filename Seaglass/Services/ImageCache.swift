import ImageIO
import SwiftUI
import UIKit

/// Decoded covers kept in memory, already shrunk to the size they are shown at: a page that
/// reappears shows them at once, and a small row never decodes a full-size image.
final class ImageCache: @unchecked Sendable {
    static let shared = ImageCache()

    private let images = NSCache<NSString, UIImage>()

    private init() {
        images.totalCostLimit = 96 << 20
    }

    func cached(_ url: URL, pixels: Int) -> UIImage? {
        images.object(forKey: Self.key(url, pixels))
    }

    /// Loads the first readable and decodable candidate, trying a remote cover after an unusable file.
    func image(for urls: [URL], pixels: Int) async -> (url: URL, image: UIImage)? {
        await ArtworkCandidates.first(from: urls) { await self.image(for: $0, pixels: pixels) }
    }

    /// Loads (from disk, the URL cache or the network), shrinks and decodes off the main thread.
    func image(for url: URL, pixels: Int) async -> UIImage? {
        if let cached = cached(url, pixels: pixels) { return cached }
        let data: Data?
        if url.isFileURL {
            data = try? Data(contentsOf: url)
        } else {
            data = try? await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 15)).0
        }
        guard let data, let image = Self.downsample(data, pixels: pixels) else { return nil }
        images.setObject(image, forKey: Self.key(url, pixels),
                         cost: Int(image.size.width * image.size.height) * 4)
        return image
    }

    private static func key(_ url: URL, _ pixels: Int) -> NSString {
        "\(pixels)|\(url.absoluteString)" as NSString
    }

    /// At most `pixels` on the longer side (never enlarged), decoded right away.
    private static func downsample(_ data: Data, pixels: Int) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData,
                                                       [kCGImageSourceShouldCache: false] as CFDictionary) else {
            return nil
        }
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: pixels,
        ] as CFDictionary
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options) else { return nil }
        return UIImage(cgImage: image)
    }
}

/// An image from `ImageCache`, shown at once when cached, with a placeholder while it loads.
struct CachedImage<Placeholder: View>: View {
    private struct Request: Equatable {
        let urls: [URL]
        let pixels: Int
    }

    private struct Load: Equatable {
        let request: Request
        let attempt: Int
    }

    private struct Result {
        let request: Request
        let cover: (url: URL, image: UIImage)?
    }

    private let request: Request
    private let placeholder: (Bool) -> Placeholder
    @Environment(\.scenePhase) private var scenePhase
    @State private var result: Result?
    @State private var attempt = 0

    init(url: URL?, pixels: Int, @ViewBuilder placeholder: @escaping () -> Placeholder) {
        self.init(urls: url.map { [$0] } ?? [], pixels: pixels, unavailable: { _ in placeholder() })
    }

    init(urls: [URL], pixels: Int, @ViewBuilder placeholder: @escaping () -> Placeholder) {
        self.init(urls: urls, pixels: pixels, unavailable: { _ in placeholder() })
    }

    /// Whether every candidate failed, so a custom cover can show its playlist's own artwork.
    init(urls: [URL], pixels: Int, @ViewBuilder unavailable: @escaping (Bool) -> Placeholder) {
        request = Request(urls: urls, pixels: pixels)
        placeholder = unavailable
    }

    var body: some View {
        Group {
            if let image = currentImage {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
            } else {
                placeholder(result?.request == request && result?.cover?.url == nil)
            }
        }
        .task(id: Load(request: request, attempt: attempt)) { await load() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { retry() }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataDidBecomeAvailableNotification)) { _ in
            retry()
        }
    }

    private var currentImage: UIImage? {
        let loaded = result?.request == request ? result?.cover : nil
        for url in request.urls {
            if let cached = ImageCache.shared.cached(url, pixels: request.pixels) { return cached }
            if loaded?.url == url { return loaded?.image }
        }
        return nil
    }

    private func load() async {
        guard !request.urls.isEmpty else { return }
        let cover = await ImageCache.shared.image(for: request.urls, pixels: request.pixels)
        guard !Task.isCancelled else { return }
        withAnimation(.easeOut(duration: 0.2)) { result = Result(request: request, cover: cover) }
    }

    private func retry() {
        guard let preferred = request.urls.first, result?.request == request, result?.cover?.url != preferred,
              ImageCache.shared.cached(preferred, pixels: request.pixels) == nil else { return }
        attempt += 1
    }
}
