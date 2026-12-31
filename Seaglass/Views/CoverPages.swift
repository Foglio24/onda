import SwiftUI
import UIKit

// What the pages of Seaglass's and Classico's styles take from their cover: its colour, a blurred copy of
// it for the background, and the head of the page (the cover, the name, the buttons). Onda's pages have
// their own (see `OndaStyle.swift`).

// MARK: The cover's colour

/// A cover's lively average colour and a tiny blurred copy of it.
struct CoverTone {
    let url: URL
    let tint: Color
    let backdrop: UIImage?
}

/// The tones worked out so far, so a page that opens again is coloured from its first frame.
@MainActor
final class CoverTones {
    static let shared = CoverTones()

    private var tones: [URL: CoverTone] = [:]

    func cached(_ url: URL) -> CoverTone? { tones[url] }

    func tone(of url: URL) async -> CoverTone? {
        if let tone = tones[url] { return tone }
        guard let artwork = await ArtworkLoader.shared.look(of: url) else { return nil }
        let tone = CoverTone(url: url, tint: artwork.tint.map { Color(uiColor: $0) } ?? PlayerController.defaultTint,
                             backdrop: artwork.backdrop)
        if tones.count > 200 { tones.removeAll() }
        tones[url] = tone
        return tone
    }
}

private struct CoverToneReader: ViewModifier {
    let urls: [URL]
    @Binding var tone: CoverTone?

    func body(content: Content) -> some View {
        content.task(id: urls) {
            // With "Colori dinamici" off the pages keep the theme's colour.
            guard let preferred = urls.first, Preferences.dynamicColorsEnabled else {
                tone = nil
                return
            }
            if let cached = CoverTones.shared.cached(preferred) {
                tone = cached
                return
            }
            let found = await ArtworkCandidates.first(from: urls) { await CoverTones.shared.tone(of: $0) }
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.35)) { tone = found?.image }
        }
    }
}

extension View {
    /// Keeps `tone` as the colour of the cover at `url`.
    func coverTone(of url: URL?, into tone: Binding<CoverTone?>) -> some View {
        modifier(CoverToneReader(urls: url.map { [$0] } ?? [], tone: tone))
    }
}

extension Track {
    /// The song's cover in full size: the downloaded file when there is one.
    var coverURL: URL? { Storage.localArtwork(for: self) ?? largeArtworkURL }
}

extension Playlist {
    /// The user's photo, then the first song's saved and online artwork.
    var pageCoverURLs: [URL] {
        let first = tracks.first
        return [customCoverURL, first.flatMap { Storage.localArtwork(for: $0) }, first?.largeArtworkURL].compactMap { $0 }
    }
}

// MARK: Following the page

/// How far a page is scrolled from its top. Read only by what moves with it behind the page, so the
/// page itself isn't drawn again as it scrolls.
@MainActor @Observable
final class PageScroll {
    private(set) var offset: CGFloat = 0

    func set(_ value: CGFloat) {
        // Past the cover nothing moves any more.
        let limited = min(value, 1400)
        if limited != offset { offset = limited }
    }
}

extension View {
    func tracksPageScroll(_ scroll: PageScroll) -> some View {
        onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, offset in
            scroll.set(offset)
        }
    }
}

/// Scrolls up with the page; pulled down past its top, it stretches to keep filling the screen's top.
private struct FollowsPageScroll: ViewModifier {
    let scroll: PageScroll
    let height: CGFloat

    func body(content: Content) -> some View {
        let offset = scroll.offset
        content
            .scaleEffect(offset < 0 ? 1 - offset / max(height, 1) : 1, anchor: .top)
            .offset(y: offset > 0 ? -offset : 0)
    }
}

// MARK: Backgrounds

/// A page's background in the colours of a cover: blurred across the top, fading into the page.
struct CoverGlowBackdrop: View {
    let image: UIImage?
    let tint: Color
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Color(uiColor: .systemBackground)
            .overlay(alignment: .top) {
                Color.clear
                    .overlay {
                        if let image {
                            Image(uiImage: image)
                                .resizable()
                                .interpolation(.high)
                                .scaledToFill()
                                .saturation(1.3)
                        } else {
                            tint
                        }
                    }
                    .frame(height: 640)
                    .clipped()
                    .opacity(scheme == .dark ? 0.6 : 0.42)
                    .mask {
                        LinearGradient(stops: [
                            .init(color: .black, location: 0),
                            .init(color: .black.opacity(0.85), location: 0.3),
                            .init(color: .black.opacity(0.35), location: 0.68),
                            .init(color: .clear, location: 1),
                        ], startPoint: .top, endPoint: .bottom)
                    }
            }
            .clipped()
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// Seaglass's page of a playlist, an album or an artist on a phone: the cover fills the top, melting into
/// a dark (or, in the light mode, pale) shade of its own colour that fills the rest.
private struct CoverFillBackdrop: View {
    let urls: [URL]
    let tint: Color
    let scroll: PageScroll
    @Environment(\.colorScheme) private var scheme

    /// The cover's height, as a share of the screen's width.
    static let ratio: CGFloat = 1.2

    var body: some View {
        let dark = scheme == .dark
        let base = tint.mix(with: dark ? .black : .white, by: dark ? 0.72 : 0.78)
        let end = tint.mix(with: dark ? .black : .white, by: dark ? 0.93 : 0.96)
        GeometryReader { geometry in
            let width = geometry.size.width
            let height = width * Self.ratio
            ZStack(alignment: .top) {
                LinearGradient(stops: [.init(color: base, location: 0), .init(color: base, location: 0.5),
                                       .init(color: end, location: 1)],
                               startPoint: .top, endPoint: .bottom)
                if !urls.isEmpty {
                    CachedImage(urls: urls, pixels: 1080, placeholder: { base })
                        .frame(width: width, height: height)
                        .clipped()
                        .overlay {
                            LinearGradient(stops: [
                                // Under the clock and the buttons.
                                .init(color: (dark ? Color.black : Color.white).opacity(0.32), location: 0),
                                .init(color: base.opacity(0), location: 0.24),
                                .init(color: base.opacity(0), location: dark ? 0.38 : 0.32),
                                // The name is written from here down: in the light, black on what may be
                                // a dark photo, so its colour covers more there.
                                .init(color: base.opacity(dark ? 0.7 : 0.84), location: 0.56),
                                .init(color: base.opacity(dark ? 0.92 : 0.95), location: 0.72),
                                .init(color: base, location: 0.92),
                            ], startPoint: .top, endPoint: .bottom)
                        }
                        .modifier(FollowsPageScroll(scroll: scroll, height: height))
                }
            }
            .frame(width: width, height: geometry.size.height, alignment: .top)
            .clipped()
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// Classico's page with a colour across its top that fades into the page: the cover's, scrolling with
/// the page, or the Home's green, which stays (`scroll` nil).
struct ClassicWash: View {
    let tint: Color
    var height: CGFloat = 520
    var scroll: PageScroll?
    @Environment(\.interfaceStyle) private var style

    /// The Home's: Classico's green, deep in the dark and pale in the light. From the same height in the
    /// page and in the header pinned over it, so the two line up.
    static var home: ClassicWash { ClassicWash(tint: homeTint, height: 300) }

    private static let homeTint = Color(UIColor {
        $0.userInterfaceStyle == .dark ? UIColor(red: 0.07, green: 0.25, blue: 0.17, alpha: 1)
                                       : UIColor(red: 0.80, green: 0.93, blue: 0.85, alpha: 1)
    })

    var body: some View {
        (ProcessInfo.processInfo.isMacCatalystApp ? ClassicPalette.panel : ClassicPalette.background)
            .overlay(alignment: .top) {
                let gradient = LinearGradient(stops: [.init(color: tint, location: 0), .init(color: tint.opacity(0.62), location: 0.45),
                                                      .init(color: tint.opacity(0), location: 1)],
                                              startPoint: .top, endPoint: .bottom)
                    .frame(height: height)
                if let scroll {
                    gradient.modifier(FollowsPageScroll(scroll: scroll, height: height))
                } else {
                    gradient
                }
            }
            .clipped()
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// The background of a page with a cover (a playlist, an album, an artist), each style's own.
struct CoverPageBackdrop: View {
    let urls: [URL]
    let scroll: PageScroll
    @Binding var tone: CoverTone?
    @Environment(\.interfaceStyle) private var style
    @Environment(\.colorScheme) private var scheme
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink

    init(url: URL?, scroll: PageScroll, tone: Binding<CoverTone?>) {
        self.init(urls: url.map { [$0] } ?? [], scroll: scroll, tone: tone)
    }

    init(urls: [URL], scroll: PageScroll, tone: Binding<CoverTone?>) {
        self.urls = urls
        self.scroll = scroll
        _tone = tone
    }

    var body: some View {
        content.modifier(CoverToneReader(urls: urls, tone: $tone))
    }

    @ViewBuilder private var content: some View {
        switch style {
        case .onda:
            BrowseBackground()
        case .classic:
            if let tint = tone?.tint {
                ClassicWash(tint: scheme == .dark ? tint.mix(with: .black, by: 0.2) : tint.mix(with: .white, by: 0.5),
                            scroll: scroll)
            } else {
                BrowseBackground()
            }
        case .seaglass:
            if CoverPageLayout.isWide(sizeClass) {
                // On a Mac the window behind the sidebar draws the same wash as its pages.
                if ProcessInfo.processInfo.isMacCatalystApp || reduceTransparency || tone == nil {
                    BrowseBackground()
                } else {
                    CoverGlowBackdrop(image: tone?.backdrop, tint: tone?.tint ?? accent.color)
                }
            } else {
                CoverFillBackdrop(urls: urls, tint: tone?.tint ?? accent.color, scroll: scroll)
            }
        }
    }
}

extension CoverTone {
    /// The colour for the song playing and the links on the page: the cover's, light enough to read on
    /// its dark shade (dark enough on the pale one).
    func accent(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? tint.mix(with: .white, by: 0.55) : tint.mix(with: .black, by: 0.35)
    }
}

/// The name in the bar of a page with a cover, once the name on the page has scrolled away: both at once
/// would say it twice. Onda's pages always show it.
struct CoverPageTitle: ViewModifier {
    let title: String
    let scroll: PageScroll
    @Environment(\.interfaceStyle) private var style

    func body(content: Content) -> some View {
        content
            // Also what the back button's menu and VoiceOver call the page.
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if style != .onda {
                    ToolbarItem(placement: .principal) { ScrolledTitle(title: title, scroll: scroll) }
                }
            }
    }
}

private struct ScrolledTitle: View {
    let title: String
    let scroll: PageScroll

    var body: some View {
        let shown = scroll.offset > 280
        Text(title)
            .font(.headline)
            .lineLimit(1)
            .opacity(shown ? 1 : 0)
            .animation(.easeOut(duration: 0.2), value: shown)
            .accessibilityHidden(true)
    }
}

// MARK: The head of the page

enum CoverPageLayout {
    /// An iPad's or a Mac's page: the cover beside the name instead of filling the top.
    static func isWide(_ sizeClass: UserInterfaceSizeClass?) -> Bool {
        ProcessInfo.processInfo.isMacCatalystApp || sizeClass == .regular
    }
}

/// The head of a playlist, an album or an artist, in Seaglass's style and in Classico. Seaglass on a phone:
/// room for the cover, which fills the top behind it, then the name, big and centred, and the buttons; on
/// an iPad or a Mac, the cover beside them. Classico: the cover centred, the rest on the left.
struct CoverPageHeader<Cover: View, Subtitle: View, Actions: View>: View {
    let title: String
    /// How many songs, the year… after the subtitle.
    let details: String
    /// Whether there is a cover to leave room for.
    var hasCover = true
    /// The cover at a size, for the layouts that show it in the head.
    @ViewBuilder let cover: (CGFloat) -> Cover
    @ViewBuilder let subtitle: Subtitle
    @ViewBuilder let actions: Actions

    @Environment(\.interfaceStyle) private var style
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if style.isFlat {
            classic
        } else if CoverPageLayout.isWide(sizeClass) {
            wide
        } else {
            filled
        }
    }

    private var filled: some View {
        VStack(spacing: 8) {
            if hasCover {
                // The cover shows here, behind the page.
                Color.clear
                    .aspectRatio(2.1, contentMode: .fit)
                    .accessibilityHidden(true)
            }
            Text(title)
                .font(.system(.largeTitle, weight: .bold))
                .multilineTextAlignment(.center)
                .lineLimit(4)
                .minimumScaleFactor(0.7)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            line(alignment: .center)
            actions
                .padding(.top, 12)
        }
        .frame(maxWidth: .infinity)
    }

    private var wide: some View {
        // Not a `ViewThatFits`: with the one of `line` inside it, macOS 27 made both layouts again at every measure and
        // never got to the end, so opening a playlist froze the app (see Tools/MacPageCheck).
        CoverBesideText(allowed: !dynamicTypeSize.isAccessibilitySize) {
            cover(236)
            wideText
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 12)
    }

    private var wideText: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .font(.system(size: 40, weight: .bold))
                .lineLimit(3)
                .minimumScaleFactor(0.6)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            line(alignment: .leading)
            actions
                .frame(maxWidth: 420, alignment: .leading)
                .padding(.top, 14)
        }
    }

    private var classic: some View {
        VStack(alignment: .leading, spacing: 10) {
            cover(220)
                .shadow(color: .black.opacity(0.4), radius: 22, y: 12)
                .frame(maxWidth: .infinity)
                .padding(.bottom, 10)
            Text(title)
                .font(.title.bold())
                .foregroundStyle(ClassicPalette.primaryText)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            line(alignment: .leading)
            actions
                .padding(.top, 4)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 8)
    }

    /// The subtitle and the details on one line, or under each other when they don't fit.
    private func line(alignment: HorizontalAlignment) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 6) {
                subtitle
                if !details.isEmpty, Subtitle.self != EmptyView.self { Text(verbatim: "·") }
                if !details.isEmpty { Text(details) }
            }
            .lineLimit(1)
            VStack(alignment: alignment, spacing: 4) {
                subtitle
                if !details.isEmpty { Text(details).multilineTextAlignment(alignment == .center ? .center : .leading) }
            }
        }
        .font(.subheadline)
        .foregroundStyle(.secondary)
    }
}

/// A cover and the text about it: beside each other where the text has room, else one under the other. From the width
/// alone, so it is settled at once.
private struct CoverBesideText: Layout {
    /// False: always one under the other (the largest text sizes).
    let allowed: Bool
    private static let gap: CGFloat = 30
    private static let gapBelow: CGFloat = 20
    /// The narrowest the text and the buttons may be beside the cover.
    private static let leastText: CGFloat = 320

    private struct Places {
        var cover: CGSize
        var isBeside: Bool
        var textWidth: CGFloat?
        var size: CGSize
    }

    private func places(_ proposal: ProposedViewSize, _ subviews: Subviews) -> Places? {
        guard subviews.count == 2 else { return nil }
        let width = proposal.width.flatMap { $0.isFinite ? $0 : nil }
        let cover = subviews[0].sizeThatFits(.unspecified)
        let isBeside = allowed && (width ?? .infinity) >= cover.width + Self.gap + Self.leastText
        let textWidth = isBeside ? width.map { $0 - cover.width - Self.gap } : width
        let text = subviews[1].sizeThatFits(ProposedViewSize(width: textWidth, height: nil))
        let size = isBeside ? CGSize(width: cover.width + Self.gap + text.width, height: max(cover.height, text.height))
            : CGSize(width: max(cover.width, text.width), height: cover.height + Self.gapBelow + text.height)
        return Places(cover: cover, isBeside: isBeside, textWidth: textWidth, size: size)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        places(proposal, subviews)?.size ?? .zero
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let places = places(proposal, subviews) else { return }
        let text = ProposedViewSize(width: places.textWidth, height: nil)
        if places.isBeside {
            subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.midY), anchor: .leading, proposal: .unspecified)
            subviews[1].place(at: CGPoint(x: bounds.minX + places.cover.width + Self.gap, y: bounds.midY), anchor: .leading, proposal: text)
        } else {
            subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.minY), proposal: .unspecified)
            subviews[1].place(at: CGPoint(x: bounds.minX, y: bounds.minY + places.cover.height + Self.gapBelow), proposal: text)
        }
    }
}

extension View {
    /// The one solid button of a page: white in the dark and black in the light in Seaglass's style,
    /// Classico's green in the other.
    func solidCapsule() -> some View { modifier(SolidCapsule()) }

    /// A symbol of Classico's row of buttons under a page's name.
    func classicRowIcon(on: Bool = false) -> some View {
        font(.title2)
            .foregroundStyle(on ? ClassicPalette.accent : ClassicPalette.secondaryText)
            .frame(width: 38, height: 44)
            .contentShape(.rect)
    }

    /// A round button beside "Riproduci": glass, or filled with `tint` when on (flat grey in Classico).
    func roundGlass(on tint: Color? = nil) -> some View { modifier(RoundGlass(tint: tint)) }
}

private struct SolidCapsule: ViewModifier {
    @Environment(\.interfaceStyle) private var style

    func body(content: Content) -> some View {
        content
            .font(.headline)
            .lineLimit(1)
            .minimumScaleFactor(0.75)
            // The button keeps its height: larger text wouldn't fit in it.
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .foregroundStyle(style.isFlat ? Color.black : Color(uiColor: .systemBackground))
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity)
            .frame(height: PlayShuffleButtons.height)
            .background(style.isFlat ? ClassicPalette.accent : Color.primary, in: .capsule)
            .contentShape(.capsule)
    }
}

private struct RoundGlass: ViewModifier {
    let tint: Color?
    @Environment(\.interfaceStyle) private var style

    func body(content: Content) -> some View {
        let shaped = content
            .font(.title3.weight(.semibold))
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .frame(width: PlayShuffleButtons.height, height: PlayShuffleButtons.height)
            .contentShape(.circle)
        if style.isFlat {
            shaped.background(Color.primary.opacity(0.12), in: .circle)
        } else {
            shaped.glassEffect(.regular.tint(tint).interactive(), in: .circle)
        }
    }
}

/// Downloads a whole playlist or album, as a symbol: the arrow, a ring while it runs (a tap stops it), a
/// tick once everything is saved.
struct CollectionDownloadIcon: View {
    let tracks: [Track]
    var title: LocalizedStringKey = "Scarica"
    var doneTitle: LocalizedStringKey = "Scaricato"
    @EnvironmentObject private var downloads: DownloadManager
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        let status = downloads.status(of: tracks)
        let isComplete = status.total > 0 && status.saved == status.total
        Button {
            if status.inProgress > 0 { downloads.cancel(tracks) }
            else if !isComplete { downloads.downloadAll(tracks) }
        } label: {
            if status.inProgress > 0 {
                ProgressRing(value: status.fraction, size: 22)
            } else if style.isFlat {
                Image(systemName: isComplete ? "arrow.down.circle.fill" : "arrow.down.circle")
                    .foregroundStyle(isComplete ? ClassicPalette.accent : ClassicPalette.secondaryText)
            } else {
                Image(systemName: isComplete ? "checkmark" : "arrow.down")
                    .contentTransition(.symbolEffect(.replace))
            }
        }
        .disabled(tracks.isEmpty || (isComplete && status.inProgress == 0))
        .accessibilityLabel(Text(isComplete ? doneTitle : title))
        .accessibilityValue(status.inProgress > 0 ? Text(verbatim: "\(status.saved)/\(status.total)") : Text(verbatim: ""))
    }
}
