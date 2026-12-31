import SwiftUI

// Material You: an accessible tonal palette shared by the third appearance on Apple platforms.
// The stored style is still `onda` so existing selections stay in place.

enum MaterialYou {
    static let surface = adaptive(light: 0xF5FBF6, dark: 0x101613)
    static let surfaceLow = adaptive(light: 0xEFF5EF, dark: 0x171F1A)
    static let surfaceContainer = adaptive(light: 0xE9F0EA, dark: 0x1C2720)
    static let surfaceHigh = adaptive(light: 0xE2EBE4, dark: 0x253229)
    static let surfaceHighest = adaptive(light: 0xDAE5DD, dark: 0x303E35)
    static let window = adaptive(light: 0xE3ECE5, dark: 0x0C120E)
    static let onSurface = adaptive(light: 0x171D1A, dark: 0xDFE8E0)
    static let onSurfaceVariant = adaptive(light: 0x405148, dark: 0xBCCBC0)
    static let outline = adaptive(light: 0x6C7D72, dark: 0x899C90)
    static let outlineVariant = adaptive(light: 0xBDCDC1, dark: 0x43554A)
    static let primary = adaptive(light: 0x396A58, dark: 0x9DD0BA)
    static let onPrimary = adaptive(light: 0xFFFFFF, dark: 0x073829)
    static let primaryContainer = adaptive(light: 0xBCEFD8, dark: 0x23513F)
    static let onPrimaryContainer = adaptive(light: 0x0B372A, dark: 0xBCEFD8)
    static let secondaryContainer = adaptive(light: 0xD2E8DA, dark: 0x364D42)
    static let onSecondaryContainer = adaptive(light: 0x12251C, dark: 0xD2E8DA)
    static let tertiary = adaptive(light: 0x485F78, dark: 0xAAC9E5)
    static let tertiaryContainer = adaptive(light: 0xD2E4FF, dark: 0x304960)
    static let onTertiaryContainer = adaptive(light: 0x142C44, dark: 0xD2E4FF)
    static let uiOnSurface = adaptiveUIColor(light: 0x171D1A, dark: 0xDFE8E0)

    static let small: CGFloat = 12
    static let medium: CGFloat = 16
    static let large: CGFloat = 24
    static let extraLarge: CGFloat = 28

    /// A small amount of artwork colour on a tonal surface. Keeping the surface dominant protects
    /// the primary and secondary text roles from unusually bright or dark pictures.
    static func harmonized(_ surface: Color, with tint: Color) -> Color {
        surface.mix(with: tint, by: 0.12)
    }

    private static func adaptive(light: UInt32, dark: UInt32) -> Color {
        Color(uiColor: adaptiveUIColor(light: light, dark: dark))
    }

    private static func adaptiveUIColor(light: UInt32, dark: UInt32) -> UIColor {
        UIColor { traits in
            let value = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                           blue: CGFloat(value & 255) / 255, alpha: 1)
        }
    }
}

/// The flat layouts keep their own surface color on the phone and across the desktop panels.
struct FlatBackground: View {
    @Environment(\.interfaceStyle) private var style
    var mac = false

    var body: some View {
        let palette = style == .onda ? FlatPalette.onda : FlatPalette.classic
        (mac ? palette.panel : palette.background).ignoresSafeArea()
    }
}

/// A line that waves while it plays and lies flat when it stops: the player's progress for the part
/// of a song already played. `amplitude` is in points; the line keeps to its frame's middle.
struct MaterialPlaybackWave: Shape {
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

/// Tonal navigation with a rounded selected destination below the compact player.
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
            .frame(height: 62)
            .padding(.horizontal, 8)
            .background(MaterialYou.surfaceContainer, in: .rect(cornerRadius: MaterialYou.large))
            .padding(.horizontal, 14)
        }
        .padding(.bottom, 6)
        .animation(.spring(response: 0.4, dampingFraction: 0.85), value: player.current == nil)
    }

    private func item(_ tab: AppTab, title: LocalizedStringKey, symbol: String, selected: String) -> some View {
        let on = selection == tab
        return Button {
            selection = tab
        } label: {
            VStack(spacing: 2) {
                Image(systemName: on ? selected : symbol)
                    .font(.system(size: 19, weight: on ? .semibold : .medium))
                    .foregroundStyle(on ? MaterialYou.onSecondaryContainer : MaterialYou.onSurfaceVariant)
                    .frame(width: 56, height: 29)
                    .background(on ? MaterialYou.secondaryContainer : Color.clear, in: .capsule)
                Text(title)
                    .font(.caption2.weight(on ? .semibold : .medium))
                    .foregroundStyle(on ? MaterialYou.onSurface : MaterialYou.onSurfaceVariant)
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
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

/// A compact player with a cover, two playback actions, and the song's progress along its edge.
struct OndaMiniPlayer: View {
    @EnvironmentObject private var player: PlayerController
    let onOpen: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            ArtworkView(track: player.current, size: 44, cornerRadius: MaterialYou.small)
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
                .frame(width: 44, height: 44)
                .foregroundStyle(MaterialYou.onPrimaryContainer)
                .background(MaterialYou.primaryContainer, in: .rect(cornerRadius: MaterialYou.medium))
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
        .padding(.horizontal, 9)
        .frame(height: 62)
        .background(MaterialYou.surfaceHigh, in: .rect(cornerRadius: MaterialYou.large))
        .overlay(alignment: .bottom) {
            MaterialMiniProgress().padding(.horizontal, MaterialYou.large).padding(.bottom, 3)
        }
        .contentShape(.rect(cornerRadius: MaterialYou.large))
        .onTapGesture { onOpen() }
    }
}

/// The progress bar is separate from the mini player's title and buttons, which stay still.
private struct MaterialMiniProgress: View {
    @EnvironmentObject private var progress: PlaybackProgress

    var body: some View {
        let share = progress.duration > 0 ? min(1, max(0, progress.currentTime / progress.duration)) : 0
        GeometryReader { geometry in
            ZStack(alignment: .leading) {
                Capsule().fill(MaterialYou.outlineVariant)
                Capsule().fill(MaterialYou.primary).frame(width: geometry.size.width * share)
            }
            .animation(.linear(duration: 0.25), value: share)
        }
        .frame(height: 2)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// The section heading for search, recent items and the queue.
struct FlatListHeader: View {
    let title: LocalizedStringKey
    @Environment(\.interfaceStyle) private var style

    init(_ title: LocalizedStringKey) {
        self.title = title
    }

    var body: some View {
        switch style {
        case .onda:
            Text(title)
                .font(.title3.weight(.semibold))
                .foregroundStyle(MaterialYou.onSurface)
                .textCase(nil)
                .padding(.top, 8)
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

/// A distinct primary control outside the player, with a matching text color in each mode.
struct OndaPlayDisc: View {
    var symbol = "play.fill"
    var size: CGFloat = 56

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: size * 0.38, weight: .semibold))
            .foregroundStyle(MaterialYou.onPrimary)
            .frame(width: size, height: size)
            .background(MaterialYou.primary, in: .rect(cornerRadius: size * 0.34))
            .contentShape(.rect(cornerRadius: size * 0.34))
    }
}

extension InterfaceStyle {
    /// The corner of a card on the player and its sheets (lyrics' preview, next songs, the artist).
    var cardRadius: CGFloat { self == .onda ? MaterialYou.large : 12 }
}
