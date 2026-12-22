import SwiftUI

// The Onda style's own pieces: its colours, the waves behind its pages, its floating dock and mini
// player, and the wavy line of the player. Onda keeps the flat layout's pages (the profile menu, the
// settings behind it), drawn in its own way: ocean colours, rounded type, soft rounded shapes.

/// Onda's colours: aqua, blue and violet, the wave's gradient. Its aqua is the style's fixed colour,
/// darker in the light mode so it reads on white.
enum OndaColors {
    static let aqua = Color(red: 0.180, green: 0.902, blue: 0.839)
    static let blue = Color(red: 0.310, green: 0.486, blue: 1.0)
    static let violet = Color(red: 0.639, green: 0.361, blue: 1.0)
    /// The deep blue of the dark mode's page: the text on the aqua, and the play buttons on the wave.
    static let ink = Color(red: 0.024, green: 0.043, blue: 0.094)

    static var wave: [Color] { [aqua, blue, violet] }

    static var linear: LinearGradient {
        LinearGradient(colors: wave, startPoint: .leading, endPoint: .trailing)
    }

    static var diagonal: LinearGradient {
        LinearGradient(colors: wave, startPoint: .topLeading, endPoint: .bottomTrailing)
    }
}

/// The background of the flat styles' pages: Classico's plain black (or white), or in Onda the deep
/// ocean (or pearl) with its waves at the top.
struct FlatBackground: View {
    @Environment(\.interfaceStyle) private var style
    var mac = false

    var body: some View {
        if style == .onda {
            OndaBackdrop(base: mac ? ClassicPalette.panel : ClassicPalette.background)
        } else {
            (mac ? ClassicPalette.panel : ClassicPalette.background).ignoresSafeArea()
        }
    }
}

/// Onda's page: its colour with three waves of the aqua-blue-violet gradient falling from the top of the
/// screen and fading out. Drawn once, still: nothing moves, so it costs nothing while it shows. With
/// Reduce Transparency, the plain colour.
///
/// The waves keep the same size whatever the view they're behind, from the top of the screen: so the
/// pinned header of a page, which draws them too, shows the very slice of them that the page shows
/// there, without a band.
struct OndaBackdrop: View {
    let base: Color
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    /// How far down the screen the waves reach.
    static let height: CGFloat = 420

    var body: some View {
        let strength = scheme == .dark ? 1.0 : 0.8
        base
            .overlay(alignment: .top) {
                if !reduceTransparency {
                    ZStack(alignment: .top) {
                        OndaWave(depth: 0.40, swell: 0.14, phase: 0.0).fill(OndaColors.diagonal).opacity(0.22 * strength)
                        OndaWave(depth: 0.56, swell: 0.11, phase: 0.35).fill(OndaColors.diagonal).opacity(0.13 * strength)
                        OndaWave(depth: 0.74, swell: 0.09, phase: 0.7).fill(OndaColors.diagonal).opacity(0.08 * strength)
                    }
                    .frame(height: Self.height)
                    .mask(LinearGradient(colors: [.black, .black.opacity(0)], startPoint: .top, endPoint: .bottom))
                }
            }
            .clipped()
            .ignoresSafeArea()
            .allowsHitTesting(false)
    }
}

/// A wave hanging from the top edge: filled from the top down to a line that rises and falls once and
/// a half across the width. `depth` is where the line runs (a share of the height), `swell` how far it
/// rises and falls, `phase` where along its course it starts.
struct OndaWave: Shape {
    var depth: CGFloat
    var swell: CGFloat
    var phase: CGFloat

    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        let steps = 48
        for step in (0...steps).reversed() {
            let share = CGFloat(step) / CGFloat(steps)
            let angle = (share * 1.5 + phase) * 2 * .pi
            let y = rect.height * (depth + swell * sin(angle))
            path.addLine(to: CGPoint(x: rect.minX + rect.width * share, y: y))
        }
        path.closeSubpath()
        return path
    }
}

/// A line that waves while it plays and lies flat when it stops: the player's progress and the mark
/// under the dock's chosen tab. `amplitude` is in points; the line keeps to its frame's middle.
struct OndaSquiggle: Shape {
    var amplitude: CGFloat
    /// The length of one wave, in points.
    var wavelength: CGFloat = 12

    var animatableData: CGFloat {
        get { amplitude }
        set { amplitude = newValue }
    }

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let middle = rect.midY
        path.move(to: CGPoint(x: rect.minX, y: middle))
        guard rect.width > 0 else { return path }
        let step: CGFloat = 1.5
        var x: CGFloat = 0
        while x <= rect.width {
            let y = middle + amplitude * sin(x / wavelength * 2 * .pi)
            path.addLine(to: CGPoint(x: rect.minX + x, y: y))
            x += step
        }
        return path
    }
}

// MARK: The bottom bar

/// Onda's bottom: the mini player floating as a pebble, and under it the tabs in a floating capsule,
/// symbols only, a little wave under the chosen one.
struct OndaBottomBar: View {
    @EnvironmentObject private var player: PlayerController
    @EnvironmentObject private var router: AppRouter
    @Binding var selection: AppTab

    /// The space the pages leave at their bottom for the bar (and the mini player, when a song is there).
    static func reserved(hasSong: Bool) -> CGFloat { hasSong ? 146 : 78 }

    var body: some View {
        VStack(spacing: 10) {
            if player.current != nil {
                OndaMiniPlayer { router.openPlayer() }
                    .padding(.horizontal, 14)
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { frame in
                        router.miniPlayerFrame = frame
                    }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
            HStack(spacing: 0) {
                item(.home, title: "Home", symbol: "house", selected: "house.fill")
                item(.search, title: "Cerca", symbol: "magnifyingglass", selected: "magnifyingglass")
                item(.library, title: "La tua libreria", symbol: "square.grid.2x2", selected: "square.grid.2x2.fill")
            }
            .frame(height: 60)
            .padding(.horizontal, 8)
            .background { OndaPebble(shape: Capsule()) }
            .padding(.horizontal, 44)
        }
        .padding(.bottom, 6)
        .animation(.spring(response: 0.4, dampingFraction: 0.85), value: player.current == nil)
    }

    private func item(_ tab: AppTab, title: LocalizedStringKey, symbol: String, selected: String) -> some View {
        let on = selection == tab
        return Button {
            selection = tab
        } label: {
            VStack(spacing: 4) {
                Image(systemName: on ? selected : symbol)
                    .font(.system(size: 22, weight: on ? .bold : .medium))
                    .frame(height: 26)
                    .foregroundStyle(on ? ClassicPalette.accent : ClassicPalette.secondaryText)
                OndaSquiggle(amplitude: on ? 2 : 0, wavelength: 7)
                    .stroke(on ? ClassicPalette.accent : .clear, style: StrokeStyle(lineWidth: 2.4, lineCap: .round))
                    .frame(width: 24, height: 6)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(.rect)
            .animation(.spring(response: 0.35, dampingFraction: 0.7), value: on)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(title))
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// A floating surface of Onda: the page's card colour, a little see-through over a blur, with a soft
/// shadow (no rim, no glass).
struct OndaPebble<S: Shape>: View {
    let shape: S
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        shape
            .fill(.ultraThinMaterial)
            .overlay { shape.fill(ClassicPalette.surface.opacity(scheme == .dark ? 0.9 : 0.86)) }
            .shadow(color: .black.opacity(scheme == .dark ? 0.45 : 0.12), radius: 18, y: 8)
    }
}

/// Onda's mini player: the round cover inside a ring that fills as the song goes on, the song and its
/// artist, play and next.
struct OndaMiniPlayer: View {
    @EnvironmentObject private var player: PlayerController
    let onOpen: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            ZStack {
                OndaProgressRing()
                ArtworkView(track: player.current, size: 40, cornerRadius: 20)
                    .clipShape(.circle)
            }
            .frame(width: 48, height: 48)
            VStack(alignment: .leading, spacing: 1) {
                Text(player.current?.title ?? "")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(ClassicPalette.primaryText)
                    .lineLimit(1)
                Text(player.errorMessage ?? player.current?.artist ?? "")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(ClassicPalette.secondaryText)
                    .lineLimit(1)
            }
            Spacer(minLength: 4)
            Button { player.togglePlayPause() } label: {
                Group {
                    if player.isLoading {
                        ProgressView()
                    } else {
                        Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                            .font(.title2)
                            .contentTransition(.symbolEffect(.replace))
                    }
                }
                .frame(width: 42, height: 44)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(player.isPlaying ? "Pausa" : "Riproduci"))
            Button { player.next() } label: {
                Image(systemName: "forward.end.fill")
                    .font(.title3)
                    .frame(width: 40, height: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Brano successivo"))
        }
        .foregroundStyle(ClassicPalette.primaryText)
        .padding(.leading, 7)
        .padding(.trailing, 8)
        .frame(height: 62)
        .background { OndaPebble(shape: Capsule()) }
        .contentShape(.capsule)
        .onTapGesture { onOpen() }
    }
}

/// The ring around the mini player's cover (its own view: it changes four times a second).
private struct OndaProgressRing: View {
    @EnvironmentObject private var progress: PlaybackProgress

    var body: some View {
        let share = progress.duration > 0 ? min(1, max(0, progress.currentTime / progress.duration)) : 0
        ZStack {
            Circle().stroke(ClassicPalette.secondaryText.opacity(0.25), lineWidth: 3)
            Circle()
                .trim(from: 0, to: share)
                .stroke(AngularGradient(colors: OndaColors.wave + [OndaColors.aqua], center: .center),
                        style: StrokeStyle(lineWidth: 3, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(.linear(duration: 0.25), value: share)
        }
        .padding(1.5)
    }
}

/// The waves at the foot of Onda's player: two in the cover's colour, one in the wave's gradient,
/// rising from the bottom edge. Still, as the pages' waves.
struct OndaPlayerWaves: View {
    let tint: Color
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    var body: some View {
        if !reduceTransparency {
            ZStack(alignment: .bottom) {
                OndaWave(depth: 0.45, swell: 0.12, phase: 0.1).fill(tint.opacity(0.22))
                OndaWave(depth: 0.6, swell: 0.1, phase: 0.55).fill(OndaColors.diagonal).opacity(0.14)
                OndaWave(depth: 0.75, swell: 0.08, phase: 0.85).fill(tint.opacity(0.18))
            }
            .rotationEffect(.degrees(180))
            .frame(height: 240)
            .frame(maxHeight: .infinity, alignment: .bottom)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}

// MARK: Titles, buttons and cards

/// The little wave of Onda's colours under a title, as under the Home's sections.
struct OndaTitleWave: View {
    var width: CGFloat = 30

    var body: some View {
        OndaSquiggle(amplitude: 2, wavelength: 8)
            .stroke(OndaColors.linear, style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
            .frame(width: width, height: 6)
            .accessibilityHidden(true)
    }
}

/// A section title of a list (search results, recent searches, the queue): as the list draws it in
/// Seaglass's style and in Classico, heavier and with Onda's little wave under it in Onda.
struct FlatListHeader: View {
    let title: LocalizedStringKey
    @Environment(\.interfaceStyle) private var style

    init(_ title: LocalizedStringKey) {
        self.title = title
    }

    var body: some View {
        switch style {
        case .onda:
            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(.title3.weight(.heavy))
                    .foregroundStyle(ClassicPalette.primaryText)
                    .textCase(nil)
                OndaTitleWave(width: 26)
            }
            .padding(.top, 6)
        case .classic:
            // A row of the list (see `FlatSection`), so it carries the header's look itself.
            Text(title)
                .font(.title3.weight(.bold))
                .foregroundStyle(ClassicPalette.primaryText)
                .textCase(nil)
                .padding(.top, 6)
        case .seaglass:
            Text(title)
        }
    }
}

/// A section of a plain list whose title scrolls away with it in the flat styles, as in the common
/// streaming apps. A plain list pins each section's header at the top on a see-through band while its
/// rows pass beneath, so the rows showed through behind the title as the list scrolled; there the title
/// is the section's first row instead. Seaglass keeps the system's header.
struct FlatSection<Content: View, Footer: View>: View {
    private let title: LocalizedStringKey?
    private let content: Content
    private let footer: Footer
    @Environment(\.interfaceStyle) private var style

    init(_ title: LocalizedStringKey?, @ViewBuilder content: () -> Content, @ViewBuilder footer: () -> Footer) {
        self.title = title
        self.content = content()
        self.footer = footer()
    }

    var body: some View {
        if style.isFlat {
            Section {
                if let title {
                    FlatListHeader(title)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .accessibilityAddTraits(.isHeader)
                }
                content
            } footer: {
                footer
            }
        } else {
            Section {
                content
            } header: {
                if let title { FlatListHeader(title) }
            } footer: {
                footer
            }
        }
    }
}

extension FlatSection where Footer == EmptyView {
    init(_ title: LocalizedStringKey?, @ViewBuilder content: () -> Content) {
        self.init(title, content: content, footer: { EmptyView() })
    }
}

/// Onda's play button outside the player: a white symbol on the wave's gradient, glowing a little in its
/// blue, as the player's own.
struct OndaPlayDisc: View {
    var symbol = "play.fill"
    var size: CGFloat = 56

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: size * 0.38, weight: .bold))
            .foregroundStyle(.white)
            .frame(width: size, height: size)
            .background {
                Circle()
                    .fill(OndaColors.diagonal)
                    .shadow(color: OndaColors.blue.opacity(0.4), radius: size * 0.2, y: size * 0.08)
            }
            .contentShape(.circle)
    }
}

extension InterfaceStyle {
    /// The corner of a card on the player and its sheets (lyrics' preview, next songs, the artist):
    /// Classico's 12, Onda's very round 26.
    var cardRadius: CGFloat { self == .onda ? 26 : 12 }
}

// MARK: Helpers

extension View {
    /// A card of Onda's pages: the card colour with very round corners and no border.
    func ondaCard(radius: CGFloat = 26, padding: CGFloat = 14) -> some View {
        self.padding(padding)
            .background(ClassicPalette.surface.opacity(0.86), in: .rect(cornerRadius: radius, style: .continuous))
    }
}
