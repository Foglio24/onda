#if canImport(CarPlay) && !targetEnvironment(macCatalyst)
import CarPlay
import UIKit

/// The pictures of the car's rows and cards: covers filling a square or a circle, and symbols on a colour.
extension CarScreen {
    /// One image per tile, with its local and network candidates in preference order.
    struct ArtworkLinks: Sendable {
        let custom: URL?
        let tiles: [[URL]]

        init(tiles: [[URL]] = [], custom: URL? = nil) {
            self.custom = custom
            self.tiles = tiles.filter { !$0.isEmpty }
        }

        init(_ url: URL?) { self.init(tiles: url.map { [[$0]] } ?? []) }

        var isEmpty: Bool { custom == nil && tiles.isEmpty }
    }

    /// A cover on its way to its row.
    struct Cover {
        let urls: ArtworkLinks
        /// How big it's drawn there, in points.
        let side: CGFloat
        var isRound = false
        let show: @MainActor (UIImage) -> Void
    }

    static func urls(_ tracks: [Track], custom: URL? = nil) -> ArtworkLinks {
        ArtworkLinks(tiles: tracks.map { [Storage.localArtwork(for: $0), $0.artwork(pixels: 544)].compactMap { $0 } },
                     custom: custom)
    }

    /// A few at a time, from the top, and not beyond what anyone scrolls to while driving.
    func load(_ wanted: [Cover], finished: @escaping @MainActor ([Cover]) -> Void) -> Task<Void, Never> {
        let scale = max(2, controller.carTraitCollection.displayScale)
        return Task {
            var retry: [Cover] = []
            let count = min(wanted.count, 120)
            for start in stride(from: 0, to: count, by: 6) {
                await withTaskGroup(of: (Int, CoverResult).self) { group in
                    for place in start..<min(start + 6, count) {
                        let cover = wanted[place]
                        let urls = cover.urls, isRound = cover.isRound, pixels = Int(max(cover.side, 44) * scale)
                        group.addTask { (place, await Self.image(urls, pixels: pixels, isRound: isRound)) }
                    }
                    for await (place, result) in group {
                        guard !Task.isCancelled else { continue }
                        if let image = result.image { wanted[place].show(image) }
                        if result.needsRetry { retry.append(wanted[place]) }
                    }
                }
                if Task.isCancelled { return }
            }
            if !Task.isCancelled { finished(retry) }
        }
    }

    private struct CoverResult: Sendable {
        let image: UIImage?
        let needsRetry: Bool
    }

    /// A usable custom photo is preferred, while an unavailable one leaves the songs' artwork
    /// showing. Try the local and network candidates separately for each song in that artwork.
    private nonisolated static func image(_ urls: ArtworkLinks, pixels: Int, isRound: Bool) async -> CoverResult {
        if let custom = urls.custom, let image = await ImageCache.shared.image(for: custom, pixels: pixels) {
            return CoverResult(image: draw([image], pixels: pixels, isRound: isRound), needsRetry: false)
        }
        let tileSize = urls.tiles.count == 4 ? pixels / 2 : pixels
        var images: [UIImage] = []
        var needsRetry = urls.custom != nil
        for candidates in urls.tiles {
            if let cover = await ImageCache.shared.image(for: candidates, pixels: tileSize) {
                images.append(cover.image)
                if cover.url != candidates.first { needsRetry = true }
            } else {
                needsRetry = true
            }
        }
        return CoverResult(image: draw(images, pixels: pixels, isRound: isRound), needsRetry: needsRetry)
    }

    /// A cover, or four of them, filling a square; an artist's in a circle.
    private nonisolated static func draw(_ images: [UIImage], pixels: Int, isRound: Bool) -> UIImage? {
        guard let first = images.first else { return nil }
        if images.count < 4, !isRound, first.size.width == first.size.height { return first }
        let side = CGFloat(pixels), half = side / 2, whole = CGRect(x: 0, y: 0, width: side, height: side)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = !isRound
        return UIGraphicsImageRenderer(size: whole.size, format: format).image { context in
            func draw(_ image: UIImage, in square: CGRect) {
                context.cgContext.saveGState()
                context.clip(to: square)
                image.draw(in: CarMenu.filling(square, with: image.size))
                context.cgContext.restoreGState()
            }
            if isRound { UIBezierPath(ovalIn: whole).addClip() }
            guard images.count == 4 else { return draw(first, in: whole) }
            for (place, image) in images.enumerated() {
                draw(image, in: CGRect(x: place % 2 == 0 ? 0 : half, y: place < 2 ? 0 : half, width: half, height: half))
            }
        }
    }

    /// Seaglass's colour, for what has no cover and until one arrives.
    static let sea = UIColor(red: 0.24, green: 0.18, blue: 0.42, alpha: 1)

    /// A symbol on a colour, lighter towards the top as a cover would be.
    static func picture(_ symbol: String, on color: UIColor = sea, isRound: Bool = false) -> UIImage {
        let name = "\(symbol) \(color) \(isRound)"
        if let made = pictures[name] { return made }
        let square = CGRect(x: 0, y: 0, width: 240, height: 240)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = !isRound
        let made = UIGraphicsImageRenderer(size: square.size, format: format).image { context in
            if isRound { UIBezierPath(ovalIn: square).addClip() }
            color.setFill()
            context.fill(square)
            if let light = CGGradient(colorsSpace: nil, colors: [UIColor(white: 1, alpha: 0.28).cgColor, UIColor(white: 1, alpha: 0).cgColor] as CFArray,
                                      locations: nil) {
                context.cgContext.drawLinearGradient(light, start: .zero, end: CGPoint(x: square.maxX, y: square.maxY), options: [])
            }
            let configuration = UIImage.SymbolConfiguration(pointSize: 100, weight: .semibold)
            guard let image = UIImage(systemName: symbol, withConfiguration: configuration)?.withTintColor(.white, renderingMode: .alwaysOriginal)
            else { return }
            // As big as its square allows: a wide symbol isn't cut.
            let scale = min(1, 150 / max(image.size.width, image.size.height))
            let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
            image.draw(in: CGRect(x: square.midX - size.width / 2, y: square.midY - size.height / 2, width: size.width, height: size.height))
        }
        pictures[name] = made
        return made
    }

    private static var pictures: [String: UIImage] = [:]

    /// A plain symbol, in the grey the car's day or night asks for.
    static func symbol(_ name: String) -> UIImage? {
        UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: 22, weight: .medium))?
            .withTintColor(.secondaryLabel, renderingMode: .alwaysOriginal)
    }
}
#endif
