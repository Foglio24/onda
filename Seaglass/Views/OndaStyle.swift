import SwiftUI
import UIKit

// Material You: an accessible tonal palette shared by the third appearance on Apple platforms.
// The stored style is still `onda` so existing selections stay in place.

enum MaterialYou {
    static let surface = adaptive(light: 0xFBFAFD, dark: 0x101011)
    static let surfaceLow = adaptive(light: 0xF5F4F7, dark: 0x1B1B1D)
    static let surfaceContainer = adaptive(light: 0xEFEEF2, dark: 0x222326)
    static let surfaceHigh = adaptive(light: 0xE7E6ED, dark: 0x373940)
    static let window = adaptive(light: 0xF1F1F6, dark: 0x1A1B20)
    static let onSurface = adaptive(light: 0x191A20, dark: 0xE6E4EA)
    static let onSurfaceVariant = adaptive(light: 0x464854, dark: 0xC0C1CB)
    static let outlineVariant = adaptive(light: 0xC6C5CE, dark: 0x4B4C55)
    static let primary = adaptive(light: 0x505878, dark: 0xC5C8DB)
    static let onPrimary = adaptive(light: 0xFFFFFF, dark: 0x313442)
    static let primaryContainer = adaptive(light: 0xDCE2FD, dark: 0x434658)
    static let onPrimaryContainer = adaptive(light: 0x191E38, dark: 0xE3E5F5)
    static let secondaryContainer = adaptive(light: 0xE2E2ED, dark: 0x3A3B40)
    static let onSecondaryContainer = adaptive(light: 0x282932, dark: 0xDCDDE4)
    static let tertiary = adaptive(light: 0x67597B, dark: 0xD0BFE5)
    static let tertiaryContainer = adaptive(light: 0xECDEF6, dark: 0x4A4158)
    static let onTertiaryContainer = adaptive(light: 0x302440, dark: 0xF0E2FA)
    static let uiOnSurface = adaptiveUIColor(light: 0x191A20, dark: 0xE6E4EA)
    static let playerControl = adaptive(light: 0x252631, dark: 0xFFFFFF)
    static let onPlayerControl = adaptive(light: 0xFFFFFF, dark: 0x16161A)

    static let small: CGFloat = 12
    static let medium: CGFloat = 16
    static let large: CGFloat = 24
    static let extraLarge: CGFloat = 28

    /// A small amount of artwork colour on a tonal surface. Keeping the surface dominant protects
    /// the primary and secondary text roles from unusually bright or dark pictures.
    static func harmonized(_ surface: Color, with tint: Color) -> Color {
        surface.mix(with: tint, by: 0.12)
    }

    static func playbackGradient(artwork: Color, light: Bool) -> LinearGradient {
        let base = light ? Color(red: 0.97, green: 0.97, blue: 0.99)
                         : Color(red: 0.04, green: 0.05, blue: 0.07)
        let top = base.mix(with: artwork, by: light ? 0.31 : 0.42)
        let middle = base.mix(with: artwork, by: light ? 0.16 : 0.22)
        return LinearGradient(colors: [top, middle, base], startPoint: .top, endPoint: .bottom)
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

/// The top app bar for Material You browsing screens.
struct MaterialPageHeader<Actions: View>: View {
    @EnvironmentObject private var router: AppRouter
    @ObservedObject private var account = AccountService.shared
    let title: LocalizedStringKey
    @ViewBuilder let actions: Actions

    var body: some View {
        HStack(spacing: 10) {
            Text(title)
                .font(.title2.weight(.medium))
                .foregroundStyle(MaterialYou.onSurface)
                .lineLimit(1)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            actions
            if account.isAvailable {
                Button { router.openRoom() } label: {
                    Image(systemName: "person.2")
                        .frame(width: 44, height: 44)
                        .contentShape(.circle)
                }
                .accessibilityLabel(Text("Ascolta insieme"))
            }
            if !ProcessInfo.processInfo.isMacCatalystApp { ProfileButton() }
        }
        .font(.title3.weight(.medium))
        .foregroundStyle(MaterialYou.onSurfaceVariant)
        .buttonStyle(.plain)
        .labelStyle(.iconOnly)
        .padding(.horizontal, 16)
        .frame(height: 56)
        .background(MaterialYou.surfaceLow.ignoresSafeArea(edges: .top))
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
        VStack(spacing: 9) {
            if player.current != nil {
                OndaMiniPlayer { router.openPlayer() }
                    .padding(.horizontal, 12)
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { frame in
                        router.miniPlayerFrame = frame
                    }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
            HStack(spacing: 10) {
                HStack(spacing: 2) {
                    item(.home, title: "Home", symbol: "house.fill")
                    item(.library, title: "Libreria", symbol: "square.stack.fill")
                }
                .padding(5)
                .background(MaterialYou.surfaceLow, in: .capsule)
                Button { selection = .search } label: {
                    Image(systemName: "magnifyingglass")
                        .font(.title2.weight(.medium))
                        .foregroundStyle(selection == .search ? MaterialYou.onSecondaryContainer : MaterialYou.onSurface)
                        .frame(width: 60, height: 60)
                        .background(selection == .search ? MaterialYou.secondaryContainer : MaterialYou.surfaceLow, in: .circle)
                        .contentShape(.circle)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Cerca"))
                .accessibilityAddTraits(selection == .search ? .isSelected : [])
            }
            .frame(maxWidth: 298)
            .padding(.horizontal, 12)
        }
        .padding(.bottom, 6)
        .animation(.spring(response: 0.4, dampingFraction: 0.85), value: player.current == nil)
    }

    private func item(_ tab: AppTab, title: LocalizedStringKey, symbol: String) -> some View {
        let on = selection == tab
        return Button {
            selection = tab
        } label: {
            HStack(spacing: 7) {
                if on {
                    Image(systemName: symbol)
                        .font(.body.weight(.medium))
                }
                Text(title)
                    .font(.subheadline.weight(.medium))
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            .foregroundStyle(on ? MaterialYou.onSecondaryContainer : MaterialYou.onSurfaceVariant)
            .frame(maxWidth: .infinity)
            .frame(height: 50)
            .background(on ? MaterialYou.secondaryContainer : Color.clear, in: .capsule)
            .contentShape(.capsule)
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
        HStack(spacing: 6) {
            Button(action: onOpen) {
                HStack(spacing: 10) {
                    ArtworkView(track: player.current, size: 40, cornerRadius: 20)
                        .clipShape(.circle)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(player.current?.title ?? "")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(MaterialYou.onPrimaryContainer)
                            .lineLimit(1)
                        Text(player.errorMessage ?? player.current?.artist ?? "")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(MaterialYou.onPrimaryContainer.opacity(0.76))
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            transport("backward.end.fill", label: "Brano precedente") { player.previous() }
            Button { player.togglePlayPause() } label: {
                Group {
                    if player.isLoading {
                        ProgressView().tint(MaterialYou.onPrimary)
                    } else {
                        Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                            .font(.body.weight(.semibold))
                            .contentTransition(.symbolEffect(.replace))
                    }
                }
                .frame(width: 38, height: 38)
                .foregroundStyle(MaterialYou.onPrimary)
                .background(MaterialYou.primary, in: .circle)
                .contentShape(.circle)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(player.isPlaying ? "Pausa" : "Riproduci"))
            transport("forward.end.fill", label: "Brano successivo") { player.next() }
        }
        .padding(.horizontal, 10)
        .frame(height: 62)
        .background(MaterialYou.primaryContainer, in: .capsule)
        .overlay(alignment: .top) {
            MaterialMiniProgress().padding(.horizontal, 29)
        }
    }

    private func transport(_ symbol: String, label: LocalizedStringKey, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(MaterialYou.onPrimaryContainer)
                .frame(width: 36, height: 36)
                .background(MaterialYou.onPrimaryContainer.opacity(0.06), in: .circle)
                .contentShape(.circle)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(label))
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
